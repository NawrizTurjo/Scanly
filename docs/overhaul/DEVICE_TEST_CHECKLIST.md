# Phone test checklist: 2.1.0-nightly.2

Everything in [TEST_MATRIX](TEST_MATRIX.md) ran on an x86_64 emulator. Nothing below has been run on the Pixel 8 Pro or with a real
camera. Fill in the **Phone result** column yourself. A blank row means untested, not passed. Record failures with steps, a screenshot
or a screen recording, and the time. Do not install any later build until this list is done, so a failure points at nightly 2.

Install: Settings > Updates > Get test builds, then update to `2.1.0-nightly.2`. Note whether the update offered a patch (about 1.5 MB)
or the full download (32.7 MB), and whether it installed.

Legend for **Phone result**: Pass, Fail (describe), Partly (describe), Skipped.

## 1. ID cards

| # | Steps | Expect | Emulator result | Phone result |
|---|---|---|---|---|
| 1.1 | Scan an ID card, front then back. | Two sides plus a merged sheet in Review. | Not run with a real camera | |
| 1.2 | Open the front side, change the filter. Go back to the merged sheet. | Sheet shows the new filter on the front. | Followed the edit | |
| 1.3 | Open the back side, move its corners (or choose Full). Go back to the sheet. | Sheet shows the new crop on the back. | Followed the edit (Full) | |
| 1.4 | Change a filter, then look at the sheet at once. | Sheet shows an updating state, then the new result. | Not observed, render too fast | |
| 1.5 | Delete one side. | Sheet rebuilds with the remaining side only. | Fixed after finding it stale | |
| 1.6 | Crop a side to a non-card shape (wide or tall). | Card keeps its proportions in the sheet, no stretching. | Unit test only | |
| 1.7 | Export the document as PDF and as JPG. | Exported sheet matches the edited sides. | Not run | |
| 1.8 | Repeat 1.2 and 1.3 on an ID card you already had before the update. | Same behaviour. | Not run | |

If the merged sheet is ever out of date after a plain filter or corner edit, write down the exact steps. That case was not
reproduced on the emulator.

## 2. Navigation and tab state

| # | Steps | Expect | Emulator result | Phone result |
|---|---|---|---|---|
| 2.1 | Settings: scroll halfway, switch to Home, switch back. | Same scroll position. | Pass | |
| 2.2 | Files: type a search, scroll, switch to Home and back. | Search text and position kept. | Not run | |
| 2.3 | Reader: open a PDF to page 5, switch tabs and back. | Same page. | Not run | |
| 2.4 | Back from Settings, Files and Reader. | Goes Home. | Pass | |
| 2.5 | Back on Home. | Leaves the app. | Pass | |
| 2.6 | From Home search, open Files, then use the Files tab. | Known gap: Files may lose its state. Note what you see. | Not run | |
| 2.7 | Open a PDF from another app while on Settings. | Known gap: the screen chain resets. Note what you see. | Not run | |

## 3. Reader

| # | Steps | Expect | Emulator result | Phone result |
|---|---|---|---|---|
| 3.1 | Open a password-protected PDF. | Unlock button and message. | Pass | |
| 3.2 | Enter a wrong password. | Dialog stays open with an error. | Pass | |
| 3.3 | Enter the right password. | PDF opens. Close the tab, reopen: password asked again. | Opens; reopen not run | |
| 3.4 | Full-screen lock: lock, then tap the lock icon. | Unlocks on one tap. | Not run | |
| 3.5 | Drag the page scrubber on a long PDF. | Easy to grab, page jumps. | Not run | |
| 3.6 | Open the menu in the reader toolbar. | Solid, readable text (see section 4). | Not run | |

## 4. Glass

Run each case with glass on and again with it off. Use a white scan and a dark scan.

| # | Steps | Expect | Emulator result | Phone result |
|---|---|---|---|---|
| 4.1 | Light theme, glass on: Home, Files, a document, the reader. | Text and icons readable on every bar. | Not run | |
| 4.2 | Dark theme, glass on, same screens. | Same. | Document More menu solid | |
| 4.3 | Document screen: open the three-dot menu. | Solid menu, text readable over the page. | Pass | |
| 4.4 | Reader toolbar: open each menu. | Solid. | Not run | |
| 4.5 | Signature pad: open the pad and any menu or dialog from it. | Solid, readable. | Not run | |
| 4.6 | Open a dialog and a bottom sheet from a bar (Delete, Rename, Export, Share). | Solid. | Not run | |
| 4.7 | Move the blur and frost sliders to both ends over a white scan in the reader. | Bar labels stay readable. Note the lowest setting where they do not. | Controls render; legibility not judged | |
| 4.8 | Tap Reset in the glass settings. | Sliders return to defaults. | Not run | |

## 5. Smaller changes

| # | Steps | Expect | Emulator result | Phone result |
|---|---|---|---|---|
| 5.1 | Images to PDF with a portrait photo from the phone camera. | Page is upright. | Unit test only | |
| 5.2 | Share two different pages with the same file name, one after the other. | Each share keeps its own file. | Unit test only | |
| 5.3 | Review: delete a page. | Asks first, shows the page number. | Not run | |
| 5.4 | Files: search for text that exists nowhere. | "No matches" and a Clear search button. | Not run | |
| 5.5 | Merge PDFs: pick one file, then add more. | "Choose PDFs again" shown, Merge needs two. | Pass | |
| 5.6 | Export a long document, press Back during the export. | Export keeps running, Cancel stops it. | Not run | |
| 5.7 | Press feedback: press and hold a card and a shortcut tile. | Slight shrink, no bounce. | Not seen | |
| 5.8 | Real camera: auto-capture a page, swap in a similar one. | Takes the next sheet. | Unit test only | |
| 5.9 | Real camera: book mode and whiteboard mode. | Known untested. Note anything odd. | Not run | |

## 6. Updater

| # | Steps | Expect | Emulator result | Phone result |
|---|---|---|---|---|
| 6.1 | From nightly 1, update to nightly 2. | Patch of about 1.5 MB, installs. | Not run (nightly 1 to 2 not tried) | |
| 6.2 | From 2.0.0, update to nightly 2. | Patch of about 1.5 MB, installs. | 2.0.0 to nightly 1 passed (1.47 MB patch) | |

## Reporting back

Send the GPT and Claude the filled table, with a line per failure: number, what you did, what happened, screenshot name. Claude
records the results in TEST_MATRIX under a separate "Phone" heading and fixes confirmed regressions before any other code change.
