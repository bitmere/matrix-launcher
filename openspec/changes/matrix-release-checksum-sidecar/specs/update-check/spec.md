## ADDED Requirements

### Requirement: API digest first

The updater SHALL read the APK asset's API `digest` field. A present value
SHALL be a string matching `^sha256:[0-9a-f]{64}$` exactly; malformed values
SHALL cause a manifest error. The hex portion SHALL populate `sha256`.
An absent field SHALL leave `sha256` empty for sidecar fallback.

#### Scenario: Digest and contradictory notes text

- **Given** a valid API digest and a different hash in the notes
- **When** the updater checks the release
- **Then** it uses the API digest without fetching a checksum and retains the notes text for display.

#### Scenario: Malformed digest

- **Given** a present digest with uppercase hex, wrong length, missing prefix, trailing junk, or a non-string value
- **When** the manifest is parsed
- **Then** parsing fails even if a valid sidecar is available.

### Requirement: Strict optional sidecar fallback

The sidecar SHALL remain optional in the manifest. When present it SHALL
have the exact name, uploaded state, exact checksum size and allowlisted URL.
Without a digest, download SHALL fetch and strictly validate the sidecar.

#### Scenario: Digest absent and sidecar present

- **When** the manifest has no APK digest but a valid sidecar asset
- **Then** parsing leaves the hash empty and sets the checksum URL; download resolves the sidecar hash.

#### Scenario: Invalid optional sidecar

- **When** a sidecar has the wrong size, including alongside a valid digest
- **Then** manifest asset validation fails.

### Requirement: Notes body ignored for checksum resolution

Notes SHALL never supply or invalidate a checksum. The updater SHALL remove
the terminal version-code trailer for display while retaining hash text.

#### Scenario: Hash text anywhere in notes

- **Given** duplicated, mid-notes, uppercase or trailing-space hash lines
- **When** the manifest is parsed
- **Then** those lines are inert display text and cause no checksum parsing error.

### Requirement: No unverifiable update

A release with neither digest nor sidecar SHALL parse with empty hash and
checksum URL, but the download step SHALL refuse it. APK package, version,
non-debuggable and signer verification SHALL remain unchanged.

#### Scenario: Neither hash source available

- **When** download is requested for a release without either source
- **Then** it fails before downloading an unverifiable APK.
