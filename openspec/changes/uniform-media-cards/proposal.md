# Uniform media cards for 3.2.7

## Why

Search, lists, and browse were not using one card layout. AI Discovery forced its own column count, ordinary Search packed extra columns, and a short grid could change poster size. The Card size setting therefore did not mean the same thing on every screen. AI summaries also hid behind a Read button, and enabling Catalog together with SIMKL or TMDB still meant searching one source at a time.

## What changes

- Media grids use the Card size column count and the shared portrait width. Wallpaper galleries keep their landscape layout.
- Cards share one caption structure: two-line title, one-line metadata, one-line description, with reserved blank lines so rows align. Overflow uses an ellipsis.
- The AI summary stays on the results page, two lines by default, and expands in place.
- Search offers All when more than one title catalog is enabled, and merges duplicate titles toward the richer poster, rating, and overview.
- Cinemeta rows without a poster use the Metahub image for that IMDb id. AI cards use Movie or Series badges.
- Bump release metadata to `3.2.7` (`versionCode` 218).

## Non-goals

- Do not change preference keys, package identity, or the wallpaper grid.
- Do not fold AI Discovery into All; it stays a prompt search.
- Do not publish a signed release from this branch.
