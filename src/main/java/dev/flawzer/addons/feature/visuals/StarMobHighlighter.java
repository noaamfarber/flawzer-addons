package dev.flawzer.addons.feature.visuals;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.DungeonRooms;
import dev.flawzer.addons.util.DungeonRun;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;

/**
 * ZACA's Star Mob Highlighter, ported for its "Tracer to last mobs" option: once only a few starred mobs are left alive
 * in the dungeon room you are standing in (during the clear), draws a tracer to each of them.
 *
 * <p>Starred mobs are found the way ZACA does: a named armor stand whose name has a star, paired with the nearest
 * living mob under it. The tracer is coloured by the mob's health (green full, red low) or a chosen colour, and drawn
 * at a chosen width (ZACA's defaults: orange, 2). ZACA's
 * outline, fill and Shadow Assassin parts are not ported.
 */
public final class StarMobHighlighter {
    private static final Pattern HEALTH = Pattern.compile("([\\d.,]+)([kKmMbB]?)(?:/([\\d.,]+)([kKmMbB]?))?❤");
    private static final String STAR = "✯";

    private static final class StarredMob {
        int standId;
        String tag;
        int healthRgb = -1;
        /** Where it was last seen, and whether it was dying then (a death, not an unload, if it disappears). */
        double x;
        double z;
        boolean dying;
        /** A mini boss (a player-shaped mob). */
        boolean boss;
    }

    /**
     * A part of the room counts as seen only after it has been in range, with its chunks loaded, this many ticks in a
     * row: the server sends a room's mobs over a moment as you walk in, and counting before then sees only the first.
     */
    static final int SETTLE_TICKS = 40;
    /** Since when (tick) each cell has been in range with its chunks loaded, without a break. */
    private static final Map<Integer, Long> inRangeSince = new HashMap<>();

    /**
     * The least the server is taken to send mobs around you (blocks, sideways), before it has shown more: the range
     * grows to the furthest a mob has been loaded at in this dungeon ({@link #sureRange}).
     */
    static final double MIN_SURE_RANGE = 32.0;
    /** An unloaded mob is forgotten this much inside the sure range of where it was: if alive, it is loaded again. */
    static final double RECHECK_MARGIN = 8.0;
    /** The furthest (sideways, the larger of x and z) a mob has been loaded at in this dungeon. */
    private static double furthestLoaded;
    /** Tests only: a fixed sure range instead of the learned one (0 = none). */
    private static double rangeOverride;
    /** Every cell of this dungeon that has been fully within the sure range of you; kept when you leave a room. */
    private static final Set<Integer> seenCells = new java.util.HashSet<>();
    /** Starred mobs of this dungeon that unloaded while alive (out of range), by last position: still counted. */
    private static final Map<Integer, double[]> unloaded = new HashMap<>();

    private static final Map<Integer, Double> maxHealthSeen = new HashMap<>();
    private static final Map<Integer, Integer> tagToMob = new HashMap<>();
    private static final Map<Integer, StarredMob> starred = new HashMap<>();
    private static ClientLevel starredLevel;
    private static Set<Integer> roomCells = Set.of();
    private static Map<Integer, Integer> tracerTargets = Collections.emptyMap();
    private static boolean wasEnabled;
    /** Frames that drew tracers, and the last frame's line ends (mob id to point). Bookkeeping only, for the tests. */
    private static volatile long framesDrawn;
    private static volatile Map<Integer, Vec3> lastEnds = Map.of();

    private StarMobHighlighter() {
    }

    /**
     * How far around you every mob is surely loaded: the furthest one has been loaded at in this dungeon (as the larger of
     * its x and z distance, which is no more than the server's range however it measures it), at least
     * {@value #MIN_SURE_RANGE}, and never past your own render distance.
     */
    public static double sureRange() {
        if (rangeOverride > 0) {
            return rangeOverride;
        }
        Minecraft mc = Minecraft.getInstance();
        double renderCap = Math.max(MIN_SURE_RANGE, (mc.options.getEffectiveRenderDistance() - 1) * 16.0);
        return Math.min(renderCap, Math.max(MIN_SURE_RANGE, furthestLoaded));
    }

    /** Tests only: fix the sure range (0 = learn it again). */
    public static void rangeOverrideForTests(double range) {
        rangeOverride = range;
    }

    /** How many frames have drawn tracers so far. Bookkeeping only, for the tests. */
    public static long framesDrawn() {
        return framesDrawn;
    }

    /** The last drawn frame's tracer ends, mob id to point. Bookkeeping only, for the tests. */
    public static Map<Integer, Vec3> lastEnds() {
        return lastEnds;
    }

    private static boolean enabled() {
        return FlawzerConfig.INSTANCE.starMobHighlighter;
    }

    /** Client entity load. */
    public static void onEntityLoad(Entity entity) {
        if (enabled() && entity instanceof ArmorStand) {
            tagToMob.remove(entity.getId());
        }
    }

    /**
     * END_CLIENT_TICK: ZACA's onTick and its refresh (which mobs get a tracer, and their colours). The lines themselves
     * are drawn every frame by {@link #onFrame}.
     */
    public static void tick(Minecraft mc) {
        if (!enabled()) {
            if (wasEnabled) {
                onDisable();
            }
            wasEnabled = false;
            return;
        }
        wasEnabled = true;
        if (mc.level != null) {
            maxHealthSeen.keySet().removeIf(id -> mc.level.getEntity(id) == null);
            tagToMob.keySet().removeIf(id -> mc.level.getEntity(id) == null);
        }
        refresh(mc);
    }

    /**
     * Every frame, just before Minecraft gathers the frame's gizmos (Fabric's BEFORE_GIZMOS): the tracers, from where the
     * camera is this frame to where each mob is drawn this frame (between its last two tick positions), so they stay on
     * the mob and on the crosshair while either moves. Drawing only.
     */
    public static void onFrame(Minecraft mc) {
        if (!enabled()) {
            return;
        }
        // Straight into the level renderer's collection for this frame, whichever collector is active around us.
        try (var frame = Compat.frameGizmos(mc)) {
            onWorldRender(mc);
        }
    }

    private static void refresh(Minecraft mc) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null || !isInSkyblock(mc)) {
            tracerTargets = Collections.emptyMap();
            return;
        }
        if (level != starredLevel) {
            // A new world (a new dungeon): nothing seen, nothing remembered.
            starredLevel = level;
            starred.clear();
            unloaded.clear();
            seenCells.clear();
            inRangeSince.clear();
            furthestLoaded = 0;
        }
        // How far the server sends mobs: the furthest one loaded right now.
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof LivingEntity && !(entity instanceof ArmorStand) && entity != player
                && !isRealPlayer(mc, entity)) {
                furthestLoaded = Math.max(furthestLoaded,
                    Math.max(Math.abs(entity.getX() - player.getX()), Math.abs(entity.getZ() - player.getZ())));
            }
        }
        boolean inRoom = updateRoom(level, player);
        if (!DungeonRun.inClear() || !inRoom) {
            tracerTargets = Collections.emptyMap();
            return;
        }
        double sure = sureRange();
        long now = dev.flawzer.addons.util.Ticks.now();
        for (int cell : roomCells) {
            if (cellInSureRange(cell, player, sure) && cellLoaded(level, cell)) {
                long since = inRangeSince.computeIfAbsent(cell, k -> now);
                if (now - since >= SETTLE_TICKS) {
                    seenCells.add(cell);
                }
            } else {
                inRangeSince.remove(cell);
            }
        }
        // Close to where an unloaded mob was: if it is alive it is loaded again (and counted as such).
        double recheck = sure - RECHECK_MARGIN;
        unloaded.values().removeIf(p -> Math.hypot(p[0] - player.getX(), p[1] - player.getZ()) <= recheck);
        Map<Integer, Integer> tracers = new HashMap<>();
        // The fixed colour (ZACA's colour setting), used when health colours are off.
        int fixed = c.starTracerColor & 0xFFFFFF;

        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof ArmorStand stand && stand.hasCustomName()) {
                String tag = ChatFormatting.stripFormatting(stand.getCustomName().getString());
                if (tag != null && !STAR.isEmpty() && tag.contains(STAR)) {
                    LivingEntity mob = cachedMob(level, stand, player);
                    if (mob != null && mob.isAlive()) {
                        int standId = stand.getId();
                        int mobId = mob.getId();
                        starred.entrySet().removeIf(e -> e.getValue().standId == standId && e.getKey() != mobId);
                        StarredMob s = starred.computeIfAbsent(mobId, k -> new StarredMob());
                        s.standId = standId;
                        s.tag = tag;
                    }
                }
            } else if (entity instanceof Player npc && npc != player && npc.isAlive() && !isRealPlayer(mc, npc)) {
                // A mini boss is a player-shaped mob: starred by its own name (team prefix) when it has no name stand.
                String name = ChatFormatting.stripFormatting(npc.getDisplayName().getString());
                if (name != null && name.contains(STAR) && !starred.containsKey(npc.getId())) {
                    StarredMob s = new StarredMob();
                    s.standId = -1;
                    s.tag = name;
                    starred.put(npc.getId(), s);
                }
            }
        }

        Iterator<Map.Entry<Integer, StarredMob>> it = starred.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, StarredMob> entry = it.next();
            StarredMob s = entry.getValue();
            if (level.getEntity(entry.getKey()) instanceof LivingEntity mob && !mob.isRemoved() && mob.isAlive()) {
                s.x = mob.getX();
                s.z = mob.getZ();
                s.dying = mob.isDeadOrDying();
                s.boss = mob instanceof Player;
                boolean standLive = level.getEntity(s.standId) instanceof ArmorStand st && !st.isRemoved() && st.hasCustomName();
                boolean tracer = inRoom && isInRange(mob, player, true);
                // ZACA's "Same room only" is off by default and only changes outlines, not tracers.
                if (standLive || isInRange(mob, player, inRoom)) {
                    if (standLive || s.standId < 0 || s.healthRgb < 0) {
                        s.healthRgb = healthColor(s.standId, s.tag, mob);
                    }
                    int colour = c.starHealthColors ? s.healthRgb : fixed;
                    if (tracer) {
                        tracers.put(mob.getId(), colour);
                    }
                }
            } else {
                // Gone without dying, away from you: unloaded (out of range), not dead. It still counts.
                Entity gone = level.getEntity(entry.getKey());
                boolean died = s.dying || (gone instanceof LivingEntity l && l.isDeadOrDying());
                if (!died && Math.hypot(s.x - player.getX(), s.z - player.getZ()) > recheck) {
                    unloaded.put(entry.getKey(), new double[]{s.x, s.z, s.boss ? 1 : 0});
                }
                it.remove();
            }
        }
        // Only once every part of the room has been in range (no mob there unseen), counting the unloaded ones too.
        boolean wholeRoomSeen = seenCells.containsAll(roomCells);
        int unloadedHere = 0;
        boolean onlyBosses = true;
        for (double[] p : unloaded.values()) {
            if (inRoomAt(p[0], p[1])) {
                unloadedHere++;
                onlyBosses &= p[2] > 0;
            }
        }
        for (int id : tracers.keySet()) {
            onlyBosses &= level.getEntity(id) instanceof Player;
        }
        int left = tracers.size() + unloadedHere;
        // Mini boss alone off: no tracer when the starred mobs left here are only mini bosses.
        boolean bossRoomOff = onlyBosses && !c.starMiniBossAlone;
        tracerTargets = wholeRoomSeen && !tracers.isEmpty() && left <= c.starTracerAt && !bossRoomOff
            ? tracers : Collections.emptyMap();
    }

    private static void onWorldRender(Minecraft mc) {
        Map<Integer, Integer> targets = tracerTargets;
        ClientLevel level = mc.level;
        if (targets.isEmpty() || level == null) {
            lastEnds = Map.of();
            return;
        }
        // This frame's point between the last tick and the next, the same one the world is drawn at.
        float partialTick = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        float width = Mth.clamp(FlawzerConfig.INSTANCE.starTracerWidth, 1.0f, 10.0f);
        Map<Integer, Vec3> ends = new HashMap<>();
        for (Map.Entry<Integer, Integer> entry : targets.entrySet()) {
            if (level.getEntity(entry.getKey()) instanceof LivingEntity mob && mob.isAlive() && !mob.isRemoved()) {
                Vec3 end = mob.getPosition(partialTick).add(0.0, mob.getBbHeight() / 2.0, 0.0);
                line(mc, end, 0xFF000000 | entry.getValue(), width, partialTick, !FlawzerConfig.INSTANCE.starDepthCheck);
                ends.put(mob.getId(), end);
            }
        }
        lastEnds = ends;
        framesDrawn++;
    }

    /** ZACA's Tracers.line: from half a block in front of the camera, along the view, to {@code target}. */
    private static void line(Minecraft mc, Vec3 target, int argb, float width, float partialTick, boolean throughWalls) {
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }
        Vec3 from = Compat.cameraPos(mc).add(player.getViewVector(partialTick).scale(0.5));
        GizmoProperties line = Gizmos.line(from, target, argb, width);
        if (throughWalls) {
            line.setAlwaysOnTop();
        }
    }

    /** Whether every block of the cell is within {@code sure} blocks (sideways) of you. */
    private static boolean cellInSureRange(int cell, LocalPlayer player, double sure) {
        double x0 = DungeonRooms.ORIGIN + (double) (cell / DungeonRooms.GRID) * DungeonRooms.CELL;
        double z0 = DungeonRooms.ORIGIN + (double) (cell % DungeonRooms.GRID) * DungeonRooms.CELL;
        double far = 0;
        for (double cx : new double[]{x0, x0 + DungeonRooms.CELL - 1}) {
            for (double cz : new double[]{z0, z0 + DungeonRooms.CELL - 1}) {
                far = Math.max(far, Math.hypot(cx - player.getX(), cz - player.getZ()));
            }
        }
        return far <= sure;
    }

    /** Whether a point is in the room you are in. */
    private static boolean inRoomAt(double x, double z) {
        int cx = DungeonRooms.cellOf(Mth.floor(x));
        int cz = DungeonRooms.cellOf(Mth.floor(z));
        return cx >= 0 && cz >= 0 && roomCells.contains(DungeonRooms.key(cx, cz));
    }

    /** Cells of your room not yet seen in full, and unloaded mobs still counted. Bookkeeping only, for the tests. */
    public static int[] unseenAndUnloaded() {
        int unseen = 0;
        for (int cell : roomCells) {
            if (!seenCells.contains(cell)) {
                unseen++;
            }
        }
        int here = 0;
        for (double[] p : unloaded.values()) {
            if (inRoomAt(p[0], p[1])) {
                here++;
            }
        }
        return new int[]{unseen, here};
    }

    private static void onDisable() {
        maxHealthSeen.clear();
        tagToMob.clear();
        starred.clear();
        unloaded.clear();
        seenCells.clear();
        inRangeSince.clear();
        furthestLoaded = 0;
        roomCells = Set.of();
        tracerTargets = Collections.emptyMap();
        lastEnds = Map.of();
    }

    /** ZACA's SkyblockUtils.isInSkyblock: the sidebar title says SKYBLOCK. */
    private static boolean isInSkyblock(Minecraft mc) {
        if (mc.level == null) {
            return false;
        }
        Objective objective = mc.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
        if (objective == null) {
            return false;
        }
        String title = ChatFormatting.stripFormatting(objective.getDisplayName().getString());
        return title != null && title.contains("SKYBLOCK");
    }

    private static boolean updateRoom(ClientLevel level, LocalPlayer player) {
        int x = player.getBlockX();
        int z = player.getBlockZ();
        int cx = DungeonRooms.cellOf(x);
        int cz = DungeonRooms.cellOf(z);
        if (cx < 0 || cz < 0) {
            roomCells = Set.of();
            return false;
        }
        boolean gapX = DungeonRooms.inGap(x);
        boolean gapZ = DungeonRooms.inGap(z);
        if (gapX || gapZ) {
            // On the line between cells: inside a room only if the cells on both sides are that same room (its own
            // inner seam). A doorway between two rooms is in neither.
            if (roomCells.isEmpty()) {
                return false;
            }
            for (int ix = cx; ix <= cx + (gapX ? 1 : 0); ix++) {
                for (int iz = cz; iz <= cz + (gapZ ? 1 : 0); iz++) {
                    if (ix >= DungeonRooms.GRID || iz >= DungeonRooms.GRID
                        || !roomCells.contains(DungeonRooms.key(ix, iz))) {
                        return false;
                    }
                }
            }
            return true;
        }
        roomCells = DungeonRooms.roomCells(level, cx, cz);
        // A border not loaded yet: the room may be bigger than it looks, so no count until it is known.
        return DungeonRooms.lastComplete();
    }

    /** Whether every chunk the cell covers is loaded (so its mobs can be). */
    private static boolean cellLoaded(ClientLevel level, int cell) {
        int x0 = DungeonRooms.ORIGIN + (cell / DungeonRooms.GRID) * DungeonRooms.CELL;
        int z0 = DungeonRooms.ORIGIN + (cell % DungeonRooms.GRID) * DungeonRooms.CELL;
        for (int x = x0; x <= x0 + DungeonRooms.CELL - 1; x += 15) {
            for (int z = z0; z <= z0 + DungeonRooms.CELL - 1; z += 15) {
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isInRange(LivingEntity mob, LocalPlayer player, boolean inRoom) {
        if (!inRoom) {
            return false;
        }
        int x = mob.getBlockX();
        int z = mob.getBlockZ();
        int cx = DungeonRooms.cellOf(x);
        int cz = DungeonRooms.cellOf(z);
        if (cx < 0 || cz < 0) {
            return false;
        }
        if (roomCells.contains(DungeonRooms.key(cx, cz))) {
            return true;
        }
        if (DungeonRooms.inGap(x) && cx + 1 < DungeonRooms.GRID && roomCells.contains(DungeonRooms.key(cx + 1, cz))) {
            return true;
        }
        return DungeonRooms.inGap(z) && cz + 1 < DungeonRooms.GRID && roomCells.contains(DungeonRooms.key(cx, cz + 1));
    }

    private static LivingEntity cachedMob(ClientLevel level, ArmorStand stand, LocalPlayer player) {
        Integer cached = tagToMob.get(stand.getId());
        if (cached != null && level.getEntity(cached) instanceof LivingEntity mob && !mob.isRemoved()) {
            double dx = mob.getX() - stand.getX();
            double dz = mob.getZ() - stand.getZ();
            if (dx * dx + dz * dz < 1.0 && Math.abs(stand.getY() - mob.getBoundingBox().maxY) < 2.5) {
                return mob;
            }
        }
        LivingEntity found = findMob(level, stand, player);
        if (found != null) {
            tagToMob.put(stand.getId(), found.getId());
        } else {
            tagToMob.remove(stand.getId());
        }
        return found;
    }

    private static LivingEntity findMob(ClientLevel level, ArmorStand stand, LocalPlayer player) {
        AABB area = new AABB(stand.getX() - 1.0, stand.getY() - 4.0, stand.getZ() - 1.0,
            stand.getX() + 1.0, stand.getY() + 0.5, stand.getZ() + 1.0);
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity entity : level.getEntities(stand, area)) {
            if (entity instanceof LivingEntity living && !(entity instanceof ArmorStand) && entity != player
                && !isRealPlayer(Minecraft.getInstance(), entity)) {
                double dx = entity.getX() - stand.getX();
                double dz = entity.getZ() - stand.getZ();
                double dy = Math.abs(stand.getY() - entity.getBoundingBox().maxY);
                double score = (dx * dx + dz * dz) * 4.0 + dy * dy;
                if (score < bestScore) {
                    bestScore = score;
                    best = living;
                }
            }
        }
        return best;
    }

    /**
     * A real player (a teammate): in the tab list. Mini bosses are player-shaped mobs that are not, whatever their UUID
     * looks like, so they are counted and traced like any starred mob.
     */
    private static boolean isRealPlayer(Minecraft mc, Entity entity) {
        return entity instanceof Player && mc.getConnection() != null
            && mc.getConnection().getPlayerInfo(entity.getUUID()) != null;
    }

    private static int healthColor(int standId, String tag, LivingEntity mob) {
        float fraction = healthFraction(standId, tag, mob);
        return Mth.hsvToRgb(fraction / 3.0f, 1.0f, 1.0f) & 0xFFFFFF;
    }

    private static float healthFraction(int standId, String tag, LivingEntity mob) {
        Matcher m = HEALTH.matcher(tag);
        if (m.find()) {
            double current = parseNumber(m.group(1), m.group(2));
            if (m.group(3) != null) {
                double max = parseNumber(m.group(3), m.group(4));
                if (max > 0.0) {
                    return (float) Mth.clamp(current / max, 0.0, 1.0);
                }
            }
            double max = maxHealthSeen.merge(standId, current, Math::max);
            if (max > 0.0) {
                return (float) Mth.clamp(current / max, 0.0, 1.0);
            }
        }
        return mob.getMaxHealth() > 0.0f ? Mth.clamp(mob.getHealth() / mob.getMaxHealth(), 0.0f, 1.0f) : 1.0f;
    }

    private static double parseNumber(String number, String suffix) {
        double value;
        try {
            value = Double.parseDouble(number.replace(",", ""));
        } catch (NumberFormatException e) {
            return 0.0;
        }
        return switch (suffix.toLowerCase()) {
            case "k" -> value * 1000.0;
            case "m" -> value * 1000000.0;
            case "b" -> value * 1.0E9;
            default -> value;
        };
    }
}
