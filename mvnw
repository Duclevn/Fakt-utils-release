#!/usr/bin/env sh
set -eu

BASE_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
MAVEN_VERSION="3.10.3"
MAVEN_HOME="$BASE_DIR/.mvn/apache-maven-$MAVEN_VERSION"
MAVEN_ZIP="$BASE_DIR/.mvn/apache-maven-$MAVEN_VERSION-bin.zip"
MAVEN_ZIP_TEMP="$MAVEN_ZIP.download"
MAVEN_URL="https://archive.apache.org/dist/maven/maven-3/$MAVEN_VERSION/binaries/apache-maven-$MAVEN_VERSION-bin.zip"
MAVEN_SHA512="008350813d96c3c8acfb9aab794f4ee6604d6834a48b313201a4dbd37836b65b1a116dd1f70a6352155fd9cde0296574beb00ee74e9d3484ecd233932d298fe9"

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

