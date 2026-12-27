package com.ggrgg.simpleinfinistorage.io;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ggrgg.simpleinfinistorage.io.IoService.InsertionOutcome;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Adversarial target-handler checks for the I/O output transfer. The target is deliberately
 * outside normal IItemHandler behaviour: it mutates and then throws, or returns a malformed
 * remainder. In every case the accepted count plus the returned remainder must equal the offer.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class IoTransferTest {
    @Test
    void exceptionAfterPartialForeignInsertReconcilesWithoutLossOrDuplication(MinecraftServer server) {
        ItemStack unit = new ItemStack(Items.IRON_INGOT);
        ThrowingTarget target = new ThrowingTarget(64, 20, false);
        long baseline = IoService.IoRuntime.countTargetIdentity(target, unit);
        InsertionOutcome outcome = IoService.IoRuntime.insertReally(target, unit, 50, baseline);
        assertEquals(20, outcome.accepted(), "the partially accepted target amount is recognized");
        assertEquals(30, outcome.remainder(), "only the truly undelivered part is refunded");
        assertEquals(50, outcome.accepted() + outcome.remainder());
        assertEquals(20, target.getStackInSlot(0).getCount());
    }

    @Test
    void malformedRemainderFallsBackToActualTargetCount(MinecraftServer server) {
        ItemStack unit = new ItemStack(Items.IRON_INGOT);
        ThrowingTarget target = new ThrowingTarget(10, 10, true);
        long baseline = IoService.IoRuntime.countTargetIdentity(target, unit);
        InsertionOutcome outcome = IoService.IoRuntime.insertReally(target, unit, 50, baseline);
        assertEquals(10, outcome.accepted(), "the malformed wrong-item remainder is not trusted");
        assertEquals(40, outcome.remainder());
        assertEquals(10, target.getStackInSlot(0).getCount());
    }

    @Test
    void normalPartialInsertReturnsExactRemainder(MinecraftServer server) {
        ItemStack unit = new ItemStack(Items.IRON_INGOT);
        ThrowingTarget target = new ThrowingTarget(10, Integer.MAX_VALUE, false);
        long baseline = IoService.IoRuntime.countTargetIdentity(target, unit);
        InsertionOutcome outcome = IoService.IoRuntime.insertReally(target, unit, 50, baseline);
        assertEquals(10, outcome.accepted());
        assertEquals(40, outcome.remainder());
        assertEquals(10, target.getStackInSlot(0).getCount());
    }

    private static final class ThrowingTarget implements IItemHandler {
        private final int capacity;
        private final int throwAfter;
        private final boolean malformedRemainder;
        private int storedCount;

        private ThrowingTarget(int capacity, int throwAfter, boolean malformedRemainder) {
            this.capacity = capacity;
            this.throwAfter = throwAfter;
            this.malformedRemainder = malformedRemainder;
        }

        @Override
        public int getSlots() {
            return 1;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return storedCount <= 0 ? ItemStack.EMPTY : new ItemStack(Items.IRON_INGOT, storedCount);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            int accepted = Math.min(Math.max(0, capacity - storedCount),
                    Math.min(stack.getCount(), stack.getMaxStackSize()));
            if (accepted <= 0 || !stack.is(Items.IRON_INGOT)) {
                return stack;
            }
            if (simulate) {
                return stack.copyWithCount(stack.getCount() - accepted);
            }
            if (malformedRemainder) {
                storedCount += accepted;
                return new ItemStack(Items.GOLD_INGOT, stack.getCount() - accepted);
            }
            if (throwAfter == Integer.MAX_VALUE) {
                storedCount += accepted;
                return stack.copyWithCount(stack.getCount() - accepted);
            }
            int applied = Math.min(accepted, throwAfter);
            storedCount += applied;
            throw new IllegalStateException("target failed after accepting " + applied);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            return capacity;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return true;
        }
    }
}
