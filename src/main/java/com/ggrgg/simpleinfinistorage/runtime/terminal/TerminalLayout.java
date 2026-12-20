package com.ggrgg.simpleinfinistorage.runtime.terminal;

/**
 * Client-free geometry of the compact terminal window. Coordinates of slots are item origins
 * relative to the window's top-left corner, matching vanilla {@code Slot.x}/{@code Slot.y};
 * backgrounds sit one pixel above and to the left. Keeping arithmetic here lets unit tests
 * cover slot boundaries and scrollbar geometry without launching a renderer.
 *
 * <p>The compact composition has a narrow control rail on the left and a light container body:
 * search at the top-left, a seven-row scrollable storage grid, a real 3x3 vanilla crafting grid
 * with its result on the same rows, then the unchanged nine-column player inventory and hotbar.
 * There are no static section captions. The visible storage window is fixed at 63 rows so a
 * render pass never draws more than that regardless of how many types the record holds.</p>
 */
public final class TerminalLayout {
    public static final int WIDTH = 214;
    public static final int HEIGHT = 286;

    /** Left edge of the light container body; the area to its left is the control rail. */
    public static final int BODY_X = 24;
    public static final int BODY_WIDTH = 190;

    public static final int STORAGE_COLS = 9;
    public static final int STORAGE_ROWS = 7;
    public static final int STORAGE_SLOTS = STORAGE_COLS * STORAGE_ROWS;
    /** Vanilla slot pitch: an 18x18 frame containing a 16x16 item area. */
    public static final int CELL = 18;

    /** Item origins. */
    public static final int STORAGE_ORIGIN_X = 39;
    public static final int STORAGE_ORIGIN_Y = 23;

    public static final int CRAFT_ORIGIN_X = 39;
    public static final int CRAFT_ORIGIN_Y = 151;
    public static final int RESULT_ORIGIN_X = 120;
    public static final int RESULT_ORIGIN_Y = 169;

    public static final int PLAYER_ORIGIN_X = 39;
    public static final int PLAYER_MAIN_ORIGIN_Y = 209;
    public static final int PLAYER_HOTBAR_ORIGIN_Y = 267;

    public static final int SEARCH_X = 38;
    public static final int SEARCH_Y = 4;
    public static final int SEARCH_WIDTH = 132;
    public static final int SEARCH_HEIGHT = 16;

    /**
     * Rail buttons are vanilla widgets. Four compact symbol buttons sit beside the upper rows:
     * sort by name, amount and item ID, then clear the real crafting grid back to storage.
     */
    public static final int RAIL_BUTTON_X = 1;
    public static final int RAIL_BUTTON_WIDTH = 20;
    public static final int RAIL_BUTTON_HEIGHT = 20;
    public static final int RAIL_FIRST_BUTTON_Y = 22;
    public static final int RAIL_BUTTON_STEP = 22;

    /** Vertical scrollbar beside the storage grid. */
    public static final int SCROLLBAR_X = 205;
    public static final int SCROLLBAR_Y = 22;
    public static final int SCROLLBAR_WIDTH = 6;
    public static final int SCROLLBAR_HEIGHT = 126;
    public static final int SCROLLBAR_MIN_THUMB = 12;
    /** Transient notices are drawn as an overlay over the storage grid, not as static labels. */
    public static final int NOTICE_MAX_WIDTH = 146;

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

    public int scrollbarLeft() {
        return left + SCROLLBAR_X;
    }

    public int scrollbarTop() {
        return top + SCROLLBAR_Y;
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
        Hit result = hitCell(Kind.RESULT, 0, resultX(), resultY(), CELL, mouseX, mouseY);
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

    // ------------------------------------------------------------------
    // Scrollbar arithmetic (all rows are counted from zero)
    // ------------------------------------------------------------------

    /** Largest first visible row that still fills the viewport, or zero when everything fits. */
    public static int maxFirstRow(int totalRows) {
        return Math.max(0, totalRows - STORAGE_SLOTS);
    }

    /** Thumb height is proportional to the visible fraction, with a usable minimum. */
    public static int scrollThumbHeight(int totalRows) {
        if (totalRows <= 0) {
            return SCROLLBAR_HEIGHT;
        }
        int visible = Math.min(totalRows, STORAGE_SLOTS);
        int proportional = (int) Math.round(SCROLLBAR_HEIGHT * (double) visible / totalRows);
        return Math.max(SCROLLBAR_MIN_THUMB, Math.min(SCROLLBAR_HEIGHT, proportional));
    }

    /** Thumb top in window-relative coordinates for a first-row offset. */
    public static int scrollThumbY(int totalRows, int firstRow) {
        int height = scrollThumbHeight(totalRows);
        int range = SCROLLBAR_HEIGHT - height;
        int maxFirst = maxFirstRow(totalRows);
        if (range <= 0 || maxFirst <= 0) {
            return SCROLLBAR_Y;
        }
        int clamped = Math.max(0, Math.min(maxFirst, firstRow));
        return SCROLLBAR_Y + (int) Math.round(range * (double) clamped / maxFirst);
    }

    /** Inverse of {@link #scrollThumbY}: which first row a dragged thumb top represents. */
    public static int firstRowForThumbY(int totalRows, double thumbTop) {
        int height = scrollThumbHeight(totalRows);
        int range = SCROLLBAR_HEIGHT - height;
        int maxFirst = maxFirstRow(totalRows);
        if (range <= 0 || maxFirst <= 0) {
            return 0;
        }
        double clamped = Math.max(SCROLLBAR_Y, Math.min(SCROLLBAR_Y + range, thumbTop));
        return (int) Math.round(maxFirst * ((clamped - SCROLLBAR_Y) / range));
    }

    /** Target first row for one wheel notch; positive delta scrolls toward the end. */
    public static int scrolledFirstRow(int totalRows, int currentFirstRow, int deltaRows) {
        int maxFirst = maxFirstRow(totalRows);
        return Math.max(0, Math.min(maxFirst, currentFirstRow + deltaRows));
    }
}
