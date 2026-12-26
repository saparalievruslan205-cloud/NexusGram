package tw.nekomimi.nekogram.nexus.wallpaper;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.Utilities;

/**
 * Picture work for local chat backgrounds: loading a photo sharp enough to fill the screen and
 * blurring it by a chosen strength. The result is written to the wallpaper file as it is shown in
 * the preview, so the chat never has to blur it again.
 */
public final class NexusWallpaperImage {

    /** Strength of the blur when the user turns it on. 1 equals the fixed blur of Telegram. */
    public static final float DEFAULT_BLUR_STRENGTH = 0.4f;

    // Utilities.blurWallpaper(): the longer side is 450 px, the radius is 12
    private static final int FULL_BLUR_SIDE = 450;
    private static final int FULL_BLUR_RADIUS = 12;
    /** Longer side of the picture the blur works on, keeps dragging the slider quick. */
    static final int MAX_BLUR_SIDE = 1600;
    // a wide photo is kept wider than the screen to let the user move it, but not without a limit
    private static final float MAX_SCREENS = 2f;

    private NexusWallpaperImage() {
    }

    /** The slider at zero means no blur at all, not a weak one. */
    public static boolean isBlurVisible(float strength) {
        return Math.round(strength * 100f) > 0;
    }

    /** Longer side of the bitmap to blur: the weaker the blur, the more detail has to be kept. */
    static int blurSide(int sourceSide, float strength) {
        float s = Math.max(0.01f, Math.min(1f, strength));
        int side = Math.min(Math.round(FULL_BLUR_SIDE / s), Math.min(sourceSide, MAX_BLUR_SIDE));
        return Math.max(FULL_BLUR_SIDE, side);
    }

    static int blurRadius(int side, float strength) {
        float s = Math.max(0f, Math.min(1f, strength));
        return Math.max(1, Math.round(FULL_BLUR_RADIUS * s * side / FULL_BLUR_SIDE));
    }

    /** A private copy to blur from, so the shown bitmap may be recycled by its owner meanwhile. */
    @Nullable
    public static Bitmap createBlurSource(@Nullable Bitmap src) {
        if (src == null || src.isRecycled()) {
            return null;
        }
        int side = Math.max(src.getWidth(), src.getHeight());
        return scaledCopy(src, Math.min(side, MAX_BLUR_SIDE));
    }

    @Nullable
    public static Bitmap blur(@Nullable Bitmap src, float strength) {
        if (src == null || src.isRecycled()) {
            return null;
        }
        int side = blurSide(Math.max(src.getWidth(), src.getHeight()), strength);
        Bitmap result = scaledCopy(src, side);
        Utilities.stackBlurBitmap(result, blurRadius(side, strength));
        return result;
    }

    @NonNull
    private static Bitmap scaledCopy(@NonNull Bitmap src, int longerSide) {
        float scale = longerSide / (float) Math.max(src.getWidth(), src.getHeight());
        Bitmap result = Bitmap.createBitmap(
                Math.max(1, Math.round(src.getWidth() * scale)),
                Math.max(1, Math.round(src.getHeight() * scale)),
                Bitmap.Config.ARGB_8888);
        new Canvas(result).drawBitmap(src, null, new Rect(0, 0, result.getWidth(), result.getHeight()),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        return result;
    }

    /**
     * The part of a wide picture that is visible on the screen.
     *
     * @param visiblePart width of the visible part relative to the width of the picture
     * @param position    0 is the left edge, 1 is the right one
     */
    @NonNull
    public static Bitmap crop(@NonNull Bitmap src, float visiblePart, float position) {
        int width = Math.max(1, Math.min(src.getWidth(), Math.round(src.getWidth() * visiblePart)));
        int x = Math.round((src.getWidth() - width) * Math.max(0f, Math.min(1f, position)));
        return Bitmap.createBitmap(src, x, 0, width, src.getHeight());
    }

    /** How many times a photo may be reduced and still fill the whole screen. */
    static float photoScale(int width, int height, boolean turned, int screenWidth, int screenHeight) {
        if (width <= 0 || height <= 0 || screenWidth <= 0 || screenHeight <= 0) {
            return 1f;
        }
        float shownWidth = turned ? height : width;
        float shownHeight = turned ? width : height;
        float fill = Math.min(shownWidth / screenWidth, shownHeight / screenHeight);
        float limit = (float) Math.sqrt(shownWidth * shownHeight / (MAX_SCREENS * screenWidth * screenHeight));
        return Math.max(1f, Math.max(fill, limit));
    }

    /**
     * Loads a photo for a background. ImageLoader.loadBitmap() fits the photo inside the screen and
     * ignores that the camera stores portrait photos lying on their side, such a picture was then
     * stretched up to three times and looked blurred without any blur.
     */
    @Nullable
    public static Bitmap loadPhoto(@NonNull String path, int screenWidth, int screenHeight) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return ImageLoader.loadBitmap(path, null, screenWidth, screenHeight, true);
        }
        int angle = AndroidUtilities.getImageOrientation(path).first;
        float scale = photoScale(bounds.outWidth, bounds.outHeight, angle == 90 || angle == 270, screenWidth, screenHeight);
        return ImageLoader.loadBitmap(path, null, bounds.outWidth / scale, bounds.outHeight / scale, true);
    }
}
