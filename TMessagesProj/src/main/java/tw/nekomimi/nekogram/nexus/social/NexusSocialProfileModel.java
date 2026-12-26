package tw.nekomimi.nekogram.nexus.social;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.util.List;

import tw.nekomimi.nekogram.nexus.avatarframe.NexusAvatarFrameStyle;
import tw.nekomimi.nekogram.nexus.profile.NexusPaletteExtractor;
import tw.nekomimi.nekogram.nexus.profile.NexusProfileConfig;

/**
 * Immutable DTOs and JSON mappers for Nexus Social Profile Sync.
 * {@link ProfileVisualSnapshot} unifies own-profile and remote-profile visual rendering inside {@code ProfileActivity}.
 */
public final class NexusSocialProfileModel {

    private NexusSocialProfileModel() {
    }

    public static final class ProfileVisualSnapshot {
        public final boolean isRemote;
        public final boolean enabled;
        @NonNull public final NexusProfileConfig.BackdropMode mode;
        @NonNull public final NexusProfileConfig.BackdropCoverage coverage;
        public final int blurRadius;
        public final int dimAlpha;
        public final int bodyBlurRadius;
        public final int bodyDimAlpha;
        public final int liquidGlassStrength;
        public final int cardOpacityPercent;
        public final int cardCornerRadiusDp;
        @NonNull public final NexusProfileConfig.CardGlassTone cardGlassTone;
        public final boolean adaptiveButtonsEnabled;
        @ColorInt public final int primaryColor;
        @ColorInt public final int secondaryColor;
        @ColorInt public final int accentColor;
        public final boolean isLightBackdrop;
        @NonNull public final NexusProfileConfig.AvatarShape avatarShape;
        @NonNull public final NexusProfileConfig.ActionButtonStyle actionButtonStyle;
        public final int actionButtonRadiusDp;
        public final long configVersion;
        public final long imageVersion;
        @Nullable public final File remoteBackdropFile;

        public ProfileVisualSnapshot(
                boolean isRemote,
                boolean enabled,
                @NonNull NexusProfileConfig.BackdropMode mode,
                @NonNull NexusProfileConfig.BackdropCoverage coverage,
                int blurRadius,
                int dimAlpha,
                int bodyBlurRadius,
                int bodyDimAlpha,
                int liquidGlassStrength,
                int cardOpacityPercent,
                int cardCornerRadiusDp,
                @NonNull NexusProfileConfig.CardGlassTone cardGlassTone,
                boolean adaptiveButtonsEnabled,
                @ColorInt int primaryColor,
                @ColorInt int secondaryColor,
                @ColorInt int accentColor,
                boolean isLightBackdrop,
                @NonNull NexusProfileConfig.AvatarShape avatarShape,
                @NonNull NexusProfileConfig.ActionButtonStyle actionButtonStyle,
                int actionButtonRadiusDp,
                long configVersion,
                long imageVersion,
                @Nullable File remoteBackdropFile) {
            this.isRemote = isRemote;
            this.enabled = enabled;
            this.mode = mode;
            this.coverage = coverage;
            this.blurRadius = NexusProfileConfig.clampBlurRadius(blurRadius);
            this.dimAlpha = NexusProfileConfig.clampDimAlpha(dimAlpha);
            this.bodyBlurRadius = NexusProfileConfig.clampBlurRadius(bodyBlurRadius);
            this.bodyDimAlpha = NexusProfileConfig.clampBodyDimAlpha(bodyDimAlpha);
            this.liquidGlassStrength = NexusProfileConfig.clampLiquidGlassStrength(liquidGlassStrength);
            this.cardOpacityPercent = NexusProfileConfig.clampCardOpacity(cardOpacityPercent);
            this.cardCornerRadiusDp = NexusProfileConfig.clampCardCornerRadiusDp(cardCornerRadiusDp);
            this.cardGlassTone = cardGlassTone;
            this.adaptiveButtonsEnabled = adaptiveButtonsEnabled;
            this.primaryColor = primaryColor;
            this.secondaryColor = secondaryColor;
            this.accentColor = accentColor;
            this.isLightBackdrop = isLightBackdrop;
            this.avatarShape = avatarShape;
            this.actionButtonStyle = (isRemote && actionButtonStyle == NexusProfileConfig.ActionButtonStyle.HIDDEN)
                    ? NexusProfileConfig.ActionButtonStyle.ICON_AND_TEXT
                    : actionButtonStyle;
            this.actionButtonRadiusDp = Math.max(
                    NexusProfileConfig.MIN_ACTION_RADIUS_DP,
                    Math.min(NexusProfileConfig.MAX_ACTION_RADIUS_DP, actionButtonRadiusDp));
            this.configVersion = configVersion;
            this.imageVersion = imageVersion;
            this.remoteBackdropFile = remoteBackdropFile;
        }

        public boolean isActive() {
            if (!enabled || mode == NexusProfileConfig.BackdropMode.NONE) {
                return false;
            }
            if (mode == NexusProfileConfig.BackdropMode.CUSTOM_IMAGE) {
                if (isRemote) {
                    return remoteBackdropFile != null && remoteBackdropFile.isFile() && remoteBackdropFile.length() > 0;
                }
                return NexusProfileConfig.hasCustomBackdropFile();
            }
            return true;
        }

        public boolean isFullScreenActive() {
            return isActive() && coverage != NexusProfileConfig.BackdropCoverage.HEADER_ONLY;
        }

        @Nullable
        public Bitmap loadBackdropBitmap() {
            if (!isRemote) {
                return NexusProfileConfig.loadCustomBackdropBitmap();
            }
            if (remoteBackdropFile == null || !remoteBackdropFile.isFile() || remoteBackdropFile.length() <= 0) {
                return null;
            }
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(remoteBackdropFile.getAbsolutePath(), bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return null;
                }
                int sample = 1;
                int longest = Math.max(bounds.outWidth, bounds.outHeight);
                while (longest / (sample * 2) >= 1080) {
                    sample *= 2;
                }
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                return BitmapFactory.decodeFile(remoteBackdropFile.getAbsolutePath(), opts);
            } catch (Throwable e) {
                FileLog.e("NexusSocialProfileModel loadBackdropBitmap failed", e);
                return null;
            }
        }

        @NonNull
        public static ProfileVisualSnapshot fromOwnConfig() {
            return new ProfileVisualSnapshot(
                    false,
                    NexusProfileConfig.isCustomBackdropEnabled(),
                    NexusProfileConfig.getBackdropMode(),
                    NexusProfileConfig.getBackdropCoverage(),
                    NexusProfileConfig.getBlurRadius(),
                    NexusProfileConfig.getDimAlpha(),
                    NexusProfileConfig.getBodyBlurRadius(),
                    NexusProfileConfig.getBodyDimAlpha(),
                    NexusProfileConfig.getLiquidGlassStrength(),
                    NexusProfileConfig.getCardOpacityPercent(),
                    NexusProfileConfig.getCardCornerRadiusDp(),
                    NexusProfileConfig.getCardGlassTone(),
                    NexusProfileConfig.isAdaptiveButtonsEnabled(),
                    NexusProfileConfig.getPrimaryColor(),
                    NexusProfileConfig.getSecondaryColor(),
                    NexusProfileConfig.getAccentColor(),
                    NexusProfileConfig.isEffectiveLightBackdrop(),
                    NexusProfileConfig.getAvatarShape(),
                    NexusProfileConfig.getActionButtonStyle(),
                    NexusProfileConfig.getActionButtonRadiusDp(),
                    NexusProfileConfig.getConfigVersion(),
                    NexusProfileConfig.getImageVersion(),
                    null
            );
        }

        @NonNull
        public ProfileVisualSnapshot withRemoteBackdropFile(@Nullable File file, long newImageVersion) {
            return new ProfileVisualSnapshot(
                    true, enabled, mode, coverage, blurRadius, dimAlpha, bodyBlurRadius, bodyDimAlpha,
                    liquidGlassStrength, cardOpacityPercent, cardCornerRadiusDp, cardGlassTone,
                    adaptiveButtonsEnabled, primaryColor, secondaryColor, accentColor, isLightBackdrop,
                    avatarShape, actionButtonStyle, actionButtonRadiusDp, configVersion, newImageVersion, file
            );
        }
    }

    public static final class RemoteProfileData {
        public final long userId;
        public final boolean found;
        public final long updatedAt;
        public final long fetchedAtMs;
        @Nullable public final ProfileVisualSnapshot profileVisual;
        @Nullable public final String backdropHash;
        @Nullable public final NexusAvatarFrameStyle avatarFrameStyle;
        @Nullable public final String frameImageHash;
        @Nullable public final String doodleImageHash;
        public final boolean isFullProfileFetch;

        public RemoteProfileData(
                long userId,
                boolean found,
                long updatedAt,
                long fetchedAtMs,
                @Nullable ProfileVisualSnapshot profileVisual,
                @Nullable String backdropHash,
                @Nullable NexusAvatarFrameStyle avatarFrameStyle,
                @Nullable String frameImageHash,
                @Nullable String doodleImageHash,
                boolean isFullProfileFetch) {
            this.userId = userId;
            this.found = found;
            this.updatedAt = updatedAt;
            this.fetchedAtMs = fetchedAtMs;
            this.profileVisual = profileVisual;
            this.backdropHash = backdropHash;
            this.avatarFrameStyle = avatarFrameStyle;
            this.frameImageHash = frameImageHash;
            this.doodleImageHash = doodleImageHash;
            this.isFullProfileFetch = isFullProfileFetch;
        }
    }

    @NonNull
    public static JSONObject buildPutPayloadJson(
            @NonNull NexusSocialProfileConfig.VisibilityMode visibilityMode,
            @NonNull List<Long> allowIds,
            @NonNull List<Long> blockIds,
            boolean shareBackdrop,
            boolean shareAvatarFrame,
            @NonNull ProfileVisualSnapshot ownVisual,
            boolean avatarFrameEnabled,
            @NonNull NexusAvatarFrameStyle ownFrameStyle,
            @Nullable String backdropBase64,
            boolean clearBackdropAsset,
            @Nullable String frameImageBase64,
            boolean clearFrameImageAsset,
            @Nullable String doodleImageBase64,
            boolean clearDoodleImageAsset,
            @NonNull JSONObject expectedHashes) {
        JSONObject root = new JSONObject();
        try {
            JSONObject privacy = new JSONObject();
            privacy.put("mode", visibilityMode.key);
            JSONArray allowArr = new JSONArray();
            // Only the list that the chosen mode uses leaves the device.
            if (visibilityMode == NexusSocialProfileConfig.VisibilityMode.ONLY_ALLOWED) {
                for (Long id : allowIds) {
                    if (id != null && id > 0L) allowArr.put(String.valueOf(id));
                }
            }
            JSONArray blockArr = new JSONArray();
            if (visibilityMode == NexusSocialProfileConfig.VisibilityMode.EVERYBODY) {
                for (Long id : blockIds) {
                    if (id != null && id > 0L) blockArr.put(String.valueOf(id));
                }
            }
            privacy.put("allowIds", allowArr);
            privacy.put("blockIds", blockArr);
            privacy.put("shareBackdrop", shareBackdrop);
            privacy.put("shareAvatarFrame", shareAvatarFrame);
            root.put("privacy", privacy);

            JSONObject style = new JSONObject();
            boolean sendProfile = shareBackdrop && visibilityMode != NexusSocialProfileConfig.VisibilityMode.NOBODY && ownVisual.isActive();
            style.put("enabled", sendProfile);
            if (sendProfile) {
                style.put("mode", ownVisual.mode.storageKey);
                style.put("coverage", ownVisual.coverage.storageKey);
                style.put("blur", ownVisual.blurRadius);
                style.put("dim", ownVisual.dimAlpha);
                style.put("bodyBlur", ownVisual.bodyBlurRadius);
                style.put("bodyDim", ownVisual.bodyDimAlpha);
                style.put("glass", ownVisual.liquidGlassStrength);
                style.put("cardOpacity", ownVisual.cardOpacityPercent);
                style.put("cardRadius", ownVisual.cardCornerRadiusDp);
                style.put("cardTone", ownVisual.cardGlassTone.storageKey);
                style.put("adaptiveButtons", ownVisual.adaptiveButtonsEnabled);
                style.put("primary", ownVisual.primaryColor);
                style.put("secondary", ownVisual.secondaryColor);
                style.put("accent", ownVisual.accentColor);
                style.put("isLight", ownVisual.isLightBackdrop);
                style.put("avatarShape", ownVisual.avatarShape.storageKey);
                NexusProfileConfig.ActionButtonStyle safeActionStyle =
                        ownVisual.actionButtonStyle == NexusProfileConfig.ActionButtonStyle.HIDDEN
                                ? NexusProfileConfig.ActionButtonStyle.ICON_AND_TEXT
                                : ownVisual.actionButtonStyle;
                style.put("actionStyle", safeActionStyle.storageKey);
                style.put("actionRadius", ownVisual.actionButtonRadiusDp);
            } else {
                style.put("mode", NexusProfileConfig.BackdropMode.NONE.storageKey);
            }
            root.put("profileStyle", style);

            JSONObject frameObj = new JSONObject();
            boolean sendFrame = shareAvatarFrame && visibilityMode != NexusSocialProfileConfig.VisibilityMode.NOBODY
                    && avatarFrameEnabled && ownFrameStyle.hasVisibleContent();
            frameObj.put("enabled", sendFrame);
            if (sendFrame) {
                frameObj.put("style", ownFrameStyle.toJson(false));
            }
            root.put("avatarFrame", frameObj);
            root.put("expectedHashes", expectedHashes);

            if (backdropBase64 != null && !backdropBase64.isEmpty()) {
                JSONObject asset = new JSONObject();
                asset.put("dataBase64", backdropBase64);
                root.put("backdropAsset", asset);
            } else if (clearBackdropAsset) {
                root.put("clearBackdropAsset", true);
            }

            if (frameImageBase64 != null && !frameImageBase64.isEmpty()) {
                JSONObject asset = new JSONObject();
                asset.put("dataBase64", frameImageBase64);
                root.put("frameImageAsset", asset);
            } else if (clearFrameImageAsset) {
                root.put("clearFrameImageAsset", true);
            }

            if (doodleImageBase64 != null && !doodleImageBase64.isEmpty()) {
                JSONObject asset = new JSONObject();
                asset.put("dataBase64", doodleImageBase64);
                root.put("doodleImageAsset", asset);
            } else if (clearDoodleImageAsset) {
                root.put("clearDoodleImageAsset", true);
            }
        } catch (Throwable e) {
            FileLog.e("NexusSocialProfileModel buildPutPayloadJson failed", e);
        }
        return root;
    }

    @Nullable
    public static ProfileVisualSnapshot parseRemoteProfileStyle(
            @Nullable JSONObject styleObj,
            long updatedAt,
            @Nullable File backdropFile,
            @Nullable String backdropHash) {
        if (styleObj == null || !styleObj.optBoolean("enabled", false)) {
            return null;
        }
        NexusProfileConfig.BackdropMode mode = NexusProfileConfig.BackdropMode.fromKey(styleObj.optString("mode", "NONE"));
        if (mode == NexusProfileConfig.BackdropMode.NONE) {
            return null;
        }
        long imgVer = backdropHash != null ? backdropHash.hashCode() : updatedAt;
        return new ProfileVisualSnapshot(
                true,
                true,
                mode,
                NexusProfileConfig.BackdropCoverage.fromKey(styleObj.optString("coverage", "HEADER_ONLY")),
                styleObj.optInt("blur", NexusProfileConfig.DEFAULT_BLUR_RADIUS),
                styleObj.optInt("dim", NexusProfileConfig.DEFAULT_DIM_ALPHA),
                styleObj.optInt("bodyBlur", NexusProfileConfig.DEFAULT_BODY_BLUR_RADIUS),
                styleObj.optInt("bodyDim", NexusProfileConfig.DEFAULT_BODY_DIM_ALPHA),
                styleObj.optInt("glass", NexusProfileConfig.DEFAULT_LIQUID_GLASS_STRENGTH),
                styleObj.optInt("cardOpacity", NexusProfileConfig.DEFAULT_CARD_OPACITY),
                styleObj.optInt("cardRadius", NexusProfileConfig.DEFAULT_CARD_CORNER_RADIUS_DP),
                NexusProfileConfig.CardGlassTone.fromKey(styleObj.optString("cardTone", "AUTO")),
                styleObj.optBoolean("adaptiveButtons", true),
                styleObj.optInt("primary", NexusPaletteExtractor.DEFAULT_PRIMARY),
                styleObj.optInt("secondary", NexusPaletteExtractor.DEFAULT_SECONDARY),
                styleObj.optInt("accent", NexusPaletteExtractor.DEFAULT_ACCENT),
                styleObj.optBoolean("isLight", false),
                NexusProfileConfig.AvatarShape.fromKey(styleObj.optString("avatarShape", "CIRCLE")),
                NexusProfileConfig.ActionButtonStyle.fromKey(styleObj.optString("actionStyle", "ICON_AND_TEXT")),
                styleObj.optInt("actionRadius", NexusProfileConfig.DEFAULT_ACTION_RADIUS_DP),
                updatedAt,
                imgVer,
                backdropFile
        );
    }

    @Nullable
    public static NexusAvatarFrameStyle parseRemoteAvatarFrame(
            @Nullable JSONObject frameObj,
            @Nullable File frameImageFile,
            @Nullable File doodleImageFile) {
        if (frameObj == null || !frameObj.optBoolean("enabled", false)) {
            return null;
        }
        JSONObject styleJson = frameObj.optJSONObject("style");
        if (styleJson == null) {
            return null;
        }
        NexusAvatarFrameStyle base = NexusAvatarFrameStyle.fromJson(styleJson, false);
        NexusAvatarFrameStyle.Builder b = base.toBuilder();
        if (frameImageFile != null && frameImageFile.isFile() && frameImageFile.length() > 0) {
            b.setCustomFrameImagePath(frameImageFile.getAbsolutePath());
        }
        if (doodleImageFile != null && doodleImageFile.isFile() && doodleImageFile.length() > 0) {
            b.setCustomDoodlePath(doodleImageFile.getAbsolutePath());
        }
        NexusAvatarFrameStyle resolved = b.build();
        return resolved.hasVisibleContent() ? resolved : null;
    }

    @Nullable
    public static String optNullableString(@NonNull JSONObject obj, @NonNull String key) {
        if (!obj.has(key) || obj.isNull(key)) {
            return null;
        }
        String v = obj.optString(key, "");
        return v.isEmpty() ? null : v;
    }
}
