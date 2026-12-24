package com.nemesis.epp;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The switches and their settings as the app shows them. A change shows at once and is saved off the UI thread, with
 * whatever else changed while an earlier one was being saved. One that could not be saved goes back to what the file holds.
 * There is one of these for the whole app: a save goes on when the screen is closed, and the next screen shows it.
 */
final class Settings {
    private static final String BOOT = ".boot";
    private static Settings one;
    private final Context c;
    /** What changes at the head unit's next start: each switch with the value it had when this one began. */
    private final SharedPreferences waits;
    List<Epp.Switch> switches = Collections.emptyList();
    private Map<String, String> now = Collections.emptyMap(), file = now;
    /** A save is running; and something changed meanwhile. */
    private boolean saving, again;

    static Settings get(Context c) {
        if (one == null) one = new Settings(c.getApplicationContext());
        return one;
    }

    private Settings(Context c) {
        this.c = c;
        waits = c.getSharedPreferences("waits", Context.MODE_PRIVATE);
        String boot = Epp.boot();
        if (!boot.equals(waits.getString(BOOT, null))) waits.edit().clear().putString(BOOT, boot).apply();
    }

    /** Reads them again, unless what is shown is still on its way to the file. */
    void load() {
        if (saving) return;
        switches = Epp.switches(c);
        file = Epp.read(c, switches);
        now = new LinkedHashMap<String, String>(file);
    }

    String get(String key) {
        return now.get(key);
    }

    boolean on(String key) {
        return Epp.on(now, key);
    }

    /** The registered switch of this key, or null. */
    Epp.Switch find(String key) {
        for (Epp.Switch w : switches) if (w.key.equals(key)) return w;
        return null;
    }

    /** The ui=scale switches of CarPlay and Android Auto, for the Custom Scaling page; null without both. */
    Epp.Switch[] scale() {
        Epp.Switch apple = null, android = null;
        for (Epp.Switch w : switches) {
            if (!"scale".equals(w.ui) || w.choices == null) continue;
            if ("apple".equals(w.role)) apple = w;
            else if ("android".equals(w.role)) android = w;
        }
        return apple == null || android == null ? null : new Epp.Switch[]{apple, android};
    }

    int scaleStep(Epp.Switch w) {
        return w.step(w.value(now));
    }

    void setScale(Epp.Switch w, int index) {
        Epp.Switch[] pair = scale();
        int apple = scaleStep(pair[0]), android = scaleStep(pair[1]);
        now.put(pair[0].key, String.valueOf(apple));
        now.put(pair[1].key, String.valueOf(android));
        now.remove("scale_global");
        set("scale_mode", "1", w.key, String.valueOf(index));
    }

    /** key, value, key, value... */
    void set(String... kv) {
        for (int i = 0; i < kv.length; i += 2) now.put(kv[i], kv[i + 1]);
        save();
        MainActivity.update();
    }

    private void save() {
        again = saving;
        if (saving || now.equals(file)) return;
        saving = true;
        final Map<String, String> was = file, want = new LinkedHashMap<String, String>(now);
        new Thread(new Runnable() {
            public void run() {
                boolean logging = Epp.on(want, Epp.LOGGING);
                final boolean ok = Epp.write(c, want) && (logging == Epp.on(was, Epp.LOGGING) || Epp.setLogging(logging));
                MainActivity.HANDLER.post(new Runnable() {
                    public void run() {
                        saved(ok, was, want);
                    }
                });
            }
        }).start();
    }

    private void saved(boolean ok, Map<String, String> was, Map<String, String> want) {
        saving = false;
        if (ok) file = want;
        else {
            load();
            MainActivity.tell(c, c.getString(R.string.failed), true);
        }
        applies(was);
        if (again) save();
        MainActivity.update();
    }

    /** When what was just saved takes effect: most switches are read once, when the app they change starts. */
    private void applies(Map<String, String> was) {
        for (Epp.Switch w : switches) {
            String old = w.value(was);
            if (old.equals(w.value(file)) || "now".equals(w.applies)) continue;
            if ("connect".equals(w.applies)) MainActivity.tell(c, c.getString(R.string.applies_connect, w.name), false);
            else if (!waits.contains(w.key)) waits.edit().putString(w.key, old).apply();
        }
    }

    /** The names of what changes when the head unit restarts. One set back to what it was is not among them. */
    List<String> waiting() {
        List<String> names = new ArrayList<String>();
        boolean scale = scale() != null;
        for (Epp.Switch w : switches) {
            String old = waits.getString(w.key, null);
            if (old == null || old.equals(w.value(file))) continue;
            String name = scale && "scale".equals(w.ui) ? c.getString(R.string.scale_title) : w.name;
            if (!names.contains(name)) names.add(name);
        }
        return names;
    }
}
