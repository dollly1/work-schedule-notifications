package com.workschedule.notifications;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

import rikka.shizuku.Shizuku;

final class Automation {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Shizuku.UserServiceArgs SERVICE = new Shizuku.UserServiceArgs(
        new ComponentName("com.workschedule.notifications", TeamsService.class.getName()))
        .daemon(false).processNameSuffix("teams").version(1);
    private static final List<Runnable> CALLBACKS = new ArrayList<>();
    private static boolean running;
    private static boolean rerun;

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("schedule", Context.MODE_PRIVATE);
    }

    static ShiftPlan plan(Context context) {
        SharedPreferences p = prefs(context);
        String anchor = p.getString("anchor", null);
        if (anchor == null) return null;
        return new ShiftPlan(LocalDate.parse(anchor),
            LocalTime.parse(p.getString("dayStart", "08:00")),
            LocalTime.parse(p.getString("dayEnd", "20:00")),
            LocalTime.parse(p.getString("nightStart", "20:00")),
            LocalTime.parse(p.getString("nightEnd", "08:00")));
    }

    static void save(Context context, ShiftPlan plan) {
        prefs(context).edit().putString("anchor", plan.anchor().toString())
            .putString("dayStart", plan.dayStart().toString())
            .putString("dayEnd", plan.dayEnd().toString())
            .putString("nightStart", plan.nightStart().toString())
            .putString("nightEnd", plan.nightEnd().toString()).apply();
    }

    static boolean hasShizuku() {
        try {
            return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException error) {
            return false;
        }
    }

    static boolean exact(Context context) {
        return context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    static void reconcile(Context context, Runnable done) {
        Context app = context.getApplicationContext();
        if (done != null) CALLBACKS.add(done);
        if (running) {
            rerun = true;
            return;
        }
        run(app);
    }

    private static void run(Context context) {
        running = true;
        SharedPreferences prefs = prefs(context);
        ShiftPlan plan = plan(context);
        boolean active = prefs.getBoolean("active", false) && plan != null;
        boolean restore = prefs.getBoolean("restore", false);
        if (!active && !restore) {
            finish(context, "Автоматизация выключена", null);
            return;
        }

        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime next = active ? plan.nextChange(now) : null;
        boolean enabled = active ? plan.workingAt(now) : prefs.getBoolean("initialEnabled", true);
        ZonedDateTime retry = now.plusMinutes(15);
        if (next != null && next.isBefore(retry)) retry = next;

        try {
            context.getPackageManager().getApplicationInfo(TeamsService.TEAMS_PACKAGE, 0);
        } catch (PackageManager.NameNotFoundException error) {
            finish(context, "Teams не найден в этом профиле Android", next);
            return;
        }
        if (!hasShizuku()) {
            finish(context, "Запусти Shizuku и предоставь доступ. Расписание ждёт подключения.", next);
            return;
        }

        boolean currentlyEnabled = context.getPackageManager().checkPermission(
            "android.permission.POST_NOTIFICATIONS", TeamsService.TEAMS_PACKAGE)
            == PackageManager.PERMISSION_GRANTED;

        if (active && !restore) {
            prefs.edit().putBoolean("initialEnabled", currentlyEnabled).putBoolean("restore", true).apply();
        }
        if (currentlyEnabled == enabled) {
            complete(context, active, enabled, next);
            return;
        }

        final ZonedDateTime retryAt = retry;
        int userId = android.os.Process.myUid() / 100000;
        class Connection implements ServiceConnection {
            private boolean completed;
            private final Runnable timeout = () -> end("Shizuku не ответил вовремя");

            void start() {
                MAIN.postDelayed(timeout, 7000);
                try {
                    Shizuku.bindUserService(SERVICE, this);
                } catch (RuntimeException error) {
                    end(error.toString());
                }
            }

            void end(String error) {
                if (completed) return;
                completed = true;
                MAIN.removeCallbacks(timeout);
                try {
                    Shizuku.unbindUserService(SERVICE, this, true);
                } catch (RuntimeException ignored) {
                    // The binder may already have disconnected.
                }
                if (error.isEmpty()) complete(context, active, enabled, next);
                else finish(context, "Не удалось переключить Teams. " + error, retryAt);
            }

            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                if (completed) return;
                WORKER.execute(() -> {
                    String result;
                    try {
                        result = ITeamsControl.Stub.asInterface(binder).setEnabled(enabled, userId);
                    } catch (Exception error) {
                        result = error.toString();
                    }
                    String response = result;
                    MAIN.post(() -> end(response));
                });
            }

            @Override public void onServiceDisconnected(ComponentName name) {
                end("Соединение с Shizuku прервано");
            }
        }
        new Connection().start();
    }

    private static void complete(Context context, boolean active, boolean enabled, ZonedDateTime next) {
        if (!active) prefs(context).edit().remove("restore").remove("initialEnabled").apply();
        String status = active
            ? (enabled ? "Уведомления Teams включены" : "Уведомления Teams выключены")
            : "Автоматизация выключена";
        finish(context, status, next);
    }

    private static void finish(Context context, String status, ZonedDateTime next) {
        PendingIntent alarm = PendingIntent.getBroadcast(context, 0,
            new Intent(context, ScheduleReceiver.class).setAction("com.workschedule.notifications.SWITCH"),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        if (next == null) manager.cancel(alarm);
        else {
            long time = Math.max(System.currentTimeMillis() + 1000, next.toInstant().toEpochMilli());
            try {
                if (!exact(context)) throw new SecurityException();
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, alarm);
            } catch (SecurityException error) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, alarm);
            }
        }
        prefs(context).edit().putString("status", status)
            .putLong("next", next == null ? 0 : next.toInstant().toEpochMilli()).apply();
        running = false;
        if (rerun) {
            rerun = false;
            run(context);
            return;
        }
        List<Runnable> callbacks = List.copyOf(CALLBACKS);
        CALLBACKS.clear();
        callbacks.forEach(Runnable::run);
    }
}
