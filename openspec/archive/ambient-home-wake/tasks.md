# Tasks

- [x] Reproduce Ambient Mode (`Backdrop` / `DreamActivity`) blocking `openHome()` on TCL Android 14 TV and verify `ACTION_DREAMING_STARTED` / `ACTION_DREAMING_STOPPED` broadcasts.
- [x] Add `openspec/changes/ambient-home-wake` proposal, tasks, and spec.
- [x] Track `dreaming` in `HomeKeyService` and call `performGlobalAction(GLOBAL_ACTION_HOME)` + `openHome()` when Home is pressed during Ambient Mode.
- [x] Add unit tests in `HomeKeyServiceTest` and run `tools/audit_structure.py` and Python tool tests.
- [x] Show the planned diff for user review before building/releasing.
- [x] Bump `version.properties` to `3.0.5` (`209`), add `CHANGELOG.md` entry, and run CI + release workflow.
