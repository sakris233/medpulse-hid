#include "hal/board_profile.h"
#include "hal/display_backend.h"
#include "maid_anim.h"

#include <Arduino.h>
#include <stdio.h>
#include <string.h>
#include "driver/gpio.h"
#include "driver/spi_master.h"

namespace {

// Pocket-Dongle-S3-0.96 (ST7735S 160x80) verified pinout. Defaults live in
// board_profile.h and match v0.5 byte-for-byte; each value is -D overridable.
constexpr int kPinSclk = ST7735_SCLK;
constexpr int kPinMosi = ST7735_MOSI;
constexpr int kPinCs = ST7735_CS;
constexpr int kPinDc = ST7735_DC;
constexpr int kPinRst = ST7735_RST;
constexpr int kPinBl = ST7735_BL;
constexpr int kSpiClockHz = ST7735_SPI_HZ;

constexpr int kLcdW = 160;
constexpr int kLcdH = 80;
constexpr int kXOffset = 1;
constexpr int kYOffset = 26;

constexpr uint16_t bswap16(uint16_t v) {
  return static_cast<uint16_t>((v >> 8) | (v << 8));
}

constexpr uint16_t rgb565(uint8_t r, uint8_t g, uint8_t b) {
  return bswap16(static_cast<uint16_t>(
      ((r & 0xF8u) << 8) | ((g & 0xFCu) << 3) | (b >> 3)));
}

constexpr uint16_t kColorBg = rgb565(0, 0, 0);
constexpr uint16_t kColorHeaderBg = rgb565(0, 0, 0);
constexpr uint16_t kColorWhite = rgb565(255, 255, 255);
constexpr uint16_t kColorGray = rgb565(140, 155, 175);
constexpr uint16_t kColorDarkGray = rgb565(42, 54, 74);
constexpr uint16_t kColorGreen = rgb565(56, 224, 110);
constexpr uint16_t kColorCyan = rgb565(72, 215, 255);
constexpr uint16_t kColorSky = rgb565(96, 175, 255);
constexpr uint16_t kColorYellow = rgb565(255, 210, 64);
constexpr uint16_t kColorOrange = rgb565(255, 140, 48);
constexpr uint16_t kColorRed = rgb565(255, 76, 76);

spi_device_handle_t s_spi = nullptr;
bool s_ready = false;
uint16_t s_fb[kLcdW * kLcdH];

struct Glyph {
  char c;
  uint8_t col[5];
};

static const Glyph kFont[] = {
    {' ', {0x00, 0x00, 0x00, 0x00, 0x00}},
    {'!', {0x00, 0x00, 0x5F, 0x00, 0x00}},
    {'%', {0x23, 0x13, 0x08, 0x64, 0x62}},
    {'-', {0x08, 0x08, 0x08, 0x08, 0x08}},
    {'.', {0x00, 0x60, 0x60, 0x00, 0x00}},
    {'/', {0x20, 0x10, 0x08, 0x04, 0x02}},
    {'_', {0x40, 0x40, 0x40, 0x40, 0x40}},
    {'0', {0x3E, 0x51, 0x49, 0x45, 0x3E}},
    {'1', {0x00, 0x42, 0x7F, 0x40, 0x00}},
    {'2', {0x42, 0x61, 0x51, 0x49, 0x46}},
    {'3', {0x21, 0x41, 0x45, 0x4B, 0x31}},
    {'4', {0x18, 0x14, 0x12, 0x7F, 0x10}},
    {'5', {0x27, 0x45, 0x45, 0x45, 0x39}},
    {'6', {0x3C, 0x4A, 0x49, 0x49, 0x30}},
    {'7', {0x01, 0x71, 0x09, 0x05, 0x03}},
    {'8', {0x36, 0x49, 0x49, 0x49, 0x36}},
    {'9', {0x06, 0x49, 0x49, 0x29, 0x1E}},
    {':', {0x00, 0x36, 0x36, 0x00, 0x00}},
    {'A', {0x7E, 0x11, 0x11, 0x11, 0x7E}},
    {'B', {0x7F, 0x49, 0x49, 0x49, 0x36}},
    {'C', {0x3E, 0x41, 0x41, 0x41, 0x22}},
    {'D', {0x7F, 0x41, 0x41, 0x22, 0x1C}},
    {'E', {0x7F, 0x49, 0x49, 0x49, 0x41}},
    {'F', {0x7F, 0x09, 0x09, 0x09, 0x01}},
    {'G', {0x3E, 0x41, 0x49, 0x49, 0x7A}},
    {'H', {0x7F, 0x08, 0x08, 0x08, 0x7F}},
    {'I', {0x00, 0x41, 0x7F, 0x41, 0x00}},
    {'J', {0x20, 0x40, 0x41, 0x3F, 0x01}},
    {'K', {0x7F, 0x08, 0x14, 0x22, 0x41}},
    {'L', {0x7F, 0x40, 0x40, 0x40, 0x40}},
    {'M', {0x7F, 0x02, 0x0C, 0x02, 0x7F}},
    {'N', {0x7F, 0x04, 0x08, 0x10, 0x7F}},
    {'O', {0x3E, 0x41, 0x41, 0x41, 0x3E}},
    {'P', {0x7F, 0x09, 0x09, 0x09, 0x06}},
    {'Q', {0x3E, 0x41, 0x51, 0x21, 0x5E}},
    {'R', {0x7F, 0x09, 0x19, 0x29, 0x46}},
    {'S', {0x46, 0x49, 0x49, 0x49, 0x31}},
    {'T', {0x01, 0x01, 0x7F, 0x01, 0x01}},
    {'U', {0x3F, 0x40, 0x40, 0x40, 0x3F}},
    {'V', {0x1F, 0x20, 0x40, 0x20, 0x1F}},
    {'W', {0x3F, 0x40, 0x38, 0x40, 0x3F}},
    {'X', {0x63, 0x14, 0x08, 0x14, 0x63}},
    {'Y', {0x07, 0x08, 0x70, 0x08, 0x07}},
    {'Z', {0x61, 0x51, 0x49, 0x45, 0x43}},
};

void lcdCmd(uint8_t cmd) {
  gpio_set_level(static_cast<gpio_num_t>(kPinDc), 0);
  spi_transaction_t t{};
  t.length = 8;
  t.tx_buffer = &cmd;
  spi_device_polling_transmit(s_spi, &t);
}

void lcdData(const uint8_t *data, size_t len) {
  gpio_set_level(static_cast<gpio_num_t>(kPinDc), 1);
  while (len > 0) {
    const size_t chunk = len > 4096 ? 4096 : len;
    spi_transaction_t t{};
    t.length = chunk * 8;
    t.tx_buffer = data;
    spi_device_polling_transmit(s_spi, &t);
    data += chunk;
    len -= chunk;
  }
}

void lcdCmdData(uint8_t cmd, const uint8_t *data, size_t len) {
  lcdCmd(cmd);
  if (len > 0) lcdData(data, len);
}

void lcdFlush() {
  uint8_t caset[4] = {
      static_cast<uint8_t>((0 + kXOffset) >> 8),
      static_cast<uint8_t>(0 + kXOffset),
      static_cast<uint8_t>((kLcdW - 1 + kXOffset) >> 8),
      static_cast<uint8_t>(kLcdW - 1 + kXOffset),
  };
  uint8_t raset[4] = {
      static_cast<uint8_t>((0 + kYOffset) >> 8),
      static_cast<uint8_t>(0 + kYOffset),
      static_cast<uint8_t>((kLcdH - 1 + kYOffset) >> 8),
      static_cast<uint8_t>(kLcdH - 1 + kYOffset),
  };
  lcdCmdData(0x2A, caset, sizeof(caset));
  lcdCmdData(0x2B, raset, sizeof(raset));
  lcdCmd(0x2C);
  lcdData(reinterpret_cast<const uint8_t *>(s_fb), sizeof(s_fb));
}

void fbFill(uint16_t color) {
  for (size_t i = 0; i < kLcdW * kLcdH; ++i) s_fb[i] = color;
}

void fbRect(int x, int y, int w, int h, uint16_t color) {
  for (int dy = 0; dy < h; ++dy) {
    const int py = y + dy;
    if (py < 0 || py >= kLcdH) continue;
    for (int dx = 0; dx < w; ++dx) {
      const int px = x + dx;
      if (px < 0 || px >= kLcdW) continue;
      s_fb[py * kLcdW + px] = color;
    }
  }
}

void fbRectOutline(int x, int y, int w, int h, uint16_t color) {
  fbRect(x, y, w, 1, color);
  fbRect(x, y + h - 1, w, 1, color);
  fbRect(x, y, 1, h, color);
  fbRect(x + w - 1, y, 1, h, color);
}

void fbBlit(int x, int y, int w, int h, const uint16_t *pixels) {
  for (int dy = 0; dy < h; ++dy) {
    const int py = y + dy;
    if (py < 0 || py >= kLcdH) continue;
    memcpy(&s_fb[py * kLcdW + x], &pixels[dy * w], w * sizeof(uint16_t));
  }
}

const uint8_t *glyphFor(char c) {
  if (c >= 'a' && c <= 'z') c = static_cast<char>(c - 'a' + 'A');
  for (const auto &g : kFont) {
    if (g.c == c) return g.col;
  }
  return kFont[0].col;
}

int textWidth(const char *s, int scale) {
  if (!s || !*s) return 0;
  return static_cast<int>(strlen(s)) * 6 * scale - scale;
}

void drawText(int x, int y, const char *s, uint16_t color, int scale) {
  if (!s) return;
  for (const char *p = s; *p; ++p) {
    const uint8_t *g = glyphFor(*p);
    for (int col = 0; col < 5; ++col) {
      const uint8_t bits = g[col];
      for (int row = 0; row < 7; ++row) {
        if (bits & (1u << row)) {
          fbRect(x + col * scale, y + row * scale, scale, scale, color);
        }
      }
    }
    x += 6 * scale;
  }
}

void drawTextCenteredIn(int boxX, int boxW, int y, const char *s,
                        uint16_t color, int scale) {
  const int w = textWidth(s, scale);
  int x = boxX + (boxW - w) / 2;
  if (x < boxX) x = boxX;
  drawText(x, y, s, color, scale);
}

}  // namespace

bool displayInit() {
  if (s_ready) return true;

  gpio_config_t io{};
  io.pin_bit_mask = (1ULL << kPinDc) | (1ULL << kPinRst) | (1ULL << kPinBl);
  io.mode = GPIO_MODE_OUTPUT;
  gpio_config(&io);

  spi_bus_config_t bus{};
  bus.mosi_io_num = kPinMosi;
  bus.miso_io_num = -1;
  bus.sclk_io_num = kPinSclk;
  bus.quadwp_io_num = -1;
  bus.quadhd_io_num = -1;
  bus.max_transfer_sz = 8192;
  esp_err_t err = spi_bus_initialize(SPI2_HOST, &bus, SPI_DMA_CH_AUTO);
  if (err != ESP_OK && err != ESP_ERR_INVALID_STATE) return false;

  spi_device_interface_config_t dev{};
  dev.clock_speed_hz = kSpiClockHz;
  dev.mode = 0;
  dev.spics_io_num = kPinCs;
  dev.queue_size = 1;
  if (spi_bus_add_device(SPI2_HOST, &dev, &s_spi) != ESP_OK) return false;

  gpio_set_level(static_cast<gpio_num_t>(kPinRst), 0);
  delay(20);
  gpio_set_level(static_cast<gpio_num_t>(kPinRst), 1);
  delay(120);

  lcdCmd(0x01);  // SWRESET
  delay(150);
  lcdCmd(0x11);  // SLPOUT
  delay(120);

  static const uint8_t frmctr1[] = {0x01, 0x2C, 0x2D};
  static const uint8_t frmctr3[] = {0x01, 0x2C, 0x2D, 0x01, 0x2C, 0x2D};
  static const uint8_t pwctr1[] = {0xA2, 0x02, 0x84};
  static const uint8_t pwctr2[] = {0xC5};
  static const uint8_t pwctr3[] = {0x0A, 0x00};
  static const uint8_t pwctr4[] = {0x8A, 0x2A};
  static const uint8_t pwctr5[] = {0x8A, 0xEE};
  static const uint8_t vmctr1[] = {0x0E};
  static const uint8_t invctr[] = {0x07};
  static const uint8_t gmctrp1[] = {0x0F, 0x1A, 0x0F, 0x18, 0x2F, 0x28, 0x20, 0x22,
                                    0x1F, 0x1B, 0x23, 0x37, 0x00, 0x07, 0x02, 0x10};
  static const uint8_t gmctrn1[] = {0x0F, 0x1B, 0x0F, 0x17, 0x33, 0x2C, 0x29, 0x2E,
                                    0x30, 0x30, 0x39, 0x3F, 0x00, 0x07, 0x03, 0x10};
  const uint8_t madctl = 0x68;  // Landscape (MV | MX) + BGR
  const uint8_t colmod = 0x05;  // 16-bit RGB565

  lcdCmdData(0xB1, frmctr1, sizeof(frmctr1));
  lcdCmdData(0xB2, frmctr1, sizeof(frmctr1));
  lcdCmdData(0xB3, frmctr3, sizeof(frmctr3));
  lcdCmdData(0xB4, invctr, sizeof(invctr));
  lcdCmdData(0xC0, pwctr1, sizeof(pwctr1));
  lcdCmdData(0xC1, pwctr2, sizeof(pwctr2));
  lcdCmdData(0xC2, pwctr3, sizeof(pwctr3));
  lcdCmdData(0xC3, pwctr4, sizeof(pwctr4));
  lcdCmdData(0xC4, pwctr5, sizeof(pwctr5));
  lcdCmdData(0xC5, vmctr1, sizeof(vmctr1));
  lcdCmdData(0xE0, gmctrp1, sizeof(gmctrp1));
  lcdCmdData(0xE1, gmctrn1, sizeof(gmctrn1));

  lcdCmd(0x21);  // INVON
  lcdCmdData(0x36, &madctl, 1);
  lcdCmdData(0x3A, &colmod, 1);
  lcdCmd(0x13);  // NORON
  delay(10);
  lcdCmd(0x29);  // DISPON
  delay(100);

  gpio_set_level(static_cast<gpio_num_t>(kPinBl), 1);

  fbFill(kColorBg);
  lcdFlush();
  s_ready = true;
  return true;
}

void displayRender(const DisplayStatus &st) {
  if (!s_ready) return;

  fbFill(kColorBg);

  // Top header bar (y = 0..15)
  fbRect(0, 0, kLcdW, 15, kColorHeaderBg);
  fbRect(0, 15, kLcdW, 1, kColorDarkGray);

  fbRect(4, 5, 5, 5, st.bleConnected ? kColorGreen : kColorYellow);
  drawText(12, 4, st.bleConnected ? "BLE:ON" : "BLE:WAIT",
           st.bleConnected ? kColorGreen : kColorYellow, 1);

  // Encoding mode badge centered between BLE and USB indicators
  const bool isUnicode = (st.altMode == 2);
  const char *modeText = isUnicode ? "UNI" : "GBK";
  const uint16_t modeColor = isUnicode ? kColorYellow : kColorSky;
  fbRectOutline(76, 2, 25, 11, isUnicode ? kColorYellow : kColorDarkGray);
  drawText(80, 4, modeText, modeColor, 1);

  const char *usbText = st.usbReady ? "USB:OK" : "USB:--";
  drawText(kLcdW - textWidth(usbText, 1) - 4, 4, usbText,
           st.usbReady ? kColorCyan : kColorRed, 1);

  // Left: DeepSeek blue maid typing 62x62 animated sprite on pure black
  const uint8_t frameIdx = st.animFrame % kMaidFrameCount;
  fbBlit(2, 17, kMaidW, kMaidH, kMaidFrames[frameIdx]);

  // Right panel: x=68..158 (width = 90)
  const int rX = 68;
  const int rW = 90;

  // 1. Custom Name (top of right panel)
  const char *name = st.customName[0] ? st.customName : "DEEPSEEK";
  const int nameScale = (strlen(name) <= 7) ? 2 : 1;
  const int nameY = (nameScale == 2) ? 20 : 24;
  drawTextCenteredIn(rX, rW, nameY, name, kColorCyan, nameScale);
  fbRect(rX + 4, 38, rW - 8, 1, kColorDarkGray);

  // 2. Live Status + Progress Bar
  char statusLine[20] = "";
  char subLine[20] = "";
  uint16_t statusColor = kColorWhite;
  int progressPct = -1;
  uint16_t barColor = kColorGreen;

  if (st.numLockOff && st.mode != DisplayMode::TYPING) {
    snprintf(statusLine, sizeof(statusLine), "NUMLOCK OFF");
    snprintf(subLine, sizeof(subLine), "TURN ON NUM");
    statusColor = kColorRed;
  } else {
    switch (st.mode) {
      case DisplayMode::IDLE:
        snprintf(statusLine, sizeof(statusLine),
                 st.bleConnected ? "READY" : "WAIT BLE");
        snprintf(subLine, sizeof(subLine),
                 st.bleConnected ? "CONNECTED" : "SCAN PHONE");
        statusColor = st.bleConnected ? kColorGreen : kColorYellow;
        break;

      case DisplayMode::RECEIVING:
        snprintf(statusLine, sizeof(statusLine), "RECV DATA");
        snprintf(subLine, sizeof(subLine), "%u BYTES",
                 static_cast<unsigned>(st.rxBytes));
        statusColor = kColorYellow;
        break;

      case DisplayMode::TYPING: {
        const unsigned pct = st.totalChars > 0
                                 ? static_cast<unsigned>((st.doneChars * 100) / st.totalChars)
                                 : 0;
        snprintf(statusLine, sizeof(statusLine), "TYPE %u%%", pct);
        snprintf(subLine, sizeof(subLine), "%u/%u",
                 static_cast<unsigned>(st.doneChars),
                 static_cast<unsigned>(st.totalChars));
        statusColor = kColorGreen;
        progressPct = static_cast<int>(pct);
        barColor = kColorGreen;
        break;
      }

      case DisplayMode::DONE:
        snprintf(statusLine, sizeof(statusLine), "DONE!");
        snprintf(subLine, sizeof(subLine), "%u CHARS",
                 static_cast<unsigned>(st.doneChars));
        statusColor = kColorGreen;
        progressPct = 100;
        barColor = kColorCyan;
        break;

      case DisplayMode::STOPPED:
        snprintf(statusLine, sizeof(statusLine), "STOPPED");
        snprintf(subLine, sizeof(subLine), "%u/%u",
                 static_cast<unsigned>(st.doneChars),
                 static_cast<unsigned>(st.totalChars));
        statusColor = kColorOrange;
        progressPct = st.totalChars > 0
                          ? static_cast<int>((st.doneChars * 100) / st.totalChars)
                          : 0;
        barColor = kColorOrange;
        break;

      case DisplayMode::ERROR:
        snprintf(statusLine, sizeof(statusLine), "ERROR");
        snprintf(subLine, sizeof(subLine), "%s",
                 st.message[0] ? st.message : "CHECK USB");
        statusColor = kColorRed;
        break;
    }
  }

  drawTextCenteredIn(rX, rW, 44, statusLine, statusColor, 1);

  if (progressPct >= 0) {
    drawTextCenteredIn(rX, rW, 55, subLine, kColorGray, 1);
    const int barX = rX + 4;
    const int barY = 66;
    const int barW = rW - 8;
    const int barH = 10;
    fbRect(barX, barY, barW, barH, kColorDarkGray);
    fbRectOutline(barX, barY, barW, barH, kColorGray);
    const int fillW = ((barW - 4) * progressPct) / 100;
    if (fillW > 0) {
      fbRect(barX + 2, barY + 2, fillW, barH - 4, barColor);
    }
  } else {
    drawTextCenteredIn(rX, rW, 60, subLine, kColorGray, 1);
  }

  lcdFlush();
}

uint32_t displayRefreshIntervalMs() {
  return 150;  // Original maid animation cadence (~6.5 fps).
}

uint8_t displayAnimationFrameCount() {
  return kMaidFrameCount;
}
