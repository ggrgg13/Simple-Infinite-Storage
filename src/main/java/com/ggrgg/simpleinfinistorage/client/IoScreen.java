package com.ggrgg.simpleinfinistorage.client;

import java.util.List;

import com.ggrgg.simpleinfinistorage.config.ModConfig;
import com.ggrgg.simpleinfinistorage.network.IoPayloads;
import com.ggrgg.simpleinfinistorage.storage.IoPortSettings;
import com.ggrgg.simpleinfinistorage.storage.SelectorNode;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Original compact editor for one I/O port's database-backed settings. */
public final class IoScreen extends Screen {
    private static final List<String> FACES = List.of("north", "east", "south", "west", "up", "down");
    private static final int W = 304;
    private static final int H = 178;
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
        int x = left + 10;
        int y = top + 10;
        inputButton = Button.builder(inputLabel(), button -> {
            settings.inputEnabled = !settings.inputEnabled;
            button.setMessage(inputLabel());
        }).bounds(x, y, 92, 18).build();
        addRenderableWidget(inputButton);
        outputButton = Button.builder(outputLabel(), button -> {
            settings.outputEnabled = !settings.outputEnabled;
            button.setMessage(outputLabel());
        }).bounds(x + 100, y, 92, 18).build();
        addRenderableWidget(outputButton);
        targetButton = Button.builder(faceLabel(), button -> {
            int index = FACES.indexOf(settings.targetFace);
            settings.targetFace = FACES.get((index + 1) % FACES.size());
            button.setMessage(faceLabel());
        }).bounds(x + 200, y, 84, 18).build();
        addRenderableWidget(targetButton);

        inputSpeedBox = new EditBox(font, x + 66, y + 28, 80, 16, Component.translatable("io.input_speed"));
        inputSpeedBox.setMaxLength(20);
        inputSpeedBox.setValue(Long.toString(settings.inputSpeed));
        addRenderableWidget(inputSpeedBox);
        outputSpeedBox = new EditBox(font, x + 178, y + 28, 80, 16, Component.translatable("io.output_speed"));
        outputSpeedBox.setMaxLength(20);
        outputSpeedBox.setValue(Long.toString(settings.outputSpeed));
        addRenderableWidget(outputSpeedBox);

        selectorBox = new EditBox(font, x, y + 62, 284, 16, Component.translatable("io.selector"));
        selectorBox.setMaxLength(262_144);
        selectorBox.setValue(settings.selector == null ? "" : settings.selector.toJson());
        selectorBox.setHint(Component.translatable("io.selector.hint"));
        addRenderableWidget(selectorBox);

        addRenderableWidget(Button.builder(Component.translatable("io.use_all"), button -> {
            selectorBox.setValue("{\"kind\":\"all\"}");
        }).bounds(x + 190, y + 84, 94, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("io.apply"), this::apply).bounds(x, y + 122, 110, 20).build());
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

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        renderBackground(gui, mouseX, mouseY, partialTick);
        gui.fill(left, top, left + W, top + H, 0xEE171F28);
        gui.fill(left + 1, top + 1, left + W - 1, top + 3, 0xFFF0A854);
        int x = left + 10;
        int y = top + 10;
        gui.drawString(font, Component.translatable("io.input_speed"), x, y + 32, 0xFFE6EDF3, false);
        gui.drawString(font, Component.translatable("io.output_speed"), x + 148, y + 32, 0xFFE6EDF3, false);
        gui.drawString(font, Component.translatable("io.selector"), x, y + 51, 0xFFE6EDF3, false);
        gui.drawString(font, Component.translatable("io.speed_hint"), x, y + 104, 0xFF9DB0C3, false);
        String config = Component.translatable("io.config_limits",
                Long.toString(ModConfig.MAX_INPUT_SPEED.get()), Long.toString(ModConfig.MAX_OUTPUT_SPEED.get())).getString();
        gui.drawString(font, config, x, y + 143, 0xFF9DB0C3, false);
        if (!notice.isEmpty()) {
            gui.drawWordWrap(font, Component.literal(notice), x, y + 156, 284, noticeOk ? 0xFF4FC9BA : 0xFFFF7A7A);
        }
        super.render(gui, mouseX, mouseY, partialTick);
    }
}
