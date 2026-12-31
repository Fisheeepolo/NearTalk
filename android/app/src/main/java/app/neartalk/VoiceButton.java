package app.neartalk;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.content.Context;
import android.graphics.Typeface;
import android.util.FloatProperty;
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
    private static final float HELD_SCALE=0.97f;
    private static final FloatProperty<VoiceButton> SCALE_X=new FloatProperty<>("scaleX"){
        @Override public Float get(VoiceButton v){return v.getScaleX();}
        @Override public void setValue(VoiceButton v,float value){v.setScaleX(value);}
    };
    private static final FloatProperty<VoiceButton> SCALE_Y=new FloatProperty<>("scaleY"){
        @Override public Float get(VoiceButton v){return v.getScaleY();}
        @Override public void setValue(VoiceButton v,float value){v.setScaleY(value);}
    };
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
    private boolean discard,finishingTouch,held,pulsing;
    private ObjectAnimator scale;

    VoiceButton(Context context,boolean chinese,boolean shared,boolean primary,Listener events,
                Supplier<String> language,BooleanSupplier allowed,Predicate<String> confirm){
        super(context);
        this.chinese=chinese;this.shared=shared;this.primary=primary;this.events=events;
        this.source=language;this.allowed=allowed;this.confirm=confirm;
        slop=ViewConfiguration.get(context).getScaledTouchSlop();
        setGravity(Gravity.CENTER);setOrientation(HORIZONTAL);setMinimumHeight(dp(shared?62:52));
        int inset=dp(shared?12:12);
        setPadding(inset,dp(shared?12:9),inset,dp(shared?12:9));setFocusable(true);
        // Shadows and the press scale bounce must not be clipped by the holder.
        setClipChildren(false);setClipToPadding(false);
        int ink = primary
                ? context.getColor(R.color.nt_primary_on)
                : context.getColor(shared ? R.color.nt_honey : R.color.nt_active);
        FrameLayout symbol=new FrameLayout(context);
        symbol.setClipChildren(false);symbol.setClipToPadding(false);
        icon=new Artwork(context,Artwork.MIC,ink);
        wave=new Artwork(context,Artwork.WAVE,ink);
        symbol.addView(icon,LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT);
        symbol.addView(wave,LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT);
        int size=dp(shared?21:19);
        addView(symbol,size,size);
        label=new TextView(context);
        label.setGravity(Gravity.CENTER);label.setTextSize(shared?16:14);label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setPadding(dp(7),0,0,0);label.setTextColor(ink);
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
    private float dpf(float n){return n*getResources().getDisplayMetrics().density;}
    void refresh(){
        String name=Wire.display(tag());
        String hold=chinese?"按住说话":"Hold to speak";
        label.setText(shared?name:hold);
        setContentDescription(hold+" · "+name);
        showHeld(false,false);
    }
    void showHeld(boolean held,boolean cancel){
        Context ctx=getContext();
        int radius = shared ? 21 : 18;
        // Surface: rest, recording (held) and slide-up-to-cancel states.
        if(!held){
            if(primary)Surfaces.apply(this,Surfaces.Kind.PRIMARY,ctx.getColor(R.color.nt_primary),radius,0);
            else if(shared)Surfaces.apply(this,Surfaces.Kind.ACCENT,ctx.getColor(R.color.nt_butter),radius,ctx.getColor(R.color.nt_butter_line));
            else Surfaces.apply(this,Surfaces.Kind.SECONDARY,ctx.getColor(R.color.nt_secondary_bg),radius,ctx.getColor(R.color.nt_secondary_line));
        }else if(cancel){
            if(primary)Surfaces.apply(this,Surfaces.Kind.DANGER,ctx.getColor(R.color.nt_rust),radius,0);
            else Surfaces.apply(this,Surfaces.Kind.SECONDARY,ctx.getColor(R.color.nt_rose),radius,ctx.getColor(R.color.nt_rust));
        }else{
            if(primary)Surfaces.apply(this,Surfaces.Kind.PRIMARY,ctx.getColor(R.color.nt_brand),radius,0);
            else if(shared)Surfaces.apply(this,Surfaces.Kind.ACCENT,ctx.getColor(R.color.nt_butter_foot),radius,ctx.getColor(R.color.nt_honey));
            else Surfaces.apply(this,Surfaces.Kind.SECONDARY,ctx.getColor(R.color.nt_hint),radius,ctx.getColor(R.color.nt_brand));
        }
        // VoiceButton handles touch hold/release scaling directly in onTouchEvent, so clear
        // StateListAnimator to prevent its rest state from overriding HELD_SCALE.
        setStateListAnimator(null);
        boolean wasHeld=this.held;
        this.held=held;
        if(!Motion.enabled(ctx) || !isAttachedToWindow()){
            // Initial build (before attach): apply the end state directly.
            cancelScale();
            setScaleX(1f);setScaleY(1f);
            setTranslationZ(0f);
            pulsing=false;
            Motion.stopPulse(wave);
            wave.setVisibility(held?VISIBLE:INVISIBLE);
            icon.setVisibility(held?INVISIBLE:VISIBLE);
            icon.setAlpha(held?0f:1f);wave.setAlpha(held?1f:0f);
            return;
        }
        // Both glyphs stay VISIBLE; alpha swaps them so the layout never jumps.
        icon.setVisibility(VISIBLE);wave.setVisibility(VISIBLE);
        if(held){
            cancelScale();
            scale=ObjectAnimator.ofPropertyValuesHolder(this,
                    PropertyValuesHolder.ofFloat(SCALE_X,getScaleX(),HELD_SCALE),
                    PropertyValuesHolder.ofFloat(SCALE_Y,getScaleY(),HELD_SCALE));
            scale.setDuration(Motion.duration(ctx, Motion.PRESS_IN));scale.setInterpolator(Motion.standard());
            scale.start();
            setTranslationZ(-dpf(primary?2f:1f));
            fade(icon,0f);
            if(cancel){
                pulsing=false;
                Motion.stopPulse(wave);
                fade(wave,1f);
            }else if(!pulsing){
                // Only restart the breath when it is not already running (slide in/out of cancel).
                pulsing=true;
                Motion.pulse(wave);
            }
        }else{
            cancelScale();
            if(wasHeld){
                scale=ObjectAnimator.ofPropertyValuesHolder(this,
                        PropertyValuesHolder.ofFloat(SCALE_X,getScaleX(),1f),
                        PropertyValuesHolder.ofFloat(SCALE_Y,getScaleY(),1f));
                scale.setDuration(Motion.duration(ctx, Motion.PRESS_OUT));scale.setInterpolator(Motion.spring());
                scale.start();
            }else{
                setScaleX(1f);setScaleY(1f);
            }
            setTranslationZ(0f);
            pulsing=false;
            Motion.stopPulse(wave);
            fade(icon,1f);fade(wave,0f);
        }
    }
    private void cancelScale(){
        if(scale!=null){ObjectAnimator a=scale;scale=null;a.cancel();}
    }
    private void fade(final Artwork view,float target){
        if(view.getAlpha()==target)return;
        ObjectAnimator a=ObjectAnimator.ofFloat(view,ALPHA,view.getAlpha(),target);
        a.setDuration(Motion.duration(getContext(), Motion.FAST));a.setInterpolator(Motion.standard());
        a.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator anim){view.setAlpha(target);}
        });
        a.start();
    }
    @Override public boolean performClick(){return super.performClick();}
    @Override public boolean onTouchEvent(MotionEvent event){
        if(!isEnabled() && pointer==-1)return false;
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                pointer=event.getPointerId(0);initialY=event.getRawY();discard=false;
                getParent().requestDisallowInterceptTouchEvent(true);
                Motion.haptic(this,Motion.TAP);
                events.down(this);return true;
            case MotionEvent.ACTION_MOVE:
                if(pointer==-1)return true;
                boolean outside=event.getRawY()<initialY-dp(42) || event.getX()<-slop ||
                        event.getX()>getWidth()+slop || event.getY()>getHeight()+slop;
                if(discard!=outside){
                    discard=outside;
                    Motion.haptic(this,outside?Motion.REJECT:Motion.TAP);
                    events.slide(this,discard);
                }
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
