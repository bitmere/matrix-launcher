## ADDED Requirements

### Requirement: Search result identity
A result page SHALL include only the summary from its own lookup.

#### Scenario: Interleaved discovery requests
- **WHEN** two searches finish in a different order
- **THEN** each cached page retains its original cards and summary

### Requirement: Focus behavior
Home SHALL respect reduced motion while keeping remote focus visible.

#### Scenario: Reduced motion is active
- **WHEN** focus moves between cards
- **THEN** skip animated glass glints and retain the selected control highlight

#### Scenario: Quick Actions on mixed artwork
- **WHEN** the toolbar lens is ready
- **THEN** use the displayed lens for contrast, roll off highlights before measurement and keep the Favorites treatment independent

#### Scenario: Select a Quick Action
- **WHEN** the remote focuses Wi-Fi or another toolbar icon
- **THEN** show one transparent lens under the selected icon, magnify the prepared image when available, and move immediately when motion is reduced

#### Scenario: Restore a media grid
- **WHEN** the selected card is fully visible
- **THEN** retain the viewport and restore focus by stable ID, falling back to the first card if the previous item disappeared
