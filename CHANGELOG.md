# Changelog

User-facing changes for each release. Full notes with download links are on the
[Releases page](https://github.com/NawrizTurjo/Scanly/releases). Format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions follow `MAJOR.MINOR.PATCH`, with
`-nightly.N` for test builds.

## [Unreleased] (2.1)

### Added
- Reader: unlock a password-protected PDF in place. An Unlock button opens a password dialog; a wrong password keeps the dialog open, the right one opens the PDF in the same tab.
- Glass blur and frost sliders under Settings > Appearance, with a reset.
- Menus, dialogs and sheets opened from a glass bar are solid again (the Document screen More menu was see-through).
- Cards and shortcut tiles on Home and Files press in slightly under your finger.
- Automatic builds: pushing a version tag builds, signs, patches and publishes a release (see docs/release/RELEASING.md).

### Changed
- Reader annotation bar redesigned. Sign is pinned beside the tool row so it is always one tap away, Undo, Redo and Done sit on the title row, colours and thickness show only for tools that use them, and the other tools show a one-line hint. "Sign this PDF" is also in the reader menu and opens the drawing pad straight away when no signature is saved.
- Tools open the file picker as soon as you pick a tool. Backing out of the picker returns to the tool list. The "Choose PDF" page is gone.

### Fixed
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
