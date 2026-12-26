package tw.nekomimi.nekogram.nexus.wallpaper;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.theme.ThemeKey;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Per-account, per-dialog local wallpaper and chat theme overrides.
 * Lets users customize or hide backgrounds in any group, supergroup, channel, or bot
 * strictly on their own device (no admin rights, boosts, or Telegram Premium required).
 */
public final class NexusChatWallpaperConfig {

    public static final String PREFS_NAME = "nexus_chat_wallpaper_config";
    public static final String DIR_NAME = "nexus_chat_wallpapers";

    public static final int MODE_NONE = 0;
    public static final int MODE_CUSTOM_WALLPAPER = 1;
    public static final int MODE_LOCAL_THEME = 2;
    public static final int MODE_HIDE_GROUP_WALLPAPER = 3;

    private static final String KEY_PREFIX = "wp_";

    public static final class LocalWallpaperEntry {
        public final int mode;
        public final long updatedAt;
        @Nullable public final String localImagePath;
        @Nullable public final String patternDocHex;
        public final boolean isPattern;
        public final boolean isBlurred;
        public final boolean isMotion;
        public final int intensity;
        public final int bgColor;
        public final int color2;
        public final int color3;
        public final int color4;
        public final int rotation;
        public final long wallpaperId;
        @Nullable public final String slug;
        @Nullable public final String themeKey;

        public LocalWallpaperEntry(
                int mode,
                long updatedAt,
                @Nullable String localImagePath,
                @Nullable String patternDocHex,
                boolean isPattern,
                boolean isBlurred,
                boolean isMotion,
                int intensity,
                int bgColor,
                int color2,
                int color3,
                int color4,
                int rotation,
                long wallpaperId,
                @Nullable String slug,
                @Nullable String themeKey) {
            this.mode = mode;
            this.updatedAt = updatedAt;
            this.localImagePath = emptyToNull(localImagePath);
            this.patternDocHex = emptyToNull(patternDocHex);
            this.isPattern = isPattern;
            this.isBlurred = isBlurred;
            this.isMotion = isMotion;
            this.intensity = intensity;
            this.bgColor = bgColor;
            this.color2 = color2;
            this.color3 = color3;
            this.color4 = color4;
            this.rotation = rotation;
            this.wallpaperId = wallpaperId;
            this.slug = emptyToNull(slug);
            this.themeKey = emptyToNull(themeKey);
        }

        @NonNull
        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("mode", mode);
                obj.put("updatedAt", updatedAt);
                if (localImagePath != null) obj.put("localImagePath", localImagePath);
                if (patternDocHex != null) obj.put("patternDocHex", patternDocHex);
                obj.put("isPattern", isPattern);
                obj.put("isBlurred", isBlurred);
                obj.put("isMotion", isMotion);
                obj.put("intensity", intensity);
                obj.put("bgColor", bgColor);
                obj.put("color2", color2);
                obj.put("color3", color3);
                obj.put("color4", color4);
                obj.put("rotation", rotation);
                obj.put("wallpaperId", wallpaperId);
                if (slug != null) obj.put("slug", slug);
                if (themeKey != null) obj.put("themeKey", themeKey);
            } catch (Throwable ignored) {
            }
            return obj;
        }

        @Nullable
        public static LocalWallpaperEntry fromJson(@Nullable JSONObject obj) {
            if (obj == null) {
                return null;
            }
            int mode = obj.optInt("mode", MODE_NONE);
            if (mode == MODE_NONE) {
                return null;
            }
            return new LocalWallpaperEntry(
                    mode,
                    obj.optLong("updatedAt", 0L),
                    obj.optString("localImagePath", null),
                    obj.optString("patternDocHex", null),
                    obj.optBoolean("isPattern", false),
                    obj.optBoolean("isBlurred", false),
                    obj.optBoolean("isMotion", false),
                    obj.optInt("intensity", 0),
                    obj.optInt("bgColor", 0),
                    obj.optInt("color2", 0),
                    obj.optInt("color3", 0),
                    obj.optInt("color4", 0),
                    obj.optInt("rotation", 45),
                    obj.optLong("wallpaperId", 0L),
                    obj.optString("slug", null),
                    obj.optString("themeKey", null)
            );
        }

        @Nullable
        private static String emptyToNull(@Nullable String s) {
            return (s == null || s.isEmpty()) ? null : s;
        }
    }

    private static final Object LOCK = new Object();
    @Nullable private static volatile Context loadedContext;
    private static volatile boolean loaded;
    private static final Map<String, LocalWallpaperEntry> ENTRIES = new HashMap<>();

    private NexusChatWallpaperConfig() {
    }

    @NonNull
    public static File getStorageDir() {
        File dir = new File(ApplicationLoader.getFilesDirFixed(), DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    @NonNull
    private static String keyFor(int account, long dialogId) {
        return KEY_PREFIX + account + "_" + dialogId;
    }

    public static boolean hasOverride(int account, long dialogId) {
        return getEntry(account, dialogId) != null;
    }

    @Nullable
    public static LocalWallpaperEntry getEntry(int account, long dialogId) {
        synchronized (LOCK) {
            if (!ensureLoadedLocked()) {
                return null;
            }
            return ENTRIES.get(keyFor(account, dialogId));
        }
    }

    public static boolean isHidingGroupWallpaper(int account, long dialogId) {
        LocalWallpaperEntry entry = getEntry(account, dialogId);
        return entry != null && entry.mode == MODE_HIDE_GROUP_WALLPAPER;
    }

    @Nullable
    public static ThemeKey getLocalThemeKey(int account, long dialogId) {
        LocalWallpaperEntry entry = getEntry(account, dialogId);
        if (entry == null || entry.mode != MODE_LOCAL_THEME || TextUtils.isEmpty(entry.themeKey)) {
            return null;
        }
        return ThemeKey.fromSavedString(entry.themeKey);
    }

    @Nullable
    public static TLRPC.WallPaper getLocalWallPaper(int account, long dialogId) {
        LocalWallpaperEntry entry = getEntry(account, dialogId);
        if (entry == null || entry.mode != MODE_CUSTOM_WALLPAPER) {
            return null;
        }
        return toWallPaper(entry);
    }

    @Nullable
    public static TLRPC.WallPaper toWallPaper(@Nullable LocalWallpaperEntry entry) {
        if (entry == null || entry.mode != MODE_CUSTOM_WALLPAPER) {
            return null;
        }
        TLRPC.TL_wallPaperSettings settings = new TLRPC.TL_wallPaperSettings();
        settings.blur = entry.isBlurred;
        settings.motion = entry.isMotion;
        settings.intensity = entry.intensity;
        settings.background_color = entry.bgColor;
        settings.second_background_color = entry.color2;
        settings.third_background_color = entry.color3;
        settings.fourth_background_color = entry.color4;
        settings.rotation = entry.rotation;
        settings.flags = 1 | 8 | 16 | 32 | 64;

        long fallbackId = entry.updatedAt != 0L ? (entry.updatedAt & 0x7FFFFFFFFFFFFFFFL) : 1L;
        if (fallbackId == 0L) {
            fallbackId = 1L;
        }

        if (!TextUtils.isEmpty(entry.localImagePath)) {
            File file = new File(entry.localImagePath);
            if (!file.isFile() || file.length() <= 0) {
                return null;
            }
            TLRPC.TL_wallPaper wp = new TLRPC.TL_wallPaper();
            wp.id = entry.wallpaperId != 0L ? entry.wallpaperId : -fallbackId;
            wp.uploadingImage = file.getAbsolutePath();
            wp.pattern = false;
            wp.slug = entry.slug != null ? entry.slug : "";
            // The file already holds the picture as it looked in the preview, blur included.
            // With this flag set the image loader would blur it once more.
            settings.blur = false;
            wp.settings = settings;
            wp.flags |= 4;
            return wp;
        }

        if (entry.isPattern && !TextUtils.isEmpty(entry.patternDocHex)) {
            TLRPC.Document doc = deserializeDocument(entry.patternDocHex);
            if (doc != null) {
                TLRPC.TL_wallPaper wp = new TLRPC.TL_wallPaper();
                wp.id = entry.wallpaperId != 0L ? entry.wallpaperId : -fallbackId;
                wp.document = doc;
                wp.pattern = true;
                wp.slug = entry.slug != null ? entry.slug : "";
                wp.settings = settings;
                wp.flags |= 4;
                return wp;
            }
        }

        TLRPC.TL_wallPaperNoFile wp = new TLRPC.TL_wallPaperNoFile();
        wp.id = entry.wallpaperId != 0L ? entry.wallpaperId : -fallbackId;
        wp.pattern = entry.isPattern;
        wp.slug = entry.slug != null ? entry.slug : Theme.COLOR_BACKGROUND_SLUG;
        wp.settings = settings;
        wp.flags |= 4;
        return wp;
    }

    @Nullable
    public static TLRPC.WallPaper saveFromPreview(
            int account,
            long dialogId,
            @Nullable File sourceImageFile,
            @NonNull Theme.OverrideWallpaperInfo info,
            @Nullable TLRPC.TL_wallPaper patternWallPaper) {
        long now = System.currentTimeMillis();
        String savedPath = null;
        if (sourceImageFile != null) {
            if (!sourceImageFile.isFile() || sourceImageFile.length() <= 0) {
                return null;
            }
            File target = new File(getStorageDir(), "wp_" + account + "_" + dialogId + "_" + now + ".jpg");
            if (!copyAtomically(sourceImageFile, target)) {
                return null;
            }
            savedPath = target.getAbsolutePath();
        }

        String patternDocHex = null;
        boolean isPattern = false;
        if (savedPath == null && patternWallPaper != null && patternWallPaper.document != null) {
            patternDocHex = serializeDocument(patternWallPaper.document);
            isPattern = patternDocHex != null;
        }

        int intensityPct = Math.round(info.intensity * 100f);
        LocalWallpaperEntry entry = new LocalWallpaperEntry(
                MODE_CUSTOM_WALLPAPER,
                now,
                savedPath,
                patternDocHex,
                isPattern,
                info.isBlurred,
                info.isMotion,
                intensityPct,
                info.color,
                info.gradientColor1,
                info.gradientColor2,
                info.gradientColor3,
                info.rotation,
                info.wallpaperId != 0L ? info.wallpaperId : (patternWallPaper != null ? patternWallPaper.id : 0L),
                info.slug,
                null
        );

        putEntry(account, dialogId, entry);
        return toWallPaper(entry);
    }

    public static void saveLocalTheme(int account, long dialogId, @NonNull ThemeKey themeKey) {
        String serialized = themeKey.toSavedString();
        if (TextUtils.isEmpty(serialized)) {
            return;
        }
        LocalWallpaperEntry entry = new LocalWallpaperEntry(
                MODE_LOCAL_THEME,
                System.currentTimeMillis(),
                null,
                null,
                false,
                false,
                false,
                0,
                0,
                0,
                0,
                0,
                45,
                0L,
                null,
                serialized
        );
        putEntry(account, dialogId, entry);
    }

    public static void setHideGroupWallpaper(int account, long dialogId) {
        LocalWallpaperEntry entry = new LocalWallpaperEntry(
                MODE_HIDE_GROUP_WALLPAPER,
                System.currentTimeMillis(),
                null,
                null,
                false,
                false,
                false,
                0,
                0,
                0,
                0,
                0,
                45,
                0L,
                null,
                null
        );
        putEntry(account, dialogId, entry);
    }

    public static void clear(int account, long dialogId) {
        String oldPath = null;
        String key = keyFor(account, dialogId);
        synchronized (LOCK) {
            if (!ensureLoadedLocked()) {
                return;
            }
            LocalWallpaperEntry prev = ENTRIES.remove(key);
            if (prev != null) {
                oldPath = prev.localImagePath;
            }
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().remove(key).apply();
            }
        }
        deleteLocalImageSafely(oldPath);
    }

    private static void putEntry(int account, long dialogId, @NonNull LocalWallpaperEntry entry) {
        String oldPath = null;
        String key = keyFor(account, dialogId);
        synchronized (LOCK) {
            ensureLoadedLocked();
            LocalWallpaperEntry prev = ENTRIES.put(key, entry);
            if (prev != null && !TextUtils.equals(prev.localImagePath, entry.localImagePath)) {
                oldPath = prev.localImagePath;
            }
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().putString(key, entry.toJson().toString()).apply();
            }
        }
        deleteLocalImageSafely(oldPath);
    }

    private static boolean ensureLoadedLocked() {
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) {
            return false;
        }
        if (loaded && loadedContext == ctx) {
            return true;
        }
        ENTRIES.clear();
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        Map<String, ?> all = prefs.getAll();
        if (all != null) {
            for (Map.Entry<String, ?> e : all.entrySet()) {
                if (e.getKey() == null || !e.getKey().startsWith(KEY_PREFIX) || !(e.getValue() instanceof String)) {
                    continue;
                }
                try {
                    LocalWallpaperEntry parsed = LocalWallpaperEntry.fromJson(new JSONObject((String) e.getValue()));
                    if (parsed != null) {
                        ENTRIES.put(e.getKey(), parsed);
                    }
                } catch (Throwable err) {
                    FileLog.e("NexusChatWallpaperConfig parse failed for " + e.getKey(), err);
                }
            }
        }
        loadedContext = ctx;
        loaded = true;
        return true;
    }

    @Nullable
    private static SharedPreferences getPreferences() {
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) {
            return null;
        }
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static boolean copyAtomically(@NonNull File src, @NonNull File dst) {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        File tmp = new File(dst.getAbsolutePath() + ".tmp");
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
            out.getFD().sync();
        } catch (Throwable e) {
            FileLog.e("NexusChatWallpaperConfig copyAtomically failed", e);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
        if (dst.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
        }
        if (!tmp.renameTo(dst)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
        return true;
    }

    private static void deleteLocalImageSafely(@Nullable String path) {
        if (TextUtils.isEmpty(path)) {
            return;
        }
        try {
            File dir = getStorageDir().getCanonicalFile();
            File f = new File(path).getCanonicalFile();
            String dirPath = dir.getPath() + File.separator;
            if (f.getPath().startsWith(dirPath) && f.isFile()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    @Nullable
    private static String serializeDocument(@NonNull TLRPC.Document doc) {
        try {
            SerializedData data = new SerializedData(doc.getObjectSize());
            doc.serializeToStream(data);
            String hex = Utilities.bytesToHex(data.toByteArray());
            data.cleanup();
            return hex;
        } catch (Throwable e) {
            FileLog.e("NexusChatWallpaperConfig serializeDocument failed", e);
            return null;
        }
    }

    @Nullable
    private static TLRPC.Document deserializeDocument(@NonNull String hex) {
        SerializedData data = null;
        try {
            byte[] bytes = Utilities.hexToBytes(hex);
            if (bytes == null || bytes.length == 0) {
                return null;
            }
            data = new SerializedData(bytes);
            int constructor = data.readInt32(true);
            return TLRPC.Document.TLdeserialize(data, constructor, true);
        } catch (Throwable e) {
            FileLog.e("NexusChatWallpaperConfig deserializeDocument failed", e);
            return null;
        } finally {
            if (data != null) {
                data.cleanup();
            }
        }
    }

    public static void resetAllForTesting() {
        synchronized (LOCK) {
            ENTRIES.clear();
            loaded = false;
            loadedContext = null;
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().clear().commit();
            }
        }
    }
}
