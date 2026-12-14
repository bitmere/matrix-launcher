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
