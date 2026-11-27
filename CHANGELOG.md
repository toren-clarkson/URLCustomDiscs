# Changes

## 3.0.3

- Replace every bench face with a modest wooden/echo-shard design; all six supplied textures are exactly 16x16 PNGs, downsampled with nearest-neighbor sampling.
- Set explicit display lighting and disable model ambient occlusion to prevent the opaque underlying block from blackening the bench.
- Rotate newly placed burners to face their placer; reapply saved orientation to displays on refresh.
- Render ten mining crack stages outside the display shell using Paper block-break progress events. Clear them on abort, break, quit, unload, or disable.
- Unlock empty-disc crafting from resin clumps or either custom disc. Unlock burner crafting from echo shards or any jukebox, including a burner item.

## 3.0.2

- Organize current artifacts by type, Minecraft version, and server backend; preserve earlier releases under `dist/archive/`.
- Add player-only menu clicks, pickup, success, and failure sounds.
- Add original generated disc textures and a custom disc-burner model. Placed marked burners receive a persistent display overlay without overriding normal jukeboxes.
- Refresh bundled static assets on upgrade while preserving the published audio catalog.
- Move selected input discs into the bench, retain them across tabs, and return them exactly once on close/disconnect. Persist a player recovery marker and respect keep-inventory on death.
- Ignore duplicate off-hand jukebox interactions and debounce post-insertion use so a new disc does not immediately eject. Add optional jukebox decision logging.

## 3.0.1

- Pin yt-dlp 2026.11.23 with official release asset SHA-256 digests for all supported platforms. Automatic setups install the new version on first import after upgrading.
- Request `bestaudio/best` during both YouTube metadata lookup and download.
- Preserve warning signals during failure classification and retry a cookie-session format/extractor failure once as a guest, within the original import deadline. Restricted-video and unauthenticated failures do not loop.
- Log safe failure summaries to the server console. Add `/customdisc debug on|off` for stage/tool summaries and `diagnostics/last-youtube-import.json` for the most recent extraction result. Never log cookie values or raw request headers.

These changes address importer weaknesses found while investigating repeated
`NO_AUDIO_FORMAT` reports on a Seedloaf server. They do not establish the root cause
of that server's failures; a live retry and the new diagnostic labels are still needed.
