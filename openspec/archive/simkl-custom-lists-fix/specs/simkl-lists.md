# Spec — SIMKL Custom Lists

## Requirements
- `GET /lists/{id}` succeeds even when `GET /lists/user/{userId}` fails or is temporarily unavailable.
- Cached `user_id` values must match digits before querying `/lists/user/{userId}`; invalid/empty cached IDs trigger a `/users/settings` refetch.
- Custom list index requests use `limit=500` and refresh at least every 24h (covering followed and collaborated lists that do not bump `/sync/activities`).
- Explicit refresh clears `lists_stamp` so Settings and Home re-fetch custom lists immediately.
- `premium_only` (returned as HTTP 200 on Free accounts), `oauth2_token_required`, `private_list`, expired tokens, quota limits, and `http_400` random-order auto lists surface clear, actionable copy across Settings, List view, Test Connection, and Home status.
