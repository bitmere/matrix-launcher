# Spec: Custom HTTPS URL, RSS & Official 4K API Wallpapers

## Requirements
1. Only `https://` URLs with no embedded userInfo are accepted for custom image URLs, RSS feeds, and API results.
2. RSS parsing supports `<enclosure>`, `<media:content>`, `<media:thumbnail>`, and `<img src>` HTTPS entries, saving up to 5 images per refresh into local offline storage (capped at 20).
3. Official API support covers Wallhaven (`ratios=16x9&purity=100`, optional key), Unsplash (`Client-ID` key), and Pexels (`Authorization` key) without hardcoded scraping.
4. All downloads run off the main thread and stay compatible with offline rotation and Liquid Glass frost.
