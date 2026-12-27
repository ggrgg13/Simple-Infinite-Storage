package com.ggrgg.simpleinfinistorage.client;

import java.util.ArrayList;
import java.util.List;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.network.TerminalPayloads;
import com.ggrgg.simpleinfinistorage.runtime.terminal.AmountFormat;
import com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalLayout;
import com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalMenu;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import org.lwjgl.glfw.GLFW;

/**
 * Compact original terminal on a real vanilla container menu. Visible storage rows adapt to the
 * logical screen height so the whole panel (including bottom padding) stays in range at every
 * GUI scale. Storage is a row-scrolled fixed viewport; crafting is real vanilla 3x3 plus result.
 * Search does not steal focus by default. Wheel output belongs to vanilla/other slot mods unless
 * the cursor is over our scrollbar, which has no item under it.
 */
public final class TerminalScreen extends AbstractContainerScreen<TerminalMenu> {
    private static final int ERROR_COLOR = 0xAA0000;
    private static final int PREF_SORT_MASK = 3;
    private static final int PREF_ASCENDING = 1 << 2;
    private static final int PREF_AUTOFOCUS = 1 << 3;
    private static final int PREF_AUTOREFILL = 1 << 4;

    private final long sessionId;
    private TerminalLayout layout;
    private ResourceLocation background;
    private EditBox searchBox;
    private Button sortNameButton;
    private Button sortAmountButton;
    private Button sortItemIdButton;
    private Button autoFocusButton;
    private Button autoRefillButton;
    private Button clearCraftButton;

    private int state = StorageEngine.State.LOADING.ordinal();
    private final List<TerminalPayloads.Row> rows = new ArrayList<>();
    private int firstRow;
    private int requestedFirstRow;
    private int totalMatched;
    private int requestCounter;
    private int lastAcceptedRequest = -1;
    private int searchDebounce;
    private int pollTicks;
    private String searchText = "";
    private String notice = "";
    private String noticeKey = "";
    private int noticeTicks;
    private boolean draggingScrollbar;
    private double scrollGrabOffset;

    private int sortMode;
    private boolean ascending;
    private boolean autoFocus;
    private boolean autoRefill;

    public TerminalScreen(TerminalMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.sessionId = menu.sessionId();
        this.imageWidth = TerminalLayout.WIDTH;
        this.imageHeight = TerminalLayout.heightForRows(menu.rows());
    }

    @Override
    protected void init() {
        super.init();
        int wantedRows = TerminalLayout.rowsForScreenHeight(height);
        if (wantedRows != menu.rows()) {
            // The menu must be rebuilt with matching slot positions/count on both sides.
            PacketDistributor.sendToServer(new TerminalPayloads.Viewport(sessionId, wantedRows));
            return;
        }
        this.layout = new TerminalLayout(width, height, menu.rows());
        this.imageHeight = layout.height();
        this.background = ResourceLocation.fromNamespaceAndPath(SimpleInfiniteStorage.MODID,
                "textures/gui/terminal_r" + layout.rows() + ".png");
        int prefs = menu.initialPrefs();
        sortMode = Math.min(2, prefs & PREF_SORT_MASK);
        ascending = (prefs & PREF_ASCENDING) != 0;
        autoFocus = (prefs & PREF_AUTOFOCUS) != 0;
        autoRefill = (prefs & PREF_AUTOREFILL) != 0;

        int left = layout.left();
        int top = layout.top();
        Component searchHint = Component.translatable("terminal.search");
        searchBox = new HintedEditBox(font, layout.searchX(), layout.searchY(), TerminalLayout.SEARCH_WIDTH,
                TerminalLayout.SEARCH_HEIGHT, searchHint, searchHint);
        searchBox.setMaxLength(com.ggrgg.simpleinfinistorage.search.SearchQuery.MAX_LENGTH);
        searchBox.setHint(searchHint);
        searchBox.setValue(searchText);
        searchBox.setResponder(value -> {
            String next = value == null ? "" : value;
            if (!next.equals(searchText)) {
                searchText = next;
                searchDebounce = 6;
            }
        });
        addRenderableWidget(searchBox);

        sortNameButton = railButton(left, top, 0, "A", "terminal.sort.name.tooltip", b -> chooseSort(0));
        sortAmountButton = railButton(left, top, 1, "1", "terminal.sort.amount.tooltip", b -> chooseSort(1));
        sortItemIdButton = railButton(left, top, 2, "#", "terminal.sort.item_id.tooltip", b -> chooseSort(2));
        autoFocusButton = railButton(left, top, 3, "F", "terminal.autofocus.tooltip", b -> {
            autoFocus = !autoFocus;
            savePrefs();
            updateToggleButtons();
            if (autoFocus) {
                setInitialFocus(searchBox);
            } else {
                searchBox.setFocused(false);
                setFocused(null);
            }
        });
        autoRefillButton = squareCraftButton("R", TerminalLayout.CRAFT_REFILL_X, "terminal.autorefill.tooltip", b -> {
            autoRefill = !autoRefill;
            savePrefs();
            updateToggleButtons();
        });
        clearCraftButton = squareCraftButton("C", TerminalLayout.CRAFT_CLEAR_X, "terminal.clear_grid", button -> {
            if (minecraft != null && minecraft.gameMode != null) {
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, TerminalMenu.BUTTON_CLEAR_CRAFTING);
            }
        });

        updateSortButtons();
        updateToggleButtons();
        if (autoFocus) {
            setInitialFocus(searchBox);
        } else {
            setFocused(null);
            searchBox.setFocused(false);
        }
        sendQuery(firstRow);
    }

    private Button railButton(int left, int top, int railSlot, String label, String tooltipKey,
                              Button.OnPress onPress) {
        Button button = Button.builder(Component.literal(label), onPress).bounds(left + TerminalLayout.RAIL_BUTTON_X,
                top + TerminalLayout.RAIL_FIRST_BUTTON_Y + railSlot * TerminalLayout.RAIL_BUTTON_STEP,
                TerminalLayout.RAIL_BUTTON_WIDTH, TerminalLayout.RAIL_BUTTON_HEIGHT).build();
        button.setTooltip(Tooltip.create(Component.translatable(tooltipKey)));
        addRenderableWidget(button);
        return button;
    }

    private Button squareCraftButton(String label, int x, String tooltipKey, Button.OnPress onPress) {
        Button button = Button.builder(Component.literal(label), onPress).bounds(leftPos + x,
                topPos + TerminalLayout.CRAFT_ACTION_Y + layout.rows() * TerminalLayout.CELL,
                TerminalLayout.CRAFT_ACTION_SIZE, TerminalLayout.CRAFT_ACTION_SIZE).build();
        button.setTooltip(Tooltip.create(Component.translatable(tooltipKey)));
        addRenderableWidget(button);
        return button;
    }

    private int prefsMask() {
        return sortMode | (ascending ? PREF_ASCENDING : 0) | (autoFocus ? PREF_AUTOFOCUS : 0)
                | (autoRefill ? PREF_AUTOREFILL : 0);
    }

    private void savePrefs() {
        PacketDistributor.sendToServer(new TerminalPayloads.Preferences(sessionId, prefsMask()));
    }

    private void chooseSort(int mode) {
        if (sortMode == mode) {
            ascending = !ascending;
        } else {
            sortMode = mode;
            ascending = true;
        }
        savePrefs();
        updateSortButtons();
        requestedFirstRow = 0;
        sendQuery(0);
    }

    private void updateSortButtons() {
        if (sortNameButton == null) {
            return;
        }
        sortNameButton.setMessage(sortLabel("A", 0));
        sortAmountButton.setMessage(sortLabel("1", 1));
        sortItemIdButton.setMessage(sortLabel("#", 2));
    }

    private void updateToggleButtons() {
        if (autoFocusButton == null) {
            return;
        }
        autoFocusButton.setTooltip(Tooltip.create(Component.translatable("terminal.autofocus.tooltip",
                Component.translatable(autoFocus ? "io.on" : "io.off"))));
        autoRefillButton.setTooltip(Tooltip.create(Component.translatable("terminal.autorefill.tooltip",
                Component.translatable(autoRefill ? "io.on" : "io.off"))));
        // Active toggles get a subtle vanilla pressed-label cue; labels stay square-safe.
        autoFocusButton.setMessage(Component.literal(autoFocus ? "F*" : "F"));
        autoRefillButton.setMessage(Component.literal(autoRefill ? "R*" : "R"));
    }

    private Component sortLabel(String base, int mode) {
        if (sortMode != mode) {
            return Component.literal(base);
        }
        return Component.literal(base + (ascending ? " ↑" : " ↓"));
    }

    private void sendQuery(int firstRowToSend) {
        requestCounter++;
        PacketDistributor.sendToServer(new TerminalPayloads.Query(sessionId, requestCounter, searchText, sortMode,
                ascending, Math.max(0, firstRowToSend)));
    }

    private int maxFirstRow() {
        return TerminalLayout.maxFirstRow(totalMatched, menu.rows());
    }

    /** All offsets are whole visual grid rows; one notch shifts nine cells together. */
    private void scrollTo(int targetFirstRow) {
        int clamped = Math.max(0, Math.min(maxFirstRow(), targetFirstRow));
        if (clamped == requestedFirstRow) {
            return;
        }
        requestedFirstRow = clamped;
        sendQuery(clamped);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (layout == null) {
            return;
        }
        if (noticeTicks > 0) {
            noticeTicks--;
            if (noticeTicks == 0) {
                noticeKey = "";
                notice = "";
            }
        }
        if (searchDebounce > 0) {
            searchDebounce--;
            if (searchDebounce == 0) {
                requestedFirstRow = 0;
                sendQuery(0);
            }
        }
        if (state != StorageEngine.State.READY.ordinal()) {
            pollTicks++;
            if (pollTicks >= 10) {
                pollTicks = 0;
                sendQuery(requestedFirstRow);
            }
        }
    }

    public void acceptPage(TerminalPayloads.Page payload) {
        if (layout == null || payload.sessionId() != sessionId || payload.requestId() < lastAcceptedRequest) {
            return;
        }
        lastAcceptedRequest = payload.requestId();
        state = payload.state();
        rows.clear();
        rows.addAll(payload.rows());
        firstRow = payload.firstRow();
        requestedFirstRow = firstRow;
        totalMatched = payload.totalMatched();
        menu.applyRows(rows);
        PacketDistributor.sendToServer(new TerminalPayloads.PageAck(sessionId, payload.requestId()));
        if (state == StorageEngine.State.READY.ordinal() && "terminal.loading".equals(noticeKey)) {
            noticeKey = "";
            notice = "";
        }
    }

    /**
     * Applies a server-pushed amount-only patch to the already displayed window. Position and
     * key routing do not change, so there is no acknowledgement and no menu rebuild.
     */
    public void acceptAmounts(TerminalPayloads.Amounts payload) {
        if (layout == null || payload.sessionId() != sessionId || rows.isEmpty()
                || payload.updates().isEmpty()) {
            return;
        }
        TerminalPayloads.applyAmountUpdates(rows, payload.updates());
    }

    public void acceptNotice(TerminalPayloads.Notice payload) {
        if (payload.sessionId() != sessionId) {
            return;
        }
        noticeKey = payload.translationKey();
        notice = Component.translatable(noticeKey).getString();
        noticeTicks = 120;
    }

    private boolean overScrollbar(double mouseX, double mouseY) {
        if (layout == null) {
            return false;
        }
        double relX = mouseX - layout.left();
        double relY = mouseY - layout.top();
        return relX >= TerminalLayout.SCROLLBAR_X - 2
                && relX < TerminalLayout.SCROLLBAR_X + TerminalLayout.SCROLLBAR_WIDTH + 2
                && relY >= TerminalLayout.SCROLLBAR_Y - 2
                && relY < TerminalLayout.SCROLLBAR_Y + layout.scrollbarHeight() + 2;
    }

    private void dragScrollbarTo(double mouseY) {
        double thumbTop = mouseY - layout.top() - scrollGrabOffset;
        scrollTo(TerminalLayout.firstRowForThumbY(totalMatched, menu.rows(), layout.scrollbarHeight(), thumbTop));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (layout == null) {
            return false;
        }
        // Clicking outside the focused search field releases it; the click itself still works.
        if (searchBox != null && searchBox.isFocused() && !searchBox.isMouseOver(mouseX, mouseY)) {
            searchBox.setFocused(false);
            setFocused(null);
        }
        if (button == 1 && searchBox != null && searchBox.isMouseOver(mouseX, mouseY)) {
            if (!searchBox.getValue().isEmpty()) {
                searchBox.setValue("");
            }
        }
        if (button == 0 && overScrollbar(mouseX, mouseY)) {
            if (maxFirstRow() > 0) {
                int trackHeight = layout.scrollbarHeight();
                int thumbHeight = TerminalLayout.scrollThumbHeight(totalMatched, menu.rows(), trackHeight);
                int thumbTop = layout.top() + TerminalLayout.scrollThumbY(totalMatched, menu.rows(), requestedFirstRow,
                        trackHeight);
                draggingScrollbar = true;
                if (mouseY >= thumbTop && mouseY < thumbTop + thumbHeight) {
                    scrollGrabOffset = mouseY - thumbTop;
                } else {
                    scrollGrabOffset = thumbHeight / 2.0;
                    dragScrollbarTo(mouseY);
                }
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingScrollbar && button == 0) {
            dragScrollbarTo(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (draggingScrollbar && button == 0) {
            draggingScrollbar = false;
            dragScrollbarTo(mouseY);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // Only the item-free scrollbar area is ours. Over items/inventory the event goes on to
        // vanilla and third-party mods (e.g. Mouse Wheelie take-to-inventory), never both.
        if (layout != null && scrollY != 0.0D && overScrollbar(mouseX, mouseY)) {
            int direction = scrollY < 0.0D ? 1 : -1;
            int target = TerminalLayout.scrolledFirstRow(totalMatched, menu.rows(), requestedFirstRow, direction);
            if (target != requestedFirstRow) {
                scrollTo(target);
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchBox != null && searchBox.isFocused()) {
            // Escape is the only way out of a focused search field; all other keys belong to the
            // text field and never reach inventory hotkeys (so typing 'e' cannot close the UI).
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                searchBox.setFocused(false);
                setFocused(null);
                return true;
            }
            searchBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (character == ' ' && searchBox != null && searchBox.isFocused() && searchBox.getValue().isEmpty()) {
            return true;
        }
        return super.charTyped(character, modifiers);
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        if (layout == null || background == null) {
            renderTransparentBackground(gui);
            return;
        }
        super.render(gui, mouseX, mouseY, partialTick);
        // Explicit item tooltip: normal vanilla item tooltip (name/lore/components), never an
        // injected exact-amount line. Works for stored, crafting, result and inventory slots.
        if (menu.getCarried().isEmpty() && hoveredSlot != null && hoveredSlot.hasItem()) {
            ItemStack stack = hoveredSlot.getItem();
            if (hoveredSlot.index < menu.storageSlots()) {
                int index = hoveredSlot.index;
                if (index < rows.size() && !rows.get(index).known()) {
                    gui.renderTooltip(font, Component.translatable("terminal.opaque_type"), mouseX, mouseY);
                    return;
                }
            }
            gui.renderTooltip(font, stack, mouseX, mouseY);
        }
    }

    @Override
    protected void renderBg(GuiGraphics gui, float partialTick, int mouseX, int mouseY) {
        gui.blit(background, leftPos, topPos, 0, 0.0F, 0.0F, TerminalLayout.WIDTH, layout.height(),
                TerminalLayout.WIDTH, layout.height());
        renderScrollbar(gui, mouseX, mouseY);
    }

    private void renderScrollbar(GuiGraphics gui, int mouseX, int mouseY) {
        int x = layout.left() + TerminalLayout.SCROLLBAR_X;
        int y = layout.top() + TerminalLayout.SCROLLBAR_Y;
        int width = TerminalLayout.SCROLLBAR_WIDTH;
        int height = layout.scrollbarHeight();
        gui.fill(x - 1, y - 1, x + width + 1, y + height + 1, 0xFF373737);
        gui.fill(x, y, x + width, y + height, 0xFF8B8B8B);
        int thumbHeight = TerminalLayout.scrollThumbHeight(totalMatched, menu.rows(), height);
        int thumbY = layout.top() + TerminalLayout.scrollThumbY(totalMatched, menu.rows(), requestedFirstRow, height);
        boolean active = draggingScrollbar || overScrollbar(mouseX, mouseY);
        gui.fill(x, thumbY, x + width, thumbY + thumbHeight, 0xFF373737);
        gui.fill(x + 1, thumbY + 1, x + width - 1, thumbY + thumbHeight - 1, active ? 0xFFDEDEDE : 0xFFC6C6C6);
        gui.fill(x + 1, thumbY + 1, x + width - 2, thumbY + 2, 0xFFFFFFFF);
    }

    @Override
    protected void renderSlot(GuiGraphics gui, Slot slot) {
        if (slot.index < menu.storageSlots()) {
            int index = slot.index;
            if (index < rows.size()) {
                TerminalPayloads.Row row = rows.get(index);
                if (row.known() && !row.stack().isEmpty()) {
                    gui.renderItem(row.stack(), slot.x, slot.y);
                    drawStoredAmount(gui, row.amount(), slot.x, slot.y);
                } else {
                    gui.drawString(font, "?", slot.x + 5, slot.y + 4, ERROR_COLOR, false);
                }
            }
            return;
        }
        super.renderSlot(gui, slot);
    }

    private void drawStoredAmount(GuiGraphics gui, long amount, int itemX, int itemY) {
        String text = AmountFormat.compact(amount);
        final float scale = 2.0F / 3.0F;
        float textWidth = font.width(text) * scale;
        gui.pose().pushPose();
        gui.pose().translate(itemX + 17.0F - textWidth, itemY + 16.0F - font.lineHeight * scale, 300.0F);
        gui.pose().scale(scale, scale, 1.0F);
        gui.drawString(font, text, 0, 0, 0xFFFFFF, true);
        gui.pose().popPose();
    }

    @Override
    protected void renderLabels(GuiGraphics gui, int mouseX, int mouseY) {
        if (!notice.isEmpty()) {
            int maxWidth = TerminalLayout.NOTICE_MAX_WIDTH;
            int lineCount = Math.max(1, font.split(Component.literal(notice), maxWidth - 12).size());
            int boxHeight = lineCount * font.lineHeight + 8;
            int boxX = TerminalLayout.BODY_X + (TerminalLayout.BODY_WIDTH - maxWidth) / 2;
            int gridTop = TerminalLayout.STORAGE_ORIGIN_Y - 1;
            int gridHeight = layout.rows() * TerminalLayout.CELL;
            int boxY = gridTop + (gridHeight - boxHeight) / 2;
            gui.fill(boxX - 1, boxY - 1, boxX + maxWidth + 1, boxY + boxHeight + 1, 0xFF000000);
            gui.fill(boxX, boxY, boxX + maxWidth, boxY + boxHeight, 0xE0201A10);
            gui.drawWordWrap(font, Component.literal(notice), boxX + 6, boxY + 4, maxWidth - 12, 0xFFFFD080);
        }
        if (state != StorageEngine.State.READY.ordinal()) {
            int gridLeft = TerminalLayout.STORAGE_ORIGIN_X - 1;
            int gridTop = TerminalLayout.STORAGE_ORIGIN_Y - 1;
            int gridWidth = TerminalLayout.STORAGE_COLS * TerminalLayout.CELL;
            int gridHeight = layout.rows() * TerminalLayout.CELL;
            String key = switch (state) {
                case 2 -> "terminal.state.unavailable";
                case 3 -> "terminal.state.missing";
                default -> "terminal.state.loading";
            };
            gui.fill(gridLeft, gridTop, gridLeft + gridWidth, gridTop + gridHeight, 0xD0C6C6C6);
            gui.drawWordWrap(font, Component.translatable(key), gridLeft + 8, gridTop + gridHeight / 2 - 5,
                    gridWidth - 16, ERROR_COLOR);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final class HintedEditBox extends EditBox {
        private final Component emptyHint;
        private final Font hintFont;

        HintedEditBox(Font font, int x, int y, int width, int height, Component title, Component emptyHint) {
            super(font, x, y, width, height, title);
            this.hintFont = font;
            this.emptyHint = emptyHint;
        }

        @Override
        public void renderWidget(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(gui, mouseX, mouseY, partialTick);
            if (isFocused() && getValue().isEmpty()) {
                gui.drawString(hintFont, emptyHint, getX() + 5, getY() + (height - 8) / 2, 0xFF808080, false);
            }
        }
    }
}
