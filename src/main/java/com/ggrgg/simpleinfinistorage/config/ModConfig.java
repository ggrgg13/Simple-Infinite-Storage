package com.ggrgg.simpleinfinistorage.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server-relevant, small configuration values. Defaults follow the accepted decisions. */
public final class ModConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue COPYING_ENABLED;
    public static final ModConfigSpec.BooleanValue STRICT_DURABILITY;
    public static final ModConfigSpec.LongValue MAX_INPUT_SPEED;
    public static final ModConfigSpec.LongValue MAX_OUTPUT_SPEED;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.push("storage");
        COPYING_ENABLED = builder
                .comment("Allow creative pick-block and survival crafting to copy a bound storage block.")
                .define("copyingEnabled", true);
        STRICT_DURABILITY = builder
                .comment("Commit synchronously before acknowledging every operation. Slower, zero acknowledged loss.")
                .define("strictDurability", false);
        builder.pop();
        builder.push("automation");
        MAX_INPUT_SPEED = builder
                .comment("Config ceiling for input items per tick. -1 means unlimited; output is still tick-budgeted.")
                .defineInRange("maxInputSpeed", -1L, -1L, Long.MAX_VALUE);
        MAX_OUTPUT_SPEED = builder
                .comment("Config ceiling for output items per tick. -1 means unlimited; output is still tick-budgeted.")
                .defineInRange("maxOutputSpeed", -1L, -1L, Long.MAX_VALUE);
        builder.pop();
        SPEC = builder.build();
    }

    private ModConfig() {
    }
}
