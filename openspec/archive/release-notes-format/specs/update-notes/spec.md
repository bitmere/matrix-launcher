## ADDED Requirements

### Requirement: What's new renders changelog notes

The What's new screen SHALL show changelog entries as a readable list. A leading `- ` or `* ` SHALL become a bullet, and text wrapped in `**` SHALL appear in bold without the asterisks.

#### Scenario: 3.2.7 notes
- **Given** release notes that start with `- **Uniform media cards**:`
- **When** the What's new screen opens
- **Then** the line shows a bullet and the bold title `Uniform media cards`, and the screen does not show `**` or a leading hyphen
