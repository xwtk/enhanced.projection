#!/usr/bin/env python3
"""The Logs tab's reader (LogReader) and the USB export (Epp.exportCommand), on this computer.
Usage: check_logs.py [android.jar]   (default: the newest platform under $ANDROID_SDK)"""
import glob
import gzip
import os
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SDK = os.environ.get("ANDROID_SDK", "/usr/lib/android-sdk")
JAVA = """package com.nemesis.epp;
import java.io.*;
import java.util.*;
public class LogTest {
    /** stdin: "deleted"; "read <dir> <filter>" prints how many lines, the first and the last; "live <filter>"; "export <dir> <usb>" */
    public static void main(String[] a) throws Exception {
        LogReader r = new LogReader(Arrays.asList(Epp.parse("ev", "name=EV\\nlog-tags=CarEv:I"),
                Epp.parse("ultra", "name=U\\nlog-match=Driver's Ultra")));
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        for (String s; (s = in.readLine()) != null; System.out.flush()) {
            String[] w = s.split(" ");
            if (w[0].equals("deleted")) System.out.println(++Epp.deletions);
            else if (w[0].equals("long")) System.out.println(new LogReader(Arrays.asList(Epp.parse("u",
                    "name=U\\nlog-match=" + String.join("", Collections.nCopies(300, "\\u754c"))))).liveCommand(LogReader.Filter.EPP));
            else if (w[0].equals("export")) System.out.println(Epp.exportCommand(w[1], w[2]));
            else if (w[0].equals("live")) System.out.println(r.liveCommand(LogReader.Filter.valueOf(w[1])));
            else {
                List<String> l = r.recorded(new File(w[1]), LogReader.Filter.valueOf(w[2]));
                System.out.println(l == null ? "none" : l.isEmpty() ? "0" : l.size() + "|" + l.get(0) + "|" + l.get(l.size() - 1));
            }
        }
    }
}
"""


def line(n, level="I", tag="Other", msg="text"):
    return "12-22 10:00:00.%03d %5d %5d %s %-8s: %s %d\n" % (n % 1000, 100, 32000, level, tag, msg, n)


def main():
    jar = sys.argv[1] if len(sys.argv) > 1 else sorted(glob.glob(SDK + "/platforms/android-*/android.jar"))[-1]
    with tempfile.TemporaryDirectory() as d:
        d = Path(d)
        (d / "LogTest.java").write_text(JAVA)
        src = ROOT / "native/app/src/com/nemesis/epp"
        subprocess.run(["javac", "-nowarn", "-cp", jar, "-d", str(d / "cls"), str(d / "LogTest.java"),
                        str(src / "Epp.java"), str(src / "LogReader.java")], check=True)
        p = subprocess.Popen(["java", "-cp", "%s:%s" % (d / "cls", jar), "com.nemesis.epp.LogTest"],
                             stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)

        def ask(*w):
            p.stdin.write(" ".join(map(str, w)) + "\n")
            p.stdin.flush()
            return p.stdout.readline().rstrip("\n")

        logs = d / "logs"
        logs.mkdir()

        def read(f):
            got = ask("read", logs, f).split("|")
            return [got[0]] + [x.split()[-1] for x in got[1:]]

        assert read("ALL") == ["none"]
        # one segment, a line still being written, then its end
        s1 = logs / "seg-000001.log"
        s1.write_text("--------- beginning of /dev/log/main\n" + "".join(map(line, range(5))) + line(5)[:40])
        assert read("ALL") == ["5", "0", "4"]
        s1.write_text(s1.read_text() + line(5)[40:] + line(6))
        assert read("ALL") == ["7", "0", "6"]
        # the filters
        s1.write_text(s1.read_text() + line(7, "E") + line(8, tag="Iap2") + line(9, tag="CarEv") + line(10, "I", "AndroidRuntime")
                      + line(11, tag="GalReceiver") + line(12, msg="Driver's Ultra") + line(13, tag="a: b"))
        assert read("ERRORS") == ["2", "7", "10"]
        assert read("CARPLAY") == ["2", "8", "9"]
        assert read("AA") == ["1", "11", "11"]
        assert read("EPP") == ["2", "9", "12"]
        # rotated: the old one is being gzipped (both there), then only its .gz; nothing twice, nothing lost
        assert read("ALL") == ["14", "0", "13"]
        s2 = logs / "seg-000002.log"
        s1.write_text(s1.read_text() + line(14))
        s2.write_text(line(15))
        gz = logs / "seg-000001.log.gz"
        gz.write_bytes(gzip.compress(s1.read_bytes())[:50])
        assert read("ALL") == ["16", "0", "15"]
        s2.write_text(s2.read_text() + line(16))
        gz.write_bytes(gzip.compress(s1.read_bytes()))
        s1.unlink()
        assert read("ALL") == ["17", "0", "16"]
        # a restart: the lines before it are still there, read from the .gz
        assert read("ERRORS") == ["2", "7", "10"]
        assert read("ALL") == ["17", "0", "16"]
        # a damaged .gz does not stop the newer segment
        gz.write_bytes(gz.read_bytes()[:60])
        assert read("AA") == ["0"] and read("ALL")[-1] == "16"
        # deleted while open: the logger starts again at 1
        for x in logs.iterdir():
            x.unlink()
        assert read("ALL") == ["none"]
        s1.write_text("".join(map(line, range(20, 60))))
        assert read("ALL") == ["40", "20", "59"]
        # the same, but its new first file was there before the next look, and is longer
        s1.write_text("".join(map(line, range(100, 200))))
        ask("deleted")
        assert read("ALL") == ["100", "100", "199"]
        # long: the newest 600, from the segment's end
        s1.write_text("".join(line(n) for n in range(30000)))
        assert read("ERRORS") == ["0"]
        assert read("ALL") == ["600", "29400", "29999"]

        # Live: the filter is logcat's, and grep's for text; a quote in it stays one word
        assert ask("live", "ALL") == "logcat -d -v threadtime -t 700"
        assert ask("live", "ERRORS") == "logcat -d -v threadtime '*:E' AndroidRuntime:V DEBUG:V"
        assert " -s " in ask("live", "CARPLAY") and "'CarEv'" in ask("live", "CARPLAY")
        cmd = ask("live", "EPP")
        assert len(cmd) < 700
        assert ask("long") == "logcat -d -v threadtime -t 3000"  # over 768 bytes, not characters
        out = subprocess.run(["sh", "-c", cmd.replace("logcat -d -v threadtime", "cat " + str(d / "in"))],
                             input=None, capture_output=True, text=True) if (d / "in").write_text(
            line(1) + line(2, msg="Driver's Ultra") + line(3, tag="CarEv")) else None
        assert out.stdout == line(2, msg="Driver's Ultra") + line(3, tag="CarEv"), out

        # the export: every file, a .gz that took a segment's place, and a copy that fails
        for x in logs.iterdir():
            x.unlink()
        for n in "12":
            (logs / ("seg-00000%s.log" % n)).write_text(n)
        usb = d / "usb"
        run = lambda c, **k: subprocess.run(["sh", "-c", c], capture_output=True, **k).returncode
        assert run(ask("export", logs, usb)) == 0
        assert sorted(x.name for x in usb.iterdir()) == ["seg-000001.log", "seg-000002.log"]
        bad = d / "bin"
        bad.mkdir()
        # cp gzips the second segment while the first is copied
        (bad / "cp").write_text('#!/bin/sh\n[ -f "%s/seg-000002.log" ] && mv %s/seg-000002.log %s/seg-000002.log.gz\nexec /bin/cp "$@"\n'
                                % (logs, logs, logs))
        (bad / "cp").chmod(0o755)
        env = dict(os.environ, PATH="%s:%s" % (bad, os.environ["PATH"]))
        assert run(ask("export", logs, d / "usb2"), env=env) == 0
        assert sorted(x.name for x in (d / "usb2").iterdir()) == ["seg-000001.log", "seg-000002.log.gz"]
        (bad / "cp").write_text('#!/bin/sh\ncase $1 in *000001*) exit 1 ;; esac\nexec /bin/cp "$@"\n')
        assert run(ask("export", logs, d / "usb3"), env=env) != 0
        p.stdin.close()
        p.wait()
    print("ok   logs: recorded segments, filters, live commands, USB export")


if __name__ == "__main__":
    main()
