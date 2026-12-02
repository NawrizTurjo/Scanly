#!/usr/bin/env bash
# Starts a release: bumps gradle/version.properties, commits, tags and pushes. CI does the rest.
# Usage: bash scripts/release/new-release.sh 2.1.0-nightly.1     (or 2.1.0)
#
# Write docs/release/notes/<version>.md first if you want your own release notes; without it GitHub
# generates them. Stable versions are created as a draft that you publish by hand.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

version="${1:-}"
if ! [[ "$version" =~ ^(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)(-nightly\.[1-8])?$ ]]; then
  echo "Usage: $0 <2.1.0 | 2.1.0-nightly.N>  (no leading zeros, minor and patch below 100, nightly 1 to 8)"; exit 1
fi
if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
  echo "Commit or stash your changes first."; exit 1
fi
[ "$(git rev-parse --abbrev-ref HEAD)" = main ] || { echo "Release from main."; exit 1; }

git fetch -q origin main --tags
if git rev-parse -q --verify "refs/tags/v$version" > /dev/null || git ls-remote --exit-code --tags origin "refs/tags/v$version" > /dev/null 2>&1; then
  echo "Tag v$version already exists. Published tags never move; pick a new version."; exit 1
fi
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] \
  || { echo "Your main differs from origin/main. Pull or push first, so the release builds what you expect."; exit 1; }

printf 'versionName=%s\n' "$version" > gradle/version.properties
git add gradle/version.properties
[ -f "docs/release/notes/$version.md" ] && git add "docs/release/notes/$version.md"
git commit -m "Release $version"
git tag -a "v$version" -m "Scanly $version"
# One atomic push: the commit and the tag land together or not at all.
git push --atomic origin main "v$version"
echo "Pushed v$version. CI must pass on this commit before the release publishes. Watch it: gh run watch"
