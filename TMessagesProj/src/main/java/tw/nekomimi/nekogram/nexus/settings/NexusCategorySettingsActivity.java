package tw.nekomimi.nekogram.nexus.settings;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsService;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.browser.Browser;
import org.telegram.messenger.video.VideoAds;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.PrivacyUsersActivity;
import org.telegram.ui.RoundVideoSettingsActivity;

import java.util.ArrayList;
import java.util.List;

import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.downloads.DownloadQueuePolicy;
import tw.nekomimi.nekogram.nexus.NexusVisualConfig;
import tw.nekomimi.nekogram.nexus.avatarframe.NexusAvatarFrameConfig;
import tw.nekomimi.nekogram.nexus.avatarframe.NexusAvatarFrameEditorActivity;
import tw.nekomimi.nekogram.nexus.avatarframe.NexusAvatarFrameStyle;
import tw.nekomimi.nekogram.nexus.bubbles.NexusBubbleConfig;
import tw.nekomimi.nekogram.nexus.bubbles.NexusBubbleEditorActivity;
import tw.nekomimi.nekogram.nexus.bubbles.NexusBubbleStyle;
import tw.nekomimi.nekogram.nexus.dictation.NexusDictationConfig;
import tw.nekomimi.nekogram.nexus.fonts.NexusFontEditorActivity;
import tw.nekomimi.nekogram.nexus.icons.NexusIconConfig;
import tw.nekomimi.nekogram.nexus.icons.NexusIconStudioActivity;
import tw.nekomimi.nekogram.nexus.profile.NexusProfileConfig;
import tw.nekomimi.nekogram.nexus.profile.NexusProfileEditorActivity;
import tw.nekomimi.nekogram.nexus.reactions.NexusQuickReactionsActivity;
import tw.nekomimi.nekogram.nexus.reactions.NexusQuickReactionsConfig;
import tw.nekomimi.nekogram.nexus.push.NexusPushConfig;
import tw.nekomimi.nekogram.nexus.push.NexusPushWatchdog;
import tw.nekomimi.nekogram.nexus.push.NexusRomOptimizationHelper;
import tw.nekomimi.nekogram.nexus.push.NexusWebPushManager;
import tw.nekomimi.nekogram.nexus.social.NexusSocialProfileConfig;
import tw.nekomimi.nekogram.nexus.social.NexusSocialProfileManager;
import tw.nekomimi.nekogram.playback.MediaPlaybackResumeStore;
import tw.nekomimi.nekogram.roundvideo.RoundVideoQualityConfig;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;

/**
 * Focused settings screen for a single {@link NexusSettingsCategory}.
 * Preserves every existing preference key and item slug from the original flat Nexus settings list.
 */
public class NexusCategorySettingsActivity extends BaseNekoSettingsActivity {

    private final NexusSettingsCategory category;

    // Appearance
    private final int inputSnowflakesRow = rowId++;
    private final int bubbleStudioRow = rowId++;
    private final int avatarFrameStudioRow = rowId++;
    private final int profileStudioRow = rowId++;
    private final int fontStudioRow = rowId++;
    private final int iconStudioRow = rowId++;
    private final int quickReactionsRow = rowId++;

    // Media & Quality
    private final int sendMaxMediaQualityRow = rowId++;
    private final int sendMaxMediaQualityWifiOnlyRow = rowId++;
    private final int preferOriginalQualityRow = rowId++;
    private final int roundVideoQualityRow = rowId++;
    private final int roundVideoSettingsRow = rowId++;
    private final int rememberMediaPositionRow = rowId++;
    private final int downloadQueueRow = rowId++;

    // Camera & Safety
    private final int disabledInstantCameraRow = rowId++;
    private final int askBeforeCallRow = rowId++;
    private final int confirmMediaWithoutPreviewRow = rowId++;
    private final int confirmSendStickerRow = rowId++;
    private final int confirmSendGifRow = rowId++;
    private final int confirmAVRow = rowId++;
    private final int confirmClearOrDeleteChatRow = rowId++;

    // Privacy & Notifications
    private final int hideSponsoredRow = rowId++;
    private final int socialShareBackdropRow = rowId++;
    private final int socialShareAvatarFrameRow = rowId++;
    private final int socialVisibilityModeRow = rowId++;
    private final int socialNeverShareRow = rowId++;
    private final int socialAlwaysShareRow = rowId++;
    private final int socialShowOthersRow = rowId++;
    private final int socialSyncNowRow = rowId++;
    private final int pushWebPushStatusRow = rowId++;
    private final int pushWebPushEnableRow = rowId++;
    private final int pushWebPushWakeOnlyRow = rowId++;
    private final int pushWebPushRelayRow = rowId++;
    private final int pushKeepAliveRow = rowId++;
    private final int pushAggressiveReconnectRow = rowId++;
    private final int pushOpenAutoStartRow = rowId++;
    private final int pushOpenBatteryRow = rowId++;
    private final int pushOpenBackgroundRow = rowId++;

    // Dictation & AI
    private final int dictationProviderRow = rowId++;
    private final int dictationApiKeyRow = rowId++;
    private final int dictationGetGeminiKeyRow = rowId++;
    private final int dictationModelRow = rowId++;
    private final int dictationBaseUrlRow = rowId++;
    private final int dictationCleanupLevelRow = rowId++;
    private final int dictationAutoEnhanceRow = rowId++;
    private final int dictationRemoveSelfCorrectionsRow = rowId++;
    private final int dictationEnhanceWholeDraftRow = rowId++;
    private final int dictationCustomPromptRow = rowId++;

    public NexusCategorySettingsActivity(@NonNull NexusSettingsCategory category) {
        this.category = category != null ? category : NexusSettingsCategory.APPEARANCE;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        switch (category) {
            case APPEARANCE:
                fillAppearanceItems(items);
                break;
            case MEDIA_QUALITY:
                fillMediaQualityItems(items, adapter != null, false);
                break;
            case CAMERA_SAFETY:
                fillCameraSafetyItems(items);
                break;
            case PRIVACY_NOTIFICATIONS:
                fillPrivacyNotificationsItems(items);
                break;
            case DICTATION_AI:
                fillDictationAiItems(items, false);
                break;
        }
    }

    void fillAllSearchableItems(ArrayList<UItem> items) {
        switch (category) {
            case APPEARANCE:
                fillAppearanceItems(items);
                break;
            case MEDIA_QUALITY:
                fillMediaQualityItems(items, false, true);
                break;
            case CAMERA_SAFETY:
                fillCameraSafetyItems(items);
                break;
            case PRIVACY_NOTIFICATIONS:
                fillPrivacyNotificationsItems(items);
                break;
            case DICTATION_AI:
                fillDictationAiItems(items, true);
                break;
        }
    }

    private void fillAppearanceItems(ArrayList<UItem> items) {
        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupStudios)));
        items.add(TextDetailSettingsCellFactory.of(
                bubbleStudioRow,
                LocaleController.getString(R.string.NexusBubbleStudioTitle),
                formatBubbleStudioSubtitle()
        ).slug("nexusBubbleStudio"));
        items.add(TextDetailSettingsCellFactory.of(
                avatarFrameStudioRow,
                LocaleController.getString(R.string.NexusAvatarFrameTitle),
                formatAvatarFrameStudioSubtitle()
        ).slug("nexusAvatarFrameStudio"));
        items.add(TextDetailSettingsCellFactory.of(
                profileStudioRow,
                LocaleController.getString(R.string.NexusProfileStudio),
                formatProfileStudioSubtitle()
        ).slug("nexusProfileStudio"));
        items.add(TextDetailSettingsCellFactory.of(
                fontStudioRow,
                LocaleController.getString(R.string.NexusFontStudioTitle),
                formatFontStudioSubtitle()
        ).slug("nexusFontStudio"));
        items.add(TextDetailSettingsCellFactory.of(
                iconStudioRow,
                LocaleController.getString(R.string.NexusIconStudioTitle),
                formatIconStudioSubtitle()
        ).slug("nexusIconStudio"));
        items.add(TextDetailSettingsCellFactory.of(
                quickReactionsRow,
                LocaleController.getString(R.string.NexusQuickReactionsTitle),
                formatQuickReactionsSubtitle()
        ).slug("nexusQuickReactions"));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupChatEffects)));
        items.add(UItem.asCheck(
                inputSnowflakesRow,
                LocaleController.getString(R.string.NexusInputSnowflakesTitle),
                LocaleController.getString(R.string.NexusInputSnowflakesDesc)
        ).slug("inputPanelSnowflakes").setChecked(NexusVisualConfig.isInputPanelSnowflakesEnabled()));
        items.add(UItem.asShadow(null));
    }

    private void fillMediaQualityItems(ArrayList<UItem> items, boolean liveAdapter, boolean includeConditional) {
        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupPhotoVideo)));
        items.add(UItem.asCheck(
                sendMaxMediaQualityRow,
                LocaleController.getString(R.string.ProSendMaxMediaQuality),
                LocaleController.getString(R.string.ProSendMaxMediaQualityDesc)
        ).slug("sendMaxMediaQuality").setChecked(NekoConfig.sendMaxMediaQuality));
        if (NekoConfig.sendMaxMediaQuality || includeConditional) {
            items.add(UItem.asCheck(
                    sendMaxMediaQualityWifiOnlyRow,
                    LocaleController.getString(R.string.ProSendMaxMediaQualityWifiOnly),
                    LocaleController.getString(R.string.ProSendMaxMediaQualityWifiOnlyDesc)
            ).slug("sendMaxMediaQualityWifiOnly").setChecked(NekoConfig.sendMaxMediaQualityWifiOnly));
        }
        items.add(UItem.asCheck(
                preferOriginalQualityRow,
                LocaleController.getString(R.string.ProWatchVideoOriginalQuality),
                LocaleController.getString(R.string.ProWatchVideoOriginalQualityDesc)
        ).slug("preferOriginalQuality").setChecked(NekoConfig.preferOriginalQuality));
        items.add(UItem.asCheck(
                rememberMediaPositionRow,
                LocaleController.getString(R.string.ProResumePlaybackTitle),
                LocaleController.getString(R.string.ProResumePlaybackDesc)
        ).slug("rememberMediaPosition").setChecked(MediaPlaybackResumeStore.getInstance().isEnabled()));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupRoundVideos)));
        items.add(UItem.asCheck(
                roundVideoQualityRow,
                LocaleController.getString(R.string.ProRoundVideoQualityTitle),
                LocaleController.getString(R.string.ProRoundVideoQualityDesc)
        ).slug("roundVideoQuality").setChecked(RoundVideoQualityConfig.isEnabled()));
        items.add(TextDetailSettingsCellFactory.of(
                roundVideoSettingsRow,
                LocaleController.getString(R.string.RoundVideoSettings),
                LocaleController.getString(R.string.NexusRoundVideoSettingsDesc)
        ).slug("roundVideoSettings"));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupDownloads)));
        items.add(TextDetailSettingsCellFactory.of(
                downloadQueueRow,
                LocaleController.getString(R.string.NexusDownloadQueueTitle),
                liveAdapter
                        ? formatDownloadQueueSubtitle()
                        : LocaleController.getString(R.string.NexusDownloadQueueEmpty)
        ).slug("downloadQueue"));
        items.add(UItem.asShadow(null));
    }

    private void fillCameraSafetyItems(ArrayList<UItem> items) {
        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupCameraCalls)));
        items.add(UItem.asCheck(
                disabledInstantCameraRow,
                LocaleController.getString(R.string.DisableInstantCamera),
                LocaleController.getString(R.string.ProAttachCameraDisableDesc)
        ).slug("disabledInstantCamera").setChecked(NekoConfig.disableInstantCamera));
        items.add(UItem.asCheck(
                askBeforeCallRow,
                LocaleController.getString(R.string.AskBeforeCalling)
        ).slug("confirmCall").setChecked(NekoConfig.askBeforeCall));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupConfirmations)));
        items.add(UItem.asCheck(
                confirmMediaWithoutPreviewRow,
                LocaleController.getString(R.string.ProConfirmMediaWithoutPreview),
                LocaleController.getString(R.string.ProConfirmMediaWithoutPreviewDesc)
        ).slug("confirmMediaWithoutPreview").setChecked(NekoConfig.confirmMediaWithoutPreview));
        items.add(UItem.asCheck(
                confirmSendStickerRow,
                LocaleController.getString(R.string.ProConfirmSendSticker)
        ).slug("confirmSendSticker").setChecked(NekoConfig.confirmSendSticker));
        items.add(UItem.asCheck(
                confirmSendGifRow,
                LocaleController.getString(R.string.ProConfirmSendGif)
        ).slug("confirmSendGif").setChecked(NekoConfig.confirmSendGif));
        items.add(UItem.asCheck(
                confirmAVRow,
                LocaleController.getString(R.string.ConfirmAVMessage)
        ).slug("confirmAV").setChecked(NekoConfig.confirmAVMessage));
        items.add(UItem.asCheck(
                confirmClearOrDeleteChatRow,
                LocaleController.getString(R.string.ProConfirmClearOrDeleteChat),
                LocaleController.getString(R.string.ProConfirmClearOrDeleteChatDesc)
        ).slug("confirmClearOrDeleteChat").setChecked(NekoConfig.confirmClearOrDeleteChat));
        items.add(UItem.asShadow(LocaleController.getString(R.string.ProConfirmSectionFooter)));
    }

    private void fillPrivacyNotificationsItems(ArrayList<UItem> items) {
        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupPrivacy)));
        items.add(UItem.asCheck(
                hideSponsoredRow,
                LocaleController.getString(R.string.HideSponsored)
        ).slug("hideSponsored").setChecked(NekoConfig.hideSponsored));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupSocialProfile)));
        fillSocialProfileItems(items);
        items.add(UItem.asShadow(LocaleController.getString(R.string.NexusSocialPrivacyFooter)));

        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupPushService)));
        fillPushNotificationItems(items);
        items.add(UItem.asShadow(null));
    }

    private void fillSocialProfileItems(ArrayList<UItem> items) {
        long selfUid = getUserConfig() != null ? getUserConfig().getClientUserId() : 0L;
        NexusSocialProfileConfig.VisibilityMode mode = NexusSocialProfileConfig.getVisibilityMode();
        items.add(UItem.asCheck(
                socialShareBackdropRow,
                LocaleController.getString(R.string.NexusSocialShareBackdropTitle),
                LocaleController.getString(R.string.NexusSocialShareBackdropSummary)
        ).slug("nexusSocialShareBackdrop").setChecked(NexusSocialProfileConfig.isShareBackdropEnabled()));
        items.add(UItem.asCheck(
                socialShareAvatarFrameRow,
                LocaleController.getString(R.string.NexusSocialShareAvatarFrameTitle),
                LocaleController.getString(R.string.NexusSocialShareAvatarFrameSummary)
        ).slug("nexusSocialShareAvatarFrame").setChecked(NexusSocialProfileConfig.isShareAvatarFrameEnabled()));
        items.add(TextSettingsCellFactory.of(
                socialVisibilityModeRow,
                LocaleController.getString(R.string.NexusSocialVisibilityTitle),
                formatSocialVisibilityMode(mode)
        ).slug("nexusSocialVisibilityMode"));
        if (mode == NexusSocialProfileConfig.VisibilityMode.EVERYBODY) {
            items.add(TextSettingsCellFactory.of(
                    socialNeverShareRow,
                    LocaleController.getString(R.string.NexusSocialNeverShareTitle),
                    formatUsersCount(NexusSocialProfileConfig.getBlockUserIds(selfUid).size())
            ).slug("nexusSocialNeverShare"));
        } else if (mode == NexusSocialProfileConfig.VisibilityMode.ONLY_ALLOWED) {
            items.add(TextSettingsCellFactory.of(
                    socialAlwaysShareRow,
                    LocaleController.getString(R.string.NexusSocialAlwaysShareTitle),
                    formatUsersCount(NexusSocialProfileConfig.getAllowUserIds(selfUid).size())
            ).slug("nexusSocialAlwaysShare"));
        }
        items.add(UItem.asCheck(
                socialShowOthersRow,
                LocaleController.getString(R.string.NexusSocialShowOthersTitle),
                LocaleController.getString(R.string.NexusSocialShowOthersSummary)
        ).slug("nexusSocialShowOthers").setChecked(NexusSocialProfileConfig.isShowOthersEnabled()));
        items.add(TextDetailSettingsCellFactory.of(
                socialSyncNowRow,
                LocaleController.getString(R.string.NexusSocialSyncNowTitle),
                formatSocialSyncSubtitle(selfUid)
        ).slug("nexusSocialSyncNow"));
    }

    private void fillPushNotificationItems(ArrayList<UItem> items) {
        Context ctx = getParentActivity();
        if (ctx == null) {
            ctx = ApplicationLoader.applicationContext;
        }
        items.add(TextDetailSettingsCellFactory.of(
                pushWebPushStatusRow,
                LocaleController.getString(R.string.NexusPushWebPushStatusTitle),
                formatWebPushStatusSubtitle(ctx)
        ).slug("nexusPushWebPushStatus"));
        items.add(UItem.asCheck(
                pushWebPushEnableRow,
                LocaleController.getString(R.string.NexusPushWebPushEnableTitle),
                LocaleController.getString(R.string.NexusPushWebPushEnableSummary)
        ).slug("nexusPushWebPushEnable").setChecked(NexusPushConfig.isWebPushFcmEnabled()));
        if (NexusPushConfig.isWebPushFcmEnabled()) {
            items.add(UItem.asCheck(
                    pushWebPushWakeOnlyRow,
                    LocaleController.getString(R.string.NexusPushWebPushWakeOnlyTitle),
                    LocaleController.getString(R.string.NexusPushWebPushWakeOnlySummary)
            ).slug("nexusPushWebPushWakeOnly").setChecked(NexusPushConfig.isWebPushWakeOnlyMode()));
            items.add(TextDetailSettingsCellFactory.of(
                    pushWebPushRelayRow,
                    LocaleController.getString(R.string.NexusPushWebPushRelayTitle),
                    formatWebPushRelaySubtitle()
            ).slug("nexusPushWebPushRelay"));
        }
        items.add(UItem.asCheck(
                pushKeepAliveRow,
                LocaleController.getString(R.string.NexusPushKeepAliveTitle),
                LocaleController.getString(R.string.NexusPushKeepAliveSummary)
        ).slug("nexusPushKeepAlive").setChecked(NexusPushConfig.isEffectiveForegroundPushEnabled()));
        items.add(UItem.asCheck(
                pushAggressiveReconnectRow,
                LocaleController.getString(R.string.NexusPushAggressiveReconnectTitle),
                LocaleController.getString(R.string.NexusPushAggressiveReconnectSummary)
        ).slug("nexusPushAggressiveReconnect").setChecked(NexusPushConfig.isAggressiveReconnectEnabled()));

        if (ctx != null) {
            if (NexusPushConfig.isChineseRomDetected() || NexusRomOptimizationHelper.hasAutoStartSettings(ctx)) {
                String romName = NexusPushConfig.getDetectedRomName();
                items.add(TextDetailSettingsCellFactory.of(
                        pushOpenAutoStartRow,
                        LocaleController.getString(R.string.NexusPushOpenAutoStart),
                        TextUtils.isEmpty(romName) ? LocaleController.getString(R.string.NexusPushKeepAliveSummary) : romName
                ).slug("nexusPushAutoStart"));
            }
            items.add(TextSettingsCellFactory.of(
                    pushOpenBatteryRow,
                    LocaleController.getString(R.string.NexusPushOpenBatteryOptimization),
                    NexusRomOptimizationHelper.isIgnoringBatteryOptimizations(ctx) ? "✓" : ""
            ).slug("nexusPushBattery"));
            if (NexusRomOptimizationHelper.hasBackgroundActivitySettings(ctx)) {
                items.add(TextSettingsCellFactory.of(
                        pushOpenBackgroundRow,
                        LocaleController.getString(R.string.NexusPushOpenBackgroundActivity),
                        ""
                ).slug("nexusPushBackground"));
            }
        }
    }

    private void fillDictationAiItems(ArrayList<UItem> items, boolean includeConditional) {
        NexusDictationConfig.Provider provider = NexusDictationConfig.getProvider();
        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupAiProvider)));
        items.add(TextSettingsCellFactory.of(
                dictationProviderRow,
                LocaleController.getString(R.string.NexusDictationProvider),
                formatDictationProvider(provider)
        ).slug("nexusDictationProvider"));
        if (includeConditional || provider != NexusDictationConfig.Provider.TELEGRAM_AI) {
            items.add(TextSettingsCellFactory.of(
                    dictationApiKeyRow,
                    LocaleController.getString(R.string.NexusDictationApiKey),
                    LocaleController.getString(NexusDictationConfig.hasApiKey(provider)
                            ? R.string.NexusDictationApiKeySet
                            : R.string.NexusDictationApiKeyNotSet)
            ).slug("nexusDictationApiKey"));
            if (includeConditional || provider == NexusDictationConfig.Provider.GEMINI) {
                items.add(TextDetailSettingsCellFactory.of(
                        dictationGetGeminiKeyRow,
                        LocaleController.getString(R.string.NexusDictationGetGeminiKey),
                        LocaleController.getString(R.string.NexusDictationGetGeminiKeyInfo)
                ).slug("nexusDictationGetGeminiKey"));
            }
            items.add(TextSettingsCellFactory.of(
                    dictationModelRow,
                    LocaleController.getString(R.string.NexusDictationModel),
                    NexusDictationConfig.getEffectiveModel()
            ).slug("nexusDictationModel"));
            if (includeConditional || provider == NexusDictationConfig.Provider.OPENAI_COMPATIBLE) {
                items.add(TextDetailSettingsCellFactory.of(
                        dictationBaseUrlRow,
                        LocaleController.getString(R.string.NexusDictationBaseUrl),
                        NexusDictationConfig.getEffectiveBaseUrl()
                ).slug("nexusDictationBaseUrl"));
            }
        }
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(LocaleController.getString(R.string.NexusSubgroupAiBehavior)));
        if (includeConditional || provider != NexusDictationConfig.Provider.TELEGRAM_AI) {
            items.add(TextSettingsCellFactory.of(
                    dictationCleanupLevelRow,
                    LocaleController.getString(R.string.NexusDictationCleanupLevel),
                    formatCleanupLevel(NexusDictationConfig.getCleanupLevel())
            ).slug("nexusDictationCleanupLevel"));
            String customPrompt = NexusDictationConfig.getCustomSystemPrompt();
            items.add(TextDetailSettingsCellFactory.of(
                    dictationCustomPromptRow,
                    LocaleController.getString(R.string.NexusDictationCustomPrompt),
                    TextUtils.isEmpty(customPrompt)
                            ? LocaleController.getString(R.string.NexusDictationCustomPromptDefault)
                            : customPrompt
            ).slug("nexusDictationCustomPrompt"));
        }
        items.add(UItem.asCheck(
                dictationAutoEnhanceRow,
                LocaleController.getString(R.string.NexusDictationAutoEnhance),
                LocaleController.getString(R.string.NexusDictationAutoEnhanceInfo)
        ).slug("nexusDictationAutoEnhance").setChecked(NexusDictationConfig.isAutoEnhanceEnabled()));
        items.add(UItem.asCheck(
                dictationRemoveSelfCorrectionsRow,
                LocaleController.getString(R.string.NexusDictationRemoveSelfCorrections),
                LocaleController.getString(R.string.NexusDictationRemoveSelfCorrectionsInfo)
        ).slug("nexusDictationRemoveSelfCorrections").setChecked(NexusDictationConfig.isRemoveSelfCorrectionsEnabled()));
        items.add(UItem.asCheck(
                dictationEnhanceWholeDraftRow,
                LocaleController.getString(R.string.NexusDictationEnhanceWholeDraft),
                LocaleController.getString(R.string.NexusDictationEnhanceWholeDraftInfo)
        ).slug("nexusDictationEnhanceWholeDraft").setChecked(NexusDictationConfig.isEnhanceWholeDraftEnabled()));
        items.add(UItem.asShadow(null));
    }

    @Override
    protected void onItemClick(UItem item, View view, int position, float x, float y) {
        final int id = item.id;

        if (id == sendMaxMediaQualityRow) {
            NekoConfig.toggleSendMaxMediaQuality();
            item.setChecked(NekoConfig.sendMaxMediaQuality);
            listView.adapter.update(true);
        } else if (id == sendMaxMediaQualityWifiOnlyRow) {
            NekoConfig.toggleSendMaxMediaQualityWifiOnly();
            setItemChecked(item, view, NekoConfig.sendMaxMediaQualityWifiOnly);
        } else if (id == preferOriginalQualityRow) {
            NekoConfig.togglePreferOriginalQuality();
            setItemChecked(item, view, NekoConfig.preferOriginalQuality);
        } else if (id == roundVideoQualityRow) {
            boolean enabled = !RoundVideoQualityConfig.isEnabled();
            RoundVideoQualityConfig.setEnabled(enabled);
            setItemChecked(item, view, enabled);
        } else if (id == roundVideoSettingsRow) {
            presentFragment(new RoundVideoSettingsActivity());
        } else if (id == rememberMediaPositionRow) {
            boolean enabled = !MediaPlaybackResumeStore.getInstance().isEnabled();
            MediaPlaybackResumeStore.getInstance().setEnabled(enabled);
            setItemChecked(item, view, enabled);
        } else if (id == downloadQueueRow) {
            handleDownloadQueueClick(item, position);
        } else if (id == disabledInstantCameraRow) {
            NekoConfig.toggleDisableInstantCamera();
            setItemChecked(item, view, NekoConfig.disableInstantCamera);
        } else if (id == askBeforeCallRow) {
            NekoConfig.toggleAskBeforeCall();
            setItemChecked(item, view, NekoConfig.askBeforeCall);
        } else if (id == confirmMediaWithoutPreviewRow) {
            NekoConfig.toggleConfirmMediaWithoutPreview();
            setItemChecked(item, view, NekoConfig.confirmMediaWithoutPreview);
        } else if (id == confirmSendStickerRow) {
            NekoConfig.toggleConfirmSendSticker();
            setItemChecked(item, view, NekoConfig.confirmSendSticker);
        } else if (id == confirmSendGifRow) {
            NekoConfig.toggleConfirmSendGif();
            setItemChecked(item, view, NekoConfig.confirmSendGif);
        } else if (id == confirmAVRow) {
            NekoConfig.toggleConfirmAVMessage();
            setItemChecked(item, view, NekoConfig.confirmAVMessage);
        } else if (id == confirmClearOrDeleteChatRow) {
            NekoConfig.toggleConfirmClearOrDeleteChat();
            setItemChecked(item, view, NekoConfig.confirmClearOrDeleteChat);
        } else if (id == inputSnowflakesRow) {
            boolean enabled = NexusVisualConfig.toggleInputPanelSnowflakes();
            setItemChecked(item, view, enabled);
        } else if (id == bubbleStudioRow) {
            presentFragment(new NexusBubbleEditorActivity());
        } else if (id == avatarFrameStudioRow) {
            presentFragment(new NexusAvatarFrameEditorActivity());
        } else if (id == profileStudioRow) {
            presentFragment(new NexusProfileEditorActivity());
        } else if (id == fontStudioRow) {
            presentFragment(new NexusFontEditorActivity());
        } else if (id == iconStudioRow) {
            presentFragment(new NexusIconStudioActivity());
        } else if (id == quickReactionsRow) {
            presentFragment(new NexusQuickReactionsActivity());
        } else if (id == hideSponsoredRow) {
            NekoConfig.toggleHideSponsored();
            setItemChecked(item, view, NekoConfig.hideSponsored);
            VideoAds.dropCache();
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    MessagesController controller = MessagesController.getInstance(a);
                    controller.clearSponsoredMessagesCache();
                    if (NekoConfig.shouldHideSponsored()) {
                        controller.clearProxyPromoDialog();
                    } else {
                        controller.checkPromoInfo(true);
                    }
                }
            }
        } else if (onSocialProfileItemClick(item, view)) {
            return;
        } else if (onPushNotificationItemClick(item, view)) {
            return;
        } else {
            onDictationAiItemClick(item, view);
        }
    }

    private boolean onSocialProfileItemClick(UItem item, View view) {
        final int id = item.id;
        Context ctx = getParentActivity();
        long selfUid = getUserConfig() != null ? getUserConfig().getClientUserId() : 0L;
        if (id == socialShareBackdropRow) {
            boolean enabled = !NexusSocialProfileConfig.isShareBackdropEnabled();
            NexusSocialProfileConfig.setShareBackdropEnabled(enabled);
            setItemChecked(item, view, enabled);
            NexusSocialProfileManager.scheduleSyncMyProfile(currentAccount, true);
            updateSubtextIfChanged(socialSyncNowRow, formatSocialSyncSubtitle(selfUid));
            return true;
        } else if (id == socialShareAvatarFrameRow) {
            boolean enabled = !NexusSocialProfileConfig.isShareAvatarFrameEnabled();
            NexusSocialProfileConfig.setShareAvatarFrameEnabled(enabled);
            setItemChecked(item, view, enabled);
            NexusSocialProfileManager.scheduleSyncMyProfile(currentAccount, true);
            updateSubtextIfChanged(socialSyncNowRow, formatSocialSyncSubtitle(selfUid));
            return true;
        } else if (id == socialVisibilityModeRow && ctx != null) {
            final NexusSocialProfileConfig.VisibilityMode[] modes = new NexusSocialProfileConfig.VisibilityMode[]{
                    NexusSocialProfileConfig.VisibilityMode.EVERYBODY,
                    NexusSocialProfileConfig.VisibilityMode.ONLY_ALLOWED,
                    NexusSocialProfileConfig.VisibilityMode.NOBODY
            };
            CharSequence[] labels = new CharSequence[]{
                    formatSocialVisibilityMode(modes[0]),
                    formatSocialVisibilityMode(modes[1]),
                    formatSocialVisibilityMode(modes[2])
            };
            AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
            builder.setTitle(LocaleController.getString(R.string.NexusSocialVisibilityTitle));
            builder.setItems(labels, (dialog, which) -> {
                NexusSocialProfileConfig.setVisibilityMode(modes[which]);
                NexusSocialProfileManager.scheduleSyncMyProfile(currentAccount, true);
                listView.adapter.update(true);
            });
            showDialog(builder.create());
            return true;
        } else if (id == socialNeverShareRow) {
            ArrayList<Long> current = new ArrayList<>(NexusSocialProfileConfig.getBlockUserIds(selfUid));
            PrivacyUsersActivity picker = new PrivacyUsersActivity(PrivacyUsersActivity.TYPE_PRIVACY, current, false, false);
            picker.setDelegate((ids, added) -> {
                ArrayList<Long> clean = new ArrayList<>();
                if (ids != null) {
                    for (Long uid : ids) {
                        if (uid != null && uid > 0L) {
                            clean.add(uid);
                        }
                    }
                }
                NexusSocialProfileConfig.setBlockUserIds(selfUid, clean);
                NexusSocialProfileManager.scheduleSyncMyProfile(currentAccount, true);
                if (listView != null && listView.adapter != null) {
                    listView.adapter.update(true);
                }
            });
            presentFragment(picker);
            return true;
        } else if (id == socialAlwaysShareRow) {
            ArrayList<Long> current = new ArrayList<>(NexusSocialProfileConfig.getAllowUserIds(selfUid));
            PrivacyUsersActivity picker = new PrivacyUsersActivity(PrivacyUsersActivity.TYPE_PRIVACY, current, false, true);
            picker.setDelegate((ids, added) -> {
                ArrayList<Long> clean = new ArrayList<>();
                if (ids != null) {
                    for (Long uid : ids) {
                        if (uid != null && uid > 0L) {
                            clean.add(uid);
                        }
                    }
                }
                NexusSocialProfileConfig.setAllowUserIds(selfUid, clean);
                NexusSocialProfileManager.scheduleSyncMyProfile(currentAccount, true);
                if (listView != null && listView.adapter != null) {
                    listView.adapter.update(true);
                }
            });
            presentFragment(picker);
            return true;
        } else if (id == socialShowOthersRow) {
            boolean enabled = !NexusSocialProfileConfig.isShowOthersEnabled();
            NexusSocialProfileConfig.setShowOthersEnabled(enabled);
            setItemChecked(item, view, enabled);
            if (!enabled) {
                NexusSocialProfileManager.clearMemoryCache();
            }
            NotificationCenter.getInstance(currentAccount).postNotificationName(
                    NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_AVATAR);
            return true;
        } else if (id == socialSyncNowRow) {
            NexusSocialProfileManager.syncMyProfileNowAsync(currentAccount, true, synced -> {
                if (getParentActivity() == null) {
                    return;
                }
                updateSubtextIfChanged(socialSyncNowRow, formatSocialSyncSubtitle(selfUid));
                BulletinFactory.of(this).createSimpleBulletin(
                        synced ? R.raw.contact_check : R.raw.error,
                        LocaleController.getString(synced
                                ? R.string.NexusSocialSyncDoneToast
                                : R.string.NexusSocialSyncFailedToast)
                ).show();
            });
            return true;
        }
        return false;
    }

    private boolean onPushNotificationItemClick(UItem item, View view) {
        final int id = item.id;
        Context ctx = getParentActivity();
        if (id == pushWebPushStatusRow && ctx != null) {
            AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
            builder.setTitle(LocaleController.getString(R.string.NexusPushWebPushPrivacyDialogTitle));
            builder.setMessage(LocaleController.getString(R.string.NexusPushWebPushPrivacyDialogBody));
            builder.setPositiveButton(LocaleController.getString(R.string.OK), null);
            showDialog(builder.create());
            return true;
        } else if (id == pushWebPushEnableRow) {
            boolean enabled = !NexusPushConfig.isWebPushFcmEnabled();
            NexusPushConfig.setWebPushFcmEnabled(enabled);
            setItemChecked(item, view, enabled);
            NexusWebPushManager.refreshRegistration(ctx);
            listView.adapter.update(true);
            return true;
        } else if (id == pushWebPushWakeOnlyRow) {
            boolean wakeOnly = !NexusPushConfig.isWebPushWakeOnlyMode();
            NexusPushConfig.setWebPushWakeOnlyMode(wakeOnly);
            setItemChecked(item, view, wakeOnly);
            NexusWebPushManager.refreshRegistration(ctx);
            updateSubtextIfChanged(pushWebPushStatusRow, formatWebPushStatusSubtitle(ctx));
            return true;
        } else if (id == pushWebPushRelayRow && ctx != null) {
            Runnable onReset = TextUtils.isEmpty(NexusPushConfig.getCustomWebPushRelayUrl())
                    ? null
                    : () -> {
                        NexusPushConfig.setCustomWebPushRelayUrl("");
                        NexusWebPushManager.refreshRegistration(ctx);
                        listView.adapter.update(true);
                    };
            showTextInputDialog(
                    LocaleController.getString(R.string.NexusPushWebPushRelayTitle),
                    NexusPushConfig.getCustomWebPushRelayUrl(),
                    false,
                    false,
                    onReset,
                    value -> {
                        boolean ok = NexusPushConfig.setCustomWebPushRelayUrl(value);
                        if (!ok) {
                            BulletinFactory.of(this).createSimpleBulletin(
                                    R.raw.error,
                                    LocaleController.getString(R.string.NexusPushWebPushRelayHttpsError)
                            ).show();
                            return;
                        }
                        NexusWebPushManager.refreshRegistration(ctx);
                        listView.adapter.update(true);
                    }
            );
            return true;
        } else if (id == pushKeepAliveRow) {
            boolean enabled = !NexusPushConfig.isEffectiveForegroundPushEnabled();
            NexusPushConfig.setKeepAliveForegroundEnabled(enabled);
            setItemChecked(item, view, enabled);
            NotificationsService.resetForegroundRetryBackoff();
            ApplicationLoader.startPushService();
            NexusPushWatchdog.ensurePushConnections(enabled);
            return true;
        } else if (id == pushAggressiveReconnectRow) {
            boolean enabled = !NexusPushConfig.isAggressiveReconnectEnabled();
            NexusPushConfig.setAggressiveReconnectEnabled(enabled);
            setItemChecked(item, view, enabled);
            if (ctx != null) {
                if (enabled) {
                    NexusPushWatchdog.schedule(ctx);
                } else if (!NexusPushWatchdog.isPushServiceAllowed()) {
                    NexusPushWatchdog.cancel(ctx);
                }
            }
            return true;
        } else if (id == pushOpenAutoStartRow && ctx != null) {
            NexusRomOptimizationHelper.openAutoStartSettings(ctx);
            return true;
        } else if (id == pushOpenBatteryRow && ctx != null) {
            NexusRomOptimizationHelper.openBatteryOptimizationSettings(ctx);
            return true;
        } else if (id == pushOpenBackgroundRow && ctx != null) {
            NexusRomOptimizationHelper.openBackgroundActivitySettings(ctx);
            return true;
        }
        return false;
    }

    private boolean onDictationAiItemClick(UItem item, View view) {
        final int id = item.id;
        Context ctx = getParentActivity();
        if (id == dictationProviderRow && ctx != null) {
            final NexusDictationConfig.Provider[] providers = new NexusDictationConfig.Provider[]{
                    NexusDictationConfig.Provider.TELEGRAM_AI,
                    NexusDictationConfig.Provider.GEMINI,
                    NexusDictationConfig.Provider.OPENAI_COMPATIBLE
            };
            CharSequence[] titles = new CharSequence[]{
                    formatDictationProvider(providers[0]),
                    formatDictationProvider(providers[1]),
                    formatDictationProvider(providers[2])
            };
            AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
            builder.setTitle(LocaleController.getString(R.string.NexusDictationProvider));
            builder.setItems(titles, (dialog, which) -> {
                NexusDictationConfig.setProvider(providers[which]);
                listView.adapter.update(true);
            });
            showDialog(builder.create());
            return true;
        } else if (id == dictationApiKeyRow && ctx != null) {
            final NexusDictationConfig.Provider provider = NexusDictationConfig.getProvider();
            showTextInputDialog(
                    LocaleController.getString(R.string.NexusDictationApiKey),
                    "",
                    true,
                    false,
                    null,
                    value -> {
                        String trimmed = value.trim();
                        boolean ok = NexusDictationConfig.setApiKey(provider, trimmed);
                        if (!trimmed.isEmpty() && !ok) {
                            BulletinFactory.of(this).createSimpleBulletin(
                                    R.raw.error,
                                    LocaleController.getString(R.string.NexusDictationHttpsRequired)
                            ).show();
                        }
                        listView.adapter.update(true);
                    }
            );
            return true;
        } else if (id == dictationGetGeminiKeyRow && ctx != null) {
            Browser.openUrl(ctx, "https://aistudio.google.com/apikey");
            return true;
        } else if (id == dictationModelRow && ctx != null) {
            if (NexusDictationConfig.getProvider() == NexusDictationConfig.Provider.GEMINI) {
                final String[] presets = new String[]{
                        "gemini-2.5-flash",
                        "gemini-2.5-flash-lite",
                        "gemini-2.5-pro",
                        "gemini-3-flash-preview"
                };
                CharSequence[] labels = new CharSequence[]{
                        presets[0],
                        presets[1],
                        presets[2],
                        presets[3],
                        LocaleController.getString(R.string.NexusDictationModelCustom)
                };
                AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
                builder.setTitle(LocaleController.getString(R.string.NexusDictationModel));
                builder.setItems(labels, (dialog, which) -> {
                    if (which < presets.length) {
                        NexusDictationConfig.setModel(presets[which]);
                        listView.adapter.update(true);
                    } else {
                        showTextInputDialog(
                                LocaleController.getString(R.string.NexusDictationModel),
                                NexusDictationConfig.getEffectiveModel(),
                                false,
                                false,
                                null,
                                value -> {
                                    NexusDictationConfig.setModel(value.trim());
                                    listView.adapter.update(true);
                                }
                        );
                    }
                });
                showDialog(builder.create());
            } else {
                showTextInputDialog(
                        LocaleController.getString(R.string.NexusDictationModel),
                        NexusDictationConfig.getEffectiveModel(),
                        false,
                        false,
                        null,
                        value -> {
                            NexusDictationConfig.setModel(value.trim());
                            listView.adapter.update(true);
                        }
                );
            }
            return true;
        } else if (id == dictationBaseUrlRow && ctx != null) {
            showTextInputDialog(
                    LocaleController.getString(R.string.NexusDictationBaseUrl),
                    NexusDictationConfig.getEffectiveBaseUrl(),
                    false,
                    false,
                    null,
                    value -> {
                        String trimmed = value.trim();
                        NexusDictationConfig.setBaseUrl(trimmed);
                        if (!trimmed.isEmpty() && !NexusDictationConfig.isHttpsUrl(trimmed)) {
                            BulletinFactory.of(this).createSimpleBulletin(
                                    R.raw.error,
                                    LocaleController.getString(R.string.NexusDictationHttpsRequired)
                            ).show();
                        }
                        listView.adapter.update(true);
                    }
            );
            return true;
        } else if (id == dictationCleanupLevelRow && ctx != null) {
            final NexusDictationConfig.CleanupLevel[] levels = new NexusDictationConfig.CleanupLevel[]{
                    NexusDictationConfig.CleanupLevel.LIGHT,
                    NexusDictationConfig.CleanupLevel.MODERATE,
                    NexusDictationConfig.CleanupLevel.CONCISE
            };
            CharSequence[] titles = new CharSequence[]{
                    formatCleanupLevel(levels[0]),
                    formatCleanupLevel(levels[1]),
                    formatCleanupLevel(levels[2])
            };
            AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
            builder.setTitle(LocaleController.getString(R.string.NexusDictationCleanupLevel));
            builder.setItems(titles, (dialog, which) -> {
                NexusDictationConfig.setCleanupLevel(levels[which]);
                listView.adapter.update(true);
            });
            showDialog(builder.create());
            return true;
        } else if (id == dictationCustomPromptRow && ctx != null) {
            showTextInputDialog(
                    LocaleController.getString(R.string.NexusDictationCustomPrompt),
                    NexusDictationConfig.getCustomSystemPrompt(),
                    false,
                    true,
                    () -> {
                        NexusDictationConfig.resetCustomSystemPrompt();
                        listView.adapter.update(true);
                    },
                    value -> {
                        NexusDictationConfig.setCustomSystemPrompt(value.trim());
                        listView.adapter.update(true);
                    }
            );
            return true;
        } else if (id == dictationAutoEnhanceRow) {
            boolean enabled = !NexusDictationConfig.isAutoEnhanceEnabled();
            NexusDictationConfig.setAutoEnhanceEnabled(enabled);
            setItemChecked(item, view, enabled);
            return true;
        } else if (id == dictationRemoveSelfCorrectionsRow) {
            boolean enabled = !NexusDictationConfig.isRemoveSelfCorrectionsEnabled();
            NexusDictationConfig.setRemoveSelfCorrectionsEnabled(enabled);
            setItemChecked(item, view, enabled);
            return true;
        } else if (id == dictationEnhanceWholeDraftRow) {
            boolean enabled = !NexusDictationConfig.isEnhanceWholeDraftEnabled();
            NexusDictationConfig.setEnhanceWholeDraftEnabled(enabled);
            setItemChecked(item, view, enabled);
            return true;
        }
        return false;
    }

    private void showTextInputDialog(
            String title,
            String initialValue,
            boolean password,
            boolean multiline,
            Runnable onReset,
            org.telegram.messenger.Utilities.Callback<String> onSave
    ) {
        Context ctx = getParentActivity();
        if (ctx == null) return;
        EditTextBoldCursor editText = new EditTextBoldCursor(ctx);
        editText.setTextSize(16);
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        editText.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider));
        editText.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        editText.setCursorSize(AndroidUtilities.dp(20));
        editText.setCursorWidth(1.5f);
        if (password) {
            editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            editText.setSingleLine(true);
        } else if (multiline) {
            editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            editText.setMinLines(3);
            editText.setMaxLines(6);
        } else {
            editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            editText.setSingleLine(true);
        }
        if (!TextUtils.isEmpty(initialValue)) {
            editText.setText(initialValue);
            editText.setSelection(initialValue.length());
        }
        FrameLayout container = new FrameLayout(ctx);
        container.addView(editText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 24, 8, 24, 8));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle(title);
        builder.setView(container);
        builder.setPositiveButton(LocaleController.getString(R.string.Save), (dialog, which) -> {
            String value = editText.getText() == null ? "" : editText.getText().toString();
            onSave.run(value);
        });
        if (onReset != null) {
            builder.setNeutralButton(LocaleController.getString(R.string.NexusDictationResetPrompt), (dialog, which) -> onReset.run());
        }
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    static String formatDictationProvider(NexusDictationConfig.Provider provider) {
        if (provider == NexusDictationConfig.Provider.GEMINI) {
            return LocaleController.getString(R.string.NexusDictationProviderGemini);
        }
        if (provider == NexusDictationConfig.Provider.OPENAI_COMPATIBLE) {
            return LocaleController.getString(R.string.NexusDictationProviderOpenAi);
        }
        return LocaleController.getString(R.string.NexusDictationProviderTelegram);
    }

    private static String formatCleanupLevel(NexusDictationConfig.CleanupLevel level) {
        if (level == NexusDictationConfig.CleanupLevel.LIGHT) {
            return LocaleController.getString(R.string.NexusDictationCleanupLight);
        }
        if (level == NexusDictationConfig.CleanupLevel.CONCISE) {
            return LocaleController.getString(R.string.NexusDictationCleanupConcise);
        }
        return LocaleController.getString(R.string.NexusDictationCleanupModerate);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listView == null) {
            return;
        }
        if (category == NexusSettingsCategory.APPEARANCE) {
            updateSubtextIfChanged(bubbleStudioRow, formatBubbleStudioSubtitle());
            updateSubtextIfChanged(avatarFrameStudioRow, formatAvatarFrameStudioSubtitle());
            updateSubtextIfChanged(profileStudioRow, formatProfileStudioSubtitle());
            updateSubtextIfChanged(fontStudioRow, formatFontStudioSubtitle());
            updateSubtextIfChanged(iconStudioRow, formatIconStudioSubtitle());
            updateSubtextIfChanged(quickReactionsRow, formatQuickReactionsSubtitle());
        } else if (category == NexusSettingsCategory.MEDIA_QUALITY) {
            var roundItem = listView.findItemByItemId(roundVideoQualityRow);
            boolean roundEnabled = RoundVideoQualityConfig.isEnabled();
            if (roundItem != null && roundItem.checked != roundEnabled) {
                roundItem.setChecked(roundEnabled);
                notifyItemChanged(roundVideoQualityRow, PARTIAL);
            }
            updateSubtextIfChanged(downloadQueueRow, formatDownloadQueueSubtitle());
        } else if (category == NexusSettingsCategory.PRIVACY_NOTIFICATIONS) {
            Context ctx = getParentActivity();
            long selfUid = getUserConfig() != null ? getUserConfig().getClientUserId() : 0L;
            updateSubtextIfChanged(socialSyncNowRow, formatSocialSyncSubtitle(selfUid));
            updateSubtextIfChanged(pushWebPushStatusRow, formatWebPushStatusSubtitle(ctx));
            updateSubtextIfChanged(pushWebPushRelayRow, formatWebPushRelaySubtitle());
            if (ctx != null) {
                var batteryItem = listView.findItemByItemId(pushOpenBatteryRow);
                if (batteryItem != null) {
                    CharSequence val = NexusRomOptimizationHelper.isIgnoringBatteryOptimizations(ctx) ? "✓" : "";
                    if (!TextUtils.equals(batteryItem.textValue, val)) {
                        batteryItem.textValue = val;
                        notifyItemChanged(pushOpenBatteryRow);
                    }
                }
            }
        }
    }

    private static String formatSocialVisibilityMode(@NonNull NexusSocialProfileConfig.VisibilityMode mode) {
        if (mode == NexusSocialProfileConfig.VisibilityMode.ONLY_ALLOWED) {
            return LocaleController.getString(R.string.NexusSocialVisibilityOnlyAllowed);
        }
        if (mode == NexusSocialProfileConfig.VisibilityMode.NOBODY) {
            return LocaleController.getString(R.string.NexusSocialVisibilityNobody);
        }
        return LocaleController.getString(R.string.NexusSocialVisibilityEverybody);
    }

    private static String formatUsersCount(int count) {
        if (count <= 0) {
            return LocaleController.getString(R.string.NexusSocialUsersCountNone);
        }
        return LocaleController.formatString(R.string.NexusSocialUsersCount, count);
    }

    private CharSequence formatSocialSyncSubtitle(long selfUid) {
        if (TextUtils.isEmpty(NexusSocialProfileConfig.getEffectiveServerUrl())) {
            return LocaleController.getString(R.string.NexusSocialSyncStatusNoServer);
        }
        if (!NexusSocialProfileManager.isOwnershipCheckAvailable()) {
            return LocaleController.getString(R.string.NexusSocialSyncStatusNoBot);
        }
        String err = NexusSocialProfileConfig.getLastSyncError(selfUid);
        if (!TextUtils.isEmpty(err)) {
            if (NexusSocialProfileConfig.ERROR_NOT_CONFIRMED.equals(err)) {
                err = LocaleController.getString(R.string.NexusSocialSyncErrorNotConfirmed);
            } else if (NexusSocialProfileConfig.ERROR_NETWORK.equals(err)) {
                err = LocaleController.getString(R.string.NexusSocialSyncErrorNetwork);
            }
            return LocaleController.formatString(R.string.NexusSocialSyncStatusError, err);
        }
        if (NexusSocialProfileConfig.getVisibilityMode() == NexusSocialProfileConfig.VisibilityMode.NOBODY
                || (!NexusSocialProfileConfig.isShareBackdropEnabled() && !NexusSocialProfileConfig.isShareAvatarFrameEnabled())) {
            return LocaleController.getString(R.string.NexusSocialSyncStatusPrivate);
        }
        if (NexusSocialProfileConfig.getLastSyncTimeMs(selfUid) > 0L) {
            return LocaleController.getString(R.string.NexusSocialSyncStatusSynced);
        }
        return LocaleController.getString(R.string.NexusSocialSyncStatusReady);
    }

    private CharSequence formatWebPushStatusSubtitle(Context ctx) {
        if (!NexusPushConfig.isWebPushFcmEnabled()) {
            return LocaleController.getString(R.string.NexusPushWebPushStatusDisabled);
        }
        if (!NexusWebPushManager.isRealFirebaseConfigured(ctx)) {
            return LocaleController.getString(R.string.NexusPushWebPushStatusNoFirebase);
        }
        String relayUrl = NexusPushConfig.getEffectiveWebPushRelayUrl();
        if (TextUtils.isEmpty(relayUrl)) {
            return LocaleController.getString(R.string.NexusPushWebPushStatusNoRelay);
        }
        if (NexusWebPushManager.isWebPushRegistered()) {
            return LocaleController.getString(NexusPushConfig.isWebPushWakeOnlyMode()
                    ? R.string.NexusPushWebPushStatusActiveWake
                    : R.string.NexusPushWebPushStatusActiveE2ee);
        }
        return LocaleController.getString(R.string.NexusPushWebPushStatusPending);
    }

    private CharSequence formatWebPushRelaySubtitle() {
        String custom = NexusPushConfig.getCustomWebPushRelayUrl();
        if (!TextUtils.isEmpty(custom)) {
            String host = NexusWebPushManager.extractHostSafe(custom);
            return !TextUtils.isEmpty(host) ? host : custom;
        }
        String def = NexusPushConfig.getDefaultWebPushRelayUrl();
        if (!TextUtils.isEmpty(def)) {
            String host = NexusWebPushManager.extractHostSafe(def);
            return !TextUtils.isEmpty(host)
                    ? LocaleController.getString(R.string.NexusPushWebPushRelayDefault) + " (" + host + ")"
                    : LocaleController.getString(R.string.NexusPushWebPushRelayDefault);
        }
        return LocaleController.getString(R.string.NexusPushWebPushRelayNotSet);
    }

    private void updateSubtextIfChanged(int itemId, CharSequence subtitle) {
        var item = listView.findItemByItemId(itemId);
        if (item != null && !TextUtils.equals(subtitle, item.subtext)) {
            item.subtext = subtitle;
            notifyItemChanged(itemId);
        }
    }

    private CharSequence formatFontStudioSubtitle() {
        return NexusFontEditorActivity.getActiveFontDisplayName();
    }

    private CharSequence formatIconStudioSubtitle() {
        int count = NexusIconConfig.getCustomizedCount();
        if (count > 0) {
            return LocaleController.formatString(R.string.NexusIconStudioSubtitleCount, count);
        }
        if (NexusIconConfig.hasCustomBottomTabOrder()) {
            return LocaleController.getString(R.string.NexusIconStudioSubtitleOrderOnly);
        }
        return LocaleController.getString(R.string.NexusIconStudioSubtitle);
    }

    private CharSequence formatQuickReactionsSubtitle() {
        if (!NexusQuickReactionsConfig.isEnabled()) {
            return LocaleController.getString(R.string.NexusQuickReactionsSubtitle);
        }
        List<NexusQuickReactionsConfig.ReactionEntry> pinned = NexusQuickReactionsConfig.getPinnedReactions();
        if (pinned.isEmpty()) {
            return LocaleController.getString(R.string.NexusQuickReactionsSubtitle);
        }
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(6, pinned.size());
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            NexusQuickReactionsConfig.ReactionEntry e = pinned.get(i);
            sb.append(e.isCustom() ? "★" : e.emoticon);
        }
        if (pinned.size() > limit) {
            sb.append(" …");
        }
        return sb.toString();
    }

    private CharSequence formatAvatarFrameStudioSubtitle() {
        if (!NexusAvatarFrameConfig.isEnabled()) {
            return LocaleController.getString(R.string.NexusAvatarFrameSubtitle);
        }
        NexusAvatarFrameStyle active = NexusAvatarFrameConfig.getActiveStyle();
        if (!active.hasVisibleContent()) {
            return LocaleController.getString(R.string.NexusAvatarFrameSubtitle);
        }
        return NexusAvatarFrameEditorActivity.getPresetDisplayName(active.presetId);
    }

    private CharSequence formatProfileStudioSubtitle() {
        if (!NexusProfileConfig.isCustomBackdropEnabled()) {
            return LocaleController.getString(R.string.NexusProfileStudioSubtitle);
        }
        return NexusProfileEditorActivity.getModeDisplayName(NexusProfileConfig.getBackdropMode());
    }

    private CharSequence formatBubbleStudioSubtitle() {
        if (!NexusBubbleConfig.isEnabled()) {
            return LocaleController.getString(R.string.NexusBubbleStudioDesc);
        }
        NexusBubbleStyle outStyle = NexusBubbleConfig.getActiveStyle(true);
        NexusBubbleStyle inStyle = NexusBubbleConfig.getActiveStyle(false);
        if (outStyle == null && inStyle == null) {
            return LocaleController.getString(R.string.NexusBubbleStudioDesc);
        }
        if (outStyle != null && (inStyle == null || outStyle.presetId.equals(inStyle.presetId))) {
            return NexusBubbleEditorActivity.getPresetTitle(outStyle.presetId);
        }
        if (outStyle == null) {
            return NexusBubbleEditorActivity.getPresetTitle(inStyle.presetId);
        }
        return NexusBubbleEditorActivity.getPresetTitle(outStyle.presetId)
                + " / "
                + NexusBubbleEditorActivity.getPresetTitle(inStyle.presetId);
    }

    private void handleDownloadQueueClick(UItem item, int position) {
        DownloadController controller = getDownloadController();
        DownloadQueuePolicy.QueueSummary summary = controller.getDownloadQueueSummary();
        if (summary.isEmpty()) {
            BulletinFactory.of(this).createSimpleBulletin(
                    R.raw.info,
                    LocaleController.getString(R.string.NexusDownloadQueueEmpty)
            ).show();
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), resourcesProvider);
        builder.setTitle(LocaleController.getString(R.string.NexusDownloadQueueTitle));
        builder.setMessage(formatDownloadQueueSubtitle());
        if (summary.hasRunningDownloads()) {
            builder.setPositiveButton(LocaleController.getString(R.string.NexusDownloadQueuePauseAll), (dialog, which) -> {
                controller.pauseAllDownloads();
                item.subtext = formatDownloadQueueSubtitle();
                if (listView != null && listView.adapter != null) {
                    listView.adapter.notifyItemChanged(position);
                }
                BulletinFactory.of(this).createSimpleBulletin(
                        R.raw.info,
                        LocaleController.getString(R.string.NexusDownloadQueuePausedNotice)
                ).show();
            });
        }
        if (summary.pausedCount > 0) {
            builder.setNeutralButton(LocaleController.getString(R.string.NexusDownloadQueueResumeAll), (dialog, which) -> {
                controller.resumeAllDownloads();
                item.subtext = formatDownloadQueueSubtitle();
                if (listView != null && listView.adapter != null) {
                    listView.adapter.notifyItemChanged(position);
                }
                BulletinFactory.of(this).createSimpleBulletin(
                        R.raw.info,
                        LocaleController.getString(R.string.NexusDownloadQueueResumedNotice)
                ).show();
            });
        }
        builder.setNegativeButton(LocaleController.getString(R.string.Close), null);
        showDialog(builder.create());
    }

    private CharSequence formatDownloadQueueSubtitle() {
        DownloadQueuePolicy.QueueSummary summary;
        try {
            summary = getDownloadController().getDownloadQueueSummary();
        } catch (Throwable ignored) {
            return LocaleController.getString(R.string.NexusDownloadQueueEmpty);
        }
        if (summary.isEmpty()) {
            return LocaleController.getString(R.string.NexusDownloadQueueEmpty);
        }
        if (summary.activeCount > 0 && summary.queuedCount > 0 && summary.pausedCount > 0) {
            return LocaleController.formatString(R.string.ProDownloadQueueHeaderAll, summary.activeCount, summary.queuedCount, summary.pausedCount);
        }
        if (summary.activeCount > 0 && summary.queuedCount > 0) {
            return LocaleController.formatString(R.string.ProDownloadQueueHeaderActiveQueued, summary.activeCount, summary.queuedCount);
        }
        if (summary.activeCount > 0 && summary.pausedCount > 0) {
            return LocaleController.formatString(R.string.ProDownloadQueueHeaderActivePaused, summary.activeCount, summary.pausedCount);
        }
        if (summary.queuedCount > 0 && summary.pausedCount > 0) {
            return LocaleController.formatString(R.string.ProDownloadQueueHeaderQueuedPaused, summary.queuedCount, summary.pausedCount);
        }
        if (summary.activeCount > 0) {
            return LocaleController.formatString(R.string.ProDownloadQueueHeaderActive, summary.activeCount);
        }
        if (summary.queuedCount > 0) {
            return LocaleController.formatString(R.string.ProDownloadQueueHeaderQueued, summary.queuedCount);
        }
        return LocaleController.formatString(R.string.ProDownloadQueueHeaderPaused, summary.pausedCount);
    }

    private static void setItemChecked(UItem item, View view, boolean checked) {
        item.setChecked(checked);
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(checked);
        }
    }

    @Override
    protected String getActionBarTitle() {
        return LocaleController.getString(category.titleRes);
    }

    @Override
    protected String getKey() {
        return "nexus_" + category.key;
    }
}
