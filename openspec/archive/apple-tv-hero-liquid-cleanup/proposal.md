# Apple TV Hero Layout, Android 12+ Liquid Glass, and Codebase Audit Cleanup

## Why

After `2.7.25`:
1. The Favorites dock sat too close to the clock/header, slicing the next channel row at the bottom on landing and leaving Favorites half-clipped under the clock when scrolling down.
2. GPU qualification rarely triggered during active TV sessions and rejected realistic 60 Hz/Android 12+ panels, while per-recomposition `withDim` allocations reset toolbar chrome tone, `MatrixPanel` painted opaque 85–95% slabs over native blur, and glass pills used grayscale fills and partial rims.
3. Multi-agent auditing uncovered functional bugs across SIMKL lists (`"See all"` rendering as `ic_apps`, mixed list item types, missing list Retry/Previous page), cards (`tvCardClickable` dialog lockout, badge `...` truncation and hardcoded hex colors), `MatrixOrderScreen` D-pad traps, Search/AI/voice/text-entry edge cases, stale `DIAG-BUG2` diagnostics, and dead `sharpBounds`/`GlassPolicy` code.

## Change

- Add Apple TV hero breathing space (`heroTopSpace` / `heroBottomSpace`), remove Row 1 preview shrinking, and add `AtomicRowBringIntoViewNode` + top-aligned row anchoring in `MatrixHomeSurface.kt` and `ComposeRevealPolicy.kt`.
- Fix `MatrixGpuQualification` / `MatrixGpuEvidence`, upgrade 2-pass blur and glass tinting/specular rims/translucent native-blur panels (`MatrixGlassSurface.kt`, `MatrixGlassTheme.kt`, `MatrixBackdrop.kt`, `MatrixToolbarAgsl.kt`, `QuickSettingsActivity.kt`), and remove dead `sharpBounds` / `GlassPolicy` code.
- Fix `tvCardClickable` focus-loss reset, `"See all"` action tiles, SIMKL metadata & mixed lists, `MatrixListScreen` Retry/Previous page & 4-pin cap, `MatrixOrderScreen` moving-item D-pad behavior, Search pagination & voice/text-entry/AI fixes, Integrations/AppGrid/Settings sync fixes, and remove `DIAG-BUG2` diagnostics.
