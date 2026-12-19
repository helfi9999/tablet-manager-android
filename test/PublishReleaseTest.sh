#!/usr/bin/env bash
# No network, private key or GitHub token. The commands below are simulated.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
script="$here/../scripts/publish-client-release.sh"
tmp="$(mktemp -d "$PWD/.release-test.XXXXXX")"
trap 'rm -rf -- "$tmp"' EXIT
mkdir "$tmp/bin"
export GH_REPO="example/test" VERSION="0.2.5" GITHUB_SHA="1111111111111111111111111111111111111111"
export TEST_LOG="$tmp/gh-calls" TEST_TAGS="$tmp/tags"
printf 'signed test fixture\n' > "$tmp/app-release.apk"
cat > "$tmp/bin/git" <<'STUB'
#!/usr/bin/env bash
set -eu
[[ "$1" == ls-remote && "$2" == --tags && "$3" == --refs ]]
if [[ "${TEST_LOOKUP_FAILURE:-0}" == 1 ]]; then exit 128; fi
cat "$TEST_TAGS"
STUB
cat > "$tmp/bin/gh" <<'STUB'
#!/usr/bin/env bash
set -eu
case "$1" in
  api)
    if [[ "${TEST_API_FAILURE:-0}" == 1 ]]; then exit 1; fi
    echo "${TEST_COMPLETE:-true}"
    ;;
  release)
    [[ "$2" == create ]]
    printf '%s\n' "$@" >> "$TEST_LOG"
    ;;
  *) exit 99 ;;
esac
STUB
chmod +x "$tmp/bin/git" "$tmp/bin/gh"
export PATH="$tmp/bin:$PATH"
# New client, existing unrelated adapter and lower client tags.
printf '%s\trefs/tags/v0.9.9\n%s\trefs/tags/client-v0.2.4\n' "$GITHUB_SHA" "$GITHUB_SHA" > "$TEST_TAGS"
bash "$script" "$tmp/app-release.apk"
grep -Fx 'client-v0.2.5' "$TEST_LOG" >/dev/null
grep -Fx -- '--latest' "$TEST_LOG" >/dev/null
cmp "$tmp/app-release.apk" "$tmp/Tablet-Manager-Client.apk"
rm "$TEST_LOG"
# Same tag after the first publish: skip without attempting to replace asset.
printf '%s\trefs/tags/client-v0.2.5\n' "$GITHUB_SHA" >> "$TEST_TAGS"
bash "$script" "$tmp/app-release.apk"
[[ ! -e "$TEST_LOG" ]]
# Incomplete release and missing/failed API lookup must fail closed.
if TEST_COMPLETE=false bash "$script" "$tmp/app-release.apk" >"$tmp/expected-failure.log" 2>&1; then exit 1; fi
if TEST_API_FAILURE=1 bash "$script" "$tmp/app-release.apk" >"$tmp/expected-failure.log" 2>&1; then exit 1; fi
[[ ! -e "$TEST_LOG" ]]
# Numeric ordering: 0.2.10 is newer than 0.2.5.
printf '%s\trefs/tags/client-v0.2.10\n' "$GITHUB_SHA" > "$TEST_TAGS"
bash "$script" "$tmp/app-release.apk"
[[ ! -e "$TEST_LOG" ]]
if TEST_LOOKUP_FAILURE=1 bash "$script" "$tmp/app-release.apk" >"$tmp/expected-failure.log" 2>&1; then exit 1; fi
if VERSION='0.2.5-beta' bash "$script" "$tmp/app-release.apk" >"$tmp/expected-failure.log" 2>&1; then exit 1; fi
[[ ! -e "$TEST_LOG" ]]
echo "PublishReleaseTest passed (new, duplicate, incomplete, missing, stale, lookup failure, invalid version)"
