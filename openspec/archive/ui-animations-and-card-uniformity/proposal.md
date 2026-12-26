# UI animations and card uniformity

## Why

An audit of Matrix Launcher's navigation transitions and card components showed several inconsistencies across screens:
- `MatrixPanel` lacked slide+fade transitions on entrance, depth changes, and same-depth switches.
- `MenuMarker` and vertical Home row scrolling (`moveToRow`) gated smooth motion on `animations` rather than `transitions`, leaving `STATIC` TVs without the sliding focus bar or smooth row jumps.
- Focus scale/motion tokens diverged across `QuickActionLens`/`FocusLight`, `menuRow` buttons, `NowPlayingCard`, `MatrixTextEntry`, and `MatrixOrderScreen`.
- Search panes switched abruptly and skeleton loaders (`MatrixLoadState` and AI suggestion chips) were static.
- Card shapes, padding, `"See all"` chrome, placeholder palette derivation, metadata baseline alignment, and Search's Installed apps sizing used hardcoded one-off values instead of shared `MatrixCardDefaults` / `MatrixLayout` tokens.

## What changes

- Unify panel, menu, scrolling, focus, reorder, search pane, and loading animations behind shared motion tokens and `LocalMatrixCapabilities.current.transitions`.
- Standardize card corner radii, caption padding, `"See all"` chrome, media grid spacing, theme-derived `ArtworkPalette`, metadata row height reservation, compact wallpaper captions, and Search installed-app card widths.
- Bump release metadata to `3.2.4` (`versionCode 215`).

## Non-goals

- Do not alter `MatrixLayout` invariants asserted by `MatrixLayoutTest` (`homeArtworkEdge`, `channelInset`, `dockTrayInset`, `dockInset`, `artworkInset`, `fittingColumns`).
- Keep `core` Android-free and preserve existing `MatrixMediaCard` default parameter compatibility.
