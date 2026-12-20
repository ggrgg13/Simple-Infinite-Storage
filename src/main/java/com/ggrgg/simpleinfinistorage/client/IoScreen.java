package com.ggrgg.simpleinfinistorage.client;

import java.util.List;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.config.ModConfig;
import com.ggrgg.simpleinfinistorage.network.IoPayloads;
import com.ggrgg.simpleinfinistorage.storage.IoPortSettings;
import com.ggrgg.simpleinfinistorage.storage.SelectorNode;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Original vanilla-palette editor for one I/O port's database-backed settings. It is a plain
 * form rather than a slot container, so it overrides {@link #renderBackground} to keep the
 * in-world background sharp (the default {@code Screen} background applies the menu blur).
 * Layout leaves separate rows for labels, fields, actions and wrapping validation messages.
 */
public final class IoScreen extends Screen {
    private static final ResourceLocation BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            SimpleInfiniteStorage.MODID, "textures/gui/io_settings.png");
    private static final List<String> FACES = List.of("north", "east", "south", "west", "up", "down");
    private static final int W = 320;
    private static final int H = 210;
    private static final int MARGIN = 12;
    private static final int TITLE_COLOR = 0x404040;
    private static final int HINT_COLOR = 0x505050;
    private static final int OK_COLOR = 0x006000;
    private static final int ERROR_COLOR = 0xAA0000;

    private static final int BUTTONS_Y = 26;
    private static final int SPEED_LABEL_Y = 54;
    private static final int SPEED_BOX_Y = 66;
    private static final int HINT_Y = 87;
    private static final int CONFIG_Y = 98;
    private static final int SELECTOR_LABEL_Y = 114;
    private static final int SELECTOR_BOX_Y = 126;
    private static final int ACTIONS_Y = 150;
    private static final int NOTICE_Y = 180;

    private final long sessionId;
    private IoPortSettings settings;
    private int left;
    private int top;
    private EditBox inputSpeedBox;
    private EditBox outputSpeedBox;
    private EditBox selectorBox;
    private Button inputButton;
    private Button outputButton;
    private Button targetButton;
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
        left = Math.max(0, (width - W) / 2);
        top = Math.max(0, (height - H) / 2);
        int x = left + MARGIN;

        inputButton = Button.builder(inputLabel(), button -> {
            settings.inputEnabled = !settings.inputEnabled;
            button.setMessage(inputLabel());
        }).bounds(x, top + BUTTONS_Y, 94, 20).build();
        addRenderableWidget(inputButton);
        outputButton = Button.builder(outputLabel(), button -> {
            settings.outputEnabled = !settings.outputEnabled;
            button.setMessage(outputLabel());
        }).bounds(x + 100, top + BUTTONS_Y, 94, 20).build();
        addRenderableWidget(outputButton);
        targetButton = Button.builder(faceLabel(), button -> {
            int index = FACES.indexOf(settings.targetFace);
            settings.targetFace = FACES.get((index + 1) % FACES.size());
            button.setMessage(faceLabel());
        }).bounds(x + 200, top + BUTTONS_Y, 94, 20).build();
        addRenderableWidget(targetButton);

        inputSpeedBox = new EditBox(font, x, top + SPEED_BOX_Y, 140, 16, Component.translatable("io.input_speed"));
        inputSpeedBox.setMaxLength(20);
        inputSpeedBox.setValue(Long.toString(settings.inputSpeed));
        addRenderableWidget(inputSpeedBox);
        outputSpeedBox = new EditBox(font, x + 152, top + SPEED_BOX_Y, 140, 16,
                Component.translatable("io.output_speed"));
        outputSpeedBox.setMaxLength(20);
        outputSpeedBox.setValue(Long.toString(settings.outputSpeed));
        addRenderableWidget(outputSpeedBox);

        selectorBox = new EditBox(font, x, top + SELECTOR_BOX_Y, W - 2 * MARGIN, 16,
                Component.translatable("io.selector"));
        selectorBox.setMaxLength(262_144);
        selectorBox.setValue(settings.selector == null ? "" : settings.selector.toJson());
        selectorBox.setHint(Component.translatable("io.selector.hint"));
        addRenderableWidget(selectorBox);

        addRenderableWidget(Button.builder(Component.translatable("io.use_all"), button -> {
            selectorBox.setValue("{\"kind\":\"all\"}");
        }).bounds(x + 202, top + ACTIONS_Y, 94, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("io.apply"), this::apply)
                .bounds(x, top + ACTIONS_Y, 120, 20).build());
    }

    private Component inputLabel() {
        return Component.translatable("io.input", Component.translatable(settings.inputEnabled ? "io.on" : "io.off"));
    }

    private Component outputLabel() {
        return Component.translatable("io.output", Component.translatable(settings.outputEnabled ? "io.on" : "io.off"));
    }

    private Component faceLabel() {
        return Component.translatable("io.target", Component.translatable("io.face." + settings.targetFace));
    }

    private void apply(Button button) {
        try {
            long input = Long.parseLong(inputSpeedBox.getValue().trim());
            long output = Long.parseLong(outputSpeedBox.getValue().trim());
            if (input < -1L || output < -1L) {
                throw new NumberFormatException("negative speed other than -1");
            }
            settings.inputSpeed = input;
            settings.outputSpeed = output;
            String selectorText = selectorBox.getValue().trim();
            settings.selector = selectorText.isEmpty() ? null : SelectorNode.fromJson(selectorText);
            PacketDistributor.sendToServer(new IoPayloads.Save(sessionId, settings.toJson()));
        } catch (NumberFormatException e) {
            notice = Component.translatable("io.notice.invalid_number").getString();
            noticeOk = false;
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

    /**
     * Plain screens blur the world in 1.21.1. This form intentionally uses the same sharp,
     * lightly dimmed in-world background as the vanilla container terminal instead.
     */
    @Override
    public void renderBackground(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(gui);
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        renderBackground(gui, mouseX, mouseY, partialTick);
        gui.blit(BACKGROUND, left, top, 0, 0.0F, 0.0F, W, H, W, H);
        int x = left + MARGIN;

        gui.drawString(font, title, x, top + 10, TITLE_COLOR, false);
        gui.drawString(font, Component.translatable("io.input_speed"), x, top + SPEED_LABEL_Y, TITLE_COLOR, false);
        gui.drawString(font, Component.translatable("io.output_speed"), x + 152, top + SPEED_LABEL_Y, TITLE_COLOR,
                false);
        gui.drawString(font, Component.translatable("io.speed_hint"), x, top + HINT_Y, HINT_COLOR, false);
        String config = Component.translatable("io.config_limits",
                Long.toString(ModConfig.MAX_INPUT_SPEED.get()), Long.toString(ModConfig.MAX_OUTPUT_SPEED.get()))
                .getString();
        gui.drawString(font, config, x, top + CONFIG_Y, HINT_COLOR, false);
        gui.drawString(font, Component.translatable("io.selector"), x, top + SELECTOR_LABEL_Y, TITLE_COLOR, false);
        if (!notice.isEmpty()) {
            gui.drawWordWrap(font, Component.literal(notice), x, top + NOTICE_Y, W - 2 * MARGIN,
                    noticeOk ? OK_COLOR : ERROR_COLOR);
        }
        super.render(gui, mouseX, mouseY, partialTick);
    }
}
