package com.workschedule.notifications;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** Keeps the scheduler eligible to run while the user-enabled schedule is active. */
public final class ScheduleService extends Service {
    private static final String CHANNEL = "shift_schedule";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private static ScheduleService instance;

    static boolean isRunning() {
        return instance != null;
    }

    static void syncLifetime(Context context) {
        Intent intent = new Intent(context, ScheduleService.class);
        if (!Automation.prefs(context).getBoolean("active", false)) {
            context.stopService(intent);
            return;
        }
        if (isRunning()) return;
        try {
            context.startForegroundService(intent);
        } catch (IllegalStateException | SecurityException denied) {
            // Android can restrict background starts. The system alarm still handles the shift.
            android.util.Log.w("ShiftSchedule", "Foreground start unavailable", denied);
        }
    }

    private final Runnable deadline = () -> {
        if (prefs.getBoolean("active", false)) {
            Automation.onDeadline(this, null);
        }
    };

    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (store, key) -> {
        if ("next".equals(key)) armDeadline();
        if ("active".equals(key) && !store.getBoolean("active", false)) stopSelf();
    };

    private void armDeadline() {
        handler.removeCallbacks(deadline);
        long next = prefs.getLong("next", 0);
        if (instance == this && next != 0 && prefs.getBoolean("active", false)) {
            handler.postDelayed(deadline, Math.max(1000L, next - System.currentTimeMillis()));
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        prefs = Automation.prefs(this);
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL, "Расписание смен", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        startForeground(1, new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_schedule)
            .setContentTitle("Расписание смен включено")
            .setContentText("Уведомления приложений переключаются по графику")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).build());
        instance = this;
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!prefs.getBoolean("active", false)) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        Automation.reconcile(this, this::armDeadline);
        return START_STICKY;
    }

    @Override public void onDestroy() {
        instance = null;
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
        handler.removeCallbacks(deadline);
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
