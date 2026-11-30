# Design

## Held toolbar backdrop

The existing 18 dp frost worker supplies an opaque sRGB bitmap and the current wallpaper source key. The toolbar takes a crop in wallpaper coordinates, using the existing rounded shape. The lens samples toward the centre along the rounded-rectangle signed-distance normal. A quadratic rim weight drops to exactly zero beyond the edge band. CPU and AGSL use the same geometry, displacement and input bitmap. The lens samples the existing blurred raster and retains only the toolbar crop.

Cache one attempt per current frost publication, crop, density, corner and backend. A new publication invalidates the request even when it reuses a wallpaper key. Scrolling, focus and clock ticks do not invalidate the raster. Preparation runs off main and is cancellable between rows or while waiting for the GPU image. An obsolete result cannot replace the current toolbar backdrop. Wallpaper pressure and lifecycle parking continue to control admission.

API 31 and 32 read a bounded frost rectangle with a one-texel filtering halo and write one output row at a time. API 33 and newer draw one AGSL pass to a bounded offscreen RGBA target, wait only for a valid fence, and retain a software sRGB bitmap containing those exact pixels. Fence errors leave verified frost eligible. Both paths cap the retained output at 65,536 pixels. CPU input is capped at 65,536 pixels. The producer owns an output until publication and recycles it if it is abandoned before the handoff.

AGSL submission and fence readback share a 100 ms budget. Home waits at most 250 ms for the complete result and starts AGSL only while active. A process-wide slot prevents new AGSL attempts until the worker has released the prior job's resources. Cancellation cannot interrupt a blocked native renderer, plane mapping, or teardown call. Those calls can retain one job's resources and delay HWUI until the driver returns.

## Contrast and fallback

Collect the existing per-channel, filter-padded cell bounds from the same bitmap used by the painter. Apply the existing window-aligned dim and composite guard to the bounds, then use the shared chrome solver for the tint, rim and control colors. Draw a toolbar image only with its own verified tone. Use the measured frost pair during preparation and on failure. Use a solid pair for missing, invalid or stale bounds. Retain the existing solid chrome treatment while scrolling and the cached frost treatment when Home is inactive. The dock and Now Playing continue to sample unwarped frost.

## Admission

FULL admits the toolbar lens. The existing frame and synthetic blur probe supplies that evidence on API 31 and newer. STATIC allows frost, including on devices with missing or failed qualification. CHEAP uses solid chrome. Renderer failure falls back for the current request. Dialog blur and the focus glow keep their existing admission and API requirements.

This implements the held-image option from the per-device research. Android's offscreen renderer is necessary for API 33 AGSL because a bitmap-backed software Canvas rejects RuntimeShader. The rounded-distance technique was studied in the platform references and open-source implementations. The lens and caching code are written for Matrix.

- [Android offscreen rendering](https://developer.android.com/guide/topics/renderscript/migrate)
- [Android Canvas software feature checks](https://android.googlesource.com/platform/frameworks/base/+/master/graphics/java/android/graphics/BaseCanvas.java)
- [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)
- [CPU refraction precedent](https://github.com/BuildItCode/LiquidGlass)
- [Distance-field refraction walkthrough](https://www.pranav-agarwal.com/blog/liquid-glass-android/)
