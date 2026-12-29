#pragma once

#include <stddef.h>
#include <stdint.h>

namespace protocol {

// Deployed v0.5 Nordic UART contract. These exact strings/bytes are locked by
// compile-time assertions at the end of this header.
constexpr char kLegacyServiceUuid[] = "6e400001-b5a3-f393-e0a9-e50e24dcca9e";
constexpr char kLegacyRxUuid[] = "6e400002-b5a3-f393-e0a9-e50e24dcca9e";
constexpr char kLegacyTxUuid[] = "6e400003-b5a3-f393-e0a9-e50e24dcca9e";

constexpr uint8_t kLegacyBegin = 0x01;
constexpr uint8_t kLegacyChunk = 0x02;
constexpr uint8_t kLegacyCommit = 0x03;
constexpr uint8_t kLegacyStop = 0x04;
constexpr uint8_t kLegacyStatus = 0x05;
constexpr uint8_t kLegacySetName = 0x06;
constexpr uint8_t kLegacySetMode = 0x07;

// Additive v0.6 primary service. Dedicated RX/TX characteristics prevent the
// new command map from changing any deployed NUS characteristic semantics.
constexpr char kV06ServiceUuid[] = "4fafc201-1fb5-459e-8fcc-c5c9c331914b";
constexpr char kV06RxUuid[] = "4fafc202-1fb5-459e-8fcc-c5c9c331914b";
constexpr char kV06TxUuid[] = "4fafc203-1fb5-459e-8fcc-c5c9c331914b";

constexpr uint8_t kV06StatusQuery = 0x01;
constexpr uint8_t kV06Text = 0x02;       // [0x02,text] start/append; [0x02] commits
constexpr uint8_t kV06EmergencyStop = 0x05;
constexpr uint8_t kV06SetMode = 0x07;

constexpr uint8_t kV06StatusTag = 0x01;
constexpr size_t kV06StatusFrameSize = 3;

// Byte 1 of the v0.6 3-byte status response. Bits 6..7 are reserved and zero.
constexpr uint8_t kV06FlagUsbReady = 0x01;
constexpr uint8_t kV06FlagNumLockOk = 0x02;
constexpr uint8_t kV06FlagTyping = 0x04;
constexpr uint8_t kV06FlagError = 0x08;
constexpr uint8_t kV06FlagReceiving = 0x10;
constexpr uint8_t kV06FlagBleConnected = 0x20;
constexpr uint8_t kV06FlagReservedMask = 0xC0;

struct V06StatusFrame {
  uint8_t tag;
  uint8_t flags;
  uint8_t mode;
};

constexpr V06StatusFrame makeV06StatusFrame(bool usbReady, bool numLockOk,
                                            bool typing, bool error,
                                            bool receiving, bool bleConnected,
                                            uint8_t mode) {
  return V06StatusFrame{
      kV06StatusTag,
      static_cast<uint8_t>((usbReady ? kV06FlagUsbReady : 0) |
                           (numLockOk ? kV06FlagNumLockOk : 0) |
                           (typing ? kV06FlagTyping : 0) |
                           (error ? kV06FlagError : 0) |
                           (receiving ? kV06FlagReceiving : 0) |
                           (bleConnected ? kV06FlagBleConnected : 0)),
      mode};
}

enum class CommandKind : uint8_t {
  NONE,
  LEGACY_BEGIN,
  LEGACY_CHUNK,
  LEGACY_COMMIT,
  LEGACY_STOP,
  LEGACY_STATUS,
  LEGACY_SET_NAME,
  LEGACY_SET_MODE,
  LEGACY_RAW_TEXT,
  V06_STATUS_QUERY,
  V06_TEXT_CHUNK,
  V06_TEXT_COMMIT,
  V06_STOP,
  V06_SET_MODE,
  V06_INVALID
};

struct DecodedCommand {
  CommandKind kind;
  const uint8_t *data;
  size_t length;
  uint8_t arg1;
  uint8_t arg2;
};

// Pure, board-independent frame decoders. The caller owns the input buffer for
// the duration of the call; returned data pointers refer into that buffer.
DecodedCommand decodeLegacy(const uint8_t *data, size_t length);
DecodedCommand decodeV06(const uint8_t *data, size_t length);

constexpr bool sameText(const char *left, const char *right) {
  return (*left == *right) &&
         (*left == '\0' || sameText(left + 1, right + 1));
}

// Compile-time protocol compatibility locks.
static_assert(sameText(kLegacyServiceUuid,
                       "6e400001-b5a3-f393-e0a9-e50e24dcca9e"),
              "v0.5 NUS service UUID changed");
static_assert(sameText(kLegacyRxUuid,
                       "6e400002-b5a3-f393-e0a9-e50e24dcca9e"),
              "v0.5 RX characteristic UUID changed");
static_assert(sameText(kLegacyTxUuid,
                       "6e400003-b5a3-f393-e0a9-e50e24dcca9e"),
              "v0.5 TX characteristic UUID changed");
static_assert(sameText(kV06ServiceUuid,
                       "4fafc201-1fb5-459e-8fcc-c5c9c331914b"),
              "v0.6 primary service UUID changed");
static_assert(kLegacyBegin == 0x01 && kLegacyChunk == 0x02 &&
                  kLegacyCommit == 0x03 && kLegacyStop == 0x04 &&
                  kLegacyStatus == 0x05 && kLegacySetName == 0x06 &&
                  kLegacySetMode == 0x07,
              "deployed v0.5 opcode map changed");
static_assert(kV06StatusQuery == 0x01 && kV06Text == 0x02 &&
                  kV06EmergencyStop == 0x05 && kV06SetMode == 0x07,
              "v0.6 opcode map changed");
static_assert(kV06StatusFrameSize == 3 && sizeof(V06StatusFrame) == 3,
              "v0.6 status frame must remain exactly three bytes");
static_assert((kV06FlagUsbReady | kV06FlagNumLockOk | kV06FlagTyping |
               kV06FlagError | kV06FlagReceiving | kV06FlagBleConnected |
               kV06FlagReservedMask) == 0xFF,
              "v0.6 status flag bits must be explicit and non-overlapping");

// Golden frame: connected GBK device with USB ready, NumLock on, otherwise idle.
constexpr V06StatusFrame kGoldenV06IdleFrame =
    makeV06StatusFrame(true, true, false, false, false, true, 1);
static_assert(kGoldenV06IdleFrame.tag == 0x01 &&
                  kGoldenV06IdleFrame.flags == 0x23 &&
                  kGoldenV06IdleFrame.mode == 0x01,
              "v0.6 golden status frame changed");

}  // namespace protocol
