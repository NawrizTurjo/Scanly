# Scanly reliability and edge-case audit

Static review. CONFIRMED-BY-CODE means the source establishes the failure under the stated conditions. SUSPECTED means the outcome depends on Android, a document provider, a codec, or resource limits. Reproduction steps and regression tests are proposed checks. Severity is ranked by user impact.

## Critical

### C1. Interrupted external overwrite can destroy the source PDF — CONFIRMED-BY-CODE

- **Reproduce.** Open a writable external PDF, edit its outline, choose overwrite, and terminate the process after the provider truncates the file and before the copy finishes.
- **Expected / actual.** The original or a complete replacement should survive. A provider exposing writes directly can leave the original URI empty or truncated.
- **Cause.** `PdfSaveService.kt:58` backs up the source, then opens the target with truncate mode at line 66. Rollback at lines 71–77 only runs on an in-process exception. There is no durable recovery record mapping the backup to the target.
- **Minimal fix.** Use provider-supported staged replacement where available. For other providers keep a durable recovery record and verified backup, or offer Save as copy.
- **Regression.** Kill during overwrite with a test provider, reopen the app, and verify recovery of the original bytes and preservation of the edited copy.

### C2. Original shrinking can leave the crop in the wrong coordinate system — CONFIRMED-BY-CODE

- **Reproduce.** Enable shrinking, use an eligible high-resolution scan with a tight crop, and terminate the process after replacement of the original and before Room commits. Reopen the crop editor and reprocess the scan.
- **Expected / actual.** The source dimensions and crop should agree after restart. Room can roll back to the old dimensions and quad while the resized file remains at the live path. The old bytes survive in a hard link that the job never reconciles.
- **Cause.** `OriginalShrinkJob.kt:125` creates a link, line 126 updates the row, and line 134 replaces the file before the transaction returns. The exception recovery at lines 140–149 cannot run after process death.
- **Minimal fix.** Write the new original to a versioned path and switch the path, dimensions, crop and OCR identity in one transaction. Retire the previous version after commit and reconcile unused versions at startup.
- **Regression.** Kill immediately before and after database commit. Verify the active file, dimensions, EXIF orientation, crop and OCR key all belong to the same revision.

### C3. Restore accepts corrupt page files as recovered originals — CONFIRMED-BY-CODE

- **Reproduce.** Back up a scan, truncate one numbered original or processed image to zero bytes, and restore it into a clean installation. Then open the crop editor. Try restoring from an intact copy of the same backup.
- **Expected / actual.** Invalid assets should be rejected before inserting the document, with the intact backup still restorable. The first restore publishes rows with bad paths. The retry skips the existing document ID.
- **Cause.** `BackupService.kt:197` skips on ID alone. Lines 245–263 copy originals, processed images and the archive and commit without checking integrity or decodeability.
- **Minimal fix.** Validate staged files, record per-asset sizes and checksums in new manifests, and include a validation path for schema 1. Offer repair of previously restored rows whose assets fail validation.
- **Regression.** Restore a backup with a zero-byte original, truncated processed image, or unreadable PDF. Verify the affected document does not commit and the intact retry restores it.

### C4. Images accepted by Android can be unusable as scan originals — SUSPECTED

- **Reproduce.** Import a HEIC or WebP supported by the phone through the camera gallery or system share. Open editing and export.
- **Expected / actual.** Supported photos should be editable and exportable. The app can accept a photo and show its original preview while native rendering fails.
- **Cause.** `CameraScreen.kt:161` copies raw bytes, `CameraViewModel.kt:565` validates Android bounds, and `SharedImageImport.kt:42` follows the same raw-copy pattern. `PageProcessor.kt:232` uses OpenCV decoding. The release build documents JPEG and PNG support and disables WebP in `tools/opencv-slim/build.sh:44`. `PageProcessing.kt:351` only logs the failure.
- **Minimal fix.** Verify decoder compatibility before publishing the page and use an Android-decoded working copy for supported formats requiring conversion. Retain the source bytes and handle orientation once.
- **Regression.** Import camera HEIC, lossless WebP, transparent PNG, mirrored EXIF JPEG and one corrupt image in both entry points. Assert each supported image produces a valid filtered crop and the failed item is identified.

## High

### H1. Process death drops pending book split and whiteboard preparation — CONFIRMED-BY-CODE

- **Reproduce.** Capture a book spread or whiteboard and terminate the process after the row is inserted and before preparation updates the page. Resume the draft.
- **Expected / actual.** The chosen mode should resume. The source survives, but the original book/whiteboard mode was never persisted and a regular rerender cannot recreate the two book pages or whiteboard defaults.
- **Cause.** `CameraViewModel.kt:568` persists a mode only for ID sides. Line 576 enqueues in-memory preparation. `PageProcessing.kt:134` applies mode and filter in the queue, with the split at lines 162–179. `ReaderRepository.kt:201` requests render only.
- **Minimal fix.** Persist requested mode and pending preparation with the row, and resume idempotently before regular rendering.
- **Regression.** Recreate the process at row insertion, at split insertion and before either half renders. Verify one ordered pair of book pages and one correctly filtered whiteboard page.

### H2. Rendering failure can silently change the source used by export — CONFIRMED-BY-CODE

- **Reproduce.** Edit a page, fail its render or thumbnail write once, then export while failure is still present. Compare the saved PDF and image to the edit.
- **Expected / actual.** Export should use the requested crop and filter or identify the failed page. Standard export can use stale processed pixels if the file still exists, or use the original if it is missing. Searchable export explicitly fails the same stale-page check. Image export may also encounter original bytes with an unexpected format.
- **Cause.** `PageProcessing.kt:351` logs errors and clears pending state. `ExportRunner.kt:147` waits and retries, but line 233 chooses any existing processed file without checking its hash and falls back to the original when it is absent. The searchable branch at lines 165–167 checks the processed path and hash.
- **Minimal fix.** Return a per-page render outcome and require current processed assets for edited exports. Keep an explicit original export option.
- **Regression.** Inject failure after an edit and before the processed metadata updates. Verify default PDF, JPEG, PNG and share refuse stale output and succeed after retry.

### H3. Backups omit editable signature state — CONFIRMED-BY-CODE

- **Reproduce.** Add a signature to a scanned page and another to the reader copy of a library PDF. Back up and restore. Change a filter or crop to force reprocessing, then inspect the reader annotation list.
- **Expected / actual.** Signatures should survive restore and reprocessing. Scan signatures can survive initially in processed pixels and then vanish on re-render. Reader signature annotations are omitted.
- **Cause.** `BackupService.kt:151` reads scan placements only to change the serialized hash. Lines 156–157 filter reader signature annotations. Lines 245–263 restore page images and retained annotation rows without signature placements or assets.
- **Minimal fix.** Back up referenced signature assets and placement records and restore them with remapped IDs, or explicitly record that a signature is available only in a flattened artifact.
- **Regression.** Round-trip both signature types, reopen the restored PDF and re-render the scanned page from its restored original. Assert placement and appearance survive.

### H4. Multi-file publication produces partial saves and duplicate retries — CONFIRMED-BY-CODE

- **Reproduce.** Save a PDF plus page images, or save several split outputs. Force the provider to reject the third insert or run out of space. Retry after clearing space.
- **Expected / actual.** Report committed items and retry the remainder, or roll back the set. Items already published survive a generic failure and a retry can create copies.
- **Cause.** `ExportRunner.kt:127` publishes each output independently and returns only the first. `ToolsModel.kt:209` likewise saves and writes history one file at a time. `MediaStoreSaver.kt:35` cleans up the current pending item only. Process death during the write can also leave a pending row for the platform to expire.
- **Minimal fix.** Track published URIs and report partial success, with retry scoped to unsaved outputs. Reconcile app-owned pending rows after interruption.
- **Regression.** Inject failure before and after publication of item three and kill during a copy. Verify the reported count, visible files, absence of duplicate retries and pending-row recovery.

### H5. Large image and PDF operations have uncaught memory-failure paths — SUSPECTED

- **Reproduce.** Import a very large raster or run grayscale/compress on a scanned PDF containing one oversized embedded image. Repeat with two renders active or a second document open on a memory-constrained device.
- **Expected / actual.** The app should bound the work or reject the individual input cleanly. Native image decoding, bitmap allocation, or pixel buffers can terminate the process.
- **Cause.** `PageProcessor.kt:48` decodes before reducing; line 232 uses full-resolution OpenCV decode. `ImagesToPdf.kt:51` leaves at-source-size non-JPEG imports unsampled at Original quality. `PdfGrayscale.kt:67` and `PdfCompress.kt:77` decode embedded images. `PageProcessing.kt:351` and `ToolsModel.kt:385` catch Exception, which excludes OutOfMemoryError.
- **Minimal fix.** Check pixel and memory budgets before allocating, use sampled or tiled decoding where output semantics permit it, and limit concurrent full-size work.
- **Regression.** Exercise huge dimensions, a hundreds-page mixed PDF, large alpha images and two concurrent page jobs under a constrained heap. Verify bounded failure and reopening of the previous draft.

### H6. Reader promises restore for temporary external URIs — CONFIRMED-BY-CODE

- **Reproduce.** Open a PDF from a provider giving only a temporary grant. Let the source task end and the grant expire, then restart Scanly and select the saved tab.
- **Expected / actual.** The restored tab should reopen or offer a way to reselect the file. The tab persists and opens the same expired URI, resulting in a reader error.
- **Cause.** `ReaderRepository.kt:94` records the URI even when both permission attempts fail, and line 134 resolves that URI directly. `ReaderViewModel.kt:117` attempts to open it. It also persists tab changes after a 500 ms debounce at lines 143–152, so abrupt exit immediately after a tab change can restore the previous selection.
- **Minimal fix.** Retain a managed local copy for temporary grants, or mark the tab as needing a new grant and let the user rebind it. Persist structural tab changes immediately and debounce scroll updates separately.
- **Regression.** Restore a tab backed by a temporary grant, a revoked persistent grant and a deleted tool-cache file. Check recovery and immediate restart after tab creation and close.

### H7. The reader cannot open PDFs requiring a password — CONFIRMED-BY-CODE

- **Reproduce.** Open a PDF requiring a nonempty password via Reader, Open with, or the Sign PDF/Extract text shortcut. Compare with unlocking from a tool that uses ToolsModel.
- **Expected / actual.** The reader should prompt and continue the requested action. It sets an encrypted error while tools implement a distinct unlock path.
- **Cause.** `ReaderViewModel.kt:117` opens without a password and line 135 maps the failure to ENCRYPTED. `ToolsModel.kt:161` provides the decryption flow for Tools. `ReaderScreen.kt:216` requires an opened document for search.
- **Minimal fix.** Route encrypted reader opens through a password prompt, keeping unlocked material for the session only. Continue the pending reader action after unlock.
- **Regression.** Open AES-encrypted input with a wrong password followed by the correct password, cancel at the prompt, and confirm no decrypted file persists beyond its intended lifetime.

### H8. PDF split reloads the whole source once per output — CONFIRMED-BY-CODE

- **Reproduce.** Split a 300-page scan every page or into 300 ranges. Compare elapsed work for one output and 300 and cancel midway.
- **Expected / actual.** Work should be driven by pages emitted. The implementation parses the original once for the count and again for every part. Cancellation can only be acted on at available checkpoints.
- **Cause.** `PdfSplit.kt:28` opens for the count and lines 34–51 reload, trim, clone and save each part. `PdfMetadata.kt:51` supplies the common load without an explicit scratch-backed budget.
- **Minimal fix.** Reuse a read-only parsed source with per-output navigation remapping, or bound and expose the expensive path while preserving links and bookmarks.
- **Regression.** Split 300 pages under a bounded heap, cancel after several parts and verify all completed parts are valid and abandoned outputs are cleaned up.

### H9. Direct Images to PDF ignores orientation metadata — CONFIRMED-BY-CODE

- **Reproduce.** In Tools → Images to PDF, leave enhancement off and convert a JPEG whose stored pixels require EXIF rotation or reflection.
- **Expected / actual.** The PDF should match the upright preview with corresponding paper dimensions. The direct path lays out encoded axes and draws the embedded image without an orientation transform.
- **Cause.** `ImageEnhancement.kt:47` hands unchanged inputs to `ImagesToPdf.kt:34`. Lines 38–46 use raw width and height and embed JPEG bytes, and lines 74–76 draw the image using only position and size.
- **Minimal fix.** Resolve all eight orientations before layout and apply a placement matrix or normalize the working pixels.
- **Regression.** Compare rendered PDF corners and page dimensions for EXIF orientations 1–8 at original and recompressed qualities, including a transparent image in the same batch.

### H10. Removing the device credential can leave app lock without a recovery path — SUSPECTED

- **Reproduce.** With app lock enabled, remove the device screen credential in Android Settings. Cold-start Scanly, then attempt to unlock.
- **Expected / actual.** If authentication becomes unavailable after configuration, the UI should explain how to regain access. The lock screen can only retry the same prompt and reports the platform error. The exact result depends on device enrollment and Android behavior.
- **Cause.** `SettingsScreen.kt:228–229` checks device security at configuration time. `MainViewModel.kt:275–285` evaluates the stored mode and timing without checking current authentication availability. `MainActivity.kt:170–193` permits only strong biometrics or device credential and has no recovery guidance.
- **Minimal fix.** Detect unavailable authenticators, keep the lock enforced, and offer a route to restore a device credential and retry.
- **Regression.** Enable lock, remove all allowed authenticators, then verify the locked state, recovery guidance and successful access after credential re-enrollment.

## Medium

### M1. Auto-capture can suppress the next nearly identical page — CONFIRMED-BY-CODE

- **Reproduce.** Batch scan two copies of the same form with a small field changed. Keep a detectable rectangle in view while swapping them.
- **Expected / actual.** A newly presented sheet should eventually trigger capture. A stable fingerprint within the change threshold stays suppressed while the outline remains visible, even if the user briefly removes it and presents a visually similar sheet again.
- **Cause.** `AutoCaptureController.kt:37` exits cooldown on sufficient fingerprint difference or lost outline. Lines 56–59 reapply the same fingerprint threshold and line 90 compares with the previous capture even after a loss.
- **Minimal fix.** Clear the last fingerprint after a verified removal interval, while keeping duplicate suppression for continuously visible sheets.
- **Regression.** Feed a state-machine sequence of capture, stable same page, empty interval and nearly identical new page. Require exactly two capture events.

### M2. Scan and tool jobs can leave outputs after Back or cancellation — CONFIRMED-BY-CODE

- **Reproduce.** Cancel a long split or multi-file same-width run after some outputs have been written. Leave the app and check cache retention. Repeat for a multi-photo import with a bad item between two good items.
- **Expected / actual.** Tool cancellation should drop abandoned output promptly. A partially imported batch should report failed items and retain the valid originals. The tool model drops control of a generated directory on cancellation, and camera import gives a generic error while continuing.
- **Cause.** `ToolsModel.kt:187` creates the destination inline and has no directory cleanup at lines 377–390. `ToolOps.kt:99` writes outputs in a list traversal. `OrphanSweep.kt:34` retains young exports. `CameraViewModel.kt:341` handles each item independently through `reportErrors` at line 585.
- **Minimal fix.** Track operation-owned directories through success/failure and collect failed input names in a single batch result.
- **Regression.** Cancel on the second file and assert the temporary destination is removed. Import valid/corrupt/valid images and assert two retained pages and one named failure.

### M3. Single-page shares can change after the chooser opens — CONFIRMED-BY-CODE

- **Reproduce.** Share a page from the viewer, keep the granted URI, edit or switch to a page with the same export name, and share again. Read the first URI after the second write.
- **Expected / actual.** Both recipients should see the bytes associated with their individual share. Reusing the same filename can overwrite the initial share target.
- **Cause.** `PageImageSink.kt:28` copies into the shared exports directory with overwrite enabled. `ShareIntents.kt:19` grants access to the corresponding file URI. The full-document exporter uses a unique directory at `ExportRunner.kt:155`.
- **Minimal fix.** Stage each single-page share in its own directory.
- **Regression.** Generate two shares with the same display filename, then resolve both streams and verify their hashes independently.

### M4. Settings backup scope and restore collision handling are lossy — CONFIRMED-BY-CODE

- **Reproduce.** Back up a folder with descendants, then restore over a library containing an older version of a document from the same backup lineage. In a second run deny access to a late asset in the backup.
- **Expected / actual.** Users should see exactly which documents were omitted, skipped or restored. Scope expansion includes only immediate children. An ID match skips even a newer backup revision. Early folders, tags and documents remain committed when a later item fails.
- **Cause.** `BackupService.kt:61–67` expands scope one level. Lines 180–202 commit folders/tags before copying assets and skip conflicting document IDs without comparing revisions.
- **Minimal fix.** Traverse selected subtrees recursively and record per-document restore outcomes with conflict details. Keep per-document commits and report the completed portion.
- **Regression.** Round-trip a three-level tree and restore over a matching ID with an older revision. Fail access on the last item and verify the summary and retry behavior.

### M5. A failed or evicted PDF cache can remove search hits — CONFIRMED-BY-CODE

- **Reproduce.** Index a library PDF, remove its generated reader-cache file or edit the scan so the cached revision is stale, then rebuild the content index.
- **Expected / actual.** Previously findable content should be rebuilt from the current document or explain that it is pending. The PDF source drops out of the indexable set and its old hits are removed. Scan OCR is a separate source with separate prerequisites.
- **Cause.** `ContentSearchRepository.kt:64–77` only considers fresh cached or restored PDFs for library indexing and drops indexed keys missing from that list. Lines 83–89 also discard entries on I/O or permission errors. `ScanTextRepository.kt:164` gates automatic OCR on settings and power.
- **Minimal fix.** Separate transient cache loss from deletion, request regeneration for live documents and distinguish pending index from unavailable files.
- **Regression.** Rebuild after cache eviction, document edit, temporary revoked access and actual deletion. Verify eventual reindex for live sources and removal for deleted sources.

### M6. Updater can require another download after install is cancelled — CONFIRMED-BY-CODE

- **Reproduce.** Download an update, launch the Android package installer, then cancel it. Reopen the updater. Also interrupt the download by killing Scanly and retry.
- **Expected / actual.** A verified APK should be reusable until installation succeeds or the user discards it. The in-memory reference is cleared when the installer launches. Restart initialization removes cached files, so there is no resumable download or reusable verified APK.
- **Cause.** `UpdatesViewModel.kt:56` removes stale download files. Lines 271–276 clear the reference on handoff, without an installation outcome. Lines 181–196 cover patch apply failure but the subsequent APK validation at lines 197–202 is outside that fallback branch.
- **Minimal fix.** Keep a verified candidate keyed by release until installed version advances or the candidate is discarded. Include APK validation within the patch attempt before falling back.
- **Regression.** Simulate package-installer cancellation, truncated patch, patched output failing archive validation, full-download cancel, and restart. Verify one fallback and reuse only after successful validation.

### M7. Orphan cleanup uses age rather than ownership for active tool and share files — CONFIRMED-BY-CODE

- **Reproduce.** Keep a share URI with a still-valid grant while its staged file ages beyond 24 hours. Trigger a sweep at a later Scanly startup before the recipient reads the file.
- **Expected / actual.** Live staged inputs and actively retained shares should remain readable for their defined lifetime. Sweep can select them solely by modification timestamp and delete them when the timestamp has not changed.
- **Cause.** `OrphanSweep.kt:34–38` selects aged transient files; lines 64–85 apply no active operation/reference check in those cache roots. The page-creation lock only coordinates page staging.
- **Minimal fix.** Give staged operations and share artifacts explicit retention ownership or use dedicated bounded-lifetime directories with consistent UI recovery when they expire.
- **Regression.** Sweep an old active input, an abandoned input, a recently touched output and a valid page directory. Verify only eligible abandoned files are removed.

### M8. Process death or navigation loses unsaved reader annotations — CONFIRMED-BY-CODE

- **Reproduce.** Draw on a PDF or place a signature and leave the changes unsaved. Kill the process and restore the tab.
- **Expected / actual.** Restore the edit draft or explicitly prompt before a supported exit. Tab state is persisted independently while unsaved marks remain in the ViewModel.
- **Cause.** `ReaderViewModel.kt:143–152` persists tabs. Lines 342–368 persist marks only on explicit Save or flatten. `ReaderAnnotationFiles.kt:25–33` manages the flattened file during that operation.
- **Minimal fix.** Store pending annotation drafts separately, with a recover/discard prompt on restore and cleanup on successful save.
- **Regression.** Draw, place a signature, rotate, background and kill the app. Verify recovered marks, idempotent save and no duplicate annotations after flattening.

### M9. Editing PDF metadata leaves stale XMP values — CONFIRMED-BY-CODE

- **Reproduce.** Edit the title or author of a PDF that has the same value stored in both its Info dictionary and XMP. Reopen the result in a viewer that prefers XMP.
- **Expected / actual.** The edited value should be consistent across readers. The Info dictionary changes and the old value remains in XMP.
- **Cause.** `ToolOps.kt:137–139` sends metadata edits to `PdfMetadata.kt:38–44`, which modifies only the Info dictionary. The clear-all branch separately removes catalog and page metadata at lines 31–36.
- **Minimal fix.** Synchronize matching XMP fields on edit or clearly offer removal of conflicting XMP.
- **Regression.** Edit title, author, keywords and subject in an Info-plus-XMP fixture and read both representations after save.

## Low

### L1. Filename length is measured in characters where the filesystem uses bytes — CONFIRMED-BY-CODE

- **Reproduce.** Provide a Bengali display name whose staged file fits just below 255 UTF-8 bytes, then run Split or Compress. Try a longer name to exercise input staging as well.
- **Expected / actual.** The tool should save with a shortened valid filename. Names can pass the character cap yet exceed the typical 255-byte per-segment limit once suffixes are added.
- **Cause.** `ToolOps.kt:72` caps the stem at 120 characters and `PdfSplit.kt:36` uses the input stem plus part suffix. `ToolsModel.kt:353` sanitizes illegal characters during staging.
- **Minimal fix.** Allocate a UTF-8 byte budget for stem, extension and suffix, preserving code-point boundaries.
- **Regression.** Stage and export repeated long ASCII, Bengali and emoji names with duplicate display names.

## Feature coverage and remaining edge checks

The following traces include features without a separate defect above. The checks are proposed regression cases for source paths whose outcome depends on real inputs, Android behavior or memory pressure.

| Feature group | Entry → state → processing or storage | Edge checks |
| --- | --- | --- |
| Book, batch, auto-capture, whiteboard | CameraScreen → CameraViewModel → draft repository, AutoCaptureController, PageProcessing, BookSplitter and PageProcessor → ReviewViewModel | Camera permission denied or revoked after preview binds. Close during capture, resumed draft before preparation, failed second half, false gutter, moving shadows, similar next sheet, rapidly switching modes. |
| Image import, filters and corners | CameraScreen or system share → CameraViewModel / MainViewModel and SharedImageImport → Room and PageProcessing → PageEditorViewModel and PageProcessor | Mixed valid and 0-byte items, dozens of photos, huge native decode, transparent PNG on dark/light backgrounds, all EXIF transforms, bad crop at the boundary, repeated Done and concurrent bulk edits. |
| PDF export, image export, MediaStore and share | ExportSheet → ExportViewModel → ExportRunner/PdfPipeline → PdfExporter, ImageExporter, MediaStoreSaver, ShareIntents. Page viewer uses PageImageSink | Empty or all-blank selection, A4/Letter/Auto with portrait plus landscape, each quality preset including original, hundreds of pages, revoked provider, no share target, full storage and cancellation between publications. |
| Merge, split, compress and page edits | ToolsScreen → ToolsModel inspect/unlock/run → ToolOps → PdfMerge, PdfSplit, PdfCompress, PageEdits | Encrypted later inputs, duplicate names, preserve links/forms/outlines across merge and page moves, mixed page origins, inherited boxes/rotation, remove all pages, corrupt insert source, huge JPEG and cancellation after outputs exist. |
| Same-width, N-up, numbering and metadata | ToolsScreen → ToolsModel → ToolOps → PageWidthNormalizer, NUp, PageNumbers, PdfMetadata. ExportSheet uses PdfPipeline | Zero or invalid crop dimensions, 90° rotation and shifted crop origin, blank duplex backs, 1/3/odd booklet counts, overlapping margins or gaps, page number start at integer limit, mixed scripts in metadata, locale-independent parsing, XMP and Info synchronization. |
| Sanitize, grayscale, password | ToolsScreen → ToolsModel/ToolOps → PdfSanitize, PdfGrayscale, PdfPassword | Validate sanitizer against a benign feature corpus and compare unsupported content against the UI promise. Grayscale nested Form resources and masks, vector color and spot color. Test empty owner/user passwords, wrong password, encrypted input with empty user password, repeated encryption and encrypted insert. |
| Images to PDF and OCR | ToolsScreen → ToolsModel → ImageEnhancement/ImagesToPdf. Extract text shortcut → MainViewModel → Reader or PageViewerViewModel → ScanTextRepository/TextRecognizer. Export uses SearchableText | Transparent output appearance and orientation at every quality, many huge inputs, no-text PDF versus image-only PDF, Bengali and mixed text, charging constraints, page edit during recognition, stale OCR results, and searchable PDF layer after N-up or same-width transforms. |
| Signatures, annotations, flattening | Page viewer/editor or ReaderScreen → PageViewerViewModel/PageEditorViewModel or ReaderViewModel → SignatureStore, AnnotationRepository, ReaderAnnotationFiles, AnnotationFlattener | Rotated and nonzero-origin PDF pages, sign then crop/rotate a scan, signature assets missing, cross-tab edits, failed publish after flattening and retry, unsaved marks across recreation. |
| Reader tabs, restore and search | MainActivity/ReaderScreen → MainViewModel/ReaderViewModel → ReaderRepository → AndroidPdfSessionManager/PdfSessionPool | 0-page, truncated and 300-page PDFs, revoked grants, LRU eviction with active split view, search cancellation on tab switch, search on image-only pages, UI position after background or rotation. |
| Backup and restore | BackupSettings → SettingsViewModel/LibraryJobs → BackupService → BackupTree and Room | Restore corrupt assets, insufficient disk, nested folders, SAF provider renaming/truncating files, partial failure then retry, UTC/date changes, long names, existing IDs and favorites. |
| Rename, duplicate, move, recycle, purge, folders and favorites | LibraryScreen/DocumentScreen → LibraryViewModel/DocumentViewModel → DocumentRepository, FolderRepository and DAOs | These actions use document/folder IDs so duplicate display names do not directly alias page files. Test missing original on duplicate, duplicate during reprocess, bin restore versus purge, partial multi-delete, moving into a just-deleted folder and favorites surviving restore. `DocumentRepository.kt:229–304` handles duplicate and physical purge, and `FolderRepository.kt:83–105` groups move/delete in Room transactions. |
| Content search | LibraryScreen → LibraryViewModel → ContentSearchRepository, TextIndexer and ScanTextRepository | Unicode token boundaries, image-only scans before or during OCR, corrupt/revoked PDFs, mixed cached and live hits, and result navigation after page reorder. |
| App lock | SettingsScreen → SettingsViewModel/DataStore → MainViewModel lifecycle checks → MainActivity biometric gate and secure-window flags | No enrolled credential, cancelled authentication, disabled biometrics, timed lock with rotation and process death, file intents while locked and cold start, installer/chooser round trips, recent-apps thumbnail timing. The lock timing uses elapsed realtime at `MainViewModel.kt:262–285`. |
| Updater | UpdatesSection → UpdatesViewModel → UpdateRelease / ApkPatch → Android installer | API 403/429, absent rate-limit headers, nightly feed fallback, missing asset or stale redirect, wrong patch base and verification failure, interrupted and partial download, permission revoked after dialog, installer abort and repeat taps. |
| Orphan sweep, original shrink and migrations | PaperlessApp → OrphanSweepWorker. StorageSettings → SettingsViewModel → OriginalShrinkJob and worker. PaperlessDataModule registers migrations | Kill at each filesystem/Room boundary, old app-owned temporary files, active exports, signature assets, expired recycle data and restored-reader archives. Test mirrored EXIF, storage exhaustion and overlapping work during shrink. Migration registration covers 1→7 at `PaperlessDataModule.kt:43` with DB version 7 at `PaperlessDatabase.kt:106`. Exercise each starting schema with real associated files. |

## Highest-risk untested areas

1. Force-stop and storage-full testing for overwrite, original shrink, multi-file save, and backup/restore. Verify both visible files and Room state after restart.
2. Real Pixel book, batch, auto-capture and whiteboard flows, especially near-identical successive pages, resumed drafts and partially moved pages.
3. SAF and MediaStore behavior across grant expiry, file-provider variations, deferred share reads, and package-installer cancellation.
4. Huge and corrupt real-world PDFs and images, including HEIC plus mirrored EXIF and alpha, under constrained memory and concurrent editing.
5. Backup/restore plus reprocessing of signatures and annotations, then cross-check rotated PDF flattening and searchable PDF export.
6. Reader restoration and Tools operations on encrypted, truncated, zero-page and several-hundred-page PDFs across process recreation.
