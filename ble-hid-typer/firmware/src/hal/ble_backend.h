#pragma once

#include <stddef.h>
#include <stdint.h>

struct BleBackendCallbacks {
  void *context = nullptr;
  void (*connected)(void *context) = nullptr;
  void (*disconnected)(void *context) = nullptr;
  void (*legacyWrite)(void *context, const uint8_t *data, size_t length) = nullptr;
  void (*v06Write)(void *context, const uint8_t *data, size_t length) = nullptr;
};

namespace ble_backend {

bool init(const BleBackendCallbacks &callbacks);
bool isConnected();
void notifyStatus(const char *json, size_t length);
void notifyV06(const uint8_t *frame, size_t length);
void restartAdvertising();

}  // namespace ble_backend
