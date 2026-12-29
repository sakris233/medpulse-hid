#pragma once

#include <stdint.h>
#include <string>

namespace settings_store {

bool loadName(std::string &name);
bool loadMode(uint8_t &mode);
bool saveName(const char *name);
bool saveMode(uint8_t mode);

}  // namespace settings_store
