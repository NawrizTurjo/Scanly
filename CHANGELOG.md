# Changelog

User-facing changes for each release. Full notes with download links are on the
[Releases page](https://github.com/NawrizTurjo/Scanly/releases). Format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions follow `MAJOR.MINOR.PATCH`, with
`-nightly.N` for test builds.

## [2.1.0] - 2026-12-02

### Added
- Reader: unlock a password-protected PDF in place. An Unlock button opens a password dialog; a wrong password keeps the dialog open, the right one opens the PDF in the same tab.
- Glass blur and frost sliders under Settings > Appearance, with a reset.
- Menus, dialogs and sheets opened from a glass bar are solid again (the Document screen More menu was see-through).
- Cards and shortcut tiles on Home and Files press in slightly under your finger.
- Automatic builds: pushing a version tag builds, signs, patches and publishes a release (see docs/release/RELEASING.md).

### Changed
- Reader annotation tools are a slim floating rail on the right edge instead of a bar across the top. It sits on a solid surface, lists Sign, Pen, Highlight, Underline, Strike, Note, Eraser and Scroll with labels, folds down to a "Tools" handle, and opens a small colour and thickness panel beside it for the tools that use them. Undo, Redo and Done are in the app bar. "Sign this PDF" is also in the reader menu and opens the drawing pad straight away when no signature is saved.
- Tools open the file picker as soon as you pick a tool. Backing out of the picker returns to the tool list. The "Choose PDF" page is gone.

- Sign uses a default signature: the first one you save becomes the default and is armed as soon as you pick Sign. A signature can be drawn or made from a photo of ink on paper (the paper and any shadow are removed). Change swaps it, and the picker marks and changes the default.
- The annotation rail can be moved: drag its handle up or down, or past a quarter of the screen to the other edge; its options panel moves with it. The hint above the bottom bar disappears after four seconds.
- Sign is one tap from a scan's page viewer (it opens the editor on the Sign tab) and one tap from the reader menu.
- Files cards have a visible menu button. Review has Export in its top bar. Tool options with four choices or fewer show as chips.
- Files remembers the grid or list choice and the sort order. Share and Duplicate ignore a second tap while they run.
- Reader: unsaved annotations are kept as a draft and come back after the app is killed. Search is per tab, and a PDF that cannot be opened offers to be chosen again.
- Backups record a SHA-256 for every asset and include signatures. Restore validates every asset before adding a document, reports which documents failed and why, and walks folder trees recursively.
- Emulator smoke suite (`scripts/e2e/smoke.py`) for Back order, tool picker, Files menu, annotate bar, reader menu and password unlock.

### Fixed
- Overwriting an external PDF keeps a verified backup and a recovery note; an interrupted save is rolled back on the next start and the edit is saved to Downloads.
- Original shrinking writes a versioned file and switches path, size, crop and OCR key in one transaction.
- HEIC, WebP and other photo formats import as quality 95 JPEGs; JPEG and PNG keep their bytes at any size; failed files are named.
- Reader tabs opened from a provider with a temporary grant keep working (the file is copied into the app). Tab changes are saved at once.
- ID cards: the merged sheet follows edits to its sides. It shows as updating while a side renders, rebuilds after a side is deleted, repairs itself when a refresh was interrupted, and a saved group split can no longer cut a card's sheet away from its sides.
- ID cards: a crop that is not card-shaped keeps its proportions in the sheet instead of being stretched.
- Images to PDF: photos with a rotation stored in EXIF come out upright. 
- Sharing two pages with the same name no longer overwrites the first share.
- Editing PDF metadata no longer leaves the old title and author in the XMP data.
- Export stops with the page number when a page failed to render, instead of exporting old pixels.
- Review asks before it deletes a page. The reader's full-screen lock unlocks with a tap. Files shows "No matches" with a Clear search button. Adding an ID side no longer builds the card when you tap outside the dialog.
- Auto-capture takes the next sheet when you swap in a similar page.
- The updater falls back to the full download when a patched APK fails its check, and only accepts the release's exact APK name.

### Changed
- Files, Reader and Settings keep their scroll position and state when you switch tabs. Back from a tab goes Home, then leaves the app. Opening Scanly from a shortcut keeps Home underneath.
- Settings lead with Appearance and Scanning; Updates and About moved to the end.
- Scanning skips a copy of the full page when deskew finds nothing to straighten (less memory, same pixels).

## [2.0.0] - 2026-11-26

Glass look, custom themes with three colours, test builds in the updater, and delta updates.
See the [2.0.0 release](https://github.com/NawrizTurjo/Scanly/releases/tag/v2.0.0).
