package com.bletyper.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Local JSON persistence for patient lifecycle (inpatient / discharged / recall),
 * medical record timeline (overwrite & new), custom templates, and auto-saved draft.
 */
public class PatientStore {

    public static class DocRecord {
        public String id;
        public String date;
        public String time;
        public String type;
        public String text;

        public DocRecord(String id, String date, String time, String type, String text) {
            this.id = (id == null || id.isEmpty()) ? ("d_" + System.nanoTime()) : id;
            this.date = date;
            this.time = time;
            this.type = type;
            this.text = text;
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
        public boolean discharged = false;
        public String dischargeDate = "";
        public List<DocRecord> docs = new ArrayList<>();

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
        public String name;
        public String format;

        public CustomTemplate(String name, String format) {
            this.name = name;
            this.format = format;
        }
    }

    private final SharedPreferences prefs;
    public final List<Patient> patients = new ArrayList<>();
    public final List<CustomTemplate> templates = new ArrayList<>();

    public PatientStore(Context ctx) {
        prefs = ctx.getSharedPreferences("clinical_folder_store", Context.MODE_PRIVATE);
        load();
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

    public List<Patient> getByStatus(boolean discharged) {
        List<Patient> out = new ArrayList<>();
        for (Patient p : patients) {
            if (p.discharged == discharged) out.add(p);
        }
        return out;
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
            sb.append("【近期病程 ").append(r.date).append(" ").append(r.type).append("】\n").append(t).append("\n\n");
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

    private void load() {
        patients.clear();
        templates.clear();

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
                    p.discharged = o.optBoolean("discharged", false);
                    p.dischargeDate = o.optString("dischargeDate", "");
                    JSONArray da = o.optJSONArray("docs");
                    if (da != null) {
                        for (int j = 0; j < da.length(); j++) {
                            JSONObject d = da.getJSONObject(j);
                            p.docs.add(new DocRecord(
                                    d.optString("id", "d_" + i + "_" + j),
                                    d.optString("date", ""),
                                    d.optString("time", ""),
                                    d.optString("type", ""),
                                    d.optString("text", "")
                            ));
                        }
                    }
                    patients.add(p);
                }
            } catch (Exception ignored) {}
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
                JSONArray arr = new JSONArray(tJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    templates.add(new CustomTemplate(
                            o.optString("name", "自定义模板"),
                            o.optString("format", "")
                    ));
                }
            } catch (Exception ignored) {}
        }

        if (templates.isEmpty()) {
            templates.add(new CustomTemplate("入院记录",
                    "【主诉】\n【现病史】\n【既往史】\n【体格检查】\n【辅助检查】\n【初步诊断】\n【诊疗计划】"));
            templates.add(new CustomTemplate("首次病程记录",
                    "【病例特点】\n【拟诊讨论与诊断依据】\n【鉴别诊断】\n【诊疗计划】"));
            templates.add(new CustomTemplate("日常病程记录",
                    "【今日查房情况】\n【辅助检查回报】\n【诊疗调整意见】"));
            templates.add(new CustomTemplate("出院记录",
                    "【入院情况】\n【诊疗经过】\n【出院情况】\n【出院诊断】\n【出院医嘱】"));
        }
    }

    public void save() {
        try {
            JSONArray pa = new JSONArray();
            for (Patient p : patients) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("bed", p.bed);
                o.put("name", p.name);
                o.put("sex", p.sex);
                o.put("age", p.age);
                o.put("admNo", p.admNo);
                o.put("diag", p.diag);
                o.put("discharged", p.discharged);
                o.put("dischargeDate", p.dischargeDate);
                JSONArray da = new JSONArray();
                for (DocRecord d : p.docs) {
                    JSONObject dobj = new JSONObject();
                    dobj.put("id", d.id);
                    dobj.put("date", d.date);
                    dobj.put("time", d.time);
                    dobj.put("type", d.type);
                    dobj.put("text", d.text);
                    da.put(dobj);
                }
                o.put("docs", da);
                pa.put(o);
            }

            JSONArray ta = new JSONArray();
            for (CustomTemplate t : templates) {
                JSONObject o = new JSONObject();
                o.put("name", t.name);
                o.put("format", t.format);
                ta.put(o);
            }

            prefs.edit()
                    .putString("patients_json", pa.toString())
                    .putString("templates_json", ta.toString())
                    .apply();
        } catch (Exception ignored) {}
    }
}
