# -*- coding: utf-8 -*-
"""
Curated 2023-2026 clinical disease incremental dataset and guideline updates for MedPulse-HID v0.5.

Data provenance:
1. hint-lab/chinese-medical-kg (MIT License, updated 2025-11-18):
   - data/国家临床版2.0疾病诊断编码（ICD-10）.xlsx (35,862 official National Clinical v2.0 ICD-10 entries)
2. Official NHC & Chinese specialty clinical guidelines (2023-2026):
   - 《肥胖症诊疗指南（2024年版）》、国家卫健委《软骨发育不全等86个罕见病病种诊疗指南（2025年版）》、
     《原发性肝癌诊疗指南（2024年版）》、《中国高血压防治指南（2024年修订版）》、
     《中国心力衰竭诊断和治疗指南2024》、《中国2型糖尿病防治指南（2024年版）》、
     《中国急性缺血性卒中诊治指南2023》、《慢性阻塞性肺疾病诊治指南（2021/2024更新）》、
     《儿童肺炎支原体肺炎诊疗指南（2023年版）》等公开官方诊疗规范。

Schema matches assets/kb/disease_kb.json exactly:
{
  "wm": str,
  "tcm": [{"id": str, "name": str, "alias": [str], "syndromes": [str]}],
  "aliases": [str],
  "oncoKey": str | None,
  "oncoRegimens": int,
  "medRegimens": int,
  "hasOrders": bool,
  "hasPath": bool,
  "completeness": str
}
"""

# New high-frequency 2023-2026 clinical diseases & updated guideline sub-entities mapped to existing 23 departments.
NEW_DISEASES_BY_DEPT = {
    "心血管系统": [
        {
            "wm": "射血分数保留的心力衰竭",
            "tcm": [{"id": "xinshuaibing", "name": "心衰病", "alias": ["HFpEF"], "syndromes": ["气虚血瘀证", "痰瘀互结证", "气阴两虚证", "阳虚水泛证"]}],
            "aliases": ["HFpEF", "左室射血分数保留心衰"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "2024中国心衰指南｜LVEF≥50%+结构/舒张异常+利钠肽升高；一线推荐SGLT2i（达格列净/恩格列净）+利尿剂+共病管理（可考虑ARNI/非奈利酮）"
        },
        {
            "wm": "射血分数轻度降低的心力衰竭",
            "tcm": [{"id": "xinshuaibing", "name": "心衰病", "alias": ["HFmrEF"], "syndromes": ["气虚血瘀证", "气阴两虚证", "阳虚水泛证"]}],
            "aliases": ["HFmrEF", "射血分数中间值心衰"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "2024中国心衰指南｜LVEF 41%-49%；核心推荐SGLT2i（Ⅰ类），并可联合ARNI/ACEI/ARB、β阻滞剂及MRA改善预后"
        },
        {
            "wm": "梗阻性肥厚型心肌病",
            "tcm": [{"id": "xiongbi", "name": "胸痹心痛病", "alias": ["oHCM"], "syndromes": ["气阴两虚证", "气滞血瘀证", "痰瘀痹阻证"]}],
            "aliases": ["oHCM", "肥厚型心肌病"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:I42.100｜2023-2025指南：β阻滞剂/非二氢吡啶CCB一线控制症状，心肌肌球蛋白抑制剂（玛伐凯泰/阿夫凯泰）显著降低LVOT压差并改善心功能"
        },
        {
            "wm": "转甲状腺素蛋白淀粉样变性心肌病",
            "tcm": [{"id": "xinshuaibing", "name": "心衰病", "alias": ["ATTR-CM"], "syndromes": ["心肾阳虚证", "气虚血瘀证", "痰瘀互结证"]}],
            "aliases": ["ATTR-CM", "心脏淀粉样变"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024-2025罕见心血管指南｜PYP核素显像+轻链排除确诊；氯苯唑酸（TTR稳定剂）显著降低心血管死亡及住院风险"
        },
        {
            "wm": "肺动脉高压",
            "tcm": [{"id": "chuanzheng", "name": "喘证", "alias": ["PAH", "肺胀"], "syndromes": ["气虚血瘀证", "痰瘀阻肺证", "心肾阳虚证"]}],
            "aliases": ["PAH", "特发性肺动脉高压"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "ICD-10:I27.200x012｜右心导管mPAP>20mmHg确诊；内皮素受体拮抗剂+PDE5i/sGC激动剂联合靶向治疗，难治PAH可联用索特西普或前列环素类"
        },
        {
            "wm": "肺血栓栓塞症",
            "tcm": [{"id": "xiongbi", "name": "胸痹", "alias": ["PTE", "肺栓塞"], "syndromes": ["瘀血阻肺证", "气脱危证", "气虚血瘀证"]}],
            "aliases": ["肺栓塞", "PTE", "PE"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "ICD-10:I26.900x003｜CTPA确诊+危险度分层（高/中/低危）；高危溶栓，中低危首选NOAC（利伐沙班/阿哌沙班/艾多沙班）或低分子肝素规范抗凝"
        }
    ],
    "呼吸系统": [
        {
            "wm": "特发性肺纤维化",
            "tcm": [{"id": "feiwei", "name": "肺痿", "alias": ["IPF"], "syndromes": ["肺肾气阴两虚证", "痰瘀阻络证", "肺脾气虚证"]}],
            "aliases": ["IPF", "特发性间质性肺炎"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:J84.100x012｜HRCT呈典型UIP表现；核心抗纤维化药物为尼达尼布或吡非尼酮，配合氧疗、肺康复及预防急性加重"
        },
        {
            "wm": "阻塞性睡眠呼吸暂停低通气综合征",
            "tcm": [{"id": "hanmian", "name": "鼾症", "alias": ["OSAHS", "OSA"], "syndromes": ["痰湿内阻证", "脾虚痰瘀证", "气虚血瘀证"]}],
            "aliases": ["OSAHS", "睡眠呼吸暂停综合征"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:G47.300x037｜多导睡眠监测AHI≥5次/h伴症状确诊；一线无创正压通气（CPAP）+减重管理（肥胖伴OSA可评估替尔泊肽等GLP-1/GIP减重获益）"
        },
        {
            "wm": "急性呼吸窘迫综合征",
            "tcm": [{"id": "baochuan", "name": "暴喘", "alias": ["ARDS"], "syndromes": ["热毒闭肺证", "腑实热结证", "阳脱危证"]}],
            "aliases": ["ARDS"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "ICD-10:J80.x00x002｜2023全球ARDS新定义纳入高流量氧疗与SpO2/FiO2；核心策略为小潮气量肺保护通气（6ml/kg）、俯卧位通气（≥12-16h/d）及保守液体管理"
        },
        {
            "wm": "重度嗜酸粒细胞性哮喘",
            "tcm": [{"id": "xiaobing", "name": "哮病", "alias": ["SEA"], "syndromes": ["风痰哮证", "热哮证", "肺肾两虚证"]}],
            "aliases": ["SEA", "2型炎症重度哮喘"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "GINA 2024-2025｜血嗜酸粒细胞≥300/μL且中高剂量ICS-LABA控制不佳者，规范加用抗IL-4Rα（度普利尤）、抗IL-5/5R（美泊利/本瑞利）或抗TSLP（特泽利尤）单抗"
        },
        {
            "wm": "支气管扩张症伴铜绿假单胞菌感染",
            "tcm": [{"id": "feiyong", "name": "肺痈", "alias": ["支扩合并铜绿定植"], "syndromes": ["痰热壅肺证", "肺阴亏虚证", "气阴两虚证"]}],
            "aliases": ["支气管扩张合并铜绿假单胞菌定植"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024中国支扩专家共识｜气道廓清为核心，铜绿假单胞菌清除/维持期可选用妥布霉素吸入溶液联合大环内酯类长期抗炎管理"
        }
    ],
    "消化系统": [
        {
            "wm": "代谢相关脂肪性肝病",
            "tcm": [{"id": "ganpi", "name": "肝癖", "alias": ["MASLD", "NAFLD"], "syndromes": ["肝郁脾虚证", "痰湿内阻证", "湿热蕴结证", "痰瘀互结证"]}],
            "aliases": ["MASLD", "非酒精性脂肪性肝病", "MAFLD"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024中华医学会肝病学分会MASLD指南｜更名替代NAFLD；FIB-4与瞬时弹性成像分层评估纤维化，基石为减重7%-10%+代谢管理（合并T2DM/肥胖优先SGLT2i/GLP-1RA）"
        },
        {
            "wm": "幽门螺杆菌相关性胃炎",
            "tcm": [{"id": "weiwantong", "name": "胃脘痛", "alias": ["Hp感染"], "syndromes": ["脾胃湿热证", "肝胃郁热证", "脾胃虚弱证"]}],
            "aliases": ["幽门螺杆菌感染", "Hp相关性胃炎"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "2022/2024第六次全国Hp共识｜13C/14C呼气试验确诊；推荐铋剂四联14日方案或高剂量P-CAB（伏诺拉生/凯普拉生）联合阿莫西林双联14日根除方案"
        },
        {
            "wm": "原发性胆汁性胆管炎",
            "tcm": [{"id": "huangdan", "name": "黄疸", "alias": ["PBC", "胁痛"], "syndromes": ["肝胆湿热证", "肝郁脾虚证", "肝肾阴虚证", "瘀血阻络证"]}],
            "aliases": ["PBC", "原发性胆汁性肝硬化"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2023-2025胆汁淤积肝病指南｜AMA-M2阳性+ALP升高诊断；一线熊去氧胆酸（UDCA 13-15mg/kg/d），应答不佳者加用贝特类（非诺贝特/苯扎贝特）"
        },
        {
            "wm": "短肠综合征",
            "tcm": [{"id": "xiexie", "name": "泄泻", "alias": ["SBS", "虚劳"], "syndromes": ["脾胃虚弱证", "脾肾阳虚证", "气血两亏证"]}],
            "aliases": ["SBS", "肠衰竭"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2025罕见病诊疗指南｜规范肠外营养支持+肠道康复管理，依赖肠外营养的稳定患者可评估GLP-2类似物（替度格鲁肽）减少肠外营养依赖"
        }
    ],
    "血液·内分泌·风湿": [
        {
            "wm": "肥胖症",
            "tcm": [{"id": "feipang", "name": "肥胖病", "alias": ["代谢性肥胖"], "syndromes": ["胃热火郁证", "痰湿内盛证", "气郁血瘀证", "脾虚不运证", "脾肾阳虚证"]}],
            "aliases": ["单纯性肥胖", "代谢性肥胖症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "国家卫健委《肥胖症诊疗指南（2024年版）》｜中国BMI≥28.0诊断肥胖；多学科分级干预，生活方式为基础，符合指征选用GLP-1RA/双靶点激动剂（司美格鲁肽/替尔泊肽/玛仕度肽）或代谢手术"
        },
        {
            "wm": "代谢综合征",
            "tcm": [{"id": "feipang", "name": "痰浊病", "alias": ["MS"], "syndromes": ["痰湿内阻证", "脾虚湿盛证", "痰瘀互结证"]}],
            "aliases": ["MS", "胰岛素抵抗综合征"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:E16.803｜腹型肥胖+高血压+高血糖+高TG/低HDL-C聚集；综合强化减重、调脂、控压、控糖与心肾代谢风险评估"
        },
        {
            "wm": "原发免疫性血小板减少症",
            "tcm": [{"id": "zidian", "name": "紫癜病", "alias": ["ITP", "血证"], "syndromes": ["血热妄行证", "阴虚火旺证", "气不摄血证", "瘀血内阻证"]}],
            "aliases": ["ITP", "免疫性血小板减少症", "特发性血小板减少性紫癜"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "2024中国ITP指南｜一线糖皮质激素±IVIG；二线首选TPO-RA（海曲泊帕/艾曲泊帕/阿伐曲泊帕/罗普司亭）、重组人TPO或利妥昔单抗"
        },
        {
            "wm": "阵发性睡眠性血红蛋白尿症",
            "tcm": [{"id": "xuelao", "name": "虚劳", "alias": ["PNH", "尿血"], "syndromes": ["气血两虚证", "脾肾阳虚证", "湿热瘀阻证"]}],
            "aliases": ["PNH"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2025罕见病诊疗指南｜流式FLAER确诊；靶向补体抑制剂（依库珠单抗、口服补体B因子抑制剂伊普可泮/兰诺可泮）显著控制溶血与血栓风险"
        },
        {
            "wm": "ANCA相关性血管炎",
            "tcm": [{"id": "maibi", "name": "脉痹", "alias": ["AAV"], "syndromes": ["热毒炽盛证", "瘀血阻络证", "脾肾气阴两虚证"]}],
            "aliases": ["AAV", "显微镜下多血管炎", "肉芽肿性多血管炎"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:M31.802｜2024 KDIGO/EULAR指南：糖皮质激素快速减量联合利妥昔单抗或环磷酰胺诱导缓解，评估肺肾受累及感染预防"
        },
        {
            "wm": "IgG4相关性疾病",
            "tcm": [{"id": "zhengjia", "name": "癥瘕", "alias": ["IgG4-RD"], "syndromes": ["痰瘀互结证", "湿热蕴结证", "气阴两虚证"]}],
            "aliases": ["IgG4-RD"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024-2025国际共识｜血清IgG4升高+特征性席纹状纤维化病理；糖皮质激素为一线诱导，复发/难治者可联合免疫抑制剂或抗CD19单抗（伊奈利珠单抗）"
        },
        {
            "wm": "原发性骨髓纤维化",
            "tcm": [{"id": "jiju", "name": "积聚", "alias": ["PMF", "虚劳"], "syndromes": ["气虚血瘀证", "痰瘀互结证", "脾肾两虚证"]}],
            "aliases": ["PMF", "骨髓纤维化"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024中国骨髓纤维化指南｜JAK2/CALR/MPL驱动基因+DIPSS/MIPSS70危险分层；中高危首选JAK抑制剂（芦可替尼/吉卡昔替尼/贝泽昔替尼）缩脾改善症状"
        },
        {
            "wm": "戈谢病",
            "tcm": [{"id": "jiju", "name": "积聚", "alias": ["GD"], "syndromes": ["脾肾亏虚证", "气滞血瘀证", "气血两亏证"]}],
            "aliases": ["GD", "葡萄糖脑苷脂酶缺乏症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:E75.201｜2025罕见病诊疗指南：酶活性+GBA基因确诊；标准治疗为酶替代疗法（维拉苷酶β/伊米苷酶）或口服底物减少疗法（艾格司他）"
        },
        {
            "wm": "法布雷病",
            "tcm": [{"id": "bizheng", "name": "痹证", "alias": ["Fabry病"], "syndromes": ["肝肾阴虚证", "瘀血阻络证", "脾肾阳虚证"]}],
            "aliases": ["Fabry病", "α-半乳糖苷酶A缺乏症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2025罕见病诊疗指南｜GLA基因及酶活性确诊，累及心肾神经；早期启动阿加糖酶α/β酶替代治疗并保护心肾功能"
        },
        {
            "wm": "血友病",
            "tcm": [{"id": "xuezheng", "name": "血证", "alias": ["A型血友病", "B型血友病"], "syndromes": ["血热妄行证", "脾不统血证", "瘀血阻络证"]}],
            "aliases": ["甲型血友病", "乙型血友病", "凝血因子Ⅷ/Ⅸ缺乏症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "2024-2026中国血友病指南｜倡导规律预防治疗替代按需止血；涵盖重组凝血因子、非因子预防（艾美赛珠/马塔西/芬妥司兰钠）及血友病B基因治疗（波哌达可基）"
        }
    ],
    "泌尿系统": [
        {
            "wm": "慢性肾脏病",
            "tcm": [{"id": "shenshuai", "name": "慢性肾衰病", "alias": ["CKD", "水肿"], "syndromes": ["脾肾气虚证", "脾肾阳虚证", "气阴两虚证", "湿浊瘀阻证"]}],
            "aliases": ["CKD", "慢性肾脏病1-5期"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "KDIGO 2024 CKD指南｜eGFR与UACR双维分期；核心肾脏保护为RASi+SGLT2i（eGFR≥20即可启动），合并T2DM蛋白尿加用非奈利酮，严格控压降尿蛋白"
        },
        {
            "wm": "慢性肾脏病相关性贫血",
            "tcm": [{"id": "xuelao", "name": "肾性血劳", "alias": ["肾性贫血"], "syndromes": ["脾肾气虚证", "气血两虚证", "脾肾阳虚证"]}],
            "aliases": ["肾性贫血", "CKD贫血"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:N18.002+D63.8*｜铁储备评估优先，可选长效ESA（培莫沙肽/达依泊汀α）或口服HIF-PHI（罗沙司他/恩那度司他），目标Hb 100-120g/L"
        },
        {
            "wm": "原发性膜性肾病",
            "tcm": [{"id": "shuizhong", "name": "水肿", "alias": ["pMN"], "syndromes": ["脾肾阳虚证", "湿热瘀阻证", "气阴两虚证"]}],
            "aliases": ["pMN", "特发性膜性肾病"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024 KDIGO肾小球病指南｜血清抗PLA2R抗体联合肾活检分层评估；中高危患者推荐抗CD20单抗（利妥昔单抗/奥妥珠单抗β）或CNI方案，注意预防血栓"
        },
        {
            "wm": "C3肾小球病",
            "tcm": [{"id": "shuizhong", "name": "水肿", "alias": ["C3G"], "syndromes": ["脾肾气虚证", "湿热内蕴证", "瘀血阻络证"]}],
            "aliases": ["C3G", "致密物沉积病"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2025罕见肾病指南｜补体旁路途径异常激活所致；基础RASi+免疫抑制外，2026医保已纳入靶向补体B因子口服抑制剂（伊普可泮）降低蛋白尿"
        }
    ],
    "神经系统": [
        {
            "wm": "视神经脊髓炎谱系疾病",
            "tcm": [{"id": "weizheng", "name": "痿证", "alias": ["NMOSD", "青盲"], "syndromes": ["湿热浸淫证", "肝肾阴虚证", "气虚血瘀证"]}],
            "aliases": ["NMOSD", "视神经脊髓炎"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:G36.000x002｜AQP4-IgG确诊；急性期大剂量激素冲击±血浆置换，缓解期防复发首选抗IL-6R（萨特利珠）或抗CD19/CD20（伊奈利珠/奥妥珠β）靶向单抗"
        },
        {
            "wm": "肌萎缩侧索硬化",
            "tcm": [{"id": "weizheng", "name": "痿证", "alias": ["ALS", "渐冻症"], "syndromes": ["脾胃虚弱证", "肝肾亏虚证", "气虚血瘀证"]}],
            "aliases": ["ALS", "运动神经元病", "肌萎缩侧索硬化症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:G12.201｜2025罕见病指南：利鲁唑/依达拉奉为基础，SOD1基因突变者可评估鞘内靶向ASO（托夫生），强调呼吸无创通气与营养多学科支持"
        },
        {
            "wm": "脊髓性肌萎缩症",
            "tcm": [{"id": "weizheng", "name": "痿证", "alias": ["SMA", "五迟五软"], "syndromes": ["脾肾两虚证", "肝肾不足证", "气血亏虚证"]}],
            "aliases": ["SMA", "5q脊髓性肌萎缩症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2025罕见病诊疗指南｜SMN1基因缺失/突变确诊；医保已覆盖鞘内诺西那生钠及口服利司扑兰疾病修正治疗，联合康复与脊柱呼吸管理"
        },
        {
            "wm": "遗传性转甲状腺素蛋白淀粉样变性多发性神经病",
            "tcm": [{"id": "weizheng", "name": "痿证", "alias": ["ATTRv-PN", "麻木"], "syndromes": ["气虚血瘀证", "脾肾阳虚证", "痰瘀阻络证"]}],
            "aliases": ["ATTRv-PN", "家族性淀粉样多发性神经病"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2025罕见病诊疗指南｜TTR基因突变+周围神经/自主神经受累；尽早启动基因沉默药物（依普隆特生钠等）或TTR稳定剂延缓神经病进展"
        },
        {
            "wm": "阿尔茨海默病轻度认知障碍",
            "tcm": [{"id": "jianwang", "name": "健忘", "alias": ["AD-MCI", "痴呆"], "syndromes": ["髓海不足证", "脾肾两虚证", "痰浊蒙窍证", "瘀血内阻证"]}],
            "aliases": ["AD-MCI", "早期阿尔茨海默病"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024中国AD生物标志物与DMT指南｜Aβ PET/CSF确认病理；早期MCI/轻度痴呆可评估抗Aβ单抗（仑卡奈单抗/多奈单抗）疾病修正治疗并规范监测MRI ARIA"
        },
        {
            "wm": "良性阵发性位置性眩晕",
            "tcm": [{"id": "xuanyun", "name": "眩晕病", "alias": ["BPPV", "耳石症"], "syndromes": ["痰湿中阻证", "肝阳上亢证", "气血亏虚证"]}],
            "aliases": ["BPPV", "耳石症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "ICD-10:H81.100x001｜Dix-Hallpike或Roll-Test变位试验确诊；首选规范耳石手法复位（Epley/Barbecue法），不常规长期使用前庭抑制剂"
        },
        {
            "wm": "发作性睡病",
            "tcm": [{"id": "duomei", "name": "多寐", "alias": ["嗜睡病"], "syndromes": ["脾虚湿盛证", "心脾两虚证", "阳气虚衰证"]}],
            "aliases": ["发作性睡病1型", "发作性睡病2型"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2023中国发作性睡病诊治指南｜PSG+MSLT及脑脊液下丘脑分泌素-1检测确诊；一线促醒及抗猝倒药物纳入医保（替洛利生等）联合规律日间小睡"
        }
    ],
    "精神心理科": [
        {
            "wm": "抑郁障碍",
            "tcm": [{"id": "yuzheng", "name": "郁证", "alias": ["抑郁症"], "syndromes": ["肝气郁结证", "心脾两虚证", "气阴两虚证", "肝郁脾虚证"]}],
            "aliases": ["抑郁症", "重性抑郁障碍", "MDD"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "ICD-10:F32/F33｜中国抑郁障碍防治指南：评估自杀风险与PHQ-9/HAMD，一线SSRI/SNRI/多靶点抗抑郁药（如托鲁地文拉法辛）联合CBT，轻中度可辅以疏肝安神中药"
        },
        {
            "wm": "广泛性焦虑障碍",
            "tcm": [{"id": "yuzheng", "name": "郁证", "alias": ["GAD", "惊悸"], "syndromes": ["肝郁化火证", "心胆气虚证", "痰热扰神证"]}],
            "aliases": ["GAD", "焦虑症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:F41.100｜GAD-7/HAMA评估；一线SSRI/SNRI（艾司西酞普兰/度洛西汀/文拉法辛）+认知行为治疗，避免长期单用苯二氮卓类导致依赖"
        },
        {
            "wm": "失眠障碍",
            "tcm": [{"id": "bumei", "name": "不寐", "alias": ["慢性失眠"], "syndromes": ["心肝血虚证", "阴虚火旺证", "心脾两虚证", "痰热扰心证", "肝火扰心证"]}],
            "aliases": ["慢性失眠障碍", "原发性失眠"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "《中国成人失眠诊断与治疗指南（2023版）》｜一线首选失眠认知行为治疗（CBT-I）；药物按表型选用DORA（达利雷生）、新型GABA调节剂（地达西尼）或非苯二氮卓类"
        },
        {
            "wm": "注意缺陷多动障碍",
            "tcm": [{"id": "duodong", "name": "儿童多动症", "alias": ["ADHD"], "syndromes": ["肝肾阴虚证", "心脾两虚证", "痰火内扰证"]}],
            "aliases": ["ADHD", "多动症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024中国ADHD诊疗指南｜≥6岁综合行为干预联合药物治疗（哌甲酯缓释剂、托莫西汀及医保新纳右哌甲酯/胍法辛缓释片），定期监测身高体重与心率血压"
        },
        {
            "wm": "孤独症谱系障碍",
            "tcm": [{"id": "wuchi", "name": "童昏", "alias": ["ASD", "自闭症"], "syndromes": ["肝肾亏虚证", "心脾两虚证", "痰蒙清窍证"]}],
            "aliases": ["ASD", "自闭症谱系障碍"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": False, "hasPath": False,
            "completeness": "国家卫健委儿童孤独症筛查干预规范｜早筛早诊，核心以结构化教育、言语社交及行为康复训练为主，合并严重激越/攻击行为时专科评估辅助用药"
        }
    ],
    "皮肤科": [
        {
            "wm": "斑块状银屑病",
            "tcm": [{"id": "baibi", "name": "白疕", "alias": ["寻常型银屑病"], "syndromes": ["血热证", "血瘀证", "血燥证", "湿热蕴结证"]}],
            "aliases": ["中重度斑块状银屑病", "寻常型银屑病"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "ICD-10:L40.001｜2023中国银屑病诊疗指南：PASI/DLQI分层，中重度推荐抗IL-17（司库奇尤/依奇珠/比奇珠）、抗IL-23（古塞奇尤）或口服TYK2抑制剂（氘可来昔替尼）"
        },
        {
            "wm": "泛发性脓疱型银屑病",
            "tcm": [{"id": "baibi", "name": "脓疱白疕", "alias": ["GPP"], "syndromes": ["热毒炽盛证", "湿热蕴毒证", "气阴两伤证"]}],
            "aliases": ["GPP"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024中国GPP诊治共识｜危重炎症性皮肤病，抗IL-36R单抗（佩索利单抗）已纳入医保，可快速清除脓疱并降低全身炎症与继发感染风险"
        },
        {
            "wm": "中重度特应性皮炎",
            "tcm": [{"id": "siwanfeng", "name": "四弯风", "alias": ["AD"], "syndromes": ["湿热浸淫证", "脾虚湿蕴证", "血虚风燥证"]}],
            "aliases": ["AD", "特应性皮炎"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "2024中国特应性皮炎指南｜EASI/瘙痒NRS评分管理；润肤修复为基础，中重度一线系统靶向药物为抗IL-4Rα单抗（度普利尤/司普奇拜）或口服JAK1抑制剂（乌帕替尼/阿布昔替尼/艾玛昔替尼）"
        },
        {
            "wm": "慢性自发性荨麻疹",
            "tcm": [{"id": "yinzhen", "name": "瘾疹", "alias": ["CSU"], "syndromes": ["风热犯表证", "风寒束表证", "血虚风燥证", "胃肠湿热证"]}],
            "aliases": ["CSU", "慢性荨麻疹"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2023-2025荨麻疹指南｜二代非镇静抗组胺药标准/加量控制不佳者，规范升级加用抗IgE单抗（奥马珠单抗）"
        },
        {
            "wm": "大疱性类天疱疮",
            "tcm": [{"id": "tianpaochuang", "name": "天疱疮", "alias": ["BP"], "syndromes": ["湿热毒蕴证", "脾虚湿盛证", "气阴两虚证"]}],
            "aliases": ["BP"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2025-2026自身免疫大疱病进展｜抗BP180/BP230抗体及免疫荧光确诊；外用强效激素/系统激素外，度普利尤单抗已获批并纳入2026医保减少老年激素毒性"
        }
    ],
    "肿瘤科": [
        {
            "wm": "三阴性乳腺癌",
            "tcm": [{"id": "ruyan", "name": "乳岩", "alias": ["TNBC"], "syndromes": ["肝郁痰凝证", "正虚毒盛证", "气血两亏证"]}],
            "aliases": ["TNBC"],
            "oncoKey": "乳腺癌", "oncoRegimens": 4, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "2024-2025 CSCO乳腺癌指南｜PD-L1阳性一线化疗联合免疫（特瑞普利/帕博利珠），后线TROP2-ADC（戈沙妥珠/芦康沙妥珠）显著延长生存"
        },
        {
            "wm": "HER2低表达乳腺癌",
            "tcm": [{"id": "ruyan", "name": "乳岩", "alias": ["HER2-low乳腺癌"], "syndromes": ["肝郁脾虚证", "冲任失调证", "气阴两虚证"]}],
            "aliases": ["HER2-low乳腺癌", "HER2超低表达乳腺癌"],
            "oncoKey": "乳腺癌", "oncoRegimens": 3, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2025 CSCO/NCCN指南｜IHC 1+或IHC 2+/ISH-独立亚型；内分泌/化疗进展后抗HER2 ADC（德曲妥珠单抗）及TROP2-ADC为标准优选，严密监测ILD"
        },
        {
            "wm": "EGFR突变非小细胞肺癌",
            "tcm": [{"id": "feiji", "name": "肺积", "alias": ["EGFR+ NSCLC"], "syndromes": ["气阴两虚证", "痰瘀互结证", "肺脾气虚证"]}],
            "aliases": ["EGFR突变NSCLC", "EGFR外显子20插入突变NSCLC"],
            "oncoKey": "非小细胞肺癌", "oncoRegimens": 6, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "2025 CSCO非小细胞肺癌指南｜经典突变一线首选三代EGFR-TKI（奥希替尼/阿美替尼/伏美替尼/瑞厄替尼，伴脑转可选佐利替尼）；ex20ins选用舒沃替尼；耐药后评估MET/依沃西单抗/TROP2-ADC"
        },
        {
            "wm": "弥漫大B细胞淋巴瘤",
            "tcm": [{"id": "eyin", "name": "恶核", "alias": ["DLBCL", "石疽"], "syndromes": ["痰毒结聚证", "气郁痰凝证", "气血两虚证"]}],
            "aliases": ["DLBCL"],
            "oncoKey": "淋巴瘤", "oncoRegimens": 5, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "ICD-10:C83.306｜2024-2025 CSCO淋巴瘤指南：一线R-CHOP或Pola-R-CHP（维泊妥珠单抗），复发难治选用CD20×CD3双抗（格菲妥）及CD19 CAR-T（阿基仑赛/瑞基奥仑赛）"
        },
        {
            "wm": "转移性去势抵抗性前列腺癌",
            "tcm": [{"id": "longbi", "name": "癃闭", "alias": ["mCRPC", "精癃"], "syndromes": ["肾虚瘀毒证", "湿热下注证", "气血两亏证"]}],
            "aliases": ["mCRPC"],
            "oncoKey": "前列腺癌", "oncoRegimens": 4, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024-2025前列腺癌指南｜HRR/BRCA突变者优选PARP抑制剂联合方案（尼拉帕利阿比特龙/奥拉帕利），PSMA阳性进展者可评估镥[177Lu]特昔维匹肽核素疗法"
        },
        {
            "wm": "CLDN18.2阳性晚期胃腺癌",
            "tcm": [{"id": "weiyan", "name": "胃岩", "alias": ["胃/食管胃结合部腺癌"], "syndromes": ["痰瘀互结证", "脾胃虚寒证", "气血亏虚证"]}],
            "aliases": ["CLDN18.2阳性胃癌", "胃食管结合部腺癌"],
            "oncoKey": "胃癌", "oncoRegimens": 3, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2025 CSCO胃癌指南｜常规检测HER2/PD-L1/MMR/CLDN18.2；CLDN18.2+/HER2-一线推荐佐妥昔单抗联合化疗，后线可评估CLDN18.2 CAR-T（舒瑞基奥仑赛）"
        }
    ],
    "传染性疾病": [
        {
            "wm": "新型冠状病毒感染",
            "tcm": [{"id": "yibing", "name": "疫病", "alias": ["COVID-19", "湿毒疫"], "syndromes": ["寒湿郁肺证", "湿热蕴肺证", "疫毒闭肺证", "气阴两虚证"]}],
            "aliases": ["COVID-19", "新冠病毒感染"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "国家卫健委新型冠状病毒感染诊疗方案｜高危重症倾向者发病5天内尽早启动3CL/RdRp抗病毒药（先诺特韦/来瑞特韦/氘瑞米德韦/奥格特韦钠），核查CYP3A药物相互作用"
        },
        {
            "wm": "甲型流行性感冒",
            "tcm": [{"id": "shixingganmao", "name": "时行感冒", "alias": ["甲流"], "syndromes": ["风热犯肺证", "热毒袭肺证", "表寒里热证"]}],
            "aliases": ["甲流", "流行性感冒"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "《流行性感冒诊疗方案（2025年版）》｜症状出现48小时内尽早抗病毒治疗，可选奥司他韦或PA/PB2靶点新药（玛巴洛沙韦/玛舒拉沙韦/昂拉地韦/玛硒洛沙韦）"
        },
        {
            "wm": "呼吸道合胞病毒感染",
            "tcm": [{"id": "feiyan", "name": "肺炎喘嗽", "alias": ["RSV感染"], "syndromes": ["风热闭肺证", "痰热闭肺证", "风寒闭肺证"]}],
            "aliases": ["RSV感染", "RSV毛细支气管炎"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:B34.800x003｜婴幼儿及老年慢肺/心衰人群重症高发；核心为氧疗、气道湿化及支持治疗，高危婴儿可评估尼塞韦单抗预防"
        },
        {
            "wm": "肺炎支原体肺炎",
            "tcm": [{"id": "feiyan", "name": "肺炎喘嗽", "alias": ["MPP"], "syndromes": ["风热闭肺证", "痰热闭肺证", "湿热闭肺证", "阴虚肺热证"]}],
            "aliases": ["MPP", "耐药肺炎支原体肺炎"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "国家卫健委《儿童肺炎支原体肺炎诊疗指南（2023年版）》｜大环内酯耐药率高，8岁以上/成人耐药重症可按指南换用新型四环素（多西环素/米诺环素/奥马环素）或喹诺酮，及时识别塑型支气管炎"
        },
        {
            "wm": "猴痘",
            "tcm": [{"id": "wenyi", "name": "疫毒发斑", "alias": ["Mpox"], "syndromes": ["风热毒邪证", "湿热毒蕴证", "气阴两伤证"]}],
            "aliases": ["Mpox"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "ICD-10:B04.x00｜按乙类传染病规范隔离与上报，PCR确诊，核心为对症支持、皮损护理防继发细菌感染及高危人群评估抗病毒干预"
        }
    ],
    "耳鼻喉科": [
        {
            "wm": "变应性鼻炎",
            "tcm": [{"id": "biqiu", "name": "鼻鼽", "alias": ["过敏性鼻炎"], "syndromes": ["肺气虚寒证", "脾气虚弱证", "肾阳不足证", "肺经伏热证"]}],
            "aliases": ["过敏性鼻炎", "AR"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "ICD-10:J30.400｜鼻用糖皮质激素+抗组胺药（如奥洛他定莫米松鼻喷雾剂/苯环喹溴铵）为一线，难治中重度季节性AR可评估司普奇拜单抗及脱敏治疗"
        },
        {
            "wm": "慢性鼻窦炎伴鼻息肉",
            "tcm": [{"id": "biyuan", "name": "鼻渊", "alias": ["CRSwNP", "鼻痔"], "syndromes": ["胆腑郁热证", "脾胃湿热证", "肺脾气虚证"]}],
            "aliases": ["CRSwNP", "难治性鼻息肉"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024-2025鼻科学指南｜鼻用激素+鼻腔冲洗+内镜手术为基础，伴2型炎症复发难治者医保已覆盖抗IL-4Rα（司普奇拜）、抗IL-5（美泊利）及抗TSLP（特泽利尤）生物制剂"
        }
    ],
    "眼科": [
        {
            "wm": "新生血管性年龄相关性黄斑变性",
            "tcm": [{"id": "shizhan", "name": "视瞻昏渺", "alias": ["nAMD", "湿性AMD"], "syndromes": ["肝肾阴虚证", "痰瘀互结证", "脾虚湿困证"]}],
            "aliases": ["nAMD", "湿性年龄相关性黄斑变性"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "2024中国AMD临床诊疗指南｜OCT/OCTA确诊；一线玻璃体腔注射抗VEGF（阿柏西普/康柏西普/雷珠单抗）或双靶点VEGF-A/Ang-2（法瑞西单抗）按T&E方案延长间隔"
        },
        {
            "wm": "糖尿病性黄斑水肿",
            "tcm": [{"id": "xiaokemubing", "name": "消渴目病", "alias": ["DME"], "syndromes": ["气阴两虚证", "瘀血阻络证", "痰湿停聚证"]}],
            "aliases": ["DME"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": True,
            "completeness": "2024中国糖尿病视网膜病变指南｜严格控糖控压+玻璃体腔抗VEGF/法瑞西单抗/布西珠单抗或地塞米松玻璃体内植入剂，规范OCT随访"
        },
        {
            "wm": "甲状腺眼病",
            "tcm": [{"id": "huyan", "name": "鹘眼凝睛", "alias": ["TED", "Graves眼病"], "syndromes": ["肝郁痰凝证", "风痰阻络证", "肝肾阴虚证"]}],
            "aliases": ["TED", "甲状腺相关性眼病"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024-2026甲状腺眼病诊疗进展｜CAS活动度与严重度分级；严格戒烟控甲功，中重度活动期可选静脉糖皮质激素冲击或IGF-1R单抗（替妥尤单抗N01）"
        },
        {
            "wm": "睑板腺功能障碍相关干眼",
            "tcm": [{"id": "baise", "name": "白涩症", "alias": ["MGD干眼"], "syndromes": ["肺阴不足证", "肝肾阴虚证", "湿热蕴结证"]}],
            "aliases": ["MGD", "蒸发过强型干眼症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024中国干眼临床诊疗共识｜物理热敷睑板腺按摩+无防腐剂人工泪液，炎症型加环孢素滴眼液(Ⅱ)/利非司特，蒸发过强型可选全氟己基辛烷滴眼液"
        }
    ],
    "妇科": [
        {
            "wm": "早发性卵巢功能不全",
            "tcm": [{"id": "jingbi", "name": "经水早断", "alias": ["POI", "闭经"], "syndromes": ["肾阴虚证", "肾阳虚证", "肝郁肾虚证", "气血两虚证"]}],
            "aliases": ["POI", "卵巢早衰"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2023-2024中国POI诊治专家共识｜<40岁停经≥4月且间隔4周两次FSH>25U/L确诊；无禁忌者应尽早启动并维持雌孕激素替代治疗（如雌二醇地屈孕酮）至自然绝经年龄"
        },
        {
            "wm": "盆腔炎性疾病后遗症",
            "tcm": [{"id": "furenfutong", "name": "妇人腹痛", "alias": ["慢性盆腔痛"], "syndromes": ["湿热瘀阻证", "气滞血瘀证", "寒湿凝滞证", "气虚血瘀证"]}],
            "aliases": ["慢性盆腔炎", "慢性盆腔痛"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024妇科感染诊治规范｜排除急性感染及子宫内膜异位症后，综合理疗、中医活血化瘀清利湿热（如参蒲颗粒/中药灌肠）及疼痛心理管理"
        }
    ],
    "儿科": [
        {
            "wm": "儿童生长激素缺乏症",
            "tcm": [{"id": "wuchi", "name": "五迟", "alias": ["GHD", "矮小症"], "syndromes": ["脾肾两虚证", "肝肾不足证", "脾虚失运证"]}],
            "aliases": ["GHD", "矮小症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2024中国矮身材儿童诊治指南｜骨龄+IGF-1+两项激发试验+垂体MRI确诊；规范每日或长效周制剂重组人生长激素（怡培/金培生长激素）替代，定期监测骨龄、甲功与血糖"
        },
        {
            "wm": "婴儿严重肌阵挛性癫痫",
            "tcm": [{"id": "xianbing", "name": "痫病", "alias": ["Dravet综合征"], "syndromes": ["风痰闭阻证", "痰火扰神证", "脾肾两虚证"]}],
            "aliases": ["Dravet综合征", "SMEI"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2025罕见病诊疗指南｜SCN1A基因检测确诊；禁用钠通道阻滞剂（卡马西平/奥卡西平/拉莫三嗪），规范选用丙戊酸、氯巴占、司替戊醇及生酮饮食"
        }
    ],
    "骨科": [
        {
            "wm": "肌少症",
            "tcm": [{"id": "weizheng", "name": "痿证", "alias": ["少肌症", "肌肉衰减综合征"], "syndromes": ["脾胃虚弱证", "脾肾两虚证", "气血亏虚证"]}],
            "aliases": ["骨骼肌减少症", "老年肌少症"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2023-2024中国老年人肌少症诊疗专家共识｜握力+步速+DXA/BIA肌量评估；核心干预为渐进抗阻运动训练+足量优质蛋白（1.2-1.5g/kg/d）与维生素D补充"
        },
        {
            "wm": "X连锁低磷血症",
            "tcm": [{"id": "gubi", "name": "骨痿", "alias": ["XLH", "低血磷性佝偻病"], "syndromes": ["肾精不足证", "脾肾两虚证", "肝肾亏虚证"]}],
            "aliases": ["XLH", "低磷性佝偻病"],
            "oncoKey": None, "oncoRegimens": 0, "medRegimens": 0, "hasOrders": True, "hasPath": False,
            "completeness": "2025罕见病诊疗指南｜PHEX基因突变导致FGF23过度升高；靶向抗FGF23单抗（布罗索尤单抗）直接纠正肾磷丢失，改善佝偻病与骨软化"
        }
    ],
}

# Refresh guideline completeness notes on key existing high-frequency diseases (without altering wm/tcm/structure).
EXISTING_DISEASE_GUIDELINE_REFRESH = {
    "原发性高血压": "医嘱／临床路径｜《中国高血压防治指南（2024年修订版）》：一般患者降压目标<140/90mmHg、耐受者<130/80mmHg；五大类降压药及ARNI/单片复方起始联合",
    "2型糖尿病": "医嘱／临床路径｜《中国2型糖尿病防治指南（2024年版）》：强调心肾代谢综合获益，合并ASCVD/心衰/CKD者优先选用SGLT2i或GLP-1RA",
    "慢性心力衰竭": "医嘱／临床路径｜《中国心力衰竭诊断和治疗指南2024》：HFrEF尽早启动“新四联”（ARNI/ACEI+β阻滞剂+MRA+SGLT2i），恶化心衰可加维立西呱",
    "急性脑梗死": "医嘱／临床路径｜《中国急性缺血性卒中诊治指南2023》：4.5h内静脉溶栓（阿替普酶/替奈普酶），大血管闭塞评估机械取栓，轻型卒中规范短程双抗",
    "慢性阻塞性肺疾病": "医嘱／临床路径｜GOLD 2024-2025与中国COPD指南：ABE分组管理，高频加重伴血EOS≥300/μL首选三联吸入（ICS+LABA+LAMA），难治者评估度普利尤/美泊利单抗",
    "原发性肝癌": "医嘱／治疗方案／临床路径｜国家卫健委《原发性肝癌诊疗指南（2024年版）》：CNLC分期多学科综合治疗，晚期一线首选靶免联合（如阿替利珠/信迪利+贝伐、卡瑞利珠+阿帕替尼）",
}
