package com.bletyper.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.bletyper.app.ai.MedicalPromptBuilder;
import com.bletyper.app.model.ClinicalDoc;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.YellowMarkEngine;
import com.bletyper.app.store.DischargePurgePolicy;
import com.bletyper.app.store.ImportMode;
import com.bletyper.app.store.LocalBackupCodec;
import com.bletyper.app.store.TemplateCatalogLogic;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Local JSON persistence for patient lifecycle (inpatient / discharged / recall),
 * medical record timeline (overwrite & new), custom templates, and auto-saved draft.
 *
 * <p>The existing nested models and methods are kept intact for MainActivity. Wave 1B lifecycle,
 * backup and template operations delegate to the pure Java store package so their behavior is
 * covered without Android in the unit-test runner.</p>
 */
public class PatientStore {
    public static final String PREF_THEME_ACCENT_ID = "theme_accent_id";
    public static final String PREF_MASK_PHONE_AND_ID = "mask_phone_and_id";
    public static final String DEFAULT_THEME_ACCENT_ID = "clinical_blue";

    public static class DocRecord {
        public String id;
        public String date;
        public String time;
        public String type;
        public String text;
        public long createdAtMs;
        public long updatedAtMs;
        public int pendingYellowCount;
        public String recordTime;
        public long recordTimeMillis;
        public boolean isBackfill;

        public DocRecord(String id, String date, String time, String type, String text) {
            this(id, date, time, type, text, System.currentTimeMillis(), System.currentTimeMillis());
        }

        public DocRecord(String id, String date, String time, String type, String text,
                         long createdAtMs, long updatedAtMs) {
            this(id, date, time, type, text, createdAtMs, updatedAtMs, 0L, false);
        }

        public DocRecord(String id, String date, String time, String type, String text,
                         long createdAtMs, long updatedAtMs, long recordTimeMillis,
                         boolean isBackfill) {
            this.id = (id == null || id.isEmpty()) ? ("d_" + System.nanoTime()) : id;
            this.date = date != null ? date : "";
            this.time = time != null ? time : "";
            this.type = type != null ? type : "";
            this.text = text != null ? text : "";
            this.createdAtMs = Math.max(0L, createdAtMs);
            this.updatedAtMs = Math.max(this.createdAtMs, updatedAtMs);
            this.pendingYellowCount = YellowMarkEngine.countPending(this.text);
            this.recordTime = "";
            this.recordTimeMillis = 0L;
            this.isBackfill = false;
            if (recordTimeMillis > 0L) setRecordTime(recordTimeMillis);
            this.isBackfill = isBackfill;
        }

        public void setRecordTime(long recordTimeMillis) {
            if (recordTimeMillis > 0L) {
                this.recordTimeMillis = recordTimeMillis;
                this.recordTime = com.bletyper.app.model.RecordTimeValidator.format(recordTimeMillis);
            } else {
                this.recordTimeMillis = 0L;
                this.recordTime = "";
            }
        }

        public boolean setRecordTime(String recordTime) {
            long parsed = com.bletyper.app.model.RecordTimeValidator.parse(recordTime);
            if (parsed <= 0L) return false;
            setRecordTime(parsed);
            return true;
        }

        public boolean hasExplicitRecordTime() {
            return this.recordTimeMillis > 0L
                    || (this.recordTime != null && !this.recordTime.trim().isEmpty());
        }

        public long getEffectiveRecordTimeMillis() {
            if (this.recordTimeMillis > 0L) return this.recordTimeMillis;
            long parsed = com.bletyper.app.model.RecordTimeValidator.parse(this.recordTime);
            if (parsed > 0L) return parsed;
            if (this.createdAtMs > 0L) return this.createdAtMs;
            return Math.max(0L, this.updatedAtMs);
        }

        public long getRecordTimeMillis() {
            return getEffectiveRecordTimeMillis();
        }

        public String getRecordTime() {
            long effective = getEffectiveRecordTimeMillis();
            return effective > 0L
                    ? com.bletyper.app.model.RecordTimeValidator.format(effective) : "";
        }

        public void setBackfill(boolean isBackfill) {
            this.isBackfill = isBackfill;
        }

        public boolean isBackfill() {
            return this.isBackfill;
        }
    }

    public static class Patient {
        public String id;
        public String bed;
        public String name;
        public String sex = "";
        public String age = "";
        public String admNo = "";
        public String diag = "";
        public String phone = "";
        public boolean discharged = false;
        public String dischargeDate = "";
        public long createdAtMs;
        public long dischargedAtMs;
        public String caseType = "";
        public String severityLevel = PatientRecord.SEVERITY_STABLE;
        public boolean starred = false;
        public long admissionAtMs = 0L;
        public long surgeryAtMs = 0L;
        public int operationGrade = 0;
        public long lastInvasiveOpAtMs = 0L;
        public long lastTransfusionAtMs = 0L;
        public long lastRescueAtMs = 0L;
        public boolean historyConfirmSigned = false;
        public String draftText = "";
        /** Per-document-type drafts; legacy {@link #draftText} remains independent. */
        public Map<String, String> docTypeDrafts = new LinkedHashMap<>();
        public Map<String, Long> docTypeDraftRecordTimeMillis = new LinkedHashMap<>();
        public Map<String, Boolean> docTypeDraftBackfill = new LinkedHashMap<>();
        public List<DocRecord> docs = new ArrayList<>();

        public Patient() {
            this.createdAtMs = System.currentTimeMillis();
        }

        /** Returns the isolated draft for a normalized document type, or an empty string. */
        public String getDraftForDocType(String docType) {
            String key = PatientRecord.normalizeDocType(docType);
            if (key.isEmpty()) {
                return "";
            }
            if (this.docTypeDrafts == null) {
                this.docTypeDrafts = new LinkedHashMap<>();
            }
            String value = this.docTypeDrafts.get(key);
            return value != null ? value : "";
        }

        /** Stores a draft only under the normalized document type; blank types are ignored. */
        public void setDraftForDocType(String docType, String draft) {
            String key = PatientRecord.normalizeDocType(docType);
            if (key.isEmpty()) {
                return;
            }
            if (this.docTypeDrafts == null) {
                this.docTypeDrafts = new LinkedHashMap<>();
            }
            this.docTypeDrafts.put(key, draft != null ? draft : "");
        }

        /** Removes only the draft for {@code docType}; every other document type is preserved. */
        public void clearDraftForDocType(String docType) {
            String key = PatientRecord.normalizeDocType(docType);
            if (!key.isEmpty() && this.docTypeDrafts != null) {
                this.docTypeDrafts.remove(key);
            }
            if (!key.isEmpty() && this.docTypeDraftRecordTimeMillis != null) {
                this.docTypeDraftRecordTimeMillis.remove(key);
            }
            if (!key.isEmpty() && this.docTypeDraftBackfill != null) {
                this.docTypeDraftBackfill.remove(key);
            }
        }

        public void setDraftRecordTime(String docType, long recordTimeMillis) {
            String key = PatientRecord.normalizeDocType(docType);
            if (key.isEmpty()) return;
            if (this.docTypeDraftRecordTimeMillis == null) {
                this.docTypeDraftRecordTimeMillis = new LinkedHashMap<>();
            }
            if (recordTimeMillis > 0L) {
                this.docTypeDraftRecordTimeMillis.put(key, recordTimeMillis);
            } else {
                this.docTypeDraftRecordTimeMillis.remove(key);
            }
        }

        public boolean setDraftRecordTime(String docType, String recordTime) {
            long parsed = com.bletyper.app.model.RecordTimeValidator.parse(recordTime);
            if (parsed <= 0L) return false;
            setDraftRecordTime(docType, parsed);
            return true;
        }

        public long getDraftRecordTimeMillis(String docType) {
            String key = PatientRecord.normalizeDocType(docType);
            if (key.isEmpty() || this.docTypeDraftRecordTimeMillis == null) return 0L;
            Long value = this.docTypeDraftRecordTimeMillis.get(key);
            return value != null ? Math.max(0L, value) : 0L;
        }

        public String getDraftRecordTime(String docType) {
            return com.bletyper.app.model.RecordTimeValidator.format(getDraftRecordTimeMillis(docType));
        }

        public void setDraftBackfill(String docType, boolean isBackfill) {
            String key = PatientRecord.normalizeDocType(docType);
            if (key.isEmpty()) return;
            if (this.docTypeDraftBackfill == null) {
                this.docTypeDraftBackfill = new LinkedHashMap<>();
            }
            if (isBackfill) {
                this.docTypeDraftBackfill.put(key, Boolean.TRUE);
            } else {
                this.docTypeDraftBackfill.remove(key);
            }
        }

        public boolean isDraftBackfill(String docType) {
            String key = PatientRecord.normalizeDocType(docType);
            if (key.isEmpty() || this.docTypeDraftBackfill == null) return false;
            return Boolean.TRUE.equals(this.docTypeDraftBackfill.get(key));
        }

        public boolean getDraftBackfill(String docType) {
            return isDraftBackfill(docType);
        }

        public String displayLabel() {
            StringBuilder sb = new StringBuilder();
            if (bed != null && !bed.isEmpty()) sb.append(bed).append(" ");
            sb.append(name != null ? name : "患者");
            if (!sex.isEmpty() || !age.isEmpty()) {
                sb.append("（").append(sex);
                if (!sex.isEmpty() && !age.isEmpty()) sb.append(" ");
                sb.append(age).append("）");
            }
            return sb.toString();
        }
    }

    public static class CustomTemplate {
        public String id;
        public String name;
        public String department;
        /** New canonical field. */
        public String content;
        /** Legacy field used by the existing template list UI. */
        public String format;
        public long createdAtMs;
        public long updatedAtMs;

        public CustomTemplate(String name, String format) {
            this("tpl_" + UUID.randomUUID(), name, TemplateCatalogLogic.DEFAULT_DEPARTMENT,
                    format, System.currentTimeMillis(), System.currentTimeMillis(), false);
        }

        public CustomTemplate(String id, String name, String department, String content,
                              long createdAtMs, long updatedAtMs, boolean validate) {
            this.id = id != null && !id.trim().isEmpty() ? id.trim() : "tpl_" + UUID.randomUUID();
            this.name = name != null ? name : "";
            this.department = department != null && !department.trim().isEmpty()
                    ? department : TemplateCatalogLogic.DEFAULT_DEPARTMENT;
            this.content = content != null ? content : "";
            this.format = this.content;
            this.createdAtMs = Math.max(0L, createdAtMs);
            this.updatedAtMs = Math.max(this.createdAtMs, updatedAtMs);
            if (validate) {
                TemplateCatalogLogic.validateCreateFields(this.name, this.department, this.content);
            }
        }

        public void syncLegacyFields() {
            if ((content == null || content.trim().isEmpty()) && format != null && !format.trim().isEmpty()) {
                content = format;
            }
            format = content != null ? content : "";
            if (department == null || department.trim().isEmpty()) {
                department = TemplateCatalogLogic.DEFAULT_DEPARTMENT;
            }
        }
    }

    private final SharedPreferences prefs;
    public final List<Patient> patients = new ArrayList<>();
    public final List<CustomTemplate> templates = new ArrayList<>();
    private volatile boolean dirty;

    public PatientStore(Context ctx) {
        prefs = ctx.getSharedPreferences("clinical_folder_store", Context.MODE_PRIVATE);
        load();
        refreshDischargeRetention(System.currentTimeMillis());
    }

    public static String todayDateLabel() {
        return new SimpleDateFormat("MM月dd日 E", Locale.CHINA).format(new Date());
    }

    public static String nowTimeLabel() {
        return new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date());
    }

    public static String todayIsoDate() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
    }

    public boolean isDirty() {
        return dirty;
    }

    /**
     * Lists patients after applying discharge retention. This is the single list path used by the
     * existing MainActivity and automatically persists any migration or deletion.
     */
    public synchronized List<Patient> getByStatus(boolean discharged) {
        return getByStatus(discharged, System.currentTimeMillis());
    }

    public synchronized List<Patient> getByStatus(boolean discharged, long nowMs) {
        refreshDischargeRetention(nowMs);
        List<Patient> out = new ArrayList<>();
        for (Patient p : patients) {
            if (p.discharged == discharged) out.add(p);
        }
        return out;
    }

    /**
     * Runs a deterministic startup/list retention scan. Legacy discharged timestamps are migrated
     * to {@code nowMs}, and only already-expired records are removed.
     */
    public synchronized DischargePurgePolicy.PurgeResult refreshDischargeRetention(long nowMs) {
        DischargePurgePolicy.PurgeResult result = performRetentionScan(nowMs);
        if (result.dirty || dirty) {
            persist(true);
        }
        return result;
    }

    public DischargePurgePolicy.PurgeResult scanDischargeRetention(long nowMs) {
        return refreshDischargeRetention(nowMs);
    }

    private DischargePurgePolicy.PurgeResult performRetentionScan(long nowMs) {
        int migrated = 0;
        List<String> deletedIds = new ArrayList<>();
        for (int i = patients.size() - 1; i >= 0; i--) {
            Patient patient = patients.get(i);
            if (patient == null) continue;
            if (patient.discharged && patient.dischargedAtMs <= 0L) {
                patient.dischargedAtMs = nowMs;
                migrated++;
            }
            boolean expired = patient.discharged
                    && patient.dischargedAtMs > 0L
                    && patient.dischargedAtMs <= nowMs
                    && nowMs - patient.dischargedAtMs >= DischargePurgePolicy.RETENTION_MS;
            if (!expired) continue;
            deletedIds.add(patient.id);
            if (patient.docs != null) patient.docs.clear();
            patient.draftText = "";
            if (patient.docTypeDrafts != null) patient.docTypeDrafts.clear();
            if (patient.docTypeDraftRecordTimeMillis != null) patient.docTypeDraftRecordTimeMillis.clear();
            if (patient.docTypeDraftBackfill != null) patient.docTypeDraftBackfill.clear();
            patients.remove(i);
        }
        Collections.reverse(deletedIds);
        DischargePurgePolicy.PurgeResult result =
                new DischargePurgePolicy.PurgeResult(deletedIds, migrated);
        if (result.dirty) dirty = true;
        return result;
    }

    /**
     * Build concise patient history context (latest admission record + up to 2 recent notes)
     * so AI keeps diagnoses and clinical facts consistent across documents.
     */
    public String buildHistoryContext(Patient p, String targetDocType) {
        if (p == null || p.docs.isEmpty() || "入院记录".equals(targetDocType)) return "";
        StringBuilder sb = new StringBuilder();
        DocRecord admission = null;
        List<DocRecord> recent = new ArrayList<>();
        for (DocRecord d : p.docs) {
            if (admission == null && d.type.contains("入院")) {
                admission = d;
            } else if (recent.size() < 2) {
                recent.add(d);
            }
        }
        if (admission != null) {
            String t = admission.text.length() > 900 ? admission.text.substring(0, 900) + "..." : admission.text;
            sb.append("【本患者已归档入院记录】\n").append(t).append("\n\n");
        }
        for (DocRecord r : recent) {
            String t = r.text.length() > 450 ? r.text.substring(0, 450) + "..." : r.text;
            String recordLabel = r.getRecordTime();
            sb.append("【近期病程 ").append(recordLabel.isEmpty() ? r.date : recordLabel)
                    .append(" ").append(r.type).append("】\n").append(t).append("\n\n");
        }
        return sb.toString().trim();
    }

    public void saveDraft(String notes, String body) {
        prefs.edit()
                .putString("draft_notes", notes == null ? "" : notes)
                .putString("draft_body", body == null ? "" : body)
                .apply();
    }

    public String getDraftNotes() {
        return prefs.getString("draft_notes", "");
    }

    public String getDraftBody() {
        return prefs.getString("draft_body", "");
    }

    public String getThemeAccentId() {
        return prefs.getString(PREF_THEME_ACCENT_ID, DEFAULT_THEME_ACCENT_ID);
    }

    public boolean getMaskPhoneAndId() {
        return prefs.getBoolean(PREF_MASK_PHONE_AND_ID, false);
    }

    public boolean isMaskPhoneAndIdEnabled() {
        return getMaskPhoneAndId();
    }

    public void savePreferences(String themeAccentId, boolean maskPhoneAndId) {
        String accent = themeAccentId == null || themeAccentId.trim().isEmpty()
                ? DEFAULT_THEME_ACCENT_ID : themeAccentId.trim();
        prefs.edit()
                .putString(PREF_THEME_ACCENT_ID, accent)
                .putBoolean(PREF_MASK_PHONE_AND_ID, maskPhoneAndId)
                .apply();
    }

    private void load() {
        patients.clear();
        templates.clear();
        dirty = false;

        String pJson = prefs.getString("patients_json", "");
        if (!pJson.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(pJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    Patient p = new Patient();
                    p.id = o.optString("id", "p_" + i);
                    p.bed = o.optString("bed", "");
                    p.name = o.optString("name", "");
                    p.sex = o.optString("sex", "");
                    p.age = o.optString("age", "");
                    p.admNo = o.optString("admNo", "");
                    p.diag = o.optString("diag", "");
                    p.phone = o.optString("phone", "");
                    p.discharged = o.optBoolean("discharged", false);
                    p.dischargeDate = o.optString("dischargeDate", "");
                    p.createdAtMs = o.optLong("createdAtMs", 0L);
                    p.dischargedAtMs = o.optLong("dischargedAtMs", 0L);
                    p.caseType = PatientRecord.normalizeCaseType(o.optString("caseType", ""));
                    p.severityLevel = PatientRecord.normalizeSeverityLevel(
                            o.optString("severityLevel", PatientRecord.SEVERITY_STABLE));
                    p.starred = o.optBoolean("starred", false);
                    p.admissionAtMs = Math.max(0L, o.optLong("admissionAtMs", 0L));
                    p.surgeryAtMs = Math.max(0L, o.optLong("surgeryAtMs", 0L));
                    p.operationGrade = Math.max(0, Math.min(4, o.optInt("operationGrade", 0)));
                    p.lastInvasiveOpAtMs = Math.max(0L, o.optLong("lastInvasiveOpAtMs", 0L));
                    p.lastTransfusionAtMs = Math.max(0L, o.optLong("lastTransfusionAtMs", 0L));
                    p.lastRescueAtMs = Math.max(0L, o.optLong("lastRescueAtMs", 0L));
                    p.historyConfirmSigned = o.optBoolean("historyConfirmSigned", false);
                    p.draftText = o.optString("draftText", "");
                    JSONObject drafts = o.optJSONObject("docTypeDrafts");
                    if (drafts != null) {
                        Iterator<String> keys = drafts.keys();
                        while (keys.hasNext()) {
                            String key = keys.next();
                            p.docTypeDrafts.put(key, drafts.optString(key, ""));
                        }
                    }
                    JSONObject draftTimes = o.optJSONObject("docTypeDraftRecordTimeMillis");
                    if (draftTimes != null) {
                        Iterator<String> keys = draftTimes.keys();
                        while (keys.hasNext()) {
                            String key = keys.next();
                            long value = draftTimes.optLong(key, 0L);
                            if (value > 0L) p.setDraftRecordTime(key, value);
                        }
                    }
                    JSONObject draftBackfill = o.optJSONObject("docTypeDraftBackfill");
                    if (draftBackfill != null) {
                        Iterator<String> keys = draftBackfill.keys();
                        while (keys.hasNext()) {
                            String key = keys.next();
                            if (draftBackfill.optBoolean(key, false)) p.setDraftBackfill(key, true);
                        }
                    }
                    JSONArray da = o.optJSONArray("docs");
                    if (da != null) {
                        for (int j = 0; j < da.length(); j++) {
                            JSONObject d = da.getJSONObject(j);
                            long created = d.optLong("createdAtMs", 0L);
                            long updated = d.optLong("updatedAtMs", created);
                            DocRecord loadedDoc = new DocRecord(
                                    d.optString("id", "d_" + i + "_" + j),
                                    d.optString("date", ""),
                                    d.optString("time", ""),
                                    d.optString("type", ""),
                                    d.optString("text", ""),
                                    created,
                                    updated
                            );
                            long recordTimeMillis = d.optLong("recordTimeMillis", 0L);
                            if (recordTimeMillis > 0L) {
                                loadedDoc.setRecordTime(recordTimeMillis);
                            } else {
                                loadedDoc.setRecordTime(d.optString("recordTime", ""));
                            }
                            loadedDoc.isBackfill = d.optBoolean("isBackfill", false);
                            p.docs.add(loadedDoc);
                        }
                    }
                    patients.add(p);
                }
            } catch (Exception ignored) {
                patients.clear();
            }
        }

        if (patients.isEmpty()) {
            Patient demo = new Patient();
            demo.id = "p_demo_1";
            demo.bed = "12床";
            demo.name = "李四";
            demo.sex = "男";
            demo.age = "38岁";
            demo.admNo = "2026120901";
            demo.diag = "心肌炎";
            demo.docs.add(new DocRecord("d_demo_1", todayDateLabel(), "09:30", "入院记录",
                    "【主诉】胸闷伴心悸3天\n【现病史】患者3天前受凉后出现胸闷心悸，活动后气短。\n【初步诊断】急性心肌炎\n【诊疗计划】完善心肌酶、心电图及心脏彩超，予营养心肌对症治疗。"));
            patients.add(demo);
        }

        String tJson = prefs.getString("templates_json", "");
        if (!tJson.isEmpty()) {
            try {
                List<TemplateCatalogLogic.CustomTemplate> loaded =
                        TemplateCatalogLogic.decodeCustomTemplates(tJson);
                long now = System.currentTimeMillis();
                for (TemplateCatalogLogic.CustomTemplate t : loaded) {
                    templates.add(new CustomTemplate(t.id, t.name, t.department, t.content,
                            t.createdAtMs > 0L ? t.createdAtMs : now,
                            t.updatedAtMs > 0L ? t.updatedAtMs : now, false));
                }
            } catch (Exception ignored) {
                templates.clear();
            }
        }

        if (templates.isEmpty()) {
            addDefaultTemplate("入院记录",
                    "【主诉】\n【现病史】\n【既往史】\n【体格检查】\n【辅助检查】\n【初步诊断】\n【诊疗计划】");
            addDefaultTemplate("首次病程记录",
                    "【病例特点】\n【拟诊讨论与诊断依据】\n【鉴别诊断】\n【诊疗计划】");
            addDefaultTemplate("日常病程记录",
                    "【今日查房情况】\n【辅助检查回报】\n【诊疗调整意见】");
            addDefaultTemplate("出院记录",
                    "【入院情况】\n【诊疗经过】\n【出院情况】\n【出院诊断】\n【出院医嘱】");
        }
    }

    private void addDefaultTemplate(String name, String content) {
        templates.add(new CustomTemplate(name, content));
    }

    /** Legacy save entry point. It also enforces discharge migration/retention before writing. */
    public synchronized void save() {
        long nowMs = System.currentTimeMillis();
        performRetentionScan(nowMs);
        persist(false);
    }

    private void persist(boolean synchronous) {
        try {
            long nowMs = System.currentTimeMillis();
            String patientJson = serializePatients(patients, nowMs);
            String templateJson = serializeTemplates(nowMs);
            SharedPreferences.Editor editor = prefs.edit()
                    .putString("patients_json", patientJson)
                    .putString("templates_json", templateJson);
            if (synchronous) {
                if (!editor.commit()) {
                    dirty = true;
                    return;
                }
            } else {
                editor.apply();
            }
            dirty = false;
        } catch (Exception e) {
            dirty = true;
        }
    }

    private static String serializePatients(List<Patient> source, long nowMs) throws Exception {
        JSONArray array = new JSONArray();
        for (Patient p : source) {
            if (p == null) continue;
            if (p.id == null || p.id.trim().isEmpty()) p.id = "p_" + UUID.randomUUID();
            if (!p.discharged) {
                p.dischargedAtMs = 0L;
            } else if (p.dischargedAtMs <= 0L) {
                p.dischargedAtMs = nowMs;
            }
            JSONObject object = new JSONObject();
            object.put("id", p.id);
            object.put("bed", safe(p.bed));
            object.put("name", safe(p.name));
            object.put("sex", safe(p.sex));
            object.put("age", safe(p.age));
            object.put("admNo", safe(p.admNo));
            object.put("diag", safe(p.diag));
            object.put("phone", safe(p.phone));
            object.put("discharged", p.discharged);
            object.put("dischargeDate", safe(p.dischargeDate));
            object.put("createdAtMs", Math.max(0L, p.createdAtMs));
            object.put("dischargedAtMs", Math.max(0L, p.dischargedAtMs));
            object.put("caseType", PatientRecord.normalizeCaseType(p.caseType));
            object.put("severityLevel", PatientRecord.normalizeSeverityLevel(p.severityLevel));
            object.put("starred", p.starred);
            object.put("admissionAtMs", Math.max(0L, p.admissionAtMs));
            object.put("surgeryAtMs", Math.max(0L, p.surgeryAtMs));
            object.put("operationGrade", Math.max(0, Math.min(4, p.operationGrade)));
            object.put("lastInvasiveOpAtMs", Math.max(0L, p.lastInvasiveOpAtMs));
            object.put("lastTransfusionAtMs", Math.max(0L, p.lastTransfusionAtMs));
            object.put("lastRescueAtMs", Math.max(0L, p.lastRescueAtMs));
            object.put("historyConfirmSigned", p.historyConfirmSigned);
            object.put("draftText", safe(p.draftText));
            JSONObject docTypeDrafts = new JSONObject();
            if (p.docTypeDrafts != null) {
                for (Map.Entry<String, String> entry : p.docTypeDrafts.entrySet()) {
                    if (entry.getKey() != null && !entry.getKey().isEmpty()) {
                        docTypeDrafts.put(entry.getKey(), safe(entry.getValue()));
                    }
                }
            }
            object.put("docTypeDrafts", docTypeDrafts);
            if (p.docTypeDraftRecordTimeMillis != null && !p.docTypeDraftRecordTimeMillis.isEmpty()) {
                JSONObject draftTimes = new JSONObject();
                for (Map.Entry<String, Long> entry : p.docTypeDraftRecordTimeMillis.entrySet()) {
                    if (entry.getKey() != null && !entry.getKey().isEmpty() && entry.getValue() != null
                            && entry.getValue() > 0L) {
                        draftTimes.put(entry.getKey(), entry.getValue());
                    }
                }
                if (draftTimes.length() > 0) object.put("docTypeDraftRecordTimeMillis", draftTimes);
            }
            if (p.docTypeDraftBackfill != null && !p.docTypeDraftBackfill.isEmpty()) {
                JSONObject draftBackfill = new JSONObject();
                for (Map.Entry<String, Boolean> entry : p.docTypeDraftBackfill.entrySet()) {
                    if (entry.getKey() != null && !entry.getKey().isEmpty()
                            && Boolean.TRUE.equals(entry.getValue())) {
                        draftBackfill.put(entry.getKey(), true);
                    }
                }
                if (draftBackfill.length() > 0) object.put("docTypeDraftBackfill", draftBackfill);
            }
            JSONArray docs = new JSONArray();
            if (p.docs != null) {
                for (DocRecord d : p.docs) {
                    if (d == null) continue;
                    JSONObject item = new JSONObject();
                    item.put("id", d.id);
                    item.put("date", safe(d.date));
                    item.put("time", safe(d.time));
                    item.put("type", safe(d.type));
                    item.put("text", safe(d.text));
                    item.put("createdAtMs", Math.max(0L, d.createdAtMs));
                    item.put("updatedAtMs", Math.max(0L, d.updatedAtMs));
                    if (d.hasExplicitRecordTime()) {
                        long explicit = d.recordTimeMillis > 0L ? d.recordTimeMillis
                                : com.bletyper.app.model.RecordTimeValidator.parse(d.recordTime);
                        if (explicit > 0L) {
                            item.put("recordTime", com.bletyper.app.model.RecordTimeValidator.format(explicit));
                            item.put("recordTimeMillis", explicit);
                        }
                    }
                    if (d.isBackfill) item.put("isBackfill", true);
                    docs.put(item);
                }
            }
            object.put("docs", docs);
            array.put(object);
        }
        return array.toString();
    }

    private String serializeTemplates(long nowMs) throws Exception {
        JSONArray array = new JSONArray();
        for (CustomTemplate template : templates) {
            if (template == null) continue;
            ensureTemplateMetadata(template, nowMs);
            JSONObject object = new JSONObject();
            object.put("id", template.id);
            object.put("name", template.name);
            object.put("department", template.department);
            object.put("content", template.content);
            object.put("format", template.format);
            object.put("createdAtMs", template.createdAtMs);
            object.put("updatedAtMs", template.updatedAtMs);
            array.put(object);
        }
        return array.toString();
    }

    /**
     * Exports patients, documents, drafts, custom templates and safe UI preferences. API keys are
     * not part of this store or the backup schema and are never included.
     */
    public synchronized String exportBackupJson(long nowMs) {
        refreshDischargeRetention(nowMs);
        List<PatientRecord> modernPatients = new ArrayList<>();
        for (Patient patient : patients) {
            modernPatients.add(toPatientRecord(patient));
        }
        List<TemplateCatalogLogic.CustomTemplate> customTemplates = toLogicTemplates(nowMs);
        com.bletyper.app.store.BackupPayload payload =
                new com.bletyper.app.store.BackupPayload();
        payload.schemaVersion = LocalBackupCodec.SCHEMA_VERSION;
        payload.exportedAtMs = nowMs;
        payload.patients = modernPatients;
        payload.customTemplates = customTemplates;
        payload.preferences = new com.bletyper.app.store.BackupPayload.Preferences(
                getThemeAccentId(), getMaskPhoneAndId());
        return LocalBackupCodec.encode(payload);
    }

    /**
     * Validates and imports a backup in one committed SharedPreferences write. Invalid input does
     * not change patients, templates or preferences in memory or on disk.
     */
    public synchronized LocalBackupCodec.ImportResult importBackupJson(
            String json, ImportMode mode, long nowMs) {
        LocalBackupCodec.BackupPayload payload = LocalBackupCodec.decode(json);
        if (mode == null) {
            throw new IllegalArgumentException("Import mode must not be null");
        }

        List<PatientRecord> modernWorking = new ArrayList<>();
        for (Patient patient : patients) {
            modernWorking.add(toPatientRecord(patient));
        }
        LocalBackupCodec.ImportResult result = LocalBackupCodec.importPayload(
                modernWorking, payload, mode, nowMs);

        List<Patient> candidatePatients = new ArrayList<>(modernWorking.size());
        for (PatientRecord record : modernWorking) {
            candidatePatients.add(toLegacyPatient(record));
        }

        List<TemplateCatalogLogic.CustomTemplate> existingTemplates = toLogicTemplates(nowMs);
        List<TemplateCatalogLogic.CustomTemplate> candidateLogicTemplates =
                LocalBackupCodec.mergeCustomTemplates(
                        existingTemplates, payload.customTemplates, mode, nowMs);
        List<CustomTemplate> candidateTemplates = new ArrayList<>(candidateLogicTemplates.size());
        for (TemplateCatalogLogic.CustomTemplate template : candidateLogicTemplates) {
            candidateTemplates.add(new CustomTemplate(template.id, template.name,
                    template.department, template.content, template.createdAtMs,
                    template.updatedAtMs, false));
        }

        try {
            String patientJson = serializePatients(candidatePatients, nowMs);
            String templateJson = TemplateCatalogLogic.encodeCustomTemplates(candidateLogicTemplates);
            String accent = payload.preferences.themeAccentId;
            boolean mask = payload.preferences.maskPhoneAndId;
            boolean committed = prefs.edit()
                    .putString("patients_json", patientJson)
                    .putString("templates_json", templateJson)
                    .putString(PREF_THEME_ACCENT_ID, accent)
                    .putBoolean(PREF_MASK_PHONE_AND_ID, mask)
                    .commit();
            if (!committed) {
                throw new IllegalStateException(
                        "Failed to persist backup import; existing local data was left unchanged");
            }
            patients.clear();
            patients.addAll(candidatePatients);
            templates.clear();
            templates.addAll(candidateTemplates);
            dirty = false;
            return result;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize backup import atomically", e);
        }
    }

    public synchronized LocalBackupCodec.ImportResult importBackupJson(
            String json, LocalBackupCodec.ImportMode mode, long nowMs) {
        if (mode == null) {
            throw new IllegalArgumentException("Import mode must not be null");
        }
        return importBackupJson(json,
                mode == LocalBackupCodec.ImportMode.MERGE ? ImportMode.MERGE : ImportMode.REPLACE,
                nowMs);
    }

    public synchronized List<PatientRecord> getPatientRecords() {
        refreshDischargeRetention(System.currentTimeMillis());
        List<PatientRecord> result = new ArrayList<>(patients.size());
        for (Patient patient : patients) result.add(toPatientRecord(patient));
        return result;
    }

    public List<PatientRecord> getAllPatientRecords() {
        return getPatientRecords();
    }

    public synchronized PatientRecord getPatientRecord(String id) {
        refreshDischargeRetention(System.currentTimeMillis());
        if (id == null) return null;
        for (Patient patient : patients) {
            if (id.equals(patient.id)) return toPatientRecord(patient);
        }
        return null;
    }

    /** Wave 2 bridge for writing a pure Java PatientRecord through the existing persistence. */
    public synchronized void upsertPatientRecord(PatientRecord record) {
        if (record == null || record.id == null || record.id.trim().isEmpty()) {
            throw new IllegalArgumentException("PatientRecord id must not be empty");
        }
        Patient replacement = toLegacyPatient(record);
        for (int i = 0; i < patients.size(); i++) {
            if (record.id.equals(patients.get(i).id)) {
                patients.set(i, replacement);
                save();
                return;
            }
        }
        patients.add(replacement);
        save();
    }

    /**
     * Archives a document with an explicit clinical record time. The same timestamp drives the
     * legacy date/time columns, canonical {@code recordTime}, and reminder timeline evidence.
     */
    public synchronized DocRecord archiveDocument(Patient patient, String docType, String content,
                                                   long recordTimeMillis, boolean isBackfill) {
        if (patient == null) throw new IllegalArgumentException("Patient must not be null");
        if (recordTimeMillis <= 0L) {
            throw new IllegalArgumentException("recordTimeMillis must be positive");
        }
        long nowMs = System.currentTimeMillis();
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
        SimpleDateFormat time = new SimpleDateFormat("HH:mm", Locale.CHINA);
        Date selected = new Date(recordTimeMillis);
        String timestampedContent = MedicalPromptBuilder.applyRecordTimeToDocumentHeader(
                safe(content), recordTimeMillis);
        DocRecord record = new DocRecord("d_" + UUID.randomUUID(), date.format(selected),
                time.format(selected), safe(docType), timestampedContent, nowMs, nowMs,
                recordTimeMillis, isBackfill);
        if (patient.docs == null) patient.docs = new ArrayList<>();
        patient.docs.add(0, record);
        persist(false);
        return record;
    }

    public synchronized DocRecord archiveDocument(String patientId, String docType, String content,
                                                   long recordTimeMillis, boolean isBackfill) {
        if (patientId == null) return null;
        for (Patient patient : patients) {
            if (patient != null && patientId.equals(patient.id)) {
                return archiveDocument(patient, docType, content, recordTimeMillis, isBackfill);
            }
        }
        return null;
    }

    public CustomTemplate createCustomTemplate(String name, String department, String content) {
        TemplateCatalogLogic.validateCreateFields(name, department, content);
        long now = System.currentTimeMillis();
        CustomTemplate template = new CustomTemplate("tpl_" + UUID.randomUUID(), name.trim(),
                department.trim(), content, now, now, false);
        templates.add(template);
        save();
        return template;
    }

    public CustomTemplate createCustomTemplate(String name, String content) {
        return createCustomTemplate(name, TemplateCatalogLogic.DEFAULT_DEPARTMENT, content);
    }

    public CustomTemplate updateCustomTemplate(String id, String name, String department,
                                               String content) {
        CustomTemplate existing = findCustomTemplateById(id);
        if (existing == null) return null;
        TemplateCatalogLogic.validateCreateFields(name, department, content);
        existing.name = name.trim();
        existing.department = department.trim();
        existing.content = content;
        existing.format = content;
        existing.updatedAtMs = Math.max(existing.createdAtMs, System.currentTimeMillis());
        save();
        return existing;
    }

    public CustomTemplate updateCustomTemplate(String id, String name, String content) {
        CustomTemplate existing = findCustomTemplateById(id);
        if (existing == null) return null;
        ensureTemplateMetadata(existing, System.currentTimeMillis());
        return updateCustomTemplate(id, name, existing.department, content);
    }

    public boolean deleteCustomTemplate(String id) {
        if (id == null) return false;
        for (int i = 0; i < templates.size(); i++) {
            if (id.equals(templates.get(i).id)) {
                templates.remove(i);
                save();
                return true;
            }
        }
        return false;
    }

    public CustomTemplate findCustomTemplateById(String id) {
        if (id == null) return null;
        for (CustomTemplate template : templates) {
            if (id.equals(template.id)) return template;
        }
        return null;
    }

    public CustomTemplate getCustomTemplateById(String id) {
        return findCustomTemplateById(id);
    }

    public CustomTemplate createTemplate(String name, String department, String content) {
        return createCustomTemplate(name, department, content);
    }

    public CustomTemplate updateTemplate(String id, String name, String department, String content) {
        return updateCustomTemplate(id, name, department, content);
    }

    public boolean deleteTemplate(String id) {
        return deleteCustomTemplate(id);
    }

    private void ensureTemplateMetadata(CustomTemplate template, long nowMs) {
        template.syncLegacyFields();
        if (template.id == null || template.id.trim().isEmpty()) {
            template.id = "tpl_" + UUID.randomUUID();
        }
        if (template.createdAtMs <= 0L) template.createdAtMs = nowMs;
        if (template.updatedAtMs < template.createdAtMs) template.updatedAtMs = template.createdAtMs;
        TemplateCatalogLogic.validateCreateFields(template.name, template.department, template.content);
    }

    private List<TemplateCatalogLogic.CustomTemplate> toLogicTemplates(long nowMs) {
        List<TemplateCatalogLogic.CustomTemplate> result = new ArrayList<>(templates.size());
        for (CustomTemplate template : templates) {
            if (template == null) continue;
            String id = template.id == null || template.id.trim().isEmpty()
                    ? "tpl_" + UUID.randomUUID() : template.id.trim();
            String department = template.department == null || template.department.trim().isEmpty()
                    ? TemplateCatalogLogic.DEFAULT_DEPARTMENT : template.department.trim();
            String content = template.content != null && !template.content.trim().isEmpty()
                    ? template.content : safe(template.format);
            long created = template.createdAtMs > 0L ? template.createdAtMs : nowMs;
            long updated = Math.max(created, template.updatedAtMs);
            result.add(new TemplateCatalogLogic.CustomTemplate(id, template.name, department,
                    content, created, updated, false));
        }
        return result;
    }

    public static PatientRecord toPatientRecord(Patient patient) {
        PatientRecord record = new PatientRecord();
        if (patient == null) return record;
        record.id = safe(patient.id);
        record.bedNo = safe(patient.bed);
        record.name = safe(patient.name);
        record.gender = safe(patient.sex);
        record.age = safe(patient.age);
        record.admNo = safe(patient.admNo);
        record.phone = safe(patient.phone);
        record.diagnosis = safe(patient.diag);
        record.status = patient.discharged
                ? PatientRecord.STATUS_DISCHARGED : PatientRecord.STATUS_ADMITTED;
        record.createdAtMs = Math.max(0L, patient.createdAtMs);
        record.dischargedAtMs = patient.discharged ? Math.max(0L, patient.dischargedAtMs) : 0L;
        record.caseType = PatientRecord.normalizeCaseType(patient.caseType);
        record.severityLevel = PatientRecord.normalizeSeverityLevel(patient.severityLevel);
        record.starred = patient.starred;
        record.admissionAtMs = Math.max(0L, patient.admissionAtMs);
        record.surgeryAtMs = Math.max(0L, patient.surgeryAtMs);
        record.operationGrade = Math.max(0, Math.min(4, patient.operationGrade));
        record.lastInvasiveOpAtMs = Math.max(0L, patient.lastInvasiveOpAtMs);
        record.lastTransfusionAtMs = Math.max(0L, patient.lastTransfusionAtMs);
        record.lastRescueAtMs = Math.max(0L, patient.lastRescueAtMs);
        record.historyConfirmSigned = patient.historyConfirmSigned;
        record.draftText = safe(patient.draftText);
        record.docTypeDrafts = copyDocTypeDrafts(patient.docTypeDrafts);
        record.docTypeDraftRecordTimeMillis = copyDraftRecordTimes(patient.docTypeDraftRecordTimeMillis);
        record.docTypeDraftBackfill = copyDraftBackfill(patient.docTypeDraftBackfill);
        record.records = new ArrayList<>();
        if (patient.docs != null) {
            for (DocRecord legacy : patient.docs) {
                if (legacy == null) continue;
                int pending = YellowMarkEngine.countPending(legacy.text);
                ClinicalDoc doc = new ClinicalDoc(legacy.id, safe(legacy.type), safe(legacy.type),
                        safe(legacy.text), Math.max(0L, legacy.createdAtMs),
                        Math.max(0L, legacy.updatedAtMs), pending);
                doc.date = safe(legacy.date);
                doc.time = safe(legacy.time);
                doc.legacyType = safe(legacy.type);
                if (legacy.hasExplicitRecordTime()) {
                    long explicit = legacy.recordTimeMillis > 0L ? legacy.recordTimeMillis
                            : com.bletyper.app.model.RecordTimeValidator.parse(legacy.recordTime);
                    if (explicit > 0L) doc.setRecordTime(explicit);
                }
                doc.isBackfill = legacy.isBackfill;
                record.records.add(doc);
            }
        }
        return record;
    }

    public static Patient toLegacyPatient(PatientRecord record) {
        Patient patient = new Patient();
        if (record == null) return patient;
        patient.id = safe(record.id);
        patient.bed = safe(record.bedNo);
        patient.name = safe(record.name);
        patient.sex = safe(record.gender);
        patient.age = safe(record.age);
        patient.admNo = safe(record.admNo);
        patient.diag = safe(record.diagnosis);
        patient.phone = safe(record.phone);
        patient.discharged = record.isDischarged();
        patient.dischargedAtMs = patient.discharged ? record.dischargedAtMs : 0L;
        patient.createdAtMs = Math.max(0L, record.createdAtMs);
        patient.caseType = PatientRecord.normalizeCaseType(record.caseType);
        patient.severityLevel = PatientRecord.normalizeSeverityLevel(record.severityLevel);
        patient.admissionAtMs = Math.max(0L, record.admissionAtMs);
        patient.surgeryAtMs = Math.max(0L, record.getSurgeryAtMs());
        patient.operationGrade = record.getOperationGrade();
        patient.lastInvasiveOpAtMs = record.getLastInvasiveOpAtMs();
        patient.lastTransfusionAtMs = record.getLastTransfusionAtMs();
        patient.lastRescueAtMs = record.getLastRescueAtMs();
        patient.historyConfirmSigned = record.isHistoryConfirmSigned();
        patient.starred = record.starred;
        patient.draftText = safe(record.draftText);
        patient.docTypeDrafts = copyDocTypeDrafts(record.docTypeDrafts);
        patient.docTypeDraftRecordTimeMillis = copyDraftRecordTimes(record.docTypeDraftRecordTimeMillis);
        patient.docTypeDraftBackfill = copyDraftBackfill(record.docTypeDraftBackfill);
        patient.docs = new ArrayList<>();
        if (record.records != null) {
            for (ClinicalDoc doc : record.records) {
                if (doc == null) continue;
                String type = doc.legacyType != null && !doc.legacyType.isEmpty()
                        ? doc.legacyType : (!doc.docType.isEmpty() ? doc.docType : doc.title);
                DocRecord legacy = new DocRecord(doc.id, safe(doc.date), safe(doc.time), safe(type),
                        safe(doc.content), Math.max(0L, doc.createdAtMs),
                        Math.max(0L, doc.updatedAtMs));
                if (doc.hasExplicitRecordTime()) {
                    long explicit = doc.recordTimeMillis > 0L ? doc.recordTimeMillis
                            : com.bletyper.app.model.RecordTimeValidator.parse(doc.recordTime);
                    if (explicit > 0L) legacy.setRecordTime(explicit);
                }
                legacy.isBackfill = doc.isBackfill;
                patient.docs.add(legacy);
            }
        }
        if (patient.discharged && (patient.dischargeDate == null || patient.dischargeDate.isEmpty())
                && patient.dischargedAtMs > 0L) {
            patient.dischargeDate = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                    .format(new Date(patient.dischargedAtMs));
        }
        return patient;
    }

    private static String safe(String value) {
        return value != null ? value : "";
    }

    private static Map<String, String> copyDocTypeDrafts(Map<String, String> source) {
        Map<String, String> copy = new LinkedHashMap<>();
        if (source != null) {
            for (Map.Entry<String, String> entry : source.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isEmpty()) {
                    copy.put(entry.getKey(), safe(entry.getValue()));
                }
            }
        }
        return copy;
    }

    private static Map<String, Long> copyDraftRecordTimes(Map<String, Long> source) {
        Map<String, Long> copy = new LinkedHashMap<>();
        if (source != null) {
            for (Map.Entry<String, Long> entry : source.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isEmpty()
                        && entry.getValue() != null && entry.getValue() > 0L) {
                    copy.put(entry.getKey(), entry.getValue());
                }
            }
        }
        return copy;
    }

    private static Map<String, Boolean> copyDraftBackfill(Map<String, Boolean> source) {
        Map<String, Boolean> copy = new LinkedHashMap<>();
        if (source != null) {
            for (Map.Entry<String, Boolean> entry : source.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isEmpty()
                        && Boolean.TRUE.equals(entry.getValue())) {
                    copy.put(entry.getKey(), Boolean.TRUE);
                }
            }
        }
        return copy;
    }
}
