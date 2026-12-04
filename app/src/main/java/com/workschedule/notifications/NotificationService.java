package com.workschedule.notifications;

import android.app.AlarmManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.locks.LockSupport;

public class NotificationService extends INotificationControl.Stub {
    private static final String PERMISSION = "android.permission.POST_NOTIFICATIONS";

    private final Context context;
    private final AlarmManager alarms;
    private ShiftPlan plan;
    private ZoneId zone = ZoneId.systemDefault();
    private Set<String> targets = Set.of();
    private int profile;
    private Thread worker;
    private long next;
    private long last;
    private String result = "";
    private boolean wake;
    private final AlarmManager.OnAlarmListener onAlarm = this::signal;

    public NotificationService() { this(null); }

    public NotificationService(Context context) {
        this.context = context;
        AlarmManager manager = null;
        if (context != null) {
            try {
                // Android checks that the alarm's package belongs to the calling UID.
                Context shell = context.createPackageContext("com.android.shell", 0);
                manager = shell.getSystemService(AlarmManager.class);
            } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
                // The independent wall-clock timer still runs on builds without this API.
            }
        }
        alarms = manager;
    }

    @Override public synchronized Bundle configure(String[] times, String[] packages, int userId) {
        Set<String> selected = Set.of(packages);
        if (userId < 0 || !selected.stream().allMatch(NotificationService::validPackage))
            throw new IllegalArgumentException("Некорректный список приложений");
        ShiftPlan schedule = selected.isEmpty() ? null : new ShiftPlan(LocalDate.parse(times[0]),
            LocalTime.parse(times[1]), LocalTime.parse(times[2]),
            LocalTime.parse(times[3]), LocalTime.parse(times[4]));
        ZoneId localZone = selected.isEmpty() ? zone : ZoneId.of(times[5]);
        ZonedDateTime now = ZonedDateTime.now(localZone);
        if (!Objects.equals(schedule, plan) || !selected.equals(targets) || profile != userId
            || !zone.equals(localZone)) {
            zone = localZone;
            plan = schedule;
            targets = selected;
            profile = userId;
            last = 0;
            result = "";
            arm(plan == null ? 0 : nextBoundary(now));
        } else if (plan != null && next > now.toInstant().toEpochMilli()) {
            // Moving the clock backwards can introduce an earlier shift boundary.
            long boundary = nextBoundary(now);
            if (boundary < next) arm(boundary);
        }
        if (plan != null && worker == null) {
            worker = new Thread(this::waitForShift, "ShiftDeadline");
            worker.start();
        }
        signal();
        Bundle state = new Bundle();
        state.putLong("last", last);
        state.putString("result", result);
        state.putBoolean("wake", wake);
        return state;
    }

    private long nextBoundary(ZonedDateTime now) {
        java.time.Instant instant = plan.nextChange(now).toInstant();
        long millis = instant.toEpochMilli();
        return instant.getNano() % 1_000_000 == 0 ? millis : millis + 1;
    }

    private synchronized void signal() {
        LockSupport.unpark(worker);
    }

    private void arm(long deadline) {
        next = deadline;
        if (alarms == null) return;
        try {
            if (wake) alarms.cancel(onAlarm);
            wake = false;
            if (next != 0) {
                alarms.setExact(AlarmManager.RTC_WAKEUP, next, "Work shift", onAlarm,
                    new Handler(Looper.getMainLooper()));
                wake = true;
            }
        } catch (RuntimeException unavailable) {
            wake = false;
            android.util.Log.w("ShiftSchedule", "Shizuku wake alarm unavailable", unavailable);
        }
    }

    private void waitForShift() {
        while (true) {
            long deadline;
            synchronized (this) {
                if (plan == null) {
                    worker = null;
                    return;
                }
                runIfDue();
                deadline = next;
            }
            if (deadline != 0) LockSupport.parkUntil(deadline);
        }
    }

    private void runIfDue() {
        ZonedDateTime now = ZonedDateTime.now(zone);
        if (plan == null || next > now.toInstant().toEpochMilli()) return;
        boolean stopped;
        try {
            stopped = calendarStopped();
        } catch (RuntimeException error) {
            last = now.toInstant().toEpochMilli();
            result = "Не удалось проверить состояние календаря: " + error;
            arm(last + 300_000);
            return;
        }
        if (stopped) {
            plan = null;
            targets = Set.of();
            arm(0);
            return;
        }
        boolean working = plan.workingAt(now);
        var failed = new ArrayList<String>();
        for (String pkg : targets) {
            if (!changePermission(pkg, working, profile).isEmpty()) failed.add(pkg);
        }
        last = now.toInstant().toEpochMilli();
        result = failed.isEmpty() ? (working ? "Уведомления включены" : "Уведомления выключены")
            : "Ошибка переключения: " + String.join(", ", failed);
        long boundary = nextBoundary(now);
        arm(failed.isEmpty() ? boundary : Math.min(boundary, last + 300_000));
    }

    private boolean calendarStopped() {
        if (context == null) return false;
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(
                "com.workschedule.notifications", 0);
            return (info.flags & ApplicationInfo.FLAG_STOPPED) != 0;
        } catch (PackageManager.NameNotFoundException removed) {
            return true;
        }
    }

    private static boolean validPackage(String name) {
        return name != null && name.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+");
    }

    @Override public void destroy() {
        Process.killProcess(Process.myPid());
    }

    @Override public synchronized String setEnabled(String packageName, boolean enabled, int userId) {
        // The app may have calculated the requested state just before a boundary.
        if (plan != null && profile == userId && targets.contains(packageName)) {
            enabled = plan.workingAt(ZonedDateTime.now(zone));
        }
        return changePermission(packageName, enabled, userId);
    }

    String changePermission(String packageName, boolean enabled, int userId) {
        if (userId < 0) return "Некорректный профиль Android";
        if (!validPackage(packageName)) return "Недопустимое имя приложения";
        if (context != null) {
            try {
                PackageManager pm = context.getPackageManager();
                if (pm.getPackageUid(packageName, 0) / 100000 == userId
                    && (pm.checkPermission(PERMISSION, packageName) == PackageManager.PERMISSION_GRANTED) == enabled) {
                    return "";
                }
            } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
                // A service context may have limited visibility. pm addresses the explicit profile.
            }
        }
        try {
            java.lang.Process command = new ProcessBuilder("/system/bin/pm",
                enabled ? "grant" : "revoke", "--user", Integer.toString(userId),
                packageName, PERMISSION).redirectErrorStream(true).start();
            String output = new String(command.getInputStream().readAllBytes(),
                StandardCharsets.UTF_8).trim();
            if (command.waitFor() == 0) return "";
            return output.isBlank() ? "Android отклонил изменение разрешения" : output;
        } catch (IOException error) {
            return error.toString();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return "Переключение прервано";
        }
    }
}
