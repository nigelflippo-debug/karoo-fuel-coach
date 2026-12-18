#!/usr/bin/env bash
# Publish a Fuel Coach release to the public repo named in extensions/fuel-coach/store.json:
#
#   1. builds and tests the release APK, and checks it is signed with the release key
#      (signingCertSha256 in store.json), so a debug-signed APK can never go out;
#   2. writes manifest.json (KarooAppManifest), which Karoo reads to offer updates;
#   3. copies a snapshot of this repo's committed files to the public repo, as one commit
#      under your GitHub no-reply address (this repo's history and email stay private);
#   4. creates GitHub release v<version> with the APK and manifest.json attached.
#
# Usage: scripts/release-fuel-coach.sh [--dry-run | --source-only]
#   --dry-run      build and write the files to build/release/fuel-coach/<version>/, publish nothing.
#   --source-only  only step 3: update the public repo's source (and its docs/ landing page)
#                  without a new release. Karoo users see no update.
#
# Before running: bump versionCode and versionName in extensions/fuel-coach/build.gradle.kts,
# write extensions/fuel-coach/release-notes/<version>.md, and commit everything.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$(pwd)
# shellcheck source=env.sh
source scripts/env.sh

DRY_RUN=0 SOURCE_ONLY=0
case "${1:-}" in
    --dry-run) DRY_RUN=1 ;;
    --source-only) SOURCE_ONLY=1 ;;
    "") ;;
    *) echo "usage: $0 [--dry-run | --source-only]" >&2; exit 2 ;;
esac
die() { echo "release: $*" >&2; exit 1; }

# Copy the committed tree into the public repo as one commit (subject, body).
snapshot() {
    local login noreply
    login=$(gh api user --jq .login)
    noreply="$(gh api user --jq .id)+$login@users.noreply.github.com"
    WORK=$(mktemp -d)
    trap 'rm -rf "$WORK"' EXIT
    git clone -q "https://github.com/$REPO.git" "$WORK/public" 2>/dev/null || die "can't clone $REPO"
    (cd "$WORK/public" && git checkout -q -B main && git rm -rq --ignore-unmatch .)
    git archive HEAD | tar -x -C "$WORK/public"
    (
        cd "$WORK/public"
        git add -A
        if git diff --cached --quiet; then
            echo "release: source unchanged since the last snapshot"
        else
            git -c user.name="$login" -c user.email="$noreply" commit -q -m "$1" ${2:+-m "$2"}
        fi
        git push -q origin main
    )
    echo "release: pushed source snapshot to $REPO"
}

STORE=extensions/fuel-coach/store.json
store() { jq -r "$1" "$STORE"; }
REPO=$(store .repo)
PACKAGE=$(store .packageName)
CERT=$(store .signingCertSha256)

if [[ $DRY_RUN == 0 ]]; then
    git diff --quiet && git diff --cached --quiet || die "uncommitted changes: commit first"
    [[ -z "$(git ls-files --others --exclude-standard)" ]] || die "untracked files: commit or ignore them first"
fi

if [[ $SOURCE_ONLY == 1 ]]; then
    snapshot "Update source ($(git rev-parse --short HEAD))" ""
    exit 0
fi

echo "release: building and testing"
# clean: Kotlin inlines BuildConfig constants, so an incremental build can keep an old version string
./gradlew --no-daemon -q clean test :extensions:fuel-coach:assembleRelease
APK=extensions/fuel-coach/build/outputs/apk/release/fuel-coach-release.apk
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)

BADGING=$("$BT/aapt2" dump badging "$APK" | sed -n 1p)
GOT_PACKAGE=$(sed -E "s/^package: name='([^']*)'.*/\1/" <<<"$BADGING")
VERSION_CODE=$(sed -E "s/.* versionCode='([0-9]*)'.*/\1/" <<<"$BADGING")
VERSION=$(sed -E "s/.* versionName='([^']*)'.*/\1/" <<<"$BADGING")
[[ "$GOT_PACKAGE" == "$PACKAGE" ]] || die "APK package $GOT_PACKAGE, store.json says $PACKAGE"
GOT_CERT=$("$BT/apksigner" verify --print-certs "$APK" | sed -nE 's/^Signer #1 certificate SHA-256 digest: //p')
[[ "$GOT_CERT" == "$CERT" ]] || die "APK is not signed with the release key (got ${GOT_CERT:-none}). Is ~/.config/karoo-signing/fuel-coach-release.properties present?"

TAG="v$VERSION"
NOTES=extensions/fuel-coach/release-notes/$VERSION.md
[[ -s "$NOTES" ]] || die "write $NOTES first"
grep -q "Version $VERSION," docs/index.html || die "update the version and APK name in docs/index.html to $VERSION first"

OUT=build/release/fuel-coach/$VERSION
rm -rf "$OUT"; mkdir -p "$OUT"
APK_NAME="fuel-coach-$VERSION.apk"
cp "$APK" "$OUT/$APK_NAME"
RAW="https://raw.githubusercontent.com/$REPO/$TAG"
# latestApkUrl is the versioned download URL: Karoo follows only one redirect, and
# .../releases/latest/download/... takes two.
jq -n \
    --slurpfile s "$STORE" \
    --rawfile notes "$NOTES" \
    --arg apk "https://github.com/$REPO/releases/download/$TAG/$APK_NAME" \
    --arg version "$VERSION" --argjson code "$VERSION_CODE" --arg raw "$RAW" '
    $s[0] as $s | {
        label: $s.label,
        packageName: $s.packageName,
        latestApkUrl: $apk,
        latestVersion: $version,
        latestVersionCode: $code,
        iconUrl: "\($raw)/\($s.icon)",
        developer: $s.developer,
        description: $s.description,
        releaseNotes: ($notes | rtrimstr("\n")),
        screenshotUrls: [$s.screenshots[] | "\($raw)/\(.)"],
        tags: $s.tags
    }' > "$OUT/manifest.json"
echo "release: $PACKAGE $VERSION (code $VERSION_CODE), signed with the release key"
echo "release: wrote $OUT/$APK_NAME and $OUT/manifest.json"

if [[ $DRY_RUN == 1 ]]; then
    echo "release: dry run, nothing published"
    exit 0
fi

gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1 && die "$REPO already has release $TAG: bump the version"

snapshot "Fuel Coach $VERSION" "$(cat "$ROOT/$NOTES")"

gh release create "$TAG" --repo "$REPO" --target main --latest \
    --title "Fuel Coach $VERSION" --notes-file "$NOTES" \
    "$OUT/$APK_NAME" "$OUT/manifest.json"
git tag "fuel-coach-$TAG" 2>/dev/null || true

# Check what Karoo will fetch.
MANIFEST_URL="https://github.com/$REPO/releases/latest/download/manifest.json"
curl -fsSL "$MANIFEST_URL" | jq -e --argjson code "$VERSION_CODE" '.latestVersionCode == $code' >/dev/null \
    || die "published, but $MANIFEST_URL doesn't serve this version yet: check the release"
read -r STATUS REDIRECTS < <(curl -sL -o /dev/null -w '%{http_code} %{num_redirects}\n' \
    "https://github.com/$REPO/releases/download/$TAG/$APK_NAME")
[[ "$STATUS" == 200 && "$REDIRECTS" -le 1 ]] || die "APK URL answered $STATUS after $REDIRECTS redirects"
echo "release: $TAG is live: https://github.com/$REPO/releases/tag/$TAG"
