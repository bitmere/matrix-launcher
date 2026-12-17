# Tasks

- [x] Verify live TV failure state (`enabled_accessibility_services` selected, `accessibility_enabled=0`, `TclAppBootManagerImpl` `OP_AUTO_START` denial) and verify Android 14 rebind behavior.
- [x] Add `openspec/changes/home-control-recovery` proposal, tasks, and spec.
- [x] Extend `HomeRecovery` with `Status`, `withoutService`, cooldown-gated unbound-service cycling via `ServiceRepair.replaceList`, and `STR_RESUME_COMPLETED` / interactive `ACTION_SCREEN_ON` triggers.
- [x] Update `MatrixHomeControlScreen` to refresh on resume off the main thread, display exact selected-but-unbound diagnostics, offer `Repair Home control` when permitted, and clarify Startup recovery / Auto-start requirements.
- [x] Surface one non-blocking notice on `ComposeHomeActivity` startup when Home control is selected in Accessibility yet stopped/blocked, and log `homeStatus=` in `--matrix-ui`.
- [x] Add JVM unit tests for status classification, service removal/selection, and rebind gating; run structural audits (`tools/audit_structure.py`, `test_*.py`) and release metadata validation (`3.0.4` / `208`); verify Gradle CI and signed release workflow on GitHub Actions.
