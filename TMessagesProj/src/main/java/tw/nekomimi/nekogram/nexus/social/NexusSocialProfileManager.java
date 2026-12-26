package tw.nekomimi.nekogram.nexus.social;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.SystemClock;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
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

    private static final String CACHE_DIR_NAME = "nexus_social_cache";
    private static final long FULL_PROFILE_TTL_MS = 60 * 1000L;
    private static final long POSITIVE_TTL_MS = 5 * 60 * 1000L;
    private static final long NEGATIVE_TTL_MS = 15 * 60 * 1000L;
    private static final int MAX_MEMORY_ENTRIES = 1024;
    private static final long MAX_DISK_CACHE_BYTES = 24L * 1024L * 1024L;
    private static final int MAX_BACKDROP_UPLOAD_BYTES = 250 * 1024;
    private static final int MAX_FRAME_UPLOAD_BYTES = 160 * 1024;
    private static final long SYNC_DEBOUNCE_MS = 5_000L;
    private static final int MAX_SYNC_RETRIES = 6;
    /** Stored instead of a digest once the server confirmed that nothing of ours is left there. */
    private static final String DIGEST_NOTHING_PUBLISHED = "none";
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
    private static final Set<Long> IN_FLIGHT_BATCH_IDS = ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean BATCH_SCHEDULED = new AtomicBoolean(false);
    private static final NexusSocialBackoff BATCH_BACKOFF = new NexusSocialBackoff(5_000L, 10L * 60_000L);
    private static final NexusSocialBackoff SYNC_BACKOFF = new NexusSocialBackoff(30_000L, 30L * 60_000L);
    private static final AtomicBoolean STARTUP_SYNC_TRIGGERED = new AtomicBoolean(false);

    private static final Object SYNC_LOCK = new Object();
    @Nullable
    private static Runnable pendingSyncRunnable;
    private static int syncRetries;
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
        synchronized (SYNC_LOCK) {
            syncRetries = 0;
        }
        scheduleSync(account, immediate ? 0L : SYNC_DEBOUNCE_MS);
    }

    private static void scheduleSync(int account, long delayMs) {
        if (suppressAutoSyncForTesting || !NexusSocialApi.isConfigured()) {
            return;
        }
        synchronized (SYNC_LOCK) {
            if (pendingSyncRunnable != null) {
                AndroidUtilities.cancelRunOnUIThread(pendingSyncRunnable);
            }
            pendingSyncRunnable = () -> NETWORK_EXECUTOR.execute(() -> syncMyProfileBlocking(account, false));
            AndroidUtilities.runOnUIThread(pendingSyncRunnable, delayMs);
        }
    }

    /** A change made without a connection is published later instead of being lost. */
    private static void onSyncFailed(int account, long selfUid, @NonNull String error, long retryAfterMs, boolean retry) {
        NexusSocialProfileConfig.recordSyncError(selfUid, error);
        long delayMs = SYNC_BACKOFF.onFailure(SystemClock.elapsedRealtime(), retryAfterMs);
        synchronized (SYNC_LOCK) {
            if (!retry || syncRetries >= MAX_SYNC_RETRIES) {
                return;
            }
            syncRetries++;
        }
        scheduleSync(account, delayMs);
    }

    private static void onSyncFailed(int account, long selfUid, @NonNull Exception e) {
        boolean notConfirmed = e instanceof NexusSocialApi.NotConfirmedException;
        FileLog.e("NexusSocialProfileManager sync failed", e);
        onSyncFailed(account, selfUid, notConfirmed
                ? NexusSocialProfileConfig.ERROR_NOT_CONFIRMED
                : NexusSocialProfileConfig.ERROR_NETWORK, 0L, true);
    }

    private static void onSyncFailed(int account, long selfUid, @NonNull NexusSocialApi.Response res) {
        FileLog.w("NexusSocialProfileManager sync returned HTTP " + res.status);
        // Repeating a request the server considers malformed can't succeed.
        boolean retry = res.status == 429 || res.status >= 500;
        onSyncFailed(account, selfUid, "HTTP " + res.status, res.retryAfterMs, retry);
    }

    private static void onSyncSucceeded(long selfUid) {
        SYNC_BACKOFF.onSuccess();
        synchronized (SYNC_LOCK) {
            syncRetries = 0;
        }
        CACHE.remove(selfUid);
    }

    public static void syncMyProfileNowAsync(int account, boolean forceUploadAssets,
                                             @NonNull Utilities.Callback<Boolean> onComplete) {
        NETWORK_EXECUTOR.execute(() -> {
            boolean synced = syncMyProfileBlocking(account, forceUploadAssets);
            AndroidUtilities.runOnUIThread(() -> onComplete.run(synced));
        });
    }

    /** False in builds without the bot that lets Telegram confirm accounts: nothing is sent then. */
    public static boolean isOwnershipCheckAvailable() {
        return NexusSocialApi.hasBot();
    }

    public static boolean syncMyProfileBlocking(int account, boolean forceUploadAssets) {
        if (!NexusSocialApi.isConfigured()) {
            return false;
        }
        long selfUid = getSelfUserId(account);
        if (selfUid <= 0L) {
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

        String lastDigest = NexusSocialProfileConfig.getLastPublishedDigest(selfUid);
        if (!willPublishBackdrop && !willPublishFrame) {
            // After a reinstall this device doesn't know about an older profile, so an explicit
            // "don't share" always reaches the server once. Merely having no customization does not:
            // it may belong to another phone.
            boolean sharingOff = visibility == NexusSocialProfileConfig.VisibilityMode.NOBODY
                    || (!shareBackdrop && !shareFrame);
            boolean mustDelete = NexusSocialProfileConfig.hasEverSynced(selfUid)
                    || (sharingOff && !DIGEST_NOTHING_PUBLISHED.equals(lastDigest));
            if (!mustDelete) {
                return true;
            }
            try {
                NexusSocialApi.Response del = NexusSocialApi.request(account, selfUid, "DELETE", "/v1/profile", null);
                if (del.status != 200) {
                    onSyncFailed(account, selfUid, del);
                    return false;
                }
                NexusSocialProfileConfig.recordSyncSuccess(selfUid, null, null, null, false);
                NexusSocialProfileConfig.setLastPublishedDigest(selfUid, DIGEST_NOTHING_PUBLISHED);
                onSyncSucceeded(selfUid);
                return true;
            } catch (Exception e) {
                onSyncFailed(account, selfUid, e);
                return false;
            }
        }

        // Prepare binary assets only when their content hash differs from last synced hash
        JSONObject expectedHashes = new JSONObject();
        String backdropB64 = null;
        boolean clearBackdrop = false;
        if (willPublishBackdrop && ownVisual.mode == NexusProfileConfig.BackdropMode.CUSTOM_IMAGE) {
            File backdropFile = NexusProfileConfig.getCustomBackdropFile();
            byte[] encoded = compressBackdropToWebp(backdropFile, MAX_BACKDROP_UPLOAD_BYTES);
            if (encoded != null && encoded.length > 0) {
                String hash = NexusSocialProfileCrypto.shortSha256Hex(encoded);
                putQuietly(expectedHashes, "backdrop", hash);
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
                    putQuietly(expectedHashes, "frameImage", hash);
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
                    putQuietly(expectedHashes, "doodleImage", hash);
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

        List<Long> allowIds = NexusSocialProfileConfig.getAllowUserIds(selfUid);
        List<Long> blockIds = NexusSocialProfileConfig.getBlockUserIds(selfUid);
        // Everything that defines the published look, with images represented by their hashes.
        JSONObject look = NexusSocialProfileModel.buildPutPayloadJson(
                visibility, allowIds, blockIds, shareBackdrop, shareFrame, ownVisual, frameEnabled, ownFrame,
                null, clearBackdrop, null, clearFrameImg, null, clearDoodleImg, expectedHashes);
        String digest = NexusSocialProfileCrypto.sha256Hex(
                (NexusSocialApi.baseUrl() + "\n" + look).getBytes(StandardCharsets.UTF_8));
        if (!forceUploadAssets && digest.equals(lastDigest)) {
            return true;
        }
        JSONObject payload = NexusSocialProfileModel.buildPutPayloadJson(
                visibility, allowIds, blockIds, shareBackdrop, shareFrame, ownVisual, frameEnabled, ownFrame,
                backdropB64, clearBackdrop, frameImgB64, clearFrameImg, doodleImgB64, clearDoodleImg, expectedHashes);

        try {
            NexusSocialApi.Response res = NexusSocialApi.request(account, selfUid, "PUT", "/v1/profile",
                    payload.toString().getBytes(StandardCharsets.UTF_8));
            if (res.status == 409 && !forceUploadAssets && "assets_required".equals(res.errorCode())) {
                // Another phone replaced the images this one had uploaded earlier.
                return syncMyProfileBlocking(account, true);
            }
            if (res.status != 200) {
                onSyncFailed(account, selfUid, res);
                return false;
            }
            JSONObject json = res.json();
            NexusSocialProfileConfig.recordSyncSuccess(
                    selfUid,
                    NexusSocialProfileModel.optNullableString(json, "backdropHash"),
                    NexusSocialProfileModel.optNullableString(json, "frameImageHash"),
                    NexusSocialProfileModel.optNullableString(json, "doodleImageHash"),
                    true);
            // Without a digest the next start syncs again, which lets the server finish erasing old images.
            NexusSocialProfileConfig.setLastPublishedDigest(selfUid,
                    json.optBoolean("cleanupPending", false) ? null : digest);
            onSyncSucceeded(selfUid);
            return true;
        } catch (Exception e) {
            onSyncFailed(account, selfUid, e);
            return false;
        }
    }

    private static void putQuietly(@NonNull JSONObject target, @NonNull String key, @NonNull String value) {
        try {
            target.put(key, value);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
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
        if (!NexusSocialApi.isConfigured()) {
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
                fetchFullProfileBlocking(account, targetUserId);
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

    /** Runs on every redraw of an unknown avatar, so the cheapest checks come first. */
    private static void enqueueBatchFrameFetch(int account, long targetUserId) {
        if (IN_FLIGHT_BATCH_IDS.contains(targetUserId) || IN_FLIGHT_PROFILES.contains(targetUserId)
                || !BATCH_BACKOFF.canTry(SystemClock.elapsedRealtime())
                || !NexusSocialApi.isConfigured()) {
            return;
        }
        PENDING_BATCH_IDS.add(targetUserId);
        if (BATCH_SCHEDULED.compareAndSet(false, true)) {
            AndroidUtilities.runOnUIThread(() -> flushBatch(account), BATCH_DEBOUNCE_MS);
        }
    }

    private static void flushBatch(int account) {
        BATCH_SCHEDULED.set(false);
        List<Long> batch = new ArrayList<>();
        Long next = null;
        synchronized (PENDING_BATCH_IDS) {
            Iterator<Long> it = PENDING_BATCH_IDS.iterator();
            while (it.hasNext() && batch.size() < MAX_BATCH_IDS) {
                batch.add(it.next());
                it.remove();
            }
            if (it.hasNext()) {
                next = it.next();
            }
        }
        if (batch.isEmpty()) {
            return;
        }
        // Until the answer arrives, redraws of these avatars must not ask again.
        IN_FLIGHT_BATCH_IDS.addAll(batch);
        NETWORK_EXECUTOR.execute(() -> {
            try {
                if (BATCH_BACKOFF.canTry(SystemClock.elapsedRealtime())) {
                    fetchBatchFramesBlocking(account, batch);
                }
            } finally {
                IN_FLIGHT_BATCH_IDS.removeAll(batch);
            }
        });
        if (next != null) {
            enqueueBatchFrameFetch(account, next);
        }
    }

    private static void fetchFullProfileBlocking(int account, long targetUserId) {
        long selfUid = getSelfUserId(account);
        if (selfUid <= 0L) {
            return;
        }
        try {
            NexusSocialApi.Response res =
                    NexusSocialApi.request(account, selfUid, "GET", "/v1/profile/" + targetUserId, null);
            if (res.status != 200) {
                FileLog.w("NexusSocialProfileManager profile returned HTTP " + res.status);
                return;
            }
            JSONObject json = res.json();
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
                backdropFile = fetchOrGetCachedAsset(account, selfUid, targetUserId, "backdrop", backdropHash, "webp");
            }
            File frameFile = null;
            if (frameImageHash != null) {
                frameFile = fetchOrGetCachedAsset(account, selfUid, targetUserId, "frame", frameImageHash, "png");
            }
            File doodleFile = null;
            if (doodleImageHash != null) {
                doodleFile = fetchOrGetCachedAsset(account, selfUid, targetUserId, "doodle", doodleImageHash, "png");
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
            putCache(targetUserId, data);
            notifyProfileLoaded(account, targetUserId, frameStyle != null);
        } catch (Throwable e) {
            FileLog.e("NexusSocialProfileManager fetchFullProfile failed", e);
        }
    }

    private static void fetchBatchFramesBlocking(int account, @NonNull List<Long> userIds) {
        long selfUid = getSelfUserId(account);
        if (selfUid <= 0L) {
            return;
        }
        try {
            JSONArray ids = new JSONArray();
            for (Long uid : userIds) {
                ids.put(String.valueOf(uid));
            }
            byte[] body = new JSONObject().put("ids", ids).toString().getBytes(StandardCharsets.UTF_8);
            NexusSocialApi.Response res = NexusSocialApi.request(account, selfUid, "POST", "/v1/profiles", body);
            if (res.status != 200) {
                BATCH_BACKOFF.onFailure(SystemClock.elapsedRealtime(), res.retryAfterMs);
                FileLog.w("NexusSocialProfileManager frames returned HTTP " + res.status);
                return;
            }
            JSONObject root = res.json();
            BATCH_BACKOFF.onSuccess();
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
                        ? fetchOrGetCachedAsset(account, selfUid, uid, "frame", frameHash, "png")
                        : null;
                File doodleFile = doodleHash != null
                        ? fetchOrGetCachedAsset(account, selfUid, uid, "doodle", doodleHash, "png")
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
        } catch (Exception e) {
            BATCH_BACKOFF.onFailure(SystemClock.elapsedRealtime(), 0L);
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
            int account,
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
            NexusSocialApi.Response res = NexusSocialApi.request(account, selfUid, "GET", path, null);
            if (res.status != 200 || res.body == null || res.body.length == 0) {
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
            FileLog.e("NexusSocialProfileManager fetchAsset failed " + assetType, e);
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
        BATCH_BACKOFF.onSuccess();
        SYNC_BACKOFF.onSuccess();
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
}
