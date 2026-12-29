#include "protocol.h"

namespace protocol {
namespace {

DecodedCommand legacy(CommandKind kind, const uint8_t *data, size_t length,
                      size_t payloadOffset = 0) {
  DecodedCommand command;
  command.kind = kind;
  command.data = payloadOffset <= length ? data + payloadOffset : nullptr;
  command.length = payloadOffset <= length ? length - payloadOffset : 0;
  command.arg1 = 0;
  command.arg2 = 0;
  return command;
}

}  // namespace

DecodedCommand decodeLegacy(const uint8_t *data, size_t length) {
  const DecodedCommand empty = {CommandKind::NONE, nullptr, 0, 0, 0};
  if (!data || length == 0) return empty;
  const uint8_t first = data[0];
  switch (first) {
    case kLegacyBegin: {
      DecodedCommand command = legacy(CommandKind::LEGACY_BEGIN, data, length, 1);
      if (length >= 2) command.arg1 = data[1];
      if (length >= 3) command.arg2 = data[2];
      return command;
    }
    case kLegacyChunk:
      return legacy(CommandKind::LEGACY_CHUNK, data, length, 1);
    case kLegacyCommit:
      return legacy(CommandKind::LEGACY_COMMIT, data, length);
    case kLegacyStop:
      return legacy(CommandKind::LEGACY_STOP, data, length);
    case kLegacyStatus:
      return legacy(CommandKind::LEGACY_STATUS, data, length);
    case kLegacySetName:
      return legacy(CommandKind::LEGACY_SET_NAME, data, length, 1);
    case kLegacySetMode: {
      if (length < 2) return empty;
      DecodedCommand command =
          legacy(CommandKind::LEGACY_SET_MODE, data, length, 1);
      command.arg1 = data[1];
      return command;
    }
    default:
      if (first >= 0x20 || first == '\n' || first == '\r' || first == '\t') {
        return legacy(CommandKind::LEGACY_RAW_TEXT, data, length);
      }
      return empty;
  }
}

DecodedCommand decodeV06(const uint8_t *data, size_t length) {
  const DecodedCommand empty = {CommandKind::NONE, nullptr, 0, 0, 0};
  if (!data || length == 0) return empty;
  switch (data[0]) {
    case kV06StatusQuery:
      return legacy(CommandKind::V06_STATUS_QUERY, data, length);
    case kV06Text:
      if (length == 1) {
        return legacy(CommandKind::V06_TEXT_COMMIT, data, length, 1);
      }
      return legacy(CommandKind::V06_TEXT_CHUNK, data, length, 1);
    case kV06EmergencyStop:
      return legacy(CommandKind::V06_STOP, data, length);
    case kV06SetMode: {
      if (length < 2) return {CommandKind::V06_INVALID, nullptr, 0, 0, 0};
      DecodedCommand command =
          legacy(CommandKind::V06_SET_MODE, data, length, 1);
      command.arg1 = data[1];
      return command;
    }
    default:
      return {CommandKind::V06_INVALID, nullptr, 0, 0, 0};
  }
}

}  // namespace protocol
