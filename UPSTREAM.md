# Source provenance

Based on https://github.com/toren-clarkson/URLCustomDiscs at commit
`49a727050bb2894863f96ded0310980cc084e17d` (upstream author: Théo DAL GOBBO).
The original Java sources, build file, descriptor, and documentation are preserved
under `upstream/` for migration/reference. Binary releases and media are omitted.

The Paper 26.3 workshop runtime replaces the old command-centric entry point and
remote API with persistent player slots, survival menus, local conversion, and an
integration with unmodified MagmaGuy/ResourcePackManager. The original license
remains in `LICENSE.md`. Modifications: Toren Clarkson's disc-workshop project.

The automatic tool installer and bounded conversion/cookie utilities were adapted
from this workspace's existing Custom Music Discs implementation. That separate
project has not been modified.

ResourcePackManager is an external dependency, not bundled or modified. Its API
and current implementation were reviewed at https://github.com/MagmaGuy/ResourcePackManager.
