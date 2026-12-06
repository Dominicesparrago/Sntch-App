#include "sntch/packages.hpp"
#include "sntch/recovery.hpp"

#include <cstdlib>
#include <cstdio>
#include <functional>
#include <iostream>

using namespace sntch;

namespace {

unsigned checks = 0;

void require(bool condition, const char* description) {
  ++checks;
  if (!condition) {
    std::cerr << "FAIL: " << description << '\n';
    std::exit(1);
  }
}

Json call(Packages& service, const PackageAccess& user, const std::string& method,
          const std::string& path, const std::string& body, int status) {
  Request request;
  request.method = method;
  request.path = "/api/v2/packages/" + path;
  request.body = body;
  const auto response = service.handle(request, user);
  if (response.status != status)
    std::cerr << method << ' ' << path << ": expected " << status << ", got "
              << response.status << ' ' << response.body << '\n';
  require(response.status == status, "correct response status");
  Json parsed;
  require(parseJson(response.body, parsed), "valid JSON response");
  return parsed;
}

const std::string Binary = R"({"data":"00ff00"})";
const std::string Ack = R"({"crc32":"6c652460"})";
const std::string Activity = R"({"version":2,"bytes":3,"crc32":"6c652460","audience":"student"})";
const std::string Submission = R"({"version":1,"bytes":3,"crc32":"6c652460"})";

uint32_t packageCrc(const std::string& data) {
  uint32_t crc = 0xffffffffu;
  for (const unsigned char byte : data) {
    crc ^= byte;
    for (unsigned bit = 0; bit < 8; ++bit)
      crc = (crc >> 1) ^ ((crc & 1) ? 0xedb88320u : 0);
  }
  return crc ^ 0xffffffffu;
}

std::string crcText(const std::string& data) {
  char text[9];
  std::snprintf(text, sizeof text, "%08x", packageCrc(data));
  return text;
}

std::string hexText(const std::string& data) {
  static constexpr char digits[] = "0123456789abcdef";
  std::string encoded;
  encoded.reserve(data.size() * 2);
  for (const unsigned char byte : data) {
    encoded.push_back(digits[byte >> 4]);
    encoded.push_back(digits[byte & 15]);
  }
  return encoded;
}

class CaseFoldingCard : public MemoryStorage {
 public:
  std::string read(const std::string& path) override { return MemoryStorage::read(fold(path)); }
  bool exists(const std::string& path) override { return MemoryStorage::exists(fold(path)); }
  bool write(const std::string& path, const std::string& data) override {
    const auto slash = path.find_last_of('/');
    require(slash != std::string::npos && path.size() - slash - 1 <= 255, "FAT component bound");
    return MemoryStorage::write(fold(path), data);
  }
  bool remove(const std::string& path) override { return MemoryStorage::remove(fold(path)); }

 private:
  static std::string fold(std::string path) {
    for (char& c : path)
      if (c >= 'A' && c <= 'Z') c = static_cast<char>(c + ('a' - 'A'));
    return path;
  }
};

void simpleTransfers() {
  MemoryStorage storage;
  Packages packages(storage);
  PackageAccess teacher{true, "class", "run", {}, false, false};
  PackageAccess student{false, "class", "run", "student", true, false};
  PackageAccess other{false, "class", "run", "other", false, true};
  call(packages, teacher, "PUT", "activity/test/manifest", Activity, 201);
  call(packages, teacher, "PUT", "activity/test/manifest", Activity, 200);
  call(packages, teacher, "PUT", "activity/another/manifest", Activity, 409);
  call(packages, student, "GET", "activity/test/manifest", "", 404);
  call(packages, teacher, "POST", "activity/test/commit", "", 409);
  call(packages, teacher, "PUT", "activity/test/chunk/0", Binary, 200);
  call(packages, teacher, "PUT", "activity/test/chunk/0", Binary, 200);
  call(packages, teacher, "PUT", "activity/test/chunk/0", R"({"data":"00ee00"})", 409);
  require(call(packages, teacher, "POST", "activity/test/commit", "", 200).str("state") ==
          "persisted", "commit yields persisted activity");
  Packages restarted(storage);
  require(restarted.committedActivity("class", "run", "test"), "activity survived restart");
  call(restarted, other, "GET", "activity/test/chunk/0", "", 409);
  require(call(restarted, student, "GET", "activity/test/chunk/0", "", 200).str("data") ==
          "00ff00", "binary data survives round trip");
  call(restarted, student, "POST", "activity/test/ack", R"({"crc32":"00000000"})", 409);
  call(restarted, student, "POST", "activity/test/ack", Ack, 200);
  student.downloadLease = false;
  call(restarted, student, "POST", "activity/test/ack", Ack, 200);
  require(restarted.hasDownloadAck("class", "run", "test", "student"), "download ACK durable");
  require(!restarted.hasDownloadAck("class", "run", "test", "other"), "download ACK bound to student");

  call(restarted, student, "PUT", "submission/attempt/manifest", Submission, 409);
  student.uploadLease = true;
  call(restarted, student, "PUT", "submission/attempt/manifest", Submission, 201);
  call(restarted, student, "PUT", "submission/another/manifest", Submission, 409);
  call(restarted, other, "GET", "submission/attempt/receipt", "", 404);
  call(restarted, student, "PUT", "submission/attempt/chunk/0", Binary, 200);
  call(restarted, teacher, "POST", "submission/attempt/delivery", Ack, 404);
  call(restarted, student, "POST", "submission/attempt/commit", "", 200);
  student.uploadLease = false;
  require(restarted.persistedSubmission("class", "run", "attempt", "student"),
          "receipt attached to persisted package");
  require(!restarted.persistedSubmission("class", "run", "attempt", "other"),
          "receipt bound to authenticated participant");
  call(restarted, student, "POST", "submission/attempt/commit", "", 200);
  call(restarted, teacher, "POST", "submission/attempt/ack", Ack, 409);
  require(call(restarted, teacher, "GET", "submission/attempt/chunk/0", "", 200).str("data") ==
          "00ff00", "teacher can retrieve saved submission");
  require(call(restarted, teacher, "POST", "submission/attempt/delivery", Ack, 200).str("state") ==
          "delivered", "teacher delivery recorded explicitly");
  require(call(restarted, teacher, "POST", "submission/attempt/ack", Ack, 200).str("state") ==
          "acknowledged", "teacher confirmed receipt");
  Packages fresh(storage);
  const auto listed = call(fresh, teacher, "GET", "submission", "", 200);
  const auto* items = listed.find("submissions");
  require(items && items->items.size() == 1 && items->items.front().str("participantId") == "student",
          "teacher can discover submission after restart");
  require(call(fresh, student, "GET", "submission/attempt/receipt", "", 200).str("state") ==
          "acknowledged", "student sees final durable teacher acknowledgment");
}

void interruptedTransfers() {
  MemoryStorage disk(512 * 1024);
  Packages packages(disk);
  const PackageAccess teacher{true, "class", "run", {}, false, false};
  const std::string chunk = R"({"data":")" + std::string(Packages::ChunkBytes * 2, '0') + R"("})";
  call(packages, teacher, "PUT", "activity/large/manifest",
       R"({"version":1,"bytes":16385,"crc32":"d6729d4a","audience":"student"})", 201);
  call(packages, teacher, "PUT", "activity/large/chunk/1", chunk, 409);
  for (unsigned i = 0; i < 4; ++i)
    call(packages, teacher, "PUT", "activity/large/chunk/" + std::to_string(i), chunk, 200);
  Packages restarted(disk);
  require(call(restarted, teacher, "GET", "activity/large/manifest", "", 200).integer("nextChunk") == 4,
          "interruption retains next accepted chunk");
  for (unsigned i = 4; i < 8; ++i)
    call(restarted, teacher, "PUT", "activity/large/chunk/" + std::to_string(i), chunk, 200);
  call(restarted, teacher, "PUT", "activity/large/chunk/8", R"({"data":"00"})", 200);
  require(call(restarted, teacher, "POST", "activity/large/commit", "", 202).integer("verifiedChunks") == 8,
          "large verification bounded per call");
  Packages secondRestart(disk);
  call(secondRestart, teacher, "POST", "activity/large/commit", "", 200);

  auto leg = teacher;
  leg.run = "run2";
  call(secondRestart, leg, "PUT", "activity/bad/manifest",
       R"({"version":1,"bytes":3,"crc32":"00000000","audience":"student"})", 201);
  call(secondRestart, leg, "PUT", "activity/bad/chunk/0", Binary, 200);
  call(secondRestart, leg, "POST", "activity/bad/commit", "", 409);
  require(!secondRestart.committedActivity("class", "run2", "bad"), "bad checksum cannot publish");
  disk.setFailWrites(true);
  leg.run = "run3";
  call(secondRestart, leg, "PUT", "activity/test/manifest", Activity, 503);
  disk.setFailWrites(false);
  disk.setCapacity(disk.usedBytes() + 512);
  call(secondRestart, leg, "PUT", "activity/test/manifest", Activity, 507);
}

void activityLimitsAndOpaqueImages() {
  MemoryStorage storage(4 * 1024 * 1024);
  Packages packages(storage);
  const PackageAccess teacher{true, "class", "run", {}, false, false};

  const std::string imageActivity =
      R"({"format":"sntch.activity/2","questions":[{"image":{"mimeType":"image/png","base64":"iVBORw0KGgo=","altText":"leaf"}}]})";
  Json manifest = Json::object();
  manifest.set("version", Json(2));
  manifest.set("bytes", Json(static_cast<int>(imageActivity.size())));
  manifest.set("crc32", Json::makeString(crcText(imageActivity)));
  manifest.set("audience", Json::makeString("student"));
  call(packages, teacher, "PUT", "activity/image/manifest", manifest.dump(), 201);
  call(packages, teacher, "PUT", "activity/image/chunk/0",
       Json::object().set("data", Json::makeString(hexText(imageActivity))).dump(), 200);
  require(call(packages, teacher, "POST", "activity/image/commit", "", 200).str("state") ==
              "persisted",
          "opaque image-bearing activity commits against whole-package CRC");
  require(call(packages, teacher, "GET", "activity/image/chunk/0", "", 200).str("data") ==
              hexText(imageActivity),
          "opaque image-bearing activity bytes round trip unchanged");

  auto boundary = teacher;
  boundary.run = "limit";
  manifest.set("bytes", Json(static_cast<int>(Packages::ActivityMaxBytes)));
  manifest.set("crc32", Json::makeString("00000000"));
  call(packages, boundary, "PUT", "activity/exact-limit/manifest", manifest.dump(), 201);
  boundary.run = "over-limit";
  manifest.set("bytes", Json(static_cast<int>(Packages::ActivityMaxBytes + 1)));
  call(packages, boundary, "PUT", "activity/over-limit/manifest", manifest.dump(), 400);
}

void fatCaseSafety() {
  CaseFoldingCard card;
  Packages packages(card);
  PackageAccess teacher{true, "Class", "Run", {}, false, false};
  auto otherClass = teacher;
  otherClass.classroom = "class";
  auto otherRun = teacher;
  otherRun.run = "run";
  call(packages, teacher, "PUT", "activity/Task/manifest", Activity, 201);
  call(packages, teacher, "PUT", "activity/Task/chunk/0", Binary, 200);
  call(packages, teacher, "POST", "activity/Task/commit", "", 200);
  call(packages, teacher, "PUT", "activity/task/manifest", Activity, 409);
  call(packages, otherClass, "PUT", "activity/task/manifest", Activity, 201);
  call(packages, otherRun, "PUT", "activity/task/manifest", Activity, 201);
  require(!packages.committedActivity("class", "Run", "task"), "class case cannot alias activity");
  require(!packages.committedActivity("Class", "run", "task"), "run case cannot alias activity");

  PackageAccess student{false, "Class", "Run", "Student", true, true};
  auto other = student;
  other.participant = "student";
  call(packages, student, "POST", "activity/Task/ack", Ack, 200);
  require(!packages.hasDownloadAck("Class", "Run", "Task", "student"),
          "different profile case does not satisfy acknowledgment");
  call(packages, other, "POST", "activity/Task/ack", Ack, 200);
  call(packages, student, "PUT", "submission/Attempt/manifest", Submission, 201);
  call(packages, other, "PUT", "submission/attempt/manifest", Submission, 201);
  const auto listing = call(packages, teacher, "GET", "submission", "", 200);
  const auto* submissions = listing.find("submissions");
  require(submissions && submissions->items.size() == 2, "different submission case keeps both records");
  call(packages, other, "GET", "submission/Attempt/receipt", "", 404);
  call(packages, student, "GET", "submission/attempt/receipt", "", 404);

  const std::string longId(48, 'A');
  teacher.classroom = teacher.run = longId;
  call(packages, teacher, "PUT", "activity/" + longId + "/manifest", Activity, 201);
  call(packages, teacher, "PUT", "activity/" + longId + "/chunk/0", Binary, 200);
  call(packages, teacher, "POST", "activity/" + longId + "/commit", "", 200);
  PackageAccess longIds{false, longId, longId, longId, true, false};
  call(packages, longIds, "POST", "activity/" + longId + "/ack", Ack, 200);
}

void crashRecovery() {
  MemoryStorage card;
  Recovery first(card);
  constexpr uint64_t Wall = 1764330000000;
  require(first.load(1) && first.state() == RecoveryState::Idle, "blank card has no recovery");
  require(first.heartbeat("owner", "class", "run", Wall, 2000), "checkpoint first heartbeat");
  require(first.heartbeat("owner", "class", "run", Wall + 1000, 3000), "frequent valid heartbeat");
  require(first.deadlineMs() == Wall + 300000, "frequent heartbeats avoid extra writes");
  require(!first.heartbeat("owner", "class", "run", Wall + 600000, 4000), "clock jump rejected");
  require(first.heartbeat("owner", "class", "run", Wall + 15000, 17000), "periodic heartbeat persisted");
  const uint64_t deadline = Wall + 315000;
  Recovery second(card);
  require(second.load(9) && second.state() == RecoveryState::Pending, "unclean restart gates service");
  require(second.resetReason() == 9, "boot reports reset reason");
  require(second.restore("different-owner", deadline - 2, true, 500) == RecoveryResult::WrongOwner,
          "different teacher cannot recover");
  require(second.restore("owner", deadline - 1, true, 900) == RecoveryResult::Restored,
          "same teacher restores before deadline");
  require(!second.heartbeat("owner", "class", "run", deadline - 100, 1000),
          "post-recovery clock cannot move backwards");
  require(second.deadlineMs() == deadline, "restore cannot extend deadline");
  Recovery third(card);
  require(third.load(9) && third.state() == RecoveryState::Pending, "repeated power loss stays gated");
  require(third.restore("owner", deadline, true, 500) == RecoveryResult::Expired,
          "expiry boundary cannot recover");
  Recovery fourth(card);
  require(fourth.load(9) && fourth.state() == RecoveryState::Expired,
          "expiry persists across reboot");
  require(fourth.restore("owner", deadline - 1, true) == RecoveryResult::Expired,
          "expired marker rejects replay with earlier time");
  require(fourth.heartbeat("new-owner", "class", "new-run", deadline + 1000, 2000),
          "new authorized pairing can start a new record");
  Recovery fifth(card);
  require(fifth.load(9), "new record reloads");
  require(fifth.restore("new-owner", deadline + 1100, false) == RecoveryResult::UnverifiedTime,
          "unverified epoch fails safely");
  require(fifth.shutdown(), "clean shutdown marker written");
  Recovery final(card);
  require(final.load(2) && final.state() == RecoveryState::Idle, "clean shutdown is not recoverable");
  require(final.heartbeat("owner", "class", "", Wall, 2000),
          "open classroom is recoverable before an activity is selected");
  Recovery classroomOnly(card);
  require(classroomOnly.load(8) && classroomOnly.run().empty(),
          "classroom-only checkpoint preserves absent run");
  require(classroomOnly.restore("owner", Wall + 800, true, 100) == RecoveryResult::Restored,
          "classroom-only recovery authenticates normally");
  require(classroomOnly.heartbeat("owner", "class", "run", Wall + 900, 200),
          "first run can be added after classroom-only restore");
  require(card.write("/v2-recovery.json", R"({"marker":"active"})"), "fixture damaged checkpoint");
  require(!final.load(2) && final.state() == RecoveryState::StorageError,
          "damaged checkpoint gates recovery");
}

void taggedRecovery() {
  MemoryStorage disk;
  // This mock tests the callback contract. ESP32 integration supplies HMAC.
  const auto digest = [](const std::string& payload) {
    const char* hex = "0123456789abcdef";
    const auto hash = std::hash<std::string>{}(payload);
    std::string tag;
    for (size_t i = 0; i < 64; ++i)
      tag.push_back(hex[(hash >> ((i % (2 * sizeof hash)) * 4)) & 15]);
    return tag;
  };
  Recovery original(disk, digest);
  require(original.load(1), "initialize empty signed recovery store");
  require(original.heartbeat("teacher", "class", "run", 1764330000000, 200), "save signed record");
  Recovery fresh(disk, digest);
  require(fresh.load(2) && fresh.state() == RecoveryState::Pending, "verify signed record after reboot");
  Json envelope, payload;
  require(parseJson(disk.read("/v2-recovery.json"), envelope) &&
          parseJson(envelope.str("payload"), payload), "read mock signed fixture");
  payload.set("owner", Json::makeString("other"));
  envelope.set("payload", Json(payload.dump()));
  require(disk.write("/v2-recovery.json", envelope.dump()), "card fixture changes signed owner");
  require(!fresh.load(2) && fresh.state() == RecoveryState::StorageError,
          "signed recovery rejects modified payload");
  require(disk.write("/v2-recovery.json", payload.dump()), "card fixture removes signature");
  require(!fresh.load(2) && fresh.state() == RecoveryState::StorageError,
          "signed recovery rejects unsigned payload");
}

}  // namespace

int main() {
  simpleTransfers();
  interruptedTransfers();
  activityLimitsAndOpaqueImages();
  fatCaseSafety();
  crashRecovery();
  taggedRecovery();
  std::cout << checks << " package and recovery checks passed\n";
}
