# Tasks

## Readback

- [x] Share zero-duration fence polling across toolbar readback and the API 33+ GPU qualifier, with separate empty-fence handling.
- [x] Reject late toolbar output and keep the slot through native teardown. Cover deadlines, cancellation, and late results in focused JVM tests.

## Home photo fixes

- [x] Feather the clock, Favorites and channel headings, Home status, and poster captions through the shared text treatment.
- [x] Limit each poster backing to its caption band. Check the exact composite against the text contrast target using verified or worst-case bounds.
- [x] Allow the CPU toolbar lens on API 31–32 with held frost and preserve the API 33+ qualification and solid fallback policies.
- [x] Strengthen the Favorites dock tint and retain its rounded cached frost.
- [x] Fit the Favorites heading and dock and budget the first channel heading and poster captions in compact layouts.
- [x] Keep toolbar labels visible in their existing slots in every focus state.
- [x] Improve playback track visibility and keep watched progress semantics.

## Codebase sweep

- [x] Review backdrop and caption paint, material tiers, headers and viewport constraints, conditional labels, progress UI, and graphics wait APIs across the app and core.
- [x] Bound the AI Discovery summary, check its text colors against the painted fill, and make overflow readable with the D-pad.
- [x] In compact summary mode, use a compact Read action and cap the heading at two thirds of the remaining results height so the grid keeps at least a third; cap the dialog height at 720 dp and restore focus to the Read action on close.
- [x] Apply the shared contrast-safe media-type badge to secondary media grids.
- [x] Record the deliberate treatments retained by the sweep.

## Verification

- [x] Run focused fence, glass policy, glass rendering, and surface policy tests for the Home changes.
- [x] Run focused JVM checks for the sweep fixes and run the Impeccable detector.
- [x] Complete coordinator review and full build gates.
- [ ] Verify D-pad behavior and rendered contrast on TCL and on a qualified device running Android 13 or newer, including a long AI summary and secondary media badges.
