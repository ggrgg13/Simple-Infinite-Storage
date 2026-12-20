package com.ggrgg.simpleinfinistorage.runtime.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TerminalLayoutTest {
    @Test
    void compactWindowCentresAndShrinksBothAxes() {
        TerminalLayout layout = new TerminalLayout(640, 336);
        assertEquals((640 - TerminalLayout.WIDTH) / 2, layout.left());
        assertEquals((336 - TerminalLayout.HEIGHT) / 2, layout.top());
        assertTrue(layout.left() + TerminalLayout.WIDTH <= 640);
        assertTrue(layout.top() + TerminalLayout.HEIGHT <= 336);
        // Narrower and shorter than the previous 246x294 draft, while showing more storage rows.
        assertEquals(214, TerminalLayout.WIDTH);
        assertEquals(286, TerminalLayout.HEIGHT);
        assertEquals(TerminalLayout.BODY_X + TerminalLayout.BODY_WIDTH, TerminalLayout.WIDTH);
        assertEquals(24, TerminalLayout.BODY_X);
        assertEquals(190, TerminalLayout.BODY_WIDTH);
        assertEquals(63, TerminalLayout.STORAGE_SLOTS);
        assertEquals(7, TerminalLayout.STORAGE_ROWS);
        assertEquals(9, TerminalLayout.STORAGE_COLS);
    }

    @Test
    void searchIsLeftAlignedWithTheStorageGridAndBodyInterior() {
        assertEquals(TerminalLayout.BODY_X + 14, TerminalLayout.SEARCH_X);
        assertEquals(TerminalLayout.STORAGE_ORIGIN_X - 1, TerminalLayout.SEARCH_X);
        assertTrue(TerminalLayout.SEARCH_X < TerminalLayout.BODY_X + TerminalLayout.BODY_WIDTH / 2);
        assertEquals(4, TerminalLayout.SEARCH_Y);
        assertEquals(132, TerminalLayout.SEARCH_WIDTH);
        assertEquals(16, TerminalLayout.SEARCH_HEIGHT);
        // Search sits above the first storage row without overlapping it.
        assertTrue(TerminalLayout.SEARCH_Y + TerminalLayout.SEARCH_HEIGHT
                <= TerminalLayout.STORAGE_ORIGIN_Y - 1);
    }

    @Test
    void everyVisibleStorageSlotUsesTheFullFrameAndKeepsItsIndex() {
        TerminalLayout layout = new TerminalLayout(640, 360);
        for (int i = 0; i < TerminalLayout.STORAGE_SLOTS; i++) {
            int x = layout.storageX(i);
            int y = layout.storageY(i);
            assertEquals(layout.left() + 39 + (i % 9) * 18, x);
            assertEquals(layout.top() + 23 + (i / 9) * 18, y);
            TerminalLayout.Hit topLeft = layout.hit(x - 0.9, y - 0.9);
            assertNotNull(topLeft);
            assertEquals(TerminalLayout.Kind.STORAGE, topLeft.kind());
            assertEquals(i, topLeft.index());
            TerminalLayout.Hit bottomRight = layout.hit(x + 16.9, y + 16.9);
            assertNotNull(bottomRight);
            assertEquals(i, bottomRight.index());
        }
        assertNull(layout.hit(layout.storageX(0) - 1.1, layout.storageY(0)));
        assertNull(layout.hit(layout.storageX(0), layout.storageY(0) - 1.1));
        assertNull(layout.hit(layout.storageX(8) + 17.1, layout.storageY(8)));
        assertNull(layout.hit(layout.storageX(0), layout.storageY(62) + 17.1));
    }

    @Test
    void realCraftingGridResultAndPlayerSlotsDoNotOverlapStorage() {
        TerminalLayout layout = new TerminalLayout(640, 360);
        assertEquals(layout.left() + 39, layout.craftX(0));
        assertEquals(layout.top() + 151, layout.craftY(0));
        for (int i = 0; i < 9; i++) {
            TerminalLayout.Hit hit = layout.hit(layout.craftX(i) + 5, layout.craftY(i) + 5);
            assertNotNull(hit);
            assertEquals(TerminalLayout.Kind.CRAFT, hit.kind());
            assertEquals(i, hit.index());
        }
        assertEquals(layout.left() + 120, layout.resultX());
        assertEquals(layout.top() + 169, layout.resultY());
        TerminalLayout.Hit result = layout.hit(layout.resultX() - 0.9, layout.resultY() + 16.9);
        assertNotNull(result);
        assertEquals(TerminalLayout.Kind.RESULT, result.kind());
        for (int i = 0; i < 36; i++) {
            TerminalLayout.Hit hit = layout.hit(layout.playerX(i) + 5, layout.playerY(i) + 5);
            assertNotNull(hit);
            assertEquals(TerminalLayout.Kind.PLAYER, hit.kind(), "inventory index " + i);
            assertEquals(i, hit.index());
        }
        // Slots touch vertically in the compact layout only via their 18px frames; the storage
        // viewport ends above the crafting grid and the player inventory below it.
        int lastStorageBottom = layout.storageY(62) + 16;
        assertTrue(lastStorageBottom <= layout.craftY(0) - 1);
        int lastCraftBottom = layout.craftY(8) + 16;
        assertTrue(lastCraftBottom <= layout.playerY(9) - 1);
    }

    @Test
    void playerInventoryKeepsItsNineColumnsThreeMainRowsAndHotbarSpacing() {
        TerminalLayout layout = new TerminalLayout(640, 360);
        int left = layout.left();
        int top = layout.top();
        assertEquals(left + 39, layout.playerX(0));
        assertEquals(top + 267, layout.playerY(0));
        assertEquals(top + 267, layout.playerY(8));
        assertEquals(left + 39, layout.playerX(9));
        assertEquals(top + 209, layout.playerY(9));
        assertEquals(left + 39, layout.playerX(18));
        assertEquals(top + 227, layout.playerY(18));
        assertEquals(left + 39 + 8 * 18, layout.playerX(35));
        assertEquals(top + 245, layout.playerY(35));
        // Same 18px slot pitch and four-pixel background gap as vanilla inventory layout; the
        // two item origins are therefore six pixels apart after their 16px icons.
        assertEquals(18, layout.playerX(1) - layout.playerX(0));
        assertEquals(18, layout.playerX(35) - layout.playerX(34));
        assertEquals(layout.playerY(17) + 18, layout.playerY(18));
        assertEquals(4, (layout.playerY(0) - 1) - ((layout.playerY(35) - 1) + 18));
        assertEquals(6, layout.playerY(0) - (layout.playerY(35) + 16));
    }

    @Test
    void scrollbarThumbIsProportionalClampedAndRoundTrips() {
        assertEquals(0, TerminalLayout.maxFirstRow(0));
        assertEquals(0, TerminalLayout.maxFirstRow(63));
        assertEquals(1, TerminalLayout.maxFirstRow(64));
        assertEquals(937, TerminalLayout.maxFirstRow(1000));
        assertEquals(126, TerminalLayout.scrollThumbHeight(0));
        assertEquals(126, TerminalLayout.scrollThumbHeight(63));
        assertEquals(124, TerminalLayout.scrollThumbHeight(64));
        assertEquals(13, TerminalLayout.scrollThumbHeight(630));
        assertEquals(12, TerminalLayout.scrollThumbHeight(1_000_000), "minimum grab size");
        assertEquals(TerminalLayout.SCROLLBAR_Y, TerminalLayout.scrollThumbY(63, 999));
        assertEquals(TerminalLayout.SCROLLBAR_Y, TerminalLayout.scrollThumbY(630, 0));
        assertEquals(TerminalLayout.SCROLLBAR_Y + 126 - 13, TerminalLayout.scrollThumbY(630, 567));
        assertEquals(0, TerminalLayout.firstRowForThumbY(630, TerminalLayout.scrollThumbY(630, 0)));
        assertEquals(567, TerminalLayout.firstRowForThumbY(630, TerminalLayout.scrollThumbY(630, 567)));
        for (int first : new int[]{0, 1, 50, 200, 283, 500, 566, 567}) {
            int thumbY = TerminalLayout.scrollThumbY(630, first);
            int roundTrip = TerminalLayout.firstRowForThumbY(630, thumbY);
            assertTrue(Math.abs(roundTrip - first) <= 2, first + " -> " + thumbY + " -> " + roundTrip);
        }
        // Dragging beyond either end clamps to the track.
        assertEquals(0, TerminalLayout.firstRowForThumbY(630, -1000));
        assertEquals(567, TerminalLayout.firstRowForThumbY(630, 10000));
    }

    @Test
    void wheelScrollingMovesOneRowAndClampsAtEnds() {
        assertEquals(0, TerminalLayout.scrolledFirstRow(63, 0, 1));
        assertEquals(1, TerminalLayout.scrolledFirstRow(64, 0, 1));
        assertEquals(0, TerminalLayout.scrolledFirstRow(64, 0, -1));
        assertEquals(567, TerminalLayout.scrolledFirstRow(630, 566, 1));
        assertEquals(567, TerminalLayout.scrolledFirstRow(630, 567, 1));
        assertEquals(566, TerminalLayout.scrolledFirstRow(630, 567, -1));
        assertEquals(0, TerminalLayout.scrolledFirstRow(0, 0, 1));
    }
}
