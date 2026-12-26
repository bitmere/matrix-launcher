# Tasks — v3.1.0 Cleanup & Optimization

- [x] Fix `UpdateCheckController` cancellation, structured concurrency, and cached-APK retention.
- [x] Route AI IMDb cross-reference through `SimklClient.lookupImdbId` outside `simklGate`; add `SimklClient.isLookupAllowed()`.
- [x] Synchronize `GuardKeep.screenOn`, standardize `ContextCompat.RECEIVER_NOT_EXPORTED`, fix `HomeKeyService`/`InputKeyService` unbind cleanup, mark `HomeKeyService.running` volatile.
- [x] Harden `AotOptimizationManager`, `UpdateInstallResultReceiver`, `MatrixAiClient`, `MatrixAiTransport`, `MatrixAiProviders`, `MatrixWebSearchEngine`, `HomeFeedSource`, `ThemeProvider`, `BoundedInput`, `MatrixRuntime`, `MatrixSettingsState`, `MatrixBackup`, and `MatrixBackupFiles`.
- [x] Update `.github/workflows/ci.yml`, `.github/workflows/release.yml`, `app/build.gradle`, `gradle.properties`, `scripts/build.ps1`, and `tools/audit_structure.py`.
- [x] Apply TV performance/stability fixes in `MatrixGlassSurface`, `MatrixHomeSurface`, `MatrixButton`, `MatrixCards`, `MatrixWallpaperFrost`, `MatrixFocusMotion`, `MatrixOrderScreen`, `MatrixAccountScreen`, `ClockActivity`, `MatrixFocusRow`, `MatrixSearchScreen`, `MatrixSettingsPages`, `WallpaperImportActivity`, `MatrixClockScreen`, `MatrixHomeScreen`, and `MatrixMenu`.
- [x] Remove confirmed dead symbols (`MatrixTheme.contrastRatio`, `MatrixLayout.{focusFadeMillis,artworkFadeMillis}`, `MatrixPrefs.ROTATION_MINUTES_DEFAULT`) and deduplicate SHA-256 hex / `SimklClient.DEFAULT_SECTIONS`.
- [x] Fix timing-dependent sleeps in `MatrixGlassSourceTest` and `HomeFeedSourceTest` and add `CleanupRegressionTest`.
- [x] Bump `version.properties` to `3.1.0` (`210`), update `CHANGELOG.md`, `README.md`, `.cursorrules`, `llms.txt`, `docs/CLEANUP.md`, and `tools/adb_tv.ps1`.
- [ ] Run structure audit, Python unit tests, and Gradle `-Mode Check` (unit tests + release lint) and review diff.
- [ ] Push branch, open PR, wait for green CI, squash merge, tag `v3.1.0`, and run GitHub Actions release workflow after explicit user approval.
