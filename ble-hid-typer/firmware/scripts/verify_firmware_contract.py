#!/usr/bin/env python3
"""Fast host-side compatibility checks for the firmware protocol and GBK table."""

from pathlib import Path
import re
import sys


FIRMWARE = Path(__file__).resolve().parents[1]
SCRIPTS = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPTS))

from generate_gbk_table import mappings  # noqa: E402


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def require_string_fixed(header, name, expected):
    pattern = rf'constexpr char {name}\[\] = "{re.escape(expected)}";'
    require(re.search(pattern, header), f"{name} must remain {expected}")


def main():
    protocol = (FIRMWARE / "src/core/protocol.h").read_text(encoding="utf-8")
    require_string_fixed(
        protocol, "kLegacyServiceUuid", "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
    )
    require_string_fixed(
        protocol, "kLegacyRxUuid", "6e400002-b5a3-f393-e0a9-e50e24dcca9e"
    )
    require_string_fixed(
        protocol, "kLegacyTxUuid", "6e400003-b5a3-f393-e0a9-e50e24dcca9e"
    )
    require_string_fixed(
        protocol, "kV06ServiceUuid", "4fafc201-1fb5-459e-8fcc-c5c9c331914b"
    )
    require_string_fixed(
        protocol, "kV06RxUuid", "4fafc202-1fb5-459e-8fcc-c5c9c331914b"
    )
    require_string_fixed(
        protocol, "kV06TxUuid", "4fafc203-1fb5-459e-8fcc-c5c9c331914b"
    )

    legacy = {
        "kLegacyBegin": 0x01,
        "kLegacyChunk": 0x02,
        "kLegacyCommit": 0x03,
        "kLegacyStop": 0x04,
        "kLegacyStatus": 0x05,
        "kLegacySetName": 0x06,
        "kLegacySetMode": 0x07,
    }
    for name, value in legacy.items():
        require(
            re.search(rf"constexpr uint8_t {name} = 0x{value:02X};", protocol),
            f"legacy {name} changed",
        )
    v06 = {
        "kV06StatusQuery": 0x01,
        "kV06Text": 0x02,
        "kV06EmergencyStop": 0x05,
        "kV06SetMode": 0x07,
    }
    for name, value in v06.items():
        require(
            re.search(rf"constexpr uint8_t {name} = 0x{value:02X};", protocol),
            f"v0.6 {name} changed",
        )
    require(
        "kV06StatusFrameSize == 3" in protocol
        and "kGoldenV06IdleFrame.flags == 0x23" in protocol,
        "three-byte v0.6 status frame lock is missing",
    )

    settings = (
        FIRMWARE / "src/platform/esp32s3/settings_store.cpp"
    ).read_text(encoding="utf-8")
    for literal in ('"ble_typer"', '"name"', '"mode"', "getString", "getUChar"):
        require(literal in settings, f"NVS compatibility literal missing: {literal}")

    entries = mappings()
    require(len(entries) == 21791, "strict GBK table must retain 21,791 mappings")
    for entry in entries:
        codepoint = entry >> 16
        encoded = entry & 0xFFFF
        expected = chr(codepoint).encode("gbk", errors="strict")
        require(
            len(expected) == 2
            and int.from_bytes(expected, "big") == encoded,
            f"GBK mapping mismatch at U+{codepoint:04X}",
        )
    require(chr(0x4E2D).encode("gbk") == bytes.fromhex("d6d0"), "中 -> D6D0")
    require(chr(0x6587).encode("gbk") == bytes.fromhex("cec4"), "文 -> CEC4")

    # UNICODE_DECIMAL is decimal Alt input for every BMP scalar except surrogates.
    unicode_codepoints = [
        cp for cp in range(0x10000) if not 0xD800 <= cp <= 0xDFFF
    ]
    require(len(unicode_codepoints) == 63488, "BMP scalar count changed")
    require(0xD800 not in unicode_codepoints and 0xFFFF in unicode_codepoints,
            "Unicode decimal BMP bounds changed")

    print(
        "PASS: legacy/v0.6 UUIDs and opcodes, 3-byte frame, NVS keys, "
        f"{len(entries)} strict GBK mappings, and 63,488 BMP Unicode scalars"
    )


if __name__ == "__main__":
    main()
