package com.ggrgg.simpleinfinistorage.runtime.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TerminalLayoutTest {
    @Test
    void layoutCentresTheVanillaSizedWindowWhenHeightAllows() {
        TerminalLayout layout = new TerminalLayout(640, 336);
        assertEquals((640 - TerminalLayout.WIDTH) / 2, layout.left());
        assertEquals((336 - TerminalLayout.HEIGHT) / 2, layout.top());
        assertTrue(layout.left() + TerminalLayout.WIDTH <= 640);
        assertTrue(layout.top() + TerminalLayout.HEIGHT <= 336);
        // The narrow rails stick out to the left of the vanilla container body, like terminal tabs.
        assertTrue(layout.left() < layout.left() + TerminalLayout.BODY_X);
        assertEquals(TerminalLayout.BODY_X + TerminalLayout.BODY_WIDTH, TerminalLayout.WIDTH);
    }

    @Test
    void everyStorageSlotUsesTheFullVanillaFrameAndKeepsItsIndex() {
        TerminalLayout layout = new TerminalLayout(640, 360);
        for (int i = 0; i < TerminalLayout.STORAGE_SLOTS; i++) {
            int x = layout.storageX(i);
            int y = layout.storageY(i);
            assertEquals(layout.left() + 55 + (i % 9) * 18, x);
            assertEquals(layout.top() + 31 + (i / 9) * 18, y);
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
        // Immediately below the fifth row is the gap before the crafting bay, not storage.
        assertNull(layout.hit(layout.storageX(0), layout.storageY(44) + 17.1));
    }

    @Test
    void craftingResultAndPlayerSlotsDoNotOverlapAnyStorageSlot() {
        TerminalLayout layout = new TerminalLayout(640, 360);
        for (int i = 0; i < 9; i++) {
            TerminalLayout.Hit hit = layout.hit(layout.craftX(i) + 5, layout.craftY(i) + 5);
            assertEquals(TerminalLayout.Kind.CRAFT, hit.kind());
            assertEquals(i, hit.index());
        }
        TerminalLayout.Hit result = layout.hit(layout.resultX() - 0.9, layout.resultY() + 16.9);
        assertNotNull(result);
        assertEquals(TerminalLayout.Kind.RESULT, result.kind());
        assertEquals(0, result.index());
        for (int i = 0; i < 36; i++) {
            TerminalLayout.Hit hit = layout.hit(layout.playerX(i) + 5, layout.playerY(i) + 5);
            assertNotNull(hit);
            assertEquals(TerminalLayout.Kind.PLAYER, hit.kind(), "inventory index " + i);
            assertEquals(i, hit.index());
        }
    }

    @Test
    void playerInventoryOrderIsMainRowsThenHotbarWithVanillaSlotOrigins() {
        TerminalLayout layout = new TerminalLayout(640, 360);
        int left = layout.left();
        int top = layout.top();
        // Hotbar is inventory indices 0..8 and sits at the bottom.
        assertEquals(left + 55, layout.playerX(0));
        assertEquals(top + 273, layout.playerY(0));
        assertEquals(top + 273, layout.playerY(8));
        // Main inventory is indices 9..35, rows top to bottom.
        assertEquals(left + 55, layout.playerX(9));
        assertEquals(top + 215, layout.playerY(9));
        assertEquals(left + 55, layout.playerX(18));
        assertEquals(top + 233, layout.playerY(18));
        assertEquals(left + 55 + 8 * 18, layout.playerX(35));
        assertEquals(top + 251, layout.playerY(35));
    }

    @Test
    void menuSlotOriginsMatchTheRenderedLayoutAtZeroOffset() {
        TerminalLayout relative = new TerminalLayout(TerminalLayout.WIDTH, TerminalLayout.HEIGHT);
        assertEquals(0, relative.left());
        assertEquals(0, relative.top());
        // These are the coordinates used when the menu adds its vanilla slots.
        assertEquals(55, relative.storageX(0));
        assertEquals(31, relative.storageY(0));
        assertEquals(37, relative.craftX(0));
        assertEquals(141, relative.craftY(0));
        assertEquals(121, relative.resultX());
        assertEquals(159, relative.resultY());
        assertEquals(215, relative.playerY(9));
        assertEquals(273, relative.playerY(0));
    }
}
