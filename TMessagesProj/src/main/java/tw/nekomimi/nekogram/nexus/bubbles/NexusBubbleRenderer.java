package tw.nekomimi.nekogram.nexus.bubbles;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * High-performance 120fps renderer for Nexus Bubble Studio.
 * Uses unified sculpted silhouettes (consistent across every message in a burst),
 * strictly inset borders, bounded glow/shadow, and color-harmonized surface finishes
 * clipped inside the bubble contour and kept clear of the text safe zone.
 * Zero per-frame Paint/Path/Shader allocations; uses an LruCache for custom PNG/WebP bitmaps
 * strictly bounded to <= 512x512 px.
 */
public final class NexusBubbleRenderer {

    private static final int BITMAP_CACHE_BYTES = 6 * 1024 * 1024; // 6 MB
    private static final int MAX_MISSING_ASSETS = 128;

    private static final Object CACHE_LOCK = new Object();
    private static final LruCache<String, Bitmap> BITMAP_CACHE = new LruCache<String, Bitmap>(BITMAP_CACHE_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value == null ? 0 : value.getByteCount();
        }
    };
    private static final LinkedHashSet<String> MISSING_ASSETS = new LinkedHashSet<>();
    private static final Set<String> IN_FLIGHT_LOADS = new HashSet<>();
    private static int cacheGeneration = 0;
    private static final AtomicBoolean NOTIFY_PENDING = new AtomicBoolean(false);

    private static final ThreadLocal<RenderScratch> SCRATCH = new ThreadLocal<RenderScratch>() {
        @Override
        protected RenderScratch initialValue() {
            return new RenderScratch();
        }
    };

    private static final ThreadLocal<Matrix> MIRROR = new ThreadLocal<Matrix>() {
        @Override
        protected Matrix initialValue() {
            return new Matrix();
        }
    };

    private static final class RenderScratch {
        final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint effectPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        final Paint decorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint decorStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        final Path bubblePath = new Path();
        final Path strokePath = new Path();
        final Path decorPath = new Path();
        final RectF bodyRect = new RectF();
        final RectF strokeRect = new RectF();
        final RectF tempRectF = new RectF();
        final Rect srcRect = new Rect();
        final Rect dstRect = new Rect();
        final Matrix shaderMatrix = new Matrix();
        final float[] cornerRadii = new float[8];
        final int[] nineSliceSrcX = new int[4];
        final int[] nineSliceSrcY = new int[4];
        final int[] nineSliceDstX = new int[4];
        final int[] nineSliceDstY = new int[4];

        int lastGradColor1;
        int lastGradColor2;
        LinearGradient cachedUnitGradient;

        int lastGlassColor1;
        int lastGlassColor2;
        LinearGradient cachedGlassGradient;

        int lastSheenTopColor;
        LinearGradient cachedSheenGradient;

        int lastEmberColor;
        LinearGradient cachedEmberGradient;

        int lastIridescentAccent;
        LinearGradient cachedIridescentGradient;

        RenderScratch() {
            fillPaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            effectPaint.setStyle(Paint.Style.FILL);
            decorPaint.setStyle(Paint.Style.FILL);
            decorStrokePaint.setStyle(Paint.Style.STROKE);
            decorStrokePaint.setStrokeJoin(Paint.Join.ROUND);
            decorStrokePaint.setStrokeCap(Paint.Cap.ROUND);
        }

        LinearGradient getUnitGradient(int c1, int c2) {
            if (cachedUnitGradient == null || lastGradColor1 != c1 || lastGradColor2 != c2) {
                lastGradColor1 = c1;
                lastGradColor2 = c2;
                cachedUnitGradient = new LinearGradient(0f, 0f, 1f, 0f, c1, c2, Shader.TileMode.CLAMP);
            }
            return cachedUnitGradient;
        }

        LinearGradient getGlassGradient(int c1, int c2) {
            if (cachedGlassGradient == null || lastGlassColor1 != c1 || lastGlassColor2 != c2) {
                lastGlassColor1 = c1;
                lastGlassColor2 = c2;
                cachedGlassGradient = new LinearGradient(0f, 0f, 0f, 1f, c1, c2, Shader.TileMode.CLAMP);
            }
            return cachedGlassGradient;
        }

        LinearGradient getEmberGradient(int color) {
            if (cachedEmberGradient == null || lastEmberColor != color) {
                lastEmberColor = color;
                cachedEmberGradient = new LinearGradient(0f, 0f, 0f, 1f,
                        ColorUtils.setAlphaComponent(color, 0), color, Shader.TileMode.CLAMP);
            }
            return cachedEmberGradient;
        }

        LinearGradient getIridescentGradient(int accent) {
            if (cachedIridescentGradient == null || lastIridescentAccent != accent) {
                lastIridescentAccent = accent;
                float[] hsl = new float[3];
                ColorUtils.colorToHSL(accent, hsl);
                hsl[1] = Math.max(0.75f, hsl[1]);
                hsl[2] = 0.72f;
                float hue = hsl[0];
                int[] colors = new int[7];
                for (int i = 0; i < colors.length; i++) {
                    hsl[0] = (hue + i * 60f) % 360f;
                    colors[i] = ColorUtils.HSLToColor(hsl);
                }
                cachedIridescentGradient = new LinearGradient(0f, 0f, 1f, 0f, colors, null, Shader.TileMode.REPEAT);
            }
            return cachedIridescentGradient;
        }

        LinearGradient getSheenGradient(int topColor) {
            if (cachedSheenGradient == null || lastSheenTopColor != topColor) {
                lastSheenTopColor = topColor;
                cachedSheenGradient = new LinearGradient(0f, 0f, 0f, 1f, topColor, 0x00FFFFFF, Shader.TileMode.CLAMP);
            }
            return cachedSheenGradient;
        }
    }

    private NexusBubbleRenderer() {
    }

    public static void clearBitmapCache() {
        synchronized (CACHE_LOCK) {
            cacheGeneration++;
            BITMAP_CACHE.evictAll();
            MISSING_ASSETS.clear();
            IN_FLIGHT_LOADS.clear();
        }
    }

    public static void clearMissingAssets() {
        synchronized (CACHE_LOCK) {
            MISSING_ASSETS.clear();
        }
    }

    /**
     * Populates {@code outPath} with the exact contour used by {@link #drawBubble},
     * allowing quote highlights and overlays to clip identically to the custom bubble shape.
     */
    public static void buildBubblePathForBounds(
            @NonNull Path outPath,
            @NonNull Rect bounds,
            boolean isOut,
            boolean isMedia,
            boolean isTopNear,
            boolean isBottomNear,
            boolean botButtonsBottom,
            @NonNull NexusBubbleStyle style
    ) {
        outPath.rewind();
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            return;
        }
        RenderScratch s = SCRATCH.get();
        if (s == null) {
            return;
        }
        float density = Math.max(1f, AndroidUtilities.density);
        if (!computeBodyRect(s.bodyRect, bounds, isOut, isMedia, density)) {
            return;
        }
        buildBubblePath(outPath, s.bodyRect, s.cornerRadii, style, isOut, isBottomNear, botButtonsBottom, density, 0f,
                tailRoom(isMedia, isBottomNear, botButtonsBottom, density));
    }

    /** Only the last bubble of a burst has a tail, the same as in stock Telegram. */
    private static float tailRoom(boolean isMedia, boolean isBottomNear, boolean botButtonsBottom, float density) {
        return isMedia || isBottomNear || botButtonsBottom ? 0f : 5.2f * density;
    }

    private static boolean computeBodyRect(
            @NonNull RectF outBody,
            @NonNull Rect bounds,
            boolean isOut,
            boolean isMedia,
            float density
    ) {
        float pad = 2f * density;
        float tailInset = isMedia ? pad : 8f * density;
        float left = bounds.left + (isOut ? pad : tailInset);
        float right = bounds.right - (isOut ? tailInset : pad);
        float top = bounds.top + pad;
        float bottom = bounds.bottom - pad;
        if (right <= left + 2f || bottom <= top + 2f) {
            return false;
        }
        outBody.set(left, top, right, bottom);
        return true;
    }

    /**
     * Renders a styled message bubble directly into {@code canvas}.
     * Callers using {@code themeGradientShader} must already have configured its local matrix.
     */
    public static void drawBubble(
            @NonNull Canvas canvas,
            @NonNull Rect bounds,
            boolean isOut,
            boolean isMedia,
            boolean isTopNear,
            boolean isBottomNear,
            boolean botButtonsBottom,
            boolean isSelected,
            int drawableAlpha,
            int fallbackThemeColor,
            @Nullable Paint themePaint,
            @Nullable Shader themeGradientShader,
            @Nullable Matrix themeMatrix,
            int themeTopY,
            @NonNull NexusBubbleStyle style
    ) {
        if (bounds.width() <= 0 || bounds.height() <= 0 || drawableAlpha <= 0) {
            return;
        }
        RenderScratch s = SCRATCH.get();
        if (s == null) {
            return;
        }

        float density = Math.max(1f, AndroidUtilities.density);
        if (!computeBodyRect(s.bodyRect, bounds, isOut, isMedia, density)) {
            return;
        }

        float opacityFactor = (drawableAlpha / 255f) * (style.opacityPercent / 100f);
        int effectiveAlpha = Math.max(0, Math.min(255, Math.round(opacityFactor * 255f)));

        buildBubblePath(s.bubblePath, s.bodyRect, s.cornerRadii, style, isOut, isBottomNear, botButtonsBottom, density, 0f,
                tailRoom(isMedia, isBottomNear, botButtonsBottom, density));

        boolean suppressOuterEffects = isSelected && drawableAlpha < 255;

        // 1. Subtle drop shadow strictly inside bounds (body.bottom + 1.0dp <= bounds.bottom - 1.0dp)
        if (!suppressOuterEffects && style.shadowEnabled && effectiveAlpha > 20) {
            int shadowAlpha = Math.round(22 * (drawableAlpha / 255f));
            s.effectPaint.setStyle(Paint.Style.FILL);
            s.effectPaint.setShader(null);
            s.effectPaint.setColor(ColorUtils.setAlphaComponent(0xFF000000, shadowAlpha));
            canvas.save();
            canvas.translate(0f, 1.0f * density);
            canvas.drawPath(s.bubblePath, s.effectPaint);
            canvas.restore();
        }

        // 2. Bounded soft glow (extends <= 1.4dp outside bodyRect, staying within 2dp vertical padding)
        if (!suppressOuterEffects && style.glowEnabled && drawableAlpha > 20) {
            s.effectPaint.setShader(null);
            s.effectPaint.setStyle(Paint.Style.STROKE);
            s.effectPaint.setStrokeJoin(Paint.Join.ROUND);
            s.effectPaint.setStrokeCap(Paint.Cap.ROUND);
            int baseGlow = style.glowColor;
            float aScale = drawableAlpha / 255f;

            s.effectPaint.setColor(ColorUtils.setAlphaComponent(baseGlow, Math.round(24 * aScale)));
            s.effectPaint.setStrokeWidth(2.8f * density);
            canvas.drawPath(s.bubblePath, s.effectPaint);

            s.effectPaint.setColor(ColorUtils.setAlphaComponent(baseGlow, Math.round(48 * aScale)));
            s.effectPaint.setStrokeWidth(1.4f * density);
            canvas.drawPath(s.bubblePath, s.effectPaint);
            s.effectPaint.setStyle(Paint.Style.FILL);
        }

        // 3. Main bubble fill
        drawBubbleFill(canvas, s, style, fallbackThemeColor, themePaint, themeGradientShader, effectiveAlpha, drawableAlpha, density);

        int resolvedAccent = style.resolveAccentColor(fallbackThemeColor);

        // 3b. Color-harmonized inner ear details for sculpted ear silhouettes (every message in a burst)
        if (style.tailMode == NexusBubbleStyle.TAIL_CAT_EARS || style.tailMode == NexusBubbleStyle.TAIL_BEAR_EARS) {
            drawInnerEarAccents(canvas, s, style, resolvedAccent, drawableAlpha, density);
        }

        // 4. Side accent stripe (clipped strictly inside bubble)
        if (style.accentStripeEnabled) {
            int save = canvas.save();
            canvas.clipPath(s.bubblePath);
            boolean isTicket = style.tailMode == NexusBubbleStyle.TAIL_TICKET;
            float stripeW = (isTicket ? 2.4f : 3.0f) * density;
            float inset = (isTicket ? 4.6f : 2.5f) * density;
            if (isOut) {
                s.tempRectF.set(s.bodyRect.right - stripeW - inset, s.bodyRect.top + inset * 2f, s.bodyRect.right - inset, s.bodyRect.bottom - inset * 2f);
            } else {
                s.tempRectF.set(s.bodyRect.left + inset, s.bodyRect.top + inset * 2f, s.bodyRect.left + inset + stripeW, s.bodyRect.bottom - inset * 2f);
            }
            if (s.tempRectF.height() > 2f) {
                s.decorPaint.setShader(null);
                s.decorPaint.setColor(applyAlpha(style.accentStripeColor, drawableAlpha));
                canvas.drawRoundRect(s.tempRectF, stripeW * 0.5f, stripeW * 0.5f, s.decorPaint);
            }
            canvas.restoreToCount(save);
        }

        // 5. Custom 9-slice frame (clipped cleanly to bubble contour)
        if (style.customFramePath != null) {
            Bitmap frameBmp = getCachedBitmap(style.customFramePath);
            if (frameBmp != null) {
                int save = canvas.save();
                canvas.clipPath(s.bubblePath);
                s.bitmapPaint.setAlpha(drawableAlpha);
                drawNineSlice(canvas, frameBmp, s.bodyRect, style.frameInsetPercent, s);
                canvas.restoreToCount(save);
            }
        }

        // 6. Strictly INSET border stroke (outer edge sits flush with bodyRect)
        if (style.strokeWidthDp > 0.01f && style.hasFreeformOutline()) {
            // Clipping a stroke of double width follows every curve and tip exactly.
            int save = canvas.save();
            canvas.clipPath(s.bubblePath);
            s.strokePaint.setShader(null);
            s.strokePaint.setStrokeWidth(style.strokeWidthDp * density * 2f);
            s.strokePaint.setColor(applyAlpha(style.strokeColor, drawableAlpha));
            canvas.drawPath(s.bubblePath, s.strokePaint);
            canvas.restoreToCount(save);
        } else if (style.strokeWidthDp > 0.01f) {
            float strokePx = style.strokeWidthDp * density;
            float half = strokePx * 0.5f;
            s.strokeRect.set(
                    s.bodyRect.left + half,
                    s.bodyRect.top + half,
                    s.bodyRect.right - half,
                    s.bodyRect.bottom - half
            );
            if (s.strokeRect.width() > 1f && s.strokeRect.height() > 1f) {
                buildBubblePath(s.strokePath, s.strokeRect, s.cornerRadii, style, isOut, isBottomNear, botButtonsBottom, density, half, 0f);
                s.strokePaint.setShader(null);
                s.strokePaint.setStrokeWidth(strokePx);
                s.strokePaint.setColor(applyAlpha(style.strokeColor, drawableAlpha));
                canvas.drawPath(s.strokePath, s.strokePaint);
            }
        }

        // 7. Custom hand-drawn doodle layer (clipped cleanly to bubble contour)
        if (style.customDoodlePath != null) {
            Bitmap doodleBmp = getCachedBitmap(style.customDoodlePath);
            if (doodleBmp != null) {
                int save = canvas.save();
                canvas.clipPath(s.bubblePath);
                s.bitmapPaint.setAlpha(drawableAlpha);
                s.srcRect.set(0, 0, doodleBmp.getWidth(), doodleBmp.getHeight());
                s.dstRect.set(
                        Math.round(s.bodyRect.left),
                        Math.round(s.bodyRect.top),
                        Math.round(s.bodyRect.right),
                        Math.round(s.bodyRect.bottom)
                );
                canvas.drawBitmap(doodleBmp, s.srcRect, s.dstRect, s.bitmapPaint);
                canvas.restoreToCount(save);
            }
        }

        // 8. Color-harmonized surface finishes (rendered consistently on every message, clipped inside contour)
        if (style.ornamentType != NexusBubbleStyle.ORNAMENT_NONE) {
            drawSurfaceFinish(canvas, s, style, resolvedAccent, isOut, isBottomNear, botButtonsBottom, drawableAlpha, density);
        }

        // 9. Custom sticker on corner/edge (clamped strictly inside bounds vertically)
        boolean allowStickerOverflow = !isTopNear;
        if (style.customStickerPath != null) {
            Bitmap stickerBmp = getCachedBitmap(style.customStickerPath);
            if (stickerBmp != null) {
                drawCustomSticker(canvas, s, bounds, stickerBmp, style, allowStickerOverflow, drawableAlpha, density);
            }
        }

        // 10. Selected message highlight
        if (isSelected) {
            s.effectPaint.setShader(null);
            s.effectPaint.setStyle(Paint.Style.FILL);
            s.effectPaint.setColor(ColorUtils.setAlphaComponent(0xFF3B82F6, Math.round(52 * (drawableAlpha / 255f))));
            canvas.drawPath(s.bubblePath, s.effectPaint);
        }
    }

    /**
     * Renders the active Nexus bubble fill and a strictly inner-clipped adaptive border directly
     * on Telegram's stock rounded media-caption path so attached photos stay flush with zero
     * sculpted ears or protruding corners.
     */
    public static void drawMediaBubbleOnPath(
            @NonNull Canvas canvas,
            @NonNull Path stockPath,
            @NonNull Rect bounds,
            boolean isSelected,
            int drawableAlpha,
            int fallbackThemeColor,
            @Nullable Paint themePaint,
            @Nullable Shader themeGradientShader,
            @NonNull NexusBubbleStyle style
    ) {
        if (bounds.width() <= 0 || bounds.height() <= 0 || drawableAlpha <= 0) {
            return;
        }
        RenderScratch s = SCRATCH.get();
        if (s == null) {
            return;
        }
        float density = Math.max(1f, AndroidUtilities.density);
        float pad = 2f * density;
        float left = bounds.left + pad;
        float right = bounds.right - pad;
        float top = bounds.top + pad;
        float bottom = bounds.bottom - pad;
        if (right <= left + 2f || bottom <= top + 2f) {
            s.bodyRect.set(bounds.left, bounds.top, bounds.right, bounds.bottom);
        } else {
            s.bodyRect.set(left, top, right, bottom);
        }

        s.bubblePath.set(stockPath);

        float opacityFactor = (drawableAlpha / 255f) * (style.opacityPercent / 100f);
        int effectiveAlpha = Math.max(0, Math.min(255, Math.round(opacityFactor * 255f)));

        // Main fill matching the selected bubble style
        drawBubbleFill(canvas, s, style, fallbackThemeColor, themePaint, themeGradientShader, effectiveAlpha, drawableAlpha, density);

        // Strictly inner-clipped adaptive border along the exact stock path (zero overflow)
        float borderPx = Math.max(1.2f, Math.min(2.4f, style.strokeWidthDp > 0.1f ? style.strokeWidthDp : 1.4f)) * density;
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);
        configureAdaptiveMediaBorderPaint(s, style, fallbackThemeColor, drawableAlpha, borderPx * 2f);
        canvas.drawPath(s.bubblePath, s.strokePaint);

        if (isSelected) {
            s.effectPaint.setShader(null);
            s.effectPaint.setStyle(Paint.Style.FILL);
            s.effectPaint.setColor(ColorUtils.setAlphaComponent(0xFF3B82F6, Math.round(52 * (drawableAlpha / 255f))));
            canvas.drawPath(s.bubblePath, s.effectPaint);
        }
        canvas.restoreToCount(save);
    }

    /**
     * Draws a strictly inner-clipped adaptive border matching the active Nexus bubble style
     * around a photo/video/GIF or album tile using its exact per-corner round radii.
     */
    public static void drawMediaAdaptiveBorder(
            @NonNull Canvas canvas,
            float left,
            float top,
            float right,
            float bottom,
            @Nullable int[] roundRadii,
            int drawableAlpha,
            int fallbackThemeColor,
            boolean insideCaptionBubble,
            @NonNull NexusBubbleStyle style
    ) {
        float w = right - left;
        float h = bottom - top;
        if (w <= 2f || h <= 2f || drawableAlpha <= 0) {
            return;
        }
        RenderScratch s = SCRATCH.get();
        if (s == null) {
            return;
        }
        float density = Math.max(1f, AndroidUtilities.density);
        float maxRad = Math.min(w, h) * 0.5f;
        int tl = roundRadii != null && roundRadii.length > 0 ? roundRadii[0] : 0;
        int tr = roundRadii != null && roundRadii.length > 1 ? roundRadii[1] : tl;
        int br = roundRadii != null && roundRadii.length > 2 ? roundRadii[2] : tl;
        int bl = roundRadii != null && roundRadii.length > 3 ? roundRadii[3] : tl;

        s.cornerRadii[0] = s.cornerRadii[1] = Math.max(0f, Math.min(maxRad, tl));
        s.cornerRadii[2] = s.cornerRadii[3] = Math.max(0f, Math.min(maxRad, tr));
        s.cornerRadii[4] = s.cornerRadii[5] = Math.max(0f, Math.min(maxRad, br));
        s.cornerRadii[6] = s.cornerRadii[7] = Math.max(0f, Math.min(maxRad, bl));

        s.bodyRect.set(left, top, right, bottom);
        s.strokePath.rewind();
        s.strokePath.addRoundRect(s.bodyRect, s.cornerRadii, Path.Direction.CW);

        float borderPx = insideCaptionBubble
                ? 1.0f * density
                : Math.max(1.8f, Math.min(2.8f, style.strokeWidthDp > 0.1f ? style.strokeWidthDp + 0.9f : 2.1f)) * density;

        int save = canvas.save();
        canvas.clipPath(s.strokePath);
        configureAdaptiveMediaBorderPaint(s, style, fallbackThemeColor, drawableAlpha, borderPx * 2f);
        canvas.drawPath(s.strokePath, s.strokePaint);

        if (!insideCaptionBubble && w > borderPx * 3f && h > borderPx * 3f) {
            float inset = borderPx + 0.3f * density;
            s.strokeRect.set(left + inset, top + inset, right - inset, bottom - inset);
            for (int i = 0; i < 8; i++) {
                s.cornerRadii[i] = Math.max(0f, s.cornerRadii[i] - inset);
            }
            s.strokePath.rewind();
            s.strokePath.addRoundRect(s.strokeRect, s.cornerRadii, Path.Direction.CW);
            s.strokePaint.setShader(null);
            s.strokePaint.setStrokeWidth(0.6f * density);
            s.strokePaint.setColor(ColorUtils.setAlphaComponent(0xFFFFFFFF, Math.round(0x26 * (drawableAlpha / 255f))));
            canvas.drawPath(s.strokePath, s.strokePaint);
        }
        canvas.restoreToCount(save);
    }

    private static void configureAdaptiveMediaBorderPaint(
            @NonNull RenderScratch s,
            @NonNull NexusBubbleStyle style,
            int fallbackThemeColor,
            int drawableAlpha,
            float doubledStrokePx
    ) {
        s.strokePaint.setStyle(Paint.Style.STROKE);
        s.strokePaint.setStrokeJoin(Paint.Join.ROUND);
        s.strokePaint.setStrokeCap(Paint.Cap.ROUND);
        s.strokePaint.setStrokeWidth(doubledStrokePx);

        if (style.glowEnabled) {
            s.strokePaint.setShader(null);
            s.strokePaint.setColor(applyAlpha(style.glowColor | 0xFF000000, drawableAlpha));
            return;
        }
        switch (style.fillType) {
            case NexusBubbleStyle.FILL_GRADIENT: {
                int c1 = applyAlpha(style.fillColor1 | 0xFF000000, drawableAlpha);
                int c2 = applyAlpha(style.fillColor2 | 0xFF000000, drawableAlpha);
                LinearGradient grad = s.getUnitGradient(c1, c2);
                configureAngleGradientMatrix(s.shaderMatrix, s.bodyRect, style.gradientAngle);
                grad.setLocalMatrix(s.shaderMatrix);
                s.strokePaint.setShader(grad);
                s.strokePaint.setColor(0xFFFFFFFF);
                s.strokePaint.setAlpha(255);
                break;
            }
            case NexusBubbleStyle.FILL_TRANSPARENT_GLASS: {
                int topTint = ColorUtils.blendARGB(style.fillColor1 | 0xFF000000, 0xFFFFFFFF, 0.55f);
                int botTint = ColorUtils.blendARGB(style.fillColor2 | 0xFF000000, 0xFFFFFFFF, 0.25f);
                int c1 = applyAlpha(topTint, Math.round(drawableAlpha * 0.90f));
                int c2 = applyAlpha(botTint, Math.round(drawableAlpha * 0.65f));
                LinearGradient glassGrad = s.getGlassGradient(c1, c2);
                s.shaderMatrix.reset();
                s.shaderMatrix.setScale(1f, Math.max(1f, s.bodyRect.height()));
                s.shaderMatrix.postTranslate(0f, s.bodyRect.top);
                glassGrad.setLocalMatrix(s.shaderMatrix);
                s.strokePaint.setShader(glassGrad);
                s.strokePaint.setColor(0xFFFFFFFF);
                s.strokePaint.setAlpha(255);
                break;
            }
            case NexusBubbleStyle.FILL_SOLID: {
                int base = Color.alpha(style.strokeColor) >= 0xAA && style.strokeWidthDp >= 0.8f
                        ? style.strokeColor
                        : style.fillColor1 | 0xFF000000;
                s.strokePaint.setShader(null);
                s.strokePaint.setColor(applyAlpha(base, drawableAlpha));
                break;
            }
            case NexusBubbleStyle.FILL_THEME_DEFAULT:
            default: {
                int base = fallbackThemeColor != 0 ? (fallbackThemeColor | 0xFF000000) : 0xFF4A78D0;
                s.strokePaint.setShader(null);
                s.strokePaint.setColor(applyAlpha(base, drawableAlpha));
                break;
            }
        }
    }

    private static void drawBubbleFill(
            @NonNull Canvas canvas,
            @NonNull RenderScratch s,
            @NonNull NexusBubbleStyle style,
            int fallbackThemeColor,
            @Nullable Paint themePaint,
            @Nullable Shader themeGradientShader,
            int effectiveAlpha,
            int drawableAlpha,
            float density
    ) {
        switch (style.fillType) {
            case NexusBubbleStyle.FILL_SOLID: {
                s.fillPaint.setShader(null);
                s.fillPaint.setColor(applyAlpha(style.fillColor1, effectiveAlpha));
                canvas.drawPath(s.bubblePath, s.fillPaint);
                break;
            }
            case NexusBubbleStyle.FILL_GRADIENT: {
                int c1 = applyAlpha(style.fillColor1, effectiveAlpha);
                int c2 = applyAlpha(style.fillColor2, effectiveAlpha);
                LinearGradient grad = s.getUnitGradient(c1, c2);
                configureAngleGradientMatrix(s.shaderMatrix, s.bodyRect, style.gradientAngle);
                grad.setLocalMatrix(s.shaderMatrix);
                s.fillPaint.setShader(grad);
                s.fillPaint.setColor(0xFFFFFFFF);
                s.fillPaint.setAlpha(255);
                canvas.drawPath(s.bubblePath, s.fillPaint);
                break;
            }
            case NexusBubbleStyle.FILL_TRANSPARENT_GLASS: {
                int topTint = ColorUtils.blendARGB(style.fillColor1, 0xFFFFFFFF, 0.28f);
                int botTint = style.fillColor2;
                int c1 = applyAlpha(topTint, effectiveAlpha);
                int minGlassAlpha = Math.round(28f * (drawableAlpha / 255f));
                int c2 = applyAlpha(botTint, Math.max(minGlassAlpha, Math.round(effectiveAlpha * 0.80f)));
                LinearGradient glassGrad = s.getGlassGradient(c1, c2);
                s.shaderMatrix.reset();
                s.shaderMatrix.setScale(1f, Math.max(1f, s.bodyRect.height()));
                s.shaderMatrix.postTranslate(0f, s.bodyRect.top);
                glassGrad.setLocalMatrix(s.shaderMatrix);
                s.fillPaint.setShader(glassGrad);
                s.fillPaint.setColor(0xFFFFFFFF);
                s.fillPaint.setAlpha(255);
                canvas.drawPath(s.bubblePath, s.fillPaint);

                // Subtle frosted top specular sheen clipped strictly inside the bubble
                int save = canvas.save();
                canvas.clipPath(s.bubblePath);
                s.decorPaint.setShader(null);
                s.decorPaint.setColor(ColorUtils.setAlphaComponent(0xFFFFFFFF, Math.round(38 * (drawableAlpha / 255f))));
                s.tempRectF.set(
                        s.bodyRect.left,
                        s.bodyRect.top,
                        s.bodyRect.right,
                        s.bodyRect.top + Math.min(14f * density, s.bodyRect.height() * 0.34f)
                );
                canvas.drawRect(s.tempRectF, s.decorPaint);
                canvas.restoreToCount(save);
                break;
            }
            case NexusBubbleStyle.FILL_THEME_DEFAULT:
            default: {
                if (themeGradientShader != null && themePaint != null) {
                    // Preserve the shader matrix already configured by MessageDrawable (including BitmapShader scaling).
                    s.fillPaint.setShader(themeGradientShader);
                    s.fillPaint.setColor(0xFFFFFFFF);
                    s.fillPaint.setAlpha(effectiveAlpha);
                } else {
                    s.fillPaint.setShader(null);
                    int baseColor = themePaint != null ? themePaint.getColor() : fallbackThemeColor;
                    if (baseColor == 0) {
                        baseColor = fallbackThemeColor;
                    }
                    s.fillPaint.setColor(applyAlpha(baseColor, effectiveAlpha));
                }
                canvas.drawPath(s.bubblePath, s.fillPaint);
                break;
            }
        }
    }

    private static void configureAngleGradientMatrix(@NonNull Matrix m, @NonNull RectF rect, int angleDeg) {
        double rad = Math.toRadians(angleDeg);
        float cos = (float) Math.cos(rad);
        float sin = (float) Math.sin(rad);
        float cx = rect.centerX();
        float cy = rect.centerY();
        float span = Math.abs(rect.width() * cos) + Math.abs(rect.height() * sin);
        if (span < 1f) {
            span = 1f;
        }
        m.reset();
        m.postTranslate(-0.5f, 0f);
        m.postScale(span, span);
        m.postRotate(angleDeg);
        m.postTranslate(cx, cy);
    }

    private static final float BEZIER_CIRCLE = 0.55228475f;

    /**
     * Builds one of the unified sculpted silhouettes strictly inside {@code rect}.
     * Passing {@code insetPx > 0} shrinks corner radii cleanly for strictly inset border strokes.
     * Shapes with a tail of their own may extend by {@code tailRoomPx} past the side where the stock tail lives.
     */
    private static void buildBubblePath(
            @NonNull Path path,
            @NonNull RectF rect,
            @NonNull float[] radii,
            @NonNull NexusBubbleStyle style,
            boolean isOut,
            boolean isBottomNear,
            boolean botButtonsBottom,
            float density,
            float insetPx,
            float tailRoomPx
    ) {
        path.rewind();
        float w = rect.width();
        float h = rect.height();
        if (w <= 0f || h <= 0f) {
            return;
        }

        switch (style.tailMode) {
            case NexusBubbleStyle.TAIL_CUT_CORNERS: {
                float rawCut = Math.min(
                        Math.max(4f * density, style.cornerRadiusDp * 0.5f * density),
                        Math.min(10f * density, Math.min(w, h) * 0.28f)
                );
                float cut = Math.max(0f, rawCut - insetPx * 0.5f);
                path.moveTo(rect.left + cut, rect.top);
                path.lineTo(rect.right - cut, rect.top);
                path.lineTo(rect.right, rect.top + cut);
                path.lineTo(rect.right, rect.bottom - cut);
                path.lineTo(rect.right - cut, rect.bottom);
                path.lineTo(rect.left + cut, rect.bottom);
                path.lineTo(rect.left, rect.bottom - cut);
                path.lineTo(rect.left, rect.top + cut);
                path.close();
                return;
            }
            case NexusBubbleStyle.TAIL_CAPSULE: {
                float pillRad = Math.max(0f, Math.min(24f * density, Math.min(w, h) * 0.48f) - insetPx);
                path.addRoundRect(rect, pillRad, pillRad, Path.Direction.CW);
                return;
            }
            case NexusBubbleStyle.TAIL_CAT_EARS: {
                buildEarSilhouettePath(path, rect, style, density, insetPx, false);
                return;
            }
            case NexusBubbleStyle.TAIL_BEAR_EARS: {
                buildEarSilhouettePath(path, rect, style, density, insetPx, true);
                return;
            }
            case NexusBubbleStyle.TAIL_CLOUD: {
                buildCloudPath(path, rect, density, insetPx);
                return;
            }
            case NexusBubbleStyle.TAIL_PIXEL: {
                buildPixelPath(path, rect, density, insetPx);
                return;
            }
            case NexusBubbleStyle.TAIL_TICKET: {
                buildTicketPath(path, rect, density, insetPx, style.cornerRadiusDp);
                return;
            }
            case NexusBubbleStyle.TAIL_DIAMOND: {
                buildDiamondPath(path, rect, density, insetPx);
                return;
            }
            case NexusBubbleStyle.TAIL_WAVE:
            case NexusBubbleStyle.TAIL_DRIPS:
            case NexusBubbleStyle.TAIL_CRYSTAL:
            case NexusBubbleStyle.TAIL_STARLIT: {
                if (w < 40f * density || h < 22f * density) {
                    float smallRad = Math.max(0f, Math.min(12f * density, Math.min(w, h) * 0.44f) - insetPx);
                    path.addRoundRect(rect, smallRad, smallRad, Path.Direction.CW);
                    return;
                }
                // Drawn with the tail on the left; outgoing bubbles are its mirror image.
                if (style.tailMode == NexusBubbleStyle.TAIL_WAVE) {
                    buildWavePath(path, rect, density, tailRoomPx);
                } else if (style.tailMode == NexusBubbleStyle.TAIL_DRIPS) {
                    buildDripsPath(path, rect, density, tailRoomPx);
                } else if (style.tailMode == NexusBubbleStyle.TAIL_CRYSTAL) {
                    buildCrystalPath(path, rect, density, tailRoomPx);
                } else {
                    buildStarlitPath(path, rect, density, tailRoomPx);
                }
                if (isOut) {
                    Matrix mirror = MIRROR.get();
                    mirror.setScale(-1f, 1f, rect.centerX(), 0f);
                    path.transform(mirror);
                }
                return;
            }
            default:
                break;
        }

        float safeMaxRad = Math.min(22f * density, Math.min(w, h) * 0.46f);
        float rad = Math.max(0f, Math.min(style.cornerRadiusDp * density, safeMaxRad) - insetPx);
        float tl = rad;
        float tr = rad;
        float br = rad;
        float bl = rad;

        if (style.tailMode == NexusBubbleStyle.TAIL_CLASSIC) {
            float speechCorner = Math.min(rad, Math.max(0f, 5f * density - insetPx));
            if (botButtonsBottom) {
                float bottomOther = Math.min(rad, Math.max(0f, 8f * density - insetPx));
                br = bottomOther;
                bl = bottomOther;
            } else if (!isBottomNear) {
                if (isOut) {
                    br = speechCorner;
                } else {
                    bl = speechCorner;
                }
            }
        } else {
            // TAIL_NONE: crisp independent rounded corners with zero consecutive merging.
            if (botButtonsBottom) {
                float bottomRad = Math.min(rad, Math.max(0f, 8f * density - insetPx));
                br = bottomRad;
                bl = bottomRad;
            }
        }

        radii[0] = tl;
        radii[1] = tl;
        radii[2] = tr;
        radii[3] = tr;
        radii[4] = br;
        radii[5] = br;
        radii[6] = bl;
        radii[7] = bl;
        path.addRoundRect(rect, radii, Path.Direction.CW);
    }

    /**
     * Unified continuous sculpted silhouette with integrated cat or bear ears strictly inside {@code rect}.
     */
    private static void buildEarSilhouettePath(
            @NonNull Path path,
            @NonNull RectF rect,
            @NonNull NexusBubbleStyle style,
            float d,
            float insetPx,
            boolean isBear
    ) {
        float w = rect.width();
        float h = rect.height();
        if (w < 44f * d || h < 24f * d) {
            float fallbackR = Math.max(0f, Math.min(Math.min(style.cornerRadiusDp * d, 14f * d), Math.min(w, h) * 0.44f) - insetPx);
            path.addRoundRect(rect, fallbackR, fallbackR, Path.Direction.CW);
            return;
        }
        float earRise = Math.min(3.4f * d, h * 0.14f);
        float mainTop = rect.top + earRise;
        float earW = Math.min((isBear ? 11.5f : 11.0f) * d, w * 0.22f);
        float r = Math.max(2f * d, Math.min(Math.min(style.cornerRadiusDp * d, 14f * d), Math.min(w, h - earRise) * 0.42f) - insetPx);
        float earOffset = Math.max(r * 0.45f, 4.5f * d);
        float maxOffset = Math.max(2f * d, (w - 2f * earW - 4f * d) * 0.5f);
        earOffset = Math.min(earOffset, maxOffset);

        float lx1 = rect.left + earOffset;
        float lx2 = lx1 + earW;
        float lMid = (lx1 + lx2) * 0.5f;
        float rx2 = rect.right - earOffset;
        float rx1 = rx2 - earW;
        float rMid = (rx1 + rx2) * 0.5f;
        float shoulderPull = Math.min(r * 0.35f, earOffset * 0.5f);
        float k = BEZIER_CIRCLE;

        path.moveTo(rect.left, mainTop + r);
        path.cubicTo(
                rect.left, mainTop + r * 0.45f,
                rect.left + shoulderPull, mainTop,
                lx1, mainTop
        );
        if (isBear) {
            float bulge = Math.min(earW * 0.04f, earOffset * 0.4f);
            path.cubicTo(
                    lx1 - bulge, mainTop - earRise * 0.68f,
                    lx1 + earW * 0.16f, rect.top,
                    lMid, rect.top
            );
            path.cubicTo(
                    lx2 - earW * 0.16f, rect.top,
                    lx2 + bulge, mainTop - earRise * 0.68f,
                    lx2, mainTop
            );
        } else {
            path.cubicTo(
                    lx1 + earW * 0.14f, mainTop - earRise * 0.25f,
                    lMid - earW * 0.16f, rect.top,
                    lMid, rect.top
            );
            path.cubicTo(
                    lMid + earW * 0.16f, rect.top,
                    lx2 - earW * 0.14f, mainTop - earRise * 0.25f,
                    lx2, mainTop
            );
        }

        path.lineTo(rx1, mainTop);

        if (isBear) {
            float bulge = Math.min(earW * 0.04f, earOffset * 0.4f);
            path.cubicTo(
                    rx1 - bulge, mainTop - earRise * 0.68f,
                    rx1 + earW * 0.16f, rect.top,
                    rMid, rect.top
            );
            path.cubicTo(
                    rx2 - earW * 0.16f, rect.top,
                    rx2 + bulge, mainTop - earRise * 0.68f,
                    rx2, mainTop
            );
        } else {
            path.cubicTo(
                    rx1 + earW * 0.14f, mainTop - earRise * 0.25f,
                    rMid - earW * 0.16f, rect.top,
                    rMid, rect.top
            );
            path.cubicTo(
                    rMid + earW * 0.16f, rect.top,
                    rx2 - earW * 0.14f, mainTop - earRise * 0.25f,
                    rx2, mainTop
            );
        }

        path.cubicTo(
                rect.right - shoulderPull, mainTop,
                rect.right, mainTop + r * 0.45f,
                rect.right, mainTop + r
        );
        path.lineTo(rect.right, rect.bottom - r);
        path.cubicTo(
                rect.right, rect.bottom - r * (1f - k),
                rect.right - r * (1f - k), rect.bottom,
                rect.right - r, rect.bottom
        );
        path.lineTo(rect.left + r, rect.bottom);
        path.cubicTo(
                rect.left + r * (1f - k), rect.bottom,
                rect.left, rect.bottom - r * (1f - k),
                rect.left, rect.bottom - r
        );
        path.close();
    }

    /**
     * Gentle scalloped cloud silhouette with smooth top/bottom waves strictly inside {@code rect}.
     */
    private static void buildCloudPath(@NonNull Path path, @NonNull RectF rect, float d, float insetPx) {
        float w = rect.width();
        float h = rect.height();
        if (w < 40f * d || h < 24f * d) {
            float fallbackR = Math.max(0f, Math.min(16f * d, Math.min(w, h) * 0.46f) - insetPx);
            path.addRoundRect(rect, fallbackR, fallbackR, Path.Direction.CW);
            return;
        }
        float amp = insetPx > 1.5f * d ? Math.min(1.1f * d, h * 0.045f) : Math.min(1.6f * d, h * 0.06f);
        float t = rect.top + amp;
        float b = rect.bottom - amp;
        float r = Math.max(4f * d, Math.min(16f * d, Math.min(w, b - t) * 0.45f) - insetPx);
        float innerW = w - 2f * r;
        if (innerW < 8f * d) {
            path.addRoundRect(rect, r, r, Path.Direction.CW);
            return;
        }
        int lobes = Math.max(2, Math.min(5, Math.round(innerW / (26f * d))));
        float step = innerW / lobes;
        float k = BEZIER_CIRCLE;

        path.moveTo(rect.left + r, t);
        for (int i = 0; i < lobes; i++) {
            float xStart = rect.left + r + i * step;
            float xEnd = xStart + step;
            float xMid = (xStart + xEnd) * 0.5f;
            path.quadTo(xMid, t - 2f * amp, xEnd, t);
        }

        path.cubicTo(
                rect.right - r * (1f - k), t,
                rect.right, t + r * (1f - k),
                rect.right, t + r
        );
        if (b - r > t + r) {
            path.lineTo(rect.right, b - r);
        }
        path.cubicTo(
                rect.right, b - r * (1f - k),
                rect.right - r * (1f - k), b,
                rect.right - r, b
        );

        for (int i = lobes - 1; i >= 0; i--) {
            float xEnd = rect.left + r + i * step;
            float xStart = xEnd + step;
            float xMid = (xStart + xEnd) * 0.5f;
            path.quadTo(xMid, b + 2f * amp, xEnd, b);
        }

        path.cubicTo(
                rect.left + r * (1f - k), b,
                rect.left, b - r * (1f - k),
                rect.left, b - r
        );
        if (b - r > t + r) {
            path.lineTo(rect.left, t + r);
        }
        path.cubicTo(
                rect.left, t + r * (1f - k),
                rect.left + r * (1f - k), t,
                rect.left + r, t
        );
        path.close();
    }

    /**
     * Crisp 2-step staircase pixel silhouette strictly inside {@code rect}.
     */
    private static void buildPixelPath(@NonNull Path path, @NonNull RectF rect, float d, float insetPx) {
        float w = rect.width();
        float h = rect.height();
        float s = Math.max(1.5f * d, Math.min(3.0f * d, Math.min(w, h) * 0.14f) - insetPx * 0.35f);
        if (w < 6f * s || h < 6f * s) {
            path.addRect(rect, Path.Direction.CW);
            return;
        }
        float l = rect.left;
        float t = rect.top;
        float r = rect.right;
        float b = rect.bottom;
        path.moveTo(l + 2f * s, t);
        path.lineTo(r - 2f * s, t);
        path.lineTo(r - 2f * s, t + s);
        path.lineTo(r - s, t + s);
        path.lineTo(r - s, t + 2f * s);
        path.lineTo(r, t + 2f * s);
        path.lineTo(r, b - 2f * s);
        path.lineTo(r - s, b - 2f * s);
        path.lineTo(r - s, b - s);
        path.lineTo(r - 2f * s, b - s);
        path.lineTo(r - 2f * s, b);
        path.lineTo(l + 2f * s, b);
        path.lineTo(l + 2f * s, b - s);
        path.lineTo(l + s, b - s);
        path.lineTo(l + s, b - 2f * s);
        path.lineTo(l, b - 2f * s);
        path.lineTo(l, t + 2f * s);
        path.lineTo(l + s, t + 2f * s);
        path.lineTo(l + s, t + s);
        path.lineTo(l + 2f * s, t + s);
        path.close();
    }

    /**
     * Ticket-stub silhouette strictly inside {@code rect} with concave side notches centered vertically.
     */
    private static void buildTicketPath(@NonNull Path path, @NonNull RectF rect, float d, float insetPx, int cornerRadiusDp) {
        float w = rect.width();
        float h = rect.height();
        float r = Math.max(2f * d, Math.min(Math.min(cornerRadiusDp * d, 12f * d), Math.min(w, h) * 0.30f) - insetPx * 0.5f);
        float notchR = Math.max(1.5f * d, Math.min(3.8f * d, h * 0.16f));
        float cy = rect.centerY();
        if (h < notchR * 2f + r * 2f + 2f * d || w < r * 2f + 16f * d) {
            path.addRoundRect(rect, r, r, Path.Direction.CW);
            return;
        }
        float l = rect.left;
        float t = rect.top;
        float right = rect.right;
        float b = rect.bottom;

        path.moveTo(l + r, t);
        path.lineTo(right - r, t);
        path.quadTo(right, t, right, t + r);
        path.lineTo(right, cy - notchR);
        path.quadTo(right - notchR * 1.15f, cy, right, cy + notchR);
        path.lineTo(right, b - r);
        path.quadTo(right, b, right - r, b);
        path.lineTo(l + r, b);
        path.quadTo(l, b, l, b - r);
        path.lineTo(l, cy + notchR);
        path.quadTo(l + notchR * 1.15f, cy, l, cy - notchR);
        path.lineTo(l, t + r);
        path.quadTo(l, t, l + r, t);
        path.close();
    }

    /**
     * Sleek hexagonal diamond-capped silhouette strictly inside {@code rect}.
     */
    private static void buildDiamondPath(@NonNull Path path, @NonNull RectF rect, float d, float insetPx) {
        float w = rect.width();
        float h = rect.height();
        float bevel = Math.max(2.5f * d, Math.min(7.0f * d, Math.min(w * 0.18f, h * 0.32f)) - insetPx * 0.4f);
        float l = rect.left;
        float t = rect.top;
        float right = rect.right;
        float b = rect.bottom;
        float cy = rect.centerY();
        float capH = Math.min(bevel * 1.25f, h * 0.46f);
        path.moveTo(l + bevel, t);
        path.lineTo(right - bevel, t);
        path.lineTo(right, Math.min(cy, t + capH));
        path.lineTo(right, Math.max(cy, b - capH));
        path.lineTo(right - bevel, b);
        path.lineTo(l + bevel, b);
        path.lineTo(l, Math.max(cy, b - capH));
        path.lineTo(l, Math.min(cy, t + capH));
        path.close();
    }

    /**
     * Rolling sea swell along the top and bottom edges; the last bubble of a burst ends in a breaking wave.
     */
    private static void buildWavePath(@NonNull Path path, @NonNull RectF rect, float d, float tailRoom) {
        float h = rect.height();
        float amp = Math.min(1.7f * d, h * 0.05f);
        float l = rect.left;
        float right = rect.right;
        float t = rect.top + amp;
        float b = rect.bottom - amp;
        float r = Math.min(15f * d, (b - t) * 0.44f);
        float k = BEZIER_CIRCLE;

        // Every swell climbs slowly and falls steeply, always towards the free side.
        float startX = l + r;
        float span = right - r - startX;
        int swells = Math.max(1, Math.round(span / (34f * d)));
        float step = span / swells;
        path.moveTo(startX, t + amp);
        for (int i = 0; i < swells; i++) {
            float x = startX + i * step;
            path.cubicTo(x + step * 0.34f, t + amp, x + step * 0.46f, t - amp, x + step * 0.66f, t - amp);
            path.cubicTo(x + step * 0.82f, t - amp, x + step * 0.84f, t + amp, x + step, t + amp);
        }
        path.cubicTo(right - r * (1f - k), t + amp, right, t + amp + r * (1f - k) * 0.8f, right, t + r);
        path.lineTo(right, b - r);
        path.cubicTo(right, b - r * (1f - k), right - r * (1f - k), b - amp, right - r, b - amp);

        float bottomStart = l + (tailRoom > 0f ? 10f * d : r);
        float bottomSpan = right - r - bottomStart;
        int bottomSwells = Math.max(1, Math.round(bottomSpan / (34f * d)));
        float bottomStep = bottomSpan / bottomSwells;
        for (int i = 0; i < bottomSwells; i++) {
            float x = right - r - i * bottomStep;
            path.cubicTo(x - bottomStep * 0.34f, b - amp, x - bottomStep * 0.46f, b + amp, x - bottomStep * 0.66f, b + amp);
            path.cubicTo(x - bottomStep * 0.82f, b + amp, x - bottomStep * 0.84f, b - amp, x - bottomStep, b - amp);
        }
        if (tailRoom > 0f) {
            float tipY = b - Math.min(9.5f * d, h * 0.28f);
            float rootY = b - Math.min(17f * d, h * 0.44f);
            path.cubicTo(l + 5f * d, b + amp, l - tailRoom * 0.75f, b + amp * 0.6f, l - tailRoom, tipY);
            path.cubicTo(l - tailRoom * 0.45f, tipY + 3.4f * d, l, tipY + 1.2f * d, l, rootY);
        } else {
            path.cubicTo(l + r * (1f - k), b - amp, l, b - r * (1f - k), l, b - r);
        }
        path.lineTo(l, t + r);
        path.cubicTo(l, t + amp + r * (1f - k) * 0.8f, l + r * (1f - k), t + amp, startX, t + amp);
        path.close();
    }

    private static final float[] DRIP_LENGTHS = {0.95f, 0.34f, 0.70f, 0.24f, 1f, 0.46f, 0.82f, 0.30f};

    /**
     * Molten bubble: soft swelling top, uneven drips along the bottom and a couple of flying drops.
     */
    private static void buildDripsPath(@NonNull Path path, @NonNull RectF rect, float d, float tailRoom) {
        float h = rect.height();
        float drip = Math.min(4.6f * d, h * 0.13f);
        float bump = Math.min(1.3f * d, h * 0.04f);
        float l = rect.left;
        float right = rect.right;
        float t = rect.top + bump;
        float b = rect.bottom - drip;
        float r = Math.min(14f * d, (b - t) * 0.44f);
        float k = BEZIER_CIRCLE;

        float span = right - l - 2f * r;
        int humps = Math.max(1, Math.round(span / (42f * d)));
        float hump = span / humps;
        path.moveTo(l + r, t);
        for (int i = 0; i < humps; i++) {
            float x = l + r + i * hump;
            float dir = (i & 1) == 0 ? -1f : 0.8f;
            path.cubicTo(x + hump * 0.35f, t + dir * bump * 1.33f, x + hump * 0.65f, t + dir * bump * 1.33f, x + hump, t);
        }
        path.cubicTo(right - r * (1f - k), t, right, t + r * (1f - k), right, t + r);
        path.lineTo(right, b - r);
        path.cubicTo(right, b - r * (1f - k), right - r * (1f - k), b, right - r * 0.8f, b);

        float from = right - r * 0.8f;
        float dripSpan = from - (l + r * 0.8f);
        int drips = Math.max(2, Math.round(dripSpan / (15f * d)));
        float cell = dripSpan / drips;
        for (int i = 0; i < drips; i++) {
            float x = from - i * cell;
            float len = drip * DRIP_LENGTHS[i % DRIP_LENGTHS.length];
            // Long handles make straight sides and round ends, like something thick running down.
            path.cubicTo(x - cell * 0.34f, b, x - cell * 0.18f, b + len, x - cell * 0.5f, b + len);
            path.cubicTo(x - cell * 0.82f, b + len, x - cell * 0.66f, b, x - cell, b);
        }
        path.cubicTo(l + r * (1f - k), b, l, b - r * (1f - k), l, b - r);
        path.lineTo(l, t + r);
        path.cubicTo(l, t + r * (1f - k), l + r * (1f - k), t, l + r, t);
        path.close();

        if (tailRoom > 0f) {
            path.addCircle(l - tailRoom * 0.42f, b - 3.4f * d, 1.9f * d, Path.Direction.CW);
            path.addCircle(l - tailRoom * 0.74f, b + drip * 0.35f, 1.1f * d, Path.Direction.CW);
        }
    }

    /**
     * Cut gem: uneven facets on every side and a sharp splinter instead of a tail.
     */
    private static void buildCrystalPath(@NonNull Path path, @NonNull RectF rect, float d, float tailRoom) {
        float w = rect.width();
        float h = rect.height();
        float u = d * Math.min(1f, h / (40f * d));
        float l = rect.left;
        float t = rect.top;
        float right = rect.right;
        float b = rect.bottom;

        path.moveTo(l, t + 10f * u);
        path.lineTo(l + 3.6f * u, t + 3.4f * u);
        path.lineTo(l + 11f * u, t);
        path.lineTo(l + w * 0.36f, t + 1.9f * u);
        path.lineTo(l + w * 0.62f, t);
        path.lineTo(right - 15f * u, t + 1.3f * u);
        path.lineTo(right - 4.4f * u, t + 5f * u);
        path.lineTo(right, t + 14f * u);
        path.lineTo(right - 1.6f * u, b - 15f * u);
        path.lineTo(right, b - 8f * u);
        path.lineTo(right - 6.5f * u, b - 1.4f * u);
        path.lineTo(right - 14f * u, b);
        path.lineTo(l + w * 0.58f, b - 1.8f * u);
        path.lineTo(l + w * 0.30f, b);
        if (tailRoom > 0f) {
            path.lineTo(l + 8f * u, b - 1.2f * u);
            path.lineTo(l - tailRoom, b);
            path.lineTo(l + 1.4f * u, b - 11f * u);
        } else {
            path.lineTo(l + 9f * u, b - 0.8f * u);
            path.lineTo(l + 2.4f * u, b - 4.6f * u);
            path.lineTo(l, b - 11f * u);
        }
        path.lineTo(l + 1.5f * u, t + h * 0.46f);
        path.close();
    }

    /**
     * Carved plaque: scooped corners and a ray of light in the middle of every side.
     */
    private static void buildStarlitPath(@NonNull Path path, @NonNull RectF rect, float d, float tailRoom) {
        float w = rect.width();
        float h = rect.height();
        float ray = Math.min(2.4f * d, h * 0.065f);
        float l = rect.left + (tailRoom > 0f ? 0f : ray * 0.9f);
        float right = rect.right - ray * 0.9f;
        float t = rect.top + ray;
        float b = rect.bottom - ray;
        float c = Math.min(6.4f * d, h * 0.17f);
        float cx = rect.centerX();
        float cy = rect.centerY();
        float halfW = Math.min(17f * d, w * 0.18f);
        float halfH = Math.min(8f * d, h * 0.19f);
        float k = BEZIER_CIRCLE;

        path.moveTo(l + c, t);
        path.lineTo(cx - halfW, t);
        path.quadTo(cx - halfW * 0.22f, t, cx, t - ray);
        path.quadTo(cx + halfW * 0.22f, t, cx + halfW, t);
        path.lineTo(right - c, t);
        path.cubicTo(right - c, t + c * k, right - c * k, t + c, right, t + c);
        path.lineTo(right, cy - halfH);
        path.quadTo(right, cy - halfH * 0.2f, right + ray * 0.9f, cy);
        path.quadTo(right, cy + halfH * 0.2f, right, cy + halfH);
        path.lineTo(right, b - c);
        path.cubicTo(right - c * k, b - c, right - c, b - c * k, right - c, b);
        path.lineTo(cx + halfW, b);
        path.quadTo(cx + halfW * 0.22f, b, cx, b + ray);
        path.quadTo(cx - halfW * 0.22f, b, cx - halfW, b);
        path.lineTo(l + c, b);
        path.cubicTo(l + c, b - c * k, l + c * k, b - c, l, b - c);
        path.lineTo(l, cy + halfH);
        float tip = tailRoom > 0f ? tailRoom : ray * 0.9f;
        path.quadTo(l, cy + halfH * 0.2f, l - tip, cy);
        path.quadTo(l, cy - halfH * 0.2f, l, cy - halfH);
        path.lineTo(l, t + c);
        path.cubicTo(l + c * k, t + c, l + c, t + c * k, l + c, t);
        path.close();
    }

    private static void drawNineSlice(
            @NonNull Canvas canvas,
            @NonNull Bitmap bmp,
            @NonNull RectF dst,
            int insetPercent,
            @NonNull RenderScratch s
    ) {
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        if (bw < 3 || bh < 3) {
            return;
        }
        int sx = Math.max(1, Math.min(bw / 2 - 1, bw * insetPercent / 100));
        int sy = Math.max(1, Math.min(bh / 2 - 1, bh * insetPercent / 100));

        int dl = Math.round(dst.left);
        int dt = Math.round(dst.top);
        int dr = Math.round(dst.right);
        int db = Math.round(dst.bottom);
        int dw = dr - dl;
        int dh = db - dt;
        if (dw <= 0 || dh <= 0) {
            return;
        }

        int dx = Math.min(sx, dw / 2);
        int dy = Math.min(sy, dh / 2);

        int[] srcX = s.nineSliceSrcX;
        srcX[0] = 0;
        srcX[1] = sx;
        srcX[2] = bw - sx;
        srcX[3] = bw;

        int[] srcY = s.nineSliceSrcY;
        srcY[0] = 0;
        srcY[1] = sy;
        srcY[2] = bh - sy;
        srcY[3] = bh;

        int[] dstX = s.nineSliceDstX;
        dstX[0] = dl;
        dstX[1] = dl + dx;
        dstX[2] = dr - dx;
        dstX[3] = dr;

        int[] dstY = s.nineSliceDstY;
        dstY[0] = dt;
        dstY[1] = dt + dy;
        dstY[2] = db - dy;
        dstY[3] = db;

        for (int row = 0; row < 3; row++) {
            if (srcY[row + 1] <= srcY[row] || dstY[row + 1] <= dstY[row]) {
                continue;
            }
            for (int col = 0; col < 3; col++) {
                if (srcX[col + 1] <= srcX[col] || dstX[col + 1] <= dstX[col]) {
                    continue;
                }
                s.srcRect.set(srcX[col], srcY[row], srcX[col + 1], srcY[row + 1]);
                s.dstRect.set(dstX[col], dstY[row], dstX[col + 1], dstY[row + 1]);
                canvas.drawBitmap(bmp, s.srcRect, s.dstRect, s.bitmapPaint);
            }
        }
    }

    private static void drawCustomSticker(
            @NonNull Canvas canvas,
            @NonNull RenderScratch s,
            @NonNull Rect bounds,
            @NonNull Bitmap bmp,
            @NonNull NexusBubbleStyle style,
            boolean allowOverflow,
            int drawableAlpha,
            float density
    ) {
        float maxStickerHeight = Math.max(12f * density, s.bodyRect.height() * 0.68f);
        float targetSize = Math.min(style.stickerSizeDp * density, maxStickerHeight);
        float aspect = bmp.getWidth() / (float) Math.max(1, bmp.getHeight());
        float drawW = aspect >= 1f ? targetSize : targetSize * aspect;
        float drawH = aspect >= 1f ? targetSize / aspect : targetSize;
        if (drawW < 1f || drawH < 1f) {
            return;
        }

        float cx;
        float cy;
        switch (style.stickerAnchor) {
            case NexusBubbleStyle.ANCHOR_TOP_LEFT:
                cx = s.bodyRect.left + drawW * 0.25f;
                cy = s.bodyRect.top + drawH * 0.35f;
                break;
            case NexusBubbleStyle.ANCHOR_TOP_CENTER:
                cx = s.bodyRect.centerX();
                cy = s.bodyRect.top + drawH * 0.35f;
                break;
            case NexusBubbleStyle.ANCHOR_BOTTOM_LEFT:
                cx = s.bodyRect.left + drawW * 0.25f;
                cy = s.bodyRect.bottom - drawH * 0.35f;
                break;
            case NexusBubbleStyle.ANCHOR_BOTTOM_RIGHT:
                cx = s.bodyRect.right - drawW * 0.25f;
                cy = s.bodyRect.bottom - drawH * 0.35f;
                break;
            case NexusBubbleStyle.ANCHOR_TOP_RIGHT:
            default:
                cx = s.bodyRect.right - drawW * 0.25f;
                cy = s.bodyRect.top + drawH * 0.35f;
                break;
        }
        cx += style.stickerOffsetXDp * density;
        cy += style.stickerOffsetYDp * density;

        int left = Math.round(cx - drawW * 0.5f);
        int top = Math.round(cy - drawH * 0.5f);
        int right = Math.round(cx + drawW * 0.5f);
        int bottom = Math.round(cy + drawH * 0.5f);
        int heightPx = Math.max(1, bottom - top);

        // Strictly clamp vertically inside [bounds.top, bounds.bottom] so stickers never hit neighboring bubbles.
        if (heightPx <= bounds.height()) {
            if (top < bounds.top) {
                top = bounds.top;
                bottom = top + heightPx;
            }
            if (bottom > bounds.bottom) {
                bottom = bounds.bottom;
                top = bottom - heightPx;
            }
        } else {
            top = bounds.top;
            bottom = bounds.bottom;
        }

        if (!allowOverflow && (top < s.bodyRect.top + 4f * density
                || left < s.bodyRect.left
                || right > s.bodyRect.right
                || bottom > s.bodyRect.bottom)) {
            return;
        }

        s.srcRect.set(0, 0, bmp.getWidth(), bmp.getHeight());
        s.dstRect.set(left, top, right, bottom);
        s.bitmapPaint.setAlpha(drawableAlpha);
        canvas.drawBitmap(bmp, s.srcRect, s.dstRect, s.bitmapPaint);
    }

    /**
     * Color-harmonized inner ear accents clipped strictly inside the ear silhouette and above text.
     */
    private static void drawInnerEarAccents(
            @NonNull Canvas canvas,
            @NonNull RenderScratch s,
            @NonNull NexusBubbleStyle style,
            int resolvedAccent,
            int alpha,
            float d
    ) {
        float w = s.bodyRect.width();
        float h = s.bodyRect.height();
        if (w < 44f * d || h < 24f * d) {
            return;
        }
        boolean isBear = style.tailMode == NexusBubbleStyle.TAIL_BEAR_EARS;
        float earRise = Math.min(3.4f * d, h * 0.14f);
        if (earRise < 1.6f * d) {
            return;
        }
        float mainTop = s.bodyRect.top + earRise;
        float earW = Math.min((isBear ? 11.5f : 11.0f) * d, w * 0.22f);
        float r = Math.max(2f * d, Math.min(Math.min(style.cornerRadiusDp * d, 14f * d), Math.min(w, h - earRise) * 0.42f));
        float earOffset = Math.max(r * 0.45f, 4.5f * d);
        float maxOffset = Math.max(2f * d, (w - 2f * earW - 4f * d) * 0.5f);
        earOffset = Math.min(earOffset, maxOffset);

        float lMid = s.bodyRect.left + earOffset + earW * 0.5f;
        float rMid = s.bodyRect.right - earOffset - earW * 0.5f;

        int baseAlpha = style.accentColorAuto ? (isBear ? 0x80 : 0x8C) : (isBear ? 0xC6 : 0xD4);
        int innerAlpha = Math.round(baseAlpha * (alpha / 255f));
        int innerColor = ColorUtils.setAlphaComponent(resolvedAccent, Math.max(0, Math.min(255, innerAlpha)));

        int save = canvas.save();
        canvas.clipPath(s.bubblePath);
        s.decorPaint.setShader(null);
        s.decorPaint.setColor(innerColor);

        if (isBear) {
            float halfW = earW * 0.22f;
            float topY = s.bodyRect.top + 1.1f * d;
            float botY = mainTop + 0.3f * d;
            if (botY > topY + 0.6f * d) {
                s.tempRectF.set(lMid - halfW, topY, lMid + halfW, botY);
                canvas.drawOval(s.tempRectF, s.decorPaint);
                s.tempRectF.set(rMid - halfW, topY, rMid + halfW, botY);
                canvas.drawOval(s.tempRectF, s.decorPaint);
            }
        } else {
            float halfW = earW * 0.23f;
            float tipY = s.bodyRect.top + 1.1f * d;
            float baseY = mainTop + 0.5f * d;
            if (baseY > tipY + 0.6f * d) {
                drawInnerCatTeardrop(canvas, s, lMid, tipY, baseY, halfW);
                drawInnerCatTeardrop(canvas, s, rMid, tipY, baseY, halfW);
            }
        }
        canvas.restoreToCount(save);
    }

    private static void drawInnerCatTeardrop(Canvas canvas, RenderScratch s, float midX, float tipY, float baseY, float halfW) {
        s.decorPath.rewind();
        s.decorPath.moveTo(midX - halfW, baseY);
        s.decorPath.quadTo(midX - halfW * 0.45f, tipY, midX, tipY);
        s.decorPath.quadTo(midX + halfW * 0.45f, tipY, midX + halfW, baseY);
        s.decorPath.quadTo(midX, baseY + (baseY - tipY) * 0.08f, midX - halfW, baseY);
        s.decorPath.close();
        canvas.drawPath(s.decorPath, s.decorPaint);
    }

    /**
     * Renders one of the 7 color-harmonized surface finishes strictly clipped inside {@code s.bubblePath}
     * and mathematically kept outside the text safe zone {@code [bodyLeft+10..bodyRight-10] x [bodyTop+6..bodyBottom-6]}.
     */
    private static void drawSurfaceFinish(
            @NonNull Canvas canvas,
            @NonNull RenderScratch s,
            @NonNull NexusBubbleStyle style,
            int resolvedAccent,
            boolean isOut,
            boolean isBottomNear,
            boolean botButtonsBottom,
            int alpha,
            float d
    ) {
        if (s.bodyRect.width() < 24f * d || s.bodyRect.height() < 18f * d) {
            return;
        }
        switch (style.ornamentType) {
            case NexusBubbleStyle.ORNAMENT_GLOSS:
                drawGlossFinish(canvas, s, alpha, d);
                break;
            case NexusBubbleStyle.ORNAMENT_DOUBLE_FRAME:
                drawDoubleFrameFinish(canvas, s, style, resolvedAccent, isOut, isBottomNear, botButtonsBottom, alpha, d);
                break;
            case NexusBubbleStyle.ORNAMENT_FROST:
                drawFrostFinish(canvas, s, resolvedAccent, isOut, alpha, d);
                break;
            case NexusBubbleStyle.ORNAMENT_SPARKLES:
                drawSparklesFinish(canvas, s, resolvedAccent, alpha, d);
                break;
            case NexusBubbleStyle.ORNAMENT_BOKEH:
                drawBokehFinish(canvas, s, resolvedAccent, alpha, d);
                break;
            case NexusBubbleStyle.ORNAMENT_CYBER_HUD:
                drawCyberHudFinish(canvas, s, resolvedAccent, isOut, alpha, d);
                break;
            case NexusBubbleStyle.ORNAMENT_MINECRAFT:
                drawMinecraftFinish(canvas, s, resolvedAccent, alpha, d);
                break;
            case NexusBubbleStyle.ORNAMENT_NEON_SCAN:
                drawNeonScanFinish(canvas, s, resolvedAccent, alpha, d);
                break;
            case NexusBubbleStyle.ORNAMENT_STARRY_SKY:
                drawStarrySkyFinish(canvas, s, resolvedAccent, hasLightText(style, resolvedAccent), Math.round(alpha * patternStrength(style)), d);
                break;
            case NexusBubbleStyle.ORNAMENT_WAVES:
                drawWavesFinish(canvas, s, resolvedAccent, hasLightText(style, resolvedAccent), alpha, d);
                break;
            case NexusBubbleStyle.ORNAMENT_IRIDESCENT:
                drawIridescentFinish(canvas, s, resolvedAccent, hasLightText(style, resolvedAccent),
                        Math.round(alpha * (0.5f + 0.5f * patternStrength(style))), d);
                break;
            case NexusBubbleStyle.ORNAMENT_EMBERS:
                drawEmbersFinish(canvas, s, resolvedAccent, Math.round(alpha * patternStrength(style)), d);
                break;
            default:
                break;
        }
    }

    private static void drawGlossFinish(Canvas canvas, RenderScratch s, int alpha, float d) {
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);

        float glossH = Math.min(5.5f * d, s.bodyRect.height() * 0.20f);
        int topColor = ColorUtils.setAlphaComponent(0xFFFFFFFF, Math.round(0x36 * (alpha / 255f)));
        LinearGradient sheen = s.getSheenGradient(topColor);
        s.shaderMatrix.reset();
        s.shaderMatrix.setScale(1f, Math.max(1f, glossH));
        s.shaderMatrix.postTranslate(0f, s.bodyRect.top);
        sheen.setLocalMatrix(s.shaderMatrix);

        s.decorPaint.setShader(sheen);
        s.decorPaint.setColor(0xFFFFFFFF);
        s.decorPaint.setAlpha(255);
        s.tempRectF.set(s.bodyRect.left, s.bodyRect.top, s.bodyRect.right, s.bodyRect.top + glossH);
        canvas.drawRect(s.tempRectF, s.decorPaint);

        // Subtle bottom rim gleam strictly below text safe zone
        s.decorPaint.setShader(null);
        s.decorPaint.setColor(ColorUtils.setAlphaComponent(0xFFFFFFFF, Math.round(0x1E * (alpha / 255f))));
        s.tempRectF.set(s.bodyRect.left, s.bodyRect.bottom - 1.2f * d, s.bodyRect.right, s.bodyRect.bottom);
        canvas.drawRect(s.tempRectF, s.decorPaint);

        canvas.restoreToCount(save);
    }

    private static void drawDoubleFrameFinish(
            Canvas canvas,
            RenderScratch s,
            NexusBubbleStyle style,
            int resolvedAccent,
            boolean isOut,
            boolean isBottomNear,
            boolean botButtonsBottom,
            int alpha,
            float d
    ) {
        float w = s.bodyRect.width();
        float h = s.bodyRect.height();
        if (w < 24f * d || h < 20f * d) {
            return;
        }
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);

        int lineColor = ColorUtils.setAlphaComponent(resolvedAccent, Math.round(0x8C * (alpha / 255f)));
        s.decorStrokePaint.setColor(lineColor);
        s.decorStrokePaint.setStrokeWidth(0.85f * d);

        if (style.tailMode == NexusBubbleStyle.TAIL_CAT_EARS || style.tailMode == NexusBubbleStyle.TAIL_BEAR_EARS) {
            // Keep the top hairline below the ear bridge while staying strictly above the 6dp text safe zone.
            float earRise = Math.min(3.4f * d, h * 0.14f);
            float insetH = 2.0f * d;
            float insetTop = Math.min(4.5f * d, Math.max(2.2f * d, earRise + 0.7f * d));
            s.tempRectF.set(s.bodyRect.left + insetH, s.bodyRect.top + insetTop, s.bodyRect.right - insetH, s.bodyRect.bottom - insetH);
            if (s.tempRectF.width() > 2f && s.tempRectF.height() > 2f) {
                float r = Math.max(2f * d, Math.min(style.cornerRadiusDp * d, 14f * d) - insetH);
                canvas.drawRoundRect(s.tempRectF, r, r, s.decorStrokePaint);
            }
        } else {
            float inset = 2.0f * d;
            s.tempRectF.set(s.bodyRect.left + inset, s.bodyRect.top + inset, s.bodyRect.right - inset, s.bodyRect.bottom - inset);
            if (s.tempRectF.width() > 2f && s.tempRectF.height() > 2f) {
                buildBubblePath(s.decorPath, s.tempRectF, s.cornerRadii, style, isOut, isBottomNear, botButtonsBottom, d, inset, 0f);
                canvas.drawPath(s.decorPath, s.decorStrokePaint);
            }
        }
        canvas.restoreToCount(save);
    }

    private static void drawFrostFinish(Canvas canvas, RenderScratch s, int resolvedAccent, boolean isOut, int alpha, float d) {
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);

        float sheenH = Math.min(5.0f * d, s.bodyRect.height() * 0.20f);
        int topColor = ColorUtils.setAlphaComponent(0xFFFFFFFF, Math.round(0x44 * (alpha / 255f)));
        LinearGradient sheen = s.getSheenGradient(topColor);
        s.shaderMatrix.reset();
        s.shaderMatrix.setScale(1f, Math.max(1f, sheenH));
        s.shaderMatrix.postTranslate(0f, s.bodyRect.top);
        sheen.setLocalMatrix(s.shaderMatrix);

        s.decorPaint.setShader(sheen);
        s.decorPaint.setColor(0xFFFFFFFF);
        s.decorPaint.setAlpha(255);
        s.tempRectF.set(s.bodyRect.left, s.bodyRect.top, s.bodyRect.right, s.bodyRect.top + sheenH);
        canvas.drawRect(s.tempRectF, s.decorPaint);

        // Minimal corner frost glint strictly inside [7dp side x 5dp top] margin
        if (s.bodyRect.width() >= 32f * d) {
            float gx = isOut ? (s.bodyRect.left + 5.2f * d) : (s.bodyRect.right - 5.2f * d);
            float gy = s.bodyRect.top + 3.2f * d;
            int glintColor = ColorUtils.setAlphaComponent(
                    ColorUtils.blendARGB(resolvedAccent, 0xFFFFFFFF, 0.60f),
                    Math.round(0xB8 * (alpha / 255f))
            );
            drawFourPointStar(canvas, s, gx, gy, 1.8f * d, glintColor);
            float gx2 = isOut ? (gx + 2.8f * d) : (gx - 2.8f * d);
            s.decorPaint.setShader(null);
            s.decorPaint.setColor(glintColor);
            canvas.drawCircle(gx2, gy - 0.8f * d, 0.65f * d, s.decorPaint);
        }

        canvas.restoreToCount(save);
    }

    private static void drawSparklesFinish(Canvas canvas, RenderScratch s, int resolvedAccent, int alpha, float d) {
        if (s.bodyRect.width() < 32f * d || s.bodyRect.height() < 22f * d) {
            return;
        }
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);

        int starColor = ColorUtils.setAlphaComponent(resolvedAccent, Math.round(0xCC * (alpha / 255f)));
        drawFourPointStar(canvas, s, s.bodyRect.left + 5.5f * d, s.bodyRect.top + 3.4f * d, 2.0f * d, starColor);
        drawFourPointStar(canvas, s, s.bodyRect.right - 5.5f * d, s.bodyRect.bottom - 3.4f * d, 1.6f * d, starColor);

        canvas.restoreToCount(save);
    }

    private static void drawFourPointStar(Canvas canvas, RenderScratch s, float cx, float cy, float r, int color) {
        float inner = r * 0.28f;
        s.decorPath.rewind();
        s.decorPath.moveTo(cx, cy - r);
        s.decorPath.quadTo(cx + inner, cy - inner, cx + r, cy);
        s.decorPath.quadTo(cx + inner, cy + inner, cx, cy + r);
        s.decorPath.quadTo(cx - inner, cy + inner, cx - r, cy);
        s.decorPath.quadTo(cx - inner, cy - inner, cx, cy - r);
        s.decorPath.close();
        s.decorPaint.setShader(null);
        s.decorPaint.setColor(color);
        canvas.drawPath(s.decorPath, s.decorPaint);
    }

    private static void drawBokehFinish(Canvas canvas, RenderScratch s, int resolvedAccent, int alpha, float d) {
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);

        int orbColor = ColorUtils.setAlphaComponent(resolvedAccent, Math.round(0x26 * (alpha / 255f)));
        s.decorPaint.setShader(null);
        s.decorPaint.setColor(orbColor);
        canvas.drawCircle(s.bodyRect.left + 3.2f * d, s.bodyRect.top + 2.2f * d, 3.6f * d, s.decorPaint);
        canvas.drawCircle(s.bodyRect.right - 3.2f * d, s.bodyRect.bottom - 2.2f * d, 3.6f * d, s.decorPaint);
        if (s.bodyRect.width() >= 36f * d) {
            canvas.drawCircle(s.bodyRect.left + 7.2f * d, s.bodyRect.top + 2.0f * d, 1.8f * d, s.decorPaint);
            canvas.drawCircle(s.bodyRect.right - 7.2f * d, s.bodyRect.bottom - 2.0f * d, 1.8f * d, s.decorPaint);
        }

        canvas.restoreToCount(save);
    }

    /**
     * Sleek inset diagonal L-brackets and top telemetry ticks tinted by {@code resolvedAccent}.
     */
    private static void drawCyberHudFinish(Canvas canvas, RenderScratch s, int resolvedAccent, boolean isOut, int alpha, float d) {
        if (s.bodyRect.width() < 28f * d || s.bodyRect.height() < 20f * d) {
            return;
        }
        int neon = ColorUtils.setAlphaComponent(resolvedAccent, Math.round(0xE0 * (alpha / 255f)));
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);

        float inset = 2.6f * d;
        float len = Math.min(5.0f * d, Math.min(s.bodyRect.width(), s.bodyRect.height()) * 0.22f);
        float l = s.bodyRect.left + inset;
        float t = s.bodyRect.top + inset;
        float r = s.bodyRect.right - inset;
        float b = s.bodyRect.bottom - inset;

        s.decorStrokePaint.setColor(neon);
        s.decorStrokePaint.setStrokeWidth(1.2f * d);
        if (isOut) {
            canvas.drawLine(r - len, t, r, t, s.decorStrokePaint);
            canvas.drawLine(r, t, r, t + len, s.decorStrokePaint);
            canvas.drawLine(l, b - len, l, b, s.decorStrokePaint);
            canvas.drawLine(l, b, l + len, b, s.decorStrokePaint);
        } else {
            canvas.drawLine(l, t + len, l, t, s.decorStrokePaint);
            canvas.drawLine(l, t, l + len, t, s.decorStrokePaint);
            canvas.drawLine(r - len, b, r, b, s.decorStrokePaint);
            canvas.drawLine(r, b, r, b - len, s.decorStrokePaint);
        }

        // Two tiny telemetry ticks strictly inside the top margin (y <= bodyTop + 3.4dp < 6dp)
        s.decorPaint.setShader(null);
        s.decorPaint.setColor(neon);
        float tickY = s.bodyRect.top + 2.2f * d;
        if (isOut) {
            canvas.drawRect(s.bodyRect.left + 9f * d, tickY, s.bodyRect.left + 12f * d, tickY + 1.2f * d, s.decorPaint);
            canvas.drawRect(s.bodyRect.left + 13.5f * d, tickY, s.bodyRect.left + 15.5f * d, tickY + 1.2f * d, s.decorPaint);
        } else {
            canvas.drawRect(s.bodyRect.right - 15.5f * d, tickY, s.bodyRect.right - 13.5f * d, tickY + 1.2f * d, s.decorPaint);
            canvas.drawRect(s.bodyRect.right - 12f * d, tickY, s.bodyRect.right - 9f * d, tickY + 1.2f * d, s.decorPaint);
        }

        canvas.restoreToCount(save);
    }

    /**
     * Retro blocky 3D bevel highlight/shadow strictly along the outer 3.5dp perimeter (text-safe).
     */
    private static void drawMinecraftFinish(Canvas canvas, RenderScratch s, int resolvedAccent, int alpha, float d) {
        if (s.bodyRect.width() < 28f * d || s.bodyRect.height() < 20f * d) {
            return;
        }
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);

        float band = 2.0f * d;
        float aFactor = alpha / 255f;
        // Top & left bright pixel bevel
        s.decorPaint.setShader(null);
        s.decorPaint.setColor(ColorUtils.setAlphaComponent(
                ColorUtils.blendARGB(resolvedAccent, 0xFFFFFFFF, 0.55f),
                Math.round(0x52 * aFactor)));
        s.tempRectF.set(s.bodyRect.left, s.bodyRect.top, s.bodyRect.right, s.bodyRect.top + band);
        canvas.drawRect(s.tempRectF, s.decorPaint);
        s.tempRectF.set(s.bodyRect.left, s.bodyRect.top + band, s.bodyRect.left + band, s.bodyRect.bottom);
        canvas.drawRect(s.tempRectF, s.decorPaint);

        // Bottom & right dark pixel shadow bevel
        s.decorPaint.setColor(ColorUtils.setAlphaComponent(0xFF000000, Math.round(0x4C * aFactor)));
        s.tempRectF.set(s.bodyRect.left, s.bodyRect.bottom - band, s.bodyRect.right, s.bodyRect.bottom);
        canvas.drawRect(s.tempRectF, s.decorPaint);
        s.tempRectF.set(s.bodyRect.right - band, s.bodyRect.top + band, s.bodyRect.right, s.bodyRect.bottom - band);
        canvas.drawRect(s.tempRectF, s.decorPaint);

        canvas.restoreToCount(save);
    }

    /**
     * Sleek top & bottom edge neon scanlines strictly outside the vertical text safe zone.
     */
    /** Repeatable pseudo-random value in [0, 1), so the pattern stays still between redraws. */
    private static float noise(int seed) {
        int h = seed * 0x27D4EB2D;
        h = (h ^ (h >>> 15)) * 0x85EBCA6B;
        return ((h ^ (h >>> 13)) & 0xFFFF) / 65536f;
    }

    /** White text needs a much fainter pattern behind it than dark text does. */
    private static boolean hasLightText(NexusBubbleStyle style, int resolvedAccent) {
        NexusBubbleStyle.TextColors colors = style.resolveTextColors(0, false);
        // Without a color of its own the bubble follows the theme; its accent is light on dark themes.
        return ColorUtils.calculateLuminance(colors != null ? colors.textColor : resolvedAccent) > 0.45;
    }

    /** On vivid fills the text has little contrast to spare, so the pattern behind it gets fainter. */
    private static float patternStrength(NexusBubbleStyle style) {
        NexusBubbleStyle.TextColors colors = style.resolveTextColors(0, false);
        if (colors == null || style.fillType == NexusBubbleStyle.FILL_TRANSPARENT_GLASS) {
            return 1f;
        }
        int second = style.fillType == NexusBubbleStyle.FILL_GRADIENT ? style.fillColor2 : style.fillColor1;
        double contrast = Math.min(ColorUtils.calculateContrast(colors.textColor, style.fillColor1 | 0xFF000000),
                ColorUtils.calculateContrast(colors.textColor, second | 0xFF000000));
        return (float) Math.max(0.28, Math.min(1.0, (contrast - 3.5) / 7.0));
    }

    /** Faint stars across the whole bubble with a dim crescent in the corner above the time. */
    private static void drawStarrySkyFinish(Canvas canvas, RenderScratch s, int resolvedAccent, boolean lightText, int alpha, float d) {
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);
        float aFactor = alpha / 255f;

        s.decorPaint.setShader(null);
        float cell = 21f * d;
        int cols = Math.min(24, (int) Math.ceil(s.bodyRect.width() / cell));
        int rows = Math.min(40, (int) Math.ceil(s.bodyRect.height() / cell));
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                int seed = row * 131 + col * 17 + 7;
                float x = s.bodyRect.left + (col + noise(seed)) * cell;
                float y = s.bodyRect.top + (row + noise(seed + 1)) * cell;
                float size = noise(seed + 2);
                int starAlpha = Math.round((0x30 + 0x28 * noise(seed + 3)) * aFactor);
                s.decorPaint.setColor(ColorUtils.setAlphaComponent(lightText ? 0xFFFFFFFF : resolvedAccent, starAlpha));
                canvas.drawCircle(x, y, (0.45f + 0.55f * size * size) * d, s.decorPaint);
            }
        }

        if (s.bodyRect.width() >= 44f * d && s.bodyRect.height() >= 26f * d) {
            float moonR = Math.min(9f * d, s.bodyRect.height() * 0.24f);
            float mx = s.bodyRect.right - moonR - 6f * d;
            float my = s.bodyRect.top + moonR + 4f * d;
            s.decorPath.rewind();
            s.tempRectF.set(mx - moonR, my - moonR, mx + moonR, my + moonR);
            s.decorPath.arcTo(s.tempRectF, 50f, 230f, true);
            s.decorPath.quadTo(mx - moonR * 0.75f, my + moonR * 0.05f,
                    mx + moonR * 0.6428f, my + moonR * 0.766f);
            s.decorPath.close();
            s.decorPaint.setColor(ColorUtils.setAlphaComponent(resolvedAccent, Math.round(0x3C * aFactor)));
            canvas.drawPath(s.decorPath, s.decorPaint);
            drawFourPointStar(canvas, s, s.bodyRect.left + 15f * d, s.bodyRect.top + 4.2f * d, 2.4f * d,
                    ColorUtils.setAlphaComponent(resolvedAccent, Math.round(0xCC * aFactor)));
        }
        canvas.restoreToCount(save);
    }

    /** Two soft wave crests along the bottom edge and a few air bubbles on the right. */
    private static void drawWavesFinish(Canvas canvas, RenderScratch s, int resolvedAccent, boolean lightText, int alpha, float d) {
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);
        float aFactor = alpha / 255f;
        float waveH = Math.min(9f * d, s.bodyRect.height() * 0.26f);
        float strength = lightText ? 0.55f : 1f;

        s.decorPaint.setShader(null);
        for (int layer = 0; layer < 2; layer++) {
            float crest = s.bodyRect.bottom - waveH * (layer == 0 ? 1.15f : 0.68f);
            float swing = waveH * 0.52f;
            float half = (layer == 0 ? 17f : 13f) * d;
            float x = s.bodyRect.left - (layer == 0 ? 6f : 15f) * d;
            s.decorPath.rewind();
            s.decorPath.moveTo(x, s.bodyRect.bottom + d);
            s.decorPath.lineTo(x, crest);
            boolean up = true;
            while (x < s.bodyRect.right) {
                s.decorPath.quadTo(x + half * 0.5f, crest + (up ? -swing : swing), x + half, crest);
                x += half;
                up = !up;
            }
            s.decorPath.lineTo(x, s.bodyRect.bottom + d);
            s.decorPath.close();
            s.decorPaint.setColor(ColorUtils.setAlphaComponent(resolvedAccent, Math.round((layer == 0 ? 0x1E : 0x2C) * strength * aFactor)));
            canvas.drawPath(s.decorPath, s.decorPaint);
        }

        if (s.bodyRect.width() >= 40f * d && s.bodyRect.height() >= 26f * d) {
            s.decorStrokePaint.setShader(null);
            s.decorStrokePaint.setStrokeWidth(0.8f * d);
            s.decorStrokePaint.setColor(ColorUtils.setAlphaComponent(resolvedAccent, Math.round(0x34 * strength * aFactor)));
            canvas.drawCircle(s.bodyRect.right - 9f * d, s.bodyRect.top + 8f * d, 2.1f * d, s.decorStrokePaint);
            canvas.drawCircle(s.bodyRect.right - 14f * d, s.bodyRect.top + 4.6f * d, 1.2f * d, s.decorStrokePaint);
        }
        canvas.restoreToCount(save);
    }

    /** Rainbow film: the hue travels diagonally, starting from the accent color. */
    private static void drawIridescentFinish(Canvas canvas, RenderScratch s, int resolvedAccent, boolean lightText, int alpha, float d) {
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);
        float aFactor = alpha / 255f;

        LinearGradient film = s.getIridescentGradient(resolvedAccent);
        s.shaderMatrix.reset();
        s.shaderMatrix.setScale(190f * d, 1f);
        s.shaderMatrix.postRotate(28f);
        s.shaderMatrix.postTranslate(s.bodyRect.left, s.bodyRect.top);
        film.setLocalMatrix(s.shaderMatrix);
        s.decorPaint.setShader(film);
        s.decorPaint.setColor(0xFFFFFFFF);
        s.decorPaint.setAlpha(Math.round((lightText ? 0x24 : 0x52) * aFactor));
        s.tempRectF.set(s.bodyRect);
        s.tempRectF.inset(-6f * d, 0f);
        canvas.drawRect(s.tempRectF, s.decorPaint);
        s.decorPaint.setShader(null);

        // Slanted reflections, like on foil
        float slant = s.bodyRect.height() * 0.55f;
        s.decorPaint.setColor(ColorUtils.setAlphaComponent(0xFFFFFFFF, Math.round((lightText ? 0x12 : 0x3A) * aFactor)));
        for (float x = s.bodyRect.left + 26f * d; x < s.bodyRect.right + slant; x += 92f * d) {
            for (int band = 0; band < 2; band++) {
                float left = x + band * 13f * d;
                float width = (band == 0 ? 8f : 2.6f) * d;
                s.decorPath.rewind();
                s.decorPath.moveTo(left, s.bodyRect.top);
                s.decorPath.lineTo(left + width, s.bodyRect.top);
                s.decorPath.lineTo(left + width - slant, s.bodyRect.bottom);
                s.decorPath.lineTo(left - slant, s.bodyRect.bottom);
                s.decorPath.close();
                canvas.drawPath(s.decorPath, s.decorPaint);
            }
        }
        canvas.restoreToCount(save);
    }

    /** Heat rising from the bottom edge with sparks that fade towards the top. */
    private static void drawEmbersFinish(Canvas canvas, RenderScratch s, int resolvedAccent, int alpha, float d) {
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);
        float aFactor = alpha / 255f;
        float heatH = Math.min(20f * d, s.bodyRect.height() * 0.55f);

        LinearGradient heat = s.getEmberGradient(resolvedAccent);
        s.shaderMatrix.reset();
        s.shaderMatrix.setScale(1f, Math.max(1f, heatH));
        s.shaderMatrix.postTranslate(0f, s.bodyRect.bottom - heatH);
        heat.setLocalMatrix(s.shaderMatrix);
        s.decorPaint.setShader(heat);
        s.decorPaint.setColor(0xFFFFFFFF);
        s.decorPaint.setAlpha(Math.round(0x48 * aFactor));
        s.tempRectF.set(s.bodyRect.left - 6f * d, s.bodyRect.bottom - heatH, s.bodyRect.right + 6f * d, s.bodyRect.bottom);
        canvas.drawRect(s.tempRectF, s.decorPaint);
        s.decorPaint.setShader(null);

        float sparkH = Math.min(46f * d, s.bodyRect.height());
        float step = 13f * d;
        int count = Math.min(48, (int) (s.bodyRect.width() / step));
        for (int i = 0; i < count; i++) {
            float rise = noise(i * 23 + 5);
            float x = s.bodyRect.left + (i + noise(i * 23 + 6)) * step;
            float y = s.bodyRect.bottom - 2f * d - rise * sparkH;
            // Bright only in the margin under the text
            boolean behindText = y < s.bodyRect.bottom - 4.5f * d;
            int sparkAlpha = Math.round((1f - rise) * (behindText ? 0x48 : 0xC0) * aFactor);
            s.decorPaint.setColor(ColorUtils.setAlphaComponent(resolvedAccent, sparkAlpha));
            canvas.drawCircle(x, y, (0.6f + 0.8f * (1f - rise)) * d, s.decorPaint);
        }
        canvas.restoreToCount(save);
    }

    private static void drawNeonScanFinish(Canvas canvas, RenderScratch s, int resolvedAccent, int alpha, float d) {
        if (s.bodyRect.width() < 28f * d || s.bodyRect.height() < 20f * d) {
            return;
        }
        int save = canvas.save();
        canvas.clipPath(s.bubblePath);

        float aFactor = alpha / 255f;
        float barH = 1.4f * d;
        float padX = Math.min(12f * d, s.bodyRect.width() * 0.22f);
        float topY = s.bodyRect.top + 1.8f * d;
        float botY = s.bodyRect.bottom - 3.2f * d;

        s.decorPaint.setShader(null);
        s.decorPaint.setColor(ColorUtils.setAlphaComponent(resolvedAccent, Math.round(0xB8 * aFactor)));
        s.tempRectF.set(s.bodyRect.left + padX, topY, s.bodyRect.right - padX, topY + barH);
        canvas.drawRoundRect(s.tempRectF, barH * 0.5f, barH * 0.5f, s.decorPaint);

        s.decorPaint.setColor(ColorUtils.setAlphaComponent(resolvedAccent, Math.round(0x7A * aFactor)));
        s.tempRectF.set(s.bodyRect.left + padX * 1.4f, botY, s.bodyRect.right - padX * 1.4f, botY + barH);
        canvas.drawRoundRect(s.tempRectF, barH * 0.5f, barH * 0.5f, s.decorPaint);

        canvas.restoreToCount(save);
    }

    @Nullable
    static Bitmap getCachedBitmap(@Nullable String assetName) {
        if (assetName == null || assetName.isEmpty()) {
            return null;
        }
        final int generation;
        synchronized (CACHE_LOCK) {
            Bitmap cached = BITMAP_CACHE.get(assetName);
            if (cached != null && !cached.isRecycled()) {
                return cached;
            }
            if (MISSING_ASSETS.contains(assetName)) {
                return null;
            }
            if (!IN_FLIGHT_LOADS.add(assetName)) {
                return null;
            }
            generation = cacheGeneration;
        }
        enqueueAssetDecode(assetName, generation);
        return null;
    }

    private static void enqueueAssetDecode(@NonNull String assetName, int generation) {
        Runnable task = () -> {
            Bitmap decoded = null;
            try {
                File file = NexusBubbleConfig.resolveAssetFile(assetName);
                if (file != null && file.isFile()) {
                    decoded = decodeBoundedBitmap(file, NexusBubbleConfig.MAX_ASSET_DIMENSION_PX);
                }
            } catch (Throwable ignored) {
                decoded = null;
            }
            boolean loaded = false;
            synchronized (CACHE_LOCK) {
                IN_FLIGHT_LOADS.remove(assetName);
                if (generation != cacheGeneration) {
                    if (decoded != null && !decoded.isRecycled()) {
                        decoded.recycle();
                    }
                    return;
                }
                if (decoded != null && !decoded.isRecycled()) {
                    MISSING_ASSETS.remove(assetName);
                    BITMAP_CACHE.put(assetName, decoded);
                    loaded = true;
                } else {
                    recordMissingAssetLocked(assetName);
                }
            }
            if (loaded) {
                notifyAssetLoaded();
            }
        };
        if (Utilities.globalQueue != null) {
            Utilities.globalQueue.postRunnable(task);
        } else {
            synchronized (CACHE_LOCK) {
                IN_FLIGHT_LOADS.remove(assetName);
            }
        }
    }

    private static void recordMissingAssetLocked(@NonNull String assetName) {
        MISSING_ASSETS.remove(assetName);
        while (MISSING_ASSETS.size() >= MAX_MISSING_ASSETS) {
            Iterator<String> it = MISSING_ASSETS.iterator();
            if (!it.hasNext()) {
                break;
            }
            it.next();
            it.remove();
        }
        MISSING_ASSETS.add(assetName);
    }

    private static void notifyAssetLoaded() {
        if (!NOTIFY_PENDING.compareAndSet(false, true)) {
            return;
        }
        try {
            AndroidUtilities.runOnUIThread(() -> {
                NOTIFY_PENDING.set(false);
                try {
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.didSetNewTheme, false);
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
            NOTIFY_PENDING.set(false);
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
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = NexusBubbleConfig.calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (bmp == null) {
                return null;
            }
            if (bmp.getWidth() > maxDim || bmp.getHeight() > maxDim) {
                Bitmap scaled = NexusBubbleConfig.scaleDownIfNeeded(bmp, maxDim);
                if (scaled != bmp && !bmp.isRecycled()) {
                    bmp.recycle();
                }
                return scaled;
            }
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int applyAlpha(int argb, int alpha255) {
        int origA = Color.alpha(argb);
        int combinedA = Math.max(0, Math.min(255, Math.round((origA * alpha255) / 255f)));
        return ColorUtils.setAlphaComponent(argb, combinedA);
    }
}
