# Keep Liquid Glass stable across dialogs & remove cold-start black flash (`3.2.15`)

## Why
Live `v3.2.14` video captures on TCL Smart TV Pro (`G08_4K_GB`, Android 14, Mali-G52) proved two wins (`firstFrostPublishedMs` dropped `2919 ms → 1636 ms` matching sharp wallpaper, `ApkAssets: Deleting` dropped `65 → 0`, all 5 real favorite icons appeared on the first rendered frame), and revealed three remaining causes of visible flashes/color shifts:
1. **Settings / dialog open color shift & return splash:** `HomeDockGlass` gated `backend` on `LocalMatrixSurfaceVisible.current`, so opening any dialog tore down and recycled the dock's `ToolbarWarpFrame` and changed its background color; `HomeChrome` similarly passed `active = false` into `homeChromeTreatment`, dropping `CPU_WARP` to `FROST`.
2. **Cold-start black-slab overdraw:** the `0f → 1f` `solidFallback` fade in `homeGlass` plus `pendingToolbar`'s `.68` black fill flashed opaque dark rectangles right over the newly published wallpaper and pushed cold-start GPU p50 from `7 ms` to `14 ms`.
3. **Favorites vertical jump:** while `loadCachedFavorites()` ran, `HomeDockGlass` collapsed to a thin bar with no reserved row height, causing `heroTop` to push Favorites down and jump upward once cards arrived.

## Changes
- Keep `HomeDockGlass`'s `ToolbarWarpFrame` alive across in-app dialogs (only gating new AGSL readbacks on `visible`).
- Retain `HomeChrome`'s rendered warp treatment when `warped != null && source?.work?.allowed == true` while an in-app dialog covers Home (`Lifecycle.ON_STOP` still parks frost when leaving the app).
- Draw `drawHomeGlassFrame` directly without the `0f → 1f` opaque `solidFallback` double-draw overdraw, and keep `pendingToolbar` translucent (`.36` instead of `.68`).
- Reserve `HomeDockGlass` minimum single-row height (`dockWidth * (9f / 16f) + MatrixLayout.dockInset * 2`).
