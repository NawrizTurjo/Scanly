# Scanly release pipeline and tab navigation review

Static review of the checked-in code and documented platform behavior. CONFIRMED-BY-CODE identifies behavior directly supported by the cited paths, including findings that require a particular input or failure. SUSPECTED identifies behavior that needs a device or runner check. Repository rulesets, live signing configuration, release inventory, and runtime behavior were outside the verification performed.

## Critical

No critical finding established.

## High

### H1. Production signing can run from a selectable ref — CONFIRMED-BY-CODE

**Scenario.** A maintainer's manual dry run can select a branch and execute that ref's build logic with the production signing files present. A matching tag pushed directly also reaches signing without a working-tree or protected-branch ancestry check. The manual publish guard controls publication only. Repository secrets are available to eligible workflows at repository scope, so a YAML branch check alone would leave the signing boundary dependent on the selected workflow.

**Evidence.** `.github/workflows/release.yml:14–33,54,74–91,154–161`. `scripts/release/new-release.sh:20–27` checks the branch only when the helper is used. [GitHub manual workflow permissions and branch selection](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow).

**Minimal fix.** Move production credentials into a protected signing environment, remove the repository-scoped copies, and restrict deployment refs to approved releases. Verify tagged commit ancestry against protected main. Use a separate test key or an unsigned build for manual dry runs.

### H2. Mutable actions and an unlocked Python install are trusted by release jobs — CONFIRMED-BY-CODE

**Scenario.** A release rebuild can resolve different action or Python package code. The build actions share a runner with production signing files, including through action post steps. The patch job can change the files it passes to the publisher. Its read-only token limits direct repository writes, while the publish job still trusts the resulting artifact and runs mutable actions with a write token.

**Evidence.** `.github/workflows/release.yml:54–74,90–116,123–152,160–184` uses major tags throughout and installs bare `bsdiff4`. `.github/workflows/ci.yml:22–35,48–55` uses major tags too.

**Minimal fix.** Pin every action to a reviewed full commit SHA, install a version- and hash-locked `bsdiff4`, and verify the expected production signer and APK identity in the publisher before upload. Disable checkout credential persistence in read-only jobs and restrict the write token's explicit environment exposure to the publishing step.

### H3. Tag publication can outrun CI or leave main and the tag out of sync — CONFIRMED-BY-CODE

**Scenario.** The helper accepts a clean local main without checking it against origin. Its non-atomic push can update just one ref if the other is rejected. A remote-only tag collision can leave a new release commit on main, and a rejected main update can leave a release tag on an unreviewed commit. Even a successful push runs main CI and release independently. The nightly can publish after unit tests while lint, the network guard, or release-script tests are still pending or have failed.

**Evidence.** `scripts/release/new-release.sh:14–27`, `.github/workflows/ci.yml:4–7,39–46`, `.github/workflows/release.yml:71–72,154–157,184–187`.

**Minimal fix.** Check remote tag absence and main alignment before creating local refs, push with `--atomic`, and require the tagged SHA to pass the CI gate before publication. Preserve the existing no-force behavior. Confirm the publisher's remote tag still resolves to the built SHA and enforce tag immutability with a ruleset.

### H4. A missing historical APK prevents the full update from shipping — CONFIRMED-BY-CODE

**Scenario.** The first release in an empty repository generates a manifest and full APK with zero patches. In a repository with earlier releases, one selected base with a legacy filename, no matching APK, or a download failure aborts the patch job before any new release is created. A bad signature or certificate mismatch also aborts. The first automated nightly can therefore fail even when its own APK is valid. Existing release history is recorded in the tracker, and exact asset availability would need a live inventory.

**Evidence.** `scripts/release/make_patches.py:65–73,87–113,127–131`, `.github/workflows/release.yml:138–157`, `docs/planning/tracker.md:52,56`.

**Minimal fix.** Determine base eligibility from release assets and skip a missing exact-name APK with a warning. Treat transient API errors as retryable and distinguish them from absent assets. Keep a hard check against the known production certificate independently of optional bases, and report invalid or mismatched historical APKs explicitly.

## Medium

### M1. A failed draft upload has no safe retry path — CONFIRMED-BY-CODE

**Scenario.** The CLI creates the draft before uploading assets. If an upload fails partway, or the nightly's draft-to-prerelease edit fails, the draft can remain and the next run stops at the existence check. A successful nightly re-run also stops, which protects its assets. Drafts stay out of the updater, and the nightly is only published after the create command succeeds. For stable releases a stranded, incomplete draft can reach users if someone publishes it manually. An assetless latest stable makes the stable parser fail without checking an older release.

**Evidence.** `.github/workflows/release.yml:174–191`, `docs/release/RELEASING.md:32–38,68–77`, `UpdateRelease.kt:22–36,39–60`, `UpdatesViewModel.kt:85–102,313–314`. [GitHub CLI draft and asset upload behavior](https://cli.github.com/manual/gh_release_create), [GitHub latest-release API](https://docs.github.com/en/rest/releases/releases#get-the-latest-release).

**Minimal fix.** Validate the expected uploaded asset names and sizes before nightly publication or announcing a stable draft ready. Document how to recover a failed draft or allow the workflow to resume a verified draft bound to the same tag and commit. Keep published releases immutable.

### M2. Version validation and latest marking can disagree with updater ordering — CONFIRMED-BY-CODE

**Scenario.** Within the supported range, nightly stages 1–8 sort below stable stage 9, and the updater agrees numerically. The helper and workflow accept zero padding and unbounded core components. Aliases can yield different tags with equal SemVer and equal APK codes, minor/patch values of 100 fail during Gradle configuration, and sufficiently large majors can overflow the Int calculation. The workflow overrides the checked-in version, so a manually tagged commit's source version can differ from the APK. The APK check tests versionName with a regex and never checks versionCode. Separately, the stable updater follows GitHub's latest selection and then compares only that release to the installed version. Publishing or explicitly marking an older stable as latest can hide a newer stable from eligible users. Drafts and correctly flagged nightlies cannot be GitHub latest.

**Evidence.** `scripts/release/new-release.sh:10–12,17–27`, `.github/workflows/release.yml:44–52,90–107,184–191`, `gradle/version.properties:1`, `AndroidConventions.kt:25–27,90–111`, `UpdateRelease.kt:82–116`, `UpdatesViewModel.kt:82–102,317–331`, `docs/release/RELEASING.md:8–15`. [GitHub release latest marking and legacy ordering](https://docs.github.com/en/rest/releases/releases#update-a-release).

**Minimal fix.** Validate canonical bounded components and monotonic ordering before committing or signing. Compute the code with checked arithmetic, compare both APK fields exactly, and require pushed tags to match the committed version. Make latest marking an explicit stable publication decision after comparing with the current latest stable.

### M3. Interrupted Android entry requests can disappear on process death — CONFIRMED-BY-CODE

**Scenario.** An external PDF or image share received while locked or still processing is held in process memory. If Android kills the process before the route or PDF request reaches saved navigation state, a saved-state recreation skips replaying the launch intent. A warm intent is also only enqueued. Routes that already reached the saved NavBackStack can restore because every route key is serializable and the stack is wrapped in a saveable provider. Restoring a PDF key provides no guarantee of a persistent external URI grant.

**Evidence.** `MainActivity.kt:58–70,101–113,121–124`, `MainViewModel.kt:69–76,89–122,156–167,252–253`, `ScanlyNavigation.kt:88–115,117–129,198,211–235`, `core/data/src/main/kotlin/dev/turjo/paperless/core/data/ReaderRepository.kt:94–108,145`. [Navigation 3 state saving](https://developer.android.com/guide/navigation/navigation-3/save-state).

**Minimal fix.** Persist accepted request identity and completion state, acknowledge after the saved destination or durable import is committed, and replay unacknowledged work on recreation. Handle lost URI grants by offering a reopen path, or stage input that needs to survive a temporary grant.

### M4. Library shortcuts replace the tab's state key — CONFIRMED-BY-CODE

**Scenario.** Home Search or Select switches from the canonical Library key to a parameterized Files entry. Switching away retains that entry, but tapping Library again replaces it with the canonical key. This creates a new Library state scope and drops the old scope when its key leaves the stack. A review save under Files also reopens under the canonical Library key, so returning to the list can lose the user's selection or scroll position.

**Evidence.** `ScanlyNavigation.kt:90–99,140–159,265–273,323–325,341–358,380–386,427–435`.

**Minimal fix.** Use one Library entry key and pass focus/selection as a one-shot saveable request. Preserve the active Library entry when returning from review.

### M5. External entries discard the current route chain — CONFIRMED-BY-CODE

**Scenario.** A PDF open-with received while editing, reviewing, or using the camera switches to Reader and removes the entire detail chain. A warm camera or document shortcut similarly resets the chain over Library. Back cannot return to the interrupted screen. The first review from a camera opened over a document correctly replaces Camera with Review and leaves the document underneath. Returning from Add More to the same draft correctly pops back to its existing Review. A successful save then resets the detail chain, and can change the origin from Reader or Settings to Library if a shared-image review was opened there.

**Evidence.** `MainActivity.kt:121–124`, `MainViewModel.kt:101–118,252–253`, `ScanlyNavigation.kt:150–179,215–235,413–435,452–460`, `EntryRoutes.kt:57–70`.

**Minimal fix.** Preserve the current chain for an interrupting external open, or defer the open until the active camera/editor operation reaches a safe exit. Carry the review origin in the route or preserve it in the stack and unwind only the scan flow on save.

### M6. Back depends on how the user arrived at a tab — CONFIRMED-BY-CODE

**Scenario.** Cold camera and document shortcuts seed Library plus detail, with no Home. After closing the detail, a singleton Library gives the display no earlier entry to pop. The fallback to Home lives inside the display callback, which can be disabled with a singleton scene. Home with retained roots takes the post-display BackHandler path and calls `finish()`, while singleton Home delegates to the Activity and platform. The former consumes Back without participating in the custom predictive pop transition. Common non-Home tabs with Home immediately below use the normal display pop.

**Evidence.** `EntryRoutes.kt:57–70`, `MainActivity.kt:58–64`, `ScanlyNavigation.kt:150–159,307–322,465–467`, `app/src/main/AndroidManifest.xml:12,25`. [Compose BackHandler precedence](https://developer.android.com/reference/kotlin/androidx/activity/compose/package-summary#BackHandler(kotlin.Boolean,kotlin.Function0)), [Navigation 3 back-stack behavior](https://developer.android.com/guide/navigation/navigation-3/basics).

**Minimal fix.** Seed Home beneath Library for cold entry. Keep inactive tab state outside the displayed history so logical Home can consistently use system Back and the visible previous destination drives predictive Back. Verify camera close and reader modes still get first refusal where appropriate.

### M7. Native install checks happen after the updater accepts the APK — CONFIRMED-BY-CODE

**Scenario.** The API parser picks the first asset ending in `-arm64.apk`. A second APK or a zero-size match can shadow the intended asset. The two generated metadata files cannot match the APK suffix or the exact patch filename. The updater validates size, package and an increased code, and the patch reader checks source/target hashes embedded in the patch. It does not bind the archive's version name and signer to the advertised release before showing the installer. Android still enforces signing compatibility and downgrade rules on an in-place install. A wrong-signer patched APK can therefore reach the installer with no automatic fallback at that stage.

**Evidence.** `UpdateRelease.kt:17–18,39–60`, `UpdatesViewModel.kt:181–207,223–247,264–281,341–352`, `feature/settings/src/main/kotlin/dev/turjo/paperless/feature/settings/ApkPatch.kt:68,130`, `.github/workflows/release.yml:144–150`, `scripts/release/make_patches.py:98–102,124–130`. [Android app signing and update identity](https://developer.android.com/studio/publish/app-signing).

**Minimal fix.** Match the exact APK name, validate versionName and compatible signing identity with both download paths, and route patch validation failures through the existing full-APK fallback. Verify the advertised asset digest where available and keep Android's installer validation.

## Low

### L1. Workflow-wide concurrency can drop a queued release — CONFIRMED-BY-CODE

**Scenario.** The global group serializes active release workflows, including dry runs. Under default GitHub concurrency, a further request can replace a pending release even with `cancel-in-progress: false`. Stable publishing in the GitHub UI happens outside the group. An existing tag alone is required by `--verify-tag`; an existing release stops the run, and a missing tag at publish time produces an error.

**Evidence.** `.github/workflows/release.yml:14–29,174–191`, `docs/release/RELEASING.md:68–72`. [GitHub Actions concurrency](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/control-workflow-concurrency), [GitHub CLI tag verification](https://cli.github.com/manual/gh_release_create).

**Minimal fix.** Put dry runs in a separate group and use a queue that preserves pending releases, or scope concurrency by release tag and serialize any shared promotion step.

### L2. The base list is bounded before stable selection — CONFIRMED-BY-CODE

**Scenario.** Drafts, higher versions, and other releases can fill the first 200 results, so the latest older stable or an eligible older base can fall outside the list. The value 200 caps returned releases and does not request 200 API calls. The job uses an authenticated token with a shared per-repository budget. API failure aborts selection, while an older stable outside the window simply receives no patch. The test updater has a separate 20-release API window, and its rate-limit fallback picks a feed tag before checking for an APK.

**Evidence.** `scripts/release/make_patches.py:43–44,65–73,87–93`, `.github/workflows/release.yml:123–142`, `UpdatesViewModel.kt:95–102,313–314,334–352`. [GitHub CLI release list](https://cli.github.com/manual/gh_release_list), [GitHub API release pagination](https://docs.github.com/en/rest/releases/releases#list-releases), [GitHub API token rate limits](https://docs.github.com/en/rest/using-the-rest-api/rate-limits-for-the-rest-api).

**Minimal fix.** Paginate release metadata or discover the stable base separately. Define a bounded retry policy for transient API failure. Apply consistent APK eligibility rules to API and feed selection.

### L3. Signing cleanup and wrapper distribution verification have gaps — CONFIRMED-BY-CODE

**Scenario.** A failure before the last line of Verify leaves both secret files on the ephemeral runner until job teardown. The password file is generated as raw Java properties, so valid secrets containing property escape characters can be parsed differently. Gradle setup supplies wrapper JAR validation, but the wrapper properties lack a pinned distribution checksum. Configuration cache is enabled locally during signing, while setup-gradle is given no encryption key to save or restore configuration-cache entries.

**Evidence.** `.github/workflows/release.yml:67,74–109`, `.github/workflows/ci.yml:35–40`, `AndroidConventions.kt:118–126`, `gradle.properties:4`, `gradle/wrapper/gradle-wrapper.properties:1–9`. [Gradle setup v4 documentation](https://github.com/gradle/actions/blob/v4/docs/setup-gradle.md), [Gradle wrapper checksum verification](https://docs.gradle.org/current/userguide/gradle_wrapper.html#sec:verification).

**Minimal fix.** Use private file modes and correct properties encoding, add an unconditional cleanup step, disable configuration caching for the signing invocation, and pin the Gradle distribution's SHA-256.

### L4. Direct pushes can duplicate route keys and stale callbacks can alter a newer stack — SUSPECTED

**Scenario.** Tabs are bounded at four roots because switchTab deduplicates by tab, and showReview avoids duplicate equal review keys. Detail callbacks append freely, so rapid repeated delivery before the first transition settles could add equal Document, Camera or PageViewer keys. A camera or review callback racing an external entry could act on the current stack without checking that its emitting entry still owns the top. Camera event collection is gated on RESUMED, which narrows the race. Navigation 3's decorator scoping makes equal entry identities worth checking for shared state or incorrect disposal.

**Evidence.** `ScanlyNavigation.kt:150–179,215–235,323–325,338–345,349–358,413–436,452–460`, `feature/camera/src/main/kotlin/dev/turjo/paperless/feature/camera/CameraScreen.kt:179–209`, `feature/editor/src/main/kotlin/dev/turjo/paperless/feature/editor/ReviewScreen.kt:64–72`. [Navigation 3 entry scopes](https://developer.android.com/guide/navigation/navigation-3/save-state).

**Minimal fix.** Require the initiating entry to still be top before appending, replacing or popping. Reject duplicate equal detail requests where no separate instance is intended. Exercise rapid taps and external intent delivery during review and camera transitions.

## Additional verified checks

- **Secrets and artifacts.** CI runs on push and `pull_request` with a read-only token and no referenced signing secrets. Public fork PRs do not receive repository secrets under GitHub's normal fork rules. Release signing secrets are explicitly injected only into Signing key, and the step redirects values to files without shell tracing or printing their transformed contents. CI uploads only build reports/test results. The build artifact contains only `release-assets/*.apk`, and the patches artifact uploads only `release-assets/`. Neither named secret path matches these globs. Build and patches use contents read, publish alone uses contents write, and manual dispatch is skipped by the publish job. Signed dry-run APKs are retained as artifacts for 14 days and should be treated as distributable builds in a public repository. Evidence `.github/workflows/ci.yml:3–10,48–56`, `.github/workflows/release.yml:19–26,74–88,109–116,123–152,154–172`. [GitHub fork workflow security](https://docs.github.com/en/actions/reference/security/securely-using-pull_request_target), [GitHub artifact access](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/download-workflow-artifacts).
- **Shell inputs and caches.** Dispatch input and tag name enter through the environment and are validated before becoming interpolated version outputs. Remaining shell interpolation uses the repository identifier and the validated version. No direct event-payload shell injection was identified. Normal fork PR cache writes live under their merge ref and cannot feed this tag release as default-branch entries. setup-gradle defaults to read-only off the default branch, while trusted default-branch cache entries can still be restored by a release. Evidence `.github/workflows/release.yml:32–52,67,90–104,138–142,174–184`, `.github/workflows/ci.yml:4–7,35–40`. [GitHub cache scoping](https://docs.github.com/en/actions/reference/workflows-and-actions/dependency-caching), [Gradle setup v4 caching](https://github.com/gradle/actions/blob/v4/docs/setup-gradle.md).
- **Patch contract.** The default policy takes the three greatest older published versions plus the greatest older stable in the available list. That supports skipped versions and same-core nightly-to-stable upgrades. Drafts and equal/newer versions are excluded. The pipeline verifies both APKs with apksigner and compares the first reported signer digest. A patch strictly above 80% is discarded, and exactly 80% is retained as documented. The generator verifies the reconstructed bytes before writing the patch. An installed APK with different bytes, a failed download, or a corrupt patch takes the full-APK fallback. Evidence `scripts/release/make_patches.py:26–36,55–73,82–125`, `tools/apk-patch/make_patch.py:23–36,62–73`, `docs/release/RELEASING.md:40–51`, `UpdatesViewModel.kt:178–208`.
- **Tag handling.** The helper only creates an annotated tag, refuses a local collision, and uses a non-force push. A remote collision is rejected by the normal non-force tag update rule, subject to the partial push issue in H3. The publication guard stops for either a draft or a published release that the authenticated CLI can view. Evidence `scripts/release/new-release.sh:17–27`, `.github/workflows/release.yml:174–191`.
- **Predictive Back and tab retention.** The post-display handler is composed unconditionally and enabled only for Home with retained roots. Under Compose's last-enabled-handler rule it wins over the earlier display handler in that state. Elsewhere, a normal display pop previews its previous scene, and screen-specific BackHandlers can consume Back for actions such as camera close or reader immersive exit. Verify gesture preview, cancellation and commit on a device for cold start Library, warm tabs, Home with retained roots, Camera, and Review. The stack decorators retain supported saveable and ViewModel state for retained keys. Plain composition state, such as the reader's `showThumbnails`, can reset once an entry leaves composition. Evidence `ScanlyNavigation.kt:150–159,307–325,465–467`, `feature/camera/src/main/kotlin/dev/turjo/paperless/feature/camera/CameraScreen.kt:209`, `feature/reader/src/main/kotlin/dev/turjo/paperless/feature/reader/ReaderScreen.kt:213–219,272–280`. [Compose back APIs](https://developer.android.com/reference/kotlin/androidx/activity/compose/package-summary), [Navigation 3 state saving](https://developer.android.com/guide/navigation/navigation-3/save-state).

## Five fixes before the first nightly

1. Protect production signing credentials behind approved immutable refs and keep them out of manual dry runs. See H1.
2. Pin release actions, the Python package and the Gradle distribution. Verify the production certificate and APK identity immediately before publication. See H2 and L3.
3. Validate canonical version and code before tagging, make the ref push atomic, and require CI for the built SHA before publication. See H3 and M2.
4. Make historical APKs optional for patch generation and provide a verified draft recovery path. See H4 and M1.
5. Seed Home consistently and preserve the user's navigation when external entries interrupt a camera or review flow. Check Back and predictive Back from the shortcut, tab, camera and review paths. See M5 and M6.
