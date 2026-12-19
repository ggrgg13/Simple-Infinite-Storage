package com.ggrgg.simpleinfinistorage.runtime.terminal;

/**
 * Client-free hit-testing geometry for the terminal. Keeping arithmetic here lets unit tests
 * cover every boundary without launching a renderer.
 */
public final class TerminalLayout {
    public static final int WIDTH = 306;
    public static final int HEIGHT = 232;
    public static final int STORAGE_COLS = 9;
    public static final int STORAGE_ROWS = 5;
    public static final int CELL = 20;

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
        return left + 10 + (index % STORAGE_COLS) * CELL;
    }

    public int storageY(int index) {
        return top + 34 + (index / STORAGE_COLS) * CELL;
    }

    public int craftX(int index) {
        return left + 204 + (index % 3) * CELL;
    }

    public int craftY(int index) {
        return top + 50 + (index / 3) * CELL;
    }

    public int resultX() {
        return left + 276;
    }

    public int resultY() {
        return top + 68;
    }

    public int playerX(int inventoryIndex) {
        if (inventoryIndex < 9) {
            return left + 10 + inventoryIndex * CELL;
        }
        return left + 10 + ((inventoryIndex - 9) % 9) * CELL;
    }

    public int playerY(int inventoryIndex) {
        if (inventoryIndex < 9) {
            return top + 204;
        }
        return top + 140 + ((inventoryIndex - 9) / 9) * CELL;
    }

    public int searchX() {
        return left + 10;
    }

    public int searchY() {
        return top + 8;
    }

    /** Returns the slot under the cursor, or null on empty panel space. */
    public Hit hit(double mouseX, double mouseY) {
        for (int i = 0; i < STORAGE_COLS * STORAGE_ROWS; i++) {
            int x = storageX(i);
            int y = storageY(i);
            if (mouseX >= x && mouseX < x + CELL && mouseY >= y && mouseY < y + CELL) {
                return new Hit(Kind.STORAGE, i, x, y, CELL);
            }
        }
        for (int i = 0; i < 9; i++) {
            int x = craftX(i);
            int y = craftY(i);
            if (mouseX >= x && mouseX < x + CELL && mouseY >= y && mouseY < y + CELL) {
                return new Hit(Kind.CRAFT, i, x, y, CELL);
            }
        }
        int rx = resultX();
        int ry = resultY();
        if (mouseX >= rx && mouseX < rx + 22 && mouseY >= ry && mouseY < ry + 22) {
            return new Hit(Kind.RESULT, 0, rx, ry, 22);
        }
        for (int i = 0; i < 36; i++) {
            int x = playerX(i);
            int y = playerY(i);
            if (mouseX >= x && mouseX < x + CELL && mouseY >= y && mouseY < y + CELL) {
                return new Hit(Kind.PLAYER, i, x, y, CELL);
            }
        }
        return null;
    }
}
