# Spec — Glass, motion, and reliability

## Requirements

- **Dock glass settle:** After Home scrolling stops, Favorites dock glass samples the settled crop and rebuilds its lens from that crop.
- **Warp retry:** A transient AGSL or CPU warp miss retries while the same request remains current. Frost stays visible during the retry.
- **Stable glass composition:** Chrome tone solving and FocusLight keep a stable Compose slot sequence when frost, dialog visibility, or motion policy changes.
- **Shared focus travel:** Quick Action lens X/Y and FocusLight use `MatrixFocusMotion` stiffness and damping. Reduced motion snaps these values and still shows the settled highlight.
- **Home input:** A fresh Up/Down press during an animated Home row move cancels and retargets that move. Repeats stay deferred until the move settles.
- **AI identity:** Catalog and metadata title checks require exact cleaned-title equality. A transient `getMeta` miss keeps the supplied IMDb id. Unresolved cards with a `tt` id use the Metahub poster URL.
- **Streaming and updates:** Repeated SSE tool-call names do not concatenate. Gemini streams fall back to thought text when the visible text is empty. Update checks do not write UI state after dispose.
- **Home control and AOT:** `HomeKeyService.openHome()` catches start failures. The AOT package receiver finishes its async broadcast before the speed compile returns.
- **Held wallpaper:** Stopping Home or returning with the Home button SHALL keep the last decoded wallpaper visible. Cold start SHALL restore the saved hold frame for the current wallpaper before the fresh decode finishes. Pressure and failure SHALL still release the rasters.
- **Search progress chrome:** Search and AI Discovery progress title and live activity panel SHALL use panel glass fill, hairline Fresnel rim, and TV Material 3 type. The live search step list SHALL remain visible while searching.
