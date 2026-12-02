# Hardening and completion cycle (after nightly 2)

Plan for the work after `v2.1.0-nightly.2`. It comes from the planning GPT's reply to the cycle report. The owner's phone findings
come first: no code that changes the nightly 2 baseline until they are recorded in [TEST_MATRIX](TEST_MATRIX.md). Read-only
investigation and test preparation may run meanwhile.

Testing limit: every result so far is from the emulator. Do not claim phone or real-camera validation for anything the owner has not run.

## Order

| Step | Work | Acceptance |
|---|---|---|
| 1 | Phone checklist ([DEVICE_TEST_CHECKLIST](DEVICE_TEST_CHECKLIST.md)), owner runs it | Every row filled in. Failures have steps and a screenshot |
| 2 | Fix confirmed regressions from step 1 | Each fix has a test or a recorded reproduction |
| 3 | Critical reliability: safe external-PDF overwrite, original-shrink crash window (C1, C2); restore validation (C3) | Failure-injection and corrupted-input tests pass. User data survives every failed operation. A failed restore leaves existing data untouched |
| 4 | HEIC and WebP imports (C4) | Sample files import, process, preview and export, or fail with a clear message |
| 5 | Reader: unlocked tabs and encrypted originals, expired grants, annotations across process death, search per tab | One regression test per item, including process recreation and permission loss |
| 6 | UIAutomator suite: ID card, tab state, back, password unlock, import and export, backup and restore, update and patch, glass menus | Repeatable emulator runs with recorded results. Physical-only checks listed |
| 7 | Three visual identity candidates, shown to the owner | Screenshots of Home, Files, Reader, Settings per direction. Owner picks one. No identity code before that |
| 8 | Implement the chosen identity | Components, accessibility checks, screenshots |
| 9 | Remaining UX audit items | See the classification below |
| 10 | Scan speed reassessment | Benchmark first. A lower-resolution detector stays on a branch unless it passes digest, SSIM, corner-accuracy and hard-sample checks, and a phone benchmark. A wrong crop rejects it |
| 11 | Release hardening: stable signing in a protected environment with required approval; nightlies stay automatic | Nightly flow unchanged. Stable waits for a click. Published tags and assets never move |
| 12 | Final independent audit (Codex) | No open critical data-integrity item, APK tested, limits written down |

Stable 2.1.0 is not published without the owner's approval. Final criteria: no open critical data-integrity issue, restore validates
its input, major reader flows pass, import compatibility documented and tested, ID card editing and merging correct, automated
regression coverage for the critical flows, the identity approved, the release pipeline reviewed, the generated APK tested, and
known limits written down.

## Visual identity directions

Three directions with different identities, not three colour themes. Each needs a palette with a dark counterpart, type, a signature
shape, button and card states, navigation, glass treatment, motion principles, an app icon direction, and Home, Files, Reader and
Settings mockups built from real Scanly screens.

1. **Precision / editorial.** Structured layouts, strong typography, quiet accent, document-first hierarchy.
2. **Liquid / glass.** Translucent layers, controlled depth, soft highlights, tunable surfaces.
3. **Modern minimal.** Restrained colour, geometric motifs, strong hierarchy, little decoration.

## UX audit, classification (from the state recorded at nightly 2; confirm each against the code before work)

| # | Finding | Status |
|---|---|---|
| 1 | One Files route key | Still valid |
| 2 | Review page delete confirmation | Fixed |
| 3 | Export sheet dismissal | Fixed for a running export. The missing-document message is unverified |
| 4 | Double Share tap | Still valid |
| 5 | Tool back targets | Still valid |
| 6 | Saved Files filters and layout | Still valid |
| 7 | Merge reselect and hint | Fixed |
| 8 | Reader scrubber target | Target fixed. Accessibility actions unverified |
| 9 | Camera Back and previous-draft dialog | Cancel added. "Review pages" and "Keep draft and exit" labels still open |
| 10 | Editor edits across process death | Still valid |
| 11 | ID side dialog dismissal | Fixed |
| 12 | Export in Review's action row | Still valid |
| 13 | Import progress | Still valid |
| 14 | Reader search per tab | Still valid |
| 15 | Reader lock tap | Fixed |
| 16 | Tool form state | Still valid |
| 17 | Viewer zoom state | Still valid |
| 18 | Glass contrast floor | Partly fixed (frost minimum 0.35). Reader chrome fallback needs a measurement on white and black pages |
| 19 | Crop handles for TalkBack | Still valid |
| 20 | Files no-results state | Fixed |
| 21 | Settings update card and Page tone row | Still valid |
| 22 | Reader tab titles and Bookmarks label | Still valid |
| 23 | Duplicate while queued | Still valid |
| 24 | IME padding and narrow layouts | Still valid |
| 25 | Whole-document delete wording | Still valid |

## Rules that carry over

Codex only through `codex exec` under `scripts/codex-usage.sh --gate`, no Agent-tool subagents; Codex reviews every data-integrity fix,
backup validation, format support, reader change, identity proposal, regression suite and release security change; no
Co-Authored-By lines; each commit substantial and pushed; published tags and assets never move.
