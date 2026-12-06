#pragma once

#include <esp_event.h>
#include <esp_http_server.h>
#include <freertos/FreeRTOS.h>
#include <freertos/semphr.h>

#include "sntch/api.hpp"

namespace sntch_fw {

class HardwareServer {
 public:
  using Dispatch = sntch::Response (*)(const sntch::Request&);
  HardwareServer(Dispatch dispatch, SemaphoreHandle_t& lock) : dispatch_(dispatch), lock_(lock) {}
  // The Arduino loop task owns listener startup and shutdown.
  bool begin();
  // False means ESP-IDF did not stop the listener; the caller can retry.
  bool end();
  static bool provisioned();

 private:
  static void registerRoutes(void* context);
  static esp_err_t receive(httpd_req_t* request);
  Dispatch dispatch_;
  SemaphoreHandle_t& lock_;
  httpd_handle_t server_ = nullptr;
  esp_event_handler_instance_t tlsErrorHandler_ = nullptr;
  bool routesReady_ = false;
};

}  // namespace sntch_fw
