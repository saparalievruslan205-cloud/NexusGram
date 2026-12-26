package tw.nekomimi.nekogram.nexus.icons;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.util.SparseIntArray;
import android.widget.ImageView;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.LauncherIconController;
import org.telegram.utils.localization.Localization;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class NexusIconConfigAndDrawableTest {

    @Before
    public void setUp() {
        ApplicationLoader.applicationContext = RuntimeEnvironment.getApplication();
        NexusIconConfig.resetCacheForTesting();
        NexusIconConfig.resetAll();
    }

    @After
    public void tearDown() {
        NexusIconConfig.resetAll();
        NexusIconConfig.resetCacheForTesting();
    }

    @Test
    public void slotResolutionAndGroups_coverAllExpectedSlots() {
        assertEquals(NexusIconSlot.GLOBAL_OVERFLOW_3DOTS, NexusIconSlot.resolveGlobalForResId(R.drawable.ic_ab_other));
        assertEquals(NexusIconSlot.GLOBAL_SEARCH, NexusIconSlot.resolveGlobalForResId(R.drawable.outline_header_search));
        assertEquals(NexusIconSlot.GLOBAL_BACK, NexusIconSlot.resolveGlobalForResId(R.drawable.ic_ab_back));
        assertEquals(NexusIconSlot.GLOBAL_QR, NexusIconSlot.resolveGlobalForResId(R.drawable.outline_header_qr_24));
        assertNull(NexusIconSlot.resolveGlobalForResId(R.drawable.msg_settings));

        assertEquals(NexusIconSlot.TAB_CHATS, NexusIconSlot.fromKey("tab_chats"));
        assertNull(NexusIconSlot.fromKey("does_not_exist"));

        assertEquals(6, NexusIconSlot.byGroup(NexusIconSlot.TabGroup.BOTTOM_BAR).size());
        assertEquals(4, NexusIconSlot.byGroup(NexusIconSlot.TabGroup.TOP_BAR).size());
        assertEquals(10, NexusIconSlot.byGroup(NexusIconSlot.TabGroup.PROFILE).size());
        assertEquals(7, NexusIconSlot.byGroup(NexusIconSlot.TabGroup.CHATS).size());
    }

    @Test
    public void entryJsonRoundTripClampsScaleAndRejectsUnsafePathsOrExts() {
        NexusIconEntry original = new NexusIconEntry(
                NexusIconSlot.TAB_CHATS.key,
                NexusIconEntry.Kind.CUSTOM_EMOJI,
                "tab_chats_abc123.webp",
                "webp",
                42L,
                99L,
                123456L,
                true,
                2.5f,
                false
        );
        assertEquals(NexusIconEntry.MAX_SCALE, original.scale, 0.0001f);

        NexusIconEntry parsed = NexusIconEntry.fromJson(original.toJson());
        assertNotNull(parsed);
        assertEquals(original.slotKey, parsed.slotKey);
        assertEquals(original.kind, parsed.kind);
        assertEquals(original.fileName, parsed.fileName);
        assertEquals(original.ext, parsed.ext);
        assertEquals(42L, parsed.documentId);
        assertEquals(99L, parsed.stickerSetId);
        assertEquals(123456L, parsed.stickerSetAccessHash);
        assertTrue(parsed.tintWithTheme);
        assertEquals(NexusIconEntry.MAX_SCALE, parsed.scale, 0.0001f);
        assertFalse(parsed.animate);

        // Path traversal rejected
        JSONObject traversal = original.toJson();
        try {
            traversal.put("file", "../evil.png");
        } catch (Throwable e) {
            fail(e.getMessage());
        }
        assertNull(NexusIconEntry.fromJson(traversal));

        // Disallowed extension rejected
        JSONObject badExt = original.toJson();
        try {
            badExt.put("ext", "exe");
        } catch (Throwable e) {
            fail(e.getMessage());
        }
        assertNull(NexusIconEntry.fromJson(badExt));
    }

    @Test
    public void importBitmapAndFile_persistDownscaleRejectOversizedAndCleanUp() throws Exception {
        Bitmap big = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888);
        big.eraseColor(0xFF3399FF);
        try {
            NexusIconEntry entry = NexusIconConfig.importFromBitmap(NexusIconSlot.FAB_COMPOSE, big, false, 1.15f);
            assertNotNull(entry);
            assertEquals("png", entry.ext);
            assertEquals(NexusIconEntry.Kind.LOCAL_IMAGE, entry.kind);
            File saved = NexusIconConfig.resolveLocalFile(entry);
            assertNotNull(saved);
            assertTrue(saved.exists());

            // Verify persistence across cache reset
            NexusIconConfig.resetCacheForTesting();
            NexusIconEntry reloaded = NexusIconConfig.getEntry(NexusIconSlot.FAB_COMPOSE);
            assertNotNull(reloaded);
            assertEquals(entry.fileName, reloaded.fileName);
            assertEquals(1.15f, reloaded.scale, 0.001f);

            // Clearing removes entry
            NexusIconConfig.clearEntry(NexusIconSlot.FAB_COMPOSE);
            assertNull(NexusIconConfig.getEntry(NexusIconSlot.FAB_COMPOSE));
            assertEquals(0, NexusIconConfig.getCustomizedCount());
        } finally {
            big.recycle();
        }

        // Oversized file > 4 MB rejected
        File oversized = File.createTempFile("nexus_big_icon", ".webp",
                RuntimeEnvironment.getApplication().getCacheDir());
        try (FileOutputStream out = new FileOutputStream(oversized)) {
            byte[] chunk = new byte[64 * 1024];
            for (int i = 0; i < 66; i++) {
                out.write(chunk);
            }
        }
        try {
            assertNull(NexusIconConfig.importFromFile(
                    NexusIconSlot.GLOBAL_SEARCH, oversized, "webp",
                    NexusIconEntry.Kind.STICKER, 1L, 2L, 3L, false, 1.0f, true));
        } finally {
            //noinspection ResultOfMethodCallIgnored
            oversized.delete();
        }
    }

    @Test
    public void bottomTabOrder_preservesDefaultsSanitizesAndPersists() {
        assertFalse(NexusIconConfig.hasCustomBottomTabOrder());
        assertEquals(Arrays.asList(
                NexusIconConfig.TAB_SLOT_CHATS,
                NexusIconConfig.TAB_SLOT_NEWS_CONTACTS,
                NexusIconConfig.TAB_SLOT_SETTINGS_CALLS,
                NexusIconConfig.TAB_SLOT_PROFILE
        ), NexusIconConfig.getEffectiveBottomTabOrder(false));
        assertEquals(Arrays.asList(
                NexusIconConfig.TAB_SLOT_NEWS_CONTACTS,
                NexusIconConfig.TAB_SLOT_CHATS,
                NexusIconConfig.TAB_SLOT_SETTINGS_CALLS,
                NexusIconConfig.TAB_SLOT_PROFILE
        ), NexusIconConfig.getEffectiveBottomTabOrder(true));

        NexusIconConfig.setBottomTabOrder(Arrays.asList(
                NexusIconConfig.TAB_SLOT_PROFILE,
                NexusIconConfig.TAB_SLOT_PROFILE,
                "invalid_slot",
                NexusIconConfig.TAB_SLOT_CHATS
        ));
        assertTrue(NexusIconConfig.hasCustomBottomTabOrder());
        List<String> expectedCustom = Arrays.asList(
                NexusIconConfig.TAB_SLOT_PROFILE,
                NexusIconConfig.TAB_SLOT_CHATS,
                NexusIconConfig.TAB_SLOT_NEWS_CONTACTS,
                NexusIconConfig.TAB_SLOT_SETTINGS_CALLS
        );
        assertEquals(expectedCustom, NexusIconConfig.getEffectiveBottomTabOrder(true));
        assertEquals(4, new LinkedHashSet<>(NexusIconConfig.getBottomTabOrder()).size());

        NexusIconConfig.resetCacheForTesting();
        assertTrue(NexusIconConfig.hasCustomBottomTabOrder());
        assertEquals(expectedCustom, NexusIconConfig.getBottomTabOrder());

        NexusIconConfig.resetBottomTabOrder();
        assertFalse(NexusIconConfig.hasCustomBottomTabOrder());
    }

    @Test
    public void exportAndImportPackJson_restoresEntriesAndSettings() {
        Bitmap bmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(0xFFFF5577);
        try {
            assertNotNull(NexusIconConfig.importFromBitmap(NexusIconSlot.GLOBAL_OVERFLOW_3DOTS, bmp, true, 1.2f));
            NexusIconConfig.setAnimationsEnabled(false);
            NexusIconConfig.setBottomTabOrder(Arrays.asList(
                    NexusIconConfig.TAB_SLOT_SETTINGS_CALLS,
                    NexusIconConfig.TAB_SLOT_CHATS
            ));

            String packJson = NexusIconConfig.exportPackJson();
            assertNotNull(packJson);
            assertFalse(packJson.isEmpty());

            NexusIconConfig.resetAll();
            assertEquals(0, NexusIconConfig.getCustomizedCount());
            assertTrue(NexusIconConfig.isAnimationsEnabled());
            assertFalse(NexusIconConfig.hasCustomBottomTabOrder());

            int imported = NexusIconConfig.importPackJson(packJson);
            assertEquals(1, imported);
            assertFalse(NexusIconConfig.isAnimationsEnabled());
            assertTrue(NexusIconConfig.hasCustomBottomTabOrder());
            assertEquals(NexusIconConfig.TAB_SLOT_SETTINGS_CALLS, NexusIconConfig.getBottomTabOrder().get(0));

            NexusIconEntry restored = NexusIconConfig.getEntry(NexusIconSlot.GLOBAL_OVERFLOW_3DOTS);
            assertNotNull(restored);
            assertTrue(restored.tintWithTheme);
            assertEquals(1.2f, restored.scale, 0.001f);
            assertNotNull(NexusIconConfig.resolveLocalFile(restored));
        } finally {
            bmp.recycle();
        }
    }

    @Test
    public void nexusIconDrawable_blocksExternalTintUnlessEnabled() {
        Bitmap bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(0xFF00CCAA);
        try {
            NexusIconEntry untintedEntry = NexusIconConfig.importFromBitmap(NexusIconSlot.TAB_SETTINGS, bmp, false, 1.0f);
            assertNotNull(untintedEntry);
            NexusIconDrawable untinted = new NexusIconDrawable(untintedEntry, 24);
            PorterDuffColorFilter filter = new PorterDuffColorFilter(Color.BLACK, PorterDuff.Mode.SRC_IN);
            untinted.setColorFilter(filter);
            assertNull("Untinted sticker drawable must ignore external SRC_IN tint", untinted.getEffectiveColorFilter());

            NexusIconEntry tintedEntry = NexusIconConfig.importFromBitmap(NexusIconSlot.TAB_SETTINGS, bmp, true, 1.0f);
            assertNotNull(tintedEntry);
            NexusIconDrawable tinted = new NexusIconDrawable(tintedEntry, 24);
            tinted.setColorFilter(filter);
            assertEquals("Tinted drawable must apply external ColorFilter", filter, tinted.getEffectiveColorFilter());

            ImageView iv = new ImageView(RuntimeEnvironment.getApplication());
            assertFalse(NexusIconManager.hasUntintedCustomIcon(iv));
            iv.setImageDrawable(untinted);
            assertTrue("Untinted NexusIconDrawable must be detected to skip monochrome hardware layer",
                    NexusIconManager.hasUntintedCustomIcon(iv));
            iv.setImageDrawable(tinted);
            assertFalse("Explicitly tinted NexusIconDrawable allows monochrome tint/layer",
                    NexusIconManager.hasUntintedCustomIcon(iv));
            assertFalse(NexusIconManager.hasUntintedCustomIcon(null));
        } finally {
            bmp.recycle();
        }
    }

    @Test
    public void studioHelpers_provideFallbackDrawablesAndTabTitlesForAllSlots() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        String[] keys = {
                "NexusIconSlotTabChats", "NexusIconSlotTabContacts", "NexusIconSlotTabCalls",
                "NexusIconSlotTabSettings", "NexusIconSlotTabNews", "NexusIconSlotTabProfile",
                "NexusIconSlotGlobalOverflow", "NexusIconSlotGlobalSearch", "NexusIconSlotGlobalBack",
                "NexusIconSlotGlobalQr", "NexusIconSlotProfileSetPhoto", "NexusIconSlotProfileEdit",
                "NexusIconSlotProfileSettings", "NexusIconSlotProfileShare", "NexusIconSlotProfileMessage",
                "NexusIconSlotProfileCall", "NexusIconSlotProfileVideo", "NexusIconSlotProfileMute",
                "NexusIconSlotProfileStory", "NexusIconSlotProfileStudio", "NexusIconSlotFabCompose",
                "NexusIconSlotFabStories", "NexusIconSlotDialogsPasscode", "NexusIconSlotChatAttach",
                "NexusIconSlotChatEmoji", "NexusIconSlotChatVoiceVideo", "NexusIconSlotChatSend",
                "NexusIconTabSlotChats", "NexusIconTabSlotNewsContacts",
                "NexusIconTabSlotSettingsCalls", "NexusIconTabSlotProfile"
        };
        int[] resIds = {
                R.string.NexusIconSlotTabChats, R.string.NexusIconSlotTabContacts, R.string.NexusIconSlotTabCalls,
                R.string.NexusIconSlotTabSettings, R.string.NexusIconSlotTabNews, R.string.NexusIconSlotTabProfile,
                R.string.NexusIconSlotGlobalOverflow, R.string.NexusIconSlotGlobalSearch, R.string.NexusIconSlotGlobalBack,
                R.string.NexusIconSlotGlobalQr, R.string.NexusIconSlotProfileSetPhoto, R.string.NexusIconSlotProfileEdit,
                R.string.NexusIconSlotProfileSettings, R.string.NexusIconSlotProfileShare, R.string.NexusIconSlotProfileMessage,
                R.string.NexusIconSlotProfileCall, R.string.NexusIconSlotProfileVideo, R.string.NexusIconSlotProfileMute,
                R.string.NexusIconSlotProfileStory, R.string.NexusIconSlotProfileStudio, R.string.NexusIconSlotFabCompose,
                R.string.NexusIconSlotFabStories, R.string.NexusIconSlotDialogsPasscode, R.string.NexusIconSlotChatAttach,
                R.string.NexusIconSlotChatEmoji, R.string.NexusIconSlotChatVoiceVideo, R.string.NexusIconSlotChatSend,
                R.string.NexusIconTabSlotChats, R.string.NexusIconTabSlotNewsContacts,
                R.string.NexusIconTabSlotSettingsCalls, R.string.NexusIconTabSlotProfile
        };
        // string_resource_ids.bin is generated by :TMessagesProj_App, not :TMessagesProj unit tests.
        SparseIntArray bindings = new SparseIntArray();
        HashMap<String, String> values = new HashMap<>();
        for (int i = 0; i < resIds.length; i++) {
            bindings.put(resIds[i], keys[i].hashCode());
            values.put(keys[i], ctx.getString(resIds[i]));
        }
        Field rawResField = Localization.class.getDeclaredField("rawResBindings");
        rawResField.setAccessible(true);
        rawResField.set(null, bindings);

        Field internalField = LocaleController.class.getDeclaredField("localizationInternal");
        internalField.setAccessible(true);
        internalField.set(LocaleController.getInstance(), new Localization.Builder().addLocalization(values).build());

        for (NexusIconSlot slot : NexusIconSlot.values()) {
            int resId = NexusIconStudioActivity.getSlotFallbackDrawableRes(slot);
            assertTrue("Missing fallback drawable for slot " + slot.key, resId != 0);
            String label = NexusIconStudioActivity.getSlotDisplayName(slot);
            assertNotNull("Null display name for slot " + slot.key, label);
            assertFalse("Empty display name for slot " + slot.key, label.trim().isEmpty());
            assertFalse("LOC_ERR for slot " + slot.key, label.startsWith("LOC_ERR"));
        }
        for (String tabKey : NexusIconConfig.DEFAULT_BOTTOM_TAB_ORDER) {
            String title = NexusIconStudioActivity.getBottomTabSlotTitle(tabKey);
            assertNotNull("Null tab title for key " + tabKey, title);
            assertFalse("Empty tab title for key " + tabKey, title.trim().isEmpty());
            assertFalse("LOC_ERR for tab key " + tabKey, title.startsWith("LOC_ERR"));
        }
    }

    @Test
    public void launcherIcons_keepLegacyNekoSelectableAndDefaultToNexusSky() {
        for (LauncherIconController.LauncherIcon icon : LauncherIconController.LauncherIcon.values()) {
            assertTrue("Missing mipmapRes for " + icon.name(), icon.mipmapRes != 0);
            assertTrue("Missing background for " + icon.name(), icon.background != 0);
            assertTrue("Missing foreground for " + icon.name(), icon.foreground != 0);
            assertTrue("Missing title for " + icon.name(), icon.title != 0);
        }
        assertEquals(R.mipmap.ic_launcher_neko, LauncherIconController.LauncherIcon.DEFAULT.mipmapRes);
        assertEquals(R.string.AppIconLegacyClassic, LauncherIconController.LauncherIcon.DEFAULT.title);
        assertEquals(LauncherIconController.LauncherIcon.NEXUS_SKY, LauncherIconController.LauncherIcon.values()[0]);
    }
}
