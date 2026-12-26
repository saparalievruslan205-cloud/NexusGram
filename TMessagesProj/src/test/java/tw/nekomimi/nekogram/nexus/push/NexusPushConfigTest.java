package tw.nekomimi.nekogram.nexus.push;

import android.app.Application;
import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class)
public class NexusPushConfigTest {

    @Before
    public void setUp() {
        Application app = RuntimeEnvironment.getApplication();
        ApplicationLoader.applicationContext = app;
        UserConfig.selectedAccount = 0;
        SharedConfig.pushString = "";
        app.getSharedPreferences(NexusPushConfig.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 1, Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_MAIN_CONFIG, Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_MAIN_CONFIG + 1, Context.MODE_PRIVATE).edit().clear().commit();
        NexusPushConfig.resetCacheForTests();
    }

    @After
    public void tearDown() {
        SharedConfig.pushString = "";
        NexusPushConfig.resetCacheForTests();
    }

    @Test
    public void defaultsAreEnabledAndFifteenMinutes() {
        assertTrue(NexusPushConfig.isKeepAliveForegroundEnabled());
        assertTrue(NexusPushConfig.isAggressiveReconnectEnabled());
        assertEquals(15, NexusPushConfig.getWatchdogIntervalMinutes());
    }

    @Test
    public void settersPersistToIsolatedPreferencesAndClampInterval() {
        NexusPushConfig.setKeepAliveForegroundEnabled(false);
        NexusPushConfig.setAggressiveReconnectEnabled(false);
        NexusPushConfig.setWatchdogIntervalMinutes(30);

        assertFalse(NexusPushConfig.isKeepAliveForegroundEnabled());
        assertFalse(NexusPushConfig.isAggressiveReconnectEnabled());
        assertEquals(30, NexusPushConfig.getWatchdogIntervalMinutes());

        NexusPushConfig.setWatchdogIntervalMinutes(1);
        assertEquals(NexusPushConfig.MIN_WATCHDOG_INTERVAL_MINUTES, NexusPushConfig.getWatchdogIntervalMinutes());

        NexusPushConfig.setWatchdogIntervalMinutes(999);
        assertEquals(NexusPushConfig.MAX_WATCHDOG_INTERVAL_MINUTES, NexusPushConfig.getWatchdogIntervalMinutes());
    }

    @Test
    public void detectsChineseOemRomsAccurately() {
        Map<String, String> hyperOs = new HashMap<>();
        hyperOs.put("ro.mi.os.version.name", "OS2.0");
        assertEquals(NexusPushConfig.ROM_HYPEROS,
                NexusPushConfig.detectRomName("Xiaomi", "Xiaomi", "OS2.0", hyperOs::get));

        Map<String, String> miui = new HashMap<>();
        miui.put("ro.miui.ui.version.name", "V14");
        assertEquals(NexusPushConfig.ROM_MIUI,
                NexusPushConfig.detectRomName("Xiaomi", "Redmi", "MIUI 14", miui::get));

        Map<String, String> colorOs = new HashMap<>();
        colorOs.put("ro.build.version.oplusrom", "V14.0");
        assertEquals(NexusPushConfig.ROM_COLOROS,
                NexusPushConfig.detectRomName("OPPO", "OPPO", "CPH2581", colorOs::get));

        Map<String, String> realmeUi = new HashMap<>();
        realmeUi.put("ro.build.version.realmeui", "V5.0");
        assertEquals(NexusPushConfig.ROM_REALMEUI,
                NexusPushConfig.detectRomName("realme", "realme", "RMX3851", realmeUi::get));

        Map<String, String> originOs = new HashMap<>();
        originOs.put("ro.vivo.os.name", "OriginOS");
        assertEquals(NexusPushConfig.ROM_ORIGINOS,
                NexusPushConfig.detectRomName("vivo", "vivo", "OriginOS 4", originOs::get));

        Map<String, String> funtouch = new HashMap<>();
        funtouch.put("ro.vivo.os.version", "14");
        assertEquals(NexusPushConfig.ROM_FUNTOUCHOS,
                NexusPushConfig.detectRomName("vivo", "iQOO", "Funtouch OS 14", funtouch::get));

        Map<String, String> harmony = new HashMap<>();
        harmony.put("hw_sc.build.platform.version", "4.2.0");
        assertEquals(NexusPushConfig.ROM_HARMONYOS,
                NexusPushConfig.detectRomName("HUAWEI", "HUAWEI", "HarmonyOS", harmony::get));

        Map<String, String> emui = new HashMap<>();
        emui.put("ro.build.version.emui", "EmotionUI_13.0");
        assertEquals(NexusPushConfig.ROM_EMUI,
                NexusPushConfig.detectRomName("HUAWEI", "HUAWEI", "EMUI 13", emui::get));

        assertEquals(NexusPushConfig.ROM_FLYME,
                NexusPushConfig.detectRomName("Meizu", "Meizu", "Flyme 10", Collections.<String, String>emptyMap()::get));

        assertEquals("",
                NexusPushConfig.detectRomName("Google", "google", "AP2A.240905", Collections.<String, String>emptyMap()::get));
    }

    @Test
    public void singleSourceOfTruthSynchronizesPushServiceAndKeepAliveForeground() {
        Application app = RuntimeEnvironment.getApplication();
        // Stale server keepAliveService=false or old pushService=false must not block enabling in Nexus Settings.
        app.getSharedPreferences(NexusPushConfig.PREFS_MAIN_CONFIG, Context.MODE_PRIVATE)
                .edit().putBoolean("keepAliveService", false).commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_SERVICE, false).commit();

        assertFalse(NexusPushConfig.isPushServiceEnabled());
        assertFalse(NexusPushConfig.isEffectiveForegroundPushEnabled());

        // Enabling in Nexus Settings synchronizes pushService=true so it is never silently blocked.
        NexusPushConfig.setKeepAliveForegroundEnabled(true);
        assertTrue(NexusPushConfig.isKeepAliveForegroundEnabled());
        assertTrue(NexusPushConfig.isPushServiceEnabled());
        assertTrue(NexusPushConfig.isEffectiveForegroundPushEnabled());
        assertTrue(app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .getBoolean(NexusPushConfig.KEY_PUSH_SERVICE, false));

        // Disabling in Nexus Settings cleanly turns off both keep-alive foreground and pushService.
        NexusPushConfig.setKeepAliveForegroundEnabled(false);
        assertFalse(NexusPushConfig.isKeepAliveForegroundEnabled());
        assertFalse(NexusPushConfig.isPushServiceEnabled());
        assertFalse(NexusPushConfig.isEffectiveForegroundPushEnabled());
        assertFalse(app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .getBoolean(NexusPushConfig.KEY_PUSH_SERVICE, true));
    }

    @Test
    public void respectsPerAccountPushConnectionPreference() {
        Application app = RuntimeEnvironment.getApplication();
        // Default when neither pushConnection nor backgroundConnection is set is true (stock Telegram behavior).
        assertTrue(NexusPushConfig.isAccountPushConnectionEnabled(0));
        assertTrue(NexusPushConfig.isAccountPushConnectionEnabled(1));

        // Global pushConnection=true applies to accounts without an explicit override.
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, true).commit();
        assertTrue(NexusPushConfig.isAccountPushConnectionEnabled(0));
        assertTrue(NexusPushConfig.isAccountPushConnectionEnabled(1));

        // Per-account pushConnection=false overrides global pushConnection=true.
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 1, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, false).commit();
        assertTrue(NexusPushConfig.isAccountPushConnectionEnabled(0));
        assertFalse(NexusPushConfig.isAccountPushConnectionEnabled(1));

        // Account 0 explicit false with account 1 explicit true.
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, false).commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 1, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, true).commit();
        assertFalse(NexusPushConfig.isAccountPushConnectionEnabled(0));
        assertTrue(NexusPushConfig.isAccountPushConnectionEnabled(1));
    }

    @Test
    public void setKeepAliveForegroundEnabledSyncsAllAccountsWithPushPref() {
        Application app = RuntimeEnvironment.getApplication();
        UserConfig.selectedAccount = 0;
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_SERVICE, false).commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 1, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_SERVICE, false).commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 3, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_SERVICE, false).commit();

        NexusPushConfig.setKeepAliveForegroundEnabled(true);
        assertTrue(app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .getBoolean(NexusPushConfig.KEY_PUSH_SERVICE, false));
        assertTrue(app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 1, Context.MODE_PRIVATE)
                .getBoolean(NexusPushConfig.KEY_PUSH_SERVICE, false));
        assertTrue(app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 3, Context.MODE_PRIVATE)
                .getBoolean(NexusPushConfig.KEY_PUSH_SERVICE, false));

        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 3, Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test
    public void supportsIndependentPushConnectionAcrossAllTwentyAccounts() {
        Application app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 19, Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_MAIN_CONFIG + 19, Context.MODE_PRIVATE).edit().clear().commit();

        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, true).commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 1, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, false).commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 19, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, true).commit();

        UserConfig.selectedAccount = 1;
        assertTrue(NexusPushConfig.isAccountPushConnectionEnabled(0));
        assertFalse(NexusPushConfig.isAccountPushConnectionEnabled(1));
        assertTrue(NexusPushConfig.isAccountPushConnectionEnabled(19));

        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, false).commit();
        assertFalse(NexusPushConfig.isAccountPushConnectionEnabled(0));
        assertFalse(NexusPushConfig.isAccountPushConnectionEnabled(1));
        assertTrue(NexusPushConfig.isAccountPushConnectionEnabled(19));
    }

    @Test
    public void serverBackgroundConnectionFalseDoesNotDisablePushConnectionWithoutFcm() {
        Application app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences(NexusPushConfig.PREFS_MAIN_CONFIG, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_BACKGROUND_CONNECTION, false).commit();

        // Keep-alive enabled with a valid FCM token still keeps MTProto push connection enabled.
        SharedConfig.pushString = "fcm-token";
        NexusPushConfig.setKeepAliveForegroundEnabled(true);
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .edit().remove(NexusPushConfig.KEY_PUSH_CONNECTION).commit();
        assertTrue(NexusPushConfig.isAccountPushConnectionEnabled(0));

        // Even with keep-alive disabled, absence of a valid FCM token ignores server backgroundConnection=false.
        SharedConfig.pushString = "";
        NexusPushConfig.setKeepAliveForegroundEnabled(false);
        assertTrue(NexusPushConfig.isAccountPushConnectionEnabled(0));

        // With both keep-alive disabled and a valid FCM token, server backgroundConnection=false is honored.
        SharedConfig.pushString = "fcm-token";
        assertFalse(NexusPushConfig.isAccountPushConnectionEnabled(0));
    }

    @Test
    public void setKeepAliveForegroundEnabledTrueAlsoEnablesPushConnection() {
        Application app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(NexusPushConfig.KEY_PUSH_SERVICE, false)
                .putBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, false)
                .commit();
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 1, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(NexusPushConfig.KEY_PUSH_SERVICE, false)
                .putBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, false)
                .commit();

        NexusPushConfig.setKeepAliveForegroundEnabled(true);
        assertTrue(app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .getBoolean(NexusPushConfig.KEY_PUSH_SERVICE, false));
        assertTrue(app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .getBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, false));
        assertTrue(app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS + 1, Context.MODE_PRIVATE)
                .getBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, false));
    }

    @Test
    public void explicitPushConnectionFalseIsRespectedWhenNotReEnabledByKeepAlive() {
        Application app = RuntimeEnvironment.getApplication();
        NexusPushConfig.setKeepAliveForegroundEnabled(true);
        app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .edit().putBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, false).commit();
        assertFalse(NexusPushConfig.isAccountPushConnectionEnabled(0));

        NexusPushConfig.setKeepAliveForegroundEnabled(false);
        assertFalse(app.getSharedPreferences(NexusPushConfig.PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
                .getBoolean(NexusPushConfig.KEY_PUSH_CONNECTION, true));
        assertFalse(NexusPushConfig.isAccountPushConnectionEnabled(0));
    }
}
