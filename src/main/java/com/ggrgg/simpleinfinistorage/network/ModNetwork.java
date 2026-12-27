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
        registrar.playToClient(TerminalPayloads.Page.TYPE, TerminalPayloads.Page.CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandlers.onPage(payload)));
        registrar.playToClient(TerminalPayloads.Amounts.TYPE, TerminalPayloads.Amounts.CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandlers.onAmounts(payload)));
        registrar.playToClient(TerminalPayloads.Notice.TYPE, TerminalPayloads.Notice.CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandlers.onNotice(payload)));
        registrar.playToClient(IoPayloads.Notice.TYPE, IoPayloads.Notice.CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandlers.onIoNotice(payload)));

        registrar.playToServer(TerminalPayloads.Query.TYPE, TerminalPayloads.Query.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available()) {
                        service.terminal().handleQuery(player, payload);
                    }
                }, context.player())));
        registrar.playToServer(TerminalPayloads.PageAck.TYPE, TerminalPayloads.PageAck.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available()) {
                        service.terminal().handlePageAck(player, payload);
                    }
                }, context.player())));
        registrar.playToServer(TerminalPayloads.Viewport.TYPE, TerminalPayloads.Viewport.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available()) {
                        service.terminal().handleViewport(player, payload);
                    }
                }, context.player())));
        registrar.playToServer(TerminalPayloads.Preferences.TYPE, TerminalPayloads.Preferences.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available()) {
                        service.terminal().handlePreferences(player, payload);
                    }
                }, context.player())));
        registrar.playToServer(TerminalPayloads.RecipeTransfer.TYPE, TerminalPayloads.RecipeTransfer.CODEC,
                (payload, context) -> context.enqueueWork(() -> withService(player -> {
                    StorageService service = StorageService.current();
                    if (service != null && service.available()) {
                        service.terminal().handleRecipeTransfer(player, payload);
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
