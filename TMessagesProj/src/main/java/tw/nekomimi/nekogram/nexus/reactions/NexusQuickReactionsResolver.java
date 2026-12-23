package tw.nekomimi.nekogram.nexus.reactions;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure, stateless resolver that adapts user-pinned quick reactions to unrestricted chats,
 * restricted channels/groups ({@code TL_chatReactionsSome}), and {@code hitLimit} messages
 * without ever mutating the user's saved pinned list.
 */
public final class NexusQuickReactionsResolver {

    private NexusQuickReactionsResolver() {
    }

    @NonNull
    private static String reactionKey(@NonNull ReactionsLayoutInBubble.VisibleReaction vr) {
        if (vr.documentId != 0L) {
            return "custom:" + vr.documentId;
        }
        return "emoji:" + NexusQuickReactionsConfig.normalizeEmojiKey(vr.emojicon);
    }

    @NonNull
    private static String entryKey(@NonNull NexusQuickReactionsConfig.ReactionEntry entry) {
        if (entry.isCustom()) {
            return "custom:" + entry.documentId;
        }
        return "emoji:" + NexusQuickReactionsConfig.normalizeEmojiKey(entry.emoticon);
    }

    @NonNull
    public static List<ReactionsLayoutInBubble.VisibleReaction> resolveForUnrestrictedChat(
            @NonNull List<ReactionsLayoutInBubble.VisibleReaction> baseList,
            @NonNull List<NexusQuickReactionsConfig.ReactionEntry> pinned,
            boolean includeStarFirst,
            boolean allowCustomEmoji,
            boolean isPremium,
            @Nullable Set<String> enabledStandardEmojis,
            @Nullable Set<String> premiumOnlyStandardEmojis) {
        List<ReactionsLayoutInBubble.VisibleReaction> result = new ArrayList<>(baseList.size() + pinned.size());
        Set<String> seenKeys = new HashSet<>();

        Map<String, String> enabledCanonical = null;
        if (enabledStandardEmojis != null) {
            enabledCanonical = new HashMap<>(enabledStandardEmojis.size());
            for (String e : enabledStandardEmojis) {
                if (e != null && !e.isEmpty()) {
                    enabledCanonical.put(NexusQuickReactionsConfig.normalizeEmojiKey(e), e);
                }
            }
        }
        Set<String> premiumNormalized = null;
        if (premiumOnlyStandardEmojis != null) {
            premiumNormalized = new HashSet<>(premiumOnlyStandardEmojis.size());
            for (String e : premiumOnlyStandardEmojis) {
                if (e != null && !e.isEmpty()) {
                    premiumNormalized.add(NexusQuickReactionsConfig.normalizeEmojiKey(e));
                }
            }
        }
        Map<String, ReactionsLayoutInBubble.VisibleReaction> baseCanonical = new HashMap<>();
        for (ReactionsLayoutInBubble.VisibleReaction vr : baseList) {
            if (vr != null && !vr.isStar && vr.documentId == 0L && vr.emojicon != null && !vr.emojicon.isEmpty()) {
                baseCanonical.putIfAbsent(NexusQuickReactionsConfig.normalizeEmojiKey(vr.emojicon), vr);
            }
        }

        if (includeStarFirst) {
            result.add(ReactionsLayoutInBubble.VisibleReaction.asStar());
        }

        for (NexusQuickReactionsConfig.ReactionEntry entry : pinned) {
            if (entry == null) {
                continue;
            }
            ReactionsLayoutInBubble.VisibleReaction vr;
            if (entry.isCustom()) {
                if (!allowCustomEmoji || !isPremium) {
                    continue;
                }
                vr = entry.toVisibleReaction();
            } else {
                String emoji = entry.emoticon;
                if (emoji == null || emoji.isEmpty()) {
                    continue;
                }
                String norm = NexusQuickReactionsConfig.normalizeEmojiKey(emoji);
                if (norm.isEmpty()) {
                    continue;
                }
                if (enabledCanonical != null && !enabledCanonical.containsKey(norm)) {
                    continue;
                }
                if (!isPremium && premiumNormalized != null && premiumNormalized.contains(norm)) {
                    continue;
                }
                if (enabledCanonical != null) {
                    vr = ReactionsLayoutInBubble.VisibleReaction.fromEmojicon(enabledCanonical.get(norm));
                } else {
                    ReactionsLayoutInBubble.VisibleReaction fromBase = baseCanonical.get(norm);
                    vr = fromBase != null ? fromBase : entry.toVisibleReaction();
                }
            }
            if (seenKeys.add(reactionKey(vr))) {
                result.add(vr);
            }
        }

        for (ReactionsLayoutInBubble.VisibleReaction vr : baseList) {
            if (vr == null || vr.isStar) {
                continue;
            }
            if (seenKeys.add(reactionKey(vr))) {
                result.add(vr);
            }
        }

        return result;
    }

    @NonNull
    public static List<ReactionsLayoutInBubble.VisibleReaction> resolveForRestrictedList(
            @NonNull List<ReactionsLayoutInBubble.VisibleReaction> chatAllowedList,
            @NonNull List<NexusQuickReactionsConfig.ReactionEntry> pinned,
            boolean includeStarFirst) {
        List<ReactionsLayoutInBubble.VisibleReaction> result = new ArrayList<>(chatAllowedList.size());
        Map<String, ReactionsLayoutInBubble.VisibleReaction> allowedByKey = new HashMap<>(chatAllowedList.size());
        for (ReactionsLayoutInBubble.VisibleReaction vr : chatAllowedList) {
            if (vr != null && !vr.isStar) {
                allowedByKey.putIfAbsent(reactionKey(vr), vr);
            }
        }

        if (includeStarFirst) {
            result.add(ReactionsLayoutInBubble.VisibleReaction.asStar());
        }

        Set<String> seenKeys = new HashSet<>();
        // Pass 1: matching pinned reactions in exact user order
        for (NexusQuickReactionsConfig.ReactionEntry entry : pinned) {
            if (entry == null) {
                continue;
            }
            String key = entryKey(entry);
            ReactionsLayoutInBubble.VisibleReaction canonical = allowedByKey.get(key);
            if (canonical != null && seenKeys.add(key)) {
                result.add(canonical);
            }
        }

        // Pass 2: remaining allowed channel/message reactions as substitutes in native order
        for (ReactionsLayoutInBubble.VisibleReaction vr : chatAllowedList) {
            if (vr == null || vr.isStar) {
                continue;
            }
            if (seenKeys.add(reactionKey(vr))) {
                result.add(vr);
            }
        }

        return result;
    }
}
