package com.ggrgg.simpleinfinistorage;

import com.ggrgg.simpleinfinistorage.config.ModConfig;
import com.ggrgg.simpleinfinistorage.registry.ModBlockEntities;
import com.ggrgg.simpleinfinistorage.registry.ModBlocks;
import com.ggrgg.simpleinfinistorage.registry.ModComponents;
import com.ggrgg.simpleinfinistorage.registry.ModMenus;
import com.ggrgg.simpleinfinistorage.runtime.ModEvents;
import net.neoforged.fml.ModContainer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

@Mod(SimpleInfiniteStorage.MODID)
public class SimpleInfiniteStorage {
    public static final String MODID = "simple_infinite_storage";
    public static final Logger LOGGER = LogUtils.getLogger();

    public SimpleInfiniteStorage(IEventBus modEventBus, ModContainer modContainer) {
        ModBlocks.BLOCKS.register(modEventBus);
        ModBlocks.ITEMS.register(modEventBus);
        ModBlocks.TABS.register(modEventBus);
        ModComponents.COMPONENTS.register(modEventBus);
        ModBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        ModMenus.MENUS.register(modEventBus);
        com.ggrgg.simpleinfinistorage.registry.ModRecipes.SERIALIZERS.register(modEventBus);
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.COMMON, ModConfig.SPEC);
        modEventBus.addListener(com.ggrgg.simpleinfinistorage.datagen.DataGenerators::gather);
        modEventBus.addListener(com.ggrgg.simpleinfinistorage.network.ModNetwork::register);
        modEventBus.addListener(com.ggrgg.simpleinfinistorage.registry.ModCapabilities::register);
        NeoForge.EVENT_BUS.register(ModEvents.class);
    }
}
