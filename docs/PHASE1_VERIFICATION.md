# Phase 1 verification

Date: 2026-12-28 (local development machine).

## Environment

- Windows, PowerShell.
- JDK 25.0.3 from `C:\Program Files\Android\Android Studio\jbr` (`JAVA_HOME` set for the commands).
- Gradle wrapper 9.5.1, AGP 9.2.1, Kotlin 2.3.21, compileSdk 37, targetSdk 36.
- A git-ignored `PipeMusicClient/local.properties` points at the local Android SDK.
- Dependencies and the Gradle distribution were cached in a workspace-local
  `GRADLE_USER_HOME` (`.gradle-home/`, excluded through `.git/info/exclude`).
- Gradle was run with full host access for the build commands because the sandboxed JDK reports
  otherwise-writable workspace directories as non-writable (Gradle's `File.canWrite` check). This
  is a build-environment issue, not a code change.

## Command run

From `C:\Users\aaron\programs\PipeMusic\PipeMusicClient`:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:GRADLE_USER_HOME = 'C:\Users\aaron\programs\PipeMusic\.gradle-home'
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain
```

Final result: **BUILD SUCCESSFUL** (`67 actionable tasks: 20 executed, 47 up-to-date`, 2m 9s).
The earlier full run before the final review fixes also succeeded, as did the incremental
`testDebugUnitTest` runs after each feature branch.

## Unit tests

Final aggregate from `app/build/test-results/testDebugUnitTest`:

| Metric | Result |
| --- | --- |
| Suites | 17 |
| Tests | 143 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 7 |

All seven skipped tests are `GitHubLiveSyncTest`, which runs only when
`PIPEMUSIC_GITHUB_TEST_TOKEN` is set. That matches the existing test design.

New Phase 1 test coverage:

| Test class | Tests | Covers |
| --- | --- | --- |
| `SourcePriorityResolverTest` | 9 | Default/custom source order, unavailable candidates, override and fallback, lossless/bitrate/codec tie-breaks, stable ties, preference round-trip, codec/MIME/suffix mapping, quality label/bitrate helpers |
| `DownloadPathTemplateTest` | 11 | Default audio/video templates, playlist templates and optional segments, illegal/reserved/long segment sanitisation, traversal/template validation, fallback values, collision suffixing, rule precedence and normalization |
| `LocalFolderTreeTest` | 5 | Nested folder tree construction, root files, missing/other-root exclusion, flatten/expand depths, traversal-segment filtering, bitrate estimates/extension helpers |
| **Total new** | **25** | |

## Debug APKs

Generated under `PipeMusicClient/app/build/outputs/apk/debug/`:

| APK | Size (bytes) |
| --- | --- |
| `PipeMusic_1.0.4-universal-debug.apk` | 92,350,094 |
| `PipeMusic_1.0.4-arm64-v8a-debug.apk` | 65,546,789 |
| `PipeMusic_1.0.4-armeabi-v7a-debug.apk` | 65,407,314 |
| `PipeMusic_1.0.4-x86_64-debug.apk` | 66,364,514 |
| `PipeMusic_1.0.4-x86-debug.apk` | 65,809,361 |

Signing used the standard debug signing configuration; no release signing material was used.

## Lint

`lintDebug` completed successfully and wrote:

- `app/build/reports/lint-results-debug.html`
- `app/build/reports/lint-results-debug.txt`
- `app/build/reports/lint-results-debug.xml`

The report contains 2,505 findings (710 Error, 1,109 Fatal, 685 Warning, 1 Hint). The vast majority
are existing legacy/upstream patterns in the retained NewPipe/PipePipe code and translations:
missing/extra translations for the legacy locale set, restricted APIs, unused legacy resources,
and similar. The project sets `lint { abortOnError false }`, so the lint task succeeds as before.

Findings touching the Phase 1 work were reviewed:

- New `download/`, `quality/` and `local/` files and the new download settings screen have no
  error-severity findings. There are KTX-style warnings (e.g. `edit { }` suggestions) and style
  warnings.
- Remaining error findings in `ui/MusicApp.kt` are older `context.getString(...)` calls in
  callback/effect code (11 `LocalContextGetResourceValueCall`). The newly added download
  feedback helpers were moved to top-level functions specifically to avoid adding to this count;
  those calls are reduced from the earlier 17 to 11.
- Remaining errors in `MusicPlayerService.kt` are the pre-existing notification-permission lint
  and missing `onPlayFromSearch` voice-search override. No Phase 1 behavior depends on fixing
  them.
- Adding English-only Phase 1 strings increases the existing translation lint totals; the app
  falls back to English for those keys. Translators should propagate them in a follow-up.

## Device / emulator testing

No AVD or physical device was attached in this session and the repository has no existing
instrumented test harness, so device tests were not executed here. The manual steps for each task
are listed in `docs/PHASE1_REPORT.md` and should be run on a debug build before merging to `main`,
covering at least:

1. Existing v1 database upgrade to v2 and playback of old copied local rows.
2. In-place folder scan, tree display, rescan add/update/delete, missing-file notice and playback.
3. Source/quality badge for local files and remote streams.
4. Template download into a nested app-private path and batch download with one SAF folder prompt.
5. Per-playlist and per-channel rule precedence.
6. Background playback with screen off and lock-screen controls.
7. Bottom navigation, mini-player and full-player overlays in dark and light modes.

## Not covered by automated checks

- Room migration execution on a real SQLite/Android device (schema is exported; migration SQL is
  documented in `docs/PHASE1_REPORT.md`).
- SAF provider behavior on a physical device/cloud provider.
- Actual ExoPlayer network playback of encrypted/YouTube SABR and other extractor paths (JVM tests
  do not exercise the extractor network stack).
- Instrumented Compose UI tests (none exist in the repository yet).
