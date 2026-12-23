package tw.nekomimi.nekogram.nexus.icons;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable persisted configuration entry for a single customized {@link NexusIconSlot}.
 */
public final class NexusIconEntry {

    public static final float MIN_SCALE = 0.70f;
    public static final float MAX_SCALE = 1.40f;
    public static final float DEFAULT_SCALE = 1.0f;

    private static final Set<String> ALLOWED_EXTENSIONS = new HashSet<>(
            Arrays.asList("webp", "png", "tgs", "webm")
    );

    public enum Kind {
        STICKER("STICKER"),
        CUSTOM_EMOJI("CUSTOM_EMOJI"),
        LOCAL_IMAGE("LOCAL_IMAGE");

        @NonNull
        public final String storageKey;

        Kind(@NonNull String storageKey) {
            this.storageKey = storageKey;
        }

        @NonNull
        public static Kind fromKey(@Nullable String key) {
            if (key != null) {
                for (Kind k : values()) {
                    if (k.storageKey.equals(key)) {
                        return k;
                    }
                }
            }
            return STICKER;
        }
    }

    @NonNull public final String slotKey;
    @NonNull public final Kind kind;
    @NonNull public final String fileName;
    @NonNull public final String ext;
    public final long documentId;
    public final long stickerSetId;
    public final long stickerSetAccessHash;
    public final boolean tintWithTheme;
    public final float scale;
    public final boolean animate;

    public NexusIconEntry(
            @NonNull String slotKey,
            @NonNull Kind kind,
            @NonNull String fileName,
            @NonNull String ext,
            long documentId,
            long stickerSetId,
            long stickerSetAccessHash,
            boolean tintWithTheme,
            float scale,
            boolean animate) {
        this.slotKey = slotKey;
        this.kind = kind;
        this.fileName = fileName;
        this.ext = normalizeAllowedExt(ext);
        this.documentId = documentId;
        this.stickerSetId = stickerSetId;
        this.stickerSetAccessHash = stickerSetAccessHash;
        this.tintWithTheme = tintWithTheme;
        this.scale = clampScale(scale);
        this.animate = animate;
    }

    public static float clampScale(float scale) {
        if (Float.isNaN(scale) || Float.isInfinite(scale)) {
            return DEFAULT_SCALE;
        }
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale));
    }

    public static boolean isSafeFileName(@Nullable String name) {
        if (name == null || name.isEmpty() || name.length() > 160) {
            return false;
        }
        if (name.contains("/") || name.contains("\\") || name.contains("..") || name.indexOf('\0') >= 0) {
            return false;
        }
        return true;
    }

    public static boolean isAllowedExt(@Nullable String ext) {
        if (ext == null) {
            return false;
        }
        return ALLOWED_EXTENSIONS.contains(ext.trim().toLowerCase(Locale.US));
    }

    @NonNull
    private static String normalizeAllowedExt(@Nullable String rawExt) {
        String lower = rawExt == null ? "" : rawExt.trim().toLowerCase(Locale.US);
        if (lower.startsWith(".")) {
            lower = lower.substring(1);
        }
        return ALLOWED_EXTENSIONS.contains(lower) ? lower : "png";
    }

    public boolean isAnimatedFormat() {
        return "tgs".equals(ext) || "webm".equals(ext);
    }

    @NonNull
    public NexusIconEntry withOptions(boolean tintWithTheme, float scale, boolean animate) {
        return new NexusIconEntry(
                slotKey, kind, fileName, ext,
                documentId, stickerSetId, stickerSetAccessHash,
                tintWithTheme, scale, animate
        );
    }

    @NonNull
    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("slot", slotKey);
            obj.put("kind", kind.storageKey);
            obj.put("file", fileName);
            obj.put("ext", ext);
            obj.put("docId", documentId);
            obj.put("setId", stickerSetId);
            obj.put("setHash", stickerSetAccessHash);
            obj.put("tint", tintWithTheme);
            obj.put("scale", (double) scale);
            obj.put("animate", animate);
        } catch (Throwable ignored) {
        }
        return obj;
    }

    @Nullable
    public static NexusIconEntry fromJson(@Nullable JSONObject obj) {
        if (obj == null) {
            return null;
        }
        String slotKey = obj.optString("slot", "");
        if (NexusIconSlot.fromKey(slotKey) == null) {
            return null;
        }
        String fileName = obj.optString("file", "");
        if (!isSafeFileName(fileName)) {
            return null;
        }
        String rawExt = obj.optString("ext", "");
        if (!isAllowedExt(rawExt)) {
            return null;
        }
        Kind kind = Kind.fromKey(obj.optString("kind", Kind.STICKER.storageKey));
        long docId = obj.optLong("docId", 0L);
        long setId = obj.optLong("setId", 0L);
        long setHash = obj.optLong("setHash", 0L);
        boolean tint = obj.optBoolean("tint", false);
        float scale = clampScale((float) obj.optDouble("scale", DEFAULT_SCALE));
        boolean animate = obj.optBoolean("animate", true);
        return new NexusIconEntry(slotKey, kind, fileName, rawExt, docId, setId, setHash, tint, scale, animate);
    }
}
