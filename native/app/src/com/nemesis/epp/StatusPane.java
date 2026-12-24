package com.nemesis.epp;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Paint;
import android.net.wifi.WifiManager;
import android.os.FileObserver;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Status: each registered switch (each feature package's and add-on's, /data/nemesis/epp/switches) next
 * to what is really in: the mod its runtime reports in /data/nemesis/epp/state, and the facts its own
 * status tool prints. Then the system around it (CarPlay session, processes, patches, services,
 * packages). Collected off the UI thread; what needs root comes from the package's bin/epp-status.sh.
 */
final class StatusPane extends Pane {
    private static final String EPP = "enhanced.projection";
    static final int OK = 0, WARN = 1, BAD = 2, OFF = 3;

    /** one line under a name: label (may be ""), value, level */
    static final class Fact {
        final String label, value;
        final int level;

        Fact(String label, String value, int level) {
            this.label = label;
            this.value = value;
            this.level = level;
        }
    }

    /** everything the page shows, gathered at once */
    static final class Snapshot {
        Map<String, String> settings;
        List<Epp.Switch> switches;
        final Map<String, String> state = new HashMap<String, String>();
        /** what each switch's status tool said, by key */
        final Map<String, List<Fact>> extra = new HashMap<String, List<Fact>>();
        final Map<String, String> pkg = new HashMap<String, String>();
        final Map<String, String> pkgName = new HashMap<String, String>();
        /** by the target's whole path: two may share a file name */
        final Map<String, String> lp = new TreeMap<String, String>();
        final Map<String, String> svc = new HashMap<String, String>();
        /** "package key" of each setting that counts from the next restart on */
        final Set<String> waits = new HashSet<String>();
        final Map<String, Integer> pids = new HashMap<String, Integer>();
        Boolean apUp;
        String wifiProp, btProp, appVersion;
        boolean rootOk, safe;
    }

    /** What is on screen, or null until the first look. */
    private Snapshot last;
    private Rows rows;
    /** Of the facts' labels, to measure them. */
    private Paint pen;
    private String updated = "";
    /** It is being gathered; and once more after that. */
    private boolean loading, again;
    /** A setting was changed in NEMESIS Manager: a moment later, as its service follows it, and once for several. */
    private final Runnable changed = new Runnable() {
        public void run() {
            refresh();
        }
    };
    private final FileObserver settings = new FileObserver(Epp.DIR, FileObserver.MOVED_TO) {
        public void onEvent(int event, String name) {
            if (!Epp.SETTINGS.endsWith("/" + name)) return;
            MainActivity.HANDLER.removeCallbacks(changed);
            MainActivity.HANDLER.postDelayed(changed, 1000);
        }
    };

    StatusPane(MainActivity a) {
        super(a);
    }

    CharSequence title() {
        return a.getString(R.string.tab_status);
    }

    int body() {
        return R.layout.list;
    }

    int bar() {
        return R.layout.status_tools;
    }

    void bind() {
        rows = new Rows(a);
        list = (ListView) view.findViewById(R.id.list);
        list.setAdapter(rows);
        list.setEmptyView(view.findViewById(R.id.empty));
        pen = ((TextView) a.getLayoutInflater().inflate(R.layout.row_fact, null).findViewById(R.id.row_title)).getPaint();
        tools.findViewById(R.id.btn_refresh).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                refresh();
            }
        });
        updated();
    }

    void front(boolean on) {
        if (on) {
            settings.startWatching();
            refresh();
        } else {
            settings.stopWatching();
            MainActivity.HANDLER.removeCallbacks(changed);
        }
    }

    /** The recorded logs are not in the snapshot. */
    void changed() {
        if (last != null) show(last);
    }

    private void updated() {
        // The ring says it the first time.
        ((TextView) tools.findViewById(R.id.status_updated))
                .setText(loading && last != null ? a.getString(R.string.checking) : updated);
        ((Btn) tools.findViewById(R.id.btn_refresh)).usable(!loading);
    }

    private void refresh() {
        again = loading;
        if (loading) return;
        loading = true;
        updated();
        new Thread(new Runnable() {
            public void run() {
                final Snapshot s = Epp.preview() ? preview(a) : collect(a);
                a.runOnUiThread(new Runnable() {
                    public void run() {
                        loading = false;
                        last = s;
                        updated = a.getString(R.string.updated,
                                new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date()));
                        updated();
                        show(s);
                        if (again) refresh();
                    }
                });
            }
        }).start();
    }

    static Snapshot collect(Context c) {
        Snapshot s = new Snapshot();
        s.switches = Epp.switches();
        s.settings = Epp.read(s.switches);
        List<String> names = new ArrayList<String>(Arrays.asList("carplay"));
        for (Epp.Switch w : s.switches) if (w.state != null) names.add(w.state);
        for (String n : names) {
            String v = Epp.state(n);
            if (v != null) s.state.put(n, v);
        }
        String out = Epp.rootOut(Epp.STATUS_TOOL);
        s.rootOk = out != null && out.contains("end ");
        if (out != null) parseTool(s, out);
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses()) s.pids.put(p.processName, p.pid);
        } catch (Exception e) {
            // not shown then
        }
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            s.apUp = (Boolean) WifiManager.class.getMethod("isWifiApEnabled").invoke(wm);
        } catch (Exception e) {
            s.apUp = null;
        }
        // an external USB adapter's hotspot is not the framework's AP; without an adapter package (it writes external-ap)
        // or with built-in Wi-Fi the framework's answer stands
        if (new File("/data/nemesis/epp/external-ap").exists() && new File("/sys/class/net/tether").exists()
                && !new File("/sys/class/net/wlan0").exists()) s.apUp = true;
        s.wifiProp = prop("persist.sys.iap2.wifi");
        s.btProp = prop("persist.sys.iap2.btconnection");
        s.appVersion = version(c);
        return s;
    }

    static void parseTool(Snapshot s, String out) {
        for (String l : out.split("\n")) {
            String[] w = l.trim().split("\\s+");
            if (w.length >= 3 && "pkg".equals(w[0])) {
                s.pkg.put(w[1], w[2]);
                if (w.length > 3) s.pkgName.put(w[1], l.trim().split("\\s+", 4)[3].replace("\"", ""));
            } else if (w.length >= 2 && "safe".equals(w[0])) s.safe = "1".equals(w[1]);
            else if (w.length >= 3 && "lp".equals(w[0])) s.lp.put(w[1], w[2]);
            else if (w.length >= 3 && "svc".equals(w[0])) s.svc.put(w[1], w[2]);
            else if (w.length >= 3 && "wait".equals(w[0])) s.waits.add(w[1] + " " + w[2]);
            else if (w.length >= 4 && "sw".equals(w[0])) { // sw <key> <ok|warn|bad|off> <Label>|<value>
                String rest = l.trim().split("\\s+", 4)[3];
                int bar = rest.indexOf('|');
                if (bar <= 0) continue;
                List<Fact> r = s.extra.get(w[1]);
                if (r == null) s.extra.put(w[1], r = new ArrayList<Fact>());
                r.add(new Fact(rest.substring(0, bar).trim(), rest.substring(bar + 1).trim(), level(w[2])));
            }
        }
    }

    static int level(String x) {
        return "ok".equals(x) ? OK : "warn".equals(x) ? WARN : "bad".equals(x) ? BAD : OFF;
    }

    static String prop(String k) {
        try {
            return (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, k);
        } catch (Exception e) {
            return null;
        }
    }

    private static String version(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** A believable snapshot for the emulator (no NEMESIS): everything on and in, a session up. */
    static Snapshot preview(Context c) {
        Snapshot s = new Snapshot();
        s.switches = Epp.switches();
        s.settings = Epp.read(s.switches);
        long now = System.currentTimeMillis();
        boolean ultra = Epp.on(s.settings, "carplay_ultra");
        s.state.put("egmp-carplay-ev-routing", "loaded 0.4.3-ioniq6.15.1 " + (now - 600000));
        s.state.put("cp-climate", ultra ? "loaded 1.2.2 " + (now - 600000) : "off");
        parseTool(s, "pkg enhanced.projection 3.1.3\npkg wireless.projection 2.0.4\npkg carplay.ev-routing 1.0.0\n"
                + "pkg carplay.ultra 1.0.0\nsvc enhanced.projection/logger running\nsvc wireless.projection/fw running\n"
                + "svc carplay.ultra/fw running\n"
                + "sw ev_routing ok Native Patch|In and active.\n"
                + (ultra ? "sw carplay_ultra ok Native Patch|In and active.\nsw carplay_ultra ok Hotspot Ports|Open (7130-7132, 7134-7135).\n"
                        : "sw carplay_ultra off Native Patch|In, inactive while the mod is off.\nsw carplay_ultra off Hotspot Ports|Closed.\n")
                + "end 0\n");
        for (String t : new String[]{"HKMC_DiPO.odex", "Iap2ServerApp.odex", "Bluetooth.odex", "PhoneProjection.odex",
                "HKMC_GPM.odex", "HKMC_Navi_ExSL.odex", "libCarPlayCore.so", "libiap2session.so", "libiap2client.so"})
            s.lp.put(t, t.endsWith(".odex") ? "mounted" : "farmed");
        s.rootOk = true;
        s.pids.put("com.tcc.iap2server", 1419);
        s.pids.put("com.daudio.app.dipo", 1374);
        s.pids.put("com.daudio.app.phoneprojection", 1261);
        s.pids.put("com.google.android.projection.sink", 1187);
        s.apUp = true;
        s.wifiProp = "t";
        s.btProp = "t";
        s.appVersion = version(c);
        return s;
    }

    // ---- what the rows say ----

    private String t(int id) {
        return a.getString(id);
    }

    private void show(Snapshot s) {
        List<Row> out = new ArrayList<Row>();
        out.add(Row.head(t(R.string.features)));
        for (Epp.Switch w : s.switches) group(out, w.name, feature(s, w));
        group(out, t(R.string.logging), logging(s));
        out.add(Row.head(t(R.string.st_system)));
        group(out, t(R.string.st_carplay), carplay(s));
        group(out, t(R.string.st_patches), patches(s));
        group(out, t(R.string.st_services), services(s));
        group(out, t(R.string.st_packages), packages(s));
        rows.show(out);
    }

    private List<Fact> feature(Snapshot s, Epp.Switch w) {
        List<Fact> r = new ArrayList<Fact>();
        boolean on = on(s, w), waits = waits(s, w);
        String v = w.choices != null ? w.label(s.settings.get(w.key)) : on ? "On" : "Off";
        r.add(waits ? new Fact("", a.getString(R.string.st_waits, v), WARN) : new Fact("", v, on ? OK : OFF));
        if (w.state != null) r.add(mod(s, w.state, on, waits, a.getString(R.string.st_mod, w.loadsIn != null ? w.loadsIn : "Its App"),
                w.loadsIn != null ? w.loadsIn : "The app"));
        if (s.extra.containsKey(w.key)) r.addAll(s.extra.get(w.key));
        return r;
    }

    private List<Fact> logging(Snapshot s) {
        List<Fact> r = new ArrayList<Fact>();
        boolean on = Epp.on(s.settings, Epp.LOGGING);
        r.add(new Fact("", on ? "On" : "Off", on ? OK : OFF));
        String service = s.svc.get(Epp.SERVICE);
        if (service != null) r.add(new Fact(t(R.string.st_service), cap(service) + ".", level(service, on)));
        r.add(new Fact(t(R.string.st_logs), a.recorded.text(), OFF));
        return r;
    }

    private List<Fact> carplay(Snapshot s) {
        List<Fact> r = new ArrayList<Fact>();
        String cp = s.state.get("carplay");
        if (cp != null) {
            boolean on = cp.startsWith("connected");
            r.add(new Fact(t(R.string.st_session), on ? "Connected since " + when(cp) + "."
                    : "Not connected" + (when(cp) != null ? " (last ended " + when(cp) + ")." : "."), on ? OK : OFF));
        }
        if (s.apUp != null) r.add(new Fact(t(R.string.st_projection_ap), s.apUp ? "Up." : "Down.", s.apUp ? OK : WARN));
        r.add(proc(s, "Iap2", "com.tcc.iap2server"));
        r.add(proc(s, "DiPO", "com.daudio.app.dipo"));
        r.add(proc(s, "PhoneProjection", "com.daudio.app.phoneprojection"));
        r.add(proc(s, "Android Auto", "com.google.android.projection.sink"));
        return r;
    }

    private static List<Fact> patches(Snapshot s) {
        List<Fact> r = new ArrayList<Fact>();
        if (!s.rootOk) {
            r.add(unasked(BAD));
            return r;
        }
        int in = 0;
        StringBuilder later = new StringBuilder();
        for (Map.Entry<String, String> e : s.lp.entrySet()) {
            if ("mounted".equals(e.getValue()) || "farmed".equals(e.getValue())) in++;
            else later.append(later.length() > 0 ? ", " : "").append(new File(e.getKey()).getName());
        }
        r.add(new Fact("In Use", in + " of " + s.lp.size() + ".", in == 0 ? BAD : in < s.lp.size() ? WARN : OK));
        if (s.safe) r.add(new Fact("Safe Mode", "On. The patches stay off until it is turned off.", BAD));
        else if (later.length() > 0) r.add(new Fact("After Restart", later + ".", WARN));
        return r;
    }

    private static List<Fact> services(Snapshot s) {
        List<Fact> r = new ArrayList<Fact>();
        for (Map.Entry<String, String> e : new TreeMap<String, String>(s.svc).entrySet())
            if (!e.getKey().equals(Epp.SERVICE)) // under Logging
                r.add(new Fact(serviceName(s, e.getKey()), cap(e.getValue()) + ".", level(e.getValue(), wanted(s, e.getKey()))));
        if (r.isEmpty()) r.add(s.rootOk ? new Fact("", "None registered.", WARN) : unasked(WARN));
        return r;
    }

    private List<Fact> packages(Snapshot s) {
        List<Fact> r = new ArrayList<Fact>();
        String epp = s.pkg.get(EPP);
        r.add(new Fact("EPP", (epp != null ? epp : "?") + " (app " + s.appVersion + ")", OK));
        if (!s.rootOk) r.add(unasked(BAD));
        else {
            r.add(installed(s, "wireless.projection", "Wireless Features"));
            r.add(installed(s, "projection.carplay-aa", "Wireless CarPlay and Improved Android Auto"));
            r.add(installed(s, "projection.wifi-recovery", "Phone Projection after Wi-Fi Use"));
            // the others, once each: a package can have several switches
            Set<String> shown = new HashSet<String>(Arrays.asList("projection.carplay-aa", "projection.wifi-recovery"));
            for (Epp.Switch w : s.switches)
                if (!w.own() && shown.add(w.pkg)) r.add(installed(s, w.pkg, s.pkgName.containsKey(w.pkg) ? s.pkgName.get(w.pkg) : w.name));
        }
        boolean props = "t".equals(s.wifiProp) && "t".equals(s.btProp);
        r.add(new Fact(t(R.string.st_iap2_props),
                props ? "Wireless CarPlay on." : "wifi=" + s.wifiProp + ", bt=" + s.btProp, props ? OK : WARN));
        return r;
    }

    private static Fact unasked(int level) {
        return new Fact("", "Unable to ask NEMESIS.", level);
    }

    /** A name with its facts under it, the values below each other; the dot is the worst one's. */
    private void group(List<Row> out, String name, List<Fact> facts) {
        float wide = 0;
        int worst = OFF;
        for (Fact f : facts) {
            wide = Math.max(wide, pen.measureText(f.label));
            worst = worst(worst, f.level);
        }
        out.add(Row.group(name, worst));
        for (Fact f : facts) {
            int column = f.label.length() == 0 ? 0 : (int) wide + Ui.dp(a, 20);
            out.add(Row.fact(f.label, f.value, f.level, column, f == facts.get(facts.size() - 1)));
        }
    }

    private static int worst(int a, int b) {
        return a == OFF ? b : b == OFF ? a : Math.max(a, b);
    }

    static int color(int level) {
        return level == OK ? R.color.good : level == WARN ? R.color.warn : level == BAD ? R.color.risk : R.color.dim;
    }

    /** a choice is off only when it says so */
    static boolean on(Snapshot s, Epp.Switch w) {
        String v = s.settings.get(w.key);
        return w.choices != null ? !"Off".equalsIgnoreCase(w.label(v)) : "1".equals(v);
    }

    /** it was changed in NEMESIS Manager, on EPP's page or its package's own, and the old value is in use until a restart */
    static boolean waits(Snapshot s, Epp.Switch w) {
        return s.waits.contains(EPP + " " + w.key) || s.waits.contains(w.pkg + " " + w.key);
    }

    /** a service's level: stopped is as it should be while nothing wants it */
    static int level(String st, boolean wanted) {
        return "running".equals(st) ? OK : "failed".equals(st) ? BAD : wanted ? WARN : OFF;
    }

    /** false when every switch of the service's package is off, or on only after a restart: the service stops itself then */
    static boolean wanted(Snapshot s, String service) {
        boolean any = false;
        for (Epp.Switch w : s.switches)
            if (service.startsWith(w.pkg + "/")) {
                if (on(s, w) && !waits(s, w)) return true;
                any = true;
            }
        return !any;
    }

    static Fact installed(Snapshot s, String id, String name) {
        String v = s.pkg.get(id);
        return v == null || "-".equals(v) ? new Fact(name, "Not installed.", BAD) : new Fact(name, v, OK);
    }

    /** the mod's state against its switch: they differ until the app restarts. One that waits says so itself. */
    Fact mod(Snapshot s, String id, boolean on, boolean waits, String label, String app) {
        String v = s.state.get(id);
        boolean due = on && !waits;
        if (v == null) return new Fact(label,
                due ? app + " has not loaded it yet. Restart the head unit if it does not." : "Not loaded.", due ? WARN : OFF);
        if (v.startsWith("loaded")) {
            String[] w = v.split(" ");
            String ver = w.length > 1 ? w[1] : "";
            return on || waits ? new Fact(label, "Loaded " + ver + " (" + when(v) + ").", OK)
                    : new Fact(label, "Loaded " + ver + ". Off after the head unit restarts.", WARN);
        }
        if (v.startsWith("failed")) return new Fact(label, "Failed to load: " + v.substring(6).trim(), BAD);
        if (v.startsWith("starting")) return new Fact(label, "Loading, or stopped while loading.", WARN);
        return due ? new Fact(label, "Not loaded. On after the head unit restarts.", WARN) : new Fact(label, "Not loaded.", OFF);
    }

    Fact proc(Snapshot s, String name, String process) {
        Integer pid = s.pids.get(process);
        return pid == null ? new Fact(name, "Not running.", OFF) : new Fact(name, "Running.", OK);
    }

    /** a service's label: its package's name (EPP, Wireless Features or the add-on's), then the service */
    static String serviceName(Snapshot s, String n) {
        int sl = n.indexOf('/');
        String p = sl < 0 ? n : n.substring(0, sl), svc = sl < 0 ? "" : n.substring(sl + 1);
        String who = EPP.equals(p) ? "EPP" : "wireless.projection".equals(p) ? "Wireless Features" : p;
        for (Epp.Switch w : s.switches) if (w.pkg.equals(p)) who = w.name;
        return who + ("fw".equals(svc) ? " Firewall" : " " + cap(svc));
    }

    /** the time a state line ends with (ms), as HH:mm, or null */
    static String when(String v) {
        String[] w = v.split(" ");
        try {
            long ms = Long.parseLong(w[w.length - 1]);
            return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(ms));
        } catch (Exception e) {
            return null;
        }
    }

    static String cap(String s) {
        return s.length() == 0 ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
