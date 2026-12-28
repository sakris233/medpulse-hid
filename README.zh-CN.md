[English](./README.md) | 简体中文

# MedPulse-HID / 医脉智敲 (`v0.4`)

**MedPulse-HID（医脉智敲）** 是一套面向物理隔离外网的医院内网电脑设计的临床病历辅助生成与录入系统，由零依赖原生 Android App 与 ESP32-S3 蓝牙转 USB HID 硬件棒组成，在医院工作站上实现 **零安装、零驱动、零蓝牙依赖** 的 HIS/EMR 病历敲入。

---

## 系统架构与工作流

```mermaid
flowchart LR
    A["16kHz WAV 语音与高清拍照采集"]
    B["云端大模型 API - 默认 DeepSeek"]
    C["标黄待核校验与发前拦截"]
    D["BLE NUS 传输 - MTU 247 指令 0x01-0x06"]
    E["ESP32-S3 USB HID 棒与 0.96 寸屏"]
    F["物理隔离医院内网 HIS 与 EMR"]

    A --> B --> C --> D --> E --> F
```

1. **手机端采集**：通过本机 16kHz PCM WAV 录音进行查房/问诊口述，或拍摄高清原图检验单、检查报告与外院病历。
2. **云端大模型草拟**：手机通过自身 5G/Wi-Fi 调用用户配置的云端接口——默认首位为 DeepSeek 官方（`/v1/tools/asr`、`/v1/tools/ocr`、`/v1/chat/completions`），同时内置硅基流动、智谱 AI（GLM）、阿里云百炼（Qwen）与自定义 OpenAI 兼容端点。
3. **标黄待核与发前拦截**：模型推断或信息存疑的字段以 `{{待核:...}}` 标黄提示；发送打字前由校验引擎拦截未核对项，经医师确认后再剥离标记输出纯文本。
4. **硬件 USB HID 录入**：确认后的病历经 BLE Nordic UART Service（NUS）发往插在内网电脑 USB 口的 ESP32-S3 硬件棒。硬件棒运行时仅枚举为免驱标准 USB HID 键盘（关闭 CDC/MSC/DFU），支持 **GBK / Unicode 双编码**切换（`GBK` 面向医院 HIS / Windows 10，`Unicode` 十进制 Alt 输入面向 Word / Windows 11），逐字录入中文与 ASCII 文本，并在 0.96 寸 ST7735S 屏幕上实时显示连接状态、打字进度及当前 `GBK` 或 `UNI` 模式指示。

---

## 核心特性（`v0.4`）

- **v0.4 重点升级**：
  - **GBK / Unicode 双编码与 LCD 模式指示**：可在设置中切换 `GBK`（医院 HIS / Windows 10）与 `Unicode` 十进制 Alt 输入（Word / Windows 11）。硬件棒会持久保存所选模式，并在 0.96 寸 LCD 上显示当前 `GBK` 或 `UNI` 模式指示以及实时打字状态与进度。
  - **新入院语音自动提取填表（`AdmissionModal`、`PatientInfoExtractor`）**：在新入院流程中口述患者情况，即可将语音转写并自动提取床号、姓名、性别、年龄、住院号与初步诊断等患者基本信息填入表单，供医师核对修改；匹配到自定义模板关键词时还会自动预选对应模板。
  - **已确认病历二级菜单与按文书类型草稿隔离（`DocTabView`、`PatientRecord`）**：已确认及归档病历收纳至专属「已确认病历」二级菜单，方便查看、载入或发送；草稿通过 `docTypeDrafts` 按文书类型分别保存（并兼容旧版单草稿迁移），编辑某一文书类型不再覆盖其他类型的草稿。
  - **打字前临床安全 Markdown 清洗（`TypingTextSanitizer`）**：在 BLE HID 输出前，将标题、强调、行内代码、代码围栏、分隔线、列表与引用等 Markdown 装饰规范化为纯文本，同时完整保留行首临床不等式的 `>` 符号（如 `>50ml`、`>38.5C`、`>38.5℃`、`>140/90mmHg`）；`preview.html` 同步镜像同一套清洗规则。
- **4 Tab 临床工作流**：
  - **管床首页（`HomeTabView`）**：在院患者总览、待核黄标统计、快速切换管床患者及出院/召回管理。
  - **文书生成与打字（`DocTabView`）**：语音口述、拍照/相册 OCR、多模式 AI 草拟病历、整篇或按段落 BLE HID 敲入、3 秒倒计时与紧急安全中止。
  - **资料库（`LibraryTabView`）**：离线药品说明书检索、西医/中医病种知识库、规范病历范文与自定义模板管理。
  - **设置（`SettingsTabView`）**：BLE 硬件棒配对与屏幕自定义昵称、GBK / Unicode 输入编码模式切换、AI 厂商预设与连通性测试、主题强调色切换、隐私脱敏开关与本地 JSON 备份。
- **新入院一站式建档（`AdmissionModal`）**：新建管床患者时同步采集入院口述或拍照识别资料，一键衔接入院记录生成。
- **16kHz 本地 WAV 录音与医患角色区分（`WavAudioRecorder`、`WavSplitter`、`RecorderModal`）**：
  - 直接通过原生 `AudioRecord` 录制 16kHz / 16-bit / 单声道 PCM WAV 至 `cacheDir/audio/`。
  - 纯 Java `WavSplitter` 校验 RIFF/WAVE 头，并在超过 **110 秒** 或 **7.5 MiB** 时按 2 字节 PCM 帧边界自动分段，严格低于 DeepSeek `/v1/tools/asr` 的 120s / 8 MiB 上限。
  - 结合大模型完成医患对话角色区分（`DiarizedSegment`）。
- **零 AndroidX 高清原图拍照 OCR（`LocalPhotoProvider`、`PhotoCaptureHelper`）**：
  - 原生实现无第三方依赖的 `ContentProvider`（`com.bletyper.app.photos`，`exported="false"`），在 `cacheDir/photos/` 下执行规范路径边界校验，防止目录穿越。
  - 通过 `MediaStore.EXTRA_OUTPUT` 获取高清原图，经 `inSampleSize` 安全解码、EXIF 方向纠正、等比缩放至长边 **≤ 1600 px** 及 JPEG（85%）压缩后提交识别。
- **标黄待核与发前拦截（`YellowMarkEngine`）**：
  - 安全解析 `{{待核:...}}` 标记（兼容未闭合与嵌套边界场景）。
  - 支持逐条确认、一键全部确认及发送前拦截检查（`checkBeforeTyping`），确保向硬件棒发送不含标记符号的洁净文本。
- **离线临床资料库（`OfflineDataRepo`、`TemplateCatalogLogic`）**：
  - **19,900 种离线药品**（`assets/drugdb/drug-index.json` + 20 个 `.json.gz` 详情分片），毫秒级本地检索。
  - **1,113 种西医病种**（覆盖 **23 个临床科室**，`assets/kb/disease_kb.json`，同时收录 248 种中医病名、930 个证型、308 份医嘱参考与 176 条临床路径）。
  - **30 篇规范病历范文**（`assets/kb/fanwen.json`，覆盖入院记录、首次病程记录、日常病程记录、主任医师查房记录、出院记录 5 大类，每类 6 篇）。
  - **自定义模板增删改查**：支持手动维护，亦可通过粘贴范文或拍照空白病历表由 AI 提取段落结构。
- **中性浅色临床界面（`ThemePalette`、`UiTheme`）与桌面 1:1 预览**：
  - 采用克制的 `de-ai-ui` 浅色临床配色体系（`#F5F5F7` 画布、`#FFFFFF` 卡片、`#111827` 主字色、`#4B5563` 辅字色、`rgba(15,23,42,0.07)` 细边框）。
  - 支持 4 套单强调色切换：`CLINICAL_BLUE`（临床蓝 `#2563EB`）、`TEAL`（青黛绿 `#0D9488`）、`INDIGO`（靛青蓝 `#4F46E5`）、`GRAPHITE`（石墨灰 `#27272A`）。
  - 提供桌面端 1:1 交互预览页 [preview.html](./ble-hid-typer/android-app/preview.html)，内置右侧 0.96 寸屏同步联动模拟。

---

## 隐私保护与本地优先设计

- **临床数据仅存本地**：所有管床患者信息、病历文书、草稿与自定义模板均保存在手机本地，无自建后端与遥测上报；仅在主动调用语音识别、拍照 OCR 或文书生成时向用户配置的云端 API 发起 HTTPS 请求。
- **禁止系统自动备份**：[AndroidManifest.xml](./ble-hid-typer/android-app/AndroidManifest.xml) 明确配置 `android:allowBackup="false"`，阻止系统云备份或 ADB 备份导出病历数据。
- **出院患者 14 天自动清理（`DischargePurgePolicy`）**：已出院患者满 14 天后自动清除其档案、文书正文与草稿；期内召回可恢复在院状态并重置计时。
- **本地 JSON 备份与恢复（`LocalBackupCodec`）**：采用严格校验的 Schema v1 JSON 格式，支持 `MERGE`（合并）与 `REPLACE`（覆盖）导入并保证深拷贝原子提交；API Key 刻意排除在数据结构之外，绝不随备份导出。
- **可控脱敏策略（`TextRedactor`）**：为避免临床张冠李戴，患者姓名、床号与住院号始终原样保留；开启脱敏开关后，自动对 11 位中国大陆手机号（`138****5678`）及 18 位身份证号（`110101********123X`）进行掩码处理。

---

## 仓库目录结构

```text
medpulse-hid/
├── README.md                                  # 英文主说明文档
├── README.zh-CN.md                            # 简体中文说明文档（本文档）
├── .gitignore                                 # 忽略 .android-sdk/、.pio/、build/、*.apk、*.keystore 等
└── ble-hid-typer/
    ├── PROJECT_HANDOFF.md                     # 硬件调测记录与 BLE 通信协议参考
    ├── android-app/                           # 零 Gradle、零 AndroidX 原生安卓工程（minSdk 26 / targetSdk 34）
    │   ├── AndroidManifest.xml                # 权限声明（INTERNET、RECORD_AUDIO、BLE）、allowBackup="false"、LocalPhotoProvider
    │   ├── build_apk.ps1                      # 6 步一键打包脚本（aapt2 -> javac -> d8 -> zipalign -> apksigner）
    │   ├── test_runner.ps1                    # 零 Android SDK 纯 Java 单元测试脚本
    │   ├── preview.html                       # 浏览器 1:1 交互预览页（含 0.96 寸 LCD 模拟）
    │   ├── preview_data.js                    # 供 preview.html 使用的离线资料库快照
    │   ├── assets/
    │   │   ├── drugdb/                        # drug-index.json + 20 个 .json.gz 详情分片（19,900 种药）
    │   │   └── kb/                            # disease_kb.json（23 科室、1,113 病种）与 fanwen.json（30 篇范文）
    │   ├── res/                               # 应用图标、字符串与样式资源
    │   ├── src/com/bletyper/app/              # MainActivity、PatientStore、OfflineDataRepo、AiMedicalClient
    │   │   ├── ai/                            # AiProtocol、MedicalPromptBuilder、PatientInfoExtractor、ASR/OCR/角色区分模型、SimpleJson
    │   │   ├── ble/                           # BleSessionManager、WorkSessionState
    │   │   ├── media/                         # LocalPhotoProvider、PhotoCaptureHelper、WavAudioRecorder、WavSplitter
    │   │   ├── model/                         # ApiProviderPreset、PatientRecord、ClinicalDoc、YellowMarkEngine、TypingTextSanitizer、TextRedactor、ThemePalette
    │   │   ├── store/                         # LocalBackupCodec、BackupPayload、DischargePurgePolicy、TemplateCatalogLogic、StoreJson
    │   │   └── ui/                            # 4 个主 Tab 视图、AdmissionModal、RecorderModal、BleHidController、AppCoordinator、UiTheme
    │   └── tests/                             # AllTests、Wave1ATests、Wave1BTests、Wave4Tests、TestAssert（47 项纯 Java 单元测试）
    ├── firmware/                              # ESP32-S3 PlatformIO 固件工程（环境：dongle_s3_ble）
    │   ├── platformio.ini                     # espressif32@6.12.0、esp32-s3-devkitc-1、16MB dio、仅启用 TinyUSB HID
    │   ├── scripts/                           # 编译前自动生成 Unicode->GBK 映射表（generate_gbk_table.py、gbk_web.py）
    │   └── src/                               # main.cpp、alt_encoding.h、lcd_display.h/.cpp、maid_anim.h
    ├── assets/                                # 图标源图与 LCD 像素帧动画素材
    └── miniprogram/                           # 早期微信小程序 BLE 原型（已由原生安卓端替代，保留备查）
```

---

## 快速开始

### 1. 直接下载预编译 APK

如果不想在本机配置 JDK 或 Android SDK 自行编译，可直接前往 **[GitHub Releases](https://github.com/sakris233/medpulse-hid/releases/tag/v0.4)** 下载最新已签名 APK（例如 `v0.4` 下的 `BLE-Typer-S3.apk` / 显示名 `MedPulse-HID-v0.4-Android.apk`），直接安装到 **Android 8.0+（API 26+）** 手机即可使用。

### 2. 运行纯 Java 单元测试（无需 Android SDK）

仅需在系统 `PATH` 中安装 **JDK 11+**（`javac` 与 `java`）。在仓库根目录执行：

```powershell
powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/test_runner.ps1
```

脚本使用 `javac --release 11` 编译 `model`、`ai`、`store`、`WavSplitter` 与 `WorkSessionState` 等纯 Java 模块，并通过 `com.bletyper.app.tests.AllTests` 运行全部 **47 项单元测试**。

### 3. 零 Gradle 构建 Android APK

环境依赖：
- **JDK 11+**（提供 `javac`、`jar`、`keytool`）
- 在 `ble-hid-typer/.android-sdk/` 放置精简 Android SDK：
  - `platforms/android-34/android.jar`
  - `build-tools/35.0.0/`（含 `aapt2.exe`、`d8.bat`、`zipalign.exe`、`apksigner.bat`；较高版本 JDK 如 JDK 21/25 需使用 `35.0.0` 以兼容 `d8`）

> 说明：`ble-hid-typer/.android-sdk/` 与 `ble-hid-typer/android-app/debug.keystore` 均已加入 `.gitignore`。若本地不存在 `debug.keystore`，[build_apk.ps1](./ble-hid-typer/android-app/build_apk.ps1) 会自动调用 `keytool` 生成本地调试签名密钥。

在仓库根目录执行：

```powershell
powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/build_apk.ps1
```

构建完成后将在 `ble-hid-typer/BLE-Typer-S3.apk` 输出已签名 APK。

### 4. 编译与烧录 ESP32-S3 固件

固件配置见 [platformio.ini](./ble-hid-typer/firmware/platformio.ini)：
- PlatformIO 环境：`dongle_s3_ble`（`espressif32@6.12.0`、`esp32-s3-devkitc-1`、16 MB Flash、`dio`）
- 已验证硬件：Spotpear Pocket-Dongle-S3-0.96，板载 0.96 寸 ST7735S 160×80 横屏（引脚 `SCLK=10, MOSI=11, CS=12, DC=13, RST=14, BL=21`）
- 编译前脚本 `scripts/generate_gbk_table.py` 会在 `.pio/` 下自动生成 Unicode→GBK 映射表头文件。

```powershell
cd ble-hid-typer/firmware
# 仅编译固件
pio run
# 烧录固件（将 COM4 替换为实际识别的串口号）
pio run --target upload --upload-port COM4
```

**进入 BOOT 下载模式说明**：固件运行时主动关闭了 USB CDC/MSC/DFU（`-DARDUINO_USB_CDC_ON_BOOT=0`），以确保医院电脑仅识别出纯免驱 USB HID 键盘而不弹出串口设备。重新烧录前请按以下步骤进入下载模式：
1. 将 ESP32-S3 硬件棒从电脑 USB 口拔下。
2. 按住板载 **`BOOT`** 按键不放。
3. 插回电脑 USB 口，保持 2～3 秒后松开 **`BOOT`** 按键。
4. 确认系统识别出 USB 串行下载口（如 `COM4`）后执行 `pio run --target upload`。

**目标电脑提示**：Windows 下 `GBK` 与 Unicode 模式均依赖小键盘 `Alt` 输入，请确保 **Num Lock** 开启；固件会实时监听 USB HID 键盘灯状态，若未开启将在 0.96 寸屏与 App 端同步告警。

### 5. 电脑端 1:1 界面预览

直接在任意现代浏览器中打开 [ble-hid-typer/android-app/preview.html](./ble-hid-typer/android-app/preview.html)，即可免编译体验 4 Tab 临床工作流、主题强调色切换、离线资料库预览及右侧 0.96 寸屏联动模拟。

---

## 直接用 AI Agent 接手使用与定制

MedPulse-HID 采用零 Gradle、零 AndroidX 的轻量级原生工程结构，非常适合通过 **Claude Code**、**Cursor**、**Codex**、**Antigravity**、**Orca** 等 AI Coding Agent 直接接手定制与维护。

### 接手上下文

克隆仓库后，请先让 Agent 阅读 [README.zh-CN.md](./README.zh-CN.md)（或 [README.md](./README.md)）与 [ble-hid-typer/PROJECT_HANDOFF.md](./ble-hid-typer/PROJECT_HANDOFF.md)，以便快速掌握零 Gradle 构建流程、BLE NUS 通信协议及临床防呆约束。

### 可直接复制的典型 Prompt 示例

1. **定制专科病历模板**：
   ```text
   请先阅读 README.zh-CN.md 和 ble-hid-typer/PROJECT_HANDOFF.md。在内置模板目录中新增一份「心内科 PCI 术前讨论记录」结构化模板，保留 {{待核:...}} 标黄待核校验逻辑，并同步更新 preview.html。
   ```
2. **调整 UI / 交互或新增功能**：
   ```text
   请先阅读 README.zh-CN.md 和 ble-hid-typer/PROJECT_HANDOFF.md。在 DocTabView 的蓝牙发送按钮旁新增一个「复制洁净正文」按钮，复制前先执行 YellowMarkEngine.checkBeforeTyping 检查并剥离待核标记，同时保持 preview.html 1:1 同步。
   ```
3. **排查固件协议或打包 APK**：
   ```text
   请先阅读 README.zh-CN.md、ble-hid-typer/PROJECT_HANDOFF.md、ble-hid-typer/firmware/src/main.cpp 与 BleHidController.java。核对 BLE NUS 指令帧与 MTU 分包逻辑是否对齐，随后运行单元测试并重新打包已签名 APK。
   ```

### Agent 修改后的标准验证指令

完成改动后，请让 Agent 按以下标准流程完成验证：
- **纯 Java 单元测试**：`powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/test_runner.ps1`（[test_runner.ps1](./ble-hid-typer/android-app/test_runner.ps1)）
- **签名 APK 打包**：`powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/build_apk.ps1`（[build_apk.ps1](./ble-hid-typer/android-app/build_apk.ps1)）
- **1:1 界面核验**：在浏览器中打开 [ble-hid-typer/android-app/preview.html](./ble-hid-typer/android-app/preview.html) 检查布局、主题配色与交互联动。

---

## 临床使用免责声明

MedPulse-HID（医脉智敲）仅作为**辅助临床文书草拟与硬件键盘录入工具**，**不属于**医疗器械，亦不构成任何医疗建议、自动诊断或诊疗决策依据。云端大模型生成的病历草稿、语音转写结果及拍照 OCR 提取内容可能存在遗漏、幻觉或识别偏差。**所有病历内容——尤其是标黄的 `{{待核:...}}` 推断项——必须由执业医师逐项审核、核对并确认无误后，方可录入 HIS/EMR 系统或用于临床诊疗。**
