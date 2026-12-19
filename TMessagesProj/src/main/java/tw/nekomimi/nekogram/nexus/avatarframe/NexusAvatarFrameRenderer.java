package tw.nekomimi.nekogram.nexus.avatarframe;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * High-performance renderer for Nexus Avatar Frame Studio.
 * Zero per-frame Paint/Path/RectF/Matrix allocations via {@link ThreadLocal} scratch state,
 * strict square-bounds containment so ornaments never clip at avatar edges, and bounded
 * {@link LruCache} for custom PNG/WebP and doodle overlays (&lt;= 512x512 px).
 */
public final class NexusAvatarFrameRenderer {

    /**
     * Ratio between the doodle canvas diameter and the circular avatar diameter.
     * Kept at {@code 1.0f} so drawings stay cleanly inside avatar view bounds without clipping.
     */
    public static final float DOODLE_CANVAS_RATIO = 1.0f;

    private static final float SQRT_2 = 1.41421356f;
    private static final int MAX_DECODE_PX = NexusAvatarFrameConfig.MAX_IMAGE_SIZE_PX;
    private static final int BITMAP_CACHE_KB = 8 * 1024; // 8 MB cap
    static final int MAX_MISSING_PATHS = 128;

    private static final Object CACHE_LOCK = new Object();
    private static final LruCache<String, Bitmap> BITMAP_CACHE = new LruCache<String, Bitmap>(BITMAP_CACHE_KB) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };
    private static final LinkedHashSet<String> MISSING_PATHS = new LinkedHashSet<>();
    private static final Map<String, List<Utilities.Callback<Bitmap>>> IN_FLIGHT_CALLBACKS = new HashMap<>();
    private static int cacheGeneration = 0;
    private static final AtomicBoolean NOTIFY_PENDING = new AtomicBoolean(false);

    private static final ThreadLocal<DrawScratch> SCRATCH = new ThreadLocal<DrawScratch>() {
        @Override
        protected DrawScratch initialValue() {
            return new DrawScratch();
        }
    };

    private NexusAvatarFrameRenderer() {
    }

    /**
     * Draws the active configured frame around the circular avatar bounds.
     * Fast-path called from {@link org.telegram.messenger.ImageReceiver#draw}.
     */
    public static void draw(@NonNull Canvas canvas, float x, float y, float w, float h, float alpha) {
        if (alpha <= 0.01f || w <= 0f || h <= 0f) {
            return;
        }
        NexusAvatarFrameStyle style = NexusAvatarFrameConfig.getActiveStyle();
        if (!style.hasVisibleContent()) {
            return;
        }
        draw(canvas, x, y, w, h, alpha, style);
    }

    /**
     * Draws a specific {@link NexusAvatarFrameStyle} around the circular avatar bounds.
     * Used by both the global hook and the live preview in {@link NexusAvatarFrameEditorActivity}.
     */
    public static void draw(@NonNull Canvas canvas, float x, float y, float w, float h, float alpha,
                            @Nullable NexusAvatarFrameStyle style) {
        if (style == null || alpha <= 0.01f || w <= 0f || h <= 0f || !style.hasVisibleContent()) {
            return;
        }
        float effectiveAlpha = Math.max(0f, Math.min(1f, alpha * style.alpha));
        if (effectiveAlpha <= 0.01f) {
            return;
        }

        DrawScratch s = SCRATCH.get();
        if (s == null) {
            return;
        }

        float cx = x + w * 0.5f;
        float cy = y + h * 0.5f;
        float radius = Math.min(w, h) * 0.5f;
        if (radius < 2f) {
            return;
        }

        // Proportional stroke scaling so frames look crisp from 24dp to 120dp+
        float dp = AndroidUtilities.density > 0f ? AndroidUtilities.density : 2f;
        float baseRadiusDp = radius / dp;
        float sizeScale = Math.max(0.62f, Math.min(1.55f, baseRadiusDp / 24f));
        float strokePx = Math.max(1.2f, Math.min(radius * 0.22f, style.strokeWidthDp * dp * sizeScale));

        // 1. Vector preset layer
        switch (style.presetId) {
            case NexusAvatarFrameStyle.PRESET_NEON_RING:
                drawNeonRing(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style);
                break;
            case NexusAvatarFrameStyle.PRESET_WINTER_FROST:
                drawWinterFrost(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_CAT_EARS:
                drawCatEars(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_CAPYBARA_CROWN:
                drawCapybaraCrown(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_SAKURA_WREATH:
                drawSakuraWreath(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_CYBER_ORBIT:
                drawCyberOrbit(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_LIQUID_GLASS:
                drawLiquidGlass(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style);
                break;
            case NexusAvatarFrameStyle.PRESET_CUSTOM:
                if (style.glowIntensity > 0.01f) {
                    drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style);
                }
                break;
            case NexusAvatarFrameStyle.PRESET_NONE:
            default:
                break;
        }

        // 2. Custom PNG/WebP overlay layer
        if (style.hasCustomImage() && style.imageAlpha > 0.01f) {
            Bitmap frameBmp = getCachedBitmap(style.customFrameImagePath);
            if (frameBmp != null && !frameBmp.isRecycled()) {
                drawOverlayBitmap(canvas, s, frameBmp, cx, cy, radius * 2f * style.imageScale,
                        style.imageRotation, effectiveAlpha * style.imageAlpha);
            }
        }

        // 3. Finger-drawn doodle overlay layer
        if (style.hasCustomDoodle()) {
            Bitmap doodleBmp = getCachedBitmap(style.customDoodlePath);
            if (doodleBmp != null && !doodleBmp.isRecycled()) {
                drawOverlayBitmap(canvas, s, doodleBmp, cx, cy, radius * 2f * DOODLE_CANVAS_RATIO,
                        0f, effectiveAlpha);
            }
        }
    }

    public static void invalidateCache(@Nullable String path) {
        if (path == null) {
            return;
        }
        synchronized (CACHE_LOCK) {
            cacheGeneration++;
            BITMAP_CACHE.remove(path);
            MISSING_PATHS.remove(path);
            IN_FLIGHT_CALLBACKS.remove(path);
        }
    }

    public static void clearMissingPaths() {
        synchronized (CACHE_LOCK) {
            MISSING_PATHS.clear();
        }
    }

    public static void clearCache() {
        List<Utilities.Callback<Bitmap>> canceled = new ArrayList<>();
        synchronized (CACHE_LOCK) {
            cacheGeneration++;
            BITMAP_CACHE.evictAll();
            MISSING_PATHS.clear();
            for (List<Utilities.Callback<Bitmap>> list : IN_FLIGHT_CALLBACKS.values()) {
                if (list != null) {
                    canceled.addAll(list);
                }
            }
            IN_FLIGHT_CALLBACKS.clear();
        }
        for (int i = 0; i < canceled.size(); i++) {
            dispatchCallback(canceled.get(i), null);
        }
    }

    static int getMissingPathsSizeForTesting() {
        synchronized (CACHE_LOCK) {
            return MISSING_PATHS.size();
        }
    }

    @Nullable
    static Bitmap getCachedBitmap(@Nullable String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        final int generation;
        synchronized (CACHE_LOCK) {
            Bitmap cached = BITMAP_CACHE.get(path);
            if (cached != null && !cached.isRecycled()) {
                return cached;
            }
            if (MISSING_PATHS.contains(path)) {
                return null;
            }
            if (IN_FLIGHT_CALLBACKS.containsKey(path)) {
                return null;
            }
            IN_FLIGHT_CALLBACKS.put(path, new ArrayList<>());
            generation = cacheGeneration;
        }
        enqueueBitmapDecode(path, generation);
        return null;
    }

    static void loadBitmapAsync(@Nullable String path, @NonNull Utilities.Callback<Bitmap> onLoaded) {
        if (path == null || path.isEmpty()) {
            dispatchCallback(onLoaded, null);
            return;
        }
        final int generation;
        final boolean shouldEnqueue;
        synchronized (CACHE_LOCK) {
            Bitmap cached = BITMAP_CACHE.get(path);
            if (cached != null && !cached.isRecycled()) {
                dispatchCallback(onLoaded, cached);
                return;
            }
            if (MISSING_PATHS.contains(path)) {
                dispatchCallback(onLoaded, null);
                return;
            }
            List<Utilities.Callback<Bitmap>> existing = IN_FLIGHT_CALLBACKS.get(path);
            if (existing != null) {
                existing.add(onLoaded);
                return;
            }
            List<Utilities.Callback<Bitmap>> callbacks = new ArrayList<>(1);
            callbacks.add(onLoaded);
            IN_FLIGHT_CALLBACKS.put(path, callbacks);
            generation = cacheGeneration;
            shouldEnqueue = true;
        }
        if (shouldEnqueue) {
            enqueueBitmapDecode(path, generation);
        }
    }

    private static void enqueueBitmapDecode(@NonNull String path, int generation) {
        Runnable task = () -> {
            Bitmap normalized = decodeFileOffUiThread(path);
            List<Utilities.Callback<Bitmap>> callbacks;
            boolean loaded = false;
            synchronized (CACHE_LOCK) {
                callbacks = IN_FLIGHT_CALLBACKS.remove(path);
                if (generation != cacheGeneration) {
                    if (normalized != null && !normalized.isRecycled()) {
                        normalized.recycle();
                    }
                    normalized = null;
                } else if (normalized != null && !normalized.isRecycled()) {
                    MISSING_PATHS.remove(path);
                    BITMAP_CACHE.put(path, normalized);
                    loaded = true;
                } else {
                    recordMissingPathLocked(path);
                    normalized = null;
                }
            }
            if (callbacks != null && !callbacks.isEmpty()) {
                for (int i = 0; i < callbacks.size(); i++) {
                    dispatchCallback(callbacks.get(i), loaded ? normalized : null);
                }
            }
            if (loaded) {
                notifyAvatarFrameLoaded();
            }
        };
        if (Utilities.globalQueue != null) {
            Utilities.globalQueue.postRunnable(task);
        } else {
            List<Utilities.Callback<Bitmap>> callbacks;
            synchronized (CACHE_LOCK) {
                callbacks = IN_FLIGHT_CALLBACKS.remove(path);
            }
            if (callbacks != null) {
                for (int i = 0; i < callbacks.size(); i++) {
                    dispatchCallback(callbacks.get(i), null);
                }
            }
        }
    }

    private static void dispatchCallback(@NonNull Utilities.Callback<Bitmap> callback, @Nullable Bitmap result) {
        try {
            AndroidUtilities.runOnUIThread(() -> {
                if (result == null || !result.isRecycled()) {
                    callback.run(result);
                } else {
                    callback.run(null);
                }
            });
        } catch (Throwable ignored) {
            callback.run(result != null && !result.isRecycled() ? result : null);
        }
    }

    @Nullable
    private static Bitmap decodeFileOffUiThread(@NonNull String path) {
        if (path.contains("..")) {
            return null;
        }
        File file = new File(path);
        if (!file.isFile() || file.length() <= 0 || file.length() > NexusAvatarFrameCodec.MAX_FILE_BYTES * 2L) {
            return null;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxDim / (sample * 2) >= MAX_DECODE_PX) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded = BitmapFactory.decodeFile(path, opts);
            if (decoded == null) {
                return null;
            }
            Bitmap normalized = NexusAvatarFrameConfig.downscaleIfNeeded(decoded, MAX_DECODE_PX);
            if (normalized != decoded && !decoded.isRecycled()) {
                decoded.recycle();
            }
            return normalized;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void recordMissingPathLocked(@NonNull String path) {
        MISSING_PATHS.remove(path);
        while (MISSING_PATHS.size() >= MAX_MISSING_PATHS) {
            Iterator<String> it = MISSING_PATHS.iterator();
            if (!it.hasNext()) {
                break;
            }
            it.next();
            it.remove();
        }
        MISSING_PATHS.add(path);
    }

    private static void notifyAvatarFrameLoaded() {
        if (!NOTIFY_PENDING.compareAndSet(false, true)) {
            return;
        }
        try {
            AndroidUtilities.runOnUIThread(() -> {
                NOTIFY_PENDING.set(false);
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    try {
                        if (UserConfig.getInstance(a).isClientActivated()) {
                            NotificationCenter.getInstance(a).postNotificationName(
                                    NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_AVATAR);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
            NOTIFY_PENDING.set(false);
        }
    }

    private static void drawOverlayBitmap(Canvas canvas, DrawScratch s, Bitmap bitmap,
                                          float cx, float cy, float targetSize, float rotation, float alpha) {
        int bmpW = bitmap.getWidth();
        int bmpH = bitmap.getHeight();
        if (bmpW <= 0 || bmpH <= 0 || targetSize <= 0f) {
            return;
        }
        float scale = targetSize / Math.max(bmpW, bmpH);
        float drawW = bmpW * scale;
        float drawH = bmpH * scale;
        s.rect.set(cx - drawW * 0.5f, cy - drawH * 0.5f, cx + drawW * 0.5f, cy + drawH * 0.5f);
        s.bitmapPaint.setAlpha(toAlphaInt(alpha));
        if (Math.abs(rotation) > 0.1f) {
            canvas.save();
            canvas.rotate(rotation, cx, cy);
            canvas.drawBitmap(bitmap, null, s.rect, s.bitmapPaint);
            canvas.restore();
        } else {
            canvas.drawBitmap(bitmap, null, s.rect, s.bitmapPaint);
        }
    }

    private static void drawSoftGlowRings(Canvas canvas, DrawScratch s, float cx, float cy,
                                          float radius, float strokePx, float alpha,
                                          NexusAvatarFrameStyle style) {
        if (style.glowIntensity <= 0.01f) {
            return;
        }
        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        float glow = style.glowIntensity;
        for (int i = 0; i < 3; i++) {
            float extra = strokePx * (0.75f + i * 0.65f);
            float a = alpha * glow * (0.28f - i * 0.08f);
            if (a <= 0.01f) {
                continue;
            }
            float glowWidth = strokePx + extra;
            float glowR = Math.max(1f, radius - glowWidth * 0.5f - 0.6f);
            s.strokePaint.setStrokeWidth(glowWidth);
            s.strokePaint.setAlpha(toAlphaInt(a));
            canvas.drawCircle(cx, cy, glowR, s.strokePaint);
        }
        s.strokePaint.setShader(null);
    }

    // 1. NEON_RING
    private static void drawNeonRing(Canvas canvas, DrawScratch s, float cx, float cy,
                                     float radius, float strokePx, float alpha,
                                     NexusAvatarFrameStyle style) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx, alpha, style);

        float ringR = Math.max(1f, radius - strokePx * 0.55f - 0.5f);
        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        // Crisp bright neon core filament
        s.strokePaint.setColor(Color.WHITE);
        s.strokePaint.setStrokeWidth(Math.max(0.8f, strokePx * 0.28f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.65f));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
    }

    // 2. WINTER_FROST
    private static void drawWinterFrost(Canvas canvas, DrawScratch s, float cx, float cy,
                                        float radius, float strokePx, float alpha,
                                        NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 1.1f, alpha * 0.9f, style);

        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        float ringR = Math.max(1f, radius - strokePx * 0.55f - 0.5f);
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        // Inner icy rim
        s.strokePaint.setColor(0xFFEFFFFF);
        s.strokePaint.setStrokeWidth(Math.max(0.8f, strokePx * 0.35f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.8f));
        canvas.drawCircle(cx, cy, ringR - strokePx * 0.35f, s.strokePaint);

        // 4 crisp 6-arm ice crystals nestled in the diagonal corner pockets (100% clip-free)
        float flakeScale = baseRadiusDp >= 26f ? 1f : 0.85f;
        float mainFlakeR = Math.max(3.0f, radius * 0.145f * flakeScale);
        float sway = (float) Math.sin(Math.toRadians(style.gradientAngle)) * 8f;
        float maxHalf = radius - 0.8f;
        drawSnowflake(canvas, s, cx, cy, ringR * 1.08f, maxHalf, -45f + sway, mainFlakeR, alpha, style.primaryColor, style.secondaryColor);
        drawSnowflake(canvas, s, cx, cy, ringR * 1.08f, maxHalf, 135f + sway, mainFlakeR * 0.90f, alpha, style.secondaryColor, style.primaryColor);
        if (baseRadiusDp >= 20f) {
            drawSnowflake(canvas, s, cx, cy, ringR * 1.06f, maxHalf, -135f + sway, mainFlakeR * 0.68f, alpha * 0.92f, style.secondaryColor, Color.WHITE);
            drawSnowflake(canvas, s, cx, cy, ringR * 1.06f, maxHalf, 45f + sway, mainFlakeR * 0.64f, alpha * 0.88f, style.primaryColor, Color.WHITE);
        }

        // Ice crystal sparkle dots kept strictly inside the ring
        s.fillPaint.setShader(null);
        s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.7f));
        s.fillPaint.setAlpha(toAlphaInt(alpha * 0.88f));
        float dotR = Math.max(1.2f, strokePx * 0.36f);
        float dotOrbit = Math.max(1f, Math.min(ringR, radius - dotR - 0.8f));
        drawPolarDot(canvas, s.fillPaint, cx, cy, dotOrbit, -90f + sway, dotR);
        drawPolarDot(canvas, s.fillPaint, cx, cy, dotOrbit, 90f + sway, dotR * 0.85f);
    }

    private static void drawSnowflake(Canvas canvas, DrawScratch s, float cx, float cy,
                                      float desiredR, float maxHalf, float deg, float flakeR,
                                      float alpha, int haloColor, int armTintColor) {
        float haloR = flakeR * 1.15f;
        float anchorR = clampRadialToSquare(desiredR, deg, maxHalf, haloR + 0.4f);
        double rad = Math.toRadians(deg);
        float fx = cx + (float) (Math.cos(rad) * anchorR);
        float fy = cy + (float) (Math.sin(rad) * anchorR);

        // Soft ice halo behind snowflake
        s.fillPaint.setShader(null);
        s.fillPaint.setColor(haloColor);
        s.fillPaint.setAlpha(toAlphaInt(alpha * 0.30f));
        canvas.drawCircle(fx, fy, haloR, s.fillPaint);

        // 6 crystal arms + tiny V-branches harmonized with user colors
        s.strokePaint.setShader(null);
        s.strokePaint.setColor(ColorUtils.blendARGB(armTintColor, Color.WHITE, 0.72f));
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(Math.max(1f, flakeR * 0.22f));
        s.strokePaint.setAlpha(toAlphaInt(alpha));

        for (int i = 0; i < 3; i++) {
            double a = Math.toRadians(i * 60.0 + 15.0);
            float dx = (float) (Math.cos(a) * flakeR);
            float dy = (float) (Math.sin(a) * flakeR);
            canvas.drawLine(fx - dx, fy - dy, fx + dx, fy + dy, s.strokePaint);
        }

        if (flakeR >= 5.5f) {
            s.strokePaint.setStrokeWidth(Math.max(0.8f, flakeR * 0.14f));
            float branchLen = flakeR * 0.32f;
            float branchStart = flakeR * 0.56f;
            for (int i = 0; i < 6; i++) {
                double a = Math.toRadians(i * 60.0 + 15.0);
                float bx = fx + (float) (Math.cos(a) * branchStart);
                float by = fy + (float) (Math.sin(a) * branchStart);
                double b1 = a + Math.toRadians(40.0);
                double b2 = a - Math.toRadians(40.0);
                canvas.drawLine(bx, by, bx + (float) (Math.cos(b1) * branchLen),
                        by + (float) (Math.sin(b1) * branchLen), s.strokePaint);
                canvas.drawLine(bx, by, bx + (float) (Math.cos(b2) * branchLen),
                        by + (float) (Math.sin(b2) * branchLen), s.strokePaint);
            }
        }
    }

    // 3. CAT_EARS (sleek sculpted ears nestled in top-left & top-right corner pockets, 100% clip-free)
    private static void drawCatEars(Canvas canvas, DrawScratch s, float cx, float cy,
                                    float radius, float strokePx, float alpha,
                                    NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.85f, alpha * 0.75f, style);

        float ringR = Math.max(1f, radius - strokePx * 0.55f - 0.6f);

        // Draw left & right cat ears perched cleanly inside top-left & top-right diagonal pockets
        drawSingleCatEar(canvas, s, cx, cy, radius, ringR, -130f, -1, strokePx, alpha, style);
        drawSingleCatEar(canvas, s, cx, cy, radius, ringR, -50f, 1, strokePx, alpha, style);

        // Main soft gradient circular rim on top of ear bases
        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        // Subtle balanced bottom-corner sparkles strictly inside ring bounds
        if (baseRadiusDp >= 22f) {
            s.fillPaint.setShader(null);
            s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.4f));
            s.fillPaint.setAlpha(toAlphaInt(alpha * 0.88f));
            float dotR = Math.max(1.3f, strokePx * 0.40f);
            float dotOrbit = Math.max(1f, Math.min(ringR, radius - dotR - 0.8f));
            drawPolarDot(canvas, s.fillPaint, cx, cy, dotOrbit, 145f, dotR);
            drawPolarDot(canvas, s.fillPaint, cx, cy, dotOrbit, 35f, dotR);
        }
    }

    private static void drawSingleCatEar(Canvas canvas, DrawScratch s, float cx, float cy,
                                         float radius, float ringR, float centerDeg, int sideSign,
                                         float strokePx, float alpha, NexusAvatarFrameStyle style) {
        double radLeft = Math.toRadians(centerDeg - 18f);
        double radRight = Math.toRadians(centerDeg + 18f);
        double radTip = Math.toRadians(centerDeg + sideSign * 2f);

        float earStroke = Math.max(1.0f, strokePx * 0.34f);
        float maxHalf = Math.max(1f, radius - 1.1f - earStroke * 0.6f);

        float x1 = clampCoord(cx + (float) (Math.cos(radLeft) * (ringR - strokePx * 0.25f)), cx, maxHalf);
        float y1 = clampCoord(cy + (float) (Math.sin(radLeft) * (ringR - strokePx * 0.25f)), cy, maxHalf);
        float x2 = clampCoord(cx + (float) (Math.cos(radRight) * (ringR - strokePx * 0.25f)), cx, maxHalf);
        float y2 = clampCoord(cy + (float) (Math.sin(radRight) * (ringR - strokePx * 0.25f)), cy, maxHalf);

        float tipDist = ringR + ringR * 0.34f;
        float tipX = clampCoord(cx + (float) (Math.cos(radTip) * tipDist), cx, maxHalf);
        float tipY = clampCoord(cy + (float) (Math.sin(radTip) * tipDist), cy, maxHalf);

        float ctrl1X = clampCoord((x1 + tipX) * 0.5f + sideSign * ringR * 0.02f, cx, maxHalf);
        float ctrl1Y = clampCoord((y1 + tipY) * 0.5f, cy, maxHalf);
        float ctrl2X = clampCoord((x2 + tipX) * 0.5f - sideSign * ringR * 0.02f, cx, maxHalf);
        float ctrl2Y = clampCoord((y2 + tipY) * 0.5f, cy, maxHalf);

        s.path.rewind();
        s.path.moveTo(x1, y1);
        s.path.quadTo(ctrl1X, ctrl1Y, tipX, tipY);
        s.path.quadTo(ctrl2X, ctrl2Y, x2, y2);
        s.path.close();

        s.fillPaint.setShader(null);
        s.fillPaint.setColor(style.primaryColor);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.fillPaint);

        // Soft harmonized outline around sculpted ear
        s.strokePaint.setShader(null);
        s.strokePaint.setColor(ColorUtils.blendARGB(style.primaryColor, style.secondaryColor, 0.55f));
        s.strokePaint.setStrokeJoin(Paint.Join.ROUND);
        s.strokePaint.setStrokeWidth(earStroke);
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.92f));
        canvas.drawPath(s.path, s.strokePaint);

        // Inner tapered ear harmonized with user secondary color
        float ix1 = x1 + (tipX - x1) * 0.28f + (x2 - x1) * 0.16f;
        float iy1 = y1 + (tipY - y1) * 0.28f + (y2 - y1) * 0.16f;
        float ix2 = x2 + (tipX - x2) * 0.28f + (x1 - x2) * 0.16f;
        float iy2 = y2 + (tipY - y2) * 0.28f + (y1 - y2) * 0.16f;
        float itipX = (x1 + x2) * 0.5f + (tipX - (x1 + x2) * 0.5f) * 0.72f;
        float itipY = (y1 + y2) * 0.5f + (tipY - (y1 + y2) * 0.5f) * 0.72f;

        s.path.rewind();
        s.path.moveTo(ix1, iy1);
        s.path.lineTo(itipX, itipY);
        s.path.lineTo(ix2, iy2);
        s.path.close();

        s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.35f));
        s.fillPaint.setAlpha(toAlphaInt(alpha * 0.92f));
        canvas.drawPath(s.path, s.fillPaint);
    }

    // 4. CAPYBARA_CROWN (sleek color-harmonized 3-peak royal crown in top-right pocket, 100% clip-free)
    private static void drawCapybaraCrown(Canvas canvas, DrawScratch s, float cx, float cy,
                                          float radius, float strokePx, float alpha,
                                          NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx, alpha * 0.82f, style);

        float ringR = Math.max(1f, radius - strokePx * 0.55f - 0.6f);
        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        // Sleek 3-peak minimalist crown tilted into the top-right (-45 deg) diagonal pocket
        float outlineW = Math.max(0.9f, strokePx * 0.30f);
        float pearlR = Math.max(1.2f, radius * 0.030f);
        float baseDist = Math.max(1f, ringR - strokePx * 0.22f);
        float rawHalfW = radius * 0.185f;
        float rawHeight = radius * 0.225f;
        float maxDiag = (radius - 1.2f - pearlR - outlineW * 0.6f) * SQRT_2;
        float availDiag = Math.max(0f, maxDiag - baseDist);
        float crownScale = Math.min(1f, availDiag / Math.max(1f, rawHeight + rawHalfW));

        if (crownScale > 0.2f) {
            float halfW = rawHalfW * crownScale;
            float crownH = rawHeight * crownScale;
            float sideH = crownH * 0.78f;
            float valleyH = crownH * 0.36f;
            float effPearlR = pearlR * Math.max(0.7f, crownScale);
            float baseY = cy - baseDist;

            canvas.save();
            canvas.rotate(45f, cx, cy);

            // Outer crown silhouette
            s.path.rewind();
            s.path.moveTo(cx - halfW * 0.86f, baseY);
            s.path.lineTo(cx - halfW, baseY - sideH);
            s.path.lineTo(cx - halfW * 0.42f, baseY - valleyH);
            s.path.lineTo(cx, baseY - crownH);
            s.path.lineTo(cx + halfW * 0.42f, baseY - valleyH);
            s.path.lineTo(cx + halfW, baseY - sideH);
            s.path.lineTo(cx + halfW * 0.86f, baseY);
            s.path.close();

            s.fillPaint.setShader(null);
            s.fillPaint.setColor(style.primaryColor);
            s.fillPaint.setAlpha(toAlphaInt(alpha));
            canvas.drawPath(s.path, s.fillPaint);

            // Inner center facet highlight harmonized with secondary color
            s.path.rewind();
            s.path.moveTo(cx - halfW * 0.34f, baseY - strokePx * 0.08f);
            s.path.lineTo(cx, baseY - crownH * 0.88f);
            s.path.lineTo(cx + halfW * 0.34f, baseY - strokePx * 0.08f);
            s.path.close();
            s.fillPaint.setColor(ColorUtils.blendARGB(style.primaryColor, style.secondaryColor, 0.58f));
            s.fillPaint.setAlpha(toAlphaInt(alpha * 0.9f));
            canvas.drawPath(s.path, s.fillPaint);

            // Crisp specular rim stroke
            s.strokePaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.55f));
            s.strokePaint.setStrokeJoin(Paint.Join.ROUND);
            s.strokePaint.setStrokeWidth(outlineW);
            s.strokePaint.setAlpha(toAlphaInt(alpha * 0.95f));
            s.path.rewind();
            s.path.moveTo(cx - halfW * 0.86f, baseY);
            s.path.lineTo(cx - halfW, baseY - sideH);
            s.path.lineTo(cx - halfW * 0.42f, baseY - valleyH);
            s.path.lineTo(cx, baseY - crownH);
            s.path.lineTo(cx + halfW * 0.42f, baseY - valleyH);
            s.path.lineTo(cx + halfW, baseY - sideH);
            s.path.lineTo(cx + halfW * 0.86f, baseY);
            s.path.close();
            canvas.drawPath(s.path, s.strokePaint);

            // Tiny luminous pearl tips on all 3 peaks
            s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.55f));
            s.fillPaint.setAlpha(toAlphaInt(alpha));
            canvas.drawCircle(cx, baseY - crownH - effPearlR * 0.35f, effPearlR, s.fillPaint);
            canvas.drawCircle(cx - halfW, baseY - sideH - effPearlR * 0.25f, effPearlR * 0.78f, s.fillPaint);
            canvas.drawCircle(cx + halfW, baseY - sideH - effPearlR * 0.25f, effPearlR * 0.78f, s.fillPaint);

            canvas.restore();
        }

        // Balanced star-dot accents in the opposite bottom-left (135 deg) pocket
        if (baseRadiusDp >= 20f) {
            float dotR = Math.max(1.2f, strokePx * 0.42f);
            float dotOrbit = Math.max(1f, Math.min(ringR + strokePx * 0.15f, radius - dotR - 0.9f));
            s.fillPaint.setShader(null);
            s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.4f));
            s.fillPaint.setAlpha(toAlphaInt(alpha * 0.92f));
            drawPolarDot(canvas, s.fillPaint, cx, cy, dotOrbit, 135f, dotR * 1.15f);
            s.fillPaint.setColor(style.primaryColor);
            s.fillPaint.setAlpha(toAlphaInt(alpha * 0.82f));
            drawPolarDot(canvas, s.fillPaint, cx, cy, Math.max(1f, dotOrbit - dotR * 0.5f), 118f, dotR * 0.72f);
            drawPolarDot(canvas, s.fillPaint, cx, cy, Math.max(1f, dotOrbit - dotR * 0.5f), 152f, dotR * 0.72f);
        }
    }

    // 5. SAKURA_WREATH (4 harmonized 5-petal blossoms in diagonal corner pockets, 100% clip-free)
    private static void drawSakuraWreath(Canvas canvas, DrawScratch s, float cx, float cy,
                                         float radius, float strokePx, float alpha,
                                         NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.9f, alpha * 0.75f, style);

        float ringR = Math.max(1f, radius - strokePx * 0.55f - 0.6f);
        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        float blossomR = Math.max(3.2f, ringR * (baseRadiusDp >= 24f ? 0.165f : 0.15f));
        float sway = (float) Math.sin(Math.toRadians(style.gradientAngle)) * 8f;
        float maxHalf = radius - 0.8f;
        int stamenColor = ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.68f);

        drawSakuraBlossom(canvas, s, cx, cy, ringR * 1.06f, maxHalf, -45f + sway, blossomR, alpha, style.primaryColor, style.secondaryColor, stamenColor);
        drawSakuraBlossom(canvas, s, cx, cy, ringR * 1.06f, maxHalf, 135f + sway, blossomR * 0.88f, alpha, style.secondaryColor, style.primaryColor, stamenColor);
        if (baseRadiusDp >= 20f) {
            drawSakuraBlossom(canvas, s, cx, cy, ringR * 1.04f, maxHalf, -135f + sway, blossomR * 0.66f, alpha * 0.92f, style.secondaryColor, style.primaryColor, stamenColor);
            drawSakuraBlossom(canvas, s, cx, cy, ringR * 1.04f, maxHalf, 45f + sway, blossomR * 0.62f, alpha * 0.88f, style.primaryColor, style.secondaryColor, stamenColor);
        }
    }

    private static void drawSakuraBlossom(Canvas canvas, DrawScratch s, float cx, float cy,
                                          float desiredR, float maxHalf, float deg, float r,
                                          float alpha, int petalColor, int innerColor, int stamenColor) {
        float anchorR = clampRadialToSquare(desiredR, deg, maxHalf, r + 0.4f);
        double rad = Math.toRadians(deg);
        float bx = cx + (float) (Math.cos(rad) * anchorR);
        float by = cy + (float) (Math.sin(rad) * anchorR);

        s.fillPaint.setShader(null);
        s.fillPaint.setColor(petalColor);
        s.fillPaint.setAlpha(toAlphaInt(alpha));

        for (int i = 0; i < 5; i++) {
            double a = Math.toRadians(i * 72.0 - 90.0);
            float px = bx + (float) (Math.cos(a) * r * 0.55f);
            float py = by + (float) (Math.sin(a) * r * 0.55f);
            canvas.drawCircle(px, py, r * 0.45f, s.fillPaint);
        }

        // Soft inner glow + harmonized luminous stamen
        s.fillPaint.setColor(innerColor);
        s.fillPaint.setAlpha(toAlphaInt(alpha * 0.85f));
        canvas.drawCircle(bx, by, r * 0.34f, s.fillPaint);

        s.fillPaint.setColor(stamenColor);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(bx, by, r * 0.20f, s.fillPaint);
    }

    // 6. CYBER_ORBIT (strictly bounded satellite halos)
    private static void drawCyberOrbit(Canvas canvas, DrawScratch s, float cx, float cy,
                                       float radius, float strokePx, float alpha,
                                       NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx, alpha * 0.85f, style);

        float ringR = Math.max(1f, radius - strokePx * 0.55f - 0.6f);
        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx * 0.9f);
        s.strokePaint.setAlpha(toAlphaInt(alpha));

        // Segmented dual orbital arcs
        s.rect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
        float baseAngle = style.gradientAngle;
        canvas.drawArc(s.rect, baseAngle, 145f, false, s.strokePaint);
        canvas.drawArc(s.rect, baseAngle + 180f, 145f, false, s.strokePaint);

        // Two glowing satellites sized & positioned so glow halos stay 100% inside avatar bounds
        float satR = Math.max(1.8f, strokePx * (baseRadiusDp >= 24f ? 0.72f : 0.58f));
        float orbitR = Math.max(1f, Math.min(ringR - strokePx * 0.75f, radius - satR * 1.75f - 0.7f));
        s.rect.set(cx - orbitR, cy - orbitR, cx + orbitR, cy + orbitR);
        s.strokePaint.setStrokeWidth(Math.max(0.8f, strokePx * 0.32f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.65f));
        canvas.drawArc(s.rect, baseAngle + 150f, 38f, false, s.strokePaint);
        canvas.drawArc(s.rect, baseAngle + 330f, 38f, false, s.strokePaint);
        s.strokePaint.setShader(null);

        drawSatellite(canvas, s, cx, cy, orbitR, baseAngle + 152f, satR, style.primaryColor, alpha);
        drawSatellite(canvas, s, cx, cy, orbitR, baseAngle + 332f, satR * 0.85f, style.secondaryColor, alpha);
    }

    private static void drawSatellite(Canvas canvas, DrawScratch s, float cx, float cy,
                                      float orbitR, float deg, float satR, int color, float alpha) {
        double rad = Math.toRadians(deg);
        float sx = cx + (float) (Math.cos(rad) * orbitR);
        float sy = cy + (float) (Math.sin(rad) * orbitR);

        s.fillPaint.setShader(null);
        s.fillPaint.setColor(color);
        s.fillPaint.setAlpha(toAlphaInt(alpha * 0.4f));
        canvas.drawCircle(sx, sy, satR * 1.75f, s.fillPaint);

        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(sx, sy, satR, s.fillPaint);

        s.fillPaint.setColor(Color.WHITE);
        s.fillPaint.setAlpha(toAlphaInt(alpha * 0.9f));
        canvas.drawCircle(sx, sy, satR * 0.45f, s.fillPaint);
    }

    // 7. LIQUID_GLASS (outer hairline clamped strictly inside avatar bounds)
    private static void drawLiquidGlass(Canvas canvas, DrawScratch s, float cx, float cy,
                                        float radius, float strokePx, float alpha,
                                        NexusAvatarFrameStyle style) {
        float ringR = Math.max(1f, radius - strokePx * 0.6f - 0.6f);

        // Subtle frosted aura kept strictly inside bounds
        if (style.glowIntensity > 0.01f) {
            float auraWidth = strokePx * 1.6f;
            float auraR = Math.max(1f, radius - auraWidth * 0.5f - 0.6f);
            s.strokePaint.setShader(null);
            s.strokePaint.setColor(style.secondaryColor);
            s.strokePaint.setStrokeWidth(auraWidth);
            s.strokePaint.setAlpha(toAlphaInt(alpha * style.glowIntensity * 0.25f));
            canvas.drawCircle(cx, cy, auraR, s.strokePaint);
        }

        // Translucent frosted glass body
        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx * 1.1f);
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.58f));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        // Crisp outer hairline edge clamped strictly inside bounds
        float hairlineW = Math.max(0.8f, strokePx * 0.28f);
        float hairlineR = Math.max(1f, Math.min(ringR + strokePx * 0.4f, radius - hairlineW * 0.5f - 0.6f));
        s.strokePaint.setColor(Color.WHITE);
        s.strokePaint.setStrokeWidth(hairlineW);
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.72f));
        canvas.drawCircle(cx, cy, hairlineR, s.strokePaint);

        // Specular glossy highlight arc (top-left) + counter-reflection (bottom-right)
        s.rect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
        s.strokePaint.setColor(Color.WHITE);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(Math.max(1.2f, strokePx * 0.55f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.92f));
        canvas.drawArc(s.rect, -148f + (style.gradientAngle - 135f) * 0.3f, 68f, false, s.strokePaint);

        s.strokePaint.setStrokeWidth(Math.max(0.9f, strokePx * 0.35f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.52f));
        canvas.drawArc(s.rect, 32f + (style.gradientAngle - 135f) * 0.3f, 44f, false, s.strokePaint);
    }

    private static float clampRadialToSquare(float desiredR, float deg, float maxHalf, float itemR) {
        double rad = Math.toRadians(deg);
        float ux = Math.abs((float) Math.cos(rad));
        float uy = Math.abs((float) Math.sin(rad));
        float avail = Math.max(0f, maxHalf - itemR);
        float maxX = ux > 0.001f ? avail / ux : Float.MAX_VALUE;
        float maxY = uy > 0.001f ? avail / uy : Float.MAX_VALUE;
        return Math.max(0f, Math.min(desiredR, Math.min(maxX, maxY)));
    }

    private static float clampCoord(float value, float center, float maxHalf) {
        return Math.max(center - maxHalf, Math.min(center + maxHalf, value));
    }

    private static void drawPolarDot(Canvas canvas, Paint paint, float cx, float cy,
                                     float r, float deg, float dotR) {
        double rad = Math.toRadians(deg);
        canvas.drawCircle(cx + (float) (Math.cos(rad) * r), cy + (float) (Math.sin(rad) * r), dotR, paint);
    }

    private static int toAlphaInt(float alpha) {
        return Math.max(0, Math.min(255, Math.round(alpha * 255f)));
    }

    private static final class DrawScratch {
        final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        final Path path = new Path();
        final RectF rect = new RectF();
        final Matrix shaderMatrix = new Matrix();
        final int[] sweepColors = new int[3];

        @Nullable
        SweepGradient cachedSweep;
        int cachedPrimary;
        int cachedSecondary;

        DrawScratch() {
            strokePaint.setStyle(Paint.Style.STROKE);
            fillPaint.setStyle(Paint.Style.FILL);
        }

        Shader getSweepShader(int primary, int secondary, float cx, float cy, float angleDeg) {
            if (cachedSweep == null || cachedPrimary != primary || cachedSecondary != secondary) {
                cachedPrimary = primary;
                cachedSecondary = secondary;
                sweepColors[0] = primary;
                sweepColors[1] = secondary;
                sweepColors[2] = primary;
                cachedSweep = new SweepGradient(0f, 0f, sweepColors, null);
            }
            shaderMatrix.reset();
            shaderMatrix.postRotate(angleDeg);
            shaderMatrix.postTranslate(cx, cy);
            cachedSweep.setLocalMatrix(shaderMatrix);
            return cachedSweep;
        }
    }
}
