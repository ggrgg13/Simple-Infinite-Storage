package com.ggrgg.simpleinfinistorage.registry;

import java.util.function.Supplier;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.block.MainStorageBlock;
import com.ggrgg.simpleinfinistorage.block.ExtenderBlock;
import com.ggrgg.simpleinfinistorage.block.IoBlock;
import com.ggrgg.simpleinfinistorage.item.StorageBlockItem;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlocks {
    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(Registries.BLOCK, SimpleInfiniteStorage.MODID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(Registries.ITEM, SimpleInfiniteStorage.MODID);
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, SimpleInfiniteStorage.MODID);

    public static final DeferredHolder<Block, MainStorageBlock> STORAGE_BLOCK = BLOCKS.register("storage_block",
            () -> new MainStorageBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.5F)
                    .requiresCorrectToolForDrops()));

    public static final DeferredHolder<Item, StorageBlockItem> STORAGE_ITEM = ITEMS.register("storage_block",
            () -> new StorageBlockItem(STORAGE_BLOCK.get(), new Item.Properties()));

    public static final DeferredHolder<Block, IoBlock> IO_BLOCK = BLOCKS.register("io_block",
            () -> new IoBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.5F)
                    .requiresCorrectToolForDrops()));
    public static final DeferredHolder<Item, net.minecraft.world.item.BlockItem> IO_ITEM = ITEMS.register("io_block",
            () -> new net.minecraft.world.item.BlockItem(IO_BLOCK.get(), new Item.Properties()));

    public static final DeferredHolder<Block, ExtenderBlock> EXTENDER_BLOCK = BLOCKS.register("extender_block",
            () -> new ExtenderBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_PURPLE).strength(3.0F)
                    .requiresCorrectToolForDrops()));
    public static final DeferredHolder<Item, net.minecraft.world.item.BlockItem> EXTENDER_ITEM = ITEMS.register("extender_block",
            () -> new net.minecraft.world.item.BlockItem(EXTENDER_BLOCK.get(), new Item.Properties()));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.simple_infinite_storage"))
                    .icon(() -> new ItemStack(STORAGE_ITEM.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(STORAGE_ITEM.get());
                        output.accept(IO_ITEM.get());
                        output.accept(EXTENDER_ITEM.get());
                    })
                    .build());

    private ModBlocks() {
    }
}
