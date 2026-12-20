package com.ggrgg.simpleinfinistorage.compat;

import java.util.List;

import com.ggrgg.simpleinfinistorage.registry.ModMenus;
import com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalMenu;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiPlayerInventory;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.VanillaEmiRecipeCategories;
import dev.emi.emi.api.recipe.handler.EmiCraftContext;
import dev.emi.emi.api.recipe.handler.EmiRecipeHandler;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

/**
 * Optional EMI bridge. EMI discovers the annotated plugin only when EMI itself is present;
 * neither EMI nor its API is bundled. Like the JEI adapter, only a bounded recipe id is sent
 * to the server, which validates the session and performs all item movement.
 */
@EmiEntrypoint
public final class EmiIoPlugin implements EmiPlugin {
    @Override
    public void register(EmiRegistry registry) {
        registry.addRecipeHandler(ModMenus.TERMINAL.get(), new CraftingTransferHandler());
    }

    private static final class CraftingTransferHandler implements EmiRecipeHandler<TerminalMenu> {
        @Override
        public EmiPlayerInventory getInventory(AbstractContainerScreen<TerminalMenu> screen) {
            // Storage supply is resolved server-side on click; EMI's local inventory only
            // controls its own craftability hints, which this handler deliberately does not use.
            return new EmiPlayerInventory(List.of());
        }

        @Override
        public boolean supportsRecipe(EmiRecipe recipe) {
            if (recipe.getCategory() != VanillaEmiRecipeCategories.CRAFTING || recipe.getId() == null) {
                return false;
            }
            RecipeHolder<?> holder = recipe.getBackingRecipe();
            return holder != null && holder.value() instanceof CraftingRecipe;
        }

        @Override
        public boolean alwaysDisplaySupport(EmiRecipe recipe) {
            return true;
        }

        @Override
        public boolean canCraft(EmiRecipe recipe, EmiCraftContext<TerminalMenu> context) {
            // Only the explicit recipe-screen fill button is handled. Shift-clicking a sidebar
            // craftable recipe has instantaneous-craft semantics that this mod does not provide.
            return context.getType() == EmiCraftContext.Type.FILL_BUTTON && supportsRecipe(recipe);
        }

        @Override
        public boolean craft(EmiRecipe recipe, EmiCraftContext<TerminalMenu> context) {
            if (!canCraft(recipe, context)) {
                return false;
            }
            ResourceLocation recipeId = recipe.getId();
            RecipeViewerRequests.send(context.getScreenHandler(), recipeId);
            return true;
        }
    }
}
