# Tasks

- [x] Key `WallpaperHoldCache` on file path and `length:lastModified` stamp.
- [x] Pair `HomeFrost` with its exact decoded `Bitmap` and track identity/generation in `MatrixGlassSource`.
- [x] Snap fade `fraction` back to `1f` on drop/cancel/exit and refresh `HomeDockGlass` crop on frost publication changes.
- [x] Reduce stacked warp saturation in `MatrixToolbarWarp` from `1.48f` to `1.18f`.
- [x] Anchor Favorites hero cleanly to `0` on Up from the first channel row and attach `AtomicRowBringIntoViewElement` when `nowPlaying == null`.
- [x] Add `WallpaperHoldCacheTest`, `MatrixGlassSourceTest` identity test, and `HomeFavoritesReturnUiTest`.
- [x] Bump `version.properties`, `README.md`, and `CHANGELOG.md` to `3.2.10` (`versionCode 221`).
- [x] Run structure audit, Python tests, core tests, compile, lintRelease, and release build (Robolectric runs in CI).
- [ ] Push PR, wait for CI, squash-merge, tag, and publish signed `v3.2.10` release.
