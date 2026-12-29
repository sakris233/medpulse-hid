#pragma once

#include <stddef.h>
#include <stdint.h>

#include <mutex>
#include <string>

#include "core/protocol.h"
#include "hal/display_backend.h"

namespace firmware {

// The single board-independent application core used by every build. BLE RX
// callbacks only decode and update small synchronized state; setup()/loop() own
// displays and the timed USB typing job.
class FirmwareCore {
 public:
  void begin();
  void afterTransportsStarted();
  void loop();

  void onBleConnected();
  void onBleDisconnected();
  void handleLegacyWrite(const uint8_t *data, size_t length);
  void handleV06Write(const uint8_t *data, size_t length);

 private:
  void applyLegacy(const protocol::DecodedCommand &command);
  void applyV06(const protocol::DecodedCommand &command);

  bool isValidAltMode(uint8_t mode) const;
  void loadDisplayName();
  void saveDisplayName(const char *name);
  void loadAltMode();
  void saveAltMode(uint8_t mode);
  void sanitizeName(const char *source, size_t length, char *target,
                    size_t capacity) const;

  void notifyStatus(const char *stateName, const char *message = nullptr);
  void notifyV06StatusFrame();
  void refreshDisplay(bool force = false);
  void advanceAnimation();
  bool sendAltReport(uint8_t modifier, uint8_t usage);
  bool typeCodePoint(uint32_t codepoint, uint8_t mode,
                     const struct SpeedProfile &speed);
  void runTypingJob();

  std::mutex mutex_;

  // Shared BLE RX state, synchronized between the BLE callback task and loop().
  bool bleConnected_ = false;
  bool needRestartAdv_ = false;
  bool startRequested_ = false;
  bool abortRequested_ = false;
  bool statusRequested_ = false;
  bool v06StatusRequested_ = false;
  bool nameUpdated_ = false;
  bool modeUpdated_ = false;
  bool receiving_ = false;
  bool v06Receiving_ = false;
  uint8_t speedIndex_ = 1;
  uint8_t altMode_ = 1;
  uint8_t jobAltMode_ = 1;
  uint8_t pendingMode_ = 1;
  std::string rxBuffer_;
  char pendingName_[13] = "";

  // Persistent v0.5 NVS-backed values.
  char displayName_[13] = "DEEPSEEK";
  uint8_t savedAltMode_ = 1;

  // Timed typing state owned by loop().
  std::string printText_;
  bool isTyping_ = false;
  size_t doneChars_ = 0;
  size_t totalChars_ = 0;
  bool altReleasePending_ = false;
  uint32_t lastDisplayMs_ = 0;
  uint32_t lastAnimMs_ = 0;
  uint32_t lastNotifyMs_ = 0;
  uint32_t lastHeartbeatMs_ = 0;
  uint8_t animFrame_ = 0;
  DisplayStatus displayStatus_;
};

}  // namespace firmware
