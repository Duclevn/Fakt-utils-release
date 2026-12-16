#!/usr/bin/env sh
set -eu

BASE_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
MAVEN_VERSION="3.9.16"
MAVEN_HOME="$BASE_DIR/.mvn/apache-maven-$MAVEN_VERSION"
MAVEN_ZIP="$BASE_DIR/.mvn/apache-maven-$MAVEN_VERSION-bin.zip"
MAVEN_ZIP_TEMP="$MAVEN_ZIP.download"
MAVEN_URL="https://archive.apache.org/dist/maven/maven-3/$MAVEN_VERSION/binaries/apache-maven-$MAVEN_VERSION-bin.zip"
MAVEN_SHA512="ed41650d42485cfc243fad22158caf9cbb5dc408ce7a09ddb94dd42a019de929ca43065bfa450612cf12bf78b5cafa3884b96c090de326ff590448c933454af3"

verify_archive() {
  if command -v sha512sum >/dev/null 2>&1; then
    actual="$(sha512sum "$1" | awk '{print $1}')"
  elif command -v shasum >/dev/null 2>&1; then
    actual="$(shasum -a 512 "$1" | awk '{print $1}')"
  else
    echo "sha512sum or shasum is required to verify the Maven bootstrap archive" >&2
    exit 1
  fi
  if [ "$actual" != "$MAVEN_SHA512" ]; then
    echo "Maven archive SHA-512 mismatch at $1: $actual" >&2
    return 1
  fi
}

if [ ! -x "$MAVEN_HOME/bin/mvn" ]; then
  mkdir -p "$BASE_DIR/.mvn"
  if [ ! -f "$MAVEN_ZIP" ]; then
    if command -v curl >/dev/null 2>&1; then
      curl -fsSL "$MAVEN_URL" -o "$MAVEN_ZIP_TEMP"
    elif command -v wget >/dev/null 2>&1; then
      wget -q "$MAVEN_URL" -O "$MAVEN_ZIP_TEMP"
    else
      echo "curl or wget is required to download Maven" >&2
      exit 1
    fi
    if ! verify_archive "$MAVEN_ZIP_TEMP"; then
      rm -f "$MAVEN_ZIP_TEMP"
      exit 1
    fi
    mv "$MAVEN_ZIP_TEMP" "$MAVEN_ZIP"
  fi
  verify_archive "$MAVEN_ZIP"
  unzip -q -o "$MAVEN_ZIP" -d "$BASE_DIR/.mvn"
fi

exec "$MAVEN_HOME/bin/mvn" "$@"

