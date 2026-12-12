#!/usr/bin/env bash
# Publishes a new app version. Phones with the app then see "Update available" the next time the app opens.
#
#   1. Raise versionCode (by 1) and versionName in app/build.gradle.kts, commit.
#   2. ./release.sh "What is new, in one or two lines"
#
# Needs: the signing key outside this repo (C:/Android/keys), the GitHub CLI (gh) signed in, and a clean, pushed main branch.
# The APK is built on this PC; the key never goes to GitHub.
set -euo pipefail
cd "$(dirname "$0")"
NOTES="${1:?Say what is new, e.g. ./release.sh \"Faster leads page\"}"
REPO="rajvardhan4/Sales-CRM-APP"

NAME=$(sed -n 's/^ *versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts | head -1)
CODE=$(sed -n 's/^ *versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts | head -1)
[ -n "$NAME" ] && [ -n "$CODE" ] || { echo "versionName/versionCode not found"; exit 1; }
TAG="v$NAME"

[ -z "$(git status --porcelain)" ] || { echo "Commit your changes first."; exit 1; }
if gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then echo "$TAG is already published. Raise versionCode and versionName."; exit 1; fi
LAST=$(gh release view --repo "$REPO" --json assets -q '.assets[].name' 2>/dev/null | sed -n 's/^sales-pipeline-.*-\([0-9]*\)\.apk$/\1/p' | head -1 || true)
if [ -n "$LAST" ] && [ "$CODE" -le "$LAST" ]; then echo "versionCode $CODE must be higher than the published $LAST."; exit 1; fi

[ -f /c/Android/env.sh ] && . /c/Android/env.sh
gradle -q :app:testDebugUnitTest :app:assembleRelease

APK="app/build/outputs/apk/release/app-release.apk"
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | tail -1)
java -jar "$BT/lib/apksigner.jar" verify "$APK" || { echo "The APK is not signed. Is C:/Android/keys there?"; exit 1; }
OUT="app/build/sales-pipeline-$NAME-$CODE.apk"
cp "$APK" "$OUT"

git push -q origin HEAD:main
gh release create "$TAG" "$OUT" --repo "$REPO" --target main --title "Sales Pipeline $NAME" --notes "$NOTES"
echo "Published $TAG (versionCode $CODE). Phones see the update the next time the app opens."
