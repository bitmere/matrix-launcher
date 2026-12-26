# Tasks — home-frost-backup-fix

- [x] Read the TCL diagnosis report, glass/backup/updater code, and the
  tv-document-fallback OpenSpec pattern.
- [x] Implement the frost clip in the shared glass modifier; audit all
  `drawFrost` callers (header, backdrop panel, Now Playing) and tier logic.
- [x] Add the frost rendering regression test (pixels outside the surface
  unchanged; STATIC populated/empty, FULL→STATIC fallback, CHEAP, missing
  wallpaper) as far as JVM tests allow; state on-device limits honestly.
- [x] Diagnose the local-backup findability failure from code; fix so a
  backup saved on the TV is findable and survives downgrade/reinstall, or
  warn clearly where it cannot; record whether the user's saved copy is
  recoverable.
- [x] Re-audit glass callers/tier logic, backup save/restore incl. theme
  import, and the updater settle path; fix real defects; remove unnecessary
  defective/dead code found, recording each removal and why.
- [x] Run focused tests, then the full JVM suite (0 failures), lint
  (0 errors), assembleDebug, tools/audit_structure.py, Impeccable review /
  detector on touched UI files, git diff --check.
- [ ] Publish the branch with push-bitmere-matrix-branch.py (commit-message
  file; verify via the compare API). No PR, merge, tag, or release.
- [ ] User / real-TV verification (separate round): header no longer covers
  Home rows on TCL API 31 cold start, STATIC and FULL→STATIC fallback;
  backup saved, found, restored after reinstall; Settings dialog and return
  to Home.

## Verification
- Frost regression test: MatrixGlassRenderingTest (3 tests) PASS — JVM
  raster canvas through the production `drawGlassBackground` clip; pixels
  outside the frost surface unchanged in STATIC populated/empty,
  FULL→STATIC fallback, CHEAP, missing wallpaper. Not on-device coverage.
- Full suite: 370 tests, 0 failures, 0 errors, 0 skipped (app + core).
- Lint: 0 errors, 3 warnings. assembleDebug: success
  (app-debug.apk, 12,179,207 B).
- tools/audit_structure.py: passed (17 manifest components; core
  Android-free). git diff --check: clean.
- Impeccable detector: 4 touched UI files scanned, no regex findings;
  parsed element/contrast rules do not run on Kotlin, so this is not
  rendered validation.
- On-device coverage: NONE in this change — no TV is reachable from this VM.
  Do not claim on-device verification.
- Codex note: the gpt-6.2-sol run (high effort) made the edits but died
  with exit 101 (stdout/stderr pipe failure in the CLI) before printing its
  summary. The coordinator reviewed the full diff and fixed two breaks
  Codex left: restored the removed `PendingUpdateSession.settle()` (still
  called by UpdateSettleTest) and corrected a wrong
  `java.awt.geometry.Rectangle2D` import (`java.awt.geom`) in the new test.
  No Codex summary survived; the backup diagnosis below is the
  coordinator's reading of the shipped code.

## Backup diagnosis (from code)
- What made it unfindable: "Save on this TV" wrote into app-specific
  external storage (`getExternalFilesDir()/backups`), a path no TV file UI
  can browse to, and the settings page only showed the raw absolute path
  as a status line. Android deletes app-specific external storage on
  uninstall, so the backup would also be wiped by the very
  downgrade/reinstall it was meant to survive — and the only way out was
  SAF export, which needs the document picker this TV lacks.
- Fix: new "Copy latest backup to Downloads" action (MediaStore Downloads,
  API 29+, IS_PENDING write-then-publish, secrets re-filtered, no picker
  needed) so a copy survives uninstall; the local list is now
  newest-first across both roots and reports when a root is unreadable
  instead of silently showing nothing; save failures now show a reason.
- The user's already-saved copy: UNRECOVERABLE if he uninstalled Matrix
  to roll back — that uninstall deletes the app-specific backup directory.
  If he did not uninstall, the copy should still be listed by "Restore
  from this TV" (and can now be copied to Downloads first).

## Cleanup recorded by the audit
- `MatrixBackdrop.drawWallpaper`: removed the redundant `if (panelLocal)
  return` guard (callers already return via the panel path).
- `UpdateInstallResultReceiver`: install-result handling moved off the
  broadcast main thread (goAsync + IO, publish on Main); session is now
  saved at session open instead of commit so a crash between create and
  commit cannot strand an unsaved session; a failed session install no
  longer silently falls back to the system installer when a previous
  session is still unsettled.
- `PendingUpdateSession`: save/clear made synchronized with checked
  commit; `abandon` takes an explicit id. (`settle()` restored — still
  tested and part of the settle contract.)
- `MatrixTheme.import` now returns the parsed `ThemeState` so theme
  import applies the imported state directly instead of reloading from
  disk; theme page shares one `applyLoaded` path for edit/import/apply.
- `MatrixBackupFiles.save` now rejects a symlinked backup root and
  `read` uses a no-follow path check; oversize is now a typed
  `BackupSizeException` (IOException) with a distinct settings message.
