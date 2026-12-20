package com.ggrgg.simpleinfinistorage.registry;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.io.IoMenu;
import com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalMenu;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModMenus {
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, SimpleInfiniteStorage.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<TerminalMenu>> TERMINAL = MENUS.register("terminal",
            () -> IMenuTypeExtension.create(TerminalMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<IoMenu>> IO_PORT = MENUS.register("io_port",
            () -> IMenuTypeExtension.create(IoMenu::new));

    private ModMenus() {
    }
}
