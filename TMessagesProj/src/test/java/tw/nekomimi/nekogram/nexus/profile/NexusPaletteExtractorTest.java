package tw.nekomimi.nekogram.nexus.profile;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import androidx.core.graphics.ColorUtils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;

import java.io.File;
import java.io.FileOutputStream;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class NexusPaletteExtractorTest {

    @Before
    public void setUp() {
        ApplicationLoader.applicationContext = RuntimeEnvironment.getApplication();
        NexusProfileConfig.resetCacheForTesting();
        NexusProfileConfig.resetToDefaults();
    }

    @After
    public void tearDown() {
        NexusProfileConfig.resetToDefaults();
        NexusProfileConfig.resetCacheForTesting();
    }

    @Test
    public void extractNullBitmap_returnsSafeDefault() {
        NexusPaletteExtractor.PaletteResult result = NexusPaletteExtractor.extract(null);
        assertEquals(NexusPaletteExtractor.DEFAULT_PRIMARY, result.primaryColor);
        assertEquals(NexusPaletteExtractor.DEFAULT_SECONDARY, result.secondaryColor);
        assertEquals(NexusPaletteExtractor.DEFAULT_ACCENT, result.accentColor);
        assertFalse(result.isLightBackdrop);
        assertEquals(NexusPaletteExtractor.TEXT_LIGHT, result.onGlassTextColor);
    }

    @Test
    public void extractDarkBitmap_detectsDarkAndHighContrastWhiteText() {
        Bitmap bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(0xFF101B33);
        try {
            NexusPaletteExtractor.PaletteResult result = NexusPaletteExtractor.extract(bmp);
            assertFalse(result.isLightBackdrop);
            assertEquals(NexusPaletteExtractor.TEXT_LIGHT, result.onGlassTextColor);
            double contrast = ColorUtils.calculateContrast(result.onGlassTextColor, result.primaryColor);
            assertTrue("Expected WCAG contrast >= 4.5, got " + contrast, contrast >= 4.5);
        } finally {
            bmp.recycle();
        }
    }

    @Test
    public void extractLightBitmap_detectsLightAndHighContrastDarkText() {
        Bitmap bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(0xFFEAF2FC);
        try {
            NexusPaletteExtractor.PaletteResult result = NexusPaletteExtractor.extract(bmp);
            assertTrue(result.isLightBackdrop);
            assertEquals(NexusPaletteExtractor.TEXT_DARK, result.onGlassTextColor);
            double contrast = ColorUtils.calculateContrast(result.onGlassTextColor, result.primaryColor);
            assertTrue("Expected WCAG contrast >= 4.5, got " + contrast, contrast >= 4.5);
        } finally {
            bmp.recycle();
        }
    }

    @Test
    public void extractColorfulBitmap_findsDominantAndVibrantAccent() {
        Bitmap bmp = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        Paint p = new Paint();
        // 70% deep indigo
        p.setColor(0xFF16224A);
        canvas.drawRect(0, 0, 120, 120, p);
        // 30% vibrant coral-orange accent stripe
        p.setColor(0xFFFF6A3D);
        canvas.drawRect(0, 84, 120, 120, p);

        try {
            NexusPaletteExtractor.PaletteResult result = NexusPaletteExtractor.extract(bmp);
            assertFalse(result.isLightBackdrop);
            assertNotEquals(result.primaryColor, result.secondaryColor);

            float[] accentHsl = new float[3];
            ColorUtils.colorToHSL(result.accentColor, accentHsl);
            assertTrue("Accent should be vibrant (sat >= 0.4), got " + accentHsl[1], accentHsl[1] >= 0.4f);
            assertTrue("Accent lightness should be readable, got " + accentHsl[2],
                    accentHsl[2] >= 0.30f && accentHsl[2] <= 0.75f);
        } finally {
            bmp.recycle();
        }
    }

    @Test
    public void extractMuddyGrayBitmap_avoidsMuddyGrayAccent() {
        Bitmap bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(0xFF6E6D6A);
        try {
            NexusPaletteExtractor.PaletteResult result = NexusPaletteExtractor.extract(bmp);
            float[] accentHsl = new float[3];
            ColorUtils.colorToHSL(result.accentColor, accentHsl);
            assertTrue("Fallback accent should not be muddy gray (sat >= 0.4), got " + accentHsl[1],
                    accentHsl[1] >= 0.4f);
        } finally {
            bmp.recycle();
        }
    }

    @Test
    public void effectiveLightBackdrop_respectsDimAlpha() {
        assertTrue(NexusPaletteExtractor.isEffectiveLightBackdrop(0xFFE8F1FA, 0xFFD0E3F5, true, 0));
        assertFalse(NexusPaletteExtractor.isEffectiveLightBackdrop(0xFFE8F1FA, 0xFFD0E3F5, true, 65));
    }

    @Test
    public void configDefaultsClampingPresetsAndReset() {
        assertFalse(NexusProfileConfig.isCustomBackdropEnabled());
        assertEquals(NexusProfileConfig.BackdropMode.NONE, NexusProfileConfig.getBackdropMode());
        assertEquals(NexusProfileConfig.DEFAULT_BLUR_RADIUS, NexusProfileConfig.getBlurRadius());
        assertEquals(NexusProfileConfig.DEFAULT_DIM_ALPHA, NexusProfileConfig.getDimAlpha());
        assertEquals(NexusProfileConfig.DEFAULT_LIQUID_GLASS_STRENGTH, NexusProfileConfig.getLiquidGlassStrength());
        assertTrue(NexusProfileConfig.isAdaptiveButtonsEnabled());

        NexusProfileConfig.setBlurRadius(99);
        assertEquals(NexusProfileConfig.MAX_BLUR_RADIUS, NexusProfileConfig.getBlurRadius());
        NexusProfileConfig.setBlurRadius(-5);
        assertEquals(NexusProfileConfig.MIN_BLUR_RADIUS, NexusProfileConfig.getBlurRadius());

        NexusProfileConfig.setDimAlpha(95);
        assertEquals(NexusProfileConfig.MAX_DIM_ALPHA, NexusProfileConfig.getDimAlpha());
        NexusProfileConfig.setDimAlpha(-10);
        assertEquals(NexusProfileConfig.MIN_DIM_ALPHA, NexusProfileConfig.getDimAlpha());

        NexusProfileConfig.setLiquidGlassStrength(140);
        assertEquals(NexusProfileConfig.MAX_LIQUID_GLASS_STRENGTH, NexusProfileConfig.getLiquidGlassStrength());

        long vBefore = NexusProfileConfig.getConfigVersion();
        NexusProfileConfig.setBackdropMode(NexusProfileConfig.BackdropMode.PRESET_WINTER_FROST);
        assertTrue(NexusProfileConfig.isCustomBackdropEnabled());
        assertEquals(NexusProfileConfig.BackdropMode.PRESET_WINTER_FROST, NexusProfileConfig.getBackdropMode());
        assertEquals(NexusProfileConfig.BackdropMode.PRESET_WINTER_FROST.defaultPrimary, NexusProfileConfig.getPrimaryColor());
        assertEquals(NexusProfileConfig.BackdropMode.PRESET_WINTER_FROST.defaultAccent, NexusProfileConfig.getAccentColor());
        assertTrue(NexusProfileConfig.isLightBackdrop());
        assertTrue(NexusProfileConfig.getConfigVersion() > vBefore);

        NexusProfileConfig.resetToDefaults();
        assertFalse(NexusProfileConfig.isCustomBackdropEnabled());
        assertEquals(NexusProfileConfig.BackdropMode.NONE, NexusProfileConfig.getBackdropMode());
        assertEquals(NexusProfileConfig.DEFAULT_BLUR_RADIUS, NexusProfileConfig.getBlurRadius());
        assertEquals(NexusProfileConfig.DEFAULT_DIM_ALPHA, NexusProfileConfig.getDimAlpha());
        assertEquals(NexusProfileConfig.DEFAULT_LIQUID_GLASS_STRENGTH, NexusProfileConfig.getLiquidGlassStrength());
        assertTrue(NexusProfileConfig.isAdaptiveButtonsEnabled());
    }

    @Test
    public void cachedPaletteSwitchesTextColorWhenDimIncreasesOnLightPreset() {
        NexusProfileConfig.setBackdropMode(NexusProfileConfig.BackdropMode.PRESET_WINTER_FROST);
        NexusProfileConfig.setDimAlpha(0);
        NexusPaletteExtractor.PaletteResult bright = NexusProfileConfig.getCachedPalette();
        assertEquals(NexusPaletteExtractor.TEXT_DARK, bright.onGlassTextColor);

        NexusProfileConfig.setDimAlpha(65);
        NexusPaletteExtractor.PaletteResult dimmed = NexusProfileConfig.getCachedPalette();
        assertEquals(NexusPaletteExtractor.TEXT_LIGHT, dimmed.onGlassTextColor);
        int baseBg = ColorUtils.blendARGB(
                NexusProfileConfig.getPrimaryColor(),
                NexusProfileConfig.getSecondaryColor(),
                0.35f);
        int effBg = ColorUtils.blendARGB(baseBg, Color.BLACK, 0.65f);
        double contrast = ColorUtils.calculateContrast(dimmed.onGlassTextColor, effBg);
        assertTrue("Expected contrast >= 4.5 on dimmed Winter Frost, got " + contrast, contrast >= 4.5);
    }

    @Test
    public void imageVersionStableOnEffectChangesAndCustomPaletteSurvivesPresetSwitch() {
        Bitmap custom = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888);
        custom.eraseColor(0xFF8E24AA);
        try {
            long iv0 = NexusProfileConfig.getImageVersion();
            assertTrue(NexusProfileConfig.saveCustomBackdropBitmap(custom));
            long iv1 = NexusProfileConfig.getImageVersion();
            assertTrue(iv1 > iv0);
            int customPrimary = NexusProfileConfig.getPrimaryColor();

            // Effect sliders must NOT bump IMAGE_VERSION
            NexusProfileConfig.setBlurRadius(15);
            NexusProfileConfig.setDimAlpha(35);
            NexusProfileConfig.setLiquidGlassStrength(40);
            assertEquals(iv1, NexusProfileConfig.getImageVersion());

            // Switching to a preset and back restores the custom image palette
            NexusProfileConfig.setBackdropMode(NexusProfileConfig.BackdropMode.PRESET_WINTER_FROST);
            assertEquals(NexusProfileConfig.BackdropMode.PRESET_WINTER_FROST.defaultPrimary,
                    NexusProfileConfig.getPrimaryColor());
            NexusProfileConfig.setBackdropMode(NexusProfileConfig.BackdropMode.CUSTOM_IMAGE);
            assertEquals(customPrimary, NexusProfileConfig.getPrimaryColor());

            // Removing image bumps IMAGE_VERSION and clears file flag
            NexusProfileConfig.removeCustomBackdropImage();
            assertTrue(NexusProfileConfig.getImageVersion() > iv1);
            assertFalse(NexusProfileConfig.hasCustomBackdropFile());
        } finally {
            custom.recycle();
        }
    }

    @Test
    public void adaptiveButtonTint_matchesProfileActionsLightThreshold() {
        for (NexusProfileConfig.BackdropMode preset : NexusProfileConfig.BackdropMode.presets()) {
            int tint = NexusPaletteExtractor.computeAdaptiveButtonTint(
                    preset.defaultPrimary, preset.defaultSecondary, preset.defaultAccent,
                    preset.defaultLight, NexusProfileConfig.DEFAULT_LIQUID_GLASS_STRENGTH, true);
            float brightness = AndroidUtilities.computePerceivedBrightness(tint);
            if (preset.defaultLight) {
                assertTrue("Light preset " + preset + " tint should exceed 0.72 brightness, got " + brightness,
                        brightness > 0.72f);
            } else {
                assertTrue("Dark preset " + preset + " tint should be <= 0.72 brightness, got " + brightness,
                        brightness <= 0.72f);
            }
        }
        // Extreme cases: light backdrop with pure black accent, dark backdrop with pure white accent
        int lightWithDarkAccent = NexusPaletteExtractor.computeAdaptiveButtonTint(
                0xFFEAF2FC, 0xFFD0E0F5, 0xFF000000, true, 100, true);
        assertTrue("Light backdrop with black accent should exceed 0.72 brightness, got "
                + AndroidUtilities.computePerceivedBrightness(lightWithDarkAccent),
                AndroidUtilities.computePerceivedBrightness(lightWithDarkAccent) > 0.72f);

        int darkWithLightAccent = NexusPaletteExtractor.computeAdaptiveButtonTint(
                0xFF101828, 0xFF1E293B, 0xFFFFFFFF, false, 100, true);
        assertTrue("Dark backdrop with white accent should be <= 0.72 brightness, got "
                + AndroidUtilities.computePerceivedBrightness(darkWithLightAccent),
                AndroidUtilities.computePerceivedBrightness(darkWithLightAccent) <= 0.72f);
    }

    @Test
    public void importCustomBackdropImageFromFilePath_persistsAndExtractsPalette() throws Exception {
        File tempFile = File.createTempFile("nexus_backdrop_test", ".jpg",
                RuntimeEnvironment.getApplication().getCacheDir());
        Bitmap src = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(src);
        Paint p = new Paint();
        p.setColor(0xFF0F2942);
        canvas.drawRect(0, 0, 120, 80, p);
        p.setColor(0xFF28E0B9);
        canvas.drawRect(0, 56, 120, 80, p);
        try (FileOutputStream out = new FileOutputStream(tempFile)) {
            assertTrue(src.compress(Bitmap.CompressFormat.JPEG, 92, out));
        } finally {
            src.recycle();
        }

        Bitmap imported = null;
        try {
            imported = NexusProfileConfig.importCustomBackdropImage(
                    RuntimeEnvironment.getApplication(), tempFile.getAbsolutePath(), null);
            assertNotNull(imported);
            assertFalse(imported.isRecycled());
            assertTrue(NexusProfileConfig.hasCustomBackdropFile());
            assertEquals(NexusProfileConfig.BackdropMode.CUSTOM_IMAGE, NexusProfileConfig.getBackdropMode());
            assertTrue(NexusProfileConfig.isCustomBackdropEnabled());
            assertFalse(NexusProfileConfig.isLightBackdrop());
        } finally {
            if (imported != null && !imported.isRecycled()) {
                imported.recycle();
            }
            //noinspection ResultOfMethodCallIgnored
            tempFile.delete();
        }
    }

    @Test
    public void allEightPresetsRenderValidBackdropAndSectionsBitmaps() {
        NexusProfileConfig.BackdropMode[] presets = NexusProfileConfig.BackdropMode.presets();
        assertEquals(8, presets.length);
        for (NexusProfileConfig.BackdropMode preset : presets) {
            NexusProfileBackdropRenderer.RenderOutput out = NexusProfileBackdropRenderer.renderPreset(
                    preset, 180, 240, 6, 20, 75, preset.defaultAccent, true, preset.defaultLight);
            try {
                assertNotNull(out.backdropBitmap);
                assertNotNull(out.sectionsBitmap);
                assertFalse(out.backdropBitmap.isRecycled());
                assertFalse(out.sectionsBitmap.isRecycled());
                assertTrue(out.backdropBitmap.getWidth() > 0 && out.backdropBitmap.getHeight() > 0);
            } finally {
                if (!out.backdropBitmap.isRecycled()) {
                    out.backdropBitmap.recycle();
                }
                if (!out.sectionsBitmap.isRecycled()) {
                    out.sectionsBitmap.recycle();
                }
            }
        }
    }
}
