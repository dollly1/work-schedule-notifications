package com.workschedule.notifications;

import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class AppearanceTest {
    @Test @Config(qualifiers = "w360dp-h800dp-night")
    public void followsSystemUntilAnOverrideIsSelected() {
        checkTheme(Configuration.UI_MODE_NIGHT_YES, 0xff151721);
        var prefs = Automation.prefs(RuntimeEnvironment.getApplication());
        prefs.edit().putInt("appearance", 1).commit();
        checkTheme(Configuration.UI_MODE_NIGHT_NO, 0xfff7f6f2);
        prefs.edit().putInt("appearance", 0).commit();
        checkTheme(Configuration.UI_MODE_NIGHT_YES, 0xff151721);
    }

    @Test @Config(qualifiers = "w800dp-h360dp-notnight")
    public void darkOverrideWorksOnALightSystem() {
        Automation.prefs(RuntimeEnvironment.getApplication()).edit().putInt("appearance", 2).commit();
        checkTheme(Configuration.UI_MODE_NIGHT_YES, 0xff151721);
    }

    private void checkTheme(int nightMode, int pageColor) {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            assertEquals(nightMode, activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK);
            assertEquals(pageColor, activity.getColor(R.color.page));
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void landscapeKeepsSameSunRadiusOnBothAxes() {
        for (int[] size : new int[][]{{90, 160}, {240, 100}, {144, 120}}) {
            ShiftLandscape art = new ShiftLandscape(RuntimeEnvironment.getApplication(), ShiftPlan.Shift.DAY);
            int w = size[0], h = size[1];
            art.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            art.layout(0, 0, w, h);
            Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            art.draw(new Canvas(bitmap));
            float scale = Math.min(w / 120f, h / 100f);
            int cx = Math.round((w - 120 * scale) / 2 + 72 * scale);
            int cy = Math.round((h - 100 * scale) / 2 + 43 * scale);
            int top = cy, right = cx;
            while (top > 0 && isSun(bitmap.getPixel(cx, top - 1))) top--;
            while (right + 1 < w && isSun(bitmap.getPixel(right + 1, cy))) right++;
            assertEquals(22 * scale, cy - top, 2.0);
            assertEquals(cy - top, right - cx, 2.0);
        }
    }

    private boolean isSun(int pixel) {
        return Color.red(pixel) > 230 && Color.green(pixel) > 165 && Color.blue(pixel) < 160;
    }
}
