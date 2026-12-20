package com.ggrgg.simpleinfinistorage.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.client.IoScreen;
import com.ggrgg.simpleinfinistorage.network.TerminalPayloads;
import com.ggrgg.simpleinfinistorage.registry.ModMenus;
import com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalMenu;
import com.ggrgg.simpleinfinistorage.storage.OutputClassification;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.transfer.IRecipeTransferContext;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.recipe.transfer.RecipeTransferResult;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Optional JEI bridge. Only loaded by JEI itself; absence of JEI simply removes the recipe
 * transfer button and I/O ghost drag source. The crafting transfer only sends the bounded recipe
 * id to the server, which performs all selection and item movement.
 */
@JeiPlugin
@SuppressWarnings("removal")
public final class JeiIoPlugin implements IModPlugin {
    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath(
            SimpleInfiniteStorage.MODID, "io_ghost_handler");

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGhostIngredientHandler(IoScreen.class, new GhostHandler());
    }

    @Override
    public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration) {
        registration.addRecipeTransferHandler(new CraftingTransferHandler(), RecipeTypes.CRAFTING);
    }

    /**
     * Always reports the transfer as usable, including for partial or absent ingredients.
     * A real click sends only the recipe id; the server stocks whatever it can into the real
     * grid using player inventory first and exact stored candidates second.
     */
    private static final class CraftingTransferHandler
            implements IRecipeTransferHandler<TerminalMenu, RecipeHolder<CraftingRecipe>> {
        @Override
        public Class<? extends TerminalMenu> getContainerClass() {
            return TerminalMenu.class;
        }

        @Override
        public Optional<net.minecraft.world.inventory.MenuType<TerminalMenu>> getMenuType() {
            return Optional.of(ModMenus.TERMINAL.get());
        }

        @Override
        public mezz.jei.api.recipe.RecipeType<RecipeHolder<CraftingRecipe>> getRecipeType() {
            return RecipeTypes.CRAFTING;
        }

        @Override
        public IRecipeTransferError transferRecipe(
                IRecipeTransferContext<RecipeHolder<CraftingRecipe>, TerminalMenu> context, boolean doTransfer) {
            if (doTransfer) {
                request(context.getContainer(), context.getRecipe());
                context.completeRecipeTransfer(RecipeTransferResult.SUCCESS);
            }
            return null;
        }

        @Deprecated
        @Override
        public IRecipeTransferError transferRecipe(TerminalMenu menu, RecipeHolder<CraftingRecipe> recipe,
                                                   IRecipeSlotsView recipeSlots, Player player,
                                                   boolean maxTransfer, boolean doTransfer) {
            if (doTransfer) {
                request(menu, recipe);
            }
            return null;
        }

        private static void request(TerminalMenu menu, RecipeHolder<CraftingRecipe> recipe) {
            PacketDistributor.sendToServer(new TerminalPayloads.RecipeTransfer(menu.sessionId(), recipe.id()));
        }
    }

    private static final class GhostHandler implements IGhostIngredientHandler<IoScreen> {
        @Override
        public <I> List<Target<I>> getTargetsTyped(IoScreen screen, ITypedIngredient<I> ingredient,
                                                    boolean doStart) {
            Object value = ingredient.getIngredient();
            if (!(value instanceof ItemStack stack) || stack.isEmpty()) {
                return List.of();
            }
            List<Target<I>> targets = new ArrayList<>();
            for (int row = 0; row < 2; row++) {
                for (int slot = 0; slot < OutputClassification.GHOST_SLOTS; slot++) {
                    if (!screen.isGhostSlotEmpty(row, slot)) {
                        continue;
                    }
                    final int targetRow = row;
                    final int targetSlot = slot;
                    targets.add(new Target<I>() {
                        @Override
                        public Rect2i getArea() {
                            return screen.ghostArea(targetRow, targetSlot);
                        }

                        @Override
                        public void accept(I object) {
                            if (object instanceof ItemStack dropped && !dropped.isEmpty()) {
                                screen.setGhostFromJei(targetRow, targetSlot, dropped);
                            }
                        }
                    });
                }
            }
            return targets;
        }

        @Override
        public void onComplete() {
            // IoScreen copies the prototype into its own settings; no cursor state is held by JEI.
        }
    }
}
