# Tasks

- [x] Fix Android 12/14 GPU qualification, AGSL readback usage/dataspace, memory-pressure recovery, and duplicate `ComposeHomeActivity` cleanup.
- [x] Fix Home portrait poster sizing floor, inset caption feathering, active-palette ambient text bounds, and dark panel rim visibility.
- [x] Sweep secondary TV screens for cached orb/glow brushes, dialog blurs, scroll edges, D-pad scroll, and compiler/lint cleanliness.
- [x] Upgrade toolchain and Compose to `compose-bom:2026.11.01` (`1.13.0`) and adopt `DialogProperties` window blur, `computedStateOf`, `LineHeightStyle.Mode.PerLine`, `CacheWindow`, and `TextFieldState`.
- [x] Isolate Home focus recomposition scopes and halve API 31/32 card focus glow stroke overdraw.
- [x] Verify on TCL Android 12 TV (`192.168.29.219:5555`) via `com.matrix.launcher.preview` and bump `version.properties` (`2.7.24`, `versionCode=173`) + `CHANGELOG.md`.
