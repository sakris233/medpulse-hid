<div align="center">

[English](./README.md) | 简体中文

# medpulse～HID

**MedPulse-HID（医脉智敲）**

![Version](https://img.shields.io/badge/Version-v0.7-2563EB?style=flat-square)
![Platform](https://img.shields.io/badge/Platform-Android_8.0%2B_%C2%B7_ESP32--S3-0D9488?style=flat-square)
![Hospital PC](https://img.shields.io/badge/%E5%8C%BB%E9%99%A2%E7%94%B5%E8%84%91-%E9%9B%B6%E5%AE%89%E8%A3%85%E5%85%8D%E9%A9%B1-16A34A?style=flat-square)
![Privacy](https://img.shields.io/badge/%E7%97%85%E5%8E%86%E6%95%B0%E6%8D%AE-%E6%9C%AC%E5%9C%B0%E4%BC%98%E5%85%88-4F46E5?style=flat-square)

<p>
  <img src="./ble-hid-typer/android-app/res/drawable/ic_icon_preview_formal.png" width="96" alt="MedPulse-HID 正式临床版图标" />
</p>

**手机说病情、拍化验单 → AI 整理成规范病历 → 插在医院电脑上的一个小硬件帮你自动敲进医院系统。**

不往医院电脑装任何软件，不接医院内网，就像一把连着你手机的**“隐形 USB 键盘”**。

</div>

```mermaid
flowchart LR
    A["手机口述病情或拍化验单"] --> B["AI 整理成规范病历"]
    B --> C["点黄字逐项核对确认"]
    C --> D["蓝牙发给 USB 小硬件"]
    D --> E["自动敲进医院内网电脑"]
```

---

## 快速开始

### 方式 A：AI Agent 一步自动部署（推荐）

如果你正在使用 **Antigravity**、**Claude Code**、**Cursor**、**Codex** 等 AI 编程助手，直接把下面这段话发给它，就能带你从选板子、烧固件到装好 `v0.7` 手机 App 一气呵成：

```text
请帮我一步步完成 MedPulse-HID v0.7（https://github.com/sakris233/medpulse-hid.git）的完整部署：
1. 先克隆仓库，完整阅读 README.zh-CN.md 和 ble-hid-typer/firmware/BOARDS.md。
2. 先询问我买了哪一块 ESP32-S3 小板子，再对应选择固件环境。
3. 自动准备固件编译环境，编译并把对应固件烧录进我的小板子；遇到需要按 BOOT 键进入下载模式时，请暂停并一步步提醒我操作。
4. 引导我直接从 GitHub Releases 下载最新 v0.7 安卓安装包，或者按我的需要直接在本地打包签名 APK。
5. 全部就绪后，提醒我在手机 App 的「设置」里填入一把自己的大模型 API Key（如 DeepSeek），即可直接开用。
```

### 方式 B：0 代码基础，3 步直接上手

1. **装手机 App**：去 **[GitHub Releases](https://github.com/sakris233/medpulse-hid/releases)** 下载最新安卓安装包（`medpulse～HID v0.7`），装到手机上（支持 **Android 8.0+**）。
2. **备一块小板子**：在下方选型表里挑一块十几元到几十元的兼容 ESP32-S3 小板子，插自己电脑烧录一次固件即可（烧好后终身免重烧）。
3. **填一把 Key 开敲**：在手机 App「设置」里填一把大模型 API Key（默认支持 DeepSeek，一把 Key 就能跑通语音听写 + 拍化验单识别 + 写病历），把小板子插进医院电脑 USB 口、手机蓝牙连上就能开敲！

---

## v0.7 五大临床新特性

- **20 套全周期住院病历模板**：按 5 大临床分组覆盖住院全流程——入院记录、首次病程、日常病程、三级医师查房、会诊记录、危急值处理、抢救/CPR 记录、有创操作、输血评估/输血记录/输血疗效评价、手术/介入围手术期文书，以及出院记录与死亡病例讨论。
- **病历书写时限与质控提醒**：依据 2025 通用临床规范自动追踪并提醒 8 小时首程、24 小时入院/手术/出院记录、3 天/2 天/1 天日常病程频次，并附高频防扣分核对要点，关键时限不漏单。
- **录音界面按文书动态提词卡**：根据当前正在书写的文书类型动态展示必问与必录临床要点，支持边录音边勾选核对，避免查房漏问或遗漏查体细节。
- **一镜到底统一查房录音**：查房途中无需逐个切换患者——一份连续录音自动按床号或姓名切分并匹配到对应患者，逐床确认无误后一键批量写入各患者日常病程。
- **App 内建中文 / English 双语界面切换**：在 App 内随时一键切换中英文界面、双语住院病历模板及双语标黄待核提示（`{{待核:...}}` / `{{VERIFY:...}}`），绝不编造缺失的临床事实。

---

## 买哪块小板子？

下面 4 类板卡均已通过多板固件矩阵实编验证。插进医院 Windows 电脑后，都会**免驱直接识别为普通 USB 键盘**，按你的预算和喜好挑就行：

| 常见买法 / 外观 | 适合谁 | 要不要焊屏幕 | 参考价位 | 对应固件环境名 |
| --- | --- | --- | --- | --- |
| **Pocket-Dongle-S3-0.96**（自带 0.96 寸彩屏的成品 U 盘外观） | 想要开机即用、直观查看实时打字进度、自定义名字和彩屏状态反馈的医生 | **不要**（成品开箱即用） | 约 ¥70–130 | `esp32s3-st7735` *（默认）* |
| **ESP32-S3-Zero / SuperMini / DevKitC-1**（拇指大裸板，无屏） | 追求极致性价比、不需要屏幕、插上就能打字的实用派 | **不要**（零接线零焊接） | 约 ¥15–45 | `esp32s3-headless` |
| **Seeed Studio XIAO ESP32S3**（8 MB 拇指迷你品牌板，无屏） | 喜欢做工精致、挂在钥匙扣上几乎无感的小巧机身 | **不要**（基础使用无需焊接） | 约 ¥55–90 | `esp32s3-xiao` |
| **通用 ESP32-S3 + 0.96 寸黑白小屏（OLED）**（开发板 + 4 根杜邦线） | 想花更少钱又想看清状态和进度的轻度动手党 | **不要**（买带排针版直接插 4 根线） | 约 ¥30–70 | `esp32s3-oled` |

> **兼容与扩展说明**：
> - 为兼容旧脚本，仓库同时保留了老环境名 `dongle_s3_ble`（与 `esp32s3-st7735` 完全一致，全部 5 个环境均已在 [BOARDS.md](./ble-hid-typer/firmware/BOARDS.md) 实编验证）。
> - 代码已把核心打字逻辑和硬件驱动层彻底拆开，只要具备蓝牙和原生 USB 键盘能力的其他开发板（如树莓派 Pico W、nRF52840 等）目前尚未列入已验证矩阵，但后续可轻松扩展，非常欢迎社区提 PR！

---

## 日常查房怎么用？

### 极简 3 步搞定查房写病历

1. **建档录音或拍化验单**
   - 从 **20 套全周期住院病历模板**中选好文书，对照录音界面的**动态提词卡**边问边录边勾选；哪怕是很长的录音也会自动分段转写，并帮你区分**医生**与**患者**发言。
   - 连续看一整组病人时，直接开启**一镜到底统一查房录音**，录完自动按床号/姓名切分匹配，逐床确认后批量写入各患者日常病程。
   - 遇到化验单、检验检查报告或外院出院小结，手机直接高清晰拍照识别提取文字；新入院建档时口述一段简介，还能自动帮你填好床号、姓名、性别、年龄、住院号与初步诊断。
2. **点黄字核对确认**
   - 缺失信息或 AI 按常规临床经验补全的内容都会以**标黄待核提示（`{{待核:...}}`）**醒目标出，绝不编造缺失的临床事实，一眼就能看出哪里需要你把关。
   - 逐条点一下确认或修改，或通读无误后点**全部确认**；点击敲进电脑前还会自动再检查一遍，防止未核对的黄字误发出去。
3. **一键敲进电脑**
   - 支持**整篇直敲**，也支持针对医院固定填框的**分段点打 / 3 秒换框顺序连打**（你只需要每 3 秒点一下下一个输入框，小硬件自动接力敲完），并自动剥离「【主诉】」等标题词，绝不抢占医院填框原有位置。
   - 设置里一键切换**「医院系统模式」**与**「Word / Win11 新版记事本模式」**，彻底告别中文变成韩文乱码。
   - 小贴士：打字前记得确认医院电脑小键盘 **Num Lock** 亮着（没亮的话，小硬件也会主动提醒你）。

### 贴心细节与本地隐私

- **患者数据只留手机本地**：除你主动发给大模型整理病历的内容外，所有患者档案、病历草稿和自定义模板全存在自己手机里，不走云端同步，也没有第三方服务器。
- **出院自动清理 + 安全备份**：出院患者满 **14 天后自动清理**（期内召回即可恢复）；支持本地 JSON 备份导入导出，且**绝不导出你的 API Key**。
- **防张冠李戴的脱敏设计**：姓名、床号、住院号原样保留，避免临床核对出错；手机号与身份证号支持一键开关打码后再发给大模型。
- **离线医学资料库秒查**：手机本地内置 **20,031 种药品、23 科 1,178 种常见病与 30 份住院范文**，断网也能毫秒检索（公开数据源均透明记录在 [DATA_SOURCES.md](./ble-hid-typer/android-app/assets/DATA_SOURCES.md)），还支持自定义专科模板增删改。

---

## 进阶与自定义部署指南

技术细节全部收在下面，按需展开查看即可，不打扰日常使用。

<details>
<summary><strong>1. 手动编译烧录任意板卡固件（PlatformIO）</strong></summary>

已验证的板卡编译配置位于 [ble-hid-typer/firmware/platformio.ini](./ble-hid-typer/firmware/platformio.ini)（`PlatformIO 6.2.0`、`espressif32@6.12.0`）。完整接线表、新旧双蓝牙协议（v0.5 NUS 兼容层 + v0.6 主服务）及 GBK / Unicode 双编码技术细节见 [ble-hid-typer/firmware/BOARDS.md](./ble-hid-typer/firmware/BOARDS.md)。

```powershell
cd ble-hid-typer/firmware

# 编译并烧录默认彩屏板（esp32s3-st7735）
pio run -e esp32s3-st7735 --target upload

# 或替换为其他已验证环境：
# esp32s3-headless | esp32s3-xiao | esp32s3-oled | dongle_s3_ble
pio run -e esp32s3-headless --target upload --upload-port COM5
```

**进入 BOOT 下载模式说明**：固件运行时主动关闭了 USB CDC/MSC/DFU（`-DARDUINO_USB_CDC_ON_BOOT=0`），确保医院电脑只识别出纯免驱 USB HID 键盘。重新烧录前请按以下 4 步操作：
1. 将 ESP32-S3 小板子从电脑 USB 口拔下。
2. 按住板子上的 **`BOOT`** 键不放。
3. 插回电脑 USB 口，2～3 秒后松开 **`BOOT`** 键。
4. 确认电脑设备管理器出现下载串口（如 `COM5`），再执行上面的 `pio run ... --target upload` 命令。

**自定义屏幕 / OLED / 状态灯引脚宏**：可通过 `-D` 编译宏覆盖 ST7735 彩屏引脚、SSD1306 I2C OLED 引脚（默认 `SSD1306_SDA=8`、`SSD1306_SCL=9`、`SSD1306_I2C_ADDR=0x3C`）、单色状态灯（`STATUS_LED_GPIO`）或 WS2812 彩灯（`STATUS_RGB_GPIO`）。所有默认值与示例见 [BOARDS.md](./ble-hid-typer/firmware/BOARDS.md)。

</details>

<details>
<summary><strong>2. 手动从源码构建签名 Android APK 与运行纯 Java 自动化测试</strong></summary>

安卓端采用零 Gradle、零 AndroidX 原生构建链（`minSdk 26` / `targetSdk 34`，[AndroidManifest.xml](./ble-hid-typer/android-app/AndroidManifest.xml) 已配置 `android:allowBackup="false"` 阻止系统自动备份病历）。

**运行纯 Java 自动化单元测试（仅需 JDK 11+，无需 Android SDK）**：

```powershell
powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/test_runner.ps1
```

**本地打包签名 APK**（需 JDK 11+，并在 `ble-hid-typer/.android-sdk/` 准备 `platforms/android-34/android.jar` 及包含 `aapt2`、`d8`、`zipalign`、`apksigner` 的 `build-tools/35.0.0/`）：

```powershell
powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/build_apk.ps1
```

若本地尚未生成 `ble-hid-typer/android-app/debug.keystore`，[build_apk.ps1](./ble-hid-typer/android-app/build_apk.ps1) 会自动调用 `keytool` 创建调试签名密钥，并输出已签名安装包至 `ble-hid-typer/BLE-Typer-S3.apk`。测试脚本文档见 [test_runner.ps1](./ble-hid-typer/android-app/test_runner.ps1)。

</details>

<details>
<summary><strong>3. 电脑端免手机直接体验界面</strong></summary>

直接用任意现代浏览器打开 [ble-hid-typer/android-app/preview.html](./ble-hid-typer/android-app/preview.html)，无需装手机、无需编译，即可 1:1 体验全部 4 个主界面、主题配色切换、黄字核对流程、离线资料库检索以及右侧同步联动的 0.96 寸硬件屏模拟器。

</details>

<details>
<summary><strong>4. 切换其他大模型服务商或自建本地模型</strong></summary>

在手机 App「设置」里可随时切换内置厂商预设或接入自定义接口：
- **DeepSeek 官方** *（默认首选）*：一把 API Key 同时打通语音转写（`/v1/tools/asr`）、拍单识别（`/v1/tools/ocr`）与病历生成（`/v1/chat/completions`）。
- **硅基流动（SiliconFlow）**：支持 OpenAI 兼容对话、语音转写与视觉识别模型。
- **智谱 AI（GLM）**：内置 GLM 系列模型预设。
- **阿里云百炼（Qwen）**：内置通义千问系列模型预设。
- **自定义 OpenAI 兼容接口**：可直接指向私有中转网关、院内合规代理或本地部署的模型服务（如 vLLM、Ollama 等）。

</details>

<details>
<summary><strong>5. 仓库目录结构与技术文档速览</strong></summary>

```text
medpulse-hid/
├── README.md                                        # 英文主说明文档
├── README.zh-CN.md                                  # 简体中文说明文档（本文档）
└── ble-hid-typer/
    ├── PROJECT_HANDOFF.md                           # 硬件调测记录与协议交接文档
    ├── firmware/                                    # 多板 ESP32-S3 PlatformIO 固件工程
    │   ├── BOARDS.md                                # 已验证板卡矩阵、引脚宏与双蓝牙协议说明
    │   ├── platformio.ini                           # 5 个已验证环境（4 类板型 + 1 个兼容别名）
    │   ├── scripts/                                 # GBK 码表生成与固件契约校验脚本
    │   └── src/                                     # core/、display/、hal/、platform/esp32s3/
    ├── android-app/                                 # 零 Gradle 原生安卓工程
    │   ├── AndroidManifest.xml                      # 权限声明与 allowBackup="false"
    │   ├── build_apk.ps1                            # 原生一键打包签名 APK 脚本
    │   ├── test_runner.ps1                          # 零 Android SDK 纯 Java 单元测试脚本
    │   ├── preview.html                             # 浏览器 1:1 交互预览页
    │   ├── assets/
    │   │   ├── DATA_SOURCES.md                      # 离线医学库公开数据源与合规记录
    │   │   ├── drugdb/                              # 20,031 种药品（索引 + 20 个 .json.gz 分片）
    │   │   └── kb/                                  # 23 科 1,178 种病种与 30 份住院范文
    │   ├── res/                                     # 应用图标、字符串与样式资源
    │   ├── src/                                     # Java 源码（ai、ble、media、model、store、ui）
    │   └── tests/                                   # 纯 Java 单元测试套件
    ├── scripts/                                     # 离线资料库可复现更新与校验脚本
    ├── assets/                                      # 图标源图与屏幕像素动画素材
    └── miniprogram/                                 # 早期微信小程序原型（保留备查）
```

**核心技术文档直达**：
- [ble-hid-typer/firmware/BOARDS.md](./ble-hid-typer/firmware/BOARDS.md) — 已验证 ESP32-S3 板卡矩阵、引脚宏与 BLE/USB HID 协议契约
- [ble-hid-typer/PROJECT_HANDOFF.md](./ble-hid-typer/PROJECT_HANDOFF.md) — 项目架构、硬件调测历史与开发交接说明
- [ble-hid-typer/android-app/assets/DATA_SOURCES.md](./ble-hid-typer/android-app/assets/DATA_SOURCES.md) — 离线中文医学资料库公开数据源与合规说明

**开源协议状态说明**：当前仓库根目录暂未添加独立 `LICENSE` 文件；内置离线医学资料库的公开来源、开源协议及官方规范性文件属性详见 [DATA_SOURCES.md](./ble-hid-typer/android-app/assets/DATA_SOURCES.md)。

</details>

---

## 安全与临床免责声明

MedPulse-HID（`medpulse～HID` / 医脉智敲）仅作为**临床文书辅助草拟与 USB 键盘录入工具**，**不属于**医疗器械，亦不构成任何医疗诊断、临床判断或治疗建议。AI 草拟的病历文本、语音转写结果与拍单识别内容均可能存在遗漏、偏差或幻觉。**所有临床文书内容——尤其是标黄待核对项（`{{待核:...}}`）——必须经执业医师逐项审核、核对并确认无误后，方可正式录入医院 HIS/EMR 系统或用于患者诊疗。**
