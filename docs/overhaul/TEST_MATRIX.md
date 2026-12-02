# Test matrix (2.1 cycle)

How each area was checked. **Unit** = JVM tests in the Gradle gate. **Emulator** = driven by hand on the Pixel 8 Pro API 37 emulator
with uiautomator and screenshots. **Static** = an independent Codex review of the source (not a run). **Phone** = needs the owner's phone.
A row says only what was done; nothing here is claimed for a real camera or real providers.

| Area | Check | Result |
|---|---|---|
| ID card: filter edit of a side | Emulator, before and after the fixes | The merged sheet followed the edit |
| ID card: crop edit (Full) of a side | Emulator | The merged sheet followed the edit |
| ID card: delete a side | Emulator, then unit | Found stale (old sheet kept both cards). Fixed; the sheet now rebuilds with the remaining side. Unit tests: stale hash, older-than-sides repair, refresh after delete |
| ID card: non-card-shaped crop | Unit (fit-inside) | Keeps proportions; card-shaped crops fill the slot as before |
| ID card: split across saved groups | Static | Reported as a way to detach a sheet; save now refuses such a split. Not run on the emulator |
| ID card: sheet shows updating while a side renders | Compile only; static review | No test and not observed: a render on the emulator finishes too fast to see the state |
| Tab state (scroll, back) | Emulator | Settings scroll position kept across a trip to Home; back from Settings and Reader goes Home; back on Home leaves the app |
| Menu opened from a glass bar (Document screen More menu), dark with glass | Emulator | Was see-through (owner report); now solid and readable after the fix |
| Settings order and glass sliders | Emulator screenshot | Appearance first; sliders appear with Glass on. Extreme slider values not judged visually |
| Merge PDFs | Emulator | 15 + 6 pages merged into 21; Choose PDFs again and Merge PDFs labels present; opens in Reader |
| Reader: password-protected PDF | Emulator | Unlock dialog; wrong password stays open with an error; right password opens the PDF |
| Reader: scrubber, lock tap, search empty state | Unit/compile only | Not exercised by hand |
| Export: dismissal while running, stale-pixel refusal | Unit (stale refusal); sheet dismissal not exercised | Partial |
| Images to PDF with EXIF orientation 1 to 8 | Unit (Robolectric): page orientation (portrait vs landscape) per orientation | Passes. Pixel content of the mirrored cases not compared |
| PDF metadata and XMP | Unit | Info edit drops the stale XMP packet |
| Single-page share isolation | Unit | Two shares with the same name keep their own bytes |
| Auto-capture after a short outline loss | Unit (state machine) | A nearly identical next sheet is captured; a sheet that stays in view is captured once. Needs phone |
| Updater end to end | Emulator, against the published releases | The published 2.0.0 offered 2.1.0-nightly.1 with a 1.47 MB patch (full app 32.68 MB), applied it, passed the archive check, and Android installed it over 2.0.0 (versionCode 201001). The arm64 build ran under the x86_64 emulator's translation. Not run on a phone |
| Release pipeline, real run | Tag v2.1.0-nightly.1 | Built, signed, patched (3 patches, 1.5 MB each), waited for CI, uploaded as a draft, asset names and sizes checked, then published as a pre-release; 2.0.0 stayed Latest |
| Release pipeline, dry runs | GitHub Actions dry run (workflow_dispatch), twice | Built and signed with the owner's key (certificate matches the published releases), version and signature checks passed, 3 patches of 1.3 to 1.5 MB built and verified by round trip, nothing published |
| Imaging parity (scan output identical) | Instrumented suite on the emulator after the deskew change | Passed |
| Scan speed baseline (12 MP page, x86_64 emulator) | ScanSpeedTest | Full detection 1.8 to 2.1 s; refine from a live hint 0.12 s; render 0.45 to 0.85 s |
| Unit gate | `./gradlew assembleDebug testDebugUnitTest lint` locally and in CI | Green |

## Phone results (owner, nightly 2)

The owner ran the checklist on the Pixel 8 Pro and reported, in their words, that the listed features "mostly work fine" and still need
UX improvements. They did not give a row-by-row result, so the phone checklist rows stay unmarked
unless a finding below names them. Two defects came out of it:

| Finding | Cause | Status |
|---|---|---|
| Signature is hard to reach, and so are the other annotations. The annotate menu looks bad | The tool chips scrolled sideways inside a card, with Signature last and off screen; a second tonal card stacked on the glass bar; colours and thickness showed for tools that do not use them | Annotation bar rebuilt (title row with Undo, Redo, Done; Sign pinned; hint line). "Sign this PDF" added to the reader menu. Emulator-verified for both routes. Needs the owner to judge the look on the phone |
| Choosing a tool opens a page whose only content is a Choose PDF button | The picker was behind a button | The picker opens with the tool. Cancel returns to the tool list. Emulator-verified for Compress, cancel and pick |

## Nightly 3 additions

| Area | Check | Result |
|---|---|---|
| External PDF overwrite | Unit (Robolectric, file-backed provider) | Normal overwrite leaves no recovery files; a provider that truncates and then dies is recovered by a new service instance (original bytes back); an unreadable edit leaves the target untouched. Not run against a real provider |
| Original shrinking | Unit | Active file is the new version, the old file is gone after the commit. Process death between steps is not simulated; the order (new file, one transaction, then delete) is what makes it safe |
| Restore validation | Unit | Zero-byte original, flipped byte with the same size, failed document leaves existing rows alone, intact retry restores, signature placements and signature images round trip |
| Annotation drafts | Unit, emulator | Stored and reloaded exactly, damaged draft dropped. On the emulator: two pen strokes, app force-stopped, reopened: strokes back with the "Restored your unsaved annotations" message |
| Image ingest | Instrumented (emulator decoders) | JPEG and PNG keep their bytes, large JPEG untouched, EXIF-rotated JPEG not rotated twice, lossless and lossy WebP become JPEGs, a 7000 px WebP is capped, corrupt and empty files fail. HEIC not tested (no encoder on the emulator) |
| Annotate bar, Sign routes | Emulator | Sign visible without scrolling; opens the pad or picker; reader menu entry; page viewer Sign opens the editor on the Sign tab |
| Annotation rail | Emulator | Rail on the right edge with eight labelled tools, colour and thickness panel for the pen, Hide folds it to a Tools handle, a stroke draws left of it, Undo becomes active, Undo Redo Done in the app bar. Glass on and a real scan not tried; the rail uses a solid surface |
| Default signature, photo signature | Unit, emulator | First saved signature becomes the default, deleting it passes the role on, a default survives a new store instance. Photo to ink: shaded paper and a diagonal light gradient turn transparent, strokes opaque and cropped, a blank photo yields nothing. Emulator: drawn signature saved and armed, Sign arms it with no dialog, Change opens the picker with the default marked, a synthetic photo imported and shown as ink on transparent. A real phone photo of a real signature not tried |
| Rail drag and hint | Emulator | Handle drag moved the rail up, down and to the left edge and back; the hint was gone after 5 seconds |
| Rail bounds | Emulator | Dragging the handle to the very top and bottom stops the rail between the top bar and the bottom bar; no part leaves the screen. The rail is scrollable if the area is shorter than the rail |
| UI combinations | Emulator | The signature picker read clearly in dark, dark with glass, light with glass, light, and AMOLED with glass (dialogs are 95 to 96 percent opaque under glass). The rail with its options panel checked in AMOLED, light with glass and at font scale 1.5 (labels widen the rail instead of being cut) |
| Tools picker | Emulator | Opens with the tool; back returns to Home when the tool started there |
| Updater, nightly 2 to nightly 3 | Emulator, published releases | The published nightly 2 offered nightly 3 as a 1.54 MB patch (full app 32.73 MB), applied it, and Android installed it (versionCode 201003). Needs "install unknown apps" granted first. Not run on a phone |
| Smoke suite | Emulator, `scripts/e2e/smoke.py` | Six scenarios pass |
| Independent review of the data-integrity code (Codex, static) | Eight findings, none dismissed | Recovery never overwrites a newer valid file and keeps the edit until it is saved; restored archives and signature images are validated and replaceable on retry; the shrunk original is synced before the row points at it; drafts load only for the PDF they were drawn on; a bad provider read cannot replace a good managed copy; recovery finishes before tabs open. Unit tests for the recovery and signature cases |
| Share and Duplicate guards, Settings IME padding, Review Export button, Files layout memory | Compile and unit gate only | Not exercised by hand |

## Not tested at all in this cycle

Real camera behaviour, auto-capture timing, flash, book and whiteboard modes, batch scanning on a phone; image import of HEIC, WebP and
mirrored-EXIF files; backup and restore with damaged assets; external-PDF overwrite and process death; very large PDFs on a low-memory device;
TalkBack; the updater installing a real patch on a phone. The reliability audit lists each with a reproduction in
[audits/reliability-audit.md](audits/reliability-audit.md).
