package com.ggrgg.simpleinfinistorage.compat;

import java.util.ArrayList;
import java.util.List;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.client.IoScreen;
import com.ggrgg.simpleinfinistorage.storage.OutputClassification;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Optional JEI bridge. Only loaded by JEI itself; absence of JEI simply removes the drag source
 * and leaves the I/O editor otherwise unchanged.
 */
@JeiPlugin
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
