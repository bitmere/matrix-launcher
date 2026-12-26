# TCL Android 12/14 Liquid Glass Fixes and Compose 1.13 Upgrade

## Why

TCL Android 12 TVs could remain stranded in solid `CHEAP` fallback after transient memory trims or clipped poster captions into dark rectangles, while 4K Android 14 TVs (TCL C775) were excluded by the 1080p GPU qualification cap. Focus movement on Home also recomposed row containers unnecessarily, and the project needed an upgrade to Compose BOM `2026.11.01` (`1.13.0`) to adopt native cross-window blur properties and state improvements.

## Change

- Restore wallpaper work cleanly from transient `TRIM_MEMORY_*` and pressure states, isolate duplicate `ComposeHomeActivity` instances, cap GPU probe buffers to `1920x1080` instead of rejecting 4K Android 14 panels, fix AGSL readback usage/dataspace compatibility, and gate cross-window blur listeners to `FULL` tier.
- Fix Home poster aspect bounds (`>= 70%` preferred width) and inset poster caption feathering inside `ClassicCard` bounds, solve ambient text contrast against the active `MatrixAppearance.palette`, and improve drawer specular rim contrast.
- Upgrade Gradle (`9.5.0`), AGP (`9.3.3`), `compileSdk 37.1`, and `compose-bom:2026.11.01` (`1.13.0`), adopting `DialogProperties` blur APIs with `LocalWindowInfo.isCrossWindowBlurEnabled`, `computedStateOf`, `LineHeightStyle.Mode.PerLine`, `CacheWindow` list arguments, and state-based `BasicTextField` / `BasicSecureTextField`.
- Isolate D-pad focus recompositions across Favorites and channel cards and halve API 31/32 glow stroke overdraw.
