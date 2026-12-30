<div align="center">

简体中文 | [English](./README.en.md)

# MedPulse-HID

**临床语音 AI 病历助手与免驱 USB 键盘**

![Version](https://img.shields.io/badge/Version-v0.8-2563EB?style=flat-square)
![Platform](https://img.shields.io/badge/Platform-Android_8.0%2B_%C2%B7_ESP32--S3-0D9488?style=flat-square)
![Hospital PC](https://img.shields.io/badge/%E5%8C%BB%E9%99%A2%E7%94%B5%E8%84%91-%E9%9B%B6%E5%AE%89%E8%A3%85%E5%85%8D%E9%A9%B1-16A34A?style=flat-square)
![Privacy](https://img.shields.io/badge/%E7%97%85%E5%8E%86%E6%95%B0%E6%8D%AE-%E6%9C%AC%E5%9C%B0%E4%BC%98%E5%85%88-4F46E5?style=flat-square)

<p>
  <img src="./ble-hid-typer/android-app/res/drawable/ic_icon_preview_formal.png" width="96" alt="MedPulse-HID 临床正式版图标" />
</p>

**手机说病情、拍化验单 → AI 整理成规范病历 → 插在医院电脑上的一个小硬件帮你自动敲进医院系统。**

MedPulse-HID 不往医院电脑安装软件、不接入医院网络，也不要求医院电脑额外访问外网或安装驱动；它只通过 USB 取电，以标准 USB HID 键盘身份输入文字，就像一把连着你手机的**“隐形 USB 键盘”**。

<p>
  <img src="./docs/assets/architecture-zh.gif" width="920" alt="MedPulse-HID 物理隔离系统架构与工作流动态演示" />
</p>

</div>

---

## 快速开始

### 方式 A：AI Agent 一步自动部署（推荐）

如果你正在使用 **Antigravity**、**Claude Code**、**Cursor**、**Codex** 等 AI 编程助手，直接把下面这段话发给它，就能带你从选板子、烧固件到装好 `v0.8` 手机 App 一气呵成：

```text
请帮我一步步完成 MedPulse-HID v0.8（https://github.com/sakris233/medpulse-hid.git）的完整部署：
1. 先克隆仓库，完整阅读 README.md 和 ble-hid-typer/firmware/BOARDS.md。
2. 先询问我买了哪一块 ESP32-S3 小板子，以及是否已有可用的 v0.4+ 彩屏固件；若已有，请保留现有固件，不要重复烧录。
3. 对新板或需要更新的板，准备固件编译环境并烧录对应固件；遇到需要按 BOOT 键进入下载模式时，请暂停并一步步提醒我操作。
4. 引导我从 GitHub Releases 下载 v0.8 的 `MedPulse-HID.apk`，或者按我的需要直接在本地打包签名 APK。
5. 全部就绪后，提醒我在手机 App 的「设置」里填入一把自己的大模型 API Key（如 DeepSeek），即可直接开用。
```

### 方式 B：0 代码基础，3 步直接上手

1. **装手机 App**：去 **[GitHub Releases](https://github.com/sakris233/medpulse-hid/releases)** 下载安卓安装包 `MedPulse-HID.apk`（MedPulse-HID v0.8），装到手机上（支持 **Android 8.0+**）。
2. **备一块小板子**：在下方选型表里挑一块十几元到几十元的兼容 ESP32-S3 小板子，新板首次插到电脑烧录固件；以后升级手机 App 通常无需重烧。
3. **填一把 Key 开敲**：在手机 App「设置」里填一把大模型 API Key（默认支持 DeepSeek，一把 Key 就能跑通语音听写 + 拍化验单识别 + 写病历），把小板子插进医院电脑 USB 口、手机蓝牙连上就能开敲！

> **版本与覆盖升级**：当前 Android 版本为 **v0.8**，应用内 `versionName` 为 `0.8.0`、`versionCode` 为 `8`，Release 安装包文件名为 `MedPulse-HID.apk`，应用包名继续使用 `com.bletyper.app`。已有 v0.4+ 固件的默认 ST7735S 彩屏板可直接覆盖安装新 APK 升级，无需重新串口烧录；新板或其他板型按下方矩阵选择环境。

---

## v0.8 临床新特性与核心能力

### v0.8 重点升级

- **30+ 管床双列紧凑视图**：按床号组织双列床位网格，支持状态筛选，以及按床号、姓名、住院号或诊断即时搜索；可星标置顶「我的管床」，文书页提供吸顶切床与双列抽屉，早查房更快定位重点患者。
- **按病人聚合时限提醒**：首页按患者归并红线条目与黄灯质控，显示红/黄计数；点击患者即可查看其专属待写清单。红线为单项否决，覆盖首次病程 8 小时、入院/手术/出院记录 24 小时、抢救 6 小时、有创操作 8 小时及术前讨论等；黄灯包含危重 24 小时/病重 48 小时/稳定 72 小时的日常病程、D 型 12 小时/其他 48 小时的首次上级查房、48 小时病史确认、30 天阶段小结及输血后 24–48 小时评价等。
- **病历时间选择与回补核对**：书写前可选择精确到分钟的临床病历时间（`YYYY-MM-DD HH:mm`）。非阻断校验会提醒超过当前时间 5 分钟的未来时间、早于入院的倒挂、围手术/输血评价时间早于对应事件，以及回补或超窗补记等情况；确认归档后，所选临床时间用于计算该患者的提醒与病程间隔，稍后保存不会推迟应写时限。
- **极简单 Key 设置与中英双语**：设置页默认选中 DeepSeek 官方预设，填一枚 API Key 即可发起 ASR、OCR 与病历生成请求；界面、临床模板和核对标记可切换中英文，并同时识别 `{{待核:...}}` 与 `{{VERIFY:...}}`。
- **纯文字极简图标切换**：默认使用极简临床桌面图标，设置页可切换桌面图标样式；切换只更新启动入口，不影响已保存的本地病历草稿。

### 核心临床基础（持续内置）

- **20 套全周期住院病历模板**：覆盖入院记录、首次病程、日常病程、三级医师查房、会诊、危急值与抢救/CPR、有创操作、输血全流程、围手术期文书及出院/死亡讨论。
- **录音界面动态提词卡**：根据当前所选文书动态展示必问与必录临床要点，边录边勾选核对，避免遗漏关键病史与查体。
- **一镜到底统一查房录音**：连续录完整组患者，转写后按在院名单中的床号或姓名自动匹配；仅唯一匹配进入逐床核对，歧义或未匹配片段留在人工归属区，确认后追加写入各患者日常病程草稿。
- **App 内建中文 / English 双语切换**：一键切换双语菜单与双语临床模板；对缺失、推断或需补全的临床内容使用标黄待核提示（`{{待核:...}}` / `{{VERIFY:...}}`），由医生逐项核对确认。

---

## 买哪块小板子？

下面 **4 类硬件对应 4 个唯一 PlatformIO 环境**，另保留 1 个完全相同的兼容别名，共 **5 个环境**；全部已通过多板固件矩阵实编验证。插进医院 Windows 电脑后，它们都会**免驱直接识别为标准 USB 键盘**，按预算和喜好挑就行：

| 常见买法 / 外观 | 适合谁 | 要不要焊屏幕 | 参考价位 | PlatformIO 环境 | BLE 广播名 |
| --- | --- | --- | --- | --- | --- |
| **Pocket-Dongle-S3-0.96**（自带 0.96 寸彩屏的成品 U 盘外观） | 想要开机即用、直观查看实时打字进度、自定义名字和彩屏状态反馈的医生 | **不要**（成品开箱即用） | 约 ¥70–130 | `esp32s3-st7735` *（默认）* | `BLE-Typer-S3` |
| **ESP32-S3-Zero / SuperMini / DevKitC-1**（4 MB 级通用裸板，无屏） | 追求极致性价比、不需要屏幕、插上就能打字的实用派 | **不要**（零接线零焊接） | 约 ¥15–45 | `esp32s3-headless` | `MedPulse-HID` |
| **Seeed Studio XIAO ESP32S3**（8 MB 拇指迷你品牌板，无屏） | 喜欢做工精致、挂在钥匙扣上几乎无感的小巧机身 | **不要**（基础使用无需焊接） | 约 ¥55–90 | `esp32s3-xiao` | `MedPulse-HID` |
| **通用 ESP32-S3 + 0.96 寸 128×64 I2C SSD1306 OLED**（开发板 + 4 根杜邦线） | 想花更少钱又想看清状态和进度的轻度动手党 | **不要**（买带排针版直接插 4 根线） | 约 ¥30–70 | `esp32s3-oled` | `MedPulse-HID` |

> **兼容与扩展说明**：
> - 第五个环境 `dongle_s3_ble` 是兼容旧脚本的别名，与 `esp32s3-st7735` 完全一致；四个唯一硬件环境加一个别名，共 5 个 PlatformIO 环境，实编记录见 [BOARDS.md](./ble-hid-typer/firmware/BOARDS.md)。
> - Android v0.8 可自动发现 `BLE-Typer-S3`、`MedPulse-HID` 与旧广播名 `medpulse-HID`，也识别 v0.5 NUS 服务（`6e400001-b5a3-f393-e0a9-e50e24dcca9e`）和 v0.6 主服务（`4fafc201-1fb5-459e-8fcc-c5c9c331914b`）两个 Service UUID。连接时优先绑定具备 RX/TX 特征的 NUS 完成收发；仅提供主服务的设备会被标记为不兼容，避免用错协议写入。
> - 其他具备蓝牙和原生 USB 键盘能力的开发板（如树莓派 Pico W、nRF52840 等）尚未列入验证矩阵，需要补齐对应平台适配、USB HID 与 BLE 协议栈后，才适合加入环境表。

---

## 日常查房怎么用？

<div align="center">
  <img src="./docs/assets/workflow-demo-zh.gif" width="920" alt="MedPulse-HID 临床查房全流程交互演示：30+ 管床双列视图、动态提词录音与病历时间核对、HIS 3 秒换框连打" />
</div>

### 极简 3 步搞定查房写病历

1. **选床录音或拍化验单**
   - 在 **30+ 管床双列视图**中按患者状态筛选或用红/黄计数快速定位，也可点**「一镜到底统一查房录音」**连续看完整组患者；转写后按床号/姓名匹配，歧义或未匹配内容先人工归属，再逐床核对并写入日常病程草稿。
   - 选定 **20 套全周期住院病历模板**之一，对照**动态提词卡**边问边录边勾选；长录音自动分段转写，并标注**医生**、**患者或其他在场者**角色，可人工更正。
   - 遇到化验单、检查报告或外院出院小结，用手机主动拍照或选图后做文字识别；新入院建档时口述一段简介，可辅助提取床号、姓名、性别、年龄、住院号与初步诊断。
2. **定时间、点黄字逐项核对**
   - 确认或调整**病历时间**（`YYYY-MM-DD HH:mm`，支持回补历史文书）。早于入院、手术或输血等临床节点的倒挂与补记风险会以提醒呈现，不阻断保存；归档后按所选临床时间刷新时限与病程计算。
   - 缺失信息或 AI 推断补全内容统一以**标黄待核提示（`{{待核:...}}`）**醒目标出。逐条点选确认或通读无误后点**全部确认**；仍有未确认黄字时，录入流程会被拦截，避免未经核对直接进入医院系统。
3. **一键敲进医院电脑 HIS**
   - 支持**整篇直敲**，也支持针对医院多输入框的**分段点打 / 3 秒换框顺序连打**（只需每 3 秒点一下下一个输入框，小硬件自动接力敲完），并自动剥离「【主诉】」等标题词，纯净正文直接落框。
   - 设置里一键切换 **GBK（医院 HIS / Win10）** 与 **Unicode（Word / Win11）** 输入编码，减少中文显示乱码。
   - 小贴士：打字前确认医院电脑小键盘 **Num Lock** 亮着；未开启时固件会停止输入并返回提示。

### 贴心细节与本地隐私

- **手机端本地持久化**：你在 App 中创建的患者档案、病历草稿、归档文书与自定义模板保存在手机应用私有存储中。MedPulse-HID 不提供云端同步，也没有自建同步服务器。
- **按需启用云端 AI、麦克风与相机**：只有医生主动点击录音、拍照/选图、生成或连接测试等操作时，才使用对应权限并向所选 AI 服务商发送完成该操作所需的文本、音频或图片；不会在后台自动上传。发送给第三方的数据适用所选服务商条款。
- **出院 14 天清理与本地 JSON 备份**：出院患者满 **14 天后，清理扫描会自动删除其档案与草稿**；到期前召回住院可恢复保留。备份支持本地 JSON 导入导出；备份文件包含患者数据，应妥善保管，但**备份结构与导出内容绝不包含 API Key**。
- **便于核对的脱敏开关**：姓名、床号、住院号原样保留，避免临床核对出错；可在设置中开关手机号与身份证号遮蔽，仅针对 11 位手机号和 18 位居民身份证号格式打码后再发送给 AI。
- **离线医学资料库秒查**：手机本地内置 **20,031 种药品、23 科 1,178 种病种，以及 5 类×6 份共 30 份住院范文**，断网也能快速检索；公开数据源记录在 [DATA_SOURCES.md](./ble-hid-typer/android-app/assets/DATA_SOURCES.md)，并支持自定义专科模板增删改。
- **仓库与演示数据卫生**：仓库、内置范文和界面演示仅使用公开规范或脱敏构造数据，不含任何真实患者隐私。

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
3. 插回电脑 USB 口，2–3 秒后松开 **`BOOT`** 键。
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

若本地尚未生成 `ble-hid-typer/android-app/debug.keystore`，[build_apk.ps1](./ble-hid-typer/android-app/build_apk.ps1) 会自动调用 `keytool` 创建调试签名密钥，并输出已签名安装包至 `ble-hid-typer/MedPulse-HID.apk`。测试脚本文档见 [test_runner.ps1](./ble-hid-typer/android-app/test_runner.ps1)。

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
- **自定义 OpenAI 兼容接口**：可填写 Base URL 与 Chat/ASR/OCR 各自模型。只有服务端提供对应协议端点时，语音、图片或对话能力才可用；部署到私有网关、院内合规代理或本地模型服务前，请逐项核对实际支持情况。

</details>

<details>
<summary><strong>5. 仓库目录结构与技术文档速览</strong></summary>

```text
medpulse-hid/
├── README.md                                        # 简体中文主说明文档（默认文档）
├── README.en.md                                     # English documentation
├── docs/
│   └── assets/                                      # 中英文系统架构与临床交互演示动画（GIF）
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
    ├── assets/                                      # 硬件屏显示资源与图标素材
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

MedPulse-HID 仅作为**临床文书辅助草拟与 USB 键盘录入工具**，**不属于**医疗器械，亦不构成任何医疗诊断、临床判断或治疗建议。AI 草拟的病历文本、语音转写结果与拍单识别内容均可能存在遗漏、偏差或幻觉。**所有临床文书内容——尤其是标黄待核对项（`{{待核:...}}`）——必须经执业医师逐项审核、核对并确认无误后，方可正式录入医院 HIS/EMR 系统或用于患者诊疗。**
