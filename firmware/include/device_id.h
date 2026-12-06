#pragma once

#include <cstdint>
#include <cstdio>
#include <string>

namespace sntch_fw {

inline std::string deviceIdFromEfuseMac(std::uint64_t mac) {
  // ESP.getEfuseMac() writes the first MAC octet into the low byte on ESP32.
  char result[sizeof("sntch-000000000000")];
  std::snprintf(result, sizeof result, "sntch-%02x%02x%02x%02x%02x%02x",
                static_cast<unsigned int>(mac & 0xff),
                static_cast<unsigned int>((mac >> 8) & 0xff),
                static_cast<unsigned int>((mac >> 16) & 0xff),
                static_cast<unsigned int>((mac >> 24) & 0xff),
                static_cast<unsigned int>((mac >> 32) & 0xff),
                static_cast<unsigned int>((mac >> 40) & 0xff));
  return result;
}

}  // namespace sntch_fw
