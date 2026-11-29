# Tasks

- [x] Preserve light/dark extrema per wallpaper-map cell and solve text against the luminance interval with conservative dim/feather bounds.
- [x] Give every Home text section one stable foreground chosen against an unknown backdrop; fall back to it while scrolling, before layout, and for unsampled crops; route the empty status row through the same policy.
- [x] Resolve imported theme roles against the actual opaque Home base; normalize or migrate alpha-bearing values with a visible fallback; keep rejecting an explicitly imported opaque colour that cannot read.
- [x] Resolve badge foreground/fill and toolbar chrome against the same opaque bases.
- [x] Gate wallpaper work behind READY / PRESSURE / STOPPED / FAILED; park work and demote to CHEAP on foreground trim, cancel the in-flight job, recover at stop/resume, keep OOM sticky.
- [x] Bound the decode request before Coil allocates; retain previous frost only while a visible consumer fades it.
- [x] Add JVM coverage: narrow bright-stripe fixture, weakest-dim/feather checks, first-frame and scroll fallback checks, transparent-white / light-background / intermediate-grey / translucent-panel theme cases, badge and chrome alpha cases, trim / stop-resume / OOM / epoch tests.
- [ ] Run the coordinator's full JVM suite, lint, assembleDebug, audit_structure.py, and Impeccable checks after diff review.
- [ ] Re-audit the branch before opening a PR.
- [ ] Verify on the TCL: text contrast over a striped wallpaper, a transparent-white theme import, and repeated memory trims without wallpaper churn.
