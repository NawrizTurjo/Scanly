<div align="center">

# Scanly

**An offline document scanner and PDF toolkit for Android.**

Your pages stay on your phone. Scanly needs no account and adds no watermark.

![Android 12+](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![OpenCV](https://img.shields.io/badge/OpenCV-5.1-5C3EE8?logo=opencv&logoColor=white)
![Offline](https://img.shields.io/badge/network-updates%20only-555)
![Version](https://img.shields.io/badge/version-2.0.0-2E7D32)

<img src="docs/images/screens-scan.png" alt="Scanly with an orange and teal theme: Home, review grid, crop editor, filter tab" width="100%">

</div>

## What it does

Scanly turns phone photos of paper into clean, flat pages, keeps them in a local library, and exports PDFs or images. A home screen puts scanning and the common tools one tap away; a built-in reader and fourteen PDF tools cover the rest of your paperwork.

| | |
|---|---|
| **Home** | Editable shortcut tiles (Scan, Import, Images → PDF, Open PDF, Merge, Compress, ID card, Sign PDF, Extract text and more), recent documents, one big Scan button |
| **Scan** | Batch or single capture, live page outline, auto-capture, gallery import, share-to-scan, Quick Settings tile; a steady outline at the shutter skips the slow page search |
| **Clean up** | Auto-crop, perspective fix, Document / Colour / B&W / Grayscale / Whiteboard filters (Document keeps shaded boxes and coloured labels as printed), shadow and glare fixes, auto-deskew, coloured-ink removal |
| **Special modes** | ID card (front and back on one A4 page, editable sides, stacked or side by side, true size), Book (a spread becomes two pages), Split in two by hand along a slanted fold, Whiteboard, two-sided batches, auto-split at blank sheets |
| **Text** | Offline text recognition in English and Bengali (Tesseract): copy text from a page, search your library by the words on scanned pages, export searchable PDFs |
| **Library** | Folders, tags, favourites, search by name, folder, tag, date and text inside PDFs and scans, swipe to share or delete (with Undo), recycle bin, app lock, plain-file backup and restore |
| **Reader** | Tabs, search, select and copy, links, bookmarks with chapter suggestions, crop margins, side-by-side pages, pen and highlighter annotations, signatures (draw once, place anywhere, also on scanned pages), a page tag while scrolling, full-screen lock, page tones (Night, Sepia, Warm) |
| **Export** | PDF, JPG or PNG for a whole document; stack steps in any order on the way out (same width, grayscale, compress, page numbers, print layout, clean metadata, searchable text), then an optional password; Share or Save image for one enhanced page |
| **Look** | Material 3 Expressive; light, dark or system theme, AMOLED black, Material You colours, five accents or your own theme of up to three colours, an optional glass effect on bars and dialogs, in-app Help, one-time tips |
| **Tools** | Merge, split, page edits, compress, same page width, print layouts (N-up, booklet, duplex cut orders), page numbers, password, metadata, sanitize, grayscale, images ↔ PDF, batch runs; grouped, searchable, pinnable, with recent outputs |

## Screenshots

A custom orange and teal theme with the glass effect on. Files, a saved scan, the export sheet with two stacked steps, and the reader:

<img src="docs/images/screens-library.png" alt="Files, a saved document, export sheet with stacked steps, reader" width="100%">

The same theme in dark mode with AMOLED black: Home, Tools, the reader under glass bars, Appearance settings and the colour picker.

<img src="docs/images/screens-dark.png" alt="Dark AMOLED theme with glass: Home, Tools, reader, Appearance settings, custom colour picker" width="100%">

## Page detection

A phone photo of notes tends to hold more than one sheet: open notebooks, a laptop, a desk mat, pens and other paper in the same frame. Scanly finds the page with straight-edge candidates and a paper-likeness score, then flattens it.

<img src="docs/images/detection-pipeline.jpg" alt="Detection steps: photo, text removed, straight edges, candidate quads, best quad, flattened page" width="100%">

The same photos with the v0.1 detector (red) and the current one (green):

<img src="docs/images/detection-before-after.jpg" alt="Old and new detector on six cluttered desk scenes" width="100%">

| Test set | v0.1 | v0.2 |
|---|---:|---:|
| Synthetic scans (58) | 58 | 58 |
| Cluttered desk scenes (56) | 1 | 40 |
| Real phone photos of notes (27) | about half | 26 |

From v0.3 the desk set grew to 84 scenes, adding book close-ups, binding shadows, hand shadows and pages touching the photo edge. Version 1.0 finds 61 of the 84. When a crop is off, the editor's handles fix it in a few seconds.

With an open notebook, Scanly crops the whole spread when both pages are in the frame. When one page runs off the edge, it crops the page you can see in full. You can drag any corner in the editor; a magnifier follows your finger.

[How detection works →](docs/engineering/detection.md)

## Install

Scanly isn't on the Play Store. Download the APK from [Releases](../../releases) and open it on the phone. Android asks you to allow installs from that app once.

Versions 0.1 to 0.4 were pre-releases tested on a real phone. 1.0.0 is the first stable release. Each update installs over the last one and keeps your library. From 1.1.0, Settings → Updates checks for a new version and installs it for you. From 1.1.4 an update downloads only what changed when the release has a patch for your version (usually 1 to 3 MB). Turn on Settings → Updates → Get test builds to receive nightly builds before a stable release.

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
| `scripts/` | Check gate, emulator helpers and release tooling (`scripts/release/`) |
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
- [Roadmap](docs/planning/roadmap-sessions.md) and [progress tracker](docs/planning/tracker.md)
- [Contributing](CONTRIBUTING.md), [Changelog](CHANGELOG.md) and [Security policy](SECURITY.md)

## Licences

Scanly is released under the [Apache License 2.0](LICENSE). It uses OpenCV, PdfBox-Android, AndroidX, Coil and a few other libraries, all under Apache-2.0, MIT or BSD. The full list with versions is in the app under Settings → About → Open-source licences, and in the [dependency list](docs/engineering/dependencies-licensing.md).
