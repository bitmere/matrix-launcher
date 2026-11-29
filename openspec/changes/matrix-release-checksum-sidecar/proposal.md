# Release checksum sidecar and API digest

Move the expected APK hash out of notes prose into the GitHub API asset
`digest` and the downloadable `Matrix-Launcher.apk.sha256` sidecar.
Notes keep only the `Verify: sha256sum -c Matrix-Launcher.apk.sha256`
pointer before the version-code trailer. Test counts do not belong in
public release notes and the gate rejects them in reviewed changelog entries.

This supersedes the `release-notes-sha256` change's notes-hash arrangement.
Old releases with notes hashes keep working when their API digest or sidecar
is available: the updater ignores notes text entirely for checksum resolution.
A release without either source cannot be downloaded as a verified update.

A plain hash over HTTPS provides integrity only. APK signing, the existing
approved signer fingerprint check, and Android same-key enforcement remain
the authenticity layer. No additional signing or attestation system is added.
Package, version, non-debuggable and signer checks remain unchanged.

The workflow generates the sidecar using sha256sum. The gate verifies that
file against the APK before upload, compares stored assets before publication,
and checks both public downloads and the API digest anonymously. Recovery
accepts a matching sidecar or, for APK-only assets, a matching API digest;
release source, title, channel and exact notes validation remain required.

No version bump, dependency change, changelog edit, or live release mutation.
