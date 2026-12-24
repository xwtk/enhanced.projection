package com.nemesis.epp;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.TextView;

/** A button (style Btn). Its text may hold an icon (Glyph.text), which takes the text's colour. */
public class Btn extends TextView {
    public Btn(Context c, AttributeSet a) {
        super(c, a);
        setBackgroundDrawable(Look.button(c));
    }

    /** Off: shown faint. It still takes the tap, so that does not reach the row under it. */
    void usable(boolean v) {
        setEnabled(v);
        setAlpha(v ? 1f : 0.4f);
    }
}
