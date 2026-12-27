# AGENTS.md

Guidance for contributors and automated agents. Read before touching anything. The project is
implemented and under active verification and hardening; see `docs/ROADMAP.md` for evidence
behind each checked item and the remaining gaps.

## Project

**Simple Infinite Storage** — a NeoForge mod for **Minecraft 1.21.1**. One storage block holds
unlimited items and item types, works as a crafting table, and keeps its contents in a
save-scoped database. Automation has two surfaces: the main block and valid **Extender**
blocks expose a direct item inventory while the record is within the configured distinct-type
limit, and a dedicated **I/O block** provides ungated insert-only input plus selector-driven
active output. Delivery order: main block first and verified, then I/O, then Extender.

| Thing | Value |
|---|---|
| Mod id | `simple_infinite_storage` |
| Package | `com.ggrgg.simpleinfinistorage` |
| Repository | `Simple-Infinite-Storage/`, sibling of the shared `_references/` folder |

The requirements, reasons and plans live in [`docs/`](docs/README.md). Read
[`ARCHITECTURE.md`](docs/ARCHITECTURE.md), [`DECISIONS.md`](docs/DECISIONS.md),
[`STORAGE-ENGINE.md`](docs/STORAGE-ENGINE.md) and [`ROADMAP.md`](docs/ROADMAP.md) before
changing anything technical. If the maintainer's latest instruction conflicts with a doc, the
instruction wins and the doc is updated in the same change.

## Working with me

### Correct, do not accommodate

If I state something factually wrong, say so plainly and back it with evidence: a file and
line, a signature, a log, a test result, an upstream commit. If unsure, say so and describe how
to verify. Fix incorrect assumptions in docs or comments as part of the same change.

### Communicate

- **Reply in Simplified Chinese.** Docs, code, comments and commits are in English.
- Be direct and concise: what was done, the evidence, what remains. No filler. Never call
  something implemented or tested unless it is.
- Label statements: requirement, verified fact, proposal, or assumption. Proposals are not
  settled decisions.
- Batch missing decisions once, recommended option first with a one-line reason. Never re-ask
  what I answered. If I say "you decide", choose the recommended default and record it.
- During planning do not implement undecided things. If evidence invalidates an accepted
  decision, tell me before changing course.

### `README.md` and `CHANGELOG.md` are mine

Never create or edit the repository-root `README.md` or `CHANGELOG.md`, not even a typo. If
either needs a change, tell me. Do not point other files at README sections. Agent-owned docs
are `docs/` and this file. This ownership restriction prevents agent edits; it does not leave
the maintainer's changes out of version control. Fold maintainer edits into history with the
smallest action, never by rewriting an existing commit:

- While the current task still has an agent commit to make, stage the maintainer's existing
  `README.md`/`CHANGELOG.md` changes unchanged and include them in that next task commit. Do
  not stage them until that commit is ready, and never edit, reformat, drop or "fix" their
  content.
- If the related agent work is already committed, do not amend, rebase or force-push it just
  to absorb maintainer edits. If another agent commit for the same task is still pending,
  include the edits unchanged there. Otherwise make at most one small follow-up commit
  containing only the maintainer-owned changes, provided the maintainer asked for them to be
  committed or pushed or they are needed for a clean push.
- If no commit or push was requested, leave the maintainer's edits untouched in the worktree
  and report them; do not create a commit solely for those edits.

### Commit at every milestone

When a task is finished and you report, commit the work. Conventional Commits
(`type(scope): summary`; types `docs`, `feat`, `fix`, `refactor`, `perf`, `test`, `chore`,
`build`, `ci`); imperative lowercase subject, no period, ≤ 72 characters. Body explains why,
wrapped at 72 columns, references roadmap/decision ids. One logical change per commit. Never
commit generated output, dev runs, database files or a broken build. Do not push unless asked.

## Current state and toolchain

The storage engine, main block terminal/crafting, administration commands and copying recipe,
I/O port with built-in selectors, and Extender structure logic are implemented. The JUnit and
embedded-server integration suite is green (87 tests). The terminal now uses a compact
caption-free vanilla container UI with a real 3x3 crafting grid, screen-height-adaptive
scrollable viewport (1–12 rows), row scrolling and per-block preferences (ADR-027); ghost
crafting is removed. Shaped recipes are
tag-driven (ADR-025) and the approved original dark-chest-framed block art plus compact
vanilla-grey non-blurred I/O settings editor are implemented (ADR-029). All three blocks are
stateless with no facing; the main block's top is an oak crafting lattice while its other five
faces carry an oak-grain vortex, and Extender/I/O each share one texture on all six faces.
Bound storage items show their 32-hex-digit database record id in the tooltip; fresh items have
no id until placement. Per ADR-028 the I/O port has six independent faces, passive unlimited
input, visual output classification (two ghost rows plus AE-style text) and optional JEI ghost
dragging; output speed and tick budgets remain. ADR-030 makes the save action a 20×20 original
floppy-icon button with an Apply & Save tooltip (应用并保存 in zh_cn), restores the Extender's
Chinese name, fixes real-inventory tooltips, and adds a persisted whole-port redstone mode
(on -> off -> ignore) that overrides every face master on both input and output while keeping
each face's input/output channel switches. All three blocks have oak-plank hardness 2.0,
resistance 3.0, no tool requirement and belong to `minecraft:mineable/axe`; the main block's
`particle` texture is explicit. ADR-031 replaces both station recipes with tag-only wooden
frames (planks/iron around a crafting table for Extender, yielding 8; planks/iron around a
hopper for I/O), so neither consumes a storage block. I/O also has Chinese display name
`无限存储输入输出端口`, and settings version 4 adds `outputFrequencyTicks` (default 1; v1-3
migrate to 1). The lower-right numeric boxes edit output speed in items per output tick per
output face (-1 unlimited) and whole-port output frequency in ticks (1 = every tick).
Terminal manual testing is largely handed to the maintainer;
remaining work includes third-party interaction-mod/pipe runtime checks, Linux/WSL execution
and Q-18/Q-20. Do not treat unchecked roadmap items as delivered.
ADR-032 adds optional JEI crafting recipe transfer for the terminal: the JEI + button is always
available for crafting recipes, sends only the recipe id to the server, and the server fills the
real grid from the player's inventory first and then exact stored candidate keys only (never a
whole-store scan); missing items leave cells empty. JEI 19.76.1.484 and its Mezz config
dependency are also installed in the dedicated `link-test` server, whose log shows JEI loaded.
ADR-033 widens recipe supply to all stored variants in directory groups for item ids named by
the recipe (max 1024 candidate entries per click): canonical bytes are prefetched asynchronously
when cold, decoded and checked with the real `Ingredient.test`, so renamed/enchanted/special-
component items work. Unrelated item groups are never scanned and disk reads never block ticks.
Within storage supply, default-component ("plain") stacks are consumed first; renamed /
enchanted / damaged / container-filled variants are only used for the gap after plain stock is
exhausted. Player inventory still has absolute priority. Crafting auto-refill (`refillCraftingStack`)
never pulls special-component variants from storage; manual terminal withdrawals and the explicit
JEI transfer fallback still can.
ADR-039 supersedes ADR-035's I/O pause rule. `automation.maxSearchableTypes` (historical key
name, default 10000, `-1` disables) now gates only the direct item inventory exposed by the
main storage block and valid Extenders while the record is ready. Each stored type has one
virtual slot showing its representative stack with count saturated at the
`Integer.MAX_VALUE` handler ceiling, followed by one empty insertion slot; insertion is routed
by the offered full identity and extraction moves at most a normal stack per call while the
engine retains 64-bit amounts. At the
inclusive limit existing types remain readable, insertable and extractable but a new type is
refused. If another path takes the record above the limit, every operation through an already
obtained direct handler is refused (zero slots) until the count returns to the limit. The
dedicated I/O block is never bound by this limit: its passive input, search-based output and
exact output all continue above it. The I/O output still keeps the ADR-035 direct
canonical/exact-key fast path versus bounded fair search as an efficiency choice.
ADR-040 adds a volatile, bounded synchronous read projection for that direct inventory.
Display and stock-scanning mods call `getStackInSlot` immediately and treat cold-key empty
placeholders as empty slots. Eligible loaded records are therefore warmed proactively in
512-key batches through the engine's asynchronous read-only key path; decoded count-one
representative stacks live in an access-ordered cache capped at 16,384 identities per
service. The projection is never saved, is not a second source of truth, and every count or
transfer still reads the engine. The engine's measured hot-key cache remains the baseline
4096 entries. Above the cache bound, or for a cold key still in flight, reads fall back to the
ordinary non-blocking prefetch behavior. Representatives show up to `Integer.MAX_VALUE`
units, so display mods can show counts above one stack up to the int ceiling; extraction still
returns at most one normal stack per call. A live test on the installed Create 6.0.10 showed
Stock Ticker reading the storage without imposing a 64-per-slot limit in this setup; the
earlier inference from upstream issues that Create would still cap at 64 was not reproduced
and is not a current limitation claim.
ADR-041 fixes Jade's separate client-side discovery path. Jade decides on the client whether
to ask the server for inventory data by checking whether the block has an item-handler
capability. A ClientLevel therefore receives a shared zero-slot, read-empty, transfer-refusing
discovery probe for the main and Extender block types; actual slots and stacks still come only
from the ServerLevel handler and its projection. The probe is not an inventory and loads no
record. Extenders remain thin proxies: every face and chained Extender resolves the same
record id and shares the single engine and service-wide projection rather than loading the
storage again per block. No multiblock controller is required for this logical inventory
extension.
ADR-042 adds an empty marker `ExtenderBlockEntity` (no fields, no saved NBT, no record id,
no items, no engine/projection reference) because Create 6.0.10's Packager filters target
inventories by requiring a non-null target block entity before it queries the item-handler
capability. Without the marker, Create Stock Ticker listed the main block but skipped
Extenders; hoppers and Jade did not use that filter. The marker stores nothing and changes no
record or structure semantics: the Extender capability still resolves the unique loaded main
through `StructureService` and shares its record, engine and projection. Existing placed
Extenders acquire the marker when their block entity is created; no save migration is needed.
ADR-043 adds revision-driven terminal sync. The engine keeps volatile per-record content and
topology revisions; the terminal ticks after I/O and pushes an amount-only patch every server
tick when only amounts changed in a name/id-sorted window. New/removed types, amount-sorted
views or non-ready states use one in-flight bounded full query, coalesced to at most one
external refresh start per two ticks. Amount patches send only changed 64-bit values for the
visible key ids and never re-route slots or require an acknowledgement. SQLite schema and the
one-authority rule are unchanged.
ADR-044 hardens I/O output conservation. Refused refunds after extraction no longer disappear:
they enter a service-level FIFO retried every tick, pausing new output while pending and
surviving port removal. Target exceptions/malformed remainders are reconciled against a
bounded target identity snapshot so only truly undelivered units are refunded/queued. A broken
handler that mutates and hides its slots is logged and treated as accepting the offer to avoid
duplication; hard process interruption remains outside the conservation scope.
ADR-046 trims the bundled SQLite JDBC native binaries to desktop platforms actually used by
Minecraft/NeoForge players: Windows x86_64/aarch64, macOS x86_64/aarch64, Linux x86_64/aarch64
and Linux-Musl x86_64. This cuts the release jar from ~12.78 MB to ~5.05 MB without changing
the nested jar name, SQLite classes, metadata or database format. `jar` post-processing keeps
only those native paths; `-PsqliteNativePlatforms=...` overrides the allowlist for custom
distributions. The build fails if the embedded SQLite jar is missing or the allowlist is empty
or malformed.
ADR-036 adds native optional crafting recipe transfer for the terminal in EMI and REI alongside
JEI. All three viewers send only the session id and bounded recipe id to the unchanged server
planner; JEI, EMI and REI are compileOnly APIs and are neither bundled nor required. EMI and
REI adapters cover the explicit recipe fill button for vanilla crafting recipes; the existing
I/O ghost dragging remains JEI-only. Original NEI has no NeoForge 1.21.1 release, so no native
adapter is provided for it or for an unverified third-party rewrite.
ADR-037 adds the original opaque 512x512 `icon.png` generated procedurally by
`scripts/generate_mod_icon.py`: a flat muted blue-green background, the existing pixelated
honey-oak main-block side texture as the single subject, a hard offset shadow and one
warm-cream infinity mark with dark outline. `neoforge.mods.toml` references it through
`logoFile="icon.png"`. No gradients, glow, particles or external/AI image assets are used.
ADR-038 licenses the project under MIT (`Copyright (c) 2026 ggrgg`). The root `LICENSE` is
bundled at the release JAR root, and `mod_license=MIT` expands into NeoForge metadata.
Original project code and assets are MIT; bundled/optional third-party components keep their
own licences and notices.

Build/test through `mc_gradle`/the committed wrapper — never a system Gradle. `build` also runs
tests; `runData` regenerates `src/generated/resources`; `engineBench` runs the standalone
benchmark (`-PbenchArgs='build/engineBench 10000:128'`). First build runs NeoForm and may look
silent; it is not a hang. **Mod release version has one source:** edit only `mod_version` in
`gradle.properties`; `project.version`, the release jar name, manifest `Implementation-Version`
and the expanded NeoForge metadata all derive from it. `verifyModVersion` is part of `check`
and `build` and refuses a jar whose filename, manifest or metadata disagrees with that value.
It also verifies `license="MIT"` against `mod_license` and requires the embedded root
`LICENSE` to match the repository text byte-for-byte. `processResources` declares every
expanded metadata value as a task input so metadata-only edits cannot reuse stale output.
Never hardcode the release version in Java or the source metadata. Compatibility/tool versions
(Minecraft, NeoForge, SQLite, ModDevGradle, Gradle) and data format versions (schema, settings,
canonical keys) are separate axes and must not follow a mod version bump. Final values:

| Component | Planned |
|---|---|
| Mod release | `mod_version=1.21.1-0.2.0` in `gradle.properties`; all packaged release metadata follows it |
| Minecraft / NeoForge | 1.21.1 / 21.1.249 |
| ModDevGradle | `net.neoforged.moddev` 2.0.144 |
| Gradle wrapper / Java | 9.2.1 / 21 (JDK 21.0.10 used for verification) |
| Metadata | `neoforge.mods.toml`, explicitly declaring `modLoader="javafml"` and `loaderVersion` (required on 1.21.1) |
| SQLite | `org.xerial:sqlite-jdbc:3.55.0.0`, `jarJar` bundles a native-trimmed subset (release jar ~4.8 MiB / ~5.05 MB) |
| Optional viewer APIs | JEI `19.76.1.484`, EMI `1.1.22+1.21.1` API, REI `16.0.729`, all `compileOnly` and never bundled |
| Mod icon | `src/main/resources/icon.png`, opaque 512x512 RGB PNG (25,580 bytes), generated by `scripts/generate_mod_icon.py` |
| Project licence | MIT, `Copyright (c) 2026 ggrgg`; root `LICENSE` packaged in every release JAR |

Do not upgrade wrapper, plugin or loader as a side effect; version moves are roadmap items.
For 1.21.1 dev runs, non-mod libraries need `additionalRuntimeClasspath`; ModDevGradle creates
that configuration during `neoForge {}` evaluation, so add its dependencies after that block.
Test runtime uses NeoForge's `unitTest` support and `EphemeralTestServerProvider`; the latter
has no levels by default, so real-level integration tests explicitly trigger `loadLevel` once.

## Non-negotiable project rules

Details and rationale are in the docs; these are the short form every change must respect.

- **Data never in chunks.** Block entities save only fixed-size ids/binding state; no stacks,
  counts, pages or type lists. Filters and settings live in database port rows.
- **One authority.** Every insert, extraction, craft, terminal transfer and I/O transfer goes
  through the storage engine. Server authoritative; client sends intents; no packet carries
  the whole inventory.
- **Database.** One SQLite WAL database per save, shared across dimensions, never global
  across saves. Never fall back to NBT on failure. Records survive breaking (including
  creative), relocating, lost blocks and config changes; only an explicit confirmed admin
  delete removes one. No automatic record deletion.
- **Identity and amounts.** A type is the full ItemStack identity (item plus all components,
  count excluded); fingerprints only accelerate, full bytes confirm. Amounts are signed
  64-bit, engine-checked before writing (never unchecked SQL arithmetic); overflow refuses the
  excess, never wraps, truncates or deletes it silently.
- **Two automation surfaces, one authority.** Main blocks and valid Extenders expose the
  standard direct item inventory on all faces while ready and at or below
  `automation.maxSearchableTypes` (default 10000; `-1` disables). Above the limit the direct
  facade exposes zero slots and refuses every operation; at the limit existing identities can
  still be inserted/extracted but a new type is refused. Synchronous reads come from the
  bounded volatile projection; it never becomes authoritative or blocks ticks on disk. The
  dedicated I/O block is independent
  of that limit: its external surface is an unconditional insert-only endpoint with no stored
  contents listed, while output is active and selector-driven by our own code. I/O speed is
  adjustable with config maximum default unlimited; output remains bounded per tick by target
  acceptance, its fair cursors and an internal work budget. Every path still goes through the
  one storage engine; no third party writes the database or owns a copy of the contents.
- **Copying.** Config switch default enabled. Creative pick-block copies a bound block;
  survival crafts a fresh unbound block (no id until placed) with a bound block into two bound
  blocks of the same id. Copies share one record; they never copy item data.
- **Extenders.** Face adjacency only; Extenders hold no record id or items. Only loaded main
  blocks count: exactly one loaded main in a component is valid; zero or two-plus loaded mains
  invalidate Extenders and I/O attached through them, never the main blocks themselves.
  Unloaded mains are ignored even when that changes which storage is proxied. No tie-break
  between two loaded mains.
- **No distance gate** on opening or using the storage terminal, including through Extenders.
  Validate binding, readiness and authority server-side instead of proximity.
- **Performance.** No full scan, unbounded loop or blocking disk I/O on the server thread in
  tick/open/save paths. Cost independent of amount and total units. Rapid crafting/placing of
  storage blocks is batched small records, never one fsync or inventory load per block.

## Originality and references

Borrow ideas, never copy. No source code, algorithms line by line, assets, textures, models,
sounds, translations, recipes or distinctive layouts from AE2, Refined Storage, Create or any
other mod. Implementation is written from our docs, not side by side with upstream. Public API
calls for optional interoperability are fine.

Reference clones live outside the repository in the workspace's `_references/` folder and are
never edited, committed or bundled. [`docs/REFERENCES.md`](docs/REFERENCES.md) records pins
and verified findings. Never write an API signature from memory: verify against the pinned
source, decompiled/vendored jar or official docs, and say when it cannot be verified.

## Documentation duty

[`docs/`](docs/README.md) is tracked engineering memory: requirements, reasons, decisions,
rejected alternatives, limits, measurements and plans — not code dumps or class-by-class
design.

| File | Purpose |
|---|---|
| [`ROADMAP.md`](docs/ROADMAP.md) | phased plan and live tracker with acceptance criteria |
| [`DECISIONS.md`](docs/DECISIONS.md) | decision log: accepted/proposed/superseded, why, alternatives |
| [`ARCHITECTURE.md`](docs/ARCHITECTURE.md) | system boundaries, behaviours, failure model |
| [`STORAGE-ENGINE.md`](docs/STORAGE-ENGINE.md) | database tables, directory, access paths, burst analysis |
| [`PERFORMANCE.md`](docs/PERFORMANCE.md) | cost model, limits, measurement plan and results |
| [`OPEN-QUESTIONS.md`](docs/OPEN-QUESTIONS.md) | resolved-question index; new questions discovered in implementation are added here |
| [`REFERENCES.md`](docs/REFERENCES.md) | reference clones, pins, verified findings |
| [`OPERATIONS.md`](docs/OPERATIONS.md) | administrator facts: config, backup/restore, commands, I/O schema, budgets, limits |

When work completes, flip its roadmap status and update dashboard counts in the same commit.
A deviation gets a decision entry, not a silently edited plan. Obsolete items are marked
won't-do with a reason; superseded decisions stay with a pointer to the replacement. Correct
facts in place; do not rewrite history. After editing long docs, verify links, tail and item
counts. Anything a reader cannot recover from code — why, guarantees, limits — is written
down before the code lands.

## Code conventions

- 4 spaces; do not reformat untouched code. Comments explain why, especially ordering,
  threading, persistence and failure paths.
- Server code never imports client-only classes; keep client code behind dist gates.
- User-facing text uses translation keys in both `en_us.json` and `zh_cn.json`. Constants and
  limits live in one place.
- Optional integrations with a maven artifact use `compileOnly` plus a presence-gated typed
  bridge; reflection is last resort. Missing mod is expected and disables only that feature;
  installed-but-incompatible logs once at WARN saying what is disabled. Never crash or disable
  base functionality because an optional mod changed.
- Unexpected failures are observable: log with context once/rate-limited, refuse safely, never
  swallow into silent loss. Tests: negative tests must be seen to fail first. Unit-test pure
  engine/serialisation logic; game-test anything needing a level; crash injection and
  conservation/model tests are first-class.

## Done means

Docs-only work: links resolve, roadmap counts match, intended git diff committed. Code work:
build and relevant tests pass with no new warnings, roadmap/decision records updated, and the
report states exactly what was verified and what was not. A failed compile or unrun test is
not done.
