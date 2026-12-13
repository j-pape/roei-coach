# Project instructions

Roei-Coach is a rowing-technique coaching app. The Android app (Kotlin/Compose) lives in `android/`; an iOS version is being built with Kotlin Multiplatform (plan: `PLAN.md` phase 9 and `docs/fase-9b-plan.md`).

## Language
- **English:** all code, including identifiers, comments/KDoc, test names, non-user-facing log messages, CI workflow and step names, and scripts. Commit messages, pull request titles and pull request descriptions are also in English.
- **Dutch:** user-facing app texts (`android/shared/src/commonMain/composeResources/values/strings.xml`) and project documents (`docs/`, `PLAN.md`, `README.md`, `CHANGELOG.md`).
- Existing Dutch comments are being translated module by module; when you change a line that still has a Dutch comment, translate that comment, but do not translate unrelated parts of a file in the same change.
- `lab/` and `website/` are maintained separately and are out of scope for the translation pass.

## Workflow
- Work on a branch and open a pull request against `main`. **Never merge pull requests**; the owner merges them.
- **Open every pull request as a draft** (`gh pr create --draft`). Only mark it ready for review (`gh pr ready`) after all CI checks are green and the work has been reviewed (by the lead, when a lead delegates to developers). Developers never mark a PR ready themselves. A draft means: do not merge yet.
- Do not touch `lab/` or `website/` unless the task is explicitly about them; they are worked on in separate sessions.
- Wait for CI on the pull request to finish and fix failures. A run cancelled by concurrency or by a macOS runner that never started is not a code failure: re-run it (`gh run rerun`).
- Update `docs/fase-9b-plan.md` (Dutch) with an outcome section when finishing an iOS step.

## Security and privacy (the repository is public)
- Never print, copy or commit `android/keystore.properties`, anything in `android/signing/`, or their passwords.
- App Store Connect API keys (`.p8`) live only in GitHub Secrets (`APPLE_TEAM_ID`, `ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_KEY_P8`); never in the repo, logs or chat.
- Never commit photos or videos of real people. Test media is generated (e.g. ffmpeg `testsrc`, synthetic landmarks) or fetched in CI with a checksum, and is not stored in git.

## Building and testing (from `android/`, via Docker)
- `docker compose --profile build run --rm app-build` (debug APK)
- `docker compose --profile test run --rm core-test` (JVM and linuxX64 tests of the KMP modules)
- `docker compose --profile tools run --rm gradle <tasks>`, e.g. `:app:testDebugUnitTest :app:minifyReleaseWithR8`
- `docker compose --profile build run --rm app-release` (signed release; needs the local keystore)
- Several sessions share the Docker daemon and the Gradle cache volume. **Never `docker kill`, `stop` or `rm` containers you did not start yourself**, and run your own Docker builds one after another. On "Timeout waiting to lock journal cache", wait and retry.
- iOS cannot be built locally (no Mac): iOS compilation, simulator tests and screenshots run in GitHub Actions (`core-ios.yml`, `ios-app.yml`). Download screenshots with `gh run download` and look at them.

## Architecture
- `:core` (KMP: jvm, iosArm64, iosSimulatorArm64, linuxX64): pure computation (analysis, video math, pose-model choice). `commonMain` must not use `java.*` or `android.*`; use the helpers in `PlatformFree.kt` (`roundHalfUp`, `formatFixed`, `MonoClock`). linuxX64 exists only to catch Kotlin/Native errors locally.
- `:storage` (KMP): Room KMP database, Okio file storage, JSON, `SessionStore`.
- `:shared` (KMP + Compose Multiplatform): screens, ViewModels, navigation, strings; builds the dynamic iOS framework `Shared`. Platform specifics go behind interfaces or `expect`/`actual` (Android implementations in `:app`, iOS in `shared/src/iosMain`).
- `:app`: Android-only parts (MediaPipe, MediaCodec, Media3, camera, BLE, PDF, drone).
- `iosApp/`: XcodeGen `project.yml` (the `.xcodeproj` is not in git), SwiftUI host, Swift MediaPipe bridge. Bundle id `nl.roeicoach`, iOS 17+, iPhone only, portrait.

## Kotlin/Native pitfalls in common code
- No `,` or `()` in backtick test names; no `Math.`, `String.format`, `.format(`, `toByteArray()` (use `encodeToByteArray()`), `System.*` or `java.*`.
- Okio in common code needs `import okio.use`.

## Strings (Compose Resources)
- All texts are in `android/shared/src/commonMain/composeResources/values/strings.xml`; only `app_name` is duplicated in Android resources for the manifest.
- Composables use `stringResource(Res.string.x)`; non-composable code uses `str(Res.string.x, ...)`.
- Compose Resources supports only `%N$s` and `%N$d`; write a literal `%` as is (no `%%`), no `\'` escapes, and leading/trailing whitespace is kept (unlike Android).

## Analysis and data integrity
- Golden tests guard analysis results: never loosen their tolerances.
- Pose model: `pose_landmarker_heavy` for analysing recordings, `full` for live and finding persons; always via `PoseModel.forUse(PoseUse)`.
- Database: Android keeps framework SQLite (no `setDriver`); iOS uses `BundledSQLiteDriver`. Never change the schema without a Room migration and an exported schema (`android/storage/schemas/`); existing user data must survive updates. Keep on-disk file formats and paths compatible.

## iOS specifics
- MediaPipeTasksVision is pinned by commit (not version) because the package uses `unsafeFlags`; `Shared` must stay a dynamic framework.
- AVPlayer runs in a Compose `UIKitView` with a custom `UIView` overriding `layoutSubviews` (`onResize` is not called).
- First iOS release has no drone mode and no video export.
- Xcode is selected as latest-stable in CI; builds must use the iOS 27 SDK before April 2027 (ITMS-90725).

## Releases and versions
- Android `versionCode` = major*1,000,000 + minor*10,000 + patch*100 (derived from `versionName` in `android/app/build.gradle.kts`).
- iOS uses the Android `versionName` as version and `github.run_number` as build number. TestFlight uploads run only via the manually started `ios-testflight.yml` workflow (see `docs/ios/testflight.md`).
