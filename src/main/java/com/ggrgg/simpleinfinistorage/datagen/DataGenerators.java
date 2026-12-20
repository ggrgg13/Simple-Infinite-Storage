package com.ggrgg.simpleinfinistorage.datagen;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.DataGenerator;
import net.minecraft.data.PackOutput;
import net.minecraft.data.loot.LootTableProvider;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.neoforged.neoforge.common.data.ExistingFileHelper;
import net.neoforged.neoforge.data.event.GatherDataEvent;

public final class DataGenerators {
    private DataGenerators() {
    }

    public static void gather(GatherDataEvent event) {
        DataGenerator generator = event.getGenerator();
        PackOutput output = generator.getPackOutput();
        ExistingFileHelper helper = event.getExistingFileHelper();
        CompletableFuture<HolderLookup.Provider> lookup = event.getLookupProvider();
        if (event.includeServer()) {
            generator.addProvider(true, new ModRecipeProvider(output, lookup));
            generator.addProvider(true, new ModItemTagsProvider(output, lookup, helper));
            generator.addProvider(true, new ModBlockTagsProvider(output, lookup, helper));
            generator.addProvider(true, new LootTableProvider(output, Collections.emptySet(),
                    List.of(new LootTableProvider.SubProviderEntry(ModBlockLoot::new, LootContextParamSets.BLOCK)),
                    lookup));
        }
        if (event.includeClient()) {
            generator.addProvider(true, new ModBlockStates(output, helper));
            generator.addProvider(true, new ModItemModels(output, helper));
            generator.addProvider(true, new ModLanguage(output, "en_us"));
            generator.addProvider(true, new ModLanguage(output, "zh_cn"));
        }
    }
}
