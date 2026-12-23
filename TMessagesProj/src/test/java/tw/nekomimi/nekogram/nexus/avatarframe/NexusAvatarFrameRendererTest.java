package tw.nekomimi.nekogram.nexus.avatarframe;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.telegram.messenger.ApplicationLoader;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class NexusAvatarFrameRendererTest {

    private Handler previousHandler;

    private static final String[] VECTOR_PRESETS = new String[]{
            NexusAvatarFrameStyle.PRESET_NEON_RING,
            NexusAvatarFrameStyle.PRESET_WINTER_FROST,
            NexusAvatarFrameStyle.PRESET_CAT_EARS,
            NexusAvatarFrameStyle.PRESET_CAPYBARA_CROWN,
            NexusAvatarFrameStyle.PRESET_SAKURA_WREATH,
            NexusAvatarFrameStyle.PRESET_CYBER_ORBIT,
            NexusAvatarFrameStyle.PRESET_LIQUID_GLASS,
            NexusAvatarFrameStyle.PRESET_DEVIL_HORNS,
            NexusAvatarFrameStyle.PRESET_ANGEL_HALO,
            NexusAvatarFrameStyle.PRESET_PIXEL_BLOCK,
            NexusAvatarFrameStyle.PRESET_FOX_EARS,
            NexusAvatarFrameStyle.PRESET_DRAGON_FLAME,
            NexusAvatarFrameStyle.PRESET_GALAXY_MOON,
            NexusAvatarFrameStyle.PRESET_THUNDER_AURA,
            NexusAvatarFrameStyle.PRESET_RIBBON_BOW,
            NexusAvatarFrameStyle.PRESET_ROYAL_DIAMOND
    };

    @Before
    public void setUp() {
        Application app = RuntimeEnvironment.getApplication();
        ApplicationLoader.applicationContext = app;
        previousHandler = ApplicationLoader.applicationHandler;
        ApplicationLoader.applicationHandler = new Handler(Looper.getMainLooper());
        app.getSharedPreferences(NexusAvatarFrameConfig.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit();
        NexusAvatarFrameConfig.resetCacheForTesting();
        NexusAvatarFrameRenderer.clearCache();
    }

    @After
    public void tearDown() {
        ApplicationLoader.applicationHandler = previousHandler;
        NexusAvatarFrameConfig.resetCacheForTesting();
        NexusAvatarFrameRenderer.clearCache();
    }

    @Test
    public void defaultImageScaleAndDoodleRatioAreBounded() {
        assertEquals(1.0f, NexusAvatarFrameStyle.DEFAULT_IMAGE_SCALE, 0.0001f);
        assertEquals(2.0f, NexusAvatarFrameStyle.MAX_IMAGE_SCALE, 0.0001f);
        assertEquals(1.45f, NexusAvatarFrameRenderer.DOODLE_CANVAS_RATIO, 0.0001f);
        assertEquals(1.45f, NexusAvatarFrameStyle.createDefault().doodleCanvasRatio, 0.0001f);
    }

    @Test
    public void legacyJsonDefaultsDoodleRatioToOneAndClampsOffsets() throws Exception {
        JSONObject legacyJson = new JSONObject();
        legacyJson.put("presetId", NexusAvatarFrameStyle.PRESET_CUSTOM);
        legacyJson.put("imageOffsetX", 2.0);
        legacyJson.put("imageOffsetY", -2.0);
        NexusAvatarFrameStyle legacy = NexusAvatarFrameStyle.fromJson(legacyJson, false);
        assertEquals(1.0f, legacy.doodleCanvasRatio, 0.0001f);
        assertEquals(0.5f, legacy.imageOffsetX, 0.0001f);
        assertEquals(-0.5f, legacy.imageOffsetY, 0.0001f);
    }

    @Test
    public void configVersionIncrementsOnStateChanges() {
        long v0 = NexusAvatarFrameConfig.getConfigVersion();
        NexusAvatarFrameConfig.setEnabled(true);
        long v1 = NexusAvatarFrameConfig.getConfigVersion();
        assertTrue(v1 > v0);

        NexusAvatarFrameConfig.setActiveStyle(NexusAvatarFrameStyle.forPreset(NexusAvatarFrameStyle.PRESET_NEON_RING));
        long v2 = NexusAvatarFrameConfig.getConfigVersion();
        assertTrue(v2 > v1);

        NexusAvatarFrameConfig.resetToDefaults();
        long v3 = NexusAvatarFrameConfig.getConfigVersion();
        assertTrue(v3 > v2);
    }

    @Test
    public void allVectorPresetsFitWithinFreeOrnamentEnvelopeAndProtrudeOutsideCircle() {
        final int pad = 64;
        final int avatarSize = 128;
        final int total = pad * 2 + avatarSize;
        final float cx = total * 0.5f;
        final float cy = total * 0.5f;
        final float avatarRadius = avatarSize * 0.5f;
        final float maxEnvelopeRadius = avatarRadius * 1.55f;
        final float[] angles = new float[]{0f, 45f, 90f, 180f, 270f};
        final float[] strokes = new float[]{2.4f, 5.0f};
        final String[] protrudingPresets = new String[]{
                NexusAvatarFrameStyle.PRESET_CAT_EARS,
                NexusAvatarFrameStyle.PRESET_CAPYBARA_CROWN,
                NexusAvatarFrameStyle.PRESET_WINTER_FROST,
                NexusAvatarFrameStyle.PRESET_SAKURA_WREATH,
                NexusAvatarFrameStyle.PRESET_CYBER_ORBIT,
                NexusAvatarFrameStyle.PRESET_DEVIL_HORNS,
                NexusAvatarFrameStyle.PRESET_ANGEL_HALO,
                NexusAvatarFrameStyle.PRESET_PIXEL_BLOCK,
                NexusAvatarFrameStyle.PRESET_FOX_EARS,
                NexusAvatarFrameStyle.PRESET_DRAGON_FLAME,
                NexusAvatarFrameStyle.PRESET_GALAXY_MOON,
                NexusAvatarFrameStyle.PRESET_THUNDER_AURA,
                NexusAvatarFrameStyle.PRESET_RIBBON_BOW,
                NexusAvatarFrameStyle.PRESET_ROYAL_DIAMOND
        };

        for (String presetId : VECTOR_PRESETS) {
            boolean isProtruding = false;
            for (String p : protrudingPresets) {
                if (p.equals(presetId)) {
                    isProtruding = true;
                    break;
                }
            }
            for (float angle : angles) {
                for (float strokeDp : strokes) {
                    Bitmap bmp = Bitmap.createBitmap(total, total, Bitmap.Config.ARGB_8888);
                    try {
                        Canvas canvas = new Canvas(bmp);
                        NexusAvatarFrameStyle style = NexusAvatarFrameStyle.forPreset(presetId)
                                .toBuilder()
                                .setGradientAngle(angle)
                                .setStrokeWidthDp(strokeDp)
                                .build();
                        NexusAvatarFrameRenderer.draw(canvas, pad, pad, avatarSize, avatarSize, 1f, style);

                        int visible = 0;
                        int outsideCircle = 0;
                        int outsideEnvelope = 0;
                        for (int y = 0; y < total; y++) {
                            for (int x = 0; x < total; x++) {
                                if (Color.alpha(bmp.getPixel(x, y)) > 0) {
                                    visible++;
                                    double dist = Math.hypot((x + 0.5) - cx, (y + 0.5) - cy);
                                    if (dist > avatarRadius + 2.0) {
                                        outsideCircle++;
                                    }
                                    if (dist > maxEnvelopeRadius) {
                                        outsideEnvelope++;
                                    }
                                }
                            }
                        }
                        assertTrue("Expected visible pixels for " + presetId + " at angle=" + angle, visible > 10);
                        assertEquals("Unexpected huge overflow for " + presetId
                                + " (angle=" + angle + ", stroke=" + strokeDp + ")", 0, outsideEnvelope);
                        if (isProtruding) {
                            assertTrue("Expected protruding ornament pixels outside circle for " + presetId
                                    + " (angle=" + angle + ", stroke=" + strokeDp + ")", outsideCircle > 10);
                        }
                    } finally {
                        bmp.recycle();
                    }
                }
            }
        }
    }

    @Test
    public void decorativePresetsHarmonizeWithUserColorsAndContainNoHardcodedCartoonOrange() {
        String[] harmonizedPresets = new String[]{
                NexusAvatarFrameStyle.PRESET_CAPYBARA_CROWN,
                NexusAvatarFrameStyle.PRESET_CAT_EARS,
                NexusAvatarFrameStyle.PRESET_SAKURA_WREATH,
                NexusAvatarFrameStyle.PRESET_WINTER_FROST,
                NexusAvatarFrameStyle.PRESET_DEVIL_HORNS,
                NexusAvatarFrameStyle.PRESET_ANGEL_HALO,
                NexusAvatarFrameStyle.PRESET_FOX_EARS,
                NexusAvatarFrameStyle.PRESET_DRAGON_FLAME,
                NexusAvatarFrameStyle.PRESET_GALAXY_MOON,
                NexusAvatarFrameStyle.PRESET_THUNDER_AURA,
                NexusAvatarFrameStyle.PRESET_RIBBON_BOW,
                NexusAvatarFrameStyle.PRESET_ROYAL_DIAMOND
        };
        int size = 128;
        for (String presetId : harmonizedPresets) {
            Bitmap cyanBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Bitmap magentaBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            try {
                NexusAvatarFrameStyle cyanStyle = NexusAvatarFrameStyle.forPreset(presetId)
                        .toBuilder()
                        .setPrimaryColor(0xFF00E5FF)
                        .setSecondaryColor(0xFFB2FEFA)
                        .build();
                NexusAvatarFrameStyle magentaStyle = NexusAvatarFrameStyle.forPreset(presetId)
                        .toBuilder()
                        .setPrimaryColor(0xFFFF2E9F)
                        .setSecondaryColor(0xFFFFCCE6)
                        .build();

                NexusAvatarFrameRenderer.draw(new Canvas(cyanBmp), 0, 0, size, size, 1f, cyanStyle);
                NexusAvatarFrameRenderer.draw(new Canvas(magentaBmp), 0, 0, size, size, 1f, magentaStyle);

                int diffPixels = 0;
                int hardcodedCartoonOrange = 0;
                for (int y = 0; y < size; y++) {
                    for (int x = 0; x < size; x++) {
                        int c1 = cyanBmp.getPixel(x, y);
                        int c2 = magentaBmp.getPixel(x, y);
                        if (c1 != c2) {
                            diffPixels++;
                        }
                        if (Color.alpha(c1) > 128) {
                            int r = Color.red(c1);
                            int g = Color.green(c1);
                            int b = Color.blue(c1);
                            if (r > 230 && g > 120 && g < 165 && b < 40) {
                                hardcodedCartoonOrange++;
                            }
                        }
                    }
                }
                assertTrue("Expected color change for " + presetId, diffPixels > 100);
                assertEquals("Unexpected hardcoded cartoon orange in " + presetId, 0, hardcodedCartoonOrange);
            } finally {
                cyanBmp.recycle();
                magentaBmp.recycle();
            }
        }
    }

    @Test
    public void loadBitmapAsyncAlwaysInvokesCallbackWithNullForMissingPath() {
        AtomicReference<Bitmap> received = new AtomicReference<>();
        CountDownLatch latch1 = new CountDownLatch(1);
        AtomicBoolean called = new AtomicBoolean(false);

        NexusAvatarFrameRenderer.loadBitmapAsync("/nonexistent/path/missing_doodle.png", bmp -> {
            called.set(true);
            received.set(bmp);
            latch1.countDown();
        });
        awaitMainLooper(latch1);

        assertTrue("Callback must be invoked so UI dialogs never hang", called.get());
        assertNull(received.get());

        // Also verify empty/null path invokes callback
        called.set(false);
        CountDownLatch latch2 = new CountDownLatch(1);
        NexusAvatarFrameRenderer.loadBitmapAsync(null, bmp -> {
            called.set(true);
            received.set(bmp);
            latch2.countDown();
        });
        awaitMainLooper(latch2);
        assertTrue(called.get());
        assertNull(received.get());
    }

    private static void awaitMainLooper(CountDownLatch latch) {
        long deadline = System.currentTimeMillis() + 2000L;
        while (latch.getCount() > 0 && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (latch.getCount() == 0) {
                break;
            }
            try {
                latch.await(20, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
