#include "sntch/volatile_storage.hpp"

#include <cstdlib>
#include <iostream>
#include <string>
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

void basicOperations() {
  VolatileStorage storage;
  require(storage.begin(), "begin volatile store");
  require(storage.totalBytes() == VolatileStorage::PoolBytes, "reports fixed pool capacity");
  require(storage.write("/class/session", "metadata"), "write metadata");
  require(storage.exists("/class/session"), "exists distinguishes stored path");
  require(storage.read("/class/session") == "metadata", "read stored bytes");
  require(storage.usedBytes() == 8, "used count tracks data bytes only");
  require(storage.write("/class/session", "updated"), "replace existing metadata");
  require(storage.read("/class/session") == "updated" && storage.usedBytes() == 7,
          "replacement updates data and accounting");
  require(storage.remove("/class/session") && !storage.exists("/class/session"),
          "remove releases entry");
  require(storage.usedBytes() == 0 && storage.read("/class/session").empty(),
          "removed data is no longer readable");
  require(storage.remove("/missing"), "removing a missing path succeeds");
}

void boundedAndAtomicWrites() {
  VolatileStorage storage;
  const std::string payload(VolatileStorage::PoolBytes, 'p');
  require(storage.writeAtomic("/metadata", payload), "fill exact pool capacity");
  require(storage.usedBytes() == VolatileStorage::PoolBytes, "exact capacity is accepted");
  require(!storage.writeAtomic("/metadata", payload + "x"), "oversized replacement rejected");
  require(storage.read("/metadata") == payload, "failed replacement preserves old value");
  require(!storage.write("/other", "x"), "full pool rejects additional data");
  require(!storage.exists("/other") && storage.usedBytes() == VolatileStorage::PoolBytes,
          "failed new write does not create an entry");
  require(storage.writeAtomic("/metadata", "small"), "replacement can free pool space");
  require(storage.usedBytes() == 5 && storage.read("/metadata") == "small",
          "successful atomic replacement commits in full");

  const std::string longPath(VolatileStorage::MaxPathBytes + 1, 'a');
  require(!storage.write(longPath, "x"), "path longer than 95 bytes rejected");
  require(!storage.write("", "x"), "empty path rejected");
  require(!storage.write(std::string("/bad\0path", 9), "x"), "embedded NUL path rejected");
}

void entryLimitAndListing() {
  VolatileStorage storage;
  for (size_t i = 0; i < VolatileStorage::MaxEntries; ++i) {
    const std::string path = "/class/item" + std::to_string(i);
    require(storage.write(path, ""), "zero-byte file consumes a descriptor");
    require(storage.exists(path), "zero-byte file remains present");
  }
  require(!storage.write("/class/overflow", ""), "reject descriptor beyond fixed entry limit");
  require(storage.writeAtomic("/class/item0", "x"), "existing path can update at entry limit");

  const std::vector<std::string> items = storage.list("/class");
  require(items.size() == VolatileStorage::MaxEntries, "list returns all matching paths");
  require(items.front() == "/class/item0" && items.back() == "/class/item9",
          "list paths are sorted lexicographically");
  require(storage.list("/elsewhere").empty(), "list omits non-matching paths");

  require(storage.remove("/class/item7"), "remove descriptor at capacity");
  require(storage.write("/class/replacement", ""), "released descriptor is reusable");
  require(storage.exists("/class/replacement"), "reused descriptor stores new path");
}

}  // namespace

int main() {
  basicOperations();
  boundedAndAtomicWrites();
  entryLimitAndListing();
  std::cout << checks << " volatile storage checks passed\n";
}
