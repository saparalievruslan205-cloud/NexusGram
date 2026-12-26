package tw.nekomimi.nekogram.nexus.bubbles;

import android.app.Application;
import android.util.Base64;

import androidx.core.graphics.ColorUtils;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.ApplicationLoader;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class NexusBubbleCodecTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Before
    public void setUp() {
        ApplicationLoader.applicationContext = RuntimeEnvironment.getApplication();
        NexusBubbleConfig.resetCacheForTesting();
        RuntimeEnvironment.getApplication()
                .getSharedPreferences(NexusBubbleConfig.PREFS_NAME, Application.MODE_PRIVATE)
                .edit()
                .clear()
                .commit();
    }

    @After
    public void tearDown() {
        NexusBubbleConfig.resetCacheForTesting();
    }

    @Test
    public void configDefaultsAreDisabledAndZeroOverhead() {
        assertFalse(NexusBubbleConfig.isEnabled());
        assertFalse(NexusBubbleConfig.isSameForBoth());
        assertNull(NexusBubbleConfig.getActiveStyle(true));
        assertNull(NexusBubbleConfig.getActiveStyle(false));

        NexusBubbleStyle out = NexusBubbleConfig.getStyleCopy(true);
        assertEquals(NexusBubbleStyle.PRESET_DEFAULT, out.presetId);
        assertFalse(out.isCustomized());
    }

    @Test
    public void configSupportsSeparateAndSharedOutInStylesAndSavedPresets() {
        NexusBubbleStyle capy = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_CAPYBARA, true);
        NexusBubbleStyle cyber = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_CYBER_HUD, false);

        NexusBubbleConfig.setStyle(true, capy);
        NexusBubbleConfig.setStyle(false, cyber);

        // Still null while master switch is off
        assertNull(NexusBubbleConfig.getActiveStyle(true));
        assertNull(NexusBubbleConfig.getActiveStyle(false));

        NexusBubbleConfig.setEnabled(true);
        assertNotNull(NexusBubbleConfig.getActiveStyle(true));
        assertNotNull(NexusBubbleConfig.getActiveStyle(false));
        assertEquals(NexusBubbleStyle.TAIL_BEAR_EARS, NexusBubbleConfig.getActiveStyle(true).tailMode);
        assertEquals(NexusBubbleStyle.ORNAMENT_CYBER_HUD, NexusBubbleConfig.getActiveStyle(false).ornamentType);

        // Same for both uses outgoing style for both directions
        NexusBubbleConfig.setSameForBoth(true);
        assertEquals(NexusBubbleStyle.TAIL_BEAR_EARS, NexusBubbleConfig.getActiveStyle(false).tailMode);

        // User saved presets CRUD
        NexusBubbleConfig.SavedPreset saved = NexusBubbleConfig.saveUserPreset("My Capy", capy);
        List<NexusBubbleConfig.SavedPreset> presets = NexusBubbleConfig.getSavedPresets();
        assertEquals(1, presets.size());
        assertEquals("My Capy", presets.get(0).name);
        assertTrue(NexusBubbleConfig.deleteUserPreset(saved.id));
        assertTrue(NexusBubbleConfig.getSavedPresets().isEmpty());
    }

    @Test
    public void styleClampsOutOfRangeValues() {
        NexusBubbleStyle s = new NexusBubbleStyle();
        s.cornerRadiusDp = 999;
        s.tailMode = 99;
        s.opacityPercent = 3;
        s.textColorMode = 99;
        s.strokeWidthDp = 25f;
        s.stickerSizeDp = 200;
        s.stickerOffsetXDp = -100;
        s.stickerOffsetYDp = 100;
        s.frameInsetPercent = 90;
        s.gradientAngle = -45;
        s.clamp();

        assertEquals(NexusBubbleStyle.MAX_CORNER_RADIUS_DP, s.cornerRadiusDp);
        assertEquals(NexusBubbleStyle.TAIL_STARLIT, s.tailMode);
        assertEquals(NexusBubbleStyle.MIN_OPACITY_PERCENT, s.opacityPercent);
        assertEquals(NexusBubbleStyle.TEXT_COLOR_DARK, s.textColorMode);
        assertEquals(NexusBubbleStyle.MAX_STROKE_WIDTH_DP, s.strokeWidthDp, 0.001f);
        assertEquals(NexusBubbleStyle.MAX_STICKER_SIZE_DP, s.stickerSizeDp);
        assertEquals(NexusBubbleStyle.MIN_STICKER_OFFSET_DP, s.stickerOffsetXDp);
        assertEquals(NexusBubbleStyle.MAX_STICKER_OFFSET_DP, s.stickerOffsetYDp);
        assertEquals(NexusBubbleStyle.MAX_FRAME_INSET_PERCENT, s.frameInsetPercent);
        assertEquals(315, s.gradientAngle);
    }

    @Test
    public void colorModeSurvivesExportAndRejectsGarbage() throws Exception {
        NexusBubbleStyle style = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_OCEAN, true);
        assertEquals(NexusBubbleStyle.TAIL_WAVE, style.tailMode);
        assertEquals(NexusBubbleStyle.COLORS_DAY_NIGHT, style.colorMode);
        style.colorMode = NexusBubbleStyle.COLORS_THEME;
        NexusBubbleStyle back = NexusBubbleStyle.fromJson(style.toJson(false), false);
        assertEquals(NexusBubbleStyle.COLORS_THEME, back.colorMode);
        assertEquals(NexusBubbleStyle.TAIL_WAVE, back.tailMode);

        // Styles saved by older versions know nothing about color modes and must look the same as before.
        JSONObject old = style.toJson(false);
        old.remove("colorMode");
        assertEquals(NexusBubbleStyle.COLORS_FIXED, NexusBubbleStyle.fromJson(old, false).colorMode);

        style.colorMode = 99;
        assertEquals(NexusBubbleStyle.COLORS_THEME, style.clamp().colorMode);

        JSONObject root = new JSONObject();
        root.put("format", NexusBubbleCodec.FORMAT_ID);
        root.put("version", NexusBubbleCodec.FORMAT_VERSION);
        root.put("name", "Broken");
        JSONObject broken = new NexusBubbleStyle().toJson(false);
        broken.put("colorMode", "red");
        root.put("style", broken);
        try {
            NexusBubbleCodec.decodePreset(root.toString());
            fail("Expected CodecException for a colorMode that is not a number");
        } catch (NexusBubbleCodec.CodecException expected) {
            assertTrue(expected.getMessage().contains("colorMode"));
        }
    }

    @Test
    public void bubblesFollowDayNightAndThemeColors() {
        NexusBubbleStyle ocean = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_OCEAN, false);
        NexusBubbleStyle day = ocean.resolveForTheme(false, false, 0xFFFFFFFF, 0, 0xFF3390EC);
        NexusBubbleStyle night = ocean.resolveForTheme(false, true, 0xFF182533, 0, 0xFF5EB5F7);
        assertNotEquals(day.fillColor1, night.fillColor1);
        assertNotEquals(day.resolveTextColors(0xFFFFFFFF, false).textColor, night.resolveTextColors(0xFF182533, true).textColor);
        // The stored style itself is never recolored
        assertEquals(NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_OCEAN, false).fillColor1, ocean.fillColor1);

        NexusBubbleStyle themed = ocean.copy();
        themed.colorMode = NexusBubbleStyle.COLORS_THEME;
        assertNotEquals(themed.resolveForTheme(false, false, 0xFFFFFFFF, 0, 0xFF3390EC).strokeColor,
                themed.resolveForTheme(false, false, 0xFFFFFFFF, 0, 0xFFE8478B).strokeColor);

        NexusBubbleStyle fixed = ocean.copy();
        fixed.colorMode = NexusBubbleStyle.COLORS_FIXED;
        assertTrue(fixed == fixed.resolveForTheme(false, true, 0xFF182533, 0, 0xFF5EB5F7));
    }

    @Test
    public void resolveAssetFileBlocksPathTraversal() throws Exception {
        File dir = temporaryFolder.newFolder("bubbles");
        assertNull(NexusBubbleConfig.resolveAssetFile("../secret.png", dir));
        assertNull(NexusBubbleConfig.resolveAssetFile("/etc/passwd", dir));
        assertNull(NexusBubbleConfig.resolveAssetFile("sub/file.png", dir));
        assertNull(NexusBubbleConfig.resolveAssetFile("sub\\file.png", dir));
        assertNotNull(NexusBubbleConfig.resolveAssetFile("sticker_123.png", dir));
    }

    @Test
    public void codecRoundTripWithPngLayers() throws Exception {
        File exportDir = temporaryFolder.newFolder("export_assets");
        File importDir = temporaryFolder.newFolder("import_assets");

        byte[] stickerPng = buildMinimalPngHeaderBytes(128, 128);
        byte[] framePng = buildMinimalPngHeaderBytes(256, 256);
        byte[] doodlePng = buildMinimalPngHeaderBytes(320, 160);

        writeBytes(new File(exportDir, "sticker_orig.png"), stickerPng);
        writeBytes(new File(exportDir, "frame_orig.png"), framePng);
        writeBytes(new File(exportDir, "doodle_orig.png"), doodlePng);

        NexusBubbleStyle style = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_SAKURA, true);
        style.customStickerPath = "sticker_orig.png";
        style.customFramePath = "frame_orig.png";
        style.customDoodlePath = "doodle_orig.png";
        style.stickerAnchor = NexusBubbleStyle.ANCHOR_TOP_LEFT;
        style.stickerSizeDp = 42;
        style.frameInsetPercent = 30;

        String exported = NexusBubbleCodec.exportPreset("Sakura Pro", style, exportDir, true);
        assertTrue(exported.startsWith(NexusBubbleCodec.CLIPBOARD_PREFIX));
        // Local filenames must NOT leak into exported JSON
        assertFalse(exported.contains("sticker_orig.png"));

        NexusBubbleCodec.ImportedPreset imported = NexusBubbleCodec.importPreset(exported, importDir);
        assertEquals("Sakura Pro", imported.name);
        assertEquals(NexusBubbleStyle.TAIL_CLOUD, imported.style.tailMode);
        assertEquals(NexusBubbleStyle.ORNAMENT_SPARKLES, imported.style.ornamentType);
        assertEquals(NexusBubbleStyle.ANCHOR_TOP_LEFT, imported.style.stickerAnchor);
        assertEquals(42, imported.style.stickerSizeDp);
        assertEquals(30, imported.style.frameInsetPercent);

        assertNotNull(imported.style.customStickerPath);
        assertNotNull(imported.style.customFramePath);
        assertNotNull(imported.style.customDoodlePath);
        assertNotEquals("sticker_orig.png", imported.style.customStickerPath);
        assertTrue(new File(importDir, imported.style.customStickerPath).isFile());
        assertTrue(new File(importDir, imported.style.customFramePath).isFile());
        assertTrue(new File(importDir, imported.style.customDoodlePath).isFile());
    }

    @Test
    public void codecRejectsPayloadOverMaxSize() {
        byte[] oversized = new byte[NexusBubbleCodec.MAX_PAYLOAD_BYTES + 1];
        try {
            NexusBubbleCodec.decodePreset(oversized);
            fail("Expected CodecException for payload > 1.5 MB");
        } catch (NexusBubbleCodec.CodecException expected) {
            assertTrue(expected.getMessage().contains("size"));
        }
    }

    @Test
    public void codecRejectsLayerExceeding512Px() throws Exception {
        byte[] tooBigPng = buildMinimalPngHeaderBytes(513, 512);
        JSONObject root = new JSONObject();
        root.put("format", NexusBubbleCodec.FORMAT_ID);
        root.put("version", NexusBubbleCodec.FORMAT_VERSION);
        root.put("name", "Huge");
        root.put("style", new NexusBubbleStyle().toJson(false));
        JSONObject layers = new JSONObject();
        layers.put("sticker", Base64.encodeToString(tooBigPng, Base64.NO_WRAP));
        root.put("layers", layers);

        try {
            NexusBubbleCodec.decodePreset(root.toString());
            fail("Expected CodecException for 513x512 image");
        } catch (NexusBubbleCodec.CodecException expected) {
            assertTrue(expected.getMessage().contains("512"));
        }
    }

    @Test
    public void codecStripsInjectedPathsAndRejectsMalformedJson() throws Exception {
        // Injected local path inside style JSON must be ignored
        JSONObject styleJson = new NexusBubbleStyle().toJson(false);
        styleJson.put("customStickerPath", "../../etc/passwd");
        styleJson.put("customFramePath", "/sdcard/evil.png");

        JSONObject root = new JSONObject();
        root.put("format", NexusBubbleCodec.FORMAT_ID);
        root.put("version", NexusBubbleCodec.FORMAT_VERSION);
        root.put("name", "Untrusted");
        root.put("style", styleJson);

        NexusBubbleCodec.DecodedPreset decoded = NexusBubbleCodec.decodePreset(root.toString());
        assertNull(decoded.style.customStickerPath);
        assertNull(decoded.style.customFramePath);
        assertNull(decoded.style.customDoodlePath);

        // Invalid color type
        JSONObject badStyle = new NexusBubbleStyle().toJson(false);
        badStyle.put("fillColor1", "not-a-color");
        root.put("style", badStyle);
        try {
            NexusBubbleCodec.decodePreset(root.toString());
            fail("Expected CodecException for invalid color");
        } catch (NexusBubbleCodec.CodecException expected) {
            assertTrue(expected.getMessage().contains("color"));
        }

        // Wrong format
        root.put("style", new NexusBubbleStyle().toJson(false));
        root.put("format", "other");
        try {
            NexusBubbleCodec.decodePreset(root.toString());
            fail("Expected CodecException for wrong format");
        } catch (NexusBubbleCodec.CodecException expected) {
            assertTrue(expected.getMessage().contains("format"));
        }

        // Non-image garbage in layer
        root.put("format", NexusBubbleCodec.FORMAT_ID);
        JSONObject badLayers = new JSONObject();
        badLayers.put("doodle", Base64.encodeToString("not a png at all 1234567890".getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
        root.put("layers", badLayers);
        try {
            NexusBubbleCodec.decodePreset(root.toString());
            fail("Expected CodecException for non-image layer");
        } catch (NexusBubbleCodec.CodecException expected) {
            assertTrue(expected.getMessage().contains("valid"));
        }
    }

    @Test
    public void tiktokPresetsAndStylePairWorkAndHaveReadableContrast() throws Exception {
        NexusBubbleStyle out = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_TIKTOK_BLUE, true);
        NexusBubbleStyle in = NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_TIKTOK_BLUE, false);
        assertEquals(NexusBubbleStyle.TAIL_NONE, out.tailMode);
        assertEquals(NexusBubbleStyle.TAIL_NONE, in.tailMode);
        assertEquals(NexusBubbleStyle.ORNAMENT_NONE, out.ornamentType);

        NexusBubbleConfig.setSameForBoth(true);
        NexusBubbleConfig.setEnabled(true);
        NexusBubbleConfig.setStylePair(out, in);
        assertFalse(NexusBubbleConfig.isSameForBoth());
        assertEquals(NexusBubbleStyle.PRESET_TIKTOK_BLUE, NexusBubbleConfig.getActiveStyle(true).presetId);
        assertEquals(NexusBubbleStyle.PRESET_TIKTOK_BLUE, NexusBubbleConfig.getActiveStyle(false).presetId);
        assertEquals(NexusBubbleStyle.FILL_GRADIENT, NexusBubbleConfig.getActiveStyle(true).fillType);
        assertEquals(NexusBubbleStyle.FILL_SOLID, NexusBubbleConfig.getActiveStyle(false).fillType);

        // Verify new TikTok presets exist and are distinct from default
        String[] newPresets = new String[]{
                NexusBubbleStyle.PRESET_TIKTOK_BLUE,
                NexusBubbleStyle.PRESET_TIKTOK_PULSE,
                NexusBubbleStyle.PRESET_SUNSET,
                NexusBubbleStyle.PRESET_MINT
        };
        for (String id : newPresets) {
            NexusBubbleStyle pOut = NexusBubbleStyle.createPreset(id, true);
            NexusBubbleStyle pIn = NexusBubbleStyle.createPreset(id, false);
            assertTrue(id + " out customized", pOut.isCustomized());
            assertTrue(id + " in customized", pIn.isCustomized());
        }

        // Default preset keeps stock theme text colors
        assertNull(NexusBubbleStyle.createPreset(NexusBubbleStyle.PRESET_DEFAULT, true).resolveTextColors(0xFF2B5278, true));

        // Verify all 21 built-in presets (default + 20 custom) exist and have readable contrast >= 3.0
        assertEquals(25, NexusBubbleStyle.BUILT_IN_PRESETS.length);
        for (String presetId : NexusBubbleStyle.BUILT_IN_PRESETS) {
            if (NexusBubbleStyle.PRESET_DEFAULT.equals(presetId)) {
                continue;
            }
            for (boolean isOut : new boolean[]{false, true}) {
                NexusBubbleStyle style = NexusBubbleStyle.createPreset(presetId, isOut);
                NexusBubbleStyle.TextColors tc = style.resolveTextColors(0xFF1F2937, true);
                assertNotNull("Expected auto text color for " + presetId + " out=" + isOut, tc);
                int bg = style.fillType == NexusBubbleStyle.FILL_SOLID
                        ? (style.fillColor1 | 0xFF000000)
                        : ColorUtils.blendARGB(style.fillColor1 | 0xFF000000, style.fillColor2 | 0xFF000000, 0.5f);
                if (style.fillType == NexusBubbleStyle.FILL_TRANSPARENT_GLASS) {
                    bg = ColorUtils.blendARGB(0xFF121826, bg, style.opacityPercent / 100f);
                } else if (style.opacityPercent < 100) {
                    bg = ColorUtils.blendARGB(0xFF1F2937, bg, style.opacityPercent / 100f);
                }
                double contrast = ColorUtils.calculateContrast(tc.textColor | 0xFF000000, bg);
                assertTrue("Low contrast " + contrast + " for " + presetId + " out=" + isOut, contrast >= 3.0);
            }
        }

        // textColorMode JSON round-trip & missing field fallback
        NexusBubbleStyle custom = new NexusBubbleStyle();
        custom.textColorMode = NexusBubbleStyle.TEXT_COLOR_DARK;
        JSONObject json = custom.toJson(false);
        assertEquals(NexusBubbleStyle.TEXT_COLOR_DARK, NexusBubbleStyle.fromJson(json, false).textColorMode);
        json.remove("textColorMode");
        assertEquals(NexusBubbleStyle.TEXT_COLOR_AUTO, NexusBubbleStyle.fromJson(json, false).textColorMode);
    }

    @Test
    public void accentColorHarmonizationAndCodecRoundTrip() throws Exception {
        // Dark bubble -> lighter harmonized accent; light bubble -> darker harmonized accent
        NexusBubbleStyle darkBlue = new NexusBubbleStyle();
        darkBlue.fillType = NexusBubbleStyle.FILL_SOLID;
        darkBlue.fillColor1 = 0xFF1D6FF2;
        darkBlue.accentColorAuto = true;
        int darkAccent = darkBlue.resolveAccentColor(0xFF000000);
        assertTrue("Dark bubble accent must be lighter", ColorUtils.calculateLuminance(darkAccent) > ColorUtils.calculateLuminance(0xFF1D6FF2));

        NexusBubbleStyle lightPeach = new NexusBubbleStyle();
        lightPeach.fillType = NexusBubbleStyle.FILL_SOLID;
        lightPeach.fillColor1 = 0xFFFDF2F8;
        lightPeach.accentColorAuto = true;
        int lightAccent = lightPeach.resolveAccentColor(0xFFFFFFFF);
        assertTrue("Light bubble accent must be darker", ColorUtils.calculateLuminance(lightAccent) < ColorUtils.calculateLuminance(0xFFFDF2F8));

        // Manual override marks style customized and forces opaque if alpha is too low
        NexusBubbleStyle manual = new NexusBubbleStyle();
        manual.accentColorAuto = false;
        manual.accentColor = 0x10FFD166;
        assertTrue(manual.isCustomized());
        assertEquals(0xFFFFD166, manual.resolveAccentColor(0xFF000000));

        // JSON round-trip & missing-field fallback
        JSONObject json = manual.toJson(false);
        NexusBubbleStyle restored = NexusBubbleStyle.fromJson(json, false);
        assertFalse(restored.accentColorAuto);
        assertEquals(0x10FFD166, restored.accentColor);
        json.remove("accentColorAuto");
        json.remove("accentColor");
        NexusBubbleStyle fallback = NexusBubbleStyle.fromJson(json, false);
        assertTrue(fallback.accentColorAuto);
        assertEquals(0xFFFFFFFF, fallback.accentColor);

        // Codec validates accentColor & accentColorAuto types
        JSONObject root = new JSONObject();
        root.put("format", NexusBubbleCodec.FORMAT_ID);
        root.put("version", NexusBubbleCodec.FORMAT_VERSION);
        root.put("name", "AccentBad");
        JSONObject badColor = new NexusBubbleStyle().toJson(false);
        badColor.put("accentColor", "bad");
        root.put("style", badColor);
        try {
            NexusBubbleCodec.decodePreset(root.toString());
            fail("Expected CodecException for non-numeric accentColor");
        } catch (NexusBubbleCodec.CodecException expected) {
            assertTrue(expected.getMessage().contains("accentColor"));
        }

        JSONObject badAuto = new NexusBubbleStyle().toJson(false);
        badAuto.put("accentColorAuto", "yes");
        root.put("style", badAuto);
        try {
            NexusBubbleCodec.decodePreset(root.toString());
            fail("Expected CodecException for non-boolean accentColorAuto");
        } catch (NexusBubbleCodec.CodecException expected) {
            assertTrue(expected.getMessage().contains("accentColorAuto"));
        }
    }

    @Test
    public void ensureReadableColorProtectsSecondaryHeadersAndNames() {
        NexusBubbleStyle darkBubble = new NexusBubbleStyle();
        darkBubble.fillType = NexusBubbleStyle.FILL_SOLID;
        darkBubble.fillColor1 = 0xFF0F172A;
        darkBubble.textColorMode = NexusBubbleStyle.TEXT_COLOR_AUTO;

        // Low-contrast dark navy text on dark bubble must be replaced with readable light link color
        int adjustedOnDark = darkBubble.ensureReadableColor(0xFF1E293B, 0xFF0F172A, true);
        assertTrue("Expected contrast >= 3.0 on dark bubble, got "
                + ColorUtils.calculateContrast(adjustedOnDark | 0xFF000000, 0xFF0F172A),
                ColorUtils.calculateContrast(adjustedOnDark | 0xFF000000, 0xFF0F172A) >= 3.0);

        // Already readable bright green stays untouched
        assertEquals(0xFF4ADE80, darkBubble.ensureReadableColor(0xFF4ADE80, 0xFF0F172A, true));

        // Light bubble replaces near-white candidate color with readable dark link color
        NexusBubbleStyle lightBubble = new NexusBubbleStyle();
        lightBubble.fillType = NexusBubbleStyle.FILL_SOLID;
        lightBubble.fillColor1 = 0xFFFDF2F8;
        lightBubble.textColorMode = NexusBubbleStyle.TEXT_COLOR_AUTO;
        int adjustedOnLight = lightBubble.ensureReadableColor(0xFFFFFFFF, 0xFFFFFFFF, false);
        assertTrue("Expected contrast >= 3.0 on light bubble, got "
                + ColorUtils.calculateContrast(adjustedOnLight | 0xFF000000, 0xFFFDF2F8),
                ColorUtils.calculateContrast(adjustedOnLight | 0xFF000000, 0xFFFDF2F8) >= 3.0);
        // Already readable dark blue stays untouched
        assertEquals(0xFF1D4ED8, lightBubble.ensureReadableColor(0xFF1D4ED8, 0xFFFFFFFF, false));

        // Forced light/dark/theme modes behave strictly
        NexusBubbleStyle forcedTheme = darkBubble.copy();
        forcedTheme.textColorMode = NexusBubbleStyle.TEXT_COLOR_THEME;
        assertEquals(0xFF1E293B, forcedTheme.ensureReadableColor(0xFF1E293B, 0xFF0F172A, true));

        NexusBubbleStyle forcedLight = darkBubble.copy();
        forcedLight.textColorMode = NexusBubbleStyle.TEXT_COLOR_LIGHT;
        assertTrue(ColorUtils.calculateContrast(forcedLight.ensureReadableColor(0xFF18181B, 0xFF0F172A, true) | 0xFF000000, 0xFF18181B) >= 3.0);

        NexusBubbleStyle forcedDark = lightBubble.copy();
        forcedDark.textColorMode = NexusBubbleStyle.TEXT_COLOR_DARK;
        assertTrue(ColorUtils.calculateContrast(forcedDark.ensureReadableColor(0xFFFFFFFF, 0xFFFFFFFF, false) | 0xFF000000, 0xFFFFFFFF) >= 3.0);
    }

    @Test
    public void pruneUnusedAssetsDeletesOnlyOrphans() throws Exception {
        File dir = temporaryFolder.newFolder("prune_assets");
        File activeOutFile = new File(dir, "sticker_out.png");
        File activeInFile = new File(dir, "frame_in.png");
        File savedPresetFile = new File(dir, "doodle_saved.png");
        File orphanFile = new File(dir, "sticker_orphan.png");
        writeBytes(activeOutFile, buildMinimalPngHeaderBytes(16, 16));
        writeBytes(activeInFile, buildMinimalPngHeaderBytes(16, 16));
        writeBytes(savedPresetFile, buildMinimalPngHeaderBytes(16, 16));
        writeBytes(orphanFile, buildMinimalPngHeaderBytes(16, 16));

        NexusBubbleStyle out = new NexusBubbleStyle();
        out.customStickerPath = activeOutFile.getName();
        NexusBubbleStyle in = new NexusBubbleStyle();
        in.customFramePath = activeInFile.getName();
        NexusBubbleConfig.setStylePair(out, in);

        NexusBubbleStyle saved = new NexusBubbleStyle();
        saved.customDoodlePath = savedPresetFile.getName();
        NexusBubbleConfig.saveUserPreset("Saved With Doodle", saved);

        int deleted = NexusBubbleConfig.pruneUnusedAssets(dir, 0L);
        assertEquals(1, deleted);
        assertTrue(activeOutFile.isFile());
        assertTrue(activeInFile.isFile());
        assertTrue(savedPresetFile.isFile());
        assertFalse(orphanFile.isFile());
    }

    private static byte[] buildMinimalPngHeaderBytes(int width, int height) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(bos);
        // 8-byte PNG signature
        dos.write(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
        // IHDR length (13) + chunk type "IHDR"
        dos.writeInt(13);
        dos.writeBytes("IHDR");
        dos.writeInt(width);
        dos.writeInt(height);
        // bit depth, color type, compression, filter, interlace
        dos.write(new byte[]{8, 6, 0, 0, 0});
        // dummy CRC
        dos.writeInt(0);
        dos.flush();
        return bos.toByteArray();
    }

    private static void writeBytes(File file, byte[] data) throws Exception {
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(data);
        }
    }
}
