<div align="center">

English | [简体中文](./README.zh-CN.md)

# medpulse～HID

**MedPulse-HID**

![Version](https://img.shields.io/badge/Version-v0.7-2563EB?style=flat-square)
![Platform](https://img.shields.io/badge/Platform-Android_8.0%2B_%C2%B7_ESP32--S3-0D9488?style=flat-square)
![Hospital PC](https://img.shields.io/badge/Hospital_PC-Zero_Software_Setup-16A34A?style=flat-square)
![Privacy](https://img.shields.io/badge/Data-Local_First-4F46E5?style=flat-square)

<p>
  <img src="./ble-hid-typer/android-app/res/drawable/ic_icon_preview_formal.png" width="96" alt="MedPulse-HID Clinical Formal Icon" />
</p>

**Speak your ward notes or snap lab sheets on your phone → AI drafts a structured clinical note → a tiny USB dongle plugged into the hospital PC types it straight into the hospital system for you.**

No software to install on the hospital computer. No hospital intranet connection needed. It works just like an **invisible USB keyboard** wired to your phone.

</div>

```mermaid
flowchart LR
    A["Speak or Snap Lab Sheets on Phone"] --> B["AI Drafts Clinical Note"]
    B --> C["Tap Yellow Highlights to Confirm"]
    C --> D["Bluetooth to Tiny USB Dongle"]
    D --> E["Auto-Types into Hospital PC"]
```

---

## Quick Start

### Option A: One-Step Setup with an AI Agent (Recommended)

Already using **Antigravity**, **Claude Code**, **Cursor**, **Codex**, or another AI coding agent? Copy and paste the prompt below—your agent will walk you through picking your board, flashing the firmware, and getting the `v0.7` Android app ready.

```text
Please help me set up MedPulse-HID v0.7 (https://github.com/sakris233/medpulse-hid.git) end-to-end:
1. Clone the repository and read README.md along with ble-hid-typer/firmware/BOARDS.md first.
2. Ask me which ESP32-S3 mini board I bought before choosing a firmware build environment.
3. Automatically prepare the firmware build tools, compile the matching firmware, and flash it to my board. When my board needs to enter BOOT download mode, pause and guide me step-by-step.
4. Help me either download the latest v0.7 Android APK from GitHub Releases or build and sign the APK locally if I prefer building from source.
5. Once both the phone app and dongle are ready, remind me to open Settings in the app and paste one AI model API Key (such as DeepSeek) so I can start using it immediately.
```

### Option B: Zero-Code 3-Step Setup

1. **Install the Android App**: Download the latest `medpulse～HID v0.7` APK from **[GitHub Releases](https://github.com/sakris233/medpulse-hid/releases)** and install it on your phone (**Android 8.0+**).
2. **Prepare a Tiny ESP32-S3 Board**: Pick any affordable compatible ESP32-S3 board below (~$2–18), plug it into your personal computer, and flash its firmware once (see the board picker and flashing guide below).
3. **Add One API Key & Plug In**: Paste a single AI API Key in the app's **Settings** (DeepSeek works out of the box with one key for voice dictation, lab-sheet photo reading, and note drafting), plug the tiny board into the hospital computer's USB port, connect over Bluetooth from your phone, and start typing!

---

## What's New in v0.7

- **20 Full-Cycle Inpatient Note Templates**: Organized into 5 clear clinical groups covering the entire inpatient stay—admission and initial progress notes, daily progress and three-tier ward rounds, consultations, critical-value and resuscitation/CPR records, invasive procedures, blood transfusion (pre-transfusion assessment, transfusion record, and post-transfusion efficacy evaluation), surgical and interventional perioperative notes, plus discharge and mortality review discussions.
- **Documentation Deadline & Quality-Control Reminders**: Tracks 2025 general clinical documentation standards automatically—reminding you of 8-hour initial progress notes, 24-hour admission/operative/discharge deadlines, 3-day / 2-day / 1-day daily note intervals, and high-frequency audit checkpoints so nothing slips past quality review.
- **Dynamic Per-Note Recording Prompt Cards**: Shows the must-ask and must-record clinical items tailored to whichever note type you are currently dictating, letting you check off points live while recording so key history or exam details are never missed.
- **One-Take Unified Ward-Round Recording**: No need to switch patients between beds—record an entire ward round in one continuous audio take, let the app automatically segment and match each part by bed number or patient name, review bed-by-bed, and batch-save directly into every patient's daily progress note.
- **Built-In Chinese & English Bilingual Interface**: Switch cleanly inside the app between Chinese and English menus, bilingual clinical note templates, and bilingual yellow-highlighted verification markers (`{{VERIFY:...}}`)—never fabricating missing clinical facts!

---

## Which Mini Board Should I Buy?

Every board below has been **compiled and verified** in our multi-board firmware matrix. Plug it into a Windows hospital computer and it is recognized immediately as a standard driver-free USB keyboard.

| Common Board / Look | Best For | Soldering Needed? | Approx. Price | Firmware Env |
| --- | --- | --- | --- | --- |
| **Pocket-Dongle-S3-0.96** (USB stick with built-in 0.96" color screen) | Doctors who want live typing progress, custom device name, and status screen feedback out of the box | **No** (ready to use) | ~$10–18 | `esp32s3-st7735` *(default)* |
| **ESP32-S3-Zero / SuperMini / DevKitC-1** (bare mini board, no screen) | Best bang-for-buck, ultra-simple plug-and-go without needing a screen | **No** (zero wiring) | ~$2–6 | `esp32s3-headless` |
| **Seeed Studio XIAO ESP32S3** (thumb-sized 8 MB board, no screen) | Fans of tiny, polished keychain-sized hardware | **No** (for basic use) | ~$8–13 | `esp32s3-xiao` |
| **Generic ESP32-S3 + 0.96" B&W OLED** (board + tiny black-and-white screen) | Budget-friendly DIYers who still want a clear status screen | **No** (with pre-soldered pins, just 4 jumper wires) | ~$5–10 | `esp32s3-oled` |

> **Compatibility & Future Boards**:
> - The legacy environment name `dongle_s3_ble` is kept as an exact alias for `esp32s3-st7735` (all 5 environments are verified in [BOARDS.md](./ble-hid-typer/firmware/BOARDS.md)).
> - The firmware cleanly separates core typing logic from board-specific hardware code. Other chips with Bluetooth and native USB keyboard capability (such as Raspberry Pi Pico W or nRF52840) are **not** in the verified matrix yet, but can be added cleanly later—community PRs are warmly welcome!

---

## Daily Ward Workflow

### 3 Simple Steps on Rounds

1. **Create a Chart, Speak, or Snap Lab Sheets**
   - Pick from **20 full-cycle inpatient templates** and follow the live **per-note recording prompt card** while speaking—checking off must-ask items as you go. Even long recordings are split automatically, transcribed, and labeled by **Doctor** vs. **Patient** voice.
   - Rounding on a whole bay? Use **One-Take Unified Ward-Round Recording** to capture everyone in one continuous take, auto-split by bed number or name, confirm bed-by-bed, and batch-write each patient's daily progress note.
   - Snap crisp, high-resolution photos of lab reports, imaging summaries, or outside hospital records for instant text extraction. During new admission, a quick spoken intro can auto-fill bed number, name, sex, age, admission number, and initial diagnosis right into the form.
2. **Tap Yellow Highlights to Confirm**
   - Missing details or standard clinical phrasing suggested by AI are flagged with **yellow-highlighted verification markers (`{{VERIFY:...}}`)**—never fabricating missing clinical facts!
   - Tap individual yellow items to approve or edit, or tap **Confirm All** after reading through. A built-in guard checks before typing so unverified yellow text never gets sent by accident.
3. **One Tap to Type into the Hospital PC**
   - Send the **entire note in one click**, or use **Box-by-Box Typing** for hospital systems with separate input boxes: tap section by section, or turn on **3-second auto-advance** so you simply click the next box while the dongle types in order. Section headers (such as the `Chief Complaint` section label) are stripped automatically so they do not overwrite the box's built-in title.
   - Toggle in one tap between **Hospital System Mode** and **Word / Win11 Notepad Mode**—no more garbled characters!
   - Quick tip: keep **Num Lock** turned on on the Windows PC (the dongle watches it and alerts you if it is off).

### Thoughtful Extras & Local Privacy

- **Patient Data Stays on Your Phone**: Apart from the clinical text, voice clips, or lab photos you explicitly send to your chosen AI model for drafting, all patient charts, drafts, and templates stay strictly on your phone—no cloud sync and no third-party server.
- **14-Day Auto-Cleanup & Safe Local Backup**: Discharged patients and their drafts are automatically cleared **14 days** after discharge (recall a patient before then to restore). You can also export/import local JSON backups—and your **API Key is never exported**.
- **Practical Privacy Masking**: Patient name, bed number, and admission number are kept intact so charts never get mixed up; an optional privacy toggle masks 11-digit mobile numbers and 18-digit ID numbers before outbound AI requests.
- **Built-In Offline Medical Library**: Search **20,031 drugs**, **1,178 common diseases across 23 departments**, and **30 inpatient sample notes** offline in milliseconds (public open data sources are listed in [DATA_SOURCES.md](./ble-hid-typer/android-app/assets/DATA_SOURCES.md)), plus full create/edit/delete support for your own custom templates.

---

## Advanced & Custom Deployment

Everything technical is folded neatly below—expand only what you need.

<details>
<summary><strong>1. Manually Build & Flash Any Board Firmware (PlatformIO)</strong></summary>

Verified firmware environments live in [ble-hid-typer/firmware/platformio.ini](./ble-hid-typer/firmware/platformio.ini) (`PlatformIO 6.2.0`, `espressif32@6.12.0`). Full wiring tables, dual BLE protocol specs (legacy v0.5 NUS + v0.6 service), and GBK/Unicode encoding details are documented in [ble-hid-typer/firmware/BOARDS.md](./ble-hid-typer/firmware/BOARDS.md).

```powershell
cd ble-hid-typer/firmware

# Build & flash default color-screen dongle (esp32s3-st7735)
pio run -e esp32s3-st7735 --target upload

# Or flash another verified board environment:
# esp32s3-headless | esp32s3-xiao | esp32s3-oled | dongle_s3_ble
pio run -e esp32s3-headless --target upload --upload-port COM5
```

**Entering BOOT Download Mode**: At runtime, the firmware disables USB CDC/MSC/DFU (`-DARDUINO_USB_CDC_ON_BOOT=0`) so hospital PCs see strictly a standard driver-free USB HID keyboard. Before re-flashing:
1. Unplug the ESP32-S3 board from USB.
2. Press and hold the **`BOOT`** button.
3. Plug it back into your computer and release **`BOOT`** after 2–3 seconds.
4. Confirm a download COM port appears, then run the `pio run ... --target upload` command above.

**Optional Pin & Status LED Macros**: Override ST7735 SPI pins, SSD1306 I2C OLED pins (`SSD1306_SDA=8`, `SSD1306_SCL=9`, `SSD1306_I2C_ADDR=0x3C`), single-color LED (`STATUS_LED_GPIO`), or WS2812 RGB LED (`STATUS_RGB_GPIO`) via `-D` build flags. See [BOARDS.md](./ble-hid-typer/firmware/BOARDS.md) for all defaults and examples.

</details>

<details>
<summary><strong>2. Build Signed Android APK from Source & Run Pure-Java Unit Tests</strong></summary>

The Android app uses a zero-Gradle, zero-AndroidX native toolchain (`minSdk 26` / `targetSdk 34`, `android:allowBackup="false"` in [AndroidManifest.xml](./ble-hid-typer/android-app/AndroidManifest.xml)).

**Run Pure-Java Automated Tests (JDK 11+ only, no Android SDK required)**:

```powershell
powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/test_runner.ps1
```

**Build & Sign the APK Locally** (requires JDK 11+ and a minimal Android SDK at `ble-hid-typer/.android-sdk/` with `platforms/android-34/android.jar` and `build-tools/35.0.0/` containing `aapt2`, `d8`, `zipalign`, and `apksigner`):

```powershell
powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/build_apk.ps1
```

If `ble-hid-typer/android-app/debug.keystore` does not exist, [build_apk.ps1](./ble-hid-typer/android-app/build_apk.ps1) generates a local debug keystore automatically and outputs the signed APK to `ble-hid-typer/BLE-Typer-S3.apk`. See [test_runner.ps1](./ble-hid-typer/android-app/test_runner.ps1) for test runner details.

</details>

<details>
<summary><strong>3. Try the Full Interface on Desktop (No Phone Needed)</strong></summary>

Open [ble-hid-typer/android-app/preview.html](./ble-hid-typer/android-app/preview.html) directly in any modern browser to explore the 4-tab clinical interface, theme accents, yellow-mark confirmation flow, offline medical library preview, and synchronized 0.96" dongle screen simulator—no Android phone or compilation required.

</details>

<details>
<summary><strong>4. Switch AI Model Providers or Connect a Self-Hosted Local Model</strong></summary>

Open **Settings** in the phone app to switch between built-in presets or configure your own endpoint:
- **DeepSeek Official** *(default)*: One API key handles voice transcription (`/v1/tools/asr`), photo recognition (`/v1/tools/ocr`), and clinical note drafting (`/v1/chat/completions`).
- **SiliconFlow**: OpenAI-compatible chat, audio transcription, and vision models.
- **Zhipu AI (GLM)**: Built-in preset for GLM models.
- **Alibaba Cloud DashScope (Qwen)**: Built-in preset for Qwen models.
- **Custom OpenAI-Compatible Endpoint**: Point directly to any private gateway, hospital-approved proxy, or self-hosted model server (such as vLLM or Ollama).

</details>

<details>
<summary><strong>5. Repository Structure & Technical References</strong></summary>

```text
medpulse-hid/
├── README.md                                        # English documentation (this file)
├── README.zh-CN.md                                  # Simplified Chinese documentation
└── ble-hid-typer/
    ├── PROJECT_HANDOFF.md                           # Hardware bring-up notes & protocol reference
    ├── firmware/                                    # Multi-board ESP32-S3 PlatformIO firmware
    │   ├── BOARDS.md                                # Verified board matrix, pins & BLE protocols
    │   ├── platformio.ini                           # 5 verified environments (4 profiles + 1 alias)
    │   ├── scripts/                                 # GBK table generator & firmware contract checks
    │   └── src/                                     # core/, display/, hal/, platform/esp32s3/
    ├── android-app/                                 # Zero-Gradle native Android app
    │   ├── AndroidManifest.xml                      # Permissions & allowBackup="false"
    │   ├── build_apk.ps1                            # Native signed APK build script
    │   ├── test_runner.ps1                          # Zero-SDK pure-Java unit test runner
    │   ├── preview.html                             # 1:1 interactive desktop UI preview
    │   ├── assets/
    │   │   ├── DATA_SOURCES.md                      # Public data sources & compliance record
    │   │   ├── drugdb/                              # 20,031 drugs (index + 20 .json.gz shards)
    │   │   └── kb/                                  # 23 depts / 1,178 diseases & 30 sample notes
    │   ├── res/                                     # App icons, strings & styles
    │   ├── src/                                     # Java sources (ai, ble, media, model, store, ui)
    │   └── tests/                                   # Pure-Java unit test suites
    ├── scripts/                                     # Reproducible offline KB update & check scripts
    ├── assets/                                      # Icon sources & LCD sprite animation frames
    └── miniprogram/                                 # Legacy WeChat Mini Program prototype
```

**Key Technical Docs**:
- [ble-hid-typer/firmware/BOARDS.md](./ble-hid-typer/firmware/BOARDS.md) — Verified ESP32-S3 board matrix, wiring macros, and BLE/USB HID contract
- [ble-hid-typer/PROJECT_HANDOFF.md](./ble-hid-typer/PROJECT_HANDOFF.md) — Project architecture, bring-up history, and handoff notes
- [ble-hid-typer/android-app/assets/DATA_SOURCES.md](./ble-hid-typer/android-app/assets/DATA_SOURCES.md) — Offline medical knowledge base public data sources and compliance notes

**Repository License Status**: No standalone `LICENSE` file is currently present in the repository root. Public-domain and open-source attributions for the bundled offline medical datasets are documented in [DATA_SOURCES.md](./ble-hid-typer/android-app/assets/DATA_SOURCES.md).

</details>

---

## Safety & Clinical Disclaimer

MedPulse-HID (`medpulse～HID`) is strictly an **auxiliary clinical documentation drafting and USB keyboard input tool**. It is **not** a medical device and does **not** provide medical diagnosis, clinical judgment, or treatment advice. AI-drafted notes, voice transcripts, and photo text extractions may contain omissions, inaccuracies, or hallucinations. **All clinical content—especially yellow-highlighted verification markers (`{{VERIFY:...}}`) awaiting confirmation—must be reviewed, verified, and confirmed item-by-item by a licensed clinician before formal entry into any hospital HIS/EMR system or use in patient care.**
