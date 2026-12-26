# Tasks

- [x] Restore clipped-strip `DST_IN` + `backdrop.draw()` fading in `MatrixScrollEdges.kt` and add `matrixHorizontalScrollEdges` for Search chip rows.
- [x] Remove the outer `MatrixGlass` border on full-screen `wide` pages and refine `MatrixPanel` transition easing (`260 ms`, `FastOutSlowInEasing`).
- [x] Sync Cinema title/logo to `glassSource.key?.identity`, call `wallpaperTiming.decodeFinished()` for Cinema frames, and retain previous `cinema:` `ToolbarWarpFrame` during replacement renders.
- [x] Add Cinemeta/Metahub hero backdrop fallback with bounded LRU cache and unit tests in `CinematicHomeTest.kt`.
- [x] Replace `sharedGlowShader` with a lazy per-border `RuntimeShader` and gate AGSL `drawGlow` + `Modifier.dropShadow` to `MatrixMaterialQuality.FULL`.
- [x] Enable `android:enableOnBackInvokedCallback="true"` in `AndroidManifest.xml`.
- [x] Bump `version.properties`, `README.md`, and `CHANGELOG.md` to `3.2.11` (`versionCode 222`).
- [x] Run `audit_structure.py`, Python tests (64/64), `:core:test`, `:app:testDebugUnitTest`, `:app:lintRelease`, and `:app:assemblePreview` locally.
- [x] Install and verify `com.matrix.launcher.preview` (`3.2.11-dev`) on TCL Smart TV Pro (GPU p50 `23 ms -> 14 ms`, borderless full-screen pages, clean scroll-edge fades, zero crashes).
- [ ] Commit, push PR, wait for green CI, squash-merge, tag, and publish signed `v3.2.11` release (after explicit user approval).
- [ ] Follow-up cleanup PR after `v3.2.11` is verified live (subpackages, split >700L files, fold tiny helpers, reuse `BoundedCache`, unify `MatrixScrollEdges` strip helper, archive old `openspec/changes/`).
