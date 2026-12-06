#pragma once

#include <PanelUi.h>
#include "panel_offers.h"

namespace sntch_fw {

enum class PanelPhase : uint8_t {
  PoweredOn,
  Booting,
  Initializing,
  SelfCheck,
  StorageInit,
  TeacherPairing,
  TeacherAuthenticating,
  TeacherConnected,
  ClassroomStandby,
  StudentEnrollment,
  PairingOnly,
  StudentConnecting,
  ConnectionPool,
  ActivityDistribution,
  ActivityAnswering,
  SubmissionProcessing,
  SessionComplete,
  HardwareRecovery,
  StorageDisabled,
  PairingPreview,
  StorageError,
  NetworkError,
  SafeShutdown,
  IdleStandby,
  PowerFault,
  WifiSessionSetup
};

struct PanelStatus {
  static constexpr uint8_t UnknownProgress = 255;
  PanelPhase phase = PanelPhase::PoweredOn;
  uint8_t joined = 0;
  uint8_t active = 0;
  uint8_t waiting = 0;
  uint8_t progress = UnknownProgress;
  // Used only during this call. The panel owns its cached QR and label.
  const char* qrPayload = nullptr;
  const char* classroomCode = nullptr;
  const char* wifiPin = nullptr;
  const char* wifiSsid = nullptr;
  // Static diagnostic label, never display payload or user input.
  const char* transitionReason = nullptr;
};

class PhoneAdminPanel {
 public:
  PhoneAdminPanel();
  void begin();
  void startup(PanelPhase phase);
  void poll(const PanelStatus& status);
  // Adapter for the original v1 classroom workflow.
  void poll(sntch::Classroom& room, bool wifi, bool service, bool storage,
            uint8_t clients, uint8_t used, const char* ip, const char* ssid);
  const panel_ui::Data& displayState() const { return data; }
  PanelPhase phase() const { return phase_; }
#if defined(SNTCH_HARDWARE_SIM)
  const Adafruit_ST7735& hostDisplay() const { return tft; }
  panel_ui::Ui::FrameInfo hostFrame() const { return ui.hostFrame(); }
#endif

 private:
  Adafruit_ST7735 tft;
  panel_ui::Data data;
  panel_ui::Ui ui;
  PanelOffers offers;
  uint32_t started = 0;
  uint32_t lastStatus = 0;
  uint32_t shownRevision = 0;
  PanelPhase phase_ = PanelPhase::PoweredOn;
  bool presentedInvitation_ = false;
  bool payloadTooLong_ = false;
  char encodedPayload_[85] = {};

  void update(sntch::Classroom& room, bool wifi, bool service, bool storage,
              uint8_t clients, uint8_t used, const char* ip, const char* ssid,
              uint32_t now);
  void setStatus(const PanelStatus& status, uint32_t now);
  void paint(uint32_t now);
};

}  // namespace sntch_fw
