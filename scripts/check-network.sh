#!/usr/bin/env bash
# Network guard: the app may hold INTERNET only for the updater, and only UpdatesViewModel may open connections.
# Needs a merged manifest, so run after a Gradle build (CI runs it after assembleDebug).
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
merged=$(find app/build/intermediates -name AndroidManifest.xml -path "*merged_manifest*" 2>/dev/null | head -1)
if [ -z "$merged" ]; then echo "FAIL: merged manifest not found"; exit 1; fi
grep -q "android.permission.INTERNET" "$merged" || { echo "FAIL: the updater needs INTERNET in $merged"; exit 1; }
# Network code may live only in the updater; anything else that opens a connection fails the check.
net=$(grep -rlE 'HttpURLConnection|openConnection\(|java\.net\.Socket|okhttp3|io\.ktor' --include=*.kt app core feature \
  | grep -v "/build/" | grep -v "feature/settings/src/main/kotlin/dev/turjo/paperless/feature/settings/UpdatesViewModel.kt" || true)
if [ -n "$net" ]; then echo "FAIL: network code outside the updater:"; echo "$net"; exit 1; fi
echo "ok ($merged)"
