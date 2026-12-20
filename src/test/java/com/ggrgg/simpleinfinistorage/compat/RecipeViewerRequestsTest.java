package com.ggrgg.simpleinfinistorage.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.ggrgg.simpleinfinistorage.network.TerminalPayloads;

import net.minecraft.resources.ResourceLocation;

import org.junit.jupiter.api.Test;

class RecipeViewerRequestsTest {
    @Test
    void everyViewerSendsOnlySessionAndBoundedRecipeId() {
        ResourceLocation recipeId = ResourceLocation.fromNamespaceAndPath("minecraft", "wooden_pickaxe");
        TerminalPayloads.RecipeTransfer payload = RecipeViewerRequests.payload(0x1020304050607080L, recipeId);
        assertEquals(0x1020304050607080L, payload.sessionId());
        assertEquals(recipeId, payload.recipeId());

        ResourceLocation tooLong = ResourceLocation.fromNamespaceAndPath("minecraft", "a".repeat(250));
        assertThrows(IllegalArgumentException.class, () -> RecipeViewerRequests.payload(7L, tooLong));
        assertThrows(IllegalArgumentException.class, () -> RecipeViewerRequests.payload(7L, null));
    }
}
