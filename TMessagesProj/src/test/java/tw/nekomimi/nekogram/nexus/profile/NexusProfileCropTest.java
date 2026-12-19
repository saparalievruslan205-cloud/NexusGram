package tw.nekomimi.nekogram.nexus.profile;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.Utilities;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class NexusProfileCropTest {

    @Before
    public void setUp() {
        ApplicationLoader.applicationContext = RuntimeEnvironment.getApplication();
        NexusProfileConfig.resetCacheForTesting();
        NexusProfileConfig.resetToDefaults();
    }

    @After
    public void tearDown() {
        NexusProfileConfig.resetToDefaults();
        NexusProfileConfig.resetCacheForTesting();
    }

    @Test
    public void computeHeaderAspectRatio_clampsProperly() {
        assertEquals(0.78f, NexusProfileCropActivity.computeHeaderAspectRatio(400, 900), 0.001f);
        assertEquals(1.35f, NexusProfileCropActivity.computeHeaderAspectRatio(1600, 600), 0.001f);
        assertEquals(1.06f, NexusProfileCropActivity.computeHeaderAspectRatio(0, 0), 0.001f);
        assertEquals(1.0f, NexusProfileCropActivity.computeHeaderAspectRatio(1080, 1080), 0.001f);
    }

    @Test
    public void computeNormalizedCropRect_mapsTopAndBottomRegions() {
        // 100x200 portrait scaled 2x -> 200x400; crop box is [0,0,200,200]
        Matrix mTop = new Matrix();
        mTop.postScale(2f, 2f);
        RectF topCrop = NexusProfileCropActivity.computeNormalizedCropRect(100, 200, new RectF(0, 0, 200, 200), mTop);
        assertEquals(0f, topCrop.left, 0.01f);
        assertEquals(0f, topCrop.top, 0.01f);
        assertEquals(1f, topCrop.right, 0.01f);
        assertEquals(0.5f, topCrop.bottom, 0.01f);

        // Shift image up by 200px so the bottom half sits in the crop box
        Matrix mBot = new Matrix();
        mBot.postScale(2f, 2f);
        mBot.postTranslate(0f, -200f);
        RectF botCrop = NexusProfileCropActivity.computeNormalizedCropRect(100, 200, new RectF(0, 0, 200, 200), mBot);
        assertEquals(0.5f, botCrop.top, 0.01f);
        assertEquals(1f, botCrop.bottom, 0.01f);
    }

    @Test
    public void cropBitmap_extractsSelectedTopRegionAndHandlesRotation() {
        Bitmap tall = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(tall);
        Paint p = new Paint();
        // Top half pure red, bottom half pure blue
        p.setColor(Color.RED);
        c.drawRect(0, 0, 100, 100, p);
        p.setColor(Color.BLUE);
        c.drawRect(0, 100, 100, 200, p);

        Bitmap croppedTop = null;
        Bitmap croppedBot = null;
        Bitmap rotated = null;
        try {
            croppedTop = NexusProfileCropActivity.cropBitmap(tall, new RectF(0f, 0f, 1f, 0.5f), 0, 512);
            assertNotNull(croppedTop);
            assertEquals(100, croppedTop.getWidth());
            assertEquals(100, croppedTop.getHeight());
            assertEquals(Color.RED, croppedTop.getPixel(50, 50));

            croppedBot = NexusProfileCropActivity.cropBitmap(tall, new RectF(0f, 0.5f, 1f, 1f), 0, 512);
            assertNotNull(croppedBot);
            assertEquals(Color.BLUE, croppedBot.getPixel(50, 50));

            // 90 deg rotation turns 100x200 into 200x100; right half is red (original top)
            rotated = NexusProfileCropActivity.cropBitmap(tall, new RectF(0.5f, 0f, 1f, 1f), 90, 512);
            assertNotNull(rotated);
            assertEquals(100, rotated.getWidth());
            assertEquals(100, rotated.getHeight());
            assertEquals(Color.RED, rotated.getPixel(50, 50));
        } finally {
            tall.recycle();
            if (croppedTop != null) croppedTop.recycle();
            if (croppedBot != null) croppedBot.recycle();
            if (rotated != null) rotated.recycle();
        }
    }

    @Test
    public void saveCroppedBackdropBitmap_persistsBothCroppedAndSourceFiles() {
        Bitmap source = Bitmap.createBitmap(120, 200, Bitmap.Config.ARGB_8888);
        source.eraseColor(0xFF1E3A8A);
        Bitmap cropped = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
        cropped.eraseColor(0xFFDC2626);
        try {
            assertTrue(NexusProfileConfig.saveCroppedBackdropBitmap(cropped, source));
            assertTrue(NexusProfileConfig.hasCustomBackdropFile());
            assertTrue(NexusProfileConfig.getCustomBackdropFile().exists());
            assertTrue(NexusProfileConfig.getCustomBackdropSourceFile().exists());

            NexusProfileConfig.removeCustomBackdropImage();
            assertFalse(NexusProfileConfig.hasCustomBackdropFile());
            if (Utilities.globalQueue != null) {
                CountDownLatch latch = new CountDownLatch(1);
                Utilities.globalQueue.postRunnable(latch::countDown);
                try {
                    assertTrue("globalQueue did not drain delete task", latch.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    fail("Interrupted while waiting for async backdrop deletion");
                }
            }
            assertFalse(NexusProfileConfig.getCustomBackdropFile().exists());
            assertFalse(NexusProfileConfig.getCustomBackdropSourceFile().exists());
        } finally {
            source.recycle();
            cropped.recycle();
        }
    }
}
