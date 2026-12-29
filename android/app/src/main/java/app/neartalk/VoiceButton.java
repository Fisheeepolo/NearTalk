package app.neartalk;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Hold and lift for touch. TalkBack, Enter and D-pad activation use start/stop. */
// Programmatic only. Gesture callbacks and the language supplier are required.
@android.annotation.SuppressLint("ViewConstructor")
final class VoiceButton extends LinearLayout {
    interface Listener {
        void down(VoiceButton key);
        void slide(VoiceButton key,boolean cancel);
        void up(VoiceButton key,boolean cancel);
        void click(VoiceButton key);
    }
    private final Listener events;
    private final boolean chinese,shared,primary;
    private final Supplier<String> source;
    final BooleanSupplier allowed;
    final Predicate<String> confirm;
    private final TextView label;
    private final Artwork icon;
    private final int slop;
    private float initialY;
    private int pointer=-1;
    private boolean discard,finishingTouch;

    VoiceButton(Context context,boolean chinese,boolean shared,boolean primary,Listener events,
                Supplier<String> language,BooleanSupplier allowed,Predicate<String> confirm){
        super(context);
        this.chinese=chinese;this.shared=shared;this.primary=primary;this.events=events;
        this.source=language;this.allowed=allowed;this.confirm=confirm;
        slop=ViewConfiguration.get(context).getScaledTouchSlop();
        setGravity(Gravity.CENTER);setOrientation(HORIZONTAL);setMinimumHeight(dp(50));
        setPadding(dp(7),dp(8),dp(7),dp(8));setFocusable(true);
        icon=new Artwork(context,Artwork.MIC,primary?0xffffffff:0xff076257);
        addView(icon,dp(21),dp(21));
        label=new TextView(context);
        label.setGravity(Gravity.CENTER);label.setTextSize(15);label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setPadding(dp(5),0,0,0);label.setMaxLines(2);label.setIncludeFontPadding(false);
        label.setTextColor(primary?0xffffffff:0xff07574e);
        addView(label,LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT);
        setSoundEffectsEnabled(false);
        setOnClickListener(v->{
            if(finishingTouch)events.up(this,false);
            else events.click(this);
        });
        refresh();
    }
    String tag(){return source.get();}
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    void refresh(){
        String name=Wire.display(tag());
        String hold=chinese?"按住说话":"Hold to speak";
        label.setText(shared?name:hold);
        setContentDescription(hold+" · "+name);
        showHeld(false,false);
    }
    void showHeld(boolean held,boolean cancel){
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(primary?(held?(cancel?0xff993c2c:0xff06483f):0xff076257)
                :(held?(cancel?0xffffe6df:0xffcef3dd):0xffffffff));
        bg.setCornerRadius(dp(17));
        if(!primary)bg.setStroke(dp(1),held?0xff348a73:0xffc2dad0);
        setBackground(bg);
        icon.setScaleX(held?1.12f:1);icon.setScaleY(held?1.12f:1);
    }
    @Override public boolean performClick(){return super.performClick();}
    @Override public boolean onTouchEvent(MotionEvent event){
        if(!isEnabled() && pointer==-1)return false;
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                pointer=event.getPointerId(0);initialY=event.getRawY();discard=false;
                getParent().requestDisallowInterceptTouchEvent(true);
                events.down(this);return true;
            case MotionEvent.ACTION_MOVE:
                if(pointer==-1)return true;
                boolean outside=event.getRawY()<initialY-dp(42) || event.getX()<-slop ||
                        event.getX()>getWidth()+slop || event.getY()>getHeight()+slop;
                if(discard!=outside){discard=outside;events.slide(this,discard);}
                return true;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_UP:
                if(pointer!=-1){
                    boolean cancel=discard || event.getActionMasked()!=MotionEvent.ACTION_UP
                            || event.getPointerId(0)!=pointer || event.getRawY()<initialY-dp(42);
                    pointer=-1;
                    if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
                    if(cancel || !isEnabled())events.up(this,true);
                    else{
                        // A lift completes this hold. Keyboard and accessibility
                        // clicks without a preceding touch still toggle recording.
                        finishingTouch=true;
                        try{performClick();}finally{finishingTouch=false;}
                    }
                }
                return true;
            default:return true;
        }
    }
}
