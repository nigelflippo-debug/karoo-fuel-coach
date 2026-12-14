#!/usr/bin/env bash
# Builds Hammerhead's karoo-ext library from source into .deps/m2, a local Maven
# repo that settings.gradle.kts reads. This replaces GitHub Packages, which needs
# a token even for public packages.
#
#   scripts/build-karoo-ext.sh            # builds the version in gradle/libs.versions.toml
#   scripts/build-karoo-ext.sh 1.1.11     # or a given release tag
#
# To upgrade: bump karooExt in gradle/libs.versions.toml, then rerun this.
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
VERSION="${1:-$(sed -n 's/^karooExt *= *"\(.*\)"/\1/p' "$PROJECT_DIR/gradle/libs.versions.toml")}"
[[ -n "$VERSION" ]] || { echo "could not read karooExt version from libs.versions.toml" >&2; exit 1; }

DEPS="$PROJECT_DIR/.deps"
SRC="$DEPS/karoo-ext-src/$VERSION"
REPO="$DEPS/m2"

if [[ -f "$REPO/io/hammerhead/karoo-ext/$VERSION/karoo-ext-$VERSION.aar" ]]; then
  echo "karoo-ext $VERSION already built in $REPO"
  exit 0
fi

if [[ ! -d "$SRC" ]]; then
  echo "Fetching karoo-ext $VERSION source..."
  git -c advice.detachedHead=false clone -q --depth 1 --branch "$VERSION" https://github.com/hammerheadnav/karoo-ext.git "$SRC"
fi

# Check the source really is the requested release before building it.
LIB_VERSION="$(sed -n 's/^val libVersion = "\(.*\)"/\1/p' "$SRC/lib/build.gradle.kts")"
[[ "$LIB_VERSION" == "$VERSION" ]] || { echo "source says libVersion=$LIB_VERSION, expected $VERSION" >&2; exit 1; }

echo "Building karoo-ext $VERSION..."
# Use this project's checksum-verified Gradle wrapper, not the one in the clone.
# Dummy USERNAME/TOKEN keep karoo-ext's own GitHub Packages repo declaration
# happy; the library's dependencies all come from Google Maven / Maven Central.
USERNAME=unused TOKEN=unused "$PROJECT_DIR/gradlew" --no-daemon -q -p "$SRC" \
  -Dmaven.repo.local="$REPO" :lib:publishToMavenLocal

ls "$REPO/io/hammerhead/karoo-ext/$VERSION/"
echo "karoo-ext $VERSION is in $REPO"
