package com.bletyper.app.ui;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.PatientStore;
import com.bletyper.app.ai.BatchRoundSplitter;
import com.bletyper.app.media.WavAudioRecorder;
import com.bletyper.app.model.ClinicalDocCatalog;
import com.bletyper.app.model.ClinicalDocCatalog.ClinicalDocumentSpec;
import com.bletyper.app.model.ClinicalReminderEngine;
import com.bletyper.app.model.PatientRecord;
import com.bletyper.app.model.YellowMarkEngine;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Unified Multi-Patient Ward-Round Batch Daily-Progress Modal (v0.7 Module D).
 *
 * Stage 1: Continuous 16kHz WAV recording with active-inpatient bed chip strip, 6 daily_progress
 *          inquiry checklist prompts, WavSplitter auto-chunked ASR, and expandable transcript editor.
 * Stage 2: AI splitting via {@link AiMedicalClient#generateBatchDailyProgress} + per-bed review
 *          cards (checkbox, patient re-bind spinner, confidence badge, excerpt, editable note) +
 *          quarantined unmatched segments (with manual assign option) + safe append-mode batch write.
 */
public final class BatchRoundModal {

    private static final class EditableBatchItem {
        boolean checked = true;
        String patientId;
        String confidence;
        String excerpt;
        String noteText;

        EditableBatchItem(String patientId, String confidence, String excerpt, String noteText) {
            this.patientId = patientId;
            this.confidence = confidence != null ? confidence : BatchRoundSplitter.CONFIDENCE_MEDIUM;
            this.excerpt = excerpt != null ? excerpt : "";
            this.noteText = noteText != null ? noteText : "";
        }
    }

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;

    private final WavAudioRecorder recorder = new WavAudioRecorder();
    private final List<PatientStore.Patient> activePatients = new ArrayList<>();
    private final List<PatientRecord> activeRecords = new ArrayList<>();
    private final Set<Integer> checkedPrompts = new HashSet<>();
    private final Set<String> checkedRosterPatientIds = new HashSet<>();
    private final List<EditableBatchItem> reviewItems = new ArrayList<>();
    private final List<BatchRoundSplitter.UnmatchedSegment> unmatchedItems = new ArrayList<>();

    private Dialog dialog;
    private View recordStage;
    private View previewStage;

    // Stage 1 views
    private TextView tvRosterHeader;
    private TextView tvRosterToggle;
    private LinearLayout rosterGridBox;
    private boolean rosterExpanded = false;
    private LinearLayout promptListBox;
    private TextView tvPromptProgress;
    private TextView tvTimer;
    private TextView tvStatusHint;
    private View circleInnerShape;
    private TextView tvRecordCaption;
    private LinearLayout transcriptBox;
    private EditText etTranscript;
    private Button btnRunSplit;
    private boolean transcriptExpanded = false;
    private boolean processing = false;
    private boolean committed = false;

    // Stage 2 views
    private LinearLayout matchedListBox;
    private LinearLayout unmatchedCard;
    private LinearLayout unmatchedListBox;
    private Button btnConfirmWrite;

    public BatchRoundModal(Context context, AppCoordinator coordinator) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
        List<PatientStore.Patient> admitted = coordinator.getStore().getByStatus(false);
        if (admitted != null) {
            List<PatientStore.Patient> sorted = new ArrayList<>();
            for (PatientStore.Patient p : admitted) {
                if (p != null && !p.discharged) {
                    sorted.add(p);
                }
            }
            sorted.sort((a, b) -> {
                if (a.starred != b.starred) return a.starred ? -1 : 1;
                return ClinicalReminderEngine.compareBedNatural(a.bed, b.bed);
            });
            for (PatientStore.Patient p : sorted) {
                activePatients.add(p);
                activeRecords.add(PatientStore.toPatientRecord(p));
            }
        }
    }

    private String lang() {
        return coordinator.getAppLanguage();
    }

    public void show() {
        if (activePatients.isEmpty()) {
            coordinator.toast(UiI18n.t(lang(), "error_no_patients"));
            return;
        }
        dialog = new Dialog(context, android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setContentView(buildRoot());
        renderDailyPrompts();
        dialog.show();
    }

    private View buildRoot() {
        String lang = lang();
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiTheme.COLOR_CANVAS);

        // Top Bar
        LinearLayout topbar = new LinearLayout(context);
        topbar.setOrientation(LinearLayout.HORIZONTAL);
        topbar.setGravity(Gravity.CENTER_VERTICAL);
        topbar.setBackgroundColor(UiTheme.COLOR_CARD);
        topbar.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));

        LinearLayout titleCol = new LinearLayout(context);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = theme.makeSectionTitle(UiI18n.pick(lang,
                "统一查房录音（批量病程）", "Batch Ward Rounds"));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleCol.addView(tvTitle);

        TextView tvSub = theme.makeMutedLabel(UiI18n.pick(lang,
                "一镜到底多床查房 · AI 切分归属 · 逐床确认防串患者",
                "Continuous multi-bed audio · AI attribution · Per-bed verification"));
        tvSub.setPadding(0, theme.dp(2), 0, 0);
        titleCol.addView(tvSub);
        topbar.addView(titleCol);

        TextView btnClose = new TextView(context);
        btnClose.setText(UiI18n.t(lang, "close"));
        btnClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnClose.setTypeface(Typeface.DEFAULT_BOLD);
        btnClose.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        btnClose.setPadding(theme.dp(10), theme.dp(4), theme.dp(4), theme.dp(4));
        btnClose.setOnClickListener(v -> handleCloseAttempt());
        topbar.addView(btnClose);
        root.addView(topbar);
        root.addView(theme.makeDivider());

        recordStage = buildRecordStage();
        previewStage = buildPreviewStage();
        previewStage.setVisibility(View.GONE);

        root.addView(recordStage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(previewStage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private View buildRecordStage() {
        String lang = lang();
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);

        // Compact collapsible 2-column roster grid for 30+ active inpatients
        LinearLayout rosterStrip = new LinearLayout(context);
        rosterStrip.setOrientation(LinearLayout.VERTICAL);
        rosterStrip.setBackgroundColor(UiTheme.COLOR_CARD);
        rosterStrip.setPadding(theme.dp(16), theme.dp(10), theme.dp(16), theme.dp(10));

        LinearLayout rosterHead = new LinearLayout(context);
        rosterHead.setOrientation(LinearLayout.HORIZONTAL);
        rosterHead.setGravity(Gravity.CENTER_VERTICAL);

        tvRosterHeader = theme.makeMutedLabel("");
        theme.applyTabularNums(tvRosterHeader);
        tvRosterHeader.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        rosterHead.addView(tvRosterHeader);

        tvRosterToggle = new TextView(context);
        tvRosterToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvRosterToggle.setTypeface(Typeface.DEFAULT_BOLD);
        tvRosterToggle.setTextColor(theme.accentColor());
        tvRosterToggle.setPadding(theme.dp(8), theme.dp(2), theme.dp(2), theme.dp(2));
        tvRosterToggle.setOnClickListener(v -> {
            rosterExpanded = !rosterExpanded;
            renderRosterGrid();
        });
        rosterHead.addView(tvRosterToggle);
        rosterStrip.addView(rosterHead);

        rosterGridBox = new LinearLayout(context);
        rosterGridBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rgLp.topMargin = theme.dp(6);
        rosterGridBox.setLayoutParams(rgLp);
        rosterStrip.addView(rosterGridBox);
        renderRosterGrid();

        outer.addView(rosterStrip);
        outer.addView(theme.makeDivider());

        // Scrollable middle: 6 Daily Progress Prompts + Timer + Expandable Transcript Editor
        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(16));
        sv.addView(col);

        // 6 Daily Progress Inquiry Prompts Card
        LinearLayout promptCard = theme.makeCard();
        promptCard.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

        LinearLayout pHead = new LinearLayout(context);
        pHead.setOrientation(LinearLayout.HORIZONTAL);
        pHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView pTitle = theme.makeSectionTitle(UiI18n.pick(lang,
                "日常病程 6 大必录要点提词", "Daily Progress 6 Core Prompts"));
        pTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        pTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pHead.addView(pTitle);

        tvPromptProgress = theme.makeBadge("0/6", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY);
        pHead.addView(tvPromptProgress);
        promptCard.addView(pHead);

        promptListBox = new LinearLayout(context);
        promptListBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams plLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plLp.topMargin = theme.dp(8);
        promptListBox.setLayoutParams(plLp);
        promptCard.addView(promptListBox);
        col.addView(promptCard);

        // Timer & Recording Status Card
        LinearLayout recCard = theme.makeCard();
        recCard.setGravity(Gravity.CENTER_HORIZONTAL);
        recCard.setPadding(theme.dp(16), theme.dp(14), theme.dp(16), theme.dp(14));

        tvTimer = new TextView(context);
        tvTimer.setText("00:00");
        tvTimer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40);
        tvTimer.setTypeface(Typeface.DEFAULT_BOLD);
        tvTimer.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        theme.applyTabularNums(tvTimer);
        recCard.addView(tvTimer);

        tvStatusHint = theme.makeMutedLabel(UiI18n.pick(lang,
                "点击底部红色按钮开始连续查房录音，或展开下方手动编辑转写稿",
                "Tap red button to record rounds continuously, or expand transcript editor below"));
        tvStatusHint.setGravity(Gravity.CENTER);
        tvStatusHint.setPadding(0, theme.dp(6), 0, theme.dp(4));
        recCard.addView(tvStatusHint);
        col.addView(recCard);

        // Expandable / Manual Transcript Editor Card
        LinearLayout transCard = theme.makeCard();
        transCard.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

        LinearLayout transHead = new LinearLayout(context);
        transHead.setOrientation(LinearLayout.HORIZONTAL);
        transHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvTransTitle = theme.makeSectionTitle(UiI18n.pick(lang,
                "展开 / 手动编辑转写稿", "Expand / Edit Transcript"));
        tvTransTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvTransTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        transHead.addView(tvTransTitle);

        TextView tvTransToggle = theme.makeBadge(UiI18n.pick(lang, "展开", "Expand"),
                UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY);
        transHead.addView(tvTransToggle);
        transCard.addView(transHead);

        transcriptBox = new LinearLayout(context);
        transcriptBox.setOrientation(LinearLayout.VERTICAL);
        transcriptBox.setVisibility(View.GONE);

        etTranscript = theme.makeMultilineInput(UiI18n.pick(lang,
                "录音停止后自动填入转写稿，也可直接输入/修正多床查房口述内容（例如：12床李四今晨胸闷缓解... 05床王五血压138/84...）",
                "ASR transcript appears here after recording, or paste/edit multi-bed rounds text directly"), "", 5);
        transcriptBox.addView(etTranscript);

        btnRunSplit = theme.makePrimaryButton(UiI18n.pick(lang,
                "AI 切分归属并生成各床病程", "AI Split & Draft Per-Bed Notes"));
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spLp.topMargin = theme.dp(10);
        btnRunSplit.setLayoutParams(spLp);
        btnRunSplit.setOnClickListener(v -> runBatchSplitOnTranscript(etTranscript.getText().toString()));
        transcriptBox.addView(btnRunSplit);
        transCard.addView(transcriptBox);

        transHead.setOnClickListener(v -> {
            transcriptExpanded = !transcriptExpanded;
            transcriptBox.setVisibility(transcriptExpanded ? View.VISIBLE : View.GONE);
            tvTransToggle.setText(transcriptExpanded
                    ? UiI18n.pick(lang, "收起", "Hide")
                    : UiI18n.pick(lang, "展开", "Expand"));
        });
        col.addView(transCard);

        outer.addView(sv);

        // Sticky Bottom Record Control Dock
        outer.addView(theme.makeDivider());
        LinearLayout dock = new LinearLayout(context);
        dock.setOrientation(LinearLayout.VERTICAL);
        dock.setGravity(Gravity.CENTER_HORIZONTAL);
        dock.setBackgroundColor(UiTheme.COLOR_CARD);
        dock.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(16));

        FrameLayout outerRing = new FrameLayout(context);
        outerRing.setBackground(theme.rounded(UiTheme.COLOR_RED_BG, 999, UiTheme.COLOR_RED_SOLID, 2));
        outerRing.setLayoutParams(new LinearLayout.LayoutParams(theme.dp(74), theme.dp(74)));

        FrameLayout redBtn = new FrameLayout(context);
        redBtn.setBackground(theme.rounded(UiTheme.COLOR_RED_SOLID, 999));
        redBtn.setLayoutParams(new FrameLayout.LayoutParams(theme.dp(60), theme.dp(60), Gravity.CENTER));

        circleInnerShape = new View(context);
        circleInnerShape.setBackground(theme.rounded(Color.WHITE, 999));
        redBtn.addView(circleInnerShape, new FrameLayout.LayoutParams(theme.dp(20), theme.dp(20), Gravity.CENTER));

        outerRing.addView(redBtn);
        outerRing.setOnClickListener(v -> onToggleRecord());
        dock.addView(outerRing);

        tvRecordCaption = theme.makeSecondaryLabel(UiI18n.pick(lang, "开始统一查房录音", "Start Batch Recording"));
        tvRecordCaption.setTypeface(Typeface.DEFAULT_BOLD);
        tvRecordCaption.setPadding(0, theme.dp(8), 0, 0);
        dock.addView(tvRecordCaption);
        outer.addView(dock);

        return outer;
    }

    private void renderRosterGrid() {
        if (rosterGridBox == null) return;
        String lang = lang();
        int total = activePatients.size();
        int checked = checkedRosterPatientIds.size();
        tvRosterHeader.setText(UiI18n.pick(lang,
                "在院点名 " + total + " 床 · 已点名/匹配 " + checked + " 床（轻点标灰）",
                "Ward Roster " + total + " · Checked/Matched " + checked + " (tap to mark)"));

        int collapsedLimit = 6;
        if (total > collapsedLimit) {
            tvRosterToggle.setVisibility(View.VISIBLE);
            tvRosterToggle.setText(rosterExpanded
                    ? UiI18n.pick(lang, "收起名单 ▴", "Collapse ▴")
                    : UiI18n.pick(lang, "展开全部 (" + total + ") ▾", "Expand (" + total + ") ▾"));
        } else {
            tvRosterToggle.setVisibility(View.GONE);
        }

        rosterGridBox.removeAllViews();
        int limit = rosterExpanded ? total : Math.min(collapsedLimit, total);
        ScrollView innerScroll = null;
        LinearLayout targetBox = rosterGridBox;
        if (rosterExpanded && total > 10) {
            innerScroll = new ScrollView(context);
            innerScroll.setVerticalScrollBarEnabled(true);
            innerScroll.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(156)));
            targetBox = new LinearLayout(context);
            targetBox.setOrientation(LinearLayout.VERTICAL);
            innerScroll.addView(targetBox);
            rosterGridBox.addView(innerScroll);
        }

        for (int i = 0; i < limit; i += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rLp.topMargin = theme.dp(5);
            row.setLayoutParams(rLp);

            View left = makeRosterChip(activePatients.get(i), lang);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lLp.rightMargin = theme.dp(4);
            left.setLayoutParams(lLp);
            row.addView(left);

            if (i + 1 < limit) {
                View right = makeRosterChip(activePatients.get(i + 1), lang);
                LinearLayout.LayoutParams riLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                riLp.leftMargin = theme.dp(4);
                right.setLayoutParams(riLp);
                row.addView(right);
            } else {
                View spacer = new View(context);
                LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                spLp.leftMargin = theme.dp(4);
                spacer.setLayoutParams(spLp);
                row.addView(spacer);
            }
            targetBox.addView(row);
        }
    }

    private View makeRosterChip(PatientStore.Patient p, String lang) {
        boolean done = checkedRosterPatientIds.contains(p.id);
        TextView tv = new TextView(context);
        String label = ((p.bed != null && !p.bed.isEmpty()) ? (p.bed + " ") : "")
                + (p.name != null ? p.name : "");
        tv.setText((done ? "✓ " : "") + label.trim());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(done ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
        tv.setTextColor(done ? UiTheme.COLOR_TEXT_MUTED : theme.accentColor());
        tv.setBackground(theme.rounded(done ? UiTheme.COLOR_SURFACE : theme.accentSoftBg(), 7));
        tv.setPadding(theme.dp(8), theme.dp(5), theme.dp(8), theme.dp(5));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        theme.applyTabularNums(tv);
        tv.setOnClickListener(v -> {
            if (checkedRosterPatientIds.contains(p.id)) checkedRosterPatientIds.remove(p.id);
            else checkedRosterPatientIds.add(p.id);
            renderRosterGrid();
        });
        return tv;
    }

    private void renderDailyPrompts() {
        String lang = lang();
        ClinicalDocumentSpec spec = ClinicalDocCatalog.getById("daily_progress");
        if (spec == null) return;
        List<String> prompts = UiI18n.inquiryPrompts(spec, lang);
        int total = prompts.size();
        int done = checkedPrompts.size();
        tvPromptProgress.setText(UiI18n.pick(lang, "已核 " + done + "/" + total, "Checked " + done + "/" + total));

        promptListBox.removeAllViews();
        for (int i = 0; i < prompts.size(); i++) {
            final int idx = i;
            boolean checked = checkedPrompts.contains(idx);
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(theme.rounded(checked ? UiTheme.COLOR_GREEN_BG : UiTheme.COLOR_SURFACE, 8));
            row.setPadding(theme.dp(10), theme.dp(7), theme.dp(10), theme.dp(7));
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rLp.topMargin = theme.dp(5);
            row.setLayoutParams(rLp);

            TextView tv = new TextView(context);
            tv.setText((checked ? "✓ " : (i + 1) + ". ") + prompts.get(i));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tv.setTextColor(checked ? UiTheme.COLOR_GREEN_TEXT : UiTheme.COLOR_TEXT_PRIMARY);
            tv.setLineSpacing(theme.dp(2), 1.0f);
            row.addView(tv);

            row.setOnClickListener(v -> {
                if (checkedPrompts.contains(idx)) checkedPrompts.remove(idx);
                else checkedPrompts.add(idx);
                renderDailyPrompts();
            });
            promptListBox.addView(row);
        }
    }

    private View buildPreviewStage() {
        String lang = lang();
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(16));
        sv.addView(col);

        LinearLayout headerBar = new LinearLayout(context);
        headerBar.setOrientation(LinearLayout.HORIZONTAL);
        headerBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hbLp.bottomMargin = theme.dp(10);
        headerBar.setLayoutParams(hbLp);

        TextView tvPrevTitle = theme.makeSectionTitle(UiI18n.pick(lang,
                "逐床确认预览（防串患者核对）", "Per-Bed Confirmation Preview"));
        tvPrevTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerBar.addView(tvPrevTitle);

        Button btnBackEdit = theme.makeCompactButton(
                UiI18n.pick(lang, "返回修改转写", "Edit Transcript"),
                UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnBackEdit.setOnClickListener(v -> {
            transcriptExpanded = true;
            transcriptBox.setVisibility(View.VISIBLE);
            previewStage.setVisibility(View.GONE);
            recordStage.setVisibility(View.VISIBLE);
        });
        headerBar.addView(btnBackEdit);
        col.addView(headerBar);

        matchedListBox = new LinearLayout(context);
        matchedListBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(matchedListBox);

        // Quarantined Unmatched Segments Card (Amber Border)
        unmatchedCard = new LinearLayout(context);
        unmatchedCard.setOrientation(LinearLayout.VERTICAL);
        unmatchedCard.setBackground(theme.rounded(
                UiTheme.COLOR_AMBER_BG, UiTheme.RADIUS_CARD, UiTheme.COLOR_AMBER_BORDER, 1));
        unmatchedCard.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));
        LinearLayout.LayoutParams ucLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ucLp.topMargin = theme.dp(8);
        unmatchedCard.setLayoutParams(ucLp);
        unmatchedCard.setVisibility(View.GONE);

        TextView tvUnmTitle = new TextView(context);
        tvUnmTitle.setText(UiI18n.pick(lang,
                "未匹配片段（未自动写入 · 可手动归属或忽略）",
                "Unmatched Segments (Not Auto-Written · Assign or Ignore)"));
        tvUnmTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvUnmTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvUnmTitle.setTextColor(UiTheme.COLOR_AMBER_TEXT);
        unmatchedCard.addView(tvUnmTitle);

        unmatchedListBox = new LinearLayout(context);
        unmatchedListBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ulLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulLp.topMargin = theme.dp(8);
        unmatchedListBox.setLayoutParams(ulLp);
        unmatchedCard.addView(unmatchedListBox);
        col.addView(unmatchedCard);

        outer.addView(sv);

        // Sticky Bottom Confirm Write Bar
        outer.addView(theme.makeDivider());
        LinearLayout foot = new LinearLayout(context);
        foot.setBackgroundColor(UiTheme.COLOR_CARD);
        foot.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));

        btnConfirmWrite = theme.makePrimaryButton("");
        theme.applyTabularNums(btnConfirmWrite);
        btnConfirmWrite.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        btnConfirmWrite.setOnClickListener(v -> commitCheckedEntries());
        foot.addView(btnConfirmWrite);
        outer.addView(foot);

        return outer;
    }

    private void onToggleRecord() {
        if (processing) return;
        if (!recorder.isRecording()) {
            coordinator.requestRecordAudioPermission(this::startRecording);
        } else {
            stopAndTranscribe();
        }
    }

    private void startRecording() {
        boolean started = recorder.start(context, new WavAudioRecorder.OnProgressListener() {
            @Override
            public void onProgress(long durationMs, float amplitudeNormalized) {
                coordinator.runOnUi(() -> tvTimer.setText(formatDuration(durationMs)));
            }

            @Override
            public void onError(String message) {
                coordinator.runOnUi(() -> {
                    updateRecordBtnVisual(false);
                    tvStatusHint.setText(message);
                    coordinator.toast(message);
                });
            }
        });
        if (started) {
            updateRecordBtnVisual(true);
            tvStatusHint.setText(UiI18n.pick(lang(),
                    "正在录制全病区查房 · 请顺口报出床号或姓名",
                    "Recording ward rounds · mention bed number or patient name"));
        }
    }

    private void stopAndTranscribe() {
        String lang = lang();
        File wavFile = recorder.stop();
        updateRecordBtnVisual(false);
        if (wavFile == null || !wavFile.exists() || wavFile.length() <= 44) {
            tvStatusHint.setText(UiI18n.pick(lang, "录音时长过短，未生成有效音频", "Recording too short"));
            return;
        }

        AppCoordinator.ApiConfig api = coordinator.getApiConfig();
        if (api.apiKey.trim().isEmpty()) {
            transcriptExpanded = true;
            transcriptBox.setVisibility(View.VISIBLE);
            tvStatusHint.setText(UiI18n.t(lang, "error_api_key"));
            coordinator.toast(UiI18n.t(lang, "error_api_key"));
            return;
        }

        processing = true;
        tvStatusHint.setText(UiI18n.pick(lang,
                "正在分片转写查房录音（>110秒自动分片）...",
                "Transcribing multi-bed audio (>110s auto-split)..."));
        tvRecordCaption.setText(UiI18n.pick(lang, "转写中...", "Transcribing..."));

        AiMedicalClient.transcribeAudioFile(
                api.preset, api.baseUrl, api.asrModel, api.apiKey, wavFile,
                new AiMedicalClient.MultiChunkAsrCallback() {
                    @Override
                    public void onChunkProgress(int completedChunks, int totalChunks, String chunkText) {
                        coordinator.runOnUi(() -> tvStatusHint.setText(UiI18n.pick(lang(),
                                "转写进度 " + completedChunks + "/" + totalChunks + " 段...",
                                "Transcribing chunk " + completedChunks + "/" + totalChunks + "...")));
                    }

                    @Override
                    public void onSuccess(String fullTranscript, long totalDurationMs) {
                        coordinator.runOnUi(() -> {
                            processing = false;
                            tvRecordCaption.setText(UiI18n.pick(lang(), "开始统一查房录音", "Start Batch Recording"));
                            etTranscript.setText(fullTranscript);
                            transcriptExpanded = true;
                            transcriptBox.setVisibility(View.VISIBLE);
                            runBatchSplitOnTranscript(fullTranscript);
                        });
                    }

                    @Override
                    public void onError(String message) {
                        coordinator.runOnUi(() -> {
                            processing = false;
                            tvRecordCaption.setText(UiI18n.pick(lang(), "开始统一查房录音", "Start Batch Recording"));
                            tvStatusHint.setText(message);
                            transcriptExpanded = true;
                            transcriptBox.setVisibility(View.VISIBLE);
                            coordinator.toast(message);
                        });
                    }
                });
    }

    private void runBatchSplitOnTranscript(String transcript) {
        String lang = lang();
        if (transcript == null || transcript.trim().isEmpty()) {
            coordinator.toast(UiI18n.t(lang, "error_empty_transcript"));
            return;
        }
        AppCoordinator.ApiConfig api = coordinator.getApiConfig();
        if (api.apiKey.trim().isEmpty()) {
            coordinator.toast(UiI18n.t(lang, "error_api_key"));
            return;
        }

        processing = true;
        btnRunSplit.setEnabled(false);
        btnRunSplit.setText(UiI18n.t(lang, "batch_processing"));
        tvStatusHint.setText(UiI18n.t(lang, "batch_processing"));

        // Explicitly sync unified single-key Chat config before calling 4-arg batch method
        AppCoordinator.applyBatchChatConfig(api);
        AiMedicalClient.generateBatchDailyProgress(
                transcript.trim(),
                activeRecords,
                lang,
                new AiMedicalClient.BatchRoundCallback() {
                    @Override
                    public void onSuccess(BatchRoundSplitter.BatchResult result) {
                        coordinator.runOnUi(() -> {
                            processing = false;
                            btnRunSplit.setEnabled(true);
                            btnRunSplit.setText(UiI18n.pick(lang(),
                                    "AI 切分归属并生成各床病程", "AI Split & Draft Per-Bed Notes"));
                            populatePreview(result);
                        });
                    }

                    @Override
                    public void onError(String message) {
                        coordinator.runOnUi(() -> {
                            processing = false;
                            btnRunSplit.setEnabled(true);
                            btnRunSplit.setText(UiI18n.pick(lang(),
                                    "AI 切分归属并生成各床病程", "AI Split & Draft Per-Bed Notes"));
                            tvStatusHint.setText(message);
                            coordinator.toast(message);
                        });
                    }
                });
    }

    private void populatePreview(BatchRoundSplitter.BatchResult result) {
        committed = false;
        reviewItems.clear();
        unmatchedItems.clear();
        if (result != null) {
            for (BatchRoundSplitter.BatchEntry entry : result.entries) {
                reviewItems.add(new EditableBatchItem(
                        entry.patientId, entry.confidence, entry.excerpt, entry.noteText));
                if (entry.patientId != null && !entry.patientId.isEmpty()) {
                    checkedRosterPatientIds.add(entry.patientId);
                }
            }
            unmatchedItems.addAll(result.unmatchedSegments);
        }
        renderRosterGrid();
        recordStage.setVisibility(View.GONE);
        previewStage.setVisibility(View.VISIBLE);
        renderPreviewLists();
    }

    private void renderPreviewLists() {
        String lang = lang();
        matchedListBox.removeAllViews();

        String[] patientLabels = new String[activePatients.size()];
        for (int i = 0; i < activePatients.size(); i++) {
            patientLabels[i] = activePatients.get(i).displayLabel();
        }

        if (reviewItems.isEmpty()) {
            LinearLayout empty = theme.makeCard();
            empty.addView(theme.makeMutedLabel(UiI18n.pick(lang,
                    "暂未匹配到具体床位，请检查下方未匹配片段并手动归属。",
                    "No beds matched automatically. Assign unmatched segments below.")));
            matchedListBox.addView(empty);
        } else {
            for (int i = 0; i < reviewItems.size(); i++) {
                final EditableBatchItem item = reviewItems.get(i);
                LinearLayout card = theme.makeCard();
                card.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

                // Top Row: Checkbox + Patient Spinner
                LinearLayout top = new LinearLayout(context);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);

                CheckBox cb = new CheckBox(context);
                cb.setChecked(item.checked);
                cb.setOnCheckedChangeListener((btn, isChecked) -> {
                    item.checked = isChecked;
                    updateConfirmButtonCount();
                });
                top.addView(cb);

                Spinner spPat = new Spinner(context);
                spPat.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, patientLabels));
                spPat.setBackground(theme.inputDrawable());
                int selIdx = findActivePatientIndex(item.patientId);
                spPat.setSelection(Math.max(0, selIdx), false);
                spPat.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                        if (pos >= 0 && pos < activePatients.size()) {
                            item.patientId = activePatients.get(pos).id;
                            updateConfirmButtonCount();
                        }
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {}
                });
                spPat.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                top.addView(spPat);
                card.addView(top);

                // Badges Row: Confidence + Pending Yellow Count
                LinearLayout badgeRow = new LinearLayout(context);
                badgeRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                brLp.topMargin = theme.dp(8);
                badgeRow.setLayoutParams(brLp);

                boolean isHigh = BatchRoundSplitter.CONFIDENCE_HIGH.equalsIgnoreCase(item.confidence);
                boolean isLow = BatchRoundSplitter.CONFIDENCE_LOW.equalsIgnoreCase(item.confidence);
                String confText = UiI18n.t(lang, "batch_confidence") + ": "
                        + UiI18n.t(lang, isHigh ? "batch_confidence_high"
                        : (isLow ? "batch_confidence_low" : "batch_confidence_medium"));
                badgeRow.addView(theme.makeBadge(confText,
                        isHigh ? UiTheme.COLOR_GREEN_BG : UiTheme.COLOR_AMBER_BG,
                        isHigh ? UiTheme.COLOR_GREEN_TEXT : UiTheme.COLOR_AMBER_TEXT));

                int pending = YellowMarkEngine.countPending(item.noteText);
                TextView tvPending = theme.makeBadge(
                        UiI18n.pick(lang, pending + " 处待核", pending + " to verify"),
                        pending > 0 ? UiTheme.COLOR_AMBER_BG : UiTheme.COLOR_GREEN_BG,
                        pending > 0 ? UiTheme.COLOR_AMBER_TEXT : UiTheme.COLOR_GREEN_TEXT);
                LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                pLp.leftMargin = theme.dp(6);
                tvPending.setLayoutParams(pLp);
                badgeRow.addView(tvPending);
                card.addView(badgeRow);

                // Original Excerpt
                if (!item.excerpt.isEmpty()) {
                    TextView tvEx = theme.makeMutedLabel(UiI18n.pick(lang, "原话摘录：", "Excerpt: ") + item.excerpt);
                    tvEx.setPadding(0, theme.dp(6), 0, theme.dp(4));
                    card.addView(tvEx);
                }

                // Editable generated daily progress note
                EditText etNote = theme.makeMultilineInput("", item.noteText, 4);
                etNote.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                    @Override public void afterTextChanged(Editable s) {
                        item.noteText = s.toString();
                        int pCnt = YellowMarkEngine.countPending(item.noteText);
                        tvPending.setText(UiI18n.pick(lang, pCnt + " 处待核", pCnt + " to verify"));
                        updateConfirmButtonCount();
                    }
                });
                card.addView(etNote);
                matchedListBox.addView(card);
            }
        }

        // Unmatched Segments Section
        unmatchedListBox.removeAllViews();
        if (unmatchedItems.isEmpty()) {
            unmatchedCard.setVisibility(View.GONE);
        } else {
            unmatchedCard.setVisibility(View.VISIBLE);
            for (int i = 0; i < unmatchedItems.size(); i++) {
                final int idx = i;
                BatchRoundSplitter.UnmatchedSegment seg = unmatchedItems.get(i);
                LinearLayout box = new LinearLayout(context);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setBackground(theme.rounded(UiTheme.COLOR_CARD, 8, UiTheme.COLOR_AMBER_BORDER, 1));
                box.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) bLp.topMargin = theme.dp(8);
                box.setLayoutParams(bLp);

                TextView tvEx = new TextView(context);
                tvEx.setText(seg.excerpt);
                tvEx.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                tvEx.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
                box.addView(tvEx);

                TextView tvReason = theme.makeMutedLabel(UiI18n.pick(lang, "隔离原因：", "Reason: ") + seg.reason);
                tvReason.setTextColor(UiTheme.COLOR_AMBER_TEXT);
                tvReason.setPadding(0, theme.dp(4), 0, theme.dp(8));
                box.addView(tvReason);

                LinearLayout assignRow = new LinearLayout(context);
                assignRow.setOrientation(LinearLayout.HORIZONTAL);
                assignRow.setGravity(Gravity.CENTER_VERTICAL);

                Spinner spTarget = new Spinner(context);
                spTarget.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, patientLabels));
                spTarget.setBackground(theme.inputDrawable());
                LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                spLp.rightMargin = theme.dp(8);
                spTarget.setLayoutParams(spLp);
                assignRow.addView(spTarget);

                Button btnAdd = theme.makeCompactButton(
                        UiI18n.pick(lang, "加入待写入", "Add to Queue"),
                        theme.accentColor(), Color.WHITE);
                btnAdd.setOnClickListener(v -> {
                    int pos = spTarget.getSelectedItemPosition();
                    if (pos >= 0 && pos < activePatients.size()) {
                        PatientStore.Patient target = activePatients.get(pos);
                        String drafted = UiI18n.isEn(lang)
                                ? ("[Subjective Symptoms and General Status] " + seg.excerpt
                                        + "\n[Objective Findings] {{VERIFY:Confirm bedside vitals and exam}}")
                                : ("【主观症状与一般情况】" + seg.excerpt
                                        + "\n【客观体征】{{待核:请补充床旁生命体征与查体所见}}");
                        reviewItems.add(new EditableBatchItem(
                                target.id, BatchRoundSplitter.CONFIDENCE_MEDIUM, seg.excerpt, drafted));
                        unmatchedItems.remove(idx);
                        renderPreviewLists();
                    }
                });
                assignRow.addView(btnAdd);
                box.addView(assignRow);
                unmatchedListBox.addView(box);
            }
        }

        updateConfirmButtonCount();
    }

    private void updateConfirmButtonCount() {
        String lang = lang();
        int count = 0;
        for (EditableBatchItem item : reviewItems) {
            if (item.checked && item.noteText != null && !item.noteText.trim().isEmpty()
                    && findPatientById(item.patientId) != null) {
                count++;
            }
        }
        if (btnConfirmWrite != null) {
            btnConfirmWrite.setEnabled(!committed && count > 0);
            btnConfirmWrite.setText(UiI18n.pick(lang,
                    "确认写入已勾选患者日常病程（" + count + " 位）",
                    "Write Checked Daily Progress Notes (" + count + ")"));
        }
    }

    private void commitCheckedEntries() {
        if (committed) return;
        String lang = lang();
        int validSelectionCount = 0;
        for (EditableBatchItem item : reviewItems) {
            if (item.checked && item.noteText != null && !item.noteText.trim().isEmpty()
                    && findPatientById(item.patientId) != null) {
                validSelectionCount++;
            }
        }
        if (validSelectionCount == 0) {
            coordinator.toast(UiI18n.pick(lang, "请至少勾选一位有效患者病程", "Check at least one valid entry"));
            return;
        }
        committed = true;
        if (btnConfirmWrite != null) btnConfirmWrite.setEnabled(false);

        int writtenCount = 0;
        Set<String> touchedPatientIds = new HashSet<>();
        String dateSep = "\n\n--- " + PatientStore.todayIsoDate() + " ---\n";

        for (EditableBatchItem item : reviewItems) {
            if (!item.checked || item.noteText == null || item.noteText.trim().isEmpty()) continue;
            PatientStore.Patient target = findPatientById(item.patientId);
            if (target == null) continue;

            // Aggregate every catalog alias, append safely, then keep one canonical key only.
            String existing = AppCoordinator.readCanonicalDraft(target, "daily_progress");
            String merged = existing.trim().isEmpty()
                    ? item.noteText.trim()
                    : (existing.trim() + dateSep + item.noteText.trim());
            AppCoordinator.setCanonicalDraft(target, "daily_progress", merged);
            touchedPatientIds.add(target.id);
            writtenCount++;
        }

        if (writtenCount == 0) {
            coordinator.toast(UiI18n.pick(lang, "请至少勾选一位有效患者病程", "Check at least one valid entry"));
            return;
        }

        coordinator.getStore().save();
        PatientStore.Patient active = coordinator.getActivePatient();
        if (active != null && touchedPatientIds.contains(active.id)) {
            coordinator.reloadCourseDocTypeFromStore("daily_progress");
        }
        coordinator.refreshAllTabs();
        dismissSafe();
        coordinator.toast(UiI18n.pick(lang,
                "已安全写入 " + writtenCount + " 位患者的日常病程草稿",
                "Saved daily progress drafts for " + writtenCount + " patient(s)"));
    }

    private int findActivePatientIndex(String patientId) {
        for (int i = 0; i < activePatients.size(); i++) {
            if (activePatients.get(i).id.equals(patientId)) return i;
        }
        return 0;
    }

    private PatientStore.Patient findPatientById(String patientId) {
        for (PatientStore.Patient p : coordinator.getStore().patients) {
            if (p != null && p.id.equals(patientId)) return p;
        }
        return null;
    }

    private void updateRecordBtnVisual(boolean recording) {
        String lang = lang();
        if (recording) {
            circleInnerShape.setBackground(theme.rounded(Color.WHITE, 4));
            tvRecordCaption.setText(UiI18n.pick(lang, "停止录音并 AI 切分", "Stop & Split with AI"));
            tvRecordCaption.setTextColor(UiTheme.COLOR_RED_SOLID);
        } else {
            circleInnerShape.setBackground(theme.rounded(Color.WHITE, 999));
            tvRecordCaption.setText(UiI18n.pick(lang, "开始统一查房录音", "Start Batch Recording"));
            tvRecordCaption.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        }
    }

    private void handleCloseAttempt() {
        String lang = lang();
        if (recorder.isRecording()) {
            new AlertDialog.Builder(context)
                    .setTitle(UiI18n.pick(lang, "正在录制查房录音", "Recording in Progress"))
                    .setMessage(UiI18n.pick(lang, "确认中止当前查房录音并关闭？", "Discard active recording and close?"))
                    .setNegativeButton(UiI18n.pick(lang, "继续录音", "Keep Recording"), null)
                    .setPositiveButton(UiI18n.pick(lang, "中止并关闭", "Discard & Close"), (d, w) -> {
                        recorder.cancel();
                        dismissSafe();
                    })
                    .show();
        } else {
            dismissSafe();
        }
    }

    private void dismissSafe() {
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    private static String formatDuration(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        return String.format(Locale.US, "%02d:%02d", min, sec);
    }
}
