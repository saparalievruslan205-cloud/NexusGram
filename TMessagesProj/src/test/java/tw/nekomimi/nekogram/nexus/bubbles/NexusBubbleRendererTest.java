package tw.nekomimi.nekogram.nexus.bubbles;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.LruCache;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import org.telegram.messenger.AndroidUtilities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class NexusBubbleRendererTest {
    private static final int CANVAS_W = 240;
    private static final int CANVAS_H = 114;
    private static final int LEFT = 24;
    private static final int RIGHT = 216;
    private static final int TOP = 26;
    private static final int BODY_TOP = TOP + 2; // Renderer body inset at 1x density.
    private static final int BOTTOM = 96;
    private float previousDensity;

    @Before
    public void useOnePixelPerDp() {
        previousDensity = AndroidUtilities.density;
        AndroidUtilities.density = 1f;
    }

    @After
    public void restoreDensity() {
        AndroidUtilities.density = previousDensity;
    }

    private static final int[] ALL_SILHOUETTES = new int[]{
            NexusBubbleStyle.TAIL_CLASSIC,
            NexusBubbleStyle.TAIL_NONE,
            NexusBubbleStyle.TAIL_CAPSULE,
            NexusBubbleStyle.TAIL_CUT_CORNERS,
            NexusBubbleStyle.TAIL_CAT_EARS,
            NexusBubbleStyle.TAIL_BEAR_EARS,
            NexusBubbleStyle.TAIL_CLOUD,
            NexusBubbleStyle.TAIL_PIXEL,
            NexusBubbleStyle.TAIL_TICKET,
            NexusBubbleStyle.TAIL_DIAMOND,
            NexusBubbleStyle.TAIL_WAVE,
            NexusBubbleStyle.TAIL_DRIPS,
            NexusBubbleStyle.TAIL_CRYSTAL,
            NexusBubbleStyle.TAIL_STARLIT
    };

    private static final int[] ALL_FINISHES = new int[]{
            NexusBubbleStyle.ORNAMENT_NONE,
            NexusBubbleStyle.ORNAMENT_GLOSS,
            NexusBubbleStyle.ORNAMENT_DOUBLE_FRAME,
            NexusBubbleStyle.ORNAMENT_FROST,
            NexusBubbleStyle.ORNAMENT_SPARKLES,
            NexusBubbleStyle.ORNAMENT_BOKEH,
            NexusBubbleStyle.ORNAMENT_CYBER_HUD,
            NexusBubbleStyle.ORNAMENT_MINECRAFT,
            NexusBubbleStyle.ORNAMENT_NEON_SCAN,
            NexusBubbleStyle.ORNAMENT_STARRY_SKY,
            NexusBubbleStyle.ORNAMENT_WAVES,
            NexusBubbleStyle.ORNAMENT_IRIDESCENT,
            NexusBubbleStyle.ORNAMENT_EMBERS
    };

    @Test
    public void allPresetsTailModesAndOrnamentsStayStrictlyInsideVerticalBounds() {
        for (String presetId : NexusBubbleStyle.BUILT_IN_PRESETS) {
            for (boolean isOut : new boolean[]{false, true}) {
                for (boolean isTopNear : new boolean[]{false, true}) {
                    for (boolean isBottomNear : new boolean[]{false, true}) {
                        NexusBubbleStyle style = NexusBubbleStyle.createPreset(presetId, isOut);
                        Bitmap bmp = render(style, isOut, isTopNear, isBottomNear);
                        assertEquals("top overflow preset=" + presetId + " out=" + isOut + " topNear=" + isTopNear,
                                0, nonTransparentPixels(bmp, 0, TOP));
                        assertEquals("bottom overflow preset=" + presetId + " out=" + isOut + " bottomNear=" + isBottomNear,
                                0, nonTransparentPixels(bmp, BOTTOM, CANVAS_H));
                    }
                }
            }
        }

        for (int tailMode : ALL_SILHOUETTES) {
            for (int finish : ALL_FINISHES) {
                for (boolean isOut : new boolean[]{false, true}) {
                    NexusBubbleStyle style = testStyle(finish);
                    style.tailMode = tailMode;
                    style.strokeWidthDp = NexusBubbleStyle.MAX_STROKE_WIDTH_DP;
                    style.strokeColor = 0xFFFF00FF;
                    style.glowEnabled = true;
                    style.glowColor = 0xFF00FFFF;
                    style.shadowEnabled = true;
                    Bitmap bmp = render(style, isOut, false, false);
                    assertEquals("top overflow tail=" + tailMode + " finish=" + finish + " out=" + isOut,
                            0, nonTransparentPixels(bmp, 0, TOP));
                    assertEquals("bottom overflow tail=" + tailMode + " finish=" + finish + " out=" + isOut,
                            0, nonTransparentPixels(bmp, BOTTOM, CANVAS_H));
                }
            }
        }
    }

    @Test
    public void consecutiveBubblesHaveCleanTransparentGapWithNoMerging() {
        Bitmap canvasBmp = Bitmap.createBitmap(240, 140, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(canvasBmp);
        // Simulate ChatMessageCell's standalone vertical bounds for two stacked 50px rows:
        // Row 1: top=1, bottom=49 (layoutHeight=50, offsetBottom=2)
        // Row 2: top=51, bottom=99
        Rect row1 = new Rect(24, 1, 216, 49);
        Rect row2 = new Rect(24, 51, 216, 99);

        for (String presetId : NexusBubbleStyle.BUILT_IN_PRESETS) {
            for (boolean isOut : new boolean[]{false, true}) {
                canvasBmp.eraseColor(Color.TRANSPARENT);
                NexusBubbleStyle style = NexusBubbleStyle.createPreset(presetId, isOut);
                NexusBubbleRenderer.drawBubble(canvas, row1, isOut, true, false, true, false, false, 255, 0xFF4488AA, null, null, null, 0, style);
                NexusBubbleRenderer.drawBubble(canvas, row2, isOut, false, true, false, false, false, 255, 0xFF4488AA, null, null, null, 0, style);

                // Row y=49 and y=50 MUST stay completely transparent between the two bubbles.
                assertEquals("bubbles merged for preset=" + presetId + " out=" + isOut,
                        0, nonTransparentPixels(canvasBmp, 49, 51));
            }
        }
    }

    @Test
    public void sculptedSilhouettesStayIdenticalInBurstAndHarmonizeColors() {
        int[] sculptedSilhouettes = new int[]{
                NexusBubbleStyle.TAIL_CAT_EARS,
                NexusBubbleStyle.TAIL_BEAR_EARS,
                NexusBubbleStyle.TAIL_CLOUD,
                NexusBubbleStyle.TAIL_PIXEL
        };

        for (int tailMode : sculptedSilhouettes) {
            for (boolean isOut : new boolean[]{false, true}) {
                NexusBubbleStyle style = testStyle(NexusBubbleStyle.ORNAMENT_NONE);
                style.tailMode = tailMode;
                style.fillType = NexusBubbleStyle.FILL_SOLID;
                style.fillColor1 = 0xFF1D6FF2;
                Bitmap first = render(style, isOut, false, true);
                Bitmap next = render(style, isOut, true, false);
                assertEquals("continuation bubble changed silhouette for tailMode=" + tailMode + " out=" + isOut,
                        0, differentPixels(first, next, 0, CANVAS_H));
            }
        }

        // Color harmonization: blue cat-ears bubble MUST NOT render hardcoded pink inner ears.
        NexusBubbleStyle blueCatAuto = testStyle(NexusBubbleStyle.ORNAMENT_NONE);
        blueCatAuto.tailMode = NexusBubbleStyle.TAIL_CAT_EARS;
        blueCatAuto.cornerRadiusDp = 16;
        blueCatAuto.fillType = NexusBubbleStyle.FILL_SOLID;
        blueCatAuto.fillColor1 = 0xFF1D6FF2;
        blueCatAuto.accentColorAuto = true;
        Bitmap autoBmp = render(blueCatAuto, true, false, false);

        // Compute left ear midpoint matching buildEarSilhouettePath at density=1f:
        // bodyLeft=26, r=14, earOffset=max(14*0.45, 4.5)=6.3, earW=11.0 -> lMid=37.8 -> sample x=38, y=BODY_TOP+2
        int earPixel = autoBmp.getPixel(38, BODY_TOP + 2);
        assertTrue("Inner ear should be rendered inside ear silhouette", Color.alpha(earPixel) > 200);
        assertTrue("Auto blue cat ears must stay blue-tinted (not pink): " + Integer.toHexString(earPixel),
                Color.blue(earPixel) > Color.red(earPixel));

        // Custom accentColor must visibly override the inner ear color.
        NexusBubbleStyle blueCatGold = blueCatAuto.copy();
        blueCatGold.accentColorAuto = false;
        blueCatGold.accentColor = 0xFFFFD166;
        Bitmap goldBmp = render(blueCatGold, true, false, false);
        int goldEarPixel = goldBmp.getPixel(38, BODY_TOP + 2);
        assertTrue("Custom accent must override inner ear color", earPixel != goldEarPixel);
        assertTrue("Gold accent ear should shift red > blue: " + Integer.toHexString(goldEarPixel),
                Color.red(goldEarPixel) > Color.blue(goldEarPixel));
    }

    /** Finishes painted faintly behind the text; readability is checked by contrast instead. */
    private static boolean isBackgroundTexture(int finish) {
        return finish >= NexusBubbleStyle.ORNAMENT_STARRY_SKY && finish <= NexusBubbleStyle.ORNAMENT_EMBERS;
    }

    @Test
    public void backgroundTexturesKeepTextReadable() {
        StringBuilder unreadable = new StringBuilder();
        for (String presetId : new String[]{NexusBubbleStyle.PRESET_STARRY_NIGHT, NexusBubbleStyle.PRESET_OCEAN,
                NexusBubbleStyle.PRESET_HOLOGRAM, NexusBubbleStyle.PRESET_LAVA}) {
            for (boolean isOut : new boolean[]{false, true}) {
                checkTextContrast(NexusBubbleStyle.createPreset(presetId, isOut), isOut, 4.5, presetId, unreadable);
            }
        }
        // The same textures on colors picked by the user: the limit of NexusBubbleStyle.ensureReadableColor
        for (int fill : new int[]{0xFF111827, 0xFF1D4ED8, 0xFF7C2D12, 0xFFF8FAFC, 0xFFFFE4EF}) {
            for (int finish : ALL_FINISHES) {
                if (isBackgroundTexture(finish)) {
                    NexusBubbleStyle style = testStyle(finish);
                    style.tailMode = NexusBubbleStyle.TAIL_NONE;
                    style.fillType = NexusBubbleStyle.FILL_SOLID;
                    style.fillColor1 = fill;
                    checkTextContrast(style, true, 3.0, "finish " + finish + " on " + Integer.toHexString(fill), unreadable);
                }
            }
        }
        assertEquals("", unreadable.toString());
    }

    /** dark, incoming bubble, outgoing bubble, its second gradient color, accent */
    private static final int[][] THEMES = new int[][]{
            {0, 0xFFFFFFFF, 0xFFEFFFDE, 0, 0xFF3390EC},
            {0, 0xFFFFFFFF, 0xFFFFD6E8, 0, 0xFFE8478B},
            {0, 0xFFFFFFFF, 0xFF3D95E6, 0xFF2F7FD0, 0xFF3390EC},
            {1, 0xFF182533, 0xFF2B5278, 0, 0xFF5EB5F7},
            {1, 0xFF212121, 0xFF8774E1, 0xFF6B4FD8, 0xFF8774E1},
            {1, 0xFF1B2A22, 0xFF2F6B4F, 0, 0xFF4FCB8D},
            {1, 0xFF000000, 0xFF1C1C1E, 0, 0xFFFFFFFF},
    };

    @Test
    public void shapedPresetsStayReadableInEveryColorModeAndTheme() {
        StringBuilder unreadable = new StringBuilder();
        for (String presetId : new String[]{NexusBubbleStyle.PRESET_STARRY_NIGHT, NexusBubbleStyle.PRESET_OCEAN,
                NexusBubbleStyle.PRESET_HOLOGRAM, NexusBubbleStyle.PRESET_LAVA}) {
            for (int mode = NexusBubbleStyle.COLORS_FIXED; mode <= NexusBubbleStyle.COLORS_THEME; mode++) {
                for (int i = 0; i < THEMES.length; i++) {
                    int[] theme = THEMES[i];
                    for (boolean isOut : new boolean[]{false, true}) {
                        NexusBubbleStyle style = NexusBubbleStyle.createPreset(presetId, isOut);
                        style.colorMode = mode;
                        NexusBubbleStyle resolved = style.resolveForTheme(isOut, theme[0] == 1, isOut ? theme[2] : theme[1],
                                isOut ? theme[3] : 0, theme[4]);
                        checkTextContrast(resolved, isOut, 4.5, presetId + " mode " + mode + " theme " + i, unreadable);
                    }
                }
            }
        }
        assertEquals("", unreadable.toString());
    }

    @Test
    public void freeformOutlinesKeepTheirShapeAndMirrorForOutgoing() {
        for (int tailMode : new int[]{NexusBubbleStyle.TAIL_WAVE, NexusBubbleStyle.TAIL_DRIPS,
                NexusBubbleStyle.TAIL_CRYSTAL, NexusBubbleStyle.TAIL_STARLIT}) {
            NexusBubbleStyle style = testStyle(NexusBubbleStyle.ORNAMENT_NONE);
            style.tailMode = tailMode;
            style.fillType = NexusBubbleStyle.FILL_SOLID;
            style.fillColor1 = 0xFF1D6FF2;
            NexusBubbleStyle plain = style.copy();
            plain.tailMode = NexusBubbleStyle.TAIL_NONE;
            Bitmap shaped = render(style, false, false, false);
            assertTrue("no visible shape for " + tailMode, differentPixels(shaped, render(plain, false, false, false), 0, CANVAS_H) > 40);

            Path in = new Path();
            Path out = new Path();
            Rect rect = new Rect(LEFT, TOP, RIGHT, BOTTOM);
            NexusBubbleRenderer.buildBubblePathForBounds(in, rect, false, false, false, false, false, style);
            NexusBubbleRenderer.buildBubblePathForBounds(out, rect, true, false, false, false, false, style);
            RectF inBounds = new RectF();
            RectF outBounds = new RectF();
            in.computeBounds(inBounds, true);
            out.computeBounds(outBounds, true);
            assertEquals("tail " + tailMode, inBounds.left - LEFT, RIGHT - outBounds.right, 0.6f);
            assertEquals("tail " + tailMode, RIGHT - inBounds.right, outBounds.left - LEFT, 0.6f);
        }
    }

    private static void checkTextContrast(NexusBubbleStyle style, boolean isOut, double minimum, String what, StringBuilder unreadable) {
        int text = style.resolveTextColors(0xFF4488AA, false).textColor;
        Bitmap bmp = render(style, isOut, false, false);
        double worst = 21;
        for (int y = BODY_TOP + 6; y < BOTTOM - 8; y++) {
            for (int x = LEFT + 18; x < RIGHT - 18; x++) {
                worst = Math.min(worst, androidx.core.graphics.ColorUtils.calculateContrast(text, bmp.getPixel(x, y) | 0xFF000000));
            }
        }
        if (worst < minimum) {
            unreadable.append(what).append(" out=").append(isOut).append(" contrast ").append(worst).append("; ");
        }
    }

    @Test
    public void allSurfaceFinishesStayClearOfTextSafeZone() {
        for (int tailMode : new int[]{NexusBubbleStyle.TAIL_NONE, NexusBubbleStyle.TAIL_CAT_EARS, NexusBubbleStyle.TAIL_CLOUD, NexusBubbleStyle.TAIL_PIXEL, NexusBubbleStyle.TAIL_TICKET, NexusBubbleStyle.TAIL_DIAMOND}) {
            for (int finish : ALL_FINISHES) {
                if (finish == NexusBubbleStyle.ORNAMENT_NONE || isBackgroundTexture(finish)) {
                    continue;
                }
                for (boolean isOut : new boolean[]{false, true}) {
                    NexusBubbleStyle styled = testStyle(finish);
                    styled.tailMode = tailMode;
                    styled.fillType = NexusBubbleStyle.FILL_SOLID;
                    styled.fillColor1 = 0xFF1D6FF2;
                    NexusBubbleStyle plain = styled.copy();
                    plain.ornamentType = NexusBubbleStyle.ORNAMENT_NONE;

                    Bitmap first = render(styled, isOut, false, false);
                    Bitmap plainBmp = render(plain, isOut, false, false);
                    int bodyLeft = LEFT + (isOut ? 2 : 8);
                    int bodyRight = RIGHT - (isOut ? 8 : 2);
                    int bodyBottom = BOTTOM - 2;
                    assertEquals("finish " + finish + " on tail " + tailMode + " intrudes into text zone (out=" + isOut + ")",
                            0, rectDifferentPixels(first, plainBmp, bodyLeft + 10, BODY_TOP + 6, bodyRight - 10, bodyBottom - 6));
                }
            }
        }
    }

    @Test
    public void customStickerClampsVerticallyEvenWithExtremeOffset() {
        String asset = "bubble-regression-test.png";
        Bitmap sticker = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
        sticker.eraseColor(Color.MAGENTA);
        LruCache<String, Bitmap> cache = ReflectionHelpers.getStaticField(NexusBubbleRenderer.class, "BITMAP_CACHE");
        cache.put(asset, sticker);
        try {
            NexusBubbleStyle style = testStyle(NexusBubbleStyle.ORNAMENT_NONE);
            style.customStickerPath = asset;
            style.stickerAnchor = NexusBubbleStyle.ANCHOR_TOP_CENTER;
            style.stickerSizeDp = 28;
            style.stickerOffsetYDp = -24;

            Bitmap first = render(style, true, false, true);
            assertEquals(0, nonTransparentPixels(first, 0, TOP));
            assertEquals(0, nonTransparentPixels(first, BOTTOM, CANVAS_H));

            // Continuation bubble hides overflowing sticker
            Bitmap nextPlain = render(NexusBubbleStyle.ORNAMENT_NONE, true, true, false);
            Bitmap next = render(style, true, true, false);
            assertEquals(0, differentPixels(next, nextPlain, 0, CANVAS_H));
        } finally {
            cache.remove(asset);
        }
    }

    @Test
    public void smallBubbleRendersWithoutCrashingOrOverflowing() {
        Rect smallBounds = new Rect(10, 20, 60, 50);
        for (int tailMode : ALL_SILHOUETTES) {
            for (int finish : ALL_FINISHES) {
                NexusBubbleStyle style = testStyle(finish);
                style.tailMode = tailMode;
                style.strokeWidthDp = 2.0f;
                style.glowEnabled = true;
                Bitmap bmp = Bitmap.createBitmap(80, 70, Bitmap.Config.ARGB_8888);
                NexusBubbleRenderer.drawBubble(new Canvas(bmp), smallBounds, true, false, false, false, false, false, 255, 0xFF4488AA, null, null, null, 0, style);
                assertEquals(0, nonTransparentPixels(bmp, 0, smallBounds.top));
                assertEquals(0, nonTransparentPixels(bmp, smallBounds.bottom, bmp.getHeight()));
            }
        }
    }

    @Test
    public void buildBubblePathForBoundsStaysWithinBounds() {
        Path path = new Path();
        RectF pathBounds = new RectF();
        Rect rect = new Rect(LEFT, TOP, RIGHT, BOTTOM);
        for (String presetId : NexusBubbleStyle.BUILT_IN_PRESETS) {
            NexusBubbleStyle style = NexusBubbleStyle.createPreset(presetId, true);
            NexusBubbleRenderer.buildBubblePathForBounds(path, rect, true, false, false, false, false, style);
            assertFalse("empty path for " + presetId, path.isEmpty());
            path.computeBounds(pathBounds, true);
            assertTrue(pathBounds.left >= rect.left - 0.5f);
            assertTrue(pathBounds.top >= rect.top - 0.5f);
            assertTrue(pathBounds.right <= rect.right + 0.5f);
            assertTrue(pathBounds.bottom <= rect.bottom + 0.5f);
        }
        for (int tailMode : ALL_SILHOUETTES) {
            NexusBubbleStyle style = testStyle(NexusBubbleStyle.ORNAMENT_NONE);
            style.tailMode = tailMode;
            NexusBubbleRenderer.buildBubblePathForBounds(path, rect, true, false, false, false, false, style);
            assertFalse("empty path for tailMode=" + tailMode, path.isEmpty());
            path.computeBounds(pathBounds, true);
            assertTrue(pathBounds.left >= rect.left - 0.5f);
            assertTrue(pathBounds.top >= rect.top - 0.5f);
            assertTrue(pathBounds.right <= rect.right + 0.5f);
            assertTrue(pathBounds.bottom <= rect.bottom + 0.5f);
        }
    }

    @Test
    public void adaptiveMediaBorderAndCaptionBubbleNeverOverflowRoundedCorners() {
        Bitmap bmp = Bitmap.createBitmap(140, 140, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        int[] radii = new int[]{24, 24, 24, 24};

        for (String presetId : NexusBubbleStyle.BUILT_IN_PRESETS) {
            if (NexusBubbleStyle.PRESET_DEFAULT.equals(presetId)) continue;
            NexusBubbleStyle style = NexusBubbleStyle.createPreset(presetId, true);

            bmp.eraseColor(Color.TRANSPARENT);
            NexusBubbleRenderer.drawMediaAdaptiveBorder(
                    canvas, 20f, 20f, 120f, 120f, radii, 255, 0xFF269BFF, false, style);

            assertEquals("top overflow for " + presetId, 0, nonTransparentPixels(bmp, 0, 20));
            assertEquals("bottom overflow for " + presetId, 0, nonTransparentPixels(bmp, 120, 140));
            assertEquals("TL rounded corner leaked for " + presetId, 0, Color.alpha(bmp.getPixel(21, 21)));
            assertEquals("TR rounded corner leaked for " + presetId, 0, Color.alpha(bmp.getPixel(118, 21)));
            assertEquals("BL rounded corner leaked for " + presetId, 0, Color.alpha(bmp.getPixel(21, 118)));
            assertEquals("BR rounded corner leaked for " + presetId, 0, Color.alpha(bmp.getPixel(118, 118)));
            assertTrue("Expected visible border at top edge for " + presetId,
                    Color.alpha(bmp.getPixel(70, 21)) > 0);

            bmp.eraseColor(Color.TRANSPARENT);
            Path stock = new Path();
            stock.addRoundRect(new RectF(20f, 20f, 120f, 120f), 24f, 24f, Path.Direction.CW);
            NexusBubbleRenderer.drawMediaBubbleOnPath(
                    canvas, stock, new Rect(18, 18, 122, 122), false, 255, 0xFF269BFF, null, null, style);
            assertEquals("caption bubble leaked TL corner for " + presetId, 0, Color.alpha(bmp.getPixel(21, 21)));
            assertEquals("caption bubble leaked BR corner for " + presetId, 0, Color.alpha(bmp.getPixel(118, 118)));
            assertTrue("Expected filled caption bubble center for " + presetId,
                    Color.alpha(bmp.getPixel(70, 70)) > 0);
        }
    }

    @Test
    public void glassFillFadesToZeroAlphaWhenDrawableAlphaIsZero() {
        NexusBubbleStyle glass = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_GLASS, true);
        glass.shadowEnabled = false;
        glass.glowEnabled = false;
        Bitmap bmp = Bitmap.createBitmap(CANVAS_W, CANVAS_H, Bitmap.Config.ARGB_8888);
        NexusBubbleRenderer.drawBubble(new Canvas(bmp), new Rect(LEFT, TOP, RIGHT, BOTTOM),
                true, false, false, false, false, false, 0, 0xFF4488AA,
                null, null, null, 0, glass);
        assertEquals("Glass bubble must be completely transparent at alpha=0",
                0, nonTransparentPixels(bmp, 0, CANVAS_H));
    }

    @Test
    public void customNineSliceFrameIsClippedToBubblePath() {
        String asset = "frame-clip-test.png";
        Bitmap frame = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
        frame.eraseColor(Color.MAGENTA);
        LruCache<String, Bitmap> cache = ReflectionHelpers.getStaticField(NexusBubbleRenderer.class, "BITMAP_CACHE");
        cache.put(asset, frame);
        try {
            NexusBubbleStyle style = testStyle(NexusBubbleStyle.ORNAMENT_NONE);
            style.tailMode = NexusBubbleStyle.TAIL_CAPSULE;
            style.strokeWidthDp = 0f;
            style.customFramePath = asset;
            style.frameInsetPercent = 25;
            Bitmap bmp = render(style, true, false, false);
            int cornerPixel = bmp.getPixel(LEFT + 3, BODY_TOP + 1);
            assertEquals("9-slice frame must be clipped outside capsule corner", 0, Color.alpha(cornerPixel));
            int centerPixel = bmp.getPixel((LEFT + RIGHT) / 2, (BODY_TOP + BOTTOM) / 2);
            assertTrue("Expected non-transparent center", Color.alpha(centerPixel) > 0);
        } finally {
            cache.remove(asset);
        }
    }

    private static NexusBubbleStyle testStyle(int ornament) {
        NexusBubbleStyle style = new NexusBubbleStyle();
        style.shadowEnabled = false;
        style.opacityPercent = 100;
        style.ornamentType = ornament;
        return style;
    }

    private static Bitmap render(int ornament, boolean isOut, boolean joinsAbove, boolean joinsBelow) {
        return render(testStyle(ornament), isOut, joinsAbove, joinsBelow);
    }

    private static Bitmap render(NexusBubbleStyle style, boolean isOut, boolean joinsAbove, boolean joinsBelow) {
        Bitmap bitmap = Bitmap.createBitmap(CANVAS_W, CANVAS_H, Bitmap.Config.ARGB_8888);
        NexusBubbleRenderer.drawBubble(new Canvas(bitmap), new Rect(LEFT, TOP, RIGHT, BOTTOM),
                isOut, false, joinsAbove, joinsBelow, false, false, 255, 0xFF4488AA,
                null, null, null, 0, style);
        return bitmap;
    }

    private static int nonTransparentPixels(Bitmap bmp, int yStart, int yEnd) {
        int count = 0;
        for (int y = yStart; y < yEnd; y++) {
            for (int x = 0; x < bmp.getWidth(); x++) {
                if (Color.alpha(bmp.getPixel(x, y)) != 0) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int differentPixels(Bitmap a, Bitmap b, int yStart, int yEnd) {
        int differences = 0;
        for (int y = yStart; y < yEnd; y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) {
                    differences++;
                }
            }
        }
        return differences;
    }

    private static int rectDifferentPixels(Bitmap a, Bitmap b, int xStart, int yStart, int xEnd, int yEnd) {
        int differences = 0;
        for (int y = yStart; y < yEnd; y++) {
            for (int x = xStart; x < xEnd; x++) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) {
                    differences++;
                }
            }
        }
        return differences;
    }
}
