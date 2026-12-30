package org.fossify.messages.daily;

import android.content.Context;
import android.content.Intent;
import android.view.*;
import android.widget.*;

public final class Navigation extends LinearLayout {
    private boolean hidden;
    private Runnable visibilityChanged;
    public void setOnVisibilityChanged(Runnable action) { visibilityChanged = action; }
    public boolean isBarHidden() { return hidden; }
    private int anchor;
    private final float density;
    private int dp(int n){return Math.round(density*n);}

    public Navigation(Context context,Palette p,int active,Runnable book,Runnable chat){
        super(context);
        density=getResources().getDisplayMetrics().density;
        setOrientation(HORIZONTAL);
        // Consume taps in the gaps so they cannot reach the list behind the bar.
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setBackgroundColor(p.background);
        setGravity(Gravity.CENTER_VERTICAL);
        setBottomInset(0);
        String[] names={
                context.getString(org.fossify.messages.R.string.sms_bottom_nav_daily),
                context.getString(org.fossify.messages.R.string.sms_bottom_nav_messages),
                context.getString(org.fossify.messages.R.string.sms_bottom_nav_star)
        };
        for(int i=0;i<3;i++){
            FrameLayout cell=new FrameLayout(context);
            addView(cell,new LinearLayout.LayoutParams(0,dp(52),1));
            int pad=Palette.mix(p.background,p.accent,.26);
            Glyph icon=new Glyph(context,i,i==active?p.tint(pad):p.ink,28);
            if (active==i) icon.setBackground(Skin.box(pad,dp(24)));
            cell.addView(icon,new FrameLayout.LayoutParams(dp(72),dp(44),Gravity.CENTER));
            cell.setContentDescription(names[i]);
            cell.setSelected(active==i);
            Runnable action=i==0?book:i==1?chat:() -> {
                if (active!=2) context.startActivity(new Intent(context, AssistantActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            };
            cell.setFocusable(true);
            cell.setOnClickListener(v -> action.run());
        }
    }
    /** Keep the gesture area and its background above the system navigation inset. */
    public void setBottomInset(int inset) {
        setPadding(dp(14),dp(6),dp(14),dp(6)+inset);
    }
    public void onScroll(int y){
        if(y<=0 || y<anchor-dp(7)) show(true);
        else if(y>anchor+dp(14)) show(false);
        else return;
        anchor=Math.max(0,y);
    }
    public void show(boolean visible){
        if (hidden==!visible) return;
        hidden=!visible;
        if (visibilityChanged != null) visibilityChanged.run();
        animate().cancel();
        animate().translationY(visible?0:getHeight()).alpha(visible?1:0).setDuration(160).start();
    }
}
