package com.ggrgg.simpleinfinistorage.runtime;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;

import com.ggrgg.simpleinfinistorage.item.BoundStacks;
import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.RecordSummary;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Explicit administrator tooling. Listing is paginated and summary-only, give never creates a
 * record, and deletion is the only bulk removal path and always requires a deliberate command.
 */
public final class ModCommands {
    private static final int LIST_PAGE_SIZE = 8;

    private ModCommands() {
    }

    public static void register(com.mojang.brigadier.CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("simpleinfinistorage")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("list")
                        .executes(context -> list(context, 1))
                        .then(Commands.argument("page", IntegerArgumentType.integer(1, 1_000_000))
                                .executes(context -> list(context, IntegerArgumentType.getInteger(context, "page")))))
                .then(Commands.literal("inspect")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(context -> inspect(context, StringArgumentType.getString(context, "id"), null))
                                .then(Commands.argument("item", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                        .executes(context -> inspect(context,
                                                StringArgumentType.getString(context, "id"),
                                                net.minecraft.commands.arguments.ResourceLocationArgument
                                                        .getId(context, "item").toString())))))
                .then(Commands.literal("give")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(context -> give(context,
                                                EntityArgument.getPlayer(context, "player"),
                                                StringArgumentType.getString(context, "id"))))))
                .then(Commands.literal("delete")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(context -> delete(context, StringArgumentType.getString(context, "id"), false, false))
                                .then(Commands.literal("force")
                                        .executes(context -> delete(context, StringArgumentType.getString(context, "id"), true, false))
                                        .then(Commands.literal("confirm")
                                                .executes(context -> delete(context, StringArgumentType.getString(context, "id"), true, true))))
                                .then(Commands.literal("confirm")
                                        .executes(context -> delete(context, StringArgumentType.getString(context, "id"), false, true))
                                        .then(Commands.literal("force")
                                                .executes(context -> delete(context, StringArgumentType.getString(context, "id"), true, true))))));
        dispatcher.register(root);
        dispatcher.register(Commands.literal("sis").requires(source -> source.hasPermission(2)).redirect(
                dispatcher.getRoot().getChild("simpleinfinistorage")));
    }

    private static RecordId parseId(CommandContext<CommandSourceStack> context, String raw)
            throws CommandSyntaxException {
        try {
            return RecordId.parse(raw);
        } catch (IllegalArgumentException e) {
            throw new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(
                    Component.translatable("command.simple_infinite_storage.invalid_id")).create();
        }
    }

    private static StorageService service(CommandContext<CommandSourceStack> context, CommandSourceStack source) {
        StorageService service = StorageService.current();
        if (service == null || !service.available()) {
            source.sendFailure(Component.translatable("command.simple_infinite_storage.unavailable"));
            return null;
        }
        return service;
    }

    private static int list(CommandContext<CommandSourceStack> context, int page) {
        CommandSourceStack source = context.getSource();
        StorageService service = service(context, source);
        if (service == null) {
            return 0;
        }
        StorageEngine engine = service.engine();
        int offset = (page - 1) * LIST_PAGE_SIZE;
        CompletableFuture<Integer> total = engine.totalRecords();
        CompletableFuture<List<RecordSummary>> records = engine.listRecords(offset, LIST_PAGE_SIZE);
        CompletableFuture.allOf(total, records).whenComplete((ignored, error) -> source.getServer().execute(() -> {
            if (error != null) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.read_failed", rootCause(error)));
                return;
            }
            try {
                int count = total.join();
                int pages = Math.max(1, (count + LIST_PAGE_SIZE - 1) / LIST_PAGE_SIZE);
                source.sendSuccess(() -> Component.translatable("command.simple_infinite_storage.list.header",
                        Integer.toString(page), Integer.toString(pages), Integer.toString(count)), false);
                for (RecordSummary summary : records.join()) {
                    source.sendSuccess(() -> Component.translatable("command.simple_infinite_storage.list.entry",
                            summary.id().toString(), Integer.toString(summary.typeCount()),
                            Long.toString(summary.logicalBytes()), Integer.toString(summary.bindingCount())), false);
                }
                if (records.join().isEmpty()) {
                    source.sendSuccess(() -> Component.translatable("command.simple_infinite_storage.list.empty"), false);
                }
            } catch (RuntimeException e) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.read_failed", rootCause(e)));
            }
        }));
        return 1;
    }

    private static String rootCause(Throwable error) {
        Throwable cursor = error;
        while (cursor.getCause() != null && cursor.getCause() != cursor) {
            cursor = cursor.getCause();
        }
        return cursor.toString();
    }

    private static int inspect(CommandContext<CommandSourceStack> context, String rawId, String itemArg) {
        CommandSourceStack source = context.getSource();
        StorageService service = service(context, source);
        if (service == null) {
            return 0;
        }
        RecordId id;
        try {
            id = parseId(context, rawId);
        } catch (CommandSyntaxException e) {
            source.sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
        StorageEngine engine = service.engine();
        service.flushIfPending();
        CompletableFuture<Optional<RecordSummary>> summaryFuture = engine.describeRecord(id);
        CompletableFuture<OptionalLong> amountFuture = null;
        if (itemArg != null) {
            ResourceLocation itemKey = ResourceLocation.tryParse(itemArg);
            Item item = itemKey == null ? null : BuiltInRegistries.ITEM.get(itemKey);
            if (item == null || item == net.minecraft.world.item.Items.AIR) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.unknown_item", itemArg));
                return 0;
            }
            CanonicalKey key;
            try {
                key = ItemKeyCodec.encode(new ItemStack(item), source.getServer().registryAccess());
            } catch (RuntimeException e) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.unknown_item", itemArg));
                return 0;
            }
            amountFuture = engine.lookupAmount(id, key);
        }
        CompletableFuture<?> all = amountFuture == null ? summaryFuture
                : CompletableFuture.allOf(summaryFuture, amountFuture);
        final CompletableFuture<OptionalLong> amounts = amountFuture;
        all.whenComplete((ignored, error) -> source.getServer().execute(() -> {
            if (error != null) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.read_failed", rootCause(error)));
                return;
            }
            Optional<RecordSummary> summary = summaryFuture.join();
            if (summary.isEmpty()) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.unknown_record", rawId));
                return;
            }
            RecordSummary value = summary.get();
            source.sendSuccess(() -> Component.translatable("command.simple_infinite_storage.inspect.summary",
                    value.id().toString(), Integer.toString(value.typeCount()), Long.toString(value.logicalBytes()),
                    Integer.toString(Math.max(value.bindingCount(), service.activeBindingCount(id)))), false);
            if (amounts != null) {
                OptionalLong amount = amounts.join();
                if (amount.isPresent()) {
                    source.sendSuccess(() -> Component.translatable("command.simple_infinite_storage.inspect.amount",
                            itemArg, Long.toString(amount.getAsLong())), false);
                } else {
                    source.sendSuccess(() -> Component.translatable("command.simple_infinite_storage.inspect.absent", itemArg),
                            false);
                }
            }
        }));
        return 1;
    }

    private static int give(CommandContext<CommandSourceStack> context, ServerPlayer target, String rawId) {
        CommandSourceStack source = context.getSource();
        StorageService service = service(context, source);
        if (service == null) {
            return 0;
        }
        RecordId id;
        try {
            id = parseId(context, rawId);
        } catch (CommandSyntaxException e) {
            source.sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
        StorageEngine engine = service.engine();
        service.flushIfPending();
        engine.describeRecord(id).whenComplete((summary, error) -> source.getServer().execute(() -> {
            if (error != null) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.read_failed", rootCause(error)));
                return;
            }
            if (summary.isEmpty()) {
                // This command deliberately has no creation path.
                source.sendFailure(Component.translatable("command.simple_infinite_storage.unknown_record", rawId));
                return;
            }
            ItemStack stack = BoundStacks.storage(id);
            if (!target.getInventory().add(stack)) {
                target.drop(stack, false);
            }
            target.getInventory().setChanged();
            source.sendSuccess(() -> Component.translatable("command.simple_infinite_storage.give.done",
                    target.getGameProfile().getName(), id.toString()), false);
        }));
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> context, String rawId, boolean force, boolean confirm) {
        CommandSourceStack source = context.getSource();
        StorageService service = service(context, source);
        if (service == null) {
            return 0;
        }
        RecordId id;
        try {
            id = parseId(context, rawId);
        } catch (CommandSyntaxException e) {
            source.sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
        StorageEngine engine = service.engine();
        // Make the summary reflect every accepted operation, then perform the decision and the
        // deletion in one server-thread continuation so no other operation interleaves.
        service.flushIfPending();
        engine.describeRecord(id).whenComplete((summary, error) -> source.getServer().execute(() -> {
            if (error != null) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.read_failed", rootCause(error)));
                return;
            }
            if (summary.isEmpty()) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.unknown_record", rawId));
                return;
            }
            RecordSummary value = summary.get();
            int bindings = Math.max(value.bindingCount(), service.activeBindingCount(id));
            boolean nonEmpty = value.typeCount() > 0;
            if (nonEmpty && !confirm) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.delete.need_confirm",
                        value.id().toString(), Integer.toString(value.typeCount())));
                return;
            }
            if (bindings > 0 && !force) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.delete.bound",
                        Integer.toString(bindings)));
                return;
            }
            if (bindings > 0) {
                source.sendSuccess(() -> Component.translatable("command.simple_infinite_storage.delete.force_warning",
                        Integer.toString(bindings)), false);
            }
            boolean accepted = engine.deleteKnownRecord(id);
            if (!accepted) {
                source.sendFailure(Component.translatable("command.simple_infinite_storage.delete.refused_busy"));
                return;
            }
            source.sendSuccess(() -> Component.translatable("command.simple_infinite_storage.delete.done",
                    id.toString()), false);
        }));
        return 1;
    }
}
