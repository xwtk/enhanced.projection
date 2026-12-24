#!/system/bin/sh
# EPP's folder, readable by the projection apps and add-ons (ADDONS.md):
#   settings   key=<number> per line: EPP's settings as those read them (scripts/settings.sh), kept across updates and uninstalls
#   switches/  one file per switch: each feature package's and add-on's (its postinstall)
#   state/     what the apps' runtimes report (uid system writes it)
#   logs/      the logger service's segments
D=${EPP_ROOT:-/data/nemesis/epp}
umask 022
mkdir -p $D/switches $D/logs $D/state || exit 1
rm -f $D/settings.tmp*   # a save that was cut short
[ -s $D/settings ] || print -r -- "logging=0" > $D/settings

# Older EPPs could give both phones one size (scale_mode=0: scale_global). Each has its own now.
mode= both=
while IFS='=' read -r k v || [ -n "$k" ]; do
    case $k in scale_mode) mode=$v ;; scale_global) both=$v ;; esac
done < $D/settings
if [ -n "$mode$both" ]; then
    [ "$mode" = 0 ] || both=
    while IFS= read -r l || [ -n "$l" ]; do
        case $l in
            scale_mode=* | scale_global=*) continue ;;
            carplay_scale=* | aa_scale=*) [ -z "$both" ] || continue ;;
        esac
        print -r -- "$l"
    done < $D/settings > $D/settings.tmp || exit 1
    [ -z "$both" ] || print -r -- "carplay_scale=$both
aa_scale=$both" >> $D/settings.tmp || exit 1
    mv $D/settings.tmp $D/settings || exit 1
fi
chown 0:0 $D $D/switches $D/logs $D/settings
chmod 755 /data/nemesis $D $D/switches $D/logs
chmod 644 $D/settings
chown 1000:1000 $D/state
chmod 755 $D/state

# The page in NEMESIS Manager starts with what is in use: from an older EPP, or one that was uninstalled
sh ./scripts/settings.sh | while IFS= read -r l; do
    nemesis setting set enhanced.projection "${l%%=*}" "${l#*=}"
done
exit 0
