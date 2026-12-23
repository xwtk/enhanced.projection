package com.nemesis.epp;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.FileObserver;
import android.os.Handler;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

/**
 * EPP's app, opened by NEMESIS's Launch button. Settings: the features on the left, logging on the
 * right. Status: what is really in (StatusPane). Logs: a viewer (LogPane).
 */
public class MainActivity extends Activity {
    static final int SETTINGS = 0, STATUS = 1, LOGS = 2;
    private Map<String, String> settings;
    private java.util.List<Epp.Switch> switches;
    private volatile boolean busy;
    /** an export or a delete is running, never both; it outlives the screen that started it, and `shown` is the one to tell */
    private static boolean copying, deleting;
    private static MainActivity shown;
    /** the logger starts, gzips and deletes segments while the screen is open */
    private FileObserver segments;
    private final Handler h = new Handler();
    private final Runnable recount = new Runnable() {
        public void run() {
            showLogStatus();
        }
    };
    private StatusPane status;
    private LogPane logs;
    private int tab = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        shown = this;
        setContentView(R.layout.activity_main);
        findViewById(R.id.btn_close).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                finish();
            }
        });
        findViewById(R.id.warning).setVisibility(Epp.preview() ? View.VISIBLE : View.GONE);
        ((Button) findViewById(R.id.btn_export)).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                exportLogs();
            }
        });
        ((Button) findViewById(R.id.btn_delete)).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                askDelete();
            }
        });
        status = new StatusPane(this);
        logs = new LogPane(this);
        findViewById(R.id.btn_refresh).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                status.refresh();
            }
        });
        tabButton(R.id.tab_settings, SETTINGS);
        tabButton(R.id.tab_status, STATUS);
        tabButton(R.id.tab_logs, LOGS);
        if (Epp.preview()) previewLog();
        segments = new FileObserver(Epp.logsDir(this).getPath(), FileObserver.CREATE | FileObserver.DELETE) {
            public void onEvent(int event, String path) { // once for a burst, such as Delete Logs
                h.removeCallbacks(recount);
                h.postDelayed(recount, 300);
            }
        };
    }

    private void tabButton(int id, final int which) {
        findViewById(id).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showTab(which);
            }
        });
    }

    /** the tab last open (kept for the next time, this viewer only) */
    private int savedTab() {
        try {
            return getSharedPreferences("ui", MODE_PRIVATE).getInt("tab", SETTINGS);
        } catch (Exception e) {
            return SETTINGS;
        }
    }

    void showTab(int which) {
        tab = which;
        try {
            getSharedPreferences("ui", MODE_PRIVATE).edit().putInt("tab", which).apply();
        } catch (Exception e) {
            // not kept then
        }
        findViewById(R.id.tab_settings).setSelected(which == SETTINGS);
        findViewById(R.id.tab_status).setSelected(which == STATUS);
        findViewById(R.id.tab_logs).setSelected(which == LOGS);
        findViewById(R.id.pane_settings).setVisibility(which == SETTINGS ? View.VISIBLE : View.GONE);
        findViewById(R.id.pane_status).setVisibility(which == STATUS ? View.VISIBLE : View.GONE);
        findViewById(R.id.pane_logs).setVisibility(which == LOGS ? View.VISIBLE : View.GONE);
        if (which == STATUS) status.refresh();
        logs.show(which == LOGS);
    }

    @Override
    protected void onPause() {
        super.onPause();
        segments.stopWatching();
        logs.show(false);
    }

    @Override
    protected void onDestroy() {
        if (shown == this) shown = null;
        super.onDestroy();
    }

    /** a short sample segment, so the Logs tab has something to show on an emulator */
    private void previewLog() {
        File dir = Epp.logsDir(this);
        File[] have = dir.listFiles();
        if (have != null && have.length > 0) return;
        dir.mkdirs();
        String[] l = {
                "11-29 21:32:06.500  1127  1127 I PhoneProjection: [ WirelessPhoneProjectionService ] onWiFiConnectivityAP return",
                "11-29 21:32:10.420  1246  1246 I EPP     : egmp-carplay-ev-routing 0.4.3-ioniq6.15.1 loaded in com.tcc.iap2server",
                "11-29 21:32:10.430  1246  1246 I EPP     : [egmp-carplay-ev-routing] CarPlayEV semantic listener registered",
                "11-29 21:32:10.480  1246  1290 D Iap2Service: onSendConnected result 1, mDeviceSerial C4:16:8F:40:68:05",
                "11-29 21:32:11.390  1219  1219 I CarPlay_: [ b ] IAP2Listener.connected()",
                "11-29 21:32:11.600  1219  1219 I EPP     : CarPlay Ultra 1.2.2 loaded in com.daudio.app.dipo",
                "11-29 21:32:12.480  1219  1219 I TccCarPlay:  [TccCarPlay] TccCarPlay_Start()",
                "11-29 21:32:12.700  1187  1187 W GalReceiver: no Android Auto phone",
                "11-29 21:32:13.100  1219  2201 E TccCarPlay:  [AirPlay] ### sample error line",
                "11-29 21:32:13.900  1219  2201 I TccCarPlay:  CarPlay Ultra: SETUP reply: enabledFeatures [vehicleStateProtocol]",
                "11-29 21:32:14.010  1219  2201 I TccCarPlay:  [TccCarPlayCBSession] CarPlaySessionStarted!!!",
                "11-29 21:32:14.020  1106  1106 I NemWifiAp: access point up (projection)"};
        try {
            java.io.FileOutputStream out = new java.io.FileOutputStream(new File(dir, "seg-000001.log"));
            for (String x : l) out.write((x + "\n").getBytes("UTF-8"));
            out.close();
        } catch (Exception e) {
            // no sample then
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy) { // while a change is being saved the file is behind this screen
            switches = Epp.switches(this);
            settings = Epp.read(this, switches);
        }
        segments.startWatching();
        showRows();
        showLogStatus();
        showTab(tab < 0 ? savedTab() : tab);
    }

    /** the Settings tab's rows, from settings */
    private void showRows() {
        LinearLayout f = (LinearLayout) findViewById(R.id.features), l = (LinearLayout) findViewById(R.id.logging);
        f.removeAllViews();
        l.removeAllViews();
        // ui=scale on both phones becomes one Custom Scaling row. One side alone stays a choice list.
        Epp.Switch apple = null, android = null;
        for (Epp.Switch w : switches) {
            if (!"scale".equals(w.ui) || w.choices == null) continue;
            if ("apple".equals(w.role)) apple = w;
            else if ("android".equals(w.role)) android = w;
        }
        boolean scale = apple != null && android != null;
        for (Epp.Switch w : switches) {
            if (scale && "scale".equals(w.ui)) continue;
            addRow(f, w.key, w.name, w.summary, w.applies, w);
        }
        if (scale) addScaleRow(f, apple, android);
        if (switches.isEmpty()) {
            TextView none = (TextView) LayoutInflater.from(this).inflate(R.layout.row_note, f, false);
            none.setText(R.string.no_switches);
            f.addView(none);
        }
        addRow(l, Epp.LOGGING, getString(R.string.logging_switch), getString(R.string.logging_sum), "now", null);
    }

    /** a checkbox row, or for a switch with choices (w.choices) a row showing its choice that opens a list */
    private void addRow(LinearLayout into, final String key, final String title, String sum, final String applies, final Epp.Switch w) {
        View row = LayoutInflater.from(this).inflate(R.layout.row_toggle, into, false);
        ((TextView) row.findViewById(R.id.row_title)).setText(title);
        ((TextView) row.findViewById(R.id.row_summary)).setText(sum);
        final ImageView check = (ImageView) row.findViewById(R.id.row_check);
        final TextView value = (TextView) row.findViewById(R.id.row_value);
        if (w != null && w.choices != null) {
            check.setVisibility(View.GONE);
            value.setVisibility(View.VISIBLE);
            value.setText(w.label(settings.get(key)));
        } else
            check.setImageResource(icon(settings.get(key)));
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (busy) return;
                if (w != null && w.choices != null) choose(w, value);
                else toggle(key, title, applies, check);
            }
        });
        into.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** One row for both phones. Global uses scale_global; each phone keeps its own index. */
    private void addScaleRow(LinearLayout into, final Epp.Switch apple, final Epp.Switch aa) {
        View row = LayoutInflater.from(this).inflate(R.layout.row_toggle, into, false);
        ((TextView) row.findViewById(R.id.row_title)).setText(R.string.scale_title);
        ((TextView) row.findViewById(R.id.row_summary)).setText(R.string.scale_sum);
        row.findViewById(R.id.row_check).setVisibility(View.GONE);
        final TextView value = (TextView) row.findViewById(R.id.row_value);
        value.setVisibility(View.VISIBLE);
        value.setGravity(Gravity.RIGHT);
        value.setText(scaleText(apple, aa));
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (!busy) openScale(apple, aa, value);
            }
        });
        into.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** The phones use scale_global only for mode 0 with that line present. Anything else is each phone. */
    private boolean scaleGlobal() {
        return "0".equals(settings.get("scale_mode")) && settings.get("scale_global") != null;
    }

    private String scaleText(Epp.Switch apple, Epp.Switch aa) {
        if (!scaleGlobal())
            return getString(R.string.scale_android) + " " + aa.choices[step(settings.get(aa.key), aa)]
                    + "\n" + getString(R.string.scale_apple) + " " + apple.choices[step(settings.get(apple.key), apple)];
        return apple.choices[step(settings.get("scale_global"), apple)];
    }

    /** a choice index, or the switch's default when the saved one is missing or out of range */
    private static int step(String v, Epp.Switch w) {
        int n = w.choices.length, d = w.def.matches("[0-9]+") ? Integer.parseInt(w.def) : 0;
        if (d < 0 || d >= n) d = 0;
        if (v != null && v.matches("[0-9]+")) {
            int i = Integer.parseInt(v);
            if (i >= 0 && i < n) return i;
        }
        return d;
    }

    private void openScale(final Epp.Switch apple, final Epp.Switch aa, final TextView value) {
        final Dialog d = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        final View root = LayoutInflater.from(this).inflate(R.layout.dialog_scale, null);
        d.setContentView(root);
        Window window = d.getWindow();
        if (window != null) window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        View card = root.findViewById(R.id.scale_card);
        float density = getResources().getDisplayMetrics().density;
        int width = Math.min(Math.round(860 * density), getResources().getDisplayMetrics().widthPixels - Math.round(32 * density));
        card.getLayoutParams().width = width;
        final boolean[] global = {scaleGlobal()};
        final int[] g = {step(settings.get("scale_global"), apple)};
        final int[] a = {step(settings.get(aa.key), aa)};
        final int[] p = {step(settings.get(apple.key), apple)};
        final Button bGlobal = (Button) root.findViewById(R.id.scale_global);
        final Button bEach = (Button) root.findViewById(R.id.scale_each);
        final TextView labA = (TextView) root.findViewById(R.id.scale_lab_a);
        final TextView labP = (TextView) root.findViewById(R.id.scale_lab_p);
        final ScaleBar barA = (ScaleBar) root.findViewById(R.id.scale_bar_a);
        final ScaleBar barP = (ScaleBar) root.findViewById(R.id.scale_bar_p);
        final Runnable paint = new Runnable() {
            public void run() {
                mark(bGlobal, global[0]);
                mark(bEach, !global[0]);
                labA.setText(global[0] ? getString(R.string.scale_both) : getString(R.string.scale_android));
                labP.setVisibility(global[0] ? View.GONE : View.VISIBLE);
                barP.setVisibility(global[0] ? View.GONE : View.VISIBLE);
                barA.setStops(apple.choices, global[0] ? g[0] : a[0]);
                barP.setStops(apple.choices, p[0]);
            }
        };
        bGlobal.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                global[0] = true;
                paint.run();
            }
        });
        bEach.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                global[0] = false;
                paint.run();
            }
        });
        barA.setListener(new ScaleBar.Listener() {
            public void onPick(int i) {
                if (global[0]) g[0] = i;
                else a[0] = i;
            }
        });
        barP.setListener(new ScaleBar.Listener() {
            public void onPick(int i) {
                p[0] = i;
            }
        });
        root.findViewById(R.id.scale_done).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                d.dismiss();
                commitScale(apple, aa, value, global[0], g[0], a[0], p[0]);
            }
        });
        paint.run();
        d.show();
    }

    private static void mark(Button b, boolean on) {
        b.setBackgroundResource(on ? R.drawable.co_bt_title : R.drawable.co_btn_title_bg_disable);
        b.setTextColor(on ? 0xFFB6C1C8 : 0x59B6C1C8);
    }

    private void commitScale(final Epp.Switch apple, final Epp.Switch aa, final TextView value,
            boolean nowGlobal, int nowG, int nowA, int nowP) {
        final boolean wasGlobal = scaleGlobal();
        final int wasCar = wasGlobal ? step(settings.get("scale_global"), apple) : step(settings.get(apple.key), apple);
        final int wasAa = wasGlobal ? step(settings.get("scale_global"), apple) : step(settings.get(aa.key), aa);
        final int nowCar = nowGlobal ? nowG : nowP;
        final int nowAa = nowGlobal ? nowG : nowA;
        final String oldMode = settings.get("scale_mode"), oldG = settings.get("scale_global");
        final String oldP = settings.get(apple.key), oldA = settings.get(aa.key);
        settings.put("scale_mode", nowGlobal ? "0" : "1");
        settings.put("scale_global", String.valueOf(nowG));
        settings.put(apple.key, String.valueOf(nowP));
        settings.put(aa.key, String.valueOf(nowA));
        value.setText(scaleText(apple, aa));
        busy = true;
        new Thread(new Runnable() {
            public void run() {
                final boolean saved = Epp.write(MainActivity.this, settings);
                runOnUiThread(new Runnable() {
                    public void run() {
                        busy = false;
                        if (!saved) {
                            restore(apple.key, oldP);
                            restore(aa.key, oldA);
                            restore("scale_mode", oldMode);
                            restore("scale_global", oldG);
                            showRows();
                            toast(getString(R.string.failed));
                            return;
                        }
                        // CarPlay reads its size once, when DiPO's process starts: the same head unit restart as applies=restart
                        if (nowCar != wasCar || nowAa != wasAa) askRestart(getString(R.string.scale_title));
                    }
                });
            }
        }).start();
    }

    private void restore(String key, String old) {
        if (old == null) settings.remove(key);
        else settings.put(key, old);
    }

    private static int icon(String v) {
        return "1".equals(v) ? R.drawable.ic_checkbox_on : R.drawable.ic_checkbox_off;
    }

    private void toggle(String key, String title, String applies, final ImageView check) {
        final String old = settings.get(key), want = "1".equals(old) ? "0" : "1";
        check.setImageResource(icon(want));
        save(key, old, want, title, applies);
    }

    private void choose(final Epp.Switch w, final TextView value) {
        final String old = settings.get(w.key);
        final int cur = Integer.parseInt(old);
        new AlertDialog.Builder(this)
                .setTitle(w.name)
                .setSingleChoiceItems(w.choices, cur < w.choices.length ? cur : 0, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        d.dismiss();
                        if (which == cur || busy) return;
                        value.setText(w.choices[which]);
                        save(w.key, old, String.valueOf(which), w.name, w.applies);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** writes the setting off the UI thread; the rows go back when it could not be saved (they may be new ones by then) */
    private void save(final String key, final String old, final String want, final String title, final String applies) {
        busy = true;
        settings.put(key, want);
        new Thread(new Runnable() {
            public void run() {
                boolean ok = Epp.write(MainActivity.this, settings);
                if (ok && Epp.LOGGING.equals(key)) ok = Epp.setLogging("1".equals(want));
                final boolean saved = ok;
                runOnUiThread(new Runnable() {
                    public void run() {
                        busy = false;
                        if (!saved) {
                            settings.put(key, old);
                            showRows();
                            toast(getString(R.string.failed));
                            return;
                        }
                        showLogStatus();
                        if ("now".equals(applies)) toast(getString(R.string.applied));
                        else if ("connect".equals(applies)) toast(getString(R.string.applies_connect));
                        else askRestart(title);
                    }
                });
            }
        }).start();
    }

    /** A switch is read once, when the app it changes starts: offer the restart now. */
    private void askRestart(String title) {
        if (isFinishing() || isDestroyed()) return; // closed while the change was being saved
        new AlertDialog.Builder(this)
                .setTitle(R.string.restart_title)
                .setMessage(getString(R.string.restart_msg, title))
                .setPositiveButton(R.string.restart_now, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            public void run() {
                                Epp.reboot();
                            }
                        }).start();
                    }
                })
                .setNegativeButton(R.string.later, null)
                .show();
    }

    /** The line under Record Logs and its two buttons. The files are counted off the UI thread: there can be hundreds. */
    private void showLogStatus() {
        if (copying || deleting) {
            logStatus(getString(copying ? R.string.exporting : R.string.deleting), false);
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                File[] files = Epp.logsDir(MainActivity.this).listFiles();
                long size = 0, newest = 0;
                int n = 0;
                if (files != null)
                    for (File x : files) {
                        if (!x.getName().startsWith("seg-")) continue;
                        n++;
                        size += x.length();
                        newest = Math.max(newest, x.lastModified());
                    }
                final boolean any = n > 0;
                final String text = !any ? getString(R.string.logs_none)
                        : getResources().getQuantityString(R.plurals.logs_size, n, mb(size), n,
                                new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(new Date(newest)));
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (!copying && !deleting) logStatus(text, any);
                    }
                });
            }
        }).start();
    }

    private void logStatus(String text, boolean buttons) {
        ((TextView) findViewById(R.id.log_status)).setText(text);
        findViewById(R.id.btn_export).setEnabled(buttons);
        findViewById(R.id.btn_delete).setEnabled(buttons);
    }

    /** Copies the logs in the background; the switches stay usable meanwhile. */
    private void exportLogs() {
        if (copying || deleting) return;
        copying = true;
        showLogStatus();
        new Thread(new Runnable() {
            public void run() {
                final boolean usb = Epp.usb() != null;
                final String name = usb ? Epp.export(MainActivity.this,
                        new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date())) : null;
                runOnUiThread(new Runnable() {
                    public void run() {
                        copying = false;
                        toast(!usb ? getString(R.string.no_usb)
                                : name == null ? getString(R.string.export_failed) : getString(R.string.exported, name));
                        if (shown != null) shown.showLogStatus();
                    }
                });
            }
        }).start();
    }

    private void askDelete() {
        if (busy) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_title)
                .setMessage(R.string.delete_msg)
                .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        deleteLogs();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void deleteLogs() {
        busy = deleting = true;
        showLogStatus();
        new Thread(new Runnable() {
            public void run() {
                final boolean ok = Epp.deleteLogs(MainActivity.this, Epp.on(settings, Epp.LOGGING));
                runOnUiThread(new Runnable() {
                    public void run() {
                        busy = deleting = false;
                        toast(getString(ok ? R.string.deleted : R.string.delete_failed));
                        if (shown != null) shown.showLogStatus();
                    }
                });
            }
        }).start();
    }

    private static String mb(long bytes) {
        return bytes < 1048576 ? (bytes / 1024) + " KB" : String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
