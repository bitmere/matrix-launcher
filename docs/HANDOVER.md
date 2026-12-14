# AI Handover & Architectural Continuity

For repository navigation, see the [documentation index](README.md) and [tool index](../tools/README.md).

## Project State Overview
- **Repository**: `matrix-launcher` (Independent Kotlin / Jetpack Compose for Android TV).
- **Current Version**: `v3.0.3` (`versionCode 207`, `releaseChannel=stable`).
- **Target Device**: TCL Android 14 TV. Confirm the current serial with `adb devices -l`.
- **Application Package**: `com.matrix.launcher`
- **Main Activity**: `com.matrix.launcher.ComposeHomeActivity` (alias: `com.gathin.tvhome.ComposeHomeActivity`).

---

## Resume here ? Matrix 3.0.3

Version code 207 consolidates Search focus requests and skips unnecessary grid jumps in Search, media lists and saved wallpapers. Check focus after returning to a card, replacing results or removing the selected wallpaper. The glass appearance is unchanged.

### Previous release ? Matrix 3.0.2

Quick Actions uses the measured lens for contrast with a local highlight roll-off. Favorites retains its separate tint and shading. The 3.0.0 and 3.0.1 drafts were superseded before publication. QuickActionLens draws one moving selection using the prepared toolbar bitmap. Keep Now Playing and Favorites controls independent. [3.0.2](https://github.com/bitmere/matrix-launcher/releases/tag/v3.0.2) was published and installed on the TCL at commit 03e67d8. The public APK and installed SHA-256 both matched 972210660fbd8e8a0559ef6f791150b6318cf7bde0dbc176a4689187c7783e01. The v3 source uses version code 206, the existing application ID and the existing preference keys. Confirm the live version on the [releases page](https://github.com/bitmere/matrix-launcher/releases/latest) and check the installed version with ADB. Read AGENTS.md, inspect the working tree and fetch main before starting the next change.

- AI discovery now returns summaries with each response. MatrixSearchRepository shares one cache path for local pages. MatrixSearchTest covers summary isolation and pagination bounds.
- Home draws the moving reflection separately. Reduced motion suppresses this animation. The CPU glass test uses the same sampleLensRow function as the app. The shared media grid no longer accepts an unused repository.
- Verify focus after returning from app options, Settings and app-only searches. Profile the Settings opening stall and Favorites frame drops with the same wallpaper. Preserve the accepted hero fades and slow reflections. The user still wants better edge refraction without a thick white border.
- Use the signed APK for timing. The preview package is debug-based. Local ignored evidence includes artifacts/tcl-navigation-2738.md, artifacts/38-settings.png and artifacts/38-tools.png. Preserve the existing untracked docs/glass-and-movie-backdrops.md.
- Previous baseline was [2.7.38](https://github.com/bitmere/matrix-launcher/releases/tag/v2.7.38) at d37b286. Leave 2.7.37 in draft. Its Settings P95 rose to 42 ms.

### Final v3.0.2 device check

Settings showed the transparent selection on the signed package. Wi-Fi and Settings were checked in the separate 3.0.2 preview. Local screenshots are in artifacts/quick-actions-302-wifi.png and artifacts/v302-home.png. The sky wallpaper still appears gray behind the toolbar. Keep the approved Favorites treatment. The TV switched to Google TV during testing, with no launcher crash in the exit history. The mixed-session counter showed 186 of 879 frames flagged. Do not compare this against the scripted routes. The v3-before and v3-after timing files refer to 2.7.38 and the unpublished 3.0.0 draft, respectively. Repeat dedicated runs on 3.0.2 before claiming an improvement.

### TCL results and next experiment

Three runs per route. Rates are pooled Android gfxinfo janky frames. Times are the median of the three run P95 values.

| Route | 2.7.36 | 2.7.38 |
| --- | ---: | ---: |
| Favorites | 4/888 (0.45%), 38 ms | 21/870 (2.41%), 42 ms |
| Open Settings and move | 27/101 (26.73%), 150 ms | 29/97 (29.90%), 150 ms |
| Inside Settings | 36/126 (28.57%), 31 ms | 38/129 (29.46%), 31 ms |

1. Repeat with a fixed wallpaper, the same content and warm caches. Wallpaper changed in the last comparison. Reset `dumpsys gfxinfo com.matrix.launcher reset` after startup. Check foreground focus before keys. Allow at least 400 ms between presses and two seconds at the end, then collect `dumpsys gfxinfo com.matrix.launcher framestats`.
2. From the first favorite move right, right, left, left, right, left. From the Settings button press Select, Down, Down, Up. Inside Settings press Down, Down, Up, Up, Down, Up. Repeat each three times. Keep cold entry separate from warm navigation.
3. Capture a Perfetto FrameTimeline trace for Settings entry. Check main-thread composition and layout, RenderThread and GPU waits. Compare one change at a time. Start with dialog and backdrop painting in `MatrixHomeScreen.kt`, `MatrixAppearance.kt` and `MatrixScrollEdges.kt`. For Favorites, isolate the moving reflection in `MatrixGlassSurface.kt`. No bottleneck has been proven yet.
4. Verify Search, Apps, rapid D-pad repeats, Back focus restoration, reduced motion, cinematic artwork and older Android TV fallbacks. These were not all profiled. Macrobenchmarks and an app-specific Baseline Profile remain future work.

### What shipped

- `MatrixMenu.kt` and `MatrixButton.kt` keep menu rows at their normal size. Full-animation TVs use an independently drawn focus marker. Settings skips the extra first-page slide.
- `CinematicHome.kt` pauses requests behind panels and reuses settled hero art. `MatrixHomeSurface.kt` waits 240 ms after vertical scroll and warms one upcoming poster with Coil networking disabled. See `NavigationPerformanceTest.kt`.
- See `openspec/changes/tv-navigation-performance/` and the [NuvioTV Home reference](https://github.com/NuvioMedia/NuvioTV/tree/e4e217839e5e208d989760db4714f687728b6f69/app/src/main/java/com/nuvio/tv/ui/screens/home). The signed 2.7.38 device comparison above completes the remaining measurement task in that change.

## Critical Invariants & Architecture Rules

### 1. D-pad Card Navigation & Focus Memory
- **Row-to-Row Retention**: Favorites row and channel rows must never reset to index 0 when navigating vertically.
  - Favorites row tracks `focusedFavId` (`rememberSaveable`) and `favRetained` (`FocusRequester`), passed as `fallback` to `MatrixFocusRow`.
  - Channel rows pass remembered card `retained` focus requester as `fallback`.
  - In `MatrixFocusRow.kt`: `focusProperties { onEnter = { if (fallback != FocusRequester.Default) fallback.requestFocus() } }` ensures entering a row lands on the remembered card.
  - Home uses separate cache windows. The vertical list uses 0.35 ahead and 0.5 behind. Preserve row focus independently of cache size.
- **Boundary Traps**: Header Up (`FocusDirection.Up`) and bottom channel Down (`FocusDirection.Down`) cancel focus change to prevent escaping into the void or traps.

### 2. Remote Long-Press Key Event Isolation
- **Problem**: Opening a dialog on TV while holding D-pad Center causes trailing `ACTION_UP` or repeated `ACTION_DOWN` events to hit the newly opened dialog's first focused option.
- **Solution**:
  - `MatrixHomeScreen.kt` dialog root contains an `onPreviewKeyEvent` filter with `sawFreshDown` tracking. Any `ACTION_UP` or repeated `ACTION_DOWN` (repeatCount > 0) arriving before a fresh press occurred inside the dialog is consumed and dropped.
  - `MatrixMenu.kt` also implements `sawMenuDown` guard on its `LazyColumn`.

### 3. AOT Optimization Manager (Stremio & Nuvio)
- **Local ADB Loopback**: `AotOptimizationManager.kt` uses embedded `dadb` client connecting to `127.0.0.1:5555` with self-managed RSA keys. No Shizuku, Termux, or PC required.
- **Automatic Recompilation**: `AotPackageUpdateReceiver` in `AndroidManifest.xml` listens for `ACTION_PACKAGE_REPLACED`. Whenever `com.stremio.one` or `com.nuvio.tv` is updated, it automatically executes:
  ```bash
  cmd package compile -m speed -f <package>
  ```
- **In-Launcher UI**: Accessed via TV **Settings → AOT Performance** (`aot-control` page in `MatrixHomeScreen.kt`).

### 4. Build & Toolchain
- **Gradle 9.5.0**: All Groovy build script assignments in `app/build.gradle` use `=` assignment syntax (e.g. `namespace = 'com.matrix.launcher'`, `compose = true`, `minifyEnabled = true`).
- **Dependencies**: Java 17 toolchain, compileSdk 37.1, targetSdk 34, minSdk 26.
- **Signing**: Existing release keys/passwords are GitHub Actions secrets only. Local Preview, Check and Test modes remain keyless; `scripts/build.ps1 -Checks` selects Release mode and is blocked locally; the Actions release workflow builds and verifies the optimized APK directly. Use the exact verified optimized Actions APK for device checks. Releases from 2.7.6 onward use the bitmere signer (`a21fc7cb…`) and update in place; a clean install is only needed when migrating from a pre-2.7.6 build signed with the retired key. See [installation guidance](NEW-TV-INSTALL.md).
- **Testing on TV**: Verify TV behavior through UI Automator XML, D-pad, and `dumpsys activity com.matrix.launcher --matrix-ui` first; use targeted screenshots only when visual verification is required.

---

## Quick Reference Commands

```powershell
# Keyless validation; signed releases are GitHub Actions only
./gradlew.bat --no-daemon :app:testDebugUnitTest :core:test :app:lint :app:assembleDebug

# Confirm the TCL serial. For Wi-Fi use the current IP and port.
adb devices -l
$tv = Read-Host 'TCL serial or IP and port'
if ($tv -match ':') { adb connect $tv }

# Inspect active launcher UI state & focus
adb -s $tv shell dumpsys activity com.matrix.launcher --matrix-ui

# Check AOT status of Stremio & Nuvio
adb -s $tv shell dumpsys package com.stremio.one | Select-String 'status=|reason='
adb -s $tv shell dumpsys package com.nuvio.tv | Select-String 'status=|reason='
```
