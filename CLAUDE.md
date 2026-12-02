# CLAUDE.md — Paperless (Android document scanner + PDF toolkit)

Read this file at the start of every session, then read `docs/planning/tracker.md` to see where work stopped.

## What this project is
A personal, offline-only native Android app for one phone. It combines a CamScanner-style scanner, a local document library, and a lightweight PDF toolkit with a multi-tab reader. The full scope is in `docs/product/PRD.md`. The original brainstorms are in `docs/planning/brainstorm-transcript.md` and `docs/planning/pdf-tools-brainstorm.md`; the PRD wins wherever the two differ.

## Hard constraints (never break these)
- Offline-first. The only network use is the built-in updater (user decision, 2026-11-25): it asks GitHub's releases API for a newer stable version and downloads the APK, and the user can switch the automatic check off. No other network code anywhere (`scripts/check.sh` fails on any outside `UpdatesViewModel`). No backend, accounts, analytics, ads, or AI/LLM APIs.
- No watermark or branding of any kind on exported images or PDFs.
- Free, permissively licensed dependencies only (Apache-2.0, MIT, BSD). **No AGPL/GPL** (iText, MuPDF) and **no commercial SDKs** (Scanbot, Dynamsoft, Nutrient/PSPDFKit, Apryse). Every new dependency gets a row in `docs/engineering/dependencies-licensing.md` before it's added.
- Originals are immutable. Enhancement and cropping write processed copies plus parameters, so any page can be reprocessed later. Users can opt in to shrinking originals older than N days in Settings → Storage.
- Scanned documents are stored as page collections. A PDF is an export, never the source of truth.
- No heavy image work on the main thread. Use coroutines on `Dispatchers.Default`.
- Don't over-engineer. This is a single-user utility app: no microservices, no remote DB, no feature flags framework.

## Stack
Kotlin, Jetpack Compose, Material 3 (dynamic colour, edge-to-edge, predictive back), CameraX, OpenCV (official Maven AAR), Room, DataStore, Coil, Android `PdfRenderer` for viewing, PdfBox-Android for merge/split/compress/annotation flattening. Verify current stable versions at S1; don't trust versions remembered from training.

## Orchestration rules (the user's standing preferences; they apply to every session)
- **Opus 5.5 = orchestrator.** It plans, writes worker briefs, makes architecture decisions, designs and tunes the image-processing algorithms, integrates and merges, runs the build, verifies on the device, and updates the tracker. It keeps judgment-heavy work and hands off bulk work.
- **Autonomous mode (user's rule, 2026-11-22).** Work continuously through all phases until the app is done. Don't stop at milestones or wait for a "go". Make each decision yourself, pick the best option, and record it in `docs/planning/tracker.md`/docs. Only ask the user for things only they can do (real-phone photos and checks), via ntfy, without blocking other work.
- **Subagents (user's rule, 2026-11-22):** normally none, and bulk code goes to Codex workers. When Codex is exhausted or blocked, Opus does the work itself or uses **at most one Sonnet subagent at a time** (`model: "sonnet"`, effort medium, or high only when the task needs it). Never Opus subagents, and no workflows. Be frugal with tokens.
- **Codex workers** (`codex exec -m <terra|sol> --dangerously-bypass-approvals-and-sandbox -C <worktree> ...`; `terra` (gpt-6.1-terra; gpt-6.2-terra does not exist) for lighter tasks, `sol` (gpt-6.2-sol) for independent validation and review): for boilerplate and low-risk code, such as Room entities/DAOs, Compose screens built from the spec, Gradle setup, Python fixture generators, and unit tests.
  - On this Windows machine Codex's sandbox always ends up read-only (via `codex exec` and the Codex plugin alike, tested 2026-11-22), so workers run with the sandbox off (the user approved this). Each worker's limits come only from its brief: stay inside its worktree, no git commands. Review every diff, and check `git status` in the main checkout after each batch for stray changes.
  - Before every batch, run `bash scripts/codex-usage.sh --gate`. It prints how many Codex agents may start: **0 above 85% of the 5-hour window, 1 above 60%, otherwise 2.** At 0, dispatch nothing and wait for the reset. At weekly usage >= 85%, stop and ping the user. If the script fails or prints nothing, treat it as 0 and tell the user.
- **Claude usage:** claude-nap (`%LOCALAPPDATA%\claude-nap`) pauses at the 5-hour limit, takes 30–50 min pace naps when usage burns too fast, and stops at **85% weekly**. Follow its `[claude-nap]` instructions when a tool call is denied.
  - Each worker gets its own **git worktree and branch** (`wt/<task>`) and its own module or package, so parallel edits never touch the same files. Put briefs on disk under `work/briefs/` (one shared `BRIEF_COMMON.md` plus one brief per task). In the command, the prompt goes before any variadic `-i` flags, and stdin comes from `/dev/null`.
  - Worker output is a first draft. Opus reviews the diff, then runs `./gradlew assembleDebug testDebugUnitTest lint` before merging. Run a **second pass** (a review or hardening pass by a different worker) on anything non-trivial.
- **Notifications:** ping ntfy after each milestone, at blockers, and whenever user input is needed (the user is often away), not just at the end: `curl -d "<msg>" -H "Title: Paperless" https://ntfy.sh/<topic>` (the topic is kept in local notes, not in the repo).
- **Session end:** commit, update `docs/planning/tracker.md` (what's done, what's next, any surprises), and ping ntfy.

## Verification rules
- "It compiles" doesn't mean "it works". Image features must pass the fixture tests in `test-data/` (see `docs/engineering/testing-strategy.md`) **and** be checked on the emulator.
- **No adb access to the real phone.** The user won't enable Developer options. Automated checks run on an x86_64 emulator (Android 37; AVD name and SDK path are in local notes): start it with `emulator -avd <avd> -no-window -no-audio`, `adb install -r app/build/outputs/apk/debug/app-debug.apk`, drive it with `adb shell input ...`, then `adb exec-out screencap -p > shot.png` and actually look at the screenshot. Use `adb logcat` for crashes.
- The emulator has no webcam. Test camera flows with the virtual-scene camera (fixture images placed in the scene), import fixtures via `adb push`, or use a debug-only fake frame source. The user sideloads the APK on the phone for real-camera checks. Mark camera, lighting and performance features "emulator-verified, needs phone check" in the tracker until the user confirms them.
- Tune image algorithms in the Python harness (`tools/imaging-lab/`, opencv-python) on the fixture set, using contact sheets that Opus actually looks at. Port to Kotlin only after the results look right, then check that the Kotlin output matches the Python output on the same fixtures.
- Report honestly. If a feature only partly works (say, glare removal on large blown-out regions), write that in the tracker.

## Conventions
- Package: `dev.turjo.paperless` (it can change at the S1 gate).
- Multi-module Gradle with version catalog (`gradle/libs.versions.toml`). Module map in `docs/engineering/architecture.md`.
- `minSdk 31`, `targetSdk`/`compileSdk` = the latest stable version. ABIs: `arm64-v8a` (phones) + `x86_64` (emulator) only, to keep the OpenCV size down.
- Git: remote `origin` on GitHub (user request, 2026-11-22). Push `main` after each commit; never push gitignored secrets (keystore, real photos, app-testing, work/). Commit only on green builds. Each commit holds a meaningful, complete chunk of work (a feature slice, a module, a test suite); never commit a one- or two-line change on its own, and fold small fixes into the next real commit. Messages have a clear subject plus a body that says what changed and why. **No `Co-Authored-By` or other attribution lines.** The `main` branch always installs and runs.
