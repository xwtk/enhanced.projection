#!/system/bin/sh
# Enhanced Phone Projection: what the EPP app's Status tab needs root for, one "key value..." per line.
#   pkg <id> <version> <name>   EPP, Enable Wireless Features, the feature packages and each add-on with a switch
#   safe 1                      LivePatch is in safe mode: nothing is in use, also after a restart
#   lp <target> <state>         LivePatch: mounted/farmed (in use) or unmounted (after the next reboot)
#   svc <name> <state>          those packages' services
#   wait <id> <key>            a setting of theirs in NEMESIS Manager that counts from the next restart on
#   sw <key> <level> <Label>|<value>   what a switch's status= tool prints (ADDONS.md), level ok|warn|bad|off
#   end 0                       the last line: the app knows the tool ran
N=/system/xbin/nemesis
S=/data/nemesis/epp/switches
pkgs="enhanced.projection wireless.projection projection.carplay-aa projection.wifi-recovery"
for f in $S/*; do
    [ -f "$f" ] || continue
    while IFS='=' read -r k v; do
        [ "$k" = package ] || continue
        case " $pkgs " in *" $v "*) ;; *) case $v in *[!A-Za-z0-9_.-]*|'') ;; *) pkgs="$pkgs $v" ;; esac ;; esac
    done < "$f"
done
for p in $pkgs; do
    v=- n=
    while IFS='=' read -r k x; do
        case $k in package-version) v=$x ;; name) n=$x ;; '['*) [ "$k" = '[nemesis]' ] || break ;; esac
    done < /data/nemesis/apps/$p/NEMESIS.data
    print -r -- "pkg $p $v $n"
done 2>/dev/null
$N livepatch status 2>/dev/null | while read -r t s; do
    case "$t $s" in /system/*) print -r -- "lp $t $s" ;; wrapper=*' safe=1') print -r -- "safe 1" ;; esac
done
$N service list 2>/dev/null | while IFS='|' read -r n m s pid; do
    for p in $pkgs; do
        case $n in $p/*) print -r -- "svc $n $s" ;; esac
    done
done
for p in $pkgs; do
    [ -f /data/nemesis/settings/$p ] || continue
    $N setting list $p 2>/dev/null | while IFS= read -r l; do
        case $l in '['*']') k=${l#?}; k=${k%?} ;; pending=1) print -r -- "wait $p $k" ;; esac
    done
done
# each switch's own status tool: only one inside a package's folder (it should answer in well under a second)
for f in $S/*; do
    [ -f "$f" ] || continue
    key=${f##*/}
    case $key in *[!a-z0-9_]*) continue ;; esac
    tool=
    while IFS='=' read -r k v; do [ "$k" = status ] && tool=$v; done < "$f"
    case $tool in /data/nemesis/apps/*/*) ;; *) continue ;; esac
    case $tool in *..*) continue ;; esac
    [ -x "$tool" ] || continue
    "$tool" 2>/dev/null </dev/null | while read -r lvl rest; do
        case $lvl in ok|warn|bad|off) ;; *) continue ;; esac
        case $rest in ?*'|'*) print -r -- "sw $key $lvl $rest" ;; esac
    done
done
print -r -- "end 0"
exit 0
