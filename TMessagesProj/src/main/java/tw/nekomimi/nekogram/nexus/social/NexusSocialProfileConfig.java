package tw.nekomimi.nekogram.nexus.social;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.FileLog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Isolated persistent settings and per-account cryptographic identity for Nexus Social Profile Sync.
 */
public final class NexusSocialProfileConfig {

    public static final String PREFS_NAME = "nexus_social_profile_config";
    public static final int MAX_PRIVACY_LIST = 200;

    public enum VisibilityMode {
        EVERYBODY("EVERYBODY"),
        ONLY_ALLOWED("ONLY_ALLOWED"),
        NOBODY("NOBODY");

        @NonNull public final String key;

        VisibilityMode(@NonNull String key) {
            this.key = key;
        }

        @NonNull
        public static VisibilityMode fromKey(@Nullable String key) {
            if (key != null) {
                for (VisibilityMode m : values()) {
                    if (m.key.equals(key)) {
                        return m;
                    }
                }
            }
            return EVERYBODY;
        }
    }

    private static final String KEY_SHARE_BACKDROP = "share_backdrop";
    private static final String KEY_SHARE_AVATAR_FRAME = "share_avatar_frame";
    private static final String KEY_VISIBILITY_MODE = "visibility_mode";
    private static final String KEY_SHOW_OTHERS = "show_others";
    private static final String KEY_CUSTOM_SERVER_URL = "custom_server_url";

    private static final String KEY_ALLOW_IDS_PREFIX = "allow_ids_";
    private static final String KEY_BLOCK_IDS_PREFIX = "block_ids_";
    private static final String KEY_PUB_PREFIX = "id_pub_";
    private static final String KEY_PRIV_PREFIX = "id_priv_";
    private static final String KEY_LAST_BACKDROP_HASH_PREFIX = "last_backdrop_hash_";
    private static final String KEY_LAST_FRAME_HASH_PREFIX = "last_frame_hash_";
    private static final String KEY_LAST_DOODLE_HASH_PREFIX = "last_doodle_hash_";
    private static final String KEY_EVER_SYNCED_PREFIX = "ever_synced_";
    private static final String KEY_LAST_SYNC_TIME_PREFIX = "last_sync_time_";
    private static final String KEY_LAST_SYNC_ERROR_PREFIX = "last_sync_error_";
    private static final String KEY_LAST_PUBLISHED_PREFIX = "last_published_";
    private static final String KEY_SESSION_TOKEN_PREFIX = "session_token_";
    private static final String KEY_SESSION_EXPIRES_PREFIX = "session_expires_";
    private static final String KEY_SESSION_SERVER_PREFIX = "session_server_";

    /** Values of {@link #getLastSyncError} that the settings screen explains in words. */
    public static final String ERROR_NOT_CONFIRMED = "NOT_CONFIRMED";
    public static final String ERROR_NETWORK = "NETWORK";

    private static final Object IDENTITY_LOCK = new Object();

    private NexusSocialProfileConfig() {
    }

    @Nullable
    private static SharedPreferences getPrefs() {
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) {
            return null;
        }
        try {
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        } catch (Throwable e) {
            FileLog.e("NexusSocialProfileConfig getPrefs failed", e);
            return null;
        }
    }

    public static boolean isShareBackdropEnabled() {
        SharedPreferences p = getPrefs();
        return p == null || p.getBoolean(KEY_SHARE_BACKDROP, true);
    }

    public static void setShareBackdropEnabled(boolean enabled) {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit().putBoolean(KEY_SHARE_BACKDROP, enabled).apply();
        }
    }

    public static boolean isShareAvatarFrameEnabled() {
        SharedPreferences p = getPrefs();
        return p == null || p.getBoolean(KEY_SHARE_AVATAR_FRAME, true);
    }

    public static void setShareAvatarFrameEnabled(boolean enabled) {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit().putBoolean(KEY_SHARE_AVATAR_FRAME, enabled).apply();
        }
    }

    @NonNull
    public static VisibilityMode getVisibilityMode() {
        SharedPreferences p = getPrefs();
        return p == null ? VisibilityMode.EVERYBODY : VisibilityMode.fromKey(p.getString(KEY_VISIBILITY_MODE, VisibilityMode.EVERYBODY.key));
    }

    public static void setVisibilityMode(@NonNull VisibilityMode mode) {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit().putString(KEY_VISIBILITY_MODE, mode.key).apply();
        }
    }

    public static boolean isShowOthersEnabled() {
        SharedPreferences p = getPrefs();
        return p == null || p.getBoolean(KEY_SHOW_OTHERS, true);
    }

    public static void setShowOthersEnabled(boolean enabled) {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit().putBoolean(KEY_SHOW_OTHERS, enabled).apply();
        }
    }

    @NonNull
    public static String getDefaultServerUrl() {
        String raw = BuildConfig.NEXUS_PROFILE_SYNC_URL;
        return normalizeHttpsUrl(raw);
    }

    @NonNull
    public static String getCustomServerUrl() {
        SharedPreferences p = getPrefs();
        return p == null ? "" : normalizeHttpsUrl(p.getString(KEY_CUSTOM_SERVER_URL, ""));
    }

    public static boolean setCustomServerUrl(@Nullable String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        SharedPreferences p = getPrefs();
        if (trimmed.isEmpty()) {
            if (p != null) {
                p.edit().remove(KEY_CUSTOM_SERVER_URL).apply();
            }
            return true;
        }
        String normalized = normalizeHttpsUrl(trimmed);
        if (normalized.isEmpty()) {
            return false;
        }
        if (p != null) {
            p.edit().putString(KEY_CUSTOM_SERVER_URL, normalized).apply();
        }
        return true;
    }

    @NonNull
    public static String getEffectiveServerUrl() {
        String custom = getCustomServerUrl();
        return !custom.isEmpty() ? custom : getDefaultServerUrl();
    }

    @NonNull
    public static String normalizeHttpsUrl(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return "";
        }
        if (!s.toLowerCase(Locale.US).startsWith("https://")) {
            return "";
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.length() > "https://".length() ? s : "";
    }

    @NonNull
    public static List<Long> getAllowUserIds(long selfUserId) {
        return readIdList(KEY_ALLOW_IDS_PREFIX + selfUserId);
    }

    public static void setAllowUserIds(long selfUserId, @Nullable List<Long> ids) {
        writeIdList(KEY_ALLOW_IDS_PREFIX + selfUserId, ids);
    }

    @NonNull
    public static List<Long> getBlockUserIds(long selfUserId) {
        return readIdList(KEY_BLOCK_IDS_PREFIX + selfUserId);
    }

    public static void setBlockUserIds(long selfUserId, @Nullable List<Long> ids) {
        writeIdList(KEY_BLOCK_IDS_PREFIX + selfUserId, ids);
    }

    @NonNull
    private static List<Long> readIdList(@NonNull String key) {
        SharedPreferences p = getPrefs();
        if (p == null) {
            return Collections.emptyList();
        }
        String raw = p.getString(key, "");
        if (TextUtils.isEmpty(raw)) {
            return Collections.emptyList();
        }
        Set<Long> seen = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            if (seen.size() >= MAX_PRIVACY_LIST) {
                break;
            }
            try {
                long uid = Long.parseLong(part.trim());
                if (uid > 0L) {
                    seen.add(uid);
                }
            } catch (Throwable ignored) {
            }
        }
        return new ArrayList<>(seen);
    }

    private static void writeIdList(@NonNull String key, @Nullable List<Long> ids) {
        SharedPreferences p = getPrefs();
        if (p == null) {
            return;
        }
        if (ids == null || ids.isEmpty()) {
            p.edit().remove(key).apply();
            return;
        }
        Set<Long> dedup = new LinkedHashSet<>();
        for (Long id : ids) {
            if (dedup.size() >= MAX_PRIVACY_LIST) {
                break;
            }
            if (id != null && id > 0L) {
                dedup.add(id);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Long id : dedup) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(id);
        }
        p.edit().putString(key, sb.toString()).apply();
    }

    @Nullable
    public static NexusSocialProfileCrypto.DeviceIdentity getOrCreateIdentity(long selfUserId) {
        if (selfUserId <= 0L) {
            return null;
        }
        synchronized (IDENTITY_LOCK) {
            SharedPreferences p = getPrefs();
            if (p != null) {
                String pub = p.getString(KEY_PUB_PREFIX + selfUserId, null);
                String priv = p.getString(KEY_PRIV_PREFIX + selfUserId, null);
                if (!TextUtils.isEmpty(pub) && !TextUtils.isEmpty(priv)) {
                    return new NexusSocialProfileCrypto.DeviceIdentity(pub, priv);
                }
            }
            try {
                NexusSocialProfileCrypto.DeviceIdentity generated = NexusSocialProfileCrypto.generateIdentity();
                if (p != null) {
                    p.edit()
                            .putString(KEY_PUB_PREFIX + selfUserId, generated.publicKeySpkiB64u)
                            .putString(KEY_PRIV_PREFIX + selfUserId, generated.privateKeyPkcs8B64u)
                            .apply();
                }
                return generated;
            } catch (Throwable e) {
                FileLog.e("NexusSocialProfileConfig generateIdentity failed", e);
                return null;
            }
        }
    }

    @Nullable
    public static String getLastSyncedBackdropHash(long selfUserId) {
        SharedPreferences p = getPrefs();
        return p == null ? null : p.getString(KEY_LAST_BACKDROP_HASH_PREFIX + selfUserId, null);
    }

    @Nullable
    public static String getLastSyncedFrameImageHash(long selfUserId) {
        SharedPreferences p = getPrefs();
        return p == null ? null : p.getString(KEY_LAST_FRAME_HASH_PREFIX + selfUserId, null);
    }

    @Nullable
    public static String getLastSyncedDoodleImageHash(long selfUserId) {
        SharedPreferences p = getPrefs();
        return p == null ? null : p.getString(KEY_LAST_DOODLE_HASH_PREFIX + selfUserId, null);
    }

    public static boolean hasEverSynced(long selfUserId) {
        SharedPreferences p = getPrefs();
        return p != null && p.getBoolean(KEY_EVER_SYNCED_PREFIX + selfUserId, false);
    }

    public static long getLastSyncTimeMs(long selfUserId) {
        SharedPreferences p = getPrefs();
        return p == null ? 0L : p.getLong(KEY_LAST_SYNC_TIME_PREFIX + selfUserId, 0L);
    }

    @NonNull
    public static String getLastSyncError(long selfUserId) {
        SharedPreferences p = getPrefs();
        String err = p == null ? null : p.getString(KEY_LAST_SYNC_ERROR_PREFIX + selfUserId, "");
        return err == null ? "" : err;
    }

    public static void recordSyncSuccess(
            long selfUserId,
            @Nullable String backdropHash,
            @Nullable String frameImageHash,
            @Nullable String doodleImageHash,
            boolean stillPublished) {
        SharedPreferences p = getPrefs();
        if (p == null) {
            return;
        }
        SharedPreferences.Editor ed = p.edit();
        ed.putBoolean(KEY_EVER_SYNCED_PREFIX + selfUserId, stillPublished);
        ed.putLong(KEY_LAST_SYNC_TIME_PREFIX + selfUserId, System.currentTimeMillis());
        ed.remove(KEY_LAST_SYNC_ERROR_PREFIX + selfUserId);
        if (backdropHash != null) {
            ed.putString(KEY_LAST_BACKDROP_HASH_PREFIX + selfUserId, backdropHash);
        } else {
            ed.remove(KEY_LAST_BACKDROP_HASH_PREFIX + selfUserId);
        }
        if (frameImageHash != null) {
            ed.putString(KEY_LAST_FRAME_HASH_PREFIX + selfUserId, frameImageHash);
        } else {
            ed.remove(KEY_LAST_FRAME_HASH_PREFIX + selfUserId);
        }
        if (doodleImageHash != null) {
            ed.putString(KEY_LAST_DOODLE_HASH_PREFIX + selfUserId, doodleImageHash);
        } else {
            ed.remove(KEY_LAST_DOODLE_HASH_PREFIX + selfUserId);
        }
        ed.apply();
    }

    public static void recordSyncError(long selfUserId, @NonNull String error) {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit().putString(KEY_LAST_SYNC_ERROR_PREFIX + selfUserId, error).apply();
        }
    }

    /** Digest of what this device last published, to skip uploads that would change nothing. */
    @Nullable
    static String getLastPublishedDigest(long selfUserId) {
        SharedPreferences p = getPrefs();
        return p == null ? null : p.getString(KEY_LAST_PUBLISHED_PREFIX + selfUserId, null);
    }

    static void setLastPublishedDigest(long selfUserId, @Nullable String digest) {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit().putString(KEY_LAST_PUBLISHED_PREFIX + selfUserId, digest).apply();
        }
    }

    @Nullable
    static String getSessionToken(long selfUserId, @NonNull String serverUrl) {
        SharedPreferences p = getPrefs();
        return p != null && serverUrl.equals(p.getString(KEY_SESSION_SERVER_PREFIX + selfUserId, null))
                ? p.getString(KEY_SESSION_TOKEN_PREFIX + selfUserId, null)
                : null;
    }

    static long getSessionExpiresAtSec(long selfUserId, @NonNull String serverUrl) {
        SharedPreferences p = getPrefs();
        return p != null && serverUrl.equals(p.getString(KEY_SESSION_SERVER_PREFIX + selfUserId, null))
                ? p.getLong(KEY_SESSION_EXPIRES_PREFIX + selfUserId, 0L)
                : 0L;
    }

    static void saveSession(long selfUserId, @NonNull String serverUrl, @NonNull String token, long expiresAtSec) {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit()
                    .putString(KEY_SESSION_SERVER_PREFIX + selfUserId, serverUrl)
                    .putString(KEY_SESSION_TOKEN_PREFIX + selfUserId, token)
                    .putLong(KEY_SESSION_EXPIRES_PREFIX + selfUserId, expiresAtSec)
                    .apply();
        }
    }

    static void clearSession(long selfUserId) {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit()
                    .remove(KEY_SESSION_SERVER_PREFIX + selfUserId)
                    .remove(KEY_SESSION_TOKEN_PREFIX + selfUserId)
                    .remove(KEY_SESSION_EXPIRES_PREFIX + selfUserId)
                    .apply();
        }
    }

    public static void resetAllForTesting() {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit().clear().apply();
        }
    }
}
