# Home & Liquid Glass Specification

## Requirements

- Wallpaper work recovery: `MatrixCapabilities.WallpaperWorkState` SHALL recover from `PRESSURE` when memory pressure clears while resumed, and `STOPPED` SHALL resume on `ON_RESUME`.
- GPU probe panel compatibility: `MatrixGpuQualification` SHALL cap probe buffers at `<= 1920x1080` rather than rejecting displays above 1080p.
- Home poster caption feathering: Poster card captions SHALL feather within card clip boundaries so edges never render as hard rectangles.
- Native dialog window blur: Dialogs SHALL derive `blurBehindRadius`, `backgroundBlurRadius`, `windowShape`, and scrim opacity from `MatrixMaterialQuality` and `LocalWindowInfo.current.isCrossWindowBlurEnabled`.
