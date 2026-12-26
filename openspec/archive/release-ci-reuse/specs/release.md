# Spec — Release CI Reuse

## Requirements
- `validate` checks GitHub Actions `ci.yml` workflow runs for exact `head_sha == SOURCE_SHA`.
- Only when the latest matching run has `status == completed`, `conclusion == success`, and both `build` and `quality-gate` jobs completed with `success` may `validate` skip setup and keyless tests/lint/debug build.
- If the latest run is currently active (`queued`, `in_progress`, `waiting`, `pending`, `requested`), poll briefly instead of starting a duplicate build.
- If the latest run completed with a hard failure (`failure`, `timed_out`, `action_required`, `startup_failure`), abort release validation immediately.
- If no matching run exists, the run was cancelled, waiting timed out, or the API is unavailable, fall back to running full keyless validation.
- Write the reused CI run ID/URL (or fallback notice) to `$GITHUB_STEP_SUMMARY` for full auditability.
