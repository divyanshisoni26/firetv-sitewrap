#!/bin/bash
# Publishes each APK in out/builds.tsv to the GitHub release app-<slug>, so it can be
# installed from the TV with the Downloader app and found by the app's update check.
# Needs GH_TOKEN and GITHUB_REPOSITORY.
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/stdout}"
{
    echo "## Your apps"
    echo
    echo "| App | Install on the TV with Downloader | Version |"
    echo "|---|---|---|"
} >> "$SUMMARY"
while IFS=$'\t' read -r slug vcode name; do
    tag="app-$slug"
    apk="$HERE/out/$slug.apk"
    notes="$name, built from ${GITHUB_SHA:-local} for Fire TV.

versionCode: $vcode"
    if gh release view "$tag" >/dev/null 2>&1; then
        # Upload first, then bump the version in the notes, so the app never sees a version without its file.
        gh release upload "$tag" "$apk" --clobber
        gh release edit "$tag" --notes "$notes" --title "$name (TV app)"
    else
        gh release create "$tag" "$apk" --title "$name (TV app)" --notes "$notes" --prerelease
    fi
    link="https://github.com/$GITHUB_REPOSITORY/releases/download/$tag/$slug.apk"
    echo "| $name | \`$link\` | $vcode |" >> "$SUMMARY"
    echo "published $name: $link"
done < "$HERE/out/builds.tsv"
{
    echo
    echo "On the Fire TV, open **Downloader**, type the link above and choose **Install**."
    echo "Apps that are already installed offer the update by themselves within 12 hours, or straight away from **Menu > Check for updates**."
} >> "$SUMMARY"
