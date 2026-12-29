#include "hal/display_backend.h"
#include "hal/board_profile.h"

// Exactly one backend implementation is preprocessed into this translation
// unit. Unselected display drivers are neither compiled nor linked.
#if defined(DISPLAY_ST7735) && DISPLAY_ST7735
#include "display/st7735_backend.inc"
#elif defined(DISPLAY_SSD1306) && DISPLAY_SSD1306
#include "display/ssd1306_backend.inc"
#elif defined(DISPLAY_NONE) && DISPLAY_NONE
#include "display/none_backend.inc"
#else
#error "No display backend selected"
#endif
