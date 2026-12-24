package com.bletyper.app.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.bletyper.app.AiMedicalClient;
import com.bletyper.app.PatientStore;
import com.bletyper.app.ai.DiarizedSegment;
import com.bletyper.app.ai.MedicalPromptBuilder;
import com.bletyper.app.model.YellowMarkEngine;

import java.util.ArrayList;
import java.util.List;

/**
 * Dedicated one-stop New Admission sub-flow.
 * Form inputs + embedded consultation recording + embedded lab/imaging HD OCR
 * + optional "顺带生成首次病程记录" checkbox (default unchecked = Admission Record only)
 * + completion confirmation page explaining yellow pending marks.
 */
public final class AdmissionModal {

    private final Context context;
    private final AppCoordinator coordinator;
    private final UiTheme theme;

    private Dialog dialog;
    private View formStage;
    private View doneStage;

    // Form fields
    private EditText etBed;
    private EditText etName;
    private EditText etAge;
    private EditText etAdmNo;
    private EditText etDiagnosis;
    private Spinner spGender;
    private Spinner spTemplate;
    private TextView tvVoiceSummary;
    private TextView tvOcrSummary;
    private CheckBox cbIncludeFirstCourse;
    private Button btnSubmit;

    // Completion screen views
    private TextView tvDoneTitle;
    private TextView tvDoneMeta;
    private TextView tvDoneYellowCount;

    private final List<DiarizedSegment> capturedSegments = new ArrayList<>();
    private final List<String> capturedOcrTexts = new ArrayList<>();
    private String createdPatientId = null;
    private boolean submitting = false;

    public AdmissionModal(Context context, AppCoordinator coordinator) {
        this.context = context;
        this.coordinator = coordinator;
        this.theme = coordinator.getUiTheme();
    }

    public void show() {
        dialog = new Dialog(context, android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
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

        TextView tvTitle = theme.makeSectionTitle("新入院一站式建档");
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topbar.addView(tvTitle);

        TextView btnClose = new TextView(context);
        btnClose.setText("关闭");
        btnClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnClose.setTypeface(Typeface.DEFAULT_BOLD);
        btnClose.setTextColor(UiTheme.COLOR_TEXT_SECONDARY);
        btnClose.setOnClickListener(v -> {
            if (!submitting && dialog != null && dialog.isShowing()) dialog.dismiss();
        });
        topbar.addView(btnClose);
        root.addView(topbar);
        root.addView(theme.makeDivider());

        formStage = buildFormStage();
        doneStage = buildDoneStage();
        doneStage.setVisibility(View.GONE);

        root.addView(formStage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(doneStage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private View buildFormStage() {
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);

        ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(16));
        sv.addView(col);

        // 1. Basic Patient Info Card
        LinearLayout infoCard = theme.makeCard();
        infoCard.addView(theme.makeSectionTitle("基础住院信息"));

        LinearLayout row1 = new LinearLayout(context);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1Lp.topMargin = theme.dp(8);
        row1.setLayoutParams(r1Lp);

        etBed = theme.makeInput("床号（如 18床）", "");
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bLp.rightMargin = theme.dp(8);
        etBed.setLayoutParams(bLp);

        etName = theme.makeInput("患者姓名", "");
        etName.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f));
        row1.addView(etBed);
        row1.addView(etName);
        infoCard.addView(row1);

        LinearLayout row2 = new LinearLayout(context);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = theme.dp(8);
        row2.setLayoutParams(r2Lp);

        spGender = new Spinner(context);
        spGender.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"男", "女"}));
        spGender.setBackground(theme.inputDrawable());
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.8f);
        gLp.rightMargin = theme.dp(8);
        spGender.setLayoutParams(gLp);

        etAge = theme.makeInput("年龄（如 52岁）", "");
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        aLp.rightMargin = theme.dp(8);
        etAge.setLayoutParams(aLp);

        etAdmNo = theme.makeInput("住院号", "");
        etAdmNo.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f));
        row2.addView(spGender);
        row2.addView(etAge);
        row2.addView(etAdmNo);
        infoCard.addView(row2);

        etDiagnosis = theme.makeInput("初步诊断（如 急性心肌炎 / 社区获得性肺炎）", "");
        infoCard.addView(etDiagnosis);

        TextView tplLbl = theme.makeMutedLabel("选用病历模板");
        tplLbl.setPadding(0, theme.dp(10), 0, theme.dp(4));
        infoCard.addView(tplLbl);

        spTemplate = new Spinner(context);
        List<PatientStore.CustomTemplate> tpls = coordinator.getStore().templates;
        String[] tplNames = new String[Math.max(1, tpls.size())];
        if (tpls.isEmpty()) {
            tplNames[0] = "入院记录";
        } else {
            for (int i = 0; i < tpls.size(); i++) {
                tplNames[i] = tpls.get(i).name + " · " + tpls.get(i).department;
            }
        }
        spTemplate.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, tplNames));
        spTemplate.setBackground(theme.inputDrawable());
        infoCard.addView(spTemplate);
        col.addView(infoCard);

        // 2. Embedded Consultation Recording Card
        LinearLayout recCard = theme.makeCard();
        LinearLayout recRow = new LinearLayout(context);
        recRow.setOrientation(LinearLayout.HORIZONTAL);
        recRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView ivMic = UiIcons.makeIconView(context, UiIcons.Icon.MIC, 20, theme.accentColor());
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(theme.dp(20), theme.dp(20));
        mLp.rightMargin = theme.dp(10);
        ivMic.setLayoutParams(mLp);
        recRow.addView(ivMic);

        LinearLayout recTextCol = new LinearLayout(context);
        recTextCol.setOrientation(LinearLayout.VERTICAL);
        recTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        recTextCol.addView(theme.makeSectionTitle("问诊录音"));
        tvVoiceSummary = theme.makeMutedLabel("点击进入专注录音页，自动转写并标注医患角色");
        tvVoiceSummary.setPadding(0, theme.dp(2), 0, 0);
        recTextCol.addView(tvVoiceSummary);
        recRow.addView(recTextCol);

        Button btnRec = theme.makeCompactButton("去录音", theme.accentSoftBg(), theme.accentColor());
        btnRec.setOnClickListener(v -> {
            String bedStr = etBed.getText().toString().trim();
            String nameStr = etName.getText().toString().trim();
            String label = (!bedStr.isEmpty() || !nameStr.isEmpty())
                    ? (bedStr + " " + nameStr + " · 新入院问诊") : "新入院问诊录音";
            coordinator.openRecorderModal(label.trim(), (segments, formattedText) -> {
                capturedSegments.addAll(segments);
                updateCapturedSummaries();
            });
        });
        recRow.addView(btnRec);
        recCard.addView(recRow);
        col.addView(recCard);

        // 3. Embedded Lab & Imaging Report OCR Card
        LinearLayout ocrCard = theme.makeCard();
        ocrCard.addView(theme.makeSectionTitle("检验报告单 / 影像报告单"));
        tvOcrSummary = theme.makeMutedLabel("尚未采集报告图片，支持高清拍照与相册识别");
        tvOcrSummary.setPadding(0, theme.dp(4), 0, theme.dp(10));
        ocrCard.addView(tvOcrSummary);

        LinearLayout ocrBtns = new LinearLayout(context);
        ocrBtns.setOrientation(LinearLayout.HORIZONTAL);

        Button btnLab = theme.makeCompactButton("拍检验单", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lLp.rightMargin = theme.dp(6);
        btnLab.setLayoutParams(lLp);
        btnLab.setOnClickListener(v -> coordinator.launchCameraOcr("数值检验单", makeOcrCb()));

        Button btnImg = theme.makeCompactButton("拍影像报告", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        iLp.rightMargin = theme.dp(6);
        btnImg.setLayoutParams(iLp);
        btnImg.setOnClickListener(v -> coordinator.launchCameraOcr("图文检查报告", makeOcrCb()));

        Button btnGal = theme.makeCompactButton("相册选图", UiTheme.COLOR_SURFACE, UiTheme.COLOR_TEXT_PRIMARY);
        btnGal.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnGal.setOnClickListener(v -> coordinator.launchGalleryOcr("数值检验单", makeOcrCb()));

        ocrBtns.addView(btnLab);
        ocrBtns.addView(btnImg);
        ocrBtns.addView(btnGal);
        ocrCard.addView(ocrBtns);
        col.addView(ocrCard);

        // 4. First Course Option
        LinearLayout optCard = theme.makeCard();
        cbIncludeFirstCourse = new CheckBox(context);
        cbIncludeFirstCourse.setText("顺带生成首次病程记录（默认仅生成入院记录）");
        cbIncludeFirstCourse.setChecked(false);
        cbIncludeFirstCourse.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        cbIncludeFirstCourse.setTextColor(UiTheme.COLOR_TEXT_PRIMARY);
        optCard.addView(cbIncludeFirstCourse);
        col.addView(optCard);

        outer.addView(sv);

        // Bottom submit bar
        LinearLayout foot = new LinearLayout(context);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setBackgroundColor(UiTheme.COLOR_CARD);
        foot.addView(theme.makeDivider());

        LinearLayout innerFoot = new LinearLayout(context);
        innerFoot.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));
        btnSubmit = theme.makePrimaryButton("建档并生成入院记录");
        btnSubmit.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        btnSubmit.setOnClickListener(v -> submitAdmission());
        innerFoot.addView(btnSubmit);
        foot.addView(innerFoot);

        outer.addView(foot);
        return outer;
    }

    private View buildDoneStage() {
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(theme.dp(20), theme.dp(40), theme.dp(20), theme.dp(24));

        LinearLayout iconCircle = new LinearLayout(context);
        iconCircle.setGravity(Gravity.CENTER);
        iconCircle.setBackground(theme.rounded(UiTheme.COLOR_GREEN_BG, 999));
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(theme.dp(56), theme.dp(56));
        icLp.bottomMargin = theme.dp(16);
        iconCircle.setLayoutParams(icLp);
        iconCircle.addView(UiIcons.makeIconView(context, UiIcons.Icon.CHECK, 28, UiTheme.COLOR_GREEN_TEXT),
                new LinearLayout.LayoutParams(theme.dp(28), theme.dp(28)));
        col.addView(iconCircle);

        tvDoneTitle = theme.makeSectionTitle("建档完成");
        tvDoneTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        col.addView(tvDoneTitle);

        tvDoneMeta = theme.makeSecondaryLabel("");
        tvDoneMeta.setGravity(Gravity.CENTER);
        tvDoneMeta.setPadding(0, theme.dp(6), 0, theme.dp(16));
        theme.applyTabularNums(tvDoneMeta);
        col.addView(tvDoneMeta);

        // Explanation callout for yellow pending marks
        LinearLayout callout = new LinearLayout(context);
        callout.setOrientation(LinearLayout.VERTICAL);
        callout.setBackground(theme.rounded(UiTheme.COLOR_AMBER_BG, UiTheme.RADIUS_CARD, UiTheme.COLOR_AMBER_BORDER, 1));
        callout.setPadding(theme.dp(16), theme.dp(14), theme.dp(16), theme.dp(14));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = theme.dp(24);
        callout.setLayoutParams(cLp);

        tvDoneYellowCount = new TextView(context);
        tvDoneYellowCount.setText("标黄待核说明");
        tvDoneYellowCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvDoneYellowCount.setTypeface(Typeface.DEFAULT_BOLD);
        tvDoneYellowCount.setTextColor(UiTheme.COLOR_AMBER_TEXT);
        theme.applyTabularNums(tvDoneYellowCount);
        callout.addView(tvDoneYellowCount);

        TextView tvRule = new TextView(context);
        tvRule.setText("标黄 = AI 按模板推断，核对后点一键确认转正常黑字");
        tvRule.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvRule.setTextColor(UiTheme.COLOR_AMBER_TEXT);
        tvRule.setPadding(0, theme.dp(6), 0, 0);
        callout.addView(tvRule);
        col.addView(callout);

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button btnNext = theme.makeSecondaryButton("继续登记下一位");
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nLp.rightMargin = theme.dp(10);
        btnNext.setLayoutParams(nLp);
        btnNext.setOnClickListener(v -> resetFormForNext());

        Button btnView = theme.makePrimaryButton("查看患者与文书");
        btnView.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnView.setOnClickListener(v -> {
            if (createdPatientId != null) {
                coordinator.setActivePatientById(createdPatientId);
            }
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
            coordinator.switchTab(AppCoordinator.TAB_DOC);
            coordinator.refreshAllTabs();
        });

        btnRow.addView(btnNext);
        btnRow.addView(btnView);
        col.addView(btnRow);
        return col;
    }

    private AppCoordinator.PhotoOcrCallback makeOcrCb() {
        return new AppCoordinator.PhotoOcrCallback() {
            @Override
            public void onOcrSuccess(String extractedText) {
                capturedOcrTexts.add(extractedText);
                updateCapturedSummaries();
                coordinator.toast("报告识别完成，已加入建档素材");
            }

            @Override
            public void onOcrError(String message) {
                coordinator.toast(message);
            }
        };
    }

    private void updateCapturedSummaries() {
        if (capturedSegments.isEmpty()) {
            tvVoiceSummary.setText("点击进入专注录音页，自动转写并标注医患角色");
        } else {
            String first = capturedSegments.get(0).text;
            if (first.length() > 30) first = first.substring(0, 30) + "...";
            tvVoiceSummary.setText("已采集 " + capturedSegments.size() + " 段对话：" + first);
        }

        if (capturedOcrTexts.isEmpty()) {
            tvOcrSummary.setText("尚未采集报告图片，支持高清拍照与相册识别");
        } else {
            tvOcrSummary.setText("已识别 " + capturedOcrTexts.size() + " 份检验/影像报告");
        }
    }

    private void submitAdmission() {
        if (submitting) return;
        String bed = etBed.getText().toString().trim();
        String name = etName.getText().toString().trim();
        if (bed.isEmpty()) bed = "新床";
        if (name.isEmpty()) {
            coordinator.toast("请填写患者姓名");
            return;
        }
        String sex = String.valueOf(spGender.getSelectedItem());
        String age = etAge.getText().toString().trim();
        String admNo = etAdmNo.getText().toString().trim();
        String diag = etDiagnosis.getText().toString().trim();
        if (diag.isEmpty()) diag = "待明确诊断";

        // Create and persist patient
        PatientStore.Patient p = new PatientStore.Patient();
        p.id = "p_" + System.currentTimeMillis();
        p.bed = bed;
        p.name = name;
        p.sex = sex;
        p.age = age;
        p.admNo = admNo;
        p.diag = diag;
        p.createdAtMs = System.currentTimeMillis();
        coordinator.getStore().patients.add(0, p);
        coordinator.getStore().save();
        createdPatientId = p.id;
        coordinator.setActivePatientById(p.id);

        // Sync captured materials into WorkSessionState
        coordinator.getSession().clearPatientDraft();
        coordinator.getSession().setActivePatientId(p.id);
        coordinator.getSession().addPendingTranscriptSegments(capturedSegments);
        for (String o : capturedOcrTexts) coordinator.getSession().addPendingOcrText(o);

        boolean includeFirstCourse = cbIncludeFirstCourse.isChecked();
        List<PatientStore.CustomTemplate> tpls = coordinator.getStore().templates;
        int tplIdx = Math.max(0, Math.min(spTemplate.getSelectedItemPosition(), Math.max(0, tpls.size() - 1)));
        PatientStore.CustomTemplate selectedTpl = tpls.isEmpty() ? null : tpls.get(tplIdx);
        String tplName = selectedTpl != null ? selectedTpl.name : "入院记录";
        String tplFormat = selectedTpl != null ? selectedTpl.content : "【主诉】\n【现病史】\n【既往史】\n【体格检查】\n【辅助检查】\n【初步诊断】\n【诊疗计划】";

        AppCoordinator.ApiConfig api = coordinator.getApiConfig();
        if (api.apiKey.trim().isEmpty()) {
            // No API key yet: create clean template draft with yellow markers and show completion page
            String fallbackDraft = buildLocalDraftWithYellowMarks(p, includeFirstCourse);
            saveGeneratedAdmissionDocs(p, tplName, fallbackDraft, includeFirstCourse);
            showCompletionPage(p, fallbackDraft, includeFirstCourse, true);
            return;
        }

        StringBuilder notes = new StringBuilder();
        notes.append("患者信息：").append(p.displayLabel());
        if (!p.admNo.isEmpty()) notes.append("，住院号：").append(p.admNo);
        notes.append("，初步诊断：").append(p.diag).append("\n");
        if (!capturedSegments.isEmpty()) {
            notes.append("\n【问诊录音转写】\n").append(DiarizedSegment.formatTranscript(capturedSegments)).append("\n");
        }
        if (!capturedOcrTexts.isEmpty()) {
            notes.append("\n【检验影像报告 OCR】\n");
            for (String s : capturedOcrTexts) notes.append("- ").append(s).append("\n");
        }

        MedicalPromptBuilder.GenerationMode mode = includeFirstCourse
                ? MedicalPromptBuilder.GenerationMode.ADMISSION_WITH_FIRST_COURSE
                : MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD;

        submitting = true;
        btnSubmit.setEnabled(false);
        btnSubmit.setText(includeFirstCourse ? "正在生成入院记录与首次病程..." : "正在生成入院记录...");

        AiMedicalClient.generateRecordStream(
                api.preset,
                api.baseUrl,
                api.chatModel,
                api.apiKey,
                tplName,
                tplFormat,
                mode,
                includeFirstCourse,
                notes.toString(),
                null,
                coordinator.getStore().getMaskPhoneAndId(),
                new AiMedicalClient.StreamCallback() {
                    @Override
                    public void onDelta(String chunk) {
                        // Streaming in progress
                    }

                    @Override
                    public void onComplete(String fullText) {
                        coordinator.runOnUi(() -> {
                            submitting = false;
                            btnSubmit.setEnabled(true);
                            btnSubmit.setText("建档并生成入院记录");
                            saveGeneratedAdmissionDocs(p, tplName, fullText, includeFirstCourse);
                            showCompletionPage(p, fullText, includeFirstCourse, false);
                        });
                    }

                    @Override
                    public void onError(String message) {
                        coordinator.runOnUi(() -> {
                            submitting = false;
                            btnSubmit.setEnabled(true);
                            btnSubmit.setText("建档并生成入院记录");
                            String fallback = buildLocalDraftWithYellowMarks(p, includeFirstCourse);
                            saveGeneratedAdmissionDocs(p, tplName, fallback, includeFirstCourse);
                            coordinator.toast("接口生成失败（" + message + "），已保留本地建档与草稿");
                            showCompletionPage(p, fallback, includeFirstCourse, true);
                        });
                    }
                });
    }

    private void saveGeneratedAdmissionDocs(PatientStore.Patient p, String tplName, String text, boolean includeFirstCourse) {
        long now = System.currentTimeMillis();
        String docTitle = includeFirstCourse ? (tplName + " + 首次病程") : tplName;
        PatientStore.DocRecord doc = new PatientStore.DocRecord(
                null, PatientStore.todayDateLabel(), PatientStore.nowTimeLabel(), docTitle, text, now, now);
        p.docs.add(0, doc);
        p.draftText = text;
        coordinator.getStore().save();
        coordinator.insertTextIntoDocBody(text, false);
        coordinator.refreshAllTabs();
    }

    private void showCompletionPage(PatientStore.Patient p, String generatedText,
                                    boolean includeFirstCourse, boolean isLocalDraft) {
        int pending = YellowMarkEngine.countPending(generatedText);
        tvDoneTitle.setText("建档完成");
        String docDesc = includeFirstCourse ? "入院记录 + 首次病程记录" : "入院记录";
        tvDoneMeta.setText(p.displayLabel() + " · 已生成「" + docDesc + "」"
                + (isLocalDraft ? "（本地模板草稿）" : ""));
        tvDoneYellowCount.setText("本次文书含 " + pending + " 处标黄待核内容");
        formStage.setVisibility(View.GONE);
        doneStage.setVisibility(View.VISIBLE);
    }

    private void resetFormForNext() {
        etBed.setText("");
        etName.setText("");
        etAge.setText("");
        etAdmNo.setText("");
        etDiagnosis.setText("");
        cbIncludeFirstCourse.setChecked(false);
        capturedSegments.clear();
        capturedOcrTexts.clear();
        createdPatientId = null;
        updateCapturedSummaries();
        doneStage.setVisibility(View.GONE);
        formStage.setVisibility(View.VISIBLE);
    }

    private String buildLocalDraftWithYellowMarks(PatientStore.Patient p, boolean includeFirstCourse) {
        StringBuilder sb = new StringBuilder();
        sb.append("【主诉】").append("{{待核:因").append(p.diag).append("入院，待补充具体病程时间}}\n");
        sb.append("【现病史】");
        if (!capturedSegments.isEmpty()) {
            sb.append(DiarizedSegment.formatTranscript(capturedSegments)).append("\n");
        } else {
            sb.append("{{待核:患者近期症状起病过程及院外诊治经过}}\n");
        }
        sb.append("【既往史】{{待核:否认高血压、糖尿病病史，否认药物及食物过敏史}}\n");
        sb.append("【体格检查】{{待核:T 36.5℃，P 78次/分，R 18次/分，BP 120/76mmHg，双肺呼吸音清，心律齐}}\n");
        sb.append("【辅助检查】");
        if (!capturedOcrTexts.isEmpty()) {
            for (String s : capturedOcrTexts) sb.append(s).append("；");
            sb.append("\n");
        } else {
            sb.append("{{待核:完善血常规、生化及心电图等检查}}\n");
        }
        sb.append("【初步诊断】").append(p.diag).append("\n");
        sb.append("【诊疗计划】{{待核:完善相关检查，予对症支持治疗并监测生命体征}}");
        if (includeFirstCourse) {
            sb.append("\n\n【首次病程记录】\n");
            sb.append("【病例特点】").append(p.displayLabel()).append("，初步诊断").append(p.diag).append("。\n");
            sb.append("【拟诊讨论】{{待核:结合主诉及查体拟诊").append(p.diag).append("，待辅助检查回报进一步明确}}");
        }
        return sb.toString();
    }
}
