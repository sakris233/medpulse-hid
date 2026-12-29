package com.bletyper.app.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses Chinese clinical documents into headingless sections and supports exact in-place
 * replacement of one section body. Pure Java with zero Android framework dependencies.
 */
public final class HisSectionEngine {
    private static final Pattern BRACKET_HEADER = Pattern.compile(
            "^([ \\t]*(?:#{1,6}[ \\t]*)?)(?:(\\*\\*|__)[ \\t]*)?([【\\[])[ \\t]*"
                    + "([^】\\]:：\\r\\n]+?)[ \\t]*([】\\]])"
                    + "(?:[ \\t]*(\\*\\*|__))?[ \\t]*([:：])?[ \\t]*");
    private static final Pattern EXPLICIT_BRACKET_HEADER = Pattern.compile(
            "^[ \\t]*(?:#{1,6}[ \\t]*)?(?:\\*\\*|__)?[ \\t]*"
                    + "【([^【】\\r\\n]{2,16})】"
                    + "(?:[ \\t]*(?:\\*\\*|__)?[ \\t]*[:：]?[ \\t]*(.*))?$",
            Pattern.MULTILINE);
    private static final Pattern COLON_HEADER = Pattern.compile(
            "^([ \\t]*(?:#{1,6}[ \\t]*)?)(?:(\\*\\*|__)[ \\t]*)?"
                    + "([^:：\\r\\n*_]+?)[ \\t]*(?:(\\*\\*|__)[ \\t]*)?([:：])[ \\t]*");
    private static final Pattern BOLD_COLON_HEADER = Pattern.compile(
            "^([ \\t]*(?:#{1,6}[ \\t]*)?)(\\*\\*|__)[ \\t]*"
                    + "([^:：\\r\\n*_]+?)[ \\t]*[:：][ \\t]*(\\2)[ \\t]*");
    private static final Pattern MARKDOWN_ONLY_HEADER = Pattern.compile(
            "^([ \\t]*#{1,6}[ \\t]*)([^:：【】\\[\\]\\r\\n]+?)[ \\t]*$");

    private static final Map<String, String> TITLE_ALIASES;

    static {
        Map<String, String> aliases = new HashMap<>();
        addAlias(aliases, "主诉", "chiefcomplaint", "chiefcomplaints");
        addAlias(aliases, "现病史", "historyofpresentillness", "presentillness", "hpi");
        addAlias(aliases, "既往史", "pasthistory", "pastmedicalhistory", "过去史", "既往病史");
        addAlias(aliases, "个人史", "personalhistory");
        addAlias(aliases, "婚育史", "maritalandchildbearinghistory", "maritalandreproductivehistory",
                "婚姻生育史", "月经婚育史");
        addAlias(aliases, "家族史", "familyhistory");
        addAlias(aliases, "体格检查", "physicalexamination", "查体", "体格检查结果");
        addAlias(aliases, "专科检查", "specialistexamination", "specializedexamination", "专科情况", "专科查体");
        addAlias(aliases, "辅助检查", "auxiliaryexamination", "auxiliaryexaminations",
                "diagnosticresults", "辅助检查结果");
        addAlias(aliases, "病例特点", "casesummary", "病例摘要");
        addAlias(aliases, "初步诊断", "preliminarydiagnosis", "initialdiagnosis", "入院诊断");
        addAlias(aliases, "鉴别诊断", "differentialdiagnosis");
        addAlias(aliases, "拟诊讨论", "diagnosticdiscussion", "诊断讨论");
        addAlias(aliases, "拟诊讨论与诊断依据", "diagnosticbasis", "拟诊讨论及诊断依据",
                "拟诊讨论和诊断依据", "拟诊讨论诊断依据", "诊断依据");
        addAlias(aliases, "诊疗计划", "treatmentplan", "treatmentplanning", "assessmentandplan",
                "assessmentplan", "诊治计划", "处理计划");
        addAlias(aliases, "入院情况", "admissionstatus", "admissioncondition");
        addAlias(aliases, "诊疗经过", "treatmentcourse", "hospitalcourse", "诊治经过", "治疗经过", "住院经过");
        addAlias(aliases, "出院情况", "dischargestatus", "dischargecondition");
        addAlias(aliases, "出院诊断", "dischargediagnosis", "最后诊断", "finaldiagnosis");
        addAlias(aliases, "出院医嘱", "dischargeinstructions", "dischargemedications", "dischargeadvice",
                "出院指导", "出院带药");
        addAlias(aliases, "今日查房情况", "今日查房", "查房情况", "当日查房情况");
        addAlias(aliases, "辅助检查回报", "辅助检查结果回报", "检查回报", "检验检查回报", "检验回报");
        addAlias(aliases, "诊疗调整意见", "诊疗调整", "治疗调整意见", "治疗调整", "处理调整意见");
        addAlias(aliases, "查房医师与时间", "查房医师时间", "查房医师及时间", "查房医生与时间",
                "查房医生时间", "查房医师", "查房时间");
        addAlias(aliases, "病情汇报", "casepresentation", "病情汇报及分析", "病情汇报分析");
        addAlias(aliases, "查房查体与分析", "查房查体及分析", "查房查体", "查房分析");
        addAlias(aliases, "中医辨病辨证依据", "中医辨证依据", "中医辨病辨证分析");
        addAlias(aliases, "西医诊断依据");
        addAlias(aliases, "中医诊断");
        addAlias(aliases, "西医诊断");
        addAlias(aliases, "辨证分析", "证候分析");
        addAlias(aliases, "处理意见", "处理措施", "处理方案");
        addAlias(aliases, "术前诊断", "preoperativediagnosis");
        addAlias(aliases, "手术名称", "operationname");
        addAlias(aliases, "麻醉方式");
        addAlias(aliases, "手术经过", "operativefindings", "手术过程", "术中经过", "手术所见及经过");
        addAlias(aliases, "术后诊断");
        addAlias(aliases, "术后处理", "术后处置", "术后处理措施", "术后治疗");
        addAlias(aliases, "会诊目的", "会诊理由", "申请会诊目的", "申请会诊理由");
        addAlias(aliases, "会诊科室");
        addAlias(aliases, "会诊时间");
        addAlias(aliases, "会诊医师");
        addAlias(aliases, "会诊意见", "会诊结论", "会诊建议", "会诊意见记录");
        addAlias(aliases, "抢救经过", "resuscitationcourse", "抢救过程", "抢救记录", "抢救情况");
        addAlias(aliases, "抢救措施");
        addAlias(aliases, "抢救结果");
        addAlias(aliases, "交班摘要", "交班记录", "交接班摘要", "交班情况");
        addAlias(aliases, "接班计划", "接班安排", "接班注意事项", "下一班计划");
        addAlias(aliases, "转科记录", "转科情况");
        addAlias(aliases, "阶段小结", "stagesummary", "30daystagesummary");
        addAlias(aliases, "术前小结", "preoperativesummary");
        addAlias(aliases, "疑难病例讨论", "病例讨论");
        addAlias(aliases, "随访计划", "出院随访", "随访安排");
        addAlias(aliases, "死亡记录");
        addAlias(aliases, "死亡诊断", "deathdiagnoses");
        addAlias(aliases, "死亡原因");

        // Wave 6: headings used by the twenty catalog skeletons and standard English documents.
        addAlias(aliases, "病例分型", "caseclassification");
        addAlias(aliases, "主观症状与一般情况", "subjectivesymptomsandgeneralstatus");
        addAlias(aliases, "客观体征", "objectivefindings");
        addAlias(aliases, "诊断变化", "diagnosischanges");
        addAlias(aliases, "病情沟通与患者意愿", "communicationandpatientwishes");
        addAlias(aliases, "上级医师诊疗意见", "seniorphysicianopinion");
        addAlias(aliases, "阶段诊疗经过", "treatmentduringthisstage");
        addAlias(aliases, "目前诊断", "currentdiagnosis");
        addAlias(aliases, "阶段总结");
        addAlias(aliases, "下一阶段诊疗计划", "nextstageplan");
        addAlias(aliases, "当前诊断与病情", "currentdiagnosisandcondition");
        addAlias(aliases, "接收记录", "receivingnote");
        addAlias(aliases, "病情摘要", "clinicalsummary");
        addAlias(aliases, "申请科室与时间", "requestingunitandtime");
        addAlias(aliases, "意见执行情况", "implementationstatus");
        addAlias(aliases, "危急值项目与结果", "criticalvalueandresult");
        addAlias(aliases, "报告与接收时间", "reportandreceipttime");
        addAlias(aliases, "报告与接收人员", "reportingandreceivingstaff");
        addAlias(aliases, "临床评估", "clinicalassessment");
        addAlias(aliases, "处理经过与复测结果", "actionsandrepeatresult");
        addAlias(aliases, "病情变化与抢救指征", "deteriorationandindication");
        addAlias(aliases, "抢救启动时间", "resuscitationstarttime");
        addAlias(aliases, "抢救措施与用药", "measuresandmedications");
        addAlias(aliases, "参加人员", "participants");
        addAlias(aliases, "抢救结果与后续计划", "outcomeandfollowupplan");
        addAlias(aliases, "抢救时间线", "resuscitationtimeline");
        addAlias(aliases, "术前指征与风险评估", "indicationandpreprocedureassessment");
        addAlias(aliases, "操作名称与时间", "procedurenameandtime");
        addAlias(aliases, "操作步骤与所见", "procedurestepsandfindings");
        addAlias(aliases, "操作结果与患者情况", "outcomeandpatientcondition");
        addAlias(aliases, "不良反应与术后告知", "adverseeventsandpostproceduredisclosure");
        addAlias(aliases, "输血前评估", "pretransfusionassessment");
        addAlias(aliases, "知情同意与医嘱", "consentandorders");
        addAlias(aliases, "血液成分与核对", "componentsandverification");
        addAlias(aliases, "输血过程", "transfusioncourse");
        addAlias(aliases, "输血不良反应", "adversereactions");
        addAlias(aliases, "输血后疗效评价", "transfusionevaluation");
        addAlias(aliases, "讨论时间与参加人员", "timeandparticipants");
        addAlias(aliases, "病例汇报");
        addAlias(aliases, "讨论目的与难点", "purposeandkeydifficulties");
        addAlias(aliases, "各专业讨论意见", "multidisciplinaryopinions");
        addAlias(aliases, "各专业意见");
        addAlias(aliases, "结论与执行计划", "conclusionandactionplan");
        addAlias(aliases, "手术指征与禁忌评估", "indicationandcontraindicationassessment");
        addAlias(aliases, "拟行手术与麻醉", "plannedprocedureandanesthesia");
        addAlias(aliases, "术前准备与风险告知", "preparationandriskdisclosure");
        addAlias(aliases, "术前讨论结论", "preoperativediscussionconclusion");
        addAlias(aliases, "讨论时间与人员", "timeandpersonnel");
        addAlias(aliases, "术前诊断与手术指征", "diagnosisandindication");
        addAlias(aliases, "拟行术式与风险", "plannedprocedureandrisks");
        addAlias(aliases, "MDT结论", "mdtconclusion");
        addAlias(aliases, "知情同意与备选方案", "consentandalternatives");
        addAlias(aliases, "手术或介入名称", "procedurename");
        addAlias(aliases, "手术部位与标识", "siteandmarking");
        addAlias(aliases, "麻醉方式与人员", "anesthesiaandstaff");
        addAlias(aliases, "手术经过与所见", "proceduredetails", "procedurestepsandfindings");
        addAlias(aliases, "植入物与器械参数", "implantsanddeviceparameters");
        addAlias(aliases, "出血输血与标本", "bloodlosstransfusionandspecimens");
        addAlias(aliases, "术后诊断与情况", "postoperativediagnosisandstatus");
        addAlias(aliases, "术后首次病程", "immediatepostopprogress");
        addAlias(aliases, "生命体征与麻醉恢复", "vitalsignsandvitalrecovery", "vitalsignsandrecovery");
        aliases.put(normalizeKey("Vital Signs and Recovery"), "生命体征与麻醉恢复");
        addAlias(aliases, "术者术前24小时查房", "surgeonpreop24hround");
        addAlias(aliases, "术者术后24小时查房", "surgeonpostop24hround");
        addAlias(aliases, "术后监测与处理", "postoperativemonitoringandplan");
        addAlias(aliases, "出院或死亡情况", "dischargeordeathstatus");
        addAlias(aliases, "出院诊断或死亡诊断", "dischargediagnosisorcauseofdeath");
        addAlias(aliases, "出院医嘱或死亡原因");
        addAlias(aliases, "出院医嘱与随访计划", "dischargeinstructionsandfollowup");
        addAlias(aliases, "谈话时间与地点", "timeandlocation");
        addAlias(aliases, "参加人员及关系", "participantsandrelationships");
        addAlias(aliases, "沟通事由与病情", "purposeandclinicalstatus");
        addAlias(aliases, "告知内容与风险", "disclosureandrisks");
        addAlias(aliases, "患者及家属意见", "patientandfamilyresponse");
        addAlias(aliases, "健教与拒绝或自动出院记录", "educationandrefusalordischargeagainstadvisory");
        addAlias(aliases, "入院情况与诊疗经过", "admissionandcourse");
        addAlias(aliases, "死亡前病情", "conditionbeforedeath");
        addAlias(aliases, "死亡时间与直接原因", "timeandimmediatecauseofdeath");
        addAlias(aliases, "死亡病例讨论意见", "mortalityreview");
        addAlias(aliases, "诊疗计划", "assessment & plan");
        addAlias(aliases, "初步诊断", "admissiondiagnosis");
        addAlias(aliases, "诊疗调整意见", "treatmentchanges");
        addAlias(aliases, "查房查体与分析", "examinationandassessment");
        addAlias(aliases, "查房医师与时间", "roundingphysicianandtime");
        addAlias(aliases, "病情演变", "illnesscourse");
        addAlias(aliases, "下一阶段诊疗计划", "next-stage plan");
        addAlias(aliases, "交班摘要", "shifthandoversummary");
        addAlias(aliases, "接班计划", "incomingshiftplan");
        addAlias(aliases, "转科记录", "transfernote");
        addAlias(aliases, "会诊目的", "reasonforconsultation");
        addAlias(aliases, "会诊意见", "consultantopinion");
        addAlias(aliases, "抢救结果与后续计划", "outcome and follow-up plan");
        addAlias(aliases, "术前指征与风险评估", "indication and pre-procedure assessment");
        addAlias(aliases, "不良反应与术后告知", "adverse events and post-procedure disclosure");
        addAlias(aliases, "输血前评估", "pre-transfusion assessment");
        addAlias(aliases, "术前诊断与指征", "preoperativediagnosisandindication");
        addAlias(aliases, "出血输血与标本", "blood loss, transfusion, and specimens");
        addAlias(aliases, "术后首次病程", "immediate post-op progress");
        addAlias(aliases, "出院医嘱与随访计划", "discharge instructions and follow-up");
        addAlias(aliases, "健教与拒绝或自动出院记录", "education and refusal or discharge against advice");
        TITLE_ALIASES = Collections.unmodifiableMap(aliases);
    }

    private HisSectionEngine() {
    }

    /** Immutable parsed section with exact original-text offsets. */
    public static final class HisSection {
        /** Zero-based section index among recognized headings, or 0 for the untitled fallback. */
        public final int index;
        /** Clean clinical heading without brackets, emphasis, hash marks, or colon. */
        public final String title;
        /** Exact raw heading prefix, including any newline/indent before the body. */
        public final String rawHeader;
        /** Original body bytes/text, including pending markers, without heading text. */
        public final String rawBody;
        /** Plain body suitable for typing: pending wrappers and Markdown decoration removed. */
        public final String cleanBody;
        /** Inclusive start offset of {@link #rawHeader} in the parsed document. */
        public final int startOffset;
        /** Exclusive end offset of {@link #rawBody} in the parsed document. */
        public final int endOffset;

        private static final int NO_SOURCE = -1;
        private final int sourceDocumentLength;
        private final int sourceDocumentHash;

        public HisSection(
                int index,
                String title,
                String rawHeader,
                String rawBody,
                String cleanBody,
                int startOffset,
                int endOffset) {
            this(index, title, rawHeader, rawBody, cleanBody, startOffset, endOffset,
                    NO_SOURCE, 0);
        }

        private HisSection(
                int index,
                String title,
                String rawHeader,
                String rawBody,
                String cleanBody,
                int startOffset,
                int endOffset,
                int sourceDocumentLength,
                int sourceDocumentHash) {
            this.index = index;
            this.title = title != null ? title : "";
            this.rawHeader = rawHeader != null ? rawHeader : "";
            this.rawBody = rawBody != null ? rawBody : "";
            this.cleanBody = cleanBody != null ? cleanBody : "";
            this.startOffset = startOffset;
            this.endOffset = endOffset;
            this.sourceDocumentLength = sourceDocumentLength;
            this.sourceDocumentHash = sourceDocumentHash;
        }

        public int getIndex() {
            return index;
        }

        public String getTitle() {
            return title;
        }

        public String getRawHeader() {
            return rawHeader;
        }

        public String getRawBody() {
            return rawBody;
        }

        public String getCleanBody() {
            return cleanBody;
        }

        public int getStartOffset() {
            return startOffset;
        }

        public int getEndOffset() {
            return endOffset;
        }

        /** Offset immediately after {@link #rawHeader}; this is also the raw-body start. */
        public int getBodyStartOffset() {
            return startOffset + rawHeader.length();
        }

        public boolean hasPendingMarkers() {
            return YellowMarkEngine.hasPending(rawBody);
        }

        public int getPendingMarkerCount() {
            return YellowMarkEngine.countPending(rawBody);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof HisSection)) return false;
            HisSection that = (HisSection) other;
            return index == that.index
                    && startOffset == that.startOffset
                    && endOffset == that.endOffset
                    && Objects.equals(title, that.title)
                    && Objects.equals(rawHeader, that.rawHeader)
                    && Objects.equals(rawBody, that.rawBody)
                    && Objects.equals(cleanBody, that.cleanBody);
        }

        @Override
        public int hashCode() {
            return Objects.hash(index, title, rawHeader, rawBody, cleanBody, startOffset, endOffset);
        }

        @Override
        public String toString() {
            return "HisSection{index=" + index + ", title='" + title + "', startOffset=" + startOffset
                    + ", endOffset=" + endOffset + '}';
        }
    }

    /**
     * Parses recognized line-leading clinical headings. Null or blank input returns an empty list;
     * non-blank input without a recognized heading returns one safe full-document "正文" section.
     */
    public static List<HisSection> parseSections(String documentText) {
        if (documentText == null || documentText.trim().isEmpty()) {
            return Collections.emptyList();
        }

        int length = documentText.length();
        int sourceDocumentHash = documentText.hashCode();
        List<DetectedHeader> headers = new ArrayList<>();
        int lineStart = 0;
        while (lineStart < length) {
            int contentEnd = lineStart;
            while (contentEnd < length) {
                char ch = documentText.charAt(contentEnd);
                if (ch == '\r' || ch == '\n') break;
                contentEnd++;
            }
            int lineEnd = contentEnd;
            if (lineEnd < length) {
                if (documentText.charAt(lineEnd) == '\r' && lineEnd + 1 < length
                        && documentText.charAt(lineEnd + 1) == '\n') {
                    lineEnd += 2;
                } else {
                    lineEnd++;
                }
            }

            String line = documentText.substring(lineStart, contentEnd);
            HeaderMatch match = matchHeader(line);
            if (match != null) {
                String resolvedTitle = resolveTitle(match);
                if (resolvedTitle != null) {
                    headers.add(new DetectedHeader(
                            lineStart, lineStart + match.matchedLength, resolvedTitle));
                }
            }
            lineStart = lineEnd;
        }

        if (headers.isEmpty()) {
            return Collections.singletonList(new HisSection(
                    0,
                    "正文",
                    "",
                    documentText,
                    cleanForTyping(documentText),
                    0,
                    length,
                    length,
                    sourceDocumentHash));
        }

        List<HisSection> sections = new ArrayList<>(headers.size());
        for (int i = 0; i < headers.size(); i++) {
            DetectedHeader header = headers.get(i);
            int nextStart = i + 1 < headers.size() ? headers.get(i + 1).lineStart : length;
            int candidateBodyStart = header.matchedPrefixEnd;
            int bodyStart = candidateBodyStart;
            while (bodyStart < nextStart && Character.isWhitespace(documentText.charAt(bodyStart))) {
                bodyStart++;
            }

            String rawHeader;
            String rawBody;
            int bodyEnd;
            if (bodyStart >= nextStart) {
                // A heading with no body: keep its line terminator outside the section so a later
                // insertion cannot consume or fuse with the following heading's separator.
                bodyStart = candidateBodyStart;
                bodyEnd = candidateBodyStart;
                rawHeader = documentText.substring(header.lineStart, bodyStart);
                rawBody = "";
            } else {
                bodyEnd = nextStart;
                while (bodyEnd > bodyStart && Character.isWhitespace(documentText.charAt(bodyEnd - 1))) {
                    bodyEnd--;
                }
                rawHeader = documentText.substring(header.lineStart, bodyStart);
                rawBody = documentText.substring(bodyStart, bodyEnd);
            }

            sections.add(new HisSection(
                    i,
                    header.canonicalTitle,
                    rawHeader,
                    rawBody,
                    cleanForTyping(rawBody),
                    header.lineStart,
                    bodyEnd,
                    length,
                    sourceDocumentHash));
        }
        return Collections.unmodifiableList(sections);
    }

    /**
     * Replaces only the selected section's body bytes. The exact header, preamble, separators,
     * other sections, and trailing bytes remain untouched.
     *
     * @throws IllegalArgumentException for null input, invalid offsets, or a section that no longer
     *         belongs to {@code originalDoc}
     */
    public static String replaceSectionBody(String originalDoc, HisSection section, String newRawBody) {
        if (originalDoc == null) {
            throw new IllegalArgumentException("originalDoc must not be null");
        }
        if (section == null) {
            throw new IllegalArgumentException("section must not be null");
        }
        if (newRawBody == null) {
            throw new IllegalArgumentException("newRawBody must not be null");
        }

        if (section.sourceDocumentLength != HisSection.NO_SOURCE
                && (section.sourceDocumentLength != originalDoc.length()
                        || section.sourceDocumentHash != originalDoc.hashCode())) {
            throw new IllegalArgumentException("Section is stale or does not belong to this document");
        }

        long bodyStartLong = (long) section.startOffset + section.rawHeader.length();
        if (section.startOffset < 0
                || bodyStartLong < section.startOffset
                || bodyStartLong > section.endOffset
                || section.endOffset > originalDoc.length()) {
            throw new IllegalArgumentException("Section offsets are outside the original document");
        }
        int bodyStart = (int) bodyStartLong;
        if (!originalDoc.startsWith(section.rawHeader, section.startOffset)
                || !originalDoc.substring(bodyStart, section.endOffset).equals(section.rawBody)) {
            throw new IllegalArgumentException("Section is stale or does not belong to this document");
        }

        return originalDoc.substring(0, bodyStart) + newRawBody
                + originalDoc.substring(section.endOffset);
    }

    private static String cleanForTyping(String rawBody) {
        return TypingTextSanitizer.sanitizeForTyping(
                YellowMarkEngine.stripMarkersForTyping(rawBody));
    }

    private static void addAlias(Map<String, String> aliases, String canonical, String... aliasesForTitle) {
        aliases.put(normalizeKey(canonical), canonical);
        for (String alias : aliasesForTitle) {
            aliases.put(normalizeKey(alias), canonical);
        }
    }

    private static String canonicalTitle(String rawTitle) {
        if (rawTitle == null) {
            return null;
        }
        return TITLE_ALIASES.get(normalizeKey(rawTitle));
    }

    private static String resolveTitle(HeaderMatch match) {
        if (!match.explicitBracketFallback) {
            return canonicalTitle(match.rawTitle);
        }
        String title = trimTitle(match.rawTitle);
        if (!isSafeExplicitBracketTitle(title)) {
            return null;
        }
        String canonical = canonicalTitle(title);
        return canonical != null ? canonical : title;
    }

    private static String trimTitle(String rawTitle) {
        if (rawTitle == null) {
            return "";
        }
        int start = 0;
        int end = rawTitle.length();
        while (start < end && Character.isWhitespace(rawTitle.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(rawTitle.charAt(end - 1))) {
            end--;
        }
        return rawTitle.substring(start, end);
    }

    private static boolean isSafeExplicitBracketTitle(String title) {
        if (title.length() < 2 || title.length() > 16) {
            return false;
        }
        return title.indexOf('。') < 0
                && title.indexOf('！') < 0
                && title.indexOf('？') < 0
                && title.indexOf('；') < 0
                && !title.contains("{{")
                && !title.contains("}}")
                && !title.contains("待核:");
    }

    private static String normalizeKey(String value) {
        String collapsed = value.trim().replaceAll("[\\s\\u3000]+", "");
        return collapsed.toLowerCase(Locale.ROOT);
    }

    private static HeaderMatch matchHeader(String line) {
        Matcher explicitBracket = EXPLICIT_BRACKET_HEADER.matcher(line);
        if (explicitBracket.find()) {
            int matchedLength = explicitBracket.group(2) != null
                    ? explicitBracket.start(2) : explicitBracket.end();
            return new HeaderMatch(explicitBracket.group(1), matchedLength, true);
        }

        Matcher bracket = BRACKET_HEADER.matcher(line);
        if (bracket.find()) {
            String openBold = bracket.group(2);
            String closeBold = bracket.group(6);
            String openBracket = bracket.group(3);
            String closeBracket = bracket.group(5);
            boolean matchingBrackets = ("【".equals(openBracket) && "】".equals(closeBracket))
                    || ("[".equals(openBracket) && "]".equals(closeBracket));
            boolean matchingBold = (openBold == null && closeBold == null)
                    || (openBold != null && openBold.equals(closeBold));
            if (matchingBrackets && matchingBold) {
                return new HeaderMatch(bracket.group(4), bracket.end(), false);
            }
        }

        Matcher boldColon = BOLD_COLON_HEADER.matcher(line);
        if (boldColon.find()) {
            return new HeaderMatch(boldColon.group(3), boldColon.end(), false);
        }

        Matcher colon = COLON_HEADER.matcher(line);
        if (colon.find()) {
            String openBold = colon.group(2);
            String closeBold = colon.group(4);
            boolean matchingBold = (openBold == null && closeBold == null)
                    || (openBold != null && openBold.equals(closeBold));
            if (matchingBold) {
                return new HeaderMatch(colon.group(3), colon.end(), false);
            }
        }

        Matcher markdown = MARKDOWN_ONLY_HEADER.matcher(line);
        if (markdown.matches()) {
            return new HeaderMatch(markdown.group(2), markdown.end(), false);
        }
        return null;
    }

    private static final class HeaderMatch {
        final String rawTitle;
        final int matchedLength;
        final boolean explicitBracketFallback;

        HeaderMatch(String rawTitle, int matchedLength, boolean explicitBracketFallback) {
            this.rawTitle = rawTitle;
            this.matchedLength = matchedLength;
            this.explicitBracketFallback = explicitBracketFallback;
        }
    }

    private static final class DetectedHeader {
        final int lineStart;
        final int matchedPrefixEnd;
        final String canonicalTitle;

        DetectedHeader(int lineStart, int matchedPrefixEnd, String canonicalTitle) {
            this.lineStart = lineStart;
            this.matchedPrefixEnd = matchedPrefixEnd;
            this.canonicalTitle = canonicalTitle;
        }
    }
}
