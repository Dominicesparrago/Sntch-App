#include "sntch/volatile_storage.hpp"

#include <algorithm>
#include <cstring>

namespace sntch {
namespace {

bool validPath(const std::string& path) {
  if (path.empty() || path.size() > VolatileStorage::MaxPathBytes) return false;
  return path.find('\0') == std::string::npos;
}

}  // namespace

VolatileStorage::VolatileStorage() : pool_{}, entries_{}, used_(0) {}

bool VolatileStorage::begin() {
  // This storage is intentionally volatile; begin never restores prior data.
  return true;
}

int VolatileStorage::find(const std::string& path) const {
  if (!validPath(path)) return -1;
  for (size_t i = 0; i < entries_.size(); ++i) {
    if (entries_[i].active && path == entries_[i].path) return static_cast<int>(i);
  }
  return -1;
}

int VolatileStorage::freeEntry() const {
  for (size_t i = 0; i < entries_.size(); ++i)
    if (!entries_[i].active) return static_cast<int>(i);
  return -1;
}

std::string VolatileStorage::read(const std::string& path) {
  const int index = find(path);
  if (index < 0) return std::string();
  const Entry& entry = entries_[static_cast<size_t>(index)];
  return std::string(reinterpret_cast<const char*>(pool_.data() + entry.offset), entry.size);
}

bool VolatileStorage::exists(const std::string& path) {
  return find(path) >= 0;
}

bool VolatileStorage::write(const std::string& path, const std::string& data) {
  return store(path, data);
}

bool VolatileStorage::writeAtomic(const std::string& path, const std::string& data) {
  // A synchronous in-memory replacement needs no temporary file. store()
  // completes all rejection checks before changing the pool or descriptors.
  return store(path, data);
}

bool VolatileStorage::store(const std::string& path, const std::string& data) {
  if (!validPath(path) || data.size() > PoolBytes) return false;

  const int existing = find(path);
  const int target = existing >= 0 ? existing : freeEntry();
  if (target < 0) return false;

  const size_t oldSize = existing >= 0 ? entries_[static_cast<size_t>(existing)].size : 0;
  if (used_ - oldSize > PoolBytes - data.size()) return false;

  // All remaining steps are bounded, non-failing memory operations. Repack
  // first (excluding the previous value), then commit the replacement.
  compact(existing);
  Entry& entry = entries_[static_cast<size_t>(target)];
  std::memcpy(entry.path, path.c_str(), path.size() + 1);
  entry.offset = used_;
  entry.size = data.size();
  entry.active = true;
  if (!data.empty())
    std::memcpy(pool_.data() + used_, data.data(), data.size());
  used_ += data.size();
  // Also erase bytes released by replacement and any prior fragmentation.
  std::fill(pool_.begin() + used_, pool_.end(), 0);
  return true;
}

void VolatileStorage::compact(int excludedEntry) {
  size_t cursor = 0;
  std::array<size_t, MaxEntries> order{};
  size_t count = 0;
  for (size_t i = 0; i < entries_.size(); ++i) {
    if (entries_[i].active && static_cast<int>(i) != excludedEntry)
      order[count++] = i;
  }
  // Preserve physical order so each leftward move cannot overwrite an extent
  // that has not yet been copied.
  for (size_t i = 1; i < count; ++i) {
    const size_t candidate = order[i];
    size_t j = i;
    while (j > 0 && entries_[order[j - 1]].offset > entries_[candidate].offset) {
      order[j] = order[j - 1];
      --j;
    }
    order[j] = candidate;
  }

  for (size_t i = 0; i < count; ++i) {
    const size_t index = order[i];
    Entry& entry = entries_[index];
    if (entry.size != 0 && entry.offset != cursor)
      std::memmove(pool_.data() + cursor, pool_.data() + entry.offset, entry.size);
    entry.offset = cursor;
    cursor += entry.size;
  }
  used_ = cursor;
  std::fill(pool_.begin() + used_, pool_.end(), 0);
  if (excludedEntry >= 0) {
    Entry& removed = entries_[static_cast<size_t>(excludedEntry)];
    removed.active = false;
    removed.path[0] = '\0';
    removed.offset = 0;
    removed.size = 0;
  }
}

bool VolatileStorage::remove(const std::string& path) {
  const int index = find(path);
  if (index < 0) return true;
  compact(index);
  return true;
}

std::vector<std::string> VolatileStorage::list(const std::string& dir) {
  std::vector<std::string> result;
  std::string prefix = dir;
  if (!prefix.empty() && prefix[prefix.size() - 1] != '/') prefix += '/';

  for (const Entry& entry : entries_) {
    if (entry.active) {
      const std::string path(entry.path);
      if (path.compare(0, prefix.size(), prefix) == 0) result.push_back(path);
    }
  }
  std::sort(result.begin(), result.end());
  return result;
}

uint64_t VolatileStorage::usedBytes() { return used_; }

uint64_t VolatileStorage::totalBytes() { return PoolBytes; }

}  // namespace sntch
