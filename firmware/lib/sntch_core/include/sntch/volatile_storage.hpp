#pragma once

#include "sntch/storage.hpp"

#include <array>
#include <cstddef>
#include <cstdint>

namespace sntch {

// Bounded, non-persistent storage for small classroom/session metadata.
// Package payloads belong in Relay, not this 48 KiB metadata pool.
class VolatileStorage : public Storage {
 public:
  // Sized to leave working RAM for Wi-Fi, HTTPS, the display, and route parsing
  // on the ESP32-WROOM target while keeping metadata capacity explicit.
  static constexpr size_t PoolBytes = 48 * 1024;
  static constexpr size_t MaxEntries = 48;
  static constexpr size_t MaxPathBytes = 95;

  VolatileStorage();

  bool begin() override;
  std::string read(const std::string& path) override;
  bool exists(const std::string& path) override;
  bool write(const std::string& path, const std::string& data) override;
  bool writeAtomic(const std::string& path, const std::string& data) override;
  bool remove(const std::string& path) override;
  std::vector<std::string> list(const std::string& dir) override;
  uint64_t usedBytes() override;
  uint64_t totalBytes() override;

 private:
  struct Entry {
    char path[MaxPathBytes + 1];
    size_t offset;
    size_t size;
    bool active;
  };

  int find(const std::string& path) const;
  int freeEntry() const;
  bool store(const std::string& path, const std::string& data);
  void compact(int excludedEntry);

  std::array<uint8_t, PoolBytes> pool_;
  std::array<Entry, MaxEntries> entries_;
  size_t used_;
};

}  // namespace sntch
