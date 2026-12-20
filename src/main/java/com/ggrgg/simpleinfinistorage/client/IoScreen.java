package com.ggrgg.simpleinfinistorage.client;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.network.IoPayloads;
import com.ggrgg.simpleinfinistorage.search.SearchQuery;
import com.ggrgg.simpleinfinistorage.storage.IoPortSettings;
import com.ggrgg.simpleinfinistorage.storage.OutputClassification;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import org.lwjgl.glfw.GLFW;

/**
 * Original vanilla-grey I/O port editor. The six-face selector stays beside the main panel;
 * clicking a face switches the main panel to that face's settings. Input is passive. Output
 * classification is two always-active ghost rows plus one shared AE-style expression. The
 * player inventory is drawn only as an interaction source: dragging a slot copies its prototype
 * into a ghost target and never removes or moves the real item.
 */
public final class IoScreen extends Screen {
    private static final ResourceLocation BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            SimpleInfiniteStorage.MODID, "textures/gui/io_settings.png");
    public static final int W = 320;
    public static final int H = 328;
    private static final int SLOT_X = 79;
    private static final int SLOT_STEP = 18;
    private static final int ROW1_SLOTS_Y = 94;
    private static final int ROW2_SLOTS_Y = 136;
    private static final int ROW1_CONTROLS_Y = 112;
    private static final int ROW2_CONTROLS_Y = 154;
    private static final int SEARCH_Y = 186;
    private static final int INV_MAIN_Y = 246;
    private static final int INV_HOTBAR_Y = 306;
    private static final int TITLE_COLOR = 0x404040;
    private static final int HINT_COLOR = 0x505050;
    private static final int OK_COLOR = 0x006000;
    private static final int ERROR_COLOR = 0xAA0000;
    private static final int INPUT_COLOR = 0xFF3D7DBE;
    private static final int OUTPUT_COLOR = 0xFFD58A2B;
    private static final int OFF_COLOR = 0xFF666666;

    private static final List<Direction> FACE_ORDER = List.of(Direction.UP, Direction.WEST, Direction.NORTH,
            Direction.EAST, Direction.DOWN, Direction.SOUTH);

    private final long sessionId;
    private IoPortSettings settings;
    private Direction selectedFace = Direction.UP;
    private int left;
    private int top;
    private EditBox searchBox;
    private Button faceButton;
    private Button inputButton;
    private Button outputButton;
    private final Map<Direction, Button> faceButtons = new EnumMap<>(Direction.class);
    private final Button[] nbtButtons = new Button[2];
    private final Button[] durabilityButtons = new Button[2];
    private final Button[] modeButtons = new Button[2];
    private ItemStack heldGhost = ItemStack.EMPTY;
    private String notice = "";
    private boolean noticeOk = true;
    private boolean closedSent;

    public IoScreen(IoPayloads.Open open) {
        super(Component.translatable("screen.simple_infinite_storage.io_settings"));
        this.sessionId = open.sessionId();
        try {
            this.settings = IoPortSettings.fromJson(open.settingsJson());
        } catch (RuntimeException e) {
            this.settings = new IoPortSettings();
            this.notice = Component.translatable("io.notice.invalid").getString();
            this.noticeOk = false;
        }
    }

    @Override
    protected void init() {
        left = Math.max(0, (width - W) / 2 - (width >= W + 80 ? 32 : 0));
        top = Math.max(0, (height - H) / 2);

        addRenderableWidget(Button.builder(Component.translatable("io.all_on"), button -> {
            settings.allFacesEnabled(true);
            updateToggleLabels();
        }).bounds(left + 184, top + 3, 54, 16).build());
        addRenderableWidget(Button.builder(Component.translatable("io.all_off"), button -> {
            settings.allFacesEnabled(false);
            updateToggleLabels();
        }).bounds(left + 242, top + 3, 54, 16).build());

        for (Direction direction : FACE_ORDER) {
            int[] grid = faceGrid(direction);
            Button button = Button.builder(faceShortLabel(direction), b -> selectFace(direction))
                    .bounds(left + grid[0], top + grid[1], 18, 18).build();
            faceButtons.put(direction, button);
            addRenderableWidget(button);
        }

        faceButton = Button.builder(Component.empty(), button -> {
            IoPortSettings.FaceSettings face = currentFace();
            face.enabled = !face.enabled;
            updateToggleLabels();
        }).bounds(left + 80, top + 24, 108, 18).build();
        addRenderableWidget(faceButton);
        inputButton = Button.builder(Component.empty(), button -> {
            IoPortSettings.FaceSettings face = currentFace();
            face.inputEnabled = !face.inputEnabled;
            updateToggleLabels();
        }).bounds(left + 192, top + 24, 108, 18).build();
        addRenderableWidget(inputButton);
        outputButton = Button.builder(Component.empty(), button -> {
            IoPortSettings.FaceSettings face = currentFace();
            face.outputEnabled = !face.outputEnabled;
            updateToggleLabels();
        }).bounds(left + 80, top + 46, 108, 18).build();
        addRenderableWidget(outputButton);

        int[] controlX = {80, 155, 242};
        int[] controlW = {72, 84, 62};
        for (int row = 0; row < 2; row++) {
            final int rowIndex = row;
            int y = top + (row == 0 ? ROW1_CONTROLS_Y : ROW2_CONTROLS_Y);
            nbtButtons[row] = Button.builder(Component.empty(), button -> {
                OutputClassification.GhostRow ghostRow = currentFilter().row(rowIndex);
                ghostRow.matchComponents = !ghostRow.matchComponents;
                updateToggleLabels();
            }).bounds(left + controlX[0], y, controlW[0], 18).build();
            durabilityButtons[row] = Button.builder(Component.empty(), button -> {
                OutputClassification.GhostRow ghostRow = currentFilter().row(rowIndex);
                ghostRow.matchDurability = !ghostRow.matchDurability;
                updateToggleLabels();
            }).bounds(left + controlX[1], y, controlW[1], 18).build();
            modeButtons[row] = Button.builder(Component.empty(), button -> {
                OutputClassification.GhostRow ghostRow = currentFilter().row(rowIndex);
                ghostRow.whitelist = !ghostRow.whitelist;
                updateToggleLabels();
            }).bounds(left + controlX[2], y, controlW[2], 18).build();
            addRenderableWidget(nbtButtons[row]);
            addRenderableWidget(durabilityButtons[row]);
            addRenderableWidget(modeButtons[row]);
        }

        searchBox = new EditBox(font, left + 80, top + SEARCH_Y, 224, 16, Component.translatable("io.search"));
        searchBox.setMaxLength(SearchQuery.MAX_LENGTH);
        searchBox.setHint(Component.translatable("io.search.hint"));
        searchBox.setTooltip(Tooltip.create(Component.translatable("io.search.restriction")));
        searchBox.setValue(currentFilter().search());
        searchBox.setResponder(value -> {
            if (settings != null) {
                currentFilter().setSearch(value);
            }
        });
        addRenderableWidget(searchBox);

        addRenderableWidget(Button.builder(Component.translatable("io.apply"), this::apply)
                .bounds(left + 80, top + 216, 96, 18).build());
        updateToggleLabels();
    }

    private static int[] faceGrid(Direction direction) {
        return switch (direction) {
            case UP -> new int[]{27, 26};
            case WEST -> new int[]{7, 46};
            case NORTH -> new int[]{27, 46};
            case EAST -> new int[]{47, 46};
            case DOWN -> new int[]{7, 66};
            case SOUTH -> new int[]{27, 66};
        };
    }

    private void selectFace(Direction direction) {
        selectedFace = direction;
        if (searchBox != null) {
            searchBox.setValue(currentFilter().search());
        }
        updateToggleLabels();
    }

    private IoPortSettings.FaceSettings currentFace() {
        return settings.face(selectedFace.getName());
    }

    private OutputClassification currentFilter() {
        return currentFace().filter;
    }

    private Component stateLabel(boolean value) {
        return Component.translatable(value ? "io.on" : "io.off");
    }

    private Component faceShortLabel(Direction direction) {
        return Component.translatable("io.face.short." + direction.getName());
    }

    private void updateToggleLabels() {
        IoPortSettings.FaceSettings face = currentFace();
        if (faceButton != null) {
            faceButton.setMessage(Component.translatable("io.face.enabled", stateLabel(face.enabled)));
            inputButton.setMessage(Component.translatable("io.face.input", stateLabel(face.inputEnabled)));
            outputButton.setMessage(Component.translatable("io.face.output", stateLabel(face.outputEnabled)));
            faceButton.visible = inputButton.visible = outputButton.visible = true;
        }
        for (Direction direction : FACE_ORDER) {
            Button button = faceButtons.get(direction);
            if (button == null) {
                continue;
            }
            IoPortSettings.FaceSettings faceState = settings.face(direction.getName());
            button.setMessage(faceShortLabel(direction));
            button.setTooltip(Tooltip.create(Component.translatable("io.face.tooltip",
                    Component.translatable("io.face." + direction.getName()), stateLabel(faceState.enabled),
                    stateLabel(faceState.inputEnabled), stateLabel(faceState.outputEnabled))));
        }
        for (int row = 0; row < 2; row++) {
            if (nbtButtons[row] == null) {
                continue;
            }
            OutputClassification.GhostRow ghostRow = currentFilter().row(row);
            nbtButtons[row].setMessage(Component.translatable("io.row.nbt", stateLabel(ghostRow.matchComponents)));
            durabilityButtons[row].setMessage(Component.translatable("io.row.durability",
                    stateLabel(ghostRow.matchDurability)));
            modeButtons[row].setMessage(Component.translatable(ghostRow.whitelist ? "io.row.whitelist"
                    : "io.row.blacklist"));
        }
    }

    private void apply(Button button) {
        try {
            for (String name : IoPortSettings.FACES) {
                settings.face(name).filter.query();
            }
            // A rule edited through this visual UI no longer relies on the opaque v1 fallback.
            for (String name : IoPortSettings.FACES) {
                settings.face(name).filter.legacyKeyId = null;
            }
            PacketDistributor.sendToServer(new IoPayloads.Save(sessionId, settings.toJson()));
        } catch (RuntimeException e) {
            notice = Component.translatable("io.notice.invalid_selector", e.getMessage()).getString();
            noticeOk = false;
        }
    }

    public void acceptNotice(IoPayloads.Notice payload) {
        if (payload.sessionId() != sessionId) {
            return;
        }
        noticeOk = payload.ok();
        notice = Component.translatable(payload.translationKey()).getString();
    }

    @Override
    public void removed() {
        heldGhost = ItemStack.EMPTY;
        super.removed();
        if (!closedSent) {
            closedSent = true;
            PacketDistributor.sendToServer(new IoPayloads.Close(sessionId));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(gui);
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        renderBackground(gui, mouseX, mouseY, partialTick);
        gui.blit(BACKGROUND, left, top, 0, 0.0F, 0.0F, W, H, W, H);
        gui.drawString(font, title, left + 8, top + 8, TITLE_COLOR, false);
        gui.drawString(font, Component.translatable("io.passive_hint"), left + 80, top + 71, HINT_COLOR, false);
        gui.drawString(font, Component.translatable("io.output_heading"), left + 80, top + 83, TITLE_COLOR, false);
        renderGhostSlots(gui);
        renderInventory(gui);
        renderLabels(gui);
        super.render(gui, mouseX, mouseY, partialTick);
        renderFaceIndicators(gui);
        if (!heldGhost.isEmpty()) {
            gui.renderItem(heldGhost, mouseX - 8, mouseY - 8);
        } else {
            int[] ghost = ghostAt(mouseX, mouseY);
            if (ghost != null) {
                ItemStack stack = currentFilter().row(ghost[0]).getSlot(ghost[1]);
                if (!stack.isEmpty()) {
                    gui.renderTooltip(font, stack, mouseX, mouseY);
                }
            }
        }
    }

    private void renderGhostSlots(GuiGraphics gui) {
        for (int row = 0; row < 2; row++) {
            int y = top + (row == 0 ? ROW1_SLOTS_Y : ROW2_SLOTS_Y);
            OutputClassification.GhostRow ghostRow = currentFilter().row(row);
            for (int slot = 0; slot < OutputClassification.GHOST_SLOTS; slot++) {
                ItemStack stack = ghostRow.getSlot(slot);
                if (!stack.isEmpty()) {
                    gui.renderItem(stack, left + SLOT_X + slot * SLOT_STEP, y);
                }
            }
        }
    }

    private void renderInventory(GuiGraphics gui) {
        if (height < H || minecraft == null || minecraft.player == null) {
            return;
        }
        Inventory inventory = minecraft.player.getInventory();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                ItemStack stack = inventory.getItem(9 + row * 9 + col);
                if (!stack.isEmpty()) {
                    gui.renderItem(stack, left + SLOT_X + col * SLOT_STEP,
                            top + INV_MAIN_Y + row * SLOT_STEP);
                }
            }
        }
        for (int col = 0; col < 9; col++) {
            ItemStack stack = inventory.getItem(col);
            if (!stack.isEmpty()) {
                gui.renderItem(stack, left + SLOT_X + col * SLOT_STEP, top + INV_HOTBAR_Y);
            }
        }
    }

    private void renderLabels(GuiGraphics gui) {
        gui.drawString(font, Component.translatable("io.search.label"), left + 80, top + 176, TITLE_COLOR, false);
        gui.drawString(font, Component.translatable("io.search.legend"), left + 80, top + 205, HINT_COLOR, false);
        gui.drawString(font, Component.translatable("io.ghost.hint"), left + 80, top + 234, HINT_COLOR, true);
        if (!notice.isEmpty()) {
            gui.drawWordWrap(font, Component.literal(notice), left + 182, top + 212, 122,
                    noticeOk ? OK_COLOR : ERROR_COLOR);
        }
    }

    private void renderFaceIndicators(GuiGraphics gui) {
        for (Direction direction : FACE_ORDER) {
            int[] grid = faceGrid(direction);
            int x = left + grid[0];
            int y = top + grid[1];
            if (direction == selectedFace) {
                gui.fill(x - 2, y - 2, x + 20, y - 1, 0xFFFFFFFF);
                gui.fill(x - 2, y + 18, x + 20, y + 19, 0xFFFFFFFF);
                gui.fill(x - 2, y - 1, x - 1, y + 18, 0xFFFFFFFF);
                gui.fill(x + 18, y - 1, x + 19, y + 18, 0xFFFFFFFF);
            }
            IoPortSettings.FaceSettings face = settings.face(direction.getName());
            int first = face.enabled && face.inputEnabled ? INPUT_COLOR : OFF_COLOR;
            int second = face.enabled && face.outputEnabled ? OUTPUT_COLOR : OFF_COLOR;
            gui.fill(x + 3, y + 14, x + 7, y + 16, first);
            gui.fill(x + 9, y + 14, x + 13, y + 16, second);
        }
    }

    private int[] ghostAt(double mouseX, double mouseY) {
        double relX = mouseX - left - SLOT_X + 1;
        if (relX < 0 || relX >= SLOT_STEP * OutputClassification.GHOST_SLOTS) {
            return null;
        }
        int slot = (int) (relX / SLOT_STEP);
        double relY = mouseY - top;
        if (relY >= ROW1_SLOTS_Y - 1 && relY < ROW1_SLOTS_Y - 1 + 18) {
            return new int[]{0, slot};
        }
        if (relY >= ROW2_SLOTS_Y - 1 && relY < ROW2_SLOTS_Y - 1 + 18) {
            return new int[]{1, slot};
        }
        return null;
    }

    private int inventoryAt(double mouseX, double mouseY) {
        if (height < H) {
            return -1;
        }
        double relX = mouseX - left - SLOT_X + 1;
        if (relX < 0 || relX >= SLOT_STEP * 9) {
            return -1;
        }
        int col = (int) (relX / SLOT_STEP);
        double relY = mouseY - top;
        for (int row = 0; row < 3; row++) {
            double y = INV_MAIN_Y + row * SLOT_STEP - 1;
            if (relY >= y && relY < y + 18) {
                return 9 + row * 9 + col;
            }
        }
        if (relY >= INV_HOTBAR_Y - 1 && relY < INV_HOTBAR_Y - 1 + 18) {
            return col;
        }
        return -1;
    }

    /** Screen-space ghost slot area used by the optional JEI drag handler. */
    public Rect2i ghostArea(int row, int slot) {
        int y = top + (row == 0 ? ROW1_SLOTS_Y : ROW2_SLOTS_Y) - 1;
        return new Rect2i(left + SLOT_X + slot * SLOT_STEP - 1, y, 18, 18);
    }

    public boolean isGhostSlotEmpty(int row, int slot) {
        return currentFilter().row(row).getSlot(slot).isEmpty();
    }

    public void setGhostFromJei(int row, int slot, ItemStack stack) {
        if (row >= 0 && row < 2 && slot >= 0 && slot < OutputClassification.GHOST_SLOTS && !stack.isEmpty()) {
            currentFilter().row(row).setSlot(slot, stack);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (searchBox != null && searchBox.isFocused()) {
            searchBox.setFocused(false);
            setFocused(null);
        }
        int[] ghost = ghostAt(mouseX, mouseY);
        if (button == 1 && ghost != null) {
            currentFilter().row(ghost[0]).setSlot(ghost[1], ItemStack.EMPTY);
            return true;
        }
        if (button == 0) {
            if (ghost != null) {
                if (!heldGhost.isEmpty()) {
                    currentFilter().row(ghost[0]).setSlot(ghost[1], heldGhost);
                    heldGhost = ItemStack.EMPTY;
                } else {
                    currentFilter().row(ghost[0]).setSlot(ghost[1], ItemStack.EMPTY);
                }
                return true;
            }
            int inventorySlot = inventoryAt(mouseX, mouseY);
            if (inventorySlot >= 0 && minecraft != null && minecraft.player != null) {
                ItemStack stack = minecraft.player.getInventory().getItem(inventorySlot);
                if (!stack.isEmpty()) {
                    heldGhost = stack.copyWithCount(1);
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (heldGhost.isEmpty()) {
            return super.mouseReleased(mouseX, mouseY, button);
        }
        if (button == 0) {
            int[] ghost = ghostAt(mouseX, mouseY);
            if (ghost != null) {
                currentFilter().row(ghost[0]).setSlot(ghost[1], heldGhost);
            }
        }
        heldGhost = ItemStack.EMPTY;
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!heldGhost.isEmpty() && keyCode == GLFW.GLFW_KEY_ESCAPE) {
            heldGhost = ItemStack.EMPTY;
            return true;
        }
        if (searchBox != null && searchBox.isFocused()) {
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
}
