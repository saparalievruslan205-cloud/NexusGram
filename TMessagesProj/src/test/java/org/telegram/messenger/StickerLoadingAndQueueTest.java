package org.telegram.messenger;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.telegram.DispatchQueuePriority;
import org.telegram.ui.Components.Reactions.HwEmojis;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class)
public class StickerLoadingAndQueueTest {

    private Handler previousHandler;

    @Before
    public void setUp() {
        Application app = RuntimeEnvironment.getApplication();
        ApplicationLoader.applicationContext = app;
        previousHandler = ApplicationLoader.applicationHandler;
        ApplicationLoader.applicationHandler = new Handler(Looper.getMainLooper());
    }

    @After
    public void tearDown() {
        HwEmojis.disableHw();
        ApplicationLoader.applicationHandler = previousHandler;
    }

    @Test
    public void dispatchQueuePriorityPauseAndResumeDoNotDeadlock() throws Exception {
        DispatchQueuePriority queue = new DispatchQueuePriority("testQueue");
        CountDownLatch executed = new CountDownLatch(1);
        queue.pause();
        queue.pause(); // idempotent while paused
        queue.postRunnable(executed::countDown);

        assertFalse("Task must wait while paused", executed.await(80, TimeUnit.MILLISECONDS));

        queue.resume();
        queue.resume(); // idempotent while resumed
        assertTrue("Task must run after resume", executed.await(2, TimeUnit.SECONDS));
    }

    @Test
    public void hwEmojisWatchdogResumesCacheOutQueueIfDisableHwMissed() throws Exception {
        CountDownLatch executed = new CountDownLatch(1);
        HwEmojis.beforePreparing();
        assertTrue(HwEmojis.isHwEnabledOrPreparing());

        ImageLoader.getInstance().getCacheOutQueue().postRunnable(executed::countDown);
        assertFalse("cacheOutQueue must remain paused while preparing", executed.await(60, TimeUnit.MILLISECONDS));

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(3000, TimeUnit.MILLISECONDS);
        assertFalse("Watchdog must reset HwEmojis state", HwEmojis.isHwEnabledOrPreparing());
        assertTrue("Watchdog must resume cacheOutQueue", executed.await(2, TimeUnit.SECONDS));
    }

    @Test
    public void hwEmojisEnableHwReArmsWatchdogAndDisableCancelsCleanly() throws Exception {
        HwEmojis.enableHw();
        assertTrue(HwEmojis.isHwEnabled());
        HwEmojis.disableHw();
        assertFalse(HwEmojis.isHwEnabled());
        assertFalse(HwEmojis.isHwEnabledOrPreparing());

        CountDownLatch executed = new CountDownLatch(1);
        ImageLoader.getInstance().getCacheOutQueue().postRunnable(executed::countDown);
        assertTrue(executed.await(2, TimeUnit.SECONDS));
    }
}
