package com.workschedule.notifications;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** A small horizon that follows the phase of the selected date. */
@android.annotation.SuppressLint("ViewConstructor") // Created in code with a required shift.
final class ShiftLandscape extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.LinearGradient fade = new android.graphics.LinearGradient(0, 0, 40, 0,
        0xff252b46, 0x00252b46, android.graphics.Shader.TileMode.CLAMP);
    private final Path ridge = new Path();
    private final boolean night;

    ShiftLandscape(Context context, ShiftPlan.Shift shift) {
        super(context);
        night = shift == ShiftPlan.Shift.NIGHT || shift == ShiftPlan.Shift.RECOVERY;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(width, resolveSize(Math.round(width * 100f / 120f), heightSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.save();
        float scale = Math.min(getWidth() / 120f, getHeight() / 100f);
        canvas.translate((getWidth() - 120f * scale) / 2f, (getHeight() - 100f * scale) / 2f);
        canvas.scale(scale, scale);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(0.7f);
        paint.setColor(0xff535870);
        canvas.drawCircle(72, 43, 36, paint);
        canvas.drawCircle(72, 43, 48, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(night ? 0xffc7c9fe : 0xffffc979);
        canvas.drawCircle(72, 43, 22, paint);
        if (night) {
            paint.setColor(0xff252b46);
            canvas.drawCircle(81, 34, 20, paint);
            paint.setColor(0xfff3e7d4);
            canvas.drawCircle(38, 22, 1.4f, paint);
            canvas.drawCircle(99, 14, 1.2f, paint);
        }
        hill(canvas, 0xff525879, 67, 45, 93);
        hill(canvas, 0xff737a9c, 89, 49, 73);
        hill(canvas, 0xff323953, 88, 98, 68);
        paint.setShader(fade);
        canvas.drawRect(0, 0, 120, 100, paint);
        paint.setShader(null);
        canvas.restore();
    }

    private void hill(Canvas canvas, int color, float left, float middle, float right) {
        ridge.reset();
        ridge.moveTo(0, left);
        ridge.cubicTo(32, left - 12, 72, middle - 15, 120, right);
        ridge.lineTo(120, 101);
        ridge.lineTo(0, 101);
        ridge.close();
        paint.setColor(color);
        canvas.drawPath(ridge, paint);
    }
}
