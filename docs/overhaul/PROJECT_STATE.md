# Project state: 2.1 cycle

Baseline: v2.0.0. Updated 2026-12-02. Labels as in the [README](README.md).

## Done

| Item | Status |
|---|---|
| ID card sheet follows side edits: busy state, rebuild after delete, repair of interrupted refresh, split guard, proportional crops | implemented, unit-tested, emulator-verified for filter, crop and delete, reviewed |
| Tab state kept across tab switches; Home under the visible tab; back goes Home, then out | implemented, emulator-verified, reviewed (see "Known gaps") |
| Settings regrouped (Appearance first, Updates and About last) | implemented, emulator-verified |
| Glass blur and frost sliders, minimum frost 0.35 | implemented, unit-tested (settings), emulator-checked that the controls render |
| Reader unlocks password-protected PDFs in place | implemented, emulator-verified (wrong and right password), unit-tested (ViewModel decisions) |
| Images to PDF upright for EXIF orientations | implemented, unit-tested for all eight |
| Share isolation, XMP after metadata edit, export refuses stale pixels, export sheet dismissal, Merge picker | implemented; share, XMP and stale export unit-tested; Merge emulator-verified |
| Review delete confirmation, reader lock tap, scrubber target, Files no-results, ID side dialog, camera Cancel, auto-capture reset, updater fallback and exact asset name | implemented; auto-capture and ID dialog unit-tested; the rest compile-only |
| Press feedback on cards and shortcut tiles | implemented, compile-only |
| Deskew no longer clones the page when it skips | implemented, imaging parity suite passes |
| Repository restructure, licence, community files, version single source | implemented |
| CI (build, tests, lint, network guard) and release pipeline (sign, patch, draft or pre-release) | implemented; CI green; release workflow dry-run twice and run for real on GitHub Actions (see TEST_MATRIX) |

## Known gaps, in the order I would take them

1. **Needs your phone:** real-camera behaviour of auto-capture, ID side flow, book and whiteboard; the updater applying a patch on a phone; glass legibility over real scans; TalkBack.
2. **UX audit, not done:** one Files route key (Home search vs the tab, #1), editor edit state across process death (#10), import progress (#13), tool form state (#16), viewer zoom state (#17), crop handles for TalkBack (#19), Undo after whole-document delete from the detail screen (#25). Done in nightly 3: Share and Duplicate guards (#4, #23), tool Back target (#5), Files layout and sort memory (#6), Export in Review (#12), reader search per tab (#14), IME padding in Settings (#24).
3. **Reliability audit, not done:** book and whiteboard preparation across process death (H1), partial multi-file saves (H4), OOM on huge inputs beyond the image import cap (H5), per-output reload in PDF split (H8), lock recovery (H10), repair of library rows that an older restore left with damaged files, cleanup of the old original when the app dies between the shrink commit and the delete, cleanup of managed reader copies, and the medium and low items. Done in nightly 3: external overwrite (C1), original shrink (C2), restore validation (C3), image formats (C4, HEIC untested), signature backup (H3), expired reader grants (H6), unsaved annotations (M8). Each has a reproduction in [audits/reliability-audit.md](audits/reliability-audit.md).
4. **Performance:** the review found no large output-identical win left. Not done: reuse of JPEG bytes for PDF plus JPG export, preview reuse, strided luma, ingest without a second copy. Full detection of an imported 12 MP page is still about 2 s on the emulator (a live hint refines in about 0.12 s).
5. **Navigation:** external intents still reset the screen chain (M5); stale detail callbacks can append duplicate keys on rapid taps (L4, suspected).
6. **Release:** signing credentials are repository secrets, not a protected environment; the open Dependabot pull request bumps actions that are now SHA-pinned and should be closed.
7. **Look:** no new visual identity or motif. See DECISIONS 13.

## Released

`v2.1.0` (stable, created as a draft for the owner to publish) closes the 2.1 cycle. It follows nightlies 1 to 5; the release notes are in [../release/notes/2.1.0.md](../release/notes/2.1.0.md).

[`v2.1.0-nightly.3`](https://github.com/NawrizTurjo/Scanly/releases/tag/v2.1.0-nightly.3) (pre-release, 2026-12-02): data-integrity fixes, discoverability changes and the emulator smoke suite. Patches from 2.0.0, nightly 1 and nightly 2 (1.5 to 1.6 MB). Updated in-app from nightly 2 on the emulator.

[`v2.1.0-nightly.1`](https://github.com/NawrizTurjo/Scanly/releases/tag/v2.1.0-nightly.1) (pre-release, 2026-12-02), cut with `scripts/release/new-release.sh`. The in-app update from 2.0.0 was run end to end on the emulator. See [RELEASING](../release/RELEASING.md). Do not cut a second nightly until the phone test of this one brings findings.
