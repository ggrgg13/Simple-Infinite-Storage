package com.ggrgg.simpleinfinistorage.runtime.terminal;

/**
 * Client-free geometry of the terminal window. Coordinates of slots are item origins relative to
 * the window's top-left corner, matching vanilla {@code Slot.x}/{@code Slot.y}; backgrounds sit
 * one pixel above and to the left. Keeping arithmetic here lets unit tests cover every boundary
 * without launching a renderer.
 *
 * <p>The composition follows the familiar storage-terminal silhouette: a narrow control rail on
 * the left, a search header over a five-row item grid, a crafting section below it and the player
 * inventory at the bottom. All art is original and uses the vanilla container palette.</p>
 */
public final class TerminalLayout {
    public static final int WIDTH = 246;
    public static final int HEIGHT = 294;

    /** Left edge of the light container body; the area to its left is the control rail. */
    public static final int BODY_X = 24;
    public static final int BODY_WIDTH = 222;

    public static final int STORAGE_COLS = 9;
    public static final int STORAGE_ROWS = 5;
    public static final int STORAGE_SLOTS = STORAGE_COLS * STORAGE_ROWS;
    /** Vanilla slot pitch: an 18x18 frame containing a 16x16 item area. */
    public static final int CELL = 18;

    /** Item origin of storage slot zero. Background frame starts at x-1, y-1. */
    public static final int STORAGE_ORIGIN_X = 55;
    public static final int STORAGE_ORIGIN_Y = 31;
    public static final int CRAFT_ORIGIN_X = 37;
    public static final int CRAFT_ORIGIN_Y = 141;
    public static final int RESULT_ORIGIN_X = 121;
    public static final int RESULT_ORIGIN_Y = 159;
    public static final int PLAYER_ORIGIN_X = 55;
    public static final int PLAYER_MAIN_ORIGIN_Y = 215;
    public static final int PLAYER_HOTBAR_ORIGIN_Y = 273;

    public static final int SEARCH_X = 142;
    public static final int SEARCH_Y = 7;
    public static final int SEARCH_WIDTH = 94;
    public static final int SEARCH_HEIGHT = 16;

    /** Rail buttons are vanilla widgets and use their normal 20px height. */
    public static final int RAIL_BUTTON_X = 1;
    public static final int RAIL_BUTTON_WIDTH = 20;
    public static final int RAIL_BUTTON_HEIGHT = 20;
    public static final int RAIL_FIRST_BUTTON_Y = 30;
    public static final int RAIL_BUTTON_STEP = 22;

    public static final int CLEAR_BUTTON_X = 150;
    public static final int CLEAR_BUTTON_Y = 146;
    public static final int CLEAR_BUTTON_WIDTH = 80;

    public static final int LABEL_X = 36;
    public static final int CRAFT_LABEL_Y = 127;
    public static final int PAGE_LABEL_X = 150;
    public static final int PAGE_LABEL_Y = 128;
    public static final int STATUS_X = 150;
    public static final int STATUS_Y = 172;
    public static final int STATUS_WIDTH = 80;
    public static final int INVENTORY_LABEL_X = 32;
    public static final int INVENTORY_LABEL_Y = 201;
    public static final int TITLE_X = 32;
    public static final int TITLE_Y = 10;

    /** Crafting result is a single 16x16 item cell, treated like one vanilla slot for hit tests. */
    public static final int RESULT_CELL = 18;

    public enum Kind {
        STORAGE,
        CRAFT,
        RESULT,
        PLAYER
    }

    public record Hit(Kind kind, int index, int x, int y, int size) {
        public boolean inside(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size;
        }
    }

    private final int left;
    private final int top;

    public TerminalLayout(int screenWidth, int screenHeight) {
        this.left = Math.max(0, (screenWidth - WIDTH) / 2);
        this.top = Math.max(0, (screenHeight - HEIGHT) / 2);
    }

    public int left() {
        return left;
    }

    public int top() {
        return top;
    }

    public int storageX(int index) {
        return left + STORAGE_ORIGIN_X + Math.floorMod(index, STORAGE_COLS) * CELL;
    }

    public int storageY(int index) {
        return top + STORAGE_ORIGIN_Y + Math.floorDiv(index, STORAGE_COLS) * CELL;
    }

    public int craftX(int index) {
        return left + CRAFT_ORIGIN_X + Math.floorMod(index, 3) * CELL;
    }

    public int craftY(int index) {
        return top + CRAFT_ORIGIN_Y + Math.floorDiv(index, 3) * CELL;
    }

    public int resultX() {
        return left + RESULT_ORIGIN_X;
    }

    public int resultY() {
        return top + RESULT_ORIGIN_Y;
    }

    public int playerX(int inventoryIndex) {
        return left + PLAYER_ORIGIN_X + Math.floorMod(inventoryIndex, 9) * CELL;
    }

    /** Inventory indices 0..8 are the hotbar; 9..35 are the three main inventory rows. */
    public int playerY(int inventoryIndex) {
        if (inventoryIndex < 9) {
            return top + PLAYER_HOTBAR_ORIGIN_Y;
        }
        return top + PLAYER_MAIN_ORIGIN_Y + ((inventoryIndex - 9) / 9) * CELL;
    }

    public int searchX() {
        return left + SEARCH_X;
    }

    public int searchY() {
        return top + SEARCH_Y;
    }

    /** Returns the slot under the cursor using the full 18x18 frame, or null on unused space. */
    public Hit hit(double mouseX, double mouseY) {
        for (int i = 0; i < STORAGE_SLOTS; i++) {
            Hit hit = hitCell(Kind.STORAGE, i, storageX(i), storageY(i), CELL, mouseX, mouseY);
            if (hit != null) {
                return hit;
            }
        }
        for (int i = 0; i < 9; i++) {
            Hit hit = hitCell(Kind.CRAFT, i, craftX(i), craftY(i), CELL, mouseX, mouseY);
            if (hit != null) {
                return hit;
            }
        }
        Hit result = hitCell(Kind.RESULT, 0, resultX(), resultY(), RESULT_CELL, mouseX, mouseY);
        if (result != null) {
            return result;
        }
        for (int i = 0; i < 36; i++) {
            Hit hit = hitCell(Kind.PLAYER, i, playerX(i), playerY(i), CELL, mouseX, mouseY);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    private static Hit hitCell(Kind kind, int index, int itemX, int itemY, int size, double mouseX, double mouseY) {
        int x = itemX - 1;
        int y = itemY - 1;
        if (mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size) {
            return new Hit(kind, index, x, y, size);
        }
        return null;
    }
}
