package com.ggrgg.simpleinfinistorage.storage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Versioned settings document of one I/O port, stored in its io_ports database row. Version 4
 * stores independent six-face endpoints, the whole-port redstone response mode, output speed
 * and the output frequency (ticks between output passes). Input has no speed setting: every
 * enabled input face is a passive insert-only endpoint.
 */
public final class IoPortSettings {
    public static final int FORMAT_VERSION = 4;
    public static final long DEFAULT_OUTPUT_FREQUENCY_TICKS = 1L;
    public static final List<String> FACES = List.of("up", "down", "north", "east", "south", "west");
    private static final Logger LOGGER = LoggerFactory.getLogger("SimpleInfiniteStorage/IO");
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    /** Per-face endpoint state. New ports accept passive input on every face and emit nothing. */
    public static final class FaceSettings {
        public boolean enabled = true;
        public boolean inputEnabled = true;
        public boolean outputEnabled = false;
        public OutputClassification filter = new OutputClassification();

        public FaceSettings copy() {
            FaceSettings copy = new FaceSettings();
            copy.enabled = enabled;
            copy.inputEnabled = inputEnabled;
            copy.outputEnabled = outputEnabled;
            copy.filter = filter.copy();
            return copy;
        }

        public JsonObject toJson() {
            JsonObject object = new JsonObject();
            object.addProperty("enabled", enabled);
            object.addProperty("inputEnabled", inputEnabled);
            object.addProperty("outputEnabled", outputEnabled);
            object.add("filter", filter.toJson());
            return object;
        }

        public static FaceSettings fromJson(JsonObject object) {
            FaceSettings face = new FaceSettings();
            face.enabled = bool(object, "enabled", true);
            face.inputEnabled = bool(object, "inputEnabled", true);
            face.outputEnabled = bool(object, "outputEnabled", false);
            if (object.has("filter") && !object.get("filter").isJsonNull()) {
                face.filter = OutputClassification.fromJson(object.get("filter"));
            }
            return face;
        }
    }

    public long outputSpeed = -1L;
    /** Ticks between whole-port output passes. 1 reproduces the original every-tick loop. */
    public long outputFrequencyTicks = DEFAULT_OUTPUT_FREQUENCY_TICKS;
    public RedstoneMode redstoneMode = RedstoneMode.IGNORE;
    private final Map<String, FaceSettings> faces = new LinkedHashMap<>();

    public IoPortSettings() {
        for (String face : FACES) {
            faces.put(face, new FaceSettings());
        }
    }

    public FaceSettings face(String name) {
        FaceSettings settings = faces.get(name);
        if (settings == null) {
            throw new IllegalArgumentException("unknown face " + name);
        }
        return settings;
    }

    public void allFacesEnabled(boolean enabled) {
        for (String face : FACES) {
            face(face).enabled = enabled;
        }
    }

    public IoPortSettings copy() {
        IoPortSettings copy = new IoPortSettings();
        copy.outputSpeed = outputSpeed;
        copy.outputFrequencyTicks = outputFrequencyTicks;
        copy.redstoneMode = redstoneMode;
        copy.faces.clear();
        for (Map.Entry<String, FaceSettings> entry : faces.entrySet()) {
            copy.faces.put(entry.getKey(), entry.getValue().copy());
        }
        return copy;
    }

    public String toJson() {
        JsonObject object = new JsonObject();
        object.addProperty("version", FORMAT_VERSION);
        object.addProperty("outputSpeed", outputSpeed);
        object.addProperty("outputFrequencyTicks", outputFrequencyTicks);
        object.addProperty("redstoneMode", redstoneMode.id());
        JsonObject result = new JsonObject();
        for (Map.Entry<String, FaceSettings> entry : faces.entrySet()) {
            result.add(entry.getKey(), entry.getValue().toJson());
        }
        object.add("faces", result);
        return GSON.toJson(object);
    }

    public static IoPortSettings fromJson(String json) {
        if (json == null || json.isBlank() || json.length() > SelectorNode.MAX_JSON_CHARS * 2) {
            throw new IllegalArgumentException("port settings missing or too large");
        }
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        int version = object.has("version") ? object.get("version").getAsInt() : 0;
        if (version == 1) {
            return migrateV1(object);
        }
        if (version < 2 || version > FORMAT_VERSION) {
            throw new IllegalArgumentException("unsupported io port settings version " + version);
        }
        IoPortSettings settings = new IoPortSettings();
        settings.outputSpeed = longValue(object, "outputSpeed", -1L);
        if (settings.outputSpeed < -1L) {
            throw new IllegalArgumentException("output speed must be -1 or non-negative");
        }
        if (version >= 4) {
            if (!object.has("outputFrequencyTicks") || object.get("outputFrequencyTicks").isJsonNull()) {
                throw new IllegalArgumentException("outputFrequencyTicks is required in version " + version);
            }
            try {
                settings.outputFrequencyTicks = object.get("outputFrequencyTicks").getAsLong();
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("invalid outputFrequencyTicks: " + e.getMessage(), e);
            }
            if (settings.outputFrequencyTicks < 1L) {
                throw new IllegalArgumentException("output frequency must be at least 1 tick");
            }
        }
        if (object.has("faces")) {
            JsonObject facesObject = object.getAsJsonObject("faces");
            for (String name : FACES) {
                if (facesObject.has(name)) {
                    settings.faces.put(name, FaceSettings.fromJson(facesObject.getAsJsonObject(name)));
                }
            }
            for (String key : facesObject.keySet()) {
                if (!FACES.contains(key)) {
                    throw new IllegalArgumentException("unknown face " + key);
                }
            }
        }
        // Version 2 predates the whole-port redstone response; old ports keep the old behaviour
        // by migrating to IGNORE. Version 3 must carry an explicit valid mode.
        if (version >= 3) {
            if (!object.has("redstoneMode") || object.get("redstoneMode").isJsonNull()) {
                throw new IllegalArgumentException("redstoneMode is required in version " + version);
            }
            try {
                settings.redstoneMode = RedstoneMode.fromId(object.get("redstoneMode").getAsString());
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("invalid redstoneMode: " + e.getMessage(), e);
            }
        }
        return settings;
    }

    /**
     * Old ports had one input flag, one target face and a selector AST. Preserve the ordinary
     * ALL/ITEM/TAG/TYPE selectors as equivalent classification terms; unsupported legacy ASTs
     * become an empty positive selection (safe: output stops) and are logged.
     */
    private static IoPortSettings migrateV1(JsonObject object) {
        IoPortSettings settings = new IoPortSettings();
        settings.outputSpeed = longValue(object, "outputSpeed", -1L);
        if (settings.outputSpeed < -1L) {
            settings.outputSpeed = -1L;
        }
        boolean input = bool(object, "inputEnabled", true);
        boolean output = bool(object, "outputEnabled", false);
        String targetFace = object.has("targetFace") ? object.get("targetFace").getAsString() : "north";
        if (!FACES.contains(targetFace)) {
            targetFace = "north";
        }
        for (String name : FACES) {
            FaceSettings face = settings.face(name);
            face.enabled = true;
            face.inputEnabled = input;
            face.outputEnabled = output && name.equals(targetFace);
        }
        if (output && object.has("selector") && !object.get("selector").isJsonNull()) {
            try {
                SelectorNode selector = SelectorNode.fromJson(GSON.toJson(object.get("selector")));
                OutputClassification filter = settings.face(targetFace).filter;
                switch (selector.kind()) {
                    case ALL -> filter.setSearch("*");
                    case ITEM -> filter.setSearch("*" + selector.selectorId());
                    case TAG -> filter.setSearch("#" + selector.selectorId());
                    case TYPE -> filter.legacyKeyId = selector.exactKeyId();
                    default -> LOGGER.warn("legacy I/O selector {} has no direct visual classification; "
                            + "output stays empty until reconfigured", selector.kind());
                }
            } catch (RuntimeException e) {
                LOGGER.warn("legacy I/O selector could not be migrated; output stays empty: {}", e.toString());
            }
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
