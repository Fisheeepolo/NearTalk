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
import android.provider.Settings;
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
import androidx.core.view.OneShotPreDrawListener;

import java.util.ArrayList;

/**
 * NearTalk motion vocabulary shared by the Android screens.
 *
 * <p>All enter/screen transitions synchronize on {@link OneShotPreDrawListener} so main-thread
 * view inflation, measurement, and layout never consume the animation timeline before frame 1.
 * When the system animator duration scale is 0 ({@link #enabled}) every transform animation
 * finishes on its end state immediately, while colour and ripple feedback stay untouched.
 */
final class Motion {
    static final long PRESS_IN = 90, PRESS_OUT = 220, FAST = 190, BASE = 260,
            SCREEN_IN = 340, SCREEN_OUT = 250, SHEET_IN = 340, SHEET_OUT = 230,
            TAP_SETTLE = 65;
    static final int TAP = 0, CONFIRM = 1, REJECT = 2, LONG = 3;

    private static final float SCREEN_ENTER_FORWARD = 38f;  // dp
    private static final float SCREEN_LEAVE_FORWARD = 20f;  // dp
    private static final float SCREEN_ENTER_BACK = 22f;     // dp
    private static final float SCREEN_LEAVE_BACK = 40f;     // dp
    private static final float SCREEN_SCALE_FROM = 0.985f;
    private static final float SHOW_TRAVEL = 10f;           // dp
    private static final float BUBBLE_TRAVEL = 14f;         // dp
    private static final float BUBBLE_FROM = 0.94f;
    private static final float SWAP_FROM = 0.85f;
    private static final float POP_FROM = 0.92f;
    private static final float POP_TRAVEL = 12f;            // dp
    private static final float TEXT_TRAVEL = 3f;            // dp
    private static final long TEXT_OUT = 95, TEXT_IN = 160;
    private static final long PULSE_HALF = 480;             // 960 ms round trip
    private static final float PULSE_MIN = 0.68f;
    private static final float MAX_SCALE_COMPENSATION = 2.2f;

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

    // ================================================================ curves & timing

    static Interpolator standard() {
        if (sStandard == null) sStandard = new PathInterpolator(0.2f, 0f, 0f, 1f);
        return sStandard;
    }

    static Interpolator decelerate() {
        if (sDecelerate == null) sDecelerate = new PathInterpolator(0.16f, 0.84f, 0.3f, 1f);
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
        return c != null && ValueAnimator.areAnimatorsEnabled() && animatorScale(c) > 0f;
    }

    static float animatorScale(Context c) {
        if (c == null) return 0f;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                return ValueAnimator.getDurationScale();
            }
            return Settings.Global.getFloat(c.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        } catch (RuntimeException ignored) {
            return 1f;
        }
    }

    /**
     * Keep animations noticeably snappier when the user selected a sub-1x system scale
     * (e.g. 0.5x on HarmonyOS/Android) without collapsing them below human visibility:
     * wall-clock time scales with sqrt(scale) for 0 < scale < 1, stays exact at 1x,
     * and stays 0 when animations are disabled.
     */
    static long adjustDuration(long baseMs, float scale) {
        if (baseMs <= 0 || scale <= 0f) return 0L;
        if (scale >= 1f) return baseMs;
        double factor = Math.min(MAX_SCALE_COMPENSATION, 1.0 / Math.sqrt(scale));
        return Math.round(baseMs * factor);
    }

    static long duration(Context c, long baseMs) {
        if (!enabled(c)) return 0L;
        return adjustDuration(baseMs, animatorScale(c));
    }

    /** Cancel any running Motion animators or pending pre-draw callbacks on {@code v}. */
    static void cancel(View v) {
        if (v == null) return;
        v.animate().cancel();
        Cancelable c = peek(v);
        if (c != null) c.supersede();
    }

    // ================================================================ screens

    /**
     * Synchronized shared-axis screen transition.
     *
     * <p>Places {@code entering} at its off-screen initial pose immediately and waits for
     * {@link OneShotPreDrawListener} on {@code entering} so XML inflation, child construction,
     * measure, and layout finish before frame 1. Both {@code leaving} and {@code entering}
     * then start together on the exact first rendered frame.
     */
    static void screenTransition(final View leaving, final View entering, final boolean forward,
                                 final Runnable onLeavingDone, final Runnable onEntered) {
        if (entering == null) {
            if (leaving != null) {
                cancel(leaving);
                finishScreen(leaving);
            }
            if (onLeavingDone != null) onLeavingDone.run();
            if (onEntered != null) onEntered.run();
            return;
        }
        cancel(entering);
        if (leaving != null) cancel(leaving);

        Context ctx = entering.getContext();
        if (!enabled(ctx)) {
            finishScreen(entering);
            if (leaving != null) {
                finishScreen(leaving);
                if (onLeavingDone != null) onLeavingDone.run();
            }
            if (onEntered != null) onEntered.run();
            return;
        }

        final Cancelable ce = begin(entering);
        final Cancelable cl = leaving != null ? begin(leaving) : null;
        final int enterTicket = ce.ticket;
        final int leaveTicket = cl != null ? cl.ticket : 0;

        final float dir = isRtl(entering) ? -1f : 1f;
        final float enterFromX = dp(entering, forward ? SCREEN_ENTER_FORWARD : -SCREEN_ENTER_BACK) * dir;
        final float leaveToX = dp(entering, forward ? -SCREEN_LEAVE_FORWARD : SCREEN_LEAVE_BACK) * dir;
        final float enterFromScale = forward ? SCREEN_SCALE_FROM : 1f;
        final float leaveToScale = forward ? 1f : SCREEN_SCALE_FROM;

        entering.setTranslationX(enterFromX);
        entering.setAlpha(0f);
        entering.setScaleX(enterFromScale);
        entering.setScaleY(enterFromScale);
        entering.setTranslationZ(forward ? dp(entering, 2f) : 0f);
        if (leaving != null) {
            leaving.setTranslationZ(forward ? 0f : dp(leaving, 2f));
        }

        onPreDraw(entering, ce, () -> {
            if (ce.ticket != enterTicket) return;
            long inDur = duration(entering.getContext(), SCREEN_IN);
            centerPivot(entering, ce);
            ce.running.add(animate(entering, View.TRANSLATION_X, enterFromX, 0f, inDur, decelerate(), null));
            if (enterFromScale != 1f) {
                ce.running.add(animate(entering, SCALE_X, enterFromScale, 1f, inDur, decelerate(), null));
                ce.running.add(animate(entering, SCALE_Y, enterFromScale, 1f, inDur, decelerate(), null));
            }
            ce.running.add(animate(entering, View.ALPHA, 0f, 1f, inDur, decelerate(), () -> {
                finishScreen(entering);
                if (onEntered != null) onEntered.run();
            }));
            for (Animator a : ce.running) a.start();

            if (leaving != null && cl != null && cl.ticket == leaveTicket) {
                if (!leaving.isAttachedToWindow() || (leaving.getWidth() == 0 && leaving.getHeight() == 0)) {
                    finishScreen(leaving);
                    if (onLeavingDone != null) onLeavingDone.run();
                } else {
                    long outDur = duration(leaving.getContext(), SCREEN_OUT);
                    centerPivot(leaving, cl);
                    Interpolator leaveCurve = forward ? standard() : accelerate();
                    cl.running.add(animate(leaving, View.TRANSLATION_X, leaving.getTranslationX(), leaveToX,
                            outDur, leaveCurve, null));
                    if (leaveToScale != 1f) {
                        cl.running.add(animate(leaving, SCALE_X, leaving.getScaleX(), leaveToScale,
                                outDur, leaveCurve, null));
                        cl.running.add(animate(leaving, SCALE_Y, leaving.getScaleY(), leaveToScale,
                                outDur, leaveCurve, null));
                    }
                    cl.running.add(animate(leaving, View.ALPHA, leaving.getAlpha(), 0f, outDur, leaveCurve, () -> {
                        if (onLeavingDone != null) onLeavingDone.run();
                        finishScreen(leaving);
                    }));
                    for (Animator a : cl.running) a.start();
                }
            }
        });
        entering.invalidate();
    }

    static void finishScreen(View v) {
        if (v == null) return;
        v.setTranslationX(0f);
        v.setTranslationZ(0f);
        v.setScaleX(1f);
        v.setScaleY(1f);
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
        set.setDuration(duration(parent.getContext(), BASE));
        set.setInterpolator(standard());
        TransitionManager.beginDelayedTransition(parent, set);
    }

    // ================================================================ show / hide one view

    /**
     * Show: VISIBLE, alpha 0->1 and translationY 10dp->0 (BASE, decelerate) synchronized on
     * pre-draw so newly visible views never lose their initial frames.
     * Hide: alpha->0 and slight upward drift (FAST, accelerate), then GONE.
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
        final long dur = duration(v.getContext(), visible ? BASE : FAST);
        if (visible) {
            boolean wasHidden = v.getVisibility() != View.VISIBLE;
            if (wasHidden) {
                v.setAlpha(0f);
                v.setTranslationY(dp(v, SHOW_TRAVEL));
                v.setVisibility(View.VISIBLE);
                final int ticket = c.ticket;
                onPreDraw(v, c, () -> {
                    if (c.ticket != ticket) return;
                    c.running.add(animate(v, View.ALPHA, 0f, 1f, dur, decelerate(), () -> v.setAlpha(1f)));
                    c.running.add(animate(v, View.TRANSLATION_Y, v.getTranslationY(), 0f, dur, decelerate(),
                            () -> v.setTranslationY(0f)));
                    for (Animator a : c.running) a.start();
                });
                v.invalidate();
            } else {
                c.running.add(animate(v, View.ALPHA, v.getAlpha(), 1f, dur, decelerate(), () -> v.setAlpha(1f)));
                c.running.add(animate(v, View.TRANSLATION_Y, v.getTranslationY(), 0f, dur, decelerate(),
                        () -> v.setTranslationY(0f)));
                for (Animator a : c.running) a.start();
            }
        } else {
            if (v.getVisibility() != View.VISIBLE) {
                v.setTranslationY(0f);
                v.setAlpha(1f);
                v.setVisibility(View.GONE);
                return;
            }
            c.running.add(animate(v, View.TRANSLATION_Y, v.getTranslationY(), -dp(v, 4f), dur, accelerate(), null));
            c.running.add(animate(v, View.ALPHA, v.getAlpha(), 0f, dur, accelerate(), () -> {
                v.setVisibility(View.GONE);
                v.setAlpha(1f);
                v.setTranslationY(0f);
            }));
            for (Animator a : c.running) a.start();
        }
    }

    // ================================================================ chat bubble

    /**
     * New message bubble: pivot at the bottom edge on the sender's side (mine = end side, RTL
     * mirrors), scale 0.94->1, translationY 14dp->0, alpha 0->1, BASE, decelerate, starting on
     * pre-draw after the bubble is measured.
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
        final float travel = dp(bubble, BUBBLE_TRAVEL);
        bubble.setScaleX(BUBBLE_FROM);
        bubble.setScaleY(BUBBLE_FROM);
        bubble.setTranslationY(travel);
        bubble.setAlpha(0f);
        onPreDraw(bubble, c, () -> {
            if (c.ticket != ticket) return;
            boolean rtl = isRtl(bubble);
            boolean rightEdge = mine != rtl;
            bubble.setPivotX(rightEdge ? bubble.getWidth() : 0f);
            bubble.setPivotY(bubble.getHeight());
            long dur = duration(bubble.getContext(), BASE);
            c.running.add(animate(bubble, SCALE_X, BUBBLE_FROM, 1f, dur, decelerate(), () -> bubble.setScaleX(1f)));
            c.running.add(animate(bubble, SCALE_Y, BUBBLE_FROM, 1f, dur, decelerate(), () -> bubble.setScaleY(1f)));
            c.running.add(animate(bubble, View.TRANSLATION_Y, travel, 0f, dur, decelerate(),
                    () -> bubble.setTranslationY(0f)));
            c.running.add(animate(bubble, View.ALPHA, 0f, 1f, dur, decelerate(), () -> bubble.setAlpha(1f)));
            for (Animator a : c.running) a.start();
        });
        bubble.invalidate();
    }

    // ================================================================ send <-> mic swap

    /**
     * Crisp scale + opacity swap in place so typing never changes composer width.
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
                long dur = duration(out.getContext(), FAST);
                centerPivot(out, co);
                co.running.add(animate(out, SCALE_X, out.getScaleX(), SWAP_FROM, dur, accelerate(), null));
                co.running.add(animate(out, SCALE_Y, out.getScaleY(), SWAP_FROM, dur, accelerate(), null));
                co.running.add(animate(out, View.ALPHA, out.getAlpha(), 0f, dur, accelerate(), () -> {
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
        final Cancelable ci = begin(in);
        in.bringToFront();
        in.setVisibility(View.VISIBLE);
        if (!enabled(in.getContext()) || !parentLaidOut(in) || wasVisible) {
            in.setScaleX(1f);
            in.setScaleY(1f);
            in.setAlpha(1f);
            return;
        }
        final int ticket = ci.ticket;
        in.setScaleX(SWAP_FROM);
        in.setScaleY(SWAP_FROM);
        in.setAlpha(0f);
        Runnable startIn = () -> {
            if (ci.ticket != ticket) return;
            long dur = duration(in.getContext(), FAST);
            centerPivot(in, ci);
            ObjectAnimator scaleIn = ObjectAnimator.ofPropertyValuesHolder(in,
                    PropertyValuesHolder.ofFloat(SCALE_X, SWAP_FROM, 1f),
                    PropertyValuesHolder.ofFloat(SCALE_Y, SWAP_FROM, 1f));
            scaleIn.setDuration(dur);
            scaleIn.setInterpolator(decelerate());
            scaleIn.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) {
                    in.setScaleX(1f);
                    in.setScaleY(1f);
                }
            });
            ci.running.add(scaleIn);
            ci.running.add(animate(in, View.ALPHA, 0f, 1f, dur, decelerate(), () -> in.setAlpha(1f)));
            for (Animator a : ci.running) a.start();
        };
        if (in.isLaidOut() && in.getWidth() > 0) {
            startIn.run();
        } else {
            onPreDraw(in, ci, startIn);
            in.invalidate();
        }
    }

    // ================================================================ pop in (QR, result card)

    /**
     * QR code / result card appear: scale 0.92->1 + translationY 12dp->0 + alpha 0->1,
     * SHEET_IN, decelerate, centred, starting after first-frame pre-draw so bitmap decode
     * and layout never eat the entrance animation.
     */
    static void popIn(final View v) {
        if (v == null) return;
        final Cancelable c = begin(v);
        v.setVisibility(View.VISIBLE);
        if (!enabled(v.getContext())) {
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setTranslationY(0f);
            v.setAlpha(1f);
            return;
        }
        final int ticket = c.ticket;
        final float travel = dp(v, POP_TRAVEL);
        v.setScaleX(POP_FROM);
        v.setScaleY(POP_FROM);
        v.setTranslationY(travel);
        v.setAlpha(0f);
        onPreDraw(v, c, () -> {
            if (c.ticket != ticket) return;
            long dur = duration(v.getContext(), SHEET_IN);
            centerPivot(v, c);
            c.running.add(animate(v, SCALE_X, POP_FROM, 1f, dur, decelerate(), () -> v.setScaleX(1f)));
            c.running.add(animate(v, SCALE_Y, POP_FROM, 1f, dur, decelerate(), () -> v.setScaleY(1f)));
            c.running.add(animate(v, View.TRANSLATION_Y, travel, 0f, dur, decelerate(),
                    () -> v.setTranslationY(0f)));
            c.running.add(animate(v, View.ALPHA, 0f, 1f, dur, decelerate(), () -> v.setAlpha(1f)));
            for (Animator a : c.running) a.start();
        });
        v.invalidate();
    }

    // ================================================================ text swap

    /**
     * Text swap: identical text returns at once; otherwise fade + slight vertical glide out,
     * setText, glide + fade in. A newer call supersedes a running one.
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
                tv.setTranslationY(0f);
            }
            return;
        }
        final Cancelable c = begin(tv);
        if (!enabled(tv.getContext()) || !tv.isLaidOut() || tv.getVisibility() != View.VISIBLE) {
            tv.setAlpha(1f);
            tv.setTranslationY(0f);
            tv.setText(next);
            return;
        }
        final int ticket = c.ticket;
        final float shift = dp(tv, TEXT_TRAVEL);
        final long outDur = duration(tv.getContext(), TEXT_OUT);
        tv.setTranslationY(0f);
        c.pendingText = next.toString();
        c.running.add(animate(tv, View.TRANSLATION_Y, 0f, -shift, outDur, accelerate(), null));
        c.running.add(animate(tv, View.ALPHA, tv.getAlpha(), 0f, outDur, accelerate(), () -> {
            if (c.ticket != ticket) {
                tv.setTranslationY(0f);
                return;
            }
            c.pendingText = null;
            tv.setText(next);
            if (!enabled(tv.getContext())) {
                tv.setAlpha(1f);
                tv.setTranslationY(0f);
                return;
            }
            long inDur = duration(tv.getContext(), TEXT_IN);
            tv.setTranslationY(shift);
            ObjectAnimator ty = animate(tv, View.TRANSLATION_Y, shift, 0f, inDur, decelerate(),
                    () -> tv.setTranslationY(0f));
            ObjectAnimator in = animate(tv, View.ALPHA, 0f, 1f, inDur, decelerate(),
                    () -> tv.setAlpha(1f));
            c.running.add(ty);
            c.running.add(in);
            ty.start();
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
        a.setDuration(duration(bar.getContext(), BASE));
        a.setInterpolator(standard());
        c.running.add(a);
        a.start();
    }

    // ================================================================ waiting pulse

    /** "Translating" breath: alpha 1 <-> 0.68, 960 ms per round trip, forever. */
    static void pulse(final View v) {
        if (v == null) return;
        Cancelable c = begin(v);
        v.setAlpha(1f);
        if (!enabled(v.getContext())) return;
        ObjectAnimator a = ObjectAnimator.ofFloat(v, View.ALPHA, 1f, PULSE_MIN);
        a.setDuration(duration(v.getContext(), PULSE_HALF));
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
        onPreDraw(banner, c, () -> {
            if (c.ticket != ticket) return;
            long dur = duration(banner.getContext(), BASE);
            float from = banner.getHeight() > 0 ? -banner.getHeight() : -dp(banner, 48f);
            banner.setTranslationY(from);
            ObjectAnimator ty = animate(banner, View.TRANSLATION_Y, from, 0f, dur, decelerate(),
                    () -> banner.setTranslationY(0f));
            ObjectAnimator al = animate(banner, View.ALPHA, 0f, 1f, dur, decelerate(),
                    () -> banner.setAlpha(1f));
            c.running.add(ty);
            c.running.add(al);
            ty.start();
            al.start();
        });
        banner.invalidate();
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
        long dur = duration(banner.getContext(), FAST);
        c.running.add(animate(banner, View.TRANSLATION_Y, banner.getTranslationY(), -banner.getHeight(),
                dur, accelerate(), () -> {
                    banner.setVisibility(View.GONE);
                    banner.setTranslationY(0f);
                    banner.setAlpha(1f);
                    if (end != null) end.run();
                }));
        c.running.add(animate(banner, View.ALPHA, banner.getAlpha(), 0f, dur, accelerate(), null));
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
        if (v.getWidth() > 0 && v.getHeight() > 0) {
            v.setPivotX(v.getWidth() / 2f);
            v.setPivotY(v.getHeight() / 2f);
            return;
        }
        onPreDraw(v, c, () -> {
            if (c.ticket != ticket) return;
            v.setPivotX(v.getWidth() / 2f);
            v.setPivotY(v.getHeight() / 2f);
        });
    }

    private static void onPreDraw(final View v, final Cancelable c, final Runnable action) {
        final int ticket = c.ticket;
        OneShotPreDrawListener listener = OneShotPreDrawListener.add(v, () -> {
            c.layoutWatcher = null;
            if (c.ticket != ticket) return;
            action.run();
        });
        c.layoutWatcher = listener::removeListener;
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
