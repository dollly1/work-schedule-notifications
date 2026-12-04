package com.workschedule.notifications;

import android.app.Application;
import rikka.shizuku.Shizuku;

public final class ScheduleApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        Shizuku.addBinderReceivedListenerSticky(() -> {
            var prefs = Automation.prefs(this);
            if (prefs.getBoolean("active", false) || prefs.getBoolean("restore", false)) {
                Automation.reconcile(this, null);
            }
        });
    }
}
