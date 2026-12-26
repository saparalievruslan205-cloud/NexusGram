package tw.nekomimi.nekogram.nexus.push;

import android.content.Context;
import android.net.Uri;
import android.os.PowerManager;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.firebase.FirebaseOptions;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.PushListenerController;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Coordinates End-to-End Encrypted Telegram WebPush ({@code token_type = 10}) delivered over
 * high-priority Google Firebase Cloud Messaging (FCM) via an open-source stateless relay.
 *
 * <p>On aggressive OEM ROMs (ColorOS Hans, HyperOS, OriginOS, HarmonyOS), incoming FCM
 * high-priority broadcasts ({@code com.google.android.c2dm.intent.RECEIVE}) unfreeze the app
 * immediately even when background TCP sockets have been destroyed by {@code OAppNetControlService}.
 */
public final class NexusWebPushManager {

    private static final String LOG_TAG = "NexusPush";
    public static final String FCM_KEY_MARKER = "nexus_wp";
    public static final String FCM_KEY_MODE = "mode";
    public static final String FCM_KEY_CONTENT_ENCODING = "ce";
    public static final String FCM_KEY_ENCRYPTION = "enc";
    public static final String FCM_KEY_CRYPTO_KEY = "ck";
    public static final String FCM_KEY_BODY = "body";

    public static final String MODE_E2EE = "e2ee";
    public static final String MODE_WAKE = "wake";

    private static final long WAKE_SYNC_HOLD_MS = 6_000L;
    private static final long MAX_WAKELOCK_MS = 18_000L;

    private static volatile String lastFcmToken;
    private static volatile String lastRegisteredSubscriptionJson;
    private static volatile long lastRegistrationDispatchElapsedMs;
    private static volatile long lastPushReceivedWallMs;

    private NexusWebPushManager() {
    }

    public static boolean isRealFirebaseConfigured(@Nullable Context context) {
        Context appContext = context != null ? context.getApplicationContext() : ApplicationLoader.applicationContext;
        if (appContext == null) {
            return false;
        }
        try {
            FirebaseOptions options = FirebaseOptions.fromResource(appContext);
            if (options == null) {
                return false;
            }
            String projectId = options.getProjectId();
            String apiKey = options.getApiKey();
            if (TextUtils.isEmpty(projectId) || "nekogram-pro-local".equals(projectId)) {
                return false;
            }
            if (TextUtils.isEmpty(apiKey) || "LOCAL_BUILD_PLACEHOLDER".equals(apiKey)) {
                return false;
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Nullable
    public static String normalizeRelayBaseUrl(@Nullable String rawUrl) {
        if (TextUtils.isEmpty(rawUrl)) {
            return null;
        }
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        Uri uri;
        try {
            uri = Uri.parse(trimmed);
        } catch (Throwable ignored) {
            return null;
        }
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())) {
            return null;
        }
        String host = uri.getHost();
        if (TextUtils.isEmpty(host) || host.contains(" ")) {
            return null;
        }
        if (uri.getQuery() != null || uri.getFragment() != null) {
            return null;
        }
        return trimmed;
    }

    public static boolean isValidRelayBaseUrl(@Nullable String rawUrl) {
        return normalizeRelayBaseUrl(rawUrl) != null;
    }

    /**
     * Returns true when the app should register Telegram WebPush ({@code token_type = 10})
     * backed by real FCM and a configured HTTPS relay.
     */
    public static boolean shouldUseWebPushRelay(@Nullable Context context) {
        if (!NexusPushConfig.isWebPushFcmEnabled()) {
            return false;
        }
        if (!isRealFirebaseConfigured(context)) {
            return false;
        }
        return normalizeRelayBaseUrl(NexusPushConfig.getEffectiveWebPushRelayUrl()) != null;
    }

    public static boolean isWebPushRegistered() {
        return SharedConfig.pushType == PushListenerController.PUSH_TYPE_WEBPUSH
                && !TextUtils.isEmpty(SharedConfig.pushString)
                && SharedConfig.pushString.startsWith("{");
    }

    public static long getLastPushReceivedWallMs() {
        return lastPushReceivedWallMs;
    }

    @Nullable
    public static String buildEndpointUrl(@Nullable String relayBaseUrl, @Nullable String fcmToken, boolean wakeOnly) {
        String normalizedBase = normalizeRelayBaseUrl(relayBaseUrl);
        if (normalizedBase == null || TextUtils.isEmpty(fcmToken)) {
            return null;
        }
        String encodedToken = NexusWebPushCrypto.base64UrlEncode(fcmToken.trim().getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(normalizedBase.length() + encodedToken.length() + 24);
        sb.append(normalizedBase).append("/v1/fcm/").append(encodedToken);
        if (wakeOnly) {
            sb.append("?mode=wake");
        }
        return sb.toString();
    }

    /**
     * Called when FirebaseMessaging yields a real FCM registration token.
     */
    public static void onFcmTokenAvailable(@Nullable Context context, @Nullable String fcmToken) {
        if (TextUtils.isEmpty(fcmToken)) {
            return;
        }
        lastFcmToken = fcmToken;
        Context appContext = context != null ? context.getApplicationContext() : ApplicationLoader.applicationContext;
        if (!shouldUseWebPushRelay(appContext)) {
            return;
        }
        String relayUrl = NexusPushConfig.getEffectiveWebPushRelayUrl();
        boolean wakeOnly = NexusPushConfig.isWebPushWakeOnlyMode();
        String endpoint = buildEndpointUrl(relayUrl, fcmToken, wakeOnly);
        if (TextUtils.isEmpty(endpoint)) {
            return;
        }
        NexusWebPushCrypto.KeyMaterial keys = NexusWebPushCrypto.getOrCreateKeyMaterial(appContext);
        if (keys == null) {
            Log.w(LOG_TAG, "WebPush key generation failed");
            return;
        }
        try {
            String subscriptionJson = NexusWebPushCrypto.buildSubscriptionJson(endpoint, keys);
            long nowElapsed = android.os.SystemClock.elapsedRealtime();
            if (subscriptionJson.equals(lastRegisteredSubscriptionJson)
                    && (nowElapsed - lastRegistrationDispatchElapsedMs) < 5_000L) {
                return;
            }
            lastRegisteredSubscriptionJson = subscriptionJson;
            lastRegistrationDispatchElapsedMs = nowElapsed;

            String previousToken = SharedConfig.pushString;
            int previousType = SharedConfig.pushType;
            if (previousType == PushListenerController.PUSH_TYPE_WEBPUSH
                    && !TextUtils.isEmpty(previousToken)
                    && !previousToken.equals(subscriptionJson)) {
                unregisterSpecificToken(previousType, previousToken);
            }
            SharedConfig.pushStringStatus = wakeOnly ? "__WEBPUSH_FCM_WAKE__" : "__WEBPUSH_FCM_E2EE__";
            Log.i(LOG_TAG, "Registering Telegram WebPush(10) relay=" + extractHostSafe(relayUrl) + " mode=" + (wakeOnly ? MODE_WAKE : MODE_E2EE));
            PushListenerController.sendRegistrationToServer(PushListenerController.PUSH_TYPE_WEBPUSH, subscriptionJson);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static void unregisterSpecificToken(int tokenType, @NonNull String token) {
        if (Utilities.stageQueue == null) {
            return;
        }
        Utilities.stageQueue.postRunnable(() -> {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                try {
                    UserConfig uc = UserConfig.getInstance(a);
                    if (uc == null || !uc.isClientActivated()) {
                        continue;
                    }
                    TL_account.unregisterDevice req = new TL_account.unregisterDevice();
                    req.token_type = tokenType;
                    req.token = token;
                    for (int b = 0; b < UserConfig.MAX_ACCOUNT_COUNT; b++) {
                        UserConfig other = UserConfig.getInstance(b);
                        if (b != a && other != null && other.isClientActivated()) {
                            req.other_uids.add(other.getClientUserId());
                        }
                    }
                    ConnectionsManager.getInstance(a).sendRequest(req, null);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
        });
    }

    /**
     * Re-applies WebPush registration after the user toggles WebPush settings, changes relay URL,
     * or switches between E2EE and Wake-Only mode.
     */
    public static void refreshRegistration(@Nullable Context context) {
        Context appContext = context != null ? context.getApplicationContext() : ApplicationLoader.applicationContext;
        if (shouldUseWebPushRelay(appContext)) {
            String cachedToken = lastFcmToken;
            if (!TextUtils.isEmpty(cachedToken)) {
                onFcmTokenAvailable(appContext, cachedToken);
            } else if (ApplicationLoader.getPushProvider().hasServices()) {
                ApplicationLoader.getPushProvider().onRequestPushToken();
            }
            return;
        }
        unregisterWebPushIfActive();
    }

    public static void unregisterWebPushIfActive() {
        final String existingToken = SharedConfig.pushString;
        final int existingType = SharedConfig.pushType;
        if (existingType != PushListenerController.PUSH_TYPE_WEBPUSH || TextUtils.isEmpty(existingToken)) {
            return;
        }
        Utilities.stageQueue.postRunnable(() -> {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                try {
                    UserConfig uc = UserConfig.getInstance(a);
                    if (uc == null || !uc.isClientActivated()) {
                        continue;
                    }
                    TL_account.unregisterDevice req = new TL_account.unregisterDevice();
                    req.token_type = existingType;
                    req.token = existingToken;
                    for (int b = 0; b < UserConfig.MAX_ACCOUNT_COUNT; b++) {
                        UserConfig other = UserConfig.getInstance(b);
                        if (b != a && other != null && other.isClientActivated()) {
                            req.other_uids.add(other.getClientUserId());
                        }
                    }
                    ConnectionsManager.getInstance(a).sendRequest(req, (response, error) -> {
                        if (error != null && BuildVars.LOGS_ENABLED) {
                            FileLog.d("WebPush unregister error: " + error.text);
                        }
                    });
                    uc.registeredForPush = false;
                    uc.saveConfig(false);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
            SharedConfig.pushString = "";
            SharedConfig.pushStringStatus = "__WEBPUSH_DISABLED__";
            SharedConfig.saveConfig();
            lastRegisteredSubscriptionJson = null;
            lastRegistrationDispatchElapsedMs = 0L;
            ConnectionsManager.setRegId(null, PushListenerController.PUSH_TYPE_FIREBASE, SharedConfig.pushStringStatus);
            NexusPushWatchdog.ensurePushConnections(true);
        });
    }

    public static boolean isWebPushFcmMessage(@Nullable Map<String, String> data) {
        return data != null && "1".equals(data.get(FCM_KEY_MARKER));
    }

    /**
     * Handles a high-priority FCM data message forwarded by the Nexus WebPush relay.
     * Runs synchronously on FirebaseMessagingService's background thread while holding a
     * bounded PARTIAL_WAKE_LOCK so OEM freezers (ColorOS Hans) cannot re-freeze the process
     * before notification posting and MTProto sync complete.
     */
    public static void handleIncomingFcmMessage(
            @Nullable Context context,
            @NonNull Map<String, String> data,
            long sentTimeMs
    ) {
        lastPushReceivedWallMs = System.currentTimeMillis();
        Context appContext = context != null ? context.getApplicationContext() : ApplicationLoader.applicationContext;
        if (appContext != null && ApplicationLoader.applicationContext == null) {
            ApplicationLoader.applicationContext = appContext;
        }
        PowerManager.WakeLock wakeLock = acquireWakeLock(appContext);
        try {
            String mode = data.get(FCM_KEY_MODE);
            String bodyB64 = data.get(FCM_KEY_BODY);
            String ce = data.get(FCM_KEY_CONTENT_ENCODING);
            String enc = data.get(FCM_KEY_ENCRYPTION);
            String ck = data.get(FCM_KEY_CRYPTO_KEY);

            boolean decryptedDispatched = false;
            if (!MODE_WAKE.equalsIgnoreCase(mode) && !TextUtils.isEmpty(bodyB64)) {
                NexusWebPushCrypto.KeyMaterial keys = NexusWebPushCrypto.getOrCreateKeyMaterial(appContext);
                if (keys != null) {
                    try {
                        byte[] cipherBytes = NexusWebPushCrypto.base64UrlDecode(bodyB64);
                        byte[] plainBytes = NexusWebPushCrypto.decrypt(keys, ce, enc, ck, cipherBytes);
                        String jsonStr = new String(plainBytes, StandardCharsets.UTF_8);
                        JSONObject unwrapped = parseAndUnwrapTelegramPayload(jsonStr);
                        if (unwrapped != null && hasActionableTelegramFields(unwrapped)) {
                            Log.i(LOG_TAG, "WebPush E2EE decrypted loc_key=" + unwrapped.optString("loc_key", ""));
                            PushListenerController.processWebPushJson(unwrapped, sentTimeMs > 0 ? sentTimeMs : System.currentTimeMillis());
                            decryptedDispatched = true;
                        }
                    } catch (Throwable e) {
                        Log.w(LOG_TAG, "WebPush E2EE decrypt failed; falling back to MTProto sync", e);
                        if (BuildVars.LOGS_ENABLED) {
                            FileLog.e("WebPush decrypt failed", e);
                        }
                    }
                }
            }

            if (!decryptedDispatched) {
                Log.i(LOG_TAG, "WebPush wake sync mode=" + (mode != null ? mode : MODE_WAKE));
                wakeAllAccountsOverMtproto();
            }
        } finally {
            releaseWakeLock(wakeLock);
        }
    }

    @VisibleForTesting
    @Nullable
    static JSONObject parseAndUnwrapTelegramPayload(@Nullable String jsonString) {
        if (TextUtils.isEmpty(jsonString)) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(jsonString);
            JSONObject inner = root.optJSONObject("data");
            if (inner == null) {
                return root;
            }
            JSONObject merged = new JSONObject(inner.toString());
            if (!merged.has("user_id") && root.has("user_id")) {
                merged.put("user_id", root.get("user_id"));
            }
            if (!merged.has("badge") && root.has("badge")) {
                merged.put("badge", root.get("badge"));
            }
            if (!merged.has("sound") && root.has("sound")) {
                merged.put("sound", root.get("sound"));
            }
            if (!merged.has("title") && root.has("title")) {
                merged.put("title", root.get("title"));
            }
            if (!merged.has("description") && root.has("description")) {
                merged.put("description", root.get("description"));
            }
            return merged;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @VisibleForTesting
    static boolean hasActionableTelegramFields(@Nullable JSONObject json) {
        if (json == null) {
            return false;
        }
        return !TextUtils.isEmpty(json.optString("loc_key", ""))
                || json.has("custom");
    }

    private static void wakeAllAccountsOverMtproto() {
        if (ApplicationLoader.applicationHandler == null) {
            return;
        }
        CountDownLatch initLatch = new CountDownLatch(1);
        AndroidUtilities.runOnUIThread(() -> {
            try {
                ApplicationLoader.postInitApplication();
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    try {
                        UserConfig uc = UserConfig.getInstance(a);
                        if (uc == null || !uc.isClientActivated()) {
                            continue;
                        }
                        ConnectionsManager.onInternalPushReceived(a);
                        ConnectionsManager cm = ConnectionsManager.getInstance(a);
                        cm.resumeNetworkMaybe();
                        final int account = a;
                        if (Utilities.stageQueue != null) {
                            Utilities.stageQueue.postRunnable(() -> {
                                try {
                                    MessagesController.getInstance(account).getDifference();
                                } catch (Throwable e) {
                                    FileLog.e(e);
                                }
                            });
                        }
                    } catch (Throwable e) {
                        FileLog.e(e);
                    }
                }
            } finally {
                initLatch.countDown();
            }
        });
        try {
            initLatch.await(4, TimeUnit.SECONDS);
            // Keep process unfrozen and WakeLock held briefly so MTProto reconnect + getDifference
            // can complete and post notifications before OEM freezer re-freezes the UID.
            Thread.sleep(WAKE_SYNC_HOLD_MS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    @NonNull
    public static String extractHostSafe(@Nullable String rawUrl) {
        String normalized = normalizeRelayBaseUrl(rawUrl);
        if (normalized == null) {
            return "";
        }
        try {
            String host = Uri.parse(normalized).getHost();
            return host != null ? host : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    @Nullable
    private static PowerManager.WakeLock acquireWakeLock(@Nullable Context context) {
        if (context == null) {
            return null;
        }
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return null;
            }
            PowerManager.WakeLock lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NexusGram:FcmWebPush");
            lock.setReferenceCounted(false);
            lock.acquire(MAX_WAKELOCK_MS);
            return lock;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void releaseWakeLock(@Nullable PowerManager.WakeLock lock) {
        if (lock == null) {
            return;
        }
        try {
            if (lock.isHeld()) {
                lock.release();
            }
        } catch (Throwable ignored) {
        }
    }
}
