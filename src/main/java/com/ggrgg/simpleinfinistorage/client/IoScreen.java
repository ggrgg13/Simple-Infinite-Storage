package com.ggrgg.simpleinfinistorage.client;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.io.IoMenu;
import com.ggrgg.simpleinfinistorage.network.IoPayloads;
import com.ggrgg.simpleinfinistorage.search.SearchQuery;
import com.ggrgg.simpleinfinistorage.storage.IoPortSettings;
import com.ggrgg.simpleinfinistorage.storage.OutputClassification;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import org.lwjgl.glfw.GLFW;

/**
 * Original vanilla-grey I/O editor on a real player-inventory menu. Six face buttons stay on the
 * left; clicking changes the main panel. Only the two classification rows are ghost slots: real
 * inventory clicks belong to vanilla, and a stack on the cursor can be dropped onto a ghost slot
 * to copy its prototype without consuming the held stack. Left-clicking a ghost with an empty
 * cursor removes it, as does right-clicking with anything on the cursor. Text search and backend
 * semantics live outside this client class. The menu also makes JEI render its normal recipe and
 * bookmark overlay. The save action is a square floppy-icon button with a hover tooltip, and a
 * two-line redstone button cycles the whole-port signal response without touching face settings.
 * Two numeric boxes in the lower-right spare column edit port output speed and tick frequency.
 */
public final class IoScreen extends AbstractContainerScreen<IoMenu> {
    private static final ResourceLocation BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            SimpleInfiniteStorage.MODID, "textures/gui/io_settings.png");
    private static final ResourceLocation SAVE_ICON = ResourceLocation.fromNamespaceAndPath(
            SimpleInfiniteStorage.MODID, "textures/gui/save_icon.png");
    public static final int W = 314;
    public static final int H = 232;
    public static final int GHOST_X = 142;
    public static final int ROW1_Y = 54;
    public static final int ROW2_Y = 76;
    private static final int RIGHT_X = 80;
    private static final int APPLY_X = 26;
    private static final int APPLY_Y = 92;
    private static final int APPLY_WIDTH = 20;
    private static final int APPLY_HEIGHT = 20;
    private static final int REDSTONE_X = 2;
    private static final int REDSTONE_Y = 116;
    private static final int REDSTONE_WIDTH = 70;
    private static final int REDSTONE_HEIGHT = 30;
    private static final int NOTICE_X = 4;
    private static final int NOTICE_Y = 150;
    private static final int NOTICE_WIDTH = 66;
    private static final int OUTPUT_FIELDS_X = 241;
    private static final int OUTPUT_FIELD_WIDTH = 62;
    private static final int OUTPUT_FIELD_HEIGHT = 16;
    private static final int SPEED_LABEL_Y = 140;
    private static final int SPEED_FIELD_Y = 150;
    private static final int FREQUENCY_LABEL_Y = 171;
    private static final int FREQUENCY_FIELD_Y = 181;
    private static final int SLOT_STEP = 18;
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
    private EditBox searchBox;
    private EditBox speedBox;
    private EditBox frequencyBox;
    private Button faceButton;
    private Button inputButton;
    private Button outputButton;
    private Button redstoneButton;
    private final Map<Direction, Button> faceButtons = new EnumMap<>(Direction.class);
    private final Button[] nbtButtons = new Button[2];
    private final Button[] durabilityButtons = new Button[2];
    private final Button[] modeButtons = new Button[2];
    private String notice = "";
    private boolean noticeOk = true;
    private boolean closedSent;

    public IoScreen(IoMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.sessionId = menu.sessionId();
        this.imageWidth = W;
        this.imageHeight = H;
        try {
            this.settings = IoPortSettings.fromJson(menu.settingsJson());
        } catch (RuntimeException e) {
            this.settings = new IoPortSettings();
            this.notice = Component.translatable("io.notice.invalid").getString();
            this.noticeOk = false;
        }
    }

    @Override
    protected void init() {
        super.init();

        addRenderableWidget(Button.builder(Component.empty(), button -> {
            IoPortSettings.FaceSettings face = currentFace();
            face.enabled = !face.enabled;
            updateToggleLabels();
        }).bounds(leftPos + RIGHT_X, topPos + 8, 106, 18).build());
        faceButton = (Button) renderables.get(renderables.size() - 1);
        addRenderableWidget(Button.builder(Component.translatable("io.all_on"), button -> {
            settings.allFacesEnabled(true);
            updateToggleLabels();
        }).bounds(leftPos + RIGHT_X + 110, topPos + 8, 54, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("io.all_off"), button -> {
            settings.allFacesEnabled(false);
            updateToggleLabels();
        }).bounds(leftPos + RIGHT_X + 168, topPos + 8, 54, 18).build());

        for (Direction direction : FACE_ORDER) {
            int[] grid = faceGrid(direction);
            Button button = Button.builder(faceShortLabel(direction), b -> selectFace(direction))
                    .bounds(leftPos + grid[0], topPos + grid[1], 18, 18).build();
            faceButtons.put(direction, button);
            addRenderableWidget(button);
        }

        inputButton = Button.builder(Component.empty(), button -> {
            IoPortSettings.FaceSettings face = currentFace();
            face.inputEnabled = !face.inputEnabled;
            updateToggleLabels();
        }).bounds(leftPos + RIGHT_X, topPos + 30, 110, 18).build();
        addRenderableWidget(inputButton);
        outputButton = Button.builder(Component.empty(), button -> {
            IoPortSettings.FaceSettings face = currentFace();
            face.outputEnabled = !face.outputEnabled;
            updateToggleLabels();
        }).bounds(leftPos + RIGHT_X + 114, topPos + 30, 110, 18).build();
        addRenderableWidget(outputButton);

        int[] controlX = {RIGHT_X, RIGHT_X + 20, RIGHT_X + 40};
        for (int row = 0; row < 2; row++) {
            final int rowIndex = row;
            int y = topPos + (row == 0 ? ROW1_Y : ROW2_Y);
            nbtButtons[row] = Button.builder(Component.empty(), button -> {
                OutputClassification.GhostRow ghostRow = currentFilter().row(rowIndex);
                ghostRow.matchComponents = !ghostRow.matchComponents;
                updateToggleLabels();
            }).bounds(leftPos + controlX[0], y, 18, 18).build();
            durabilityButtons[row] = Button.builder(Component.empty(), button -> {
                OutputClassification.GhostRow ghostRow = currentFilter().row(rowIndex);
                ghostRow.matchDurability = !ghostRow.matchDurability;
                updateToggleLabels();
            }).bounds(leftPos + controlX[1], y, 18, 18).build();
            modeButtons[row] = Button.builder(Component.empty(), button -> {
                OutputClassification.GhostRow ghostRow = currentFilter().row(rowIndex);
                ghostRow.whitelist = !ghostRow.whitelist;
                updateToggleLabels();
            }).bounds(leftPos + controlX[2], y, 18, 18).build();
            addRenderableWidget(nbtButtons[row]);
            addRenderableWidget(durabilityButtons[row]);
            addRenderableWidget(modeButtons[row]);
        }

        searchBox = new EditBox(font, leftPos + RIGHT_X, topPos + 100, 224, 16,
                Component.translatable("io.search"));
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

        // Numeric output controls live in the narrow lower-right space beside the real inventory.
        // -1 is meaningful for speed, so only that field permits a minus sign; frequency is a
        // positive whole number of ticks between whole-port output passes.
        speedBox = new EditBox(font, leftPos + OUTPUT_FIELDS_X, topPos + SPEED_FIELD_Y,
                OUTPUT_FIELD_WIDTH, OUTPUT_FIELD_HEIGHT, Component.translatable("io.output.speed"));
        speedBox.setMaxLength(19);
        speedBox.setFilter(value -> value.matches("-?\\d*"));
        speedBox.setValue(Long.toString(settings.outputSpeed));
        speedBox.setTooltip(Tooltip.create(Component.translatable("io.output.speed.tooltip")));
        addRenderableWidget(speedBox);
        frequencyBox = new EditBox(font, leftPos + OUTPUT_FIELDS_X, topPos + FREQUENCY_FIELD_Y,
                OUTPUT_FIELD_WIDTH, OUTPUT_FIELD_HEIGHT, Component.translatable("io.output.frequency"));
        frequencyBox.setMaxLength(19);
        frequencyBox.setFilter(value -> value.matches("\\d*"));
        frequencyBox.setValue(Long.toString(settings.outputFrequencyTicks));
        frequencyBox.setTooltip(Tooltip.create(Component.translatable("io.output.frequency.tooltip")));
        addRenderableWidget(frequencyBox);

        Button saveButton = Button.builder(Component.empty(), this::apply)
                .bounds(leftPos + APPLY_X, topPos + APPLY_Y, APPLY_WIDTH, APPLY_HEIGHT).build();
        saveButton.setTooltip(Tooltip.create(Component.translatable("io.apply")));
        addRenderableWidget(saveButton);

        redstoneButton = Button.builder(Component.empty(), button -> {
            settings.redstoneMode = settings.redstoneMode.next();
            updateToggleLabels();
        }).bounds(leftPos + REDSTONE_X, topPos + REDSTONE_Y, REDSTONE_WIDTH, REDSTONE_HEIGHT).build();
        addRenderableWidget(redstoneButton);
        updateToggleLabels();
    }

    private static int[] faceGrid(Direction direction) {
        return switch (direction) {
            case UP -> new int[]{27, 46};
            case WEST -> new int[]{7, 46};
            case NORTH -> new int[]{27, 26};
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
        }
        if (redstoneButton != null) {
            redstoneButton.setTooltip(Tooltip.create(Component.translatable(
                    "io.redstone.tooltip." + settings.redstoneMode.id())));
        }
        for (Direction direction : FACE_ORDER) {
            Button button = faceButtons.get(direction);
            if (button == null) {
                continue;
            }
            IoPortSettings.FaceSettings faceState = settings.face(direction.getName());
            button.setTooltip(Tooltip.create(Component.translatable("io.face.tooltip",
                    Component.translatable("io.face." + direction.getName()), stateLabel(faceState.enabled),
                    stateLabel(faceState.inputEnabled), stateLabel(faceState.outputEnabled))));
        }
        for (int row = 0; row < 2; row++) {
            if (nbtButtons[row] == null) {
                continue;
            }
            OutputClassification.GhostRow ghostRow = currentFilter().row(row);
            nbtButtons[row].setMessage(Component.literal(ghostRow.matchComponents ? "N*" : "N"));
            nbtButtons[row].setTooltip(Tooltip.create(
                    Component.translatable("io.row.nbt", stateLabel(ghostRow.matchComponents))));
            durabilityButtons[row].setMessage(Component.literal(ghostRow.matchDurability ? "D*" : "D"));
            durabilityButtons[row].setTooltip(Tooltip.create(
                    Component.translatable("io.row.durability", stateLabel(ghostRow.matchDurability))));
            modeButtons[row].setMessage(Component.literal(ghostRow.whitelist ? "W" : "B"));
            modeButtons[row].setTooltip(Tooltip.create(Component.translatable("io.row.mode.tooltip",
                    Component.translatable(ghostRow.whitelist ? "io.row.whitelist" : "io.row.blacklist"))));
        }
    }

    private void reject(String translationKey) {
        notice = Component.translatable(translationKey).getString();
        noticeOk = false;
    }

    /** Reads both numeric boxes; invalid text never sends a packet or mutates saved settings. */
    private boolean readOutputNumbers() {
        long speed;
        long frequency;
        try {
            speed = Long.parseLong(speedBox.getValue().trim());
            frequency = Long.parseLong(frequencyBox.getValue().trim());
        } catch (NumberFormatException e) {
            reject("io.notice.invalid_number");
            return false;
        }
        if (speed < -1L) {
            reject("io.notice.speed_range");
            return false;
        }
        if (frequency < 1L) {
            reject("io.notice.frequency_range");
            return false;
        }
        settings.outputSpeed = speed;
        settings.outputFrequencyTicks = frequency;
        return true;
    }

    /** Serializes the entire six-face settings object, not only the currently selected face. */
    private void apply(Button button) {
        if (!readOutputNumbers()) {
            return;
        }
        try {
            for (String name : IoPortSettings.FACES) {
                settings.face(name).filter.query();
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
    protected void renderBg(GuiGraphics gui, float partialTick, int mouseX, int mouseY) {
        gui.blit(BACKGROUND, leftPos, topPos, 0, 0.0F, 0.0F, W, H, W, H);
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        // AbstractContainerScreen renders the dimmed world, our untinted texture, real slots,
        // vanilla carried stack and JEI-compatible hooks exactly once.
        super.render(gui, mouseX, mouseY, partialTick);
        renderFaceIndicators(gui);
        renderActionButtons(gui);
        // Container item tooltips are not drawn by super.render in this version; vanilla screens
        // invoke this explicitly after slots/labels. Doing the same restores real inventory and
        // ghost tooltips, including our record-id line.
        renderTooltip(gui, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics gui, int mouseX, int mouseY) {
        for (int row = 0; row < 2; row++) {
            int y = row == 0 ? ROW1_Y : ROW2_Y;
            OutputClassification.GhostRow ghostRow = currentFilter().row(row);
            for (int slot = 0; slot < OutputClassification.GHOST_SLOTS; slot++) {
                ItemStack stack = ghostRow.getSlot(slot);
                if (!stack.isEmpty()) {
                    gui.renderItem(stack, GHOST_X + slot * SLOT_STEP, y);
                }
            }
        }
        gui.drawString(font, Component.translatable("io.search.legend.logic"), RIGHT_X, 119, HINT_COLOR, false);
        gui.drawString(font, Component.translatable("io.search.legend.terms"), RIGHT_X, 128, HINT_COLOR, false);
        gui.drawString(font, Component.translatable("io.output.speed"), OUTPUT_FIELDS_X, SPEED_LABEL_Y, HINT_COLOR, false);
        gui.drawString(font, Component.translatable("io.output.frequency"), OUTPUT_FIELDS_X, FREQUENCY_LABEL_Y, HINT_COLOR, false);
        if (!notice.isEmpty()) {
            gui.drawWordWrap(font, Component.literal(notice), NOTICE_X, NOTICE_Y, NOTICE_WIDTH,
                    noticeOk ? OK_COLOR : ERROR_COLOR);
        }
    }

    private void renderFaceIndicators(GuiGraphics gui) {
        for (Direction direction : FACE_ORDER) {
            int[] grid = faceGrid(direction);
            int x = leftPos + grid[0];
            int y = topPos + grid[1];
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

    /** Draws the floppy glyph on its square button and the two-line redstone-mode button. */
    private void renderActionButtons(GuiGraphics gui) {
        gui.blit(SAVE_ICON, leftPos + APPLY_X + 2, topPos + APPLY_Y + 2, 0, 0.0F, 0.0F, 16, 16, 16, 16);
        if (redstoneButton == null) {
            return;
        }
        int color = redstoneButton.isHoveredOrFocused() ? 0xFFFFA0 : 0xFFFFFF;
        int centerX = leftPos + REDSTONE_X + REDSTONE_WIDTH / 2;
        gui.drawCenteredString(font, Component.translatable("io.redstone.heading"), centerX,
                topPos + REDSTONE_Y + 6, color);
        gui.drawCenteredString(font, Component.translatable("io.redstone.value." + settings.redstoneMode.id()),
                centerX, topPos + REDSTONE_Y + 16, color);
    }

    private int[] ghostAt(double mouseX, double mouseY) {
        double relX = mouseX - leftPos - GHOST_X + 1;
        if (relX < 0 || relX >= SLOT_STEP * OutputClassification.GHOST_SLOTS) {
            return null;
        }
        int slot = (int) (relX / SLOT_STEP);
        double relY = mouseY - topPos;
        if (relY >= ROW1_Y - 1 && relY < ROW1_Y - 1 + 18) {
            return new int[]{0, slot};
        }
        if (relY >= ROW2_Y - 1 && relY < ROW2_Y - 1 + 18) {
            return new int[]{1, slot};
        }
        return null;
    }

    /** Screen-space ghost slot area used by the optional JEI drag handler. */
    public Rect2i ghostArea(int row, int slot) {
        int y = topPos + (row == 0 ? ROW1_Y : ROW2_Y) - 1;
        return new Rect2i(leftPos + GHOST_X + slot * SLOT_STEP - 1, y, 18, 18);
    }

    public boolean isGhostSlotEmpty(int row, int slot) {
        return currentFilter().row(row).getSlot(slot).isEmpty();
    }

    public void setGhostFromJei(int row, int slot, ItemStack stack) {
        if (row >= 0 && row < 2 && slot >= 0 && slot < OutputClassification.GHOST_SLOTS && !stack.isEmpty()) {
            currentFilter().row(row).setSlot(slot, stack);
        }
    }

    private void copyCarriedIntoGhost(int row, int slot) {
        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty()) {
            currentFilter().row(row).setSlot(slot, carried);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int[] ghost = ghostAt(mouseX, mouseY);
        if (ghost != null) {
            for (EditBox box : new EditBox[]{searchBox, speedBox, frequencyBox}) {
                if (box != null && box.isFocused()) {
                    box.setFocused(false);
                }
            }
            setFocused(null);
            if (button == 1) {
                currentFilter().row(ghost[0]).setSlot(ghost[1], ItemStack.EMPTY);
            } else if (button == 0) {
                if (menu.getCarried().isEmpty()) {
                    // Empty-hand left click removes the ghost, symmetric with right-click.
                    currentFilter().row(ghost[0]).setSlot(ghost[1], ItemStack.EMPTY);
                } else {
                    // With a real stack held, left click copies its prototype and never consumes it.
                    copyCarriedIntoGhost(ghost[0], ghost[1]);
                }
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        int[] ghost = ghostAt(mouseX, mouseY);
        if (ghost != null) {
            if (button == 0) {
                // A drag started on a real inventory slot finishes here by copying, not dropping.
                copyCarriedIntoGhost(ghost[0], ghost[1]);
            }
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    protected void renderTooltip(GuiGraphics gui, int mouseX, int mouseY) {
        if (menu.getCarried().isEmpty()) {
            int[] ghost = ghostAt(mouseX, mouseY);
            if (ghost != null) {
                ItemStack stack = currentFilter().row(ghost[0]).getSlot(ghost[1]);
                if (!stack.isEmpty()) {
                    gui.renderTooltip(font, stack, mouseX, mouseY);
                    return;
                }
            }
        }
        super.renderTooltip(gui, mouseX, mouseY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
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
