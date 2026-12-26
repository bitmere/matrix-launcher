# Dialog Glass Stability & Direct Cold-Start Glass Specification

## Requirements

- Opening or dismissing an in-app dialog over Home (`Settings`, `Search`, `All apps`, `Inputs`, etc.) MUST NOT destroy, recycle, or downgrade an already-prepared `HomeDockGlass` or `HomeChrome` `ToolbarWarpFrame`.
- Leaving the app (`Lifecycle.ON_STOP`) MUST continue to park frost and drop transient warps as before.
- `homeGlass` MUST draw live frosted/warped glass directly when ready without a `solidFallback` double-draw pass.
- `HomeDockGlass` MUST reserve at least one row of card height on cold start so `Your favorites` does not collapse and jump vertically when cached favorites appear.
