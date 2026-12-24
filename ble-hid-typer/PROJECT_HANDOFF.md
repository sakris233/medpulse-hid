# 病历打字通（ESP32-S3 蓝牙有线键盘 + 临床病历安卓 App）项目交接文档

> **项目根目录**：`<LOCAL_WORKSPACE>/ble-hid-typer`  
> **最后更新**：2026-12-13  
> **目标场景**：医院内网电脑零安装、零驱动、零蓝牙依赖。手机通过 5G/Wi-Fi 调用云端大模型（AI 病历书写 + 拍检验单 OCR）与离线临床药库，再经 **BLE 蓝牙** 将病历发送给插在内网电脑 USB 口的 **ESP32-S3 开发板**，由开发板模拟免驱有线 USB HID 键盘（Windows Alt+GBK 码）逐字输入医院 HIS/EMR 病历框。

---

## 一、硬件与已验证环境

### 1. 开发板硬件规格
- **型号**：Pocket-Dongle-S3-0.96（Spotpear）
- **芯片**：`ESP32-S3 (QFN56, rev v0.2)`，支持 Wi-Fi + BT 5 (LE)，**16 MB Flash**（Quad 3.3V，兼容 `dio`），**8 MB Embedded PSRAM**
- **0.96 寸 LCD 屏（ST7735S，160×80 横屏）已实测引脚**：
  - `SCLK = GPIO 10`，`MOSI = GPIO 11`，`CS = GPIO 12`，`DC = GPIO 13`，`RST = GPIO 14`，`BL = GPIO 21`（高电平点亮）
  - 偏移与配置：`X_OFFSET = 1`，`Y_OFFSET = 26`，`MADCTL = 0x68`（Landscape + BGR），`INVON = 0x21`，`COLMOD = 0x05`（16-bit RGB565 大端字节序）
- **进入下载模式方法**（重要）：运行时 USB 为纯 HID 键盘模式，不会出现 COM 口。重新烧录固件前必须：**拔下开发板 → 按住 BOOT 键不放 → 插回电脑 USB 口 → 2～3 秒后松开**，Windows 会识别为 `USB 串行设备 (COM4)`（VID `303A` / PID `1001`）。

### 2. 本机工具链（两套环境完全隔离）
1. **ESP32 固件编译与烧录环境（Anaconda 独立环境）**：
   - 环境名：`esp32`（`<CONDA_ENV_PATH>`），Python 3.11
   - 已安装：`esptool`、`pyserial`、`platformio (6.2.0)`（已缓存 `espressif32@6.12.0` 与全套 ESP32-S3 工具链）
2. **安卓 APK 打包环境（独立于 conda，不依赖 Android Studio / Gradle）**：
   - 本机 Java：`JDK 25.0.1`（`javac --release 11` 编译字节码，`keytool` 位于 `%JAVA_HOME%\bin\keytool.exe`）
   - 精简 Android SDK：`<LOCAL_WORKSPACE>/ble-hid-typer\.android-sdk`（已安装 `platforms;android-34`、`build-tools;35.0.0`，注意：`34.0.0` 的 `d8` 与 JDK 25 不兼容，必须用 `35.0.0`！）
   - **中文路径坑（已解决）**：`aapt2.exe` 不支持命令行绝对路径里的中文（`<LOCAL_WORKSPACE>`），`build_apk.ps1` 已通过 `Set-Location` + 相对路径彻底规避。

---

## 二、目录结构与核心文件

```text
<LOCAL_WORKSPACE>/ble-hid-typer\
├── PROJECT_HANDOFF.md              # 本文档
├── BLE-Typer-S3.apk                # 最新已签名可安装的完整安卓 APK（~27.9 MB）
├── .android-sdk\                   # 精简版 Android 构建工具（可随时删除清理）
├── assets\                         # 原始与处理后的 DeepSeek 蓝色女仆素材
│   ├── 029_overtime.gif            # 当前使用的「抱着笔记本加班打字」DeepSeek 蓝女仆 GIF
│   ├── maid_typing_black_preview.png # 62x62 纯黑背景预览图
│   └── deepseek_girl_transparent.png # App 图标源图
├── firmware\                       # ESP32-S3 PlatformIO 固件工程（已编译并烧录进板子）
│   ├── platformio.ini              # board=esp32-s3-devkitc-1, 16MB, dio, TinyUSB HID only
│   ├── scripts\
│   │   ├── generate_gbk_table.py   # 构建前自动生成 21,791 条 Unicode->GBK 映射表
│   │   └── gbk_web.py              # GBK 等价符号表（来源：auto-hotspot-typer v1.1.1）
│   └── src\
│       ├── main.cpp                # BLE GATT Server + USB HID Alt-GBK 引擎 + NVS 持久化昵称
│       ├── lcd_display.h / .cpp    # 零依赖 ST7735S 160x80 纯黑背景驱动 + 进度条渲染
│       ├── maid_anim.h             # 8 帧 62x62 纯黑背景打字女仆 RGB565 帧数组（61 KB）
│       └── alt_encoding.h          # UTF-8 解码与 Windows Alt+小键盘 GBK 发码引擎
├── android-app\                    # 原生零依赖安卓 App 工程（病历打字通）
│   ├── AndroidManifest.xml         # minSdk 26 / targetSdk 34，含 BLE + INTERNET 权限
│   ├── build_apk.ps1               # 一键打包并签名生成 BLE-Typer-S3.apk（约 5 秒）
│   ├── preview.html                # 电脑浏览器 1:1 交互预览页（含右侧 0.96 寸屏联动模拟）
│   ├── preview_data.js             # 从真实知识库/药库导出的浏览器预览数据
│   ├── assets\
│   │   ├── kb\disease_kb.json      # 23 科室、1,113 西医病种与中医证型知识库（582 KB）
│   │   ├── kb\fanwen.json          # 5 大类规范病历范文（60 KB）
│   │   └── drugdb\                 # 离线药库：drug-index.json + 20 个 .json.gz 分片（30.3 MB，19,900 种药）
│   └── src\com\bletyper\app\
│       ├── MainActivity.java       # 4 Tab 完整界面（工作台/病历夹/药品库/设置）+ BLE + 语音 + OCR
│       ├── PatientStore.java       # 管床患者生命周期（在院/出院/召回/编辑）、时间轴归档、自定义模板、草稿自动保存
│       ├── AiMedicalClient.java    # 本地隐私脱敏 + OpenAI 兼容 SSE 流式病历生成 + 视觉 OCR + AI 提取模板
│       └── OfflineDataRepo.java    # 离线病种/范文加载 + 19,900 药库毫秒检索与 .json.gz 按需解压
└── miniprogram\                    # 早期生成的微信小程序 BLE 版本（已由原生安卓 App 替代，保留备查）
```

> 同级参考目录：`<LOCAL_WORKSPACE>\Dongle-S3-0.96`（原厂资料与 demo）、`<LOCAL_WORKSPACE>\auto-hotspot-typer-v1.1.1`（原 Wi-Fi 打字机 v1.1.1 源码与 16MB 烧录脚本）、`<LOCAL_WORKSPACE>\医师助手\临床医师助手`（原始离线药库与知识库来源）。

---

## 三、BLE 通信协议（App ↔ ESP32-S3）

- **BLE 广播名**：`BLE-Typer-S3`（MTU 协商上限 `247`，实际单包负载最高 `180 B`）
- **Service UUID**：`6e400001-b5a3-f393-e0a9-e50e24dcca9e`（Nordic UART Service）
- **RX Characteristic（Phone → ESP32-S3，Write / Write NR）**：`6e400002-b5a3-f393-e0a9-e50e24dcca9e`
  - `0x01` + `[speed(1..3)]`：清空接收缓冲并设置打字速度（`1=极速, 2=标准, 3=稳妥`）
  - `0x02` + `[utf8_bytes...]`：追加分片数据（总上限 32 KB）
  - `0x03`：提交并开始 USB HID 打字
  - `0x04`：立即中止打字（安全释放 Alt 键，防卡键）
  - `0x05`：查询当前状态
  - `0x06` + `[ascii_name]`：修改 0.96 寸屏幕自定义英文/数字名字（最多 12 位，存入 NVS 断电不丢失）
  - *兼容彩蛋*：若首字节 `>= 0x20` 或换行符，直接视为纯文本立即打字（方便 LightBlue / nRF Connect 裸测）。
- **TX Characteristic（ESP32-S3 → Phone，Notify）**：`6e400003-b5a3-f393-e0a9-e50e24dcca9e`
  - 返回 JSON：`{"s":"ready|typing|done|stopped|error","usb":1,"num":1,"done":45,"total":120,"name":"DEEPSEEK","msg":"..."}`

---

## 四、当前已实现的完整功能清单

### ESP32-S3 固件（已烧录就绪）
- 纯黑背景 0.96 寸屏：顶部 `BLE:WAIT/ON` + `USB:OK`；左侧 62×62 **DeepSeek 蓝色打字女仆 8 帧动画**；右侧 **NVS 持久化自定义英文/数字名字** + 实时打字百分比与进度条 + NumLock 未开启红字告警。
- Windows Alt+小键盘 GBK 21,791 字符稳定输入，支持紧急停止不卡键。

### 安卓 App（`BLE-Typer-S3.apk` & `preview.html` 1:1 同步）
1. **🏠 工作台**：
   - 顶部状态胶囊（BLE 状态 / 点击弹窗切换管床病人 / 点击切换自定义文书模板）
   - **🎙️ 语音口述**（Android `RecognizerIntent` 中文转字，支持单条编辑/删除）+ **📷 拍检验单 OCR**（拍照/相册选图，支持 `数值检验单` / `图文检查报告` / `外院病历/带药` 视觉大模型识别）
   - 3 档生成模式：**要点成文 / 润色纠错 / 模板填空**，自动串联本患者历史入院记录与近期病程上下文，发送前本地脱敏（手机号/身份证/患者姓名）
   - 病历正文支持：**➕ 常规查体一键插入**、**📄 按 `【标题】` 分段敲入医院 HIS**、**📁 覆盖原记录/另存归档**、**草稿自动保存防丢失**、**⏱ 3 秒倒计时发送**、**`待补充`/`XXX` 占位符防呆弹窗**
2. **📁 病历夹**：
   - 管床病人完整生命周期：**新建病人 / 编辑信息（转床、改诊断）/ 办理出院 / 已出院列表一键召回**
   - 二级「患者管理」弹窗（在院/出院双页签 + 搜索）
   - **📅 病历日程时间轴** & **📄 全部文书**双视图 + 底部「⚡ 当日病程」「+ 写新病历」
3. **💊 药品库**：
   - 内置全部 **19,900 种离线药品与完整说明书**，支持中文名/拼音首字母/适应证毫秒检索，一键复制用法或送入工作台正文
4. **⚙️ 设置**：
   - **蓝牙打字机设备管理**（连接/断开、USB/NumLock 指示、3 档速度、修改 0.96 寸屏幕名字）
   - **自定义病历模板管理**（支持 **✨ AI 识别粘贴范文 / 📷 拍照识别空白病历表** 自动提取模板段落结构，外加内置范文与 1,113 病种速查）
   - **AI 与视觉 OCR 接口设置**（一键预设 **智谱 BigModel 免费首选 / 火山引擎豆包 / 阿里云百炼通义千问 / DeepSeek / 自定义**，带「🌐 获取 Key ↗」直达官网和「📋 粘贴」按钮）

---

## 五、常用开发与打包命令

### 1. 重新编译 / 烧录 ESP32-S3 固件
```powershell
Set-Location "<LOCAL_WORKSPACE>/ble-hid-typer\firmware"
# 仅编译
<CONDA_ENV_PATH>\Scripts\pio.exe run
# 按住 BOOT 重插板子进入 COM4 后烧录
<CONDA_ENV_PATH>\Scripts\pio.exe run --target upload --upload-port COM4
```

### 2. 重新打包安卓 APK（约 5 秒）
```powershell
& "<LOCAL_WORKSPACE>/ble-hid-typer\android-app\build_apk.ps1"
```
输出文件：`<LOCAL_WORKSPACE>/ble-hid-typer\BLE-Typer-S3.apk`

### 3. 电脑端 1:1 界面预览
直接双击打开：`<LOCAL_WORKSPACE>/ble-hid-typer\android-app\preview.html`

---

## 六、后续可扩展方向（供下一次接手参考）
1. **云端长语音 ASR 升级**：若某品牌国产手机缺少系统 `RecognizerIntent`，可改为 `MediaRecorder` 录音 + 智谱 `GLM-ASR` / 硅基流动免费 `SenseVoiceSmall` 接口。
2. **百度传统 OCR 备选通道**：在设置中增加百度智能云 OCR（`API Key + Secret Key`，每月 1,000 次免费）用于固定表格化验单识别。
3. **数据备份/导入导出**：为 `PatientStore` 增加 JSON 导出/导入，换手机时可迁移管床病历夹与自定义模板。
4. **USB 调试一键装机（`adb`）**：如需高频真机调试，可在 `.android-sdk` 安装 `platform-tools` 并在 `build_apk.ps1` 末尾追加 `adb install -r BLE-Typer-S3.apk`。
