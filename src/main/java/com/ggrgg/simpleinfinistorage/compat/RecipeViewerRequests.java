package com.ggrgg.simpleinfinistorage.compat;

import com.ggrgg.simpleinfinistorage.network.TerminalPayloads;
import com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalMenu;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/** Shared client-to-server intent for every optional crafting recipe viewer. */
final class RecipeViewerRequests {
    private static final int MAX_RECIPE_ID_CHARS = 256;

    private RecipeViewerRequests() {
    }

    static void send(TerminalMenu menu, ResourceLocation recipeId) {
        PacketDistributor.sendToServer(payload(menu.sessionId(), recipeId));
    }

    static TerminalPayloads.RecipeTransfer payload(long sessionId, ResourceLocation recipeId) {
        if (recipeId == null || recipeId.toString().length() > MAX_RECIPE_ID_CHARS) {
            throw new IllegalArgumentException("recipe id is missing or longer than " + MAX_RECIPE_ID_CHARS);
        }
        return new TerminalPayloads.RecipeTransfer(sessionId, recipeId);
    }
}
