# Open questions

Choices that still need the maintainer's decision or a spike result. Recommended defaults are
listed first; until accepted in [`DECISIONS.md`](DECISIONS.md) they are proposals. Questions
already answered in the design review are kept in the [resolved table](#resolved-in-the-design-review)
so their history and deciding ADRs are not lost.

---

## Still open

### Q-06 · Exact semantics of the automation-facing item-handler view (now on the I/O block)

**Status:** Open. The maintainer's reply about "referencing AE2/RS UI, interaction and search"
is recorded under Q-11 (interface). That is different from this question, which is about the
programmatic contract pipes and storage buses see at the I/O block. The earlier placement of
the capability on the main block is superseded: the view now exists only on the I/O block.

**Recommended:** everything stored and resolvable is visible and extractable; a per-call
returned stack never exceeds the item's own maximum stack size; repeated calls move more;
insertion is accepted through any virtual slot and routed by the stack's identity; simulation
is exact and consumes no rate allowance; slot identity is stable at least for a server tick /
view version. Exact 64-bit counts go through the mod's own long-aware API; native AE2/RS
adapters stay optional and parked.

- Alternative boundary style: return a large int-saturated stack in one call as AE2's
  comparable adapter does. Fewer calls for bulk extraction, but a stack larger than its max
  can surprise or void items in third-party pipes. The automation spike (SPD-03) should test
  both against real automation.
- Sub-questions: how slot indices behave when types are added/removed while a pipe iterates;
  what a caller sees for an unresolvable missing-mod type; how the I/O block's direction mode
  and rate allowance interact with `simulate` and with a caller retrying.

**Blocks:** ADR-013 boundary, I/O block capability. **Decide by:** after SPD-03 evidence.

---

### Q-12 · How does a player create a copy, and what is the config default?

**Status:** Open. Copying itself is accepted (ADR-016); the trigger and default are not.

**Recommended:** a creative-mode pick-block on an existing bound block yields a block item
carrying the same record id, and only when the copying config is enabled. In survival the copy
is obtainable only through the existing-id give command (administrator tooling). The switch
defaults to **off**, so ordinary gameplay keeps exclusive binding until the pack author turns
copying on; a server can enable it deliberately. Turning it off later stops new copies but
keeps existing ones working.

- Alternatives: switch defaults to on; copying through the terminal UI (a "copy block" button
  producing an item) available to survival players when enabled; a crafting recipe involving
  a bound block. Each has different duplication and balance implications.
- To confirm: should the give-existing-id command also be refused while the switch is off and
  the record is already active, or should it be able to recover by producing a copy regardless
  (recommended: command can always give a block for an unbound/existing id; if copying is off
  and the record is active, the item still cannot be placed, so it does not bypass exclusive
  binding).

**Blocks:** ADR-016 mechanics. **Decide before:** record/copying milestone (REC-04). Not needed for the storage engine.

---

### Q-13 · I/O block behaviour: passive port, active transfers, direction and speed details

**Status:** Open. The requirements "one bidirectional I/O block, speed adjustable, config
maximum default unlimited" are accepted (ADR-017). These details are not.

**Recommended design:**

- **Passive capability is the core.** Pipes/hoppers push into and pull out of the I/O block
  through the standard item handler. Both directions work on the same block. Optional per-face
  direction restriction is not needed in v1; a block-level setting input / output / both,
  default **both**, is enough.
- **Active push/pull is optional, not in the first I/O cut** unless the maintainer wants the
  block to move items on its own without an external pipe. Some players expect an importer/
  exporter behaviour (RS-style) from the speed setting; others only need a capability
  endpoint. Recommend adding an active mode later as a setting on the same block if wanted.
- **Speed = items per tick, separately adjustable for input and output**, each defaulting to
  unlimited and each capped by a server config maximum (default unlimited). A per-block GUI
  sets its values; `0` pauses that direction. The allowance refills each tick and does not
  bank. A blocked direction does not starve the other.
- **Passive calls are throttled by the same allowance.** An insert accepts at most the
  remaining input allowance and returns the rest; an extract yields at most the remaining
  output allowance. `simulate` consumes nothing. Unlimited removes the throttle entirely.
- **Unlimited is logical.** One engine count update can move up to the 64-bit amount; a
  standard capability call is still bounded by the int/stack contract and the item's max stack
  size. Active transfer to a chest is bounded by the chest and by stack size per operation. We
  will not loop 9.2×10^18 times in a tick.
- **Player terminal transfers and crafting are not subject to this automation rate.** They
  are manual actions and already batch in the UI. Config controls the global cap (and later
  the copying switch); per-block speeds are data on the I/O block, not items.

**Questions for the maintainer:** (1) is a passive capability port enough for the first I/O
version, or do you require active pull/push as well? (2) should input and output have separate
limits as recommended, or one shared limit? (3) is items-per-tick the right unit? The
recommended defaults can simply be accepted as a batch.

**Blocks:** ADR-017 implementation. **Decide before:** I/O milestone (AUT items). Not before the main block.

---

### Q-14 · Structure topology and what exactly becomes invalid on conflict

**Status:** Open. "Extender connects to main, acts as its extension; a structure touching two
mains is invalid" is accepted (ADR-018). Connectivity and invalidity scope are not specified.

**Recommended:**

- **Connectivity is face adjacency.** An Extender connects to a main or another Extender
  sharing a face; diagonal/corner contact does not connect. I/O blocks likewise attach through
  a shared face with a main or a valid Extender.
- **Validity:** a connected component of main+Extender blocks containing exactly one physical
  main block is valid. Two or more mains anywhere in the component — even if they are copies
  of the same record — invalidate the Extender structure. Zero mains means dormant Extenders.
- **On conflict, Extenders and any I/O attached through them are inert**, but each main block
  remains usable at its own position (the terminal at the main still works, and an I/O block
  touching that main directly still works). A misplaced Extender must not confiscate access
  to two existing storages. The stricter reading — disabling both mains too — is the
  alternative; "structure invalid" could be read that way, so it needs the maintainer's call.
- **An I/O block attaches to one structure only.** If it is face-adjacent to Extenders/mains
  belonging to two different structures, it is invalid/inert as well (same ambiguity rule),
  unless the maintainer prefers a per-face selection UI. Recommended: invalid, no guessing.
  If all adjacent blocks belong to one valid structure, it is fine even when it touches
  several blocks of that same structure.
- **An I/O block cannot bridge two mains itself** (touching two separate main blocks directly
  makes it ambiguous). It never becomes a connection edge between storages.
- Structure change is event-driven and cached; no per-tick scan. I/O on a structure that turns
  invalid stops transferring (remainders returned, extraction yields nothing) until valid
  again. UI at an Extender of an invalid structure shows "structure invalid" rather than
  silently choosing a main.

**Blocks:** ADR-018 mechanics, Extender milestone (EXT items). **Decide before:** Extender
implementation, after main and I/O are verified.

---

### Q-15 · Confirmation rules for deleting records and giving blocks

**Status:** Open, low priority (administrative tooling). The existence of list/inspect,
give-existing-id and explicit delete is accepted (ADR-010).

**Recommended:**

- `list` shows each record id, type count, stored bytes attributable to it, whether it is
  currently bound and to how many known block references. No item lists in chat.
- `give <player> <id>` requires administrator permission, refuses unknown ids, never creates
  a record, and produces a block item for that id. It works even when no block currently
  binds the record (the recovery use case). Placement still obeys the copying switch.
- `delete <id>` requires administrator permission and an explicit confirmation argument for a
  non-empty record; if blocks still bind it, refuse unless a force argument is given, with a
  warning that those blocks will become invalid. It never runs automatically. Deleting frees
  logical records; physical database file size may shrink only after SQLite maintenance.
- Commands should be namespaced under the mod (exact names at implementation), translated in
  both languages, and never print the whole inventory.

**Blocks:** not blocking engine or main block work; needed before REC-01..03 are complete.
Any disagreement can be raised when those items are implemented.

---

## Resolved in the design review

| Question | Answer | Deciding record |
|---|---|---|
| Q-01 amount ceiling | Signed 64-bit is sufficient; no arbitrary precision. Overflow refused, never wraps. | ADR-009 |
| Q-02 database vs RS-style persistence | A database is needed for reliable, scalable persistence; SQLite WAL embedded per save. RS's logical abstraction is enough as a model, its whole-map SavedData persistence is not. Packaging/benchmark spike still gates implementation. | ADR-005, ADR-006 |
| Q-03 durability timing | Maintainer delegated the timing choice: prioritise not losing items while keeping high I/O throughput. Default group commit with a small bounded loss window and clean-save flush; strict synchronous zero-loss option available. | ADR-007 |
| Q-04 block break / copy / lost binding | Breaking in any mode including creative keeps the record; block item carries id. Give command only for existing ids. Records never auto-deleted. Copying the same record to multiple locations is supported behind a config switch. | ADR-010, ADR-016 |
| Q-05 crafting depth | Follow recommendation: ghost 3×3 crafting grid, preview, atomic single and bounded batch crafting with remainders; no pattern auto-crafting. | ADR-012 |
| Q-07 storage scope | One save, one database, shared across dimensions; never global across saves. | ADR-004 |
| Q-08 resources | Items only; no fluids/gases/energy for now. | ADR-002 |
| Q-09 survival cost | As simple and cheap as possible; no power/upkeep/per-use cost; the recipe is the cost. | ADR-002 |
| Q-10 administration | Commands list records and their data size; inspect; give existing id; explicitly delete unneeded records. No automatic deletion. | ADR-010, Q-15 |
| Q-11 interface style | Interaction and search follow the patterns players know from AE2 and Refined Storage; original implementation and assets only. Remote opening must work with no distance limit. | ADR-011, ADR-019, ADR-020 |
| Automation location (new) | Main block exposes no automation item handler. A dedicated bidirectional I/O block is the sole gateway, adjustable speed with configurable maximum defaulting to unlimited. | ADR-013, ADR-017 |
| Extender structure (new) | Extenders connect to one main, proxy interaction and I/O attachment; a structure touching two mains is invalid. Delivered after the main block is verified. | ADR-018 |
| Originality (new) | Borrow ideas only; never copy code, assets, text, recipes or distinctive layouts. | ADR-020, AGENTS.md |
