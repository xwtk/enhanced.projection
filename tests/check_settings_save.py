#!/usr/bin/env python3
"""Runs Epp.saveCommands (the EPP app's settings save) for 1..60 settings: every root command fits NEMESIS's root
daemon (768 bytes an argument), and running them in order leaves exactly the settings given.
Usage: check_settings_save.py [android.jar]   (default: the newest platform under $ANDROID_SDK)"""
import glob
import os
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SDK = os.environ.get("ANDROID_SDK", "/usr/lib/android-sdk")
JAVA = """package com.nemesis.epp;
import java.util.*;
public class SaveTest {
    public static void main(String[] a) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 0; i < Integer.parseInt(a[0]); i++) m.put("some_switch_name_" + i, String.valueOf(i % 7));
        for (String c : Epp.saveCommands(m)) System.out.println(c);
    }
}
"""


def main():
    jar = sys.argv[1] if len(sys.argv) > 1 else sorted(glob.glob(SDK + "/platforms/android-*/android.jar"))[-1]
    with tempfile.TemporaryDirectory() as d:
        d = Path(d)
        (d / "SaveTest.java").write_text(JAVA)
        subprocess.run(["javac", "-nowarn", "-cp", jar, "-d", str(d / "cls"), str(d / "SaveTest.java"),
                        str(ROOT / "native/app/src/com/nemesis/epp/Epp.java")], check=True)
        for n in range(1, 61):
            cmds = subprocess.run(["java", "-cp", os.pathsep.join((str(d / "cls"), jar)), "com.nemesis.epp.SaveTest", str(n)],
                                  check=True, capture_output=True, text=True).stdout.splitlines()
            assert max(map(len, cmds)) <= 768, (n, max(map(len, cmds)))
            home = d / ("run%d" % n)
            for c in cmds:
                subprocess.run(["sh", "-c", c.replace("/data/nemesis/epp", home.as_posix())], check=True)
            want = "".join("some_switch_name_%d=%d\n" % (i, i % 7) for i in range(n))
            got = (home / "settings").read_text()
            assert got == want, (n, got)
            assert not list(home.glob("settings.tmp*"))
    print("ok   settings save: 1..60 settings, every root command within 768 bytes")


if __name__ == "__main__":
    main()
