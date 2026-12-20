package com.ggrgg.simpleinfinistorage.runtime.terminal;

import net.minecraft.world.inventory.ClickType;

/**
 * AE2-aligned mapping from a vanilla slot click to a storage action. Kept free of server state
 * so the complete matrix, including unsupported keys, is unit-testable without a running game.
 */
public enum StorageClickAction {
    PICKUP_STACK,
    PICKUP_HALF,
    DEPOSIT_ALL,
    DEPOSIT_ONE,
    MOVE_STACK_TO_PLAYER,
    PICKUP_ONE,
    ADD_GHOST,
    NONE;

    public static StorageClickAction resolve(ClickType type, int button, boolean carriedEmpty) {
        if (type == ClickType.CLONE) {
            // Our ghost crafting shortcut; vanilla only emits this for pick-item, and the screen
            // also emits it for middle-click in survival.
            return ADD_GHOST;
        }
        if (type == ClickType.PICKUP) {
            if (button == 0) {
                return carriedEmpty ? PICKUP_STACK : DEPOSIT_ALL;
            }
            if (button == 1) {
                return carriedEmpty ? PICKUP_HALF : DEPOSIT_ONE;
            }
        } else if (type == ClickType.QUICK_MOVE) {
            if (button == 0) {
                return MOVE_STACK_TO_PLAYER;
            }
            if (button == 1) {
                return PICKUP_ONE;
            }
        }
        // SWAP (number keys), THROW (Q), PICKUP_ALL (double-click), QUICK_CRAFT drags and
        // unknown buttons are not storage actions; AE2 ignores them on network slots too.
        return NONE;
    }
}
