package com.dabba.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.format.DateFormat;
import android.view.View;

import java.util.Calendar;

/** 5x7 dot-matrix clock (Paper theme). Redraws once a minute only. */
final class DotClock extends View {
    private static final String[] GLYPHS = {
            "01110100011001110101110011000101110", "00100011000010000100001000010001110",
            "01110100010000100010001000100011111", "11111000100010000010000011000101110",
            "00010001100101010010111110001000010", "11111100001111000001000011000101110",
            "00110010001000011110100011000101110", "11111000010001000100010000100001000",
            "01110100011000101110100011000101110", "01110100011000101111000010001001100"};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dot, step;
    private String text = "";
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            update();
            Calendar c = Calendar.getInstance();
            long ms = (60 - c.get(Calendar.SECOND)) * 1000L - c.get(Calendar.MILLISECOND) + 50;
            postDelayed(this, ms);
        }
    };

    DotClock(Context c, float dotPx, int color) {
        super(c);
        dot = dotPx;
        step = dotPx * 4f / 3f;
        paint.setColor(color);
    }

    private void update() {
        String t = DateFormat.format(DateFormat.is24HourFormat(getContext()) ? "H:mm" : "h:mm", Calendar.getInstance()).toString();
        if (!t.equals(text)) {
            boolean resize = t.length() != text.length();
            text = t;
            if (resize) requestLayout();
            invalidate();
        }
    }

    private int columns() {
        int cols = 0;
        for (int i = 0; i < text.length(); i++) cols += (text.charAt(i) == ':' ? 1 : 5) + 2;
        return Math.max(0, cols - 2);
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(tick); tick.run(); }
    @Override protected void onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow(); }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        if (text.isEmpty()) update();
        setMeasuredDimension(Math.round(columns() * step), Math.round(7 * step));
    }

    @Override protected void onDraw(Canvas c) {
        float x = 0, r = dot / 2f;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == ':') {
                c.drawCircle(x + r, 2 * step + r, r, paint);
                c.drawCircle(x + r, 4 * step + r, r, paint);
                x += 3 * step;
                continue;
            }
            int d = ch - '0';
            if (d < 0 || d > 9) continue;
            String g = GLYPHS[d];
            for (int row = 0; row < 7; row++) for (int col = 0; col < 5; col++) {
                if (g.charAt(row * 5 + col) == '1') c.drawCircle(x + col * step + r, row * step + r, r, paint);
            }
            x += 7 * step;
        }
    }
}
