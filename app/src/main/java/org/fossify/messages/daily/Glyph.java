package org.fossify.messages.daily;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Vector symbols on a 24-unit grid. */
final class Glyph extends View {
    static final int HISTORY=11, UP=12, DOWN=13;
    static final int BOOK=0, CHAT=1, STAR=2, GEAR=3, BOX=4, WALL=5, BACK=6, SUN=7, MOON=8, DEVICE=9, PEN=10;
    private final int type,size;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    Glyph(Context c,int type,int color,int sizeDp){
        super(c);
        this.type=type;
        this.size=Math.round(sizeDp*getResources().getDisplayMetrics().density);
        pen.setColor(color);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1.65f);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    private void path(Canvas c,float... a){
        Path path=new Path(); path.moveTo(a[0],a[1]);
        for(int i=2;i<a.length;i+=2)path.lineTo(a[i],a[i+1]);
        c.drawPath(path,pen);
    }
    @Override protected void onDraw(Canvas c){
        c.save();
        c.translate((getWidth()-size)/2f,(getHeight()-size)/2f);
        c.scale(size/24f,size/24f);
        Path p=new Path();
        switch(type){
        case HISTORY:
            c.drawArc(3,3,21,21,180,313,false,pen);
            path(c,1,9,3,12,6,10); path(c,12,7,12,12,16,14); break;
        case UP: path(c,5,11,12,4,19,11);path(c,12,4,12,20);break;
        case DOWN: path(c,5,9,12,16,19,9);break;
        case BOOK:
            p.moveTo(12,6);p.quadTo(8,2,2,5);p.lineTo(2,20);p.quadTo(7,17,12,20);
            p.quadTo(17,17,22,20);p.lineTo(22,5);p.quadTo(16,2,12,6);p.lineTo(12,20);
            c.drawPath(p,pen);break;
        case CHAT:
            p.moveTo(7,3);p.lineTo(17,3);p.quadTo(22,3,22,8);p.lineTo(22,14);
            p.quadTo(22,18.5f,17,18.5f);p.lineTo(10,18.5f);p.lineTo(5,22);p.lineTo(5.6f,18);
            p.quadTo(2,17,2,14);p.lineTo(2,8);p.quadTo(2,3,7,3);c.drawPath(p,pen);
            for(int i=7;i<=17;i+=5)c.drawCircle(i,11,.4f,pen);break;
        case STAR:
            p.moveTo(12,1);p.quadTo(14,10,23,12);p.quadTo(14,14,12,23);
            p.quadTo(10,14,1,12);p.quadTo(10,10,12,1);c.drawPath(p,pen);break;
        case GEAR:
            c.drawCircle(12,12,3.4f,pen);
            for(int i=0;i<32;i++){
                double a=(i+.5)*Math.PI/16;
                float r=(i%4==0||i%4==3)?10.5f:8.3f;
                float x=12+r*(float)Math.cos(a),y=12+r*(float)Math.sin(a);
                if(i==0)p.moveTo(x,y);else p.lineTo(x,y);
            }
            p.close();c.drawPath(p,pen);break;
        case BOX:
            path(c,2.5f,7,12,2,21.5f,7,21.5f,17,12,22,2.5f,17,2.5f,7,12,12,21.5f,7);
            path(c,12,12,12,22);path(c,7,4.5f,16.5f,9.5f);break;
        case WALL:
            c.drawRoundRect(2,3,22,21,3,3,pen);c.drawCircle(16,8,1.5f,pen);
            path(c,3,18,9,11,14,16,17,13,21,18);break;
        case BACK: path(c,15,4,7,12,15,20);break;
        case SUN:
            c.drawCircle(12,12,4,pen);
            for(int i=0;i<8;i++){c.drawLine(12,2,12,5,pen);c.rotate(45,12,12);}break;
        case MOON:
            p.moveTo(13,2);p.cubicTo(-2,2,0,25,15,21);p.quadTo(20,20,22,14);
            p.cubicTo(13,17,8,8,13,2);c.drawPath(p,pen);break;
        case DEVICE:c.drawRoundRect(3,4,21,17,2,2,pen);path(c,1,20,23,20);break;
        case PEN:path(c,4,16,17,3,21,7,8,20,3,21,4,16,8,20);path(c,14,6,18,10);break;
        }
        c.restore();
    }
}
