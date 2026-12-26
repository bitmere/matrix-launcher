# Cold-start Home & Seamless Liquid Glass Specification

## Requirements

### Instant startup Favorites
- Cold start MUST NOT show the `Edit favorites` tile before the first app/favorites load completes.
- When a startup favorites cache exists, Home MUST restore saved favorite IDs and titles on `Dispatchers.IO` and preload their disk-cached banners in parallel without querying `PackageManager` or TV providers.
- Loading cached favorites MUST NOT prevent the subsequent local TV channel snapshot from publishing before optional SIMKL sync completes.

### Fast Wallpaper & Frost Restoration
- `WallpaperHoldCache` MUST validate both sharp and frost entries against the source identity, file stamp (`length:lastModified`), display dimensions, blur dimensions, blur radius, theme base color, and dim stops.
- Cache hits MUST restore sharp bitmap, pre-dimmed bitmap, frost bitmap, ambient analysis, and extrema bounds without re-running CPU blur or re-encoding the sharp JPEG.
- Wallpaper dim compositing MUST run off the UI draw thread whenever prepared by `MatrixGlassSource`.

### Seamless Liquid Glass Reveal
- Header and dock glass surfaces MUST smoothly crossfade from their opaque contrast fallback backing to frosted/warped glass, Fresnel rim, and reflection without allocating a `saveLayer` scratch render target.
- The initial dock warp preparation MUST NOT wait for the scroll-settling debounce delay.
- Reduced-motion mode MUST snap directly without animating.

### Parallel Disk-Cached App Artwork
- `HomeArtwork` MUST store rendered `480×270` `RGB_565` banners and accent colors on disk, validated against package version and last-update time.
- Concurrent requests for distinct packages MUST decode in parallel rather than serializing on a single instance lock.
