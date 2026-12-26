package tw.nekomimi.nekogram.nexus.push;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserManager;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.utils.twidget.WidgetEngineService;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Battery-friendly watchdog and boot/update receiver that keeps MTProto push connections
 * and {@code NotificationsService} alive on aggressive Chinese OEM ROMs.
 *
 * <p>This exported receiver accepts ONLY system boot/unlock/package-replace broadcasts.
 * Internal watchdog ticks and restart broadcasts are handled by {@link InternalReceiver}
 * ({@code android:exported="false"}).
 */
public class NexusPushWatchdog extends BroadcastReceiver {

    public static final String ACTION_WATCHDOG_TICK = "tw.nekomimi.nekogram.nexus.push.WATCHDOG_TICK";
    public static final String ACTION_PUSH_HEARTBEAT = "tw.nekomimi.nekogram.nexus.push.HEARTBEAT";
    public static final String ACTION_TELEGRAM_START = "org.telegram.start";

    private static final String LOG_TAG = "NexusPush";
    private static final int JOB_ID = 0x4E585057;
    private static final int ALARM_PERIODIC_REQUEST_CODE = 0x4E5801;
    private static final int ALARM_RESTART_REQUEST_CODE = 0x4E5802;
    private static final int ALARM_HEARTBEAT_REQUEST_CODE = 0x4E5803;
    private static final long MIN_JOB_PERIOD_MS = TimeUnit.MINUTES.toMillis(15);
    static final long HEARTBEAT_INTERVAL_MS = 150_000L;
    @VisibleForTesting
    static final long HEARTBEAT_SETTLE_HOLD_MS = 4_500L;
    private static final long MAX_SHORT_WAKELOCK_MS = 30_000L;
    @VisibleForTesting
    static final long MIN_RECEIVE_INTERVAL_MS = 5_000L;

    private static final Object STATE_LOCK = new Object();
    private static final Object WAKELOCK_LOCK = new Object();
    private static PowerManager.WakeLock sharedWakeLock;
    private static long lastReceiveElapsedMs;
    private static long scheduledPeriodicAlarmTriggerAtMs;
    private static long scheduledPeriodicAlarmIntervalMs;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || WidgetEngineService.isEngineProcess()) {
            return;
        }
        final String action = intent != null ? intent.getAction() : null;
        if (!isAllowedSystemAction(action)) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("NexusPushWatchdog ignoring disallowed system action=" + action);
            }
            return;
        }
        if (Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)) {
            // Credential-encrypted storage is locked during Direct Boot; wait cleanly for
            // USER_UNLOCKED / BOOT_COMPLETED instead of scheduling a blind retry.
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("NexusPushWatchdog received LOCKED_BOOT_COMPLETED, waiting for user unlock");
            }
            return;
        }
        dispatchBroadcast(this, context, action);
    }

    /**
     * Non-exported receiver for internal watchdog ticks and in-app restart broadcasts.
     */
    public static final class InternalReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (context == null || WidgetEngineService.isEngineProcess()) {
                return;
            }
            final String action = intent != null ? intent.getAction() : null;
            if (!isAllowedInternalAction(action)) {
                if (BuildVars.LOGS_ENABLED) {
                    FileLog.d("NexusPushWatchdog.InternalReceiver ignoring disallowed action=" + action);
                }
                return;
            }
            if (ACTION_PUSH_HEARTBEAT.equals(action)) {
                dispatchHeartbeat(this, context);
                return;
            }
            dispatchBroadcast(this, context, action);
        }
    }

    @VisibleForTesting
    static boolean isAllowedSystemAction(@Nullable String action) {
        return Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || Intent.ACTION_USER_UNLOCKED.equals(action);
    }

    @VisibleForTesting
    static boolean isAllowedInternalAction(@Nullable String action) {
        return ACTION_WATCHDOG_TICK.equals(action)
                || ACTION_PUSH_HEARTBEAT.equals(action)
                || ACTION_TELEGRAM_START.equals(action);
    }

    public static void acquireShortWakeLock(@Nullable Context context, @NonNull String tag, long timeoutMs) {
        if (context == null) {
            return;
        }
        try {
            long clampedTimeout = Math.max(1_000L, Math.min(timeoutMs, MAX_SHORT_WAKELOCK_MS));
            synchronized (WAKELOCK_LOCK) {
                if (sharedWakeLock == null) {
                    PowerManager pm = (PowerManager) context.getApplicationContext().getSystemService(Context.POWER_SERVICE);
                    if (pm == null) {
                        return;
                    }
                    sharedWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag);
                    sharedWakeLock.setReferenceCounted(false);
                }
                sharedWakeLock.acquire(clampedTimeout);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void releaseWakeLock() {
        try {
            synchronized (WAKELOCK_LOCK) {
                if (sharedWakeLock != null && sharedWakeLock.isHeld()) {
                    sharedWakeLock.release();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @Nullable
    private static PowerManager.WakeLock acquireLocalWakeLock(@Nullable Context context, @NonNull String tag, long timeoutMs) {
        if (context == null) {
            return null;
        }
        try {
            PowerManager pm = (PowerManager) context.getApplicationContext().getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return null;
            }
            PowerManager.WakeLock lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag);
            lock.setReferenceCounted(false);
            lock.acquire(Math.max(1_000L, Math.min(timeoutMs, MAX_SHORT_WAKELOCK_MS)));
            return lock;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void releaseLocalWakeLock(@Nullable PowerManager.WakeLock lock) {
        if (lock == null) {
            return;
        }
        try {
            if (lock.isHeld()) {
                lock.release();
            }
        } catch (Throwable ignored) {
        }
    }

    @VisibleForTesting
    static boolean tryAcquireReceiveSlot(long nowElapsedMs) {
        synchronized (STATE_LOCK) {
            if (lastReceiveElapsedMs > 0L
                    && nowElapsedMs >= lastReceiveElapsedMs
                    && (nowElapsedMs - lastReceiveElapsedMs) < MIN_RECEIVE_INTERVAL_MS) {
                return false;
            }
            lastReceiveElapsedMs = nowElapsedMs;
            return true;
        }
    }

    public static boolean isUserUnlocked(@Nullable Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || context == null) {
            return true;
        }
        try {
            UserManager userManager = (UserManager) context.getSystemService(Context.USER_SERVICE);
            return userManager == null || userManager.isUserUnlocked();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void dispatchBroadcast(BroadcastReceiver receiver, Context context, String action) {
        final Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!isUserUnlocked(appContext)) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("NexusPushWatchdog skipping action=" + action + " while user storage is locked");
            }
            return;
        }
        if (!tryAcquireReceiveSlot(SystemClock.elapsedRealtime())) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("NexusPushWatchdog throttled action=" + action);
            }
            return;
        }
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("NexusPushWatchdog.onReceive action=" + action);
        }

        final PendingResult pendingResult = receiver.goAsync();
        final AtomicBoolean finished = new AtomicBoolean(false);
        Runnable finishPending = () -> {
            if (pendingResult != null && finished.compareAndSet(false, true)) {
                try {
                    pendingResult.finish();
                } catch (Throwable ignored) {
                }
            }
        };
        Runnable work = () -> {
            try {
                handleWakeup(appContext, false, finishPending);
            } catch (Throwable e) {
                FileLog.e(e);
                finishPending.run();
            }
        };
        if (Utilities.globalQueue != null) {
            Utilities.globalQueue.postRunnable(work);
        } else {
            work.run();
        }
    }

    private static void dispatchHeartbeat(BroadcastReceiver receiver, Context context) {
        final Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!isUserUnlocked(appContext)) {
            return;
        }
        final PendingResult pendingResult = receiver.goAsync();
        final AtomicBoolean finished = new AtomicBoolean(false);
        Runnable finishPending = () -> {
            if (pendingResult != null && finished.compareAndSet(false, true)) {
                try {
                    pendingResult.finish();
                } catch (Throwable ignored) {
                }
            }
        };
        Runnable work = () -> {
            try {
                handleHeartbeat(appContext, finishPending);
            } catch (Throwable e) {
                FileLog.e(e);
                finishPending.run();
            }
        };
        if (Utilities.globalQueue != null) {
            Utilities.globalQueue.postRunnable(work);
        } else {
            work.run();
        }
    }

    public static void handleHeartbeat(@Nullable Context context, @Nullable Runnable onComplete) {
        final AtomicBoolean completed = new AtomicBoolean(false);
        Runnable finishOnce = () -> {
            if (onComplete != null && completed.compareAndSet(false, true)) {
                onComplete.run();
            }
        };
        if (context == null || WidgetEngineService.isEngineProcess()) {
            finishOnce.run();
            return;
        }
        final Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!isUserUnlocked(appContext)) {
            finishOnce.run();
            return;
        }
        if (ApplicationLoader.applicationContext == null) {
            ApplicationLoader.applicationContext = appContext;
        }
        if (!isPushServiceAllowed() || !NexusPushConfig.isEffectiveForegroundPushEnabled()) {
            cancelHeartbeat(appContext);
            finishOnce.run();
            return;
        }

        final PowerManager.WakeLock localWakeLock = acquireLocalWakeLock(appContext, "NexusGram:PushHeartbeat", 15_000L);
        final Runnable releaseAndFinish = () -> {
            releaseLocalWakeLock(localWakeLock);
            finishOnce.run();
        };
        if (ApplicationLoader.applicationHandler != null) {
            try {
                AndroidUtilities.runOnUIThread(() -> {
                    boolean holdForAsyncSync = false;
                    try {
                        holdForAsyncSync = runHeartbeatCheck(appContext);
                    } catch (Throwable e) {
                        FileLog.e(e);
                    } finally {
                        if (holdForAsyncSync && ApplicationLoader.applicationHandler != null) {
                            ApplicationLoader.applicationHandler.postDelayed(releaseAndFinish, HEARTBEAT_SETTLE_HOLD_MS);
                        } else {
                            releaseAndFinish.run();
                        }
                    }
                });
            } catch (Throwable e) {
                FileLog.e(e);
                releaseAndFinish.run();
            }
        } else {
            releaseAndFinish.run();
        }
    }

    private static boolean runHeartbeatCheck(Context appContext) {
        ApplicationLoader.postInitApplication();
        ensurePushConnections(false);
        int checked = 0;
        boolean inBackground = ApplicationLoader.mainInterfacePaused;
        boolean aggressive = NexusPushConfig.isAggressiveReconnectEnabled();
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            try {
                UserConfig userConfig = UserConfig.getInstance(account);
                if (userConfig == null || !userConfig.isClientActivated()) {
                    continue;
                }
                if (!NexusPushConfig.isAccountPushConnectionEnabled(account)) {
                    continue;
                }
                ConnectionsManager cm = ConnectionsManager.getInstance(account);
                if (cm == null) {
                    continue;
                }
                cm.checkPushConnection();
                checked++;
                if (aggressive && inBackground) {
                    cm.resumeNetworkMaybe();
                    final int acc = account;
                    if (Utilities.stageQueue != null) {
                        Utilities.stageQueue.postRunnable(() -> {
                            try {
                                MessagesController.getInstance(acc).getDifference();
                            } catch (Throwable e) {
                                FileLog.e(e);
                            }
                        });
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
        Log.i(LOG_TAG, "heartbeat accounts=" + checked + " bg=" + inBackground);
        if (inBackground && NexusPushConfig.isEffectiveForegroundPushEnabled()) {
            scheduleHeartbeat(appContext);
        }
        return checked > 0 && inBackground;
    }

    public static void handleWakeup(Context context, boolean lockedBoot) {
        handleWakeup(context, lockedBoot, null);
    }

    public static void handleWakeup(Context context, boolean lockedBoot, @Nullable Runnable onComplete) {
        final AtomicBoolean completed = new AtomicBoolean(false);
        Runnable finishOnce = () -> {
            if (onComplete != null && completed.compareAndSet(false, true)) {
                onComplete.run();
            }
        };
        if (context == null || WidgetEngineService.isEngineProcess()) {
            finishOnce.run();
            return;
        }
        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (lockedBoot || !isUserUnlocked(appContext)) {
            // Credential-encrypted storage is still locked; bail out cleanly and wait for
            // USER_UNLOCKED / BOOT_COMPLETED before touching CE SharedPreferences or subsystems.
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("NexusPushWatchdog.handleWakeup skipped: user storage locked");
            }
            finishOnce.run();
            return;
        }
        if (ApplicationLoader.applicationContext == null) {
            ApplicationLoader.applicationContext = appContext;
        }

        if (!isPushServiceAllowed()) {
            cancel(appContext);
            finishOnce.run();
            return;
        }

        schedule(appContext);

        if (ApplicationLoader.applicationHandler != null) {
            final PowerManager.WakeLock wakeupLock = acquireLocalWakeLock(appContext, "NexusGram:PushWakeup", 10_000L);
            try {
                AndroidUtilities.runOnUIThread(() -> {
                    try {
                        ApplicationLoader.postInitApplication();
                        ApplicationLoader.startPushService();
                        ensurePushConnections(NexusPushConfig.isAggressiveReconnectEnabled());
                    } catch (Throwable e) {
                        FileLog.e(e);
                    } finally {
                        releaseLocalWakeLock(wakeupLock);
                        finishOnce.run();
                    }
                });
            } catch (Throwable e) {
                FileLog.e(e);
                releaseLocalWakeLock(wakeupLock);
                finishOnce.run();
            }
        } else {
            finishOnce.run();
        }
    }

    public static boolean isPushServiceAllowed() {
        return NexusPushConfig.isPushServiceEnabled();
    }

    /**
     * Synchronizes MTProto push connection state for every activated account according to each
     * account's {@code pushConnection} preference and optionally nudges enabled accounts to reconnect.
     */
    public static void ensurePushConnections(boolean resumeNetwork) {
        Context appContext = ApplicationLoader.applicationContext;
        if (appContext == null || WidgetEngineService.isEngineProcess() || !isUserUnlocked(appContext)) {
            return;
        }
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            try {
                UserConfig userConfig = UserConfig.getInstance(account);
                if (userConfig == null || !userConfig.isClientActivated()) {
                    continue;
                }
                ConnectionsManager cm = ConnectionsManager.getInstance(account);
                if (cm == null) {
                    continue;
                }
                boolean pushConnectionEnabled = NexusPushConfig.isAccountPushConnectionEnabled(account);
                cm.setPushConnectionEnabled(pushConnectionEnabled);
                if (pushConnectionEnabled && resumeNetwork) {
                    cm.resumeNetworkMaybe();
                    cm.checkPushConnection();
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
    }

    /**
     * Idempotently schedules a persisted JobScheduler watchdog and a lightweight inexact AlarmManager tick.
     * Existing jobs/alarms matching the current interval within the expected window are preserved.
     */
    public static void schedule(@Nullable Context context) {
        if (context == null || WidgetEngineService.isEngineProcess() || !isUserUnlocked(context)) {
            return;
        }
        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        int intervalMinutes = NexusPushConfig.getWatchdogIntervalMinutes();
        long intervalMs = TimeUnit.MINUTES.toMillis(intervalMinutes);

        scheduleJob(appContext, Math.max(MIN_JOB_PERIOD_MS, intervalMs));
        scheduleAlarm(appContext, intervalMs);
    }

    /**
     * Schedules a single battery-friendly wake-up after the service is destroyed or swiped away.
     */
    public static void scheduleQuickRestart(@Nullable Context context, long delayMs) {
        if (context == null || WidgetEngineService.isEngineProcess() || !isUserUnlocked(context)) {
            return;
        }
        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        try {
            AlarmManager am = (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            PendingIntent pi = createWatchdogPendingIntent(appContext, ALARM_RESTART_REQUEST_CODE);
            long triggerAt = SystemClock.elapsedRealtime() + Math.max(3_000L, delayMs);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    public static void scheduleHeartbeat(@Nullable Context context) {
        if (context == null || WidgetEngineService.isEngineProcess() || !isUserUnlocked(context)) {
            return;
        }
        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!NexusPushConfig.isEffectiveForegroundPushEnabled() || NexusWebPushManager.isWebPushRegistered()) {
            cancelHeartbeat(appContext);
            return;
        }
        try {
            AlarmManager am = (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            PendingIntent pi = createPendingIntent(appContext, ACTION_PUSH_HEARTBEAT, ALARM_HEARTBEAT_REQUEST_CODE);
            long triggerAt = SystemClock.elapsedRealtime() + HEARTBEAT_INTERVAL_MS;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    public static void cancelHeartbeat(@Nullable Context context) {
        if (context == null) {
            return;
        }
        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        try {
            AlarmManager am = (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                PendingIntent heartbeatPi = findPendingIntent(appContext, ACTION_PUSH_HEARTBEAT, ALARM_HEARTBEAT_REQUEST_CODE);
                if (heartbeatPi != null) {
                    am.cancel(heartbeatPi);
                    heartbeatPi.cancel();
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    public static void cancel(@Nullable Context context) {
        synchronized (STATE_LOCK) {
            scheduledPeriodicAlarmTriggerAtMs = 0L;
            scheduledPeriodicAlarmIntervalMs = 0L;
        }
        if (context == null) {
            return;
        }
        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        cancelHeartbeat(appContext);
        try {
            JobScheduler scheduler = (JobScheduler) appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler != null) {
                scheduler.cancel(JOB_ID);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        try {
            AlarmManager am = (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                PendingIntent periodicPi = findWatchdogPendingIntent(appContext, ALARM_PERIODIC_REQUEST_CODE);
                if (periodicPi != null) {
                    am.cancel(periodicPi);
                    periodicPi.cancel();
                }
                PendingIntent restartPi = findWatchdogPendingIntent(appContext, ALARM_RESTART_REQUEST_CODE);
                if (restartPi != null) {
                    am.cancel(restartPi);
                    restartPi.cancel();
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    @VisibleForTesting
    static boolean shouldKeepExistingAlarm(
            boolean pendingIntentExists,
            long scheduledTriggerAtMs,
            long scheduledIntervalMs,
            long requestedIntervalMs,
            long nowElapsedMs
    ) {
        if (!pendingIntentExists) {
            return false;
        }
        if (scheduledIntervalMs != requestedIntervalMs) {
            return false;
        }
        if (scheduledTriggerAtMs <= nowElapsedMs) {
            return false;
        }
        return scheduledTriggerAtMs <= nowElapsedMs + requestedIntervalMs;
    }

    @VisibleForTesting
    static void resetStateForTests() {
        synchronized (STATE_LOCK) {
            lastReceiveElapsedMs = 0L;
            scheduledPeriodicAlarmTriggerAtMs = 0L;
            scheduledPeriodicAlarmIntervalMs = 0L;
        }
    }

    @Nullable
    private static JobInfo getPendingJobCompat(JobScheduler scheduler, int jobId) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return scheduler.getPendingJob(jobId);
        }
        List<JobInfo> jobs = scheduler.getAllPendingJobs();
        if (jobs != null) {
            for (JobInfo info : jobs) {
                if (info != null && info.getId() == jobId) {
                    return info;
                }
            }
        }
        return null;
    }

    private static void scheduleJob(Context context, long periodMs) {
        try {
            JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) {
                return;
            }
            ComponentName component = new ComponentName(context, WatchdogJobService.class);
            JobInfo existing = getPendingJobCompat(scheduler, JOB_ID);
            if (existing != null
                    && existing.isPeriodic()
                    && existing.getIntervalMillis() == periodMs
                    && component.equals(existing.getService())) {
                return;
            }
            JobInfo.Builder builder = new JobInfo.Builder(JOB_ID, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                long flexMs = Math.max(TimeUnit.MINUTES.toMillis(5), periodMs / 3);
                builder.setPeriodic(periodMs, flexMs);
            } else {
                builder.setPeriodic(periodMs);
            }
            scheduler.schedule(builder.build());
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static void scheduleAlarm(Context context, long intervalMs) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
            boolean pendingExists = findWatchdogPendingIntent(context, ALARM_PERIODIC_REQUEST_CODE) != null;
            synchronized (STATE_LOCK) {
                if (shouldKeepExistingAlarm(
                        pendingExists,
                        scheduledPeriodicAlarmTriggerAtMs,
                        scheduledPeriodicAlarmIntervalMs,
                        intervalMs,
                        now)) {
                    return;
                }
                PendingIntent pi = createWatchdogPendingIntent(context, ALARM_PERIODIC_REQUEST_CODE);
                long triggerAt = now + intervalMs;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
                } else {
                    am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, intervalMs, pi);
                }
                scheduledPeriodicAlarmTriggerAtMs = triggerAt;
                scheduledPeriodicAlarmIntervalMs = intervalMs;
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    @Nullable
    private static PendingIntent findWatchdogPendingIntent(Context context, int requestCode) {
        return findPendingIntent(context, ACTION_WATCHDOG_TICK, requestCode);
    }

    private static PendingIntent createWatchdogPendingIntent(Context context, int requestCode) {
        return createPendingIntent(context, ACTION_WATCHDOG_TICK, requestCode);
    }

    @Nullable
    private static PendingIntent findPendingIntent(Context context, String action, int requestCode) {
        Intent intent = new Intent(context, InternalReceiver.class);
        intent.setAction(action);
        int flags = PendingIntent.FLAG_NO_CREATE;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags);
    }

    private static PendingIntent createPendingIntent(Context context, String action, int requestCode) {
        Intent intent = new Intent(context, InternalReceiver.class);
        intent.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags);
    }

    public static final class WatchdogJobService extends JobService {
        @Override
        public boolean onStartJob(JobParameters params) {
            if (WidgetEngineService.isEngineProcess()) {
                return false;
            }
            final Context appContext = getApplicationContext();
            final AtomicBoolean finished = new AtomicBoolean(false);
            Runnable finishJob = () -> {
                if (finished.compareAndSet(false, true)) {
                    try {
                        jobFinished(params, false);
                    } catch (Throwable ignored) {
                    }
                }
            };
            Runnable work = () -> {
                try {
                    handleWakeup(appContext, false, finishJob);
                } catch (Throwable e) {
                    FileLog.e(e);
                    finishJob.run();
                }
            };
            if (Utilities.globalQueue != null) {
                Utilities.globalQueue.postRunnable(work);
                return true;
            }
            work.run();
            return !finished.get();
        }

        @Override
        public boolean onStopJob(JobParameters params) {
            return false;
        }

        @Override
        public void onNetworkChanged(JobParameters params) {
            if (WidgetEngineService.isEngineProcess()) {
                return;
            }
            if (NexusPushConfig.isAggressiveReconnectEnabled()) {
                ensurePushConnections(true);
            }
        }
    }
}
