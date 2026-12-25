# Search cards, summary glass, and Home start for 3.2.8

## Why

A TV photo of AI Discovery showed poster titles cut off at the bottom, Movie badges truncated to "Mo…", and a solid dark panel behind the discovery summary. Cold Home can also focus Edit favorites before the app list arrives, then jump when favorites load. On a Home row, Down from See all can focus the taller card beside it.

## What changes

- Measure the search grid with a Robolectric Compose UI test on a 960×540 TV viewport.
- Keep result titles and ratings fully visible. Hide a type badge that cannot fit.
- Draw the AI summary on panel glass, one line until expanded.
- While Home is still loading and favorites are empty, hide Edit favorites and keep focus on Inputs.
- Keep the one-line card description, and fit the poster so the title and description stay visible.
- Keep every card in a Home row the same caption height so Down from See all moves to the next row.
- Keep the next Home channel composed before Down.
- Keep the 3.2.8 notes-format fix on this branch.

## Non-goals

- Do not add an emulator requirement to CI.
- Do not publish a signed release from this branch.
