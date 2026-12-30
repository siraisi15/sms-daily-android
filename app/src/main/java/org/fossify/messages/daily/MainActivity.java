package org.fossify.messages.daily;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final String SMS = Manifest.permission.READ_SMS;
    private Skin skin;
    private Palette colors;
    private int revision;
    private Navigation navigation;
    private Report current;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView range, number, latest, state;
    private Button action, settings;
    private LinearLayout summary;
    private MessageDialog details;
    private final Button[] periods = new Button[3];
    private final String[] names = {"今天","昨天","近 7 天"};
    private int mode;
    private TextView heading;
    private boolean requested, busy, hasPermission;
    private PullRefreshLayout pull;
    private int generation;

    private int dp(int n) { return Math.round(getResources().getDisplayMetrics().density * n); }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private <T extends View> T place(LinearLayout parent, T v, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(gap);
        parent.addView(v, lp);
        return v;
    }

    private TextView label(LinearLayout parent, String value, int size, int color, int gap) {
        TextView v = place(parent, new TextView(this), gap);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setLineSpacing(0, 1.12f);
        return v;
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        skin=new Skin(this);
        colors=skin.palette();
        revision=skin.revision();
        Skin.bars(getWindow(),colors);
        ScrollView scroll = new ScrollView(this);
        pull=new PullRefreshLayout(this,colors,scroll,() -> read(true));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(28), dp(22), dp(92));
        scroll.addView(page);
        LinearLayout headingRow=place(page,new LinearLayout(this),0);
        headingRow.setGravity(Gravity.CENTER_VERTICAL);
        headingRow.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        headingRow.setMinimumHeight(dp(48));
        TextView appTitle=label(headingRow,"短信日报",30,colors.ink,0);
        appTitle.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        appTitle.setTypeface(Typeface.DEFAULT_BOLD);
        headingRow.addView(new Glyph(this,Glyph.GEAR,colors.accent,22),dp(44),dp(44));
        headingRow.setContentDescription("短信日报，打开皮肤设置");
        headingRow.setFocusable(true);
        headingRow.setOnClickListener(v -> startActivity(new Intent(this,SkinActivity.class)));
        label(page, "本机收件箱    /    普通 SMS    ·    v0.5", 14, colors.secondary, 4);
        mode = saved == null ? 0 : saved.getInt("mode",0);
        LinearLayout tabs = place(page,new LinearLayout(this),18);
        for(int i=0;i<3;i++){
            final int selected=i;
            Button b=periods[i]=new Button(this);
            b.setText(names[i]);
            b.setTextSize(16);
            b.setStateListAnimator(null);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
            if(i>0) lp.leftMargin=dp(6);
            tabs.addView(b,lp);
            b.setOnClickListener(v -> {
                mode=selected;
                if(allowed()) read(); else reset();
            });
        }
        LinearLayout card = place(page, new LinearLayout(this), 14);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(shape(colors.hero, 24));
        card.setPadding(dp(20),dp(22),dp(20),dp(23));
        LinearLayout totals=place(card,new LinearLayout(this),0);
        totals.setGravity(Gravity.CENTER_VERTICAL);
        heading=label(totals,"今天收到",23,Palette.text(colors.hero),0);
        heading.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        number=label(totals,"—",40,Palette.text(colors.hero),0);
        number.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        LinearLayout info=place(card,new LinearLayout(this){
            @Override protected void onMeasure(int w, int h) {
                // Allow a second line on narrow screens or when the user enlarges text.
                float need=range.getPaint().measureText(range.getText().toString())+
                        latest.getPaint().measureText(latest.getText().toString())+dp(10);
                setOrientation(need>MeasureSpec.getSize(w) ? VERTICAL : HORIZONTAL);
                super.onMeasure(w,h);
            }
        },15);
        range=label(info,"",15,Palette.text(colors.hero),0);
        range.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        latest=label(info,"",15,Palette.text(colors.hero),0);
        latest.setGravity(Gravity.END);
        latest.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        state = label(page, "", 16, colors.ink, 22);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        action = place(page, new Button(this), 18);
        action.setTextColor(Palette.text(colors.hero));
        action.setBackground(shape(colors.hero, 16));
        action.setMinHeight(dp(54));
        action.setOnClickListener(v -> {
            if (allowed()) read();
            else {
                requested = true;
                requestPermissions(new String[]{SMS}, 1);
            }
        });
        settings = place(page, new Button(this), 8);
        settings.setText("打开应用权限设置");
        settings.setTextColor(colors.tint(colors.pill));
        settings.setBackground(shape(colors.pill, 16));
        settings.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));
        summary=place(page,new LinearLayout(this),0);
        summary.setOrientation(LinearLayout.VERTICAL);
        label(page, "数据用途", 16, colors.ink, 26).setTypeface(Typeface.DEFAULT_BOLD);
        label(page, "授权后，打开首页、切换日期或下拉刷新时，在本机分类所选时段的收件短信。点开分类可查看发件人、接收时间和原文。验证码类短信默认折叠。日报在本机处理短信。", 14, colors.secondary, 7);
        label(page, "查看日报无需设为默认短信应用。长按明细可多选短信。删除需要默认短信权限，确认后会从手机永久删除。", 14, colors.secondary, 10);
        FrameLayout root=new FrameLayout(this);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(colors.background);
        root.addView(pull,-1,-1);
        navigation=new Navigation(this,colors,0,() -> scroll.smoothScrollTo(0,0),() -> {
            openMessages();
        });
        root.addView(navigation,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        scroll.setOnScrollChangeListener((v,x,y,ox,oy) -> navigation.onScroll(y));
        setContentView(root);
        requested = saved != null && saved.getBoolean("requested");
        if (allowed()) read(); else reset();
    }

    private boolean allowed() { return checkSelfPermission(SMS) == PackageManager.PERMISSION_GRANTED; }

    private void showRange(Report report) {
        DateTimeFormatter day=DateTimeFormatter.ofPattern(mode==2?"MM/dd":"MM月dd日").withZone(report.zone);
        String from=day.format(Instant.ofEpochMilli(report.start));
        range.setText(mode==2 ? from+" – "+day.format(Instant.ofEpochMilli(report.end)) : from);
    }

    private void reset() {
        generation++;
        current=null;
        busy=false;
        pull.allowPull(false);
        hasPermission=allowed();
        summary.removeAllViews();
        heading.setText(names[mode]+"收到");
        for (int i=0;i<periods.length;i++) {
            periods[i].setSelected(i==mode);
            periods[i].setEnabled(true);
            periods[i].setTextColor(i==mode ? colors.tint(colors.pill) : Palette.muted(colors.tab));
            periods[i].setBackground(shape(i==mode ? colors.pill : colors.tab,14));
            periods[i].setTypeface(i==mode ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        number.setText("—");
        showRange(new Report(System.currentTimeMillis(),ZoneId.systemDefault(),mode));
        latest.setText("");
        action.setVisibility(hasPermission ? View.GONE : View.VISIBLE);
        settings.setVisibility(!hasPermission && requested ? View.VISIBLE : View.GONE);
        state.setVisibility(hasPermission ? View.GONE : View.VISIBLE);
        if (!hasPermission) {
            action.setText("授权并生成" + names[mode] + "的日报");
            state.setText(!requested ? "尚未授权，未读取短信。" : shouldShowRequestPermissionRationale(SMS)
                    ? "已拒绝短信权限，未读取短信。" : "未获得权限。若没有授权弹窗，请检查应用权限或系统安装限制。");
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (revision!=skin.revision() || skin.dark()!=colors.dark) { recreate(); return; }
        if (navigation!=null) navigation.show(true);
        if (!allowed()) reset();
        else if (!hasPermission) read();
    }

    private void openMessages() {
        Intent intent = new Intent(this, org.fossify.messages.activities.MainActivity.class);
        // Reuse the two single page instances instead of stacking copies on every switch.
        intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(intent);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("mode",mode); out.putBoolean("requested", requested);
        super.onSaveInstanceState(out);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 1 && allowed()) read();
        else reset();
    }

    private void read() { read(false); }

    private void read(boolean fromPull) {
        if (!allowed()) { reset(); return; }
        if (busy) return;
        if (!fromPull) {
            reset();
            latest.setText("正在读取…");
        }
        busy=true;
        final int selected=mode;
        for(Button b:periods) b.setEnabled(false);
        final int token=++generation;
        worker.execute(() -> {
            Report r = new Report(System.currentTimeMillis(), ZoneId.systemDefault(),selected);
            try (Cursor c = getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI,
                    new String[]{Telephony.Sms.DATE, Telephony.Sms.BODY, Telephony.Sms._ID},
                    "date >= ? AND date <= ?", new String[]{Long.toString(r.start), Long.toString(r.end)},
                    "date DESC, _id DESC")) {
                if (c == null) throw new IllegalStateException();
                while (c.moveToNext()) {
                    long time = c.getLong(0);
                    r.add(c.getLong(2), time, c.getString(1));
                }
            } catch (SecurityException blocked) {
                finishRead(token, null, "系统拒绝访问收件箱，请检查短信权限及安装渠道限制。");
                return;
            } catch (RuntimeException failure) {
                finishRead(token, null, "查询失败，未取得统计结果，请重试。");
                return;
            }
            finishRead(token, r, null);
        });
    }

    private void finishRead(int token, Report r, String error) {
        runOnUiThread(() -> {
            if (isDestroyed() || isFinishing() || token != generation) return;
            if (!allowed()) { reset(); return; }
            busy=false;
            pull.finish();
            pull.allowPull(true);
            for(Button b:periods) b.setEnabled(true);
            summary.removeAllViews();
            state.setVisibility(View.GONE);
            action.setVisibility(View.GONE);
            settings.setVisibility(View.GONE);
            current=r;
            if (error!=null) {
                number.setText("—");
                latest.setText("");
                state.setText(error);
                state.setVisibility(View.VISIBLE);
                action.setText("重新读取");
                action.setVisibility(View.VISIBLE);
                settings.setVisibility(View.VISIBLE);
                return;
            }
            number.setText(r.count+" 条");
            showRange(r);
            if (r.count==0) {
                latest.setText("暂无短信");
                state.setText("所选时段未查到普通短信。若与系统收件箱不符，请检查隐私保护设置。");
                state.setVisibility(View.VISIBLE);
            } else {
                DateTimeFormatter clock=DateTimeFormatter.ofPattern(mode==2?"MM/dd HH:mm":"HH:mm:ss").withZone(r.zone);
                latest.setText("最新 "+clock.format(Instant.ofEpochMilli(r.latest))+"  ·  "+r.category);
                render(r);
            }
        });
    }

    private void openDetails(Report r,Report.Kind k){
        if(!allowed()){reset();return;}
        if(details!=null) return;
        details=new MessageDialog(this,worker,r,k,colors,() -> read(true));
        details.setOnDismissListener(d -> { if(details==d) details=null; });
        details.show();
    }

    private void render(Report r) {
        DateTimeFormatter fmt=DateTimeFormatter.ofPattern(mode==2 ? "MM/dd HH:mm" : "HH:mm").withZone(r.zone);
        for (int section=0;section<2;section++) {
            LinearLayout panel = null;
            for (Report.Kind k:Report.Kind.values()) {
                Report.Bucket g=r.groups.get(k);
                if (g==null || (section==0)!=(k.task!=null)) continue;
                if (panel==null) {
                    label(summary,section==0 ? "优先查看" : "其他短信",20,colors.ink,22).setTypeface(Typeface.DEFAULT_BOLD);
                    panel=place(summary,new LinearLayout(this),10);
                    panel.setOrientation(LinearLayout.VERTICAL);
                    panel.setBackground(shape(section==0 ? colors.priority : colors.surface,18));
                    panel.setPadding(dp(4),dp(3),dp(4),dp(3));
                } else {
                    View rule=place(panel,new View(this),0);
                    rule.setBackgroundColor(Palette.mix(section==0?colors.priority:colors.surface,Palette.text(section==0?colors.priority:colors.surface),.15));
                    rule.getLayoutParams().height=dp(1);
                }
                LinearLayout entry=place(panel,new LinearLayout(this),0);
                entry.setOrientation(LinearLayout.VERTICAL);
                entry.setPadding(dp(12),dp(15),dp(12),dp(15));
                entry.setBackground(new android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(0x22006658),null,shape(Color.WHITE,14)));
                entry.setFocusable(true);
                entry.setOnClickListener(v -> openDetails(r,k));
                int bg=section==0 ? colors.priority : colors.surface;
                LinearLayout row=place(entry,new LinearLayout(this),0);
                row.setGravity(Gravity.CENTER_VERTICAL);
                TextView name=label(row,k.title,16,Palette.text(bg),0);
                name.setTypeface(Typeface.DEFAULT_BOLD);
                name.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
                TextView n=label(row,g.count+" 条",16,colors.tint(bg),0);
                n.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
                n.setTypeface(Typeface.DEFAULT_BOLD);
                TextView chevron=label(row,"  ›",21,colors.tint(bg),0);
                chevron.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
                chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                if (k.task!=null) {
                    label(entry,k.task,14,colors.amber(bg),3);
                    if (g.count>1) {
                        Button expand=place(entry,new Button(this),6);
                        int expandBg=Palette.mix(bg,colors.amber(bg),.13);
                        expand.setBackground(shape(expandBg,12));
                        expand.setTextColor(colors.amber(expandBg));
                        expand.setText("查看全部接收时间  ＋");
                        TextView times=label(entry,"",14,Palette.text(bg),4);
                        times.setVisibility(View.GONE);
                        expand.setOnClickListener(v -> {
                            boolean show=times.getVisibility()==View.GONE;
                            if (show && times.length()==0) {
                                StringBuilder items=new StringBuilder();
                                for (long t:g.received.values()) {
                                    if (items.length()>0) items.append("    ·    ");
                                    items.append(fmt.format(Instant.ofEpochMilli(t)));
                                }
                                times.setText(items);
                            }
                            times.setVisibility(show ? View.VISIBLE : View.GONE);
                            expand.setText(show ? "收起接收时间  －" : "查看全部接收时间  ＋");
                        });
                    }
                }
                label(entry,"最近收到 "+fmt.format(Instant.ofEpochMilli(g.latest))+"   ·   "+String.join(" / ",g.reasons),13,Palette.muted(bg),4);
            }
        }
        label(summary,"每条短信只计一次。提醒可能重复或已处理，时间为接收时间。",13,colors.secondary,13);
    }

    @Override protected void onStop() {
        if (details!=null) details.dismiss();
        super.onStop();
    }

    @Override protected void onDestroy() {
        generation++;
        worker.shutdownNow();
        super.onDestroy();
    }
}
