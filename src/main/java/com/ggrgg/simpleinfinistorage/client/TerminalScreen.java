package com.ggrgg.simpleinfinistorage.client;

import java.util.ArrayList;
import java.util.List;

import com.ggrgg.simpleinfinistorage.network.TerminalPayloads;
import com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalLayout;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Original terminal screen: a paged storage cabinet, the player's own inventory and a ghost
 * crafting bench. The client only renders rows received from the server and sends intents.
 */
public final class TerminalScreen extends Screen {
    private static final int PANEL = 0xED161F29;
    private static final int ACCENT = 0xFF4FC9BA;
    private static final int SLOT_BORDER = 0xFF36495C;
    private static final int SLOT_FILL = 0xFF202B38;
    private static final int SLOT_HOVER = 0xFF344A60;
    private static final int TEXT = 0xFFE6EDF3;
    private static final int MUTED = 0xFF9DB0C3;
    private static final int GOLD = 0xFFFFC454;

    private final long sessionId;
    private final long recordIdHigh;
    private final long recordIdLow;
    private TerminalLayout layout;
    private EditBox searchBox;
    private Button sortButton;
    private Button clearButton;
    private int state;
    private final List<TerminalPayloads.Row> rows = new ArrayList<>();
    private List<ItemStack> playerInventory = new ArrayList<>();
    private int page;
    private int totalPages = 1;
    private int totalMatched;
    private int requestCounter;
    private int searchDebounce;
    private int pollTicks;
    private int sortCycle;
    private String searchText = "";
    private String notice = "";
    private String noticeKey = "";
    private int noticeTicks;
    private ItemStack previewResult = ItemStack.EMPTY;
    private String previewStatus = "empty";
    private long craftable;
    private long activeCrafted;
    private long activeRemaining;
    private boolean batchRunning;
    private String batchReason = "";
    private final ItemStack[] ghostStacks = new ItemStack[9];
    private int lastGhostSlot = -1;
    private boolean closedSent;

    public TerminalScreen(TerminalPayloads.Open open) {
        super(Component.translatable("screen.simple_infinite_storage.terminal"));
        this.sessionId = open.sessionId();
        this.recordIdHigh = open.recordId().high();
        this.recordIdLow = open.recordId().low();
        this.state = open.state();
        for (int i = 0; i < 9; i++) {
            ghostStacks[i] = ItemStack.EMPTY;
        }
    }

    private int sortMode() {
        return sortCycle / 2;
    }

    private boolean ascending() {
        return sortCycle % 2 == 0;
    }

    @Override
    protected void init() {
        layout = new TerminalLayout(width, height);
        int l = layout.left();
        int t = layout.top();
        searchBox = new EditBox(font, l + 10, t + 8, 110, 16, Component.translatable("terminal.search"));
        searchBox.setMaxLength(64);
        searchBox.setHint(Component.translatable("terminal.search"));
        searchBox.setResponder(value -> {
            searchText = value == null ? "" : value;
            searchDebounce = 6;
        });
        addRenderableWidget(searchBox);
        sortButton = Button.builder(sortLabel(), button -> {
            sortCycle = (sortCycle + 1) % 6;
            button.setMessage(sortLabel());
            sendQuery(0);
        }).bounds(l + 126, t + 7, 66, 18).build();
        addRenderableWidget(sortButton);
        clearButton = Button.builder(Component.translatable("terminal.clear_grid"), button -> {
            for (int i = 0; i < 9; i++) {
                ghostStacks[i] = ItemStack.EMPTY;
            }
            PacketDistributor.sendToServer(new TerminalPayloads.Ghost(sessionId, -2, -1L));
            batchRunning = false;
        }).bounds(l + 202, t + 7, 96, 18).build();
        addRenderableWidget(clearButton);
        sendQuery(0);
    }

    private Component sortLabel() {
        String key = switch (sortMode()) {
            case 0 -> "terminal.sort.name";
            case 1 -> "terminal.sort.amount";
            default -> "terminal.sort.item_id";
        };
        return Component.translatable(key).append(Component.literal(ascending() ? " ↑" : " ↓"));
    }

    private void sendQuery(int requestedPage) {
        requestCounter++;
        PacketDistributor.sendToServer(new TerminalPayloads.Query(sessionId, requestCounter, searchText, sortMode(),
                ascending(), Math.max(0, requestedPage)));
    }

    @Override
    public void tick() {
        super.tick();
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
        if (payload.sessionId() != sessionId) {
            return;
        }
        state = payload.state();
        rows.clear();
        rows.addAll(payload.rows());
        playerInventory = new ArrayList<>(payload.playerInventory());
        page = payload.page();
        totalPages = Math.max(1, payload.totalPages());
        totalMatched = payload.totalMatched();
        // A ready response means the last "loading" notice is obsolete.
        if (state == StorageEngine.State.READY.ordinal() && "terminal.loading".equals(noticeKey)) {
            noticeKey = "";
            notice = "";
        }
    }

    public void acceptPreview(TerminalPayloads.Preview payload) {
        if (payload.sessionId() != sessionId) {
            return;
        }
        previewStatus = payload.status();
        previewResult = payload.result().copy();
        craftable = payload.craftable();
    }

    public void acceptProgress(TerminalPayloads.Progress payload) {
        if (payload.sessionId() != sessionId) {
            return;
        }
        activeCrafted = payload.crafted();
        activeRemaining = payload.remaining();
        batchRunning = !payload.done();
        batchReason = payload.reason();
        if (payload.done() && !"done".equals(payload.reason())) {
            setNotice("craft.progress." + payload.reason());
        }
    }

    public void acceptNotice(TerminalPayloads.Notice payload) {
        if (payload.sessionId() != sessionId) {
            return;
        }
        setNotice(payload.translationKey());
        if ("terminal.loading".equals(payload.translationKey()) && lastGhostSlot >= 0 && lastGhostSlot < 9) {
            ghostStacks[lastGhostSlot] = ItemStack.EMPTY;
            lastGhostSlot = -1;
        }
    }

    private void setNotice(String key) {
        noticeKey = key;
        notice = Component.translatable(key).getString();
        noticeTicks = 120;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (layout == null || button < 0 || button > 2) {
            return false;
        }
        TerminalLayout.Hit hit = layout.hit(mouseX, mouseY);
        if (hit == null) {
            return false;
        }
        switch (hit.kind()) {
            case STORAGE -> {
                if (hit.index() >= rows.size()) {
                    return true;
                }
                TerminalPayloads.Row row = rows.get(hit.index());
                if (button == 2) {
                    int free = -1;
                    for (int i = 0; i < 9; i++) {
                        if (ghostStacks[i].isEmpty()) {
                            free = i;
                            break;
                        }
                    }
                    if (free < 0) {
                        setNotice("terminal.grid_full");
                    } else if (row.known()) {
                        ghostStacks[free] = row.stack().copyWithCount(1);
                        lastGhostSlot = free;
                        PacketDistributor.sendToServer(new TerminalPayloads.Ghost(sessionId, free, row.keyId()));
                    } else {
                        setNotice("terminal.opaque_type");
                    }
                } else {
                    long amount = button == 1 ? 1L : (hasShiftDown() ? Long.MAX_VALUE : 0L);
                    PacketDistributor.sendToServer(new TerminalPayloads.Take(sessionId, row.keyId(), amount));
                }
                return true;
            }
            case PLAYER -> {
                int mode = button == 1 ? 1 : (hasShiftDown() ? 2 : 0);
                PacketDistributor.sendToServer(new TerminalPayloads.Deposit(sessionId, hit.index(), mode));
                return true;
            }
            case CRAFT -> {
                ghostStacks[hit.index()] = ItemStack.EMPTY;
                PacketDistributor.sendToServer(new TerminalPayloads.Ghost(sessionId, hit.index(), -1L));
                return true;
            }
            case RESULT -> {
                if (button == 0) {
                    if (hasShiftDown()) {
                        PacketDistributor.sendToServer(new TerminalPayloads.Craft(sessionId, 1, Long.MAX_VALUE));
                    } else {
                        PacketDistributor.sendToServer(new TerminalPayloads.Craft(sessionId, 0, 1L));
                    }
                } else if (button == 1) {
                    PacketDistributor.sendToServer(new TerminalPayloads.Craft(sessionId, 2, 0L));
                }
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    @Override
    public void removed() {
        super.removed();
        if (!closedSent) {
            closedSent = true;
            PacketDistributor.sendToServer(new TerminalPayloads.Close(sessionId));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String compact(long amount) {
        if (amount < 1000L) {
            return Long.toString(amount);
        }
        String[] units = {"K", "M", "B", "T", "Qa", "Qi"};
        double value = amount;
        int unit = -1;
        while (value >= 1000.0 && unit < units.length - 1) {
            value /= 1000.0;
            unit++;
        }
        if (value >= 100.0) {
            return String.format(java.util.Locale.ROOT, "%.0f%s", value, units[unit]);
        }
        return String.format(java.util.Locale.ROOT, "%.1f%s", value, units[unit]);
    }

    private void drawSlot(GuiGraphics gui, int x, int y, int size, boolean hovered) {
        gui.fill(x, y, x + size, y + size, hovered ? SLOT_HOVER : SLOT_BORDER);
        gui.fill(x + 1, y + 1, x + size - 1, y + size - 1, SLOT_FILL);
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        renderBackground(gui, mouseX, mouseY, partialTick);
        if (layout == null) {
            return;
        }
        int l = layout.left();
        int t = layout.top();
        gui.fill(l, t, l + TerminalLayout.WIDTH, t + TerminalLayout.HEIGHT, PANEL);
        gui.fill(l + 1, t + 1, l + TerminalLayout.WIDTH - 1, t + 3, ACCENT);
        TerminalLayout.Hit hover = layout.hit(mouseX, mouseY);

        for (int i = 0; i < TerminalLayout.STORAGE_COLS * TerminalLayout.STORAGE_ROWS; i++) {
            int x = layout.storageX(i);
            int y = layout.storageY(i);
            boolean isHover = hover != null && hover.kind() == TerminalLayout.Kind.STORAGE && hover.index() == i;
            drawSlot(gui, x, y, TerminalLayout.CELL, isHover);
            if (i < rows.size()) {
                TerminalPayloads.Row row = rows.get(i);
                if (row.known()) {
                    gui.renderItem(row.stack(), x + 2, y + 2);
                    String text = compact(row.amount());
                    int color = row.amount() > 1_000_000L ? GOLD : TEXT;
                    gui.pose().pushPose();
                    gui.pose().translate(x + 2.0F, y + 12.5F, 200.0F);
                    gui.pose().scale(0.5F, 0.5F, 1.0F);
                    gui.drawString(font, text, 0, 0, color, true);
                    gui.pose().popPose();
                } else {
                    gui.drawCenteredString(font, "?", x + 10, y + 6, GOLD);
                }
            }
        }

        gui.drawString(font, Component.translatable("terminal.crafting"), l + 204, t + 36, MUTED, false);
        for (int i = 0; i < 9; i++) {
            int x = layout.craftX(i);
            int y = layout.craftY(i);
            boolean isHover = hover != null && hover.kind() == TerminalLayout.Kind.CRAFT && hover.index() == i;
            drawSlot(gui, x, y, TerminalLayout.CELL, isHover);
            if (!ghostStacks[i].isEmpty()) {
                gui.renderItem(ghostStacks[i], x + 2, y + 2);
            }
        }
        int rx = layout.resultX();
        int ry = layout.resultY();
        boolean resultHover = hover != null && hover.kind() == TerminalLayout.Kind.RESULT;
        drawSlot(gui, rx, ry, 22, resultHover);
        if (!previewResult.isEmpty()) {
            gui.renderItem(previewResult, rx + 3, ry + 3);
            gui.renderItemDecorations(font, previewResult, rx + 3, ry + 3);
        }
        gui.drawString(font, Component.translatable("terminal.result"), rx - 2, ry - 11, MUTED, false);
        if ("ok".equals(previewStatus)) {
            gui.drawString(font, Component.translatable("terminal.craftable", Long.toString(craftable)), l + 204,
                    t + 122, craftable > 0 ? TEXT : GOLD, false);
        } else {
            String key = "craft.status." + previewStatus;
            Component statusComponent = Component.translatable(key);
            String status = statusComponent.getString();
            if (status.equals(key)) {
                status = previewStatus;
            }
            gui.drawWordWrap(font, Component.literal(status), l + 204, t + 122, 96, GOLD);
        }
        gui.drawString(font, Component.translatable("terminal.page", Integer.toString(page + 1),
                Integer.toString(totalPages), Integer.toString(totalMatched)), l + 204, t + 166, MUTED, false);

        gui.drawString(font, Component.translatable("terminal.inventory"), l + 10, t + 128, MUTED, false);
        for (int i = 0; i < 36; i++) {
            int x = layout.playerX(i);
            int y = layout.playerY(i);
            boolean isHover = hover != null && hover.kind() == TerminalLayout.Kind.PLAYER && hover.index() == i;
            drawSlot(gui, x, y, TerminalLayout.CELL, isHover);
            if (i < playerInventory.size() && !playerInventory.get(i).isEmpty()) {
                ItemStack stack = playerInventory.get(i);
                gui.renderItem(stack, x + 2, y + 2);
                gui.renderItemDecorations(font, stack, x + 2, y + 2);
            }
        }

        String statusLine = !notice.isEmpty() ? notice
                : batchRunning ? Component.translatable("terminal.batch_progress", Long.toString(activeCrafted),
                        Long.toString(activeRemaining)).getString() : "";
        if (!statusLine.isEmpty()) {
            gui.drawWordWrap(font, Component.literal(statusLine), l + 204, t + 180, 96,
                    batchRunning && notice.isEmpty() ? ACCENT : GOLD);
        }
        gui.drawString(font, Component.translatable("terminal.hint"), l + 10, t + 222, 0xFF8194A8, false);

        if (state != StorageEngine.State.READY.ordinal()) {
            String key = switch (state) {
                case 2 -> "terminal.state.unavailable";
                case 3 -> "terminal.state.missing";
                default -> "terminal.state.loading";
            };
            int width = font.width(Component.translatable(key));
            int bx = l + (TerminalLayout.WIDTH - width) / 2;
            gui.fill(l + 10, t + 82, l + 196, t + 102, 0xDD0F1720);
            gui.drawString(font, Component.translatable(key), bx, t + 88, GOLD, false);
        }
        super.render(gui, mouseX, mouseY, partialTick);

        if (hover != null) {
            if (hover.kind() == TerminalLayout.Kind.STORAGE && hover.index() < rows.size()) {
                TerminalPayloads.Row row = rows.get(hover.index());
                if (row.known()) {
                    gui.renderTooltip(font, List.of(row.stack().getHoverName(),
                            Component.translatable("terminal.exact_amount", Long.toString(row.amount()))),
                            java.util.Optional.empty(), row.stack(), mouseX, mouseY);
                } else {
                    gui.renderTooltip(font, Component.translatable("terminal.opaque_type"), mouseX, mouseY);
                }
            } else if (hover.kind() == TerminalLayout.Kind.PLAYER && hover.index() < playerInventory.size()
                    && !playerInventory.get(hover.index()).isEmpty()) {
                gui.renderTooltip(font, playerInventory.get(hover.index()), mouseX, mouseY);
            } else if (hover.kind() == TerminalLayout.Kind.CRAFT && !ghostStacks[hover.index()].isEmpty()) {
                gui.renderTooltip(font, ghostStacks[hover.index()], mouseX, mouseY);
            } else if (hover.kind() == TerminalLayout.Kind.RESULT && !previewResult.isEmpty()) {
                gui.renderTooltip(font, previewResult, mouseX, mouseY);
            }
        }
    }
}
