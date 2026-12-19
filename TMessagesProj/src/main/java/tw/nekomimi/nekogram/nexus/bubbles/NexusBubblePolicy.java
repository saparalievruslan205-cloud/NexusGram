package tw.nekomimi.nekogram.nexus.bubbles;

import org.telegram.messenger.MessageObject;

/**
 * Strict eligibility rules deciding when a message cell may render a custom Nexus bubble.
 * Photos, videos, GIFs, albums, stories, round videos, stickers, polls, and rich cards
 * always keep stock Telegram rendering so media corners and overlays never clip or protrude.
 */
public final class NexusBubblePolicy {

    private NexusBubblePolicy() {
    }

    /**
     * Returns true only for clean non-media bubble message types.
     */
    public static boolean isEligibleMessageType(int messageType) {
        switch (messageType) {
            case MessageObject.TYPE_TEXT:
            case MessageObject.TYPE_VOICE:
            case MessageObject.TYPE_MUSIC:
            case MessageObject.TYPE_FILE:
            case MessageObject.TYPE_CONTACT:
            case MessageObject.TYPE_PHONE_CALL:
                return true;
            default:
                return false;
        }
    }

    /**
     * Evaluates whether a chat message cell may use a custom Nexus bubble background.
     * Note: Telegram reuses {@code TYPE_MEDIA} on text messages that join below, and clears
     * {@code mediaBackground} on captioned photos, so callers must pass both the message type
     * and layout flags rather than checking {@code MessageDrawable} type alone.
     */
    public static boolean shouldUseCustomBubble(
            int messageType,
            boolean isOut,
            boolean mediaBackground,
            boolean isMedia,
            boolean inMessagesGroup,
            boolean hasGroupPosition,
            boolean drawPkPass,
            boolean hasRichCardPreview,
            boolean compactLayout,
            boolean drawWithoutBackground,
            boolean hasUnsupportedBlocks
    ) {
        return shouldUseCustomBubble(
                messageType,
                isOut,
                mediaBackground,
                isMedia,
                inMessagesGroup,
                hasGroupPosition,
                drawPkPass,
                hasRichCardPreview,
                compactLayout,
                drawWithoutBackground,
                hasUnsupportedBlocks,
                false,
                false
        );
    }

    public static boolean shouldUseCustomBubble(
            int messageType,
            boolean isOut,
            boolean mediaBackground,
            boolean isMedia,
            boolean inMessagesGroup,
            boolean hasGroupPosition,
            boolean drawPkPass,
            boolean hasRichCardPreview,
            boolean compactLayout,
            boolean drawWithoutBackground,
            boolean hasUnsupportedBlocks,
            boolean hasMediaAttachmentOrPreview,
            boolean isSponsoredOrService
    ) {
        if (!NexusBubbleConfig.isEnabled()) {
            return false;
        }
        if (compactLayout
                || drawWithoutBackground
                || mediaBackground
                || isMedia
                || inMessagesGroup
                || hasGroupPosition
                || drawPkPass
                || hasRichCardPreview
                || hasUnsupportedBlocks
                || hasMediaAttachmentOrPreview
                || isSponsoredOrService) {
            return false;
        }
        if (!isEligibleMessageType(messageType)) {
            return false;
        }
        return NexusBubbleConfig.getActiveStyle(isOut) != null;
    }

    /**
     * Evaluates whether a captioned photo/video/GIF/album bubble may render the active Nexus
     * bubble fill and strictly inner-clipped adaptive border on Telegram's stock rounded path
     * (keeping photo corners flush with zero sculpted ears/protrusions).
     */
    public static boolean shouldUseCustomMediaCaptionBubble(
            int messageType,
            boolean isOut,
            boolean mediaBackground,
            boolean hasBackground,
            boolean hasMediaOrGroup,
            boolean drawPkPass,
            boolean hasRichCardPreview,
            boolean compactLayout,
            boolean drawWithoutBackground,
            boolean hasUnsupportedBlocks,
            boolean isStickerOrRoundOrStory,
            boolean isSponsoredOrService
    ) {
        if (!NexusBubbleConfig.isEnabled()) {
            return false;
        }
        if (compactLayout
                || drawWithoutBackground
                || mediaBackground
                || !hasBackground
                || !hasMediaOrGroup
                || drawPkPass
                || hasRichCardPreview
                || hasUnsupportedBlocks
                || isStickerOrRoundOrStory
                || isSponsoredOrService) {
            return false;
        }
        switch (messageType) {
            case MessageObject.TYPE_STICKER:
            case MessageObject.TYPE_ANIMATED_STICKER:
            case MessageObject.TYPE_EMOJIS:
            case MessageObject.TYPE_ROUND_VIDEO:
            case MessageObject.TYPE_STORY:
                return false;
            default:
                break;
        }
        return NexusBubbleConfig.getActiveStyle(isOut) != null;
    }

    /**
     * Evaluates whether a media cell (photo, video, GIF, album tile) should receive a strictly
     * inner-clipped adaptive border matching the active Nexus bubble style.
     */
    public static boolean shouldDrawAdaptiveMediaBorder(
            int messageType,
            boolean isOut,
            boolean drawPhotoImage,
            boolean drawPkPass,
            boolean hasRichCardPreview,
            boolean drawWithoutBackground,
            boolean isStickerOrRoundOrStory,
            boolean isSponsoredOrService
    ) {
        if (!NexusBubbleConfig.isEnabled()) {
            return false;
        }
        if (!drawPhotoImage
                || drawWithoutBackground
                || drawPkPass
                || hasRichCardPreview
                || isStickerOrRoundOrStory
                || isSponsoredOrService) {
            return false;
        }
        switch (messageType) {
            case MessageObject.TYPE_CONTACT:
            case MessageObject.TYPE_STICKER:
            case MessageObject.TYPE_ANIMATED_STICKER:
            case MessageObject.TYPE_EMOJIS:
            case MessageObject.TYPE_ROUND_VIDEO:
            case MessageObject.TYPE_STORY:
                return false;
            default:
                break;
        }
        return NexusBubbleConfig.getActiveStyle(isOut) != null;
    }
}
