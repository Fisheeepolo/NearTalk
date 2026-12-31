package app.neartalk;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Switch;

/**
 * Custom animated capsule toggle slider matching NearTalk's Deep Teal / Twilight Indigo palette.
 * Smoothly glides the thumb with subtle organic stretch and track color crossfade, respects RTL,
 * and snaps cleanly when system reduced motion is enabled.
 */
final class ToggleSwitch extends View {
    private static final float TRACK_W_DP = 50f;
    private static final float TRACK_H_DP = 28f;
    private static final float THUMB_INSET_DP = 3f;
    private static final float THUMB_STRETCH_DP = 2.4f;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final RectF thumbRect = new RectF();
    private final ArgbEvaluator argb = new ArgbEvaluator();

    private final int onTrackColor;
    private final int offTrackColor;
    private final int offBorderColor;

    private boolean checked;
    private float progress; // 0f = off, 1f = on
    private ValueAnimator animator;

    ToggleSwitch(Context context, boolean initialChecked) {
        super(context);
        this.checked = initialChecked;
        this.progress = initialChecked ? 1f : 0f;
        onTrackColor = context.getColor(R.color.nt_primary);
        offTrackColor = Surfaces.blend(
                context.getColor(R.color.nt_surface_variant),
                context.getColor(R.color.nt_soft),
                0.22f);
        offBorderColor = context.getColor(R.color.nt_line);

        trackPaint.setStyle(Paint.Style.FILL);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp(1f));
        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(0x28000000);
        thumbPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setColor(Color.WHITE);
        setWillNotDraw(false);
    }

    boolean isChecked() {
        return checked;
    }

    void setChecked(boolean next, boolean animate) {
        if (checked == next && (animator == null || !animator.isRunning())) {
            progress = next ? 1f : 0f;
            invalidate();
            return;
        }
        checked = next;
        float target = next ? 1f : 0f;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (!animate || !Motion.enabled(getContext()) || !isAttachedToWindow()) {
            progress = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(progress, target);
        animator.setDuration(Motion.duration(getContext(), Motion.BASE));
        animator.setInterpolator(Motion.decelerate());
        animator.addUpdateListener(a -> {
            progress = (Float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(
                resolveSize(Math.round(dp(TRACK_W_DP)), widthMeasureSpec),
                resolveSize(Math.round(dp(TRACK_H_DP)), heightMeasureSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float p = Math.max(0f, Math.min(1f, progress));
        float radius = h / 2f;
        trackRect.set(0f, 0f, w, h);
        trackPaint.setColor((Integer) argb.evaluate(p, offTrackColor, onTrackColor));
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint);

        if (p < 0.99f) {
            float halfStroke = borderPaint.getStrokeWidth() / 2f;
            borderPaint.setColor(offBorderColor);
            borderPaint.setAlpha(Math.round((1f - p) * Color.alpha(offBorderColor)));
            trackRect.inset(halfStroke, halfStroke);
            canvas.drawRoundRect(trackRect, radius - halfStroke, radius - halfStroke, borderPaint);
        }

        float inset = dp(THUMB_INSET_DP);
        float baseDiameter = Math.max(1f, h - inset * 2f);
        float stretch = (float) Math.sin(Math.PI * p) * dp(THUMB_STRETCH_DP);
        float thumbW = baseDiameter + stretch;
        float travel = Math.max(0f, w - inset * 2f - thumbW);
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        float visualP = rtl ? (1f - p) : p;
        float left = inset + travel * visualP;
        float top = inset;
        float thumbRadius = baseDiameter / 2f;

        // Subtle drop shadow under thumb
        float shadowOff = dp(1f);
        thumbRect.set(left, top + shadowOff, left + thumbW, top + baseDiameter + shadowOff);
        canvas.drawRoundRect(thumbRect, thumbRadius, thumbRadius, shadowPaint);

        // Crisp thumb knob
        thumbRect.set(left, top, left + thumbW, top + baseDiameter);
        canvas.drawRoundRect(thumbRect, thumbRadius, thumbRadius, thumbPaint);
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override public CharSequence getAccessibilityClassName() {
        return Switch.class.getName();
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setCheckable(true);
        info.setChecked(checked);
    }

    @Override public void onInitializeAccessibilityEvent(AccessibilityEvent event) {
        super.onInitializeAccessibilityEvent(event);
        event.setChecked(checked);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
