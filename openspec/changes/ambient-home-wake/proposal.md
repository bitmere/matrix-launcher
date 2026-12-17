# Exit Ambient Mode on Home key

Dismiss active screensaver/Ambient Mode (`DreamActivity`) before opening Matrix Home when `HomeKeyService` intercepts `KEYCODE_HOME` or `KEYCODE_ALL_APPS`.

## Background

On Google TV / Android TV 14 (`G08_4K_GB`), when Ambient Mode (`com.google.android.apps.tv.dreamx/.service.Backdrop`) is displaying wallpaper over another app, `HomeKeyService` intercepts and consumes `KEYCODE_HOME` (`return true`), preventing `PhoneWindowManager` from stopping `DreamActivity`. Calling `startActivity(ComposeHomeActivity)` directly launches Matrix behind `DreamActivity`, leaving wallpaper visible until the user presses Back.

## Changes

- Register `HomeKeyService` for `ACTION_DREAMING_STARTED`, `ACTION_DREAMING_STOPPED`, and `ACTION_SCREEN_OFF` while connected.
- When `dreaming` is active on a consumed Home press (`KEYCODE_HOME` or `KEYCODE_ALL_APPS`), trigger `performGlobalAction(GLOBAL_ACTION_HOME)` to exit Ambient Mode and schedule `openHome()` (`openHome()` cancels any pending fallback if window-redirect already brought Matrix forward).
- Add JVM unit coverage for `HomeKeyService.nextDreamingState`.
