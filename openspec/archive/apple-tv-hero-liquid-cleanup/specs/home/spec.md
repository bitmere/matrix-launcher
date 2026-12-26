# Home Hero, Liquid Glass & Cards Specification

## Requirements

- Hero showcase spacing: Initial Home landing SHALL provide open hero spacing between the top header/toolbar and the Favorites dock so wallpapers display clearly without slicing the following channel row in half at the bottom edge.
- Atomic row-scoped scrolling: Focusing a Home channel row SHALL keep its heading and card tiles paired inside one `BringIntoView` scope and top-align the row cleanly in view without leaving the Favorites dock half-clipped above it.
- Non-blocking GPU qualification & translucent panels: `MatrixGpuQualification` SHALL qualify capable Android 12+ TVs using 60 Hz frame budgets and bounded probes without requiring screen-off hibernation; `MatrixPanel` SHALL preserve >= 4.5:1 text contrast while allowing native cross-window blur through when enabled.
- Interactive `"See all"` tiles & click recovery: `"See all"` destination cards SHALL render with action styling and disable reorder-on-hold; losing focus on clickable cards SHALL reset long-press state so clicks remain active after closing dialogs.
