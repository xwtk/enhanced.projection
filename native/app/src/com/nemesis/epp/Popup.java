package com.nemesis.epp;

import android.app.Dialog;
import android.content.DialogInterface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

/** A question over the page, about what cannot be undone, with a button that says what it does (MainActivity.ask). */
final class Popup {
    private final MainActivity a;
    private final CharSequence text, detail, yes;
    private final Runnable run;
    private Dialog d;

    Popup(MainActivity a, CharSequence text, CharSequence detail, CharSequence yes, Runnable run) {
        this.a = a;
        this.text = text;
        this.detail = detail;
        this.yes = yes;
        this.run = run;
    }

    /** Fills the screen with the card in its middle: the head unit makes a panel at the bottom of a smaller dialog. */
    void show() {
        d = new Dialog(a, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        d.setContentView(R.layout.popup);
        d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        d.getWindow().setWindowAnimations(android.R.style.Animation_Toast);
        ((TextView) d.findViewById(R.id.popup_text)).setText(text);
        ((TextView) d.findViewById(R.id.popup_detail)).setText(detail);
        View.OnClickListener no = new View.OnClickListener() {
            public void onClick(View v) {
                a.answered();
            }
        };
        Ui.closeButton((ImageView) d.findViewById(R.id.popup_close), 46, no);
        d.findViewById(R.id.popup_no).setOnClickListener(no);
        Btn b = (Btn) d.findViewById(R.id.popup_yes);
        b.setText(yes);
        b.setTextColor(a.getResources().getColor(R.color.risk));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                a.answered();
                run.run();
            }
        });
        d.setOnCancelListener(new DialogInterface.OnCancelListener() {
            public void onCancel(DialogInterface x) {
                a.answered();
            }
        });
        d.show();
    }

    void close() {
        d.dismiss();
    }
}
