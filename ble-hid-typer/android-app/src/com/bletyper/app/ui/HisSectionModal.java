package com.bletyper.app.ui;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bletyper.app.model.HisSectionEngine;
import com.bletyper.app.model.HisSectionEngine.HisSection;
import com.bletyper.app.model.SequentialTypingState;
import com.bletyper.app.model.SequentialTypingState.Phase;
import com.bletyper.app.model.SequentialTypingState.Snapshot;
import com.bletyper.app.model.YellowMarkEngine;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Dedicated HIS fixed-box section typing modal.
 * Supports two seamless modes on the same screen:
 * - Mode A: Tap any section card to type strictly its headingless {@code cleanBody}.
 * - Mode B: Sequential section-by-section typing with configurable switch delay (default 3s)
 *   driven by {@link SequentialTypingState} and real {@link BleHidController.TypingEventListener}
 *   completion callbacks.
 */
public final class HisSectionModal {

    public interface DocTextUpdater {
        void onDocumentUpdated(String updatedDocText);
    }

    private static final int[] DELAY_OPTIONS = {2, 3, 5};

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;
    private final String docTitle;
    private final DocTextUpdater docTextUpdater;
    private final Runnable onRequestReturnToReview;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final SequentialTypingState sequentialState =
            new SequentialTypingState(SequentialTypingState.DEFAULT_SWITCH_DELAY_SECONDS);
    private final Set<Integer> singleTypedIndexes = new LinkedHashSet<>();

    private Dialog dialog;
    private String currentDocText;
    private List<HisSection> sections;
    private int selectedDelaySeconds = SequentialTypingState.DEFAULT_SWITCH_DELAY_SECONDS;
    private boolean sequentialActive = false;
    private int singleTypingIndex = -1;
    private long activeSeqBatchId = 0L;
    private long activeSingleBatchId = 0L;
    private boolean dismissed = false;

    // UI references
    private TextView tvHeaderSub;
    private LinearLayout llSeqLaunchCard;
    private final TextView[] delayPills = new TextView[DELAY_OPTIONS.length];
    private Button btnStartSequential;

    private LinearLayout llSeqControlCard;
    private TextView tvSeqPhaseBadge;
    private TextView tvSeqStepBadge;
    private TextView tvSeqCountdown;
    private TextView tvSeqPrompt;
    private ProgressBar pbSeqTyping;
    private LinearLayout llSeqPreviewBox;
    private TextView tvSeqPreviewMeta;
    private TextView tvSeqPreviewBody;
    private LinearLayout llSeqActiveControls;
    private Button btnSeqPauseResume;
    private Button btnSeqSkip;
    private Button btnSeqRetry;
    private Button btnSeqStop;
    private LinearLayout llSeqFinishedControls;

    private LinearLayout llSectionList;

    private final Runnable countdownTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (dismissed || !sequentialActive) return;
            if (sequentialState.getPhase() != Phase.COUNTDOWN) return;
            Snapshot snap = sequentialState.tickOneSecond();
            renderAll();
            if (snap.getPhase() == Phase.COUNTDOWN) {
                uiHandler.postDelayed(this, 1000L);
            } else if (snap.getPhase() == Phase.TYPING) {
                dispatchCurrentSequentialSection(snap);
            }
        }
    };

    private final BleHidController.TypingEventListener bleTypingListener =
            new BleHidController.TypingEventListener() {
                @Override
                public void onTypingProgress(long batchId, int done, int total) {
                    if (dismissed || batchId <= 0L) return;
                    if (sequentialActive
                            && batchId == activeSeqBatchId
                            && sequentialState.getPhase() == Phase.TYPING
                            && pbSeqTyping != null) {
                        int pct = total > 0 ? Math.min(100, Math.round((done * 100f) / total)) : 0;
                        pbSeqTyping.setProgress(pct);
                    }
                }

                @Override
                public void onTypingCompleted(long batchId, int typedChars) {
                    if (dismissed || batchId <= 0L) return;
                    if (sequentialActive
                            && batchId == activeSeqBatchId
                            && sequentialState.getPhase() == Phase.TYPING) {
                        activeSeqBatchId = 0L;
                        Snapshot next = sequentialState.onCurrentSectionTyped();
                        renderAll();
                        if (next.getPhase() == Phase.COUNTDOWN) {
                            scheduleNextTick();
                        } else if (next.getPhase() == Phase.COMPLETED) {
                            coordinator.toast("HIS 全部段落录入完成");
                        }
                    } else if (singleTypingIndex >= 0 && batchId == activeSingleBatchId) {
                        activeSingleBatchId = 0L;
                        singleTypedIndexes.add(singleTypingIndex);
                        singleTypingIndex = -1;
                        renderSectionList();
                    }
                }

                @Override
                public void onTypingStopped(long batchId, int done, int total) {
                    if (dismissed || batchId <= 0L) return;
                    if (sequentialActive
                            && batchId == activeSeqBatchId
                            && sequentialState.getPhase() == Phase.TYPING) {
                        activeSeqBatchId = 0L;
                        cancelTickTimer();
                        sequentialState.pause();
                        renderAll();
                    } else if (singleTypingIndex >= 0 && batchId == activeSingleBatchId) {
                        activeSingleBatchId = 0L;
                        singleTypingIndex = -1;
                        renderSectionList();
                    }
                }

                @Override
                public void onTypingError(long batchId, String message) {
                    if (dismissed || batchId <= 0L) return;
                    if (sequentialActive
                            && batchId == activeSeqBatchId
                            && sequentialState.getPhase() == Phase.TYPING) {
                        activeSeqBatchId = 0L;
                        cancelTickTimer();
                        sequentialState.pause();
                        renderAll();
                        coordinator.toast("录入中断，已暂停：" + message);
                    } else if (singleTypingIndex >= 0 && batchId == activeSingleBatchId) {
                        activeSingleBatchId = 0L;
                        singleTypingIndex = -1;
                        renderSectionList();
                    }
                }
            };

    public HisSectionModal(
            Context context,
            AppCoordinator coordinator,
            String docTitle,
            String initialDocText,
            DocTextUpdater docTextUpdater,
            Runnable onRequestReturnToReview) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
        this.docTitle = (docTitle == null || docTitle.trim().isEmpty()) ? "当前文书" : docTitle.trim();
        this.currentDocText = initialDocText != null ? initialDocText : "";
        this.docTextUpdater = docTextUpdater;
        this.onRequestReturnToReview = onRequestReturnToReview;
        this.sections = HisSectionEngine.parseSections(this.currentDocText);
    }

    public void show() {
        if (sections.isEmpty()) {
            coordinator.toast("文书正文为空，无法分段录入");
            return;
        }
        dismissed = false;
        dialog = new Dialog(context, android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(buildRootView());
        dialog.setOnDismissListener(d -> cleanup());
        coordinator.getBle().addTypingEventListener(bleTypingListener);
        renderAll();
        dialog.show();
    }

    public void dismiss() {
        cleanup();
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    private void cleanup() {
        if (dismissed) return;
        dismissed = true;
        cancelTickTimer();
        boolean wasTyping = (sequentialActive && sequentialState.getPhase() == Phase.TYPING)
                || singleTypingIndex >= 0
                || activeSeqBatchId > 0L
                || activeSingleBatchId > 0L;
        activeSeqBatchId = 0L;
        activeSingleBatchId = 0L;
        coordinator.getBle().removeTypingEventListener(bleTypingListener);
        if (wasTyping) {
            coordinator.getBle().sendStopCommand();
        }
        sequentialState.stop();
        sequentialActive = false;
        singleTypingIndex = -1;
    }

    private View buildRootView() {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiTheme.COLOR_CANVAS);

        // Top Bar
        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(UiTheme.COLOR_CARD);
        top.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));

        LinearLayout titleCol = new LinearLayout(context);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = theme.makeSectionTitle("HIS 分段录入 · " + docTitle);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleCol.addView(tvTitle);

        tvHeaderSub = theme.makeMutedLabel("");
        tvHeaderSub.setPadding(0, theme.dp(2), 0, 0);
        theme.applyTabularNums(tvHeaderSub);
        titleCol.addView(tvHeaderSub);
        top.addView(titleCol);

        TextView tvClose = new TextView(context);
        tvClose.setText("关闭");
        tvClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvClose.setTypeface(Typeface.DEFAULT_BOLD);
        tvClose.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        tvClose.setPadding(theme.dp(10), theme.dp(6), theme.dp(2), theme.dp(6));
        tvClose.setOnClickListener(v -> dismiss());
        top.addView(tvClose);

        root.addView(top);
        root.addView(theme.makeDivider());

        // Scrollable Body
        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(24));
        sv.addView(body);

        llSeqLaunchCard = buildSequentialLaunchCard();
        body.addView(llSeqLaunchCard);

        llSeqControlCard = buildSequentialControlCard();
        llSeqControlCard.setVisibility(View.GONE);
        body.addView(llSeqControlCard);

        TextView listHeader = theme.makeMutedLabel("按段点选输入（点击任意段落即发送纯正文，不含段标题）");
        listHeader.setPadding(theme.dp(2), theme.dp(4), theme.dp(2), theme.dp(8));
        body.addView(listHeader);

        llSectionList = new LinearLayout(context);
        llSectionList.setOrientation(LinearLayout.VERTICAL);
        body.addView(llSectionList);

        root.addView(sv);
        return root;
    }

    private LinearLayout buildSequentialLaunchCard() {
        LinearLayout card = theme.makeCard();

        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = theme.makeSectionTitle("顺序连打模式");
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topRow.addView(title);

        TextView delayLbl = theme.makeMutedLabel("换框间隔");
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlLp.rightMargin = theme.dp(6);
        delayLbl.setLayoutParams(dlLp);
        topRow.addView(delayLbl);

        for (int i = 0; i < DELAY_OPTIONS.length; i++) {
            final int sec = DELAY_OPTIONS[i];
            TextView pill = theme.makeFilterPill(sec + "秒", sec == selectedDelaySeconds);
            pill.setPadding(theme.dp(10), theme.dp(4), theme.dp(10), theme.dp(4));
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) pLp.leftMargin = theme.dp(4);
            pill.setLayoutParams(pLp);
            pill.setOnClickListener(v -> {
                selectedDelaySeconds = sec;
                refreshDelayPills();
            });
            delayPills[i] = pill;
            topRow.addView(pill);
        }
        card.addView(topRow);

        TextView sub = theme.makeMutedLabel("逐段仅发送纯正文，段间自动倒计时留出鼠标切换 HIS 输入框时间");
        sub.setPadding(0, theme.dp(6), 0, theme.dp(12));
        card.addView(sub);

        btnStartSequential = theme.makePrimaryButton("按顺序逐段连打（每段留 3 秒换框）");
        theme.applyTabularNums(btnStartSequential);
        btnStartSequential.setOnClickListener(v -> requestStartSequential());
        card.addView(btnStartSequential);

        return card;
    }

    private LinearLayout buildSequentialControlCard() {
        LinearLayout card = theme.makeCard();

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        tvSeqPhaseBadge = theme.makeBadge("换框倒计时", theme.accentSoftBg(), theme.accentColor());
        head.addView(tvSeqPhaseBadge);

        View spacer = new View(context);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        head.addView(spacer);

        tvSeqStepBadge = theme.makeBadge("第 1/1 段", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_SECONDARY);
        head.addView(tvSeqStepBadge);
        card.addView(head);

        tvSeqCountdown = new TextView(context);
        tvSeqCountdown.setText("3");
        tvSeqCountdown.setTextSize(TypedValue.COMPLEX_UNIT_SP, 54);
        tvSeqCountdown.setTypeface(Typeface.DEFAULT_BOLD);
        tvSeqCountdown.setTextColor(theme.accentColor());
        tvSeqCountdown.setGravity(Gravity.CENTER);
        tvSeqCountdown.setPadding(0, theme.dp(10), 0, theme.dp(2));
        theme.applyTabularNums(tvSeqCountdown);
        card.addView(tvSeqCountdown);

        tvSeqPrompt = new TextView(context);
        tvSeqPrompt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvSeqPrompt.setTypeface(Typeface.DEFAULT_BOLD);
        tvSeqPrompt.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tvSeqPrompt.setGravity(Gravity.CENTER);
        tvSeqPrompt.setPadding(theme.dp(4), theme.dp(4), theme.dp(4), theme.dp(8));
        theme.applyTabularNums(tvSeqPrompt);
        card.addView(tvSeqPrompt);

        pbSeqTyping = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        pbSeqTyping.setMax(100);
        pbSeqTyping.setVisibility(View.GONE);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(4));
        pbLp.bottomMargin = theme.dp(10);
        pbSeqTyping.setLayoutParams(pbLp);
        card.addView(pbSeqTyping);

        // Clean body preview box
        llSeqPreviewBox = new LinearLayout(context);
        llSeqPreviewBox.setOrientation(LinearLayout.VERTICAL);
        llSeqPreviewBox.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
        llSeqPreviewBox.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prevLp.topMargin = theme.dp(4);
        llSeqPreviewBox.setLayoutParams(prevLp);

        tvSeqPreviewMeta = theme.makeMutedLabel("即将输入纯正文（不含段标题）");
        tvSeqPreviewMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        theme.applyTabularNums(tvSeqPreviewMeta);
        llSeqPreviewBox.addView(tvSeqPreviewMeta);

        tvSeqPreviewBody = new TextView(context);
        tvSeqPreviewBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvSeqPreviewBody.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tvSeqPreviewBody.setLineSpacing(theme.dp(3), 1.0f);
        tvSeqPreviewBody.setMaxLines(4);
        tvSeqPreviewBody.setPadding(0, theme.dp(4), 0, 0);
        llSeqPreviewBox.addView(tvSeqPreviewBody);
        card.addView(llSeqPreviewBox);

        // Active Controls: Pause/Resume, Skip, Retry, Stop
        llSeqActiveControls = new LinearLayout(context);
        llSeqActiveControls.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        acLp.topMargin = theme.dp(12);
        llSeqActiveControls.setLayoutParams(acLp);

        btnSeqPauseResume = theme.makeCompactButton("暂停", theme.accentColor(), Color.WHITE);
        btnSeqPauseResume.setMinHeight(theme.dp(40));
        LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f);
        b1Lp.rightMargin = theme.dp(6);
        btnSeqPauseResume.setLayoutParams(b1Lp);
        btnSeqPauseResume.setOnClickListener(v -> onPauseResumeClicked());

        btnSeqSkip = theme.makeCompactButton("跳过本段", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnSeqSkip.setMinHeight(theme.dp(40));
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b2Lp.rightMargin = theme.dp(6);
        btnSeqSkip.setLayoutParams(b2Lp);
        btnSeqSkip.setOnClickListener(v -> onSkipClicked());

        btnSeqRetry = theme.makeCompactButton("重打本段", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnSeqRetry.setMinHeight(theme.dp(40));
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b3Lp.rightMargin = theme.dp(6);
        btnSeqRetry.setLayoutParams(b3Lp);
        btnSeqRetry.setOnClickListener(v -> onRetryClicked());

        btnSeqStop = theme.makeCompactButton("停止", UiTheme.COLOR_RED_BG, UiTheme.COLOR_RED_TEXT);
        btnSeqStop.setMinHeight(theme.dp(40));
        btnSeqStop.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.8f));
        btnSeqStop.setOnClickListener(v -> onStopClicked());

        llSeqActiveControls.addView(btnSeqPauseResume);
        llSeqActiveControls.addView(btnSeqSkip);
        llSeqActiveControls.addView(btnSeqRetry);
        llSeqActiveControls.addView(btnSeqStop);
        card.addView(llSeqActiveControls);

        // Finished Controls (COMPLETED / STOPPED)
        llSeqFinishedControls = new LinearLayout(context);
        llSeqFinishedControls.setOrientation(LinearLayout.HORIZONTAL);
        llSeqFinishedControls.setVisibility(View.GONE);
        LinearLayout.LayoutParams fcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fcLp.topMargin = theme.dp(12);
        llSeqFinishedControls.setLayoutParams(fcLp);

        Button btnRestart = theme.makeSecondaryButton("重新顺序连打");
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rLp.rightMargin = theme.dp(8);
        btnRestart.setLayoutParams(rLp);
        btnRestart.setOnClickListener(v -> requestStartSequential());

        Button btnBackList = theme.makePrimaryButton("返回分段列表");
        btnBackList.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnBackList.setOnClickListener(v -> {
            sequentialActive = false;
            renderAll();
        });

        llSeqFinishedControls.addView(btnRestart);
        llSeqFinishedControls.addView(btnBackList);
        card.addView(llSeqFinishedControls);

        return card;
    }

    private void refreshDelayPills() {
        for (int i = 0; i < DELAY_OPTIONS.length; i++) {
            theme.styleFilterPill(delayPills[i], DELAY_OPTIONS[i] == selectedDelaySeconds);
        }
        if (btnStartSequential != null) {
            btnStartSequential.setText("按顺序逐段连打（每段留 " + selectedDelaySeconds + " 秒换框）");
            btnStartSequential.setBackground(theme.rounded(theme.accentColor(), UiTheme.RADIUS_BUTTON));
        }
    }

    private void reparseSections() {
        this.sections = HisSectionEngine.parseSections(currentDocText);
    }

    private void renderAll() {
        if (tvHeaderSub != null) {
            int pendingTotal = YellowMarkEngine.countPending(currentDocText);
            String pendingStr = pendingTotal > 0 ? (" · " + pendingTotal + " 处待核") : " · 已核对";
            tvHeaderSub.setText("共 " + sections.size() + " 段" + pendingStr + " · 严禁输出段标题");
        }
        refreshDelayPills();
        if (sequentialActive) {
            llSeqLaunchCard.setVisibility(View.GONE);
            llSeqControlCard.setVisibility(View.VISIBLE);
            renderSequentialControl();
        } else {
            llSeqLaunchCard.setVisibility(View.VISIBLE);
            llSeqControlCard.setVisibility(View.GONE);
        }
        renderSectionList();
    }

    private void renderSequentialControl() {
        Snapshot snap = sequentialState.snapshot();
        Phase phase = snap.getPhase();
        int total = snap.getSectionCount();
        int idx = snap.getCurrentIndex();
        HisSection cur = snap.getCurrentSection();
        String title = cur != null ? cur.getTitle() : "";

        tvSeqStepBadge.setText(idx >= 0 && idx < total
                ? ("第 " + (idx + 1) + "/" + total + " 段")
                : ("共 " + total + " 段"));

        if (phase == Phase.COUNTDOWN) {
            tvSeqPhaseBadge.setText("换框倒计时");
            tvSeqPhaseBadge.setBackground(theme.rounded(theme.accentSoftBg(), UiTheme.RADIUS_BADGE));
            tvSeqPhaseBadge.setTextColor(theme.accentColor());

            tvSeqCountdown.setVisibility(View.VISIBLE);
            tvSeqCountdown.setText(String.valueOf(snap.getRemainingSeconds()));
            tvSeqCountdown.setTextColor(theme.accentColor());

            String actionVerb = idx == 0 ? "请点击" : "请切换到";
            tvSeqPrompt.setText(actionVerb + " HIS 的「" + title + "」框（第 " + (idx + 1) + "/" + total + " 段）");
            pbSeqTyping.setVisibility(View.GONE);
            llSeqActiveControls.setVisibility(View.VISIBLE);
            llSeqFinishedControls.setVisibility(View.GONE);

            btnSeqPauseResume.setText("暂停");
            btnSeqPauseResume.setBackground(theme.rounded(theme.accentColor(), 8));
        } else if (phase == Phase.TYPING) {
            tvSeqPhaseBadge.setText("正在录入");
            tvSeqPhaseBadge.setBackground(theme.rounded(UiTheme.COLOR_GREEN_BG, UiTheme.RADIUS_BADGE));
            tvSeqPhaseBadge.setTextColor(UiTheme.COLOR_GREEN_TEXT);

            tvSeqCountdown.setVisibility(View.GONE);
            tvSeqPrompt.setText("正在录入「" + title + "」纯正文（第 " + (idx + 1) + "/" + total + " 段）");
            pbSeqTyping.setVisibility(View.VISIBLE);
            llSeqActiveControls.setVisibility(View.VISIBLE);
            llSeqFinishedControls.setVisibility(View.GONE);

            btnSeqPauseResume.setText("暂停");
            btnSeqPauseResume.setBackground(theme.rounded(UiTheme.COLOR_AMBER_TEXT, 8));
        } else if (phase == Phase.PAUSED) {
            tvSeqPhaseBadge.setText("已暂停");
            tvSeqPhaseBadge.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, UiTheme.RADIUS_BADGE));
            tvSeqPhaseBadge.setTextColor(UiTheme.COLOR_AMBER_TEXT);

            tvSeqCountdown.setVisibility(View.VISIBLE);
            tvSeqCountdown.setText(String.valueOf(snap.getSwitchDelaySeconds()));
            tvSeqCountdown.setTextColor(UiTheme.COLOR_TEXT_MUTED);

            tvSeqPrompt.setText("已暂停 · 停留在「" + title + "」（第 " + (idx + 1) + "/" + total
                    + " 段），点继续后重新给足 " + snap.getSwitchDelaySeconds() + " 秒换框");
            pbSeqTyping.setVisibility(View.GONE);
            llSeqActiveControls.setVisibility(View.VISIBLE);
            llSeqFinishedControls.setVisibility(View.GONE);

            btnSeqPauseResume.setText("继续");
            btnSeqPauseResume.setBackground(theme.rounded(theme.accentColor(), 8));
        } else if (phase == Phase.COMPLETED) {
            tvSeqPhaseBadge.setText("全部录入完成");
            tvSeqPhaseBadge.setBackground(theme.rounded(UiTheme.COLOR_GREEN_BG, UiTheme.RADIUS_BADGE));
            tvSeqPhaseBadge.setTextColor(UiTheme.COLOR_GREEN_TEXT);

            tvSeqCountdown.setVisibility(View.GONE);
            tvSeqPrompt.setText("全部录入完成（已录入 " + snap.getCompletedCount() + " 段"
                    + (snap.getSkippedCount() > 0 ? ("，跳过 " + snap.getSkippedCount() + " 段") : "") + "）");
            pbSeqTyping.setVisibility(View.GONE);
            llSeqActiveControls.setVisibility(View.GONE);
            llSeqFinishedControls.setVisibility(View.VISIBLE);
        } else {
            tvSeqPhaseBadge.setText("已停止");
            tvSeqPhaseBadge.setBackground(theme.rounded(UiTheme.COLOR_SURFACE, UiTheme.RADIUS_BADGE));
            tvSeqPhaseBadge.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);

            tvSeqCountdown.setVisibility(View.GONE);
            tvSeqPrompt.setText("已停止顺序连打（已录入 " + snap.getCompletedCount() + " 段）");
            pbSeqTyping.setVisibility(View.GONE);
            llSeqActiveControls.setVisibility(View.GONE);
            llSeqFinishedControls.setVisibility(View.VISIBLE);
        }

        if (cur != null && (phase == Phase.COUNTDOWN || phase == Phase.TYPING || phase == Phase.PAUSED)) {
            String clean = cur.getCleanBody();
            int bytes = clean.getBytes(StandardCharsets.UTF_8).length;
            llSeqPreviewBox.setVisibility(View.VISIBLE);
            tvSeqPreviewMeta.setText("即将输入纯正文（不含「" + title + "」标题 · " + bytes + " B）");
            tvSeqPreviewBody.setText(clean.isEmpty() ? "本段正文为空，倒计时结束后将自动跳过" : clean);
        } else {
            llSeqPreviewBox.setVisibility(View.GONE);
        }
    }

    private void renderSectionList() {
        llSectionList.removeAllViews();
        Snapshot snap = sequentialState.snapshot();

        for (int i = 0; i < sections.size(); i++) {
            final int sectionIdx = i;
            final HisSection sec = sections.get(i);
            String clean = sec.getCleanBody();
            int bytes = clean.getBytes(StandardCharsets.UTF_8).length;
            int pendingCount = sec.getPendingMarkerCount();

            boolean isSeqCurrent = sequentialActive
                    && snap.getCurrentIndex() == i
                    && (snap.getPhase() == Phase.COUNTDOWN
                    || snap.getPhase() == Phase.TYPING
                    || snap.getPhase() == Phase.PAUSED);
            boolean isTypingNow = (singleTypingIndex == i)
                    || (isSeqCurrent && snap.getPhase() == Phase.TYPING);
            boolean isCompleted = singleTypedIndexes.contains(i)
                    || (sequentialActive && snap.getCompletedIndexes().contains(i));
            boolean isSkipped = sequentialActive && snap.getSkippedIndexes().contains(i);

            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            if (isSeqCurrent) {
                card.setBackground(theme.rounded(UiTheme.COLOR_CARD, UiTheme.RADIUS_CARD, theme.accentColor(), 2));
            } else {
                card.setBackground(theme.cardDrawable());
            }
            card.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = theme.dp(8);
            card.setLayoutParams(cLp);

            LinearLayout topRow = new LinearLayout(context);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView idxBadge = theme.makeBadge(String.valueOf(i + 1),
                    isSeqCurrent ? theme.accentColor() : UiTheme.COLOR_SURFACE,
                    isSeqCurrent ? Color.WHITE : UiTheme.COLOR_TEXT_SECONDARY);
            LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ibLp.rightMargin = theme.dp(8);
            idxBadge.setLayoutParams(ibLp);
            topRow.addView(idxBadge);

            TextView tvName = new TextView(context);
            tvName.setText(sec.getTitle());
            tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvName.setTypeface(Typeface.DEFAULT_BOLD);
            tvName.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nLp.rightMargin = theme.dp(8);
            tvName.setLayoutParams(nLp);
            topRow.addView(tvName);

            TextView tvBytes = theme.makeMutedLabel(bytes + " B");
            tvBytes.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            theme.applyTabularNums(tvBytes);
            topRow.addView(tvBytes);

            if (pendingCount > 0) {
                TextView pBadge = theme.makeBadge(pendingCount + " 处待核", UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
                LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                pbLp.leftMargin = theme.dp(6);
                pBadge.setLayoutParams(pbLp);
                topRow.addView(pBadge);
            }

            View spacer = new View(context);
            spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
            topRow.addView(spacer);

            TextView statusBadge;
            if (isTypingNow) {
                statusBadge = theme.makeBadge("录入中", theme.accentSoftBg(), theme.accentColor());
            } else if (isCompleted) {
                statusBadge = theme.makeBadge("已录入", UiTheme.COLOR_GREEN_BG, UiTheme.COLOR_GREEN_TEXT);
            } else if (isSkipped) {
                statusBadge = theme.makeBadge("已跳过", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_MUTED);
            } else {
                statusBadge = theme.makeBadge("录入本段", theme.accentSoftBg(), theme.accentColor());
            }
            topRow.addView(statusBadge);
            card.addView(topRow);

            String preview = clean.replace("\n", " ");
            if (preview.length() > 78) {
                preview = preview.substring(0, 78) + "...";
            }
            TextView tvBody = theme.makeSecondaryLabel(preview.isEmpty() ? "本段正文为空" : preview);
            tvBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tvBody.setPadding(0, theme.dp(6), 0, 0);
            card.addView(tvBody);

            card.setOnClickListener(v -> onSectionCardClicked(sectionIdx));
            llSectionList.addView(card);
        }
    }

    // ==================== Mode A: Single-Section Headingless Typing ====================

    private void onSectionCardClicked(int sectionIdx) {
        if (sectionIdx < 0 || sectionIdx >= sections.size()) return;

        if (sequentialActive) {
            Phase phase = sequentialState.getPhase();
            if (phase == Phase.TYPING) {
                coordinator.toast("正在录入当前段，请先暂停或等待完成");
                return;
            }
            if (phase == Phase.COUNTDOWN || phase == Phase.PAUSED || phase == Phase.COMPLETED) {
                cancelTickTimer();
                sequentialState.jumpTo(sectionIdx);
                renderAll();
                scheduleNextTick();
                return;
            }
        }

        if (!ensureBleConnected()) return;
        if (coordinator.getBle().isBusyTyping()) {
            coordinator.toast("硬件打字机正在打字中，请稍候");
            return;
        }

        HisSection sec = sections.get(sectionIdx);
        if (sec.hasPendingMarkers()) {
            YellowMarkEngine.TypingGuardResult guard = YellowMarkEngine.checkBeforeTyping(sec.getRawBody());
            StringBuilder msg = new StringBuilder();
            msg.append("「").append(sec.getTitle()).append("」存在 ")
                    .append(guard.pendingCount).append(" 处未确认标黄待核内容：\n\n");
            for (int i = 0; i < guard.pendingSnippets.size(); i++) {
                msg.append(i + 1).append(". ").append(guard.pendingSnippets.get(i)).append("\n");
            }
            msg.append("\n可返回核对，或仅确认本段标黄并发送纯正文。");
            new AlertDialog.Builder(context)
                    .setTitle("本段标黄待核确认")
                    .setMessage(msg.toString())
                    .setNegativeButton("返回核对", (d, w) -> {
                        if (onRequestReturnToReview != null) {
                            dismiss();
                            onRequestReturnToReview.run();
                        }
                    })
                    .setPositiveButton("确认本段并录入", (d, w) -> {
                        String confirmedRawBody = YellowMarkEngine.confirmAll(sec.getRawBody());
                        currentDocText = HisSectionEngine.replaceSectionBody(currentDocText, sec, confirmedRawBody);
                        if (docTextUpdater != null) {
                            docTextUpdater.onDocumentUpdated(currentDocText);
                        }
                        reparseSections();
                        renderAll();
                        if (sectionIdx < sections.size()) {
                            sendSingleSectionCleanBody(sectionIdx, sections.get(sectionIdx));
                        }
                    })
                    .show();
        } else {
            sendSingleSectionCleanBody(sectionIdx, sec);
        }
    }

    private void sendSingleSectionCleanBody(int sectionIdx, HisSection sec) {
        String cleanBody = sec.getCleanBody();
        if (cleanBody.trim().isEmpty()) {
            coordinator.toast("「" + sec.getTitle() + "」正文为空");
            return;
        }
        activeSingleBatchId = 0L;
        singleTypingIndex = sectionIdx;
        renderSectionList();
        coordinator.toast("正在向 HIS 录入「" + sec.getTitle() + "」纯正文");
        long batchId = coordinator.getBle().startSendText(cleanBody, coordinator);
        if (batchId <= 0L) {
            singleTypingIndex = -1;
            renderSectionList();
            return;
        }
        activeSingleBatchId = batchId;
    }

    // ==================== Mode B: Sequential 3s Switch-Delay Typing ====================

    private void requestStartSequential() {
        if (sections.isEmpty()) {
            coordinator.toast("文书正文为空");
            return;
        }
        if (!ensureBleConnected()) return;
        if (coordinator.getBle().isBusyTyping()) {
            coordinator.toast("硬件打字机正在打字中，请稍候");
            return;
        }

        if (YellowMarkEngine.hasPending(currentDocText)) {
            YellowMarkEngine.TypingGuardResult guard = YellowMarkEngine.checkBeforeTyping(currentDocText);
            StringBuilder msg = new StringBuilder();
            msg.append("全文检测到 ").append(guard.pendingCount).append(" 处未确认标黄待核内容：\n\n");
            for (int i = 0; i < guard.pendingSnippets.size(); i++) {
                msg.append(i + 1).append(". ").append(guard.pendingSnippets.get(i)).append("\n");
            }
            msg.append("\n为保障医疗安全，顺序连打前请先核对或确认全部标黄。");
            new AlertDialog.Builder(context)
                    .setTitle("开始顺序连打前核对")
                    .setMessage(msg.toString())
                    .setNegativeButton("先返回核对", (d, w) -> {
                        if (onRequestReturnToReview != null) {
                            dismiss();
                            onRequestReturnToReview.run();
                        }
                    })
                    .setPositiveButton("全部确认并开始连打", (d, w) -> {
                        currentDocText = YellowMarkEngine.confirmAll(currentDocText);
                        if (docTextUpdater != null) {
                            docTextUpdater.onDocumentUpdated(currentDocText);
                        }
                        reparseSections();
                        startSequentialRun();
                    })
                    .show();
        } else {
            startSequentialRun();
        }
    }

    private void startSequentialRun() {
        cancelTickTimer();
        activeSeqBatchId = 0L;
        activeSingleBatchId = 0L;
        singleTypingIndex = -1;
        sequentialActive = true;
        Snapshot snap = sequentialState.start(sections, selectedDelaySeconds);
        renderAll();
        if (snap.getPhase() == Phase.COUNTDOWN) {
            scheduleNextTick();
        }
    }

    private void dispatchCurrentSequentialSection(Snapshot snap) {
        HisSection cur = snap.getCurrentSection();
        if (cur == null) return;
        if (!coordinator.getBle().isConnected()) {
            cancelTickTimer();
            activeSeqBatchId = 0L;
            sequentialState.pause();
            renderAll();
            coordinator.toast("蓝牙打字机已断开，顺序连打已暂停，重连后可继续");
            return;
        }
        String cleanBody = cur.getCleanBody();
        if (cleanBody.trim().isEmpty()) {
            coordinator.toast("「" + cur.getTitle() + "」正文为空，已自动推进下一段");
            Snapshot next = sequentialState.onCurrentSectionTyped();
            renderAll();
            if (next.getPhase() == Phase.COUNTDOWN) {
                scheduleNextTick();
            }
            return;
        }
        if (pbSeqTyping != null) pbSeqTyping.setProgress(0);
        activeSeqBatchId = 0L;
        long batchId = coordinator.getBle().startSendText(cleanBody, coordinator);
        if (batchId <= 0L) {
            cancelTickTimer();
            sequentialState.pause();
            renderAll();
            coordinator.toast("蓝牙打字机已断开，顺序连打已暂停，重连后可继续");
            return;
        }
        activeSeqBatchId = batchId;
    }

    private void onPauseResumeClicked() {
        Phase phase = sequentialState.getPhase();
        if (phase == Phase.COUNTDOWN || phase == Phase.TYPING) {
            cancelTickTimer();
            activeSeqBatchId = 0L;
            if (phase == Phase.TYPING) {
                coordinator.getBle().sendStopCommand();
            }
            sequentialState.pause();
            renderAll();
        } else if (phase == Phase.PAUSED) {
            Snapshot snap = sequentialState.resume();
            renderAll();
            if (snap.getPhase() == Phase.COUNTDOWN) {
                scheduleNextTick();
            }
        }
    }

    private void onSkipClicked() {
        Phase phase = sequentialState.getPhase();
        cancelTickTimer();
        activeSeqBatchId = 0L;
        if (phase == Phase.TYPING) {
            coordinator.getBle().sendStopCommand();
        }
        Snapshot next = sequentialState.skipCurrent();
        renderAll();
        if (next.getPhase() == Phase.COUNTDOWN) {
            scheduleNextTick();
        }
    }

    private void onRetryClicked() {
        Phase phase = sequentialState.getPhase();
        cancelTickTimer();
        activeSeqBatchId = 0L;
        if (phase == Phase.TYPING) {
            coordinator.getBle().sendStopCommand();
        }
        Snapshot next = sequentialState.retryCurrent();
        renderAll();
        if (next.getPhase() == Phase.COUNTDOWN) {
            scheduleNextTick();
        }
    }

    private void onStopClicked() {
        Phase phase = sequentialState.getPhase();
        cancelTickTimer();
        activeSeqBatchId = 0L;
        if (phase == Phase.TYPING) {
            coordinator.getBle().sendStopCommand();
        }
        sequentialState.stop();
        renderAll();
        coordinator.toast("已停止 HIS 顺序连打");
    }

    private void scheduleNextTick() {
        cancelTickTimer();
        if (!dismissed && sequentialActive && sequentialState.getPhase() == Phase.COUNTDOWN) {
            uiHandler.postDelayed(countdownTickRunnable, 1000L);
        }
    }

    private void cancelTickTimer() {
        uiHandler.removeCallbacks(countdownTickRunnable);
    }

    private boolean ensureBleConnected() {
        if (!coordinator.getBle().isConnected()) {
            dismiss();
            coordinator.switchTab(AppCoordinator.TAB_SETTINGS);
            coordinator.toast("请先在设置中连接 medpulse～HID 蓝牙打字机");
            return false;
        }
        return true;
    }
}
