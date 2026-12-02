# Releasing Scanly

A release starts with a tag. GitHub Actions builds, signs, patches and publishes; you only decide the version
and, for a stable release, press the final button.

## Versions

| Tag | Meaning | What CI does |
|---|---|---|
| `v2.1.0-nightly.1` | Test build (nightly 1 to 8) | Publishes a **pre-release** at once |
| `v2.1.0` | Stable | Creates a **draft**; you publish it after a look at the assets |

`versionCode` comes from the version name, so nobody edits it: `(major*10000 + minor*100 + patch) * 10 + stage`,
where stage is the nightly number (1 to 8) or 9 for stable. 2.1.0-nightly.1 is 201001 and 2.1.0 is 201009.
A nightly therefore always sorts below its release, and every later version sorts above both.

## Cutting a release

```bash
# optional: write docs/release/notes/2.1.0-nightly.1.md (without it GitHub generates the notes)
bash scripts/release/new-release.sh 2.1.0-nightly.1
gh run watch
```

The script refuses a dirty tree, a branch other than `main`, a local `main` that differs from `origin/main`, and a tag that already exists
(locally or on GitHub). It bumps `gradle/version.properties`, commits, tags and pushes both in one atomic push. For a dry run that publishes nothing, run the
**Release** workflow by hand (Actions > Release > Run workflow) with a version: it builds, signs and patches
everything and keeps the files as a workflow artifact for two weeks.

## What the pipeline does

1. **Check the ref and the version.** A release tag must sit on `main`, carry a canonical version (no leading zeros, minor and
   patch below 100, nightly 1 to 8) and match `gradle/version.properties`. A manual dry run must start from `main`.
2. **Build and sign.** Unit tests, then `assembleRelease` with the key from the repository secrets. The job checks the version
   name and the version code inside the APK, refuses a debug-signed APK, and deletes the key files at the end even on failure.
3. **Patches.** `scripts/release/make_patches.py` downloads the published APKs of the supported base releases, checks that each
   one has the same signing certificate as the new APK (a mismatch stops the release), builds a delta patch for each and proves it
   by rebuilding the new APK byte for byte. A base release without the exact APK asset is skipped and its users take the full APK.
4. **Publish.** The job waits for CI to pass on the same commit, then creates the release as a draft with every asset attached,
   compares the uploaded names and sizes with the build, and only then publishes (nightly) or leaves the draft for you (stable).
   A release that already exists stops the workflow: published tags and assets are never replaced. If the asset check fails the
   draft stays unpublished; delete it and release the next version.

All actions are pinned to commit SHAs (Dependabot proposes updates monthly) and `bsdiff4` to an exact version. The Gradle
distribution is pinned by SHA-256 in `gradle/wrapper/gradle-wrapper.properties`.

## Supported upgrade paths

Patches go from the newest 3 published releases below the new version, plus the newest stable one below it.
Anyone else downloads the full APK; the updater falls back to it on its own, for any patch failure too.
A patch that is more than 80% of the APK size is not worth shipping and is skipped.

Asset names are the contract with the in-app updater (`feature/settings/.../UpdateRelease.kt`) and must not change:

- `Scanly-<version>-arm64.apk`
- `Scanly-<version>-from-<installed version>.patch`

Also attached: `SHA256SUMS.txt` and `update-manifest.json` (sizes and hashes of the APK and each patch).

## Repository secrets

Set once, with the keystore kept outside the repository:

| Secret | Content |
|---|---|
| `SCANLY_KEYSTORE_BASE64` | the keystore file, base64 encoded |
| `SCANLY_KEYSTORE_PASSWORD` | store password |
| `SCANLY_KEY_ALIAS` | key alias |
| `SCANLY_KEY_PASSWORD` | key password |

Only the release workflow reads them, and only on a tag push or a manual run by someone with write access.
Pull requests (including from forks) never see them. Keep a private backup of the keystore: a new key means
nobody can update in place.

## Your approvals

- Choosing the version and pushing the tag (the script above).
- Publishing a stable draft.
- Nothing else for a nightly.

## Fixing a bad release

Never move a tag or replace an asset. Ship the next version: a patch release for a stable build, the next
nightly number for a test build.
