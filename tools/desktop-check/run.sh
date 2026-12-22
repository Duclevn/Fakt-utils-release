#!/usr/bin/env bash
# Exercises a packaged universal JAR on macOS or Linux with fictional invoices: the invoice API, the main desktop flows,
# printing to a local queue and the restart in another language. Pictures and logs go to <work folder>/evidence.
# Usage: tools/desktop-check/run.sh <universal.jar> <new work folder> [scenario...]
# It drives the screen, mouse and keyboard of the current display. Linux needs scrot, xdotool, CUPS and an X11 display
# (or xvfb-run with a window manager). It adds a temporary printer named FaktUtilsTest and removes it at the end.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
jar="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
mkdir -p "$2/evidence" "$2/home" && cd "$2" || exit 1
work="$PWD"; shift 2
scenarios=("$@"); [ $# -gt 0 ] || scenarios=(edit pages convert invalid views print language)
failed=0; port=9177; listener=''; queue=FaktUtilsTest
as_admin() { if sudo -n true 2>/dev/null; then sudo -n "$@"; else "$@"; fi; }
stop_app() { pkill -f -- "-Dtest.run=$work" 2>/dev/null; }
finish() {
  stop_app
  if [ -n "$listener" ]; then kill "$listener" 2>/dev/null; as_admin lpadmin -x "$queue" 2>/dev/null; fi
}
trap finish EXIT

case "$(uname -s)" in
  Darwin)
    natives=macos-arm64
    cat > key.swift <<'SWIFT'
import CoreGraphics
import Foundation
let code: CGKeyCode = CommandLine.arguments[1] == "Escape" ? 53 : 36
for down in [true, false] {
    CGEvent(keyboardEventSource: CGEventSource(stateID: .hidSystemState), virtualKey: code, keyDown: down)?.post(tap: .cghidEventTap)
    usleep(200_000)  // The event is lost when the process ends at once.
}
SWIFT
    swiftc key.swift -o key-tool || exit 1
    cat > system-key <<'KEY'
#!/bin/bash
if [ "$2" = tool ]; then exec "$(dirname "$0")/key-tool" "$1"; fi
[ "$1" = Escape ] && code=53 || code=36
exec osascript -e "tell application \"System Events\" to key code $code"
KEY
    chmod +x system-key
    input="$(swift -e 'import CoreGraphics; print(CGPreflightPostEventAccess())' || echo false)" ;;
  Linux)
    case "$(uname -m)" in aarch64) natives=linux-arm64 ;; *) natives=linux-x64 ;; esac
    printf '#!/bin/sh\nexec xdotool key "$1"\n' > system-key; chmod +x system-key
    input=true ;;
  *) echo "Only macOS and Linux"; exit 2 ;;
esac
libs="$work/natives"
unzip -j -q -o "$jar" "META-INF/peppol-utils-natives/$natives/*" -d "$libs" || exit 1
picture() { if [ "$natives" = macos-arm64 ]; then screencapture -x "$1"; else scrot -o "$1"; fi; }

java -version 2>&1
java -Dtest.interactions=true -cp "$jar" "$here/Check.java" || exit 1
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -proc:none -cp "$jar" -d "$work" "$here/DesktopCheck.java" || exit 1

# The app keeps -D options when it restarts itself, so its settings stay in this folder there too.
options=(--enable-native-access=ALL-UNNAMED "-Dtest.run=$work" "-Duser.home=$work/home"
  "-Djava.util.prefs.userRoot=$work/home" "-Dtest.nativeInput=$input" "-Dtest.systemKey=$work/system-key"
  -Dpeppolutils.native.ready=true "-Djava.library.path=$libs")
[ -f "$libs/peppol-utils-dock.png" ] && options+=("-Xdock:icon=$libs/peppol-utils-dock.png")

desktop() { # <scenario> <file>
  java "${options[@]}" -cp "$jar:$work" DesktopCheck "$1" "$work/$2" > "evidence/$1.log" 2>&1
  local code=$?
  if ! grep -q "^PASS scenario $1" "evidence/$1.log"; then code=1; fi
  if [ "$1" = language ] && grep -q "^PASS scenario language" "evidence/$1.log"; then code=0; fi
  return "$code"
}

add_printer() {
  python3 - "$port" "$work/evidence/printed.ps" <<'PYTHON' &
import socket, sys
server = socket.create_server(("127.0.0.1", int(sys.argv[1])))
while True:
    client, _ = server.accept()
    with client, open(sys.argv[2], "ab") as out:
        while data := client.recv(65536):
            out.write(data)
PYTHON
  listener=$!
  as_admin lpadmin -p "$queue" -E -v "socket://127.0.0.1:$port" -m drv:///sample.drv/generic.ppd || return 1
  if [ "$natives" = macos-arm64 ]; then as_admin lpadmin -d "$queue"; else lpoptions -d "$queue" >/dev/null; fi
  lpstat -p "$queue"
}

for scenario in "${scenarios[@]}"; do
  file=Example.xml
  case "$scenario" in
    edit) cp Example.xml Edit.xml; file=Edit.xml ;;
    pages) file=Example.pdf ;;
    invalid) file=Invalid.xml ;;
    print) add_printer || { echo "FAIL  no test printer"; failed=1; continue; } ;;
  esac
  desktop "$scenario" "$file"; code=$?
  cat "evidence/$scenario.log"
  case "$scenario" in
    print)
      if grep -q '^NO PRINT DIALOG' evidence/print.log; then
        sleep 5
        if [ -s evidence/printed.ps ]; then echo "FAIL  printed without a dialog"; code=1; else echo "PASS  nothing was printed"; fi
        [ "$code" = 0 ] && echo "PASS  print" || { echo "FAIL  print"; failed=1; }
        continue
      fi
      for _ in $(seq 1 30); do [ -s evidence/printed.ps ] && break; sleep 1; done
      sleep 3
      if grep -aq '^%!PS' evidence/printed.ps 2>/dev/null && [ "$(grep -ac '^%%Page: ' evidence/printed.ps)" = 1 ]; then
        echo "PASS  the printer received one page ($(wc -c < evidence/printed.ps) bytes)"
      else
        echo "FAIL  the printer received no single PostScript page"; ls -l evidence/printed.ps; head -c 200 evidence/printed.ps
        grep -a '^%%Page' evidence/printed.ps; lpstat -o; lpstat -p "$queue"; code=1
      fi ;;
    language)
      # The new process inherits this log. It is a second window, started by the app itself.
      for _ in $(seq 1 60); do [ "$(grep -c PEPPOL_UTILS_UI_READY evidence/language.log)" -ge 2 ] && break; sleep 1; done
      sleep 6
      picture evidence/81-restarted.png
      # Match only the restarted app: it runs from the JAR, not from this check's class path.
      if pgrep -fl -- "-Dtest.run=$work.*-jar .*Example.xml" > evidence/restarted.txt; then
        echo "PASS  the app restarted itself with the invoice"
      else echo "FAIL  no restarted app"; code=1; fi
      stop_app; sleep 2
      desktop german Example.xml || code=1
      cat evidence/german.log ;;
  esac
  if [ "$code" = 0 ]; then echo "PASS  $scenario"; else echo "FAIL  $scenario"; failed=1; fi
done
exit "$failed"
