package dev.flawzer.addons.feature.dungeons;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.WorldBoxes;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Dungeon Breaker: holds left click while the Dungeonbreaker is in your hand and the crosshair is on one of the blocks
 * you have highlighted, and lets go as soon as either stops being true. Only highlighted blocks count, so it never
 * mines anything you did not mark.
 *
 * <p>The highlights are managed with {@code /fs blocks} (add, remove, color, list, clear, export, import) and saved
 * in the config. Export and import go through the clipboard as JSON:
 * {@code [{"x":1,"y":2,"z":3,"color":"#55FFFF"}]}.
 */
public final class DungeonBreaker {
    /** Hypixel's SkyBlock item ID for the Dungeonbreaker (its custom_data "id"). */
    static final String ITEM_ID = "DUNGEONBREAKER";
    static final int DEFAULT_COLOR = 0x55FFFF;
    private static final double DRAW_DISTANCE = 64.0;
    /**
     * Colour names: Minecraft's sixteen text colours plus cyan and light blue. Looked up without spaces, underscores or
     * dashes, so "light blue", "light_blue" and "lightblue" all work.
     */
    private static final Map<String, Integer> COLORS = new LinkedHashMap<>();

    static {
        COLORS.put("cyan", 0x00FFFF);
        COLORS.put("light_blue", 0x55CCFF);
        COLORS.put("aqua", 0x55FFFF);
        COLORS.put("blue", 0x5555FF);
        COLORS.put("green", 0x55FF55);
        COLORS.put("yellow", 0xFFFF55);
        COLORS.put("gold", 0xFFAA00);
        COLORS.put("red", 0xFF5555);
        COLORS.put("light_purple", 0xFF55FF);
        COLORS.put("white", 0xFFFFFF);
        COLORS.put("gray", 0xAAAAAA);
        COLORS.put("dark_aqua", 0x00AAAA);
        COLORS.put("dark_blue", 0x0000AA);
        COLORS.put("dark_green", 0x00AA00);
        COLORS.put("dark_red", 0xAA0000);
        COLORS.put("dark_purple", 0xAA00AA);
        COLORS.put("dark_gray", 0x555555);
        COLORS.put("black", 0x000000);
    }

    private static final Map<String, Integer> COLOR_LOOKUP = new HashMap<>();

    static {
        COLORS.forEach((name, rgb) -> COLOR_LOOKUP.put(squash(name), rgb));
        COLOR_LOOKUP.put("grey", 0xAAAAAA);
        COLOR_LOOKUP.put("darkgrey", 0x555555);
    }

    /** True while the attack key is held down by us, not by the player. */
    private static boolean holding;

    /** One highlighted block. Colour is RGB. */
    public static class Block {
        public int x;
        public int y;
        public int z;
        public int color;
        /** Added with "/fs blocks add [color] on" (or set in /fs blocks edit): the Dungeon Breaker auto swap swaps for this block. */
        public boolean swap;
        /** Off: kept in the list, but not highlighted, mined or swapped for (set in /fs blocks edit). */
        public boolean enabled = true;
        /** Drawn through walls (set in /fs blocks edit); the menu's Through walls does it for every block. */
        public boolean throughWalls;

        public Block() {
        }

        Block(BlockPos pos, int color, boolean swap) {
            this.x = pos.getX();
            this.y = pos.getY();
            this.z = pos.getZ();
            this.color = color;
            this.swap = swap;
        }

        boolean at(BlockPos pos) {
            return this.x == pos.getX() && this.y == pos.getY() && this.z == pos.getZ();
        }
    }

    private DungeonBreaker() {
    }

    // -------------------------------------------------------------------------------------------- triggerbot

    /**
     * START_CLIENT_TICK: press or release left click. Pressing it here, before Minecraft handles its keys this tick, makes
     * the hold the same input a player's held mouse button is, so the block is mined the vanilla way.
     */
    public static void tick(Minecraft mc) {
        boolean want = shouldHold(mc);
        if (holding) {
            // Holding left click for you: what it mines this tick is FSM's.
            dev.flawzer.addons.util.FsmActions.mark();
        }
        if (want && !holding && !mc.options.keyAttack.isDown()) {
            mc.options.keyAttack.setDown(true);
            holding = true;
        } else if (!want && holding) {
            mc.options.keyAttack.setDown(false);
            holding = false;
        }
    }

    private static boolean shouldHold(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.dungeonBreaker || !c.dungeonBreakerTriggerbot || mc.player == null || mc.level == null
            || Compat.screen(mc) != null) {
            return false;
        }
        if (!ITEM_ID.equals(itemId(mc.player.getMainHandItem()))) {
            return false;
        }
        // After an auto swap, mining waits Swap delay ticks (never the swap's own tick).
        return dev.flawzer.addons.feature.DungeonBreakerSwap.mayMine() && lookingAtActive(mc.player) != null;
    }

    /**
     * The switched-on highlighted block your look ray hits within Range (or your own reach, if that is further), or
     * null. Left click is held from there on: it does nothing until the block is in reach (no swing, nothing sent), and
     * then mines it at once. The ray is Minecraft's own (Entity.pick, blocks only); it reads the world and sends nothing.
     */
    public static Block lookingAtActive(net.minecraft.client.player.LocalPlayer p) {
        // Range is an Auto swap option (shown only with it on): with Auto swap off, your own reach.
        double range = FlawzerConfig.INSTANCE.dungeonBreakerAutoSwap
            ? Math.max(p.blockInteractionRange(), Math.max(1.0, Math.min(30.0, FlawzerConfig.INSTANCE.dungeonBreakerSwapRange)))
            : p.blockInteractionRange();
        HitResult hit = p.pick(range, 1.0f, false);
        return hit instanceof BlockHitResult hr && hr.getType() == HitResult.Type.BLOCK ? active(hr.getBlockPos()) : null;
    }

    /** The SkyBlock item ID Hypixel stores in an item's custom data, or "" if it has none. */
    static String itemId(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getStringOr("id", "");
    }

    // --------------------------------------------------------------------------------------------- highlights

    /** END_CLIENT_TICK: emits this tick's boxes for the highlighted blocks near you. */
    public static void renderTick(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!c.dungeonBreaker || !c.dungeonBreakerHighlight || mc.player == null) {
            return;
        }
        for (Block b : c.dungeonBreakerBlocks) {
            if (b.enabled && mc.player.distanceToSqr(b.x + 0.5, b.y + 0.5, b.z + 0.5) <= DRAW_DISTANCE * DRAW_DISTANCE) {
                // A hair bigger than the block, so the box does not flicker against its faces.
                WorldBoxes.draw(new AABB(new BlockPos(b.x, b.y, b.z)).inflate(0.005), 0xFF000000 | b.color,
                    c.dungeonBreakerThroughWalls || b.throughWalls);
            }
        }
    }

    /** The highlighted block at {@code pos} if it is switched on, or null. */
    public static Block active(BlockPos pos) {
        Block b = find(pos);
        return b != null && b.enabled ? b : null;
    }

    static Block find(BlockPos pos) {
        for (Block b : FlawzerConfig.INSTANCE.dungeonBreakerBlocks) {
            if (b.at(pos)) {
                return b;
            }
        }
        return null;
    }

    // ----------------------------------------------------------------------------------------------- commands

    /** {@code blocks ...}, attached under /fs. */
    public static LiteralArgumentBuilder<FabricClientCommandSource> blocksCommand() {
        return Compat.literal("blocks")
            .executes(ctx -> help(ctx.getSource()))
            .then(Compat.literal("add")
                .executes(ctx -> add(ctx.getSource(), null))
                // [color] [on|off]: the colour, then whether the auto swap swaps to the Dungeonbreaker for it.
                .then(Compat.argument("args", StringArgumentType.greedyString())
                    .suggests((ctx, builder) -> suggestAdd(builder))
                    .executes(ctx -> add(ctx.getSource(), StringArgumentType.getString(ctx, "args")))))
            .then(Compat.literal("edit").executes(ctx -> edit(ctx.getSource())))
            .then(Compat.literal("remove").executes(ctx -> remove(ctx.getSource())))
            .then(Compat.literal("color")
                .then(Compat.argument("color", StringArgumentType.greedyString())
                    .suggests((ctx, builder) -> suggestColors(builder))
                    .executes(ctx -> color(ctx.getSource(), StringArgumentType.getString(ctx, "color")))))
            .then(Compat.literal("list").executes(ctx -> list(ctx.getSource())))
            .then(Compat.literal("clear").executes(ctx -> clear(ctx.getSource())))
            .then(Compat.literal("export").executes(ctx -> export(ctx.getSource())))
            .then(Compat.literal("import")
                .executes(ctx -> importBlocks(ctx.getSource(), Minecraft.getInstance().keyboardHandler.getClipboard(), "clipboard"))
                .then(Compat.argument("json", StringArgumentType.greedyString())
                    .executes(ctx -> importBlocks(ctx.getSource(), StringArgumentType.getString(ctx, "json"), "command"))));
    }

    private static int help(FabricClientCommandSource src) {
        msg(src, "Dungeon Breaker blocks (" + FlawzerConfig.INSTANCE.dungeonBreakerBlocks.size() + "):");
        msg(src, " /fs blocks add [color] [on|off] §7- highlight the block you look at; on/off: its auto swap");
        msg(src, " /fs blocks edit §7- a small menu for one of your blocks you look at: on/off, auto swap, colour");
        msg(src, " /fs blocks remove §7- unhighlight the block you look at");
        msg(src, " /fs blocks color <color> §7- recolour the block you look at");
        msg(src, " /fs blocks clear §7- remove your blocks within 10 blocks of you");
        msg(src, " /fs blocks list | export | import [json]");
        msg(src, " §7Colours: #RRGGBB, RRGGBB or a name like cyan, light blue, red, gold");
        return 1;
    }

    /**
     * {@code /fs blocks add [color] [on|off]}: the last word, when it is on or off, is the auto swap for this block;
     * the rest is the colour. Without on/off a new block has no auto swap and an existing one keeps its own.
     */
    private static int add(FabricClientCommandSource src, String args) {
        BlockPos pos = targeted(src);
        if (pos == null) {
            return 0;
        }
        String colorArg = args == null ? null : args.trim();
        Boolean swap = null;
        if (colorArg != null) {
            int sp = colorArg.lastIndexOf(' ');
            String last = (sp < 0 ? colorArg : colorArg.substring(sp + 1)).toLowerCase(Locale.ROOT);
            if (last.equals("on") || last.equals("off")) {
                swap = last.equals("on");
                colorArg = sp < 0 ? null : colorArg.substring(0, sp).trim();
            }
            if (colorArg != null && colorArg.isEmpty()) {
                colorArg = null;
            }
        }
        int color = DEFAULT_COLOR;
        if (colorArg != null) {
            Integer parsed = parseColor(colorArg);
            if (parsed == null) {
                return badColor(src, colorArg);
            }
            color = parsed;
        }
        Block existing = find(pos);
        if (existing != null) {
            existing.color = color;
            if (swap != null) {
                existing.swap = swap;
            }
            existing.enabled = true;
            msg(src, "Already highlighted, colour set to " + hex(color) + ", auto swap " + (existing.swap ? "on" : "off")
                + " at " + pos.toShortString());
        } else {
            boolean on = swap != null && swap;
            FlawzerConfig.INSTANCE.dungeonBreakerBlocks.add(new Block(pos, color, on));
            msg(src, "Highlighted " + pos.toShortString() + " in " + hex(color) + ", auto swap " + (on ? "on" : "off"));
        }
        FlawzerConfig.save();
        return 1;
    }

    private static int remove(FabricClientCommandSource src) {
        BlockPos pos = targeted(src);
        if (pos == null) {
            return 0;
        }
        Block existing = find(pos);
        if (existing == null) {
            msg(src, "§c" + pos.toShortString() + " is not highlighted");
            return 0;
        }
        FlawzerConfig.INSTANCE.dungeonBreakerBlocks.remove(existing);
        FlawzerConfig.save();
        msg(src, "Removed " + pos.toShortString());
        return 1;
    }

    private static int color(FabricClientCommandSource src, String colorArg) {
        BlockPos pos = targeted(src);
        if (pos == null) {
            return 0;
        }
        Integer color = parseColor(colorArg);
        if (color == null) {
            return badColor(src, colorArg);
        }
        Block existing = find(pos);
        if (existing == null) {
            msg(src, "§c" + pos.toShortString() + " is not highlighted; use /fs blocks add " + colorArg);
            return 0;
        }
        existing.color = color;
        FlawzerConfig.save();
        msg(src, "Colour of " + pos.toShortString() + " set to " + hex(color));
        return 1;
    }

    private static int list(FabricClientCommandSource src) {
        List<Block> blocks = FlawzerConfig.INSTANCE.dungeonBreakerBlocks;
        msg(src, blocks.size() + " highlighted block(s):");
        for (Block b : blocks) {
            src.sendFeedback(Component.literal(String.format(Locale.ROOT, " %d %d %d  ", b.x, b.y, b.z))
                .append(Component.literal("■ " + hex(b.color)).withColor(b.color))
                .append(Component.literal((b.swap ? "  swap" : "") + (b.throughWalls ? "  walls" : "")
                    + (b.enabled ? "" : "  §7off"))));
        }
        return 1;
    }

    /** How far {@code /fs blocks edit} looks for one of your blocks. */
    private static final double EDIT_REACH = 30.0;

    /**
     * {@code /fs blocks edit}: the small menu for the block you look at, up to 30 blocks away, only if it is one you
     * added (switched off ones too). Any other block: nothing opens.
     */
    private static int edit(FabricClientCommandSource src) {
        Minecraft mc = Minecraft.getInstance();
        HitResult hit = mc.player == null ? null : mc.player.pick(EDIT_REACH, 1.0f, false);
        if (!(hit instanceof BlockHitResult hr) || hr.getType() != HitResult.Type.BLOCK) {
            msg(src, "§cLook at one of your blocks first");
            return 0;
        }
        BlockPos pos = hr.getBlockPos().immutable();
        Block b = find(pos);
        if (b == null) {
            msg(src, "§c" + pos.toShortString() + " is not one of your blocks; add it with /fs blocks add [color] [on|off]");
            return 0;
        }
        dev.flawzer.addons.FlawzerAddons.openScreen(dev.flawzer.addons.gui.FlawzerGui.blockEditor(b));
        return 1;
    }

    /** How far around you {@code /fs blocks clear} removes blocks (blocks, from your feet to a block's centre). */
    static final double CLEAR_RADIUS = 10.0;

    /** {@code /fs blocks clear}: removes your blocks within 10 blocks of you; the rest stay. */
    private static int clear(FabricClientCommandSource src) {
        net.minecraft.client.player.LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return 0;
        }
        List<Block> blocks = FlawzerConfig.INSTANCE.dungeonBreakerBlocks;
        int before = blocks.size();
        blocks.removeIf(b -> p.position().distanceToSqr(b.x + 0.5, b.y + 0.5, b.z + 0.5) <= CLEAR_RADIUS * CLEAR_RADIUS);
        int removed = before - blocks.size();
        FlawzerConfig.save();
        msg(src, "Removed " + removed + " highlighted block(s) within " + (int) CLEAR_RADIUS + " blocks of you; "
            + blocks.size() + " left");
        return 1;
    }

    private static int export(FabricClientCommandSource src) {
        String json = toJson(FlawzerConfig.INSTANCE.dungeonBreakerBlocks);
        Minecraft.getInstance().keyboardHandler.setClipboard(json);
        msg(src, "Copied " + FlawzerConfig.INSTANCE.dungeonBreakerBlocks.size() + " block(s) to your clipboard");
        return 1;
    }

    private static int importBlocks(FabricClientCommandSource src, String json, String from) {
        List<Block> blocks = FlawzerConfig.INSTANCE.dungeonBreakerBlocks;
        int added = 0;
        int updated = 0;
        try {
            JsonElement root = JsonParser.parseString(json == null ? "" : json.trim());
            if (!root.isJsonArray()) {
                throw new IllegalArgumentException("expected a JSON list of blocks");
            }
            for (JsonElement e : root.getAsJsonArray()) {
                JsonObject o = e.getAsJsonObject();
                BlockPos pos = new BlockPos(o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt());
                Integer color = o.has("color") ? parseColor(o.get("color").getAsString()) : Integer.valueOf(DEFAULT_COLOR);
                if (color == null) {
                    throw new IllegalArgumentException("bad colour \"" + o.get("color").getAsString() + "\"");
                }
                boolean swap = o.has("swap") && o.get("swap").getAsBoolean();
                boolean enabled = !o.has("enabled") || o.get("enabled").getAsBoolean();
                boolean throughWalls = o.has("throughWalls") && o.get("throughWalls").getAsBoolean();
                Block existing = find(pos);
                if (existing != null) {
                    existing.color = color;
                    existing.swap = swap;
                    existing.enabled = enabled;
                    existing.throughWalls = throughWalls;
                    updated++;
                } else {
                    Block nb = new Block(pos, color, swap);
                    nb.enabled = enabled;
                    nb.throughWalls = throughWalls;
                    blocks.add(nb);
                    added++;
                }
            }
        } catch (RuntimeException e) {
            msg(src, "§cCould not import from the " + from + ": " + e.getMessage());
            return 0;
        }
        FlawzerConfig.save();
        msg(src, "Imported from the " + from + ": " + added + " new, " + updated + " updated (" + blocks.size() + " total)");
        return 1;
    }

    // -------------------------------------------------------------------------------------------- helpers

    /** The block under the crosshair, or null (with a message) when there is none. */
    private static BlockPos targeted(FabricClientCommandSource src) {
        if (Minecraft.getInstance().hitResult instanceof BlockHitResult hr && hr.getType() == HitResult.Type.BLOCK) {
            return hr.getBlockPos().immutable();
        }
        msg(src, "§cLook at a block first");
        return null;
    }

    static String toJson(List<Block> blocks) {
        JsonArray array = new JsonArray();
        for (Block b : blocks) {
            JsonObject o = new JsonObject();
            o.addProperty("x", b.x);
            o.addProperty("y", b.y);
            o.addProperty("z", b.z);
            o.addProperty("color", hex(b.color));
            if (b.swap) {
                o.addProperty("swap", true);
            }
            if (!b.enabled) {
                o.addProperty("enabled", false);
            }
            if (b.throughWalls) {
                o.addProperty("throughWalls", true);
            }
            array.add(o);
        }
        return array.toString();
    }

    /** A colour name, lower case, without spaces, underscores or dashes. */
    private static String squash(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[\\s_-]", "");
    }

    /** Suggests colour names for a colour argument. */
    /** {@code add}: colour names (and on/off) first; after a colour, on or off for its auto swap. */
    private static CompletableFuture<Suggestions> suggestAdd(SuggestionsBuilder builder) {
        String rem = builder.getRemaining();
        int sp = rem.lastIndexOf(' ');
        if (sp >= 0) {
            String head = rem.substring(0, sp + 1);
            return SharedSuggestionProvider.suggest(List.of(head + "on", head + "off"), builder);
        }
        List<String> all = new java.util.ArrayList<>(COLORS.keySet());
        all.add("on");
        all.add("off");
        return SharedSuggestionProvider.suggest(all, builder);
    }

    private static CompletableFuture<Suggestions> suggestColors(SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(COLORS.keySet(), builder);
    }

    /** "#RRGGBB", "RRGGBB", "0xRRGGBB" or a colour name (cyan, light blue, red, gold, aqua, ...). */
    static Integer parseColor(String s) {
        String t = s.trim();
        Integer named = COLOR_LOOKUP.get(squash(t));
        if (named != null) {
            return named;
        }
        if (t.startsWith("#")) {
            t = t.substring(1);
        } else if (t.startsWith("0x") || t.startsWith("0X")) {
            t = t.substring(2);
        }
        if (t.length() != 6) {
            return null;
        }
        try {
            return Integer.parseInt(t, 16);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String hex(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
    }

    private static int badColor(FabricClientCommandSource src, String s) {
        msg(src, "§c\"" + s + "\" is not a colour. Use #RRGGBB, RRGGBB or a name like cyan, light blue, red, gold");
        return 0;
    }

    private static void msg(FabricClientCommandSource src, String text) {
        src.sendFeedback(Component.literal("§b[FS] §f" + text));
    }
}
