#pragma once

#include <stddef.h>
#include <stdint.h>

enum class LcdMode : uint8_t {
  IDLE,
  RECEIVING,
  TYPING,
  DONE,
  STOPPED,
  ERROR
};

struct LcdStatus {
  bool bleConnected = false;
  bool usbReady = false;
  bool numLockOff = false;
  LcdMode mode = LcdMode::IDLE;
  size_t rxBytes = 0;
  size_t doneChars = 0;
  size_t totalChars = 0;
  uint8_t animFrame = 0;
  uint8_t altMode = 1;  // 1 = GBK, 2 = UNICODE_DECIMAL
  char customName[16] = "DEEPSEEK";
  char message[24] = "";
};

bool lcdInit();
void lcdRender(const LcdStatus &st);
