# Matrix Home visual and focus fix

## Why

On the TCL Android 12 TV, Home's wide header and dark Favorites dock read as one heavy band. The scrolling list can pass under the header, and D-pad Down from the toolbar can fail to reach Favorites. Live source blur on a qualified API 31 device can also recapture during unrelated animations.

## Change

- Measure the pinned header separately and give the list a clipped viewport. Keep the Favorites label and dock together and route toolbar Down directly to the retained tile, first tile, or Edit Favorites.
- Limit glass to the toolbar tray. Use cached frost on API 31, and confine qualified API 32+ live blur to wallpaper behind the tray. Use lighter wallpaper dimming and a decorative dock wash with local text contrast.
- Extend the opt-in `--matrix-ui` dump and the Home navigation check so device runs can exercise the regression and identify the active render path.
