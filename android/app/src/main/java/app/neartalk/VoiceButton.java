package app.neartalk;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.FrameLayout;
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
    private final Artwork icon,wave;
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
        setGravity(Gravity.CENTER);setOrientation(HORIZONTAL);setMinimumHeight(dp(52));
        int inset=dp(shared?9:12);
        setPadding(inset,dp(9),inset,dp(9));setFocusable(true);
        int ink = primary ? context.getColor(R.color.nt_primary_on) : context.getColor(R.color.nt_active);
        FrameLayout symbol=new FrameLayout(context);
        icon=new Artwork(context,Artwork.MIC,ink);
        wave=new Artwork(context,Artwork.WAVE,ink);
        symbol.addView(icon,LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT);
        symbol.addView(wave,LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT);
        int size=dp(shared?21:19);
        addView(symbol,size,size);
        label=new TextView(context);
        label.setGravity(Gravity.CENTER);label.setTextSize(shared?15:14);label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setPadding(dp(5),0,0,0);label.setTextColor(ink);
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if(!shared)label.setMaxWidth(dp(100));
        addView(label,LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT);
        setSoundEffectsEnabled(false);
        setOnClickListener(v->{
            if(finishingTouch)events.up(this,false);
            else events.click(this);
        });
        refresh();
    }
    String tag(){return source.get();}
    @Override public CharSequence getAccessibilityClassName(){return Button.class.getName();}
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
        Context ctx = getContext();
        bg.setColor(primary
                ? (held ? (cancel ? ctx.getColor(R.color.nt_rust) : ctx.getColor(R.color.nt_brand)) : ctx.getColor(R.color.nt_primary))
                : (held ? (cancel ? ctx.getColor(R.color.nt_rose) : ctx.getColor(R.color.nt_hint)) : ctx.getColor(R.color.nt_rail)));
        bg.setCornerRadius(dp(18));
        if(!primary && held)bg.setStroke(dp(1),cancel ? ctx.getColor(R.color.nt_rust) : ctx.getColor(R.color.nt_brand));
        setBackground(bg);
        // Keep the original touch bounds, even if a translated label wraps.
        icon.setVisibility(held?INVISIBLE:VISIBLE);
        wave.setVisibility(held?VISIBLE:INVISIBLE);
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
