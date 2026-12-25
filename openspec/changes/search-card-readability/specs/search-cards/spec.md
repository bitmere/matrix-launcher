## ADDED Requirements

### Requirement: Search posters stay readable under the discovery summary

On a 960×540 TV viewport, an AI Discovery result title SHALL stay wide enough to read. The discovery summary SHALL use only the height of its text while collapsed. Poster width SHALL follow the Card size and the measured column slot. A short result area SHALL keep that poster size and scroll, and SHALL NOT shrink the artwork to the leftover height.

#### Scenario: Summary above the result row
- **Given** an AI Discovery result row under a one-line discovery summary
- **When** the first result title is measured
- **Then** the title is at least 80 dp wide and the summary heading stays in the upper part of the screen
