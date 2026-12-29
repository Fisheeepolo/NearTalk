package app.neartalk;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Density-independent artwork for the two roles, with no downloaded assets. */
@android.annotation.SuppressLint("ViewConstructor") // Created in Java with explicit artwork and tint.
final class Artwork extends View {
    static final int HERO=0, QR=1, SCAN=2, BACK=3, LOCK=4, NEXT=5, LANGUAGE=6, CHECK=7, ALERT=8, GUIDE=9, SEND=10, CLOSE=11, MIC=12, SOUND=13, WAVE=14;
    private final int kind,ink;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    Artwork(Context context,int kind,int ink){
        super(context);this.kind=kind;this.ink=ink;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    private void fill(int color){p.setColor(color);p.setStyle(Paint.Style.FILL);}
    private void pen(int color,float width){
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setColor(color);
    }
    private void box(Canvas c,float x,float y,float w,float h,float r,int color){
        fill(color);c.drawRoundRect(x,y,x+w,y+h,r,r,p);
    }
    private void dot(Canvas c,float x,float y,float r,int color){fill(color);c.drawCircle(x,y,r,p);}
    private void star(Canvas c,float x,float y,float r,int color){
        fill(color);
        Path a=path;a.rewind();
        a.moveTo(x-r,y);a.quadTo(x,y,x,y-r);a.quadTo(x,y,x+r,y);a.quadTo(x,y,x,y+r);a.quadTo(x,y,x-r,y);
        c.drawPath(a,p);
    }
    private void qr(Canvas c,int color){
        pen(color,2);
        c.drawRect(3,3,9,9,p); c.drawRect(15,3,21,9,p); c.drawRect(3,15,9,21,p);
        c.drawLine(15,15,15,17,p);c.drawLine(15,15,17,15,p);
        c.drawLine(21,19,21,21,p);c.drawLine(19,21,21,21,p);
        dot(c,21,15,1.1f,color);dot(c,15,21,1.1f,color);
    }
    private void corners(Canvas c,int color,float w){
        for(int j=0;j<4;j++) {
            pen(color,w);Path q=path;q.rewind();q.moveTo(3,8);q.lineTo(3,5);q.quadTo(3,3,5,3);q.lineTo(8,3);c.drawPath(q,p);
            c.rotate(90,12,12);
        }
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        float w=getWidth(), h=getHeight();
        if(kind==HERO){
            c.save();
            float s=Math.min(w/320f,h/174f);
            c.translate((w-320*s)/2,(h-174*s)/2);
            c.scale(s,s);hero(c);c.restore();return;
        }
        c.save();
        float s=Math.min(w,h)/24f;
        c.translate((w-24*s)/2,(h-24*s)/2);c.scale(s,s);
        pen(ink,2);
        path.rewind();
        switch(kind) {
            case QR: qr(c,ink); break;
            case SCAN: corners(c,ink,2);c.drawLine(3,12,21,12,p);break;
            case GUIDE: corners(c,ink,0.3f);break;
            case BACK: path.moveTo(14,5);path.lineTo(7,12);path.lineTo(14,19);c.drawPath(path,p);break;
            case NEXT: path.moveTo(9,6);path.lineTo(15,12);path.lineTo(9,18);c.drawPath(path,p);break;
            case LOCK:
                c.drawRoundRect(5,10,19,21,3,3,p);c.drawArc(8,3,16,12,180,180,false,p);
                c.drawLine(8,8,8,10,p);c.drawLine(16,8,16,10,p);c.drawLine(12,15,12,17,p);break;
            case LANGUAGE:
                pen(ink,1.6f);c.drawCircle(12,12,9.5f,p);c.drawOval(8,2.5f,16,21.5f,p);c.drawLine(3,12,21,12,p);break;
            case CHECK: path.moveTo(4,12);path.lineTo(10,18);path.lineTo(20,6);c.drawPath(path,p);break;
            case ALERT: c.drawCircle(12,12,9,p);c.drawLine(12,7,12,13,p);dot(c,12,17,1,ink);break;
            case SEND: path.moveTo(5,11);path.lineTo(12,4);path.lineTo(19,11);c.drawPath(path,p);c.drawLine(12,5,12,20,p);break;
            case MIC:
                c.drawRoundRect(8.5f,2,15.5f,15,3.5f,3.5f,p);
                c.drawArc(5,4,19,18,0,180,false,p);c.drawLine(12,18,12,22,p);c.drawLine(9,22,15,22,p);break;
            case SOUND:
                path.moveTo(3,9);path.lineTo(7,9);path.lineTo(12,5);path.lineTo(12,19);path.lineTo(7,15);
                path.lineTo(3,15);path.close();c.drawPath(path,p);
                c.drawArc(8,7,18,17,-47,94,false,p);
                c.drawArc(3.5f,3,21.5f,21,-43,86,false,p);break;
            case WAVE:
                for(int i=0;i<5;i++){float dy=i==2?9:i%2==0?3:6;c.drawLine(4+4*i,12-dy,4+4*i,12+dy,p);}break;
            case CLOSE: c.drawLine(6,6,18,18,p);c.drawLine(6,18,18,6,p);break;
        }
        c.restore();
    }
    private void hero(Canvas c){
        int dark=0xff073e38, lime=0xffc0f79b, mint=0xff91ddbf;
        for(int j=0;j<3;j++){
            pen(0xff287269,1.1f);c.drawCircle(160,88,70+j*28,p);
        }
        star(c,41,57,10,lime);star(c,276,119,9,mint);star(c,241,22,6,lime);
        dot(c,64,132,2,mint);dot(c,278,56,2,mint);dot(c,131,18,2,lime);
        c.save();c.rotate(-11,100,90);
        box(c,67,35,67,118,13,dark);box(c,67,31,67,118,13,0xffe5fff0);
        box(c,71,35,59,110,10,0xffaff5ce);box(c,90,39,21,4,2,dark);
        box(c,77,65,47,47,7,Color.WHITE);
        c.save();c.translate(81,69);c.scale(1.62f,1.62f);qr(c,dark);c.restore();
        box(c,89,137,23,2,1,dark);c.restore();
        c.save();c.rotate(11,220,88);
        box(c,186,35,67,118,13,dark);box(c,186,31,67,118,13,0xffe5fff0);
        box(c,190,35,59,110,10,0xff78d4b6);box(c,209,39,21,4,2,dark);
        box(c,196,64,40,22,9,Color.WHITE);box(c,207,91,36,21,9,0xff16594f);
        for(int j=0;j<3;j++){dot(c,208+j*8,75,2,dark);dot(c,218+j*7,101.5f,1.8f,lime);}
        box(c,208,137,23,2,1,dark);c.restore();
        dot(c,160,89,18,dark);dot(c,160,87,17,lime);
        pen(dark,2.1f);
        Path b=path;b.rewind();b.moveTo(154,81);b.lineTo(166,92);b.lineTo(160,97);b.lineTo(160,77);b.lineTo(166,82);b.lineTo(154,93);c.drawPath(b,p);
    }
}
