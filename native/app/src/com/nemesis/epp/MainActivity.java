package com.nemesis.epp;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListPopupWindow;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * EPP's app, opened by NEMESIS's Launch button, in the look of NEMESIS Manager: the title bar, the sections down the left,
 * and the page of the one that is open. A page opened from a section (open) has a button before its title that goes back.
 */
public class MainActivity extends Activity {
    static final int SETTINGS = 0, STATUS = 1, LOGS = 2;
    /** After opening a page: a quick second tap would land on it. */
    private static final int DEAF_MS = 400;
    static final Handler HANDLER = new Handler(Looper.getMainLooper());
    /** Until it is closed, or null. Settings and Recorded outlive it and tell it what changed. */
    private static MainActivity screen;

    Settings settings;
    Recorded recorded;
    private Pane[] sections;
    private int section;
    /** Opened from the section, over it; or null. */
    private Pane page;
    /** The one told that it is on screen; null while the app is not in front. */
    private Pane front;
    private boolean resumed;
    private Popup popup;
    private ListPopupWindow menu;
    private CharSequence noted;
    private boolean notedBad, deaf;
    private long openedAt;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Epp.preview()) Epp.previewLog(this);
        screen = this;
        settings = Settings.get(this);
        recorded = Recorded.get(this);
        sections = new Pane[]{new SettingsPane(this), new StatusPane(this), new LogPane(this)};
        section = getSharedPreferences("ui", MODE_PRIVATE).getInt("tab", SETTINGS);
        build();
    }

    /** The screen in the colours of now, with the page that is open. */
    private void build() {
        setContentView(R.layout.page);
        // The page covers it.
        getWindow().setBackgroundDrawable(null);
        findViewById(R.id.brand).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                go(SETTINGS);
            }
        });
        Btn back = (Btn) findViewById(R.id.btn_back);
        back.setText(Glyph.text(this, Glyph.BACK, 26, ""));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                back();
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
        Look.Glow ground = new Look.Glow(this, R.color.line);
        ground.banner(true);
        findViewById(R.id.alert).setBackgroundDrawable(ground);
        findViewById(R.id.btn_restart).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                askRestart();
            }
        });
        findViewById(R.id.note).setBackgroundDrawable(new Look.Glow(this, R.color.line));
        Ui.closeButton((ImageView) findViewById(R.id.note_close), 42, new View.OnClickListener() {
            public void onClick(View v) {
                note(null, false);
            }
        });
        note(noted, notedBad);
        alert();
        show();
    }

    /** The head unit went from day to night, or back: the same page, where it was, in the other colours. */
    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        closeMenu();
        if (popup != null) popup.close();
        for (Pane p : sections) renew(p);
        if (page != null) renew(page);
        build();
        if (popup != null) popup.show();
    }

    /** New views for p, its list scrolled as the old one was. */
    private void renew(Pane p) {
        if (p.view == null) return;
        ListView l = p.list;
        int at = l == null ? 0 : l.getFirstVisiblePosition();
        int top = l == null || l.getChildCount() == 0 ? 0 : l.getChildAt(0).getTop() - l.getListPaddingTop();
        make(p);
        if (p.list != null) p.list.setSelectionFromTop(at, top);
    }

    private void make(Pane p) {
        // Not in the screen yet: renew comes before build
        p.view = getLayoutInflater().inflate(p.body(), null);
        p.tools = p.bar() == 0 ? null : getLayoutInflater().inflate(p.bar(), null);
        p.bind();
        p.changed();
    }

    /** The page that is open, its title and its section. */
    private void show() {
        Pane p = page != null ? page : sections[section];
        if (p.view == null) make(p);
        put(R.id.body, p.view);
        put(R.id.title_tools, p.tools);
        findViewById(R.id.btn_back).setVisibility(page != null ? View.VISIBLE : View.GONE);
        TextView t = (TextView) findViewById(R.id.title);
        t.setText(p.title());
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) t.getLayoutParams();
        // Nothing beside it: a long name gets the whole bar.
        lp.width = p.tools == null ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.weight = p.tools == null ? 1 : 0;
        t.setLayoutParams(lp);
        findViewById(R.id.title_tools).setVisibility(p.tools == null ? View.GONE : View.VISIBLE);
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
        if (v != null && v.getParent() == null) in.addView(v, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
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

    /** To a section's own page. */
    void go(int to) {
        if (to == section && page == null) return;
        section = to;
        getSharedPreferences("ui", MODE_PRIVATE).edit().putInt("tab", to).apply();
        drop();
        note(null, false);
        show();
    }

    void openRecorded() {
        ((LogPane) sections[LOGS]).source(false);
        go(LOGS);
    }

    /** A page over the section. */
    void open(Pane p) {
        openedAt = SystemClock.uptimeMillis();
        drop();
        page = p;
        note(null, false);
        show();
    }

    /** Back to the section p was opened from, if it is still on screen. */
    void back(Pane p) {
        if (p == page && page != null) back();
    }

    private void back() {
        drop();
        note(null, false);
        show();
    }

    private void drop() {
        if (page == null) return;
        ((ViewGroup) findViewById(R.id.body)).removeView(page.view);
        if (page.tools != null) ((ViewGroup) findViewById(R.id.title_tools)).removeView(page.tools);
        page = null;
    }

    @Override
    public void onBackPressed() {
        if (page != null) back();
        else if (section != SETTINGS) go(SETTINGS);
        else finish();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) deaf = SystemClock.uptimeMillis() - openedAt < DEAF_MS;
        return deaf || super.dispatchTouchEvent(e);
    }

    /** A setting or the recorded logs changed. */
    static void update() {
        if (screen != null) screen.changed();
    }

    private void changed() {
        if (page != null && page.gone()) back();
        for (Pane p : sections) if (p.view != null) p.changed();
        if (page != null && page.view != null) page.changed();
        alert();
    }

    /** What waits for the head unit's next start, over every page; without NEMESIS that nothing is applied. */
    private void alert() {
        List<String> names = settings.waiting();
        int n = names.size();
        String what = n == 1 ? names.get(0) : n > 1 ? getString(R.string.waits_count, n) : getString(R.string.preview);
        String text = getString(n == 1 ? R.string.waits_one : n > 1 ? R.string.waits_many : R.string.preview_text, what);
        ((TextView) findViewById(R.id.alert_text)).setText(Ui.tint(this, text, what, R.color.warn));
        findViewById(R.id.btn_restart).setVisibility(n == 0 ? View.GONE : View.VISIBLE);
        findViewById(R.id.alert).setVisibility(n > 0 || Epp.preview() ? View.VISIBLE : View.GONE);
    }

    private void askRestart() {
        List<String> names = settings.waiting();
        String which = names.size() > 1 ? getString(R.string.restart_detail, TextUtils.join(", ", names)) : "";
        ask(new Popup(this, getString(R.string.restart_ask), which, getString(R.string.restart), Btn.MAIN, new Runnable() {
            public void run() {
                restart();
            }
        }));
    }

    private void restart() {
        note(getString(R.string.restarting), false);
        new Thread(new Runnable() {
            public void run() {
                if (!Epp.reboot()) HANDLER.post(new Runnable() {
                    public void run() {
                        tell(getApplicationContext(), getString(R.string.restart_failed), true);
                    }
                });
            }
        }).start();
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
        settings.load();
        recorded.watch(true);
        changed();
        front(page != null ? page : sections[section]);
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
