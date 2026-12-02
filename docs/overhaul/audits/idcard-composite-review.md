# ID card composite review

Static review of the current checkout. The reproduction steps describe code paths and controlled interleavings. I did not run the app, emulator, or tests.

**Most likely explanation for the phone report:** If the composite was checked immediately after tapping Done, finding 2 best fits the reported workflow. The editor leaves before the A4 render completes, and the composite has no busy indicator for that work. Confidence is high that this window exists and moderate that it explains the report. If the old pixels survive waiting, reopening, or exporting after the queue settles, finding 1 is the strongest deterministic explanation **if the scan was saved in groups**. Finding 3 can cause persistent staleness in an intact document if processing fails or is interrupted. The report gives no timing, grouping history, or logs, so confidence in any single explanation for a persistent phone failure is low. The emulator's successful filter and Full-crop edits are consistent with the normal same-document path.

File references use the Kotlin filename and line number. The principal implementations are in core/data, core/imaging, feature/editor, feature/camera, feature/library, and feature/export.

## Ranked findings

### 1. High — Grouped save can sever the composite from a side

- **Reproduce.** Scan two sides. In Review, open the back side's menu and choose **Start new document here**. Save the groups, then edit the front in the first document. The same partition can be reached via blank splitting if the item order places a separator between linked pages.
- **Expected.** The group boundary keeps the linked pages together or the app explicitly rejects that boundary.
- **Actual.** The second document's composite retains the front's old pixels. The front now searches a document that has no composite. Editing the back or changing the layout can then regenerate a sheet that silently omits the front. Splitting off the composite alone leaves it unable to regenerate at all.
- **Root cause.** Review permits arbitrary group boundaries and saves each group independently. The repository changes page ownership without checking the dependencies. Refresh only searches the side's document, and recomposition only accepts sources in the composite's current document. ReviewScreen.kt:406, ReviewViewModel.kt:164, :208, :277–301, DocumentRepository.kt:447–449, :620–636, PageProcessing.kt:220–229.
- **Minimal fix.** Validate the full partition, including dropped separators, before any group is saved or deleted. Reject boundaries that separate a composite from any surviving source. Check the same invariant inside the split transaction so direct callers cannot bypass it.

### 2. High — The editor finishes while the A4 image still looks final

- **Reproduce.** Edit one side's filter or drag a corner, tap Done, and swipe immediately to the composite. Use a large image or pause the test renderer to hold the queue.
- **Expected.** The composite shows the new pixels or indicates that it is updating.
- **Actual.** The old A4 image can appear ready while either the side render or the composite render is pending. A successful recomposition publishes a new path, so the full viewer should catch up once it observes that row.
- **Root cause.** Done persists the edit, enqueues the side, and signals navigation immediately. The side stays busy through recomposition, but no composite ID is marked pending for that path. Viewer and review busy state check only the displayed row's ID. Direct layout edits mark the composite ID separately. PageEditorViewModel.kt:268–288, PageProcessing.kt:204–217, :332–342, :365–373, PageViewerViewModel.kt:66–71, ReviewViewModel.kt:106–113, PageViewerScreen.kt:233–263.
- **Minimal fix.** Make the composite's UI busy state reflect pending work for its linked sides as well as its own layout edits. Keep the previous image visibly marked as updating until the new path arrives.

### 3. High — Failed or interrupted recomposition leaves a stale sheet that still passes freshness checks

- **Reproduce.** Begin with a valid two-side composite. Change the front's filter or quad. In a test, fail composite publication after the front render succeeds, or stop the processing scope after the side row is written and before the A4 row is replaced. Reopen the document or export after recreating the queue.
- **Expected.** Reopening or exporting repairs the A4 image, or reports that it cannot produce a current result.
- **Actual.** The side row can be current and the A4 sheet can still contain the old side. PDF/JPG/PNG and the viewer's direct image export can accept that old sheet. A further explicit side render may repair it. When composition returns false because a linked side lacks a processed file, refresh disregards that result as well.
- **Root cause.** The queue writes side metadata before refreshing composites and logs exceptions before clearing busy state. Composition checks only file existence, and the composite's stored hash describes its own fixed edits. It carries no record of the source revisions used to compose it. Awaiting idle only waits for pending jobs. Reader/backup and document export check per-page self-hashes. Enqueuing a composite ID through those paths is ineffective because render returns immediately for it. PageProcessing.kt:220–244, :265–274, :332–373, DocumentRepository.kt:464–474, Documents.kt:55–77, ExportRunner.kt:145–180, :233–234, PageViewerViewModel.kt:121–134, ReaderRepository.kt:190–217.
- **Minimal fix.** Record the ordered source IDs and rendered revisions used in the last successful composition alongside its layout. Have a composite-aware freshness check wait for relevant work, verify each surviving side's output, and retry a stale composite on open/export. Return an actionable failure if a fresh sheet cannot be generated. Apply the same check to reader PDF and backup so they cannot archive a stale sheet as current.

### 4. Medium — Deleting a side leaves its pixels in the composite

- **Reproduce.** Scan at least two sides, delete one side in Review or the viewer, and immediately reopen or export the composite after deletion completes. Repeat with all source sides deleted.
- **Expected.** The composite reflects the surviving sides when deletion finishes. With zero sources, the app should remove the composite or explicitly retain it as a standalone snapshot.
- **Actual.** The removed side remains on the A4 image until a surviving side renders or the layout is changed. With zero sources, recomposition returns false and the old sheet persists indefinitely. This can retain pixels the user meant to remove.
- **Root cause.** Deletion updates positions and removes files, with no dependent invalidation. The production callers wait before deleting, with no refresh afterward. Existing tests trigger another render or layout edit explicitly. DocumentRepository.kt:540–550, ReviewViewModel.kt:268–271, PageViewerViewModel.kt:99–110, DocumentViewModel.kt:129–139, CameraViewModel.kt:400–408, PageProcessing.kt:220–229, RoomRepositoriesTest.kt:248–255, :275–290.
- **Minimal fix.** Capture affected composites during deletion and schedule their recomposition after the transaction, using the existing idle/retry mechanism. Define the final-side case explicitly.

### 5. Medium — Moving an intact group while its side renders can miss the refresh

- **Reproduce.** In a controlled test, pause after the renderer reads the latest side row at PageProcessing.kt:361. Append the whole draft to another document or move its intact group via grouped save, then let the renderer continue. The same window exists on the hash-hit path after the initial read.
- **Expected.** The side and composite still link and the composite incorporates the completed render in the new document.
- **Actual.** The side's render metadata is published under its current document, but dependent lookup can use its old document ID and find no composite.
- **Root cause.** The repository preserves current ownership for the row write. The caller retains the earlier Page snapshot and passes it to a query scoped by the old document ID. Review save can move pages while the queue runs. PageProcessing.kt:345–365, DocumentRepository.kt:322–329, :447–449, :598–636, ReviewViewModel.kt:277–301, ReviewScreen.kt:62, :127.
- **Minimal fix.** Resolve the side's current ownership and dependent rows together inside the lookup by side ID. Serialize grouped save and append with pending processing for the affected IDs, or revalidate the lookup if ownership changes before composition finishes.

### 6. Medium — Composite drawing changes the side's orientation and crop aspect

- **Reproduce.** Use a landscape side with a directional marker. Rotate it 90 degrees in the side viewer, or manually crop it to a distinctly non-card aspect. Compare the processed side and the A4 tile after idle.
- **Expected.** The composite carries the visible orientation and proportions of the edited side, subject to an explicit placement rule.
- **Actual.** A landscape side rotated 90 degrees becomes portrait, then the composer rotates it another 90 degrees to fill a landscape tile. Presets stretch the full crop to a fixed card ratio, so visual geometry can differ even though the crop's new pixels are present. This explains an apparent rotation or crop mismatch, with no effect on whether the filter refreshes.
- **Root cause.** The processor rotates the source before writing it. The composer normalizes the width-to-height ratio, uses fixed-ratio preset rectangles, and turns every portrait bitmap 90 degrees. The layout preview calls the same drawing method. PageProcessor.kt:59, :83–89, IdCardComposer.kt:168–179, :192–227, IdLayoutPreview.kt:207.
- **Minimal fix.** Fit the already oriented bitmap proportionally inside preset slots. Use the actual oriented aspect for free placement and share the sizing and drawing rule with the preview. If portrait normalization is desired, make it an explicit placement choice.

### 7. Low — Library cover and layout preview can hold old pixels

- **Reproduce.** Reorder the composite to first position in a document with no explicit cover, let Files load that cover, then edit a side and return after the A4 image updates. For the layout preview, keep that editor mounted and use a controlled concurrent side edit to overwrite a source at the same path.
- **Expected.** A new image revision invalidates the relevant displayed bitmap.
- **Actual.** The Files cover can reuse its prior image because the model remains the same File. The mounted layout preview loads source bitmaps only when its list of paths changes. Review and detail thumbnails use path plus modification time, which can also collide if two writes get the same timestamp. The full viewer's composite request includes a new path after successful recomposition.
- **Root cause.** LibraryScreen.kt:588, :610–615 uses a stable cover File backed by DocumentRepository.kt:190–195 and DocumentDao.kt:65–67. PageEditorViewModel.kt:67–83 reads source paths once and IdLayoutPreview.kt:69–71 keys decoded bitmaps on those paths. ReviewViewModel.kt:109–113, ReviewScreen.kt:359–361, and DocumentScreen.kt:364–371 use thumbnail timestamps. DocumentRepository.kt:461–475 publishes a unique composite image but rewrites the thumbnail at the same path.
- **Minimal fix.** Pass an explicit image revision to the affected image models. Use the composite path or a content revision for composite thumbnails, and observe processed source revisions in an active layout editor.

## Other paths checked

- **Creation, concurrent renders, and caches.** Camera completion waits for creation and creation waits for queued sides before composing (CameraViewModel.kt:365–381, :520–524, PageProcessing.kt:186–201). Same-page jobs serialize and A4 replacements serialize. A compose can see the other side's earlier output during overlapping renders, but that side's successful render queues its own refresh under the same composite lock. The production side JPEG is atomically replaced, so reading a partially written JPEG is unwarranted as a default explanation (PageProcessor.kt:135–145). The composer reads processed files. It can accept prior revisions because it checks existence, and a layout edit or create operation does not lock source edits across the snapshot and publication. A new side edit normally converges via its subsequent refresh. Require valid source revisions at creation and composition as part of finding 3.
- **Edit hashing and batch paths.** Filter, custom quad, rotation and deskew are included in the side hash and passed to imaging. Null and Quad.FULL normalize to the same persisted full-photo crop. The hash-hit path still refreshes the composite, so an unchanged hash does not skip that refresh. Batch editing intentionally skips the A4 row and queues modified sides. A no-op batch exits without repairing an already stale A4 image (Documents.kt:55–77, PaperlessDatabase.kt:135–142, PageProcessing.kt:345–385, PageBatchEditing.kt:12–35). Side editor Back also exits without committing draft preview changes, while Done persists them (PageEditorScreen.kt:56, PageEditorViewModel.kt:268–282).
- **Reorder, append, folder move, duplicate, and restore.** Reorder preserves IDs, whole-draft append preserves IDs and moves all rows, and folder moves operate on documents. Healthy source links survive duplication and restore because both rewrite the last-source ID embedded in the composite ID and the preceding source IDs stored in the row. If finding 1 already separated sources, those routines remap only the pages in that document and preserve the detached snapshot rather than repairing it (DocumentRepository.kt:51–70, :229–258, :532–538, :598–618, FolderRepository.kt:93–102, BackupService.kt:133–155, :231–265). The editor's manual **Split in two** keeps the original side ID on the left and queues that side again. The inserted right page has a new ID and is not automatically an additional card (DocumentRepository.kt:414–424, PageEditorViewModel.kt:203–218).
- **Export.** Normal PDF and image export re-fetch page rows after waiting and feed the same selected source into the writers (ExportRunner.kt:145–196, :233–234, PdfExporter.kt:46–52, ImageExporter.kt:45–53). They normally consume the current composite's processed path. The defect is accepting an old derived revision as current, not selecting a saved original in preference to a fresh processed image.

## Regression tests

Use the in-memory Room repository and injected render callback in RoomRepositoriesTest.kt:196–255. Use asymmetric patterned JPEGs and assert sampled pixels or decoded digests in the composite as well as row/path metadata. Gate interleavings with latches or deferred signals, avoiding timing sleeps.

1. Save a filter edit and a nontrivial corner drag via the editor. Assert the composite stays pending while the side render is gated, then verifies the new pixels after idle. Parameterize with Full crop, deskew, rotation, and a two-side batch edit.
2. Start creation or a layout update while both sides are edited. Release the renders in both orders. Assert final A4 pixels match both final processed sides and the chosen layout, with no deadlock.
3. Reject a manual group split through an ID card and a blank-split partition that drops or separates a source. Confirm there are no partial group saves. Allow a split before or after the whole bundle. Exercise append/group save during a gated side render.
4. Force a render or composite-publish failure, simulate restarting the queue, and check that viewer image, PDF, JPG/PNG, and reader/backup either repair the stale composite or report failure. Assert that a hash-hit side render can repair a stale composite.
5. Delete a middle side from a multi-side composite. Assert its old pixels are gone without another edit and free placements remain attached to surviving IDs. Cover removal of the final side.
6. Round-trip a three-to-six-side document through duplicate and backup/restore. Assert source ID order and layout survive remapping, and editing the copy or restore changes only its own composite.
7. Verify an asymmetric portrait crop and an explicit quarter turn in preset and free placement. Assert orientation and proportions from the rendered A4 image.
8. Check that composite viewer, review/detail thumbnail, Files cover, and layout preview request keys change for a new image revision, including a forced equal thumbnail timestamp.
