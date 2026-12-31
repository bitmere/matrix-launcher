## ADDED Requirements

### Requirement: Home row navigation

Home SHALL keep media captions aligned and preserve the latest focus move while preparing nearby rows within bounded cache windows.

#### Scenario: Move through mixed rows
- **Given** Home has portrait, landscape and See all cards
- **When** the viewer moves down and back up
- **Then** each settled move reaches the intended row and the glow follows the focused artwork
- **And** captions retain their reserved height at the current font scale

#### Scenario: A new press interrupts a return to Favorites
- **When** a new directional press replaces an unfinished focus move
- **Then** completion of the cancelled move cannot clear its replacement

#### Scenario: Reach either end of a row
- **Given** a focused first or last card, including a single-card channel
- **When** the viewer presses horizontally toward the outside of the row
- **Then** the card retains focus and vertical movement remains available

#### Scenario: Hold a vertical key
- **When** scrolling or a requested focus move is pending
- **Then** Home consumes repeats without queueing them
- **And** a new repeat after settling can cross the boundary between Favorites and the first channel

#### Scenario: Reverse focus between adjacent cards
- **When** focus changes before the previous transition finishes
- **Then** each card uses the same motion progress for its scale and border opacity
- **And** the departing glow fades on its own artwork while the incoming glow appears
- **And** reduced motion applies the final focus state immediately
