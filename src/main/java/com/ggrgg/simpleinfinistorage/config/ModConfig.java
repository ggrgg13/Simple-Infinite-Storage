package com.ggrgg.simpleinfinistorage.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server-relevant, small configuration values. Defaults follow the accepted decisions. */
public final class ModConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue COPYING_ENABLED;
    public static final ModConfigSpec.BooleanValue STRICT_DURABILITY;
    public static final ModConfigSpec.LongValue MAX_OUTPUT_SPEED;
    public static final ModConfigSpec.IntValue MAX_SEARCHABLE_TYPES;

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
        MAX_OUTPUT_SPEED = builder
                .comment("Config ceiling for output items per tick. -1 means unlimited; output is still tick-budgeted.")
                .defineInRange("maxOutputSpeed", -1L, -1L, Long.MAX_VALUE);
        MAX_SEARCHABLE_TYPES = builder
                .comment("Maximum distinct stored types in one record for search-based I/O output. Above it only "
                        + "direct exact whitelist extraction continues; input, terminals, crafting and JEI remain "
                        + "available. -1 disables the limit. Total item amounts do not count toward this limit.")
                .defineInRange("maxSearchableTypes", 10_000, -1, Integer.MAX_VALUE);
        builder.pop();
        SPEC = builder.build();
    }

    private ModConfig() {
    }
}
