package com.workschedule.notifications;

import android.app.Application;
import rikka.shizuku.Shizuku;

public final class ScheduleApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        ManagedApps.migrate(Automation.prefs(this));
        Shizuku.addBinderReceivedListenerSticky(() -> {
            var prefs = Automation.prefs(this);
            if (prefs.getBoolean("active", false) || !ManagedApps.originals(prefs).isEmpty()) {
                Automation.reconcile(this, null);
            }
        });
    }
}
