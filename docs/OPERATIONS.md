# Operating and recovering a save

This is the administrator-facing facts sheet promised by HRD-04. It describes implemented
behaviour and rehearsed recovery steps; the repository-root README remains the maintainer's
public storefront.

## Requirements and build

- Minecraft 1.21.1, NeoForge 21.1.249, Java 21. Build with the committed wrapper via
  `mc_gradle build`; `runData` regenerates resources; `engineBench` reproduces measurements.
- The release jar bundles `sqlite-jdbc:3.55.0.0` through Jar-in-Jar. Windows real installed
  server startup is verified; Linux execution is still an open verification item (Q-19).
- **Releasing a new mod version:** edit only `mod_version` in `gradle.properties`, then run
  `build`. That value drives the release jar filename and manifest, plus the embedded
  `META-INF/neoforge.mods.toml` version shown by NeoForge; `verifyModVersion` fails `check`/`build`
  if any of those disagree. Do not edit the version in generated metadata. Minecraft/NeoForge/
  SQLite dependency versions and database/settings/canonical-key format versions are separate
  and must not be changed by a mod release bump. See ADR-034.

## Configuration

The generated file is `config/simple_infinite_storage-common.toml`:

| Key | Default | Meaning |
|---|---|---|
| `storage.copyingEnabled` | `true` | Enables creative pick-block copies and the survival fresh+bound → two bound recipe. Disabling refuses new copies/placements of an already-bound item while leaving existing copies and records untouched. Placement refuses without consuming the item. |
| `storage.strictDurability` | `false` | When `true`, each operation waits for its durable SQLite commit before being acknowledged (measured ~3.45 ms/op here, zero acknowledged-loss window). When `false`, operations apply in memory and group commit flushes at tick end and before chunk data is written. |
| `automation.maxOutputSpeed` | `-1` | Config ceiling for per-port output items/tick; `-1` means no config ceiling. |
| `automation.maxSearchableTypes` | `10000` | Historical key name. Maximum distinct stored types in one record for the direct item inventory exposed by main storage blocks and valid Extenders. At the limit existing types remain usable but a new type is refused; above it the direct inventory exposes zero slots until the count drops back. Does not restrict the I/O block. `-1` disables the limit. |

Changing config never deletes, splits or migrates records. The copying switch is read at
placement/copy time; existing copies continue to work after it is disabled.
The type limit is read on each direct-inventory operation; a reloaded/changed value applies
without migrating or re-saving records or ports. It counts distinct stored types (item plus
components), not total item units, and `10000` itself is still allowed. At the inclusive
ceiling existing types can still be read, topped up and extracted through main/Extender, but
inserting a new identity is refused. If another path raises the count above the limit, the
direct inventory is unavailable until other permitted operations bring the count back to the
limit. The dedicated I/O block's input and output are never restricted by this value, and the
player terminal, crafting, JEI and admin commands are also unaffected.

## Database location, schema and backup

- One database per save: `<world root>/simple_infinite_storage/storage.db`, alongside that
  save's own data, shared by all dimensions of that save. It is never global across saves.
- SQLite WAL mode; `storage.db-wal` and `storage.db-shm` are transient companions while running.
- Schema version 1, stored in the `meta` table. Opening a newer schema is refused without
  modification. Migrations are intended to run transactionally; only schema 1 exists today.
- `PRAGMA quick_check` runs on open. A corrupt or unsupported database leaves storage
  unavailable; the mod never falls back to chunk or item NBT.

**Offline backup (rehearsed by test):** stop the server/world cleanly. Clean close checkpoints
and truncates the WAL, so copying `storage.db` alone is complete. Copying the whole
`simple_infinite_storage` folder is also safe. The backup can be restored into a different
save or absolute directory and reopened with identical item amounts and binding metadata.

**Restore:** stop the server, replace the save's `simple_infinite_storage` folder with the
backup, then start. Do not copy only the main file while a process is writing and expect a
consistent point-in-time snapshot; no live online-backup command is implemented. A clean
shutdown or stopped-folder copy is the supported procedure.

## Commands and permissions

Root `/simpleinfinistorage`, alias `/sis`; all require permission level 2 (admin).

| Command | Behaviour |
|---|---|
| `list [page]` | Page size 8. Shows total, then id, stored type count, logical size estimate (key bytes + row overhead) and known binding count. Never prints the inventory. |
| `inspect <id> [item]` | Record summary plus, optionally, exact stored amount of a default-component item id such as `minecraft:diamond`. Does not dump other types. |
| `give <player> <id>` | Produces one block bound to an existing id only. Unknown/malformed ids are refused and never create a record. The item lands in the player inventory or drops if full. Placement still obeys the copying switch. |
| `delete <id>` | Refuses a non-empty record until `confirm` is appended; refuses a known-bound record until `force` is appended. Both may be supplied in either order. Force warns that bound blocks become invalid rather than rebound. Deletes entries, bindings and the record row atomically; key dictionary rows are retained so durable selector ids never alias a new type. SQLite reuses pages; immediate file shrinkage is not promised. |

There is no automatic record deletion, including for empty, broken, lost, unloaded or failed
records. There is no whole-inventory chat/log dump. Logical sizes are estimates, not exact
per-record SQLite page attribution.

## I/O port settings

Right-click an I/O block to edit its database-backed settings. The block entity stores only a
16-byte port id. Current settings version 4 (ADR-028/029/030/031): six per-face endpoints with
independent input/output switches and visual classification, port output speed and whole-port
output frequency, and a whole-port redstone mode. Fresh ports default to all face masters on,
input on, output off, empty classification, output speed `-1`, output frequency `1` tick, and
redstone mode **No effect**; versions 1-3 migrate with the old behaviour and frequency 1.
On means a redstone signal forces every face master on and no signal forces the port off; Off
means a signal forces the port off and no signal forces all face masters on; No effect ignores
the signal and uses each face's master. The override is global for both input and output, but
a face's own Accept input / Enable output switch still applies. The left-column redstone
button cycles and the square floppy button saves. In the lower-right column, Output speed is
items per active output tick for each output face (`-1` unlimited, still bounded by the
stricter config ceiling and internal work budget); Frequency is the number of ticks between
whole-port output passes (`1` = every tick, `20` = once per second). Invalid numbers show a
red notice and are not sent. Earlier single-face documentation below is historical.

- Input capability has one placeholder slot that always reports empty; extraction always
  returns empty. Input accepts any offered stack under its exact identity on an enabled face,
  limited only by 64-bit headroom and honest readiness; passive input has no rate allowance.
  Refused parts stay with the caller.
- Output is active and selector-driven. The configured target face must point at an adjacent
  block exposing a standard item handler; only concrete stack insertion is attempted on it.
  Storage is decremented for accepted delivery and any unaccepted remainder is returned.
  If the engine temporarily refuses that refund, it is queued in memory and retried each tick;
  output pauses while any refund is pending, without blocking input or the terminal. A target
  that throws after partial acceptance is reconciled from its readable slot counts before the
  remainder is refunded (ADR-044).
- **Direct exact output path (ADR-035, retained by ADR-039).** A migrated exact stored-type
  output and a whitelist
  ghost row with both component and durability matching enabled are direct exact extractions:
  their canonical identities are looked up without enumerating stored types. Any text search
  (`*`, `#tag`, `@modid`), inexact ghost matching or other rule requiring content search uses
  the bounded fair cursor below, at every record size. The I/O block is never paused by
  `automation.maxSearchableTypes`. Blacklist ghosts may still veto direct candidates, and the
  first cold exact key may need a tick or more to load.
- Built-in selector kinds (JSON `"kind"`): `all`, `item` (`id`), `tag` (`id` item tag),
  `type` (`keyId` durable exact stored type), `amount` (`op` = gte/gt/lte/lt/eq, `value`),
  `list` (`include`/`exclude` arrays of `item`/`tag`/`type` patterns and optional
  `minAmount`/`maxAmount`), and composites `and`/`or` (`children`) / `not` (`child`).
  Definitions are bounded at depth 24, 512 nodes, 2048 patterns and 256 KiB JSON. Unknown,
  malformed or too-deep definitions are rejected; an invalid stored row leaves that port inert
  and logs an error instead of crashing or deleting data.
- Per-port tick budgets: up to 256 directory candidates examined, 16 target offers, 256 target
  slots per offer. Refusing targets trigger exponential backoff. Tags resolve live each tick.

## Direct inventory on main blocks and Extenders

Main blocks and valid Extenders expose NeoForge's standard `IItemHandler` capability on every
face while the bound record is ready and its type count is at or below
`automation.maxSearchableTypes`. Unbound mains, invalid Extenders and unavailable records
expose zero slots. An Extender resolves the unique loaded main of its component on each
operation, so breaking it, a conflicting second loaded main, or a topology change is reflected
in the same cached handler reference.

The facade has one virtual slot per stored type in current directory order plus one trailing
empty insertion slot. A stored slot shows an exact representative stack with count saturated
at `Integer.MAX_VALUE`, and `getSlotLimit` reports the same saturated ceiling. This is the
wide-count form explicitly permitted by `IItemHandler` for reading; it lets display consumers
show 65 or 128 units instead of one stack. Insertion into any valid slot
routes the offered stack's complete identity to the engine; `extractItem` still yields at
most one normal maximum stack per call. Repeated calls drain large amounts without wrapping a
signed 64-bit amount into an `int`, and the terminal continues to show exact long amounts.

Directory order means insertion order of key ids since load, with O(1) swap-with-last
compaction when a type reaches zero; a database reload restores ascending key-id order. A
vanilla hopper pulling from the main block or an Extender scans virtual slots from 0 upward,
so it continuously drains the earliest type (one unit per hopper pull) rather than rotating
fairly; emptying that type may expose the swapped-in last type, and a reload may change the
next type again. Terminal sort settings do not reorder the hopper-facing slots. This is an
ordering/fairness effect only, not an item-loss or duplication path. Use the dedicated I/O
block's output when fair selector-driven rotation is required.

To make post-restart synchronous reads work, eligible records are proactively warmed when a
main binds/loads. Decoded representative stacks live in a volatile access-ordered projection
capped at **16,384 identities per server service**, read in database batches of at most 512
off-thread. The projection is not saved, is not authoritative and is cleared at stop. Records
above the configured exposure limit are not warmed; records above the projection bound or a
cold key still in flight fall back to lazy prefetch and may briefly read empty. The engine's
4096-entry hot-key cache and its measured baseline are unchanged. This read model addresses
first-scan emptiness and wide display counts only and adds no Create-specific adapter. A live
test on the installed Create 6.0.10 showed Stock Ticker reading the storage with no
64-per-slot cap observed in this setup; an earlier inference from upstream issues that Create
would still cap at 64 was not reproduced.

Jade needs one additional capability rule (ADR-041). It checks on the client whether a block
has an item-handler capability before requesting server inventory data. A client-level query
for a main block or Extender therefore returns a shared discovery probe with **zero slots**,
empty reads, and no insertion/extraction; it is only a presence marker and loads no record.
The real inventory is still read by the server-side view and the projection above. Jade's
server data provider can then receive the same slots and stacks from a main block or any
valid Extender; unbound mains and invalid Extenders still produce no items. The probe performs
no storage access and adds no per-block inventory copy.

- At `typeCount == limit`, reads, top-ups of existing identities and extractions still work;
  inserting a new identity is refused with the whole stack returned.
- If terminal/crafting, I/O input, an admin command or another path raises the count above the
  limit, every direct-handler read/simulation/insertion/extraction is refused (zero slots).
  The direct handler recovers when another permitted path lowers the count back to the limit.
- `-1` removes the ceiling completely. A value of `0` permits no new type through the direct
  facade.
- The I/O block's insert-only input and active output are independent of this section and work
  at any type count. Vanilla hopper insertion through an Extender and hopper extraction from a
  main block are verified in the embedded-server tests; other pipe/logistics mods remain
  unverified on a live server.

### How Extenders extend the exposed inventory

Extenders are a logical proxy over a face-connected component, not a physically formed
multiblock. A component with exactly one loaded main is valid; every Extender in it resolves
that main and its record id on each operation. All faces of the main and every valid Extender
expose the same virtual inventory backed by the one engine record and the service-wide decoded
projection. Handlers are small per-query views; adding Extenders does not load the storage or
its type list again per block. Structure resolution is cached per dimension and invalidated
on placement/removal; a second loaded main invalidates all Extender proxies in the component.
If a future design needs fixed shape constraints or multiple controller ports, that would be
a separate multiblock feature; no such formation state is required for the current access
extension.

Extenders also carry an empty marker block entity (ADR-042) for third-party discovery filters
that require a target block entity before querying capabilities, such as Create 6.0.10's
Packager. It stores no NBT, record id, items, engine or projection reference and loads no
storage. Existing Extenders in saved worlds receive the marker when their block entity is
created; breaking or replacing an Extender still never touches stored records.

## Extender and terminal behaviour

Extenders connect by faces to Extenders/mains. Only loaded mains count: exactly one loaded
main in a component makes all Extenders in it valid proxies; zero or two-plus make them
invalid. A main is never disabled by an Extender conflict. An I/O block touching two distinct
structures or an invalid Extender is inert. An I/O block touching multiple blocks of the same
valid structure is fine. Breaking an Extender only changes topology and drops an ordinary
Extender item.

Right-clicking a main or valid Extender opens a terminal with no distance or dimension gate.
The server validates the player/session, live binding (when the target chunk is loaded),
record readiness and every intent. Unloaded target chunks do not fail by distance; loading
state and unavailable/deleted states are shown honestly. Pages hold at most 45 rows; queries
read canonical keys in 128-key asynchronous chunks. Ghost crafting uses the live recipe manager;
recipes needing a real catalyst in the grid are reported unsupported. Container remainders
return to storage; results are delivered to the player inventory.

An open terminal follows external writers such as the I/O block automatically (ADR-043). For
amount-only changes in name/item-id-sorted views, the server pushes changed counts for the
visible rows at most once per server tick and the client redraws on its next frame. New/removed
types, amount-sorted views and unavailable/deleted records use bounded full queries, never
cancelling an in-flight scan and starting at most once per two ticks per session. The patch
contains no item stacks and does not change click routing; counts remain server-authoritative.

Terminal controls (vanilla container screen, ADR-026):

> **Superseded in part by ADR-027 (current build):** storage is now a responsive 1–12-row
> viewport navigated by whole rows with the mouse wheel over the scrollbar or the draggable
> scrollbar (no pages); crafting is a real vanilla 3×3 grid/result (no ghost hints or craftable
> caption). Square `C` and `R` buttons beside the result clear the grid and toggle crafting
> auto-refill; closing returns grid items to storage, then falls back to player
> inventory/drop. The older paging/ghost details below are kept only as history.

- Left-click a stored type with an empty hand to put up to one max stack on the cursor;
  right-click to take half of the available stack, rounded up. Right-click again on storage
  with that held stack to deposit one; left-click to deposit the whole held stack. Deposits
  work on any storage cell including empty ones, so a freed final row can receive items.
- Shift-left-click a stored type to move up to one stack directly into your inventory.
  Shift-left-click a player inventory stack to deposit that stack.
- Middle-click/pick-item over a stored type adds it to the ghost grid. Click a ghost cell to
  clear it, or use "Clear grid". Left-click the preview result to craft once; shift-left-click
  starts the bounded batch; right-click cancels it. Container results come back to storage and
  products go to the player inventory.
- The search box is focused on open. Right-click clears it; Enter releases focus. Sorting is
  on the left rail (name, amount, item ID); clicking the active sort again reverses direction.
  The rail's `<`/`>` buttons and the mouse wheel over the grid change pages.
- Player inventory slots use vanilla pickup/split/swap/drop/drag. Number keys, Q and other
  non-listed gestures on storage rows are intentionally ignored, matching AE2's network slots.

### Optional recipe viewers

The terminal's real crafting grid accepts recipe transfer from JEI `19.76.1.484`, EMI
`1.1.22+1.21.1` (built against its API artifact), and REI `16.0.729`. Each is an optional
`compileOnly` integration; none is bundled or required, and the mod works with any one viewer
or none. All three send only the terminal session id and recipe id to the same server-side
planner, so player inventory priority, plain-before-special storage supply, cold-key waiting,
the 1024 stored-variant bound and real-grid crafting are identical across viewers. Missing
ingredients leave cells empty, and the button remains usable for partial filling. EMI/REI
integration handles the explicit fill button for vanilla crafting recipes; instantaneous
craft-from-sidebar semantics and recipe-book automation are not implemented. JEI additionally
keeps its optional I/O ghost-drag source. Official NEI has no NeoForge 1.21.1 release; no
dedicated adapter is shipped for legacy NEI or third-party rewrites.

## Recipe tags

Every shaped recipe ingredient is a tag (ADR-025): `c:chests`,
`c:player_workstations/crafting_tables`, `c:ingots/iron`, plus the owned
tags `simple_infinite_storage:hoppers` (default: `minecraft:hopper`) and
`simple_infinite_storage:storage_blocks` (default: our storage block). Add to the owned tags
in a datapack or mod to use another mod's equivalent item; add to the conventional `c:` tags
for chests, workstations or ingots. Extender is a ring of planks in the corners and iron ingots
on the four edges around a crafting table, yielding 8. I/O Port is the same wooden frame around
a hopper, yielding 1. Both use `minecraft:planks`, `c:ingots/iron` and either the crafting-table
or owned hopper tag; neither consumes a storage block (ADR-031). The copy recipe is a special
recipe and is not part of this tag list.

## Supported scale and known limits

- Measured and supported in this baseline: one loaded record with 1,000,000 distinct 128-byte
  types at ~200.8 bytes/type heap and ~273 MiB disk; cold reload 0.851 s; see
  [`PERFORMANCE.md`](PERFORMANCE.md) for hardware and all raw rows. 10M types and live-server
  tick percentiles are not yet measured.
- Planning hoped for tens of bytes/type; measured is ~200 bytes/type. Q-18 tracks whether to
  optimise the directory or accept this supported scale for the release.
- Amounts per type are signed 64-bit; overflow refuses the excess, never wraps or deletes.
- Third-party pipe/logistics compatibility and Linux real-jar execution remain unverified
  (Q-19). Vanilla hopper push, vanilla hopper pull through the direct inventory and chest
  output through the I/O block are verified on the embedded server.
- The terminal runs on a real vanilla menu; the main take/deposit/craft paths were exercised
  in the graphical Prism client on Windows (2026-12). Mouse Wheelie is Fabric-only on its
  pinned line; a native NeoForge slot-interaction mod has not yet been run against it (Q-20).
