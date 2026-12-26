package tw.nekomimi.nekogram.nexus.social;

import android.app.Application;
import android.graphics.Bitmap;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.ApplicationLoader;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Collections;

import tw.nekomimi.nekogram.nexus.avatarframe.NexusAvatarFrameStyle;
import tw.nekomimi.nekogram.nexus.profile.NexusProfileConfig;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class NexusSocialProfileTest {

    @Before
    public void setUp() {
        ApplicationLoader.applicationContext = RuntimeEnvironment.getApplication();
        NexusSocialProfileManager.setSuppressAutoSyncForTesting(true);
        NexusSocialProfileConfig.resetAllForTesting();
        NexusSocialProfileManager.clearMemoryCache();
    }

    @After
    public void tearDown() {
        NexusSocialProfileConfig.resetAllForTesting();
        NexusSocialProfileManager.clearMemoryCache();
        NexusSocialProfileManager.setSuppressAutoSyncForTesting(false);
    }

    @Test
    public void ecdsaIdentitySignsAndVerifiesCanonicalMessage() throws Exception {
        NexusSocialProfileCrypto.DeviceIdentity id = NexusSocialProfileConfig.getOrCreateIdentity(123456L);
        assertNotNull(id);
        // Second call returns same persisted identity
        NexusSocialProfileCrypto.DeviceIdentity id2 = NexusSocialProfileConfig.getOrCreateIdentity(123456L);
        assertNotNull(id2);
        assertEquals(id.publicKeySpkiB64u, id2.publicKeySpkiB64u);
        assertEquals(id.privateKeyPkcs8B64u, id2.privateKeyPkcs8B64u);

        byte[] body = "{\"hello\":1}".getBytes(StandardCharsets.UTF_8);
        long ts = 1798260000L;
        String sigB64u = NexusSocialProfileCrypto.signRequest(id, "PUT", "/v1/profile", 123456L, ts, body);

        byte[] spki = NexusSocialProfileCrypto.base64UrlDecode(id.publicKeySpkiB64u);
        PublicKey pubKey = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(spki));
        Signature verifier = Signature.getInstance("SHA256withECDSA");
        verifier.initVerify(pubKey);
        String msg = NexusSocialProfileCrypto.buildCanonicalMessage("PUT", "/v1/profile", 123456L, ts, body);
        verifier.update(msg.getBytes(StandardCharsets.UTF_8));
        assertTrue("Signature must verify against exported SPKI public key",
                verifier.verify(NexusSocialProfileCrypto.base64UrlDecode(sigB64u)));
    }

    @Test
    public void configPersistsPrivacyListsAndHttpsUrlValidation() {
        assertTrue(NexusSocialProfileConfig.isShareBackdropEnabled());
        assertTrue(NexusSocialProfileConfig.isShareAvatarFrameEnabled());
        assertTrue(NexusSocialProfileConfig.isShowOthersEnabled());
        assertEquals(NexusSocialProfileConfig.VisibilityMode.EVERYBODY, NexusSocialProfileConfig.getVisibilityMode());

        NexusSocialProfileConfig.setShareBackdropEnabled(false);
        NexusSocialProfileConfig.setVisibilityMode(NexusSocialProfileConfig.VisibilityMode.ONLY_ALLOWED);
        NexusSocialProfileConfig.setAllowUserIds(42L, Arrays.asList(100L, -5L, 0L, 200L, 100L));
        NexusSocialProfileConfig.setBlockUserIds(42L, Collections.singletonList(300L));

        assertFalse(NexusSocialProfileConfig.isShareBackdropEnabled());
        assertEquals(NexusSocialProfileConfig.VisibilityMode.ONLY_ALLOWED, NexusSocialProfileConfig.getVisibilityMode());
        assertEquals(Arrays.asList(100L, 200L), NexusSocialProfileConfig.getAllowUserIds(42L));
        assertEquals(Collections.singletonList(300L), NexusSocialProfileConfig.getBlockUserIds(42L));

        assertFalse(NexusSocialProfileConfig.setCustomServerUrl("http://insecure.example.com"));
        assertTrue(NexusSocialProfileConfig.setCustomServerUrl("https://nexusgram-profiles.vercel.app///"));
        assertEquals("https://nexusgram-profiles.vercel.app", NexusSocialProfileConfig.getCustomServerUrl());
    }

    @Test
    public void remoteStyleSanitizesActionStyleAndParsesAvatarFrame() throws Exception {
        File dummyArt = File.createTempFile("nexus_art", ".webp", RuntimeEnvironment.getApplication().getCacheDir());
        try (FileOutputStream fos = new FileOutputStream(dummyArt)) {
            fos.write(new byte[]{1, 2, 3, 4});
        }
        try {
            JSONObject styleJson = new JSONObject();
            styleJson.put("enabled", true);
            styleJson.put("mode", "CUSTOM_IMAGE");
            styleJson.put("coverage", "HEADER_PLUS_BLUR_BODY");
            styleJson.put("blur", 12);
            styleJson.put("dim", 30);
            styleJson.put("glass", 85);
            styleJson.put("primary", 0xFF102030);
            styleJson.put("secondary", 0xFF203040);
            styleJson.put("accent", 0xFF55AAFF);
            styleJson.put("isLight", false);
            styleJson.put("avatarShape", "SQUIRCLE");
            styleJson.put("actionStyle", "HIDDEN"); // must never hide remote buttons
            styleJson.put("actionRadius", 14);

            NexusSocialProfileModel.ProfileVisualSnapshot visual = NexusSocialProfileModel.parseRemoteProfileStyle(
                    styleJson, 12345L, dummyArt, "abcdef0123456789abcdef01");
            assertNotNull(visual);
            assertTrue(visual.isRemote);
            assertTrue(visual.isActive());
            assertTrue(visual.isFullScreenActive());
            assertEquals(NexusProfileConfig.BackdropCoverage.HEADER_PLUS_BLUR_BODY, visual.coverage);
            assertEquals(NexusProfileConfig.AvatarShape.SQUIRCLE, visual.avatarShape);
            assertEquals("Remote profile must never hide viewer action buttons",
                    NexusProfileConfig.ActionButtonStyle.ICON_AND_TEXT, visual.actionButtonStyle);

            JSONObject frameObj = new JSONObject();
            frameObj.put("enabled", true);
            frameObj.put("style", NexusAvatarFrameStyle.forPreset(NexusAvatarFrameStyle.PRESET_CAT_EARS).toJson(false));
            NexusAvatarFrameStyle parsedFrame = NexusSocialProfileModel.parseRemoteAvatarFrame(frameObj, null, null);
            assertNotNull(parsedFrame);
            assertEquals(NexusAvatarFrameStyle.PRESET_CAT_EARS, parsedFrame.presetId);
            assertTrue(parsedFrame.hasVisibleContent());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            dummyArt.delete();
        }
    }

    @Test
    public void putPayloadOmitsDisabledBackdropAndRespectsPrivacy() {
        NexusSocialProfileModel.ProfileVisualSnapshot own = new NexusSocialProfileModel.ProfileVisualSnapshot(
                false, true, NexusProfileConfig.BackdropMode.PRESET_AURORA,
                NexusProfileConfig.BackdropCoverage.FULL_PROFILE,
                8, 22, 18, 38, 75, 74, 16, NexusProfileConfig.CardGlassTone.AUTO,
                true, 0xFF112233, 0xFF223344, 0xFF33AAFF, false,
                NexusProfileConfig.AvatarShape.CIRCLE, NexusProfileConfig.ActionButtonStyle.HIDDEN, 16,
                1L, 1L, null
        );
        JSONObject payload = NexusSocialProfileModel.buildPutPayloadJson(
                NexusSocialProfileConfig.VisibilityMode.EVERYBODY,
                Collections.singletonList(777L),
                Collections.singletonList(999L),
                false, // shareBackdrop OFF
                true,
                own,
                true,
                NexusAvatarFrameStyle.forPreset(NexusAvatarFrameStyle.PRESET_NEON_RING),
                null,
                true,
                null,
                true,
                null,
                true,
                new JSONObject()
        );
        assertFalse(payload.optJSONObject("profileStyle").optBoolean("enabled"));
        assertTrue(payload.optJSONObject("avatarFrame").optBoolean("enabled"));
        assertEquals("999", payload.optJSONObject("privacy").optJSONArray("blockIds").optString(0));
        assertEquals("A list the chosen mode doesn't use must stay on the device",
                0, payload.optJSONObject("privacy").optJSONArray("allowIds").length());
    }

    @Test
    public void compressBackdropFitsUnderLimit() throws Exception {
        Bitmap bmp = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(0xFF224466);
        File src = File.createTempFile("nexus_backdrop_src", ".png", RuntimeEnvironment.getApplication().getCacheDir());
        try (FileOutputStream fos = new FileOutputStream(src)) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
        } finally {
            bmp.recycle();
        }
        try {
            byte[] compressed = NexusSocialProfileManager.compressBackdropToWebp(src, 250 * 1024);
            assertNotNull(compressed);
            assertTrue(compressed.length > 0 && compressed.length <= 250 * 1024);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            src.delete();
        }
    }

    @Test
    public void batchFrameMergeDoesNotPoisonFullProfileFetchWhenUpdatedAtChanges() {
        long uid = 9218481296L;
        // 1. Prior negative full fetch (user had not configured a profile yet)
        NexusSocialProfileManager.putCacheForTesting(uid, new NexusSocialProfileModel.RemoteProfileData(
                uid, false, 0L, 1000L, null, null, null, null, null, true));

        // 2. User publishes backdrop + Cat Ears frame; batch frame fetch sees the new updatedAt
        NexusAvatarFrameStyle catEars = NexusAvatarFrameStyle.forPreset(NexusAvatarFrameStyle.PRESET_CAT_EARS);
        NexusSocialProfileManager.mergeBatchFrameIntoCache(uid, 2000L, 55555L, catEars, null, null);

        NexusSocialProfileModel.RemoteProfileData merged = NexusSocialProfileManager.getCachedProfile(uid);
        assertNotNull(merged);
        assertNotNull("Avatar frame from batch must be available immediately", merged.avatarFrameStyle);
        assertFalse("isFullProfileFetch MUST be false so ProfileActivity fetches the new backdrop!",
                merged.isFullProfileFetch);

        // 3. Once full profile IS fetched for updatedAt=55555L, a subsequent batch fetch with same updatedAt keeps it
        NexusSocialProfileModel.ProfileVisualSnapshot visual = new NexusSocialProfileModel.ProfileVisualSnapshot(
                true, true, NexusProfileConfig.BackdropMode.PRESET_CYBER_NEON,
                NexusProfileConfig.BackdropCoverage.FULL_PROFILE,
                6, 18, 16, 32, 85, 72, 18, NexusProfileConfig.CardGlassTone.ART_TINT,
                true, 0xFF1A0F33, 0xFF47166B, 0xFFFF49C1, false,
                NexusProfileConfig.AvatarShape.SQUIRCLE, NexusProfileConfig.ActionButtonStyle.ICON_AND_TEXT, 16,
                55555L, 55555L, null);
        NexusSocialProfileManager.putCacheForTesting(uid, new NexusSocialProfileModel.RemoteProfileData(
                uid, true, 55555L, 3000L, visual, null, catEars, null, null, true));
        NexusSocialProfileManager.mergeBatchFrameIntoCache(uid, 4000L, 55555L, catEars, null, null);

        NexusSocialProfileModel.RemoteProfileData kept = NexusSocialProfileManager.getCachedProfile(uid);
        assertNotNull(kept);
        assertTrue(kept.isFullProfileFetch);
        assertNotNull(kept.profileVisual);
    }
}
