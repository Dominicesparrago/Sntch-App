#pragma once
#include <Arduino.h>
#include <PanelPins.h>
struct SPIClass {
  bool began=false;
  bool begin(int8_t clk,int8_t miso,int8_t mosi,int8_t cs) {
    assert(clk==panel::SoloSck && miso==-1 && mosi==panel::SoloMosi && cs==panel::SoloTftCs);
    began=true;
    return true;
  }
};
extern SPIClass SPI;
