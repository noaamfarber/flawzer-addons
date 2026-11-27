package dev.flawzer.addons.feature;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.flawzer.addons.config.FlawzerConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Named sets of P3 rings ("ee2", "core", ...). Every ring is in one set; new rings go into the set you picked
 * ({@code /fs p3 set <name>}). With Ring Sets on, only rings in a set that is switched on work and show, so you can
 * use just the rings for one part of P3. A set exports on its own, and importing a set replaces only the set of that
 * name: every other ring stays as it is.
 *
 * <pre>{"fsP3Set":1,"name":"ee2","rings":[{"x":..,"y":..,"z":..,"radius":3.0,"type":"jump"}, ...]}</pre>
 */
public final class RingSets {
    public static final String MAIN = "main";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,24}");
    private static final Gson GSON = new Gson();

    private RingSets() {
    }

    /** What a set import did, for the message. */
    public record Result(String name, int jump, int edge, int bonzo, int replaced) {
        public int total() {
            return this.jump + this.edge + this.bonzo;
        }
    }

    /** Letters, digits, - and _, up to 24. */
    public static boolean validName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    /**
     * Whether this ring works: Ring Sets off, or its set switched on; and not in the set being recorded, so a ring you
     * just recorded never jumps you while you are still recording.
     */
    public static boolean active(JumpRings.Ring r) {
        return visible(r) && !r.set.equals(RouteRecorder.set());
    }

    /** Whether this ring is drawn: Ring Sets off, or its set switched on (a set being recorded shows as it grows). */
    public static boolean visible(JumpRings.Ring r) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        return !c.ringSetsOn || !c.ringSetsOff.contains(r.set);
    }

    public static boolean isOn(String name) {
        return !FlawzerConfig.INSTANCE.ringSetsOff.contains(name);
    }

    /** Every set by name: the known ones in order, then any a ring names that is not listed yet. */
    public static List<String> names() {
        sync();
        return List.copyOf(FlawzerConfig.INSTANCE.ringSets);
    }

    /** Lists every set a ring is in, and "main" and the set new rings go into. */
    public static void sync() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (c.ringSets == null) {
            c.ringSets = new ArrayList<>();
        }
        if (c.ringSetsOff == null) {
            c.ringSetsOff = new ArrayList<>();
        }
        if (!validName(c.ringSet)) {
            c.ringSet = MAIN;
        }
        add(c.ringSets, MAIN);
        add(c.ringSets, c.ringSet);
        for (JumpRings.Ring r : c.rings) {
            if (!validName(r.set)) {
                r.set = MAIN;
            }
            add(c.ringSets, r.set);
        }
    }

    private static void add(List<String> list, String name) {
        if (!list.contains(name)) {
            list.add(name);
        }
    }

    /** A new ring goes into the set you are adding to. */
    public static JumpRings.Ring place(JumpRings.Ring r) {
        sync();
        r.set = FlawzerConfig.INSTANCE.ringSet;
        return r;
    }

    /** New rings go into {@code name} (made if it is new), and it is switched on. */
    public static void select(String name) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        c.ringSet = name;
        c.ringSetsOff.remove(name);
        sync();
        FlawzerConfig.save();
    }

    public static void setOn(String name, boolean on) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        c.ringSetsOff.remove(name);
        if (!on) {
            c.ringSetsOff.add(name);
        }
        FlawzerConfig.save();
    }

    /** Only {@code name} switched on, every other set off. */
    public static void useOnly(String name) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        sync();
        c.ringSetsOff.clear();
        for (String other : c.ringSets) {
            if (!other.equals(name)) {
                c.ringSetsOff.add(other);
            }
        }
        c.ringSetsOn = true;
        FlawzerConfig.save();
    }

    /** {jump, edge, bonzo} rings in the set. */
    public static int[] counts(String name) {
        int[] n = new int[3];
        for (JumpRings.Ring r : FlawzerConfig.INSTANCE.rings) {
            if (r.set.equals(name)) {
                n[r.isBonzo() ? 2 : r.isEdge() ? 1 : 0]++;
            }
        }
        return n;
    }

    public static String describe(String name) {
        int[] n = counts(name);
        return n[0] + " jump, " + n[1] + " edge, " + n[2] + " bonzo";
    }

    /** The rings of one set, as JSON for the clipboard. */
    public static String export(String name) {
        JsonObject root = new JsonObject();
        root.addProperty("fsP3Set", 1);
        root.addProperty("name", name);
        JsonArray rings = new JsonArray();
        for (JumpRings.Ring r : FlawzerConfig.INSTANCE.rings) {
            if (r.set.equals(name)) {
                JsonObject o = GSON.toJsonTree(r).getAsJsonObject();
                o.remove("set");
                rings.add(o);
            }
        }
        root.add("rings", rings);
        return root.toString();
    }

    /** Whether the string is a single set's export (as opposed to the whole P3 config). */
    public static boolean isSetExport(String json) {
        try {
            JsonElement root = JsonParser.parseString(json.trim());
            return root.isJsonObject() && root.getAsJsonObject().has("fsP3Set");
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Replace the rings of one set with the ones in {@code json}: a set export, a whole P3 export or a bare list of
     * rings. The set is {@code into} if given, else the name in the export ("imported" if it has none). Only that set
     * changes; it is switched on. Nothing changes unless the whole string is valid (IllegalArgumentException, with a
     * reason fit for chat, if not). The caller saves the undo.
     */
    public static Result importSet(String json, String into) {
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
        String name = into;
        if (root.isJsonArray()) {
            ringArray = root.getAsJsonArray();
        } else if (root.isJsonObject() && root.getAsJsonObject().has("rings")
            && root.getAsJsonObject().get("rings").isJsonArray()) {
            JsonObject o = root.getAsJsonObject();
            ringArray = o.getAsJsonArray("rings");
            if (name == null && o.has("name") && o.get("name").isJsonPrimitive()) {
                name = o.get("name").getAsString();
            }
        } else {
            throw new IllegalArgumentException("it is not a ring set (no \"rings\" list)");
        }
        if (name == null) {
            name = "imported";
        }
        if (!validName(name)) {
            throw new IllegalArgumentException("\"" + name + "\" is not a set name (letters, digits, - and _, up to 24)");
        }

        List<JumpRings.Ring> rings = new ArrayList<>();
        for (int i = 0; i < ringArray.size(); i++) {
            JumpRings.Ring r = P3Config.ring(ringArray.get(i), i);
            r.set = name;
            rings.add(r.placedHere());
        }

        FlawzerConfig c = FlawzerConfig.INSTANCE;
        String target = name;
        int before = c.rings.size();
        c.rings.removeIf(r -> r.set.equals(target));
        int replaced = before - c.rings.size();
        c.rings.addAll(rings);
        c.ringSetsOff.remove(name);
        sync();
        FlawzerConfig.save();
        int bonzo = (int) rings.stream().filter(JumpRings.Ring::isBonzo).count();
        int edge = (int) rings.stream().filter(JumpRings.Ring::isEdge).count();
        return new Result(name, rings.size() - bonzo - edge, edge, bonzo, replaced);
    }

    /** Makes an empty set, switched on. Returns why not, or null when made. */
    public static String create(String name) {
        if (!validName(name)) {
            return "a set name is letters, digits, - and _ (up to 24)";
        }
        sync();
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (c.ringSets.contains(name)) {
            return "there is already a set called " + name;
        }
        c.ringSets.add(name);
        c.ringSetsOff.remove(name);
        FlawzerConfig.save();
        return null;
    }

    /**
     * Renames a set, its rings with it; it keeps its place in the list, its on/off and "adding here". "main" cannot be
     * renamed (it always exists). Returns why not, or null when renamed.
     */
    public static String rename(String from, String to) {
        sync();
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.ringSets.contains(from)) {
            return "there is no set called " + from;
        }
        if (from.equals(MAIN)) {
            return "main cannot be renamed";
        }
        if (from.equals(RouteRecorder.set())) {
            return "it is being recorded into: stop recording first";
        }
        if (!validName(to)) {
            return "a set name is letters, digits, - and _ (up to 24)";
        }
        if (to.equals(from)) {
            return null;
        }
        if (c.ringSets.contains(to)) {
            return "there is already a set called " + to;
        }
        for (JumpRings.Ring r : c.rings) {
            if (r.set.equals(from)) {
                r.set = to;
            }
        }
        c.ringSets.set(c.ringSets.indexOf(from), to);
        if (c.ringSetsOff.remove(from)) {
            c.ringSetsOff.add(to);
        }
        if (c.ringSet.equals(from)) {
            c.ringSet = to;
        }
        FlawzerConfig.save();
        return null;
    }

    /** Removes the set and its rings ("main" stays, empty). Returns how many rings went. The caller saves the undo. */
    public static int delete(String name) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        int before = c.rings.size();
        c.rings.removeIf(r -> r.set.equals(name));
        if (!name.equals(MAIN)) {
            c.ringSets.remove(name);
            c.ringSetsOff.remove(name);
        }
        if (c.ringSet.equals(name)) {
            c.ringSet = MAIN;
        }
        sync();
        FlawzerConfig.save();
        return before - c.rings.size();
    }
}
