# Spec — v3.1.0 Cleanup & Optimization

## Requirements
- **Updater cancellation**: Cancelling an in-flight download returns the UI to `Available(release)` without deleting an already-verified cached APK. Disposing or superseding cancels the coroutine cleanly without overwriting UI state.
- **SIMKL AI cross-reference**: Uses `SimklClient.lookupImdbId()` with proper URL encoding and client headers, respects persisted quota/backoff via `SimklClient.isLookupAllowed()`, and does not hold `simklGate` across unauthenticated lookups.
- **HTTP safety**: AI and WebSearch requests validate URL schemes (`http`/`https` for custom AI servers; `https` for web search), enforce explicit timeouts, and disable automatic redirects.
- **Broadcast receivers**: Dynamic receivers register with `ContextCompat.RECEIVER_NOT_EXPORTED`, `GuardKeep` prevents duplicate `ACTION_SCREEN_ON` registrations under concurrency, and accessibility services clean up receivers and gamepad listeners on `onUnbind()`.
- **TV UI stability**: Focus requests across lazy lists, grids, and dialogs guard against detached nodes; `mediaCardListSaver` caps saved state to prevent `TransactionTooLargeException`; `HomeDockGlass` defers tone/warp updates while scrolling; `MatrixMediaCard` avoids `BoxWithConstraints` subcomposition.
- **APK & CI parity**: PR CI executes `:app:lintRelease` and a keyless `:app:assembleRelease` smoke build. Release APKs filter unused AndroidX locale tables to `en` and exclude duplicate `META-INF/androidx/**` license files.
