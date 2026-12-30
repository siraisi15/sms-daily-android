package org.fossify.messages.daily;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import java.util.HashSet;
import org.fossify.commons.R;
import android.app.Dialog;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Telephony.Sms;
import android.view.*;
import android.widget.*;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;

/** Inbox selection is scoped to this report snapshot and never stored across dialogs. */
final class MessageDialog extends Dialog {
    private final Palette colors;
    private final Activity owner;
    private final ExecutorService worker;
    private final Report report;
    private final Report.Kind kind;
    private final Report.Bucket bucket;
    private final String backLabel;
    private final CancellationSignal cancel = new CancellationSignal();
    private final DateTimeFormatter stamp;
    private TextView status, title, selectedCount;
    private Button back;
    private ImageButton trash;
    private AlertDialog confirmation;
    private final HashSet<Long> selected = new HashSet<>();
    private final Runnable refreshReport;
    private boolean deleting, selectionMode;
    private CheckBox selectAll;
    private ListView list;
    private boolean newestFirst=true;

    MessageDialog(Activity owner, ExecutorService worker, Report report, Report.Kind kind, Palette colors, Runnable refreshReport) {
        super(owner, android.R.style.Theme_Material_Light_NoActionBar);
        this.colors=colors;
        this.owner=owner;
        this.refreshReport=refreshReport;
        this.worker=worker;
        this.report=report;
        this.kind=kind;
        this.backLabel=report.start==0 ? "‹  返回助手" : "‹  返回日报";
        if (kind!=null) bucket=report.groups.get(kind);
        else {
            bucket=new Report.Bucket();
            for(Report.Bucket group:report.groups.values()) bucket.received.putAll(group.received);
            bucket.count=report.count;
        }
        stamp=DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss").withZone(report.zone);
    }

    private int dp(int n) { return Math.round(getContext().getResources().getDisplayMetrics().density*n); }
    private TextView line(LinearLayout parent, int size, int color, int top) {
        TextView v=new TextView(getContext());
        v.setTextSize(size);
        v.setTextColor(color);
        v.setPadding(0,dp(top),0,0);
        v.setLineSpacing(0,1.12f);
        parent.addView(v,-1,-2);
        return v;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Skin.bars(getWindow(),colors);
        // System insets can replace a fitsSystemWindows view's padding on Android 15.
        FrameLayout safeArea=new FrameLayout(getContext());
        safeArea.setFitsSystemWindows(true);
        safeArea.setBackgroundColor(colors.background);
        LinearLayout page=new LinearLayout(getContext());
        safeArea.addView(page,-1,-1);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (Build.VERSION.SDK_INT>=29)
            page.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        page.setPadding(dp(18),dp(6),dp(18),0);
        LinearLayout actions=new LinearLayout(getContext());
        actions.setGravity(Gravity.CENTER_VERTICAL);
        page.addView(actions,-1,-2);
        back=new Button(getContext(),null,android.R.attr.borderlessButtonStyle);
        back.setText(backLabel);
        back.setTextColor(colors.accent);
        back.setTextSize(16);
        back.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        back.setPadding(0,0,dp(12),0);
        back.setMinHeight(dp(48));
        back.setOnClickListener(v -> cancel());
        actions.addView(back,-2,-2);
        selectedCount=line(actions,15,colors.accent,0);
        selectedCount.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        selectedCount.setGravity(Gravity.CENTER);
        selectedCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        trash=new ImageButton(getContext(),null,android.R.attr.borderlessButtonStyle);
        trash.setImageResource(R.drawable.ic_delete_vector);
        trash.setColorFilter(colors.dark ? 0xffff918d : 0xffba2529);
        trash.setContentDescription("删除选中短信");
        trash.setOnClickListener(v -> confirmDelete());
        trash.setVisibility(View.GONE);
        actions.addView(trash,dp(48),dp(48));
        title=line(page,25,colors.ink,4);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setText((kind==null?"收件箱":kind.title)+"  ·  "+bucket.count+" 条");
        LinearLayout toolbar=new LinearLayout(getContext());
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams barParams=new LinearLayout.LayoutParams(-1,-2);
        // Align the RTL master indicator with the LTR row indicators. Each row
        // reserves a 48dp check target inside its 17dp inset, matching the sort target.
        selectAll=new CheckBox(getContext());
        barParams.setMarginEnd(dp(17)-selectAll.getButtonDrawable().getIntrinsicWidth());
        page.addView(toolbar,barParams);
        TextView date=line(toolbar,14,colors.secondary,0);
        date.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        if(report.start==0){
            date.setText("全部收件短信 · 截至 "+DateTimeFormatter.ofPattern("MM月dd日").withZone(report.zone)
                    .format(Instant.ofEpochMilli(report.end)));
        }else{
            DateTimeFormatter day=DateTimeFormatter.ofPattern("MM月dd日").withZone(report.zone);
            String from=day.format(Instant.ofEpochMilli(report.start));
            String to=day.format(Instant.ofEpochMilli(report.end));
            date.setText(from.equals(to)?from:from+" – "+to);
        }
        selectAll.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        selectAll.setText("全选");
        selectAll.setTextSize(15);
        selectAll.setTextColor(colors.accent);
        selectAll.setButtonTintList(ColorStateList.valueOf(colors.accent));
        selectAll.setMinWidth(dp(68));
        selectAll.setVisibility(View.GONE);
        selectAll.setOnClickListener(v -> {
            if (!selectionMode || deleting) return;
            selected.clear();
            if (selectAll.isChecked()) {
                for (Message item:((Messages)list.getAdapter()).items)
                    if (!item.locked) selected.add(item.id);
            }
            updateSelection();
        });
        toolbar.addView(selectAll,-2,dp(48));
        SortButton sort=new SortButton();
        toolbar.addView(sort,dp(48),dp(48));
        status=line(page,14,colors.accent,0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText("正在读取短信…");
        list=new ListView(getContext());
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setDivider(null);
        list.setDividerHeight(dp(12));
        list.setPadding(0,dp(4),0,dp(24));
        list.setClipToPadding(false);
        list.setSaveEnabled(false);
        page.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(safeArea);
        worker.execute(this::load);
    }

    private final class SortButton extends ImageButton {
        private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        SortButton() {
            super(MessageDialog.this.getContext(),null,android.R.attr.borderlessButtonStyle);
            pen.setColor(colors.accent);
            pen.setStrokeWidth(1.9f);
            pen.setStrokeCap(Paint.Cap.ROUND);
            updateLabel();
            setOnClickListener(v -> {
                newestFirst=!newestFirst;
                updateLabel();
                if (list.getAdapter() instanceof Messages) {
                    ((Messages)list.getAdapter()).notifyDataSetChanged();
                    list.setSelection(0);
                }
                invalidate();
                announceForAccessibility(newestFirst?"最新短信在前":"最早短信在前");
            });
        }
        private void updateLabel() {
            setContentDescription(newestFirst ? "当前最新在前，点按切换为最早在前" : "当前最早在前，点按切换为最新在前");
            setTooltipText(newestFirst ? "切换为最早在前" : "切换为最新在前");
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            canvas.scale(getWidth()/48f,getHeight()/48f);
            if (!newestFirst) canvas.scale(1,-1,24,24);
            canvas.drawLine(13,17,26,17,pen);
            canvas.drawLine(13,23,22,23,pen);
            canvas.drawLine(13,29,18,29,pen);
            canvas.drawLine(31,16,31,32,pen);
            canvas.drawLine(27,28,31,32,pen);
            canvas.drawLine(35,28,31,32,pen);
            canvas.restore();
        }
    }

    private void load() {
        ArrayList<Message> items=new ArrayList<>();
        String error=null;
        // Keep the report's exact membership, including messages with identical timestamps.
        try (Cursor c=owner.getContentResolver().query(Sms.Inbox.CONTENT_URI,
                new String[]{Sms._ID,Sms.DATE,Sms.ADDRESS,Sms.BODY,Sms.THREAD_ID,Sms.LOCKED},
                "date >= ? AND date <= ?",new String[]{Long.toString(report.start),Long.toString(report.end)},
                "date DESC, _id DESC",cancel)) {
            if (c==null) throw new IllegalStateException();
            while(c.moveToNext()){
                if(cancel.isCanceled()) return;
                Long expected=bucket.received.get(c.getLong(0));
                long at=c.getLong(1);
                if(expected==null || expected.longValue()!=at) continue;
                String text=c.getString(3);
                Report.Kind actual=Report.decide(text).kind;
                if(kind!=null && actual!=kind) continue;
                items.add(new Message(c.getLong(0),c.getLong(4),at,c.getInt(5)!=0,c.getString(2),stamp.format(Instant.ofEpochMilli(at)),text,actual));
            }
        } catch (OperationCanceledException ignored) {
            return;
        } catch (SecurityException denied) {
            error="短信访问受限，请返回检查权限。";
        } catch (RuntimeException failed) {
            error="读取失败，请返回日报后重试。";
        }
        final String problem=error;
        owner.runOnUiThread(() -> {
            if (cancel.isCanceled() || !isShowing() || owner.isDestroyed()) return;
            if (problem!=null) { status.setText(problem); return; }
            if (items.size()!=bucket.count)
                status.setText("当前可查看 "+items.size()+" 条，收件箱可能有变化，请返回刷新。");
            else if (kind==Report.Kind.OTP) status.setText("点按下方按钮可查看或隐藏单条原文。");
            else status.setVisibility(View.GONE);
            list.setAdapter(new Messages(items));
        });
    }

    @Override public void cancel() {
        if (deleting) return;
        if (!selectionMode) { super.cancel(); return; }
        selectionMode=false;
        selected.clear();
        updateSelection();
    }

    private void updateSelection() {
        boolean active=selectionMode;
        boolean all=active && !selected.isEmpty();
        if (all) {
            for (Message item:((Messages)list.getAdapter()).items) {
                if (!item.locked && !selected.contains(item.id)) { all=false; break; }
            }
        }
        selectAll.setVisibility(active ? View.VISIBLE : View.GONE);
        selectAll.setChecked(all);
        selectAll.setEnabled(active && !deleting);
        selectAll.setTooltipText(all ? "取消全选" : "全选当前明细");
        back.setText(active ? "‹  取消" : backLabel);
        back.setEnabled(!deleting);
        selectedCount.setText(deleting ? "正在删除…" : active ? "已选 "+selected.size()+" 条" : "");
        trash.setVisibility(active ? View.VISIBLE : View.GONE);
        trash.setEnabled(active && !deleting && !selected.isEmpty());
        trash.setAlpha(trash.isEnabled() ? 1f : .35f);
        if (list.getAdapter() instanceof Messages) ((Messages)list.getAdapter()).notifyDataSetChanged();
    }

    private void toggleItem(Message item) {
        if (deleting) return;
        if (item.locked) { notice("这条短信已锁定，不能删除"); return; }
        selectionMode=true;
        if (!selected.add(item.id)) selected.remove(item.id);
        updateSelection();
    }

    private void notice(String text) {
        Toast.makeText(owner.getApplicationContext(),text,Toast.LENGTH_LONG).show();
    }

    private void confirmDelete() {
        if (deleting || selected.isEmpty() || confirmation!=null) return;
        if (!InboxDeletion.isDefault(owner)) {
            notice("请先将本应用设为默认短信应用，再删除短信");
            return;
        }
        ArrayList<Message> targets=new ArrayList<>();
        for (Message item:((Messages)list.getAdapter()).items)
            if (selected.contains(item.id) && !item.locked) targets.add(item);
        if (targets.isEmpty() || targets.size()!=selected.size()) return;
        confirmation=new AlertDialog.Builder(getContext(),colors.dark
                ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("删除 "+targets.size()+" 条短信？")
                .setMessage("将从手机短信库永久删除选中的短信，不进入回收站，删除后无法恢复。")
                .setNegativeButton("取消",null)
                .setPositiveButton("永久删除",(d,which) -> {
                    if (!isShowing() || deleting || cancel.isCanceled()) return;
                    deleting=true;
                    updateSelection();
                    worker.execute(() -> deleteSelected(targets));
                }).create();
        confirmation.setOnDismissListener(d -> confirmation=null);
        confirmation.show();
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(colors.dark ? 0xffff918d : 0xffba2529);
    }

    private void deleteSelected(ArrayList<Message> targets) {
        HashSet<Long> removed=new HashSet<>();
        boolean cacheError=false;
        for (Message item:targets) {
            if (cancel.isCanceled() || Thread.currentThread().isInterrupted()) break;
            try {
                if (!InboxDeletion.deleteOne(owner,item.id,item.thread,item.date)) continue;
            } catch (SecurityException denied) {
                break;
            } catch (RuntimeException failed) {
                continue;
            }
            removed.add(item.id);
            try { InboxDeletion.removeCachedCopy(owner,item.id,item.thread); }
            catch (RuntimeException failed) { cacheError=true; }
        }
        final boolean stale=cacheError;
        owner.runOnUiThread(() -> {
            if (!removed.isEmpty()) InboxDeletion.refresh();
            if (owner.isDestroyed() || owner.isFinishing()) return;
            if (!removed.isEmpty()) refreshReport.run();
            deleting=false;
            int failed=targets.size()-removed.size();
            notice("已删除 "+removed.size()+" 条"+(failed>0 ? "，"+failed+" 条未删除，请检查写入权限或刷新" : "")
                    +(stale ? "。信息缓存待刷新" : ""));
            if (!isShowing() || cancel.isCanceled()) return;
            Messages adapter=(Messages)list.getAdapter();
            adapter.items.removeIf(item -> removed.contains(item.id));
            selectionMode=false;
            selected.clear();
            if (adapter.items.isEmpty()) { dismiss(); return; }
            title.setText((kind==null?"收件箱":kind.title)+"  ·  "+adapter.getCount()+" 条");
            updateSelection();
        });
    }

    @Override protected void onStop() {
        if (confirmation!=null) confirmation.dismiss();
        cancel.cancel();
        if (list!=null) list.setAdapter(null);
        super.onStop();
    }

    private static final class Message {
        final String sender,time,body;
        final Report.Kind category;
        boolean revealed;
        final long id,thread,date;
        final boolean locked;
        Message(long id,long thread,long date,boolean locked,String sender,String time,String body,Report.Kind category) {
            this.id=id;
            this.thread=thread;
            this.date=date;
            this.locked=locked;
            this.category=category;
            this.sender=sender==null || sender.isEmpty() ? "未知发件人" : sender;
            this.time=time;
            this.body=body==null || body.isEmpty() ? "（无文字内容）" : body;
        }
    }

    private final class Card extends LinearLayout {
        final TextView sender,time,body;
        final Button toggle;
        final CheckBox check;
        Card() {
            super(MessageDialog.this.getContext());
            setOrientation(VERTICAL);
            setPadding(dp(17),dp(16),dp(17),dp(16));
            GradientDrawable bg=new GradientDrawable();
            bg.setColor(colors.surface);
            bg.setCornerRadius(dp(18));
            setBackground(bg);
            LinearLayout header=new LinearLayout(getContext());
            header.setGravity(Gravity.CENTER_VERTICAL);
            addView(header,-1,-2);
            LinearLayout meta=new LinearLayout(getContext());
            meta.setOrientation(VERTICAL);
            header.addView(meta,new LinearLayout.LayoutParams(0,-2,1));
            sender=line(meta,16,colors.tint(colors.surface),0);
            sender.setTypeface(Typeface.DEFAULT_BOLD);
            time=line(meta,13,Palette.muted(colors.surface),3);
            check=new CheckBox(getContext());
            check.setButtonTintList(ColorStateList.valueOf(colors.tint(colors.surface)));
            check.setFocusable(false);
            header.addView(check,dp(48),dp(48));
            body=line(this,17,Palette.text(colors.surface),12);
            body.setLineSpacing(dp(3),1.12f);
            toggle=new Button(getContext(),null,android.R.attr.borderlessButtonStyle);
            toggle.setTextColor(colors.tint(colors.surface));
            toggle.setMinHeight(dp(48));
            addView(toggle,-1,-2);
        }
        void bind(Message item) {
            boolean selecting=selectionMode;
            boolean chosen=selected.contains(item.id);
            int accent=colors.tint(colors.surface);
            GradientDrawable panel=(GradientDrawable)getBackground();
            panel.setColor(chosen ? Palette.mix(colors.surface,accent,.09) : colors.surface);
            panel.setStroke(chosen ? dp(2) : 0,accent);
            check.setVisibility(selecting ? VISIBLE : GONE);
            check.setChecked(chosen);
            check.setEnabled(!item.locked && !deleting);
            check.setContentDescription("选择 "+item.sender+" "+item.time);
            check.setOnClickListener(v -> toggleItem(item));
            setOnLongClickListener(v -> { toggleItem(item); return true; });
            setOnClickListener(selecting ? v -> toggleItem(item) : null);
            setClickable(selecting);
            sender.setText(item.sender+(item.locked ? "  ·  已锁定" : ""));
            time.setText(item.time+(kind==null?"   ·   "+item.category.title:""));
            boolean hidden=item.category==Report.Kind.OTP && !item.revealed;
            body.setText(hidden ? "" : item.body);
            body.setVisibility(hidden ? GONE : VISIBLE);
            toggle.setVisibility(item.category==Report.Kind.OTP ? VISIBLE : GONE);
            toggle.setOnLongClickListener(v -> { toggleItem(item); return true; });
            toggle.setText(selecting ? (chosen ? "取消选择" : "选择本条") : hidden ? "查看本条原文" : "隐藏本条原文");
            toggle.setOnClickListener(v -> {
                if (selectionMode) { toggleItem(item); return; }
                item.revealed=!item.revealed;
                bind(item);
            });
        }
    }

    private final class Messages extends BaseAdapter {
        final ArrayList<Message> items;
        Messages(ArrayList<Message> items) { this.items=items; }
        public int getCount() { return items.size(); }
        public Message getItem(int position) { return items.get(newestFirst ? position : items.size()-1-position); }
        public boolean hasStableIds() { return true; }
        public long getItemId(int position) { return getItem(position).id; }
        public View getView(int position,View recycled,ViewGroup parent) {
            Card card=recycled==null ? new Card() : (Card)recycled;
            card.bind(getItem(position));
            return card;
        }
    }
}
