#include <Arduino.h>

#include "core/firmware_core.h"
#include "hal/ble_backend.h"
#include "hal/board_hal.h"

namespace {

firmware::FirmwareCore core;

void onConnected(void *context) {
  static_cast<firmware::FirmwareCore *>(context)->onBleConnected();
}

void onDisconnected(void *context) {
  static_cast<firmware::FirmwareCore *>(context)->onBleDisconnected();
}

void onLegacyWrite(void *context, const uint8_t *data, size_t length) {
  static_cast<firmware::FirmwareCore *>(context)->handleLegacyWrite(data,
                                                                   length);
}

void onV06Write(void *context, const uint8_t *data, size_t length) {
  static_cast<firmware::FirmwareCore *>(context)->handleV06Write(data, length);
}

}  // namespace

void setup() {
  core.begin();
  board_hal::init();

  BleBackendCallbacks callbacks;
  callbacks.context = &core;
  callbacks.connected = onConnected;
  callbacks.disconnected = onDisconnected;
  callbacks.legacyWrite = onLegacyWrite;
  callbacks.v06Write = onV06Write;
  ble_backend::init(callbacks);

  core.afterTransportsStarted();
}

void loop() {
  core.loop();
}
