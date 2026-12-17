#!/usr/bin/env bash
# Build the GraalVM native-image invoice worker for the current OS and CPU (Linux or macOS):
#   <NATIVE_WORKER_OUT>/peppol-utils-worker   the worker (one-shot, "--job <dir>")
#   <NATIVE_WORKER_OUT>/cacerts               JDK trust store for Peppol TLS
#   <NATIVE_WORKER_OUT>/*.so|*.dylib          JDK libraries the image loads, when emitted
# The worker is compiled from the original shaded desktop JAR. See
# facturx-desktop/native-worker/README.md.
#
# Environment:
#   GRAALVM_HOME             GraalVM JDK 25 with native-image (or set JAVA_HOME to it)
#   JAVA_HOME / JAVA25_HOME  JDK 25 for Maven and the trust store (when the JAR is built here)
#   NATIVE_WORKER_JAR        prebuilt original shaded desktop JAR (otherwise built with Maven)
#   NATIVE_WORKER_OUT        output directory (default facturx-desktop/target/native-worker)
#   NATIVE_WORKER_CACERTS    trust store to ship (default: lib/security/cacerts of the JDK 25)
#   NATIVE_WORKER_EXTRA_ARGS additional native-image arguments (diagnostic builds)
#
# Run ./build-native-worker.sh on Linux or macOS. Native worker CI builds and tests
# this worker on Linux by default and on macOS when selected for a manual run.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
native_dir="$root/facturx-desktop/native-worker"
out="${NATIVE_WORKER_OUT:-$root/facturx-desktop/target/native-worker}"

graal=""
if [[ -n "${GRAALVM_HOME:-}" && -x "$GRAALVM_HOME/bin/native-image" ]]; then
  graal="$GRAALVM_HOME"
elif [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/native-image" ]]; then
  graal="$JAVA_HOME"
fi
if [[ -z "$graal" ]]; then
  echo "ERROR: GraalVM JDK 25 with native-image was not found. Set GRAALVM_HOME to its directory." >&2
  exit 1
fi
if ! "$graal/bin/java" -version 2>&1 | grep -q '"25\.'; then
  echo "ERROR: $graal is not a GraalVM JDK 25 installation." >&2
  exit 1
fi

jar="${NATIVE_WORKER_JAR:-}"
if [[ -z "$jar" ]]; then
  if [[ -n "${JAVA25_HOME:-}" ]]; then
    export JAVA_HOME="$JAVA25_HOME"
  fi
  if [[ -z "${JAVA_HOME:-}" ]]; then
    echo "ERROR: Set JAVA_HOME or JAVA25_HOME to a JDK 25 to build the shaded JAR, or set NATIVE_WORKER_JAR." >&2
    exit 1
  fi
  # Maven must run on JDK 25 and never on GraalVM.
  if [[ "$JAVA_HOME" == "$graal" ]] || grep -qi '^IMPLEMENTOR=.*GraalVM' "$JAVA_HOME/release" 2>/dev/null; then
    echo "ERROR: Maven must not run on GraalVM ($JAVA_HOME). Set JAVA25_HOME to a JDK 25." >&2
    exit 1
  fi
  if ! grep -q '^JAVA_VERSION="25\.' "$JAVA_HOME/release" 2>/dev/null; then
    echo "ERROR: $JAVA_HOME is not a JDK 25 installation." >&2
    exit 1
  fi
  echo "Building the original shaded desktop JAR..."
  "$root/mvnw" -q -pl facturx-desktop -am -DskipTests package
  # The exact JAR of this project version, so a leftover JAR of another version is never picked.
  version="$(awk '/<artifactId>facturx-utils-parent<\/artifactId>/{f=1;next} f&&/<version>/{gsub(/.*<version>|<\/version>.*/,"");print;exit}' "$root/pom.xml")"
  jar="$root/facturx-desktop/target/fakt-utils-$version.jar"
fi
if [[ -z "$jar" || ! -f "$jar" ]]; then
  echo "ERROR: The shaded desktop JAR was not found." >&2
  exit 1
fi

cacerts="${NATIVE_WORKER_CACERTS:-}"
if [[ -n "$cacerts" && ! -f "$cacerts" ]]; then
  echo "ERROR: NATIVE_WORKER_CACERTS names a file that does not exist: $cacerts" >&2
  exit 1
fi
if [[ -z "$cacerts" && -n "${JAVA25_HOME:-}" ]]; then cacerts="$JAVA25_HOME/lib/security/cacerts"; fi
if [[ -z "$cacerts" && -n "${JAVA_HOME:-}" ]]; then cacerts="$JAVA_HOME/lib/security/cacerts"; fi
if [[ -z "$cacerts" || ! -f "$cacerts" ]]; then cacerts="$graal/lib/security/cacerts"; fi
if [[ ! -f "$cacerts" ]]; then
  echo "ERROR: No cacerts trust store found. Set NATIVE_WORKER_CACERTS." >&2
  exit 1
fi

# -march=compatibility keeps the image runnable on any x86-64 CPU; other CPUs use their default.
march=()
case "$(uname -m)" in
  x86_64|amd64) march=(-march=compatibility) ;;
esac

# NATIVE_WORKER_OUT may name any folder: delete only the default one, an empty one or an earlier build.
if [[ -d "$out" && "$(cd "$out" && pwd)" != "$root/facturx-desktop/target/native-worker" \
  && ! -e "$out/peppol-utils-worker" && -n "$(ls -A "$out")" ]]; then
  echo "ERROR: $out is not empty and holds no earlier build. Choose a new or empty output folder." >&2
  exit 1
fi
rm -rf "$out"
mkdir -p "$out"

echo "Using GraalVM: $graal"
echo "Compiling $jar"
# shellcheck disable=SC2086  # NATIVE_WORKER_EXTRA_ARGS is a deliberate word-split list
"$graal/bin/native-image" "@$native_dir/native-image.args" "${march[@]}" \
  "-H:ConfigurationFileDirectories=$native_dir/metadata/generated,$native_dir/metadata/manual" \
  ${NATIVE_WORKER_EXTRA_ARGS:-} \
  -cp "$jar" -o "$out/peppol-utils-worker" com.facturxutils.desktop.worker.InvoiceWorkerMain

cp "$cacerts" "$out/cacerts"

# A missing job must end with exit code 2 (usage or request error) without opening anything.
set +e
"$out/peppol-utils-worker" --job "${TMPDIR:-/tmp}/peppol-utils-no-such-job"
status=$?
set -e
if [[ "$status" -ne 2 ]]; then
  echo "ERROR: The native worker did not exit with code 2 for a missing job (got $status)." >&2
  exit 1
fi

echo "SUCCESS: native worker built in $out"
