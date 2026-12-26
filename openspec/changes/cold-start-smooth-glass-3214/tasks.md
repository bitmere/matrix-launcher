# Tasks — `cold-start-smooth-glass-3214`

- [x] Reproduce `v3.2.13` cold start on TCL TV with video capture, `--matrix-ui`, `gfxinfo`, and `logcat`.
- [x] Persist frosted wallpaper, analysis, and compact bounds in `WallpaperHoldCache` and avoid re-writing unchanged sharp JPEGs.
- [x] Move `bakeWallpaperDim` off the UI draw path into `MatrixGlassSource` and seed initial display size from `displayMetrics`.
- [x] Read frost bitmap pixels once in `measureWallpaperBounds`.
- [x] Add zero-allocation Liquid Glass reveal crossfade in `MatrixGlassSurface` and skip initial `140 ms` dock warp delay.
- [x] Add version-stamped disk cache, disk-only cold-start restore, and per-package locking in `HomeArtwork`.
- [x] Persist startup favorites snapshot, initialize `loading = true`, and preload cached favorite artwork in parallel in `ComposeHomeActivity` / `ComposeHomeRepository`.
- [x] Add unit tests for frost/bounds cache persistence and cold-start behavior.
- [ ] Run structure audit, Python tests, unit tests, lint, and preview build.
- [ ] Install preview build on TV and verify before/after cold-start timings and screenshots.
- [ ] Bump version to `3.2.14` (`versionCode=225`) and release via PR + green CI + `release.yml` once approved.
