#pragma once

#include <stdint.h>

struct HostLedState {
  bool known = false;
  bool numLockOn = true;
};

namespace board_hal {

// Initializes the board-specific native USB HID transport. On ESP32-S3 this
// selects TinyUSB USB-OTG keyboard mode (no CDC/MSC/DFU at runtime).
bool init();
bool usbReady();
bool sendKey(uint8_t modifier, uint8_t usage);
HostLedState hostLedState();

}  // namespace board_hal
