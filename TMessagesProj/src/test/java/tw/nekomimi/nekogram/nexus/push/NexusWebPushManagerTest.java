package tw.nekomimi.nekogram.nexus.push;

import android.app.AlarmManager;
import android.app.Application;
import android.content.Context;
import android.os.UserManager;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlarmManager;
import org.robolectric.shadows.ShadowUserManager;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.PushListenerController;
import org.telegram.messenger.SharedConfig;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class)
public class NexusWebPushManagerTest {

    private Application app;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        ApplicationLoader.applicationContext = app;
        app.getSharedPreferences(NexusPushConfig.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE).edit().clear().commit();
        SharedConfig.pushString = "";
        SharedConfig.pushType = PushListenerController.PUSH_TYPE_FIREBASE;
        NexusPushConfig.resetCacheForTests();
        NexusPushWatchdog.resetStateForTests();
        ShadowUserManager shadowUserManager = Shadows.shadowOf((UserManager) app.getSystemService(Context.USER_SERVICE));
        shadowUserManager.setUserUnlocked(true);
    }

    @After
    public void tearDown() {
        SharedConfig.pushString = "";
        SharedConfig.pushType = PushListenerController.PUSH_TYPE_FIREBASE;
        NexusPushWatchdog.cancel(app);
        NexusPushWatchdog.resetStateForTests();
        NexusPushConfig.resetCacheForTests();
    }

    @Test
    public void relayBaseUrlValidationRequiresStrictHttpsWithoutQuery() {
        assertEquals("https://push.example.workers.dev",
                NexusWebPushManager.normalizeRelayBaseUrl("  https://push.example.workers.dev/// "));
        assertEquals("https://relay.example.com/prefix",
                NexusWebPushManager.normalizeRelayBaseUrl("https://relay.example.com/prefix/"));

        assertNull(NexusWebPushManager.normalizeRelayBaseUrl("http://push.example.workers.dev"));
        assertNull(NexusWebPushManager.normalizeRelayBaseUrl("ftp://push.example.workers.dev"));
        assertNull(NexusWebPushManager.normalizeRelayBaseUrl("https://push.example.workers.dev?foo=bar"));
        assertNull(NexusWebPushManager.normalizeRelayBaseUrl("https://push.example.workers.dev#frag"));
        assertNull(NexusWebPushManager.normalizeRelayBaseUrl("not-a-url"));
        assertNull(NexusWebPushManager.normalizeRelayBaseUrl(""));
        assertNull(NexusWebPushManager.normalizeRelayBaseUrl(null));
    }

    @Test
    public void buildEndpointUrlEncodesFcmTokenAndOptionalWakeMode() {
        String fcmToken = "fcmPrefix_123:APA91b-Fake_Token.WithDots-9876543210";
        String e2eeEndpoint = NexusWebPushManager.buildEndpointUrl("https://relay.example.dev/", fcmToken, false);
        assertNotNull(e2eeEndpoint);
        assertTrue(e2eeEndpoint.startsWith("https://relay.example.dev/v1/fcm/"));
        assertFalse(e2eeEndpoint.contains("?mode=wake"));

        String encodedPart = e2eeEndpoint.substring("https://relay.example.dev/v1/fcm/".length());
        String decoded = new String(NexusWebPushCrypto.base64UrlDecode(encodedPart), StandardCharsets.UTF_8);
        assertEquals(fcmToken, decoded);

        String wakeEndpoint = NexusWebPushManager.buildEndpointUrl("https://relay.example.dev", fcmToken, true);
        assertNotNull(wakeEndpoint);
        assertTrue(wakeEndpoint.endsWith("?mode=wake"));
    }

    @Test
    public void unwrapsNestedDataAndFlatTelegramWebPushJson() throws Exception {
        String nested = "{\"user_id\":555,\"badge\":3,\"data\":{\"loc_key\":\"MESSAGE_TEXT\",\"loc_args\":[\"Alice\",\"Hi\"],\"custom\":{\"msg_id\":10}}}";
        JSONObject unwrapped = NexusWebPushManager.parseAndUnwrapTelegramPayload(nested);
        assertNotNull(unwrapped);
        assertEquals("MESSAGE_TEXT", unwrapped.getString("loc_key"));
        assertEquals(555L, unwrapped.getLong("user_id"));
        assertEquals(3, unwrapped.getInt("badge"));
        assertEquals(10, unwrapped.getJSONObject("custom").getInt("msg_id"));
        assertTrue(NexusWebPushManager.hasActionableTelegramFields(unwrapped));

        String flat = "{\"loc_key\":\"PHONE_CALL_REQUEST\",\"user_id\":777,\"custom\":{\"call_id\":99}}";
        JSONObject flatParsed = NexusWebPushManager.parseAndUnwrapTelegramPayload(flat);
        assertNotNull(flatParsed);
        assertEquals("PHONE_CALL_REQUEST", flatParsed.getString("loc_key"));
        assertTrue(NexusWebPushManager.hasActionableTelegramFields(flatParsed));

        assertNull(NexusWebPushManager.parseAndUnwrapTelegramPayload("not-json"));
        assertFalse(NexusWebPushManager.hasActionableTelegramFields(new JSONObject("{}")));
    }

    @Test
    public void detectsWebPushFcmMarkerAccurately() {
        Map<String, String> valid = new HashMap<>();
        valid.put(NexusWebPushManager.FCM_KEY_MARKER, "1");
        valid.put(NexusWebPushManager.FCM_KEY_MODE, NexusWebPushManager.MODE_WAKE);
        assertTrue(NexusWebPushManager.isWebPushFcmMessage(valid));

        assertFalse(NexusWebPushManager.isWebPushFcmMessage(Collections.singletonMap("p", "classic")));
        assertFalse(NexusWebPushManager.isWebPushFcmMessage(null));
    }

    @Test
    public void configPersistsWebPushPreferencesAndSuppressesAggressiveHeartbeatWhenRegistered() {
        assertTrue(NexusPushConfig.isWebPushFcmEnabled());
        assertFalse(NexusPushConfig.isWebPushWakeOnlyMode());
        assertFalse(NexusPushConfig.setCustomWebPushRelayUrl("http://insecure.example.com"));
        assertTrue(NexusPushConfig.setCustomWebPushRelayUrl("https://relay.example.workers.dev/"));
        assertEquals("https://relay.example.workers.dev", NexusPushConfig.getCustomWebPushRelayUrl());

        NexusPushConfig.setWebPushWakeOnlyMode(true);
        assertTrue(NexusPushConfig.isWebPushWakeOnlyMode());

        NexusPushConfig.setWebPushFcmEnabled(false);
        assertFalse(NexusPushConfig.isWebPushFcmEnabled());

        // When WebPush token_type=10 is registered, hasValidFcmToken() is true and heartbeat alarm is canceled.
        SharedConfig.pushType = PushListenerController.PUSH_TYPE_WEBPUSH;
        SharedConfig.pushString = "{\"endpoint\":\"https://relay.example.workers.dev/v1/fcm/abc\"}";
        assertTrue(NexusWebPushManager.isWebPushRegistered());
        assertTrue(NexusPushConfig.hasValidFcmToken());

        AlarmManager alarmManager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        ShadowAlarmManager shadowAlarm = Shadows.shadowOf(alarmManager);
        NexusPushWatchdog.scheduleHeartbeat(app);
        assertTrue(shadowAlarm.getScheduledAlarms().isEmpty());
    }
}
