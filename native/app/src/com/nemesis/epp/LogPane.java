package com.nemesis.epp;

import android.app.Activity;
import android.os.Handler;
import android.os.Process;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The Logs tab. Live: the head unit's log buffer now (logcat through root, so it works with logging
 * off). Recorded: what the logger wrote to /data/nemesis/epp/logs. A filter keeps the
 * lines of one area by tag (or errors by level); Follow keeps the view at the newest line and
 * refreshes every few seconds while the tab is open. The lines come from LogReader, off the UI thread, and
 * only the rows on screen are laid out.
 */
final class LogPane {
    static final long REFRESH_MS = 3000;

    private final Activity a;
    private final Handler h = new Handler();
    private final ListView list;
    private LogReader reader; // the loads' own, one at a time
    private List<String> lines = new ArrayList<String>();
    private boolean live, follow = true, visible;
    private LogReader.Filter filter = LogReader.Filter.ALL;
    /** a load is running; and something was asked for meanwhile, so its answer is out of date */
    private boolean loading, again;

    LogPane(Activity a) {
        this.a = a;
        live = !Epp.preview();
        list = (ListView) a.findViewById(R.id.log_list);
        list.setAdapter(rows);
        source(R.id.src_live, true);
        source(R.id.src_recorded, false);
        filter(R.id.f_all, LogReader.Filter.ALL);
        filter(R.id.f_epp, LogReader.Filter.EPP);
        filter(R.id.f_carplay, LogReader.Filter.CARPLAY);
        filter(R.id.f_aa, LogReader.Filter.AA);
        filter(R.id.f_errors, LogReader.Filter.ERRORS);
        a.findViewById(R.id.follow).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                follow = !follow;
                if (follow) reload();
                else { // the lines on screen stay for reading
                    h.removeCallbacks(tick);
                    chips();
                }
            }
        });
    }

    private void source(int id, final boolean l) {
        a.findViewById(id).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                live = l;
                reload();
            }
        });
    }

    private void filter(int id, final LogReader.Filter f) {
        a.findViewById(id).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                filter = f;
                reload();
            }
        });
    }

    void show(boolean on) {
        visible = on;
        h.removeCallbacks(tick);
        if (on) reload();
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            if (visible && follow) load(true);
        }
    };

    private void chips() {
        a.findViewById(R.id.src_live).setSelected(live);
        a.findViewById(R.id.src_recorded).setSelected(!live);
        a.findViewById(R.id.f_all).setSelected(filter == LogReader.Filter.ALL);
        a.findViewById(R.id.f_epp).setSelected(filter == LogReader.Filter.EPP);
        a.findViewById(R.id.f_carplay).setSelected(filter == LogReader.Filter.CARPLAY);
        a.findViewById(R.id.f_aa).setSelected(filter == LogReader.Filter.AA);
        a.findViewById(R.id.f_errors).setSelected(filter == LogReader.Filter.ERRORS);
        a.findViewById(R.id.follow).setSelected(follow);
    }

    private void reload() {
        chips();
        ((TextView) a.findViewById(R.id.log_note)).setText(R.string.note_loading);
        load(false);
    }

    /** auto: Follow's own refresh, dropped when Follow was turned off meanwhile */
    private void load(final boolean auto) {
        h.removeCallbacks(tick);
        if (loading) {
            again = true;
            return;
        }
        loading = true;
        final boolean l = live;
        final LogReader.Filter f = filter;
        new Thread(new Runnable() {
            public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                if (reader == null) reader = new LogReader(Epp.switches(a));
                List<String> got = null;
                boolean failed = false;
                try {
                    if (!l) got = reader.recorded(Epp.logsDir(a), f);
                    else if (!Epp.preview()) failed = (got = reader.live(f)) == null;
                } catch (IOException e) { // a segment gzipped or deleted just now: the next load finds it
                    failed = true;
                }
                final List<String> shown = got == null ? new ArrayList<String>() : got;
                final String note = failed ? a.getString(R.string.note_unreadable)
                        : got == null ? a.getString(l ? R.string.note_preview_live : R.string.note_none_recorded)
                        : got.isEmpty() ? a.getString(R.string.note_nothing)
                        : l ? a.getResources().getQuantityString(R.plurals.note_live, got.size(), got.size())
                        : a.getResources().getQuantityString(R.plurals.note_recorded, got.size(), reader.segment(), got.size());
                a.runOnUiThread(new Runnable() {
                    public void run() {
                        loading = false;
                        boolean stale = again;
                        again = false;
                        if (!visible) return;
                        if (stale) {
                            load(false);
                            return;
                        }
                        if (auto && !follow) return;
                        ((TextView) a.findViewById(R.id.log_note)).setText(note);
                        lines = shown;
                        rows.notifyDataSetChanged();
                        list.setSelection(lines.size() - 1);
                        if (follow) h.postDelayed(tick, REFRESH_MS);
                    }
                });
            }
        }).start();
    }

    private final BaseAdapter rows = new BaseAdapter() {
        public int getCount() {
            return lines.size();
        }

        public Object getItem(int i) {
            return lines.get(i);
        }

        public long getItemId(int i) {
            return i;
        }

        @Override
        public boolean isEnabled(int i) {
            return false;
        }

        public View getView(int i, View old, ViewGroup parent) {
            TextView v = (TextView) (old != null ? old : a.getLayoutInflater().inflate(R.layout.row_log, parent, false));
            String l = lines.get(i);
            char lv = LogReader.level(l);
            v.setText(l);
            v.setTextColor(lv == 'E' || lv == 'F' ? 0xffe57373 : lv == 'W' ? 0xffe3c565 : lv == 'D' || lv == 'V' ? 0xff7d8b90
                    : a.getResources().getColor(R.color.body));
            return v;
        }
    };
}
