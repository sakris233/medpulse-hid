package com.bletyper.app.ui;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.PatientStore;
import com.bletyper.app.ai.DiarizedSegment;
import com.bletyper.app.ai.MedicalPromptBuilder;
import com.bletyper.app.ble.BleSessionManager;
import com.bletyper.app.ble.WorkSessionState;
import com.bletyper.app.model.ClinicalDocCatalog;
import com.bletyper.app.model.ClinicalDocCatalog.ClinicalDocumentSpec;
import com.bletyper.app.model.ClinicalReminderEngine;
import com.bletyper.app.model.ClinicalReminderEngine.PatientFilter;
import com.bletyper.app.model.ClinicalReminderEngine.SortOrder;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.PatientReminderSummary;
import com.bletyper.app.model.RecordTimeValidator;
import com.bletyper.app.model.YellowMarkEngine;
import com.bletyper.app.store.DischargePurgePolicy;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Tab 2: Clinical Document Workspace (v0.7).
 * Integrates 20 bilingual standard templates across 5 clinical categories, collapsible QC redline
 * checklist, skeleton loader, batch ward rounds entry, catalog-driven bilingual generation,
 * mixed zh/en YellowMarkEngine in-place confirm/edit, and guarded HIS/ESP32 typing.
 */
public final class DocTabView {

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;

    private final LinearLayout rootView;

    // Sticky 1-line patient switcher bar
    private TextView tvStickyPatient;
    private LinearLayout stickyPendingBox;
    private TextView tvStickyRedBadge;
    private TextView tvStickyYellowBadge;
    private TextView btnPrevBed;
    private TextView btnNextBed;
    private TextView btnStickySwitch;

    // Patient context card
    private TextView tvPatientTitle;
    private TextView tvPatientSub;
    private Button btnEdit;
    private Button btnDischarge;
    private TextView tvCourseHint;
    private LinearLayout courseChipRow;
    private TextView tvConfirmedEntryLabel;
    private TextView tvConfirmedEntryMeta;

    // Record Time & Backfill Control Card
    private TextView tvRecordTimeTitle;
    private TextView tvRecordTimeValue;
    private TextView btnRecordTimeCustom;
    private LinearLayout recordTimePresetsRow;
    private CheckBox cbBackfill;
    private LinearLayout recordTimeAlertsBox;

    // Materials & Generate Card
    private TextView tvMaterialsTitle;
    private TextView tvActiveTemplate;
    private TextView tvRecTileTitle;
    private TextView tvRecTileSub;
    private TextView tvOcrTileTitle;
    private TextView tvOcrTileSub;
    private Button btnBatchRoundsEntry;
    private LinearLayout diarizedListBox;
    private LinearLayout ocrListBox;
    private LinearLayout ocrTypeRow;
    private LinearLayout genModeRow;
    private EditText etNotes;
    private Button btnGenerate;
    private TextView tvManualWrite;

    // Collapsible QC Redline Checklist Card
    private LinearLayout qcCard;
    private TextView tvQcTitle;
    private TextView tvQcBadge;
    private TextView tvQcSummary;
    private ImageView ivQcChevron;
    private LinearLayout qcBodyBox;
    private Button btnLoadSkeleton;
    private boolean qcExpanded = false;

    // Yellow Proofread & Editor Card
    private LinearLayout yellowReviewCard;
    private TextView tvReviewCardTitle;
    private TextView tvPendingCountBadge;
    private Button btnFullscreenProofread;
    private Button btnConfirmAll;
    private TextView tabReviewMode;
    private TextView tabSourceMode;
    private MaxHeightScrollView reviewScrollBox;
    private TextView tvReviewBody;
    private EditText etSourceBody;
    private LinearLayout toolsRow;

    // Sticky bottom ESP32 send bar
    private TextView tvSendMeta;
    private TextView tvDelayToggle;
    private TextView tvByteCounter;
    private ProgressBar progressBar;
    private Button btnHisSection;
    private Button btnSendEsp32;
    private HisSectionModal activeHisModal;

    /** Canonical catalog ID (e.g. "admission_record") or custom template name. */
    private String activeDocType = "admission_record";
    private String activeOcrType = "数值检验单";
    private String activeGenMode = "要点成文";
    private boolean reviewMode = true;
    private boolean delay3sEnabled = true;
    private boolean aiBusy = false;
    private boolean syncingText = false;
    private boolean syncingRecordTimeUi = false;
    private boolean editorForceExpanded = false;
    private String editingDocId = null;
    private String countdownLabel = null;
    private long selectedRecordTimeMillis = 0L;
    private boolean backfillChecked = false;
    private boolean enteredFromHistoricalPending = false;
    private PatientReminderSummary activePatientSummary = null;

    public DocTabView(Context context, AppCoordinator coordinator) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
        this.rootView = buildView();
    }

    public View getView() {
        return rootView;
    }

    public String getActiveDocTypeId() {
        ClinicalDocumentSpec spec = ClinicalDocCatalog.resolve(activeDocType);
        return spec != null ? spec.id : activeDocType;
    }

    public boolean isDelay3sEnabled() {
        return delay3sEnabled;
    }

    public String getCurrentBodyText() {
        return etSourceBody != null ? etSourceBody.getText().toString() : "";
    }

    public void onActivityDestroyed() {
        if (activeHisModal != null) {
            activeHisModal.dismiss();
            activeHisModal = null;
        }
    }

    public void onActivePatientChanged(PatientStore.Patient p) {
        enteredFromHistoricalPending = false;
        if (etNotes != null && etNotes.length() > 0) {
            syncingText = true;
            etNotes.setText("");
            syncingText = false;
        }
        loadActiveCourseContent(p);
    }

    private long getEffectiveRecordTimeMillis() {
        return selectedRecordTimeMillis > 0L ? selectedRecordTimeMillis : System.currentTimeMillis();
    }

    private void persistDraftRecordMeta(PatientStore.Patient p, String canonical) {
        if (p == null || canonical == null || canonical.isEmpty()) return;
        p.setDraftRecordTime(canonical, selectedRecordTimeMillis);
        p.setDraftBackfill(canonical, backfillChecked);
    }

    private void migrateLegacyDraftIfNeeded(PatientStore.Patient p, boolean persist) {
        if (p == null) return;
        boolean changed = AppCoordinator.consolidateCatalogDraftAliases(p);
        if (changed && persist) {
            coordinator.getStore().save();
        }
    }

    private String readDraftForDocType(PatientStore.Patient p, String docTypeIdOrName) {
        return AppCoordinator.readCanonicalDraft(p, docTypeIdOrName);
    }

    private void clearDraftKeysForDocType(PatientStore.Patient p, String docTypeIdOrName) {
        AppCoordinator.clearCanonicalDraftKeys(p, docTypeIdOrName);
    }

    private void loadActiveCourseContent(PatientStore.Patient p) {
        editingDocId = null;
        editorForceExpanded = false;
        String canonical = ClinicalDocCatalog.resolveDocTypeId(activeDocType);
        if (canonical.isEmpty()) {
            canonical = "admission_record";
        }
        activeDocType = canonical;

        migrateLegacyDraftIfNeeded(p, true);

        String nextText = "";
        selectedRecordTimeMillis = 0L;
        backfillChecked = false;
        if (p != null) {
            long savedDraftTime = p.getDraftRecordTimeMillis(canonical);
            boolean savedDraftBackfill = p.isDraftBackfill(canonical);
            String typeDraft = readDraftForDocType(p, canonical);
            if (!typeDraft.trim().isEmpty()) {
                nextText = typeDraft;
                selectedRecordTimeMillis = savedDraftTime;
                backfillChecked = savedDraftBackfill;
            } else if (p.docs != null) {
                for (PatientStore.DocRecord doc : p.docs) {
                    if (doc != null && docMatchesType(doc.type, canonical)
                            && YellowMarkEngine.hasPending(doc.text)) {
                        editingDocId = doc.id;
                        nextText = doc.text != null ? doc.text : "";
                        selectedRecordTimeMillis = doc.hasExplicitRecordTime()
                                ? doc.getEffectiveRecordTimeMillis() : savedDraftTime;
                        backfillChecked = doc.isBackfill() || savedDraftBackfill;
                        break;
                    }
                }
                if (editingDocId == null) {
                    selectedRecordTimeMillis = savedDraftTime;
                    backfillChecked = savedDraftBackfill;
                }
            } else {
                selectedRecordTimeMillis = savedDraftTime;
                backfillChecked = savedDraftBackfill;
            }
        }

        syncingText = true;
        if (etSourceBody != null) {
            etSourceBody.setText(nextText);
        }
        syncingText = false;
        coordinator.getSession().setDraftTextClean(nextText);
        reviewMode = YellowMarkEngine.hasPending(nextText) || !nextText.trim().isEmpty();
        renderYellowReview();
        refreshRecordTimeCard();
        updateEditorCardVisibility();
        updateEditorModeUi();
        updateByteCounter();
    }

    public void flushActiveBodyToPatient(PatientStore.Patient p) {
        if (p == null || etSourceBody == null) return;
        migrateLegacyDraftIfNeeded(p, false);
        String canonical = ClinicalDocCatalog.resolveDocTypeId(activeDocType);
        String cur = etSourceBody.getText().toString();
        if (editingDocId != null) {
            for (PatientStore.DocRecord d : p.docs) {
                if (editingDocId.equals(d.id)) {
                    d.text = cur;
                    d.updatedAtMs = System.currentTimeMillis();
                    d.pendingYellowCount = YellowMarkEngine.countPending(cur);
                    if (selectedRecordTimeMillis > 0L) {
                        d.setRecordTime(selectedRecordTimeMillis);
                    }
                    d.setBackfill(backfillChecked);
                    clearDraftKeysForRecordType(p, d.type, canonical);
                    return;
                }
            }
        }
        AppCoordinator.setCanonicalDraft(p, canonical, cur);
        persistDraftRecordMeta(p, canonical);
    }

    private void clearDraftKeysForRecordType(PatientStore.Patient p, String recordType, String activeType) {
        clearDraftKeysForDocType(p, activeType);
        for (String resolvedId : ClinicalDocCatalog.resolveAllDocTypeIds(recordType)) {
            clearDraftKeysForDocType(p, resolvedId);
        }
    }

    public void setBodyText(String text) {
        setBodyText(text, false);
    }

    public void setBodyText(String text, boolean persistImmediately) {
        String safe = text != null ? text : "";
        if (!safe.trim().isEmpty()) {
            editorForceExpanded = true;
        }
        syncingText = true;
        etSourceBody.setText(safe);
        syncingText = false;
        coordinator.getSession().setDraftText(safe);
        saveBodyToActivePatient(safe, persistImmediately);
        renderYellowReview();
        updateEditorCardVisibility();
        updateByteCounter();
    }

    public void appendBodyText(String text) {
        String cur = getCurrentBodyText();
        setBodyText(cur.isEmpty() ? text : (cur + "\n" + text), false);
    }

    public void appendNotesText(String text) {
        String cur = etNotes.getText().toString();
        etNotes.setText(cur.isEmpty() ? text : (cur + "\n" + text));
    }

    public void loadArchivedDoc(PatientStore.DocRecord doc) {
        if (doc == null) return;
        String lang = coordinator.getAppLanguage();
        if (aiBusy) {
            coordinator.toast(UiI18n.pick(lang,
                    "文书正在流式生成，请等待完成后再载入其他文书",
                    "Wait for streaming generation to finish before loading another document"));
            return;
        }
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p != null && (editingDocId == null || !editingDocId.equals(doc.id))) {
            flushActiveBodyToPatient(p);
        }
        activeDocType = resolveDocTypeForDoc(doc.type);
        syncTemplateForDocType(activeDocType);
        editingDocId = doc.id;
        editorForceExpanded = true;
        enteredFromHistoricalPending = false;
        selectedRecordTimeMillis = doc.getEffectiveRecordTimeMillis();
        backfillChecked = doc.isBackfill();
        String docText = doc.text != null ? doc.text : "";
        syncingText = true;
        etSourceBody.setText(docText);
        syncingText = false;
        coordinator.getSession().setDraftTextClean(docText);
        reviewMode = YellowMarkEngine.hasPending(docText);
        renderYellowReview();
        updateEditorCardVisibility();
        updateByteCounter();
        updateEditorModeUi();
        refresh();
    }

    public void switchToReviewMode() {
        reviewMode = true;
        editorForceExpanded = true;
        updateEditorCardVisibility();
        updateEditorModeUi();
    }

    public void setCountdownLabel(String label) {
        this.countdownLabel = label;
        refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
    }

    public void selectCourseDocType(String docType) {
        selectCourseDocType(docType, false);
    }

    public void selectCourseDocType(String docType, boolean fromHistoricalPending) {
        String lang = coordinator.getAppLanguage();
        if (aiBusy) {
            coordinator.toast(UiI18n.pick(lang,
                    "文书正在流式生成，请等待完成后再切换文书类型",
                    "Wait for streaming generation to finish before switching template"));
            return;
        }
        String canonical = ClinicalDocCatalog.resolveDocTypeId(docType);
        if (canonical.isEmpty()) return;

        PatientStore.Patient p = coordinator.getActivePatient();
        if (p != null) {
            flushActiveBodyToPatient(p);
            coordinator.getStore().save();
        }

        editingDocId = null;
        editorForceExpanded = false;
        activeDocType = canonical;
        enteredFromHistoricalPending = fromHistoricalPending;
        syncTemplateForDocType(canonical);
        coordinator.getSession().setGenerationMode(
                "admission_record".equals(canonical)
                        ? MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD
                        : MedicalPromptBuilder.GenerationMode.COURSE_CONTINUATION);

        loadActiveCourseContent(p);
        refresh();
        coordinator.toast(UiI18n.pick(lang, "已切换至「", "Switched to: ")
                + UiI18n.docTitleById(canonical, lang)
                + UiI18n.pick(lang, "」", ""));
    }

    /**
     * Reloads a document type that was just written to PatientStore (for example by batch ward
     * rounds). When the target is already active, the stale editor is replaced directly from the
     * store without flushing it over the fresh draft. Switching from a different document type
     * flushes that old type once before loading the new one.
     */
    public void reloadCourseDocTypeFromStore(String docType) {
        String lang = coordinator.getAppLanguage();
        if (aiBusy) {
            coordinator.toast(UiI18n.pick(lang,
                    "文书正在流式生成，请等待完成后再刷新文书",
                    "Wait for streaming generation to finish before reloading the note"));
            return;
        }
        String canonical = ClinicalDocCatalog.resolveDocTypeId(docType);
        if (canonical.isEmpty()) return;
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p != null) {
            String current = ClinicalDocCatalog.resolveDocTypeId(activeDocType);
            if (!canonical.equals(current)) {
                flushActiveBodyToPatient(p);
                coordinator.getStore().save();
            }
        }
        editingDocId = null;
        editorForceExpanded = false;
        activeDocType = canonical;
        syncTemplateForDocType(canonical);
        coordinator.getSession().setGenerationMode(
                "admission_record".equals(canonical)
                        ? MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD
                        : MedicalPromptBuilder.GenerationMode.COURSE_CONTINUATION);
        loadActiveCourseContent(p);
        refresh();
    }

    private void syncTemplateForDocType(String docType) {
        for (PatientStore.CustomTemplate t : coordinator.getStore().templates) {
            if (docMatchesType(t.name, docType)) {
                coordinator.setActiveTemplateById(t.id);
                return;
            }
        }
    }

    private static String resolveDocTypeForDoc(String rawType) {
        List<String> resolved = ClinicalDocCatalog.resolveAllDocTypeIds(rawType);
        if (!resolved.isEmpty()) return resolved.get(0);
        String direct = ClinicalDocCatalog.resolveDocTypeId(rawType);
        if (!direct.isEmpty()) return direct;
        return "admission_record";
    }

    private static String formatDocRecordTitle(String rawType, String lang) {
        List<String> ids = ClinicalDocCatalog.resolveAllDocTypeIds(rawType);
        if (ids.size() > 1) {
            List<String> titles = new ArrayList<>(ids.size());
            for (String id : ids) {
                titles.add(UiI18n.docTitleById(id, lang));
            }
            return String.join(" + ", titles);
        }
        return UiI18n.docTitleById(rawType, lang);
    }

    private static boolean docMatchesType(String recordType, String targetDocType) {
        String t = ClinicalDocCatalog.resolveDocTypeId(targetDocType);
        if (t.isEmpty()) return false;
        List<String> resolvedRecordTypes = ClinicalDocCatalog.resolveAllDocTypeIds(recordType);
        for (String r : resolvedRecordTypes) {
            if (r.equalsIgnoreCase(t)) return true;
        }
        String nr = PatientRecord.normalizeDocType(recordType);
        String nt = PatientRecord.normalizeDocType(targetDocType);
        if (nr.equals(nt)) return true;
        if ("admission_record".equals(t)) return nr.startsWith("入院");
        if ("first_course".equals(t)) return nr.contains("首次病程");
        if ("daily_progress".equals(t)) return nr.contains("日常病程");
        if ("senior_rounds".equals(t)) return nr.contains("查房");
        if ("discharge_record".equals(t)) return nr.contains("出院");
        return false;
    }

    private LinearLayout buildView() {
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(UiTheme.COLOR_CANVAS);

        // 0. Sticky 1-Line Patient Switcher Bar (for 30+ ward beds)
        outer.addView(buildStickyPatientBar());
        outer.addView(theme.makeDivider());

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(16));
        sv.addView(col);

        // 1. Compact Patient Context + 20-Template Quick Strip + Confirmed Archive Menu
        col.addView(buildPatientHeaderCard());

        // 2. Record Time & Backfill Control Card + Live Clinical Order Validation
        col.addView(buildRecordTimeCard());

        // 3. Clinical Materials + Batch Rounds + Generation Card
        col.addView(buildMaterialsAndGenerateCard());

        // 4. Collapsible QC Redlines & Time Rule Strip (2025 Clinical Documentation Standard)
        qcCard = buildQcChecklistCard();
        col.addView(qcCard);

        // 5. Yellow Pending Verification & Document Body Card
        yellowReviewCard = buildYellowReviewCard();
        yellowReviewCard.setVisibility(View.GONE);
        col.addView(yellowReviewCard);

        outer.addView(sv);

        // 6. Sticky ESP32 Send Bar
        outer.addView(buildStickySendBar());
        return outer;
    }

    private LinearLayout buildStickyPatientBar() {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(UiTheme.COLOR_CARD);
        bar.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));

        tvStickyPatient = new TextView(context);
        tvStickyPatient.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvStickyPatient.setTypeface(Typeface.DEFAULT_BOLD);
        tvStickyPatient.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tvStickyPatient.setSingleLine(true);
        tvStickyPatient.setEllipsize(TextUtils.TruncateAt.END);
        theme.applyTabularNums(tvStickyPatient);
        tvStickyPatient.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvStickyPatient.setOnClickListener(v -> showPatientSwitcherDialog());
        bar.addView(tvStickyPatient);

        stickyPendingBox = new LinearLayout(context);
        stickyPendingBox.setOrientation(LinearLayout.HORIZONTAL);
        stickyPendingBox.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spLp.leftMargin = theme.dp(4);
        spLp.rightMargin = theme.dp(6);
        stickyPendingBox.setLayoutParams(spLp);
        stickyPendingBox.setOnClickListener(v -> {
            if (activePatientSummary != null) {
                PatientPendingDialog.show(context, coordinator, activePatientSummary);
            }
        });

        tvStickyRedBadge = theme.makeBadge("", UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
        tvStickyRedBadge.setPadding(theme.dp(5), theme.dp(2), theme.dp(5), theme.dp(2));
        tvStickyRedBadge.setVisibility(View.GONE);
        stickyPendingBox.addView(tvStickyRedBadge);

        tvStickyYellowBadge = theme.makeBadge("", UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
        tvStickyYellowBadge.setPadding(theme.dp(5), theme.dp(2), theme.dp(5), theme.dp(2));
        LinearLayout.LayoutParams ybLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ybLp.leftMargin = theme.dp(3);
        tvStickyYellowBadge.setLayoutParams(ybLp);
        tvStickyYellowBadge.setVisibility(View.GONE);
        stickyPendingBox.addView(tvStickyYellowBadge);
        bar.addView(stickyPendingBox);

        btnPrevBed = new TextView(context);
        btnPrevBed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btnPrevBed.setTypeface(Typeface.DEFAULT_BOLD);
        btnPrevBed.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        btnPrevBed.setBackground(theme.subtleSurfaceDrawable(7));
        btnPrevBed.setPadding(theme.dp(7), theme.dp(5), theme.dp(7), theme.dp(5));
        btnPrevBed.setSingleLine(true);
        btnPrevBed.setOnClickListener(v -> stepPatientBed(-1));
        bar.addView(btnPrevBed);

        btnNextBed = new TextView(context);
        btnNextBed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btnNextBed.setTypeface(Typeface.DEFAULT_BOLD);
        btnNextBed.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        btnNextBed.setBackground(theme.subtleSurfaceDrawable(7));
        btnNextBed.setPadding(theme.dp(7), theme.dp(5), theme.dp(7), theme.dp(5));
        btnNextBed.setSingleLine(true);
        LinearLayout.LayoutParams nbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nbLp.leftMargin = theme.dp(4);
        btnNextBed.setLayoutParams(nbLp);
        btnNextBed.setOnClickListener(v -> stepPatientBed(1));
        bar.addView(btnNextBed);

        btnStickySwitch = new TextView(context);
        btnStickySwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btnStickySwitch.setTypeface(Typeface.DEFAULT_BOLD);
        btnStickySwitch.setTextColor(theme.accentColor());
        btnStickySwitch.setBackground(theme.rounded(theme.accentSoftBg(), 7));
        btnStickySwitch.setPadding(theme.dp(8), theme.dp(5), theme.dp(8), theme.dp(5));
        btnStickySwitch.setSingleLine(true);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.leftMargin = theme.dp(4);
        btnStickySwitch.setLayoutParams(swLp);
        btnStickySwitch.setOnClickListener(v -> showPatientSwitcherDialog());
        bar.addView(btnStickySwitch);

        return bar;
    }

    private void refreshStickyPatientBar() {
        String lang = coordinator.getAppLanguage();
        PatientStore.Patient p = coordinator.getActivePatient();
        long nowMs = System.currentTimeMillis();
        activePatientSummary = null;
        if (p != null) {
            PatientRecord rec = PatientStore.toPatientRecord(p);
            List<PatientReminderSummary> list = ClinicalReminderEngine.summarizePatients(
                    java.util.Collections.singletonList(rec), nowMs);
            if (!list.isEmpty()) {
                activePatientSummary = list.get(0);
            }
            String bedAndName = ((p.bed != null && !p.bed.isEmpty()) ? (p.bed + " ") : "")
                    + (p.name != null ? p.name : "");
            tvStickyPatient.setText(UiI18n.pick(lang, "当前：", "") + bedAndName.trim());
        } else {
            tvStickyPatient.setText(UiI18n.pick(lang, "未选择患者", "No Patient"));
        }

        if (activePatientSummary != null && activePatientSummary.totalPendingCount > 0) {
            stickyPendingBox.setVisibility(View.VISIBLE);
            if (activePatientSummary.redCount > 0) {
                tvStickyRedBadge.setVisibility(View.VISIBLE);
                tvStickyRedBadge.setText(UiI18n.pick(lang,
                        "红" + activePatientSummary.redCount, "R" + activePatientSummary.redCount));
            } else {
                tvStickyRedBadge.setVisibility(View.GONE);
            }
            if (activePatientSummary.yellowCount > 0) {
                tvStickyYellowBadge.setVisibility(View.VISIBLE);
                tvStickyYellowBadge.setText(UiI18n.pick(lang,
                        "黄" + activePatientSummary.yellowCount, "Y" + activePatientSummary.yellowCount));
            } else {
                tvStickyYellowBadge.setVisibility(View.GONE);
            }
        } else {
            stickyPendingBox.setVisibility(View.GONE);
        }

        btnPrevBed.setText(UiI18n.pick(lang, "‹ 上一床", "‹ Prev"));
        btnNextBed.setText(UiI18n.pick(lang, "下一床 ›", "Next ›"));
        btnStickySwitch.setText(UiI18n.pick(lang, "▾ 切换", "▾ Switch"));
        btnStickySwitch.setBackground(theme.rounded(theme.accentSoftBg(), 7));
        btnStickySwitch.setTextColor(theme.accentColor());

        int count = coordinator.getStore().patients.size();
        boolean canStep = count > 1;
        btnPrevBed.setAlpha(canStep ? 1.0f : 0.45f);
        btnNextBed.setAlpha(canStep ? 1.0f : 0.45f);
    }

    private void stepPatientBed(int delta) {
        String lang = coordinator.getAppLanguage();
        if (aiBusy) {
            coordinator.toast(UiI18n.pick(lang,
                    "文书正在流式生成，请等待完成后再切换床位",
                    "Wait for generation to complete before switching bed"));
            return;
        }
        List<PatientRecord> records = coordinator.getStore().getPatientRecords();
        if (records.size() <= 1) return;
        List<PatientReminderSummary> ordered = ClinicalReminderEngine.queryPatients(
                records, PatientFilter.ALL, "", SortOrder.BED, true, System.currentTimeMillis());
        if (ordered.size() <= 1) return;

        PatientStore.Patient active = coordinator.getActivePatient();
        int curIdx = 0;
        if (active != null) {
            for (int i = 0; i < ordered.size(); i++) {
                if (active.id.equals(ordered.get(i).patientId)) {
                    curIdx = i;
                    break;
                }
            }
        }
        int nextIdx = (curIdx + delta + ordered.size()) % ordered.size();
        PatientReminderSummary target = ordered.get(nextIdx);
        coordinator.setActivePatientById(target.patientId);
        coordinator.refreshAllTabs();
        coordinator.toast(UiI18n.pick(lang, "已切换至 ", "Switched to ") + target.bed + " " + target.name);
    }

    private LinearLayout buildRecordTimeCard() {
        LinearLayout card = theme.makeCard();
        card.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

        // Top Row: Calendar Icon + Label + Selected Timestamp Pill + Custom Trigger
        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        ImageView ivCal = UiIcons.makeIconView(context, UiIcons.Icon.CALENDAR, 15, theme.accentColor());
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(theme.dp(15), theme.dp(15));
        icLp.rightMargin = theme.dp(6);
        ivCal.setLayoutParams(icLp);
        top.addView(ivCal);

        tvRecordTimeTitle = theme.makeSectionTitle("病历时间");
        tvRecordTimeTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        LinearLayout.LayoutParams ttLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ttLp.rightMargin = theme.dp(8);
        tvRecordTimeTitle.setLayoutParams(ttLp);
        top.addView(tvRecordTimeTitle);

        tvRecordTimeValue = theme.makeBadge("", theme.accentSoftBg(), theme.accentColor());
        tvRecordTimeValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvRecordTimeValue.setPadding(theme.dp(8), theme.dp(4), theme.dp(8), theme.dp(4));
        theme.applyTabularNums(tvRecordTimeValue);
        tvRecordTimeValue.setOnClickListener(v -> showRecordTimeOptionsDialog());
        top.addView(tvRecordTimeValue);

        View spacer = new View(context);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(spacer);

        btnRecordTimeCustom = new TextView(context);
        btnRecordTimeCustom.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btnRecordTimeCustom.setTypeface(Typeface.DEFAULT_BOLD);
        btnRecordTimeCustom.setTextColor(theme.accentColor());
        btnRecordTimeCustom.setPadding(theme.dp(6), theme.dp(4), theme.dp(2), theme.dp(4));
        btnRecordTimeCustom.setOnClickListener(v -> openCustomDateTimePicker());
        top.addView(btnRecordTimeCustom);
        card.addView(top);

        // Quick Preset Chips Row
        recordTimePresetsRow = new LinearLayout(context);
        recordTimePresetsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = theme.dp(8);
        recordTimePresetsRow.setLayoutParams(prLp);
        card.addView(recordTimePresetsRow);

        // Backfill Toggle Row
        cbBackfill = new CheckBox(context);
        cbBackfill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        cbBackfill.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = theme.dp(6);
        cbBackfill.setLayoutParams(cbLp);
        cbBackfill.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (syncingRecordTimeUi) return;
            backfillChecked = isChecked;
            PatientStore.Patient p = coordinator.getActivePatient();
            if (p != null) {
                persistDraftRecordMeta(p, getActiveDocTypeId());
                coordinator.getStore().save();
            }
            refreshRecordTimeCard();
        });
        card.addView(cbBackfill);

        // Real-time Validation & Backfill Reminder Banner Container
        recordTimeAlertsBox = new LinearLayout(context);
        recordTimeAlertsBox.setOrientation(LinearLayout.VERTICAL);
        recordTimeAlertsBox.setVisibility(View.GONE);
        card.addView(recordTimeAlertsBox);

        return card;
    }

    private void showRecordTimeOptionsDialog() {
        String lang = coordinator.getAppLanguage();
        String[] opts = {
                UiI18n.pick(lang, "当前时间", "Current Time"),
                UiI18n.pick(lang, "1 小时前", "1 Hour Ago"),
                UiI18n.pick(lang, "昨日此时", "Yesterday Same Time"),
                UiI18n.pick(lang, "自定义日期时间...", "Custom Date & Time...")
        };
        new AlertDialog.Builder(context)
                .setTitle(UiI18n.pick(lang, "选择病历书写时间", "Select Clinical Record Time"))
                .setItems(opts, (d, which) -> {
                    long now = System.currentTimeMillis();
                    if (which == 0) applyRecordTimeSelection(now, false);
                    else if (which == 1) applyRecordTimeSelection(now - 3_600_000L, true);
                    else if (which == 2) applyRecordTimeSelection(now - 24L * 3_600_000L, true);
                    else openCustomDateTimePicker();
                })
                .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                .show();
    }

    private void openCustomDateTimePicker() {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(getEffectiveRecordTimeMillis());
        new DatePickerDialog(context, (view, year, month, dayOfMonth) -> {
            Calendar picked = Calendar.getInstance();
            picked.setTimeInMillis(getEffectiveRecordTimeMillis());
            picked.set(Calendar.YEAR, year);
            picked.set(Calendar.MONTH, month);
            picked.set(Calendar.DAY_OF_MONTH, dayOfMonth);
            new TimePickerDialog(context, (tp, hourOfDay, minute) -> {
                picked.set(Calendar.HOUR_OF_DAY, hourOfDay);
                picked.set(Calendar.MINUTE, minute);
                picked.set(Calendar.SECOND, 0);
                picked.set(Calendar.MILLISECOND, 0);
                long chosenMs = picked.getTimeInMillis();
                long now = System.currentTimeMillis();
                boolean suggestBackfill = (now - chosenMs) > RecordTimeValidator.BACKFILL_AFTER_MS;
                applyRecordTimeSelection(chosenMs, suggestBackfill);
            }, picked.get(Calendar.HOUR_OF_DAY), picked.get(Calendar.MINUTE), true).show();
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void applyRecordTimeSelection(long millis, boolean autoSuggestBackfill) {
        selectedRecordTimeMillis = millis;
        if (autoSuggestBackfill) {
            backfillChecked = true;
        }
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p != null) {
            persistDraftRecordMeta(p, getActiveDocTypeId());
            if (editingDocId != null) {
                for (PatientStore.DocRecord d : p.docs) {
                    if (editingDocId.equals(d.id)) {
                        d.setRecordTime(millis);
                        d.setBackfill(backfillChecked);
                        break;
                    }
                }
            }
            coordinator.getStore().save();
        }
        refreshRecordTimeCard();
    }

    private void refreshRecordTimeCard() {
        if (tvRecordTimeValue == null) return;
        String lang = coordinator.getAppLanguage();
        long nowMs = System.currentTimeMillis();
        long effectiveMs = getEffectiveRecordTimeMillis();

        tvRecordTimeTitle.setText(UiI18n.pick(lang, "病历时间", "Record Time"));
        tvRecordTimeValue.setText(RecordTimeValidator.format(effectiveMs));
        tvRecordTimeValue.setBackground(theme.rounded(theme.accentSoftBg(), UiTheme.RADIUS_BADGE));
        tvRecordTimeValue.setTextColor(theme.accentColor());
        btnRecordTimeCustom.setText(UiI18n.pick(lang, "自定义", "Custom"));
        btnRecordTimeCustom.setTextColor(theme.accentColor());

        syncingRecordTimeUi = true;
        cbBackfill.setText(UiI18n.pick(lang,
                "回补历史病历（按本患者本文书独立保存）",
                "Backfill historical record (isolated per patient & note)"));
        cbBackfill.setChecked(backfillChecked);
        syncingRecordTimeUi = false;

        // Render preset chips
        recordTimePresetsRow.removeAllViews();
        String[] presetLabels = {
                UiI18n.pick(lang, "当前时间", "Now"),
                UiI18n.pick(lang, "1小时前", "1h Ago"),
                UiI18n.pick(lang, "昨日此时", "Yesterday"),
                UiI18n.pick(lang, "自定义日期", "Pick Date")
        };
        for (int i = 0; i < presetLabels.length; i++) {
            final int idx = i;
            TextView chip = new TextView(context);
            chip.setText(presetLabels[i]);
            chip.setGravity(Gravity.CENTER);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
            chip.setBackground(theme.subtleSurfaceDrawable(7));
            chip.setPadding(theme.dp(6), theme.dp(6), theme.dp(6), theme.dp(6));
            chip.setSingleLine(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = theme.dp(6);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                long now = System.currentTimeMillis();
                if (idx == 0) applyRecordTimeSelection(now, false);
                else if (idx == 1) applyRecordTimeSelection(now - 3_600_000L, true);
                else if (idx == 2) applyRecordTimeSelection(now - 24L * 3_600_000L, true);
                else openCustomDateTimePicker();
            });
            recordTimePresetsRow.addView(chip);
        }

        // Real-time validation via RecordTimeValidator
        PatientStore.Patient p = coordinator.getActivePatient();
        PatientRecord rec = p != null ? PatientStore.toPatientRecord(p) : null;
        RecordTimeValidator.ValidationResult vr = RecordTimeValidator.validate(
                rec, getActiveDocTypeId(), effectiveMs, backfillChecked, enteredFromHistoricalPending, nowMs);

        recordTimeAlertsBox.removeAllViews();
        int alertCount = 0;
        if (vr.backfillReminderRequired) {
            alertCount++;
            addValidationAlertRow(
                    UiI18n.pick(lang, vr.backfillReminderZh, vr.backfillReminderEn),
                    UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_BORDER, UiTheme.COLOR_AMBER_TEXT, true);
        }
        for (RecordTimeValidator.Issue issue : vr.issues) {
            alertCount++;
            boolean isWarn = issue.level == RecordTimeValidator.Level.WARNING;
            addValidationAlertRow(
                    UiI18n.pick(lang, issue.messageZh, issue.messageEn),
                    isWarn ? UiTheme.COLOR_RED_BG : UiTheme.COLOR_SURFACE,
                    isWarn ? Color.parseColor("#FECACA") : UiTheme.COLOR_BORDER_SUBTLE,
                    isWarn ? UiTheme.COLOR_RED_TEXT : UiTheme.COLOR_TEXT_SECONDARY,
                    isWarn);
        }
        recordTimeAlertsBox.setVisibility(alertCount > 0 ? View.VISIBLE : View.GONE);
    }

    private void addValidationAlertRow(String message, int bg, int border, int fg, boolean bold) {
        TextView tv = new TextView(context);
        tv.setText(message);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tv.setTextColor(fg);
        tv.setLineSpacing(theme.dp(2), 1.0f);
        tv.setBackground(theme.rounded(bg, 8, border, 1));
        tv.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = theme.dp(6);
        tv.setLayoutParams(lp);
        recordTimeAlertsBox.addView(tv);
    }

    private LinearLayout buildPatientHeaderCard() {
        LinearLayout card = theme.makeCard();

        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout infoCol = new LinearLayout(context);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        infoCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvPatientTitle = theme.makeSectionTitle("");
        tvPatientTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        theme.applyTabularNums(tvPatientTitle);
        infoCol.addView(tvPatientTitle);

        tvPatientSub = theme.makeMutedLabel("");
        tvPatientSub.setPadding(0, theme.dp(2), 0, 0);
        theme.applyTabularNums(tvPatientSub);
        infoCol.addView(tvPatientSub);
        topRow.addView(infoCol);

        btnEdit = theme.makeCompactButton("编辑", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnEdit.setOnClickListener(v -> showEditPatientDialog());
        topRow.addView(btnEdit);

        btnDischarge = theme.makeCompactButton("出院", UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.leftMargin = theme.dp(6);
        btnDischarge.setLayoutParams(dLp);
        btnDischarge.setOnClickListener(v -> toggleDischargeActivePatient());
        topRow.addView(btnDischarge);
        card.addView(topRow);

        // High-frequency 6 pinned clinical documents + All 20 Templates picker button
        tvCourseHint = theme.makeMutedLabel("");
        tvCourseHint.setPadding(0, theme.dp(12), 0, theme.dp(6));
        card.addView(tvCourseHint);

        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);
        courseChipRow = new LinearLayout(context);
        courseChipRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(courseChipRow);
        card.addView(hsv);

        // Secondary menu entry for confirmed & archived documents
        LinearLayout archiveEntry = new LinearLayout(context);
        archiveEntry.setOrientation(LinearLayout.HORIZONTAL);
        archiveEntry.setGravity(Gravity.CENTER_VERTICAL);
        archiveEntry.setBackground(theme.rounded(UiTheme.COLOR_SURFACE, UiTheme.RADIUS_CONTROL, UiTheme.COLOR_BORDER_SUBTLE, 1));
        archiveEntry.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));
        LinearLayout.LayoutParams aeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aeLp.topMargin = theme.dp(12);
        archiveEntry.setLayoutParams(aeLp);

        ImageView ivArch = UiIcons.makeIconView(context, UiIcons.Icon.ARCHIVE, 16, UiTheme.COLOR_GREEN_TEXT);
        LinearLayout.LayoutParams iaLp = new LinearLayout.LayoutParams(theme.dp(16), theme.dp(16));
        iaLp.rightMargin = theme.dp(8);
        ivArch.setLayoutParams(iaLp);
        archiveEntry.addView(ivArch);

        tvConfirmedEntryLabel = new TextView(context);
        tvConfirmedEntryLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvConfirmedEntryLabel.setTypeface(Typeface.DEFAULT_BOLD);
        tvConfirmedEntryLabel.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        theme.applyTabularNums(tvConfirmedEntryLabel);
        tvConfirmedEntryLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        archiveEntry.addView(tvConfirmedEntryLabel);

        tvConfirmedEntryMeta = theme.makeMutedLabel("");
        tvConfirmedEntryMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        theme.applyTabularNums(tvConfirmedEntryMeta);
        LinearLayout.LayoutParams amLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        amLp.rightMargin = theme.dp(4);
        tvConfirmedEntryMeta.setLayoutParams(amLp);
        archiveEntry.addView(tvConfirmedEntryMeta);

        ImageView ivChev = UiIcons.makeIconView(context, UiIcons.Icon.CHEVRON_RIGHT, 15, UiTheme.COLOR_TEXT_MUTED);
        archiveEntry.addView(ivChev, new LinearLayout.LayoutParams(theme.dp(15), theme.dp(15)));
        archiveEntry.setOnClickListener(v -> showArchivedDocsMenuDialog());
        card.addView(archiveEntry);

        return card;
    }

    private LinearLayout buildQcChecklistCard() {
        LinearLayout card = theme.makeCard();
        card.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        ImageView ivShield = UiIcons.makeIconView(context, UiIcons.Icon.SHIELD, 15, UiTheme.COLOR_AMBER_TEXT);
        LinearLayout.LayoutParams isLp = new LinearLayout.LayoutParams(theme.dp(15), theme.dp(15));
        isLp.rightMargin = theme.dp(6);
        ivShield.setLayoutParams(isLp);
        header.addView(ivShield);

        tvQcTitle = new TextView(context);
        tvQcTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvQcTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvQcTitle.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tvQcTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(tvQcTitle);

        tvQcBadge = theme.makeBadge("4", UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
        LinearLayout.LayoutParams qbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qbLp.rightMargin = theme.dp(6);
        tvQcBadge.setLayoutParams(qbLp);
        header.addView(tvQcBadge);

        ivQcChevron = UiIcons.makeIconView(context, UiIcons.Icon.CHEVRON_RIGHT, 15, UiTheme.COLOR_TEXT_MUTED);
        header.addView(ivQcChevron, new LinearLayout.LayoutParams(theme.dp(15), theme.dp(15)));

        header.setOnClickListener(v -> {
            qcExpanded = !qcExpanded;
            refreshQcChecklist();
        });
        card.addView(header);

        tvQcSummary = theme.makeMutedLabel("");
        tvQcSummary.setSingleLine(true);
        tvQcSummary.setEllipsize(TextUtils.TruncateAt.END);
        tvQcSummary.setPadding(0, theme.dp(5), 0, 0);
        tvQcSummary.setOnClickListener(v -> {
            qcExpanded = !qcExpanded;
            refreshQcChecklist();
        });
        card.addView(tvQcSummary);

        qcBodyBox = new LinearLayout(context);
        qcBodyBox.setOrientation(LinearLayout.VERTICAL);
        qcBodyBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = theme.dp(8);
        qcBodyBox.setLayoutParams(bodyLp);
        card.addView(qcBodyBox);

        return card;
    }

    private void refreshQcChecklist() {
        String lang = coordinator.getAppLanguage();
        ClinicalDocumentSpec spec = ClinicalDocCatalog.resolve(activeDocType);
        if (spec == null) {
            qcCard.setVisibility(View.GONE);
            return;
        }
        qcCard.setVisibility(View.VISIBLE);
        List<String> redlines = UiI18n.qcRedlines(spec, lang);
        String timeRule = UiI18n.timeRule(spec, lang);

        tvQcTitle.setText(UiI18n.pick(lang, "质控防扣分核对", "QC Checklist"));
        tvQcBadge.setText(UiI18n.pick(lang, redlines.size() + " 条红线", redlines.size() + " Redlines"));
        tvQcSummary.setText(timeRule);
        ivQcChevron.setImageDrawable(UiIcons.create(
                context,
                qcExpanded ? UiIcons.Icon.CHEVRON_DOWN : UiIcons.Icon.CHEVRON_RIGHT,
                15,
                UiTheme.COLOR_TEXT_MUTED));

        qcBodyBox.setVisibility(qcExpanded ? View.VISIBLE : View.GONE);
        if (!qcExpanded) return;

        qcBodyBox.removeAllViews();
        LinearLayout ruleBox = new LinearLayout(context);
        ruleBox.setOrientation(LinearLayout.VERTICAL);
        ruleBox.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, 8, UiTheme.COLOR_AMBER_BORDER, 1));
        ruleBox.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));

        TextView tvTimeLbl = new TextView(context);
        tvTimeLbl.setText(UiI18n.pick(lang, "时限要求：", "Time Rule: ") + timeRule);
        tvTimeLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvTimeLbl.setTypeface(Typeface.DEFAULT_BOLD);
        tvTimeLbl.setTextColor(UiTheme.COLOR_AMBER_TEXT);
        ruleBox.addView(tvTimeLbl);

        for (int i = 0; i < redlines.size(); i++) {
            TextView tvItem = new TextView(context);
            tvItem.setText((i + 1) + ". " + redlines.get(i));
            tvItem.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tvItem.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
            tvItem.setLineSpacing(theme.dp(2), 1.0f);
            tvItem.setPadding(0, theme.dp(5), 0, 0);
            ruleBox.addView(tvItem);
        }
        qcBodyBox.addView(ruleBox);

        btnLoadSkeleton = theme.makeCompactButton(
                UiI18n.pick(lang, "载入本类标准文书骨架", "Load Standard Skeleton"),
                theme.accentSoftBg(),
                theme.accentColor());
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        skLp.topMargin = theme.dp(8);
        btnLoadSkeleton.setLayoutParams(skLp);
        btnLoadSkeleton.setOnClickListener(v -> loadSkeletonForActiveDoc());
        qcBodyBox.addView(btnLoadSkeleton);
    }

    private void loadSkeletonForActiveDoc() {
        String lang = coordinator.getAppLanguage();
        ClinicalDocumentSpec spec = ClinicalDocCatalog.resolve(activeDocType);
        if (spec == null) return;
        String sk = UiI18n.skeleton(spec, lang);
        String cur = getCurrentBodyText().trim();
        if (!cur.isEmpty()) {
            new AlertDialog.Builder(context)
                    .setTitle(UiI18n.pick(lang, "载入标准骨架", "Load Standard Skeleton"))
                    .setMessage(UiI18n.pick(lang,
                            "当前正文已有内容，请选择覆盖或追加标准骨架。",
                            "The editor already contains text. Replace or append the standard skeleton?"))
                    .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                    .setNeutralButton(UiI18n.pick(lang, "追加到末尾", "Append"), (d, w) -> {
                        appendBodyText("\n" + sk);
                        reviewMode = false;
                        updateEditorModeUi();
                        coordinator.toast(UiI18n.pick(lang, "已追加标准骨架", "Skeleton appended"));
                    })
                    .setPositiveButton(UiI18n.pick(lang, "覆盖正文", "Replace"), (d, w) -> {
                        editingDocId = null;
                        setBodyText(sk, true);
                        reviewMode = false;
                        updateEditorModeUi();
                        coordinator.toast(UiI18n.pick(lang, "已载入标准骨架", "Standard skeleton loaded"));
                    })
                    .show();
        } else {
            editingDocId = null;
            setBodyText(sk, true);
            reviewMode = false;
            updateEditorModeUi();
            coordinator.toast(UiI18n.pick(lang, "已载入标准骨架", "Standard skeleton loaded"));
        }
    }

    private LinearLayout buildMaterialsAndGenerateCard() {
        LinearLayout card = theme.makeCard();

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        tvMaterialsTitle = theme.makeSectionTitle("临床素材采集");
        tvMaterialsTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(tvMaterialsTitle);

        tvActiveTemplate = theme.makeBadge("入院记录", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        tvActiveTemplate.setOnClickListener(v -> openAllDocTypesPicker());
        head.addView(tvActiveTemplate);
        card.addView(head);

        // Two equal-width high-recognition capture tiles: Medical Blue Voice & Teal HD OCR
        LinearLayout actionRow = new LinearLayout(context);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.topMargin = theme.dp(12);
        actionRow.setLayoutParams(arLp);

        LinearLayout recBtn = makeMaterialActionTile(
                UiIcons.Icon.MIC, "问诊录音", "16kHz 本机转写",
                UiTheme.COLOR_VOICE_BG, UiTheme.COLOR_VOICE_BORDER,
                UiTheme.COLOR_VOICE_ICON, UiTheme.COLOR_VOICE_TITLE, UiTheme.COLOR_VOICE_SUB, true);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rLp.rightMargin = theme.dp(8);
        recBtn.setLayoutParams(rLp);
        recBtn.setOnClickListener(v -> {
            String lang = coordinator.getAppLanguage();
            PatientStore.Patient p = coordinator.getActivePatient();
            String label = p != null
                    ? (p.bed + " " + p.name + " · " + UiI18n.docTitleById(activeDocType, lang))
                    : UiI18n.pick(lang, "问诊录音", "Voice Recording");
            coordinator.openRecorderModal(label, getActiveDocTypeId(), (segments, formattedText) -> {
                coordinator.getSession().addPendingTranscriptSegments(segments);
                coordinator.getSession().appendTranscriptText(formattedText);
                refreshMaterials();
                coordinator.toast(UiI18n.pick(lang,
                        "已写入医患角色转写素材",
                        "Diarized transcript added to materials"));
            });
        });
        actionRow.addView(recBtn);

        LinearLayout ocrBtn = makeMaterialActionTile(
                UiIcons.Icon.CAMERA, "高清拍报告", "原图 EXIF OCR",
                UiTheme.COLOR_OCR_BG, UiTheme.COLOR_OCR_BORDER,
                UiTheme.COLOR_OCR_ICON, UiTheme.COLOR_OCR_TITLE, UiTheme.COLOR_OCR_SUB, false);
        ocrBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ocrBtn.setOnClickListener(v -> showOcrPickerDialog());
        actionRow.addView(ocrBtn);
        card.addView(actionRow);

        // Batch Ward Rounds direct entry button (daily progress multi-patient recording)
        btnBatchRoundsEntry = theme.makeCompactButton(
                "统一查房录音（批量病程）", theme.accentSoftBg(), theme.accentColor());
        btnBatchRoundsEntry.setPadding(theme.dp(12), theme.dp(9), theme.dp(12), theme.dp(9));
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = theme.dp(8);
        btnBatchRoundsEntry.setLayoutParams(brLp);
        btnBatchRoundsEntry.setOnClickListener(v -> coordinator.openBatchRoundModal());
        card.addView(btnBatchRoundsEntry);

        // OCR Type chips
        ocrTypeRow = new LinearLayout(context);
        ocrTypeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams otLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        otLp.topMargin = theme.dp(8);
        ocrTypeRow.setLayoutParams(otLp);
        card.addView(ocrTypeRow);

        // Diarized transcript container
        diarizedListBox = new LinearLayout(context);
        diarizedListBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(diarizedListBox);

        // OCR results container
        ocrListBox = new LinearLayout(context);
        ocrListBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(ocrListBox);

        // Generation mode segmented control
        genModeRow = new LinearLayout(context);
        genModeRow.setOrientation(LinearLayout.HORIZONTAL);
        genModeRow.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
        genModeRow.setPadding(theme.dp(3), theme.dp(3), theme.dp(3), theme.dp(3));
        LinearLayout.LayoutParams gmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gmLp.topMargin = theme.dp(12);
        genModeRow.setLayoutParams(gmLp);
        card.addView(genModeRow);

        etNotes = theme.makeMultilineInput("", "", 3);
        etNotes.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (syncingText) return;
                coordinator.getStore().saveDraft(s.toString(), getCurrentBodyText());
            }
        });
        card.addView(etNotes);

        btnGenerate = theme.makePrimaryButton("生成文书");
        LinearLayout.LayoutParams bgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bgLp.topMargin = theme.dp(12);
        btnGenerate.setLayoutParams(bgLp);
        btnGenerate.setOnClickListener(v -> triggerAiGeneration());
        card.addView(btnGenerate);

        tvManualWrite = theme.makeMutedLabel("");
        tvManualWrite.setGravity(Gravity.CENTER);
        tvManualWrite.setPadding(0, theme.dp(8), 0, theme.dp(2));
        tvManualWrite.setOnClickListener(v -> {
            editorForceExpanded = true;
            reviewMode = false;
            updateEditorCardVisibility();
            updateEditorModeUi();
            etSourceBody.requestFocus();
        });
        card.addView(tvManualWrite);

        return card;
    }

    private LinearLayout makeMaterialActionTile(
            UiIcons.Icon icon, String title, String sub,
            int bgColor, int borderColor, int iconColor, int titleColor, int subColor, boolean isRec) {
        LinearLayout tile = new LinearLayout(context);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setBackground(theme.rounded(bgColor, UiTheme.RADIUS_CONTROL, borderColor, 1));
        tile.setPadding(theme.dp(12), theme.dp(12), theme.dp(10), theme.dp(12));

        LinearLayout iconBadge = new LinearLayout(context);
        iconBadge.setGravity(Gravity.CENTER);
        iconBadge.setBackground(theme.rounded(Color.WHITE, 8, borderColor, 1));
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(theme.dp(32), theme.dp(32));
        ibLp.rightMargin = theme.dp(8);
        iconBadge.setLayoutParams(ibLp);

        ImageView iv = UiIcons.makeIconView(context, icon, 17, iconColor);
        iconBadge.addView(iv, new LinearLayout.LayoutParams(theme.dp(17), theme.dp(17)));
        tile.addView(iconBadge);

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t1 = new TextView(context);
        t1.setText(title);
        t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        t1.setTextColor(titleColor);
        t1.setSingleLine(true);
        col.addView(t1);

        TextView t2 = new TextView(context);
        t2.setText(sub);
        t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t2.setTextColor(subColor);
        t2.setSingleLine(true);
        col.addView(t2);
        tile.addView(col);

        if (isRec) {
            tvRecTileTitle = t1;
            tvRecTileSub = t2;
        } else {
            tvOcrTileTitle = t1;
            tvOcrTileSub = t2;
        }
        return tile;
    }

    private LinearLayout buildYellowReviewCard() {
        LinearLayout card = theme.makeCard();

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        tvReviewCardTitle = theme.makeSectionTitle("文书校对与编辑");
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.rightMargin = theme.dp(6);
        tvReviewCardTitle.setLayoutParams(tLp);
        head.addView(tvReviewCardTitle);

        tvPendingCountBadge = theme.makeBadge("0", UiTheme.COLOR_GREEN_BG, UiTheme.COLOR_GREEN_TEXT);
        head.addView(tvPendingCountBadge);

        View spacer = new View(context);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        head.addView(spacer);

        btnFullscreenProofread = theme.makeCompactButton("全屏精校", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnFullscreenProofread.setPadding(theme.dp(8), theme.dp(6), theme.dp(8), theme.dp(6));
        btnFullscreenProofread.setOnClickListener(v -> showFullscreenProofreadDialog());
        head.addView(btnFullscreenProofread);

        btnConfirmAll = theme.makeCompactButton("一键确认全部", UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
        btnConfirmAll.setPadding(theme.dp(8), theme.dp(6), theme.dp(8), theme.dp(6));
        LinearLayout.LayoutParams caLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        caLp.leftMargin = theme.dp(6);
        btnConfirmAll.setLayoutParams(caLp);
        btnConfirmAll.setOnClickListener(v -> confirmAllAndArchive());
        head.addView(btnConfirmAll);
        card.addView(head);

        LinearLayout seg = new LinearLayout(context);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
        seg.setPadding(theme.dp(3), theme.dp(3), theme.dp(3), theme.dp(3));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = theme.dp(10);
        seg.setLayoutParams(sLp);

        tabReviewMode = new TextView(context);
        tabReviewMode.setGravity(Gravity.CENTER);
        tabReviewMode.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tabReviewMode.setPadding(theme.dp(8), theme.dp(7), theme.dp(8), theme.dp(7));
        tabReviewMode.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabReviewMode.setOnClickListener(v -> {
            reviewMode = true;
            updateEditorModeUi();
        });

        tabSourceMode = new TextView(context);
        tabSourceMode.setGravity(Gravity.CENTER);
        tabSourceMode.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tabSourceMode.setPadding(theme.dp(8), theme.dp(7), theme.dp(8), theme.dp(7));
        tabSourceMode.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabSourceMode.setOnClickListener(v -> {
            reviewMode = false;
            updateEditorModeUi();
        });
        seg.addView(tabReviewMode);
        seg.addView(tabSourceMode);
        card.addView(seg);

        reviewScrollBox = new MaxHeightScrollView(context, theme.dp(200));
        reviewScrollBox.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
        reviewScrollBox.setVerticalScrollBarEnabled(true);
        reviewScrollBox.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            return false;
        });
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = theme.dp(10);
        reviewScrollBox.setLayoutParams(rbLp);

        tvReviewBody = new TextView(context);
        tvReviewBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvReviewBody.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tvReviewBody.setLineSpacing(theme.dp(5), 1.0f);
        tvReviewBody.setPadding(theme.dp(12), theme.dp(12), theme.dp(12), theme.dp(12));
        tvReviewBody.setMinLines(4);
        tvReviewBody.setMovementMethod(LinkMovementMethod.getInstance());
        tvReviewBody.setHighlightColor(Color.TRANSPARENT);
        reviewScrollBox.addView(tvReviewBody, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(reviewScrollBox);

        etSourceBody = theme.makeMultilineInput("", "", 5);
        etSourceBody.setMaxLines(9);
        etSourceBody.setVerticalScrollBarEnabled(true);
        etSourceBody.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            return false;
        });
        etSourceBody.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (syncingText) return;
                String txt = s.toString();
                coordinator.getSession().setDraftText(txt);
                saveBodyToActivePatient(txt, false);
                renderYellowReview();
                updateByteCounter();
            }
        });
        card.addView(etSourceBody);

        toolsRow = new LinearLayout(context);
        toolsRow.setOrientation(LinearLayout.HORIZONTAL);
        toolsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = theme.dp(10);
        toolsRow.setLayoutParams(trLp);
        card.addView(toolsRow);

        return card;
    }

    private void rebuildToolLinks() {
        String lang = coordinator.getAppLanguage();
        toolsRow.removeAllViews();
        addToolLink(toolsRow, UiI18n.pick(lang, "载入骨架", "Skeleton"), UiTheme.COLOR_TEXT_SECONDARY, this::loadSkeletonForActiveDoc);
        addToolLink(toolsRow, UiI18n.pick(lang, "HIS 分段", "HIS Split"), UiTheme.COLOR_TEXT_PRIMARY, this::openHisSectionModalForCurrentDoc);
        addToolLink(toolsRow, UiI18n.pick(lang, "归档文书", "Archive"), theme.accentColor(), this::archiveCurrentDocument);
        addToolLink(toolsRow, UiI18n.pick(lang, "粘贴", "Paste"), UiTheme.COLOR_TEXT_SECONDARY, this::pasteFromClipboard);
        addToolLink(toolsRow, UiI18n.pick(lang, "清空", "Clear"), UiTheme.COLOR_RED_TEXT, () -> {
            editingDocId = null;
            editorForceExpanded = false;
            setBodyText("", true);
            updateEditorCardVisibility();
            refresh();
        });
    }

    private void addToolLink(LinearLayout parent, String label, int color, Runnable action) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(color);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(theme.dp(4), theme.dp(6), theme.dp(4), theme.dp(6));
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tv.setOnClickListener(v -> action.run());
        parent.addView(tv);
    }

    private LinearLayout buildStickySendBar() {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(UiTheme.COLOR_CARD);
        bar.addView(theme.makeDivider());

        LinearLayout inner = new LinearLayout(context);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(theme.dp(14), theme.dp(10), theme.dp(14), theme.dp(10));

        LinearLayout metaRow = new LinearLayout(context);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);

        tvSendMeta = new TextView(context);
        tvSendMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tvSendMeta.setTypeface(Typeface.DEFAULT_BOLD);
        tvSendMeta.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        tvSendMeta.setSingleLine(true);
        tvSendMeta.setEllipsize(TextUtils.TruncateAt.END);
        tvSendMeta.setPadding(theme.dp(2), theme.dp(2), theme.dp(6), theme.dp(2));
        tvSendMeta.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvSendMeta.setOnClickListener(v -> toggleTypingModeQuick());
        metaRow.addView(tvSendMeta);

        tvDelayToggle = new TextView(context);
        tvDelayToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tvDelayToggle.setTypeface(Typeface.DEFAULT_BOLD);
        tvDelayToggle.setSingleLine(true);
        tvDelayToggle.setPadding(theme.dp(6), theme.dp(2), theme.dp(6), theme.dp(2));
        theme.applyTabularNums(tvDelayToggle);
        tvDelayToggle.setOnClickListener(v -> {
            delay3sEnabled = !delay3sEnabled;
            updateDelayToggleStyle();
        });
        metaRow.addView(tvDelayToggle);

        tvByteCounter = theme.makeMutedLabel("0 / 32768 B");
        tvByteCounter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tvByteCounter.setSingleLine(true);
        tvByteCounter.setPadding(theme.dp(4), theme.dp(2), 0, theme.dp(2));
        theme.applyTabularNums(tvByteCounter);
        metaRow.addView(tvByteCounter);
        inner.addView(metaRow);

        progressBar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(4));
        pbLp.topMargin = theme.dp(6);
        progressBar.setLayoutParams(pbLp);
        inner.addView(progressBar);

        LinearLayout actionRow = new LinearLayout(context);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.topMargin = theme.dp(8);
        actionRow.setLayoutParams(arLp);

        btnHisSection = theme.makeSecondaryButton("HIS 分段录入");
        btnHisSection.setMinHeight(theme.dp(44));
        btnHisSection.setMinimumHeight(theme.dp(44));
        btnHisSection.setBackground(theme.rounded(theme.accentSoftBg(), UiTheme.RADIUS_BUTTON));
        btnHisSection.setTextColor(theme.accentColor());
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hLp.rightMargin = theme.dp(8);
        btnHisSection.setLayoutParams(hLp);
        btnHisSection.setOnClickListener(v -> openHisSectionModalForCurrentDoc());
        actionRow.addView(btnHisSection);

        btnSendEsp32 = theme.makePrimaryButton("发送到电脑打字");
        btnSendEsp32.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f));
        btnSendEsp32.setOnClickListener(v -> onSendButtonClicked());
        actionRow.addView(btnSendEsp32);

        inner.addView(actionRow);
        bar.addView(inner);
        return bar;
    }

    private void openAllDocTypesPicker() {
        new DocTypePickerDialog(context, coordinator, activeDocType, spec -> {
            if (spec != null) {
                selectCourseDocType(spec.id);
            }
        }).show();
    }

    public void refresh() {
        String lang = coordinator.getAppLanguage();
        refreshStickyPatientBar();
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p != null) {
            tvPatientTitle.setText(p.displayLabel()
                    + (p.discharged ? UiI18n.pick(lang, " · 已出院", " · Discharged") : ""));
            String adm = p.admNo.isEmpty()
                    ? UiI18n.pick(lang, "未填住院号", "No Admission ID")
                    : (UiI18n.pick(lang, "住院号 ", "ID ") + p.admNo);
            String diag = p.diag.isEmpty() ? UiI18n.pick(lang, "待诊", "Pending Dx") : p.diag;
            StringBuilder sub = new StringBuilder(adm).append(" · ").append(diag);
            String ct = PatientRecord.normalizeCaseType(p.caseType);
            if (!ct.isEmpty()) sub.append(" · ").append(UiI18n.pick(lang, ct + "型", "Type " + ct));
            String sev = PatientRecord.normalizeSeverityLevel(p.severityLevel);
            if (!PatientRecord.SEVERITY_STABLE.equals(sev)) {
                sub.append(" · ").append(UiI18n.severityLabel(sev, lang));
            }
            tvPatientSub.setText(sub.toString());

            btnEdit.setText(UiI18n.t(lang, "edit"));
            if (p.discharged) {
                btnDischarge.setText(UiI18n.pick(lang, "召回", "Recall"));
                btnDischarge.setBackground(theme.rounded(theme.accentSoftBg(), 8));
                btnDischarge.setTextColor(theme.accentColor());
            } else {
                btnDischarge.setText(UiI18n.pick(lang, "出院", "Discharge"));
                btnDischarge.setBackground(theme.rounded(UiTheme.COLOR_RED_BG, 8));
                btnDischarge.setTextColor(UiTheme.COLOR_RED_TEXT);
            }
        }

        tvCourseHint.setText(UiI18n.pick(lang,
                "高频置顶 6 类 + 全部 20 类标准病历文书（2025 通用临床病历规范）",
                "6 Pinned + All 20 Standard Templates (2025 Clinical Documentation Standard)"));

        tvMaterialsTitle.setText(UiI18n.pick(lang, "临床素材采集", "Clinical Inputs"));
        tvRecTileTitle.setText(UiI18n.pick(lang, "问诊录音", "Voice Note"));
        tvRecTileSub.setText(UiI18n.pick(lang, "16kHz 提词转写", "16kHz Prompted ASR"));
        tvOcrTileTitle.setText(UiI18n.pick(lang, "高清拍报告", "Report OCR"));
        tvOcrTileSub.setText(UiI18n.pick(lang, "原图 EXIF 识别", "HD Photo OCR"));

        btnBatchRoundsEntry.setText(UiI18n.pick(lang,
                "统一查房录音（批量病程）",
                "Batch Ward Rounds (Multi-Bed Daily Notes)"));
        btnBatchRoundsEntry.setBackground(theme.rounded(theme.accentSoftBg(), 8));
        btnBatchRoundsEntry.setTextColor(theme.accentColor());

        etNotes.setHint(UiI18n.pick(lang,
                "补充要点、查体所见或诊疗意见",
                "Additional notes, exam findings, or clinical plan"));
        tvManualWrite.setText(UiI18n.pick(lang,
                "或点此手动书写当前文书正文",
                "Or tap here to draft manually"));

        tvReviewCardTitle.setText(UiI18n.pick(lang, "文书校对与编辑", "Proofread & Edit"));
        btnFullscreenProofread.setText(UiI18n.pick(lang, "全屏精校", "Fullscreen"));
        btnConfirmAll.setText(UiI18n.pick(lang, "一键确认全部", "Confirm All"));
        tabReviewMode.setText(UiI18n.pick(lang,
                "校对视图（点黄字确认/修改）",
                "Review (Tap Highlight to Confirm/Edit)"));
        tabSourceMode.setText(UiI18n.pick(lang, "源码编辑", "Source Edit"));
        etSourceBody.setHint(UiI18n.pick(lang,
                "在此编辑病历正文，或点击上方生成文书",
                "Edit clinical note here or generate above"));
        btnHisSection.setText(UiI18n.pick(lang, "HIS 分段录入", "HIS Section Type"));

        String activeLabel = UiI18n.docTitleById(activeDocType, lang);
        tvActiveTemplate.setText(activeLabel + " ▾");
        if (!aiBusy) {
            btnGenerate.setText(UiI18n.pick(lang,
                    "生成《" + activeLabel + "》",
                    "Generate: " + activeLabel));
        }
        btnGenerate.setBackground(theme.rounded(theme.accentColor(), UiTheme.RADIUS_BUTTON));

        refreshCourseChips();
        refreshRecordTimeCard();
        refreshQcChecklist();
        refreshConfirmedMenuEntry();
        refreshOcrTypes();
        refreshGenModes();
        refreshMaterials();
        rebuildToolLinks();
        renderYellowReview();
        updateEditorCardVisibility();
        updateEditorModeUi();
        updateDelayToggleStyle();
        updateByteCounter();
        refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
    }

    private void refreshCourseChips() {
        String lang = coordinator.getAppLanguage();
        String normActive = ClinicalDocCatalog.resolveDocTypeId(activeDocType);
        courseChipRow.removeAllViews();

        List<ClinicalDocumentSpec> pinned = ClinicalDocCatalog.pinned();
        boolean activeIsPinned = false;
        for (int i = 0; i < pinned.size(); i++) {
            final ClinicalDocumentSpec spec = pinned.get(i);
            boolean active = spec.id.equals(normActive);
            if (active) activeIsPinned = true;
            TextView chip = theme.makeFilterPill(shortPinnedLabel(spec, lang), active);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) cLp.leftMargin = theme.dp(6);
            chip.setLayoutParams(cLp);
            chip.setOnClickListener(v -> selectCourseDocType(spec.id));
            courseChipRow.addView(chip);
        }

        // If current doc is one of the other 14 non-pinned templates, show its active pill too
        ClinicalDocumentSpec activeSpec = ClinicalDocCatalog.resolve(normActive);
        if (activeSpec != null && !activeIsPinned) {
            TextView curPill = theme.makeFilterPill(UiI18n.docTitle(activeSpec, lang), true);
            LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cpLp.leftMargin = theme.dp(6);
            curPill.setLayoutParams(cpLp);
            curPill.setOnClickListener(v -> openAllDocTypesPicker());
            courseChipRow.addView(curPill);
        }

        // "All 20 Templates" picker button
        TextView allBtn = theme.makeFilterPill(
                UiI18n.pick(lang, "全部 20 类文书 ▾", "All 20 Templates ▾"),
                false);
        allBtn.setBackground(theme.rounded(theme.accentSoftBg(), UiTheme.RADIUS_PILL, theme.accentBorderColor(), 1));
        allBtn.setTextColor(theme.accentColor());
        allBtn.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aLp.leftMargin = theme.dp(6);
        allBtn.setLayoutParams(aLp);
        allBtn.setOnClickListener(v -> openAllDocTypesPicker());
        courseChipRow.addView(allBtn);
    }

    private static String shortPinnedLabel(ClinicalDocumentSpec spec, String lang) {
        if (UiI18n.isEn(lang)) {
            switch (spec.id) {
                case "admission_record": return "Admission";
                case "first_course": return "Initial Note";
                case "daily_progress": return "Daily Note";
                case "senior_rounds": return "Senior Rounds";
                case "operation_note": return "Operative";
                case "discharge_record": return "Discharge";
                default: return spec.titleEn;
            }
        }
        switch (spec.id) {
            case "admission_record": return "入院记录";
            case "first_course": return "首次病程";
            case "daily_progress": return "日常病程";
            case "senior_rounds": return "上级查房";
            case "operation_note": return "手术/介入";
            case "discharge_record": return "出院记录";
            default: return spec.titleZh;
        }
    }

    private void refreshConfirmedMenuEntry() {
        String lang = coordinator.getAppLanguage();
        PatientStore.Patient p = coordinator.getActivePatient();
        int confirmed = 0;
        int total = 0;
        if (p != null && p.docs != null) {
            total = p.docs.size();
            for (PatientStore.DocRecord doc : p.docs) {
                if (doc != null && YellowMarkEngine.countPending(doc.text) == 0) {
                    confirmed++;
                }
            }
        }
        if (tvConfirmedEntryLabel != null) {
            tvConfirmedEntryLabel.setText(UiI18n.pick(lang,
                    "已确认病历 (" + confirmed + ")",
                    "Confirmed Records (" + confirmed + ")"));
        }
        if (tvConfirmedEntryMeta != null) {
            if (total == 0) {
                tvConfirmedEntryMeta.setText(UiI18n.pick(lang, "暂无归档", "No archive"));
            } else if (total > confirmed) {
                tvConfirmedEntryMeta.setText(UiI18n.pick(lang,
                        "全部归档 " + total + " 份 · 查看/发送",
                        total + " archived · View/Send"));
            } else {
                tvConfirmedEntryMeta.setText(UiI18n.pick(lang, "查看 / 载入 / 发送", "View / Load / Send"));
            }
        }
    }

    private void showArchivedDocsMenuDialog() {
        String lang = coordinator.getAppLanguage();
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p == null) return;
        ScrollView sv = new ScrollView(context);
        LinearLayout listCol = new LinearLayout(context);
        listCol.setOrientation(LinearLayout.VERTICAL);
        listCol.setPadding(theme.dp(16), theme.dp(10), theme.dp(16), theme.dp(12));
        sv.addView(listCol);

        final AlertDialog[] menuRef = new AlertDialog[1];

        if (p.docs == null || p.docs.isEmpty()) {
            TextView empty = theme.makeMutedLabel(UiI18n.pick(lang,
                    "该患者暂无已归档病历，核对并归档后将自动收纳至此。",
                    "No archived records yet. Confirmed documents will appear here."));
            empty.setPadding(0, theme.dp(12), 0, theme.dp(12));
            listCol.addView(empty);
        } else {
            for (int i = 0; i < p.docs.size(); i++) {
                final PatientStore.DocRecord doc = p.docs.get(i);
                int pending = YellowMarkEngine.countPending(doc.text);

                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setBackground(theme.rounded(UiTheme.COLOR_SURFACE, UiTheme.RADIUS_CONTROL, UiTheme.COLOR_BORDER_SUBTLE, 1));
                row.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rLp.topMargin = theme.dp(8);
                row.setLayoutParams(rLp);

                LinearLayout top = new LinearLayout(context);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);

                String recTimeLabel = doc.getRecordTime();
                String timeDisplay = !recTimeLabel.isEmpty() ? recTimeLabel : (doc.date + " " + doc.time);
                TextView t1 = new TextView(context);
                t1.setText(formatDocRecordTitle(doc.type, lang) + " · " + timeDisplay);
                t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                t1.setTypeface(Typeface.DEFAULT_BOLD);
                t1.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
                theme.applyTabularNums(t1);
                t1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                top.addView(t1);

                if (doc.isBackfill()) {
                    TextView bfBadge = theme.makeBadge(
                            UiI18n.pick(lang, "回补", "Backfill"),
                            theme.accentSoftBg(), theme.accentColor());
                    LinearLayout.LayoutParams bfLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    bfLp.rightMargin = theme.dp(4);
                    bfBadge.setLayoutParams(bfLp);
                    top.addView(bfBadge);
                }

                if (pending > 0) {
                    top.addView(theme.makeBadge(
                            UiI18n.pick(lang, pending + " 处待核", pending + " to verify"),
                            UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT));
                } else {
                    top.addView(theme.makeBadge(
                            UiI18n.pick(lang, "已核对", "Verified"),
                            UiTheme.COLOR_GREEN_BG, UiTheme.COLOR_GREEN_TEXT));
                }
                row.addView(top);

                String snippet = doc.text != null ? doc.text.replace("\n", " ") : "";
                if (snippet.length() > 64) snippet = snippet.substring(0, 64) + "...";
                TextView t2 = theme.makeMutedLabel(snippet);
                t2.setPadding(0, theme.dp(4), 0, theme.dp(8));
                row.addView(t2);

                LinearLayout btnRow = new LinearLayout(context);
                btnRow.setOrientation(LinearLayout.HORIZONTAL);
                btnRow.setGravity(Gravity.END);

                Button btnView = theme.makeCompactButton(UiI18n.pick(lang, "查看", "View"), UiTheme.COLOR_CARD, UiTheme.COLOR_TEXT_PRIMARY);
                btnView.setOnClickListener(v -> {
                    if (menuRef[0] != null) menuRef[0].dismiss();
                    showDocDetailDialog(doc);
                });

                Button btnLoad = theme.makeCompactButton(UiI18n.pick(lang, "载入", "Load"), UiTheme.COLOR_CARD, theme.accentColor());
                LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lLp.leftMargin = theme.dp(6);
                btnLoad.setLayoutParams(lLp);
                btnLoad.setOnClickListener(v -> {
                    if (menuRef[0] != null) menuRef[0].dismiss();
                    loadArchivedDoc(doc);
                    coordinator.toast(UiI18n.pick(lang, "已载入《", "Loaded: ")
                            + formatDocRecordTitle(doc.type, lang) + UiI18n.pick(lang, "》", ""));
                });

                Button btnHis = theme.makeCompactButton(UiI18n.pick(lang, "HIS分段", "HIS"), theme.accentSoftBg(), theme.accentColor());
                LinearLayout.LayoutParams hisLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                hisLp.leftMargin = theme.dp(6);
                btnHis.setLayoutParams(hisLp);
                btnHis.setOnClickListener(v -> {
                    if (menuRef[0] != null) menuRef[0].dismiss();
                    openHisSectionModalForArchivedDoc(doc);
                });

                Button btnType = theme.makeCompactButton(UiI18n.pick(lang, "发送打字", "Type"), theme.accentColor(), Color.WHITE);
                LinearLayout.LayoutParams tyLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tyLp.leftMargin = theme.dp(6);
                btnType.setLayoutParams(tyLp);
                btnType.setOnClickListener(v -> {
                    if (menuRef[0] != null) menuRef[0].dismiss();
                    sendArchivedDocDirectly(doc);
                });

                btnRow.addView(btnView);
                btnRow.addView(btnLoad);
                btnRow.addView(btnHis);
                btnRow.addView(btnType);
                row.addView(btnRow);

                row.setOnClickListener(v -> {
                    if (menuRef[0] != null) menuRef[0].dismiss();
                    showDocDetailDialog(doc);
                });
                listCol.addView(row);
            }
        }

        menuRef[0] = new AlertDialog.Builder(context)
                .setTitle(UiI18n.pick(lang, "已确认病历与归档文书（", "Archived Records (")
                        + p.bed + " " + p.name + UiI18n.pick(lang, "）", ")"))
                .setView(sv)
                .setNegativeButton(UiI18n.t(lang, "close"), null)
                .show();
    }

    private void sendArchivedDocDirectly(PatientStore.DocRecord doc) {
        if (doc == null) return;
        coordinator.sendTextWithYellowGuard(doc.text, false, () -> {
            doc.text = YellowMarkEngine.confirmAll(doc.text);
            doc.pendingYellowCount = 0;
            doc.updatedAtMs = System.currentTimeMillis();
            coordinator.getStore().save();
            coordinator.refreshAllTabs();
        });
    }

    private void showDocDetailDialog(PatientStore.DocRecord doc) {
        String lang = coordinator.getAppLanguage();
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);

        ScrollView sv = new ScrollView(context);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        TextView tv = new TextView(context);
        tv.setText(doc.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tv.setPadding(theme.dp(18), theme.dp(12), theme.dp(18), theme.dp(12));
        tv.setTextIsSelectable(true);
        sv.addView(tv);
        box.addView(sv);

        LinearLayout hisWrap = new LinearLayout(context);
        hisWrap.setPadding(theme.dp(18), theme.dp(8), theme.dp(18), theme.dp(4));
        Button btnDetailHis = theme.makePrimaryButton(UiI18n.pick(lang, "HIS 分段录入", "HIS Section Typing"));
        btnDetailHis.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        hisWrap.addView(btnDetailHis);
        box.addView(hisWrap);

        String recTimeStr = doc.getRecordTime();
        String titleTime = !recTimeStr.isEmpty() ? recTimeStr : (doc.date + " " + doc.time);
        AlertDialog detailDlg = new AlertDialog.Builder(context)
                .setTitle(formatDocRecordTitle(doc.type, lang) + " · " + titleTime)
                .setView(box)
                .setNeutralButton(UiI18n.t(lang, "delete"), (d, w) -> {
                    PatientStore.Patient p = coordinator.getActivePatient();
                    if (p != null) {
                        p.docs.remove(doc);
                        if (editingDocId != null && editingDocId.equals(doc.id)) {
                            editingDocId = null;
                            editorForceExpanded = false;
                            setBodyText("", false);
                        }
                        coordinator.getStore().save();
                        coordinator.refreshAllTabs();
                        coordinator.toast(UiI18n.pick(lang, "已删除文书", "Document deleted"));
                    }
                })
                .setNegativeButton(UiI18n.pick(lang, "重新载入编辑", "Load & Edit"), (d, w) -> {
                    loadArchivedDoc(doc);
                    coordinator.toast(UiI18n.pick(lang, "已载入原记录", "Loaded archived document"));
                })
                .setPositiveButton(UiI18n.pick(lang, "整篇发送打字", "Type Full Note"), (d, w) -> sendArchivedDocDirectly(doc))
                .show();

        btnDetailHis.setOnClickListener(v -> {
            detailDlg.dismiss();
            openHisSectionModalForArchivedDoc(doc);
        });
    }

    private void refreshOcrTypes() {
        String lang = coordinator.getAppLanguage();
        ocrTypeRow.removeAllViews();
        String[][] types = {
                {"数值检验单", UiI18n.pick(lang, "数值检验单", "Lab Panel")},
                {"图文检查报告", UiI18n.pick(lang, "图文检查报告", "Imaging/ECG")},
                {"外院病历/带药", UiI18n.pick(lang, "外院病历/带药", "External/Meds")}
        };
        for (int i = 0; i < types.length; i++) {
            final String typeKey = types[i][0];
            boolean active = typeKey.equals(activeOcrType);
            TextView tv = new TextView(context);
            tv.setText(types[i][1]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tv.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tv.setTextColor(active ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
            tv.setBackground(theme.rounded(active ? theme.accentSoftBg() : UiTheme.COLOR_SURFACE, 8));
            tv.setPadding(theme.dp(6), theme.dp(6), theme.dp(6), theme.dp(6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = theme.dp(6);
            tv.setLayoutParams(lp);
            tv.setOnClickListener(v -> {
                activeOcrType = typeKey;
                refreshOcrTypes();
            });
            ocrTypeRow.addView(tv);
        }
    }

    private void refreshGenModes() {
        String lang = coordinator.getAppLanguage();
        genModeRow.removeAllViews();
        String[][] modes = {
                {"要点成文", UiI18n.pick(lang, "要点成文", "Draft Note")},
                {"润色纠错", UiI18n.pick(lang, "润色纠错", "Polish & Fix")},
                {"模板填空", UiI18n.pick(lang, "模板填空", "Template Fill")}
        };
        for (String[] m : modes) {
            final String modeKey = m[0];
            boolean active = modeKey.equals(activeGenMode);
            TextView tv = new TextView(context);
            tv.setText(m[1]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tv.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tv.setTextColor(active ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
            tv.setBackground(active ? theme.rounded(UiTheme.COLOR_CARD, 8) : null);
            tv.setPadding(theme.dp(6), theme.dp(7), theme.dp(6), theme.dp(7));
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tv.setOnClickListener(v -> {
                activeGenMode = modeKey;
                refreshGenModes();
            });
            genModeRow.addView(tv);
        }
    }

    public void refreshMaterials() {
        String lang = coordinator.getAppLanguage();
        WorkSessionState session = coordinator.getSession();

        diarizedListBox.removeAllViews();
        List<DiarizedSegment> segments = session.getPendingTranscriptSegments();
        if (!segments.isEmpty()) {
            LinearLayout head = new LinearLayout(context);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hLp.topMargin = theme.dp(10);
            head.setLayoutParams(hLp);

            TextView lbl = theme.makeMutedLabel(UiI18n.pick(lang,
                    "录音转写（" + segments.size() + " 段，点角色标签可修正）",
                    "Transcript (" + segments.size() + " segs · tap role to edit)"));
            theme.applyTabularNums(lbl);
            lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(lbl);

            TextView clr = new TextView(context);
            clr.setText(UiI18n.pick(lang, "清空", "Clear"));
            clr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            clr.setTextColor(UiTheme.COLOR_RED_TEXT);
            clr.setOnClickListener(v -> {
                session.clearPendingTranscriptSegments();
                session.setActiveTranscriptText("");
                refreshMaterials();
            });
            head.addView(clr);
            diarizedListBox.addView(head);

            for (int i = 0; i < segments.size(); i++) {
                final int idx = i;
                DiarizedSegment seg = segments.get(i);
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.TOP);
                row.setBackground(theme.subtleSurfaceDrawable(8));
                row.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.topMargin = theme.dp(6);
                row.setLayoutParams(rLp);

                int badgeBg;
                int badgeFg;
                String roleText;
                if (seg.role == DiarizedSegment.Role.DOCTOR) {
                    badgeBg = theme.accentSoftBg();
                    badgeFg = theme.accentColor();
                    roleText = UiI18n.pick(lang, "医生", "Clinician");
                } else if (seg.role == DiarizedSegment.Role.PATIENT_OR_OTHER) {
                    badgeBg = UiTheme.COLOR_GREEN_BG;
                    badgeFg = UiTheme.COLOR_GREEN_TEXT;
                    roleText = UiI18n.pick(lang, "患者或其他人", "Patient/Other");
                } else {
                    badgeBg = UiTheme.COLOR_AMBER_BG;
                    badgeFg = UiTheme.COLOR_AMBER_TEXT;
                    roleText = UiI18n.pick(lang, "不确定", "Uncertain");
                }

                TextView roleTag = theme.makeBadge(roleText, badgeBg, badgeFg);
                LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rtLp.rightMargin = theme.dp(8);
                roleTag.setLayoutParams(rtLp);
                roleTag.setOnClickListener(v -> showRoleReassignDialog(idx, seg));
                row.addView(roleTag);

                TextView tvText = new TextView(context);
                tvText.setText(seg.text);
                tvText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                tvText.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
                tvText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(tvText);

                diarizedListBox.addView(row);
            }
        }

        ocrListBox.removeAllViews();
        List<String> ocrs = session.getPendingOcrTexts();
        if (!ocrs.isEmpty()) {
            LinearLayout head = new LinearLayout(context);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hLp.topMargin = theme.dp(10);
            head.setLayoutParams(hLp);

            TextView lbl = theme.makeMutedLabel(UiI18n.pick(lang,
                    "报告 OCR 素材（" + ocrs.size() + " 条）",
                    "OCR Extracts (" + ocrs.size() + ")"));
            theme.applyTabularNums(lbl);
            lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(lbl);

            TextView clr = new TextView(context);
            clr.setText(UiI18n.pick(lang, "清空", "Clear"));
            clr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            clr.setTextColor(UiTheme.COLOR_RED_TEXT);
            clr.setOnClickListener(v -> {
                session.clearPendingOcrTexts();
                refreshMaterials();
            });
            head.addView(clr);
            ocrListBox.addView(head);

            for (int i = 0; i < ocrs.size(); i++) {
                final int idx = i;
                String item = ocrs.get(i);
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(theme.subtleSurfaceDrawable(8));
                row.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.topMargin = theme.dp(6);
                row.setLayoutParams(rLp);

                TextView tv = new TextView(context);
                tv.setText(item.length() > 90 ? item.substring(0, 90) + "..." : item);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                tv.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
                tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(tv);

                TextView del = new TextView(context);
                del.setText(UiI18n.pick(lang, "移除", "Remove"));
                del.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                del.setTextColor(UiTheme.COLOR_RED_TEXT);
                del.setPadding(theme.dp(8), theme.dp(4), 0, theme.dp(4));
                del.setOnClickListener(v -> {
                    session.removePendingOcrText(idx);
                    refreshMaterials();
                });
                row.addView(del);
                ocrListBox.addView(row);
            }
        }
    }

    private void showRoleReassignDialog(int index, DiarizedSegment seg) {
        String lang = coordinator.getAppLanguage();
        String[] roleLabels = {
                UiI18n.pick(lang, "医生", "Clinician"),
                UiI18n.pick(lang, "患者或其他人", "Patient / Other"),
                UiI18n.pick(lang, "不确定", "Uncertain")
        };
        DiarizedSegment.Role[] roles = {
                DiarizedSegment.Role.DOCTOR,
                DiarizedSegment.Role.PATIENT_OR_OTHER,
                DiarizedSegment.Role.UNCERTAIN
        };
        new AlertDialog.Builder(context)
                .setTitle(UiI18n.pick(lang, "调整说话人角色", "Assign Speaker Role"))
                .setItems(roleLabels, (d, which) -> {
                    List<DiarizedSegment> updated = new ArrayList<>(coordinator.getSession().getPendingTranscriptSegments());
                    if (index >= 0 && index < updated.size()) {
                        updated.set(index, new DiarizedSegment(roles[which], seg.text));
                        coordinator.getSession().setPendingTranscriptSegments(updated);
                        coordinator.getSession().setActiveTranscriptText(DiarizedSegment.formatTranscript(updated));
                        refreshMaterials();
                    }
                })
                .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                .show();
    }

    /** Replaces only the target 0-based pending marker with verified plain text. */
    private static String replacePendingMarkWithPlain(String text, int targetPendingIdx, String newPlainText) {
        List<YellowMarkEngine.Segment> segs = YellowMarkEngine.parseSegments(text);
        StringBuilder out = new StringBuilder(text != null ? text.length() : 0);
        for (YellowMarkEngine.Segment seg : segs) {
            if (!seg.isPending()) {
                out.append(seg.getText());
            } else if (seg.getPendingIndex() == targetPendingIdx) {
                out.append(newPlainText != null ? newPlainText : "");
            } else {
                out.append(seg.getMarkerPrefix()).append(seg.getText()).append(YellowMarkEngine.MARKER_SUFFIX);
            }
        }
        return out.toString();
    }

    private void showYellowMarkConfirmEditDialog(int pendingIdx, String currentInnerText, Runnable onUpdated) {
        String lang = coordinator.getAppLanguage();
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(18), theme.dp(10), theme.dp(18), theme.dp(6));

        TextView hint = theme.makeMutedLabel(UiI18n.pick(lang,
                "可直接点击「确认转黑字」，或原地修改内容后确认。",
                "Tap Confirm to accept as verified text, or edit the text below first."));
        box.addView(hint);

        EditText et = theme.makeMultilineInput("", currentInnerText, 2);
        et.setSelection(et.getText().length());
        box.addView(et);

        new AlertDialog.Builder(context)
                .setTitle(UiI18n.pick(lang, "核对标黄待核项", "Verify Highlighted Item"))
                .setView(box)
                .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                .setPositiveButton(UiI18n.pick(lang, "确认转黑字", "Confirm"), (d, w) -> {
                    String edited = et.getText().toString();
                    String next = replacePendingMarkWithPlain(getCurrentBodyText(), pendingIdx, edited);
                    setBodyText(next, true);
                    if (onUpdated != null) onUpdated.run();
                    coordinator.refreshAllTabs();
                })
                .show();
    }

    private void renderYellowReview() {
        String lang = coordinator.getAppLanguage();
        String text = getCurrentBodyText();
        List<YellowMarkEngine.Segment> segments = YellowMarkEngine.parseSegments(text);
        int pendingCount = YellowMarkEngine.countPending(text);

        if (pendingCount > 0) {
            tvPendingCountBadge.setText(UiI18n.pick(lang, pendingCount + " 处待核", pendingCount + " to verify"));
            tvPendingCountBadge.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, UiTheme.RADIUS_BADGE));
            tvPendingCountBadge.setTextColor(UiTheme.COLOR_AMBER_TEXT);
            btnConfirmAll.setVisibility(View.VISIBLE);
        } else {
            tvPendingCountBadge.setText(UiI18n.pick(lang, "已核对完成", "Verified"));
            tvPendingCountBadge.setBackground(theme.rounded(UiTheme.COLOR_GREEN_BG, UiTheme.RADIUS_BADGE));
            tvPendingCountBadge.setTextColor(UiTheme.COLOR_GREEN_TEXT);
            btnConfirmAll.setVisibility(View.GONE);
        }

        if (text.isEmpty()) {
            tvReviewBody.setText(UiI18n.pick(lang,
                    "暂无文书正文。完成语音或报告采集后点击「生成文书」，或切换至「源码编辑」直接书写。",
                    "No draft content yet. Record voice or OCR a report and tap Generate, or switch to Source Edit."));
            tvReviewBody.setTextColor(UiTheme.COLOR_TEXT_MUTED);
            return;
        }
        tvReviewBody.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        SpannableStringBuilder ssb = new SpannableStringBuilder();
        for (YellowMarkEngine.Segment seg : segments) {
            int start = ssb.length();
            ssb.append(seg.getText());
            int end = ssb.length();
            if (seg.isPending()) {
                final int pendingIdx = seg.getPendingIndex();
                final String innerText = seg.getText();
                ssb.setSpan(new BackgroundColorSpan(UiTheme.COLOR_AMBER_BG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new ForegroundColorSpan(UiTheme.COLOR_AMBER_TEXT), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new ClickableSpan() {
                    @Override
                    public void onClick(View widget) {
                        showYellowMarkConfirmEditDialog(pendingIdx, innerText, null);
                    }

                    @Override
                    public void updateDrawState(TextPaint ds) {
                        ds.setUnderlineText(false);
                        ds.setColor(UiTheme.COLOR_AMBER_TEXT);
                    }
                }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        tvReviewBody.setText(ssb);
    }

    private void updateEditorCardVisibility() {
        if (yellowReviewCard == null) return;
        boolean hasActiveBody = !getCurrentBodyText().trim().isEmpty();
        boolean visible = editorForceExpanded || aiBusy || editingDocId != null || hasActiveBody;
        yellowReviewCard.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void confirmAllAndArchive() {
        String lang = coordinator.getAppLanguage();
        String cur = getCurrentBodyText().trim();
        if (cur.isEmpty()) {
            coordinator.toast(UiI18n.pick(lang, "当前没有可确认的文书内容", "No document content to confirm"));
            return;
        }
        String clean = YellowMarkEngine.confirmAll(cur).trim();
        long recordTimeMs = getEffectiveRecordTimeMillis();
        boolean isBackfill = backfillChecked;
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p != null) {
            boolean updatedExisting = false;
            long now = System.currentTimeMillis();
            if (editingDocId != null) {
                for (PatientStore.DocRecord d : p.docs) {
                    if (editingDocId.equals(d.id)) {
                        d.text = MedicalPromptBuilder.applyRecordTimeToDocumentHeader(clean, recordTimeMs);
                        d.updatedAtMs = now;
                        d.pendingYellowCount = 0;
                        d.setRecordTime(recordTimeMs);
                        d.setBackfill(isBackfill);
                        d.date = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(recordTimeMs));
                        d.time = new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(recordTimeMs));
                        clearDraftKeysForRecordType(p, d.type, activeDocType);
                        p.clearDraftForDocType(getActiveDocTypeId());
                        updatedExisting = true;
                        coordinator.getStore().save();
                        break;
                    }
                }
            }
            if (!updatedExisting) {
                coordinator.getStore().archiveDocument(p, getActiveDocTypeId(), clean, recordTimeMs, isBackfill);
                clearDraftKeysForDocType(p, activeDocType);
                p.clearDraftForDocType(getActiveDocTypeId());
                coordinator.getStore().save();
            }
        }
        editingDocId = null;
        editorForceExpanded = false;
        selectedRecordTimeMillis = 0L;
        backfillChecked = false;
        enteredFromHistoricalPending = false;
        syncingText = true;
        etSourceBody.setText("");
        syncingText = false;
        coordinator.getSession().setDraftTextClean("");
        renderYellowReview();
        refreshRecordTimeCard();
        updateEditorCardVisibility();
        updateByteCounter();
        coordinator.refreshAllTabs();
        coordinator.toast(UiI18n.pick(lang,
                "已核对完成并收纳入「已确认病历」",
                "Verified and archived to Confirmed Records"));
    }

    private void showFullscreenProofreadDialog() {
        String lang = coordinator.getAppLanguage();
        final Dialog dlg = new Dialog(context, android.R.style.Theme_Material_Light_NoActionBar);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiTheme.COLOR_CANVAS);

        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(UiTheme.COLOR_CARD);
        top.setPadding(theme.dp(16), theme.dp(14), theme.dp(16), theme.dp(14));

        TextView tvTitle = theme.makeSectionTitle(UiI18n.pick(lang, "全屏精校 · ", "Fullscreen · ")
                + UiI18n.docTitleById(activeDocType, lang));
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(tvTitle);

        TextView btnDone = new TextView(context);
        btnDone.setText(UiI18n.pick(lang, "完成返回", "Done"));
        btnDone.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnDone.setTypeface(Typeface.DEFAULT_BOLD);
        btnDone.setTextColor(theme.accentColor());
        btnDone.setOnClickListener(v -> dlg.dismiss());
        top.addView(btnDone);
        root.addView(top);
        root.addView(theme.makeDivider());

        LinearLayout segWrap = new LinearLayout(context);
        segWrap.setPadding(theme.dp(16), theme.dp(10), theme.dp(16), theme.dp(6));
        LinearLayout seg = new LinearLayout(context);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
        seg.setPadding(theme.dp(3), theme.dp(3), theme.dp(3), theme.dp(3));
        segWrap.addView(seg, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final boolean[] fsReview = {reviewMode};
        TextView fsTabReview = new TextView(context);
        fsTabReview.setText(UiI18n.pick(lang, "校对视图（点黄字确认/修改）", "Review (Tap Highlight)"));
        fsTabReview.setGravity(Gravity.CENTER);
        fsTabReview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        fsTabReview.setPadding(theme.dp(8), theme.dp(8), theme.dp(8), theme.dp(8));
        fsTabReview.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView fsTabSource = new TextView(context);
        fsTabSource.setText(UiI18n.pick(lang, "源码编辑", "Source Edit"));
        fsTabSource.setGravity(Gravity.CENTER);
        fsTabSource.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        fsTabSource.setPadding(theme.dp(8), theme.dp(8), theme.dp(8), theme.dp(8));
        fsTabSource.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        seg.addView(fsTabReview);
        seg.addView(fsTabSource);
        root.addView(segWrap);

        ScrollView fsScroll = new ScrollView(context);
        fsScroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout bodyWrap = new LinearLayout(context);
        bodyWrap.setOrientation(LinearLayout.VERTICAL);
        bodyWrap.setPadding(theme.dp(16), theme.dp(6), theme.dp(16), theme.dp(16));
        fsScroll.addView(bodyWrap);

        TextView fsReviewTv = new TextView(context);
        fsReviewTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        fsReviewTv.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        fsReviewTv.setLineSpacing(theme.dp(6), 1.0f);
        fsReviewTv.setBackground(theme.cardDrawable());
        fsReviewTv.setPadding(theme.dp(14), theme.dp(14), theme.dp(14), theme.dp(14));
        fsReviewTv.setMovementMethod(LinkMovementMethod.getInstance());
        fsReviewTv.setHighlightColor(Color.TRANSPARENT);
        bodyWrap.addView(fsReviewTv);

        EditText fsEdit = theme.makeMultilineInput(
                UiI18n.pick(lang, "在此编辑病历正文", "Edit note body"),
                getCurrentBodyText(), 14);
        fsEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        bodyWrap.addView(fsEdit);
        root.addView(fsScroll);

        Runnable syncFsUi = new Runnable() {
            @Override
            public void run() {
                String cur = getCurrentBodyText();
                List<YellowMarkEngine.Segment> segs = YellowMarkEngine.parseSegments(cur);
                SpannableStringBuilder ssb = new SpannableStringBuilder();
                for (YellowMarkEngine.Segment s : segs) {
                    int st = ssb.length();
                    ssb.append(s.getText());
                    int en = ssb.length();
                    if (s.isPending()) {
                        final int pIdx = s.getPendingIndex();
                        final String inner = s.getText();
                        ssb.setSpan(new BackgroundColorSpan(UiTheme.COLOR_AMBER_BG), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        ssb.setSpan(new ForegroundColorSpan(UiTheme.COLOR_AMBER_TEXT), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        ssb.setSpan(new ClickableSpan() {
                            @Override
                            public void onClick(View widget) {
                                showYellowMarkConfirmEditDialog(pIdx, inner, () -> {
                                    fsEdit.setText(getCurrentBodyText());
                                    run();
                                });
                            }

                            @Override
                            public void updateDrawState(TextPaint ds) {
                                ds.setUnderlineText(false);
                                ds.setColor(UiTheme.COLOR_AMBER_TEXT);
                            }
                        }, st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                fsReviewTv.setText(ssb);
                fsTabReview.setBackground(fsReview[0] ? theme.rounded(UiTheme.COLOR_CARD, 8) : null);
                fsTabReview.setTextColor(fsReview[0] ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
                fsTabReview.setTypeface(fsReview[0] ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                fsTabSource.setBackground(!fsReview[0] ? theme.rounded(UiTheme.COLOR_CARD, 8) : null);
                fsTabSource.setTextColor(!fsReview[0] ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
                fsTabSource.setTypeface(!fsReview[0] ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                fsReviewTv.setVisibility(fsReview[0] ? View.VISIBLE : View.GONE);
                fsEdit.setVisibility(fsReview[0] ? View.GONE : View.VISIBLE);
            }
        };

        fsTabReview.setOnClickListener(v -> {
            fsReview[0] = true;
            reviewMode = true;
            syncFsUi.run();
            updateEditorModeUi();
        });
        fsTabSource.setOnClickListener(v -> {
            fsReview[0] = false;
            reviewMode = false;
            fsEdit.setText(getCurrentBodyText());
            syncFsUi.run();
            updateEditorModeUi();
        });
        fsEdit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (!fsReview[0]) {
                    setBodyText(s.toString(), false);
                }
            }
        });

        LinearLayout foot = new LinearLayout(context);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setBackgroundColor(UiTheme.COLOR_CARD);
        foot.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));
        Button fsConfirm = theme.makePrimaryButton(UiI18n.pick(lang, "一键确认全部并收纳", "Confirm All & Archive"));
        fsConfirm.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        fsConfirm.setOnClickListener(v -> {
            dlg.dismiss();
            confirmAllAndArchive();
        });
        foot.addView(fsConfirm);
        root.addView(theme.makeDivider());
        root.addView(foot);

        syncFsUi.run();
        dlg.setContentView(root);
        dlg.show();
    }

    private void updateEditorModeUi() {
        tabReviewMode.setBackground(reviewMode ? theme.rounded(UiTheme.COLOR_CARD, 8) : null);
        tabReviewMode.setTextColor(reviewMode ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
        tabReviewMode.setTypeface(reviewMode ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

        tabSourceMode.setBackground(!reviewMode ? theme.rounded(UiTheme.COLOR_CARD, 8) : null);
        tabSourceMode.setTextColor(!reviewMode ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
        tabSourceMode.setTypeface(!reviewMode ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

        reviewScrollBox.setVisibility(reviewMode ? View.VISIBLE : View.GONE);
        etSourceBody.setVisibility(reviewMode ? View.GONE : View.VISIBLE);
    }

    private void updateDelayToggleStyle() {
        String lang = coordinator.getAppLanguage();
        tvDelayToggle.setText(delay3sEnabled
                ? UiI18n.pick(lang, "3秒倒计时:开", "3s Delay: ON")
                : UiI18n.pick(lang, "3秒倒计时:关", "3s Delay: OFF"));
        tvDelayToggle.setTextColor(delay3sEnabled ? theme.accentColor() : UiTheme.COLOR_TEXT_MUTED);
    }

    private void toggleTypingModeQuick() {
        String lang = coordinator.getAppLanguage();
        int cur = coordinator.getBle().getTypingMode();
        int next = (cur == BleSessionManager.TYPING_MODE_UNICODE)
                ? BleSessionManager.TYPING_MODE_GBK
                : BleSessionManager.TYPING_MODE_UNICODE;
        coordinator.getBle().setTypingMode(next);
        updateByteCounter();
        coordinator.refreshAllTabs();
        coordinator.toast(UiI18n.pick(lang, "已切换输入编码：", "Input encoding: ")
                + (next == BleSessionManager.TYPING_MODE_UNICODE
                ? UiI18n.pick(lang, "Unicode（Word / Win11）", "Unicode (Word / Win11)")
                : UiI18n.pick(lang, "GBK（医院 HIS / Win10）", "GBK (HIS / Win10)")));
    }

    private void updateByteCounter() {
        int bytes = getCurrentBodyText().getBytes(StandardCharsets.UTF_8).length;
        tvByteCounter.setText(bytes + " / 32768 B");
        int mode = coordinator.getBle().getTypingMode();
        String modeShort = (mode == BleSessionManager.TYPING_MODE_UNICODE) ? "Unicode(Word)" : "GBK(HIS)";
        String lang = coordinator.getAppLanguage();
        int spd = coordinator.getBle().getSpeedLevel();
        String spdLbl = spd == 1 ? UiI18n.pick(lang, "极速", "Fast")
                : (spd == 3 ? UiI18n.pick(lang, "稳妥", "Safe") : UiI18n.pick(lang, "标准", "Normal"));
        tvSendMeta.setText(modeShort + " · " + spdLbl + " ▾");
    }

    public void refreshBleSnapshot(BleSessionManager.SessionSnapshot snapshot) {
        if (btnSendEsp32 == null) return;
        String lang = coordinator.getAppLanguage();
        updateByteCounter();
        boolean busyOrCountdown = (countdownLabel != null)
                || snapshot.isTyping()
                || coordinator.getBle().isBusyTyping();
        if (btnHisSection != null) {
            btnHisSection.setEnabled(!busyOrCountdown);
            btnHisSection.setAlpha(busyOrCountdown ? 0.5f : 1.0f);
            btnHisSection.setBackground(theme.rounded(theme.accentSoftBg(), UiTheme.RADIUS_BUTTON));
            btnHisSection.setTextColor(theme.accentColor());
        }
        if (countdownLabel != null) {
            btnSendEsp32.setText(countdownLabel);
            btnSendEsp32.setBackground(theme.rounded(UiTheme.COLOR_AMBER_TEXT, UiTheme.RADIUS_BUTTON));
            progressBar.setVisibility(View.GONE);
            return;
        }
        if (snapshot.isTyping() || coordinator.getBle().isBusyTyping()) {
            btnSendEsp32.setText(UiI18n.pick(lang,
                    "打字中 " + snapshot.getTypingProgressPercent() + "% · 点击紧急停止",
                    "Typing " + snapshot.getTypingProgressPercent() + "% · Tap to Stop"));
            btnSendEsp32.setBackground(theme.rounded(UiTheme.COLOR_RED_SOLID, UiTheme.RADIUS_BUTTON));
            progressBar.setVisibility(View.VISIBLE);
            progressBar.setProgress(snapshot.getTypingProgressPercent());
        } else if (!snapshot.isConnected()) {
            btnSendEsp32.setText(UiI18n.pick(lang, "打字机未连接 · 前往绑定", "Typer Offline · Connect"));
            btnSendEsp32.setBackground(theme.rounded(theme.accentColor(), UiTheme.RADIUS_BUTTON));
            progressBar.setVisibility(View.GONE);
        } else {
            btnSendEsp32.setText(UiI18n.pick(lang, "发送到电脑打字", "Send to PC Typer"));
            btnSendEsp32.setBackground(theme.rounded(theme.accentColor(), UiTheme.RADIUS_BUTTON));
            progressBar.setVisibility(View.GONE);
        }
    }

    private void showOcrPickerDialog() {
        String lang = coordinator.getAppLanguage();
        String[] opts = {
                UiI18n.pick(lang, "高清拍照识别（" + activeOcrType + "）", "Take HD Photo (" + activeOcrType + ")"),
                UiI18n.pick(lang, "从相册选择图片识别", "Pick Image from Gallery")
        };
        new AlertDialog.Builder(context)
                .setTitle(UiI18n.pick(lang, "选择报告图片来源", "Select Report Image Source"))
                .setItems(opts, (d, which) -> {
                    AppCoordinator.PhotoOcrCallback cb = new AppCoordinator.PhotoOcrCallback() {
                        @Override
                        public void onOcrSuccess(String extractedText) {
                            coordinator.getSession().addPendingOcrText(extractedText);
                            refreshMaterials();
                            coordinator.toast(UiI18n.pick(lang, "报告识别完成，已加入素材", "Report OCR added to materials"));
                        }

                        @Override
                        public void onOcrError(String message) {
                            coordinator.toast(message);
                        }
                    };
                    if (which == 0) {
                        coordinator.launchCameraOcr(activeOcrType, cb);
                    } else {
                        coordinator.launchGalleryOcr(activeOcrType, cb);
                    }
                })
                .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                .show();
    }

    private void triggerAiGeneration() {
        if (aiBusy) return;
        String lang = coordinator.getAppLanguage();
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p == null) return;

        ClinicalDocumentSpec catalogSpec = ClinicalDocCatalog.resolve(activeDocType);
        String targetLabel = UiI18n.docTitleById(activeDocType, lang);
        boolean polishMode = "润色纠错".equals(activeGenMode);
        boolean englishMode = UiI18n.isEn(lang);
        boolean englishPolish = polishMode && englishMode;
        String effectiveCatalogId = catalogSpec != null ? catalogSpec.id : "admission_record";

        WorkSessionState session = coordinator.getSession();
        StringBuilder combined = new StringBuilder();
        if (englishPolish) {
            combined.append("TASK: Polish and error-correct the existing drafted clinical document. ")
                    .append("Preserve its clinical meaning and every existing fact; do not invent, guess, or add any patient fact, time, result, medication, diagnosis, or finding. ")
                    .append("Return only the polished English clinical document in plain text, following the English template structure. ")
                    .append("Use no Markdown decoration such as headings, emphasis, backticks, tables, code fences, horizontal rules, or bullet symbols. ")
                    .append("Write any uncertain or unconfirmed wording as {{VERIFY:...}} and never emit any Chinese verification marker.\n\n");
        }
        combined.append(UiI18n.pick(lang, "患者信息：", "Patient: ")).append(p.displayLabel());
        if (!p.admNo.isEmpty()) combined.append(UiI18n.pick(lang, "，住院号：", ", ID: ")).append(p.admNo);
        if (!p.diag.isEmpty()) combined.append(UiI18n.pick(lang, "，诊断：", ", Diagnosis: ")).append(p.diag);
        if (!PatientRecord.normalizeCaseType(p.caseType).isEmpty()) {
            combined.append(UiI18n.pick(lang, "，病例分型：", ", Case Type: ")).append(p.caseType);
        }
        combined.append("\n");

        List<DiarizedSegment> segs = session.getPendingTranscriptSegments();
        if (!segs.isEmpty()) {
            combined.append(UiI18n.pick(lang, "\n【医患录音转写】\n", "\n[Voice Transcript]\n"))
                    .append(DiarizedSegment.formatTranscript(segs)).append("\n");
        } else if (!session.getActiveTranscriptText().isEmpty()) {
            combined.append(UiI18n.pick(lang, "\n【医生口述转写】\n", "\n[Clinician Dictation]\n"))
                    .append(session.getActiveTranscriptText()).append("\n");
        }

        List<String> ocrs = session.getPendingOcrTexts();
        if (!ocrs.isEmpty()) {
            combined.append(UiI18n.pick(lang, "\n【检验检查 OCR】\n", "\n[Report OCR]\n"));
            for (String s : ocrs) combined.append("- ").append(s).append("\n");
        }

        String notes = etNotes.getText().toString().trim();
        if (!notes.isEmpty()) {
            combined.append(UiI18n.pick(lang, "\n【补充要点】\n", "\n[Additional Notes]\n")).append(notes).append("\n");
        }
        String existingBody = getCurrentBodyText().trim();
        if (polishMode && !existingBody.isEmpty()) {
            combined.append(UiI18n.pick(lang, "\n【待润色正文】\n", "\n[Draft to Polish]\n")).append(existingBody).append("\n");
        }

        if (segs.isEmpty() && session.getActiveTranscriptText().isEmpty()
                && ocrs.isEmpty() && notes.isEmpty() && existingBody.isEmpty()) {
            coordinator.toast(UiI18n.pick(lang,
                    "请先录音转写、拍报告或填写补充要点",
                    "Record audio, scan a report, or enter clinical notes first"));
            return;
        }

        AppCoordinator.ApiConfig api = coordinator.getApiConfig();
        if (api.apiKey.trim().isEmpty()) {
            coordinator.switchTab(AppCoordinator.TAB_SETTINGS);
            coordinator.toast(UiI18n.t(lang, "error_api_key"));
            return;
        }

        String historyContext = coordinator.getStore().buildHistoryContext(
                p, catalogSpec != null ? catalogSpec.titleZh : activeDocType);
        boolean maskEnabled = coordinator.getStore().getMaskPhoneAndId();

        final String requestPatientId = p.id;
        final String requestDocType = getActiveDocTypeId();

        aiBusy = true;
        editorForceExpanded = true;
        updateEditorCardVisibility();
        btnGenerate.setEnabled(false);
        btnGenerate.setText(UiI18n.pick(lang,
                "正在流式生成《" + targetLabel + "》...",
                "Generating: " + targetLabel + "..."));
        if (!polishMode) {
            editingDocId = null;
        }
        setBodyText("", false);

        AiMedicalClient.StreamCallback streamCb = new AiMedicalClient.StreamCallback() {
            @Override
            public void onDelta(String chunk) {
                coordinator.runOnUi(() -> {
                    if (!isSameGenerationTarget(requestPatientId, requestDocType)) return;
                    syncingText = true;
                    etSourceBody.append(chunk);
                    syncingText = false;
                    renderYellowReview();
                    updateByteCounter();
                });
            }

            @Override
            public void onComplete(String fullText) {
                coordinator.runOnUi(() -> {
                    aiBusy = false;
                    btnGenerate.setEnabled(true);
                    if (isSameGenerationTarget(requestPatientId, requestDocType)) {
                        setBodyText(fullText, true);
                        reviewMode = true;
                        updateEditorModeUi();
                        refresh();
                        coordinator.toast(UiI18n.pick(lang,
                                "文书生成完成，标黄项可单点确认或修改",
                                "Draft generated. Tap yellow items to verify or edit."));
                    } else {
                        PatientStore.Patient targetPat = findPatientById(requestPatientId);
                        if (targetPat != null) {
                            AppCoordinator.setCanonicalDraft(targetPat, requestDocType, fullText);
                            coordinator.getStore().save();
                        }
                        refresh();
                        coordinator.toast(UiI18n.pick(lang,
                                "原患者文书已生成并保存至对应草稿",
                                "Previous patient's draft generated and saved"));
                    }
                });
            }

            @Override
            public void onError(String message) {
                coordinator.runOnUi(() -> {
                    aiBusy = false;
                    btnGenerate.setEnabled(true);
                    refresh();
                    coordinator.toast(message);
                });
            }
        };

        final long requestRecordTimeMs = getEffectiveRecordTimeMillis();
        if (englishPolish) {
            CatalogStreamClient.generateCatalogRecordStream(
                    api.preset,
                    api.baseUrl,
                    api.chatModel,
                    api.apiKey,
                    effectiveCatalogId,
                    "en",
                    combined.toString(),
                    historyContext,
                    maskEnabled,
                    requestRecordTimeMs,
                    streamCb);
        } else if ((catalogSpec != null || englishMode) && !polishMode) {
            CatalogStreamClient.generateCatalogRecordStream(
                    api.preset,
                    api.baseUrl,
                    api.chatModel,
                    api.apiKey,
                    effectiveCatalogId,
                    lang,
                    combined.toString(),
                    historyContext,
                    maskEnabled,
                    requestRecordTimeMs,
                    streamCb);
        } else {
            PatientStore.CustomTemplate tpl = coordinator.getActiveTemplate();
            String targetFormat = catalogSpec != null
                    ? UiI18n.skeleton(catalogSpec, lang)
                    : (tpl != null ? tpl.content : "");
            MedicalPromptBuilder.GenerationMode mode =
                    MedicalPromptBuilder.GenerationMode.fromLegacy(activeGenMode, targetLabel);
            AiMedicalClient.generateRecordStream(
                    api.preset,
                    api.baseUrl,
                    api.chatModel,
                    api.apiKey,
                    targetLabel,
                    targetFormat,
                    mode,
                    false,
                    combined.toString(),
                    historyContext,
                    maskEnabled,
                    requestRecordTimeMs,
                    streamCb);
        }
    }

    private boolean isSameGenerationTarget(String reqPatientId, String reqDocType) {
        PatientStore.Patient cur = coordinator.getActivePatient();
        return cur != null
                && reqPatientId != null && reqPatientId.equals(cur.id)
                && reqDocType != null && reqDocType.equals(getActiveDocTypeId());
    }

    private PatientStore.Patient findPatientById(String patientId) {
        if (patientId == null || patientId.isEmpty()) return null;
        for (PatientStore.Patient candidate : coordinator.getStore().patients) {
            if (candidate != null && patientId.equals(candidate.id)) return candidate;
        }
        return null;
    }

    private void onSendButtonClicked() {
        String lang = coordinator.getAppLanguage();
        if (coordinator.getBle().isBusyTyping() || countdownLabel != null) {
            coordinator.getBle().sendStopCommand();
            countdownLabel = null;
            refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
            coordinator.toast(UiI18n.pick(lang, "已停止发送", "Typing stopped"));
            return;
        }
        String text = getCurrentBodyText();
        if (text.trim().isEmpty()) {
            PatientStore.Patient p = coordinator.getActivePatient();
            if (p != null && p.docs != null && !p.docs.isEmpty()) {
                coordinator.toast(UiI18n.pick(lang,
                        "当前草稿为空，请从「已确认病历」选择发送",
                        "Draft is empty. Pick a document from Confirmed Records."));
                showArchivedDocsMenuDialog();
            } else {
                coordinator.toast(UiI18n.pick(lang, "待发送内容为空", "Nothing to send"));
            }
            return;
        }
        coordinator.sendTextWithYellowGuard(text, false, () -> {
            setBodyText(YellowMarkEngine.confirmAll(text), true);
            coordinator.refreshAllTabs();
        });
    }

    private void openHisSectionModalForCurrentDoc() {
        String lang = coordinator.getAppLanguage();
        String fullText = getCurrentBodyText();
        if (fullText.trim().isEmpty()) {
            PatientStore.Patient p = coordinator.getActivePatient();
            if (p != null && p.docs != null && !p.docs.isEmpty()) {
                coordinator.toast(UiI18n.pick(lang,
                        "当前草稿为空，请从「已确认病历」选择文书分段录入",
                        "Draft is empty. Pick an archived record for HIS section typing."));
                showArchivedDocsMenuDialog();
            } else {
                coordinator.toast(UiI18n.pick(lang, "文书正文为空", "Document body is empty"));
            }
            return;
        }
        if (activeHisModal != null) {
            activeHisModal.dismiss();
        }
        activeHisModal = new HisSectionModal(
                context,
                coordinator,
                UiI18n.docTitleById(activeDocType, lang),
                fullText,
                updated -> {
                    setBodyText(updated, true);
                    coordinator.refreshAllTabs();
                },
                this::switchToReviewMode
        );
        activeHisModal.show();
    }

    private void openHisSectionModalForArchivedDoc(PatientStore.DocRecord doc) {
        String lang = coordinator.getAppLanguage();
        if (doc == null || doc.text == null || doc.text.trim().isEmpty()) {
            coordinator.toast(UiI18n.pick(lang, "该归档文书正文为空", "Archived record is empty"));
            return;
        }
        if (activeHisModal != null) {
            activeHisModal.dismiss();
        }
        String label = formatDocRecordTitle(doc.type, lang);
        activeHisModal = new HisSectionModal(
                context,
                coordinator,
                label,
                doc.text,
                updated -> {
                    doc.text = updated;
                    doc.pendingYellowCount = YellowMarkEngine.countPending(updated);
                    doc.updatedAtMs = System.currentTimeMillis();
                    if (editingDocId != null && editingDocId.equals(doc.id)) {
                        setBodyText(updated, false);
                    }
                    coordinator.getStore().save();
                    coordinator.refreshAllTabs();
                },
                () -> {
                    loadArchivedDoc(doc);
                    switchToReviewMode();
                }
        );
        activeHisModal.show();
    }

    private void archiveCurrentDocument() {
        String lang = coordinator.getAppLanguage();
        String txt = getCurrentBodyText().trim();
        if (txt.isEmpty()) {
            coordinator.toast(UiI18n.pick(lang, "文书正文为空，无法归档", "Document is empty"));
            return;
        }
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p == null) return;

        if (editingDocId != null) {
            for (PatientStore.DocRecord d : p.docs) {
                if (editingDocId.equals(d.id)) {
                    String archivedTitle = formatDocRecordTitle(d.type, lang);
                    new AlertDialog.Builder(context)
                            .setTitle(UiI18n.pick(lang, "归档方式", "Archive Option"))
                            .setMessage(UiI18n.pick(lang,
                                    "当前正在编辑已归档的《" + archivedTitle + "》，请选择覆盖原记录或另存为新文书",
                                    "Editing archived " + archivedTitle + ". Overwrite or save as a new record?"))
                            .setNegativeButton(UiI18n.pick(lang, "另存为新文书", "Save as New"), (dlg, w) -> saveNewDoc(p, txt))
                            .setPositiveButton(UiI18n.pick(lang, "覆盖原记录", "Overwrite"), (dlg, w) -> {
                                long recordTimeMs = getEffectiveRecordTimeMillis();
                                d.text = MedicalPromptBuilder.applyRecordTimeToDocumentHeader(txt, recordTimeMs);
                                d.updatedAtMs = System.currentTimeMillis();
                                d.pendingYellowCount = YellowMarkEngine.countPending(d.text);
                                d.setRecordTime(recordTimeMs);
                                d.setBackfill(backfillChecked);
                                d.date = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(recordTimeMs));
                                d.time = new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(recordTimeMs));
                                clearDraftKeysForRecordType(p, d.type, activeDocType);
                                p.clearDraftForDocType(getActiveDocTypeId());
                                coordinator.getStore().save();
                                finishArchiveCollapseIfConfirmed(d.pendingYellowCount,
                                        UiI18n.pick(lang, "已覆盖更新原记录", "Updated existing record"));
                            })
                            .show();
                    return;
                }
            }
        }
        saveNewDoc(p, txt);
    }

    private void saveNewDoc(PatientStore.Patient p, String txt) {
        String lang = coordinator.getAppLanguage();
        String typeKey = getActiveDocTypeId();
        long recordTimeMs = getEffectiveRecordTimeMillis();
        PatientStore.DocRecord rec = coordinator.getStore().archiveDocument(
                p, typeKey, txt, recordTimeMs, backfillChecked);
        clearDraftKeysForDocType(p, activeDocType);
        p.clearDraftForDocType(typeKey);
        editingDocId = rec.id;
        coordinator.getStore().save();
        finishArchiveCollapseIfConfirmed(rec.pendingYellowCount,
                UiI18n.pick(lang, "已归档至 ", "Archived for ") + p.bed + " " + p.name);
    }

    private void finishArchiveCollapseIfConfirmed(int pendingCount, String fallbackToast) {
        String lang = coordinator.getAppLanguage();
        if (pendingCount == 0) {
            editingDocId = null;
            editorForceExpanded = false;
            selectedRecordTimeMillis = 0L;
            backfillChecked = false;
            enteredFromHistoricalPending = false;
            syncingText = true;
            etSourceBody.setText("");
            syncingText = false;
            coordinator.getSession().setDraftTextClean("");
            renderYellowReview();
            refreshRecordTimeCard();
            updateEditorCardVisibility();
            updateByteCounter();
            coordinator.refreshAllTabs();
            coordinator.toast(UiI18n.pick(lang,
                    "已核对完成并收纳入「已确认病历」",
                    "Verified and moved to Confirmed Records"));
        } else {
            coordinator.refreshAllTabs();
            coordinator.toast(fallbackToast);
        }
    }

    private void pasteFromClipboard() {
        String lang = coordinator.getAppLanguage();
        ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence txt = cm.getPrimaryClip().getItemAt(0).coerceToText(context);
            if (txt != null && txt.length() > 0) {
                setBodyText(txt.toString());
                coordinator.toast(UiI18n.pick(lang, "已粘贴剪贴板内容", "Pasted from clipboard"));
                return;
            }
        }
        coordinator.toast(UiI18n.pick(lang, "剪贴板为空", "Clipboard is empty"));
    }

    private void saveBodyToActivePatient(String text, boolean persistImmediately) {
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p != null) {
            migrateLegacyDraftIfNeeded(p, false);
            String canonical = getActiveDocTypeId();
            boolean updatedDoc = false;
            if (editingDocId != null) {
                for (PatientStore.DocRecord d : p.docs) {
                    if (editingDocId.equals(d.id)) {
                        d.text = text;
                        d.updatedAtMs = System.currentTimeMillis();
                        d.pendingYellowCount = YellowMarkEngine.countPending(text);
                        clearDraftKeysForRecordType(p, d.type, canonical);
                        updatedDoc = true;
                        break;
                    }
                }
            }
            if (!updatedDoc) {
                AppCoordinator.setCanonicalDraft(p, canonical, text);
            }
        }
        if (persistImmediately) {
            coordinator.getStore().save();
        }
    }

    private void showPatientSwitcherDialog() {
        String lang = coordinator.getAppLanguage();
        if (aiBusy) {
            coordinator.toast(UiI18n.pick(lang,
                    "文书正在流式生成，请等待完成后再切换患者",
                    "Wait for generation to complete before switching patient"));
            return;
        }
        new PatientPickerDrawerDialog(context, coordinator, patientId -> {
            coordinator.setActivePatientById(patientId);
            coordinator.refreshAllTabs();
        }).show();
    }

    private void showEditPatientDialog() {
        String lang = coordinator.getAppLanguage();
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p == null) return;

        ScrollView sv = new ScrollView(context);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(18), theme.dp(8), theme.dp(18), theme.dp(8));
        sv.addView(box);

        EditText etBed = theme.makeInput(UiI18n.pick(lang, "床号", "Bed No."), p.bed);
        EditText etName = theme.makeInput(UiI18n.pick(lang, "姓名", "Name"), p.name);
        EditText etSex = theme.makeInput(UiI18n.pick(lang, "性别", "Sex"), p.sex);
        EditText etAge = theme.makeInput(UiI18n.pick(lang, "年龄", "Age"), p.age);
        EditText etAdm = theme.makeInput(UiI18n.pick(lang, "住院号", "Admission ID"), p.admNo);
        EditText etDiag = theme.makeInput(UiI18n.pick(lang, "诊断", "Diagnosis"), p.diag);
        box.addView(etBed);
        box.addView(etName);
        box.addView(etSex);
        box.addView(etAge);
        box.addView(etAdm);
        box.addView(etDiag);

        // Clinical QC Tags (Optional)
        TextView tvQcSec = theme.makeSectionTitle(UiI18n.pick(lang,
                "临床质控属性（可选）", "Clinical QC Tags (Optional)"));
        tvQcSec.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvQcSec.setPadding(0, theme.dp(14), 0, theme.dp(6));
        box.addView(tvQcSec);

        // Case Type & Severity Spinners
        LinearLayout qcRow1 = new LinearLayout(context);
        qcRow1.setOrientation(LinearLayout.HORIZONTAL);
        String[] caseTypeOpts = {UiI18n.pick(lang, "分型: 未填", "Type: Unset"), "A", "B", "C", "D"};
        Spinner spCaseType = new Spinner(context);
        spCaseType.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, caseTypeOpts));
        spCaseType.setBackground(theme.inputDrawable());
        String curCt = PatientRecord.normalizeCaseType(p.caseType);
        spCaseType.setSelection("A".equals(curCt) ? 1 : "B".equals(curCt) ? 2 : "C".equals(curCt) ? 3 : "D".equals(curCt) ? 4 : 0);
        LinearLayout.LayoutParams ctLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ctLp.rightMargin = theme.dp(8);
        spCaseType.setLayoutParams(ctLp);
        qcRow1.addView(spCaseType);

        String[] sevOpts = {
                UiI18n.pick(lang, "一般稳定", "Stable"),
                UiI18n.pick(lang, "病重", "Serious"),
                UiI18n.pick(lang, "病危", "Critical")
        };
        Spinner spSeverity = new Spinner(context);
        spSeverity.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, sevOpts));
        spSeverity.setBackground(theme.inputDrawable());
        String curSev = PatientRecord.normalizeSeverityLevel(p.severityLevel);
        spSeverity.setSelection(PatientRecord.SEVERITY_CRITICAL.equals(curSev) ? 2
                : PatientRecord.SEVERITY_SERIOUS.equals(curSev) ? 1 : 0);
        spSeverity.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        qcRow1.addView(spSeverity);
        box.addView(qcRow1);

        // Operation Grade + Surgery Timestamp Quick Toggle
        LinearLayout qcRow2 = new LinearLayout(context);
        qcRow2.setOrientation(LinearLayout.HORIZONTAL);
        qcRow2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = theme.dp(8);
        qcRow2.setLayoutParams(r2Lp);

        String[] opOpts = {
                UiI18n.opGradeLabel(0, lang), UiI18n.opGradeLabel(1, lang), UiI18n.opGradeLabel(2, lang),
                UiI18n.opGradeLabel(3, lang), UiI18n.opGradeLabel(4, lang)
        };
        Spinner spOpGrade = new Spinner(context);
        spOpGrade.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, opOpts));
        spOpGrade.setBackground(theme.inputDrawable());
        spOpGrade.setSelection(Math.max(0, Math.min(4, p.operationGrade)));
        LinearLayout.LayoutParams opLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f);
        opLp.rightMargin = theme.dp(8);
        spOpGrade.setLayoutParams(opLp);
        qcRow2.addView(spOpGrade);

        final long[] surgeryMs = {p.surgeryAtMs};
        final long[] invasiveMs = {p.lastInvasiveOpAtMs};
        final long[] transfusionMs = {p.lastTransfusionAtMs};
        final long[] rescueMs = {p.lastRescueAtMs};

        Button btnSurgTime = theme.makeCompactButton(
                surgeryMs[0] > 0 ? UiI18n.pick(lang, "清除手术时间", "Clear Surgery")
                        : UiI18n.pick(lang, "今日手术", "Surgery Today"),
                surgeryMs[0] > 0 ? UiTheme.COLOR_AMBER_BG : UiTheme.COLOR_SURFACE,
                surgeryMs[0] > 0 ? UiTheme.COLOR_AMBER_TEXT : UiTheme.COLOR_TEXT_PRIMARY);
        btnSurgTime.setOnClickListener(v -> {
            if (surgeryMs[0] > 0L) {
                surgeryMs[0] = 0L;
                btnSurgTime.setText(UiI18n.pick(lang, "今日手术", "Surgery Today"));
                btnSurgTime.setBackground(theme.rounded(UiTheme.COLOR_SURFACE, 8));
                btnSurgTime.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
            } else {
                surgeryMs[0] = System.currentTimeMillis();
                btnSurgTime.setText(UiI18n.pick(lang, "已标手术 · 清除", "Surgery Set · Clear"));
                btnSurgTime.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, 8));
                btnSurgTime.setTextColor(UiTheme.COLOR_AMBER_TEXT);
            }
        });
        qcRow2.addView(btnSurgTime);
        box.addView(qcRow2);

        CheckBox cbSigned = new CheckBox(context);
        cbSigned.setText(UiI18n.pick(lang, "病史陈述者已签字", "History Narrator Signed"));
        cbSigned.setChecked(p.historyConfirmSigned);
        cbSigned.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        cbSigned.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = theme.dp(8);
        cbSigned.setLayoutParams(cbLp);
        box.addView(cbSigned);

        // Quick Event Timestamps: Invasive / Transfusion / Rescue
        TextView tvEventsLbl = theme.makeMutedLabel(UiI18n.pick(lang,
                "特殊临床事件时间（点击记录当前时间或再次点击清除）",
                "Clinical Event Timestamps (tap to log now or clear)"));
        tvEventsLbl.setPadding(0, theme.dp(6), 0, theme.dp(6));
        box.addView(tvEventsLbl);

        LinearLayout evRow = new LinearLayout(context);
        evRow.setOrientation(LinearLayout.HORIZONTAL);
        evRow.addView(makeEventTimeBtn(UiI18n.pick(lang, "有创操作", "Invasive"), invasiveMs, lang, false));
        evRow.addView(makeEventTimeBtn(UiI18n.pick(lang, "输血", "Transfusion"), transfusionMs, lang, true));
        evRow.addView(makeEventTimeBtn(UiI18n.pick(lang, "抢救", "Rescue"), rescueMs, lang, true));
        box.addView(evRow);

        new AlertDialog.Builder(context)
                .setTitle(UiI18n.pick(lang, "编辑患者与质控信息", "Edit Patient & QC Tags"))
                .setView(sv)
                .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                .setPositiveButton(UiI18n.t(lang, "save"), (d, w) -> {
                    p.bed = etBed.getText().toString().trim();
                    p.name = etName.getText().toString().trim();
                    p.sex = etSex.getText().toString().trim();
                    p.age = etAge.getText().toString().trim();
                    p.admNo = etAdm.getText().toString().trim();
                    p.diag = etDiag.getText().toString().trim();
                    int ctPos = spCaseType.getSelectedItemPosition();
                    p.caseType = ctPos == 1 ? "A" : ctPos == 2 ? "B" : ctPos == 3 ? "C" : ctPos == 4 ? "D" : "";
                    int sevPos = spSeverity.getSelectedItemPosition();
                    p.severityLevel = sevPos == 2 ? PatientRecord.SEVERITY_CRITICAL
                            : (sevPos == 1 ? PatientRecord.SEVERITY_SERIOUS : PatientRecord.SEVERITY_STABLE);
                    p.operationGrade = spOpGrade.getSelectedItemPosition();
                    p.surgeryAtMs = surgeryMs[0];
                    p.lastInvasiveOpAtMs = invasiveMs[0];
                    p.lastTransfusionAtMs = transfusionMs[0];
                    p.lastRescueAtMs = rescueMs[0];
                    p.historyConfirmSigned = cbSigned.isChecked();
                    coordinator.getStore().save();
                    coordinator.refreshAllTabs();
                })
                .show();
    }

    private Button makeEventTimeBtn(String label, long[] holder, String lang, boolean leftMargin) {
        String timeStr = holder[0] > 0L ? new SimpleDateFormat("HH:mm", Locale.US).format(new Date(holder[0])) : "";
        Button btn = theme.makeCompactButton(
                holder[0] > 0L ? (label + " " + timeStr) : label,
                holder[0] > 0L ? theme.accentSoftBg() : UiTheme.COLOR_SURFACE,
                holder[0] > 0L ? theme.accentColor() : UiTheme.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (leftMargin) lp.leftMargin = theme.dp(6);
        btn.setLayoutParams(lp);
        btn.setOnClickListener(v -> {
            if (holder[0] > 0L) {
                holder[0] = 0L;
                btn.setText(label);
                btn.setBackground(theme.rounded(UiTheme.COLOR_SURFACE, 8));
                btn.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
            } else {
                holder[0] = System.currentTimeMillis();
                String t = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(holder[0]));
                btn.setText(label + " " + t);
                btn.setBackground(theme.rounded(theme.accentSoftBg(), 8));
                btn.setTextColor(theme.accentColor());
            }
        });
        return btn;
    }

    private void toggleDischargeActivePatient() {
        String lang = coordinator.getAppLanguage();
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p == null) return;
        PatientRecord rec = PatientStore.toPatientRecord(p);
        if (rec.isDischarged()) {
            DischargePurgePolicy.recallPatient(rec);
            coordinator.getStore().upsertPatientRecord(rec);
            coordinator.refreshAllTabs();
            coordinator.toast(UiI18n.pick(lang, "已召回住院：", "Recalled inpatient: ") + rec.bedNo + " " + rec.name);
        } else {
            new AlertDialog.Builder(context)
                    .setTitle(UiI18n.pick(lang, "办理出院", "Discharge Patient"))
                    .setMessage(UiI18n.pick(lang,
                            "确认将 " + rec.bedNo + " " + rec.name + " 移入已出院列表？数据将保留 14 天，期间随时可召回。",
                            "Move " + rec.bedNo + " " + rec.name + " to Discharged? Records remain for 14 days and can be recalled anytime."))
                    .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                    .setPositiveButton(UiI18n.pick(lang, "确认出院", "Confirm Discharge"), (d, w) -> {
                        DischargePurgePolicy.dischargePatient(rec, System.currentTimeMillis());
                        coordinator.getStore().upsertPatientRecord(rec);
                        coordinator.refreshAllTabs();
                        coordinator.toast(UiI18n.pick(lang, "已办理出院，14 天后自动清理", "Discharged (auto-purged after 14 days)"));
                    })
                    .show();
        }
    }

    private static final class MaxHeightScrollView extends ScrollView {
        private final int maxHeightPx;

        MaxHeightScrollView(Context context, int maxHeightPx) {
            super(context);
            this.maxHeightPx = maxHeightPx;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int boundedSpec = MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST);
            super.onMeasure(widthMeasureSpec, boundedSpec);
        }
    }
}
