#!/usr/bin/env bash
# Called only by the trusted main-branch publish job, after the signed build and tests.
set -euo pipefail
: "${GH_REPO:?Repository required}"
: "${VERSION:?Client version required}"
: "${GITHUB_SHA:?Build commit required}"
apk="${1:?Signed APK required}"
[[ -s "$apk" ]]
[[ "$GITHUB_SHA" =~ ^[0-9a-f]{40}$ ]]
if ! [[ "$VERSION" =~ ^(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})$ ]]; then
    echo "::error::Invalid client version."
    exit 1
fi
tag="client-v$VERSION"

# A failed lookup is a release failure, never permission to publish.
remote_tags="$(git ls-remote --tags --refs "https://github.com/$GH_REPO.git")"
if printf '%s\n' "$remote_tags" | awk -v ref="refs/tags/$tag" '$2==ref { found=1 } END { exit !found }'; then
    # Successful repeat runs are harmless. An incomplete tag must be repaired manually.
    if ! complete="$(gh api "repos/$GH_REPO/releases/tags/$tag" --jq '(.draft == false and .prerelease == false and any(.assets[]; .name == "Tablet-Manager-Client.apk" and .state == "uploaded" and .size > 0))')"; then
        echo "::error::Existing tag $tag has no accessible release; inspect GitHub before retrying."
        exit 1
    fi
    if [[ "$complete" == "true" ]]; then
        echo "Release $tag already published. No changes made."
        exit 0
    fi
    echo "::error::Existing release $tag is incomplete or unpublished; no changes made."
    exit 1
fi

# Do not mark an older build Latest, even if newer pushes finish their jobs first.
latest="$(printf '%s\n' "$remote_tags" |
    sed -nE 's#^[[:xdigit:]]+[[:space:]]+refs/tags/client-v((0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8}))$#\1#p' |
    sort -V | tail -n 1)"
if [[ -n "$latest" ]] && [[ "$(printf '%s\n%s\n' "$latest" "$VERSION" | sort -V | tail -n 1)" != "$VERSION" ]]; then
    echo "Newer client tag $latest already exists. Skipping old build $VERSION."
    exit 0
fi
asset="$(dirname "$apk")/Tablet-Manager-Client.apk"
cp -- "$apk" "$asset"
gh release create "$tag" "$asset" \
    --target "$GITHUB_SHA" --latest --title "Tablet Manager Client $VERSION" \
    --notes "Signierte Android-APK (Android 7.1+). Vorhandene App nicht deinstallieren. Installation als Update nur mit identischer App-Signatur. Details siehe README."
