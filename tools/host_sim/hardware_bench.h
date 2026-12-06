#pragma once

#include <cstdint>
#include <filesystem>
#include <memory>
#include <string>

#include "hardware_panel_status.h"

namespace sntch_sim {

class HardwareBench {
 public:
  HardwareBench(sntch::Storage& storage, sntch::Storage& trust, std::filesystem::path page);
  void tick(sntch::Ms now);
  sntch::Response handle(sntch::Request request);

 private:
  sntch::Storage& storage_;
  sntch::Storage& trust_;
  std::filesystem::path page_;
  std::unique_ptr<sntch::Hardware> hardware_;
  sntch_fw::PhoneAdminPanel display_;
  struct ExpressionPreview {
    panel_ui::Data data;
    Adafruit_ST7735 display;
    panel_ui::Ui renderer{display,data};
    sntch::Ms requestedAt=0;
  };
  std::unique_ptr<ExpressionPreview> expression_;
  sntch_fw::PanelPhase displayedPhase_ = sntch_fw::PanelPhase::PoweredOn;
  uint64_t completed_ = 0, elapsedUs_ = 0, maxUs_ = 0;
  sntch::Ms firstFrameMs_ = 0, lastFrameMs_ = 0;
  std::string qr_, code_, digestKey_;
  sntch::Ms launched_ = 0, booted_ = 0, offset_ = 0;
  uint32_t resetReason_ = 1;
  bool powered_ = false, card_ = true, stopped_ = false, cleanDisplayPreview_ = false;

  uint64_t clock() const;
  void boot(sntch::Ms now, uint32_t reason);
  sntch_fw::PanelStatus panelStatus() const;
  sntch::Response view(const std::string& path) const;
  sntch::Response frame(sntch::Ms now);
  sntch::Response control(const sntch::Request& request);
  sntch::Response animation() const;
  sntch::Response animationControl(const sntch::Request& request);
  sntch::Response state() const;
};

}  // namespace sntch_sim
