#pragma once

#include <stddef.h>
#include <stdint.h>

enum class DisplayMode : uint8_t {
  IDLE,
  RECEIVING,
  TYPING,
  DONE,
  STOPPED,
  ERROR
};

// Board-independent state consumed by whichever display/indicator backend is
// selected at compile time. Field names are retained from the v0.5 LCD model.
struct DisplayStatus {
  bool bleConnected = false;
  bool usbReady = false;
  bool numLockOff = false;
  DisplayMode mode = DisplayMode::IDLE;
  size_t rxBytes = 0;
  size_t doneChars = 0;
  size_t totalChars = 0;
  uint8_t animFrame = 0;
  uint8_t altMode = 1;  // 1 = GBK, 2 = UNICODE_DECIMAL
  char customName[16] = "DEEPSEEK";
  char message[24] = "";
};

bool displayInit();
void displayRender(const DisplayStatus &status);

// Optional status-indicator cadence and animation vocabulary supplied by the
// selected backend. ST7735 uses the original eight-frame maid animation.
uint32_t displayRefreshIntervalMs();
uint8_t displayAnimationFrameCount();
