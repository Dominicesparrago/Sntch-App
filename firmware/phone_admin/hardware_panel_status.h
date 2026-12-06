#pragma once

#include <cmath>
#include <cstdint>
#include <limits>

#include "phone_admin_panel.h"
#include "runtime_state.h"
#include "sntch/hardware.hpp"

namespace sntch_fw {

// Keep the radio and SD diagnostics in their adapters. Both adapters render
// the same classroom status once those services are available.
inline PanelStatus hardwarePanelStatus(const sntch::Hardware& hardware, sntch::Ms now,
                                       std::string& qr, std::string& code,
                                       const char* sessionPin = nullptr) {
  PanelStatus shown;
  qr.clear();
  code.clear();
  const auto state=hardware.status(now,true);
  const auto* admission=state.find("admission");
  const auto* run=state.find("run");
  const auto* revisionValue=run?run->find("revision"):nullptr;
  const auto progress=state.integer("transferProgress",-1);
  if (progress>=0 && progress<=100) shown.progress=progress;
  const bool pairingOnly=hardware.pairingOnly();
  const bool authenticated=hardware.teacherAuthenticated(now);
  const bool hasClassroom=!pairingOnly && admission &&
                          !admission->str("classroomId").empty();
  if (admission && authenticated && !pairingOnly) {
    shown.joined=admission->integer("participants");
    shown.active=admission->integer("active");
    shown.waiting=admission->integer("waiting");
    code=admission->str("classroomCode");
    shown.classroomCode=code.c_str();
  }

  // This is HardwareAuth's authenticated state; Wi-Fi association
  // alone never opens a session/activity presentation.
  const bool storageError=!pairingOnly && !state.flag("storageHealthy",true);
  const bool recovering=state.str("recovery")=="pending";
  const bool enrollmentOpen=authenticated && hasClassroom && !code.empty() &&
                            admission->flag("enrollmentOpen");

  static RuntimeRevisionTracker revisionTracker;
  bool runRevisionValid=false;
  uint32_t runRevision=0;
  if (revisionValue && revisionValue->isNumber() &&
      std::isfinite(revisionValue->number) && revisionValue->number>=0 &&
      revisionValue->number<=std::numeric_limits<uint32_t>::max() &&
      std::floor(revisionValue->number)==revisionValue->number) {
    runRevision=static_cast<uint32_t>(revisionValue->number);
    runRevisionValid=revisionTracker.accept(hardware.id(),runRevision);
  }

  RuntimeRunPhase runPhase=RuntimeRunPhase::None;
  std::string runClassroom, runId, activityId;
  if (authenticated && !pairingOnly && runRevisionValid && admission && run) {
    runClassroom=run->str("classroomId");
    runId=run->str("runId");
    activityId=run->str("activityId");
    if (!runClassroom.empty() && runClassroom==admission->str("classroomId") &&
        !runId.empty() && !activityId.empty() && !run->flag("complete") &&
        sntch::hardwareIdValid(runClassroom) && sntch::hardwareIdValid(runId) &&
        sntch::hardwareIdValid(activityId) && sntch::hardwareIdValid(hardware.id())) {
      const auto phase=state.str("phase");
      if (phase=="distribution") runPhase=RuntimeRunPhase::Distribution;
      else if (phase=="answering") runPhase=RuntimeRunPhase::Answering;
      else if (phase=="submission") runPhase=RuntimeRunPhase::Submission;
    }
  }
  RuntimeFacts facts;
  facts.storageError=storageError;
  facts.recovering=recovering;
  facts.authenticated=authenticated && !pairingOnly;
  facts.hasClassroom=hasClassroom;
  facts.enrollmentOpen=enrollmentOpen;
  facts.runRevisionValid=runRevisionValid;
  facts.runRevision=runRevision;
  facts.activityQrAvailable=runPhase==RuntimeRunPhase::Distribution ||
                            runPhase==RuntimeRunPhase::Answering ||
                            runPhase==RuntimeRunPhase::Submission;
  facts.transferActive=authenticated && progress>=0 && progress<=100;
  facts.runPhase=runPhase;
  switch (runtimeState(facts)) {
    case RuntimeState::ERROR:
      shown.phase=PanelPhase::StorageError;
      break;
    case RuntimeState::RECOVERING:
      shown.phase=PanelPhase::HardwareRecovery;
      break;
    case RuntimeState::BOOTING:
      shown.phase=PanelPhase::Booting;
      break;
    case RuntimeState::CONTROLLER_PAIRING:
      shown.phase=pairingOnly?PanelPhase::PairingOnly:PanelPhase::TeacherPairing;
      if (hardware.invitationAvailable(now)) {
        qr="sntch://pair/v2/"+hardware.id()+"/"+hardware.invitation();
        // Only operational callers supply the current boot-session PIN. Keep
        // the legacy locator unchanged when no valid ephemeral PIN is present.
        if (sessionPin && sntch::hardwarePairingPinValid(sessionPin))
          qr += std::string("?pin=")+sessionPin;
      }
      break;
    case RuntimeState::TRANSFER_PROGRESS:
      shown.phase=PanelPhase::SubmissionProcessing;
      break;
    case RuntimeState::ACTIVITY_QR:
      shown.phase=runPhase==RuntimeRunPhase::Submission
                      ?PanelPhase::SubmissionProcessing
                      :runPhase==RuntimeRunPhase::Answering
                          ?PanelPhase::ActivityAnswering
                          :PanelPhase::ActivityDistribution;
      qr="sntch://activity/v2/"+hardware.id()+"/"+runClassroom+"/"+runId+"/"+activityId;
      break;
    case RuntimeState::SESSION_QR:
      shown.phase=PanelPhase::StudentEnrollment;
      if (!code.empty()) qr="sntch://class/v2/"+hardware.id()+"/"+code;
      break;
    case RuntimeState::IDLE_STANDBY:
      if (runPhase==RuntimeRunPhase::Submission) shown.phase=PanelPhase::SubmissionProcessing;
      else if (runPhase==RuntimeRunPhase::Answering) shown.phase=PanelPhase::ActivityAnswering;
      else if (runPhase==RuntimeRunPhase::Distribution) shown.phase=PanelPhase::ActivityDistribution;
      else if (runPhase==RuntimeRunPhase::Complete && !enrollmentOpen)
        shown.phase=PanelPhase::SessionComplete;
      else if (shown.active || shown.waiting) shown.phase=PanelPhase::ConnectionPool;
      else shown.phase=hasClassroom?PanelPhase::ClassroomStandby:PanelPhase::TeacherConnected;
      break;
  }
  shown.qrPayload=qr.empty()?nullptr:qr.c_str();
  return shown;
}

}  // namespace sntch_fw
