#pragma once

#include <functional>
#include <utility>

#include "sntch/classroom.hpp"
#include "sntch/storage.hpp"

namespace sntch {

enum class RecoveryResult { Restored, NoSession, WrongOwner, UnverifiedTime, Expired, StorageError };
enum class RecoveryState { Idle, Active, Pending, Expired, StorageError };

class Recovery {
 public:
  using Digest = std::function<std::string(const std::string&)>;
  static constexpr uint64_t WindowMs = 300000;
  static constexpr Ms PersistIntervalMs = 15000;

  // Firmware supplies HMAC-SHA256 backed by its controller's key. Empty
  // digest is useful for isolated host tests of the recovery state machine.
  explicit Recovery(Storage& storage, Digest digest = {})
      : storage_(storage), digest_(std::move(digest)) {}
  bool load(uint32_t resetReason);
  // Caller authenticates the owner and obtains trustworthy epoch milliseconds
  // from the paired installation. Uptime comes from the controller.
  bool heartbeat(const std::string& owner, const std::string& classroom,
                 const std::string& run, uint64_t teacherWallMs, Ms uptimeMs);
  RecoveryResult restore(const std::string& owner, uint64_t teacherWallMs,
                         bool verifiedTime, Ms uptimeMs = 0);
  bool shutdown();

  RecoveryState state() const { return state_; }
  const std::string& owner() const { return owner_; }
  const std::string& classroom() const { return classroom_; }
  const std::string& run() const { return run_; }
  uint64_t deadlineMs() const { return heartbeatMs_ ? heartbeatMs_ + WindowMs : 0; }
  uint32_t resetReason() const { return resetReason_; }

 private:
  static constexpr const char* Path = "/v2-recovery.json";
  Storage& storage_;
  Digest digest_;
  RecoveryState state_ = RecoveryState::Idle;
  std::string owner_, classroom_, run_;
  uint64_t heartbeatMs_ = 0;
  uint64_t observedMs_ = 0;
  Ms savedAtUptime_ = 0;
  uint64_t anchorWallMs_ = 0;
  Ms anchorUptimeMs_ = 0;
  uint32_t resetReason_ = 0;
  bool save(RecoveryState state, const std::string& owner, const std::string& classroom,
            const std::string& run, uint64_t heartbeatMs);
};

}  // namespace sntch
