#pragma once

#include "sntch/api.hpp"
#include "sntch/storage.hpp"

namespace sntch {

// The router supplies authenticated identity and current transfer leases.
// None of these fields are accepted from an untrusted package request.
struct PackageAccess {
  bool teacher = false;
  std::string classroom;
  std::string run;
  std::string participant;
  bool downloadLease = false;
  bool uploadLease = false;
};

class Packages {
 public:
  static constexpr unsigned ChunkBytes = 2048;
  static constexpr unsigned ActivityMaxBytes = 512 * 1024;
  static constexpr unsigned SubmissionMaxBytes = 64 * 1024;
  static constexpr unsigned MaxBodyBytes = 2 * ChunkBytes + 128;

  explicit Packages(Storage& storage) : storage_(storage) {}

  Response handle(const Request& request, const PackageAccess& access);
  bool committedActivity(const std::string& classroom, const std::string& run,
                         const std::string& id);
  bool hasDownloadAck(const std::string& classroom, const std::string& run,
                      const std::string& id, const std::string& participant);
  bool persistedSubmission(const std::string& classroom, const std::string& run,
                           const std::string& id, const std::string& participant);

 private:
  Storage& storage_;
};

}  // namespace sntch
