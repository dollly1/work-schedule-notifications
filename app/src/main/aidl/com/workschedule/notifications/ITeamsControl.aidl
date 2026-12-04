package com.workschedule.notifications;

interface ITeamsControl {
    void destroy() = 16777114;
    String setEnabled(boolean enabled, int userId) = 0;
}
