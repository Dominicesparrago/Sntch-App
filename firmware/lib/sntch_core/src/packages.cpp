#include "sntch/packages.hpp"

#include <array>
#include <cstdio>
#include <string_view>

namespace sntch {
namespace {

constexpr std::string_view Prefix = "/api/v2/packages/";
constexpr unsigned VerifyChunksPerCall = 8;
constexpr size_t MaxParticipants = 15;
constexpr uint64_t FreeSpaceReserve = 64 * 1024;
constexpr uint32_t CrcInitial = 0xffffffffu;
constexpr char Hex[] = "0123456789abcdef";

enum class Phase { Uploading, Verifying, Persisted, Delivered, Acknowledged };
enum class ReadStatus { Missing, Valid, Corrupt };

struct Manifest {
  std::string id, classroom, run, owner, crc;
  unsigned bytes = 0, version = 0, next = 0, checked = 0;
  uint32_t verifyCrc = CrcInitial;
  Phase phase = Phase::Uploading;

  unsigned chunks() const { return (bytes + Packages::ChunkBytes - 1) / Packages::ChunkBytes; }
  unsigned chunkBytes(unsigned index) const {
    return index + 1 == chunks() ? bytes - index * Packages::ChunkBytes : Packages::ChunkBytes;
  }
};

bool validId(std::string_view id) {
  if (id.empty() || id.size() > 48) return false;
  for (const char c : id) {
    if ((c < 'a' || c > 'z') && (c < 'A' || c > 'Z') &&
        (c < '0' || c > '9') && c != '-' && c != '_') return false;
  }
  return true;
}

// FAT compares filenames without case. The suffix stores original uppercase
// positions in four-character groups, so different IDs cannot share a file.
std::string key(const std::string& id) {
  std::string out = std::to_string(id.size()) + "-";
  for (const char c : id)
    out.push_back(c >= 'A' && c <= 'Z' ? static_cast<char>(c + ('a' - 'A')) : c);
  out.push_back('~');
  for (size_t i = 0; i < id.size(); i += 4) {
    unsigned bits = 0;
    for (size_t j = 0; j < 4 && i + j < id.size(); ++j)
      if (id[i + j] >= 'A' && id[i + j] <= 'Z') bits |= 1u << j;
    out.push_back(Hex[bits]);
  }
  return out;
}
std::string runKey(bool activity, const PackageAccess& access) {
  return std::string(activity ? "/v2pkg/a_" : "/v2pkg/s_") + key(access.classroom) +
         "_" + key(access.run);
}
std::string packageKey(bool activity, const PackageAccess& access, const std::string& id) {
  return runKey(activity, access) + "_" + key(id);
}
std::string chunkPath(const std::string& base, unsigned index) {
  return base + "_c" + std::to_string(index);
}
std::string ackPath(const std::string& base) { return base + "_acks"; }

int nibble(char c) {
  if (c >= '0' && c <= '9') return c - '0';
  if (c >= 'a' && c <= 'f') return c - 'a' + 10;
  return -1;
}

bool readCrc(std::string_view hex, uint32_t& out) {
  if (hex.size() != 8) return false;
  out = 0;
  for (const char c : hex) {
    const int n = nibble(c);
    if (n < 0) return false;
    out = (out << 4) | static_cast<uint32_t>(n);
  }
  return true;
}

std::string hexCrc(uint32_t value) {
  char text[9];
  std::snprintf(text, sizeof text, "%08lx", static_cast<unsigned long>(value));
  return text;
}

// CRC-32/ISO-HDLC detects accidental corruption. It is never used for
// authentication. Transport identity and confidentiality are separate.
uint32_t updateCrc(uint32_t crc, std::string_view bytes) {
  for (unsigned char byte : bytes) {
    crc ^= byte;
    for (unsigned bit = 0; bit != 8; ++bit)
      crc = (crc >> 1) ^ ((crc & 1) ? 0xedb88320u : 0);
  }
  return crc;
}

bool decodeHex(std::string_view hex, unsigned bytes, std::string& out) {
  if (hex.size() != bytes * 2) return false;
  out.resize(bytes);
  for (unsigned i = 0; i < bytes; ++i) {
    const int high = nibble(hex[2 * i]), low = nibble(hex[2 * i + 1]);
    if (high < 0 || low < 0) return false;
    out[i] = static_cast<char>((high << 4) | low);
  }
  return true;
}

std::string encodeHex(std::string_view source) {
  std::string out(2 * source.size(), '\0');
  for (size_t i = 0; i != source.size(); ++i) {
    const auto byte = static_cast<unsigned char>(source[i]);
    out[2 * i] = Hex[byte >> 4];
    out[2 * i + 1] = Hex[byte & 15];
  }
  return out;
}

bool getUnsigned(const Json& json, const char* name, unsigned limit, unsigned& out) {
  const double n = json.num(name, -1);
  if (!(n >= 0 && n <= limit)) return false;
  out = static_cast<unsigned>(n);
  return n == out;
}

const char* statusName(Phase phase) {
  switch (phase) {
    case Phase::Uploading: return "uploading";
    case Phase::Verifying: return "verifying";
    case Phase::Persisted: return "persisted";
    case Phase::Delivered: return "delivered";
    case Phase::Acknowledged: return "acknowledged";
  }
  return "unknown";
}

Json resultJson(const Manifest& m) {
  Json value = Json::object();
  value.set("ok", Json(true));
  value.set("id", Json(m.id));
  value.set("version", Json(static_cast<int>(m.version)));
  value.set("bytes", Json(static_cast<int>(m.bytes)));
  value.set("crc32", Json(m.crc));
  value.set("chunkBytes", Json(static_cast<int>(Packages::ChunkBytes)));
  value.set("chunks", Json(static_cast<int>(m.chunks())));
  value.set("nextChunk", Json(static_cast<int>(m.next)));
  value.set("verifiedChunks", Json(static_cast<int>(m.checked)));
  value.set("state", Json::makeString(statusName(m.phase)));
  return value;
}

Response json(int status, const Json& value) {
  Response response;
  response.status = status;
  response.body = value.dump();
  return response;
}

Response error(int status, const char* code, const char* message) {
  Json value = Json::object(), detail = Json::object();
  detail.set("code", Json::makeString(code));
  detail.set("message", Json::makeString(message));
  value.set("ok", Json(false));
  value.set("error", detail);
  return json(status, value);
}

Response storageError() { return error(503, "STORAGE_ERROR", "Could not verify or persist record."); }
Response noPackage() { return error(404, "PACKAGE_NOT_FOUND", "Package is unavailable."); }
Response missingSlot() { return error(409, "SLOT_REQUIRED", "An active transfer slot is required."); }

bool saveManifest(Storage& storage, const std::string& path, const Manifest& m) {
  auto value = resultJson(m);
  value.set("format", Json(1));
  value.set("classroom", Json(m.classroom));
  value.set("run", Json(m.run));
  value.set("owner", Json(m.owner));
  value.set("phase", Json(static_cast<int>(m.phase)));
  value.set("verifyCrc", Json(hexCrc(m.verifyCrc)));
  return storage.writeAtomic(path, value.dump());
}

ReadStatus readManifest(Storage& storage, const std::string& path, Manifest& m) {
  const auto raw = storage.read(path);
  if (raw.empty()) return storage.exists(path) ? ReadStatus::Corrupt : ReadStatus::Missing;
  Json data;
  unsigned phase;
  uint32_t crc;
  if (raw.size() > 1024 || !parseJson(raw, data) || data.num("format") != 1)
    return ReadStatus::Corrupt;
  m.id = data.str("id");
  m.classroom = data.str("classroom");
  m.run = data.str("run");
  m.owner = data.str("owner");
  m.crc = data.str("crc32");
  if (!validId(m.id) || !validId(m.classroom) || !validId(m.run) ||
      (!m.owner.empty() && !validId(m.owner)) || !readCrc(m.crc, crc) ||
      !getUnsigned(data, "bytes", Packages::ActivityMaxBytes, m.bytes) || !m.bytes ||
      !getUnsigned(data, "version", 65535, m.version) || !m.version ||
      !getUnsigned(data, "phase", static_cast<unsigned>(Phase::Acknowledged), phase) ||
      !getUnsigned(data, "nextChunk", m.chunks(), m.next) ||
      !getUnsigned(data, "verifiedChunks", m.next, m.checked) ||
      !readCrc(data.str("verifyCrc"), m.verifyCrc)) return ReadStatus::Corrupt;
  m.phase = static_cast<Phase>(phase);
  if ((m.phase >= Phase::Verifying && m.next != m.chunks()) ||
      (m.phase >= Phase::Persisted && (m.checked != m.chunks() || (m.verifyCrc ^ CrcInitial) != crc)) ||
      (m.phase == Phase::Uploading && m.checked != 0) ||
      (m.owner.empty() && m.phase > Phase::Persisted) ||
      (!m.owner.empty() && m.bytes > Packages::SubmissionMaxBytes)) return ReadStatus::Corrupt;
  return ReadStatus::Valid;
}

bool matches(const Manifest& m, const PackageAccess& access, const std::string& id, bool activity) {
  return m.classroom == access.classroom && m.run == access.run && m.id == id &&
         (activity ? m.owner.empty()
                   : !m.owner.empty() && (access.teacher || m.owner == access.participant));
}

bool readChunk(Storage& storage, const std::string& path, unsigned expected, std::string& data) {
  auto file = storage.read(path);
  uint32_t crc;
  if (file.size() != expected + 8 || !readCrc(std::string_view(file).substr(0, 8), crc))
    return false;
  file.erase(0, 8);
  if ((updateCrc(CrcInitial, file) ^ CrcInitial) != crc) return false;
  data = std::move(file);
  return true;
}

bool enoughSpace(Storage& storage, uint64_t bytes) {
  const auto total = storage.totalBytes();
  if (!total) return true;  // a host adapter may not expose capacity
  const auto used = storage.usedBytes();
  if (used > total) return false;
  const auto available = total - used;
  // Tiny deterministic host cards can still exercise filesystem-full behavior.
  return bytes + (total >= 2 * FreeSpaceReserve ? FreeSpaceReserve : 0) <= available;
}

bool readSubmissionIndex(Storage& storage, const std::string& path, Json& index) {
  const auto input = storage.read(path);
  if (input.empty() && !storage.exists(path)) {
    index = Json::object();
    return true;
  }
  if (input.size() > 2048 || !parseJson(input, index) || !index.isObject() ||
      index.members.size() > MaxParticipants) return false;
  for (const auto& entry : index.members)
    if (!validId(entry.first) || !entry.second.isString() || !validId(entry.second.text)) return false;
  return true;
}

bool readDownloadAcks(Storage& storage, const std::string& path, const std::string& crc,
                      Json& acks) {
  const auto input = storage.read(path);
  if (input.empty() && !storage.exists(path)) {
    acks = Json::object();
    return true;
  }
  if (input.size() > 1024 || !parseJson(input, acks) || !acks.isObject() ||
      acks.members.size() > MaxParticipants) return false;
  for (const auto& entry : acks.members)
    if (!validId(entry.first) || !entry.second.isString() || entry.second.text != crc) return false;
  return true;
}

struct Route {
  bool activity = false;
  std::string id;
  std::string_view operation;
  unsigned index = 0;
};

bool parseRoute(std::string_view path, Route& route) {
  if (path.size() > 160 || path.substr(0, Prefix.size()) != Prefix) return false;
  path.remove_prefix(Prefix.size());
  std::array<std::string_view, 4> parts;
  unsigned count = 0;
  while (!path.empty() && count < parts.size()) {
    const auto slash = path.find('/');
    parts[count++] = path.substr(0, slash);
    if (slash == std::string_view::npos) { path = {}; break; }
    if (slash == path.size() - 1) return false;
    path.remove_prefix(slash + 1);
  }
  if (!path.empty() || count < 3 || (parts[0] != "activity" && parts[0] != "submission") ||
      !validId(parts[1])) return false;
  route.activity = parts[0] == "activity";
  route.id = std::string(parts[1]);
  route.operation = parts[2];
  if (parts[2] != "chunk") return count == 3;
  if (count != 4 || parts[3].empty() || parts[3].size() > 3) return false;
  for (char c : parts[3]) {
    if (c < '0' || c > '9') return false;
    route.index = route.index * 10 + static_cast<unsigned>(c - '0');
  }
  return true;
}

}  // namespace

Response Packages::handle(const Request& request, const PackageAccess& access) {
  const bool list = request.path == "/api/v2/packages/submission";
  Route route;
  if (!list && !parseRoute(request.path, route)) return noPackage();
  if (!access.teacher && !validId(access.participant))
    return error(401, "UNAUTHORIZED", "Authenticate before transferring packages.");
  if (!validId(access.classroom) || !validId(access.run))
    return error(409, "RUN_REQUIRED", "No authorized activity run is selected.");
  if (request.body.size() > MaxBodyBytes)
    return error(413, "PAYLOAD_TOO_LARGE", "Package message exceeds the chunk limit.");

  const auto indexPath = runKey(false, access) + "_index";
  if (list) {
    if (!access.teacher || request.method != "GET") return noPackage();
    Json index;
    if (!readSubmissionIndex(storage_, indexPath, index)) return storageError();
    auto output = Json::object(), submissions = Json::array();
    for (const auto& entry : index.members) {
      Manifest m;
      const auto stored = readManifest(storage_, packageKey(false, access, entry.second.text) + ".json", m);
      if (stored == ReadStatus::Missing) continue;  // interrupted before first manifest write
      if (stored == ReadStatus::Corrupt || !matches(m, access, entry.second.text, false) ||
          m.owner != entry.first) return storageError();
      auto item = resultJson(m);
      item.set("participantId", Json(m.owner));
      submissions.push(item);
    }
    output.set("ok", Json(true));
    output.set("submissions", submissions);
    return json(200, output);
  }

  const bool activity = route.activity, writer = activity == access.teacher;
  const bool hasSlot = access.teacher || (activity ? access.downloadLease : access.uploadLease);
  const auto base = packageKey(activity, access, route.id);
  const auto path = base + ".json";
  Manifest m;
  const auto existing = readManifest(storage_, path, m);
  if (existing == ReadStatus::Corrupt) return storageError();
  if (existing == ReadStatus::Valid && !matches(m, access, route.id, activity)) return noPackage();
  const auto op = route.operation;
  const bool get = request.method == "GET";
  const bool post = request.method == "POST";
  const bool put = request.method == "PUT";
  Json body;
  if (!request.body.empty() && (!parseJson(request.body, body) || !body.isObject()))
    return error(400, "BAD_REQUEST", "Expected a JSON object.");

  if (op == "manifest" && put) {
    if (!writer) return noPackage();
    unsigned bytes, version;
    uint32_t crc;
    const auto declared = body.str("crc32");
    if (!getUnsigned(body, "bytes", activity ? ActivityMaxBytes : SubmissionMaxBytes, bytes) ||
        !bytes || !getUnsigned(body, "version", 65535, version) || !version ||
        !readCrc(declared, crc) || (activity && body.str("audience") != "student"))
      return error(400, "INVALID_MANIFEST", "Check version, size, checksum and activity audience.");
    if (existing == ReadStatus::Valid) {
      if (m.version != version || m.bytes != bytes || m.crc != declared)
        return error(409, "MANIFEST_CONFLICT", "Package declaration is immutable.");
      return json(200, resultJson(m));
    }
    if (!hasSlot) return missingSlot();
    if (!enoughSpace(storage_, bytes + 1024 + (bytes / ChunkBytes + 1) * 4096))
      return error(507, "STORAGE_FULL", "Insufficient space for this package.");
    // Reserve one activity per run and one submission per participant/run.
    if (activity) {
      const auto claim = runKey(true, access) + "_claim";
      const auto reserved = storage_.read(claim);
      if (!reserved.empty() && reserved != route.id)
        return error(409, "PACKAGE_ALREADY_DECLARED", "Reuse the existing package identifier.");
      if (reserved.empty() && !storage_.writeAtomic(claim, route.id)) return storageError();
    } else {
      Json index;
      if (!readSubmissionIndex(storage_, indexPath, index)) return storageError();
      const auto reserved = index.str(access.participant.c_str());
      if (!reserved.empty() && reserved != route.id)
        return error(409, "PACKAGE_ALREADY_DECLARED", "Reuse the existing package identifier.");
      if (reserved.empty()) {
        if (index.members.size() >= MaxParticipants)
          return error(409, "SUBMISSION_CAPACITY", "This run reached its submission limit.");
        for (const auto& entry : index.members)
          if (entry.second.text == route.id) return noPackage();
        index.set(access.participant, Json(route.id));
        if (!storage_.writeAtomic(indexPath, index.dump())) return storageError();
      }
    }
    m.id = route.id;
    m.classroom = access.classroom;
    m.run = access.run;
    m.owner = activity ? std::string() : access.participant;
    m.bytes = bytes;
    m.version = version;
    m.crc = declared;
    return saveManifest(storage_, path, m) ? json(201, resultJson(m)) : storageError();
  }

  if (existing == ReadStatus::Missing) return noPackage();
  if ((op == "manifest" || op == "receipt") && get) {
    if (activity && !writer && m.phase < Phase::Persisted) return noPackage();
    if (op == "manifest" && activity && !writer && !hasSlot) return missingSlot();
    auto value = resultJson(m);
    if (activity && !access.teacher)
      value.set("downloadAcknowledged", Json(hasDownloadAck(access.classroom, access.run, route.id,
                                                            access.participant)));
    return json(200, value);
  }

  if (op == "chunk" && (get || put)) {
    const unsigned index = route.index;
    if (index >= m.chunks()) return error(416, "INVALID_CHUNK", "Chunk is outside the package.");
    const auto file = chunkPath(base, index);
    const unsigned bytes = m.chunkBytes(index);
    std::string data;
    if (get) {
      if (m.phase < Phase::Persisted || (!activity && !access.teacher)) return noPackage();
      if (!hasSlot) return missingSlot();
      if (!readChunk(storage_, file, bytes, data)) return storageError();
      auto value = Json::object();
      value.set("ok", Json(true));
      value.set("index", Json(static_cast<int>(index)));
      value.set("data", Json(encodeHex(data)));
      value.set("crc32", Json(hexCrc(updateCrc(CrcInitial, data) ^ CrcInitial)));
      return json(200, value);
    }
    if (!writer) return noPackage();
    if (!decodeHex(body.str("data"), bytes, data))
      return error(400, "INVALID_CHUNK", "Wrong chunk size or invalid hexadecimal encoding.");
    if (index < m.next || (index == m.next && storage_.exists(file))) {
      std::string saved;
      if (!readChunk(storage_, file, bytes, saved)) return storageError();
      if (saved != data) return error(409, "CHUNK_CONFLICT", "Chunk already exists with different data.");
      if (index < m.next) return json(200, resultJson(m));
    } else {
      if (index != m.next) return error(409, "CHUNK_ORDER", "Resume from the nextChunk index.");
      if (!hasSlot) return missingSlot();
      if (!enoughSpace(storage_, bytes + 4096))
        return error(507, "STORAGE_FULL", "Insufficient space for this chunk.");
      if (!storage_.writeAtomic(file, hexCrc(updateCrc(CrcInitial, data) ^ CrcInitial) + data))
        return storageError();
    }
    if (!hasSlot) return missingSlot();
    ++m.next;
    return saveManifest(storage_, path, m) ? json(200, resultJson(m)) : storageError();
  }

  if (op == "commit" && post && writer) {
    if (m.phase >= Phase::Persisted) return json(200, resultJson(m));
    if (!hasSlot) return missingSlot();
    if (m.next != m.chunks()) return error(409, "INCOMPLETE_PACKAGE", "Upload all declared chunks.");
    m.phase = Phase::Verifying;
    for (unsigned step = 0; step < VerifyChunksPerCall && m.checked < m.chunks(); ++step) {
      std::string data;
      if (!readChunk(storage_, chunkPath(base, m.checked), m.chunkBytes(m.checked), data))
        return storageError();
      m.verifyCrc = updateCrc(m.verifyCrc, data);
      ++m.checked;
    }
    if (m.checked == m.chunks()) {
      if (hexCrc(m.verifyCrc ^ CrcInitial) != m.crc)
        return error(409, "CHECKSUM_MISMATCH", "Saved bytes differ from the declared checksum.");
      m.phase = Phase::Persisted;
    }
    if (!saveManifest(storage_, path, m)) return storageError();
    return json(m.phase == Phase::Persisted ? 200 : 202, resultJson(m));
  }

  if ((op == "ack" || op == "delivery") && post) {
    if (m.phase < Phase::Persisted) return noPackage();
    if ((activity && (access.teacher || op != "ack")) || (!activity && !access.teacher))
      return noPackage();
    if (body.str("crc32") != m.crc)
      return error(409, "CHECKSUM_MISMATCH", "Acknowledge the verified package checksum.");
    if (activity) {
      const auto record = ackPath(base);
      Json acks;
      if (!readDownloadAcks(storage_, record, m.crc, acks)) return storageError();
      if (!acks.has(access.participant.c_str())) {
        if (!hasSlot) return missingSlot();
        if (acks.members.size() >= MaxParticipants)
          return error(409, "ACK_CAPACITY", "This package reached its acknowledgment limit.");
        acks.set(access.participant, Json(m.crc));
        if (!storage_.writeAtomic(record, acks.dump())) return storageError();
      }
      auto value = resultJson(m);
      value.set("downloadAcknowledged", Json(true));
      return json(200, value);
    }
    if (op == "ack" && m.phase < Phase::Delivered)
      return error(409, "NOT_DELIVERED", "Record verified teacher delivery before final receipt.");
    const Phase phase = op == "ack" ? Phase::Acknowledged : Phase::Delivered;
    if (m.phase < phase) {
      m.phase = phase;
      if (!saveManifest(storage_, path, m)) return storageError();
    }
    return json(200, resultJson(m));
  }

  return noPackage();
}

bool Packages::committedActivity(const std::string& classroom, const std::string& run,
                                 const std::string& id) {
  if (!validId(classroom) || !validId(run) || !validId(id)) return false;
  const PackageAccess access{true, classroom, run, {}, false, false};
  Manifest m;
  return readManifest(storage_, packageKey(true, access, id) + ".json", m) == ReadStatus::Valid &&
         matches(m, access, id, true) && m.phase >= Phase::Persisted;
}

bool Packages::hasDownloadAck(const std::string& classroom, const std::string& run,
                              const std::string& id, const std::string& participant) {
  if (!validId(classroom) || !validId(run) || !validId(id) || !validId(participant)) return false;
  const PackageAccess access{false, classroom, run, participant, false, false};
  const auto base = packageKey(true, access, id);
  Manifest m;
  Json acks;
  return readManifest(storage_, base + ".json", m) == ReadStatus::Valid &&
         matches(m, access, id, true) && m.phase >= Phase::Persisted &&
         readDownloadAcks(storage_, ackPath(base), m.crc, acks) &&
         acks.has(participant.c_str());
}

bool Packages::persistedSubmission(const std::string& classroom, const std::string& run,
                                   const std::string& id, const std::string& participant) {
  if (!validId(classroom) || !validId(run) || !validId(id) || !validId(participant)) return false;
  const PackageAccess access{false, classroom, run, participant, false, false};
  Manifest m;
  return readManifest(storage_, packageKey(false, access, id) + ".json", m) == ReadStatus::Valid &&
         matches(m, access, id, false) && m.phase >= Phase::Persisted;
}

}  // namespace sntch
