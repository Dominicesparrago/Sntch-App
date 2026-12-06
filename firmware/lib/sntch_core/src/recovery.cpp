#include "sntch/recovery.hpp"

namespace sntch {
namespace {

// JSON numbers can represent every integer through 2^53. Leave room for
// calculating the deadline without wrapping or losing millisecond precision.
constexpr uint64_t MaxWallMs = (uint64_t{1} << 53) - Recovery::WindowMs - 1;
constexpr uint64_t ClockDriftAllowanceMs = 10000;
constexpr char Active[] = "active";
constexpr char Clean[] = "clean";
constexpr char Expired[] = "expired";
constexpr char DigestPrefix[] = "sntch-recovery-v2:";

bool validId(const std::string& id) {
  if (id.empty() || id.size() > 48) return false;
  for (char c : id) {
    if ((c < 'a' || c > 'z') && (c < 'A' || c > 'Z') &&
        (c < '0' || c > '9') && c != '-' && c != '_') return false;
  }
  return true;
}

bool validClock(uint64_t time) { return time > 0 && time <= MaxWallMs; }

bool timestamp(const Json& value, const char* field, uint64_t& time) {
  const double clock = value.num(field, -1);
  if (!(clock >= 0 && clock <= static_cast<double>(MaxWallMs + Recovery::WindowMs))) return false;
  time = static_cast<uint64_t>(clock);
  return static_cast<double>(time) == clock;
}

bool validTag(const std::string& tag) {
  if (tag.size() != 64) return false;
  for (char c : tag)
    if ((c < 'a' || c > 'f') && (c < '0' || c > '9')) return false;
  return true;
}

bool sameTag(const std::string& stored, const std::string& expected) {
  if (!validTag(stored) || !validTag(expected)) return false;
  unsigned difference = 0;
  for (size_t i = 0; i < stored.size(); ++i)
    difference |= static_cast<unsigned char>(stored[i] ^ expected[i]);
  return difference == 0;
}

}  // namespace

bool Recovery::load(uint32_t resetReason) {
  resetReason_ = resetReason;
  state_ = RecoveryState::Idle;
  owner_.clear();
  classroom_.clear();
  run_.clear();
  heartbeatMs_ = 0;
  observedMs_ = 0;
  savedAtUptime_ = 0;
  anchorWallMs_ = 0;
  anchorUptimeMs_ = 0;
  auto record = storage_.read(Path);
  if (record.empty() && !storage_.exists(Path)) return true;
  if (digest_) {
    Json envelope;
    if (record.size() > 1024 || !parseJson(record, envelope)) {
      state_ = RecoveryState::StorageError;
      return false;
    }
    record = envelope.str("payload");
    if (record.empty() || !sameTag(envelope.str("tag"), digest_(DigestPrefix + record))) {
      state_ = RecoveryState::StorageError;
      return false;
    }
  }

  Json data;
  uint64_t heartbeat, deadline;
  if (record.size() > 1024 || !parseJson(record, data) || data.num("version") != 1 ||
      !timestamp(data, "heartbeatMs", heartbeat) || !timestamp(data, "deadlineMs", deadline)) {
    state_ = RecoveryState::StorageError;
    return false;
  }
  const auto marker = data.str("marker");
  if (marker == Clean && heartbeat == 0 && deadline == 0) return true;

  const auto owner = data.str("owner");
  const auto classroom = data.str("classroom");
  const auto run = data.str("run");
  if (!validId(owner) || !validId(classroom) || (!run.empty() && !validId(run)) || !validClock(heartbeat) ||
      deadline != heartbeat + WindowMs || (marker != Active && marker != Expired)) {
    state_ = RecoveryState::StorageError;
    return false;
  }
  owner_ = owner;
  classroom_ = classroom;
  run_ = run;
  heartbeatMs_ = heartbeat;
  state_ = marker == Active ? RecoveryState::Pending : RecoveryState::Expired;
  return true;
}

bool Recovery::save(RecoveryState state, const std::string& owner, const std::string& classroom,
                    const std::string& run, uint64_t heartbeatMs) {
  Json data = Json::object();
  data.set("version", Json(1));
  data.set("marker", Json::makeString(state == RecoveryState::Active ? Active :
                                     state == RecoveryState::Expired ? Expired : Clean));
  data.set("owner", Json(owner));
  data.set("classroom", Json(classroom));
  data.set("run", Json(run));
  data.set("heartbeatMs", Json::makeNumber(static_cast<double>(heartbeatMs)));
  data.set("deadlineMs", Json::makeNumber(heartbeatMs ? static_cast<double>(heartbeatMs + WindowMs) : 0));
  data.set("resetReason", Json::makeNumber(resetReason_));
  auto record = data.dump();
  if (digest_) {
    const auto tag = digest_(DigestPrefix + record);
    if (!validTag(tag)) {
      state_ = RecoveryState::StorageError;
      return false;
    }
    record = Json::object().set("payload", Json(record)).set("tag", Json(tag)).dump();
  }
  if (!storage_.writeAtomic(Path, record)) {
    state_ = RecoveryState::StorageError;
    return false;
  }
  state_ = state;
  owner_ = owner;
  classroom_ = classroom;
  run_ = run;
  heartbeatMs_ = heartbeatMs;
  return true;
}

bool Recovery::heartbeat(const std::string& owner, const std::string& classroom,
                         const std::string& run, uint64_t teacherWallMs, Ms uptimeMs) {
  if (state_ == RecoveryState::Pending || state_ == RecoveryState::StorageError ||
      !validId(owner) || !validId(classroom) || (!run.empty() && !validId(run)) || !validClock(teacherWallMs))
    return false;
  if (state_ == RecoveryState::Active) {
    if (owner != owner_ || teacherWallMs < heartbeatMs_ || teacherWallMs < observedMs_) return false;
    // Guard accidental device-clock jumps while the controller has uptime.
    if (anchorWallMs_ && (uptimeMs < anchorUptimeMs_ ||
        teacherWallMs - anchorWallMs_ > uptimeMs - anchorUptimeMs_ + ClockDriftAllowanceMs))
      return false;
    if (anchorWallMs_ == heartbeatMs_ && classroom == classroom_ && run == run_ &&
        uptimeMs - savedAtUptime_ < PersistIntervalMs) {
      observedMs_ = teacherWallMs;
      return true;
    }
  }
  if (!save(RecoveryState::Active, owner, classroom, run, teacherWallMs)) return false;
  observedMs_ = teacherWallMs;
  savedAtUptime_ = uptimeMs;
  anchorWallMs_ = teacherWallMs;
  anchorUptimeMs_ = uptimeMs;
  return true;
}

RecoveryResult Recovery::restore(const std::string& owner, uint64_t teacherWallMs,
                                 bool verifiedTime, Ms uptimeMs) {
  if (state_ == RecoveryState::StorageError) return RecoveryResult::StorageError;
  if (state_ == RecoveryState::Expired) return RecoveryResult::Expired;
  if (state_ != RecoveryState::Pending && state_ != RecoveryState::Active) return RecoveryResult::NoSession;
  if (owner != owner_) return RecoveryResult::WrongOwner;
  if (state_ == RecoveryState::Active) return RecoveryResult::Restored;
  if (!verifiedTime || !validClock(teacherWallMs) || teacherWallMs < heartbeatMs_) {
    return save(RecoveryState::Expired, owner_, classroom_, run_, heartbeatMs_)
        ? RecoveryResult::UnverifiedTime : RecoveryResult::StorageError;
  }
  if (teacherWallMs >= deadlineMs()) {
    return save(RecoveryState::Expired, owner_, classroom_, run_, heartbeatMs_)
        ? RecoveryResult::Expired : RecoveryResult::StorageError;
  }
  // The on-disk marker is already active. A restore attempt never advances
  // its deadline. A later normal heartbeat provides the next checkpoint.
  state_ = RecoveryState::Active;
  observedMs_ = teacherWallMs;
  anchorWallMs_ = teacherWallMs;
  anchorUptimeMs_ = uptimeMs;
  return RecoveryResult::Restored;
}

bool Recovery::shutdown() {
  if (state_ == RecoveryState::StorageError) return false;
  return save(RecoveryState::Idle, {}, {}, {}, 0);
}

}  // namespace sntch
