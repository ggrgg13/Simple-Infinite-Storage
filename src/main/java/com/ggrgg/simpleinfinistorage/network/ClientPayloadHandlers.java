package com.ggrgg.simpleinfinistorage.network;

import com.ggrgg.simpleinfinistorage.client.TerminalScreen;

import net.minecraft.client.Minecraft;

/** Client-only payload entry points. Loaded only when a server packet reaches a client. */
public final class ClientPayloadHandlers {
    private ClientPayloadHandlers() {
    }

    public static void onOpen(TerminalPayloads.Open payload) {
        Minecraft.getInstance().setScreen(new TerminalScreen(payload));
    }

    public static void onPage(TerminalPayloads.Page payload) {
        if (Minecraft.getInstance().screen instanceof TerminalScreen screen) {
            screen.acceptPage(payload);
        }
    }

    public static void onPreview(TerminalPayloads.Preview payload) {
        if (Minecraft.getInstance().screen instanceof TerminalScreen screen) {
            screen.acceptPreview(payload);
        }
    }

    public static void onProgress(TerminalPayloads.Progress payload) {
        if (Minecraft.getInstance().screen instanceof TerminalScreen screen) {
            screen.acceptProgress(payload);
        }
    }

    public static void onNotice(TerminalPayloads.Notice payload) {
        if (Minecraft.getInstance().screen instanceof TerminalScreen screen) {
            screen.acceptNotice(payload);
        }
    }

    public static void onIoOpen(IoPayloads.Open payload) {
        Minecraft.getInstance().setScreen(new com.ggrgg.simpleinfinistorage.client.IoScreen(payload));
    }

    public static void onIoNotice(IoPayloads.Notice payload) {
        if (Minecraft.getInstance().screen instanceof com.ggrgg.simpleinfinistorage.client.IoScreen screen) {
            screen.acceptNotice(payload);
        }
    }
}
