#include "hal/board_hal.h"

#include <Arduino.h>
#if !defined(ARDUINO_ARCH_ESP32) || !defined(CONFIG_IDF_TARGET_ESP32S3)
#error "The ESP32-S3 HAL adapter must be built for an ESP32-S3 target"
#endif

#include "USB.h"
#include "USBHIDKeyboard.h"
#include "hal/board_profile.h"

namespace {

USBHIDKeyboard keyboard;
USBHID altTransport;

volatile bool gHostLedsKnown = false;
volatile uint8_t gHostLeds = 0;

}  // namespace

namespace board_hal {

bool init() {
  keyboard.onEvent(
      ARDUINO_USB_HID_KEYBOARD_LED_EVENT,
      [](void *, esp_event_base_t, int32_t, void *data) {
        gHostLeds =
            static_cast<arduino_usb_hid_keyboard_event_data_t *>(data)->leds;
        gHostLedsKnown = true;
      });
  keyboard.begin();
  USB.manufacturerName("Open Source");
  USB.productName(MEDPULSE_USB_PRODUCT);
  USB.serialNumber(MEDPULSE_USB_SERIAL);
  USB.usbClass(0x00);
  USB.usbSubClass(0x00);
  USB.usbProtocol(0x00);
  USB.webUSB(false);
  USB.begin();
  return true;
}

bool usbReady() {
  return altTransport.ready();
}

bool sendKey(uint8_t modifier, uint8_t usage) {
  KeyReport report{};
  report.modifiers = modifier;
  report.keys[0] = usage;
  return altTransport.SendReport(HID_REPORT_ID_KEYBOARD, &report,
                                 sizeof(report), 100);
}

HostLedState hostLedState() {
  HostLedState state;
  state.known = gHostLedsKnown;
  state.numLockOn = (gHostLeds & LED_NUMLOCK) != 0;
  return state;
}

}  // namespace board_hal
