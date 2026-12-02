<div align="center">

# Scanly

**An offline document scanner and PDF toolkit for Android.**

Your pages stay on your phone. Scanly needs no account and adds no watermark.

![Android 12+](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![OpenCV](https://img.shields.io/badge/OpenCV-5.1-5C3EE8?logo=opencv&logoColor=white)
![Offline](https://img.shields.io/badge/network-updates%20only-555)
![Version](https://img.shields.io/badge/version-2.1.0-2E7D32)

<img src="docs/images/screens-2.1.jpg" alt="Scanly 2.1 in dark mode with the glass look: Home, the Reader with the annotation rail, the signature picker, Appearance settings" width="100%">

</div>

## What it does

Scanly turns phone photos of paper into clean, flat pages, keeps them in a local library, and exports PDFs or images. A home screen puts scanning and the common tools one tap away; a built-in reader with markup and signing, and fourteen PDF tools, cover the rest of your paperwork. Saves and restores are built not to lose your files: an interrupted save puts the original back, and a restore checks every file before it adds anything.

| | |
|---|---|
| **Home** | Editable shortcut tiles (Scan, Import, Images → PDF, Open PDF, Merge, Compress, ID card, Sign PDF, Extract text and more), recent documents, one big Scan button |
| **Scan** | Batch or single capture, live page outline, auto-capture, gallery import, share-to-scan, Quick Settings tile; a steady outline at the shutter skips the slow page search |
| **Clean up** | Auto-crop, perspective fix, Document / Colour / B&W / Grayscale / Whiteboard filters (Document keeps shaded boxes and coloured labels as printed), shadow and glare fixes, auto-deskew, coloured-ink removal |
| **Special modes** | ID card (front and back on one A4 page, editable sides, stacked or side by side, true size), Book (a spread becomes two pages), Split in two by hand along a slanted fold, Whiteboard, two-sided batches, auto-split at blank sheets |
| **Text** | Offline text recognition in English and Bengali (Tesseract): copy text from a page, search your library by the words on scanned pages, export searchable PDFs |
| **Library** | Folders, tags, favourites, search by name, folder, tag, date and text inside PDFs and scans, a menu on every card, share or delete with Undo, recycle bin, app lock, plain-file backup and restore with checksums, signatures and a per-document result |
| **Reader** | Tabs that keep their place, search per tab, select and copy, links, bookmarks with chapter suggestions, password-protected PDFs (Unlock in place), crop margins, side-by-side pages, a page tag while scrolling, full-screen lock, page tones (Night, Sepia, Warm) |
| **Markup and signing** | A slim tool rail you can drag up, down or to the other edge: Sign, Pen, Highlight, Underline, Strike, Note, Eraser. A default signature you draw once or lift from a photo of ink on paper, placed anywhere, on PDFs and on scanned pages. Unsaved marks survive a restart |
| **Export** | PDF, JPG or PNG for a whole document; stack steps in any order on the way out (same width, grayscale, compress, page numbers, print layout, clean metadata, searchable text), then an optional password; Share or Save image for one enhanced page |
| **Look** | Material 3 Expressive; light, dark or system theme, AMOLED black, Material You colours, five accents or your own theme of up to three colours, an optional glass effect with blur and frost sliders (menus and dialogs stay solid), in-app Help, one-time tips |
| **Tools** | Merge, split, page edits, compress, same page width, print layouts (N-up, booklet, duplex cut orders), page numbers, password, metadata, sanitize, grayscale, images ↔ PDF, batch runs; grouped, searchable, pinnable, with recent outputs |

## Page detection

A phone photo of notes tends to hold more than one sheet: open notebooks, a laptop, a desk mat, pens and other paper in the same frame. Scanly finds the page with straight-edge candidates and a paper-likeness score, then flattens it.

<img src="docs/images/detection-pipeline.jpg" alt="Detection steps: photo, text removed, straight edges, candidate quads, best quad, flattened page" width="100%">

The detector has the same output since 1.0. On our labelled set of 84 cluttered desk scenes (open books, binding and hand shadows, pages touching the photo edge) it finds the page in 61. White sheets on white tables remain the hardest case. When a crop is off, the editor's handles fix it in a few seconds.

With an open notebook, Scanly crops the whole spread when both pages are in the frame. When one page runs off the edge, it crops the page you can see in full. You can drag any corner in the editor; a magnifier follows your finger.

[How detection works →](docs/engineering/detection.md)

## Install

Scanly isn't on the Play Store. Download the APK from [Releases](../../releases) and open it on the phone. Android asks you to allow installs from that app once.

Each update installs over the last one and keeps your library. Settings → Updates checks for a new version and installs it for you. When the release has a patch for your version, the update downloads only what changed, usually 1.5 MB instead of the full 33 MB app. Turn on Settings → Updates → Get test builds to receive nightly builds before a stable release. Stable releases are published by hand; nightly builds are built, signed and patched by GitHub Actions.

## Privacy

- The only network request is the update check: Scanly asks GitHub whether a newer release exists and downloads it when you tap install. Turn the automatic check off in Settings → Updates. Nothing about you or your documents is sent.
- No analytics, ads, accounts or AI services.
- Exports carry no watermark or branding. PDF metadata holds only the title and producer.
- Photos stay as you took them. Edits write a processed copy, so you can re-crop or change a filter later.

## Build from source

You need JDK 21, the Android SDK (platform 37.1) and NDK 30.0.16248370.

```bash
./gradlew assembleDebug             # debug APK, arm64 + x86_64
./gradlew testDebugUnitTest lint    # unit tests and lint
bash scripts/check.sh               # full gate: build, tests, lint, imaging regressions, network guard
python scripts/e2e/smoke.py         # emulator smoke suite: Back order, tool picker, annotate bar, password unlock
```

Release builds read signing details from a local `keystore.properties` (not in the repository) and produce an arm64-only APK of about 33 MB. OpenCV comes from a slim build in `third_party/opencv` (see its README). Pushing a version tag makes GitHub Actions build, sign, patch and publish a release; see [docs/release/RELEASING.md](docs/release/RELEASING.md).

## Project layout

```mermaid
flowchart LR
    app[":app<br/>navigation, DI"] --> features
    subgraph features[feature modules]
        camera & editor & library & reader & tools & export & settings
    end
    features --> data[":core:data<br/>Room, files, processing queue"]
    features --> pdf[":core:pdf<br/>PdfRenderer, PdfBox"]
    data --> imaging[":core:imaging<br/>OpenCV detection and filters"]
    data --> pdf
    data --> model[":core:model"]
    imaging --> model
```

| Path | Contents |
|---|---|
| `app/`, `core/`, `feature/` | The Android app |
| `build-logic/`, `gradle/` | Gradle convention plugins, version catalog, the app version (`gradle/version.properties`) |
| `third_party/` | Vendored slim OpenCV and Tesseract builds |
| `scripts/` | Check gate, emulator smoke suite (`scripts/e2e/`) and release tooling (`scripts/release/`) |
| `.github/` | CI, the release pipeline, issue and pull request templates |
| `tools/imaging-lab/` | Python reference for every image algorithm; the Kotlin port must match it |
| `tools/fixtures/` | Generators for the labelled test photos and PDFs in `test-data/` |
| `tools/pdf-fixwidth/` | Desktop tool that gives every PDF page the same width |
| `docs/` | `product/`, `engineering/`, `release/`, `planning/` (see the [index](docs/README.md)) |

## Documentation

- [Requirements](docs/product/PRD.md): what v1 includes and leaves out
- [Architecture](docs/engineering/architecture.md): modules, data model, image pipeline, reader
- [Page detection](docs/engineering/detection.md): the algorithm, test sets and known limits
- [Dependencies and licences](docs/engineering/dependencies-licensing.md): Apache-2.0, MIT and BSD only
- [Testing](docs/engineering/testing-strategy.md): fixtures, parity tests, emulator checks
- [Releasing](docs/release/RELEASING.md): tags, nightly builds, patches, signing secrets
- [2.1 engineering record](docs/overhaul/README.md): audits, decisions and the test matrix behind the 2.1 release
- [Roadmap](docs/planning/roadmap-sessions.md) and [progress tracker](docs/planning/tracker.md)
- [Contributing](CONTRIBUTING.md), [Changelog](CHANGELOG.md) and [Security policy](SECURITY.md)

## Licences

Scanly is released under the [Apache License 2.0](LICENSE). It uses OpenCV, PdfBox-Android, AndroidX, Coil and a few other libraries, all under Apache-2.0, MIT or BSD. The full list with versions is in the app under Settings → About → Open-source licences, and in the [dependency list](docs/engineering/dependencies-licensing.md).
