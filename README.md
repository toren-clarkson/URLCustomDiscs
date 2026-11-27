# Disc Workshop — URLCustomDiscs fork

Survival custom music discs for **Paper 26.3 / Java 25**, with an unchanged
**ResourcePackManager** installation handling the server's combined resource pack.

This is a development build. Compilation and offline behavioral checks pass.
The official RSPM 2.4.14 API and merge engine also pass binary checks. Full
server/client validation remains outstanding; see `validation/STATUS.md`.
Back up before testing on an existing world.

## Install

1. Keep/install the official ResourcePackManager plugin. The adapter targets the
   2.4.14 implementation; it verifies the required methods and pack identity at startup.
2. Put `URLCustomDiscs-Workshop-3.0.3-paper-26.3.jar` in `plugins/`. Remove the original
   URLCustomDiscs JAR so two plugins do not share the same name or data folder.
3. Put `DiscWorkshop-3.0.3-datapack-26.3.zip` in `<world>/datapacks/`.
4. Restart. Craft an empty disc and a disc burner; place and right-click the burner.

The plugin contributes both the static workshop assets and generated music to RSPM
automatically. **Do not put the optional assets ZIP in RSPM's mixer as well.**
There is no URLCustomDiscs pack URL to paste into `server.properties`, no per-song
`/rspm reload` function, and no extra protocol plugin to install. An existing server
that already sends another pack through `server.properties` may need to move that
pack into RSPM's normal setup once.

The default local importer installs standalone yt-dlp, FFmpeg, ffprobe, and Deno on
first use, with pinned download checksums. The server host must allow outbound
downloads and executable processes. RSPM's own hosting requirements and quotas
still apply. Download failures do not consume a song slot or the full edit cooldown.

**Existing upstream API songs are not automatically migrated.** A legacy
configuration is backed up to `upstream-config-backup.yml` before the workshop
configuration is created. Keep backups of the previous plugin's data and world.

## Recipes

| Row | Empty disc | Disc burner |
| --- | --- | --- |
| Top | Resin clump · Resin clump · Resin clump | Empty · Echo shard · Empty |
| Middle | Gold nugget · Gold ingot · Gold nugget | Echo shard · Jukebox · Echo shard |
| Bottom | Glass · Glass · Glass | Empty · Echo shard · Empty |

Collect a resin clump or an empty/burned custom disc to discover the empty-disc recipe.
Collect an echo shard, jukebox, or disc burner to discover the burner recipe. Empty discs
do not stack. Burners use a persistent marker on placed jukeboxes; ordinary
jukeboxes continue to play music.

## Using the bench

The chest menu has four tabs:

| Tab | Actions |
| --- | --- |
| Burn | Hold an empty disc when opening, or click one in your inventory below the menu to move it into the bench. Select any server song and confirm. |
| Unburn | Select a recorded disc and confirm. Only that disc becomes empty. |
| My song slots | Left-click an empty slot to create, left-click a used slot to replace, or right-click a used slot to delete. Confirm first. |
| Settings | Toggle automatic music updates and request the latest combined pack with Update now. |

For create/edit, paste a YouTube video URL or direct public HTTP(S) audio URL into
the private chat prompt. Type `cancel` to stop. Prompts expire after two minutes;
the next message still stays private if the prompt expired. Playlists, live streams,
private-network URLs, executable paths, and server-local filenames are not player
inputs. Direct links must return an audio file; arbitrary streaming-service pages
are not supported.

The bench holds one real input disc in its bottom-center slot. Selecting a disc
removes it from your inventory; switching tabs keeps it in the bench. Burn/unburn
changes that held disc. Click the input slot to take it back, or close the menu to
return it automatically. Disconnecting or disabling the plugin also returns it.
If your inventory fills up, the plugin drops the returned disc at your feet with
pickup ownership. A player-data recovery marker protects an input across an
interrupted session; death follows the server's keep-inventory rule.
Burning and unburning do not rebuild packs or use a song slot. Everyone can burn
copies of anyone's available song; only its uploader controls the song slot.

Clicks, insertion/removal, successful burning/unburning, and failed actions have
quiet sound feedback audible only to the player using the menu.

## Visual assets and distributions

The included resource pack has distinct amber empty-disc and cyan recorded-disc
textures, plus a wooden disc-burner model with modest echo-shard details. Every supplied
texture is exactly 16x16 pixels. The plugin automatically supplies
these assets to ResourcePackManager. Marked placed burners use a persistent display
overlay; ordinary jukebox block models remain untouched. Existing burners acquire
the model on startup or chunk load, and breaking a burner removes its overlay.
Explicit display lighting prevents black rendering inside the opaque base block.
New burners face their placer. A separate crack shell follows Paper's mining progress,
so the custom model shows breaking damage and clears it when mining stops.
Upgrading refreshes the static assets in the exported pack while preserving its
published music entries, including deletion cleanup deferred until a later import.

| Directory | Contents |
| --- | --- |
| `dist/plugin/26.3/paper/` | Current workshop plugin JAR |
| `dist/datapack/26.3/` | Current survival recipes |
| `dist/resourcepack/26.3/` | Standalone visual resource pack; already bundled into the plugin's RSPM contribution |
| `dist/bundles/26.3/paper/` | Current installation bundle and instructions |
| `dist/archive/<version>/` | Preserved older releases |

## Ownership, edits, deletion, and expiration

Each successful creation receives a new immutable song identity. Replacing a song
invalidates **every previous copy**, including other players' discs. A reused slot
never reconnects an old disc to a new song.

Deletion/expiration removes the library entry and frees the owner's slot immediately.
The plugin removes source audio, stops affected active playback, and normalizes
stale discs as it encounters them in inventories, opened containers, pickups, or
jukebox interaction. Unloaded container contents cannot change appearance until
the server handles them again. They cannot play an invalidated song.

Deletion and expiration leave RSPM's watched export ZIP untouched, so neither
operation initiates a pack rebuild or player reload. The next successful create/edit
exports the live library and omits deleted songs. Old exported/client-cached copies
may still contain earlier bytes until replaced; those bytes no longer authorize playback.

Inactivity starts at creation and refreshes during playback with an eligible listener
nearby. Real-world downtime counts. Expiration runs on startup and about once a minute.
The uploader receives an expiration notice online or at their next login.

## Resource pack behavior

New/edited songs rebuild the contribution atomically, then wait for RSPM to merge
and host it. The database commits after publication succeeds. A journal preserves
the previous export for recovery if conversion, merging, hosting, or shutdown
interrupts the transaction. Only successful creates/edits start the long cooldown;
short failed-request throttling prevents a retry loop.

Players initially receive RSPM's combined pack. After that, the Paper 26.3 network
adapter suppresses **music-only** updates for players who opted out. Initial joins,
explicit Update now requests, and changes to unrelated pack assets still pass.
Consequently an unrelated plugin update can also deliver newer music: a combined
ZIP cannot independently freeze its individual components.

The adapter handles only RSPM's known pack UUID, verifies song membership from the
actual merged ZIP, and waits for `SUCCESSFULLY_LOADED` before counting songs as
available. It never fakes acceptance, removes other packs, or changes RSPM settings.
Overlapping requests are serialized because RSPM reuses one UUID for its updates.

An opted-out player near a playing song they lack receives one private clickable
update suggestion for that song identity. Suppression persists across reconnects.
Older packs can still play unchanged songs that they contain.

Playback is positional, uses the Jukebox/Note Blocks volume control, and has separate
channels so stopping one jukebox does not stop another playing the same song.
Ejection, breaking, chunk unload, duration expiry, and deletion stop playback.
Hopper insertion is blocked; extraction is detected by the playback tick.
Off-hand follow-up interactions cannot eject a just-inserted custom disc. A short
debounce also prevents a repeated/held main-hand use from immediately undoing the
insertion. After releasing use briefly, another right-click ejects normally. Debug
mode logs `Jukebox debug:` decisions without song links or cookie data.

**Client limitations:** a pack reload may interrupt audio; the plugin does not
restart everyone's jukeboxes automatically. Vanilla custom sounds have no precise
seeking: a player who first starts listening midway through a track hears its start,
and playback still ends at the jukebox's scheduled finish. Reinserting starts a new
playback. Comparator/sculk/particle timing does not reproduce vanilla jukebox songs.
This build targets Java clients; Bedrock/Geyser behavior is not validated.

## Defaults

| Setting | Default |
| --- | --- |
| Owned song slots | 2 per player |
| Successful create/edit cooldown | 600 seconds |
| Unplayed song expiration | 86,400 seconds; 0 disables |
| Automatic music updates | On |
| Maximum duration | 300 seconds |
| Maximum converted audio | 8 MiB per song; 32 MiB total |
| Maximum source download | 64 MiB |
| Global song count | 200 |
| Import queue | 4 queued, one running; one pending per player |
| Listening radius | 64 blocks |
| Simultaneous jukeboxes | 32 |
| Combined ZIP budget | 51,200,000 bytes |

Change generated `plugins/URLCustomDiscs/config.yml` and restart to apply settings.
The combined ZIP budget includes other plugins' assets; until a merged pack is
available, the planner reserves 8 MiB for them. Raise the budget only when the
chosen host and clients support it. Lowering slot quotas preserves existing songs
in extra slots but permits only deletion from those slots.

Optional YouTube authentication uses an owner-supplied `cookies.txt` in the plugin
data folder; see `COOKIE_SETUP.md`. No login is collected automatically. Direct
audio titles currently default to "Custom song"; YouTube titles come from metadata.

Version 3.0.1 requests audio during metadata lookup, installs pinned yt-dlp
2026.11.23 on automatic setups, and retries eligible cookie-session format failures
once as a guest. It preserves the existing cookie file. To upgrade from 3.0.0,
stop the server, replace the old workshop JAR, and start again. Keep the entire
`plugins/URLCustomDiscs` folder. The existing datapack can remain installed.

If an import fails, run `/customdisc debug on` as an administrator and retry once.
Failure summaries always go to the console; debug mode adds stage and bundled
tool-version details. `plugins/URLCustomDiscs/diagnostics/last-youtube-import.json`
contains safe error codes and warning labels for the last YouTube extraction.
Share those lines/file when troubleshooting, never the cookie file. Use
`/customdisc debug off` to stop detailed progress logging without restarting.

## Commands and permissions

| Command | Access | Purpose |
| --- | --- | --- |
| `/customdisc help` | Players | Survival instructions |
| `/customdisc cancel` | Players | Cancel private URL entry |
| `/customdisc pack` | `customdisc.use` | Explicitly update own pack |
| `/customdisc status` | `customdisc.admin` | Library, backend, datapack, and error status |
| `/customdisc debug [on\|off]` | `customdisc.admin` | Toggle safe import progress/tool diagnostics immediately |
| `/customdisc give [burner]` | `customdisc.admin` | Obtain a testing blank disc or burner |

`customdisc.use` defaults to everyone; `customdisc.admin` defaults to operators.
Ordinary players cannot run an import/give/delete command to bypass the bench.
The plugin uses its internal services rather than executing player-supplied commands.

## Build and verification

Use Node.js 22+ and JDK 25:

```powershell
node tools/build.mjs
node tools/verify-offline.mjs
node tools/verify-official-rspm.mjs
```

`WORKSHOP_PAPER_HOME` selects an extracted Paper 26.3 directory whose libraries
support the offline build. The workspace default reuses the existing sibling
`corrupted-overworld/.cache/test-server` libraries. `WORKSHOP_JAVAC` and
`WORKSHOP_JAVA` override the Java executables. `WORKSHOP_FFMPEG` and
`WORKSHOP_FFPROBE` select existing executables for offline conversion checks.
Tests never download binaries or use personal cookie files.

Alternatively `mvn package` resolves the dependencies, runs the asset generation
step through Node, and produces the plugin in `target/`. That Maven route requires
network access and has not run in this restricted environment.

`node tools/verify.mjs` builds an isolated Paper server with simulated players and a
**local RSPM API/watch/broadcast fixture**, tests recipes, menus, playback, edits,
notifications, expiration, and restart recovery. It binds only `127.0.0.1:25645`.
The fixture is test code, not an RSPM replacement, and never enters the release JAR.
This environment denies loopback sockets, so the full server harness cannot start here.

The offline suite exercises real Paper resource-pack packet records through the
production Netty adapter, atomic state failure/recovery, immutable identities,
pack ZIP contents, budgets, URL checks, and real FFmpeg/ffprobe conversion.
See `validation/offline-results.json` for executed results.

`node tools/verify-official-rspm.mjs` uses the official, unmodified RSPM 2.4.14 JAR
from `.cache/dependencies/ResourcePackManager-2.4.14.jar`, or `WORKSHOP_RSPM_JAR`.
Its 20 checks verify the adapter's methods, fields, and UUID, then run the actual
merge engine against music additions, removals, and another plugin's asset changes.
See `validation/official-rspm-results.json`. The official dependency is not bundled
into the workshop release.

Before a production release, test the official RSPM 2.4.14 JAR with two real clients:
one automatic-update subscriber and one opted out. Verify server-enforced pack
settings, hosting failures, another plugin's pack updates, audible playback, and
the final textures/UI. The official binary downloaded successfully after approval;
the remaining live tests cannot run under the environment's loopback restriction.

## Data and source

Back up the world and `plugins/URLCustomDiscs/` together. `library.json` stores owned
slots, timestamps, preferences, and notification history; `audio/` stores active
source Ogg files; `export/DiscWorkshop.zip` is RSPM's watched contribution. Keep
`pending-import.json` and `export/rollback.zip` together if an operation is interrupted.

`upstream/` preserves the original fork's text sources at the commit recorded in
`UPSTREAM.md`. `src/main/java/com/urlcustomdiscs/workshop/` is the new runtime.
The original attribution and noncommercial license remain in `LICENSE.md` and the
plugin JAR. See `UPSTREAM.md` for provenance and local utility adaptations.
