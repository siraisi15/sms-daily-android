package org.fossify.messages.daily;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import org.fossify.messages.daily.AssistantIntents.Kind;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/**
 * Assistant host. SMS text is read and reduced on a worker, kept in memory only for the current
 * screen, and sent only after confirmation according to the user's privacy settings. Every model
 * call is plain text: there are no tools, no SMS write operations and no automatic retry.
 */
public final class AssistantActivity extends Activity {
    private static final int REQUEST_READ_SMS = 7301;

    private Palette p;
    private int surface;
    private AssistantContent cards;
    private ScrollView scroll;
    private LinearLayout body;
    private FrameLayout toolbar;
    private EditText input;
    private View privacy;
    private View sendControl;
    private TextView modelText;
    private View modelChip;
    private int revision;

    private AssistantPrefs config;
    private SecretVault vault;
    private UsageStore usageStore;
    private ConversationHistory history;
    private final ModelGateway gateway = new ModelGateway();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private int generation;
    private boolean busy;
    private Kind current = Kind.HOME;
    private String question = "";
    /** A short, phone-free, code-free local aggregate that may accompany a follow-up question. */
    private String safeContext = "";
    private String lastAnswer = "";
    private String lastAnswerMeta = "";

    private MessageDialog details;
    private AlertDialog previewDialog;
    private AlertDialog originalDialog;
    private AlertDialog historyDialog;

    private boolean permissionRequested;
    /** True while the screen is a read-only history item; rotation must not re-run a query. */
    private boolean historyReadOnly;
    private Kind pendingPermissionKind;
    private String pendingPermissionQuestion;
    private boolean pendingPermissionHistory;

    private LocalLoaded summaryLoaded;
    private SmsSanitizer.Payload summaryPayload;
    private PromptBuilder.Prepared summaryPrompt;

    private static final class LocalLoaded {
        final Kind kind;
        final String question;
        final Report report;
        final List<SmsRecord> records;
        final List<ParcelParser.Parcel> parcels;
        final LedgerParser.Summary ledger;
        final long now;
        final ZoneId zone;
        final SmsInbox.Status status;
        final boolean recordHistory;
        final boolean permissionRequested;
        final SmsSanitizer.Payload payload;

        LocalLoaded(Kind kind, String question, Report report, List<SmsRecord> records,
                    List<ParcelParser.Parcel> parcels, LedgerParser.Summary ledger, long now, ZoneId zone,
                    SmsInbox.Status status, boolean recordHistory, boolean permissionRequested, SmsSanitizer.Payload payload) {
            this.kind = kind;
            this.question = question;
            this.report = report;
            this.records = records;
            this.parcels = parcels;
            this.ledger = ledger;
            this.now = now;
            this.zone = zone;
            this.status = status;
            this.recordHistory = recordHistory;
            this.permissionRequested = permissionRequested;
            this.payload = payload;
        }
    }

    private static final class ModelCheck {
        final boolean ok;
        final String message;
        final String actionLabel;

        ModelCheck(boolean ok, String message, String actionLabel) {
            this.ok = ok;
            this.message = message;
            this.actionLabel = actionLabel;
        }
    }

    private int dp(int n) {
        return Math.round(getResources().getDisplayMetrics().density * n);
    }

    private void hint(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void settings() {
        startActivity(new Intent(this, AssistantSettingsActivity.class));
    }

    private void open(Class<?> page) {
        startActivity(new Intent(this, page).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        config = new AssistantPrefs(this);
        vault = new SecretVault(this);
        usageStore = new UsageStore(this);
        history = new ConversationHistory(this);
        Skin skin = new Skin(this);
        p = skin.palette();
        surface = p.dark ? Palette.mix(p.surface, p.background, .35) : p.surface;
        revision = skin.revision();
        cards = new AssistantContent(this, p);
        Skin.bars(getWindow(), p);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(p.background);
        toolbar = new FrameLayout(this);
        root.addView(toolbar, MATCH_PARENT, WRAP_CONTENT);
        LinearLayout.LayoutParams modelParams = new LinearLayout.LayoutParams(WRAP_CONTENT, dp(32));
        modelParams.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(modelButton(), modelParams);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(12), dp(16), dp(16));
        scroll.addView(body, MATCH_PARENT, WRAP_CONTENT);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));

        privacy = cards.privacy("发送前预览数据");
        privacy.setOnClickListener(v -> settings());
        LinearLayout.LayoutParams cap = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        cap.setMargins(dp(20), 0, dp(16), dp(10));
        root.addView(privacy, cap);

        LinearLayout.LayoutParams composerParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        composerParams.setMargins(dp(16), 0, dp(16), dp(6));
        root.addView(composer(), composerParams);

        Navigation bar = new Navigation(this, p, 2, () -> open(MainActivity.class),
                () -> open(org.fossify.messages.activities.MainActivity.class));
        root.addView(bar, MATCH_PARENT, WRAP_CONTENT);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            bar.setVisibility(insets.isVisible(WindowInsetsCompat.Type.ime()) ? View.GONE : View.VISIBLE);
            return insets;
        });
        setContentView(root);
        refreshModelChip();
        if (saved != null) {
            input.setText(saved.getString("draft", ""));
            restoreState(saved);
        } else {
            goHome();
        }
    }

    // ---------- static chrome ----------

    private GradientDrawable frame(int radius) {
        GradientDrawable box = Skin.box(surface, dp(radius));
        box.setStroke(Math.max(1, dp(1)), Palette.mix(surface, Palette.text(surface), .17));
        return box;
    }

    private String modelLabel(ModelCatalog.Provider provider, String model) {
        ModelCatalog.Model found = ModelCatalog.model(provider, model);
        return found == null ? model : found.label;
    }

    private String currentModelLabel() {
        return modelLabel(config.provider(), config.model());
    }

    private View modelButton() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.setPadding(dp(15), 0, dp(10), 0);
        row.setBackground(frame(22));
        modelText = new TextView(this);
        modelText.setTextSize(14);
        modelText.setTextColor(Palette.text(surface));
        row.addView(modelText);
        row.addView(new Glyph(this, Glyph.DOWN, Palette.text(surface), 15), dp(24), dp(24));
        row.setOnClickListener(v -> settings());
        modelChip = row;
        return row;
    }

    private void refreshModelChip() {
        if (modelText == null) return;
        String label = currentModelLabel();
        modelText.setText(label);
        modelChip.setContentDescription("当前模型 " + label + "，打开模型设置");
    }

    private void header() {
        toolbar.removeAllViews();
        TextView title = new TextView(this);
        title.setText("短信助手");
        title.setTextSize(21);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(p.ink);
        title.setGravity(Gravity.CENTER);
        toolbar.addView(title, new FrameLayout.LayoutParams(MATCH_PARENT, dp(52)));
        Glyph historyIcon = new Glyph(this, Glyph.HISTORY, p.ink, 24);
        historyIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        historyIcon.setContentDescription("历史记录");
        historyIcon.setOnClickListener(v -> showHistory());
        toolbar.addView(historyIcon, new FrameLayout.LayoutParams(dp(56), dp(52), Gravity.START));
        boolean conversation = current != Kind.HOME;
        Glyph next = new Glyph(this, conversation ? Glyph.PEN : Glyph.GEAR, p.accent, 24);
        next.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        next.setContentDescription(conversation ? "新对话" : "AI 模型设置");
        next.setOnClickListener(v -> {
            if (conversation) newConversation(); else settings();
        });
        toolbar.addView(next, new FrameLayout.LayoutParams(dp(56), dp(52), Gravity.END));
    }

    private View composer() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(4), dp(4), dp(4));
        row.setBackground(frame(27));
        input = new EditText(this);
        input.setBackground(null);
        input.setPadding(0, dp(6), dp(6), dp(6));
        input.setTextSize(16);
        input.setTextColor(Palette.text(surface));
        input.setHintTextColor(Palette.muted(surface));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMaxLines(4);
        row.addView(input, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        FrameLayout send = new FrameLayout(this);
        send.setContentDescription("发送提问");
        Glyph arrow = new Glyph(this, Glyph.UP, Palette.text(p.accent), 21);
        arrow.setBackground(Skin.box(p.accent, dp(20)));
        send.addView(arrow, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
        send.setOnClickListener(v -> submit(input.getText().toString().trim()));
        row.addView(send, dp(48), dp(48));
        sendControl = send;
        return row;
    }

    private void setBusy(boolean value) {
        busy = value;
        if (sendControl != null) {
            sendControl.setEnabled(!value);
            sendControl.setAlpha(value ? .4f : 1f);
        }
    }

    private void updatePrivacy() {
        boolean preview = config.previewBeforeSend();
        privacy.setVisibility(current == Kind.HOME && preview ? View.VISIBLE : View.GONE);
    }

    private void add(View item, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        lp.topMargin = dp(top);
        body.addView(item, lp);
    }

    private void scrollTop() {
        scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private AlertDialog.Builder dialogBuilder() {
        return new AlertDialog.Builder(this, p.dark
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
    }

    private void tintDialogButtons(AlertDialog dialog) {
        int color = p.accent;
        int[] buttons = {AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL};
        for (int which : buttons) {
            if (dialog.getButton(which) != null) dialog.getButton(which).setTextColor(color);
        }
    }

    // ---------- home and routing ----------

    private void goHome() {
        generation++;
        setBusy(false);
        current = Kind.HOME;
        question = "";
        safeContext = "";
        lastAnswer = "";
        lastAnswerMeta = "";
        pendingPermissionKind = null;
        pendingPermissionQuestion = null;
        pendingPermissionHistory = false;
        historyReadOnly = false;
        summaryLoaded = null;
        summaryPayload = null;
        summaryPrompt = null;
        header();
        input.setHint("问问短信助手…");
        body.removeAllViews();
        body.setGravity(Gravity.CENTER_VERTICAL);
        updatePrivacy();
        int hour = LocalTime.now().getHour();
        String greeting = hour < 6 ? "夜深了" : hour < 11 ? "早上好" : hour < 14 ? "中午好" : hour < 18 ? "下午好" : "晚上好";
        add(cards.home(greeting, label -> submit(label)), 0);
        scrollTop();
    }

    private void newConversation() {
        if (busy) {
            hint("正在处理，请稍候");
            return;
        }
        goHome();
    }

    private void submit(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) {
            input.requestFocus();
            return;
        }
        if (busy) {
            hint("正在处理，请稍候");
            return;
        }
        if (text.length() > 1000) {
            hint("问题过长，请精简到 1000 字以内");
            return;
        }
        input.setText("");
        input.clearFocus();
        InputMethodManager keyboard = getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
        Kind kind = AssistantIntents.route(text);
        if (kind == Kind.ASK) runAsk(text, true);
        else runLocal(kind, text, true);
    }

    private static String defaultQuestion(Kind kind) {
        if (kind == Kind.SUMMARY) return "总结今日短信";
        if (kind == Kind.PARCELS) return "查询快递";
        if (kind == Kind.LEDGER) return "本月收支";
        if (kind == Kind.CLEANUP) return "智能清理";
        return "";
    }

    // ---------- local SMS loading ----------

    private void showQuestionView(Kind kind, String text) {
        current = kind;
        question = text;
        lastAnswer = "";
        lastAnswerMeta = "";
        historyReadOnly = false;
        pendingPermissionKind = null;
        pendingPermissionQuestion = null;
        pendingPermissionHistory = false;
        header();
        input.setHint("继续提问…");
        updatePrivacy();
        body.removeAllViews();
        body.setGravity(Gravity.TOP);
        add(cards.question(text), 6);
    }

    private String loadingTitle(Kind kind) {
        if (kind == Kind.SUMMARY) return "正在本机整理短信…";
        if (kind == Kind.PARCELS) return "正在本机查找取件提醒…";
        if (kind == Kind.LEDGER) return "正在本机识别本月收支…";
        return "正在本机查找清理候选…";
    }

    private String loadingHint(Kind kind) {
        if (kind == Kind.SUMMARY) return "按日期筛选短信并隐藏长号码。";
        if (kind == Kind.PARCELS) return "只读取近 7 天普通短信；取件码不会上传。";
        if (kind == Kind.LEDGER) return "只读取本月普通短信并在本机提取收支；尚未发送。";
        return "本次仅查找清理候选。";
    }

    private void runLocal(Kind kind, String text, boolean recordHistory) {
        if (busy || isFinishing() || isDestroyed()) return;
        setBusy(true);
        safeContext = "";
        summaryLoaded = null;
        summaryPayload = null;
        summaryPrompt = null;
        String display = text == null || text.trim().isEmpty() ? defaultQuestion(kind) : text.trim();
        showQuestionView(kind, display);
        add(cards.answer(loadingTitle(kind), loadingHint(kind)), 18);
        scrollTop();
        final int token = ++generation;
        final boolean wasPermissionRequested = permissionRequested;
        worker.execute(() -> {
            long now = System.currentTimeMillis();
            ZoneId zone = ZoneId.systemDefault();
            Report report;
            SummaryQuery query = null;
            if (kind == Kind.SUMMARY) {
                try {
                    query = SummaryQuery.parse(display, now, zone);
                    report = new Report(zone, query.start, query.end);
                } catch (java.time.DateTimeException | IllegalArgumentException invalid) {
                    runOnUiThread(() -> {
                        if (!current(token, kind)) return;
                        setBusy(false);
                        showQuestionView(kind, display);
                        add(cards.answer("请检查日期", "请输入有效日期，单次最多查询 93 天。"), 18);
                    });
                    return;
                }
            }
            else if (kind == Kind.PARCELS) report = new Report(now, zone, 2);
            else if (kind == Kind.LEDGER) report = Report.month(now, zone);
            else report = Report.all(now, zone);
            SmsInbox.Loaded loaded = SmsInbox.load(getApplicationContext(), report.start, report.end);
            List<ParcelParser.Parcel> parcels = null;
            LedgerParser.Summary ledger = null;
            SmsSanitizer.Payload payload = null;
            if (loaded.status == SmsInbox.Status.OK) {
                if (query != null) {
                    SummaryQuery scope = query;
                    loaded.records.removeIf(record -> !scope.matches(record.body));
                }
                if (kind != Kind.SUMMARY) {
                    for (SmsRecord record : loaded.records) report.add(record.id, record.date, record.body);
                }
                if (kind == Kind.SUMMARY)
                    payload = SmsSanitizer.summary(report, loaded.records, display, zone, config.maskPhone(), config.filterOtp());
                if (kind == Kind.PARCELS) parcels = ParcelParser.parse(loaded.records);
                else if (kind == Kind.LEDGER) ledger = LedgerParser.parse(loaded.records);
            }
            LocalLoaded finished = new LocalLoaded(kind, display, report, kind == Kind.SUMMARY ? java.util.Collections.emptyList() : loaded.records, parcels, ledger,
                    now, zone, loaded.status, recordHistory, wasPermissionRequested, payload);
            runOnUiThread(() -> deliverLocal(token, finished));
        });
    }

    private boolean current(int token, Kind kind) {
        return !isDestroyed() && !isFinishing() && token == generation && current == kind;
    }

    private void deliverLocal(int token, LocalLoaded loaded) {
        if (!current(token, loaded.kind)) return;
        if (loaded.status == SmsInbox.Status.NO_PERMISSION) {
            setBusy(false);
            pendingPermissionKind = loaded.kind;
            pendingPermissionQuestion = loaded.question;
            pendingPermissionHistory = loaded.recordHistory;
            permissionRequested = loaded.permissionRequested;
            renderPermissionState(loaded.kind, loaded.question);
            return;
        }
        if (loaded.status == SmsInbox.Status.FAILED) {
            setBusy(false);
            body.removeAllViews();
            body.setGravity(Gravity.TOP);
            add(cards.question(loaded.question), 6);
            add(cards.answer("读取短信失败", "未能读取收件箱，未显示结果。请检查短信权限或系统短信数据库后重试。"), 18);
            add(cards.button("重试", () -> {
                if (!busy) runLocal(loaded.kind, loaded.question, loaded.recordHistory);
            }), 10);
            return;
        }
        if (loaded.recordHistory && loaded.kind != Kind.SUMMARY)
            history.record(loaded.kind.name(), "", "", "");
        switch (loaded.kind) {
            case PARCELS:
                renderParcels(loaded);
                break;
            case LEDGER:
                renderLedger(loaded);
                break;
            case CLEANUP:
                renderCleanup(loaded);
                break;
            case SUMMARY:
                summaryLoaded = loaded;
                safeContext = "";
                if (loaded.payload.included == 0) {
                    body.removeAllViews();
                    body.setGravity(Gravity.TOP);
                    add(cards.question(loaded.question), 6);
                    add(cards.answer(loaded.payload.total == 0 ? "没有匹配的短信" : "过滤后没有可供分析的短信", loaded.payload.range + " · 未调用模型"), 18);
                    add(cards.button("重新扫描", () -> {
                        if (!busy) runLocal(Kind.SUMMARY, loaded.question, false);
                    }), 10);
                    safeContext = loaded.payload.range + " 没有可分析的短信。";
                    setBusy(false);
                } else {
                beginSummaryAi(token);
                }
                break;
            default:
                setBusy(false);
        }
    }

    // ---------- permission and original SMS ----------

    private void renderPermissionState(Kind kind, String q) {
        body.removeAllViews();
        body.setGravity(Gravity.TOP);
        add(cards.question(q), 6);
        add(cards.answer(permissionRequested ? "未获得短信权限" : "需要短信权限",
                permissionRequested ? "未读取短信。授权后才能在本机查询；可在应用权限设置中允许后返回重试。"
                        : "仅在本机读取所需时段的普通短信，不会上传完整收件箱。"), 18);
        add(cards.button("授予短信权限", this::requestSmsPermission), 10);
        add(cards.button("打开应用权限设置", this::openAppPermissionSettings), 8);
        add(cards.privacy("查看日报无需设为默认短信应用 · 删除仍需既有确认流程"), 14);
    }

    private void requestSmsPermission() {
        if (busy) return;
        permissionRequested = true;
        requestPermissions(new String[]{Manifest.permission.READ_SMS}, REQUEST_READ_SMS);
    }

    private void openAppPermissionSettings() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())));
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_READ_SMS) return;
        permissionRequested = true;
        if (pendingPermissionKind == null) return;
        if (SmsInbox.canRead(this)) {
            Kind kind = pendingPermissionKind;
            String q = pendingPermissionQuestion;
            boolean record = pendingPermissionHistory;
            pendingPermissionKind = null;
            pendingPermissionQuestion = null;
            if (!busy) runLocal(kind, q, record);
        } else if (!busy) {
            renderPermissionState(pendingPermissionKind, pendingPermissionQuestion);
        }
    }

    private void showOriginal(long smsId) {
        final int token = generation;
        worker.execute(() -> {
            SmsInbox.Original original = SmsInbox.original(getApplicationContext(), smsId);
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing() || token != generation) return;
                if (original.status == SmsInbox.Status.NO_PERMISSION) {
                    hint("短信权限不可用，无法查看原文");
                    return;
                }
                if (original.status != SmsInbox.Status.OK) {
                    hint("原文不存在或已被删除");
                    return;
                }
                String sender = original.sender == null || original.sender.isEmpty() ? "未知发件人" : original.sender;
                String time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(original.date));
                String message = "发件人：" + sender + "\n时间：" + time
                        + (original.locked ? "\n状态：已锁定" : "")
                        + "\n\n" + (original.body == null || original.body.isEmpty() ? "（无文字内容）" : original.body);
                AlertDialog dialog = dialogBuilder().setTitle("原短信 #" + smsId).setMessage(message)
                        .setPositiveButton("关闭", null).create();
                dialog.show();
                tintDialogButtons(dialog);
                originalDialog = dialog;
                dialog.setOnDismissListener(d -> {
                    if (originalDialog == d) originalDialog = null;
                });
            });
        });
    }

    // ---------- parcel, ledger, cleanup renderers ----------

    private void copyCode(String code) {
        if (code == null || code.isEmpty()) return;
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("取件码", code));
        if (Build.VERSION.SDK_INT < 33) hint("已复制取件码");
    }

    private void renderParcels(LocalLoaded loaded) {
        body.removeAllViews();
        body.setGravity(Gravity.TOP);
        add(cards.question(loaded.question), 6);
        int count = loaded.parcels.size();
        if (count == 0) {
            add(cards.answer("近 7 天暂未发现取件提醒", "仅表示本机未识别出取件短信，不代表没有在途包裹。"), 18);
            safeContext = "近7天本机未识别到取件提醒短信。未附短信原文、号码或联系人。";
            add(cards.button("重新扫描", () -> {
                if (!busy) runLocal(Kind.PARCELS, loaded.question, false);
            }), 10);
            setBusy(false);
            return;
        }
        add(cards.answer("找到 " + count + " 条取件提醒", "近 7 天 · 按短信接收时间 · 不代表包裹未取"), 18);
        for (ParcelParser.Parcel parcel : loaded.parcels) {
            add(cards.parcel(parcel.location, parcel.detail,
                    ParcelParser.timeLabel(parcel.date, loaded.now, loaded.zone), parcel.code,
                    parcel.code.isEmpty() ? null : () -> copyCode(parcel.code),
                    () -> showOriginal(parcel.smsId)), 10);
        }
        add(cards.privacy("取件码仅在本机显示 · 以短信原文为准"), 14);
            safeContext = "近7天在本机识别到 " + count + " 条取件提醒记录。取件码、取件地点、金额和短信正文均未随此上下文发送；"
                + "收到提醒不代表包裹未取。";
        setBusy(false);
    }

    private void renderLedger(LocalLoaded loaded) {
        body.removeAllViews();
        body.setGravity(Gravity.TOP);
        add(cards.question(loaded.question), 6);
        LedgerParser.Summary ledger = loaded.ledger;
        String month = DateTimeFormatter.ofPattern("yyyy年MM月")
                .withZone(loaded.zone).format(Instant.ofEpochMilli(loaded.now));
        if (ledger.entries.isEmpty()) {
            add(cards.answer("本月暂无可识别的收支短信", "未发现同时具有明确收支方向与人民币金额的银行通知；这不代表没有交易。"), 18);
            safeContext = "本月本机未识别到带明确方向与人民币金额的收支短信。";
            add(cards.button("重新扫描", () -> {
                if (!busy) runLocal(Kind.LEDGER, loaded.question, false);
            }), 10);
            setBusy(false);
            return;
        }
        add(cards.answer("本月收支摘要", month + " · 本机识别 " + ledger.entries.size() + " 笔"), 18);
        String detail = "退款计入收入 · 还款回执 " + ledger.repaymentCount + " 笔未计入";
        add(cards.totals("收入", LedgerParser.amountText(ledger.incomeCents),
                "支出", LedgerParser.amountText(ledger.expenseCents), detail), 10);
        int shown = 0;
        for (LedgerParser.Entry entry : ledger.entries) {
            if (shown >= 50) break;
            add(cards.ledgerEntry(entry.bank, entry.label,
                    ParcelParser.timeLabel(entry.date, loaded.now, loaded.zone),
                    LedgerParser.signedAmountText(entry), () -> showOriginal(entry.smsId)), 10);
            shown++;
        }
        if (ledger.entries.size() > shown) {
            add(cards.answer("还有 " + (ledger.entries.size() - shown) + " 笔未展示", "仅显示最近 50 笔；顶部合计包含全部已识别记录。"), 12);
        }
        add(cards.privacy("仅依据短信自动识别 · 非完整账单 · 点卡片看原文"), 14);
        safeContext = "本月本机已识别收支笔数：收入类（含退款）" + ledger.incomeCount
                + " 笔，支出 " + ledger.expenseCount + " 笔；还款回执 " + ledger.repaymentCount
                + " 笔未计入合计；具体金额、余额、尾号和短信原文均未随此上下文发送。";
        setBusy(false);
    }

    private void renderCleanup(LocalLoaded loaded) {
        body.removeAllViews();
        body.setGravity(Gravity.TOP);
        add(cards.question(loaded.question), 6);
        Report report = loaded.report;
        Report.Bucket otp = report.groups.get(Report.Kind.OTP);
        Report.Bucket ads = report.groups.get(Report.Kind.ADS);
        int otpCount = otp == null ? 0 : otp.count;
        int adsCount = ads == null ? 0 : ads.count;
        int total = otpCount + adsCount;
        if (total == 0) {
            add(cards.answer("未发现可清理候选", "仅在本机识别验证码与疑似推广短信；不会自动删除。"), 18);
            safeContext = "本机清理候选 0 条；未删除任何短信。";
            setBusy(false);
            return;
        }
        add(cards.answer("发现 " + total + " 条可清理候选", "仅作候选，不自动删除。点开明细后由你勾选并确认删除。"), 18);
        if (otp != null) {
            add(cards.candidate("验证码短信", otp.count + " 条 · 仅作候选",
                    "最新 " + ParcelParser.timeLabel(otp.latest, loaded.now, loaded.zone),
                    () -> openCleanup(Report.Kind.OTP, report)), 10);
        }
        if (ads != null) {
            add(cards.candidate("疑似推广短信", ads.count + " 条 · 仅作候选",
                    "最新 " + ParcelParser.timeLabel(ads.latest, loaded.now, loaded.zone),
                    () -> openCleanup(Report.Kind.ADS, report)), 10);
        }
        add(cards.privacy("需手动确认清理 · 模型不能执行删除或发送"), 14);
        safeContext = "本机清理候选：验证码 " + otpCount + " 条，疑似推广 " + adsCount
                + " 条。未删除任何短信；模型没有删除或发送短信的能力。";
        setBusy(false);
    }

    private void openCleanup(Report.Kind kind, Report report) {
        if (details != null || busy) return;
        if (!SmsInbox.canRead(this)) {
            hint("短信权限不可用，请授权后重试");
            return;
        }
        // Reuse the existing report detail: long-press / check rows, then its delete confirmation.
        details = new MessageDialog(this, worker, report, kind, p, () -> {
            if (isDestroyed() || isFinishing()) return;
            if (current == Kind.CLEANUP) runLocal(Kind.CLEANUP, question, false);
        });
        details.setOnDismissListener(d -> {
            if (details == d) details = null;
        });
        details.show();
    }

    // ---------- model readiness and preview ----------

    private ModelCheck checkModelReady() {
        String problem = config.configurationProblem();
        if (problem != null) return new ModelCheck(false, problem, "打开模型设置");
        String key;
        try {
            key = vault.loadKey(config.provider().id, config.baseUrl());
        } catch (RuntimeException bad) {
            key = null;
        }
        if (key == null || key.isEmpty())
            return new ModelCheck(false, "尚未保存 API Key，未发送模型请求。请先在 AI 模型设置中填写并测试连接。", "打开模型设置");
        UsageLedger.Summary usage = usageStore.currentSummary(System.currentTimeMillis());
        UsageLedger.BudgetState state = UsageLedger.budgetState(usage, config.budget());
        if (state == UsageLedger.BudgetState.ZERO)
            return new ModelCheck(false, "本月预算为 ¥0.00（零预算），未发送模型请求。", "打开用量设置");
        if (state == UsageLedger.BudgetState.UNPRICED)
            return new ModelCheck(false, "本月用量含未计价部分（旧版汇总、未配置费率或缺用量响应），无法确认预算；未发送新请求。可在用量设置中查看明细或调整预算。", "打开用量设置");
        if (state == UsageLedger.BudgetState.REACHED)
            return new ModelCheck(false, "本月估算费用上限已达到预算，未发送新的模型请求。", "打开用量设置");
        BigDecimal budget = null;
        try {
            budget = UsageLedger.optionalAmount(config.budget(), true);
        } catch (IllegalArgumentException ignored) {}
        if (budget != null && usageStore.quoteFor(config.provider(), config.model()) == null)
            return new ModelCheck(false, "已设置每月预算，但当前模型没有可用费率，无法估算新请求；请设置当前模型的三项自定义费率，或清除预算。", "打开用量设置");
        return new ModelCheck(true, null, null);
    }

    private TextView previewLine(LinearLayout layout, String value, int size, int color) {
        TextView line = new TextView(this);
        line.setText(value);
        line.setTextColor(color);
        line.setTextSize(size);
        line.setLineSpacing(dp(3), 1f);
        line.setPadding(0, dp(5), 0, dp(5));
        layout.addView(line, MATCH_PARENT, WRAP_CONTENT);
        return line;
    }

    private void showPreviewDialog(PromptBuilder.Prepared prompt, Runnable onConfirm, Runnable onCancel) {
        ModelCatalog.Provider provider = config.provider();
        String endpoint;
        try {
            endpoint = ModelGateway.endpointUrl(provider, config.baseUrl());
        } catch (IllegalArgumentException bad) {
            endpoint = config.baseUrl();
        }
        boolean summary = current == Kind.SUMMARY;
        ScrollView panel = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(10), dp(24), dp(6));
        panel.addView(content);
        final String previewModel = config.model();
        final String previewBase = config.baseUrl();
        String host = Uri.parse(endpoint).getHost();
        previewLine(content, currentModelLabel() + " · " + host, 13, p.accent);
        String title = SmsSanitizer.redactFreeText(question, config.maskPhone(), true);
        TextView questionTitle = previewLine(content, title, 18, p.ink);
        questionTitle.setMaxLines(3);
        questionTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (summary) {
            previewLine(content, summaryPayload.range + "\n匹配 " + summaryPayload.total
                    + " 条，将发送 " + summaryPayload.included + " 条脱敏正文", 15, p.ink);
            previewLine(content, "保留金额、卡号尾号和地点，隐藏长号码和取件码，跳过验证码正文。", 13, p.secondary);
        } else {
            previewLine(content, "发送问题和当前页面的统计信息，不附短信正文。", 13, p.secondary);
        }
        TextView toggle = previewLine(content, "查看完整请求  ›", 15, p.accent);
        toggle.setMinHeight(dp(48));
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        TextView full = previewLine(content, "POST " + endpoint + "\n" + provider.label + " / " + config.model()
                + "\n\n系统提示词\n" + prompt.system + "\n\n用户消息\n" + prompt.user, 14, p.ink);
        full.setVisibility(View.GONE);
        toggle.setOnClickListener(v -> {
            boolean expand = full.getVisibility() != View.VISIBLE;
            full.setVisibility(expand ? View.VISIBLE : View.GONE);
            toggle.setText(expand ? "收起完整请求  ⌃" : "查看完整请求  ›");
        });
        AlertDialog dialog = dialogBuilder().setTitle("发送前预览").setView(panel)
                .setNegativeButton("取消", null).setPositiveButton("发送", null).create();
        final boolean[] handled = {false};
        dialog.setOnDismissListener(d -> {
            if (previewDialog == d) previewDialog = null;
            if (!handled[0]) {
                handled[0] = true;
                onCancel.run();
            }
        });
        dialog.setOnCancelListener(d -> {
            if (!handled[0]) {
                handled[0] = true;
                onCancel.run();
            }
        });
        dialog.show();
        tintDialogButtons(dialog);
        previewDialog = dialog;
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            if (handled[0]) return;
            handled[0] = true;
            dialog.dismiss();
            onCancel.run();
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (handled[0]) return;
            handled[0] = true;
            dialog.dismiss();
            if (!previewModel.equals(config.model()) || !previewBase.equals(config.baseUrl())
                    || !provider.id.equals(config.providerId())) {
                onCancel.run();
                hint("模型设置有变，请重新预览");
                return;
            }
            onConfirm.run();
        });
    }

    private String completionMeta(ModelGateway.Completion completion, String usedLabel) {
        StringBuilder meta = new StringBuilder(usedLabel);
        if (completion.usage != null) {
            meta.append(" · 输入 ").append(UsageLedger.tokens(completion.usage.inputTokens))
                    .append("（命中 ").append(UsageLedger.tokens(completion.usage.cachedTokens))
                    .append("） · 输出 ").append(UsageLedger.tokens(completion.usage.outputTokens)).append(" tokens");
            UsageLedger.Record record = completion.record;
            if (record != null && record.priced) {
                meta.append(" · 估算 ").append(UsageLedger.formatRange(record.costLowNanos, record.costHighNanos));
            } else {
                meta.append(" · 费用未知（未计价）");
            }
        } else {
            meta.append(" · 响应未返回用量，本次未计入 tokens，费用未知");
        }
        if (completion.truncated) meta.append(" · 回答可能被截断");
        return meta.toString();
    }

    // ---------- today summary ----------

    private void drawSummary(LocalLoaded loaded, String phaseTitle, String phaseSubtitle,
                             String buttonLabel, Runnable buttonAction, String answer, String meta) {
        body.removeAllViews();
        body.setGravity(Gravity.TOP);
        add(cards.question(loaded.question), 6);
        if (answer != null && !answer.isEmpty()) {
            add(cards.answer("短信摘要", loaded.payload.range + " · 已分析 " + loaded.payload.included + " 条"), 18);
        } else {
            add(cards.answer("匹配 " + loaded.payload.total + " 条短信", loaded.payload.range + " · 可分析 " + loaded.payload.included + " 条"), 18);
        }
        if (phaseTitle != null) {
            add(cards.answer(phaseTitle, phaseSubtitle), 18);
            if (buttonLabel != null && buttonAction != null)
                add(cards.button(buttonLabel, buttonAction), 10);
        }
        if (answer != null && !answer.isEmpty()) add(cards.response(answer, meta), 18);
        if (answer != null && !answer.isEmpty()) add(cards.privacy("摘要基于脱敏正文"), 14);
    }

    private void beginSummaryAi(int token) {
        if (!current(token, Kind.SUMMARY) || summaryLoaded == null) return;
        LocalLoaded loaded = summaryLoaded;
        setBusy(true);
        summaryPayload = loaded.payload;
        summaryPrompt = PromptBuilder.summary(summaryPayload, config.prompt(), config.maskPhone(), config.filterOtp());
        safeContext = "";
        ModelCheck check = checkModelReady();
        if (!check.ok) {
            lastAnswer = "";
            lastAnswerMeta = "";
            drawSummary(loaded, "尚未发送到模型", check.message, check.actionLabel, this::settings, null, null);
            setBusy(false);
            return;
        }
        if (config.previewBeforeSend()) {
            drawSummary(loaded, null, null, null, null, null, null);
            showPreviewDialog(summaryPrompt,
                    () -> {
                        if (current(token, Kind.SUMMARY) && busy && summaryPrompt != null)
                            sendSummary(token, loaded, summaryPrompt);
                    },
                    () -> {
                        if (!current(token, Kind.SUMMARY)) return;
                        setBusy(false);
                        drawSummary(loaded, "已取消发送", "没有发起模型请求，也未产生 tokens。", "重新生成摘要",
                                () -> runLocal(Kind.SUMMARY, loaded.question, loaded.recordHistory), null, null);
                    });
        } else {
            sendSummary(token, loaded, summaryPrompt);
        }
    }

    private boolean failPrecondition(Kind kind, String question, LocalLoaded loaded) {
        ModelCheck check = checkModelReady();
        if (check.ok) return false;
        setBusy(false);
        if (kind == Kind.SUMMARY)
            drawSummary(loaded, "尚未发送到模型", check.message, check.actionLabel, this::settings, null, null);
        else
            drawAsk(question, "尚未发送到模型", check.message, check.actionLabel, this::settings, null, null);
        return true;
    }

    private void sendSummary(int token, LocalLoaded loaded, PromptBuilder.Prepared prompt) {
        if (!current(token, Kind.SUMMARY) || !busy) return;
        if (failPrecondition(Kind.SUMMARY, loaded.question, loaded)) return;
        ModelCatalog.Provider provider = config.provider();
        String model = config.model();
        String base = config.baseUrl();
        String key;
        try {
            key = vault.loadKey(provider.id, base);
        } catch (RuntimeException bad) {
            key = null;
        }
        if (key == null || key.isEmpty()) {
            setBusy(false);
            drawSummary(loaded, "尚未发送到模型", "未取得 API Key，未发起请求。请到 AI 模型设置重新填写并测试连接。",
                    "打开模型设置", this::settings, null, null);
            return;
        }
        final String apiKey = key;
        final String usedLabel = modelLabel(provider, model);
        drawSummary(loaded, "正在生成摘要…", "已发送脱敏内容，等待模型响应。", null, null, null, null);
        worker.execute(() -> {
            ModelGateway.Completion completion;
            try {
                completion = gateway.complete(provider, base, model, apiKey, prompt.system, prompt.user,
                        usageStore, System::currentTimeMillis);
            } catch (RuntimeException bad) {
                completion = new ModelGateway.Completion(false, null, null, "请求失败，未取得结果；未自动重试。", null, false);
            }
            final ModelGateway.Completion finished = completion;
            runOnUiThread(() -> {
                if (!current(token, Kind.SUMMARY)) return;
                setBusy(false);
                if (finished.ok) {
                    String meta = completionMeta(finished, usedLabel);
                    lastAnswer = finished.text;
                    lastAnswerMeta = meta;
                    safeContext = loaded.payload.range + "，共 " + loaded.payload.total
                            + " 条短信。分类统计：" + loaded.payload.categoriesLine;
                    drawSummary(loaded, null, null, null, null, finished.text, meta);
                    if (loaded.recordHistory)
                        history.record(Kind.SUMMARY.name(), loaded.question, finished.text, meta);
                } else {
                    lastAnswer = "";
                    lastAnswerMeta = "";
                    drawSummary(loaded, "AI 总结失败", finished.error, "重试 AI 总结",
                            () -> runLocal(Kind.SUMMARY, loaded.question, loaded.recordHistory), null, null);
                }
            });
        });
    }

    // ---------- free-form question and follow-up ----------

    private void drawAsk(String text, String phaseTitle, String phaseSubtitle,
                         String buttonLabel, Runnable buttonAction, String answer, String meta) {
        body.removeAllViews();
        body.setGravity(Gravity.TOP);
        add(cards.question(text), 6);
        if (phaseTitle != null) {
            add(cards.answer(phaseTitle, phaseSubtitle), 18);
            if (buttonLabel != null && buttonAction != null) add(cards.button(buttonLabel, buttonAction), 10);
        }
        if (answer != null && !answer.isEmpty()) add(cards.response(answer, meta), 18);
        if (answer != null && !answer.isEmpty()) add(cards.privacy("模型仅输出文字建议 · 不能发送或删除短信"), 14);
    }

    private void runAsk(String text, boolean recordHistory) {
        if (busy) return;
        final int token = ++generation;
        pendingPermissionKind = null;
        pendingPermissionQuestion = null;
        pendingPermissionHistory = false;
        historyReadOnly = false;
        current = Kind.ASK;
        question = text;
        lastAnswer = "";
        lastAnswerMeta = "";
        header();
        input.setHint("继续提问…");
        updatePrivacy();
        drawAsk(text, "正在准备提问…", "先检查模型设置与隐私规则。", null, null, null, null);
        setBusy(true);
        final PromptBuilder.Prepared prompt = PromptBuilder.ask(text, safeContext, config.prompt(),
                config.maskPhone(), config.filterOtp());
        ModelCheck check = checkModelReady();
        if (!check.ok) {
            drawAsk(text, "尚未发送到模型", check.message, check.actionLabel, this::settings, null, null);
            setBusy(false);
            scrollTop();
            return;
        }
        if (config.previewBeforeSend()) {
            drawAsk(text, "等待确认发送内容", "发送前预览已开启，尚未发起网络请求。", null, null, null, null);
            showPreviewDialog(prompt,
                    () -> {
                        if (current(token, Kind.ASK) && busy) sendAsk(token, text, prompt, recordHistory);
                    },
                    () -> {
                        if (!current(token, Kind.ASK)) return;
                        setBusy(false);
                        drawAsk(text, "已取消发送", "未发起模型请求，也未产生 tokens。", "重新提问",
                                () -> runAsk(text, recordHistory), null, null);
                    });
        } else {
            sendAsk(token, text, prompt, recordHistory);
        }
        scrollTop();
    }

    private void sendAsk(int token, String text, PromptBuilder.Prepared prompt, boolean recordHistory) {
        if (!current(token, Kind.ASK) || !busy) return;
        if (failPrecondition(Kind.ASK, text, null)) return;
        ModelCatalog.Provider provider = config.provider();
        String model = config.model();
        String base = config.baseUrl();
        String key;
        try {
            key = vault.loadKey(provider.id, base);
        } catch (RuntimeException bad) {
            key = null;
        }
        if (key == null || key.isEmpty()) {
            setBusy(false);
            drawAsk(text, "尚未发送到模型", "未取得 API Key，未发起请求。请到 AI 模型设置重新填写并测试连接。",
                    "打开模型设置", this::settings, null, null);
            return;
        }
        final String apiKey = key;
        final String usedLabel = modelLabel(provider, model);
        drawAsk(text, "正在等待模型回复…", "已发送确认后的内容，等待响应。", null, null, null, null);
        worker.execute(() -> {
            ModelGateway.Completion completion;
            try {
                completion = gateway.complete(provider, base, model, apiKey, prompt.system, prompt.user,
                        usageStore, System::currentTimeMillis);
            } catch (RuntimeException bad) {
                completion = new ModelGateway.Completion(false, null, null, "请求失败，未取得结果；未自动重试。", null, false);
            }
            final ModelGateway.Completion finished = completion;
            runOnUiThread(() -> {
                if (!current(token, Kind.ASK)) return;
                setBusy(false);
                if (finished.ok) {
                    String meta = completionMeta(finished, usedLabel);
                    lastAnswer = finished.text;
                    lastAnswerMeta = meta;
                    drawAsk(text, null, null, null, null, finished.text, meta);
                    if (recordHistory) history.record(Kind.ASK.name(), text, finished.text, meta);
                } else {
                    lastAnswer = "";
                    lastAnswerMeta = "";
                    drawAsk(text, "模型回复失败", finished.error, "重试本次提问",
                            () -> runAsk(text, recordHistory), null, null);
                }
            });
        });
    }

    // ---------- history and state restoration ----------

    private void showHistory() {
        if (busy) {
            hint("正在处理，请稍候");
            return;
        }
        List<ConversationHistory.Entry> entries = history.list();
        if (entries.isEmpty()) {
            hint("暂无历史记录");
            return;
        }
        String[] labels = new String[entries.size()];
        DateTimeFormatter format = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault());
        for (int i = 0; i < entries.size(); i++) {
            ConversationHistory.Entry entry = entries.get(i);
            Kind kind = parseKind(entry.kind);
            String q = AssistantIntents.localQuery(kind)
                    ? defaultQuestion(kind)
                    : entry.question.trim().replaceAll("\\s+", " ");
            if (q.length() > 22) q = q.substring(0, 21) + "…";
            if (q.isEmpty()) q = defaultQuestion(kind);
            labels[i] = format.format(Instant.ofEpochMilli(entry.at)) + " · " + q;
        }
        AlertDialog dialog = dialogBuilder().setTitle("历史记录").setItems(labels, null)
                .setNegativeButton("关闭", null).setNeutralButton("清空历史", null).create();
        dialog.show();
        tintDialogButtons(dialog);
        historyDialog = dialog;
        dialog.getListView().setOnItemClickListener((parent, view, position, id) -> {
            dialog.dismiss();
            if (busy || isDestroyed() || isFinishing()) return;
            replay(entries.get(position));
        });
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            history.clear();
            dialog.dismiss();
            hint("历史记录已清空");
        });
        dialog.setOnDismissListener(d -> {
            if (historyDialog == d) historyDialog = null;
        });
    }

    private static Kind parseKind(String name) {
        if (name == null) return null;
        try {
            return Kind.valueOf(name);
        } catch (IllegalArgumentException bad) {
            return null;
        }
    }

    private void replay(ConversationHistory.Entry entry) {
        Kind kind = parseKind(entry.kind);
        if (!entry.answer.isEmpty()) {
            if (kind == null || kind == Kind.HOME) kind = Kind.ASK;
            generation++;
            renderStoredAnswer(entry.question, entry.answer, entry.meta, kind);
            return;
        }
        if (kind == null) return;
        final Kind replayKind = kind;
        String q = entry.question == null ? "" : entry.question.trim();
        if (AssistantIntents.localQuery(kind)) q = defaultQuestion(kind);
        else if (q.isEmpty()) q = defaultQuestion(kind);
        if (q.isEmpty()) q = "历史记录";
        final String displayQuestion = q;
        if (kind == Kind.SUMMARY || kind == Kind.ASK) {
            String actionLabel = kind == Kind.SUMMARY ? "重新生成摘要" : "重新提问";
            renderHistoryStub(kind, displayQuestion, "未完成",
                    "这条历史没有保存到回答，可能当时已取消、失败或尚未配置模型。打开历史不会自动发送，也不会产生费用。",
                    actionLabel, () -> {
                        if (busy) return;
                        if (replayKind == Kind.SUMMARY) runLocal(Kind.SUMMARY, displayQuestion, true);
                        else runAsk(displayQuestion, true);
                    });
        } else if (AssistantIntents.local(kind)) {
            String actionLabel = kind == Kind.PARCELS ? "重新查询快递"
                    : kind == Kind.LEDGER ? "重新查询收支" : "重新查找清理候选";
            renderHistoryStub(kind, displayQuestion, "本地查询历史",
                    "历史只保存查询类型与时间；快递地点/取件码、收支金额和清理明细不会写入历史。打开历史不会自动查询或发送。",
                    actionLabel, () -> {
                        if (!busy) runLocal(replayKind, displayQuestion, false);
                    });
        }
    }

    private void renderHistoryStub(Kind kind, String displayQuestion, String title, String message,
                                   String actionLabel, Runnable action) {
        generation++;
        setBusy(false);
        current = kind;
        question = displayQuestion;
        safeContext = "";
        lastAnswer = "";
        lastAnswerMeta = "";
        historyReadOnly = true;
        pendingPermissionKind = null;
        pendingPermissionQuestion = null;
        pendingPermissionHistory = false;
        header();
        input.setHint("继续提问…");
        updatePrivacy();
        body.removeAllViews();
        body.setGravity(Gravity.TOP);
        add(cards.question(displayQuestion), 6);
        add(cards.answer(title, message), 18);
        add(cards.button(actionLabel, action), 10);
        add(cards.privacy("历史记录 · 只读；打开本页未发起任何网络请求"), 14);
        scrollTop();
    }

    private void renderStoredAnswer(String text, String answer, String meta, Kind kind) {
        setBusy(false);
        current = kind;
        question = text;
        safeContext = "";
        lastAnswer = answer;
        lastAnswerMeta = meta;
        historyReadOnly = true;
        pendingPermissionKind = null;
        pendingPermissionQuestion = null;
        pendingPermissionHistory = false;
        header();
        input.setHint("继续提问…");
        updatePrivacy();
        body.removeAllViews();
        body.setGravity(Gravity.TOP);
        add(cards.question(text), 6);
        add(cards.response(answer, meta), 18);
        add(cards.privacy("历史回答 · 未重新请求模型"), 14);
        scrollTop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("busy", busy);
        state.putBoolean("permission_requested", permissionRequested);
        state.putBoolean("history_readonly", historyReadOnly);
        state.putString("intent", current.name());
        state.putString("question", question);
        state.putString("answer", lastAnswer);
        state.putString("meta", lastAnswerMeta);
        state.putString("draft", input == null ? "" : input.getText().toString());
        super.onSaveInstanceState(state);
    }

    private void restoreState(Bundle saved) {
        permissionRequested = saved.getBoolean("permission_requested", false);
        Kind restored = parseKind(saved.getString("intent", Kind.HOME.name()));
        if (restored == null) restored = Kind.HOME;
        String restoredQuestion = saved.getString("question", "");
        String restoredAnswer = saved.getString("answer", "");
        String restoredMeta = saved.getString("meta", "");
        boolean wasBusy = saved.getBoolean("busy", false);
        boolean restoredHistory = saved.getBoolean("history_readonly", false);
        if (wasBusy) {
            // Never replay a paid request or clear a request whose usage may already have been billed.
            goHome();
            hint("界面已重建，未自动重发请求；请重新操作。");
            return;
        }
        if (restoredHistory || (restored != Kind.HOME && restoredAnswer != null && !restoredAnswer.isEmpty())) {
            if (restored == Kind.HOME) {
                goHome();
                return;
            }
            if (restoredAnswer != null && !restoredAnswer.isEmpty()) {
                renderStoredAnswer(restoredQuestion, restoredAnswer, restoredMeta, restored);
                return;
            }
            replay(new ConversationHistory.Entry(restored.name(), restoredQuestion, "", "", 0));
            return;
        }
        if (restored == Kind.PARCELS || restored == Kind.LEDGER || restored == Kind.CLEANUP) {
            runLocal(restored, restoredQuestion, false);
            return;
        }
        goHome();
    }

    // ---------- lifecycle ----------

    @Override protected void onResume() {
        super.onResume();
        Skin skin = new Skin(this);
        if (skin.revision() != revision || skin.dark() != p.dark) {
            recreate();
            return;
        }
        refreshModelChip();
        if (current != Kind.HOME) header();
        updatePrivacy();
        if (pendingPermissionKind != null && !busy && SmsInbox.canRead(this)) {
            Kind kind = pendingPermissionKind;
            String q = pendingPermissionQuestion;
            boolean record = pendingPermissionHistory;
            pendingPermissionKind = null;
            pendingPermissionQuestion = null;
            runLocal(kind, q, record);
        }
    }

    @Override protected void onStop() {
        if (details != null) {
            details.dismiss();
            details = null;
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        generation++;
        if (previewDialog != null) previewDialog.dismiss();
        if (originalDialog != null) originalDialog.dismiss();
        if (historyDialog != null) historyDialog.dismiss();
        if (details != null) details.dismiss();
        // Let an already-sent request finish so gateway's usage response is not lost; its UI callbacks
        // are ignored by the generation guard. No queued work is allowed to start after shutdown().
        worker.shutdown();
        super.onDestroy();
    }
}
