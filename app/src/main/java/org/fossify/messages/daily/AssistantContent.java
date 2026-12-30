package org.fossify.messages.daily;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.LinearLayout.LayoutParams;
import android.widget.TextView;

import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Assistant content only. The host owns scrolling, outer margins and actions. */
final class AssistantContent {
    private final Context context;
    private final Palette palette;
    private final int surface, ink, secondary, accent;

    AssistantContent(Context context, Palette palette) {
        this.context = context;
        this.palette = palette;
        surface = palette.dark ? Palette.mix(palette.surface, palette.background, .35) : palette.surface;
        ink = Palette.text(surface);
        secondary = Palette.readable(surface, Palette.mix(surface, ink, .84));
        accent = palette.tint(surface);
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private LinearLayout layout(int orientation, int gravity) {
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(orientation);
        group.setGravity(gravity);
        group.setBaselineAligned(false);
        return group;
    }

    private TextView label(CharSequence text, int size, int color, boolean bold) {
        TextView v = new TextView(context);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setIncludeFontPadding(false);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private GradientDrawable card() {
        GradientDrawable shape = Skin.box(surface, dp(12));
        shape.setStroke(Math.max(1, dp(1)), Palette.mix(surface, ink, palette.dark ? .16 : .12));
        return shape;
    }

    private void action(View view, String description, Runnable callback) {
        view.setContentDescription(description);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        view.setFocusable(true);
        view.setOnClickListener(v -> callback.run());
        view.setForeground(new RippleDrawable(ColorStateList.valueOf((accent & 0xffffff) | 0x30000000),
                null, Skin.box(0xffffffff, dp(12))));
    }

    View home(String greeting, Consumer<String> onShortcut) {
        LinearLayout home = layout(LinearLayout.VERTICAL, Gravity.CENTER_HORIZONTAL);
        home.addView(label(greeting, 26, palette.ink, true), WRAP_CONTENT, WRAP_CONTENT);
        TextView prompt = label("想查点什么？", 18, palette.ink, false);
        prompt.setPadding(0, dp(6), 0, dp(22));
        home.addView(prompt, WRAP_CONTENT, WRAP_CONTENT);
        LinearLayout top = layout(LinearLayout.HORIZONTAL, Gravity.CENTER_VERTICAL);
        LinearLayout bottom = layout(LinearLayout.HORIZONTAL, Gravity.CENTER_VERTICAL);
        home.addView(top, MATCH_PARENT, WRAP_CONTENT);
        LayoutParams second = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        second.topMargin = dp(9);
        home.addView(bottom, second);
        shortcut(top, "总结今日短信", symbol(Symbol.NOTE, accent, 27), onShortcut);
        shortcut(top, "查询快递", new Glyph(context, Glyph.BOX, Palette.readable(surface, 0xffffd65c), 27), onShortcut);
        shortcut(bottom, "本月收支", symbol(Symbol.WALLET, Palette.readable(surface, 0xff91ceff), 27), onShortcut);
        shortcut(bottom, "智能清理", symbol(Symbol.BROOM, Palette.readable(surface, 0xffd8bafa), 27), onShortcut);
        return home;
    }

    private void shortcut(LinearLayout row, String title, View icon, Consumer<String> callback) {
        LinearLayout cell = layout(LinearLayout.HORIZONTAL, Gravity.CENTER_VERTICAL);
        cell.setMinimumHeight(dp(64));
        cell.setPadding(dp(14), dp(10), dp(6), dp(10));
        cell.setBackground(card());
        cell.addView(icon, dp(28), dp(28));
        TextView text = label(title, 15, ink, false);
        text.setPadding(dp(9), 0, 0, 0);
        cell.addView(text, WRAP_CONTENT, WRAP_CONTENT);
        action(cell, title, () -> callback.accept(title));
        LayoutParams params = new LayoutParams(0, MATCH_PARENT, 1);
        if (row.getChildCount() > 0) params.setMarginStart(dp(10));
        row.addView(cell, params);
    }

    View question(String text) {
        LinearLayout row = layout(LinearLayout.HORIZONTAL, Gravity.END);
        row.setPaddingRelative(dp(32), 0, 0, 0);
        TextView bubble = label(text, 16, Palette.text(palette.pill), false);
        bubble.setBackground(Skin.box(palette.pill, dp(16)));
        bubble.setPadding(dp(16), dp(11), dp(16), dp(11));
        row.addView(bubble, WRAP_CONTENT, WRAP_CONTENT);
        return row;
    }

    View answer(String title, String subtitle) {
        LinearLayout row = layout(LinearLayout.HORIZONTAL, Gravity.TOP);
        row.addView(symbol(Symbol.STAR, palette.accent, 22), dp(24), dp(26));
        LinearLayout body = layout(LinearLayout.VERTICAL, Gravity.START);
        body.setPaddingRelative(dp(8), 0, 0, 0);
        body.addView(label(title, 16, palette.ink, true));
        if (!TextUtils.isEmpty(subtitle)) {
            TextView sub = label(subtitle, 13, palette.secondary, false);
            sub.setPadding(0, dp(4), 0, 0);
            body.addView(sub);
        }
        row.addView(body, MATCH_PARENT, WRAP_CONTENT);
        return row;
    }

    /** Multi-line model text uses the same star + text column as answer(), with body-sized type. */
    View response(String text, String meta) {
        LinearLayout row = layout(LinearLayout.HORIZONTAL, Gravity.TOP);
        row.addView(symbol(Symbol.STAR, palette.accent, 22), dp(24), dp(26));
        LinearLayout body = layout(LinearLayout.VERTICAL, Gravity.START);
        body.setPaddingRelative(dp(8), 0, 0, 0);
        TextView content = label(text == null ? "" : text, 16, ink, false);
        content.setLineSpacing(dp(3), 1.15f);
        body.addView(content);
        if (!TextUtils.isEmpty(meta)) {
            TextView note = label(meta, 13, secondary, false);
            note.setPadding(0, dp(5), 0, 0);
            note.setLineSpacing(0, 1.1f);
            body.addView(note);
        }
        row.addView(body, new LayoutParams(0, WRAP_CONTENT, 1));
        return row;
    }

    View button(String text, Runnable callback) {
        TextView button = label(text, 15, Palette.text(palette.accent), true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(44));
        button.setPadding(dp(14), dp(8), dp(14), dp(8));
        button.setBackground(Skin.box(palette.accent, dp(16)));
        action(button, text, callback);
        return button;
    }

    View totals(String leftLabel, String leftValue, String rightLabel, String rightValue, String detail) {
        LinearLayout box = layout(LinearLayout.VERTICAL, Gravity.START);
        box.setBackground(card());
        box.setPadding(dp(16), dp(13), dp(16), dp(13));
        LinearLayout columns = layout(LinearLayout.HORIZONTAL, Gravity.CENTER_VERTICAL);
        LinearLayout left = layout(LinearLayout.VERTICAL, Gravity.START);
        left.addView(label(leftLabel, 12, secondary, false));
        TextView leftNumber = label(leftValue, 22, accent, true);
        leftNumber.setPadding(0, dp(4), 0, 0);
        left.addView(leftNumber);
        columns.addView(left, new LayoutParams(0, WRAP_CONTENT, 1));
        LinearLayout right = layout(LinearLayout.VERTICAL, Gravity.END);
        right.setGravity(Gravity.END);
        right.addView(label(rightLabel, 12, secondary, false));
        TextView rightNumber = label(rightValue, 22, accent, true);
        rightNumber.setPadding(0, dp(4), 0, 0);
        right.addView(rightNumber);
        columns.addView(right, new LayoutParams(0, WRAP_CONTENT, 1));
        box.addView(columns, MATCH_PARENT, WRAP_CONTENT);
        if (!TextUtils.isEmpty(detail)) {
            TextView line = label(detail, 12, secondary, false);
            line.setPadding(0, dp(8), 0, 0);
            box.addView(line);
        }
        return box;
    }

    View ledgerEntry(String title, String detail, String time, String amount, Runnable open) {
        return compact(title, detail, time, amount, null, null, open, "查看原短信");
    }

    View candidate(String title, String detail, String time, Runnable open) {
        return compact(title, detail, time, "查看并选择", null, null, open, "查看" + title + "候选");
    }

    View parcel(String location, String detail, String time, String code, Runnable copy, Runnable open) {
        return compact(location, detail, time, code, copy, "复制取件码", open, "查看原短信");
    }

    private View compact(String location, String detail, String time, String accentText,
                         Runnable copy, String copyDescription, Runnable open, String openDescription) {
        LinearLayout row = layout(LinearLayout.HORIZONTAL, Gravity.CENTER_VERTICAL);
        row.setBackground(card());
        row.setPaddingRelative(dp(16), dp(5), dp(6), dp(5));
        LinearLayout body = layout(LinearLayout.VERTICAL, Gravity.CENTER_VERTICAL);
        body.setPaddingRelative(0, dp(6), dp(6), dp(6));
        // A single text flow keeps short addresses inline and lets long ones use the whole column.
        SpannableStringBuilder address = new SpannableStringBuilder();
        if (!TextUtils.isEmpty(location)) {
            address.append(location);
            address.setSpan(new StyleSpan(Typeface.BOLD), 0, address.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (!TextUtils.isEmpty(detail)) {
            if (address.length() > 0) address.append("\u2002");
            int start = address.length();
            address.append(detail);
            address.setSpan(new RelativeSizeSpan(.82f), start, address.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            address.setSpan(new ForegroundColorSpan(secondary), start, address.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        body.addView(label(address, 16, ink, false));
        if (!TextUtils.isEmpty(accentText)) {
            TextView number = label(accentText, 16, accent, true);
            number.setPadding(0, dp(4), 0, 0);
            body.addView(number);
        }
        row.addView(body, new LayoutParams(0, WRAP_CONTENT, 1));
        LinearLayout controls = layout(LinearLayout.VERTICAL, Gravity.END);
        TextView stamp = label(time, 12, secondary, false);
        stamp.setPaddingRelative(0, 0, dp(8), 0);
        stamp.setMaxWidth(dp(94));
        controls.addView(stamp, WRAP_CONTENT, WRAP_CONTENT);
        if (!TextUtils.isEmpty(accentText) && copy != null) {
            View button = symbol(Symbol.COPY, accent, 17);
            action(button, copyDescription, copy);
            controls.addView(button, dp(48), dp(30));
        }
        if (open != null) {
            Glyph arrow = new Glyph(context, Glyph.BACK, ink, 14);
            arrow.setRotation(180);
            action(arrow, openDescription, open);
            controls.addView(arrow, dp(48), dp(30));
        }
        row.addView(controls, WRAP_CONTENT, WRAP_CONTENT);
        return row;
    }

    View privacy(String text) {
        LinearLayout row = layout(LinearLayout.HORIZONTAL, Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(dp(6), 0, 0, 0);
        row.addView(symbol(Symbol.SHIELD, palette.ink, 16), dp(16), dp(20));
        int color = Palette.readable(palette.background, Palette.mix(palette.background, palette.ink, .88));
        TextView note = label(text, 13, color, false);
        note.setPaddingRelative(dp(7), 0, 0, 0);
        row.addView(note, WRAP_CONTENT, WRAP_CONTENT);
        return row;
    }

    private enum Symbol { NOTE, WALLET, BROOM, STAR, COPY, SHIELD }

    private View symbol(Symbol type, int color, int size) {
        Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        pen.setColor(color);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1.65f);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        Path path = new Path();
        switch (type) {
            case NOTE:
                path.addRoundRect(3, 2, 21, 22, 3, 3, Path.Direction.CW);
                path.moveTo(7, 7); path.lineTo(17, 7);
                path.moveTo(7, 11); path.lineTo(17, 11);
                path.moveTo(7, 15); path.lineTo(12, 15);
                break;
            case WALLET:
                path.addRoundRect(1.5f, 6, 22.5f, 21, 2.5f, 2.5f, Path.Direction.CW);
                path.moveTo(4, 6); path.lineTo(17, 2);
                path.quadTo(20, 1, 20, 6);
                path.moveTo(17, 13); path.lineTo(22, 13);
                break;
            case BROOM:
                path.moveTo(15, 10); path.lineTo(19, 2);
                path.cubicTo(20, 0, 23, 1, 22, 3); path.lineTo(18, 11);
                path.moveTo(2, 19); path.quadTo(7, 16, 8, 12);
                path.quadTo(9, 8, 14, 10); path.lineTo(19, 12);
                path.quadTo(22, 13, 21, 16); path.lineTo(19, 21);
                path.quadTo(18, 24, 13, 22); path.quadTo(5, 21, 2, 19);
                path.moveTo(8, 13); path.lineTo(21, 17);
                path.moveTo(7, 21); path.lineTo(9, 19);
                path.moveTo(14, 22); path.lineTo(15, 20);
                break;
            case STAR:
                pen.setStyle(Paint.Style.FILL);
                path.moveTo(12, 0); path.quadTo(14, 10, 24, 12);
                path.quadTo(14, 14, 12, 24); path.quadTo(10, 14, 0, 12);
                path.quadTo(10, 10, 12, 0); path.close();
                break;
            case COPY:
                path.addRoundRect(3, 8, 16, 21, 2, 2, Path.Direction.CW);
                path.moveTo(8, 5); path.quadTo(8, 3, 10, 3);
                path.lineTo(19, 3); path.quadTo(21, 3, 21, 5);
                path.lineTo(21, 14); path.quadTo(21, 16, 19, 16);
                break;
            case SHIELD:
                path.moveTo(12, 2); path.quadTo(8, 5, 3.5f, 5);
                path.lineTo(3.5f, 11); path.quadTo(4, 19, 12, 22);
                path.quadTo(20, 19, 20.5f, 11); path.lineTo(20.5f, 5);
                path.quadTo(16, 5, 12, 2); path.close();
                path.moveTo(8, 11); path.lineTo(11, 14); path.lineTo(16, 9);
                break;
        }
        int pixels = dp(size);
        View icon = new View(context) {
            @Override protected void onDraw(Canvas canvas) {
                canvas.save();
                canvas.translate((getWidth() - pixels) / 2f, (getHeight() - pixels) / 2f);
                canvas.scale(pixels / 24f, pixels / 24f);
                canvas.drawPath(path, pen);
                canvas.restore();
            }
        };
        return icon;
    }
}
