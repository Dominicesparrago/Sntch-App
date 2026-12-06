#include "sntch/hardware.hpp"

#include <cstdio>
#include <cstdlib>
#include <functional>
#include <iostream>
#include <string>

using namespace sntch;

namespace {

int checks = 0;

void check(bool result, const char* why) {
  ++checks;
  if (!result) {
    std::cerr << "Session pairing PIN check " << checks << " failed: " << why << '\n';
    std::exit(1);
  }
}

std::string randomFixture() {
  static unsigned counter = 0;
  char value[65];
  std::snprintf(value, sizeof value, "%08x%056x", ++counter, 0);
  return value;
}

std::string digestFixture(const std::string& text) {
  const auto hash = static_cast<unsigned long long>(
      std::hash<std::string>{}("test-only fixture:" + text));
  char value[65];
  std::snprintf(value, sizeof value, "%016llx%016llx%016llx%016llx",
                hash, hash, hash, hash);
  return value;
}

int pair(Hardware& device, const std::string& pin, const std::string& invitation) {
  const auto body = Json::object()
      .set("profileId", Json::makeString("teacher-1"))
      .set("installationId", Json::makeString("teacher-device-1"))
      .set("installationKey", Json::makeString(std::string(64, 'a')))
      .set("pin", Json::makeString(pin))
      .set("invitation", Json::makeString(invitation)).dump();
  Request request;
  request.method = "POST";
  request.path = "/api/v2/pair";
  request.body = body;
  request.nowMs = 1;
  return device.handle(request).status;
}

void sessionPinAuthorizesOnlyFirstPairing() {
  MemoryStorage state;
  MemoryStorage trust;
  Hardware device(state, trust, "SNTCH-DEMO", "legacy-teacher-pin",
                  randomFixture, digestFixture);
  const std::string sessionPin = "ABCDEFG2";
  device.setPairingPin(sessionPin);
  check(device.load(1), "hardware loads");
  device.tick(1);
  const auto invitation = device.invitation();
  check(invitation.size() == 16, "normal invitation remains available");
  check(pair(device, "legacy-teacher-pin", invitation) == 401,
        "legacy build PIN cannot authorize operational pairing");
  check(pair(device, sessionPin, invitation) == 200,
        "current session Wi-Fi PIN authorizes first teacher pairing");
}

void invalidSessionPinDoesNotFallBack() {
  MemoryStorage state;
  MemoryStorage trust;
  Hardware device(state, trust, "SNTCH-DEMO", "legacy-teacher-pin",
                  randomFixture, digestFixture);
  device.setPairingPin("ABCDEF01");  // Excluded Wi-Fi alphabet character.
  check(device.load(1), "hardware loads with invalid dynamic PIN rejected");
  device.tick(1);
  check(pair(device, "legacy-teacher-pin", device.invitation()) == 401,
        "invalid dynamic PIN clears rather than falling back to legacy PIN");
}

}  // namespace

int main() {
  sessionPinAuthorizesOnlyFirstPairing();
  invalidSessionPinDoesNotFallBack();
  std::cout << "Session pairing PIN: " << checks << " checks passed\n";
  return 0;
}
