# Contributing to Scanly

Scanly is a one-person project, and issues and pull requests are welcome. Read the hard constraints in
[CLAUDE.md](CLAUDE.md) first: the app stays offline apart from its updater, adds no watermark, and takes
only Apache-2.0, MIT or BSD dependencies.

## Build and test

You need JDK 21 and the Android SDK (platform 37.1, build-tools 37.0.0, NDK 30.0.16248370).

```bash
./gradlew assembleDebug testDebugUnitTest lint   # what CI runs
bash scripts/check.sh                            # the full local gate, with the imaging lab and the network guard
```

The imaging lab (`tools/imaging-lab`) needs the Python venv described in
[docs/engineering/desktop-setup.md](docs/engineering/desktop-setup.md).

## Pull requests

- Keep a pull request to one change you can describe in a sentence. Fix small things inside the change that touches them.
- Add or update a test for behaviour you change. Image features must also pass the fixture checks in
  [docs/engineering/testing-strategy.md](docs/engineering/testing-strategy.md).
- Write the commit message as a subject plus a body that says what changed and why.
- Check the layout and the flow on an emulator for any UI change, in light and dark.
- Text the user reads (strings, release notes) uses plain, direct sentences.

## Releases

Maintainers cut releases with `scripts/release/new-release.sh`; see [docs/release/RELEASING.md](docs/release/RELEASING.md).
