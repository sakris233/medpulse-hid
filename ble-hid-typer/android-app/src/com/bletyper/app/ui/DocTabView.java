package com.bletyper.app.ui;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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
    private LinearLayout timelineContainer;
    private LinearLayout courseChipRow;

    private LinearLayout diarizedListBox;
    private LinearLayout ocrListBox;
    private LinearLayout ocrTypeRow;
    private LinearLayout genModeRow;
    private TextView tvActiveTemplate;
    private EditText etNotes;
    private Button btnGenerate;

    private TextView tvPendingCountBadge;
    private Button btnConfirmAll;
    private TextView tabReviewMode;
    private TextView tabSourceMode;
    private TextView tvReviewBody;
    private EditText etSourceBody;

    // Sticky bottom ESP32 send bar
    private TextView tvSendMeta;
    private TextView tvDelayToggle;
    private TextView tvByteCounter;
    private ProgressBar progressBar;
    private Button btnSendEsp32;

    private String activeOcrType = "数值检验单";
    private String activeGenMode = "要点成文";
    private boolean reviewMode = true;
    private boolean delay3sEnabled = true;
    private boolean aiBusy = false;
    private boolean syncingText = false;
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

    public void onActivePatientChanged(PatientStore.Patient p) {
        editingDocId = null;
        String nextText = (p != null && p.draftText != null) ? p.draftText : "";
        if (nextText.isEmpty() && p != null && p.docs != null && !p.docs.isEmpty()) {
            PatientStore.DocRecord latest = p.docs.get(0);
            if (latest != null && YellowMarkEngine.hasPending(latest.text)) {
                editingDocId = latest.id;
                nextText = latest.text;
            }
        }
        syncingText = true;
        if (etSourceBody != null) {
            etSourceBody.setText(nextText);
        }
        syncingText = false;
        coordinator.getSession().setDraftTextClean(nextText);
        reviewMode = YellowMarkEngine.hasPending(nextText) || reviewMode;
        renderYellowReview();
        updateEditorModeUi();
        updateByteCounter();
    }

    public void flushActiveBodyToPatient(PatientStore.Patient p) {
        if (p == null || etSourceBody == null) return;
        String cur = etSourceBody.getText().toString();
        if (editingDocId != null) {
            for (PatientStore.DocRecord d : p.docs) {
                if (editingDocId.equals(d.id)) {
                    d.text = cur;
                    d.updatedAtMs = System.currentTimeMillis();
                    d.pendingYellowCount = YellowMarkEngine.countPending(cur);
                    p.draftText = "";
                    return;
                }
            }
        }
        p.draftText = cur;
    }

    public void setBodyText(String text) {
        setBodyText(text, false);
    }

    public void setBodyText(String text, boolean persistImmediately) {
        String safe = text != null ? text : "";
        syncingText = true;
        etSourceBody.setText(safe);
        syncingText = false;
        coordinator.getSession().setDraftText(safe);
        saveBodyToActivePatient(safe, persistImmediately);
        renderYellowReview();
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
        editingDocId = doc.id;
        String docText = doc.text != null ? doc.text : "";
        syncingText = true;
        etSourceBody.setText(docText);
        syncingText = false;
        coordinator.getSession().setDraftTextClean(docText);
        reviewMode = YellowMarkEngine.hasPending(docText);
        renderYellowReview();
        updateByteCounter();
        updateEditorModeUi();
    }

    public void switchToReviewMode() {
        reviewMode = true;
        updateEditorModeUi();
    }

    public void setCountdownLabel(String label) {
        this.countdownLabel = label;
        refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
    }

    public void selectCourseDocType(String docType) {
        for (PatientStore.CustomTemplate t : coordinator.getStore().templates) {
            if (t.name.equals(docType) || t.name.contains(docType)) {
                coordinator.setActiveTemplateById(t.id);
                break;
            }
        }
        editingDocId = null;
        coordinator.getSession().setGenerationMode(
                "入院记录".equals(docType)
                        ? MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD
                        : MedicalPromptBuilder.GenerationMode.COURSE_CONTINUATION);
        refresh();
        coordinator.toast("已切换为「" + docType + "」续写，将自动带入历史病历上下文");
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

        // 3. Yellow Pending Verification & Document Body Card
        col.addView(buildYellowReviewCard());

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

        // Document Timeline
        TextView lblTimeline = theme.makeMutedLabel("已归档文书时间轴");
        lblTimeline.setPadding(0, theme.dp(12), 0, theme.dp(6));
        card.addView(lblTimeline);

        timelineContainer = new LinearLayout(context);
        timelineContainer.setOrientation(LinearLayout.VERTICAL);
        card.addView(timelineContainer);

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

        // Two equal-width capture tiles: Focus Recorder & HD Photo/Gallery OCR
        LinearLayout actionRow = new LinearLayout(context);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.topMargin = theme.dp(12);
        actionRow.setLayoutParams(arLp);

        LinearLayout recBtn = makeMaterialActionTile(UiIcons.Icon.MIC, "问诊录音", "16kHz 本机转写");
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

        LinearLayout ocrBtn = makeMaterialActionTile(UiIcons.Icon.CAMERA, "高清拍报告", "原图 EXIF OCR");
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

        return card;
    }

    private LinearLayout makeMaterialActionTile(UiIcons.Icon icon, String title, String sub) {
        LinearLayout tile = new LinearLayout(context);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
        tile.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));

        ImageView iv = UiIcons.makeIconView(context, icon, 18, UiTheme.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(theme.dp(18), theme.dp(18));
        iLp.rightMargin = theme.dp(10);
        iv.setLayoutParams(iLp);
        tile.addView(iv);

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(context);
        t1.setText(title);
        t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        t1.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        col.addView(t1);

        TextView t2 = theme.makeMutedLabel(sub);
        t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        col.addView(t2);
        tile.addView(col);
        return tile;
    }

    private LinearLayout buildYellowReviewCard() {
        LinearLayout card = theme.makeCard();

        // Top row: Title + Pending Count + Confirm All button
        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = theme.makeSectionTitle("文书校对与编辑");
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.rightMargin = theme.dp(8);
        title.setLayoutParams(tLp);
        head.addView(title);

        tvPendingCountBadge = theme.makeBadge("0 处待核", UiTheme.COLOR_GREEN_BG, UiTheme.COLOR_GREEN_TEXT);
        head.addView(tvPendingCountBadge);

        View spacer = new View(context);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        head.addView(spacer);

        btnConfirmAll = theme.makeCompactButton("一键确认全部", UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT);
        btnConfirmAll.setOnClickListener(v -> {
            String cur = getCurrentBodyText();
            if (!YellowMarkEngine.hasPending(cur)) {
                coordinator.toast("当前文书没有待核标黄项");
                return;
            }
            setBodyText(YellowMarkEngine.confirmAll(cur), true);
            coordinator.refreshAllTabs();
            coordinator.toast("已确认全部标黄待核内容");
        });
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

        // Review TextView (Spannable + ClickableSpan)
        tvReviewBody = new TextView(context);
        tvReviewBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvReviewBody.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tvReviewBody.setLineSpacing(theme.dp(5), 1.0f);
        tvReviewBody.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
        tvReviewBody.setPadding(theme.dp(12), theme.dp(12), theme.dp(12), theme.dp(12));
        tvReviewBody.setMinLines(7);
        tvReviewBody.setMovementMethod(LinkMovementMethod.getInstance());
        tvReviewBody.setHighlightColor(Color.TRANSPARENT);
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = theme.dp(10);
        tvReviewBody.setLayoutParams(rbLp);
        card.addView(tvReviewBody);

        // Source EditText
        etSourceBody = theme.makeMultilineInput("在此编辑病历正文，或点击上方生成文书", "", 7);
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
        addToolLink(toolsRow, "分段发送", UiTheme.COLOR_TEXT_PRIMARY, this::showSplitSectionDialog);
        addToolLink(toolsRow, "归档文书", theme.accentColor(), this::archiveCurrentDocument);
        addToolLink(toolsRow, "粘贴", UiTheme.COLOR_TEXT_SECONDARY, this::pasteFromClipboard);
        addToolLink(toolsRow, "清空", UiTheme.COLOR_RED_TEXT, () -> {
            editingDocId = null;
            setBodyText("");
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
        inner.setPadding(theme.dp(16), theme.dp(10), theme.dp(16), theme.dp(10));

        LinearLayout metaRow = new LinearLayout(context);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);

        tvSendMeta = theme.makeMutedLabel("GBK 中文 · 标准速度");
        tvSendMeta.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        metaRow.addView(tvSendMeta);

        tvDelayToggle = new TextView(context);
        tvDelayToggle.setText("3秒倒计时: 开");
        tvDelayToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvDelayToggle.setTypeface(Typeface.DEFAULT_BOLD);
        tvDelayToggle.setPadding(theme.dp(8), theme.dp(2), theme.dp(10), theme.dp(2));
        theme.applyTabularNums(tvDelayToggle);
        tvDelayToggle.setOnClickListener(v -> {
            delay3sEnabled = !delay3sEnabled;
            updateDelayToggleStyle();
        });
        metaRow.addView(tvDelayToggle);

        tvByteCounter = theme.makeMutedLabel("0 / 32768 B");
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

        btnSendEsp32 = theme.makePrimaryButton("发送到电脑打字");
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = theme.dp(8);
        btnSendEsp32.setLayoutParams(bLp);
        btnSendEsp32.setOnClickListener(v -> onSendButtonClicked());
        inner.addView(btnSendEsp32);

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

        PatientStore.CustomTemplate tpl = coordinator.getActiveTemplate();
        if (tpl != null) {
            tvActiveTemplate.setText(tpl.name + " ▾");
            if (!aiBusy) {
                btnGenerate.setText("生成《" + tpl.name + "》");
            }
        }
        btnGenerate.setBackground(theme.rounded(theme.accentColor(), UiTheme.RADIUS_BUTTON));

        refreshCourseChips();
        refreshTimeline();
        refreshOcrTypes();
        refreshGenModes();
        refreshMaterials();
        renderYellowReview();
        updateEditorModeUi();
        updateDelayToggleStyle();
        updateByteCounter();
        refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
    }

    private void refreshCourseChips() {
        PatientStore.CustomTemplate active = coordinator.getActiveTemplate();
        String activeName = active != null ? active.name : "";
        for (int i = 0; i < courseChipRow.getChildCount(); i++) {
            TextView chip = (TextView) courseChipRow.getChildAt(i);
            String tag = String.valueOf(chip.getTag());
            theme.styleFilterPill(chip, tag.equals(activeName));
        }
    }

    private void refreshTimeline() {
        timelineContainer.removeAllViews();
        PatientStore.Patient p = coordinator.getActivePatient();
        if (p == null || p.docs.isEmpty()) {
            timelineContainer.addView(theme.makeMutedLabel("暂无已归档文书，生成后点击下方「归档文书」保存"));
            return;
        }
        int limit = Math.min(p.docs.size(), 6);
        for (int i = 0; i < limit; i++) {
            final PatientStore.DocRecord doc = p.docs.get(i);
            int pending = YellowMarkEngine.countPending(doc.text);
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackground(theme.subtleSurfaceDrawable(UiTheme.RADIUS_CONTROL));
            row.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = theme.dp(8);
            row.setLayoutParams(lp);

            LinearLayout top = new LinearLayout(context);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            TextView t1 = new TextView(context);
            t1.setText(doc.type + "  " + doc.date + " " + doc.time);
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            t1.setTypeface(Typeface.DEFAULT_BOLD);
            t1.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
            theme.applyTabularNums(t1);
            t1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(t1);

            if (pending > 0) {
                top.addView(theme.makeBadge(pending + " 处待核", UiTheme.COLOR_AMBER_BG, UiTheme.COLOR_AMBER_TEXT));
            }
            row.addView(top);

            String snippet = doc.text.replace("\n", " ");
            if (snippet.length() > 64) snippet = snippet.substring(0, 64) + "...";
            TextView t2 = theme.makeMutedLabel(snippet);
            t2.setPadding(0, theme.dp(4), 0, 0);
            row.addView(t2);

            row.setOnClickListener(v -> showDocDetailDialog(doc));
            timelineContainer.addView(row);
        }
    }

    private void showDocDetailDialog(PatientStore.DocRecord doc) {
        ScrollView sv = new ScrollView(context);
        TextView tv = new TextView(context);
        tv.setText(doc.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        tv.setPadding(theme.dp(18), theme.dp(12), theme.dp(18), theme.dp(12));
        tv.setTextIsSelectable(true);
        sv.addView(tv);

        new AlertDialog.Builder(context)
                .setTitle(doc.type + " · " + doc.date + " " + doc.time)
                .setView(sv)
                .setNeutralButton("删除", (d, w) -> {
                    PatientStore.Patient p = coordinator.getActivePatient();
                    if (p != null) {
                        p.docs.remove(doc);
                        coordinator.getStore().save();
                        coordinator.refreshAllTabs();
                        coordinator.toast("已删除文书");
                    }
                })
                .setNegativeButton("关闭", null)
                .setPositiveButton("载入校对/打字", (d, w) -> {
                    loadArchivedDoc(doc);
                    coordinator.toast("已载入原记录，修改后归档可覆盖或另存");
                })
                .show();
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

    private void updateEditorModeUi() {
        tabReviewMode.setBackground(reviewMode ? theme.rounded(UiTheme.COLOR_CARD, 8) : null);
        tabReviewMode.setTextColor(reviewMode ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
        tabReviewMode.setTypeface(reviewMode ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

        tabSourceMode.setBackground(!reviewMode ? theme.rounded(UiTheme.COLOR_CARD, 8) : null);
        tabSourceMode.setTextColor(!reviewMode ? theme.accentColor() : UiTheme.COLOR_TEXT_SECONDARY);
        tabSourceMode.setTypeface(!reviewMode ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

        tvReviewBody.setVisibility(reviewMode ? View.VISIBLE : View.GONE);
        etSourceBody.setVisibility(reviewMode ? View.GONE : View.VISIBLE);
    }

    private void updateDelayToggleStyle() {
        tvDelayToggle.setText(delay3sEnabled ? "3秒倒计时: 开" : "3秒倒计时: 关");
        tvDelayToggle.setTextColor(delay3sEnabled ? theme.accentColor() : UiTheme.COLOR_TEXT_MUTED);
    }

    private void updateByteCounter() {
        int bytes = getCurrentBodyText().getBytes(StandardCharsets.UTF_8).length;
        tvByteCounter.setText(bytes + " / 32768 B");
        tvSendMeta.setText("GBK 中文 · " + coordinator.getBle().getSpeedLabel() + "速度");
    }

    public void refreshBleSnapshot(BleSessionManager.SessionSnapshot snapshot) {
        if (btnSendEsp32 == null) return;
        updateByteCounter();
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
                    coordinator.setActiveTemplateById(list.get(which).id);
                    refresh();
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
        if (p == null || tpl == null) return;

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

        String historyContext = coordinator.getStore().buildHistoryContext(p, tpl.name);
        MedicalPromptBuilder.GenerationMode mode = MedicalPromptBuilder.GenerationMode.fromLegacy(activeGenMode, tpl.name);
        boolean maskEnabled = coordinator.getStore().getMaskPhoneAndId();

        aiBusy = true;
        btnGenerate.setEnabled(false);
        btnGenerate.setText("正在流式生成《" + tpl.name + "》...");
        if (!"润色纠错".equals(activeGenMode)) {
            editingDocId = null;
        }
        setBodyText("", false);

        AiMedicalClient.generateRecordStream(
                api.preset,
                api.baseUrl,
                api.chatModel,
                api.apiKey,
                tpl.name,
                tpl.content,
                mode,
                false,
                combined.toString(),
                historyContext,
                maskEnabled,
                new AiMedicalClient.StreamCallback() {
                    @Override
                    public void onDelta(String chunk) {
                        coordinator.runOnUi(() -> {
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
                            setBodyText(fullText, true);
                            reviewMode = true;
                            updateEditorModeUi();
                            refresh();
                            coordinator.toast("文书生成完成，标黄项可单点确认");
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

    private void onSendButtonClicked() {
        if (coordinator.getBle().isBusyTyping() || countdownLabel != null) {
            coordinator.getBle().sendStopCommand();
            countdownLabel = null;
            refreshBleSnapshot(coordinator.getBleSession().getSnapshot());
            coordinator.toast("已停止发送");
            return;
        }
        String text = getCurrentBodyText();
        coordinator.sendTextWithYellowGuard(text, false, () -> {
            setBodyText(YellowMarkEngine.confirmAll(text), true);
            coordinator.refreshAllTabs();
        });
    }

    private void showSplitSectionDialog() {
        String fullText = getCurrentBodyText();
        if (fullText.trim().isEmpty()) {
            coordinator.toast("文书正文为空");
            return;
        }
        String[] splitParts = fullText.split("(?=【[^】]+】)");
        List<String> rawParts = new ArrayList<>();
        List<Integer> rawPartIndices = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        List<String> bodies = new ArrayList<>();
        for (int i = 0; i < splitParts.length; i++) {
            String raw = splitParts[i];
            rawParts.add(raw);
            String p = raw.trim();
            if (p.isEmpty()) continue;
            rawPartIndices.add(i);
            if (p.startsWith("【") && p.indexOf('】') > 1) {
                int end = p.indexOf('】');
                titles.add(p.substring(0, end + 1));
                bodies.add(p.substring(end + 1).trim());
            } else {
                titles.add("段落 " + (titles.size() + 1));
                bodies.add(p);
            }
        }
        String[] display = new String[titles.size()];
        for (int i = 0; i < titles.size(); i++) {
            String b = bodies.get(i);
            int pending = YellowMarkEngine.countPending(b);
            String mark = pending > 0 ? (" [" + pending + "处待核] ") : " ";
            display[i] = titles.get(i) + mark + (b.length() > 26 ? b.substring(0, 26) + "..." : b);
        }
        new AlertDialog.Builder(context)
                .setTitle("按标题分段发送至电脑")
                .setItems(display, (d, which) -> {
                    final int targetRawIdx = rawPartIndices.get(which);
                    coordinator.sendTextWithYellowGuard(bodies.get(which), true, () -> {
                        StringBuilder rebuilt = new StringBuilder(fullText.length());
                        for (int k = 0; k < rawParts.size(); k++) {
                            if (k == targetRawIdx) {
                                rebuilt.append(YellowMarkEngine.confirmAll(rawParts.get(k)));
                            } else {
                                rebuilt.append(rawParts.get(k));
                            }
                        }
                        setBodyText(rebuilt.toString(), true);
                        coordinator.refreshAllTabs();
                    });
                })
                .setNegativeButton("关闭", null)
                .show();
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
                                p.draftText = "";
                                coordinator.getStore().save();
                                coordinator.refreshAllTabs();
                                coordinator.toast("已覆盖更新原记录");
                            })
                            .show();
                    return;
                }
            }
        }
        saveNewDoc(p, txt);
    }

    private void saveNewDoc(PatientStore.Patient p, String txt) {
        PatientStore.CustomTemplate tpl = coordinator.getActiveTemplate();
        String typeName = tpl != null ? tpl.name : "病程记录";
        long now = System.currentTimeMillis();
        PatientStore.DocRecord rec = new PatientStore.DocRecord(
                null, PatientStore.todayDateLabel(), PatientStore.nowTimeLabel(), typeName, txt, now, now);
        p.docs.add(0, rec);
        p.draftText = "";
        editingDocId = rec.id;
        coordinator.getStore().save();
        coordinator.refreshAllTabs();
        coordinator.toast("已归档至 " + p.bed + " " + p.name);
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
            boolean updatedDoc = false;
            if (editingDocId != null) {
                for (PatientStore.DocRecord d : p.docs) {
                    if (editingDocId.equals(d.id)) {
                        d.text = text;
                        d.updatedAtMs = System.currentTimeMillis();
                        d.pendingYellowCount = YellowMarkEngine.countPending(text);
                        p.draftText = "";
                        updatedDoc = true;
                        break;
                    }
                }
            }
            if (!updatedDoc) {
                p.draftText = text;
            }
        }
        if (persistImmediately) {
            coordinator.getStore().save();
        }
    }

    private void showPatientSwitcherDialog() {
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
}
