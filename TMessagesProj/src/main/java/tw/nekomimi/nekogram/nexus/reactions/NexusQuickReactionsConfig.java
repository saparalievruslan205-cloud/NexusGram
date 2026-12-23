package tw.nekomimi.nekogram.nexus.reactions;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Isolated configuration storage for user-pinned quick reaction emojis.
 * Stored in {@value #PREFS_NAME}.
 */
public final class NexusQuickReactionsConfig {

    public static final String PREFS_NAME = "nexus_quick_reactions_config";
    public static final int MAX_PINNED_REACTIONS = 24;

    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_PINNED = "pinned_reactions_json";

    public static final List<ReactionEntry> DEFAULT_REACTIONS = Collections.unmodifiableList(Arrays.asList(
            ReactionEntry.ofEmoji("👍"),
            ReactionEntry.ofEmoji("❤"),
            ReactionEntry.ofEmoji("🔥"),
            ReactionEntry.ofEmoji("😁"),
            ReactionEntry.ofEmoji("👏"),
            ReactionEntry.ofEmoji("🥰"),
            ReactionEntry.ofEmoji("🤔")
    ));

    @NonNull
    public static String normalizeEmojiKey(@Nullable String emoticon) {
        if (emoticon == null) {
            return "";
        }
        return emoticon.replace("\uFE0F", "").trim();
    }

    private static final Object LOCK = new Object();

    @Nullable
    private static volatile Context loadedContext;
    private static volatile boolean loaded;

    private static volatile boolean enabled;
    private static volatile List<ReactionEntry> pinnedReactions = new ArrayList<>(DEFAULT_REACTIONS);

    public static final class ReactionEntry {
        @Nullable public final String emoticon;
        public final long documentId;

        private ReactionEntry(@Nullable String emoticon, long documentId) {
            this.emoticon = emoticon;
            this.documentId = documentId;
        }

        @NonNull
        public static ReactionEntry ofEmoji(@NonNull String emoticon) {
            return new ReactionEntry(emoticon, 0L);
        }

        @NonNull
        public static ReactionEntry ofCustomEmoji(long documentId) {
            return new ReactionEntry(null, documentId);
        }

        public boolean isCustom() {
            return documentId != 0L;
        }

        @NonNull
        public ReactionsLayoutInBubble.VisibleReaction toVisibleReaction() {
            if (isCustom()) {
                return ReactionsLayoutInBubble.VisibleReaction.fromCustomEmoji(documentId);
            }
            return ReactionsLayoutInBubble.VisibleReaction.fromEmojicon(emoticon != null ? emoticon : "");
        }

        @NonNull
        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                if (isCustom()) {
                    obj.put("docId", documentId);
                } else {
                    obj.put("emoji", emoticon != null ? emoticon : "");
                }
            } catch (Throwable ignored) {
            }
            return obj;
        }

        @Nullable
        public static ReactionEntry fromJson(@Nullable JSONObject obj) {
            if (obj == null) {
                return null;
            }
            long docId = obj.optLong("docId", 0L);
            if (docId != 0L) {
                return ofCustomEmoji(docId);
            }
            String emoji = obj.optString("emoji", "");
            if (!TextUtils.isEmpty(emoji)) {
                return ofEmoji(emoji);
            }
            return null;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ReactionEntry)) return false;
            ReactionEntry that = (ReactionEntry) o;
            if (documentId != that.documentId) return false;
            if (documentId != 0L) return true;
            return Objects.equals(normalizeEmojiKey(emoticon), normalizeEmojiKey(that.emoticon));
        }

        @Override
        public int hashCode() {
            return documentId != 0L
                    ? Objects.hash(documentId)
                    : Objects.hash(0L, normalizeEmojiKey(emoticon));
        }

        @NonNull
        @Override
        public String toString() {
            return isCustom() ? ("custom:" + documentId) : (emoticon != null ? emoticon : "");
        }
    }

    private NexusQuickReactionsConfig() {
    }

    public static boolean isEnabled() {
        ensureLoaded();
        return enabled;
    }

    public static void setEnabled(boolean value) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            enabled = value;
            if (value && pinnedReactions.isEmpty()) {
                pinnedReactions = new ArrayList<>(DEFAULT_REACTIONS);
            }
            persistLocked();
        }
    }

    @NonNull
    public static List<ReactionEntry> getPinnedReactions() {
        ensureLoaded();
        return Collections.unmodifiableList(new ArrayList<>(pinnedReactions));
    }

    public static void setPinnedReactions(@Nullable List<ReactionEntry> entries) {
        List<ReactionEntry> sanitized = sanitizeList(entries);
        synchronized (LOCK) {
            ensureLoadedLocked();
            pinnedReactions = sanitized;
            persistLocked();
        }
    }

    public static boolean addReaction(@NonNull ReactionEntry entry) {
        if (!entry.isCustom() && TextUtils.isEmpty(entry.emoticon)) {
            return false;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (pinnedReactions.contains(entry) || pinnedReactions.size() >= MAX_PINNED_REACTIONS) {
                return false;
            }
            List<ReactionEntry> updated = new ArrayList<>(pinnedReactions);
            updated.add(entry);
            pinnedReactions = updated;
            persistLocked();
            return true;
        }
    }

    public static boolean removeReaction(@NonNull ReactionEntry entry) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (!pinnedReactions.contains(entry)) {
                return false;
            }
            List<ReactionEntry> updated = new ArrayList<>(pinnedReactions);
            updated.remove(entry);
            pinnedReactions = updated;
            persistLocked();
            return true;
        }
    }

    public static boolean contains(@NonNull ReactionEntry entry) {
        ensureLoaded();
        return pinnedReactions.contains(entry);
    }

    public static int indexOf(@NonNull ReactionEntry entry) {
        ensureLoaded();
        return pinnedReactions.indexOf(entry);
    }

    public static void resetToDefaults() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            enabled = false;
            pinnedReactions = new ArrayList<>(DEFAULT_REACTIONS);
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().clear().apply();
            }
        }
    }

    public static void resetCacheForTesting() {
        synchronized (LOCK) {
            loaded = false;
            loadedContext = null;
            enabled = false;
            pinnedReactions = new ArrayList<>(DEFAULT_REACTIONS);
        }
    }

    @NonNull
    private static List<ReactionEntry> sanitizeList(@Nullable List<ReactionEntry> input) {
        List<ReactionEntry> result = new ArrayList<>();
        if (input == null) {
            return result;
        }
        for (ReactionEntry entry : input) {
            if (entry == null) {
                continue;
            }
            if (!entry.isCustom() && TextUtils.isEmpty(entry.emoticon)) {
                continue;
            }
            if (!result.contains(entry)) {
                result.add(entry);
                if (result.size() >= MAX_PINNED_REACTIONS) {
                    break;
                }
            }
        }
        return result;
    }

    private static void ensureLoaded() {
        Context ctx = ApplicationLoader.applicationContext;
        if (loaded && ctx == loadedContext) {
            return;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
        }
    }

    private static void ensureLoadedLocked() {
        Context ctx = ApplicationLoader.applicationContext;
        if (loaded && ctx == loadedContext) {
            return;
        }
        boolean nextEnabled = false;
        List<ReactionEntry> nextList = new ArrayList<>(DEFAULT_REACTIONS);
        SharedPreferences prefs = getPreferences();
        if (prefs != null) {
            nextEnabled = prefs.getBoolean(KEY_ENABLED, false);
            if (prefs.contains(KEY_PINNED)) {
                String raw = prefs.getString(KEY_PINNED, "");
                nextList = decodeList(raw);
            }
        }
        enabled = nextEnabled;
        pinnedReactions = nextList;
        loadedContext = ctx;
        loaded = true;
    }

    private static void persistLocked() {
        SharedPreferences prefs = getPreferences();
        if (prefs == null) {
            return;
        }
        prefs.edit()
                .putBoolean(KEY_ENABLED, enabled)
                .putString(KEY_PINNED, encodeList(pinnedReactions))
                .apply();
    }

    @NonNull
    private static String encodeList(@NonNull List<ReactionEntry> list) {
        JSONArray arr = new JSONArray();
        for (ReactionEntry entry : list) {
            arr.put(entry.toJson());
        }
        return arr.toString();
    }

    @NonNull
    private static List<ReactionEntry> decodeList(@Nullable String raw) {
        List<ReactionEntry> result = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) {
            return result;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length() && result.size() < MAX_PINNED_REACTIONS; i++) {
                ReactionEntry entry = ReactionEntry.fromJson(arr.optJSONObject(i));
                if (entry != null && !result.contains(entry)) {
                    result.add(entry);
                }
            }
        } catch (Throwable e) {
            FileLog.e("NexusQuickReactionsConfig decodeList failed", e);
        }
        return result;
    }

    @Nullable
    private static SharedPreferences getPreferences() {
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) {
            return null;
        }
        try {
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
