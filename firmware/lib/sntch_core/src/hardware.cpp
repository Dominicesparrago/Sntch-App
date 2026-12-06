#include "sntch/hardware.hpp"

#include <cstring>
#include <utility>

namespace sntch {
namespace {
constexpr const char* Prefix = "/api/v2/";

bool under(const std::string& route, const char* path) {
  const auto n = std::strlen(path);
  return route.compare(0, n, path) == 0 && (route.size() == n || route[n] == '/');
}

const char* recoveryName(RecoveryState state) {
  switch (state) {
    case RecoveryState::Active: return "active";
    case RecoveryState::Pending: return "pending";
    case RecoveryState::Expired: return "expired";
    case RecoveryState::StorageError: return "storageError";
    default: return "idle";
  }
}

Response unavailable() {
  return hardwareError(507, "STORAGE_UNAVAILABLE", "Controller storage requires attention.");
}
bool adminProof(const std::string& header, const std::string& key) {
  if (key.size() != 64 || header.size() != 7 + key.size() || header.compare(0, 7, "Bearer "))
    return false;
  unsigned diff = 0;
  for (size_t i = 0; i < key.size(); ++i)
    diff |= static_cast<unsigned char>(key[i] ^ header[i + 7]);
  return diff == 0;
}

Response denied() {
  return hardwareError(401, "AUTH_REQUIRED", "An authorized teacher or participant is required.");
}
}

Hardware::Hardware(Storage& storage, Storage& trust, std::string hardwareId, std::string pin,
                   HardwareAuth::Random random, HardwareAuth::Digest digest, std::string adminKey)
    : id_(std::move(hardwareId)), adminKey_(std::move(adminKey)), admission_(&storage, random, digest),
      auth_(trust, std::move(pin), std::move(random), digest), run_(storage),
      packages_(storage), recovery_(storage, std::move(digest)) {}

bool Hardware::load(uint32_t resetReason) {
  relay_.reset();
  pairingOnly_ = false;
  healthy_ = auth_.load() && admission_.load() && run_.load() && recovery_.load(resetReason);
  if (healthy_ && recovery_.state() == RecoveryState::Pending &&
      (recovery_.owner() != auth_.owner() || recovery_.classroom() != admission_.activeClassroom())) {
    healthy_ = recovery_.shutdown();
    auth_.requireFreshInvitation();
  }
  if (healthy_ && recovery_.state() != RecoveryState::Pending &&
      !admission_.activeClassroom().empty()) {
    healthy_ = admission_.closeActive();
    if (healthy_ && run_.scheduled() && !run_.completeState())
      healthy_ = run_.complete().status == 200;
  }
  if (healthy_ && recovery_.state() == RecoveryState::Expired) auth_.requireFreshInvitation();
  record("boot", 0, healthy_ ? 200 : 503);
  return healthy_;
}

bool Hardware::loadPairingOnly() {
  healthy_ = false;
  pairingOnly_ = auth_.load();
  return pairingOnly_;
}

void Hardware::tick(Ms now) {
  if (action_ != Action::None || (!pairingOnly_ && !healthy())) return;
  if (auth_.tick(now)) record("teacherSessionExpired", now, 401);
  if (!pairingOnly_ && recovery_.state() != RecoveryState::Pending && !admission_.tick(now))
    healthy_ = false;
}

void Hardware::diagnostics(unsigned stations, unsigned heap, uint64_t used, uint64_t total) {
  stations_ = stations;
  heap_ = heap;
  used_ = used;
  total_ = total;
}

uint64_t Hardware::wall(Ms now) const {
  return clockWall_ && now >= clockUptime_ ? clockWall_ + now - clockUptime_ : 0;
}

Json Hardware::status(Ms now, bool details) const {
  Json out = Json::object();
  out.set("protocol", Json(2));
  out.set("hardwareId", Json::makeString(id_));
  out.set("teacherConnected", Json(teacherAuthenticated(now)));
  out.set("recovery", Json::makeString(recoveryName(recovery_.state())));
  out.set("storageHealthy", Json(healthy()));
  out.set("phase", Json::makeString(run_.phase(wall(now))));
  if (details) {
    out.set("transferProgress", Json(now < progressUntil_ ? progress_ : -1));
    out.set("admission", admission_.status());
    out.set("run", run_.status());
    out.set("resetReason", Json::makeNumber(recovery_.resetReason()));
    out.set("recoveryDeadlineMs", Json::makeNumber(recovery_.deadlineMs()));
    out.set("associationCount", Json::makeNumber(stations_));
    out.set("freeHeapBytes", Json::makeNumber(heap_));
    out.set("storageUsedBytes", Json::makeNumber(used_));
    out.set("storageTotalBytes", Json::makeNumber(total_));
  }
  return out;
}

Response Hardware::recoveryRequest(const Request& request, const Json& body) {
  if (recovery_.state() == RecoveryState::Active)
    return hardwareReply(200, status(request.nowMs, true));
  const auto time = hardwareWallMs(body, "teacherTimeMs");
  // The paired teacher is the time authority. The client must persist its
  // last heartbeat/time anchor and use a monotonic elapsed-time source.
  const bool verifiable = time && body.flag("timeVerified");
  const auto result = recovery_.restore(auth_.owner(), time, verifiable, request.nowMs);
  switch (result) {
    case RecoveryResult::Restored:
      if (!admission_.resetLeases()) return unavailable();
      clockWall_ = time;
      clockUptime_ = request.nowMs;
      return hardwareReply(200, status(request.nowMs, true));
    case RecoveryResult::Expired:
    case RecoveryResult::UnverifiedTime:
      if ((run_.scheduled() && run_.complete().status != 200) ||
          !admission_.closeActive()) return unavailable();
      auth_.requireFreshInvitation();
      record("teacherFreshPairingRequired", request.nowMs, 410);
      return hardwareError(410, "FRESH_PAIRING_REQUIRED", "Recovery could not be verified. Pair again.");
    case RecoveryResult::WrongOwner: return denied();
    case RecoveryResult::StorageError: return unavailable();
    case RecoveryResult::NoSession:
      return hardwareError(409, "NO_RECOVERY", "There is no interrupted classroom to recover.");
  }
  return unavailable();
}

Response Hardware::packagesRequest(const Request& request, bool teacher) {
  PackageAccess access;
  access.teacher = teacher;
  access.run = run_.id();
  if (teacher) {
    access.classroom = run_.classroom();
  } else {
    if (!admission_.authorize(request, access.classroom, access.participant)) return denied();
    if (access.classroom != run_.classroom())
      return hardwareError(409, "CLASSROOM_MISMATCH", "No matching active run.");
    std::string checkedClassroom, checkedProfile;
    if (under(request.path, "/api/v2/packages/activity"))
      access.downloadLease = admission_.authorize(request, checkedClassroom, checkedProfile, true, "download");
    else if (run_.started(wall(request.nowMs)))
      access.uploadLease = admission_.authorize(request, checkedClassroom, checkedProfile, true, "upload");
  }
  const std::string activityPrefix = std::string(Prefix) + "packages/activity";
  if (under(request.path, activityPrefix.c_str()) &&
      !under(request.path, (activityPrefix + "/" + run_.activity()).c_str()))
    return hardwareError(404, "NO_ACTIVITY", "No matching activity in this run.");
  if (!run_.scheduled()) return hardwareError(409, "NO_RUN", "Configure an activity run first.");
  if (!teacher && request.method == "PUT" && under(request.path, "/api/v2/packages/submission") &&
      request.path.size() > 9 && request.path.compare(request.path.size() - 9, 9, "/manifest") == 0) {
    Json manifest;
    if (!parseJson(request.body, manifest) || manifest.str("runId") != run_.id())
      return hardwareError(409, "RUN_MISMATCH", "The submission must identify its original run.");
  }
  auto response = packages_.handle(request, access);
  if (response.status < 300 &&
      (request.method == "PUT" || (request.method == "POST" &&
       request.path.size() > 7 && request.path.compare(request.path.size() - 7, 7, "/commit") == 0))) {
    Json value;
    if (parseJson(response.body, value)) {
      const int total = value.integer("chunks");
      const int chunks = value.integer("nextChunk");
      if (total > 0 && chunks >= 0 && chunks <= total) {
        progress_ = chunks * 100 / total;
        progressUntil_ = request.nowMs + 5000;
      }
    }
  }
  if (!teacher && access.uploadLease && request.method == "POST" && response.status == 200 &&
      under(request.path, "/api/v2/packages/submission") &&
      request.path.size() > 7 && request.path.compare(request.path.size() - 7, 7, "/commit") == 0 &&
      !admission_.release(access.classroom, access.participant, request.nowMs, "upload"))
    return unavailable();
  return response;
}

Response Hardware::archiveRequest(const Request& request, const std::string& path) {
  if (path == "archive" && request.method == "GET") {
    return hardwareReply(200, Json::object().set("runs", run_.archive()));
  }
  const size_t classEnd = path.find('/', 8);
  if (classEnd == std::string::npos) return hardwareError(404, "NO_RUN", "Archive run unavailable.");
  const size_t runEnd = path.find('/', classEnd + 1);
  if (runEnd == std::string::npos || !under(path.substr(runEnd + 1), "packages/submission"))
    return hardwareError(404, "NO_RUN", "Archive run unavailable.");
  PackageAccess access;
  access.teacher = true;
  access.classroom = path.substr(8, classEnd - 8);
  access.run = path.substr(classEnd + 1, runEnd - classEnd - 1);
  if (!run_.archived(access.classroom, access.run))
    return hardwareError(404, "NO_RUN", "Archive run unavailable.");
  Request stored = request;
  stored.path = std::string(Prefix) + path.substr(runEnd + 1);
  return packages_.handle(stored, access);
}

void Hardware::record(const char* name, Ms now, int status) {
  events_[nextEvent_] = {name, now, status};
  nextEvent_ = (nextEvent_ + 1) % events_.size();
  if (eventCount_ < events_.size()) ++eventCount_;
}

Json Hardware::eventLog() const {
  Json list = Json::array();
  const auto start = (nextEvent_ + events_.size() - eventCount_) % events_.size();
  for (size_t i = 0; i < eventCount_; ++i) {
    const auto& event = events_[(start + i) % events_.size()];
    list.push(Json::object().set("event", Json::makeString(event.name))
        .set("uptimeMs", Json::makeNumber(event.time)).set("status", Json(event.status)));
  }
  return Json::object().set("events", list);
}

Response Hardware::handle(const Request& request) {
  const bool pairing = request.method == "POST" && request.path == "/api/v2/pair";
  const bool replacingTeacherSession = pairing && teacherAuthenticated(request.nowMs);
  const auto response = dispatch(request);
  if (response.status >= 500) {
    record("service", request.nowMs, response.status);
  } else if (response.status < 300 && request.method != "GET") {
    if (pairing) {
      record(replacingTeacherSession ? "teacherSessionReplaced" : "teacherPaired",
             request.nowMs, response.status);
    } else if (request.path == "/api/v2/logout") record("teacherLoggedOut", request.nowMs, response.status);
    else if (request.path == "/api/v2/recover") record("sessionRestored", request.nowMs, response.status);
    else if (request.path == "/api/v2/classroom/open") record("classroomOpened", request.nowMs, response.status);
    else if (request.path == "/api/v2/admission/join") record("admission", request.nowMs, response.status);
    else if (request.path == "/api/v2/run/ready") record("readyAcknowledged", request.nowMs, response.status);
    else if (request.path == "/api/v2/shutdown" || request.path == "/api/v2/admin/shutdown")
      record("shutdownRequested", request.nowMs, response.status);
    else if (request.path == "/api/v2/restart" || request.path == "/api/v2/admin/restart")
      record("restartRequested", request.nowMs, response.status);
  }
  return response;
}

Response Hardware::dispatch(const Request& request) {
  if (request.path.size() > 160 || request.body.size() > 4608)
    return hardwareError(413, "REQUEST_LIMIT", "Request exceeds the protocol limits.");
  const auto path = request.path.compare(0, std::strlen(Prefix), Prefix) == 0
      ? request.path.substr(std::strlen(Prefix)) : std::string();
  tick(request.nowMs);
  if (path == "capabilities" && request.method == "GET") {
    Json out = status(request.nowMs);
    out.set("participants", Json(int(Admission::MaxParticipants)));
    out.set("studentSlots", Json(int(Admission::ActiveSlots)));
    out.set("waitingSlots", Json(int(Admission::WaitingSlots)));
    out.set("chunkBytes", Json(int(Packages::ChunkBytes)));
    out.set("activityMaxBytes", Json(int(Packages::ActivityMaxBytes)));
    out.set("submissionMaxBytes", Json(int(Packages::SubmissionMaxBytes)));
    out.set("bleEnrollment", Json(false));
    out.set("teacherAssociationReserved", Json(false));
    out.set("pairingOnly", Json(pairingOnly_));
    return hardwareReply(200, out);
  }
  const bool adminRoute = under(path, "admin");
  const bool adminCredential = adminProof(request.auth, adminKey_);
  // Keep the administrator bearer in its own role domain. In particular,
  // never pass it through teacher or participant authorization on other paths.
  if (adminCredential && !adminRoute) return denied();
  if (pairingOnly_) {
    if (path == "pair" && request.method == "POST") return auth_.pair(request);
    if (path == "state" && request.method == "GET")
      return auth_.authorize(request) ? hardwareReply(200, status(request.nowMs, true)) : denied();
    if (path == "events" && request.method == "GET")
      return auth_.authorize(request) ? hardwareReply(200, eventLog()) : denied();
    return unavailable();
  }
  if (adminRoute) {
    if (!adminCredential) return denied();
    if (path == "admin/events" && request.method == "GET") return hardwareReply(200, eventLog());
    if (path == "admin/state" && request.method == "GET") {
      Json result = Json::object();
      result.set("protocol", Json(2));
      result.set("hardwareId", Json::makeString(id_));
      result.set("storageHealthy", Json(healthy()));
      result.set("associationCount", Json::makeNumber(stations_));
      result.set("freeHeapBytes", Json::makeNumber(heap_));
      result.set("storageUsedBytes", Json::makeNumber(used_));
      result.set("storageTotalBytes", Json::makeNumber(total_));
      result.set("resetReason", Json::makeNumber(recovery_.resetReason()));
      return hardwareReply(200, result);
    }
    if (request.method == "POST" && (path == "admin/restart" || path == "admin/shutdown")) {
      if (action_ != Action::None) return hardwareError(503, "SERVICE_STOPPING", "The controller is stopping.");
      // Maintenance stops leave the teacher's checkpoint and academic state intact.
      action_ = path == "admin/restart" ? Action::Restart : Action::Shutdown;
      return hardwareReply(202, Json::object());
    }
    return hardwareError(404, "ROUTE_NOT_FOUND", "Unknown administrator operation.");
  }
  if (!healthy()) return unavailable();
  if (action_ != Action::None)
    return hardwareError(503, "SERVICE_STOPPING", "The controller is stopping.");
  if (path == "pair" && request.method == "POST") return auth_.pair(request);
  const bool teacher = auth_.authorize(request);
  if (path == "state" && request.method == "GET")
    return teacher ? hardwareReply(200, status(request.nowMs, true)) : denied();
  if (path == "events" && request.method == "GET")
    return teacher ? hardwareReply(200, eventLog()) : denied();

  if (recovery_.state() != RecoveryState::Pending) {
    if (under(path, "relay")) return relayRequest(request, teacher, path.substr(6));
    if (under(path, "admission")) return admission_.handle(request, "");
    if (under(path, "packages")) return packagesRequest(request, teacher);
    if (under(path, "archive")) return teacher ? archiveRequest(request, path) : denied();
  }
  Json body = Json::object();
  if (!request.body.empty() && (!parseJson(request.body, body) || !body.isObject()))
    return hardwareError(400, "BAD_REQUEST", "Expected a JSON object.");
  if (path == "logout" && request.method == "POST") {
    if (!teacher) return denied();
    auth_.revoke();
    return hardwareReply(200, Json::object());
  }
  if (path == "recover" && request.method == "POST")
    return teacher ? recoveryRequest(request, body) : denied();

  if (recovery_.state() == RecoveryState::Pending)
    return hardwareError(423, "RECOVERY_PENDING", "The previous teacher must resolve recovery.");
  if ((path == "restart" || path == "shutdown") && request.method == "POST") {
    if (!teacher) return denied();
    if (path == "shutdown") {
      if ((run_.scheduled() && run_.complete().status != 200) ||
          !recovery_.shutdown() || !admission_.closeActive()) return unavailable();
      action_ = Action::Shutdown;
    } else {
      action_ = Action::Restart;
    }
    return hardwareReply(202, Json::object());
  }
  if (path == "heartbeat" && request.method == "POST") {
    if (!teacher) return denied();
    const auto sample = hardwareWallMs(body, "teacherTimeMs");
    if (!sample || !body.flag("timeVerified"))
      return hardwareError(400, "TIME_UNVERIFIED", "Supply a verified teacher time anchor.");
    const auto estimate = wall(request.nowMs);
    if (estimate && (sample + 5000 < estimate || sample > estimate + 5000))
      return hardwareError(409, "CLOCK_DISCONTINUITY", "Teacher time jumped outside the allowed tolerance.");
    const auto time = estimate ? estimate : sample;
    if (!admission_.activeClassroom().empty() &&
        !recovery_.heartbeat(auth_.owner(), admission_.activeClassroom(),
                             run_.classroom() == admission_.activeClassroom() ? run_.id() : "",
                             time, request.nowMs))
      return unavailable();
    clockWall_ = time;
    clockUptime_ = request.nowMs;
    return hardwareReply(200, status(request.nowMs, true));
  }
  if (under(path, "classroom")) {
    if (!teacher) return denied();
    if (path == "classroom/open" && run_.scheduled() && !run_.completeState() &&
        body.str("classroomId") != run_.classroom() && !admission_.activeClassroom().empty())
      return hardwareError(409, "RUN_ACTIVE", "Complete the active run before switching classrooms.");
    return admission_.handle(request, auth_.owner());
  }
  if (path == "run" && request.method == "PUT") {
    if (!teacher) return denied();
    if (recovery_.state() != RecoveryState::Active)
      return hardwareError(409, "HEARTBEAT_REQUIRED", "Establish the classroom time anchor first.");
    return run_.configure(admission_.activeClassroom(), body, wall(request.nowMs));
  }
  if (path == "run/complete" && request.method == "POST")
    return teacher ? run_.complete() : denied();
  if (path == "run" || path == "run/ready") {
    std::string classroom, profile;
    if ((!teacher || path == "run/ready") && !admission_.authorize(request, classroom, profile))
      return denied();
    if (!run_.scheduled() || (!teacher && classroom != run_.classroom()))
      return hardwareError(404, "NO_RUN", "No matching activity run is available.");
    if (path == "run" && request.method == "GET") {
      auto schedule = run_.status();
      if (!teacher) schedule.set("ready", Json());
      schedule.set("phase", Json::makeString(run_.phase(wall(request.nowMs))));
      return hardwareReply(200, std::move(schedule));
    }
    if (path == "run/ready" && request.method == "POST") {
      if (!packages_.hasDownloadAck(classroom, run_.id(), run_.activity(), profile))
        return hardwareError(409, "DOWNLOAD_ACK_REQUIRED", "Verify the package before marking ready.");
      auto result = run_.ready(profile, body);
      if (result.status == 200 && !admission_.release(classroom, profile, request.nowMs, "download"))
        return unavailable();
      return result;
    }
  }
  return hardwareError(404, "ROUTE_NOT_FOUND", "Unknown hardware route.");
}
}  // namespace sntch
