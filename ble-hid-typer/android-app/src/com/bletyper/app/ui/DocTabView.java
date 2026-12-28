package com.bletyper.app.ui;

import android.app.AlertDialog;
import android.app.Dialog;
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
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.PatientStore;
import com.bletyper.app.ai.DiarizedSegment;
import com.bletyper.app.ai.MedicalPromptBuilder;
import com.bletyper.app.ble.BleSessionManager;
import com.bletyper.app.ble.WorkSessionState;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.YellowMarkEngine;
import com.bletyper.app.store.DischargePurgePolicy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Tab 2: Clinical Document Workspace.
 * Covers patient switcher + timeline + course continuation, diarized ASR + HD OCR materials,
 * YellowMarkEngine interactive review / source edit, and guarded ESP32 HID typing.
 */
public final class DocTabView {

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;

    private final LinearLayout rootView;
    private TextView tvPatientTitle;
    private TextView tvPatientSub;
    private Button btnDischarge;
    private LinearLayout courseChipRow;
    private TextView tvConfirmedEntryLabel;
    private TextView tvConfirmedEntryMeta;

    private LinearLayout diarizedListBox;
    private LinearLayout ocrListBox;
    private LinearLayout ocrTypeRow;
    private LinearLayout genModeRow;
    private TextView tvActiveTemplate;
    private EditText etNotes;
    private Button btnGenerate;

    private LinearLayout yellowReviewCard;
    private TextView tvPendingCountBadge;
    private Button btnFullscreenProofread;
    private Button btnConfirmAll;
    private TextView tabReviewMode;
    private TextView tabSourceMode;
    private MaxHeightScrollView reviewScrollBox;
    private TextView tvReviewBody;
    private EditText etSourceBody;

    // Sticky bottom ESP32 send bar
    private TextView tvSendMeta;
    private TextView tvDelayToggle;
    private TextView tvByteCounter;
    private ProgressBar progressBar;
    private Button btnHisSection;
    private Button btnSendEsp32;
    private HisSectionModal activeHisModal;

    private String activeDocType = "入院记录";
    private String activeOcrType = "数值检验单";
    private String activeGenMode = "要点成文";
    private boolean reviewMode = true;
    private boolean delay3sEnabled = true;
    private boolean aiBusy = false;
    private boolean syncingText = false;
    private boolean editorForceExpanded = false;
    private String editingDocId = null;
    private String countdownLabel = null;

    public DocTabView(Context context, AppCoordinator coordinator) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
        this.rootView = buildView();
    }

    public View getView() {
        return rootView;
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
        if (etNotes != null && etNotes.length() > 0) {
            syncingText = true;
            etNotes.setText("");
            syncingText = false;
        }
        loadActiveCourseContent(p);
    }

    private void migrateLegacyDraftIfNeeded(PatientStore.Patient p, boolean persist) {
        if (p == null || p.draftText == null || p.draftText.trim().isEmpty()) return;
        String existingAdm = p.getDraftForDocType("入院记录");
        if (existingAdm.trim().isEmpty()) {
            p.setDraftForDocType("入院记录", p.draftText);
            p.draftText = "";
            if (persist) {
                coordinator.getStore().save();
            }
        }
    }

    private void loadActiveCourseContent(PatientStore.Patient p) {
        editingDocId = null;
        editorForceExpanded = false;
        String normType = PatientRecord.normalizeDocType(activeDocType);
        if (normType.isEmpty()) {
            normType = "入院记录";
            activeDocType = normType;
        }

        // Always migrate v0.3 legacy draftText into 入院记录 regardless of active course
        migrateLegacyDraftIfNeeded(p, true);

        String nextText = "";
        if (p != null) {
            String typeDraft = p.getDraftForDocType(normType);
            if (!typeDraft.trim().isEmpty()) {
                nextText = typeDraft;
            } else if (p.docs != null) {
                for (PatientStore.DocRecord doc : p.docs) {
                    if (doc != null && docMatchesType(doc.type, normType)
                            && YellowMarkEngine.hasPending(doc.text)) {
                        editingDocId = doc.id;
                        nextText = doc.text != null ? doc.text : "";
                        break;
                    }
                }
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
        updateEditorCardVisibility();
        updateEditorModeUi();
        updateByteCounter();
    }

    public void flushActiveBodyToPatient(PatientStore.Patient p) {
        if (p == null || etSourceBody == null) return;
        migrateLegacyDraftIfNeeded(p, false);
        String normType = PatientRecord.normalizeDocType(activeDocType);
        String cur = etSourceBody.getText().toString();
        if (editingDocId != null) {
            for (PatientStore.DocRecord d : p.docs) {
                if (editingDocId.equals(d.id)) {
                    d.text = cur;
                    d.updatedAtMs = System.currentTimeMillis();
                    d.pendingYellowCount = YellowMarkEngine.countPending(cur);
                    p.clearDraftForDocType(normType);
                    if ("入院记录".equals(normType)) {
                        p.draftText = "";
                    }
                    return;
                }
            }
        }
        if (cur.trim().isEmpty()) {
            p.clearDraftForDocType(normType);
        } else {
            p.setDraftForDocType(normType, cur);
        }
        if ("入院记录".equals(normType)) {
            p.draftText = "";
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
        if (aiBusy) {
            coordinator.toast("文书正在流式生成，请等待完成后再载入其他文书");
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
        if (aiBusy) {
            coordinator.toast("文书正在流式生成，请等待完成后再切换病程");
            return;
        }
        String nextType = PatientRecord.normalizeDocType(docType);
        if (nextType.isEmpty()) return;

        PatientStore.Patient p = coordinator.getActivePatient();
        if (p != null) {
            flushActiveBodyToPatient(p);
            coordinator.getStore().save();
        }

        editingDocId = null;
        editorForceExpanded = false;
        activeDocType = nextType;
        syncTemplateForDocType(nextType);
        coordinator.getSession().setGenerationMode(
                "入院记录".equals(nextType)
                        ? MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD
                        : MedicalPromptBuilder.GenerationMode.COURSE_CONTINUATION);

        loadActiveCourseContent(p);
        refresh();
        coordinator.toast("已切换至「" + nextType + "」");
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
        String norm = PatientRecord.normalizeDocType(rawType);
        if (norm.isEmpty()) return "入院记录";
        if (norm.startsWith("入院")) return "入院记录";
        if (norm.contains("首次病程")) return "首次病程记录";
        if (norm.contains("日常病程")) return "日常病程记录";
        if (norm.contains("查房")) return "主任医师查房记录";
        if (norm.contains("出院")) return "出院记录";
        return norm;
    }

    private static boolean docMatchesType(String recordType, String targetDocType) {
        String normRecord = PatientRecord.normalizeDocType(recordType);
        String normTarget = PatientRecord.normalizeDocType(targetDocType);
        if (normRecord.isEmpty() || normTarget.isEmpty()) return false;
        if (normRecord.equals(normTarget)) return true;
        if ("入院记录".equals(normTarget)) return normRecord.startsWith("入院");
        if ("首次病程记录".equals(normTarget)) return normRecord.contains("首次病程");
        if ("日常病程记录".equals(normTarget)) return normRecord.contains("日常病程");
        if ("主任医师查房记录".equals(normTarget)) return normRecord.contains("查房");
        if ("出院记录".equals(normTarget)) return normRecord.contains("出院");
        return false;
    }

    private LinearLayout buildView() {
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(UiTheme.COLOR_CANVAS);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(16));
        sv.addView(col);

        // 1. Current Patient Switcher + Timeline Card
        col.addView(buildPatientHeaderCard());

        // 2. Clinical Materials + Generation Card
        col.addView(buildMaterialsAndGenerateCard());

        // 3. Yellow Pending Verification & Document Body Card (compact & auto-hidden when empty)
        yellowReviewCard = buildYellowReviewCard();
        yellowReviewCard.setVisibility(View.GONE);
        col.addView(yellowReviewCard);

        outer.addView(sv);

        // 4. Sticky ESP32 Send Bar
        outer.addView(buildStickySendBar());
        return outer;
    }

    private LinearLayout buildPatientHeaderCard() {
        LinearLayout card = theme.makeCard();

        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout infoCol = new LinearLayout(context);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        infoCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvPatientTitle = theme.makeSectionTitle("患者");
        tvPatientTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        theme.applyTabularNums(tvPatientTitle);
        infoCol.addView(tvPatientTitle);

        tvPatientSub = theme.makeMutedLabel("诊断与住院号");
        tvPatientSub.setPadding(0, theme.dp(2), 0, 0);
        theme.applyTabularNums(tvPatientSub);
        infoCol.addView(tvPatientSub);
        topRow.addView(infoCol);

        Button btnSwitch = theme.makeCompactButton("切换", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnSwitch.setOnClickListener(v -> showPatientSwitcherDialog());
        topRow.addView(btnSwitch);

        Button btnEdit = theme.makeCompactButton("编辑", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eLp.leftMargin = theme.dp(6);
        btnEdit.setLayoutParams(eLp);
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

        // One-click course continuation chips
        TextView lblCourse = theme.makeMutedLabel("按病程一键续写（自动带入已归档历史上下文）");
        lblCourse.setPadding(0, theme.dp(12), 0, theme.dp(6));
        card.addView(lblCourse);

        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);
        courseChipRow = new LinearLayout(context);
        courseChipRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] courseTypes = {"入院记录", "首次病程记录", "日常病程记录", "主任医师查房记录", "出院记录"};
        String[] shortLabels = {"入院记录", "首次病程", "日常病程", "主任查房", "出院记录"};
        for (int i = 0; i < courseTypes.length; i++) {
            final String fullType = courseTypes[i];
            TextView chip = theme.makeFilterPill(shortLabels[i], false);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) cLp.leftMargin = theme.dp(6);
            chip.setLayoutParams(cLp);
            chip.setTag(fullType);
            chip.setOnClickListener(v -> selectCourseDocType(fullType));
            courseChipRow.addView(chip);
        }
        hsv.addView(courseChipRow);
        card.addView(hsv);

        // Secondary menu entry for confirmed & archived documents (replaces flattened timeline)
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
        tvConfirmedEntryLabel.setText("已确认病历 (0)");
        tvConfirmedEntryLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvConfirmedEntryLabel.setTypeface(Typeface.DEFAULT_BOLD);
        tvConfirmedEntryLabel.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        theme.applyTabularNums(tvConfirmedEntryLabel);
        tvConfirmedEntryLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        archiveEntry.addView(tvConfirmedEntryLabel);

        tvConfirmedEntryMeta = theme.makeMutedLabel("查看 / 发送");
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

    private LinearLayout buildMaterialsAndGenerateCard() {
        LinearLayout card = theme.makeCard();

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = theme.makeSectionTitle("临床素材采集");
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(title);

        tvActiveTemplate = theme.makeBadge("入院记录", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        tvActiveTemplate.setOnClickListener(v -> showTemplatePickerDialog());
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
                UiTheme.COLOR_VOICE_ICON, UiTheme.COLOR_VOICE_TITLE, UiTheme.COLOR_VOICE_SUB);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rLp.rightMargin = theme.dp(8);
        recBtn.setLayoutParams(rLp);
        recBtn.setOnClickListener(v -> {
            PatientStore.Patient p = coordinator.getActivePatient();
            String label = p != null ? (p.bed + " " + p.name + " · 问诊录音") : "问诊录音";
            coordinator.openRecorderModal(label, (segments, formattedText) -> {
                coordinator.getSession().addPendingTranscriptSegments(segments);
                coordinator.getSession().appendTranscriptText(formattedText);
                refreshMaterials();
                coordinator.toast("已写入医患角色转写素材");
            });
        });
        actionRow.addView(recBtn);

        LinearLayout ocrBtn = makeMaterialActionTile(
                UiIcons.Icon.CAMERA, "高清拍报告", "原图 EXIF OCR",
                UiTheme.COLOR_OCR_BG, UiTheme.COLOR_OCR_BORDER,
                UiTheme.COLOR_OCR_ICON, UiTheme.COLOR_OCR_TITLE, UiTheme.COLOR_OCR_SUB);
        ocrBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ocrBtn.setOnClickListener(v -> showOcrPickerDialog());
        actionRow.addView(ocrBtn);
        card.addView(actionRow);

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

        etNotes = theme.makeMultilineInput("补充要点、查体所见或诊疗意见", "", 3);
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

        TextView tvManualWrite = theme.makeMutedLabel("或点此手动书写当前病程正文");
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
            int bgColor, int borderColor, int iconColor, int titleColor, int subColor) {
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
        return tile;
    }

    private LinearLayout buildYellowReviewCard() {
        LinearLayout card = theme.makeCard();

        // Top row: Title + Pending Count + Fullscreen Proofread + Confirm All button
        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = theme.makeSectionTitle("文书校对与编辑");
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.rightMargin = theme.dp(6);
        title.setLayoutParams(tLp);
        head.addView(title);

        tvPendingCountBadge = theme.makeBadge("0 处待核", UiTheme.COLOR_GREEN_BG, UiTheme.COLOR_GREEN_TEXT);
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

        // Mode Toggle: 校对视图 / 源码编辑
        LinearLayout seg = new LinearLayout(context);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
        seg.setPadding(theme.dp(3), theme.dp(3), theme.dp(3), theme.dp(3));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = theme.dp(10);
        seg.setLayoutParams(sLp);

        tabReviewMode = new TextView(context);
        tabReviewMode.setText("校对视图（点黄字即确认）");
        tabReviewMode.setGravity(Gravity.CENTER);
        tabReviewMode.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tabReviewMode.setPadding(theme.dp(8), theme.dp(7), theme.dp(8), theme.dp(7));
        tabReviewMode.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabReviewMode.setOnClickListener(v -> {
            reviewMode = true;
            updateEditorModeUi();
        });

        tabSourceMode = new TextView(context);
        tabSourceMode.setText("源码编辑");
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

        // Compact scrollable Review TextView (Spannable + ClickableSpan)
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

        // Compact scrollable Source EditText
        etSourceBody = theme.makeMultilineInput("在此编辑病历正文，或点击上方生成文书", "", 5);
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

        // Quick Action Row: 常规查体 / 分段发送 / 归档 / 粘贴 / 清空
        LinearLayout toolsRow = new LinearLayout(context);
        toolsRow.setOrientation(LinearLayout.HORIZONTAL);
        toolsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = theme.dp(10);
        toolsRow.setLayoutParams(trLp);

        addToolLink(toolsRow, "常规查体", UiTheme.COLOR_TEXT_SECONDARY, () -> {
            String exam = "【体格检查】T 36.5℃，P 76次/分，R 18次/分，BP 122/76mmHg。神志清楚，双肺呼吸音清，未闻及干湿性啰音。心率76次/分，律齐，各瓣膜听诊区未闻及病理性杂音。腹软，无压痛及反跳痛，双下肢无水肿。";
            appendBodyText(exam);
            coordinator.toast("已插入常规查体");
        });
        addToolLink(toolsRow, "HIS 分段", UiTheme.COLOR_TEXT_PRIMARY, this::openHisSectionModalForCurrentDoc);
        addToolLink(toolsRow, "归档文书", theme.accentColor(), this::archiveCurrentDocument);
        addToolLink(toolsRow, "粘贴", UiTheme.COLOR_TEXT_SECONDARY, this::pasteFromClipboard);
        addToolLink(toolsRow, "清空", UiTheme.COLOR_RED_TEXT, () -> {
            editingDocId = null;
            editorForceExpanded = false;
            setBodyText("", true);
            updateEditorCardVisibility();
            refresh();
        });
        card.addView(toolsRow);

        return card;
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
        tvSendMeta.setText("GBK(HIS) · 标准 ▾");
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
        tvDelayToggle.setText("3秒倒计时:开");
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

    public void refresh() {
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p != null) {
            tvPatientTitle.setText(p.displayLabel() + (p.discharged ? " · 已出院" : ""));
            String adm = p.admNo.isEmpty() ? "未填住院号" : ("住院号 " + p.admNo);
            String diag = p.diag.isEmpty() ? "待诊" : p.diag;
            tvPatientSub.setText(adm + " · " + diag);

            if (p.discharged) {
                btnDischarge.setText("召回");
                btnDischarge.setBackground(theme.rounded(theme.accentSoftBg(), 8));
                btnDischarge.setTextColor(theme.accentColor());
            } else {
                btnDischarge.setText("出院");
                btnDischarge.setBackground(theme.rounded(UiTheme.COLOR_RED_BG, 8));
                btnDischarge.setTextColor(UiTheme.COLOR_RED_TEXT);
            }
        }

        String activeLabel = activeDocType;
        PatientStore.CustomTemplate tpl = coordinator.getActiveTemplate();
        if (tpl != null && docMatchesType(tpl.name, activeDocType)) {
            activeLabel = tpl.name;
        }
        tvActiveTemplate.setText(activeLabel + " ▾");
        if (!aiBusy) {
            btnGenerate.setText("生成《" + activeLabel + "》");
        }
        btnGenerate.setBackground(theme.rounded(theme.accentColor(), UiTheme.RADIUS_BUTTON));

        refreshCourseChips();
        refreshConfirmedMenuEntry();
        refreshOcrTypes();
        refreshGenModes();
        refreshMaterials();
        renderYellowReview();
        updateEditorCardVisibility();
        updateEditorModeUi();
        updateDelayToggleStyle();
        updateByteCounter();
        refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
    }

    private void refreshCourseChips() {
        String normActive = PatientRecord.normalizeDocType(activeDocType);
        for (int i = 0; i < courseChipRow.getChildCount(); i++) {
            TextView chip = (TextView) courseChipRow.getChildAt(i);
            String tag = PatientRecord.normalizeDocType(String.valueOf(chip.getTag()));
            theme.styleFilterPill(chip, tag.equals(normActive));
        }
    }

    private void refreshConfirmedMenuEntry() {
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
            tvConfirmedEntryLabel.setText("已确认病历 (" + confirmed + ")");
        }
        if (tvConfirmedEntryMeta != null) {
            if (total == 0) {
                tvConfirmedEntryMeta.setText("暂无归档");
            } else if (total > confirmed) {
                tvConfirmedEntryMeta.setText("全部归档 " + total + " 份 · 查看/发送");
            } else {
                tvConfirmedEntryMeta.setText("查看 / 载入 / 发送");
            }
        }
    }

    private void showArchivedDocsMenuDialog() {
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p == null) return;
        ScrollView sv = new ScrollView(context);
        LinearLayout listCol = new LinearLayout(context);
        listCol.setOrientation(LinearLayout.VERTICAL);
        listCol.setPadding(theme.dp(16), theme.dp(10), theme.dp(16), theme.dp(12));
        sv.addView(listCol);

        final AlertDialog[] menuRef = new AlertDialog[1];

        if (p.docs == null || p.docs.isEmpty()) {
            TextView empty = theme.makeMutedLabel("该患者暂无已归档病历，核对并归档后将自动收纳至此。");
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

                TextView t1 = new TextView(context);
                t1.setText(doc.type + " · " + doc.date + " " + doc.time);
                t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                t1.setTypeface(Typeface.DEFAULT_BOLD);
                t1.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
                theme.applyTabularNums(t1);
                t1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                top.addView(t1);

                if (pending > 0) {
                    top.addView(theme.makeBadge(pending + " 处待核", UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT));
                } else {
                    top.addView(theme.makeBadge("已核对", UiTheme.COLOR_GREEN_BG, UiTheme.COLOR_GREEN_TEXT));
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

                Button btnView = theme.makeCompactButton("查看", UiTheme.COLOR_CARD, UiTheme.COLOR_TEXT_PRIMARY);
                btnView.setOnClickListener(v -> {
                    if (menuRef[0] != null) menuRef[0].dismiss();
                    showDocDetailDialog(doc);
                });

                Button btnLoad = theme.makeCompactButton("载入编辑", UiTheme.COLOR_CARD, theme.accentColor());
                LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lLp.leftMargin = theme.dp(6);
                btnLoad.setLayoutParams(lLp);
                btnLoad.setOnClickListener(v -> {
                    if (menuRef[0] != null) menuRef[0].dismiss();
                    loadArchivedDoc(doc);
                    coordinator.toast("已载入《" + doc.type + "》");
                });

                Button btnHis = theme.makeCompactButton("HIS 分段", theme.accentSoftBg(), theme.accentColor());
                LinearLayout.LayoutParams hisLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                hisLp.leftMargin = theme.dp(6);
                btnHis.setLayoutParams(hisLp);
                btnHis.setOnClickListener(v -> {
                    if (menuRef[0] != null) menuRef[0].dismiss();
                    openHisSectionModalForArchivedDoc(doc);
                });

                Button btnType = theme.makeCompactButton("发送打字", theme.accentColor(), Color.WHITE);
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
                .setTitle("已确认病历与归档文书（" + p.bed + " " + p.name + "）")
                .setView(sv)
                .setNegativeButton("关闭", null)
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
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);

        ScrollView sv = new ScrollView(context);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        sv.setLayoutParams(svLp);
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
        Button btnDetailHis = theme.makePrimaryButton("HIS 分段录入");
        btnDetailHis.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        hisWrap.addView(btnDetailHis);
        box.addView(hisWrap);

        AlertDialog detailDlg = new AlertDialog.Builder(context)
                .setTitle(doc.type + " · " + doc.date + " " + doc.time)
                .setView(box)
                .setNeutralButton("删除", (d, w) -> {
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
                        coordinator.toast("已删除文书");
                    }
                })
                .setNegativeButton("重新载入编辑", (d, w) -> {
                    loadArchivedDoc(doc);
                    coordinator.toast("已载入原记录，修改后归档可覆盖或另存");
                })
                .setPositiveButton("整篇发送打字", (d, w) -> sendArchivedDocDirectly(doc))
                .show();

        btnDetailHis.setOnClickListener(v -> {
            detailDlg.dismiss();
            openHisSectionModalForArchivedDoc(doc);
        });
    }

    private void refreshOcrTypes() {
        ocrTypeRow.removeAllViews();
        String[] types = {"数值检验单", "图文检查报告", "外院病历/带药"};
        for (int i = 0; i < types.length; i++) {
            final String type = types[i];
            boolean active = type.equals(activeOcrType);
            TextView tv = new TextView(context);
            tv.setText(type);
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
                activeOcrType = type;
                refreshOcrTypes();
            });
            ocrTypeRow.addView(tv);
        }
    }

    private void refreshGenModes() {
        genModeRow.removeAllViews();
        String[] modes = {"要点成文", "润色纠错", "模板填空"};
        for (String mode : modes) {
            boolean active = mode.equals(activeGenMode);
            TextView tv = new TextView(context);
            tv.setText(mode);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tv.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tv.setTextColor(active ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
            tv.setBackground(active ? theme.rounded(UiTheme.COLOR_CARD, 8) : null);
            tv.setPadding(theme.dp(6), theme.dp(7), theme.dp(6), theme.dp(7));
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tv.setOnClickListener(v -> {
                activeGenMode = mode;
                refreshGenModes();
            });
            genModeRow.addView(tv);
        }
    }

    public void refreshMaterials() {
        WorkSessionState session = coordinator.getSession();

        // 1. Diarized segments with clickable role labels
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

            TextView lbl = theme.makeMutedLabel("录音转写（" + segments.size() + " 段，点角色标签可修正）");
            theme.applyTabularNums(lbl);
            lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(lbl);

            TextView clr = new TextView(context);
            clr.setText("清空");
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
                    roleText = "医生";
                } else if (seg.role == DiarizedSegment.Role.PATIENT_OR_OTHER) {
                    badgeBg = UiTheme.COLOR_GREEN_BG;
                    badgeFg = UiTheme.COLOR_GREEN_TEXT;
                    roleText = "患者或其他人";
                } else {
                    badgeBg = UiTheme.COLOR_AMBER_BG;
                    badgeFg = UiTheme.COLOR_AMBER_TEXT;
                    roleText = "不确定";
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

        // 2. OCR snippets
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

            TextView lbl = theme.makeMutedLabel("报告 OCR 素材（" + ocrs.size() + " 条）");
            theme.applyTabularNums(lbl);
            lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(lbl);

            TextView clr = new TextView(context);
            clr.setText("清空");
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
                del.setText("移除");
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
        String[] roleLabels = {"医生", "患者或其他人", "不确定"};
        DiarizedSegment.Role[] roles = {
                DiarizedSegment.Role.DOCTOR,
                DiarizedSegment.Role.PATIENT_OR_OTHER,
                DiarizedSegment.Role.UNCERTAIN
        };
        new AlertDialog.Builder(context)
                .setTitle("调整说话人角色")
                .setItems(roleLabels, (d, which) -> {
                    List<DiarizedSegment> updated = new ArrayList<>(coordinator.getSession().getPendingTranscriptSegments());
                    if (index >= 0 && index < updated.size()) {
                        updated.set(index, new DiarizedSegment(roles[which], seg.text));
                        coordinator.getSession().setPendingTranscriptSegments(updated);
                        coordinator.getSession().setActiveTranscriptText(DiarizedSegment.formatTranscript(updated));
                        refreshMaterials();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void renderYellowReview() {
        String text = getCurrentBodyText();
        List<YellowMarkEngine.Segment> segments = YellowMarkEngine.parseSegments(text);
        int pendingCount = YellowMarkEngine.countPending(text);

        if (pendingCount > 0) {
            tvPendingCountBadge.setText(pendingCount + " 处待核");
            tvPendingCountBadge.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, UiTheme.RADIUS_BADGE));
            tvPendingCountBadge.setTextColor(UiTheme.COLOR_AMBER_TEXT);
            btnConfirmAll.setVisibility(View.VISIBLE);
        } else {
            tvPendingCountBadge.setText("已核对完成");
            tvPendingCountBadge.setBackground(theme.rounded(UiTheme.COLOR_GREEN_BG, UiTheme.RADIUS_BADGE));
            tvPendingCountBadge.setTextColor(UiTheme.COLOR_GREEN_TEXT);
            btnConfirmAll.setVisibility(View.GONE);
        }

        if (text.isEmpty()) {
            tvReviewBody.setText("暂无文书正文。完成语音或报告采集后点击「生成文书」，或切换至「源码编辑」直接书写。");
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
                ssb.setSpan(new BackgroundColorSpan(UiTheme.COLOR_AMBER_BG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new ForegroundColorSpan(UiTheme.COLOR_AMBER_TEXT), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new ClickableSpan() {
                    @Override
                    public void onClick(View widget) {
                        String next = YellowMarkEngine.confirmOne(getCurrentBodyText(), pendingIdx);
                        setBodyText(next, true);
                        coordinator.refreshAllTabs();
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
        String cur = getCurrentBodyText().trim();
        if (cur.isEmpty()) {
            coordinator.toast("当前没有可确认的文书内容");
            return;
        }
        String clean = YellowMarkEngine.confirmAll(cur).trim();
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p != null) {
            boolean updatedExisting = false;
            long now = System.currentTimeMillis();
            if (editingDocId != null) {
                for (PatientStore.DocRecord d : p.docs) {
                    if (editingDocId.equals(d.id)) {
                        d.text = clean;
                        d.updatedAtMs = now;
                        d.pendingYellowCount = 0;
                        d.time = PatientStore.nowTimeLabel();
                        updatedExisting = true;
                        break;
                    }
                }
            }
            if (!updatedExisting) {
                PatientStore.DocRecord rec = new PatientStore.DocRecord(
                        null, PatientStore.todayDateLabel(), PatientStore.nowTimeLabel(),
                        activeDocType, clean, now, now);
                p.docs.add(0, rec);
            }
            p.clearDraftForDocType(activeDocType);
            if ("入院记录".equals(PatientRecord.normalizeDocType(activeDocType))) {
                p.draftText = "";
            }
            coordinator.getStore().save();
        }
        editingDocId = null;
        editorForceExpanded = false;
        syncingText = true;
        etSourceBody.setText("");
        syncingText = false;
        coordinator.getSession().setDraftTextClean("");
        renderYellowReview();
        updateEditorCardVisibility();
        updateByteCounter();
        coordinator.refreshAllTabs();
        coordinator.toast("已核对完成并收纳入「已确认病历」");
    }

    private void showFullscreenProofreadDialog() {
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

        TextView tvTitle = theme.makeSectionTitle("全屏精校 · " + activeDocType);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(tvTitle);

        TextView btnDone = new TextView(context);
        btnDone.setText("完成返回");
        btnDone.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnDone.setTypeface(Typeface.DEFAULT_BOLD);
        btnDone.setTextColor(theme.accentColor());
        btnDone.setOnClickListener(v -> dlg.dismiss());
        top.addView(btnDone);
        root.addView(top);
        root.addView(theme.makeDivider());

        // Mode switcher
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
        fsTabReview.setText("校对视图（点黄字即确认）");
        fsTabReview.setGravity(Gravity.CENTER);
        fsTabReview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        fsTabReview.setPadding(theme.dp(8), theme.dp(8), theme.dp(8), theme.dp(8));
        fsTabReview.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView fsTabSource = new TextView(context);
        fsTabSource.setText("源码编辑");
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

        EditText fsEdit = theme.makeMultilineInput("在此编辑病历正文", getCurrentBodyText(), 14);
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
                        ssb.setSpan(new BackgroundColorSpan(UiTheme.COLOR_AMBER_BG), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        ssb.setSpan(new ForegroundColorSpan(UiTheme.COLOR_AMBER_TEXT), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        ssb.setSpan(new ClickableSpan() {
                            @Override
                            public void onClick(View widget) {
                                String next = YellowMarkEngine.confirmOne(getCurrentBodyText(), pIdx);
                                setBodyText(next, true);
                                fsEdit.setText(next);
                                run();
                                coordinator.refreshAllTabs();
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
        Button fsConfirm = theme.makePrimaryButton("一键确认全部并收纳");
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
        tvDelayToggle.setText(delay3sEnabled ? "3秒倒计时:开" : "3秒倒计时:关");
        tvDelayToggle.setTextColor(delay3sEnabled ? theme.accentColor() : UiTheme.COLOR_TEXT_MUTED);
    }

    private void toggleTypingModeQuick() {
        int cur = coordinator.getBle().getTypingMode();
        int next = (cur == BleSessionManager.TYPING_MODE_UNICODE)
                ? BleSessionManager.TYPING_MODE_GBK
                : BleSessionManager.TYPING_MODE_UNICODE;
        coordinator.getBle().setTypingMode(next);
        updateByteCounter();
        coordinator.refreshAllTabs();
        coordinator.toast("已切换输入编码：" + (next == BleSessionManager.TYPING_MODE_UNICODE
                ? "Unicode（Word / Win11）" : "GBK（医院 HIS / Win10）"));
    }

    private void updateByteCounter() {
        int bytes = getCurrentBodyText().getBytes(StandardCharsets.UTF_8).length;
        tvByteCounter.setText(bytes + " / 32768 B");
        int mode = coordinator.getBle().getTypingMode();
        String modeShort = (mode == BleSessionManager.TYPING_MODE_UNICODE) ? "Unicode(Word)" : "GBK(HIS)";
        tvSendMeta.setText(modeShort + " · " + coordinator.getBle().getSpeedLabel() + " ▾");
    }

    public void refreshBleSnapshot(BleSessionManager.SessionSnapshot snapshot) {
        if (btnSendEsp32 == null) return;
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
            btnSendEsp32.setText("打字中 " + snapshot.getTypingProgressPercent() + "% · 点击紧急停止");
            btnSendEsp32.setBackground(theme.rounded(UiTheme.COLOR_RED_SOLID, UiTheme.RADIUS_BUTTON));
            progressBar.setVisibility(View.VISIBLE);
            progressBar.setProgress(snapshot.getTypingProgressPercent());
        } else if (!snapshot.isConnected()) {
            btnSendEsp32.setText("ESP32 未连接 · 前往绑定");
            btnSendEsp32.setBackground(theme.rounded(theme.accentColor(), UiTheme.RADIUS_BUTTON));
            progressBar.setVisibility(View.GONE);
        } else {
            btnSendEsp32.setText("发送到电脑打字");
            btnSendEsp32.setBackground(theme.rounded(theme.accentColor(), UiTheme.RADIUS_BUTTON));
            progressBar.setVisibility(View.GONE);
        }
    }

    private void showOcrPickerDialog() {
        String[] opts = {"高清拍照识别（" + activeOcrType + "）", "从相册选择图片识别"};
        new AlertDialog.Builder(context)
                .setTitle("选择报告图片来源")
                .setItems(opts, (d, which) -> {
                    AppCoordinator.PhotoOcrCallback cb = new AppCoordinator.PhotoOcrCallback() {
                        @Override
                        public void onOcrSuccess(String extractedText) {
                            coordinator.getSession().addPendingOcrText(extractedText);
                            refreshMaterials();
                            coordinator.toast("报告识别完成，已加入素材");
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
                .setNegativeButton("取消", null)
                .show();
    }

    private void showTemplatePickerDialog() {
        if (aiBusy) {
            coordinator.toast("文书正在流式生成，请等待完成后再切换模板");
            return;
        }
        List<PatientStore.CustomTemplate> list = coordinator.getStore().templates;
        if (list.isEmpty()) return;
        String[] names = new String[list.size()];
        PatientStore.CustomTemplate active = coordinator.getActiveTemplate();
        int checked = 0;
        for (int i = 0; i < list.size(); i++) {
            names[i] = list.get(i).name + " · " + list.get(i).department;
            if (active != null && list.get(i).id.equals(active.id)) checked = i;
        }
        new AlertDialog.Builder(context)
                .setTitle("选择文书模板")
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    PatientStore.CustomTemplate picked = list.get(which);
                    coordinator.setActiveTemplateById(picked.id);
                    selectCourseDocType(picked.name);
                    d.dismiss();
                })
                .setNeutralButton("管理自定义模板", (d, w) -> {
                    coordinator.switchTab(AppCoordinator.TAB_LIBRARY);
                    coordinator.switchLibrarySection(3);
                })
                .show();
    }

    private void triggerAiGeneration() {
        if (aiBusy) return;
        PatientStore.Patient p = coordinator.getActivePatient();
        PatientStore.CustomTemplate tpl = coordinator.getActiveTemplate();
        if (p == null) return;
        String targetName = (tpl != null && docMatchesType(tpl.name, activeDocType)) ? tpl.name : activeDocType;
        String targetFormat = (tpl != null && docMatchesType(tpl.name, activeDocType))
                ? tpl.content
                : ("主任医师查房记录".equals(activeDocType)
                        ? "【查房医师与时间】\n【病情汇报】\n【查房查体与分析】\n【诊疗调整意见】"
                        : "【主诉】\n【现病史】\n【体格检查】\n【辅助检查】\n【诊疗计划】");

        WorkSessionState session = coordinator.getSession();
        StringBuilder combined = new StringBuilder();
        combined.append("患者信息：").append(p.displayLabel());
        if (!p.admNo.isEmpty()) combined.append("，住院号：").append(p.admNo);
        if (!p.diag.isEmpty()) combined.append("，诊断：").append(p.diag);
        combined.append("\n");

        List<DiarizedSegment> segs = session.getPendingTranscriptSegments();
        if (!segs.isEmpty()) {
            combined.append("\n【医患录音转写】\n").append(DiarizedSegment.formatTranscript(segs)).append("\n");
        } else if (!session.getActiveTranscriptText().isEmpty()) {
            combined.append("\n【医生口述转写】\n").append(session.getActiveTranscriptText()).append("\n");
        }

        List<String> ocrs = session.getPendingOcrTexts();
        if (!ocrs.isEmpty()) {
            combined.append("\n【检验检查 OCR】\n");
            for (String s : ocrs) combined.append("- ").append(s).append("\n");
        }

        String notes = etNotes.getText().toString().trim();
        if (!notes.isEmpty()) {
            combined.append("\n【补充要点】\n").append(notes).append("\n");
        }
        String existingBody = getCurrentBodyText().trim();
        if ("润色纠错".equals(activeGenMode) && !existingBody.isEmpty()) {
            combined.append("\n【待润色正文】\n").append(existingBody).append("\n");
        }

        if (segs.isEmpty() && session.getActiveTranscriptText().isEmpty()
                && ocrs.isEmpty() && notes.isEmpty() && existingBody.isEmpty()) {
            coordinator.toast("请先录音转写、拍报告或填写补充要点");
            return;
        }

        AppCoordinator.ApiConfig api = coordinator.getApiConfig();
        if (api.apiKey.trim().isEmpty()) {
            coordinator.switchTab(AppCoordinator.TAB_SETTINGS);
            coordinator.toast("请先在设置中配置大模型 API Key");
            return;
        }

        String historyContext = coordinator.getStore().buildHistoryContext(p, targetName);
        MedicalPromptBuilder.GenerationMode mode = MedicalPromptBuilder.GenerationMode.fromLegacy(activeGenMode, targetName);
        boolean maskEnabled = coordinator.getStore().getMaskPhoneAndId();

        final String requestPatientId = p.id;
        final String requestDocType = PatientRecord.normalizeDocType(activeDocType);

        aiBusy = true;
        editorForceExpanded = true;
        updateEditorCardVisibility();
        btnGenerate.setEnabled(false);
        btnGenerate.setText("正在流式生成《" + targetName + "》...");
        if (!"润色纠错".equals(activeGenMode)) {
            editingDocId = null;
        }
        setBodyText("", false);

        AiMedicalClient.generateRecordStream(
                api.preset,
                api.baseUrl,
                api.chatModel,
                api.apiKey,
                targetName,
                targetFormat,
                mode,
                false,
                combined.toString(),
                historyContext,
                maskEnabled,
                new AiMedicalClient.StreamCallback() {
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
                                coordinator.toast("文书生成完成，标黄项可单点确认");
                            } else {
                                PatientStore.Patient targetPat = findPatientById(requestPatientId);
                                if (targetPat != null) {
                                    targetPat.setDraftForDocType(requestDocType, fullText);
                                    coordinator.getStore().save();
                                }
                                refresh();
                                coordinator.toast("原患者《" + requestDocType + "》已生成并保存至对应病程草稿");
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
                });
    }

    private boolean isSameGenerationTarget(String reqPatientId, String reqDocType) {
        PatientStore.Patient cur = coordinator.getActivePatient();
        return cur != null
                && reqPatientId != null && reqPatientId.equals(cur.id)
                && reqDocType != null && reqDocType.equals(PatientRecord.normalizeDocType(activeDocType));
    }

    private PatientStore.Patient findPatientById(String patientId) {
        if (patientId == null || patientId.isEmpty()) return null;
        for (PatientStore.Patient candidate : coordinator.getStore().patients) {
            if (candidate != null && patientId.equals(candidate.id)) return candidate;
        }
        return null;
    }

    private void onSendButtonClicked() {
        if (coordinator.getBle().isBusyTyping() || countdownLabel != null) {
            coordinator.getBle().sendStopCommand();
            countdownLabel = null;
            refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
            coordinator.toast("已停止发送");
            return;
        }
        String text = getCurrentBodyText();
        if (text.trim().isEmpty()) {
            PatientStore.Patient p = coordinator.getActivePatient();
            if (p != null && p.docs != null && !p.docs.isEmpty()) {
                coordinator.toast("当前草稿为空，请从「已确认病历」选择发送");
                showArchivedDocsMenuDialog();
            } else {
                coordinator.toast("待发送内容为空");
            }
            return;
        }
        coordinator.sendTextWithYellowGuard(text, false, () -> {
            setBodyText(YellowMarkEngine.confirmAll(text), true);
            coordinator.refreshAllTabs();
        });
    }

    private void openHisSectionModalForCurrentDoc() {
        String fullText = getCurrentBodyText();
        if (fullText.trim().isEmpty()) {
            PatientStore.Patient p = coordinator.getActivePatient();
            if (p != null && p.docs != null && !p.docs.isEmpty()) {
                coordinator.toast("当前草稿为空，请从「已确认病历」选择文书分段录入");
                showArchivedDocsMenuDialog();
            } else {
                coordinator.toast("文书正文为空");
            }
            return;
        }
        if (activeHisModal != null) {
            activeHisModal.dismiss();
        }
        activeHisModal = new HisSectionModal(
                context,
                coordinator,
                activeDocType,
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
        if (doc == null || doc.text == null || doc.text.trim().isEmpty()) {
            coordinator.toast("该归档文书正文为空");
            return;
        }
        if (activeHisModal != null) {
            activeHisModal.dismiss();
        }
        String label = doc.type != null && !doc.type.trim().isEmpty() ? doc.type : "已确认病历";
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
        String txt = getCurrentBodyText().trim();
        if (txt.isEmpty()) {
            coordinator.toast("文书正文为空，无法归档");
            return;
        }
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p == null) return;

        if (editingDocId != null) {
            for (PatientStore.DocRecord d : p.docs) {
                if (editingDocId.equals(d.id)) {
                    new AlertDialog.Builder(context)
                            .setTitle("归档方式")
                            .setMessage("当前正在编辑已归档的《" + d.type + "》，请选择覆盖原记录或另存为新文书")
                            .setNegativeButton("另存为新文书", (dlg, w) -> saveNewDoc(p, txt))
                            .setPositiveButton("覆盖原记录", (dlg, w) -> {
                                d.text = txt;
                                d.updatedAtMs = System.currentTimeMillis();
                                d.pendingYellowCount = YellowMarkEngine.countPending(txt);
                                d.time = PatientStore.nowTimeLabel() + "(改)";
                                p.clearDraftForDocType(activeDocType);
                                if ("入院记录".equals(PatientRecord.normalizeDocType(activeDocType))) {
                                    p.draftText = "";
                                }
                                coordinator.getStore().save();
                                finishArchiveCollapseIfConfirmed(d.pendingYellowCount, "已覆盖更新原记录");
                            })
                            .show();
                    return;
                }
            }
        }
        saveNewDoc(p, txt);
    }

    private void saveNewDoc(PatientStore.Patient p, String txt) {
        String typeName = activeDocType != null && !activeDocType.isEmpty() ? activeDocType : "病程记录";
        long now = System.currentTimeMillis();
        PatientStore.DocRecord rec = new PatientStore.DocRecord(
                null, PatientStore.todayDateLabel(), PatientStore.nowTimeLabel(), typeName, txt, now, now);
        p.docs.add(0, rec);
        p.clearDraftForDocType(activeDocType);
        if ("入院记录".equals(PatientRecord.normalizeDocType(activeDocType))) {
            p.draftText = "";
        }
        editingDocId = rec.id;
        coordinator.getStore().save();
        finishArchiveCollapseIfConfirmed(rec.pendingYellowCount, "已归档至 " + p.bed + " " + p.name);
    }

    private void finishArchiveCollapseIfConfirmed(int pendingCount, String fallbackToast) {
        if (pendingCount == 0) {
            editingDocId = null;
            editorForceExpanded = false;
            syncingText = true;
            etSourceBody.setText("");
            syncingText = false;
            coordinator.getSession().setDraftTextClean("");
            renderYellowReview();
            updateEditorCardVisibility();
            updateByteCounter();
            coordinator.refreshAllTabs();
            coordinator.toast("已核对完成并收纳入「已确认病历」");
        } else {
            coordinator.refreshAllTabs();
            coordinator.toast(fallbackToast);
        }
    }

    private void pasteFromClipboard() {
        ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence txt = cm.getPrimaryClip().getItemAt(0).coerceToText(context);
            if (txt != null && txt.length() > 0) {
                setBodyText(txt.toString());
                coordinator.toast("已粘贴剪贴板内容");
                return;
            }
        }
        coordinator.toast("剪贴板为空");
    }

    private void saveBodyToActivePatient(String text, boolean persistImmediately) {
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p != null) {
            migrateLegacyDraftIfNeeded(p, false);
            String normType = PatientRecord.normalizeDocType(activeDocType);
            boolean updatedDoc = false;
            if (editingDocId != null) {
                for (PatientStore.DocRecord d : p.docs) {
                    if (editingDocId.equals(d.id)) {
                        d.text = text;
                        d.updatedAtMs = System.currentTimeMillis();
                        d.pendingYellowCount = YellowMarkEngine.countPending(text);
                        p.clearDraftForDocType(normType);
                        if ("入院记录".equals(normType)) {
                            p.draftText = "";
                        }
                        updatedDoc = true;
                        break;
                    }
                }
            }
            if (!updatedDoc) {
                if (text == null || text.trim().isEmpty()) {
                    p.clearDraftForDocType(normType);
                } else {
                    p.setDraftForDocType(normType, text);
                }
                if ("入院记录".equals(normType)) {
                    p.draftText = "";
                }
            }
        }
        if (persistImmediately) {
            coordinator.getStore().save();
        }
    }

    private void showPatientSwitcherDialog() {
        if (aiBusy) {
            coordinator.toast("文书正在流式生成，请等待完成后再切换患者");
            return;
        }
        List<PatientStore.Patient> list = coordinator.getStore().patients;
        if (list.isEmpty()) return;
        String[] labels = new String[list.size()];
        PatientStore.Patient active = coordinator.getActivePatient();
        int checked = 0;
        for (int i = 0; i < list.size(); i++) {
            PatientStore.Patient p = list.get(i);
            labels[i] = p.displayLabel() + (p.discharged ? " [已出院]" : "") + " · " + p.diag;
            if (active != null && p.id.equals(active.id)) checked = i;
        }
        new AlertDialog.Builder(context)
                .setTitle("切换当前患者")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    coordinator.setActivePatientById(list.get(which).id);
                    coordinator.refreshAllTabs();
                    d.dismiss();
                })
                .setNeutralButton("新入院建档", (d, w) -> coordinator.openAdmissionModal())
                .show();
    }

    private void showEditPatientDialog() {
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p == null) return;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(18), theme.dp(8), theme.dp(18), theme.dp(8));
        EditText etBed = theme.makeInput("床号", p.bed);
        EditText etName = theme.makeInput("姓名", p.name);
        EditText etSex = theme.makeInput("性别", p.sex);
        EditText etAge = theme.makeInput("年龄", p.age);
        EditText etAdm = theme.makeInput("住院号", p.admNo);
        EditText etDiag = theme.makeInput("诊断", p.diag);
        box.addView(etBed);
        box.addView(etName);
        box.addView(etSex);
        box.addView(etAge);
        box.addView(etAdm);
        box.addView(etDiag);

        new AlertDialog.Builder(context)
                .setTitle("编辑患者信息")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    p.bed = etBed.getText().toString().trim();
                    p.name = etName.getText().toString().trim();
                    p.sex = etSex.getText().toString().trim();
                    p.age = etAge.getText().toString().trim();
                    p.admNo = etAdm.getText().toString().trim();
                    p.diag = etDiag.getText().toString().trim();
                    coordinator.getStore().save();
                    coordinator.refreshAllTabs();
                })
                .show();
    }

    private void toggleDischargeActivePatient() {
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p == null) return;
        PatientRecord rec = PatientStore.toPatientRecord(p);
        if (rec.isDischarged()) {
            DischargePurgePolicy.recallPatient(rec);
            coordinator.getStore().upsertPatientRecord(rec);
            coordinator.refreshAllTabs();
            coordinator.toast("已召回住院：" + rec.bedNo + " " + rec.name);
        } else {
            new AlertDialog.Builder(context)
                    .setTitle("办理出院")
                    .setMessage("确认将 " + rec.bedNo + " " + rec.name + " 移入已出院列表？数据将保留 14 天，期间随时可召回。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确认出院", (d, w) -> {
                        DischargePurgePolicy.dischargePatient(rec, System.currentTimeMillis());
                        coordinator.getStore().upsertPatientRecord(rec);
                        coordinator.refreshAllTabs();
                        coordinator.toast("已办理出院，14 天后自动清理");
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
