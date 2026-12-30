package com.wlzw.toolbox.uvc;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/**
 * RGB 直方图叠加层。
 */
public final class HistogramView extends View {

    private static final int BINS = 64;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    private int[] red;
    private int[] green;
    private int[] blue;

    public HistogramView(Context context) {
        this(context, null);
    }

    public HistogramView(Context context, AttributeSet attrs) {
        super(context, attrs);
        framePaint.setStyle(Paint.Style.STROKE);
        framePaint.setStrokeWidth(1f * getResources().getDisplayMetrics().density);
        framePaint.setColor(0x40FFFFFF);
    }

    public void setHistogram(int[] red, int[] green, int[] blue) {
        this.red = red;
        this.green = green;
        this.blue = blue;
        postInvalidateOnAnimation();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int width = getWidth();
        int height = getHeight();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xB0000000);
        canvas.drawRect(0, 0, width, height, paint);
        canvas.drawRect(0.5f, 0.5f, width - 0.5f, height - 0.5f, framePaint);

        if (red == null || green == null || blue == null) {
            return;
        }

        int max = 1;
        for (int i = 0; i < BINS; i++) {
            max = Math.max(max, Math.max(red[i], Math.max(green[i], blue[i])));
        }

        drawChannel(canvas, red, max, 0x66FF5555, width, height);
        drawChannel(canvas, green, max, 0x6655FF77, width, height);
        drawChannel(canvas, blue, max, 0x665599FF, width, height);
    }

    private void drawChannel(Canvas canvas, int[] bins, int max, int fillColor, int width, int height) {
        path.reset();
        path.moveTo(0f, height);
        float stepX = width / (float) (BINS - 1);
        for (int i = 0; i < BINS; i++) {
            float x = i * stepX;
            float y = height - (bins[i] / (float) max) * (height - 2f);
            path.lineTo(x, Math.max(1f, y));
        }
        path.lineTo(width, height);
        path.close();

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fillColor);
        canvas.drawPath(path, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f);
        paint.setColor(Color.argb(0xC0, Color.red(fillColor), Color.green(fillColor), Color.blue(fillColor)));
        canvas.drawPath(path, paint);
    }
}
