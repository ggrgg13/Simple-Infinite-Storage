package com.ggrgg.simpleinfinistorage.compat;

import java.util.Optional;

import com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalMenu;

import me.shedaniel.rei.api.client.plugins.REIClientPlugin;
import me.shedaniel.rei.api.client.registry.transfer.TransferHandler;
import me.shedaniel.rei.api.client.registry.transfer.TransferHandlerRegistry;
import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.display.Display;
import me.shedaniel.rei.forge.REIPluginClient;
import net.minecraft.resources.ResourceLocation;

/**
 * Optional REI bridge. This client plugin is discovered only by REI; no REI classes are bundled.
 * Supported vanilla crafting displays send only their recipe id to the same server-side transfer
 * path used by JEI and EMI, so player inventory priority and storage search remain authoritative.
 */
@REIPluginClient
public final class ReiIoPlugin implements REIClientPlugin {
    private static final CategoryIdentifier<?> CRAFTING =
            CategoryIdentifier.of("minecraft", "plugins/crafting");

    @Override
    public void registerTransferHandlers(TransferHandlerRegistry registry) {
        registry.register(new CraftingTransferHandler());
    }

    private static final class CraftingTransferHandler implements TransferHandler {
        @Override
        public Result handle(Context context) {
            if (!(context.getMenu() instanceof TerminalMenu terminal)) {
                return Result.createNotApplicable();
            }
            Display display = context.getDisplay();
            if (!CRAFTING.equals(display.getCategoryIdentifier())) {
                return Result.createNotApplicable();
            }
            Optional<ResourceLocation> recipeId = display.getDisplayLocation();
            if (recipeId.isEmpty()) {
                return Result.createNotApplicable();
            }
            if (context.isActuallyCrafting()) {
                RecipeViewerRequests.send(terminal, recipeId.get());
            }
            // Reporting success for the preview also enables the fill button without requiring
            // all ingredients to be present client-side; the server stocks whatever it can.
            return Result.createSuccessful().blocksFurtherHandling();
        }
    }
}
