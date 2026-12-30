package com.bletyper.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.bletyper.app.ble.BleSessionManager;
import com.bletyper.app.ble.WorkSessionState;
import com.bletyper.app.media.PhotoCaptureHelper;
import com.bletyper.app.model.ApiProviderPreset;
import com.bletyper.app.model.ThemePalette;
import com.bletyper.app.model.TypingTextSanitizer;
import com.bletyper.app.model.YellowMarkEngine;
import com.bletyper.app.store.ImportMode;
import com.bletyper.app.store.LocalBackupCodec;
import com.bletyper.app.ui.AdmissionModal;
import com.bletyper.app.ui.AppCoordinator;
import com.bletyper.app.ui.BatchRoundModal;
import com.bletyper.app.ui.BleHidController;
import com.bletyper.app.ui.DocTabView;
import com.bletyper.app.ui.HomeTabView;
import com.bletyper.app.ui.LibraryTabView;
import com.bletyper.app.ui.RecorderModal;
import com.bletyper.app.ui.SettingsTabView;
import com.bletyper.app.ui.UiI18n;
import com.bletyper.app.ui.UiIcons;
import com.bletyper.app.ui.UiTheme;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Lean lifecycle, permission, activity-result, and tab coordination shell.
 * All clinical UI modules live in {@code com.bletyper.app.ui.*}; BLE and session state survive
 * rotation/backgrounding via {@link BleSessionManager} and {@link WorkSessionState}.
 */
public class MainActivity extends Activity implements AppCoordinator, BleSessionManager.Listener {

    private static final int REQ_BLE_PERMS = 1001;
    private static final int REQ_RECORD_AUDIO = 1002;
    private static final int REQ_CAMERA_OCR = 2001;
    private static final int REQ_GALLERY_OCR = 2002;
    private static final int REQ_CAMERA_TPL = 2003;
    private static final int REQ_GALLERY_TPL = 2004;
    private static final int REQ_EXPORT_BACKUP = 3001;
    private static final int REQ_IMPORT_BACKUP = 3002;

    public static final String ICON_STYLE_FORMAL = "formal";
    public static final String ICON_STYLE_MAID = "maid";
    private static final String PREF_APP_ICON_STYLE = "app_icon_style";
    private static final String PREF_APP_LANGUAGE = "app_language";
    private static final String ALIAS_FORMAL = "com.bletyper.app.MainActivityFormal";
    private static final String ALIAS_MAID = "com.bletyper.app.MainActivityMaid";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private OfflineDataRepo repo;
    private PatientStore store;
    private UiTheme theme;
    private BleHidController bleController;
    private final BleSessionManager bleSession = BleSessionManager.getInstance();
    private final WorkSessionState workSession = WorkSessionState.getInstance();

    private HomeTabView homeTab;
    private DocTabView docTab;
    private LibraryTabView libraryTab;
    private SettingsTabView settingsTab;

    private final View[] tabPages = new View[4];
    private final ImageView[] navIcons = new ImageView[4];
    private final TextView[] navLabels = new TextView[4];
    private final UiIcons.Icon[] navGlyphs = {
            UiIcons.Icon.HOME, UiIcons.Icon.DOC, UiIcons.Icon.LIBRARY, UiIcons.Icon.SETTINGS
    };
    private int currentTab = TAB_HOME;

    private String activePatientId = "";
    private String activeTemplateId = "";
    private boolean countdownActive = false;

    // Pending callbacks for permissions & Activity results
    private Runnable pendingBlePermAction;
    private Runnable pendingAudioPermAction;
    private File pendingCameraFile;
    private String pendingOcrType = "数值检验单";
    private PhotoOcrCallback pendingPhotoCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("clinical_typer_v3", MODE_PRIVATE);
        repo = new OfflineDataRepo(getApplicationContext());
        store = new PatientStore(this);
        store.refreshDischargeRetention(System.currentTimeMillis());

        // Initialize default privacy masking = true on first v3 launch without breaking PatientStore contract
        if (!prefs.contains("v3_mask_initialized")) {
            store.savePreferences(store.getThemeAccentId(), true);
            prefs.edit().putBoolean("v3_mask_initialized", true).apply();
        }
        AiMedicalClient.setMaskPhoneAndIdEnabled(store.getMaskPhoneAndId());
        ApiConfig initApi = getApiConfig();
        AppCoordinator.applyBatchChatConfig(initApi);

        ThemePalette.Accent savedAccent = ThemePalette.Accent.fromId(store.getThemeAccentId());
        theme = new UiTheme(this, savedAccent);
        bleController = new BleHidController(this);
        bleController.setHardwareStatusListener((usb, num, lcdName, toastMsg) -> {
            if (toastMsg != null && !toastMsg.isEmpty()) toast(toastMsg);
            onBleSessionChanged(bleSession.getSnapshot());
        });
        bleSession.addListener(this);

        // Restore active patient from WorkSessionState or first admitted patient
        activePatientId = workSession.getActivePatientId();
        if (getActivePatient() == null && !store.patients.isEmpty()) {
            activePatientId = store.patients.get(0).id;
            workSession.setActivePatientId(activePatientId);
        }
        if (!store.templates.isEmpty()) {
            activeTemplateId = store.templates.get(0).id;
        }

        buildShell();
        PatientStore.Patient initialPatient = getActivePatient();
        if (!prefs.contains("v3_legacy_draft_migrated")) {
            String legacyDraft = store.getDraftBody();
            if (initialPatient != null
                    && (initialPatient.draftText == null || initialPatient.draftText.isEmpty())
                    && legacyDraft != null && !legacyDraft.isEmpty()) {
                initialPatient.draftText = legacyDraft;
                store.save();
            }
            prefs.edit().putBoolean("v3_legacy_draft_migrated", true).apply();
        }
        docTab.onActivePatientChanged(initialPatient);
        repo.setOnStateChangedListener(() -> runOnUi(() -> {
            if (libraryTab != null) libraryTab.refresh();
        }));
        repo.preloadAsync(false);
        switchTab(TAB_HOME);
        refreshAllTabs();

        // Background cleanup of expired temporary camera photos
        new Thread(() -> PhotoCaptureHelper.cleanupOldPhotos(getApplicationContext(), 24L * 60L * 60L * 1000L),
                "PhotoCacheCleanup").start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (prefs != null) {
            AppCoordinator.applyBatchChatConfig(getApiConfig());
        }
        if (store != null) {
            store.refreshDischargeRetention(System.currentTimeMillis());
            refreshAllTabs();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (store != null && docTab != null) {
            PatientStore.Patient active = getActivePatient();
            if (active != null) {
                docTab.flushActiveBodyToPatient(active);
                store.save();
            }
            workSession.setDraftText(docTab.getCurrentBodyText());
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bleSession.removeListener(this);
        if (docTab != null) {
            docTab.onActivityDestroyed();
        }
        if (repo != null) {
            repo.setOnStateChangedListener(null);
        }
        if (isFinishing() && bleController != null) {
            bleController.disconnect();
        }
    }

    private void buildShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiTheme.COLOR_CANVAS);

        FrameLayout content = new FrameLayout(this);
        content.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        homeTab = new HomeTabView(this, this);
        docTab = new DocTabView(this, this);
        libraryTab = new LibraryTabView(this, this);
        settingsTab = new SettingsTabView(this, this);

        tabPages[TAB_HOME] = homeTab.getView();
        tabPages[TAB_DOC] = docTab.getView();
        tabPages[TAB_LIBRARY] = libraryTab.getView();
        tabPages[TAB_SETTINGS] = settingsTab.getView();

        for (View page : tabPages) {
            content.addView(page, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        root.addView(content);

        // Bottom 4-Tab Navigation Bar
        root.addView(theme.makeDivider());
        LinearLayout navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(UiTheme.COLOR_CARD);
        navBar.setPadding(0, theme.dp(8), 0, theme.dp(8));

        String[] labels = {"首页", "文书", "资料库", "设置"};
        for (int i = 0; i < 4; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            item.setOnClickListener(v -> switchTab(tabIdx));

            ImageView iv = UiIcons.makeIconView(this, navGlyphs[i], 20, UiTheme.COLOR_TEXT_MUTED);
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(theme.dp(20), theme.dp(20));
            iLp.gravity = Gravity.CENTER_HORIZONTAL;
            iLp.bottomMargin = theme.dp(3);
            iv.setLayoutParams(iLp);
            navIcons[i] = iv;
            item.addView(iv);

            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tv.setTextColor(UiTheme.COLOR_TEXT_MUTED);
            tv.setGravity(Gravity.CENTER);
            tv.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            tv.setSingleLine(true);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.gravity = Gravity.CENTER_HORIZONTAL;
            tv.setLayoutParams(tLp);
            navLabels[i] = tv;
            item.addView(tv);

            navBar.addView(item);
        }
        root.addView(navBar);
        setContentView(root);
    }

    private void updateBottomNavStyle() {
        String lang = getAppLanguage();
        String[] labels = {
                UiI18n.t(lang, "tab_home"),
                UiI18n.pick(lang, "文书", "Notes"),
                UiI18n.t(lang, "tab_library"),
                UiI18n.t(lang, "tab_settings")
        };
        for (int i = 0; i < 4; i++) {
            boolean active = (i == currentTab);
            int color = active ? theme.accentColor() : UiTheme.COLOR_TEXT_MUTED;
            navIcons[i].setImageDrawable(UiIcons.create(this, navGlyphs[i], 20, color));
            navLabels[i].setText(labels[i]);
            navLabels[i].setTextColor(color);
            navLabels[i].setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    // ==================== AppCoordinator Implementation ====================

    @Override public Activity getActivity() { return this; }
    @Override public PatientStore getStore() { return store; }
    @Override public OfflineDataRepo getRepo() { return repo; }
    @Override public SharedPreferences getPrefs() { return prefs; }
    @Override public UiTheme getUiTheme() { return theme; }
    @Override public BleHidController getBle() { return bleController; }
    @Override public BleSessionManager getBleSession() { return bleSession; }
    @Override public WorkSessionState getSession() { return workSession; }

    private PatientStore.Patient findPatientById(String id) {
        if (id == null || id.isEmpty()) return null;
        for (PatientStore.Patient p : store.patients) {
            if (id.equals(p.id)) return p;
        }
        return null;
    }

    @Override
    public PatientStore.Patient getActivePatient() {
        PatientStore.Patient found = findPatientById(activePatientId);
        if (found != null) return found;
        return store.patients.isEmpty() ? null : store.patients.get(0);
    }

    @Override
    public void setActivePatientById(String patientId) {
        if (patientId == null || patientId.trim().isEmpty()) return;
        String nextId = patientId.trim();
        if (nextId.equals(activePatientId)) return;

        PatientStore.Patient previous = findPatientById(activePatientId);
        if (previous != null && docTab != null) {
            docTab.flushActiveBodyToPatient(previous);
            store.save();
        }

        activePatientId = nextId;
        workSession.clearPatientDraft();
        workSession.setActivePatientId(activePatientId);
        if (docTab != null) {
            docTab.onActivePatientChanged(getActivePatient());
        }
    }

    @Override
    public PatientStore.CustomTemplate getActiveTemplate() {
        for (PatientStore.CustomTemplate t : store.templates) {
            if (t.id.equals(activeTemplateId)) return t;
        }
        return store.templates.isEmpty() ? null : store.templates.get(0);
    }

    @Override
    public void setActiveTemplateById(String templateId) {
        if (templateId != null && !templateId.trim().isEmpty()) {
            activeTemplateId = templateId.trim();
        }
    }

    @Override
    public ApiConfig getApiConfig() {
        String presetId = prefs.getString("ai_preset_id", ApiProviderPreset.ID_DEEPSEEK);
        ApiProviderPreset preset = ApiProviderPreset.findByIdOrDefault(presetId);
        String pKey = preset.id;
        String perVendorKeyPref = "ai_api_key_" + pKey;
        if (!prefs.getBoolean("v05_api_key_migrated", false)) {
            String legacyKey = prefs.getString("ai_api_key", "");
            SharedPreferences.Editor ed = prefs.edit().putBoolean("v05_api_key_migrated", true);
            if (!prefs.contains(perVendorKeyPref) && legacyKey != null && !legacyKey.trim().isEmpty()) {
                ed.putString(perVendorKeyPref, legacyKey.trim());
            }
            ed.apply();
        }
        boolean overrideEnabled = preset.doesRequireCustomEndpoint()
                || prefs.getBoolean("ai_override_enabled_" + pKey, false);
        String overrideBase = prefs.getString("ai_override_base_" + pKey, "");
        String overrideChat = prefs.getString("ai_override_chat_" + pKey, "");
        String overrideAsr = prefs.getString("ai_override_asr_" + pKey, "");
        String overrideOcr = prefs.getString("ai_override_ocr_" + pKey, "");
        String apiKey = prefs.getString(perVendorKeyPref, "");
        return new ApiConfig(preset, overrideBase, overrideChat, overrideAsr, overrideOcr, apiKey, overrideEnabled);
    }

    @Override
    public void saveApiConfig(ApiConfig config) {
        if (config == null) return;
        String pKey = config.preset.id;
        boolean effectiveOverride = config.preset.doesRequireCustomEndpoint() || config.customOverrideEnabled;
        prefs.edit()
                .putBoolean("v05_api_key_migrated", true)
                .putString("ai_preset_id", pKey)
                .putBoolean("ai_custom_override_enabled", effectiveOverride)
                .putBoolean("ai_override_enabled_" + pKey, effectiveOverride)
                .putString("ai_override_base_" + pKey, config.overrideBaseUrl)
                .putString("ai_override_chat_" + pKey, config.overrideChatModel)
                .putString("ai_override_asr_" + pKey, config.overrideAsrModel)
                .putString("ai_override_ocr_" + pKey, config.overrideOcrModel)
                .putString("ai_base_url", config.baseUrl)
                .putString("ai_chat_model", config.chatModel)
                .putString("ai_asr_model", config.asrModel)
                .putString("ai_ocr_model", config.ocrModel)
                .putString("ai_api_key_" + pKey, config.apiKey)
                .apply();
        AppCoordinator.applyBatchChatConfig(config);
    }

    @Override
    public void switchTab(int tabIndex) {
        if (tabIndex < 0 || tabIndex >= 4) return;
        currentTab = tabIndex;
        for (int i = 0; i < 4; i++) {
            tabPages[i].setVisibility(i == tabIndex ? View.VISIBLE : View.GONE);
        }
        updateBottomNavStyle();
        if (tabIndex == TAB_HOME) homeTab.refresh();
        else if (tabIndex == TAB_DOC) docTab.refresh();
        else if (tabIndex == TAB_LIBRARY) {
            if (repo != null && repo.hasIdleDatasets()) {
                repo.preloadAsync(false);
            }
            libraryTab.refresh();
        }
        else if (tabIndex == TAB_SETTINGS) settingsTab.refresh();
    }

    @Override
    public void switchLibrarySection(int sectionIndex) {
        if (libraryTab != null) libraryTab.setSection(sectionIndex);
    }

    @Override
    public void openAdmissionModal() {
        new AdmissionModal(this, this).show();
    }

    @Override
    public void openRecorderModal(String targetLabel, RecorderResultCallback callback) {
        String initialDocType = docTab != null ? docTab.getActiveDocTypeId() : "admission_record";
        openRecorderModal(targetLabel, initialDocType, callback);
    }

    @Override
    public void openRecorderModal(String targetLabel, String initialDocTypeId, RecorderResultCallback callback) {
        new RecorderModal(this, this, targetLabel, initialDocTypeId, callback).show();
    }

    @Override
    public void openBatchRoundModal() {
        List<PatientStore.Patient> active = store.getByStatus(false);
        if (active == null || active.isEmpty()) {
            String lang = getAppLanguage();
            toast(UiI18n.pick(lang,
                    "当前暂无在院患者，请先「新入院建档」后再启动统一查房录音",
                    "No active inpatients yet. Admit a patient before starting batch ward rounds."));
            return;
        }
        new BatchRoundModal(this, this).show();
    }

    @Override
    public void navigateToPatientDocType(String patientId, String docTypeId) {
        navigateToPatientDocType(patientId, docTypeId, false);
    }

    @Override
    public void navigateToPatientDocType(String patientId, String docTypeId, boolean fromHistoricalPending) {
        if (patientId != null && !patientId.trim().isEmpty()) {
            setActivePatientById(patientId);
        }
        if (docTab != null && docTypeId != null && !docTypeId.trim().isEmpty()) {
            docTab.selectCourseDocType(docTypeId, fromHistoricalPending);
        }
        switchTab(TAB_DOC);
        refreshAllTabs();
    }

    @Override
    public void applyThemeAccent(ThemePalette.Accent accent) {
        theme.setAccent(accent);
        store.savePreferences(accent.id, store.getMaskPhoneAndId());
        updateBottomNavStyle();
        refreshAllTabs();
        String lang = getAppLanguage();
        toast(UiI18n.pick(lang, "已切换主题色：", "Theme color: ") + UiI18n.accentDisplayName(accent, lang));
    }

    @Override
    public String getAppIconStyle() {
        String saved = prefs != null ? prefs.getString(PREF_APP_ICON_STYLE, ICON_STYLE_FORMAL) : ICON_STYLE_FORMAL;
        return ICON_STYLE_MAID.equals(saved) ? ICON_STYLE_MAID : ICON_STYLE_FORMAL;
    }

    @Override
    public void applyAppIconStyle(String iconStyle) {
        String target = ICON_STYLE_MAID.equals(iconStyle) ? ICON_STYLE_MAID : ICON_STYLE_FORMAL;
        String current = getAppIconStyle();
        prefs.edit().putString(PREF_APP_ICON_STYLE, target).apply();
        PackageManager pm = getPackageManager();
        ComponentName enableComp = new ComponentName(this,
                ICON_STYLE_MAID.equals(target) ? ALIAS_MAID : ALIAS_FORMAL);
        ComponentName disableComp = new ComponentName(this,
                ICON_STYLE_MAID.equals(target) ? ALIAS_FORMAL : ALIAS_MAID);
        // Always ENABLE target alias first (with DONT_KILL_APP), then DISABLE the previous alias.
        pm.setComponentEnabledSetting(
                enableComp,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP);
        pm.setComponentEnabledSetting(
                disableComp,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
        if (settingsTab != null) {
            settingsTab.refresh();
        }
        if (!target.equals(current)) {
            String lang = getAppLanguage();
            toast(UiI18n.pick(lang,
                    "桌面图标已切换，返回桌面数秒后生效",
                    "Launcher icon updated. Return to home screen to apply."));
        }
    }

    @Override
    public String getAppLanguage() {
        String saved = prefs != null ? prefs.getString(PREF_APP_LANGUAGE, UiI18n.LANG_ZH) : UiI18n.LANG_ZH;
        return UiI18n.normalizeLang(saved);
    }

    @Override
    public void setAppLanguage(String lang) {
        String target = UiI18n.normalizeLang(lang);
        String current = getAppLanguage();
        prefs.edit().putString(PREF_APP_LANGUAGE, target).apply();
        updateBottomNavStyle();
        refreshAllTabs();
        if (!target.equals(current)) {
            toast(UiI18n.t(target, UiI18n.isEn(target) ? "language_switched_to_en" : "language_switched_to_zh"));
        }
    }

    @Override
    public void setMaskPhoneAndId(boolean enabled) {
        AiMedicalClient.setMaskPhoneAndIdEnabled(enabled);
        store.savePreferences(store.getThemeAccentId(), enabled);
        String lang = getAppLanguage();
        toast(enabled
                ? UiI18n.pick(lang, "已开启手机号与身份证号自动遮蔽", "Auto-masking enabled for phone & ID numbers")
                : UiI18n.pick(lang, "已关闭手机号与身份证号遮蔽", "Auto-masking disabled for phone & ID numbers"));
    }

    @Override
    public void insertTextIntoDocBody(String text, boolean append) {
        if (append) docTab.appendBodyText(text);
        else docTab.setBodyText(text);
    }

    @Override
    public void insertNoteIntoDocNotes(String text) {
        docTab.appendNotesText(text);
    }

    @Override
    public void bindDocInWorkbench(PatientStore.DocRecord doc) {
        if (docTab != null) docTab.loadArchivedDoc(doc);
    }

    @Override
    public void loadDocIntoWorkbench(PatientStore.DocRecord doc) {
        bindDocInWorkbench(doc);
        switchTab(TAB_DOC);
    }

    @Override
    public void startCourseContinuation(String docType) {
        docTab.selectCourseDocType(docType);
        switchTab(TAB_DOC);
    }

    @Override
    public void reloadCourseDocTypeFromStore(String docType) {
        if (docTab != null) docTab.reloadCourseDocTypeFromStore(docType);
        switchTab(TAB_DOC);
    }

    @Override
    public void refreshAllTabs() {
        if (homeTab != null) homeTab.refresh();
        if (docTab != null) docTab.refresh();
        if (libraryTab != null) libraryTab.refresh();
        if (settingsTab != null) settingsTab.refresh();
    }

    @Override
    public void toast(String message) {
        runOnUi(() -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }

    @Override
    public void runOnUi(Runnable action) {
        if (action == null || isFinishing() || isDestroyed()) return;
        Runnable safe = () -> {
            if (isFinishing() || isDestroyed()) return;
            action.run();
        };
        if (Looper.myLooper() == Looper.getMainLooper()) safe.run();
        else mainHandler.post(safe);
    }

    // ==================== Yellow Guard + ESP32 Countdown Send ====================

    @Override
    public void sendTextWithYellowGuard(String text, boolean isSection, Runnable onConfirmedCleanTextApplied) {
        String lang = getAppLanguage();
        if (!bleController.isConnected()) {
            switchTab(TAB_SETTINGS);
            toast(UiI18n.pick(lang,
                    "请先在设置中连接 MedPulse-HID 蓝牙打字机",
                    "Connect your MedPulse-HID Bluetooth typer in Settings first"));
            return;
        }
        if (text == null || text.trim().isEmpty()) {
            toast(UiI18n.pick(lang, "待发送内容为空", "Nothing to send"));
            return;
        }
        YellowMarkEngine.TypingGuardResult guard = YellowMarkEngine.checkBeforeTyping(text);
        String sanitizedCleanText = TypingTextSanitizer.sanitizeForTyping(guard.cleanText);
        if (!guard.canSendDirectly) {
            StringBuilder msg = new StringBuilder();
            msg.append(UiI18n.pick(lang,
                    "检测到 " + guard.pendingCount + " 处未确认标黄待核内容：\n\n",
                    "Found " + guard.pendingCount + " unverified yellow marker(s):\n\n"));
            for (int i = 0; i < guard.pendingSnippets.size(); i++) {
                msg.append(i + 1).append(". ").append(guard.pendingSnippets.get(i)).append("\n");
            }
            msg.append(UiI18n.pick(lang,
                    "\n建议先核对后再打字，或选择确认去标记后直接发送。",
                    "\nReview before typing, or confirm and strip markers to send now."));
            new AlertDialog.Builder(this)
                    .setTitle(UiI18n.pick(lang, "发送前标黄待核拦截", "Pre-Typing Verification Guard"))
                    .setMessage(msg.toString())
                    .setNegativeButton(UiI18n.pick(lang, "返回核对", "Return to Review"), (d, w) -> docTab.switchToReviewMode())
                    .setPositiveButton(UiI18n.t(lang, "confirm_and_type"), (d, w) -> {
                        if (onConfirmedCleanTextApplied != null) onConfirmedCleanTextApplied.run();
                        dispatchWithOptionalCountdown(sanitizedCleanText);
                    })
                    .show();
        } else {
            dispatchWithOptionalCountdown(sanitizedCleanText);
        }
    }

    private void dispatchWithOptionalCountdown(String cleanText) {
        if (!docTab.isDelay3sEnabled()) {
            bleController.startSendText(cleanText, this);
            return;
        }
        String lang = getAppLanguage();
        countdownActive = true;
        docTab.setCountdownLabel(UiI18n.pick(lang, "3 秒后开始打字 · 点击取消", "Typing in 3s · Tap to cancel"));
        toast(UiI18n.pick(lang, "3 秒后开始打字，请将光标置于电脑输入框", "Typing starts in 3s. Place cursor in target PC input box."));
        mainHandler.postDelayed(() -> {
            if (countdownActive) docTab.setCountdownLabel(UiI18n.pick(lang, "2 秒后开始打字 · 点击取消", "Typing in 2s · Tap to cancel"));
        }, 1000);
        mainHandler.postDelayed(() -> {
            if (countdownActive) docTab.setCountdownLabel(UiI18n.pick(lang, "1 秒后开始打字 · 点击取消", "Typing in 1s · Tap to cancel"));
        }, 2000);
        mainHandler.postDelayed(() -> {
            if (!countdownActive) return;
            countdownActive = false;
            docTab.setCountdownLabel(null);
            bleController.startSendText(cleanText, this);
        }, 3000);
    }

    @Override
    public void onBleSessionChanged(BleSessionManager.SessionSnapshot snapshot) {
        runOnUi(() -> {
            if (snapshot.stopRequested) countdownActive = false;
            if (homeTab != null) homeTab.refreshBleSnapshot(snapshot);
            if (docTab != null) docTab.refreshBleSnapshot(snapshot);
            if (settingsTab != null) settingsTab.refreshBleSnapshot(snapshot);
        });
    }

    // ==================== HD Photo Capture / Gallery OCR ====================

    @Override
    public void launchCameraOcr(String ocrType, PhotoOcrCallback callback) {
        launchCameraInternal(ocrType, callback, REQ_CAMERA_OCR);
    }

    @Override
    public void launchGalleryOcr(String ocrType, PhotoOcrCallback callback) {
        pendingOcrType = ocrType;
        pendingPhotoCallback = callback;
        Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
        pick.setType("image/*");
        startActivityForResult(Intent.createChooser(pick,
                UiI18n.pick(getAppLanguage(), "选择报告图片", "Select Report Image")), REQ_GALLERY_OCR);
    }

    @Override
    public void launchTemplateCameraExtract(PhotoOcrCallback callback) {
        launchCameraInternal("模板提取", callback, REQ_CAMERA_TPL);
    }

    @Override
    public void launchTemplateGalleryExtract(PhotoOcrCallback callback) {
        pendingOcrType = "模板提取";
        pendingPhotoCallback = callback;
        Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
        pick.setType("image/*");
        startActivityForResult(Intent.createChooser(pick,
                UiI18n.pick(getAppLanguage(), "选择模板图片", "Select Template Image")), REQ_GALLERY_TPL);
    }

    private void launchCameraInternal(String ocrType, PhotoOcrCallback callback, int reqCode) {
        try {
            PhotoCaptureHelper.CaptureRequest req = PhotoCaptureHelper.createCameraCaptureRequest(this);
            pendingCameraFile = req.photoFile;
            pendingOcrType = ocrType;
            pendingPhotoCallback = callback;
            workSession.addPendingPhotoPath(req.photoFile.getAbsolutePath());
            startActivityForResult(req.intent, reqCode);
        } catch (Exception e) {
            if (callback != null) {
                callback.onOcrError(UiI18n.pick(getAppLanguage(),
                        "无法启动高清拍照：", "Unable to launch camera: ") + e.getMessage());
            }
        }
    }

    // ==================== SAF Local JSON Backup Export & Import ====================

    @Override
    public void launchBackupExport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "clinical-backup-" + PatientStore.todayIsoDate() + ".json");
        startActivityForResult(intent, REQ_EXPORT_BACKUP);
    }

    @Override
    public void launchBackupImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, REQ_IMPORT_BACKUP);
    }

    // ==================== Permissions & Activity Results ====================

    @Override
    public void requestRecordAudioPermission(Runnable onGranted) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            onGranted.run();
            return;
        }
        pendingAudioPermAction = onGranted;
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_RECORD_AUDIO);
    }

    @Override
    public void requestBlePermissions(Runnable onGranted) {
        List<String> needed = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)
                needed.add(Manifest.permission.BLUETOOTH_SCAN);
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                needed.add(Manifest.permission.BLUETOOTH_CONNECT);
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (needed.isEmpty()) {
            onGranted.run();
            return;
        }
        pendingBlePermAction = onGranted;
        requestPermissions(needed.toArray(new String[0]), REQ_BLE_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        boolean granted = grantResults.length > 0;
        for (int r : grantResults) if (r != PackageManager.PERMISSION_GRANTED) granted = false;
        String lang = getAppLanguage();
        if (requestCode == REQ_BLE_PERMS) {
            Runnable action = pendingBlePermAction;
            pendingBlePermAction = null;
            if (granted && action != null) action.run();
            else toast(UiI18n.pick(lang,
                    "需要蓝牙权限才能连接 MedPulse-HID 硬件打字机",
                    "Bluetooth permission is required to connect MedPulse-HID typer"));
        } else if (requestCode == REQ_RECORD_AUDIO) {
            Runnable action = pendingAudioPermAction;
            pendingAudioPermAction = null;
            if (granted && action != null) action.run();
            else toast(UiI18n.pick(lang,
                    "需要麦克风权限才能进行本机录音",
                    "Microphone permission is required for local recording"));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK) {
            if (requestCode == REQ_CAMERA_OCR || requestCode == REQ_CAMERA_TPL) {
                PhotoCaptureHelper.cleanupTempFile(pendingCameraFile);
                pendingCameraFile = null;
            }
            return;
        }

        if (requestCode == REQ_CAMERA_OCR || requestCode == REQ_CAMERA_TPL) {
            File photoFile = pendingCameraFile;
            pendingCameraFile = null;
            boolean isTemplate = (requestCode == REQ_CAMERA_TPL);
            PhotoOcrCallback cb = pendingPhotoCallback;
            String ocrType = pendingOcrType;
            String lang = getAppLanguage();
            toast(UiI18n.pick(lang, "正在处理高清图像并识别...", "Processing HD photo for OCR..."));
            new Thread(() -> {
                try {
                    byte[] jpeg = PhotoCaptureHelper.encodePhotoForOcr(photoFile);
                    dispatchOcrBytes(jpeg, ocrType, isTemplate, cb);
                } catch (Exception e) {
                    runOnUi(() -> {
                        if (cb != null) {
                            cb.onOcrError(UiI18n.pick(getAppLanguage(),
                                    "图像处理失败：", "Image processing failed: ") + e.getMessage());
                        }
                    });
                } finally {
                    PhotoCaptureHelper.cleanupTempFile(photoFile);
                }
            }, "PhotoOcrEncode").start();
        } else if ((requestCode == REQ_GALLERY_OCR || requestCode == REQ_GALLERY_TPL) && data != null) {
            Uri uri = data.getData();
            if (uri == null) return;
            boolean isTemplate = (requestCode == REQ_GALLERY_TPL);
            PhotoOcrCallback cb = pendingPhotoCallback;
            String ocrType = pendingOcrType;
            String lang = getAppLanguage();
            toast(UiI18n.pick(lang, "正在处理相册原图并识别...", "Processing gallery image for OCR..."));
            new Thread(() -> {
                try {
                    byte[] jpeg = PhotoCaptureHelper.encodeUriForOcr(this, uri);
                    dispatchOcrBytes(jpeg, ocrType, isTemplate, cb);
                } catch (Exception e) {
                    runOnUi(() -> {
                        if (cb != null) {
                            cb.onOcrError(UiI18n.pick(getAppLanguage(),
                                    "相册图片解析失败：", "Gallery image failed: ") + e.getMessage());
                        }
                    });
                }
            }, "GalleryOcrEncode").start();
        } else if (requestCode == REQ_EXPORT_BACKUP && data != null && data.getData() != null) {
            exportBackupToUri(data.getData());
        } else if (requestCode == REQ_IMPORT_BACKUP && data != null && data.getData() != null) {
            importBackupFromUri(data.getData());
        }
    }

    private void dispatchOcrBytes(byte[] jpeg, String ocrType, boolean isTemplate, PhotoOcrCallback cb) {
        ApiConfig api = getApiConfig();
        AiMedicalClient.OcrCallback wrapper = new AiMedicalClient.OcrCallback() {
            @Override public void onSuccess(String extractedText) {
                runOnUi(() -> { if (cb != null) cb.onOcrSuccess(extractedText); });
            }
            @Override public void onError(String message) {
                runOnUi(() -> { if (cb != null) cb.onOcrError(message); });
            }
        };
        if (isTemplate) {
            AiMedicalClient.extractTemplateFromImage(api.preset, api.baseUrl, api.ocrModel, api.chatModel,
                    api.apiKey, jpeg, wrapper);
        } else {
            AiMedicalClient.recognizeImageOcr(api.preset, api.baseUrl, api.ocrModel, api.apiKey,
                    ocrType, jpeg, wrapper);
        }
    }

    private void exportBackupToUri(Uri uri) {
        String lang = getAppLanguage();
        try {
            String json = store.exportBackupJson(System.currentTimeMillis());
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new IllegalStateException(UiI18n.pick(lang, "无法写入目标文件", "Unable to write target file"));
                os.write(json.getBytes(StandardCharsets.UTF_8));
                os.flush();
            }
            toast(UiI18n.pick(lang, "本地 JSON 备份导出完成", "Local JSON backup exported"));
        } catch (Exception e) {
            toast(UiI18n.pick(lang, "导出失败：", "Export failed: ") + e.getMessage());
        }
    }

    private void importBackupFromUri(Uri uri) {
        String lang = getAppLanguage();
        StringBuilder sb = new StringBuilder();
        try (InputStream is = getContentResolver().openInputStream(uri);
             BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
        } catch (Exception e) {
            toast(UiI18n.pick(lang, "读取备份文件失败：", "Failed to read backup file: ") + e.getMessage());
            return;
        }
        String json = sb.toString();
        new AlertDialog.Builder(this)
                .setTitle(UiI18n.pick(lang, "选择备份导入方式", "Select Backup Import Mode"))
                .setMessage(UiI18n.pick(lang,
                        "合并导入会按记录 ID 去重并保留较新版本；覆盖导入会用备份内容替换当前本地数据。",
                        "Merge deduplicates by record ID and keeps newer entries; Replace overwrites current local data."))
                .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                .setNeutralButton(UiI18n.pick(lang, "覆盖导入", "Replace"), (d, w) -> performImport(json, ImportMode.REPLACE))
                .setPositiveButton(UiI18n.pick(lang, "合并导入", "Merge"), (d, w) -> performImport(json, ImportMode.MERGE))
                .show();
    }

    private void performImport(String json, ImportMode mode) {
        try {
            LocalBackupCodec.ImportResult res = store.importBackupJson(json, mode, System.currentTimeMillis());
            theme.setAccent(ThemePalette.Accent.fromId(store.getThemeAccentId()));
            AiMedicalClient.setMaskPhoneAndIdEnabled(store.getMaskPhoneAndId());
            ApiConfig initApi = getApiConfig();
            AppCoordinator.applyBatchChatConfig(initApi);
            activePatientId = store.patients.isEmpty() ? "" : store.patients.get(0).id;
            workSession.clearPatientDraft();
            workSession.setActivePatientId(activePatientId);
            if (docTab != null) {
                docTab.onActivePatientChanged(getActivePatient());
            }
            updateBottomNavStyle();
            refreshAllTabs();
            toast(UiI18n.pick(getAppLanguage(),
                    "导入完成：新增 " + res.addedPatients + " 位患者，更新 " + res.updatedPatients + " 位",
                    "Import complete: " + res.addedPatients + " added, " + res.updatedPatients + " updated"));
        } catch (Exception e) {
            toast(UiI18n.pick(getAppLanguage(),
                    "导入失败（本地数据未被改动）：",
                    "Import failed (local data unchanged): ") + e.getMessage());
        }
    }
}
