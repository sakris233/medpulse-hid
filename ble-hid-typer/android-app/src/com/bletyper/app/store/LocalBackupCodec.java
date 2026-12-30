package com.bletyper.app.store;

import com.bletyper.app.model.ClinicalDoc;
import com.bletyper.app.model.PatientRecord;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Strict zero-dependency JSON codec and importer for version 1 local backups.
 * API-key preferences are deliberately outside this schema and can never be exported.
 */
public final class LocalBackupCodec {
    public static final int SCHEMA_VERSION = BackupPayload.SCHEMA_VERSION;

    private LocalBackupCodec() {
    }

    /** Nested spelling retained for callers that keep the payload type scoped to the codec. */
    public static class BackupPayload extends com.bletyper.app.store.BackupPayload {
        public BackupPayload() {
            super();
        }

        public BackupPayload(long exportedAtMs, List<PatientRecord> patients,
                             List<TemplateCatalogLogic.CustomTemplate> customTemplates,
                             Preferences preferences) {
            super(exportedAtMs, patients, customTemplates, preferences);
        }
    }

    public enum ImportMode {
        MERGE,
        REPLACE
    }

    public static class BackupFormatException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        public BackupFormatException(String message) {
            super(message);
        }

        public BackupFormatException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static final class UnsupportedSchemaVersionException extends BackupFormatException {
        private static final long serialVersionUID = 1L;
        public final int schemaVersion;

        public UnsupportedSchemaVersionException(int schemaVersion) {
            super("Unsupported backup schemaVersion " + schemaVersion + "; expected " + SCHEMA_VERSION);
            this.schemaVersion = schemaVersion;
        }
    }

    public static final class ImportResult {
        public final int addedPatients;
        public final int updatedPatients;
        public final int addedRecords;
        public final int updatedRecords;
        public final int deletedExpiredPatients;
        public final List<String> deletedExpiredIds;
        public final boolean dirty;

        ImportResult(int addedPatients, int updatedPatients, int addedRecords, int updatedRecords,
                     DischargePurgePolicy.PurgeResult purgeResult) {
            this.addedPatients = addedPatients;
            this.updatedPatients = updatedPatients;
            this.addedRecords = addedRecords;
            this.updatedRecords = updatedRecords;
            this.deletedExpiredPatients = purgeResult.deletedCount;
            this.deletedExpiredIds = purgeResult.deletedIds;
            this.dirty = addedPatients > 0 || updatedPatients > 0 || addedRecords > 0
                    || updatedRecords > 0 || purgeResult.dirty;
        }

        public int getAddedPatients() {
            return addedPatients;
        }

        public int getUpdatedPatients() {
            return updatedPatients;
        }

        public int getDeletedExpiredPatients() {
            return deletedExpiredPatients;
        }

        public List<String> getDeletedExpiredIds() {
            return deletedExpiredIds;
        }
    }

    /** Serializes a complete validated payload to UTF-8-safe JSON text. */
    public static String encode(com.bletyper.app.store.BackupPayload payload) {
        if (payload == null) {
            throw new IllegalArgumentException("Backup payload must not be null");
        }
        if (payload.schemaVersion != SCHEMA_VERSION) {
            throw new UnsupportedSchemaVersionException(payload.schemaVersion);
        }
        if (payload.exportedAtMs < 0L) {
            throw new IllegalArgumentException("exportedAtMs must not be negative");
        }
        if (payload.preferences == null) {
            throw new IllegalArgumentException("preferences must not be null");
        }
        if (payload.preferences.themeAccentId == null
                || payload.preferences.themeAccentId.trim().isEmpty()) {
            throw new IllegalArgumentException("preferences.themeAccentId must not be empty");
        }

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("exportedAtMs", payload.exportedAtMs);
        root.put("patients", encodePatients(payload.patients));
        root.put("customTemplates", encodeTemplates(payload.customTemplates));
        Map<String, Object> preferences = new LinkedHashMap<>();
        preferences.put("themeAccentId", payload.preferences.themeAccentId);
        preferences.put("maskPhoneAndId", payload.preferences.maskPhoneAndId);
        root.put("preferences", preferences);
        return StoreJson.stringify(root);
    }

    public static String toJson(com.bletyper.app.store.BackupPayload payload) {
        return encode(payload);
    }

    public static String serialize(com.bletyper.app.store.BackupPayload payload) {
        return encode(payload);
    }

    /** Parses and fully validates JSON without touching any existing store state. */
    public static BackupPayload decode(String json) {
        Map<String, Object> root;
        try {
            root = StoreJson.asObject(StoreJson.parse(json), "backup root");
            StoreJson.requireKeys(root, "backup root",
                    "schemaVersion", "exportedAtMs", "patients", "customTemplates", "preferences");
        } catch (IllegalArgumentException e) {
            throw new BackupFormatException("Corrupt backup JSON: " + e.getMessage(), e);
        }

        int version;
        try {
            version = StoreJson.requiredInt(root, "schemaVersion", "backup root");
        } catch (IllegalArgumentException e) {
            throw new BackupFormatException("Corrupt backup schema: " + e.getMessage(), e);
        }
        if (version != SCHEMA_VERSION) {
            throw new UnsupportedSchemaVersionException(version);
        }

        try {
            BackupPayload payload = new BackupPayload();
            payload.schemaVersion = version;
            payload.exportedAtMs = StoreJson.requiredLong(root, "exportedAtMs", "backup root");
            if (payload.exportedAtMs < 0L) {
                throw new IllegalArgumentException("backup root.exportedAtMs must not be negative");
            }
            payload.patients = decodePatients(root.get("patients"));
            payload.customTemplates = decodeTemplates(root.get("customTemplates"));
            Map<String, Object> preferences = StoreJson.asObject(root.get("preferences"), "backup preferences");
            StoreJson.requireKeys(preferences, "backup preferences", "themeAccentId", "maskPhoneAndId");
            payload.preferences = new com.bletyper.app.store.BackupPayload.Preferences(
                    StoreJson.requiredString(preferences, "themeAccentId", "backup preferences"),
                    StoreJson.optionalBoolean(preferences, "maskPhoneAndId", false));
            if (payload.preferences.themeAccentId.trim().isEmpty()) {
                throw new IllegalArgumentException("backup preferences.themeAccentId must not be empty");
            }
            if (!preferences.containsKey("maskPhoneAndId")) {
                throw new IllegalArgumentException("backup preferences.maskPhoneAndId is required");
            }
            validatePayload(payload);
            return payload;
        } catch (BackupFormatException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            throw new BackupFormatException("Corrupt backup payload: " + e.getMessage(), e);
        }
    }

    public static BackupPayload deserialize(String json) {
        return decode(json);
    }

    /**
     * Merges or replaces patients in {@code target}. Work is performed on deep copies and committed
     * in one final step, so corrupt payloads and validation errors leave the existing list intact.
     * Legacy discharged timestamps are migrated and expired patients are purged at {@code nowMs}.
     */
    public static ImportResult importPayload(List<PatientRecord> target,
                                             com.bletyper.app.store.BackupPayload payload,
                                             com.bletyper.app.store.ImportMode mode,
                                             long nowMs) {
        if (target == null) {
            throw new IllegalArgumentException("Target patient list must not be null");
        }
        if (payload == null) {
            throw new IllegalArgumentException("Backup payload must not be null");
        }
        if (mode == null) {
            throw new IllegalArgumentException("Import mode must not be null");
        }
        validatePayload(payload);

        LinkedHashMap<String, PatientRecord> working = new LinkedHashMap<>();
        int addedPatients = 0;
        int updatedPatients = 0;
        int addedRecords = 0;
        int updatedRecords = 0;
        if (mode == com.bletyper.app.store.ImportMode.MERGE) {
            for (PatientRecord patient : target) {
                if (patient == null) continue;
                PatientRecord copy = deepCopy(patient);
                if (copy.records == null) copy.records = new ArrayList<>();
                LinkedHashMap<String, ClinicalDoc> docs = new LinkedHashMap<>();
                for (ClinicalDoc doc : copy.records) docs.put(doc.id, doc);
                copy.records = new ArrayList<>(docs.values());
                working.put(copy.id, copy);
            }
        }

        int[] incomingCounts = new int[4];
        for (PatientRecord patient : payload.patients) {
            mergePatient(working, deepCopy(patient), incomingCounts);
        }
        addedPatients += incomingCounts[0];
        updatedPatients += incomingCounts[1];
        addedRecords += incomingCounts[2];
        updatedRecords += incomingCounts[3];

        List<PatientRecord> candidate = new ArrayList<>(working.values());
        DischargePurgePolicy.PurgeResult purge = DischargePurgePolicy.scanAndPurge(candidate, nowMs);

        // Commit only after every merge and validation step has succeeded.
        target.clear();
        target.addAll(candidate);
        return new ImportResult(addedPatients, updatedPatients, addedRecords, updatedRecords, purge);
    }

    public static ImportResult importPayload(List<PatientRecord> target,
                                             com.bletyper.app.store.BackupPayload payload,
                                             ImportMode mode, long nowMs) {
        if (mode == null) {
            throw new IllegalArgumentException("Import mode must not be null");
        }
        return importPayload(target, payload,
                mode == ImportMode.MERGE
                        ? com.bletyper.app.store.ImportMode.MERGE
                        : com.bletyper.app.store.ImportMode.REPLACE,
                nowMs);
    }

    /** Computes a de-duplicated custom-template candidate without mutating either input list. */
    public static List<TemplateCatalogLogic.CustomTemplate> mergeCustomTemplates(
            Collection<TemplateCatalogLogic.CustomTemplate> existing,
            Collection<TemplateCatalogLogic.CustomTemplate> incoming,
            com.bletyper.app.store.ImportMode mode, long nowMs) {
        if (mode == null) {
            throw new IllegalArgumentException("Import mode must not be null");
        }
        LinkedHashMap<String, TemplateCatalogLogic.CustomTemplate> merged = new LinkedHashMap<>();
        if (mode == com.bletyper.app.store.ImportMode.MERGE && existing != null) {
            for (TemplateCatalogLogic.CustomTemplate template : existing) {
                if (template != null) mergeTemplate(merged, deepCopyTemplate(template));
            }
        }
        if (incoming != null) {
            for (TemplateCatalogLogic.CustomTemplate template : incoming) {
                if (template != null) mergeTemplate(merged, deepCopyTemplate(template));
            }
        }
        List<TemplateCatalogLogic.CustomTemplate> result = new ArrayList<>(merged.values());
        List<TemplateCatalogLogic.CustomTemplate> validated = TemplateCatalogLogic.decodeCustomTemplates(
                TemplateCatalogLogic.encodeCustomTemplates(result));
        // Preserve updatedAtMs generated by the encoder/decoder; nowMs is accepted for API symmetry.
        return validated;
    }

    public static List<TemplateCatalogLogic.CustomTemplate> mergeCustomTemplates(
            Collection<TemplateCatalogLogic.CustomTemplate> existing,
            Collection<TemplateCatalogLogic.CustomTemplate> incoming,
            ImportMode mode, long nowMs) {
        if (mode == null) {
            throw new IllegalArgumentException("Import mode must not be null");
        }
        return mergeCustomTemplates(existing, incoming,
                mode == ImportMode.MERGE
                        ? com.bletyper.app.store.ImportMode.MERGE
                        : com.bletyper.app.store.ImportMode.REPLACE,
                nowMs);
    }

    private static List<Object> encodePatients(List<PatientRecord> patients) {
        if (patients == null) {
            throw new IllegalArgumentException("patients must not be null");
        }
        java.util.Set<String> ids = new java.util.HashSet<>();
        List<Object> encoded = new ArrayList<>(patients.size());
        for (int i = 0; i < patients.size(); i++) {
            PatientRecord patient = patients.get(i);
            if (patient == null) {
                throw new IllegalArgumentException("patients[" + i + "] must not be null");
            }
            requireText(patient.id, "patients[" + i + "].id");
            if (!ids.add(patient.id)) {
                throw new IllegalArgumentException("Duplicate patient id in backup: " + patient.id);
            }
            validateStatus(patient, "patients[" + i + "]");
            if (patient.createdAtMs < 0L || patient.dischargedAtMs < 0L) {
                throw new IllegalArgumentException("Patient timestamps must not be negative");
            }
            if (patient.records == null) {
                throw new IllegalArgumentException("patients[" + i + "].records must not be null");
            }
            Map<String, Object> object = new LinkedHashMap<>();
            object.put("id", patient.id);
            object.put("bedNo", safe(patient.bedNo));
            object.put("name", safe(patient.name));
            object.put("gender", safe(patient.gender));
            object.put("age", safe(patient.age));
            object.put("admNo", safe(patient.admNo));
            object.put("phone", safe(patient.phone));
            object.put("diagnosis", safe(patient.diagnosis));
            object.put("templateId", safe(patient.templateId));
            object.put("status", patient.status);
            object.put("createdAtMs", patient.createdAtMs);
            object.put("dischargedAtMs", patient.dischargedAtMs);
            object.put("caseType", patient.getCaseType());
            object.put("severityLevel", patient.getSeverityLevel());
            object.put("admissionAtMs", Math.max(0L, patient.admissionAtMs));
            object.put("surgeryAtMs", patient.getSurgeryAtMs());
            object.put("operationGrade", patient.getOperationGrade());
            object.put("lastInvasiveOpAtMs", patient.getLastInvasiveOpAtMs());
            object.put("lastTransfusionAtMs", patient.getLastTransfusionAtMs());
            object.put("lastRescueAtMs", patient.getLastRescueAtMs());
            object.put("historyConfirmSigned", patient.historyConfirmSigned);
            if (patient.starred) object.put("starred", true);
            object.put("draftText", safe(patient.draftText));
            object.put("docTypeDrafts", encodeDocTypeDrafts(patient.docTypeDrafts, "patients[" + i + "].docTypeDrafts"));
            Map<String, Object> draftRecordTimes = encodeDraftRecordTimes(
                    patient.docTypeDraftRecordTimeMillis, "patients[" + i + "].docTypeDraftRecordTimeMillis");
            if (!draftRecordTimes.isEmpty()) {
                object.put("docTypeDraftRecordTimeMillis", draftRecordTimes);
            }
            Map<String, Object> draftBackfill = encodeDraftBackfill(
                    patient.docTypeDraftBackfill, "patients[" + i + "].docTypeDraftBackfill");
            if (!draftBackfill.isEmpty()) object.put("docTypeDraftBackfill", draftBackfill);
            List<Object> records = new ArrayList<>(patient.records.size());
            java.util.Set<String> recordIds = new java.util.HashSet<>();
            for (int j = 0; j < patient.records.size(); j++) {
                ClinicalDoc doc = patient.records.get(j);
                if (doc == null) {
                    throw new IllegalArgumentException("patients[" + i + "].records[" + j + "] must not be null");
                }
                requireText(doc.id, "patients[" + i + "].records[" + j + "].id");
                if (!recordIds.add(doc.id)) {
                    throw new IllegalArgumentException("Duplicate record id in patient " + patient.id + ": " + doc.id);
                }
                if (doc.createdAtMs < 0L || doc.updatedAtMs < 0L || doc.recordTimeMillis < 0L
                        || doc.pendingYellowCount < 0) {
                    throw new IllegalArgumentException("Document timestamps and pending count must not be negative");
                }
                Map<String, Object> record = new LinkedHashMap<>();
                record.put("id", doc.id);
                record.put("docType", safe(doc.docType));
                record.put("title", safe(doc.title));
                record.put("content", safe(doc.content));
                record.put("createdAtMs", doc.createdAtMs);
                record.put("updatedAtMs", doc.updatedAtMs);
                record.put("pendingYellowCount", doc.pendingYellowCount);
                if (doc.hasExplicitRecordTime()) {
                    long explicit = doc.recordTimeMillis > 0L ? doc.recordTimeMillis
                            : com.bletyper.app.model.RecordTimeValidator.parse(doc.recordTime);
                    if (explicit <= 0L) {
                        throw new IllegalArgumentException("patients[" + i + "].records[" + j
                                + "].recordTime must use YYYY-MM-DD HH:mm");
                    }
                    record.put("recordTime", com.bletyper.app.model.RecordTimeValidator.format(explicit));
                    record.put("recordTimeMillis", explicit);
                }
                if (doc.isBackfill) record.put("isBackfill", true);
                if (doc.date != null && !doc.date.isEmpty()) record.put("date", doc.date);
                if (doc.time != null && !doc.time.isEmpty()) record.put("time", doc.time);
                if (doc.legacyType != null && !doc.legacyType.isEmpty()) {
                    record.put("legacyType", doc.legacyType);
                }
                records.add(record);
            }
            object.put("records", records);
            encoded.add(object);
        }
        return encoded;
    }

    private static List<Object> encodeTemplates(List<TemplateCatalogLogic.CustomTemplate> templates) {
        if (templates == null) {
            throw new IllegalArgumentException("customTemplates must not be null");
        }
        List<Object> encoded = new ArrayList<>(templates.size());
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < templates.size(); i++) {
            TemplateCatalogLogic.CustomTemplate template = templates.get(i);
            if (template == null) {
                throw new IllegalArgumentException("customTemplates[" + i + "] must not be null");
            }
            template.syncLegacyFields();
            String location = "customTemplates[" + i + "]";
            requireText(template.id, location + ".id");
            if (!ids.add(template.id)) {
                throw new IllegalArgumentException("Duplicate custom template id: " + template.id);
            }
            requireText(template.name, location + ".name");
            requireText(template.department, location + ".department");
            requireText(template.content, location + ".content");
            if (template.createdAtMs < 0L || template.updatedAtMs < 0L) {
                throw new IllegalArgumentException(location + " timestamps must not be negative");
            }
            Map<String, Object> object = new LinkedHashMap<>();
            object.put("id", template.id);
            object.put("name", template.name);
            object.put("department", template.department);
            object.put("content", template.content);
            object.put("createdAtMs", template.createdAtMs);
            object.put("updatedAtMs", template.updatedAtMs);
            encoded.add(object);
        }
        return encoded;
    }

    private static List<PatientRecord> decodePatients(Object value) {
        List<Object> patients = StoreJson.asArray(value, "backup patients");
        List<PatientRecord> result = new ArrayList<>(patients.size());
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < patients.size(); i++) {
            String location = "patients[" + i + "]";
            Map<String, Object> object = StoreJson.asObject(patients.get(i), location);
            StoreJson.requireKeys(object, location,
                    "id", "bedNo", "name", "gender", "age", "admNo", "phone",
                    "diagnosis", "templateId", "status", "createdAtMs", "dischargedAtMs",
                    "records", "draftText", "docTypeDrafts", "bed", "sex", "diag",
                    "caseType", "severityLevel", "admissionAtMs", "surgeryAtMs", "operationGrade",
                    "lastInvasiveOpAtMs", "lastTransfusionAtMs", "lastRescueAtMs", "historyConfirmSigned",
                    "starred", "docTypeDraftRecordTimeMillis", "docTypeDraftBackfill");
            PatientRecord patient = new PatientRecord();
            patient.id = StoreJson.requiredString(object, "id", location);
            requireNonEmptyDecoded(patient.id, location + ".id");
            if (!ids.add(patient.id)) {
                throw new IllegalArgumentException("Duplicate patient id in backup: " + patient.id);
            }
            patient.bedNo = firstString(object, "bedNo", "bed", "");
            patient.name = StoreJson.optionalString(object, "name", "");
            patient.gender = firstString(object, "gender", "sex", "");
            patient.age = StoreJson.optionalString(object, "age", "");
            patient.admNo = StoreJson.optionalString(object, "admNo", "");
            patient.phone = StoreJson.optionalString(object, "phone", "");
            patient.diagnosis = firstString(object, "diagnosis", "diag", "");
            patient.templateId = StoreJson.optionalString(object, "templateId", "");
            patient.status = StoreJson.requiredString(object, "status", location);
            if (!PatientRecord.STATUS_ADMITTED.equals(patient.status)
                    && !PatientRecord.STATUS_DISCHARGED.equals(patient.status)) {
                throw new IllegalArgumentException(location + ".status is unsupported: " + patient.status);
            }
            patient.createdAtMs = StoreJson.optionalLong(object, "createdAtMs", 0L);
            patient.dischargedAtMs = StoreJson.requiredLong(object, "dischargedAtMs", location);
            patient.caseType = PatientRecord.normalizeCaseType(
                    StoreJson.optionalString(object, "caseType", ""));
            patient.severityLevel = PatientRecord.normalizeSeverityLevel(
                    StoreJson.optionalString(object, "severityLevel", PatientRecord.SEVERITY_STABLE));
            patient.admissionAtMs = Math.max(0L,
                    StoreJson.optionalLong(object, "admissionAtMs", 0L));
            patient.surgeryAtMs = Math.max(0L,
                    StoreJson.optionalLong(object, "surgeryAtMs", 0L));
            long decodedGrade = StoreJson.optionalLong(object, "operationGrade", 0L);
            patient.operationGrade = (int) Math.max(0L, Math.min(4L, decodedGrade));
            patient.lastInvasiveOpAtMs = Math.max(0L,
                    StoreJson.optionalLong(object, "lastInvasiveOpAtMs", 0L));
            patient.lastTransfusionAtMs = Math.max(0L,
                    StoreJson.optionalLong(object, "lastTransfusionAtMs", 0L));
            patient.lastRescueAtMs = Math.max(0L,
                    StoreJson.optionalLong(object, "lastRescueAtMs", 0L));
            patient.historyConfirmSigned = StoreJson.optionalBoolean(
                    object, "historyConfirmSigned", false);
            patient.starred = StoreJson.optionalBoolean(object, "starred", false);
            patient.draftText = StoreJson.optionalString(object, "draftText", "");
            Object draftsValue = object.get("docTypeDrafts");
            if (draftsValue != null) {
                Map<String, Object> drafts = StoreJson.asObject(
                        draftsValue, location + ".docTypeDrafts");
                for (Map.Entry<String, Object> entry : drafts.entrySet()) {
                    if (entry.getKey() == null || entry.getKey().trim().isEmpty()) {
                        throw new IllegalArgumentException(
                                location + ".docTypeDrafts contains an empty document type");
                    }
                    if (!(entry.getValue() instanceof String)) {
                        throw new IllegalArgumentException(location + ".docTypeDrafts[" + entry.getKey()
                                + "] must be a string");
                    }
                    patient.docTypeDrafts.put(entry.getKey(), (String) entry.getValue());
                }
            }
            decodeDraftRecordTimes(object.get("docTypeDraftRecordTimeMillis"),
                    location + ".docTypeDraftRecordTimeMillis", patient);
            decodeDraftBackfill(object.get("docTypeDraftBackfill"),
                    location + ".docTypeDraftBackfill", patient);
            if (patient.createdAtMs < 0L || patient.dischargedAtMs < 0L) {
                throw new IllegalArgumentException(location + " timestamps must not be negative");
            }
            List<Object> records = StoreJson.asArray(object.get("records"), location + ".records");
            java.util.Set<String> recordIds = new java.util.HashSet<>();
            for (int j = 0; j < records.size(); j++) {
                String docLocation = location + ".records[" + j + "]";
                Map<String, Object> record = StoreJson.asObject(records.get(j), docLocation);
                StoreJson.requireKeys(record, docLocation,
                        "id", "docType", "title", "content", "createdAtMs", "updatedAtMs",
                        "pendingYellowCount", "date", "time", "legacyType", "type", "text",
                        "recordTime", "recordTimeMillis", "isBackfill");
                String docId = StoreJson.requiredString(record, "id", docLocation);
                requireNonEmptyDecoded(docId, docLocation + ".id");
                if (!recordIds.add(docId)) {
                    throw new IllegalArgumentException("Duplicate record id in patient " + patient.id + ": " + docId);
                }
                String docType = firstString(record, "docType", "type", "");
                String content = firstString(record, "content", "text", "");
                String title = StoreJson.optionalString(record, "title", docType);
                long created = StoreJson.optionalLong(record, "createdAtMs", 0L);
                long updated = StoreJson.optionalLong(record, "updatedAtMs", created);
                int pending = StoreJson.requiredInt(record, "pendingYellowCount", docLocation);
                if (created < 0L || updated < 0L || pending < 0) {
                    throw new IllegalArgumentException(docLocation + " contains a negative numeric field");
                }
                ClinicalDoc doc = new ClinicalDoc(docId, docType, title, content, created, updated, pending);
                doc.date = StoreJson.optionalString(record, "date", "");
                doc.time = StoreJson.optionalString(record, "time", "");
                doc.legacyType = StoreJson.optionalString(record, "legacyType", "");
                long recordTimeMillis = StoreJson.optionalLong(record, "recordTimeMillis", 0L);
                String recordTime = StoreJson.optionalString(record, "recordTime", "");
                if (recordTimeMillis < 0L) {
                    throw new IllegalArgumentException(docLocation + ".recordTimeMillis must not be negative");
                }
                if (recordTimeMillis > 0L) {
                    doc.setRecordTime(recordTimeMillis);
                } else if (!recordTime.trim().isEmpty()) {
                    doc.setRecordTime(recordTime);
                    if (doc.recordTimeMillis <= 0L) {
                        throw new IllegalArgumentException(docLocation
                                + ".recordTime must use YYYY-MM-DD HH:mm");
                    }
                }
                doc.isBackfill = StoreJson.optionalBoolean(record, "isBackfill", false);
                patient.records.add(doc);
            }
            result.add(patient);
        }
        return result;
    }

    private static List<TemplateCatalogLogic.CustomTemplate> decodeTemplates(Object value) {
        List<Object> templates = StoreJson.asArray(value, "backup customTemplates");
        List<TemplateCatalogLogic.CustomTemplate> result = new ArrayList<>(templates.size());
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < templates.size(); i++) {
            String location = "customTemplates[" + i + "]";
            Map<String, Object> object = StoreJson.asObject(templates.get(i), location);
            StoreJson.requireKeys(object, location,
                    "id", "name", "department", "content", "format", "createdAtMs", "updatedAtMs");
            String id = StoreJson.requiredString(object, "id", location);
            requireNonEmptyDecoded(id, location + ".id");
            if (!ids.add(id)) {
                throw new IllegalArgumentException("Duplicate custom template id in backup: " + id);
            }
            String name = StoreJson.requiredString(object, "name", location);
            String department = StoreJson.optionalString(object, "department",
                    TemplateCatalogLogic.DEFAULT_DEPARTMENT);
            String content = StoreJson.optionalString(object, "content", "");
            String legacyFormat = StoreJson.optionalString(object, "format", "");
            if (content.trim().isEmpty()) content = legacyFormat;
            requireNonEmptyDecoded(name, location + ".name");
            requireNonEmptyDecoded(content, location + ".content");
            if (department.trim().isEmpty()) department = TemplateCatalogLogic.DEFAULT_DEPARTMENT;
            long created = StoreJson.optionalLong(object, "createdAtMs", 0L);
            long updated = StoreJson.optionalLong(object, "updatedAtMs", created);
            if (created < 0L || updated < 0L) {
                throw new IllegalArgumentException(location + " timestamps must not be negative");
            }
            result.add(new TemplateCatalogLogic.CustomTemplate(
                    id, name, department, content, created, updated, false));
        }
        return result;
    }

    private static void validatePayload(com.bletyper.app.store.BackupPayload payload) {
        if (payload.schemaVersion != SCHEMA_VERSION) {
            throw new UnsupportedSchemaVersionException(payload.schemaVersion);
        }
        if (payload.exportedAtMs < 0L) {
            throw new IllegalArgumentException("exportedAtMs must not be negative");
        }
        if (payload.patients == null) {
            throw new IllegalArgumentException("patients must not be null");
        }
        if (payload.customTemplates == null) {
            throw new IllegalArgumentException("customTemplates must not be null");
        }
        if (payload.preferences == null || payload.preferences.themeAccentId == null
                || payload.preferences.themeAccentId.trim().isEmpty()) {
            throw new IllegalArgumentException("preferences.themeAccentId must not be empty");
        }
        encodePatients(payload.patients);
        encodeTemplates(payload.customTemplates);
    }

    private static void validateStatus(PatientRecord patient, String location) {
        if (!PatientRecord.STATUS_ADMITTED.equals(patient.status)
                && !PatientRecord.STATUS_DISCHARGED.equals(patient.status)) {
            throw new IllegalArgumentException(location + ".status is unsupported: " + patient.status);
        }
    }

    private static void mergePatient(LinkedHashMap<String, PatientRecord> target,
                                     PatientRecord incoming, int[] counts) {
        PatientRecord existing = target.get(incoming.id);
        if (existing == null) {
            target.put(incoming.id, incoming);
            counts[0]++;
            if (incoming.records != null) counts[2] += incoming.records.size();
            return;
        }
        boolean changed = false;
        if (patientVersion(incoming) > patientVersion(existing)) {
            existing.bedNo = incoming.bedNo;
            existing.name = incoming.name;
            existing.gender = incoming.gender;
            existing.age = incoming.age;
            existing.admNo = incoming.admNo;
            existing.phone = incoming.phone;
            existing.diagnosis = incoming.diagnosis;
            existing.templateId = incoming.templateId;
            existing.status = incoming.status;
            existing.createdAtMs = incoming.createdAtMs;
            existing.dischargedAtMs = incoming.dischargedAtMs;
            existing.caseType = incoming.caseType;
            existing.severityLevel = incoming.severityLevel;
            existing.admissionAtMs = incoming.admissionAtMs;
            existing.surgeryAtMs = incoming.surgeryAtMs;
            existing.operationGrade = incoming.operationGrade;
            existing.lastInvasiveOpAtMs = incoming.lastInvasiveOpAtMs;
            existing.lastTransfusionAtMs = incoming.lastTransfusionAtMs;
            existing.lastRescueAtMs = incoming.lastRescueAtMs;
            existing.historyConfirmSigned = incoming.historyConfirmSigned;
            existing.starred = incoming.starred;
            existing.draftText = incoming.draftText;
            existing.docTypeDrafts = new LinkedHashMap<>();
            if (incoming.docTypeDrafts != null) {
                existing.docTypeDrafts.putAll(incoming.docTypeDrafts);
            }
            existing.docTypeDraftRecordTimeMillis = new LinkedHashMap<>();
            if (incoming.docTypeDraftRecordTimeMillis != null) {
                existing.docTypeDraftRecordTimeMillis.putAll(incoming.docTypeDraftRecordTimeMillis);
            }
            existing.docTypeDraftBackfill = new LinkedHashMap<>();
            if (incoming.docTypeDraftBackfill != null) {
                existing.docTypeDraftBackfill.putAll(incoming.docTypeDraftBackfill);
            }
            changed = true;
        }
        LinkedHashMap<String, ClinicalDoc> docs = new LinkedHashMap<>();
        for (ClinicalDoc doc : existing.records) docs.put(doc.id, doc);
        if (incoming.records != null) for (ClinicalDoc incomingDoc : incoming.records) {
            ClinicalDoc existingDoc = docs.get(incomingDoc.id);
            if (existingDoc == null) {
                docs.put(incomingDoc.id, incomingDoc);
                counts[2]++;
                changed = true;
            } else if (incomingDoc.updatedAtMs > existingDoc.updatedAtMs) {
                docs.put(incomingDoc.id, incomingDoc);
                counts[3]++;
                changed = true;
            }
        }
        existing.records = new ArrayList<>(docs.values());
        if (changed) counts[1]++;
    }

    private static void mergeTemplate(LinkedHashMap<String, TemplateCatalogLogic.CustomTemplate> target,
                                      TemplateCatalogLogic.CustomTemplate incoming) {
        TemplateCatalogLogic.CustomTemplate existing = target.get(incoming.id);
        if (existing == null || incoming.updatedAtMs > existing.updatedAtMs) {
            target.put(incoming.id, incoming);
        }
    }

    private static long patientVersion(PatientRecord patient) {
        // createdAtMs records admission age, not the last edit. Prefer the lifecycle/doc clocks and
        // fall back to creation time only for a patient with no activity timestamp at all.
        long version = patient.dischargedAtMs;
        version = Math.max(version, patient.admissionAtMs);
        version = Math.max(version, patient.surgeryAtMs);
        version = Math.max(version, patient.lastInvasiveOpAtMs);
        version = Math.max(version, patient.lastTransfusionAtMs);
        version = Math.max(version, patient.lastRescueAtMs);
        if (patient.records != null) {
            for (ClinicalDoc doc : patient.records) {
                if (doc == null) continue;
                long docVersion = doc.updatedAtMs > 0L ? doc.updatedAtMs : doc.createdAtMs;
                version = Math.max(version, docVersion);
            }
        }
        return version > 0L ? version : patient.createdAtMs;
    }

    private static PatientRecord deepCopy(PatientRecord source) {
        PatientRecord copy = new PatientRecord();
        copy.id = source.id;
        copy.bedNo = source.bedNo;
        copy.name = source.name;
        copy.gender = source.gender;
        copy.age = source.age;
        copy.admNo = source.admNo;
        copy.phone = source.phone;
        copy.diagnosis = source.diagnosis;
        copy.templateId = source.templateId;
        copy.status = source.status;
        copy.createdAtMs = source.createdAtMs;
        copy.dischargedAtMs = source.dischargedAtMs;
        copy.caseType = source.caseType;
        copy.severityLevel = source.severityLevel;
        copy.admissionAtMs = source.admissionAtMs;
        copy.surgeryAtMs = source.surgeryAtMs;
        copy.operationGrade = source.operationGrade;
        copy.lastInvasiveOpAtMs = source.lastInvasiveOpAtMs;
        copy.lastTransfusionAtMs = source.lastTransfusionAtMs;
        copy.lastRescueAtMs = source.lastRescueAtMs;
        copy.historyConfirmSigned = source.historyConfirmSigned;
        copy.starred = source.starred;
        copy.draftText = source.draftText;
        copy.docTypeDrafts = new LinkedHashMap<>();
        if (source.docTypeDrafts != null) {
            copy.docTypeDrafts.putAll(source.docTypeDrafts);
        }
        copy.docTypeDraftRecordTimeMillis = new LinkedHashMap<>();
        if (source.docTypeDraftRecordTimeMillis != null) {
            copy.docTypeDraftRecordTimeMillis.putAll(source.docTypeDraftRecordTimeMillis);
        }
        copy.docTypeDraftBackfill = new LinkedHashMap<>();
        if (source.docTypeDraftBackfill != null) {
            copy.docTypeDraftBackfill.putAll(source.docTypeDraftBackfill);
        }
        copy.records = new ArrayList<>();
        if (source.records != null) {
            for (ClinicalDoc doc : source.records) {
                if (doc == null) continue;
                ClinicalDoc docCopy = new ClinicalDoc(doc.id, doc.docType, doc.title, doc.content,
                        doc.createdAtMs, doc.updatedAtMs, doc.pendingYellowCount);
                docCopy.date = doc.date;
                docCopy.time = doc.time;
                docCopy.legacyType = doc.legacyType;
                docCopy.recordTime = doc.recordTime;
                docCopy.recordTimeMillis = doc.recordTimeMillis;
                docCopy.isBackfill = doc.isBackfill;
                copy.records.add(docCopy);
            }
        }
        return copy;
    }

    private static TemplateCatalogLogic.CustomTemplate deepCopyTemplate(
            TemplateCatalogLogic.CustomTemplate source) {
        return new TemplateCatalogLogic.CustomTemplate(source.id, source.name, source.department,
                source.content, source.createdAtMs, source.updatedAtMs, false);
    }

    private static String firstString(Map<String, Object> object, String preferred,
                                      String fallback, String defaultValue) {
        String first = StoreJson.optionalString(object, preferred, "");
        if (!first.isEmpty()) return first;
        return StoreJson.optionalString(object, fallback, defaultValue);
    }

    private static String safe(String value) {
        return value != null ? value : "";
    }

    private static Map<String, Object> encodeDocTypeDrafts(Map<String, String> drafts,
                                                            String location) {
        Map<String, Object> encoded = new LinkedHashMap<>();
        if (drafts == null) {
            return encoded;
        }
        for (Map.Entry<String, String> entry : drafts.entrySet()) {
            if (entry.getKey() == null || entry.getKey().trim().isEmpty()) {
                throw new IllegalArgumentException(location + " contains an empty document type");
            }
            encoded.put(entry.getKey(), safe(entry.getValue()));
        }
        return encoded;
    }

    private static Map<String, Object> encodeDraftRecordTimes(Map<String, Long> times,
                                                               String location) {
        Map<String, Object> encoded = new LinkedHashMap<>();
        if (times == null) return encoded;
        for (Map.Entry<String, Long> entry : times.entrySet()) {
            if (entry.getKey() == null || entry.getKey().trim().isEmpty()) {
                throw new IllegalArgumentException(location + " contains an empty document type");
            }
            long value = entry.getValue() == null ? 0L : entry.getValue();
            if (value <= 0L) {
                throw new IllegalArgumentException(location + " timestamps must be positive");
            }
            encoded.put(entry.getKey(), value);
        }
        return encoded;
    }

    private static Map<String, Object> encodeDraftBackfill(Map<String, Boolean> flags,
                                                            String location) {
        Map<String, Object> encoded = new LinkedHashMap<>();
        if (flags == null) return encoded;
        for (Map.Entry<String, Boolean> entry : flags.entrySet()) {
            if (entry.getKey() == null || entry.getKey().trim().isEmpty()) {
                throw new IllegalArgumentException(location + " contains an empty document type");
            }
            if (Boolean.TRUE.equals(entry.getValue())) encoded.put(entry.getKey(), true);
        }
        return encoded;
    }

    private static void decodeDraftRecordTimes(Object value, String location,
                                                PatientRecord patient) {
        if (value == null) return;
        Map<String, Object> times = StoreJson.asObject(value, location);
        for (Map.Entry<String, Object> entry : times.entrySet()) {
            if (entry.getKey() == null || entry.getKey().trim().isEmpty()) {
                throw new IllegalArgumentException(location + " contains an empty document type");
            }
            Object raw = entry.getValue();
            if (!(raw instanceof Number)) {
                throw new IllegalArgumentException(location + "[" + entry.getKey()
                        + "] must be a whole number");
            }
            long millis;
            if (raw instanceof Long) {
                millis = (Long) raw;
            } else if (raw instanceof Integer) {
                millis = ((Integer) raw).longValue();
            } else if (raw instanceof Double) {
                double number = (Double) raw;
                millis = (long) number;
                if (!Double.isFinite(number) || number != (double) millis) {
                    throw new IllegalArgumentException(location + "[" + entry.getKey()
                            + "] must be a whole number");
                }
            } else {
                throw new IllegalArgumentException(location + "[" + entry.getKey()
                        + "] must be a whole number");
            }
            if (millis <= 0L) {
                throw new IllegalArgumentException(location + " timestamps must be positive");
            }
            patient.setDraftRecordTime(entry.getKey(), millis);
        }
    }

    private static void decodeDraftBackfill(Object value, String location,
                                             PatientRecord patient) {
        if (value == null) return;
        Map<String, Object> flags = StoreJson.asObject(value, location);
        for (Map.Entry<String, Object> entry : flags.entrySet()) {
            if (entry.getKey() == null || entry.getKey().trim().isEmpty()) {
                throw new IllegalArgumentException(location + " contains an empty document type");
            }
            if (!(entry.getValue() instanceof Boolean)) {
                throw new IllegalArgumentException(location + "[" + entry.getKey()
                        + "] must be a boolean");
            }
            patient.setDraftBackfill(entry.getKey(), (Boolean) entry.getValue());
        }
    }

    private static void requireText(String value, String location) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(location + " must not be empty");
        }
    }

    private static void requireNonEmptyDecoded(String value, String location) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(location + " must not be empty");
        }
    }
}
