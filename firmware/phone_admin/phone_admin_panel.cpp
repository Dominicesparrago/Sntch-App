#include "phone_admin_panel.h"

#include <SPI.h>
#include <esp_system.h>
#include <cstdio>
#include <cstring>
#include "uptime.h"

using namespace panel;
using namespace panel_ui;

namespace sntch_fw {
namespace {
constexpr uint32_t BootMs = 1000, StatusMs = 250;

struct Presentation {
  Face face;
  const char* heading;
  const char* hint = nullptr;
  bool counts = false;
  const char* reason = "idle_standby";
};

Presentation presentation(PanelPhase phase) {
  switch (phase) {
    case PanelPhase::PoweredOn: return {Boot, PSTR("POWER ON"), nullptr, false, "display_started"};
    case PanelPhase::Booting: return {Boot, PSTR("BOOTING"), nullptr, false, "boot"};
    case PanelPhase::Initializing: return {Boot, PSTR("INITIALIZING"), nullptr, false, "startup_window"};
    case PanelPhase::SelfCheck: return {Working, PSTR("HARDWARE CHECK"), nullptr, false, "hardware_self_check"};
    case PanelPhase::StorageInit: return {Working, PSTR("MOUNTING MICROSD"), nullptr, false, "storage_mount"};
    case PanelPhase::TeacherPairing: return {Searching, PSTR("TEACHER PAIRING"), PSTR("WAITING FOR INVITATION"), false, "teacher_auth_required"};
    case PanelPhase::TeacherAuthenticating: return {Searching, PSTR("CHECKING TEACHER"), nullptr, false, "teacher_auth_in_progress"};
    case PanelPhase::TeacherConnected: return {Teacher, PSTR("TEACHER CONNECTED"), nullptr, false, "authenticated_standby"};
    case PanelPhase::PairingOnly: return {Lost, PSTR("PAIRING ONLY"), PSTR("STORAGE UNAVAILABLE"), false, "pairing_only_profile"};
    case PanelPhase::ClassroomStandby: return {Ready, PSTR("CLASSROOM READY"), PSTR("OPEN ENROLLMENT IN APP"), false, "authorized_classroom_standby"};
    case PanelPhase::StudentEnrollment: return {Searching, PSTR("ENROLLMENT OPEN"), nullptr, true, "authorized_enrollment_open"};
    case PanelPhase::StudentConnecting: return {Searching, PSTR("STUDENT CONNECTING"), nullptr, true, "student_connecting"};
    case PanelPhase::ConnectionPool: return {Active, PSTR("CONNECTION QUEUE"), nullptr, true, "relay_queue_active"};
    case PanelPhase::ActivityDistribution: return {Working, PSTR("SENDING ACTIVITY"), nullptr, true, "activity_distribution"};
    case PanelPhase::ActivityAnswering: return {Active, PSTR("ACTIVITY IN PROGRESS"), nullptr, true, "activity_answering"};
    case PanelPhase::SubmissionProcessing: return {Saved, PSTR("RECEIVING SUBMISSIONS"), nullptr, true, "submission_or_transfer_active"};
    case PanelPhase::SessionComplete: return {Complete, PSTR("SESSION COMPLETE"), nullptr, false, "authorized_session_complete"};
    case PanelPhase::HardwareRecovery: return {Recovery, PSTR("SESSION RECOVERY"), PSTR("WAITING FOR TEACHER"), false, "session_recovery_pending"};
    case PanelPhase::StorageDisabled: return {Idle, nullptr, nullptr, false, "relay_volatile_storage_profile"};
    case PanelPhase::PairingPreview: return {Searching, PSTR("PAIRING PREVIEW"), PSTR("NONFUNCTIONAL"), false, "tft_preview_profile"};
    case PanelPhase::StorageError: return {Lost, PSTR("STORAGE UNAVAILABLE"), PSTR("CHECK STORAGE AND RESTART"), false, "storage_unavailable"};
    case PanelPhase::NetworkError: return {Lost, PSTR("WI-FI UNAVAILABLE"), PSTR("RETRYING CONNECTION"), false, "local_services_unavailable"};
    case PanelPhase::SafeShutdown: return {Idle, PSTR("SERVICES STOPPED"), PSTR("USB POWER IS STILL ON"), false, "authorized_services_stop"};
    case PanelPhase::IdleStandby: return {Idle, PSTR("STANDBY")};
    case PanelPhase::PowerFault: return {Lost, PSTR("POWER UNSTABLE"), PSTR("WI-FI PAUSED"), false, "power_fault_holdoff"};
    case PanelPhase::WifiSessionSetup: return {Searching, PSTR("WI-FI SETUP"), nullptr, false, "wifi_setup"};
  }
  return {Idle, PSTR("STANDBY")};
}

bool safeClassroomCode(const char* code, size_t capacity) {
  for (size_t i=0; i<capacity; ++i) {
    const char c=code[i];
    if (!c) return true;
    if (!(c>='A' && c<='Z') && !(c>='0' && c<='9') && c!='-') return false;
  }
  return false;
}

bool safeWifiPin(const char* code) {
  if (std::strlen(code) != 8) return false;
  for (size_t i = 0; i < 8; ++i)
    if (!((code[i] >= 'A' && code[i] <= 'Z') || (code[i] >= '2' && code[i] <= '9')))
      return false;
  return true;
}

bool safeWifiSsid(const char* ssid) {
  const size_t length=::strnlen(ssid,33);
  if (!length || length>32) return false;
  for (size_t i=0;i<length;++i)
    if (ssid[i]<' ' || ssid[i]>'~') return false;
  return true;
}
}  // namespace

PhoneAdminPanel::PhoneAdminPanel()
    : tft(&SPI, SoloTftCs, SoloTftDc, SoloTftReset), ui(tft, data) {}

void PhoneAdminPanel::begin() {
  // Both peripherals must be deselected before either starts using the bus.
  for (const uint8_t pin : {SoloTftCs, SoloSdCs}) {
    pinMode(pin, OUTPUT);
    digitalWrite(pin, HIGH);
  }
  SPI.begin(SoloSck, SoloSdMiso, SoloMosi, SoloTftCs);
  tft.initR(SNTCH_PANEL_TFT_INIT);
  tft.setRotation(Rotation);
  tft.setSPISpeed(8000000);
  data.linked = true;
  offers.seed(esp_random());
  started = millis();
  data.faceSince = started;
  lastStatus = started - StatusMs;
  startup(PanelPhase::PoweredOn);
}

void PhoneAdminPanel::startup(PanelPhase phase) {
  const uint32_t now=millis();
  setStatus(PanelStatus{phase},now);
  // Draw one complete frame immediately before a synchronous boot operation.
  ui.refreshNow();
  for (uint8_t row=0; row<Height; ++row) ui.tick(now);
}

void PhoneAdminPanel::poll(const PanelStatus& status) {
  const uint32_t now=millis();
  setStatus(status,now);
  paint(now);
}

void PhoneAdminPanel::setStatus(const PanelStatus& status, uint32_t now) {
  const auto design=presentation(status.phase);
  const bool enrollment=status.phase==PanelPhase::StudentEnrollment;
  const bool wifiSetup=status.phase==PanelPhase::WifiSessionSetup;
  const bool preview=status.phase==PanelPhase::PairingPreview;
  const bool pairingOnly=status.phase==PanelPhase::PairingOnly;
  const bool pairingInvitation=status.phase==PanelPhase::TeacherPairing;
  const bool showWifiCredentials=wifiSetup || pairingOnly ||
      (status.wifiPin && safeWifiPin(status.wifiPin));
  const char* qrPayload=preview?"sntch://preview/nonfunctional":status.qrPayload;
  const bool useQr=(enrollment || pairingInvitation || pairingOnly) &&
                    qrPayload && *qrPayload;
  const bool showQr=useQr || preview;
  const char* code=wifiSetup && status.wifiPin && safeWifiPin(status.wifiPin) ? status.wifiPin :
    enrollment && status.classroomCode &&
    safeClassroomCode(status.classroomCode,sizeof data.code)?status.classroomCode:"";
  const char* wifiPin=showWifiCredentials && status.wifiPin && safeWifiPin(status.wifiPin)
      ? status.wifiPin : "";
  const char* ssid=showWifiCredentials && status.wifiSsid && safeWifiSsid(status.wifiSsid)
      ? status.wifiSsid : "";
  const uint8_t kind=wifiSetup?2:enrollment?1:0;
  const uint8_t progress=status.progress<=100?status.progress:PanelStatus::UnknownProgress;
  const uint8_t fault=status.phase==PanelPhase::StorageError?uint8_t(StorageUnavailable):
                      status.phase==PanelPhase::NetworkError?uint8_t(Offline):0;
  const bool needsRefresh=status.phase!=phase_ || data.kind!=kind || data.joined!=status.joined ||
    data.active!=status.active || data.waiting!=status.waiting || data.progress!=progress ||
    std::strcmp(data.code,code)!=0 || presentedInvitation_!=showQr || data.heading!=design.heading ||
     std::strcmp(data.wifiPin,wifiPin)!=0 || std::strcmp(data.ssid,ssid)!=0 ||
     data.preview!=preview || data.pairingOnly!=pairingOnly ||
     data.pairingInvitation!=pairingInvitation;
  const size_t payloadLength=showQr?::strnlen(qrPayload,sizeof encodedPayload_):0;
  const bool tooLong=payloadLength==sizeof encodedPayload_;
  const bool replaceQr=showQr && (!presentedInvitation_ || payloadTooLong_!=tooLong ||
    (!tooLong && std::strcmp(encodedPayload_,qrPayload)!=0));
  if (!replaceQr && !needsRefresh) return;

#if !defined(SNTCH_HARDWARE_SIM)
  if (status.phase != phase_) {
    const auto previous = presentation(phase_);
    Serial.printf("[sntch] tft uptime_ms=%lu from=\"%s\" to=\"%s\" reason=%s\n",
                  static_cast<unsigned long>(now),
                  previous.heading ? previous.heading : "STORAGE DISABLED",
                  design.heading ? design.heading : "STORAGE DISABLED",
                  status.transitionReason ? status.transitionReason : design.reason);
  }
#endif
  phase_=status.phase;
  presentedInvitation_=showQr;
  payloadTooLong_=tooLong;
  data.preview=preview;
  data.pairingOnly=pairingOnly;
  data.pairingInvitation=pairingInvitation;
  data.heading=design.heading;
  data.hint=design.hint;
  data.showCounts=design.counts;
  data.joined=status.joined;
  data.active=status.active;
  data.waiting=status.waiting;
  data.progress=progress;
  data.kind=kind;
  std::snprintf(data.code,sizeof data.code,"%s",code);
  std::snprintf(data.wifiPin,sizeof data.wifiPin,"%s",wifiPin);
  std::snprintf(data.ssid,sizeof data.ssid,"%s",ssid);

  if (replaceQr) {
    uint8_t scratch[qrcodegen_BUFFER_LEN_FOR_VERSION(5)], qr[sizeof scratch];
    data.side=0;
    data.qrSince=now;
    if (!tooLong && qrcodegen_encodeText(qrPayload,scratch,qr,
        qrcodegen_Ecc_MEDIUM,1,5,qrcodegen_Mask_AUTO,true)) {
      const uint8_t side=qrcodegen_getSize(qr);
      if (qrSide(side) && qrScale(side)>=2) {
        data.side=side;
        std::memset(data.matrix,0,sizeof data.matrix);
        for (uint16_t i=0; i<uint16_t(side)*side; ++i)
          if (qrcodegen_getModule(qr,i%side,i/side)) data.matrix[i/8]|=0x80>>(i%8);
      }
    }
    if (!tooLong) std::memcpy(encodedPayload_,qrPayload,payloadLength+1);
    else encodedPayload_[0]='\0';
  } else if (!showQr) {
    data.side=0;
    encodedPayload_[0]='\0';
  }
  data.fault=showQr && !data.side?uint8_t(TooLarge):fault;
  const Scene scene{uint8_t(showQr || wifiSetup ? QrView : FaceView),kind,uint8_t(design.face)};
  const auto current=ui.state();
  const auto requested=ui.requestedState();
  if (requested.view!=scene.view || requested.index!=scene.index || requested.face!=scene.face)
    ui.set(scene,now,scene.view==QrView);
  if (replaceQr || (!useQr && current.view==QrView)) ui.refreshNow();
  else ui.refresh();
}

void PhoneAdminPanel::paint(uint32_t now) {
  const uint32_t frameStart=micros();
  for (uint8_t i=0; i<8 && micros()-frameStart<1800; ++i) ui.tick(now);
}

void PhoneAdminPanel::update(sntch::Classroom& room, bool wifi, bool service, bool storage,
                             uint8_t clients, uint8_t used, const char* ip, const char* ssid,
                             uint32_t now) {
  const auto time = uptimeMs();
  const bool ready = wifi && service && storage && !room.storageError();
  const uint8_t flags = room.hasTeacherLogin(time) ? TeacherLogin : 0;
  if (flags != data.flags) {
    data.flags = flags;
    ui.refresh();
  }

  data.clients=clients;
  data.used=used;
  presentedInvitation_=false;
  payloadTooLong_=false;
  encodedPayload_[0]='\0';
  data.heading=nullptr;
  data.hint=nullptr;
  data.showCounts=false;
  data.pairingOnly=false;
  data.progress=PanelStatus::UnknownProgress;
  std::snprintf(data.ssid, sizeof data.ssid, "%s", ssid);

  // The storage/service state takes precedence; never keep displaying a stale
  // join code. For zero or multiple live activities, show controller pairing.
  uint8_t kind = ready ? 1 : 0;
  uint8_t fault = Offline;
  if (ready) {
    fault = offers.refresh(room, time, true, ip, kind, false, 0, 0);
    if (fault) {
      kind = 0;
      fault = offers.refresh(room, time, true, ip, kind, false, 0, 0);
    }
  } else {
    offers.disconnected();
    if (!storage || room.storageError()) fault = StorageUnavailable;
  }

  if (now - started < BootMs && !ready) return;
  if (fault != data.fault || kind != data.kind || (!fault && shownRevision != offers.revision)) {
    data.kind = kind;
    data.fault = fault;
    data.side = fault ? 0 : offers.size;
    if (!fault) {
      data.qrSince = now;
      shownRevision = offers.revision;
      std::snprintf(data.code,sizeof data.code,"%s",offers.label);
      std::memcpy(data.matrix, offers.matrix, offers.length);
    }
    ui.refresh();
  }
  const auto scene = ui.state();
  if (scene.view != QrView || scene.index != kind) ui.set({QrView, kind, Idle}, now);
}

void PhoneAdminPanel::poll(sntch::Classroom& room, bool wifi, bool service, bool storage,
                           uint8_t clients, uint8_t used, const char* ip, const char* ssid) {
  const uint32_t now = millis();
  if (now - lastStatus >= StatusMs || (!storage && data.side)) {
    lastStatus = now;
    update(room, wifi, service, storage, clients, used, ip, ssid, now);
  }
  paint(now);
}

}  // namespace sntch_fw
