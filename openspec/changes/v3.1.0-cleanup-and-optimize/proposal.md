# Matrix 3.1.0 — Whole-Project Cleanup, Reliability & Performance Optimization

## Summary
Addresses verified findings from a five-part codebase audit across reliability/safety, build/CI/APK footprint, TV rendering/focus performance, dead code/deduplication, and repository hygiene — shipping as stable minor release `3.1.0` (`versionCode=210`) for in-app TV updater delivery.

## Motivation
- Eliminate cancellation/concurrency bugs in the in-app updater, AOT manager, AI/Search clients, and Home service receivers.
- Reduce low-end Android TV frame stalls (e.g., TCL G08) during scrolling, card focus, and Settings opening without changing design tokens or visual identity.
- Add R8/release-lint CI parity and trim unused AndroidX locales and duplicate license files from the APK.
- Remove confirmed dead symbols, consolidate duplicated helpers, and fix stale/contradictory docs.

## Non-Goals
- No package/application ID, preference key, or legacy service bridge changes.
- No removal of `dev.mobile:dadb` or `com.google.zxing:core` (active features).
- No deletion of untracked `docs/glass-and-movie-backdrops.md` or local `artifacts/`.
- No speculative decomposition of large composables (`MatrixSearchScreen`, `MatrixHomeSurface`) in this release.
