// Option C. The ESP32 is a local communication and storage gateway.
#include <Arduino.h>
#include <Preferences.h>
#include <bootloader_random.h>
#include <esp_random.h>
#include <esp_system.h>
#include <esp_task_wdt.h>
#include <esp_timer.h>
#include <mbedtls/md.h>

#include <cstdio>

#include "access_point.h"
#include "device_id.h"
#include "hardware_server.h"
#include <network_recovery.h>
#include "hardware_panel_status.h"
#include "sntch_config.h"
#if !SNTCH_RELAY_OPERATIONAL && !SNTCH_SDLESS_TEST
#include "sd_storage.h"
#endif
#include "sntch/hardware.hpp"
#if SNTCH_RELAY_OPERATIONAL
#include "sntch/volatile_storage.hpp"
#endif
#include "uptime.h"

void setup();
void loop();

namespace {
using sntch_fw::PanelPhase;
using sntch_fw::PanelStatus;
using sntch_fw::uptimeMs;

constexpr uint64_t RuntimeReportIntervalMs = 30000;
unsigned long long bootId = 0;
uint64_t nextRuntimeReportMs = 0;

const char* resetReasonName(esp_reset_reason_t reason) {
  switch (reason) {
    case ESP_RST_UNKNOWN: return "unknown";
    case ESP_RST_POWERON: return "power_on";
    case ESP_RST_EXT: return "external";
    case ESP_RST_SW: return "software";
    case ESP_RST_PANIC: return "panic";
    case ESP_RST_INT_WDT: return "interrupt_watchdog";
    case ESP_RST_TASK_WDT: return "task_watchdog";
    case ESP_RST_WDT: return "other_watchdog";
    case ESP_RST_BROWNOUT: return "brownout";
    case ESP_RST_PWR_GLITCH: return "power_glitch";
    default: return "other";
  }
}

void logRuntimeDiagnostics() {
  const uint64_t now = esp_timer_get_time() / 1000;
  if (now < nextRuntimeReportMs) return;
  nextRuntimeReportMs = now + RuntimeReportIntervalMs;

  // This checks loop-task subscription only; it does not feed the watchdog.
  const auto watchdog = esp_task_wdt_status(nullptr);
  const char* watchdogStatus = "unknown";
  switch (watchdog) {
    case ESP_OK: watchdogStatus = "subscribed"; break;
    case ESP_ERR_NOT_FOUND: watchdogStatus = "not_subscribed"; break;
    case ESP_ERR_INVALID_STATE: watchdogStatus = "not_initialized"; break;
  }

  // Use a fixed buffer so an exhausted heap cannot suppress this sample.
  char line[256];
  std::snprintf(line, sizeof line,
                "[sntch] runtime boot_id=%016llx uptime_ms=%llu heap_free_bytes=%u "
                "heap_min_free_bytes=%u heap_largest_block_bytes=%u loop_stack_min_free_bytes=%u "
                "loop_task_wdt=%s",
                bootId, static_cast<unsigned long long>(now),
                static_cast<unsigned>(ESP.getFreeHeap()),
                static_cast<unsigned>(ESP.getMinFreeHeap()),
                static_cast<unsigned>(ESP.getMaxAllocHeap()),
                static_cast<unsigned>(uxTaskGetStackHighWaterMark(nullptr)), watchdogStatus);
  Serial.println(line);
}

#if !SNTCH_SDLESS_TEST
class ControllerTrust : public sntch::Storage {
 public:
  bool begin() override { return preferences_.begin("sntch-trust", false); }
  bool exists(const std::string&) override { return preferences_.isKey("owner"); }
  std::string read(const std::string&) override { return preferences_.getString("owner").c_str(); }
  bool write(const std::string&, const std::string& data) override {
    return preferences_.putString("owner", data.c_str()) == data.size();
  }
  bool writeAtomic(const std::string& path, const std::string& data) override { return write(path, data); }
  bool remove(const std::string&) override { return preferences_.remove("owner"); }
  std::vector<std::string> list(const std::string&) override { return {}; }
  bool loadKey() {
    return preferences_.isKey("digest-key") &&
        preferences_.getBytes("digest-key", key_, sizeof key_) == sizeof key_;
  }
  bool initKey() {
    if (preferences_.isKey("digest-key")) return loadKey();
    esp_fill_random(key_, sizeof key_);
    return preferences_.putBytes("digest-key", key_, sizeof key_) == sizeof key_;
  }

  std::string digest(const std::string& data) const;

 private:
  Preferences preferences_;
  uint8_t key_[32]{};
};

#if SNTCH_RELAY_OPERATIONAL
sntch::VolatileStorage volatileState;
#else
sntch_fw::SdStorage card;
#endif
ControllerTrust trust;
sntch_fw::AccessPoint ap;
sntch_fw::NetworkRecovery network;
sntch::Hardware* hardware = nullptr;
bool storageReady = false, pairingReady = false, stopped = false;
bool listenerNeedsReset = false;
uint32_t lastDiagnostics = 0, lastNetworkCheck = 0, lastStatus = 0;
uint32_t bootMascotUntil = 0;
bool bootMascotActive = false;
PanelStatus shown;
std::string qr, code;

std::string hex(const uint8_t* bytes, size_t size) {
  static constexpr char alphabet[] = "0123456789abcdef";
  std::string result(size * 2, '0');
  for (size_t i = 0; i < size; ++i) {
    result[i * 2] = alphabet[bytes[i] >> 4];
    result[i * 2 + 1] = alphabet[bytes[i] & 15];
  }
  return result;
}

std::string randomToken() {
  // Requests are served only after the AP starts and seeds the hardware RNG.
  uint8_t bytes[32];
  esp_fill_random(bytes, sizeof bytes);
  return hex(bytes, sizeof bytes);
}

std::string ControllerTrust::digest(const std::string& data) const {
  uint8_t bytes[32];
  const auto* sha256 = mbedtls_md_info_from_type(MBEDTLS_MD_SHA256);
  if (!sha256 || mbedtls_md_hmac(sha256, key_, sizeof key_,
      reinterpret_cast<const uint8_t*>(data.data()), data.size(), bytes) != 0) return {};
  return hex(bytes, sizeof bytes);
}

std::string deviceId() {
  return sntch_fw::deviceIdFromEfuseMac(ESP.getEfuseMac());
}
#endif

sntch_fw::PhoneAdminPanel display;
SemaphoreHandle_t hardwareLock = nullptr;

sntch::Response dispatch(const sntch::Request& request) {
#if SNTCH_RELAY_OPERATIONAL
  if (!storageReady || !hardware)
    return sntch::hardwareError(503, "VOLATILE_STATE_UNAVAILABLE", "The controller session is unavailable.");
  return hardware->handle(request);
#elif !SNTCH_STORAGE_ENABLED
  (void)request;
  return sntch::hardwareError(503, "STORAGE_DISABLED",
                              "Storage-dependent APIs are disabled in this test build.");
#else
  if (pairingReady && hardware) return hardware->handle(request);
  if (!storageReady || !card.healthy() || !hardware)
    return sntch::hardwareError(503, "STORAGE_UNAVAILABLE", "Controller storage is unavailable.");
  return hardware->handle(request);
#endif
}
sntch_fw::HardwareServer server(dispatch, hardwareLock);

#if !SNTCH_SDLESS_TEST
bool gatewayReady() { return storageReady || pairingReady; }

void startServices(uint32_t now) {
  if (!gatewayReady()) return;
#if !SNTCH_WIFI_ENABLED
  // The temporary SD-less image has no AP, HTTP fallback, or HTTPS listener.
  // The normal profile still requires provisioned TLS before radio startup.
  (void)now;
  return;
#else
  if (!server.provisioned()) return;
  if (network.accessPointReady() && now - lastNetworkCheck >= 1000) {
    lastNetworkCheck = now;
    if (!ap.isRunning()) {
      network.setAccessPointReady(false);
      listenerNeedsReset = true;
      Serial.println("[sntch] AP unavailable; scheduling transport recovery");
    }
  }
  const auto action = network.nextAction(now, 5000);
  if (action == sntch_fw::NetworkRecovery::Action::kNone) return;
  network.noteAttempt(now);
  // Drop stale transport sockets after an AP outage. Neither this nor a
  // handshake/request failure revokes the gateway's teacher session.
  if (listenerNeedsReset) {
    if (!server.end()) return;
    listenerNeedsReset = false;
  }
  if (action == sntch_fw::NetworkRecovery::Action::kStartAccessPoint) {
    network.setAccessPointReady(ap.begin());
    if (!network.accessPointReady()) return;
  }
  if (network.accessPointReady() && !network.apiReady()) {
    network.setApiReady(server.begin());
    Serial.println(network.apiReady() ? "[sntch] HTTPS ready" : "[sntch] HTTPS startup failed");
  }
#endif
}

void updateDisplay(uint64_t now) {
  shown = {};
  qr.clear();
  code.clear();
#if SNTCH_RELAY_OPERATIONAL
  if (!storageReady || !hardware) {
    shown.phase = PanelPhase::StorageError;
    return;
  }
#else
  if (!hardware || (!storageReady && !pairingReady) ||
      (!pairingReady && (!card.healthy() || !hardware->healthy()))) {
    shown.phase = PanelPhase::StorageError;
    return;
  }
#endif
  const bool authenticated = hardware->teacherAuthenticated(now);
  if (bootMascotActive &&
      static_cast<int32_t>(millis() - bootMascotUntil) < 0 &&
      !authenticated) {
    shown.phase = PanelPhase::Initializing;
    return;
  }
  bootMascotActive = false;
  if (!network.ready()) {
    shown.phase = authenticated ? PanelPhase::HardwareRecovery : PanelPhase::NetworkError;
    shown.transitionReason = network.accessPointReady() ? "https_listener_unavailable" : "softap_unavailable";
    return;
  }
#if SNTCH_RELAY_OPERATIONAL
  shown = sntch_fw::hardwarePanelStatus(*hardware, now, qr, code, ap.sessionPin());
  shown.wifiPin = ap.sessionPin();
  shown.wifiSsid = SNTCH_AP_SSID;
#else
  shown = sntch_fw::hardwarePanelStatus(*hardware, now, qr, code);
#endif
}

void startBootMascot() {
  // Keep the boot face animating while the regular loop performs AP/HTTPS
  // retries. This is a presentation window, not a blocking startup delay.
  display.startup(PanelPhase::Initializing);
  bootMascotUntil = millis() + 3000;
  bootMascotActive = true;
}
#endif

}  // namespace

void setup() {
  Serial.begin(SNTCH_SERIAL_BAUD);
  const auto resetReason = esp_reset_reason();
  // Correlate serial lines from this boot without logging a persistent device ID.
  esp_fill_random(&bootId, sizeof bootId);
  Serial.printf("[sntch] Option C %s, reset reason %u (%s) boot_id=%016llx\n",
                SNTCH_FIRMWARE_VERSION, static_cast<unsigned>(resetReason),
                resetReasonName(resetReason), bootId);
#if SNTCH_RELAY_OPERATIONAL
  // Avoid repeatedly starting the radio when the previous boot lost power.
  if (resetReason == ESP_RST_BROWNOUT || resetReason == ESP_RST_PWR_GLITCH) {
    Serial.println("[sntch] power fault: Wi-Fi held off for this boot");
    shown.phase = PanelPhase::PowerFault;
    stopped = true;
    display.begin();
    display.startup(shown.phase);
    return;
  }
#endif
  display.begin();
  display.startup(PanelPhase::Booting);
  display.startup(PanelPhase::Initializing);
#if SNTCH_SDLESS_TEST
  display.startup(PanelPhase::SelfCheck);
  Serial.println("[sntch] SD-less test mode: microSD initialization skipped; no internal-flash storage fallback");
  Serial.println("[sntch] Wi-Fi and HTTPS are disabled; pairing QR is a nonfunctional preview");
  display.startup(PanelPhase::PairingPreview);
#elif SNTCH_RELAY_OPERATIONAL
  hardwareLock = xSemaphoreCreateMutex();
  Serial.println("[sntch] relay operational mode: bounded volatile metadata; academic payloads stay on phones");
  static sntch::Hardware gateway(volatileState, trust, deviceId(), SNTCH_TEACHER_PIN, randomToken,
      [](const std::string& data) { return trust.digest(data); }, SNTCH_HARDWARE_ADMIN_KEY);
  hardware = &gateway;
  bool keyed = false;
  if (hardwareLock && volatileState.begin() && trust.begin()) {
    bootloader_random_enable();
    ap.prepareSessionPin();
    hardware->setPairingPin(ap.sessionPin());
    keyed = trust.initKey();
    bootloader_random_disable();
  }
  storageReady = keyed && hardware->load(resetReason);
  if (!storageReady) {
    Serial.println("[sntch] volatile classroom state could not be initialized");
    shown.phase = PanelPhase::StorageError;
    return;
  }
  if (!server.provisioned()) Serial.println("[sntch] local TLS material is missing; radio remains off");
  startBootMascot();
#else
  hardwareLock = xSemaphoreCreateMutex();
  display.startup(PanelPhase::StorageInit);
  const bool mounted = hardwareLock && card.begin();
  display.startup(PanelPhase::SelfCheck);
  static sntch::Hardware gateway(card, trust, deviceId(), SNTCH_TEACHER_PIN, randomToken,
      [](const std::string& data) { return trust.digest(data); }, SNTCH_HARDWARE_ADMIN_KEY);
  hardware = &gateway;
  bool keyed = false;
  if (hardwareLock && trust.begin()) {
    // Use the internal entropy source before Wi-Fi starts. No ADC is in use.
    bootloader_random_enable();
    // A failed card mount may use pairing-only diagnostics only with the
    // previously initialized HMAC key; do not create a substitute identity.
    keyed = mounted ? trust.initKey() : trust.loadKey();
    bootloader_random_disable();
  }
  storageReady = mounted && keyed && hardware->load(resetReason) && card.healthy();
  if ((!mounted || !card.healthy()) && keyed)
    pairingReady = hardware->loadPairingOnly();
  if (!gatewayReady()) {
    Serial.println("[sntch] storage self-check failed");
    shown.phase = PanelPhase::StorageError;
    display.startup(PanelPhase::StorageError);
    return;
  }
  if (pairingReady && !storageReady) {
    Serial.println("[sntch] classroom storage unavailable; starting TLS pairing-only diagnostics");
    display.startup(PanelPhase::PairingOnly);
  }
  if (!server.provisioned()) Serial.println("[sntch] local TLS material is missing");
  startBootMascot();
#endif
}

void loop() {
  logRuntimeDiagnostics();
#if SNTCH_SDLESS_TEST
  // Keep the actual renderer alive without advertising a usable pairing credential.
  display.poll(PanelStatus{PanelPhase::PairingPreview});
  delay(1);
#else
  if (stopped) {
    display.poll(shown);
    delay(5);
    return;
  }
  if (gatewayReady()) startServices(millis());
  auto action = sntch::Hardware::Action::None;
  if (hardwareLock && xSemaphoreTake(hardwareLock, 0) == pdTRUE) {
    const uint32_t now = millis();
    if (gatewayReady()) {
      // Invitation and token expiry are independent of SD-backed services.
      hardware->tick(uptimeMs());
      action = hardware->action();
    }
    if (gatewayReady() && network.ready()) {
      if (now - lastDiagnostics >= 3000) {
        lastDiagnostics = now;
#if SNTCH_RELAY_OPERATIONAL
      hardware->diagnostics(ap.clientCount(), ESP.getFreeHeap(),
                            volatileState.usedBytes(), volatileState.totalBytes());
#else
        if (storageReady && card.healthy())
          hardware->diagnostics(ap.clientCount(), ESP.getFreeHeap(), card.usedBytes(), card.totalBytes());
        else
          hardware->diagnostics(ap.clientCount(), ESP.getFreeHeap(), 0, 0);
#endif
      }
    }
    if (now - lastStatus >= 250) {
      lastStatus = now;
      updateDisplay(uptimeMs());
    }
    display.poll(shown);
    xSemaphoreGive(hardwareLock);
  } else if (!hardwareLock) {
    shown.phase = PanelPhase::StorageError;
    display.poll(shown);
  }
  if (action != sntch::Hardware::Action::None) {
    // Server stop waits for the command response before bringing the AP down.
    if (!server.end()) {
      delay(250);
      return;
    }
    ap.end();
#if !SNTCH_RELAY_OPERATIONAL
    card.end();
#endif
    display.startup(PanelPhase::SafeShutdown);
    if (action == sntch::Hardware::Action::Restart) {
      Serial.printf("[sntch] authorized restart boot_id=%016llx\n", bootId);
      ESP.restart();
    }
    shown.phase = PanelPhase::IdleStandby;
    stopped = true;
  }
  delay(1);
#endif
}
