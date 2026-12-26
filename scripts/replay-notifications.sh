#!/usr/bin/env bash
# Only use with a disposable emulator and the three fixture APKs.
set -eu
serial=${1:?Pass the isolated emulator serial}
case "$serial" in emulator-*) ;; *) exit 2;; esac
device() { adb -s "$serial" "$@"; }
test "$(device shell getprop ro.kernel.qemu)" = 1
send() {
  device shell am broadcast --include-stopped-packages \
    -n "com.lockcanvas.fixture$1/com.lockcanvas.fixture.Sender" \
    --es kind "$2" --ei id "$3" --ez quiet "$4" --ez shared "$5" >/dev/null
}
case "${2:-}" in
  default|quiet|shared)
    silent=false; shared=false
    if [ "$2" != default ]; then silent=true; fi
    if [ "$2" = shared ]; then shared=true; fi
    for id in {501..510}; do send '' offer "$id" "$silent" "$shared"; done
    send '' delivery 511 "$shared" "$shared"
    send .chat call 512 false false
    send .chat alarm 513 false false
    ;;
  search)
    for id in {601..610}; do
      send .shop offer "$id" true false
      send .chat chat "$id" true false
      send '' delivery "$id" true false
    done
    send '' remove 607 true false
    ;;
  *) echo 'Choose default, quiet, shared, or search' >&2; exit 2;;
esac
sleep 1
device shell cmd notification list | awk -F'|' '$2 ~ /^com\.lockcanvas\.fixture(\.chat|\.shop)?$/ && $3>=501 && $3<=610 {n[$2]++} END {for (p in n) print p,n[p]}'
