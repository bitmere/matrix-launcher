# Proposal — home-frost-backup-fix

## Why
Two user-reported defects on the TCL Android 12 TV (Matrix 2.7.18):

1. **Home content invisible under the floating header.** The header's STATIC
   frost bitmap is drawn unclipped across the full window, painting over the
   Home rows underneath. Diagnosis:
   `matrix-tcl-home-diagnosis-2026-11-29.md` (branch checkout, untracked).
   Root cause: `MatrixHomeSurface.kt` calls
   `.matrixGlassSurface(Role.Header, frost = !liveBlur)` with no clip, while
   `MatrixGlassSource.drawFrost` documents "Caller clips its surface" and
   draws the opaque blurred bitmap at alpha 255 into the full-window rect.
   Now Playing clips first; the header does not. STATIC is the normal startup
   tier, so this fires on an ordinary cold start on API 31.
2. **A backup saved with "Save on this TV" cannot be found.** The file lands
   in app-specific external storage
   (`getExternalFilesDir()/backups`), which no TV file UI can browse to, and
   which Android deletes on uninstall — so the very downgrade/reinstall flow
   the user does to roll back wipes the backup meant to survive it. The only
   way out today is SAF export, which needs the document picker this TV
   lacks. The fix must make a saved backup findable AND survivable, or say
   plainly in the UI when it cannot survive.

## Scope
- Bound the frost draw with an explicit local clip in the shared glass
  modifier, keeping full-window sampling coordinates; audit every other
  `drawFrost` caller (backdrop panel, Now Playing) and the tier logic.
- Add a rendering regression test: a frost surface above contrasting content
  leaves pixels outside the surface unchanged; cover STATIC populated/empty,
  FULL→STATIC fallback, CHEAP, and missing wallpaper as far as JVM tests allow.
- Diagnose the local-backup path from code (save location, settings display,
  restore list, silent-failure modes, 32-file cap, temp-write/rename), then
  fix findability and durability: a durable location or an explicit
  picker-free "copy elsewhere" path, plus a clear warning where survival
  cannot be guaranteed. Do not pretend an already-wiped copy is recoverable.
- Re-audit the implicated areas (glass callers/tier logic, backup
  save/restore incl. theme import through the same SAF boundary, updater
  settle path) and fix real defects found; remove unnecessary defective/dead
  code found in that audit, recording what was removed and why.
- Keep every feature working, keep the footprint small on low-memory TVs,
  keep `core` Android-free, keep I/O off the main thread and out of
  composition.

## Non-goals
No whole-repo audit; no changes to core, preference keys, backup schema,
version bump, release, PR, merge, or tag (branch only). No test-count or
gate statistics in any public release notes.
No on-device verification in this change — that needs the user / a real TV.
