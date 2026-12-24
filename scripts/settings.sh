#!/system/bin/sh
# EPP's settings are on its page in NEMESIS Manager ([setting.N] in NEMESIS.data). The projection apps, the add-ons and the
# logger read them from /data/nemesis/epp/settings (ADDONS.md). This keeps the two the same:
#   settings.sh <key> <value>   changed=, after a change on that page: puts it in the file
#   settings.sh                 read=, when the page opens: prints what is in use, as key=value
#   settings.sh recorded        prints how much the logger has recorded
# In the file a choice is its number. So is a scale, which the page has in percent.
D=${EPP_ROOT:-/data/nemesis/epp}
S=$D/settings
SWITCHES="tbt tbt_units tbt_roundabouts tbt_offset projection_net ev_routing carplay_ultra carplay_scale aa_scale"
umask 022
set -f

# V is the value of a key in a file of key=value lines, "" without one
field() { # <file> <key>
    local k v
    V=
    [ -f "$1" ] || return 0
    while IFS='=' read -r k v || [ -n "$k" ]; do
        [ "$k" = "$2" ] && { V=$v; return 0; }
    done < "$1"
}

# V is what is in use, in the page's words: the switch's default when the file has nothing, or a number there is no choice for
now() { # <key>
    local v d n=2
    field $S $1
    v=$V
    field $D/switches/$1 default
    d=${V:-0}
    field $D/switches/$1 choices
    IFS='|'; set -- $1 $V; unset IFS
    [ $# -gt 1 ] && n=$(($# - 1))
    case $v in [0-9] | [1-9][0-9]) [ $v -lt $n ] || v=$d ;; *) v=$d ;; esac
    V=$v
    case $1 in *_scale) shift $((v + 1)); V=${1%\%} ;; esac
}

# V is the number of a size, "" when the switch does not have it
number() { # <key> <percent>
    local c i=0 n=
    field $D/switches/$1 choices
    IFS='|'
    for c in $V; do
        [ "$c" = "$2%" ] && n=$i
        i=$((i + 1))
    done
    unset IFS
    V=$n
}

put() { # <key> <value>
    local l
    {
        [ -f $S ] && while IFS= read -r l || [ -n "$l" ]; do
            case $l in "$1="*) ;; *) print -r -- "$l" ;; esac
        done < $S
        print -r -- "$1=$2"
    } > $S.tmp && chmod 644 $S.tmp && mv $S.tmp $S
}

recorded() {
    ls -l $D/logs 2>/dev/null | {
        n=0 kb=0 new=
        while read -r mode user group size day time name; do
            case $name in seg-*) ;; *) continue ;; esac
            n=$((n + 1)) kb=$((kb + size / 1024))
            [[ "$day $time" > "$new" ]] && new="$day $time"
        done
        [ $n = 0 ] && { print -r -- "No logs recorded."; exit 0; }
        [ $n = 1 ] && files="1 file" || files="$n files"
        [ $kb -lt 1024 ] && size="$kb KB" || size="$((kb / 1024)).$((kb % 1024 * 10 / 1024)) MB"
        print -r -- "$size in $files, newest $new."
    }
}

if [ -n "$1" ] && [ $# -ge 2 ]; then
    v=$2
    case $1 in *_scale)
        number $1 $v
        v=$V
        [ -n "$v" ] || { print -r -- "This size is not available."; exit 1; } ;;
    esac
    put $1 "$v" 2>/dev/null || { print -r -- "The change could not be saved."; exit 1; }
    [ $1 = logging ] || exit 0
    if [ "$v" = 1 ]; then
        nemesis service start enhanced.projection/logger >/dev/null 2>&1 || { print -r -- "The logger could not be started."; exit 1; }
    else
        nemesis service stop enhanced.projection/logger >/dev/null 2>&1
        sh ./svc/logger.sh stop # NEMESIS stops only its shell
    fi
    exit 0
fi
[ "$1" = recorded ] && { recorded; exit 0; }

for k in $SWITCHES; do
    [ -f $D/switches/$k ] || continue
    now $k
    print -r -- "$k=$V"
done
# Their packages are not always installed; the page shows only the switches that are there.
for k in ev_routing carplay_ultra; do
    [ -f $D/switches/$k ] && V=1 || V=0
    print -r -- "has_$k=$V"
done
field $S logging
[ "$V" = 1 ] || V=0
print -r -- "logging=$V"
print -r -- "recorded=$(recorded)"
