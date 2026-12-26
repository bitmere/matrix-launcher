# Requirements

## Home control recovery

- `HomeRecovery` SHALL classify Home control into `ACTIVE` (service connected), `MASTER_DISABLED` (service selected in `enabled_accessibility_services` while `accessibility_enabled == 0`), `SELECTED_UNBOUND` (service selected and `accessibility_enabled != 0` while unbound), and `OFF` (service not selected).
- `HomeRecovery` SHALL NOT re-add `HomeKeyService` when it is absent from `enabled_accessibility_services`; explicit user opt-out SHALL remain authoritative.
- When Startup recovery is opted in and `WRITE_SECURE_SETTINGS` is granted, `HomeRecovery` SHALL restore `accessibility_enabled = 1` if cleared while `HomeKeyService` remains selected, and SHALL cycle `HomeKeyService` in `enabled_accessibility_services` using compare-and-set replacement when the service remains selected yet unbound, subject to interactive screen, unlocked user, and cooldown guards.
- `HomeRecovery` SHALL handle `tcl.sys.intent.action.STR_RESUME_COMPLETED` and interactive `ACTION_SCREEN_ON` in addition to boot and package-replace events when Startup recovery is opted in.

## Home & remote diagnostics

- `MatrixHomeControlScreen` SHALL refresh Home control status on `ON_RESUME` and perform settings/permission reads off the main thread.
- When Home control is `MASTER_DISABLED` or `SELECTED_UNBOUND`, Settings SHALL clearly report that Matrix is already selected in Accessibility but paused or blocked by the TV, and SHALL offer `Repair Home control` when `WRITE_SECURE_SETTINGS` is granted.
- `ComposeHomeActivity` SHALL emit at most one non-blocking notice per broken state when Home control is selected in Accessibility yet fails to bind, and SHALL include `homeStatus=` in `--matrix-ui`.
