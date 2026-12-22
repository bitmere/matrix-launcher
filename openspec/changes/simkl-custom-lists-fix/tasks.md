# Tasks — SIMKL Custom Lists Reliability & Clear Errors

- [x] Null-safe `SimklCachePolicy.listStamp`
- [x] Harden `SimklClient.request` empty/null `error` check, validate numeric `user_id`, raise index limit to `500` with 24h refresh cap, and clear `lists_stamp` on refresh
- [x] Decouple `SimklClient.list()` from `index()` failures so pinned/ID lists still load directly
- [x] Add safe list parsing, `Refresh lists` action, and actionable error mapping across Home, Settings Browse/Pin, Test Connection, and List view
- [x] Add `SimklCustomListsTest` unit coverage
