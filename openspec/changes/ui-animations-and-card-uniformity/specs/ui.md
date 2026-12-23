# UI animations and card uniformity spec

## Requirements

- All newly enabled panel, menu, scroll, focus, reorder, search pane, and skeleton-pulse animations MUST respect `LocalMatrixCapabilities.current.transitions` so reduced-motion mode disables decorative transitions.
- `MatrixPanel` MUST animate slide and alpha (`220ms`) on entrance from Home, depth changes, and same-depth page switches when `transitions` is enabled.
- `MatrixButton` and `MatrixTextEntry` MUST use shared `matrixFocusScale` without double-scaling TV Material surfaces.
- `NowPlayingCard` artwork focus lift MUST use `MatrixLayout.cardFocusScale` and `MatrixFocusMotion` spring parameters.
- `MatrixMediaCard` MUST keep default parameter values `reserveMetaLine = false` and `compactCaption = false`, and `FocusAwareMediaTitle` MUST default `lines = 2`.
- `MatrixMediaGrid` MUST derive its placeholder `ArtworkPalette` locally from the active Material theme without mutating global state.
- `MatrixSearchScreen` Installed apps row MUST derive card width from `MatrixLayout.cardWidth` / `HomeCardSizing.APP_COLUMNS` and space items with `MatrixLayout.gap`.
- `MatrixLayout` constants covered by `MatrixLayoutTest` MUST remain unchanged.
