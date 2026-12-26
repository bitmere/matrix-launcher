# Requirements

- Local backup settings SHALL make older backups available in pages, ordered newest first with a consistent order for timestamp ties.
- Copy latest backup SHALL continue to select the newest backup across both app storage locations.
- Home SHALL reuse each SIMKL library snapshot across the enabled status rows of that type while preserving row order and disk fallback.
- Home diagnostics SHALL distinguish wallpaper path selection, layout, image decode, blur publication, and memory pressure without reporting file paths.
- Home SHALL resolve the selected wallpaper and its fast file identity in one background operation without waiting for full-file verification before publishing the path.
