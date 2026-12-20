package com.ggrgg.simpleinfinistorage.storage;

import java.util.Locale;

/**
 * Whole-port response to a present redstone signal. ON/OFF are complementary global overrides:
 * they replace every face's enabled master for as long as the mode is selected, while each
 * face's input/output channel switches and classification remain in effect. IGNORE leaves the
 * per-face masters untouched. New and migrated ports always start with IGNORE.
 */
public enum RedstoneMode {
    ON("on"),
    OFF("off"),
    IGNORE("ignore");

    private final String id;

    RedstoneMode(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    /** UI cycle: On -> Off -> No effect -> On. */
    public RedstoneMode next() {
        return switch (this) {
            case ON -> OFF;
            case OFF -> IGNORE;
            case IGNORE -> ON;
        };
    }

    /**
     * Effective enabled master of one face. A powered ON mode enables every face and a powered
     * OFF mode disables every face regardless of the per-face setting; without power the two
     * overrides invert. IGNORE always returns the configured face switch.
     */
    public boolean effectiveFaceEnabled(boolean configuredFaceEnabled, boolean powered) {
        return switch (this) {
            case ON -> powered;
            case OFF -> !powered;
            case IGNORE -> configuredFaceEnabled;
        };
    }

    public static RedstoneMode fromId(String value) {
        if (value == null) {
            throw new IllegalArgumentException("redstone mode is required");
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        for (RedstoneMode mode : values()) {
            if (mode.id.equals(normalized)) {
                return mode;
            }
        }
        throw new IllegalArgumentException("unknown redstone mode " + value);
    }
}
