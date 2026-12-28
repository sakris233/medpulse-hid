#include <Arduino.h>
#include <BLE2902.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <Preferences.h>
#include <string>

#include "USB.h"
#include "USBHIDKeyboard.h"
#include "alt_encoding.h"
#include "karute_gbk_equivalents.h"
#include "lcd_display.h"
#include "maid_anim.h"

namespace {

constexpr char kBleDeviceName[] = "BLE-Typer-S3";
constexpr char kServiceUuid[] = "6e400001-b5a3-f393-e0a9-e50e24dcca9e";
constexpr char kRxCharUuid[] = "6e400002-b5a3-f393-e0a9-e50e24dcca9e";
constexpr char kTxCharUuid[] = "6e400003-b5a3-f393-e0a9-e50e24dcca9e";
constexpr char kPrefsNamespace[] = "ble_typer";
constexpr char kDefaultDisplayName[] = "DEEPSEEK";

constexpr size_t kMaxBufferBytes = 32 * 1024;
constexpr size_t kMaxNameLen = 12;

// BLE Framing Opcodes
constexpr uint8_t kCmdBegin = 0x01;    // [0x01], [0x01, speed(1..3)], or [0x01, speed(1..3), mode(1..2)]
constexpr uint8_t kCmdChunk = 0x02;    // [0x02, utf8_bytes...]
constexpr uint8_t kCmdCommit = 0x03;   // [0x03] start typing buffered text
constexpr uint8_t kCmdStop = 0x04;     // [0x04] abort current typing run
constexpr uint8_t kCmdStatus = 0x05;   // [0x05] request status JSON notify
constexpr uint8_t kCmdSetName = 0x06;  // [0x06, ascii_name...] set & save LCD name
constexpr uint8_t kCmdSetMode = 0x07;  // [0x07, mode(1=GBK, 2=Unicode)] set & save encoding mode

constexpr uint8_t kModeGbk = static_cast<uint8_t>(karute_alt::Mode::GBK);
constexpr uint8_t kModeUnicode = static_cast<uint8_t>(karute_alt::Mode::UNICODE_DECIMAL);

struct SpeedProfile {
  uint16_t keyDownMs;
  uint16_t interKeyMs;
  uint16_t beforeMs;
  uint16_t releaseMs;
  uint16_t afterMs;
};

constexpr SpeedProfile kSpeeds[3] = {
    {8, 8, 12, 10, 14},    // Fast
    {12, 12, 18, 14, 22},  // Normal (default)
    {20, 20, 28, 22, 35},  // Safe
};

USBHIDKeyboard keyboard;
USBHID altTransport;

BLEServer *bleServer = nullptr;
BLECharacteristic *txChar = nullptr;
Preferences prefs;

portMUX_TYPE gMux = portMUX_INITIALIZER_UNLOCKED;

// Shared state protected by gMux
bool gBleConnected = false;
bool gNeedRestartAdv = false;
bool gStartRequested = false;
bool gAbortRequested = false;
bool gStatusRequested = false;
bool gNameUpdated = false;
bool gModeUpdated = false;
bool gReceiving = false;
uint8_t gSpeedIndex = 1;
uint8_t gAltMode = kModeGbk;
uint8_t gJobAltMode = kModeGbk;
uint8_t gPendingMode = kModeGbk;
String gRxBuffer;
char gPendingName[kMaxNameLen + 1] = "";

// Persistent LCD display name & NVS-synced encoding mode
char gDisplayName[kMaxNameLen + 1] = "DEEPSEEK";
uint8_t gSavedAltMode = kModeGbk;

// USB LED state (NumLock detection)
volatile bool gHostLedsKnown = false;
volatile uint8_t gHostLeds = 0;

// Typing job state (owned by loop())
String gPrintText;
bool gIsTyping = false;
size_t gDoneChars = 0;
size_t gTotalChars = 0;
bool gAltReleasePending = false;
uint32_t gLastLcdMs = 0;
uint32_t gLastAnimMs = 0;
uint32_t gLastNotifyMs = 0;
uint8_t gAnimFrame = 0;
LcdStatus gLcd;

void sanitizeName(const char *src, size_t len, char *dst, size_t dstCap) {
  size_t out = 0;
  for (size_t i = 0; i < len && out + 1 < dstCap; ++i) {
    char c = src[i];
    if (c >= 'a' && c <= 'z') c = static_cast<char>(c - 'a' + 'A');
    const bool ok = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') ||
                    c == ' ' || c == '-' || c == '_' || c == '.';
    if (ok) dst[out++] = c;
  }
  while (out > 0 && dst[out - 1] == ' ') --out;
  dst[out] = '\0';
  if (out == 0) {
    strncpy(dst, kDefaultDisplayName, dstCap - 1);
    dst[dstCap - 1] = '\0';
  }
}

void loadDisplayName() {
  if (prefs.begin(kPrefsNamespace, true)) {
    String saved = prefs.getString("name", kDefaultDisplayName);
    prefs.end();
    sanitizeName(saved.c_str(), saved.length(), gDisplayName, sizeof(gDisplayName));
  }
}

void saveDisplayName(const char *name) {
  sanitizeName(name, strlen(name), gDisplayName, sizeof(gDisplayName));
  if (prefs.begin(kPrefsNamespace, false)) {
    prefs.putString("name", gDisplayName);
    prefs.end();
  }
}

bool isValidAltMode(uint8_t mode) {
  return mode == kModeGbk || mode == kModeUnicode;
}

karute_alt::Mode toAltMode(uint8_t mode) {
  return mode == kModeUnicode ? karute_alt::Mode::UNICODE_DECIMAL
                              : karute_alt::Mode::GBK;
}

void loadAltMode() {
  uint8_t saved = kModeGbk;
  if (prefs.begin(kPrefsNamespace, true)) {
    saved = prefs.getUChar("mode", kModeGbk);
    prefs.end();
  }
  if (!isValidAltMode(saved)) saved = kModeGbk;
  gSavedAltMode = saved;
  portENTER_CRITICAL(&gMux);
  gAltMode = saved;
  gJobAltMode = saved;
  portEXIT_CRITICAL(&gMux);
}

void saveAltMode(uint8_t mode) {
  if (!isValidAltMode(mode)) return;
  portENTER_CRITICAL(&gMux);
  gAltMode = mode;
  portEXIT_CRITICAL(&gMux);
  if (mode != gSavedAltMode) {
    if (prefs.begin(kPrefsNamespace, false)) {
      prefs.putUChar("mode", mode);
      prefs.end();
      gSavedAltMode = mode;
    }
  }
}

void sendBleNotify(const char *json) {
  if (!txChar) return;
  bool connected = false;
  portENTER_CRITICAL(&gMux);
  connected = gBleConnected;
  portEXIT_CRITICAL(&gMux);
  if (!connected) return;

  txChar->setValue(reinterpret_cast<uint8_t *>(const_cast<char *>(json)),
                   strlen(json));
  txChar->notify();
}

void notifyStatus(const char *stateName, const char *errMsg = nullptr) {
  char buf[220];
  const int usbOk = altTransport.ready() ? 1 : 0;
  const int numOk = (!gHostLedsKnown || (gHostLeds & LED_NUMLOCK)) ? 1 : 0;
  uint8_t modeVal = kModeGbk;
  portENTER_CRITICAL(&gMux);
  modeVal = gAltMode;
  portEXIT_CRITICAL(&gMux);
  if (errMsg && errMsg[0]) {
    snprintf(buf, sizeof(buf),
             "{\"s\":\"%s\",\"usb\":%d,\"num\":%d,\"done\":%u,\"total\":%u,\"mode\":%u,\"name\":\"%s\",\"msg\":\"%s\"}",
             stateName, usbOk, numOk,
             static_cast<unsigned>(gDoneChars),
             static_cast<unsigned>(gTotalChars),
             static_cast<unsigned>(modeVal), gDisplayName, errMsg);
  } else {
    snprintf(buf, sizeof(buf),
             "{\"s\":\"%s\",\"usb\":%d,\"num\":%d,\"done\":%u,\"total\":%u,\"mode\":%u,\"name\":\"%s\"}",
             stateName, usbOk, numOk,
             static_cast<unsigned>(gDoneChars),
             static_cast<unsigned>(gTotalChars),
             static_cast<unsigned>(modeVal), gDisplayName);
  }
  sendBleNotify(buf);
}

void refreshLcd(bool force = false) {
  const uint32_t now = millis();
  if (!force && (now - gLastLcdMs) < 140) return;
  gLastLcdMs = now;

  bool bleConn = false;
  bool receiving = false;
  size_t rxLen = 0;
  uint8_t altMode = kModeGbk;
  portENTER_CRITICAL(&gMux);
  bleConn = gBleConnected;
  receiving = gReceiving;
  rxLen = gRxBuffer.length();
  altMode = gAltMode;
  portEXIT_CRITICAL(&gMux);

  gLcd.bleConnected = bleConn;
  gLcd.usbReady = altTransport.ready();
  gLcd.numLockOff = gHostLedsKnown && !(gHostLeds & LED_NUMLOCK);
  gLcd.rxBytes = rxLen;
  gLcd.doneChars = gDoneChars;
  gLcd.totalChars = gTotalChars;
  gLcd.animFrame = gAnimFrame;
  gLcd.altMode = altMode;
  strncpy(gLcd.customName, gDisplayName, sizeof(gLcd.customName) - 1);
  gLcd.customName[sizeof(gLcd.customName) - 1] = '\0';
  if (receiving && !gIsTyping) {
    gLcd.mode = LcdMode::RECEIVING;
  }
  lcdRender(gLcd);
}

uint32_t mapGbkEquivalent(uint32_t cp) {
  for (const auto &pair : karute_gbk::equivalents) {
    if (pair[0] == cp) return pair[1];
  }
  return cp;
}

size_t countUtf8Chars(const String &text) {
  size_t idx = 0;
  size_t count = 0;
  const size_t len = text.length();
  while (idx < len) {
    uint32_t cp = 0;
    if (!karute_alt::decode(text.c_str(), len, idx, cp)) {
      ++idx;
      continue;
    }
    if (cp == '\r' && idx < len && text[idx] == '\n') continue;
    ++count;
  }
  return count;
}

bool sendAltReport(uint8_t modifier, uint8_t usage) {
  KeyReport report{};
  report.modifiers = modifier;
  report.keys[0] = usage;
  const bool ok = altTransport.SendReport(HID_REPORT_ID_KEYBOARD,
                                          &report, sizeof(report), 100);
  if (!ok) gAltReleasePending = true;
  else if (modifier == 0 && usage == 0) gAltReleasePending = false;
  return ok;
}

bool typeCodePoint(uint32_t cp, karute_alt::Mode mode, const SpeedProfile &sp) {
  uint16_t value = 0;
  if (!karute_alt::outputCode(mode, cp, value)) {
    if (mode == karute_alt::Mode::GBK) {
      const uint32_t altCp = mapGbkEquivalent(cp);
      if (altCp == cp ||
          !karute_alt::outputCode(karute_alt::Mode::GBK, altCp, value)) {
        return true;
      }
    } else {
      // Non-BMP (> 0xFFFF) or unsupported scalar in UNICODE_DECIMAL: skip safely.
      return true;
    }
  }
  const bool ok = karute_alt::emitTimedCode(
      value, sp.keyDownMs, sp.interKeyMs, sp.beforeMs, sp.releaseMs, sp.afterMs,
      [](uint8_t mod, uint8_t usage) { return sendAltReport(mod, usage); },
      [](uint32_t ms) { delay(ms); });
  if (!ok) {
    sendAltReport(0, 0);
  }
  return ok;
}

class ServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer *server) override {
    portENTER_CRITICAL(&gMux);
    gBleConnected = true;
    gNeedRestartAdv = false;
    portEXIT_CRITICAL(&gMux);
  }

  void onDisconnect(BLEServer *server) override {
    portENTER_CRITICAL(&gMux);
    gBleConnected = false;
    gReceiving = false;
    gNeedRestartAdv = true;
    portEXIT_CRITICAL(&gMux);
  }
};

class RxCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic *characteristic) override {
    const std::string val = characteristic->getValue();
    if (val.empty()) return;

    const uint8_t first = static_cast<uint8_t>(val[0]);
    portENTER_CRITICAL(&gMux);
    if (first == kCmdBegin) {
      gRxBuffer = "";
      gReceiving = true;
      gStartRequested = false;
      gJobAltMode = gAltMode;
      if (val.size() >= 2) {
        const uint8_t lvl = static_cast<uint8_t>(val[1]);
        if (lvl >= 1 && lvl <= 3) gSpeedIndex = lvl - 1;
      }
      if (val.size() >= 3) {
        const uint8_t m = static_cast<uint8_t>(val[2]);
        if (isValidAltMode(m)) {
          gJobAltMode = m;
          if (m != gAltMode) {
            gPendingMode = m;
            gModeUpdated = true;
          }
        }
      }
    } else if (first == kCmdChunk) {
      if (val.size() > 1 &&
          gRxBuffer.length() + (val.size() - 1) <= kMaxBufferBytes) {
        gRxBuffer.concat(val.data() + 1, val.size() - 1);
      }
      gReceiving = true;
    } else if (first == kCmdCommit) {
      gReceiving = false;
      gAbortRequested = false;
      gStartRequested = true;
    } else if (first == kCmdStop) {
      gReceiving = false;
      gStartRequested = false;
      gAbortRequested = true;
    } else if (first == kCmdStatus) {
      gStatusRequested = true;
    } else if (first == kCmdSetName) {
      const size_t n = val.size() > 1 ? min(val.size() - 1, kMaxNameLen) : 0;
      memcpy(gPendingName, val.data() + 1, n);
      gPendingName[n] = '\0';
      gNameUpdated = true;
    } else if (first == kCmdSetMode) {
      if (val.size() >= 2) {
        const uint8_t m = static_cast<uint8_t>(val[1]);
        if (isValidAltMode(m)) {
          gPendingMode = m;
          gModeUpdated = true;
          if (!gReceiving) gJobAltMode = m;
        }
      }
    } else if (first >= 0x20 || first == '\n' || first == '\r' || first == '\t') {
      gRxBuffer = "";
      if (val.size() <= kMaxBufferBytes) {
        gRxBuffer.concat(val.data(), val.size());
      }
      gJobAltMode = gAltMode;
      gReceiving = false;
      gAbortRequested = false;
      gStartRequested = true;
    }
    portEXIT_CRITICAL(&gMux);
  }
};

void runTypingJob() {
  uint8_t speedIdx = 1;
  uint8_t jobModeVal = kModeGbk;
  portENTER_CRITICAL(&gMux);
  gPrintText = gRxBuffer;
  gRxBuffer = "";
  gStartRequested = false;
  gAbortRequested = false;
  speedIdx = gSpeedIndex;
  jobModeVal = gJobAltMode;
  portEXIT_CRITICAL(&gMux);

  const karute_alt::Mode altMode = toAltMode(jobModeVal);

  if (gPrintText.isEmpty()) {
    gLcd.mode = LcdMode::IDLE;
    refreshLcd(true);
    notifyStatus("ready");
    return;
  }

  if (!altTransport.ready() || gAltReleasePending) {
    gLcd.mode = LcdMode::ERROR;
    snprintf(gLcd.message, sizeof(gLcd.message), "USB NOT READY");
    refreshLcd(true);
    notifyStatus("error", "USB键盘未就绪，请检查电脑连接");
    return;
  }

  if (gHostLedsKnown && !(gHostLeds & LED_NUMLOCK)) {
    gLcd.mode = LcdMode::ERROR;
    snprintf(gLcd.message, sizeof(gLcd.message), "NUMLOCK OFF");
    refreshLcd(true);
    notifyStatus("error", "请先开启电脑的 Num Lock 键再发送");
    return;
  }

  const SpeedProfile sp = kSpeeds[speedIdx < 3 ? speedIdx : 1];
  gTotalChars = countUtf8Chars(gPrintText);
  gDoneChars = 0;
  gIsTyping = true;
  gLcd.mode = LcdMode::TYPING;
  refreshLcd(true);
  notifyStatus("typing");

  size_t idx = 0;
  const size_t len = gPrintText.length();
  bool aborted = false;
  bool usbFailed = false;

  while (idx < len) {
    bool stopNow = false;
    portENTER_CRITICAL(&gMux);
    stopNow = gAbortRequested;
    portEXIT_CRITICAL(&gMux);
    if (stopNow) {
      aborted = true;
      break;
    }

    uint32_t cp = 0;
    if (!karute_alt::decode(gPrintText.c_str(), len, idx, cp)) {
      ++idx;
      continue;
    }
    if (cp == '\r' && idx < len && gPrintText[idx] == '\n') {
      continue;
    }

    if (!typeCodePoint(cp, altMode, sp)) {
      usbFailed = true;
      break;
    }

    ++gDoneChars;
    const uint32_t now = millis();
    if (now - gLastAnimMs >= 150) {
      gLastAnimMs = now;
      gAnimFrame = static_cast<uint8_t>((gAnimFrame + 1) % kMaidFrameCount);
      refreshLcd(true);
    }
    if (now - gLastNotifyMs >= 300) {
      gLastNotifyMs = now;
      notifyStatus("typing");
    }
  }

  sendAltReport(0, 0);
  gIsTyping = false;
  gPrintText = "";

  if (usbFailed) {
    gLcd.mode = LcdMode::ERROR;
    snprintf(gLcd.message, sizeof(gLcd.message), "USB SEND FAIL");
    refreshLcd(true);
    notifyStatus("error", "USB发送中断，请检查连接后重试");
  } else if (aborted) {
    gLcd.mode = LcdMode::STOPPED;
    refreshLcd(true);
    notifyStatus("stopped");
  } else {
    gLcd.mode = LcdMode::DONE;
    refreshLcd(true);
    notifyStatus("done");
  }
}

void initBle() {
  BLEDevice::init(kBleDeviceName);
  BLEDevice::setMTU(247);

  bleServer = BLEDevice::createServer();
  bleServer->setCallbacks(new ServerCallbacks());

  BLEService *service = bleServer->createService(kServiceUuid);

  txChar = service->createCharacteristic(
      kTxCharUuid, BLECharacteristic::PROPERTY_NOTIFY);
  txChar->addDescriptor(new BLE2902());

  BLECharacteristic *rxChar = service->createCharacteristic(
      kRxCharUuid,
      BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  rxChar->setCallbacks(new RxCallbacks());

  service->start();

  BLEAdvertising *adv = BLEDevice::getAdvertising();
  adv->addServiceUUID(kServiceUuid);
  adv->setScanResponse(true);
  adv->setMinPreferred(0x06);
  BLEDevice::startAdvertising();
}

}  // namespace

void setup() {
  loadDisplayName();
  loadAltMode();
  lcdInit();
  gLcd.mode = LcdMode::IDLE;
  refreshLcd(true);

  keyboard.onEvent(
      ARDUINO_USB_HID_KEYBOARD_LED_EVENT,
      [](void *, esp_event_base_t, int32_t, void *data) {
        gHostLeds =
            static_cast<arduino_usb_hid_keyboard_event_data_t *>(data)->leds;
        gHostLedsKnown = true;
      });
  keyboard.begin();
  USB.manufacturerName("Open Source");
  USB.productName("ESP32-S3 BLE Text Keyboard");
  USB.serialNumber("S3-BLE-TYPER-01");
  USB.usbClass(0x00);
  USB.usbSubClass(0x00);
  USB.usbProtocol(0x00);
  USB.webUSB(false);
  USB.begin();

  gRxBuffer.reserve(4096);
  initBle();
  refreshLcd(true);
}

void loop() {
  bool restartAdv = false;
  bool shouldStart = false;
  bool statusReq = false;
  bool nameChanged = false;
  bool modeChanged = false;
  uint8_t newMode = kModeGbk;
  char newName[kMaxNameLen + 1] = "";

  portENTER_CRITICAL(&gMux);
  if (gNeedRestartAdv) {
    restartAdv = true;
    gNeedRestartAdv = false;
  }
  shouldStart = gStartRequested;
  if (gStatusRequested) {
    statusReq = true;
    gStatusRequested = false;
  }
  if (gNameUpdated) {
    strncpy(newName, gPendingName, sizeof(newName) - 1);
    newName[sizeof(newName) - 1] = '\0';
    gNameUpdated = false;
    nameChanged = true;
  }
  if (gModeUpdated) {
    newMode = gPendingMode;
    gModeUpdated = false;
    modeChanged = true;
  }
  portEXIT_CRITICAL(&gMux);

  if (restartAdv) {
    delay(200);
    BLEDevice::startAdvertising();
    if (!gIsTyping) {
      gLcd.mode = LcdMode::IDLE;
      refreshLcd(true);
    }
  }

  if (nameChanged) {
    saveDisplayName(newName);
    refreshLcd(true);
    notifyStatus(gIsTyping ? "typing" : "ready");
  }

  if (modeChanged) {
    saveAltMode(newMode);
    refreshLcd(true);
    notifyStatus(gIsTyping ? "typing" : "ready");
  }

  if (statusReq) {
    notifyStatus(gIsTyping ? "typing" : "ready");
  }

  if (shouldStart) {
    runTypingJob();
  }

  // Advance DeepSeek maid animation smoothly (~6.5 fps when idle)
  const uint32_t now = millis();
  if (now - gLastAnimMs >= 150) {
    gLastAnimMs = now;
    gAnimFrame = static_cast<uint8_t>((gAnimFrame + 1) % kMaidFrameCount);
    bool curRecv = false;
    portENTER_CRITICAL(&gMux);
    curRecv = gReceiving;
    portEXIT_CRITICAL(&gMux);
    if (!curRecv && gLcd.mode == LcdMode::RECEIVING) {
      gLcd.mode = LcdMode::IDLE;
    }
    refreshLcd(true);
  }

  delay(20);
}
