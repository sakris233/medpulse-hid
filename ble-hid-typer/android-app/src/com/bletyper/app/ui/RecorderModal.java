package com.bletyper.app.ui;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.ai.DiarizedSegment;
import com.bletyper.app.media.WavAudioRecorder;
import com.bletyper.app.model.ClinicalDocCatalog;
import com.bletyper.app.model.ClinicalDocCatalog.ClinicalDocumentSpec;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Dedicated full-screen focus recording modal (v0.7).
 * Features a target document type switcher (all 20 catalog templates), dynamic checkable
 * 4-8 required inquiry prompt cards with live tabular-nums progress, 16kHz PCM WAV recording,
 * >110s chunked ASR, speaker diarization review, and full zh/en localization.
 */
public final class RecorderModal {

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;
    private final String targetLabel;
    private final AppCoordinator.RecorderResultCallback callback;

    private final WavAudioRecorder recorder = new WavAudioRecorder();
    private final List<DiarizedSegment> diarizedSegments = new ArrayList<>();
    private final Set<Integer> checkedPrompts = new HashSet<>();

    private String currentDocTypeId;
    private Dialog dialog;
    private LinearLayout recordStage;
    private LinearLayout reviewStage;
    private TextView tvDocTypeChip;
    private TextView tvPromptProgress;
    private LinearLayout promptListBox;
    private TextView tvTimer;
    private TextView tvStageHint;
    private WaveformView waveformView;
    private FrameLayout redCircleBtn;
    private View circleInnerShape;
    private TextView tvBtnCaption;
    private LinearLayout reviewListBox;
    private File lastRecordedFile;
    private boolean processing = false;

    public RecorderModal(Context context, AppCoordinator coordinator, String targetLabel,
                         AppCoordinator.RecorderResultCallback callback) {
        this(context, coordinator, targetLabel, "admission_record", callback);
    }

    public RecorderModal(Context context, AppCoordinator coordinator, String targetLabel,
                         String initialDocTypeId, AppCoordinator.RecorderResultCallback callback) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
        this.targetLabel = targetLabel != null && !targetLabel.isEmpty()
                ? targetLabel
                : UiI18n.pick(coordinator.getAppLanguage(), "专注录音", "Focus Recording");
        ClinicalDocumentSpec resolved = ClinicalDocCatalog.resolve(initialDocTypeId);
        this.currentDocTypeId = resolved != null ? resolved.id : "admission_record";
        this.callback = callback;
    }

    public void show() {
        dialog = new Dialog(context, android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setContentView(buildRoot());
        renderPromptChecklist();
        dialog.show();
    }

    private String lang() {
        return coordinator.getAppLanguage();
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

        TextView tvTitle = theme.makeSectionTitle(targetLabel);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topbar.addView(tvTitle);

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

        // Stage 1: Focus Recording Panel with Dynamic Inquiry Prompt Checklist
        recordStage = buildRecordStage();
        root.addView(recordStage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Stage 2: Post-ASR Diarization Review Panel
        reviewStage = buildReviewStage();
        reviewStage.setVisibility(View.GONE);
        root.addView(reviewStage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        return root;
    }

    private LinearLayout buildRecordStage() {
        String lang = lang();
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);

        // Top Target Doc Type Switcher Bar
        LinearLayout docBar = new LinearLayout(context);
        docBar.setOrientation(LinearLayout.HORIZONTAL);
        docBar.setGravity(Gravity.CENTER_VERTICAL);
        docBar.setBackgroundColor(UiTheme.COLOR_CARD);
        docBar.setPadding(theme.dp(16), theme.dp(10), theme.dp(16), theme.dp(10));

        TextView lblDoc = theme.makeMutedLabel(UiI18n.pick(lang, "目标文书", "Target Template"));
        LinearLayout.LayoutParams ldLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ldLp.rightMargin = theme.dp(8);
        lblDoc.setLayoutParams(ldLp);
        docBar.addView(lblDoc);

        tvDocTypeChip = theme.makeBadge(
                UiI18n.docTitleById(currentDocTypeId, lang) + " ▾",
                theme.accentSoftBg(), theme.accentColor());
        tvDocTypeChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvDocTypeChip.setOnClickListener(v -> openDocTypeSwitcher());
        docBar.addView(tvDocTypeChip);

        View barSpacer = new View(context);
        barSpacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        docBar.addView(barSpacer);

        tvPromptProgress = theme.makeBadge("0/0", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY);
        docBar.addView(tvPromptProgress);
        outer.addView(docBar);
        outer.addView(theme.makeDivider());

        // Scrollable middle area: Dynamic Inquiry Prompts + Timer & Waveform
        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));
        sv.addView(col);

        // Dynamic Inquiry Prompt Checklist Card
        LinearLayout promptCard = theme.makeCard();
        promptCard.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

        LinearLayout pHead = new LinearLayout(context);
        pHead.setOrientation(LinearLayout.HORIZONTAL);
        pHead.setGravity(Gravity.CENTER_VERTICAL);

        TextView pTitle = theme.makeSectionTitle(UiI18n.pick(lang,
                "本类文书必问/必录要点提词卡",
                "Required Inquiry & Recording Prompts"));
        pTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        pTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pHead.addView(pTitle);
        promptCard.addView(pHead);

        TextView pSub = theme.makeMutedLabel(UiI18n.pick(lang,
                "轻点勾选已问/已录项；未提及项由 AI 自动标黄待核，绝不编造",
                "Tap items as covered; unmentioned items will be flagged {{VERIFY:...}}, never invented"));
        pSub.setPadding(0, theme.dp(3), 0, theme.dp(8));
        promptCard.addView(pSub);

        promptListBox = new LinearLayout(context);
        promptListBox.setOrientation(LinearLayout.VERTICAL);
        promptCard.addView(promptListBox);
        col.addView(promptCard);

        // Timer + Local persistence badge + Waveform Card
        LinearLayout meterCard = theme.makeCard();
        meterCard.setGravity(Gravity.CENTER_HORIZONTAL);
        meterCard.setPadding(theme.dp(16), theme.dp(14), theme.dp(16), theme.dp(14));

        LinearLayout localPill = new LinearLayout(context);
        localPill.setOrientation(LinearLayout.HORIZONTAL);
        localPill.setGravity(Gravity.CENTER_VERTICAL);
        localPill.setBackground(theme.rounded(UiTheme.COLOR_SURFACE, 999));
        localPill.setPadding(theme.dp(12), theme.dp(5), theme.dp(12), theme.dp(5));
        ImageView shield = UiIcons.makeIconView(context, UiIcons.Icon.SHIELD, 14, UiTheme.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(theme.dp(14), theme.dp(14));
        sLp.rightMargin = theme.dp(6);
        shield.setLayoutParams(sLp);
        localPill.addView(shield);
        TextView tvLocal = theme.makeSecondaryLabel(UiI18n.pick(lang,
                "16kHz 录音实时保存在本机", "16kHz local WAV recording"));
        tvLocal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        theme.applyTabularNums(tvLocal);
        localPill.addView(tvLocal);
        meterCard.addView(localPill);

        tvTimer = new TextView(context);
        tvTimer.setText("00:00");
        tvTimer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 42);
        tvTimer.setTypeface(Typeface.DEFAULT_BOLD);
        tvTimer.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        theme.applyTabularNums(tvTimer);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = theme.dp(10);
        tvTimer.setLayoutParams(tLp);
        meterCard.addView(tvTimer);

        tvStageHint = theme.makeMutedLabel(UiI18n.pick(lang,
                "点击下方红色按钮开始录制查房或问诊对话",
                "Tap the red button below to start recording"));
        tvStageHint.setGravity(Gravity.CENTER);
        tvStageHint.setPadding(0, theme.dp(4), 0, theme.dp(10));
        meterCard.addView(tvStageHint);

        waveformView = new WaveformView(context, theme.accentColor());
        meterCard.addView(waveformView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(64)));
        col.addView(meterCard);

        outer.addView(sv);

        // Sticky bottom Anti-Misclick Start/Stop Control Dock
        outer.addView(theme.makeDivider());
        LinearLayout dock = new LinearLayout(context);
        dock.setOrientation(LinearLayout.VERTICAL);
        dock.setGravity(Gravity.CENTER_HORIZONTAL);
        dock.setBackgroundColor(UiTheme.COLOR_CARD);
        dock.setPadding(theme.dp(16), theme.dp(14), theme.dp(16), theme.dp(18));

        FrameLayout outerRing = new FrameLayout(context);
        outerRing.setBackground(theme.rounded(UiTheme.COLOR_RED_BG, 999, UiTheme.COLOR_RED_SOLID, 2));
        outerRing.setLayoutParams(new LinearLayout.LayoutParams(theme.dp(76), theme.dp(76)));

        redCircleBtn = new FrameLayout(context);
        redCircleBtn.setBackground(theme.rounded(UiTheme.COLOR_RED_SOLID, 999));
        redCircleBtn.setLayoutParams(new FrameLayout.LayoutParams(theme.dp(62), theme.dp(62), Gravity.CENTER));

        circleInnerShape = new View(context);
        circleInnerShape.setBackground(theme.rounded(Color.WHITE, 999));
        redCircleBtn.addView(circleInnerShape, new FrameLayout.LayoutParams(theme.dp(22), theme.dp(22), Gravity.CENTER));

        outerRing.addView(redCircleBtn);
        outerRing.setOnClickListener(v -> onToggleRecord());
        dock.addView(outerRing);

        tvBtnCaption = theme.makeSecondaryLabel(UiI18n.pick(lang, "开始录音", "Start Recording"));
        tvBtnCaption.setTypeface(Typeface.DEFAULT_BOLD);
        tvBtnCaption.setPadding(0, theme.dp(8), 0, 0);
        dock.addView(tvBtnCaption);
        outer.addView(dock);

        return outer;
    }

    private void openDocTypeSwitcher() {
        new DocTypePickerDialog(context, coordinator, currentDocTypeId, spec -> {
            if (spec == null) return;
            currentDocTypeId = spec.id;
            checkedPrompts.clear();
            renderPromptChecklist();
        }).show();
    }

    private void renderPromptChecklist() {
        String lang = lang();
        ClinicalDocumentSpec spec = ClinicalDocCatalog.resolve(currentDocTypeId);
        if (spec == null) spec = ClinicalDocCatalog.getById("admission_record");
        if (spec == null) return;

        tvDocTypeChip.setText(UiI18n.docTitle(spec, lang) + " ▾");
        List<String> prompts = UiI18n.inquiryPrompts(spec, lang);
        int total = prompts.size();
        int done = checkedPrompts.size();
        tvPromptProgress.setText(UiI18n.pick(lang,
                "已核 " + done + "/" + total,
                "Checked " + done + "/" + total));
        if (done > 0 && done == total) {
            tvPromptProgress.setBackground(theme.rounded(UiTheme.COLOR_GREEN_BG, UiTheme.RADIUS_BADGE));
            tvPromptProgress.setTextColor(UiTheme.COLOR_GREEN_TEXT);
        } else {
            tvPromptProgress.setBackground(theme.rounded(UiTheme.COLOR_SURFACE, UiTheme.RADIUS_BADGE));
            tvPromptProgress.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        }

        promptListBox.removeAllViews();
        for (int i = 0; i < prompts.size(); i++) {
            final int idx = i;
            final boolean isChecked = checkedPrompts.contains(idx);
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(theme.rounded(
                    isChecked ? UiTheme.COLOR_GREEN_BG : UiTheme.COLOR_SURFACE, 8));
            row.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), theme.dp(8));
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rLp.topMargin = theme.dp(6);
            row.setLayoutParams(rLp);

            LinearLayout checkBox = new LinearLayout(context);
            checkBox.setGravity(Gravity.CENTER);
            checkBox.setBackground(isChecked
                    ? theme.rounded(UiTheme.COLOR_GREEN_TEXT, 6)
                    : theme.rounded(UiTheme.COLOR_CARD, 6, UiTheme.COLOR_BORDER_INPUT, 1));
            LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(theme.dp(18), theme.dp(18));
            cbLp.rightMargin = theme.dp(8);
            checkBox.setLayoutParams(cbLp);
            if (isChecked) {
                checkBox.addView(UiIcons.makeIconView(context, UiIcons.Icon.CHECK, 12, Color.WHITE),
                        new LinearLayout.LayoutParams(theme.dp(12), theme.dp(12)));
            }
            row.addView(checkBox);

            TextView tv = new TextView(context);
            tv.setText((i + 1) + ". " + prompts.get(i));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tv.setTextColor(isChecked ? UiTheme.COLOR_GREEN_TEXT : UiTheme.COLOR_TEXT_PRIMARY);
            tv.setLineSpacing(theme.dp(2), 1.0f);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv);

            row.setOnClickListener(v -> {
                if (checkedPrompts.contains(idx)) checkedPrompts.remove(idx);
                else checkedPrompts.add(idx);
                renderPromptChecklist();
            });
            promptListBox.addView(row);
        }
    }

    private LinearLayout buildReviewStage() {
        String lang = lang();
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);

        LinearLayout infoBar = new LinearLayout(context);
        infoBar.setOrientation(LinearLayout.VERTICAL);
        infoBar.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(8));
        infoBar.addView(theme.makeSectionTitle(UiI18n.pick(lang, "医患对话角色核对", "Speaker Diarization Review")));
        TextView hint = theme.makeMutedLabel(UiI18n.pick(lang,
                "点击任意角色标签可切换为「医生」「患者或其他人」或「不确定」",
                "Tap any role badge to toggle Clinician / Patient / Uncertain"));
        hint.setPadding(0, theme.dp(4), 0, 0);
        infoBar.addView(hint);
        outer.addView(infoBar);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        reviewListBox = new LinearLayout(context);
        reviewListBox.setOrientation(LinearLayout.VERTICAL);
        reviewListBox.setPadding(theme.dp(16), theme.dp(4), theme.dp(16), theme.dp(16));
        sv.addView(reviewListBox);
        outer.addView(sv);

        LinearLayout foot = new LinearLayout(context);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setBackgroundColor(UiTheme.COLOR_CARD);
        foot.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));

        Button btnReRecord = theme.makeSecondaryButton(UiI18n.pick(lang, "重新录音", "Re-Record"));
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rLp.rightMargin = theme.dp(8);
        btnReRecord.setLayoutParams(rLp);
        btnReRecord.setOnClickListener(v -> {
            diarizedSegments.clear();
            tvTimer.setText("00:00");
            tvStageHint.setText(UiI18n.pick(lang(),
                    "点击下方红色按钮开始录制查房或问诊对话",
                    "Tap the red button below to start recording"));
            waveformView.reset();
            recordStage.setVisibility(View.VISIBLE);
            reviewStage.setVisibility(View.GONE);
        });

        Button btnConfirm = theme.makePrimaryButton(UiI18n.pick(lang, "确认写入素材", "Insert Transcript"));
        btnConfirm.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
        btnConfirm.setOnClickListener(v -> {
            String formatted = DiarizedSegment.formatTranscript(diarizedSegments);
            if (callback != null) {
                callback.onTranscriptConfirmed(new ArrayList<>(diarizedSegments), formatted);
            }
            dismissSafe();
        });

        foot.addView(btnReRecord);
        foot.addView(btnConfirm);
        outer.addView(theme.makeDivider());
        outer.addView(foot);
        return outer;
    }

    private void onToggleRecord() {
        if (processing) return;
        if (!recorder.isRecording()) {
            coordinator.requestRecordAudioPermission(this::startRecording);
        } else {
            stopRecordingAndTranscribe();
        }
    }

    private void startRecording() {
        boolean started = recorder.start(context, new WavAudioRecorder.OnProgressListener() {
            @Override
            public void onProgress(long durationMs, float amplitudeNormalized) {
                coordinator.runOnUi(() -> {
                    tvTimer.setText(formatDuration(durationMs));
                    waveformView.pushAmplitude(amplitudeNormalized);
                });
            }

            @Override
            public void onError(String message) {
                coordinator.runOnUi(() -> {
                    updateRecordButtonVisual(false);
                    tvStageHint.setText(message);
                    coordinator.toast(message);
                });
            }
        });
        if (started) {
            File f = recorder.getOutputFile();
            if (f != null) {
                coordinator.getSession().setActiveRecordingFile(f);
            }
            updateRecordButtonVisual(true);
            tvStageHint.setText(UiI18n.pick(lang(),
                    "正在录制 · 16kHz PCM 实时落盘，防中断丢稿",
                    "Recording · 16kHz PCM saved continuously on device"));
        }
    }

    private void stopRecordingAndTranscribe() {
        String lang = lang();
        File wavFile = recorder.stop();
        lastRecordedFile = wavFile;
        updateRecordButtonVisual(false);
        if (wavFile == null || !wavFile.exists() || wavFile.length() <= 44) {
            tvStageHint.setText(UiI18n.pick(lang,
                    "录音时长过短，未生成有效音频",
                    "Recording too short; no audio captured"));
            return;
        }
        coordinator.getSession().addPendingAudioPath(wavFile.getAbsolutePath());

        AppCoordinator.ApiConfig api = coordinator.getApiConfig();
        if (api.apiKey.trim().isEmpty()) {
            tvStageHint.setText(UiI18n.pick(lang,
                    "录音已保存在本机，未配置 API Key 无法自动转写",
                    "Audio saved locally; configure API key in Settings for ASR"));
            showManualFallbackDialog(UiI18n.pick(lang,
                    "录音已保存在本机（" + wavFile.getName() + "），当前未配置大模型 API Key，可前往设置填写或手动补充口述要点。",
                    "Audio saved locally (" + wavFile.getName() + "). Enter an API key in Settings or add notes manually below."));
            return;
        }

        processing = true;
        tvStageHint.setText(UiI18n.pick(lang,
                "正在转写音频（超过 110 秒自动分片）...",
                "Transcribing audio (auto-chunking > 110s)..."));
        tvBtnCaption.setText(UiI18n.pick(lang, "转写处理中", "Transcribing..."));

        AiMedicalClient.transcribeAudioFile(
                api.preset, api.baseUrl, api.asrModel, api.apiKey, wavFile,
                new AiMedicalClient.MultiChunkAsrCallback() {
                    @Override
                    public void onChunkProgress(int completedChunks, int totalChunks, String chunkText) {
                        coordinator.runOnUi(() -> tvStageHint.setText(UiI18n.pick(lang(),
                                "音频转写进度 " + completedChunks + "/" + totalChunks + " 段...",
                                "Transcribing chunk " + completedChunks + "/" + totalChunks + "...")));
                    }

                    @Override
                    public void onSuccess(String fullTranscript, long totalDurationMs) {
                        coordinator.runOnUi(() -> tvStageHint.setText(UiI18n.pick(lang(),
                                "转写完成，正在标注医患说话人角色...",
                                "Transcription done; labeling speaker roles...")));
                        AiMedicalClient.diarizeTranscript(
                                api.preset, api.baseUrl, api.chatModel, api.apiKey, fullTranscript,
                                new AiMedicalClient.DiarizationCallback() {
                                    @Override
                                    public void onSuccess(List<DiarizedSegment> segments, String formattedText) {
                                        coordinator.runOnUi(() -> {
                                            processing = false;
                                            tvBtnCaption.setText(UiI18n.pick(lang(), "开始录音", "Start Recording"));
                                            diarizedSegments.clear();
                                            diarizedSegments.addAll(segments);
                                            if (diarizedSegments.isEmpty() && !fullTranscript.trim().isEmpty()) {
                                                diarizedSegments.add(new DiarizedSegment(
                                                        DiarizedSegment.Role.UNCERTAIN, fullTranscript.trim()));
                                            }
                                            showDiarizationReview();
                                        });
                                    }

                                    @Override
                                    public void onError(String message) {
                                        coordinator.runOnUi(() -> {
                                            processing = false;
                                            tvBtnCaption.setText(UiI18n.pick(lang(), "开始录音", "Start Recording"));
                                            diarizedSegments.clear();
                                            diarizedSegments.add(new DiarizedSegment(
                                                    DiarizedSegment.Role.UNCERTAIN, fullTranscript.trim()));
                                            showDiarizationReview();
                                            coordinator.toast(UiI18n.pick(lang(),
                                                    "角色标注失败，已保留原始转写文本",
                                                    "Diarization failed; raw transcript preserved"));
                                        });
                                    }
                                });
                    }

                    @Override
                    public void onError(String message) {
                        coordinator.runOnUi(() -> {
                            processing = false;
                            tvBtnCaption.setText(UiI18n.pick(lang(), "开始录音", "Start Recording"));
                            tvStageHint.setText(UiI18n.pick(lang(), "转写失败：", "ASR failed: ") + message);
                            showManualFallbackDialog(UiI18n.pick(lang(),
                                    "转写失败（" + message + "）。录音文件已安全保存在本机，可手动输入摘要或稍后重试。",
                                    "ASR failed (" + message + "). Audio is safe on device; enter manual notes or retry."));
                        });
                    }
                });
    }

    private void showManualFallbackDialog(String message) {
        String lang = lang();
        EditText et = theme.makeMultilineInput(
                UiI18n.pick(lang, "可在此手动补充问诊要点，或直接取消返回", "Enter manual dictation notes here"),
                "", 4);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(18), theme.dp(10), theme.dp(18), theme.dp(8));
        box.addView(theme.makeSecondaryLabel(message));
        box.addView(et);

        new AlertDialog.Builder(context)
                .setTitle(UiI18n.pick(lang, "音频已保存本地", "Audio Saved Locally"))
                .setView(box)
                .setNegativeButton(UiI18n.pick(lang, "留在录音页", "Stay"), null)
                .setPositiveButton(UiI18n.pick(lang, "使用补充文本", "Use Text"), (d, w) -> {
                    String txt = et.getText().toString().trim();
                    if (!txt.isEmpty()) {
                        diarizedSegments.clear();
                        diarizedSegments.add(new DiarizedSegment(DiarizedSegment.Role.DOCTOR, txt));
                        showDiarizationReview();
                    }
                })
                .show();
    }

    private void showDiarizationReview() {
        recordStage.setVisibility(View.GONE);
        reviewStage.setVisibility(View.VISIBLE);
        renderDiarizedList();
    }

    private void renderDiarizedList() {
        String lang = lang();
        reviewListBox.removeAllViews();
        for (int i = 0; i < diarizedSegments.size(); i++) {
            final int idx = i;
            DiarizedSegment seg = diarizedSegments.get(i);
            LinearLayout card = theme.makeCard();
            card.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));

            LinearLayout top = new LinearLayout(context);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            int bg;
            int fg;
            String label;
            if (seg.role == DiarizedSegment.Role.DOCTOR) {
                bg = theme.accentSoftBg();
                fg = theme.accentColor();
                label = UiI18n.pick(lang, "医生", "Clinician");
            } else if (seg.role == DiarizedSegment.Role.PATIENT_OR_OTHER) {
                bg = UiTheme.COLOR_GREEN_BG;
                fg = UiTheme.COLOR_GREEN_TEXT;
                label = UiI18n.pick(lang, "患者或其他人", "Patient / Other");
            } else {
                bg = UiTheme.COLOR_AMBER_BG;
                fg = UiTheme.COLOR_AMBER_TEXT;
                label = UiI18n.pick(lang, "不确定 · 点击归属", "Uncertain · Tap to Assign");
            }

            TextView badge = theme.makeBadge(label, bg, fg);
            badge.setOnClickListener(v -> showRoleSelector(idx, seg));
            top.addView(badge);

            View spacer = new View(context);
            spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
            top.addView(spacer);

            TextView tvIndex = theme.makeMutedLabel("#" + (i + 1));
            theme.applyTabularNums(tvIndex);
            top.addView(tvIndex);
            card.addView(top);

            TextView tvBody = new TextView(context);
            tvBody.setText(seg.text);
            tvBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tvBody.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
            tvBody.setLineSpacing(theme.dp(3), 1.0f);
            tvBody.setPadding(0, theme.dp(8), 0, 0);
            card.addView(tvBody);

            reviewListBox.addView(card);
        }
    }

    private void showRoleSelector(int idx, DiarizedSegment seg) {
        String lang = lang();
        String[] labels = {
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
                .setTitle(UiI18n.pick(lang, "选择该段说话人角色", "Select Speaker Role"))
                .setItems(labels, (d, which) -> {
                    diarizedSegments.set(idx, new DiarizedSegment(roles[which], seg.text));
                    renderDiarizedList();
                })
                .setNegativeButton(UiI18n.t(lang, "cancel"), null)
                .show();
    }

    private void updateRecordButtonVisual(boolean recording) {
        String lang = lang();
        if (recording) {
            circleInnerShape.setBackground(theme.rounded(Color.WHITE, 4));
            circleInnerShape.setLayoutParams(new FrameLayout.LayoutParams(theme.dp(22), theme.dp(22), Gravity.CENTER));
            tvBtnCaption.setText(UiI18n.pick(lang, "停止并转写", "Stop & Transcribe"));
            tvBtnCaption.setTextColor(UiTheme.COLOR_RED_SOLID);
        } else {
            circleInnerShape.setBackground(theme.rounded(Color.WHITE, 999));
            circleInnerShape.setLayoutParams(new FrameLayout.LayoutParams(theme.dp(22), theme.dp(22), Gravity.CENTER));
            tvBtnCaption.setText(UiI18n.pick(lang, "开始录音", "Start Recording"));
            tvBtnCaption.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        }
    }

    private void handleCloseAttempt() {
        String lang = lang();
        if (recorder.isRecording()) {
            new AlertDialog.Builder(context)
                    .setTitle(UiI18n.pick(lang, "正在录音", "Recording in Progress"))
                    .setMessage(UiI18n.pick(lang, "确认中止当前录音并关闭页面？", "Discard active recording and close?"))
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

    private static final class WaveformView extends View {
        private static final int BAR_COUNT = 28;
        private final float[] bars = new float[BAR_COUNT];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        WaveformView(Context context, int barColor) {
            super(context);
            paint.setColor(barColor);
            paint.setStyle(Paint.Style.FILL);
        }

        void pushAmplitude(float amp) {
            System.arraycopy(bars, 1, bars, 0, BAR_COUNT - 1);
            bars[BAR_COUNT - 1] = Math.max(0.08f, Math.min(1.0f, amp));
            invalidate();
        }

        void reset() {
            for (int i = 0; i < BAR_COUNT; i++) bars[i] = 0f;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float slotW = (float) w / BAR_COUNT;
            float barW = Math.max(3f, slotW * 0.48f);
            float centerY = h / 2f;
            float maxBarH = h * 0.78f;

            for (int i = 0; i < BAR_COUNT; i++) {
                float level = bars[i] > 0f ? bars[i] : 0.12f;
                float bh = Math.max(barW, level * maxBarH);
                float left = i * slotW + (slotW - barW) / 2f;
                float top = centerY - bh / 2f;
                canvas.drawRoundRect(left, top, left + barW, top + bh, barW / 2f, barW / 2f, paint);
            }
        }
    }
}
