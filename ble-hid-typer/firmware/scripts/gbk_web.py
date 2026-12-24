"""Embed browser GBK checks derived from the same strict codec as the firmware.

Only formatting equivalents are converted. Do not simplify/traditionalize Han
text or flatten superscripts, mathematical symbols, units or emoji to guesses.
"""
from functools import lru_cache
from pathlib import Path
import json
import unicodedata

ROOT = Path(__file__).resolve().parents[1]
MARKER = "/* GBK_COMPAT_HELPER */"


def supported(character):
    cp = ord(character)
    if cp < 0x20 or 0x7f <= cp <= 0x9f:
        return character in "\r\n\t\b"
    try:
        character.encode("gbk", errors="strict")
        return True
    except UnicodeEncodeError:
        return False


@lru_cache(maxsize=1)
def gbk_data():
    ranges = []
    for cp in range(0x10000):
        if not supported(chr(cp)):
            continue
        if ranges and cp == ranges[-1][1] + 1:
            ranges[-1][1] = cp
        else:
            ranges.append([cp, cp])
    replacements = {}
    # Single-character canonical equivalents and punctuation presentation
    # forms only. Compatibility ideographs normalize to the same Han character.
    for start, end in ((0x80, 0x10000), (0x2f800, 0x2fa20)):
        for cp in range(start, end):
            char = chr(cp)
            if supported(char):
                continue
            replacement = unicodedata.normalize("NFC", char)
            if unicodedata.category(char).startswith("P") or (
                    0xf900 <= cp <= 0xfaff or 0x2f800 <= cp <= 0x2fa1f):
                replacement = unicodedata.normalize("NFKC", char)
            if len(replacement) == 1 and replacement != char and supported(replacement):
                replacements[cp] = replacement
            if unicodedata.category(char) == "Zs":
                replacements[cp] = " "
    for cp in (0x2028, 0x2029):
        replacements[cp] = "\n"
    for cp, char in {0x2011: "-", 0x2012: "-", 0x2022: "·",
                     0x2043: "-", 0x2212: "-"}.items():
        if not supported(chr(cp)):
            replacements[cp] = char
    return ranges, replacements


@lru_cache(maxsize=1)
def browser_script():
    ranges, replacements = gbk_data()
    source = (ROOT / "web_shared/gbk.js").read_text("utf-8")
    table = ("const gbkRanges = " + json.dumps(ranges, separators=(",", ":")) + ";\n"
             "const gbkEquivalents = " + json.dumps(replacements, ensure_ascii=True,
                                                    separators=(",", ":")) + ";")
    return source.replace("/* GBK_TABLES */", table)


def expand_html(source):
    if MARKER not in source:
        return source
    editor = (ROOT / "web_shared/gbk_editor.js").read_text("utf-8")
    return source.replace(MARKER, browser_script() + "\n" + editor)


if __name__ == "__main__":
    import sys
    if len(sys.argv) > 1:
        print(expand_html(Path(sys.argv[1]).read_text("utf-8")), end="")
    else:
        print(browser_script(), end="")
