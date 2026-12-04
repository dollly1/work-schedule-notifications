package com.workschedule.notifications;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class ScheduleReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        switch (action) {
            case Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
                "com.workschedule.notifications.SWITCH" -> { }
            default -> { return; }
        }
        ScheduleService.syncLifetime(context);
        PendingResult result = goAsync();
        if ("com.workschedule.notifications.SWITCH".equals(action)) Automation.onDeadline(context, result::finish);
        else Automation.reconcile(context, result::finish);
    }
}
