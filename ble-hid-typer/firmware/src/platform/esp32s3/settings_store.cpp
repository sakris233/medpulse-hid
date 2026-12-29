#include "hal/settings_store.h"

#include <Arduino.h>
#include <Preferences.h>

namespace settings_store {
namespace {

// Deployed v0.5 NVS contract: namespace and both keys remain byte-for-byte
// identical so upgrading firmware keeps the saved name and encoding mode.
constexpr char kPrefsNamespace[] = "ble_typer";
constexpr char kNameKey[] = "name";
constexpr char kModeKey[] = "mode";

}  // namespace

bool loadName(std::string &name) {
  Preferences prefs;
  if (!prefs.begin(kPrefsNamespace, true)) return false;
  const String saved = prefs.getString(kNameKey, name.c_str());
  prefs.end();
  name.assign(saved.c_str(), saved.length());
  return true;
}

bool loadMode(uint8_t &mode) {
  Preferences prefs;
  if (!prefs.begin(kPrefsNamespace, true)) return false;
  mode = prefs.getUChar(kModeKey, mode);
  prefs.end();
  return true;
}

bool saveName(const char *name) {
  Preferences prefs;
  if (!prefs.begin(kPrefsNamespace, false)) return false;
  prefs.putString(kNameKey, name);
  prefs.end();
  return true;
}

bool saveMode(uint8_t mode) {
  Preferences prefs;
  if (!prefs.begin(kPrefsNamespace, false)) return false;
  prefs.putUChar(kModeKey, mode);
  prefs.end();
  return true;
}

}  // namespace settings_store
