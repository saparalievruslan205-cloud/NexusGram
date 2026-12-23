package tw.nekomimi.nekogram.nexus.icons;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.LruCache;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Components.AnimatedFileDrawable;
import org.telegram.ui.Components.RLottieDrawable;

import java.io.File;

/**
 * Universal Drawable for rendering customized stickers (WebP/PNG/TGS/WebM) inside any UI button slot.
 * Blocks external monochrome {@code ColorFilter} tinting unless {@link NexusIconEntry#tintWithTheme} is enabled.
 */
public class NexusIconDrawable extends Drawable implements Drawable.Callback {

    private static final int BITMAP_CACHE_MAX_BYTES = 4 * 1024 * 1024;

    private static final LruCache<String, Bitmap> BITMAP_CACHE = new LruCache<String, Bitmap>(BITMAP_CACHE_MAX_BYTES) {
        @Override
        protected int sizeOf(@NonNull String key, @NonNull Bitmap value) {
            return value.isRecycled() ? 0 : value.getByteCount();
        }
    };

    public static void clearCache() {
        BITMAP_CACHE.evictAll();
    }

    @NonNull
    private final NexusIconEntry entry;
    @Nullable
    private final File file;
    private final int sizePx;
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF drawRect = new RectF();

    @Nullable
    private Bitmap staticBitmap;
    @Nullable
    private RLottieDrawable lottieDrawable;
    @Nullable
    private AnimatedFileDrawable webmDrawable;
    @Nullable
    private ColorFilter externalColorFilter;
    private int alpha = 255;
    private boolean loadingAsync;

    public NexusIconDrawable(@NonNull NexusIconEntry entry, int sizeDp) {
        this.entry = entry;
        this.sizePx = Math.max(1, AndroidUtilities.dp(Math.max(12, sizeDp)));
        this.file = NexusIconConfig.resolveLocalFile(entry);
        initContent();
    }

    @NonNull
    public NexusIconEntry getEntry() {
        return entry;
    }

    public boolean isTintWithTheme() {
        return entry.tintWithTheme;
    }

    @Nullable
    ColorFilter getEffectiveColorFilter() {
        return entry.tintWithTheme ? externalColorFilter : null;
    }

    private void initContent() {
        if (file == null || !file.exists() || file.length() <= 0) {
            return;
        }
        final boolean shouldAnimate = entry.animate && NexusIconConfig.isAnimationsEnabled();
        if ("tgs".equals(entry.ext)) {
            try {
                RLottieDrawable d = new RLottieDrawable(file, null, sizePx, sizePx, null, true, null, 0, false);
                d.setCallback(this);
                d.setAllowDecodeSingleFrame(true);
                if (shouldAnimate) {
                    d.setAutoRepeat(1);
                    d.start();
                } else {
                    d.setAutoRepeat(0);
                    d.stop();
                }
                lottieDrawable = d;
            } catch (Throwable e) {
                FileLog.e("NexusIconDrawable tgs load failed", e);
            }
            return;
        }
        if ("webm".equals(entry.ext)) {
            try {
                AnimatedFileDrawable d = new AnimatedFileDrawable(
                        file, true, 0, 0, null, null, null, 0,
                        Math.max(0, UserConfig.selectedAccount), false,
                        sizePx, sizePx, null, 0, true);
                d.setIsWebmSticker(true);
                d.setAllowDecodeSingleFrame(true);
                d.setCallback(this);
                if (shouldAnimate) {
                    d.start();
                } else {
                    d.stop();
                }
                webmDrawable = d;
            } catch (Throwable e) {
                FileLog.e("NexusIconDrawable webm load failed", e);
            }
            return;
        }
        final String cacheKey = entry.fileName + "@" + sizePx;
        Bitmap cached = BITMAP_CACHE.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            staticBitmap = cached;
            return;
        }
        if (Utilities.globalQueue != null) {
            loadingAsync = true;
            final File localFile = file;
            Utilities.globalQueue.postRunnable(() -> {
                final Bitmap decoded = decodeBoundedBitmap(localFile, NexusIconConfig.MAX_RASTER_DIM);
                if (decoded != null) {
                    BITMAP_CACHE.put(cacheKey, decoded);
                }
                AndroidUtilities.runOnUIThread(() -> {
                    loadingAsync = false;
                    staticBitmap = decoded;
                    invalidateSelf();
                });
            });
        } else {
            Bitmap decoded = decodeBoundedBitmap(file, NexusIconConfig.MAX_RASTER_DIM);
            if (decoded != null) {
                BITMAP_CACHE.put(cacheKey, decoded);
                staticBitmap = decoded;
            }
        }
    }

    @Nullable
    private static Bitmap decodeBoundedBitmap(@NonNull File file, int maxDim) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            while (longest / (sample * 2) >= maxDim) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (Throwable e) {
            FileLog.e("NexusIconDrawable decode failed", e);
            return null;
        }
    }

    public void attachToView(@Nullable View view) {
        if (lottieDrawable != null) {
            lottieDrawable.setMasterParent(view);
        }
        if (webmDrawable != null) {
            webmDrawable.setParentView(view);
        }
    }

    @Override
    public int getIntrinsicWidth() {
        return sizePx;
    }

    @Override
    public int getIntrinsicHeight() {
        return sizePx;
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = Math.max(0, Math.min(255, alpha));
        bitmapPaint.setAlpha(this.alpha);
        if (lottieDrawable != null) {
            lottieDrawable.setAlpha(this.alpha);
        }
        if (webmDrawable != null) {
            webmDrawable.setAlpha(this.alpha);
        }
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return alpha;
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        this.externalColorFilter = colorFilter;
        applyEffectiveColorFilter();
        invalidateSelf();
    }

    private void applyEffectiveColorFilter() {
        ColorFilter effective = entry.tintWithTheme ? externalColorFilter : null;
        bitmapPaint.setColorFilter(effective);
        if (lottieDrawable != null) {
            lottieDrawable.setColorFilter(effective);
        }
        if (webmDrawable != null) {
            webmDrawable.setColorFilter(effective);
        }
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty() || alpha <= 0) {
            return;
        }
        applyEffectiveColorFilter();
        float bw = bounds.width();
        float bh = bounds.height();
        float targetSide = Math.min(bw, bh) * entry.scale;
        float cx = bounds.exactCenterX();
        float cy = bounds.exactCenterY();

        if (lottieDrawable != null) {
            int half = Math.max(1, Math.round(targetSide * 0.5f));
            lottieDrawable.setBounds(Math.round(cx) - half, Math.round(cy) - half, Math.round(cx) + half, Math.round(cy) + half);
            lottieDrawable.setAlpha(alpha);
            lottieDrawable.draw(canvas);
            return;
        }
        if (webmDrawable != null) {
            int half = Math.max(1, Math.round(targetSide * 0.5f));
            webmDrawable.setBounds(Math.round(cx) - half, Math.round(cy) - half, Math.round(cx) + half, Math.round(cy) + half);
            webmDrawable.setAlpha(alpha);
            webmDrawable.draw(canvas);
            return;
        }
        Bitmap bmp = staticBitmap;
        if (bmp != null && !bmp.isRecycled() && bmp.getWidth() > 0 && bmp.getHeight() > 0) {
            float aspect = (float) bmp.getWidth() / bmp.getHeight();
            float dw;
            float dh;
            if (aspect >= 1f) {
                dw = targetSide;
                dh = targetSide / aspect;
            } else {
                dh = targetSide;
                dw = targetSide * aspect;
            }
            drawRect.set(cx - dw * 0.5f, cy - dh * 0.5f, cx + dw * 0.5f, cy + dh * 0.5f);
            bitmapPaint.setAlpha(alpha);
            canvas.drawBitmap(bmp, null, drawRect, bitmapPaint);
        }
    }

    @Override
    public void invalidateDrawable(@NonNull Drawable who) {
        invalidateSelf();
    }

    @Override
    public void scheduleDrawable(@NonNull Drawable who, @NonNull Runnable what, long when) {
        scheduleSelf(what, when);
    }

    @Override
    public void unscheduleDrawable(@NonNull Drawable who, @NonNull Runnable what) {
        unscheduleSelf(what);
    }
}
