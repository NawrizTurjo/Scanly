# Changelog

User-facing changes for each release. Full notes with download links are on the
[Releases page](https://github.com/NawrizTurjo/Scanly/releases). Format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions follow `MAJOR.MINOR.PATCH`, with
`-nightly.N` for test builds.

## [Unreleased] (2.1)

### Fixed
- ID cards: the merged sheet now follows edits to its sides. It shows as updating while a side renders, rebuilds after a side is deleted, repairs itself when a refresh was interrupted, and a saved group split can no longer cut a card's sheet away from its sides.
- ID cards: a crop that is not card-shaped keeps its proportions in the sheet instead of being stretched.

### Changed
- Files, Reader and Settings keep their scroll position and state when you switch tabs. Back from a tab goes Home, then leaves the app.
- Settings now lead with Appearance and Scanning; Updates and About moved to the end.
- Glass has blur and frost sliders under Settings > Appearance.

## [2.0.0] - 2026-11-26

Glass look, custom themes with three colours, test builds in the updater, and delta updates.
See the [2.0.0 release](https://github.com/NawrizTurjo/Scanly/releases/tag/v2.0.0).
