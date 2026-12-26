# IPTV Live TV Specification

## Requirements

- The M3U parser in `core` MUST remain Android-free, reject non-HTTP/HTTPS schemes, deduplicate stream URLs, and cap parsed channel counts (`2500`).
- Built-in sources MUST only reference public, community-maintained free-to-air playlists verified to return HTTP 200.
- Users MUST be able to add and remove custom HTTP/HTTPS M3U URLs, filter channels by search query/group/favorites, and favorite channels with hold OK.
- Playback MUST use Media3 `ExoPlayer` with Compose `PlayerSurface` (zero `AndroidView`), support D-pad channel zapping, release on dispose, pause on `ON_STOP`, and offer an external video player fallback on every stream.
- All feature buttons MUST use shared `MatrixButton` / `MatrixIconButton` / `MatrixControlStyle` tokens.
