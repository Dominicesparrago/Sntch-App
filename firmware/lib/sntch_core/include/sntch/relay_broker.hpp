#pragma once

#include <array>
#include <cstddef>
#include <cstdint>

#include "sntch/relay.hpp"

namespace sntch {

// Volatile coordinator around Relay. No Storage, heap-owned strings, or
// unbounded containers are used; adapters remain responsible for auth/roles.
class RelayBroker {
 public:
  static constexpr size_t IdentifierBytes = 49;  // 48 bytes plus NUL
  static constexpr size_t WaitingRequestLimit = 10;
  static constexpr size_t RequestReceiptLimit = 15;
  static constexpr size_t ReceiptLimit = 15;
  // A transfer can be larger than the RAM window: producer and consumer move
  // chunks through Relay with back-pressure while phones remain the source of
  // durable bytes.
  static constexpr uint32_t MaxStreamBytes = Relay::MaxTransferBytes;
  static constexpr uint32_t MaxRequestLifetimeMs = 600000;

  struct Identifier {
    std::array<char, IdentifierBytes> bytes{};
    bool set(const char* text);
    bool valid() const;
    bool equals(const Identifier& other) const;
  };

  struct ActivityRequest {
    Identifier participantId;
    Identifier runId;
    Identifier requestId;
    Identifier activityId;
    uint32_t expiresAt = 0;
  };

  struct Manifest {
    Identifier participantId;
    Identifier runId;
    Identifier submissionId;
    Identifier activityId;
    uint32_t totalBytes = 0;
    uint32_t crc32 = 0;
  };

  struct SubmissionKey {
    Identifier participantId;
    Identifier runId;
    Identifier submissionId;
  };

  enum class Result : uint8_t {
    Ok, Duplicate, Busy, Invalid, Full, NotFound, Expired, Conflict,
    TooLarge, OutOfOrder, WindowFull, ChecksumMismatch, NotReady, Complete,
    Failed
  };

  RelayBroker() = default;

  // Exact retries, including expiry, are idempotent until the request expires,
  // even after it is taken/canceled. Expiry is bounded by MaxRequestLifetimeMs.
  Result requestActivity(const ActivityRequest& request, uint32_t now);
  Result findActivityRequest(const Identifier& requestId, ActivityRequest& request,
                             uint32_t now);
  // Consumes the oldest live request. Empty/expired queues return NotReady.
  Result takeActivityRequest(ActivityRequest& request, uint32_t now);
  Result cancelActivityRequest(const Identifier& participantId,
                               const Identifier& runId,
                               const Identifier& requestId);
  size_t waitingRequestCount(uint32_t now);

  // Producer-facing. The entire manifest (length and whole-stream CRC
  // included) is passed to Relay::begin; exact manifest retries are idempotent.
  Result beginSubmission(const Manifest& manifest);
  Result pushChunk(const SubmissionKey& key, uint32_t index,
                   const uint8_t* data, size_t size, uint32_t chunkCrc);
  Result finishSubmission(const SubmissionKey& key);

  // Receiver-facing ordered read/ack. A chunk must have been read before its
  // ack. Delivery ack additionally requires verified whole CRC and all chunks.
  Result readChunk(const SubmissionKey& key, uint32_t index, uint8_t* output,
                   size_t capacity, size_t& size);
  Result acknowledgeChunk(const SubmissionKey& key, uint32_t index);
  Result acknowledgeDelivery(const SubmissionKey& key);
  Result getManifest(const SubmissionKey& key, Manifest& manifest) const;
  bool verified(const SubmissionKey& key) const;
  uint32_t nextWrite(const SubmissionKey& key) const;
  uint32_t nextRead(const SubmissionKey& key) const;
  size_t listManifests(Manifest* output, size_t capacity,
                       bool verifiedOnly = true) const;

  // Frees metadata for a delivered submission. Calling cleanup explicitly
  // ends duplicate-ID protection for that key; reset clears all broker state.
  Result cleanupSubmission(const SubmissionKey& key);
  void reset();

  bool streamActive() const { return activeReceipt_ != NoReceipt; }
  size_t receiptCount() const;

 private:
  static constexpr size_t NoReceipt = ReceiptLimit;
  enum class ReceiptState : uint8_t { Empty, Streaming, Verified, Delivered };
  struct Receipt {
    Manifest manifest{};
    ReceiptState state = ReceiptState::Empty;
  };
  struct RequestSlot {
    ActivityRequest request{};
    bool occupied = false;
  };
  struct RequestReceipt {
    ActivityRequest request{};
    bool occupied = false;
  };

  std::array<RequestSlot, WaitingRequestLimit> requests_{};
  std::array<RequestReceipt, RequestReceiptLimit> requestReceipts_{};
  std::array<Receipt, ReceiptLimit> receipts_{};
  Relay relay_{};
  size_t activeReceipt_ = NoReceipt;
  bool readPending_ = false;

  static bool validManifest(const Manifest& manifest);
  static bool sameManifest(const Manifest& a, const Manifest& b);
  static bool sameRequest(const ActivityRequest& a, const ActivityRequest& b);
  static Result fromRelay(Relay::Result result);
  size_t findReceipt(const Identifier& participant, const Identifier& run,
                     const Identifier& submission) const;
  size_t findActive(const SubmissionKey& key) const;
  void expireRequests(uint32_t now);
};

}  // namespace sntch
