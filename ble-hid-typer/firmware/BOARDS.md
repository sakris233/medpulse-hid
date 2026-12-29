# MedPulse-HID v0.6 多板固件与烧录矩阵

这份说明回答三件事：手上是哪块板、该编译哪个环境、怎样烧录。v0.6 把 BLE
收包、分片重组、GBK/Unicode 双编码、USB HID 打字和安全停止放进了同一套共享
核心；不同开发板只选择自己的显示、指示灯和引脚配置。

## 先看结论

- 默认环境是 `esp32s3-st7735`，零参数 `pio run` 会构建原主人的 0.96 英寸
  ST7735S 彩屏板。老环境名 `dongle_s3_ble` 保留为同一固件的别名。
- 默认彩屏板的 GAP 广播名仍是 `BLE-Typer-S3`。仓库里的 v0.5 Android App 用
  `name.contains("BLE-Typer-S3")` 找设备，所以不能改名。
- 新增的 `esp32s3-headless`、`esp32s3-xiao`、`esp32s3-oled` 使用 ASCII 安全
  的广播名 `medpulse-HID`。
- 所有环境都同时提供旧 v0.5 NUS 服务和新 v0.6 主服务，并把
  `4fafc201-1fb5-459e-8fcc-c5c9c331914b` 放进广播 Service UUID；新 App 可按
  UUID 找到每一块板。
- 下表的五个 `[env:...]` 都在本机 PlatformIO 6.2.0、
  `espressif32@6.12.0` 下重新清理后完整编译通过。本次只做编译，没有烧录。

## 已验证环境与挑选建议

价格只是中国大陆常见零售价的数量级，会随芯片、排针、运费和商家变化。

| 环境 | 适合的现成板 | 屏幕、接线与大致成本 | 广播名 |
| --- | --- | --- | --- |
| `esp32s3-st7735`（默认） | 原 Pocket-Dongle-S3-0.96 / ESP32-S3 + 0.96 英寸 160×80 ST7735S 彩屏板 | 沿用已有整套硬件，约 ¥70–130；无需改线。保留蓝色女仆动画、顶部状态、名字、模式和进度条 | `BLE-Typer-S3` |
| `esp32s3-headless` | ESP32-S3-Zero、ESP32-S3 SuperMini、ESP32-S3-DevKitC-1 等原生 USB 的 4 MB 级通用板 | 约 ¥15–45；不要屏幕、不用焊接、不用接外设。可选板载灯或 WS2812，但默认关闭，以免不同克隆板引脚不同 | `medpulse-HID` |
| `esp32s3-xiao` | Seeed Studio XIAO ESP32S3（8 MB Flash 版本） | 约 ¥55–90；拇指大小，原生 USB/BLE，无屏、基本使用无需焊接；需要状态灯时再按板子原理图接 LED | `medpulse-HID` |
| `esp32s3-oled` | 通用 ESP32-S3 开发板 + 0.96 英寸 128×64 I2C SSD1306 OLED | 开发板约 ¥20–45，OLED 约 ¥10–25；四根杜邦线接 3.3 V、GND、SDA、SCL，有排针时无需焊接 | `medpulse-HID` |
| `dongle_s3_ble` | 与 `esp32s3-st7735` 相同，仅用于 v0.5 脚本兼容 | 成本、接线、外观和默认值全部同 `esp32s3-st7735` | `BLE-Typer-S3` |

`esp32s3-headless` 使用 4 MB Flash 的 `huge_app.csv` 分区，固件约占 1.03 MB，
3 MB app 分区足够。`esp32s3-xiao` 使用 Board 自带的 8 MB 配置。
`esp32s3-oled` 也按 4 MB 通用板配置。四个 ESP32-S3 环境都走 TinyUSB
USB-OTG HID；代码通过 `ARDUINO_USB_MODE=0` 和关闭 CDC/MSC/DFU
启动项来保证插电脑后只出现键盘接口。

## 一条命令烧录

下面命令只写出用法，本次 Track A 没有执行任何 upload。先在 PowerShell 进入
`ble-hid-typer/firmware`，需要时把 `-e` 后面的环境换成上表任一项：

```powershell
& "<CONDA_ENV_PATH>\Scripts\pio.exe" run -e esp32s3-st7735 -t upload
```

没有自动认出串口时，加 `--upload-port COM5`（把 COM5 换成设备管理器中的端口）。
默认彩屏板可继续明确写旧别名：

```powershell
& "<CONDA_ENV_PATH>\Scripts\pio.exe" run -e dongle_s3_ble -t upload
```

XIAO ESP32S3 首次烧录按 Seeed 的 BOOT/RESET 方法进入下载模式；Pico 等其他芯片
不在下面的已验证列表里。

## 引脚和可选状态灯宏

所有值都是 C/C++ 编译宏，可以用 `-D名字=值` 覆盖。`platformio.ini` 已把默认
板的原始引脚逐项写出；`src/hal/board_profile.h` 也保留同样的 `#ifndef` 默认值，
方便单独编译或以后增加板型。

| 宏 | 默认值 | 用途 |
| --- | ---: | --- |
| `ST7735_SCLK` / `ST7735_MOSI` | `10` / `11` | 彩屏 SPI 时钟、数据 |
| `ST7735_CS` / `ST7735_DC` | `12` / `13` | 彩屏片选、数据/命令 |
| `ST7735_RST` / `ST7735_BL` | `14` / `21` | 彩屏复位、背光 |
| `ST7735_SPI_HZ` | `40000000` | 彩屏 SPI 频率 |
| `SSD1306_SDA` / `SSD1306_SCL` | `8` / `9` | I2C OLED 数据、时钟；避开 0/3/19/20/45/46 等 USB、启动或 Flash 相关引脚 |
| `SSD1306_I2C_ADDR` | `0x3C` | OLED 7 位地址；少数模块是 `0x3D` |
| `SSD1306_I2C_HZ` | `400000` | OLED I2C 频率 |
| `STATUS_LED_GPIO` | `-1` | 单色状态 LED 的 GPIO；`-1` 表示不用 |
| `STATUS_LED_ACTIVE_HIGH` | `1` | 单色 LED 高电平点亮时用 `1`，低电平点亮时改 `0` |
| `STATUS_RGB_GPIO` | `-1` | 单颗 WS2812/NeoPixel 数据脚；`-1` 表示不用 |
| `STATUS_RGB_BRIGHTNESS` | `24` | RGB 亮度上限，0–255 |
| `BLE_ADVERTISED_NAME` | 见上表 | 覆盖 GAP/广播名；必须保持 ASCII 且总长度不超过 29 字节 |

无屏状态约定：红灯/慢闪表示错误或尚未就绪，黄色快闪表示接收，绿色或黄绿色
闪动表示正在打字，绿色常亮表示完成，橙色闪动表示停止；连接、USB 和 Num Lock
都就绪时，WS2812 呈蓝色。单色 LED 只区分亮、灭和闪动。

ESP32-S3-DevKitC-1 的部分版本把板载 WS2812 接在 GPIO48，另一些克隆板接 GPIO21
或根本没有灯；使用前请核对原理图。XIAO 的 Arduino variant 把用户灯定义为
GPIO21，通常为低电平点亮。可以临时用环境变量追加覆盖，例如下面这个带可选
LED/WS2812 的无屏编译分支已在本次额外编译检查中通过（它不是最终矩阵环境）：

```powershell
$env:PLATFORMIO_BUILD_FLAGS = '-DSTATUS_LED_GPIO=2 -DSTATUS_RGB_GPIO=48 -DSTATUS_RGB_BRIGHTNESS=32'
& "<CONDA_ENV_PATH>\Scripts\pio.exe" run -e esp32s3-headless
Remove-Item Env:PLATFORMIO_BUILD_FLAGS
```

长期配置时，把需要的 `-D...` 加到对应环境的 `build_flags` 更直观。XIAO 的
Arduino variant 可用的已引出 GPIO 包括 D0–D5 = 1–6、D6/D7 = 43/44、
D8/D9/D10 = 7/8/9；Wi-Fi/BLE、PSRAM、USB 和启动相关占用以 Seeed 原理图为准。

## 两套 BLE 协议并存

旧协议是已经部署的兼容层，不能改字节；新协议是独立的 v0.6 主服务。两边共用
同一个接收缓冲、NVS、编码器和 USB 打字队列，但 RX 特征值上的 opcode 解释完全
分开。

### 1. v0.5 兼容列：Nordic UART Service

| 项目 | 固定值或行为 |
| --- | --- |
| Service | `6e400001-b5a3-f393-e0a9-e50e24dcca9e` |
| RX（手机写入，Write / Write No Response） | `6e400002-b5a3-f393-e0a9-e50e24dcca9e` |
| TX（设备 Notify 到手机） | `6e400003-b5a3-f393-e0a9-e50e24dcca9e` |
| `0x01` | Begin：`[01]`、`[01,speed 1..3]`、`[01,speed,mode 1..2]`；清空旧缓冲 |
| `0x02` | Chunk：`[02,UTF-8 片段...]`，可重复；总上限 32 KiB |
| `0x03` | Commit：开始输入已收缓冲 |
| `0x04` | Stop：取消当前任务，释放 Alt/所有键 |
| `0x05` | Status：请求 JSON 状态通知 |
| `0x06` | Set Name：`[06,ASCII 名字...]`，清洗并存入 NVS，最多 12 字符 |
| `0x07` | Set Mode：`[07,1|2]`，1=GBK，2=Unicode 十进制 Alt；存入 NVS |
| 裸文本兼容 | 首字节 `>= 0x20` 或 `\n`、`\r`、`\t` 时，整包立即作为文本任务 |

旧 Android App 的 `0x01..0x07` 全部仍由 NUS 的 `6e400002...` 接收，新命令
不会混进这条回调。NVS 命名空间仍是 `ble_typer`，键仍是 `name` 和 `mode`，
升级固件后原来的名字和编码模式会保留。

状态 JSON 的旧字段顺序和含义保持不变：

```json
{"s":"ready","usb":1,"num":1,"done":0,"total":0,"mode":1,"name":"DEEPSEEK","fw":"0.6.0","board":"esp32s3-st7735","caps":"ble,usb-hid,gbk,unicode,display-st7735","adv":"BLE-Typer-S3","proto":2}
```

`s` 仍为 `ready|typing|done|stopped|error`，错误时仍有 `msg`。v0.6 只在这串旧
字段后追加 `fw`、`board`、`caps`、`adv`、`proto`，App 可据此识别开发板和能力。
连接后空闲时每 5 秒发一次 `s=ready` 心跳；旧的状态事件和输入中每 300 ms 的进度
通知保持原节奏。JSON 会发到已订阅的 NUS TX 或 v0.6 TX。

### 2. v0.6 新协议：独立主服务

| 项目 | 固定值或行为 |
| --- | --- |
| Service（所有板广播） | `4fafc201-1fb5-459e-8fcc-c5c9c331914b` |
| RX（仅 v0.6 命令） | `4fafc202-1fb5-459e-8fcc-c5c9c331914b` |
| TX（v0.6 二进制帧和 JSON） | `4fafc203-1fb5-459e-8fcc-c5c9c331914b` |
| `0x01` | 状态查询；在 `4fafc203...` 发下面的 3 字节二进制帧 |
| `0x02` | 文本分片：第一包 `[02,UTF-8...]` 清空并开始；后续 `[02,UTF-8...]` 追加；单独一字节 `[02]` 提交并开始输入 |
| `0x05` | Emergency Stop：清掉正在接收的状态，并在当前字符的安全边界停止、释放所有键 |
| `0x07` | Set Mode：`[07,1|2]`，1=GBK，2=Unicode 十进制 Alt；立即生效并写入原 NVS 键 |

v0.6 的分片上限同样是 32 KiB。超出上限的片段会被忽略，不会越界；`[02]` 在
没有开始接收时不会误打旧缓冲。新的 `0x02` 总是解码为 UTF-8 文本，不解释为旧
协议的 chunk；新的 `0x05` 也不会被 NUS 回调看到。

`0x01` 的响应严格为 3 字节，顺序是：

| 字节 | 值 | 含义 |
| --- | --- | --- |
| 0 | 固定 `0x01` | 查询响应标签/版本 |
| 1 | 位域 | bit0 USB 就绪；bit1 Num Lock 正常（未收到主机 LED 报告时视为正常）；bit2 正在打字；bit3 错误；bit4 正在收包；bit5 BLE 已连接；bit6–7 保留为 0 |
| 2 | `0x01` 或 `0x02` | 当前编码模式：GBK 或 Unicode 十进制 |

例如 BLE 已连接、USB 就绪、Num Lock 正常、空闲且为 GBK 时，响应就是
`01 23 01`。代码在 `src/core/protocol.h` 用 `static_assert` 和黄金帧把长度、
标签、位域与模式锁住；旧 NUS 的 JSON 状态帧不会被这 3 字节替换。

### 3. 新旧 App 如何发现设备

- v0.5 Android 扫描的是名称片段 `BLE-Typer-S3`，连接后再取 NUS Service。
  默认 `esp32s3-st7735` 和别名保留该名称，所以旧 App 的自动发现、NUS RX/TX
  和状态显示都不变。其余新板型为了统一识别使用 `medpulse-HID`；旧 App 若要
  自动找到它们，需要给定环境覆盖 `BLE_ADVERTISED_NAME` 为旧名，或由调用方直接
  连接其 NUS 服务。
- v0.6 App 应扫描 Service UUID `4fafc201-...`，不依赖显示名；五个环境都会
  广播这个主 UUID，再用 JSON 的 `board` / `caps` 区分显示能力。
- 仓库里的旧微信小程序首轮按 NUS Service 过滤扫描；v0.6 为避免 31 字节广播
  包溢出，广播中优先放新主 UUID，所以旧小程序不保证自动发现默认板。它的 GATT
  NUS 服务仍完整存在，本次也没有改小程序代码。

## 默认 ST7735 板的兼容证据

原彩屏驱动整体迁入 `src/display/st7735_backend.inc`，绘制内容没有重写：

- 引脚仍为 SCLK=10、MOSI=11、CS=12、DC=13、RST=14、BL=21，SPI 40 MHz。
- 分辨率仍是 160×80，`X_OFFSET=1`、`Y_OFFSET=26`、`MADCTL=0x68`、
  `INVON=0x21`、RGB565、40 MHz；黑底、顶部 `BLE:WAIT/ON`、`GBK/UNI` 徽章、
  `USB:OK/--`、62×62 蓝色女仆 8 帧动画、右侧 NVS 自定义名字、百分比、进度条、
  Num Lock 红字告警和完成/停止/错误页面都保留。
- 默认 USB 描述仍是 `Open Source`、`ESP32-S3 BLE Text Keyboard`、
  `S3-BLE-TYPER-01`，键盘 HID 报告结构和原有毫秒节奏未改。
- `alt_encoding.h` 是单个共享头，包含 21,791 条严格 GBK 映射和同一套 Alt+小键盘
  时序编码。GBK 模式查严格码表并保留旧等价字策略；Unicode 模式把 BMP 标量
  （排除代理项）转成十进制 Alt 数字；换行/制表/退格仍走原来的特殊键路径。
- 主机检查脚本 `scripts/verify_firmware_contract.py` 会重新核对旧/新 UUID、
  两套 opcode、3 字节黄金帧、NVS 字面量、21,791 条 GBK 码表以及 63,488 个 BMP
  标量。本次输出为：

```text
PASS: legacy/v0.6 UUIDs and opcodes, 3-byte frame, NVS keys, 21791 strict GBK mappings, and 63,488 BMP Unicode scalars
```

## 代码分层

| 路径 | 责任 |
| --- | --- |
| `src/core/firmware_core.cpp` | 唯一的 BLE 状态机、32 KiB 缓冲、JSON/心跳、打字循环、USB 错误与 Num Lock 安全策略、显示模型 |
| `src/core/protocol.h/.cpp` | 两套 UUID/opcode、独立解码器、兼容静态断言、v0.6 3 字节帧 |
| `src/core/alt_encoding.h` | 所有板共享的 GBK/Unicode 编码与报告时序 |
| `src/hal/board_profile.h` | 板型、广播名、USB 描述和全部可覆盖引脚默认值 |
| `src/hal/display_backend.h` | 共享 `DisplayStatus` 与很薄的 `displayInit/render` 接口 |
| `src/display/*_backend.inc` | 只在对应宏下预处理进 `display_backend.cpp`；未选中的驱动没有独立目标文件，非 OLED 环境用 `lib_ignore = Wire` 不引入 I2C 库 |
| `src/hal/board_hal.h`、`src/platform/esp32s3/board_hal.cpp` | ESP32-S3 TinyUSB HID、主机 LED/Num Lock 事件 |
| `src/hal/ble_backend.h`、`src/platform/esp32s3/ble_backend.cpp` | ESP32-S3 Arduino BLE 服务/广播适配器，只把原始字节交给两个独立解码器 |
| `src/hal/settings_store.h`、`src/platform/esp32s3/settings_store.cpp` | 原 `ble_typer/name,mode` NVS 契约 |

## 本次构建记录

本机工具：`<CONDA_ENV_PATH>\Scripts\pio.exe`，
PlatformIO Core 6.2.0；每个环境先执行 `pio run -t clean -e <env>`，再执行题目要求的
`pio run -e <env>`。下表是清理后最终一轮的结果：

| 环境 | 退出码 | RAM | Flash | SUCCESS / 总耗时 | 产物 |
| --- | ---: | ---: | ---: | --- | --- |
| `esp32s3-st7735` | 0 | 82,268 / 327,680 B（25.1%） | 1,113,449 / 6,553,600 B（17.0%） | `[SUCCESS] Took 29.49 seconds`；00:00:29.488 | `.pio/build/esp32s3-st7735/firmware.bin` 和 `firmware.elf` |
| `esp32s3-headless` | 0 | 56,404 / 327,680 B（17.2%） | 1,032,385 / 3,145,728 B（32.8%） | `[SUCCESS] Took 31.19 seconds`；00:00:31.187 | `.pio/build/esp32s3-headless/firmware.bin` 和 `firmware.elf` |
| `esp32s3-xiao` | 0 | 56,148 / 327,680 B（17.1%） | 1,022,461 / 3,342,336 B（30.6%） | `[SUCCESS] Took 26.56 seconds`；00:00:26.564 | `.pio/build/esp32s3-xiao/firmware.bin` 和 `firmware.elf` |
| `esp32s3-oled` | 0 | 57,748 / 327,680 B（17.6%） | 1,047,157 / 3,145,728 B（33.3%） | `[SUCCESS] Took 28.58 seconds`；00:00:28.577 | `.pio/build/esp32s3-oled/firmware.bin` 和 `firmware.elf` |
| `dongle_s3_ble` | 0 | 82,268 / 327,680 B（25.1%） | 1,113,449 / 6,553,600 B（17.0%） | `[SUCCESS] Took 29.90 seconds`；00:00:29.904 | `.pio/build/dongle_s3_ble/firmware.bin` 和 `firmware.elf` |

这些大小是 PlatformIO 对各自分区上限的计算值：默认环境 16 MB Flash，
headless/OLED 4 MB，XIAO 8 MB。`firmware.bin` 与 `firmware.elf` 都实际生成。
脚本退出码与编译时间在最终报告中也会原样记录。

## 暂未加入矩阵的跨芯片候选

最终 `platformio.ini` 没有 `rp2040-picow`、`nrf52840-xiao` 或
`nrf52840-promicro`。没有把只下载成功或空草图能编译误写成整机支持。

- **RP2040 / Pico W**：在 git-ignored 的 `.pio/crosschip-probe` 里试了社区
  `https://github.com/maxgerhardt/platform-raspberrypi.git`、`board=rpipicow`。
  PlatformIO 实际安装成功：`raspberrypi@1.20.0+sha.b106a27`、
  `framework-arduinopico@1.60400.0+sha.5ff4b2e4`、`toolchain-rp2040-earlephilhower`
  `5.160100.260719`；空 Arduino 草图精确命令 `pio run -e rp2040-picow` 退出 0，
  耗时 382.93 秒。真正的 MedPulse 固件还没有 Arduino-Pico TinyUSB 键盘报告 HAL
  与 BTstack/cyw43 的 NUS/v0.6 GATT、通知、断线重广播适配器，因此该探头不能代表
  Track A 固件已支持 Pico W，未加入正式矩阵。
- **nRF52840**：试了官方 `nordicnrf52@11.1.0`、`board=xiaoblesense` 的空草图。
  PlatformIO 以退出码 1 报 `UnknownBoard: Unknown board ID 'xiaoblesense'`；该平台
  已安装的 board 列表里也没有 XIAO nRF52840 或 Pro Micro nRF52840。要支持它还得
  提供可信的板级 JSON 以及 Adafruit TinyUSB HID、Bluefruit BLE、掉电保存和通知
  适配，并让真实固件编译通过，本次没有把未验证名称写进 `platformio.ini`。

后续如果补这两套平台 HAL，应新增对应的 `src/platform/rp2040`、
`src/platform/nrf52` 适配器和真实 `pio run -e ...` 记录后再加入本表。
