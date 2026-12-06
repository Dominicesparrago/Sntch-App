#include "sntch/relay_broker.hpp"

#include <array>
#include <cstdlib>
#include <iostream>

using namespace sntch;

namespace {

unsigned checks = 0;

void require(bool condition, const char* message) {
  ++checks;
  if (!condition) {
    std::cerr << "FAIL: " << message << '\n';
    std::exit(1);
  }
}

uint32_t crc32(const uint8_t* data, size_t size) {
  uint32_t crc = 0xffffffffu;
  for (size_t i = 0; i < size; ++i) {
    crc ^= data[i];
    for (unsigned bit = 0; bit < 8; ++bit)
      crc = (crc >> 1) ^ ((crc & 1u) ? 0xedb88320u : 0u);
  }
  return crc ^ 0xffffffffu;
}

RelayBroker::Identifier id(const char* text) {
  RelayBroker::Identifier value;
  require(value.set(text), "identifier fits fixed field");
  return value;
}

RelayBroker::Manifest manifest(const char* participant, const char* run,
                               const char* submission, uint32_t bytes,
                               uint32_t crc) {
  RelayBroker::Manifest value;
  value.participantId = id(participant);
  value.runId = id(run);
  value.submissionId = id(submission);
  value.activityId = id("activity");
  value.totalBytes = bytes;
  value.crc32 = crc;
  return value;
}

void requestsAreBoundedAndExpiring() {
  RelayBroker broker;
  for (size_t i = 0; i < RelayBroker::WaitingRequestLimit; ++i) {
    RelayBroker::ActivityRequest request;
    request.participantId = id("student");
    request.runId = id("run");
    request.requestId = id(i == 0 ? "request0" : "request1");
    request.activityId = id("activity");
    request.expiresAt = 1000;
    if (i > 1) {
      // Distinct request keys, while keeping each fixed ID short.
      request.participantId = id(i % 2 ? "student" : "learner");
      request.runId = id(i < 5 ? "run-a" : "run-b");
      request.requestId = id(i < 5 ? "r-a" : "r-b");
    }
    // Avoid duplicate keys in this capacity check.
    if (i > 1) {
      char text[16] = "request";
      text[7] = static_cast<char>('0' + i);
      text[8] = '\0';
      request.requestId.set(text);
    }
    require(broker.requestActivity(request, 500) == RelayBroker::Result::Ok,
            "enqueue waiting activity request");
    if (i == 0)
      require(broker.requestActivity(request, 500) ==
                  RelayBroker::Result::Duplicate,
              "identical pending request retry is idempotent");
  }
  RelayBroker::ActivityRequest overflow;
  overflow.participantId = id("other");
  overflow.runId = id("run");
  overflow.requestId = id("overflow");
  overflow.activityId = id("activity");
  overflow.expiresAt = 1000;
  require(broker.requestActivity(overflow, 500) == RelayBroker::Result::Full,
          "queue refuses request beyond fixed capacity");
  require(broker.waitingRequestCount(1000) == 0,
          "expired requests are discarded");
  require(broker.requestActivity(overflow, 500) == RelayBroker::Result::Ok,
          "expired slot becomes available");
  require(broker.cancelActivityRequest(overflow.participantId, overflow.runId,
                                       overflow.requestId) ==
              RelayBroker::Result::Ok &&
              broker.waitingRequestCount(500) == 0,
          "request can be canceled");
  require(broker.requestActivity(overflow, 500) ==
              RelayBroker::Result::Duplicate,
          "canceled request retry cannot recreate the same queued request");
}

void submissionLifecycleAndDuplicateGuard() {
  static_assert(RelayBroker::MaxStreamBytes == 512 * 1024,
                "stream maximum exceeds the bounded relay RAM window");
  const std::array<uint8_t, 5> payload{{7, 11, 19, 23, 31}};
  const uint32_t checksum = crc32(payload.data(), payload.size());
  RelayBroker broker;
  const auto m = manifest("student", "run-1", "sub-1", payload.size(),
                          checksum);
  const RelayBroker::SubmissionKey key{m.participantId, m.runId,
                                       m.submissionId};
  require(broker.beginSubmission(m) == RelayBroker::Result::Ok,
          "producer starts manifest-bound stream");
  require(broker.beginSubmission(m) == RelayBroker::Result::Duplicate,
          "exact manifest retry is idempotent");
  auto conflicting = m;
  conflicting.crc32 ^= 1;
  require(broker.beginSubmission(conflicting) == RelayBroker::Result::Conflict,
          "submission key cannot be reused with a different CRC manifest");

  require(broker.acknowledgeChunk(key, 0) == RelayBroker::Result::NotReady,
          "receiver cannot ack an unread chunk");
  require(broker.pushChunk(key, 0, payload.data(), payload.size(), checksum) ==
              RelayBroker::Result::Ok,
          "producer chunk accepted");
  require(broker.finishSubmission(key) == RelayBroker::Result::Ok,
          "whole-stream CRC verified at producer finish");

  std::array<uint8_t, Relay::ChunkBytes> output{};
  size_t size = 0;
  require(broker.readChunk(key, 0, output.data(), output.size(), size) ==
                  RelayBroker::Result::Ok &&
              size == payload.size(),
          "receiver reads next stream chunk");
  require(broker.acknowledgeChunk(key, 0) == RelayBroker::Result::Ok,
          "receiver acknowledges read chunk");
  require(broker.acknowledgeDelivery(key) == RelayBroker::Result::Ok &&
              !broker.streamActive(),
          "verified receiver delivery releases active stream");
  require(broker.beginSubmission(m) == RelayBroker::Result::Duplicate,
          "receipt prevents same participant/run ID reuse");
  require(broker.cleanupSubmission(key) == RelayBroker::Result::Ok &&
              broker.beginSubmission(m) == RelayBroker::Result::Ok,
          "explicit cleanup frees receipt and its duplicate guard");
  broker.reset();
  require(!broker.streamActive() && broker.receiptCount() == 0,
          "reset clears volatile broker state");
}

void streamFailuresRemainBounded() {
  RelayBroker broker;
  auto oversized = manifest("student", "run", "large",
                            RelayBroker::MaxStreamBytes + 1, 0);
  require(broker.beginSubmission(oversized) == RelayBroker::Result::TooLarge,
          "manifest above stream limit is rejected");
  const std::array<uint8_t, 2> bytes{{1, 2}};
  auto bad = manifest("student", "run", "bad", bytes.size(), 0);
  RelayBroker::SubmissionKey key{bad.participantId, bad.runId,
                                 bad.submissionId};
  require(broker.beginSubmission(bad) == RelayBroker::Result::Ok,
          "bad checksum fixture starts");
  require(broker.pushChunk(key, 0, bytes.data(), bytes.size(),
                           crc32(bytes.data(), bytes.size())) ==
              RelayBroker::Result::Ok,
          "chunk crc is independently checked");
  require(broker.finishSubmission(key) ==
              RelayBroker::Result::ChecksumMismatch,
          "whole-stream manifest CRC mismatch prevents verified delivery");
  require(broker.acknowledgeDelivery(key) == RelayBroker::Result::NotReady,
          "failed verification cannot be delivered");
  broker.reset();
}

}  // namespace

int main() {
  requestsAreBoundedAndExpiring();
  submissionLifecycleAndDuplicateGuard();
  streamFailuresRemainBounded();
  std::cout << checks << " relay broker checks passed\n";
}
