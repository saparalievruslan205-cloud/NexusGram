package org.telegram.ui.Components;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;
import org.telegram.utils.glass.source.GlassSource;
import org.telegram.utils.glass.source.GlassSourceBitmap;

import tw.nekomimi.nekogram.nexus.profile.NexusPaletteExtractor;
import tw.nekomimi.nekogram.nexus.profile.NexusProfileBackdropRenderer;
import tw.nekomimi.nekogram.nexus.profile.NexusProfileConfig;

/**
 * The background of a profile with colours, on the whole screen: a radial gradient of its colours as a low-res bitmap
 * (generated natively, as the QR screen's backdrop, and upscaled bilinearly by the GPU: no gradient shader for every
 * pixel), its centre at about the avatar's height. The cards of the list are the same picture through a colour matrix,
 * a {@link GlassSourceBitmap}.
 */
public class ProfileBackdrop {

    /** Texels along the long side. */
    private static final float TEXELS = 160f;
    /** The gradient's centre, of the height: about the avatar, no fitting to it. */
    private static final float CENTER_Y = 0.2f;
    private static final float MIDDLE_STOP = 0.5f;

    private Bitmap bitmap, sectionsBitmap, cardSectionsBitmap;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint sectionsPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect srcRect = new Rect();
    private final RectF dst = new RectF();
    private final Matrix texelsMatrix = new Matrix();
    private final Matrix sectionsMatrix = new Matrix();
    private final Matrix cardTexelsMatrix = new Matrix();
    private final Matrix cardSectionsMatrix = new Matrix();
    private final Matrix coverMatrix = new Matrix();
    private final RectF coverSrcRectF = new RectF();
    private boolean hasCoverTransform;
    private float lastCoverDstW, lastCoverDstH;
    private final GlassSourceBitmap sectionsSource = new GlassSourceBitmap();
    private final GlassSourceBitmap cardSectionsSource = new GlassSourceBitmap();
    private final float[] geom = new float[7];
    private final int[] colors = new int[3];

    private int width, height, centerColor, edgeColor;
    private boolean dark;
    private float cell;

    private boolean nexusCustomActive;
    private volatile boolean released;
    private boolean pendingNexusRender;
    private volatile int nexusRenderToken;
    @Nullable
    private NexusProfileConfig.BackdropMode nexusMode;
    @Nullable
    private NexusProfileConfig.BackdropCoverage nexusCoverage;
    private int nexusHeaderHeight;
    private int nexusBlurRadius;
    private int nexusDimAlpha;
    private int nexusBodyBlur;
    private int nexusBodyDim;
    private int nexusGlassStrength;
    private int nexusCardOpacity;
    @Nullable
    private NexusProfileConfig.CardGlassTone nexusCardTone;
    @ColorInt
    private int nexusPrimaryColor;
    @ColorInt
    private int nexusSecondaryColor;
    @ColorInt
    private int nexusAccentColor;
    private boolean nexusAdaptiveButtons;
    private boolean nexusLightBackdrop;
    @Nullable
    private NexusPaletteExtractor.ZoneLightness nexusZoneLightness;
    private long nexusConfigVersion;

    public boolean isReady() {
        return bitmap != null && !bitmap.isRecycled();
    }

    public boolean isNexusCustomActive() {
        return nexusCustomActive;
    }

    @Nullable
    public NexusPaletteExtractor.ZoneLightness getZoneLightness() {
        return nexusZoneLightness;
    }

    public int getHeight() {
        return height;
    }

    public void clearNexusCustom() {
        if (!nexusCustomActive && !pendingNexusRender) {
            return;
        }
        nexusRenderToken++;
        pendingNexusRender = false;
        nexusCustomActive = false;
        nexusMode = null;
        nexusCoverage = null;
        nexusCardTone = null;
        nexusZoneLightness = null;
        width = 0;
        height = 0;
        bitmap = null;
        sectionsBitmap = null;
        cardSectionsBitmap = null;
        sectionsSource.setBitmap(null);
        cardSectionsSource.setBitmap(null);
        hasCoverTransform = false;
        lastCoverDstW = 0f;
        lastCoverDstH = 0f;
        generation++;
    }

    public void release() {
        released = true;
        nexusRenderToken++;
        pendingNexusRender = false;
        nexusCustomActive = false;
        nexusCoverage = null;
        nexusCardTone = null;
        nexusZoneLightness = null;
        bitmap = null;
        sectionsBitmap = null;
        cardSectionsBitmap = null;
        sectionsSource.setBitmap(null);
        cardSectionsSource.setBitmap(null);
        hasCoverTransform = false;
        lastCoverDstW = 0f;
        lastCoverDstH = 0f;
    }

    /**
     * Kept for call-site compatibility. Bitmaps are intentionally not recycled on background
     * queues so UI and RenderThread draws cannot race with {@code recycle()}; GC reclaims them
     * once strong references are cleared.
     */
    public static void recycleSafelyAfterQueue(@Nullable Bitmap bmp) {
        // No-op by design to avoid cross-thread Bitmap.recycle() races.
    }

    private final RectF sourceRect = new RectF();
    private long generation;

    /**
     * The picture of the cards as a glass source, in the coordinates of the background: whatever is to be of the cards'
     * colour (the header's buttons) draws the same bitmap.
     */
    private final GlassSource sectionsGlassSource = new GlassSource() {
        @Override
        public void draw(@NonNull Canvas canvas, float left, float top, float right, float bottom) {
            if (sectionsBitmap == null || sectionsBitmap.isRecycled()) {
                return;
            }
            sectionsSource.setMatrix(hasCoverTransform ? coverMatrix : texelsMatrix);
            sourceRect.set(left, top, right, bottom);
            sectionsSource.drawRoundRect(canvas, sourceRect, 0f, 0f, 1f);
        }

        @Override
        public long getGenerationId() {
            return generation;
        }
    };

    public GlassSource getSectionsSource() {
        return sectionsGlassSource;
    }

    /** The colour at the top of the screen, averaged across a horizontal strip: what the header's blur fades into. */
    public int getTopColor() {
        if (bitmap == null || bitmap.isRecycled()) {
            return 0;
        }
        int bw = bitmap.getWidth();
        int bh = bitmap.getHeight();
        if (bw <= 0 || bh <= 0) {
            return 0;
        }
        int y = Math.min(2, bh - 1);
        int sumA = 0, sumR = 0, sumG = 0, sumB = 0;
        final int samples = 5;
        for (int i = 1; i <= samples; i++) {
            int x = Math.min(bw - 1, (bw * i) / (samples + 1));
            int p = bitmap.getPixel(x, y);
            sumA += (p >>> 24) & 0xFF;
            sumR += (p >>> 16) & 0xFF;
            sumG += (p >>> 8) & 0xFF;
            sumB += p & 0xFF;
        }
        return ((sumA / samples) << 24)
                | ((sumR / samples) << 16)
                | ((sumG / samples) << 8)
                | (sumB / samples);
    }

    /**
     * Configures a custom user-selected image as the profile backdrop (rendered off the UI thread with
     * CENTER_CROP scaling, stack blur, dim veil, and Liquid Glass {@code sectionsBitmap}).
     */
    public boolean setCustomImage(
            @Nullable Bitmap source,
            int width,
            int height,
            int blurRadius,
            int dimAlphaPercent,
            int liquidGlassStrength,
            @ColorInt int accentColor,
            boolean adaptiveButtons,
            boolean isLightBackdrop,
            long configVersion,
            @Nullable Runnable onReady) {
        return setCustomImageV2(
                source, width, height, height,
                NexusProfileConfig.BackdropCoverage.HEADER_ONLY,
                blurRadius, dimAlphaPercent,
                NexusProfileConfig.DEFAULT_BODY_BLUR_RADIUS,
                NexusProfileConfig.DEFAULT_BODY_DIM_ALPHA,
                liquidGlassStrength,
                NexusProfileConfig.DEFAULT_CARD_OPACITY,
                NexusProfileConfig.CardGlassTone.AUTO,
                NexusPaletteExtractor.DEFAULT_PRIMARY,
                NexusPaletteExtractor.DEFAULT_SECONDARY,
                accentColor, adaptiveButtons, isLightBackdrop, configVersion, onReady);
    }

    public boolean setCustomImageV2(
            @Nullable Bitmap source,
            int width,
            int height,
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
            boolean isLightBackdrop,
            long configVersion,
            @Nullable Runnable onReady) {
        if (width <= 0 || height <= 0 || source == null || source.isRecycled()) {
            return false;
        }
        return scheduleNexusRender(
                NexusProfileConfig.BackdropMode.CUSTOM_IMAGE,
                source,
                width,
                height,
                headerHeightPx,
                coverage,
                blurRadius,
                dimAlphaPercent,
                bodyBlurRadius,
                bodyDimAlphaPercent,
                liquidGlassStrength,
                cardOpacityPercent,
                cardTone,
                primaryColor,
                secondaryColor,
                accentColor,
                adaptiveButtons,
                isLightBackdrop,
                configVersion,
                onReady
        );
    }

    /**
     * Configures one of the built-in Nexus Profile Studio gradient-glass presets as the profile backdrop.
     */
    public boolean setNexusPreset(
            @NonNull NexusProfileConfig.BackdropMode preset,
            int width,
            int height,
            int blurRadius,
            int dimAlphaPercent,
            int liquidGlassStrength,
            @ColorInt int accentColor,
            boolean adaptiveButtons,
            boolean isLightBackdrop,
            long configVersion,
            @Nullable Runnable onReady) {
        return setNexusPresetV2(
                preset, width, height, height,
                NexusProfileConfig.BackdropCoverage.HEADER_ONLY,
                blurRadius, dimAlphaPercent,
                NexusProfileConfig.DEFAULT_BODY_BLUR_RADIUS,
                NexusProfileConfig.DEFAULT_BODY_DIM_ALPHA,
                liquidGlassStrength,
                NexusProfileConfig.DEFAULT_CARD_OPACITY,
                NexusProfileConfig.CardGlassTone.AUTO,
                preset.defaultPrimary,
                preset.defaultSecondary,
                accentColor, adaptiveButtons, isLightBackdrop, configVersion, onReady);
    }

    public boolean setNexusPresetV2(
            @NonNull NexusProfileConfig.BackdropMode preset,
            int width,
            int height,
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
            boolean isLightBackdrop,
            long configVersion,
            @Nullable Runnable onReady) {
        if (width <= 0 || height <= 0) {
            return false;
        }
        return scheduleNexusRender(
                preset,
                null,
                width,
                height,
                headerHeightPx,
                coverage,
                blurRadius,
                dimAlphaPercent,
                bodyBlurRadius,
                bodyDimAlphaPercent,
                liquidGlassStrength,
                cardOpacityPercent,
                cardTone,
                primaryColor,
                secondaryColor,
                accentColor,
                adaptiveButtons,
                isLightBackdrop,
                configVersion,
                onReady
        );
    }

    private boolean scheduleNexusRender(
            @NonNull NexusProfileConfig.BackdropMode mode,
            @Nullable Bitmap customSource,
            int width,
            int height,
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
            boolean isLightBackdrop,
            long configVersion,
            @Nullable Runnable onReady) {
        if (nexusCustomActive
                && this.width == width
                && this.height == height
                && this.nexusHeaderHeight == headerHeightPx
                && this.nexusMode == mode
                && this.nexusCoverage == coverage
                && this.nexusBlurRadius == blurRadius
                && this.nexusDimAlpha == dimAlphaPercent
                && this.nexusBodyBlur == bodyBlurRadius
                && this.nexusBodyDim == bodyDimAlphaPercent
                && this.nexusGlassStrength == liquidGlassStrength
                && this.nexusCardOpacity == cardOpacityPercent
                && this.nexusCardTone == cardTone
                && this.nexusPrimaryColor == primaryColor
                && this.nexusSecondaryColor == secondaryColor
                && this.nexusAccentColor == accentColor
                && this.nexusAdaptiveButtons == adaptiveButtons
                && this.nexusLightBackdrop == isLightBackdrop
                && this.nexusConfigVersion == configVersion
                && (isReady() || pendingNexusRender)) {
            return false;
        }

        this.nexusCustomActive = true;
        this.width = width;
        this.height = height;
        this.nexusHeaderHeight = headerHeightPx;
        this.nexusMode = mode;
        this.nexusCoverage = coverage;
        this.nexusBlurRadius = blurRadius;
        this.nexusDimAlpha = dimAlphaPercent;
        this.nexusBodyBlur = bodyBlurRadius;
        this.nexusBodyDim = bodyDimAlphaPercent;
        this.nexusGlassStrength = liquidGlassStrength;
        this.nexusCardOpacity = cardOpacityPercent;
        this.nexusCardTone = cardTone;
        this.nexusPrimaryColor = primaryColor;
        this.nexusSecondaryColor = secondaryColor;
        this.nexusAccentColor = accentColor;
        this.nexusAdaptiveButtons = adaptiveButtons;
        this.nexusLightBackdrop = isLightBackdrop;
        this.nexusConfigVersion = configVersion;
        this.pendingNexusRender = true;
        final int token = ++nexusRenderToken;

        Utilities.globalQueue.postRunnable(() -> {
            if (released || token != nexusRenderToken) {
                return;
            }
            final NexusProfileBackdropRenderer.RenderOutput out;
            try {
                if (mode == NexusProfileConfig.BackdropMode.CUSTOM_IMAGE && customSource != null && !customSource.isRecycled()) {
                    out = NexusProfileBackdropRenderer.renderCustomImage(
                            customSource, width, height, headerHeightPx, coverage,
                            blurRadius, dimAlphaPercent, bodyBlurRadius, bodyDimAlphaPercent,
                            liquidGlassStrength, cardOpacityPercent, cardTone,
                            primaryColor, secondaryColor, accentColor, adaptiveButtons, isLightBackdrop);
                } else {
                    NexusProfileConfig.BackdropMode safePreset = mode.isPreset()
                            ? mode
                            : NexusProfileConfig.BackdropMode.PRESET_AURORA;
                    out = NexusProfileBackdropRenderer.renderPreset(
                            safePreset, width, height, headerHeightPx, coverage,
                            blurRadius, dimAlphaPercent, bodyBlurRadius, bodyDimAlphaPercent,
                            liquidGlassStrength, cardOpacityPercent, cardTone,
                            primaryColor, secondaryColor, accentColor, adaptiveButtons, isLightBackdrop);
                }
            } catch (Throwable ignored) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (token == nexusRenderToken) {
                        pendingNexusRender = false;
                    }
                });
                return;
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (released || token != nexusRenderToken) {
                    return;
                }
                pendingNexusRender = false;
                bitmap = out.backdropBitmap;
                sectionsBitmap = out.sectionsBitmap;
                cardSectionsBitmap = out.cardSectionsBitmap;
                nexusZoneLightness = out.zoneLightness;
                sectionsSource.setBitmap(sectionsBitmap);
                cardSectionsSource.setBitmap(cardSectionsBitmap);
                hasCoverTransform = false;
                lastCoverDstW = 0f;
                lastCoverDstH = 0f;
                texelsMatrix.setScale(
                        (float) width / Math.max(1, sectionsBitmap.getWidth()),
                        (float) height / Math.max(1, sectionsBitmap.getHeight()));
                if (cardSectionsBitmap != null && !cardSectionsBitmap.isRecycled()) {
                    cardTexelsMatrix.setScale(
                            (float) width / Math.max(1, cardSectionsBitmap.getWidth()),
                            (float) height / Math.max(1, cardSectionsBitmap.getHeight()));
                }
                generation++;
                if (onReady != null) {
                    onReady.run();
                }
            });
        });
        return true;
    }

    /**
     * Regenerates the bitmaps when anything changed; cheap otherwise.
     *
     * @return whether they changed: whatever draws them (the screen, the cards of the lists) is to be redrawn
     */
    public boolean update(int width, int height, int centerColor, int edgeColor, boolean dark) {
        if (width <= 0 || height <= 0) {
            return false;
        }
        if (nexusCustomActive) {
            clearNexusCustom();
        }
        if (bitmap != null && !bitmap.isRecycled() && this.width == width && this.height == height && this.centerColor == centerColor && this.edgeColor == edgeColor && this.dark == dark) {
            return false;
        }
        this.width = width;
        this.height = height;
        this.centerColor = centerColor;
        this.edgeColor = edgeColor;
        if (this.dark != dark || sectionsPaint.getColorFilter() == null) {
            this.dark = dark;
            sectionsPaint.setColorFilter(new ColorMatrixColorFilter(createSectionsMatrix(dark)));
        }

        cell = Math.max(width, height) / TEXELS;
        final int nx = (int) Math.ceil(width / cell) + 1, ny = (int) Math.ceil(height / cell) + 1;
        if (bitmap == null || bitmap.getWidth() != nx || bitmap.getHeight() != ny) {
            bitmap = Bitmap.createBitmap(nx, ny, Bitmap.Config.ARGB_8888);
            sectionsBitmap = Bitmap.createBitmap(nx, ny, Bitmap.Config.ARGB_8888);
        }

        final float centerX = width / 2f, centerY = height * CENTER_Y;
        geom[0] = 1f; // radial
        geom[1] = centerX;
        geom[2] = centerY;
        geom[3] = 0f;
        geom[4] = 0f;
        geom[5] = 1f / (float) Math.hypot(centerX, height - centerY); // the edge colour at the far corners
        geom[6] = MIDDLE_STOP;
        colors[0] = centerColor;
        colors[1] = ColorUtils.blendARGB(centerColor, edgeColor, 0.5f);
        colors[2] = edgeColor;
        Utilities.generateQrBackdrop(bitmap, null, cell, 1, geom, colors, null);

        sectionsBitmap.eraseColor(0);
        new Canvas(sectionsBitmap).drawBitmap(bitmap, 0, 0, sectionsPaint);
        sectionsSource.setBitmap(sectionsBitmap);
        hasCoverTransform = false;
        lastCoverDstW = 0f;
        lastCoverDstH = 0f;
        generation++;

        // texel (i, j) lands on the point (i·cell, j·cell)
        texelsMatrix.setScale(cell, cell);
        texelsMatrix.postTranslate(-cell / 2f, -cell / 2f);
        return true;
    }

    /**
     * The cards: darker and more saturated than the background, standing out from it (about 0.75 of its brightness);
     * a bit less in the dark theme, where the background is dark already.
     */
    private static ColorMatrix createSectionsMatrix(boolean dark) {
        final ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(dark ? 1.25f : 1.4f);
        final ColorMatrix darker = new ColorMatrix();
        final float scale = dark ? 0.79f : 0.75f;
        darker.setScale(scale, scale, scale, 1f);
        matrix.postConcat(darker);
        return matrix;
    }

    /** The background in the coordinates it was generated for. */
    public void draw(@NonNull Canvas canvas, float alpha) {
        if (bitmap == null || bitmap.isRecycled() || alpha <= 0f) {
            return;
        }
        if (hasCoverTransform) {
            hasCoverTransform = false;
            lastCoverDstW = 0f;
            lastCoverDstH = 0f;
            generation++;
        }
        if (nexusCustomActive) {
            dst.set(0f, 0f, width, height);
        } else {
            dst.set(-cell / 2f, -cell / 2f, (bitmap.getWidth() - 0.5f) * cell, (bitmap.getHeight() - 0.5f) * cell);
        }
        paint.setAlpha(Math.round(0xFF * Math.min(1f, alpha)));
        canvas.drawBitmap(bitmap, null, dst, paint);
    }

    /**
     * Draws the backdrop scaled to fill {@code (dstWidth, dstHeight)} with aspect-preserving center crop
     * (zero allocations), used when the header stretches during pull-down.
     */
    public void drawCover(@NonNull Canvas canvas, float alpha, float dstWidth, float dstHeight) {
        if (bitmap == null || bitmap.isRecycled() || alpha <= 0f || dstWidth <= 0f || dstHeight <= 0f) {
            return;
        }
        if (!nexusCustomActive || (dstWidth == width && dstHeight == height)) {
            draw(canvas, alpha);
            return;
        }
        int bw = bitmap.getWidth();
        int bh = bitmap.getHeight();
        if (bw <= 0 || bh <= 0) {
            return;
        }
        float srcAspect = (float) bw / bh;
        float dstAspect = dstWidth / dstHeight;
        if (srcAspect > dstAspect) {
            int cropW = Math.max(1, Math.round(bh * dstAspect));
            int left = (bw - cropW) / 2;
            srcRect.set(left, 0, left + cropW, bh);
        } else {
            int cropH = Math.max(1, Math.round(bw / dstAspect));
            int top = (bh - cropH) / 2;
            srcRect.set(0, top, bw, top + cropH);
        }
        dst.set(0f, 0f, dstWidth, dstHeight);
        if (sectionsBitmap != null && !sectionsBitmap.isRecycled()) {
            int sw = sectionsBitmap.getWidth();
            int sh = sectionsBitmap.getHeight();
            if (sw > 0 && sh > 0) {
                float sx = (float) sw / bw;
                float sy = (float) sh / bh;
                coverSrcRectF.set(srcRect.left * sx, srcRect.top * sy, srcRect.right * sx, srcRect.bottom * sy);
                coverMatrix.setRectToRect(coverSrcRectF, dst, Matrix.ScaleToFit.FILL);
                if (!hasCoverTransform || Math.abs(lastCoverDstW - dstWidth) > 0.5f || Math.abs(lastCoverDstH - dstHeight) > 0.5f) {
                    hasCoverTransform = true;
                    lastCoverDstW = dstWidth;
                    lastCoverDstH = dstHeight;
                    generation++;
                }
            }
        }
        paint.setAlpha(Math.round(0xFF * Math.min(1f, alpha)));
        canvas.drawBitmap(bitmap, srcRect, dst, paint);
    }

    /**
     * A card in a canvas at (offsetX, offsetY) of the background (a list over it): the picture stays where the background
     * is.
     */
    public void drawSection(@NonNull Canvas canvas, @NonNull RectF rect, float topRadius, float bottomRadius, float alpha, float offsetX, float offsetY) {
        if (nexusCustomActive && cardSectionsBitmap != null && !cardSectionsBitmap.isRecycled()) {
            cardSectionsMatrix.set(cardTexelsMatrix);
            cardSectionsMatrix.postTranslate(-offsetX, -offsetY);
            cardSectionsSource.setMatrix(cardSectionsMatrix);
            cardSectionsSource.drawRoundRect(canvas, rect, topRadius, bottomRadius, alpha);
            if (nexusGlassStrength > 0) {
                boolean cardLight = nexusZoneLightness != null ? nexusZoneLightness.cardSurfaceLight : nexusLightBackdrop;
                NexusProfileBackdropRenderer.drawLiquidGlassSheen(
                        canvas, rect, topRadius, bottomRadius, alpha,
                        nexusGlassStrength, nexusAccentColor, nexusAdaptiveButtons, cardLight);
            }
            return;
        }
        if (sectionsBitmap == null || sectionsBitmap.isRecycled()) {
            return;
        }
        sectionsMatrix.set(texelsMatrix);
        sectionsMatrix.postTranslate(-offsetX, -offsetY);
        sectionsSource.setMatrix(sectionsMatrix);
        sectionsSource.drawRoundRect(canvas, rect, topRadius, bottomRadius, alpha);
        if (nexusCustomActive && nexusGlassStrength > 0) {
            NexusProfileBackdropRenderer.drawLiquidGlassSheen(
                    canvas, rect, topRadius, bottomRadius, alpha,
                    nexusGlassStrength, nexusAccentColor, nexusAdaptiveButtons, nexusLightBackdrop);
        }
    }

    /**
     * Draws the airy button-glass surface (always backed by {@code sectionsBitmap}) with actions-zone sheen.
     */
    public void drawButtonSection(@NonNull Canvas canvas, @NonNull RectF rect, float topRadius, float bottomRadius, float alpha, float offsetX, float offsetY) {
        if (sectionsBitmap == null || sectionsBitmap.isRecycled()) {
            return;
        }
        sectionsMatrix.set(texelsMatrix);
        sectionsMatrix.postTranslate(-offsetX, -offsetY);
        sectionsSource.setMatrix(sectionsMatrix);
        sectionsSource.drawRoundRect(canvas, rect, topRadius, bottomRadius, alpha);
        if (nexusCustomActive && nexusGlassStrength > 0) {
            boolean actionsLight = nexusZoneLightness != null ? nexusZoneLightness.actionsLight : nexusLightBackdrop;
            NexusProfileBackdropRenderer.drawLiquidGlassSheen(
                    canvas, rect, topRadius, bottomRadius, alpha,
                    nexusGlassStrength, nexusAccentColor, nexusAdaptiveButtons, actionsLight);
        }
    }
}
