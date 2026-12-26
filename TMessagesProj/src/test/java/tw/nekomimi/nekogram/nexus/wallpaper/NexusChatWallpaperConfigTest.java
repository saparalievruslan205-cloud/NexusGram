package tw.nekomimi.nekogram.nexus.wallpaper;

import android.app.Application;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.theme.ThemeKey;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class NexusChatWallpaperConfigTest {

    private File tempImg;

    @Before
    public void setUp() throws Exception {
        ApplicationLoader.applicationContext = RuntimeEnvironment.getApplication();
        NexusChatWallpaperConfig.resetAllForTesting();
        tempImg = new File(RuntimeEnvironment.getApplication().getCacheDir(), "sample_wp.jpg");
        try (FileOutputStream fos = new FileOutputStream(tempImg)) {
            fos.write("FAKE_JPEG_DATA_123456789".getBytes(StandardCharsets.UTF_8));
        }
    }

    @After
    public void tearDown() {
        NexusChatWallpaperConfig.resetAllForTesting();
        if (tempImg != null && tempImg.exists()) {
            //noinspection ResultOfMethodCallIgnored
            tempImg.delete();
        }
    }

    @Test
    public void savesAndIsolatesPhotoGradientThemeAndHidePerAccountAndDialog() {
        long groupA = -100111222333L;
        long groupB = -100444555666L;

        // 1. Photo wallpaper saved for account 0, group A
        Theme.OverrideWallpaperInfo photoInfo = new Theme.OverrideWallpaperInfo();
        photoInfo.isBlurred = true;
        photoInfo.isMotion = false;
        photoInfo.intensity = 0.25f;
        photoInfo.slug = "";

        TLRPC.WallPaper savedPhoto = NexusChatWallpaperConfig.saveFromPreview(0, groupA, tempImg, photoInfo, null);
        assertNotNull(savedPhoto);
        assertTrue(savedPhoto instanceof TLRPC.TL_wallPaper);
        assertNotNull(savedPhoto.uploadingImage);
        File copied = new File(savedPhoto.uploadingImage);
        assertTrue(copied.isFile());
        assertTrue(copied.length() > 0);
        assertFalse("The file is blurred already, the chat must not blur it again", savedPhoto.settings.blur);
        assertEquals(25, savedPhoto.settings.intensity);

        // Isolation: account 1 and group B must be untouched
        assertTrue(NexusChatWallpaperConfig.hasOverride(0, groupA));
        assertFalse(NexusChatWallpaperConfig.hasOverride(1, groupA));
        assertFalse(NexusChatWallpaperConfig.hasOverride(0, groupB));

        // 2. Gradient wallpaper saved for group B
        Theme.OverrideWallpaperInfo gradInfo = new Theme.OverrideWallpaperInfo();
        gradInfo.color = 0xFF112233;
        gradInfo.gradientColor1 = 0xFF223344;
        gradInfo.gradientColor2 = 0xFF334455;
        gradInfo.gradientColor3 = 0xFF445566;
        gradInfo.rotation = 135;
        gradInfo.intensity = 0.5f;
        gradInfo.slug = Theme.COLOR_BACKGROUND_SLUG;
        TLRPC.WallPaper savedGrad = NexusChatWallpaperConfig.saveFromPreview(0, groupB, null, gradInfo, null);
        assertNotNull(savedGrad);
        assertTrue(savedGrad instanceof TLRPC.TL_wallPaperNoFile);
        assertEquals(0xFF112233, savedGrad.settings.background_color);
        assertEquals(135, savedGrad.settings.rotation);

        // 3. Overwriting group A with local theme deletes old copied image
        ThemeKey key = ThemeKey.ofEmoticon("❤");
        NexusChatWallpaperConfig.saveLocalTheme(0, groupA, key);
        assertFalse("Previous copied image should be cleaned up", copied.exists());
        assertNull(NexusChatWallpaperConfig.getLocalWallPaper(0, groupA));
        assertEquals("❤", NexusChatWallpaperConfig.getLocalThemeKey(0, groupA).emoticon);

        // 4. Hide group wallpaper mode
        NexusChatWallpaperConfig.setHideGroupWallpaper(0, groupA);
        assertTrue(NexusChatWallpaperConfig.isHidingGroupWallpaper(0, groupA));
        assertNull(NexusChatWallpaperConfig.getLocalWallPaper(0, groupA));
        assertNull(NexusChatWallpaperConfig.getLocalThemeKey(0, groupA));

        // 5. Clear removes override cleanly
        NexusChatWallpaperConfig.clear(0, groupA);
        assertFalse(NexusChatWallpaperConfig.hasOverride(0, groupA));
        assertFalse(NexusChatWallpaperConfig.isHidingGroupWallpaper(0, groupA));
    }

    @Test
    public void missingImageFileReturnsNullGracefully() {
        long groupId = -100999888777L;
        Theme.OverrideWallpaperInfo photoInfo = new Theme.OverrideWallpaperInfo();
        TLRPC.WallPaper wp = NexusChatWallpaperConfig.saveFromPreview(0, groupId, tempImg, photoInfo, null);
        assertNotNull(wp);
        File copied = new File(wp.uploadingImage);
        assertTrue(copied.delete());
        assertNull(NexusChatWallpaperConfig.getLocalWallPaper(0, groupId));
    }

    @Test
    public void backgroundSavedByAnOlderVersionIsNotBlurredTwice() {
        long groupId = -100777666555L;
        String json = "{\"mode\":1,\"updatedAt\":5,\"localImagePath\":\"" + tempImg.getAbsolutePath().replace("\\", "\\\\")
                + "\",\"isBlurred\":true,\"isMotion\":true,\"intensity\":20}";
        NexusChatWallpaperConfig.LocalWallpaperEntry entry;
        try {
            entry = NexusChatWallpaperConfig.LocalWallpaperEntry.fromJson(new org.json.JSONObject(json));
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
        assertNotNull(entry);
        assertTrue(entry.isBlurred);
        TLRPC.WallPaper wp = NexusChatWallpaperConfig.toWallPaper(entry);
        assertNotNull(wp);
        assertEquals(tempImg.getAbsolutePath(), wp.uploadingImage);
        assertFalse(wp.settings.blur);
        assertTrue(wp.settings.motion);
        assertEquals(20, wp.settings.intensity);
        assertFalse(NexusChatWallpaperConfig.hasOverride(0, groupId));
    }

    @Test
    public void lostPictureKeepsThePreviousBackground() {
        long groupId = -100123123123L;
        Theme.OverrideWallpaperInfo info = new Theme.OverrideWallpaperInfo();
        TLRPC.WallPaper first = NexusChatWallpaperConfig.saveFromPreview(0, groupId, tempImg, info, null);
        assertNotNull(first);
        File missing = new File(tempImg.getParentFile(), "no_such_file.jpg");
        assertNull(NexusChatWallpaperConfig.saveFromPreview(0, groupId, missing, info, null));
        TLRPC.WallPaper kept = NexusChatWallpaperConfig.getLocalWallPaper(0, groupId);
        assertNotNull(kept);
        assertEquals(first.uploadingImage, kept.uploadingImage);
    }
}
