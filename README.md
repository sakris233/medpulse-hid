English | [简体中文](./README.zh-CN.md)

# MedPulse-HID (`v0.4`)

**MedPulse-HID** (**医脉智敲**) is a clinical documentation and air-gapped EMR input system combining a zero-dependency native Android app with an ESP32-S3 BLE-to-USB HID keyboard dongle. It enables **zero-install, zero-driver, zero-Bluetooth-on-host** medical record entry into physically isolated hospital intranet workstations (HIS/EMR).

---

## System Architecture & Workflow

```mermaid
flowchart LR
    A["16kHz WAV and Photo Capture"]
    B["Cloud LLM API - DeepSeek Default"]
    C["Yellow-Mark Review and Guard"]
    D["BLE NUS - MTU 247 Opcodes 0x01-0x06"]
    E["ESP32-S3 USB HID and 0.96-inch LCD"]
    F["Air-Gapped Hospital HIS and EMR"]

    A --> B --> C --> D --> E --> F
```

1. **Capture on Phone**: Dictate clinical notes via local 16kHz PCM WAV recording or capture full-resolution lab sheets, imaging reports, and outside records with the camera.
2. **Draft via Cloud AI**: The phone uses its own mobile network (5G/Wi-Fi) to call the configured LLM provider—defaulting to DeepSeek Official (`/v1/tools/asr`, `/v1/tools/ocr`, `/v1/chat/completions`) and supporting SiliconFlow, Zhipu AI (GLM), Alibaba Cloud DashScope (Qwen), and custom OpenAI-compatible endpoints.
3. **Verify Before Input**: Uncertain or AI-inferred details are highlighted inline as `{{待核:...}}`. Clinicians review, edit, and confirm each item before transmission; a pre-typing guard blocks accidental output of unverified markers.
4. **Type Over Hardware HID**: Approved plain text is streamed over BLE Nordic UART Service (NUS) to the ESP32-S3 dongle plugged into the intranet PC's USB port. The dongle enumerates strictly as a standard driver-free USB HID keyboard (no CDC/MSC/DFU at runtime), emitting Chinese and ASCII text with switchable **GBK / Unicode dual encoding** (`GBK` for hospital HIS / Windows 10 and `Unicode` decimal Alt input for Word / Windows 11) while displaying live status, progress, and the active `GBK` or `UNI` mode indicator on its 0.96" ST7735S LCD.

---

## Key Features (`v0.4`)

- **v0.4 Highlights**:
  - **GBK / Unicode Dual Encoding with LCD Mode Indicator**: Switch between `GBK` (hospital HIS / Windows 10) and `Unicode` decimal Alt input (Word / Windows 11) in Settings. The dongle persists the selected mode and shows `GBK` or `UNI` on its 0.96" LCD alongside live typing status and progress.
  - **Automatic Speech Extraction & Fill for New Admissions (`AdmissionModal`, `PatientInfoExtractor`)**: In the new-admission flow, dictate the patient introduction to transcribe the speech and automatically extract patient basics—bed number, name, sex, age, admission number, and preliminary diagnosis—into the form for clinician review; a matching custom template can also be preselected.
  - **Confirmed-Record Submenu & Per-Document-Type Draft Isolation (`DocTabView`, `PatientRecord`)**: Confirmed and archived records are organized in a dedicated confirmed-record submenu for viewing, loading, or sending. Drafts are isolated per document type through `docTypeDrafts` (with safe legacy draft migration), so editing one document type no longer overwrites another.
  - **Pre-Typing Clinical-Safe Markdown Sanitizer (`TypingTextSanitizer`)**: Before BLE HID output, Markdown decoration such as headings, emphasis, inline code, code fences, horizontal rules, lists, and blockquotes is normalized to plain typing text while line-start clinical inequalities such as `>50ml`, `>38.5C`, `>38.5℃`, and `>140/90mmHg` retain their exact `>` operator. The same sanitizer rules are mirrored in `preview.html`.
- **4-Tab Clinical Workflow**:
  - **Ward Dashboard (`HomeTabView`)**: Active inpatient overview, pending yellow-mark counters, quick patient switching, and discharge/recall management.
  - **Document Workbench & Typing (`DocTabView`)**: Voice dictation, camera/gallery OCR, multi-mode AI drafting, section-by-section or full-text BLE HID typing, 3-second countdown, and safe abort.
  - **Offline Clinical Library (`LibraryTabView`)**: Instant local lookup across drug monographs, disease knowledge base, sample documents, and custom templates.
  - **Settings (`SettingsTabView`)**: BLE dongle pairing and LCD display name customization, GBK / Unicode input encoding selection, AI provider presets and connection testing, theme accent selection, privacy toggle, and local JSON backup.
- **One-Stop New Admission Onboarding (`AdmissionModal`)**: Create a new patient chart, capture initial admission details via dictation or photo OCR, and jump directly into drafting the admission record.
- **16kHz WAV Recording & Role Diarization (`WavAudioRecorder`, `WavSplitter`, `RecorderModal`)**:
  - Records 16kHz / 16-bit / Mono PCM WAV locally to `cacheDir/audio/`.
  - Pure-Java `WavSplitter` validates RIFF/WAVE headers and automatically splits long recordings at **≤ 110 seconds** and **≤ 7.5 MiB** (aligned to 2-byte PCM frames) to stay safely within DeepSeek `/v1/tools/asr` limits (120s / 8 MiB).
  - Supports LLM-assisted doctor/patient speaker diarization (`DiarizedSegment`).
- **Full-Resolution Camera OCR (`LocalPhotoProvider`, `PhotoCaptureHelper`)**:
  - Zero-AndroidX native `ContentProvider` (`com.bletyper.app.photos`, `exported="false"`) with canonical path boundary validation under `cacheDir/photos/`.
  - Captures full-resolution images via `MediaStore.EXTRA_OUTPUT`, decodes safely with `inSampleSize`, corrects EXIF orientation, scales proportionally to long edge **≤ 1600 px**, and compresses to JPEG (85%).
- **Yellow-Mark Verification & Pre-Typing Guard (`YellowMarkEngine`)**:
  - Parses `{{待核:...}}` markers safely (including unclosed/nested edge cases).
  - Supports single-item confirm, one-tap confirm all, and pre-typing checks (`checkBeforeTyping`) that strip marker wrappers before BLE HID output.
- **Offline Clinical Resources (`OfflineDataRepo`, `TemplateCatalogLogic`)**:
  - **19,900 drugs** (`assets/drugdb/drug-index.json` + 20 gzipped detail shards `.json.gz`) with instant local search.
  - **1,113 Western diseases** across **23 departments** (`assets/kb/disease_kb.json`, also containing 248 TCM diseases, 930 syndromes, 308 order sets, and 176 clinical pathways).
  - **30 sample clinical documents** across 5 record types (`assets/kb/fanwen.json`, 6 each for Admission, Initial Progress, Daily Progress, Chief Physician Ward Round, and Discharge).
  - **Custom Template CRUD**: Create, edit, delete, or extract structured templates from pasted text and photographed forms.
- **Neutral Light Clinical UI (`ThemePalette`, `UiTheme`) & Desktop Preview**:
  - Restrained clinical light tokens (`#F5F5F7` canvas, `#FFFFFF` cards, `#111827` primary text, `#4B5563` secondary text, `rgba(15,23,42,0.07)` subtle borders).
  - Four switchable single-accent themes: `CLINICAL_BLUE` (`#2563EB`), `TEAL` (`#0D9488`), `INDIGO` (`#4F46E5`), and `GRAPHITE` (`#27272A`).
  - 1:1 interactive browser mockup in [preview.html](./ble-hid-typer/android-app/preview.html) with synchronized 0.96" LCD simulation.

---

## Privacy & Local-First Design

- **Local-Only Clinical Storage**: All patient records, drafts, and custom templates remain on the device. No telemetry or backend server is used; only explicit outbound HTTPS requests to the user-configured LLM/ASR/OCR endpoint leave the phone.
- **Backup Hardening**: [AndroidManifest.xml](./ble-hid-typer/android-app/AndroidManifest.xml) sets `android:allowBackup="false"` to prevent unencrypted system/cloud backups of clinical records.
- **14-Day Discharged Patient Auto-Purge (`DischargePurgePolicy`)**: Discharged patients and their associated documents and drafts are automatically purged 14 days after discharge. Recalling a discharged patient restores active status and clears the expiry timer.
- **Local JSON Backup Without Secrets (`LocalBackupCodec`)**: Schema v1 JSON export/import supports `MERGE` and `REPLACE` modes with strict validation and deep-copy atomic commits. API keys are intentionally outside the backup schema and are never exported.
- **Configurable PII Redaction (`TextRedactor`)**: Patient name, bed number, and admission number are preserved verbatim to avoid clinical misidentification; an optional toggle masks 11-digit mainland China mobile numbers (`138****5678`) and 18-digit resident ID card numbers (`110101********123X`) before outbound API calls.

---

## Repository Structure

```text
medpulse-hid/
├── README.md                                  # English documentation (this file)
├── README.zh-CN.md                            # Simplified Chinese documentation
├── .gitignore                                 # Ignores .android-sdk/, .pio/, build/, *.apk, *.keystore
└── ble-hid-typer/
    ├── PROJECT_HANDOFF.md                     # Hardware bring-up notes & BLE protocol reference
    ├── android-app/                           # Zero-Gradle, zero-AndroidX native Android app (minSdk 26 / targetSdk 34)
    │   ├── AndroidManifest.xml                # Permissions (INTERNET, RECORD_AUDIO, BLE), allowBackup="false", LocalPhotoProvider
    │   ├── build_apk.ps1                      # 6-step native build script (aapt2 -> javac -> d8 -> zipalign -> apksigner)
    │   ├── test_runner.ps1                    # Zero-Android-SDK pure Java unit test runner
    │   ├── preview.html                       # 1:1 interactive desktop preview with 0.96" LCD simulator
    │   ├── preview_data.js                    # Offline dataset snapshot for preview.html
    │   ├── assets/
    │   │   ├── drugdb/                        # drug-index.json + 20 .json.gz detail shards (19,900 drugs)
    │   │   └── kb/                            # disease_kb.json (23 depts, 1,113 diseases) & fanwen.json (30 sample docs)
    │   ├── res/                               # App icon, strings, styles
    │   ├── src/com/bletyper/app/              # MainActivity, PatientStore, OfflineDataRepo, AiMedicalClient
    │   │   ├── ai/                            # AiProtocol, MedicalPromptBuilder, PatientInfoExtractor, ASR/OCR/diarization models, SimpleJson
    │   │   ├── ble/                           # BleSessionManager, WorkSessionState
    │   │   ├── media/                         # LocalPhotoProvider, PhotoCaptureHelper, WavAudioRecorder, WavSplitter
    │   │   ├── model/                         # ApiProviderPreset, PatientRecord, ClinicalDoc, YellowMarkEngine, TypingTextSanitizer, TextRedactor, ThemePalette
    │   │   ├── store/                         # LocalBackupCodec, BackupPayload, DischargePurgePolicy, TemplateCatalogLogic, StoreJson
    │   │   └── ui/                            # 4 tab views, AdmissionModal, RecorderModal, BleHidController, AppCoordinator, UiTheme
    │   └── tests/                             # AllTests, Wave1ATests, Wave1BTests, Wave4Tests, TestAssert (47 pure Java unit tests)
    ├── firmware/                              # ESP32-S3 PlatformIO firmware (env: dongle_s3_ble)
    │   ├── platformio.ini                     # espressif32@6.12.0, esp32-s3-devkitc-1, 16MB dio, TinyUSB HID only
    │   ├── scripts/                           # Pre-build Unicode->GBK table generator (generate_gbk_table.py, gbk_web.py)
    │   └── src/                               # main.cpp, alt_encoding.h, lcd_display.h/.cpp, maid_anim.h
    ├── assets/                                # Source icon and LCD sprite animation assets
    └── miniprogram/                           # Legacy WeChat Mini Program BLE prototype (superseded by Android app)
```

---

## Quick Start

### 1. Pre-built APK Download

If you prefer not to set up a JDK or Android SDK to compile from source, download the latest pre-built, signed Android APK directly from **[GitHub Releases](https://github.com/sakris233/medpulse-hid/releases/tag/v0.4)** (for example, `BLE-Typer-S3.apk` / display name `MedPulse-HID-v0.4-Android.apk` under `v0.4`) and install it on any **Android 8.0+ (API 26+)** phone.

### 2. Run Pure Java Unit Tests (No Android SDK Required)

Requires **JDK 11+** (`javac` and `java` on `PATH`). From the repository root:

```powershell
powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/test_runner.ps1
```

This compiles the pure-Java `model`, `ai`, `store`, `WavSplitter`, and `WorkSessionState` modules with `javac --release 11` and runs all **47 unit tests** via `com.bletyper.app.tests.AllTests`.

### 3. Build the Android APK (Zero Gradle)

Prerequisites:
- **JDK 11+** (`javac`, `jar`, `keytool`)
- Local minimal Android SDK at `ble-hid-typer/.android-sdk/` containing:
  - `platforms/android-34/android.jar`
  - `build-tools/35.0.0/` (`aapt2.exe`, `d8.bat`, `zipalign.exe`, `apksigner.bat`) — `35.0.0` is required for modern JDK (e.g., JDK 21/25) compatibility with `d8`.

> Note: `ble-hid-typer/.android-sdk/` and `ble-hid-typer/android-app/debug.keystore` are gitignored. If `debug.keystore` does not exist, [build_apk.ps1](./ble-hid-typer/android-app/build_apk.ps1) automatically generates a local debug keystore via `keytool`.

From the repository root:

```powershell
powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/build_apk.ps1
```

The signed APK is output to `ble-hid-typer/BLE-Typer-S3.apk`.

### 4. Build & Flash the ESP32-S3 Firmware

Target configuration in [platformio.ini](./ble-hid-typer/firmware/platformio.ini):
- Environment: `dongle_s3_ble` (`espressif32@6.12.0`, `esp32-s3-devkitc-1`, 16 MB Flash, `dio`)
- Tested hardware: Spotpear Pocket-Dongle-S3-0.96 with 0.96" ST7735S 160×80 LCD (`SCLK=10, MOSI=11, CS=12, DC=13, RST=14, BL=21`)
- Pre-build script `scripts/generate_gbk_table.py` automatically generates the Unicode→GBK lookup header under `.pio/`.

```powershell
cd ble-hid-typer/firmware
# Compile only
pio run
# Flash to board (replace COM4 with your detected port)
pio run --target upload --upload-port COM4
```

**Entering BOOT Download Mode**: At runtime, the firmware disables USB CDC/MSC/DFU (`-DARDUINO_USB_CDC_ON_BOOT=0`) so hospital PCs see only a standard USB HID keyboard and no serial COM port. Before re-flashing:
1. Unplug the ESP32-S3 dongle from USB.
2. Press and hold the **`BOOT`** button.
3. Plug the dongle back into the computer's USB port and release **`BOOT`** after 2–3 seconds.
4. Confirm the USB Serial download port (e.g., `COM4`) appears, then run `pio run --target upload`.

**Host PC Note**: Ensure **Num Lock** is enabled on the target Windows computer for `Alt` numpad input in both `GBK` and Unicode modes. The dongle monitors USB HID keyboard LEDs and warns on its LCD and over BLE if Num Lock is off.

### 5. Desktop 1:1 UI Preview

Open [ble-hid-typer/android-app/preview.html](./ble-hid-typer/android-app/preview.html) directly in any modern browser to explore the 4-tab clinical UI, theme accent switcher, offline knowledge preview, and synchronized 0.96" LCD simulator without building the APK.

---

## Using with AI Coding Agents

MedPulse-HID has a zero-Gradle, zero-AndroidX codebase that is friendly to AI coding agents such as **Claude Code**, **Cursor**, **Codex**, **Antigravity**, and **Orca**.

### Onboarding Context

After cloning the repository, ask your agent to read [README.md](./README.md) (or [README.zh-CN.md](./README.zh-CN.md)) and [ble-hid-typer/PROJECT_HANDOFF.md](./ble-hid-typer/PROJECT_HANDOFF.md) first so it understands the zero-Gradle build pipeline, BLE NUS framing protocol, and clinical workflow constraints.

### Ready-to-Copy Prompt Examples

1. **Customize Specialty Clinical Templates**:
   ```text
   Read README.md and ble-hid-typer/PROJECT_HANDOFF.md first. Add a Cardiology Pre-PCI Consultation Note template with structured sections to the built-in template catalog, preserve yellow-mark ({{待核:...}}) guard behavior, and keep preview.html synced.
   ```
2. **Adjust UI / Interactions or Add a Feature**:
   ```text
   Read README.md and ble-hid-typer/PROJECT_HANDOFF.md first. Add a one-tap "Copy Clean Text" button next to the BLE Send button in DocTabView that runs YellowMarkEngine.checkBeforeTyping before copying, and mirror the change in preview.html.
   ```
3. **Inspect Firmware Protocol or Build the APK**:
   ```text
   Read README.md, ble-hid-typer/PROJECT_HANDOFF.md, ble-hid-typer/firmware/src/main.cpp, and BleHidController.java. Verify BLE NUS opcode framing and MTU chunking alignment, then run unit tests and build the signed APK.
   ```

### Standard Verification After Agent Edits

Ask the agent to verify its changes with the standard checks before finishing:
- **Pure Java unit tests**: `powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/test_runner.ps1` ([test_runner.ps1](./ble-hid-typer/android-app/test_runner.ps1))
- **Signed APK build**: `powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/build_apk.ps1` ([build_apk.ps1](./ble-hid-typer/android-app/build_apk.ps1))
- **1:1 UI visual check**: Open [ble-hid-typer/android-app/preview.html](./ble-hid-typer/android-app/preview.html) in a browser to verify layout, themes, and interactive flows.

---

## Clinical Disclaimer

MedPulse-HID is strictly an **auxiliary documentation drafting and hardware keyboard input tool**. It is **not** a medical device and does not provide medical advice, clinical diagnosis, or treatment decisions. AI-generated drafts, ASR transcripts, and OCR extractions may contain omissions, hallucinations, or transcription errors. **All clinical content—especially items flagged with `{{待核:...}}`—must be reviewed, verified, and confirmed item-by-item by a licensed clinician before entry into any HIS/EMR system or use in patient care.**
