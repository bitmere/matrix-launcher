# Launcher recovery and compatibility

Version 2.7.27 addresses reported Home navigation, focus halo and wallpaper regressions while retaining Matrix's feature set and Compose TV architecture.

The TCL API 31 baseline showed STATIC/CPU_WARP, 173 janky frames of 968 accumulated frames, and a Home key that left channel row 1/card 3 selected. This is baseline evidence, not an isolated performance benchmark. Screenshots showed discrete bands around focused artwork. Material's outer ClassicCard border is already disabled.

Use one coordinated Home reset; let atomic row reveal own channel scrolling. Share focus animation state and replace overlapping broad halo strokes with adjacent outward rings. Preserve cached refraction on Android 12+ without forcing GPU qualification. Bound wallpaper searches and serialize network refreshes separately from collection reads.

No feature removal, preference migration, application-ID change, service-bridge change or default-Home takeover is proposed. The next installed artifact increases versionCode from 175 to 176. Signed release construction remains in GitHub Actions.
