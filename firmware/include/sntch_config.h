// Build-time configuration for the SNTCH controller firmware.
// Every value can be overridden with a -D build flag; see docs/FIRMWARE.md.
#pragma once

#ifndef SNTCH_FIRMWARE_VERSION
#define SNTCH_FIRMWARE_VERSION "0.1.0"
#endif

// Access point. Supply a private value through SNTCH_AP_PASSWORD at build time.
#ifndef SNTCH_AP_SSID
#define SNTCH_AP_SSID "SNTCH-EXAM"
#endif
#ifndef SNTCH_AP_PASSWORD
#error "Set SNTCH_AP_PASSWORD to a private WPA2 password in the build environment."
#endif
static_assert(sizeof(SNTCH_AP_PASSWORD) >= 9, "SNTCH_AP_PASSWORD must be at least 8 characters.");
#ifndef SNTCH_AP_CHANNEL
#define SNTCH_AP_CHANNEL 1
#endif

// Association ceiling. Transfer admission separately allocates five student leases.
#ifndef SNTCH_AP_MAX_CLIENTS
#define SNTCH_AP_MAX_CLIENTS 6
#endif

// Teacher sign-in PIN. Supply a private value at build time; never log it.
#ifndef SNTCH_TEACHER_PIN
#error "Set SNTCH_TEACHER_PIN to a private PIN in the build environment."
#endif
static_assert(sizeof(SNTCH_TEACHER_PIN) >= 9, "SNTCH_TEACHER_PIN must be at least 8 characters.");
constexpr bool sntchTeacherPinIsDigitsOnly(const char* pin) {
  return *pin == '\0' || ((*pin >= '0' && *pin <= '9') && sntchTeacherPinIsDigitsOnly(pin + 1));
}
static_assert(sntchTeacherPinIsDigitsOnly(SNTCH_TEACHER_PIN), "SNTCH_TEACHER_PIN must use digits only.");

#ifndef SNTCH_HARDWARE_ADMIN_KEY
#define SNTCH_HARDWARE_ADMIN_KEY ""
#endif
static_assert(sizeof(SNTCH_HARDWARE_ADMIN_KEY) == 1 || sizeof(SNTCH_HARDWARE_ADMIN_KEY) == 65,
              "SNTCH_HARDWARE_ADMIN_KEY must be empty or a 64-character random key.");

#ifndef SNTCH_HTTP_PORT
#define SNTCH_HTTP_PORT 80
#endif

#ifndef SNTCH_SERIAL_BAUD
#define SNTCH_SERIAL_BAUD 115200
#endif

// Periodic state snapshot (exam clocks are checkpointed this often).
#ifndef SNTCH_SAVE_INTERVAL_MS
#define SNTCH_SAVE_INTERVAL_MS 60000UL
#endif

// Serial diagnostics cadence; keep it slow to avoid log spam.
#ifndef SNTCH_DIAG_INTERVAL_MS
#define SNTCH_DIAG_INTERVAL_MS 30000UL
#endif

#ifndef SNTCH_AP_HOSTNAME
#define SNTCH_AP_HOSTNAME "sntch"
#endif

#ifndef SNTCH_PHONE_ADMIN
#define SNTCH_PHONE_ADMIN 0
#endif

// The TFT-only host/acceptance profile is radio-free. The operational profile
// uses bounded volatile metadata plus the fixed-size HTTPS relay; it has no
// persistent academic-storage backend.
#ifndef SNTCH_SDLESS_TEST
#define SNTCH_SDLESS_TEST 0
#endif
#ifndef SNTCH_RELAY_OPERATIONAL
#define SNTCH_RELAY_OPERATIONAL 0
#endif
#ifndef SNTCH_STORAGE_ENABLED
#define SNTCH_STORAGE_ENABLED 1
#endif
#ifndef SNTCH_WIFI_ENABLED
#define SNTCH_WIFI_ENABLED 1
#endif

#if SNTCH_SDLESS_TEST && SNTCH_RELAY_OPERATIONAL
#error "Choose either the radio-free TFT test profile or the relay operational profile."
#endif
#if SNTCH_SDLESS_TEST && (SNTCH_STORAGE_ENABLED || SNTCH_WIFI_ENABLED)
#error "SNTCH_SDLESS_TEST requires storage and Wi-Fi to be disabled."
#endif
#if SNTCH_RELAY_OPERATIONAL && (!SNTCH_STORAGE_ENABLED || !SNTCH_WIFI_ENABLED || !SNTCH_PHONE_ADMIN)
#error "SNTCH_RELAY_OPERATIONAL requires bounded metadata, phone-admin, and Wi-Fi."
#endif
