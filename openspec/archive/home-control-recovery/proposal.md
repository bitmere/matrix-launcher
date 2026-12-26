# Home control recovery and diagnostics

Keep Matrix's Accessibility Home control running across STR standby/resume and firmware background-bind interruptions, and report accurate selected-but-unbound state in Settings.

## Background

On TCL Android 14 TVs (`G08_4K_GB`), firmware uses Suspend-to-RAM (`tcl.sys.intent.action.STR_RESUME_COMPLETED`) rather than a full reboot on standby wake, and enforces vendor `OP_AUTO_START` on `AccessibilityManagerService.bindService`. When `HomeKeyService` is killed or blocked from binding, Android can clear `accessibility_enabled=0` while leaving `HomeKeyService` listed in `enabled_accessibility_services`. Re-enabling `accessibility_enabled=1` alone does not rebind an already-selected but unbound service on Android 14 unless `enabled_accessibility_services` is cycled. Meanwhile, Settings -> Home & remote showed only "Not running" and told users to enable a service that already appeared enabled.

## Changes

- Extend `HomeRecovery` to diagnose `ACTIVE`, `MASTER_DISABLED`, `SELECTED_UNBOUND`, and `OFF` states, trigger on `STR_RESUME_COMPLETED` and interactive `ACTION_SCREEN_ON` (when Startup recovery is opted in), and cycle a still-selected unbound service with CAS `replaceList` (rate-limited, unlocked, and interactive only).
- Reuse `ServiceRepair.replaceList` without duplicating CAS logic or overwriting unrelated services or an explicit user opt-out.
- Refresh `MatrixHomeControlScreen` state on `ON_RESUME` off the main thread, show exact selected-but-unbound status/copy, add a one-tap `Repair Home control` action when permitted and needed, and surface one-time non-blocking Home-launch notice when Home control is selected yet stopped.
- Keep `com.matrix.launcher` application ID, legacy manifest service bridges, and existing preference keys unchanged.
