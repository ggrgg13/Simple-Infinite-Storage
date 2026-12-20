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
 * Compact original terminal screen on a real vanilla container menu. The window has no static
 * captions: search sits at the top-left, the storage viewport renders a fixed seven-row window
 * (never the full stored list), a vertical scrollbar and wheel move that window, the crafting
 * grid and result are ordinary slots, and the player inventory keeps its vanilla layout.
 * Amounts are compact labels on stored item icons; the world is dimmed without menu blur.
 */
public final class TerminalScreen extends AbstractContainerScreen<TerminalMenu> {
    private static final ResourceLocation BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            SimpleInfiniteStorage.MODID, "textures/gui/terminal.png");
    private static final int ERROR_COLOR = 0xAA0000;

    private final long sessionId;
    private TerminalLayout layout;
    private EditBox searchBox;
    private Button sortNameButton;
    private Button sortAmountButton;
    private Button sortItemIdButton;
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
    private int sortMode;
    private boolean ascending = true;
    private String searchText = "";
    private String notice = "";
    private String noticeKey = "";
    private int noticeTicks;
    private boolean draggingScrollbar;
    private double scrollGrabOffset;

    public TerminalScreen(TerminalMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.sessionId = menu.sessionId();
        this.imageWidth = TerminalLayout.WIDTH;
        this.imageHeight = TerminalLayout.HEIGHT;
    }

    @Override
    protected void init() {
        super.init();
        layout = new TerminalLayout(width, height);
        int left = layout.left();
        int top = layout.top();

        Component searchHint = Component.translatable("terminal.search");
        searchBox = new HintedEditBox(font, layout.searchX(), layout.searchY(), TerminalLayout.SEARCH_WIDTH,
                TerminalLayout.SEARCH_HEIGHT, searchHint, searchHint);
        searchBox.setMaxLength(64);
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

        sortNameButton = railButton(left, top, 0, Component.literal("A"), "terminal.sort.name.tooltip",
                button -> chooseSort(0));
        sortAmountButton = railButton(left, top, 1, Component.literal("1"), "terminal.sort.amount.tooltip",
                button -> chooseSort(1));
        sortItemIdButton = railButton(left, top, 2, Component.literal("#"), "terminal.sort.item_id.tooltip",
                button -> chooseSort(2));
        clearCraftButton = railButton(left, top, 3, Component.literal("C"), "terminal.clear_grid",
                button -> {
                    if (minecraft != null && minecraft.gameMode != null) {
                        minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                                TerminalMenu.BUTTON_CLEAR_CRAFTING);
                    }
                });

        updateSortButtons();
        setInitialFocus(searchBox);
        sendQuery(firstRow);
    }

    private Button railButton(int left, int top, int railSlot, Component label, String tooltipKey,
                              Button.OnPress onPress) {
        Button button = Button.builder(label, onPress).bounds(left + TerminalLayout.RAIL_BUTTON_X,
                top + TerminalLayout.RAIL_FIRST_BUTTON_Y + railSlot * TerminalLayout.RAIL_BUTTON_STEP,
                TerminalLayout.RAIL_BUTTON_WIDTH, TerminalLayout.RAIL_BUTTON_HEIGHT).build();
        button.setTooltip(Tooltip.create(Component.translatable(tooltipKey)));
        addRenderableWidget(button);
        return button;
    }

    private void chooseSort(int mode) {
        if (sortMode == mode) {
            ascending = !ascending;
        } else {
            sortMode = mode;
            ascending = true;
        }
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

    /** Scroll request goes through the server-clamped window offset; nothing is rendered early. */
    private void scrollTo(int targetFirstRow) {
        int clamped = Math.max(0, Math.min(TerminalLayout.maxFirstRow(totalMatched), targetFirstRow));
        if (clamped == requestedFirstRow) {
            return;
        }
        requestedFirstRow = clamped;
        sendQuery(clamped);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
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
        if (payload.sessionId() != sessionId || payload.requestId() < lastAcceptedRequest) {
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
        // Confirm what is actually on screen; the server commits slot routing on this ack.
        PacketDistributor.sendToServer(new TerminalPayloads.PageAck(sessionId, payload.requestId()));
        if (state == StorageEngine.State.READY.ordinal() && "terminal.loading".equals(noticeKey)) {
            noticeKey = "";
            notice = "";
        }
    }

    public void acceptNotice(TerminalPayloads.Notice payload) {
        if (payload.sessionId() != sessionId) {
            return;
        }
        noticeKey = payload.translationKey();
        notice = Component.translatable(noticeKey).getString();
        noticeTicks = 120;
    }

    private boolean overStorageArea(double mouseX, double mouseY) {
        int x = layout.left();
        int y = layout.top();
        double relX = mouseX - x;
        double relY = mouseY - y;
        return relX >= TerminalLayout.STORAGE_ORIGIN_X - 2
                && relX < TerminalLayout.BODY_X + TerminalLayout.BODY_WIDTH
                && relY >= TerminalLayout.STORAGE_ORIGIN_Y - 2
                && relY < TerminalLayout.STORAGE_ORIGIN_Y + TerminalLayout.STORAGE_ROWS * TerminalLayout.CELL + 1;
    }

    private boolean overScrollbar(double mouseX, double mouseY) {
        double relX = mouseX - layout.left();
        double relY = mouseY - layout.top();
        return relX >= TerminalLayout.SCROLLBAR_X - 2
                && relX < TerminalLayout.SCROLLBAR_X + TerminalLayout.SCROLLBAR_WIDTH + 2
                && relY >= TerminalLayout.SCROLLBAR_Y - 2
                && relY < TerminalLayout.SCROLLBAR_Y + TerminalLayout.SCROLLBAR_HEIGHT + 2;
    }

    private void dragScrollbarTo(double mouseY) {
        double thumbTop = mouseY - layout.top() - scrollGrabOffset;
        scrollTo(TerminalLayout.firstRowForThumbY(totalMatched, thumbTop));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (layout == null) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        // AE lets right-clicking the search field clear it, then focuses the field normally.
        if (button == 1 && searchBox != null && searchBox.isMouseOver(mouseX, mouseY)) {
            if (!searchBox.getValue().isEmpty()) {
                searchBox.setValue("");
            }
        }
        if (button == 0 && overScrollbar(mouseX, mouseY)) {
            if (TerminalLayout.maxFirstRow(totalMatched) > 0) {
                int thumbHeight = TerminalLayout.scrollThumbHeight(totalMatched);
                int thumbTop = layout.top() + TerminalLayout.scrollThumbY(totalMatched, requestedFirstRow);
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
        if (layout != null && scrollY != 0.0D && (overStorageArea(mouseX, mouseY) || overScrollbar(mouseX, mouseY))) {
            int direction = scrollY < 0.0D ? 1 : -1;
            int target = TerminalLayout.scrolledFirstRow(totalMatched, requestedFirstRow, direction);
            if (target != requestedFirstRow) {
                scrollTo(target);
            }
            return true;
        }
        // Wheel over the player inventory still belongs to vanilla/third-party slot mods.
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchBox != null && searchBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                searchBox.setFocused(false);
                setFocused(null);
                return true;
            }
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
    protected void renderBg(GuiGraphics gui, float partialTick, int mouseX, int mouseY) {
        gui.blit(BACKGROUND, leftPos, topPos, 0, 0.0F, 0.0F, TerminalLayout.WIDTH, TerminalLayout.HEIGHT,
                TerminalLayout.WIDTH, TerminalLayout.HEIGHT);
        renderScrollbar(gui, mouseX, mouseY);
    }

    /** Vanilla-grey recessed track with a draggable beveled thumb; only its position changes. */
    private void renderScrollbar(GuiGraphics gui, int mouseX, int mouseY) {
        int x = layout.left() + TerminalLayout.SCROLLBAR_X;
        int y = layout.top() + TerminalLayout.SCROLLBAR_Y;
        int width = TerminalLayout.SCROLLBAR_WIDTH;
        int height = TerminalLayout.SCROLLBAR_HEIGHT;
        gui.fill(x - 1, y - 1, x + width + 1, y + height + 1, 0xFF373737);
        gui.fill(x, y, x + width, y + height, 0xFF8B8B8B);
        int thumbHeight = TerminalLayout.scrollThumbHeight(totalMatched);
        int thumbY = layout.top() + TerminalLayout.scrollThumbY(totalMatched, requestedFirstRow);
        boolean active = draggingScrollbar || overScrollbar(mouseX, mouseY);
        gui.fill(x, thumbY, x + width, thumbY + thumbHeight, 0xFF373737);
        gui.fill(x + 1, thumbY + 1, x + width - 1, thumbY + thumbHeight - 1, active ? 0xFFDEDEDE : 0xFFC6C6C6);
        gui.fill(x + 1, thumbY + 1, x + width - 2, thumbY + 2, 0xFFFFFFFF);
    }

    @Override
    protected void renderSlot(GuiGraphics gui, Slot slot) {
        if (slot.index < TerminalMenu.STORAGE_SLOTS) {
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
        // Crafting grid/result and player inventory use stock item and stack-count rendering.
        super.renderSlot(gui, slot);
    }

    /** Amount labels are compact, right-aligned on the icon with vanilla's drop shadow. */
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
        // Intentionally no static title, section captions, inventory label or ghost-grid hint.
        if (!notice.isEmpty()) {
            int maxWidth = TerminalLayout.NOTICE_MAX_WIDTH;
            int lineCount = Math.max(1, font.split(Component.literal(notice), maxWidth - 12).size());
            int boxHeight = lineCount * font.lineHeight + 8;
            int boxX = TerminalLayout.BODY_X + (TerminalLayout.BODY_WIDTH - maxWidth) / 2;
            int gridTop = TerminalLayout.STORAGE_ORIGIN_Y - 1;
            int gridHeight = TerminalLayout.STORAGE_ROWS * TerminalLayout.CELL;
            int boxY = gridTop + (gridHeight - boxHeight) / 2;
            gui.fill(boxX - 1, boxY - 1, boxX + maxWidth + 1, boxY + boxHeight + 1, 0xFF000000);
            gui.fill(boxX, boxY, boxX + maxWidth, boxY + boxHeight, 0xE0201A10);
            gui.drawWordWrap(font, Component.literal(notice), boxX + 6, boxY + 4, maxWidth - 12, 0xFFFFD080);
        }

        if (state != StorageEngine.State.READY.ordinal()) {
            int gridLeft = TerminalLayout.STORAGE_ORIGIN_X - 1;
            int gridTop = TerminalLayout.STORAGE_ORIGIN_Y - 1;
            int gridWidth = TerminalLayout.STORAGE_COLS * TerminalLayout.CELL;
            int gridHeight = TerminalLayout.STORAGE_ROWS * TerminalLayout.CELL;
            String key = switch (state) {
                case 2 -> "terminal.state.unavailable";
                case 3 -> "terminal.state.missing";
                default -> "terminal.state.loading";
            };
            Component message = Component.translatable(key);
            gui.fill(gridLeft, gridTop, gridLeft + gridWidth, gridTop + gridHeight, 0xD0C6C6C6);
            gui.drawWordWrap(font, message, gridLeft + 8, gridTop + gridHeight / 2 - 5, gridWidth - 16, ERROR_COLOR);
        }
    }

    @Override
    protected void renderTooltip(GuiGraphics gui, int mouseX, int mouseY) {
        if (hoveredSlot != null && hoveredSlot.index < TerminalMenu.STORAGE_SLOTS) {
            int index = hoveredSlot.index;
            if (index < rows.size() && !rows.get(index).known()) {
                if (menu.getCarried().isEmpty()) {
                    gui.renderTooltip(font, Component.translatable("terminal.opaque_type"), mouseX, mouseY);
                }
                return;
            }
        }
        // Stored icons never add an "exact amount" line; quantity stays on the icon. Real
        // crafting, result and player slots get vanilla item tooltips here.
        super.renderTooltip(gui, mouseX, mouseY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * Vanilla's EditBox hides its hint as soon as it is focused. Keep the placeholder visible on
     * the empty focused field while the caret stays at the left edge.
     */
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
