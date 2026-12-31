package app.neartalk;

import android.animation.AnimatorInflater;
import android.animation.StateListAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.os.Build;
import android.view.Gravity;
import android.view.View;

/**
 * Shared rounded tactile button surfaces aligned with the finalized prototype
 * (Light: Deep Teal Minimal, Dark Scheme B: Twilight Indigo & Warm Champagne).
 */
final class Surfaces {
    enum Kind { PRIMARY, SECONDARY, ACCENT, TILE, ICON, CHIP, DANGER, GHOST }

    static final float DISABLED_ALPHA = 0.45f;

    private Surfaces() { }

    /**
     * Build a button background without touching the view padding.
     *
     * @param fill        base fill colour (ICON / GHOST stay transparent)
     * @param radiusDp    corner radius in dp (ICON is a circle)
     * @param borderColor rim colour, 0 for none
     */
    static Drawable button(Context c, Kind kind, int fill, int radiusDp, int borderColor) {
        final float radius = dpFloat(c, radiusDp);
        final boolean round = kind == Kind.ICON;
        final boolean filled = kind == Kind.PRIMARY || kind == Kind.DANGER;
        final boolean tinted = kind != Kind.ICON && kind != Kind.GHOST;

        final GradientDrawable face;
        if (filled) {
            boolean isBrandPrimary = kind == Kind.PRIMARY && fill == c.getColor(R.color.nt_primary);
            int top = isBrandPrimary ? c.getColor(R.color.nt_primary_top) : lighten(fill, 0.08f);
            int foot = isBrandPrimary ? c.getColor(R.color.nt_primary_foot) : blend(fill, Color.BLACK, 0.12f);
            face = gradient(round, radius, top, fill, foot);
        } else if (kind == Kind.ACCENT) {
            int top = fill == c.getColor(R.color.nt_butter) ? c.getColor(R.color.nt_butter_top) : lighten(fill, 0.04f);
            int foot = fill == c.getColor(R.color.nt_butter) ? c.getColor(R.color.nt_butter_foot) : blend(fill, Color.BLACK, 0.04f);
            face = gradient(round, radius, top, fill, foot);
        } else if (kind == Kind.SECONDARY || kind == Kind.TILE || kind == Kind.CHIP) {
            int top = lighten(fill, 0.03f);
            int foot = blend(fill, Color.BLACK, 0.025f);
            face = gradient(round, radius, top, fill, foot);
        } else {
            face = new GradientDrawable();
            shape(face, round, radius);
            face.setColor(Color.TRANSPARENT);
        }
        if (borderColor != 0 && !filled) {
            face.setStroke(Math.max(1, dp(c, 1f)), borderColor);
        }

        LayerDrawable content;
        if (!tinted) {
            content = new LayerDrawable(new Drawable[]{face});
        } else if (filled) {
            Drawable light = edgeBand(c.getColor(R.color.nt_highlight), true);
            Drawable shade = edgeBand(c.getColor(R.color.nt_rim_dark), false);
            content = new LayerDrawable(new Drawable[]{face, light, shade});
            int inset = Math.round(radius);
            for (int i = 1; i <= 2; i++) {
                content.setLayerGravity(i, (i == 1 ? Gravity.TOP : Gravity.BOTTOM) | Gravity.FILL_HORIZONTAL);
                content.setLayerHeight(i, Math.max(1, dp(c, 1f)));
                content.setLayerInset(i, inset, 0, inset, 0);
            }
        } else {
            Drawable light = edgeBand(c.getColor(R.color.nt_rim_light), true);
            content = new LayerDrawable(new Drawable[]{face, light});
            int inset = Math.round(radius);
            content.setLayerGravity(1, Gravity.TOP | Gravity.FILL_HORIZONTAL);
            content.setLayerHeight(1, Math.max(1, dp(c, 1f)));
            content.setLayerInset(1, inset, 0, inset, 0);
        }
        content.setPaddingMode(LayerDrawable.PADDING_MODE_STACK);

        RippleDrawable ripple = new RippleDrawable(rippleStates(c, kind), content, mask(radius, round));
        ripple.setPaddingMode(LayerDrawable.PADDING_MODE_STACK);
        return ripple;
    }

    /**
     * {@code setBackground(button(...))} + press animator + rest elevation + API 28+ shadow
     * colours. Also handles the enabled state and reduced motion.
     */
    static void apply(View v, Kind kind, int fill, int radiusDp, int borderColor) {
        Context c = v.getContext();
        v.setBackground(button(c, kind, fill, radiusDp, borderColor));
        // VoiceButton drives its own hold/release scale and never needs XML animators.
        if (!(v instanceof VoiceButton)) v.setStateListAnimator(Motion.enabled(c) ? press(c, kind) : null);
        v.setAlpha(v.isEnabled() ? 1f : DISABLED_ALPHA);
        float elevation = restElevationDp(kind);
        v.setElevation(dpFloat(c, elevation));
        int shadow = shadowColor(c, kind);
        if (Build.VERSION.SDK_INT >= 28) {
            if (shadow != 0) {
                v.setOutlineSpotShadowColor(shadow);
                v.setOutlineAmbientShadowColor(shadow);
            } else {
                v.setOutlineSpotShadowColor(Color.BLACK);
                v.setOutlineAmbientShadowColor(Color.BLACK);
            }
        }
    }

    static void setEnabled(View v, boolean enabled) {
        if (v == null) return;
        v.setEnabled(enabled);
        v.setAlpha(enabled ? 1f : DISABLED_ALPHA);
    }

    static StateListAnimator press(Context c, Kind kind) {
        int res;
        switch (kind) {
            case PRIMARY:
            case DANGER:
                res = R.animator.press_primary;
                break;
            case ICON:
                res = R.animator.press_icon;
                break;
            case SECONDARY:
            case ACCENT:
            case TILE:
            case CHIP:
            case GHOST:
            default:
                res = R.animator.press_secondary;
                break;
        }
        return AnimatorInflater.loadStateListAnimator(c, res);
    }

    // ================================================================ helpers

    private static GradientDrawable gradient(boolean round, float radius,
            int top, int fill, int foot) {
        GradientDrawable g;
        if (Build.VERSION.SDK_INT >= 29) {
            g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{top, fill, fill, foot});
            g.setColors(new int[]{top, fill, fill, foot}, new float[]{0f, 0.36f, 0.68f, 1f});
        } else {
            g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{top, fill, fill, foot});
        }
        g.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        shape(g, round, radius);
        return g;
    }

    private static void shape(GradientDrawable g, boolean round, float radius) {
        if (round) {
            g.setShape(GradientDrawable.OVAL);
        } else {
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(radius);
        }
    }

    private static GradientDrawable edgeBand(int colour, boolean top) {
        int clear = colour & 0x00FFFFFF;
        GradientDrawable band = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                top ? new int[]{colour, clear} : new int[]{clear, colour});
        band.setShape(GradientDrawable.RECTANGLE);
        return band;
    }

    private static Drawable mask(float radius, boolean round) {
        if (round) {
            ShapeDrawable oval = new ShapeDrawable(new OvalShape());
            oval.getPaint().setColor(Color.WHITE);
            return oval;
        }
        GradientDrawable m = new GradientDrawable();
        m.setShape(GradientDrawable.RECTANGLE);
        m.setColor(Color.WHITE);
        m.setCornerRadius(radius);
        return m;
    }

    private static float restElevationDp(Kind kind) {
        switch (kind) {
            case PRIMARY:
            case DANGER:
                return 3f;
            case SECONDARY:
            case ACCENT:
                return 1f;
            case TILE:
                return 1.5f;
            case ICON:
            case CHIP:
            case GHOST:
            default:
                return 0f;
        }
    }

    private static int shadowColor(Context c, Kind kind) {
        switch (kind) {
            case PRIMARY:
            case DANGER:
                return c.getColor(R.color.nt_shadow_primary);
            case SECONDARY:
            case ACCENT:
            case TILE:
                return c.getColor(R.color.nt_shadow_ink);
            case ICON:
            case CHIP:
            case GHOST:
            default:
                return 0;
        }
    }

    private static ColorStateList rippleStates(Context c, Kind kind) {
        boolean onFill = kind == Kind.PRIMARY || kind == Kind.DANGER;
        int rest = c.getColor(onFill ? R.color.nt_ripple_on_primary : R.color.nt_ripple);
        int pressed = c.getColor(onFill ? R.color.nt_ripple_on_primary_pressed : R.color.nt_ripple_pressed);
        int[][] states = new int[][]{
                new int[]{-android.R.attr.state_enabled},
                new int[]{android.R.attr.state_pressed},
                new int[]{}
        };
        int[] colors = new int[]{Color.TRANSPARENT, pressed, rest};
        return new ColorStateList(states, colors);
    }

    private static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    private static float dpFloat(Context c, float value) {
        return value * c.getResources().getDisplayMetrics().density;
    }

    /** Blend {@code color} toward white by {@code fraction} (0.08 = 8% lighter); alpha is kept. */
    static int lighten(int color, float fraction) {
        return blend(color, Color.WHITE, fraction);
    }

    /** Blend {@code color} toward {@code target} by {@code fraction}; keeps the source alpha. */
    static int blend(int color, int target, float fraction) {
        float f = Math.max(0f, Math.min(1f, fraction));
        int a = Color.alpha(color);
        int r = Math.round(Color.red(color) + (Color.red(target) - Color.red(color)) * f);
        int g = Math.round(Color.green(color) + (Color.green(target) - Color.green(color)) * f);
        int b = Math.round(Color.blue(color) + (Color.blue(target) - Color.blue(color)) * f);
        return Color.argb(a, r, g, b);
    }
}
