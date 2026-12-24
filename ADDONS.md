# EPP add-ons

An add-on is its own NEMESIS package that builds on Enhanced Phone Projection (EPP), for example
CarPlay Ultra or EV Routing. It ships and patches its own code with LivePatch, and EPP's app shows its
status and its log lines. For that EPP does not need to know about an add-on in advance.

Settings are changed in NEMESIS Manager (1.18.0 or newer), not in EPP's app. EPP's page there has those of
the feature packages, EV Routing and CarPlay Ultra. Any other add-on has its settings on its own page (below).

EPP 4 has no patches of its own: its features are packages too (`projection.carplay-aa`,
`projection.turn-by-turn`, `projection.wifi-recovery`), and `projection.turn-by-turn` registers its switch
the way an add-on does.

## The package

- `depends=` the feature packages whose output it patches (`projection.carplay-aa@>=1.0.0`, and
  `projection.turn-by-turn@>=1.1.0` if it patches what that one patches), so it ports after them, and
  `!enhanced.projection@<=3.99`. Not EPP 4 itself: an add-on works without it. Its postinstall makes
  `switches/` and `state/` (uid 1000) itself.
- Its LivePatch steps only touch what the feature packages leave alone:
  - A dex step (`engine=dex`) on an app a feature package also patches ports on that package's output, so
    the add-on's delta must not edit a method their deltas edit. Hook from a method they leave stock.
  - An exec step on a library a feature package also patches runs on that package's output, so its tool
    must expect those bytes there.
  - Classes an add-on adds to an app must not be added there by EPP or another add-on. Where two
    add-ons patch the same app, each needs its own class names (a mod runtime included).
  - Where an add-on needs to run after a method EPP edits, it hooks the first method that runs after
    it instead (for example `Iap2Service.onBind` and `onStartCommand` after `onCreate`).
- A native patch should find its sites in the unit's own build (symbols, byte windows, checked bytes) and
  leave the library as it is where it can't, rather than ship one build's patched file.
- Its postinstall registers its switch (below). Its postuninstall removes that file.
- Its patched code reads its switch once, when the app it loads in starts (below), not on a timer.

## Settings of its own

An add-on declares its settings in its own `NEMESIS.data`, and NEMESIS Manager shows them on the add-on's page:

```ini
[setting.0]
key=my_addon
type=checkbox
title=My Add-on
default=1
applies=restart
```

NEMESIS checks and keeps the value in `/data/nemesis/settings/<package id>`, `key=value` per line, readable by
every app. The add-on's code reads it there. With `applies=restart` the Manager offers the restart, and EPP's
Status tab says that the new value waits for it. All that a package can declare: `examples/package-settings` in
the NEMESIS repository.

For EPP's Status tab, give the switch file (below) the same key and `package=<package id>`. A setting with
choices has their index as the word of each: `choices=0:Off|1:Low|2:High`.

## Settings on EPP's page

`[setting.N]` in EPP's `NEMESIS.data`: a fixed list, so a new switch of a feature package needs a line there, a
key in `scripts/settings.sh`, and the version that brings the switch in EPP's `depends=`. The features read
`/data/nemesis/epp/settings`. `scripts/settings.sh` keeps that file and the page the same: it writes each change
to the file, and gives the page what is in the file when it opens. EV Routing and CarPlay Ultra show only while
their switch files are there.

The file outlives an uninstall of EPP or of the package, so a choice comes back with it.

## Reading a switch

This is how the features on EPP's page do it. An add-on with settings of its own reads its own file in the
same way. Read `settings` once per process, the first time the code asks, and keep the answer: a line `<key>=0`
means off; anything else, a missing line or a missing file means the switch's `default`. In smali, a
static boolean in a class the add-on adds, set in its `<clinit>` (`projection.turn-by-turn`'s
`epp/Gate.tbt()Z` is one, built from `native/gate/Gate.java`), and a call to it first in each method
the switch turns off. Each app has its own copy of the class, so name it after the add-on.

A switch with `choices` stores the chosen one's index instead (`tbt_units=2`: the third choice); its
code treats `0`, an index it does not know and a missing line as the first choice (`epp/Gate.units(I)I`).
The two scales store the index of one of their sizes; EPP's page has them in percent.

## /data/nemesis/epp

| Path | Who writes it | What it holds |
|------|---------------|---------------|
| `settings` | EPP's `scripts/settings.sh` (root) | `key=0|1` per line (`key=<index>` for a switch with choices). A missing key means the switch's default. Readable by every app. |
| `switches/<key>` | EPP's and each add-on's postinstall | One file per switch (below). |
| `state/<name>` | The add-on's code in the app it loads in (uid system) | What it did, for the Status tab (below). |
| `logs/` | EPP's logger service | Recorded log segments (`seg-NNNNNN.log`, older ones gzipped). |
| `external-ap` | A USB Wi-Fi adapter package's root service | The adapter's hotspot for wireless CarPlay (below). |

## USB Wi-Fi adapters

A package that runs a USB Wi-Fi adapter needs no switch or patch here. It either makes the adapter the car's own `wlan0`,
or names it `tether`, runs its own hotspot and writes that hotspot's name and passphrase to `external-ap`. CarPlay takes
any other interface name for a wired connection. The steps and the file's format are in
[`projection.carplay-aa`'s README](https://github.com/xwtk/projection.carplay-aa#external-usb-wi-fi).

## The switch file

`/data/nemesis/epp/switches/<key>`, where `<key>` is the setting's name (`a-z`, `0-9`, `_`), with
`key=value` lines:

| Key | Required | Meaning |
|-----|----------|---------|
| `name` | Yes | Its name on the Status tab, in Title Case (small words lowercase): `CarPlay Ultra`. |
| `summary`, `applies`, `ui`, `role`, `credit` | No | For EPP before its settings were in NEMESIS Manager, which showed the switch itself. On a page there they are the setting's `summary=` and `applies=`; an attribution the add-on's licence asks to be shown goes into the summary. |
| `default` | No | `1` or `0` (the default) while the settings file has no line for the key; with `choices`, the index of one. |
| `choices` | No | Labels separated by `\|`: `Follow the Car\|Kilometres\|Miles`. The Status tab shows the chosen one. One labelled `Off` counts as off on the Status tab. |
| `package` | Yes | The add-on's package id. EPP's own switches say `enhanced.projection`. |
| `state` | No | The name of the add-on's file in `state/`. The Status tab shows what it says. |
| `loads-in` | No | The app the add-on loads in, for the Status tab: `DiPO`, `Iap2`. |
| `status` | No | A tool in the add-on's own folder (`/data/nemesis/apps/<id>/...`) that the Status tab runs as root. |
| `log-tags` | No | Log tags the app's EPP filter shows, comma separated: `CarPlayEV` (a `:I` level suffix is allowed and ignored). The logger records the whole log. |
| `log-match` | No | Text that marks the add-on's lines under other tags: `CarPlay Ultra`. |

Example, from an add-on's postinstall:

```sh
print -r -- "name=CarPlay Ultra
summary=Climate controls, the vehicle panel and themes in CarPlay. Needs iOS 26 or later.
default=1
package=projection.carplay-ultra
applies=restart
state=cp-climate
loads-in=DiPO
status=/data/nemesis/apps/projection.carplay-ultra/bin/status.sh
log-match=CarPlay Ultra
credit=Based on LIVI by Lasse Heitgres (https://github.com/f-io/LIVI)" > /data/nemesis/epp/switches/carplay_ultra
chmod 644 /data/nemesis/epp/switches/carplay_ultra
```

## The state file

One line, written by the add-on when the app it loads in starts, the time last in milliseconds:

| Line | The Status tab shows |
|------|----------------------|
| `loaded <version> <ms>` | Loaded, with the version and time. A warning if the switch is now off (it goes at the next restart). |
| `failed <reason>` | Failed to load, with the reason. |
| `starting <ms>` | Loading, or stopped while loading. |
| `off <ms>` | Not loaded (the switch was off when the app started). |

The file must be readable by everyone. A native patch that follows the add-on (a gate in a library)
can read it too: on only while the line starts with `loaded`.

## The status tool

Prints one row per line, `<level> <Label>|<value>`, where level is `ok`, `warn`, `bad` or `off`:

```
ok Native Patch|In and active.
warn Hotspot Ports|Closed. They open within 10 seconds.
```

Other lines are ignored. It runs as root each time the Status tab refreshes, so it must be quick and
must not change anything.
