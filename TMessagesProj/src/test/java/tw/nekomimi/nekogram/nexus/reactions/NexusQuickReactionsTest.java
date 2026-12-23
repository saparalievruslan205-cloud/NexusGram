package tw.nekomimi.nekogram.nexus.reactions;

import android.app.Application;
import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class)
public class NexusQuickReactionsTest {

    @Before
    public void setUp() {
        Application app = RuntimeEnvironment.getApplication();
        ApplicationLoader.applicationContext = app;
        app.getSharedPreferences(NexusQuickReactionsConfig.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit();
        NexusQuickReactionsConfig.resetCacheForTesting();
    }

    @After
    public void tearDown() {
        NexusQuickReactionsConfig.resetToDefaults();
        NexusQuickReactionsConfig.resetCacheForTesting();
    }

    @Test
    public void config_persistsSeedsDefaultsDeduplicatesCapsAndResets() {
        assertFalse(NexusQuickReactionsConfig.isEnabled());
        assertEquals(NexusQuickReactionsConfig.DEFAULT_REACTIONS, NexusQuickReactionsConfig.getPinnedReactions());

        NexusQuickReactionsConfig.setPinnedReactions(Collections.emptyList());
        assertTrue(NexusQuickReactionsConfig.getPinnedReactions().isEmpty());

        NexusQuickReactionsConfig.setEnabled(true);
        assertTrue(NexusQuickReactionsConfig.isEnabled());
        assertEquals(NexusQuickReactionsConfig.DEFAULT_REACTIONS, NexusQuickReactionsConfig.getPinnedReactions());

        List<NexusQuickReactionsConfig.ReactionEntry> many = new ArrayList<>();
        many.add(NexusQuickReactionsConfig.ReactionEntry.ofEmoji("🔥"));
        many.add(NexusQuickReactionsConfig.ReactionEntry.ofEmoji("🔥"));
        many.add(NexusQuickReactionsConfig.ReactionEntry.ofCustomEmoji(123456L));
        many.add(NexusQuickReactionsConfig.ReactionEntry.ofCustomEmoji(123456L));
        for (int i = 0; i < 40; i++) {
            many.add(NexusQuickReactionsConfig.ReactionEntry.ofCustomEmoji(1000L + i));
        }
        NexusQuickReactionsConfig.setPinnedReactions(many);

        List<NexusQuickReactionsConfig.ReactionEntry> saved = NexusQuickReactionsConfig.getPinnedReactions();
        assertEquals(NexusQuickReactionsConfig.MAX_PINNED_REACTIONS, saved.size());
        assertEquals(NexusQuickReactionsConfig.ReactionEntry.ofEmoji("🔥"), saved.get(0));
        assertEquals(NexusQuickReactionsConfig.ReactionEntry.ofCustomEmoji(123456L), saved.get(1));
        assertFalse(NexusQuickReactionsConfig.addReaction(NexusQuickReactionsConfig.ReactionEntry.ofEmoji("😍")));

        NexusQuickReactionsConfig.resetCacheForTesting();
        assertTrue(NexusQuickReactionsConfig.isEnabled());
        assertEquals(NexusQuickReactionsConfig.MAX_PINNED_REACTIONS, NexusQuickReactionsConfig.getPinnedReactions().size());
        assertEquals(NexusQuickReactionsConfig.ReactionEntry.ofEmoji("🔥"), NexusQuickReactionsConfig.getPinnedReactions().get(0));

        NexusQuickReactionsConfig.resetToDefaults();
        assertFalse(NexusQuickReactionsConfig.isEnabled());
        assertEquals(NexusQuickReactionsConfig.DEFAULT_REACTIONS, NexusQuickReactionsConfig.getPinnedReactions());
    }

    @Test
    public void resolveForUnrestrictedChat_ordersPinnedFirstFiltersCustomAndPremiumAndKeepsStarFirst() {
        List<ReactionsLayoutInBubble.VisibleReaction> base = Arrays.asList(
                ReactionsLayoutInBubble.VisibleReaction.asStar(),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("👍"),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("👎"),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("🔥")
        );
        List<NexusQuickReactionsConfig.ReactionEntry> pinned = Arrays.asList(
                NexusQuickReactionsConfig.ReactionEntry.ofEmoji("❤️"),
                NexusQuickReactionsConfig.ReactionEntry.ofCustomEmoji(999L),
                NexusQuickReactionsConfig.ReactionEntry.ofEmoji("💎"),
                NexusQuickReactionsConfig.ReactionEntry.ofEmoji("🔥")
        );
        Set<String> enabled = new HashSet<>(Arrays.asList("👍", "👎", "🔥", "❤️", "💎"));
        Set<String> premiumOnly = Collections.singleton("💎");

        // Non-premium: star at 0, drops custom 999L and premium-only 💎
        List<ReactionsLayoutInBubble.VisibleReaction> nonPrem = NexusQuickReactionsResolver.resolveForUnrestrictedChat(
                base, pinned, true, true, false, enabled, premiumOnly);
        assertEquals(5, nonPrem.size());
        assertTrue(nonPrem.get(0).isStar);
        assertEquals("❤️", nonPrem.get(1).emojicon);
        assertEquals("🔥", nonPrem.get(2).emojicon);
        assertEquals("👍", nonPrem.get(3).emojicon);
        assertEquals("👎", nonPrem.get(4).emojicon);

        // Premium with allowCustom=false: keeps 💎, drops custom 999L
        List<ReactionsLayoutInBubble.VisibleReaction> premNoCustom = NexusQuickReactionsResolver.resolveForUnrestrictedChat(
                base, pinned, false, false, true, enabled, premiumOnly);
        assertEquals(5, premNoCustom.size());
        assertEquals("❤️", premNoCustom.get(0).emojicon);
        assertEquals("💎", premNoCustom.get(1).emojicon);
        assertEquals("🔥", premNoCustom.get(2).emojicon);
        assertEquals("👍", premNoCustom.get(3).emojicon);
        assertEquals("👎", premNoCustom.get(4).emojicon);

        // Premium with allowCustom=true: keeps all pinned in exact order
        List<ReactionsLayoutInBubble.VisibleReaction> premCustom = NexusQuickReactionsResolver.resolveForUnrestrictedChat(
                base, pinned, false, true, true, enabled, premiumOnly);
        assertEquals(6, premCustom.size());
        assertEquals("❤️", premCustom.get(0).emojicon);
        assertEquals(999L, premCustom.get(1).documentId);
        assertEquals("💎", premCustom.get(2).emojicon);
        assertEquals("🔥", premCustom.get(3).emojicon);
    }

    @Test
    public void resolveForRestrictedList_adaptsPartialZeroOverlapHitLimitWithoutMutatingPinned() {
        List<NexusQuickReactionsConfig.ReactionEntry> pinned = Arrays.asList(
                NexusQuickReactionsConfig.ReactionEntry.ofEmoji("❤️"),
                NexusQuickReactionsConfig.ReactionEntry.ofEmoji("😂"),
                NexusQuickReactionsConfig.ReactionEntry.ofEmoji("🔥"),
                NexusQuickReactionsConfig.ReactionEntry.ofEmoji("👍")
        );
        NexusQuickReactionsConfig.setPinnedReactions(pinned);

        // Partial overlap channel
        List<ReactionsLayoutInBubble.VisibleReaction> channelPartial = Arrays.asList(
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("👎"),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("🤡"),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("🔥"),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("👍")
        );
        List<ReactionsLayoutInBubble.VisibleReaction> adaptedPartial =
                NexusQuickReactionsResolver.resolveForRestrictedList(channelPartial, NexusQuickReactionsConfig.getPinnedReactions(), false);
        assertEquals(Arrays.asList("🔥", "👍", "👎", "🤡"), extractEmojis(adaptedPartial));

        // Zero overlap channel
        List<ReactionsLayoutInBubble.VisibleReaction> channelZero = Arrays.asList(
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("🤡"),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("💩")
        );
        List<ReactionsLayoutInBubble.VisibleReaction> adaptedZero =
                NexusQuickReactionsResolver.resolveForRestrictedList(channelZero, NexusQuickReactionsConfig.getPinnedReactions(), false);
        assertEquals(Arrays.asList("🤡", "💩"), extractEmojis(adaptedZero));

        // hitLimit with paid star reaction enabled
        List<ReactionsLayoutInBubble.VisibleReaction> hitLimitWithStar = Arrays.asList(
                ReactionsLayoutInBubble.VisibleReaction.asStar(),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("💩"),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("👍"),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("❤️")
        );
        List<ReactionsLayoutInBubble.VisibleReaction> adaptedHitLimit =
                NexusQuickReactionsResolver.resolveForRestrictedList(hitLimitWithStar, NexusQuickReactionsConfig.getPinnedReactions(), true);
        assertEquals(4, adaptedHitLimit.size());
        assertTrue(adaptedHitLimit.get(0).isStar);
        assertEquals("❤️", adaptedHitLimit.get(1).emojicon);
        assertEquals("👍", adaptedHitLimit.get(2).emojicon);
        assertEquals("💩", adaptedHitLimit.get(3).emojicon);

        // Exiting restricted channel: saved list is untouched and unrestricted chat restores full pinned order
        assertEquals(pinned, NexusQuickReactionsConfig.getPinnedReactions());
        List<ReactionsLayoutInBubble.VisibleReaction> normalChat = Arrays.asList(
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("👍"),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("👎")
        );
        List<ReactionsLayoutInBubble.VisibleReaction> restored =
                NexusQuickReactionsResolver.resolveForUnrestrictedChat(
                        normalChat, NexusQuickReactionsConfig.getPinnedReactions(), false, false, false, null, null);
        assertEquals(Arrays.asList("❤️", "😂", "🔥", "👍", "👎"), extractEmojis(restored));
    }

    @Test
    public void variationSelectorHeartMatchesCanonicalServerEmoji() {
        NexusQuickReactionsConfig.ReactionEntry withVs = NexusQuickReactionsConfig.ReactionEntry.ofEmoji("❤️");
        NexusQuickReactionsConfig.ReactionEntry withoutVs = NexusQuickReactionsConfig.ReactionEntry.ofEmoji("❤");
        assertEquals(withVs, withoutVs);
        assertEquals(withVs.hashCode(), withoutVs.hashCode());

        NexusQuickReactionsConfig.setPinnedReactions(Arrays.asList(withVs, withoutVs, NexusQuickReactionsConfig.ReactionEntry.ofEmoji("👍")));
        assertEquals(2, NexusQuickReactionsConfig.getPinnedReactions().size());

        List<ReactionsLayoutInBubble.VisibleReaction> base = Arrays.asList(
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("👍"),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("❤")
        );
        Set<String> enabled = new HashSet<>(Arrays.asList("👍", "❤"));
        List<ReactionsLayoutInBubble.VisibleReaction> resolved =
                NexusQuickReactionsResolver.resolveForUnrestrictedChat(
                        base, Collections.singletonList(withVs), false, false, false, enabled, Collections.emptySet());
        assertEquals(Arrays.asList("❤", "👍"), extractEmojis(resolved));

        List<ReactionsLayoutInBubble.VisibleReaction> restricted = Arrays.asList(
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("👎"),
                ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("❤")
        );
        List<ReactionsLayoutInBubble.VisibleReaction> adapted =
                NexusQuickReactionsResolver.resolveForRestrictedList(restricted, Collections.singletonList(withVs), false);
        assertEquals(Arrays.asList("❤", "👎"), extractEmojis(adapted));
    }

    private static List<String> extractEmojis(List<ReactionsLayoutInBubble.VisibleReaction> list) {
        List<String> out = new ArrayList<>(list.size());
        for (ReactionsLayoutInBubble.VisibleReaction vr : list) {
            out.add(vr.emojicon);
        }
        return out;
    }
}
