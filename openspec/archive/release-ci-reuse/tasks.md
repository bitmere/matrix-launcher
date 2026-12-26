# Tasks — Reuse Verified CI Validation in Release Workflow

- [x] Add `check-ci` subcommand to `tools/release_gate.py` verifying exact `SOURCE_SHA`, `status=completed`, `conclusion=success`, and passing `build` + `quality-gate` jobs
- [x] Grant `actions: read` to `validate` job only and gate redundant setup/tests/lint/debug build behind `steps.ci.outputs.ci_passed != 'true'`
- [x] Record reused CI run ID/URL (or fallback reason) in `$GITHUB_STEP_SUMMARY`
- [x] Add offline unit tests in `tools/test_release_gate.py`
