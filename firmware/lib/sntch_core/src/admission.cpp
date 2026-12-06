#include "sntch/admission.hpp"

#include <algorithm>
#include <cctype>
#include <set>

namespace sntch {
namespace {

constexpr char StateFile[] = "/admission-v2.json";
constexpr char ClassroomRoute[] = "/api/v2/classroom";
constexpr char AdmissionRoute[] = "/api/v2/admission";
constexpr size_t MaxBody = 2048;
constexpr size_t MaxSnapshot = 48 * 1024;
constexpr size_t MaxReviews = 15;

bool identifier(const std::string& value, size_t max = 32) {
  return !value.empty() && value.size() <= max &&
      std::all_of(value.begin(), value.end(), [](unsigned char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
               (c >= '0' && c <= '9') || c == '-' || c == '_';
      });
}

bool hexDigest(const std::string& value) {
  return value.size() == 64 &&
      std::all_of(value.begin(), value.end(), [](unsigned char c) { return std::isxdigit(c); });
}

bool validName(const std::string& name) {
  return !name.empty() && name.size() <= 64 &&
      std::none_of(name.begin(), name.end(), [](unsigned char c) { return c < 32 || c == 127; }) &&
      name.find_first_not_of(' ') != std::string::npos;
}

bool secretFormat(const std::string& secret) {
  return secret.size() >= 32 && identifier(secret, 128);
}

bool digestEqual(const std::string& left, const std::string& right) {
  if (left.size() != right.size()) return false;
  unsigned diff = 0;
  for (size_t i = 0; i < left.size(); ++i) diff |= left[i] ^ right[i];
  return diff == 0;
}

std::string upper(std::string value) {
  for (char& c : value) c = static_cast<char>(std::toupper(static_cast<unsigned char>(c)));
  return value;
}

std::string token(const Request& r) {
  const std::string prefix = "Bearer ";
  return r.auth.compare(0, prefix.size(), prefix) == 0 ? r.auth.substr(prefix.size()) : "";
}

bool purposeAllowed(const std::string& purpose) {
  return purpose == "download" || purpose == "upload";
}

Response send(int code, const Json& body) {
  Response out;
  out.status = code;
  out.body = body.dump();
  return out;
}

Response error(int code, const char* kind, const char* message) {
  Json detail = Json::object().set("code", Json::makeString(kind)).set("message", Json::makeString(message));
  return send(code, Json::object().set("ok", Json(false)).set("error", detail));
}

Response invalid() { return error(400, "BAD_REQUEST", "Invalid or missing request fields."); }
Response storageError() { return error(503, "STORAGE_UNAVAILABLE", "Admission storage is unavailable."); }
Response unauthenticated() { return error(401, "ADMISSION_REQUIRED", "Valid admission credential required."); }
Response unknown() { return error(404, "NOT_FOUND", "Unknown endpoint."); }
Response success() { return send(200, Json::object().set("ok", Json(true))); }

bool list(const Json& value, const char* key, size_t maximum, const Json*& array) {
  array = value.find(key);
  return array && array->isArray() && array->items.size() <= maximum;
}

bool flag(const Json& value, const char* key, bool& out) {
  const auto* field = value.find(key);
  if (!field || !field->isBool()) return false;
  out = field->boolean;
  return true;
}

}  // namespace

Admission::Admission(Storage* storage, RandomToken randomToken, Digest digest)
    : storage_(storage), randomToken_(std::move(randomToken)), digest_(std::move(digest)) {}

Admission::Room* Admission::findRoom(const std::string& id) {
  for (auto& room : rooms_) if (room.id == id) return &room;
  return nullptr;
}

const Admission::Room* Admission::findRoom(const std::string& id) const {
  for (const auto& room : rooms_) if (room.id == id) return &room;
  return nullptr;
}

Admission::Member* Admission::member(Room& room, const std::string& profile) {
  for (auto& m : room.members) if (m.id.profile == profile) return &m;
  return nullptr;
}

const Admission::Member* Admission::member(const Room& room, const std::string& profile) {
  for (const auto& m : room.members) if (m.id.profile == profile) return &m;
  return nullptr;
}

bool Admission::conflicts(const Room& room, const Identity& id, bool includePending) {
  for (const auto& m : room.members) {
    if (!m.revoked && m.id.profile != id.profile &&
        (m.id.number == id.number || m.id.device == id.device)) return true;
  }
  if (includePending) for (const auto& review : room.reviews) {
    if (review.id.profile == id.profile || review.id.number == id.number || review.id.device == id.device)
      return true;
  }
  return false;
}

const char* Admission::reviewReason(const Room& room, const Identity& id) {
  if (conflicts(room, id)) return "duplicate-identity";
  for (const auto& review : room.reviews) {
    if (review.id.digest == id.digest) continue;
    if (review.id.profile == id.profile || review.id.number == id.number || review.id.device == id.device)
      return "duplicate-identity";
  }
  const auto* prior = member(room, id.profile);
  if (prior && prior->revoked) return "revoked-authorization";
  if (prior && prior->id.device != id.device) return "changed-device";
  if (prior) return "identity-review";
  return "manual-approval";
}

bool Admission::hasSeat(const Room& room, const std::string& profile) {
  size_t occupied = 0;
  for (const auto& m : room.members) {
    if (!m.revoked && m.id.profile != profile) ++occupied;
  }
  return occupied < MaxParticipants;
}

Json Admission::encodeIdentity(const Identity& id) {
  return Json::object().set("profileId", Json::makeString(id.profile))
      .set("installationId", Json::makeString(id.device))
      .set("studentNumber", Json::makeString(id.number))
      .set("credentialDigest", Json::makeString(id.digest));
}

bool Admission::decodeIdentity(const Json& value, Identity& id) {
  id = {value.str("profileId"), value.str("installationId"), value.str("studentNumber"), value.str("credentialDigest")};
  return identifier(id.profile) && identifier(id.device) && identifier(id.number, 32) &&
      id.number == upper(id.number) && hexDigest(id.digest);
}

bool Admission::load() {
  rooms_.clear();
  grants_.clear();
  active_.clear();
  healthy_ = storage_ && randomToken_ && digest_;
  if (!healthy_) return false;
  if (!storage_->exists(StateFile)) return save();
  return healthy_ = loadState(storage_->read(StateFile));
}

bool Admission::loadState(const std::string& raw) {
  Json envelope;
  if (raw.empty() || raw.size() > MaxSnapshot || !parseJson(raw, envelope)) return false;
  const std::string payload = envelope.str("payload");
  const std::string tag = envelope.str("sha256");
  if (!hexDigest(tag) || !digestEqual(digest_(payload), tag)) return false;

  Json root;
  const Json* rooms;
  if (!parseJson(payload, root) || root.num("version") != 1 || !list(root, "rooms", MaxClassrooms, rooms)) return false;
  active_ = root.str("activeClassroom");
  for (const auto& j : rooms->items) {
    Room room;
    room.id = j.str("classroomId");
    room.owner = j.str("owner");
    room.name = j.str("name");
    room.code = j.str("code");
    const Json* members;
    const Json* reviews;
    const Json* queue;
    if (!flag(j, "enrollmentOpen", room.enrollmentOpen) || !flag(j, "autoApprove", room.autoApprove) ||
        !list(j, "members", MaxParticipants, members) || !list(j, "reviews", MaxReviews, reviews) ||
        !list(j, "queue", MaxParticipants, queue)) return false;
    for (const auto& entry : members->items) {
      Member m;
      if (!decodeIdentity(entry, m.id) || !flag(entry, "revoked", m.revoked)) return false;
      room.members.push_back(std::move(m));
    }
    for (const auto& entry : reviews->items) {
      Review review;
      if (!decodeIdentity(entry, review.id)) return false;
      room.reviews.push_back(std::move(review));
    }
    for (const auto& entry : queue->items) {
      room.queue.push_back({entry.str("profileId"), entry.str("purpose")});
    }
    rooms_.push_back(std::move(room));
  }
  return validState();
}

bool Admission::validState() const {
  if (!active_.empty() && !findRoom(active_)) return false;
  std::set<std::string> rooms, codes, credentials;
  for (const auto& room : rooms_) {
    if (!identifier(room.id) || !identifier(room.owner) || !validName(room.name) ||
        room.code.compare(0, 4, "SNT-") != 0 || room.code.size() != 12 || !identifier(room.code, 12) ||
        !rooms.insert(room.id).second || !codes.insert(room.code).second) return false;
    std::set<std::string> profiles, devices, numbers, queued;
    std::set<std::pair<std::string, std::string>> reviewed;
    for (const auto& m : room.members) {
      if (!profiles.insert(m.id.profile).second || !credentials.insert(m.id.digest).second) return false;
      if (!m.revoked && (!devices.insert(m.id.device).second || !numbers.insert(m.id.number).second)) return false;
    }
    for (const auto& review : room.reviews) {
      if (!reviewed.emplace(review.id.profile, review.id.device).second ||
          !credentials.insert(review.id.digest).second) return false;
    }
    for (const auto& q : room.queue) {
      const auto* m = member(room, q.profile);
      if (!m || m->revoked || !purposeAllowed(q.purpose) || !queued.insert(q.profile).second) return false;
    }
  }
  return true;
}

bool Admission::save() {
  if (!healthy_) return false;
  Json rooms = Json::array();
  for (const auto& room : rooms_) {
    Json members = Json::array(), reviews = Json::array(), queue = Json::array();
    for (const auto& m : room.members) members.push(encodeIdentity(m.id).set("revoked", Json(m.revoked)));
    for (const auto& review : room.reviews) reviews.push(encodeIdentity(review.id));
    for (const auto& q : room.queue) {
      queue.push(Json::object().set("profileId", Json::makeString(q.profile))
                 .set("purpose", Json::makeString(q.purpose)));
    }
    rooms.push(Json::object().set("classroomId", Json::makeString(room.id))
               .set("owner", Json::makeString(room.owner)).set("name", Json::makeString(room.name))
               .set("code", Json::makeString(room.code)).set("enrollmentOpen", Json(room.enrollmentOpen))
               .set("autoApprove", Json(room.autoApprove)).set("members", members).set("reviews", reviews)
               .set("queue", queue));
  }
  const std::string payload = Json::object().set("version", Json(1))
      .set("activeClassroom", Json::makeString(active_)).set("rooms", rooms).dump();
  const auto tag = digest_(payload);
  const auto record = Json::object().set("payload", Json::makeString(payload))
      .set("sha256", Json::makeString(tag)).dump();
  // A failed commit stops admission until restart. No changed in-memory state
  // can authorize transfers when the corresponding disk write is uncertain.
  return healthy_ = hexDigest(tag) && record.size() <= MaxSnapshot && storage_->writeAtomic(StateFile, record);
}

Json Admission::status() const {
  const auto* room = healthy_ ? findRoom(active_) : nullptr;
  int participants = 0;
  if (room) for (const auto& m : room->members) if (!m.revoked) ++participants;
  const size_t count = room ? room->queue.size() : 0;
  return Json::object().set("ok", Json(healthy_))
      .set("classroomId", Json::makeString(room ? room->id : ""))
      .set("classroomCode", Json::makeString(room ? room->code : ""))
      .set("enrollmentOpen", Json(room && room->enrollmentOpen))
      .set("autoApprove", Json(!room || room->autoApprove))
      .set("participants", Json(participants))
      .set("active", Json(static_cast<int>(std::min(count, ActiveSlots))))
      .set("waiting", Json(static_cast<int>(count > ActiveSlots ? count - ActiveSlots : 0)))
      .set("pending", Json(static_cast<int>(room ? room->reviews.size() : 0)));
}

bool Admission::isMember(const std::string& classroomId, const std::string& profileId) const {
  if (!healthy_) return false;
  const auto* room = findRoom(classroomId);
  const auto* m = room ? member(*room, profileId) : nullptr;
  return m && !m->revoked;
}

void Admission::refreshQueue(Room& room, Ms now) {
  for (size_t i = 0; i < room.queue.size(); ++i) {
    auto& q = room.queue[i];
    const bool active = i < ActiveSlots;
    if (!q.deadline || q.active != active) {
      q.deadline = now + (active ? LeaseMs : WaitingMs);
      q.hardDeadline = active ? now + MaxLeaseMs : 0;
    }
    q.active = active;
  }
}

void Admission::removeFromQueue(Room& room, const std::string& profile) {
  auto& queue = room.queue;
  queue.erase(std::remove_if(queue.begin(), queue.end(), [&](const QueueEntry& q) {
    return q.profile == profile;
  }), queue.end());
}

bool Admission::tick(Ms now) {
  if (!healthy_) return false;
  grants_.erase(std::remove_if(grants_.begin(), grants_.end(), [&](const Grant& g) {
    return now >= g.expires;
  }), grants_.end());
  auto* room = findRoom(active_);
  if (!room) return true;
  auto& queue = room->queue;
  const size_t oldSize = queue.size();
  queue.erase(std::remove_if(queue.begin(), queue.end(), [&](const QueueEntry& q) {
    return q.deadline && now >= q.deadline;
  }), queue.end());
  refreshQueue(*room, now);
  return oldSize == queue.size() || save();
}

bool Admission::resetLeases() {
  if (!healthy_) return false;
  auto* room = findRoom(active_);
  if (room) {
    for (auto& q : room->queue) {
      q.deadline = 0;
      q.active = false;
      q.hardDeadline = 0;
    }
  }
  return true;
}

bool Admission::closeActive() {
  if (!healthy_) return false;
  if (active_.empty()) return true;
  if (auto* room = findRoom(active_)) {
    room->enrollmentOpen = false;
    room->queue.clear();
    room->reviews.clear();
  }
  grants_.clear();
  active_.clear();
  return save();
}

bool Admission::release(const std::string& classroomId, const std::string& profileId, Ms now,
                        const std::string& purpose) {
  if (!healthy_ || classroomId != active_) return false;
  auto* room = findRoom(classroomId);
  if (!room) return false;
  auto& queue = room->queue;
  const auto pos = std::find_if(queue.begin(), queue.end(), [&](const QueueEntry& q) {
    return q.profile == profileId && (purpose.empty() || (q.active && q.purpose == purpose));
  });
  if (pos == queue.end()) return true;
  queue.erase(pos);
  refreshQueue(*room, now);
  return save();
}

bool Admission::authorize(const Request& request, std::string& classroomId, std::string& profileId,
                          bool requireSlot, const std::string& purpose) {
  classroomId.clear();
  profileId.clear();
  if (!tick(request.nowMs)) return false;
  auto* room = findRoom(active_);
  const auto secret = token(request);
  if (!room || !secretFormat(secret)) return false;
  const std::string hash = digest_(secret);
  for (const auto& m : room->members) {
    if (m.revoked || !digestEqual(hash, m.id.digest)) continue;
    if (requireSlot) {
      auto q = std::find_if(room->queue.begin(), room->queue.end(), [&](const QueueEntry& entry) {
        return entry.profile == m.id.profile && entry.active && (purpose.empty() || entry.purpose == purpose);
      });
      if (q == room->queue.end()) return false;
      q->deadline = std::min(request.nowMs + LeaseMs, q->hardDeadline);
    }
    classroomId = room->id;
    profileId = m.id.profile;
    return true;
  }
  return false;
}

std::string Admission::issueCode() {
  for (int attempt = 0; attempt < 4; ++attempt) {
    const auto random = randomToken_();
    if (!secretFormat(random)) break;
    const auto code = "SNT-" + upper(random.substr(0, 8));
    const bool exists = std::any_of(rooms_.begin(), rooms_.end(), [&](const Room& room) {
      return room.code == code;
    });
    if (!exists) return code;
  }
  return {};
}

void Admission::approve(Room& room, const Identity& id) {
  auto* prior = member(room, id.profile);
  removeFromQueue(room, id.profile);
  if (prior) {
    *prior = Member{id, false};
    return;
  }
  // A teacher-reviewed replacement can reassign a seat from a revoked record.
  // The removed credential remains unusable because no member matches it.
  if (room.members.size() == MaxParticipants) {
    const auto revoked = std::find_if(room.members.begin(), room.members.end(), [](const Member& m) {
      return m.revoked;
    });
    if (revoked != room.members.end()) room.members.erase(revoked);
  }
  room.members.push_back({id, false});
}

Response Admission::handle(const Request& request, const std::string& teacherProfile) {
  if (!healthy_) return storageError();
  if (request.body.size() > MaxBody) return error(413, "PAYLOAD_TOO_LARGE", "Limit is 2048 bytes.");
  if (!tick(request.nowMs)) return storageError();
  Json body = Json::object();
  if (!request.body.empty() && (!parseJson(request.body, body) || !body.isObject())) return invalid();
  if (request.path == ClassroomRoute || request.path.compare(0, sizeof ClassroomRoute, "/api/v2/classroom/") == 0) {
    if (!identifier(teacherProfile)) return error(401, "TEACHER_REQUIRED", "Teacher authorization required.");
    return teacher(request, teacherProfile, body);
  }
  if (request.path == AdmissionRoute || request.path.compare(0, sizeof AdmissionRoute, "/api/v2/admission/") == 0) {
    return student(request, body);
  }
  return unknown();
}

Response Admission::teacher(const Request& request, const std::string& owner, const Json& body) {
  auto* room = findRoom(active_);
  const auto path = request.path.substr(sizeof ClassroomRoute - 1);
  if (path.empty() && request.method == "GET") {
    Json all = Json::array(), reviews = Json::array(), members = Json::array();
    for (const auto& r : rooms_) {
      if (r.owner != owner) continue;
      all.push(Json::object().set("classroomId", Json::makeString(r.id))
               .set("name", Json::makeString(r.name)).set("classroomCode", Json::makeString(r.code)));
    }
    if (room && room->owner == owner) {
      for (const auto& r : room->reviews) {
        reviews.push(Json::object().set("profileId", Json::makeString(r.id.profile))
                     .set("installationId", Json::makeString(r.id.device))
                     .set("studentNumber", Json::makeString(r.id.number))
                     .set("reason", Json::makeString(reviewReason(*room, r.id))));
      }
      for (const auto& m : room->members) {
        members.push(Json::object().set("profileId", Json::makeString(m.id.profile))
                     .set("installationId", Json::makeString(m.id.device))
                     .set("studentNumber", Json::makeString(m.id.number)).set("revoked", Json(m.revoked)));
      }
    }
    Json current = room && room->owner != owner ? Json::object().set("ok", Json(true)) : status();
    return send(200, current.set("classrooms", all).set("reviews", reviews).set("members", members));
  }
  if (request.method != "POST") return error(405, "METHOD_NOT_ALLOWED", "Use POST.");
  if (path.empty()) {
    const auto id = body.str("classroomId"), name = body.str("name");
    if (!identifier(id) || !validName(name)) return invalid();
    if (const auto* existing = findRoom(id)) {
      if (existing->owner != owner || existing->name != name)
        return error(409, "CLASSROOM_CONFLICT", "Classroom identifier already in use.");
      return send(200, Json::object().set("ok", Json(true)).set("classroomId", Json::makeString(id))
                  .set("classroomCode", Json::makeString(existing->code)));
    }
    if (rooms_.size() == MaxClassrooms) return error(409, "CLASSROOM_LIMIT", "Classroom storage is full.");
    const auto code = issueCode();
    if (code.empty()) return error(503, "ENTROPY_UNAVAILABLE", "Could not generate classroom code.");
    Room created;
    created.id = id;
    created.owner = owner;
    created.name = name;
    created.code = code;
    rooms_.push_back(std::move(created));
    return save() ? send(201, Json::object().set("ok", Json(true)).set("classroomId", Json::makeString(id))
                        .set("classroomCode", Json::makeString(code))) : storageError();
  }
  if (path == "/open") {
    const auto id = body.str("classroomId");
    if (!identifier(id)) return invalid();
    auto* target = findRoom(id);
    if (!target || target->owner != owner) return error(404, "CLASSROOM_NOT_FOUND", "Classroom unavailable.");
    if (active_ != id) {
      if (room && room->owner != owner) return error(409, "CLASSROOM_BUSY", "Another classroom owns this device.");
      if (room) room->enrollmentOpen = false;
      active_ = id;
      grants_.clear();
      resetLeases();
      if (!save()) return storageError();
    }
    return send(200, status());
  }
  if (!room || room->owner != owner) return error(409, "CLASSROOM_REQUIRED", "Open a classroom first.");
  if (path == "/policy") {
    bool enrollment = room->enrollmentOpen, automatic = room->autoApprove;
    if ((!body.has("enrollmentOpen") && !body.has("autoApprove")) ||
        (body.has("enrollmentOpen") && !flag(body, "enrollmentOpen", enrollment)) ||
        (body.has("autoApprove") && !flag(body, "autoApprove", automatic))) return invalid();
    if (enrollment != room->enrollmentOpen || automatic != room->autoApprove) {
      room->enrollmentOpen = enrollment;
      room->autoApprove = automatic;
      if (!enrollment) grants_.clear();
      if (!save()) return storageError();
    }
    return send(200, status());
  }
  if (path == "/rotate-code") {
    auto next = issueCode();
    if (next.empty()) return error(503, "ENTROPY_UNAVAILABLE", "Could not generate classroom code.");
    room->code = std::move(next);
    return save() ? send(200, status()) : storageError();
  }
  const auto profile = body.str("profileId");
  const auto device = body.str("installationId");
  if (path == "/grant") {
    const auto number = upper(body.str("studentNumber"));
    if (!identifier(profile) || !identifier(device) || !identifier(number, 32)) return invalid();
    if (!room->enrollmentOpen) return error(409, "ENROLLMENT_CLOSED", "Open enrollment to issue grants.");
    const auto* prior = member(*room, profile);
    if (prior && !prior->revoked && prior->id.device == device && prior->id.number == number)
      return error(409, "ALREADY_RECOGNIZED", "Use the existing installation credential.");
    for (const auto& review : room->reviews) {
      if (review.id.profile == profile && review.id.device == device)
        return error(409, "REVIEW_EXISTS", "This installation already has a pending review.");
    }
    const auto outstanding = std::find_if(grants_.begin(), grants_.end(), [&](const Grant& grant) {
      return grant.classroom == active_ && grant.id.profile == profile && grant.id.device == device;
    });
    if (outstanding != grants_.end() && outstanding->id.number != number)
      return error(409, "GRANT_CONFLICT", "A different request already has a grant.");
    if (outstanding == grants_.end() && grants_.size() >= MaxParticipants)
      return error(409, "GRANT_LIMIT", "Too many unclaimed grants.");
    Grant* grant;
    if (outstanding != grants_.end()) {
      grant = &*outstanding;
    } else {
      auto secret = randomToken_();
      if (!secretFormat(secret)) return error(503, "ENTROPY_UNAVAILABLE", "Could not generate grant.");
      auto hash = digest_(secret);
      if (!hexDigest(hash)) return error(503, "ENTROPY_UNAVAILABLE", "Could not protect grant.");
      for (const auto& existingRoom : rooms_) {
        for (const auto& m : existingRoom.members)
          if (digestEqual(m.id.digest, hash)) return error(503, "ENTROPY_UNAVAILABLE", "Could not generate unique grant.");
        for (const auto& r : existingRoom.reviews)
          if (digestEqual(r.id.digest, hash)) return error(503, "ENTROPY_UNAVAILABLE", "Could not generate unique grant.");
      }
      for (const auto& g : grants_)
        if (digestEqual(g.id.digest, hash)) return error(503, "ENTROPY_UNAVAILABLE", "Could not generate unique grant.");
      grants_.push_back({room->id, std::move(secret), {profile, device, number, std::move(hash)},
                         request.nowMs + GrantMs});
      grant = &grants_.back();
    }
    return send(200, Json::object().set("ok", Json(true)).set("classroomId", Json::makeString(room->id))
                .set("profileId", Json::makeString(profile)).set("installationId", Json::makeString(device))
                .set("grant", Json::makeString(grant->secret))
                .set("expiresInMs", Json(static_cast<int>(grant->expires - request.nowMs))));
  }
  if (path == "/review") {
    bool decision;
    if (!identifier(profile) || !identifier(device) || !flag(body, "approve", decision)) return invalid();
    const auto pending = std::find_if(room->reviews.begin(), room->reviews.end(), [&](const Review& review) {
      return review.id.profile == profile && review.id.device == device;
    });
    if (pending == room->reviews.end()) {
      const auto* current = member(*room, profile);
      if (decision && current && !current->revoked && current->id.device == device) return success();
      return error(404, "REVIEW_NOT_FOUND", "No matching pending review.");
    }
    if (decision) {
      if (conflicts(*room, pending->id))
        return error(409, "DUPLICATE_IDENTITY", "Revoke the conflicting authorization before approval.");
      if (!hasSeat(*room, profile))
        return error(409, "PARTICIPANT_LIMIT", "Classroom has reached its participant limit.");
      approve(*room, pending->id);
      refreshQueue(*room, request.nowMs);
    }
    room->reviews.erase(pending);
    return save() ? success() : storageError();
  }
  if (path == "/revoke") {
    if (!identifier(profile)) return invalid();
    auto* m = member(*room, profile);
    if (!m) return error(404, "MEMBER_NOT_FOUND", "No matching classroom member.");
    if (m->revoked) return success();
    m->revoked = true;
    removeFromQueue(*room, profile);
    room->reviews.erase(std::remove_if(room->reviews.begin(), room->reviews.end(), [&](const Review& review) {
      return review.id.profile == profile;
    }), room->reviews.end());
    grants_.erase(std::remove_if(grants_.begin(), grants_.end(), [&](const Grant& grant) {
      return grant.id.profile == profile;
    }), grants_.end());
    refreshQueue(*room, request.nowMs);
    return save() ? success() : storageError();
  }
  return unknown();
}

Json Admission::studentState(const Room& room, const Identity& id) const {
  Json out = Json::object().set("ok", Json(true))
      .set("classroomId", Json::makeString(room.id)).set("classroomCode", Json::makeString(room.code))
      .set("profileId", Json::makeString(id.profile)).set("installationId", Json::makeString(id.device))
      .set("admission", Json::makeString("authorized")).set("queueState", Json::makeString("none"));
  for (size_t i = 0; i < room.queue.size(); ++i) {
    const auto& q = room.queue[i];
    if (q.profile == id.profile) {
      out.set("queueState", Json::makeString(q.active ? "active" : "waiting"))
          .set("purpose", Json::makeString(q.purpose))
          .set("position", Json(q.active ? 0 : static_cast<int>(i - ActiveSlots + 1)));
      break;
    }
  }
  return out;
}

Response Admission::join(const Json& body, const std::string& hash) {
  auto* room = findRoom(active_);
  const auto classroom = body.str("classroomId"), profile = body.str("profileId"), device = body.str("installationId");
  if (!identifier(classroom) || !identifier(profile) || !identifier(device)) return invalid();
  if (!room || classroom != room->id) return unauthenticated();
  const auto pending = [&](const Review& review) {
    return review.id.profile == profile && review.id.device == device;
  };
  const auto review = std::find_if(room->reviews.begin(), room->reviews.end(), pending);
  const auto* prior = member(*room, profile);
  if (prior && prior->id.device == device && digestEqual(hash, prior->id.digest)) {
    if (prior->revoked) return error(403, "AUTHORIZATION_REVOKED", "This installation credential was revoked.");
    return send(200, studentState(*room, prior->id));
  }
  const auto pendingResponse = [&](const Identity& id) {
    return send(202, Json::object().set("ok", Json(true)).set("admission", Json::makeString("pending"))
                .set("reason", Json::makeString(reviewReason(*room, id))));
  };
  if (review != room->reviews.end() && digestEqual(hash, review->id.digest)) return pendingResponse(review->id);
  const auto grant = std::find_if(grants_.begin(), grants_.end(), [&](const Grant& candidate) {
    return candidate.classroom == room->id && candidate.id.profile == profile &&
           candidate.id.device == device && digestEqual(hash, candidate.id.digest);
  });
  if (grant == grants_.end() || !room->enrollmentOpen) return unauthenticated();
  const auto id = grant->id;
  if (!prior && room->members.size() < MaxParticipants && !conflicts(*room, id, true) && room->autoApprove) {
    approve(*room, id);
    grants_.erase(grant);
    return save() ? send(201, studentState(*room, id)) : storageError();
  }
  if (review != room->reviews.end()) return error(409, "REVIEW_EXISTS", "This request is already under review.");
  if (room->reviews.size() == MaxReviews) return error(409, "REVIEW_LIMIT", "Pending reviews are full.");
  room->reviews.push_back({id});
  grants_.erase(grant);
  return save() ? pendingResponse(id) : storageError();
}

Response Admission::student(const Request& request, const Json& body) {
  auto* room = findRoom(active_);
  const auto path = request.path.substr(sizeof AdmissionRoute - 1);
  const auto secret = token(request);
  if (!room || !secretFormat(secret)) return unauthenticated();
  const auto hash = digest_(secret);
  if (!hexDigest(hash)) return unauthenticated();
  if (path == "/join" && request.method == "POST") return join(body, hash);

  Member* current = nullptr;
  for (auto& m : room->members) {
    if (digestEqual(hash, m.id.digest)) {
      if (m.revoked) return error(403, "AUTHORIZATION_REVOKED", "This installation credential was revoked.");
      current = &m;
      break;
    }
  }
  if (!current && path.empty() && request.method == "GET") {
    for (const auto& review : room->reviews) {
      if (digestEqual(hash, review.id.digest))
        return send(202, Json::object().set("ok", Json(true)).set("admission", Json::makeString("pending"))
                    .set("reason", Json::makeString(reviewReason(*room, review.id))));
    }
  }
  if (!current) return unauthenticated();
  if (path.empty() && request.method == "GET") return send(200, studentState(*room, current->id));
  if (request.method != "POST") return error(405, "METHOD_NOT_ALLOWED", "Use POST.");
  if (path == "/cancel") {
    return release(room->id, current->id.profile, request.nowMs) ? send(200, studentState(*room, current->id))
                                                                  : storageError();
  }
  if (path == "/queue") {
    const auto purpose = body.str("purpose");
    if (!purposeAllowed(purpose)) return invalid();
    for (const auto& q : room->queue) {
      if (q.profile != current->id.profile) continue;
      if (q.purpose != purpose) return error(409, "ALREADY_QUEUED", "Cancel the current request first.");
      return send(q.active ? 200 : 202, studentState(*room, current->id));
    }
    if (room->queue.size() == ActiveSlots + WaitingSlots)
      return error(409, "QUEUE_FULL", "The transfer queue is full.");
    room->queue.push_back({current->id.profile, purpose});
    refreshQueue(*room, request.nowMs);
    return save() ? send(room->queue.back().active ? 200 : 202, studentState(*room, current->id))
                  : storageError();
  }
  return unknown();
}

}  // namespace sntch
