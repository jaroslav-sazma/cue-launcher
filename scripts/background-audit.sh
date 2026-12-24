#!/usr/bin/env bash
# Checks on a connected emulator that Cue: does no needless work while it is not on screen: the
# launcher is sent behind Settings, a notification is reposted every two seconds the way a progress
# notification is, and afterwards the process must hold no observer, receiver or service binding
# beyond the notification listener, and must have spent next to no CPU time. The listener stays
# bound in the background on purpose while a scenario or the badges need the posts — the need the
# launcher stored says so — and the process is then in the bound-service state, otherwise in the
# home state. Reading the stored need takes a debug build.
#
#   scripts/background-audit.sh [seconds] [--with-listener] [--vault-unlocked] [--watch] [--serial=SERIAL]
#   scripts/background-audit.sh --tv [seconds] [--with-listener] [--switches-on] [--serial=SERIAL]
#   scripts/background-audit.sh --watch-app [seconds] --serial=SERIAL
#   scripts/background-audit.sh --reader [seconds] [--serial=SERIAL]
#
# --serial picks the device when more than one is connected, a phone and a TV emulator side by side;
# ANDROID_SERIAL does the same, and with neither set the run stops rather than guess.
#
# --with-listener grants notification access for the run and takes it away again afterwards. The
# listener binds only while badges are on or a scenario watches notifications, so that is what makes
# the run exercise it. The reposted notification stays in the shade under the tag "cue-audit"; the
# shell has no way to cancel it.
#
# --vault-unlocked says the vault was unlocked on the emulator before the run, with an automatic lock
# longer than the run. Its documents provider and the provider's reading thread exist only from an
# unlock to the lock: without the flag both must be absent, with it both present.
#
# The watch's wakes on the phone — the Bluetooth receiver of the watch, the notification listener held
# for Do Not Disturb, the calendar job — exist only while a watch with Cue: is connected and a watch
# scenario reads their state. Without --watch none of them may be armed: the phone without a watch,
# or with one that is away, does nothing new. --watch, for a run with a paired watch and watch
# scenarios, reports which are armed and checks that exactly those are: the receiver enabled for
# BLUETOOTH, the listener's stored watch hold for DO_NOT_DISTURB, one job of the package for CALENDAR,
# as the launcher's own record of what it armed says. The Data Layer listener (WatchLinkService) is
# bound by Play services only for a moment per event and must not be bound after the run either way.
#
# --tv audits the TV launcher's debug build on a TV emulator instead: it is opened, then left with
# Home (Settings when it holds the Home role itself or its home service is bound, which would bring it
# back over Google TV's home). Its listener is bound only while its screen is started, so it must be
# gone, and so must every observer and receiver. The one thing allowed to stay is the daily News job,
# and only while a key is stored that was not turned down: then exactly one job of the package is
# registered and WorkManager's boot receiver is enabled, otherwise neither. Manage from phone listens
# only while the screen is started as well: no TCP socket of the package may be listening, and none
# of its threads may be left. With a phone paired the run exercises it. Both background switches must
# be off: no helper process of the package (app_process running HelperMain), the helper's boot
# receiver disabled, the home service unbound, and no socket of the package left on adbd's port.
#
# --switches-on, with --tv, lets the exceptions of whichever switch is on through and reports them
# instead: for the home switch its service's binding, the one receiver it holds, of the screen going
# off and the screensaver, and the bound-service state of the process; for YouTube resume detection
# the helper's process, under the shell's uid, and its boot receiver, enabled in the main profile. A
# switch that is off is still held to the rule above.
#
# --watch-app audits the watch app's debug build on a watch emulator instead, named with --serial as
# a phone emulator usually runs beside it: its list is opened, then left for the watch face, and after
# the wait the app must hold nothing that outlives its own short steps — no alarm, job, location
# request, wake lock or registered receiver, no service of it running or bound (the Cue: widget's
# render and the Data Layer listener are bound only for a moment each), no binding to another app's
# service, and its process, if still there, cached. Its CPU time is held to the phone's limit. The
# phone may put a content meanwhile, which wakes the listener and may start a new process: that is
# reported, not failed.
#
# --reader audits the reader's own process, app.cue.launcher.debug:reader, which must be
# switched on in Appearance & features first. The reader is opened as its icon opens it, given a few
# seconds to load, and left with Home; after the wait its process is either gone — once a website tab
# ran in it, it ends itself eight seconds after its screen stopped — or the same cached process that
# does nothing: no WebView loaded in it (no Chromium in its maps), no binding to another app's service
# such as a renderer or the browser's Custom Tabs, nor to one of the app's own, no registered receiver,
# no service of the app running in it, no established TCP connection, no thread running in three
# samples a second apart and next to no CPU time. A process that was not there before the wait and is
# after it started while nothing of the reader was on screen, which fails the run. Then the launcher
# reads a backup export as Backups does, through BackupExportProbeReceiver, a debug-only receiver that
# writes nothing; the reader's bridge starts its process for that if it is not running, and after the
# same wait the process is held to the same rule. The launcher's own process is not audited in this
# mode.
#
# On the phone the TV screen connects to paired TVs only while it is shown: after the run no socket of
# the package may reach the port of a TV it knows, and the code scanner's thread must be gone.
set -euo pipefail

SECONDS_AWAY=60
WITH_LISTENER=false
VAULT_UNLOCKED=false
TV=false
SWITCHES_ON=false
WATCH=false
WATCH_APP=false
READER=false
# 100 Hz clock ticks; a launcher at rest costs well under a tick per second.
TICKS_PER_MINUTE=30

for arg in "$@"; do
    case $arg in
        --with-listener) WITH_LISTENER=true ;;
        --vault-unlocked) VAULT_UNLOCKED=true ;;
        --tv) TV=true ;;
        --switches-on) SWITCHES_ON=true ;;
        --watch) WATCH=true ;;
        --watch-app) WATCH_APP=true ;;
        --reader) READER=true ;;
        --serial=*) export ANDROID_SERIAL=${arg#--serial=} ;;
        --*)
            echo "Unknown option $arg (the serial is given as --serial=SERIAL)" >&2
            echo "Usage: $0 [--tv|--watch-app|--reader] [seconds] [--with-listener] [--vault-unlocked] [--watch] [--switches-on] [--serial=SERIAL]" >&2
            exit 2
            ;;
        *) SECONDS_AWAY=$arg ;;
    esac
done
if $SWITCHES_ON && ! $TV; then
    echo "--switches-on audits the TV launcher's switches and needs --tv" >&2
    echo "Usage: $0 --tv [seconds] [--with-listener] [--switches-on] [--serial=SERIAL]" >&2
    exit 2
fi
if $WATCH && $TV; then
    echo "--watch audits the phone launcher's watch wakes and cannot go with --tv" >&2
    exit 2
fi
if $WATCH_APP && { $TV || $WATCH || $WITH_LISTENER || $VAULT_UNLOCKED || $SWITCHES_ON; }; then
    echo "--watch-app audits the watch app alone and takes only seconds and --serial" >&2
    exit 2
fi
if $READER && { $TV || $WATCH || $WATCH_APP || $WITH_LISTENER || $VAULT_UNLOCKED || $SWITCHES_ON; }; then
    echo "--reader audits the reader's process alone and takes only seconds and --serial" >&2
    exit 2
fi
if $WATCH_APP && [ -z "${ANDROID_SERIAL:-}" ]; then
    echo "--watch-app needs the watch emulator named with --serial=SERIAL or ANDROID_SERIAL" >&2
    exit 2
fi

# The debug builds, which run-as needs, carry a suffix; their class names do not.
if $TV; then
    PACKAGE=app.cue.launcher.tv.debug
    LISTENER_CLASS=TvNotificationListener
    LISTENER=$PACKAGE/app.cue.launcher.tv.notifications.$LISTENER_CLASS
    HOME_ACTIVITY=$PACKAGE/app.cue.launcher.tv.HomeActivity
    BOOT_RECEIVER=androidx.work.impl.background.systemalarm.RescheduleReceiver
    HOME_SERVICE_CLASS=CueHomeService
    HELPER_BOOT_RECEIVER=app.cue.launcher.tv.helper.HelperBootReceiver
    HELPER_MAIN=app.cue.launcher.tv.helper.HelperMain
else
    PACKAGE=app.cue.launcher.debug
    LISTENER_CLASS=CueNotificationListener
    LISTENER=$PACKAGE/app.cue.launcher.system.notifications.$LISTENER_CLASS
fi
VAULT_PROVIDER=app.cue.launcher.system.safe.SafeDocumentsProvider
WATCH_RECEIVER=app.cue.launcher.system.watch.WatchBluetoothReceiver
WATCH_JOB=app.cue.launcher.system.watch.WatchCalendarJob
VAULT_READS_THREAD=CueSafeReads

fail=0
# Whether the run lets the home switch's exceptions through: --switches-on with the switch on.
home_allowed=false
report() { printf '%-28s %s\n' "$1" "$2"; }
problem() { report "$1" "FAIL  $2"; fail=1; }

if [ -z "${ANDROID_SERIAL:-}" ] && [ "$(adb devices | grep -c $'\tdevice$')" -gt 1 ]; then
    echo "More than one device is connected; choose one with --serial=SERIAL or ANDROID_SERIAL"
    exit 2
fi
adb get-state >/dev/null
adb shell pm path "$PACKAGE" >/dev/null || { echo "$PACKAGE is not installed"; exit 2; }

if $WATCH_APP; then
    # The watch app's debug build has the phone's package, which the Data Layer requires.
    watch_ticks() { adb shell cat "/proc/$1/stat" | awk '{ print $14 + $15 }'; }
    uid=$(adb shell pm list packages -U "$PACKAGE" | tr -d '\r' | sed -n "s/^package:$PACKAGE uid://p")
    adb shell am start -n "$PACKAGE/app.cue.launcher.watch.MainActivity" >/dev/null
    sleep 6
    adb shell input keyevent KEYCODE_HOME
    sleep 4
    pid=$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)
    start=0
    if [ -n "$pid" ]; then start=$(watch_ticks "$pid"); fi
    sleep "$SECONDS_AWAY"
    now=$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)
    max_ticks=$(( TICKS_PER_MINUTE * SECONDS_AWAY / 60 ))
    if [ -z "$now" ]; then
        report "process" "ok    gone"
    elif [ "$now" != "$pid" ]; then
        report "process" "new   ${pid:-none} -> $now (a content from the phone woke it)"
    else
        spent=$(( $(watch_ticks "$pid") - start ))
        if [ "$spent" -le "$max_ticks" ]; then
            report "cpu over ${SECONDS_AWAY}s" "ok    $spent ticks"
        else
            problem "cpu over ${SECONDS_AWAY}s" "$spent ticks (limit $max_ticks)"
        fi
    fi
    if [ -n "$now" ]; then
        state=$(adb shell dumpsys activity p "$PACKAGE" | awk '/state: cur=/ { sub("cur=", "", $2); print $2; exit }')
        if echo "$state" | grep -qxE 'CEM|CACT|CACR|CRE|LAST|HOME'; then
            report "process state" "ok    $state"
        else
            problem "process state" "$state (expected a cached state)"
        fi
        receivers=$(adb shell dumpsys activity broadcasts | awk '/Registered Receivers:/,/Receiver Resolver Table:/' \
            | awk -v pid=" $now " '/ReceiverList\{/ { on = index($0, pid) > 0; next } on && /Action:/ { print $2 }' | sort -u)
        if [ -z "$receivers" ]; then report "registered receivers" "ok    none"; else problem "registered receivers" "$(echo "$receivers" | paste -sd ' ' -)"; fi
        outgoing=$(adb shell dumpsys activity p "$PACKAGE" | awk '/^    Connections:/ { on = 1; next } on && /^    [A-Za-z]/ { on = 0 } on && /ConnectionRecord/' | wc -l | tr -d ' ')
        if [ "$outgoing" = 0 ]; then report "bindings to other apps" "ok    none"; else problem "bindings to other apps" "$outgoing"; fi
    fi
    services=$(adb shell dumpsys activity services "$PACKAGE")
    running=$(echo "$services" | grep -c 'ServiceRecord{' || true)
    bound=$(echo "$services" | { grep 'ConnectionRecord{' || true; } | sed 's/.*ConnectionRecord{[^ ]* [^ ]* //; s/}.*//' | sort -u | paste -sd ' ' -)
    if [ "$running" = 0 ]; then report "services" "ok    none running"; else problem "services" "$running running: $(echo "$services" | grep -o 'ServiceRecord{[^}]*}' | paste -sd ' ' -)"; fi
    if [ -z "$bound" ]; then report "service bindings" "ok    none"; else problem "service bindings" "$bound"; fi
    alarms=$(adb shell dumpsys alarm | grep 'Alarm{' | grep -cF " $PACKAGE}" || true)
    if [ "$alarms" = 0 ]; then report "alarms" "ok    none"; else problem "alarms" "$alarms"; fi
    jobs=$(adb shell dumpsys jobscheduler | grep '^  JOB ' | grep -cF "$PACKAGE/" || true)
    if [ "$jobs" = 0 ]; then report "scheduled jobs" "ok    none"; else problem "scheduled jobs" "$jobs"; fi
    # Only the providers' live listeners; the history below them names every past request.
    location=$(adb shell dumpsys location | awk '/^  Location Providers:/ { on = 1; next } on && /^  [^ ]/ { on = 0 } on' \
        | grep 'Request\[' | grep -cF "$PACKAGE" || true)
    if [ "$location" = 0 ]; then report "location requests" "ok    none"; else problem "location requests" "$location"; fi
    wakelocks=$(adb shell dumpsys power | awk '/^Wake Locks:/ { on = 1; next } on && /^$/ { on = 0 } on' \
        | grep -cE "uid=${uid:-none}[^0-9]|$PACKAGE" || true)
    if [ "$wakelocks" = 0 ]; then report "wake locks" "ok    none"; else problem "wake locks" "$wakelocks"; fi
    exit $fail
fi

if $READER; then
    READER_ACTIVITY=app.cue.launcher.feature.reader.ReaderActivity
    READER_PROCESS=$PACKAGE:reader
    EXPORT_PROBE=$PACKAGE/app.cue.launcher.debug.backup.BackupExportProbeReceiver
    # The switch enables the activity, which the manifest declares disabled.
    switched_on=$(adb shell dumpsys package "$PACKAGE" | awk -v component="$READER_ACTIVITY" '
        /enabledComponents:/ { on = 1; indent = match($0, /[^ ]/); next }
        on && match($0, /[^ ]/) <= indent { on = 0 }
        on && $1 == component { n++ }
        END { print n + 0 }')
    if [ "$switched_on" = 0 ]; then
        echo "The reader is switched off; switch it on in Appearance & features first" >&2
        exit 2
    fi
    reader_pid() { adb shell pidof "$READER_PROCESS" | tr -d '\r' || true; }
    # Empty once the process is gone: one that ends while it is read is no reason to stop the run.
    reader_ticks() { adb shell cat "/proc/$1/stat" 2>/dev/null | awk '{ print $14 + $15 }' || true; }
    # After the wait: gone, or cached and idle. $1 names the step, $2 the pid before the wait and $3
    # its CPU ticks then.
    reader_idle() {
        local step=$1 before=$2 start=$3 now state maps webview fds inodes established running
        local connections outgoing own receivers services ticks spent
        now=$(reader_pid)
        if [ -z "$now" ]; then
            report "$step: process" "ok    $([ -n "$before" ] && echo "gone (it ended itself)" || echo "none")"
            return
        fi
        # A process that came up while nothing of the reader was on screen is a failure in itself; the
        # rest is still checked, to tell what it does.
        if [ -z "$before" ]; then
            problem "$step: process" "started while away (pid $now)"
            start=""
        elif [ "$now" != "$before" ]; then
            problem "$step: process" "started again ($before -> $now)"
            start=""
        fi
        state=$(adb shell dumpsys activity p "$PACKAGE" | awk -v pid=" $now:" '
            /Proc #[0-9]+:/ { on = index($0, pid) > 0; next }
            on && /state: cur=/ { sub("cur=", "", $2); print $2; exit }')
        if echo "$state" | grep -qxE 'CEM|CACT|CACR|CRE|LAST'; then
            report "$step: process state" "ok    $state"
        else
            problem "$step: process state" "${state:-unknown} (expected a cached state)"
        fi
        # Every process maps the platform's WebView loader; only one that ran Chromium maps the
        # WebView package itself. run-as is what reads another uid's maps, so its failure is no answer.
        if ! maps=$(adb shell run-as "$PACKAGE" cat "/proc/$now/maps" 2>&1); then
            problem "$step: WebView" "run-as could not read its maps: $(echo "$maps" | head -1)"
        else
            webview=$(echo "$maps" | grep -ciE 'com\.(google\.)?android\.webview|libmonochrome|trichrome' || true)
            if [ "$webview" = 0 ]; then report "$step: WebView" "ok    not loaded"; else problem "$step: WebView" "loaded ($webview mappings)"; fi
        fi
        # Its bindings, as ConnectionRecord{hash u0 flags package/class:@hash}: to another app's service
        # (a WebView renderer, the browser's Custom Tabs) or to one of the app's own.
        connections=$(adb shell dumpsys activity p "$PACKAGE" | awk -v pid=" $now:" '
            /\*APP\*/ { on = index($0, pid) > 0; conn = 0; next }
            on && /^    Connections:/ { conn = 1; next }
            on && conn && /^    [A-Za-z]/ { conn = 0 }
            on && conn && /ConnectionRecord/')
        outgoing=$(echo "$connections" | grep 'ConnectionRecord' | grep -cvF " $PACKAGE/" || true)
        own=$(echo "$connections" | grep 'ConnectionRecord' | grep -cF " $PACKAGE/" || true)
        if [ "$outgoing" = 0 ]; then report "$step: bindings to other apps" "ok    none"; else problem "$step: bindings to other apps" "$outgoing"; fi
        if [ "$own" = 0 ]; then report "$step: bindings to own services" "ok    none"; else problem "$step: bindings to own services" "$own"; fi
        receivers=$(adb shell dumpsys activity broadcasts | awk '/Registered Receivers:/,/Receiver Resolver Table:/' \
            | awk -v pid=" $now " '/ReceiverList\{/ { on = index($0, pid) > 0; next } on && /Action:/ { print $2 }' | sort -u)
        if [ -z "$receivers" ]; then report "$step: registered receivers" "ok    none"; else problem "$step: registered receivers" "$(echo "$receivers" | paste -sd ' ' -)"; fi
        # The app's services that run in this process, by the ProcessRecord{hash pid:name/uid} each names.
        services=$(adb shell dumpsys activity services "$PACKAGE" | awk -v pid=" $now:" '
            /ServiceRecord\{/ { record = $0; sub(/.*ServiceRecord\{[^ ]* [^ ]* /, "", record); sub(/\}.*/, "", record); next }
            /app=ProcessRecord\{/ && index($0, pid) > 0 && record != "" { print record; record = "" }' | sort -u)
        if [ -z "$services" ]; then report "$step: services" "ok    none running"; else problem "$step: services" "$(echo "$services" | paste -sd ' ' -)"; fi
        # Its sockets by inode, matched against the established ones (state 01, inode in column 10).
        if ! fds=$(adb shell run-as "$PACKAGE" ls -l "/proc/$now/fd" 2>&1); then
            problem "$step: TCP connections" "run-as could not list its descriptors: $(echo "$fds" | head -1)"
        else
            inodes=$(echo "$fds" | sed -n 's/.*socket:\[\([0-9]*\)\].*/\1/p' | sort -u | paste -sd' ' -)
            established=$(adb shell cat /proc/net/tcp /proc/net/tcp6 | awk -v inodes=" $inodes " '$4 == "01" && index(inodes, " " $10 " ")' | wc -l | tr -d ' ')
            if [ "$established" = 0 ]; then report "$step: TCP connections" "ok    none"; else problem "$step: TCP connections" "$established established"; fi
        fi
        # A thread running in each of three samples is at work; one sample alone may catch a wakeup.
        # Each sample lists every thread as its tid, its state and its name, so only the same thread
        # three times counts, not three of one name.
        running=$(for sample in 1 2 3; do
            adb shell "for t in /proc/$now/task/*; do echo \${t##*/} \$(sed 's/.*) //' \$t/stat | cut -d' ' -f1) \$(cat \$t/comm); done" 2>/dev/null || true
            sleep 1
        done | awk '$2 == "R" { n[$1]++; $2 = ""; name[$1] = $0 } END { for (t in n) if (n[t] == 3) print name[t] }' | paste -sd',' -)
        if [ -z "$running" ]; then report "$step: threads at work" "ok    none"; else problem "$step: threads at work" "$running"; fi
        if [ -n "$start" ]; then
            ticks=$(reader_ticks "$now")
            if [ -z "$ticks" ]; then
                report "$step: cpu over ${SECONDS_AWAY}s" "ok    the process ended meanwhile"
                return
            fi
            spent=$(( ticks - start ))
            if [ "$spent" -le "$max_ticks" ]; then
                report "$step: cpu over ${SECONDS_AWAY}s" "ok    $spent ticks"
            else
                problem "$step: cpu over ${SECONDS_AWAY}s" "$spent ticks (limit $max_ticks)"
            fi
        fi
    }
    # The pid and CPU ticks of the reader's process now, or two empty words without one.
    reader_sample() {
        local now
        now=$(reader_pid)
        if [ -n "$now" ]; then echo "$now $(reader_ticks "$now")"; else echo ""; fi
    }
    max_ticks=$(( TICKS_PER_MINUTE * SECONDS_AWAY / 60 ))
    trap 'adb shell input keyevent KEYCODE_HOME' EXIT

    adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER \
        -n "$PACKAGE/$READER_ACTIVITY" -f 0x10200000 >/dev/null
    sleep 8
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    # A Home pressed while the reader's window is still coming up can be lost; once more then.
    if adb shell dumpsys activity activities | grep 'topResumedActivity=' | grep -q "$READER_ACTIVITY"; then
        adb shell input keyevent KEYCODE_HOME
    fi
    # Past the self-exit's eight seconds and the render thread's teardown of the stopped window.
    sleep 10
    read -r pid start <<< "$(reader_sample)" || true
    sleep "$SECONDS_AWAY"
    reader_idle "after the reader" "${pid:-}" "${start:-}"

    adb logcat -c
    adb shell am broadcast -n "$EXPORT_PROBE" >/dev/null
    sleep 4
    exported=$(adb logcat -d -s CueBackupProbe | grep -o 'export read: .*' | tail -1 || true)
    if [ -z "$exported" ]; then
        problem "export" "no answer from BackupExportProbeReceiver"
    else
        report "export" "${exported#export read: }"
    fi
    read -r pid start <<< "$(reader_sample)" || true
    sleep "$SECONDS_AWAY"
    reader_idle "after the export" "${pid:-}" "${start:-}"
    exit $fail
fi

granted_before=$(adb shell settings get secure enabled_notification_listeners | grep -c "$LISTENER" || true)
if $WITH_LISTENER && [ "$granted_before" = 0 ]; then
    adb shell cmd notification allow_listener "$LISTENER"
fi
restore() {
    if $WITH_LISTENER && [ "$granted_before" = 0 ]; then
        adb shell cmd notification disallow_listener "$LISTENER"
    fi
    adb shell input keyevent KEYCODE_HOME
}
trap restore EXIT

if $TV; then
    # The TV launcher on screen first, so its listener binds when access was granted.
    adb shell am start -a android.intent.action.MAIN -n "$HOME_ACTIVITY" >/dev/null 2>&1
    sleep 6
    if $WITH_LISTENER; then
        live=$(adb shell dumpsys notification | awk '/Live notification listeners/,/^ *$/' | grep -c "$LISTENER_CLASS" || true)
        if [ "$live" -gt 0 ]; then report "listener on screen" "ok    bound"; else problem "listener on screen" "not bound"; fi
    fi
    # The enabled list names the service by package and class, the class maybe in its short form.
    home_on=$(adb shell settings get secure enabled_accessibility_services | tr ':' '\n' | grep -c "^$PACKAGE/.*\.$HOME_SERVICE_CLASS\$" || true)
    youtube_on=$(adb shell run-as "$PACKAGE" cat files/datastore/tv_settings.json 2>/dev/null | grep -c '"youtubeResume":true' || true)
    # The accessibility dump names a bound service by its label only; the activity manager's bindings
    # name the class. A binding marked DEAD is one whose process died (see the bindings below).
    home_bound() {
        adb shell dumpsys activity services "$PACKAGE" | grep 'ConnectionRecord{' | grep "$HOME_SERVICE_CLASS" \
            | grep -vc ' DEAD ' || true
    }
    if $SWITCHES_ON && [ "$home_on" -gt 0 ]; then home_allowed=true; fi
    if [ "$(home_bound)" -gt 0 ] \
        || adb shell cmd role get-role-holders android.app.role.HOME | tr -d '\r' | grep -qx "$PACKAGE"; then
        adb shell am start -a android.settings.SETTINGS >/dev/null
    else
        adb shell input keyevent KEYCODE_HOME
    fi
    sleep 6
else
    adb shell input keyevent KEYCODE_HOME
    sleep 4
    adb shell am start -a android.settings.SETTINGS >/dev/null
    sleep 6
fi

pid=$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)
[ -n "$pid" ] || { echo "$PACKAGE is not running"; exit 2; }
ticks() { adb shell cat "/proc/$1/stat" | awk '{ print $14 + $15 }'; }
start=$(ticks "$pid")

for ((i = 0; i < SECONDS_AWAY; i += 2)); do
    adb shell cmd notification post -t "Cue audit" cue-audit "Progress $i" >/dev/null
    sleep 2
done

# The state an event's gate reads stays subscribed for five seconds after the last event.
sleep 6

now=$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)
[ "$now" = "$pid" ] || problem "process" "restarted ($pid -> ${now:-dead})"
max_ticks=$(( TICKS_PER_MINUTE * SECONDS_AWAY / 60 ))
if [ "$now" != "$pid" ]; then
    exit 1
fi
spent=$(( $(ticks "$pid") - start ))

services=$(adb shell dumpsys activity services "$PACKAGE")
process=$(adb shell dumpsys activity p "$PACKAGE")
listener_bound=$(echo "$services" | grep 'ConnectionRecord{' | grep -c "$LISTENER_CLASS" || true)
# The TV's listener has no background need to store: it is wanted only while its screen is started.
# The watch's Do Not Disturb wake holds it as well, under its own key.
needed=0
if ! $TV; then
    needed=$(adb shell run-as "$PACKAGE" cat shared_prefs/notification_listener.xml 2>/dev/null \
        | grep -cE 'name="(needed|watch)" value="true"' || true)
fi
state=$(echo "$process" | awk '/state: cur=/ { sub("cur=", "", $2); print $2; exit }')
if [ "$listener_bound" -gt 0 ] && [ "$needed" = 0 ]; then
    problem "notification listener" "bound although nothing needs it"
    expected="BFGS"
elif [ "$listener_bound" -gt 0 ]; then
    report "notification listener" "bound (a scenario, the badges or the watch need it)"
    expected="BFGS"
else
    report "notification listener" "not bound"
    expected="HOME|CEM|CACT|CACR|CRE|LAST"
fi
# The system binds an enabled accessibility service as it binds a foreground service.
if [ "$home_allowed" = true ] && echo "$services" | grep 'ConnectionRecord{' | grep -q "$HOME_SERVICE_CLASS"; then
    expected="BFGS"
fi
if echo "$state" | grep -qxE "$expected"; then
    report "process state" "ok    $state"
else
    problem "process state" "$state (expected $expected)"
fi

if [ "$spent" -le "$max_ticks" ]; then
    report "cpu over ${SECONDS_AWAY}s" "ok    $spent ticks"
else
    problem "cpu over ${SECONDS_AWAY}s" "$spent ticks (limit $max_ticks)"
fi

# Reduced-motion follows animator_duration_scale through a settings observer Compose keeps for the
# whole window; it costs nothing until the setting changes. While the vault is unlocked, a folder
# a file manager keeps open holds a cursor of the vault's provider, and the cursor's notification
# observer lives in this process until the file manager lets the cursor go or the vault locks.
observers=$(adb shell dumpsys content | grep "pid=$pid " | grep -v 'settings/global/animator_duration_scale' || true)
if [ "$VAULT_UNLOCKED" = true ]; then
    observers=$(echo "$observers" | grep -v "^ *$PACKAGE\.vault/document/" || true)
fi
if [ -z "$observers" ]; then report "content observers" "ok    none"; else problem "content observers" "$(echo "$observers" | awk '{ print $1 }' | tr '\n' ' ')"; fi

# The bridge's USER_PRESENT receiver exists only while a clip from the Mac waits for a locked phone,
# which this run, unlocked throughout, never has: it fails here like any other. The window the
# system's binding of BridgeCompanionService opens follows the adapter state for its GATT link, so
# exactly one registration with that one action passes while the binding is there. The Bluetooth
# condition registers it too, but together with the ACL actions, which still fail, and so does a
# second registration of the adapter state alone. One line per registration, its actions sorted.
receivers=$(adb shell dumpsys activity broadcasts \
    | awk '/Registered Receivers:/,/Receiver Resolver Table:/' \
    | awk -v pid=" $pid " '
        function flush(   line, a) {
            if (on && n) {
                line = ""
                for (a in seen) line = line (line == "" ? "" : " ") a
                print line
            }
            on = 0; n = 0; split("", seen)
        }
        /ReceiverList\{/ { flush(); if (index($0, pid)) on = 1; next }
        on && /Action:/ && !($2 in seen) { seen[$2] = 1; n++ }
        END { flush() }' \
    | while read -r line; do echo "$line" | tr ' ' '\n' | sort | paste -sd ' ' -; done)
registrations=$(printf '%s' "$receivers" | grep -c . || true)
window_open=$(echo "$services" | grep 'ConnectionRecord{' | grep -c 'BridgeCompanionService' || true)
ADAPTER_STATE='"?android\.bluetooth\.adapter\.action\.STATE_CHANGED"?'
# The TV's home service holds one receiver, of the screen going off and the screensaver starting and
# stopping, for as long as it is bound; its actions come sorted.
HOME_SCREEN='"?android\.intent\.action\.DREAMING_STARTED"? "?android\.intent\.action\.DREAMING_STOPPED"? "?android\.intent\.action\.SCREEN_OFF"?'
if [ "$registrations" = 0 ]; then
    report "registered receivers" "ok    none"
elif [ "$window_open" -gt 0 ] && [ "$registrations" = 1 ] && echo "$receivers" | grep -qxE "$ADAPTER_STATE"; then
    report "registered receivers" "ok    bluetooth state (bridge window)"
elif [ "$home_allowed" = true ] && [ "$registrations" = 1 ] && echo "$receivers" | grep -qxE "$HOME_SCREEN"; then
    report "registered receivers" "ok    screen off and screensaver (home service, switched on)"
else
    problem "registered receivers" "$(echo "$receivers" | awk '{ printf "[%s] ", $0 }')"
fi

# Trap: a binding whose service's process died stays listed, marked DEAD, until its client lets it
# go; the TV's accessibility manager can keep one of the home service after the service was switched
# off with its process dead. It runs nothing and starts nothing, so on a TV that one alone is only
# noted; every other binding counts, dead or not.
other=$(echo "$services" | grep 'ConnectionRecord{' | grep -v "$LISTENER_CLASS" \
    | { if [ "$home_allowed" = true ]; then grep -v "$HOME_SERVICE_CLASS"; else cat; fi; } || true)
dead=0
if $TV; then
    dead=$(printf '%s' "$other" | grep ' DEAD ' | grep -c "$HOME_SERVICE_CLASS" || true)
    other=$(printf '%s' "$other" | awk -v service="$HOME_SERVICE_CLASS" '!(index($0, " DEAD ") && index($0, service))')
fi
bindings=$(printf '%s' "$other" | grep -c . || true)
if [ "$bindings" = 0 ]; then
    report "other service bindings" "ok    none$([ "$dead" -gt 0 ] && echo " ($dead dead, kept by the system)")"
else
    problem "other service bindings" "$bindings"
fi

# Bindings the launcher holds to other apps' services are listed with its process, not its services.
outgoing=$(echo "$process" | awk '/^    Connections:/ { on = 1; next } on && /^    [A-Za-z]/ { on = 0 } on && /ConnectionRecord/' | wc -l | tr -d ' ')
if [ "$outgoing" = 0 ]; then report "bindings to other apps" "ok    none"; else problem "bindings to other apps" "$outgoing"; fi

# A component the manifest declares disabled shows among the user's enabledComponents only while the
# app switched it on; class names also appear in the component tables, hence the section.
enabled() {
    adb shell dumpsys package "$PACKAGE" | awk -v component="$1" '
        /enabledComponents:/ { on = 1; indent = match($0, /[^ ]/); next }
        on && match($0, /[^ ]/) <= indent { on = 0 }
        on && $1 == component { n++ }
        END { print n + 0 }'
}

if $TV; then
    # A usable key is one stored and not turned down; whether the Keystore still opens it is the
    # screen's to find out, which then drops the job, and so does the job's next run.
    stored=$(adb shell run-as "$PACKAGE" cat files/datastore/tv_settings.json 2>/dev/null || true)
    if echo "$stored" | grep -q '"newsKey":{' && ! echo "$stored" | grep -q '"newsKeyRejected":true'; then
        key="a usable key"; expected_jobs=1
    else
        key="no usable key"; expected_jobs=0
    fi
    jobs=$(adb shell dumpsys jobscheduler | grep '^  JOB ' | grep -cF "$PACKAGE/" || true)
    if [ "$jobs" = "$expected_jobs" ]; then
        report "scheduled jobs" "ok    $jobs ($key)"
    else
        problem "scheduled jobs" "$jobs (expected $expected_jobs with $key)"
    fi
    # WorkManager enables its boot receiver while unfinished work exists and disables it after.
    boot=$(enabled "$BOOT_RECEIVER")
    if [ "$boot" = "$expected_jobs" ]; then
        report "boot receiver" "ok    $([ "$boot" = 1 ] && echo "enabled for the job" || echo disabled)"
    else
        problem "boot receiver" "enabled $boot (expected $expected_jobs with $key)"
    fi
    alarms=$(adb shell dumpsys alarm | grep 'Alarm{' | grep -cF " $PACKAGE}" || true)
    if [ "$alarms" = 0 ]; then report "alarms" "ok    none"; else problem "alarms" "$alarms"; fi
    # A listening socket is state 0A in /proc/net/tcp and tcp6, its owner the uid in column 8.
    uid=$(adb shell pm list packages -U "$PACKAGE" | tr -d '\r' | sed -n "s/^package:$PACKAGE uid://p")
    paired=$(adb shell run-as "$PACKAGE" cat files/datastore/tv_manage.json 2>/dev/null | grep -c '"phones":\[{' || true)
    listening=$(adb shell cat /proc/net/tcp /proc/net/tcp6 | awk -v uid="$uid" '$4 == "0A" && $8 == uid' | wc -l | tr -d ' ')
    manage_threads=$(adb shell "cat /proc/$pid/task/*/comm" | tr -d '\r' | grep -c '^CueTvManage' || true)
    phones=$([ "$paired" = 1 ] && echo "a phone paired" || echo "no phone paired")
    if [ -n "$uid" ] && [ "$listening" = 0 ] && [ "$manage_threads" = 0 ]; then
        report "phone listener" "ok    closed ($phones)"
    else
        problem "phone listener" "uid ${uid:-unknown}: $listening listening, $manage_threads threads ($phones)"
    fi
    # The switches. Each one off leaves nothing of it behind; on, with --switches-on, what it brings
    # is reported. Without the flag a switch that is on fails the run.
    if ! $SWITCHES_ON; then
        if [ "$home_on" -gt 0 ]; then problem "home switch" "on (audit with --switches-on, or switch it off)"; fi
        if [ "$youtube_on" -gt 0 ]; then problem "YouTube switch" "on (audit with --switches-on, or switch it off)"; fi
    fi
    service=$(home_bound)
    if [ "$home_on" -gt 0 ] && $SWITCHES_ON; then
        report "home service" "on    $([ "$service" -gt 0 ] && echo "bound by the system" || echo "enabled, not bound")"
    elif [ "$service" = 0 ]; then
        report "home service" "ok    not bound"
    else
        problem "home service" "bound $([ "$home_on" -gt 0 ] && echo "(the switch is on)" || echo "although the switch is off")"
    fi
    # The helper runs app_process from the APK, its entry class and package on the command line.
    helpers=$(adb shell ps -A -o USER,PID,ARGS | tr -d '\r' | grep -F "$HELPER_MAIN" | grep -F -- "--package=$PACKAGE " | grep -v grep || true)
    helper_count=$(printf '%s' "$helpers" | grep -c . || true)
    helper_boot=$(enabled "$HELPER_BOOT_RECEIVER")
    if [ "$youtube_on" -gt 0 ] && $SWITCHES_ON; then
        report "YouTube helper" "on    $helper_count running$( [ -n "$helpers" ] && echo " as $(echo "$helpers" | awk '{ print $1 }' | sort -u | paste -sd ' ' -)")"
        report "helper boot receiver" "on    $([ "$helper_boot" = 1 ] && echo enabled || echo "disabled (not the main profile, or not read yet)")"
    else
        why=$([ "$youtube_on" -gt 0 ] && echo "(the switch is on)" || echo "although the switch is off")
        if [ "$helper_count" = 0 ]; then report "YouTube helper" "ok    none"; else problem "YouTube helper" "$helper_count running $why"; fi
        if [ "$helper_boot" = 0 ]; then report "helper boot receiver" "ok    disabled"; else problem "helper boot receiver" "enabled $why"; fi
    fi
    # Every connection to adbd ends with the step that made it, so none may outlast the screen.
    adb_sockets=$(adb shell cat /proc/net/tcp /proc/net/tcp6 | awk -v uid="$uid" '$8 == uid && substr($3, length($3) - 4) == ":15B3"' | wc -l | tr -d ' ')
    if [ "$adb_sockets" = 0 ]; then report "adb connections" "ok    none"; else problem "adb connections" "$adb_sockets open to port 5555"; fi
    exit $fail
fi

# The TV screen talks to a paired TV only while it is shown: after it, no socket of the launcher's
# may still reach a TV's port, and the code scanner's frame thread must be gone with the camera.
uid=$(adb shell pm list packages -U "$PACKAGE" | tr -d '\r' | sed -n "s/^package:$PACKAGE uid://p")
tv_ports=$(adb shell run-as "$PACKAGE" cat files/datastore/tv-manage.json 2>/dev/null | grep -o '"port":[0-9]*' | cut -d: -f2 | sort -u || true)
tv_sockets=0
for port in $tv_ports; do
    hex=$(printf ':%04X' "$port")
    n=$(adb shell cat /proc/net/tcp /proc/net/tcp6 | awk -v uid="$uid" -v port="$hex" '$8 == uid && substr($3, length($3) - 4) == port' | wc -l | tr -d ' ')
    tv_sockets=$((tv_sockets + n))
done
scanner=$(adb shell "cat /proc/$pid/task/*/comm" | tr -d '\r' | grep -c '^CueTvScanner' || true)
tvs=$(printf '%s' "$tv_ports" | grep -c . || true)
if [ -n "$uid" ] && [ "$tv_sockets" = 0 ] && [ "$scanner" = 0 ]; then
    report "TV connections" "ok    none ($tvs TV ports known)"
else
    problem "TV connections" "uid ${uid:-unknown}: $tv_sockets sockets to a TV, $scanner scanner threads"
fi

# The watch's wakes, against the launcher's own record of what it armed.
# Only the armed set: the Bluetooth wake's devices sit beside it as strings too.
armed=$(adb shell run-as "$PACKAGE" cat shared_prefs/watch_wakes.xml 2>/dev/null | sed -n '/<set name="armed">/,/<\/set>/s/.*<string>\(.*\)<\/string>.*/\1/p' | sort | paste -sd ' ' - || true)
watch_receiver=$(enabled "$WATCH_RECEIVER")
watch_hold=$(adb shell run-as "$PACKAGE" cat shared_prefs/notification_listener.xml 2>/dev/null | grep -c 'name="watch" value="true"' || true)
watch_jobs=$(adb shell dumpsys jobscheduler | grep '^  JOB ' | grep -cF "$PACKAGE/$WATCH_JOB" || true)
other_jobs=$(adb shell dumpsys jobscheduler | grep '^  JOB ' | grep -F "$PACKAGE/" | grep -vcF "$WATCH_JOB" || true)
has() { case " $armed " in *" $1 "*) echo 1 ;; *) echo 0 ;; esac; }
if [ "$other_jobs" = 0 ]; then report "scheduled jobs" "ok    none but the watch's"; else problem "scheduled jobs" "$other_jobs besides the watch's calendar job"; fi
if $WATCH; then
    report "watch wakes" "armed ${armed:-none}"
    mismatch=""
    [ "$watch_receiver" = "$(has BLUETOOTH)" ] || mismatch="$mismatch receiver=$watch_receiver"
    [ "$watch_hold" = "$(has DO_NOT_DISTURB)" ] || mismatch="$mismatch listener-hold=$watch_hold"
    [ "$watch_jobs" = "$(has CALENDAR)" ] || mismatch="$mismatch calendar-jobs=$watch_jobs"
    if [ -z "$mismatch" ]; then report "watch wake components" "ok    exactly the armed ones"; else problem "watch wake components" "differ from the record:$mismatch"; fi
elif [ -z "$armed" ] && [ "$watch_receiver" = 0 ] && [ "$watch_hold" = 0 ] && [ "$watch_jobs" = 0 ]; then
    report "watch wakes" "ok    none armed"
else
    problem "watch wakes" "armed ${armed:-none}, receiver $watch_receiver, listener hold $watch_hold, calendar jobs $watch_jobs (audit a run with a watch with --watch)"
fi

vault_enabled=$(enabled "$VAULT_PROVIDER")
vault_reads=$(adb shell "cat /proc/$pid/task/*/comm" | tr -d '\r' | grep -cx "$VAULT_READS_THREAD" || true)
if $VAULT_UNLOCKED; then
    if [ "$vault_enabled" -gt 0 ] && [ "$vault_reads" = 1 ]; then
        report "vault provider" "ok    enabled while unlocked"
    else
        problem "vault provider" "not open although unlocked (enabled $vault_enabled, reading threads $vault_reads)"
    fi
elif [ "$vault_enabled" = 0 ] && [ "$vault_reads" = 0 ]; then
    report "vault provider" "ok    disabled"
else
    problem "vault provider" "open although locked (enabled $vault_enabled, reading threads $vault_reads)"
fi

exit $fail
