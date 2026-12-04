package com.workschedule.notifications;

import android.os.Process;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class NotificationService extends INotificationControl.Stub {
    private static final String PERMISSION = "android.permission.POST_NOTIFICATIONS";

    public NotificationService() {}

    @Override public void destroy() {
        Process.killProcess(Process.myPid());
    }

    @Override public String setEnabled(String packageName, boolean enabled, int userId) {
        if (userId < 0) return "Некорректный профиль Android";
        if (packageName == null || !packageName.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")) return "Недопустимое имя приложения";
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
