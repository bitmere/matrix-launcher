# Fast Cold-Start Wallpaper and Clean Home Typography

## Why

After releasing `2.7.24`, testing on TCL Android 12 over bright wallpapers showed two issues:
1. Feathered rectangular dark backings around Home floating labels (`WELCOME HOME`, clock/date, channel headers, and card captions) did not blend cleanly against bright backgrounds and rendered as uneven dark blocks.
2. Cold startup on 2 GB Android TVs could keep the Home wallpaper black for 10+ seconds because `TRIM_MEMORY_RUNNING_CRITICAL` arrives during startup even while `ActivityManager.MemoryInfo.lowMemory` is `false`, stranding `MatrixGlassSource` in `PRESSURE` with a blind 10-second initial delay while disk scans, blur work, and network refresh serialization delayed initial display.

## Change

- Replace rectangular Home text backing shaders and card caption backing spacers with crisp shadow-backed typography and focused media title highlighting.
- Recover from transient `PRESSURE` states starting at `800 ms` with backoff instead of sleeping `10s`, keep checking while resumed, publish decoded wallpaper bitmaps before blur/grid generation finishes, resolve the cached wallpaper path eagerly in `ComposeHomeActivity.onCreate`, fast-path unexpired `PersonalWallpapers.current()` lookups, avoid holding the wallpaper mutex across Commons downloads, and check blur coroutine cancellation once per scanline.
