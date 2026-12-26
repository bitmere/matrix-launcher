# Tasks

- [x] Capture current TCL Home frame and scheduling behavior.
- [x] Limit unnecessary focus, lazy layout, and edge draw work.
- [x] Compare the baseline and candidate Previews with the same 15 channels on the TCL. Verify the last channel stays visible and an explicit Home request restores the first Favorite.
- [ ] Confirm frame timing and wallpaper glass in a matched optimized build on the TCL. The Preview comparison reduced median janky frames from 19.75% to 18.07% with unchanged 250 ms median p95 frame time. Both Previews used the solid backdrop for this test.
