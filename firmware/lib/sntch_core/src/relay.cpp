#include "sntch/relay.hpp"

#include <cstring>

namespace sntch {
namespace {

constexpr uint32_t CrcInitial = 0xffffffffu;
constexpr uint32_t CrcFinalXor = 0xffffffffu;

}  // namespace

uint32_t Relay::updateCrc(uint32_t crc, const uint8_t* data, size_t size) {
  for (size_t i = 0; i < size; ++i) {
    crc ^= data[i];
    for (unsigned bit = 0; bit < 8; ++bit)
      crc = (crc >> 1) ^ ((crc & 1u) ? 0xedb88320u : 0u);
  }
  return crc;
}

uint32_t Relay::chunkCount() const {
  return (totalBytes_ + static_cast<uint32_t>(ChunkBytes) - 1) /
         static_cast<uint32_t>(ChunkBytes);
}

size_t Relay::expectedChunkSize(uint32_t index) const {
  if (index >= chunkCount()) return 0;
  if (index + 1 < chunkCount()) return ChunkBytes;
  return totalBytes_ - static_cast<size_t>(index) * ChunkBytes;
}

const Relay::Slot* Relay::find(uint32_t index) const {
  const Slot& slot = slots_[index % SlotCount];
  return slot.occupied && slot.index == index ? &slot : nullptr;
}

Relay::Slot* Relay::find(uint32_t index) {
  Slot& slot = slots_[index % SlotCount];
  return slot.occupied && slot.index == index ? &slot : nullptr;
}

Relay::Result Relay::begin(uint32_t totalBytes, uint32_t expectedCrc) {
  if (totalBytes == 0) return Result::Invalid;
  if (totalBytes > MaxTransferBytes) return Result::TooLarge;
  if (state_ != State::Idle) {
    if (state_ == State::Active && totalBytes_ == totalBytes &&
        expectedCrc_ == expectedCrc)
      return Result::Duplicate;
    return Result::Busy;
  }

  totalBytes_ = totalBytes;
  expectedCrc_ = expectedCrc;
  runningCrc_ = CrcInitial;
  nextWrite_ = 0;
  nextRead_ = 0;
  retiredIndex_ = retiredCrc_ = 0;
  retiredSize_ = 0;
  hasRetired_ = false;
  for (auto& slot : slots_) slot.occupied = false;
  state_ = State::Active;
  return Result::Ok;
}

Relay::Result Relay::push(uint32_t index, const uint8_t* data, size_t size,
                          uint32_t chunkCrc) {
  if (state_ == State::Failed) return Result::Failed;
  if (state_ != State::Active) return Result::NotReady;
  if (!data || size == 0 || index >= chunkCount()) return Result::Invalid;

  const size_t expectedSize = expectedChunkSize(index);
  if (size != expectedSize) return Result::Invalid;
  const uint32_t actualChunkCrc = updateCrc(CrcInitial, data, size) ^ CrcFinalXor;
  if (actualChunkCrc != chunkCrc) return Result::ChecksumMismatch;

  if (index < nextWrite_) {
    if (const Slot* saved = find(index)) {
      if (saved->size == size && saved->crc == chunkCrc &&
          std::memcmp(saved->data.data(), data, size) == 0)
        return Result::Duplicate;
      state_ = State::Failed;
      return Result::Failed;
    }
    if (hasRetired_ && index == retiredIndex_) {
      if (retiredSize_ == size && retiredCrc_ == chunkCrc &&
          std::memcmp(retiredData_.data(), data, size) == 0)
        return Result::Duplicate;
      state_ = State::Failed;
      return Result::Failed;
    }
    return Result::OutOfOrder;
  }
  if (index != nextWrite_) return Result::OutOfOrder;

  Slot& slot = slots_[index % SlotCount];
  if (slot.occupied) return Result::WindowFull;

  std::memcpy(slot.data.data(), data, size);
  slot.index = index;
  slot.crc = chunkCrc;
  slot.size = size;
  slot.occupied = true;
  runningCrc_ = updateCrc(runningCrc_, data, size);
  ++nextWrite_;
  return Result::Ok;
}

Relay::Result Relay::read(uint32_t index, uint8_t* output, size_t capacity,
                          size_t& size) const {
  size = 0;
  if (state_ == State::Failed) return Result::Failed;
  if (state_ == State::Idle || index != nextRead_) return Result::OutOfOrder;
  const Slot* slot = find(index);
  if (!slot) return Result::NotReady;
  if (!output || capacity < slot->size) return Result::Invalid;
  std::memcpy(output, slot->data.data(), slot->size);
  size = slot->size;
  return Result::Ok;
}

Relay::Result Relay::acknowledge(uint32_t index) {
  if (state_ == State::Failed) return Result::Failed;
  if (state_ == State::Idle || index != nextRead_) return Result::OutOfOrder;
  Slot* slot = find(index);
  if (!slot) return Result::NotReady;
  retiredIndex_ = index;
  retiredCrc_ = slot->crc;
  retiredSize_ = slot->size;
  std::memcpy(retiredData_.data(), slot->data.data(), slot->size);
  hasRetired_ = true;
  slot->occupied = false;
  ++nextRead_;
  return Result::Ok;
}

Relay::Result Relay::finish() {
  if (state_ == State::Failed) return Result::Failed;
  if (state_ == State::Verified) return Result::Duplicate;
  if (state_ != State::Active) return Result::NotReady;
  if (nextWrite_ != chunkCount()) return Result::NotReady;
  if ((runningCrc_ ^ CrcFinalXor) != expectedCrc_) {
    state_ = State::Failed;
    return Result::ChecksumMismatch;
  }
  state_ = State::Verified;
  return Result::Ok;
}

void Relay::abort() {
  for (auto& slot : slots_) {
    // Clear payload as well as metadata so aborted academic data is not left
    // resident in the relay's fixed RAM slots.
    slot.data.fill(0);
    slot.occupied = false;
    slot.index = slot.crc = 0;
    slot.size = 0;
  }
  retiredData_.fill(0);
  state_ = State::Idle;
  totalBytes_ = expectedCrc_ = runningCrc_ = 0;
  nextWrite_ = nextRead_ = retiredIndex_ = retiredCrc_ = 0;
  retiredSize_ = 0;
  hasRetired_ = false;
}

}  // namespace sntch
