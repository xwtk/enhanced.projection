package com.nemesis.epp;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * EPP's settings and logs. The settings are changed on EPP's page in NEMESIS Manager (NEMESIS.data, scripts/settings.sh);
 * this app reads them where the features do, /data/nemesis/epp/settings: a key=0|1 (a choice: key=index) per line. Which
 * switches there are comes from /data/nemesis/epp/switches (each installed feature package's and add-on's). The logger
 * service writes /data/nemesis/epp/logs.
 */
final class Epp {
    static final String DIR = "/data/nemesis/epp";
    static final String SETTINGS = DIR + "/settings";
    /** Where NEMESIS keeps the settings of each package that has a page of them. */
    private static final String OWN = "/data/nemesis/settings/";
    static final String LOGS = DIR + "/logs";
    static final String NEMESIS = "/system/xbin/nemesis";
    static final String SERVICE = "enhanced.projection/logger";
    static final String STATE = DIR + "/state";
    static final String STATUS_TOOL = "/data/nemesis/apps/enhanced.projection/bin/epp-status.sh";
    static final String LOGGER = "/data/nemesis/apps/enhanced.projection/svc/logger.sh";

    static final String SWITCHES = DIR + "/switches";
    static final String LOGGING = "logging";

    /**
     * A switch a feature package or an add-on registered: /data/nemesis/epp/switches/<key>, key=value lines (ADDONS.md).
     * Status has a group per file.
     */
    static final class Switch implements Comparable<Switch> {
        String key, name, pkg = "", def = "0", state, loadsIn, logTags = "", logMatch;
        String[] choices;

        /** the label of a choice switch's value (its first choice for one out of range) */
        String label(String v) {
            int i = v.length() < 3 ? Integer.parseInt(v) : 0;
            return choices[i < choices.length ? i : 0];
        }

        /** EPP's own switches come first, then the add-ons by name */
        boolean own() {
            return "enhanced.projection".equals(pkg);
        }

        public int compareTo(Switch o) {
            if (own() != o.own()) return own() ? -1 : 1;
            return name.compareToIgnoreCase(o.name);
        }
    }

    /** the switches registered now (in preview, a sample of the three EPP knows) */
    static List<Switch> switches() {
        List<Switch> out = new ArrayList<Switch>();
        if (preview()) {
            out.add(sw("tbt", "Turn-by-Turn Navigation Projection", "1", "projection.turn-by-turn"));
            Switch u = sw("tbt_units", "Turn-by-Turn Navigation Units", "0", "projection.turn-by-turn");
            u.choices = new String[]{"Follow the Car", "Kilometres", "Miles"};
            out.add(u);
            Switch ev = sw("ev_routing", "EV Routing", "1", "projection.ev-routing");
            ev.state = "egmp-carplay-ev-routing";
            ev.loadsIn = "Iap2";
            ev.logTags = "CarPlayEV";
            out.add(ev);
            Switch ultra = sw("carplay_ultra", "CarPlay Ultra", "1", "projection.carplay-ultra");
            ultra.state = "cp-climate";
            ultra.loadsIn = "DiPO";
            ultra.logMatch = "CarPlay Ultra";
            out.add(ultra);
        } else {
            File[] f = new File(SWITCHES).listFiles();
            if (f != null)
                for (File x : f) {
                    Switch w = parse(x.getName(), readText(x));
                    if (w != null) out.add(w);
                }
        }
        Collections.sort(out);
        return out;
    }

    private static Switch sw(String key, String name, String def, String pkg) {
        Switch w = new Switch();
        w.key = key;
        w.name = name;
        w.def = def;
        w.pkg = pkg;
        return w;
    }

    /** a switch file; null when it has no usable key or name */
    static Switch parse(String key, String text) {
        if (!key.matches("[a-z0-9_]+") || LOGGING.equals(key)) return null;
        Switch w = new Switch();
        w.key = key;
        for (String l : text.split("\n")) {
            int eq = l.indexOf('=');
            if (eq <= 0 || l.trim().startsWith("#")) continue;
            String k = l.substring(0, eq).trim(), v = l.substring(eq + 1).trim();
            if (k.equals("name")) w.name = v;
            else if (k.equals("default")) w.def = value(v);
            else if (k.equals("choices")) w.choices = v.matches("\\|*") ? null : v.split("\\|");
            else if (k.equals("package")) w.pkg = v;
            else if (k.equals("state")) w.state = v.length() == 0 ? null : v;
            else if (k.equals("loads-in")) w.loadsIn = v.length() == 0 ? null : v;
            else if (k.equals("log-tags")) w.logTags = v;
            else if (k.equals("log-match")) w.logMatch = v.length() == 0 ? null : v;
        }
        if (w.name == null || w.name.length() == 0) return null;
        if (w.choices == null && !"1".equals(w.def)) w.def = "0";
        return w;
    }

    private Epp() {}

    /** Without NEMESIS (a phone or emulator) the app shows an example. */
    static boolean preview() {
        return !new File(NEMESIS).isFile();
    }

    static File logsDir(Context c) {
        return preview() ? new File(c.getFilesDir(), "logs") : new File(LOGS);
    }

    /** The settings: each switch's default, then what the file says, or for an add-on with settings of its own in NEMESIS
     *  Manager (ADDONS.md) what NEMESIS has for it. */
    static Map<String, String> read(List<Switch> sw) {
        Map<String, String> m = new HashMap<String, String>();
        m.put(LOGGING, "0");
        for (Switch w : sw) m.put(w.key, w.def);
        lines(SETTINGS, null, m);
        for (Switch w : sw) if (!w.own()) lines(OWN + w.pkg, w.key, m);
        return m;
    }

    /** Every key=value of a file, or only one key's. */
    private static void lines(String file, String only, Map<String, String> m) {
        for (String l : readText(new File(file)).split("\n")) {
            int eq = l.indexOf('=');
            String k = eq > 0 ? l.substring(0, eq).trim() : "";
            if (only == null ? k.matches("[a-z0-9_]+") : k.equals(only)) m.put(k, value(l.substring(eq + 1).trim()));
        }
    }

    static boolean logging() {
        return on(read(Collections.<Switch>emptyList()), LOGGING);
    }

    /** a setting as the file keeps it: a small number, else 0 */
    static String value(String v) {
        return v.matches("[0-9]{1,2}") ? v : "0";
    }

    /** a 0|1 switch's state */
    static boolean on(Map<String, String> m, String key) {
        return "1".equals(m.get(key));
    }

    /** NEMESIS stops the logger's shell; its logcat pipes go with logger.sh stop */
    static boolean stopLogger() {
        return root(NEMESIS + " service stop " + SERVICE + "; sh " + LOGGER + " stop") == 0;
    }

    /** how long a root command may take; nemesis itself waits 10 s for its daemon */
    static final long ROOT_WAIT_MS = 20000;

    /** a root command, run on a thread of its own: the CLI is root's, so one that hangs can't be killed from here */
    private static final class Root extends Thread {
        final String cmd;
        String out;
        int rc = 1;

        Root(String cmd) {
            this.cmd = cmd;
        }

        @Override
        public void run() {
            try {
                Process p = new ProcessBuilder(NEMESIS, "root", "-c", cmd).redirectErrorStream(true).start();
                String s = drain(p.getInputStream());
                rc = p.waitFor();
                out = s;
            } catch (Exception e) {
                // rc 1, no output
            }
        }

        /** true when it ended within ms (0: however long it takes) */
        boolean done(long ms) {
            start();
            try {
                join(ms);
            } catch (InterruptedException e) {
                // not done then
            }
            return !isAlive();
        }
    }

    static int root(String cmd) {
        return root(cmd, ROOT_WAIT_MS);
    }

    private static int root(String cmd, long ms) {
        Root r = new Root(cmd);
        return r.done(ms) ? r.rc : 1;
    }

    /** A root shell that does what is written to it, for output that goes on. */
    static Process rootShell() throws IOException {
        return new ProcessBuilder(NEMESIS, "root").redirectErrorStream(true).start();
    }

    /** Runs cmd as root and returns what it printed, or null. */
    static String rootOut(String cmd) {
        Root r = new Root(cmd);
        return r.done(ROOT_WAIT_MS) ? r.out : null;
    }

    /** /data/nemesis/epp/state/<name> (what Iap2 and DiPO have loaded), trimmed, or null. */
    static String state(String name) {
        String t = readText(new File(STATE, name)).trim();
        return t.length() == 0 ? null : t;
    }

    static String drain(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toString("UTF-8");
    }

    static String readText(File f) {
        try {
            FileInputStream in = new FileInputStream(f);
            return drain(in);
        } catch (Exception e) {
            return "";
        }
    }

    /** USB drive the head unit mounted, or null. */
    static File usb() {
        File u = new File("/storage/usb0");
        String mounts = readText(new File("/proc/mounts"));
        return u.isDirectory() && (mounts.contains(" /storage/usb0 ") || mounts.contains(" /mnt/media_rw/usb0 ")) ? u : null;
    }

    /** Copies the logs to EPP-logs-<stamp> on the USB drive. Returns that folder's name, or null. */
    static String export(Context c, String stamp) {
        File usb = usb();
        if (usb == null) return null;
        String name = "EPP-logs-" + stamp, dst = usb.getPath() + "/" + name;
        return root(exportCommand(logsDir(c).getPath(), dst), 0) == 0 && new File(dst).isDirectory() ? name : null;
    }

    /** Fails when a file could not be copied. A segment the logger gzips meanwhile is copied as its .gz. */
    static String exportCommand(String logs, String dst) {
        return "mkdir -p " + dst + " && { r=0; for f in " + logs + "/*; do [ -f \"$f\" ] || f=$f.gz; [ -f \"$f\" ] || continue; cp \"$f\" "
                + dst + "/ || cp \"$f.gz\" " + dst + "/ || r=1; done; sync; [ $r = 0 ]; }";
    }

    /** goes up when the logs are deleted: the logger then numbers its files from 1 again */
    static volatile int deletions;

    /** Deletes the logs; a running logger starts a fresh file. */
    static boolean deleteLogs(Context c) {
        if (preview()) {
            File[] f = logsDir(c).listFiles();
            if (f != null) for (File x : f) x.delete();
            deletions++;
            return true;
        }
        boolean on = logging();
        if (on) stopLogger();
        int r = root("rm -f " + LOGS + "/seg-* " + LOGS + "/seq");
        deletions++;
        if (on) root(NEMESIS + " service start " + SERVICE);
        return r == 0;
    }

    /** a short sample segment, so the Logs tab has something to show on an emulator */
    static void previewLog(Context c) {
        File dir = logsDir(c);
        File[] have = dir.listFiles();
        if (have != null && have.length > 0) return;
        dir.mkdirs();
        String[] l = {
                "11-29 21:32:06.500  1127  1127 I PhoneProjection: [ WirelessPhoneProjectionService ] onWiFiConnectivityAP return",
                "11-29 21:32:10.420  1246  1246 I EPP     : egmp-carplay-ev-routing 0.4.3-ioniq6.15.1 loaded in com.tcc.iap2server",
                "11-29 21:32:10.430  1246  1246 I EPP     : [egmp-carplay-ev-routing] CarPlayEV semantic listener registered",
                "11-29 21:32:10.480  1246  1290 D Iap2Service: onSendConnected result 1, mDeviceSerial 00:11:22:33:44:55",
                "11-29 21:32:11.390  1219  1219 I CarPlay_: [ b ] IAP2Listener.connected()",
                "11-29 21:32:11.600  1219  1219 I EPP     : CarPlay Ultra 1.2.2 loaded in com.daudio.app.dipo",
                "11-29 21:32:12.480  1219  1219 I TccCarPlay:  [TccCarPlay] TccCarPlay_Start()",
                "11-29 21:32:12.700  1187  1187 W GalReceiver: no Android Auto phone",
                "11-29 21:32:13.100  1219  2201 E TccCarPlay:  [AirPlay] ### sample error line",
                "11-29 21:32:13.900  1219  2201 I TccCarPlay:  CarPlay Ultra: SETUP reply: enabledFeatures [vehicleStateProtocol]",
                "11-29 21:32:14.010  1219  2201 I TccCarPlay:  [TccCarPlayCBSession] CarPlaySessionStarted!!!",
                "11-29 21:32:14.020  1106  1106 I NemWifiAp: access point up (projection)"};
        try {
            FileOutputStream out = new FileOutputStream(new File(dir, "seg-000001.log"));
            for (String x : l) out.write((x + "\n").getBytes("UTF-8"));
            out.close();
        } catch (Exception e) {
            // no sample then
        }
    }
}
