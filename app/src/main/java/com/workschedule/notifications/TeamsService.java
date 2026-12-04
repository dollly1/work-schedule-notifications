package com.workschedule.notifications;

import android.os.Process;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class TeamsService extends ITeamsControl.Stub {
    static final String TEAMS_PACKAGE = "com.microsoft.teams";
    private static final String PERMISSION = "android.permission.POST_NOTIFICATIONS";

    public TeamsService() {}

    @Override public void destroy() {
        Process.killProcess(Process.myPid());
    }

    @Override public String setEnabled(boolean enabled, int userId) {
        if (userId < 0) return "Некорректный профиль Android";
        try {
            java.lang.Process command = new ProcessBuilder("/system/bin/pm",
                enabled ? "grant" : "revoke", "--user", Integer.toString(userId),
                TEAMS_PACKAGE, PERMISSION).redirectErrorStream(true).start();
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
