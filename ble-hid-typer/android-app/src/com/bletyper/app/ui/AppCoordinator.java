package com.bletyper.app.ui;

import android.app.Activity;
import android.content.SharedPreferences;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.OfflineDataRepo;
import com.bletyper.app.PatientStore;
import com.bletyper.app.ai.DiarizedSegment;
import com.bletyper.app.ble.BleSessionManager;
import com.bletyper.app.ble.WorkSessionState;
import com.bletyper.app.model.ApiProviderPreset;
import com.bletyper.app.model.ClinicalDocCatalog;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.ThemePalette;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Clean coordination contract between decoupled UI tabs/modals and MainActivity.
 */
public interface AppCoordinator {

    int TAB_HOME = 0;
    int TAB_DOC = 1;
    int TAB_LIBRARY = 2;
    int TAB_SETTINGS = 3;

    final class ApiConfig {
        public final ApiProviderPreset preset;
        public final String baseUrl;
        public final String chatModel;
        public final String asrModel;
        public final String ocrModel;
        public final String apiKey;
        public final boolean customOverrideEnabled;
        public final String overrideBaseUrl;
        public final String overrideChatModel;
        public final String overrideAsrModel;
        public final String overrideOcrModel;

        public ApiConfig(ApiProviderPreset preset, String baseUrl, String chatModel,
                         String asrModel, String ocrModel, String apiKey) {
            this(preset, baseUrl, chatModel, asrModel, ocrModel, apiKey,
                    preset != null && preset.doesRequireCustomEndpoint());
        }

        public ApiConfig(ApiProviderPreset preset, String overrideBaseUrl, String overrideChatModel,
                         String overrideAsrModel, String overrideOcrModel, String apiKey,
                         boolean customOverrideEnabled) {
            this.preset = preset != null ? preset : ApiProviderPreset.defaultPreset();
            this.customOverrideEnabled = this.preset.doesRequireCustomEndpoint() || customOverrideEnabled;
            this.overrideBaseUrl = overrideBaseUrl != null ? overrideBaseUrl.trim() : "";
            this.overrideChatModel = overrideChatModel != null ? overrideChatModel.trim() : "";
            this.overrideAsrModel = overrideAsrModel != null ? overrideAsrModel.trim() : "";
            this.overrideOcrModel = overrideOcrModel != null ? overrideOcrModel.trim() : "";
            this.baseUrl = ApiProviderPreset.resolveEffectiveBaseUrl(
                    this.preset, this.overrideBaseUrl, this.customOverrideEnabled);
            this.chatModel = ApiProviderPreset.resolveEffectiveChatModel(
                    this.preset, this.overrideChatModel, this.customOverrideEnabled);
            this.asrModel = ApiProviderPreset.resolveEffectiveAsrModel(
                    this.preset, this.overrideAsrModel, this.customOverrideEnabled);
            this.ocrModel = ApiProviderPreset.resolveEffectiveOcrModel(
                    this.preset, this.overrideOcrModel, this.customOverrideEnabled);
            this.apiKey = apiKey != null ? apiKey.trim() : "";
        }
    }

    interface PhotoOcrCallback {
        void onOcrSuccess(String extractedText);
        void onOcrError(String message);
    }

    interface RecorderResultCallback {
        void onTranscriptConfirmed(List<DiarizedSegment> segments, String formattedText);
    }

    Activity getActivity();
    PatientStore getStore();
    OfflineDataRepo getRepo();
    SharedPreferences getPrefs();
    UiTheme getUiTheme();
    BleHidController getBle();
    BleSessionManager getBleSession();
    WorkSessionState getSession();

    PatientStore.Patient getActivePatient();
    void setActivePatientById(String patientId);
    PatientStore.CustomTemplate getActiveTemplate();
    void setActiveTemplateById(String templateId);

    ApiConfig getApiConfig();
    void saveApiConfig(ApiConfig config);

    void switchTab(int tabIndex);
    void switchLibrarySection(int sectionIndex);
    void openAdmissionModal();
    void openRecorderModal(String targetLabel, RecorderResultCallback callback);
    void openRecorderModal(String targetLabel, String initialDocTypeId, RecorderResultCallback callback);
    void openBatchRoundModal();
    void navigateToPatientDocType(String patientId, String docTypeId);
    void navigateToPatientDocType(String patientId, String docTypeId, boolean fromHistoricalPending);

    void launchCameraOcr(String ocrType, PhotoOcrCallback callback);
    void launchGalleryOcr(String ocrType, PhotoOcrCallback callback);
    void launchTemplateCameraExtract(PhotoOcrCallback callback);
    void launchTemplateGalleryExtract(PhotoOcrCallback callback);

    void launchBackupExport();
    void launchBackupImport();

    void applyThemeAccent(ThemePalette.Accent accent);
    String getAppIconStyle();
    void applyAppIconStyle(String iconStyle);
    String getAppLanguage();
    void setAppLanguage(String lang);
    void setMaskPhoneAndId(boolean enabled);

    void sendTextWithYellowGuard(String text, boolean isSection, Runnable onConfirmedCleanTextApplied);
    void insertTextIntoDocBody(String text, boolean append);
    void insertNoteIntoDocNotes(String text);
    void bindDocInWorkbench(PatientStore.DocRecord doc);
    void loadDocIntoWorkbench(PatientStore.DocRecord doc);
    void startCourseContinuation(String docType);
    void reloadCourseDocTypeFromStore(String docType);

    void requestRecordAudioPermission(Runnable onGranted);
    void requestBlePermissions(Runnable onGranted);

    void refreshAllTabs();
    void toast(String message);
    void runOnUi(Runnable action);

    /**
     * Applies the unified API snapshot to the batch-round client without leaking disabled
     * custom endpoint/model overrides into its request routing.
     */
    static void applyBatchChatConfig(ApiConfig config) {
        if (config == null) return;
        boolean overrideEnabled = config.customOverrideEnabled;
        AiMedicalClient.setBatchChatConfig(
                config.preset,
                overrideEnabled ? config.overrideBaseUrl : "",
                overrideEnabled ? config.overrideChatModel : "",
                config.apiKey);
    }

    /**
     * Reads one canonical document draft across all catalog aliases, deduplicates overlapping
     * copies, and rewrites the matching entries to a single canonical key. Legacy alias keys are
     * ordered lexicographically before the canonical key, which is treated as newest; unrelated
     * keys remain untouched.
     */
    static String readCanonicalDraft(PatientStore.Patient p, String docTypeIdOrName) {
        if (p == null) return "";
        String canonical = ClinicalDocCatalog.resolveDocTypeId(docTypeIdOrName);
        if (canonical.isEmpty() || p.docTypeDrafts == null || p.docTypeDrafts.isEmpty()) return "";
        List<Map.Entry<String, String>> matches = new ArrayList<>();
        for (Map.Entry<String, String> entry : p.docTypeDrafts.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue().trim().isEmpty()) {
                continue;
            }
            if (canonical.equals(ClinicalDocCatalog.resolveDocTypeId(entry.getKey()))) {
                matches.add(entry);
            }
        }
        if (matches.isEmpty()) {
            Iterator<Map.Entry<String, String>> blankIt = p.docTypeDrafts.entrySet().iterator();
            while (blankIt.hasNext()) {
                String key = blankIt.next().getKey();
                if (key != null && canonical.equals(ClinicalDocCatalog.resolveDocTypeId(key))) {
                    blankIt.remove();
                }
            }
            return "";
        }
        matches.sort((left, right) -> {
            String leftKey = PatientRecord.normalizeDocType(left.getKey());
            String rightKey = PatientRecord.normalizeDocType(right.getKey());
            boolean leftCanonical = leftKey.equals(canonical);
            boolean rightCanonical = rightKey.equals(canonical);
            if (leftCanonical != rightCanonical) return leftCanonical ? 1 : -1;
            return leftKey.compareTo(rightKey);
        });
        List<String> rawValues = new ArrayList<>();
        for (Map.Entry<String, String> entry : matches) {
            String value = entry.getValue().trim();
            if (!value.isEmpty() && !rawValues.contains(value)) rawValues.add(value);
        }
        List<String> distinctValues = new ArrayList<>();
        for (int i = 0; i < rawValues.size(); i++) {
            String candidate = rawValues.get(i);
            boolean coveredByLargerCopy = false;
            for (int j = 0; j < rawValues.size(); j++) {
                if (i == j) continue;
                String other = rawValues.get(j);
                if (other.contains(candidate) && (other.length() > candidate.length() || j < i)) {
                    coveredByLargerCopy = true;
                    break;
                }
            }
            if (!coveredByLargerCopy) distinctValues.add(candidate);
        }
        String aggregated = String.join("\n\n", distinctValues);
        Iterator<Map.Entry<String, String>> iterator = p.docTypeDrafts.entrySet().iterator();
        while (iterator.hasNext()) {
            String key = iterator.next().getKey();
            if (key != null && canonical.equals(ClinicalDocCatalog.resolveDocTypeId(key))) {
                iterator.remove();
            }
        }
        if (!aggregated.isEmpty()) p.setDraftForDocType(canonical, aggregated);
        return aggregated;
    }

    /** Removes every catalog alias of a document draft while leaving unknown keys untouched. */
    static void clearCanonicalDraftKeys(PatientStore.Patient p, String docTypeIdOrName) {
        if (p == null) return;
        String canonical = ClinicalDocCatalog.resolveDocTypeId(docTypeIdOrName);
        if (canonical.isEmpty()) return;
        if (p.docTypeDrafts != null) {
            Iterator<Map.Entry<String, String>> iterator = p.docTypeDrafts.entrySet().iterator();
            while (iterator.hasNext()) {
                String key = iterator.next().getKey();
                if (key != null && canonical.equals(ClinicalDocCatalog.resolveDocTypeId(key))) {
                    iterator.remove();
                }
            }
        }
        if ("admission_record".equals(canonical)) p.draftText = "";
    }

    /** Replaces a document draft with one canonical key after clearing all matching aliases. */
    static void setCanonicalDraft(PatientStore.Patient p, String docTypeIdOrName, String text) {
        if (p == null) return;
        String canonical = ClinicalDocCatalog.resolveDocTypeId(docTypeIdOrName);
        if (canonical.isEmpty()) return;
        clearCanonicalDraftKeys(p, canonical);
        if (text != null && !text.trim().isEmpty()) {
            p.setDraftForDocType(canonical, text);
        }
    }

    /**
     * Losslessly consolidates legacy draftText and any catalog alias keys in docTypeDrafts into
     * their single canonical catalog IDs, preserving unknown/custom keys untouched.
     *
     * @return true if any legacy field or alias key was migrated or cleaned up
     */
    static boolean consolidateCatalogDraftAliases(PatientStore.Patient p) {
        if (p == null) return false;
        boolean changed = false;
        if (p.draftText != null && !p.draftText.trim().isEmpty()) {
            String legacy = p.draftText.trim();
            String existingAdm = readCanonicalDraft(p, "admission_record");
            if (existingAdm.trim().isEmpty()) {
                setCanonicalDraft(p, "admission_record", legacy);
            } else if (existingAdm.contains(legacy)) {
                p.draftText = "";
            } else if (legacy.contains(existingAdm.trim())) {
                setCanonicalDraft(p, "admission_record", legacy);
            } else {
                setCanonicalDraft(p, "admission_record", legacy + "\n\n" + existingAdm.trim());
            }
            changed = true;
        }
        if (p.docTypeDrafts == null || p.docTypeDrafts.isEmpty()) return changed;

        List<String> targetCanonicals = new ArrayList<>();
        for (String key : new ArrayList<>(p.docTypeDrafts.keySet())) {
            if (key == null) continue;
            ClinicalDocCatalog.ClinicalDocumentSpec spec = ClinicalDocCatalog.resolve(key);
            if (spec == null) continue;
            String normalizedKey = PatientRecord.normalizeDocType(key);
            String val = p.docTypeDrafts.get(key);
            boolean nonCanonicalOrBlank = !spec.id.equals(normalizedKey)
                    || val == null || val.trim().isEmpty();
            if (nonCanonicalOrBlank && !targetCanonicals.contains(spec.id)) {
                targetCanonicals.add(spec.id);
            }
        }
        for (String canonicalId : targetCanonicals) {
            readCanonicalDraft(p, canonicalId);
            changed = true;
        }
        return changed;
    }
}
