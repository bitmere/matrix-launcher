# Tasks

- [x] Add `WALLPAPER_RSS_URL`, `WALLPAPER_API_PROVIDER`, `WALLPAPER_API_KEY`, `WALLPAPER_API_QUERY`, `WALLPAPER_CUSTOM_STATUS` in `MatrixPrefs.kt`
- [x] Implement `CustomWallpapers.kt` (HTTPS URL, XML RSS feed via `XmlPullParser`, Wallhaven/Unsplash/Pexels official APIs)
- [x] Expose `importImageUrl`, `importRssFeed`, and `downloadFromApi` in `MatrixWallpaperRepository.kt`
- [x] Add settings pages in `MatrixWallpaperScreen.kt`
- [x] Add `CustomWallpapersTest.kt`
- [x] Run full validation (`audit_structure.py`, Python tests, Gradle `:core:test :app:testDebugUnitTest :app:lintRelease :app:assemblePreview`)
- [ ] PR → green CI → squash merge → tag & publish `v3.5.0`
