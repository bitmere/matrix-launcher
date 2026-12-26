# Requirements

## Home navigation

- An explicit Home request SHALL reset to the first Favorite, or Edit favorites when empty, regardless of the previous foreground page.
- A request received while a dialog covers Home SHALL be consumed when Home becomes active.
- Returning with Back from settings SHALL retain Home position unless a new Home request exists.
- Reset SHALL cancel pending vertical focus movement and suppress settled-anchor correction until focus is placed.
- Content rows SHALL use their atomic heading/card reveal without a second settled channel scroll.

## Rendering and compatibility

- Artwork rim and halo SHALL share one focus opacity and rotation clock.
- Android 12 fallback halo SHALL avoid overlapping broad outline bands.
- GPU-qualified focus sweep SHALL settle after one cycle; reduced motion and low-memory gates SHALL remain effective.
- API 31+ STATIC devices SHALL use the bounded cached CPU lens; qualified API 33+ MAY use AGSL. Older APIs retain frost/solid; CHEAP retains solid.

## Wallpaper downloads

- A refresh SHALL inspect at most three 20-result pages and save at most five attributed HD images.
- Concurrent refreshes SHALL not run simultaneously or block cached wallpaper reads behind network I/O.
- A backwards wall-clock change SHALL not lock downloads out indefinitely.
- Retention SHALL preserve the selected wallpaper and paired attribution. Repository initialization SHALL not delete fresh temporary downloads.
