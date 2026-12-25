# Readable What's new notes for 3.2.8

## Why

The What's new screen prints GitHub release notes as plain text. Changelog entries use `- **Title**: body`, so the TV shows the asterisks and hyphens instead of a readable list.

## What changes

- Render changelog bullets as a list, with the marked title in bold.
- Hide a trailing SHA-256 or version-code line if one reaches the screen.
- Bump release metadata to `3.2.8` (`versionCode` 219).

## Non-goals

- Do not change the published 3.2.7 release notes or the release gate format.
- Do not add a full Markdown renderer.
- Do not publish a signed release from this branch.
