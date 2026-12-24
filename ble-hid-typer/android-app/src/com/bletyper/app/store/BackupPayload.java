package com.bletyper.app.store;

import com.bletyper.app.model.PatientRecord;

import java.util.ArrayList;
import java.util.List;

/**
 * Versioned, pure Java local backup payload. It intentionally contains no API credential fields.
 */
public class BackupPayload {
    public static final int SCHEMA_VERSION = 1;

    public static final class Preferences {
        public String themeAccentId;
        public boolean maskPhoneAndId;

        public Preferences() {
            this.themeAccentId = "clinical_blue";
            this.maskPhoneAndId = false;
        }

        public Preferences(String themeAccentId, boolean maskPhoneAndId) {
            this.themeAccentId = themeAccentId != null ? themeAccentId : "clinical_blue";
            this.maskPhoneAndId = maskPhoneAndId;
        }
    }

    public int schemaVersion;
    public long exportedAtMs;
    public List<PatientRecord> patients;
    public List<TemplateCatalogLogic.CustomTemplate> customTemplates;
    public Preferences preferences;

    public BackupPayload() {
        this.schemaVersion = SCHEMA_VERSION;
        this.exportedAtMs = 0L;
        this.patients = new ArrayList<>();
        this.customTemplates = new ArrayList<>();
        this.preferences = new Preferences();
    }

    public BackupPayload(long exportedAtMs, List<PatientRecord> patients,
                         List<TemplateCatalogLogic.CustomTemplate> customTemplates,
                         Preferences preferences) {
        this();
        this.exportedAtMs = exportedAtMs;
        if (patients != null) this.patients.addAll(patients);
        if (customTemplates != null) this.customTemplates.addAll(customTemplates);
        if (preferences != null) this.preferences = preferences;
    }
}
