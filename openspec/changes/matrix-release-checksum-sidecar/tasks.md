# Tasks

- [x] Replace notes-hash parsing with strict API asset digest parsing; preserve optional sidecar validation and inert notes text.
- [x] Update checksum documentation without changing download or installer verification logic.
- [x] Rewrite updater parsing and check tests; rename download fixtures and digest tests while retaining failure coverage.
- [x] Restore gate sidecar assets and helpers, reject public test counts, add the Verify pointer, and remove notes-hash helpers.
- [x] Require workflow sidecar bytes before publication; verify recovery and anonymous digest/sidecar sources.
- [x] Generate and check the sidecar with sha256sum in the workflow and retain it with the exact APK.
- [x] Update the README and TV installation guide.
- [x] Add proposal and update-check/distribution requirements.
- [x] Run offline release-gate tests and the structure audit; leave Gradle gates to the coordinator.
- [ ] Phone: verify an in-app update installs end to end from a release with digest + sidecar
