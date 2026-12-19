# Open questions

Choices that still need the maintainer's decision or a spike result. Recommended defaults are
listed first; until accepted in [`DECISIONS.md`](DECISIONS.md) they are proposals. Questions
answered in either design review are in the [resolved table](#resolved-in-the-design-reviews)
with the deciding ADRs. The second review resolved Q-06, Q-13 and Q-14 and left only small
details plus two new design questions for the I/O milestone.

---

## Still open

### Q-12 · What is the copying config switch's default value?

**Status:** Mechanisms are accepted and decided (ADR-016): creative pick-block copies a bound
block; survival crafts a fresh unbound block with a bound block into two bound blocks of the
same id; a fresh block has no id until placed; the config switch governs both. Only the
default value (and final config name) remains.

**Recommended:** switch **enabled by default**. Survival copying is a requested feature, so it
should work out of the box; servers wanting strict unique binding can switch it off. When the
switch is off, the survival copy recipe is unavailable (no item is consumed or voided by a
disabled recipe), creative pick-block gives no bound copy, and placing a copied id-bearing item
while another block binds the record is refused visibly with the item left in hand.

- Alternative: switch off by default, opting in per save/pack. Then survival copying only works
  after enabling it.
- Turning the switch off later never breaks or splits existing copies.

**Blocks:** REC-04 behaviour only. **Decide before:** copying milestone; can be changed by a
one-line config default later if the maintainer changes their mind.

---

### Q-15 · Confirmation rules for deleting records and giving blocks

**Status:** Open, low priority (administrative tooling). Existence of list/inspect, give
existing id, and explicit delete is accepted (ADR-010); exact UX not.

**Recommended:**

- `list` shows each record id, type count, logical data size attributable to it, and best-effort
  binding count (loaded/known references). No item lists in chat; paginated.
- `give <player> <id>` requires administrator permission, refuses unknown ids, never creates a
  record, and produces a block item for that existing id. It does not need the record to be
  currently bound (recovery use case). Placement still obeys the copying switch: with copying
  off and the record already active, the item cannot be placed; the command is not a bypass.
- `delete <id>` requires administrator permission; non-empty requires explicit confirmation;
  a record with known bound blocks is refused unless forced, with warning that those blocks
  become invalid. Never automatic.
- Size is reported as a logical estimate (key bytes plus entry rows plus a share of overhead);
  physical SQLite page size is not exactly attributable per record. Shrinking the file is
  optional off-thread maintenance.
- Commands namespaced under the mod with final names at implementation, translated in both
  languages, never printing whole inventories.

**Blocks:** not blocking engine or main block work; needed before REC-01..03 complete.

---

### Q-16 · Output selector model: exact semantics, combinations and Create filters

**Status:** Open design question for the I/O milestone. Which selector kinds are wanted is
accepted (ADR-022): single item, all items, by tag, by list, more complex filters, and later
Create-style filtering conditions. Their exact semantics and first-version coverage are not
yet fixed.

**Recommended model to discuss:**

- **One versioned selector per output port, extensible by kind.** Kinds:
  1. `single exact type` — one stored type including its components, e.g. one specific enchanted
     book, not every book of that item id.
  2. `all` — every stored, resolvable type is eligible; fair rotation, no fixed promise of
     lexical order.
  3. `item tag` — resolve the tag against live game item tags; every stored type whose item id
     is in the tag is eligible, regardless of components. Tag reloads (datapack/mod changes)
     invalidate candidate caches; they do not move or delete items.
  4. `item list` — an explicit list. Recommended default: entries name item ids (so all
     component variants of that item are eligible), with an optional exact-component entry
     where the user wants one specific type. Optionally a blacklist or simple amount conditions.
  5. `composite` — AND / OR / NOT over conditions such as item id, tag, exact type, component
     predicate and amount threshold. An arbitrary component predicate may cost O(N) and must
     run incrementally under the tick budget (ADR-022).
  6. `Create-style filter` — later optional adapter that interprets Create's filter conditions
     inside our selector model; only available when Create is installed. The exact set of
     filter items/conditions must be verified against the pinned Create source first; no
     implementation is copied.
- **Output behaviour for eligible types:** in each tick, the I/O block offers stacks of
  eligible types to the target until the output speed allowance, target acceptance or internal
  tick work budget stops it; the cursor rotates fairly. If a target refuses a type because it
  is full, the I/O backs off; it does not delete items or charge them as output. Whether a
  selector should also carry per-type amount limits or ratios is not required for v1; "output
  this type at most X per tick" can be added as a later condition if wanted.
- **One selector per I/O block** is the simple first version. Multiple output rules with
  different priorities/faces can be a later extension; the stored definition is versioned to
  allow it.
- **Create filters** are explicitly a later step after built-in selectors and the optional
  bridge is verified; do not block first I/O functionality on Create being installed.

**Questions for the maintainer:** which kinds must be in the very first I/O release (all
built-ins 1–5, or start with 1–4 and a simpler composite)? Should list entries mean item ids by
default with exact component variants as a special case? Any concrete Create filter behaviour
you specifically rely on today that we should prioritise when studying it? The recommended
model can be accepted as a batch.

**Blocks:** AUT selector items; not the storage engine or main block (item-id grouping is built
anyway for filters).

---

### Q-17 · Input: only push into the I/O block, or also active auto-pull from a source?

**Status:** Open, I/O milestone. Unconditional insertion and insert-only external behaviour are
accepted (ADR-021). It is clear external automation can push items in. Whether the I/O block
itself must also pull from an adjacent inventory on its tick is not stated.

**Recommended:** first I/O version implements the **insert-only endpoint**: pipes/hoppers push
into it, no content exposure. Add an optional **auto-pull mode** later on the same block if the
maintainer wants hopper-like behaviour without an external pushing pipe. Active pull reads the
*source* inventory's slots (not our storage) and inserts what it receives unconditionally under
the same input speed allowance and tick work budget; it stops when the source refuses or the
budget is spent. It never deletes overflow; excess returns to the source if possible.

**Blocks:** AUT-02 scope. Not blocking the main block; can be decided with Q-16 when the I/O
milestone begins.

---

## Resolved in the design reviews

| Question | Answer | Deciding record |
|---|---|---|
| Q-01 amount ceiling | Signed 64-bit is sufficient; no arbitrary precision. Overflow refused, never wraps or deletes silently. | ADR-009, ADR-021 |
| Q-02 database vs RS-style persistence | A database is needed for reliable, scalable persistence; SQLite WAL embedded per save. RS's logical abstraction is enough as a model, its whole-map SavedData persistence is not. Packaging/benchmark spike still gates implementation. | ADR-005, ADR-006 |
| Q-03 durability timing | Delegated timing choice: prioritise not losing items while keeping high I/O throughput. Default group commit with small bounded loss window and clean-save flush; strict synchronous zero-loss option available. | ADR-007 |
| Q-04 block break / lost binding | Breaking in any mode including creative keeps the record; block item carries id. Fresh crafted block has no id until placed. Give command only for existing ids. Records never auto-deleted. | ADR-010 |
| Q-05 crafting depth | Ghost 3×3 crafting grid, preview, atomic single and bounded batch crafting with remainders; no pattern auto-crafting. | ADR-012 |
| Q-06 automation-facing capability view | **Superseded/resolved.** No readable virtual-slot inventory is exposed to other mods at all. Input is insert-only; output is active by our I/O block with our selectors; only target acceptance is checked externally. | ADR-021, ADR-022 |
| Q-07 storage scope | One save, one database, shared across dimensions; never global across saves. | ADR-004 |
| Q-08 resources | Items only; no fluids/gases/energy for now. | ADR-002 |
| Q-09 survival cost | As simple and cheap as possible; no power/upkeep/per-use cost; the recipe is the cost. | ADR-002 |
| Q-10 administration | Commands list records and data size; inspect; give existing id; explicitly delete unneeded records. No automatic deletion. | ADR-010, Q-15 |
| Q-11 interface style | Interaction and search follow patterns players know from AE2 and Refined Storage; original implementation and assets only. No distance limit on opening/using UI. | ADR-011, ADR-019, ADR-020 |
| Q-12 copying mechanisms | Creative middle-click copies a bound block; survival crafts fresh unbound + bound into two bound blocks of the same id; fresh blocks get an id only when placed; config switch governs copying. Default value remains Q-12. | ADR-010, ADR-016 |
| Q-13 I/O behaviour | Input unconditional/insert-only; overflow refused (O(1), no deletion); output only by our I/O block using selectors, checking only target acceptance; adjustable speed, config maximum default unlimited. Remaining implementation detail: internal per-tick work budget and exact rate unit/defaults set by measurements; selector UX is Q-16, optional auto-pull is Q-17. | ADR-017, ADR-021, ADR-022 |
| Q-14 Extender conflicts | Only Extenders and I/O attached through them are prohibited; main blocks always remain usable. Connectivity face adjacency only. Only loaded mains count: exactly one loaded main valid; zero or two-plus loaded invalid; unloaded mains ignored even if another loaded main is then used; confusion accepted as maintainer's stated tradeoff. | ADR-018 |
| New: data structures and burst placement | Proposed logical database design and many-record burst analysis documented; awaiting discussion/benchmark. | ADR-023, STORAGE-ENGINE.md |
| Originality | Borrow ideas only; never copy code, assets, text, recipes or distinctive layouts. | ADR-020, AGENTS.md |
