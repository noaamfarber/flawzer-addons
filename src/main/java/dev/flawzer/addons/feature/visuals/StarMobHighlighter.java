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
    }

    private static final Map<Integer, Double> maxHealthSeen = new HashMap<>();
    private static final Map<Integer, Integer> tagToMob = new HashMap<>();
    private static final Map<Integer, StarredMob> starred = new HashMap<>();
    private static ClientLevel starredLevel;
    private static Set<Integer> roomCells = Set.of();
    private static Map<Integer, Integer> tracerTargets = Collections.emptyMap();
    private static boolean wasEnabled;

    private StarMobHighlighter() {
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
     * END_CLIENT_TICK: ZACA's onTick, then its refresh and tracer drawing. ZACA refreshes and draws every frame with its
     * own line renderer; here the tracers are vanilla gizmos made during the tick (the path that measurably draws on
     * 26.1-26.3), so they are redrawn 20 times a second and their start follows the crosshair at that rate.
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
        onWorldRender(mc);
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
            starredLevel = level;
            starred.clear();
        }
        boolean inRoom = updateRoom(level, player);
        if (!DungeonRun.inClear() || !inRoom) {
            tracerTargets = Collections.emptyMap();
            return;
        }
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
            }
        }

        Iterator<Map.Entry<Integer, StarredMob>> it = starred.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, StarredMob> entry = it.next();
            StarredMob s = entry.getValue();
            if (level.getEntity(entry.getKey()) instanceof LivingEntity mob && !mob.isRemoved() && mob.isAlive()) {
                boolean standLive = level.getEntity(s.standId) instanceof ArmorStand st && !st.isRemoved() && st.hasCustomName();
                boolean tracer = inRoom && isInRange(mob, player, true);
                // ZACA's "Same room only" is off by default and only changes outlines, not tracers.
                if (standLive || isInRange(mob, player, inRoom)) {
                    if (standLive || s.healthRgb < 0) {
                        s.healthRgb = healthColor(s.standId, s.tag, mob);
                    }
                    int colour = c.starHealthColors ? s.healthRgb : fixed;
                    if (tracer) {
                        tracers.put(mob.getId(), colour);
                    }
                }
            } else {
                it.remove();
            }
        }
        tracerTargets = c.starTracer && !tracers.isEmpty() && tracers.size() <= c.starTracerAt
            ? tracers : Collections.emptyMap();
    }

    private static void onWorldRender(Minecraft mc) {
        Map<Integer, Integer> targets = tracerTargets;
        ClientLevel level = mc.level;
        if (targets.isEmpty() || level == null) {
            return;
        }
        // Made once per tick and drawn until the next, so use where things are this tick.
        float partialTick = 1.0f;
        float width = Mth.clamp(FlawzerConfig.INSTANCE.starTracerWidth, 1.0f, 10.0f);
        for (Map.Entry<Integer, Integer> entry : targets.entrySet()) {
            if (level.getEntity(entry.getKey()) instanceof LivingEntity mob && mob.isAlive() && !mob.isRemoved()) {
                line(mc, mob.getPosition(partialTick).add(0.0, mob.getBbHeight() / 2.0, 0.0), 0xFF000000 | entry.getValue(),
                    width, !FlawzerConfig.INSTANCE.starDepthCheck);
            }
        }
    }

    /** ZACA's Tracers.line: from half a block in front of the camera, along the view, to {@code target}. */
    private static void line(Minecraft mc, Vec3 target, int argb, float width, boolean throughWalls) {
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }
        // Made once per tick and drawn until the next, so use where things are this tick.
        float partialTick = 1.0f;
        Vec3 from = Compat.cameraPos(mc).add(player.getViewVector(partialTick).scale(0.5));
        GizmoProperties line = Gizmos.line(from, target, argb, width);
        if (throughWalls) {
            line.setAlwaysOnTop();
        }
    }

    private static void onDisable() {
        maxHealthSeen.clear();
        tagToMob.clear();
        starred.clear();
        roomCells = Set.of();
        tracerTargets = Collections.emptyMap();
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
        if ((DungeonRooms.inGap(x) || DungeonRooms.inGap(z)) && !roomCells.isEmpty()) {
            return true;
        }
        roomCells = DungeonRooms.roomCells(level, cx, cz);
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
                && !(entity instanceof Player && entity.getUUID().version() == 4)) {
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
