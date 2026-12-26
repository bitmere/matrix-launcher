## ADDED Requirements

### Requirement: Explanation posters keep the shared portrait size

AI Discovery results whose summary starts with `Why:` SHALL show three or four columns. Each portrait poster SHALL be at least as wide as `preferredPortraitWidth` for the columns actually shown, unless the column slot is narrower. The poster SHALL NOT shrink below that width just because the results grid is short.

#### Scenario: Short TV search grid
- **Given** a 960 dp window, four explanation columns, and a results grid about 280 dp tall
- **When** AI Discovery posters are measured
- **Then** each poster is the shared four-column portrait width, not the smaller height-only limit

### Requirement: Poster and caption share one width

A portrait result card SHALL be the same width as its poster. The title, metadata, and reason SHALL wrap inside that width.

#### Scenario: Explanation card
- **Given** an AI Discovery card with a `Why:` summary
- **When** the grid lays out the card
- **Then** the card width equals the poster width, and the card is centered in its column

### Requirement: Taller grids may grow posters up to the size ceiling

When the grid height leaves room above the shared portrait width, a portrait poster MAY grow, and SHALL NOT exceed the portrait ceiling for those columns or the column slot.

#### Scenario: Tall results grid
- **Given** a four-column grid tall enough for a wider poster
- **When** the poster width is chosen
- **Then** the poster is wider than the shared four-column width and no wider than the 144 dp ceiling at a 960 dp window
