package com.nemesis.epp;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;

/**
 * The lines the Logs tab shows: the newest MAX_LINES of one filter. Live: logcat applies the filter itself, so the
 * whole log buffer is searched. Recorded: the logger's newest two segments, then only what was added since the
 * last read. Used by one load at a time, off the UI thread.
 */
final class LogReader {
    static final int MAX_LINES = 600;
    /** lines asked of logcat without a filter, and with one when its lines are too many for NEMESIS's answer */
    static final int LIVE_ALL = 700, LIVE_CUT = 3000;
    /** NEMESIS keeps the first 512 KB a root command prints; END is missing from an answer it cut */
    static final int ANSWER_MAX = 512 * 1024;
    static final String END = "epp-log-end";
    static final long TAIL_BYTES = 512 * 1024;

    enum Filter { ALL, EPP, CARPLAY, AA, ERRORS }

    /** EPP's own tags; each add-on's come from its switch (log-tags, log-match) */
    private final Set<String> epp = set("EPP", "NemWifiAp");
    private final Set<String> eppMatch = set();
    private final Set<String> carplay = set("EPP", "CarPlayEV", "NemWifiAp", "TccCarPlay", "CarPlay_",
            "CarPlayService", "Iap2Service", "Iap2", "iAP2", "Iap2Server", "Iap2SvcManager", "PhoneProjection", "WlcpBridge");
    private final Set<String> aa = set("EPP", "NemWifiAp", "GalReceiver", "GalConnectionSession", "GalReceiverService",
            "GpmNaviTBTManager", "AAProjection", "PhoneProjection");

    /** Recorded: the lines kept so far, their filter, and the segment read last and how far (in plain bytes) */
    private final ArrayDeque<String> kept = new ArrayDeque<String>();
    private Filter keptFor;
    private String segment;
    private long at;
    private int deletions;

    /** the add-ons' tags (log-tags: "Tag" or "Tag:V", comma or space separated) and text (log-match) */
    LogReader(List<Epp.Switch> sw) {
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

    /** the newest matching lines of the head unit's log, or null when it could not be read */
    List<String> live(Filter f) {
        String out = Epp.rootOut(liveCommand(f) + "; echo " + END);
        if (out != null && !out.endsWith(END + "\n")) {
            if (out.length() < ANSWER_MAX / 4) return null; // an error, not a log
            // cut, and its newest lines are the ones missing: ask for fewer
            out = Epp.rootOut("logcat -d -v threadtime -t " + LIVE_CUT + "; echo " + END);
        }
        if (out == null) return null;
        ArrayDeque<String> q = new ArrayDeque<String>();
        for (String l : out.split("\n")) add(q, l, f);
        return new ArrayList<String>(q);
    }

    /** logcat's own -t counts lines before it filters, so with a filter the whole buffer is asked for */
    String liveCommand(Filter f) {
        StringBuilder sb = new StringBuilder("logcat -d -v threadtime");
        switch (f) {
            case EPP: // its lines go by their text too, whatever their tag
                sb.append(" | grep -F");
                for (String t : epp) sb.append(" -e ").append(quote(t));
                for (String m : eppMatch) sb.append(" -e ").append(quote(m));
                break;
            case CARPLAY:
            case AA:
                sb.append(" -s");
                for (String t : f == Filter.AA ? aa : carplay) sb.append(' ').append(quote(t));
                break;
            case ERRORS:
                sb.append(" '*:E' AndroidRuntime:V DEBUG:V");
                break;
            default:
                sb.append(" -t " + LIVE_ALL);
        }
        // more add-ons than one root command holds: the newest lines, filtered here
        return sb.toString().getBytes(StandardCharsets.UTF_8).length > Epp.ROOT_MAX - 40 ? "logcat -d -v threadtime -t " + LIVE_CUT : sb.toString();
    }

    private static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** the newest matching lines of the recorded logs, or null when there are none in dir */
    List<String> recorded(File dir, Filter f) throws IOException {
        TreeMap<String, File> segs = segments(dir);
        int del = Epp.deletions;
        if (segs.isEmpty() || del != deletions) segment = null; // a new file may have an old one's name
        deletions = del;
        if (segs.isEmpty()) return null;
        File last = segs.lastEntry().getValue(), now = segment == null ? null : segs.get(segment);
        if (f != keptFor || now == null || !gz(now) && now.length() < at) {
            kept.clear();
            keptFor = f;
            String before = segs.lowerKey(segs.lastKey());
            // without a filter the newest segment's end is enough, once it is long enough
            boolean end = f == Filter.ALL && !gz(last) && last.length() > TAIL_BYTES;
            segment = end || before == null ? segs.lastKey() : before;
            at = end ? last.length() - TAIL_BYTES : 0;
        }
        for (String s : segs.tailMap(segment).keySet()) {
            if (!s.equals(segment)) at = 0;
            segment = s;
            at += read(segs.get(s), at, f);
        }
        return new ArrayList<String>(kept);
    }

    /** the newest segment's name, for the line above the log */
    String segment() {
        return "seg-" + segment;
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

    /** adds the matching lines from byte `from` on; returns how many bytes of whole lines it went through */
    private long read(File file, long from, Filter f) throws IOException {
        InputStream in = new FileInputStream(file);
        try {
            if (gz(file)) in = new GZIPInputStream(in, 65536);
            for (long left = from; left > 0; ) {
                long n = in.skip(left);
                if (n <= 0) return 0;
                left -= n;
            }
            byte[] b = new byte[65536];
            int have = 0;
            long done = 0;
            for (int n; (n = in.read(b, have, b.length - have)) > 0; ) {
                int start = 0, end = have + n;
                for (int i = have; i < end; i++)
                    if (b[i] == '\n') {
                        add(kept, new String(b, start, i - start, "UTF-8"), f);
                        start = i + 1;
                    }
                if (start == 0 && end == b.length) start = end; // no line is this long
                have = end - start;
                System.arraycopy(b, start, b, 0, have);
                done += start;
            }
            return done;
        } catch (IOException e) {
            if (gz(file)) return 0; // a damaged old segment: go on with the next one
            throw e;
        } finally {
            in.close();
        }
    }

    private void add(ArrayDeque<String> to, String l, Filter f) {
        if (l.length() == 0 || l.startsWith("-----") || l.equals(END) || !match(l, f)) return;
        if (to.size() == MAX_LINES) to.removeFirst();
        to.add(l);
    }

    boolean match(String l, Filter f) {
        switch (f) {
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
