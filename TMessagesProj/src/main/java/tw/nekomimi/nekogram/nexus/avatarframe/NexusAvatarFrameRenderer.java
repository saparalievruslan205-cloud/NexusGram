package tw.nekomimi.nekogram.nexus.avatarframe;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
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
     * Gives drawings generous room outside the circular avatar edge.
     */
    public static final float DOODLE_CANVAS_RATIO = NexusAvatarFrameStyle.DEFAULT_DOODLE_CANVAS_RATIO;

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
            case NexusAvatarFrameStyle.PRESET_DEVIL_HORNS:
                drawDevilHorns(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_ANGEL_HALO:
                drawAngelHalo(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_PIXEL_BLOCK:
                drawPixelBlock(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style);
                break;
            case NexusAvatarFrameStyle.PRESET_FOX_EARS:
                drawFoxEars(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_DRAGON_FLAME:
                drawDragonFlame(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_GALAXY_MOON:
                drawGalaxyMoon(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_THUNDER_AURA:
                drawThunderAura(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_RIBBON_BOW:
                drawRibbonBow(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_ROYAL_DIAMOND:
                drawRoyalDiamond(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_PHOENIX_WINGS:
                drawPhoenixWings(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_BUTTERFLIES:
                drawButterflies(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_AURORA_WAVES:
                drawAuroraWaves(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
                break;
            case NexusAvatarFrameStyle.PRESET_LAUREL_WREATH:
                drawLaurelWreath(canvas, s, cx, cy, radius, strokePx, effectiveAlpha, style, baseRadiusDp);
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
                float imgCx = cx + style.imageOffsetX * (radius * 2f);
                float imgCy = cy + style.imageOffsetY * (radius * 2f);
                drawOverlayBitmap(canvas, s, frameBmp, imgCx, imgCy, radius * 2f * style.imageScale,
                        style.imageRotation, effectiveAlpha * style.imageAlpha);
            }
        }

        // 3. Finger-drawn doodle overlay layer
        if (style.hasCustomDoodle()) {
            Bitmap doodleBmp = getCachedBitmap(style.customDoodlePath);
            if (doodleBmp != null && !doodleBmp.isRecycled()) {
                drawOverlayBitmap(canvas, s, doodleBmp, cx, cy, radius * 2f * style.doodleCanvasRatio,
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
            float glowR = radius + strokePx * (0.15f + i * 0.30f);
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

        float ringR = radius + strokePx * 0.10f;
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
        float ringR = radius + strokePx * 0.10f;
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        // Inner icy rim
        s.strokePaint.setColor(0xFFEFFFFF);
        s.strokePaint.setStrokeWidth(Math.max(0.8f, strokePx * 0.35f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.8f));
        canvas.drawCircle(cx, cy, ringR - strokePx * 0.35f, s.strokePaint);

        // 4 crisp 6-arm ice crystals orbiting freely outside the avatar edge
        float flakeScale = baseRadiusDp >= 26f ? 1f : 0.85f;
        float mainFlakeR = Math.max(3.0f, radius * 0.155f * flakeScale);
        float sway = (float) Math.sin(Math.toRadians(style.gradientAngle)) * 8f;
        drawSnowflake(canvas, s, cx, cy, ringR * 1.12f, -45f + sway, mainFlakeR, alpha, style.primaryColor, style.secondaryColor);
        drawSnowflake(canvas, s, cx, cy, ringR * 1.12f, 135f + sway, mainFlakeR * 0.90f, alpha, style.secondaryColor, style.primaryColor);
        if (baseRadiusDp >= 20f) {
            drawSnowflake(canvas, s, cx, cy, ringR * 1.12f, -135f + sway, mainFlakeR * 0.68f, alpha * 0.92f, style.secondaryColor, Color.WHITE);
            drawSnowflake(canvas, s, cx, cy, ringR * 1.12f, 45f + sway, mainFlakeR * 0.64f, alpha * 0.88f, style.primaryColor, Color.WHITE);
        }

        // Ice crystal sparkle dots orbiting slightly outside the ring
        s.fillPaint.setShader(null);
        s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.7f));
        s.fillPaint.setAlpha(toAlphaInt(alpha * 0.88f));
        float dotR = Math.max(1.2f, strokePx * 0.36f);
        float dotOrbit = ringR * 1.06f;
        drawPolarDot(canvas, s.fillPaint, cx, cy, dotOrbit, -90f + sway, dotR);
        drawPolarDot(canvas, s.fillPaint, cx, cy, dotOrbit, 90f + sway, dotR * 0.85f);
    }

    private static void drawSnowflake(Canvas canvas, DrawScratch s, float cx, float cy,
                                      float anchorR, float deg, float flakeR,
                                      float alpha, int haloColor, int armTintColor) {
        float haloR = flakeR * 1.15f;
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

    // 3. CAT_EARS (sleek sculpted ears rising freely above the avatar rim)
    private static void drawCatEars(Canvas canvas, DrawScratch s, float cx, float cy,
                                    float radius, float strokePx, float alpha,
                                    NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.85f, alpha * 0.75f, style);

        float ringR = radius + strokePx * 0.08f;

        // Draw left & right cat ears rising freely outside top-left & top-right edges
        drawSingleCatEar(canvas, s, cx, cy, ringR, -130f, -1, strokePx, alpha, style);
        drawSingleCatEar(canvas, s, cx, cy, ringR, -50f, 1, strokePx, alpha, style);

        // Main soft gradient circular rim on top of ear bases
        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        // Subtle balanced bottom-corner sparkles around the outer ring
        if (baseRadiusDp >= 22f) {
            s.fillPaint.setShader(null);
            s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.4f));
            s.fillPaint.setAlpha(toAlphaInt(alpha * 0.88f));
            float dotR = Math.max(1.3f, strokePx * 0.40f);
            float dotOrbit = ringR + strokePx * 0.45f;
            drawPolarDot(canvas, s.fillPaint, cx, cy, dotOrbit, 145f, dotR);
            drawPolarDot(canvas, s.fillPaint, cx, cy, dotOrbit, 35f, dotR);
        }
    }

    private static void drawSingleCatEar(Canvas canvas, DrawScratch s, float cx, float cy,
                                         float ringR, float centerDeg, int sideSign,
                                         float strokePx, float alpha, NexusAvatarFrameStyle style) {
        // (x1, y1) is the outer base point and (x2, y2) the inner one, so both ears mirror exactly.
        double radOuter = Math.toRadians(centerDeg + sideSign * 18f);
        double radInner = Math.toRadians(centerDeg - sideSign * 18f);
        double radTip = Math.toRadians(centerDeg + sideSign * 2f);

        float earStroke = Math.max(1.0f, strokePx * 0.34f);

        float baseR = ringR - strokePx * 0.15f;
        float x1 = cx + (float) (Math.cos(radOuter) * baseR);
        float y1 = cy + (float) (Math.sin(radOuter) * baseR);
        float x2 = cx + (float) (Math.cos(radInner) * baseR);
        float y2 = cy + (float) (Math.sin(radInner) * baseR);

        float tipDist = ringR + ringR * 0.36f;
        float tipX = cx + (float) (Math.cos(radTip) * tipDist);
        float tipY = cy + (float) (Math.sin(radTip) * tipDist);

        float ctrl1X = (x1 + tipX) * 0.5f + sideSign * ringR * 0.02f;
        float ctrl1Y = (y1 + tipY) * 0.5f;
        float ctrl2X = (x2 + tipX) * 0.5f - sideSign * ringR * 0.02f;
        float ctrl2Y = (y2 + tipY) * 0.5f;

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

    // 4. CAPYBARA_CROWN (sleek color-harmonized 3-peak royal crown perched outside top-right rim)
    private static void drawCapybaraCrown(Canvas canvas, DrawScratch s, float cx, float cy,
                                          float radius, float strokePx, float alpha,
                                          NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx, alpha * 0.82f, style);

        float ringR = radius + strokePx * 0.08f;
        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        // Sleek 3-peak minimalist crown perched freely on the outer top-right (-45 deg) rim
        float outlineW = Math.max(0.9f, strokePx * 0.30f);
        float pearlR = Math.max(1.2f, radius * 0.032f);
        float baseDist = ringR - strokePx * 0.10f;
        float rawHalfW = radius * 0.21f;
        float rawHeight = radius * 0.26f;
        float crownScale = 1.0f;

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

        // Balanced star-dot accents in the opposite bottom-left (135 deg) rim
        if (baseRadiusDp >= 20f) {
            float dotR = Math.max(1.2f, strokePx * 0.42f);
            float dotOrbit = ringR + strokePx * 0.55f;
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

    // 5. SAKURA_WREATH (4 harmonized 5-petal blossoms arranged around the outer rim)
    private static void drawSakuraWreath(Canvas canvas, DrawScratch s, float cx, float cy,
                                         float radius, float strokePx, float alpha,
                                         NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.9f, alpha * 0.75f, style);

        float ringR = radius + strokePx * 0.08f;
        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        float blossomR = Math.max(3.2f, ringR * (baseRadiusDp >= 24f ? 0.165f : 0.15f));
        float sway = (float) Math.sin(Math.toRadians(style.gradientAngle)) * 8f;
        int stamenColor = ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.68f);

        drawSakuraBlossom(canvas, s, cx, cy, ringR * 1.10f, -45f + sway, blossomR, alpha, style.primaryColor, style.secondaryColor, stamenColor);
        drawSakuraBlossom(canvas, s, cx, cy, ringR * 1.10f, 135f + sway, blossomR * 0.88f, alpha, style.secondaryColor, style.primaryColor, stamenColor);
        if (baseRadiusDp >= 20f) {
            drawSakuraBlossom(canvas, s, cx, cy, ringR * 1.10f, -135f + sway, blossomR * 0.66f, alpha * 0.92f, style.secondaryColor, style.primaryColor, stamenColor);
            drawSakuraBlossom(canvas, s, cx, cy, ringR * 1.10f, 45f + sway, blossomR * 0.62f, alpha * 0.88f, style.primaryColor, style.secondaryColor, stamenColor);
        }
    }

    private static void drawSakuraBlossom(Canvas canvas, DrawScratch s, float cx, float cy,
                                          float anchorR, float deg, float r,
                                          float alpha, int petalColor, int innerColor, int stamenColor) {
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

    // 6. CYBER_ORBIT (outer satellite halos orbiting freely outside the avatar edge)
    private static void drawCyberOrbit(Canvas canvas, DrawScratch s, float cx, float cy,
                                       float radius, float strokePx, float alpha,
                                       NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx, alpha * 0.85f, style);

        float ringR = radius + strokePx * 0.08f;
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

        // Two glowing satellites orbiting freely outside the main rim
        float satR = Math.max(1.8f, strokePx * (baseRadiusDp >= 24f ? 0.72f : 0.58f));
        float orbitR = ringR + strokePx * 0.70f;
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

    // 7. LIQUID_GLASS (translucent outer glass rim with crisp outer hairline)
    private static void drawLiquidGlass(Canvas canvas, DrawScratch s, float cx, float cy,
                                        float radius, float strokePx, float alpha,
                                        NexusAvatarFrameStyle style) {
        float ringR = radius + strokePx * 0.10f;

        // Subtle frosted aura around the outer edge
        if (style.glowIntensity > 0.01f) {
            float auraWidth = strokePx * 1.6f;
            float auraR = ringR + strokePx * 0.25f;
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

        // Crisp outer hairline edge
        float hairlineW = Math.max(0.8f, strokePx * 0.28f);
        float hairlineR = ringR + strokePx * 0.55f;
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

    // 8. DEVIL_HORNS (curved glossy horns rising freely from top-left and top-right)
    private static void drawDevilHorns(Canvas canvas, DrawScratch s, float cx, float cy,
                                       float radius, float strokePx, float alpha,
                                       NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.9f, alpha * 0.8f, style);
        float ringR = radius + strokePx * 0.08f;

        drawSingleDevilHorn(canvas, s, cx, cy, ringR, -128f, -1, strokePx, alpha, style);
        drawSingleDevilHorn(canvas, s, cx, cy, ringR, -52f, 1, strokePx, alpha, style);

        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        if (baseRadiusDp >= 22f) {
            float dotR = Math.max(1.2f, strokePx * 0.36f);
            s.fillPaint.setShader(null);
            s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.4f));
            s.fillPaint.setAlpha(toAlphaInt(alpha * 0.88f));
            drawPolarDot(canvas, s.fillPaint, cx, cy, ringR + strokePx * 0.45f, 148f, dotR);
            drawPolarDot(canvas, s.fillPaint, cx, cy, ringR + strokePx * 0.45f, 32f, dotR);
        }
    }

    private static void drawSingleDevilHorn(Canvas canvas, DrawScratch s, float cx, float cy,
                                            float ringR, float centerDeg, int sideSign,
                                            float strokePx, float alpha, NexusAvatarFrameStyle style) {
        // (x1, y1) is the outer base point and (x2, y2) the inner one, so both horns mirror exactly.
        double radOuter = Math.toRadians(centerDeg + sideSign * 13f);
        double radInner = Math.toRadians(centerDeg - sideSign * 13f);
        double radTip = Math.toRadians(centerDeg + sideSign * 14f);
        float baseR = ringR - strokePx * 0.14f;
        float x1 = cx + (float) (Math.cos(radOuter) * baseR);
        float y1 = cy + (float) (Math.sin(radOuter) * baseR);
        float x2 = cx + (float) (Math.cos(radInner) * baseR);
        float y2 = cy + (float) (Math.sin(radInner) * baseR);
        float tipDist = ringR * 1.32f;
        float tipX = cx + (float) (Math.cos(radTip) * tipDist);
        float tipY = cy + (float) (Math.sin(radTip) * tipDist);

        float ctrlOuterX = (x1 + tipX) * 0.5f + sideSign * ringR * 0.11f;
        float ctrlOuterY = (y1 + tipY) * 0.5f + ringR * 0.04f;
        float ctrlInnerX = (x2 + tipX) * 0.5f - sideSign * ringR * 0.04f;
        float ctrlInnerY = (y2 + tipY) * 0.5f - ringR * 0.06f;

        s.path.rewind();
        s.path.moveTo(x1, y1);
        s.path.quadTo(ctrlOuterX, ctrlOuterY, tipX, tipY);
        s.path.quadTo(ctrlInnerX, ctrlInnerY, x2, y2);
        s.path.close();

        s.fillPaint.setShader(null);
        s.fillPaint.setColor(style.primaryColor);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.fillPaint);

        s.strokePaint.setShader(null);
        s.strokePaint.setColor(ColorUtils.blendARGB(style.primaryColor, style.secondaryColor, 0.55f));
        s.strokePaint.setStrokeJoin(Paint.Join.ROUND);
        s.strokePaint.setStrokeWidth(Math.max(0.9f, strokePx * 0.28f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.92f));
        canvas.drawPath(s.path, s.strokePaint);

        // Specular ridge along the horn curve
        s.strokePaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.65f));
        s.strokePaint.setStrokeWidth(Math.max(0.7f, strokePx * 0.18f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.72f));
        s.path.rewind();
        s.path.moveTo((x1 + x2) * 0.5f, (y1 + y2) * 0.5f);
        s.path.quadTo((ctrlOuterX + ctrlInnerX) * 0.5f, (ctrlOuterY + ctrlInnerY) * 0.5f, tipX, tipY);
        canvas.drawPath(s.path, s.strokePaint);
    }

    // 9. ANGEL_HALO (floating luminous halo ellipse above top edge + radiant rim)
    private static void drawAngelHalo(Canvas canvas, DrawScratch s, float cx, float cy,
                                      float radius, float strokePx, float alpha,
                                      NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.9f, alpha * 0.85f, style);
        float ringR = radius + strokePx * 0.08f;

        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx * 0.95f);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        // Floating halo centered above the avatar rim (top edge stays <= radius * 1.32)
        float haloRx = radius * 0.44f;
        float haloRy = Math.max(2.2f, radius * 0.105f);
        float haloCy = cy - ringR - haloRy * 1.25f;

        s.rect.set(cx - haloRx, haloCy - haloRy, cx + haloRx, haloCy + haloRy);
        s.strokePaint.setColor(style.primaryColor);
        s.strokePaint.setStrokeWidth(Math.max(2.0f, strokePx * 1.45f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.34f));
        canvas.drawOval(s.rect, s.strokePaint);

        s.strokePaint.setColor(ColorUtils.blendARGB(style.primaryColor, style.secondaryColor, 0.35f));
        s.strokePaint.setStrokeWidth(Math.max(1.3f, strokePx * 0.72f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.95f));
        canvas.drawOval(s.rect, s.strokePaint);

        s.strokePaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.75f));
        s.strokePaint.setStrokeWidth(Math.max(0.8f, strokePx * 0.30f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.90f));
        canvas.drawOval(s.rect, s.strokePaint);

        if (baseRadiusDp >= 20f) {
            float starR = Math.max(2.0f, radius * 0.085f);
            int starColor = ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.6f);
            drawFourPointStar(canvas, s, cx - haloRx - starR * 0.9f, haloCy + haloRy * 0.3f, starR, starColor, alpha * 0.9f);
            drawFourPointStar(canvas, s, cx + haloRx + starR * 0.9f, haloCy - haloRy * 0.2f, starR * 0.85f, style.primaryColor, alpha * 0.9f);
        }
    }

    // 10. PIXEL_BLOCK (Minecraft-style stepped pixel outer frame + corner studs)
    private static void drawPixelBlock(Canvas canvas, DrawScratch s, float cx, float cy,
                                       float radius, float strokePx, float alpha,
                                       NexusAvatarFrameStyle style) {
        float ringR = radius + strokePx * 0.12f;
        float half = ringR * 0.98f;
        float step = Math.max(2.0f, radius * 0.14f);

        // Build stepped octagonal pixel frame (max corner dist ~1.25 * radius)
        float l = cx - half;
        float t = cy - half;
        float r = cx + half;
        float b = cy + half;
        s.path.rewind();
        s.path.moveTo(l + 2f * step, t);
        s.path.lineTo(r - 2f * step, t);
        s.path.lineTo(r - 2f * step, t + step);
        s.path.lineTo(r - step, t + step);
        s.path.lineTo(r - step, t + 2f * step);
        s.path.lineTo(r, t + 2f * step);
        s.path.lineTo(r, b - 2f * step);
        s.path.lineTo(r - step, b - 2f * step);
        s.path.lineTo(r - step, b - step);
        s.path.lineTo(r - 2f * step, b - step);
        s.path.lineTo(r - 2f * step, b);
        s.path.lineTo(l + 2f * step, b);
        s.path.lineTo(l + 2f * step, b - step);
        s.path.lineTo(l + step, b - step);
        s.path.lineTo(l + step, b - 2f * step);
        s.path.lineTo(l, b - 2f * step);
        s.path.lineTo(l, t + 2f * step);
        s.path.lineTo(l + step, t + 2f * step);
        s.path.lineTo(l + step, t + step);
        s.path.lineTo(l + 2f * step, t + step);
        s.path.close();

        if (style.glowIntensity > 0.01f) {
            s.strokePaint.setShader(s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle));
            s.strokePaint.setStrokeJoin(Paint.Join.MITER);
            s.strokePaint.setStrokeWidth(strokePx * 2.1f);
            s.strokePaint.setAlpha(toAlphaInt(alpha * style.glowIntensity * 0.25f));
            canvas.drawPath(s.path, s.strokePaint);
        }

        s.strokePaint.setShader(s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle));
        s.strokePaint.setStrokeJoin(Paint.Join.MITER);
        s.strokePaint.setStrokeWidth(strokePx * 0.95f);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.strokePaint);
        s.strokePaint.setShader(null);

        // 4 glowing square pixel gems at corners
        float gem = Math.max(2.0f, strokePx * 0.95f);
        s.fillPaint.setShader(null);
        s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.45f));
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        float gOff = half - step * 0.5f;
        canvas.drawRect(cx - gOff - gem * 0.5f, cy - gOff - gem * 0.5f, cx - gOff + gem * 0.5f, cy - gOff + gem * 0.5f, s.fillPaint);
        canvas.drawRect(cx + gOff - gem * 0.5f, cy - gOff - gem * 0.5f, cx + gOff + gem * 0.5f, cy - gOff + gem * 0.5f, s.fillPaint);
        canvas.drawRect(cx - gOff - gem * 0.5f, cy + gOff - gem * 0.5f, cx - gOff + gem * 0.5f, cy + gOff + gem * 0.5f, s.fillPaint);
        canvas.drawRect(cx + gOff - gem * 0.5f, cy + gOff - gem * 0.5f, cx + gOff + gem * 0.5f, cy + gOff + gem * 0.5f, s.fillPaint);
    }

    // 11. FOX_EARS (tall slender kitsune ears with tipped tufts rising above rim)
    private static void drawFoxEars(Canvas canvas, DrawScratch s, float cx, float cy,
                                    float radius, float strokePx, float alpha,
                                    NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.85f, alpha * 0.78f, style);
        float ringR = radius + strokePx * 0.08f;

        drawSingleFoxEar(canvas, s, cx, cy, ringR, -132f, -1, strokePx, alpha, style);
        drawSingleFoxEar(canvas, s, cx, cy, ringR, -48f, 1, strokePx, alpha, style);

        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        if (baseRadiusDp >= 22f) {
            float dotR = Math.max(1.2f, strokePx * 0.36f);
            s.fillPaint.setShader(null);
            s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.5f));
            s.fillPaint.setAlpha(toAlphaInt(alpha * 0.86f));
            drawPolarDot(canvas, s.fillPaint, cx, cy, ringR + strokePx * 0.45f, 90f, dotR * 1.1f);
            drawPolarDot(canvas, s.fillPaint, cx, cy, ringR + strokePx * 0.40f, 110f, dotR * 0.7f);
            drawPolarDot(canvas, s.fillPaint, cx, cy, ringR + strokePx * 0.40f, 70f, dotR * 0.7f);
        }
    }

    private static void drawSingleFoxEar(Canvas canvas, DrawScratch s, float cx, float cy,
                                         float ringR, float centerDeg, int sideSign,
                                         float strokePx, float alpha, NexusAvatarFrameStyle style) {
        // (x1, y1) is the outer base point and (x2, y2) the inner one, so both ears mirror exactly.
        double radOuter = Math.toRadians(centerDeg + sideSign * 16f);
        double radInner = Math.toRadians(centerDeg - sideSign * 16f);
        double radTip = Math.toRadians(centerDeg + sideSign * 6f);
        float baseR = ringR - strokePx * 0.14f;
        float x1 = cx + (float) (Math.cos(radOuter) * baseR);
        float y1 = cy + (float) (Math.sin(radOuter) * baseR);
        float x2 = cx + (float) (Math.cos(radInner) * baseR);
        float y2 = cy + (float) (Math.sin(radInner) * baseR);
        float tipDist = ringR * 1.38f;
        float tipX = cx + (float) (Math.cos(radTip) * tipDist);
        float tipY = cy + (float) (Math.sin(radTip) * tipDist);

        s.path.rewind();
        s.path.moveTo(x1, y1);
        s.path.quadTo((x1 + tipX) * 0.5f + sideSign * ringR * 0.06f, (y1 + tipY) * 0.5f, tipX, tipY);
        s.path.quadTo((x2 + tipX) * 0.5f - sideSign * ringR * 0.03f, (y2 + tipY) * 0.5f, x2, y2);
        s.path.close();

        s.fillPaint.setShader(null);
        s.fillPaint.setColor(style.primaryColor);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.fillPaint);

        // Pale inner fluff
        float midBaseX = (x1 + x2) * 0.5f;
        float midBaseY = (y1 + y2) * 0.5f;
        s.path.rewind();
        s.path.moveTo(x1 + (x2 - x1) * 0.24f, y1 + (y2 - y1) * 0.24f);
        s.path.lineTo(midBaseX + (tipX - midBaseX) * 0.68f, midBaseY + (tipY - midBaseY) * 0.68f);
        s.path.lineTo(x2 - (x2 - x1) * 0.24f, y2 - (y2 - y1) * 0.24f);
        s.path.close();
        s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.45f));
        s.fillPaint.setAlpha(toAlphaInt(alpha * 0.92f));
        canvas.drawPath(s.path, s.fillPaint);

        // Crisp dark/secondary tip cap
        s.fillPaint.setColor(ColorUtils.blendARGB(style.primaryColor, style.secondaryColor, 0.65f));
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(tipX, tipY, Math.max(1.2f, strokePx * 0.42f), s.fillPaint);
    }

    // 12. DRAGON_FLAME (dynamic flame tongues licking around the outer rim)
    private static void drawDragonFlame(Canvas canvas, DrawScratch s, float cx, float cy,
                                        float radius, float strokePx, float alpha,
                                        NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 1.15f, alpha * 0.9f, style);
        float ringR = radius + strokePx * 0.08f;

        int tongues = baseRadiusDp >= 24f ? 10 : 8;
        float stepDeg = 360f / tongues;
        for (int i = 0; i < tongues; i++) {
            float deg = style.gradientAngle + i * stepDeg;
            float spikeLen = ringR * (i % 2 == 0 ? 0.25f : 0.16f);
            double radBaseL = Math.toRadians(deg - stepDeg * 0.34f);
            double radBaseR = Math.toRadians(deg + stepDeg * 0.34f);
            double radTip = Math.toRadians(deg + (i % 2 == 0 ? 7f : -5f));

            float x1 = cx + (float) (Math.cos(radBaseL) * (ringR - strokePx * 0.12f));
            float y1 = cy + (float) (Math.sin(radBaseL) * (ringR - strokePx * 0.12f));
            float x2 = cx + (float) (Math.cos(radBaseR) * (ringR - strokePx * 0.12f));
            float y2 = cy + (float) (Math.sin(radBaseR) * (ringR - strokePx * 0.12f));
            float tx = cx + (float) (Math.cos(radTip) * (ringR + spikeLen));
            float ty = cy + (float) (Math.sin(radTip) * (ringR + spikeLen));

            s.path.rewind();
            s.path.moveTo(x1, y1);
            s.path.quadTo((x1 + tx) * 0.5f, (y1 + ty) * 0.5f, tx, ty);
            s.path.quadTo((x2 + tx) * 0.5f, (y2 + ty) * 0.5f, x2, y2);
            s.path.close();

            s.fillPaint.setShader(null);
            s.fillPaint.setColor(i % 2 == 0 ? style.primaryColor : ColorUtils.blendARGB(style.primaryColor, style.secondaryColor, 0.55f));
            s.fillPaint.setAlpha(toAlphaInt(alpha * 0.92f));
            canvas.drawPath(s.path, s.fillPaint);
        }

        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);
    }

    // 13. GALAXY_MOON (orbiting crescent moon + harmonized star cluster)
    private static void drawGalaxyMoon(Canvas canvas, DrawScratch s, float cx, float cy,
                                       float radius, float strokePx, float alpha,
                                       NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.9f, alpha * 0.85f, style);
        float ringR = radius + strokePx * 0.08f;

        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx * 0.92f);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        // Crescent moon at top-left (or rotated by gradientAngle slightly)
        float moonDeg = -135f + (style.gradientAngle - 30f) * 0.25f;
        double rad = Math.toRadians(moonDeg);
        float orbitR = ringR * 1.12f;
        float mx = cx + (float) (Math.cos(rad) * orbitR);
        float my = cy + (float) (Math.sin(rad) * orbitR);
        float moonR = Math.max(4.0f, radius * 0.19f);

        s.fillPaint.setShader(null);
        s.fillPaint.setColor(style.primaryColor);
        s.fillPaint.setAlpha(toAlphaInt(alpha * 0.35f));
        canvas.drawCircle(mx, my, moonR * 1.25f, s.fillPaint);

        // Draw crisp crescent via two intersecting arcs
        s.path.rewind();
        s.rect.set(mx - moonR, my - moonR, mx + moonR, my + moonR);
        s.path.addArc(s.rect, 40f, 260f);
        float innerR = moonR * 0.78f;
        float ix = mx + moonR * 0.34f;
        float iy = my - moonR * 0.16f;
        s.rect.set(ix - innerR, iy - innerR, ix + innerR, iy + innerR);
        s.path.arcTo(s.rect, -90f, -200f, false);
        s.path.close();

        s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.55f));
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.fillPaint);

        if (baseRadiusDp >= 20f) {
            float s1 = Math.max(2.2f, radius * 0.11f);
            double r1 = Math.toRadians(45f + (style.gradientAngle - 30f) * 0.25f);
            double r2 = Math.toRadians(-45f + (style.gradientAngle - 30f) * 0.25f);
            double r3 = Math.toRadians(135f + (style.gradientAngle - 30f) * 0.25f);
            drawFourPointStar(canvas, s, cx + (float) (Math.cos(r1) * orbitR), cy + (float) (Math.sin(r1) * orbitR), s1, style.secondaryColor, alpha);
            drawFourPointStar(canvas, s, cx + (float) (Math.cos(r2) * orbitR), cy + (float) (Math.sin(r2) * orbitR), s1 * 0.78f, ColorUtils.blendARGB(style.primaryColor, Color.WHITE, 0.45f), alpha * 0.92f);
            drawFourPointStar(canvas, s, cx + (float) (Math.cos(r3) * (ringR * 1.08f)), cy + (float) (Math.sin(r3) * (ringR * 1.08f)), s1 * 0.65f, style.primaryColor, alpha * 0.88f);
        }
    }

    // 14. THUNDER_AURA (crisp jagged lightning bolts outside rim)
    private static void drawThunderAura(Canvas canvas, DrawScratch s, float cx, float cy,
                                        float radius, float strokePx, float alpha,
                                        NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 1.0f, alpha * 0.85f, style);
        float ringR = radius + strokePx * 0.08f;

        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx * 0.95f);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        drawLightningBolt(canvas, s, cx, cy, ringR, -45f + style.gradientAngle * 0.1f, radius * 0.25f, style.primaryColor, style.secondaryColor, alpha);
        drawLightningBolt(canvas, s, cx, cy, ringR, 135f + style.gradientAngle * 0.1f, radius * 0.24f, style.secondaryColor, style.primaryColor, alpha);
        if (baseRadiusDp >= 24f) {
            drawLightningBolt(canvas, s, cx, cy, ringR, -135f + style.gradientAngle * 0.1f, radius * 0.18f, style.secondaryColor, Color.WHITE, alpha * 0.9f);
        }
    }

    private static void drawLightningBolt(Canvas canvas, DrawScratch s, float cx, float cy,
                                          float ringR, float deg, float size,
                                          int fillColor, int edgeColor, float alpha) {
        double rad = Math.toRadians(deg);
        float bx = cx + (float) (Math.cos(rad) * (ringR * 1.08f));
        float by = cy + (float) (Math.sin(rad) * (ringR * 1.08f));

        s.path.rewind();
        s.path.moveTo(bx + size * 0.15f, by - size * 0.85f);
        s.path.lineTo(bx - size * 0.45f, by + size * 0.05f);
        s.path.lineTo(bx + size * 0.02f, by + size * 0.05f);
        s.path.lineTo(bx - size * 0.22f, by + size * 0.85f);
        s.path.lineTo(bx + size * 0.48f, by - size * 0.10f);
        s.path.lineTo(bx + size * 0.02f, by - size * 0.10f);
        s.path.close();

        s.fillPaint.setShader(null);
        s.fillPaint.setColor(fillColor);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.fillPaint);

        s.strokePaint.setShader(null);
        s.strokePaint.setColor(ColorUtils.blendARGB(edgeColor, Color.WHITE, 0.55f));
        s.strokePaint.setStrokeJoin(Paint.Join.ROUND);
        s.strokePaint.setStrokeWidth(Math.max(0.8f, size * 0.10f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.9f));
        canvas.drawPath(s.path, s.strokePaint);
    }

    // 15. RIBBON_BOW (cute sculpted ribbon bow perched on top rim)
    private static void drawRibbonBow(Canvas canvas, DrawScratch s, float cx, float cy,
                                      float radius, float strokePx, float alpha,
                                      NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.8f, alpha * 0.72f, style);
        float ringR = radius + strokePx * 0.08f;

        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        float bowY = cy - ringR - radius * 0.04f;
        float loopW = radius * 0.34f;
        float loopH = radius * 0.19f;
        float outlineW = Math.max(0.8f, strokePx * 0.28f);

        // Left & right ribbon loops
        for (int side = -1; side <= 1; side += 2) {
            s.path.rewind();
            s.path.moveTo(cx, bowY);
            s.path.cubicTo(
                    cx + side * loopW * 0.55f, bowY - loopH * 1.15f,
                    cx + side * loopW * 1.10f, bowY - loopH * 0.85f,
                    cx + side * loopW * 0.98f, bowY + loopH * 0.05f
            );
            s.path.cubicTo(
                    cx + side * loopW * 0.88f, bowY + loopH * 0.75f,
                    cx + side * loopW * 0.35f, bowY + loopH * 0.50f,
                    cx, bowY
            );
            s.path.close();

            s.fillPaint.setShader(null);
            s.fillPaint.setColor(style.primaryColor);
            s.fillPaint.setAlpha(toAlphaInt(alpha));
            canvas.drawPath(s.path, s.fillPaint);

            s.strokePaint.setShader(null);
            s.strokePaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.45f));
            s.strokePaint.setStrokeJoin(Paint.Join.ROUND);
            s.strokePaint.setStrokeWidth(outlineW);
            s.strokePaint.setAlpha(toAlphaInt(alpha * 0.92f));
            canvas.drawPath(s.path, s.strokePaint);
        }

        // Center knot
        float knotR = Math.max(2.0f, radius * 0.085f);
        s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, style.primaryColor, 0.35f));
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, bowY, knotR, s.fillPaint);

        if (baseRadiusDp >= 22f) {
            float dotR = Math.max(1.1f, strokePx * 0.34f);
            s.fillPaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.55f));
            s.fillPaint.setAlpha(toAlphaInt(alpha * 0.9f));
            drawPolarDot(canvas, s.fillPaint, cx, cy, ringR + strokePx * 0.45f, 135f, dotR);
            drawPolarDot(canvas, s.fillPaint, cx, cy, ringR + strokePx * 0.45f, 45f, dotR);
        }
    }

    // 16. ROYAL_DIAMOND (double facet ring + 4 compass diamond gems)
    private static void drawRoyalDiamond(Canvas canvas, DrawScratch s, float cx, float cy,
                                         float radius, float strokePx, float alpha,
                                         NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.95f, alpha * 0.8f, style);
        float ringR = radius + strokePx * 0.08f;

        Shader shader = s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle);
        s.strokePaint.setShader(shader);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx * 0.95f);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);

        // Outer delicate faceted hairline
        s.strokePaint.setColor(ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.6f));
        s.strokePaint.setStrokeWidth(Math.max(0.75f, strokePx * 0.25f));
        s.strokePaint.setAlpha(toAlphaInt(alpha * 0.72f));
        canvas.drawCircle(cx, cy, ringR + strokePx * 0.55f, s.strokePaint);

        float gemR = Math.max(2.6f, radius * 0.145f);
        float orbitR = ringR * 1.12f;
        drawDiamondGem(canvas, s, cx, cy, orbitR, -90f, gemR, style.primaryColor, style.secondaryColor, alpha);
        if (baseRadiusDp >= 20f) {
            drawDiamondGem(canvas, s, cx, cy, orbitR, 90f, gemR * 0.82f, style.secondaryColor, style.primaryColor, alpha * 0.95f);
            drawDiamondGem(canvas, s, cx, cy, orbitR, 0f, gemR * 0.70f, style.primaryColor, style.secondaryColor, alpha * 0.92f);
            drawDiamondGem(canvas, s, cx, cy, orbitR, 180f, gemR * 0.70f, style.secondaryColor, style.primaryColor, alpha * 0.92f);
        }
    }

    private static void drawDiamondGem(Canvas canvas, DrawScratch s, float cx, float cy,
                                       float orbitR, float deg, float r,
                                       int primary, int secondary, float alpha) {
        double rad = Math.toRadians(deg);
        float gx = cx + (float) (Math.cos(rad) * orbitR);
        float gy = cy + (float) (Math.sin(rad) * orbitR);
        s.path.rewind();
        s.path.moveTo(gx, gy - r * 1.1f);
        s.path.lineTo(gx + r * 0.85f, gy);
        s.path.lineTo(gx, gy + r * 1.1f);
        s.path.lineTo(gx - r * 0.85f, gy);
        s.path.close();

        s.fillPaint.setShader(null);
        s.fillPaint.setColor(primary);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.fillPaint);

        // Top facet sheen
        s.path.rewind();
        s.path.moveTo(gx, gy - r * 1.1f);
        s.path.lineTo(gx + r * 0.85f, gy);
        s.path.lineTo(gx, gy);
        s.path.close();
        s.fillPaint.setColor(ColorUtils.blendARGB(secondary, Color.WHITE, 0.6f));
        s.fillPaint.setAlpha(toAlphaInt(alpha * 0.9f));
        canvas.drawPath(s.path, s.fillPaint);
    }

    private static void drawSweepRing(Canvas canvas, DrawScratch s, float cx, float cy, float ringR,
                                      float strokePx, float alpha, NexusAvatarFrameStyle style) {
        s.strokePaint.setShader(s.getSweepShader(style.primaryColor, style.secondaryColor, cx, cy, style.gradientAngle));
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(strokePx);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy, ringR, s.strokePaint);
        s.strokePaint.setShader(null);
    }

    // 17. PHOENIX_WINGS (spread wings of three feather layers, a flame crest and a tail)
    private static void drawPhoenixWings(Canvas canvas, DrawScratch s, float cx, float cy,
                                         float radius, float strokePx, float alpha,
                                         NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx, alpha * 0.8f, style);
        float ringR = radius + strokePx * 0.08f;
        boolean detailed = baseRadiusDp >= 20f;
        int deep = ColorUtils.blendARGB(style.primaryColor, Color.BLACK, 0.22f);
        int light = ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.30f);

        for (int side = -1; side <= 1; side += 2) {
            int save = canvas.save();
            canvas.scale(side, 1f, cx, cy);
            // Drawn for the right side; the left one is its mirror image. The longest feathers point up.
            int primaries = detailed ? 8 : 5;
            for (int i = 0; i < primaries; i++) {
                float t = i / (float) (primaries - 1);
                float baseDeg = 44f - 66f * t;
                float tiltDeg = 12f - 84f * t;
                float len = radius * (0.24f + 0.40f * (float) Math.sin(Math.PI * (0.16f + 0.62f * t)));
                int color = ColorUtils.blendARGB(deep, style.primaryColor, t);
                drawVeinedLeaf(canvas, s, cx, cy, ringR * 0.98f, baseDeg, tiltDeg, len, radius * 0.085f,
                        color, ColorUtils.blendARGB(color, style.secondaryColor, 0.45f), alpha);
            }
            int coverts = detailed ? 6 : 4;
            for (int i = 0; i < coverts; i++) {
                float t = i / (float) (coverts - 1);
                float baseDeg = 38f - 60f * t;
                drawLeaf(canvas, s, cx, cy, ringR, baseDeg, 4f - 78f * t,
                        radius * (0.17f + 0.13f * t), radius * 0.066f,
                        ColorUtils.blendARGB(style.primaryColor, style.secondaryColor, 0.65f), alpha);
            }
            if (detailed) {
                for (int i = 0; i < 5; i++) {
                    float t = i / 4f;
                    float baseDeg = 32f - 52f * t;
                    drawLeaf(canvas, s, cx, cy, ringR, baseDeg, -4f - 72f * t,
                            radius * (0.10f + 0.07f * t), radius * 0.046f, light, alpha);
                }
                // Tail feathers with a bright eye at the end
                for (int i = 0; i < 2; i++) {
                    float baseDeg = 72f + i * 12f;
                    float len = radius * (0.22f + 0.06f * i);
                    drawVeinedLeaf(canvas, s, cx, cy, ringR, baseDeg, baseDeg - 6f + i * 4f, len, radius * 0.05f,
                            style.primaryColor, style.secondaryColor, alpha);
                }
            }
            canvas.restoreToCount(save);
        }

        drawSweepRing(canvas, s, cx, cy, ringR, strokePx * 0.85f, alpha, style);
        // Flame crest
        float flame = radius * (detailed ? 0.30f : 0.24f);
        drawLeaf(canvas, s, cx, cy, ringR, -103f, -118f, flame * 0.72f, radius * 0.055f, style.primaryColor, alpha);
        drawLeaf(canvas, s, cx, cy, ringR, -77f, -62f, flame * 0.72f, radius * 0.055f, style.primaryColor, alpha);
        drawLeaf(canvas, s, cx, cy, ringR, -90f, -90f, flame, radius * 0.075f, style.primaryColor, alpha);
        drawLeaf(canvas, s, cx, cy, ringR, -90f, -90f, flame * 0.62f, radius * 0.042f, light, alpha);
        if (detailed) {
            drawDiamondGem(canvas, s, cx, cy, ringR * 1.02f, 90f, Math.max(2.2f, radius * 0.10f), style.primaryColor, style.secondaryColor, alpha);
        }
    }

    // 18. BUTTERFLIES (a blooming vine with three butterflies around it)
    private static void drawButterflies(Canvas canvas, DrawScratch s, float cx, float cy,
                                        float radius, float strokePx, float alpha,
                                        NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.8f, alpha * 0.7f, style);
        boolean detailed = baseRadiusDp >= 20f;
        float shift = (style.gradientAngle - 60f) * 0.1f;
        float vineR = radius + strokePx * 0.35f;
        int leaf = ColorUtils.blendARGB(style.primaryColor, style.secondaryColor, 0.35f);
        int leafLight = ColorUtils.blendARGB(style.secondaryColor, Color.WHITE, 0.25f);

        int leaves = detailed ? 18 : 10;
        for (int i = 0; i < leaves; i++) {
            float deg = i * 360f / leaves + shift;
            float lean = (i & 1) == 0 ? 34f : 66f;
            float len = radius * (0.15f + 0.05f * ((i * 7) % 3));
            drawVeinedLeaf(canvas, s, cx, cy, vineR, deg, deg + lean, len, radius * 0.05f, leaf, leafLight, alpha);
        }
        // Two stems wound around each other
        s.strokePaint.setShader(null);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(Math.max(1f, strokePx * 0.45f));
        for (int stem = 0; stem < 2; stem++) {
            buildWavyRing(s, cx, cy, vineR, strokePx * 0.34f, detailed ? 11 : 7, stem * Math.PI);
            s.strokePaint.setColor(stem == 0 ? style.primaryColor : style.secondaryColor);
            s.strokePaint.setAlpha(toAlphaInt(alpha));
            canvas.drawPath(s.path, s.strokePaint);
        }

        drawFlower(canvas, s, cx, cy, vineR * 1.04f, 128f + shift, radius * 0.20f, style.secondaryColor, style.primaryColor, alpha);
        drawFlower(canvas, s, cx, cy, vineR * 1.03f, 101f + shift, radius * 0.14f, style.primaryColor, style.secondaryColor, alpha);
        drawFlower(canvas, s, cx, cy, vineR * 1.03f, 156f + shift, radius * 0.12f, style.primaryColor, style.secondaryColor, alpha);
        if (detailed) {
            drawFlower(canvas, s, cx, cy, vineR * 1.02f, -8f + shift, radius * 0.11f, style.secondaryColor, style.primaryColor, alpha);
        }

        drawButterfly(canvas, s, cx, cy, vineR * 1.10f, -47f + shift, 24f, radius * 0.34f,
                style.primaryColor, style.secondaryColor, alpha);
        drawButterfly(canvas, s, cx, cy, vineR * 1.12f, -142f + shift, -32f, radius * 0.20f,
                style.secondaryColor, style.primaryColor, alpha);
        if (detailed) {
            drawButterfly(canvas, s, cx, cy, vineR * 1.13f, 38f + shift, 58f, radius * 0.16f,
                    ColorUtils.blendARGB(style.primaryColor, style.secondaryColor, 0.5f), style.secondaryColor, alpha);
        }
    }

    /** Five-petal flower with a bright heart, turned to face away from the avatar. */
    private static void drawFlower(Canvas canvas, DrawScratch s, float cx, float cy, float orbitR, float deg,
                                   float size, int petal, int shade, float alpha) {
        double rad = Math.toRadians(deg);
        int save = canvas.save();
        canvas.translate(cx + (float) (Math.cos(rad) * orbitR), cy + (float) (Math.sin(rad) * orbitR));
        canvas.rotate(deg);
        int outer = ColorUtils.blendARGB(petal, Color.WHITE, 0.30f);
        int inner = ColorUtils.blendARGB(petal, shade, 0.60f);
        for (int layer = 0; layer < 2; layer++) {
            for (int i = 0; i < 5; i++) {
                float len = size * (layer == 0 ? 1f : 0.55f);
                drawLeaf(canvas, s, 0f, 0f, 0f, 0f, i * 72f, len, size * (layer == 0 ? 0.42f : 0.18f), layer == 0 ? outer : inner, alpha);
            }
        }
        s.fillPaint.setColor(ColorUtils.blendARGB(shade, Color.WHITE, 0.75f));
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(0f, 0f, size * 0.20f, s.fillPaint);
        canvas.restoreToCount(save);
    }

    private static void drawButterfly(Canvas canvas, DrawScratch s, float cx, float cy, float orbitR,
                                      float deg, float leanDeg, float size, int wing, int inner, float alpha) {
        double rad = Math.toRadians(deg);
        float bx = cx + (float) (Math.cos(rad) * orbitR);
        float by = cy + (float) (Math.sin(rad) * orbitR);
        int light = ColorUtils.blendARGB(inner, Color.WHITE, 0.45f);
        int dark = ColorUtils.blendARGB(wing, Color.BLACK, 0.55f);

        int save = canvas.save();
        canvas.translate(bx, by);
        canvas.rotate(leanDeg);
        s.fillPaint.setShader(null);
        for (int side = -1; side <= 1; side += 2) {
            // Lower wing first so that the upper one overlaps it
            s.path.rewind();
            s.path.moveTo(0f, 0f);
            s.path.cubicTo(side * size * 0.55f, size * 0.02f, side * size * 0.78f, size * 0.52f, side * size * 0.40f, size * 0.72f);
            s.path.cubicTo(side * size * 0.18f, size * 0.74f, side * size * 0.06f, size * 0.36f, 0f, size * 0.10f);
            s.path.close();
            s.fillPaint.setColor(ColorUtils.blendARGB(wing, inner, 0.45f));
            s.fillPaint.setAlpha(toAlphaInt(alpha));
            canvas.drawPath(s.path, s.fillPaint);

            s.path.rewind();
            s.path.moveTo(0f, -size * 0.06f);
            s.path.cubicTo(side * size * 0.22f, -size * 0.72f, side * size * 0.95f, -size * 0.86f, side * size * 0.98f, -size * 0.40f);
            s.path.cubicTo(side * size * 0.96f, -size * 0.02f, side * size * 0.42f, size * 0.18f, 0f, size * 0.08f);
            s.path.close();
            s.fillPaint.setColor(wing);
            s.fillPaint.setAlpha(toAlphaInt(alpha));
            canvas.drawPath(s.path, s.fillPaint);

            s.path.rewind();
            s.path.moveTo(side * size * 0.14f, -size * 0.06f);
            s.path.cubicTo(side * size * 0.34f, -size * 0.52f, side * size * 0.78f, -size * 0.62f, side * size * 0.78f, -size * 0.36f);
            s.path.cubicTo(side * size * 0.74f, -size * 0.10f, side * size * 0.40f, size * 0.04f, side * size * 0.14f, -size * 0.06f);
            s.path.close();
            s.fillPaint.setColor(light);
            s.fillPaint.setAlpha(toAlphaInt(alpha * 0.85f));
            canvas.drawPath(s.path, s.fillPaint);
        }

        s.strokePaint.setShader(null);
        s.strokePaint.setColor(dark);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(Math.max(1f, size * 0.12f));
        canvas.drawLine(0f, -size * 0.16f, 0f, size * 0.34f, s.strokePaint);
        s.strokePaint.setStrokeWidth(Math.max(0.6f, size * 0.045f));
        canvas.drawLine(0f, -size * 0.18f, -size * 0.18f, -size * 0.50f, s.strokePaint);
        canvas.drawLine(0f, -size * 0.18f, size * 0.18f, -size * 0.50f, s.strokePaint);
        canvas.restoreToCount(save);
    }

    // 19. AURORA_WAVES (curtains of light above, a winter forest along the bottom)
    private static void drawAuroraWaves(Canvas canvas, DrawScratch s, float cx, float cy,
                                        float radius, float strokePx, float alpha,
                                        NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx, alpha * 0.8f, style);
        boolean detailed = baseRadiusDp >= 20f;
        float ringR = radius + strokePx * 0.08f;
        double phase = Math.toRadians(style.gradientAngle);

        // Two folded curtains, brightest at the ring and melting away outwards
        s.fillPaint.setColor(Color.WHITE);
        for (int curtain = 0; curtain < 2; curtain++) {
            int from = curtain == 0 ? style.secondaryColor : style.primaryColor;
            int to = curtain == 0 ? style.primaryColor : style.secondaryColor;
            float reach = radius * (curtain == 0 ? 0.50f : 0.36f);
            buildCurtain(s, cx, cy, ringR, reach, phase + curtain * 2.4, detailed ? 60 : 30);
            s.fillPaint.setShader(s.getCurtainShader(curtain, from, to, cx, cy, ringR, reach));
            s.fillPaint.setAlpha(toAlphaInt(alpha * (curtain == 0 ? 0.75f : 0.90f)));
            canvas.drawPath(s.path, s.fillPaint);
        }
        s.fillPaint.setShader(null);
        if (detailed) {
            // Folds of the light
            s.strokePaint.setShader(null);
            s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
            s.strokePaint.setStrokeWidth(Math.max(0.8f, radius * 0.018f));
            s.strokePaint.setColor(ColorUtils.blendARGB(style.primaryColor, Color.WHITE, 0.45f));
            for (int i = 1; i < 26; i++) {
                float t = i / 26f;
                float deg = CURTAIN_START + CURTAIN_SWEEP * t;
                float len = curtainHeight(t, phase + 2.4) * radius * 0.36f;
                float cos = (float) Math.cos(Math.toRadians(deg));
                float sin = (float) Math.sin(Math.toRadians(deg));
                s.strokePaint.setAlpha(toAlphaInt(alpha * (0.14f + 0.22f * ((i * 5) % 4) / 3f)));
                canvas.drawLine(cx + cos * ringR, cy + sin * ringR,
                        cx + cos * (ringR + len * 0.85f), cy + sin * (ringR + len * 0.85f), s.strokePaint);
            }
        }

        // Snowy hills and firs inside the lower rim
        int save = canvas.save();
        s.path.rewind();
        s.path.addCircle(cx, cy, ringR, Path.Direction.CW);
        canvas.clipPath(s.path);
        int far = ColorUtils.blendARGB(style.secondaryColor, Color.BLACK, 0.30f);
        int near = ColorUtils.blendARGB(style.primaryColor, Color.BLACK, 0.62f);
        drawHill(canvas, s, cx, cy, radius, 0.72f, -0.30f, far, alpha * 0.85f);
        if (detailed) {
            float[] firs = {-0.62f, -0.47f, -0.29f, 0.24f, 0.41f, 0.57f};
            float[] heights = {0.27f, 0.36f, 0.22f, 0.24f, 0.38f, 0.28f};
            for (int i = 0; i < firs.length; i++) {
                float x = cx + radius * firs[i];
                float base = cy + radius * (0.95f - firs[i] * firs[i] * 0.42f);
                drawFir(canvas, s, x, base, radius * heights[i], near, alpha);
            }
        }
        drawHill(canvas, s, cx, cy, radius, 0.84f, 0.25f, near, alpha);
        canvas.restoreToCount(save);

        drawSweepRing(canvas, s, cx, cy, ringR, strokePx * 0.75f, alpha, style);
        if (detailed) {
            float starR = Math.max(2f, radius * 0.085f);
            for (int i = 0; i < 3; i++) {
                float deg = -128f + i * 41f;
                float orbitR = ringR * (1.30f + 0.06f * (i & 1));
                float x = cx + (float) (Math.cos(Math.toRadians(deg)) * orbitR);
                float y = cy + (float) (Math.sin(Math.toRadians(deg)) * orbitR);
                drawFourPointStar(canvas, s, x, y, starR * (1.25f - i * 0.2f), style.secondaryColor, alpha);
                drawFourPointStar(canvas, s, x, y, starR * (0.80f - i * 0.12f), Color.WHITE, alpha);
            }
        }
    }

    private static final float CURTAIN_START = -204f;
    private static final float CURTAIN_SWEEP = 228f;

    /** Height of the light from 0 to 1 along the arc; both ends sink to the ring. */
    private static float curtainHeight(float t, double phase) {
        double wave = Math.sin(t * 11.0 + phase) * 0.55 + Math.sin(t * 25.0 + phase * 1.7) * 0.45;
        return (float) ((0.56 + 0.44 * wave) * Math.pow(Math.sin(Math.PI * t), 0.6));
    }

    private static void buildCurtain(DrawScratch s, float cx, float cy, float ringR, float reach, double phase, int points) {
        s.path.rewind();
        s.rect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
        s.path.arcTo(s.rect, CURTAIN_START + CURTAIN_SWEEP, -CURTAIN_SWEEP, true);
        float prevX = 0f;
        float prevY = 0f;
        for (int i = 0; i <= points; i++) {
            float t = i / (float) points;
            double a = Math.toRadians(CURTAIN_START + CURTAIN_SWEEP * t);
            float r = ringR + reach * curtainHeight(t, phase);
            float px = cx + (float) Math.cos(a) * r;
            float py = cy + (float) Math.sin(a) * r;
            if (i == 0) {
                s.path.lineTo(px, py);
            } else {
                s.path.quadTo(prevX, prevY, (prevX + px) * 0.5f, (prevY + py) * 0.5f);
            }
            prevX = px;
            prevY = py;
        }
        s.path.close();
    }

    private static void drawHill(Canvas canvas, DrawScratch s, float cx, float cy, float radius,
                                 float top, float lean, int color, float alpha) {
        s.path.rewind();
        s.path.moveTo(cx - radius, cy + radius * (top + 0.10f + lean * 0.2f));
        s.path.cubicTo(cx - radius * 0.45f, cy + radius * (top - 0.10f + lean * 0.2f),
                cx + radius * 0.30f, cy + radius * (top + 0.16f), cx + radius, cy + radius * (top - lean * 0.2f));
        s.path.lineTo(cx + radius, cy + radius * 1.1f);
        s.path.lineTo(cx - radius, cy + radius * 1.1f);
        s.path.close();
        s.fillPaint.setShader(null);
        s.fillPaint.setColor(color);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.fillPaint);
    }

    private static void drawFir(Canvas canvas, DrawScratch s, float x, float base, float height, int color, float alpha) {
        s.path.rewind();
        for (int tier = 0; tier < 3; tier++) {
            float top = base - height * (1f - tier * 0.24f);
            float bottom = base - height * (0.52f - tier * 0.24f);
            float half = height * (0.15f + tier * 0.07f);
            s.path.moveTo(x, top);
            s.path.lineTo(x + half, bottom);
            s.path.lineTo(x - half, bottom);
            s.path.close();
        }
        s.fillPaint.setShader(null);
        s.fillPaint.setColor(color);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.fillPaint);
    }

    /** Smooth closed curve whose radius swings {@code waves} times around the circle. */
    private static void buildWavyRing(DrawScratch s, float cx, float cy, float r, float amplitude, int waves, double phase) {
        int points = waves * 8;
        float prevX = 0f;
        float prevY = 0f;
        s.path.rewind();
        for (int i = -1; i <= points; i++) {
            double a = 2.0 * Math.PI * i / points;
            double pr = r + amplitude * Math.sin(a * waves + phase);
            float px = cx + (float) (Math.cos(a) * pr);
            float py = cy + (float) (Math.sin(a) * pr);
            if (i == 0) {
                s.path.moveTo((prevX + px) * 0.5f, (prevY + py) * 0.5f);
            } else if (i > 0) {
                s.path.quadTo(prevX, prevY, (prevX + px) * 0.5f, (prevY + py) * 0.5f);
            }
            prevX = px;
            prevY = py;
        }
        s.path.close();
    }

    // 20. LAUREL_WREATH (two branches with berries, open at the top and tied with a ribbon below)
    private static void drawLaurelWreath(Canvas canvas, DrawScratch s, float cx, float cy,
                                         float radius, float strokePx, float alpha,
                                         NexusAvatarFrameStyle style, float baseRadiusDp) {
        drawSoftGlowRings(canvas, s, cx, cy, radius, strokePx * 0.7f, alpha * 0.55f, style);
        boolean detailed = baseRadiusDp >= 20f;
        float branchR = radius * 1.10f;
        int deep = ColorUtils.blendARGB(style.primaryColor, Color.BLACK, 0.28f);
        int bright = ColorUtils.blendARGB(style.primaryColor, style.secondaryColor, 0.55f);

        s.strokePaint.setShader(null);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setColor(style.primaryColor);
        s.strokePaint.setAlpha(toAlphaInt(alpha));
        s.strokePaint.setStrokeWidth(Math.max(0.9f, strokePx * 0.32f));
        canvas.drawCircle(cx, cy, radius + strokePx * 0.12f, s.strokePaint);

        int pairs = detailed ? 9 : 6;
        for (int side = -1; side <= 1; side += 2) {
            int save = canvas.save();
            canvas.scale(side, 1f, cx, cy);
            s.rect.set(cx - branchR, cy - branchR, cx + branchR, cy + branchR);
            s.strokePaint.setColor(deep);
            s.strokePaint.setAlpha(toAlphaInt(alpha));
            s.strokePaint.setStrokeWidth(Math.max(1f, strokePx * 0.42f));
            canvas.drawArc(s.rect, -56f, 138f, false, s.strokePaint);
            for (int i = 0; i < pairs; i++) {
                float t = i / (float) (pairs - 1);
                float baseDeg = 76f - 124f * t;
                float len = radius * (0.34f - 0.11f * t);
                float half = radius * (0.078f - 0.020f * t);
                drawVeinedLeaf(canvas, s, cx, cy, branchR, baseDeg, baseDeg - 122f, len * 0.70f, half * 0.9f, deep, style.primaryColor, alpha);
                drawVeinedLeaf(canvas, s, cx, cy, branchR, baseDeg, baseDeg - 52f, len, half, style.primaryColor, bright, alpha);
                if (detailed && (i % 3) == 1) {
                    s.fillPaint.setShader(null);
                    s.fillPaint.setColor(style.secondaryColor);
                    s.fillPaint.setAlpha(toAlphaInt(alpha));
                    drawPolarDot(canvas, s.fillPaint, cx, cy, branchR * 1.02f, baseDeg - 5f, radius * 0.045f);
                }
            }
            drawVeinedLeaf(canvas, s, cx, cy, branchR, -52f, -128f, radius * 0.22f, radius * 0.055f, style.primaryColor, bright, alpha);

            // Half of the ribbon: a loop and a loose end
            float knotY = cy + branchR;
            float loop = radius * (detailed ? 0.24f : 0.20f);
            s.path.rewind();
            s.path.moveTo(cx, knotY);
            s.path.lineTo(cx + loop * 0.85f, knotY + loop * 0.95f);
            s.path.lineTo(cx + loop * 0.50f, knotY + loop * 0.88f);
            s.path.lineTo(cx + loop * 0.34f, knotY + loop * 1.22f);
            s.path.close();
            s.fillPaint.setShader(null);
            s.fillPaint.setColor(deep);
            s.fillPaint.setAlpha(toAlphaInt(alpha));
            canvas.drawPath(s.path, s.fillPaint);
            s.path.rewind();
            s.path.moveTo(cx, knotY);
            s.path.cubicTo(cx + loop * 0.4f, knotY - loop * 0.75f, cx + loop * 1.35f, knotY - loop * 0.55f, cx + loop * 1.15f, knotY + loop * 0.10f);
            s.path.cubicTo(cx + loop * 0.95f, knotY + loop * 0.50f, cx + loop * 0.4f, knotY + loop * 0.35f, cx, knotY);
            s.path.close();
            s.fillPaint.setColor(bright);
            s.fillPaint.setAlpha(toAlphaInt(alpha));
            canvas.drawPath(s.path, s.fillPaint);
            canvas.restoreToCount(save);
        }
        s.fillPaint.setShader(null);
        s.fillPaint.setColor(style.secondaryColor);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawCircle(cx, cy + branchR, radius * 0.075f, s.fillPaint);
        // The star between the ends of the branches
        float starR = Math.max(2.4f, radius * 0.17f);
        drawFourPointStar(canvas, s, cx, cy - radius * 1.13f, starR, style.primaryColor, alpha);
        drawFourPointStar(canvas, s, cx, cy - radius * 1.13f, starR * 0.60f, style.secondaryColor, alpha);
    }

    /** The same leaf with one lit half, which reads as a fold along the middle vein. */
    private static void drawVeinedLeaf(Canvas canvas, DrawScratch s, float cx, float cy, float baseR,
                                       float baseDeg, float tiltDeg, float len, float halfWidth,
                                       int color, int litColor, float alpha) {
        drawLeaf(canvas, s, cx, cy, baseR, baseDeg, tiltDeg, len, halfWidth, color, alpha);
        double base = Math.toRadians(baseDeg);
        double tilt = Math.toRadians(tiltDeg);
        float dx = (float) Math.cos(tilt);
        float dy = (float) Math.sin(tilt);
        float x = cx + (float) (Math.cos(base) * baseR);
        float y = cy + (float) (Math.sin(base) * baseR);
        s.path.rewind();
        s.path.moveTo(x, y);
        s.path.quadTo(x + dx * len * 0.42f + dy * halfWidth * 2f, y + dy * len * 0.42f - dx * halfWidth * 2f, x + dx * len, y + dy * len);
        s.path.close();
        s.fillPaint.setColor(litColor);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.fillPaint);
    }

    /** Pointed leaf or feather that starts on the ring at {@code baseDeg} and points towards {@code tiltDeg}. */
    private static void drawLeaf(Canvas canvas, DrawScratch s, float cx, float cy, float baseR,
                                 float baseDeg, float tiltDeg, float len, float halfWidth, int color, float alpha) {
        double base = Math.toRadians(baseDeg);
        double tilt = Math.toRadians(tiltDeg);
        float dx = (float) Math.cos(tilt);
        float dy = (float) Math.sin(tilt);
        float x = cx + (float) (Math.cos(base) * baseR);
        float y = cy + (float) (Math.sin(base) * baseR);
        float midX = x + dx * len * 0.42f;
        float midY = y + dy * len * 0.42f;
        s.path.rewind();
        s.path.moveTo(x, y);
        s.path.quadTo(midX - dy * halfWidth * 2f, midY + dx * halfWidth * 2f, x + dx * len, y + dy * len);
        s.path.quadTo(midX + dy * halfWidth * 2f, midY - dx * halfWidth * 2f, x, y);
        s.path.close();
        s.fillPaint.setShader(null);
        s.fillPaint.setColor(color);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.fillPaint);
    }

    private static void drawFourPointStar(Canvas canvas, DrawScratch s, float cx, float cy,
                                          float r, int color, float alpha) {
        float inner = r * 0.28f;
        s.path.rewind();
        s.path.moveTo(cx, cy - r);
        s.path.quadTo(cx + inner, cy - inner, cx + r, cy);
        s.path.quadTo(cx + inner, cy + inner, cx, cy + r);
        s.path.quadTo(cx - inner, cy + inner, cx - r, cy);
        s.path.quadTo(cx - inner, cy - inner, cx, cy - r);
        s.path.close();
        s.fillPaint.setShader(null);
        s.fillPaint.setColor(color);
        s.fillPaint.setAlpha(toAlphaInt(alpha));
        canvas.drawPath(s.path, s.fillPaint);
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

        final RadialGradient[] cachedCurtains = new RadialGradient[2];
        final int[] curtainColors = new int[4];
        final float[] curtainReach = new float[2];

        /** From {@code from} at the ring to transparent {@code to} at the top of the curtain. */
        Shader getCurtainShader(int index, int from, int to, float cx, float cy, float ringR, float reach) {
            float start = ringR / (ringR + reach);
            if (cachedCurtains[index] == null || curtainColors[index * 2] != from || curtainColors[index * 2 + 1] != to
                    || Math.abs(curtainReach[index] - start) > 0.001f) {
                curtainColors[index * 2] = from;
                curtainColors[index * 2 + 1] = to;
                curtainReach[index] = start;
                cachedCurtains[index] = new RadialGradient(0f, 0f, 1f,
                        new int[]{from, from, ColorUtils.setAlphaComponent(to, 0x90), ColorUtils.setAlphaComponent(to, 0)},
                        new float[]{0f, start, start + (1f - start) * 0.5f, 1f}, Shader.TileMode.CLAMP);
            }
            shaderMatrix.setScale(ringR + reach, ringR + reach);
            shaderMatrix.postTranslate(cx, cy);
            cachedCurtains[index].setLocalMatrix(shaderMatrix);
            return cachedCurtains[index];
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
