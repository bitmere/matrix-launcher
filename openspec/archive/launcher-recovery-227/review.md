# Recovery review

## Scope and evidence

Reviewed the production inventory, feature catalog, manifest/service compatibility, recent deletion history, Home dispatch/focus/scroll ownership, material capability gates, GPU qualification, cached toolbar lens, artwork borders, Commons fetch/retention and release workflows. This is a broad risk-oriented review, not a claim that every code path has been exercised.

The existing feature catalog remains the preservation checklist: Home/apps/channels, search and voice, AI discovery, SIMKL/list paging, title handoff, wallpaper import/rotation/credits, theme, clock, remote and Home helpers, updates, backup and recovery. No feature is intentionally removed. The only production file deleted by the latest commit was MatrixSettingsDiagnostics.kt: an explicitly temporary, disabled-by-default logger, not a user feature.

TCL baseline: API 31, STATIC material, CPU_WARP header, GPU qualification unmeasured. Accumulated gfxinfo: 17.87% jank; p50 17 ms, p90 57 ms, p95 105 ms, GPU p95 9 ms. These mixed-session figures do not isolate causality. Home key left row 1/card 3 selected. Header icon layout reported centered offsets. Ignored artifacts/recovery-audit contains device evidence.

## Findings addressed

1. Explicit Home reset was gated on foreground/lifecycle history. A retained Home effect could miss a request while inactive, and the channel anchor observer could oppose reset/reveal.
2. Material outer card border is already None. API 31's four overlapping broad strokes produce visible bands; rim and halo also owned duplicate animation clocks. FULL rotation was finite (12 seconds), not infinite.
3. API 33+ STATIC had no lens even though the cached CPU renderer used on API 31/32 is compatible. Keep GPU enhancement gated and offer cached refraction.
4. One wallpaper page could contain only existing/rejected images. Live Commons metadata returned HD eligible landscapes; do not weaken attribution/HD validation. Network work released the collection lock, but no separate refresh mutex prevented overlap. Fresh .part cleanup and selected-file eviction were additional risks.
5. Draw-phase inspection callback updates ordinary diagnostic fields, not Compose state: it is not by itself evidence of a recomposition loop. Shared dimensions use equality-aware state. No speculative rewrite of these paths.

## CleanYourTV comparison

Inspected upstream [GlassView.java](https://github.com/Gathin23/cleanyourtv/blob/main/launcher/app/src/main/java/com/gathin/tvhome/GlassView.java), blob 0fd2b6cd610ec4fa0aed81b9a51ad3c5ccfcb792, and [DockDecoration.java](https://github.com/Gathin23/cleanyourtv/blob/main/launcher/app/src/main/java/com/gathin/tvhome/DockDecoration.java), blob fe821b9dc8eeb2b536778ee8d4b76d0ccc7eda0d. Its reference highlight uses a cached hardware layer translated between tiles, restrained rim/fill, and narrow outward glow rings. Matrix retains its own Compose implementation, artwork fitting, contrast solving and capability tiers. No Java View, RecyclerView or upstream source was copied.

## Impeccable native review

Operate mode; Android TV/D-pad and the project's Apple-style material brief take precedence over phone navigation recommendations. Pinned skill restored at b49177d32788f2dc585c42831d845dacf1ebed2c. Native Assessment A performed inline; no browser assessment applies. Context loader initially failed to create its cache; PRODUCT.md and DESIGN.md read directly. Detector is additionally required by this repository's Kotlin text-engine configuration; an empty scan is not visual certification.

- Critique: recognizable Matrix hierarchy and readable labels; Home failure breaks user control; halo banding competes with artwork.
- Layout: preserve hero framing, row heading/card atomic bounds and shared leading edges. Remove competing channel scroll owner.
- Typeset: preserve Outfit/shared roles; no typography redesign.
- Simplify: shared focus state, shorter finite sweep, one channel reveal owner.
- Clarify: concurrent/cooldown wallpaper outcomes explicitly explain saved-image availability.
- Harden: empty Favorites, covered Home, old API material fallback, cancellation, duplicate refresh and selected wallpaper retention.
- Polish: smoother halo falloff; verify final pixels and D-pad on device before claiming completion.
- Audit: keep Android-free core, shared controls and stable manifest bridges; JVM/CI and runtime checks remain required.

Unverified breadth: authenticated SIMKL/AI/TMDB accounts, physical remote mappings and older/API 33+ devices need their own configured-device checks. The TCL had no connected SIMKL account. Do not equate source preservation with certification or claim all regressions are solved.

## Pre-build checks

Structure audit passed (17 manifest components, 129 app classes; core Android-free). All 56 Python tool tests passed after making a temporary signing-path test use pathlib for its Windows expectation; signing workflow code was not changed. The configured Kotlin detector returned no findings on Home, cards and shared button sources. `git diff --check` passed. Stable Compose BOM 2026.12.00 was confirmed against Google's Maven metadata.

Independent review identified Home focus placement and cancellation during wallpaper retention. The reset now checks focus placement. Retention runs under the selection lock even on cancellation. The build helper now selects the available debug JVM tests. The release workflow supports staging a signed draft for device verification before publication.
