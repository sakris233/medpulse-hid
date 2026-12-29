#include "hal/board_profile.h"
#include "hal/display_backend.h"

#include <Arduino.h>
#include <Wire.h>
#include <stdio.h>
#include <string.h>

namespace {

constexpr int kOledW = 128;
constexpr int kOledH = 64;
constexpr uint8_t kI2cAddr = static_cast<uint8_t>(SSD1306_I2C_ADDR);
uint8_t s_fb[kOledW * kOledH / 8];
bool s_ready = false;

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
    {':', {0x00, 0x36, 0x36, 0x00, 0x00}},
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

bool sendBytes(uint8_t control, const uint8_t *data, size_t length) {
  Wire.beginTransmission(kI2cAddr);
  Wire.write(control);
  while (length > 0) {
    const size_t chunk = length > 30 ? 30 : length;
    Wire.write(data, chunk);
    data += chunk;
    length -= chunk;
  }
  return Wire.endTransmission() == 0;
}

bool sendCommands(const uint8_t *commands, size_t length) {
  return sendBytes(0x00, commands, length);
}

void setPixel(int x, int y) {
  if (x < 0 || x >= kOledW || y < 0 || y >= kOledH) return;
  s_fb[(y / 8) * kOledW + x] |= static_cast<uint8_t>(1u << (y & 7));
}

void fillRect(int x, int y, int w, int h) {
  for (int dy = 0; dy < h; ++dy) {
    for (int dx = 0; dx < w; ++dx) setPixel(x + dx, y + dy);
  }
}

void outlineRect(int x, int y, int w, int h) {
  fillRect(x, y, w, 1);
  fillRect(x, y + h - 1, w, 1);
  fillRect(x, y, 1, h);
  fillRect(x + w - 1, y, 1, h);
}

const uint8_t *glyphFor(char c) {
  if (c >= 'a' && c <= 'z') c = static_cast<char>(c - 'a' + 'A');
  for (const auto &g : kFont) {
    if (g.c == c) return g.col;
  }
  return kFont[0].col;
}

int textWidth(const char *text) {
  return text ? static_cast<int>(strlen(text)) * 6 - 1 : 0;
}

void drawText(int x, int y, const char *text) {
  if (!text) return;
  for (const char *p = text; *p; ++p) {
    const uint8_t *glyph = glyphFor(*p);
    for (int col = 0; col < 5; ++col) {
      for (int row = 0; row < 7; ++row) {
        if (glyph[col] & (1u << row)) setPixel(x + col, y + row);
      }
    }
    x += 6;
  }
}

void drawCentered(int y, const char *text) {
  int x = (kOledW - textWidth(text)) / 2;
  if (x < 0) x = 0;
  drawText(x, y, text);
}

void flush() {
  for (uint8_t page = 0; page < 8; ++page) {
    const uint8_t address[] = {
        static_cast<uint8_t>(0xB0 + page), 0x00, 0x10,
    };
    sendCommands(address, sizeof(address));
    for (int column = 0; column < kOledW; column += 32) {
      sendBytes(0x40, &s_fb[page * kOledW + column], 32);
    }
  }
}

}  // namespace

bool displayInit() {
  Wire.begin(SSD1306_SDA, SSD1306_SCL, SSD1306_I2C_HZ);
  Wire.beginTransmission(kI2cAddr);
  s_ready = Wire.endTransmission() == 0;
  if (!s_ready) return false;

  static const uint8_t init[] = {
      0xAE, 0xD5, 0x80, 0xA8, 0x3F, 0xD3, 0x00, 0x40,
      0x8D, 0x14, 0x20, 0x00, 0xA1, 0xC8, 0xDA, 0x12,
      0x81, 0xCF, 0xD9, 0xF1, 0xDB, 0x40, 0xA4, 0xA6, 0xAF,
  };
  sendCommands(init, sizeof(init));
  memset(s_fb, 0, sizeof(s_fb));
  flush();
  return true;
}

void displayRender(const DisplayStatus &st) {
  if (!s_ready) return;
  memset(s_fb, 0, sizeof(s_fb));

  drawText(1, 1, st.bleConnected ? "BLE:ON" : "BLE:WAIT");
  const char *usbText = st.usbReady ? "USB:OK" : "USB:--";
  drawText(kOledW - textWidth(usbText) - 1, 1, usbText);

  char modeLine[16];
  snprintf(modeLine, sizeof(modeLine), "MODE %s",
           st.altMode == 2 ? "UNI" : "GBK");
  drawCentered(11, modeLine);

  const char *name = st.customName[0] ? st.customName : "DEEPSEEK";
  drawCentered(21, name);
  fillRect(8, 30, kOledW - 16, 1);

  char statusLine[24] = "";
  char subLine[24] = "";
  int progressPct = -1;

  if (st.numLockOff && st.mode != DisplayMode::TYPING) {
    snprintf(statusLine, sizeof(statusLine), "NUMLOCK OFF");
    snprintf(subLine, sizeof(subLine), "TURN ON NUM");
  } else {
    switch (st.mode) {
      case DisplayMode::IDLE:
        snprintf(statusLine, sizeof(statusLine), "%s",
                 st.bleConnected ? "READY" : "WAIT BLE");
        snprintf(subLine, sizeof(subLine), "%s",
                 st.bleConnected ? "CONNECTED" : "SCAN PHONE");
        break;
      case DisplayMode::RECEIVING:
        snprintf(statusLine, sizeof(statusLine), "RECEIVING");
        snprintf(subLine, sizeof(subLine), "%u BYTES",
                 static_cast<unsigned>(st.rxBytes));
        break;
      case DisplayMode::TYPING: {
        const unsigned pct = st.totalChars > 0
                                 ? static_cast<unsigned>((st.doneChars * 100) /
                                                         st.totalChars)
                                 : 0;
        snprintf(statusLine, sizeof(statusLine), "TYPE %u%%", pct);
        snprintf(subLine, sizeof(subLine), "%u/%u",
                 static_cast<unsigned>(st.doneChars),
                 static_cast<unsigned>(st.totalChars));
        progressPct = static_cast<int>(pct);
        break;
      }
      case DisplayMode::DONE:
        snprintf(statusLine, sizeof(statusLine), "DONE");
        snprintf(subLine, sizeof(subLine), "%u CHARS",
                 static_cast<unsigned>(st.doneChars));
        progressPct = 100;
        break;
      case DisplayMode::STOPPED:
        snprintf(statusLine, sizeof(statusLine), "STOPPED");
        snprintf(subLine, sizeof(subLine), "%u/%u",
                 static_cast<unsigned>(st.doneChars),
                 static_cast<unsigned>(st.totalChars));
        progressPct = st.totalChars > 0
                          ? static_cast<int>((st.doneChars * 100) /
                                             st.totalChars)
                          : 0;
        break;
      case DisplayMode::ERROR:
        snprintf(statusLine, sizeof(statusLine), "ERROR");
        snprintf(subLine, sizeof(subLine), "%s",
                 st.message[0] ? st.message : "CHECK USB");
        break;
    }
  }

  drawCentered(34, statusLine);
  drawCentered(44, subLine);

  if (progressPct >= 0) {
    const int x = 8;
    const int y = 55;
    const int w = kOledW - 16;
    const int h = 8;
    outlineRect(x, y, w, h);
    const int fill = ((w - 4) * progressPct) / 100;
    if (fill > 0) fillRect(x + 2, y + 2, fill, h - 4);
  }
  flush();
}

uint32_t displayRefreshIntervalMs() {
  return 250;
}

uint8_t displayAnimationFrameCount() {
  return 1;
}
