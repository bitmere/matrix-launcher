# Larger AI Discovery posters for 3.2.6

## Why

AI Discovery result cards carry a `Why:` summary. That switches the shared media grid into explanation mode: three or four columns, each card stretched to the full column, and the poster then capped by the leftover grid height. On a TV search page that leftover height is short, so the poster shrinks below the shared portrait size and sits in a much wider card. The title and reason stay as wide as the column, which makes the image look small.

Android TV layouts use a 960×540 dp canvas. A five-across card is 124 dp wide, and current TV apps such as NuvioTV draw posters at 126×189 dp. Matrix already sizes Home and ordinary Search posters from that shared portrait policy. Explanation grids bypassed it.

## What changes

- Keep explanation posters at least as wide as the shared portrait size for the columns actually shown.
- Let a taller grid grow those posters up to the size ceiling, without exceeding the column slot.
- Make the card the same width as the poster, so the caption matches the image.
- Apply the same floor to other portrait grids, so a short viewport cannot shrink a poster below the card-size setting.
- Bump release metadata to `3.2.6` (`versionCode` 217).

## Non-goals

- Do not change the Card size setting, preference keys, or landscape wallpaper geometry.
- Do not move the `Why:` reason off the card.
- Do not publish a signed release from this branch.
