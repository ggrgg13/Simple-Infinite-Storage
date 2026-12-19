package com.ggrgg.simpleinfinistorage.network;

import com.ggrgg.simpleinfinistorage.runtime.StorageService;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ModNetwork {
    private ModNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TerminalPayloads.Open.TYPE, TerminalPayloads.Open.CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandlers.onOpen(payload)));
        registrar.playToClient(TerminalPayloads.Page.TYPE, TerminalPayloads.Page.CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandlers.onPage(payload)));
        registrar.playToClient(TerminalPayloads.Preview.TYPE, TerminalPayloads.Preview.CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandlers.onPreview(payload)));
        registrar.playToClient(TerminalPayloads.Progress.TYPE, TerminalPayloads.Progress.CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandlers.onProgress(payload)));
        registrar.playToClient(TerminalPayloads.Notice.TYPE, TerminalPayloads.Notice.CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandlers.onNotice(payload)));
        registrar.playToClient(IoPayloads.Open.TYPE, IoPayloads.Open.CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandlers.onIoOpen(payload)));
        registrar.playToClient(IoPayloads.Notice.TYPE, IoPayloads.Notice.CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandlers.onIoNotice(payload)));

        registrar.playToServer(TerminalPayloads.Query.TYPE, TerminalPayloads.Query.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available()) {
                        service.terminal().handleQuery(player, payload);
                    }
                }, context.player())));
        registrar.playToServer(TerminalPayloads.Take.TYPE, TerminalPayloads.Take.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available()) {
                        service.terminal().handleTake(player, payload);
                    }
                }, context.player())));
        registrar.playToServer(TerminalPayloads.Deposit.TYPE, TerminalPayloads.Deposit.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available()) {
                        service.terminal().handleDeposit(player, payload);
                    }
                }, context.player())));
        registrar.playToServer(TerminalPayloads.Ghost.TYPE, TerminalPayloads.Ghost.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available()) {
                        service.terminal().handleGhost(player, payload);
                    }
                }, context.player())));
        registrar.playToServer(TerminalPayloads.Craft.TYPE, TerminalPayloads.Craft.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available()) {
                        service.terminal().handleCraft(player, payload);
                    }
                }, context.player())));
        registrar.playToServer(TerminalPayloads.Close.TYPE, TerminalPayloads.Close.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available()) {
                        service.terminal().handleClose(player, payload.sessionId());
                    }
                }, context.player())));
        registrar.playToServer(IoPayloads.Save.TYPE, IoPayloads.Save.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available() && service.io() != null) {
                        service.io().handleSettingsSave(player, payload);
                    }
                }, context.player())));
        registrar.playToServer(IoPayloads.Close.TYPE, IoPayloads.Close.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.io() != null) {
                        service.io().handleSettingsClose(player, payload.sessionId());
                    }
                }, context.player())));
    }

    private static void withService(java.util.function.Consumer<ServerPlayer> action, net.minecraft.world.entity.player.Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            action.accept(serverPlayer);
        }
    }
}
