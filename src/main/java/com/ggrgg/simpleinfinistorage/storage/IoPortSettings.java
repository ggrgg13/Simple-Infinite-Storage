package com.ggrgg.simpleinfinistorage.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Versioned settings document of one I/O port. It lives in the io_ports database row, never in
 * chunk NBT. Unlimited speed is -1; effective speed is still capped by config and tick budget.
 */
public final class IoPortSettings {
    public static final int FORMAT_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    public boolean inputEnabled = true;
    public boolean outputEnabled = false;
    public long inputSpeed = -1L;
    public long outputSpeed = -1L;
    public String targetFace = "north";
    public SelectorNode selector;

    public IoPortSettings copy() {
        IoPortSettings copy = new IoPortSettings();
        copy.inputEnabled = inputEnabled;
        copy.outputEnabled = outputEnabled;
        copy.inputSpeed = inputSpeed;
        copy.outputSpeed = outputSpeed;
        copy.targetFace = targetFace;
        copy.selector = selector;
        return copy;
    }

    public String toJson() {
        JsonObject object = new JsonObject();
        object.addProperty("version", FORMAT_VERSION);
        object.addProperty("inputEnabled", inputEnabled);
        object.addProperty("outputEnabled", outputEnabled);
        object.addProperty("inputSpeed", inputSpeed);
        object.addProperty("outputSpeed", outputSpeed);
        object.addProperty("targetFace", targetFace);
        if (selector != null) {
            object.add("selector", JsonParser.parseString(selector.toJson()));
        }
        return GSON.toJson(object);
    }

    public static IoPortSettings fromJson(String json) {
        if (json == null || json.length() > SelectorNode.MAX_JSON_CHARS * 2) {
            throw new IllegalArgumentException("port settings missing or too large");
        }
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        int version = object.has("version") ? object.get("version").getAsInt() : 0;
        if (version != FORMAT_VERSION) {
            throw new IllegalArgumentException("unsupported io port settings version " + version);
        }
        IoPortSettings settings = new IoPortSettings();
        settings.inputEnabled = bool(object, "inputEnabled", true);
        settings.outputEnabled = bool(object, "outputEnabled", false);
        settings.inputSpeed = longValue(object, "inputSpeed", -1L);
        settings.outputSpeed = longValue(object, "outputSpeed", -1L);
        settings.targetFace = object.has("targetFace") ? object.get("targetFace").getAsString() : "north";
        if (!java.util.Set.of("down", "up", "north", "south", "west", "east").contains(settings.targetFace)) {
            throw new IllegalArgumentException("unknown target face " + settings.targetFace);
        }
        if (object.has("selector") && !object.get("selector").isJsonNull()) {
            settings.selector = SelectorNode.fromJson(GSON.toJson(object.get("selector")));
        }
        return settings;
    }

    private static boolean bool(JsonObject object, String field, boolean fallback) {
        return object.has(field) ? object.get(field).getAsBoolean() : fallback;
    }

    private static long longValue(JsonObject object, String field, long fallback) {
        return object.has(field) ? object.get(field).getAsLong() : fallback;
    }
}
