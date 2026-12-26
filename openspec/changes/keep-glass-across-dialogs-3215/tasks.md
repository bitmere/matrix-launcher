# Tasks — `keep-glass-across-dialogs-3215`

- [x] Capture live `v3.2.14` cold-start video and Settings → Home transition video on TCL TV.
- [x] Retain `HomeDockGlass` and `HomeChrome` warp glass across in-app dialogs while keeping `ON_STOP` parking intact.
- [x] Remove `0f → 1f` `solidFallback` double-draw overdraw in `homeGlass` and soften `pendingToolbar` tint.
- [x] Reserve `HomeDockGlass` single-row minimum height on cold start.
- [x] Bump version to `3.2.15` (`versionCode=226`) and update `README.md` and `CHANGELOG.md`.
- [ ] Run structure audit, Python tests, unit tests, and lint.
- [ ] Open PR, wait for green CI, squash-merge, tag `v3.2.15`, and run `release.yml` once approved.
