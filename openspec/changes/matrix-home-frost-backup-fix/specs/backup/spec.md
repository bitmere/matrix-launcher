# Local backup findability and durability

## ADDED Requirements

### Requirement: A saved local backup is findable on the TV
Saving with "Save on this TV" SHALL leave the user able to find the backup
again from inside Matrix: the settings page SHALL show the real saved path
and the restore list SHALL show the saved file without needing any
in-memory receipt, file manager, or document picker. Save failures SHALL be
reported with a reason, never silently.

#### Scenario: Save then restore in a later session
- GIVEN a backup saved on the TV
- WHEN the launcher restarts and "Restore from this TV" is chosen
- THEN the saved file is listed and restores correctly.

### Requirement: A backup survives downgrade / reinstall
A backup saved on the TV SHALL survive the flows a user actually does:
downgrade or reinstall of Matrix. Where the storage location cannot
survive uninstall, Matrix SHALL offer a picker-free way to get a copy out
of app-owned storage (or a durable location), and SHALL warn clearly in
the UI before the user uninstalls that app-owned copies are removed with
the app. A backup already wiped by an uninstall SHALL be reported as
unrecoverable, not implied to be restorable.

#### Scenario: Rollback after saving
- GIVEN a backup saved on the TV
- WHEN Matrix is uninstalled and reinstalled (or downgraded)
- THEN the backup is still restorable, or the user was warned beforehand
  and given a way to copy it elsewhere first.

### Requirement: Backup audit scope preserved
Backup save/restore SHALL keep the existing versioned JSON codec, 512 KiB
bound, secret filtering, unique filename, synced temp-write + rename,
bounded 32-file list, both backup roots, and symlink/path validation.
Theme import through the same SAF boundary SHALL keep its existing
unavailable-picker reporting.
