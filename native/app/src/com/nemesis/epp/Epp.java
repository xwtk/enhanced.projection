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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * EPP's settings and logs. /data/nemesis/epp/settings holds one key=0|1 (a choice switch: key=index) per line, readable by every
 * app the feature packages and add-ons patch, written as root through `nemesis root -c`. Which keys
 * there are comes from /data/nemesis/epp/switches (each installed feature package's and add-on's). The
 * logger service writes /data/nemesis/epp/logs.
 */
final class Epp {
    static final String DIR = "/data/nemesis/epp";
    static final String SETTINGS = DIR + "/settings";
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
     * The app shows one row per file; the setting itself is <key>=0|1 in the settings file, or the index of
     * one of its choices when it has choices.
     */
    static final class Switch implements Comparable<Switch> {
        String key, name, summary, pkg = "", applies = "restart", state, loadsIn, status, logTags = "", logMatch;
        String def = "0", ui, role;
        String[] choices;

        /** the label of a choice switch's value (its first choice for one out of range) */
        String label(String v) {
            int i = v.length() < 3 ? Integer.parseInt(v) : 0;
            return choices[i < choices.length ? i : 0];
        }

        /** the value its package uses: with Custom Scaling on one size, scale_global for both phones */
        String value(Map<String, String> m) {
            String g = m.get("scale_global");
            String v = "scale".equals(ui) && g != null && "0".equals(m.get("scale_mode")) ? g : m.get(key);
            return v == null ? def : v;
        }

        /** its choice in m by number; the default when that is not one of them */
        int step(String v) {
            int d = def.matches("[0-9]{1,2}") ? Integer.parseInt(def) : 0;
            int i = v != null && v.matches("[0-9]{1,2}") ? Integer.parseInt(v) : d;
            return i < choices.length ? i : d < choices.length ? d : 0;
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
    static List<Switch> switches(Context c) {
        List<Switch> out = new ArrayList<Switch>();
        if (preview()) {
            out.add(sw("tbt", "Turn-by-Turn Navigation Projection", "Directions from CarPlay and Android Auto on the cluster and the HUD.",
                    "1", "projection.turn-by-turn", "restart", null, null, null, null));
            Switch u = sw("tbt_units", "Turn-by-Turn Navigation Units", "Distances on the cluster and the HUD.",
                    "0", "projection.turn-by-turn", "restart", null, null, null, null);
            u.choices = new String[]{"Follow the Car", "Kilometres", "Miles"};
            out.add(u);
            out.add(sw("ev_routing", "EV Routing", "Battery level, range and charging stops in Apple Maps.",
                    "1", "projection.ev-routing", "restart", "egmp-carplay-ev-routing", "Iap2", "CarPlayEV", null));
            out.add(sw("carplay_ultra", "CarPlay Ultra", "Climate controls, the vehicle panel and themes in CarPlay. Needs iOS 26 or later."
                    + "\nBased on LIVI by Lasse Heitgres (https://github.com/f-io/LIVI)",
                    "1", "projection.carplay-ultra", "restart", "cp-climate", "DiPO", null, "CarPlay Ultra"));
            String[] steps = {"70%", "80%", "90%", "100%", "110%", "120%", "130%"};
            Switch apple = sw("carplay_scale", "CarPlay Scale", "How large CarPlay draws.",
                    "3", "projection.carplay-aa", "restart", null, null, null, null);
            apple.choices = steps;
            apple.ui = "scale";
            apple.role = "apple";
            Switch android = sw("aa_scale", "Android Auto Scale", "How large Android Auto draws.",
                    "3", "projection.carplay-aa", "restart", null, null, null, null);
            android.choices = steps;
            android.ui = "scale";
            android.role = "android";
            out.add(apple);
            out.add(android);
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

    private static Switch sw(String key, String name, String sum, String def, String pkg, String applies, String state,
            String loadsIn, String tags, String match) {
        Switch w = new Switch();
        w.key = key;
        w.name = name;
        w.summary = sum;
        w.def = def;
        w.pkg = pkg;
        w.applies = applies;
        w.state = state;
        w.loadsIn = loadsIn;
        w.logTags = tags == null ? "" : tags;
        w.logMatch = match;
        return w;
    }

    /** a switch file; null when it has no usable key or name */
    static Switch parse(String key, String text) {
        if (!key.matches("[a-z0-9_]+") || LOGGING.equals(key)) return null;
        Switch w = new Switch();
        w.key = key;
        String credit = null;
        for (String l : text.split("\n")) {
            int eq = l.indexOf('=');
            if (eq <= 0 || l.trim().startsWith("#")) continue;
            String k = l.substring(0, eq).trim(), v = l.substring(eq + 1).trim();
            if (k.equals("name")) w.name = v;
            else if (k.equals("summary")) w.summary = v;
            else if (k.equals("default")) w.def = value(v);
            else if (k.equals("choices")) w.choices = v.matches("\\|*") ? null : v.split("\\|");
            else if (k.equals("package")) w.pkg = v;
            else if (k.equals("applies")) w.applies = v;
            else if (k.equals("state")) w.state = v.length() == 0 ? null : v;
            else if (k.equals("loads-in")) w.loadsIn = v.length() == 0 ? null : v;
            else if (k.equals("status")) w.status = v.length() == 0 ? null : v;
            else if (k.equals("log-tags")) w.logTags = v;
            else if (k.equals("log-match")) w.logMatch = v.length() == 0 ? null : v;
            else if (k.equals("credit")) credit = v.length() == 0 ? null : v;
            else if (k.equals("ui")) w.ui = v;
            else if (k.equals("role")) w.role = v;
        }
        if (w.name == null || w.name.length() == 0) return null;
        if (w.choices == null && !"1".equals(w.def)) w.def = "0";
        if (w.summary == null) w.summary = "";
        if (credit != null) w.summary = w.summary.length() == 0 ? credit : w.summary + "\n" + credit;
        return w;
    }

    private Epp() {}

    /** Without NEMESIS (a phone or emulator) the screen still works, on a copy in the app's own folder. */
    static boolean preview() {
        return !new File(NEMESIS).isFile();
    }

    static File settingsFile(Context c) {
        return preview() ? new File(c.getFilesDir(), "settings") : new File(SETTINGS);
    }

    static File logsDir(Context c) {
        return preview() ? new File(c.getFilesDir(), "logs") : new File(LOGS);
    }

    /**
     * The settings: each switch's default, then what the file says. Keys of switches not registered now
     * (an add-on removed, or not installed yet) are kept, so its setting comes back with it.
     */
    static Map<String, String> read(Context c, List<Switch> sw) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put(LOGGING, "0");
        for (Switch w : sw) m.put(w.key, w.def);
        String text = readText(settingsFile(c));
        for (String l : text.split("\n")) {
            int eq = l.indexOf('=');
            String k = eq > 0 ? l.substring(0, eq).trim() : "";
            if (k.matches("[a-z0-9_]+")) m.put(k, value(l.substring(eq + 1).trim()));
        }
        return m;
    }

    /** a setting as the file keeps it: a small number (it goes into a root shell command), else 0 */
    static String value(String v) {
        return v.matches("[0-9]{1,2}") ? v : "0";
    }

    /** a 0|1 switch's state */
    static boolean on(Map<String, String> m, String key) {
        return "1".equals(m.get(key));
    }

    /** Saves every key (so the file always has all of them, each switch's default included). True when saved. */
    static boolean write(Context c, Map<String, String> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        if (preview()) {
            try {
                File f = settingsFile(c);
                f.getParentFile().mkdirs();
                FileOutputStream out = new FileOutputStream(f);
                out.write(sb.toString().getBytes("UTF-8"));
                out.close();
                return true;
            } catch (Exception e) {
                return false;
            }
        }
        for (String cmd : saveCommands(m)) if (root(cmd) != 0) return false;
        return true;
    }

    /** NEMESIS's root daemon refuses an argument over 768 bytes (SU_MAX_ARG). */
    static final int ROOT_MAX = 700;

    /** The root commands that save m, each within ROOT_MAX; the last one's rename puts the whole file in place. */
    static List<String> saveCommands(Map<String, String> m) {
        // a name of its own: a save given up on may still run later, next to this one
        String tmp = SETTINGS + ".tmp" + System.nanoTime();
        // the unit's shell has no printf: one echo per line
        List<String> steps = new ArrayList<String>();
        for (Map.Entry<String, String> e : m.entrySet())
            steps.add("echo " + e.getKey() + "=" + value(e.getValue()) + " >> " + tmp);
        steps.add("chmod 644 " + tmp + " && mv " + tmp + " " + SETTINGS);
        List<String> out = new ArrayList<String>();
        String cmd = "mkdir -p " + DIR + " && chmod 755 " + DIR + " && rm -f " + tmp;
        for (String s : steps) {
            if (cmd.length() + 4 + s.length() > ROOT_MAX) {
                out.add(cmd);
                cmd = s;
            } else cmd += " && " + s;
        }
        out.add(cmd);
        return out;
    }

    /** The logger service follows the switch at once (it reads the switch when it starts). */
    static boolean setLogging(boolean on) {
        if (preview()) return true;
        return on ? root(NEMESIS + " service start " + SERVICE) == 0 : stopLogger();
    }

    /** NEMESIS stops the logger's shell; its logcat pipes go with logger.sh stop */
    static boolean stopLogger() {
        return root(NEMESIS + " service stop " + SERVICE + "; sh " + LOGGER + " stop") == 0;
    }

    /** Restarts the head unit, as NEMESIS's own Reboot does. */
    static boolean reboot() {
        return !preview() && root(NEMESIS + " reboot") == 0;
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

    /** differs at every start of the head unit */
    static String boot() {
        String id = readText(new File("/proc/sys/kernel/random/boot_id")).trim();
        return id.length() > 0 ? id : String.valueOf(System.nanoTime());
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
    static boolean deleteLogs(Context c, boolean loggingOn) {
        if (preview()) {
            File[] f = logsDir(c).listFiles();
            if (f != null) for (File x : f) x.delete();
            deletions++;
            return true;
        }
        if (loggingOn) stopLogger();
        int r = root("rm -f " + LOGS + "/seg-* " + LOGS + "/seq");
        deletions++;
        if (loggingOn) root(NEMESIS + " service start " + SERVICE);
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
