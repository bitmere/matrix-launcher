## ADDED Requirements

### Requirement: Search result titles stay fully visible

On a 960×540 TV viewport, a search result title SHALL be fully inside the visible card area. A type badge SHALL NOT render when the poster is too narrow to show the full label.

#### Scenario: Compact AI results
- **Given** Card size Compact and a 540 dp tall search page with the discovery summary
- **When** the first result title is measured
- **Then** the title and the one-line description match their unclipped bounds and stay within the viewport

### Requirement: Home does not focus Edit favorites during the first load

While Home is loading and the favorites list is still empty, Edit favorites SHALL stay hidden and focus SHALL stay off that control. When favorites arrive, focus SHALL move to the first favorite.

### Requirement: Down from a Home card moves to the next row

Cards in one Home row SHALL share the same caption height, including See all. Pressing Down SHALL move focus to the next row.

#### Scenario: See all is beside a poster with metadata
- **Given** a Home row whose poster has metadata and a summary, followed by See all
- **When** See all is focused and Down is pressed
- **Then** See all has the same bottom edge as the poster beside it, and focus moves to the next row
