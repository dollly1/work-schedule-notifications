package com.workschedule.notifications;

interface INotificationControl {
    void destroy() = 16777114;
    String setEnabled(String packageName, boolean enabled, int userId) = 0;
}
