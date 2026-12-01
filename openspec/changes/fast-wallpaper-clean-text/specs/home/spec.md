# Home & Wallpaper Startup Specification

## Requirements

- Clean floating typography: Home headings, clock/date labels, and media card titles SHALL render readable shadow-backed text without opaque or feathered rectangular backdrop blocks.
- Immediate decoded wallpaper display: `MatrixGlassSource` SHALL publish the decoded wallpaper bitmap to the Home backdrop before completing downsampled frost blur and contrast-grid generation.
- Prompt pressure recovery: When `MatrixGlassSource` enters `PRESSURE` on a transient trim event while resumed, recovery probing SHALL start quickly (`800 ms`) and back off cleanly on repeated pressure (`pressureRecoveryWaitMs`) instead of stalling cold startup for 10 seconds when `ActivityManager.MemoryInfo.lowMemory` is `false`.
