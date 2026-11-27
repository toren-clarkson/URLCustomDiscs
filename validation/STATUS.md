# Validation status

This is a development build, not a server-validated production release.

| Check | Status |
| --- | --- |
| Java 25 compilation against cached Paper 26.3 API | Passed |
| Datapack/resource pack/release ZIP construction | Passed |
| Offline behavior suite | See `offline-results.json` |
| Real local FFmpeg/ffprobe conversion | Passed in offline suite |
| Real Paper pack records through in-memory Netty channels | Passed in offline suite |
| Full Paper integration harness | Blocked: environment denies loopback sockets during Paper startup |
| Official ResourcePackManager 2.4.14 API/fields/UUID | Passed against the unmodified downloaded JAR |
| Official ResourcePackManager merge engine | 20 binary checks passed; see `official-rspm-results.json` |
| Official ResourcePackManager live watcher/hosting/client behavior | Not run: loopback sockets remain blocked |
| Actual Minecraft client menus/textures/audio | Not run |

The user reported successful imports/playback on their Seedloaf Paper 26.3 server
with the 3.0.1 fixes. The 3.0.2 custody changes, sounds, display overlays, and the
reported immediate-ejection fix still need a real-client check. Offline checks
cover custody ownership, repeated close, asset refresh, and the insertion debounce.
Version 3.0.3 adds explicit bench lighting, a mining crack shell, corrected placement
orientation, 16x16 textures, and broader recipe unlocks. Its 121 offline assertions,
20 official RSPM checks, PNG dimensions, model assets, and recipe predicates pass.
Lighting, crack rendering, placement appearance, and recipe-book unlocks still need
confirmation in an actual Minecraft client.

`tests/rspm/` is an explicitly labeled test double for the API, source watching,
merge publication, and broadcast behavior. It is not the official plugin and does
not establish live server compatibility. `OfficialRspmChecks` separately exercises
the API shape and real merge engine from the official 2.4.14 JAR. No test fixture
classes or third-party dependency JAR belong in the release JAR.
