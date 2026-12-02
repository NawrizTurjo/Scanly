# Scanly documentation

<img src="images/screens-scan.png" alt="Scanly scan flow" width="100%">

## Start here

| Document | Read it for |
|---|---|
| [Requirements](product/PRD.md) | Every v1 feature with its ID (SC-, DM-, RD-, PT-, EX-), plus what v1 leaves out |
| [Architecture](engineering/architecture.md) | Modules, data model, image pipeline, PDF layer, reader design; section 8 lists what changed while building |
| [Page detection](engineering/detection.md) | How Scanly finds the page in a photo, the test sets and the known failures |
| [Testing](engineering/testing-strategy.md) | Fixtures with ground truth, Python/Kotlin parity tests, emulator and phone checks |
| [Dependencies and licences](engineering/dependencies-licensing.md) | Each library, its version and licence; what we refuse to use and why |

## Releasing

| Document | Read it for |
|---|---|
| [Releasing](release/RELEASING.md) | Version tags, nightly and stable builds, delta patches, signing secrets, what needs your approval |

## Screens

| Document | Read it for |
|---|---|
| [Screens and navigation](product/screens-navigation.md) | Screen-by-screen spec and the navigation graph |

<table>
<tr>
<td><img src="images/screen-camera.png" alt="Camera" width="180"></td>
<td><img src="images/screen-viewer.png" alt="Page viewer" width="180"></td>
<td><img src="images/screen-filters.png" alt="Filter editor" width="180"></td>
<td><img src="images/screen-tools.png" alt="PDF tools" width="180"></td>
</tr>
<tr>
<td align="center">Camera</td>
<td align="center">Page viewer</td>
<td align="center">Filters</td>
<td align="center">PDF tools</td>
</tr>
</table>

## Planning record

These files show how the project was planned and built. They describe intent at the time of writing; the code and the documents above are current.

| Document | Contents |
|---|---|
| [Roadmap](planning/roadmap-sessions.md) | Phases S0 to P8 with session estimates |
| [Risks and decisions](product/risks-open-questions.md) | Technical risks and the gate decisions D1 to D15 |
| [Desktop setup](engineering/desktop-setup.md) | Toolchain installation for the build machine |
| [Session prompts](planning/session-prompts.md) | Prompts used to run each build session |
| [Brainstorm, part 1](planning/brainstorm-transcript.md) and [part 2](planning/pdf-tools-brainstorm.md) | The original idea conversations |
| [Progress tracker](planning/tracker.md) | Phase checklist and a log of every session |
