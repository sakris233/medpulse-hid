package com.bletyper.app.ui;

import com.bletyper.app.model.ClinicalDocCatalog;
import com.bletyper.app.model.ClinicalReminderEngine;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.ThemePalette;
import com.bletyper.app.model.UiStrings;

import java.util.List;
import java.util.Locale;

/**
 * Bilingual UI helper layer built on top of Track 1A {@link UiStrings},
 * {@link ClinicalDocCatalog}, and {@link ClinicalReminderEngine}.
 */
public final class UiI18n {

    public static final String LANG_ZH = "zh";
    public static final String LANG_EN = "en";

    private UiI18n() {
    }

    public static String normalizeLang(String lang) {
        return lang != null && lang.trim().toLowerCase(Locale.ROOT).startsWith("en")
                ? LANG_EN : LANG_ZH;
    }

    public static boolean isEn(String lang) {
        return LANG_EN.equals(normalizeLang(lang));
    }

    public static String t(String lang, String key) {
        return UiStrings.t(normalizeLang(lang), key);
    }

    public static String pick(String lang, String zh, String en) {
        return isEn(lang) ? en : zh;
    }

    public static String docTitle(ClinicalDocCatalog.ClinicalDocumentSpec spec, String lang) {
        if (spec == null) return "";
        return isEn(lang) ? spec.getTitleEn() : spec.getTitleZh();
    }

    public static String docTitleById(String docTypeIdOrName, String lang) {
        ClinicalDocCatalog.ClinicalDocumentSpec spec = ClinicalDocCatalog.resolve(docTypeIdOrName);
        if (spec != null) {
            return docTitle(spec, lang);
        }
        return docTypeIdOrName != null ? docTypeIdOrName : "";
    }

    public static String groupTitle(ClinicalDocCatalog.DocumentGroup group, String lang) {
        if (group == null) return "";
        return isEn(lang) ? group.getTitleEn() : group.getTitleZh();
    }

    public static String skeleton(ClinicalDocCatalog.ClinicalDocumentSpec spec, String lang) {
        if (spec == null) return "";
        return isEn(lang) ? spec.getSkeletonEn() : spec.getSkeletonZh();
    }

    public static List<String> inquiryPrompts(ClinicalDocCatalog.ClinicalDocumentSpec spec, String lang) {
        if (spec == null) return java.util.Collections.emptyList();
        return isEn(lang) ? spec.getInquiryPromptsEn() : spec.getInquiryPromptsZh();
    }

    public static List<String> qcRedlines(ClinicalDocCatalog.ClinicalDocumentSpec spec, String lang) {
        if (spec == null) return java.util.Collections.emptyList();
        return isEn(lang) ? spec.getQcRedlinesEn() : spec.getQcRedlinesZh();
    }

    public static String timeRule(ClinicalDocCatalog.ClinicalDocumentSpec spec, String lang) {
        if (spec == null) return "";
        return isEn(lang) ? spec.getTimeRuleEn() : spec.getTimeRuleZh();
    }

    public static String reminderTitle(ClinicalReminderEngine.ReminderItem item, String lang) {
        if (item == null) return "";
        return isEn(lang) ? item.getTitleEn() : item.getTitleZh();
    }

    public static String reminderDetail(ClinicalReminderEngine.ReminderItem item, String lang) {
        if (item == null) return "";
        return isEn(lang) ? item.getDetailEn() : item.getDetailZh();
    }

    public static String formatReminderHours(ClinicalReminderEngine.ReminderItem item, String lang) {
        if (item == null) return "";
        double hrs = item.getRemainingHours();
        if (item.isOverdue()) {
            String formatted = formatOneDecimal(Math.abs(hrs));
            return t(lang, "deadline_overdue_hours").replace("{hours}", formatted);
        }
        if (Math.abs(hrs) < 0.05) {
            return t(lang, "deadline_due_now");
        }
        String formatted = formatOneDecimal(hrs);
        return t(lang, "deadline_on_time").replace("{hours}", formatted);
    }

    public static String formatReminderHoursCompact(ClinicalReminderEngine.ReminderItem item, String lang) {
        if (item == null) return "";
        double hrs = item.getRemainingHours();
        boolean en = isEn(lang);
        if (item.isOverdue()) {
            String formatted = formatOneDecimal(Math.abs(hrs));
            return en ? ("Overdue " + formatted + "h") : ("超期 " + formatted + "h");
        }
        if (Math.abs(hrs) < 0.05) {
            return en ? "Due now" : "已到期";
        }
        String formatted = formatOneDecimal(hrs);
        return en ? (formatted + "h left") : ("剩 " + formatted + "h");
    }

    private static String formatOneDecimal(double val) {
        double rounded = Math.round(val * 10.0) / 10.0;
        if (Math.abs(rounded - Math.rint(rounded)) < 1e-6) {
            return String.valueOf((long) Math.rint(rounded));
        }
        return String.format(Locale.US, "%.1f", rounded);
    }

    public static String severityLabel(String severityLevel, String lang) {
        String norm = PatientRecord.normalizeSeverityLevel(severityLevel);
        if (PatientRecord.SEVERITY_CRITICAL.equals(norm)) {
            return pick(lang, "病危", "Critical");
        }
        if (PatientRecord.SEVERITY_SERIOUS.equals(norm)) {
            return pick(lang, "病重", "Serious");
        }
        return pick(lang, "一般稳定", "Stable");
    }

    public static String opGradeLabel(int grade, String lang) {
        int g = Math.max(0, Math.min(4, grade));
        switch (g) {
            case 1: return pick(lang, "一级手术", "Grade 1");
            case 2: return pick(lang, "二级手术", "Grade 2");
            case 3: return pick(lang, "三级手术", "Grade 3");
            case 4: return pick(lang, "四级手术 (MDT)", "Grade 4 (MDT)");
            default: return pick(lang, "无手术", "No Surgery");
        }
    }

    public static String accentDisplayName(ThemePalette.Accent a, String lang) {
        if (!isEn(lang)) {
            return UiTheme.accentDisplayName(a);
        }
        if (a == null) return "Clinical Blue";
        switch (a) {
            case TEAL: return "Teal";
            case INDIGO: return "Indigo";
            case GRAPHITE: return "Graphite";
            case CLINICAL_BLUE:
            default: return "Clinical Blue";
        }
    }
}
