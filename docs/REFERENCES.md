# Reference sources

Upstream mod source we studied while designing Simple Infinite Storage. The clones are
**not part of this repository and not part of the build**. They live in the workspace's
existing shared reference folder, beside this project:

```
E:\modmaking\
├── Simple-Infinite-Storage\      <- this repository
├── Create-Redstone-Link-GUI\     <- maintainer's other mod
└── _references\                  <- existing shared folder, already used by the other mod
    ├── Applied-Energistics-2\    <- added for this project
    ├── refinedstorage2\          <- added for this project
    └── ... existing clones ...
```

The existing folder is named `_references` (leading underscore, no `reference` directory was
present); it already held the other mod's references. Nothing was moved or deleted there.

Clones added on the planning baseline are **shallow, single-branch** checkouts at the branches
most relevant to Minecraft 1.21.1. A clone is evidence of what upstream did at that commit; it
is not a build dependency and was not compiled or run by us. Source reading was done on the
files listed below. Third-party code remains under its own licence (see each checkout's
licence file); we quote only small facts and line references.

**How these references may be used:** for research and verification only. The implementation
must be original; no code, assets, text, recipes or distinctive layouts are copied from these
repositories. The binding rule is in ADR-020 and `AGENTS.md` ("Originality — borrow ideas,
never copy").

## Pinned clones

| Repository | Upstream | Branch | Commit at clone | Commit date | Local size (approx.) |
|---|---|---|---|---|---|
| Applied Energistics 2 | <https://github.com/AppliedEnergistics/Applied-Energistics-2> | `1.21.1` | `67d2a9b081e1b464da8431fbfd48b11a7a36eb92` | 2026-11-18 | 20 MB |
| Refined Storage 2 | <https://github.com/refinedmods/refinedstorage2> | `release/2.0.10` | `0f89121b25936f8a65821683ce2d52497df50af0` | 2026-07-10 | 50 MB |

How the branches were chosen:

- **AE2** has a dedicated `1.21.1` branch. Its `gradle.properties` in this clone declares
  `minecraft_version=1.21.1`, `neoforge_version=21.1.169`, `java_version=21`.
- **Refined Storage 2** `release/2.0.10` is the 2.0.x release line. Evidence that it is the
  1.21.1 line: the NeoForge module's metadata template requires NeoForge `[21.1.181,)` (the
  21.1.x NeoForge line corresponds to Minecraft 1.21.1); the repository's bug-report template
  lists Minecraft 1.21.1; the changelog includes "Updated to Minecraft 1.21.1". The exact
  Minecraft version is supplied by the Refined Architect Gradle plugin from its version
  catalogue and is not written in the checked-in source files. The `develop` branch is newer
  work (Refined Architect 1.7.1) and was deliberately **not** used as the 1.21.1 reference.

Neither clone was fetched with its full history (`--depth 1 --single-branch`). If an upstream
signature or behaviour is questioned later, re-check the pin or fetch the specific commit;
do not assume the clone tracks upstream head. AE2's upstream line already has newer Minecraft
branches (1.21.8, 1.21.11, 26.x); findings here are only claimed for the pinned 1.21.1 branch.

## Applied Energistics 2 — what the source shows

All paths below are relative to the root of `_references/Applied-Energistics-2/` at the pinned
commit.

### ME item storage is in cell item components, not a central database

- `src/main/java/appeng/me/cells/BasicCellInventory.java`: `persist()` (line 187) collects the
  stored amounts into `GenericStack`s and writes them with `AEComponents.STORAGE_CELL_INV` onto
  the cell item (lines 206–208). The amounts are loaded back from the cell item's stored stacks
  (`loadCellItems`, around line 234). Amounts are `long` values held in a fastutil
  `Object2LongMap` (`getCellItems`, line 177).
- `src/main/java/appeng/blockentity/storage/DriveBlockEntity.java`: the drive holds cells in
  slots (`AppEngCellInventory`, line 74) and syncs visual cell state to clients (lines 121–134).
  It is not the owner of the item list; the cell item is.
- Consequence for our premise: AE2's items are not in a database outside the world. They are in
  the storage cell stack's data components. AE2 does decouple logical ME storage from the
  drive block, which is the architectural lesson we take. It is not the chunk-safety mechanism
  we need: our requirement is a database in the save folder, with no item payload in item or
  chunk NBT.

### Amounts are long and converted at the NeoForge boundary

- `src/main/java/appeng/api/stacks/KeyCounter.java`: `add(AEKey key, long amount)` (line 96);
  the counter is built on `Object2LongMap`.
- `src/main/java/appeng/helpers/externalstorage/GenericStackItemStorage.java`: adapts a
  generic internal inventory to NeoForge's `IItemHandler`. `getSlots()` returns the number of
  storage slots (line 27); `getStackInSlot` and `getSlotLimit` pass amounts through
  `Ints.saturatedCast` (lines 35, 68) — a long that exceeds int becomes `Integer.MAX_VALUE`,
  not a wrapped number. `insertItem` and `extractItem` forward to the generic inventory with
  `simulate` and return the unaccepted/extracted stack (lines 43, 56).
- Lesson: keyed storage with long amounts is bridged to the standard item handler by
  saturating at the int boundary. The first draft considered a similar readable adapter on
  our I/O block. The second design review rejected exposing stored contents to other mods at
  all (ADR-022): a saturated or oversized stack handed to a pipe is only one symptom of the
  deeper problem that third-party enumeration of an unlimited store is unbounded external
  work. AE2's adapter remains useful evidence for how long amounts cross an int boundary in
  any remaining internal boundary, not a template for our I/O surface.

## Refined Storage 2 — what the source shows

Paths are relative to `_references/refinedstorage2/` at the pinned commit.

### Separate read / insert / extract contracts, long amounts

- `refinedstorage-resource-api/src/main/java/com/refinedmods/refinedstorage/api/resource/ResourceAmount.java`:
  `record ResourceAmount(ResourceKey resource, long amount)` (line 11). Amounts are 64-bit.
- `refinedstorage-storage-api/src/main/java/com/refinedmods/refinedstorage/api/storage/Storage.java`:
  `Storage extends StorageView, InsertableStorage, ExtractableStorage` (line 9). Reading,
  inserting and extracting are distinct interfaces.
- `.../storage/StorageView.java`: `getAll()` returns a collection and `getStored()` returns the
  total as `long` (lines 17, 22). `getAll()` materialises the whole collection — fine as a
  network API for ordinary networks, but exactly the shape we must not call per tick or per
  menu open on a huge single store.
- `refinedstorage-storage-api/.../impl/CompositeStorage.java` and
  `refinedstorage-network/.../network/NetworkImpl.java` show storage being composed across
  network nodes. We are not building a network in v1; the relevant lesson is that storage is
  an abstraction the block/network talks to, not a field inside a block entity.

### Persistence is a world-scoped SavedData map

- `refinedstorage-common/src/main/java/com/refinedmods/refinedstorage/common/storage/StorageRepositoryImpl.java`:
  extends `AbstractPlatformSavedData`, is named `refinedstorage_storages` (lines 21–22), and
  holds a `Codec<Map<UUID, SerializableStorage>>` (line 24). Opening constructs the whole map by
  decoding the tag; saving encodes the whole entries map back into one `CompoundTag`
  (line 90). `StorageRepositoryImpl.set/get` map a UUID to a serialisable storage and mark the
  SavedData dirty.
- `refinedstorage-common/.../support/AbstractPlatformSavedData.java` extends vanilla
  `SavedData`, confirming the data is world save data (not a separate database and not the
  chunk). The disk item / disk drive therefore references a storage record, much like our
  planned binding, but the record's payload sits in the world `SavedData` NBT.
- Lesson: RS also separates a block or item from the contents. Its repository is simple and
  works at ordinary scales. Our requirement goes further: a single `SavedData` map holding
  every type is encoded as a whole on save and held in memory as decoded NBT, so save cost and
  memory grow with all stored data. That is the design we deliberately do not copy (ADR-006).

## What we take and what we leave

| Taken as inspiration | Left behind |
|---|---|
| Storage as a keyed abstraction separate from the block entity (both) | AE2: contents serialised into cell item components |
| Exact typed keys, not item ids; long amounts (both) | RS 2.0.x: one world SavedData map encoded/decoded as a whole |
| Separate read / insert / extract / simulate semantics (RS; AE2's `Actionable`) | `getAll()`-style full enumeration on hot paths |
| Keyed storage decoupled from a readable external inventory (both, after the second review) | AE2's `GenericStackItemStorage` readable adapter over generic storage; our automation surface is insert-only input plus selector-driven output (ADR-022) |
| Storage records identified independently of their holder (RS's UUID repository, AE2's cells) | Global/shared storage repository across unrelated saves |

### Interaction semantics and client-mod hooks (read, not copied)

The maintainer asked for AE2/Refined Storage-like interaction that also survives mods which
change inventory gestures. These sources were read for behaviour and hook contracts only.

- **AE2 `MEStorageMenu.handleNetworkInteraction`** (pinned clone above, around lines 438–547)
  is the source of the click matrix in ADR-026: left click picks up a max stack or deposits
  all held items; right click picks up half of what is available or deposits one; shift-left
  moves one stack to the player inventory; shift-right picks up one onto the cursor; empty
  virtual slots still accept carried items; creative pick-item duplicates; number keys, Q and
  other actions are not handled on storage entries. `MEStorageScreen.mouseClicked`/
  `mouseScrolled`/`keyPressed` supplied the search right-click-clear, Enter-unfocus and
  sorted/scroll patterns. The implementation is ours, written from these observed rules.
- **Mouse Wheelie** — <https://github.com/Siphalor/mouse-wheelie>, cloned outside the repo at
  `_references/mouse-wheelie`; default branch commit `1e0e7786c80ec0392ca5774ba1085859283480f8`
  (2026-12-12) plus tag `1.16.4` (`a8252982f6464b1f7f269c1522dbbc0e9647576c`). Tag 1.16.4 is
  the 1.21–1.21.1 multi-version source line (preprocessed branches). Its
  `MixinAbstractContainerScreen` targets `AbstractContainerScreen`, its `menu`, `Slot`
  positions and `slotClicked`, and routes mouse gestures through those. Modrinth's project
  API (`https://api.modrinth.com/v2/project/mouse-wheelie/version`) returned only `fabric`
  as the loader for its current releases, including `1.16.4+mc1.21.1`. It is therefore not a
  native NeoForge 1.21.1 runtime test candidate without an additional compatibility layer.
- **Mouse Tweaks (NeoForge 1.21/1.21.1, 2.26.1)** — source jar
  `MouseTweaks-neoforge-mc1.21-2.26.1-src.jar` from Modrinth project `mouse-tweaks`, read
  under `_references/mouse-tweaks-src`. `GuiContainerHandler` takes slots from
  `screen.getMenu().slots`, finds them through `AbstractContainerScreen`, and invokes
  `slotClicked` with vanilla pickup/quick-move click types. This is the native-NeoForge
  analogue used to judge the hook contract; it has not been run against our terminal yet.

Consequence: the terminal must expose a genuine vanilla menu and slots (ADR-026), not a
parallel gesture implementation on a plain screen. Actual third-party runtime compatibility
remains an open verification item.

### Recipe-viewer source and API pins (ADR-036)

- **EMI** — official repository <https://github.com/emilyploszaj/emi>; the shared reference
  checkout is branch `1.21` at `bb8caa4c6fc113df70a53717fd520c09786d2234` (version `1.1.24` in
  its properties). The build compiles against the official published API artifact
  `dev.emi:emi-neoforge:1.1.22+1.21.1:api` (already cached from AE2's own optional integration).
  Source inspection confirmed `@EmiEntrypoint` plugin discovery on NeoForge,
  `EmiRegistry.addRecipeHandler(MenuType, EmiRecipeHandler)`, the fill-button context type and
  `EmiRecipe.getBackingRecipe()`. Modrinth reports over 32 million downloads for the official
  project.
- **Roughly Enough Items (REI)** — official repository
  <https://github.com/shedaniel/RoughlyEnoughItems>, publisher `shedaniel`, official Maven
  `https://maven.shedaniel.me`; Modrinth project `rei` reports over 28 million downloads. The
  optional compile dependency is `me.shedaniel:RoughlyEnoughItems-neoforge:16.0.729`, the same
  release line AE2 uses for its optional bridge. Binary and sources jars were inspected only
  from the official Maven into a temporary folder outside the repository. Source inspection
  confirmed `@REIPluginClient`, `REIClientPlugin.registerTransferHandlers`, the `TransferHandler`
  context/result contract, the built-in category id `minecraft:plugins/crafting` and
  `Display.getDisplayLocation()` for the data-pack recipe id.
- **NEI** — the original NotEnoughItems line does not publish for NeoForge 1.21.1. A third-party
  “Unoffical NEI rewrite” exists on CurseForge, but its corresponding GitHub repository
  `IambdaA/NEI-Rewrite` had single-digit stars and was not verified as a canonical,
  widely-adopted target; it is therefore not treated as an official compatibility target here.
  No third-party fork sources were copied or integrated.

Only public viewer APIs are called; no viewer implementation, assets or recipes are copied.
JEI, EMI and REI remain independent optional dependencies.

## Open verification items

- NeoForge 1.21.1 capability registration details and the exact item-handler contract text
  must be read from the pinned NeoForge version / decompiled sources when coding starts, not
  inferred from these mods' implementations.
- Whether AE2's and RS's native storage APIs can be adapted cleanly to our engine (and which
  classes are stable public API) is **not yet verified**. It is optional later work; do not
  promise a specific integration shape until read from these sources.
- These findings are from source reading only. No upstream mod was built or run for this
  planning baseline.
