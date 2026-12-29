#include "core/firmware_core.h"

#include <Arduino.h>
#include <algorithm>
#include <cstdio>
#include <cstring>

#include "core/alt_encoding.h"
#include "hal/ble_backend.h"
#include "hal/board_hal.h"
#include "hal/board_profile.h"
#include "hal/settings_store.h"
#include "karute_gbk_equivalents.h"

namespace firmware {

struct SpeedProfile {
  uint16_t keyDownMs;
  uint16_t interKeyMs;
  uint16_t beforeMs;
  uint16_t releaseMs;
  uint16_t afterMs;
};

namespace {

constexpr char kDefaultDisplayName[] = "DEEPSEEK";
constexpr size_t kMaxBufferBytes = 32 * 1024;
constexpr size_t kMaxNameLen = 12;
constexpr uint8_t kModeGbk = static_cast<uint8_t>(karute_alt::Mode::GBK);
constexpr uint8_t kModeUnicode =
    static_cast<uint8_t>(karute_alt::Mode::UNICODE_DECIMAL);
constexpr uint32_t kTypingNotifyIntervalMs = 300;
constexpr uint32_t kHeartbeatIntervalMs = 5000;

constexpr SpeedProfile kSpeeds[3] = {
    {8, 8, 12, 10, 14},    // Fast
    {12, 12, 18, 14, 22},  // Normal (default)
    {20, 20, 28, 22, 35},  // Safe
};

#if defined(DISPLAY_ST7735) && DISPLAY_ST7735
constexpr char kCapabilities[] = "ble,usb-hid,gbk,unicode,display-st7735";
#elif defined(DISPLAY_SSD1306) && DISPLAY_SSD1306
constexpr char kCapabilities[] = "ble,usb-hid,gbk,unicode,display-ssd1306";
#elif defined(DISPLAY_NONE) && DISPLAY_NONE
constexpr char kCapabilities[] = "ble,usb-hid,gbk,unicode,headless";
#else
#error "No display capability configured"
#endif

karute_alt::Mode toAltMode(uint8_t mode) {
  return mode == kModeUnicode ? karute_alt::Mode::UNICODE_DECIMAL
                              : karute_alt::Mode::GBK;
}

uint32_t mapGbkEquivalent(uint32_t codepoint) {
  for (const auto &pair : karute_gbk::equivalents) {
    if (pair[0] == codepoint) return pair[1];
  }
  return codepoint;
}

size_t countUtf8Chars(const std::string &text) {
  size_t index = 0;
  size_t count = 0;
  const size_t length = text.size();
  while (index < length) {
    uint32_t codepoint = 0;
    if (!karute_alt::decode(text.data(), length, index, codepoint)) {
      ++index;
      continue;
    }
    if (codepoint == '\r' && index < length && text[index] == '\n') continue;
    ++count;
  }
  return count;
}

}  // namespace

void FirmwareCore::begin() {
  loadDisplayName();
  loadAltMode();
  displayInit();
  displayStatus_.mode = DisplayMode::IDLE;
  refreshDisplay(true);

  rxBuffer_.reserve(4096);
  printText_.reserve(4096);
  lastHeartbeatMs_ = millis();
}

void FirmwareCore::afterTransportsStarted() {
  refreshDisplay(true);
}

void FirmwareCore::onBleConnected() {
  std::lock_guard<std::mutex> lock(mutex_);
  bleConnected_ = true;
  needRestartAdv_ = false;
}

void FirmwareCore::onBleDisconnected() {
  std::lock_guard<std::mutex> lock(mutex_);
  bleConnected_ = false;
  receiving_ = false;
  v06Receiving_ = false;
  needRestartAdv_ = true;
}

void FirmwareCore::handleLegacyWrite(const uint8_t *data, size_t length) {
  const protocol::DecodedCommand command = protocol::decodeLegacy(data, length);
  if (command.kind == protocol::CommandKind::NONE) return;
  std::lock_guard<std::mutex> lock(mutex_);
  applyLegacy(command);
}

void FirmwareCore::handleV06Write(const uint8_t *data, size_t length) {
  const protocol::DecodedCommand command = protocol::decodeV06(data, length);
  if (command.kind == protocol::CommandKind::NONE) return;
  std::lock_guard<std::mutex> lock(mutex_);
  applyV06(command);
}

void FirmwareCore::applyLegacy(const protocol::DecodedCommand &command) {
  using protocol::CommandKind;
  switch (command.kind) {
    case CommandKind::LEGACY_BEGIN:
      rxBuffer_.clear();
      receiving_ = true;
      v06Receiving_ = false;
      startRequested_ = false;
      jobAltMode_ = altMode_;
      if (command.arg1 >= 1 && command.arg1 <= 3) {
        speedIndex_ = static_cast<uint8_t>(command.arg1 - 1);
      }
      if (isValidAltMode(command.arg2)) {
        jobAltMode_ = command.arg2;
        if (command.arg2 != altMode_) {
          pendingMode_ = command.arg2;
          modeUpdated_ = true;
        }
      }
      break;

    case CommandKind::LEGACY_CHUNK:
      if (command.length > 0 &&
          rxBuffer_.size() + command.length <= kMaxBufferBytes) {
        rxBuffer_.append(reinterpret_cast<const char *>(command.data),
                         command.length);
      }
      receiving_ = true;
      v06Receiving_ = false;
      break;

    case CommandKind::LEGACY_COMMIT:
      receiving_ = false;
      v06Receiving_ = false;
      abortRequested_ = false;
      startRequested_ = true;
      break;

    case CommandKind::LEGACY_STOP:
      receiving_ = false;
      v06Receiving_ = false;
      startRequested_ = false;
      abortRequested_ = true;
      break;

    case CommandKind::LEGACY_STATUS:
      statusRequested_ = true;
      break;

    case CommandKind::LEGACY_SET_NAME: {
      const size_t count = std::min(command.length, kMaxNameLen);
      if (count > 0) memcpy(pendingName_, command.data, count);
      pendingName_[count] = '\0';
      nameUpdated_ = true;
      break;
    }

    case CommandKind::LEGACY_SET_MODE:
      if (isValidAltMode(command.arg1)) {
        pendingMode_ = command.arg1;
        modeUpdated_ = true;
        if (!receiving_) jobAltMode_ = command.arg1;
      }
      break;

    case CommandKind::LEGACY_RAW_TEXT:
      rxBuffer_.clear();
      if (command.length <= kMaxBufferBytes) {
        rxBuffer_.assign(reinterpret_cast<const char *>(command.data),
                         command.length);
      }
      jobAltMode_ = altMode_;
      receiving_ = false;
      v06Receiving_ = false;
      abortRequested_ = false;
      startRequested_ = true;
      break;

    default:
      break;
  }
}

void FirmwareCore::applyV06(const protocol::DecodedCommand &command) {
  using protocol::CommandKind;
  switch (command.kind) {
    case CommandKind::V06_STATUS_QUERY:
      v06StatusRequested_ = true;
      break;

    case CommandKind::V06_TEXT_CHUNK:
      if (!v06Receiving_) {
        rxBuffer_.clear();
        receiving_ = true;
        v06Receiving_ = true;
        startRequested_ = false;
        jobAltMode_ = altMode_;
      }
      if (command.length > 0 &&
          rxBuffer_.size() + command.length <= kMaxBufferBytes) {
        rxBuffer_.append(reinterpret_cast<const char *>(command.data),
                         command.length);
      }
      receiving_ = true;
      break;

    case CommandKind::V06_TEXT_COMMIT:
      // [0x02] with no text terminates a chunk sequence; an unpaired
      // terminator is harmless and does not start an old/empty buffer.
      if (v06Receiving_) {
        v06Receiving_ = false;
        receiving_ = false;
        abortRequested_ = false;
        startRequested_ = true;
      }
      break;

    case CommandKind::V06_STOP:
      receiving_ = false;
      v06Receiving_ = false;
      startRequested_ = false;
      abortRequested_ = true;
      break;

    case CommandKind::V06_SET_MODE:
      if (isValidAltMode(command.arg1)) {
        pendingMode_ = command.arg1;
        modeUpdated_ = true;
        if (!receiving_) jobAltMode_ = command.arg1;
      }
      break;

    default:
      break;
  }
}

void FirmwareCore::sanitizeName(const char *source, size_t length,
                                char *target, size_t capacity) const {
  size_t output = 0;
  for (size_t i = 0; i < length && output + 1 < capacity; ++i) {
    char c = source[i];
    if (c >= 'a' && c <= 'z') c = static_cast<char>(c - 'a' + 'A');
    const bool valid = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') ||
                       c == ' ' || c == '-' || c == '_' || c == '.';
    if (valid) target[output++] = c;
  }
  while (output > 0 && target[output - 1] == ' ') --output;
  target[output] = '\0';
  if (output == 0) {
    strncpy(target, kDefaultDisplayName, capacity - 1);
    target[capacity - 1] = '\0';
  }
}

void FirmwareCore::loadDisplayName() {
  std::string saved(kDefaultDisplayName);
  settings_store::loadName(saved);
  sanitizeName(saved.data(), saved.length(), displayName_,
               sizeof(displayName_));
}

void FirmwareCore::saveDisplayName(const char *name) {
  sanitizeName(name, strlen(name), displayName_, sizeof(displayName_));
  settings_store::saveName(displayName_);
}

bool FirmwareCore::isValidAltMode(uint8_t mode) const {
  return mode == kModeGbk || mode == kModeUnicode;
}

void FirmwareCore::loadAltMode() {
  uint8_t saved = kModeGbk;
  settings_store::loadMode(saved);
  if (!isValidAltMode(saved)) saved = kModeGbk;
  savedAltMode_ = saved;
  std::lock_guard<std::mutex> lock(mutex_);
  altMode_ = saved;
  jobAltMode_ = saved;
}

void FirmwareCore::saveAltMode(uint8_t mode) {
  if (!isValidAltMode(mode)) return;
  {
    std::lock_guard<std::mutex> lock(mutex_);
    altMode_ = mode;
  }
  if (mode != savedAltMode_) {
    if (settings_store::saveMode(mode)) savedAltMode_ = mode;
  }
}

void FirmwareCore::notifyStatus(const char *stateName, const char *message) {
  bool connected = false;
  uint8_t modeValue = kModeGbk;
  char nameSnapshot[sizeof(displayName_)] = "";
  {
    std::lock_guard<std::mutex> lock(mutex_);
    connected = bleConnected_;
    modeValue = altMode_;
    strncpy(nameSnapshot, displayName_, sizeof(nameSnapshot) - 1);
    nameSnapshot[sizeof(nameSnapshot) - 1] = '\0';
  }
  if (!connected) return;

  const HostLedState leds = board_hal::hostLedState();
  const int usbOk = board_hal::usbReady() ? 1 : 0;
  const int numOk = (!leds.known || leds.numLockOn) ? 1 : 0;
  char buffer[384];
  if (message && message[0]) {
    snprintf(
        buffer, sizeof(buffer),
        "{\"s\":\"%s\",\"usb\":%d,\"num\":%d,\"done\":%u,\"total\":%u,\"mode\":%u,\"name\":\"%s\",\"msg\":\"%s\",\"fw\":\"%s\",\"board\":\"%s\",\"caps\":\"%s\",\"adv\":\"%s\",\"proto\":2}",
        stateName, usbOk, numOk, static_cast<unsigned>(doneChars_),
        static_cast<unsigned>(totalChars_), static_cast<unsigned>(modeValue),
        nameSnapshot, message, MEDPULSE_FIRMWARE_VERSION, MEDPULSE_BOARD_ID,
        kCapabilities, BLE_ADVERTISED_NAME);
  } else {
    snprintf(
        buffer, sizeof(buffer),
        "{\"s\":\"%s\",\"usb\":%d,\"num\":%d,\"done\":%u,\"total\":%u,\"mode\":%u,\"name\":\"%s\",\"fw\":\"%s\",\"board\":\"%s\",\"caps\":\"%s\",\"adv\":\"%s\",\"proto\":2}",
        stateName, usbOk, numOk, static_cast<unsigned>(doneChars_),
        static_cast<unsigned>(totalChars_), static_cast<unsigned>(modeValue),
        nameSnapshot, MEDPULSE_FIRMWARE_VERSION, MEDPULSE_BOARD_ID,
        kCapabilities, BLE_ADVERTISED_NAME);
  }
  ble_backend::notifyStatus(buffer, strlen(buffer));
}

void FirmwareCore::notifyV06StatusFrame() {
  bool connected = false;
  bool receiving = false;
  uint8_t modeValue = kModeGbk;
  {
    std::lock_guard<std::mutex> lock(mutex_);
    connected = bleConnected_;
    receiving = receiving_;
    modeValue = altMode_;
  }
  const HostLedState leds = board_hal::hostLedState();
  const bool numLockOk = !leds.known || leds.numLockOn;
  const protocol::V06StatusFrame frame = protocol::makeV06StatusFrame(
      board_hal::usbReady(), numLockOk, isTyping_,
      displayStatus_.mode == DisplayMode::ERROR, receiving, connected,
      modeValue);
  static_assert(sizeof(frame) == protocol::kV06StatusFrameSize,
                "v0.6 binary status frame width changed");
  ble_backend::notifyV06(reinterpret_cast<const uint8_t *>(&frame),
                         sizeof(frame));
}

void FirmwareCore::refreshDisplay(bool force) {
  const uint32_t now = millis();
  if (!force && (now - lastDisplayMs_) < displayRefreshIntervalMs()) return;
  lastDisplayMs_ = now;

  bool bleConnected = false;
  bool receiving = false;
  size_t rxLength = 0;
  uint8_t modeValue = kModeGbk;
  {
    std::lock_guard<std::mutex> lock(mutex_);
    bleConnected = bleConnected_;
    receiving = receiving_;
    rxLength = rxBuffer_.size();
    modeValue = altMode_;
  }

  const HostLedState leds = board_hal::hostLedState();
  displayStatus_.bleConnected = bleConnected;
  displayStatus_.usbReady = board_hal::usbReady();
  displayStatus_.numLockOff = leds.known && !leds.numLockOn;
  displayStatus_.rxBytes = rxLength;
  displayStatus_.doneChars = doneChars_;
  displayStatus_.totalChars = totalChars_;
  displayStatus_.animFrame = animFrame_;
  displayStatus_.altMode = modeValue;
  strncpy(displayStatus_.customName, displayName_,
          sizeof(displayStatus_.customName) - 1);
  displayStatus_.customName[sizeof(displayStatus_.customName) - 1] = '\0';
  if (receiving && !isTyping_) displayStatus_.mode = DisplayMode::RECEIVING;
  displayRender(displayStatus_);
}

void FirmwareCore::advanceAnimation() {
  const uint8_t frames = displayAnimationFrameCount();
  animFrame_ = frames > 1 ? static_cast<uint8_t>((animFrame_ + 1) % frames) : 0;
}

bool FirmwareCore::sendAltReport(uint8_t modifier, uint8_t usage) {
  const bool ok = board_hal::sendKey(modifier, usage);
  if (!ok) {
    altReleasePending_ = true;
  } else if (modifier == 0 && usage == 0) {
    altReleasePending_ = false;
  }
  return ok;
}

bool FirmwareCore::typeCodePoint(uint32_t codepoint, uint8_t modeValue,
                                 const SpeedProfile &speed) {
  const karute_alt::Mode mode = toAltMode(modeValue);
  uint16_t value = 0;
  if (!karute_alt::outputCode(mode, codepoint, value)) {
    if (mode == karute_alt::Mode::GBK) {
      const uint32_t altCodepoint = mapGbkEquivalent(codepoint);
      if (altCodepoint == codepoint ||
          !karute_alt::outputCode(karute_alt::Mode::GBK, altCodepoint, value)) {
        return true;
      }
    } else {
      // Non-BMP (or unsupported scalar) in UNICODE_DECIMAL is skipped safely.
      return true;
    }
  }
  const bool ok = karute_alt::emitTimedCode(
      value, speed.keyDownMs, speed.interKeyMs, speed.beforeMs,
      speed.releaseMs, speed.afterMs,
      [this](uint8_t modifier, uint8_t usage) {
        return sendAltReport(modifier, usage);
      },
      [](uint32_t milliseconds) { delay(milliseconds); });
  if (!ok) sendAltReport(0, 0);
  return ok;
}

void FirmwareCore::runTypingJob() {
  uint8_t speedIndex = 1;
  uint8_t jobModeValue = kModeGbk;
  {
    std::lock_guard<std::mutex> lock(mutex_);
    printText_ = rxBuffer_;
    rxBuffer_.clear();
    startRequested_ = false;
    abortRequested_ = false;
    speedIndex = speedIndex_;
    jobModeValue = jobAltMode_;
  }

  if (printText_.empty()) {
    displayStatus_.mode = DisplayMode::IDLE;
    refreshDisplay(true);
    notifyStatus("ready");
    return;
  }

  if (!board_hal::usbReady() || altReleasePending_) {
    displayStatus_.mode = DisplayMode::ERROR;
    snprintf(displayStatus_.message, sizeof(displayStatus_.message),
             "USB NOT READY");
    refreshDisplay(true);
    notifyStatus("error", "USB键盘未就绪，请检查电脑连接");
    return;
  }

  const HostLedState leds = board_hal::hostLedState();
  if (leds.known && !leds.numLockOn) {
    displayStatus_.mode = DisplayMode::ERROR;
    snprintf(displayStatus_.message, sizeof(displayStatus_.message),
             "NUMLOCK OFF");
    refreshDisplay(true);
    notifyStatus("error", "请先开启电脑的 Num Lock 键再发送");
    return;
  }

  const SpeedProfile &speed = kSpeeds[speedIndex < 3 ? speedIndex : 1];
  totalChars_ = countUtf8Chars(printText_);
  doneChars_ = 0;
  isTyping_ = true;
  displayStatus_.mode = DisplayMode::TYPING;
  refreshDisplay(true);
  notifyStatus("typing");

  size_t index = 0;
  const size_t length = printText_.size();
  bool aborted = false;
  bool usbFailed = false;

  while (index < length) {
    bool stopNow = false;
    {
      std::lock_guard<std::mutex> lock(mutex_);
      stopNow = abortRequested_;
    }
    if (stopNow) {
      aborted = true;
      break;
    }

    uint32_t codepoint = 0;
    if (!karute_alt::decode(printText_.data(), length, index, codepoint)) {
      ++index;
      continue;
    }
    if (codepoint == '\r' && index < length && printText_[index] == '\n') {
      continue;
    }

    if (!typeCodePoint(codepoint, jobModeValue, speed)) {
      usbFailed = true;
      break;
    }

    ++doneChars_;
    const uint32_t now = millis();
    if (now - lastAnimMs_ >= displayRefreshIntervalMs()) {
      lastAnimMs_ = now;
      advanceAnimation();
      refreshDisplay(true);
    }
    if (now - lastNotifyMs_ >= kTypingNotifyIntervalMs) {
      lastNotifyMs_ = now;
      notifyStatus("typing");
    }
  }

  sendAltReport(0, 0);
  isTyping_ = false;
  printText_.clear();

  if (usbFailed) {
    displayStatus_.mode = DisplayMode::ERROR;
    snprintf(displayStatus_.message, sizeof(displayStatus_.message),
             "USB SEND FAIL");
    refreshDisplay(true);
    notifyStatus("error", "USB发送中断，请检查连接后重试");
  } else if (aborted) {
    displayStatus_.mode = DisplayMode::STOPPED;
    refreshDisplay(true);
    notifyStatus("stopped");
  } else {
    displayStatus_.mode = DisplayMode::DONE;
    refreshDisplay(true);
    notifyStatus("done");
  }
}

void FirmwareCore::loop() {
  bool restartAdvertising = false;
  bool shouldStart = false;
  bool statusRequest = false;
  bool v06StatusRequest = false;
  bool nameChanged = false;
  bool modeChanged = false;
  uint8_t newMode = kModeGbk;
  char newName[kMaxNameLen + 1] = "";

  {
    std::lock_guard<std::mutex> lock(mutex_);
    if (needRestartAdv_) {
      restartAdvertising = true;
      needRestartAdv_ = false;
    }
    shouldStart = startRequested_;
    if (statusRequested_) {
      statusRequest = true;
      statusRequested_ = false;
    }
    if (v06StatusRequested_) {
      v06StatusRequest = true;
      v06StatusRequested_ = false;
    }
    if (nameUpdated_) {
      strncpy(newName, pendingName_, sizeof(newName) - 1);
      newName[sizeof(newName) - 1] = '\0';
      nameUpdated_ = false;
      nameChanged = true;
    }
    if (modeUpdated_) {
      newMode = pendingMode_;
      modeUpdated_ = false;
      modeChanged = true;
    }
  }

  if (restartAdvertising) {
    delay(200);
    ble_backend::restartAdvertising();
    if (!isTyping_) {
      displayStatus_.mode = DisplayMode::IDLE;
      refreshDisplay(true);
    }
  }

  if (nameChanged) {
    saveDisplayName(newName);
    refreshDisplay(true);
    notifyStatus(isTyping_ ? "typing" : "ready");
  }

  if (modeChanged) {
    saveAltMode(newMode);
    refreshDisplay(true);
    notifyStatus(isTyping_ ? "typing" : "ready");
  }

  if (statusRequest) {
    notifyStatus(isTyping_ ? "typing" : "ready");
  }

  if (v06StatusRequest) {
    notifyV06StatusFrame();
  }

  if (shouldStart) runTypingJob();

  const uint32_t now = millis();
  if (now - lastHeartbeatMs_ >= kHeartbeatIntervalMs) {
    lastHeartbeatMs_ = now;
    bool connected = false;
    {
      std::lock_guard<std::mutex> lock(mutex_);
      connected = bleConnected_;
    }
    if (connected && !isTyping_ && displayStatus_.mode == DisplayMode::IDLE) {
      notifyStatus("ready");
    }
  }

  // Keep the selected display / optional status indicator alive. The ST7735
  // backend returns its original 150 ms cadence and eight-frame maid count.
  if (now - lastAnimMs_ >= displayRefreshIntervalMs()) {
    lastAnimMs_ = now;
    advanceAnimation();
    bool receiving = false;
    {
      std::lock_guard<std::mutex> lock(mutex_);
      receiving = receiving_;
    }
    if (!receiving && displayStatus_.mode == DisplayMode::RECEIVING) {
      displayStatus_.mode = DisplayMode::IDLE;
    }
    refreshDisplay(true);
  }

  delay(20);
}

}  // namespace firmware
