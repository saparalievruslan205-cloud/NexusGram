package tw.nekomimi.nekogram.nexus.settings;

import org.telegram.messenger.R;

/**
 * Top-level categories displayed in the compact {@link NexusSettingsActivity} hub.
 * Appearance is listed first so customization studios are always one tap away.
 */
public enum NexusSettingsCategory {
    APPEARANCE(
            "appearance",
            R.string.NexusSectionAppearance,
            R.string.NexusCategoryAppearanceSummary,
            R.drawable.settings_chat,
            R.drawable.msg_theme,
            0xFF9C5CFF,
            0xFF6A5BFF
    ),
    MEDIA_QUALITY(
            "media",
            R.string.NexusSectionMediaQuality,
            R.string.NexusCategoryMediaQualitySummary,
            R.drawable.settings_data,
            R.drawable.msg_media,
            0xFF39A7FF,
            0xFF1D74F5
    ),
    CAMERA_SAFETY(
            "safety",
            R.string.NexusSectionCameraSafety,
            R.string.NexusCategoryCameraSafetySummary,
            R.drawable.settings_privacy,
            R.drawable.msg_secret,
            0xFF32C572,
            0xFF1F9D55
    ),
    PRIVACY_NOTIFICATIONS(
            "privacy",
            R.string.NexusSectionPrivacyNotifications,
            R.string.NexusCategoryPrivacyNotificationsSummary,
            R.drawable.settings_sounds,
            R.drawable.msg_notifications,
            0xFFFF6B5B,
            0xFFE84242
    ),
    DICTATION_AI(
            "dictation",
            R.string.NexusSectionDictationAi,
            R.string.NexusCategoryDictationAiSummary,
            R.drawable.settings_language,
            R.drawable.msg_fave,
            0xFF2CC5D8,
            0xFF208CE0
    );

    public final String key;
    public final int titleRes;
    public final int summaryRes;
    public final int iconRes;
    public final int searchIconRes;
    public final int colorTop;
    public final int colorBottom;

    NexusSettingsCategory(
            String key,
            int titleRes,
            int summaryRes,
            int iconRes,
            int searchIconRes,
            int colorTop,
            int colorBottom
    ) {
        this.key = key;
        this.titleRes = titleRes;
        this.summaryRes = summaryRes;
        this.iconRes = iconRes;
        this.searchIconRes = searchIconRes;
        this.colorTop = colorTop;
        this.colorBottom = colorBottom;
    }
}
