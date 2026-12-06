#include "sntch/admission.hpp"

#include <cstdio>
#include <cstdlib>
#include <iostream>
#include <string>
#include <vector>

using namespace sntch;

namespace {

int checks = 0;

void expect(bool result, const char* description) {
  ++checks;
  if (!result) {
    std::cerr << "Admission check " << checks << " failed: " << description << '\n';
    std::exit(1);
  }
}

// Deterministic fixtures for exercising persistence and credential matching.
// The hardware and integration host supply actual secure random and SHA-256.
std::string fixtureToken() {
  static unsigned serial = 0;
  char buffer[40];
  std::snprintf(buffer, sizeof buffer, "%08x-test-fixture-0000000000000000", ++serial);
  return buffer;
}
std::string fixtureDigest(const std::string& text) {
  const auto value = static_cast<unsigned long long>(std::hash<std::string>{}(text));
  char buffer[65];
  std::snprintf(buffer, sizeof buffer, "%016llx%016llx%016llx%016llx", value, value, value, value);
  return buffer;
}

Json identity(const std::string& profile, const std::string& device, const std::string& number) {
  return Json::object().set("profileId", Json::makeString(profile)).set("installationId", Json::makeString(device))
      .set("studentNumber", Json::makeString(number));
}

struct Harness {
  MemoryStorage storage;
  Admission service{&storage, fixtureToken, fixtureDigest};
  Ms now = 120;
  std::string owner = "teacher-1";

  Json command(Admission& target, int expected, const std::string& path,
               const Json& fields = Json(), const std::string& role = "",
               const std::string& secret = "", const std::string& method = "POST") {
    Request r;
    r.method = method;
    r.path = "/api/v2/" + path;
    r.nowMs = now;
    if (!fields.isNull()) r.body = fields.dump();
    if (!secret.empty()) r.auth = "Bearer " + secret;
    const auto result = target.handle(r, role);
    if (result.status != expected) std::cerr << result.status << ' ' << result.body << '\n';
    expect(result.status == expected, path.c_str());
    Json response;
    expect(parseJson(result.body, response), "response parses");
    return response;
  }

  Json teacher(Admission& target, int expected, const std::string& path, const Json& fields = Json()) {
    return command(target, expected, "classroom" + path, fields, owner);
  }

  std::string grant(Admission& target, const std::string& profile, const std::string& device,
                    const std::string& number) {
    return teacher(target, 200, "/grant", identity(profile, device, number)).str("grant");
  }

  Json join(Admission& target, int expected, const std::string& profile,
            const std::string& device, const std::string& secret, const char* room = "demo") {
    return command(target, expected, "admission/join",
                   Json::object().set("classroomId", Json::makeString(room))
                       .set("profileId", Json::makeString(profile)).set("installationId", Json::makeString(device)),
                   "", secret);
  }

  Json student(Admission& target, int expected, const std::string& secret) {
    return command(target, expected, "admission", Json(), "", secret, "GET");
  }

  Json queue(Admission& target, int expected, const std::string& secret, const char* purpose = "download") {
    return command(target, expected, "admission/queue", Json::object().set("purpose", Json::makeString(purpose)),
                   "", secret);
  }
};

}  // namespace

int main() {
  Harness h;
  auto& room = h.service;
  expect(room.load(), "load blank admission state");
  const Json demo = Json::object().set("classroomId", Json::makeString("demo"));
  const Json create = Json(demo).set("name", Json::makeString("Classroom 1"));
  const Json openEnrollment = Json::object().set("enrollmentOpen", Json(true));
  h.command(room, 401, "classroom", create);
  const auto code = h.teacher(room, 201, "", create).str("classroomCode");
  expect(!code.empty(), "create issues reusable code");
  expect(h.teacher(room, 200, "", create).str("classroomCode") == code, "create retry preserves code");
  h.command(room, 404, "classroom/open", demo, "other-teacher");
  h.teacher(room, 200, "/open", demo);
  expect(room.activeClassroom() == "demo" && room.status().flag("autoApprove"), "default approval policy");
  h.teacher(room, 409, "/grant", identity("student-0", "device-0", "num-0"));
  h.teacher(room, 200, "/policy", openEnrollment);
  h.join(room, 401, "student-0", "device-0", code);
  const auto abandoned = h.grant(room, "expired", "expired-device", "expired-0");
  h.now += Admission::GrantMs;
  h.join(room, 401, "expired", "expired-device", abandoned);

  std::vector<std::string> students;
  for (int i = 0; i < 15; ++i) {
    const auto suffix = std::to_string(i);
    const auto profile = "student-" + suffix, device = "device-" + suffix, number = "num-" + suffix;
    const auto grant = h.grant(room, profile, device, number);
    expect(grant == h.grant(room, profile, device, number), "unclaimed grant retry retains credential");
    h.join(room, 401, profile, "wrong-device", grant);
    h.join(room, 201, profile, device, grant);
    h.join(room, 200, profile, device, grant);
    const auto entry = h.queue(room, i < 5 ? 200 : 202, grant);
    expect(entry.integer("position", -1) == (i < 5 ? 0 : i - 4), "FCFS position");
    students.push_back(grant);
  }
  expect(room.status().integer("participants") == 15, "fifteen participants admitted");
  expect(room.status().integer("active") == 5 && room.status().integer("waiting") == 10, "slot capacities");
  expect(h.queue(room, 202, students[5]).integer("position") == 1, "duplicate queue request keeps position");
  h.queue(room, 409, students[5], "upload");

  Request transfer;
  transfer.nowMs = h.now;
  transfer.auth = "Bearer " + students[5];
  std::string classroom;
  std::string profile;
  expect(!room.authorize(transfer, classroom, profile, true, "download"), "waiting transfer denied");
  expect(room.release("demo", "student-5", h.now, "download"), "late ACK ignored while waiting");
  expect(h.student(room, 200, students[5]).integer("position") == 1, "late ACK cannot remove next student");
  expect(room.release("demo", "student-0", h.now, "upload"), "other purpose ACK ignored");
  expect(room.release("demo", "student-0", h.now, "download"), "verified ACK releases one slot");
  expect(room.authorize(transfer, classroom, profile, true, "download"), "next eligible transfer promoted");
  expect(classroom == "demo" && profile == "student-5", "transfer receives authorized identity");
  expect(!room.authorize(transfer, classroom, profile, true, "upload"), "slot cannot change transfer purpose");
  expect(h.student(room, 200, students[6]).integer("position") == 1, "waiting positions advance individually");
  expect(h.storage.read("/admission-v2.json").find(students[0]) == std::string::npos, "no plaintext credential on media");

  Admission restored(&h.storage, fixtureToken, fixtureDigest);
  expect(restored.load(), "restart loads classroom, students and queue");
  h.now = 25;
  expect(h.student(restored, 200, students[5]).str("queueState") == "active", "previous slot survives restart");
  expect(h.student(restored, 200, students[6]).integer("position") == 1, "previous position survives restart");
  h.now += Admission::LeaseMs;
  expect(restored.tick(h.now), "idle slots expire");
  expect(h.student(restored, 200, students[6]).str("queueState") == "active", "expiry promotes next waiting student");
  expect(h.student(restored, 200, students[5]).str("queueState") == "none", "timed out student can request another slot");
  expect(h.command(restored, 200, "admission/cancel", Json(), "", students[6]).str("queueState") == "none",
         "explicit cancellation releases active slot");
  expect(h.student(restored, 200, students[11]).str("queueState") == "active", "cancellation is rolling");

  const auto replacement = h.grant(restored, "student-1", "new-device", "num-1");
  expect(h.join(restored, 202, "student-1", "new-device", replacement).str("reason") == "changed-device",
         "changed installation requires review");
  h.student(restored, 202, replacement);
  h.queue(restored, 401, replacement);
  h.teacher(restored, 200, "/review", identity("student-1", "new-device", "num-1").set("approve", Json(true)));
  h.student(restored, 401, students[1]);
  h.student(restored, 200, replacement);

  const auto duplicate = h.grant(restored, "duplicate", "duplicate-device", "NUM-2");
  expect(h.join(restored, 202, "duplicate", "duplicate-device", duplicate).str("reason") == "duplicate-identity",
         "academic number conflicts are case insensitive");
  auto review = identity("duplicate", "duplicate-device", "num-2").set("approve", Json(true));
  h.teacher(restored, 409, "/review", review);
  h.teacher(restored, 200, "/revoke", Json::object().set("profileId", Json::makeString("student-2")));
  h.student(restored, 403, students[2]);
  h.teacher(restored, 200, "/review", review);
  h.student(restored, 200, duplicate);
  h.student(restored, 401, students[2]);

  h.teacher(restored, 200, "/policy", Json::object().set("autoApprove", Json(false)));
  const auto manual = h.grant(restored, "student-3", "manual-device", "num-3");
  h.join(restored, 202, "student-3", "manual-device", manual);
  h.teacher(restored, 200, "/review", identity("student-3", "manual-device", "num-3").set("approve", Json(false)));
  h.student(restored, 401, manual);
  h.student(restored, 200, students[3]);
  h.teacher(restored, 200, "/policy", Json::object().set("enrollmentOpen", Json(false)));
  h.join(restored, 200, "student-3", "device-3", students[3]);

  expect(restored.closeActive(), "closing active admission persists");
  h.student(restored, 401, students[3]);
  expect(h.teacher(restored, 200, "/open", demo).str("classroomCode") == code, "reopen preserves classroom code");
  expect(h.student(restored, 200, students[3]).str("queueState") == "none", "membership survives closing queue");
  expect(h.teacher(restored, 200, "/rotate-code").str("classroomCode") != code, "explicit rotation changes code");
  h.student(restored, 200, students[3]);

  const Ms leaseStart = h.now;
  h.queue(restored, 200, students[3]);
  Request keepAlive;
  keepAlive.auth = "Bearer " + students[3];
  for (Ms offset = 40000; offset < Admission::MaxLeaseMs; offset += 40000) {
    keepAlive.nowMs = leaseStart + offset;
    expect(restored.authorize(keepAlive, classroom, profile, true, "download"),
           "valid transfer refreshes the idle timeout");
  }
  h.now = keepAlive.nowMs = leaseStart + Admission::MaxLeaseMs;
  expect(!restored.authorize(keepAlive, classroom, profile, true, "download"),
         "continuous requests cannot extend the absolute transfer lease");

  h.storage.setFailWrites(true);
  h.queue(restored, 503, students[3]);
  expect(!restored.healthy(), "uncertain write fails closed");
  h.student(restored, 503, students[3]);
  h.storage.setFailWrites(false);
  Admission afterFailure(&h.storage, fixtureToken, fixtureDigest);
  expect(afterFailure.load(), "restore last confirmed checkpoint after write failure");
  expect(h.student(afterFailure, 200, students[3]).str("queueState") == "none", "failed queue admission not persisted");
  expect(h.storage.write("/admission-v2.json", "{\"payload\":\"tampered\"}"), "corruption fixture");
  expect(!afterFailure.load(), "corrupt checkpoint fails closed");

  std::cout << checks << " admission checks passed\n";
}
