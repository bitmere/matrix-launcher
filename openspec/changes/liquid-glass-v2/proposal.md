# Matrix 3.2.0 — Liquid Glass v2 & Toolchain Upgrades

## Summary
Upgrades Matrix's Liquid Glass optical pipeline (inspired by Apple tvOS 26 / iOS 26 Liquid Glass and `Kyant0/AndroidLiquidGlass` optical layering, written completely fresh with zero new dependencies), upgrades and SHA-pins all GitHub Actions, and bumps outdated compatible dependencies (`exifinterface`, `zxing`, `org.json`).

## Key Changes
- **Luminance-preserving vibrancy**: fixes gray sky wallpaper behind the toolbar across all API tiers.
- **Hairline Fresnel rims & `BitmapShader` `QuickActionLens`**: eliminates thick opaque white borders and drops `clipPath`.
- **Corner-weighted AGSL chromatic dispersion**: adds subtle optical prism edge depth on qualified API 33+ devices while keeping the flat center at 1 sample.
- **Toolchain security**: upgrades and SHA-pins all CI/release actions (clearing Node 20 and `setup-java@v4` warnings) and updates compatible Maven dependencies.
