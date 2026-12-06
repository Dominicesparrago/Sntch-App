#pragma once

#include <cstdint>
#include <string>

namespace sntch_fw {

// Runtime state is deliberately independent of the display driver and the
// SNTCH JSON types so it can be shared by firmware profiles and host tools.
enum class RuntimeState {
  BOOTING,
  CONTROLLER_PAIRING,
  IDLE_STANDBY,
  SESSION_QR,
  ACTIVITY_QR,
  TRANSFER_PROGRESS,
  RECOVERING,
  ERROR
};

enum class RuntimeEvent {
  Boot,
  ControllerUnauthenticated,
  ControllerAuthenticated,
  EnrollmentAvailable,
  ActivityQrAvailable,
  TransferActive,
  RecoveryPending,
  StorageError
};

enum class RuntimeRunPhase {
  None,
  Distribution,
  Answering,
  Submission,
  Complete
};

struct RuntimeFacts {
  bool booting = false;
  bool storageError = false;
  bool recovering = false;
  bool authenticated = false;
  bool hasClassroom = false;
  bool enrollmentOpen = false;
  bool activityQrAvailable = false;
  bool runRevisionValid = false;
  bool transferActive = false;
  uint32_t runRevision = 0;
  RuntimeRunPhase runPhase = RuntimeRunPhase::None;
};

// Reject a delayed status publication after a newer run revision has already
// been observed. One tracker belongs to the controller's single run stream.
struct RuntimeRevisionTracker {
  bool initialized = false;
  std::string hardwareId;
  uint32_t latest = 0;

  bool accept(const std::string& id, uint32_t revision) {
    if (!initialized || hardwareId != id) {
      initialized = true;
      hardwareId = id;
      latest = revision;
      return true;
    }
    if (revision < latest) return false;
    latest = revision;
    return true;
  }
};

// Higher values win. This is the single deterministic precedence order for
// simultaneous events: faults/recovery, auth, transfer, then session activity.
inline int runtimeEventPriority(RuntimeEvent event) {
  switch (event) {
    case RuntimeEvent::StorageError: return 80;
    case RuntimeEvent::RecoveryPending: return 70;
    case RuntimeEvent::Boot: return 60;
    case RuntimeEvent::ControllerUnauthenticated: return 50;
    case RuntimeEvent::TransferActive: return 40;
    case RuntimeEvent::ActivityQrAvailable: return 35;
    case RuntimeEvent::EnrollmentAvailable: return 30;
    case RuntimeEvent::ControllerAuthenticated: return 20;
  }
  return 0;
}

inline RuntimeState runtimeState(const RuntimeFacts& facts) {
  if (facts.storageError) return RuntimeState::ERROR;
  if (facts.recovering) return RuntimeState::RECOVERING;
  if (facts.booting) return RuntimeState::BOOTING;
  if (!facts.authenticated) return RuntimeState::CONTROLLER_PAIRING;
  if (facts.transferActive) return RuntimeState::TRANSFER_PROGRESS;
  if (facts.activityQrAvailable && facts.runRevisionValid)
    return RuntimeState::ACTIVITY_QR;
  if (facts.enrollmentOpen && facts.hasClassroom) return RuntimeState::SESSION_QR;
  return RuntimeState::IDLE_STANDBY;
}

}  // namespace sntch_fw
