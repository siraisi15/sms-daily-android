package org.fossify.messages.daily;

import android.content.Context;
import android.graphics.Color;
import android.view.*;
import android.widget.*;

/** Only takes over vertical drags that start at the top of the report. */
final class PullRefreshLayout extends FrameLayout {
    private final ScrollView scroll;
    private final TextView hint;
    private final int slop, trigger;
    private final Runnable refresh;
    private boolean enabled, candidate, pulling, armed, refreshing;
    private float startX, startY;

    PullRefreshLayout(Context context, Palette colors, ScrollView scroll, Runnable refresh) {
        super(context);
        this.scroll=scroll;
        this.refresh=refresh;
        setBackgroundColor(colors.background);
        trigger=Math.round(64*getResources().getDisplayMetrics().density);
        slop=ViewConfiguration.get(context).getScaledTouchSlop();
        hint=new TextView(context);
        hint.setTextSize(14);
        hint.setTextColor(colors.accent);
        hint.setGravity(Gravity.CENTER);
        hint.setVisibility(INVISIBLE);
        hint.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(hint,new FrameLayout.LayoutParams(-1,trigger));
        scroll.setBackgroundColor(colors.background);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        addView(scroll,new FrameLayout.LayoutParams(-1,-1));
    }

    void allowPull(boolean allow) {
        enabled=allow;
        if (!allow) finish();
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                candidate=enabled && !refreshing && !scroll.canScrollVertically(-1);
                startX=e.getX();
                startY=e.getY();
                break;
            case MotionEvent.ACTION_MOVE:
                if (!candidate) break;
                float dy=e.getY()-startY;
                if (Math.abs(e.getX()-startX)>Math.max(slop,dy) || dy < -slop
                        || scroll.canScrollVertically(-1)) candidate=false;
                else if (dy>slop) {
                    scroll.animate().cancel();
                    pulling=true;
                    hint.setVisibility(VISIBLE);
                    hint.setText("↓  下拉刷新");
                    return true;
                }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP:
                candidate=false;
                break;
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!pulling) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                float offset=Math.max(0,(e.getY()-startY-slop)*0.55f);
                scroll.setTranslationY(Math.min(offset,trigger*1.3f));
                if (armed!=(offset>=trigger)) {
                    armed=!armed;
                    hint.setText(armed ? "↑  松开刷新" : "↓  下拉刷新");
                }
                break;
            case MotionEvent.ACTION_UP:
                if (armed && enabled) {
                    candidate=pulling=armed=false;
                    refreshing=true;
                    hint.setText("正在刷新…");
                    scroll.animate().translationY(trigger).setDuration(120).start();
                    refresh.run();
                } else finish();
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                finish();
                break;
        }
        return true;
    }

    void finish() {
        candidate=pulling=armed=refreshing=false;
        if (hint.getVisibility()!=VISIBLE) return;
        scroll.animate().cancel();
        scroll.animate().translationY(0).setDuration(190)
                .withEndAction(() -> hint.setVisibility(INVISIBLE)).start();
    }
}
