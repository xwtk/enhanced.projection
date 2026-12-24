#!/usr/bin/env python3
"""EPP's settings between its page in NEMESIS Manager (NEMESIS.data, [setting.N]) and /data/nemesis/epp/settings, which the
features read: scripts/settings.sh and scripts/post.sh, run by mksh as on the head unit.
Usage: check_settings.py   (needs mksh)"""
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SIZES = "70%|80%|90%|100%|110%|120%|130%"
# As the feature packages register them (their scripts/post.sh)
SWITCHES = {
    "tbt": ("1", None),
    "tbt_units": ("0", "Follow the Car|Kilometres|Miles"),
    "tbt_roundabouts": ("0", "Follow the Car|Anticlockwise|Clockwise"),
    "tbt_offset": ("0", "Off|-50 ft|-25 ft|+25 ft|+50 ft"),
    "projection_net": ("0", "Auto|Built-in|External adapter"),
    "ev_routing": ("1", None),
    "carplay_ultra": ("1", None),
    "carplay_scale": ("3", SIZES),
    "aa_scale": ("3", SIZES),
}
DEFAULTS = {k: "100" if k.endswith("_scale") else d for k, (d, _) in SWITCHES.items()}


def declared():
    """key -> its lines, from NEMESIS.data"""
    out, now = {}, None
    for line in (ROOT / "NEMESIS.data").read_text(encoding="utf-8").splitlines():
        if line.startswith("["):
            now = {} if line.startswith("[setting.") else None
        elif now is not None and "=" in line and not line.startswith((";", "#")):
            k, v = line.split("=", 1)
            now[k] = v
            if k == "key":
                out[v] = now
    return out


class Unit:
    """A head unit's /data/nemesis/epp, with a nemesis that writes down what it is asked and toolbox's ls -l"""

    def __init__(self, d, settings=None, without=(), sizes=SIZES):
        self.d, self.epp = d, d / "epp"
        for sub in ("epp/switches", "epp/logs", "bin", "pkg/svc", "pkg/scripts"):
            (d / sub).mkdir(parents=True)
        for k, (default, choices) in SWITCHES.items():
            if k not in without:
                c = sizes if k.endswith("_scale") else choices
                (self.epp / "switches" / k).write_text("name=x\ndefault=%s\n%s" % (default, "choices=%s\n" % c if c else ""))
        if settings is not None:
            (self.epp / "settings").write_text(settings)
        for n in ("settings.sh", "post.sh"):
            (d / "pkg/scripts" / n).write_bytes((ROOT / "scripts" / n).read_bytes())
        self.tool("nemesis", 'print -r -- "$*" >> "$EPP_ROOT/../asked"; [ ! -e "$EPP_ROOT/../fail" ]')
        self.tool("ls", 'cat "$EPP_ROOT/../ls" 2>/dev/null')
        self.tool("sh", 'exec mksh "$@"')
        (d / "pkg/svc/logger.sh").write_text('print -r -- "logger.sh $*" >> "$EPP_ROOT/../asked"\n')

    def tool(self, name, body):
        p = self.d / "bin" / name
        p.write_text("#!/usr/bin/env mksh\n%s\n" % body)
        p.chmod(0o755)

    def run(self, script, *args):
        env = dict(os.environ, EPP_ROOT=str(self.epp), PATH="%s:%s" % (self.d / "bin", os.environ["PATH"]))
        return subprocess.run(["mksh", "./scripts/" + script, *args], cwd=self.d / "pkg", env=env, capture_output=True, text=True)

    def read(self):
        before = self.file() if (self.epp / "settings").exists() else None
        r = self.run("settings.sh", "", "")  # as NEMESIS does
        assert r.returncode == 0 and not r.stderr, r
        assert before is None or self.file() == before
        return dict(l.split("=", 1) for l in r.stdout.splitlines())

    def set(self, key, value, rc=0):
        r = self.run("settings.sh", key, value)
        assert r.returncode == rc and not r.stderr, r
        return r.stdout.strip()

    def file(self):
        return dict(l.split("=", 1) for l in (self.epp / "settings").read_text().splitlines())

    def asked(self):
        p = self.d / "asked"
        t = p.read_text().splitlines() if p.exists() else []
        p.unlink(missing_ok=True)
        return t


def main():
    page = declared()
    n = 0
    with tempfile.TemporaryDirectory() as tmp:
        def unit(*a, **k):
            nonlocal n
            n += 1
            return Unit(Path(tmp) / str(n), *a, **k)

        # Nothing set yet: every default, and the page declares the same ones, and nothing that is not printed
        u = unit()
        got = u.read()
        assert {k: got[k] for k in SWITCHES} == DEFAULTS, got
        assert set(got) == set(page), set(got) ^ set(page)
        for k in SWITCHES:
            p = page[k]
            assert p["applies"] == "restart", k
            if p["type"] == "choice":
                assert p["choices"] == "|".join("%d:%s" % c for c in enumerate(SWITCHES[k][1].split("|"))), k
                assert DEFAULTS[k] == "0", k
            else:
                assert p["default"] == DEFAULTS[k], k
            if p["type"] == "slider":
                assert ["%d%%" % v for v in range(int(p["min"]), int(p["max"]) + 1, int(p["step"]))] == SIZES.split("|"), k
        assert got["logging"] == "0" and got["recorded"] == "No logs recorded."
        assert got["has_ev_routing"] == got["has_carplay_ultra"] == "1"

        # Every value there is goes into the file and comes back; other lines stay
        u = unit("some_addon=9\nlogging=0")
        for k, (_, choices) in SWITCHES.items():
            values = [c.rstrip("%") for c in choices.split("|")] if k.endswith("_scale") else \
                [str(i) for i in range(len(choices.split("|")) if choices else 2)]
            for i, v in enumerate(values):
                u.set(k, v)
                assert u.file()[k] == str(i) and u.read()[k] == v, (k, v)
        assert u.file()["some_addon"] == "9" and u.file()["logging"] == "0" and len(u.file()) == 11
        assert not u.asked()
        assert (u.epp / "settings").stat().st_mode & 0o777 == 0o644

        # What a feature does not know counts as its default there, so here too
        u = unit("tbt=x\ntbt_units=3\ntbt_offset=\ncarplay_scale=7\naa_scale=12\nev_routing=2\nprojection_net=1")
        assert {k: v for k, v in u.read().items() if k in SWITCHES} == dict(DEFAULTS, projection_net="1")

        # Another list of sizes: the same percent, another number
        u = unit("carplay_scale=2\naa_scale=0\n", sizes="50%|60%|" + SIZES + "|140%|150%")
        assert u.read()["carplay_scale"] == "70" and u.read()["aa_scale"] == "50"
        u.set("aa_scale", "130")
        assert u.file()["aa_scale"] == "8"
        assert u.set("aa_scale", "75", rc=1) == "This size is not available."
        assert u.file()["aa_scale"] == "8"

        # Without the add-ons
        u = unit(without=("ev_routing", "carplay_ultra"))
        got = u.read()
        assert got["has_ev_routing"] == got["has_carplay_ultra"] == "0" and "ev_routing" not in got

        # The logger
        u = unit("logging=0\n")
        u.set("logging", "1")
        assert u.asked() == ["service start enhanced.projection/logger"] and u.file()["logging"] == "1"
        u.set("logging", "0")
        assert u.asked() == ["service stop enhanced.projection/logger", "logger.sh stop"] and u.read()["logging"] == "0"
        (u.d / "fail").touch()
        assert u.set("logging", "1", rc=1) == "The logger could not be started."
        row = "-rw-r--r-- root     root     %8d 2026-12-24 %s %s\n"
        for sizes, want in ((((300, "14:10"),), "0 KB in 1 file, newest 2026-12-24 14:10."),
                            (((8388608, "15:01"), (700000, "14:10")), "8.6 MB in 2 files, newest 2026-12-24 15:01."),
                            (((8388608, "15:01"),) * 40, "320.0 MB in 40 files, newest 2026-12-24 15:01.")):
            (u.d / "ls").write_text("".join(row % (s, t, "seg-%06d.log" % i) for i, (s, t) in enumerate(sizes)) + row % (3, "16:00", "seq"))
            assert u.run("settings.sh", "recorded").stdout.strip() == want == u.read()["recorded"]

        # A file that cannot be written
        u = unit("tbt=1\n")
        (u.epp / "settings.tmp").mkdir()
        assert u.set("tbt", "0", rc=1) == "The change could not be saved."

        # The install: one size for both phones becomes each one's own, and NEMESIS gets what is in use
        for old, want in (("carplay_scale=1\naa_scale=5\nscale_mode=0\nscale_global=4\nx=1\n", ("110", "110")),
                          ("carplay_scale=1\naa_scale=5\nscale_mode=1\nscale_global=4\nx=1\n", ("80", "120")),
                          ("carplay_scale=1\naa_scale=5\nscale_global=4\nx=1", ("80", "120")),
                          ("carplay_scale=1\naa_scale=5\nscale_mode=0\nx=1", ("80", "120")),
                          ("scale_mode=0\nscale_global=6\nx=1", ("130", "130")),
                          ("carplay_scale=1\naa_scale=5\nx=1", ("80", "120"))):
            u = unit(old)
            r = u.run("post.sh")
            assert r.returncode == 0, r
            got = u.read()
            assert (got["carplay_scale"], got["aa_scale"]) == want, (old, got)
            assert u.file()["x"] == "1" and not {"scale_mode", "scale_global"} & set(u.file()), u.file()
            assert u.asked() == ["setting set enhanced.projection %s %s" % kv for kv in got.items()]
            before = (u.epp / "settings").read_bytes()
            assert u.run("post.sh").returncode == 0 and (u.epp / "settings").read_bytes() == before
        u = unit()
        assert u.run("post.sh").returncode == 0 and u.file() == {"logging": "0"}

        # Status: which settings wait for a restart, of EPP and of an add-on with a page of its own
        u = unit()
        data, tool = u.d / "nemesis", u.d / "pkg/status.sh"
        for p in ("enhanced.projection", "my.addon"):
            (data / "settings").mkdir(parents=True, exist_ok=True)
            (data / "settings" / p).write_text("")
        (u.epp / "switches/my_addon").write_text("name=x\npackage=my.addon\n")
        (u.epp / "switches/other").write_text("name=x\npackage=no.page\n")
        (u.d / "list.enhanced.projection").write_text("busy=0\n[tbt]\ntype=checkbox\ntitle=[x]\nvalue=1\n[aa_scale]\nsummary=pending=1\nvalue=80\n"
                                                      "changed=1\npending=1\n[ev_routing]\nvalue=0\npending=1\n[logging]\nvalue=1\n")
        (u.d / "list.my.addon").write_text("busy=0\n[my_addon]\nvalue=0\npending=1\n")
        u.tool("nemesis", 'case "$1 $2" in "setting list") print -r -- "$3" >> "$EPP_ROOT/../asked"; cat "$EPP_ROOT/../list.$3" ;; esac')
        text = (ROOT / "bin/epp-status.sh").read_text(encoding="utf-8")
        for a, b in (("/system/xbin/nemesis", u.d / "bin/nemesis"), ("/data/nemesis/epp", u.epp), ("/data/nemesis/", "%s/" % data)):
            text = text.replace(a, str(b))
        tool.write_text(text)
        r = subprocess.run(["mksh", str(tool)], env=dict(os.environ, EPP_ROOT=str(u.epp)), capture_output=True, text=True)
        got = r.stdout.splitlines()
        assert r.returncode == 0 and not r.stderr and got[-1] == "end 0", r
        assert [l for l in got if l.startswith("wait")] == ["wait enhanced.projection aa_scale", "wait enhanced.projection ev_routing",
                                                            "wait my.addon my_addon"], got
        assert u.asked() == ["enhanced.projection", "my.addon"]

    # Only what the head unit's shell has
    for f in list((ROOT / "scripts").glob("*.sh")) + [ROOT / "svc/logger.sh", ROOT / "bin/epp-status.sh"]:
        for i, l in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
            code = l.split(" #")[0]
            assert code.lstrip().startswith("#") or not re.search(r"(^|[|;(`]|\$\()\s*(printf|awk|sed|head|tail|tr|wc|cut|stat|find|timeout)\b|\bmv -", code), (f.name, i, l)
    print("ok   settings: %d head units, the page and the file say the same" % n)


if __name__ == "__main__":
    sys.exit(main())
