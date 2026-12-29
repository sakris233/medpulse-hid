#include "hal/board_profile.h"
#include "hal/display_backend.h"

#include <Arduino.h>

#if STATUS_RGB_GPIO >= 0
#include "esp32-hal-rgb-led.h"
#endif

namespace {

#if STATUS_RGB_GPIO >= 0
uint32_t s_lastRgb = 0xFFFFFFFFu;

uint8_t applyBrightness(uint8_t value) {
  const uint16_t brightness = STATUS_RGB_BRIGHTNESS;
  const uint16_t limited = brightness > 255 ? 255 : brightness;
  return static_cast<uint8_t>((static_cast<uint16_t>(value) * limited) / 255);
}

void writeRgb(uint8_t red, uint8_t green, uint8_t blue) {
  const uint8_t r = applyBrightness(red);
  const uint8_t g = applyBrightness(green);
  const uint8_t b = applyBrightness(blue);
  const uint32_t packed =
      (static_cast<uint32_t>(r) << 16) |
      (static_cast<uint32_t>(g) << 8) | static_cast<uint32_t>(b);
  if (packed == s_lastRgb) return;
  s_lastRgb = packed;
  neopixelWrite(static_cast<uint8_t>(STATUS_RGB_GPIO), r, g, b);
}
#endif

#if STATUS_LED_GPIO >= 0
void writeLed(bool on) {
  const bool level = STATUS_LED_ACTIVE_HIGH ? on : !on;
  digitalWrite(STATUS_LED_GPIO, level ? HIGH : LOW);
}
#endif

bool indicatorOn(const DisplayStatus &st, bool blink) {
  if (st.mode == DisplayMode::ERROR) return blink;
  if (st.mode == DisplayMode::TYPING) return blink;
  if (st.mode == DisplayMode::RECEIVING) return blink;
  if (st.mode == DisplayMode::DONE) return true;
  if (st.mode == DisplayMode::STOPPED) return blink;
  if (st.mode == DisplayMode::IDLE) {
    return st.bleConnected && st.usbReady ? true : blink;
  }
  return false;
}

}  // namespace

bool displayInit() {
#if STATUS_LED_GPIO >= 0
  pinMode(STATUS_LED_GPIO, OUTPUT);
  writeLed(false);
#endif
#if STATUS_RGB_GPIO >= 0
  writeRgb(0, 0, 0);
#endif
  return true;
}

void displayRender(const DisplayStatus &st) {
  const bool blink = (st.animFrame & 1u) != 0;

#if STATUS_LED_GPIO >= 0
  writeLed(indicatorOn(st, blink));
#endif

#if STATUS_RGB_GPIO >= 0
  uint8_t r = 0, g = 0, b = 0;
  switch (st.mode) {
    case DisplayMode::ERROR:
      if (blink) r = 255;
      break;
    case DisplayMode::TYPING:
    case DisplayMode::RECEIVING:
      if (blink) {
        r = 255;
        g = 170;
      }
      break;
    case DisplayMode::DONE:
      g = 220;
      break;
    case DisplayMode::STOPPED:
      if (blink) {
        r = 255;
        g = 100;
      }
      break;
    case DisplayMode::IDLE:
      if (st.numLockOff) {
        if (blink) r = 255;
      } else if (st.bleConnected && st.usbReady) {
        b = 220;
        g = 80;
      } else if (blink) {
        r = 180;
        g = 130;
      }
      break;
  }
  writeRgb(r, g, b);
#endif
}

uint32_t displayRefreshIntervalMs() {
  return 250;
}

uint8_t displayAnimationFrameCount() {
  return 2;  // Blink phase for LED/WS2812.
}
