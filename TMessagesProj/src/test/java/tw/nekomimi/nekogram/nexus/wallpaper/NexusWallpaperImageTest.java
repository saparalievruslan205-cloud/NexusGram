package tw.nekomimi.nekogram.nexus.wallpaper;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, application = Application.class)
public class NexusWallpaperImageTest {

    @Test
    public void fullStrengthEqualsTheFixedBlur() {
        assertEquals(450, NexusWallpaperImage.blurSide(2400, 1f));
        assertEquals(12, NexusWallpaperImage.blurRadius(450, 1f));
    }

    @Test
    public void blurGrowsWithTheSlider() {
        for (int source : new int[]{810, 1280, 2400, 4000}) {
            float previous = 0f;
            for (int percent = 1; percent <= 100; percent++) {
                float strength = percent / 100f;
                int side = NexusWallpaperImage.blurSide(source, strength);
                int radius = NexusWallpaperImage.blurRadius(side, strength);
                assertTrue(side >= 450 && side <= NexusWallpaperImage.MAX_BLUR_SIDE);
                assertTrue(radius >= 1 && radius <= 12);
                float visible = radius / (float) side;
                assertTrue(source + " at " + percent + "%: " + visible + " after " + previous, visible >= previous * 0.9f);
                previous = Math.max(previous, visible);
            }
            assertEquals(12f / 450f, previous, 0.0001f);
        }
    }

    @Test
    public void defaultIsNoticeablyWeakerThanTheFixedBlur() {
        int side = NexusWallpaperImage.blurSide(2400, NexusWallpaperImage.DEFAULT_BLUR_STRENGTH);
        int radius = NexusWallpaperImage.blurRadius(side, NexusWallpaperImage.DEFAULT_BLUR_STRENGTH);
        assertTrue(radius / (float) side <= 12f / 450f / 2f);
    }

    @Test
    public void zeroTurnsTheBlurOff() {
        assertFalse(NexusWallpaperImage.isBlurVisible(0f));
        assertFalse(NexusWallpaperImage.isBlurVisible(0.004f));
        assertTrue(NexusWallpaperImage.isBlurVisible(0.01f));
    }

    @Test
    public void photoAlwaysFillsTheScreen() {
        int w = 1080, h = 2400;
        int[][] photos = {{3000, 4000}, {4000, 3000}, {4000, 2250}, {3000, 3000}, {1080, 2400}, {2160, 4800}};
        for (int[] photo : photos) {
            for (boolean turned : new boolean[]{false, true}) {
                float scale = NexusWallpaperImage.photoScale(photo[0], photo[1], turned, w, h);
                float shownW = (turned ? photo[1] : photo[0]) / scale;
                float shownH = (turned ? photo[0] : photo[1]) / scale;
                float stretch = Math.max(w / shownW, h / shownH);
                String name = photo[0] + "x" + photo[1] + (turned ? " turned" : "");
                // only very wide photos are stretched a little, to limit the memory they take
                assertTrue(name + " is stretched " + stretch, stretch <= (shownW > 2 * shownH ? 1.6f : 1.5f) || scale == 1f);
                assertTrue(name + " is too big", shownW * shownH <= 2.01f * w * h || scale == 1f);
            }
        }
    }

    @Test
    public void portraitCameraPhotoStoredOnItsSideStaysSharp() {
        // 4000x3000 with the "turn by 90" mark: was reduced to 810x1080 and stretched 2.2 times
        float scale = NexusWallpaperImage.photoScale(4000, 3000, true, 1080, 2400);
        assertTrue(3000 / scale >= 1080 - 1);
        assertTrue(4000 / scale >= 2400 - 1);
    }

    @Test
    public void smallPhotoAndUnknownSizeAreNotReduced() {
        assertEquals(1f, NexusWallpaperImage.photoScale(640, 480, false, 1080, 2400), 0f);
        assertEquals(1f, NexusWallpaperImage.photoScale(0, 0, false, 1080, 2400), 0f);
    }

    @Test
    public void cropTakesThePartOnTheScreen() {
        Bitmap wide = Bitmap.createBitmap(300, 100, Bitmap.Config.ARGB_8888);
        for (int x = 0; x < 300; x++) {
            for (int y = 0; y < 100; y++) {
                wide.setPixel(x, y, x < 100 ? Color.RED : x < 200 ? Color.GREEN : Color.BLUE);
            }
        }
        Bitmap left = NexusWallpaperImage.crop(wide, 1 / 3f, 0f);
        Bitmap middle = NexusWallpaperImage.crop(wide, 1 / 3f, 0.5f);
        Bitmap right = NexusWallpaperImage.crop(wide, 1 / 3f, 1f);
        assertEquals(100, left.getWidth());
        assertEquals(100, left.getHeight());
        assertEquals(Color.RED, left.getPixel(50, 50));
        assertEquals(Color.GREEN, middle.getPixel(50, 50));
        assertEquals(Color.BLUE, right.getPixel(50, 50));
        assertEquals(300, NexusWallpaperImage.crop(wide, 2f, 5f).getWidth());
    }

    @Test
    public void blurSourceIsAnIndependentCopy() {
        Bitmap photo = Bitmap.createBitmap(1000, 3200, Bitmap.Config.ARGB_8888);
        photo.eraseColor(Color.MAGENTA);
        Bitmap source = NexusWallpaperImage.createBlurSource(photo);
        assertNotNull(source);
        assertNotSame(photo, source);
        assertEquals(500, source.getWidth());
        assertEquals(1600, source.getHeight());
        photo.recycle();
        assertFalse(source.isRecycled());
        assertEquals(Color.MAGENTA, source.getPixel(250, 800));
        assertNull(NexusWallpaperImage.createBlurSource(photo));
        assertNull(NexusWallpaperImage.createBlurSource(null));
    }
}
