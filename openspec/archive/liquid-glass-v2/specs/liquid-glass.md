# Spec — Liquid Glass v2

## Requirements
- **Chroma preservation**: `balanceQuickActions` must roll off bright luminance without collapsing R/G/B independently into gray; bright sky blue must keep spread >= 70 while rolling luminance below 140.
- **Hairline Fresnel rim**: `MatrixGlass.edgeWidth` is `0.5.dp` with directional top-left key light and low side alpha; `QuickActionLens` uses a `BitmapShader` (no `clipPath`) and `0.75.dp` directional Fresnel rim.
- **Corner-weighted dispersion**: API 33+ AGSL shader evaluates 1 texture tap in the flat interior and adds subtle corner-weighted R/G/B dispersion strictly on the curved bevel corners.
- **Accessibility & motion**: Existing WCAG 4.5:1 / 3.0:1 contrast checks remain enforced. Reduced motion disables lens stretch and crossfades.
- **Pinned CI/Release actions**: Every GitHub Action in `ci.yml` and `release.yml` is pinned to a full 40-char commit SHA.
