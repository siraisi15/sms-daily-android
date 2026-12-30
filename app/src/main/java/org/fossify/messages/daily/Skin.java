package org.fossify.messages.daily;

import android.content.*;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.*;

public final class Skin {
    private final Context context;
    private final SharedPreferences prefs;
    public Skin(Context c) {
        context=c;
        prefs=c.getSharedPreferences("appearance",Context.MODE_PRIVATE);
    }
    public int mode(){return prefs.getInt("mode",1);}
    public boolean dark(){
        return mode()==1 || (mode()==2 &&
            (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES);
    }
    private String key(){return dark() ? "night." : "day.";}
    private void commit(SharedPreferences.Editor e){
        e.putInt("revision",revision()+1).apply();
    }
    public int revision(){return prefs.getInt("revision",0);}
    public void chooseMode(int mode){commit(prefs.edit().putInt("mode",mode));}
    public void applySeed(int seed){
        String prefix=key();
        SharedPreferences.Editor e=prefs.edit().putInt(prefix+"seed",seed);
        for(int i=0;i<4;i++) e.remove(prefix+i);
        commit(e);
    }
    public void applyBlock(int slot,int color){commit(prefs.edit().putInt(key()+slot,color));}
    public Palette palette(){
        String prefix=key();
        int[] blocks=new int[4];
        for(int i=0;i<4;i++)blocks[i]=prefs.getInt(prefix+i,0);
        return new Palette(dark(),prefs.getInt(prefix+"seed",Palette.SEEDS[5]),blocks);
    }
    public static void bars(Window w,Palette p){
        int flags=Palette.light(p.background)>.179 ?
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:0;
        w.getDecorView().setSystemUiVisibility(flags);
        w.setStatusBarColor(p.background);
        w.setNavigationBarColor(p.background);
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(p.background));
        if(Build.VERSION.SDK_INT>=29) w.getDecorView().setForceDarkAllowed(false);
    }
    public static GradientDrawable box(int color,float radius){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color); d.setCornerRadius(radius);
        return d;
    }
}
