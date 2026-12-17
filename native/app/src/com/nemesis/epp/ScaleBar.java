package com.nemesis.epp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/** The center-split detent bar. Teal runs from the middle stop to the one chosen. */
public final class ScaleBar extends View {
    interface Listener {
        void onPick(int index);
    }

    private String[] labels = new String[0];
    private int index;
    private Listener listener;
    private final Bitmap bg, minus, plus, thumb, pointer;
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    public ScaleBar(Context c, AttributeSet a) {
        super(c, a);
        bg = BitmapFactory.decodeResource(getResources(), R.drawable.scale_bg);
        minus = BitmapFactory.decodeResource(getResources(), R.drawable.scale_minus);
        plus = BitmapFactory.decodeResource(getResources(), R.drawable.scale_plus);
        thumb = BitmapFactory.decodeResource(getResources(), R.drawable.scale_thumb);
        pointer = BitmapFactory.decodeResource(getResources(), R.drawable.scale_pointer);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(0xFFB6C1C8);
    }

    void setStops(String[] labels, int index) {
        this.labels = labels == null ? new String[0] : labels;
        this.index = labels == null || index < 0 || index >= labels.length ? 0 : index;
        invalidate();
    }

    int index() {
        return index;
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int h = Math.round(94 * getResources().getDisplayMetrics().density);
        setMeasuredDimension(resolveSize(getSuggestedMinimumWidth(), widthSpec), resolveSize(h, heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int n = labels.length;
        if (n == 0) return;
        float d = getResources().getDisplayMetrics().density;
        float pad = 27 * d, top = 36 * d, th = 10 * d;
        float left = pad, right = getWidth() - pad, w = Math.max(1, right - left);
        float stop = left + (index + 0.5f) / n * w;
        float mid = left + w / 2f;
        rect.set(left, top, right, top + th);
        canvas.drawBitmap(bg, null, rect, null);
        canvas.save();
        if (stop < mid) {
            canvas.clipRect(stop, top, mid, top + th);
            canvas.drawBitmap(minus, null, rect, null);
        } else if (stop > mid) {
            canvas.clipRect(mid, top, stop, top + th);
            canvas.drawBitmap(plus, null, rect, null);
        }
        canvas.restore();
        float pw = 20 * d, ph = 8 * d, knob = 54 * d;
        rect.set(stop - pw / 2, 4 * d, stop + pw / 2, 4 * d + ph);
        canvas.drawBitmap(pointer, null, rect, null);
        rect.set(stop - knob / 2, 14 * d, stop + knob / 2, 14 * d + knob);
        canvas.drawBitmap(thumb, null, rect, null);
        text.setTextSize(20 * d);
        float base = top + th + 22 * d;
        for (int i = 0; i < n; i++) {
            text.setColor(i == index ? 0xFFFFFFFF : 0xFFB6C1C8);
            canvas.drawText(labels[i], left + (i + 0.5f) / n * w, base, text);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (labels.length == 0) return false;
        if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
            float d = getResources().getDisplayMetrics().density;
            float pad = 27 * d, w = Math.max(1, getWidth() - 2 * pad);
            int i = Math.round((e.getX() - pad) / w * labels.length - 0.5f);
            if (i < 0) i = 0;
            if (i >= labels.length) i = labels.length - 1;
            if (i != index) {
                index = i;
                invalidate();
                if (listener != null) listener.onPick(i);
            }
            return true;
        }
        return e.getAction() == MotionEvent.ACTION_UP;
    }
}
