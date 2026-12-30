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
 * Button surface and press feedback (前端动效与质感优化方案 §3).
 *
 * <pre>
 * Kind      rest                                        pressed                     ripple
 * PRIMARY   nt_primary_top→fill gradient, 1dp top hl.   scale .97, z −2dp, elevation 3dp, nt_shadow_primary
 * SECONDARY fill + 1dp border                           scale .98, z −1dp, elevation 1dp, nt_shadow_ink
 * TILE      same as SECONDARY                           scale .98, elevation 1.5dp
 * ICON      transparent, circular mask                  scale .92, no shadow, circular ripple
 * CHIP      fill + border, no shadow                    scale .96
 * DANGER    PRIMARY with the fill lightened by 8%       same as PRIMARY
 * GHOST     transparent, no border                      scale .97
 * </pre>
 */
final class Surfaces {
    enum Kind { PRIMARY, SECONDARY, TILE, ICON, CHIP, DANGER, GHOST }

    static final float DISABLED_ALPHA = 0.45f;

    private Surfaces() { }

    /**
     * RippleDrawable whose content is a LayerDrawable of [fill layer, top highlight layer]
     * (the highlight layer is only added for PRIMARY / DANGER, where it is a 1dp band along
     * the inner top edge) and whose mask is the same shape filled solid.
     */
    static Drawable button(Context c, Kind kind, int fill, int radiusDp, int borderColor) {
        final float radius = dpFloat(c, radiusDp);
        final boolean round = kind == Kind.ICON;

        Drawable fillLayer;
        Drawable highlightLayer = null;
        switch (kind) {
            case PRIMARY:
            case DANGER: {
                int top = kind == Kind.DANGER ? lighten(fill, 0.08f) : c.getColor(R.color.nt_primary_top);
                GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{top, fill});
                shape(g, round, radius);
                fillLayer = g;
                GradientDrawable h = new GradientDrawable();
                h.setShape(GradientDrawable.RECTANGLE);
                h.setColor(c.getColor(R.color.nt_highlight));
                highlightLayer = h;
                break;
            }
            case SECONDARY:
            case TILE:
            case CHIP:
                fillLayer = fill(c, fill, radius, borderColor);
                break;
            case ICON:
            case GHOST:
            default: {
                GradientDrawable g = new GradientDrawable();
                g.setColor(Color.TRANSPARENT);
                shape(g, round, radius);
                fillLayer = g;
                break;
            }
        }

        LayerDrawable content;
        if (highlightLayer == null) {
            content = new LayerDrawable(new Drawable[]{fillLayer});
        } else {
            content = new LayerDrawable(new Drawable[]{fillLayer, highlightLayer});
            int inset = round ? dp(c, 6f) : Math.max(dp(c, 10f), Math.round(radius * 0.78f));
            content.setLayerHeight(1, Math.max(1, dp(c, 1f)));
            content.setLayerGravity(1, Gravity.TOP | Gravity.FILL_HORIZONTAL);
            content.setLayerInset(1, inset, 0, inset, 0);
        }

        return new RippleDrawable(
                ColorStateList.valueOf(rippleColor(c, kind)), content, mask(radius, round));
    }

    /**
     * {@code setBackground(button(...))} + {@code setStateListAnimator(press(...))} + rest
     * elevation + API 28+ spot/ambient shadow colours for the kind.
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

    private static float restElevationDp(Kind kind) {
        switch (kind) {
            case PRIMARY:
            case DANGER:
                return 3f;
            case SECONDARY:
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
            case TILE:
                return c.getColor(R.color.nt_shadow_ink);
            case ICON:
            case CHIP:
            case GHOST:
            default:
                return 0;
        }
    }

    private static int rippleColor(Context c, Kind kind) {
        return kind == Kind.PRIMARY || kind == Kind.DANGER
                ? c.getColor(R.color.nt_ripple_on_primary)
                : c.getColor(R.color.nt_ripple);
    }

    private static void shape(GradientDrawable g, boolean round, float radius) {
        if (round) {
            g.setShape(GradientDrawable.OVAL);
        } else {
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(radius);
        }
    }

    private static GradientDrawable fill(Context c, int color, float radius, int borderColor) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(radius);
        if (borderColor != 0) g.setStroke(Math.max(1, dp(c, 1f)), borderColor);
        return g;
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

    private static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    private static float dpFloat(Context c, float value) {
        return value * c.getResources().getDisplayMetrics().density;
    }

    /** Blend {@code color} toward white by {@code fraction} (0.08 = 8% lighter); alpha is kept. */
    static int lighten(int color, float fraction) {
        int a = Color.alpha(color);
        int r = Math.round(Color.red(color) + (255 - Color.red(color)) * fraction);
        int g = Math.round(Color.green(color) + (255 - Color.green(color)) * fraction);
        int b = Math.round(Color.blue(color) + (255 - Color.blue(color)) * fraction);
        return Color.argb(a, r, g, b);
    }
}
