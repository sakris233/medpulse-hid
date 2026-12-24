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

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dedicated full-screen focus recording modal.
 * High-contrast anti-misclick layout: large tabular-nums timer, live waveform bars,
 * local 16kHz WAV persistence via {@link WavAudioRecorder}, automatic >110s chunked ASR via
 * {@link AiMedicalClient#transcribeAudioFile}, and speaker diarization review with role editing.
 */
public final class RecorderModal {

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;
    private final String targetLabel;
    private final AppCoordinator.RecorderResultCallback callback;

    private final WavAudioRecorder recorder = new WavAudioRecorder();
    private final List<DiarizedSegment> diarizedSegments = new ArrayList<>();

    private Dialog dialog;
    private LinearLayout recordStage;
    private LinearLayout reviewStage;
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
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
        this.targetLabel = targetLabel != null && !targetLabel.isEmpty() ? targetLabel : "专注录音";
        this.callback = callback;
    }

    public void show() {
        dialog = new Dialog(context, android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setContentView(buildRoot());
        dialog.show();
    }

    private View buildRoot() {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiTheme.COLOR_CANVAS);

        // Top Bar
        LinearLayout topbar = new LinearLayout(context);
        topbar.setOrientation(LinearLayout.HORIZONTAL);
        topbar.setGravity(Gravity.CENTER_VERTICAL);
        topbar.setBackgroundColor(UiTheme.COLOR_CARD);
        topbar.setPadding(theme.dp(16), theme.dp(14), theme.dp(16), theme.dp(14));

        TextView tvTitle = theme.makeSectionTitle(targetLabel);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topbar.addView(tvTitle);

        TextView btnClose = new TextView(context);
        btnClose.setText("关闭");
        btnClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnClose.setTypeface(Typeface.DEFAULT_BOLD);
        btnClose.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        btnClose.setPadding(theme.dp(10), theme.dp(4), theme.dp(4), theme.dp(4));
        btnClose.setOnClickListener(v -> handleCloseAttempt());
        topbar.addView(btnClose);
        root.addView(topbar);
        root.addView(theme.makeDivider());

        // Stage 1: Focus Recording Panel
        recordStage = buildRecordStage();
        root.addView(recordStage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Stage 2: Post-ASR Diarization Review Panel
        reviewStage = buildReviewStage();
        reviewStage.setVisibility(View.GONE);
        root.addView(reviewStage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        return root;
    }

    private LinearLayout buildRecordStage() {
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(theme.dp(20), theme.dp(32), theme.dp(20), theme.dp(32));

        // Local persistence badge
        LinearLayout localPill = new LinearLayout(context);
        localPill.setOrientation(LinearLayout.HORIZONTAL);
        localPill.setGravity(Gravity.CENTER_VERTICAL);
        localPill.setBackground(theme.rounded(UiTheme.COLOR_CARD, 999, UiTheme.COLOR_BORDER_SUBTLE, 1));
        localPill.setPadding(theme.dp(14), theme.dp(7), theme.dp(14), theme.dp(7));
        ImageView shield = UiIcons.makeIconView(context, UiIcons.Icon.SHIELD, 15, UiTheme.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(theme.dp(15), theme.dp(15));
        sLp.rightMargin = theme.dp(6);
        shield.setLayoutParams(sLp);
        localPill.addView(shield);
        TextView tvLocal = theme.makeSecondaryLabel("16kHz 录音实时保存在本机");
        tvLocal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        theme.applyTabularNums(tvLocal);
        localPill.addView(tvLocal);
        col.addView(localPill);

        // Large tabular-nums timer
        tvTimer = new TextView(context);
        tvTimer.setText("00:00");
        tvTimer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 52);
        tvTimer.setTypeface(Typeface.DEFAULT_BOLD);
        tvTimer.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        theme.applyTabularNums(tvTimer);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = theme.dp(36);
        tvTimer.setLayoutParams(tLp);
        col.addView(tvTimer);

        tvStageHint = theme.makeMutedLabel("点击下方红色按钮开始录制查房或问诊对话");
        tvStageHint.setGravity(Gravity.CENTER);
        tvStageHint.setPadding(0, theme.dp(8), 0, 0);
        col.addView(tvStageHint);

        // Waveform Card
        LinearLayout waveCard = theme.makeCard();
        LinearLayout.LayoutParams wcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(116));
        wcLp.topMargin = theme.dp(28);
        waveCard.setLayoutParams(wcLp);
        waveCard.setGravity(Gravity.CENTER);
        waveformView = new WaveformView(context, theme.accentColor());
        waveCard.addView(waveformView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        col.addView(waveCard);

        // Spacer
        View spacer = new View(context);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(1, 0, 1f));
        col.addView(spacer);

        // Prominent Red Anti-Misclick Start/Stop Circle Button
        FrameLayout outerRing = new FrameLayout(context);
        outerRing.setBackground(theme.rounded(UiTheme.COLOR_RED_BG, 999, UiTheme.COLOR_RED_SOLID, 2));
        LinearLayout.LayoutParams orLp = new LinearLayout.LayoutParams(theme.dp(88), theme.dp(88));
        outerRing.setLayoutParams(orLp);

        redCircleBtn = new FrameLayout(context);
        redCircleBtn.setBackground(theme.rounded(UiTheme.COLOR_RED_SOLID, 999));
        FrameLayout.LayoutParams rcLp = new FrameLayout.LayoutParams(theme.dp(72), theme.dp(72), Gravity.CENTER);
        redCircleBtn.setLayoutParams(rcLp);

        circleInnerShape = new View(context);
        circleInnerShape.setBackground(theme.rounded(Color.WHITE, 999));
        redCircleBtn.addView(circleInnerShape, new FrameLayout.LayoutParams(theme.dp(24), theme.dp(24), Gravity.CENTER));

        outerRing.addView(redCircleBtn);
        outerRing.setOnClickListener(v -> onToggleRecord());
        col.addView(outerRing);

        tvBtnCaption = theme.makeSecondaryLabel("开始录音");
        tvBtnCaption.setTypeface(Typeface.DEFAULT_BOLD);
        tvBtnCaption.setPadding(0, theme.dp(12), 0, 0);
        col.addView(tvBtnCaption);

        return col;
    }

    private LinearLayout buildReviewStage() {
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);

        LinearLayout infoBar = new LinearLayout(context);
        infoBar.setOrientation(LinearLayout.VERTICAL);
        infoBar.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(8));
        infoBar.addView(theme.makeSectionTitle("医患对话角色核对"));
        TextView hint = theme.makeMutedLabel("点击任意角色标签可切换为「医生」「患者或其他人」或「不确定」");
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

        Button btnReRecord = theme.makeSecondaryButton("重新录音");
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rLp.rightMargin = theme.dp(8);
        btnReRecord.setLayoutParams(rLp);
        btnReRecord.setOnClickListener(v -> {
            diarizedSegments.clear();
            tvTimer.setText("00:00");
            tvStageHint.setText("点击下方红色按钮开始录制查房或问诊对话");
            waveformView.reset();
            recordStage.setVisibility(View.VISIBLE);
            reviewStage.setVisibility(View.GONE);
        });

        Button btnConfirm = theme.makePrimaryButton("确认写入素材");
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
            tvStageHint.setText("正在录制 · 16kHz PCM 实时落盘，防中断丢稿");
        }
    }

    private void stopRecordingAndTranscribe() {
        File wavFile = recorder.stop();
        lastRecordedFile = wavFile;
        updateRecordButtonVisual(false);
        if (wavFile == null || !wavFile.exists() || wavFile.length() <= 44) {
            tvStageHint.setText("录音时长过短，未生成有效音频");
            return;
        }
        coordinator.getSession().addPendingAudioPath(wavFile.getAbsolutePath());

        AppCoordinator.ApiConfig api = coordinator.getApiConfig();
        if (api.apiKey.trim().isEmpty()) {
            tvStageHint.setText("录音已保存在本机，未配置 API Key 无法自动转写");
            showManualFallbackDialog("录音已保存在本机（" + wavFile.getName() + "），当前未配置大模型 API Key，可前往设置填写或手动补充口述要点。");
            return;
        }

        processing = true;
        tvStageHint.setText("正在转写音频（超过 110 秒自动分片）...");
        tvBtnCaption.setText("转写处理中");

        AiMedicalClient.transcribeAudioFile(
                api.preset,
                api.baseUrl,
                api.asrModel,
                api.apiKey,
                wavFile,
                new AiMedicalClient.MultiChunkAsrCallback() {
                    @Override
                    public void onChunkProgress(int completedChunks, int totalChunks, String chunkText) {
                        coordinator.runOnUi(() -> tvStageHint.setText(
                                "音频转写进度 " + completedChunks + "/" + totalChunks + " 段..."));
                    }

                    @Override
                    public void onSuccess(String fullTranscript, long totalDurationMs) {
                        coordinator.runOnUi(() -> tvStageHint.setText("转写完成，正在标注医患说话人角色..."));
                        AiMedicalClient.diarizeTranscript(
                                api.preset,
                                api.baseUrl,
                                api.chatModel,
                                api.apiKey,
                                fullTranscript,
                                new AiMedicalClient.DiarizationCallback() {
                                    @Override
                                    public void onSuccess(List<DiarizedSegment> segments, String formattedText) {
                                        coordinator.runOnUi(() -> {
                                            processing = false;
                                            tvBtnCaption.setText("开始录音");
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
                                            tvBtnCaption.setText("开始录音");
                                            diarizedSegments.clear();
                                            diarizedSegments.add(new DiarizedSegment(
                                                    DiarizedSegment.Role.UNCERTAIN, fullTranscript.trim()));
                                            showDiarizationReview();
                                            coordinator.toast("角色标注失败，已保留原始转写文本");
                                        });
                                    }
                                });
                    }

                    @Override
                    public void onError(String message) {
                        coordinator.runOnUi(() -> {
                            processing = false;
                            tvBtnCaption.setText("开始录音");
                            tvStageHint.setText("转写失败：" + message);
                            showManualFallbackDialog("转写失败（" + message + "）。录音文件已安全保存在本机，可手动输入摘要或稍后重试。");
                        });
                    }
                });
    }

    private void showManualFallbackDialog(String message) {
        EditText et = theme.makeMultilineInput("可在此手动补充问诊要点，或直接取消返回", "", 4);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(18), theme.dp(10), theme.dp(18), theme.dp(8));
        TextView tv = theme.makeSecondaryLabel(message);
        box.addView(tv);
        box.addView(et);

        new AlertDialog.Builder(context)
                .setTitle("音频已保存本地")
                .setView(box)
                .setNegativeButton("留在录音页", null)
                .setPositiveButton("使用补充文本", (d, w) -> {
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
                label = "医生";
            } else if (seg.role == DiarizedSegment.Role.PATIENT_OR_OTHER) {
                bg = UiTheme.COLOR_GREEN_BG;
                fg = UiTheme.COLOR_GREEN_TEXT;
                label = "患者或其他人";
            } else {
                bg = UiTheme.COLOR_AMBER_BG;
                fg = UiTheme.COLOR_AMBER_TEXT;
                label = "不确定 · 点击归属";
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
        String[] labels = {"医生", "患者或其他人", "不确定"};
        DiarizedSegment.Role[] roles = {
                DiarizedSegment.Role.DOCTOR,
                DiarizedSegment.Role.PATIENT_OR_OTHER,
                DiarizedSegment.Role.UNCERTAIN
        };
        new AlertDialog.Builder(context)
                .setTitle("选择该段说话人角色")
                .setItems(labels, (d, which) -> {
                    diarizedSegments.set(idx, new DiarizedSegment(roles[which], seg.text));
                    renderDiarizedList();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void updateRecordButtonVisual(boolean recording) {
        if (recording) {
            circleInnerShape.setBackground(theme.rounded(Color.WHITE, 4));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(theme.dp(24), theme.dp(24), Gravity.CENTER);
            circleInnerShape.setLayoutParams(lp);
            tvBtnCaption.setText("停止并转写");
            tvBtnCaption.setTextColor(UiTheme.COLOR_RED_SOLID);
        } else {
            circleInnerShape.setBackground(theme.rounded(Color.WHITE, 999));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(theme.dp(24), theme.dp(24), Gravity.CENTER);
            circleInnerShape.setLayoutParams(lp);
            tvBtnCaption.setText("开始录音");
            tvBtnCaption.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        }
    }

    private void handleCloseAttempt() {
        if (recorder.isRecording()) {
            new AlertDialog.Builder(context)
                    .setTitle("正在录音")
                    .setMessage("确认中止当前录音并关闭页面？")
                    .setNegativeButton("继续录音", null)
                    .setPositiveButton("中止并关闭", (d, w) -> {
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

    /**
     * Minimal live bar waveform view with zero dependencies.
     */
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
