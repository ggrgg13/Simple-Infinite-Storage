package com.ggrgg.simpleinfinistorage.runtime.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TerminalLayoutTest {
    @Test
    void dynamicRowsFitEveryGuiScaleIncludingGuiFour() {
        assertEquals(214, TerminalLayout.WIDTH);
        int gui4 = 252;
        int rows = TerminalLayout.rowsForScreenHeight(gui4);
        assertTrue(rows >= 3 && rows <= 5);
        TerminalLayout layout = new TerminalLayout(480, gui4, rows);
        assertTrue(layout.top() >= 0);
        assertTrue(layout.top() + layout.height() <= gui4, "bottom bevel/padding must stay on screen");
        assertEquals(rows * 9, layout.storageSlots());
        assertEquals(162 + rows * 18, layout.height());
        assertTrue(TerminalLayout.rowsForScreenHeight(336) > rows);
        assertEquals(TerminalLayout.MAX_ROWS, TerminalLayout.rowsForScreenHeight(1200));
        assertEquals(TerminalLayout.MIN_ROWS, TerminalLayout.rowsForScreenHeight(100));
        // Protocol decoder limit must cover the largest viewport (the 64-row cap disconnected
        // clients when a larger GUI-scale-3 window delivered 73 stored types).
        assertEquals(108, com.ggrgg.simpleinfinistorage.network.TerminalPayloads.MAX_WINDOW_ROWS);
        for (int r = TerminalLayout.MIN_ROWS; r <= TerminalLayout.MAX_ROWS; r++) {
            assertTrue(r * TerminalLayout.STORAGE_COLS
                    <= com.ggrgg.simpleinfinistorage.network.TerminalPayloads.MAX_WINDOW_ROWS);
        }
    }

    @Test
    void slotsMoveWithRowCountAndNeverOverlap() {
        for (int rows : new int[]{1, 4, 7, 12}) {
            TerminalLayout layout = new TerminalLayout(800, 800, rows);
            assertEquals(layout.top() + 25 + rows * 18, layout.craftY(0));
            assertEquals(layout.top() + 43 + rows * 18, layout.resultY());
            assertEquals(layout.top() + 83 + rows * 18, layout.playerY(9));
            assertEquals(layout.top() + 141 + rows * 18, layout.playerY(0));
            assertEquals(rows * 18, layout.scrollbarHeight());
            assertTrue(layout.storageY(layout.storageSlots() - 1) + 16 < layout.craftY(0));
            assertTrue(layout.craftY(8) + 16 < layout.playerY(9));
            assertTrue(layout.playerY(35) + 16 < layout.playerY(0));
            assertEquals(5, layout.height() - ((layout.playerY(0) - layout.top()) + 16));
            TerminalLayout.Hit hit = layout.hit(layout.storageX(0), layout.storageY(0));
            assertEquals(TerminalLayout.Kind.STORAGE, hit.kind());
        }
    }

    @Test
    void searchIsLeftAlignedWithoutOverlappingStorage() {
        TerminalLayout layout = new TerminalLayout(640, 360, 7);
        assertEquals(TerminalLayout.BODY_X + 14, TerminalLayout.SEARCH_X);
        assertEquals(TerminalLayout.STORAGE_ORIGIN_X - 1, TerminalLayout.SEARCH_X);
        assertTrue(TerminalLayout.SEARCH_Y + TerminalLayout.SEARCH_HEIGHT <= TerminalLayout.STORAGE_ORIGIN_Y - 2);
    }

    @Test
    void craftingActionsAreSquareAndSitBesideTheResult() {
        for (int rows = TerminalLayout.MIN_ROWS; rows <= TerminalLayout.MAX_ROWS; rows++) {
            TerminalLayout layout = new TerminalLayout(800, 800, rows);
            int actionY = layout.top() + TerminalLayout.CRAFT_ACTION_Y + rows * TerminalLayout.CELL;
            int clearX = layout.left() + TerminalLayout.CRAFT_CLEAR_X;
            int refillX = layout.left() + TerminalLayout.CRAFT_REFILL_X;
            assertEquals(20, TerminalLayout.CRAFT_ACTION_SIZE);
            assertTrue(clearX >= layout.resultX() + TerminalLayout.CELL);
            assertTrue(refillX + TerminalLayout.CRAFT_ACTION_SIZE <= layout.left() + TerminalLayout.WIDTH);
            assertEquals(TerminalLayout.CRAFT_ACTION_GAP, refillX - clearX - TerminalLayout.CRAFT_ACTION_SIZE);
            assertTrue(actionY >= layout.resultY() - 1 && actionY + TerminalLayout.CRAFT_ACTION_SIZE
                    <= layout.craftY(8) + TerminalLayout.CELL, "actions stay in the crafting bay, clear of inventory");
        }
    }

    @Test
    void scrollbarAndWheelMoveWholeVisualRows() {
        assertEquals(12, TerminalLayout.totalVisualRows(100));
        assertEquals(5, TerminalLayout.maxFirstRow(100, 7));
        assertEquals(1, TerminalLayout.scrolledFirstRow(100, 7, 0, 1), "one notch is one row, not one item");
        assertEquals(0, TerminalLayout.scrolledFirstRow(100, 7, 0, -1));
        assertEquals(5, TerminalLayout.scrolledFirstRow(100, 7, 5, 1));
        assertEquals(0, TerminalLayout.maxFirstRow(63, 7));
        assertEquals(8, TerminalLayout.scrolledFirstRow(108, 4, 10, 1));
        int track = 4 * 18;
        assertEquals(track, TerminalLayout.scrollThumbHeight(10, 4, track));
        assertTrue(TerminalLayout.scrollThumbHeight(1000, 4, track) >= TerminalLayout.SCROLLBAR_MIN_THUMB);
        int bottom = TerminalLayout.SCROLLBAR_Y + 126 - TerminalLayout.scrollThumbHeight(100, 7, 126);
        assertEquals(TerminalLayout.SCROLLBAR_Y, TerminalLayout.scrollThumbY(100, 7, 0, 126));
        assertEquals(bottom, TerminalLayout.scrollThumbY(100, 7, 5, 126));
        assertEquals(5, TerminalLayout.firstRowForThumbY(100, 7, 126, bottom));
    }
}
