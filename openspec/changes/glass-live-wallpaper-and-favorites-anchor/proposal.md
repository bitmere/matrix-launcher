# Live wallpaper glass accuracy and Favorites return anchor

## Why

After the `3.2.5`–`3.2.9` updates, two Home regressions were reported with a TV photo:
1. Liquid Glass behind Quick Actions and the Favorites bar could display an old/stale wallpaper (and an overly saturated orange strip) while the live wallpaper behind Home showed a newer image.
2. Going Down from Favorites to a channel card and pressing Up back to Favorites could leave the Favorites heading scrolled off-screen with the Favorites dock pinned at the top under the clock.

## What changes

- Key `WallpaperHoldCache` on both file path and `length:lastModified` stamp.
- Track `decodedIdentity` and `decodedGeneration` on `MatrixGlassSource`, pair each `HomeFrost` with its exact decoded `Bitmap`, clear stale parked state on identity/generation change, snap `fraction` back to `1f` when dropping previous frost or finishing/cancelling a fade, and refresh `HomeDockGlass` crop on frost publication changes.
- Lower stacked dock warp saturation in `MatrixToolbarWarp` from `1.48f` to `1.18f`.
- In `MatrixHomeSurface`, intercept Up from the first content row into `moveToRow(favoritesKey)`, scroll to the hero anchor (`index = 0`, `offset = 0`) even when Favorites is partially visible, always anchor Favorites to `0` when no Now Playing card is active, and attach `AtomicRowBringIntoViewElement` to the Favorites hero box when `nowPlaying == null`.
- Bump version to `3.2.10` (`versionCode 221`).
