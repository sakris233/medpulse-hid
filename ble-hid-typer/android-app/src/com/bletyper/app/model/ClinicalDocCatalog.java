package com.bletyper.app.model;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Versioned bilingual catalog for the twenty generic inpatient document templates in the
 * 2025 clinical documentation and quality-control rules. All content is generic and contains no
 * site-specific branding or personal identifiers.
 */
public final class ClinicalDocCatalog {
    public static final String GROUP_ADMISSION = "ADMISSION";
    public static final String GROUP_PROGRESS = "PROGRESS";
    public static final String GROUP_CONSULT_URGENT = "CONSULT_URGENT";
    public static final String GROUP_PERIOPERATIVE = "PERIOPERATIVE";
    public static final String GROUP_DISCHARGE_COMM = "DISCHARGE_COMM";

    private static final List<DocumentGroup> GROUPS;
    private static final List<ClinicalDocumentSpec> SPECS;
    private static final Map<String, ClinicalDocumentSpec> BY_ID;
    private static final Map<String, ClinicalDocumentSpec> BY_ALIAS;

    static {
        ClinicalDocumentSpec admissionRecord = new ClinicalDocumentSpec(
                "admission_record", GROUP_ADMISSION, "入院记录", "Admission Note", true,
                zh("【主诉】", "【现病史】", "【既往史】", "【个人史】", "【婚育史】",
                        "【家族史】", "【体格检查】", "【专科检查】", "【辅助检查】",
                        "【初步诊断】", "【鉴别诊断】", "【诊疗计划】"),
                en("[Chief Complaint]", "[History of Present Illness]", "[Past Medical History]",
                        "[Personal History]", "[Marital and Reproductive History]", "[Family History]",
                        "[Physical Examination]", "[Specialist Examination]", "[Auxiliary Examination]",
                        "[Preliminary Diagnosis]", "[Differential Diagnosis]", "[Treatment Plan]"),
                listZh("本次为第几次住院及上次住院的完整时间序列是什么？",
                        "主诉症状及持续时间、起病诱因、部位、性质、程度、演变和伴随症状是什么？有哪些相关阴性症状？",
                        "院外检查的日期、完整医疗机构名称和原始结果是什么？禁止仅写“外院”，必须核对具体机构全称。",
                        "食欲、睡眠、排便、排尿和近期体重变化如何？",
                        "慢性疾病、长期用药、剂量及控制情况有哪些？",
                        "既往住院、手术、外伤、输血和药物或食物过敏史有哪些？",
                        "吸烟、饮酒、职业及环境暴露史如何？",
                        "婚姻、生育及家族史如何？女性患者需询问月经史及末次月经。"),
                listEn("What is the re-admission count and the complete sequence of prior admission dates?",
                        "Record each chief symptom and duration, onset trigger, location, character, severity, trajectory, associated symptoms, and pertinent negatives.",
                        "For outside tests, record the test date, complete institution name, and original result; do not use a vague phrase such as an unnamed outside facility.",
                        "Document appetite, sleep, bowel movements, urination, and recent weight change.",
                        "List chronic conditions with long-term medications, doses, and control status.",
                        "Document prior hospitalizations, surgeries, trauma, transfusions, and drug or food allergies.",
                        "Ask about smoking, alcohol, occupation, and environmental exposures.",
                        "Record marital, reproductive, and family history; for women also obtain menstrual history and last menstrual period."),
                listZh("入院后24小时内完成入院记录，并核对再入院次数及历次住院顺序。",
                        "主诉、现病史、既往史、个人史、婚育史、家族史、查体和辅助检查缺一不可。",
                        "院外检查必须写明日期及完整医疗机构名称，不得以模糊称谓替代。",
                        "未口述或未提供的事实不得虚构，推断内容必须使用 {{待核:...}}。"),
                listEn("Complete the admission note within 24 hours of admission and verify the re-admission count and sequence.",
                        "Include chief complaint, present illness, past/personal/reproductive/family history, examination, and available investigations.",
                        "Outside studies require both a date and the complete institution name; vague attribution is a redline.",
                        "Never invent absent facts; mark any uncertainty with {{VERIFY:...}}."),
                "入院后24小时内完成；再入院记录须逐次保持住院顺序和次数一致。",
                "Complete within 24 hours of admission; re-admission records must preserve each admission sequence and count.");

        ClinicalDocumentSpec shortStay = new ClinicalDocumentSpec(
                "short_stay_24h", GROUP_ADMISSION, "24小时入出院/死亡记录", "24h Admission-Discharge Note", false,
                zh("【入院情况】", "【入院诊断】", "【诊疗经过】", "【出院或死亡情况】",
                        "【出院诊断或死亡诊断】", "【出院医嘱或死亡原因】"),
                en("[Admission Status]", "[Admission Diagnosis]", "[Hospital Course]",
                        "[Discharge or Death Status]", "[Discharge Diagnosis or Cause of Death]",
                        "[Discharge Instructions]"),
                listZh("入院时间、入院情况与入院诊断是什么？",
                        "24小时内完成了哪些检查、治疗及会诊？",
                        "出院或死亡的具体时间、当时病情及依据是什么？",
                        "最终诊断、出院带药、随访或死亡原因是否已明确？",
                        "是否核对实际在院时长未超过24小时？"),
                listEn("What are the admission time, condition, and admission diagnosis?",
                        "Which examinations, treatments, and consultations were completed within the 24-hour stay?",
                        "What are the exact discharge or death time, condition, and supporting basis?",
                        "What final diagnoses, discharge medications, follow-up, or cause of death apply?",
                        "Was the actual length of stay verified as no more than 24 hours?"),
                listZh("必须核对实际在院时间不超过24小时。",
                        "入院、诊疗经过和出院或死亡三个环节的时间线必须完整。",
                        "死亡记录应写明死亡时间、原因及依据，不得缺项。",
                        "未明确内容须标记为 {{待核:...}}。"),
                listEn("Verify that the actual stay is no more than 24 hours.",
                        "Maintain a complete timeline for admission, care, and discharge or death.",
                        "A death note must state time, cause, and supporting evidence.",
                        "Mark unresolved facts with {{VERIFY:...}}."),
                "入出院或死亡后及时完成，并核对实际在院时长不超过24小时。",
                "Complete promptly after discharge or death and verify an actual stay of no more than 24 hours.");

        ClinicalDocumentSpec firstCourse = new ClinicalDocumentSpec(
                "first_course", GROUP_PROGRESS, "首次病程记录", "Initial Progress Note", true,
                zh("【病例特点】", "【拟诊讨论与诊断依据】", "【鉴别诊断】", "【病例分型】", "【诊疗计划】"),
                en("[Case Summary]", "[Diagnostic Basis]", "[Differential Diagnosis]",
                        "[Case Classification]", "[Treatment Plan]"),
                listZh("如何归纳主诉、关键病史、阳性与阴性体征及重要检查形成病例特点？",
                        "支持当前诊断的具体证据是什么？",
                        "需鉴别哪些疾病，各自支持点和反对点是什么？",
                        "本例应归为A、B、C、D哪一种病例分型，依据是什么？",
                        "下一步检查、监测、治疗和会诊计划如何具体落实到项目与时间？"),
                listEn("Synthesize the pertinent history, positive and negative findings, and key results into concise case features.",
                        "What specific evidence supports each current diagnosis?",
                        "Which alternatives must be differentiated, and what supports or argues against each?",
                        "Which A/B/C/D case classification applies and why?",
                        "Specify concrete next investigations, monitoring, treatment, and consultation actions with timing."),
                listZh("首次病程记录须在入院后8小时内完成。",
                        "病例特点必须综合提炼，不得直接复制入院记录全文。",
                        "必须写明诊断依据、鉴别诊断及A/B/C/D病例分型。",
                        "诊疗计划必须为可执行的具体措施。"),
                listEn("Complete within 8 hours of admission.",
                        "Synthesize case features; do not copy the admission note.",
                        "Include diagnostic evidence, differentials, and A/B/C/D classification.",
                        "Provide a concrete, executable treatment plan."),
                "入院后8小时内完成，并体现诊断思维、病例分型和具体诊疗计划。",
                "Complete within 8 hours of admission with clinical reasoning, case classification, and a concrete plan.");

        ClinicalDocumentSpec dailyProgress = new ClinicalDocumentSpec(
                "daily_progress", GROUP_PROGRESS, "日常病程记录", "Daily Progress Note", true,
                zh("【主观症状与一般情况】", "【客观体征】", "【辅助检查回报】", "【诊断变化】",
                        "【诊疗调整意见】", "【病情沟通与患者意愿】"),
                en("[Subjective Symptoms and General Status]", "[Objective Findings]",
                        "[Diagnostic Results]", "[Diagnosis Changes]", "[Treatment Changes]",
                        "[Communication and Patient Wishes]"),
                listZh("患者当前症状以及食欲、睡眠、排便、排尿等一般情况有何变化？",
                        "是否出现新症状、新体征，生命体征和查体有何变化？",
                        "有哪些异常检验检查结果，已采取或计划采取什么措施？",
                        "抗菌药物或关键药物启用、停用、更换、调整剂量及疗程的理由是什么？",
                        "诊断是否有新增、修正或排除，依据是什么？",
                        "向患者或家属沟通了什么，患者意愿和共同决策如何记录？"),
                listEn("How have symptoms and general status, including appetite, sleep, bowel, and urinary function, changed?",
                        "Record new symptoms or signs and any change in vital signs or examination findings.",
                        "Report abnormal results and the actions already taken or planned.",
                        "Document rationales for starting, stopping, changing, or dosing antibiotics and other key medications.",
                        "State any new, revised, or excluded diagnoses with supporting reasons.",
                        "Document communication with the patient or family and the patient's wishes."),
                listZh("危重患者至少每24小时、病重至少每48小时、稳定患者至少每72小时记录。",
                        "病情变化、异常结果、重要药物调整及沟通应即时记录。",
                        "新增、修正或排除诊断必须写明依据。",
                        "不得机械重复前次记录或虚构未提供的信息。"),
                listEn("Record at least every 24 hours for critical, 48 hours for serious, and 72 hours for stable patients.",
                        "Document condition changes, abnormal results, medication changes, and communication promptly.",
                        "Give reasons for new, revised, or excluded diagnoses.",
                        "Do not repeat prior text mechanically or invent missing facts."),
                "按严重程度动态频次记录：危重至少24小时、病重至少48小时、稳定至少72小时；变化时随时记录。",
                "Use severity-based frequency: at least every 24/48/72 hours for critical/serious/stable patients, and immediately when the condition changes.");

        ClinicalDocumentSpec seniorRounds = new ClinicalDocumentSpec(
                "senior_rounds", GROUP_PROGRESS, "上级医师查房记录", "Senior Rounds Note", true,
                zh("【病情汇报】", "【查房查体与分析】", "【上级医师诊疗意见】", "【诊疗调整意见】", "【查房医师与时间】"),
                en("[Case Presentation]", "[Examination and Assessment]", "[Senior Physician Opinion]",
                        "[Treatment Changes]", "[Rounding Physician and Time]"),
                listZh("患者自上次查房后的病情演变、检查结果和当前治疗是什么？",
                        "当前阳性与阴性体征、关键检查及诊断依据是什么？",
"查房医师是哪一级（主治、副主任或主任医师），提出了什么明确意见？",
                        "根据上级意见如何调整检查、用药、监测和转归计划？",
                        "本次查房是否涉及出院当日上级医师核准及具体时间？"),
                listEn("What changes, results, and current treatment occurred since the previous round?",
                        "What are the current positive/negative findings, key results, and diagnostic evidence?",
                        "Identify the rounding level (attending, deputy-chief, or chief physician) and the opinion given.",
                        "How do investigations, medications, monitoring, and disposition change after the senior opinion?",
                        "If discharge is planned today, was senior approval documented with time?"),
                listZh("首次上级医师查房：D型病例12小时内，其他病例48小时内。",
                        "必须写明查房医师层级、姓名或唯一工号及准确时间。",
                        "诊疗意见应具体，不得只写“同意目前治疗”。",
                        "出院当日须有上级医师查房核准记录。"),
                listEn("First senior round: within 12 hours for type D and 48 hours for other case types.",
                        "Identify the rounding physician's level, name or unique staff identifier, and exact time.",
                        "Give specific recommendations rather than a generic agreement.",
                        "Document senior approval on the day of discharge."),
                "D型病例首次上级医师查房须在12小时内，其他病例48小时内；出院当日须有上级医师核准记录。",
                "First senior round within 12 hours for type D and 48 hours otherwise; discharge-day senior approval is required.");

        ClinicalDocumentSpec stageSummary = new ClinicalDocumentSpec(
                "stage_summary", GROUP_PROGRESS, "阶段小结", "30-Day Stage Summary", false,
                zh("【病情演变】", "【阶段诊疗经过】", "【目前诊断】", "【阶段总结】", "【下一阶段诊疗计划】"),
                en("[Illness Course]", "[Treatment During This Stage]", "[Current Diagnosis]",
                        "[Stage Summary]", "[Next-Stage Plan]"),
                listZh("本阶段起止时间及病情主要演变是什么？",
                        "本阶段重要检查、会诊、药物及操作治疗及效果如何？",
                        "目前诊断有无新增、修正或排除？",
                        "仍需解决的核心问题、风险和疗效判断是什么？",
                        "下一阶段的检查、治疗、康复和转归计划是什么？"),
                listEn("What are the stage dates and principal changes in the illness course?",
                        "Which key studies, consultations, medications, and procedures were performed, and with what response?",
                        "Were diagnoses added, revised, or excluded?",
                        "What core problems, risks, and response assessments remain?",
                        "What investigations, treatment, rehabilitation, and disposition are planned next?"),
                listZh("住院每满30天（720小时）应形成阶段小结。",
                        "距最近一次阶段小结达到30天而仍无新小结时须及时补记。",
                        "小结应总结阶段演变，不得只复制日常病程。",
                        "下一阶段计划应具体可执行。"),
                listEn("Complete a stage summary for every 30-day (720-hour) inpatient interval.",
                        "Add a new summary when 30 days have elapsed since the latest stage summary.",
                        "Summarize the interval rather than copying daily notes.",
                        "Make the next-stage plan concrete."),
                "住院每满30天/720小时完成一次，距上次小结满30天而仍住院者应及时续写。",
                "Complete for each 30-day/720-hour inpatient interval and renew when 30 days have elapsed since the latest summary.");

        ClinicalDocumentSpec handover = new ClinicalDocumentSpec(
                "handover_transfer", GROUP_PROGRESS, "交接班与转科记录", "Handover & Transfer Note", false,
                zh("【交班摘要】", "【当前诊断与病情】", "【接班计划】", "【转科记录】", "【接收记录】"),
                en("[Shift Handover Summary]", "[Current Diagnosis and Condition]", "[Incoming Shift Plan]",
                        "[Transfer Note]", "[Receiving Note]"),
                listZh("交班患者的诊断、主要问题和本班病情变化是什么？",
                        "当前用药、过敏、管路、风险、待回报结果和需立即处理事项有哪些？",
                        "接班医师应重点观察什么，何时复查和处置？",
                        "转科原因、转出时病情、已告知事项及转入科室是什么？",
                        "接收时生命体征、病史交接、初步评估和接收计划是什么？"),
                listEn("What are the diagnosis, active problems, and changes during this shift?",
                        "List medications, allergies, lines/tubes, risks, pending results, and urgent actions.",
                        "What should the incoming clinician monitor and when should reassessment occur?",
                        "State the transfer reason, condition at transfer, communication completed, and receiving unit.",
                        "Document receiving vital signs, handover history, initial assessment, and plan."),
                listZh("交班应在换班时完成，危重或病情变化患者须床旁交接。",
                        "转科前完成转出记录，接收后及时完成接收记录。",
                        "待办检查、危急风险和用药过敏必须明确交接。",
                        "不得遗漏交接双方及时间。"),
                listEn("Complete handover at shift change; unstable patients require bedside handover.",
                        "Complete the transfer-out note before transfer and the receiving note promptly after receipt.",
                        "Explicitly hand over pending tests, critical risks, medications, and allergies.",
                        "Record both parties and the time."),
                "换班时完成交接；转出前、接收后分别及时记录，危重患者床旁交接。",
                "Document at shift change, before transfer, and after receipt; use bedside handover for unstable patients.");

        ClinicalDocumentSpec consultation = new ClinicalDocumentSpec(
                "consultation_note", GROUP_CONSULT_URGENT, "会诊申请与意见记录", "Consultation Note", false,
                zh("【会诊目的】", "【病情摘要】", "【申请科室与时间】", "【会诊意见】", "【意见执行情况】"),
                en("[Reason for Consultation]", "[Clinical Summary]", "[Requesting Unit and Time]",
                        "[Consultant Opinion]", "[Implementation Status]"),
                listZh("申请会诊的原因、需解决的具体问题及紧急程度是什么？",
                        "现病史、关键体征、检查结果和当前治疗摘要是什么？",
                        "申请科室、申请医师及时间是否完整？",
                        "会诊医师给出了哪些诊断、鉴别、检查和治疗意见？",
                        "各项会诊意见是否执行；未执行的具体原因和替代安排是什么？"),
                listEn("What is the reason, specific question, and urgency of the consultation?",
                        "Summarize relevant history, findings, results, and current treatment.",
                        "Record requesting unit, requesting clinician, and request time.",
                        "What diagnostic, differential, testing, and treatment opinions were provided?",
                        "Were recommendations executed? If not, document the reason and alternative plan."),
                listZh("会诊申请目的必须明确，普通或紧急会诊均应及时完成。",
                        "会诊意见须逐项记录，不能仅写“已会诊”。",
                        "对未执行的会诊意见必须说明原因并记录后续安排。",
                        "上级医师查房意见的解释和落实情况应与病程一致。"),
                listEn("State a specific consultation question and complete the consult in the required timeframe.",
                        "Record consultant recommendations item by item.",
                        "Explain why any recommendation was not executed and the alternative plan.",
                        "Keep senior-round explanations and implementation consistent with the progress record."),
                "提出后按病情紧急程度及时完成；会诊意见和未执行理由须在病程中闭环记录。",
                "Complete in the urgency-appropriate timeframe and close the loop on recommendations and reasons for non-execution.");

        ClinicalDocumentSpec criticalValue = new ClinicalDocumentSpec(
                "critical_value_note", GROUP_CONSULT_URGENT, "危急值处理记录", "Critical Value Note", false,
                zh("【危急值项目与结果】", "【报告与接收时间】", "【报告与接收人员】", "【临床评估】", "【处理经过与复测结果】"),
                en("[Critical Value and Result]", "[Report and Receipt Time]", "[Reporting and Receiving Staff]",
                        "[Clinical Assessment]", "[Actions and Repeat Result]"),
                listZh("危急值项目、具体数值、单位及异常方向是什么？",
                        "何时由谁报告、何时由谁接收，是否完成复核？",
                        "患者当时症状、生命体征及潜在风险是什么？",
                        "接到危急值后立即采取了哪些评估、处置和上级报告？",
                        "复测结果、疗效及后续随访如何？"),
                listEn("What is the critical test, exact value, unit, and direction of abnormality?",
                        "Who reported and received it, at what times, and was the result verified?",
                        "What were the patient's symptoms, vital signs, and immediate risks?",
                        "What immediate assessment, action, and escalation occurred?",
                        "What repeat result, response, and follow-up were documented?"),
                listZh("危急值接收后必须立即处理并在规定时限内记录闭环。",
                        "项目、结果、报告人、接收人及双方时间缺一不可。",
                        "不得只记录数值而遗漏临床评估与处置。",
                        "未提供的时间或人员不得虚构，须明确待核。"),
                listEn("Act immediately on a critical value and close the documentation loop within the required timeframe.",
                        "Include the test, value, reporter, receiver, and both times.",
                        "Include clinical assessment and action, not only the number.",
                        "Do not invent missing times or identities; mark them for verification."),
                "接收危急值后立即处置并及时完成闭环记录，具体时限按机构制度执行。",
                "Act immediately on receipt and complete a closed-loop note promptly under the applicable institutional policy.");

        ClinicalDocumentSpec rescue = new ClinicalDocumentSpec(
                "rescue_cpr_note", GROUP_CONSULT_URGENT, "抢救与心肺复苏记录", "Resuscitation & CPR Note", false,
                zh("【病情变化与抢救指征】", "【抢救启动时间】", "【抢救时间线】", "【抢救措施与用药】", "【参加人员】", "【抢救结果与后续计划】"),
                en("[Deterioration and Indication]", "[Resuscitation Start Time]", "[Resuscitation Timeline]",
                        "[Measures and Medications]", "[Participants]", "[Outcome and Follow-up Plan]"),
                listZh("抢救前病情变化、生命体征和启动抢救的指征是什么？",
                        "抢救起止时间是否精确到分钟，并由谁宣布开始和结束？",
                        "按压、通气、除颤、气道、循环和药物等每项措施的具体时间、剂量和反应如何？",
                        "参加抢救人员的姓名及职称是否逐一记录？",
                        "抢救结局、生命体征及后续监护或转归计划是什么？"),
                listEn("What deterioration, vital signs, and indication prompted resuscitation?",
                        "Record start and end times to the minute and who declared them.",
                        "For compressions, ventilation, defibrillation, airway, circulation, and drugs, record exact times, doses, and response.",
                        "List every participant's name and professional title.",
                        "What was the outcome, post-resuscitation status, and follow-up plan?"),
                listZh("抢救结束后6小时内据实补记并注明补记时间。",
                        "抢救时间必须精确到分钟，时间线应与用药和操作一致。",
                        "参加人员姓名及职称必须完整，不得使用模糊称谓。",
                        "抢救记录不得虚构未实际实施的措施。"),
                listEn("Complete the factual note within 6 hours after resuscitation and identify the documentation time.",
                        "Use minute precision and keep the timeline consistent with drugs and procedures.",
                        "Record each participant's name and title.",
                        "Never document measures that were not performed."),
                "抢救结束后6小时内据实补记；起止时间、每项措施和参与人员姓名职称须精确记录。",
                "Document factually within 6 hours after resuscitation, with minute-precision times and complete participant names and titles.");

        ClinicalDocumentSpec invasive = new ClinicalDocumentSpec(
                "invasive_procedure_note", GROUP_CONSULT_URGENT, "有创操作记录", "Invasive Procedure Note", false,
                zh("【术前指征与风险评估】", "【操作名称与时间】", "【操作步骤与所见】", "【操作结果与患者情况】", "【不良反应与术后告知】"),
                en("[Indication and Pre-procedure Assessment]", "[Procedure Name and Time]",
                        "[Procedure Steps and Findings]", "[Outcome and Patient Condition]",
                        "[Adverse Events and Post-procedure Disclosure]"),
                listZh("进行该有创操作的指征、替代方案、风险和知情同意情况是什么？",
                        "操作名称、部位、操作者、助手及准确起止时间是什么？",
                        "麻醉、消毒、关键步骤、标本或置管及术中见证是什么？",
                        "操作结果、生命体征、穿刺点或创面情况如何？",
                        "有无出血、感染、气胸等不良反应，术后向谁交代了哪些观察事项？"),
                listEn("Document the indication, alternatives, risks, and informed consent for the invasive procedure.",
                        "Record procedure name, site, operator, assistants, and exact start/end times.",
                        "Include anesthesia, antisepsis, key steps, specimens or devices, and important findings.",
                        "State the outcome, vital signs, and puncture-site or wound condition.",
                        "Document adverse events and what post-procedure monitoring was explained and to whom."),
                listZh("有创操作后8小时内完成记录。",
                        "指征、名称、时间、步骤、结果、患者情况和不良反应均须记录。",
                        "术后观察与告知对象、内容、时间必须完整。",
                        "无相应记录时不得以手术记录或日常病程替代。"),
                listEn("Complete within 8 hours after the invasive procedure.",
                        "Include indication, name, time, steps, outcome, patient status, and adverse reactions.",
                        "Document post-procedure disclosure and monitoring instructions.",
                        "An operative or daily note cannot substitute for this procedure-specific record."),
                "有创操作后8小时内完成，记录指征、步骤、结果、患者情况及术后告知。",
                "Complete within 8 hours after the procedure with indication, steps, outcome, condition, and disclosure.");

        ClinicalDocumentSpec transfusion = new ClinicalDocumentSpec(
                "transfusion_note", GROUP_CONSULT_URGENT, "输血全流程记录", "Transfusion Clinical Note", false,
                zh("【输血前评估】", "【知情同意与医嘱】", "【血液成分与核对】", "【输血过程】", "【输血不良反应】", "【输血后疗效评价】"),
                en("[Pre-transfusion Assessment]", "[Consent and Orders]", "[Components and Verification]",
                        "[Transfusion Course]", "[Adverse Reactions]", "[Transfusion Evaluation]"),
                listZh("输血指征、血红蛋白或凝血等实验室依据及容量风险评估是什么？",
                        "知情同意书何时签署、输血医嘱何时下达、实际何时开始？",
                        "血型、成分、血袋或申请单编号、剂量和交叉配血结果是什么？",
                        "输血前中后生命体征、滴速、起止时间和观察者是谁？",
                        "有无发热、过敏、溶血或循环超负荷等不良反应及处理？",
                        "输血后24至48小时的症状、体征和实验室疗效评价是什么？"),
                listEn("What are the transfusion indication, laboratory basis, and volume-risk assessment?",
                        "When was consent signed, when was the order issued, and when did infusion actually start?",
                        "Record blood type, component, bag/request identifier, dose, and compatibility result.",
                        "Document pre/intra/post vital signs, rate, start/end times, and observer.",
                        "Document any febrile, allergic, hemolytic, or circulatory overload reaction and treatment.",
                        "What symptom, examination, and laboratory response was evaluated 24 to 48 hours later?"),
                listZh("硬性核对：知情同意签署时间早于医嘱下达时间，医嘱下达时间不晚于实际输血开始时间。",
                        "输血申请或同意、输血记录及疗效评价三份材料中的血型、成分、剂量等必须一致。",
                        "输血过程及不良反应应及时记录，不得漏记起止时间。",
                        "输血后24至48小时内完成疗效评价，超过48小时仍缺评价即为逾期。"),
                listEn("Hard check: consent is signed before the order is issued, and the order time is no later than transfusion start.",
                        "Keep blood type, component, volume, and related data consistent across consent/request, transfusion, and evaluation records.",
                        "Document the course, times, and adverse reactions; never omit start and end times.",
                        "Evaluate response within 24 to 48 hours; absence beyond 48 hours is overdue."),
                "输血前评估并核对同意签署<医嘱下达≤输血开始；输血后24-48小时内完成疗效评价，三份材料关键字段一致。",
                "Assess before transfusion and verify consent < order <= start; evaluate response at 24-48 hours with consistent fields across the three records.");

        ClinicalDocumentSpec difficultDiscussion = new ClinicalDocumentSpec(
                "difficult_case_discussion", GROUP_CONSULT_URGENT, "疑难病例讨论纪要", "Difficult Case Discussion", false,
                zh("【讨论时间与参加人员】", "【病例汇报】", "【讨论目的与难点】", "【各专业讨论意见】", "【结论与执行计划】"),
                en("[Time and Participants]", "[Case Presentation]", "[Purpose and Key Difficulties]",
                        "[Multidisciplinary Opinions]", "[Conclusion and Action Plan]"),
                listZh("讨论的准确时间、地点、主持人及各专业参加人员姓名职称是什么？",
                        "患者关键病史、体征、检查、诊断和治疗经过如何汇报？",
                        "本次讨论要解决的具体疑点、风险和分歧是什么？",
                        "各参加专业分别提出了哪些意见和依据？",
                        "最终结论、负责人、执行措施、复查节点和备选方案是什么？"),
                listEn("Record exact time, location, chair, and each participant's specialty, name, and title.",
                        "Summarize key history, findings, studies, diagnosis, and treatment.",
                        "Define the specific uncertainty, risk, or disagreement to resolve.",
                        "Capture each specialty's opinion and basis.",
                        "State the conclusion, owner, actions, review points, and contingency plan."),
                listZh("疑难病例应及时组织讨论，参加人员及专业必须记载完整。",
                        "讨论意见应保留不同观点并注明发言人。",
                        "结论必须落实到诊疗计划和责任人。",
                        "不得以会诊意见简单拼接代替讨论纪要。"),
                listEn("Convene a timely discussion and record participants and specialties.",
                        "Attribute opinions and preserve dissenting views.",
                        "Convert conclusions into an owner-assigned clinical plan.",
                        "Do not replace the discussion record with concatenated consultation notes."),
                "病例疑难或诊疗分歧明显时及时组织；纪要在讨论后尽快完成并落实执行。",
                "Convene promptly for diagnostic uncertainty or material disagreement; complete and act on the minutes promptly.");

        ClinicalDocumentSpec preopSummary = new ClinicalDocumentSpec(
                "preop_summary", GROUP_PERIOPERATIVE, "手术前小结", "Preoperative Summary", false,
                zh("【术前诊断】", "【手术指征与禁忌评估】", "【拟行手术与麻醉】", "【术前准备与风险告知】", "【术前讨论结论】"),
                en("[Preoperative Diagnosis]", "[Indication and Contraindication Assessment]",
                        "[Planned Procedure and Anesthesia]", "[Preparation and Risk Disclosure]",
                        "[Preoperative Discussion Conclusion]"),
                listZh("术前诊断、主要病情及手术指征是什么？",
                        "手术风险和禁忌证如何评估，相关检查是否完成？",
                        "拟行手术名称、部位、术式、麻醉方式及术者是谁？",
                        "备血、禁食、感染防控和知情同意等准备是否完成？",
                        "术前讨论结论、替代方案和患者选择是什么？"),
                listEn("What are the preoperative diagnoses, active problems, and surgical indications?",
                        "How were risks and contraindications assessed and which tests are complete?",
                        "State planned procedure, site, technique, anesthesia, and surgeon.",
                        "Confirm blood preparation, fasting, infection precautions, and consent.",
                        "Record the preoperative discussion conclusion, alternatives, and patient choice."),
                listZh("手术前完成小结，并与术前讨论和手术记录名称、部位、术式一致。",
                        "指征、禁忌、拟行方案、风险及准备不得缺项。",
                        "患者无法决策时须记录合法代理人意见。",
                        "未完成或未提供的信息必须标记待核。"),
                listEn("Complete before surgery and align diagnosis, site, and procedure with the discussion and operative note.",
                        "Include indication, contraindications, plan, risks, and preparation.",
                        "For impaired decision-making, document the authorized representative's decision.",
                        "Mark unavailable information for verification."),
                "手术前完成，并与术前讨论、知情同意及手术记录保持一致。",
                "Complete before surgery and maintain consistency with discussion, consent, and operative documentation.");

        ClinicalDocumentSpec preopDiscussion = new ClinicalDocumentSpec(
                "preop_discussion", GROUP_PERIOPERATIVE, "术前讨论与四级MDT记录", "Preoperative Discussion & Grade-4 MDT", false,
                zh("【讨论时间与人员】", "【术前诊断与手术指征】", "【拟行术式与风险】", "【各专业意见】", "【MDT结论】", "【知情同意与备选方案】"),
                en("[Time and Participants]", "[Diagnosis and Indication]", "[Planned Procedure and Risks]",
                        "[Multidisciplinary Opinions]", "[MDT Conclusion]", "[Consent and Alternatives]"),
                listZh("讨论时间、主持人和参加医师及其专业层级是什么？",
                        "诊断、手术指征、禁忌证和围术期风险评估是什么？",
                        "拟行术式、麻醉、预计风险、出血及替代方案是什么？",
                        "手术、麻醉、护理及相关专科分别提出了什么意见？",
                        "四级手术的MDT结论、决策依据和最终术式是什么？",
                        "知情同意、患者价值观和备选方案如何记录？"),
                listEn("Record time, chair, and each participant's specialty and seniority.",
                        "State diagnosis, surgical indication, contraindications, and perioperative risk.",
                        "Describe planned technique, anesthesia, risks, bleeding expectation, and alternatives.",
                        "Capture opinions from surgery, anesthesia, nursing, and relevant specialties.",
                        "For grade-4 surgery, record the MDT conclusion, rationale, and final procedure.",
                        "Document consent, patient values, and alternatives."),
                listZh("二级及以上手术须在术前完成讨论；四级手术须有明确标注的四级MDT记录。",
                        "讨论结论必须明确最终术式、实施人员和特殊风险预案。",
                        "参加人员及意见不得笼统替代。",
                        "无术前讨论记录时，不得用术前小结代替。"),
                listEn("Grades 2 and above require preoperative discussion before surgery; grade 4 requires an explicit four-level MDT record.",
                        "State final procedure, responsible clinicians, and contingency plans.",
                        "Do not replace participant opinions with a generic statement.",
                        "A preoperative summary cannot substitute for the discussion record."),
                "二级及以上手术术前完成讨论；四级手术必须完成四级MDT记录后方可手术。",
                "Complete before surgery for grade 2 and above; grade 4 requires a documented four-level MDT before surgery.");

        ClinicalDocumentSpec operationNote = new ClinicalDocumentSpec(
                "operation_note", GROUP_PERIOPERATIVE, "手术与介入治疗记录", "Operative & Interventional Note", true,
                zh("【手术或介入名称】", "【术前诊断与指征】", "【手术部位与标识】", "【麻醉方式与人员】", "【手术经过与所见】", "【植入物与器械参数】", "【出血输血与标本】", "【术后诊断与情况】"),
                en("[Procedure Name]", "[Preoperative Diagnosis and Indication]", "[Site and Marking]",
                        "[Anesthesia and Staff]", "[Procedure Steps and Findings]", "[Implants and Device Parameters]",
                        "[Blood Loss, Transfusion, and Specimens]", "[Postoperative Diagnosis and Status]"),
                listZh("实际实施的手术或介入名称及完整术式是什么？",
                        "术前诊断、指征、患者、手术部位及部位标识如何核对？",
                        "麻醉方式、麻醉人员、术者、助手及护士是谁？",
                        "关键步骤、术中所见、意外情况和处理是什么？",
                        "植入物或介入器械的名称、型号、尺寸、数量、编码及关键参数是什么？",
                        "估计出血量、输血成分与量、尿量、标本及去向是什么？"),
                listEn("What exact operative or interventional procedure was performed?",
                        "Verify preoperative diagnosis, indication, patient identity, site, and site marking.",
                        "Record anesthesia type, anesthesia staff, surgeon, assistants, and nurses.",
                        "Document key steps, findings, unexpected events, and management.",
                        "For every implant or interventional device, record name, model, size, quantity, identifier, and key parameters.",
                        "Record estimated blood loss, transfused component and volume, urine output, and specimens with disposition."),
                listZh("术前诊断、手术部位及术式核对须零差错，并与知情同意和实际记录一致。",
                        "植入物或介入器械名称及关键参数必须完整、准确、可追溯。",
                        "出血量和输血量必须前后一致并与麻醉、输血记录相符。",
                        "术后24小时内完成手术记录；术中情况复杂或抢救时及时记录。"),
                listEn("Zero-error verification of patient, diagnosis, site, and procedure; align with consent and actual performance.",
                        "Record accurate and traceable implant/interventional device names and key parameters.",
                        "Keep blood-loss and transfusion volumes consistent with anesthesia and transfusion records.",
                        "Complete within 24 hours after surgery or intervention, promptly after complex events."),
                "术后24小时内完成；手术与介入均有专门记录，术者须在24小时内复核并签名。",
                "Complete within 24 hours after surgery or intervention, with surgeon review and signature within 24 hours.");

        ClinicalDocumentSpec postopFirst = new ClinicalDocumentSpec(
                "postop_first_course", GROUP_PERIOPERATIVE, "术后首次病程与术者24h查房", "Post-op First Note & Surgeon 24h Rounds", false,
                zh("【术后首次病程】", "【生命体征与麻醉恢复】", "【术者术前24小时查房】", "【术者术后24小时查房】", "【术后监测与处理】"),
                en("[Immediate Post-op Progress]", "[Vital Signs and Recovery]", "[Surgeon Preop 24h Round]",
                        "[Surgeon Postop 24h Round]", "[Postoperative Monitoring and Plan]"),
                listZh("术后立即的生命体征、意识、气道、循环、疼痛、切口和引流情况是什么？",
                        "麻醉恢复、出入量、恶心呕吐及早期并发症风险如何？",
                        "术者术前24小时内查房记录了什么评估、方案和知情沟通？",
                        "术者术后24小时内查房记录了什么手术所见复核、并发症评估和处理？",
                        "术后监测频次、检查、用药、活动和饮食计划是什么？"),
                listEn("What were immediate postoperative vital signs, consciousness, airway, circulation, pain, wound, and drainage?",
                        "Describe anesthesia recovery, fluid balance, nausea/vomiting, and early complication risk.",
                        "Document the surgeon's preop round within 24 hours: assessment, plan, and disclosure.",
                        "Document the surgeon's postop round within 24 hours: finding review, complications, and management.",
                        "Specify monitoring frequency, tests, medications, activity, and diet."),
                listZh("术后立即完成首次病程记录，不得以手术记录替代。",
                        "术者术前24小时及术后24小时查房要素必须分别写明。",
                        "术后生命体征与术中所见、麻醉记录保持一致。",
                        "异常情况应及时处理并记录。"),
                listEn("Complete the first postoperative progress note immediately; the operative note is not a substitute.",
                        "Separately document surgeon preop and postop 24-hour round elements.",
                        "Keep postoperative vital signs consistent with operative and anesthesia records.",
                        "Document management of any abnormality."),
                "术后立即完成首次病程；术者术前24小时和术后24小时查房均须在各自24小时时限内完成。",
                "Complete immediately after surgery; surgeon preop and postop 24-hour rounds must each be documented within 24 hours.");

        ClinicalDocumentSpec discharge = new ClinicalDocumentSpec(
                "discharge_record", GROUP_DISCHARGE_COMM, "出院记录", "Discharge Summary", true,
                zh("【入院情况】", "【入院诊断】", "【诊疗经过】", "【出院情况】", "【出院诊断】", "【出院带药】", "【出院医嘱与随访计划】"),
                en("[Admission Status]", "[Admission Diagnosis]", "[Hospital Course]", "[Discharge Status]",
                        "[Discharge Diagnosis]", "[Discharge Medications]", "[Discharge Instructions and Follow-up]"),
                listZh("入院时间、主诉、关键病史、体征和入院诊断是什么？",
                        "住院期间完成了哪些检查、治疗、手术、会诊和病情演变？",
                        "出院时症状、体征、切口、管路、生命体征及功能状态如何？",
                        "最终出院诊断及与入院诊断的变化如何？",
                        "出院带药的名称、剂量、频次、疗程和注意事项是什么？",
                        "复诊时间、复查项目、紧急返院指征和生活方式指导是什么？"),
                listEn("Record admission date, chief complaint, key history, findings, and admission diagnosis.",
                        "Summarize investigations, treatment, procedures, consultations, and hospital course.",
                        "Describe discharge symptoms, signs, wound, lines, vital signs, and functional status.",
                        "List final discharge diagnoses and changes from admission diagnoses.",
                        "Specify discharge medication names, doses, frequencies, durations, and precautions.",
                        "Give follow-up timing, tests, red flags for urgent return, and lifestyle advice."),
                listZh("出院后24小时内完成出院记录。",
                        "出院后出具的检验、病理等迟到结果须在7天内随访并写入补充病程记录。",
                        "出院诊断、诊疗经过和出院情况须与住院病历一致。",
                        "出院带药与医嘱不得漏项或含混。"),
                listEn("Complete the discharge summary within 24 hours after discharge.",
                        "Late laboratory or pathology results must be followed up and added to a supplemental progress note within 7 days after discharge.",
                        "Keep diagnoses, course, and discharge status consistent with the inpatient record.",
                        "Discharge medications and instructions must be complete and unambiguous."),
                "出院后24小时内完成；出院后7天内出现的迟到检验/病理结果须随访并补充记录。",
                "Complete within 24 hours after discharge; follow up late laboratory/pathology results and supplement the record within 7 days.");

        ClinicalDocumentSpec communication = new ClinicalDocumentSpec(
                "patient_communication_note", GROUP_DISCHARGE_COMM, "医患沟通与告知谈话记录", "Patient-Family Communication Note", false,
                zh("【谈话时间与地点】", "【参加人员及关系】", "【沟通事由与病情】", "【告知内容与风险】", "【患者及家属意见】", "【健教与拒绝或自动出院记录】"),
                en("[Time and Location]", "[Participants and Relationships]", "[Purpose and Clinical Status]",
                        "[Disclosure and Risks]", "[Patient and Family Response]", "[Education and Refusal or Discharge Against Advice]"),
                listZh("谈话准确时间、地点及发起方是什么？",
                        "患者、家属或其他参加人员的姓名、关系和代理权限是什么？",
                        "入院、病情变化、病重病危或转入重症监护时告知了什么？",
                        "诊断、检查、治疗方案、获益、风险、替代方案和费用要点如何说明？",
                        "患者或家属提出了哪些问题、选择和不同意见？",
                        "拒绝治疗或自动出院时，是否说明风险、后果、随访方式及应急返院指征并签署？"),
                listEn("What are the exact time, location, and initiator of the discussion?",
                        "Identify patient, family, or other participants, relationships, and authority to act.",
                        "For admission, deterioration, serious/critical illness, or ICU notice, document what was explained.",
                        "Explain diagnosis, tests, options, benefits, risks, alternatives, and key cost information.",
                        "Record questions, choices, and disagreements raised by the patient or family.",
                        "For refusal or discharge against advice, document risks, consequences, follow-up, red flags, and signatures."),
                listZh("入院、病重病危、重症监护、重大方案变化及拒绝或自动出院时应及时谈话。",
                        "告知内容应使用可理解语言，并记录对方复述或确认理解。",
                        "拒绝或自动出院必须记录风险告知、后果、随访和返院指征。",
                        "参加人员及签名不得遗漏。"),
                listEn("Discuss promptly at admission, for serious/critical illness or ICU care, major treatment changes, refusal, or discharge against advice.",
                        "Use understandable language and record confirmation of comprehension.",
                        "Refusal and discharge against advice require documented risks, consequences, follow-up, and return precautions.",
                        "Include all participants and signatures."),
                "重大告知应于入院、病情变化、重症监护、方案变更、拒绝或自动出院当时完成并签字。",
                "Complete contemporaneously for admission, deterioration, ICU notice, major changes, refusal, or discharge against advice, with signatures.");

        ClinicalDocumentSpec death = new ClinicalDocumentSpec(
                "death_record_discussion", GROUP_DISCHARGE_COMM, "死亡记录与死亡病例讨论纪要", "Death Note & Mortality Review", false,
                zh("【入院情况与诊疗经过】", "【死亡前病情】", "【抢救经过】", "【死亡时间与直接原因】", "【死亡诊断】", "【死亡病例讨论意见】"),
                en("[Admission and Course]", "[Condition Before Death]", "[Resuscitation Course]",
                        "[Time and Immediate Cause of Death]", "[Death Diagnoses]", "[Mortality Review]" ),
                listZh("入院情况、入院诊断及住院期间关键诊疗经过是什么？",
                        "死亡前症状、体征、生命体征和监护/支持治疗情况如何？",
                        "抢救起止时间、措施、用药、参加人员及反应如何？",
                        "死亡时间是否精确到分钟，直接死亡原因和根本原因是什么？",
                        "死亡病例讨论的组织时间、参加人员、死因分析、经验教训和改进措施是什么？"),
                listEn("Summarize admission status, diagnosis, and the key hospital course.",
                        "Record symptoms, signs, vital signs, and monitoring/support before death.",
                        "Document resuscitation timing, measures, drugs, participants, and response.",
                        "Record time of death to the minute and direct and underlying causes.",
                        "For mortality review, record time, participants, cause analysis, lessons, and improvements."),
                listZh("死亡后24小时内完成死亡记录，死亡时间须精确到分钟。",
                        "死亡病例讨论一般应在死亡后1周内完成，并保留参加人员及意见。",
                        "死亡直接原因、根本原因和死亡诊断必须区分并相互支持。",
                        "不得遗漏抢救经过或死亡时间。"),
                listEn("Complete the death note within 24 hours after death, with time of death to the minute.",
                        "Complete mortality review generally within 1 week and retain participants and opinions.",
                        "Distinguish direct cause, underlying cause, and death diagnoses with supporting evidence.",
                        "Do not omit resuscitation course or time of death."),
                "死亡记录在死亡后24小时内完成；死亡病例讨论一般在1周内完成并归档。",
                "Complete the death note within 24 hours after death and mortality review generally within 1 week.");

        SPECS = Collections.unmodifiableList(List.of(
                admissionRecord, shortStay, firstCourse, dailyProgress, seniorRounds, stageSummary,
                handover, consultation, criticalValue, rescue, invasive, transfusion,
                difficultDiscussion, preopSummary, preopDiscussion, operationNote, postopFirst,
                discharge, communication, death));

        Map<String, List<ClinicalDocumentSpec>> grouped = new LinkedHashMap<>();
        for (String groupId : List.of(GROUP_ADMISSION, GROUP_PROGRESS, GROUP_CONSULT_URGENT,
                GROUP_PERIOPERATIVE, GROUP_DISCHARGE_COMM)) {
            grouped.put(groupId, new ArrayList<>());
        }
        for (ClinicalDocumentSpec spec : SPECS) {
            grouped.get(spec.groupId).add(spec);
        }
        List<DocumentGroup> groups = new ArrayList<>();
        groups.add(new DocumentGroup(GROUP_ADMISSION, "入院核心", "Admission Core", grouped.get(GROUP_ADMISSION)));
        groups.add(new DocumentGroup(GROUP_PROGRESS, "常规病程与查房", "Progress & Rounds", grouped.get(GROUP_PROGRESS)));
        groups.add(new DocumentGroup(GROUP_CONSULT_URGENT, "会诊、急危重与专项操作",
                "Consultations, Critical Care & Procedures", grouped.get(GROUP_CONSULT_URGENT)));
        groups.add(new DocumentGroup(GROUP_PERIOPERATIVE, "围手术期与介入专项",
                "Perioperative & Interventional Care", grouped.get(GROUP_PERIOPERATIVE)));
        groups.add(new DocumentGroup(GROUP_DISCHARGE_COMM, "出院、谈话与死亡",
                "Discharge, Communication & Death", grouped.get(GROUP_DISCHARGE_COMM)));
        GROUPS = Collections.unmodifiableList(groups);

        Map<String, ClinicalDocumentSpec> byId = new LinkedHashMap<>();
        Map<String, ClinicalDocumentSpec> byAlias = new LinkedHashMap<>();
        for (ClinicalDocumentSpec spec : SPECS) {
            byId.put(spec.id, spec);
            registerAlias(byAlias, spec, spec.id);
            registerAlias(byAlias, spec, spec.titleZh);
            registerAlias(byAlias, spec, spec.titleEn);
        }
        addAliases(byAlias, "admission_record", "入院记录", "Admission Note", "Admission Record", "入院病历");
        addAliases(byAlias, "short_stay_24h", "24小时入出院记录", "24小时出入院记录",
                "24小时入出院/死亡记录", "24小时入出院死亡记录", "24h Admission-Discharge Note",
                "24 Hour Admission Discharge Note", "24h Admission Death Note");
        addAliases(byAlias, "first_course", "首次病程", "首次病程记录", "Initial Progress Note",
                "First Progress Note", "First Course Record");
        addAliases(byAlias, "daily_progress", "日常病程", "日常病程记录", "Daily Progress Note",
                "Daily Progress Record", "Routine Progress Note");
        addAliases(byAlias, "senior_rounds", "主任医师查房", "主任医师查房记录", "上级医师查房记录",
                "上级医师查房", "主任查房", "主治医师查房记录", "副主任医师查房记录", "Senior Rounds Note",
                "Senior Ward Round Note", "Attending Rounds Note", "Chief Rounds Note");
        addAliases(byAlias, "stage_summary", "阶段小结", "30天阶段小结", "Stage Summary", "30-Day Stage Summary");
        addAliases(byAlias, "handover_transfer", "交接班记录", "转科记录", "交接班与转科记录",
                "Handover Record", "Transfer Note", "Handover & Transfer Note");
        addAliases(byAlias, "consultation_note", "会诊记录", "会诊申请", "会诊意见记录",
                "Consultation Record", "Consultation Note");
        addAliases(byAlias, "critical_value_note", "危急值记录", "危急值处理记录", "Critical Value Record",
                "Critical Value Note");
        addAliases(byAlias, "rescue_cpr_note", "抢救记录", "心肺复苏记录", "抢救与心肺复苏记录",
                "Resuscitation Record", "Rescue Record", "CPR Record", "Resuscitation & CPR Note");
        addAliases(byAlias, "invasive_procedure_note", "有创操作记录", "有创诊疗操作记录",
                "侵入性操作记录", "Invasive Procedure Note", "Invasive Operation Record");
        addAliases(byAlias, "transfusion_note", "输血记录", "输血病程记录", "输血全流程记录",
                "输血评价", "输血后疗效评价", "Transfusion Record", "Blood Transfusion Record",
                "Transfusion Evaluation", "Transfusion Clinical Note");
        addAliases(byAlias, "difficult_case_discussion", "疑难病例讨论", "疑难病例讨论记录",
                "疑难病例讨论纪要", "Difficult Case Discussion", "Difficult Case Discussion Minutes");
        addAliases(byAlias, "preop_summary", "术前小结", "手术前小结", "Preoperative Summary",
                "Pre-op Summary");
        addAliases(byAlias, "preop_discussion", "术前讨论", "术前讨论记录", "四级MDT记录",
                "Preoperative Discussion", "Preoperative Discussion & Grade-4 MDT", "Pre-op MDT");
        addAliases(byAlias, "operation_note", "手术记录", "介入治疗记录", "手术及介入治疗记录",
                "Operative Note", "Operation Note", "Operative & Interventional Note", "Interventional Note");
        addAliases(byAlias, "postop_first_course", "术后首次病程记录", "术后首次病程与术者24h查房",
                "Post-op First Note", "Postop First Progress Note", "Post-op First Note & Surgeon 24h Rounds");
        addAliases(byAlias, "discharge_record", "出院记录", "出院小结", "Discharge Record", "Discharge Summary");
        addAliases(byAlias, "patient_communication_note", "医患沟通记录", "医患谈话记录",
                "告知谈话记录", "医患沟通与告知谈话记录", "Patient-Family Communication Note",
                "Patient Communication Note");
        addAliases(byAlias, "death_record_discussion", "死亡记录", "死亡病例讨论", "死亡病例讨论记录",
                "死亡记录与死亡病例讨论纪要", "Death Record", "Death Note", "Mortality Review",
                "Death Note & Mortality Review");
        BY_ID = Collections.unmodifiableMap(byId);
        BY_ALIAS = Collections.unmodifiableMap(byAlias);
    }

    private ClinicalDocCatalog() {
    }

    /** One catalog group and its immutable ordered document list. */
    public static final class DocumentGroup {
        public final String id;
        public final String titleZh;
        public final String titleEn;
        public final List<ClinicalDocumentSpec> documents;
        /** Compatibility alias for {@link #documents}. */
        public final List<ClinicalDocumentSpec> specs;

        private DocumentGroup(String id, String titleZh, String titleEn,
                              List<ClinicalDocumentSpec> documents) {
            this.id = id;
            this.titleZh = titleZh;
            this.titleEn = titleEn;
            this.documents = Collections.unmodifiableList(new ArrayList<>(documents));
            this.specs = this.documents;
        }

        public String getId() { return id; }
        public String getGroupId() { return id; }
        public String getTitleZh() { return titleZh; }
        public String getTitleEn() { return titleEn; }
        public List<ClinicalDocumentSpec> getDocuments() { return documents; }
        public List<ClinicalDocumentSpec> getSpecs() { return documents; }
        public int getDocumentCount() { return documents.size(); }
    }

    /** Immutable specification for one standard inpatient document template. */
    public static final class ClinicalDocumentSpec {
        public final String id;
        public final String groupId;
        public final String titleZh;
        public final String titleEn;
        public final boolean pinned;
        public final String skeletonZh;
        public final String skeletonEn;
        public final List<String> inquiryPromptsZh;
        public final List<String> inquiryPromptsEn;
        public final List<String> qcRedlinesZh;
        public final List<String> qcRedlinesEn;
        public final String timeRuleZh;
        public final String timeRuleEn;

        private ClinicalDocumentSpec(
                String id, String groupId, String titleZh, String titleEn, boolean pinned,
                String skeletonZh, String skeletonEn,
                List<String> inquiryPromptsZh, List<String> inquiryPromptsEn,
                List<String> qcRedlinesZh, List<String> qcRedlinesEn,
                String timeRuleZh, String timeRuleEn) {
            this.id = id;
            this.groupId = groupId;
            this.titleZh = titleZh;
            this.titleEn = titleEn;
            this.pinned = pinned;
            this.skeletonZh = skeletonZh;
            this.skeletonEn = skeletonEn;
            this.inquiryPromptsZh = Collections.unmodifiableList(new ArrayList<>(inquiryPromptsZh));
            this.inquiryPromptsEn = Collections.unmodifiableList(new ArrayList<>(inquiryPromptsEn));
            this.qcRedlinesZh = Collections.unmodifiableList(new ArrayList<>(qcRedlinesZh));
            this.qcRedlinesEn = Collections.unmodifiableList(new ArrayList<>(qcRedlinesEn));
            this.timeRuleZh = timeRuleZh;
            this.timeRuleEn = timeRuleEn;
        }

        public String getId() { return id; }
        public String getGroupId() { return groupId; }
        public DocumentGroup getGroup() { return ClinicalDocCatalog.getGroupById(groupId); }
        public String getTitleZh() { return titleZh; }
        public String getTitleEn() { return titleEn; }
        public boolean isPinned() { return pinned; }
        public boolean getPinned() { return pinned; }
        public String getSkeletonZh() { return skeletonZh; }
        public String getSkeletonEn() { return skeletonEn; }
        public List<String> getInquiryPromptsZh() { return inquiryPromptsZh; }
        public List<String> getInquiryPromptsEn() { return inquiryPromptsEn; }
        public List<String> getQcRedlinesZh() { return qcRedlinesZh; }
        public List<String> getQcRedlinesEn() { return qcRedlinesEn; }
        public String getTimeRuleZh() { return timeRuleZh; }
        public String getTimeRuleEn() { return timeRuleEn; }
        public String getTimeRuleDescriptionZh() { return timeRuleZh; }
        public String getTimeRuleDescriptionEn() { return timeRuleEn; }

        @Override
        public String toString() {
            return "ClinicalDocumentSpec{id='" + id + "', groupId='" + groupId
                    + "', titleZh='" + titleZh + "', titleEn='" + titleEn + "', pinned=" + pinned + '}';
        }
    }

    /**
     * Lossless result of resolving a legacy name. The original trimmed spelling is retained even
     * when it is unknown; unknown names are never coerced to a different catalog document.
     */
    public static final class LegacyResolution {
        public final String inputName;
        public final String lookupKey;
        public final String docTypeId;
        public final ClinicalDocumentSpec spec;
        public final boolean resolved;

        private LegacyResolution(String inputName, String lookupKey,
                                 ClinicalDocumentSpec spec) {
            this.inputName = inputName;
            this.lookupKey = lookupKey;
            this.docTypeId = spec != null ? spec.id : inputName;
            this.spec = spec;
            this.resolved = spec != null;
        }

        public String getInputName() { return inputName; }
        public String getLookupKey() { return lookupKey; }
        public String getDocTypeId() { return docTypeId; }
        public ClinicalDocumentSpec getSpec() { return spec; }
        public boolean isResolved() { return resolved; }
    }

    public static List<ClinicalDocumentSpec> all() { return SPECS; }
    public static List<ClinicalDocumentSpec> allSpecs() { return SPECS; }
    public static List<ClinicalDocumentSpec> specs() { return SPECS; }
    public static List<DocumentGroup> groups() { return GROUPS; }
    public static List<DocumentGroup> allGroups() { return GROUPS; }

    public static DocumentGroup getGroupById(String groupId) {
        if (groupId == null) return null;
        String needle = groupId.trim();
        for (DocumentGroup group : GROUPS) {
            if (group.id.equalsIgnoreCase(needle)) return group;
        }
        return null;
    }

    public static DocumentGroup findGroupById(String groupId) {
        return getGroupById(groupId);
    }

    public static List<ClinicalDocumentSpec> pinned() {
        List<ClinicalDocumentSpec> result = new ArrayList<>();
        for (ClinicalDocumentSpec spec : SPECS) {
            if (spec.pinned) result.add(spec);
        }
        return Collections.unmodifiableList(result);
    }

    public static List<ClinicalDocumentSpec> pinnedSpecs() { return pinned(); }

    /** Finds a catalog spec by canonical ID. Aliases are intentionally excluded from this method. */
    public static ClinicalDocumentSpec getById(String id) {
        if (id == null) return null;
        return BY_ID.get(id.trim().toLowerCase(Locale.ROOT));
    }

    public static ClinicalDocumentSpec findById(String id) { return getById(id); }

    /** Resolves an ID, Chinese/English title, or legacy alias. Unknown input returns null. */
    public static ClinicalDocumentSpec resolve(String nameOrId) {
        if (nameOrId == null) return null;
        ClinicalDocumentSpec byId = getById(nameOrId);
        if (byId != null) return byId;
        return BY_ALIAS.get(lookupKey(nameOrId));
    }

    public static ClinicalDocumentSpec findByLegacyName(String legacyName) { return resolve(legacyName); }
    public static ClinicalDocumentSpec resolveLegacyDocType(String legacyName) { return resolve(legacyName); }

    /**
     * Resolves a legacy name to its canonical catalog ID. A non-blank unknown name is returned
     * trimmed and unchanged, which makes the mapping lossless and never throws.
     */
    public static String resolveDocTypeId(String nameOrId) {
        return resolveLegacy(nameOrId).docTypeId;
    }

    /**
     * Resolves one document name or co-signed document names to canonical catalog IDs. A full
     * single-document match is preferred so existing titles containing separators keep their
     * meaning. Otherwise names separated by {@code +}, full-width {@code ＋}, {@code /},
     * {@code 、}, or {@code &} are trimmed and resolved independently. Unknown and empty segments
     * are skipped, duplicate IDs keep their first occurrence, and null/blank/unresolved input
     * returns an empty immutable list.
     */
    public static List<String> resolveAllDocTypeIds(String rawDocType) {
        if (rawDocType == null || rawDocType.trim().isEmpty()) return Collections.emptyList();
        ClinicalDocumentSpec whole = resolve(rawDocType);
        if (whole != null) return Collections.singletonList(whole.id);

        LinkedHashSet<String> ids = new LinkedHashSet<>();
        int start = 0;
        for (int i = 0; i <= rawDocType.length(); i++) {
            if (i == rawDocType.length() || isCombinedDocTypeSeparator(rawDocType.charAt(i))) {
                String segment = rawDocType.substring(start, i).trim();
                ClinicalDocumentSpec spec = segment.isEmpty() ? null : resolve(segment);
                if (spec != null) ids.add(spec.id);
                start = i + 1;
            }
        }
        if (ids.isEmpty()) return Collections.emptyList();
        return Collections.unmodifiableList(new ArrayList<>(ids));
    }

    public static String canonicalDocTypeId(String nameOrId) {
        return resolveDocTypeId(nameOrId);
    }

    /** Always returns a lossless resolution object; blank/unknown input simply stays unresolved. */
    public static LegacyResolution resolveLegacy(String nameOrId) {
        String original = nameOrId == null ? "" : nameOrId.trim();
        if (original.isEmpty()) {
            return new LegacyResolution("", "", null);
        }
        ClinicalDocumentSpec spec = resolve(original);
        return new LegacyResolution(original, lookupKey(original), spec);
    }

    public static boolean isCatalogId(String value) {
        return getById(value) != null;
    }

    private static boolean isCombinedDocTypeSeparator(char c) {
        return c == '+' || c == '＋' || c == '/' || c == '、' || c == '&';
    }

    private static String lookupKey(String value) {
        String normalized = Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        StringBuilder key = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                key.append(c);
            }
        }
        return key.toString();
    }

    private static void registerAlias(Map<String, ClinicalDocumentSpec> aliases,
                                      ClinicalDocumentSpec spec, String alias) {
        String key = lookupKey(alias);
        if (!key.isEmpty()) aliases.put(key, spec);
    }

    private static void addAliases(Map<String, ClinicalDocumentSpec> aliases,
                                   String id, String... names) {
        ClinicalDocumentSpec spec = BY_ID_LOOKUP_UNSAFE_DURING_INIT(id);
        for (String name : names) {
            registerAlias(aliases, spec, name);
        }
    }

    private static ClinicalDocumentSpec BY_ID_LOOKUP_UNSAFE_DURING_INIT(String id) {
        for (ClinicalDocumentSpec spec : SPECS) {
            if (spec.id.equals(id)) return spec;
        }
        throw new IllegalStateException("Unknown catalog spec during initialization: " + id);
    }

    private static String zh(String... lines) { return String.join("\n", lines); }
    private static String en(String... lines) { return String.join("\n", lines); }
    private static List<String> listZh(String... lines) { return List.of(lines); }
    private static List<String> listEn(String... lines) { return List.of(lines); }
}
