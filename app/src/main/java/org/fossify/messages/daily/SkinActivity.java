package org.fossify.messages.daily;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.Locale;

public final class SkinActivity extends Activity {
    private static final String[] BLOCKS={"页面背景","统计卡片","优先提醒","其他短信"};
    private static final int SETTINGS=-2, THEME=-1;
    private Skin skin;
    private Palette p;
    private LinearLayout page;
    private int slot=SETTINGS;
    private int draft;
    private boolean syncing;
    private EditText hex;
    private View sample, apply;
    private ColorStrip hue, sv;
    private final float[] hsv=new float[3];
    private final Tile[] tiles=new Tile[16];

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(Build.VERSION.SDK_INT>=33) setRecentsScreenshotEnabled(false);
        skin=new Skin(this);
        if(state!=null){
            slot=state.getInt("slot",SETTINGS);
            if(skin.dark()==state.getBoolean("dark"))draft=state.getInt("draft",0);
        }
        showPage();
    }

    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putInt("slot",slot);out.putInt("draft",draft);out.putBoolean("dark",p.dark);
    }
    private int dp(int val){return Math.round(val*getResources().getDisplayMetrics().density);}
    private GradientDrawable box(int color,int radius){return Skin.box(color,dp(radius));}
    private <T extends View> T add(LinearLayout parent,T view,int gap,int h){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,h);
        lp.topMargin=dp(gap);parent.addView(view,lp);return view;
    }
    private LinearLayout row(LinearLayout parent,int gap,int min){
        LinearLayout item=add(parent,new LinearLayout(this),gap,-2);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setMinimumHeight(dp(min));
        return item;
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);
        t.setText(value);t.setTextColor(color);t.setTextSize(size);
        t.setGravity(Gravity.CENTER_VERTICAL);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private void fill(LinearLayout parent,View view){parent.addView(view,new LinearLayout.LayoutParams(0,-2,1));}
    private void section(String s){
        add(page,text(s,19,p.ink,true),18,-2);
    }
    private void click(View v,String description,Runnable action){
        v.setClickable(true);v.setFocusable(true);v.setContentDescription(description);
        v.setOnClickListener(b->action.run());
    }
    private void closePage(){
        if(slot==SETTINGS) { finish(); return; }
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(page.getWindowToken(),0);
        slot=SETTINGS;draft=0;showPage();
    }
    @Override public void onBackPressed(){closePage();}

    private void showPage(){
        p=skin.palette();
        Skin.bars(getWindow(),p);
        FrameLayout safe=new FrameLayout(this);
        safe.setFitsSystemWindows(true);safe.setBackgroundColor(p.background);
        ScrollView scroll=new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        safe.addView(scroll,-1,-1);
        page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(18),dp(8),dp(18),dp(30));scroll.addView(page);
        LinearLayout title=row(page,0,52);
        Glyph back=new Glyph(this,Glyph.BACK,p.ink,21);
        title.addView(back,dp(44),dp(48));click(back,"返回",this::closePage);
        String heading=slot==SETTINGS?"皮肤设置":slot==THEME?"主题配色":BLOCKS[slot];
        fill(title,text(heading,24,p.ink,true));
        if(slot==SETTINGS) buildSettings(); else buildPicker();
        setContentView(safe);
    }

    private void modes(){
        LinearLayout rail=row(page,10,46);
        GradientDrawable border=box(p.tab,26);
        border.setStroke(dp(1),Palette.mix(p.tab,p.ink,.30));
        rail.setBackground(border);
        rail.setPadding(dp(2),dp(2),dp(2),dp(2));
        for(int i=0;i<3;i++){
            final int mode=i;
            boolean selected=skin.mode()==i;
            String name=new String[]{"白天","黑夜","跟随系统"}[i];
            int ink=selected?Palette.text(p.accent):Palette.text(p.tab);
            LinearLayout btn=new LinearLayout(this);
            btn.setGravity(Gravity.CENTER);
            btn.setMinimumHeight(dp(42));
            if(selected)btn.setBackground(box(p.accent,24));
            btn.setSelected(selected);
            btn.addView(new Glyph(this,Glyph.SUN+i,ink,17),dp(23),dp(28));
            TextView nameView=text(name,14,ink,selected);
            nameView.setGravity(Gravity.CENTER);
            btn.addView(nameView,-2,-2);
            rail.addView(btn,new LinearLayout.LayoutParams(0,-2,i==2?1.26f:1));
            click(btn,name,()->{
                if(skin.mode()==mode) return;
                skin.chooseMode(mode); draft=0;showPage();
            });
        }
    }
    private void preview(){
        LinearLayout preview=add(page,new LinearLayout(this),10,-2);
        preview.setOrientation(LinearLayout.VERTICAL);
        preview.setBackground(box(p.surface,22));
        preview.setClipToOutline(true);
        LinearLayout hero=add(preview,new LinearLayout(this),0,-2);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(box(p.hero,19));hero.setPadding(dp(17),dp(10),dp(17),dp(12));
        int ink=Palette.text(p.hero);
        LinearLayout first=row(hero,0,38);
        fill(first,text("今天收到",18,ink,false));first.addView(text("11 条",27,ink,false));
        LinearLayout second=row(hero,6,18);
        fill(second,text("12月29日",12,ink,false));
        second.addView(text("最新 19:09  ·  取件提醒",12,ink,false));
        for(int j=0;j<2;j++){
            boolean pack=j==0;
            int bg=pack?p.priority:p.surface, tone=pack?p.amber(bg):p.tint(bg);
            LinearLayout band=row(preview,0,43);
            band.setPadding(dp(17),dp(4),dp(16),dp(4));
            band.setBackgroundColor(bg);
            Glyph glyph=new Glyph(this,pack?Glyph.BOX:Glyph.CHAT,tone,19);
            glyph.setBackground(box(Palette.mix(bg,tone,.13),7));
            band.addView(glyph,dp(30),dp(29));
            LinearLayout lines=new LinearLayout(this);
            lines.setPadding(dp(12),0,0,0);lines.setOrientation(LinearLayout.VERTICAL);
            fill(band,lines);
            for(int l=0;l<2;l++){
                View bar=add(lines,new View(this),l==0?0:5,dp(l==0?7:5));
                bar.getLayoutParams().width=dp((l==0?134:101)-(pack?0:25));
                bar.setBackground(box(Palette.mix(bg,tone,l==0?.52:.31),4));
            }
        }
        preview.setContentDescription("示例配色预览，统计卡片、优先提醒、其他短信");
    }

    private View chip(int color){
        View v=new View(this);GradientDrawable d=box(color,8);
        d.setStroke(dp(1),Palette.mix(p.surface,Palette.text(p.surface),.42));
        v.setBackground(d);return v;
    }
    private LinearLayout group(){
        LinearLayout group=add(page,new LinearLayout(this),9,-2);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackground(box(p.surface,16));
        group.setPadding(dp(15),0,dp(14),0);
        return group;
    }
    private void choice(LinearLayout parent,String label,int target){
        int fg=Palette.text(p.surface);
        LinearLayout item=row(parent,0,48);
        fill(item,text(label,16,fg,false));
        if(target==THEME){
            View dot=new View(this);dot.setBackground(box(p.accent,18));
            item.addView(dot,dp(24),dp(24));
            View dot2=new View(this);dot2.setBackground(box(p.hero,18));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(24),dp(24));
            lp.leftMargin=dp(5);item.addView(dot2,lp);
        } else item.addView(chip(p.block(target)),dp(24),dp(24));
        TextView arrow=text("  ›",22,fg,false);
        item.addView(arrow);
        click(item,label,()->{slot=target;draft=0;showPage();});
    }

    private void buildSettings(){
        preview();
        section("基础模式");modes();
        section("主题配色");
        choice(group(),"预制配色",THEME);
        LinearLayout wall=row(page,10,49);
        wall.setGravity(Gravity.CENTER);wall.setBackground(box(p.pill,16));
        int ink=p.tint(p.pill);
        wall.addView(new Glyph(this,Glyph.WALL,ink,20),dp(32),dp(34));
        wall.addView(text("从壁纸提取主题色",16,ink,true));
        click(wall,"从壁纸提取主题色",()->wallpaper(wall));
        section("自定义色块");
        LinearLayout blocks=group();
        for(int i=0;i<BLOCKS.length;i++){
            if(i>0)add(blocks,new View(this),0,1).setBackgroundColor(Palette.mix(p.surface,Palette.text(p.surface),.16));
            choice(blocks,BLOCKS[i],i);
        }
        TextView reset=add(page,text("恢复默认配色",15,p.accent,true),12,dp(48));
        reset.setGravity(Gravity.CENTER);
        click(reset,"恢复默认配色",()->new AlertDialog.Builder(this,p.dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert)
            .setMessage("恢复"+(p.dark?"黑夜":"白天")+"模式的默认配色？另一模式不受影响。")
            .setNegativeButton("取消",null).setPositiveButton("恢复",(d,w)->{skin.applySeed(Palette.SEEDS[5]);showPage();}).show());
    }

    private void wallpaper(View button){
        button.setEnabled(false);
        final LinearLayout source=page;
        new Thread(()->{
            int extracted=0;
            try {
                if(Build.VERSION.SDK_INT>=27){
                    WallpaperColors colors=getSystemService(WallpaperManager.class).getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
                    if(colors!=null)extracted=colors.getPrimaryColor().toArgb() | 0xff000000;
                }
            } catch(RuntimeException ignored){ }
            final int color=extracted;
            runOnUiThread(()->{
                if(isFinishing() || isDestroyed() || page!=source)return;
                button.setEnabled(true);
                if(color==0){Toast.makeText(this,"系统未提供壁纸色，请手动选择配色",Toast.LENGTH_SHORT).show();return;}
                skin.applySeed(color);showPage();
                Toast.makeText(this,(p.dark?"黑夜":"白天")+"配色已更新  "+code(color),Toast.LENGTH_SHORT).show();
            });
        },"wallpaper-colors").start();
    }

    private String code(int c){return String.format(Locale.ROOT,"#%06X",c&0xffffff);}
    private void buildPicker(){
        modes();
        if(draft==0)draft=slot==THEME?p.seed:p.block(slot);
        section(slot==THEME?"预制配色":"选择颜色");
        for(int r=0;r<4;r++){
            LinearLayout line=row(page,r==0?10:7,0);
            for(int col=0;col<4;col++){
                int i=r*4+col;
                Tile tile=tiles[i]=new Tile(i);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
                if(col>0)lp.leftMargin=dp(7);
                line.addView(tile,lp);
            }
        }
        section("自定义颜色");
        LinearLayout field=row(page,8,48);
        sample=new View(this);field.addView(sample,dp(36),dp(36));
        LinearLayout input=row(field,0,46);
        input.setBackground(box(p.surface,24));
        input.setPadding(dp(14),0,dp(12),0);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.leftMargin=dp(12);
        input.setLayoutParams(lp);
        hex=new EditText(this);
        hex.setSingleLine(true);hex.setImeOptions(EditorInfo.IME_ACTION_DONE);
        hex.setBackground(null);hex.setPadding(0,0,0,0);
        hex.setTextColor(Palette.text(p.surface));hex.setTextSize(16);
        hex.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
        hex.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        hex.setContentDescription("六位十六进制颜色值");
        input.addView(hex,new LinearLayout.LayoutParams(0,dp(46),1));
        Glyph edit=new Glyph(this,Glyph.PEN,Palette.text(p.surface),19);
        input.addView(edit,dp(36),dp(44));click(edit,"编辑颜色值",this::focusHex);
        hue=add(page,new ColorStrip(false),6,dp(44));
        sv=add(page,new ColorStrip(true),4,dp(106));
        sv.setVisibility(slot==THEME?View.GONE:View.VISIBLE);
        TextView expand=add(page,text("调整饱和度与明度",14,p.accent,false),0,dp(38));
        expand.setGravity(Gravity.CENTER);
        expand.setVisibility(slot==THEME?View.VISIBLE:View.GONE);
        click(expand,"调整饱和度与明度",()->{sv.setVisibility(View.VISIBLE);expand.setVisibility(View.GONE);});
        TextView ok=add(page,text(slot==THEME?"应用配色":"应用颜色",17,Palette.text(p.accent),true),14,dp(52));
        ok.setGravity(Gravity.CENTER);apply=ok;
        ok.setBackground(box(p.accent,28));
        click(ok,ok.getText().toString(),()->{
            if(slot==THEME)skin.applySeed(draft);else skin.applyBlock(slot,draft);
            closePage();
        });
        if(slot==THEME){
            TextView note=add(page,text("仅替换当前模式的主题和四个色块",13,p.secondary,false),9,-2);
            note.setGravity(Gravity.CENTER);
        }
        hex.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence a,int b,int c,int d){}
            public void onTextChanged(CharSequence a,int b,int c,int d){}
            public void afterTextChanged(Editable input){
                if(syncing)return;
                String value=input.toString();
                if(!value.matches("#?[a-fA-F0-9]{6}")){
                    apply.setEnabled(false);apply.setAlpha(.4f);return;
                }
                draft=Color.parseColor(value.startsWith("#")?value:"#"+value);
                Color.colorToHSV(draft,hsv);update(false);
            }
        });
        Color.colorToHSV(draft,hsv);update(true);
        page.setFocusableInTouchMode(true);page.requestFocus();
    }

    private void focusHex(){
        hex.requestFocus();hex.selectAll();
        getSystemService(InputMethodManager.class).showSoftInput(hex,0);
    }
    private void update(boolean writeHex){
        if(writeHex){
            syncing=true;hex.setText(code(draft));hex.setSelection(hex.length());syncing=false;
        }
        int idx=15;
        for(int i=0;i<15;i++)if(draft==Palette.SEEDS[i])idx=i;
        for(Tile tile:tiles){tile.setSelected(tile.index==idx);tile.invalidate();}
        GradientDrawable circle=box(draft,22);
        circle.setStroke(dp(1),Palette.mix(p.background,p.ink,.35));sample.setBackground(circle);
        hue.invalidate();sv.invalidate();apply.setAlpha(1);apply.setEnabled(true);
    }

    private final class Tile extends View {
        final int index;
        final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
        Tile(int i){
            super(SkinActivity.this);index=i;
            setBackground(box(p.tab,14));
            click(this,i==15?"自定义取色":Palette.NAMES[i],()->{
                if(i==15){sv.setVisibility(VISIBLE);focusHex();return;}
                draft=Palette.SEEDS[i];Color.colorToHSV(draft,hsv);update(true);
            });
        }
        protected void onMeasure(int w,int h){
            int width=MeasureSpec.getSize(w);
            setMeasuredDimension(width,Math.min(width,dp(92)));
        }
        private void fill(Canvas c,int color,float x,float y,float radius){
            brush.setColor(color);c.drawCircle(x,y,radius,brush);
        }
        protected void onDraw(Canvas c){
            super.onDraw(c);
            float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y)*.76f;
            if(index==15){
                fill(c,0xff8c4b80,x,y,r);
                brush.setColor(Color.WHITE);brush.setStrokeWidth(dp(2));brush.setStrokeCap(Paint.Cap.ROUND);
                c.save();c.rotate(45,x,y);
                c.drawLine(x,y-dp(9),x,y+dp(10),brush);
                c.drawLine(x-dp(5),y-dp(5),x+dp(5),y-dp(5),brush);
                c.drawCircle(x,y-dp(10),dp(3),brush);c.restore();
            } else {
                int seed=Palette.SEEDS[index];
                Palette preset=new Palette(p.dark,seed,new int[4]);
                fill(c,preset.hero,x,y,r);
                c.save();c.clipRect(x-r,y,x,y+r);
                fill(c,Palette.mix(seed,Color.WHITE,.33),x,y,r);c.restore();
                c.save();c.clipRect(x,y,x+r,y+r);
                fill(c,Palette.mix(preset.surface,seed,.51),x,y,r);c.restore();
            }
            if(isSelected()){
                float cx=getWidth()-dp(13),cy=dp(13);
                fill(c,p.tab,cx,cy,dp(13));
                fill(c,p.accent,cx,cy,dp(11));
                brush.setStrokeWidth(dp(2));brush.setColor(Palette.text(p.accent));
                brush.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx-dp(5),cy,cx-dp(1),cy+dp(4),brush);
                c.drawLine(cx-dp(1),cy+dp(4),cx+dp(5),cy-dp(4),brush);
            }
        }
    }

    private final class ColorStrip extends View {
        final boolean square;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        ColorStrip(boolean square){
            super(SkinActivity.this);this.square=square;
            setContentDescription(square?"饱和度与明度":"色相");
            setClickable(true);
        }
        protected void onDraw(Canvas c){
            int w=getWidth(),h=getHeight(),pad=dp(10);
            int top=square?0:h/2-dp(8);
            float px,py;
            if(!square){
                paint.setShader(new LinearGradient(0,0,w,0,new int[]{Color.RED,Color.YELLOW,Color.GREEN,
                        Color.CYAN,Color.BLUE,Color.MAGENTA,Color.RED},null,Shader.TileMode.CLAMP));
                px=pad+(w-2*pad)*hsv[0]/360;py=h*.5f;
            }else{
                int pure=Color.HSVToColor(new float[]{hsv[0],1,1});
                paint.setShader(new LinearGradient(0,0,w,0,Color.WHITE,pure,Shader.TileMode.CLAMP));
                c.drawRoundRect(0,0,w,h,dp(10),dp(10),paint);
                paint.setShader(new LinearGradient(0,0,0,h,0,Color.BLACK,Shader.TileMode.CLAMP));
                px=pad+(w-2*pad)*hsv[1];py=pad+(h-2*pad)*(1-hsv[2]);
            }
            c.drawRoundRect(0,top,w,h-top,dp(10),dp(10),paint);
            paint.setShader(null);paint.setColor(0x66000000);c.drawCircle(px,py,dp(10),paint);
            paint.setColor(Color.WHITE);c.drawCircle(px,py,dp(9),paint);
            paint.setColor(draft);c.drawCircle(px,py,dp(7),paint);
        }
        float unit(float v){return Math.max(0,Math.min(1,v));}
        @Override public boolean onTouchEvent(MotionEvent e){
            int a=e.getActionMasked();
            if(a==MotionEvent.ACTION_CANCEL||a==MotionEvent.ACTION_UP){
                getParent().requestDisallowInterceptTouchEvent(false);
                if(a==MotionEvent.ACTION_UP)performClick();
                return true;
            }
            getParent().requestDisallowInterceptTouchEvent(true);
            int pad=dp(10);
            float x=unit((e.getX()-pad)/(getWidth()-2*pad));
            if(square){
                hsv[1]=x;hsv[2]=1-unit((e.getY()-pad)/(getHeight()-2*pad));
            }else{
                hsv[0]=359.99f*x;
                if(hsv[1]<.02f)hsv[1]=.68f;
                if(hsv[2]<.02f)hsv[2]=.85f;
            }
            draft=Color.HSVToColor(hsv);update(true);
            return true;
        }
    }
}
