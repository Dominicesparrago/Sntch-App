#pragma once

#include <array>
#include <cstddef>
#include <cstdint>

namespace sntch {

// A volatile, bounded hand-off between a transport adapter and a downstream
// consumer. The relay never owns a Storage reference and never writes files.
class Relay {
 public:
  static constexpr size_t ChunkBytes = 2048;
  static constexpr size_t SlotCount = 4;
  // Four in-flight chunks plus one exact copy for retrying the latest
  // acknowledged chunk: 10 KiB of bounded payload RAM in total.
  static constexpr size_t RamBytes = ChunkBytes * (SlotCount + 1);
  static constexpr uint32_t MaxTransferBytes = 512 * 1024;

  enum class Result {
    Ok,
    Duplicate,
    Busy,
    Invalid,
    TooLarge,
    OutOfOrder,
    WindowFull,
    ChecksumMismatch,
    NotReady,
    Complete,
    Failed
  };

  Relay() = default;

  // Starts a transfer described by its exact byte count and whole-transfer
  // CRC-32/ISO-HDLC. Repeating the same begin is idempotent; another active
  // transfer must first be aborted or drained.
  Result begin(uint32_t totalBytes, uint32_t expectedCrc);

  // Accept exactly the next chunk, after checking its per-chunk CRC. An exact
  // retry still in the ring (or of the latest consumed chunk) returns
  // Duplicate. Conflicting retries and out-of-order chunks are rejected.
  Result push(uint32_t index, const uint8_t* data, size_t size,
              uint32_t chunkCrc);

  // Copies the next chunk to caller-owned memory. It remains in the ring until
  // acknowledge(), which is the consumer's explicit back-pressure signal.
  Result read(uint32_t index, uint8_t* output, size_t capacity,
              size_t& size) const;
  Result acknowledge(uint32_t index);

  // Call after all chunks have been pushed. Downstream commit/publication must
  // be gated on Ok; the relay does not roll back bytes already forwarded.
  Result finish();
  void abort();

  bool active() const { return state_ == State::Active; }
  bool verified() const { return state_ == State::Verified; }
  bool failed() const { return state_ == State::Failed; }
  uint32_t nextWrite() const { return nextWrite_; }
  uint32_t nextRead() const { return nextRead_; }
  uint32_t totalBytes() const { return totalBytes_; }

 private:
  enum class State : uint8_t { Idle, Active, Verified, Failed };

  struct Slot {
    std::array<uint8_t, ChunkBytes> data{};
    uint32_t index = 0;
    uint32_t crc = 0;
    size_t size = 0;
    bool occupied = false;
  };

  static uint32_t updateCrc(uint32_t crc, const uint8_t* data, size_t size);
  uint32_t chunkCount() const;
  size_t expectedChunkSize(uint32_t index) const;
  const Slot* find(uint32_t index) const;
  Slot* find(uint32_t index);

  std::array<Slot, SlotCount> slots_{};
  std::array<uint8_t, ChunkBytes> retiredData_{};
  State state_ = State::Idle;
  uint32_t totalBytes_ = 0;
  uint32_t expectedCrc_ = 0;
  uint32_t runningCrc_ = 0xffffffffu;
  uint32_t nextWrite_ = 0;
  uint32_t nextRead_ = 0;
  uint32_t retiredIndex_ = 0;
  uint32_t retiredCrc_ = 0;
  size_t retiredSize_ = 0;
  bool hasRetired_ = false;
};

}  // namespace sntch
