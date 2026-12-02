# AGENTS.md

Instructions for coding agents working in this repository. The full rules are in [CLAUDE.md](CLAUDE.md); read it first.

- Scanly is an offline-first Android document scanner and PDF toolkit (Kotlin, Compose, Material 3, Room, OpenCV, PdfBox-Android).
  The only network code is the updater (`UpdatesViewModel`); `scripts/check-network.sh` enforces that.
- Dependencies must be Apache-2.0, MIT or BSD. Add a row to `docs/engineering/dependencies-licensing.md` first.
- Originals are immutable; processed copies and their parameters are stored beside them.
- Build and test: `./gradlew assembleDebug testDebugUnitTest lint`, or `bash scripts/check.sh` for the full gate.
- Do not run git commands, change files outside your brief, or touch `keystore.properties` and anything under `keystore/`.
- When asked to review, report findings with `file:line` evidence and a minimal fix. Do not rewrite working code to match your taste.
- Layout: `app/` shell and navigation, `core/*` shared logic, `feature/*` screens, `third_party/*` vendored native libraries,
  `build-logic/` Gradle conventions, `scripts/` shell and release tooling, `tools/` labs and generators, `docs/` documentation.
