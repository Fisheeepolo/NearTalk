package app.neartalk;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.view.ViewGroup;
import androidx.core.view.OneShotPreDrawListener;
import androidx.lifecycle.ViewModel;
import java.util.LinkedHashSet;

/** A one-use handoff across the activity recreation required by values-night. */
public final class ThemeChange extends ViewModel {
    boolean pending;
    boolean relayAvailable, translationAvailable;
    String partner, editingLanguage;
    final LinkedHashSet<String> editingTrips = new LinkedHashSet<>();
    int scrollY;
    private Bitmap prior;

    // Called only from Home or Settings. The image never goes into saved state or onto disk.
    void capture(ViewGroup root) {
        pending = true;
        int width = root.getWidth(), height = root.getHeight();
        if (width <= 0 || height <= 0 || !Motion.enabled(root.getContext())) return;
        // Cap temporary storage at 6 MiB, even on a high density device.
        float factor = Math.min(1f, (float) Math.sqrt(1_572_864.0 / width / height));
        try {
            Bitmap image = Bitmap.createBitmap(Math.max(1, (int) (width * factor)),
                    Math.max(1, (int) (height * factor)), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(image);
            canvas.scale(factor, factor);
            root.draw(canvas);
            prior = image;
        } catch (IllegalArgumentException | IllegalStateException | OutOfMemoryError unavailable) {
            // Software drawing of hardware-only content may be unavailable.
            prior = null;
        }
    }

    void reveal(ViewGroup root) {
        Bitmap image = prior;
        prior = null;
        pending = false;
        editingLanguage = partner = null;
        editingTrips.clear();
        if (image == null || !Motion.enabled(root.getContext())) return;
        OneShotPreDrawListener.add(root, () -> {
            BitmapDrawable overlay = new BitmapDrawable(root.getResources(), image);
            overlay.setFilterBitmap(true);
            overlay.setBounds(0, 0, root.getWidth(), root.getHeight());
            root.getOverlay().add(overlay);
            ObjectAnimator fade = ObjectAnimator.ofInt(overlay, "alpha", 255, 0);
            fade.setDuration(320);
            fade.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
            fade.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animator) {
                    root.getOverlay().remove(overlay);
                }
            });
            fade.start();
        });
    }
}
