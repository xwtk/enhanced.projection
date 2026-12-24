package com.nemesis.epp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** How something stands, as a dot in that level's colour; a ring for what is off. */
public class Dot extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int level = StatusPane.OFF;

    public Dot(Context c, AttributeSet a) {
        super(c, a);
        p.setStrokeWidth(2 * getResources().getDisplayMetrics().density);
    }

    void level(int l) {
        level = l;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        boolean off = level == StatusPane.OFF;
        p.setColor(getResources().getColor(StatusPane.color(level)));
        p.setStyle(off ? Paint.Style.STROKE : Paint.Style.FILL);
        c.drawCircle(getWidth() / 2f, getHeight() / 2f, getWidth() / 2f - (off ? p.getStrokeWidth() / 2 : 0), p);
    }
}
