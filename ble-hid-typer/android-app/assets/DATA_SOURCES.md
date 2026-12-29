# MedPulse-HID v0.5 离线中文医学资料库数据来源与增量更新说明

> 更新日期：2026-12-28  
> 适用分支：`feat/v05-medical-kb-update`  
> 适用模块：`ble-hid-typer/android-app/assets/{drugdb,kb}`、`ble-hid-typer/android-app/preview_data.js`

---

## 1. 数据合规与隐私原则

本次 v0.5 离线资料库增量更新严格遵循以下原则：

1. **真实公开可溯源**：仅采用经人工核实可访问、来源清晰、非侵权的开源项目及中国国家医疗保障局（NHSA）、国家卫生健康委员会（NHC）公开发布的官方规范性文件。
2. **零真实患者隐私**：所有病历范文均基于临床诊疗规范与教学示教场景构造，统一采用占位符脱敏（`XXX`、`XX省XX市`、`2026-XX-XX`），经脚本全量扫描确认 0 真实姓名/手机号/身份证号/真实住院号，0 敏感密钥或 API Token。
3. **严格向后兼容**：完整保留基线 19,900 种药品、23 科室 1,113 种疾病及 `fanwen.json` 的 5 大类×6 份（共 30 份）结构契约，100% 兼容 `OfflineDataRepo.java`（20 分片 `Math.abs(Integer.parseInt(id)) % 20`）与 `TemplateCatalogLogic.java` / `Wave1BTests.java`。

---

## 2. 实际采用的数据源清单（2023–2026）

| 序号 | 数据源名称 | 核实 URL | 版本 / 更新时间 | 开源协议 / 法律属性 | 本次提取与用途 |
|---|---|---|---|---|---|
| 1 | **baiyun200/medicine**（国家医保药品目录结构化 JSON 库） | https://github.com/baiyun200/medicine | 2024 版医保目录数据（仓库最后提交 `2025-07-04`） | MIT License（仓库 README 声明） | 提取 `medicine_data.json` 及 `src/协议西药.json`、`src/协议中成药.json`、`src/竞价药品部分.json` 中基线缺失的国谈创新西药、国谈中成药与竞价药品（名称、ATC 分类、医保支付标准与限定支付范围） |
| 2 | **docrealm/catalog-insurance-medicines**（国家医保局历年医保/商保目录官方 PDF 归档） | https://github.com/docrealm/catalog-insurance-medicines | 2025/2026 版目录（仓库最后提交 `2026-11-15`，收录 2026 年 11 月 13 日印发目录） | 中国国家机关公开发布的规范性文件（依据《著作权法》第五条属于公有领域官方文件） | 提取《国家基本医疗保险、生育保险和工伤保险药品目录（2026年）》协议期内谈判药品（西药 450 种、中成药 65 种）与竞价药品（16 种）中的新增临床高频创新药及经典名方颗粒，以及《商业健康保险创新药品目录（2026版）》全部 28 种高价值创新药（含 CAR-T、抗 Aβ 单抗、核药、罕见病基因/酶替代疗法等） |
| 3 | **hint-lab/chinese-medical-kg**（中文医学本体标准化系统） | https://github.com/hint-lab/chinese-medical-kg | 2025 版（仓库最后提交 `2025-11-18`） | MIT License | 提取 `data/国家临床版2.0疾病诊断编码（ICD-10）.xlsx`（35,862 条国家临床版 2.0 ICD-10 诊断编码与标准中文病名）及 `data/国家药品编码本位码信息（进口药品）.xlsx`（3,141 条 NMPA 进口药品注册信息），用于 `disease_kb.json` 病名与编码核验及药品标准名称交叉核对 |
| 4 | **国家卫生健康委员会（NHC）及中华医学会/CSCO 2023–2026 公开临床诊疗规范与《病历书写基本规范》** | https://www.nhc.gov.cn/ （医政司公开指南及政策文件） | 2023–2026 公开官方版本（《病历书写基本规范》卫医政发〔2010〕11号及 2023–2025 重点单病种/罕见病指南） | 官方公开行政规范性文件与公共循证指南摘要 | 用于 `disease_kb.json` 新增 65 个高频/指南细分病种及 6 个重点慢病指南要点刷新（涵盖《肥胖症诊疗指南（2024）》《原发性肝癌诊疗指南（2024）》《软骨发育不全等86个罕见病诊疗指南（2025）》《中国高血压防治指南（2024）》《中国心衰指南2024》《中国2型糖尿病指南（2024）》《中国急性缺血性卒中诊治指南2023》《儿童肺炎支原体肺炎诊疗指南（2023）》等），并全面升级 `fanwen.json` 30 份中西医结合住院病历范文 |

---

## 3. 已调研但未直接采用（或仅作线索参考）的候选项说明

| 仓库 / 项目 | URL | 核实状态（时间 / 协议） | 未直接采用原因 |
|---|---|---|---|
| `nuolade/disease-kb` | https://github.com/nuolade/disease-kb | 最后提交 `2020-12-23`，Apache-2.0 | 数据构建于 2020 年，早于本次 2023–2026 增量目标窗口，且原始 `medical.json` 体积约 47 MB，仅作结构参考未直接并入 |
| `GanjinZero/awesome_Chinese_medical_NLP` | https://github.com/GanjinZero/awesome_Chinese_medical_NLP | 最后提交 `2024-01-17`，无显式 LICENSE 文件 | 属中文医学 NLP 资源导航合集（Awesome List），仅用于调研发现上游数据源 |
| `FreedomIntelligence/CMB` | https://github.com/FreedomIntelligence/CMB | 最后提交 `2025-03-27`，Apache-2.0（NAACL 2024） | 主体为医学考试与临床评测基准题目，非结构化药品/疾病参考库，未直接导入离线三库 |
| `FreedomIntelligence/Huatuo-26M` | https://github.com/FreedomIntelligence/Huatuo-26M | 最后提交 `2024-03-14`，仓库无显式 LICENSE 文件 | 主体为大规模互联网医疗问答语料（26M），协议边界不明确且不适合打包进轻量移动端离线库 |
| `king-yyf/CMeKG_tools` | https://github.com/king-yyf/CMeKG_tools | 最后提交 `2023-11-03`，MIT | 仅包含 CWS/NER/RE 模型代码与少量示例样本，不含完整公开知识图谱数据文件 |
| `openmedlab/Awesome-Medical-Dataset` | https://github.com/openmedlab/Awesome-Medical-Dataset | 最后提交 `2026-10-02`，无显式 LICENSE 文件 | 属医学数据集索引导航页，仅用于调研核实 |

---

## 4. 更新前后数据与体积统计对比

| 指标 | 更新前（基线 `ace1b138`） | 更新后（v0.5） | 变化量 |
|---|---|---|---|
| **离线药品总数**（`drug-index.json`） | 19,900 | **20,031** | **+131**（覆盖 2024–2026 国谈西药/中成药、2026 商保创新药、经典名方颗粒；已自动去重 34 条基线已有品种） |
| **药品详情分片数**（`drug-detail-00..19.json.gz`） | 20 | **20** | 保持 20 分片不变（`abs(int(id)) % 20`，0 悬空引用） |
| **临床病种科室数**（`disease_kb.json`） | 23 | **23** | 保持 23 科室不变 |
| **临床病种总数**（`disease_kb.json`） | 1,113 | **1,178** | **+65 新增病种**（另刷新 6 个重点慢病 2023–2025 指南要点） |
| **规范病历范文数**（`fanwen.json`） | 5 大类 × 6 = 30 | **5 大类 × 6 = 30** | 遵循 `Wave1BTests.java` 严格 5×6 契约；全部 30 份升级为 2023–2026 指南对齐、统一 `【分段头】` 格式的多专科中西医结合范文，彻底清除旧版 `\f` 附表残留、乱缩进与残缺括号 |
| └─ 入院记录 / 首次病程 / 日常病程 / 主任查房 / 出院记录 | 6 / 6 / 6 / 6 / 6 | **6 / 6 / 6 / 6 / 6** | 覆盖心内科（冠心病/HFrEF）、神经内科（急性脑梗死）、呼吸内科（AECOPD）、内分泌科（T2DM+DKD）、消化内科（GERD+Hp）6 份完整住院病历 |
| **`preview_data.js` 预览快照** | 80 药 / 184 病种 / 30 范文（1,036,717 B） | **100 药 / 184 病种 / 30 范文（1,083,311 B）** | +20 条 2024–2026 新药展示，`totalDrugs`/`totalDiseases`/`fanwen` 100% 同步 |
| **`assets/` 数据文件总大小**（`drugdb/` + `kb/`，不含本文档） | 32,482,114 字节（30.9774 MB） | **32,351,111 字节（30.8524 MB）** | **-131,003 字节（-0.1249 MB）**（新增内容经确定性 gzip level-9 重压缩后体积反降，含本文档整体亦低于基线且远低于 +5 MB 上限） |
| **APK 构建体积**（`BLE-Typer-S3.apk`） | 29,358,362 字节（27.9983 MB） | **29,366,622 字节（28.0062 MB）** | **+8,260 字节（+0.0079 MB）**，`apksigner verify` 通过（v2/v3） |

---

## 5. 可复现脚本与校验命令

所有数据合并、分片与完整性校验脚本均位于 `ble-hid-typer/scripts/`，支持幂等重复执行：

- `ble-hid-typer/scripts/drug_updates_v05.py`：2023–2026 增量药品清洗数据模块
- `ble-hid-typer/scripts/disease_updates_v05.py`：2023–2026 增量病种与指南刷新数据模块
- `ble-hid-typer/scripts/fanwen_v05.py`：升级版 5×6 规范病历范文数据模块
- `ble-hid-typer/scripts/update_medical_kb.py`：一键幂等合并三库、重生成分片并同步 `preview_data.js`
- `ble-hid-typer/scripts/verify_medical_kb.py`：全量 UTF-8/BOM、Schema、20 分片解压与 0 悬空引用、0 Markdown、0 隐私/密钥、体积红线校验

```powershell
# 1. 执行幂等增量更新
python -B ble-hid-typer/scripts/update_medical_kb.py

# 2. 执行全量完整性与合规校验
python -B ble-hid-typer/scripts/verify_medical_kb.py

# 3. 校验 preview_data.js 语法合法性
node --check ble-hid-typer/android-app/preview_data.js

# 4. 运行全部纯 Java 单元测试（102/102）
powershell -ExecutionPolicy Bypass -File ble-hid-typer/android-app/test_runner.ps1
```
