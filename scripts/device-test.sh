#!/usr/bin/env bash
# Drives the real APK on a rooted emulator, with a loop device standing in for the recovery partition:
# first backup, import, flash, restore, and updates in the foreground and in the background.
# Never run this on a phone.
# Usage: scripts/device-test.sh app.apk newer.apk newest.apk (deviceTest builds)
set -euo pipefail
apk=$1 newer=$2 newest=$3
app=io.github.novicek000.recoveryswaper
work=$(mktemp -d)
out=${OUT_DIR:-$work}
mkdir -p "$out"

[ "$(adb shell getprop ro.hardware | tr -d '\r')" = ranchu ] || { echo "not an emulator"; exit 1; }

python3 - "$work" <<'PY'
import random, struct, sys
def image(seed, size):
    b = bytearray(random.Random(seed).randbytes(size))
    b[0:8] = b"ANDROID!"
    for at, value in ((8, 9_000_000), (16, 8_000_000), (24, 0), (36, 4096), (40, 2), (1632, 4096), (1648, 0)):
        struct.pack_into("<I", b, at, value)
    return bytes(b)
open(sys.argv[1] + "/original.img", "wb").write(image(1, 32 << 20))
open(sys.argv[1] + "/TWRP-test.img", "wb").write(image(2, 20 << 20))
PY
cat > "$work/su" <<'SU'
#!/system/bin/sh
exec /system/bin/toybox nc 127.0.0.1 5599
SU
cat > "$work/setup.sh" <<'SETUP'
cd /data/local/tmp
setenforce 0
mount -t tmpfs -o mode=755 tmpfs /system/xbin
cp su /system/xbin/su && chmod 755 /system/xbin/su
step=$(ls -l /dev/block/loop1 | sed 's/.*7, *\([0-9]*\) .*/\1/')
[ -e /dev/block/loop40 ] || mknod /dev/block/loop40 b 7 $((40 * step))
losetup /dev/block/loop40 original.img
ln -sf /dev/block/loop40 /dev/block/by-name/recovery
settings put global window_animation_scale 0
settings put global transition_animation_scale 0
settings put global animator_duration_scale 0
SETUP
adb root; sleep 3; adb wait-for-device
adb push "$work/original.img" "$work/su" "$work/setup.sh" /data/local/tmp/ > /dev/null
adb push "$work/TWRP-test.img" /sdcard/Download/ > /dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null
adb shell sh /data/local/tmp/setup.sh
adb shell 'toybox nc -s 127.0.0.1 -p 5599 -L sh' > /dev/null 2>&1 &
adb reverse tcp:8099 tcp:8099 > /dev/null
mkdir "$work/web"
python3 -m http.server 8099 --bind 127.0.0.1 --directory "$work/web" 2> "$out/downloads.log" &
trap 'kill %1 %2 2>/dev/null || true' EXIT
# Publishes an APK the way GitHub lists it.
publish() {
    cp "$2" "$work/web/$1.apk"
    printf '[{"tag_name":"v%s","assets":[{"name":"%s.apk","digest":"sha256:%s","browser_download_url":"http://127.0.0.1:8099/%s.apk"}]}]' \
        "$1" "$1" "$(sha256sum "$2" | cut -d' ' -f1)" "$1" > "$work/web/releases.json"
}
echo '[]' > "$work/web/releases.json"
sleep 1

# Prints the centre of the first element whose text or description matches.
find_on_screen() {
    adb exec-out uiautomator dump /dev/tty 2>/dev/null | python3 -c '
import re, sys
want = sys.argv[1]
for node in re.findall(r"<node [^>]*>", sys.stdin.read()):
    if any(re.fullmatch(want, v) for v in re.findall(r" (?:text|content-desc)=\"([^\"]*)\"", node)):
        x1, y1, x2, y2 = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
else:
    sys.exit(1)' "$1"
}
shot() { adb exec-out screencap -p > "$out/$1.png"; }
wait_for() {
    for _ in $(seq 40); do
        if find_on_screen "$1" > "$work/at"; then echo "saw: $1"; return; fi
        sleep 1
    done
    echo "never saw: $1"
    shot failure
    adb exec-out uiautomator dump /dev/tty | grep -oE '<node [^>]*>' | grep -vE 'text="" .*content-desc=""' || true
    adb logcat -d | grep -iE 'documentsui|recoveryswaper|InputDispatcher' | tail -40
    echo "picture:$(base64 -w0 "$out/failure.png")"
    adb logcat -d -b crash | tail -40
    exit 1
}
tap() { wait_for "$1"; adb shell input tap $(cat "$work/at"); sleep 1; }
# Chooses a file in the system's picker: by touch, or with the keyboard if the touch is not taken.
pick() {
    wait_for "$1"
    for attempt in 1 2 3 4 5 6; do
        if find_on_screen "$1" > "$work/at"; then
            read -r x y < "$work/at"
            if [ $((attempt % 2)) = 1 ]; then
                adb shell input swipe "$x" "$y" "$x" "$y" 80
            else
                adb shell input keyevent KEYCODE_DPAD_DOWN KEYCODE_ENTER
            fi
        fi
        sleep 3
        ! find_on_screen "$2" > /dev/null || { echo "picked on attempt $attempt"; return 0; }
    done
}
partition_hash() { adb shell "head -c $1 /dev/block/loop40 | sha256sum" | cut -d' ' -f1; }
expect() { [ "$1" = "$2" ] && echo "ok: $3" || { echo "FAILED: $3"; shot failure; exit 1; }; }

original=$(sha256sum "$work/original.img" | cut -d' ' -f1)
twrp=$(sha256sum "$work/TWRP-test.img" | cut -d' ' -f1)

adb install -r "$apk"
adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell am start -W -n "$app/io.github.novicek000.recoveryswaper.MainActivity"

wait_for "Your recovery is backed up"; shot 1-backed-up
tap "Later"
expect "$(adb shell "sha256sum /data/data/$app/files/recoveries/*.img" | cut -d' ' -f1)" "$original" "first backup equals the partition"

tap "Add IMG file"
tap "Show roots"
tap "Downloads"
pick "TWRP-test.img" "Name this recovery"
wait_for "Name this recovery"; shot 2-name
tap "Save"
wait_for "TWRP-test"; shot 3-listed
expect "$(partition_hash $((32 << 20)))" "$original" "adding an image does not flash it"

tap "Flash"
wait_for "Flash TWRP-test\?"; shot 4-confirm
tap "Flash"
wait_for "Done. The write was verified."; shot 5-flashed
expect "$(partition_hash $((20 << 20)))" "$twrp" "partition holds the new recovery"

tap "Restore"
wait_for "Restore the original recovery\?"
tap "Restore"
wait_for "Done. The write was verified."
expect "$(partition_hash $((32 << 20)))" "$original" "partition holds the original again"
shot 6-restored
version() { adb shell dumpsys package "$app" | sed -n 's/.*versionName=//p' | head -1 | tr -d '\r'; }
publish 98.0 "$newer"
tap "Settings"
read -r width height < <(adb shell wm size | sed -n 's/.*: \([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -1)
for _ in 1 2 3; do adb shell input swipe $((width / 2)) $((height * 3 / 4)) $((width / 2)) $((height / 5)) 300; done
sleep 1
tap "Check now"
# The app closes, is replaced and opens again without another tap.
wait_for "What’s new in 98.0"; shot 7-whats-new
expect "$(version)" 98.0 "update installed from the app"
tap "Got it"
wait_for "TWRP-test"
adb shell am force-stop "$app"
adb shell am start -W -n "$app/io.github.novicek000.recoveryswaper.MainActivity" > /dev/null
wait_for "TWRP-test"
echo "ok: the news are shown once"

# The weekly job, eight days later, with nobody using the app.
publish 99.0 "$newest"
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell "kill -9 \$(pidof $app)"
adb shell "date @$(($(date +%s) + 8 * 86400))" > /dev/null
for _ in $(seq 24); do
    for id in $(adb shell dumpsys jobscheduler | grep -oE "JOB #u0a[0-9]+/[0-9]+.*$app" | sed 's/.*u0a[0-9]*\/\([0-9]*\).*/\1/' | sort -u); do
        adb shell cmd jobscheduler run -f "$app" "$id" > /dev/null || true
    done
    sleep 5
    [ "$(version)" != 99.0 ] || break
done
[ "$(version)" = 99.0 ] || { adb shell dumpsys jobscheduler | grep -A25 "$app" | head -80; adb logcat -d | grep -iE 'WM-|UpdateWorker|PackageManager' | tail -60; }
expect "$(version)" 99.0 "update installed in the background"
adb shell am start -W -n "$app/io.github.novicek000.recoveryswaper.MainActivity" > /dev/null
wait_for "What’s new in 99.0"
tap "Got it"
wait_for "TWRP-test"; shot 8-updated
echo "all device checks passed"
