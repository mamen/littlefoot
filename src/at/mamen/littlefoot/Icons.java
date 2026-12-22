package at.mamen.littlefoot;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

/**
 * Turns app icons into small one-byte-per-pixel masks, which are tinted when drawn.
 * One instance serves a whole reload and reuses its scratch bitmap. Not thread safe.
 */
final class Icons {
    /** Themed icons keep their glyph in the middle 66 of 108 units; this crops to that area. */
    private static final float MONOCHROME_OVERFLOW = (108f / 66f - 1f) / 2f;

    private final int size;
    private final Bitmap scratch;
    private final Canvas scratchCanvas;
    private final Paint brightnessToAlpha = new Paint();

    Icons(int size) {
        this.size = size;
        scratch = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        scratchCanvas = new Canvas(scratch);
        brightnessToAlpha.setColorFilter(new ColorMatrixColorFilter(new float[] {
                0, 0, 0, 0, 0,
                0, 0, 0, 0, 0,
                0, 0, 0, 0, 0,
                0.30f, 0.59f, 0.11f, 0, 0,
        }));
    }

    Bitmap toMask(Drawable icon) {
        Drawable glyph = monochrome(icon);
        // On black, so transparent parts count as dark.
        scratch.eraseColor(Color.BLACK);
        if (glyph != null) {
            int overflow = Math.round(size * MONOCHROME_OVERFLOW);
            glyph.setTint(Color.WHITE);
            glyph.setBounds(-overflow, -overflow, size + overflow, size + overflow);
            glyph.draw(scratchCanvas);
        } else {
            icon.setBounds(0, 0, size, size);
            icon.draw(scratchCanvas);
        }
        Bitmap mask = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8);
        new Canvas(mask).drawBitmap(scratch, 0, 0, brightnessToAlpha);
        return mask;
    }

    void recycle() {
        scratch.recycle();
    }

    /** The app's own single-color icon, if it ships one (Android 13+), else null. */
    private static Drawable monochrome(Drawable icon) {
        if (Build.VERSION.SDK_INT >= 33 && icon instanceof AdaptiveIconDrawable) {
            Drawable glyph = ((AdaptiveIconDrawable) icon).getMonochrome();
            return glyph == null ? null : glyph.mutate();
        }
        return null;
    }
}
