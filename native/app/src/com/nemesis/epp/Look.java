package com.nemesis.epp;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.shapes.OvalShape;

import java.nio.ByteBuffer;

/** NEMESIS Manager's surfaces (its Look.java, without what this app does not use), drawn instead of shipped as images: the
 *  colours come from the day or night resources, and nothing with an edge is stretched. */
final class Look {
    private static final int MENU_ROUND = 8;

    private Look() {
    }

    static Bevel button(Context c) {
        return new Bevel(c, R.color.btn_top, R.color.btn_bottom, R.color.btn_edge, 6);
    }

    /** Behind the X that closes: nothing, and a round light while it is pressed. */
    static Drawable close(Context c) {
        ShapeDrawable light = new ShapeDrawable(new OvalShape());
        light.getPaint().setColor(c.getResources().getColor(R.color.press));
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[] {android.R.attr.state_pressed}, light);
        d.addState(new int[0], new ColorDrawable(0));
        return d;
    }

    static Bevel menu(Context c) {
        return new Bevel(c, R.color.menu_top, R.color.menu_bottom, R.color.menu_edge, MENU_ROUND);
    }

    /** A raised surface: a top to bottom gradient, an edge, and a light line under the top edge. */
    static final class Bevel extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outer = new Path(), inner = new Path();
        private final RectF r = new RectF();
        private final int top, bottom, edge, light, press;
        private final float dp, radius, edgeW;
        private Shader fill;
        private boolean pressed;

        Bevel(Context c, int top, int bottom, int edge, float radiusDp) {
            Resources res = c.getResources();
            this.top = res.getColor(top);
            this.bottom = res.getColor(bottom);
            this.edge = res.getColor(edge);
            light = res.getColor(R.color.btn_light);
            press = res.getColor(R.color.press);
            dp = res.getDisplayMetrics().density;
            radius = radiusDp * dp;
            edgeW = dp;
        }

        @Override
        protected void onBoundsChange(Rect b) {
            shape(outer, b, 0);
            shape(inner, b, edgeW);
            fill = new LinearGradient(0, b.top, 0, b.bottom, top, bottom, Shader.TileMode.CLAMP);
        }

        private void shape(Path path, Rect b, float in) {
            r.set(b.left + in, b.top + in, b.right - in, b.bottom - in);
            float rad = Math.max(0, Math.min(radius, Math.min(b.width(), b.height()) / 2f) - in);
            path.reset();
            path.addRoundRect(r, rad, rad, Path.Direction.CW);
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            p.setShader(null);
            if ((edge >>> 24) != 0) {
                p.setColor(edge);
                c.drawPath(outer, p);
            }
            p.setColor(0xFF000000);
            p.setShader(fill);
            c.drawPath(inner, p);
            p.setShader(null);
            band(c, b.top, b.top + edgeW + dp, light);
            if (pressed) band(c, b.top, b.bottom, press);
        }

        /** Part of the button in one colour. Its corners stay smooth, which clipping to the shape would not give. */
        private void band(Canvas c, float from, float to, int color) {
            c.save();
            c.clipRect(getBounds().left, from, getBounds().right, to);
            p.setColor(color);
            c.drawPath(inner, p);
            c.restore();
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] state) {
            boolean now = has(state, android.R.attr.state_pressed);
            if (now == pressed) return false;
            pressed = now;
            invalidateSelf();
            return true;
        }

        @Override
        public void setAlpha(int a) {
            p.setAlpha(a);
        }

        @Override
        public void setColorFilter(ColorFilter f) {
            p.setColorFilter(f);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Behind a row or a section's name: a plain highlight while it is pressed, a soft light from its foot while
     *  it is selected, and the line that ends it, which fades out at both ends under the selected one. */
    static final class Glow extends Drawable {
        /** The light and the line under it, the same for all: stretched to each one's size and drawn in its colour.
         *  A gradient for the line would cost the first frame a shader of its own. */
        private static final Bitmap LIGHT = shape(128, 48, 0.46f), FOOT = shape(64, 1, 0.2f);
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.FILTER_BITMAP_FLAG), foot = new Paint(glow);
        private final RectF at = new RectF();
        private final int line, warn, press;
        private final float dp;
        private float round;
        private boolean on, pressed, banner, first, last;

        /** line: a colour resource, 0 for none. */
        Glow(Context c, int line) {
            Resources res = c.getResources();
            glow.setColor(res.getColor(R.color.glow));
            foot.setColor(res.getColor(R.color.section_line));
            warn = res.getColor(R.color.warn_ground);
            press = res.getColor(R.color.row_press);
            this.line = line == 0 ? 0 : res.getColor(line);
            dp = res.getDisplayMetrics().density;
        }

        void on(boolean v) {
            if (on == v) return;
            on = v;
            invalidateSelf();
        }

        /** Of a menu: the highlight of its first and last keeps to the menu's round corners. */
        Glow in(boolean first, boolean last) {
            this.first = first;
            this.last = last;
            round = MENU_ROUND * dp;
            return this;
        }

        void banner(boolean v) {
            if (banner == v) return;
            banner = v;
            invalidateSelf();
        }

        /** Strongest along the middle of the foot, and eased to nothing at the top and, over ramp of the width, at both sides. */
        private static Bitmap shape(int w, int h, float ramp) {
            byte[] a = new byte[w * h];
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++)
                    a[y * w + x] = (byte) Math.round(255 * ease((y + 1f) / h) * ease(Math.min(x, w - 1 - x) / (w * ramp)));
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
            b.copyPixelsFromBuffer(ByteBuffer.wrap(a));
            return b;
        }

        private static float ease(float t) {
            return t >= 1 ? 1 : t * t * (3 - 2 * t);
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            if (banner) {
                p.setColor(warn);
                c.drawRect(b, p);
            }
            if (on) c.drawBitmap(LIGHT, null, b, glow);
            if (pressed) {
                p.setColor(press);
                c.save();
                c.clipRect(b);
                at.set(b.left, first ? b.top : b.top - round, b.right, last ? b.bottom : b.bottom + round);
                c.drawRoundRect(at, round, round, p);
                c.restore();
            }
            if (on) {
                at.set(b.left + 8 * dp, b.bottom - 2 * dp, b.right - 8 * dp, b.bottom);
                c.drawBitmap(FOOT, null, at, foot);
            } else if (line != 0) {
                p.setColor(line);
                c.drawRect(b.left, b.bottom - Math.max(1, (int) dp), b.right, b.bottom, p);
            }
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] state) {
            boolean now = has(state, android.R.attr.state_pressed);
            if (now == pressed) return false;
            pressed = now;
            invalidateSelf();
            return true;
        }

        @Override
        public void setAlpha(int a) {
        }

        @Override
        public void setColorFilter(ColorFilter f) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static boolean has(int[] state, int want) {
        for (int s : state) if (s == want) return true;
        return false;
    }
}
