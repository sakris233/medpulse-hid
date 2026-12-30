<div align="center">

[简体中文](./README.md) | English

# MedPulse-HID

**Air-Gapped Clinical Voice AI Note Assistant & Driverless USB HID Keyboard**

![Version](https://img.shields.io/badge/Version-v0.8-2563EB?style=flat-square)
![Platform](https://img.shields.io/badge/Platform-Android_8.0%2B_%C2%B7_ESP32--S3-0D9488?style=flat-square)
![Hospital PC](https://img.shields.io/badge/Hospital_PC-Zero_Software_Setup-16A34A?style=flat-square)
![Privacy](https://img.shields.io/badge/Data-Local_First-4F46E5?style=flat-square)

<p>
  <img src="./ble-hid-typer/android-app/res/drawable/ic_icon_preview_formal.png" width="96" alt="MedPulse-HID Clinical Formal Icon" />
</p>

**Speak your ward notes or snap lab sheets on your phone -> AI drafts a structured clinical note -> a tiny USB dongle plugged into the hospital PC types it straight into the hospital system for you.**

MedPulse-HID installs no software on the hospital computer, connects to no hospital network, and requires neither internet access nor extra drivers on that computer. It only draws power over USB and types as a standard USB HID keyboard, just like an **invisible USB keyboard** paired with your phone.

<p>
  <img src="./docs/assets/architecture-en.gif" width="920" alt="MedPulse-HID Air-Gapped System Architecture and Workflow Animation" />
</p>

</div>

---

## Quick Start

### Option A: One-Step Setup with an AI Agent (Recommended)

Already using **Antigravity**, **Claude Code**, **Cursor**, **Codex**, or another AI coding agent? Copy and paste the prompt below - your agent will walk you through picking your board, flashing the firmware, and getting the `v0.8` Android app ready.

```text
Please help me set up MedPulse-HID v0.8 (https://github.com/sakris233/medpulse-hid.git) end-to-end:
1. Clone the repository and read README.en.md along with ble-hid-typer/firmware/BOARDS.md first.
2. Ask me which ESP32-S3 mini board I bought and whether it already has working v0.4+ color-screen firmware; if so, keep that firmware and do not reflash it.
3. For a new board or one that needs an update, prepare the firmware build tools, compile the matching firmware, and flash it. When my board needs to enter BOOT download mode, pause and guide me step-by-step.
4. Help me either download `MedPulse-HID.apk` for v0.8 from GitHub Releases or build and sign the APK locally if I prefer building from source.
5. Once both the phone app and dongle are ready, remind me to open Settings in the app and paste one AI model API Key (such as DeepSeek) so I can start using it immediately.
```

### Option B: Zero-Code 3-Step Setup

1. **Install the Android App**: Download `MedPulse-HID.apk` (MedPulse-HID v0.8) from **[GitHub Releases](https://github.com/sakris233/medpulse-hid/releases)** and install it on your phone (**Android 8.0+**).
2. **Prepare a Tiny ESP32-S3 Board**: Pick an affordable compatible ESP32-S3 board below (~$2-18) and flash a new board once from your personal computer. Later Android app upgrades normally do not require reflashing.
3. **Add One API Key & Plug In**: Paste a single AI API Key in the app's **Settings** (DeepSeek works out of the box with one key for voice dictation, lab-sheet photo reading, and note drafting), plug the tiny board into the hospital computer's USB port, connect over Bluetooth from your phone, and start typing!

> **Release and In-Place Upgrade**: The current Android release is **v0.8**, with `versionName` `0.8.0`, `versionCode` `8`, and Release asset filename `MedPulse-HID.apk`. The application ID remains `com.bletyper.app`. Existing default ST7735S color-screen boards already running v0.4+ firmware can install the new APK over the old app and upgrade without another serial flash; choose an environment from the matrix below for new or other boards.

---

## What's New in v0.8 & Core Clinical Capabilities

### Highlights in v0.8

- **Compact 2-Column View for 30+ Beds**: Organizes beds in a dense two-column grid with status filters and instant search by bed, name, admission ID, or diagnosis. Star patients to pin your own beds at the top; the document page adds a sticky patient switcher and two-column drawer for faster ward rounds.
- **Per-Patient Deadline Reminders**: The home screen groups red-line veto items and amber quality-control items into red/amber counters for each patient; tap a patient to open that patient's task list. Red items include the 8-hour initial progress note, 24-hour admission/operative/discharge notes, 6-hour resuscitation record, 8-hour invasive-procedure record, and preoperative discussion. Amber items include daily progress every 24 hours for critical, 48 for serious, or 72 for stable patients; first senior rounds at 12 hours for type D or 48 hours otherwise; 48-hour history confirmation; a 30-day stage summary; and the 24-48 hour transfusion outcome review.
- **Clinical Note Time and Backfill Checks**: Choose a minute-precision clinical note time (`YYYY-MM-DD HH:mm`) before drafting. Non-blocking validation surfaces future-time or clinical-order warnings, a backfill reminder, and informational late-entry notices. After confirmation and archiving, the chosen clinical timestamp drives per-patient reminders and progress intervals, so saving later does not postpone the documentation deadline.
- **Minimal Single-Key Settings and Bilingual UI**: Settings defaults to the official DeepSeek preset, where one API Key can call ASR, OCR, and note generation. Menus, clinical templates, and verification markers switch between English and Chinese, with both localized marker forms recognized.
- **Text-Only Minimal Icon Switcher**: The default launcher icon is a minimal clinical design. Settings offers a plain-text launcher icon switcher that does not affect saved local drafts.

### Built-In Clinical Foundation

- **20 Full-Cycle Inpatient Note Templates**: Covers admission notes, initial progress notes, daily progress and three-tier ward rounds, consultations, critical-value and resuscitation/CPR notes, invasive procedures, blood transfusion workflows, perioperative surgical notes, plus discharge and mortality discussions.
- **Dynamic Per-Note Recording Prompt Cards**: Shows must-ask and must-record clinical points tailored to the active note type so you can check items off live while dictating.
- **One-Take Unified Ward-Round Recording**: Record a whole patient group in one take, then match transcript sections against the active inpatient roster by bed or name. Only unique matches enter per-bed review; ambiguous or unmatched sections stay in a manual assignment area. After confirmation, the app appends each entry to that patient's daily-progress draft.
- **Built-In Chinese & English Bilingual Interface**: Switch between English and Chinese menus and clinical templates. Missing, inferred, or completed clinical details are flagged with yellow verification markers (`{{VERIFY:...}}`) for item-by-item clinician review.

---

## Which Mini Board Should I Buy?

The **four hardware types below map to four unique PlatformIO environments**, plus one identical compatibility alias: **five environments in total**. All have been **compiled and verified** in the multi-board firmware matrix. Plug the board into a Windows hospital computer and it is recognized immediately as a standard driver-free USB keyboard.

| Common Board / Look | Best For | Soldering Needed? | Approx. Price | PlatformIO Env | BLE Advertised Name |
| --- | --- | --- | --- | --- | --- |
| **Pocket-Dongle-S3-0.96** (USB stick with built-in 0.96" color screen) | Doctors who want live typing progress, custom device name, and status screen feedback out of the box | **No** (ready to use) | ~$10-18 | `esp32s3-st7735` *(default)* | `BLE-Typer-S3` |
| **ESP32-S3-Zero / SuperMini / DevKitC-1** (4 MB-class bare mini board, no screen) | Best bang-for-buck, ultra-simple plug-and-go without needing a screen | **No** (zero wiring) | ~$2-6 | `esp32s3-headless` | `MedPulse-HID` |
| **Seeed Studio XIAO ESP32S3** (8 MB thumb-sized board, no screen) | Fans of tiny, polished keychain-sized hardware | **No** (for basic use) | ~$8-13 | `esp32s3-xiao` | `MedPulse-HID` |
| **Generic ESP32-S3 + 0.96" 128x64 I2C SSD1306 OLED** (board + four jumper wires) | Budget-friendly DIYers who still want a clear status screen | **No** (with pre-soldered pins, just 4 jumper wires) | ~$5-10 | `esp32s3-oled` | `MedPulse-HID` |

> **Compatibility & Future Boards**:
> - The fifth environment, `dongle_s3_ble`, is an exact compatibility alias for `esp32s3-st7735`. Four unique hardware environments plus one alias make five PlatformIO environments; build records are in [BOARDS.md](./ble-hid-typer/firmware/BOARDS.md).
> - Android v0.8 automatically discovers `BLE-Typer-S3`, `MedPulse-HID`, and the legacy broadcast `medpulse-HID`. It also recognizes two Service UUIDs: v0.5 NUS (`6e400001-b5a3-f393-e0a9-e50e24dcca9e`) and the v0.6 primary service (`4fafc201-1fb5-459e-8fcc-c5c9c331914b`). Binding prefers a NUS service with RX/TX characteristics for data transfer; a device offering only the primary service is marked incompatible instead of receiving the wrong protocol.
> - Other chips with Bluetooth and native USB keyboard capability (such as Raspberry Pi Pico W or nRF52840) are **not** in the verified matrix yet. They need platform adapters plus USB HID and BLE stack support before they belong in the environment table.

---

## Daily Ward Workflow

<div align="center">
  <img src="./docs/assets/workflow-demo-en.gif" width="920" alt="MedPulse-HID Clinical Ward-Round Demo: 30+ Bed Grid, Prompted Recording and Timestamp Check, and HIS 3-Second Box-by-Box Typing" />
</div>

### 3 Simple Steps on Rounds

1. **Pick a Bed, Speak, or Snap Lab Sheets**
   - Filter the **30+ bed 2-column grid** by status or locate patients with the red/amber counters, or start **One-Take Unified Ward-Round Recording** to capture a whole group continuously. After transcription, matches use the active roster's bed number or name; ambiguous or unmatched sections require manual assignment before bed-by-bed review and a write to daily-progress drafts.
   - Choose from **20 full-cycle inpatient templates** and check off items live on the **dynamic prompt card** while recording; long recordings split automatically and label **Doctor**, **Patient or other**, or uncertain speakers for manual correction.
   - Actively take or choose photos of lab reports, imaging summaries, or outside hospital records for text extraction. During new admission, a short spoken intro can help extract bed number, name, sex, age, admission ID, and initial diagnosis into the form.
2. **Set Note Time and Verify Yellow Highlights**
   - Confirm or adjust the **clinical note timestamp** (`YYYY-MM-DD HH:mm`, including historical backfill). Non-blocking validation surfaces clinical-order warnings, a backfill reminder, and informational late-entry notices. After archiving, the chosen clinical time drives deadline and progress calculations.
   - Missing details or AI-inferred additions are flagged with **yellow verification markers (`{{VERIFY:...}}`)**. Tap items to approve or edit, or tap **Confirm All** after review; typing is blocked while any yellow marker remains unverified.
3. **One Tap to Type into the Hospital PC HIS**
   - Send the **entire note in one click**, or use **Box-by-Box Typing** for hospital systems with separate input boxes: tap section by section, or enable **3-second auto-advance** so you simply click the next box while the dongle types in sequence. Section headers (such as the `Chief Complaint` title) are stripped automatically so clean body text lands directly in each field.
   - Toggle between **GBK (Hospital HIS / Win10)** and **Unicode (Word / Win11)** input encoding to reduce garbled Chinese text.
   - Quick tip: keep **Num Lock** turned on on the Windows PC. If it is off, the firmware stops typing and returns a warning.

### Thoughtful Extras & Local Privacy

- **Local Persistence on Your Phone**: Patient charts, notes, drafts, archived documents, and custom templates you create in the app stay in the app's private storage on your phone. MedPulse-HID provides no cloud sync and runs no synchronization server of its own.
- **On-Demand Cloud AI, Microphone, and Camera**: Permissions and outbound requests happen only after a clinician actively taps recording, photo capture/selection, generation, or a connection test. Only the text, audio, or image needed for that action is sent to the selected AI provider; nothing is uploaded automatically in the background. Data sent to a third party is subject to that provider's terms.
- **14-Day Discharge Cleanup & Local JSON Backup**: After a patient has been discharged for **14 days**, a cleanup scan automatically removes that patient's chart and drafts. Recall the patient before expiry to restore retention. Local JSON backups support import and export; the file contains patient data and should be stored carefully, but its schema and export **never include the API Key**.
- **Privacy Masking for Review**: Patient name, bed number, and admission number remain unchanged so clinicians can verify identity. An optional Settings switch masks 11-digit mobile numbers and 18-digit resident ID numbers before outbound AI requests.
- **Built-In Offline Medical Library**: Search **20,031 drugs**, **1,178 conditions across 23 departments**, and **30 inpatient sample notes in five categories (six each)** offline with fast local search. Public sources are documented in [DATA_SOURCES.md](./ble-hid-typer/android-app/assets/DATA_SOURCES.md), and custom specialty templates support create, edit, and delete.
- **Repository and Demo Data**: The repository, bundled sample notes, and interface demos use public specifications or synthetic, de-identified examples; they contain no real patient private information.

---

## Advanced & Custom Deployment

Everything technical is folded neatly below - expand only what you need.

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
3. Plug it back into your computer and release **`BOOT`** after 2-3 seconds.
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

If `ble-hid-typer/android-app/debug.keystore` does not exist, [build_apk.ps1](./ble-hid-typer/android-app/build_apk.ps1) generates a local debug keystore automatically and outputs the signed APK to `ble-hid-typer/MedPulse-HID.apk`. See [test_runner.ps1](./ble-hid-typer/android-app/test_runner.ps1) for test runner details.

</details>

<details>
<summary><strong>3. Try the Full Interface on Desktop (No Phone Needed)</strong></summary>

Open [ble-hid-typer/android-app/preview.html](./ble-hid-typer/android-app/preview.html) directly in any modern browser to explore the 4-tab clinical interface, theme accents, yellow-mark confirmation flow, offline medical library preview, and synchronized 0.96" dongle screen simulator - no Android phone or compilation required.

</details>

<details>
<summary><strong>4. Switch AI Model Providers or Connect a Self-Hosted Local Model</strong></summary>

Open **Settings** in the phone app to switch between built-in presets or configure your own endpoint:
- **DeepSeek Official** *(default)*: One API key handles voice transcription (`/v1/tools/asr`), photo recognition (`/v1/tools/ocr`), and clinical note drafting (`/v1/chat/completions`).
- **SiliconFlow**: OpenAI-compatible chat, audio transcription, and vision models.
- **Zhipu AI (GLM)**: Built-in preset for GLM models.
- **Alibaba Cloud DashScope (Qwen)**: Built-in preset for Qwen models.
- **Custom OpenAI-Compatible Endpoint**: Enter the Base URL and separate Chat, ASR, and OCR models. Audio, image, or chat features work only when the server exposes the corresponding protocol endpoint. Before using a private gateway, hospital-approved proxy, or self-hosted model server, verify each capability it actually supports.

</details>

<details>
<summary><strong>5. Repository Structure & Technical References</strong></summary>

```text
medpulse-hid/
├── README.md                                        # Simplified Chinese documentation (default)
├── README.en.md                                     # English documentation (this file)
├── docs/
│   └── assets/                                      # Bilingual architecture and workflow demo GIFs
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
    ├── assets/                                      # Hardware display resources & icon assets
    └── miniprogram/                                 # Legacy WeChat Mini Program prototype
```

**Key Technical Docs**:
- [ble-hid-typer/firmware/BOARDS.md](./ble-hid-typer/firmware/BOARDS.md) - Verified ESP32-S3 board matrix, wiring macros, and BLE/USB HID contract
- [ble-hid-typer/PROJECT_HANDOFF.md](./ble-hid-typer/PROJECT_HANDOFF.md) - Project architecture, bring-up history, and handoff notes
- [ble-hid-typer/android-app/assets/DATA_SOURCES.md](./ble-hid-typer/android-app/assets/DATA_SOURCES.md) - Offline medical knowledge base public data sources and compliance notes

**Repository License Status**: No standalone `LICENSE` file is currently present in the repository root. Public-domain and open-source attributions for the bundled offline medical datasets are documented in [DATA_SOURCES.md](./ble-hid-typer/android-app/assets/DATA_SOURCES.md).

</details>

---

## Safety & Clinical Disclaimer

MedPulse-HID is strictly an **auxiliary clinical documentation drafting and USB keyboard input tool**. It is **not** a medical device and does **not** provide medical diagnosis, clinical judgment, or treatment advice. AI-drafted notes, voice transcripts, and photo text extractions may contain omissions, inaccuracies, or hallucinations. **All clinical content - especially yellow-highlighted verification markers (`{{VERIFY:...}}`) awaiting confirmation - must be reviewed, verified, and confirmed item-by-item by a licensed clinician before formal entry into any hospital HIS/EMR system or use in patient care.**
