package com.bletyper.app.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Small, dependency-free bilingual string table for frontend integration. Unknown languages fall
 * back to Chinese and unknown keys return a visible, non-throwing fallback containing the key.
 */
public final class UiStrings {
    private static final Map<String, Map<String, String>> VALUES;

    static {
        Map<String, String> zh = new LinkedHashMap<>();
        Map<String, String> en = new LinkedHashMap<>();

        put(zh, en, "tab_home", "首页", "Home");
        put(zh, en, "tab_doc", "文书", "Documents");
        put(zh, en, "tab_library", "资料库", "Library");
        put(zh, en, "tab_settings", "设置", "Settings");

        put(zh, en, "save", "保存", "Save");
        put(zh, en, "cancel", "取消", "Cancel");
        put(zh, en, "confirm", "确认", "Confirm");
        put(zh, en, "delete", "删除", "Delete");
        put(zh, en, "edit", "编辑", "Edit");
        put(zh, en, "close", "关闭", "Close");
        put(zh, en, "back", "返回", "Back");
        put(zh, en, "retry", "重试", "Retry");
        put(zh, en, "copy", "复制", "Copy");
        put(zh, en, "export_backup", "导出备份", "Export Backup");
        put(zh, en, "import_backup", "导入备份", "Import Backup");
        put(zh, en, "new_patient", "新建患者", "New Patient");
        put(zh, en, "generate_record", "生成病历", "Generate Record");
        put(zh, en, "start_typing", "开始打字", "Start Typing");
        put(zh, en, "stop_typing", "停止打字", "Stop Typing");
        put(zh, en, "confirm_and_type", "确认并去标记后发送", "Confirm and Send Without Markers");

        put(zh, en, "settings_title", "设置", "Settings");
        put(zh, en, "settings_doctor", "医生信息", "Clinician Profile");
        put(zh, en, "settings_language", "界面语言", "Display Language");
        put(zh, en, "settings_theme", "外观主题", "Appearance");
        put(zh, en, "settings_api", "AI 接口配置", "AI Configuration");
        put(zh, en, "settings_ble", "蓝牙打字机", "Bluetooth Typing Device");
        put(zh, en, "settings_data", "数据与备份", "Data and Backup");
        put(zh, en, "settings_about", "关于", "About");
        put(zh, en, "save_config", "保存配置", "Save Configuration");
        put(zh, en, "mask_phone_and_id", "隐藏手机号与身份证号", "Mask Phone and Identity Numbers");

        put(zh, en, "language_switch", "切换语言", "Switch Language");
        put(zh, en, "language_zh", "中文", "Chinese");
        put(zh, en, "language_en", "英文", "English");
        put(zh, en, "language_switched_to_zh", "已切换为中文", "Switched to Chinese");
        put(zh, en, "language_switched_to_en", "已切换为英文", "Switched to English");

        put(zh, en, "deadline_status", "质控时限", "Quality-Control Deadlines");
        put(zh, en, "deadline_veto_red", "红线否决", "Red-Line Veto");
        put(zh, en, "deadline_qc_amber", "质控提醒", "Quality Reminder");
        put(zh, en, "deadline_overdue", "已逾期", "Overdue");
        put(zh, en, "deadline_due_now", "已到期", "Due Now");
        put(zh, en, "deadline_on_time", "剩余 {hours} 小时", "{hours} hours remaining");
        put(zh, en, "deadline_overdue_hours", "已逾期 {hours} 小时", "Overdue by {hours} hours");
        put(zh, en, "deadline_completed", "已完成", "Completed");
        put(zh, en, "reminder_title", "病历待办与质控", "Record Tasks and Quality Control");

        put(zh, en, "batch_rounds", "批量查房", "Batch Rounds");
        put(zh, en, "batch_rounds_title", "批量查房归属", "Batch Round Attribution");
        put(zh, en, "batch_start", "开始拆分", "Start Splitting");
        put(zh, en, "batch_processing", "正在识别患者并生成病程…", "Matching patients and drafting progress notes…");
        put(zh, en, "batch_success", "批量查房拆分完成", "Batch round split completed");
        put(zh, en, "batch_empty", "没有可匹配的在院患者", "No matched active inpatients");
        put(zh, en, "batch_unmatched", "未归属片段", "Unmatched Segments");
        put(zh, en, "batch_pending_verify", "待核内容：{count}", "Items to verify: {count}");
        put(zh, en, "batch_patient", "归属患者", "Patient");
        put(zh, en, "batch_confidence", "匹配置信度", "Match Confidence");
        put(zh, en, "batch_confidence_high", "高", "High");
        put(zh, en, "batch_confidence_medium", "中", "Medium");
        put(zh, en, "batch_confidence_low", "低", "Low");
        put(zh, en, "batch_review_required", "请人工核对归属", "Manual attribution review required");

        put(zh, en, "error", "错误", "Error");
        put(zh, en, "error_generic", "操作失败，请稍后重试", "The operation failed. Please try again.");
        put(zh, en, "error_network", "网络连接失败，请检查网络后重试", "Network connection failed. Check the connection and retry.");
        put(zh, en, "error_api_key", "请先填写有效的 API Key", "Enter a valid API key first.");
        put(zh, en, "error_base_url", "请先填写有效的 API Base URL", "Enter a valid API base URL first.");
        put(zh, en, "error_model", "请先填写病历生成模型名", "Enter a generation model first.");
        put(zh, en, "error_no_patients", "当前没有可用的在院患者", "There are no active inpatients available.");
        put(zh, en, "error_invalid_response", "模型返回内容无法解析，请重试", "The model response could not be parsed. Please retry.");
        put(zh, en, "error_empty_transcript", "查房转写内容为空", "The ward-round transcript is empty.");
        put(zh, en, "error_batch_malformed", "批量查房结果格式不正确", "The batch-round response has an invalid format.");
        put(zh, en, "error_unknown_operation", "未知操作", "Unknown operation");

        VALUES = Collections.unmodifiableMap(Map.of(
                "zh", Collections.unmodifiableMap(zh),
                "en", Collections.unmodifiableMap(en)));
    }

    private UiStrings() {
    }

    public static List<String> supportedLanguages() {
        return List.of("zh", "en");
    }

    /** Returns the localized value, falling back to zh for unknown languages. */
    public static String t(String lang, String key) {
        String language = normalizeLanguage(lang);
        String safeKey = key == null ? "" : key;
        String value = VALUES.get(language).get(safeKey);
        if (value != null) return value;
        value = VALUES.get("zh").get(safeKey);
        return value != null ? value : "⟦" + safeKey + "⟧";
    }

    public static boolean hasKey(String key) {
        return key != null && VALUES.get("zh").containsKey(key);
    }

    private static String normalizeLanguage(String lang) {
        return lang != null && lang.trim().toLowerCase(Locale.ROOT).startsWith("en") ? "en" : "zh";
    }

    private static void put(Map<String, String> zh, Map<String, String> en,
                            String key, String zhValue, String enValue) {
        zh.put(key, zhValue);
        en.put(key, enValue);
    }
}
