package tw.nekomimi.nekogram.nexus.social;

import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Signed requests to the profile server on behalf of an account that Telegram has confirmed.
 * <p>
 * Telegram signs the user id together with a fingerprint of this device's key. The server checks
 * that signature once and returns a session, so nobody can act under an id they merely claim.
 */
final class NexusSocialApi {

    static final int MAX_RESPONSE_BYTES = 400 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final long TELEGRAM_TIMEOUT_MS = 30_000L;
    private static final long SESSION_RENEW_BEFORE_SEC = 24L * 60L * 60L;
    private static final String KEY_BINDING_PREFIX = "nx1_";

    private static final Object SESSION_LOCK = new Object();
    private static final ConcurrentHashMap<Long, NexusSocialBackoff> SESSION_BACKOFF = new ConcurrentHashMap<>();

    /** Telegram did not confirm the account, or it is too early to ask again. */
    static final class NotConfirmedException extends IOException {
        NotConfirmedException(@NonNull String message) {
            super(message);
        }
    }

    static final class Response {
        final int status;
        @Nullable final byte[] body;
        final long retryAfterMs;

        Response(int status, @Nullable byte[] body, long retryAfterMs) {
            this.status = status;
            this.body = body;
            this.retryAfterMs = retryAfterMs;
        }

        @NonNull
        JSONObject json() throws Exception {
            return new JSONObject(body == null ? "" : new String(body, StandardCharsets.UTF_8));
        }

        @NonNull
        String errorCode() {
            try {
                return json().optString("code", "");
            } catch (Exception ignored) {
                return "";
            }
        }
    }

    /** Seam for tests: everything that needs a real Telegram connection. */
    interface Telegram {
        @NonNull
        String requestInitData(int account, @NonNull String startParam) throws Exception;

        long currentTimeSec(int account);
    }

    private static final Telegram REAL_TELEGRAM = new Telegram() {
        @NonNull
        @Override
        public String requestInitData(int account, @NonNull String startParam) throws Exception {
            return requestInitDataFromTelegram(account, startParam);
        }

        @Override
        public long currentTimeSec(int account) {
            // Corrected by Telegram's servers, so a wrong clock on the phone doesn't break signatures.
            return ConnectionsManager.getInstance(account).getCurrentTime();
        }
    };

    private static volatile Telegram telegram = REAL_TELEGRAM;
    @Nullable
    private static volatile String testBaseUrl;

    private NexusSocialApi() {
    }

    static boolean hasBot() {
        return testBaseUrl != null || !TextUtils.isEmpty(BuildConfig.NEXUS_PROFILE_SYNC_BOT);
    }

    static boolean isConfigured() {
        return hasBot() && !TextUtils.isEmpty(baseUrl());
    }

    @NonNull
    static String baseUrl() {
        String override = testBaseUrl;
        return override != null ? override : NexusSocialProfileConfig.getEffectiveServerUrl();
    }

    @VisibleForTesting
    static void overrideForTesting(@Nullable String baseUrl, @Nullable Telegram fake) {
        testBaseUrl = baseUrl;
        telegram = fake != null ? fake : REAL_TELEGRAM;
        SESSION_BACKOFF.clear();
    }

    /** Blocking; never call on the UI thread. */
    @NonNull
    static Response request(int account, long selfUid, @NonNull String method, @NonNull String path, @Nullable byte[] body)
            throws Exception {
        NexusSocialProfileCrypto.DeviceIdentity identity = NexusSocialProfileConfig.getOrCreateIdentity(selfUid);
        if (identity == null) {
            throw new NotConfirmedException("No device key");
        }
        String baseUrl = baseUrl();
        Response res = execute(account, baseUrl, method, path, identity, selfUid, body,
                obtainSession(account, baseUrl, identity, selfUid));
        if (isSessionRejected(res)) {
            NexusSocialProfileConfig.clearSession(selfUid);
            res = execute(account, baseUrl, method, path, identity, selfUid, body,
                    obtainSession(account, baseUrl, identity, selfUid));
            if (isSessionRejected(res)) {
                NexusSocialProfileConfig.clearSession(selfUid);
                sessionBackoff(selfUid).onFailure(SystemClock.elapsedRealtime(), 0L);
            }
        }
        return res;
    }

    private static boolean isSessionRejected(@NonNull Response res) {
        return res.status == 401 && "session_required".equals(res.errorCode());
    }

    @NonNull
    private static NexusSocialBackoff sessionBackoff(long selfUid) {
        NexusSocialBackoff existing = SESSION_BACKOFF.get(selfUid);
        if (existing != null) {
            return existing;
        }
        NexusSocialBackoff created = new NexusSocialBackoff(30_000L, 60L * 60_000L);
        NexusSocialBackoff raced = SESSION_BACKOFF.putIfAbsent(selfUid, created);
        return raced != null ? raced : created;
    }

    @NonNull
    private static String obtainSession(
            int account,
            @NonNull String baseUrl,
            @NonNull NexusSocialProfileCrypto.DeviceIdentity identity,
            long selfUid) throws Exception {
        synchronized (SESSION_LOCK) {
            long secondsLeft = NexusSocialProfileConfig.getSessionExpiresAtSec(selfUid, baseUrl)
                    - telegram.currentTimeSec(account);
            String saved = NexusSocialProfileConfig.getSessionToken(selfUid, baseUrl);
            boolean usable = !TextUtils.isEmpty(saved) && secondsLeft > 0L;
            if (usable && secondsLeft > SESSION_RENEW_BEFORE_SEC) {
                return saved;
            }

            NexusSocialBackoff backoff = sessionBackoff(selfUid);
            if (!backoff.canTry(SystemClock.elapsedRealtime())) {
                if (usable) {
                    return saved;
                }
                throw new NotConfirmedException("Waiting before the next confirmation attempt");
            }
            long retryAfterMs = 0L;
            try {
                String initData = telegram.requestInitData(account, keyBinding(identity));
                byte[] body = new JSONObject().put("initData", initData).toString().getBytes(StandardCharsets.UTF_8);
                Response res = execute(account, baseUrl, "POST", "/v1/session", identity, selfUid, body, null);
                retryAfterMs = res.retryAfterMs;
                if (res.status != 200) {
                    throw new NotConfirmedException("HTTP " + res.status + " " + res.errorCode());
                }
                JSONObject json = res.json();
                String token = json.getString("token");
                NexusSocialProfileConfig.saveSession(selfUid, baseUrl, token, json.getLong("expiresAt"));
                backoff.onSuccess();
                return token;
            } catch (Exception e) {
                backoff.onFailure(SystemClock.elapsedRealtime(), retryAfterMs);
                if (usable) {
                    return saved;
                }
                throw e;
            }
        }
    }

    /** Must match {@code keyBinding} in {@code profile-sync/vercel/lib/telegram.js}. */
    @NonNull
    static String keyBinding(@NonNull NexusSocialProfileCrypto.DeviceIdentity identity) {
        byte[] der = NexusSocialProfileCrypto.base64UrlDecode(identity.publicKeySpkiB64u);
        return KEY_BINDING_PREFIX + NexusSocialProfileCrypto.base64UrlEncode(NexusSocialProfileCrypto.sha256(der));
    }

    /** Asks Telegram for the signed launch data of our Mini App without ever opening it. */
    @NonNull
    private static String requestInitDataFromTelegram(int account, @NonNull String startParam) throws Exception {
        AtomicReference<String> url = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        AndroidUtilities.runOnUIThread(() -> {
            MessagesController controller = MessagesController.getInstance(account);
            controller.getUserNameResolver().resolve(BuildConfig.NEXUS_PROFILE_SYNC_BOT, botId -> {
                if (botId == null || botId <= 0L || botId == Long.MAX_VALUE) {
                    done.countDown();
                    return;
                }
                TLRPC.TL_messages_requestMainWebView req = new TLRPC.TL_messages_requestMainWebView();
                req.peer = new TLRPC.TL_inputPeerEmpty();
                req.bot = controller.getInputUser(botId);
                req.platform = "android";
                req.start_param = startParam;
                req.flags |= 2;
                ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
                    if (response instanceof TLRPC.TL_webViewResultUrl) {
                        url.set(((TLRPC.TL_webViewResultUrl) response).url);
                    }
                    done.countDown();
                }, ConnectionsManager.RequestFlagFailOnServerErrors);
            });
        });
        if (!done.await(TELEGRAM_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw new NotConfirmedException("Telegram did not answer in time");
        }
        String initData = extractInitData(url.get());
        if (initData == null) {
            throw new NotConfirmedException("Telegram returned no launch data");
        }
        return initData;
    }

    @Nullable
    static String extractInitData(@Nullable String url) throws Exception {
        int hash = url == null ? -1 : url.indexOf('#');
        if (hash < 0) {
            return null;
        }
        for (String part : url.substring(hash + 1).split("&")) {
            if (part.startsWith("tgWebAppData=")) {
                String value = URLDecoder.decode(part.substring("tgWebAppData=".length()), "UTF-8");
                return value.isEmpty() ? null : value;
            }
        }
        return null;
    }

    @NonNull
    private static Response execute(
            int account,
            @NonNull String baseUrl,
            @NonNull String method,
            @NonNull String path,
            @NonNull NexusSocialProfileCrypto.DeviceIdentity identity,
            long selfUid,
            @Nullable byte[] body,
            @Nullable String sessionToken) throws Exception {
        long tsSec = telegram.currentTimeSec(account);
        String sig = NexusSocialProfileCrypto.signRequest(identity, method, path, selfUid, tsSec, body);

        HttpURLConnection conn = (HttpURLConnection) new URL(baseUrl + path).openConnection();
        try {
            conn.setRequestMethod(method);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setUseCaches(false);
            // A redirect would carry the session to another host.
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("X-Nexus-Uid", String.valueOf(selfUid));
            conn.setRequestProperty("X-Nexus-Ts", String.valueOf(tsSec));
            conn.setRequestProperty("X-Nexus-Pub", identity.publicKeySpkiB64u);
            conn.setRequestProperty("X-Nexus-Sig", sig);
            if (sessionToken != null) {
                conn.setRequestProperty("X-Nexus-Session", sessionToken);
            }
            if (body != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setFixedLengthStreamingMode(body.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body);
                }
            }
            int code = conn.getResponseCode();
            InputStream stream = code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream();
            return new Response(code, stream != null ? readBounded(stream) : null,
                    parseRetryAfterMs(conn.getHeaderField("Retry-After")));
        } finally {
            conn.disconnect();
        }
    }

    private static long parseRetryAfterMs(@Nullable String header) {
        try {
            return header == null ? 0L : Math.max(0L, Math.min(3600L, Long.parseLong(header.trim()))) * 1000L;
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    @Nullable
    private static byte[] readBounded(@NonNull InputStream in) throws IOException {
        try (InputStream stream = in; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = stream.read(buf)) >= 0) {
                if (bos.size() + n > MAX_RESPONSE_BYTES) {
                    return null;
                }
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }
}
