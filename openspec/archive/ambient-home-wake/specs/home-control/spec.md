# Requirements

## Ambient Mode Home handling

- `HomeKeyService` SHALL track active dreaming via `Intent.ACTION_DREAMING_STARTED`, `Intent.ACTION_DREAMING_STOPPED`, and `Intent.ACTION_SCREEN_OFF` while connected, and clear the receiver on destroy.
- When a consumed Home press (`KEYCODE_HOME` or `KEYCODE_ALL_APPS`) arrives while dreaming, `HomeKeyService` SHALL issue `performGlobalAction(GLOBAL_ACTION_HOME)` to exit the active dream before opening Matrix Home, and cancel any pending fallback `openHome` callback once `openHome()` runs.
