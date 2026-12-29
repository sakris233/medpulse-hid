#pragma once

// Source-compatible v0.5 names retained for sketches/tools that included the
// original header. Implementations now live behind the shared display HAL.
#include "hal/display_backend.h"

using LcdMode = DisplayMode;
using LcdStatus = DisplayStatus;

inline bool lcdInit() { return displayInit(); }
inline void lcdRender(const LcdStatus &status) { displayRender(status); }
