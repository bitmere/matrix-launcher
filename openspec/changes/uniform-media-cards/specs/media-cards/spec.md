## ADDED Requirements

### Requirement: Card size applies to every media grid

Search, AI Discovery, combined source search, and list pages SHALL use the Card size column count and the shared portrait width. A portrait card SHALL be the same width as its poster. Wallpaper galleries MAY keep a separate landscape layout.

#### Scenario: Same Card size on Search and a list
- **Given** Card size is Compact, five columns
- **When** the same window shows Search results and a list page
- **Then** both grids use five columns and the shared five-column poster width

### Requirement: Card text stays short and aligned

A media card SHALL show a title of at most two lines, metadata of at most one line, and a description of at most one line. Longer text SHALL end with an ellipsis. When any card in the grid has metadata or a description, the other cards SHALL reserve that line so the row stays aligned.

#### Scenario: Long overview
- **Given** a catalog card whose overview is longer than one line
- **When** the card is shown in the grid
- **Then** the overview is one line ending in an ellipsis, and the full text remains available on the details page

### Requirement: AI summary stays on the results page

The AI discovery summary SHALL appear under the result count. It SHALL show at most two lines until the focused summary is activated, then expand in place. The results heading SHALL NOT use a separate Read summary button.

#### Scenario: Long summary
- **Given** an AI summary longer than two lines
- **When** the results page opens
- **Then** two lines of the summary are visible, and OK on the focused summary expands it

### Requirement: All merges enabled title catalogs

When more than one of Catalog, SIMKL, and TMDB is ready, Search SHALL offer All. All SHALL search those ready catalogs and show one merged grid. The same title, year, and kind SHALL become one card, keeping a poster, rating, and overview when any source has them. AI Discovery SHALL remain a separate source.

#### Scenario: Duplicate title
- **Given** Catalog and TMDB both return the same 2024 movie
- **When** All search finishes
- **Then** the grid shows one card with a poster and the available rating or overview
