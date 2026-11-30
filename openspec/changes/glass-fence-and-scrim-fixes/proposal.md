# Bounded glass readback and readable TV surfaces

## Why

A nonzero AGSL fence timeout can hold the renderer and its sole slot well past Home's fallback. On bright wallpapers, square text patches and a dark poster rail compete with the content. On compact TV viewports, the Favorites heading and poster captions can slip out of view. The toolbar's refraction, labels, and playback indicators also need to work at TV viewing distance.

## Change

- Poll fences with zero-duration waits in the AGSL toolbar reader and API 33+ GPU qualifier. Use a monotonic deadline to reject late results and keep a single toolbar render in flight through teardown.
- Use a shared horizontal and vertical feather for the Home clock, Favorites and channel headings, status text, and individual poster caption bands. Solve the `GlassContrast.text` target on the pixels being painted and use a worst-case envelope whenever current measurements cannot certify those pixels.
- Enable the bounded CPU toolbar lens on API 31–32 when held frost is available in a non-CHEAP tier. Keep AGSL qualification on API 33+ and add more neutral tint to the toolbar and Favorites frost.
- Fit the Favorites heading and dock as a group when possible. Budget for the first channel heading and for captions before sizing preview artwork. Show toolbar labels at rest and while focused. Give playback progress a dark 4 dp track and a white indicator with a minimum visible mark for nonzero progress.
- Sweep the remaining TV screens and graphics readback paths. Give the AI Discovery summary a contrast-safe, bounded viewport so its heading and media results remain reachable. Use Home's contrast-safe media-type badge in secondary grids.
- When the AI Discovery summary cannot fit two body lines in its bounded share, replace the inline panel with a compact Read action that opens the full summary in a dialog (85% height, capped at 720 dp). The compact heading uses a 32 dp action and caps at two thirds of the remaining results height, so the media grid keeps at least a third and stays reachable by D-pad; closing the dialog returns focus to the Read action.
- Keep the existing panel and Clock scrims, gated system blur-behind, Now Playing cached frost, pinned page headers, intentional artwork badges, and status-based update, backup, and search feedback.

## Out of scope

- Renderer scheduling changes, cold-render measurements, and release or version changes.
