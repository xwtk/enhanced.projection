package com.nemesis.epp;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Logs. Live: the head unit's log (logcat through root, so it works with logging off). Recorded: what the logger wrote to
 * /data/nemesis/epp/logs. A filter keeps the lines of one area by tag (or errors by level). The page opens at the log's end
 * and follows what is added there; scrolled away from the end it stays where it is, and a button goes back there.
 */
final class LogPane extends Pane {
    /** How often the page takes what LogReader has: until its first lines, and then. After it stopped by itself it is
     *  started again a little later. */
    private static final int FIRST_MS = 50, POLL_MS = 500, RETRY_MS = 3000;
    /** Rows, some ten screens of them: a longer log has the handle. */
    private static final int MANY = 150;
    private static final LogReader.Filter[] FILTERS = {LogReader.Filter.ALL, LogReader.Filter.EPP, LogReader.Filter.CARPLAY,
            LogReader.Filter.AA, LogReader.Filter.ERRORS};
    private static final int[] FILTER_NAMES = {R.string.f_all, R.string.f_epp, R.string.f_carplay, R.string.f_aa,
            R.string.f_errors};
    /** By LogReader's reasons */
    private static final int[] WHY = {R.string.note_nothing, R.string.note_none_recorded, R.string.note_unreadable};
    /** Reads the log while the page is in front, or null. */
    private LogReader reader;
    /** lines are from reader, not from one before it. */
    private boolean taken;
    private long retryAt;
    private final List<String> lines = new ArrayList<String>();
    /** There are older lines than these. */
    private boolean cut;
    /** In place of the lines, as long as there are none; null while they are read. */
    private CharSequence why;
    private Handle handle;
    private boolean live = !Epp.preview(), front;
    private int filter;
    private final Runnable tick = new Runnable() {
        public void run() {
            follow();
            MainActivity.HANDLER.postDelayed(this, reader != null && !taken ? FIRST_MS : POLL_MS);
        }
    };

    LogPane(MainActivity a) {
        super(a);
    }

    CharSequence title() {
        return a.getString(R.string.tab_logs);
    }

    @Override
    int body() {
        return R.layout.log_body;
    }

    @Override
    int bar() {
        return R.layout.log_tools;
    }

    void bind() {
        list = (ListView) view.findViewById(R.id.log_lines);
        list.setEmptyView(view.findViewById(R.id.log_wait));
        list.setAdapter(rows);
        handle = (Handle) view.findViewById(R.id.log_handle);
        Btn end = (Btn) view.findViewById(R.id.btn_end);
        end.setText(Glyph.text(a, Glyph.END, 24, ""));
        handle.fill(list, end);
        ((Wait) view.findViewById(R.id.log_wait)).say(why);
        handle.show(lines.size() > MANY);
        boolean small = Ui.narrow(a);
        tools.findViewById(R.id.btn_copy).setVisibility(small ? View.GONE : View.VISIBLE);
        tools.findViewById(R.id.btn_delete).setVisibility(small ? View.GONE : View.VISIBLE);
        Btn menu = (Btn) tools.findViewById(R.id.btn_menu);
        menu.setVisibility(small ? View.VISIBLE : View.GONE);
        menu.setText(Glyph.text(a, Glyph.MENU, 24, ""));
        View.OnClickListener tap = new View.OnClickListener() {
            public void onClick(View v) {
                if (v.getId() == R.id.btn_source) sources(v);
                else if (v.getId() == R.id.btn_filter) filters(v);
                else if (v.getId() == R.id.btn_copy) a.recorded.copy();
                else if (v.getId() == R.id.btn_delete) askDelete();
                else menu(v);
            }
        };
        for (int id : new int[]{R.id.btn_source, R.id.btn_filter, R.id.btn_copy, R.id.btn_delete, R.id.btn_menu})
            tools.findViewById(id).setOnClickListener(tap);
        names();
    }

    private void menu(View v) {
        a.menu(v, new int[]{R.string.copy_usb, R.string.delete}, -1, new Ui.Pick() {
            public void at(int i) {
                if (i == 0) a.recorded.copy();
                else askDelete();
            }
        });
    }

    private void sources(View v) {
        a.menu(v, new int[]{R.string.src_live, R.string.src_recorded}, live ? 0 : 1, new Ui.Pick() {
            public void at(int i) {
                source(i == 0);
            }
        });
    }

    private void filters(View v) {
        a.menu(v, FILTER_NAMES, filter, new Ui.Pick() {
            public void at(int i) {
                filter = i;
                reload();
            }
        });
    }

    private void askDelete() {
        a.ask(new Popup(a, a.getString(R.string.delete_ask), a.getString(R.string.delete_detail), a.getString(R.string.delete),
                Btn.RISK, new Runnable() {
            public void run() {
                a.recorded.delete();
            }
        }));
    }

    void source(boolean live) {
        this.live = live;
        reload();
    }

    private void names() {
        name(R.id.btn_source, live ? R.string.src_live : R.string.src_recorded);
        name(R.id.btn_filter, FILTER_NAMES[filter]);
    }

    private void name(int id, int text) {
        ((Btn) tools.findViewById(id)).setText(Glyph.after(a, a.getString(text), Glyph.DOWN, 22));
    }

    /** The copy and the delete, and whether there is anything for them. */
    @Override
    void changed() {
        Btn copy = (Btn) tools.findViewById(R.id.btn_copy), delete = (Btn) tools.findViewById(R.id.btn_delete);
        copy.setText(Glyph.text(a, Glyph.USB, 22, a.getString(a.recorded.copying() ? R.string.copying : R.string.copy_usb)));
        delete.setText(a.recorded.deleting() ? R.string.deleting : R.string.delete);
        boolean usable = a.recorded.usable();
        copy.usable(usable);
        delete.usable(usable);
        ((Btn) tools.findViewById(R.id.btn_menu)).usable(usable);
        if (front && !live && !a.recorded.any() && !lines.isEmpty()) reload();
    }

    @Override
    void front(boolean on) {
        front = on;
        MainActivity.HANDLER.removeCallbacks(tick);
        stop();
        if (on) MainActivity.HANDLER.post(tick);
    }

    private boolean atEnd() {
        return list.getChildCount() == 0 || list.getLastVisiblePosition() >= rows.getCount() - 1;
    }

    /** From another source or filter, or deleted: nothing of what is there now stays. */
    private void reload() {
        if (view == null) return;
        names();
        lines.clear();
        cut = false;
        rows.notifyDataSetChanged();
        handle.show(false);
        say(null);
        retryAt = 0;
        front(front);
    }

    private void say(CharSequence text) {
        why = text;
        ((Wait) view.findViewById(R.id.log_wait)).say(text);
    }

    private void load() {
        if (live && Epp.preview()) {
            say(a.getText(R.string.note_preview_live));
            return;
        }
        reader = new LogReader(live ? null : Epp.logsDir(a), FILTERS[filter], a.settings.switches);
        new Thread(reader).start();
    }

    private void stop() {
        if (reader != null) reader.close();
        reader = null;
        taken = false;
    }

    /** What the log got since the last time. At its end the page goes along with it, and lets go of the oldest lines. */
    private void follow() {
        // Its place is not known yet. An empty list is not on screen and has none.
        if (!handle.still() || list.isLayoutRequested() && !lines.isEmpty()) return;
        boolean end = atEnd();
        if (reader == null) {
            if (end && SystemClock.uptimeMillis() >= retryAt) load();
            return;
        }
        if (!reader.ready()) return;
        // Scrolled away before the new lines were there, or too long for anybody to read that far: from here on the log is
        // read again once the page is back at the end.
        if (!end && (!taken || lines.size() >= LogReader.MOST)) {
            stop();
            return;
        }
        taken = true;
        boolean ended = reader.ended();
        if (reader.into(lines, end)) {
            cut = reader.cut();
            rows.notifyDataSetChanged();
            handle.show(lines.size() > MANY);
            if (end) list.setSelection(rows.getCount() - 1);
        }
        if (lines.isEmpty() && !a.getText(WHY[reader.why()]).equals(why)) say(a.getText(WHY[reader.why()]));
        if (!ended) return;
        stop();
        retryAt = SystemClock.uptimeMillis() + RETRY_MS;
    }

    private final BaseAdapter rows = new BaseAdapter() {
        public int getCount() {
            return lines.size() + (cut ? 1 : 0);
        }

        public Object getItem(int i) {
            return !cut ? lines.get(i) : i > 0 ? lines.get(i - 1) : a.getString(R.string.log_cut);
        }

        public long getItemId(int i) {
            return i;
        }

        @Override
        public boolean isEnabled(int i) {
            return false;
        }

        public View getView(int i, View old, ViewGroup parent) {
            TextView v = (TextView) (old != null ? old : a.getLayoutInflater().inflate(R.layout.log_line, parent, false));
            String l = (String) getItem(i);
            char lv = cut && i == 0 ? 'D' : LogReader.level(l);
            v.setText(l);
            v.setTextColor(a.getResources().getColor(lv == 'E' || lv == 'F' ? R.color.risk : lv == 'W' ? R.color.warn
                    : lv == 'D' || lv == 'V' ? R.color.sub : R.color.log_ink));
            return v;
        }
    };
}
