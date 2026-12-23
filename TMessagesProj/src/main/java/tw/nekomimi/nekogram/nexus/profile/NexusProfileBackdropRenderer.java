package tw.nekomimi.nekogram.nexus.profile;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;

/**
 * Offscreen renderer for Nexus Profile Studio backdrops and Liquid Glass card/button surfaces.
 * Produces compact, GPU-upscaled bitmaps with CENTER_CROP scaling, stack blur, dim veil,
 * and enhanced frosted/tinted {@code sectionsBitmap} for {@code ProfileBackdrop}.
 */
public final class NexusProfileBackdropRenderer {

    private static final int MAX_RENDER_LONG_SIDE_SHARP = 960;
    private static final int MAX_RENDER_LONG_SIDE_SOFT = 640;
    private static final int MAX_RENDER_LONG_SIDE_BLURRED = 420;
    private static final int MAX_SECTIONS_LONG_SIDE = 360;
    private static final float[] SHEEN_POSITIONS = new float[]{0f, 0.42f, 1f};
    private static final float[] RIM_POSITIONS = new float[]{0f, 0.5f, 1f};

    private static final ThreadLocal<SheenScratch> SHEEN_SCRATCH = new ThreadLocal<SheenScratch>() {
        @Override
        protected SheenScratch initialValue() {
            return new SheenScratch();
        }
    };

    private static final class SheenScratch {
        final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF insetRect = new RectF();
        final Path roundRectPath = new Path();
        final float[] roundRectRadii = new float[8];
        final int[] sheenColors = new int[3];
        final int[] rimColors = new int[3];
        final Matrix shaderMatrix = new Matrix();

        @Nullable
        LinearGradient sheenGradient;
        @Nullable
        LinearGradient rimGradient;
        int cachedGlassStrength = Integer.MIN_VALUE;
        int cachedAccentColor;
        boolean cachedAdaptiveButtons;
        boolean cachedIsLightBackdrop;

        SheenScratch() {
            strokePaint.setStyle(Paint.Style.STROKE);
        }

        void ensureGradients(int liquidGlassStrength, @ColorInt int accentColor,
                             boolean adaptiveButtons, boolean isLightBackdrop) {
            if (sheenGradient != null && rimGradient != null
                    && cachedGlassStrength == liquidGlassStrength
                    && cachedAccentColor == accentColor
                    && cachedAdaptiveButtons == adaptiveButtons
                    && cachedIsLightBackdrop == isLightBackdrop) {
                return;
            }
            cachedGlassStrength = liquidGlassStrength;
            cachedAccentColor = accentColor;
            cachedAdaptiveButtons = adaptiveButtons;
            cachedIsLightBackdrop = isLightBackdrop;

            float strength = Math.max(0f, Math.min(1f, liquidGlassStrength / 100f));
            sheenColors[0] = ColorUtils.setAlphaComponent(
                    adaptiveButtons ? ColorUtils.blendARGB(Color.WHITE, accentColor, 0.18f) : Color.WHITE,
                    Math.round((isLightBackdrop ? 0x42 : 0x2A) * strength));
            sheenColors[1] = ColorUtils.setAlphaComponent(
                    Color.WHITE,
                    Math.round((isLightBackdrop ? 0x12 : 0x08) * strength));
            sheenColors[2] = ColorUtils.setAlphaComponent(
                    adaptiveButtons ? accentColor : Color.WHITE,
                    Math.round((isLightBackdrop ? 0x14 : 0x18) * strength));
            sheenGradient = new LinearGradient(
                    0f, 0f, 0f, 1f,
                    sheenColors,
                    SHEEN_POSITIONS,
                    Shader.TileMode.CLAMP);

            rimColors[0] = NexusPaletteExtractor.computeGlassRimTopColor(
                    accentColor, isLightBackdrop, liquidGlassStrength, adaptiveButtons);
            rimColors[1] = ColorUtils.setAlphaComponent(Color.WHITE, Math.round(0x10 * strength));
            rimColors[2] = NexusPaletteExtractor.computeGlassRimBottomColor(
                    accentColor, isLightBackdrop, liquidGlassStrength, adaptiveButtons);
            rimGradient = new LinearGradient(
                    0f, 0f, 0f, 1f,
                    rimColors,
                    RIM_POSITIONS,
                    Shader.TileMode.CLAMP);
        }
    }

    public static final class RenderOutput {
        @NonNull public final Bitmap backdropBitmap;
        @NonNull public final Bitmap sectionsBitmap;
        @Nullable public final Bitmap cardSectionsBitmap;
        @Nullable public final NexusPaletteExtractor.ZoneLightness zoneLightness;

        public RenderOutput(@NonNull Bitmap backdropBitmap, @NonNull Bitmap sectionsBitmap) {
            this(backdropBitmap, sectionsBitmap, null, null);
        }

        public RenderOutput(
                @NonNull Bitmap backdropBitmap,
                @NonNull Bitmap sectionsBitmap,
                @Nullable Bitmap cardSectionsBitmap,
                @Nullable NexusPaletteExtractor.ZoneLightness zoneLightness) {
            this.backdropBitmap = backdropBitmap;
            this.sectionsBitmap = sectionsBitmap;
            this.cardSectionsBitmap = cardSectionsBitmap;
            this.zoneLightness = zoneLightness;
        }
    }

    private NexusProfileBackdropRenderer() {
    }

    @NonNull
    public static RenderOutput renderCustomImage(
            @NonNull Bitmap source,
            int targetWidth,
            int targetHeight,
            int blurRadius,
            int dimAlphaPercent,
            int liquidGlassStrength,
            @ColorInt int accentColor,
            boolean adaptiveButtons,
            boolean isLightBackdrop) {
        return renderCustomImage(
                source, targetWidth, targetHeight, targetHeight,
                NexusProfileConfig.BackdropCoverage.HEADER_ONLY,
                blurRadius, dimAlphaPercent,
                NexusProfileConfig.DEFAULT_BODY_BLUR_RADIUS,
                NexusProfileConfig.DEFAULT_BODY_DIM_ALPHA,
                liquidGlassStrength,
                NexusProfileConfig.DEFAULT_CARD_OPACITY,
                NexusProfileConfig.CardGlassTone.AUTO,
                NexusPaletteExtractor.DEFAULT_PRIMARY,
                NexusPaletteExtractor.DEFAULT_SECONDARY,
                accentColor, adaptiveButtons, isLightBackdrop);
    }

    @NonNull
    public static RenderOutput renderCustomImage(
            @NonNull Bitmap source,
            int targetWidth,
            int targetHeight,
            int headerHeightPx,
            @NonNull NexusProfileConfig.BackdropCoverage coverage,
            int blurRadius,
            int dimAlphaPercent,
            int bodyBlurRadius,
            int bodyDimAlphaPercent,
            int liquidGlassStrength,
            int cardOpacityPercent,
            @NonNull NexusProfileConfig.CardGlassTone cardTone,
            @ColorInt int primaryColor,
            @ColorInt int secondaryColor,
            @ColorInt int accentColor,
            boolean adaptiveButtons,
            boolean isLightBackdrop) {
        return renderInternal(
                source, null, targetWidth, targetHeight, headerHeightPx, coverage,
                blurRadius, dimAlphaPercent, bodyBlurRadius, bodyDimAlphaPercent,
                liquidGlassStrength, cardOpacityPercent, cardTone,
                primaryColor, secondaryColor, accentColor, adaptiveButtons, isLightBackdrop);
    }

    @NonNull
    public static RenderOutput renderPreset(
            @NonNull NexusProfileConfig.BackdropMode preset,
            int targetWidth,
            int targetHeight,
            int blurRadius,
            int dimAlphaPercent,
            int liquidGlassStrength,
            @ColorInt int accentColor,
            boolean adaptiveButtons,
            boolean isLightBackdrop) {
        return renderPreset(
                preset, targetWidth, targetHeight, targetHeight,
                NexusProfileConfig.BackdropCoverage.HEADER_ONLY,
                blurRadius, dimAlphaPercent,
                NexusProfileConfig.DEFAULT_BODY_BLUR_RADIUS,
                NexusProfileConfig.DEFAULT_BODY_DIM_ALPHA,
                liquidGlassStrength,
                NexusProfileConfig.DEFAULT_CARD_OPACITY,
                NexusProfileConfig.CardGlassTone.AUTO,
                preset.defaultPrimary,
                preset.defaultSecondary,
                accentColor, adaptiveButtons, isLightBackdrop);
    }

    @NonNull
    public static RenderOutput renderPreset(
            @NonNull NexusProfileConfig.BackdropMode preset,
            int targetWidth,
            int targetHeight,
            int headerHeightPx,
            @NonNull NexusProfileConfig.BackdropCoverage coverage,
            int blurRadius,
            int dimAlphaPercent,
            int bodyBlurRadius,
            int bodyDimAlphaPercent,
            int liquidGlassStrength,
            int cardOpacityPercent,
            @NonNull NexusProfileConfig.CardGlassTone cardTone,
            @ColorInt int primaryColor,
            @ColorInt int secondaryColor,
            @ColorInt int accentColor,
            boolean adaptiveButtons,
            boolean isLightBackdrop) {
        return renderInternal(
                null, preset, targetWidth, targetHeight, headerHeightPx, coverage,
                blurRadius, dimAlphaPercent, bodyBlurRadius, bodyDimAlphaPercent,
                liquidGlassStrength, cardOpacityPercent, cardTone,
                primaryColor, secondaryColor, accentColor, adaptiveButtons, isLightBackdrop);
    }

    @NonNull
    private static RenderOutput renderInternal(
            @Nullable Bitmap source,
            @Nullable NexusProfileConfig.BackdropMode preset,
            int targetWidth,
            int targetHeight,
            int headerHeightPx,
            @NonNull NexusProfileConfig.BackdropCoverage coverage,
            int blurRadius,
            int dimAlphaPercent,
            int bodyBlurRadius,
            int bodyDimAlphaPercent,
            int liquidGlassStrength,
            int cardOpacityPercent,
            @NonNull NexusProfileConfig.CardGlassTone cardTone,
            @ColorInt int primaryColor,
            @ColorInt int secondaryColor,
            @ColorInt int accentColor,
            boolean adaptiveButtons,
            boolean isLightBackdrop) {
        int workBlurKey = coverage == NexusProfileConfig.BackdropCoverage.HEADER_ONLY
                ? blurRadius
                : Math.min(blurRadius, bodyBlurRadius);
        int[] dims = computeWorkingSize(targetWidth, targetHeight, workBlurKey);
        int bw = dims[0];
        int bh = dims[1];

        int safeTargetH = Math.max(1, targetHeight);
        int scaledHeaderH = coverage == NexusProfileConfig.BackdropCoverage.HEADER_ONLY
                ? bh
                : Math.max(1, Math.min(bh, Math.round(bh * (Math.max(1, headerHeightPx) / (float) safeTargetH))));

        Bitmap backdrop = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(backdrop);

        if (coverage == NexusProfileConfig.BackdropCoverage.HEADER_ONLY) {
            drawSourceOrPreset(canvas, source, preset, bw, bh);
            int scaledBlur = scaleBlurRadius(blurRadius, bw, bh, targetWidth, targetHeight);
            if (scaledBlur > 0) {
                safeStackBlur(backdrop, preset != null ? Math.max(2, scaledBlur) : scaledBlur);
            }
            applyDimOverlay(canvas, bw, bh, dimAlphaPercent);
            applyTopStatusScrim(canvas, bw, bh, isLightBackdrop);
        } else if (coverage == NexusProfileConfig.BackdropCoverage.FULL_PROFILE) {
            drawSourceOrPreset(canvas, source, preset, bw, bh);
            int bodyScaledBlur = scaleBlurRadius(bodyBlurRadius, bw, bh, targetWidth, targetHeight);
            if (bodyScaledBlur > 0) {
                safeStackBlur(backdrop, preset != null ? Math.max(2, bodyScaledBlur) : bodyScaledBlur);
            }
            applyDimOverlay(canvas, bw, bh, bodyDimAlphaPercent, true);

            Bitmap headerLayer = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas headerCanvas = new Canvas(headerLayer);
            drawSourceOrPreset(headerCanvas, source, preset, bw, bh);
            int headerScaledBlur = scaleBlurRadius(blurRadius, bw, bh, targetWidth, targetHeight);
            if (headerScaledBlur > 0) {
                safeStackBlur(headerLayer, preset != null ? Math.max(2, headerScaledBlur) : headerScaledBlur);
            }
            applyDimOverlay(headerCanvas, bw, bh, dimAlphaPercent, false);

            int feather = Math.max(12, Math.min(bh / 4, Math.round(scaledHeaderH * 0.28f)));
            int bandStart = Math.max(0, scaledHeaderH - feather);
            int bandEnd = Math.min(bh, scaledHeaderH + feather);
            applyBottomAlphaMask(headerLayer, bw, bh, bandStart, bandEnd);
            canvas.drawBitmap(headerLayer, 0f, 0f, null);
            applyTopStatusScrim(canvas, bw, scaledHeaderH, isLightBackdrop);
        } else {
            // HEADER_PLUS_BLUR_BODY: soft blurred/tinted gradient body with sharp feathered header art
            drawSourceOrPreset(canvas, source, preset, bw, bh);
            int effectiveBodyBlur = Math.max(18, bodyBlurRadius);
            int bodyScaledBlur = scaleBlurRadius(effectiveBodyBlur, bw, bh, targetWidth, targetHeight);
            safeStackBlur(backdrop, Math.max(12, bodyScaledBlur));
            Paint bodyGrad = new Paint(Paint.DITHER_FLAG);
            bodyGrad.setShader(new LinearGradient(
                    0f, 0f, 0f, bh,
                    new int[]{
                            ColorUtils.setAlphaComponent(primaryColor, 0x33),
                            ColorUtils.setAlphaComponent(ColorUtils.blendARGB(primaryColor, secondaryColor, 0.55f), 0x8A),
                            ColorUtils.setAlphaComponent(ColorUtils.blendARGB(secondaryColor, Color.BLACK, 0.32f), 0xC8)
                    },
                    new float[]{0f, 0.45f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, bw, bh, bodyGrad);
            applyDimOverlay(canvas, bw, bh, bodyDimAlphaPercent, true);

            int feather = Math.max(16, Math.min(bh / 4, Math.round(scaledHeaderH * 0.35f)));
            int headerLayerH = Math.min(bh, scaledHeaderH + feather);
            Bitmap headerLayer = Bitmap.createBitmap(bw, headerLayerH, Bitmap.Config.ARGB_8888);
            Canvas headerCanvas = new Canvas(headerLayer);
            drawSourceOrPreset(headerCanvas, source, preset, bw, headerLayerH);
            int headerScaledBlur = scaleBlurRadius(blurRadius, bw, bh, targetWidth, targetHeight);
            if (headerScaledBlur > 0) {
                safeStackBlur(headerLayer, preset != null ? Math.max(2, headerScaledBlur) : headerScaledBlur);
            }
            applyDimOverlay(headerCanvas, bw, headerLayerH, dimAlphaPercent, false);
            applyBottomAlphaMask(headerLayer, bw, headerLayerH, Math.max(0, scaledHeaderH - feather), headerLayerH);
            canvas.drawBitmap(headerLayer, 0f, 0f, null);
            applyTopStatusScrim(canvas, bw, scaledHeaderH, isLightBackdrop);
        }

        NexusPaletteExtractor.ZoneLightness zones = NexusPaletteExtractor.analyzeZones(
                backdrop, scaledHeaderH, bh, cardOpacityPercent, cardTone,
                primaryColor, secondaryColor, accentColor, isLightBackdrop);

        Bitmap sections = buildSectionsBitmap(
                backdrop, bw, bh, liquidGlassStrength, accentColor, adaptiveButtons, isLightBackdrop);
        Bitmap cardSections = buildCardSectionsBitmap(
                backdrop, bw, bh, liquidGlassStrength, cardOpacityPercent, cardTone,
                primaryColor, accentColor, zones.cardSurfaceLight);
        return new RenderOutput(backdrop, sections, cardSections, zones);
    }

    private static void drawSourceOrPreset(
            @NonNull Canvas canvas,
            @Nullable Bitmap source,
            @Nullable NexusProfileConfig.BackdropMode preset,
            int bw,
            int bh) {
        if (source != null && !source.isRecycled()) {
            drawCenterCrop(canvas, source, bw, bh);
        } else {
            NexusProfileConfig.BackdropMode safePreset = (preset != null && preset.isPreset())
                    ? preset
                    : NexusProfileConfig.BackdropMode.PRESET_AURORA;
            drawPresetMesh(canvas, safePreset, bw, bh);
        }
    }

    private static void applyTopStatusScrim(@NonNull Canvas canvas, int width, int height, boolean isLightBackdrop) {
        if (width <= 0 || height <= 0) {
            return;
        }
        int scrimH = Math.max(1, Math.min(height, Math.round(height * 0.24f)));
        int topColor = isLightBackdrop ? 0x1AFFFFFF : 0x24000000;
        Paint p = new Paint(Paint.DITHER_FLAG);
        p.setShader(new LinearGradient(
                0f, 0f, 0f, scrimH,
                new int[]{topColor, 0x00000000},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, width, scrimH, p);
    }

    private static void applyBottomAlphaMask(@NonNull Bitmap layer, int width, int height, int fadeStartY, int fadeEndY) {
        if (width <= 0 || height <= 0 || fadeEndY <= fadeStartY) {
            return;
        }
        Canvas maskCanvas = new Canvas(layer);
        Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        maskPaint.setShader(new LinearGradient(
                0f, fadeStartY, 0f, fadeEndY,
                new int[]{0xFFFFFFFF, 0x00FFFFFF},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        maskCanvas.drawRect(0f, 0f, width, height, maskPaint);
    }

    /**
     * Draws a multi-stop luminous mesh gradient for one of the built-in Nexus Profile Studio presets.
     */
    public static void drawPresetMesh(
            @NonNull Canvas canvas,
            @NonNull NexusProfileConfig.BackdropMode preset,
            int width,
            int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        int[] c = preset.gradientColors;
        int c0 = c.length > 0 ? c[0] : NexusPaletteExtractor.DEFAULT_PRIMARY;
        int c1 = c.length > 1 ? c[1] : c0;
        int c2 = c.length > 2 ? c[2] : c1;
        int c3 = c.length > 3 ? c[3] : c2;

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        paint.setShader(new LinearGradient(
                0f, 0f, width * 0.85f, height,
                new int[]{c0, c1, c3},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, width, height, paint);

        // Upper luminous aurora / silk orb
        float r1 = Math.max(width, height) * 0.62f;
        paint.setShader(new RadialGradient(
                width * 0.22f, height * 0.18f, r1,
                new int[]{ColorUtils.setAlphaComponent(c2, 0xCC), ColorUtils.setAlphaComponent(c2, 0x00)},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, width, height, paint);

        // Lower counter-glow orb
        float r2 = Math.max(width, height) * 0.58f;
        paint.setShader(new RadialGradient(
                width * 0.82f, height * 0.68f, r2,
                new int[]{ColorUtils.setAlphaComponent(c3, 0xB8), ColorUtils.setAlphaComponent(c3, 0x00)},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, width, height, paint);

        // Subtle diagonal liquid-glass light ribbon
        paint.setShader(new LinearGradient(
                width * 0.1f, height * 0.05f, width * 0.9f, height * 0.45f,
                new int[]{0x00FFFFFF, preset.defaultLight ? 0x38FFFFFF : 0x1EFFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.48f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, width, height, paint);
    }

    /**
     * Draws a translucent Liquid Glass specular sheen and crisp top/bottom rim on a rounded card or button.
     */
    public static void drawLiquidGlassSheen(
            @NonNull Canvas canvas,
            @NonNull RectF rect,
            float topRadius,
            float bottomRadius,
            float alpha,
            int liquidGlassStrength,
            @ColorInt int accentColor,
            boolean adaptiveButtons,
            boolean isLightBackdrop) {
        if (alpha <= 0.01f || liquidGlassStrength <= 0 || rect.width() <= 1f || rect.height() <= 1f) {
            return;
        }
        float clampedAlpha = Math.max(0f, Math.min(1f, alpha));
        float strength = Math.max(0f, Math.min(1f, liquidGlassStrength / 100f));
        if (clampedAlpha * strength <= 0.01f) {
            return;
        }
        SheenScratch s = SHEEN_SCRATCH.get();
        if (s == null) {
            return;
        }
        s.ensureGradients(liquidGlassStrength, accentColor, adaptiveButtons, isLightBackdrop);
        if (s.sheenGradient == null || s.rimGradient == null) {
            return;
        }

        int alphaInt = Math.max(0, Math.min(255, Math.round(clampedAlpha * 255f)));
        s.shaderMatrix.setScale(1f, rect.height());
        s.shaderMatrix.postTranslate(0f, rect.top);

        s.sheenGradient.setLocalMatrix(s.shaderMatrix);
        s.sheenPaint.setShader(s.sheenGradient);
        s.sheenPaint.setAlpha(alphaInt);
        drawRoundRectShape(canvas, rect, topRadius, bottomRadius, s.sheenPaint, s);

        float strokeWidth = Math.max(1f, AndroidUtilities.dpf2(0.85f));
        s.rimGradient.setLocalMatrix(s.shaderMatrix);
        s.strokePaint.setStrokeWidth(strokeWidth);
        s.strokePaint.setShader(s.rimGradient);
        s.strokePaint.setAlpha(alphaInt);

        float halfStroke = strokeWidth * 0.5f;
        s.insetRect.set(
                rect.left + halfStroke,
                rect.top + halfStroke,
                rect.right - halfStroke,
                rect.bottom - halfStroke);
        if (s.insetRect.width() > 0f && s.insetRect.height() > 0f) {
            drawRoundRectShape(canvas, s.insetRect,
                    Math.max(0f, topRadius - halfStroke),
                    Math.max(0f, bottomRadius - halfStroke),
                    s.strokePaint,
                    s);
        }
    }

    @NonNull
    private static Bitmap buildSectionsBitmap(
            @NonNull Bitmap backdrop,
            int bw,
            int bh,
            int liquidGlassStrength,
            @ColorInt int accentColor,
            boolean adaptiveButtons,
            boolean isLightBackdrop) {
        float strength = Math.max(0f, Math.min(1f, liquidGlassStrength / 100f));
        int[] secDims = computeScaledSize(bw, bh, MAX_SECTIONS_LONG_SIDE);
        int sw = secDims[0];
        int sh = secDims[1];
        Bitmap sections = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sections);

        // Enhance saturation & adjust brightness so cards/buttons clearly separate from the backdrop
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(1.12f + 0.34f * strength);
        ColorMatrix brightness = new ColorMatrix();
        float scale = isLightBackdrop
                ? (0.96f + 0.08f * strength)
                : (0.82f - 0.08f * strength);
        brightness.setScale(scale, scale, scale, 1f);
        matrix.postConcat(brightness);

        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        paint.setColorFilter(new ColorMatrixColorFilter(matrix));
        canvas.drawBitmap(backdrop, null, new Rect(0, 0, sw, sh), paint);

        // Extra frosted refraction blur for Liquid Glass cards and header buttons
        int glassBlur = Math.max(4, Math.round(6f + 12f * strength));
        safeStackBlur(sections, glassBlur);

        // Adaptive translucent glass tint overlay
        if (strength > 0.01f) {
            int tintColor;
            if (adaptiveButtons) {
                int base = isLightBackdrop
                        ? ColorUtils.blendARGB(Color.WHITE, accentColor, 0.24f)
                        : ColorUtils.blendARGB(accentColor, Color.BLACK, 0.42f);
                int alpha = Math.round((isLightBackdrop ? 0.26f : 0.20f) * strength * 255f);
                tintColor = ColorUtils.setAlphaComponent(base, alpha);
            } else {
                int base = isLightBackdrop ? Color.WHITE : 0xFF0E131D;
                int alpha = Math.round((isLightBackdrop ? 0.28f : 0.24f) * strength * 255f);
                tintColor = ColorUtils.setAlphaComponent(base, alpha);
            }
            Paint tintPaint = new Paint();
            tintPaint.setColor(tintColor);
            canvas.drawRect(0f, 0f, sw, sh, tintPaint);

            // Soft luminous glass sheen across the sections surface
            Paint sheenPaint = new Paint();
            sheenPaint.setShader(new LinearGradient(
                    0f, 0f, sw, sh,
                    new int[]{
                            ColorUtils.setAlphaComponent(Color.WHITE, Math.round((isLightBackdrop ? 42 : 28) * strength)),
                            0x00FFFFFF,
                            ColorUtils.setAlphaComponent(adaptiveButtons ? accentColor : Color.WHITE, Math.round(22 * strength))
                    },
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, sw, sh, sheenPaint);
        }

        return sections;
    }

    @NonNull
    private static Bitmap buildCardSectionsBitmap(
            @NonNull Bitmap backdrop,
            int bw,
            int bh,
            int liquidGlassStrength,
            int cardOpacityPercent,
            @NonNull NexusProfileConfig.CardGlassTone cardTone,
            @ColorInt int primaryColor,
            @ColorInt int accentColor,
            boolean cardSurfaceLight) {
        float strength = Math.max(0f, Math.min(1f, liquidGlassStrength / 100f));
        int[] secDims = computeScaledSize(bw, bh, MAX_SECTIONS_LONG_SIDE);
        int sw = secDims[0];
        int sh = secDims[1];
        Bitmap cards = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(cards);

        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(1.06f + 0.18f * strength);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        paint.setColorFilter(new ColorMatrixColorFilter(matrix));
        canvas.drawBitmap(backdrop, null, new Rect(0, 0, sw, sh), paint);

        int frostBlur = Math.max(10, Math.round(14f + 10f * strength));
        safeStackBlur(cards, frostBlur);

        int overlayBase;
        switch (cardTone) {
            case LIGHT:
                overlayBase = 0xFFF4F7FC;
                break;
            case DARK:
                overlayBase = 0xFF101520;
                break;
            case ART_TINT:
                int mix = ColorUtils.blendARGB(primaryColor, accentColor, 0.30f);
                overlayBase = cardSurfaceLight
                        ? ColorUtils.blendARGB(mix, Color.WHITE, 0.72f)
                        : ColorUtils.blendARGB(mix, Color.BLACK, 0.56f);
                break;
            case AUTO:
            default:
                overlayBase = cardSurfaceLight ? 0xFFF4F7FC : 0xFF101520;
                break;
        }
        float alphaFraction = NexusPaletteExtractor.mapCardOpacityToAlpha(cardOpacityPercent);
        Paint tintPaint = new Paint();
        tintPaint.setColor(ColorUtils.setAlphaComponent(overlayBase, Math.round(alphaFraction * 255f)));
        canvas.drawRect(0f, 0f, sw, sh, tintPaint);

        if (strength > 0.01f) {
            Paint sheenPaint = new Paint();
            sheenPaint.setShader(new LinearGradient(
                    0f, 0f, sw, sh,
                    new int[]{
                            ColorUtils.setAlphaComponent(Color.WHITE, Math.round((cardSurfaceLight ? 30 : 18) * strength)),
                            0x00FFFFFF,
                            ColorUtils.setAlphaComponent(accentColor, Math.round(14 * strength))
                    },
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, sw, sh, sheenPaint);
        }
        return cards;
    }

    /**
     * Renders a compact preset thumbnail bitmap once so carousel/grid cards never allocate shaders on draw.
     */
    @NonNull
    public static Bitmap renderPresetThumbnail(
            @NonNull NexusProfileConfig.BackdropMode preset,
            int width,
            int height) {
        int safeW = Math.max(1, width);
        int safeH = Math.max(1, height);
        Bitmap out = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        drawPresetMesh(canvas, preset, safeW, safeH);
        return out;
    }

    private static void drawCenterCrop(@NonNull Canvas canvas, @NonNull Bitmap source, int dstW, int dstH) {
        if (source.isRecycled()) {
            return;
        }
        try {
            int srcW = source.getWidth();
            int srcH = source.getHeight();
            if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) {
                return;
            }
            float scale = Math.max((float) dstW / srcW, (float) dstH / srcH);
            float dx = (dstW - srcW * scale) * 0.5f;
            float dy = (dstH - srcH * scale) * 0.5f;
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate(dx, dy);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
            canvas.drawBitmap(source, m, p);
        } catch (Throwable ignored) {
            // Guard against concurrent recycle on background threads
        }
    }

    private static void applyDimOverlay(@NonNull Canvas canvas, int width, int height, int dimAlphaPercent) {
        applyDimOverlay(canvas, width, height, dimAlphaPercent, false);
    }

    private static void applyDimOverlay(@NonNull Canvas canvas, int width, int height, int dimAlphaPercent, boolean isBody) {
        int clamped = isBody
                ? NexusProfileConfig.clampBodyDimAlpha(dimAlphaPercent)
                : NexusProfileConfig.clampDimAlpha(dimAlphaPercent);
        if (clamped <= 0) {
            return;
        }
        Paint dimPaint = new Paint();
        dimPaint.setColor(ColorUtils.setAlphaComponent(Color.BLACK, Math.round(clamped * 255f / 100f)));
        canvas.drawRect(0f, 0f, width, height, dimPaint);
    }

    static int[] computeWorkingSize(int targetWidth, int targetHeight, int blurRadius) {
        int clampedBlur = NexusProfileConfig.clampBlurRadius(blurRadius);
        int maxLongSide;
        if (clampedBlur == 0) {
            maxLongSide = MAX_RENDER_LONG_SIDE_SHARP;
        } else if (clampedBlur <= 6) {
            maxLongSide = MAX_RENDER_LONG_SIDE_SOFT;
        } else {
            maxLongSide = MAX_RENDER_LONG_SIDE_BLURRED;
        }
        return computeScaledSize(targetWidth, targetHeight, maxLongSide);
    }

    private static int[] computeScaledSize(int width, int height, int maxLongSide) {
        int w = Math.max(1, width);
        int h = Math.max(1, height);
        int longest = Math.max(w, h);
        if (longest <= maxLongSide) {
            return new int[]{w, h};
        }
        float scale = (float) maxLongSide / longest;
        return new int[]{
                Math.max(16, Math.round(w * scale)),
                Math.max(16, Math.round(h * scale))
        };
    }

    private static int scaleBlurRadius(int blurRadius, int bw, int bh, int targetW, int targetH) {
        int clamped = NexusProfileConfig.clampBlurRadius(blurRadius);
        if (clamped <= 0) {
            return 0;
        }
        int targetLong = Math.max(1, Math.max(targetW, targetH));
        int workLong = Math.max(1, Math.max(bw, bh));
        float ratio = (float) workLong / targetLong;
        // Preserve visual blur feel when working at downscaled resolution
        return Math.max(1, Math.round(clamped * Math.max(0.45f, ratio * 1.4f)));
    }

    private static void safeStackBlur(@NonNull Bitmap bitmap, int radius) {
        if (radius <= 0 || bitmap.isRecycled()) {
            return;
        }
        try {
            Utilities.stackBlurBitmap(bitmap, Math.min(radius, 35));
        } catch (UnsatisfiedLinkError ignored) {
            // Unit-test / JVM environment without native lib
        }
    }

    private static void drawRoundRectShape(
            @NonNull Canvas canvas,
            @NonNull RectF rect,
            float topRadius,
            float bottomRadius,
            @NonNull Paint paint,
            @NonNull SheenScratch s) {
        if (topRadius <= 0f && bottomRadius <= 0f) {
            canvas.drawRect(rect, paint);
        } else if (Math.abs(topRadius - bottomRadius) < 0.01f) {
            canvas.drawRoundRect(rect, topRadius, topRadius, paint);
        } else {
            float[] radii = s.roundRectRadii;
            radii[0] = topRadius;
            radii[1] = topRadius;
            radii[2] = topRadius;
            radii[3] = topRadius;
            radii[4] = bottomRadius;
            radii[5] = bottomRadius;
            radii[6] = bottomRadius;
            radii[7] = bottomRadius;
            s.roundRectPath.rewind();
            s.roundRectPath.addRoundRect(rect, radii, Path.Direction.CW);
            canvas.drawPath(s.roundRectPath, paint);
        }
    }
}
