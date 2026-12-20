package com.ggrgg.simpleinfinistorage.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
class OutputClassificationTest {
    private static final ItemStack IRON = new ItemStack(Items.IRON_INGOT);
    private static final ItemStack GOLD = new ItemStack(Items.GOLD_INGOT);
    private static final ItemStack COBBLE = new ItemStack(Items.COBBLESTONE);

    @Test
    void whitelistUnionAndGlobalBlacklistVeto() {
        OutputClassification rule = new OutputClassification();
        assertFalse(rule.matches(IRON, 1L), "all empty selects nothing");
        rule.row1.setSlot(0, IRON);
        assertTrue(rule.matches(IRON, 1L));
        assertFalse(rule.matches(GOLD, 2L));
        rule.row2.whitelist = false;
        rule.row2.setSlot(4, IRON);
        assertFalse(rule.matches(IRON, 1L), "blacklist vetoes an explicit whitelist hit");
        rule.row1.setSlot(1, GOLD);
        assertTrue(rule.matches(GOLD, 2L), "union includes the second whitelist item");
        rule.setSearch("*");
        assertTrue(rule.matches(COBBLE, 3L), "explicit * is all minus blacklist");
        rule.row1.setSlot(0, ItemStack.EMPTY);
        rule.row1.setSlot(1, ItemStack.EMPTY);
        rule.row2.setSlot(4, ItemStack.EMPTY);
        rule.setSearch("* !*minecraft:gold_ingot");
        assertFalse(rule.matches(GOLD, 2L), "text exclusion applies inside its expression");
        assertTrue(rule.matches(COBBLE, 3L));
    }

    @Test
    void ghostRowsIndependentlyRespectComponentsAndExactDamage(MinecraftServer server) {
        ItemStack freshPick = new ItemStack(Items.DIAMOND_PICKAXE);
        ItemStack damagedPick = new ItemStack(Items.DIAMOND_PICKAXE);
        damagedPick.setDamageValue(17);
        ItemStack damagedOther = damagedPick.copy();
        damagedOther.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("Other"));

        assertTrue(OutputClassification.matchesOne(freshPick, freshPick, true, true));
        assertFalse(OutputClassification.matchesOne(damagedPick, freshPick, true, true));
        assertTrue(OutputClassification.matchesOne(damagedPick, freshPick, true, false),
                "ignoring durability still requires the other components");
        assertFalse(OutputClassification.matchesOne(damagedPick, freshPick, false, true),
                "ignoring components still requires the exact damage value");
        assertTrue(OutputClassification.matchesOne(damagedPick, freshPick, false, false));
        assertFalse(OutputClassification.matchesOne(damagedOther, damagedPick, true, false),
                "custom name is a non-durability component");

        OutputClassification.GhostRow row = new OutputClassification.GhostRow();
        row.setSlot(3, damagedPick);
        row.matchComponents = true;
        row.matchDurability = true;
        assertTrue(row.matches(damagedPick));
        assertFalse(row.matches(freshPick));
    }

    @Test
    void ghostStacksSurviveInternalJsonRoundTrip() {
        OutputClassification rule = new OutputClassification();
        rule.row2.whitelist = false;
        rule.row2.matchComponents = false;
        rule.row2.matchDurability = true;
        ItemStack damaged = new ItemStack(Items.DIAMOND_PICKAXE);
        damaged.setDamageValue(9);
        rule.row2.setSlot(8, damaged);
        rule.setSearch("#c:ingots !#c:copper | @create");
        OutputClassification restored = OutputClassification.fromJson(
                JsonParser.parseString(rule.toJson().toString()));
        assertFalse(restored.row2.whitelist);
        assertFalse(restored.row2.matchComponents);
        assertTrue(restored.row2.matchDurability);
        assertTrue(ItemStack.isSameItemSameComponents(damaged, restored.row2.getSlot(8)));
        assertTrue(restored.row1.getSlot(0).isEmpty());
        assertTrue(restored.matches(Items.DIAMOND_PICKAXE.getDefaultInstance(), 1L) == false);
        // The migrated text expression still positively selects ingots; row2 is only a veto.
        assertTrue(restored.matches(IRON, 2L));
    }

    @Test
    void onlyExactWhitelistRowsAreEligibleForDirectExtraction() {
        OutputClassification rule = new OutputClassification();
        assertTrue(rule.directWhitelistStacks().isPresent(), "empty positive selection is a direct no-op");
        assertTrue(rule.directWhitelistStacks().orElseThrow().isEmpty());

        rule.row1.setSlot(0, IRON);
        rule.row1.setSlot(4, GOLD);
        assertTrue(rule.directWhitelistStacks().isPresent());
        assertEquals(2, rule.directWhitelistStacks().orElseThrow().size());
        assertTrue(ItemStack.isSameItemSameComponents(IRON, rule.directWhitelistStacks().orElseThrow().get(0)));

        // A blacklist does not prevent direct extraction: it is checked against each candidate.
        rule.row2.whitelist = false;
        rule.row2.matchComponents = false;
        rule.row2.matchDurability = false;
        rule.row2.setSlot(0, GOLD);
        assertTrue(rule.directWhitelistStacks().isPresent());
        assertFalse(rule.matches(GOLD, 2L));

        // Any positive term that can match unknown variants requires searching stored contents.
        rule.row1.matchDurability = false;
        assertTrue(rule.directWhitelistStacks().isEmpty(), "ignoring durability is a range match");
        rule.row1.matchDurability = true;
        rule.row1.matchComponents = false;
        assertTrue(rule.directWhitelistStacks().isEmpty(), "ignoring components is a fuzzy item match");
        rule.row1.matchComponents = true;
        rule.setSearch("*");
        assertTrue(rule.directWhitelistStacks().isEmpty(), "text search always requires scanning");
        rule.setSearch("");
        assertTrue(rule.directWhitelistStacks().isPresent());
        rule.legacyKeyId = 7L;
        assertTrue(rule.directWhitelistStacks().isEmpty(), "legacy exact type has its own direct path");
    }
}
