package com.nemesis.epp;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ListPopupWindow;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * EPP's app, opened by NEMESIS's Launch button, in the look of NEMESIS Manager: the title bar, the sections down the left,
 * and the page of the one that is open. EPP's settings are on its page in NEMESIS Manager.
 */
public class MainActivity extends Activity {
    private static final int STATUS = 0;
    static final Handler HANDLER = new Handler(Looper.getMainLooper());
    /** Until it is closed, or null. Recorded outlives it and tells it what changed. */
    private static MainActivity screen;

    Recorded recorded;
    private Pane[] sections;
    private int section;
    /** The one told that it is on screen; null while the app is not in front. */
    private Pane front;
    private boolean resumed;
    private Popup popup;
    private ListPopupWindow menu;
    private CharSequence noted;
    private boolean notedBad;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Epp.preview()) Epp.previewLog(this);
        screen = this;
        recorded = Recorded.get(this);
        sections = new Pane[]{new StatusPane(this), new LogPane(this)};
        section = getSharedPreferences("ui", MODE_PRIVATE).getInt("section", STATUS);
        if (Epp.preview()) noted = getString(R.string.preview);
        build();
    }

    /** The screen in the colours of now. */
    private void build() {
        setContentView(R.layout.page);
        // The page covers it.
        getWindow().setBackgroundDrawable(null);
        findViewById(R.id.brand).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                go(STATUS);
            }
        });
        Ui.closeButton((ImageView) findViewById(R.id.btn_close), 46, new View.OnClickListener() {
            public void onClick(View v) {
                finish();
            }
        });
        ViewGroup rail = (ViewGroup) findViewById(R.id.rail);
        for (int i = 0; i < sections.length; i++) {
            final int to = i;
            TextView t = (TextView) getLayoutInflater().inflate(R.layout.rail_item, rail, false);
            t.setText(sections[i].title());
            t.setBackgroundDrawable(new Look.Glow(this, 0));
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    go(to);
                }
            });
            rail.addView(t);
        }
        findViewById(R.id.note).setBackgroundDrawable(new Look.Glow(this, R.color.line));
        Ui.closeButton((ImageView) findViewById(R.id.note_close), 42, new View.OnClickListener() {
            public void onClick(View v) {
                note(null, false);
            }
        });
        note(noted, notedBad);
        show();
    }

    /** The head unit went from day to night, or back: the same page, where it was, in the other colours. */
    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        closeMenu();
        if (popup != null) popup.close();
        for (Pane p : sections) renew(p);
        build();
        if (popup != null) popup.show();
    }

    /** New views for p, its list scrolled as the old one was. */
    private void renew(Pane p) {
        if (p.view == null) return;
        ListView l = p.list;
        int at = l.getFirstVisiblePosition(), top = l.getChildCount() == 0 ? 0 : l.getChildAt(0).getTop() - l.getListPaddingTop();
        make(p);
        p.list.setSelectionFromTop(at, top);
    }

    private void make(Pane p) {
        // Not in the screen yet: renew comes before build
        p.view = getLayoutInflater().inflate(p.body(), null);
        p.tools = getLayoutInflater().inflate(p.bar(), null);
        p.bind();
        p.changed();
    }

    /** The section that is open, and its title. */
    private void show() {
        Pane p = sections[section];
        if (p.view == null) make(p);
        put(R.id.body, p.view);
        put(R.id.title_tools, p.tools);
        ((TextView) findViewById(R.id.title)).setText(p.title());
        ViewGroup rail = (ViewGroup) findViewById(R.id.rail);
        for (int i = 0; i < sections.length; i++) {
            TextView name = (TextView) rail.getChildAt(i);
            name.setTextColor(getResources().getColor(i == section ? R.color.ink : R.color.sub));
            ((Look.Glow) name.getBackground()).on(i == section);
        }
        if (resumed) front(p);
    }

    /** v alone shows there. The others stay, scrolled as they are. */
    private void put(int place, View v) {
        ViewGroup in = (ViewGroup) findViewById(place);
        if (v.getParent() == null) in.addView(v, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        for (int i = 0; i < in.getChildCount(); i++) {
            View x = in.getChildAt(i);
            x.setVisibility(x == v ? View.VISIBLE : View.GONE);
        }
    }

    private void front(Pane p) {
        if (p == front) return;
        if (front != null) front.front(false);
        front = p;
        if (p != null) p.front(true);
    }

    private void go(int to) {
        if (to == section) return;
        section = to;
        getSharedPreferences("ui", MODE_PRIVATE).edit().putInt("section", to).apply();
        note(null, false);
        show();
    }

    @Override
    public void onBackPressed() {
        if (section != STATUS) go(STATUS);
        else finish();
    }

    /** The recorded logs changed. */
    static void update() {
        if (screen != null) screen.changed();
    }

    private void changed() {
        for (Pane p : sections) if (p.view != null) p.changed();
    }

    /** Over the page, or over other apps while this one is not in front. */
    static void tell(Context c, String text, boolean bad) {
        if (screen != null && screen.resumed) screen.note(text, bad);
        else if (text != null) Toast.makeText(c, text, Toast.LENGTH_LONG).show();
    }

    /** A line over the page, for what has no row or button of its own to show on; null takes it away. */
    private void note(CharSequence text, boolean bad) {
        noted = text;
        notedBad = bad;
        View bar = findViewById(R.id.note);
        ((Look.Glow) bar.getBackground()).banner(bad);
        ((TextView) findViewById(R.id.note_text)).setText(text);
        bar.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }

    void ask(Popup p) {
        if (popup != null || !resumed) return;
        popup = p;
        p.show();
    }

    /** The question is off the screen, whatever the answer. */
    void answered() {
        if (popup != null) popup.close();
        popup = null;
    }

    /** Ui.menu, which goes with the page. */
    void menu(View under, int[] names, int on, Ui.Pick pick) {
        String[] items = new String[names.length];
        for (int i = 0; i < items.length; i++) items[i] = getString(names[i]);
        menu = Ui.menu(under, items, on, 240, pick);
    }

    private void closeMenu() {
        if (menu != null) menu.dismiss();
        menu = null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        recorded.watch(true);
        changed();
        front(sections[section]);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        recorded.watch(false);
        front(null);
    }

    @Override
    protected void onDestroy() {
        if (screen == this) screen = null;
        closeMenu();
        answered();
        super.onDestroy();
    }
}
