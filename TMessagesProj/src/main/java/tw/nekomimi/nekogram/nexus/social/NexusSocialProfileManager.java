package tw.nekomimi.nekogram.nexus.social;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.text.TextUtils;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import tw.nekomimi.nekogram.nexus.avatarframe.NexusAvatarFrameConfig;
import tw.nekomimi.nekogram.nexus.avatarframe.NexusAvatarFrameRenderer;
import tw.nekomimi.nekogram.nexus.avatarframe.NexusAvatarFrameStyle;
import tw.nekomimi.nekogram.nexus.profile.NexusProfileConfig;

/**
 * Coordinates automatic upload, privacy-enforced fetch, and bounded disk/memory caching
 * of NexusGram social profile styles, backdrop art, and avatar frames.
 */
public final class NexusSocialProfileManager {

    private static final String TAG = "NexusSocial";
    private static final String CACHE_DIR_NAME = "nexus_social_cache";
    private static final long FULL_PROFILE_TTL_MS = 15 * 1000L;
    private static final long POSITIVE_TTL_MS = 5 * 60 * 1000L;
    private static final long NEGATIVE_TTL_MS = 60 * 1000L;
    private static final int MAX_MEMORY_ENTRIES = 256;
    private static final long MAX_DISK_CACHE_BYTES = 24L * 1024L * 1024L;
    private static final int MAX_BACKDROP_UPLOAD_BYTES = 250 * 1024;
    private static final int MAX_FRAME_UPLOAD_BYTES = 160 * 1024;
    private static final int MAX_ASSET_DOWNLOAD_BYTES = 400 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final long SYNC_DEBOUNCE_MS = 1_500L;
    private static final long BATCH_DEBOUNCE_MS = 150L;
    private static final int MAX_BATCH_IDS = 30;

    private static final ExecutorService NETWORK_EXECUTOR = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "NexusSocialSync");
        t.setDaemon(true);
        return t;
    });

    private static final ConcurrentHashMap<Long, NexusSocialProfileModel.RemoteProfileData> CACHE =
            new ConcurrentHashMap<>();
    private static final Set<Long> IN_FLIGHT_PROFILES =
            Collections.synchronizedSet(new HashSet<>());
    private static final Set<Long> PENDING_BATCH_IDS =
            Collections.synchronizedSet(new LinkedHashSet<>());
    private static final AtomicBoolean BATCH_SCHEDULED = new AtomicBoolean(false);
    private static final AtomicBoolean STARTUP_SYNC_TRIGGERED = new AtomicBoolean(false);

    private static final Object SYNC_LOCK = new Object();
    @Nullable
    private static Runnable pendingSyncRunnable;
    private static volatile boolean suppressAutoSyncForTesting;

    private NexusSocialProfileManager() {
    }

    /**
     * Hook invoked when local profile visual settings or avatar frame settings change.
     */
    public static void onOwnCustomizationChanged() {
        if (suppressAutoSyncForTesting) {
            return;
        }
        int account = UserConfig.selectedAccount;
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) {
            return;
        }
        scheduleSyncMyProfile(account, false);
    }

    /**
     * Triggered once per app start (or account activation) to ensure existing local customizations
     * are published to the social profile service automatically.
     */
    public static void ensureInitialSync(int account) {
        if (suppressAutoSyncForTesting || !STARTUP_SYNC_TRIGGERED.compareAndSet(false, true)) {
            return;
        }
        scheduleSyncMyProfile(account, false);
    }

    public static void scheduleSyncMyProfile(int account, boolean immediate) {
        if (suppressAutoSyncForTesting) {
            return;
        }
        String serverUrl = NexusSocialProfileConfig.getEffectiveServerUrl();
        if (TextUtils.isEmpty(serverUrl)) {
            return;
        }
        synchronized (SYNC_LOCK) {
            if (pendingSyncRunnable != null) {
                try {
                    AndroidUtilities.cancelRunOnUIThread(pendingSyncRunnable);
                } catch (Throwable ignored) {
                }
            }
            Runnable task = () -> NETWORK_EXECUTOR.execute(() -> syncMyProfileBlocking(account, false));
            pendingSyncRunnable = task;
            try {
                AndroidUtilities.runOnUIThread(task, immediate ? 0L : SYNC_DEBOUNCE_MS);
            } catch (Throwable ignored) {
                NETWORK_EXECUTOR.execute(() -> syncMyProfileBlocking(account, false));
            }
        }
    }

    public static void syncMyProfileNowAsync(int account, boolean forceUploadAssets, @Nullable Runnable onComplete) {
        NETWORK_EXECUTOR.execute(() -> {
            syncMyProfileBlocking(account, forceUploadAssets);
            if (onComplete != null) {
                try {
                    AndroidUtilities.runOnUIThread(onComplete);
                } catch (Throwable ignored) {
                    onComplete.run();
                }
            }
        });
    }

    public static boolean syncMyProfileBlocking(int account, boolean forceUploadAssets) {
        String baseUrl = NexusSocialProfileConfig.getEffectiveServerUrl();
        if (TextUtils.isEmpty(baseUrl)) {
            return false;
        }
        long selfUid = getSelfUserId(account);
        if (selfUid <= 0L) {
            return false;
        }
        NexusSocialProfileCrypto.DeviceIdentity identity = NexusSocialProfileConfig.getOrCreateIdentity(selfUid);
        if (identity == null) {
            return false;
        }

        NexusSocialProfileConfig.VisibilityMode visibility = NexusSocialProfileConfig.getVisibilityMode();
        boolean shareBackdrop = NexusSocialProfileConfig.isShareBackdropEnabled();
        boolean shareFrame = NexusSocialProfileConfig.isShareAvatarFrameEnabled();
        NexusSocialProfileModel.ProfileVisualSnapshot ownVisual =
                NexusSocialProfileModel.ProfileVisualSnapshot.fromOwnConfig();
        boolean frameEnabled = NexusAvatarFrameConfig.isEnabled();
        NexusAvatarFrameStyle ownFrame = NexusAvatarFrameConfig.getActiveStyle();

        boolean willPublishBackdrop = visibility != NexusSocialProfileConfig.VisibilityMode.NOBODY
                && shareBackdrop && ownVisual.isActive();
        boolean willPublishFrame = visibility != NexusSocialProfileConfig.VisibilityMode.NOBODY
                && shareFrame && frameEnabled && ownFrame.hasVisibleContent();

        // If nothing should be shared, delete remote profile + blobs immediately if ever published
        if (!willPublishBackdrop && !willPublishFrame) {
            if (!NexusSocialProfileConfig.hasEverSynced(selfUid)) {
                return true;
            }
            try {
                HttpResult del = executeSignedRequest(baseUrl, "DELETE", "/v1/profile", null, identity, selfUid, null);
                if (del.status == 200) {
                    NexusSocialProfileConfig.recordSyncSuccess(selfUid, null, null, null, false);
                    CACHE.remove(selfUid);
                    return true;
                }
                NexusSocialProfileConfig.recordSyncError(selfUid, "HTTP " + del.status);
                return false;
            } catch (Throwable e) {
                FileLog.e("NexusSocialProfileManager DELETE failed", e);
                NexusSocialProfileConfig.recordSyncError(selfUid, "Network error");
                return false;
            }
        }

        // Prepare binary assets only when their content hash differs from last synced hash
        String backdropB64 = null;
        boolean clearBackdrop = false;
        if (willPublishBackdrop && ownVisual.mode == NexusProfileConfig.BackdropMode.CUSTOM_IMAGE) {
            File backdropFile = NexusProfileConfig.getCustomBackdropFile();
            byte[] encoded = compressBackdropToWebp(backdropFile, MAX_BACKDROP_UPLOAD_BYTES);
            if (encoded != null && encoded.length > 0) {
                String hash = NexusSocialProfileCrypto.shortSha256Hex(encoded);
                String prevHash = NexusSocialProfileConfig.getLastSyncedBackdropHash(selfUid);
                if (forceUploadAssets || !hash.equals(prevHash)) {
                    backdropB64 = Base64.encodeToString(encoded, Base64.NO_WRAP);
                }
            } else {
                clearBackdrop = true;
            }
        } else {
            clearBackdrop = true;
        }

        String frameImgB64 = null;
        boolean clearFrameImg = false;
        String doodleImgB64 = null;
        boolean clearDoodleImg = false;
        if (willPublishFrame) {
            if (ownFrame.hasCustomImage()) {
                byte[] encoded = compressOverlayToPngOrWebp(new File(ownFrame.customFrameImagePath), MAX_FRAME_UPLOAD_BYTES);
                if (encoded != null && encoded.length > 0) {
                    String hash = NexusSocialProfileCrypto.shortSha256Hex(encoded);
                    if (forceUploadAssets || !hash.equals(NexusSocialProfileConfig.getLastSyncedFrameImageHash(selfUid))) {
                        frameImgB64 = Base64.encodeToString(encoded, Base64.NO_WRAP);
                    }
                } else {
                    clearFrameImg = true;
                }
            } else {
                clearFrameImg = true;
            }
            if (ownFrame.hasCustomDoodle()) {
                byte[] encoded = compressOverlayToPngOrWebp(new File(ownFrame.customDoodlePath), MAX_FRAME_UPLOAD_BYTES);
                if (encoded != null && encoded.length > 0) {
                    String hash = NexusSocialProfileCrypto.shortSha256Hex(encoded);
                    if (forceUploadAssets || !hash.equals(NexusSocialProfileConfig.getLastSyncedDoodleImageHash(selfUid))) {
                        doodleImgB64 = Base64.encodeToString(encoded, Base64.NO_WRAP);
                    }
                } else {
                    clearDoodleImg = true;
                }
            } else {
                clearDoodleImg = true;
            }
        } else {
            clearFrameImg = true;
            clearDoodleImg = true;
        }

        JSONObject payload = NexusSocialProfileModel.buildPutPayloadJson(
                visibility,
                NexusSocialProfileConfig.getAllowUserIds(selfUid),
                NexusSocialProfileConfig.getBlockUserIds(selfUid),
                shareBackdrop,
                shareFrame,
                ownVisual,
                frameEnabled,
                ownFrame,
                backdropB64,
                clearBackdrop,
                frameImgB64,
                clearFrameImg,
                doodleImgB64,
                clearDoodleImg
        );
        byte[] bodyBytes = payload.toString().getBytes(StandardCharsets.UTF_8);

        try {
            HttpResult res = executeSignedRequest(baseUrl, "PUT", "/v1/profile", null, identity, selfUid, bodyBytes);
            if (res.status == 200 && res.body != null) {
                JSONObject json = new JSONObject(new String(res.body, StandardCharsets.UTF_8));
                String savedBackdropHash = NexusSocialProfileModel.optNullableString(json, "backdropHash");
                String savedFrameHash = NexusSocialProfileModel.optNullableString(json, "frameImageHash");
                String savedDoodleHash = NexusSocialProfileModel.optNullableString(json, "doodleImageHash");
                NexusSocialProfileConfig.recordSyncSuccess(selfUid, savedBackdropHash, savedFrameHash, savedDoodleHash, true);
                CACHE.remove(selfUid);
                return true;
            }
            NexusSocialProfileConfig.recordSyncError(selfUid, "HTTP " + res.status);
            FileLog.w("NexusSocialProfileManager PUT returned HTTP " + res.status);
            return false;
        } catch (Throwable e) {
            FileLog.e("NexusSocialProfileManager PUT failed", e);
            NexusSocialProfileConfig.recordSyncError(selfUid, "Network error");
            return false;
        }
    }

    /**
     * Fast, non-blocking cache lookup for {@code ProfileActivity}.
     */
    @Nullable
    public static NexusSocialProfileModel.RemoteProfileData getCachedProfile(long targetUserId) {
        if (targetUserId <= 0L || !NexusSocialProfileConfig.isShowOthersEnabled()) {
            return null;
        }
        NexusSocialProfileModel.RemoteProfileData data = CACHE.get(targetUserId);
        if (data == null || !data.found) {
            return null;
        }
        return data;
    }

    /**
     * Requests a full remote profile (backdrop style + art + avatar frame) asynchronously.
     */
    public static void requestProfile(int account, long targetUserId, boolean forceRefresh) {
        if (targetUserId <= 0L || !NexusSocialProfileConfig.isShowOthersEnabled()) {
            return;
        }
        String baseUrl = NexusSocialProfileConfig.getEffectiveServerUrl();
        if (TextUtils.isEmpty(baseUrl)) {
            return;
        }
        NexusSocialProfileModel.RemoteProfileData cached = CACHE.get(targetUserId);
        long now = System.currentTimeMillis();
        if (!forceRefresh && cached != null && cached.isFullProfileFetch) {
            if (now - cached.fetchedAtMs < FULL_PROFILE_TTL_MS) {
                return;
            }
        }
        if (!IN_FLIGHT_PROFILES.add(targetUserId)) {
            return;
        }
        NETWORK_EXECUTOR.execute(() -> {
            try {
                fetchFullProfileBlocking(account, targetUserId, baseUrl);
            } finally {
                IN_FLIGHT_PROFILES.remove(targetUserId);
            }
        });
    }

    /**
     * Ultra-fast, zero-allocation draw-path lookup for {@code ImageReceiver#draw}.
     * Schedules a debounced batch fetch when an unseen user's avatar is rendered.
     */
    @Nullable
    public static NexusAvatarFrameStyle getAvatarFrameForUser(int account, long targetUserId) {
        if (targetUserId <= 0L || !NexusSocialProfileConfig.isShowOthersEnabled()) {
            return null;
        }
        NexusSocialProfileModel.RemoteProfileData cached = CACHE.get(targetUserId);
        long now = System.currentTimeMillis();
        if (cached != null) {
            long ttl = cached.found ? POSITIVE_TTL_MS : NEGATIVE_TTL_MS;
            if (now - cached.fetchedAtMs >= ttl) {
                enqueueBatchFrameFetch(account, targetUserId);
            }
            return cached.found ? cached.avatarFrameStyle : null;
        }
        enqueueBatchFrameFetch(account, targetUserId);
        return null;
    }

    private static void enqueueBatchFrameFetch(int account, long targetUserId) {
        if (TextUtils.isEmpty(NexusSocialProfileConfig.getEffectiveServerUrl())) {
            return;
        }
        if (IN_FLIGHT_PROFILES.contains(targetUserId)) {
            return;
        }
        PENDING_BATCH_IDS.add(targetUserId);
        if (BATCH_SCHEDULED.compareAndSet(false, true)) {
            Runnable flush = () -> {
                BATCH_SCHEDULED.set(false);
                List<Long> batch = new ArrayList<>();
                synchronized (PENDING_BATCH_IDS) {
                    Iterator<Long> it = PENDING_BATCH_IDS.iterator();
                    while (it.hasNext() && batch.size() < MAX_BATCH_IDS) {
                        Long id = it.next();
                        it.remove();
                        if (id != null && id > 0L) {
                            batch.add(id);
                        }
                    }
                    if (!PENDING_BATCH_IDS.isEmpty()) {
                        enqueueBatchFrameFetch(account, PENDING_BATCH_IDS.iterator().next());
                    }
                }
                if (!batch.isEmpty()) {
                    NETWORK_EXECUTOR.execute(() -> fetchBatchFramesBlocking(account, batch));
                }
            };
            try {
                AndroidUtilities.runOnUIThread(flush, BATCH_DEBOUNCE_MS);
            } catch (Throwable ignored) {
                flush.run();
            }
        }
    }

    private static void fetchFullProfileBlocking(int account, long targetUserId, @NonNull String baseUrl) {
        long selfUid = getSelfUserId(account);
        if (selfUid <= 0L) {
            return;
        }
        NexusSocialProfileCrypto.DeviceIdentity identity = NexusSocialProfileConfig.getOrCreateIdentity(selfUid);
        if (identity == null) {
            return;
        }
        try {
            String path = "/v1/profile/" + targetUserId;
            HttpResult res = executeSignedRequest(baseUrl, "GET", path, null, identity, selfUid, null);
            if (res.status != 200 || res.body == null) {
                return;
            }
            JSONObject json = new JSONObject(new String(res.body, StandardCharsets.UTF_8));
            long now = System.currentTimeMillis();
            if (!json.optBoolean("found", false)) {
                putCache(targetUserId, new NexusSocialProfileModel.RemoteProfileData(
                        targetUserId, false, 0L, now, null, null, null, null, null, true));
                notifyProfileLoaded(account, targetUserId, false);
                return;
            }
            long updatedAt = json.optLong("updatedAt", now);
            String backdropHash = NexusSocialProfileModel.optNullableString(json, "backdropHash");
            String frameImageHash = NexusSocialProfileModel.optNullableString(json, "frameImageHash");
            String doodleImageHash = NexusSocialProfileModel.optNullableString(json, "doodleImageHash");

            File backdropFile = null;
            if (backdropHash != null) {
                backdropFile = fetchOrGetCachedAsset(baseUrl, identity, selfUid, targetUserId, "backdrop", backdropHash, "webp");
            }
            File frameFile = null;
            if (frameImageHash != null) {
                frameFile = fetchOrGetCachedAsset(baseUrl, identity, selfUid, targetUserId, "frame", frameImageHash, "png");
            }
            File doodleFile = null;
            if (doodleImageHash != null) {
                doodleFile = fetchOrGetCachedAsset(baseUrl, identity, selfUid, targetUserId, "doodle", doodleImageHash, "png");
            }

            NexusSocialProfileModel.ProfileVisualSnapshot visual = NexusSocialProfileModel.parseRemoteProfileStyle(
                    json.optJSONObject("profileStyle"), updatedAt, backdropFile, backdropHash);
            NexusAvatarFrameStyle frameStyle = NexusSocialProfileModel.parseRemoteAvatarFrame(
                    json.optJSONObject("avatarFrame"), frameFile, doodleFile);

            if (frameFile != null || doodleFile != null) {
                NexusAvatarFrameRenderer.clearMissingPaths();
            }

            NexusSocialProfileModel.RemoteProfileData data = new NexusSocialProfileModel.RemoteProfileData(
                    targetUserId,
                    visual != null || frameStyle != null,
                    updatedAt,
                    now,
                    visual,
                    backdropHash,
                    frameStyle,
                    frameImageHash,
                    doodleImageHash,
                    true
            );
            android.util.Log.i(TAG, "GET /v1/profile/" + targetUserId
                    + " found=" + data.found
                    + " hasVisual=" + (visual != null)
                    + " hasFrame=" + (frameStyle != null));
            putCache(targetUserId, data);
            notifyProfileLoaded(account, targetUserId, frameStyle != null);
        } catch (Throwable e) {
            FileLog.e("NexusSocialProfileManager fetchFullProfile failed uid=" + targetUserId, e);
        }
    }

    private static void fetchBatchFramesBlocking(int account, @NonNull List<Long> userIds) {
        String baseUrl = NexusSocialProfileConfig.getEffectiveServerUrl();
        if (TextUtils.isEmpty(baseUrl)) {
            return;
        }
        long selfUid = getSelfUserId(account);
        if (selfUid <= 0L) {
            return;
        }
        NexusSocialProfileCrypto.DeviceIdentity identity = NexusSocialProfileConfig.getOrCreateIdentity(selfUid);
        if (identity == null) {
            return;
        }
        StringBuilder idsParam = new StringBuilder();
        for (int i = 0; i < userIds.size(); i++) {
            if (i > 0) idsParam.append(',');
            idsParam.append(userIds.get(i));
        }
        try {
            HttpResult res = executeSignedRequest(baseUrl, "GET", "/v1/profiles", "ids=" + idsParam, identity, selfUid, null);
            if (res.status != 200 || res.body == null) {
                return;
            }
            JSONObject root = new JSONObject(new String(res.body, StandardCharsets.UTF_8));
            JSONObject framesMap = root.optJSONObject("frames");
            long now = System.currentTimeMillis();
            boolean anyFrameLoaded = false;
            for (Long uid : userIds) {
                if (uid == null || uid <= 0L) continue;
                JSONObject item = framesMap != null ? framesMap.optJSONObject(String.valueOf(uid)) : null;
                NexusSocialProfileModel.RemoteProfileData existing = CACHE.get(uid);
                if (item == null) {
                    // Preserve a recent positive full profile (user may share backdrop without avatar frame),
                    // otherwise mark as non-full so opening ProfileActivity still fetches full profile.
                    if (existing == null || !existing.isFullProfileFetch || !existing.found) {
                        putCache(uid, new NexusSocialProfileModel.RemoteProfileData(
                                uid, false, 0L, now, null, null, null, null, null, false));
                    }
                    continue;
                }
                long updatedAt = item.optLong("updatedAt", now);
                String frameHash = NexusSocialProfileModel.optNullableString(item, "frameImageHash");
                String doodleHash = NexusSocialProfileModel.optNullableString(item, "doodleImageHash");
                File frameFile = frameHash != null
                        ? fetchOrGetCachedAsset(baseUrl, identity, selfUid, uid, "frame", frameHash, "png")
                        : null;
                File doodleFile = doodleHash != null
                        ? fetchOrGetCachedAsset(baseUrl, identity, selfUid, uid, "doodle", doodleHash, "png")
                        : null;
                NexusAvatarFrameStyle frameStyle = NexusSocialProfileModel.parseRemoteAvatarFrame(
                        item.optJSONObject("avatarFrame"), frameFile, doodleFile);
                if (frameFile != null || doodleFile != null) {
                    NexusAvatarFrameRenderer.clearMissingPaths();
                }
                if (frameStyle != null) {
                    anyFrameLoaded = true;
                }
                mergeBatchFrameIntoCache(uid, now, updatedAt, frameStyle, frameHash, doodleHash);
            }
            if (anyFrameLoaded) {
                notifyAvatarsUpdated(account);
            }
        } catch (Throwable e) {
            FileLog.e("NexusSocialProfileManager fetchBatchFrames failed", e);
        }
    }

    static void mergeBatchFrameIntoCache(
            long uid,
            long now,
            long updatedAt,
            @Nullable NexusAvatarFrameStyle frameStyle,
            @Nullable String frameHash,
            @Nullable String doodleHash) {
        NexusSocialProfileModel.RemoteProfileData existing = CACHE.get(uid);
        // Only keep full-profile flag if we already fetched THIS exact updatedAt revision with found=true.
        // Never let a batch frame response mask an outdated negative/stale full-profile entry.
        boolean fullStillValid = existing != null
                && existing.isFullProfileFetch
                && existing.found
                && existing.updatedAt == updatedAt;
        putCache(uid, new NexusSocialProfileModel.RemoteProfileData(
                uid,
                frameStyle != null || (fullStillValid && existing.profileVisual != null),
                updatedAt,
                now,
                fullStillValid ? existing.profileVisual : null,
                fullStillValid ? existing.backdropHash : null,
                frameStyle,
                frameHash,
                doodleHash,
                fullStillValid
        ));
    }

    static void putCacheForTesting(long uid, @NonNull NexusSocialProfileModel.RemoteProfileData data) {
        putCache(uid, data);
    }

    @Nullable
    private static File fetchOrGetCachedAsset(
            @NonNull String baseUrl,
            @NonNull NexusSocialProfileCrypto.DeviceIdentity identity,
            long selfUid,
            long targetUid,
            @NonNull String assetType,
            @NonNull String hash,
            @NonNull String ext) {
        if (!hash.matches("^[a-fA-F0-9]{16,64}$")) {
            return null;
        }
        File dir = getCacheDir();
        if (!dir.exists() && !dir.mkdirs()) {
            return null;
        }
        File target = new File(dir, assetType + "_" + targetUid + "_" + hash + "." + ext);
        if (target.isFile() && target.length() > 0) {
            //noinspection ResultOfMethodCallIgnored
            target.setLastModified(System.currentTimeMillis());
            return target;
        }
        try {
            String path = "/v1/art/" + targetUid + "/" + assetType + "/" + hash;
            HttpResult res = executeSignedRequest(baseUrl, "GET", path, null, identity, selfUid, null);
            if (res.status != 200 || res.body == null || res.body.length == 0 || res.body.length > MAX_ASSET_DOWNLOAD_BYTES) {
                return null;
            }
            File tmp = new File(dir, target.getName() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(res.body);
                fos.flush();
            }
            if (tmp.renameTo(target)) {
                pruneDiskCacheIfNeeded(dir);
                return target;
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return null;
        } catch (Throwable e) {
            FileLog.e("NexusSocialProfileManager fetchAsset failed " + assetType + " uid=" + targetUid, e);
            return null;
        }
    }

    public static void clearMemoryCache() {
        CACHE.clear();
        PENDING_BATCH_IDS.clear();
    }

    public static void clearAllCaches() {
        clearMemoryCache();
        Runnable task = () -> {
            File dir = getCacheDir();
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f != null && f.isFile()) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
            }
        };
        if (Utilities.globalQueue != null) {
            Utilities.globalQueue.postRunnable(task);
        } else {
            task.run();
        }
    }

    static void setSuppressAutoSyncForTesting(boolean suppress) {
        suppressAutoSyncForTesting = suppress;
    }

    private static void putCache(long uid, @NonNull NexusSocialProfileModel.RemoteProfileData data) {
        if (CACHE.size() >= MAX_MEMORY_ENTRIES && !CACHE.containsKey(uid)) {
            long oldestKey = -1L;
            long oldestTime = Long.MAX_VALUE;
            for (ConcurrentHashMap.Entry<Long, NexusSocialProfileModel.RemoteProfileData> e : CACHE.entrySet()) {
                if (e.getValue().fetchedAtMs < oldestTime) {
                    oldestTime = e.getValue().fetchedAtMs;
                    oldestKey = e.getKey();
                }
            }
            if (oldestKey > 0L) {
                CACHE.remove(oldestKey);
            }
        }
        CACHE.put(uid, data);
    }

    private static void notifyProfileLoaded(int account, long targetUserId, boolean updateAvatars) {
        try {
            AndroidUtilities.runOnUIThread(() -> {
                NotificationCenter nc = NotificationCenter.getInstance(account);
                nc.postNotificationName(NotificationCenter.nexusSocialProfileDidLoad, targetUserId);
                if (updateAvatars) {
                    nc.postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_AVATAR);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static void notifyAvatarsUpdated(int account) {
        try {
            AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account)
                    .postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_AVATAR));
        } catch (Throwable ignored) {
        }
    }

    @NonNull
    public static File getCacheDir() {
        File base = null;
        try {
            base = ApplicationLoader.getFilesDirFixed();
        } catch (Throwable ignored) {
        }
        if (base == null && ApplicationLoader.applicationContext != null) {
            base = ApplicationLoader.applicationContext.getFilesDir();
        }
        if (base == null) {
            base = new File(System.getProperty("java.io.tmpdir", "/tmp"));
        }
        return new File(base, CACHE_DIR_NAME);
    }

    private static void pruneDiskCacheIfNeeded(@NonNull File dir) {
        try {
            File[] files = dir.listFiles();
            if (files == null || files.length == 0) return;
            long total = 0L;
            for (File f : files) {
                if (f != null && f.isFile()) total += f.length();
            }
            if (total <= MAX_DISK_CACHE_BYTES) return;
            Arrays.sort(files, Comparator.comparingLong(File::lastModified));
            long targetBytes = (MAX_DISK_CACHE_BYTES * 3L) / 4L;
            for (File f : files) {
                if (total <= targetBytes) break;
                if (f != null && f.isFile()) {
                    long len = f.length();
                    if (f.delete()) {
                        total -= len;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @Nullable
    static byte[] compressBackdropToWebp(@Nullable File sourceFile, int maxBytes) {
        if (sourceFile == null || !sourceFile.isFile() || sourceFile.length() <= 0) {
            return null;
        }
        Bitmap decoded = decodeScaled(sourceFile, 1080);
        if (decoded == null) {
            return null;
        }
        try {
            @SuppressWarnings("deprecation")
            Bitmap.CompressFormat format = Build.VERSION.SDK_INT >= 30
                    ? Bitmap.CompressFormat.WEBP_LOSSY
                    : Bitmap.CompressFormat.WEBP;
            int[] qualities = {82, 70, 56};
            Bitmap current = decoded;
            for (int attempt = 0; attempt < 2; attempt++) {
                if (attempt == 1) {
                    Bitmap smaller = scaleDown(current, 760);
                    if (smaller != current) {
                        if (current != decoded && !current.isRecycled()) current.recycle();
                        current = smaller;
                    }
                }
                for (int q : qualities) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    if (current.compress(format, q, bos) && bos.size() > 0 && bos.size() <= maxBytes) {
                        return bos.toByteArray();
                    }
                }
            }
            if (current != decoded && !current.isRecycled()) {
                current.recycle();
            }
            return null;
        } catch (Throwable e) {
            FileLog.e("NexusSocialProfileManager compressBackdropToWebp failed", e);
            return null;
        } finally {
            if (!decoded.isRecycled()) {
                decoded.recycle();
            }
        }
    }

    @Nullable
    static byte[] compressOverlayToPngOrWebp(@Nullable File sourceFile, int maxBytes) {
        if (sourceFile == null || !sourceFile.isFile() || sourceFile.length() <= 0) {
            return null;
        }
        Bitmap decoded = decodeScaled(sourceFile, 384);
        if (decoded == null) {
            return null;
        }
        try {
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            if (decoded.compress(Bitmap.CompressFormat.PNG, 100, png) && png.size() > 0 && png.size() <= maxBytes) {
                return png.toByteArray();
            }
            @SuppressWarnings("deprecation")
            Bitmap.CompressFormat webp = Build.VERSION.SDK_INT >= 30
                    ? Bitmap.CompressFormat.WEBP_LOSSY
                    : Bitmap.CompressFormat.WEBP;
            for (int q : new int[]{85, 70, 55}) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                if (decoded.compress(webp, q, bos) && bos.size() > 0 && bos.size() <= maxBytes) {
                    return bos.toByteArray();
                }
            }
            return null;
        } catch (Throwable e) {
            FileLog.e("NexusSocialProfileManager compressOverlay failed", e);
            return null;
        } finally {
            if (!decoded.isRecycled()) {
                decoded.recycle();
            }
        }
    }

    @Nullable
    private static Bitmap decodeScaled(@NonNull File file, int maxDim) {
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
            Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (bmp == null) return null;
            Bitmap scaled = scaleDown(bmp, maxDim);
            if (scaled != bmp && !bmp.isRecycled()) {
                bmp.recycle();
            }
            return scaled;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @NonNull
    private static Bitmap scaleDown(@NonNull Bitmap src, int maxDim) {
        int w = src.getWidth();
        int h = src.getHeight();
        int longest = Math.max(w, h);
        if (longest <= maxDim) {
            return src;
        }
        float ratio = (float) maxDim / longest;
        return Bitmap.createScaledBitmap(src, Math.max(1, Math.round(w * ratio)), Math.max(1, Math.round(h * ratio)), true);
    }

    private static long getSelfUserId(int account) {
        try {
            if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) {
                return 0L;
            }
            UserConfig uc = UserConfig.getInstance(account);
            return uc != null && uc.isClientActivated() ? uc.getClientUserId() : 0L;
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static final class HttpResult {
        final int status;
        @Nullable final byte[] body;

        HttpResult(int status, @Nullable byte[] body) {
            this.status = status;
            this.body = body;
        }
    }

    @NonNull
    private static HttpResult executeSignedRequest(
            @NonNull String baseUrl,
            @NonNull String method,
            @NonNull String canonicalPath,
            @Nullable String query,
            @NonNull NexusSocialProfileCrypto.DeviceIdentity identity,
            long selfUid,
            @Nullable byte[] bodyBytes) throws Exception {
        String fullUrl = baseUrl + canonicalPath + (TextUtils.isEmpty(query) ? "" : "?" + query);
        long tsSec = System.currentTimeMillis() / 1000L;
        String sig = NexusSocialProfileCrypto.signRequest(identity, method, canonicalPath, selfUid, tsSec, bodyBytes);

        HttpURLConnection conn = (HttpURLConnection) new URL(fullUrl).openConnection();
        try {
            conn.setRequestMethod(method);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setUseCaches(false);
            conn.setRequestProperty("X-Nexus-Uid", String.valueOf(selfUid));
            conn.setRequestProperty("X-Nexus-Ts", String.valueOf(tsSec));
            conn.setRequestProperty("X-Nexus-Pub", identity.publicKeySpkiB64u);
            conn.setRequestProperty("X-Nexus-Sig", sig);
            if (bodyBytes != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setFixedLengthStreamingMode(bodyBytes.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bodyBytes);
                    os.flush();
                }
            }
            int code = conn.getResponseCode();
            InputStream stream = code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream();
            byte[] respBody = stream != null ? readBounded(stream, MAX_ASSET_DOWNLOAD_BYTES) : null;
            return new HttpResult(code, respBody);
        } finally {
            conn.disconnect();
        }
    }

    @Nullable
    private static byte[] readBounded(@NonNull InputStream in, int maxBytes) throws Exception {
        try (InputStream stream = in; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = stream.read(buf)) >= 0) {
                total += n;
                if (total > maxBytes) {
                    return null;
                }
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }
}
