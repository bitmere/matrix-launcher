# Tasks — Liquid Glass v2

- [x] Replace per-channel `quickActionLevels` with luminance-preserving Rec.709 shoulder roll-off and `1.48×` vibrancy.
- [x] Tint toolbar glass with ambient wallpaper hue (`weight = 0.24`).
- [x] Replace `clipPath` and opaque `1.dp` white stroke in `QuickActionLens` with cached `BitmapShader`, `0.75.dp` directional Fresnel hairline, subtle inner shadow, and motion stretch.
- [x] Tighten SDF Fresnel sheen (`weight^8`) in `ToolbarWarpGeometry` and add circular meniscus curvature, corner-weighted chromatic dispersion, and inner bevel shadow in `MatrixToolbarAgsl`.
- [x] Add `1.22×` vibrancy to shared `wallpaperBlur`, enable AGSL on settled `HomeDockGlass` (`FULL` API 33+), upgrade `FocusLight` to a tight spring specular rim sweep, and add `1.035×` 2-layer artwork lift on `NowPlayingCard`.
- [x] Upgrade `MatrixGlass.edgeWidth` (`0.5.dp`) directional hairline on `MatrixPanel`, AI summary, `homeGlass`, and soften focused control border to `1.15.dp`.
- [x] Upgrade and SHA-pin all GitHub Actions in `ci.yml` and `release.yml`.
- [x] Update `exifinterface` (`1.4.2`), `zxing:core` (`3.5.4`), and `org.json:json` (`20260814`).
- [x] Add Liquid Glass section to `DESIGN.md`, add `ToolbarWarpTest` chroma test, bump `version.properties` to `3.2.0` (`211`).
- [ ] Run structure & Python tests, push PR, wait for green CI, squash merge, tag `v3.2.0`, and publish release.
