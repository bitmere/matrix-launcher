# Custom HTTPS URL, RSS & Official 4K API Wallpapers (`v3.5.0`)

## Why
Users want 4K wallpapers from custom sources without Matrix scraping or hotlinking sites whose Terms of Service forbid automated downloads (such as `4kwallpapers.com`).

## What Changes
- **Direct HTTPS Image URL importer (`CustomWallpapers.kt`, `MatrixWallpaperRepository.kt`, `MatrixWallpaperScreen.kt`)**: paste any single `https://` JPG/PNG/WebP image URL to download locally for offline rotation.
- **Public XML RSS wallpaper feed importer**: paste any user-supplied `https://` RSS/Atom XML feed URL (`enclosure`, `media:content`, `media:thumbnail`, `<img src>`) to download up to 5 images per refresh for offline rotation.
- **Official 4K API wallpaper sources**: support **Wallhaven** (no key required for SFW), **Unsplash** (user Access Key), and **Pexels** (user API Key), saving up to 5 `16:9` wallpapers locally inside the bounded 20-image offline collection.
- **No hardcoded third-party scrapers**: all API keys stay local on device; `CustomWallpapers` rejects non-HTTPS and credentialed URLs.
