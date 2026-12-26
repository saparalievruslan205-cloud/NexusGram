package tw.nekomimi.nekogram.nexus.profile;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.text.TextUtils;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.exifinterface.media.ExifInterface;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import tw.nekomimi.nekogram.nexus.social.NexusSocialProfileManager;

/**
 * Isolated configuration and storage for Nexus Profile Studio.
 * Uses dedicated {@link SharedPreferences} ({@value #PREFS_NAME}) and stores custom
 * backdrop imagery under {@code <filesDir>/nexus_profile/backdrop.jpg}.
 */
public final class NexusProfileConfig {

    public static final String PREFS_NAME = "nexus_profile_config";

    private static final String KEY_ENABLED = "custom_backdrop_enabled";
    private static final String KEY_MODE = "backdrop_mode";
    private static final String KEY_BLUR_RADIUS = "blur_radius";
    private static final String KEY_DIM_ALPHA = "dim_alpha";
    private static final String KEY_LIQUID_GLASS_STRENGTH = "liquid_glass_strength";
    private static final String KEY_ADAPTIVE_BUTTONS = "adaptive_buttons_enabled";
    private static final String KEY_PALETTE_PRIMARY = "palette_primary";
    private static final String KEY_PALETTE_SECONDARY = "palette_secondary";
    private static final String KEY_PALETTE_ACCENT = "palette_accent";
    private static final String KEY_PALETTE_LIGHT = "palette_is_light";
    private static final String KEY_CUSTOM_PRIMARY = "custom_palette_primary";
    private static final String KEY_CUSTOM_SECONDARY = "custom_palette_secondary";
    private static final String KEY_CUSTOM_ACCENT = "custom_palette_accent";
    private static final String KEY_CUSTOM_LIGHT = "custom_palette_is_light";
    private static final String KEY_HAS_CUSTOM_PALETTE = "has_custom_palette";

    private static final String KEY_BACKDROP_COVERAGE = "backdrop_coverage";
    private static final String KEY_BODY_BLUR_RADIUS = "body_blur_radius";
    private static final String KEY_BODY_DIM_ALPHA = "body_dim_alpha";
    private static final String KEY_CARD_OPACITY = "card_opacity_percent";
    private static final String KEY_CARD_CORNER_RADIUS = "card_corner_radius_dp";
    private static final String KEY_CARD_GLASS_TONE = "card_glass_tone";
    private static final String KEY_HEADER_HEIGHT_STYLE = "header_height_style";
    private static final String KEY_HEADER_ALIGNMENT = "header_alignment";
    private static final String KEY_AVATAR_SHAPE = "avatar_shape";
    private static final String KEY_ACTION_STYLE = "action_button_style";
    private static final String KEY_ACTION_HEIGHT = "action_button_height";
    private static final String KEY_ACTION_RADIUS = "action_button_radius_dp";
    private static final String KEY_ACTION_ORDER = "action_order";
    private static final String KEY_ENABLED_ACTIONS = "enabled_actions";
    private static final String KEY_BLOCK_ORDER = "block_order";
    private static final String KEY_INFO_ROW_ORDER = "info_row_order";
    private static final String KEY_HIDDEN_INFO_ROWS = "hidden_info_rows";
    private static final String KEY_SEPARATE_INFO_CARDS = "separate_info_cards";
    private static final String KEY_HIDE_GIFTS_ORBIT = "hide_gifts_orbit";
    private static final String KEY_HIDE_EMOJI_PATTERN = "hide_emoji_pattern";
    private static final String KEY_HIDE_RATING_BADGE = "hide_rating_badge";
    private static final String KEY_HIDE_MUSIC_PILL = "hide_music_pill";
    private static final String KEY_SAVED_PRESETS = "saved_profile_presets";

    public static final boolean DEFAULT_ENABLED = false;
    public static final int MIN_BLUR_RADIUS = 0;
    public static final int MAX_BLUR_RADIUS = 25;
    public static final int DEFAULT_BLUR_RADIUS = 8;

    public static final int MIN_DIM_ALPHA = 0;
    public static final int MAX_DIM_ALPHA = 70;
    public static final int DEFAULT_DIM_ALPHA = 22;

    public static final int DEFAULT_BODY_BLUR_RADIUS = 18;
    public static final int MIN_BODY_DIM_ALPHA = 0;
    public static final int MAX_BODY_DIM_ALPHA = 85;
    public static final int DEFAULT_BODY_DIM_ALPHA = 38;

    public static final int MIN_CARD_OPACITY = 50;
    public static final int MAX_CARD_OPACITY = 95;
    public static final int DEFAULT_CARD_OPACITY = 74;

    public static final int MIN_CARD_CORNER_RADIUS_DP = 8;
    public static final int MAX_CARD_CORNER_RADIUS_DP = 24;
    public static final int DEFAULT_CARD_CORNER_RADIUS_DP = 16;

    public static final int MIN_ACTION_RADIUS_DP = 8;
    public static final int MAX_ACTION_RADIUS_DP = 22;
    public static final int DEFAULT_ACTION_RADIUS_DP = 16;

    public static final int MAX_SAVED_PRESETS = 16;

    public static final String ACTION_SET_PHOTO = "set_photo";
    public static final String ACTION_EDIT_INFO = "edit_info";
    public static final String ACTION_SETTINGS = "settings";
    public static final String ACTION_EDIT_USERNAME = "edit_username";
    public static final String ACTION_STORY = "story";
    public static final String ACTION_SHARE = "share";
    public static final String ACTION_NEXUS_STUDIO = "nexus_studio";

    private static final List<String> DEFAULT_ACTION_ORDER = Collections.unmodifiableList(Arrays.asList(
            ACTION_SET_PHOTO,
            ACTION_EDIT_INFO,
            ACTION_SETTINGS,
            ACTION_EDIT_USERNAME,
            ACTION_STORY,
            ACTION_SHARE,
            ACTION_NEXUS_STUDIO
    ));

    private static final List<String> DEFAULT_ENABLED_ACTIONS = Collections.unmodifiableList(Arrays.asList(
            ACTION_SET_PHOTO,
            ACTION_EDIT_INFO,
            ACTION_SETTINGS
    ));

    public static final String BLOCK_CHANNEL = "channel";
    public static final String BLOCK_INFO = "info";
    public static final String BLOCK_LINKED_COMMUNITY = "linked_community";

    private static final List<String> DEFAULT_BLOCK_ORDER = Collections.unmodifiableList(Arrays.asList(
            BLOCK_CHANNEL,
            BLOCK_INFO,
            BLOCK_LINKED_COMMUNITY
    ));

    public static final String INFO_PHONE = "phone";
    public static final String INFO_BIO = "bio";
    public static final String INFO_USERNAME = "username";
    public static final String INFO_BIRTHDAY = "birthday";
    public static final String INFO_BUSINESS = "business";

    private static final List<String> DEFAULT_INFO_ROW_ORDER = Collections.unmodifiableList(Arrays.asList(
            INFO_PHONE,
            INFO_BIO,
            INFO_USERNAME,
            INFO_BIRTHDAY,
            INFO_BUSINESS
    ));

    public enum BackdropCoverage {
        HEADER_ONLY("HEADER_ONLY"),
        FULL_PROFILE("FULL_PROFILE"),
        HEADER_PLUS_BLUR_BODY("HEADER_PLUS_BLUR_BODY");

        public final String storageKey;

        BackdropCoverage(String storageKey) {
            this.storageKey = storageKey;
        }

        @NonNull
        public static BackdropCoverage fromKey(@Nullable String key) {
            if (key != null) {
                for (BackdropCoverage v : values()) {
                    if (v.storageKey.equals(key)) {
                        return v;
                    }
                }
            }
            return HEADER_ONLY;
        }
    }

    public enum CardGlassTone {
        AUTO("AUTO"),
        LIGHT("LIGHT"),
        DARK("DARK"),
        ART_TINT("ART_TINT");

        public final String storageKey;

        CardGlassTone(String storageKey) {
            this.storageKey = storageKey;
        }

        @NonNull
        public static CardGlassTone fromKey(@Nullable String key) {
            if (key != null) {
                for (CardGlassTone v : values()) {
                    if (v.storageKey.equals(key)) {
                        return v;
                    }
                }
            }
            return AUTO;
        }
    }

    public enum HeaderHeightStyle {
        COMPACT("COMPACT"),
        STANDARD("STANDARD"),
        HERO("HERO");

        public final String storageKey;

        HeaderHeightStyle(String storageKey) {
            this.storageKey = storageKey;
        }

        @NonNull
        public static HeaderHeightStyle fromKey(@Nullable String key) {
            if (key != null) {
                for (HeaderHeightStyle v : values()) {
                    if (v.storageKey.equals(key)) {
                        return v;
                    }
                }
            }
            return STANDARD;
        }
    }

    public enum HeaderAlignment {
        CENTER("CENTER"),
        LEFT("LEFT"),
        RIGHT("RIGHT");

        public final String storageKey;

        HeaderAlignment(String storageKey) {
            this.storageKey = storageKey;
        }

        @NonNull
        public static HeaderAlignment fromKey(@Nullable String key) {
            if (key != null) {
                for (HeaderAlignment v : values()) {
                    if (v.storageKey.equals(key)) {
                        return v;
                    }
                }
            }
            return CENTER;
        }
    }

    public enum AvatarShape {
        CIRCLE("CIRCLE"),
        SQUIRCLE("SQUIRCLE"),
        ROUNDED_SQUARE("ROUNDED_SQUARE");

        public final String storageKey;

        AvatarShape(String storageKey) {
            this.storageKey = storageKey;
        }

        @NonNull
        public static AvatarShape fromKey(@Nullable String key) {
            if (key != null) {
                for (AvatarShape v : values()) {
                    if (v.storageKey.equals(key)) {
                        return v;
                    }
                }
            }
            return CIRCLE;
        }
    }

    public enum ActionButtonStyle {
        ICON_AND_TEXT("ICON_AND_TEXT"),
        ICONS_ONLY("ICONS_ONLY"),
        HIDDEN("HIDDEN");

        public final String storageKey;

        ActionButtonStyle(String storageKey) {
            this.storageKey = storageKey;
        }

        @NonNull
        public static ActionButtonStyle fromKey(@Nullable String key) {
            if (key != null) {
                for (ActionButtonStyle v : values()) {
                    if (v.storageKey.equals(key)) {
                        return v;
                    }
                }
            }
            return ICON_AND_TEXT;
        }
    }

    public enum ActionButtonHeight {
        COMPACT("COMPACT"),
        NORMAL("NORMAL"),
        TALL("TALL");

        public final String storageKey;

        ActionButtonHeight(String storageKey) {
            this.storageKey = storageKey;
        }

        @NonNull
        public static ActionButtonHeight fromKey(@Nullable String key) {
            if (key != null) {
                for (ActionButtonHeight v : values()) {
                    if (v.storageKey.equals(key)) {
                        return v;
                    }
                }
            }
            return NORMAL;
        }
    }

    public static final class SavedProfilePreset {
        @NonNull public final String id;
        @NonNull public final String name;
        @NonNull public final BackdropMode backdropMode;
        public final boolean enabled;
        @NonNull public final BackdropCoverage coverage;
        public final int blurRadius;
        public final int dimAlpha;
        public final int bodyBlurRadius;
        public final int bodyDimAlpha;
        public final int liquidGlassStrength;
        public final int cardOpacityPercent;
        public final int cardCornerRadiusDp;
        @NonNull public final CardGlassTone cardGlassTone;
        public final boolean adaptiveButtonsEnabled;
        @ColorInt public final int primaryColor;
        @ColorInt public final int secondaryColor;
        @ColorInt public final int accentColor;
        public final boolean isLightBackdrop;
        @NonNull public final HeaderHeightStyle headerHeightStyle;
        @NonNull public final HeaderAlignment headerAlignment;
        @NonNull public final AvatarShape avatarShape;
        @NonNull public final ActionButtonStyle actionButtonStyle;
        @NonNull public final ActionButtonHeight actionButtonHeight;
        public final int actionButtonRadiusDp;
        @NonNull public final List<String> actionOrder;
        @NonNull public final Set<String> enabledActions;
        @NonNull public final List<String> blockOrder;
        @NonNull public final List<String> infoRowOrder;
        @NonNull public final Set<String> hiddenInfoRows;
        public final boolean separateInfoCards;
        public final boolean hideGiftsOrbit;
        public final boolean hideEmojiPattern;
        public final boolean hideRatingBadge;
        public final boolean hideMusicPill;

        public SavedProfilePreset(
                @NonNull String id,
                @NonNull String name,
                boolean enabled,
                @NonNull BackdropMode backdropMode,
                @NonNull BackdropCoverage coverage,
                int blurRadius,
                int dimAlpha,
                int bodyBlurRadius,
                int bodyDimAlpha,
                int liquidGlassStrength,
                int cardOpacityPercent,
                int cardCornerRadiusDp,
                @NonNull CardGlassTone cardGlassTone,
                boolean adaptiveButtonsEnabled,
                @ColorInt int primaryColor,
                @ColorInt int secondaryColor,
                @ColorInt int accentColor,
                boolean isLightBackdrop,
                @NonNull HeaderHeightStyle headerHeightStyle,
                @NonNull HeaderAlignment headerAlignment,
                @NonNull AvatarShape avatarShape,
                @NonNull ActionButtonStyle actionButtonStyle,
                @NonNull ActionButtonHeight actionButtonHeight,
                int actionButtonRadiusDp,
                @NonNull List<String> actionOrder,
                @NonNull Set<String> enabledActions,
                @NonNull List<String> blockOrder,
                @NonNull List<String> infoRowOrder,
                @NonNull Set<String> hiddenInfoRows,
                boolean separateInfoCards,
                boolean hideGiftsOrbit,
                boolean hideEmojiPattern,
                boolean hideRatingBadge,
                boolean hideMusicPill) {
            this.id = id;
            this.name = name;
            this.enabled = enabled;
            this.backdropMode = backdropMode;
            this.coverage = coverage;
            this.blurRadius = blurRadius;
            this.dimAlpha = dimAlpha;
            this.bodyBlurRadius = bodyBlurRadius;
            this.bodyDimAlpha = bodyDimAlpha;
            this.liquidGlassStrength = liquidGlassStrength;
            this.cardOpacityPercent = cardOpacityPercent;
            this.cardCornerRadiusDp = cardCornerRadiusDp;
            this.cardGlassTone = cardGlassTone;
            this.adaptiveButtonsEnabled = adaptiveButtonsEnabled;
            this.primaryColor = primaryColor;
            this.secondaryColor = secondaryColor;
            this.accentColor = accentColor;
            this.isLightBackdrop = isLightBackdrop;
            this.headerHeightStyle = headerHeightStyle;
            this.headerAlignment = headerAlignment;
            this.avatarShape = avatarShape;
            this.actionButtonStyle = actionButtonStyle;
            this.actionButtonHeight = actionButtonHeight;
            this.actionButtonRadiusDp = actionButtonRadiusDp;
            this.actionOrder = Collections.unmodifiableList(new ArrayList<>(actionOrder));
            this.enabledActions = Collections.unmodifiableSet(new LinkedHashSet<>(enabledActions));
            this.blockOrder = Collections.unmodifiableList(new ArrayList<>(blockOrder));
            this.infoRowOrder = Collections.unmodifiableList(new ArrayList<>(infoRowOrder));
            this.hiddenInfoRows = Collections.unmodifiableSet(new LinkedHashSet<>(hiddenInfoRows));
            this.separateInfoCards = separateInfoCards;
            this.hideGiftsOrbit = hideGiftsOrbit;
            this.hideEmojiPattern = hideEmojiPattern;
            this.hideRatingBadge = hideRatingBadge;
            this.hideMusicPill = hideMusicPill;
        }
    }

    public static final int MIN_LIQUID_GLASS_STRENGTH = 0;
    public static final int MAX_LIQUID_GLASS_STRENGTH = 100;
    public static final int DEFAULT_LIQUID_GLASS_STRENGTH = 75;

    public static final boolean DEFAULT_ADAPTIVE_BUTTONS = true;
    public static final int MAX_IMPORT_DIMENSION = 1440;
    public static final int MAX_SOURCE_DIMENSION = 1920;

    private static final String BACKDROP_DIR_NAME = "nexus_profile";
    private static final String BACKDROP_FILE_NAME = "backdrop.jpg";
    private static final String BACKDROP_SOURCE_FILE_NAME = "backdrop_source.jpg";

    public enum BackdropMode {
        NONE(
                "NONE",
                NexusPaletteExtractor.DEFAULT_PRIMARY,
                NexusPaletteExtractor.DEFAULT_SECONDARY,
                NexusPaletteExtractor.DEFAULT_ACCENT,
                false,
                new int[]{0xFF1C2942, 0xFF2D436B, 0xFF162033}
        ),
        CUSTOM_IMAGE(
                "CUSTOM_IMAGE",
                NexusPaletteExtractor.DEFAULT_PRIMARY,
                NexusPaletteExtractor.DEFAULT_SECONDARY,
                NexusPaletteExtractor.DEFAULT_ACCENT,
                false,
                new int[]{0xFF1C2942, 0xFF2D436B, 0xFF162033}
        ),
        PRESET_AURORA(
                "PRESET_AURORA",
                0xFF0E2A3A,
                0xFF18666B,
                0xFF4FFFD1,
                false,
                new int[]{0xFF0A192F, 0xFF124E66, 0xFF2EC4B6, 0xFF7B2CBF}
        ),
        PRESET_MIDNIGHT_GLASS(
                "PRESET_MIDNIGHT_GLASS",
                0xFF11182E,
                0xFF22335C,
                0xFF6EA8FF,
                false,
                new int[]{0xFF090D1A, 0xFF162344, 0xFF27427A, 0xFF1A1F38}
        ),
        PRESET_SUNSET_SILK(
                "PRESET_SUNSET_SILK",
                0xFF5A2547,
                0xFFC95A52,
                0xFFFFAD66,
                false,
                new int[]{0xFF2B1331, 0xFF7B2D52, 0xFFD96459, 0xFFF2AE72}
        ),
        PRESET_WINTER_FROST(
                "PRESET_WINTER_FROST",
                0xFFBFD7EC,
                0xFFE4F0FA,
                0xFF3E84D6,
                true,
                new int[]{0xFFDCECF9, 0xFFB8D4EE, 0xFF8EB8E5, 0xFFEAF3FC}
        ),
        PRESET_CYBER_NEON(
                "PRESET_CYBER_NEON",
                0xFF1A0F33,
                0xFF47166B,
                0xFFFF49C1,
                false,
                new int[]{0xFF0C071A, 0xFF2E1059, 0xFF00C2FF, 0xFFFF2E9F}
        ),
        PRESET_EMERALD_MIST(
                "PRESET_EMERALD_MIST",
                0xFF0B2922,
                0xFF145946,
                0xFF34D399,
                false,
                new int[]{0xFF071A16, 0xFF0F4A3B, 0xFF2DD4BF, 0xFF065F46}
        ),
        PRESET_ROSE_QUARTZ(
                "PRESET_ROSE_QUARTZ",
                0xFF36192C,
                0xFF7A2E4D,
                0xFFFB7185,
                false,
                new int[]{0xFF210E1C, 0xFF6B2444, 0xFFFB7185, 0xFFFDBA74}
        ),
        PRESET_OBSIDIAN_GOLD(
                "PRESET_OBSIDIAN_GOLD",
                0xFF171614,
                0xFF3B2F1D,
                0xFFF5C451,
                false,
                new int[]{0xFF0E0D0C, 0xFF2A2116, 0xFFD99A3B, 0xFF1C1917}
        );

        public final String storageKey;
        @ColorInt public final int defaultPrimary;
        @ColorInt public final int defaultSecondary;
        @ColorInt public final int defaultAccent;
        public final boolean defaultLight;
        @ColorInt public final int[] gradientColors;

        BackdropMode(
                String storageKey,
                @ColorInt int defaultPrimary,
                @ColorInt int defaultSecondary,
                @ColorInt int defaultAccent,
                boolean defaultLight,
                @ColorInt int[] gradientColors) {
            this.storageKey = storageKey;
            this.defaultPrimary = defaultPrimary;
            this.defaultSecondary = defaultSecondary;
            this.defaultAccent = defaultAccent;
            this.defaultLight = defaultLight;
            this.gradientColors = gradientColors;
        }

        public boolean isPreset() {
            return this == PRESET_AURORA
                    || this == PRESET_MIDNIGHT_GLASS
                    || this == PRESET_SUNSET_SILK
                    || this == PRESET_WINTER_FROST
                    || this == PRESET_CYBER_NEON
                    || this == PRESET_EMERALD_MIST
                    || this == PRESET_ROSE_QUARTZ
                    || this == PRESET_OBSIDIAN_GOLD;
        }

        @NonNull
        public static BackdropMode fromKey(@Nullable String key) {
            if (key == null) {
                return NONE;
            }
            for (BackdropMode mode : values()) {
                if (mode.storageKey.equals(key)) {
                    return mode;
                }
            }
            return NONE;
        }

        @NonNull
        public static BackdropMode[] presets() {
            return new BackdropMode[]{
                    PRESET_AURORA,
                    PRESET_MIDNIGHT_GLASS,
                    PRESET_SUNSET_SILK,
                    PRESET_WINTER_FROST,
                    PRESET_CYBER_NEON,
                    PRESET_EMERALD_MIST,
                    PRESET_ROSE_QUARTZ,
                    PRESET_OBSIDIAN_GOLD
            };
        }
    }

    private static final Object LOCK = new Object();
    private static final AtomicLong CONFIG_VERSION = new AtomicLong(1L);
    private static final AtomicLong IMAGE_VERSION = new AtomicLong(1L);

    @Nullable
    private static volatile Context loadedContext;
    private static volatile boolean loaded;
    private static volatile int loadedAccount = -1;
    private static volatile boolean hasCustomFileCached;

    private static volatile boolean customBackdropEnabled = DEFAULT_ENABLED;
    private static volatile BackdropMode backdropMode = BackdropMode.NONE;
    private static volatile int blurRadius = DEFAULT_BLUR_RADIUS;
    private static volatile int dimAlpha = DEFAULT_DIM_ALPHA;
    private static volatile int liquidGlassStrength = DEFAULT_LIQUID_GLASS_STRENGTH;
    private static volatile boolean adaptiveButtonsEnabled = DEFAULT_ADAPTIVE_BUTTONS;
    @ColorInt private static volatile int primaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
    @ColorInt private static volatile int secondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
    @ColorInt private static volatile int accentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
    private static volatile boolean isLightBackdrop = false;

    private static volatile boolean hasCustomImagePalette;
    @ColorInt private static volatile int customPrimaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
    @ColorInt private static volatile int customSecondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
    @ColorInt private static volatile int customAccentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
    private static volatile boolean customIsLightBackdrop = false;

    private static volatile BackdropCoverage backdropCoverage = BackdropCoverage.HEADER_ONLY;
    private static volatile int bodyBlurRadius = DEFAULT_BODY_BLUR_RADIUS;
    private static volatile int bodyDimAlpha = DEFAULT_BODY_DIM_ALPHA;
    private static volatile int cardOpacityPercent = DEFAULT_CARD_OPACITY;
    private static volatile int cardCornerRadiusDp = DEFAULT_CARD_CORNER_RADIUS_DP;
    private static volatile CardGlassTone cardGlassTone = CardGlassTone.AUTO;
    private static volatile HeaderHeightStyle headerHeightStyle = HeaderHeightStyle.STANDARD;
    private static volatile HeaderAlignment headerAlignment = HeaderAlignment.CENTER;
    private static volatile AvatarShape avatarShape = AvatarShape.CIRCLE;
    private static volatile ActionButtonStyle actionButtonStyle = ActionButtonStyle.ICON_AND_TEXT;
    private static volatile ActionButtonHeight actionButtonHeight = ActionButtonHeight.NORMAL;
    private static volatile int actionButtonRadiusDp = DEFAULT_ACTION_RADIUS_DP;
    private static volatile List<String> actionOrder = new ArrayList<>(DEFAULT_ACTION_ORDER);
    private static volatile Set<String> enabledActions = new LinkedHashSet<>(DEFAULT_ENABLED_ACTIONS);
    private static volatile List<String> blockOrder = new ArrayList<>(DEFAULT_BLOCK_ORDER);
    private static volatile List<String> infoRowOrder = new ArrayList<>(DEFAULT_INFO_ROW_ORDER);
    private static volatile Set<String> hiddenInfoRows = new LinkedHashSet<>();
    private static volatile boolean separateInfoCards = false;
    private static volatile boolean hideGiftsOrbit = false;
    private static volatile boolean hideEmojiPattern = false;
    private static volatile boolean hideRatingBadge = false;
    private static volatile boolean hideMusicPill = false;
    private static volatile List<SavedProfilePreset> savedPresets = new ArrayList<>();

    private NexusProfileConfig() {
    }

    public static long getConfigVersion() {
        return CONFIG_VERSION.get();
    }

    public static long getImageVersion() {
        return IMAGE_VERSION.get();
    }

    public static boolean isCustomBackdropEnabled() {
        ensureLoaded();
        if (!customBackdropEnabled) {
            return false;
        }
        BackdropMode mode = backdropMode;
        if (mode == BackdropMode.NONE) {
            return false;
        }
        if (mode == BackdropMode.CUSTOM_IMAGE) {
            return hasCustomBackdropFile();
        }
        return true;
    }

    public static boolean isCustomBackdropToggleOn() {
        ensureLoaded();
        return customBackdropEnabled;
    }

    public static void setCustomBackdropEnabled(boolean enabled) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            customBackdropEnabled = enabled;
            if (enabled) {
                if (backdropMode == BackdropMode.CUSTOM_IMAGE && !checkCustomBackdropFileOnDisk()) {
                    hasCustomFileCached = false;
                    backdropMode = BackdropMode.PRESET_AURORA;
                    applyPresetPaletteLocked(BackdropMode.PRESET_AURORA);
                } else if (backdropMode == BackdropMode.NONE) {
                    if (checkCustomBackdropFileOnDisk()) {
                        hasCustomFileCached = true;
                        backdropMode = BackdropMode.CUSTOM_IMAGE;
                        applyCustomImagePaletteLocked();
                    } else {
                        hasCustomFileCached = false;
                        backdropMode = BackdropMode.PRESET_AURORA;
                        applyPresetPaletteLocked(BackdropMode.PRESET_AURORA);
                    }
                }
            }
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
        NexusSocialProfileManager.onOwnCustomizationChanged();
    }

    @NonNull
    public static BackdropMode getBackdropMode() {
        ensureLoaded();
        return backdropMode;
    }

    public static void setBackdropMode(@NonNull BackdropMode mode) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            backdropMode = mode;
            if (mode == BackdropMode.NONE) {
                customBackdropEnabled = false;
            } else {
                customBackdropEnabled = true;
                if (mode.isPreset()) {
                    applyPresetPaletteLocked(mode);
                } else if (mode == BackdropMode.CUSTOM_IMAGE) {
                    applyCustomImagePaletteLocked();
                }
            }
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
        NexusSocialProfileManager.onOwnCustomizationChanged();
    }

    public static int getBlurRadius() {
        ensureLoaded();
        return blurRadius;
    }

    public static void setBlurRadius(int radius) {
        int clamped = clampBlurRadius(radius);
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (blurRadius == clamped) {
                return;
            }
            blurRadius = clamped;
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().putInt(KEY_BLUR_RADIUS, clamped).apply();
            }
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static int getDimAlpha() {
        ensureLoaded();
        return dimAlpha;
    }

    public static void setDimAlpha(int percent) {
        int clamped = clampDimAlpha(percent);
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (dimAlpha == clamped) {
                return;
            }
            dimAlpha = clamped;
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().putInt(KEY_DIM_ALPHA, clamped).apply();
            }
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static int getLiquidGlassStrength() {
        ensureLoaded();
        return liquidGlassStrength;
    }

    public static void setLiquidGlassStrength(int strength) {
        int clamped = clampLiquidGlassStrength(strength);
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (liquidGlassStrength == clamped) {
                return;
            }
            liquidGlassStrength = clamped;
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().putInt(KEY_LIQUID_GLASS_STRENGTH, clamped).apply();
            }
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static boolean isAdaptiveButtonsEnabled() {
        ensureLoaded();
        return adaptiveButtonsEnabled;
    }

    public static void setAdaptiveButtonsEnabled(boolean enabled) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (adaptiveButtonsEnabled == enabled) {
                return;
            }
            adaptiveButtonsEnabled = enabled;
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().putBoolean(KEY_ADAPTIVE_BUTTONS, enabled).apply();
            }
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @ColorInt
    public static int getPrimaryColor() {
        ensureLoaded();
        return primaryColor;
    }

    @ColorInt
    public static int getSecondaryColor() {
        ensureLoaded();
        return secondaryColor;
    }

    @ColorInt
    public static int getAccentColor() {
        ensureLoaded();
        return accentColor;
    }

    public static boolean isLightBackdrop() {
        ensureLoaded();
        return isLightBackdrop;
    }

    public static boolean isEffectiveLightBackdrop() {
        ensureLoaded();
        return NexusPaletteExtractor.isEffectiveLightBackdrop(
                primaryColor, secondaryColor, isLightBackdrop, dimAlpha);
    }

    @NonNull
    public static NexusPaletteExtractor.PaletteResult getCachedPalette() {
        ensureLoaded();
        boolean effectiveLight = isEffectiveLightBackdrop();
        return NexusPaletteExtractor.buildResult(
                primaryColor,
                secondaryColor,
                accentColor,
                effectiveLight,
                liquidGlassStrength,
                adaptiveButtonsEnabled,
                dimAlpha
        );
    }

    public static void setCustomAccentColor(@ColorInt int accent) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            accentColor = accent;
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().putInt(KEY_PALETTE_ACCENT, accent).apply();
            }
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static void restoreAutoPalette() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (backdropMode == BackdropMode.CUSTOM_IMAGE) {
                applyCustomImagePaletteLocked();
            } else if (backdropMode.isPreset()) {
                applyPresetPaletteLocked(backdropMode);
            } else {
                primaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
                secondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
                accentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
                isLightBackdrop = false;
            }
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static void setPalette(@ColorInt int primary, @ColorInt int secondary, @ColorInt int accent, boolean light) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            primaryColor = primary;
            secondaryColor = secondary;
            accentColor = accent;
            isLightBackdrop = light;
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit()
                        .putInt(KEY_PALETTE_PRIMARY, primary)
                        .putInt(KEY_PALETTE_SECONDARY, secondary)
                        .putInt(KEY_PALETTE_ACCENT, accent)
                        .putBoolean(KEY_PALETTE_LIGHT, light)
                        .apply();
            }
            CONFIG_VERSION.incrementAndGet();
        }
    }

    private static int getActiveAccount() {
        return Math.max(0, UserConfig.selectedAccount);
    }

    @NonNull
    private static String getPrefsNameForAccount(int account) {
        return account <= 0 ? PREFS_NAME : (PREFS_NAME + "_" + account);
    }

    @NonNull
    private static File getBackdropDirForAccount(int account) {
        File root = ApplicationLoader.getFilesDirFixed();
        File base = new File(root, BACKDROP_DIR_NAME);
        return account <= 0 ? base : new File(base, "acc_" + account);
    }

    @NonNull
    public static File getCustomBackdropFile() {
        return new File(getBackdropDirForAccount(getActiveAccount()), BACKDROP_FILE_NAME);
    }

    @NonNull
    public static File getCustomBackdropSourceFile() {
        return new File(getBackdropDirForAccount(getActiveAccount()), BACKDROP_SOURCE_FILE_NAME);
    }

    public static boolean hasCustomBackdropFile() {
        ensureLoaded();
        return hasCustomFileCached;
    }

    private static boolean checkCustomBackdropFileOnDisk() {
        try {
            File file = getCustomBackdropFile();
            return file.exists() && file.length() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Decodes a user-selected image URI with safe downsampling (&lt;= 1440px), persists it into
     * internal storage, extracts its adaptive palette, and activates {@link BackdropMode#CUSTOM_IMAGE}.
     * Must be called on a background thread.
     */
    @Nullable
    public static Bitmap importCustomBackdropImage(@NonNull Context context, @NonNull Uri uri) {
        return importCustomBackdropImage(context, null, uri);
    }

    /**
     * Decodes a user-selected image from a local file path (preferred for the in-app gallery) with
     * fallback to a {@code content://} URI, applies EXIF orientation and safe downsampling
     * (&lt;= 1440px), persists it into internal storage, extracts its adaptive palette, and activates
     * {@link BackdropMode#CUSTOM_IMAGE}. Must be called on a background thread.
     */
    @Nullable
    public static Bitmap importCustomBackdropImage(
            @NonNull Context context,
            @Nullable String path,
            @Nullable Uri fallbackUri) {
        Bitmap decoded = null;
        if (!TextUtils.isEmpty(path)) {
            decoded = decodeSampledBitmapFromFile(path, MAX_IMPORT_DIMENSION);
        }
        if (decoded == null && fallbackUri != null) {
            decoded = decodeSampledBitmap(context, fallbackUri, MAX_IMPORT_DIMENSION);
        }
        if (decoded == null) {
            return null;
        }
        if (!saveCustomBackdropBitmap(decoded)) {
            decoded.recycle();
            return null;
        }
        return decoded;
    }

    /**
     * Decodes a high-resolution source image (&lt;= 1920px) for interactive framing in
     * {@link NexusProfileCropActivity}. Must be called on a background thread.
     */
    @Nullable
    public static Bitmap decodeSourceBitmap(
            @NonNull Context context,
            @Nullable String path,
            @Nullable Uri fallbackUri) {
        Bitmap decoded = null;
        if (!TextUtils.isEmpty(path)) {
            decoded = decodeSampledBitmapFromFile(path, MAX_SOURCE_DIMENSION);
        }
        if (decoded == null && fallbackUri != null) {
            decoded = decodeSampledBitmap(context, fallbackUri, MAX_SOURCE_DIMENSION);
        }
        return decoded;
    }

    /**
     * Loads the full uncropped source bitmap saved for re-framing, falling back to the cropped
     * backdrop file if the source file does not exist. Must be called on a background thread.
     */
    @Nullable
    public static Bitmap loadCustomBackdropSourceBitmap() {
        File sourceFile = getCustomBackdropSourceFile();
        File toLoad = (sourceFile.exists() && sourceFile.length() > 0) ? sourceFile : getCustomBackdropFile();
        if (!toLoad.exists() || toLoad.length() <= 0) {
            return null;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(toLoad.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                hasCustomFileCached = false;
                return null;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_SOURCE_DIMENSION);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(toLoad.getAbsolutePath(), opts);
        } catch (Throwable e) {
            FileLog.e("NexusProfileConfig loadCustomBackdropSourceBitmap failed", e);
            return null;
        }
    }

    /**
     * Saves a cropped backdrop bitmap (updating palette and active mode) and optionally persists
     * the uncropped source bitmap so the user can re-frame later without re-picking from gallery.
     * Must be called on a background thread.
     */
    public static boolean saveCroppedBackdropBitmap(
            @NonNull Bitmap croppedBitmap,
            @Nullable Bitmap optionalSourceBitmap) {
        if (!saveCustomBackdropBitmap(croppedBitmap)) {
            return false;
        }
        if (optionalSourceBitmap != null && !optionalSourceBitmap.isRecycled()
                && optionalSourceBitmap.getWidth() > 0 && optionalSourceBitmap.getHeight() > 0) {
            saveBitmapAtomically(optionalSourceBitmap, getCustomBackdropSourceFile(), 90);
        }
        return true;
    }

    private static boolean saveBitmapAtomically(@NonNull Bitmap bitmap, @NonNull File target, int jpegQuality) {
        File dir = target.getParentFile();
        if (dir != null && !dir.exists() && !dir.mkdirs()) {
            return false;
        }
        File tmp = new File(dir, target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return false;
            }
            out.flush();
        } catch (Throwable e) {
            FileLog.e("NexusProfileConfig saveBitmapAtomically failed: " + target.getName(), e);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
        if (tmp.renameTo(target)) {
            return true;
        }
        File backup = null;
        if (target.exists()) {
            backup = new File(dir, target.getName() + ".bak");
            if (backup.exists()) {
                //noinspection ResultOfMethodCallIgnored
                backup.delete();
            }
            if (!target.renameTo(backup)) {
                FileLog.e("NexusProfileConfig could not stage backup for: " + target.getName());
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return false;
            }
        }
        if (tmp.renameTo(target)) {
            if (backup != null && backup.exists()) {
                //noinspection ResultOfMethodCallIgnored
                backup.delete();
            }
            return true;
        }
        if (backup != null && backup.exists()) {
            //noinspection ResultOfMethodCallIgnored
            backup.renameTo(target);
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.delete();
        return false;
    }

    /**
     * Saves the provided bitmap to internal storage, extracts its adaptive palette, and activates
     * {@link BackdropMode#CUSTOM_IMAGE}.
     */
    public static boolean saveCustomBackdropBitmap(@NonNull Bitmap bitmap) {
        if (bitmap.isRecycled() || bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
            return false;
        }
        if (!saveBitmapAtomically(bitmap, getCustomBackdropFile(), 92)) {
            return false;
        }

        NexusPaletteExtractor.PaletteResult palette = NexusPaletteExtractor.extract(bitmap);
        synchronized (LOCK) {
            ensureLoadedLocked();
            hasCustomFileCached = true;
            customBackdropEnabled = true;
            backdropMode = BackdropMode.CUSTOM_IMAGE;
            hasCustomImagePalette = true;
            customPrimaryColor = palette.primaryColor;
            customSecondaryColor = palette.secondaryColor;
            customAccentColor = palette.accentColor;
            customIsLightBackdrop = palette.isLightBackdrop;
            primaryColor = palette.primaryColor;
            secondaryColor = palette.secondaryColor;
            accentColor = palette.accentColor;
            isLightBackdrop = palette.isLightBackdrop;
            persistAllLocked();
            IMAGE_VERSION.incrementAndGet();
            CONFIG_VERSION.incrementAndGet();
        }
        NexusSocialProfileManager.onOwnCustomizationChanged();
        return true;
    }

    public static void removeCustomBackdropImage() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            hasCustomFileCached = false;
            hasCustomImagePalette = false;
            customPrimaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
            customSecondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
            customAccentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
            customIsLightBackdrop = false;
            if (backdropMode == BackdropMode.CUSTOM_IMAGE) {
                if (customBackdropEnabled) {
                    backdropMode = BackdropMode.PRESET_AURORA;
                    applyPresetPaletteLocked(BackdropMode.PRESET_AURORA);
                } else {
                    backdropMode = BackdropMode.NONE;
                    primaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
                    secondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
                    accentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
                    isLightBackdrop = false;
                }
            }
            persistAllLocked();
            IMAGE_VERSION.incrementAndGet();
            CONFIG_VERSION.incrementAndGet();
        }
        scheduleBackdropFileDelete();
        NexusSocialProfileManager.onOwnCustomizationChanged();
    }

    @Nullable
    public static Bitmap loadCustomBackdropBitmap() {
        File file = getCustomBackdropFile();
        if (!file.exists() || file.length() <= 0) {
            hasCustomFileCached = false;
            return null;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                hasCustomFileCached = false;
                return null;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_IMPORT_DIMENSION);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            hasCustomFileCached = decoded != null;
            return decoded;
        } catch (Throwable e) {
            FileLog.e("NexusProfileConfig loadCustomBackdropBitmap failed", e);
            return null;
        }
    }

    public static void resetToDefaults() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            hasCustomFileCached = false;
            hasCustomImagePalette = false;
            customPrimaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
            customSecondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
            customAccentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
            customIsLightBackdrop = false;

            customBackdropEnabled = DEFAULT_ENABLED;
            backdropMode = BackdropMode.NONE;
            blurRadius = DEFAULT_BLUR_RADIUS;
            dimAlpha = DEFAULT_DIM_ALPHA;
            liquidGlassStrength = DEFAULT_LIQUID_GLASS_STRENGTH;
            adaptiveButtonsEnabled = DEFAULT_ADAPTIVE_BUTTONS;
            primaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
            secondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
            accentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
            isLightBackdrop = false;

            resetV2FieldsLocked();

            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().clear().apply();
            }
            IMAGE_VERSION.incrementAndGet();
            CONFIG_VERSION.incrementAndGet();
        }
        scheduleBackdropFileDelete();
        NexusSocialProfileManager.onOwnCustomizationChanged();
    }

    public static boolean isFullScreenBackdropActive() {
        ensureLoaded();
        return isCustomBackdropEnabled() && backdropCoverage != BackdropCoverage.HEADER_ONLY;
    }

    @NonNull
    public static BackdropCoverage getBackdropCoverage() {
        ensureLoaded();
        return backdropCoverage;
    }

    public static void setBackdropCoverage(@NonNull BackdropCoverage coverage) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (backdropCoverage == coverage) {
                return;
            }
            backdropCoverage = coverage;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static int getBodyBlurRadius() {
        ensureLoaded();
        return bodyBlurRadius;
    }

    public static void setBodyBlurRadius(int radius) {
        int clamped = clampBlurRadius(radius);
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (bodyBlurRadius == clamped) {
                return;
            }
            bodyBlurRadius = clamped;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static int getBodyDimAlpha() {
        ensureLoaded();
        return bodyDimAlpha;
    }

    public static void setBodyDimAlpha(int percent) {
        int clamped = clampBodyDimAlpha(percent);
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (bodyDimAlpha == clamped) {
                return;
            }
            bodyDimAlpha = clamped;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static int getCardOpacityPercent() {
        ensureLoaded();
        return cardOpacityPercent;
    }

    public static void setCardOpacityPercent(int percent) {
        int clamped = clampCardOpacity(percent);
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (cardOpacityPercent == clamped) {
                return;
            }
            cardOpacityPercent = clamped;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static int getCardCornerRadiusDp() {
        ensureLoaded();
        return cardCornerRadiusDp;
    }

    public static void setCardCornerRadiusDp(int radiusDp) {
        int clamped = clampCardCornerRadiusDp(radiusDp);
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (cardCornerRadiusDp == clamped) {
                return;
            }
            cardCornerRadiusDp = clamped;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static CardGlassTone getCardGlassTone() {
        ensureLoaded();
        return cardGlassTone;
    }

    public static void setCardGlassTone(@NonNull CardGlassTone tone) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (cardGlassTone == tone) {
                return;
            }
            cardGlassTone = tone;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static HeaderHeightStyle getHeaderHeightStyle() {
        ensureLoaded();
        return headerHeightStyle;
    }

    public static void setHeaderHeightStyle(@NonNull HeaderHeightStyle style) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (headerHeightStyle == style) {
                return;
            }
            headerHeightStyle = style;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static HeaderAlignment getHeaderAlignment() {
        ensureLoaded();
        return headerAlignment;
    }

    public static void setHeaderAlignment(@NonNull HeaderAlignment alignment) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (headerAlignment == alignment) {
                return;
            }
            headerAlignment = alignment;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static AvatarShape getAvatarShape() {
        ensureLoaded();
        return avatarShape;
    }

    public static void setAvatarShape(@NonNull AvatarShape shape) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (avatarShape == shape) {
                return;
            }
            avatarShape = shape;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static ActionButtonStyle getActionButtonStyle() {
        ensureLoaded();
        return actionButtonStyle;
    }

    public static void setActionButtonStyle(@NonNull ActionButtonStyle style) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (actionButtonStyle == style) {
                return;
            }
            actionButtonStyle = style;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static ActionButtonHeight getActionButtonHeight() {
        ensureLoaded();
        return actionButtonHeight;
    }

    public static void setActionButtonHeight(@NonNull ActionButtonHeight height) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (actionButtonHeight == height) {
                return;
            }
            actionButtonHeight = height;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static int getActionButtonRadiusDp() {
        ensureLoaded();
        return actionButtonRadiusDp;
    }

    public static void setActionButtonRadiusDp(int radiusDp) {
        int clamped = clampActionRadiusDp(radiusDp);
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (actionButtonRadiusDp == clamped) {
                return;
            }
            actionButtonRadiusDp = clamped;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static List<String> getActionOrder() {
        ensureLoaded();
        return Collections.unmodifiableList(new ArrayList<>(actionOrder));
    }

    public static void setActionOrder(@Nullable List<String> order) {
        List<String> sanitized = sanitizeOrderedList(order, DEFAULT_ACTION_ORDER);
        synchronized (LOCK) {
            ensureLoadedLocked();
            actionOrder = sanitized;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static Set<String> getEnabledActions() {
        ensureLoaded();
        return Collections.unmodifiableSet(new LinkedHashSet<>(enabledActions));
    }

    public static boolean isActionEnabled(@NonNull String actionKey) {
        ensureLoaded();
        return enabledActions.contains(actionKey);
    }

    public static void setActionEnabled(@NonNull String actionKey, boolean enabled) {
        if (!DEFAULT_ACTION_ORDER.contains(actionKey)) {
            return;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
            LinkedHashSet<String> updated = new LinkedHashSet<>(enabledActions);
            if (enabled) {
                updated.add(actionKey);
            } else {
                updated.remove(actionKey);
            }
            enabledActions = updated;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static void setEnabledActions(@Nullable Set<String> actions) {
        LinkedHashSet<String> sanitized = sanitizeKnownSet(actions, DEFAULT_ACTION_ORDER);
        synchronized (LOCK) {
            ensureLoadedLocked();
            enabledActions = sanitized;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static List<String> getEnabledActionSlots() {
        ensureLoaded();
        List<String> order = actionOrder;
        Set<String> enabled = enabledActions;
        List<String> result = new ArrayList<>();
        for (String slot : order) {
            if (enabled.contains(slot)) {
                result.add(slot);
            }
        }
        return result;
    }

    @NonNull
    public static List<String> getBlockOrder() {
        ensureLoaded();
        return Collections.unmodifiableList(new ArrayList<>(blockOrder));
    }

    public static void setBlockOrder(@Nullable List<String> order) {
        List<String> sanitized = sanitizeOrderedList(order, DEFAULT_BLOCK_ORDER);
        synchronized (LOCK) {
            ensureLoadedLocked();
            blockOrder = sanitized;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static List<String> getInfoRowOrder() {
        ensureLoaded();
        return Collections.unmodifiableList(new ArrayList<>(infoRowOrder));
    }

    public static void setInfoRowOrder(@Nullable List<String> order) {
        List<String> sanitized = sanitizeOrderedList(order, DEFAULT_INFO_ROW_ORDER);
        synchronized (LOCK) {
            ensureLoadedLocked();
            infoRowOrder = sanitized;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static Set<String> getHiddenInfoRows() {
        ensureLoaded();
        return Collections.unmodifiableSet(new LinkedHashSet<>(hiddenInfoRows));
    }

    public static boolean isInfoRowHidden(@NonNull String rowKey) {
        ensureLoaded();
        return hiddenInfoRows.contains(rowKey);
    }

    public static void setInfoRowHidden(@NonNull String rowKey, boolean hidden) {
        if (!DEFAULT_INFO_ROW_ORDER.contains(rowKey)) {
            return;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
            LinkedHashSet<String> updated = new LinkedHashSet<>(hiddenInfoRows);
            if (hidden) {
                updated.add(rowKey);
            } else {
                updated.remove(rowKey);
            }
            hiddenInfoRows = updated;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static void setHiddenInfoRows(@Nullable Set<String> hidden) {
        LinkedHashSet<String> sanitized = sanitizeKnownSet(hidden, DEFAULT_INFO_ROW_ORDER);
        synchronized (LOCK) {
            ensureLoadedLocked();
            hiddenInfoRows = sanitized;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static boolean isSeparateInfoCards() {
        ensureLoaded();
        return separateInfoCards;
    }

    public static void setSeparateInfoCards(boolean separate) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (separateInfoCards == separate) {
                return;
            }
            separateInfoCards = separate;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static boolean isHideGiftsOrbit() {
        ensureLoaded();
        return hideGiftsOrbit;
    }

    public static void setHideGiftsOrbit(boolean hide) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (hideGiftsOrbit == hide) {
                return;
            }
            hideGiftsOrbit = hide;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static boolean isHideEmojiPattern() {
        ensureLoaded();
        return hideEmojiPattern;
    }

    public static void setHideEmojiPattern(boolean hide) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (hideEmojiPattern == hide) {
                return;
            }
            hideEmojiPattern = hide;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static boolean isHideRatingBadge() {
        ensureLoaded();
        return hideRatingBadge;
    }

    public static void setHideRatingBadge(boolean hide) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (hideRatingBadge == hide) {
                return;
            }
            hideRatingBadge = hide;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static boolean isHideMusicPill() {
        ensureLoaded();
        return hideMusicPill;
    }

    public static void setHideMusicPill(boolean hide) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (hideMusicPill == hide) {
                return;
            }
            hideMusicPill = hide;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static List<SavedProfilePreset> getSavedPresets() {
        ensureLoaded();
        return Collections.unmodifiableList(new ArrayList<>(savedPresets));
    }

    @Nullable
    public static SavedProfilePreset saveCurrentAsPreset(@Nullable String rawName) {
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty()) {
            name = "Preset";
        }
        if (name.length() > 40) {
            name = name.substring(0, 40).trim();
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
            String id = UUID.randomUUID().toString();
            SavedProfilePreset preset = new SavedProfilePreset(
                    id, name,
                    customBackdropEnabled, backdropMode, backdropCoverage,
                    blurRadius, dimAlpha, bodyBlurRadius, bodyDimAlpha,
                    liquidGlassStrength, cardOpacityPercent, cardCornerRadiusDp, cardGlassTone,
                    adaptiveButtonsEnabled, primaryColor, secondaryColor, accentColor, isLightBackdrop,
                    headerHeightStyle, headerAlignment, avatarShape,
                    actionButtonStyle, actionButtonHeight, actionButtonRadiusDp,
                    actionOrder, enabledActions, blockOrder, infoRowOrder, hiddenInfoRows,
                    separateInfoCards, hideGiftsOrbit, hideEmojiPattern, hideRatingBadge, hideMusicPill
            );
            List<SavedProfilePreset> updated = new ArrayList<>(savedPresets);
            updated.add(0, preset);
            while (updated.size() > MAX_SAVED_PRESETS) {
                updated.remove(updated.size() - 1);
            }
            savedPresets = updated;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
            return preset;
        }
    }

    public static boolean applySavedPreset(@Nullable String presetId) {
        if (TextUtils.isEmpty(presetId)) {
            return false;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
            SavedProfilePreset target = null;
            for (SavedProfilePreset p : savedPresets) {
                if (p.id.equals(presetId)) {
                    target = p;
                    break;
                }
            }
            if (target == null) {
                return false;
            }
            customBackdropEnabled = target.enabled;
            backdropMode = target.backdropMode;
            backdropCoverage = target.coverage;
            blurRadius = clampBlurRadius(target.blurRadius);
            dimAlpha = clampDimAlpha(target.dimAlpha);
            bodyBlurRadius = clampBlurRadius(target.bodyBlurRadius);
            bodyDimAlpha = clampBodyDimAlpha(target.bodyDimAlpha);
            liquidGlassStrength = clampLiquidGlassStrength(target.liquidGlassStrength);
            cardOpacityPercent = clampCardOpacity(target.cardOpacityPercent);
            cardCornerRadiusDp = clampCardCornerRadiusDp(target.cardCornerRadiusDp);
            cardGlassTone = target.cardGlassTone;
            adaptiveButtonsEnabled = target.adaptiveButtonsEnabled;
            primaryColor = target.primaryColor;
            secondaryColor = target.secondaryColor;
            accentColor = target.accentColor;
            isLightBackdrop = target.isLightBackdrop;
            headerHeightStyle = target.headerHeightStyle;
            headerAlignment = target.headerAlignment;
            avatarShape = target.avatarShape;
            actionButtonStyle = target.actionButtonStyle;
            actionButtonHeight = target.actionButtonHeight;
            actionButtonRadiusDp = clampActionRadiusDp(target.actionButtonRadiusDp);
            actionOrder = sanitizeOrderedList(target.actionOrder, DEFAULT_ACTION_ORDER);
            enabledActions = sanitizeKnownSet(target.enabledActions, DEFAULT_ACTION_ORDER);
            blockOrder = sanitizeOrderedList(target.blockOrder, DEFAULT_BLOCK_ORDER);
            infoRowOrder = sanitizeOrderedList(target.infoRowOrder, DEFAULT_INFO_ROW_ORDER);
            hiddenInfoRows = sanitizeKnownSet(target.hiddenInfoRows, DEFAULT_INFO_ROW_ORDER);
            separateInfoCards = target.separateInfoCards;
            hideGiftsOrbit = target.hideGiftsOrbit;
            hideEmojiPattern = target.hideEmojiPattern;
            hideRatingBadge = target.hideRatingBadge;
            hideMusicPill = target.hideMusicPill;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
            return true;
        }
    }

    public static boolean deleteSavedPreset(@Nullable String presetId) {
        if (TextUtils.isEmpty(presetId)) {
            return false;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
            List<SavedProfilePreset> updated = new ArrayList<>(savedPresets.size());
            boolean removed = false;
            for (SavedProfilePreset p : savedPresets) {
                if (p.id.equals(presetId)) {
                    removed = true;
                } else {
                    updated.add(p);
                }
            }
            if (!removed) {
                return false;
            }
            savedPresets = updated;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
            return true;
        }
    }

    private static void resetV2FieldsLocked() {
        backdropCoverage = BackdropCoverage.HEADER_ONLY;
        bodyBlurRadius = DEFAULT_BODY_BLUR_RADIUS;
        bodyDimAlpha = DEFAULT_BODY_DIM_ALPHA;
        cardOpacityPercent = DEFAULT_CARD_OPACITY;
        cardCornerRadiusDp = DEFAULT_CARD_CORNER_RADIUS_DP;
        cardGlassTone = CardGlassTone.AUTO;
        headerHeightStyle = HeaderHeightStyle.STANDARD;
        headerAlignment = HeaderAlignment.CENTER;
        avatarShape = AvatarShape.CIRCLE;
        actionButtonStyle = ActionButtonStyle.ICON_AND_TEXT;
        actionButtonHeight = ActionButtonHeight.NORMAL;
        actionButtonRadiusDp = DEFAULT_ACTION_RADIUS_DP;
        actionOrder = new ArrayList<>(DEFAULT_ACTION_ORDER);
        enabledActions = new LinkedHashSet<>(DEFAULT_ENABLED_ACTIONS);
        blockOrder = new ArrayList<>(DEFAULT_BLOCK_ORDER);
        infoRowOrder = new ArrayList<>(DEFAULT_INFO_ROW_ORDER);
        hiddenInfoRows = new LinkedHashSet<>();
        separateInfoCards = false;
        hideGiftsOrbit = false;
        hideEmojiPattern = false;
        hideRatingBadge = false;
        hideMusicPill = false;
        savedPresets = new ArrayList<>();
    }

    @NonNull
    public static List<String> sanitizeOrderedList(@Nullable List<String> input, @NonNull List<String> defaults) {
        List<String> result = new ArrayList<>(defaults.size());
        if (input != null) {
            for (String item : input) {
                if (item != null && defaults.contains(item) && !result.contains(item)) {
                    result.add(item);
                }
            }
        }
        for (String def : defaults) {
            if (!result.contains(def)) {
                result.add(def);
            }
        }
        return result;
    }

    @NonNull
    private static LinkedHashSet<String> sanitizeKnownSet(@Nullable Set<String> input, @NonNull List<String> known) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (input != null) {
            for (String item : input) {
                if (item != null && known.contains(item)) {
                    result.add(item);
                }
            }
        }
        return result;
    }

    @NonNull
    private static String encodeStringCollection(@NonNull Iterable<String> values) {
        StringBuilder sb = new StringBuilder();
        for (String v : values) {
            if (v == null || v.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(v);
        }
        return sb.toString();
    }

    @NonNull
    private static List<String> decodeStringList(@Nullable String encoded) {
        List<String> out = new ArrayList<>();
        if (encoded == null || encoded.isEmpty()) {
            return out;
        }
        for (String part : encoded.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    @NonNull
    private static String encodeSavedPresets(@NonNull List<SavedProfilePreset> presets) {
        JSONArray arr = new JSONArray();
        for (SavedProfilePreset p : presets) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("enabled", p.enabled);
                o.put("mode", p.backdropMode.storageKey);
                o.put("coverage", p.coverage.storageKey);
                o.put("blur", p.blurRadius);
                o.put("dim", p.dimAlpha);
                o.put("bodyBlur", p.bodyBlurRadius);
                o.put("bodyDim", p.bodyDimAlpha);
                o.put("glass", p.liquidGlassStrength);
                o.put("cardOpacity", p.cardOpacityPercent);
                o.put("cardRadius", p.cardCornerRadiusDp);
                o.put("cardTone", p.cardGlassTone.storageKey);
                o.put("adaptive", p.adaptiveButtonsEnabled);
                o.put("c1", p.primaryColor);
                o.put("c2", p.secondaryColor);
                o.put("accent", p.accentColor);
                o.put("light", p.isLightBackdrop);
                o.put("headerH", p.headerHeightStyle.storageKey);
                o.put("align", p.headerAlignment.storageKey);
                o.put("avatarShape", p.avatarShape.storageKey);
                o.put("actStyle", p.actionButtonStyle.storageKey);
                o.put("actHeight", p.actionButtonHeight.storageKey);
                o.put("actRadius", p.actionButtonRadiusDp);
                o.put("actOrder", encodeStringCollection(p.actionOrder));
                o.put("actEnabled", encodeStringCollection(p.enabledActions));
                o.put("blockOrder", encodeStringCollection(p.blockOrder));
                o.put("infoOrder", encodeStringCollection(p.infoRowOrder));
                o.put("infoHidden", encodeStringCollection(p.hiddenInfoRows));
                o.put("sepInfo", p.separateInfoCards);
                o.put("hideGifts", p.hideGiftsOrbit);
                o.put("hideEmoji", p.hideEmojiPattern);
                o.put("hideRating", p.hideRatingBadge);
                o.put("hideMusic", p.hideMusicPill);
                arr.put(o);
            } catch (Throwable ignored) {
            }
        }
        return arr.toString();
    }

    @NonNull
    private static List<SavedProfilePreset> decodeSavedPresets(@Nullable String raw) {
        List<SavedProfilePreset> result = new ArrayList<>();
        if (TextUtils.isEmpty(raw)) {
            return result;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            int limit = Math.min(arr.length(), MAX_SAVED_PRESETS);
            for (int i = 0; i < limit; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                String id = o.optString("id", "");
                if (id.isEmpty()) {
                    continue;
                }
                String name = o.optString("name", "Preset");
                BackdropMode mode = BackdropMode.fromKey(o.optString("mode", BackdropMode.NONE.storageKey));
                result.add(new SavedProfilePreset(
                        id,
                        name,
                        o.optBoolean("enabled", true),
                        mode,
                        BackdropCoverage.fromKey(o.optString("coverage", BackdropCoverage.HEADER_ONLY.storageKey)),
                        clampBlurRadius(o.optInt("blur", DEFAULT_BLUR_RADIUS)),
                        clampDimAlpha(o.optInt("dim", DEFAULT_DIM_ALPHA)),
                        clampBlurRadius(o.optInt("bodyBlur", DEFAULT_BODY_BLUR_RADIUS)),
                        clampBodyDimAlpha(o.optInt("bodyDim", DEFAULT_BODY_DIM_ALPHA)),
                        clampLiquidGlassStrength(o.optInt("glass", DEFAULT_LIQUID_GLASS_STRENGTH)),
                        clampCardOpacity(o.optInt("cardOpacity", DEFAULT_CARD_OPACITY)),
                        clampCardCornerRadiusDp(o.optInt("cardRadius", DEFAULT_CARD_CORNER_RADIUS_DP)),
                        CardGlassTone.fromKey(o.optString("cardTone", CardGlassTone.AUTO.storageKey)),
                        o.optBoolean("adaptive", DEFAULT_ADAPTIVE_BUTTONS),
                        o.optInt("c1", mode.defaultPrimary),
                        o.optInt("c2", mode.defaultSecondary),
                        o.optInt("accent", mode.defaultAccent),
                        o.optBoolean("light", mode.defaultLight),
                        HeaderHeightStyle.fromKey(o.optString("headerH", HeaderHeightStyle.STANDARD.storageKey)),
                        HeaderAlignment.fromKey(o.optString("align", HeaderAlignment.CENTER.storageKey)),
                        AvatarShape.fromKey(o.optString("avatarShape", AvatarShape.CIRCLE.storageKey)),
                        ActionButtonStyle.fromKey(o.optString("actStyle", ActionButtonStyle.ICON_AND_TEXT.storageKey)),
                        ActionButtonHeight.fromKey(o.optString("actHeight", ActionButtonHeight.NORMAL.storageKey)),
                        clampActionRadiusDp(o.optInt("actRadius", DEFAULT_ACTION_RADIUS_DP)),
                        sanitizeOrderedList(decodeStringList(o.optString("actOrder", "")), DEFAULT_ACTION_ORDER),
                        o.has("actEnabled")
                                ? sanitizeKnownSet(new LinkedHashSet<>(decodeStringList(o.optString("actEnabled", ""))), DEFAULT_ACTION_ORDER)
                                : new LinkedHashSet<>(DEFAULT_ENABLED_ACTIONS),
                        sanitizeOrderedList(decodeStringList(o.optString("blockOrder", "")), DEFAULT_BLOCK_ORDER),
                        sanitizeOrderedList(decodeStringList(o.optString("infoOrder", "")), DEFAULT_INFO_ROW_ORDER),
                        sanitizeKnownSet(new LinkedHashSet<>(decodeStringList(o.optString("infoHidden", ""))), DEFAULT_INFO_ROW_ORDER),
                        o.optBoolean("sepInfo", false),
                        o.optBoolean("hideGifts", false),
                        o.optBoolean("hideEmoji", false),
                        o.optBoolean("hideRating", false),
                        o.optBoolean("hideMusic", false)
                ));
            }
        } catch (Throwable e) {
            FileLog.e("NexusProfileConfig decodeSavedPresets failed", e);
        }
        return result;
    }

    private static void scheduleBackdropFileDelete() {
        final File file = getCustomBackdropFile();
        final File source = getCustomBackdropSourceFile();
        Runnable task = () -> {
            try {
                if (file.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (source.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    source.delete();
                }
            } catch (Throwable ignored) {
            }
        };
        if (Utilities.globalQueue != null) {
            Utilities.globalQueue.postRunnable(task);
        } else {
            task.run();
        }
    }

    public static int clampBlurRadius(int radius) {
        return Math.max(MIN_BLUR_RADIUS, Math.min(MAX_BLUR_RADIUS, radius));
    }

    public static int clampDimAlpha(int percent) {
        return Math.max(MIN_DIM_ALPHA, Math.min(MAX_DIM_ALPHA, percent));
    }

    public static int clampLiquidGlassStrength(int strength) {
        return Math.max(MIN_LIQUID_GLASS_STRENGTH, Math.min(MAX_LIQUID_GLASS_STRENGTH, strength));
    }

    public static int clampBodyDimAlpha(int percent) {
        return Math.max(MIN_BODY_DIM_ALPHA, Math.min(MAX_BODY_DIM_ALPHA, percent));
    }

    public static int clampCardOpacity(int percent) {
        return Math.max(MIN_CARD_OPACITY, Math.min(MAX_CARD_OPACITY, percent));
    }

    public static int clampCardCornerRadiusDp(int radiusDp) {
        return Math.max(MIN_CARD_CORNER_RADIUS_DP, Math.min(MAX_CARD_CORNER_RADIUS_DP, radiusDp));
    }

    public static int clampActionRadiusDp(int radiusDp) {
        return Math.max(MIN_ACTION_RADIUS_DP, Math.min(MAX_ACTION_RADIUS_DP, radiusDp));
    }

    public static void resetCacheForTesting() {
        synchronized (LOCK) {
            loaded = false;
            loadedContext = null;
            loadedAccount = -1;
            hasCustomFileCached = false;
            hasCustomImagePalette = false;
            customPrimaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
            customSecondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
            customAccentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
            customIsLightBackdrop = false;
            customBackdropEnabled = DEFAULT_ENABLED;
            backdropMode = BackdropMode.NONE;
            blurRadius = DEFAULT_BLUR_RADIUS;
            dimAlpha = DEFAULT_DIM_ALPHA;
            liquidGlassStrength = DEFAULT_LIQUID_GLASS_STRENGTH;
            adaptiveButtonsEnabled = DEFAULT_ADAPTIVE_BUTTONS;
            primaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
            secondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
            accentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
            isLightBackdrop = false;
            resetV2FieldsLocked();
            IMAGE_VERSION.incrementAndGet();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    private static void applyPresetPaletteLocked(@NonNull BackdropMode preset) {
        primaryColor = preset.defaultPrimary;
        secondaryColor = preset.defaultSecondary;
        accentColor = preset.defaultAccent;
        isLightBackdrop = preset.defaultLight;
    }

    private static void applyCustomImagePaletteLocked() {
        if (hasCustomImagePalette) {
            primaryColor = customPrimaryColor;
            secondaryColor = customSecondaryColor;
            accentColor = customAccentColor;
            isLightBackdrop = customIsLightBackdrop;
        } else {
            primaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
            secondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
            accentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
            isLightBackdrop = false;
        }
    }

    private static void persistAllLocked() {
        SharedPreferences prefs = getPreferences();
        if (prefs == null) {
            return;
        }
        prefs.edit()
                .putBoolean(KEY_ENABLED, customBackdropEnabled)
                .putString(KEY_MODE, backdropMode.storageKey)
                .putInt(KEY_BLUR_RADIUS, blurRadius)
                .putInt(KEY_DIM_ALPHA, dimAlpha)
                .putInt(KEY_LIQUID_GLASS_STRENGTH, liquidGlassStrength)
                .putBoolean(KEY_ADAPTIVE_BUTTONS, adaptiveButtonsEnabled)
                .putInt(KEY_PALETTE_PRIMARY, primaryColor)
                .putInt(KEY_PALETTE_SECONDARY, secondaryColor)
                .putInt(KEY_PALETTE_ACCENT, accentColor)
                .putBoolean(KEY_PALETTE_LIGHT, isLightBackdrop)
                .putBoolean(KEY_HAS_CUSTOM_PALETTE, hasCustomImagePalette)
                .putInt(KEY_CUSTOM_PRIMARY, customPrimaryColor)
                .putInt(KEY_CUSTOM_SECONDARY, customSecondaryColor)
                .putInt(KEY_CUSTOM_ACCENT, customAccentColor)
                .putBoolean(KEY_CUSTOM_LIGHT, customIsLightBackdrop)
                .putString(KEY_BACKDROP_COVERAGE, backdropCoverage.storageKey)
                .putInt(KEY_BODY_BLUR_RADIUS, bodyBlurRadius)
                .putInt(KEY_BODY_DIM_ALPHA, bodyDimAlpha)
                .putInt(KEY_CARD_OPACITY, cardOpacityPercent)
                .putInt(KEY_CARD_CORNER_RADIUS, cardCornerRadiusDp)
                .putString(KEY_CARD_GLASS_TONE, cardGlassTone.storageKey)
                .putString(KEY_HEADER_HEIGHT_STYLE, headerHeightStyle.storageKey)
                .putString(KEY_HEADER_ALIGNMENT, headerAlignment.storageKey)
                .putString(KEY_AVATAR_SHAPE, avatarShape.storageKey)
                .putString(KEY_ACTION_STYLE, actionButtonStyle.storageKey)
                .putString(KEY_ACTION_HEIGHT, actionButtonHeight.storageKey)
                .putInt(KEY_ACTION_RADIUS, actionButtonRadiusDp)
                .putString(KEY_ACTION_ORDER, encodeStringCollection(actionOrder))
                .putString(KEY_ENABLED_ACTIONS, encodeStringCollection(enabledActions))
                .putString(KEY_BLOCK_ORDER, encodeStringCollection(blockOrder))
                .putString(KEY_INFO_ROW_ORDER, encodeStringCollection(infoRowOrder))
                .putString(KEY_HIDDEN_INFO_ROWS, encodeStringCollection(hiddenInfoRows))
                .putBoolean(KEY_SEPARATE_INFO_CARDS, separateInfoCards)
                .putBoolean(KEY_HIDE_GIFTS_ORBIT, hideGiftsOrbit)
                .putBoolean(KEY_HIDE_EMOJI_PATTERN, hideEmojiPattern)
                .putBoolean(KEY_HIDE_RATING_BADGE, hideRatingBadge)
                .putBoolean(KEY_HIDE_MUSIC_PILL, hideMusicPill)
                .putString(KEY_SAVED_PRESETS, encodeSavedPresets(savedPresets))
                .apply();
    }

    private static void ensureLoaded() {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return;
        }
        int account = getActiveAccount();
        if (loaded && context == loadedContext && loadedAccount == account) {
            return;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
        }
    }

    private static void ensureLoadedLocked() {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return;
        }
        int account = getActiveAccount();
        if (loaded && context == loadedContext && loadedAccount == account) {
            return;
        }
        final boolean accountChanged = loadedAccount != -1 && loadedAccount != account;
        SharedPreferences prefs = getPreferences();
        if (prefs == null) {
            return;
        }
        customBackdropEnabled = DEFAULT_ENABLED;
        backdropMode = BackdropMode.NONE;
        blurRadius = DEFAULT_BLUR_RADIUS;
        dimAlpha = DEFAULT_DIM_ALPHA;
        liquidGlassStrength = DEFAULT_LIQUID_GLASS_STRENGTH;
        adaptiveButtonsEnabled = DEFAULT_ADAPTIVE_BUTTONS;
        primaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
        secondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
        accentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
        isLightBackdrop = false;
        hasCustomImagePalette = false;
        customPrimaryColor = NexusPaletteExtractor.DEFAULT_PRIMARY;
        customSecondaryColor = NexusPaletteExtractor.DEFAULT_SECONDARY;
        customAccentColor = NexusPaletteExtractor.DEFAULT_ACCENT;
        customIsLightBackdrop = false;
        resetV2FieldsLocked();
        hasCustomFileCached = checkCustomBackdropFileOnDisk();
        try {
            customBackdropEnabled = prefs.getBoolean(KEY_ENABLED, DEFAULT_ENABLED);
            backdropMode = BackdropMode.fromKey(prefs.getString(KEY_MODE, BackdropMode.NONE.storageKey));
            blurRadius = clampBlurRadius(prefs.getInt(KEY_BLUR_RADIUS, DEFAULT_BLUR_RADIUS));
            dimAlpha = clampDimAlpha(prefs.getInt(KEY_DIM_ALPHA, DEFAULT_DIM_ALPHA));
            liquidGlassStrength = clampLiquidGlassStrength(prefs.getInt(KEY_LIQUID_GLASS_STRENGTH, DEFAULT_LIQUID_GLASS_STRENGTH));
            adaptiveButtonsEnabled = prefs.getBoolean(KEY_ADAPTIVE_BUTTONS, DEFAULT_ADAPTIVE_BUTTONS);
            primaryColor = prefs.getInt(KEY_PALETTE_PRIMARY, backdropMode.defaultPrimary);
            secondaryColor = prefs.getInt(KEY_PALETTE_SECONDARY, backdropMode.defaultSecondary);
            accentColor = prefs.getInt(KEY_PALETTE_ACCENT, backdropMode.defaultAccent);
            isLightBackdrop = prefs.getBoolean(KEY_PALETTE_LIGHT, backdropMode.defaultLight);
            hasCustomImagePalette = prefs.getBoolean(KEY_HAS_CUSTOM_PALETTE, false);
            customPrimaryColor = prefs.getInt(KEY_CUSTOM_PRIMARY, NexusPaletteExtractor.DEFAULT_PRIMARY);
            customSecondaryColor = prefs.getInt(KEY_CUSTOM_SECONDARY, NexusPaletteExtractor.DEFAULT_SECONDARY);
            customAccentColor = prefs.getInt(KEY_CUSTOM_ACCENT, NexusPaletteExtractor.DEFAULT_ACCENT);
            customIsLightBackdrop = prefs.getBoolean(KEY_CUSTOM_LIGHT, false);
            backdropCoverage = BackdropCoverage.fromKey(prefs.getString(KEY_BACKDROP_COVERAGE, BackdropCoverage.HEADER_ONLY.storageKey));
            bodyBlurRadius = clampBlurRadius(prefs.getInt(KEY_BODY_BLUR_RADIUS, DEFAULT_BODY_BLUR_RADIUS));
            bodyDimAlpha = clampBodyDimAlpha(prefs.getInt(KEY_BODY_DIM_ALPHA, DEFAULT_BODY_DIM_ALPHA));
            cardOpacityPercent = clampCardOpacity(prefs.getInt(KEY_CARD_OPACITY, DEFAULT_CARD_OPACITY));
            cardCornerRadiusDp = clampCardCornerRadiusDp(prefs.getInt(KEY_CARD_CORNER_RADIUS, DEFAULT_CARD_CORNER_RADIUS_DP));
            cardGlassTone = CardGlassTone.fromKey(prefs.getString(KEY_CARD_GLASS_TONE, CardGlassTone.AUTO.storageKey));
            headerHeightStyle = HeaderHeightStyle.fromKey(prefs.getString(KEY_HEADER_HEIGHT_STYLE, HeaderHeightStyle.STANDARD.storageKey));
            headerAlignment = HeaderAlignment.fromKey(prefs.getString(KEY_HEADER_ALIGNMENT, HeaderAlignment.CENTER.storageKey));
            avatarShape = AvatarShape.fromKey(prefs.getString(KEY_AVATAR_SHAPE, AvatarShape.CIRCLE.storageKey));
            actionButtonStyle = ActionButtonStyle.fromKey(prefs.getString(KEY_ACTION_STYLE, ActionButtonStyle.ICON_AND_TEXT.storageKey));
            actionButtonHeight = ActionButtonHeight.fromKey(prefs.getString(KEY_ACTION_HEIGHT, ActionButtonHeight.NORMAL.storageKey));
            actionButtonRadiusDp = clampActionRadiusDp(prefs.getInt(KEY_ACTION_RADIUS, DEFAULT_ACTION_RADIUS_DP));
            actionOrder = sanitizeOrderedList(decodeStringList(prefs.getString(KEY_ACTION_ORDER, "")), DEFAULT_ACTION_ORDER);
            if (prefs.contains(KEY_ENABLED_ACTIONS)) {
                enabledActions = sanitizeKnownSet(
                        new LinkedHashSet<>(decodeStringList(prefs.getString(KEY_ENABLED_ACTIONS, ""))),
                        DEFAULT_ACTION_ORDER);
            } else {
                enabledActions = new LinkedHashSet<>(DEFAULT_ENABLED_ACTIONS);
            }
            blockOrder = sanitizeOrderedList(decodeStringList(prefs.getString(KEY_BLOCK_ORDER, "")), DEFAULT_BLOCK_ORDER);
            infoRowOrder = sanitizeOrderedList(decodeStringList(prefs.getString(KEY_INFO_ROW_ORDER, "")), DEFAULT_INFO_ROW_ORDER);
            hiddenInfoRows = sanitizeKnownSet(
                    new LinkedHashSet<>(decodeStringList(prefs.getString(KEY_HIDDEN_INFO_ROWS, ""))),
                    DEFAULT_INFO_ROW_ORDER);
            separateInfoCards = prefs.getBoolean(KEY_SEPARATE_INFO_CARDS, false);
            hideGiftsOrbit = prefs.getBoolean(KEY_HIDE_GIFTS_ORBIT, false);
            hideEmojiPattern = prefs.getBoolean(KEY_HIDE_EMOJI_PATTERN, false);
            hideRatingBadge = prefs.getBoolean(KEY_HIDE_RATING_BADGE, false);
            hideMusicPill = prefs.getBoolean(KEY_HIDE_MUSIC_PILL, false);
            savedPresets = decodeSavedPresets(prefs.getString(KEY_SAVED_PRESETS, ""));
        } catch (Throwable e) {
            FileLog.e("NexusProfileConfig load failed", e);
        }
        loadedContext = context;
        loadedAccount = account;
        loaded = true;
        if (accountChanged) {
            IMAGE_VERSION.incrementAndGet();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @Nullable
    private static SharedPreferences getPreferences() {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return null;
        }
        try {
            return context.getSharedPreferences(getPrefsNameForAccount(getActiveAccount()), Context.MODE_PRIVATE);
        } catch (Throwable e) {
            FileLog.e("NexusProfileConfig getSharedPreferences failed", e);
            return null;
        }
    }

    @Nullable
    private static Bitmap decodeSampledBitmapFromFile(@NonNull String path, int maxDim) {
        try {
            File file = new File(path);
            if (!file.exists() || file.length() <= 0 || !file.canRead()) {
                return null;
            }
            int orientation = ExifInterface.ORIENTATION_NORMAL;
            try {
                ExifInterface exif = new ExifInterface(path);
                orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            } catch (Throwable ignored) {
            }

            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                hasCustomFileCached = false;
                return null;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded = BitmapFactory.decodeFile(path, opts);
            if (decoded == null) {
                return null;
            }
            return transformDecodedBitmap(decoded, orientation, maxDim);
        } catch (Throwable e) {
            FileLog.e("NexusProfileConfig decodeSampledBitmapFromFile failed", e);
            return null;
        }
    }

    @Nullable
    private static Bitmap decodeSampledBitmap(@NonNull Context context, @NonNull Uri uri, int maxDim) {
        try {
            int orientation = ExifInterface.ORIENTATION_NORMAL;
            try (InputStream exifIn = context.getContentResolver().openInputStream(uri)) {
                if (exifIn != null) {
                    ExifInterface exif = new ExifInterface(exifIn);
                    orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                }
            } catch (Throwable ignored) {
            }

            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = context.getContentResolver().openInputStream(uri)) {
                if (is == null) {
                    return null;
                }
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                hasCustomFileCached = false;
                return null;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded;
            try (InputStream is = context.getContentResolver().openInputStream(uri)) {
                if (is == null) {
                    return null;
                }
                decoded = BitmapFactory.decodeStream(is, null, opts);
            }
            if (decoded == null) {
                return null;
            }
            return transformDecodedBitmap(decoded, orientation, maxDim);
        } catch (Throwable e) {
            FileLog.e("NexusProfileConfig decodeSampledBitmap failed", e);
            return null;
        }
    }

    @NonNull
    private static Bitmap transformDecodedBitmap(@NonNull Bitmap decoded, int orientation, int maxDim) {
        Matrix matrix = new Matrix();
        boolean hasTransform = applyExifOrientation(matrix, orientation);
        int longest = Math.max(decoded.getWidth(), decoded.getHeight());
        if (longest > maxDim) {
            float scale = (float) maxDim / longest;
            matrix.postScale(scale, scale);
            hasTransform = true;
        }
        if (!hasTransform) {
            return decoded;
        }
        Bitmap transformed = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true);
        if (transformed != decoded && !decoded.isRecycled()) {
            decoded.recycle();
        }
        return transformed;
    }

    private static boolean applyExifOrientation(@NonNull Matrix matrix, int orientation) {
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.postScale(-1f, 1f);
                return true;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.postRotate(180f);
                return true;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.postScale(1f, -1f);
                return true;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.postRotate(90f);
                matrix.postScale(-1f, 1f);
                return true;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.postRotate(90f);
                return true;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.postRotate(270f);
                matrix.postScale(-1f, 1f);
                return true;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.postRotate(270f);
                return true;
            case ExifInterface.ORIENTATION_NORMAL:
            case ExifInterface.ORIENTATION_UNDEFINED:
            default:
                return false;
        }
    }

    private static int computeInSampleSize(int width, int height, int maxDim) {
        int inSampleSize = 1;
        int longest = Math.max(width, height);
        while (longest / (inSampleSize * 2) >= maxDim) {
            inSampleSize *= 2;
        }
        return inSampleSize;
    }
}
