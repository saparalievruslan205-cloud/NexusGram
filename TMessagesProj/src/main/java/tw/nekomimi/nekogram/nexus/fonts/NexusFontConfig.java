package tw.nekomimi.nekogram.nexus.fonts;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Isolated configuration store for Nexus Font Studio.
 * Uses dedicated {@link SharedPreferences} ({@value #PREFS_NAME}) and stores imported
 * font families under {@code <filesDir>/nexus_fonts/<id>/}.
 */
public final class NexusFontConfig {

    public static final String PREFS_NAME = "nexus_font_config";
    public static final String FONTS_DIR_NAME = "nexus_fonts";

    private static final String KEY_ACTIVE_ID = "active_font_id";
    private static final String KEY_CUSTOM_FONTS = "custom_fonts_json";
    private static final String KEY_APPLY_MONOSPACE = "apply_to_monospace";

    public static final String BUILTIN_PREFIX = "builtin:";
    public static final String CUSTOM_PREFIX = "custom:";

    public enum FontCategory {
        CLASSIC,
        GAMING_PIXEL,
        CYBER_SCIFI,
        FANTASY_RPG,
        STYLIZED
    }

    public enum BuiltInFont {
        SYSTEM("builtin:system", FontCategory.CLASSIC, null, null, null, null),
        ROBOTO_CLASSIC("builtin:roboto", FontCategory.CLASSIC, "sans-serif", null, null, null),
        ROBOTO_LIGHT("builtin:roboto_light", FontCategory.CLASSIC, "sans-serif-light", null, null, null),
        ROBOTO_CONDENSED("builtin:roboto_condensed", FontCategory.CLASSIC, "sans-serif-condensed", null, null, null),
        SERIF_CLASSIC("builtin:serif", FontCategory.CLASSIC, "serif", null, null, null),
        MERRIWEATHER("builtin:merriweather", FontCategory.CLASSIC, null, "fonts/mw_bold.ttf", "fonts/mw_bolditalic.ttf", null),
        MONOSPACE_CLASSIC("builtin:monospace", FontCategory.CLASSIC, "monospace", null, null, null),
        ROBOTO_MONO("builtin:roboto_mono", FontCategory.CLASSIC, null, "fonts/rmono_var.ttf", null, null),
        CASUAL("builtin:casual", FontCategory.CLASSIC, "casual", null, null, null),
        CURSIVE("builtin:cursive", FontCategory.CLASSIC, "cursive", null, null, null),
        SMALLCAPS("builtin:smallcaps", FontCategory.CLASSIC, "sans-serif-smallcaps", null, null, null),

        // Games & Pixel (verified full Cyrillic + Latin + Yo)
        MONOCRAFT("builtin:monocraft", FontCategory.GAMING_PIXEL, null, "fonts/nexus_monocraft.ttf", null, "fonts/nexus_monocraft_bold.ttf"),
        PRESS_START_2P("builtin:press_start_2p", FontCategory.GAMING_PIXEL, null, "fonts/nexus_press_start.ttf", null, null),
        HANDJET("builtin:handjet", FontCategory.GAMING_PIXEL, null, "fonts/nexus_handjet.ttf", null, null),

        // Cyberpunk & Sci-Fi
        TEKTUR("builtin:tektur", FontCategory.CYBER_SCIFI, null, "fonts/nexus_tektur.ttf", null, null),
        RUSSO_ONE("builtin:russo_one", FontCategory.CYBER_SCIFI, null, "fonts/nexus_russo.ttf", null, null),
        KELLY_SLAB("builtin:kelly_slab", FontCategory.CYBER_SCIFI, null, "fonts/nexus_kelly_slab.ttf", null, null),
        PLAY("builtin:play", FontCategory.CYBER_SCIFI, null, "fonts/nexus_play.ttf", null, null),
        JURA("builtin:jura", FontCategory.CYBER_SCIFI, null, "fonts/nexus_jura.ttf", null, null),
        EXO_2("builtin:exo_2", FontCategory.CYBER_SCIFI, null, "fonts/nexus_exo2.ttf", null, null),

        // Fantasy & RPG
        PHILOSOPHER("builtin:philosopher", FontCategory.FANTASY_RPG, null, "fonts/nexus_philosopher.ttf", null, "fonts/nexus_philosopher_bold.ttf"),
        UNDERDOG("builtin:underdog", FontCategory.FANTASY_RPG, null, "fonts/nexus_underdog.ttf", null, null),
        KURALE("builtin:kurale", FontCategory.FANTASY_RPG, null, "fonts/nexus_kurale.ttf", null, null),
        FORUM("builtin:forum", FontCategory.FANTASY_RPG, null, "fonts/nexus_forum.ttf", null, null),

        // Stylized & Handwritten
        COMFORTAA("builtin:comfortaa", FontCategory.STYLIZED, null, "fonts/nexus_comfortaa.ttf", null, null),
        RUBIK_GLITCH("builtin:rubik_glitch", FontCategory.STYLIZED, null, "fonts/nexus_rubik_glitch.ttf", null, null),
        RUBIK_BUBBLES("builtin:rubik_bubbles", FontCategory.STYLIZED, null, "fonts/nexus_rubik_bubbles.ttf", null, null),
        CAVEAT("builtin:caveat", FontCategory.STYLIZED, null, "fonts/nexus_caveat.ttf", null, null),
        NEUCHA("builtin:neucha", FontCategory.STYLIZED, null, "fonts/nexus_neucha.ttf", null, null),
        JETBRAINS_MONO("builtin:jetbrains_mono", FontCategory.STYLIZED, null, "fonts/nexus_jetbrains_mono.ttf", null, null),
        PACIFICO("builtin:pacifico", FontCategory.STYLIZED, null, "fonts/nexus_pacifico.ttf", null, null);

        public final String id;
        @NonNull public final FontCategory category;
        @Nullable public final String systemFamily;
        @Nullable public final String assetRegularPath;
        @Nullable public final String assetItalicPath;
        @Nullable public final String assetBoldPath;

        BuiltInFont(
                @NonNull String id,
                @NonNull FontCategory category,
                @Nullable String systemFamily,
                @Nullable String assetRegularPath,
                @Nullable String assetItalicPath,
                @Nullable String assetBoldPath) {
            this.id = id;
            this.category = category;
            this.systemFamily = systemFamily;
            this.assetRegularPath = assetRegularPath;
            this.assetItalicPath = assetItalicPath;
            this.assetBoldPath = assetBoldPath;
        }

        public boolean isAssetFont() {
            return assetRegularPath != null;
        }

        @Nullable
        public static BuiltInFont fromId(@Nullable String id) {
            if (id == null) {
                return null;
            }
            for (BuiltInFont f : values()) {
                if (f.id.equals(id)) {
                    return f;
                }
            }
            return null;
        }
    }

    public static final class CustomFontEntry {
        @NonNull public final String id;
        @NonNull public final String displayName;
        @NonNull public final String regularPath;
        @Nullable public final String boldPath;
        @Nullable public final String italicPath;
        @Nullable public final String boldItalicPath;
        public final long importedAt;

        public CustomFontEntry(
                @NonNull String id,
                @NonNull String displayName,
                @NonNull String regularPath,
                @Nullable String boldPath,
                @Nullable String italicPath,
                @Nullable String boldItalicPath,
                long importedAt) {
            this.id = id;
            this.displayName = displayName;
            this.regularPath = regularPath;
            this.boldPath = boldPath;
            this.italicPath = italicPath;
            this.boldItalicPath = boldItalicPath;
            this.importedAt = importedAt;
        }

        @NonNull
        public CustomFontEntry withDisplayName(@NonNull String newName) {
            return new CustomFontEntry(id, newName, regularPath, boldPath, italicPath, boldItalicPath, importedAt);
        }

        public int weightCount() {
            int c = 1;
            if (!TextUtils.isEmpty(boldPath)) c++;
            if (!TextUtils.isEmpty(italicPath)) c++;
            if (!TextUtils.isEmpty(boldItalicPath)) c++;
            return c;
        }

        @NonNull
        JSONObject toJson() throws Exception {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("name", displayName);
            obj.put("regular", regularPath);
            if (!TextUtils.isEmpty(boldPath)) obj.put("bold", boldPath);
            if (!TextUtils.isEmpty(italicPath)) obj.put("italic", italicPath);
            if (!TextUtils.isEmpty(boldItalicPath)) obj.put("boldItalic", boldItalicPath);
            obj.put("importedAt", importedAt);
            return obj;
        }

        @Nullable
        static CustomFontEntry fromJson(@NonNull JSONObject obj) {
            String id = obj.optString("id", null);
            String name = obj.optString("name", null);
            String regular = obj.optString("regular", null);
            if (TextUtils.isEmpty(id) || TextUtils.isEmpty(name) || TextUtils.isEmpty(regular)) {
                return null;
            }
            return new CustomFontEntry(
                    id,
                    name,
                    regular,
                    emptyToNull(obj.optString("bold", null)),
                    emptyToNull(obj.optString("italic", null)),
                    emptyToNull(obj.optString("boldItalic", null)),
                    obj.optLong("importedAt", 0L)
            );
        }

        @Nullable
        private static String emptyToNull(@Nullable String s) {
            return (s == null || s.isEmpty()) ? null : s;
        }
    }

    private static final Object LOCK = new Object();
    private static final AtomicInteger FONT_VERSION = new AtomicInteger(1);

    @Nullable
    private static volatile Context loadedContext;
    private static volatile boolean loaded;

    @NonNull
    private static volatile String activeFontId = BuiltInFont.SYSTEM.id;
    private static volatile boolean applyToMonospace = false;
    private static final List<CustomFontEntry> customFonts = new ArrayList<>();

    private NexusFontConfig() {
    }

    public static int getFontVersion() {
        return FONT_VERSION.get();
    }

    @NonNull
    public static File getFontsStorageDir() {
        File root = ApplicationLoader.getFilesDirFixed();
        return new File(root, FONTS_DIR_NAME);
    }

    @NonNull
    public static String getActiveFontId() {
        if (!ensureLoaded()) {
            return BuiltInFont.SYSTEM.id;
        }
        return activeFontId;
    }

    @Nullable
    public static BuiltInFont getActiveBuiltInFont() {
        return BuiltInFont.fromId(getActiveFontId());
    }

    @Nullable
    public static CustomFontEntry getActiveCustomFont() {
        String id = getActiveFontId();
        if (!id.startsWith(CUSTOM_PREFIX)) {
            return null;
        }
        synchronized (LOCK) {
            for (CustomFontEntry entry : customFonts) {
                if (entry.id.equals(id)) {
                    return entry;
                }
            }
        }
        return null;
    }

    public static void setActiveBuiltInFont(@NonNull BuiltInFont font) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (activeFontId.equals(font.id)) {
                return;
            }
            activeFontId = font.id;
            persistActiveLocked();
            FONT_VERSION.incrementAndGet();
        }
    }

    public static boolean setActiveCustomFont(@NonNull String id) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            boolean exists = false;
            for (CustomFontEntry entry : customFonts) {
                if (entry.id.equals(id)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                return false;
            }
            if (!activeFontId.equals(id)) {
                activeFontId = id;
                persistActiveLocked();
                FONT_VERSION.incrementAndGet();
            }
            return true;
        }
    }

    public static boolean isApplyToMonospace() {
        if (!ensureLoaded()) {
            return false;
        }
        return applyToMonospace;
    }

    public static void setApplyToMonospace(boolean apply) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (applyToMonospace == apply) {
                return;
            }
            applyToMonospace = apply;
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().putBoolean(KEY_APPLY_MONOSPACE, apply).apply();
            }
            FONT_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static List<CustomFontEntry> getCustomFonts() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            return Collections.unmodifiableList(new ArrayList<>(customFonts));
        }
    }

    public static void addCustomFont(@NonNull CustomFontEntry entry) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            for (int i = customFonts.size() - 1; i >= 0; i--) {
                if (customFonts.get(i).id.equals(entry.id)) {
                    customFonts.remove(i);
                }
            }
            customFonts.add(0, entry);
            persistCustomFontsLocked();
        }
    }

    public static boolean renameCustomFont(@NonNull String id, @NonNull String newName) {
        String trimmed = newName.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
            for (int i = 0; i < customFonts.size(); i++) {
                CustomFontEntry e = customFonts.get(i);
                if (e.id.equals(id)) {
                    customFonts.set(i, e.withDisplayName(trimmed));
                    persistCustomFontsLocked();
                    FONT_VERSION.incrementAndGet();
                    return true;
                }
            }
            return false;
        }
    }

    public static boolean deleteCustomFont(@NonNull String id) {
        CustomFontEntry removed = null;
        boolean wasActive;
        synchronized (LOCK) {
            ensureLoadedLocked();
            for (int i = 0; i < customFonts.size(); i++) {
                if (customFonts.get(i).id.equals(id)) {
                    removed = customFonts.remove(i);
                    break;
                }
            }
            if (removed == null) {
                return false;
            }
            wasActive = activeFontId.equals(id);
            if (wasActive) {
                activeFontId = BuiltInFont.SYSTEM.id;
                persistActiveLocked();
            }
            persistCustomFontsLocked();
            FONT_VERSION.incrementAndGet();
        }

        final File fontDir = new File(removed.regularPath).getParentFile();
        scheduleDeleteDirectory(fontDir);
        return wasActive;
    }

    public static void resetToDefaults() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            activeFontId = BuiltInFont.SYSTEM.id;
            applyToMonospace = false;
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit()
                        .putString(KEY_ACTIVE_ID, BuiltInFont.SYSTEM.id)
                        .putBoolean(KEY_APPLY_MONOSPACE, false)
                        .apply();
            }
            FONT_VERSION.incrementAndGet();
        }
    }

    public static void resetAllForTesting() {
        synchronized (LOCK) {
            loaded = false;
            loadedContext = null;
            activeFontId = BuiltInFont.SYSTEM.id;
            applyToMonospace = false;
            customFonts.clear();
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().clear().apply();
            }
            FONT_VERSION.incrementAndGet();
        }
    }

    private static void scheduleDeleteDirectory(@Nullable File dir) {
        if (dir == null) {
            return;
        }
        Runnable task = () -> {
            try {
                File storageRoot = getFontsStorageDir();
                String rootCanonical = storageRoot.getCanonicalPath();
                if (!rootCanonical.endsWith(File.separator)) {
                    rootCanonical = rootCanonical + File.separator;
                }
                String dirCanonical = dir.getCanonicalPath();
                if (!dirCanonical.startsWith(rootCanonical)) {
                    return;
                }
                deleteRecursively(dir);
            } catch (Throwable ignored) {
            }
        };
        if (Utilities.globalQueue != null) {
            Utilities.globalQueue.postRunnable(task);
        } else {
            task.run();
        }
    }

    private static void deleteRecursively(@NonNull File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) {
                    deleteRecursively(c);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static void persistActiveLocked() {
        SharedPreferences prefs = getPreferences();
        if (prefs != null) {
            prefs.edit().putString(KEY_ACTIVE_ID, activeFontId).apply();
        }
    }

    private static void persistCustomFontsLocked() {
        SharedPreferences prefs = getPreferences();
        if (prefs == null) {
            return;
        }
        try {
            JSONArray arr = new JSONArray();
            for (CustomFontEntry e : customFonts) {
                arr.put(e.toJson());
            }
            prefs.edit().putString(KEY_CUSTOM_FONTS, arr.toString()).apply();
        } catch (Throwable e) {
            FileLog.e("NexusFontConfig persistCustomFonts failed", e);
        }
    }

    private static boolean ensureLoaded() {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return false;
        }
        if (loaded && context == loadedContext) {
            return true;
        }
        synchronized (LOCK) {
            ensureLoadedLocked();
        }
        return true;
    }

    private static void ensureLoadedLocked() {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return;
        }
        if (loaded && context == loadedContext) {
            return;
        }
        SharedPreferences prefs = getPreferences();
        if (prefs == null) {
            return;
        }
        customFonts.clear();
        activeFontId = BuiltInFont.SYSTEM.id;
        applyToMonospace = false;
        try {
            String savedId = prefs.getString(KEY_ACTIVE_ID, BuiltInFont.SYSTEM.id);
            applyToMonospace = prefs.getBoolean(KEY_APPLY_MONOSPACE, false);

            String rawJson = prefs.getString(KEY_CUSTOM_FONTS, null);
            if (!TextUtils.isEmpty(rawJson)) {
                JSONArray arr = new JSONArray(rawJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) {
                        continue;
                    }
                    CustomFontEntry entry = CustomFontEntry.fromJson(obj);
                    if (entry != null) {
                        File reg = new File(entry.regularPath);
                        if (reg.exists() && reg.length() > 0) {
                            customFonts.add(entry);
                        }
                    }
                }
            }

            if (BuiltInFont.fromId(savedId) != null) {
                activeFontId = savedId;
            } else if (savedId != null && savedId.startsWith(CUSTOM_PREFIX)) {
                boolean found = false;
                for (CustomFontEntry e : customFonts) {
                    if (e.id.equals(savedId)) {
                        found = true;
                        break;
                    }
                }
                activeFontId = found ? savedId : BuiltInFont.SYSTEM.id;
            }
        } catch (Throwable e) {
            FileLog.e("NexusFontConfig load failed", e);
        }
        loadedContext = context;
        loaded = true;
    }

    @Nullable
    private static SharedPreferences getPreferences() {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return null;
        }
        try {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        } catch (Throwable e) {
            FileLog.e("NexusFontConfig getSharedPreferences failed", e);
            return null;
        }
    }
}
