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
        new ComponentName("com.workschedule.notifications", NotificationService.class.getName()))
        .daemon(true).processNameSuffix("notifications").version(3);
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

    static void onDeadline(Context context, Runnable done) {
        var prefs = prefs(context);
        prefs.edit().putLong("lastDeadline", System.currentTimeMillis()).remove("lastDeadlineResult").apply();
        reconcile(context, () -> {
            prefs.edit().putString("lastDeadlineResult", prefs.getString("status", "")).apply();
            if (done != null) done.run();
        });
    }

    private static void run(Context context) {
        running = true;
        SharedPreferences prefs = prefs(context);
        ShiftPlan plan = plan(context);
        boolean active = prefs.getBoolean("active", false) && plan != null;
        var selected = active ? ManagedApps.selected(prefs) : java.util.Set.<String>of();
        var originals = ManagedApps.originals(prefs);
        var packages = new java.util.TreeSet<>(originals.keySet());
        packages.addAll(selected);
        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime next = active ? plan.nextChange(now) : null;
        boolean working = active && plan.workingAt(now);
        String success = active ? (working ? "Уведомления включены" : "Уведомления выключены")
            : "Автоматизация выключена";
        if (packages.isEmpty() && !prefs.getBoolean("remoteSchedule", false)) {
            prefs.edit().remove("binderMisses").apply();
            finish(context, success, next);
            return;
        }
        if (!hasShizuku()) {
            // Shizuku may deliver its binder after the alarm cold-starts our process.
            int misses = Math.min(7, prefs.getInt("binderMisses", 0));
            long minutes = Math.min(120, 1L << misses);
            ZonedDateTime retry = now.plusMinutes(minutes);
            prefs.edit().putInt("binderMisses", Math.min(7, misses + 1)).apply();
            finish(context, "Ожидаем подключения Shizuku", next == null || retry.isBefore(next) ? retry : next);
            return;
        }
        if (prefs.contains("binderMisses")) prefs.edit().remove("binderMisses").apply();
        var changes = new java.util.LinkedHashMap<String, Boolean>();
        var targets = new ArrayList<String>();
        int missing = 0;
        var pm = context.getPackageManager();
        for (String pkg : packages) {
            try {
                pm.getApplicationInfo(pkg, 0);
            } catch (PackageManager.NameNotFoundException error) {
                ManagedApps.forget(prefs, pkg);
                if (selected.contains(pkg)) missing++;
                continue;
            }
            boolean current = pm.checkPermission(android.Manifest.permission.POST_NOTIFICATIONS, pkg)
                == PackageManager.PERMISSION_GRANTED;
            boolean manage = selected.contains(pkg);
            boolean desired = manage ? working : originals.get(pkg);
            if (manage && !ManagedApps.remember(prefs, pkg, current)) {
                finish(context, "Не удалось сохранить исходные разрешения", now.plusMinutes(5));
                return;
            }
            if (manage) targets.add(pkg);
            if (current != desired || (!manage && prefs.getBoolean("remoteSchedule", false))) {
                changes.put(pkg, desired);
            } else if (!manage) ManagedApps.forget(prefs, pkg);
        }
        String report = missing == 0 ? success : "Недоступно выбранных приложений: " + missing;
        boolean keepService = !targets.isEmpty();
        if (keepService && !prefs.getBoolean("remoteSchedule", false)
            && !prefs.edit().putBoolean("remoteSchedule", true).commit()) {
            finish(context, "Не удалось сохранить состояние расписания", now.plusMinutes(5));
            return;
        }
        String[] times = keepService ? new String[]{plan.anchor().toString(), plan.dayStart().toString(),
            plan.dayEnd().toString(), plan.nightStart().toString(), plan.nightEnd().toString(),
            now.getZone().getId()} : new String[0];
        ZonedDateTime retry = now.plusMinutes(5);
        if (next != null && next.isBefore(retry)) retry = next;
        final ZonedDateTime retryAt = retry;
        int userId = android.os.Process.myUid() / 100000;
        class Connection implements ServiceConnection {
            private volatile boolean completed;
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
                    Shizuku.unbindUserService(SERVICE, this, !keepService);
                    if (!keepService) prefs.edit().remove("remoteSchedule").remove("remoteArmed").apply();
                } catch (RuntimeException ignored) {
                    // The binder may already have disconnected.
                }
                if (!error.isEmpty()) prefs.edit().remove("remoteArmed").apply();
                if (error.isEmpty()) finish(context, report, next);
                else finish(context, "Не удалось изменить уведомления. " + error, retryAt);
            }

            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                if (completed) return;
                WORKER.execute(() -> {
                    var control = INotificationControl.Stub.asInterface(binder);
                    var failed = new ArrayList<String>();
                    var restored = new ArrayList<String>();
                    android.os.Bundle remote;
                    try {
                        remote = control.configure(times, targets.toArray(new String[0]), userId);
                    } catch (android.os.RemoteException | RuntimeException error) {
                        MAIN.post(() -> end("Передача графика в Shizuku: " + error));
                        return;
                    }
                    for (var entry : changes.entrySet()) {
                        if (completed) return;
                        String pkg = entry.getKey();
                        try {
                            String error = control.setEnabled(pkg, entry.getValue(), userId);
                            if (!error.isEmpty()) failed.add(pkg);
                            else if (!selected.contains(pkg)) restored.add(pkg);
                        } catch (android.os.RemoteException error) {
                            failed.add(pkg);
                            break;
                        } catch (RuntimeException error) {
                            failed.add(pkg);
                        }
                    }
                    String response = String.join(", ", failed);
                    MAIN.post(() -> {
                        if (completed) return;
                        if (keepService) {
                            var edit = prefs.edit().putBoolean("remoteArmed", true)
                                .putBoolean("remoteWakeAlarm", remote.getBoolean("wake"));
                            if (remote.getLong("last") > 0) {
                                edit.putLong("remoteLast", remote.getLong("last"))
                                    .putString("remoteResult", remote.getString("result", ""));
                            } else {
                                edit.remove("remoteLast").remove("remoteResult");
                            }
                            edit.apply();
                        }
                        restored.forEach(pkg -> ManagedApps.forget(prefs, pkg));
                        end(response);
                    });
                });
            }

            @Override public void onServiceDisconnected(ComponentName name) {
                end("Соединение с Shizuku прервано");
            }
        }
        new Connection().start();
    }

    private static void finish(Context context, String status, ZonedDateTime next) {
        PendingIntent alarm = PendingIntent.getBroadcast(context, 0,
            new Intent(context, ScheduleReceiver.class).setAction("com.workschedule.notifications.SWITCH")
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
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
