package com.bletyper.app.ui;

import android.app.Activity;
import android.content.SharedPreferences;

import com.bletyper.app.OfflineDataRepo;
import com.bletyper.app.PatientStore;
import com.bletyper.app.ai.DiarizedSegment;
import com.bletyper.app.ble.BleSessionManager;
import com.bletyper.app.ble.WorkSessionState;
import com.bletyper.app.model.ApiProviderPreset;
import com.bletyper.app.model.ThemePalette;

import java.util.List;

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

    void launchCameraOcr(String ocrType, PhotoOcrCallback callback);
    void launchGalleryOcr(String ocrType, PhotoOcrCallback callback);
    void launchTemplateCameraExtract(PhotoOcrCallback callback);
    void launchTemplateGalleryExtract(PhotoOcrCallback callback);

    void launchBackupExport();
    void launchBackupImport();

    void applyThemeAccent(ThemePalette.Accent accent);
    String getAppIconStyle();
    void applyAppIconStyle(String iconStyle);
    void setMaskPhoneAndId(boolean enabled);

    void sendTextWithYellowGuard(String text, boolean isSection, Runnable onConfirmedCleanTextApplied);
    void insertTextIntoDocBody(String text, boolean append);
    void insertNoteIntoDocNotes(String text);
    void bindDocInWorkbench(PatientStore.DocRecord doc);
    void loadDocIntoWorkbench(PatientStore.DocRecord doc);
    void startCourseContinuation(String docType);

    void requestRecordAudioPermission(Runnable onGranted);
    void requestBlePermissions(Runnable onGranted);

    void refreshAllTabs();
    void toast(String message);
    void runOnUi(Runnable action);
}
