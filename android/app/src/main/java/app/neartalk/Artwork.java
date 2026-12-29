package app.neartalk;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Density-independent artwork for the two roles, with no downloaded assets. */
@android.annotation.SuppressLint("ViewConstructor") // Created in Java with explicit artwork and tint.
final class Artwork extends View {
    static final int HERO=0, QR=1, SCAN=2, BACK=3, LOCK=4, NEXT=5, LANGUAGE=6, CHECK=7, ALERT=8,
            GUIDE=9, SEND=10, CLOSE=11, MIC=12, WAVE=13, BOOK=14, SHARE=15, DOWN=16, SWAP=17,
            GUEST=18, LOCAL=19, TRASH=20, ADD=21, CASE=22, CHAT=23, TUNE=24, BLUETOOTH=25;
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
            float s=Math.min(w/208f,h/162f);
            c.translate((w-208*s)/2,(h-162*s)/2);
            c.scale(s,s);hero(c);c.restore();return;
        }
        if(kind==CHAT){
            c.save();
            float s=Math.min(w/100f,h/72f);
            c.translate((w-100*s)/2,(h-72*s)/2);c.scale(s,s);
            star(c,8,44,5,0xff8dd0b3);star(c,89,16,7,0xff76b59b);
            c.save();c.rotate(-9,39,29);
            box(c,16,9,47,36,14,0xffb5e7cf);
            path.rewind();path.moveTo(23,36);path.lineTo(24,50);path.lineTo(38,39);c.drawPath(path,p);
            pen(0xff579680,3);c.drawLine(29,22,48,22,p);c.drawLine(29,29,38,29,p);c.restore();
            c.save();c.rotate(7,65,43);
            box(c,39,26,45,34,14,0xff438f7f);
            path.rewind();path.moveTo(60,54);path.lineTo(77,66);path.lineTo(77,51);c.drawPath(path,p);
            for(int i=0;i<3;i++)dot(c,53+i*8,43,2.3f,0xfff4ffed);
            c.restore();c.restore();return;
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
            case DOWN: path.moveTo(6,9);path.lineTo(12,15);path.lineTo(18,9);c.drawPath(path,p);break;
            case SWAP:
                path.moveTo(3,7.5f);path.lineTo(20,7.5f);path.lineTo(16,3.5f);
                path.moveTo(21,16.5f);path.lineTo(4,16.5f);path.lineTo(8,20.5f);
                c.drawPath(path,p);break;
            case BOOK:
                pen(ink,1.8f);
                path.moveTo(2.5f,4.5f);path.quadTo(7,3,12,5.5f);path.quadTo(17,3,21.5f,4.5f);
                path.lineTo(21.5f,18.5f);path.quadTo(17,17,12,20);path.quadTo(7,17,2.5f,18.5f);
                path.close();c.drawPath(path,p);c.drawLine(12,5.5f,12,20,p);break;
            case SHARE:
                pen(ink,1.8f);c.drawCircle(5,12,2.7f,p);c.drawCircle(18,5,2.7f,p);c.drawCircle(18,19,2.7f,p);
                c.drawLine(7.4f,10.7f,15.6f,6.3f,p);c.drawLine(7.4f,13.3f,15.6f,17.7f,p);break;
            case GUEST:
                pen(ink,1.7f);c.drawRoundRect(2.5f,3.5f,21.5f,20.5f,3.5f,3.5f,p);
                c.drawLine(3,9,21,9,p);dot(c,6.4f,6.3f,.85f,ink);dot(c,9.6f,6.3f,.85f,ink);
                pen(ink,1.65f);c.drawLine(8.6f,14.8f,15.4f,14.8f,p);
                c.drawLine(12.9f,12.3f,15.4f,14.8f,p);c.drawLine(12.9f,17.3f,15.4f,14.8f,p);break;
            case LOCAL:
                pen(ink,1.65f);
                path.moveTo(7,14);path.lineTo(3,16);path.lineTo(3,6);path.quadTo(3,3,6,3);
                path.lineTo(14,3);path.quadTo(17,3,17,6);path.lineTo(17,7);c.drawPath(path,p);
                path.rewind();path.moveTo(21,21);path.lineTo(17,18.5f);path.lineTo(11,18.5f);
                path.quadTo(8,18.5f,8,15.5f);path.lineTo(8,12);path.quadTo(8,9,11,9);
                path.lineTo(18,9);path.quadTo(21,9,21,12);path.close();c.drawPath(path,p);
                for(int i=0;i<3;i++)dot(c,11.5f+3*i,13.8f,.86f,ink);break;
            case TRASH:
                pen(ink,1.85f);c.drawLine(4,6,20,6,p);c.drawLine(10,3,14,3,p);
                path.moveTo(6,6);path.lineTo(7,20);path.quadTo(7,21,9,21);path.lineTo(15,21);
                path.quadTo(17,21,17,20);path.lineTo(18,6);c.drawPath(path,p);
                c.drawLine(10,10,10.5f,17,p);c.drawLine(14,10,13.5f,17,p);break;
            case ADD: c.drawLine(5,12,19,12,p);c.drawLine(12,5,12,19,p);break;
            case CASE:
                pen(ink,1.8f);c.drawRoundRect(2.5f,6,21.5f,20,3,3,p);c.drawLine(7,6,7,20,p);c.drawLine(17,6,17,20,p);
                path.moveTo(9,6);path.lineTo(9,4);path.quadTo(9,3,10,3);path.lineTo(14,3);path.quadTo(15,3,15,4);path.lineTo(15,6);c.drawPath(path,p);break;
            case TUNE:
                pen(ink,1.8f);
                for(int i=0;i<2;i++){
                    c.drawLine(3,7,6,7,p);c.drawLine(12,7,21,7,p);c.drawCircle(9,7,3,p);c.rotate(180,12,12);
                }
                break;
            case BLUETOOTH:
                path.moveTo(5.5f,6);path.lineTo(17.5f,16.5f);path.lineTo(11.5f,22);
                path.lineTo(11.5f,2);path.lineTo(17.5f,7.5f);path.lineTo(5.5f,18);c.drawPath(path,p);break;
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
            case WAVE:
                for(int i=0;i<5;i++){float dy=i==2?9:i%2==0?3:6;c.drawLine(4+4*i,12-dy,4+4*i,12+dy,p);}break;
            case CLOSE: c.drawLine(6,6,18,18,p);c.drawLine(6,18,18,6,p);break;
        }
        c.restore();
    }
    private void hero(Canvas c){
        int dark=0xff034139, lime=0xffcafa97, mint=0xff89dbbc;
        for(int j=0;j<3;j++){
            pen(0xff247467,1.1f);c.drawCircle(108,81,54+j*12,p);
        }
        star(c,19,54,8,lime);star(c,190,117,7,mint);star(c,165,12,5,lime);
        dot(c,32,128,2,mint);dot(c,189,60,2,mint);dot(c,90,17,2,lime);
        c.save();c.rotate(-12,68,82);
        box(c,34,31,65,112,13,dark);box(c,34,27,65,112,13,0xffedfff5);
        box(c,38,31,57,104,10,0xffaff5ce);box(c,56,35,21,4,2,dark);
        box(c,44,59,45,45,7,Color.WHITE);
        c.save();c.translate(48,63);c.scale(1.53f,1.53f);qr(c,dark);c.restore();
        box(c,56,125,21,2,1,dark);c.restore();
        c.save();c.rotate(11,140,80);
        box(c,113,26,65,114,13,dark);box(c,113,22,65,114,13,0xffecfff4);
        box(c,117,26,57,106,10,0xff76d2b3);box(c,135,30,21,4,2,dark);
        box(c,123,51,39,22,9,Color.WHITE);box(c,133,80,35,21,9,0xff16594f);
        for(int j=0;j<3;j++){dot(c,136+j*7,62,2,dark);dot(c,143+j*7,90.5f,1.8f,lime);}
        box(c,135,122,21,2,1,dark);c.restore();
        dot(c,106,85,18,dark);dot(c,106,83,17,lime);
        pen(dark,2.1f);
        Path b=path;b.rewind();b.moveTo(100,77);b.lineTo(112,88);b.lineTo(106,93);b.lineTo(106,73);b.lineTo(112,78);b.lineTo(100,89);c.drawPath(b,p);
    }
}
