#!/usr/bin/env bash
# Run after :app:assembleUiTest :app:assembleUiTestAndroidTest has finished.
# Requires a dedicated swipe-unlocked emulator already using LockCanvas.
set -euo pipefail
cd "$(dirname "$0")/.."
serial=${1:?Pass emulator-NNNN}
[[ $serial =~ ^emulator-[0-9]+$ ]] || exit 2
device() { adb -s "$serial" "$@"; }
[[ $(device shell getprop ro.kernel.qemu) == 1 ]] || exit 2
owner=com.lockcanvas.app
target=$owner.uitest
ready=0
for ((i=0; i<90; i++)); do
    if [[ $(device shell getprop sys.boot_completed) == 1 &&
          $(device shell getprop init.svc.bootanim) == stopped ]] &&
          device shell pm path "$owner" | grep -q '^package:'; then
        ready=1
        break
    fi
    sleep 2
done
[[ $ready == 1 ]] || { echo "Emulator not ready"; exit 1; }
device shell input keyevent 224
device shell wm dismiss-keyguard
connection() {
    device shell dumpsys wallpaper | awk -v owner="$owner/" '
        /mWallpaperComponent=|mInfo.component=/ { active=index($0,owner) }
        active && /mEngine=/ && !/mEngine=null/ {print $1; exit}'
}
engine=$(connection)
[[ -n $engine ]] || { echo "Set LockCanvas as live wallpaper first"; exit 1; }
pid=$(device shell pidof "$owner")
check_owner() {
    [[ $(connection) == "$engine" && $(device shell pidof "$owner") == "$pid" ]] ||
        { echo "Wallpaper engine or process changed"; exit 1; }
}
# Android starts the ANR clock before the test runner can execute a rule.
# Require two responsive samples with CPU headroom, or fail before launching.
wait_for_capacity() {
    local start=$SECONDS good=0 idle
    while (( SECONDS - start < 240 )); do
        idle=$(device shell 'head -1 /proc/stat; sleep 2; head -1 /proc/stat' |
            awk '{sum=0; for (i=2;i<=9;i++) sum+=$i}
                 NR==1 {total=sum; idle=$5}
                 END {if (sum>total) print int(100*($5-idle)/(sum-total)); else print 0}')
        if (( idle >= 20 )); then
            good=$((good+1))
            if (( good >= 2 )); then return 0; fi
        else
            good=0
        fi
    done
    echo "Emulator CPU remained saturated, stopping before startup" >&2
    return 1
}
wait_for_capacity
device install -r app/build/outputs/apk/uiTest/app-uiTest.apk
device install -r -t app/build/outputs/apk/androidTest/uiTest/app-uiTest-androidTest.apk
device shell pm list instrumentation | grep -F "$target.test/" | grep -F "(target=$target)"
# Move dex verification out of the time-limited instrumentation startup.
for pkg in "$target" "$target.test"; do
    device shell cmd package compile -m verify -f "$pkg" | grep -F Success
done
check_screen() {
    for ((attempt=0; attempt<10; attempt++)); do
        if device shell dumpsys window policy | grep -E "^[[:space:]]*showing=$1[[:space:]]*$" >/dev/null; then
            if [[ -n ${CAPTURE_DIR:-} ]]; then
                device exec-out screencap -p > "$CAPTURE_DIR/$2-$n.png"
            fi
            return 0
        fi
        sleep 1
    done
    echo "Unexpected keyguard state at $2" >&2
    return 1
}
for ((n=1; n<=3; n++)); do
    wait_for_capacity
    check_owner
    launch=$(device shell am start -W -n "$owner/.MainActivity")
    grep -F "Status: ok" <<<"$launch"
    grep -F "WaitTime:" <<<"$launch"
    device shell input keyevent HOME
    wait_for_capacity
    # Keep the repeated lifecycle check independent of the 32-image gallery export.
    result=$(device shell am instrument -w -e class \
        'com.lockcanvas.app.WallpaperPreviewTest#longCaptionAndEmojiUndoTogether' \
        "$target.test/androidx.test.runner.AndroidJUnitRunner")
    echo "$result"
    grep -Eq '^OK \([1-9][0-9]* tests?\)' <<<"$result"
    check_owner
    device shell input keyevent 223
    sleep 2
    device shell input keyevent 224
    sleep 2
    check_screen true lock
    device shell wm dismiss-keyguard
    sleep 2
    check_screen false home
    check_owner
    echo "Round $n OK pid=$pid $engine"
done
