package tw.nekomimi.nekogram.nexus.bubbles;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Complete style configuration for a Nexus Bubble Studio message bubble.
 */
public final class NexusBubbleStyle {

    public static final String PRESET_DEFAULT = "default";
    public static final String PRESET_TIKTOK_BLUE = "tiktok_blue";
    public static final String PRESET_TIKTOK_PULSE = "tiktok_pulse";
    public static final String PRESET_SUNSET = "sunset";
    public static final String PRESET_MINT = "mint";
    public static final String PRESET_CAPYBARA = "capybara";
    public static final String PRESET_CAT_EARS = "cat_ears";
    public static final String PRESET_WINTER = "winter";
    public static final String PRESET_SAKURA = "sakura";
    public static final String PRESET_PIXEL_RPG = "pixel_rpg";
    public static final String PRESET_CYBER_HUD = "cyber_hud";
    public static final String PRESET_GLASS = "glass";
    public static final String PRESET_MINECRAFT = "minecraft";
    public static final String PRESET_AURORA = "aurora";
    public static final String PRESET_ROYAL_GOLD = "royal_gold";
    public static final String PRESET_CRIMSON_DEMON = "crimson_demon";
    public static final String PRESET_VAPORWAVE = "vaporwave";
    public static final String PRESET_MATCHA = "matcha";
    public static final String PRESET_LAVENDER_CLOUD = "lavender_cloud";
    public static final String PRESET_MATRIX = "matrix";
    public static final String PRESET_TICKET_VIP = "ticket_vip";
    public static final String PRESET_STARRY_NIGHT = "starry_night";
    public static final String PRESET_OCEAN = "ocean";
    public static final String PRESET_HOLOGRAM = "hologram";
    public static final String PRESET_LAVA = "lava";
    public static final String PRESET_CUSTOM = "custom";

    public static final String[] BUILT_IN_PRESETS = new String[]{
            PRESET_DEFAULT,
            PRESET_TIKTOK_BLUE,
            PRESET_TIKTOK_PULSE,
            PRESET_SUNSET,
            PRESET_MINT,
            PRESET_GLASS,
            PRESET_CAT_EARS,
            PRESET_CAPYBARA,
            PRESET_SAKURA,
            PRESET_WINTER,
            PRESET_CYBER_HUD,
            PRESET_PIXEL_RPG,
            PRESET_MINECRAFT,
            PRESET_AURORA,
            PRESET_ROYAL_GOLD,
            PRESET_CRIMSON_DEMON,
            PRESET_VAPORWAVE,
            PRESET_MATCHA,
            PRESET_LAVENDER_CLOUD,
            PRESET_MATRIX,
            PRESET_TICKET_VIP,
            PRESET_STARRY_NIGHT,
            PRESET_OCEAN,
            PRESET_HOLOGRAM,
            PRESET_LAVA
    };

    // Tail / unified silhouette modes
    public static final int TAIL_CLASSIC = 0;
    public static final int TAIL_NONE = 1;
    public static final int TAIL_CAPSULE = 2;
    public static final int TAIL_CUT_CORNERS = 3;
    public static final int TAIL_CAT_EARS = 4;
    public static final int TAIL_BEAR_EARS = 5;
    public static final int TAIL_CLOUD = 6;
    public static final int TAIL_PIXEL = 7;
    public static final int TAIL_TICKET = 8;
    public static final int TAIL_DIAMOND = 9;
    public static final int TAIL_WAVE = 10;
    public static final int TAIL_DRIPS = 11;
    public static final int TAIL_CRYSTAL = 12;
    public static final int TAIL_STARLIT = 13;

    // Fill modes
    public static final int FILL_THEME_DEFAULT = 0;
    public static final int FILL_SOLID = 1;
    public static final int FILL_GRADIENT = 2;
    public static final int FILL_TRANSPARENT_GLASS = 3;

    // How the style follows the theme of the chat
    /** Exactly the colors stored in the style. */
    public static final int COLORS_FIXED = 0;
    /** Same hues, light bubbles by day and dark ones by night. */
    public static final int COLORS_DAY_NIGHT = 1;
    /** Hues of the current theme: its bubbles and its accent. */
    public static final int COLORS_THEME = 2;

    // Color-harmonized surface finishes (text-safe, clipped inside bubble contour)
    public static final int ORNAMENT_NONE = 0;
    public static final int ORNAMENT_GLOSS = 1;
    public static final int ORNAMENT_DOUBLE_FRAME = 2;
    public static final int ORNAMENT_FROST = 3;
    public static final int ORNAMENT_SPARKLES = 4;
    public static final int ORNAMENT_BOKEH = 5;
    public static final int ORNAMENT_CYBER_HUD = 6;
    public static final int ORNAMENT_MINECRAFT = 7;
    public static final int ORNAMENT_NEON_SCAN = 8;
    public static final int ORNAMENT_STARRY_SKY = 9;
    public static final int ORNAMENT_WAVES = 10;
    public static final int ORNAMENT_IRIDESCENT = 11;
    public static final int ORNAMENT_EMBERS = 12;

    // Sticker anchor positions
    public static final int ANCHOR_TOP_LEFT = 0;
    public static final int ANCHOR_TOP_RIGHT = 1;
    public static final int ANCHOR_TOP_CENTER = 2;
    public static final int ANCHOR_BOTTOM_LEFT = 3;
    public static final int ANCHOR_BOTTOM_RIGHT = 4;

    // Text color adaptation modes
    public static final int TEXT_COLOR_AUTO = 0;
    public static final int TEXT_COLOR_THEME = 1;
    public static final int TEXT_COLOR_LIGHT = 2;
    public static final int TEXT_COLOR_DARK = 3;

    // Numeric limits
    public static final int MIN_CORNER_RADIUS_DP = 0;
    public static final int MAX_CORNER_RADIUS_DP = 22;
    public static final int DEFAULT_CORNER_RADIUS_DP = 16;

    public static final int MIN_OPACITY_PERCENT = 30;
    public static final int MAX_OPACITY_PERCENT = 100;
    public static final int DEFAULT_OPACITY_PERCENT = 100;

    public static final float MIN_STROKE_WIDTH_DP = 0f;
    public static final float MAX_STROKE_WIDTH_DP = 2.5f;

    public static final int MIN_STICKER_SIZE_DP = 18;
    public static final int MAX_STICKER_SIZE_DP = 44;
    public static final int DEFAULT_STICKER_SIZE_DP = 26;

    public static final int MIN_STICKER_OFFSET_DP = -24;
    public static final int MAX_STICKER_OFFSET_DP = 24;

    public static final int MIN_FRAME_INSET_PERCENT = 5;
    public static final int MAX_FRAME_INSET_PERCENT = 45;
    public static final int DEFAULT_FRAME_INSET_PERCENT = 25;

    /**
     * Resolved contrast-safe text, link, and timestamp colors for a custom bubble fill.
     */
    public static final class TextColors {
        public final int textColor;
        public final int linkColor;
        public final int timeColor;

        public TextColors(int textColor, int linkColor, int timeColor) {
            this.textColor = textColor;
            this.linkColor = linkColor;
            this.timeColor = timeColor;
        }
    }

    private static final TextColors LIGHT_TEXT_COLORS = new TextColors(0xFFFFFFFF, 0xFFBAE6FD, 0xCCFFFFFF);
    private static final TextColors DARK_TEXT_COLORS = new TextColors(0xFF18181B, 0xFF1D4ED8, 0x9918181B);

    @NonNull
    public String presetId = PRESET_DEFAULT;

    // Shape
    public int cornerRadiusDp = DEFAULT_CORNER_RADIUS_DP;
    public int tailMode = TAIL_CLASSIC;

    // Fill
    public int fillType = FILL_THEME_DEFAULT;
    public int fillColor1 = 0xFF4A78D0;
    public int fillColor2 = 0xFF8B5CF6;
    public int gradientAngle = 135;
    public int opacityPercent = DEFAULT_OPACITY_PERCENT;
    public int textColorMode = TEXT_COLOR_AUTO;
    public int colorMode = COLORS_FIXED;

    // Stroke & effects
    public float strokeWidthDp = 0f;
    public int strokeColor = 0x66FFFFFF;
    public boolean glowEnabled = false;
    public int glowColor = 0xFF60A5FA;
    public boolean accentStripeEnabled = false;
    public int accentStripeColor = 0xFFF59E0B;
    public boolean shadowEnabled = true;

    // Decor & custom media
    public int ornamentType = ORNAMENT_NONE;
    public boolean accentColorAuto = true;
    public int accentColor = 0xFFFFFFFF;
    @Nullable
    public String customStickerPath = null;
    public int stickerAnchor = ANCHOR_TOP_RIGHT;
    public int stickerSizeDp = DEFAULT_STICKER_SIZE_DP;
    public int stickerOffsetXDp = 0;
    public int stickerOffsetYDp = 0;

    @Nullable
    public String customFramePath = null;
    public int frameInsetPercent = DEFAULT_FRAME_INSET_PERCENT;

    @Nullable
    public String customDoodlePath = null;

    public NexusBubbleStyle() {
    }

    @NonNull
    public NexusBubbleStyle copy() {
        NexusBubbleStyle c = new NexusBubbleStyle();
        c.presetId = presetId;
        c.cornerRadiusDp = cornerRadiusDp;
        c.tailMode = tailMode;
        c.fillType = fillType;
        c.fillColor1 = fillColor1;
        c.fillColor2 = fillColor2;
        c.gradientAngle = gradientAngle;
        c.opacityPercent = opacityPercent;
        c.textColorMode = textColorMode;
        c.colorMode = colorMode;
        c.strokeWidthDp = strokeWidthDp;
        c.strokeColor = strokeColor;
        c.glowEnabled = glowEnabled;
        c.glowColor = glowColor;
        c.accentStripeEnabled = accentStripeEnabled;
        c.accentStripeColor = accentStripeColor;
        c.shadowEnabled = shadowEnabled;
        c.ornamentType = ornamentType;
        c.accentColorAuto = accentColorAuto;
        c.accentColor = accentColor;
        c.customStickerPath = customStickerPath;
        c.stickerAnchor = stickerAnchor;
        c.stickerSizeDp = stickerSizeDp;
        c.stickerOffsetXDp = stickerOffsetXDp;
        c.stickerOffsetYDp = stickerOffsetYDp;
        c.customFramePath = customFramePath;
        c.frameInsetPercent = frameInsetPercent;
        c.customDoodlePath = customDoodlePath;
        return c;
    }

    @NonNull
    public NexusBubbleStyle clamp() {
        if (presetId == null || presetId.trim().isEmpty()) {
            presetId = PRESET_DEFAULT;
        }
        cornerRadiusDp = clampInt(cornerRadiusDp, MIN_CORNER_RADIUS_DP, MAX_CORNER_RADIUS_DP);
        tailMode = clampInt(tailMode, TAIL_CLASSIC, TAIL_STARLIT);
        fillType = clampInt(fillType, FILL_THEME_DEFAULT, FILL_TRANSPARENT_GLASS);
        gradientAngle = ((gradientAngle % 360) + 360) % 360;
        opacityPercent = clampInt(opacityPercent, MIN_OPACITY_PERCENT, MAX_OPACITY_PERCENT);
        textColorMode = clampInt(textColorMode, TEXT_COLOR_AUTO, TEXT_COLOR_DARK);
        colorMode = clampInt(colorMode, COLORS_FIXED, COLORS_THEME);
        if (Float.isNaN(strokeWidthDp) || Float.isInfinite(strokeWidthDp)) {
            strokeWidthDp = 0f;
        }
        strokeWidthDp = Math.max(MIN_STROKE_WIDTH_DP, Math.min(MAX_STROKE_WIDTH_DP, strokeWidthDp));
        ornamentType = clampInt(ornamentType, ORNAMENT_NONE, ORNAMENT_EMBERS);
        stickerAnchor = clampInt(stickerAnchor, ANCHOR_TOP_LEFT, ANCHOR_BOTTOM_RIGHT);
        stickerSizeDp = clampInt(stickerSizeDp, MIN_STICKER_SIZE_DP, MAX_STICKER_SIZE_DP);
        stickerOffsetXDp = clampInt(stickerOffsetXDp, MIN_STICKER_OFFSET_DP, MAX_STICKER_OFFSET_DP);
        stickerOffsetYDp = clampInt(stickerOffsetYDp, MIN_STICKER_OFFSET_DP, MAX_STICKER_OFFSET_DP);
        frameInsetPercent = clampInt(frameInsetPercent, MIN_FRAME_INSET_PERCENT, MAX_FRAME_INSET_PERCENT);
        customStickerPath = normalizeEmpty(customStickerPath);
        customFramePath = normalizeEmpty(customFramePath);
        customDoodlePath = normalizeEmpty(customDoodlePath);
        return this;
    }

    /**
     * Returns true when this style actively changes the visual appearance from default Telegram bubbles.
     */
    public boolean isCustomized() {
        if (!PRESET_DEFAULT.equals(presetId)) {
            return true;
        }
        return tailMode != TAIL_CLASSIC
                || fillType != FILL_THEME_DEFAULT
                || opacityPercent != DEFAULT_OPACITY_PERCENT
                || textColorMode != TEXT_COLOR_AUTO
                || strokeWidthDp > 0.01f
                || glowEnabled
                || accentStripeEnabled
                || !shadowEnabled
                || ornamentType != ORNAMENT_NONE
                || !accentColorAuto
                || customStickerPath != null
                || customFramePath != null
                || customDoodlePath != null
                || cornerRadiusDp != DEFAULT_CORNER_RADIUS_DP;
    }

    public boolean hasCustomMedia() {
        return customStickerPath != null || customFramePath != null || customDoodlePath != null;
    }

    /** Outlines with tips and curves of their own, where a border can't be drawn as a smaller copy of the shape. */
    public boolean hasFreeformOutline() {
        return tailMode >= TAIL_WAVE;
    }

    /**
     * Returns the style with final colors for the given theme, or this very object when it doesn't follow themes.
     *
     * @param bubble    color of the theme's own bubble
     * @param bubbleEnd second color of the theme's gradient bubble, or 0
     * @param accent    accent color of the theme
     */
    @NonNull
    public NexusBubbleStyle resolveForTheme(boolean isOut, boolean dark, int bubble, int bubbleEnd, int accent) {
        if (colorMode == COLORS_FIXED) {
            return this;
        }
        NexusBubbleStyle c = copy();
        c.colorMode = COLORS_FIXED;
        c.textColorMode = TEXT_COLOR_AUTO;
        boolean ownFill = fillType == FILL_SOLID || fillType == FILL_GRADIENT;
        if (colorMode == COLORS_THEME) {
            bubble |= 0xFF000000;
            bubbleEnd = bubbleEnd != 0 ? bubbleEnd | 0xFF000000 : bubble;
            accent |= 0xFF000000;
            if (fillType != FILL_THEME_DEFAULT) {
                c.fillColor1 = ColorUtils.blendARGB(bubble, accent, 0.06f);
                // An accent equal to the bubble would leave the gradient flat, so its hue also turns a little.
                c.fillColor2 = turnHue(ColorUtils.blendARGB(bubbleEnd, accent, 0.20f), 14f);
            }
            c.keepTextReadable();
            c.recolorDetails(accent, isLight(c.fillType == FILL_THEME_DEFAULT ? bubble
                    : ColorUtils.blendARGB(c.fillColor1, c.fillColor2, 0.5f)));
            return c;
        }
        if (!ownFill) {
            return c;
        }
        int middle = fillType == FILL_SOLID ? fillColor1 | 0xFF000000
                : ColorUtils.blendARGB(fillColor1 | 0xFF000000, fillColor2 | 0xFF000000, 0.5f);
        boolean light = isLight(middle);
        // Rich outgoing colors suit a light theme too, incoming ones have to match its light background.
        if (light == !dark || (!light && isOut)) {
            return c;
        }
        c.fillColor1 = invertLightness(fillColor1, isOut);
        c.fillColor2 = invertLightness(fillColor2, isOut);
        c.recolorDetails(accentColorAuto ? 0 : accentColor, !light);
        return c;
    }

    /** Vivid theme colors are moved away from the text color until even the pattern on top leaves it readable. */
    private void keepTextReadable() {
        TextColors text = resolveTextColors(0, false);
        if (text == null || fillType == FILL_TRANSPARENT_GLASS) {
            return;
        }
        boolean lightText = ColorUtils.calculateLuminance(text.textColor) > 0.5;
        fillColor1 = awayFromText(fillColor1, text.textColor, lightText);
        fillColor2 = awayFromText(fillColor2, text.textColor, lightText);
    }

    private static int awayFromText(int color, int textColor, boolean lightText) {
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(color | 0xFF000000, hsl);
        int result = color;
        for (int i = 0; i < 40 && ColorUtils.calculateContrast(textColor, result | 0xFF000000) < 5.8; i++) {
            hsl[2] = Math.max(0f, Math.min(1f, hsl[2] + (lightText ? -0.015f : 0.015f)));
            result = ColorUtils.HSLToColor(hsl);
        }
        return result;
    }

    /** Moves the border, glow and pattern to colors visible on the new fill; {@code accent} 0 keeps their hues. */
    private void recolorDetails(int accent, boolean onLight) {
        float lightness = onLight ? 0.46f : 0.74f;
        int strokeAlpha = Math.max(0x70, strokeColor >>> 24);
        strokeColor = ColorUtils.setAlphaComponent(withLightness(accent != 0 ? accent : strokeColor, lightness), strokeAlpha);
        glowColor = withLightness(accent != 0 ? accent : glowColor, 0.60f);
        accentStripeColor = withLightness(accent != 0 ? accent : accentStripeColor, lightness);
        if (accent != 0) {
            accentColorAuto = false;
            accentColor = withLightness(accent, lightness);
        }
    }

    private static boolean isLight(int color) {
        return ColorUtils.calculateLuminance(color | 0xFF000000) > 0.40;
    }

    private static int invertLightness(int color, boolean isOut) {
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(color | 0xFF000000, hsl);
        if (hsl[2] > 0.5f) {
            hsl[2] = (isOut ? 0.24f : 0.15f) + (1f - hsl[2]) * 0.40f;
            hsl[1] = Math.min(0.55f, hsl[1]);
        } else {
            hsl[2] = 0.97f - hsl[2] * 0.36f;
            hsl[1] = Math.max(0.55f, hsl[1]);
        }
        return ColorUtils.HSLToColor(hsl);
    }

    private static int withLightness(int color, float lightness) {
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(color | 0xFF000000, hsl);
        hsl[2] = lightness;
        return ColorUtils.HSLToColor(hsl);
    }

    private static int turnHue(int color, float degrees) {
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(color, hsl);
        hsl[0] = (hsl[0] + degrees) % 360f;
        return ColorUtils.HSLToColor(hsl);
    }

    /**
     * Resolves readable text, link, and timestamp colors for this bubble style, or returns
     * {@code null} when stock theme text colors should be preserved.
     */
    @Nullable
    public TextColors resolveTextColors(int fallbackThemeBg, boolean isDarkTheme) {
        switch (textColorMode) {
            case TEXT_COLOR_THEME:
                return null;
            case TEXT_COLOR_LIGHT:
                return LIGHT_TEXT_COLORS;
            case TEXT_COLOR_DARK:
                return DARK_TEXT_COLORS;
            case TEXT_COLOR_AUTO:
            default:
                break;
        }
        if (fillType == FILL_THEME_DEFAULT) {
            return null;
        }
        int effectiveBg = computeEffectiveBackground(fallbackThemeBg, isDarkTheme);
        double contrastWhite = ColorUtils.calculateContrast(0xFFFFFFFF, effectiveBg);
        double contrastDark = ColorUtils.calculateContrast(0xFF18181B, effectiveBg);
        return contrastWhite >= contrastDark * 0.85 ? LIGHT_TEXT_COLORS : DARK_TEXT_COLORS;
    }

    /**
     * Ensures secondary header/link/name colors maintain readable contrast (>= 3.0) over this bubble.
     */
    public int ensureReadableColor(int candidateColor, int fallbackThemeBg, boolean isDarkTheme) {
        if (textColorMode == TEXT_COLOR_THEME) {
            return candidateColor;
        }
        if (textColorMode == TEXT_COLOR_LIGHT) {
            return ColorUtils.calculateContrast(candidateColor | 0xFF000000, 0xFF18181B) < 3.0
                    ? LIGHT_TEXT_COLORS.linkColor
                    : candidateColor;
        }
        if (textColorMode == TEXT_COLOR_DARK) {
            return ColorUtils.calculateContrast(candidateColor | 0xFF000000, 0xFFFFFFFF) < 3.0
                    ? DARK_TEXT_COLORS.linkColor
                    : candidateColor;
        }
        if (fillType == FILL_THEME_DEFAULT) {
            return candidateColor;
        }
        int effectiveBg = computeEffectiveBackground(fallbackThemeBg, isDarkTheme);
        if (ColorUtils.calculateContrast(candidateColor | 0xFF000000, effectiveBg) >= 3.0) {
            return candidateColor;
        }
        TextColors resolved = resolveTextColors(fallbackThemeBg, isDarkTheme);
        return resolved != null ? resolved.linkColor : candidateColor;
    }

    private int computeEffectiveBackground(int fallbackThemeBg, boolean isDarkTheme) {
        int baseBg;
        if (fillType == FILL_SOLID) {
            baseBg = fillColor1 | 0xFF000000;
        } else {
            baseBg = ColorUtils.blendARGB(fillColor1 | 0xFF000000, fillColor2 | 0xFF000000, 0.5f);
        }
        float alphaFraction = Math.max(0f, Math.min(1f, opacityPercent / 100f));
        if (fillType == FILL_TRANSPARENT_GLASS) {
            int backdrop = isDarkTheme ? 0xFF121826 : 0xFFE5EDF5;
            return ColorUtils.blendARGB(backdrop, baseBg, alphaFraction);
        }
        if (opacityPercent < 100) {
            int backdrop = (fallbackThemeBg != 0)
                    ? (fallbackThemeBg | 0xFF000000)
                    : (isDarkTheme ? 0xFF1A2230 : 0xFFE8EEF5);
            return ColorUtils.blendARGB(backdrop, baseBg, alphaFraction);
        }
        return baseBg;
    }

    /**
     * Resolves a color-harmonized accent color for inner silhouette details and surface finishes.
     */
    public int resolveAccentColor(int fallbackThemeBg) {
        if (!accentColorAuto) {
            return (accentColor >>> 24) >= 0x40 ? accentColor : (accentColor | 0xFF000000);
        }
        int bg;
        if (fillType == FILL_THEME_DEFAULT) {
            bg = fallbackThemeBg != 0 ? fallbackThemeBg : 0xFF3B82F6;
        } else if (fillType == FILL_SOLID) {
            bg = fillColor1;
        } else {
            bg = ColorUtils.blendARGB(fillColor1 | 0xFF000000, fillColor2 | 0xFF000000, 0.5f);
        }
        bg |= 0xFF000000;
        if (ColorUtils.calculateLuminance(bg) < 0.45) {
            return ColorUtils.blendARGB(bg, 0xFFFFFFFF, 0.44f);
        }
        return ColorUtils.blendARGB(bg, 0xFF000000, 0.24f);
    }

    @NonNull
    public JSONObject toJson(boolean includeLocalPaths) throws JSONException {
        clamp();
        JSONObject obj = new JSONObject();
        obj.put("presetId", presetId);
        obj.put("cornerRadiusDp", cornerRadiusDp);
        obj.put("tailMode", tailMode);
        obj.put("fillType", fillType);
        obj.put("fillColor1", fillColor1);
        obj.put("fillColor2", fillColor2);
        obj.put("gradientAngle", gradientAngle);
        obj.put("opacityPercent", opacityPercent);
        obj.put("textColorMode", textColorMode);
        obj.put("colorMode", colorMode);
        obj.put("strokeWidthDp", (double) strokeWidthDp);
        obj.put("strokeColor", strokeColor);
        obj.put("glowEnabled", glowEnabled);
        obj.put("glowColor", glowColor);
        obj.put("accentStripeEnabled", accentStripeEnabled);
        obj.put("accentStripeColor", accentStripeColor);
        obj.put("shadowEnabled", shadowEnabled);
        obj.put("ornamentType", ornamentType);
        obj.put("accentColorAuto", accentColorAuto);
        obj.put("accentColor", accentColor);
        obj.put("stickerAnchor", stickerAnchor);
        obj.put("stickerSizeDp", stickerSizeDp);
        obj.put("stickerOffsetXDp", stickerOffsetXDp);
        obj.put("stickerOffsetYDp", stickerOffsetYDp);
        obj.put("frameInsetPercent", frameInsetPercent);
        if (includeLocalPaths) {
            if (customStickerPath != null) {
                obj.put("customStickerPath", customStickerPath);
            }
            if (customFramePath != null) {
                obj.put("customFramePath", customFramePath);
            }
            if (customDoodlePath != null) {
                obj.put("customDoodlePath", customDoodlePath);
            }
        }
        return obj;
    }

    @NonNull
    public static NexusBubbleStyle fromJson(@Nullable JSONObject obj, boolean allowLocalPaths) {
        NexusBubbleStyle s = new NexusBubbleStyle();
        if (obj == null) {
            return s;
        }
        s.presetId = obj.optString("presetId", PRESET_DEFAULT);
        s.cornerRadiusDp = obj.optInt("cornerRadiusDp", DEFAULT_CORNER_RADIUS_DP);
        s.tailMode = obj.optInt("tailMode", TAIL_CLASSIC);
        s.fillType = obj.optInt("fillType", FILL_THEME_DEFAULT);
        s.fillColor1 = obj.optInt("fillColor1", s.fillColor1);
        s.fillColor2 = obj.optInt("fillColor2", s.fillColor2);
        s.gradientAngle = obj.optInt("gradientAngle", 135);
        s.opacityPercent = obj.optInt("opacityPercent", DEFAULT_OPACITY_PERCENT);
        s.textColorMode = obj.optInt("textColorMode", TEXT_COLOR_AUTO);
        s.colorMode = obj.optInt("colorMode", COLORS_FIXED);
        s.strokeWidthDp = (float) obj.optDouble("strokeWidthDp", 0.0);
        s.strokeColor = obj.optInt("strokeColor", s.strokeColor);
        s.glowEnabled = obj.optBoolean("glowEnabled", false);
        s.glowColor = obj.optInt("glowColor", s.glowColor);
        s.accentStripeEnabled = obj.optBoolean("accentStripeEnabled", false);
        s.accentStripeColor = obj.optInt("accentStripeColor", s.accentStripeColor);
        s.shadowEnabled = obj.optBoolean("shadowEnabled", true);
        s.ornamentType = obj.optInt("ornamentType", ORNAMENT_NONE);
        s.accentColorAuto = obj.optBoolean("accentColorAuto", true);
        s.accentColor = obj.optInt("accentColor", 0xFFFFFFFF);
        s.stickerAnchor = obj.optInt("stickerAnchor", ANCHOR_TOP_RIGHT);
        s.stickerSizeDp = obj.optInt("stickerSizeDp", DEFAULT_STICKER_SIZE_DP);
        s.stickerOffsetXDp = obj.optInt("stickerOffsetXDp", 0);
        s.stickerOffsetYDp = obj.optInt("stickerOffsetYDp", 0);
        s.frameInsetPercent = obj.optInt("frameInsetPercent", DEFAULT_FRAME_INSET_PERCENT);
        if (allowLocalPaths) {
            s.customStickerPath = normalizeEmpty(obj.optString("customStickerPath", null));
            s.customFramePath = normalizeEmpty(obj.optString("customFramePath", null));
            s.customDoodlePath = normalizeEmpty(obj.optString("customDoodlePath", null));
        }
        return s.clamp();
    }

    /**
     * Builds one of the built-in artistic presets tailored for outgoing or incoming bubbles.
     */
    @NonNull
    public static NexusBubbleStyle createPreset(@Nullable String presetId, boolean isOut) {
        NexusBubbleStyle s = new NexusBubbleStyle();
        if (presetId == null) {
            presetId = PRESET_DEFAULT;
        }
        s.presetId = presetId;
        switch (presetId) {
            case PRESET_TIKTOK_BLUE:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_NONE;
                if (isOut) {
                    s.fillType = FILL_GRADIENT;
                    s.fillColor1 = 0xFF269BFF;
                    s.fillColor2 = 0xFF1D6FF2;
                    s.gradientAngle = 135;
                    s.strokeWidthDp = 0f;
                } else {
                    s.fillType = FILL_SOLID;
                    s.fillColor1 = 0xFFEEF2F7;
                    s.fillColor2 = 0xFFEEF2F7;
                    s.strokeWidthDp = 0.8f;
                    s.strokeColor = 0x1A000000;
                }
                s.opacityPercent = 100;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_NONE;
                s.accentColorAuto = true;
                break;

            case PRESET_TIKTOK_PULSE:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_NONE;
                s.fillType = FILL_GRADIENT;
                if (isOut) {
                    s.fillColor1 = 0xFF00D2D3;
                    s.fillColor2 = 0xFFFE2C55;
                    s.strokeWidthDp = 0.8f;
                    s.strokeColor = 0x44FFFFFF;
                } else {
                    s.fillColor1 = 0xFF1E2330;
                    s.fillColor2 = 0xFF2A1F33;
                    s.strokeWidthDp = 1.0f;
                    s.strokeColor = 0x8800E5E8;
                }
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_GLOSS;
                s.accentColorAuto = true;
                break;

            case PRESET_SUNSET:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_NONE;
                s.fillType = FILL_GRADIENT;
                if (isOut) {
                    s.fillColor1 = 0xFFFF5E7E;
                    s.fillColor2 = 0xFF8B5CF6;
                    s.strokeWidthDp = 0f;
                } else {
                    s.fillColor1 = 0xFFFFF1F6;
                    s.fillColor2 = 0xFFF5EEFF;
                    s.strokeWidthDp = 0.9f;
                    s.strokeColor = 0x44C084FC;
                }
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_BOKEH;
                s.accentColorAuto = true;
                break;

            case PRESET_MINT:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_NONE;
                s.fillType = FILL_GRADIENT;
                if (isOut) {
                    s.fillColor1 = 0xFF0D9488;
                    s.fillColor2 = 0xFF10B981;
                    s.strokeWidthDp = 0f;
                } else {
                    s.fillColor1 = 0xFFECFAF5;
                    s.fillColor2 = 0xFFE0F7F1;
                    s.strokeWidthDp = 0.9f;
                    s.strokeColor = 0x4410B981;
                }
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_GLOSS;
                s.accentColorAuto = true;
                break;

            case PRESET_CAT_EARS:
                s.cornerRadiusDp = 16;
                s.tailMode = TAIL_CAT_EARS;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFFC084FC : 0xFFFDF2F8;
                s.fillColor2 = isOut ? 0xFFF472B6 : 0xFFF3E8FF;
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.strokeWidthDp = isOut ? 0.9f : 1.0f;
                s.strokeColor = isOut ? 0x55FFFFFF : 0x66C084FC;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_NONE;
                s.accentColorAuto = true;
                break;

            case PRESET_CAPYBARA:
                s.cornerRadiusDp = 16;
                s.tailMode = TAIL_BEAR_EARS;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFFD9A06C : 0xFFFAF1E6;
                s.fillColor2 = isOut ? 0xFFBF814B : 0xFFF3E3CF;
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.strokeWidthDp = 0.9f;
                s.strokeColor = isOut ? 0x66FFFFFF : 0x66B07A48;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_NONE;
                s.accentColorAuto = true;
                break;

            case PRESET_SAKURA:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_CLOUD;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFFFF7597 : 0xFFFFF0F5;
                s.fillColor2 = isOut ? 0xFFEC4899 : 0xFFFFE4EF;
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.strokeWidthDp = isOut ? 0.8f : 0.9f;
                s.strokeColor = isOut ? 0x55FFFFFF : 0x66F472B6;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_SPARKLES;
                s.accentColorAuto = true;
                break;

            case PRESET_WINTER:
                s.cornerRadiusDp = 17;
                s.tailMode = TAIL_NONE;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF1D4ED8 : 0xFF1E3A5F;
                s.fillColor2 = isOut ? 0xFF06B6D4 : 0xFF2B4C73;
                s.gradientAngle = 145;
                s.opacityPercent = 100;
                s.strokeWidthDp = 1.0f;
                s.strokeColor = isOut ? 0x88E0F2FE : 0x77BAE6FD;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_FROST;
                s.accentColorAuto = true;
                break;

            case PRESET_PIXEL_RPG:
                s.cornerRadiusDp = 4;
                s.tailMode = TAIL_PIXEL;
                s.fillType = FILL_SOLID;
                s.fillColor1 = isOut ? 0xFF1E293B : 0xFF0F172A;
                s.fillColor2 = s.fillColor1;
                s.opacityPercent = 100;
                s.strokeWidthDp = 1.4f;
                s.strokeColor = isOut ? 0xFFE2E8F0 : 0xFF94A3B8;
                s.glowEnabled = false;
                s.accentStripeEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_DOUBLE_FRAME;
                s.accentColorAuto = true;
                break;

            case PRESET_CYBER_HUD:
                s.cornerRadiusDp = 12;
                s.tailMode = TAIL_CUT_CORNERS;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF0F172A : 0xFF141229;
                s.fillColor2 = isOut ? 0xFF1E1B4B : 0xFF23163B;
                s.gradientAngle = 135;
                s.opacityPercent = 96;
                s.strokeWidthDp = 1.2f;
                s.strokeColor = isOut ? 0xCC00F5D4 : 0xCCFF2A85;
                s.glowEnabled = true;
                s.glowColor = isOut ? 0xFF00F5D4 : 0xFFFF2A85;
                s.accentStripeEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_CYBER_HUD;
                s.accentColorAuto = false;
                s.accentColor = isOut ? 0xFF00F5D4 : 0xFFFF2A85;
                break;

            case PRESET_GLASS:
                s.cornerRadiusDp = 19;
                s.tailMode = TAIL_NONE;
                s.fillType = FILL_TRANSPARENT_GLASS;
                s.fillColor1 = isOut ? 0xFF60A5FA : 0xFF94A3B8;
                s.fillColor2 = isOut ? 0xFF818CF8 : 0xFFCBD5E1;
                s.gradientAngle = 135;
                s.opacityPercent = isOut ? 60 : 54;
                s.strokeWidthDp = 1.0f;
                s.strokeColor = 0x88FFFFFF;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_GLOSS;
                s.accentColorAuto = true;
                break;

            case PRESET_MINECRAFT:
                s.cornerRadiusDp = 2;
                s.tailMode = TAIL_PIXEL;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF15803D : 0xFF334155;
                s.fillColor2 = isOut ? 0xFF166534 : 0xFF1E293B;
                s.gradientAngle = 90;
                s.opacityPercent = 100;
                s.strokeWidthDp = 1.4f;
                s.strokeColor = isOut ? 0xFF86EFAC : 0xFF94A3B8;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_MINECRAFT;
                s.accentColorAuto = true;
                break;

            case PRESET_AURORA:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_NONE;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF0EA5E9 : 0xFF0F172A;
                s.fillColor2 = isOut ? 0xFF6366F1 : 0xFF1E293B;
                s.gradientAngle = 125;
                s.opacityPercent = 100;
                s.strokeWidthDp = isOut ? 0f : 1.0f;
                s.strokeColor = 0x9938BDF8;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_SPARKLES;
                s.accentColorAuto = true;
                break;

            case PRESET_ROYAL_GOLD:
                s.cornerRadiusDp = 12;
                s.tailMode = TAIL_CUT_CORNERS;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF1C1917 : 0xFFFEF9EC;
                s.fillColor2 = isOut ? 0xFF292524 : 0xFFFDEFD1;
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.strokeWidthDp = 1.2f;
                s.strokeColor = isOut ? 0xFFEAB308 : 0xFFCA8A04;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_DOUBLE_FRAME;
                s.accentColorAuto = false;
                s.accentColor = isOut ? 0xFFFACC15 : 0xFFB45309;
                break;

            case PRESET_CRIMSON_DEMON:
                s.cornerRadiusDp = 10;
                s.tailMode = TAIL_DIAMOND;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFFDC2626 : 0xFF18181B;
                s.fillColor2 = isOut ? 0xFF7F1D1D : 0xFF27272A;
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.strokeWidthDp = 1.1f;
                s.strokeColor = isOut ? 0xCCFCA5A5 : 0xCCEF4444;
                s.glowEnabled = true;
                s.glowColor = 0xFFEF4444;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_NEON_SCAN;
                s.accentColorAuto = false;
                s.accentColor = isOut ? 0xFFFEE2E2 : 0xFFEF4444;
                break;

            case PRESET_VAPORWAVE:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_NONE;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFFEC4899 : 0xFF2E1065;
                s.fillColor2 = isOut ? 0xFF06B6D4 : 0xFF1E1B4B;
                s.gradientAngle = 120;
                s.opacityPercent = 100;
                s.strokeWidthDp = isOut ? 0.9f : 1.1f;
                s.strokeColor = isOut ? 0x66FFFFFF : 0xCC22D3EE;
                s.glowEnabled = true;
                s.glowColor = isOut ? 0xFF06B6D4 : 0xFFEC4899;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_NEON_SCAN;
                s.accentColorAuto = false;
                s.accentColor = isOut ? 0xFFFFFFFF : 0xFF22D3EE;
                break;

            case PRESET_MATCHA:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_NONE;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF3F7A5A : 0xFFF5F3EA;
                s.fillColor2 = isOut ? 0xFF5B9A74 : 0xFFEAE4D3;
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.strokeWidthDp = isOut ? 0f : 0.9f;
                s.strokeColor = 0x555B9A74;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_GLOSS;
                s.accentColorAuto = true;
                break;

            case PRESET_LAVENDER_CLOUD:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_CLOUD;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF7C3AED : 0xFFF5F3FF;
                s.fillColor2 = isOut ? 0xFFA78BFA : 0xFFEDE9FE;
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.strokeWidthDp = isOut ? 0.8f : 0.9f;
                s.strokeColor = isOut ? 0x55FFFFFF : 0x77A78BFA;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_BOKEH;
                s.accentColorAuto = true;
                break;

            case PRESET_MATRIX:
                s.cornerRadiusDp = 4;
                s.tailMode = TAIL_PIXEL;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF052E16 : 0xFF09090B;
                s.fillColor2 = isOut ? 0xFF064E3B : 0xFF14261C;
                s.gradientAngle = 180;
                s.opacityPercent = 100;
                s.strokeWidthDp = 1.2f;
                s.strokeColor = 0xCC22C55E;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_CYBER_HUD;
                s.accentColorAuto = false;
                s.accentColor = 0xFF22C55E;
                break;

            case PRESET_TICKET_VIP:
                s.cornerRadiusDp = 12;
                s.tailMode = TAIL_TICKET;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF3730A3 : 0xFFF8FAFC;
                s.fillColor2 = isOut ? 0xFF4F46E5 : 0xFFEEF2FF;
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.strokeWidthDp = 1.1f;
                s.strokeColor = isOut ? 0xAAFBBF24 : 0x996366F1;
                s.accentStripeEnabled = true;
                s.accentStripeColor = isOut ? 0xFFFBBF24 : 0xFF6366F1;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_DOUBLE_FRAME;
                s.accentColorAuto = false;
                s.accentColor = isOut ? 0xFFFBBF24 : 0xFF6366F1;
                break;

            case PRESET_STARRY_NIGHT:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_STARLIT;
                s.colorMode = COLORS_DAY_NIGHT;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF3B2A8C : 0xFF111936;
                s.fillColor2 = isOut ? 0xFF1B1650 : 0xFF1F2A55;
                s.gradientAngle = 120;
                s.opacityPercent = 100;
                s.strokeWidthDp = 1.0f;
                s.strokeColor = isOut ? 0x88FDE68A : 0x66A5B4FC;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_STARRY_SKY;
                s.accentColorAuto = false;
                s.accentColor = isOut ? 0xFFFDE68A : 0xFFE0E7FF;
                break;

            case PRESET_OCEAN:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_WAVE;
                s.colorMode = COLORS_DAY_NIGHT;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF0C6A86 : 0xFFEAFAFF;
                s.fillColor2 = isOut ? 0xFF1E40AF : 0xFFCFEFFC;
                s.gradientAngle = 110;
                s.opacityPercent = 100;
                s.strokeWidthDp = 0.9f;
                s.strokeColor = isOut ? 0x55FFFFFF : 0x660EA5E9;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_WAVES;
                s.accentColorAuto = false;
                s.accentColor = isOut ? 0xFFFFFFFF : 0xFF0EA5E9;
                break;

            case PRESET_HOLOGRAM:
                s.cornerRadiusDp = 18;
                s.tailMode = TAIL_CRYSTAL;
                s.colorMode = COLORS_DAY_NIGHT;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFFBDF3FF : 0xFFF6F1FF;
                s.fillColor2 = isOut ? 0xFFFFD0EE : 0xFFE9FBFF;
                s.gradientAngle = 135;
                s.opacityPercent = 100;
                s.strokeWidthDp = 1.0f;
                s.strokeColor = isOut ? 0xCCFFFFFF : 0x66C4B5FD;
                s.glowEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_IRIDESCENT;
                s.accentColorAuto = false;
                s.accentColor = isOut ? 0xFF8B5CF6 : 0xFF22B8CF;
                break;

            case PRESET_LAVA:
                s.cornerRadiusDp = 14;
                s.tailMode = TAIL_DRIPS;
                s.colorMode = COLORS_DAY_NIGHT;
                s.fillType = FILL_GRADIENT;
                s.fillColor1 = isOut ? 0xFF3A0F0A : 0xFF1A1210;
                s.fillColor2 = isOut ? 0xFF8A2A10 : 0xFF2E1914;
                s.gradientAngle = 90;
                s.opacityPercent = 100;
                s.strokeWidthDp = 1.1f;
                s.strokeColor = isOut ? 0xCCFB923C : 0x99F97316;
                s.glowEnabled = true;
                s.glowColor = 0xFFF97316;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_EMBERS;
                s.accentColorAuto = false;
                s.accentColor = isOut ? 0xFFFFB454 : 0xFFFB923C;
                break;

            case PRESET_DEFAULT:
            default:
                s.presetId = PRESET_DEFAULT;
                s.cornerRadiusDp = DEFAULT_CORNER_RADIUS_DP;
                s.tailMode = TAIL_CLASSIC;
                s.fillType = FILL_THEME_DEFAULT;
                s.opacityPercent = DEFAULT_OPACITY_PERCENT;
                s.textColorMode = TEXT_COLOR_AUTO;
                s.strokeWidthDp = 0f;
                s.glowEnabled = false;
                s.accentStripeEnabled = false;
                s.shadowEnabled = true;
                s.ornamentType = ORNAMENT_NONE;
                s.accentColorAuto = true;
                s.accentColor = 0xFFFFFFFF;
                break;
        }
        return s.clamp();
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    @Nullable
    private static String normalizeEmpty(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
