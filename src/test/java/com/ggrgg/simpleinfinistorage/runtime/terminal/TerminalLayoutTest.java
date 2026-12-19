package com.ggrgg.simpleinfinistorage.runtime.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class TerminalLayoutTest {
    @Test
    void layoutFitsSmallestCommonGuiHeightAndCentres() {
        TerminalLayout layout = new TerminalLayout(427, 240);
        assertEquals(4, layout.top());
        assertEquals((427 - TerminalLayout.WIDTH) / 2, layout.left());
        org.junit.jupiter.api.Assertions.assertTrue(layout.top() + TerminalLayout.HEIGHT <= 240);
    }

    @Test
    void everyStorageSlotHitMatchesItsIndexAtBothEdges() {
        TerminalLayout layout = new TerminalLayout(640, 360);
        for (int i = 0; i < 45; i++) {
            int x = layout.storageX(i);
            int y = layout.storageY(i);
            TerminalLayout.Hit hit = layout.hit(x + 0.1, y + 0.1);
            assertEquals(TerminalLayout.Kind.STORAGE, hit.kind());
            assertEquals(i, hit.index());
            hit = layout.hit(x + TerminalLayout.CELL - 0.1, y + TerminalLayout.CELL - 0.1);
            assertEquals(i, hit.index());
        }
        assertNull(layout.hit(layout.storageX(0) - 1, layout.storageY(0)));
        assertNull(layout.hit(layout.storageX(0), layout.storageY(0) - 1));
        assertNull(layout.hit(layout.storageX(8) + TerminalLayout.CELL, layout.storageY(8)));
    }

    @Test
    void craftingResultAndPlayerSlotsDoNotOverlap() {
        TerminalLayout layout = new TerminalLayout(640, 360);
        for (int i = 0; i < 9; i++) {
            TerminalLayout.Hit hit = layout.hit(layout.craftX(i) + 5, layout.craftY(i) + 5);
            assertEquals(TerminalLayout.Kind.CRAFT, hit.kind());
            assertEquals(i, hit.index());
        }
        assertEquals(TerminalLayout.Kind.RESULT, layout.hit(layout.resultX() + 11, layout.resultY() + 11).kind());
        for (int i = 0; i < 36; i++) {
            TerminalLayout.Hit hit = layout.hit(layout.playerX(i) + 5, layout.playerY(i) + 5);
            assertEquals(TerminalLayout.Kind.PLAYER, hit.kind());
            assertEquals(i, hit.index());
        }
        // Hotbar row 0..8 sits at the bottom; main inventory 9..35 sits above it.
        assertEquals(layout.top() + 180, layout.playerY(35));
        assertEquals(layout.top() + 204, layout.playerY(0));
        assertEquals(layout.top() + 140, layout.playerY(9));
    }
}
