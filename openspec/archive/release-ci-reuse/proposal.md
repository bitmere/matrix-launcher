# Proposal — Reuse Verified CI Validation in Release Workflow

Avoid duplicating the ~3.5 minute keyless tests/lint/debug build in `.github/workflows/release.yml` when `ci.yml` already completed with `success` (both `build` and `quality-gate`) on the exact `SOURCE_SHA`. Fail closed on failed CI runs, wait for active CI runs on the same commit, and fall back to full keyless validation when no verified passing run exists.
