package com.ggrgg.simpleinfinistorage.runtime.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import net.minecraft.world.inventory.ClickType;

class StorageClickActionTest {
    @Test
    void leftClickPicksUpStackOrDepositsEverythingHeld() {
        assertEquals(StorageClickAction.PICKUP_STACK,
                StorageClickAction.resolve(ClickType.PICKUP, 0, true));
        assertEquals(StorageClickAction.DEPOSIT_ALL,
                StorageClickAction.resolve(ClickType.PICKUP, 0, false));
    }

    @Test
    void rightClickPicksUpHalfOrDepositsOne() {
        assertEquals(StorageClickAction.PICKUP_HALF,
                StorageClickAction.resolve(ClickType.PICKUP, 1, true));
        assertEquals(StorageClickAction.DEPOSIT_ONE,
                StorageClickAction.resolve(ClickType.PICKUP, 1, false));
    }

    @Test
    void shiftLeftMovesOneStackAndShiftRightPicksUpOne() {
        assertEquals(StorageClickAction.MOVE_STACK_TO_PLAYER,
                StorageClickAction.resolve(ClickType.QUICK_MOVE, 0, true));
        assertEquals(StorageClickAction.PICKUP_ONE,
                StorageClickAction.resolve(ClickType.QUICK_MOVE, 1, true));
        // Shift-right with a held item still resolves to PICKUP_ONE; the service only tops up a
        // matching carried stack and otherwise leaves it untouched, as AE2 does.
        assertEquals(StorageClickAction.PICKUP_ONE,
                StorageClickAction.resolve(ClickType.QUICK_MOVE, 1, false));
    }

    @Test
    void pickItemDuplicatesStoredTypeInCreative() {
        assertEquals(StorageClickAction.CREATIVE_DUPLICATE,
                StorageClickAction.resolve(ClickType.CLONE, 2, true));
    }

    @Test
    void numberKeysDropsDoubleClickAndDragNeverActOnStorage() {
        for (int button = 0; button < 9; button++) {
            assertEquals(StorageClickAction.NONE, StorageClickAction.resolve(ClickType.SWAP, button, true));
        }
        assertEquals(StorageClickAction.NONE, StorageClickAction.resolve(ClickType.THROW, 0, true));
        assertEquals(StorageClickAction.NONE, StorageClickAction.resolve(ClickType.PICKUP_ALL, 0, true));
        for (int button = 0; button <= 10; button++) {
            assertEquals(StorageClickAction.NONE, StorageClickAction.resolve(ClickType.QUICK_CRAFT, button, true));
        }
    }

    @Test
    void unknownMouseButtonsAreIgnored() {
        for (int button : new int[]{-1, 2, 3, 4, 8}) {
            assertEquals(StorageClickAction.NONE, StorageClickAction.resolve(ClickType.PICKUP, button, true));
            assertEquals(StorageClickAction.NONE, StorageClickAction.resolve(ClickType.QUICK_MOVE, button, true));
        }
    }
}
