package com.nemesis.epp;

import android.os.SystemClock;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;

/**
 * Reads the lines of one filter from a log, and whatever is added to it from then on, until it is closed. Runs off the UI
 * thread; the page takes the lines from it when it is ready for them. Live: the head unit's whole log buffer. Recorded:
 * the logger's newest two segments, then what it adds.
 */
final class LogReader implements Runnable {
    /** The page shows the newest ones; scrolled away from the end it also gets what is added, up to MOST in all. */
    static final int MAX_LINES = 600, MOST = 10 * MAX_LINES;
    static final long TAIL_BYTES = 512 * 1024;
    /** Why there are no lines. */
    static final int NOTHING = 0, NONE_RECORDED = 1, UNREADABLE = 2;
    /** How often the logger's files are looked at. */
    private static final int LOOK_MS = 400;
    /** Logcat first brings all that the head unit has kept, some megabytes at most. That is over when less than POUR
     *  bytes came in POUR_MS, and is not waited for longer than POUR_MOST_MS. */
    private static final int POUR = 32 * 1024, POUR_MS = 200, POUR_MOST_MS = 3000;

    enum Filter { ALL, EPP, CARPLAY, AA, ERRORS }

    /** EPP's own tags; each add-on's come from its switch (log-tags, log-match) */
    private final Set<String> epp = set("EPP", "NemWifiAp");
    private final Set<String> eppMatch = set();
    private final Set<String> carplay = set("EPP", "CarPlayEV", "NemWifiAp", "TccCarPlay", "CarPlay_",
            "CarPlayService", "Iap2Service", "Iap2", "iAP2", "Iap2Server", "Iap2SvcManager", "PhoneProjection", "WlcpBridge");
    private final Set<String> aa = set("EPP", "NemWifiAp", "GalReceiver", "GalConnectionSession", "GalReceiverService",
            "GpmNaviTBTManager", "AAProjection", "PhoneProjection");

    /** The logger's folder, or null for the live log. */
    private final File dir;
    private final Filter filter;
    /** Recorded: the segment read last, how far (in plain bytes), and how long its file was then. */
    private String segment;
    private long at, seen;
    private int deletions;

    /** Lines that the page has not taken yet. */
    private final ArrayList<String> rows = new ArrayList<String>();
    /** rows are not what comes after the page's lines, but take their place. */
    private boolean fresh = true;
    /** There were older lines. */
    private boolean cut;
    /** All that was there at the start has been read; and nothing more will come. */
    private boolean whole, ended;
    private boolean closed;
    private int why = NOTHING;
    private Process logcat;
    /** Since when logcat runs, and for ready() how much came until when. */
    private long since, lookedAt;
    private int got, before;

    /** sw: the add-ons' tags (log-tags: "Tag" or "Tag:V", comma or space separated) and text (log-match). */
    LogReader(File dir, Filter filter, List<Epp.Switch> sw) {
        this.dir = dir;
        this.filter = filter;
        for (Epp.Switch w : sw) {
            for (String t : w.logTags.split("[,\\s]+")) {
                int c = t.indexOf(':');
                String tag = c < 0 ? t : t.substring(0, c);
                if (tag.length() > 0) {
                    epp.add(tag);
                    carplay.add(tag);
                }
            }
            if (w.logMatch != null) eppMatch.add(w.logMatch);
        }
    }

    public void run() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
        try {
            if (dir == null) live();
            else follow();
        } catch (IOException e) {
            // Closed, or without root: what came so far stays.
        } catch (InterruptedException e) {
            // Nobody does that.
        } finally {
            synchronized (this) {
                whole = ended = true;
                why = UNREADABLE;
            }
        }
    }

    synchronized void close() {
        closed = true;
        notifyAll();
        if (logcat != null) end(logcat);
    }

    /** False while the log's first lines are still coming in. */
    synchronized boolean ready() {
        if (whole) return true;
        if (logcat == null) return false;
        long now = SystemClock.elapsedRealtime();
        if (now - since > POUR_MOST_MS) return true;
        if (now - lookedAt < POUR_MS) return false;
        boolean over = before > 0 && got - before < POUR;
        lookedAt = now;
        before = got;
        return over;
    }

    /** It stopped by itself. */
    synchronized boolean ended() {
        return ended;
    }

    synchronized boolean cut() {
        return cut;
    }

    synchronized int why() {
        return why;
    }

    /** Puts what came since the last time into lines; trim: and lets go of the oldest ones. False when they stay the same. */
    synchronized boolean into(List<String> lines, boolean trim) {
        if (rows.isEmpty() && (!fresh || lines.isEmpty())) return false;
        if (fresh) lines.clear();
        fresh = false;
        lines.addAll(rows);
        rows.clear();
        if (trim) trim(lines);
        notifyAll();
        return true;
    }

    private synchronized void put(ArrayDeque<String> more) throws InterruptedException {
        // The page takes none while a finger is on it.
        while (!fresh && rows.size() > MOST && !closed) wait();
        rows.addAll(more);
        if (fresh) trim(rows);
    }

    private void trim(List<String> lines) {
        if (lines.size() <= MAX_LINES) return;
        lines.subList(0, lines.size() - MAX_LINES).clear();
        cut = true;
    }

    private void live() throws IOException, InterruptedException {
        // A root shell: a root command only answers once it has ended. The shell's input ends when this side is closed,
        // also when the app dies, and logcat with it.
        Process p = Epp.rootShell();
        synchronized (this) {
            logcat = p;
            since = lookedAt = SystemClock.elapsedRealtime();
            if (closed) end(p);
        }
        p.getOutputStream().write("logcat -v threadtime & read x; kill $!\n".getBytes());
        p.getOutputStream().flush();
        lines(p.getInputStream(), new ArrayDeque<String>());
    }

    private static void end(Process p) {
        try {
            p.getOutputStream().close();
        } catch (IOException e) {
            // It has ended already.
        }
        p.destroy();
    }

    private void follow() throws InterruptedException {
        while (true) {
            int none;
            try {
                none = look() ? NOTHING : NONE_RECORDED;
            } catch (IOException e) { // a segment gzipped or deleted just now: the next look finds it
                none = UNREADABLE;
            }
            synchronized (this) {
                why = none;
                whole = true;
                if (!closed) wait(LOOK_MS);
                if (closed) return;
            }
        }
    }

    /** Reads what the logger has added; false when there are no recorded logs. */
    boolean look() throws IOException, InterruptedException {
        TreeMap<String, File> segs = segments(dir);
        int del = Epp.deletions;
        File now = segment == null ? null : segs.get(segment);
        // The first time, or they were deleted: a new file may have an old one's name.
        if (now == null || del != deletions || !gz(now) && now.length() < at) {
            synchronized (this) {
                rows.clear();
                fresh = true;
                cut = false;
            }
            deletions = del;
            segment = null;
            if (segs.isEmpty()) return false;
            File last = segs.lastEntry().getValue();
            String before = segs.lowerKey(segs.lastKey());
            // without a filter the newest segment's end is enough, once it is long enough
            boolean end = filter == Filter.ALL && !gz(last) && last.length() > TAIL_BYTES;
            segment = end || before == null ? segs.lastKey() : before;
            at = end ? last.length() - TAIL_BYTES : 0;
            seen = -1;
        }
        for (String s : segs.tailMap(segment).keySet()) {
            File f = segs.get(s);
            long len = f.length();
            if (!s.equals(segment)) at = 0;
            else if (len == seen) continue;
            segment = s;
            at += read(f, at);
            seen = len;
        }
        return true;
    }

    /** the segments by number; while one is being gzipped both files are there, and the plain one is whole */
    static TreeMap<String, File> segments(File dir) {
        TreeMap<String, File> m = new TreeMap<String, File>();
        File[] files = dir.listFiles();
        if (files != null)
            for (File x : files) {
                String n = x.getName();
                int dot = n.indexOf('.');
                if (!n.startsWith("seg-") || dot < 0) continue;
                String k = n.substring(4, dot);
                if (!gz(x) || !m.containsKey(k)) m.put(k, x);
            }
        return m;
    }

    private static boolean gz(File f) {
        return f.getName().endsWith(".gz");
    }

    /** Puts the lines from byte `from` on; returns how many bytes of whole lines it went through. */
    private long read(File file, long from) throws IOException, InterruptedException {
        ArrayDeque<String> more = new ArrayDeque<String>();
        long done = 0;
        InputStream in = new FileInputStream(file);
        try {
            if (gz(file)) in = new GZIPInputStream(in, 65536);
            for (long left = from; left > 0; ) {
                long n = in.skip(left);
                if (n <= 0) return 0;
                left -= n;
            }
            done = lines(in, more);
        } catch (IOException e) {
            // a damaged old segment: go on with the next one
            if (!gz(file)) throw e;
        } finally {
            in.close();
        }
        put(more);
        return done;
    }

    /** Goes through in to its end; the live log's lines are put as they come, else they are left in more. */
    private long lines(InputStream in, ArrayDeque<String> more) throws IOException, InterruptedException {
        byte[] b = new byte[65536];
        int have = 0;
        long done = 0;
        for (int n; (n = in.read(b, have, b.length - have)) > 0; ) {
            int start = 0, end = have + n;
            for (int i = have; i < end; i++)
                if (b[i] == '\n') {
                    add(more, new String(b, start, i - start, "UTF-8"));
                    start = i + 1;
                }
            if (start == 0 && end == b.length) start = end; // no line is this long
            have = end - start;
            System.arraycopy(b, start, b, 0, have);
            done += start;
            if (dir != null) continue;
            put(more);
            more.clear();
            synchronized (this) {
                got += n;
            }
        }
        return done;
    }

    private void add(ArrayDeque<String> to, String l) {
        // Between logcat's lines there may be what the shell says.
        if (l.length() == 0 || l.startsWith("-----") || dir == null && level(l) == ' ' || !match(l)) return;
        if (to.size() == MOST) to.removeFirst();
        to.add(l);
    }

    private boolean match(String l) {
        switch (filter) {
            case ERRORS: {
                char level = level(l);
                if (level == 'E' || level == 'F') return true;
                String tag = tag(l);
                return "AndroidRuntime".equals(tag) || "DEBUG".equals(tag);
            }
            case EPP:
                // EPP's and the add-ons' tags, and lines that name an add-on (CarPlay Ultra's native ones are TccCarPlay's)
                if (epp.contains(tag(l))) return true;
                for (String m : eppMatch) if (l.contains(m)) return true;
                return false;
            case CARPLAY:
                return carplay.contains(tag(l));
            case AA:
                return aa.contains(tag(l));
            default:
                return true;
        }
    }

    // threadtime lines have fixed columns: "MM-DD HH:MM:SS.mmm  PID  TID L TAG     : message"

    /** the level letter, or ' ' */
    static char level(String l) {
        return l.length() > 33 && l.charAt(30) == ' ' && l.charAt(32) == ' ' ? l.charAt(31) : ' ';
    }

    static String tag(String l) {
        if (level(l) == ' ') return "";
        int c = l.indexOf(": ", 33);
        if (c < 0) c = l.indexOf(':', 33);
        return (c < 0 ? l.substring(33) : l.substring(33, c)).trim();
    }

    private static Set<String> set(String... s) {
        return new LinkedHashSet<String>(Arrays.asList(s));
    }
}
