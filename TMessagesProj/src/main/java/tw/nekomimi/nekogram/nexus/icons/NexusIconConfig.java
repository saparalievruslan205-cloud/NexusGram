package tw.nekomimi.nekogram.nexus.icons;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Isolated persistent storage for Nexus Icon &amp; Button Studio.
 * Stores metadata in {@value #PREFS_NAME} and copies sticker/emoji/image assets locally
 * under {@code <filesDir>/nexus_icons/} so overrides never break on {@code FILE_REFERENCE_EXPIRED}
 * or cache eviction.
 */
public final class NexusIconConfig {

    public static final String PREFS_NAME = "nexus_icons_config";
    public static final String ICONS_DIR_NAME = "nexus_icons";

    public static final int MAX_ICON_FILE_BYTES = 4 * 1024 * 1024;
    public static final int MAX_RASTER_DIM = 192;
    public static final int MAX_EMBED_BYTES = 512 * 1024;

    public static final String TAB_SLOT_CHATS = "chats";
    public static final String TAB_SLOT_NEWS_CONTACTS = "news_contacts";
    public static final String TAB_SLOT_SETTINGS_CALLS = "settings_calls";
    public static final String TAB_SLOT_PROFILE = "profile";

    public static final List<String> DEFAULT_BOTTOM_TAB_ORDER = Collections.unmodifiableList(Arrays.asList(
            TAB_SLOT_CHATS,
            TAB_SLOT_NEWS_CONTACTS,
            TAB_SLOT_SETTINGS_CALLS,
            TAB_SLOT_PROFILE
    ));

    private static final List<String> DEFAULT_NEWS_BOTTOM_TAB_ORDER = Collections.unmodifiableList(Arrays.asList(
            TAB_SLOT_NEWS_CONTACTS,
            TAB_SLOT_CHATS,
            TAB_SLOT_SETTINGS_CALLS,
            TAB_SLOT_PROFILE
    ));

    private static final String KEY_ANIMATIONS_ENABLED = "animations_enabled";
    private static final String KEY_HAS_CUSTOM_TAB_ORDER = "has_custom_bottom_tab_order";
    private static final String KEY_BOTTOM_TAB_ORDER = "bottom_tab_order";
    private static final String KEY_ENTRIES = "icon_entries_json";

    private static final Object LOCK = new Object();
    private static final AtomicLong CONFIG_VERSION = new AtomicLong(1L);

    @Nullable
    private static volatile Context loadedContext;
    private static volatile boolean loaded;

    private static volatile boolean animationsEnabled = true;
    private static volatile boolean hasCustomBottomTabOrder;
    private static volatile List<String> bottomTabOrder = new ArrayList<>(DEFAULT_BOTTOM_TAB_ORDER);
    private static volatile Map<String, NexusIconEntry> entries = new LinkedHashMap<>();

    private NexusIconConfig() {
    }

    public static long getConfigVersion() {
        return CONFIG_VERSION.get();
    }

    public static boolean isAnimationsEnabled() {
        ensureLoaded();
        return animationsEnabled;
    }

    public static void setAnimationsEnabled(boolean enabled) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (animationsEnabled == enabled) {
                return;
            }
            animationsEnabled = enabled;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
        NexusIconManager.clearCache();
    }

    public static boolean hasCustomBottomTabOrder() {
        ensureLoaded();
        return hasCustomBottomTabOrder;
    }

    @NonNull
    public static List<String> getBottomTabOrder() {
        ensureLoaded();
        return Collections.unmodifiableList(new ArrayList<>(bottomTabOrder));
    }

    @NonNull
    public static List<String> getEffectiveBottomTabOrder(boolean newsTabShown) {
        ensureLoaded();
        if (hasCustomBottomTabOrder) {
            return Collections.unmodifiableList(new ArrayList<>(bottomTabOrder));
        }
        return newsTabShown ? DEFAULT_NEWS_BOTTOM_TAB_ORDER : DEFAULT_BOTTOM_TAB_ORDER;
    }

    public static void setBottomTabOrder(@Nullable List<String> order) {
        List<String> sanitized = sanitizeBottomTabOrder(order);
        synchronized (LOCK) {
            ensureLoadedLocked();
            hasCustomBottomTabOrder = true;
            bottomTabOrder = sanitized;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static void resetBottomTabOrder() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (!hasCustomBottomTabOrder && bottomTabOrder.equals(DEFAULT_BOTTOM_TAB_ORDER)) {
                return;
            }
            hasCustomBottomTabOrder = false;
            bottomTabOrder = new ArrayList<>(DEFAULT_BOTTOM_TAB_ORDER);
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    @NonNull
    public static List<String> sanitizeBottomTabOrder(@Nullable List<String> input) {
        List<String> result = new ArrayList<>(DEFAULT_BOTTOM_TAB_ORDER.size());
        if (input != null) {
            for (String item : input) {
                if (item != null && DEFAULT_BOTTOM_TAB_ORDER.contains(item) && !result.contains(item)) {
                    result.add(item);
                }
            }
        }
        for (String def : DEFAULT_BOTTOM_TAB_ORDER) {
            if (!result.contains(def)) {
                result.add(def);
            }
        }
        return result;
    }

    @Nullable
    public static NexusIconEntry getEntry(@NonNull NexusIconSlot slot) {
        ensureLoaded();
        return entries.get(slot.key);
    }

    public static boolean hasEntry(@NonNull NexusIconSlot slot) {
        ensureLoaded();
        return entries.containsKey(slot.key);
    }

    @NonNull
    public static Map<String, NexusIconEntry> getAllEntries() {
        ensureLoaded();
        return Collections.unmodifiableMap(new LinkedHashMap<>(entries));
    }

    public static int getCustomizedCount() {
        ensureLoaded();
        return entries.size();
    }

    public static void setEntry(@NonNull NexusIconSlot slot, @NonNull NexusIconEntry entry) {
        String oldFileName = null;
        synchronized (LOCK) {
            ensureLoadedLocked();
            Map<String, NexusIconEntry> updated = new LinkedHashMap<>(entries);
            NexusIconEntry previous = updated.put(slot.key, entry);
            if (previous != null && !previous.fileName.equals(entry.fileName)) {
                oldFileName = previous.fileName;
            }
            entries = updated;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
        if (oldFileName != null) {
            scheduleDeleteFile(resolveFileByName(oldFileName));
        }
        NexusIconManager.clearCache();
    }

    public static void updateEntryOptions(@NonNull NexusIconSlot slot, boolean tintWithTheme, float scale, boolean animate) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            NexusIconEntry existing = entries.get(slot.key);
            if (existing == null) {
                return;
            }
            Map<String, NexusIconEntry> updated = new LinkedHashMap<>(entries);
            updated.put(slot.key, existing.withOptions(tintWithTheme, scale, animate));
            entries = updated;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
    }

    public static void clearEntry(@NonNull NexusIconSlot slot) {
        String oldFileName = null;
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (!entries.containsKey(slot.key)) {
                return;
            }
            Map<String, NexusIconEntry> updated = new LinkedHashMap<>(entries);
            NexusIconEntry removed = updated.remove(slot.key);
            if (removed != null) {
                oldFileName = removed.fileName;
            }
            entries = updated;
            persistAllLocked();
            CONFIG_VERSION.incrementAndGet();
        }
        if (oldFileName != null) {
            scheduleDeleteFile(resolveFileByName(oldFileName));
        }
        NexusIconManager.clearCache();
    }

    public static void resetAll() {
        List<String> filesToDelete = new ArrayList<>();
        synchronized (LOCK) {
            ensureLoadedLocked();
            for (NexusIconEntry entry : entries.values()) {
                filesToDelete.add(entry.fileName);
            }
            animationsEnabled = true;
            hasCustomBottomTabOrder = false;
            bottomTabOrder = new ArrayList<>(DEFAULT_BOTTOM_TAB_ORDER);
            entries = new LinkedHashMap<>();
            SharedPreferences prefs = getPreferences();
            if (prefs != null) {
                prefs.edit().clear().apply();
            }
            CONFIG_VERSION.incrementAndGet();
        }
        for (String name : filesToDelete) {
            scheduleDeleteFile(resolveFileByName(name));
        }
        scheduleDeleteDirContents(getIconsDir());
        NexusIconManager.clearCache();
    }

    public static void resetCacheForTesting() {
        synchronized (LOCK) {
            loaded = false;
            loadedContext = null;
            animationsEnabled = true;
            hasCustomBottomTabOrder = false;
            bottomTabOrder = new ArrayList<>(DEFAULT_BOTTOM_TAB_ORDER);
            entries = new LinkedHashMap<>();
            CONFIG_VERSION.incrementAndGet();
        }
        NexusIconManager.clearCache();
    }

    @NonNull
    public static File getIconsDir() {
        File root = ApplicationLoader.getFilesDirFixed();
        if (root == null && ApplicationLoader.applicationContext != null) {
            root = ApplicationLoader.applicationContext.getFilesDir();
        }
        return new File(root, ICONS_DIR_NAME);
    }

    @Nullable
    public static File resolveLocalFile(@Nullable NexusIconEntry entry) {
        if (entry == null || !NexusIconEntry.isSafeFileName(entry.fileName)) {
            return null;
        }
        return resolveFileByName(entry.fileName);
    }

    @Nullable
    private static File resolveFileByName(@Nullable String fileName) {
        if (!NexusIconEntry.isSafeFileName(fileName)) {
            return null;
        }
        try {
            File dir = getIconsDir();
            File target = new File(dir, fileName);
            String dirPath = dir.getCanonicalPath() + File.separator;
            String targetPath = target.getCanonicalPath();
            if (!targetPath.startsWith(dirPath)) {
                return null;
            }
            return target.exists() && target.length() > 0 ? target : null;
        } catch (Throwable e) {
            FileLog.e("NexusIconConfig resolveFileByName failed", e);
            return null;
        }
    }

    @Nullable
    public static NexusIconEntry importFromFile(
            @NonNull NexusIconSlot slot,
            @NonNull File source,
            @Nullable String rawExt,
            @NonNull NexusIconEntry.Kind kind,
            long documentId,
            long stickerSetId,
            long stickerSetAccessHash,
            boolean tintWithTheme,
            float scale,
            boolean animate) {
        if (!source.exists() || source.length() <= 0 || source.length() > MAX_ICON_FILE_BYTES) {
            return null;
        }
        String ext = normalizeExt(rawExt);
        if (ext == null) {
            return null;
        }
        try {
            File dir = getIconsDir();
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            boolean isRaster = "webp".equals(ext) || "png".equals(ext) || "jpg".equals(ext) || "jpeg".equals(ext);
            boolean mustReencode = "jpg".equals(ext) || "jpeg".equals(ext) || (isRaster && source.length() > MAX_EMBED_BYTES);
            if (mustReencode) {
                Bitmap decoded = decodeDownsampledBitmap(source, MAX_RASTER_DIM);
                if (decoded == null) {
                    return null;
                }
                try {
                    return saveBitmapEntry(slot, decoded, kind, documentId, stickerSetId, stickerSetAccessHash,
                            tintWithTheme, scale, false);
                } finally {
                    if (!decoded.isRecycled()) {
                        decoded.recycle();
                    }
                }
            }
            String fileName = slot.key + "_" + UUID.randomUUID().toString().replace("-", "") + "." + ext;
            File target = new File(dir, fileName);
            if (!copyFileAtomically(source, target)) {
                return null;
            }
            NexusIconEntry entry = new NexusIconEntry(
                    slot.key, kind, fileName, ext,
                    documentId, stickerSetId, stickerSetAccessHash,
                    tintWithTheme, scale, animate
            );
            setEntry(slot, entry);
            return entry;
        } catch (Throwable e) {
            FileLog.e("NexusIconConfig importFromFile failed", e);
            return null;
        }
    }

    @Nullable
    public static NexusIconEntry importFromBitmap(
            @NonNull NexusIconSlot slot,
            @NonNull Bitmap source,
            boolean tintWithTheme,
            float scale) {
        if (source.isRecycled() || source.getWidth() <= 0 || source.getHeight() <= 0) {
            return null;
        }
        return saveBitmapEntry(slot, source, NexusIconEntry.Kind.LOCAL_IMAGE, 0L, 0L, 0L,
                tintWithTheme, scale, false);
    }

    @Nullable
    private static NexusIconEntry saveBitmapEntry(
            @NonNull NexusIconSlot slot,
            @NonNull Bitmap source,
            @NonNull NexusIconEntry.Kind kind,
            long documentId,
            long stickerSetId,
            long stickerSetAccessHash,
            boolean tintWithTheme,
            float scale,
            boolean animate) {
        Bitmap scaled = scaleBitmapIfNeeded(source, MAX_RASTER_DIM);
        try {
            File dir = getIconsDir();
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            String fileName = slot.key + "_" + UUID.randomUUID().toString().replace("-", "") + ".png";
            File target = new File(dir, fileName);
            File tmp = new File(dir, fileName + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    return null;
                }
                out.flush();
            }
            if (!tmp.renameTo(target)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return null;
            }
            NexusIconEntry entry = new NexusIconEntry(
                    slot.key, kind, fileName, "png",
                    documentId, stickerSetId, stickerSetAccessHash,
                    tintWithTheme, scale, animate
            );
            setEntry(slot, entry);
            return entry;
        } catch (Throwable e) {
            FileLog.e("NexusIconConfig saveBitmapEntry failed", e);
            return null;
        } finally {
            if (scaled != source && !scaled.isRecycled()) {
                scaled.recycle();
            }
        }
    }

    @NonNull
    public static String exportPackJson() {
        ensureLoaded();
        JSONObject root = new JSONObject();
        try {
            root.put("version", 1);
            root.put("animationsEnabled", animationsEnabled);
            root.put("hasCustomBottomTabOrder", hasCustomBottomTabOrder);
            root.put("bottomTabOrder", encodeStringList(bottomTabOrder));
            JSONArray arr = new JSONArray();
            for (NexusIconEntry entry : entries.values()) {
                JSONObject o = entry.toJson();
                File file = resolveLocalFile(entry);
                if (file != null && file.length() <= MAX_EMBED_BYTES) {
                    byte[] bytes = readFileBytes(file);
                    if (bytes != null && bytes.length > 0) {
                        o.put("data", Base64.encodeToString(bytes, Base64.NO_WRAP));
                    }
                }
                arr.put(o);
            }
            root.put("entries", arr);
        } catch (Throwable e) {
            FileLog.e("NexusIconConfig exportPackJson failed", e);
        }
        return root.toString();
    }

    public static int importPackJson(@Nullable String json) {
        if (json == null || json.trim().isEmpty()) {
            return 0;
        }
        try {
            JSONObject root = new JSONObject(json);
            if (root.has("animationsEnabled")) {
                setAnimationsEnabled(root.optBoolean("animationsEnabled", true));
            }
            if (root.optBoolean("hasCustomBottomTabOrder", false)) {
                setBottomTabOrder(decodeStringList(root.optString("bottomTabOrder", "")));
            }
            JSONArray arr = root.optJSONArray("entries");
            if (arr == null) {
                return 0;
            }
            File dir = getIconsDir();
            if (!dir.exists() && !dir.mkdirs()) {
                return 0;
            }
            int imported = 0;
            int limit = Math.min(arr.length(), NexusIconSlot.values().length);
            for (int i = 0; i < limit; i++) {
                JSONObject o = arr.optJSONObject(i);
                NexusIconEntry parsed = NexusIconEntry.fromJson(o);
                if (parsed == null || o == null) {
                    continue;
                }
                NexusIconSlot slot = NexusIconSlot.fromKey(parsed.slotKey);
                if (slot == null) {
                    continue;
                }
                String base64 = o.optString("data", "");
                if (base64.isEmpty()) {
                    continue;
                }
                byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                if (bytes == null || bytes.length == 0 || bytes.length > MAX_ICON_FILE_BYTES) {
                    continue;
                }
                String fileName = slot.key + "_" + UUID.randomUUID().toString().replace("-", "") + "." + parsed.ext;
                File target = new File(dir, fileName);
                File tmp = new File(dir, fileName + ".tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    out.write(bytes);
                    out.flush();
                }
                if (!tmp.renameTo(target)) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    continue;
                }
                NexusIconEntry entry = new NexusIconEntry(
                        slot.key, parsed.kind, fileName, parsed.ext,
                        parsed.documentId, parsed.stickerSetId, parsed.stickerSetAccessHash,
                        parsed.tintWithTheme, parsed.scale, parsed.animate
                );
                setEntry(slot, entry);
                imported++;
            }
            return imported;
        } catch (Throwable e) {
            FileLog.e("NexusIconConfig importPackJson failed", e);
            return 0;
        }
    }

    @Nullable
    private static String normalizeExt(@Nullable String rawExt) {
        if (rawExt == null) {
            return null;
        }
        String lower = rawExt.trim().toLowerCase(Locale.US);
        if (lower.startsWith(".")) {
            lower = lower.substring(1);
        }
        if ("tgs".equals(lower) || "webm".equals(lower) || "webp".equals(lower)
                || "png".equals(lower) || "jpg".equals(lower) || "jpeg".equals(lower)) {
            return lower;
        }
        return null;
    }

    @Nullable
    private static Bitmap decodeDownsampledBitmap(@NonNull File file, int maxDim) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            while (longest / (sample * 2) >= maxDim) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (Throwable e) {
            FileLog.e("NexusIconConfig decodeDownsampledBitmap failed", e);
            return null;
        }
    }

    @NonNull
    private static Bitmap scaleBitmapIfNeeded(@NonNull Bitmap source, int maxDim) {
        int w = source.getWidth();
        int h = source.getHeight();
        int longest = Math.max(w, h);
        if (longest <= maxDim) {
            return source;
        }
        float ratio = (float) maxDim / longest;
        int dstW = Math.max(1, Math.round(w * ratio));
        int dstH = Math.max(1, Math.round(h * ratio));
        return Bitmap.createScaledBitmap(source, dstW, dstH, true);
    }

    private static boolean copyFileAtomically(@NonNull File src, @NonNull File dst) {
        File dir = dst.getParentFile();
        if (dir == null) {
            return false;
        }
        File tmp = new File(dir, dst.getName() + ".tmp");
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) >= 0) {
                total += n;
                if (total > MAX_ICON_FILE_BYTES) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    return false;
                }
                out.write(buf, 0, n);
            }
            out.flush();
        } catch (Throwable e) {
            FileLog.e("NexusIconConfig copyFileAtomically failed", e);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
        if (tmp.renameTo(dst)) {
            return true;
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.delete();
        return false;
    }

    @Nullable
    private static byte[] readFileBytes(@NonNull File file) {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(file.length(), MAX_EMBED_BYTES))) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void scheduleDeleteFile(@Nullable File file) {
        if (file == null) {
            return;
        }
        Runnable task = () -> {
            try {
                if (file.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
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

    private static void scheduleDeleteDirContents(@Nullable File dir) {
        if (dir == null) {
            return;
        }
        Runnable task = () -> {
            try {
                File[] files = dir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (f != null && f.isFile()) {
                            //noinspection ResultOfMethodCallIgnored
                            f.delete();
                        }
                    }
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

    @NonNull
    private static String encodeStringList(@NonNull List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (s == null || s.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(s);
        }
        return sb.toString();
    }

    @NonNull
    private static List<String> decodeStringList(@Nullable String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private static void persistAllLocked() {
        SharedPreferences prefs = getPreferences();
        if (prefs == null) {
            return;
        }
        JSONArray arr = new JSONArray();
        for (NexusIconEntry entry : entries.values()) {
            arr.put(entry.toJson());
        }
        prefs.edit()
                .putBoolean(KEY_ANIMATIONS_ENABLED, animationsEnabled)
                .putBoolean(KEY_HAS_CUSTOM_TAB_ORDER, hasCustomBottomTabOrder)
                .putString(KEY_BOTTOM_TAB_ORDER, encodeStringList(bottomTabOrder))
                .putString(KEY_ENTRIES, arr.toString())
                .apply();
    }

    private static void ensureLoaded() {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return;
        }
        if (loaded && context == loadedContext) {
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
        if (loaded && context == loadedContext) {
            return;
        }
        SharedPreferences prefs = getPreferences();
        if (prefs == null) {
            return;
        }
        animationsEnabled = true;
        hasCustomBottomTabOrder = false;
        bottomTabOrder = new ArrayList<>(DEFAULT_BOTTOM_TAB_ORDER);
        Map<String, NexusIconEntry> parsedMap = new LinkedHashMap<>();
        try {
            animationsEnabled = prefs.getBoolean(KEY_ANIMATIONS_ENABLED, true);
            hasCustomBottomTabOrder = prefs.getBoolean(KEY_HAS_CUSTOM_TAB_ORDER, false);
            bottomTabOrder = sanitizeBottomTabOrder(decodeStringList(prefs.getString(KEY_BOTTOM_TAB_ORDER, "")));
            String rawEntries = prefs.getString(KEY_ENTRIES, "");
            if (rawEntries != null && !rawEntries.isEmpty()) {
                JSONArray arr = new JSONArray(rawEntries);
                for (int i = 0; i < arr.length(); i++) {
                    NexusIconEntry entry = NexusIconEntry.fromJson(arr.optJSONObject(i));
                    if (entry != null) {
                        parsedMap.put(entry.slotKey, entry);
                    }
                }
            }
        } catch (Throwable e) {
            FileLog.e("NexusIconConfig load failed", e);
        }
        entries = parsedMap;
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
            FileLog.e("NexusIconConfig getSharedPreferences failed", e);
            return null;
        }
    }
}
