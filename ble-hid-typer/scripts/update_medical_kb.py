# -*- coding: utf-8 -*-
"""
MedPulse-HID v0.5 Reproducible Offline Chinese Medical KB Updater.

Idempotently merges verified 2023-2026 incremental updates into:
  - ble-hid-typer/android-app/assets/drugdb/drug-index.json
  - ble-hid-typer/android-app/assets/drugdb/drug-detail-00.json.gz .. 19.json.gz
  - ble-hid-typer/android-app/assets/kb/disease_kb.json
  - ble-hid-typer/android-app/assets/kb/fanwen.json
  - ble-hid-typer/android-app/preview_data.js

Usage:
  python ble-hid-typer/scripts/update_medical_kb.py
"""

from __future__ import annotations

import gzip
import io
import json
import os
import sys
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parent.parent
APP_DIR = REPO_ROOT / "ble-hid-typer" / "android-app"
ASSETS_DIR = APP_DIR / "assets"
DRUGDB_DIR = ASSETS_DIR / "drugdb"
KB_DIR = ASSETS_DIR / "kb"
PREVIEW_JS = APP_DIR / "preview_data.js"

# Ensure local sibling modules are importable regardless of cwd
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from drug_updates_v05 import NEW_DRUGS_V05  # noqa: E402
from disease_updates_v05 import (  # noqa: E402
    EXISTING_DISEASE_GUIDELINE_REFRESH,
    NEW_DISEASES_BY_DEPT,
)
from fanwen_v05 import FANWEN_V05  # noqa: E402

V05_DRUG_ID_START = 1200001
SHARD_COUNT = 20
EXPORT_DATE = "2026-12-28"


def dir_size_bytes(path: Path) -> int:
    total = 0
    for root, _dirs, files in os.walk(path):
        for fname in files:
            total += (Path(root) / fname).stat().st_size
    return total


def write_utf8_json(path: Path, data, *, indent=None) -> None:
    if indent is None:
        text = json.dumps(data, ensure_ascii=False, separators=(",", ":"))
    else:
        text = json.dumps(data, ensure_ascii=False, indent=indent)
    path.write_text(text, encoding="utf-8", newline="\n")


def write_deterministic_gz_json(path: Path, data) -> None:
    raw = json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    buf = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", fileobj=buf, compresslevel=9, mtime=0) as gz:
        gz.write(raw)
    path.write_bytes(buf.getvalue())


def update_drugdb() -> tuple[list, dict[int, dict], dict]:
    index_path = DRUGDB_DIR / "drug-index.json"
    orig_index = json.loads(index_path.read_text(encoding="utf-8"))

    # Strip any prior v0.5 entries (id >= V05_DRUG_ID_START) for strict idempotency
    base_index = [row for row in orig_index if int(row[0]) < V05_DRUG_ID_START]
    base_ids = {row[0] for row in base_index}
    base_names = {row[1].strip() for row in base_index}

    # Load all 20 shards and strip prior v0.5 keys
    shards: dict[int, dict] = {}
    for s_idx in range(SHARD_COUNT):
        shard_path = DRUGDB_DIR / f"drug-detail-{s_idx:02d}.json.gz"
        with gzip.open(shard_path, "rt", encoding="utf-8") as f:
            shard_data = json.load(f)
        shards[s_idx] = {k: v for k, v in shard_data.items() if int(k) < V05_DRUG_ID_START}

    next_id = V05_DRUG_ID_START
    added_items = []
    skipped_dups = []

    for item in NEW_DRUGS_V05:
        name = item["name"].strip()
        if name in base_names:
            skipped_dups.append(name)
            continue

        drug_id = str(next_id)
        while drug_id in base_ids:
            next_id += 1
            drug_id = str(next_id)
        next_id += 1

        base_ids.add(drug_id)
        base_names.add(name)

        drug_type = item["type"].strip()
        pinyin = item["pinyin"].strip().lower()
        brief = item["brief"].strip()
        sections = item["sections"]

        # Preserve exact 9-element row schema of drug-index.json
        # OfflineDataRepo.java reads row[0..4] (id, name, type, pinyin, brief)
        type_flag = 1 if drug_type == "中成药" else 0
        row = [drug_id, name, drug_type, pinyin, brief, 0, type_flag, len(sections), 0]
        base_index.append(row)

        shard_idx = abs(int(drug_id)) % SHARD_COUNT
        shards[shard_idx][drug_id] = {
            "n": name,
            "t": drug_type,
            "s": sections,
        }
        added_items.append({"id": drug_id, "n": name, "t": drug_type, "py": pinyin, "brief": brief, "s": sections})

    # Write updated index and only shards that were touched (or all 20 deterministically if needed)
    # Only rewrite shards that actually received new entries to keep git diffs minimal and clean!
    touched_shards = {abs(int(it["id"])) % SHARD_COUNT for it in added_items}
    write_utf8_json(index_path, base_index, indent=None)
    for s_idx in sorted(touched_shards):
        shard_path = DRUGDB_DIR / f"drug-detail-{s_idx:02d}.json.gz"
        write_deterministic_gz_json(shard_path, shards[s_idx])

    stats = {
        "before_drugs": len([r for r in orig_index if int(r[0]) < V05_DRUG_ID_START]),
        "after_drugs": len(base_index),
        "added_drugs": len(added_items),
        "skipped_duplicates": skipped_dups,
        "shards": SHARD_COUNT,
        "touched_shards": sorted(touched_shards),
        "added_items": added_items,
    }
    return base_index, shards, stats


def update_disease_kb() -> tuple[dict, dict]:
    kb_path = KB_DIR / "disease_kb.json"
    dkb = json.loads(kb_path.read_text(encoding="utf-8"))

    # Collect existing disease names per department & globally for idempotency
    before_total = sum(len(dep.get("diseases", [])) for dep in dkb.get("departments", []))
    dept_map = {dep["name"]: dep for dep in dkb.get("departments", [])}

    added_count = 0
    refreshed_count = 0
    added_by_dept: dict[str, list[str]] = {}

    # 1. Refresh guideline notes on key existing diseases
    for dep in dkb.get("departments", []):
        for dis in dep.get("diseases", []):
            wm = dis.get("wm", "").strip()
            if wm in EXISTING_DISEASE_GUIDELINE_REFRESH:
                new_comp = EXISTING_DISEASE_GUIDELINE_REFRESH[wm]
                if dis.get("completeness") != new_comp:
                    dis["completeness"] = new_comp
                    refreshed_count += 1

    # 2. Incrementally add verified 2023-2026 diseases into existing 23 departments
    for dep_name, new_list in NEW_DISEASES_BY_DEPT.items():
        if dep_name not in dept_map:
            raise ValueError(f"Unknown department in NEW_DISEASES_BY_DEPT: {dep_name}")
        dep_obj = dept_map[dep_name]
        existing_wms = {d.get("wm", "").strip() for d in dep_obj.get("diseases", [])}

        for new_dis in new_list:
            wm = new_dis["wm"].strip()
            if wm in existing_wms:
                continue
            dep_obj["diseases"].append(new_dis)
            existing_wms.add(wm)
            added_count += 1
            added_by_dept.setdefault(dep_name, []).append(wm)

        dep_obj["count"] = len(dep_obj["diseases"])

    after_total = sum(len(dep.get("diseases", [])) for dep in dkb.get("departments", []))
    with_orders = sum(
        1 for dep in dkb["departments"] for d in dep["diseases"] if d.get("hasOrders")
    )
    with_path = sum(
        1 for dep in dkb["departments"] for d in dep["diseases"] if d.get("hasPath")
    )
    tcm_names = set()
    syndromes_set = set()
    for dep in dkb["departments"]:
        for d in dep["diseases"]:
            for t in d.get("tcm", []):
                if t.get("name"):
                    tcm_names.add(t["name"])
                for syn in t.get("syndromes", []):
                    if syn:
                        syndromes_set.add(syn)

    meta = dkb.setdefault("meta", {})
    meta["exportedAt"] = EXPORT_DATE
    meta["departments"] = len(dkb["departments"])
    meta["westernDiseases"] = after_total
    meta["tcmDiseases"] = max(meta.get("tcmDiseases", 0), len(tcm_names))
    meta["syndromes"] = max(meta.get("syndromes", 0), len(syndromes_set))
    meta["withOrders"] = with_orders
    meta["withPathway"] = with_path

    write_utf8_json(kb_path, dkb, indent=1)

    stats = {
        "departments": len(dkb["departments"]),
        "before_diseases": before_total,
        "after_diseases": after_total,
        "added_diseases": added_count,
        "refreshed_existing": refreshed_count,
        "added_by_dept": added_by_dept,
    }
    return dkb, stats


def update_fanwen() -> tuple[dict, dict]:
    fw_path = KB_DIR / "fanwen.json"
    write_utf8_json(fw_path, FANWEN_V05, indent=1)
    breakdown = {cat: len(items) for cat, items in FANWEN_V05.items()}
    return FANWEN_V05, {
        "categories": len(FANWEN_V05),
        "total_essays": sum(breakdown.values()),
        "breakdown": breakdown,
    }


def update_preview_data(
    drug_index: list,
    added_drug_items: list[dict],
    dkb: dict,
    fanwen: dict,
) -> dict:
    raw = PREVIEW_JS.read_text(encoding="utf-8")
    prefix = "window.PREVIEW_DATA = "
    if not raw.startswith(prefix):
        raise ValueError("Unexpected preview_data.js format (missing window.PREVIEW_DATA = )")
    old_preview = json.loads(raw[len(prefix):].rstrip(";\r\n "))

    # Keep original baseline preview drugs (id < V05_DRUG_ID_START) + showcase 20 representative v0.5 drugs
    base_preview_drugs = [
        d for d in old_preview.get("drugs", []) if int(d.get("id", "0")) < V05_DRUG_ID_START
    ]
    showcase_names = [
        "盐酸凯普拉生片",
        "依柯胰岛素注射液",
        "玛仕度肽注射液",
        "依柯胰岛素司美格鲁肽注射液",
        "阿夫凯泰片",
        "注射用索特西普",
        "盐酸阿曲生坦片",
        "伊努西单抗注射液",
        "氯苯唑酸软胶囊",
        "康替唑胺片",
        "注射用氨曲南阿维巴坦钠",
        "昂拉地韦片",
        "注射用芦康沙妥珠单抗",
        "注射用泽尼达妥单抗",
        "伊基奥仑赛注射液",
        "艾加莫德α注射液",
        "盐酸伊普可泮胶囊",
        "司普奇拜单抗注射液",
        "多奈单抗注射液",
        "达利雷生片",
    ]
    added_by_name = {it["n"]: it for it in added_drug_items}
    showcase_drugs = [added_by_name[n] for n in showcase_names if n in added_by_name]
    # Fill up to 20 if any name was skipped
    if len(showcase_drugs) < 20:
        seen_ids = {d["id"] for d in showcase_drugs}
        for it in added_drug_items:
            if it["id"] not in seen_ids:
                showcase_drugs.append(it)
                seen_ids.add(it["id"])
            if len(showcase_drugs) >= 20:
                break

    # Build preview diseases: 8 per department (prioritize newly added v0.5 diseases + top classic entries)
    preview_diseases = []
    for dep in dkb["departments"]:
        dep_name = dep["name"]
        dis_list = dep["diseases"]
        new_wms = {d["wm"] for d in NEW_DISEASES_BY_DEPT.get(dep_name, [])}
        prioritized = [d for d in dis_list if d["wm"] in new_wms][:3]
        picked_wms = {d["wm"] for d in prioritized}
        for d in dis_list:
            if d["wm"] not in picked_wms:
                prioritized.append(d)
                picked_wms.add(d["wm"])
            if len(prioritized) >= 8:
                break
        for d in prioritized[:8]:
            tcm_slim = [
                {"name": t.get("name", ""), "syndromes": t.get("syndromes", [])}
                for t in d.get("tcm", [])
            ]
            preview_diseases.append(
                {
                    "dep": dep_name,
                    "wm": d["wm"],
                    "tcm": tcm_slim,
                    "comp": d.get("completeness", ""),
                }
            )

    total_diseases = sum(len(dep["diseases"]) for dep in dkb["departments"])
    new_preview = {
        "totalDrugs": len(drug_index),
        "totalDiseases": total_diseases,
        "fanwen": fanwen,
        "diseases": preview_diseases,
        "drugs": base_preview_drugs + showcase_drugs,
    }
    js_content = prefix + json.dumps(new_preview, ensure_ascii=False) + ";\n"
    PREVIEW_JS.write_text(js_content, encoding="utf-8", newline="\n")
    return {
        "preview_drugs": len(new_preview["drugs"]),
        "preview_diseases": len(new_preview["diseases"]),
        "preview_bytes": PREVIEW_JS.stat().st_size,
    }


def main() -> int:
    before_assets_bytes = dir_size_bytes(ASSETS_DIR)
    print(f"[MedPulse-HID v0.5 KB Updater] Repo root: {REPO_ROOT}")
    print(f"Assets size before: {before_assets_bytes:,} bytes ({before_assets_bytes / (1024 * 1024):.4f} MB)")

    drug_index, _shards, drug_stats = update_drugdb()
    dkb, dis_stats = update_disease_kb()
    fanwen, fw_stats = update_fanwen()
    preview_stats = update_preview_data(drug_index, drug_stats["added_items"], dkb, fanwen)

    after_assets_bytes = dir_size_bytes(ASSETS_DIR)
    delta_bytes = after_assets_bytes - before_assets_bytes

    print("\n=== UPDATE SUMMARY ===")
    print(
        f"Drug DB: {drug_stats['before_drugs']} -> {drug_stats['after_drugs']} "
        f"(+{drug_stats['added_drugs']}), shards={drug_stats['shards']}, "
        f"skipped_dups={len(drug_stats['skipped_duplicates'])}"
    )
    if drug_stats["skipped_duplicates"]:
        print(f"  Skipped duplicate drug names: {drug_stats['skipped_duplicates']}")
    print(
        f"Disease KB: {dis_stats['departments']} depts, "
        f"{dis_stats['before_diseases']} -> {dis_stats['after_diseases']} "
        f"(+{dis_stats['added_diseases']} added, {dis_stats['refreshed_existing']} guideline-refreshed)"
    )
    print(
        f"Fanwen KB: {fw_stats['categories']} categories, "
        f"{fw_stats['total_essays']} essays, breakdown={fw_stats['breakdown']}"
    )
    print(
        f"preview_data.js: drugs={preview_stats['preview_drugs']}, "
        f"diseases={preview_stats['preview_diseases']}, bytes={preview_stats['preview_bytes']:,}"
    )
    print(
        f"Assets size after: {after_assets_bytes:,} bytes ({after_assets_bytes / (1024 * 1024):.4f} MB), "
        f"delta={delta_bytes:+,} bytes ({delta_bytes / (1024 * 1024):+.4f} MB)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
