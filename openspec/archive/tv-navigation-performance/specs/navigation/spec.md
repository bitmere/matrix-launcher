## ADDED Requirements

### Requirement: TV navigation
Matrix SHALL preserve focus behavior while deferring nonessential work.

#### Scenario: Open a menu from Home
- **WHEN** a menu covers Cinematic Home
- **THEN** pause new artwork requests and keep the current frame until Home resumes or cinematic mode stops

#### Scenario: Browse options
- **WHEN** focus moves between ordinary menu rows
- **THEN** keep row size stable and move one shared marker in its own layer on TVs with full animation support

#### Scenario: Browse channels
- **WHEN** vertical movement settles for 240 ms on a capable TV
- **THEN** warm at most one poster from the next row without speculative network requests
