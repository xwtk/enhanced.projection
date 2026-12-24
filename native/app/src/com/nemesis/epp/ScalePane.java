package com.nemesis.epp;

import android.view.View;
import android.widget.TextView;

/** Custom Scaling: how large CarPlay and Android Auto each draw. */
final class ScalePane extends Pane {
    ScalePane(MainActivity a) {
        super(a);
    }

    CharSequence title() {
        return a.getString(R.string.scale_title);
    }

    @Override
    int body() {
        return R.layout.scale_body;
    }

    @Override
    boolean gone() {
        return a.settings.scale() == null;
    }

    /** For its row in Settings. */
    static String text(MainActivity a, Epp.Switch[] w) {
        return a.getString(R.string.scale_text_each, size(a.settings, w[0]), size(a.settings, w[1]));
    }

    private static String size(Settings s, Epp.Switch w) {
        return w.choices[s.scaleStep(w)];
    }

    void bind() {
        ((TextView) view.findViewById(R.id.row_title)).setText(R.string.scale_note);
        for (int id : new int[]{R.id.row_title, R.id.scale_a, R.id.scale_b})
            view.findViewById(id).setBackgroundDrawable(new Look.Glow(a, R.color.line));
        for (int id : new int[]{R.id.scale_a, R.id.scale_b}) {
            step(view.findViewById(id), R.id.scale_less, Glyph.MINUS, -1);
            step(view.findViewById(id), R.id.scale_more, Glyph.PLUS, 1);
        }
    }

    @Override
    void changed() {
        Epp.Switch[] w = a.settings.scale();
        fill(R.id.scale_a, R.string.carplay, w[0]);
        fill(R.id.scale_b, R.string.android_auto, w[1]);
    }

    /** One size: whose, and what it is. */
    private void fill(int id, int name, final Epp.Switch w) {
        final View row = view.findViewById(id);
        ScaleBar bar = (ScaleBar) row.findViewById(R.id.scale_bar);
        // It shows where the finger is.
        if (bar.held()) return;
        ((TextView) row.findViewById(R.id.scale_name)).setText(name);
        int now = a.settings.scaleStep(w);
        bar.show(w.choices, w.step(null), now, new ScaleBar.Pick() {
            public void at(int i, boolean done) {
                value(row, w, i);
                if (done) a.settings.setScale(w, i);
            }
        });
        value(row, w, now);
    }

    private static void value(View row, Epp.Switch w, int i) {
        ((TextView) row.findViewById(R.id.scale_value)).setText(w.choices[i]);
        ((Btn) row.findViewById(R.id.scale_less)).usable(i > 0);
        ((Btn) row.findViewById(R.id.scale_more)).usable(i < w.choices.length - 1);
    }

    private void step(View row, int id, String sign, final int by) {
        final ScaleBar bar = (ScaleBar) row.findViewById(R.id.scale_bar);
        Btn b = (Btn) row.findViewById(id);
        b.setText(Glyph.text(a, sign, 24, ""));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                bar.step(by);
            }
        });
    }
}
