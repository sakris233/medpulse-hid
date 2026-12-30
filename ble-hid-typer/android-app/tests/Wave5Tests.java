package com.bletyper.app.tests;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.ai.AiProtocol;
import com.bletyper.app.ai.AsrResult;
import com.bletyper.app.ai.OcrResult;
import com.bletyper.app.ai.PatientInfoExtractor.ExtractedPatientInfo;
import com.bletyper.app.ai.SimpleJson;
import com.bletyper.app.ble.BleDeviceMatcher;
import com.bletyper.app.ble.BleDeviceMatcher.GattBindingDecision;
import com.bletyper.app.media.WavSplitter;
import com.bletyper.app.model.ApiProviderPreset;
import com.bletyper.app.model.HisSectionEngine;
import com.bletyper.app.model.HisSectionEngine.HisSection;
import com.bletyper.app.model.SequentialTypingState;
import com.bletyper.app.model.SequentialTypingState.Phase;
import com.bletyper.app.model.SequentialTypingState.Snapshot;
import com.bletyper.app.model.YellowMarkEngine;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import static com.bletyper.app.tests.TestAssert.assertEquals;
import static com.bletyper.app.tests.TestAssert.assertFalse;
import static com.bletyper.app.tests.TestAssert.assertNotNull;
import static com.bletyper.app.tests.TestAssert.assertNull;
import static com.bletyper.app.tests.TestAssert.assertTrue;

/** Wave 5 pure-Java tests for HIS sections, sequential typing, and the unified AI key contract. */
public final class Wave5Tests {
    private Wave5Tests() {
    }

    public static void registerAll(BiConsumer<String, Runnable> runner) {
        runner.accept("Wave5 HIS same-line bracket and newline sections", checked(Wave5Tests::testBracketSections));
        runner.accept("Wave5 HIS colon and bold heading variants", checked(Wave5Tests::testColonAndBoldSections));
        runner.accept("Wave5 HIS markdown headings and document preamble", checked(Wave5Tests::testMarkdownAndPreamble));
        runner.accept("Wave5 HIS typing cleanup preserves clinical expressions", checked(Wave5Tests::testClinicalCleanBody));
        runner.accept("Wave5 HIS clinical aliases normalize titles", checked(Wave5Tests::testAliases));
        runner.accept("Wave5 HIS replacement preserves every unrelated byte", checked(Wave5Tests::testExactReplacement));
        runner.accept("Wave5 HIS pending confirmation round-trip", checked(Wave5Tests::testPendingRoundTrip));
        runner.accept("Wave5 HIS null blank and untitled fallback", checked(Wave5Tests::testFallback));
        runner.accept("Wave5 HIS replacement guards invalid and stale sections", checked(Wave5Tests::testReplacementGuards));
        runner.accept("Wave5 HIS admission template recognizes every default heading", checked(Wave5Tests::testAdmissionTemplateHeadings));
        runner.accept("Wave5 HIS first course template recognizes every default heading", checked(Wave5Tests::testFirstCourseTemplateHeadings));
        runner.accept("Wave5 HIS daily course template recognizes every default heading", checked(Wave5Tests::testDailyCourseTemplateHeadings));
        runner.accept("Wave5 HIS director ward template recognizes every default heading", checked(Wave5Tests::testDirectorWardTemplateHeadings));
        runner.accept("Wave5 HIS discharge template recognizes every default heading", checked(Wave5Tests::testDischargeTemplateHeadings));
        runner.accept("Wave5 HIS generic bracketed heading parses and replaces exactly", checked(Wave5Tests::testExplicitBracketFallbackAndReplacement));
        runner.accept("Wave5 HIS explicit bracket guards reject pending and prose lines", checked(Wave5Tests::testExplicitBracketGuards));
        runner.accept("Wave5 HIS operative consultation rescue and handoff aliases", checked(Wave5Tests::testExpandedClinicalAliases));
        runner.accept("Wave5 sequential full three-section countdown flow", checked(Wave5Tests::testFullSequentialFlow));
        runner.accept("Wave5 sequential pause and resume uses full delay", checked(Wave5Tests::testPauseResume));
        runner.accept("Wave5 sequential skip advances and completes", checked(Wave5Tests::testSkip));
        runner.accept("Wave5 sequential retry clears current status", checked(Wave5Tests::testRetry));
        runner.accept("Wave5 sequential jump validates and preserves other statuses", checked(Wave5Tests::testJump));
        runner.accept("Wave5 sequential stop blocks timer and active operations", checked(Wave5Tests::testStop));
        runner.accept("Wave5 sequential invalid configuration and empty start", checked(Wave5Tests::testInvalidConfiguration));
        runner.accept("Wave5 sequential snapshots and section list are immutable", checked(Wave5Tests::testSnapshotImmutability));
        runner.accept("Wave5 API unified preset fields and honest badges", checked(Wave5Tests::testUnifiedPresetFields));
        runner.accept("Wave5 API effective base and model resolvers", checked(Wave5Tests::testEffectiveResolvers));
        runner.accept("Wave5 API protocol default dispatch for four unified providers", checked(Wave5Tests::testProtocolDefaultDispatch));
        runner.accept("Wave5 API overrides custom endpoint and capability guards", checked(Wave5Tests::testProtocolOverridesAndCustom));
        runner.accept("Wave5 API client loopback uses effective chat ASR OCR models", checked(Wave5Tests::testClientLoopbackDispatch));
        runner.accept("Wave6 BLE matcher recognizes shared v0.6 service UUID across ESP32-S3 boards", checked(Wave5Tests::testBleMatcherSharedServiceUuidRecognition));
        runner.accept("Wave6 BLE matcher supports legacy NUS service UUID case-insensitively", checked(Wave5Tests::testBleMatcherLegacyNusServiceUuid));
        runner.accept("Wave6 BLE matcher falls back to case-insensitive device names", checked(Wave5Tests::testBleMatcherDeviceNameFallback));
        runner.accept("Wave6 BLE matcher rejects unrelated devices and handles nulls safely", checked(Wave5Tests::testBleMatcherRejectsUnrelatedAndNulls));
        runner.accept("Wave6 BLE matcher formats broadcast display names cleanly", checked(Wave5Tests::testBleMatcherDisplayNameFormatting));
        runner.accept("Wave7 unified core brand uses MedPulse-HID", checked(Wave5Tests::testBrandNameContract));
        runner.accept("Wave6 BLE GATT binding prefers legacy NUS and rejects shared-only legacy writes", checked(Wave5Tests::testGattBindingPriorityAndSharedOnlyContract));
        runner.accept("Wave6 supported hardware copy lists only compile-verified ESP32-S3 families", checked(Wave5Tests::testHonestSupportedHardwareCopy));
    }

    private static void testBracketSections() {
        String doc = "入院记录\n姓名：张伟　　床号：12床\n"
                + "【主诉】右上腹痛2天\n"
                + "【现病史】\n患者2天前无明显诱因出现右上腹痛。\n伴发热，无寒战。\n";
        List<HisSection> sections = HisSectionEngine.parseSections(doc);
        assertEquals(2, sections.size());
        assertEquals("主诉", sections.get(0).title);
        assertEquals("右上腹痛2天", sections.get(0).rawBody);
        assertEquals("【主诉】", sections.get(0).rawHeader);
        assertEquals("现病史", sections.get(1).title);
        assertEquals("【现病史】\n", sections.get(1).rawHeader);
        assertEquals("患者2天前无明显诱因出现右上腹痛。\n伴发热，无寒战。", sections.get(1).rawBody);

        for (HisSection section : sections) {
            assertSourceSpan(doc, section);
            assertFalse(section.rawBody.startsWith(section.title), "rawBody must not start with its title");
            assertFalse(section.cleanBody.startsWith(section.title), "cleanBody must not start with its title");
            assertFalse(section.rawBody.contains("【" + section.title + "】"), "raw body must not repeat its header");
        }
        String firstBody = sections.get(0).cleanBody;
        assertFalse(firstBody.contains("入院记录"), "document title must stay outside section bodies");
        assertFalse(firstBody.contains("姓名：张伟"), "basic-info preamble must stay outside section bodies");
    }

    private static void testColonAndBoldSections() {
        String doc = "主诉：咳嗽3天\n"
                + "**现病史**：患者3天前受凉后咳嗽。\n"
                + "**既往史：**\n高血压病史5年。\n"
                + "家族史: 父亲体健。\n";
        List<HisSection> sections = HisSectionEngine.parseSections(doc);
        assertEquals(4, sections.size());

        assertEquals("主诉", sections.get(0).title);
        assertEquals("主诉：", sections.get(0).rawHeader);
        assertEquals("咳嗽3天", sections.get(0).rawBody);

        assertEquals("现病史", sections.get(1).title);
        assertEquals("**现病史**：", sections.get(1).rawHeader);
        assertEquals("患者3天前受凉后咳嗽。", sections.get(1).rawBody);
        assertEquals("患者3天前受凉后咳嗽。", sections.get(1).cleanBody);

        assertEquals("既往史", sections.get(2).title);
        assertEquals("**既往史：**\n", sections.get(2).rawHeader);
        assertEquals("高血压病史5年。", sections.get(2).rawBody);

        assertEquals("家族史", sections.get(3).title);
        assertEquals("家族史: ", sections.get(3).rawHeader);
        assertEquals("父亲体健。", sections.get(3).rawBody);

        for (HisSection section : sections) {
            assertSourceSpan(doc, section);
            assertFalse(section.rawHeader.contains("【"), "titles must be bracket-free");
            assertFalse(section.cleanBody.contains(section.title), "clean body must not include its heading label");
            assertFalse(section.cleanBody.contains("**"), "bold Markdown must be stripped");
        }
    }

    private static void testMarkdownAndPreamble() {
        String doc = "首次病程记录\n患者：李华，男，65岁。\n"
                + "## 【病例特点】\n1. 老年男性。\n2. 起病急。\n"
                + "## 【诊疗计划】\n完善检查；\n抗感染治疗。\n"
                + "### 拟诊讨论\n重点鉴别肺部感染与肺栓塞。\n";
        List<HisSection> sections = HisSectionEngine.parseSections(doc);
        assertEquals(3, sections.size());
        assertEquals("病例特点", sections.get(0).title);
        assertEquals("## 【病例特点】\n", sections.get(0).rawHeader);
        assertEquals("1. 老年男性。\n2. 起病急。", sections.get(0).rawBody);
        assertEquals("1. 老年男性。\n2. 起病急。", sections.get(0).cleanBody);
        assertEquals("诊疗计划", sections.get(1).title);
        assertEquals("## 【诊疗计划】\n", sections.get(1).rawHeader);
        assertEquals("拟诊讨论", sections.get(2).title);
        assertEquals("### 拟诊讨论\n", sections.get(2).rawHeader);

        for (HisSection section : sections) {
            assertSourceSpan(doc, section);
            assertFalse(section.title.contains("#") || section.title.contains("【") || section.title.contains("】"));
            assertFalse(section.rawBody.contains("首次病程记录"), "document title must not be typed");
            assertFalse(section.cleanBody.contains("患者：李华"), "preamble must not enter clean text");
            assertFalse(section.cleanBody.contains("##"), "Markdown heading marks must not be typed");
        }
    }

    private static void testClinicalCleanBody() {
        String doc = "辅助检查：{{待核:HBsAg_pos}}。体温>38.5℃；引流>50ml；病灶3*4cm，另一处3×4cm。\n"
                + ">38.5℃ 为高热界值，**血常规**见白细胞升高。\n"
                + "1. 复查炎症指标\n2. 调整方案\n";
        HisSection section = HisSectionEngine.parseSections(doc).get(0);
        assertSourceSpan(doc, section);
        assertTrue(section.hasPendingMarkers());
        assertEquals(1, section.getPendingMarkerCount());
        assertTrue(section.rawBody.contains("{{待核:HBsAg_pos}}"), "raw body must preserve pending syntax");
        assertFalse(section.cleanBody.contains("{{待核:"), "pending wrapper must not be typed");
        assertTrue(section.cleanBody.contains("HBsAg_pos"), "underscore clinical token must survive");
        assertTrue(section.cleanBody.contains(">38.5℃"));
        assertTrue(section.cleanBody.contains(">50ml"));
        assertTrue(section.cleanBody.contains("3*4cm"));
        assertTrue(section.cleanBody.contains("3×4cm"));
        assertTrue(section.cleanBody.contains("血常规"), "bold markers stripped, content preserved");
        assertFalse(section.cleanBody.contains("**"));
        assertTrue(section.cleanBody.contains("1. 复查炎症指标\n2. 调整方案"), "numbered lists stay intact");
        assertFalse(section.cleanBody.contains("辅助检查："), "header label is never part of clean body");
    }

    private static void testAliases() {
        String doc = "查体：体温36.8℃。\n"
                + "诊治经过：住院期间抗感染治疗。\n"
                + "出院指导：规律复查。\n"
                + "Chief Complaint: chronic cough\n"
                + "Past Medical History: no chronic disease\n";
        List<HisSection> sections = HisSectionEngine.parseSections(doc);
        assertEquals(5, sections.size());
        assertEquals(Arrays.asList("体格检查", "诊疗经过", "出院医嘱", "主诉", "既往史"), titles(sections));
        assertEquals("查体：", sections.get(0).rawHeader);
        assertEquals("Chief Complaint: ", sections.get(3).rawHeader);
        for (HisSection section : sections) {
            assertSourceSpan(doc, section);
            assertFalse(section.cleanBody.contains(section.rawHeader), "raw header never leaks into clean body");
        }
    }

    private static void testExactReplacement() {
        String preamble = "\uFEFF入院记录\r\n患者：张伟\r\n\r\n";
        String doc = preamble
                + "主诉：咳嗽3天\r\n\r\n"
                + "**现病史**：\r\n患者受凉后咳嗽，伴咳痰。\r\n\r\n"
                + "辅助检查：\r\n血常规未见明显异常。\r\n";
        List<HisSection> sections = HisSectionEngine.parseSections(doc);
        HisSection complaint = sections.get(0);
        String replacement = "咳嗽4天，{{待核:伴咳痰}}";
        String updated = HisSectionEngine.replaceSectionBody(doc, complaint, replacement);
        String expected = doc.substring(0, complaint.getBodyStartOffset()) + replacement
                + doc.substring(complaint.endOffset);

        assertEquals(expected, updated);
        assertEquals(doc.substring(0, complaint.startOffset), updated.substring(0, complaint.startOffset),
                "preamble and preceding bytes must be identical");
        assertEquals(doc.substring(complaint.endOffset), updated.substring(
                        complaint.getBodyStartOffset() + replacement.length()),
                "every byte after the replaced body must be identical");
        assertTrue(updated.contains("\uFEFF入院记录\r\n患者：张伟\r\n\r\n主诉："));
        assertTrue(updated.contains("\r\n\r\n**现病史**：\r\n患者受凉后咳嗽，伴咳痰。\r\n\r\n"));
        assertTrue(updated.contains("辅助检查：\r\n血常规未见明显异常。\r\n"));
    }

    private static void testPendingRoundTrip() {
        String doc = "辅助检查：{{待核:白细胞11.2}}，{{待核:C反应蛋白45}}。\n"
                + "诊疗计划：抗感染治疗。\n";
        List<HisSection> firstParse = HisSectionEngine.parseSections(doc);
        HisSection labs = firstParse.get(0);
        assertTrue(labs.rawBody.contains("{{待核:白细胞11.2}}"));
        assertTrue(labs.rawBody.contains("{{待核:C反应蛋白45}}"));
        String confirmOne = YellowMarkEngine.confirmOne(labs.rawBody, 0);
        String afterOne = HisSectionEngine.replaceSectionBody(doc, labs, confirmOne);

        List<HisSection> secondParse = HisSectionEngine.parseSections(afterOne);
        assertEquals(1, YellowMarkEngine.countPending(secondParse.get(0).rawBody));
        assertEquals(secondParse.get(1).rawBody, firstParse.get(1).rawBody);
        assertTrue(secondParse.get(0).rawBody.contains("{{待核:C反应蛋白45}}"));
        assertFalse(secondParse.get(0).rawBody.contains("{{待核:白细胞11.2}}"));

        String confirmAll = YellowMarkEngine.confirmAll(secondParse.get(0).rawBody);
        String afterAll = HisSectionEngine.replaceSectionBody(afterOne, secondParse.get(0), confirmAll);
        HisSection completedLabs = HisSectionEngine.parseSections(afterAll).get(0);
        assertEquals(0, YellowMarkEngine.countPending(completedLabs.rawBody));
        assertTrue(completedLabs.cleanBody.contains("白细胞11.2"));
        assertTrue(completedLabs.cleanBody.contains("C反应蛋白45"));
        assertEquals("辅助检查：", completedLabs.rawHeader);
        assertThrows(IllegalArgumentException.class,
                () -> HisSectionEngine.replaceSectionBody(afterOne, labs, "再次改写"),
                "a section parsed from the old document must be rejected as stale");
    }

    private static void testFallback() {
        assertEquals(0, HisSectionEngine.parseSections(null).size(), "null input is explicitly empty");
        assertEquals(0, HisSectionEngine.parseSections("").size(), "empty input is explicitly empty");
        assertEquals(0, HisSectionEngine.parseSections(" \r\n\t").size(), "blank input is explicitly empty");

        String untitled = "\r\n门诊复诊，建议继续观察。\r\n**血常规**未见明显异常。\r\n";
        List<HisSection> fallback = HisSectionEngine.parseSections(untitled);
        assertEquals(1, fallback.size());
        HisSection only = fallback.get(0);
        assertEquals("正文", only.title);
        assertEquals("", only.rawHeader);
        assertEquals(untitled, only.rawBody);
        assertEquals(0, only.startOffset);
        assertEquals(untitled.length(), only.endOffset);
        assertFalse(only.cleanBody.contains("**"));
        assertTrue(only.cleanBody.contains("门诊复诊，建议继续观察。"), "non-blank text is never dropped");

        String titledWithoutSections = "入院记录\r\n姓名：张伟\r\n";
        HisSection titledFallback = HisSectionEngine.parseSections(titledWithoutSections).get(0);
        assertEquals("正文", titledFallback.title);
        assertEquals(titledWithoutSections, titledFallback.rawBody,
                "the no-header fallback covers the entire original document");
    }

    private static void testReplacementGuards() {
        String doc = "主诉：咳嗽";
        HisSection valid = HisSectionEngine.parseSections(doc).get(0);
        assertThrows(IllegalArgumentException.class,
                () -> HisSectionEngine.replaceSectionBody(null, valid, "x"),
                "null original document must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> HisSectionEngine.replaceSectionBody(doc, null, "x"),
                "null section must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> HisSectionEngine.replaceSectionBody(doc, valid, null),
                "null replacement must be rejected");

        HisSection outOfRange = new HisSection(0, "主诉", "主诉：", "咳嗽", "咳嗽", 20, 22);
        assertThrows(IllegalArgumentException.class,
                () -> HisSectionEngine.replaceSectionBody(doc, outOfRange, "x"),
                "out-of-range offsets must be rejected");
        HisSection wrongBody = new HisSection(0, "主诉", "主诉：", "发热", "发热", 0, 5);
        assertThrows(IllegalArgumentException.class,
                () -> HisSectionEngine.replaceSectionBody(doc, wrongBody, "x"),
                "a section with mismatched original text must be rejected");

        String updated = HisSectionEngine.replaceSectionBody(doc, valid, "咳嗽4天");
        assertThrows(IllegalArgumentException.class,
                () -> HisSectionEngine.replaceSectionBody(updated, valid, "再次改写"),
                "a length-changing rewrite must make prior parsed sections stale");
        String sameLength = HisSectionEngine.replaceSectionBody(doc, valid, "发热");
        assertThrows(IllegalArgumentException.class,
                () -> HisSectionEngine.replaceSectionBody(sameLength, valid, "再次改写"),
                "a same-length rewrite elsewhere still invalidates the parsed section");
    }

    private static void testAdmissionTemplateHeadings() {
        String doc = "入院记录\n患者：张伟，男，56岁。\n"
                + "【主诉】反复胸闷3天。\n"
                + "【现病史】3天前受凉后出现胸闷、心悸。\n"
                + "【既往史】否认高血压及糖尿病史。\n"
                + "【体格检查】T 36.5℃，双肺呼吸音清。\n"
                + "【辅助检查】肌钙蛋白I 0.48 ng/mL。\n"
                + "【初步诊断】急性心肌炎。\n"
                + "【诊疗计划】完善心肌酶谱及心脏彩超。\n";
        assertTemplateDocument(
                doc,
                "admission",
                new String[] {"主诉", "现病史", "既往史", "体格检查", "辅助检查", "初步诊断", "诊疗计划"},
                new String[] {
                        "反复胸闷3天。",
                        "3天前受凉后出现胸闷、心悸。",
                        "否认高血压及糖尿病史。",
                        "T 36.5℃，双肺呼吸音清。",
                        "肌钙蛋白I 0.48 ng/mL。",
                        "急性心肌炎。",
                        "完善心肌酶谱及心脏彩超。"
                });
    }

    private static void testFirstCourseTemplateHeadings() {
        String doc = "首次病程记录\n"
                + "【病例特点】老年男性，急性起病。\n"
                + "【拟诊讨论与诊断依据】结合病史及心肌酶升高支持急性心肌炎。\n"
                + "【鉴别诊断】重点鉴别急性冠脉综合征。\n"
                + "【诊疗计划】复查心肌酶谱并予营养心肌治疗。\n";
        assertTemplateDocument(
                doc,
                "first course",
                new String[] {"病例特点", "拟诊讨论与诊断依据", "鉴别诊断", "诊疗计划"},
                new String[] {
                        "老年男性，急性起病。",
                        "结合病史及心肌酶升高支持急性心肌炎。",
                        "重点鉴别急性冠脉综合征。",
                        "复查心肌酶谱并予营养心肌治疗。"
                });
    }

    private static void testDailyCourseTemplateHeadings() {
        String doc = "日常病程记录\n"
                + "【今日查房情况】患者体温正常，胸闷较前缓解。\n"
                + "【辅助检查回报】血常规未见明显异常。\n"
                + "【诊疗调整意见】继续当前治疗，明日复查心肌酶。\n";
        assertTemplateDocument(
                doc,
                "daily course",
                new String[] {"今日查房情况", "辅助检查回报", "诊疗调整意见"},
                new String[] {
                        "患者体温正常，胸闷较前缓解。",
                        "血常规未见明显异常。",
                        "继续当前治疗，明日复查心肌酶。"
                });
    }

    private static void testDirectorWardTemplateHeadings() {
        String doc = "主任医师查房记录\n查房日期：2026-12-29\n"
                + "【查房医师与时间】王主任医师，2026-12-29 08:30。\n"
                + "【病情汇报】住院医师汇报患者胸闷较前减轻。\n"
                + "【查房查体与分析】双肺呼吸音清，考虑当前治疗有效。\n"
                + "【诊疗调整意见】维持原方案，加强活动耐量评估。\n";
        assertTemplateDocument(
                doc,
                "director ward",
                new String[] {"查房医师与时间", "病情汇报", "查房查体与分析", "诊疗调整意见"},
                new String[] {
                        "王主任医师，2026-12-29 08:30。",
                        "住院医师汇报患者胸闷较前减轻。",
                        "双肺呼吸音清，考虑当前治疗有效。",
                        "维持原方案，加强活动耐量评估。"
                });
    }

    private static void testDischargeTemplateHeadings() {
        String doc = "出院记录\n"
                + "【入院情况】因反复胸闷3天入院。\n"
                + "【诊疗经过】予营养心肌及对症治疗后症状缓解。\n"
                + "【出院情况】无胸闷心悸，生命体征平稳。\n"
                + "【出院诊断】急性心肌炎。\n"
                + "【出院医嘱】规律作息，1周后门诊复查。\n";
        assertTemplateDocument(
                doc,
                "discharge",
                new String[] {"入院情况", "诊疗经过", "出院情况", "出院诊断", "出院医嘱"},
                new String[] {
                        "因反复胸闷3天入院。",
                        "予营养心肌及对症治疗后症状缓解。",
                        "无胸闷心悸，生命体征平稳。",
                        "急性心肌炎。",
                        "规律作息，1周后门诊复查。"
                });
    }

    private static void testExplicitBracketFallbackAndReplacement() {
        String doc = "入院记录\r\n"
                + "【主诉】咳嗽3天\r\n"
                + "【自定义临床小结】：夜间咳嗽减轻，精神可。\r\n"
                + "## __【自定义随访安排】__：\r\n"
                + "一周后门诊复诊。\r\n"
                + "【诊疗计划】继续观察。\r\n";
        List<HisSection> sections = HisSectionEngine.parseSections(doc);
        assertEquals(Arrays.asList("主诉", "自定义临床小结", "自定义随访安排", "诊疗计划"),
                titles(sections));
        for (HisSection section : sections) {
            assertSourceSpan(doc, section);
        }

        HisSection summary = sections.get(1);
        assertEquals("【自定义临床小结】：", summary.rawHeader);
        assertEquals("夜间咳嗽减轻，精神可。", summary.rawBody);
        assertEquals("夜间咳嗽减轻，精神可。", summary.cleanBody);
        assertFalse(summary.rawBody.contains("【自定义临床小结】"));
        assertFalse(summary.cleanBody.contains("【自定义临床小结】"));

        HisSection followUp = sections.get(2);
        assertEquals("## __【自定义随访安排】__：\r\n", followUp.rawHeader);
        assertEquals("一周后门诊复诊。", followUp.rawBody);
        assertEquals("一周后门诊复诊。", followUp.cleanBody);
        assertFalse(followUp.rawBody.contains("【自定义随访安排】"));
        assertFalse(followUp.cleanBody.contains("【自定义随访安排】"));

        String summaryReplacement = "夜间咳嗽明显减轻，睡眠改善。";
        String afterSummary = HisSectionEngine.replaceSectionBody(doc, summary, summaryReplacement);
        String expectedAfterSummary = doc.substring(0, summary.getBodyStartOffset())
                + summaryReplacement + doc.substring(summary.endOffset);
        assertEquals(expectedAfterSummary, afterSummary, "same-line custom body replacement must be exact");
        assertTrue(afterSummary.contains("【自定义临床小结】：" + summaryReplacement + "\r\n"));
        assertTrue(afterSummary.contains("【主诉】咳嗽3天\r\n"), "preceding section must stay intact");
        assertTrue(afterSummary.contains("## __【自定义随访安排】__：\r\n一周后门诊复诊。\r\n"),
                "following raw heading markup and body must stay intact");

        List<HisSection> reparsed = HisSectionEngine.parseSections(afterSummary);
        assertEquals(sections.size(), reparsed.size(), "replacement must not add or remove sections");
        assertEquals(summaryReplacement, reparsed.get(1).rawBody);
        assertEquals(followUp.rawHeader, reparsed.get(2).rawHeader);
        assertEquals(followUp.rawBody, reparsed.get(2).rawBody);

        HisSection reparsedFollowUp = reparsed.get(2);
        String followUpReplacement = "两周后门诊复诊。";
        String afterFollowUp = HisSectionEngine.replaceSectionBody(
                afterSummary, reparsedFollowUp, followUpReplacement);
        String expectedAfterFollowUp = afterSummary.substring(0, reparsedFollowUp.getBodyStartOffset())
                + followUpReplacement + afterSummary.substring(reparsedFollowUp.endOffset);
        assertEquals(expectedAfterFollowUp, afterFollowUp,
                "newline custom body replacement must be exact");
        assertTrue(afterFollowUp.contains("## __【自定义随访安排】__：\r\n" + followUpReplacement + "\r\n"));
        assertTrue(afterFollowUp.contains("【自定义临床小结】：" + summaryReplacement + "\r\n"));
        assertTrue(afterFollowUp.endsWith("【诊疗计划】继续观察。\r\n"),
                "neighboring section bytes must remain untouched");
    }

    private static void testExplicitBracketGuards() {
        String pendingLine = "【{{待核:复核内容}}】";
        String barePendingLine = "【待核:复核内容】";
        String punctuationLine = "【患者今日体温正常，无明显不适。】";
        String overlongLine = "【这是一段超过十六个字符且不应被识别为标题的普通临床叙述内容】";
        String doc = "【主诉】咳嗽3天\r\n"
                + pendingLine + "\r\n"
                + barePendingLine + "\r\n"
                + punctuationLine + "\r\n"
                + overlongLine + "\r\n"
                + "【体格检查】T 36.5℃。\r\n";
        List<HisSection> sections = HisSectionEngine.parseSections(doc);
        assertEquals(Arrays.asList("主诉", "体格检查"), titles(sections),
                "guarded bracketed prose must not become sections");
        for (HisSection section : sections) {
            assertSourceSpan(doc, section);
        }

        HisSection complaint = sections.get(0);
        String expectedRawBody = "咳嗽3天\r\n" + pendingLine + "\r\n"
                + barePendingLine + "\r\n" + punctuationLine + "\r\n" + overlongLine;
        assertEquals(expectedRawBody, complaint.rawBody,
                "rejected lines must remain in the preceding section body");
        assertTrue(complaint.rawBody.contains("{{待核:复核内容}}"),
                "pending marker syntax must remain in raw body text");
        assertEquals(1, complaint.getPendingMarkerCount());
        assertTrue(complaint.cleanBody.contains("复核内容"),
                "pending content remains part of the section for typing");
        assertTrue(sections.get(1).rawBody.contains("T 36.5℃。"));
    }

    private static void testExpandedClinicalAliases() {
        String doc = "手术过程：常规消毒铺巾，顺利切除病灶。\n"
                + "术后处置：\n抗感染、补液及对症支持。\n"
                + "**会诊理由**：明确诊断并指导下一步治疗。\n"
                + "### 会诊结论\n建议转科进一步治疗。\n"
                + "【抢救过程】胸外按压及电除颤。\n"
                + "交班记录：患者生命体征稳定。\n"
                + "接班安排：\n每小时监测生命体征。\n";
        assertTemplateDocument(
                doc,
                "expanded aliases",
                new String[] {"手术经过", "术后处理", "会诊目的", "会诊意见", "抢救经过", "交班摘要", "接班计划"},
                new String[] {
                        "常规消毒铺巾，顺利切除病灶。",
                        "抗感染、补液及对症支持。",
                        "明确诊断并指导下一步治疗。",
                        "建议转科进一步治疗。",
                        "胸外按压及电除颤。",
                        "患者生命体征稳定。",
                        "每小时监测生命体征。"
                });
    }

    private static void testFullSequentialFlow() {
        List<HisSection> sections = threeSections();
        SequentialTypingState state = new SequentialTypingState();
        Snapshot initial = state.start(sections);
        assertEquals(Phase.COUNTDOWN, initial.phase);
        assertEquals(0, initial.currentIndex);
        assertEquals(3, initial.remainingSeconds);
        assertEquals("主诉", initial.currentSection.title);
        assertTrue(initial.hasCurrentSection());
        assertFalse(initial.canTypeCurrent());

        Snapshot two = state.tickOneSecond();
        assertEquals(Phase.COUNTDOWN, two.phase);
        assertEquals(2, two.remainingSeconds);
        Snapshot one = state.tickOneSecond();
        assertEquals(Phase.COUNTDOWN, one.phase);
        assertEquals(1, one.remainingSeconds);
        Snapshot typing0 = state.tickOneSecond();
        assertEquals(Phase.TYPING, typing0.phase);
        assertEquals(0, typing0.remainingSeconds);
        assertTrue(typing0.canTypeCurrent());
        assertEquals(Phase.TYPING, state.tickOneSecond().phase, "typing ticks are safe no-ops");

        Snapshot next1 = state.onCurrentSectionTyped();
        assertEquals(Phase.COUNTDOWN, next1.phase);
        assertEquals(1, next1.currentIndex);
        assertEquals(3, next1.remainingSeconds);
        assertTrue(next1.completedIndexes.contains(0));
        assertEquals("现病史", next1.currentSection.title);

        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        Snapshot next2 = state.onCurrentSectionTyped();
        assertEquals(Phase.COUNTDOWN, next2.phase);
        assertEquals(2, next2.currentIndex);
        assertEquals(3, next2.remainingSeconds);
        assertEquals(new LinkedHashSet<>(Arrays.asList(0, 1)), next2.completedIndexes);

        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        Snapshot done = state.onCurrentSectionTyped();
        assertEquals(Phase.COMPLETED, done.phase);
        assertEquals(0, done.remainingSeconds);
        assertEquals(new LinkedHashSet<>(Arrays.asList(0, 1, 2)), done.completedIndexes);
        assertTrue(done.skippedIndexes.isEmpty());
        assertTrue(done.isFinished());
        assertTrue(done.isTerminal());
        assertFalse(done.hasCurrentSection());
        assertNull(done.currentSection);
        assertEquals(Phase.COMPLETED, state.tickOneSecond().phase, "completed timer ticks are no-ops");
        assertEquals(0, state.tickOneSecond().remainingSeconds);
    }

    private static void testPauseResume() {
        SequentialTypingState state = new SequentialTypingState(5);
        Snapshot started = state.start(threeSections());
        assertEquals(5, started.remainingSeconds, "configured delay is used by start(List)");
        state.tickOneSecond();
        state.tickOneSecond();
        Snapshot paused = state.pause();
        assertEquals(Phase.PAUSED, paused.phase);
        assertEquals(0, paused.currentIndex);
        assertEquals(3, paused.remainingSeconds, "pause preserves the visible remaining value");
        assertTrue(paused.canResume());
        assertEquals(3, state.tickOneSecond().remainingSeconds, "ticks cannot advance a paused timer");
        assertEquals(3, state.pause().remainingSeconds, "pausing again is a no-op");

        Snapshot resumed = state.resume();
        assertEquals(Phase.COUNTDOWN, resumed.phase);
        assertEquals(0, resumed.currentIndex, "resume preserves section position");
        assertEquals(5, resumed.remainingSeconds, "resume always starts a fresh full countdown");
        assertEquals(5, state.resume().remainingSeconds, "resume outside PAUSED is a no-op");
        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        assertEquals(Phase.TYPING, state.tickOneSecond().phase);

        Snapshot pausedWhileTyping = state.pause();
        assertEquals(Phase.PAUSED, pausedWhileTyping.phase);
        assertEquals(0, pausedWhileTyping.remainingSeconds);
        Snapshot afterTypingPause = state.resume();
        assertEquals(Phase.COUNTDOWN, afterTypingPause.phase);
        assertEquals(5, afterTypingPause.remainingSeconds);
        assertEquals("主诉", afterTypingPause.currentSection.title);
    }

    private static void testSkip() {
        SequentialTypingState state = new SequentialTypingState();
        state.start(threeSections());
        Snapshot skip0 = state.skipCurrent();
        assertEquals(Phase.COUNTDOWN, skip0.phase);
        assertEquals(1, skip0.currentIndex);
        assertEquals(3, skip0.remainingSeconds);
        assertEquals(new LinkedHashSet<>(Collections.singletonList(0)), skip0.skippedIndexes);
        assertTrue(skip0.completedIndexes.isEmpty());
        state.tickOneSecond();
        Snapshot skip1 = state.skipCurrent();
        assertEquals(2, skip1.currentIndex);
        assertEquals(3, skip1.remainingSeconds, "skip always gives the next section a full countdown");
        assertEquals(new LinkedHashSet<>(Arrays.asList(0, 1)), skip1.skippedIndexes);
        Snapshot done = state.skipCurrent();
        assertEquals(Phase.COMPLETED, done.phase);
        assertEquals(new LinkedHashSet<>(Arrays.asList(0, 1, 2)), done.skippedIndexes);
        assertTrue(done.completedIndexes.isEmpty());
        assertTrue(done.isFinished());
        assertFalse(done.hasCurrentSection());
        assertEquals(Phase.COMPLETED, state.skipCurrent().phase, "skip after completion is a no-op");
    }

    private static void testRetry() {
        SequentialTypingState state = new SequentialTypingState(4);
        state.start(threeSections());
        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        assertEquals(Phase.TYPING, state.getPhase());
        Snapshot retry0 = state.retryCurrent();
        assertEquals(Phase.COUNTDOWN, retry0.phase);
        assertEquals(0, retry0.currentIndex);
        assertEquals(4, retry0.remainingSeconds);
        assertTrue(retry0.completedIndexes.isEmpty());

        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        state.onCurrentSectionTyped();
        state.skipCurrent();
        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        Snapshot finished = state.onCurrentSectionTyped();
        assertEquals(Phase.COMPLETED, finished.phase);
        assertEquals(new LinkedHashSet<>(Arrays.asList(0, 2)), finished.completedIndexes);
        assertEquals(new LinkedHashSet<>(Collections.singletonList(1)), finished.skippedIndexes);

        Snapshot retryLast = state.retryCurrent();
        assertEquals(Phase.COUNTDOWN, retryLast.phase);
        assertEquals(2, retryLast.currentIndex);
        assertEquals(4, retryLast.remainingSeconds);
        assertFalse(retryLast.completedIndexes.contains(2), "retry clears the current completed status");
        assertTrue(retryLast.completedIndexes.contains(0), "other completed indexes remain");
        assertEquals(new LinkedHashSet<>(Collections.singletonList(1)), retryLast.skippedIndexes);
    }

    private static void testJump() {
        SequentialTypingState state = new SequentialTypingState();
        state.start(threeSections());
        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        state.onCurrentSectionTyped();
        assertEquals(1, state.getCurrentIndex());

        Snapshot jumped = state.jumpTo(2);
        assertEquals(Phase.COUNTDOWN, jumped.phase);
        assertEquals(2, jumped.currentIndex);
        assertEquals(3, jumped.remainingSeconds);
        assertEquals("辅助检查", jumped.currentSection.title);
        assertEquals(new LinkedHashSet<>(Collections.singletonList(0)), jumped.completedIndexes);

        assertThrows(IllegalArgumentException.class, () -> state.jumpTo(-1), "negative jump index");
        assertThrows(IllegalArgumentException.class, () -> state.jumpTo(3), "jump index at size");
        assertEquals(2, state.getCurrentIndex(), "invalid jump leaves state unchanged");
        assertEquals(Phase.COUNTDOWN, state.getPhase());

        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        state.onCurrentSectionTyped();
        Snapshot done = state.onCurrentSectionTyped();
        assertEquals(Phase.COMPLETED, done.phase);
        assertEquals(new LinkedHashSet<>(Arrays.asList(0, 2)), done.completedIndexes);

        Snapshot reopen = state.jumpTo(1);
        assertEquals(Phase.COUNTDOWN, reopen.phase);
        assertEquals(1, reopen.currentIndex);
        assertEquals(new LinkedHashSet<>(Arrays.asList(0, 2)), reopen.completedIndexes,
                "jump clears only the target status and preserves other progress");
    }

    private static void testStop() {
        SequentialTypingState state = new SequentialTypingState();
        state.start(threeSections());
        state.tickOneSecond();
        state.tickOneSecond();
        state.tickOneSecond();
        Snapshot stopped = state.stop();
        assertEquals(Phase.STOPPED, stopped.phase);
        assertEquals(0, stopped.remainingSeconds);
        assertEquals(0, stopped.currentIndex);
        assertFalse(stopped.hasCurrentSection());
        assertNull(stopped.currentSection);
        assertFalse(stopped.isFinished());
        assertTrue(stopped.isTerminal());

        assertEquals(Phase.STOPPED, state.tickOneSecond().phase);
        assertEquals(Phase.STOPPED, state.pause().phase);
        assertEquals(Phase.STOPPED, state.resume().phase);
        assertEquals(Phase.STOPPED, state.skipCurrent().phase);
        assertEquals(Phase.STOPPED, state.retryCurrent().phase);
        assertEquals(Phase.STOPPED, state.onCurrentSectionTyped().phase);
        assertEquals(Phase.STOPPED, state.jumpTo(1).phase, "valid jump after stop is a safe no-op");
        assertEquals(0, state.getCurrentIndex());
        assertTrue(state.getSnapshot().completedIndexes.isEmpty());
        assertThrows(IllegalArgumentException.class, () -> state.jumpTo(99),
                "invalid bounds are still rejected after stop");

        Snapshot restarted = state.start(threeSections());
        assertEquals(Phase.COUNTDOWN, restarted.phase);
        assertEquals(0, restarted.currentIndex);
        assertEquals(3, restarted.remainingSeconds);
        assertTrue(restarted.completedIndexes.isEmpty());
        assertTrue(restarted.skippedIndexes.isEmpty());
    }

    private static void testInvalidConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new SequentialTypingState(0),
                "zero constructor delay");
        assertThrows(IllegalArgumentException.class, () -> new SequentialTypingState(-1),
                "negative constructor delay");

        SequentialTypingState state = new SequentialTypingState();
        assertThrows(IllegalArgumentException.class, () -> state.start(threeSections(), 0),
                "zero start delay");
        assertEquals(Phase.IDLE, state.getPhase(), "invalid delay must not mutate state");
        assertEquals(3, state.getSwitchDelaySeconds());
        assertNull(state.getCurrentSection());

        Snapshot noSections = state.start(null, 4);
        assertEquals(Phase.IDLE, noSections.phase);
        assertEquals(-1, noSections.currentIndex);
        assertEquals(4, state.getSwitchDelaySeconds());
        assertEquals(Phase.IDLE, state.start(Collections.emptyList()).phase);
        assertEquals(Phase.IDLE, state.tickOneSecond().phase);

        state.start(threeSections());
        assertThrows(IllegalArgumentException.class,
                () -> state.start(Arrays.asList(threeSections().get(0), null), 3),
                "null section entry must be rejected before mutation");
        assertEquals(Phase.COUNTDOWN, state.getPhase(), "failed start leaves the prior run intact");
        assertEquals(3, state.getSections().size());
    }

    private static void testSnapshotImmutability() {
        List<HisSection> mutable = new ArrayList<>(threeSections());
        SequentialTypingState state = new SequentialTypingState(4);
        Snapshot saved = state.start(mutable);
        mutable.clear();
        assertEquals(3, saved.sections.size(), "snapshot owns an immutable section list copy");
        assertEquals(3, state.getSections().size(), "state owns an immutable section list copy");
        assertUnsupported(() -> saved.sections.add(saved.sections.get(0)));
        assertUnsupported(() -> state.getSections().clear());
        assertUnsupported(() -> saved.completedIndexes.add(1));
        assertUnsupported(() -> saved.skippedIndexes.add(1));

        state.tickOneSecond();
        assertEquals(4, saved.remainingSeconds, "old snapshot is not mutated by later ticks");
        assertEquals(Phase.COUNTDOWN, state.getSnapshot().phase);
        assertEquals(4, state.getSnapshot().switchDelaySeconds);
        assertEquals(3, saved.getSectionCount());
        assertTrue(saved.isFinished() == false);
    }

    private static void testUnifiedPresetFields() {
        List<ApiProviderPreset> presets = ApiProviderPreset.presets();
        assertEquals(5, presets.size());
        List<String> unifiedIds = Arrays.asList(
                ApiProviderPreset.ID_DEEPSEEK,
                ApiProviderPreset.ID_SILICONFLOW,
                ApiProviderPreset.ID_ZHIPU,
                ApiProviderPreset.ID_DASHSCOPE);
        for (String id : unifiedIds) {
            ApiProviderPreset preset = ApiProviderPreset.findById(id);
            assertNotNull(preset);
            assertTrue(preset.unifiedSingleKey, id + " must be unified");
            assertTrue(preset.isUnifiedSingleKey());
            assertFalse(preset.requiresCustomEndpoint, id + " must not require custom endpoint");
            assertFalse(preset.doesRequireCustomEndpoint());
            assertNotNull(preset.capabilityBadge);
            assertFalse(preset.capabilityBadge.trim().isEmpty());
            assertTrue(preset.capabilityBadge.contains("ASR"));
            assertTrue(preset.capabilityBadge.contains("OCR"));
            assertTrue(preset.capabilityBadge.contains("病历生成"));
        }
        assertEquals("一把 Key 自动覆盖：语音 ASR · 高清 OCR · 病历生成",
                ApiProviderPreset.findById(ApiProviderPreset.ID_DEEPSEEK).capabilityBadge);

        ApiProviderPreset custom = ApiProviderPreset.findById(ApiProviderPreset.ID_CUSTOM);
        assertNotNull(custom);
        assertFalse(custom.unifiedSingleKey);
        assertTrue(custom.requiresCustomEndpoint);
        assertTrue(custom.doesRequireCustomEndpoint());
        assertFalse(custom.capabilityBadge.trim().isEmpty());
        assertFalse(custom.capabilityBadge.contains("自动覆盖"), "custom capabilities must be described honestly");
        assertTrue(custom.capabilityBadge.contains("手动配置"));

        ApiProviderPreset other = new ApiProviderPreset(
                "other", "Other", "https://other.example", "/v1/chat/completions", "chat",
                ApiProviderPreset.AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS, "/v1/audio/transcriptions", "asr",
                ApiProviderPreset.OcrMode.OPENAI_VISION_CHAT, "/v1/chat/completions", "ocr");
        assertFalse(other.unifiedSingleKey);
        assertFalse(other.requiresCustomEndpoint);
        assertFalse(other.capabilityBadge.trim().isEmpty());
    }

    private static void testEffectiveResolvers() {
        List<String> unifiedIds = Arrays.asList(
                ApiProviderPreset.ID_DEEPSEEK,
                ApiProviderPreset.ID_SILICONFLOW,
                ApiProviderPreset.ID_ZHIPU,
                ApiProviderPreset.ID_DASHSCOPE);
        for (String id : unifiedIds) {
            ApiProviderPreset preset = ApiProviderPreset.findById(id);
            assertEquals(preset.baseUrl, ApiProviderPreset.resolveEffectiveBaseUrl(preset, null));
            assertEquals(preset.baseUrl, ApiProviderPreset.resolveEffectiveBaseUrl(preset, "  "));
            assertEquals(preset.chatModel, ApiProviderPreset.resolveEffectiveChatModel(preset, null));
            assertEquals(preset.asrModel, ApiProviderPreset.resolveEffectiveAsrModel(preset, "\t"));
            assertEquals(preset.ocrModel, ApiProviderPreset.resolveEffectiveOcrModel(preset, ""));

            assertEquals("https://gateway.example.com/v1",
                    ApiProviderPreset.resolveEffectiveBaseUrl(preset, " https://gateway.example.com/v1 "));
            assertEquals("override-chat",
                    ApiProviderPreset.resolveEffectiveChatModel(preset, " override-chat "));
            assertEquals("override-asr",
                    ApiProviderPreset.resolveEffectiveAsrModel(preset, " override-asr "));
            assertEquals("override-ocr",
                    ApiProviderPreset.resolveEffectiveOcrModel(preset, " override-ocr "));
            assertEquals(preset.baseUrl,
                    ApiProviderPreset.resolveEffectiveBaseUrl(preset, "https://ignored.example", false));
            assertEquals(preset.chatModel,
                    ApiProviderPreset.resolveEffectiveChatModel(preset, "ignored", false));
            assertEquals(preset.asrModel,
                    ApiProviderPreset.resolveEffectiveAsrModel(preset, "ignored", false));
            assertEquals(preset.ocrModel,
                    ApiProviderPreset.resolveEffectiveOcrModel(preset, "ignored", false));
        }

        ApiProviderPreset custom = ApiProviderPreset.findById(ApiProviderPreset.ID_CUSTOM);
        assertEquals("", ApiProviderPreset.resolveEffectiveBaseUrl(custom, null),
                "custom endpoint must not silently become DeepSeek");
        assertEquals("https://custom.example/v1",
                ApiProviderPreset.resolveEffectiveBaseUrl(custom, " https://custom.example/v1 "));
        assertEquals(custom.chatModel, ApiProviderPreset.resolveEffectiveChatModel(custom, " "));
        assertEquals("custom-chat", ApiProviderPreset.resolveEffectiveChatModel(custom, " custom-chat "));
        assertEquals(custom.asrModel, ApiProviderPreset.resolveEffectiveAsrModel(custom, ""));
        assertEquals(custom.ocrModel, ApiProviderPreset.resolveEffectiveOcrModel(custom, null));

        ApiProviderPreset emptyCustom = new ApiProviderPreset(
                ApiProviderPreset.ID_CUSTOM, "Empty custom", "",
                "/v1/chat/completions", "",
                ApiProviderPreset.AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS, "/v1/audio/transcriptions", "",
                ApiProviderPreset.OcrMode.OPENAI_VISION_CHAT, "/v1/chat/completions", "");
        assertEquals("", ApiProviderPreset.resolveEffectiveBaseUrl(emptyCustom, ""));
        assertEquals("", ApiProviderPreset.resolveEffectiveChatModel(emptyCustom, null));
        assertEquals("", ApiProviderPreset.resolveEffectiveAsrModel(emptyCustom, ""));
        assertEquals("", ApiProviderPreset.resolveEffectiveOcrModel(emptyCustom, null));

        ApiProviderPreset defaulted = ApiProviderPreset.defaultPreset();
        assertEquals(defaulted.baseUrl, ApiProviderPreset.resolveEffectiveBaseUrl(null, null));
        assertEquals(defaulted.chatModel, ApiProviderPreset.resolveEffectiveChatModel(null, ""));
    }

    private static void testProtocolDefaultDispatch() {
        byte[] wav = WavSplitter.wrapPcmAsWav(new byte[3200]);
        byte[] jpeg = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01, 0x02};
        List<String> unifiedIds = Arrays.asList(
                ApiProviderPreset.ID_DEEPSEEK,
                ApiProviderPreset.ID_SILICONFLOW,
                ApiProviderPreset.ID_ZHIPU,
                ApiProviderPreset.ID_DASHSCOPE);
        for (String id : unifiedIds) {
            ApiProviderPreset preset = ApiProviderPreset.findById(id);

            AiProtocol.HttpRequestSpec chat = AiProtocol.buildChatProbeRequest(preset, null, null);
            assertEquals(expectedChatUrl(preset), chat.url, id + " chat endpoint");
            Map<String, Object> chatJson = SimpleJson.parseObject(chat.bodyAsUtf8());
            assertEquals(preset.chatModel, SimpleJson.getString(chatJson, "model"), id + " chat model");

            AiProtocol.HttpRequestSpec asr = AiProtocol.buildAsrRequest(
                    preset, null, null, wav, "sample.wav", "WAVE5_ASR");
            assertEquals(expectedAsrUrl(preset), asr.url, id + " ASR endpoint");
            if (preset.asrMode == ApiProviderPreset.AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS) {
                assertTrue(asr.bodyAsUtf8().contains(preset.asrModel), id + " ASR body must use its own model");
            } else {
                assertFalse(asr.bodyAsUtf8().contains("name=\"model\""),
                        "DeepSeek tools ASR must not send a foreign model field");
            }

            AiProtocol.HttpRequestSpec ocr = AiProtocol.buildOcrRequest(
                    preset, null, null, "检验单", jpeg, "sample.jpg", "WAVE5_OCR");
            assertEquals(expectedOcrUrl(preset), ocr.url, id + " OCR endpoint");
            if (preset.ocrMode == ApiProviderPreset.OcrMode.OPENAI_VISION_CHAT) {
                Map<String, Object> ocrJson = SimpleJson.parseObject(ocr.bodyAsUtf8());
                assertEquals(preset.ocrModel, SimpleJson.getString(ocrJson, "model"), id + " OCR model");
            } else {
                String body = ocr.bodyAsUtf8();
                assertTrue(body.contains("rich_layout_recognition"));
                assertTrue(body.contains("name=\"purpose\""));
                assertFalse(body.contains("deepseek-v"));
            }
        }
    }

    private static void testProtocolOverridesAndCustom() {
        ApiProviderPreset sf = ApiProviderPreset.findById(ApiProviderPreset.ID_SILICONFLOW);
        ApiProviderPreset zhipu = ApiProviderPreset.findById(ApiProviderPreset.ID_ZHIPU);
        ApiProviderPreset deepseek = ApiProviderPreset.defaultPreset();

        AiProtocol.HttpRequestSpec chat = AiProtocol.buildChatRequest(
                sf,
                " https://gateway.example.com/v1 ",
                " custom-chat ",
                "system",
                "user",
                false,
                0.2,
                64);
        assertEquals("https://gateway.example.com/v1/chat/completions", chat.url);
        assertEquals("custom-chat",
                SimpleJson.getString(SimpleJson.parseObject(chat.bodyAsUtf8()), "model"));

        byte[] wav = WavSplitter.wrapPcmAsWav(new byte[1600]);
        AiProtocol.HttpRequestSpec asr = AiProtocol.buildAsrRequest(
                sf, "https://gateway.example.com", "custom-asr", wav, "override.wav", "BOUND");
        assertEquals("https://gateway.example.com/v1/audio/transcriptions", asr.url);
        assertTrue(asr.bodyAsUtf8().contains("custom-asr"));
        assertFalse(asr.bodyAsUtf8().contains(sf.asrModel));

        byte[] jpeg = "JPEGDATA".getBytes(StandardCharsets.UTF_8);
        AiProtocol.HttpRequestSpec vision = AiProtocol.buildOcrRequest(
                sf, "https://gateway.example.com", "vision-x", "检验单", jpeg, "image.jpg", null);
        assertEquals("https://gateway.example.com/v1/chat/completions", vision.url);
        assertEquals("vision-x",
                SimpleJson.getString(SimpleJson.parseObject(vision.bodyAsUtf8()), "model"));

        AiProtocol.HttpRequestSpec correctedVision = AiProtocol.buildOcrRequest(
                zhipu, null, "deepseek-chat", "检验单", jpeg, "image.jpg", null);
        assertEquals(zhipu.ocrModel,
                SimpleJson.getString(SimpleJson.parseObject(correctedVision.bodyAsUtf8()), "model"),
                "a text-only override may only correct to the selected provider's own vision default");
        assertFalse(correctedVision.bodyAsUtf8().contains("qwen"));

        AiProtocol.HttpRequestSpec toolsOcr = AiProtocol.buildOcrRequest(
                deepseek, null, "foreign-ocr-model", "检验单", jpeg, "image.jpg", "BOUND");
        assertTrue(toolsOcr.url.endsWith("/v1/tools/ocr"));
        assertFalse(toolsOcr.bodyAsUtf8().contains("foreign-ocr-model"),
                "models override must not enter multipart tools OCR");
        AiProtocol.HttpRequestSpec toolsAsr = AiProtocol.buildAsrRequest(
                deepseek, null, "foreign-asr-model", wav, "tool.wav", "BOUND");
        assertTrue(toolsAsr.url.endsWith("/v1/tools/asr"));
        assertFalse(toolsAsr.bodyAsUtf8().contains("foreign-asr-model"));
        assertFalse(toolsAsr.bodyAsUtf8().contains("name=\"model\""));

        ApiProviderPreset custom = ApiProviderPreset.findById(ApiProviderPreset.ID_CUSTOM);
        assertEquals("", AiProtocol.resolveChatUrl(custom, null));
        assertEquals("", AiProtocol.resolveAsrUrl(custom, " "));
        assertEquals("", AiProtocol.resolveOcrUrl(custom, ""));
        assertThrows(IllegalArgumentException.class,
                () -> AiProtocol.buildChatRequest(custom, null, null, null, "hi", false, 0, 1),
                "custom chat without an endpoint must fail clearly");
        assertThrows(IllegalArgumentException.class,
                () -> AiProtocol.buildAsrRequest(custom, null, null, wav, "x.wav", "BOUND"),
                "custom ASR without an endpoint must fail clearly");
        assertThrows(IllegalArgumentException.class,
                () -> AiProtocol.buildOcrRequest(custom, null, null, "检验单", jpeg, "x.jpg", null),
                "custom OCR without an endpoint must fail clearly");

        AiProtocol.HttpRequestSpec customChat = AiProtocol.buildChatRequest(
                custom,
                "https://custom.example/v1",
                "custom-chat",
                null,
                "hello",
                false,
                0,
                8);
        assertEquals("https://custom.example/v1/chat/completions", customChat.url);
        assertFalse(customChat.bodyAsUtf8().contains(deepseek.chatModel));
        assertEquals("custom-chat",
                SimpleJson.getString(SimpleJson.parseObject(customChat.bodyAsUtf8()), "model"));
        AiProtocol.HttpRequestSpec customAsr = AiProtocol.buildAsrRequest(
                custom, "https://custom.example", "custom-asr", wav, "custom.wav", "BOUND");
        assertEquals("https://custom.example/v1/audio/transcriptions", customAsr.url);
        assertTrue(customAsr.bodyAsUtf8().contains("custom-asr"));
        AiProtocol.HttpRequestSpec customOcr = AiProtocol.buildOcrRequest(
                custom, "https://custom.example", "custom-vision", "检验单", jpeg, "custom.jpg", null);
        assertEquals("custom-vision",
                SimpleJson.getString(SimpleJson.parseObject(customOcr.bodyAsUtf8()), "model"));

        ApiProviderPreset textOnlyCustom = new ApiProviderPreset(
                ApiProviderPreset.ID_CUSTOM,
                "文本专用自定义",
                "https://text-only.example",
                "/v1/chat/completions",
                "deepseek-chat",
                ApiProviderPreset.AsrMode.OPENAI_AUDIO_TRANSCRIPTIONS,
                "/v1/audio/transcriptions",
                "whisper-1",
                ApiProviderPreset.OcrMode.OPENAI_VISION_CHAT,
                "/v1/chat/completions",
                "deepseek-chat");
        assertThrows(IllegalArgumentException.class,
                () -> AiProtocol.resolveVisionModel(textOnlyCustom, null),
                "text-only custom OCR must fail instead of selecting another vendor's vision model");
    }

    private static void testClientLoopbackDispatch() throws Exception {
        List<String> paths = Collections.synchronizedList(new ArrayList<String>());
        List<String> bodies = Collections.synchronizedList(new ArrayList<String>());
        AtomicInteger chatCalls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            paths.add(path);
            bodies.add(requestBody);
            String response;
            if (path.endsWith("/audio/transcriptions")) {
                response = "{\"text\":\"语音转写成功\",\"duration\":1}";
            } else if (chatCalls.getAndIncrement() == 0) {
                response = "{\"choices\":[{\"message\":{\"content\":"
                        + "\"{\\\"name\\\":\\\"王建军\\\",\\\"gender\\\":\\\"男\\\"}\"}}]}";
            } else {
                response = "{\"choices\":[{\"message\":{\"content\":\"血常规报告\"}}]}";
            }
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            ApiProviderPreset sf = ApiProviderPreset.findById(ApiProviderPreset.ID_SILICONFLOW);

            ExtractedPatientInfo info = AiMedicalClient.extractPatientInfoSync(
                    sf, base, null, "test-key", "16床王建军，男。");
            assertEquals("王建军", info.name);
            assertEquals("男", info.gender);

            byte[] wav = WavSplitter.wrapPcmAsWav(new byte[3200]);
            AsrResult asr = AiMedicalClient.transcribeAudioSync(sf, base, null, "test-key", wav);
            assertEquals("语音转写成功", asr.text);

            byte[] jpeg = "JPEGDATA".getBytes(StandardCharsets.UTF_8);
            OcrResult ocr = AiMedicalClient.recognizeImageOcrSync(
                    sf, base, null, "test-key", "检验单", jpeg);
            assertEquals("血常规报告", ocr.text);
            assertEquals(3, paths.size());
            assertEquals("/v1/chat/completions", paths.get(0));
            assertEquals("/v1/audio/transcriptions", paths.get(1));
            assertEquals("/v1/chat/completions", paths.get(2));

            Map<String, Object> chatJson = SimpleJson.parseObject(bodies.get(0));
            assertEquals(sf.chatModel, SimpleJson.getString(chatJson, "model"));
            assertTrue(bodies.get(1).contains(sf.asrModel), "client ASR must use provider default");
            Map<String, Object> ocrJson = SimpleJson.parseObject(bodies.get(2));
            assertEquals(sf.ocrModel, SimpleJson.getString(ocrJson, "model"));
        } finally {
            server.stop(0);
        }
    }

    private static List<HisSection> threeSections() {
        return HisSectionEngine.parseSections(
                "主诉：咳嗽3天\n现病史：患者受凉后咳嗽。\n辅助检查：血常规。\n");
    }

    private static List<String> titles(List<HisSection> sections) {
        List<String> out = new ArrayList<>();
        for (HisSection section : sections) {
            out.add(section.title);
        }
        return out;
    }

    private static void assertSourceSpan(String doc, HisSection section) {
        assertTrue(section.startOffset >= 0, "start offset must be non-negative");
        assertTrue(section.endOffset <= doc.length(), "end offset must fit the source");
        int bodyStart = section.startOffset + section.rawHeader.length();
        assertEquals(bodyStart, section.getBodyStartOffset(), "body start invariant");
        assertTrue(bodyStart <= section.endOffset, "header cannot extend beyond body end");
        assertEquals(section.rawHeader, doc.substring(section.startOffset, bodyStart),
                "rawHeader must be byte-exact");
        assertEquals(section.rawBody, doc.substring(bodyStart, section.endOffset),
                "rawBody must be byte-exact");
        assertEquals(HisSectionEngine.replaceSectionBody(doc, section, section.rawBody), doc,
                "replacing a body with itself must be a byte-exact round trip");
    }

    private static void assertTemplateDocument(
            String doc,
            String label,
            String[] expectedTitles,
            String[] expectedBodies) {
        assertEquals(expectedTitles.length, expectedBodies.length, label + " fixture length");
        List<HisSection> sections = HisSectionEngine.parseSections(doc);
        assertEquals(expectedTitles.length, sections.size(), label + " section count");
        assertEquals(Arrays.asList(expectedTitles), titles(sections), label + " canonical titles");

        StringBuilder joinedRaw = new StringBuilder();
        StringBuilder joinedClean = new StringBuilder();
        for (int i = 0; i < sections.size(); i++) {
            HisSection section = sections.get(i);
            String expectedTitle = expectedTitles[i];
            assertSourceSpan(doc, section);
            assertTrue(section.rawBody.contains(expectedBodies[i]),
                    label + " raw content must land under " + expectedTitle);
            assertTrue(section.cleanBody.contains(expectedBodies[i]),
                    label + " clean content must land under " + expectedTitle);
            assertFalse(section.rawBody.contains("【") || section.rawBody.contains("】"),
                    label + " raw body leaked a bracketed heading under " + expectedTitle);
            assertFalse(section.cleanBody.contains("【") || section.cleanBody.contains("】"),
                    label + " clean body leaked a bracketed heading under " + expectedTitle);
            if (joinedRaw.length() > 0) {
                joinedRaw.append('\n');
                joinedClean.append('\n');
            }
            joinedRaw.append(section.rawBody);
            joinedClean.append(section.cleanBody);
        }
        assertFalse(joinedRaw.toString().contains("【") || joinedRaw.toString().contains("】"),
                label + " joined raw bodies must not contain heading markup");
        assertFalse(joinedClean.toString().contains("【") || joinedClean.toString().contains("】"),
                label + " joined clean bodies must not contain heading markup");
    }

    private static String expectedChatUrl(ApiProviderPreset preset) {
        if (ApiProviderPreset.ID_DEEPSEEK.equals(preset.id)) {
            return "https://api.deepseek.com/v1/chat/completions";
        }
        if (ApiProviderPreset.ID_SILICONFLOW.equals(preset.id)) {
            return "https://api.siliconflow.cn/v1/chat/completions";
        }
        if (ApiProviderPreset.ID_ZHIPU.equals(preset.id)) {
            return "https://open.bigmodel.cn/api/paas/v4/chat/completions";
        }
        return "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions";
    }

    private static String expectedAsrUrl(ApiProviderPreset preset) {
        if (ApiProviderPreset.ID_DEEPSEEK.equals(preset.id)) {
            return "https://api.deepseek.com/v1/tools/asr";
        }
        if (ApiProviderPreset.ID_SILICONFLOW.equals(preset.id)) {
            return "https://api.siliconflow.cn/v1/audio/transcriptions";
        }
        if (ApiProviderPreset.ID_ZHIPU.equals(preset.id)) {
            return "https://open.bigmodel.cn/api/paas/v4/audio/transcriptions";
        }
        return "https://dashscope.aliyuncs.com/compatible-mode/v1/audio/transcriptions";
    }

    private static String expectedOcrUrl(ApiProviderPreset preset) {
        if (ApiProviderPreset.ID_DEEPSEEK.equals(preset.id)) {
            return "https://api.deepseek.com/v1/tools/ocr";
        }
        return expectedChatUrl(preset);
    }

    private static void testBleMatcherSharedServiceUuidRecognition() {
        List<String> sharedOnly = Collections.singletonList("4fafc201-1fb5-459e-8fcc-c5c9c331914b");
        List<String> sharedUpper = Collections.singletonList("  4FAFC201-1FB5-459E-8FCC-C5C9C331914B ");
        assertTrue(BleDeviceMatcher.matches("XIAO-ESP32S3", sharedOnly),
                "shared UUID must match XIAO ESP32S3 regardless of advertised name");
        assertTrue(BleDeviceMatcher.matches("ESP32-S3-OLED", sharedUpper),
                "shared UUID matching must be case-insensitive and trim whitespace");
        assertTrue(BleDeviceMatcher.matches(null, sharedOnly),
                "shared UUID must match even when broadcast name is null");
        assertTrue(BleDeviceMatcher.matches("", sharedOnly),
                "shared UUID must match even when broadcast name is empty");
        assertTrue(BleDeviceMatcher.hasSupportedServiceUuid(
                Arrays.asList("00001800-0000-1000-8000-00805f9b34fb", "4fafc201-1fb5-459e-8fcc-c5c9c331914b")));
    }

    private static void testBleMatcherLegacyNusServiceUuid() {
        List<String> nusLower = Collections.singletonList("6e400001-b5a3-f393-e0a9-e50e24dcca9e");
        List<String> nusUpper = Collections.singletonList("6E400001-B5A3-F393-E0A9-E50E24DCCA9E");
        assertTrue(BleDeviceMatcher.isSupportedServiceUuid(BleDeviceMatcher.LEGACY_NUS_SERVICE_UUID));
        assertTrue(BleDeviceMatcher.matches("Custom-ESP32S3", nusLower),
                "legacy v0.5 NUS UUID must stay compatible");
        assertTrue(BleDeviceMatcher.matches(null, nusUpper),
                "legacy v0.5 NUS UUID must match case-insensitively with null name");
    }

    private static void testBleMatcherDeviceNameFallback() {
        List<String> emptyUuids = Collections.emptyList();
        assertTrue(BleDeviceMatcher.matches("MedPulse-HID-S3", emptyUuids),
                "medpulse prefix must match without advertised UUID");
        assertTrue(BleDeviceMatcher.matches("medpulse～HID-OLED", null),
                "medpulse lowercase/full-width tilde name must match");
        assertTrue(BleDeviceMatcher.matches("BLE-Typer-S3", emptyUuids),
                "legacy BLE-Typer name must match");
        assertTrue(BleDeviceMatcher.matches("ble_typer_headless", emptyUuids),
                "ble_typer underscore variant must match case-insensitively");
        assertTrue(BleDeviceMatcher.matches("Ward-01-MEDPULSE", emptyUuids),
                "contains fallback must match embedded medpulse token");
    }

    private static void testBleMatcherRejectsUnrelatedAndNulls() {
        assertFalse(BleDeviceMatcher.matches(null, null), "null name and null UUIDs must not match");
        assertFalse(BleDeviceMatcher.matches("   ", Collections.emptyList()), "blank name and empty UUIDs must not match");
        assertFalse(BleDeviceMatcher.matches("Mi Band 8",
                Collections.singletonList("0000180d-0000-1000-8000-00805f9b34fb")),
                "unrelated BLE peripheral must be rejected");
        assertFalse(BleDeviceMatcher.isSupportedServiceUuid(null));
        assertFalse(BleDeviceMatcher.isSupportedServiceUuid("6e400002-b5a3-f393-e0a9-e50e24dcca9e"),
                "RX characteristic UUID must not be mistaken for primary service UUID");
    }

    private static void testBleMatcherDisplayNameFormatting() {
        assertEquals("MedPulse-OLED", BleDeviceMatcher.formatDisplayName("  MedPulse-OLED ", "AA:BB:CC:DD:EE:FF"));
        assertEquals("MedPulse-HID (AA:BB:CC:DD:EE:FF)", BleDeviceMatcher.formatDisplayName("", "AA:BB:CC:DD:EE:FF"));
        assertEquals("MedPulse-HID 硬件打字机", BleDeviceMatcher.formatDisplayName(null, null));
    }

    private static void testBrandNameContract() {
        assertEquals("MedPulse-HID", BleDeviceMatcher.APP_BRAND_NAME,
                "v0.8 core brand name must use the canonical hyphenated spelling");
        assertFalse(BleDeviceMatcher.APP_BRAND_NAME.contains("~") || BleDeviceMatcher.APP_BRAND_NAME.contains("～"),
                "brand name must not use legacy tilde variants");
    }

    private static void testGattBindingPriorityAndSharedOnlyContract() throws IOException {
        assertEquals(GattBindingDecision.LEGACY_NUS_READY,
                BleDeviceMatcher.selectGattBinding(true, true, true, true),
                "both legacy NUS and v0.6 shared services must bind legacy NUS");
        assertTrue(GattBindingDecision.LEGACY_NUS_READY.allowsLegacyOpcodeWrites(),
                "legacy NUS binding is the only mode allowed to emit deployed NUS opcodes");
        assertEquals(GattBindingDecision.LEGACY_NUS_READY,
                BleDeviceMatcher.selectGattBinding(true, true, true, false),
                "NUS-only hardware remains compatible with the deployed opcode map");

        List<String> sharedOnlyUuids = Collections.singletonList(BleDeviceMatcher.SHARED_SERVICE_UUID);
        assertTrue(BleDeviceMatcher.matches("Custom-ESP32S3-OLED", sharedOnlyUuids),
                "discovery must still match a v0.6 shared-only UUID regardless of device name");
        assertTrue(BleDeviceMatcher.matches("medpulse-HID", Collections.emptyList()),
                "medpulse name fragment must remain discoverable");
        assertTrue(BleDeviceMatcher.matches("BLE-Typer-S3", Collections.emptyList()),
                "ble-typer legacy name fragment must remain discoverable");

        assertEquals(GattBindingDecision.INCOMPATIBLE_SHARED_ONLY,
                BleDeviceMatcher.selectGattBinding(false, false, false, true),
                "shared-only discovery must not bind the v0.6 service to the NUS opcode encoder");
        assertFalse(GattBindingDecision.INCOMPATIBLE_SHARED_ONLY.allowsLegacyOpcodeWrites(),
                "shared-only v0.6 service must never receive legacy NUS opcodes");
        assertEquals(GattBindingDecision.INCOMPATIBLE_SHARED_ONLY,
                BleDeviceMatcher.selectGattBinding(true, false, true, true),
                "NUS missing RX must fall back to explicit shared-only incompatibility");
        assertEquals(GattBindingDecision.INCOMPATIBLE_SHARED_ONLY,
                BleDeviceMatcher.selectGattBinding(true, true, false, true),
                "NUS missing TX must fall back to explicit shared-only incompatibility");
        assertEquals(GattBindingDecision.NO_SUPPORTED_SERVICE,
                BleDeviceMatcher.selectGattBinding(true, false, true, false),
                "incomplete NUS without a shared service has no usable binding");

        String controller = readRepoText(
                "android-app/src/com/bletyper/app/ui/BleHidController.java",
                "src/com/bletyper/app/ui/BleHidController.java");
        int helperStart = controller.indexOf("private boolean bindLegacyNusGatt(BluetoothGatt g)");
        int legacyLookup = controller.indexOf("g.getService(LEGACY_SERVICE_UUID)", helperStart);
        int sharedLookup = controller.indexOf("g.getService(SHARED_SERVICE_UUID)", helperStart);
        assertTrue(helperStart >= 0, "controller must centralize GATT binding in the NUS-first helper");
        assertTrue(legacyLookup > helperStart && sharedLookup > legacyLookup,
                "controller must inspect legacy NUS before the shared v0.6 service");
        assertTrue(controller.contains("BleDeviceMatcher.selectGattBinding("),
                "controller must use the tested GATT binding decision helper");
        assertTrue(controller.contains("if (!binding.allowsLegacyOpcodeWrites()) {"),
                "controller must reject any binding that does not allow legacy opcode writes");
        assertTrue(controller.contains("legacyService.getCharacteristic(LEGACY_RX_CHAR_UUID)"),
                "RX must be resolved only from the legacy NUS service");
        assertTrue(controller.contains("legacyService.getCharacteristic(LEGACY_TX_CHAR_UUID)"),
                "TX must be resolved only from the legacy NUS service");
        assertTrue(controller.contains("session.updateError(message);"),
                "shared-only incompatibility must surface an explicit error");
        assertTrue(controller.contains("rxChar != null && legacyNusBound && session.isConnected()"),
                "transport must stay unavailable unless legacy NUS is bound");
        assertTrue(controller.contains("rxChar == null || !legacyNusBound"),
                "write path must reject any non-NUS binding");
        assertFalse(controller.contains("SHARED_RX_CHAR_UUID"),
                "controller must not bind RX to shared v0.6 characteristics");
        assertFalse(controller.contains("SHARED_TX_CHAR_UUID"),
                "controller must not bind TX to shared v0.6 characteristics");
    }

    private static void testHonestSupportedHardwareCopy() throws IOException {
        String expectedCopy = "兼容 ESP32-S3 彩屏 / 无屏迷你版 / XIAO ESP32S3 / OLED 等 MedPulse-HID 硬件打字机";
        String settings = readRepoText(
                "android-app/src/com/bletyper/app/ui/SettingsTabView.java",
                "src/com/bletyper/app/ui/SettingsTabView.java");
        String preview = readRepoText("android-app/preview.html", "preview.html");
        String controller = readRepoText(
                "android-app/src/com/bletyper/app/ui/BleHidController.java",
                "src/com/bletyper/app/ui/BleHidController.java");
        String matcher = readRepoText(
                "android-app/src/com/bletyper/app/ble/BleDeviceMatcher.java",
                "src/com/bletyper/app/ble/BleDeviceMatcher.java");
        assertTrue(settings.contains(expectedCopy),
                "Settings must describe only compile-verified ESP32-S3 hardware families");
        assertTrue(preview.contains(expectedCopy),
                "preview hardware copy must mirror the Settings hardware matrix");

        List<String> unsupportedFamilies = Arrays.asList("pico w", "picow", "nrf52840", "rp2040", "rp2350");
        String settingsLower = settings.toLowerCase(Locale.ROOT);
        String previewLower = preview.toLowerCase(Locale.ROOT);
        String controllerLower = controller.toLowerCase(Locale.ROOT);
        String matcherLower = matcher.toLowerCase(Locale.ROOT);
        for (String family : unsupportedFamilies) {
            assertFalse(settingsLower.contains(family),
                    "Settings must not promote unverified hardware: " + family);
            assertFalse(previewLower.contains(family),
                    "preview must not promote unverified hardware: " + family);
            assertFalse(controllerLower.contains(family),
                    "BleHidController copy/comments must not promote unverified hardware: " + family);
            assertFalse(matcherLower.contains(family),
                    "BleDeviceMatcher copy/comments must not promote unverified hardware: " + family);
        }
    }

    private static String readRepoText(String... candidates) throws IOException {
        for (String candidate : candidates) {
            Path path = Paths.get(candidate);
            if (Files.isRegularFile(path)) {
                return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError("Required repository file not found: " + Arrays.toString(candidates));
    }

    private static void assertUnsupported(ThrowingRunnable action) {
        assertThrows(UnsupportedOperationException.class, action, "view must be unmodifiable");
    }

    private static void assertThrows(
            Class<? extends Throwable> expected,
            ThrowingRunnable action,
            String message) {
        try {
            action.run();
        } catch (Throwable actual) {
            if (expected.isInstance(actual)) {
                return;
            }
            throw new AssertionError((message != null ? message + ": " : "")
                    + "expected " + expected.getSimpleName() + " but got " + actual, actual);
        }
        throw new AssertionError((message != null ? message + ": " : "")
                + "expected " + expected.getSimpleName() + " to be thrown");
    }

    private static Runnable checked(ThrowingRunnable body) {
        return () -> {
            try {
                body.run();
            } catch (AssertionError e) {
                throw e;
            } catch (Throwable t) {
                throw new AssertionError(t.toString(), t);
            }
        };
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
