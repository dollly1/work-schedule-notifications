package com.workschedule.notifications;

import android.os.Bundle;

interface INotificationControl {
    void destroy() = 16777114;
    String setEnabled(String packageName, boolean enabled, int userId) = 0;
    Bundle configure(in String[] shiftTimes, in String[] packages, int userId) = 1;
}
