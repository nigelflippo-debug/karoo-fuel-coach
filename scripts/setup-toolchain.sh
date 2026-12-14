#!/usr/bin/env bash
# Installs a user-local JDK 17 and Android SDK for building Karoo extensions.
# No sudo, nothing outside $HOME. Re-running skips what is already installed.
#
#   scripts/setup-toolchain.sh                         # asks you to review each SDK licence
#   ACCEPT_ANDROID_LICENSES=1 scripts/setup-toolchain.sh   # accepts them all
#
# Overrides: KAROO_TOOLCHAIN_DIR (JDK location), ANDROID_HOME (SDK location).
set -euo pipefail

TOOLS_DIR="${KAROO_TOOLCHAIN_DIR:-$HOME/.local/share/karoo-toolchain}"
SDK_DIR="${ANDROID_HOME:-$HOME/Android/Sdk}"
PROJECT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
JDK_DIR="$TOOLS_DIR/jdk-17"
# platform-tools gives adb; build-tools 34 is AGP 8.6's default; karoo-ext itself
# compiles against android-34 (scripts/build-karoo-ext.sh).
SDK_PACKAGES=("platform-tools" "platforms;android-35" "platforms;android-34" "build-tools;34.0.0")

for cmd in curl tar unzip python3 sha256sum sha1sum; do
  command -v "$cmd" >/dev/null || { echo "missing required command: $cmd" >&2; exit 1; }
done

case "$(uname -m)" in
  x86_64) JDK_ARCH=x64 ;;
  aarch64 | arm64) JDK_ARCH=aarch64 ;;
  *) echo "unsupported architecture $(uname -m)" >&2; exit 1 ;;
esac

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

# --- JDK 17 (Eclipse Temurin) ------------------------------------------------
if [[ -x "$JDK_DIR/bin/java" ]]; then
  echo "JDK already installed at $JDK_DIR"
else
  echo "Downloading Temurin JDK 17..."
  curl -fsSL "https://api.adoptium.net/v3/assets/latest/17/hotspot?architecture=$JDK_ARCH&image_type=jdk&os=linux&vendor=eclipse" \
    -o "$TMP/jdk.json"
  read -r JDK_URL JDK_SHA < <(python3 -I -c '
import json, sys
p = json.load(open(sys.argv[1]))[0]["binary"]["package"]
print(p["link"], p["checksum"])' "$TMP/jdk.json")
  curl -fL --progress-bar -o "$TMP/jdk.tar.gz" "$JDK_URL"
  echo "$JDK_SHA  $TMP/jdk.tar.gz" | sha256sum -c -
  mkdir -p "$JDK_DIR"
  tar -xzf "$TMP/jdk.tar.gz" -C "$JDK_DIR" --strip-components=1
fi
export JAVA_HOME="$JDK_DIR"
export PATH="$JAVA_HOME/bin:$PATH"

# --- Android command-line tools ----------------------------------------------
SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"
if [[ -x "$SDKMANAGER" ]]; then
  echo "Android command-line tools already installed in $SDK_DIR"
else
  echo "Downloading Android command-line tools..."
  curl -fsSL https://dl.google.com/android/repository/repository2-3.xml -o "$TMP/repo.xml"
  read -r CLT_FILE CLT_SHA1 < <(python3 -I -c '
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for pkg in root.iter("remotePackage"):
    if pkg.get("path") == "cmdline-tools;latest":
        for a in pkg.iter("archive"):
            if a.findtext("host-os") == "linux":
                c = a.find("complete")
                print(c.findtext("url"), c.findtext("checksum"))
                sys.exit(0)
sys.exit("cmdline-tools;latest not found in repository index")' "$TMP/repo.xml")
  curl -fL --progress-bar -o "$TMP/clt.zip" "https://dl.google.com/android/repository/$CLT_FILE"
  echo "$CLT_SHA1  $TMP/clt.zip" | sha1sum -c -
  unzip -q "$TMP/clt.zip" -d "$TMP/clt"
  mkdir -p "$SDK_DIR/cmdline-tools"
  mv "$TMP/clt/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
fi

# --- SDK licences and packages ----------------------------------------------
if [[ "${ACCEPT_ANDROID_LICENSES:-}" == 1 ]]; then
  (yes || true) | "$SDKMANAGER" --sdk_root="$SDK_DIR" --licenses >/dev/null
else
  "$SDKMANAGER" --sdk_root="$SDK_DIR" --licenses
fi
"$SDKMANAGER" --sdk_root="$SDK_DIR" "${SDK_PACKAGES[@]}"

echo "sdk.dir=$SDK_DIR" > "$PROJECT_DIR/local.properties"

cat <<EOF

Toolchain ready.
  JDK:         $JDK_DIR
  Android SDK: $SDK_DIR  (written to local.properties)

In each new shell, before building:
  source scripts/env.sh
EOF
