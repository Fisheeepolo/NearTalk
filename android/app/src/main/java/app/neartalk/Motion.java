package app.neartalk;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Build;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.util.FloatProperty;
import android.util.Property;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * NearTalk motion vocabulary shared by the Android screens (前端动效与质感优化方案 §2).
 *
 * <p>All durations and curves come from one table; XML copies live in
 * res/interpolator/{standard,decelerate,accelerate,spring}.xml and res/animator/press_*.xml.
 * When the system animator duration scale is 0 ({@link #enabled}) every transform animation
 * finishes on its end state immediately, while colour and ripple feedback stay untouched.
 */
final class Motion {
    static final long PRESS_IN = 90, PRESS_OUT = 220, FAST = 150, BASE = 240,
            SCREEN_IN = 300, SCREEN_OUT = 200, SHEET_IN = 320, SHEET_OUT = 220;
    static final int TAP = 0, CONFIRM = 1, REJECT = 2, LONG = 3;

    private static final float SCREEN_TRAVEL = 24f;  // dp, shared X axis
    private static final float SHOW_TRAVEL = 6f;     // dp
    private static final float BUBBLE_TRAVEL = 10f;  // dp
    private static final float BUBBLE_FROM = 0.96f;
    private static final float SWAP_FROM = 0.6f;
    private static final float POP_FROM = 0.94f;
    private static final long TEXT_OUT = 75, TEXT_IN = 120;
    private static final long PULSE_HALF = 450;      // 900 ms round trip
    private static final float PULSE_MIN = 0.45f;

    private static final Property<View, Float> SCALE_X = new FloatProperty<View>("scaleX") {
        @Override public Float get(View v) { return v.getScaleX(); }
        @Override public void setValue(View v, float value) { v.setScaleX(value); }
    };
    private static final Property<View, Float> SCALE_Y = new FloatProperty<View>("scaleY") {
        @Override public Float get(View v) { return v.getScaleY(); }
        @Override public void setValue(View v, float value) { v.setScaleY(value); }
    };

    private static Interpolator sStandard, sDecelerate, sAccelerate, sSpring;

    private Motion() { }

    // ================================================================ curves

    static Interpolator standard() {
        if (sStandard == null) sStandard = new PathInterpolator(0.2f, 0f, 0f, 1f);
        return sStandard;
    }

    static Interpolator decelerate() {
        if (sDecelerate == null) sDecelerate = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
        return sDecelerate;
    }

    static Interpolator accelerate() {
        if (sAccelerate == null) sAccelerate = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);
        return sAccelerate;
    }

    static Interpolator spring() {
        if (sSpring == null) sSpring = new PathInterpolator(0.34f, 1.56f, 0.64f, 1f);
        return sSpring;
    }

    /**
     * False when the system "Animator duration scale" is 0 (or a device policy disabled
     * animators). Scale 0 is treated as reduced motion: jump to the end state, keep colour
     * and ripple feedback.
     */
    static boolean enabled(Context c) {
        return c != null && ValueAnimator.areAnimatorsEnabled();
    }

    // ================================================================ screens

    /**
     * Page transition, shared X axis. forward=true (going to the next level): the old page
     * slides out to -24dp while fading out (200 ms, accelerate) and the new page slides in
     * from +24dp ({@link #screenIn}); forward=false mirrors the direction. RTL mirrors X.
     */
    static void screenOut(final View leaving, final boolean forward, final Runnable removed) {
        if (leaving == null) {
            if (removed != null) removed.run();
            return;
        }
        leaving.animate().cancel();
        float dist = screenTravel(leaving, forward ? -1f : 1f);
        if (!enabled(leaving.getContext()) || !leaving.isAttachedToWindow()
                || (leaving.getWidth() == 0 && leaving.getHeight() == 0)) {
            finishScreen(leaving);
            if (removed != null) removed.run();
            return;
        }
        // Let the renderer manage its layers. Forcing a pair of full-resolution
        // textures on every navigation stalls the first frame on older phones.
        leaving.animate().translationX(dist).alpha(0f).setDuration(SCREEN_OUT)
                .setInterpolator(accelerate()).withEndAction(() -> {
                    if (removed != null) removed.run();
                    finishScreen(leaving);
                }).start();
    }

    static void screenIn(View entering, boolean forward, Runnable onEntered) {
        // cancel() also drops the old removal action when home is reused mid-flight.
        entering.animate().cancel();
        if (!enabled(entering.getContext())) {
            finishScreen(entering);
            onEntered.run();
            return;
        }
        entering.setTranslationX(screenTravel(entering, forward ? 1f : -1f));
        entering.setAlpha(0f);
        entering.animate().translationX(0f).alpha(1f).setDuration(SCREEN_IN)
                .setInterpolator(decelerate()).withEndAction(onEntered).start();
    }

    private static void finishScreen(View v) {
        v.setTranslationX(0f);
        v.setAlpha(1f);
    }

    // ================================================================ layout transition

    /**
     * Call right before changing visibility or size of child views:
     * {@link TransitionManager#beginDelayedTransition} with Fade(OUT) + ChangeBounds +
     * Fade(IN), BASE, standard, ordering TOGETHER. Does nothing when parent is null, not
     * attached, not laid out yet, or motion is off.
     */
    static void beginLayout(ViewGroup parent) {
        if (parent == null || !parent.isAttachedToWindow() || !enabled(parent.getContext())) return;
        if (!parent.isLaidOut() || (parent.getWidth() == 0 && parent.getHeight() == 0)) return;
        TransitionSet set = new TransitionSet();
        set.addTransition(new Fade(Fade.OUT));
        set.addTransition(new ChangeBounds());
        set.addTransition(new Fade(Fade.IN));
        set.setOrdering(TransitionSet.ORDERING_TOGETHER);
        set.setDuration(BASE);
        set.setInterpolator(standard());
        TransitionManager.beginDelayedTransition(parent, set);
    }

    // ================================================================ show / hide one view

    /**
     * Show: VISIBLE, alpha 0->1 and translationY 6dp->0 (FAST, decelerate).
     * Hide: alpha->0 (FAST, accelerate), then GONE.
     * During initial page build (before parent is laid out), applies end state directly.
     */
    static void show(final View v, final boolean visible) {
        if (v == null) return;
        Cancelable existing = peek(v);
        boolean animating = existing != null && existing.isAnimating();
        if (!animating) {
            if (visible && v.getVisibility() == View.VISIBLE && v.getAlpha() == 1f && v.getTranslationY() == 0f) {
                return;
            }
            if (!visible && v.getVisibility() == View.GONE) {
                return;
            }
        }
        Cancelable c = begin(v);
        if (!enabled(v.getContext()) || !parentLaidOut(v)) {
            v.setTranslationY(0f);
            v.setAlpha(1f);
            v.setVisibility(visible ? View.VISIBLE : View.GONE);
            return;
        }
        if (visible) {
            if (v.getVisibility() != View.VISIBLE) {
                v.setAlpha(0f);
                v.setTranslationY(dp(v, SHOW_TRAVEL));
                v.setVisibility(View.VISIBLE);
            }
            c.running.add(animate(v, View.ALPHA, v.getAlpha(), 1f, FAST, decelerate(), () -> v.setAlpha(1f)));
            c.running.add(animate(v, View.TRANSLATION_Y, v.getTranslationY(), 0f, FAST, decelerate(),
                    () -> v.setTranslationY(0f)));
        } else {
            if (v.getVisibility() != View.VISIBLE) {
                v.setTranslationY(0f);
                v.setAlpha(1f);
                v.setVisibility(View.GONE);
                return;
            }
            c.running.add(animate(v, View.ALPHA, v.getAlpha(), 0f, FAST, accelerate(), () -> {
                v.setVisibility(View.GONE);
                v.setAlpha(1f);
                v.setTranslationY(0f);
            }));
        }
        for (Animator a : c.running) a.start();
    }

    // ================================================================ chat bubble

    /**
     * New message bubble: pivot at the bottom edge on the sender's side (mine = end side, RTL
     * mirrors), scale 0.96->1, translationY 10dp->0, alpha 0->1, BASE, decelerate.
     */
    static void bubbleIn(final View bubble, final boolean mine) {
        if (bubble == null) return;
        Cancelable c = begin(bubble);
        if (!enabled(bubble.getContext())) {
            bubble.setScaleX(1f);
            bubble.setScaleY(1f);
            bubble.setTranslationY(0f);
            bubble.setAlpha(1f);
            return;
        }
        final int ticket = c.ticket;
        float travel = dp(bubble, BUBBLE_TRAVEL);
        bubble.setScaleX(BUBBLE_FROM);
        bubble.setScaleY(BUBBLE_FROM);
        bubble.setTranslationY(travel);
        bubble.setAlpha(0f);
        onLaidOut(bubble, c, () -> {
            if (c.ticket != ticket) return;
            boolean rtl = isRtl(bubble);
            boolean rightEdge = mine != rtl;
            bubble.setPivotX(rightEdge ? bubble.getWidth() : 0f);
            bubble.setPivotY(bubble.getHeight());
        });
        c.running.add(animate(bubble, SCALE_X, BUBBLE_FROM, 1f, BASE, decelerate(), () -> bubble.setScaleX(1f)));
        c.running.add(animate(bubble, SCALE_Y, BUBBLE_FROM, 1f, BASE, decelerate(), () -> bubble.setScaleY(1f)));
        c.running.add(animate(bubble, View.TRANSLATION_Y, travel, 0f, BASE, decelerate(),
                () -> bubble.setTranslationY(0f)));
        c.running.add(animate(bubble, View.ALPHA, 0f, 1f, BASE, decelerate(), () -> bubble.setAlpha(1f)));
        for (Animator a : c.running) a.start();
    }

    // ================================================================ send <-> mic swap

    /**
     * out shrinks to 0.6 and fades out (FAST, standard), then GONE; in becomes VISIBLE at 0.6
     * and springs back to 1 (PRESS_OUT, spring) while fading in (FAST, decelerate).
     */
    static void swap(final View out, final View in) {
        if (out == null && in == null) return;
        if (out == in) {
            begin(out);
            out.setVisibility(View.VISIBLE);
            out.setScaleX(1f);
            out.setScaleY(1f);
            out.setAlpha(1f);
            return;
        }
        boolean animateOut = out != null && enabled(out.getContext()) && parentLaidOut(out)
                && out.getVisibility() == View.VISIBLE;
        if (out != null) {
            final Cancelable co = begin(out);
            if (!animateOut) {
                out.setVisibility(View.GONE);
                out.setScaleX(1f);
                out.setScaleY(1f);
                out.setAlpha(1f);
            } else {
                centerPivot(out, co);
                co.running.add(animate(out, SCALE_X, out.getScaleX(), SWAP_FROM, FAST, standard(), null));
                co.running.add(animate(out, SCALE_Y, out.getScaleY(), SWAP_FROM, FAST, standard(), null));
                co.running.add(animate(out, View.ALPHA, out.getAlpha(), 0f, FAST, standard(), () -> {
                    out.setVisibility(View.GONE);
                    out.setScaleX(1f);
                    out.setScaleY(1f);
                    out.setAlpha(1f);
                }));
                for (Animator a : co.running) a.start();
            }
        }
        if (in == null) return;
        boolean wasVisible = in.getVisibility() == View.VISIBLE && in.getAlpha() == 1f && in.getScaleX() == 1f;
        Cancelable ci = begin(in);
        in.bringToFront();
        in.setVisibility(View.VISIBLE);
        if (!enabled(in.getContext()) || !parentLaidOut(in) || wasVisible) {
            in.setScaleX(1f);
            in.setScaleY(1f);
            in.setAlpha(1f);
            return;
        }
        centerPivot(in, ci);
        in.setScaleX(SWAP_FROM);
        in.setScaleY(SWAP_FROM);
        in.setAlpha(0f);
        ObjectAnimator bounce = ObjectAnimator.ofPropertyValuesHolder(in,
                PropertyValuesHolder.ofFloat(SCALE_X, SWAP_FROM, 1f),
                PropertyValuesHolder.ofFloat(SCALE_Y, SWAP_FROM, 1f));
        bounce.setDuration(PRESS_OUT);
        bounce.setInterpolator(spring());
        bounce.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                in.setScaleX(1f);
                in.setScaleY(1f);
            }
        });
        ci.running.add(bounce);
        ci.running.add(animate(in, View.ALPHA, 0f, 1f, FAST, decelerate(), () -> in.setAlpha(1f)));
        for (Animator a : ci.running) a.start();
    }

    // ================================================================ pop in (QR, result card)

    /** QR code / result card appear: scale 0.94->1 + alpha 0->1, SHEET_IN, decelerate, centred. */
    static void popIn(final View v) {
        if (v == null) return;
        Cancelable c = begin(v);
        v.setVisibility(View.VISIBLE);
        if (!enabled(v.getContext())) {
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setAlpha(1f);
            return;
        }
        centerPivot(v, c);
        v.setScaleX(POP_FROM);
        v.setScaleY(POP_FROM);
        v.setAlpha(0f);
        c.running.add(animate(v, SCALE_X, POP_FROM, 1f, SHEET_IN, decelerate(), () -> v.setScaleX(1f)));
        c.running.add(animate(v, SCALE_Y, POP_FROM, 1f, SHEET_IN, decelerate(), () -> v.setScaleY(1f)));
        c.running.add(animate(v, View.ALPHA, 0f, 1f, SHEET_IN, decelerate(), () -> v.setAlpha(1f)));
        for (Animator a : c.running) a.start();
    }

    // ================================================================ text swap

    /**
     * Text swap: identical text returns at once; otherwise alpha->0 (75 ms, accelerate),
     * setText, alpha->1 (120 ms, decelerate). A newer call supersedes a running one.
     */
    static void crossfadeText(final TextView tv, final CharSequence text) {
        if (tv == null) return;
        final CharSequence next = text == null ? "" : text;
        final CharSequence current = tv.getText();
        Cancelable previous = peek(tv);
        if (previous != null && next.toString().equals(previous.pendingText)) return;
        if (current != null && current.toString().equals(next.toString())) {
            // A → B → A during fade-out must not commit the stale B.
            if (previous != null && previous.pendingText != null) {
                previous.supersede();
                tv.setAlpha(1f);
            }
            return;
        }
        final Cancelable c = begin(tv);
        if (!enabled(tv.getContext()) || !tv.isLaidOut() || tv.getVisibility() != View.VISIBLE) {
            tv.setAlpha(1f);
            tv.setText(next);
            return;
        }
        final int ticket = c.ticket;
        c.pendingText = next.toString();
        c.running.add(animate(tv, View.ALPHA, tv.getAlpha(), 0f, TEXT_OUT, accelerate(), () -> {
            if (c.ticket != ticket) return;
            c.pendingText = null;
            tv.setText(next);
            if (!enabled(tv.getContext())) {
                tv.setAlpha(1f);
                return;
            }
            ObjectAnimator in = animate(tv, View.ALPHA, 0f, 1f, TEXT_IN, decelerate(),
                    () -> tv.setAlpha(1f));
            c.running.add(in);
            in.start();
        }));
        for (Animator a : c.running) a.start();
    }

    // ================================================================ progress

    /** Glide a ProgressBar's progress to {@code to} ("progress", BASE, standard). */
    static void progress(final ProgressBar bar, final int to) {
        if (bar == null) return;
        if (bar.getProgress() == to) return;
        Cancelable c = begin(bar);
        if (!enabled(bar.getContext()) || !bar.isLaidOut()) {
            bar.setProgress(to);
            return;
        }
        ObjectAnimator a = ObjectAnimator.ofInt(bar, "progress", bar.getProgress(), to);
        a.setDuration(BASE);
        a.setInterpolator(standard());
        c.running.add(a);
        a.start();
    }

    // ================================================================ waiting pulse

    /** "Translating" breath: alpha 1 <-> 0.45, 900 ms per round trip, forever. */
    static void pulse(final View v) {
        if (v == null) return;
        Cancelable c = begin(v);
        v.setAlpha(1f);
        if (!enabled(v.getContext())) return;
        ObjectAnimator a = ObjectAnimator.ofFloat(v, View.ALPHA, 1f, PULSE_MIN);
        a.setDuration(PULSE_HALF);
        a.setInterpolator((TimeInterpolator) t -> (float) (0.5 - 0.5 * Math.cos(Math.PI * t)));
        a.setRepeatCount(ValueAnimator.INFINITE);
        a.setRepeatMode(ValueAnimator.REVERSE);
        // Unlike finite animations, a pulse would keep an abandoned conversation alive.
        v.addOnAttachStateChangeListener(STOP_PULSE_ON_DETACH);
        c.pulsing = v;
        c.running.add(a);
        a.start();
    }

    private static final View.OnAttachStateChangeListener STOP_PULSE_ON_DETACH =
            new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) { }
                @Override public void onViewDetachedFromWindow(View v) { stopPulse(v); }
            };

    /** Cancel the pulse and reset alpha to 1. */
    static void stopPulse(View v) {
        if (v == null) return;
        Cancelable c = peek(v);
        if (c != null) c.supersede();
        v.setAlpha(1f);
    }

    // ================================================================ top banner

    /** Banner slides down from -100% of its height while fading in (BASE, decelerate). */
    static void slideDown(final View banner) {
        if (banner == null) return;
        if (banner.getVisibility() == View.VISIBLE && banner.getAlpha() == 1f && banner.getTranslationY() == 0f) {
            Cancelable existing = peek(banner);
            if (existing == null || !existing.isAnimating()) return;
        }
        Cancelable c = begin(banner);
        if (!enabled(banner.getContext()) || !parentLaidOut(banner)) {
            banner.setTranslationY(0f);
            banner.setAlpha(1f);
            banner.setVisibility(View.VISIBLE);
            return;
        }
        final int ticket = c.ticket;
        banner.setVisibility(View.VISIBLE);
        banner.setAlpha(0f);
        onLaidOut(banner, c, () -> {
            if (c.ticket != ticket) return;
            float from = banner.getHeight() > 0 ? -banner.getHeight() : -dp(banner, 48f);
            banner.setTranslationY(from);
            ObjectAnimator ty = animate(banner, View.TRANSLATION_Y, from, 0f, BASE, decelerate(),
                    () -> banner.setTranslationY(0f));
            ObjectAnimator al = animate(banner, View.ALPHA, 0f, 1f, BASE, decelerate(),
                    () -> banner.setAlpha(1f));
            c.running.add(ty);
            c.running.add(al);
            ty.start();
            al.start();
        });
    }

    /**
     * Reverse: slide back up to -100% of its height while fading out (FAST, accelerate), then
     * GONE and {@code end}.
     */
    static void slideUp(final View banner, final Runnable end) {
        if (banner == null) {
            if (end != null) end.run();
            return;
        }
        Cancelable c = begin(banner);
        if (!enabled(banner.getContext()) || banner.getVisibility() != View.VISIBLE
                || banner.getHeight() == 0) {
            banner.setTranslationY(0f);
            banner.setAlpha(1f);
            banner.setVisibility(View.GONE);
            if (end != null) end.run();
            return;
        }
        c.running.add(animate(banner, View.TRANSLATION_Y, banner.getTranslationY(), -banner.getHeight(),
                FAST, accelerate(), () -> {
                    banner.setVisibility(View.GONE);
                    banner.setTranslationY(0f);
                    banner.setAlpha(1f);
                    if (end != null) end.run();
                }));
        c.running.add(animate(banner, View.ALPHA, banner.getAlpha(), 0f, FAST, accelerate(), null));
        for (Animator a : c.running) a.start();
    }

    // ================================================================ haptics

    /**
     * TAP = KEYBOARD_TAP; CONFIRM = API 30+ CONFIRM else VIRTUAL_KEY;
     * REJECT = API 30+ REJECT else LONG_PRESS; LONG = LONG_PRESS.
     */
    @SuppressLint("InlinedApi")
    static void haptic(View v, int kind) {
        if (v == null) return;
        int constant;
        switch (kind) {
            case CONFIRM:
                constant = Build.VERSION.SDK_INT >= 30
                        ? HapticFeedbackConstants.CONFIRM
                        : HapticFeedbackConstants.VIRTUAL_KEY;
                break;
            case REJECT:
                constant = Build.VERSION.SDK_INT >= 30
                        ? HapticFeedbackConstants.REJECT
                        : HapticFeedbackConstants.LONG_PRESS;
                break;
            case LONG:
                constant = HapticFeedbackConstants.LONG_PRESS;
                break;
            case TAP:
            default:
                constant = HapticFeedbackConstants.KEYBOARD_TAP;
                break;
        }
        int flags = kind == LONG ? HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING : 0;
        v.performHapticFeedback(constant, flags);
    }

    // ================================================================ internals

    private static ObjectAnimator animate(final View v, Property<View, Float> property,
                                          float from, float to, long duration, Interpolator curve,
                                          final Runnable end) {
        ObjectAnimator a = ObjectAnimator.ofFloat(v, property, from, to);
        a.setDuration(duration);
        a.setInterpolator(curve);
        if (end != null) {
            a.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled;

                @Override public void onAnimationCancel(Animator anim) {
                    cancelled = true;
                }

                @Override public void onAnimationEnd(Animator anim) {
                    if (!cancelled) end.run();
                }
            });
        }
        return a;
    }

    private static boolean isRtl(View v) {
        int dir = v.isLaidOut()
                ? v.getLayoutDirection()
                : v.getResources().getConfiguration().getLayoutDirection();
        return dir == View.LAYOUT_DIRECTION_RTL;
    }

    private static boolean parentLaidOut(View v) {
        if (!v.isAttachedToWindow()) return false;
        if (v.getParent() instanceof View) {
            return ((View) v.getParent()).isLaidOut();
        }
        return v.isLaidOut();
    }

    private static void centerPivot(final View v, final Cancelable c) {
        if (Build.VERSION.SDK_INT >= 28) {
            v.resetPivot();
            return;
        }
        final int ticket = c.ticket;
        onLaidOut(v, c, () -> {
            if (c.ticket != ticket) return;
            v.setPivotX(v.getWidth() / 2f);
            v.setPivotY(v.getHeight() / 2f);
        });
    }

    private static void onLaidOut(final View v, final Cancelable c, final Runnable action) {
        if (v.getWidth() > 0 && v.getHeight() > 0) {
            action.run();
            return;
        }
        View.OnLayoutChangeListener listener = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                view.removeOnLayoutChangeListener(this);
                c.layoutWatcher = null;
                action.run();
            }
        };
        c.layoutWatcher = () -> v.removeOnLayoutChangeListener(listener);
        v.addOnLayoutChangeListener(listener);
    }

    private static float screenTravel(View v, float direction) {
        return dp(v, SCREEN_TRAVEL) * direction * (isRtl(v) ? -1f : 1f);
    }

    private static float dp(View v, float value) {
        return value * v.getResources().getDisplayMetrics().density;
    }

    private static Cancelable begin(View v) {
        Cancelable c = peek(v);
        if (c == null) {
            c = new Cancelable();
            v.setTag(R.id.motion_tag_state, c);
        } else {
            c.supersede();
        }
        return c;
    }

    private static Cancelable peek(View v) {
        Object tag = v.getTag(R.id.motion_tag_state);
        return tag instanceof Cancelable ? (Cancelable) tag : null;
    }

    /** Per-view Motion state stored in a view tag so no static View references are retained. */
    private static final class Cancelable {
        final ArrayList<Animator> running = new ArrayList<>();
        Runnable layoutWatcher;
        int ticket;
        String pendingText;
        View pulsing;

        boolean isAnimating() {
            for (Animator a : running) if (a.isStarted()) return true;
            return layoutWatcher != null;
        }

        void supersede() {
            ticket++;
            pendingText = null;
            if (pulsing != null) {
                pulsing.removeOnAttachStateChangeListener(STOP_PULSE_ON_DETACH);
                pulsing = null;
            }
            if (layoutWatcher != null) {
                Runnable w = layoutWatcher;
                layoutWatcher = null;
                w.run();
            }
            if (running.isEmpty()) return;
            ArrayList<Animator> list = new ArrayList<>(running);
            running.clear();
            for (Animator a : list) {
                a.removeAllListeners();
                a.cancel();
            }
        }
    }
}
