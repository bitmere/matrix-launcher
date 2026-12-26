# IPTV Source Toggles & Telugu/Movies Specification

## Requirements
- Users MUST be able to enable or disable any built-in or custom IPTV source via OK in `IPTV sources` (`ON` / `OFF` indicator).
- Default enabled sources MUST include Telugu, Movies, and Indian free FAST channels.
- `Live TV` MUST display a quick source chip bar when more than one source is enabled.
- `IptvPlayerScreen` MUST pass `MimeTypes.APPLICATION_M3U8` for `.m3u8` and extension-less FAST redirects (`jmp2.uk/stvp-*`, `jmp2.uk/plu-*`) and retry as HLS on container-unsupported errors.
