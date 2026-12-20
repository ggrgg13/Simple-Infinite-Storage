# Questions and resolutions

**Status: planning freeze — no open questions remain.** Every question raised during the
architecture discussions has been answered by the maintainer, delegated, or resolved by
superseding the earlier proposal. This file is the index of those answers and the ADRs that
record them. New questions found during implementation are added here as open items with a
recommended default, then resolved into this table.

## Resolved

| Question | Answer | Deciding record |
|---|---|---|
| Q-01 amount ceiling | Signed 64-bit is sufficient; no arbitrary precision. Overflow refuses the excess, never wraps, truncates or deletes silently. | ADR-009, ADR-021 |
| Q-02 database vs RS-style persistence | A database is needed for reliable, scalable persistence; embedded SQLite in WAL mode, one per save. RS's logical abstraction is a model; its whole-map SavedData persistence is not enough for our requirements. Packaging/scale is validated by the storage spike before the engine depends on it. | ADR-005, ADR-006, SPD-01 |
| Q-03 durability timing | Delegated to the architect with the priority "do not lose items easily while keeping high I/O throughput". Default group commit with a small bounded unflushed window and full flush on clean save/shutdown; configurable strict synchronous zero-loss mode. Exact window/bounds set by measurement. | ADR-007 |
| Q-04 breaking, lost blocks, retention | Breaking in any mode including creative keeps the record; the dropped item carries the id. A fresh crafted block has no id; placing it generates one. Records are never automatically deleted. | ADR-010 |
| Q-05 crafting depth | Ghost 3×3 crafting grid in the terminal, recipe preview and craftable count, atomic single and bounded batch crafting with container remainders; no pattern auto-crafting. | ADR-012 |
| Q-06 automation-facing capability | Superseded and closed. No readable virtual-slot inventory is exposed to any other mod. Input is insert-only; output is active and selector-driven by our I/O block; only target acceptance is checked externally. | ADR-021, ADR-022 |
| Q-07 storage scope | One save, one database, shared across dimensions; never global across saves. | ADR-004 |
| Q-08 resources | Items only; no fluids, gases, energy or chemicals for now. | ADR-002 |
| Q-09 survival cost | As simple and cheap as possible; no power, upkeep or per-use cost; the recipe is the cost. | ADR-002 |
| Q-10 administration | List records with size, inspect, give a block for an existing id only, explicitly delete unneeded records; no automatic deletion. Exact rules accepted (see Q-15). | ADR-010 |
| Q-11 interface style | Interaction and search follow the familiar patterns of AE2 and Refined Storage; original implementation and assets only. No distance limit when opening or using the UI. | ADR-011, ADR-019, ADR-020 |
| Q-12 copying | Mechanisms: creative middle-click copies a bound block; survival crafts fresh unbound (no id) + bound into two bound blocks of the same id; fresh blocks get an id only when placed. **Config switch default: enabled.** Turning it off later leaves existing copies working and does not delete or split records. | ADR-010, ADR-016 |
| Q-13 I/O behaviour | Input unconditional and insert-only; overflow refused (equally O(1), destroys nothing). Output only by our I/O block using its selectors and checking only target acceptance. Speed adjustable, config maximum default unlimited; output loop bounded per tick by rate, target acceptance and internal work budget. Player terminal/crafting not throttled. | ADR-017, ADR-021, ADR-022 |
| Q-14 Extender conflicts | Only Extenders and I/O attached through them are prohibited, never main blocks. Connectivity is face adjacency only. Only loaded main blocks count: exactly one loaded main valid; zero or two-plus loaded invalid; unloaded mains ignored even when that makes the loaded one used. The resulting possible confusion is accepted as not the mod's responsibility. | ADR-018 |
| Q-15 admin command rules | Accepted recommendations: paginated `list` summaries with logical size estimate; admin `give` only existing id, never creates, placement still obeys copying switch; admin `delete` needs confirmation for non-empty and is refused for known-bound records unless forced with warning that blocks become invalid; never automatic; commands translated and namespaced. | ADR-010 |
| Q-16 first-version output selectors | Basic built-ins only: single exact type; all items; live item tag; explicit item/tag/type list with optional exclusions and simple amount conditions; basic AND/OR/NOT composites over item id, tag, exact type and amount thresholds. Deferred: arbitrary deep component predicates and Create-style filter conditions (later optional adapter). | ADR-022, AUT-04, AUT-05 |
| Q-17 input direction | First I/O version is push-only: automation pushes into the insert-only endpoint. Active auto-pull from a source inventory is deferred until later. | ADR-021 |
| Data structure and many-record bursts | Proposed logical schema and burst-placement analysis accepted as the implementation baseline (ADR-023, `STORAGE-ENGINE.md`). Physical tuning and measured budgets follow the spikes/benchmarks without changing the record-retention or no-chunk-data rules. | ADR-023, ENG-07 |
| Originality | Ideas may be borrowed; code, assets, text, recipes and distinctive layouts must not be copied. References stay outside the repo and are never bundled. | ADR-020 |

## Planning-freeze outcome

- Main block, I/O block and Extender requirements are fully decided at the behaviour level.
- All technical baselines needed to start are recorded; items intentionally deferred are named
  as deferred (deep component predicates, Create filter adapter, active auto-pull input).
- Unknowns that remain are **engineering facts to measure**, not choices waiting for the
  maintainer: SQLite packaging and throughput (SPD-01), identity encoding (SPD-02), insert-only
  handler behaviour with real pipes (SPD-03), output tick budget and scale numbers (ENG-06,
  AUT-06, HRD-01). Results are recorded in `PERFORMANCE.md`; if a result contradicts a baseline,
it becomes a new decision entry rather than a silent change.

## Open after first implementation (2026-12)

| Question | Finding | Proposed next step |
|---|---|---|
| Q-18 directory memory target | The measured 1M-type loaded directory is ~200.8 bytes/type (191.5 MiB incl. JVM/library baseline, 273 MiB disk for 128-byte keys). This is compact enough for a practical 1M-type record but above the planning note "roughly tens of bytes/type". Full key payloads and decoded stacks are not kept per entry; hot key bytes are capped at 4096. | Recommended: accept and document the measured ~1M-type supported scale for this version, then optimise the directory to primitive parallel arrays or a disk-backed index as a performance task if >1M or tighter heap is required. Not silently claimed solved; ENG-06 reports the gap. |
| Q-19 verification environments | Windows real installed-server run with only the built jar succeeded. The maintainer then provided the Prism `link test` instance and Windows test world: the rebuilt jar was loaded in the live graphical client and the terminal was exercised (open, focused search and filtering without blur, right-click clear, amount-on-icon display, take stack, take half, deposit all into an emptied cell, deposit one, pickup from a vanilla player slot, ghost add, one craft, persistence across restart). Linux runtime (planned via WSL later) and a real third-party pipe/logistics mod for AUT-06 are still absent; the live pass covered the terminal, not the I/O settings screen or a full manual checklist. | Need the maintainer/CI to run the packaged jar on Linux when WSL testing starts and provide at least one pinned 1.21.1 pipe mod (plus an optional modded storage target). No code change is pending for Windows packaging. |
| Q-20 third-party slot-interaction compatibility | Mouse Wheelie current releases are Fabric-only, so it cannot be loaded natively on NeoForge 1.21.1 without another compatibility layer. Mouse Wheelie and Mouse Tweaks source show both hook `AbstractContainerScreen`/`menu.slots`/`slotClicked`; ADR-026 now uses a real `AbstractContainerMenu` and slots, and the vanilla player-slot and storage-intent paths passed in the live client. No third-party gesture mod has actually been run against the new terminal yet. | Recommended: accept the vanilla container contract as the compatibility target; when Linux/WSL or a disposable copy of the instance is available, run a pinned native NeoForge 1.21.1 Mouse Tweaks (or Mouse Wheelie under an explicitly supported loader setup) and record scroll/drag/shift results. Do not claim Mouse Wheelie runtime compatibility until observed. |
| Q-21 block and terminal art direction | The terminal UI now follows a first draft aligned with the maintainer's direction: AE-like silhouette, original vanilla-palette container art, compact amount labels on icons, no blur. The three block textures are still the earlier dark neon placeholders, which contradicts the requested plain wooden chest/crafting-table look. Final palette, block silhouettes, whether I/O remains wooden with a metal accent, and how much of the vanilla texture grain to use need an explicit design discussion before replacing the block art. | Recommended: keep the vanilla grey container palette for the UI and move blocks to plain oak-like cabinetry with restrained functional accents (storage = chest body with a simple band; I/O = wooden housing with an iron port; Extender = plain wooden crate with a joinery mark). Discuss and confirm the visual brief before committing new block art; the I/O settings screen also still uses the old dark style and should move to the same vanilla palette in the next UI pass. |
