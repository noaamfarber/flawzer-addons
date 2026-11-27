package dev.flawzer.addons.feature;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.flawzer.addons.config.FlawzerConfig;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The whole P3 config as one JSON string, for {@code /fs p3 export} and {@code /fs p3 import}: every jump, edge and
 * bonzo ring, and every P3 setting (Jump Rings, Edge Rings, Auto Bonzo, Show Rings and their colours).
 *
 * <pre>{"fsP3":1,"rings":[{"x":..,"y":..,"z":..,"radius":3.0,"type":"jump"}, ...],"settings":{"jumpRings":true, ...}}</pre>
 *
 * Import replaces the rings with the imported ones and sets every setting the string has; a setting it does not have is
 * left as it is. A bare list of rings is accepted too. Nothing changes unless the whole string is valid.
 */
public final class P3Config {
    private static final Gson GSON = new Gson();
    /** The settings shown in the P3 menu category: the field names in FlawzerConfig. */
    private static final List<String> SETTINGS = List.of(
        "jumpRings", "edgeRings", "edgeDistance", "showRings",
        "jumpRingColor", "edgeRingColor", "bonzoRingColor",
        "autoBonzo", "bonzoRings", "bonzoAutoSwap", "bonzoSwapBack", "bonzoPitch",
        "bonzoEarlyTicks", "bonzoTurnTicks", "bonzoJump");

    private P3Config() {
    }

    /** What an import did, for the chat message. */
    public record Result(int jump, int edge, int bonzo, int settings) {
    }

    public static String export() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        JsonObject root = new JsonObject();
        root.addProperty("fsP3", 1);
        JsonArray rings = new JsonArray();
        for (JumpRings.Ring r : c.rings) {
            rings.add(GSON.toJsonTree(r));
        }
        root.add("rings", rings);
        JsonObject all = GSON.toJsonTree(c).getAsJsonObject();
        JsonObject settings = new JsonObject();
        for (String key : SETTINGS) {
            if (all.has(key)) {
                settings.add(key, all.get(key));
            }
        }
        root.add("settings", settings);
        return root.toString();
    }

    /**
     * Read the string and, only if all of it is valid, apply it and save. Throws IllegalArgumentException (with a reason
     * fit for chat) when it is not.
     */
    public static Result importFrom(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("it is empty");
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(json.trim());
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("it is not JSON");
        }
        JsonArray ringArray;
        JsonObject settings = null;
        if (root.isJsonArray()) {
            ringArray = root.getAsJsonArray();
        } else if (root.isJsonObject() && root.getAsJsonObject().has("rings")
            && root.getAsJsonObject().get("rings").isJsonArray()) {
            ringArray = root.getAsJsonObject().getAsJsonArray("rings");
            JsonElement s = root.getAsJsonObject().get("settings");
            if (s != null && s.isJsonObject()) {
                settings = s.getAsJsonObject();
            }
        } else {
            throw new IllegalArgumentException("it is not a P3 config (no \"rings\" list)");
        }

        // Check everything before changing anything.
        List<JumpRings.Ring> rings = new ArrayList<>();
        for (int i = 0; i < ringArray.size(); i++) {
            rings.add(ring(ringArray.get(i), i));
        }
        Map<Field, Object> values = new LinkedHashMap<>();
        if (settings != null) {
            for (String key : SETTINGS) {
                JsonElement v = settings.get(key);
                if (v == null || v.isJsonNull()) {
                    continue;
                }
                try {
                    Field f = FlawzerConfig.class.getField(key);
                    Object value = GSON.fromJson(v, f.getGenericType());
                    if (value == null) {
                        throw new IllegalArgumentException();
                    }
                    values.put(f, value);
                } catch (NoSuchFieldException | RuntimeException e) {
                    throw new IllegalArgumentException("bad setting \"" + key + "\"");
                }
            }
        }

        FlawzerConfig c = FlawzerConfig.INSTANCE;
        try {
            for (Map.Entry<Field, Object> e : values.entrySet()) {
                e.getKey().set(c, e.getValue());
            }
        } catch (IllegalAccessException e) {
            throw new IllegalArgumentException("could not set a setting");
        }
        c.rings.clear();
        c.rings.addAll(rings);
        RingSets.sync();
        FlawzerConfig.save();

        int bonzo = (int) rings.stream().filter(JumpRings.Ring::isBonzo).count();
        int edge = (int) rings.stream().filter(JumpRings.Ring::isEdge).count();
        return new Result(rings.size() - bonzo - edge, edge, bonzo, values.size());
    }

    static JumpRings.Ring ring(JsonElement e, int index) {
        String where = "ring #" + index;
        if (!e.isJsonObject()) {
            throw new IllegalArgumentException(where + " is not an object");
        }
        JsonObject o = e.getAsJsonObject();
        JumpRings.Ring r = new JumpRings.Ring(number(o, "x", where), number(o, "y", where), number(o, "z", where),
            o.has("radius") ? number(o, "radius", where) : 3.0);
        if (r.radius < 0.5 || r.radius > 50.0) {
            throw new IllegalArgumentException(where + " has a radius outside 0.5-50");
        }
        String type = o.has("type") ? o.get("type").getAsString() : JumpRings.JUMP;
        if (!type.equals(JumpRings.JUMP) && !type.equals(JumpRings.EDGE) && !type.equals(JumpRings.BONZO)) {
            throw new IllegalArgumentException(where + " has an unknown type \"" + type + "\"");
        }
        r.type = type;
        if (o.has("set")) {
            String set = o.get("set").isJsonPrimitive() ? o.get("set").getAsString() : "";
            if (!RingSets.validName(set)) {
                throw new IllegalArgumentException(where + " has a bad set name \"" + set + "\"");
            }
            r.set = set;
        }
        if (r.isBonzo()) {
            r.yaw = (float) (o.has("yaw") ? number(o, "yaw", where) : 0.0);
            r.pitch = (float) (o.has("pitch") ? number(o, "pitch", where) : 0.0);
        }
        return r;
    }

    private static double number(JsonObject o, String key, String where) {
        try {
            double v = o.get(key).getAsDouble();
            if (Double.isFinite(v)) {
                return v;
            }
        } catch (RuntimeException ignored) {
            // Falls through to the message below.
        }
        throw new IllegalArgumentException(where + " has no valid \"" + key + "\"");
    }
}
