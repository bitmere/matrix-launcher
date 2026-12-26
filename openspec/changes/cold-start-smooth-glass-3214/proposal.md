# Cold-start instant Home and seamless Liquid Glass (`3.2.14`)

## Why
Live captures on TCL Smart TV Pro (`G08_4K_GB`, Android 14, Mali-G52) running `v3.2.13` showed a multi-stage cold-start stall:
- **Blank black screen (~1.2 s)**: `pathMs=627`, `boundsMs=448`, `firstSharpPublishedMs=1192`, `first frame=653 ms`, `Davey! 798 ms`.
- **Late, abrupt Liquid Glass (~2.9 s)**: `firstFrostPublishedMs=2919`, then both the header pill and dock tray snapped from opaque charcoal slabs to translucent glass in a single frame.
- **"Edit favorites" flash & staggered icons**: `ComposeHomeActivity` initialized `loading = false` with an empty `HomeSnapshot`, `HomeArtwork` had no disk cache and serialized banner decodes behind one instance lock (causing an `ApkAssets` GC storm), and cold start waited for all app labels and TV channel rows before showing Favorites.
- **Main-thread dim composite**: `MatrixBackdropState.bakedDimmed()` allocated and painted a full 1080p dimmed bitmap synchronously on the first UI draw frame.

## Changes
1. **Cached frost & bounds in `WallpaperHoldCache`**: persist the `854×480` frosted raster, `WallpaperAnalysis` (`tint`, `luminance`), and compact binary `HomeWallpaperBounds` alongside the sharp frame, keyed by wallpaper path, file stamp, geometry, radius, theme, and dim stops. Skip re-saving the sharp JPEG when its stamp already matches.
2. **Off-main pre-dimmed wallpaper**: move `bakeWallpaperDim` off the UI draw path into `MatrixGlassSource` (`Dispatchers.Default`), store `bakedDecoded`, and draw it directly in `MatrixBackdropState`. Seed `MatrixGlassSource.size` from `displayMetrics` so cache restoration begins immediately without waiting for `onSizeChanged`.
3. **Single-read `measureWallpaperBounds`**: fetch all pixels of the `854×480` frost bitmap once instead of repeated overlapping JNI `getPixels` row calls.
4. **Seamless Liquid Glass reveal**: add a zero-allocation reveal crossfade (`animateFloatAsState`, `320 ms`, `FastOutSlowInEasing`, no `saveLayer` or extra scratch render targets) from the solid backing to frosted/warped glass, Fresnel rim, and reflection; remove the artificial `140 ms` delay on initial dock lens preparation.
5. **Instant Favorites & disk-cached app banners**: persist `{ id, title }` favorites in `cacheDir/home-startup-favorites.json`; initialize `ComposeHomeActivity.loading = true`; restore cached favorites immediately during `onCreate()`; add a version/timestamp-validated disk cache and per-package locks to `HomeArtwork` so favorite banners restore in parallel with zero `ApkAssets` GC churn.
6. **Accurate timing instrumentation**: pair `decodeStarted()` / `decodeFinished()` on both cache hits and fresh decodes so `lastDecodeEndMs` never remains `-1`.
