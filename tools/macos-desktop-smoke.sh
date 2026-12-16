#!/usr/bin/env bash
# Starts the universal JAR on macOS and checks what the system shows for it: the name Launch Services holds (the
# menu bar, the Dock label, the app switcher) and the Dock icon handed to Java. Pictures of the screen and the app's
# output go to the given folder. Usage: tools/macos-desktop-smoke.sh <universal.jar> <output folder>
set -uo pipefail
jar="$1"; out="$2"; expected="Fakt-utils"; failed=0
mkdir -p "$out"
check() { if [ "$2" = 1 ]; then echo "PASS  $1"; else echo "FAIL  $1"; failed=1; fi; }

sw_vers; java -version 2>&1
java -jar "$jar" >"$out/app.log" 2>&1 &
for _ in $(seq 1 90); do grep -q PEPPOL_UTILS_UI_READY "$out/app.log" && break; sleep 1; done
check "the window shows" "$(grep -c -m1 PEPPOL_UTILS_UI_READY "$out/app.log")"
sleep 5
pid="$(sed -n 's/^PEPPOL_UTILS_CHILD_PID=//p' "$out/app.log" | head -1)"
[ -n "$pid" ] && kill -0 "$pid" 2>/dev/null && alive=1 || alive=0
check "the app keeps running (pid $pid)" "$alive"

asn="$(lsappinfo find "pid=$pid")"
lsappinfo info "$asn" | tee "$out/lsappinfo.txt"
name="$(lsappinfo info -only name "$asn" | sed -n 's/.*="\(.*\)"/\1/p')"
[ "$name" = "$expected" ] && same=1 || same=0
check "Launch Services names the app $expected (found: $name)" "$same"

icon="$(ps -ww -o args= -p "$pid" | sed -n 's/.*-Xdock:icon=\(.*peppol-utils-dock\.png\).*/\1/p')"
[ -n "$icon" ] && [ -f "$icon" ] && found=1 || found=0
check "Java got the Dock icon ($icon)" "$found"

# The menu bar's bold name needs the Accessibility permission; without it the pictures still show the name.
osascript -e "tell application \"System Events\" to get name of menu bar items of menu bar 1 of (first process whose unix id is $pid)" \
    2>&1 | tee "$out/menu-bar.txt"
screencapture -x "$out/screen.png" || echo "no picture of the screen"
kill "$pid" 2>/dev/null
echo "---- app output"; cat "$out/app.log"
exit "$failed"
