package com.ggrgg.simpleinfinistorage.storage;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Version-1 built-in output selector AST. Kinds: all, item id, live item tag, exact stored type
 * (durable key id), amount threshold and list; arbitrary nesting of and/or/not over those leaves.
 * Deep component predicates and Create conditions are deliberately outside this model.
 */
public final class SelectorNode {
    public enum Kind {
        ALL, ITEM, TAG, TYPE, AMOUNT, LIST, AND, OR, NOT
    }

    public enum PatternKind {
        ITEM, TAG, TYPE
    }

    public record Pattern(PatternKind kind, String id, long keyId) {
    }

    public static final int MAX_DEPTH = 24;
    public static final int MAX_NODES = 512;
    public static final int MAX_PATTERNS = 2048;
    public static final int MAX_JSON_CHARS = 262_144;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final Kind kind;
    private final String id;
    private final long keyId;
    private final String op;
    private final long value;
    private final List<SelectorNode> children;
    private final List<Pattern> include;
    private final List<Pattern> exclude;
    private final Long minAmount;
    private final Long maxAmount;

    private SelectorNode(Kind kind, String id, long keyId, String op, long value, List<SelectorNode> children,
                         List<Pattern> include, List<Pattern> exclude, Long minAmount, Long maxAmount) {
        this.kind = kind;
        this.id = id;
        this.keyId = keyId;
        this.op = op;
        this.value = value;
        this.children = List.copyOf(children);
        this.include = List.copyOf(include);
        this.exclude = List.copyOf(exclude);
        this.minAmount = minAmount;
        this.maxAmount = maxAmount;
    }

    public static SelectorNode all() {
        return new SelectorNode(Kind.ALL, null, 0L, null, 0L, List.of(), List.of(), List.of(), null, null);
    }

    public static SelectorNode item(String itemId) {
        requireId(itemId, "item");
        return new SelectorNode(Kind.ITEM, itemId, 0L, null, 0L, List.of(), List.of(), List.of(), null, null);
    }

    public static SelectorNode tag(String tagId) {
        requireId(tagId, "tag");
        return new SelectorNode(Kind.TAG, tagId, 0L, null, 0L, List.of(), List.of(), List.of(), null, null);
    }

    public static SelectorNode type(long keyId) {
        if (keyId <= 0L) {
            throw new IllegalArgumentException("exact stored type requires a positive key id");
        }
        return new SelectorNode(Kind.TYPE, null, keyId, null, 0L, List.of(), List.of(), List.of(), null, null);
    }

    public static SelectorNode amount(String op, long value) {
        if (!List.of("gte", "gt", "lte", "lt", "eq").contains(op)) {
            throw new IllegalArgumentException("unknown amount operator " + op);
        }
        if (value < 0L) {
            throw new IllegalArgumentException("amount threshold cannot be negative");
        }
        return new SelectorNode(Kind.AMOUNT, null, 0L, op, value, List.of(), List.of(), List.of(), null, null);
    }

    public static SelectorNode list(List<Pattern> include, List<Pattern> exclude, Long minAmount, Long maxAmount) {
        if (include.size() + exclude.size() > MAX_PATTERNS) {
            throw new IllegalArgumentException("selector list exceeds " + MAX_PATTERNS + " patterns");
        }
        if (minAmount != null && minAmount < 0L || maxAmount != null && maxAmount < 0L) {
            throw new IllegalArgumentException("amount bounds cannot be negative");
        }
        for (Pattern pattern : include) {
            validatePattern(pattern);
        }
        for (Pattern pattern : exclude) {
            validatePattern(pattern);
        }
        return new SelectorNode(Kind.LIST, null, 0L, null, 0L, List.of(), include, exclude, minAmount, maxAmount);
    }

    public static SelectorNode and(List<SelectorNode> children) {
        return composite(Kind.AND, children);
    }

    public static SelectorNode or(List<SelectorNode> children) {
        return composite(Kind.OR, children);
    }

    public static SelectorNode not(SelectorNode child) {
        return new SelectorNode(Kind.NOT, null, 0L, null, 0L, List.of(child), List.of(), List.of(), null, null);
    }

    private static SelectorNode composite(Kind kind, List<SelectorNode> children) {
        if (children.isEmpty()) {
            throw new IllegalArgumentException(kind + " requires at least one child");
        }
        return new SelectorNode(kind, null, 0L, null, 0L, children, List.of(), List.of(), null, null);
    }

    private static void validatePattern(Pattern pattern) {
        if (pattern == null) {
            throw new IllegalArgumentException("null selector pattern");
        }
        switch (pattern.kind()) {
            case ITEM, TAG -> requireId(pattern.id(), pattern.kind().name().toLowerCase());
            case TYPE -> {
                if (pattern.keyId() <= 0L) {
                    throw new IllegalArgumentException("type pattern requires positive keyId");
                }
            }
        }
    }

    private static void requireId(String value, String what) {
        if (value == null || value.isBlank() || value.length() > 256) {
            throw new IllegalArgumentException(what + " selector requires an item or tag id");
        }
    }

    public Kind kind() {
        return kind;
    }

    public long exactKeyId() {
        return kind == Kind.TYPE ? keyId : -1L;
    }

    /** Item or tag id for the simple ITEM/TAG kinds, otherwise null. Used by v1 migration. */
    public String selectorId() {
        return kind == Kind.ITEM || kind == Kind.TAG ? id : null;
    }

    public boolean matches(Directory.Entry entry, String itemId, SelectorContext context) {
        return switch (kind) {
            case ALL -> true;
            case ITEM -> id.equals(itemId);
            case TAG -> context.matchesTag(itemId, id);
            case TYPE -> entry.keyId == keyId;
            case AMOUNT -> compare(entry.amount, op, value);
            case LIST -> {
                boolean included = include.isEmpty() || matchesAny(entry, itemId, context, include);
                if (!included || matchesAny(entry, itemId, context, exclude)) {
                    yield false;
                }
                if (minAmount != null && entry.amount < minAmount) {
                    yield false;
                }
                yield maxAmount == null || entry.amount <= maxAmount;
            }
            case AND -> {
                for (SelectorNode child : children) {
                    if (!child.matches(entry, itemId, context)) {
                        yield false;
                    }
                }
                yield true;
            }
            case OR -> {
                for (SelectorNode child : children) {
                    if (child.matches(entry, itemId, context)) {
                        yield true;
                    }
                }
                yield false;
            }
            case NOT -> !children.get(0).matches(entry, itemId, context);
        };
    }

    private static boolean matchesAny(Directory.Entry entry, String itemId, SelectorContext context,
                                      List<Pattern> patterns) {
        for (Pattern pattern : patterns) {
            boolean matched = switch (pattern.kind()) {
                case ITEM -> pattern.id().equals(itemId);
                case TAG -> context.matchesTag(itemId, pattern.id());
                case TYPE -> entry.keyId == pattern.keyId();
            };
            if (matched) {
                return true;
            }
        }
        return false;
    }

    private static boolean compare(long amount, String op, long threshold) {
        return switch (op) {
            case "gte" -> amount >= threshold;
            case "gt" -> amount > threshold;
            case "lte" -> amount <= threshold;
            case "lt" -> amount < threshold;
            case "eq" -> amount == threshold;
            default -> false;
        };
    }

    // ------------------------------------------------------------------
    // Versioned JSON representation stored in io_ports rows
    // ------------------------------------------------------------------

    public String toJson() {
        return GSON.toJson(toJsonObject());
    }

    private JsonObject toJsonObject() {
        JsonObject object = new JsonObject();
        object.addProperty("kind", kind.name().toLowerCase());
        switch (kind) {
            case ITEM, TAG -> object.addProperty("id", id);
            case TYPE -> object.addProperty("keyId", keyId);
            case AMOUNT -> {
                object.addProperty("op", op);
                object.addProperty("value", value);
            }
            case LIST -> {
                JsonArray inc = new JsonArray();
                for (Pattern pattern : include) {
                    inc.add(patternToJson(pattern));
                }
                JsonArray exc = new JsonArray();
                for (Pattern pattern : exclude) {
                    exc.add(patternToJson(pattern));
                }
                object.add("include", inc);
                object.add("exclude", exc);
                if (minAmount != null) {
                    object.addProperty("minAmount", minAmount);
                }
                if (maxAmount != null) {
                    object.addProperty("maxAmount", maxAmount);
                }
            }
            case AND, OR -> {
                JsonArray array = new JsonArray();
                for (SelectorNode child : children) {
                    array.add(child.toJsonObject());
                }
                object.add("children", array);
            }
            case NOT -> object.add("child", children.get(0).toJsonObject());
            case ALL -> {
            }
        }
        return object;
    }

    private static JsonObject patternToJson(Pattern pattern) {
        JsonObject object = new JsonObject();
        object.addProperty("kind", pattern.kind().name().toLowerCase());
        if (pattern.kind() == PatternKind.TYPE) {
            object.addProperty("keyId", pattern.keyId());
        } else {
            object.addProperty("id", pattern.id());
        }
        return object;
    }

    public static SelectorNode fromJson(String json) {
        if (json == null || json.length() > MAX_JSON_CHARS) {
            throw new IllegalArgumentException("selector JSON is missing or too large");
        }
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("selector JSON is malformed: " + e.getMessage(), e);
        }
        if (!parsed.isJsonObject()) {
            throw new IllegalArgumentException("selector JSON must be an object");
        }
        int[] nodes = {0};
        int[] patterns = {0};
        return parseNode(parsed.getAsJsonObject(), 0, nodes, patterns);
    }

    private static SelectorNode parseNode(JsonObject object, int depth, int[] nodes, int[] patterns) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("selector nesting exceeds " + MAX_DEPTH);
        }
        if (++nodes[0] > MAX_NODES) {
            throw new IllegalArgumentException("selector node count exceeds " + MAX_NODES);
        }
        String kindText = string(object, "kind");
        Kind kind;
        try {
            kind = Kind.valueOf(kindText.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown selector kind " + kindText);
        }
        return switch (kind) {
            case ALL -> all();
            case ITEM -> item(string(object, "id"));
            case TAG -> tag(string(object, "id"));
            case TYPE -> type(longValue(object, "keyId"));
            case AMOUNT -> amount(string(object, "op"), longValue(object, "value"));
            case LIST -> {
                List<Pattern> include = parsePatterns(object, "include", patterns);
                List<Pattern> exclude = parsePatterns(object, "exclude", patterns);
                Long min = optionalLong(object, "minAmount");
                Long max = optionalLong(object, "maxAmount");
                yield list(include, exclude, min, max);
            }
            case AND, OR -> {
                if (!object.has("children") || !object.get("children").isJsonArray()) {
                    throw new IllegalArgumentException(kind + " requires a children array");
                }
                List<SelectorNode> children = new ArrayList<>();
                for (JsonElement element : object.getAsJsonArray("children")) {
                    if (!element.isJsonObject()) {
                        throw new IllegalArgumentException("selector child must be an object");
                    }
                    children.add(parseNode(element.getAsJsonObject(), depth + 1, nodes, patterns));
                }
                yield kind == Kind.AND ? and(children) : or(children);
            }
            case NOT -> {
                if (!object.has("child") || !object.get("child").isJsonObject()) {
                    throw new IllegalArgumentException("not requires a child object");
                }
                yield not(parseNode(object.getAsJsonObject("child"), depth + 1, nodes, patterns));
            }
        };
    }

    private static List<Pattern> parsePatterns(JsonObject object, String field, int[] total) {
        if (!object.has(field)) {
            return List.of();
        }
        if (!object.get(field).isJsonArray()) {
            throw new IllegalArgumentException(field + " must be an array");
        }
        List<Pattern> result = new ArrayList<>();
        for (JsonElement element : object.getAsJsonArray(field)) {
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException("selector pattern must be an object");
            }
            JsonObject patternObject = element.getAsJsonObject();
            PatternKind kind;
            try {
                kind = PatternKind.valueOf(string(patternObject, "kind").toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("unknown selector pattern kind");
            }
            if (++total[0] > MAX_PATTERNS) {
                throw new IllegalArgumentException("selector patterns exceed " + MAX_PATTERNS);
            }
            result.add(switch (kind) {
                case ITEM, TAG -> new Pattern(kind, string(patternObject, "id"), 0L);
                case TYPE -> new Pattern(kind, null, longValue(patternObject, "keyId"));
            });
        }
        return result;
    }

    private static String string(JsonObject object, String field) {
        if (!object.has(field) || !object.get(field).isJsonPrimitive()) {
            throw new IllegalArgumentException("missing string field " + field);
        }
        return object.get(field).getAsString();
    }

    private static long longValue(JsonObject object, String field) {
        if (!object.has(field) || !object.get(field).isJsonPrimitive()) {
            throw new IllegalArgumentException("missing number field " + field);
        }
        try {
            return object.get(field).getAsLong();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("field " + field + " must be an integer");
        }
    }

    private static Long optionalLong(JsonObject object, String field) {
        return object.has(field) ? longValue(object, field) : null;
    }
}
