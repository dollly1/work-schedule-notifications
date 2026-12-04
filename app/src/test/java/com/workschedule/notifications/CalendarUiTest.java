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
        named(root, "Настройки").performClick();
        assertNotNull(named(root, "Подключить Shizuku"));
        assertNotNull(named(root, "Часы смен"));
        named(root, "Календарь").performClick();
        assertNotNull(named(root, "Ночная смена"));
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
