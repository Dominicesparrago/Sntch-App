#include "hardware_server.h"

#include <Arduino.h>
#include <esp_heap_caps.h>
#include <esp_https_server.h>
#include <esp_timer.h>

#include "sntch/hardware_auth.hpp"
#include "uptime.h"

#if __has_include("sntch_tls_material.local.h")
#include "sntch_tls_material.local.h"
#endif

namespace sntch_fw {
namespace {

constexpr size_t MaxBody = 4608;
constexpr size_t MaxPath = 160;

#ifdef SNTCH_TLS_MATERIAL
struct RouteRegistration {
  HardwareServer& server;
  httpd_handle_t handle;
  SemaphoreHandle_t complete;
  esp_err_t result = ESP_OK;
};

void reportTlsError(void*, esp_event_base_t, int32_t, void* data) {
  if (!data) return;
  const auto& error = *static_cast<const esp_https_server_last_error_t*>(data);
  constexpr auto InternalHeap = MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT;
  Serial.printf("[sntch] TLS error event sdk=%d tls=%d flags=0x%x free=%u largest=%u\n",
                static_cast<int>(error.last_error), error.esp_tls_error_code,
                static_cast<unsigned>(error.esp_tls_flags),
                static_cast<unsigned>(heap_caps_get_free_size(InternalHeap)),
                static_cast<unsigned>(heap_caps_get_largest_free_block(InternalHeap)));
}

void reportTlsSession(esp_https_server_user_cb_arg_t* session) {
  int fd = -1;
  esp_tls_get_conn_sockfd(session->tls, &fd);
  // The closing callback runs before ESP-IDF frees the TLS context.
  Serial.printf("[sntch] TLS session %s fd=%d uptime_ms=%llu httpd_stack_min_free_bytes=%u\n",
                session->user_cb_state == HTTPD_SSL_USER_CB_SESS_CREATE ? "established" : "closing",
                fd, static_cast<unsigned long long>(esp_timer_get_time() / 1000),
                static_cast<unsigned>(uxTaskGetStackHighWaterMark(nullptr)));
}
#endif

const char* statusLine(int status) {
  switch (status) {
    case 200: return "200 OK";
    case 201: return "201 Created";
    case 202: return "202 Accepted";
    case 400: return "400 Bad Request";
    case 401: return "401 Unauthorized";
    case 403: return "403 Forbidden";
    case 404: return "404 Not Found";
    case 405: return "405 Method Not Allowed";
    case 409: return "409 Conflict";
    case 410: return "410 Gone";
    case 408: return "408 Request Timeout";
    case 413: return "413 Payload Too Large";
    case 414: return "414 URI Too Long";
    case 416: return "416 Range Not Satisfiable";
    case 422: return "422 Unprocessable Content";
    case 423: return "423 Locked";
    case 429: return "429 Too Many Requests";
    case 503: return "503 Service Unavailable";
    case 507: return "507 Insufficient Storage";
    default: return "500 Internal Server Error";
  }
}

esp_err_t respond(httpd_req_t* req, const sntch::Response& response) {
  httpd_resp_set_status(req, statusLine(response.status));
  httpd_resp_set_type(req, response.contentType.c_str());
  httpd_resp_set_hdr(req, "Cache-Control", "no-store");
  const auto result = httpd_resp_send(req, response.body.data(), response.body.size());
  if (result != ESP_OK) {
    Serial.printf("[sntch] HTTPS response send failed fd=%d sdk=%d\n",
                  httpd_req_to_sockfd(req), static_cast<int>(result));
  }
  return result;
}

esp_err_t rejectBeforeBody(httpd_req_t* req, const sntch::Response& response) {
  if (req->content_len == 0) return respond(req, response);

  // An OK handler result makes HTTPD drain unread bytes before reusing the
  // socket. Close instead, so a rejected body cannot block other sessions.
  httpd_resp_set_hdr(req, "Connection", "close");
  respond(req, response);
  return ESP_FAIL;
}

}  // namespace

bool HardwareServer::provisioned() {
#ifdef SNTCH_TLS_MATERIAL
  return true;
#else
  return false;
#endif
}

bool HardwareServer::begin() {
#ifdef SNTCH_TLS_MATERIAL
  if (routesReady_) return true;
  if (server_ && !end()) return false;

  const auto eventStatus = esp_event_handler_instance_register(
      ESP_HTTPS_SERVER_EVENT, HTTPS_SERVER_EVENT_ERROR, reportTlsError, nullptr, &tlsErrorHandler_);
  if (eventStatus != ESP_OK) {
    Serial.printf("[sntch] TLS error observer unavailable sdk=%d\n", static_cast<int>(eventStatus));
  }

  httpd_ssl_config_t config = HTTPD_SSL_CONFIG_DEFAULT();
  config.servercert = sntchTlsCert;
  config.servercert_len = sizeof sntchTlsCert;
  config.prvtkey_pem = sntchTlsKey;
  config.prvtkey_len = sizeof sntchTlsKey;
  config.httpd.uri_match_fn = httpd_uri_match_wildcard;
  // This is separate from the SoftAP association count. TLS contexts consume
  // substantial internal RAM, so rotate cached sockets through a smaller pool.
  config.httpd.max_open_sockets = 3;
  config.httpd.lru_purge_enable = true;
  config.httpd.recv_wait_timeout = 2;
  config.httpd.send_wait_timeout = 2;
  config.tls_handshake_timeout_ms = 3000;
  config.user_cb = reportTlsSession;
  const auto startStatus = httpd_ssl_start(&server_, &config);
  if (startStatus != ESP_OK) {
    Serial.printf("[sntch] HTTPS listener start failed sdk=%d\n", static_cast<int>(startStatus));
    end();
    return false;
  }

  // Register on HTTPD's task so request parsing cannot see an unfinished
  // route table entry. Wait for completion before advertising readiness.
  StaticSemaphore_t completeStorage;
  RouteRegistration registration{*this, server_, xSemaphoreCreateBinaryStatic(&completeStorage)};
  auto routeStatus = httpd_queue_work(server_, registerRoutes, &registration);
  if (routeStatus == ESP_OK) {
    xSemaphoreTake(registration.complete, portMAX_DELAY);
    routeStatus = registration.result;
  }
  if (routeStatus != ESP_OK) {
    Serial.printf("[sntch] HTTPS route registration failed sdk=%d\n", static_cast<int>(routeStatus));
    end();
    return false;
  }
  routesReady_ = true;
  return true;
#else
  return false;
#endif
}

#ifdef SNTCH_TLS_MATERIAL
void HardwareServer::registerRoutes(void* context) {
  auto& registration = *static_cast<RouteRegistration*>(context);
  for (const auto method : {HTTP_GET, HTTP_POST, HTTP_PUT}) {
    httpd_uri_t uri{};
    uri.uri = "/api/v2/*";
    uri.method = method;
    uri.handler = receive;
    uri.user_ctx = &registration.server;
    registration.result = httpd_register_uri_handler(registration.handle, &uri);
    if (registration.result != ESP_OK) break;
  }
  xSemaphoreGive(registration.complete);
}
#endif

bool HardwareServer::end() {
  if (server_) {
    const auto result = httpd_ssl_stop(server_);
    if (result != ESP_OK) {
      Serial.printf("[sntch] HTTPS listener stop failed sdk=%d\n", static_cast<int>(result));
      return false;
    }
    server_ = nullptr;
    routesReady_ = false;
    Serial.println("[sntch] HTTPS listener stopped");
  }
  if (tlsErrorHandler_) {
    const auto result = esp_event_handler_instance_unregister(
        ESP_HTTPS_SERVER_EVENT, HTTPS_SERVER_EVENT_ERROR, tlsErrorHandler_);
    if (result != ESP_OK) {
      Serial.printf("[sntch] TLS error observer cleanup failed sdk=%d\n", static_cast<int>(result));
    }
    tlsErrorHandler_ = nullptr;
  }
  return true;
}

esp_err_t HardwareServer::receive(httpd_req_t* incoming) {
  auto& self = *static_cast<HardwareServer*>(incoming->user_ctx);
  sntch::Request request;
  request.method = incoming->method == HTTP_GET ? "GET" :
                   incoming->method == HTTP_PUT ? "PUT" : "POST";
  request.path = incoming->uri;
  if (request.path.size() > MaxPath)
    return rejectBeforeBody(incoming, sntch::hardwareError(414, "PATH_LIMIT", "Request path is too long."));
  if (incoming->content_len > MaxBody)
    return rejectBeforeBody(incoming, sntch::hardwareError(413, "BODY_LIMIT", "Request body is too large."));
  char auth[96];
  const auto length = httpd_req_get_hdr_value_len(incoming, "Authorization");
  if (length >= sizeof auth)
    return rejectBeforeBody(incoming, sntch::hardwareError(400, "BAD_REQUEST", "Invalid authorization header."));
  if (length && httpd_req_get_hdr_value_str(incoming, "Authorization", auth, sizeof auth) == ESP_OK)
    request.auth.assign(auth, length);
  request.body.resize(incoming->content_len);
  const auto start = millis();
  size_t received = 0;
  while (received < request.body.size()) {
    const auto n = httpd_req_recv(incoming, &request.body[received], request.body.size() - received);
    if (n <= 0) {
      Serial.printf("[sntch] HTTPS request body read failed fd=%d sdk=%d\n",
                    httpd_req_to_sockfd(incoming), n);
      return ESP_FAIL;
    }
    if (millis() - start > 3000) {
      Serial.printf("[sntch] HTTPS request body deadline exceeded fd=%d\n", httpd_req_to_sockfd(incoming));
      return ESP_FAIL;
    }
    received += n;
  }
  // Storage and TFT use the same SPI bus. Network I/O never holds this lock.
  if (xSemaphoreTake(self.lock_, pdMS_TO_TICKS(200)) != pdTRUE)
    return respond(incoming, sntch::hardwareError(503, "BUSY", "Retry the request."));
  request.nowMs = uptimeMs();
  const auto response = self.dispatch_(request);
  xSemaphoreGive(self.lock_);
  return respond(incoming, response);
}

}  // namespace sntch_fw
