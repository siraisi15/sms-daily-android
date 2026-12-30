package org.fossify.messages.daily;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Settings are bound to the private "assistant" preferences and a separate keystore-backed vault. */
public final class AssistantSettingsActivity extends Activity {
    private AssistantPrefs config;
    private SecretVault vault;
    private UsageStore usageStore;
    private final ModelGateway gateway = new ModelGateway();
    private Palette p;
    private LinearLayout page;
    private int surface, ink, muted, line;

    private TextView providerValue, modelValue, addressValue, keyValue, testButton, testStatus;
    private TextView privacyNote;
    private TextView usageAmount, usageStats, usageBudgetLine, usageSourceLine;
    private FrameLayout usageTrack;
    private View usageFill;
    private double usageFraction;

    private ExecutorService worker;
    private int connectionGeneration;
    private boolean testing;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        config = new AssistantPrefs(this);
        vault = new SecretVault(this);
        usageStore = new UsageStore(this);
        worker = Executors.newSingleThreadExecutor();
        p = new Skin(this).palette();
        surface = p.dark ? Palette.mix(p.surface, p.background, .45) : p.surface;
        ink = Palette.text(surface);
        muted = Palette.muted(surface);
        line = Palette.mix(surface, ink, .20);

        Window window = getWindow();
        Skin.bars(window, p);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        LinearLayout root = column();
        root.setFocusableInTouchMode(true);
        root.setBackgroundColor(p.background);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
        } else {
            root.setFitsSystemWindows(true);
        }
        toolbar(root);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        page = column();
        page.setPadding(dp(16), 0, dp(16), dp(24));
        scroll.addView(page);
        model();
        prompt();
        privacy();
        usage();
        refreshModelSection();
        updatePrivacyNote();
        refreshUsage();
        root.requestFocus();
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        if (usageAmount != null) refreshUsage();
    }

    @Override protected void onDestroy() {
        connectionGeneration++;
        worker.shutdownNow();
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private <T extends View> T add(LinearLayout parent, T child, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(gap);
        parent.addView(child, lp);
        return child;
    }

    private LinearLayout row(LinearLayout parent, int height) {
        LinearLayout row = add(parent, new LinearLayout(this), 0);
        row.setMinimumHeight(dp(height));
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private TextView text(String label, int size, int color, boolean medium) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setIncludeFontPadding(false);
        if (medium) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, p.dark
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
    }

    private void accentPositive(AlertDialog dialog) {
        if (dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(p.accent);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void clickable(View view, Runnable callback) {
        view.setFocusable(true);
        view.setOnClickListener(v -> callback.run());
        view.setForeground(new RippleDrawable(ColorStateList.valueOf(0x20888888),
                null, Skin.box(Color.WHITE, dp(12))));
    }

    private void toolbar(LinearLayout root) {
        LinearLayout bar = row(root, 48);
        bar.setPadding(dp(6), 0, dp(6), 0);
        Glyph back = new Glyph(this, Glyph.BACK, p.ink, 23);
        back.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        back.setContentDescription("返回");
        back.setFocusable(true);
        back.setOnClickListener(v -> finish());
        bar.addView(back, dp(48), dp(48));
        TextView title = text("AI 模型设置", 22, p.ink, true);
        title.setGravity(Gravity.CENTER);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(new View(this), dp(48), 1);
    }

    private TextView section(String title) {
        TextView heading = add(page, text(title, 16, p.accent, true),
                page.getChildCount() == 0 ? 2 : 11);
        heading.setPadding(dp(5), 0, 0, 0);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        return heading;
    }

    private GradientDrawable border(int color, int outline) {
        GradientDrawable box = Skin.box(color, dp(12));
        box.setStroke(Math.max(1, dp(1) / 2), outline);
        return box;
    }

    private LinearLayout card() {
        LinearLayout card = add(page, column(), 7);
        card.setBackground(border(surface, line));
        card.setPadding(dp(15), 0, dp(15), 0);
        return card;
    }

    private void divider(LinearLayout parent) {
        View rule = new View(this);
        rule.setBackgroundColor(line);
        parent.addView(rule, -1, 1);
    }

    private TextView choiceRow(LinearLayout card, String label, Runnable click) {
        LinearLayout item = row(card, 36);
        item.addView(text(label, 15, ink, true), -2, -2);
        TextView detail = text("", 15, ink, false);
        detail.setPadding(dp(8), 0, dp(5), 0);
        detail.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        item.addView(detail, new LinearLayout.LayoutParams(0, -2, 1));
        Glyph next = new Glyph(this, Glyph.BACK, muted, 16);
        next.setRotation(180);
        item.addView(next, dp(14), dp(24));
        clickable(item, click);
        divider(card);
        return detail;
    }

    private void model() {
        section("模型服务");
        LinearLayout service = card();
        providerValue = choiceRow(service, "服务商", this::chooseProvider);
        modelValue = choiceRow(service, "模型", this::chooseModel);

        LinearLayout address = add(service, column(), 0);
        address.setPadding(0, dp(5), 0, dp(5));
        add(address, text("API 地址", 15, ink, true), 0);
        addressValue = text("", 14, muted, false);
        addressValue.setPadding(0, dp(3), 0, 0);
        address.addView(addressValue, -1, -2);
        clickable(address, this::editAddress);
        divider(service);

        LinearLayout key = row(service, 36);
        key.addView(text("API Key", 15, ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        keyValue = text("", 14, muted, false);
        key.addView(keyValue, -2, -2);
        clickable(key, this::editKey);
        divider(service);

        testButton = add(service, text("测试连接", 16, Palette.text(p.accent), true), 9);
        testButton.setGravity(Gravity.CENTER);
        testButton.setMinimumHeight(dp(36));
        testButton.setBackground(Skin.box(p.accent, dp(18)));
        testButton.setFocusable(true);
        testButton.setOnClickListener(v -> testConnection());
        service.setPadding(dp(15), 0, dp(15), dp(11));

        testStatus = add(service, text("", 13, muted, false), 6);
        testStatus.setGravity(Gravity.CENTER);
        testStatus.setVisibility(View.GONE);
    }

    private void refreshModelSection() {
        ModelCatalog.Provider provider = config.provider();
        String model = config.model();
        providerValue.setText(provider.label);
        modelValue.setText(ModelCatalog.model(provider, model) == null ? model + "（未核验）" : model);
        try {
            addressValue.setText(Endpoint.normalize(config.baseUrl()));
        } catch (IllegalArgumentException bad) {
            addressValue.setText(config.baseUrl() + "（无效）");
        }
        boolean hasKey;
        try {
            hasKey = vault.hasKey(provider.id, config.baseUrl());
        } catch (RuntimeException bad) {
            hasKey = false;
        }
        keyValue.setText(hasKey ? "已保存 · ••••••••" : "未设置");
        testButton.setEnabled(!testing);
        testButton.setAlpha(testing ? .6f : 1f);
        testButton.setText(testing ? "正在测试…" : "测试连接");
        // Provider/model switches change the "new request rate" source shown on the usage card.
        if (usageAmount != null) refreshUsage();
    }

    private void invalidateConnectionState() {
        connectionGeneration++;
        testing = false;
        if (testStatus != null) {
            testStatus.setText("");
            testStatus.setVisibility(View.GONE);
            testStatus.setTextColor(muted);
        }
        if (testButton != null) {
            testButton.setEnabled(true);
            testButton.setAlpha(1f);
            testButton.setText("测试连接");
        }
    }

    private void chooseProvider() {
        List<ModelCatalog.Provider> providers = ModelCatalog.providers();
        String[] labels = new String[providers.size()];
        int selected = 0;
        for (int i = 0; i < providers.size(); i++) {
            labels[i] = providers.get(i).label;
            if (providers.get(i).id.equals(config.provider().id)) selected = i;
        }
        AlertDialog dialog = dialog().setTitle("服务商").setSingleChoiceItems(labels, selected, null)
                .setNegativeButton("取消", null).create();
        dialog.show();
        dialog.getListView().setOnItemClickListener((parent, view, position, id) -> {
            dialog.dismiss();
            ModelCatalog.Provider chosen = providers.get(position);
            if (chosen.id.equals(config.provider().id)) return;
            try {
                config.selectProvider(chosen);
            } catch (RuntimeException bad) {
                toast("无法保存服务商，请重试");
                return;
            }
            // A credential belongs to one provider/address pair. Never carry it to another provider.
            vault.clearKey();
            invalidateConnectionState();
            refreshModelSection();
            toast("已切换服务商并清除原密钥，请重新填写 API Key");
        });
    }

    private void chooseModel() {
        final ModelCatalog.Provider provider = config.provider();
        List<ModelCatalog.Model> models = provider.models;
        String[] labels = new String[models.size()];
        int selected = -1;
        for (int i = 0; i < models.size(); i++) {
            labels[i] = models.get(i).id;
            if (models.get(i).id.equals(config.model())) selected = i;
        }
        AlertDialog dialog = dialog()
                .setTitle("模型 ID · 官方文档 " + ModelCatalog.CHECKED_ON + " 已核验")
                .setSingleChoiceItems(labels, selected, null)
                .setNegativeButton("取消", null).create();
        dialog.show();
        dialog.getListView().setOnItemClickListener((parent, view, position, id) -> {
            dialog.dismiss();
            try {
                config.selectModel(models.get(position).id);
            } catch (IllegalArgumentException bad) {
                toast("该模型 ID 未通过核验");
                return;
            }
            invalidateConnectionState();
            refreshModelSection();
        });
    }

    private EditText dialogField(String value, int inputType) {
        EditText field = new EditText(this);
        field.setText(value);
        // setSingleLine() after setInputType() can drop the password variation on some Android versions.
        field.setInputType(inputType);
        field.setMaxLines(1);
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setTextColor(p.ink);
        field.setHintTextColor(muted);
        field.setTextSize(15);
        return field;
    }

    private void editAddress() {
        String current;
        try {
            current = Endpoint.normalize(config.baseUrl());
        } catch (IllegalArgumentException bad) {
            current = config.baseUrl();
        }
        EditText field = dialogField(current,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setHint("https://api.example.com/v1");
        AlertDialog dialog = dialog().setTitle("API 地址（HTTPS 基地址）")
                .setView(field).setPositiveButton("保存", null).setNegativeButton("取消", null).create();
        dialog.show();
        accentPositive(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            final String next;
            try {
                next = Endpoint.normalize(field.getText().toString());
            } catch (IllegalArgumentException bad) {
                field.setError(bad.getMessage());
                return;
            }
            String previous = null;
            try {
                previous = Endpoint.normalize(config.baseUrl());
            } catch (IllegalArgumentException ignored) {}
            boolean changed = !next.equals(previous);
            if (changed) {
                config.setApiUrl(next);
                // Requirement: switching the service address must not automatically reuse the old key.
                vault.clearKey();
            }
            dialog.dismiss();
            invalidateConnectionState();
            refreshModelSection();
            if (changed) toast("地址已更新，原密钥已清除，请重新填写 API Key");
        });
    }

    private void editKey() {
        LinearLayout box = column();
        box.setPadding(dp(20), dp(6), dp(20), 0);
        EditText field = dialogField("", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setTransformationMethod(PasswordTransformationMethod.getInstance());
        field.setHint("输入新的 API Key");
        box.addView(field, -1, -2);
        TextView note = text("已保存的密钥不会回显。切换地址或服务商会清除原密钥。", 12, muted, false);
        note.setPadding(0, dp(8), 0, 0);
        box.addView(note, -1, -2);

        boolean hadKey;
        try {
            hadKey = vault.hasKey(config.provider().id, config.baseUrl());
        } catch (RuntimeException bad) {
            hadKey = false;
        }
        AlertDialog.Builder builder = dialog().setTitle("API Key").setView(box)
                .setPositiveButton("保存", null).setNegativeButton("取消", null);
        if (hadKey) builder.setNeutralButton("清除密钥", null);
        AlertDialog dialog = builder.create();
        dialog.show();
        accentPositive(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String entered = field.getText().toString().trim();
            if (!SecretPolicy.acceptableKey(entered)) {
                field.setError("请输入 8–512 位可见 ASCII 字符，不能包含空白");
                return;
            }
            if (vault.saveKey(config.provider().id, config.baseUrl(), entered)) {
                field.setText("");
                dialog.dismiss();
                invalidateConnectionState();
                refreshModelSection();
                toast("API Key 已安全保存");
            } else {
                field.setError("密钥存储暂时不可用，请重试");
            }
        });
        if (hadKey) {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                vault.clearKey();
                field.setText("");
                dialog.dismiss();
                invalidateConnectionState();
                refreshModelSection();
                toast("已清除 API Key");
            });
        }
    }

    private void setTestStatus(String message, boolean success) {
        if (testStatus == null) return;
        testStatus.setVisibility(View.VISIBLE);
        testStatus.setText(message);
        testStatus.setTextColor(success ? p.tint(surface) : muted);
    }

    private void testConnection() {
        if (testing) return;
        final ModelCatalog.Provider provider = config.provider();
        final String model = config.model();
        final String base = config.baseUrl();
        String problem = config.configurationProblem();
        if (problem != null) {
            setTestStatus(problem, false);
            return;
        }
        final String key;
        try {
            key = vault.loadKey(provider.id, base);
        } catch (RuntimeException bad) {
            setTestStatus("密钥存储暂时不可用，请重新填写 API Key。", false);
            return;
        }
        if (key == null || key.isEmpty()) {
            setTestStatus("请先填写 API Key，再测试连接。", false);
            return;
        }
        testing = true;
        final int token = ++connectionGeneration;
        refreshModelSection();
        setTestStatus("正在测试连接（仅查询模型列表，不发送短信）…", false);
        worker.execute(() -> {
            ModelGateway.TestResult result;
            try {
                // This request is GET /models only: no SMS content and no billed generation.
                result = gateway.testConnection(provider, base, model, key);
            } catch (RuntimeException bad) {
                result = null;
            }
            final ModelGateway.TestResult finished = result;
            runOnUiThread(() -> {
                if (isDestroyed() || token != connectionGeneration) return;
                testing = false;
                testButton.setEnabled(true);
                testButton.setAlpha(1f);
                testButton.setText("测试连接");
                if (finished == null) setTestStatus("连接测试失败，请稍后重试。", false);
                else setTestStatus(finished.message, finished.ok);
            });
        });
    }

    private void prompt() {
        TextView heading = section("自定义提示词");
        EditText field = add(page, new EditText(this), 7);
        field.setId(android.R.id.edit);
        heading.setLabelFor(field.getId());
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setTextSize(14);
        field.setMinHeight(dp(78));
        field.setPadding(dp(15), dp(10), dp(15), dp(10));
        field.setHint("输入你希望助手遵循的提示词…");
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setFilters(new android.text.InputFilter[]{
                new android.text.InputFilter.LengthFilter(SmsSanitizer.MAX_PROMPT_CHARS)});
        int bg = Palette.mix(surface, p.accent, .035);
        field.setTextColor(Palette.text(bg));
        field.setHintTextColor(Palette.muted(bg));
        int outline = Palette.mix(bg, ink, .28);
        GradientDrawable box = border(bg, outline);
        field.setBackground(box);
        field.setOnFocusChangeListener((v, focused) ->
                box.setStroke(focused ? dp(1) : Math.max(1, dp(1) / 2), focused ? p.tint(bg) : outline));
        // Show the legacy value truncated to the UI limit, but keep it in preferences untouched
        // until the user actually edits and saves the field.
        String shownPrompt = config.rawPrompt();
        if (shownPrompt.length() > SmsSanitizer.MAX_PROMPT_CHARS)
            shownPrompt = shownPrompt.substring(0, SmsSanitizer.MAX_PROMPT_CHARS);
        field.setText(shownPrompt);
        final TextView counter = add(page, text("", 12, muted, false), 4);
        counter.setGravity(Gravity.END);
        showPromptCount(counter, field.length());
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                config.setPrompt(s.toString());
                showPromptCount(counter, s.length());
            }
        });
    }

    private void showPromptCount(TextView counter, int length) {
        counter.setText(length + " / " + SmsSanitizer.MAX_PROMPT_CHARS
                + " 字 · 留空回到基础行为 · 换行与段落会保留");
    }

    private void toggle(LinearLayout card, String label, String key) {
        Switch control = add(card, new Switch(this), 0);
        control.setBackground(null);
        control.setText(label);
        control.setTextColor(ink);
        control.setTextSize(15);
        control.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        control.setGravity(Gravity.CENTER_VERTICAL);
        control.setMinHeight(dp(36));
        control.setShowText(false);
        control.setSplitTrack(false);
        control.setSwitchPadding(dp(8));
        control.setSwitchMinWidth(dp(36));
        // Keep the visual inset inside the thumb, so Switch doesn't inset its track too.
        ShapeDrawable thumb = new ShapeDrawable(new OvalShape() {
            @Override public void draw(android.graphics.Canvas canvas, android.graphics.Paint paint) {
                canvas.drawCircle(getWidth() / 2, getHeight() / 2,
                        Math.min(getWidth(), getHeight()) / 2 - dp(2), paint);
            }
        });
        thumb.setIntrinsicWidth(dp(19));
        thumb.setIntrinsicHeight(dp(19));
        thumb.getPaint().setColor(Color.WHITE);
        control.setThumbDrawable(thumb);
        control.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        GradientDrawable track = Skin.box(Color.WHITE, dp(10));
        track.setSize(dp(36), dp(19));
        control.setTrackDrawable(track);
        control.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{p.tint(surface), Palette.mix(surface, ink, .34)}));
        boolean expiry = "auto_delete_otp".equals(key);
        boolean initial = expiry ? OtpExpiryService.enabled(this) : "mask_phone".equals(key) ? config.maskPhone()
                : "filter_otp".equals(key) ? config.filterOtp() : config.previewBeforeSend();
        control.setChecked(initial);
        control.setOnCheckedChangeListener((v, checked) -> {
            if (expiry) {
                if (!checked) {
                    OtpExpiryService.setEnabled(this, false);
                    return;
                }
                AlertDialog confirm = dialog().setTitle("开启验证码自动删除？")
                        .setMessage("仅处理开启后新收到、能明确识别的验证码短信。收到 5 分钟后会从手机永久删除，包括未读短信。关闭开关会取消待删除任务。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("开启", (dlg, which) -> OtpExpiryService.setEnabled(this, true))
                        .create();
                confirm.setOnDismissListener(dlg -> control.setChecked(OtpExpiryService.enabled(this)));
                confirm.show();
                accentPositive(confirm);
                return;
            }
            config.setBoolean(key, checked);
            if ("preview_content_v5".equals(key)) updatePrivacyNote();
        });
        divider(card);
    }

    private void privacy() {
        section("隐私保护");
        LinearLayout privacy = card();
        toggle(privacy, "同时隐藏座机和国际号码", "mask_phone");
        toggle(privacy, "统计时跳过验证码短信", "filter_otp");
        toggle(privacy, "发送前预览数据", "preview_content_v5");
        privacyNote = add(privacy, text("", 13, muted, false), 0);
        privacyNote.setMinimumHeight(dp(27));
        section("本机清理");
        LinearLayout cleanup = card();
        toggle(cleanup, "验证码短信 5 分钟后自动删除", "auto_delete_otp");
        add(cleanup, text("仅处理新收到的验证码，跳过锁定短信和取件提醒。省电模式下可能延迟。", 13, muted, false), 4);
    }

    private void updatePrivacyNote() {
        if (privacyNote != null) privacyNote.setText(config.previewBeforeSend()
                ? "摘要会发送脱敏正文，保留金额、尾号和地点。" : "摘要会直接发送脱敏正文，包含金额、尾号和地点。");
    }

    private void usage() {
        section("用量统计");
        LinearLayout usage = card();
        LinearLayout cost = row(usage, 43);
        cost.addView(text("本月估算费用", 15, ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        usageAmount = text("未知", 21, muted, true);
        cost.addView(usageAmount, -2, -2);

        usageTrack = new FrameLayout(this);
        usageTrack.setBackground(Skin.box(Palette.mix(surface, ink, .18), dp(5)));
        usageFill = new View(this);
        usageFill.setBackground(Skin.box(p.tint(surface), dp(5)));
        usageFill.setVisibility(View.INVISIBLE);
        usageTrack.addView(usageFill, new FrameLayout.LayoutParams(0, -1));
        usageTrack.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                layoutUsageFill());
        usage.addView(usageTrack, -1, dp(10));

        usageStats = add(usage, text("", 13, muted, false), 6);
        usageStats.setLineSpacing(0, 1.1f);
        usageSourceLine = add(usage, text("", 12, muted, false), 4);
        usageSourceLine.setLineSpacing(0, 1.1f);
        usageBudgetLine = add(usage, text("", 13, muted, false), 4);
        usageBudgetLine.setLineSpacing(0, 1.1f);
        TextView disclaimer = add(usage, text(
                "按每次响应返回 tokens 与当时锁定的费率区间估算；实际账单以服务商为准。", 12, muted, false), 5);
        disclaimer.setLineSpacing(0, 1.1f);
        TextView rateLink = add(usage, text("设置费率与预算  ›", 13, p.tint(surface), true), 6);
        rateLink.setGravity(Gravity.END);
        clickable(rateLink, this::showUsageDialog);
        usage.setPadding(dp(15), 0, dp(15), dp(11));
        clickable(usage, this::showUsageDialog);
        usage.setContentDescription("用量统计，点按查看详情并设置预算与费率");
    }

    private void layoutUsageFill() {
        if (usageTrack == null || usageFill == null) return;
        int width = usageTrack.getWidth();
        if (width <= 0) return;
        double bounded = Math.max(0, Math.min(1, usageFraction));
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) usageFill.getLayoutParams();
        params.width = (int) Math.round(width * bounded);
        usageFill.setLayoutParams(params);
        usageFill.setVisibility(params.width > 0 ? View.VISIBLE : View.INVISIBLE);
    }

    private void refreshUsage() {
        if (usageAmount == null) return;
        long now = System.currentTimeMillis();
        UsageStore.Month monthData = usageStore.month(UsageLedger.monthKey(now, java.time.ZoneId.systemDefault()));
        UsageLedger.Summary summary = monthData.summary;
        ModelPricing.Quote active = usageStore.quoteFor(config.provider(), config.model());
        String shown = UsageLedger.costDisplay(summary, active != null);
        usageAmount.setText(shown);
        usageAmount.setTextColor(shown.contains("未知") ? muted : p.tint(surface));
        usageSourceLine.setText(active == null
                ? "当前模型未配置可用费率；新请求费用未知，可自定义三项费率。"
                : "当前新请求费率：" + active.label + "；旧请求不重算。");

        StringBuilder stats = new StringBuilder();
        if (summary.requests() == 0) {
            stats.append("本应用本月暂无调用记录");
        } else {
            stats.append("输入 ").append(UsageLedger.tokens(summary.inputTokens))
                    .append(" · 输出 ").append(UsageLedger.tokens(summary.outputTokens))
                    .append(" tokens · 成功 ").append(summary.successes).append(" 次");
            if (summary.cachedTokens > 0) stats.append(" · 缓存命中 ").append(UsageLedger.tokens(summary.cachedTokens));
            if (summary.failures > 0) stats.append(" · 失败 ").append(summary.failures).append(" 次");
            if (summary.missingUsage > 0) stats.append(" · ").append(summary.missingUsage).append(" 次未返回用量");
            if (summary.legacyPresent) stats.append(" · 含旧版汇总");
        }
        usageStats.setText(stats.toString());

        BigDecimal budget = null;
        try {
            budget = UsageLedger.optionalAmount(config.budget(), true);
        } catch (IllegalArgumentException ignored) {}
        StringBuilder budgetLine = new StringBuilder();
        if (budget == null) {
            budgetLine.append("每月预算：未设置");
        } else {
            budgetLine.append("每月预算 ").append(UsageLedger.formatMoney(budget));
        }
        UsageLedger.BudgetState state = UsageLedger.budgetState(summary, config.budget());
        double fraction = 0;
        if (state == UsageLedger.BudgetState.ZERO) {
            budgetLine.append(" · 零预算，已暂停新的模型调用");
        } else if (state == UsageLedger.BudgetState.UNPRICED) {
            budgetLine.append(" · 含未计价用量或旧版记录，无法确认预算");
        } else if (state == UsageLedger.BudgetState.OK && budget != null && budget.signum() > 0) {
            double budgetNanos = budget.movePointRight(9).doubleValue();
            fraction = budgetNanos > 0 ? summary.costHighNanos / budgetNanos : 0;
            fraction = Math.max(0, Math.min(1, fraction));
            budgetLine.append(String.format(Locale.ROOT, " · 按估算上限占用 %.2f%%", fraction * 100));
        } else if (state == UsageLedger.BudgetState.REACHED) {
            fraction = 1;
            budgetLine.append(" · 估算上限已达到预算，暂停新的模型调用");
        }
        usageFraction = fraction;
        usageBudgetLine.setText(budgetLine.toString());
        layoutUsageFill();
    }

    private EditText numberField(String value, String hint) {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setSingleLine(true);
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setText(value);
        field.setHint(hint);
        field.setHintTextColor(muted);
        field.setTextColor(p.ink);
        field.setTextSize(15);
        return field;
    }

    private String oldMonthCost(UsageLedger.Summary summary) {
        if (summary.pricedSuccesses > 0) {
            String range = UsageLedger.formatRange(summary.costLowNanos, summary.costHighNanos);
            return summary.hasUnpriced() ? range + " + 未知" : range;
        }
        return "未知";
    }

    private void showUsageDialog() {
        long now = System.currentTimeMillis();
        String currentMonth = UsageLedger.monthKey(now, java.time.ZoneId.systemDefault());
        UsageStore.Month monthData = usageStore.month(currentMonth);
        UsageLedger.Summary summary = monthData.summary;
        ModelCatalog.Provider provider = config.provider();
        String model = config.model();
        ModelPricing.Quote active = usageStore.quoteFor(provider, model);

        ScrollView scroll = new ScrollView(this);
        LinearLayout box = column();
        box.setPadding(dp(20), dp(4), dp(20), 0);

        TextView summaryView = text("", 14, ink, false);
        summaryView.setLineSpacing(0, 1.15f);
        StringBuilder text = new StringBuilder();
        text.append("本月估算费用：").append(UsageLedger.costDisplay(summary, active != null));
        text.append("\n输入 tokens：").append(UsageLedger.tokens(summary.inputTokens))
                .append("（缓存命中 ").append(UsageLedger.tokens(summary.cachedTokens))
                .append(" / 未命中 ").append(UsageLedger.tokens(summary.uncachedInputTokens())).append("）");
        text.append("\n输出 tokens：").append(UsageLedger.tokens(summary.outputTokens));
        text.append("\n成功 ").append(summary.successes).append(" 次 · 失败 ").append(summary.failures)
                .append(" 次 · 未返回用量 ").append(summary.missingUsage).append(" 次");
        if (summary.legacyPresent) {
            UsageLedger.Bucket legacy = monthData.legacy;
            text.append("\n旧版月度汇总（无单次计价，不按当前费率重算）：输入 ")
                    .append(UsageLedger.tokens(legacy.inputTokens)).append(" · 输出 ")
                    .append(UsageLedger.tokens(legacy.outputTokens)).append(" · 成功 ")
                    .append(legacy.successes).append(" · 失败 ").append(legacy.failures).append(" · 估算未知");
        }
        summaryView.setText(text);
        box.addView(summaryView, -1, -2);

        TextView rules = text("只按本应用成功响应返回的 token 与当时锁定的费率估算；修改费率只影响之后的请求。"
                + "DeepSeek 官方参考价是空闲–高峰区间，并非账单；失败或缺用量的请求可能仍由服务商计费，实际账单以服务商为准。",
                13, muted, false);
        rules.setLineSpacing(0, 1.15f);
        rules.setPadding(0, dp(10), 0, dp(10));
        box.addView(rules, -1, -2);

        if (!monthData.records.isEmpty()) {
            StringBuilder recent = new StringBuilder("最近请求（完成时锁定，最多显示 3 条）：");
            java.time.format.DateTimeFormatter stamp = java.time.format.DateTimeFormatter
                    .ofPattern("MM-dd HH:mm").withZone(java.time.ZoneId.systemDefault());
            int start = Math.max(0, monthData.records.size() - 3);
            for (int i = start; i < monthData.records.size(); i++) {
                UsageLedger.Record record = monthData.records.get(i);
                recent.append("\n").append(stamp.format(java.time.Instant.ofEpochMilli(record.atMillis)))
                        .append(" · ").append(record.modelId)
                        .append(" · 命中 ").append(UsageLedger.tokens(record.cachedTokens))
                        .append(" / 未命中 ").append(UsageLedger.tokens(record.uncachedInputTokens()))
                        .append(" / 输出 ").append(UsageLedger.tokens(record.outputTokens)).append(" · ");
                if (record.missingUsage) recent.append("未返回用量，未计价");
                else if (record.priced) recent.append(UsageLedger.formatRange(record.costLowNanos, record.costHighNanos))
                        .append("（").append(record.pricingId).append("）");
                else recent.append("未配置费率，未计价");
            }
            TextView recentView = text(recent.toString(), 12, muted, false);
            recentView.setLineSpacing(0, 1.15f);
            recentView.setPadding(0, 0, 0, dp(10));
            box.addView(recentView, -1, -2);
        }

        List<UsageStore.Month> history = usageStore.history();
        StringBuilder old = new StringBuilder("历史月份（本应用记录）：");
        int shown = 0;
        for (UsageStore.Month month : history) {
            if (month.month.equals(currentMonth)) continue;
            if (shown >= 6) break;
            UsageLedger.Summary oldSummary = month.summary;
            old.append("\n").append(month.month).append("：输入 ")
                    .append(UsageLedger.tokens(oldSummary.inputTokens)).append(" · 输出 ")
                    .append(UsageLedger.tokens(oldSummary.outputTokens)).append(" · 估算 ")
                    .append(oldMonthCost(oldSummary));
            shown++;
        }
        if (shown > 0) {
            TextView oldMonths = text(old.toString(), 12, muted, false);
            oldMonths.setLineSpacing(0, 1.15f);
            oldMonths.setPadding(0, 0, 0, dp(10));
            box.addView(oldMonths, -1, -2);
        }

        StringBuilder pricing = new StringBuilder();
        pricing.append("当前模型：").append(provider.label).append(" / ").append(model).append("\n");
        if (active == null) {
            pricing.append("新请求费率：未配置。可填写下方三项自定义费率；全部留空时仍为未知。");
        } else {
            pricing.append("新请求费率：").append(active.label).append("\n")
                    .append(ModelPricing.describe(active));
            if (active.official && active.sourceUrl != null && !active.sourceUrl.isEmpty())
                pricing.append("\n来源：").append(active.sourceUrl);
        }
        TextView pricingView = text(pricing.toString(), 13, ink, false);
        pricingView.setLineSpacing(0, 1.15f);
        pricingView.setPadding(0, 0, 0, dp(10));
        box.addView(pricingView, -1, -2);

        box.addView(text("每月预算（元）", 14, ink, true), -1, -2);
        EditText budgetField = numberField(config.budget(), "留空 = 未设置；0 = 零预算");
        box.addView(budgetField, -1, -2);
        box.addView(text("自定义费率 —— 当前模型（元 / 百万 tokens）", 14, ink, true), -1, dp(4));
        TextView rateNote = text("三项全部留空 = 使用内置官方参考价（如有）；三项需同时填写。"
                + "自定义只影响之后的新请求，旧请求按各自快照保留。", 12, muted, false);
        rateNote.setLineSpacing(0, 1.15f);
        box.addView(rateNote, -1, -2);
        String[] custom = config.customRates(provider.id, model);
        String emptyHint = active != null && active.official ? "留空 = 使用官方参考价" : "全部留空 = 未知";
        box.addView(text("缓存命中输入费率", 13, ink, true), -1, -2);
        EditText hitField = numberField(custom[0], emptyHint);
        box.addView(hitField, -1, -2);
        box.addView(text("缓存未命中输入费率", 13, ink, true), -1, -2);
        EditText missField = numberField(custom[1], emptyHint);
        box.addView(missField, -1, -2);
        box.addView(text("输出费率", 13, ink, true), -1, -2);
        EditText outField = numberField(custom[2], emptyHint);
        box.addView(outField, -1, -2);
        TextView note = text("预算按已锁定估算的上限判断，并在下一次调用前检查；零预算会暂停新的模型调用。"
                + "正预算遇到旧版/未计价用量时无法确认，也会暂停新调用。", 12, muted, false);
        note.setLineSpacing(0, 1.15f);
        note.setPadding(0, dp(8), 0, 0);
        box.addView(note, -1, -2);
        scroll.addView(box, -1, -2);

        AlertDialog dialog = dialog().setTitle("用量、费率与预算").setView(scroll)
                .setPositiveButton("保存", null).setNegativeButton("取消", null).create();
        dialog.show();
        accentPositive(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            BigDecimal budget;
            try {
                budget = UsageLedger.optionalAmount(budgetField.getText().toString(), true);
            } catch (IllegalArgumentException bad) {
                budgetField.setError("请输入非负数字，留空可清除");
                return;
            }
            String hitText = hitField.getText().toString().trim();
            String missText = missField.getText().toString().trim();
            String outText = outField.getText().toString().trim();
            ModelPricing.Rates rates;
            try {
                rates = ModelPricing.parseCustom(hitText, missText, outText);
            } catch (IllegalArgumentException bad) {
                if (hitText.isEmpty()) hitField.setError("三项需同时填写或全部留空");
                if (missText.isEmpty()) missField.setError("三项需同时填写或全部留空");
                if (outText.isEmpty()) outField.setError("三项需同时填写或全部留空");
                if (!hitText.isEmpty() && !missText.isEmpty() && !outText.isEmpty())
                    hitField.setError("请输入非负数字");
                return;
            }
            if (rates == null) {
                config.setCustomRates(provider.id, model, "", "", "");
            } else {
                config.setCustomRates(provider.id, model, ModelPricing.plain(rates.cacheHit),
                        ModelPricing.plain(rates.cacheMiss), ModelPricing.plain(rates.output));
            }
            config.setBudget(UsageLedger.storeAmount(budget));
            dialog.dismiss();
            refreshUsage();
        });
    }
}
