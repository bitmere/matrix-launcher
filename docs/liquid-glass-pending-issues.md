# Liquid glass — pending issues from the 2.7.23 TV photos

Status: Matrix 2.7.23 (main @ `e4d162ef`, versionCode 172), diagnosed
2026-11-30 from four TV photos taken 13:08–13:12 IST on the TCL
(Android 12 / API 31), shot on a OnePlus 12. Source: workspace
diagnosis `tcl-home-8-2.7.23-diagnosis-2026-11-30.md` (Codex
gpt-6.2-sol, high; coordinator-verified file:line claims). The photos
themselves are NOT in this repo (house rule: screenshots stay in ignored
artifacts) — findings are described in text below. No new blocker was
found in this round.

**Before testing, confirm the installed build.** The photos were assumed
to be 2.7.23 (released 12:32 IST, photos 13:08–13:12 IST) but the
installed build was not confirmed from the device. Check Matrix
Settings → About, or run `adb shell dumpsys package com.matrix.launcher`
and check `versionName 2.7.23` / `versionCode 172`.

Code paths below are relative to `app/src/main/java/com/matrix/launcher/`.

## What already landed (from the same photos)

The 2.7.23 fix round's big wins are visible: the rail-wide black band
across the poster rows is gone (photos 1, 2, 4), and all six toolbar
labels now show in every focus state (all four photos). Of the nine
issues diagnosed on 2.7.22, three are fixed: the hay bale showing
through the Favorites centre, the Continue watching heading patch, and
the empty toolbar label strip. The rest changed form — see below.

Photo key: photo 1 — Home, "Stremio · Library - Series", Stranger
Things poster focused. Photo 2 — Home, "Stremio · Library - Movies",
6 posters with captions + progress bars. Photo 3 — Home, Favorites
dock (Stremio focused) + "Stremio · Continue watching" row. Photo 4 —
Home, different wallpaper (bright pink/purple illustration of a couple
by a car), "Stremio · Library - Movies" row, posters running off the
bottom edge.

## Issue 1 — Clock still reads as a rectangular patch (should-fix)

**What is seen:** In photos 1–3 the time sits on a dark, roughly
rectangular backing, with smaller footprints around the greeting and
date. Photo 4 makes those edges less obvious against the bright
wallpaper.

**Classification:** claimed fix not fully landed visually. The source
draws feathered per-line backings, but the feather is only 3 dp
vertically, so from viewing distance the time still looks like a square
slab.

**Code:** `HomeHeader` gives each clock line its own `text.band(0/1/2)`
(`MatrixHomeSurface.kt:510`, `bandCount = 3`). `HomeTextFeather.textBand`
has a full-strength plateau across each text layout, with 12 dp of
horizontal feather and only 3 dp of vertical feather
(`GlassPolicy.kt:261`, `textBand(text, density) = around(text, 12 * density, 3 * density)`).
The two gradients combine with `DST_IN` (`MatrixHomeText.kt:88`).

**TV test / fix direction:** let the poster row settle completely after
scrolling, then look at the clock on a still screen — if the backing
stays a hard-edged rectangle it is the tight feather; if it softens to a
feathered strip around the text only, the solver works and the photo
caught it mid-solve. Fix direction: widen the vertical feather and/or
shorten the plateau; re-check on both the misty and the bright
wallpaper.

## Issue 2 — Toolbar frost varies across the pill and between wallpapers (cosmetic)

**What is seen:** Photos 1–3 show a pale tray with dark labels and a
broad light-to-gray gradient. Photo 4 shows more wallpaper colour
through the tray and light labels. The fill spans the pill in all four
photos.

**Classification:** pre-existing in 2.7.22, changed form. The source
audit claimed eligibility and stronger tint, with TV engagement
unverified.

**Code:** `toolbarTintAlpha = .18` feeds both the frost and warp
contrast solvers (`GlassPolicy.kt:113`). On API 31, STATIC and FULL are
both CPU-warp eligible with held frost (`MatrixSurfacePolicy.kt:9` —
`sdkInt in 31..32 -> CPU` for any tier except CHEAP). The photos give no
reliable evidence that CPU warp painted.

**TV test / fix direction:** first establish whether the lens painted at
all before tuning tint. With adb, while Home is foreground and settled:
`adb shell dumpsys activity com.matrix.launcher --matrix-ui` and read
`HomeMaterial` for `tier`, `header`, `gpuQualified`, `frostReady`,
`generation`, `readyGeneration`. `header=CPU_WARP` confirms the lens
painted, `header=FROST` identifies unwarped frost, `header=SOLID` a
fill-only frame. Note the probe only runs while Home is stopped with the
screen non-interactive — waiting on visible Home will not trigger it.

## Issue 3 — The old black rail band became visible title boxes (cosmetic)

**What is seen:** Photos 1–2 show separate dark caption bands along the
upper edge of the list, one per title, with wallpaper visible between
them. Photo 4 shows the same distinct caption bands competing with the
bright illustration. The rail-wide band is gone, but the darkness moved
onto the individual caption boxes.

**Classification:** new in 2.7.23 as a per-caption visual side effect.

**Code:** the rail calls `Box(captions.measure())`
(`MatrixHomeSurface.kt:443`). Each card paints its own caption-sized
spacer at `image.height`, behind its title and details, with an inward
fade of up to 6 dp horizontally and 4 dp vertically
(`MatrixCards.kt:428, 448`; `captionBand(band, density) = inside(band, 6 * density, 4 * density)`,
`GlassPolicy.kt:270`). Every card in the rail shares one tone solved over
the rail's caption envelope. Scroll invalidates that layout, and a crop
extending outside the wallpaper map yields no samples
(`HomeWallpaperMap.kt:64`) — either can leave a darker worst-case tone
on each individual caption.

**TV test / fix direction:** let the screen settle on each wallpaper and
compare the same captions before and after scrolling. A backing that
lightens after settling is consistent with a verified sampled tone
replacing the fallback. Fix direction: scope the solved tone per caption
instead of per rail, or keep the fallback from going darker than the
settled tone.

## Issue 4 — Channel heading patches remain visible in some rows (cosmetic)

**What is seen:** Photo 3 shows the Continue watching heading clearly,
with no hard-edged patch comparable to the 09:17 photo. The Library
headings in photos 1–2 still have a visible localized dark footprint.

**Classification:** pre-existing in 2.7.22, with the exact Continue
watching symptom improved in photo 3.

**Code:** `Text(row.title, text.band(0)…)` (`MatrixHomeSurface.kt:454`)
uses the same tight feather and plateau as the clock
(`MatrixHomeText.kt:66`; `GlassPolicy.kt:226`). A verified crop can use
zero opacity when the text already passes contrast, so each heading can
look different against the wallpaper.

**TV test / fix direction:** same settle-then-compare test as Issue 1,
per heading. Shares the feather fix with Issue 1.

## Issue 5 — Photo 4 cuts off the Movies posters and captions (should-fix if it persists on focus)

**What is seen:** Continue watching is above Library – Movies, whose
poster artwork crosses the bottom edge. Movie captions are below the
visible frame. The same Movies row shows its artwork and captions in
photo 2 on the misty wallpaper.

**Classification:** pre-existing in 2.7.22 — the preview re-audit
passed first-channel admission; this frame shows a later row.

**Code:** Home places its list in a weighted, `clipToBounds()` viewport
beneath the header (`MatrixHomeSurface.kt:274`).
`previewBudget.takeIf { rowIndex == 0 && it > 0.dp }` limits preview
fitting to the first channel (`MatrixHomeSurface.kt:389`). Movies follows
Continue watching in photo 4, so its cards size against the full Home
list viewport and can extend below the remaining visible slice.

**TV test / fix direction:** press Down to the Movies row and let the
list settle — check whether the posters and captions fully reveal once
the row takes focus. If the clipping persists after the row takes focus
and settles, extend preview fitting beyond the first channel (or reserve
caption space for the focused row).

## Issue 6 — Short progress marks still look like dots (cosmetic)

**What is seen:** Photo 2 shows clear long white fills on Dacoit and
Dhurandhar. Several other marks remain dot-sized against dark tracks.

**Classification:** pre-existing in 2.7.22, improved — tracks and long
fills are easier to see; the minimum mark is still a dot.

**Code:** `playbackTrackHeight = 4.dp` (`MatrixLayout.kt:38`), the track
is `Color.DarkGray.copy(alpha = .80f)`, and the white fill is clamped to
at least `size.height.coerceAtMost(size.width)` (`MatrixCards.kt:512`) —
at the minimum, the rounded fill is approximately a dot. A bar is
generated only for positive position and duration
(`MatrixCards.kt:263, 353`).

**TV test / fix direction:** design call, not a defect — the dot is the
specified minimum. If it reads as a defect at TV distance, raise the
minimum visible fill length.

## Issue 7 — Continue watching artwork shrinks sharply in the first preview (should-fix for legibility)

**What is seen:** Photo 3 has much smaller Continue watching artwork
than the 09:17 photo. The Favorites heading, dock, channel heading and
all six titles fit, with both lines of the longest titles visible near
the bottom. Photo 4 shows similarly small Continue watching artwork
after Favorites has moved out of view.

**Classification:** new in 2.7.23, a visible trade-off of the preview
fix.

**Code:** Home subtracts playback, Favorites and heading space before
passing the first-row budget (`MatrixHomeSurface.kt:287`). The card
measures both caption parts, reserves focus insets and scale, then gives
the remaining height to the artwork if it meets the aspect-aware minimum
(`MatrixCards.kt:432`; `HomePosterLayout.previewHeight`,
`ComposeRevealPolicy.kt:29`). The first-row budget is independent of
scroll offset, so moving Favorites offscreen does not enlarge the
preview. The 2.7.22 card measured against the whole viewport.

**TV test / fix direction:** design trade-off to decide on the TV: how
much artwork can shrink before titles/posters stop being legible at
viewing distance. Check the same row at 10 feet and compare with the
09:17 photo. Options: raise the artwork minimum (accepting the captions
or dock scrolling off), or keep the compact preview and treat the small
artwork as intended.

## Open TV checks (not photo-checkable)

These could not be checked from the photos and need the TV + remote
(and adb where noted):

1. **AI-summary dialog D-pad behaviour.** Open a Discovery result with
   a **Read AI summary** action. In the dialog, use Down until the body
   reaches the end, then press Down once more and observe whether the
   dialog dismisses and focus returns to Read. Reopen and check Close
   and Back separately. The final re-audit (tcl-home-7) traced these
   paths in source only.
2. **CPU-warp engagement.** See the dumpsys command under Issue 2.
   `header=CPU_WARP` proves the lens painted on this API 31 TV.
3. **Lag and responsiveness.** Compare the first Right/Down presses
   after Home opens or wakes with the same presses once artwork
   settles. Note whether the delay is before the focus cue moves,
   during vertical scrolling, or while images appear, and whether the
   Home clock advances at the next minute. That distinguishes input
   delay, list motion, artwork loading, and a frozen screen.
4. **D-pad routing and caption reveal.** From a toolbar icon, press Down
   once and check focus lands on the retained favorite without pressing
   Back. Press Down to a poster and let the list settle: check both
   title lines and whether the Movies row in photo 4 fully reveals
   (posters + captions) once it takes focus. Press Up through Favorites
   and check focus returns to the last toolbar control. Repeat with Now
   Playing visible if applicable.
5. **Exact feather, opacity and glyph contrast.** Let the screen settle
   on each wallpaper and compare the same heading and captions before
   and after scrolling. For pixel-level comparison use
   `adb exec-out screencap -p`. `IconLayout` in the UI dump gives
   geometric centering offsets.

## Out of scope

This doc covers only the 2.7.23 screenshot findings above and the open
TV checks. Parked items from earlier audits are out of scope here and
are not listed as tasks.
