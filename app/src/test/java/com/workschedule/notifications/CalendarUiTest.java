package com.workschedule.notifications;

import android.app.AlertDialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w393dp-h850dp")
public class CalendarUiTest {
    @Test public void applyShiftThenOpenConnectionSettings() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        View root = activity.getWindow().getDecorView();
        named(root, "Выбрать смену").performClick();
        AlertDialog picker = ShadowAlertDialog.getLatestAlertDialog();
        assertFalse(picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
        picker.getListView().performItemClick(null, 1, 1);
        assertNull(Automation.plan(activity));
        picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        android.os.Looper main = android.os.Looper.getMainLooper();
        org.robolectric.Shadows.shadowOf(main).idle();
        assertEquals(ShiftPlan.Shift.NIGHT, Automation.plan(activity).shift(java.time.LocalDate.now()));
        assertNotNull(named(root, "Ночная смена"));
        named(root, "Настроить уведомления").performClick();
        assertNotNull(named(root, "Подключить Shizuku"));
        assertNotNull(named(root, "Часы смен"));
        named(root, "Календарь").performClick();
        assertNotNull(named(root, "Ночная смена"));
    }

    @Test public void pickerSavesMultipleAppsAndCancelKeepsSelection() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        var pm = org.robolectric.Shadows.shadowOf(activity.getPackageManager());
        for (String pkg : new String[]{"com.example.mail", "com.example.chat"}) {
            var info = new android.content.pm.PackageInfo();
            info.packageName = pkg;
            info.applicationInfo = new android.content.pm.ApplicationInfo();
            info.applicationInfo.packageName = pkg;
            info.applicationInfo.nonLocalizedLabel = pkg.endsWith("mail") ? "Mail" : "Chat";
            info.requestedPermissions = new String[]{android.Manifest.permission.POST_NOTIFICATIONS};
            pm.installPackage(info);
            var app = new android.content.pm.ResolveInfo();
            app.activityInfo = new android.content.pm.ActivityInfo();
            app.activityInfo.packageName = pkg;
            app.activityInfo.applicationInfo = info.applicationInfo;
            app.activityInfo.name = pkg + ".Main";
            pm.addResolveInfoForIntent(new android.content.Intent(android.content.Intent.ACTION_MAIN)
                .addCategory(android.content.Intent.CATEGORY_LAUNCHER), app);
        }
        View root = activity.getWindow().getDecorView();
        named(root, "Настроить уведомления").performClick();
        named(root, "Выбрать приложения").performClick();
        AlertDialog picker = ShadowAlertDialog.getLatestAlertDialog();
        var list = picker.getListView();
        assertEquals(2, list.getCount());
        list.performItemClick(null, 0, 0);
        list.performItemClick(null, 1, 1);
        picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        var prefs = Automation.prefs(activity);
        var both = java.util.Set.of("com.example.mail", "com.example.chat");
        assertEquals(both, ManagedApps.selected(prefs));
        named(root, "Выбрать приложения").performClick();
        picker = ShadowAlertDialog.getLatestAlertDialog();
        var reopened = picker.getListView();
        int width = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY);
        reopened.measure(width, height);
        reopened.layout(0, 0, 360, 240);
        assertTrue(picker.getListView().isItemChecked(0));
        picker.getListView().performItemClick(null, 0, 0);
        picker.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(both, ManagedApps.selected(prefs));
    }

    private View named(View view, String name) {
        if (view instanceof TextView text && name.contentEquals(text.getText())) return view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = named(group.getChildAt(i), name);
                if (found != null) return found;
            }
        }
        return null;
    }
}
