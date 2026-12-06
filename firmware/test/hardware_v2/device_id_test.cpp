#include "device_id.h"

#include <cassert>

int main() {
  assert(sntch_fw::deviceIdFromEfuseMac(0xe09d9c470968ULL) == "sntch-6809479c9de0");
  assert(sntch_fw::deviceIdFromEfuseMac(0x060504030200ULL) == "sntch-000203040506");
}
