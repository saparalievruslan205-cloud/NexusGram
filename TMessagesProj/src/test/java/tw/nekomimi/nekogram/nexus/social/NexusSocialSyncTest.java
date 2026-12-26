package tw.nekomimi.nekogram.nexus.social;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.ApplicationLoader;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class NexusSocialSyncTest {

    private static final long SELF = 1001L;
    private static final long NOW_SEC = 1_800_000_000L;

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private ServerSocket server;
    private Handler previousHandler;
    private volatile String expectedSession = "token-1";
    private volatile int issuedSessions;
    private volatile boolean telegramFails;
    private volatile int telegramCalls;

    @Before
    public void setUp() throws Exception {
        ApplicationLoader.applicationContext = RuntimeEnvironment.getApplication();
        previousHandler = ApplicationLoader.applicationHandler;
        ApplicationLoader.applicationHandler = new Handler(Looper.getMainLooper());
        NexusSocialProfileConfig.resetAllForTesting();

        server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(this::serve, "test-server");
        thread.setDaemon(true);
        thread.start();
        NexusSocialApi.overrideForTesting("http://127.0.0.1:" + server.getLocalPort(), new NexusSocialApi.Telegram() {
            @Override
            public String requestInitData(int account, String startParam) throws Exception {
                telegramCalls++;
                if (telegramFails) {
                    throw new IOException("offline");
                }
                assertTrue(startParam, startParam.matches("nx1_[A-Za-z0-9_-]{43}"));
                return "signed";
            }

            @Override
            public long currentTimeSec(int account) {
                return NOW_SEC;
            }
        });
    }

    @After
    public void tearDown() throws Exception {
        server.close();
        NexusSocialApi.overrideForTesting(null, null);
        NexusSocialProfileConfig.resetAllForTesting();
        ApplicationLoader.applicationHandler = previousHandler;
    }

    private void serve() {
        while (!server.isClosed()) {
            try (Socket socket = server.accept()) {
                answer(socket);
            } catch (IOException ignored) {
                // The test is over, or the client hung up
            }
        }
    }

    private void answer(Socket socket) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
        String[] requestLine = in.readLine().split(" ");
        String session = null;
        int length = 0;
        for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) {
            int colon = line.indexOf(':');
            String name = line.substring(0, colon);
            String value = line.substring(colon + 1).trim();
            if (name.equalsIgnoreCase("X-Nexus-Session")) {
                session = value;
            } else if (name.equalsIgnoreCase("Content-Length")) {
                length = Integer.parseInt(value);
            }
        }
        while (length-- > 0) {
            in.read();
        }
        requests.add(requestLine[0] + " " + requestLine[1]);

        String response;
        if (requestLine[1].equals("/v1/session")) {
            issuedSessions++;
            response = "200 OK\r\n\r\n{\"token\":\"token-" + issuedSessions + "\",\"expiresAt\":" + (NOW_SEC + 7 * 86400) + "}";
        } else if (expectedSession.equals(session)) {
            response = "200 OK\r\n\r\n{}";
        } else {
            response = "401 Unauthorized\r\n\r\n{\"code\":\"session_required\"}";
        }
        socket.getOutputStream().write(("HTTP/1.1 " + response.replaceFirst("\r\n", "\r\nConnection: close\r\n"))
                .getBytes(StandardCharsets.UTF_8));
    }

    private int get() throws Exception {
        return NexusSocialApi.request(0, SELF, "GET", "/v1/profile/5", null).status;
    }

    @Test
    public void confirmsAccountOnceAndReusesSession() throws Exception {
        assertEquals(200, get());
        assertEquals(200, get());
        assertEquals(1, telegramCalls);
        assertEquals("[POST /v1/session, GET /v1/profile/5, GET /v1/profile/5]", requests.toString());
    }

    @Test
    public void rejectedSessionIsRenewedOnceInsteadOfLooping() throws Exception {
        assertEquals(200, get());
        expectedSession = "token-2";
        assertEquals("a revoked session is replaced", 200, get());
        assertEquals(2, telegramCalls);

        expectedSession = "never";
        assertEquals(401, get());
        assertEquals(3, telegramCalls);
        assertThrows(NexusSocialApi.NotConfirmedException.class, this::get);
        assertEquals("the next attempt has to wait", 3, telegramCalls);
    }

    @Test
    public void failedConfirmationSendsNothingAndWaits() {
        telegramFails = true;
        assertThrows(IOException.class, this::get);
        assertThrows(NexusSocialApi.NotConfirmedException.class, this::get);
        assertEquals(1, telegramCalls);
        assertTrue(requests.isEmpty());
    }

    @Test
    public void sessionOfOneServerIsNotSentToAnother() {
        NexusSocialProfileConfig.saveSession(SELF, "https://a.example", "secret", NOW_SEC + 1000);
        assertEquals("secret", NexusSocialProfileConfig.getSessionToken(SELF, "https://a.example"));
        assertNull(NexusSocialProfileConfig.getSessionToken(SELF, "https://b.example"));
        assertEquals(0L, NexusSocialProfileConfig.getSessionExpiresAtSec(SELF, "https://b.example"));
    }

    @Test
    public void launchDataIsTakenFromUrlFragmentOnly() throws Exception {
        String initData = "auth_date=1&user=" + java.net.URLEncoder.encode("{\"id\":1,\"first_name\":\"A & B\"}", "UTF-8");
        String url = "https://x.example/?tgWebAppData=fake#tgWebAppVersion=9&tgWebAppData="
                + java.net.URLEncoder.encode(initData, "UTF-8") + "&tgWebAppPlatform=android";
        assertEquals(initData, NexusSocialApi.extractInitData(url));
        assertNull(NexusSocialApi.extractInitData("https://x.example/?tgWebAppData=fake"));
        assertNull(NexusSocialApi.extractInitData(null));
    }

    @Test
    public void pauseDoublesAfterEachFailureAndResets() {
        NexusSocialBackoff backoff = new NexusSocialBackoff(1_000L, 8_000L);
        assertTrue(backoff.canTry(0L));
        assertEquals(1_000L, backoff.onFailure(0L, 0L));
        assertFalse(backoff.canTry(999L));
        assertTrue(backoff.canTry(1_000L));
        assertEquals(2_000L, backoff.onFailure(1_000L, 0L));
        assertEquals("the server may ask for more", 60_000L, backoff.onFailure(3_000L, 60_000L));
        for (int i = 0; i < 100; i++) {
            assertEquals(8_000L, backoff.onFailure(0L, 0L));
        }
        backoff.onSuccess();
        assertTrue(backoff.canTry(0L));
        assertEquals(1_000L, backoff.onFailure(0L, 0L));
    }

    @Test
    public void keyFingerprintMatchesServer() {
        // Same key and result as in profile-sync/vercel/profile.test.mjs
        NexusSocialProfileCrypto.DeviceIdentity identity = new NexusSocialProfileCrypto.DeviceIdentity(
                "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEaxfR8uEsQkf4vOblY6RA8ncDfYEt6zOg9KE5RdiYwpZP40Li_hp_m47n60p8D54WK84zV2sxXs7LtkBoN79R9Q", "");
        assertEquals("nx1_XNJS-wzokyQ2-vjM0QQJgbie5K1rn-niorfnGqyyfNM", NexusSocialApi.keyBinding(identity));
    }
}
