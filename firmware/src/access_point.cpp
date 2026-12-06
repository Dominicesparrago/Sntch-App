#include "access_point.h"

#include <esp_wifi.h>
#include <esp_system.h>
#include <cstring>

#include "sntch_config.h"

namespace sntch_fw {

void AccessPoint::prepareSessionPin() {
#if SNTCH_RELAY_OPERATIONAL
  // This eight-character code is itself the WPA2 passphrase. Use a readable
  // uppercase/digit alphabet and generate it while bootloader entropy is on.
  static constexpr char alphabet[] = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  uint8_t random[8];
  esp_fill_random(random, sizeof random);
  for (size_t i = 0; i < sizeof random; ++i) sessionPin_[i] = alphabet[random[i] & 31];
  sessionPin_[8] = '\0';
  std::memset(random, 0, sizeof random);
#endif
}

bool AccessPoint::begin() {
  ssid_ = SNTCH_AP_SSID;

  // A retry after a transient failure should not tear down an already healthy
  // local network (and a healthy AP is also the first half of service startup).
  if (isRunning()) return true;

  WiFi.persistent(false);
  WiFi.mode(WIFI_AP);
  WiFi.setSleep(false);  // keep response latency low for polling clients
  WiFi.setHostname(SNTCH_AP_HOSTNAME);

#if SNTCH_RELAY_OPERATIONAL
  if (!sessionPin_[0]) {
    Serial.println("[sntch] session Wi-Fi credentials are unavailable");
    return false;
  }
  const char* password = sessionPin_;
#else
  const char* password = SNTCH_AP_PASSWORD;
#endif
  bool ok = WiFi.softAP(ssid_.c_str(), password, SNTCH_AP_CHANNEL, /*hidden=*/false,
                        SNTCH_AP_MAX_CLIENTS);
  if (!ok) {
    Serial.println("[sntch] softAP() failed");
    return false;
  }

  Serial.printf("[sntch] access point \"%s\" up at %s (max %d clients)\n", ssid_.c_str(),
                WiFi.softAPIP().toString().c_str(), SNTCH_AP_MAX_CLIENTS);
  return true;
}

void AccessPoint::end() {
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_OFF);
}

int AccessPoint::clientCount() const { return WiFi.softAPgetStationNum(); }

bool AccessPoint::isRunning() const {
  wifi_mode_t mode = WIFI_MODE_NULL;
  if (esp_wifi_get_mode(&mode) != ESP_OK || mode != WIFI_MODE_AP) return false;
  const IPAddress address = WiFi.softAPIP();
  return address != IPAddress(0, 0, 0, 0);
}

String AccessPoint::ip() const { return WiFi.softAPIP().toString(); }

}  // namespace sntch_fw
