package com.ggrgg.simpleinfinistorage.runtime.terminal;

/**
 * Client-free geometry of the compact terminal. The visible storage row count is chosen from
 * the actual logical screen height so the entire window, including its bottom bevel/padding,
 * always stays on screen at any GUI scale. Slots are vanilla 18px frames; the crafting grid is
 * a real 3x3 menu group aligned with the storage grid's left edge, and the player inventory
 * keeps its nine-column main rows and hotbar.
 */
public final class TerminalLayout {
    public static final int WIDTH = 214;
    public static final int MIN_ROWS = 1;
    public static final int DEFAULT_ROWS = 7;
    public static final int MAX_ROWS = 12;
    /** Height for the default seven-row layout. */
    public static final int HEIGHT = heightForRows(DEFAULT_ROWS);

    public static final int BODY_X = 24;
    public static final int BODY_WIDTH = 190;
    public static final int STORAGE_COLS = 9;
    public static final int CELL = 18;
    public static final int STORAGE_ORIGIN_X = 39;
    public static final int STORAGE_ORIGIN_Y = 23;
    public static final int CRAFT_ORIGIN_X = 39;
    public static final int RESULT_ORIGIN_X = 120;
    /** Crafting-bay actions are square vanilla buttons right-aligned beside the result slot. */
    public static final int CRAFT_ACTION_SIZE = 20;
    public static final int CRAFT_ACTION_GAP = 4;
    public static final int CRAFT_CLEAR_X = 164;
    public static final int CRAFT_REFILL_X = CRAFT_CLEAR_X + CRAFT_ACTION_SIZE + CRAFT_ACTION_GAP;
    public static final int CRAFT_ACTION_Y = 42;
    public static final int PLAYER_ORIGIN_X = 39;
    public static final int SEARCH_X = 38;
    public static final int SEARCH_Y = 4;
    public static final int SEARCH_WIDTH = 132;
    public static final int SEARCH_HEIGHT = 16;
    public static final int RAIL_BUTTON_X = 1;
    public static final int RAIL_BUTTON_WIDTH = 20;
    public static final int RAIL_BUTTON_HEIGHT = 20;
    public static final int RAIL_FIRST_BUTTON_Y = 22;
    public static final int RAIL_BUTTON_STEP = 22;
    public static final int SCROLLBAR_X = 205;
    public static final int SCROLLBAR_Y = 22;
    public static final int SCROLLBAR_WIDTH = 6;
    public static final int SCROLLBAR_MIN_THUMB = 12;
    public static final int NOTICE_MAX_WIDTH = 146;

    /** Header/search (22px), craft gap/3 rows/gap (58px), player inventory/hotbar (76px), bottom padding (6px). */
    private static final int NON_STORAGE_HEIGHT = 162;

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

    private final int rows;
    private final int left;
    private final int top;
    private final int height;
    private final int scrollbarHeight;

    public TerminalLayout(int screenWidth, int screenHeight) {
        this(screenWidth, screenHeight, DEFAULT_ROWS);
    }

    public TerminalLayout(int screenWidth, int screenHeight, int requestedRows) {
        this.rows = Math.max(MIN_ROWS, Math.min(MAX_ROWS, requestedRows));
        this.height = heightForRows(this.rows);
        this.scrollbarHeight = this.rows * CELL;
        this.left = Math.max(0, (screenWidth - WIDTH) / 2);
        this.top = Math.max(0, (screenHeight - this.height) / 2);
    }

    public static int heightForRows(int rows) {
        int clamped = Math.max(MIN_ROWS, Math.min(MAX_ROWS, rows));
        return NON_STORAGE_HEIGHT + clamped * CELL;
    }

    /** Largest row count whose complete window fits with a small safety margin. */
    public static int rowsForScreenHeight(int screenHeight) {
        int available = screenHeight - NON_STORAGE_HEIGHT - 4;
        return Math.max(MIN_ROWS, Math.min(MAX_ROWS, Math.floorDiv(available, CELL)));
    }

    public int rows() {
        return rows;
    }

    public int storageSlots() {
        return rows * STORAGE_COLS;
    }

    public int height() {
        return height;
    }

    public int scrollbarHeight() {
        return scrollbarHeight;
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
        return top + 25 + rows * CELL + Math.floorDiv(index, 3) * CELL;
    }

    public int resultX() {
        return left + RESULT_ORIGIN_X;
    }

    public int resultY() {
        return top + 43 + rows * CELL;
    }

    public int playerX(int inventoryIndex) {
        return left + PLAYER_ORIGIN_X + Math.floorMod(inventoryIndex, 9) * CELL;
    }

    public int playerY(int inventoryIndex) {
        if (inventoryIndex < 9) {
            return top + 141 + rows * CELL;
        }
        return top + 83 + rows * CELL + ((inventoryIndex - 9) / 9) * CELL;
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

    public Hit hit(double mouseX, double mouseY) {
        for (int i = 0; i < storageSlots(); i++) {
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

    // Scroll offsets are measured in visual grid rows, never individual items.
    public static int totalVisualRows(int totalItems) {
        return Math.max(0, (totalItems + STORAGE_COLS - 1) / STORAGE_COLS);
    }

    public static int maxFirstRow(int totalItems, int visibleRows) {
        return Math.max(0, totalVisualRows(totalItems) - Math.max(1, visibleRows));
    }

    public static int scrollThumbHeight(int totalItems, int visibleRows, int trackHeight) {
        int totalRows = totalVisualRows(totalItems);
        if (totalRows <= 0) {
            return trackHeight;
        }
        int visible = Math.min(totalRows, visibleRows);
        int proportional = (int) Math.round(trackHeight * (double) visible / totalRows);
        return Math.max(SCROLLBAR_MIN_THUMB, Math.min(trackHeight, proportional));
    }

    public static int scrollThumbY(int totalItems, int visibleRows, int firstRow, int trackHeight) {
        int height = scrollThumbHeight(totalItems, visibleRows, trackHeight);
        int range = trackHeight - height;
        int totalRows = totalVisualRows(totalItems);
        int maxFirst = Math.max(0, totalRows - Math.max(1, visibleRows));
        if (range <= 0 || maxFirst <= 0) {
            return SCROLLBAR_Y;
        }
        int clamped = Math.max(0, Math.min(maxFirst, firstRow));
        return SCROLLBAR_Y + (int) Math.round(range * (double) clamped / maxFirst);
    }

    public static int firstRowForThumbY(int totalItems, int visibleRows, int trackHeight, double thumbTop) {
        int height = scrollThumbHeight(totalItems, visibleRows, trackHeight);
        int range = trackHeight - height;
        int totalRows = totalVisualRows(totalItems);
        int maxFirst = Math.max(0, totalRows - Math.max(1, visibleRows));
        if (range <= 0 || maxFirst <= 0) {
            return 0;
        }
        double clamped = Math.max(SCROLLBAR_Y, Math.min(SCROLLBAR_Y + range, thumbTop));
        return (int) Math.round(maxFirst * ((clamped - SCROLLBAR_Y) / range));
    }

    public static int scrolledFirstRow(int totalItems, int visibleRows, int currentFirstRow, int deltaRows) {
        int maxFirst = maxFirstRow(totalItems, visibleRows);
        return Math.max(0, Math.min(maxFirst, currentFirstRow + deltaRows));
    }
}
