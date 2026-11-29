## ADDED Requirements

### Requirement: Generate and upload the checksum sidecar

The workflow SHALL generate `Matrix-Launcher.apk.sha256` with sha256sum after
APK verification, check it with sha256sum, retain it with the APK, and upload
both assets. Its bytes SHALL be the lowercase APK digest, two spaces, the APK
filename and one terminal LF.

#### Scenario: Verified artifact ready

- **When** the release workflow prepares assets
- **Then** sha256sum creates and verifies the sidecar for the exact optimized APK bytes.

### Requirement: Public notes carry only a verification pointer

Notes SHALL carry `Verify: sha256sum -c Matrix-Launcher.apk.sha256` as its own
paragraph before the terminal version-code line. The gate SHALL reject a
reserved `SHA-256:` line and any line starting with `Tests:` after whitespace
and a leading dash or asterisk bullet are stripped from the changelog entry.

#### Scenario: Reviewed notes prepared

- **When** metadata is prepared from valid reviewed notes
- **Then** the pointer and version trailer are appended without a hash line or test counts.

#### Scenario: Reserved content in changelog

- **Given** a hash marker or a test-count line, including a bulleted test-count line
- **When** metadata is prepared
- **Then** the gate fails closed before publication.

### Requirement: Gate verifies immutable checksum assets

Publication SHALL require a pre-existing workflow sidecar matching the computed
APK digest and SHALL NOT silently generate it. Both stored assets SHALL match
local bytes before publication. Release bodies SHALL match prepared notes.
Recovery SHALL compare an existing sidecar with the recovered APK digest, or
require a matching APK API digest if no sidecar exists. Drafts with assets but
no APK and published releases without an APK SHALL refuse rebuilds.

#### Scenario: Missing or mismatched workflow sidecar

- **When** publication begins without the exact required sidecar
- **Then** it fails before upload.

#### Scenario: Existing sidecar differs

- **When** publication or recovery encounters differing sidecar bytes
- **Then** it fails without replacing assets.

#### Scenario: APK-only recovery

- **Given** an existing release satisfying source and notes validation with only an APK
- **When** its API digest matches the downloaded bytes
- **Then** recovery reuses it; a missing or mismatched digest fails closed.

### Requirement: Anonymous verification checks both public assets

Anonymous verification SHALL require exactly the APK and sidecar, the Verify
pointer, no hash line in notes, and a matching APK API digest. Both public
downloads SHALL match local bytes, and the APK SHA-256 SHALL be checked.

#### Scenario: Complete public release

- **When** the assets, pointer, API digest and downloaded bytes all match
- **Then** anonymous verification passes.

#### Scenario: Incomplete or altered public release

- **Given** an APK-only release, a missing pointer, a notes hash line, a wrong API digest, or mismatched sidecar bytes
- **When** anonymous verification runs
- **Then** it fails closed.
