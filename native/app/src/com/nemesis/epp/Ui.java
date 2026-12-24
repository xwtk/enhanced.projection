package com.nemesis.epp;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.InsetDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.ListPopupWindow;
import android.widget.TextView;

/** Small things for every page, as NEMESIS Manager has them. */
final class Ui {
    /** dp: a narrower screen is an 8-inch unit's (1280x720 is 853dp wide, 1920x720 is 1280dp). */
    private static final int NARROW_DP = 1000;

    interface Pick {
        void at(int i);
    }

    private Ui() {
    }

    static boolean narrow(Context c) {
        return c.getResources().getConfiguration().screenWidthDp < NARROW_DP;
    }

    static int dp(Context c, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    /** The round close button, size dp across, in the middle of v, which takes the tap. */
    static void closeButton(ImageView v, int size, View.OnClickListener tap) {
        Context c = v.getContext();
        int x = (v.getLayoutParams().width - dp(c, size)) / 2, y = (v.getLayoutParams().height - dp(c, size)) / 2;
        v.setBackgroundDrawable(new InsetDrawable(Look.close(c), x, y, x, y));
        v.setPadding(0, 0, 0, 0);
        v.setImageDrawable(new Glyph(c, Glyph.CLOSE, 26, c.getResources().getColor(R.color.ink), 2.6f));
        v.setOnClickListener(tap);
    }

    /** s, or no line at all for "". */
    static void say(TextView t, CharSequence s) {
        t.setText(s);
        t.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
    }

    /** text, with the first `part` of it in a color resource. */
    static CharSequence tint(Context c, String text, String part, int color) {
        SpannableString s = new SpannableString(text);
        int at = text.indexOf(part);
        if (at >= 0) s.setSpan(new ForegroundColorSpan(c.getResources().getColor(color)), at, at + part.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    /** A list of things to pick from, under v. on: the one that holds now, -1 when they are not choices. */
    static ListPopupWindow menu(final View v, final String[] items, final int on, int width, final Pick pick) {
        final Context c = v.getContext();
        // Without the theme's style: that brings a background of its own for a list that opens upwards.
        final ListPopupWindow w = new ListPopupWindow(c, null, 0);
        w.setAnchorView(v);
        w.setModal(true);
        w.setBackgroundDrawable(Look.menu(c));
        w.setContentWidth(dp(c, width));
        w.setVerticalOffset(dp(c, 6));
        w.setAdapter(new ArrayAdapter<String>(c, R.layout.menu_item, items) {
            @Override
            public View getView(int pos, View convert, ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, convert, parent);
                if (convert == null) t.setBackgroundDrawable(
                        new Look.Glow(c, pos == items.length - 1 ? 0 : R.color.line).in(pos == 0, pos == items.length - 1));
                if (on >= 0) {
                    t.setCompoundDrawablesWithIntrinsicBounds(new Glyph(c, Glyph.CHECK, 24,
                            pos == on ? c.getResources().getColor(R.color.accent) : Color.TRANSPARENT, 2.4f), null, null, null);
                    t.setCompoundDrawablePadding(dp(c, 12));
                }
                return t;
            }
        });
        w.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View row, int pos, long id) {
                w.dismiss();
                pick.at(pos);
            }
        });
        w.show();
        w.getListView().setDivider(null);
        w.getListView().setSelector(android.R.color.transparent);
        return w;
    }
}
