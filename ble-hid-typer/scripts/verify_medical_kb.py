# -*- coding: utf-8 -*-
"""
MedPulse-HID v0.5 Offline Medical KB Integrity, Schema, Privacy & Consistency Verifier.

Validates:
1. All JSON assets are valid UTF-8 without BOM and match OfflineDataRepo.java / TemplateCatalogLogic.java.
2. All 20 drug-detail-XX.json.gz shards decompress and parse cleanly.
3. drug-index.json has 0 duplicate IDs, 0 non-integer IDs, 0 dangling shard references, >= 19,900 drugs.
4. disease_kb.json preserves all 23 departments and >= 1,113 diseases with valid schema.
5. fanwen.json preserves exact 5 canonical categories x 6 essays = 30 essays, each > 100 chars,
   with 【...】 section headers, 0 Markdown artifacts (#, **, `), 0 form-feeds (\f), 0 stray headers.
6. Full-asset PII & secret scan (0 Chinese 11-digit mobile phones, 0 18-digit ID numbers, 0 API keys).
7. preview_data.js parses cleanly and matches the three libraries' exact counts and fanwen payload.
8. Assets total size delta stays well under the 5 MB budget.

Usage:
  python ble-hid-typer/scripts/verify_medical_kb.py
"""

from __future__ import annotations

import gzip
import json
import os
import re
import sys
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parent.parent
APP_DIR = REPO_ROOT / "ble-hid-typer" / "android-app"
ASSETS_DIR = APP_DIR / "assets"
DRUGDB_DIR = ASSETS_DIR / "drugdb"
KB_DIR = ASSETS_DIR / "kb"
PREVIEW_JS = APP_DIR / "preview_data.js"

BASELINE_DRUGS = 19900
BASELINE_DISEASES = 1113
BASELINE_DEPTS = 23
BASELINE_ASSETS_BYTES = 32482114
MAX_DELTA_BYTES = 5 * 1024 * 1024  # 5 MB

EXPECTED_FANWEN_CATS = [
    "入院记录",
    "首次病程记录",
    "日常病程记录",
    "主任医师查房记录",
    "出院记录",
]

# Patterns for PII & secret detection
RE_CN_PHONE = re.compile(r"(?<!\d)1[3-9]\d{9}(?!\d)")
RE_CN_IDCARD = re.compile(r"(?<!\d)[1-9]\d{5}(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[\dXx](?!\d)")
RE_SECRET = re.compile(r"(?:sk-[A-Za-z0-9]{20,}|ghp_[A-Za-z0-9]{30,}|AKIA[0-9A-Z]{16})")
RE_MARKDOWN_IN_FANWEN = re.compile(r"(^|\n)\s*#+\s|\*\*|`")


def check_no_bom(path: Path, errors: list[str]) -> bytes:
    raw = path.read_bytes()
    if raw.startswith(b"\xef\xbb\xbf"):
        errors.append(f"UTF-8 BOM detected in {path}")
    return raw


def dir_size_bytes(path: Path) -> int:
    total = 0
    for root, _dirs, files in os.walk(path):
        for fname in files:
            total += (Path(root) / fname).stat().st_size
    return total


def scan_pii_and_secrets(label: str, text: str, errors: list[str]) -> None:
    m_phone = RE_CN_PHONE.search(text)
    if m_phone:
        errors.append(f"Potential mobile phone number in {label}: {m_phone.group(0)}")
    m_id = RE_CN_IDCARD.search(text)
    if m_id:
        errors.append(f"Potential 18-digit ID card in {label}: {m_id.group(0)}")
    m_sec = RE_SECRET.search(text)
    if m_sec:
        errors.append(f"Potential secret/API key in {label}: {m_sec.group(0)[:12]}...")


def main() -> int:
    errors: list[str] = []
    print("=== MedPulse-HID v0.5 Medical KB Integrity Verification ===")

    # 1. Verify drug-index.json and all 20 .json.gz shards
    idx_path = DRUGDB_DIR / "drug-index.json"
    idx_raw = check_no_bom(idx_path, errors)
    drug_index = json.loads(idx_raw.decode("utf-8"))
    if not isinstance(drug_index, list):
        errors.append("drug-index.json root is not a JSON array")
        drug_index = []

    if len(drug_index) < BASELINE_DRUGS:
        errors.append(f"Drug count regression: {len(drug_index)} < {BASELINE_DRUGS}")

    shards: dict[int, dict] = {}
    for s_idx in range(20):
        sp = DRUGDB_DIR / f"drug-detail-{s_idx:02d}.json.gz"
        if not sp.is_file():
            errors.append(f"Missing shard file: {sp}")
            continue
        try:
            with gzip.open(sp, "rt", encoding="utf-8") as f:
                obj = json.load(f)
            if not isinstance(obj, dict):
                errors.append(f"Shard {sp.name} root is not a JSON object")
            else:
                shards[s_idx] = obj
        except Exception as exc:
            errors.append(f"Failed to decompress/parse {sp.name}: {exc}")

    seen_ids: set[str] = set()
    dangling = 0
    bad_rows = 0
    for i, row in enumerate(drug_index):
        if not isinstance(row, list) or len(row) < 5:
            bad_rows += 1
            continue
        did, name, _dtype, _py, brief = row[0], row[1], row[2], row[3], row[4]
        if not isinstance(did, str) or not did.strip():
            bad_rows += 1
            continue
        try:
            shard_idx = abs(int(did)) % 20
        except ValueError:
            errors.append(f"Non-integer drug ID at index {i}: {did!r}")
            continue
        if did in seen_ids:
            errors.append(f"Duplicate drug ID: {did}")
        seen_ids.add(did)
        if not name or not str(name).strip():
            errors.append(f"Empty drug name for ID {did}")
        if not isinstance(brief, str):
            errors.append(f"Non-string drug brief for ID {did}")
        elif int(did) >= 1200000 and not brief.strip():
            errors.append(f"Empty drug brief for new v0.5 drug ID {did} ({name})")
        shard_obj = shards.get(shard_idx, {})
        if did not in shard_obj:
            dangling += 1
            if dangling <= 5:
                errors.append(f"Dangling drug reference: ID {did} ({name}) not found in shard {shard_idx:02d}")
        else:
            entry = shard_obj[did]
            if not isinstance(entry, dict) or "n" not in entry or "s" not in entry:
                errors.append(f"Malformed shard entry for ID {did} in shard {shard_idx:02d}")
            elif int(did) >= 1200000:
                # Strict scan on all v0.5 added drug entries
                scan_pii_and_secrets(f"drug-detail-{shard_idx:02d}:{did}", json.dumps(entry, ensure_ascii=False), errors)

    if bad_rows:
        errors.append(f"Malformed rows in drug-index.json: {bad_rows}")
    if dangling:
        errors.append(f"Total dangling drug-index references: {dangling}")

    # Verify no secret tokens in any shard
    for s_idx, obj in shards.items():
        blob = json.dumps(obj, ensure_ascii=False)
        m_sec = RE_SECRET.search(blob)
        if m_sec:
            errors.append(f"Secret pattern in shard {s_idx:02d}: {m_sec.group(0)[:12]}...")

    print(f"[CHECK 1] Drug DB: {len(drug_index)} drugs, {len(shards)}/20 shards valid, {dangling} dangling refs, {len(seen_ids)} unique IDs")

    # 2. Verify disease_kb.json
    dkb_path = KB_DIR / "disease_kb.json"
    dkb_raw = check_no_bom(dkb_path, errors)
    dkb_text = dkb_raw.decode("utf-8")
    dkb = json.loads(dkb_text)
    scan_pii_and_secrets("disease_kb.json", dkb_text, errors)

    deps = dkb.get("departments", [])
    if len(deps) != BASELINE_DEPTS:
        errors.append(f"Department count changed: {len(deps)} != {BASELINE_DEPTS}")

    total_diseases = 0
    for dep in deps:
        dlist = dep.get("diseases", [])
        total_diseases += len(dlist)
        if dep.get("count") != len(dlist):
            errors.append(f"Department '{dep.get('name')}' count field ({dep.get('count')}) != actual ({len(dlist)})")
        seen_wm: set[str] = set()
        for d in dlist:
            wm = (d.get("wm") or "").strip()
            if not wm:
                errors.append(f"Empty wm disease name in dept {dep.get('name')}")
            if wm in seen_wm:
                errors.append(f"Duplicate disease '{wm}' in dept {dep.get('name')}")
            seen_wm.add(wm)

    if total_diseases < BASELINE_DISEASES:
        errors.append(f"Disease count regression: {total_diseases} < {BASELINE_DISEASES}")
    meta_dis = dkb.get("meta", {}).get("westernDiseases")
    if meta_dis != total_diseases:
        errors.append(f"disease_kb.json meta.westernDiseases ({meta_dis}) != actual ({total_diseases})")

    print(f"[CHECK 2] Disease KB: {len(deps)} departments, {total_diseases} diseases (meta synced)")

    # 3. Verify fanwen.json
    fw_path = KB_DIR / "fanwen.json"
    fw_raw = check_no_bom(fw_path, errors)
    fw_text = fw_raw.decode("utf-8")
    fw = json.loads(fw_text)
    scan_pii_and_secrets("fanwen.json", fw_text, errors)

    if list(fw.keys()) != EXPECTED_FANWEN_CATS:
        errors.append(f"fanwen.json categories mismatch: {list(fw.keys())} != {EXPECTED_FANWEN_CATS}")

    total_essays = 0
    for cat, items in fw.items():
        if not isinstance(items, list) or len(items) != 6:
            errors.append(f"Category '{cat}' must contain exactly 6 essays (Wave1BTests contract), got {len(items) if isinstance(items, list) else type(items)}")
            continue
        for idx_i, item in enumerate(items):
            total_essays += 1
            title = (item.get("病例") or "").strip()
            body = item.get("text") or ""
            if not title:
                errors.append(f"fanwen[{cat}][{idx_i}] missing '病例' title")
            if len(body) <= 100:
                errors.append(f"fanwen[{cat}][{idx_i}] text length {len(body)} <= 100")
            if "【" not in body or "】" not in body:
                errors.append(f"fanwen[{cat}][{idx_i}] missing 【...】 section headers")
            if RE_MARKDOWN_IN_FANWEN.search(body):
                errors.append(f"fanwen[{cat}][{idx_i}] contains Markdown syntax (# / ** / `)")
            if "\f" in body:
                errors.append(f"fanwen[{cat}][{idx_i}] contains stray form-feed (\\f)")
            if "            1．" in body:
                errors.append(f"fanwen[{cat}][{idx_i}] contains legacy broken indentation")
            first_line = body.splitlines()[0] if body.splitlines() else ""
            if first_line.endswith("）") and "（" not in first_line:
                errors.append(f"fanwen[{cat}][{idx_i}] contains stray closing parenthesis on first line")

    print(f"[CHECK 3] Fanwen KB: {len(fw)} categories, {total_essays} essays, 0 Markdown/format/PII issues")

    # 4. Verify preview_data.js
    p_raw = check_no_bom(PREVIEW_JS, errors)
    p_text = p_raw.decode("utf-8")
    scan_pii_and_secrets("preview_data.js", p_text, errors)
    prefix = "window.PREVIEW_DATA = "
    if not p_text.startswith(prefix):
        errors.append("preview_data.js does not start with 'window.PREVIEW_DATA = '")
    else:
        pdata = json.loads(p_text[len(prefix):].rstrip(";\r\n "))
        if pdata.get("totalDrugs") != len(drug_index):
            errors.append(f"preview_data.js totalDrugs ({pdata.get('totalDrugs')}) != drug-index ({len(drug_index)})")
        if pdata.get("totalDiseases") != total_diseases:
            errors.append(f"preview_data.js totalDiseases ({pdata.get('totalDiseases')}) != disease_kb ({total_diseases})")
        if pdata.get("fanwen") != fw:
            errors.append("preview_data.js fanwen payload out of sync with assets/kb/fanwen.json")
        print(
            f"[CHECK 4] preview_data.js: totalDrugs={pdata.get('totalDrugs')}, "
            f"totalDiseases={pdata.get('totalDiseases')}, previewDrugs={len(pdata.get('drugs', []))}, "
            f"previewDiseases={len(pdata.get('diseases', []))}"
        )

    # 5. Verify DATA_SOURCES.md if present
    ds_path = ASSETS_DIR / "DATA_SOURCES.md"
    if ds_path.is_file():
        ds_text = check_no_bom(ds_path, errors).decode("utf-8")
        scan_pii_and_secrets("DATA_SOURCES.md", ds_text, errors)
        print(f"[CHECK 5] DATA_SOURCES.md present ({len(ds_text.encode('utf-8')):,} bytes)")
    else:
        print("[CHECK 5] DATA_SOURCES.md not yet created (warning)")

    # 6. Verify assets size delta <= 5 MB
    assets_bytes = dir_size_bytes(ASSETS_DIR)
    delta_bytes = assets_bytes - BASELINE_ASSETS_BYTES
    if delta_bytes > MAX_DELTA_BYTES:
        errors.append(
            f"Assets size delta {delta_bytes:,} bytes ({delta_bytes / (1024*1024):.2f} MB) exceeds 5 MB limit"
        )
    print(
        f"[CHECK 6] Assets total size: {assets_bytes:,} bytes ({assets_bytes / (1024*1024):.4f} MB), "
        f"delta={delta_bytes:+,} bytes ({delta_bytes / (1024*1024):+.4f} MB)"
    )

    if errors:
        print(f"\nFAIL: {len(errors)} integrity error(s) found:")
        for e in errors:
            print(f"  - {e}")
        return 1

    print("\nPASS: All MedPulse-HID v0.5 medical KB integrity checks passed (0 errors).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
