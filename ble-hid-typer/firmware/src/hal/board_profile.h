#pragma once

// Compile-time board/profile configuration shared by the ESP32-S3 firmware.
// Pin values below are defaults and may be overridden with -DNAME=VALUE.

#if ((defined(BOARD_PROFILE_ST7735) && BOARD_PROFILE_ST7735) + \
     (defined(BOARD_PROFILE_HEADLESS) && BOARD_PROFILE_HEADLESS) + \
     (defined(BOARD_PROFILE_XIAO) && BOARD_PROFILE_XIAO) + \
     (defined(BOARD_PROFILE_OLED) && BOARD_PROFILE_OLED)) != 1
#error "Select exactly one BOARD_PROFILE_* compile-time board profile"
#endif

#if ((defined(DISPLAY_ST7735) && DISPLAY_ST7735) + \
     (defined(DISPLAY_SSD1306) && DISPLAY_SSD1306) + \
     (defined(DISPLAY_NONE) && DISPLAY_NONE)) != 1
#error "Select exactly one DISPLAY_* compile-time backend"
#endif

// ST7735S 160x80 SPI LCD (default Pocket-Dongle-S3-0.96 wiring).
#ifndef ST7735_SCLK
#define ST7735_SCLK 10
#endif
#ifndef ST7735_MOSI
#define ST7735_MOSI 11
#endif
#ifndef ST7735_CS
#define ST7735_CS 12
#endif
#ifndef ST7735_DC
#define ST7735_DC 13
#endif
#ifndef ST7735_RST
#define ST7735_RST 14
#endif
#ifndef ST7735_BL
#define ST7735_BL 21
#endif
#ifndef ST7735_SPI_HZ
#define ST7735_SPI_HZ 40000000
#endif

// Common 0.96-inch 128x64 SSD1306 I2C OLED.
#ifndef SSD1306_SDA
#define SSD1306_SDA 8
#endif
#ifndef SSD1306_SCL
#define SSD1306_SCL 9
#endif
#ifndef SSD1306_I2C_ADDR
#define SSD1306_I2C_ADDR 0x3C
#endif
#ifndef SSD1306_I2C_HZ
#define SSD1306_I2C_HZ 400000
#endif

// Optional headless status indicators. -1 disables the corresponding device.
#ifndef STATUS_LED_GPIO
#define STATUS_LED_GPIO -1
#endif
#ifndef STATUS_LED_ACTIVE_HIGH
#define STATUS_LED_ACTIVE_HIGH 1
#endif
#ifndef STATUS_RGB_GPIO
#define STATUS_RGB_GPIO -1
#endif
#ifndef STATUS_RGB_BRIGHTNESS
#define STATUS_RGB_BRIGHTNESS 24
#endif

#if defined(BOARD_PROFILE_ST7735) && BOARD_PROFILE_ST7735
#ifndef MEDPULSE_BOARD_ID
#define MEDPULSE_BOARD_ID "esp32s3-st7735"
#endif
// Deployed v0.5 Android scans by this exact name fragment.
#ifndef BLE_ADVERTISED_NAME
#define BLE_ADVERTISED_NAME "BLE-Typer-S3"
#endif
#ifndef MEDPULSE_USB_PRODUCT
#define MEDPULSE_USB_PRODUCT "ESP32-S3 BLE Text Keyboard"
#endif
#ifndef MEDPULSE_USB_SERIAL
#define MEDPULSE_USB_SERIAL "S3-BLE-TYPER-01"
#endif
#elif defined(BOARD_PROFILE_HEADLESS) && BOARD_PROFILE_HEADLESS
#ifndef MEDPULSE_BOARD_ID
#define MEDPULSE_BOARD_ID "esp32s3-headless"
#endif
#ifndef BLE_ADVERTISED_NAME
#define BLE_ADVERTISED_NAME "medpulse-HID"
#endif
#ifndef MEDPULSE_USB_PRODUCT
#define MEDPULSE_USB_PRODUCT "MedPulse HID Headless"
#endif
#ifndef MEDPULSE_USB_SERIAL
#define MEDPULSE_USB_SERIAL "MEDPULSE-S3-HL-01"
#endif
#elif defined(BOARD_PROFILE_XIAO) && BOARD_PROFILE_XIAO
#ifndef MEDPULSE_BOARD_ID
#define MEDPULSE_BOARD_ID "esp32s3-xiao"
#endif
#ifndef BLE_ADVERTISED_NAME
#define BLE_ADVERTISED_NAME "medpulse-HID"
#endif
#ifndef MEDPULSE_USB_PRODUCT
#define MEDPULSE_USB_PRODUCT "MedPulse HID XIAO-S3"
#endif
#ifndef MEDPULSE_USB_SERIAL
#define MEDPULSE_USB_SERIAL "MEDPULSE-XIAO-S3-01"
#endif
#elif defined(BOARD_PROFILE_OLED) && BOARD_PROFILE_OLED
#ifndef MEDPULSE_BOARD_ID
#define MEDPULSE_BOARD_ID "esp32s3-oled"
#endif
#ifndef BLE_ADVERTISED_NAME
#define BLE_ADVERTISED_NAME "medpulse-HID"
#endif
#ifndef MEDPULSE_USB_PRODUCT
#define MEDPULSE_USB_PRODUCT "MedPulse HID OLED-S3"
#endif
#ifndef MEDPULSE_USB_SERIAL
#define MEDPULSE_USB_SERIAL "MEDPULSE-OLED-S3-01"
#endif
#endif

#ifndef MEDPULSE_FIRMWARE_VERSION
#define MEDPULSE_FIRMWARE_VERSION "0.6.0"
#endif

static_assert(sizeof(BLE_ADVERTISED_NAME) - 1 <= 29,
              "BLE advertised name must fit a 31-byte scan response");
