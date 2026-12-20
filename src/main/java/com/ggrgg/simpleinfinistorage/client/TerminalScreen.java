package com.ggrgg.simpleinfinistorage.client;

import java.util.ArrayList;
import java.util.List;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.network.TerminalPayloads;
import com.ggrgg.simpleinfinistorage.runtime.terminal.AmountFormat;
import com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalLayout;
import com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalMenu;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import org.lwjgl.glfw.GLFW;

/**
 * Vanilla container screen for the storage terminal. It extends {@link AbstractContainerScreen}
 * so ordinary slot clicks, dragging, number keys, drops and third-party slot interaction mods
 * keep working, and so the world is dimmed without the menu-blur effect used by plain screens.
 * Storage rows render their 64-bit amount as a compact label on the item itself, in the style of
 * AE2's terminal, never as an extra tooltip line. All drawing uses original vanilla-palette art.
 */
public final class TerminalScreen extends AbstractContainerScreen<TerminalMenu> {
    private static final ResourceLocation BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            SimpleInfiniteStorage.MODID, "textures/gui/terminal.png");
    private static final int TITLE_COLOR = 0x404040;
    private static final int ERROR_COLOR = 0xAA0000;
    private static final int SUCCESS_COLOR = 0x006000;

    private final long sessionId;
    private TerminalLayout layout;
    private EditBox searchBox;
    private Button sortNameButton;
    private Button sortAmountButton;
    private Button sortItemIdButton;
    private Button previousPageButton;
    private Button nextPageButton;
    private Button clearButton;

    private int state = StorageEngine.State.LOADING.ordinal();
    private final List<TerminalPayloads.Row> rows = new ArrayList<>();
    private int page;
    private int totalPages = 1;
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
    private ItemStack previewResult = ItemStack.EMPTY;
    private String previewStatus = "empty";
    private long craftable;
    private long lastPreviewStamp = -1L;
    private long activeCrafted;
    private long activeRemaining;
    private boolean batchRunning;
    private final ItemStack[] ghostStacks = new ItemStack[9];

    public TerminalScreen(TerminalMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.sessionId = menu.sessionId();
        this.imageWidth = TerminalLayout.WIDTH;
        this.imageHeight = TerminalLayout.HEIGHT;
        for (int i = 0; i < 9; i++) {
            ghostStacks[i] = ItemStack.EMPTY;
        }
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
        previousPageButton = railButton(left, top, 3, Component.literal("<"), "terminal.page.previous",
                button -> requestPage(page - 1));
        nextPageButton = railButton(left, top, 4, Component.literal(">"), "terminal.page.next",
                button -> requestPage(page + 1));
        clearButton = Button.builder(Component.translatable("terminal.clear_grid"), button -> {
            for (int i = 0; i < 9; i++) {
                ghostStacks[i] = ItemStack.EMPTY;
            }
            PacketDistributor.sendToServer(new TerminalPayloads.Ghost(sessionId, -2, -1L));
            batchRunning = false;
        }).bounds(left + TerminalLayout.CLEAR_BUTTON_X, top + TerminalLayout.CLEAR_BUTTON_Y,
                TerminalLayout.CLEAR_BUTTON_WIDTH, 20).build();
        addRenderableWidget(clearButton);

        updateSortButtons();
        updatePageButtons();
        setInitialFocus(searchBox);
        sendQuery(0);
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

    private void updatePageButtons() {
        if (previousPageButton != null) {
            previousPageButton.active = page > 0;
        }
        if (nextPageButton != null) {
            nextPageButton.active = page + 1 < totalPages;
        }
    }

    private void requestPage(int requestedPage) {
        if (requestedPage < 0 || requestedPage >= totalPages || requestedPage == page) {
            return;
        }
        sendQuery(requestedPage);
    }

    private void sendQuery(int requestedPage) {
        requestCounter++;
        PacketDistributor.sendToServer(new TerminalPayloads.Query(sessionId, requestCounter, searchText, sortMode,
                ascending, Math.max(0, requestedPage)));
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
                sendQuery(0);
            }
        }
        if (state != StorageEngine.State.READY.ordinal()) {
            pollTicks++;
            if (pollTicks >= 10) {
                pollTicks = 0;
                sendQuery(page);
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
        page = payload.page();
        totalPages = Math.max(1, payload.totalPages());
        totalMatched = payload.totalMatched();
        menu.applyRows(rows);
        // Confirm what is actually on screen; the server commits slot routing on this ack.
        PacketDistributor.sendToServer(new TerminalPayloads.PageAck(sessionId, payload.requestId()));
        updatePageButtons();
        if (state == StorageEngine.State.READY.ordinal() && "terminal.loading".equals(noticeKey)) {
            noticeKey = "";
            notice = "";
        }
    }

    public void acceptPreview(TerminalPayloads.Preview payload) {
        if (payload.sessionId() != sessionId || payload.stamp() < lastPreviewStamp) {
            return;
        }
        lastPreviewStamp = payload.stamp();
        previewStatus = payload.status();
        previewResult = payload.result().copy();
        craftable = payload.craftable();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = i < payload.ghost().size() ? payload.ghost().get(i) : ItemStack.EMPTY;
            ghostStacks[i] = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        }
    }

    public void acceptProgress(TerminalPayloads.Progress payload) {
        if (payload.sessionId() != sessionId) {
            return;
        }
        activeCrafted = payload.crafted();
        activeRemaining = payload.remaining();
        batchRunning = !payload.done();
        if (payload.done() && !"done".equals(payload.reason())) {
            setNotice("craft.progress." + payload.reason());
        }
    }

    public void acceptNotice(TerminalPayloads.Notice payload) {
        if (payload.sessionId() != sessionId) {
            return;
        }
        setNotice(payload.translationKey());
    }

    private void setNotice(String key) {
        noticeKey = key;
        notice = Component.translatable(key).getString();
        noticeTicks = 120;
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
        TerminalLayout.Hit hit = layout.hit(mouseX, mouseY);
        if (hit != null && hit.kind() == TerminalLayout.Kind.CRAFT
                && mouseX >= hit.x() && mouseY >= hit.y()) {
            ghostStacks[hit.index()] = ItemStack.EMPTY;
            PacketDistributor.sendToServer(new TerminalPayloads.Ghost(sessionId, hit.index(), -1L));
            return true;
        }
        if (hit != null && hit.kind() == TerminalLayout.Kind.RESULT) {
            handleResultClick(button);
            return true;
        }
        // Middle-click (or the player's pick key) adds a stored type to the ghost grid. Vanilla
        // only sends CLONE in creative mode, so this survival-capable shortcut is handled here.
        if (minecraft != null && minecraft.options.keyPickItem.matchesMouse(button)
                && menu.getCarried().isEmpty() && hit != null && hit.kind() == TerminalLayout.Kind.STORAGE
                && hit.index() < rows.size()) {
            TerminalPayloads.Row row = rows.get(hit.index());
            if (row.known()) {
                int free = -1;
                for (int i = 0; i < 9; i++) {
                    if (ghostStacks[i].isEmpty()) {
                        free = i;
                        break;
                    }
                }
                if (free < 0) {
                    setNotice("terminal.grid_full");
                } else {
                    ghostStacks[free] = row.stack().copyWithCount(1);
                    PacketDistributor.sendToServer(new TerminalPayloads.Ghost(sessionId, free, row.keyId()));
                }
            } else {
                setNotice("terminal.opaque_type");
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void handleResultClick(int button) {
        if (button == 0) {
            if (hasShiftDown()) {
                PacketDistributor.sendToServer(new TerminalPayloads.Craft(sessionId, 1, Long.MAX_VALUE));
            } else {
                PacketDistributor.sendToServer(new TerminalPayloads.Craft(sessionId, 0, 1L));
            }
        } else if (button == 1) {
            PacketDistributor.sendToServer(new TerminalPayloads.Craft(sessionId, 2, 0L));
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (layout != null && scrollY != 0.0D) {
            double relativeX = mouseX - layout.left();
            double relativeY = mouseY - layout.top();
            boolean overStorage = relativeX >= TerminalLayout.STORAGE_ORIGIN_X - 2
                    && relativeX < TerminalLayout.STORAGE_ORIGIN_X + TerminalLayout.STORAGE_COLS * TerminalLayout.CELL + 1
                    && relativeY >= TerminalLayout.STORAGE_ORIGIN_Y - 2
                    && relativeY < TerminalLayout.STORAGE_ORIGIN_Y + TerminalLayout.STORAGE_ROWS * TerminalLayout.CELL + 1;
            if (overStorage) {
                requestPage(page + (scrollY < 0.0D ? 1 : -1));
                return true;
            }
        }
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
        super.renderSlot(gui, slot);
    }

    /**
     * Amount labels live on the item icon, right-aligned in the bottom-right corner like AE2's
     * StackSizeRenderer (but written independently). White with vanilla's drop shadow.
     */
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
        // Ghost crafting cells and the preview result are not vanilla slots, so draw their items
        // here, after the menu slots and before the carried stack.
        for (int i = 0; i < 9; i++) {
            if (!ghostStacks[i].isEmpty()) {
                gui.renderItem(ghostStacks[i], TerminalLayout.CRAFT_ORIGIN_X + (i % 3) * TerminalLayout.CELL,
                        TerminalLayout.CRAFT_ORIGIN_Y + (i / 3) * TerminalLayout.CELL);
            }
        }
        if (!previewResult.isEmpty()) {
            gui.renderItem(previewResult, TerminalLayout.RESULT_ORIGIN_X, TerminalLayout.RESULT_ORIGIN_Y);
            gui.renderItemDecorations(font, previewResult, TerminalLayout.RESULT_ORIGIN_X,
                    TerminalLayout.RESULT_ORIGIN_Y);
        }

        gui.drawString(font, title, TerminalLayout.TITLE_X, TerminalLayout.TITLE_Y, TITLE_COLOR, false);
        gui.drawString(font, Component.translatable("terminal.crafting"), TerminalLayout.LABEL_X,
                TerminalLayout.CRAFT_LABEL_Y, TITLE_COLOR, false);
        gui.drawString(font, Component.translatable("terminal.inventory"), TerminalLayout.INVENTORY_LABEL_X,
                TerminalLayout.INVENTORY_LABEL_Y, TITLE_COLOR, false);
        gui.drawString(font, Component.translatable("terminal.page", Integer.toString(page + 1),
                Integer.toString(totalPages)), TerminalLayout.PAGE_LABEL_X, TerminalLayout.PAGE_LABEL_Y,
                TITLE_COLOR, false);

        String statusLine;
        int statusColor = TITLE_COLOR;
        if (!notice.isEmpty()) {
            statusLine = notice;
            statusColor = ERROR_COLOR;
        } else if (batchRunning) {
            statusLine = Component.translatable("terminal.batch_progress", Long.toString(activeCrafted),
                    Long.toString(activeRemaining)).getString();
            statusColor = SUCCESS_COLOR;
        } else if ("ok".equals(previewStatus)) {
            statusLine = Component.translatable("terminal.craftable", Long.toString(craftable)).getString();
            statusColor = craftable > 0L ? SUCCESS_COLOR : ERROR_COLOR;
        } else {
            String key = "craft.status." + previewStatus;
            Component translated = Component.translatable(key);
            String rendered = translated.getString();
            statusLine = rendered.equals(key) ? previewStatus : rendered;
            statusColor = "empty".equals(previewStatus) || "loading".equals(previewStatus) ? TITLE_COLOR : ERROR_COLOR;
        }
        if (!statusLine.isEmpty()) {
            gui.drawWordWrap(font, Component.literal(statusLine), TerminalLayout.STATUS_X, TerminalLayout.STATUS_Y,
                    TerminalLayout.STATUS_WIDTH, statusColor);
        }

        if (state != StorageEngine.State.READY.ordinal()) {
            int storageLeft = TerminalLayout.STORAGE_ORIGIN_X - 1;
            int storageTop = TerminalLayout.STORAGE_ORIGIN_Y - 1;
            int storageWidth = TerminalLayout.STORAGE_COLS * TerminalLayout.CELL;
            int storageHeight = TerminalLayout.STORAGE_ROWS * TerminalLayout.CELL;
            String key = switch (state) {
                case 2 -> "terminal.state.unavailable";
                case 3 -> "terminal.state.missing";
                default -> "terminal.state.loading";
            };
            Component message = Component.translatable(key);
            gui.fill(storageLeft, storageTop, storageLeft + storageWidth, storageTop + storageHeight, 0xB0C6C6C6);
            gui.drawWordWrap(font, message, storageLeft + 8, storageTop + storageHeight / 2 - 5, storageWidth - 16,
                    ERROR_COLOR);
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
        super.renderTooltip(gui, mouseX, mouseY);

        // Stored items never add an "exact amount" tooltip line; their amount is on the icon.
        // Ghost crafting cells and the preview result are not vanilla slots, so show their normal
        // item tooltips here when nothing is held on the cursor.
        if (layout == null || !menu.getCarried().isEmpty()) {
            return;
        }
        TerminalLayout.Hit hit = layout.hit(mouseX, mouseY);
        if (hit == null) {
            return;
        }
        if (hit.kind() == TerminalLayout.Kind.CRAFT && !ghostStacks[hit.index()].isEmpty()) {
            gui.renderTooltip(font, ghostStacks[hit.index()], mouseX, mouseY);
        } else if (hit.kind() == TerminalLayout.Kind.RESULT && !previewResult.isEmpty()) {
            gui.renderTooltip(font, previewResult, mouseX, mouseY);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * Vanilla's EditBox hides its hint as soon as it is focused. The terminal focuses search on
     * open like a storage terminal should, so keep the placeholder visible over the empty field
     * while the caret stays at the left edge.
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
