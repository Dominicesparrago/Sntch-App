#pragma once

#include <cstdint>
#include <string>
#include <vector>

#include "sntch/hardware_auth.hpp"

namespace sntch {

// Only one run can hold transfer leases on a controller. Completed run records
// and their packages are retained when the teacher starts a different run.
class HardwareRun {
 public:
  explicit HardwareRun(Storage& storage) : storage_(storage) {}
  bool load();
  Response configure(const std::string& classroom, const Json& body, uint64_t now);
  Response ready(const std::string& participant, const Json& body);
  Response complete();
  Json status() const;
  Json archive() const;
  bool archived(const std::string& classroom, const std::string& run) const;
  const std::string& classroom() const { return classroom_; }
  const std::string& id() const { return id_; }
  const std::string& activity() const { return activity_; }
  bool scheduled() const { return !id_.empty(); }
  bool completeState() const { return complete_; }
  bool started(uint64_t now) const { return scheduled() && now >= start_; }
 const char* phase(uint64_t now) const;

 private:
  Json statusRecord(bool includeRevision) const;
  void advanceRevision();
  bool save() const;
  Storage& storage_;
  std::string classroom_, id_, activity_;
  std::vector<std::string> ready_;
  uint64_t start_ = 0, deadline_ = 0;
  uint32_t revision_ = 0;
  int rulesVersion_ = 0;
  bool complete_ = false;
};

uint64_t hardwareWallMs(const Json& body, const char* field);

}  // namespace sntch
