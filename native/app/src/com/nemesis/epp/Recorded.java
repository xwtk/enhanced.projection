package com.nemesis.epp;

import android.content.Context;
import android.os.FileObserver;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The logs the logger has written: how much there is, copying them to a USB drive, and deleting them. There is one of
 * these for the whole app: a copy goes on when the screen is closed.
 */
final class Recorded {
    private static final int IDLE = 0, COPYING = 1, DELETING = 2;
    private static Recorded one;
    private final Context c;
    /** The logger starts, gzips and deletes segments while the app is open. */
    private final FileObserver segments;
    private int doing = IDLE;
    private String size = "";
    private boolean any;
    /** How often they were counted: only the last count is shown. */
    private int counts;
    private final Runnable count = new Runnable() {
        public void run() {
            count();
        }
    };

    static Recorded get(Context c) {
        if (one == null) one = new Recorded(c.getApplicationContext());
        return one;
    }

    private Recorded(Context c) {
        this.c = c;
        segments = new FileObserver(Epp.logsDir(c).getPath(), FileObserver.CREATE | FileObserver.DELETE) {
            public void onEvent(int event, String path) { // once for a burst, such as Delete Logs
                MainActivity.HANDLER.removeCallbacks(count);
                MainActivity.HANDLER.postDelayed(count, 300);
            }
        };
    }

    void watch(boolean on) {
        if (!on) {
            segments.stopWatching();
            return;
        }
        segments.startWatching();
        count();
    }

    boolean any() {
        return any;
    }

    boolean copying() {
        return doing == COPYING;
    }

    boolean deleting() {
        return doing == DELETING;
    }

    /** There are logs, and nothing is being done with them. */
    boolean usable() {
        return any && doing == IDLE;
    }

    /** How much there is, or what is being done with it. */
    String text() {
        return doing == IDLE ? size : c.getString(copying() ? R.string.exporting : R.string.deleting);
    }

    /** Off the UI thread: there can be hundreds of files. */
    private void count() {
        final int me = ++counts;
        new Thread(new Runnable() {
            public void run() {
                File[] files = Epp.logsDir(c).listFiles();
                long bytes = 0, newest = 0;
                int n = 0;
                if (files != null)
                    for (File x : files) {
                        if (!x.getName().startsWith("seg-")) continue;
                        n++;
                        bytes += x.length();
                        newest = Math.max(newest, x.lastModified());
                    }
                final boolean some = n > 0;
                final String text = !some ? c.getString(R.string.logs_none)
                        : c.getResources().getQuantityString(R.plurals.logs_size, n, mb(bytes), n,
                                new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(new Date(newest)));
                MainActivity.HANDLER.post(new Runnable() {
                    public void run() {
                        if (me != counts) return;
                        any = some;
                        size = text;
                        MainActivity.update();
                    }
                });
            }
        }).start();
    }

    private static String mb(long b) {
        return b < 1048576 ? (b / 1024) + " KB" : String.format(Locale.US, "%.1f MB", b / 1048576.0);
    }

    void copy() {
        if (!usable()) return;
        doing = COPYING;
        // An 8-inch unit has the button in a menu.
        MainActivity.tell(c, Ui.narrow(c) ? text() : null, false);
        MainActivity.update();
        new Thread(new Runnable() {
            public void run() {
                boolean usb = Epp.usb() != null;
                String name = usb ? Epp.export(c, new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date())) : null;
                done(!usb ? c.getString(R.string.no_usb) : name == null ? c.getString(R.string.export_failed)
                        : c.getString(R.string.exported, name), name == null);
            }
        }).start();
    }

    void delete() {
        if (!usable()) return;
        doing = DELETING;
        final boolean logging = Settings.get(c).on(Epp.LOGGING);
        MainActivity.update();
        new Thread(new Runnable() {
            public void run() {
                boolean ok = Epp.deleteLogs(c, logging);
                done(ok ? null : c.getString(R.string.delete_failed), true);
            }
        }).start();
    }

    /** From the thread that did it. */
    private void done(final String text, final boolean bad) {
        MainActivity.HANDLER.post(new Runnable() {
            public void run() {
                doing = IDLE;
                MainActivity.tell(c, text, bad);
                count();
            }
        });
    }
}
