#include "sntch/relay.hpp"

#include <algorithm>
#include <array>
#include <cstdlib>
#include <iostream>
#include <vector>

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

uint32_t crc32(const uint8_t* data, size_t size) {
  uint32_t crc = 0xffffffffu;
  for (size_t i = 0; i < size; ++i) {
    crc ^= data[i];
    for (unsigned bit = 0; bit < 8; ++bit)
      crc = (crc >> 1) ^ ((crc & 1u) ? 0xedb88320u : 0u);
  }
  return crc ^ 0xffffffffu;
}

void lifecycleAndBackpressure() {
  static_assert(Relay::RamBytes == 10240, "relay payload budget stays bounded");
  require(Relay::MaxTransferBytes > Relay::RamBytes,
          "stream may exceed RAM without buffering a full package");
  std::vector<uint8_t> source(Relay::ChunkBytes * (Relay::SlotCount + 1) + 17);
  for (size_t i = 0; i < source.size(); ++i)
    source[i] = static_cast<uint8_t>((i * 37u + 11u) & 0xffu);

  Relay relay;
  require(relay.begin(static_cast<uint32_t>(source.size()), crc32(source.data(), source.size())) ==
              Relay::Result::Ok,
          "start volatile transfer");
  require(relay.begin(static_cast<uint32_t>(source.size()), crc32(source.data(), source.size())) ==
              Relay::Result::Duplicate,
          "repeated begin is idempotent");
  require(relay.begin(static_cast<uint32_t>(source.size() + 1), 0) == Relay::Result::Busy,
          "another manifest cannot replace active transfer");
  require(relay.finish() == Relay::Result::NotReady, "cannot finish incomplete transfer");
  require(relay.push(1, source.data(), Relay::ChunkBytes,
                     crc32(source.data(), Relay::ChunkBytes)) == Relay::Result::OutOfOrder,
          "reject out-of-order chunk");
  require(relay.push(0, source.data(), Relay::ChunkBytes - 1,
                     crc32(source.data(), Relay::ChunkBytes - 1)) == Relay::Result::Invalid,
          "reject short non-final chunk");

  for (uint32_t index = 0; index < Relay::SlotCount; ++index) {
    const size_t offset = static_cast<size_t>(index) * Relay::ChunkBytes;
    require(relay.push(index, source.data() + offset, Relay::ChunkBytes,
                       crc32(source.data() + offset, Relay::ChunkBytes)) == Relay::Result::Ok,
            "accept ordered chunk into bounded ring");
  }
  require(relay.push(Relay::SlotCount, source.data() + Relay::SlotCount * Relay::ChunkBytes,
                     Relay::ChunkBytes,
                     crc32(source.data() + Relay::SlotCount * Relay::ChunkBytes,
                           Relay::ChunkBytes)) == Relay::Result::WindowFull,
          "producer is back-pressured when all fixed slots are occupied");
  require(relay.push(2, source.data() + 2 * Relay::ChunkBytes, Relay::ChunkBytes,
                     crc32(source.data() + 2 * Relay::ChunkBytes, Relay::ChunkBytes)) ==
              Relay::Result::Duplicate,
          "identical unconsumed retry is acknowledged");

  std::array<uint8_t, Relay::ChunkBytes> output{};
  for (uint32_t index = 0; index < Relay::SlotCount + 2; ++index) {
    size_t size = 0;
    require(relay.read(index, output.data(), output.size(), size) == Relay::Result::Ok,
            "consumer reads only the next available chunk");
    const size_t expected = index == Relay::SlotCount + 1
                                ? 17
                                : Relay::ChunkBytes;
    require(size == expected &&
                std::equal(output.begin(), output.begin() + size,
                           source.begin() + static_cast<size_t>(index) * Relay::ChunkBytes),
            "forwarded bytes match source exactly");
    require(relay.acknowledge(index) == Relay::Result::Ok,
            "consumer acknowledgment frees one slot");
    if (index == 0) {
      const size_t nextOffset = static_cast<size_t>(Relay::SlotCount) * Relay::ChunkBytes;
      require(relay.push(Relay::SlotCount, source.data() + nextOffset, Relay::ChunkBytes,
                         crc32(source.data() + nextOffset, Relay::ChunkBytes)) == Relay::Result::Ok,
              "released slot accepts next full chunk");
    } else if (index == 1) {
      const size_t nextOffset = static_cast<size_t>(Relay::SlotCount + 1) * Relay::ChunkBytes;
      require(relay.push(Relay::SlotCount + 1, source.data() + nextOffset, 17,
                         crc32(source.data() + nextOffset, 17)) == Relay::Result::Ok,
              "released slot accepts final partial chunk");
    }
  }
  require(relay.finish() == Relay::Result::Ok, "whole-transfer checksum verifies");
  require(relay.verified() && relay.finish() == Relay::Result::Duplicate,
          "verified completion is stable and retryable");
  relay.abort();
  require(!relay.active() && !relay.verified() && relay.nextWrite() == 0,
          "abort clears transfer lifecycle");
}

void retriesAndIntegrity() {
  const std::array<uint8_t, 3> good{{0, 0xff, 0x12}};
  const std::array<uint8_t, 3> other{{0, 0xee, 0x12}};
  Relay relay;
  require(relay.begin(good.size(), crc32(good.data(), good.size())) == Relay::Result::Ok,
          "begin small transfer");
  require(relay.push(0, good.data(), good.size(), 0) == Relay::Result::ChecksumMismatch,
          "reject bad chunk checksum without advancing");
  require(relay.nextWrite() == 0, "bad chunk does not consume sequence number");
  require(relay.push(0, good.data(), good.size(), crc32(good.data(), good.size())) ==
              Relay::Result::Ok,
          "valid retry accepted");
  require(relay.push(0, other.data(), other.size(), crc32(other.data(), other.size())) ==
              Relay::Result::Failed,
          "conflicting duplicate rejected");
  require(relay.failed() && relay.push(1, good.data(), good.size(), 0) == Relay::Result::Failed,
          "conflicting duplicate closes transfer until recovery");
  relay.abort();

  require(relay.begin(good.size(), crc32(good.data(), good.size()) ^ 1u) == Relay::Result::Ok,
          "restart after explicit abort");
  require(relay.push(0, good.data(), good.size(), crc32(good.data(), good.size())) ==
              Relay::Result::Ok,
          "accept chunk for final-integrity check");
  require(relay.finish() == Relay::Result::ChecksumMismatch && relay.failed(),
          "bad whole-transfer checksum fails closed");
  relay.abort();

  require(relay.begin(Relay::MaxTransferBytes + 1, 0) == Relay::Result::TooLarge,
          "reject transfer over documented maximum");
  require(relay.begin(0, 0) == Relay::Result::Invalid, "reject empty transfer");
}

void consumedRetryAndRecovery() {
  const std::array<uint8_t, 4> bytes{{1, 2, 3, 4}};
  Relay relay;
  const auto checksum = crc32(bytes.data(), bytes.size());
  require(relay.begin(bytes.size(), checksum) == Relay::Result::Ok, "begin retry fixture");
  require(relay.push(0, bytes.data(), bytes.size(), checksum) == Relay::Result::Ok,
          "accept first chunk");
  require(relay.acknowledge(0) == Relay::Result::Ok, "acknowledge forwarded chunk");
  require(relay.push(0, bytes.data(), bytes.size(), checksum) == Relay::Result::Duplicate,
          "latest consumed chunk remains safely retryable");
  require(relay.finish() == Relay::Result::Ok, "finish verified retry fixture");

  // An MCU reboot discards this object; a fresh instance has no transfer state.
  Relay afterRestart;
  require(!afterRestart.active() && afterRestart.nextWrite() == 0 &&
              afterRestart.finish() == Relay::Result::NotReady,
          "new relay instance recovers as empty volatile state");
}

}  // namespace

int main() {
  lifecycleAndBackpressure();
  retriesAndIntegrity();
  consumedRetryAndRecovery();
  std::cout << checks << " relay checks passed\n";
}
