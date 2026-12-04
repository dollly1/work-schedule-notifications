package com.workschedule.notifications;

import android.app.Service;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class BackgroundScheduleTest {
    private Context context;
    private SharedPreferences prefs;

    @Before public void activeSchedule() {
        context = RuntimeEnvironment.getApplication();
        prefs = Automation.prefs(context);
        Automation.save(context, new ShiftPlan(LocalDate.now().minusDays(3),
            LocalTime.of(8, 0), LocalTime.of(20, 0), LocalTime.of(20, 0), LocalTime.of(8, 0)));
        ManagedApps.select(prefs, Set.of("com.example.chat"));
        prefs.edit().putBoolean("active", true).apply();
    }

    @Test public void coldStartWithoutBinderSchedulesRetryBeforeNextShift() {
        Automation.onDeadline(context, null);
        assertTrue(prefs.getLong("lastDeadline", 0) > 0);
        long delay = prefs.getLong("next", 0) - System.currentTimeMillis();
        assertTrue(delay > 0 && delay <= Duration.ofMinutes(1).toMillis());
    }

    @Test public void stickyRestartWithoutActivityRearmsTimerAndStopClearsIt() {
        var controller = Robolectric.buildService(ScheduleService.class).create();
        var service = controller.get();
        assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1));
        assertTrue(ScheduleService.isRunning());
        prefs.edit().putLong("next", System.currentTimeMillis() + 2000).apply();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
        assertTrue(prefs.getLong("lastDeadline", 0) > 0);
        prefs.edit().putBoolean("active", false).apply();
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 2));
        controller.destroy();
        assertFalse(ScheduleService.isRunning());
        long last = prefs.getLong("lastDeadline", 0);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofHours(1));
        assertEquals(last, prefs.getLong("lastDeadline", 0));
    }
    @Test
    @Config(shadows = ConnectedShizuku.class, instrumentedPackages = "rikka.shizuku")
    public void backgroundDeadlineSendsPermissionChangeWithoutOpeningCalendar() throws Exception {
        String pkg = "com.example.chat";
        var installed = new android.content.pm.PackageInfo();
        installed.packageName = pkg;
        installed.applicationInfo = new android.content.pm.ApplicationInfo();
        installed.applicationInfo.packageName = pkg;
        installed.requestedPermissions = new String[]{android.Manifest.permission.POST_NOTIFICATIONS};
        installed.requestedPermissionsFlags = new int[]{0};
        Shadows.shadowOf(context.getPackageManager()).installPackage(installed);
        // Keep the entire test inside a working interval, including the midnight rollover.
        LocalTime time = LocalTime.now();
        boolean late = time.isAfter(LocalTime.of(22, 0));
        Automation.save(context, new ShiftPlan(LocalDate.now().minusDays(late ? 1 : 0),
            LocalTime.MIN, LocalTime.of(23, 0), LocalTime.of(20, 0), LocalTime.of(8, 0)));
        var done = new java.util.concurrent.CountDownLatch(1);
        Automation.onDeadline(context, done::countDown);
        assertTrue(prefs.getString("status", "binder pending"), ConnectedShizuku.called.await(3, java.util.concurrent.TimeUnit.SECONDS));
        long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
        while (done.getCount() != 0 && System.nanoTime() < until) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            done.await(5, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
        assertEquals(0, done.getCount());
        assertEquals(pkg, ConnectedShizuku.changed);
        assertTrue(ConnectedShizuku.enabled);
        assertEquals("Уведомления включены", prefs.getString("lastDeadlineResult", ""));
    }

    @org.robolectric.annotation.Implements(value = rikka.shizuku.Shizuku.class, isInAndroidSdk = false)
    public static class ConnectedShizuku {
        static final java.util.concurrent.CountDownLatch called = new java.util.concurrent.CountDownLatch(1);
        static volatile String changed;
        static volatile boolean enabled;

        @org.robolectric.annotation.Implementation
        public static boolean pingBinder() { return true; }

        @org.robolectric.annotation.Implementation
        public static int checkSelfPermission() { return android.content.pm.PackageManager.PERMISSION_GRANTED; }

        @org.robolectric.annotation.Implementation
        public static void bindUserService(rikka.shizuku.Shizuku.UserServiceArgs args,
                                           android.content.ServiceConnection connection) {
            connection.onServiceConnected(null, new INotificationControl.Stub() {
                public void destroy() {}
                public String setEnabled(String pkg, boolean value, int userId) {
                    changed = pkg;
                    enabled = value;
                    called.countDown();
                    return "";
                }
            });
        }

        @org.robolectric.annotation.Implementation
        public static void unbindUserService(rikka.shizuku.Shizuku.UserServiceArgs args,
                                             android.content.ServiceConnection connection, boolean remove) {}
    }

}
