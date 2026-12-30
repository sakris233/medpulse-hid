package com.bletyper.app.ai;

import com.bletyper.app.model.ClinicalDocCatalog;
import com.bletyper.app.model.ClinicalDocCatalog.ClinicalDocumentSpec;
import com.bletyper.app.model.TextRedactor;
import com.bletyper.app.model.YellowMarkEngine;

/**
 * Clinical prompt builder enforcing the Wave 0 {@code {{待核:内容}}} yellow-mark contract,
 * redaction rules via {@link TextRedactor}, admission/course modes, and diarization prompts.
 * Pure Java with zero Android dependencies.
 */
public final class MedicalPromptBuilder {

    public enum GenerationMode {
        /** New inpatient default: generate Admission Record (optionally with First Course Record). */
        ADMISSION_RECORD("入院记录"),
        /** Generate Admission Record and First Course Record together. */
        ADMISSION_WITH_FIRST_COURSE("入院记录+首次病程"),
        /** Continue inpatient course record based on archived patient history. */
        COURSE_CONTINUATION("病程续写"),
        /** Polish medical terminology and fix logic without inventing lab values. */
        POLISH_CORRECT("润色纠错"),
        /** Strictly fill template sections without adding/removing headings. */
        TEMPLATE_FILL("模板填空");

        public final String label;

        GenerationMode(String label) {
            this.label = label;
        }

        public static GenerationMode fromLegacy(String genMode, String templateName) {
            String m = genMode == null ? "" : genMode.trim();
            if ("润色纠错".equals(m)) {
                return POLISH_CORRECT;
            }
            if ("模板填空".equals(m)) {
                return TEMPLATE_FILL;
            }
            if ("病程续写".equals(m) || m.contains("续写")) {
                return COURSE_CONTINUATION;
            }
            if ("入院记录+首次病程".equals(m) || (m.contains("入院") && m.contains("首次病程"))) {
                return ADMISSION_WITH_FIRST_COURSE;
            }
            String tpl = templateName == null ? "" : templateName.trim();
            if (tpl.contains("病程") && !tpl.contains("入院记录")) {
                return COURSE_CONTINUATION;
            }
            return ADMISSION_RECORD;
        }
    }

    private MedicalPromptBuilder() {
    }

    /**
     * Builds the System Prompt enforcing the {@code {{待核:...}}} verification marker contract
     * and banning legacy {@code 待补充} / {@code XXX} placeholders.
     */
    public static String buildSystemPrompt(GenerationMode mode, boolean includeFirstCourse) {
        GenerationMode effectiveMode = mode != null ? mode : GenerationMode.ADMISSION_RECORD;
        boolean withFirstCourse = includeFirstCourse
                || effectiveMode == GenerationMode.ADMISSION_WITH_FIRST_COURSE;

        StringBuilder sb = new StringBuilder();
        sb.append("你是一名三级医院资深住院医师，正在严格按照《病历书写基本规范》书写临床医疗文书。\n\n");
        sb.append("【核心质控规则：标黄待核契约】\n");
        sb.append("1. 凡是基于病历模板惯例、常规临床经验推断补充，但未在医生口述、检验检查 OCR 或历史归档病历中明确提及的内容（例如默认阴性体征、未明确提及的既往史/过敏史/个人史、待核实的检查数值或时间节点），必须全部用 ")
                .append(YellowMarkEngine.MARKER_PREFIX).append("推断内容").append(YellowMarkEngine.MARKER_SUFFIX)
                .append(" 语法包裹，例如：")
                .append(YellowMarkEngine.MARKER_PREFIX).append("双肺呼吸音清，未闻及干湿性啰音").append(YellowMarkEngine.MARKER_SUFFIX)
                .append("、")
                .append(YellowMarkEngine.MARKER_PREFIX).append("否认高血压、糖尿病病史").append(YellowMarkEngine.MARKER_SUFFIX)
                .append("。\n");
        sb.append("2. 严禁使用「待补充」「XXX」「[待填]」等旧版占位符来掩盖推断内容或缺失信息；所有需要医生人工复核的内容一律使用 ")
                .append(YellowMarkEngine.MARKER_PREFIX).append("...").append(YellowMarkEngine.MARKER_SUFFIX)
                .append(" 明确标出。\n");
        sb.append("3. 严禁虚构患者未提供的具体化验数值、影像测量值或客观阳性主诉。\n");
        sb.append("4. 如提供了本患者已归档的历史病历（如入院记录或既往病程），必须保持诊断、病史时间线、用药方案与诊疗口径高度一致，不得前后矛盾。\n\n");

        sb.append("【输出格式：医院 HIS/Word 纯文本】\n");
        sb.append("1. 最终病历必须使用医院标准纯文本，可直接输入 HIS 或 Word；禁止使用任何 Markdown 语法或富文本装饰，"
                + "包括标题井号（#、##、###）、加粗或斜体星号/下划线（**、__、*、_）、水平分隔线（---、***、___）、"
                + "代码围栏、表格和 Markdown 列表符号。\n");
        sb.append("2. 文书标题与栏目直接写中文纯文本，例如「入院记录」「姓名：王建军」「【主诉】」「【现病史】」，"
                + "不要写成「# 入院记录」「**姓名**：王建军」「## 【主诉】」或「---」。\n");
        sb.append("3. ").append(YellowMarkEngine.MARKER_PREFIX).append("...")
                .append(YellowMarkEngine.MARKER_SUFFIX).append(" 是系统内部待核验标记，必须原样保留；除此以外不要添加装饰符号。\n\n");

        sb.append("【本次书写模式要求】\n");
        switch (effectiveMode) {
            case ADMISSION_WITH_FIRST_COURSE:
                sb.append("- 新入院联写模式：请先完整书写《入院记录》，再另起段落顺带生成《首次病程记录》（包含病例特点、拟诊讨论、诊断依据、鉴别诊断与诊疗计划），两份文书逻辑完全一致。\n");
                break;
            case COURSE_CONTINUATION:
                sb.append("- 按病程续写模式：请承接患者既有入院记录与历史病程时间线，续写本次病程记录，避免重复抄录冗长入院史，重点记录病情演变、新回检验检查结果、体格检查变化及下一步诊疗计划。\n");
                break;
            case POLISH_CORRECT:
                sb.append("- 润色纠错模式：对现有病历草稿进行医学术语规范化润色与逻辑纠错，保持核心临床事实不变，凡属补充推断或需复核之处仍须用 ")
                        .append(YellowMarkEngine.MARKER_PREFIX).append("...").append(YellowMarkEngine.MARKER_SUFFIX)
                        .append(" 标记。\n");
                break;
            case TEMPLATE_FILL:
                sb.append("- 模板填空模式：严格逐项保留目标模板的所有段落标题，不得随意增删标题；对于素材中未明确给出、依据常规推断填写的项目，必须使用 ")
                        .append(YellowMarkEngine.MARKER_PREFIX).append("...").append(YellowMarkEngine.MARKER_SUFFIX)
                        .append(" 包裹，禁止填写「待补充」或「XXX」。\n");
                break;
            case ADMISSION_RECORD:
            default:
                if (withFirstCourse) {
                    sb.append("- 新入院默认生成《入院记录》，并顺带生成《首次病程记录》（含病例特点、拟诊讨论、诊疗计划），两份文书以明确标题分隔且口径一致。\n");
                } else {
                    sb.append("- 新入院默认生成完整规范的《入院记录》，严格遵循目标模板段落结构。\n");
                }
                break;
        }
        return sb.toString();
    }

    /**
     * Builds the User Prompt with {@link TextRedactor} applied according to {@code maskPhoneAndId}.
     * Patient name, bed number, and admission number are never stripped.
     */
    public static String buildUserPrompt(
            String templateName,
            String templateFormat,
            GenerationMode mode,
            boolean includeFirstCourse,
            String combinedNotes,
            String historyContext,
            boolean maskPhoneAndId) {
        return buildUserPrompt(templateName, templateFormat, mode, includeFirstCourse,
                combinedNotes, historyContext, maskPhoneAndId, 0L);
    }

    public static String buildUserPrompt(
            String templateName,
            String templateFormat,
            GenerationMode mode,
            boolean includeFirstCourse,
            String combinedNotes,
            String historyContext,
            boolean maskPhoneAndId,
            String recordTime) {
        return buildUserPrompt(templateName, templateFormat, mode, includeFirstCourse,
                combinedNotes, historyContext, maskPhoneAndId,
                com.bletyper.app.model.RecordTimeValidator.parse(recordTime));
    }

    public static String buildUserPrompt(
            String templateName,
            String templateFormat,
            GenerationMode mode,
            boolean includeFirstCourse,
            String combinedNotes,
            String historyContext,
            boolean maskPhoneAndId,
            long recordTimeMillis) {
        GenerationMode effectiveMode = mode != null ? mode : GenerationMode.ADMISSION_RECORD;
        String safeTplName = (templateName == null || templateName.trim().isEmpty())
                ? effectiveMode.label
                : templateName.trim();
        String safeTplFormat = templateFormat == null ? "" : templateFormat.trim();
        String safeNotes = TextRedactor.redact(combinedNotes == null ? "" : combinedNotes, maskPhoneAndId);
        String safeHistory = (historyContext == null || historyContext.trim().isEmpty())
                ? ""
                : TextRedactor.redact(historyContext.trim(), maskPhoneAndId);

        StringBuilder sb = new StringBuilder();
        sb.append("请书写《").append(safeTplName).append("》（模式：").append(effectiveMode.label);
        if (includeFirstCourse && effectiveMode == GenerationMode.ADMISSION_RECORD) {
            sb.append("，顺带生成首次病程记录");
        }
        sb.append("）。\n\n");

        if (!safeTplFormat.isEmpty()) {
            sb.append("【目标模板格式】\n").append(safeTplFormat).append("\n\n");
        }
        if (!safeHistory.isEmpty()) {
            sb.append("【患者历史归档病历参考】\n").append(safeHistory).append("\n\n");
        }
        String selectedRecordTime = com.bletyper.app.model.RecordTimeValidator
                .format(recordTimeMillis);
        if (!selectedRecordTime.isEmpty()) {
            sb.append("【病历书写时间】文书头时间统一写为 ").append(selectedRecordTime)
                    .append("；不得覆盖或改写正文中的其他合法临床内容。\n\n");
        }
        sb.append("【本次临床素材】\n").append(safeNotes);
        return sb.toString();
    }

    /**
     * Legacy compatibility helper producing a unified prompt string.
     */
    public static String buildCustomPrompt(
            String templateName,
            String templateFormat,
            String genMode,
            String combinedNotes,
            boolean maskPhoneAndId) {
        return buildCustomPrompt(templateName, templateFormat, genMode, combinedNotes,
                maskPhoneAndId, 0L);
    }

    public static String buildCustomPrompt(
            String templateName,
            String templateFormat,
            String genMode,
            String combinedNotes,
            boolean maskPhoneAndId,
            long recordTimeMillis) {
        GenerationMode mode = GenerationMode.fromLegacy(genMode, templateName);
        return buildSystemPrompt(mode, false) + "\n"
                + buildUserPrompt(templateName, templateFormat, mode, false, combinedNotes, null,
                maskPhoneAndId, recordTimeMillis);
    }

    public static String buildCustomPrompt(
            String templateName,
            String templateFormat,
            String genMode,
            String combinedNotes,
            boolean maskPhoneAndId,
            String recordTime) {
        return buildCustomPrompt(templateName, templateFormat, genMode, combinedNotes,
                maskPhoneAndId, com.bletyper.app.model.RecordTimeValidator.parse(recordTime));
    }

    /** Immutable pair returned by the bilingual catalog prompt builder. */
    public static final class BuiltPrompt {
        public final String systemPrompt;
        public final String userPrompt;

        private BuiltPrompt(String systemPrompt, String userPrompt) {
            this.systemPrompt = systemPrompt != null ? systemPrompt : "";
            this.userPrompt = userPrompt != null ? userPrompt : "";
        }

        public String getSystemPrompt() { return systemPrompt; }
        public String getUserPrompt() { return userPrompt; }

        @Override
        public String toString() {
            return systemPrompt + "\n" + userPrompt;
        }
    }

    /**
     * Builds a catalog-driven system prompt for one of the twenty v0.7 document IDs (legacy
     * Chinese/English names are also accepted). {@code lang} is {@code zh} or {@code en}; any
     * other value falls back to Chinese. The returned prompt includes the document skeleton,
     * inspection prompts, quality-control redlines, time rule, marker convention, and a strict
     * no-invention rule.
     */
    public static String buildSystemPrompt(String docTypeId, String lang) {
        ClinicalDocumentSpec spec = requireCatalogSpec(docTypeId);
        boolean english = isEnglish(lang);
        StringBuilder sb = new StringBuilder();
        if (english) {
            sb.append("You are a clinical documentation assistant applying the generic 2025 inpatient documentation and quality-control rules.\n");
            sb.append("Target document: ").append(spec.titleEn).append(" (").append(spec.titleZh).append("), ID=").append(spec.id).append(".\n\n");
            sb.append("MANDATORY FACTUALITY RULE: Use only facts explicitly present in the ward-round recording/transcript, OCR results, uploaded source material, or archived history supplied in this request. Never invent, guess, complete, or fabricate a patient fact, time, result, medication, participant, diagnosis, or negative finding that the sources do not provide. Omission is not evidence of a negative.\n\n");
            sb.append("UNCERTAINTY CONTRACT: Write any needed but unconfirmed content as {{VERIFY:...}}. Preserve these markers exactly and never replace them with generic placeholders such as TBC or XXX.\n\n");
            sb.append("OUTPUT STYLE: Produce a standard English clinical record in plain text suitable for direct HIS/EMR entry. Use no Markdown decoration: no # headings, ** or __ emphasis, backticks, tables, code fences, horizontal rules, or Markdown bullet symbols.\n\n");
            sb.append("STANDARD SECTION SKELETON (retain the clinical structure and headings):\n")
                    .append(spec.skeletonEn).append("\n\n");
            sb.append("2025 QUALITY-CONTROL REDLINES (all are mandatory):\n");
            for (String line : spec.qcRedlinesEn) sb.append("- ").append(line).append('\n');
            sb.append("\nREQUIRED RECORDING/INTERVIEW EVIDENCE:\n");
            for (String line : spec.inquiryPromptsEn) sb.append("- ").append(line).append('\n');
            sb.append("\nTIME RULE: ").append(spec.timeRuleEn).append('\n');
        } else {
            sb.append("你是一名遵循《临床住院病历书写与质控规范（2025 通用版）》的临床文书助手。\n");
            sb.append("目标文书：").append(spec.titleZh).append("（").append(spec.titleEn).append("），目录 ID=").append(spec.id).append("。\n\n");
            sb.append("【强制真实性规则】只能使用本次查房录音/转写、OCR 结果、上传材料及所提供历史归档中明确出现的事实。材料未提及的患者事实、时间、数值、用药、参加人员、诊断、检查结果或阴性体征一律不得虚构、猜测或自行补全；未提及不等于阴性。\n\n");
            sb.append("【待核标记契约】确需书写但尚未证实的内容必须使用 {{待核:待核实内容}}，原样保留标记；禁止用“待补充”“XXX”等旧占位符替代。\n\n");
            sb.append("【纯文本输出】生成规范中文病历，可直接输入 HIS/电子病历。禁止任何 Markdown 装饰，包括 # 标题、** 或 __ 加粗、反引号、表格、代码围栏、分隔线及 Markdown 列表符号。\n\n");
            sb.append("【标准段落骨架】\n").append(spec.skeletonZh).append("\n\n");
            sb.append("【2025 质控红线】\n");
            for (String line : spec.qcRedlinesZh) sb.append("- ").append(line).append('\n');
            sb.append("\n【必须询问或核实的内容】\n");
            for (String line : spec.inquiryPromptsZh) sb.append("- ").append(line).append('\n');
            sb.append("\n【时限规则】").append(spec.timeRuleZh).append('\n');
        }
        return sb.toString();
    }

    /** Catalog-driven bilingual user prompt; transcript/history are redacted through TextRedactor. */
    public static String buildUserPrompt(
            String docTypeId,
            String lang,
            String combinedNotes,
            String historyContext,
            boolean maskPhoneAndId) {
        return buildUserPrompt(docTypeId, lang, combinedNotes, historyContext,
                maskPhoneAndId, 0L);
    }

    /** Adds the clinician-selected record time to the prompt without rewriting source facts. */
    public static String buildUserPrompt(
            String docTypeId,
            String lang,
            String combinedNotes,
            String historyContext,
            boolean maskPhoneAndId,
            long recordTimeMillis) {
        ClinicalDocumentSpec spec = requireCatalogSpec(docTypeId);
        boolean english = isEnglish(lang);
        String selectedRecordTime = com.bletyper.app.model.RecordTimeValidator
                .format(recordTimeMillis);
        String safeNotes = TextRedactor.redact(combinedNotes == null ? "" : combinedNotes, maskPhoneAndId);
        String safeHistory = historyContext == null ? "" : historyContext.trim();
        if (!safeHistory.isEmpty()) {
            safeHistory = TextRedactor.redact(safeHistory, maskPhoneAndId);
        }
        StringBuilder sb = new StringBuilder();
        if (english) {
            sb.append("Write the standard English clinical record ").append(spec.titleEn)
                    .append(". Follow this catalog skeleton exactly and use plain text only:\n")
                    .append(spec.skeletonEn).append("\n\n");
            if (!selectedRecordTime.isEmpty()) {
                sb.append("RECORD TIME: Use ").append(selectedRecordTime)
                        .append(" consistently as the document header/record time. Preserve every other supplied clinical fact.\n\n");
            }
            sb.append("Before drafting, check every required evidence item below. Mark any needed unconfirmed item with {{VERIFY:...}}; never invent facts absent from the supplied recording or materials.\n");
            for (String line : spec.inquiryPromptsEn) sb.append("- ").append(line).append('\n');
            sb.append("\nTime rule: ").append(spec.timeRuleEn).append("\n\n");
            if (!safeHistory.isEmpty()) {
                sb.append("ARCHIVED CLINICAL HISTORY (reference only):\n").append(safeHistory).append("\n\n");
            }
            sb.append("CURRENT SOURCE MATERIAL (the only source of new facts):\n").append(safeNotes);
        } else {
            sb.append("请书写标准中文病历《").append(spec.titleZh).append("》。严格采用以下目录骨架和纯文本格式：\n")
                    .append(spec.skeletonZh).append("\n\n");
            if (!selectedRecordTime.isEmpty()) {
                sb.append("【病历书写时间】文书头时间统一写为 ").append(selectedRecordTime)
                        .append("；不得覆盖或改写正文中的其他合法临床内容。\n\n");
            }
            sb.append("动笔前逐项核对以下询问/记录要求；确需书写但材料未证实的内容使用 {{待核:...}}，绝不可虚构本次录音或材料之外的事实。\n");
            for (String line : spec.inquiryPromptsZh) sb.append("- ").append(line).append('\n');
            sb.append("\n时限规则：").append(spec.timeRuleZh).append("\n\n");
            if (!safeHistory.isEmpty()) {
                sb.append("【历史归档病历（仅作一致性参考）】\n").append(safeHistory).append("\n\n");
            }
            sb.append("【本次临床素材（唯一新增事实来源）】\n").append(safeNotes);
        }
        return sb.toString();
    }

    public static String buildUserPrompt(String docTypeId, String lang,
                                         String combinedNotes, String historyContext,
                                         boolean maskPhoneAndId, String recordTime) {
        return buildUserPrompt(docTypeId, lang, combinedNotes, historyContext,
                maskPhoneAndId, com.bletyper.app.model.RecordTimeValidator.parse(recordTime));
    }

    public static String buildUserPrompt(String docTypeId, String lang,
                                         String combinedNotes, boolean maskPhoneAndId) {
        return buildUserPrompt(docTypeId, lang, combinedNotes, null, maskPhoneAndId);
    }

    /** Convenience pair builder for server/API call sites that need system and user prompts together. */
    public static BuiltPrompt buildPrompt(String docTypeId, String lang, String combinedNotes,
                                          String historyContext, boolean maskPhoneAndId) {
        return buildPrompt(docTypeId, lang, combinedNotes, historyContext,
                maskPhoneAndId, 0L);
    }

    public static BuiltPrompt buildPrompt(String docTypeId, String lang, String combinedNotes,
                                          String historyContext, boolean maskPhoneAndId,
                                          long recordTimeMillis) {
        return new BuiltPrompt(buildSystemPrompt(docTypeId, lang),
                buildUserPrompt(docTypeId, lang, combinedNotes, historyContext,
                        maskPhoneAndId, recordTimeMillis));
    }

    public static BuiltPrompt buildPrompt(String docTypeId, String lang, String combinedNotes,
                                          String historyContext, boolean maskPhoneAndId,
                                          String recordTime) {
        return buildPrompt(docTypeId, lang, combinedNotes, historyContext, maskPhoneAndId,
                com.bletyper.app.model.RecordTimeValidator.parse(recordTime));
    }

    public static BuiltPrompt buildPrompt(String docTypeId, String lang, String combinedNotes,
                                          boolean maskPhoneAndId) {
        return buildPrompt(docTypeId, lang, combinedNotes, null, maskPhoneAndId);
    }

    /** Catalog-based unified prompt string; kept separate from the legacy five-argument overload. */
    public static String buildCustomPrompt(String docTypeId, String lang, String combinedNotes,
                                           boolean maskPhoneAndId) {
        return buildCustomPrompt(docTypeId, lang, combinedNotes, maskPhoneAndId, 0L);
    }

    public static String buildCustomPrompt(String docTypeId, String lang, String combinedNotes,
                                           boolean maskPhoneAndId, long recordTimeMillis) {
        BuiltPrompt prompt = buildPrompt(docTypeId, lang, combinedNotes, null,
                maskPhoneAndId, recordTimeMillis);
        return prompt.systemPrompt + "\n" + prompt.userPrompt;
    }

    public static String buildCustomPrompt(String docTypeId, String lang, String combinedNotes,
                                           boolean maskPhoneAndId, String recordTime) {
        return buildCustomPrompt(docTypeId, lang, combinedNotes, maskPhoneAndId,
                com.bletyper.app.model.RecordTimeValidator.parse(recordTime));
    }

    /**
     * Aligns only an explicit record-time header line. When none exists, a new header is prepended;
     * body text, clinical event times, and existing line endings are otherwise preserved.
     */
    public static String applyRecordTimeToDocumentHeader(String content, long recordTimeMillis) {
        String body = content != null ? content : "";
        String selected = com.bletyper.app.model.RecordTimeValidator.format(recordTimeMillis);
        if (selected.isEmpty()) return body;
        java.util.regex.Pattern headerTime = java.util.regex.Pattern.compile(
                "(?m)^([ \\t]*(?:病历书写时间|病历时间|记录时间|书写时间|Record time|Document time)[ \\t]*[:：][ \\t]*)[^\\r\\n]*");
        // Inspect only the top document header (at most eight lines). Clinical event times in
        // the narrative stay untouched even if they use a similar label.
        int headerEnd = 0;
        int lines = 0;
        while (headerEnd < body.length() && lines < 8) {
            int nextBreak = body.indexOf('\n', headerEnd);
            headerEnd = nextBreak < 0 ? body.length() : nextBreak + 1;
            lines++;
        }
        String headerRegion = body.substring(0, headerEnd);
        java.util.regex.Matcher matcher = headerTime.matcher(headerRegion);
        if (matcher.find()) {
            String line = matcher.group(1) + selected;
            return headerRegion.substring(0, matcher.start()) + line
                    + headerRegion.substring(matcher.end()) + body.substring(headerEnd);
        }
        String lineEnding = body.contains("\r\n") ? "\r\n" : "\n";
        String header = (isEnglishByContent(body) ? "Record time: " : "病历书写时间：") + selected;
        return body.isEmpty() ? header : header + lineEnding + body;
    }

    private static boolean isEnglishByContent(String content) {
        if (content == null) return false;
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (!Character.isWhitespace(c)) return c <= 127;
        }
        return false;
    }

    private static ClinicalDocumentSpec requireCatalogSpec(String docTypeId) {
        ClinicalDocumentSpec spec = ClinicalDocCatalog.resolve(docTypeId);
        if (spec == null) {
            throw new IllegalArgumentException("Unknown clinical document type: " + docTypeId);
        }
        return spec;
    }

    private static boolean isEnglish(String lang) {
        return lang != null && lang.trim().toLowerCase(java.util.Locale.ROOT).startsWith("en");
    }

    public static String buildDiarizationSystemPrompt() {
        return "你是一名临床语音整理助手。请将医院查房、问诊或口述录音的原始转写文本拆分为按说话人归属的对话片段，并严格仅输出 JSON 数组，不要输出任何额外说明或 Markdown 以外的文字。\n"
                + "每个元素格式为：{\"role\":\"doctor|patient_or_other|uncertain\",\"text\":\"原文片段\"}\n"
                + "角色取值仅限以下三种：\n"
                + "- doctor：医生（主治/住院医师提问、查体描述、医嘱、口述摘要）\n"
                + "- patient_or_other：患者、家属或其他在场人员回答或叙述\n"
                + "- uncertain：无法可靠判断说话人的片段\n"
                + "要求：完整保留原始临床语义与数值，不得丢字漏句，不得虚构未说出的病情。";
    }

    public static String buildDiarizationUserPrompt(String rawTranscript, boolean maskPhoneAndId) {
        String safe = TextRedactor.redact(rawTranscript == null ? "" : rawTranscript.trim(), maskPhoneAndId);
        return "请对以下口述/问诊转写文本进行医患角色分段标注，仅返回 JSON 数组：\n\n" + safe;
    }

    public static String buildOcrPrompt(String ocrType) {
        if ("数值检验单".equals(ocrType)) {
            return "请精准识别这张医院化验/检验单上的所有项目名称、数值、单位及异常箭头(↑/↓)，"
                    + "按清晰规范的医学检验摘要格式输出，重点突出异常项。";
        }
        if ("图文检查报告".equals(ocrType)) {
            return "请识别这张医学影像/心电图/超声等检查报告的「检查所见」与「检查提示/印象」，"
                    + "输出规范简洁的辅助检查摘要。";
        }
        if ("模板提取".equals(ocrType)) {
            return "这是一张医院病历表单或病历模板图片。请识别图片中的病历栏目/段落标题，"
                    + "剔除具体病情内容，每行输出一个带【】的标题（例如【主诉】\\n【现病史】），不要输出其他解释。";
        }
        return "请识别这张外院病历或带药清单中的核心诊断、病史要点与用药名称/剂量，"
                + "整理为简洁规范的临床要点。";
    }

    public static String buildTemplateExtractionFromTextPrompt(String sampleText, boolean maskPhoneAndId) {
        String safeSample = TextRedactor.redact(sampleText == null ? "" : sampleText, maskPhoneAndId);
        return "请分析下面这份病历范文或表单文字，剔除具体病情内容，只提取可复用的标准病历段落标题。\n"
                + "要求：每行只输出一个带中文方括号的标题，例如：\n【主诉】\n【现病史】\n【既往史】\n"
                + "不要输出编号、不要输出解释、不要保留具体病情。\n\n原文如下：\n" + safeSample;
    }
}
