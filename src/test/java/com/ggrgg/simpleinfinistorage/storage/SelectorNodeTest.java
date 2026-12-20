package com.ggrgg.simpleinfinistorage.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

class SelectorNodeTest {
    private static final SelectorContext TAGS = (itemId, tagId) -> {
        if ("minecraft:planks".equals(tagId)) {
            return Set.of("minecraft:oak_planks", "minecraft:birch_planks").contains(itemId);
        }
        return false;
    };

    private static Directory.Entry entry(long keyId, long amount, String itemId, ItemIdInterner interner) {
        Directory directory = new Directory();
        Directory.Entry entry = directory.add(keyId, new Fingerprint(keyId, keyId), interner.intern(itemId));
        entry.amount = amount;
        return entry;
    }

    private static boolean match(SelectorNode node, Directory.Entry entry, String itemId) {
        return node.matches(entry, itemId, TAGS);
    }

    @Test
    void everyFirstVersionKindMatchesExpectedTypes() {
        ItemIdInterner interner = new ItemIdInterner();
        Directory.Entry oak = entry(1L, 100L, "minecraft:oak_planks", interner);
        Directory.Entry stone = entry(2L, 5L, "minecraft:stone", interner);
        Directory.Entry unknown = entry(3L, 1000L, "missingmod:widget", interner);
        assertTrue(match(SelectorNode.all(), unknown, "missingmod:widget"));
        assertTrue(match(SelectorNode.item("minecraft:stone"), stone, "minecraft:stone"));
        assertFalse(match(SelectorNode.item("minecraft:stone"), oak, "minecraft:oak_planks"));
        assertTrue(match(SelectorNode.tag("minecraft:planks"), oak, "minecraft:oak_planks"));
        assertFalse(match(SelectorNode.tag("minecraft:planks"), unknown, "missingmod:widget"));
        assertTrue(match(SelectorNode.type(1L), oak, "anything"));
        assertFalse(match(SelectorNode.type(1L), stone, "minecraft:stone"));
        assertTrue(match(SelectorNode.amount("gte", 100L), oak, "minecraft:oak_planks"));
        assertFalse(match(SelectorNode.amount("gt", 100L), oak, "minecraft:oak_planks"));
        assertTrue(match(SelectorNode.amount("lt", 100L), stone, "minecraft:stone"));
        assertTrue(match(SelectorNode.amount("eq", 5L), stone, "minecraft:stone"));
        assertTrue(match(SelectorNode.amount("lte", 5L), stone, "minecraft:stone"));
    }

    @Test
    void listSupportsPatternsExclusionsAndSimpleAmountConditions() {
        ItemIdInterner interner = new ItemIdInterner();
        Directory.Entry oak = entry(11L, 50L, "minecraft:oak_planks", interner);
        Directory.Entry birch = entry(12L, 10L, "minecraft:birch_planks", interner);
        Directory.Entry stone = entry(13L, 50L, "minecraft:stone", interner);
        SelectorNode list = SelectorNode.list(
                List.of(new SelectorNode.Pattern(SelectorNode.PatternKind.TAG, "minecraft:planks", 0L),
                        new SelectorNode.Pattern(SelectorNode.PatternKind.TYPE, null, 13L)),
                List.of(new SelectorNode.Pattern(SelectorNode.PatternKind.ITEM, "minecraft:birch_planks", 0L)),
                20L, 100L);
        assertTrue(match(list, oak, "minecraft:oak_planks"));
        assertFalse(match(list, birch, "minecraft:birch_planks"));
        assertTrue(match(list, stone, "minecraft:stone"));
        // Amount is outside [20,100].
        birch.amount = 25L;
        assertFalse(match(list, birch, "minecraft:birch_planks"));
        // An empty include list means all types, subject to exclusions and amount bounds.
        stone.amount = 500L;
        SelectorNode allExcept = SelectorNode.list(List.of(),
                List.of(new SelectorNode.Pattern(SelectorNode.PatternKind.ITEM, "minecraft:oak_planks", 0L)), null, null);
        assertFalse(match(allExcept, oak, "minecraft:oak_planks"));
        assertTrue(match(allExcept, stone, "minecraft:stone"));
        assertTrue(match(allExcept, birch, "minecraft:birch_planks"));
    }

    @Test
    void nestedBasicCompositesAndUnsatisfiableCompositeBehaveLogically() {
        ItemIdInterner interner = new ItemIdInterner();
        Directory.Entry oak = entry(21L, 64L, "minecraft:oak_planks", interner);
        SelectorNode nested = SelectorNode.and(List.of(
                SelectorNode.tag("minecraft:planks"),
                SelectorNode.or(List.of(SelectorNode.amount("gte", 100L), SelectorNode.item("minecraft:stone"))),
                SelectorNode.not(SelectorNode.item("minecraft:birch_planks"))));
        assertFalse(match(nested, oak, "minecraft:oak_planks"));
        oak.amount = 100L;
        assertTrue(match(nested, oak, "minecraft:oak_planks"));
        SelectorNode impossible = SelectorNode.and(List.of(SelectorNode.amount("gt", 10L), SelectorNode.amount("lt", 5L)));
        assertFalse(match(impossible, oak, "minecraft:oak_planks"));
    }

    @Test
    void jsonRoundTripPreservesSemanticsAndIsStable() {
        SelectorNode complex = SelectorNode.and(List.of(
                SelectorNode.tag("minecraft:planks"),
                SelectorNode.or(List.of(SelectorNode.type(42L), SelectorNode.amount("gte", 1000L))),
                SelectorNode.not(SelectorNode.item("minecraft:birch_planks")),
                SelectorNode.list(List.of(new SelectorNode.Pattern(SelectorNode.PatternKind.ITEM, "minecraft:oak_planks", 0L)),
                        List.of(new SelectorNode.Pattern(SelectorNode.PatternKind.TYPE, null, 77L)), 1L, 1000L)));
        String json = complex.toJson();
        SelectorNode restored = SelectorNode.fromJson(json);
        assertEquals(json, restored.toJson());
        ItemIdInterner interner = new ItemIdInterner();
        Directory.Entry oak = entry(42L, 1000L, "minecraft:oak_planks", interner);
        assertTrue(match(complex, oak, "minecraft:oak_planks"));
        assertTrue(match(restored, oak, "minecraft:oak_planks"));
        oak.amount = 999L;
        assertTrue(match(restored, oak, "minecraft:oak_planks"));
        oak.amount = 0L;
        assertFalse(match(restored, oak, "minecraft:oak_planks"));
    }

    @Test
    void malformedOversizedAndDeepSelectorsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> SelectorNode.fromJson("not json"));
        assertThrows(IllegalArgumentException.class, () -> SelectorNode.fromJson("{\"kind\":\"nonsense\"}"));
        assertThrows(IllegalArgumentException.class, () -> SelectorNode.fromJson("{\"kind\":\"amount\",\"op\":\"gte\",\"value\":-1}"));
        assertThrows(IllegalArgumentException.class, () -> SelectorNode.amount("wat", 1L));
        assertThrows(IllegalArgumentException.class, () -> SelectorNode.and(List.of()));
        assertThrows(IllegalArgumentException.class, () -> SelectorNode.fromJson("x".repeat(SelectorNode.MAX_JSON_CHARS + 1)));
        String deep = "{\"kind\":\"not\",\"child\":".repeat(SelectorNode.MAX_DEPTH + 3) + "{\"kind\":\"all\"}"
                + "}".repeat(SelectorNode.MAX_DEPTH + 3);
        assertThrows(IllegalArgumentException.class, () -> SelectorNode.fromJson(deep));
        String huge = "{\"kind\":\"all\"}" + " ".repeat(SelectorNode.MAX_JSON_CHARS);
        assertThrows(IllegalArgumentException.class, () -> SelectorNode.fromJson(huge));
    }

    @Test
    void portSettingsRoundTripMigrateV1AndRefuseUnknownVersions() {
        IoPortSettings settings = new IoPortSettings();
        settings.outputSpeed = 17L;
        settings.outputFrequencyTicks = 7L;
        settings.redstoneMode = RedstoneMode.OFF;
        settings.face("up").enabled = false;
        settings.face("east").outputEnabled = true;
        settings.face("east").filter.setSearch("#c:ingots !#c:copper");
        IoPortSettings restored = IoPortSettings.fromJson(settings.toJson());
        assertFalse(restored.face("up").enabled);
        assertTrue(restored.face("east").outputEnabled);
        assertTrue(restored.face("north").inputEnabled);
        assertEquals(17L, restored.outputSpeed);
        assertEquals(7L, restored.outputFrequencyTicks);
        assertEquals(RedstoneMode.OFF, restored.redstoneMode);
        assertEquals("#c:ingots !#c:copper", restored.face("east").filter.search());

        String legacy = "{\"version\":1,\"inputEnabled\":false,\"outputEnabled\":true,\"inputSpeed\":32,"
                + "\"outputSpeed\":17,\"targetFace\":\"east\",\"selector\":{\"kind\":\"all\"}}";
        IoPortSettings migrated = IoPortSettings.fromJson(legacy);
        assertFalse(migrated.face("up").inputEnabled);
        assertTrue(migrated.face("east").outputEnabled);
        assertEquals(17L, migrated.outputSpeed);
        assertEquals("*", migrated.face("east").filter.search());
        assertFalse(migrated.face("west").outputEnabled);
        assertEquals(RedstoneMode.IGNORE, migrated.redstoneMode);
        assertEquals(1L, migrated.outputFrequencyTicks);

        var legacyV2 = JsonParser.parseString(settings.toJson()).getAsJsonObject();
        legacyV2.addProperty("version", 2);
        legacyV2.remove("redstoneMode");
        legacyV2.remove("outputFrequencyTicks");
        IoPortSettings migratedV2 = IoPortSettings.fromJson(legacyV2.toString());
        assertEquals(RedstoneMode.IGNORE, migratedV2.redstoneMode);
        assertEquals(1L, migratedV2.outputFrequencyTicks);
        var legacyV3 = JsonParser.parseString(settings.toJson()).getAsJsonObject();
        legacyV3.addProperty("version", 3);
        legacyV3.remove("outputFrequencyTicks");
        IoPortSettings migratedV3 = IoPortSettings.fromJson(legacyV3.toString());
        assertEquals(RedstoneMode.OFF, migratedV3.redstoneMode);
        assertEquals(1L, migratedV3.outputFrequencyTicks);
        assertEquals(RedstoneMode.OFF, IoPortSettings.fromJson(settings.toJson()).redstoneMode);

        var json = JsonParser.parseString(settings.toJson()).getAsJsonObject();
        json.addProperty("version", 99);
        assertThrows(IllegalArgumentException.class, () -> IoPortSettings.fromJson(json.toString()));
        var missingMode = JsonParser.parseString(settings.toJson()).getAsJsonObject();
        missingMode.remove("redstoneMode");
        assertThrows(IllegalArgumentException.class, () -> IoPortSettings.fromJson(missingMode.toString()));
        var badMode = JsonParser.parseString(settings.toJson()).getAsJsonObject();
        badMode.addProperty("redstoneMode", "maybe");
        assertThrows(IllegalArgumentException.class, () -> IoPortSettings.fromJson(badMode.toString()));
        var missingFrequency = JsonParser.parseString(settings.toJson()).getAsJsonObject();
        missingFrequency.remove("outputFrequencyTicks");
        assertThrows(IllegalArgumentException.class, () -> IoPortSettings.fromJson(missingFrequency.toString()));
        var zeroFrequency = JsonParser.parseString(settings.toJson()).getAsJsonObject();
        zeroFrequency.addProperty("outputFrequencyTicks", 0);
        assertThrows(IllegalArgumentException.class, () -> IoPortSettings.fromJson(zeroFrequency.toString()));
    }

    @Test
    void redstoneModesCycleAndOverrideEveryFaceMasterWhenSelected() {
        assertEquals(RedstoneMode.ON, RedstoneMode.IGNORE.next());
        assertEquals(RedstoneMode.OFF, RedstoneMode.ON.next());
        assertEquals(RedstoneMode.IGNORE, RedstoneMode.OFF.next());

        // No effect ignores both signal and override; the configured face switch wins.
        assertTrue(RedstoneMode.IGNORE.effectiveFaceEnabled(true, true));
        assertTrue(RedstoneMode.IGNORE.effectiveFaceEnabled(true, false));
        assertFalse(RedstoneMode.IGNORE.effectiveFaceEnabled(false, true));
        assertFalse(RedstoneMode.IGNORE.effectiveFaceEnabled(false, false));

        // On/Off override both configured values: powered On enables, unpowered On disables;
        // powered Off disables, unpowered Off enables.
        assertTrue(RedstoneMode.ON.effectiveFaceEnabled(false, true));
        assertTrue(RedstoneMode.ON.effectiveFaceEnabled(true, true));
        assertFalse(RedstoneMode.ON.effectiveFaceEnabled(true, false));
        assertFalse(RedstoneMode.ON.effectiveFaceEnabled(false, false));
        assertFalse(RedstoneMode.OFF.effectiveFaceEnabled(true, true));
        assertFalse(RedstoneMode.OFF.effectiveFaceEnabled(false, true));
        assertTrue(RedstoneMode.OFF.effectiveFaceEnabled(true, false));
        assertTrue(RedstoneMode.OFF.effectiveFaceEnabled(false, false));
        assertEquals(RedstoneMode.OFF, RedstoneMode.fromId("OFF"));
        assertThrows(IllegalArgumentException.class, () -> RedstoneMode.fromId("always"));
    }

    @Test
    void directoryConfirmsFullBytesAndNeverTreatsFingerprintAsIdentity() {
        Directory directory = new Directory();
        Fingerprint shared = new Fingerprint(123L, 456L);
        Directory.Entry first = directory.add(1L, shared, 0);
        first.amount = 10L;
        Directory.Entry second = directory.add(2L, shared, 1);
        second.amount = 20L;
        KeyCache cache = new KeyCache(4);
        byte[] alpha = "alpha".getBytes(StandardCharsets.UTF_8);
        byte[] beta = "beta".getBytes(StandardCharsets.UTF_8);
        // Cold bytes must never be treated as either a match or proof of absence.
        Directory.Find cold = directory.find(shared, alpha, cache);
        assertTrue(cold.cold());
        assertEquals(2L, cold.coldKeyId());
        cache.put(2L, beta);
        FinderResult result = find(directory, shared, alpha, cache);
        assertTrue(result.cold);
        cache.put(1L, alpha);
        assertEquals(1L, directory.find(shared, alpha, cache).entry().keyId);
        assertEquals(2L, directory.find(shared, beta, cache).entry().keyId);
        byte[] gamma = "gamma".getBytes(StandardCharsets.UTF_8);
        assertTrue(directory.find(shared, gamma, cache).entry() == null);
        assertFalse(directory.find(shared, gamma, cache).cold());
        directory.remove(first);
        assertTrue(directory.find(shared, alpha, cache).entry() == null);
        assertFalse(directory.find(shared, alpha, cache).cold());
        assertEquals(2L, directory.find(shared, beta, cache).entry().keyId);
        assertEquals(1, directory.size());
        KeyCache tiny = new KeyCache(2);
        tiny.put(1L, alpha);
        tiny.put(2L, beta);
        tiny.put(3L, gamma);
        assertFalse(tiny.contains(1L));
        assertEquals(2, tiny.size());
    }

    private record FinderResult(boolean cold) {
    }

    private static FinderResult find(Directory directory, Fingerprint fp, byte[] bytes, KeyCache cache) {
        Directory.Find find = directory.find(fp, bytes, cache);
        return new FinderResult(find.cold());
    }
}
