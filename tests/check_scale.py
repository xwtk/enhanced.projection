#!/usr/bin/env python3
"""Exercise actual Settings/Epp scaling and queued preview saves with host Android stubs.
Requires javac/java, no Android SDK or device. All worker coordination uses barriers.
"""
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCES = {
    "android/content/SharedPreferences.java": r"""
package android.content;
public interface SharedPreferences {
    String getString(String key, String fallback);
    boolean contains(String key);
    Editor edit();
    interface Editor {
        Editor clear();
        Editor putString(String key, String value);
        void apply();
    }
}
""",
    "android/content/Context.java": r"""
package android.content;
import java.io.File;
public abstract class Context {
    public static final int MODE_PRIVATE = 0;
    public Context getApplicationContext() { return this; }
    public abstract SharedPreferences getSharedPreferences(String name, int mode);
    public abstract File getFilesDir();
    public String getString(int id, Object... args) { return "string-" + id; }
}
""",
    "com/nemesis/epp/MainActivity.java": r"""
package com.nemesis.epp;
import android.content.Context;
import java.util.concurrent.*;
final class MainActivity {
    static final Handler HANDLER = new Handler();
    static int failures;
    static void update() {}
    static void tell(Context c, String text, boolean error) { if (error) failures++; }
    static final class Handler {
        final BlockingQueue<Runnable> queue = new LinkedBlockingQueue<Runnable>();
        public boolean post(Runnable r) { queue.add(r); return true; }
        Runnable next() throws Exception {
            Runnable r = queue.poll(5, TimeUnit.SECONDS);
            if (r == null) throw new AssertionError("save callback timed out");
            return r;
        }
    }
}
final class R {
    static final class string {
        static final int failed = 1, applies_connect = 2, scale_title = 3;
    }
}
""",
    "com/nemesis/epp/ScaleTest.java": r"""
package com.nemesis.epp;
import android.content.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.*;

public class ScaleTest {
    static final class Prefs implements SharedPreferences {
        final Map<String, String> values = new HashMap<String, String>();
        public String getString(String k, String fallback) {
            return values.containsKey(k) ? values.get(k) : fallback;
        }
        public boolean contains(String k) { return values.containsKey(k); }
        public Editor edit() {
            return new Editor() {
                final Map<String, String> pending = new HashMap<String, String>();
                boolean clear;
                public Editor clear() { clear = true; return this; }
                public Editor putString(String k, String v) { pending.put(k, v); return this; }
                public void apply() { if (clear) values.clear(); values.putAll(pending); }
            };
        }
    }
    static final class Gate {
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        void enter() {
            entered.countDown();
            await(release);
        }
        static void await(CountDownLatch latch) {
            try {
                if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("worker barrier timed out");
            } catch (InterruptedException e) { throw new AssertionError(e); }
        }
    }
    static final class TestContext extends Context {
        final File dir, blocked;
        final Thread ui = Thread.currentThread();
        final Prefs prefs = new Prefs();
        volatile Gate gate;
        volatile boolean fail;
        TestContext(Path root) throws Exception {
            dir = Files.createTempDirectory(root, "case-").toFile();
            blocked = new File(dir, "not-a-directory");
            Files.write(blocked.toPath(), new byte[]{1});
        }
        public SharedPreferences getSharedPreferences(String n, int mode) { return prefs; }
        public File getFilesDir() {
            if (Thread.currentThread() != ui) {
                Gate g = gate;
                if (g != null) g.enter();
                if (fail) return blocked;
            }
            return dir;
        }
    }
    static Settings s;
    static TestContext c;
    static Epp.Switch apple, android;
    static void eq(Object got, Object want) {
        if (!Objects.equals(got, want)) throw new AssertionError("got " + got + ", wanted " + want);
    }
    static void fresh(Path root, String extra, int stops) throws Exception {
        eq(MainActivity.HANDLER.queue.isEmpty(), true);
        c = new TestContext(root);
        Files.write(new File(c.dir, "settings").toPath(),
                ("carplay_scale=1\naa_scale=5\nscale_stops=11\nother_addon=9\n" + extra).getBytes(StandardCharsets.UTF_8));
        Field one = Settings.class.getDeclaredField("one");
        one.setAccessible(true);
        one.set(null, null);
        s = Settings.get(c);
        s.load();
        apple = s.scale()[0];
        android = s.scale()[1];
        if (stops == 11) {
            String[] choices = new String[11];
            for (int i = 0; i < choices.length; i++) choices[i] = "size " + i;
            apple.choices = choices;
            android.choices = choices;
        }
    }
    static Map<String, String> disk() { return Epp.read(c, s.switches); }
    static void effective(int a, int b) { eq(s.scaleStep(apple), a); eq(s.scaleStep(android), b); }
    static void saved(int a, int b) throws Exception {
        MainActivity.HANDLER.next().run();
        effective(a, b);
        Map<String, String> m = disk();
        eq(m.get(apple.key), String.valueOf(a));
        eq(m.get(android.key), String.valueOf(b));
        eq(m.get("scale_mode"), "1");
        eq(m.containsKey("scale_global"), false);
        eq(m.get("scale_stops"), "11");
        eq(m.get("other_addon"), "9");
    }
    public static void main(String[] args) throws Exception {
        if (!Epp.preview()) throw new AssertionError("host-only test: NEMESIS must be absent");
        Path root = Paths.get(args[0]);
        for (int stops : new int[]{7, 11}) {
            // Opening and leaving the page only reads; the legacy file must stay byte-for-byte intact.
            fresh(root, "scale_mode=0\nscale_global=4\n", stops);
            byte[] before = Files.readAllBytes(new File(c.dir, "settings").toPath());
            effective(4, 4);
            eq(s.waiting().isEmpty(), true);
            s.load();
            effective(4, 4);
            eq(Arrays.equals(before, Files.readAllBytes(new File(c.dir, "settings").toPath())), true);
            eq(MainActivity.HANDLER.queue.isEmpty(), true);

            fresh(root, "scale_mode=0\nscale_global=4\n", stops);
            s.setScale(apple, 0);
            effective(0, 4);
            saved(0, 4);
            eq(s.waiting(), Collections.singletonList(c.getString(R.string.scale_title)));
            // Returning both effective sizes to their boot values clears the restart banner.
            s.setScale(apple, 4);
            saved(4, 4);
            eq(s.waiting().isEmpty(), true);
            s.setScale(android, stops - 1);
            saved(4, stops - 1);
            eq(s.waiting(), Collections.singletonList(c.getString(R.string.scale_title)));
            s.setScale(android, 4);
            saved(4, 4);
            eq(s.waiting().isEmpty(), true);

            fresh(root, "scale_mode=0\nscale_global=4\n", stops);
            s.setScale(android, stops - 1);
            saved(4, stops - 1);

            // Removing legacy bookkeeping alone does not change what the head unit will apply.
            fresh(root, "scale_mode=0\nscale_global=4\n", stops);
            s.setScale(apple, 4);
            saved(4, 4);
            eq(s.waiting().isEmpty(), true);

            for (String extra : new String[]{"", "scale_mode=0\n", "scale_mode=1\n",
                    "scale_global=4\n", "scale_mode=1\nscale_global=4\n"}) {
                fresh(root, extra, stops);
                effective(1, 5);
                s.setScale(apple, stops - 1);
                saved(stops - 1, 5);
            }
        }

        // An actual Epp.write failure reloads the old file, including its effective Global values.
        fresh(root, "scale_mode=0\nscale_global=4\n", 7);
        int failures = MainActivity.failures;
        c.fail = true;
        s.setScale(apple, 0);
        effective(0, 4);
        MainActivity.HANDLER.next().run();
        effective(4, 4);
        eq(s.get("scale_mode"), "0");
        eq(s.get("scale_global"), "4");
        eq(s.waiting().isEmpty(), true);
        eq(MainActivity.failures, failures + 1);
        c.fail = false;
        s.setScale(android, 6);
        saved(4, 6);

        // Hold the first write before file access, edit again, then run the real serial callbacks.
        fresh(root, "scale_mode=0\nscale_global=4\n", 11);
        Gate gate = new Gate();
        c.gate = gate;
        s.setScale(apple, 0);
        Gate.await(gate.entered);
        try {
            s.setScale(android, 10);
            s.setScale(apple, 2);
            s.load(); // A reopen during the outstanding save must not discard newer edits.
            effective(2, 10);
            eq(disk().get("scale_mode"), "0");
        } finally {
            c.gate = null;
            gate.release.countDown();
        }
        MainActivity.HANDLER.next().run(); // First completion starts the queued latest snapshot.
        saved(2, 10);
        eq(s.waiting(), Collections.singletonList(c.getString(R.string.scale_title)));
        eq(MainActivity.HANDLER.queue.isEmpty(), true);
        System.out.println("ok   scale: effective values, migration, restart, failure and queued edits");
    }
}
""",
}


def main():
    with tempfile.TemporaryDirectory() as tmp:
        d = Path(tmp)
        sources = []
        for name, text in SOURCES.items():
            path = d / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")
            sources.append(str(path))
        app = ROOT / "native/app/src/com/nemesis/epp"
        subprocess.run(["javac", "-nowarn", "-d", str(d / "cls"), *sources,
                        str(app / "Epp.java"), str(app / "Settings.java")], check=True)
        subprocess.run(["java", "-cp", str(d / "cls"), "com.nemesis.epp.ScaleTest", str(d)], check=True)


if __name__ == "__main__":
    main()
