#include "sntch/relay_broker.hpp"

#include <cstring>

namespace sntch {

bool RelayBroker::Identifier::set(const char* text) {
  bytes.fill(0);
  if (!text || !text[0]) return false;
  size_t length = 0;
  while (length < bytes.size() && text[length]) ++length;
  if (length == 0 || length >= bytes.size()) {
    bytes.fill(0);
    return false;
  }
  std::memcpy(bytes.data(), text, length);
  return true;
}

bool RelayBroker::Identifier::valid() const {
  if (bytes[0] == '\0') return false;
  bool terminated = false;
  for (char byte : bytes) {
    if (terminated && byte != '\0') return false;
    if (byte == '\0') terminated = true;
  }
  return terminated;
}

bool RelayBroker::Identifier::equals(const Identifier& other) const {
  return std::memcmp(bytes.data(), other.bytes.data(), bytes.size()) == 0;
}

bool RelayBroker::validManifest(const Manifest& m) {
  return m.participantId.valid() && m.runId.valid() &&
         m.submissionId.valid() && m.activityId.valid() && m.totalBytes > 0 &&
         m.totalBytes <= MaxStreamBytes;
}

bool RelayBroker::sameManifest(const Manifest& a, const Manifest& b) {
  return a.participantId.equals(b.participantId) &&
         a.runId.equals(b.runId) &&
         a.submissionId.equals(b.submissionId) &&
         a.activityId.equals(b.activityId) && a.totalBytes == b.totalBytes &&
         a.crc32 == b.crc32;
}

bool RelayBroker::sameRequest(const ActivityRequest& a,
                              const ActivityRequest& b) {
  return a.participantId.equals(b.participantId) &&
         a.runId.equals(b.runId) && a.requestId.equals(b.requestId) &&
         a.activityId.equals(b.activityId);
}

RelayBroker::Result RelayBroker::fromRelay(Relay::Result result) {
  switch (result) {
    case Relay::Result::Ok: return Result::Ok;
    case Relay::Result::Duplicate: return Result::Duplicate;
    case Relay::Result::Busy: return Result::Busy;
    case Relay::Result::Invalid: return Result::Invalid;
    case Relay::Result::TooLarge: return Result::TooLarge;
    case Relay::Result::OutOfOrder: return Result::OutOfOrder;
    case Relay::Result::WindowFull: return Result::WindowFull;
    case Relay::Result::ChecksumMismatch: return Result::ChecksumMismatch;
    case Relay::Result::NotReady: return Result::NotReady;
    case Relay::Result::Complete: return Result::Complete;
    case Relay::Result::Failed: return Result::Failed;
  }
  return Result::Failed;
}

size_t RelayBroker::findReceipt(const Identifier& participant,
                                const Identifier& run,
                                const Identifier& submission) const {
  for (size_t i = 0; i < receipts_.size(); ++i) {
    const Receipt& r = receipts_[i];
    if (r.state != ReceiptState::Empty &&
        r.manifest.participantId.equals(participant) &&
        r.manifest.runId.equals(run) &&
        r.manifest.submissionId.equals(submission))
      return i;
  }
  return NoReceipt;
}

size_t RelayBroker::findActive(const SubmissionKey& key) const {
  if (activeReceipt_ == NoReceipt) return NoReceipt;
  const Manifest& m = receipts_[activeReceipt_].manifest;
  return m.participantId.equals(key.participantId) &&
                 m.runId.equals(key.runId) &&
                 m.submissionId.equals(key.submissionId)
             ? activeReceipt_
             : NoReceipt;
}

void RelayBroker::expireRequests(uint32_t now) {
  for (auto& slot : requests_) {
    if (slot.occupied &&
        static_cast<int32_t>(now - slot.request.expiresAt) >= 0) {
      slot.request = ActivityRequest{};
      slot.occupied = false;
    }
  }
  for (auto& receipt : requestReceipts_) {
    if (receipt.occupied &&
        static_cast<int32_t>(now - receipt.request.expiresAt) >= 0) {
      receipt.request = ActivityRequest{};
      receipt.occupied = false;
    }
  }
}

RelayBroker::Result RelayBroker::requestActivity(const ActivityRequest& r,
                                                  uint32_t now) {
  if (!r.participantId.valid() || !r.runId.valid() || !r.requestId.valid() ||
      !r.activityId.valid())
    return Result::Invalid;
  const uint32_t lifetime = r.expiresAt - now;
  if (!lifetime || lifetime > MaxRequestLifetimeMs) return Result::Invalid;
  expireRequests(now);
  for (const auto& receipt : requestReceipts_) {
    if (receipt.occupied &&
        receipt.request.participantId.equals(r.participantId) &&
        receipt.request.runId.equals(r.runId) &&
        receipt.request.requestId.equals(r.requestId))
      return sameRequest(receipt.request, r) ? Result::Duplicate
                                              : Result::Conflict;
  }
  size_t freeReceipt = RequestReceiptLimit;
  for (size_t i = 0; i < requestReceipts_.size(); ++i)
    if (!requestReceipts_[i].occupied) {
      freeReceipt = i;
      break;
    }
  if (freeReceipt == RequestReceiptLimit) return Result::Full;
  for (auto& slot : requests_) {
    if (!slot.occupied) {
      slot.request = r;
      slot.occupied = true;
      requestReceipts_[freeReceipt].request = r;
      requestReceipts_[freeReceipt].occupied = true;
      return Result::Ok;
    }
  }
  return Result::Full;
}

RelayBroker::Result RelayBroker::findActivityRequest(
    const Identifier& requestId, ActivityRequest& out, uint32_t now) {
  if (!requestId.valid()) return Result::Invalid;
  expireRequests(now);
  for (const auto& receipt : requestReceipts_) {
    if (receipt.occupied && receipt.request.requestId.equals(requestId)) {
      out = receipt.request;
      return Result::Ok;
    }
  }
  out = ActivityRequest{};
  return Result::NotFound;
}

RelayBroker::Result RelayBroker::takeActivityRequest(ActivityRequest& out,
                                                      uint32_t now) {
  expireRequests(now);
  for (auto& slot : requests_) {
    if (slot.occupied) {
      out = slot.request;
      slot.request = ActivityRequest{};
      slot.occupied = false;
      return Result::Ok;
    }
  }
  out = ActivityRequest{};
  return Result::NotReady;
}

RelayBroker::Result RelayBroker::cancelActivityRequest(
    const Identifier& participant, const Identifier& run,
    const Identifier& requestId) {
  if (!participant.valid() || !run.valid() || !requestId.valid())
    return Result::Invalid;
  for (auto& slot : requests_) {
    if (slot.occupied &&
        slot.request.participantId.equals(participant) &&
        slot.request.runId.equals(run) &&
        slot.request.requestId.equals(requestId)) {
      slot.request = ActivityRequest{};
      slot.occupied = false;
      return Result::Ok;
    }
  }
  return Result::NotFound;
}

size_t RelayBroker::waitingRequestCount(uint32_t now) {
  expireRequests(now);
  size_t count = 0;
  for (const auto& slot : requests_)
    if (slot.occupied) ++count;
  return count;
}

RelayBroker::Result RelayBroker::beginSubmission(const Manifest& manifest) {
  if (!validManifest(manifest))
    return manifest.totalBytes > MaxStreamBytes ? Result::TooLarge
                                                : Result::Invalid;
  const size_t existing =
      findReceipt(manifest.participantId, manifest.runId, manifest.submissionId);
  if (existing != NoReceipt) {
    return sameManifest(receipts_[existing].manifest, manifest)
               ? Result::Duplicate
               : Result::Conflict;
  }
  if (activeReceipt_ != NoReceipt) return Result::Busy;

  size_t freeReceipt = NoReceipt;
  for (size_t i = 0; i < receipts_.size(); ++i) {
    if (receipts_[i].state == ReceiptState::Empty) {
      freeReceipt = i;
      break;
    }
  }
  if (freeReceipt == NoReceipt) {
    // Retain delivered receipts for retries until space is needed, then
    // reclaim a bounded, completed record.
    for (size_t i = 0; i < receipts_.size(); ++i) {
      if (receipts_[i].state == ReceiptState::Delivered) {
        freeReceipt = i;
        receipts_[i] = Receipt{};
        break;
      }
    }
  }
  if (freeReceipt == NoReceipt) return Result::Full;
  const Relay::Result result = relay_.begin(manifest.totalBytes, manifest.crc32);
  if (result != Relay::Result::Ok && result != Relay::Result::Duplicate)
    return fromRelay(result);
  receipts_[freeReceipt].manifest = manifest;
  receipts_[freeReceipt].state = ReceiptState::Streaming;
  activeReceipt_ = freeReceipt;
  readPending_ = false;
  return Result::Ok;
}

RelayBroker::Result RelayBroker::pushChunk(const SubmissionKey& key,
                                            uint32_t index,
                                            const uint8_t* data, size_t size,
                                            uint32_t chunkCrc) {
  if (!key.participantId.valid() || !key.runId.valid() ||
      !key.submissionId.valid())
    return Result::Invalid;
  if (findActive(key) == NoReceipt) return Result::NotFound;
  return fromRelay(relay_.push(index, data, size, chunkCrc));
}

RelayBroker::Result RelayBroker::finishSubmission(const SubmissionKey& key) {
  if (!key.participantId.valid() || !key.runId.valid() ||
      !key.submissionId.valid())
    return Result::Invalid;
  if (activeReceipt_ == NoReceipt) {
    const size_t i = findReceipt(key.participantId, key.runId, key.submissionId);
    return i != NoReceipt && receipts_[i].state >= ReceiptState::Verified
               ? Result::Duplicate
               : Result::NotFound;
  }
  if (findActive(key) == NoReceipt) return Result::NotFound;
  const Relay::Result result = relay_.finish();
  if (result == Relay::Result::Ok || result == Relay::Result::Duplicate)
    receipts_[activeReceipt_].state = ReceiptState::Verified;
  return fromRelay(result);
}

RelayBroker::Result RelayBroker::readChunk(const SubmissionKey& key,
                                            uint32_t index, uint8_t* output,
                                            size_t capacity, size_t& size) {
  size = 0;
  if (!key.participantId.valid() || !key.runId.valid() ||
      !key.submissionId.valid())
    return Result::Invalid;
  if (findActive(key) == NoReceipt) return Result::NotFound;
  const Relay::Result result = relay_.read(index, output, capacity, size);
  if (result == Relay::Result::Ok) readPending_ = true;
  return fromRelay(result);
}

RelayBroker::Result RelayBroker::acknowledgeChunk(const SubmissionKey& key,
                                                   uint32_t index) {
  if (!key.participantId.valid() || !key.runId.valid() ||
      !key.submissionId.valid())
    return Result::Invalid;
  if (findActive(key) == NoReceipt) return Result::NotFound;
  if (index < relay_.nextRead())
    return index + 1 == relay_.nextRead() ? Result::Duplicate
                                          : Result::OutOfOrder;
  if (!readPending_) return Result::NotReady;
  const Relay::Result result = relay_.acknowledge(index);
  if (result == Relay::Result::Ok) readPending_ = false;
  return fromRelay(result);
}

RelayBroker::Result RelayBroker::acknowledgeDelivery(
    const SubmissionKey& key) {
  if (!key.participantId.valid() || !key.runId.valid() ||
      !key.submissionId.valid())
    return Result::Invalid;
  if (findActive(key) == NoReceipt) {
    const size_t i = findReceipt(key.participantId, key.runId, key.submissionId);
    return i != NoReceipt && receipts_[i].state == ReceiptState::Delivered
               ? Result::Duplicate
               : Result::NotFound;
  }
  Receipt& receipt = receipts_[activeReceipt_];
  if (receipt.state != ReceiptState::Verified) return Result::NotReady;
  const uint32_t count =
      (receipt.manifest.totalBytes + Relay::ChunkBytes - 1) / Relay::ChunkBytes;
  if (relay_.nextRead() != count) return Result::NotReady;
  receipt.state = ReceiptState::Delivered;
  relay_.abort();
  activeReceipt_ = NoReceipt;
  readPending_ = false;
  return Result::Ok;
}

RelayBroker::Result RelayBroker::getManifest(const SubmissionKey& key,
                                              Manifest& out) const {
  if (!key.participantId.valid() || !key.runId.valid() ||
      !key.submissionId.valid())
    return Result::Invalid;
  const size_t i = findReceipt(key.participantId, key.runId, key.submissionId);
  if (i == NoReceipt) return Result::NotFound;
  out = receipts_[i].manifest;
  return Result::Ok;
}

bool RelayBroker::verified(const SubmissionKey& key) const {
  if (!key.participantId.valid() || !key.runId.valid() ||
      !key.submissionId.valid())
    return false;
  const size_t i = findReceipt(key.participantId, key.runId, key.submissionId);
  return i != NoReceipt && receipts_[i].state >= ReceiptState::Verified;
}

uint32_t RelayBroker::nextWrite(const SubmissionKey& key) const {
  return findActive(key) == NoReceipt ? 0 : relay_.nextWrite();
}

uint32_t RelayBroker::nextRead(const SubmissionKey& key) const {
  return findActive(key) == NoReceipt ? 0 : relay_.nextRead();
}

size_t RelayBroker::listManifests(Manifest* output, size_t capacity,
                                  bool verifiedOnly) const {
  if (!output || capacity == 0) return 0;
  size_t count = 0;
  for (const auto& receipt : receipts_) {
    if (receipt.state == ReceiptState::Empty ||
        (verifiedOnly && receipt.state < ReceiptState::Verified))
      continue;
    if (count == capacity) break;
    output[count++] = receipt.manifest;
  }
  return count;
}

RelayBroker::Result RelayBroker::cleanupSubmission(const SubmissionKey& key) {
  if (!key.participantId.valid() || !key.runId.valid() ||
      !key.submissionId.valid())
    return Result::Invalid;
  const size_t i = findReceipt(key.participantId, key.runId, key.submissionId);
  if (i == NoReceipt) return Result::NotFound;
  if (receipts_[i].state != ReceiptState::Delivered) return Result::NotReady;
  receipts_[i].manifest = Manifest{};
  receipts_[i].state = ReceiptState::Empty;
  return Result::Ok;
}

void RelayBroker::reset() {
  relay_.abort();
  activeReceipt_ = NoReceipt;
  readPending_ = false;
  for (auto& slot : requests_) {
    slot.request = ActivityRequest{};
    slot.occupied = false;
  }
  for (auto& receipt : requestReceipts_) {
    receipt.request = ActivityRequest{};
    receipt.occupied = false;
  }
  for (auto& receipt : receipts_) {
    receipt.manifest = Manifest{};
    receipt.state = ReceiptState::Empty;
  }
}

size_t RelayBroker::receiptCount() const {
  size_t count = 0;
  for (const auto& receipt : receipts_)
    if (receipt.state != ReceiptState::Empty) ++count;
  return count;
}

}  // namespace sntch
