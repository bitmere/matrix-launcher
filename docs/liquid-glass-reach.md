# Liquid glass design reach

Status: as shipped in Matrix 2.7.23 (main @ `e4d162ef`, 2026-11-30).
Sources: per-device glass research 2026-11-29 (81 sources),
the glass-redesign OpenSpec change (`openspec/changes/glass-redesign/`),
the glass-fence-and-scrim-fixes change
(`openspec/changes/glass-fence-and-scrim-fixes/`), and the 2.7.21–2.7.23
changelog entries. Code paths are under
`app/src/main/java/com/matrix/launcher/` unless stated otherwise.

## What ships

### Toolbar lens — held wallpaper only

- The toolbar refracts the shared cached frost under it. Nothing is
  captured live per frame.
- API 31/32: CPU lens, any tier except CHEAP. API 33+: AGSL lens, only
  when the tier is FULL and the GPU qualifies. CHEAP gets no lens.
  (`MatrixSurfacePolicy.kt:9-13`)
- Contrast is re-solved on the warped pixels, so toolbar text stays
  readable on any wallpaper.
- Fallback chain: scrolling → solid; lens unavailable or backdrop
  unverified → verified frost; frost unverified → solid.
  (`MatrixSurfacePolicy.kt:18-25`)
- 2.7.23 fence fix: the AGSL readback polls the graphics fence with
  zero-duration waits against a monotonic deadline
  (`MatrixFenceReadback.kt`), so a fence that never signals can no longer
  strand the only process-wide AGSL slot for hours. API 31/32 (CPU lens)
  was never affected.

### Everything else stays on cached frost

- Favorites dock and Now Playing use the shared cached frost (18 dp
  nominal), never the lens. CHEAP or no wallpaper → solid.
  (`MatrixSurfacePolicy.kt:27-28`)
- Dialogs: blur-behind when the tier is FULL and the platform supports
  it, with a solid backing otherwise.
  (`MatrixSurfacePolicy.kt:30-31`, `MatrixDialogBlur.kt`)
- Text: feathered backings sized to the text — clock, headings, poster
  captions — instead of flat slabs. Clock lines: 12 dp horizontal
  feather, 3 dp vertical (`GlassPolicy.kt:261`); caption bands: 6 dp /
  4 dp (`GlassPolicy.kt:270`).
- Contrast: per-cell darkest/brightest wallpaper values feed the solver;
  text falls back to a safe colour while scrolling or before it is
  solved. Bar: 4.5:1 ordinary text, 3:1 large text / non-text.
- Wallpaper decode is bounded before allocation (a sample size caps the
  native decode); memory trims park wallpaper work instead of restarting
  it (cancel, drop references, return on stop/resume).

## API-level matrix

|  | API 31/32 (Android 12/12L) | API 33+ |
| --- | --- | --- |
| Toolbar lens | CPU warp (STATIC and FULL; not CHEAP) | AGSL warp (FULL only, GPU-qualified) |
| Dock / Now Playing | Cached frost | Cached frost |
| Live blur | Removed in 2.7.21 (Haze recapture cost unmeasured on 31) | Removed in 2.7.21 (contrast envelope unverifiable) |
| Dialog blur-behind | When FULL + supported | When FULL + supported |

## Deliberately not covered

- Live backdrop blur on any API: removed in 2.7.21. It can return only
  with a verified envelope — an owned GPU buffer, one readback per
  backdrop generation, contrast measured on the exact rendered output.
- True AGSL refraction below API 33: impossible — a platform hard
  limit. No library implements it there. CPU/Skia refraction routes
  exist but cost a capture + readback per update, the same cost flagged
  as too heavy for the TCL.
- Haze / BlurView / Cloudy / Kyant live backdrop: not wired. Haze 2.1
  recaptures on API 31 snapshot changes; the app has no Haze source or
  blur consumer.
- Compose layer blur / explicit backdrop replay: not wired for Home.
- Native same-window backdrop effect
  (`RenderNode.setBackdropRenderEffect`): needs full SDK 37.2; the app
  builds against SDK 37.
- PixelCopy / screenshot live verification in production: not wired;
  capture stays in instrumentation.
- GLES / Vulkan / Flutter / WebView blur engines: not used; the CPU
  cached-image workload is covered in Kotlin.
- Per-device quality selection is partial: the probe measures (120
  frames ≤ 8 ms, 24 blur samples ≤ 4 ms) and tiers exist, but there is
  no automatic GPU-heap-headroom tier choice, and no public TV launcher
  was found doing one.

## What the research concluded

Per-device glass research (2026-11-29, 81 sources) verdict: NOT all
possibilities are covered. Apple (iOS 26 `UIGlassEffect`, macOS Tahoe
`NSGlassEffectView`) lenses in the OS compositor with no published
per-model tier table and no numerical contrast guarantee; tvOS 26 Liquid
Glass needs Apple TV 4K 2nd generation or later. Matrix's covered set —
shared CPU frost with backdrop-relative sampling, opaque/tinted fallback,
rim, glyph shadows, contrast roles, dialog blur-behind — is the portable
subset. Per-cell extrema contrast is partial (device output unmeasured);
RenderEffect / offscreen GPU is partial (probe only, no rendered Home
texture measured).

## Decisions still open (undecided)

- Glass on poster cards vs control layer only.
- Settings/menus: full glass vs solid.
- Motion intensity; light-wallpaper scrim behaviour.
- Whether tint follows the wallpaper or the focused artwork.
- Persistent Reduce Motion / Transparency settings.
- Settings focus treatment: coloured rim vs border.
