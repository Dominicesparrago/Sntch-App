#include "sntch/hardware.hpp"

#include <array>
#include <cctype>
#include <cstdio>
#include <cstring>

namespace sntch {
namespace {

constexpr uint32_t RelayRequestLifetimeMs = 10u * 60u * 1000u;

Response denied() {
  return hardwareError(401, "AUTH_REQUIRED",
                       "An authorized teacher or participant is required.");
}

Response unavailable() {
  return hardwareError(507, "STORAGE_UNAVAILABLE",
                       "Controller state requires attention.");
}

bool validId(const std::string& value) {
  if (value.empty() || value.size() > 48) return false;
  for (unsigned char c : value)
    if (!(std::isalnum(c) || c == '_' || c == '-')) return false;
  return true;
}

bool setId(RelayBroker::Identifier& out, const std::string& text) {
  return validId(text) && out.set(text.c_str());
}

bool readCrc(const std::string& text, uint32_t& value) {
  if (text.size() != 8) return false;
  value = 0;
  for (char c : text) {
    if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
    value = (value << 4) | static_cast<uint32_t>(
        c >= 'a' ? c - 'a' + 10 : c - '0');
  }
  return true;
}

std::string crcText(uint32_t value) {
  char result[9];
  std::snprintf(result, sizeof result, "%08x", static_cast<unsigned>(value));
  return result;
}

uint32_t chunkCrc(const uint8_t* bytes, size_t size) {
  uint32_t crc = 0xffffffffu;
  for (size_t i = 0; i < size; ++i) {
    crc ^= bytes[i];
    for (unsigned bit = 0; bit < 8; ++bit)
      crc = (crc >> 1) ^ (0xedb88320u & (0u - (crc & 1u)));
  }
  return crc ^ 0xffffffffu;
}

bool decodeHex(const std::string& text, std::array<uint8_t, Relay::ChunkBytes>& out,
               size_t& size) {
  if (text.empty() || text.size() > out.size() * 2 || text.size() % 2) return false;
  size = text.size() / 2;
  for (size_t i = 0; i < size; ++i) {
    auto nibble = [](char c) -> int {
      if (c >= '0' && c <= '9') return c - '0';
      if (c >= 'a' && c <= 'f') return c - 'a' + 10;
      return -1;
    };
    const int high = nibble(text[i * 2]), low = nibble(text[i * 2 + 1]);
    if (high < 0 || low < 0) return false;
    out[i] = static_cast<uint8_t>((high << 4) | low);
  }
  return true;
}

std::string encodeHex(const uint8_t* bytes, size_t size) {
  static constexpr char digits[] = "0123456789abcdef";
  std::string result(size * 2, '0');
  for (size_t i = 0; i < size; ++i) {
    result[i * 2] = digits[bytes[i] >> 4];
    result[i * 2 + 1] = digits[bytes[i] & 15];
  }
  return result;
}

int statusFor(RelayBroker::Result result) {
  switch (result) {
    case RelayBroker::Result::Ok:
    case RelayBroker::Result::Duplicate:
    case RelayBroker::Result::Complete: return 200;
    case RelayBroker::Result::Invalid: return 400;
    case RelayBroker::Result::NotFound: return 404;
    case RelayBroker::Result::Expired: return 410;
    case RelayBroker::Result::TooLarge: return 413;
    case RelayBroker::Result::ChecksumMismatch: return 422;
    case RelayBroker::Result::Full:
    case RelayBroker::Result::Busy:
    case RelayBroker::Result::WindowFull: return 429;
    case RelayBroker::Result::Conflict:
    case RelayBroker::Result::OutOfOrder:
    case RelayBroker::Result::NotReady: return 409;
    case RelayBroker::Result::Failed: return 503;
  }
  return 503;
}

Response brokerError(RelayBroker::Result result) {
  const char* code = result == RelayBroker::Result::Full ? "RELAY_FULL" :
      result == RelayBroker::Result::Busy ? "RELAY_BUSY" :
      result == RelayBroker::Result::NotFound ? "TRANSFER_NOT_FOUND" :
      result == RelayBroker::Result::Expired ? "REQUEST_EXPIRED" :
      result == RelayBroker::Result::TooLarge ? "TRANSFER_TOO_LARGE" :
      result == RelayBroker::Result::ChecksumMismatch ? "CHECKSUM_MISMATCH" :
      result == RelayBroker::Result::OutOfOrder ? "CHUNK_OUT_OF_ORDER" :
      result == RelayBroker::Result::WindowFull ? "RELAY_WINDOW_FULL" :
      result == RelayBroker::Result::NotReady ? "TRANSFER_NOT_READY" :
      result == RelayBroker::Result::Conflict ? "TRANSFER_CONFLICT" :
      result == RelayBroker::Result::Invalid ? "INVALID_TRANSFER" : "RELAY_FAILED";
  return hardwareError(statusFor(result), code, "The volatile relay could not complete this operation.");
}

Json manifestJson(const RelayBroker::Manifest& manifest, const char* state) {
  return Json::object()
      .set("id", Json::makeString(manifest.submissionId.bytes.data()))
      .set("runId", Json::makeString(manifest.runId.bytes.data()))
      .set("activityId", Json::makeString(manifest.activityId.bytes.data()))
      .set("participantId", Json::makeString(manifest.participantId.bytes.data()))
      .set("version", Json(1))
      .set("bytes", Json::makeNumber(manifest.totalBytes))
      .set("crc32", Json::makeString(crcText(manifest.crc32)))
      .set("state", Json::makeString(state));
}

std::string deterministicRequestId(const std::string& participant,
                                   const std::string& run,
                                   const std::string& activity) {
  // Stable per student/run/activity so a lost response can safely be retried.
  uint64_t hash = 1469598103934665603ULL;
  const std::string input = participant + '\0' + run + '\0' + activity;
  for (unsigned char byte : input) {
    hash ^= byte;
    hash *= 1099511628211ULL;
  }
  char result[18];
  std::snprintf(result, sizeof result, "r%016llx",
                static_cast<unsigned long long>(hash));
  return result;
}

}  // namespace

Response Hardware::relayRequest(const Request& request, bool teacher,
                                const std::string& path) {
  Json body = Json::object();
  if (!request.body.empty() && (!parseJson(request.body, body) || !body.isObject()))
    return hardwareError(400, "BAD_REQUEST", "Expected a JSON object.");

  auto studentContext = [&](bool lease, const char* purpose,
                            std::string& participant) -> bool {
    std::string classroom;
    if (!admission_.authorize(request, classroom, participant, lease, purpose))
      return false;
    return classroom == run_.classroom() && run_.scheduled() &&
        (std::strcmp(purpose, "upload") != 0 || run_.started(wall(request.nowMs)));
  };
  auto sameRun = [&](const std::string& id) {
    return !id.empty() && id == run_.id();
  };
  auto makeKey = [](const std::string& participant, const std::string& run,
                    const std::string& id, RelayBroker::SubmissionKey& key) {
    return setId(key.participantId, participant) && setId(key.runId, run) &&
           setId(key.submissionId, id);
  };
  auto makeResponse = [](RelayBroker::Result result) {
    return result == RelayBroker::Result::Ok || result == RelayBroker::Result::Duplicate ||
                   result == RelayBroker::Result::Complete
        ? hardwareReply(200, Json::object().set("ok", Json(true)))
        : brokerError(result);
  };
  auto progressResponse = [&](RelayBroker::Result result,
                              const RelayBroker::SubmissionKey& key) {
    if (result != RelayBroker::Result::Ok && result != RelayBroker::Result::Duplicate)
      return brokerError(result);
    return hardwareReply(200, Json::object()
        .set("ok", Json(true))
        .set("nextChunk", Json(static_cast<int>(relay_.nextWrite(key)))));
  };
  auto pathIndex = [](const std::string& source, const std::string& prefix,
                      uint32_t& index) {
    if (source.compare(0, prefix.size(), prefix) != 0) return false;
    const std::string value = source.substr(prefix.size());
    if (value.empty() || value.size() > 3) return false;
    uint32_t parsed = 0;
    for (char c : value) {
      if (c < '0' || c > '9') return false;
      parsed = parsed * 10 + static_cast<unsigned>(c - '0');
    }
    if (parsed > 255) return false;
    index = parsed;
    return true;
  };

  if (path == "activity/request" && request.method == "POST") {
    if (teacher) return denied();
    std::string participant;
    if (!studentContext(true, "download", participant)) return denied();
    const std::string runId = body.str("runId");
    const std::string activityId = body.str("activityId");
    if (!sameRun(runId) || activityId != run_.activity())
      return hardwareError(409, "RUN_MISMATCH", "No matching activity is scheduled.");
    RelayBroker::ActivityRequest relayRequest;
    if (!setId(relayRequest.participantId, participant) ||
        !setId(relayRequest.runId, runId) ||
        !setId(relayRequest.activityId, activityId) ||
        !setId(relayRequest.requestId, deterministicRequestId(participant, runId, activityId)))
      return hardwareError(400, "INVALID_TRANSFER", "The relay identifiers are invalid.");
    relayRequest.expiresAt = request.nowMs + RelayRequestLifetimeMs;
    const auto result = relay_.requestActivity(relayRequest, request.nowMs);
    if (result != RelayBroker::Result::Ok && result != RelayBroker::Result::Duplicate)
      return brokerError(result);
    return hardwareReply(200, Json::object()
        .set("ok", Json(true))
        .set("transferId", Json::makeString(relayRequest.requestId.bytes.data()))
        .set("runId", Json::makeString(runId))
        .set("activityId", Json::makeString(activityId)));
  }

  if (path == "activity/requests" && request.method == "GET") {
    if (!teacher) return denied();
    Json requests = Json::array();
    RelayBroker::ActivityRequest item;
    while (relay_.takeActivityRequest(item, request.nowMs) == RelayBroker::Result::Ok) {
      requests.push(Json::object()
          .set("transferId", Json::makeString(item.requestId.bytes.data()))
          .set("participantId", Json::makeString(item.participantId.bytes.data()))
          .set("runId", Json::makeString(item.runId.bytes.data()))
          .set("activityId", Json::makeString(item.activityId.bytes.data())));
    }
    std::array<RelayBroker::Manifest, RelayBroker::ReceiptLimit> active{};
    const size_t activeCount = relay_.listManifests(active.data(), active.size(), false);
    for (size_t i = 0; i < activeCount; ++i) {
      RelayBroker::SubmissionKey key{active[i].participantId, active[i].runId,
                                     active[i].submissionId};
      if (relay_.verified(key)) continue;
      RelayBroker::ActivityRequest pending;
      if (relay_.findActivityRequest(active[i].submissionId, pending, request.nowMs) !=
          RelayBroker::Result::Ok) continue;
      requests.push(Json::object()
          .set("transferId", Json::makeString(pending.requestId.bytes.data()))
          .set("participantId", Json::makeString(pending.participantId.bytes.data()))
          .set("runId", Json::makeString(pending.runId.bytes.data()))
          .set("activityId", Json::makeString(pending.activityId.bytes.data())));
    }
    return hardwareReply(200, Json::object().set("requests", requests));
  }

  if (path == "submissions" && request.method == "GET") {
    if (!teacher) return denied();
    std::array<RelayBroker::Manifest, RelayBroker::ReceiptLimit> manifests{};
    const size_t count = relay_.listManifests(manifests.data(), manifests.size(), false);
    Json submissions = Json::array();
    for (size_t i = 0; i < count; ++i)
      if (sameRun(manifests[i].runId.bytes.data()))
        submissions.push(manifestJson(manifests[i], "streaming"));
    return hardwareReply(200, Json::object().set("submissions", submissions));
  }

  if (path == "submission/manifest" && request.method == "POST") {
    if (teacher) return denied();
    std::string participant;
    if (!studentContext(true, "upload", participant)) return denied();
    const std::string runId = body.str("runId"), id = body.str("id");
    const int version = body.integer("version");
    const int bytes = body.integer("bytes");
    uint32_t crc = 0;
    RelayBroker::Identifier checkedId;
    if (!sameRun(runId) || !setId(checkedId, id))
      return hardwareError(409, "RUN_MISMATCH", "The submission must identify its active run.");
    if (version != 1 || bytes <= 0 ||
        static_cast<uint32_t>(bytes) > RelayBroker::MaxStreamBytes ||
        !readCrc(body.str("crc32"), crc))
      return hardwareError(bytes > static_cast<int>(RelayBroker::MaxStreamBytes) ? 413 : 400,
                           "INVALID_MANIFEST", "The submission manifest is invalid.");
    RelayBroker::Manifest manifest;
    if (!setId(manifest.participantId, participant) || !setId(manifest.runId, runId) ||
        !setId(manifest.submissionId, id) || !setId(manifest.activityId, run_.activity()))
      return hardwareError(400, "INVALID_MANIFEST", "The submission manifest is invalid.");
    manifest.totalBytes = static_cast<uint32_t>(bytes);
    manifest.crc32 = crc;
    RelayBroker::SubmissionKey key{manifest.participantId, manifest.runId,
                                   manifest.submissionId};
    return progressResponse(relay_.beginSubmission(manifest), key);
  }

  const std::string activityPrefix = "activity/";
  const std::string submissionPrefix = "submission/";
  bool activity = path.compare(0, activityPrefix.size(), activityPrefix) == 0;
  bool submission = path.compare(0, submissionPrefix.size(), submissionPrefix) == 0;
  if (!activity && !submission)
    return hardwareError(404, "ROUTE_NOT_FOUND", "Unknown relay operation.");

  const std::string prefix = activity ? activityPrefix : submissionPrefix;
  const size_t slash = path.find('/', prefix.size());
  if (slash == std::string::npos)
    return hardwareError(404, "ROUTE_NOT_FOUND", "Unknown relay operation.");
  const std::string id = path.substr(prefix.size(), slash - prefix.size());
  const std::string operation = path.substr(slash + 1);
  if (!validId(id)) return hardwareError(400, "INVALID_TRANSFER", "The transfer identifier is invalid.");

  std::string participant, runId;
  RelayBroker::ActivityRequest activityRequest;
  if (activity) {
    const bool studentOperation =
        (operation == "manifest" && request.method == "GET") ||
        (operation.rfind("chunk/", 0) == 0 && request.method == "GET") ||
        (operation.rfind("ack/", 0) == 0 && request.method == "POST") ||
        (operation == "complete" && request.method == "POST");
    if (studentOperation) {
      if (teacher) return denied();
      RelayBroker::Identifier requestIdentifier;
      if (!setId(requestIdentifier, id) ||
          relay_.findActivityRequest(requestIdentifier, activityRequest, request.nowMs) !=
              RelayBroker::Result::Ok)
        return hardwareError(404, "TRANSFER_NOT_FOUND", "The activity request expired.");
      if (!studentContext(false, "", participant) ||
          participant != activityRequest.participantId.bytes.data() ||
          activityRequest.runId.bytes.data() != run_.id())
        return denied();
      runId = activityRequest.runId.bytes.data();
    } else {
      if (!teacher) return denied();
      RelayBroker::Identifier requestIdentifier;
      if (!setId(requestIdentifier, id) ||
          relay_.findActivityRequest(requestIdentifier, activityRequest, request.nowMs) !=
              RelayBroker::Result::Ok)
        return hardwareError(404, "TRANSFER_NOT_FOUND", "The activity request expired.");
      participant = activityRequest.participantId.bytes.data();
      runId = activityRequest.runId.bytes.data();
    }
  } else {
    if (teacher) {
      std::array<RelayBroker::Manifest, RelayBroker::ReceiptLimit> manifests{};
      const size_t count = relay_.listManifests(manifests.data(), manifests.size(), false);
      for (size_t i = 0; i < count; ++i) {
        if (manifests[i].submissionId.bytes.data() == id &&
            manifests[i].runId.bytes.data() == run_.id()) {
          participant = manifests[i].participantId.bytes.data();
          runId = manifests[i].runId.bytes.data();
          break;
        }
      }
      if (participant.empty()) return hardwareError(404, "TRANSFER_NOT_FOUND", "The submission is unavailable.");
    } else {
      if (!studentContext(false, "", participant)) return denied();
      runId = run_.id();
    }
  }

  RelayBroker::SubmissionKey key;
  if (!makeKey(participant, runId, activity ? id : id, key))
    return hardwareError(400, "INVALID_TRANSFER", "The transfer identifiers are invalid.");

  if (operation == "manifest" && request.method == "POST") {
    if (!activity || !teacher) return denied();
    const std::string activityId = body.str("activityId");
    uint32_t crc = 0;
    const int version = body.integer("version"), bytes = body.integer("bytes");
    if (body.str("runId") != runId || activityId != activityRequest.activityId.bytes.data() ||
        version != 1 || bytes <= 0 ||
        static_cast<uint32_t>(bytes) > RelayBroker::MaxStreamBytes ||
        !readCrc(body.str("crc32"), crc))
      return hardwareError(bytes > static_cast<int>(RelayBroker::MaxStreamBytes) ? 413 : 400,
                           "INVALID_MANIFEST", "The activity manifest is invalid.");
    RelayBroker::Manifest manifest;
    manifest.participantId = activityRequest.participantId;
    manifest.runId = activityRequest.runId;
    manifest.submissionId = activityRequest.requestId;
    manifest.activityId = activityRequest.activityId;
    manifest.totalBytes = static_cast<uint32_t>(bytes);
    manifest.crc32 = crc;
    RelayBroker::SubmissionKey key{manifest.participantId, manifest.runId,
                                   manifest.submissionId};
    return progressResponse(relay_.beginSubmission(manifest), key);
  }

  if (operation.rfind("chunk/", 0) == 0 && request.method == "PUT") {
    uint32_t index = 0;
    if (!pathIndex(operation, "chunk/", index))
      return hardwareError(400, "INVALID_CHUNK", "The chunk index is invalid.");
    std::array<uint8_t, Relay::ChunkBytes> bytes{};
    size_t size = 0;
    uint32_t crc = 0;
    if (!decodeHex(body.str("data"), bytes, size) ||
        !readCrc(body.str("crc32"), crc) || chunkCrc(bytes.data(), size) != crc)
      return hardwareError(422, "CHECKSUM_MISMATCH", "The chunk checksum is invalid.");
    return progressResponse(relay_.pushChunk(key, index, bytes.data(), size, crc), key);
  }

  if (operation == "finish" && request.method == "POST") {
    if (activity) {
      if (!teacher) return denied();
      return makeResponse(relay_.finishSubmission(key));
    }
    if (teacher) return denied();
    const auto result = relay_.finishSubmission(key);
    if (result != RelayBroker::Result::Ok && result != RelayBroker::Result::Duplicate)
      return brokerError(result);
    admission_.release(run_.classroom(), participant, request.nowMs, "upload");
    return hardwareReply(200, Json::object().set("ok", Json(true)));
  }

  if (operation == "receipt" && request.method == "GET") {
    if (activity || teacher) return denied();
    RelayBroker::Manifest manifest;
    const auto result = relay_.getManifest(key, manifest);
    if (result != RelayBroker::Result::Ok) return brokerError(result);
    return hardwareReply(200, manifestJson(manifest, relay_.verified(key) ? "received" : "pending"));
  }

  if (operation == "manifest" && request.method == "GET") {
    if (activity && teacher) return denied();
    if (submission && !teacher) return denied();
    RelayBroker::Manifest manifest;
    const auto result = relay_.getManifest(key, manifest);
    if (result != RelayBroker::Result::Ok) return brokerError(result);
    Json response = manifestJson(manifest, relay_.verified(key) ? "received" : "streaming");
    response.set("nextChunk", Json(static_cast<int>(relay_.nextRead(key))));
    return hardwareReply(200, response);
  }

  if (operation.rfind("chunk/", 0) == 0 && request.method == "GET") {
    if ((activity && teacher) || (submission && !teacher)) return denied();
    uint32_t index = 0;
    if (!pathIndex(operation, "chunk/", index))
      return hardwareError(400, "INVALID_CHUNK", "The chunk index is invalid.");
    std::array<uint8_t, Relay::ChunkBytes> bytes{};
    size_t size = 0;
    const auto result = relay_.readChunk(key, index, bytes.data(), bytes.size(), size);
    if (result != RelayBroker::Result::Ok) return brokerError(result);
    return hardwareReply(200, Json::object()
        .set("index", Json(static_cast<int>(index)))
        .set("data", Json::makeString(encodeHex(bytes.data(), size)))
        .set("crc32", Json::makeString(crcText(chunkCrc(bytes.data(), size)))));
  }

  if (operation.rfind("ack/", 0) == 0 && request.method == "POST") {
    if ((activity && teacher) || (submission && !teacher)) return denied();
    uint32_t index = 0;
    if (!pathIndex(operation, "ack/", index))
      return hardwareError(400, "INVALID_CHUNK", "The chunk index is invalid.");
    return makeResponse(relay_.acknowledgeChunk(key, index));
  }

  if (operation == "complete" && request.method == "POST") {
    if (!activity || teacher) return denied();
    RelayBroker::Manifest manifest;
    uint32_t crc = 0;
    if (!readCrc(body.str("crc32"), crc) ||
        relay_.getManifest(key, manifest) != RelayBroker::Result::Ok ||
        crc != manifest.crc32)
      return hardwareError(422, "CHECKSUM_MISMATCH", "The activity package checksum does not match.");
    const auto result = relay_.acknowledgeDelivery(key);
    if (result != RelayBroker::Result::Ok && result != RelayBroker::Result::Duplicate)
      return brokerError(result);
    if (result == RelayBroker::Result::Ok &&
        !admission_.release(run_.classroom(), participant, request.nowMs, "download"))
      return unavailable();
    return hardwareReply(200, Json::object().set("ok", Json(true)));
  }

  if (operation == "delivery" && request.method == "POST") {
    if (!submission || !teacher) return denied();
    RelayBroker::Manifest manifest;
    uint32_t crc = 0;
    if (!readCrc(body.str("crc32"), crc) ||
        relay_.getManifest(key, manifest) != RelayBroker::Result::Ok ||
        crc != manifest.crc32)
      return hardwareError(422, "CHECKSUM_MISMATCH", "The submission checksum does not match.");
    const auto result = relay_.acknowledgeDelivery(key);
    if (result != RelayBroker::Result::Ok && result != RelayBroker::Result::Duplicate)
      return brokerError(result);
    admission_.release(run_.classroom(), participant, request.nowMs, "upload");
    return hardwareReply(200, Json::object().set("ok", Json(true)));
  }

  return hardwareError(404, "ROUTE_NOT_FOUND", "Unknown relay operation.");
}

}  // namespace sntch
