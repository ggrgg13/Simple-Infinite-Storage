# Open questions

Choices that need the maintainer's decision or a spike result before the corresponding part
of the plan can be frozen. Each has a **recommended default** first. Until one is accepted in
[`DECISIONS.md`](DECISIONS.md), the recommendation is a proposal, not a commitment.

None of these needs an answer before the first discussion; Q-01 to Q-06 shape the foundation
and should be settled before the phase that depends on them. Small defaults (Q-07, Q-09) can
be accepted as a batch if the maintainer has no preference.

---

## Q-01 · What does "unlimited" mean numerically?

**Recommended:** signed 64-bit amount per type; adding past the maximum is refused and the
excess returned. No configured capacity, no type limit.

- This is effectively unlimited in play (about 9.2×10^18 of one type) and is the order of
  magnitude AE2 and Refined Storage use. Cost per operation is constant regardless of amount.
- Alternative: arbitrary-precision integers. Mathematically without a ceiling, at the cost of
  a heavier numeric representation, slower arithmetic, and an even wider gap at every external
  boundary (which is 32-bit or 64-bit). Worth it only if the maintainer specifically wants to
  add past 64 bits.
- Related: items with a max stack size of 1 still have an amount independent of that size.

**Blocks:** engine core (ADR-009). **Decide by:** before storage-engine implementation.

## Q-02 · Which embedded persistence engine?

**Recommended:** SQLite in WAL mode, bundled through its JDBC driver, one database per save.

- It provides transactions, crash recovery, indexes and paging without inventing a file
  format. The cost is jar size, native-library packaging and a third-party dependency.
- Alternatives: a pure-Java embedded key-value/SQL engine (smaller or no natives, needs its
  own evaluation for durability and maturity); a custom append-only format (only if SQLite
  fails the spike).

**Blocks:** ADR-005. **Decided by:** the storage-engine spike, with measured packaging and
behaviour on Windows and Linux. Not to be chosen on paper alone.

## Q-03 · How durable must an accepted operation be before the caller returns?

**Recommended:** group commit by default. Operations apply in memory immediately and become
durable in batches; clean save and shutdown flush everything. A crash can lose only the last
unflushed batch, never committed data, and never produces a partial transaction. A strict
mode that commits synchronously before returning is available as a configuration option.

- Why not strict by default: an fsync per insert/extract on the server thread can turn
  automation bursts into tick spikes. Batching amortises it.
- Alternative: strict by default, optimise later. Choose this if "once the pipe reports the
  item moved, it must survive pulling the power cord" outweighs throughput.
- The maximum loss window and queue limit are set from the spike; "small" is not a number.

**Blocks:** ADR-007, persistence worker, reliability tests. **Decide by:** after the spike
shows real commit latency, before hardening.

## Q-04 · What exactly happens when the block is broken, moved or duplicated?

**Recommended:** storage record is independent of position; breaking drops the block item
carrying the record id; replacing it restores access. The record is never deleted while it
holds items. Binding is exclusive: a second active block cannot bind the same record, and an
attempt to place a copied bound item while the original is active is refused with a message.
An admin command can recover/rebind an orphaned record.

- Alternatives for the duplicate-active case: silently create a fresh empty record (safe but
  the copied item appears to lose its contents); allow a second block to share (rejected:
  two drivers of one store). For ordinary first placement of a fresh block, a new record.
- Also to decide: whether the block can be moved by pistons (recommended: no, to avoid
  block-entity move edge cases), and whether breaking an empty storage deletes its record
  immediately or leaves it for garbage collection.

**Blocks:** ADR-010, block lifecycle tests. **Decide by:** block implementation.

## Q-05 · How much of a "crafting table" is wanted?

**Recommended:** a crafting-table mode in the same interface, using a ghost 3×3 grid:
choose or let the game resolve a recipe from the server's recipe manager, preview the result
and how many crafts are possible, take one or shift-craft a batch. Ingredients come straight
from storage and consumption is atomic with producing the result. Vanilla and mod/datapack
crafting recipes; no pattern auto-crafting.

- Alternatives: a real 3×3 grid holding actual stacks (closer to vanilla behaviour, but items
  would leave the store into a temporary inventory that must be protected against crash and
  disconnect); or a full AE2-style auto-crafting system (a much larger project, separate
  decision).
- Sub-questions: should recipe book/JEI/EMI integration be in the first release; how to treat
  recipes requiring an item to remain in the grid (some modded recipes); whether batch
  crafting has a per-action cap (the UI should allow "as many as possible" without locking
  the tick).

**Blocks:** ADR-012, crafting milestone. **Decide by:** before crafting UI implementation.

## Q-06 · What are the exact semantics of the generic automation view?

**Recommended:** everything visible and extractable; a per-call stack never exceeds the
item's own maximum stack size; repeated calls move more; insertion is accepted through any
virtual slot and routed by the stack's identity; simulation is exact; slot identity is stable
at least for a server tick/view version. Exact 64-bit counts are available through the mod's
own API, and optional native AE2/RS adapters come after the core, not before it.

- Alternative boundary style: return a large int-saturated stack in one call, as AE2's
  comparable adapter does. Fewer calls for bulk extraction, but a stack larger than its max
  can surprise or void items in third-party pipes. The spike should test real automation to
  see which is safer in practice.
- Sub-questions: how slot indices behave when types are added/removed while a pipe is
  iterating; what a caller sees for an unresolvable (missing-mod) type; whether optional
  per-face filters are wanted at all.

**Blocks:** ADR-013, capability adapter. **Decide by:** external-automation spike.

## Q-07 · Is one save one database, shared across dimensions?

**Recommended:** yes. One database under the save root, one record per block, shared by
Overworld/Nether/End of that save. Records are addressed by id, not dimension.

- Alternative: one database per dimension. Slightly more isolation, but a storage moved across
  dimensions would need explicit migration, and backups are more fragmented.
- Either way, never global across saves.

**Blocks:** database location and lifecycle. **Decide by:** scaffolding/storage engine.

## Q-08 · Items only in the first version?

**Recommended:** yes — items only. Fluids, gases and energy each have different key types and
capability contracts (and some are mod-specific); adding them later is a schema/type extension,
not a rewrite, if the engine keeps resource kind separate from item identity.

- Alternative: design and ship fluid support in v1. Then the engine's key abstraction must be
  generic from day one and the scope grows substantially.

**Blocks:** scope only. **Decide by:** plan freeze.

## Q-09 · Any survival cost — power, upkeep or per-use fee?

**Recommended:** none in the first version. The recipe is the cost; the block is a
convenience storage analogous to a creative-level upgrade to a chest.

- Alternative: require FE or another energy source, with idle drain per stored type or
  per open. That adds an energy capability, a failure mode when power runs out (does storage
  become inaccessible?), and config questions. Only if the maintainer wants it for balance.

**Blocks:** scope only. **Decide by:** plan freeze.

## Q-10 · What administrative and recovery tooling is in scope?

**Recommended:** a read-only inspection command (list records, owner binding, type count,
total per type on request, integrity status) and a recovery/rebind command for orphaned
records, both permission-gated and server-side. Automatic backups are not built in v1; the
database lives in the save and is covered by whatever backs up the world. A manual export/import
is a later idea.

- Why: the architecture deliberately lets data outlive the block. Without a recovery path, a
  lost binding item or a creative-copied id is a support burden. Logs must not dump the
  inventory to chat or console.

**Blocks:** later hardening milestone. **Decide by:** before release, not before engine core.

## Q-11 · What does the interface look like in broad strokes?

**Recommended:** one terminal screen: searchable, sortable, paged item list with exact
amounts and icons; take/put interactions with the player inventory; a crafting toggle or tab
in the same screen. Opening shows a bounded page immediately; loading a very large cold
storage shows progress rather than freezing. All text translated in English and Chinese.

- Open details: default sort, whether amounts are shown abbreviated in the list with exact
  value on tooltip, quantity buttons, and whether crafting shares the screen or is a separate
  tab. These are for the UI milestone and do not change the architecture.

**Blocks:** UI milestone. **Decide by:** before UI implementation.
