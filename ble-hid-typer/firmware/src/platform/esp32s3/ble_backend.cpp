#include "hal/ble_backend.h"

#include <Arduino.h>
#include <BLE2902.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <string>

#include "core/protocol.h"
#include "hal/board_profile.h"

#if !defined(ARDUINO_ARCH_ESP32) || !defined(CONFIG_IDF_TARGET_ESP32S3)
#error "The ESP32-S3 BLE adapter must be built for an ESP32-S3 target"
#endif

namespace {

BleBackendCallbacks gCallbacks;
BLEServer *gServer = nullptr;
BLECharacteristic *gLegacyTx = nullptr;
BLECharacteristic *gLegacyRx = nullptr;
BLECharacteristic *gV06Tx = nullptr;
BLECharacteristic *gV06Rx = nullptr;
volatile bool gConnected = false;

void notifyCharacteristic(BLECharacteristic *characteristic,
                          const uint8_t *data, size_t length) {
  if (!gConnected || !characteristic || !data || length == 0) return;
  characteristic->setValue(const_cast<uint8_t *>(data), length);
  characteristic->notify();
}

class ServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer *server) override {
    (void)server;
    gConnected = true;
    if (gCallbacks.connected) gCallbacks.connected(gCallbacks.context);
  }

  void onDisconnect(BLEServer *server) override {
    (void)server;
    gConnected = false;
    if (gCallbacks.disconnected) gCallbacks.disconnected(gCallbacks.context);
  }
};

class RxCallbacks : public BLECharacteristicCallbacks {
 public:
  explicit RxCallbacks(bool v06) : v06_(v06) {}

  void onWrite(BLECharacteristic *characteristic) override {
    const std::string value = characteristic->getValue();
    if (value.empty()) return;
    const uint8_t *bytes = reinterpret_cast<const uint8_t *>(value.data());
    if (v06_) {
      if (gCallbacks.v06Write) {
        gCallbacks.v06Write(gCallbacks.context, bytes, value.size());
      }
    } else if (gCallbacks.legacyWrite) {
      gCallbacks.legacyWrite(gCallbacks.context, bytes, value.size());
    }
  }

 private:
  bool v06_;
};

}  // namespace

namespace ble_backend {

bool init(const BleBackendCallbacks &callbacks) {
  gCallbacks = callbacks;
  BLEDevice::init(BLE_ADVERTISED_NAME);
  BLEDevice::setMTU(247);

  gServer = BLEDevice::createServer();
  gServer->setCallbacks(new ServerCallbacks());

  // Deployed v0.5 NUS facade. Its characteristic callbacks use only the legacy
  // decoder; the v0.6 command map never touches these characteristics.
  BLEService *legacyService = gServer->createService(protocol::kLegacyServiceUuid);
  gLegacyTx = legacyService->createCharacteristic(
      protocol::kLegacyTxUuid, BLECharacteristic::PROPERTY_NOTIFY);
  gLegacyTx->addDescriptor(new BLE2902());
  gLegacyRx = legacyService->createCharacteristic(
      protocol::kLegacyRxUuid,
      BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  gLegacyRx->setCallbacks(new RxCallbacks(false));
  legacyService->start();

  // Additive v0.6 primary contract on dedicated characteristics.
  BLEService *v06Service = gServer->createService(protocol::kV06ServiceUuid);
  gV06Tx = v06Service->createCharacteristic(
      protocol::kV06TxUuid, BLECharacteristic::PROPERTY_NOTIFY);
  gV06Tx->addDescriptor(new BLE2902());
  gV06Rx = v06Service->createCharacteristic(
      protocol::kV06RxUuid,
      BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  gV06Rx->setCallbacks(new RxCallbacks(true));
  v06Service->start();

  BLEAdvertising *advertising = BLEDevice::getAdvertising();
  // One 128-bit UUID plus the short name fit across the 31-byte advertising
  // and scan-response packets. Android v0.5 discovers the default by its
  // retained GAP name; v0.6 clients discover every board by this UUID.
  advertising->addServiceUUID(protocol::kV06ServiceUuid);
  advertising->setScanResponse(true);
  advertising->setMinPreferred(0x06);
  BLEDevice::startAdvertising();
  return true;
}

bool isConnected() {
  return gConnected;
}

void notifyStatus(const char *json, size_t length) {
  const uint8_t *bytes = reinterpret_cast<const uint8_t *>(json);
  notifyCharacteristic(gLegacyTx, bytes, length);
  notifyCharacteristic(gV06Tx, bytes, length);
}

void notifyV06(const uint8_t *frame, size_t length) {
  notifyCharacteristic(gV06Tx, frame, length);
}

void restartAdvertising() {
  BLEDevice::startAdvertising();
}

}  // namespace ble_backend
