#include "sntch/hardware.hpp"

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <iostream>
#include <memory>
#include <vector>

using namespace sntch;

namespace {

int checks = 0;
constexpr uint64_t Wall = 1764330000000;
constexpr char Pin[] = "83720519";  // Host fixture only.
const std::string TeacherKey(64, 'a');
const std::string AdminKey(64, 'c');
const char* Activity = R"({"version":1,"bytes":3,"crc32":"6c652460","audience":"student"})";
const char* Submission = R"({"version":1,"bytes":3,"crc32":"6c652460","runId":"run-1"})";
const char* Chunk = R"({"data":"00ff00"})";
const char* Ack = R"({"crc32":"6c652460"})";

void check(bool result, const char* why) {
  ++checks;
  if (!result) {
    std::cerr << "Gateway check " << checks << " failed: " << why << '\n';
    std::exit(1);
  }
}

size_t arrayCount(const Json& json, const char* key) {
  const auto* field = json.find(key);
  if (!field || !field->isArray()) {
    std::cerr << "Expected list " << key << ", got " << json.dump() << '\n';
    check(false, "expected array in response");
  }
  return field->items.size();
}

uint32_t crcBytes(const uint8_t* bytes, size_t size) {
  uint32_t crc = 0xffffffffu;
  for (size_t i = 0; i < size; ++i) {
    crc ^= bytes[i];
    for (unsigned bit = 0; bit < 8; ++bit)
      crc = (crc >> 1) ^ ((crc & 1u) ? 0xedb88320u : 0u);
  }
  return crc ^ 0xffffffffu;
}

std::string crcText(uint32_t crc) {
  char text[9];
  std::snprintf(text, sizeof text, "%08x", static_cast<unsigned>(crc));
  return text;
}

std::string hexBytes(const uint8_t* bytes, size_t size) {
  static constexpr char digits[] = "0123456789abcdef";
  std::string result(size * 2, '0');
  for (size_t i = 0; i < size; ++i) {
    result[i * 2] = digits[bytes[i] >> 4];
    result[i * 2 + 1] = digits[bytes[i] & 15];
  }
  return result;
}

std::string relayChunkBody(const uint8_t* bytes, size_t size) {
  return Json::object().set("data", Json::makeString(hexBytes(bytes, size)))
      .set("crc32", Json::makeString(crcText(crcBytes(bytes, size)))).dump();
}

// Only the test supplies deterministic fixture cryptography. The ESP32
// constructor provides the local NVS-backed HMAC and hardware RNG.
std::string randomFixture() {
  static unsigned counter = 0;
  char value[65];
  std::snprintf(value, sizeof value, "%08x%056x", ++counter, 0);
  return value;
}

std::string digestFixture(const std::string& text) {
  const auto h = static_cast<unsigned long long>(std::hash<std::string>{}("test-only fixture:" + text));
  char value[65];
  std::snprintf(value, sizeof value, "%016llx%016llx%016llx%016llx", h, h, h, h);
  return value;
}

struct GatewayFixture {
  MemoryStorage card;
  MemoryStorage trust;
  std::unique_ptr<Hardware> device;
  std::string teacher;
  Ms now = 1;

  void boot(unsigned resetReason) {
    device = std::make_unique<Hardware>(card, trust, "SNTCH-DEMO", Pin, randomFixture, digestFixture, AdminKey);
    check(device->load(resetReason), "gateway loaded after boot");
    now = 1;
    device->tick(now);
  }

  Json call(int status, const std::string& method, const std::string& path,
            const std::string& body = "", const std::string& auth = "",
            const std::string& ip = "") {
    Request r;
    r.method = method;
    r.path = "/api/v2/" + path;
    r.body = body;
    if (!auth.empty()) r.auth = "Bearer " + auth;
    r.ip = ip;
    r.nowMs = now;
    const auto reply = device->handle(r);
    if (reply.status != status)
      std::cerr << method << ' ' << path << ": expected " << status << ", got "
                << reply.status << ' ' << reply.body << '\n';
    check(reply.status == status, "HTTP status");
    Json json;
    check(parseJson(reply.body, json) && json.isObject(), "JSON response");
    check(json.flag("ok") == (status < 300), "API status matches its envelope");
    return json;
  }

  Json owner(int status, const std::string& method, const std::string& path,
             const std::string& body = "") {
    return call(status, method, path, body, teacher);
  }

  Json enrollment(int i) {
    const auto n = std::to_string(i);
    return Json::object().set("classroomId", Json::makeString("class-1"))
        .set("profileId", Json::makeString("student-" + n))
        .set("installationId", Json::makeString("phone-" + n))
        .set("studentNumber", Json::makeString("number-" + n));
  }

  std::string addStudent(int i) {
    const auto data = enrollment(i).dump();
    const auto grant = owner(200, "POST", "classroom/grant", data).str("grant");
    check(!grant.empty(), "teacher receives provisioned student secret");
    call(201, "POST", "admission/join", data, grant);
    return grant;
  }

  std::string pairing(const std::string& key, const std::string& invite,
                      const std::string& pin = "", const std::string& profile = "teacher-1") const {
    return Json::object().set("profileId", Json::makeString(profile))
        .set("installationId", Json::makeString("teacher-device-1"))
        .set("installationKey", Json::makeString(key)).set("pin", Json::makeString(pin))
        .set("invitation", Json::makeString(invite)).dump();
  }

  void reconnect() {
    teacher = call(200, "POST", "pair", pairing(TeacherKey, device->invitation())).str("teacherToken");
    check(!teacher.empty(), "provisioned teacher reconnects");
  }

  std::string anchor(uint64_t time, bool verified = true) const {
    return Json::object().set("teacherTimeMs", Json::makeNumber(time))
        .set("timeVerified", Json(verified)).dump();
  }

  uint64_t start() const { return Wall + 60000; }
  uint64_t deadline() const { return start() + 90000; }

  Json schedule(const std::string& id = "run-1", uint64_t startMs = 0, uint64_t deadlineMs = 0) const {
    return Json::object().set("runId", Json::makeString(id)).set("activityId", Json::makeString("media-1"))
        .set("startAtMs", Json::makeNumber(startMs ? startMs : start()))
        .set("deadlineAtMs", Json::makeNumber(deadlineMs ? deadlineMs : deadline()))
        .set("rulesVersion", Json(3));
  }
};

void workflow() {
  GatewayFixture h;
  h.boot(1);
  const auto caps = h.call(200, "GET", "capabilities");
  check(caps.integer("protocol") == 2 && caps.integer("studentSlots") == 5 &&
        caps.integer("waitingSlots") == 10 && !caps.flag("bleEnrollment") &&
        !caps.flag("teacherAssociationReserved"), "hardware truthfully advertises radio and queue limits");
  h.call(401, "GET", "state");
  h.call(401, "GET", "events");
  check(arrayCount(h.call(200, "GET", "admin/events", "", AdminKey), "events") == 1, "boot diagnostic event");
  h.call(401, "POST", "restart");
  const auto admin = h.call(200, "GET", "admin/state", "", AdminKey);
  check(admin.flag("storageHealthy") && !admin.has("run") && !admin.has("admission"),
        "administrator diagnostics contain only hardware state");
  h.call(401, "GET", "state", "", AdminKey);
  h.call(401, "POST", "classroom", R"({"classroomId":"class-1","name":"Class 1"})", AdminKey);
  h.call(401, "POST", "pair", h.pairing(TeacherKey, h.device->invitation(), Pin), AdminKey);
  const std::string firstInvite = h.device->invitation();
  h.now += 120000;
  h.call(401, "POST", "pair", h.pairing(TeacherKey, firstInvite, Pin));
  h.call(401, "POST", "pair", h.pairing(TeacherKey, h.device->invitation(), "00000000"));
  h.teacher = h.call(200, "POST", "pair", h.pairing(TeacherKey, h.device->invitation(), Pin)).str("teacherToken");
  check(!h.teacher.empty() && h.device->invitation().empty(), "factory invitation requires PIN and is consumed");
  h.owner(401, "GET", "admin/state");
  check(h.trust.read("/hardware_owner.json").find(TeacherKey) == std::string::npos, "teacher key not stored raw");
  h.call(401, "POST", "pair", h.pairing(TeacherKey, "", Pin, "imposter"));
  h.call(401, "POST", "pair", h.pairing(std::string(64, 'b'), "", Pin));

  const auto code = h.owner(201, "POST", "classroom",
                            R"({"classroomId":"class-1","name":"Class 1"})").str("classroomCode");
  h.owner(200, "POST", "classroom/open", R"({"classroomId":"class-1"})");
  h.owner(200, "POST", "classroom/policy", R"({"enrollmentOpen":true})");
  h.owner(409, "PUT", "run", h.schedule().dump());
  h.owner(200, "POST", "heartbeat", h.anchor(Wall));
  h.owner(409, "POST", "heartbeat", h.anchor(Wall + 60000));
  const auto firstRun = h.owner(201, "PUT", "run", h.schedule().dump());
  const auto firstRunRevision = firstRun.integer("revision");
  check(firstRunRevision > 0, "new run publishes its initial revision");
  const auto idempotentRun = h.owner(200, "PUT", "run", h.schedule().dump());
  check(idempotentRun.integer("revision") == firstRunRevision,
        "idempotent run configuration does not advance publication revision");
  h.owner(409, "PUT", "run", h.schedule("run-1", h.start() + 1).dump());
  constexpr char Download[] = R"({"purpose":"download"})";
  constexpr char Upload[] = R"({"purpose":"upload"})";

  std::vector<std::string> students;
  for (int i = 0; i < 15; ++i) {
    students.push_back(h.addStudent(i));
    const auto queued = h.call(i < 5 ? 200 : 202, "POST", "admission/queue", Download, students.back());
    check(queued.integer("position", -1) == (i < 5 ? 0 : i - 4), "logical FCFS order");
  }
  check(arrayCount(h.owner(200, "GET", "events"), "events") == 18, "bounded lifecycle events for teacher");
  h.call(401, "GET", "admission", "", code);
  h.call(401, "PUT", "run", h.schedule().dump(), students[0]);
  h.call(401, "POST", "shutdown", "", students[0]);
  const auto& first = students[0];
  const auto ready = h.schedule().set("rulesAccepted", Json(true)).set("compatible", Json(true));
  h.call(409, "POST", "run/ready", ready.dump(), first);

  h.owner(201, "PUT", "packages/activity/media-1/manifest", Activity);
  h.owner(200, "PUT", "packages/activity/media-1/chunk/0", Chunk);
  check(h.owner(200, "GET", "state").integer("transferProgress") == 100, "board measures chunk progress");
  h.owner(200, "POST", "packages/activity/media-1/commit");
  h.call(409, "GET", "packages/activity/media-1/chunk/0", "", students[5]);
  check(h.call(200, "GET", "packages/activity/media-1/chunk/0", "", first).str("data") ==
        "00ff00", "admitted student downloads exact bytes");
  h.call(409, "POST", "packages/activity/media-1/ack", R"({"crc32":"00000000"})", first);
  h.call(200, "POST", "packages/activity/media-1/ack", Ack, first);
  h.call(409, "POST", "run/ready", Json(ready).set("rulesVersion", Json(4)).dump(), first);
  check(h.call(200, "GET", "admission", "", students[5]).integer("position") == 1,
        "verified download alone cannot advance queue before rules and schedule receipt");
  h.call(200, "POST", "run/ready", ready.dump(), first);
  const auto readyRevision = h.owner(200, "GET", "run").integer("revision");
  h.call(200, "POST", "run/ready", ready.dump(), first);
  check(h.owner(200, "GET", "run").integer("revision") == readyRevision &&
        readyRevision > firstRunRevision,
        "readiness advances run revision once and duplicate acknowledgements do not");
  check(h.call(200, "GET", "admission", "", students[5]).str("queueState") == "active",
        "readiness advances only the individually released slot");
  const auto studentRun = h.call(200, "GET", "run", "", first);
  const auto* roster = studentRun.find("ready");
  check(studentRun.num("deadlineAtMs") == h.deadline() && (!roster || roster->isNull()),
        "student receives unchanged deadline without teacher readiness roster");

  for (size_t i = 1; i < students.size(); ++i) {
    h.call(200, "GET", "packages/activity/media-1/chunk/0", "", students[i]);
    h.call(200, "POST", "packages/activity/media-1/ack", Ack, students[i]);
    h.call(200, "POST", "run/ready", ready.dump(), students[i]);
  }
  check(arrayCount(h.owner(200, "GET", "run"), "ready") == 15,
        "all participants received and acknowledged the same schedule");

  // A package larger than the 10 KiB relay RAM window streams with explicit
  // back-pressure: the producer pauses at four chunks while the student drains.
  h.call(200, "POST", "admission/queue", Download, first);
  const auto transfer = h.call(
      200, "POST", "relay/activity/request",
      R"({"runId":"run-1","activityId":"media-1"})", first).str("transferId");
  const auto pendingRequests = h.owner(200, "GET", "relay/activity/requests");
  check(arrayCount(pendingRequests, "requests") == 1 &&
        pendingRequests.find("requests")->items[0].str("transferId") == transfer,
        "teacher receives the student's volatile activity request");
  std::vector<uint8_t> relayPayload(12000);
  for (size_t i = 0; i < relayPayload.size(); ++i)
    relayPayload[i] = static_cast<uint8_t>((i * 37 + 11) & 0xff);
  const auto relayCrc = crcText(crcBytes(relayPayload.data(), relayPayload.size()));
  h.owner(200, "POST", "relay/activity/" + transfer + "/manifest",
          Json::object().set("activityId", Json::makeString("media-1"))
              .set("runId", Json::makeString("run-1")).set("version", Json(1))
              .set("bytes", Json(static_cast<int>(relayPayload.size())))
              .set("crc32", Json::makeString(relayCrc)).dump());
  const size_t chunkSize = Relay::ChunkBytes;
  const size_t totalChunks = (relayPayload.size() + chunkSize - 1) / chunkSize;
  for (size_t index = 0; index < Relay::SlotCount; ++index) {
    const auto start = index * chunkSize;
    const auto size = std::min(chunkSize, relayPayload.size() - start);
    h.owner(200, "PUT", "relay/activity/" + transfer + "/chunk/" + std::to_string(index),
            relayChunkBody(relayPayload.data() + start, size));
  }
  const auto fifthStart = Relay::SlotCount * chunkSize;
  h.owner(429, "PUT", "relay/activity/" + transfer + "/chunk/4",
          relayChunkBody(relayPayload.data() + fifthStart,
                         std::min(chunkSize, relayPayload.size() - fifthStart)));
  check(h.call(200, "GET", "relay/activity/" + transfer + "/manifest", "", first)
            .integer("nextChunk") == 0,
        "student can begin receiving before the producer finishes");
  std::vector<uint8_t> received;
  for (size_t index = 0; index < Relay::SlotCount; ++index) {
    const auto start = index * chunkSize;
    const auto expectedSize = std::min(chunkSize, relayPayload.size() - start);
    const auto chunk = h.call(200, "GET", "relay/activity/" + transfer +
        "/chunk/" + std::to_string(index), "", first).str("data");
    check(chunk == hexBytes(relayPayload.data() + start, expectedSize),
          "student receives the producer's ordered relay chunk");
    received.insert(received.end(), relayPayload.begin() + start,
                    relayPayload.begin() + start + expectedSize);
    h.call(200, "POST", "relay/activity/" + transfer + "/ack/" +
        std::to_string(index), "{}", first);
  }
  for (size_t index = Relay::SlotCount; index < totalChunks; ++index) {
    const auto start = index * chunkSize;
    const auto size = std::min(chunkSize, relayPayload.size() - start);
    h.owner(200, "PUT", "relay/activity/" + transfer + "/chunk/" + std::to_string(index),
            relayChunkBody(relayPayload.data() + start, size));
  }
  h.owner(200, "POST", "relay/activity/" + transfer + "/finish", "{}");
  for (size_t index = Relay::SlotCount; index < totalChunks; ++index) {
    const auto chunk = h.call(200, "GET", "relay/activity/" + transfer +
        "/chunk/" + std::to_string(index), "", first).str("data");
    const auto start = index * chunkSize;
    const auto size = std::min(chunkSize, relayPayload.size() - start);
    check(chunk == hexBytes(relayPayload.data() + start, size),
          "relay preserves bytes across back-pressured window");
    received.insert(received.end(), relayPayload.begin() + start,
                    relayPayload.begin() + start + size);
    h.call(200, "POST", "relay/activity/" + transfer + "/ack/" +
        std::to_string(index), "{}", first);
  }
  check(received == relayPayload, "large activity payload is reconstructed exactly");
  h.call(200, "POST", "relay/activity/" + transfer + "/complete",
         Json::object().set("crc32", Json::makeString(relayCrc)).dump(), first);

  h.call(409, "PUT", "packages/submission/answers-1/manifest", Submission, first);
  h.now += 60001;
  // Refresh the lease following the expected timeout during offline answering.
  for (size_t i = 0; i < students.size(); ++i)
    h.call(i < 5 ? 200 : 202, "POST", "admission/queue", Upload, students[i]);
  h.owner(200, "POST", "heartbeat", h.anchor(Wall + 60001));
  h.call(201, "PUT", "packages/submission/answers-1/manifest", Submission, first);
  h.call(200, "PUT", "packages/submission/answers-1/chunk/0", Chunk, first);
  const auto preBoot = h.owner(200, "GET", "state");
  const auto recoveryDeadline = static_cast<uint64_t>(preBoot.num("recoveryDeadlineMs"));
  check(recoveryDeadline > Wall + 60001, "gateway checkpoints active run");
  const auto previousTeacher = h.teacher;

  h.boot(9);
  check(h.call(200, "GET", "capabilities").str("recovery") == "pending", "unclean boot requires recovery");
  h.call(423, "POST", "packages/submission/answers-1/commit", "", first);
  h.call(401, "GET", "state", "", previousTeacher);
  h.call(401, "POST", "pair", h.pairing(TeacherKey, "", Pin, "imposter"));
  h.reconnect();
  check(h.owner(200, "GET", "state").integer("resetReason") == 9, "reset reason exposed to authorized teacher");
  h.owner(200, "POST", "recover", h.anchor(Wall + 65000));
  check(h.owner(200, "GET", "state").num("recoveryDeadlineMs") == recoveryDeadline, "recovery keeps original window");
  h.owner(200, "POST", "recover", h.anchor(Wall, false));
  check(h.owner(200, "GET", "state").num("recoveryDeadlineMs") == recoveryDeadline, "recovery retry keeps deadline");
  check(h.call(200, "GET", "run", "", first).str("phase") == "answering",
        "recovery retry cannot rewind the active classroom clock");
  check(h.call(200, "POST", "packages/submission/answers-1/commit", "", first).str("state") == "persisted",
        "interrupted upload resumes from durable chunk");
  check(h.call(200, "POST", "packages/submission/answers-1/commit", "", first).str("state") == "persisted",
        "duplicate commit is idempotent after releasing the slot");
  check(h.call(200, "GET", "admission", "", first).str("queueState") == "none",
        "upload slot releases after durable commit");
  h.call(404, "GET", "packages/submission/answers-1/receipt", "", students[1]);
  for (size_t i = 1; i < students.size(); ++i) {
    const std::string submission = "packages/submission/answers-" + std::to_string(i + 1);
    h.call(201, "PUT", submission + "/manifest", Submission, students[i]);
    h.call(200, "PUT", submission + "/chunk/0", Chunk, students[i]);
    h.call(200, "POST", submission + "/commit", "", students[i]);
  }
  check(arrayCount(h.owner(200, "GET", "packages/submission"), "submissions") == 15,
        "all 15 submissions remain available to the teacher");
  h.owner(409, "POST", "packages/submission/answers-1/ack", Ack);
  h.owner(200, "GET", "packages/submission/answers-1/chunk/0");
  check(h.owner(200, "POST", "packages/submission/answers-1/delivery", Ack).str("state") == "delivered",
        "teacher delivery differs from controller persistence");
  check(h.owner(200, "POST", "packages/submission/answers-1/ack", Ack).str("state") == "acknowledged",
        "teacher receipt differs from delivery");
  check(h.call(200, "GET", "packages/submission/answers-1/receipt", "", first).str("state") == "acknowledged",
        "student reads durable teacher receipt without reacquiring a lease");

  h.boot(9);
  h.reconnect();
  const auto expiry = h.owner(410, "POST", "recover", h.anchor(recoveryDeadline));
  check(expiry.find("error")->str("code") == "FRESH_PAIRING_REQUIRED", "recovery deadline expires exactly");
  h.owner(401, "GET", "state");
  h.call(401, "GET", "admission", "", first);
  Packages store(h.card);
  check(store.persistedSubmission("class-1", "run-1", "answers-1", "student-0"),
        "recovery expiry preserves acknowledged submission");

  h.reconnect();
  check(h.owner(200, "POST", "classroom/open", R"({"classroomId":"class-1"})").str("classroomCode") == code,
        "same teacher reopens classroom with stable code");
  h.call(200, "GET", "admission", "", first);
  const auto beforeCompleteRevision = h.owner(200, "GET", "run").integer("revision");
  const auto completedRun = h.owner(200, "POST", "run/complete");
  const auto completedRevision = completedRun.integer("revision");
  check(completedRevision == beforeCompleteRevision,
        "repeated completion does not advance the published run revision");
  h.owner(200, "POST", "heartbeat", h.anchor(recoveryDeadline + 5));
  const auto nextRun = h.owner(201, "PUT", "run",
      h.schedule("run-2", recoveryDeadline + 10000, recoveryDeadline + 20000).dump());
  check(nextRun.integer("revision") > completedRevision,
        "replacement run keeps publication revisions monotonic");
  const auto beforeNextComplete = nextRun.integer("revision");
  const auto nextCompleted = h.owner(200, "POST", "run/complete");
  check(nextCompleted.integer("revision") > beforeNextComplete,
        "run completion advances the published run revision");
  const std::string archive = "archive/class-1/run-1/packages/submission";
  check(arrayCount(h.owner(200, "GET", archive), "submissions") == 15,
        "teacher can reconcile all submissions after replacing the active run");
  h.call(401, "GET", archive, "", first);
  h.call(409, "PUT", "packages/submission/answers-1/manifest", Submission, first);
  h.owner(202, "POST", "shutdown");
  check(h.device->action() == Hardware::Action::Shutdown, "shutdown commands platform service stop");
  h.owner(503, "GET", "state");
  h.boot(2);
  check(h.call(200, "GET", "capabilities").str("recovery") == "idle", "clean shutdown suppresses crash recovery");
  h.call(202, "POST", "admin/restart", "", AdminKey);
  check(h.device->action() == Hardware::Action::Restart, "independent administrator can restart hardware");
  h.boot(2);
  h.reconnect();
  h.owner(202, "POST", "restart");
  check(h.device->action() == Hardware::Action::Restart, "restart commands platform reboot");
}

void unverifiedRecovery() {
  GatewayFixture h;
  h.boot(1);
  h.teacher = h.call(200, "POST", "pair", h.pairing(TeacherKey, h.device->invitation(), Pin)).str("teacherToken");
  const auto code = h.owner(201, "POST", "classroom",
                            R"({"classroomId":"class-1","name":"Class 1"})").str("classroomCode");
  h.owner(200, "POST", "classroom/open", R"({"classroomId":"class-1"})");
  h.owner(200, "POST", "heartbeat", h.anchor(Wall));
  h.boot(9);
  h.reconnect();
  h.owner(410, "POST", "recover", h.anchor(Wall + 100, false));
  h.call(401, "POST", "pair", h.pairing(TeacherKey, ""));
  h.reconnect();
  check(h.owner(200, "POST", "classroom/open", R"({"classroomId":"class-1"})").str("classroomCode") == code,
        "unverified recovery requires a fresh invitation and preserves the reusable classroom");
}

void relaySubmissionRoutes() {
  GatewayFixture h;
  h.boot(1);
  h.teacher = h.call(200, "POST", "pair",
      h.pairing(TeacherKey, h.device->invitation(), Pin)).str("teacherToken");
  h.owner(201, "POST", "classroom", R"({"classroomId":"class-1","name":"Class 1"})");
  h.owner(200, "POST", "classroom/open", R"({"classroomId":"class-1"})");
  h.owner(200, "POST", "classroom/policy", R"({"enrollmentOpen":true})");
  h.owner(200, "POST", "heartbeat", h.anchor(Wall));
  h.owner(201, "PUT", "run", h.schedule().dump());
  const std::string student = h.addStudent(0);
  constexpr char Upload[] = R"({"purpose":"upload"})";
  h.call(200, "POST", "admission/queue", Upload, student);
  h.now += 60001;
  h.owner(200, "POST", "heartbeat", h.anchor(Wall + 60001));
  h.call(200, "POST", "admission/queue", Upload, student);

  constexpr char SubmissionId[] = "relay-submission-test";
  std::vector<uint8_t> payload(12000);
  for (size_t i = 0; i < payload.size(); ++i)
    payload[i] = static_cast<uint8_t>((i * 19 + 7) & 0xff);
  const auto checksum = crcText(crcBytes(payload.data(), payload.size()));
  h.call(200, "POST", "relay/submission/manifest",
      Json::object().set("id", Json::makeString(SubmissionId))
          .set("runId", Json::makeString("run-1")).set("version", Json(1))
          .set("bytes", Json(static_cast<int>(payload.size())))
          .set("crc32", Json::makeString(checksum)).dump(), student);

  const size_t chunkBytes = Relay::ChunkBytes;
  const size_t chunkCount = (payload.size() + chunkBytes - 1) / chunkBytes;
  for (size_t index = 0; index < Relay::SlotCount; ++index) {
    const size_t start = index * chunkBytes;
    const size_t size = std::min(chunkBytes, payload.size() - start);
    h.call(200, "PUT", "relay/submission/" + std::string(SubmissionId) +
        "/chunk/" + std::to_string(index), relayChunkBody(payload.data() + start, size), student);
  }
  const size_t blockedStart = Relay::SlotCount * chunkBytes;
  h.call(429, "PUT", "relay/submission/" + std::string(SubmissionId) + "/chunk/4",
      relayChunkBody(payload.data() + blockedStart,
                     std::min(chunkBytes, payload.size() - blockedStart)), student);
  const auto listings = h.owner(200, "GET", "relay/submissions");
  check(arrayCount(listings, "submissions") == 1,
        "teacher discovers a submission while its stream is active");
  check(h.owner(200, "GET", "relay/submission/" + std::string(SubmissionId) +
            "/manifest").str("state") == "streaming",
        "teacher can consume before the student finishes uploading");

  std::vector<uint8_t> received;
  for (size_t index = 0; index < Relay::SlotCount; ++index) {
    const size_t start = index * chunkBytes;
    const size_t size = std::min(chunkBytes, payload.size() - start);
    const auto data = h.owner(200, "GET", "relay/submission/" +
        std::string(SubmissionId) + "/chunk/" + std::to_string(index)).str("data");
    check(data == hexBytes(payload.data() + start, size),
          "teacher reads an ordered submission chunk");
    received.insert(received.end(), payload.begin() + start, payload.begin() + start + size);
    h.owner(200, "POST", "relay/submission/" + std::string(SubmissionId) +
        "/ack/" + std::to_string(index), "{}");
  }
  for (size_t index = Relay::SlotCount; index < chunkCount; ++index) {
    const size_t start = index * chunkBytes;
    const size_t size = std::min(chunkBytes, payload.size() - start);
    h.call(200, "PUT", "relay/submission/" + std::string(SubmissionId) +
        "/chunk/" + std::to_string(index), relayChunkBody(payload.data() + start, size), student);
  }
  h.call(200, "POST", "relay/submission/" + std::string(SubmissionId) + "/finish", "{}", student);
  for (size_t index = Relay::SlotCount; index < chunkCount; ++index) {
    const size_t start = index * chunkBytes;
    const size_t size = std::min(chunkBytes, payload.size() - start);
    const auto data = h.owner(200, "GET", "relay/submission/" +
        std::string(SubmissionId) + "/chunk/" + std::to_string(index)).str("data");
    check(data == hexBytes(payload.data() + start, size),
          "teacher resumes at the back-pressure window");
    received.insert(received.end(), payload.begin() + start, payload.begin() + start + size);
    h.owner(200, "POST", "relay/submission/" + std::string(SubmissionId) +
        "/ack/" + std::to_string(index), "{}");
  }
  check(received == payload, "submission stream reconstructs exact phone-owned bytes");
  const auto receipt = h.call(200, "GET", "relay/submission/" +
      std::string(SubmissionId) + "/receipt", "", student);
  check(receipt.str("state") == "received", "student can query volatile receipt status");
  h.owner(200, "POST", "relay/submission/" + std::string(SubmissionId) +
      "/delivery", Json::object().set("crc32", Json::makeString(checksum)).dump());
}

void pairingOnlyProfile() {
  GatewayFixture h;
  h.device = std::make_unique<Hardware>(h.card, h.trust, "SNTCH-DEMO", Pin,
                                        randomFixture, digestFixture, AdminKey);
  check(h.device->loadPairingOnly(), "pairing identity loads without classroom storage");
  h.now = 1;
  const auto capabilities = h.call(200, "GET", "capabilities");
  check(capabilities.flag("pairingOnly") && !capabilities.flag("storageHealthy"),
        "capabilities disclose pairing-only mode and unavailable SD storage");
  const auto invitation = h.device->invitation();
  check(invitation.size() == 16, "pairing-only mode creates a real expiring invitation");
  h.teacher = h.call(200, "POST", "pair", h.pairing(TeacherKey, invitation, Pin)).str("teacherToken");
  check(h.teacher.size() == 64, "v2 teacher pairing succeeds using the existing invitation and PIN");
  h.owner(200, "GET", "state");
  const auto unavailable = h.call(507, "POST", "classroom",
                                  R"({"classroomId":"class-1","name":"Class 1"})");
  check(unavailable.find("error")->str("code") == "STORAGE_UNAVAILABLE",
        "SD-dependent classroom operations fail honestly without fabricating storage");
}

void teacherSessionAcrossRequests() {
  GatewayFixture h;
  h.boot(1);
  const auto paired = h.call(200, "POST", "pair",
      h.pairing(TeacherKey, h.device->invitation(), Pin), "", "192.0.2.2");
  h.teacher = paired.str("teacherToken");
  const auto lifetime = paired.num("expiresInMs");
  check(!h.teacher.empty() && lifetime > 0, "pair returns a bounded teacher session");
  check(h.call(200, "GET", "capabilities").flag("teacherConnected"),
        "logical teacher connection is visible before the next authenticated request");

  // Each call creates a fresh request; neither socket lifetime nor a DHCP
  // address change on reconnect is part of the application credential.
  h.now += 100;
  check(h.call(200, "GET", "state", "", h.teacher, "192.0.2.3").flag("teacherConnected"),
        "teacher bearer authorizes an independent request");
  h.call(200, "GET", "events", "", h.teacher, "192.0.2.3");
  h.call(401, "GET", "state", "", "", "192.0.2.3");
  h.now += 100;
  h.call(401, "POST", "heartbeat", h.anchor(Wall), "", "192.0.2.3");
  check(h.call(200, "POST", "heartbeat", h.anchor(Wall), h.teacher, "192.0.2.4")
            .flag("teacherConnected"),
        "authenticated heartbeat succeeds after a route change");
  check(h.device->invitation().empty(), "repeated authenticated requests do not rotate a pairing QR");

  h.now += lifetime - 1;
  check(h.call(200, "GET", "capabilities").flag("teacherConnected"),
        "teacher remains connected immediately before the expiry boundary");
  ++h.now;
  check(!h.call(200, "GET", "capabilities").flag("teacherConnected"),
        "an unauthenticated capability read does not extend a teacher session");
  check(!h.device->invitation().empty(), "expired teacher session restores a pairing invitation");
  h.call(401, "GET", "state", "", h.teacher, "192.0.2.4");
  h.reconnect();
  h.owner(200, "GET", "state");
  check(h.device->invitation().empty(), "reconnecting the registered teacher consumes the invitation");
  const auto log = h.owner(200, "GET", "events");
  const auto* events = log.find("events");
  check(events && events->isArray() &&
        std::count_if(events->items.begin(), events->items.end(), [](const Json& event) {
          return event.str("event") == "teacherSessionExpired";
        }) == 1, "expiry is logged once rather than on each later request");
  h.owner(200, "POST", "logout");
  h.owner(401, "GET", "state");
  check(!h.device->invitation().empty(), "explicit logout restores the pairing invitation");
}

void legacyRegression() {
  MemoryStorage card;
  const std::string fixturePin = Pin;
  Classroom classroom(&card, fixturePin);
  check(card.write("/sntch_pending_init.txt", "SNTCH-PENDING-INIT-V1"), "legacy init fixture");
  check(classroom.load(), "legacy classroom fixture still loads");
  DeviceInfo info;
  Api legacy(&classroom, info);
  Request request;
  request.method = "GET";
  request.path = "/api/health";
  const auto response = legacy.handle(request);
  check(response.status == 200, "legacy host API health remains usable");
}

}  // namespace

int main() {
  pairingOnlyProfile();
  teacherSessionAcrossRequests();
  workflow();
  relaySubmissionRoutes();
  unverifiedRecovery();
  legacyRegression();
  std::cout << checks << " gateway checks passed\n";
}
