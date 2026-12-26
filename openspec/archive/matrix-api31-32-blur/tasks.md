# Tasks — matrix-api31-32-blur

## Implementation
- [x] Read the investigation report (`api31-32-blur-investigation.md` §5) before touching code.
- [x] `MatrixGpuQualification.kt`: init gate `>= 33` → `>= 31`, comment rewritten with the fence-less basis and the API 31 provisional note.
- [x] `MatrixGpuQualification.kt`: `onStateChanged` guard `< 33` → `< 31`.
- [x] `MatrixGpuQualification.kt`: `@RequiresApi(33)` → `@RequiresApi(31)` on `tryProbe()` / `measureBlur()`.
- [x] `MatrixGpuQualification.kt`: `measureBlur()` branches — fence path on 33+, planes touch (`output.planes[0].buffer`, capacity checked) on 31/32.
- [x] `MatrixGpuQualification.kt`: 31/32 probe runs on a dedicated daemon single thread (`MatrixGpuProbe31`, closed in `finally`); 33+ keeps `Dispatchers.Default`. Outer `withTimeout(4_000)` and all error handling unchanged.
- [x] `MatrixGpuQualification.kt`: broadcast receiver registration branches — 3-arg `RECEIVER_NOT_EXPORTED` overload on 33+ only, 2-arg overload on 31/32 (`RECEIVER_NOT_EXPORTED` is API 33+; the flags overload itself exists since API 26). Caught by lint (`InlinedApi`) during the gates and fixed properly, not suppressed.
- [x] `MatrixCapabilitiesTest.kt`: new test `measuredGpuGetsFullOnApi31And32` — `decide(31, measuredGpu=true)` and `decide(32, measuredGpu=true)` both return FULL.
- [x] No changes to `MatrixCapabilities.kt`, `ComposeHomeActivity.kt`, or `MatrixHomeSurface.kt` — they already handle API 31 correctly.
- [x] No new permissions, no new dependencies.

## Gates (coordinator)
- [x] Full test suite: 361 tests (330 app + 30 core + 1 new), 0 failures, 0 skipped.
- [x] `:app:lintDebug` 0 errors (1 pre-existing warning: Gradle 9.9.3 available; 5 pre-existing hints).
- [x] `assembleDebug` success (APK 12,158,091 B).
- [x] `tools/audit_structure.py` passed (120 app classes, 17 manifest components, core Android-free).
- [x] `git diff --check` clean; no DebForge mention (grep-verified).
- [x] Impeccable detector on the touched main file: 0 findings (non-UI change; regex-only scan).
- [x] Lint caught a real bug during the gates (see below) — fixed properly, gates re-run green.
- [x] Branch published (`matrix-api31-32-blur` @ `76c5d40d`); verified via the compare API (ahead 1, behind 0, exactly the 5 intended files). The push script's step-7 tree-count check failed spuriously (439 != 440, the known unreliable check) AFTER the ref was created; the compare API is authoritative.

## Gate catch — fixed properly, not suppressed

Lint (`InlinedApi`) flagged `Context.RECEIVER_NOT_EXPORTED` in `MatrixGpuQualification.kt`: this flag is API 33+. The 3-arg overload itself exists since API 26, so the earlier claim of `NoSuchMethodError` on 31/32 was incorrect. Branching the registration keeps the API 33 flag off 31/32 and uses the legacy registration for protected system broadcasts.

## Working-tree review follow-up
- [x] Request `USAGE_CPU_READ_OFTEN` on API 31/32: `getPlanes()` uses a CPU read lock, which GPU-only allocations need not support. API 33+ usage remains unchanged.
- [x] Correct the receiver API explanation and document native-wait cleanup limits: coroutine cancellation cannot interrupt the plane lock; `finally` runs only after it returns. A permanently wedged driver can retain the daemon thread, buffers, and owner until process exit. The 4-second timeout is cooperative, not a hard native deadline.
- [ ] Coordinator re-runs gates after these review edits; the gate results above predate them. No Gradle run during this review.

## Open after the branch lands (not part of this change)
- [ ] Real-device validation of the fence-less probe on Android 12 and 12L (no TV/device in this VM).
- [ ] Real-device measurement of the API 31 Haze recapture cost; if it janks, gate the init change to `>= 32` only.
- [ ] PR / merge / release — separate approvals.
