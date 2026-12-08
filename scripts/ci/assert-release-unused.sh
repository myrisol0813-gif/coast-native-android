#!/usr/bin/env bash
set -euo pipefail
tag="$1"
[[ "$tag" =~ ^coast-v1-closeout-native-[1-9][0-9]*$ ]]
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
acceptance="coast-post-v1-acceptance-${tag##*-}"
for endpoint in "releases/tags/$tag" "git/ref/tags/$tag" "releases/tags/$acceptance" "git/ref/tags/$acceptance"; do
  if gh api "repos/$GITHUB_REPOSITORY/$endpoint" >"$tmp/result" 2>"$tmp/error"; then
    echo 'RELEASE_CODE_OCCUPIED'; exit 1
  elif ! grep -Fq 'HTTP 404' "$tmp/error"; then
    echo 'RELEASE_CODE_LOOKUP_UNVERIFIED'; exit 1
  fi
done
echo RELEASE_CODE_UNUSED
