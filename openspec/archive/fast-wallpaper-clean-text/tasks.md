# Tasks

- [x] Remove rectangular dark gradient backings from Home floating text and poster captions while keeping high-contrast typography and focused card title highlighting.
- [x] Eagerly resolve cached wallpaper in `ComposeHomeActivity.onCreate`, release wallpaper mutex before network refresh, fast-path unexpired `PersonalWallpapers.current()` checks, publish decoded bitmaps before blur/map passes, and check blur cancellation per scanline.
- [x] Update `MatrixGlassSource` memory-pressure recovery to probe promptly (`800 ms`) with backoff when memory is available and add `pressureRecoveryWaitMs` unit tests.
- [x] Verify tests, lint, and visual/cold-start behavior on TCL Android 12 TV (`192.168.29.219:5555`).
- [x] Bump `version.properties` to `2.7.25` (`versionCode=174`) and add `CHANGELOG.md` entry.
