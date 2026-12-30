package org.fossify.messages.daily;

/** Colors are opaque sRGB. Resolve text against its actual background, not the mode. */
public final class Palette {
    public static final String[] NAMES={"海蓝","岩灰","靛蓝","雾蓝","青瓷","翡翠","森林","鼠尾草","琥珀","柑橘","可可","玫瑰","藕粉","兰花","紫藤"};
    public static final int[] SEEDS={0xff488aff,0xff8e969f,0xff456db4,0xff7a98cc,0xff57979d,
        0xff7ae4c4,0xff69bc54,0xff96b48a,0xffe5bc39,0xfffe8a37,0xffb69178,0xffe96284,
        0xffca9199,0xffd86bc8,0xffa888ec};
    public final boolean dark;
    public final int seed,background,hero,priority,surface,accent,ink,secondary,pill,tab;
    public static int mix(int a,int b,double ratio) {
        int out=0xff000000;
        for(int shift=0;shift<=16;shift+=8)
            out|=(int)Math.round(((a>>shift)&255)*(1-ratio)+((b>>shift)&255)*ratio)<<shift;
        return out;
    }
    private static double linear(int byteValue) {
        double v=(byteValue&255)/255.0;
        return v<=0.04045 ? v/12.92 : Math.pow((v+0.055)/1.055,2.4);
    }
    public static double light(int c) {
        return .2126*linear(c>>16)+.7152*linear(c>>8)+.0722*linear(c);
    }
    public static double contrast(int a,int b) {
        double x=light(a)+.05,y=light(b)+.05;
        return Math.max(x,y)/Math.min(x,y);
    }
    public static int readable(int bg,int desired) {
        int goal=light(bg)>.1791288 ? 0xff000000 : 0xffffffff;
        for(int i=0;i<=24;i++){
            int c=mix(desired,goal,i/24.0);
            if(contrast(bg,c)>=4.5) return c;
        }
        return goal;
    }
    public static int text(int bg) { return readable(bg,light(bg)>.179 ? 0xff172426 : 0xfff5f8f8); }
    public static int muted(int bg) { return readable(bg,mix(bg,text(bg),.68)); }
    public int tint(int bg) { return readable(bg,accent); }
    public int amber(int bg) { return readable(bg,light(bg)>.179 ? 0xff855319 : 0xffffcd81); }
    public int block(int i) { return new int[]{background,hero,priority,surface}[i]; }
    Palette(boolean night,int base,int[] overrides) {
        dark=night; seed=base;
        boolean jade=seed==SEEDS[5];
        int hue=jade ? 0xff006658 : mix(base,0xff000000,.29);
        int[] colors=night
            ? new int[]{0xff050707,jade ? 0xff004d41 : mix(base,0xff000000,.55),
                       jade ? 0xff35291b : mix(0xff30251a,base,.08),jade?0xff181c1b:mix(0xff141518,base,.052)}
            : new int[]{jade?0xfff4f8f6:mix(0xfffafafa,base,.043),hue,0xfffff4df,0xffffffff};
        for (int i=0;i<colors.length;i++) if(overrides[i]!=0) colors[i]=overrides[i];
        background=colors[0]; hero=colors[1]; priority=colors[2]; surface=colors[3];
        accent=readable(background,night ? base : hue);
        ink=text(background); secondary=muted(background);
        pill=mix(background,accent,night?.26:.16);
        tab=mix(background,ink,night?.085:.055);
    }
}
