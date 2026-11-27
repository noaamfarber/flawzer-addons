package dev.flawzer.addons.feature.visuals;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.util.FsmActions;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.Identifier;

/**
 * Packet Safety HUD: what your client sends that an anticheat counts, live. It reads each packet on its way out (the
 * mixin on Connection.send) and only counts it; it never sends, changes or holds anything back.
 *
 * <p>The packets are grouped the way the server sees them: one server tick is everything sent up to and including one
 * client_tick_end. A tick that both changes the held slot (set_carried_item) and uses something (an item, a block, an
 * entity, or a block action) is a 0-tick swap, the same rule the anticheat tests check. A tick in which FSM swapped,
 * used or clicked is FSM's ({@link FsmActions}); any other is yours.
 */
public final class PacketHud {
    /** Using something, as in the anticheat tests' swap check, plus 26.3's separate attack packet. */
    private static final Set<String> USES = Set.of("use_item", "use_item_on", "interact", "attack", "player_action");
    /** A left click: "swing" up to 26.2, "punch" on 26.3. */
    private static final Set<String> CLICKS = Set.of("swing", "punch");
    private static final int WINDOW_TICKS = 20;
    /** A 0-tick swap stays on the HUD this long. */
    private static final long WARN_MS = 10_000;
    /** Hidden after this long with nothing counted (with Hide when quiet on). */
    private static final long QUIET_MS = 10_000;
    /** More slot changes than this in one second shows as fast. */
    private static final int FAST_SWAPS = 6;

    /** One server tick's worth of what was sent. */
    private record Tick(long at, int swaps, int uses, int clicks, boolean fsm) {
        boolean zeroTick() {
            return this.swaps > 0 && this.uses > 0;
        }
    }

    private static final Object LOCK = new Object();
    private static final Deque<Tick> TICKS = new ArrayDeque<>();
    private static int swaps;
    private static int uses;
    private static int clicks;
    private static long lastCounted;
    private static long lastZeroTickAt;
    private static boolean lastZeroTickFsm;
    private static int zeroTicks;
    private static int zeroTicksFsm;

    private PacketHud() {
    }

    public static void register() {
        Compat.registerHud(Identifier.fromNamespaceAndPath("flawzer", "packet_hud"), out -> {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            Minecraft mc = Minecraft.getInstance();
            if (!c.packetHud || mc.player == null || Compat.hudHidden(mc)
                || Compat.screen(mc) instanceof dev.flawzer.addons.gui.HudEditor) {
                return;
            }
            String[] lines = lines(System.currentTimeMillis());
            if (lines.length == 0) {
                return;
            }
            var e = dev.flawzer.addons.feature.misc.HudElements.PACKET_HUD;
            int[] at = e.pos(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
            e.draw(out, java.util.List.of(lines), at[0], at[1]);
        });
    }

    /** From the mixin on Connection.send: count it. Any thread. */
    public static void onSent(Packet<?> packet) {
        String id = packet.type().id().getPath();
        if (!FlawzerConfig.INSTANCE.packetHud) {
            if (id.equals("client_tick_end")) {
                // Off: still close FSM's tick, so the first tick after turning it on is not wrongly FSM's.
                FsmActions.takeActed();
            }
            return;
        }
        synchronized (LOCK) {
            if (id.equals("set_carried_item")) {
                swaps++;
            } else if (USES.contains(id)) {
                uses++;
            } else if (CLICKS.contains(id)) {
                clicks++;
            } else if (id.equals("client_tick_end")) {
                endTick(System.currentTimeMillis());
            }
        }
    }

    private static void endTick(long now) {
        Tick t = new Tick(now, swaps, uses, clicks, FsmActions.takeActed());
        swaps = uses = clicks = 0;
        if (t.swaps + t.uses + t.clicks > 0) {
            lastCounted = now;
        }
        if (t.zeroTick()) {
            zeroTicks++;
            lastZeroTickAt = now;
            lastZeroTickFsm = t.fsm;
            if (t.fsm) {
                zeroTicksFsm++;
            }
        }
        TICKS.addLast(t);
        while (TICKS.size() > WINDOW_TICKS) {
            TICKS.removeFirst();
        }
    }

    /** The HUD's lines right now (none while it is hidden). Public for the playtest. */
    public static String[] lines(long now) {
        synchronized (LOCK) {
            boolean warn = lastZeroTickAt > 0 && now - lastZeroTickAt < WARN_MS;
            if (FlawzerConfig.INSTANCE.packetHudHideQuiet && !warn && (lastCounted == 0 || now - lastCounted > QUIET_MS)) {
                return new String[0];
            }
            int s = 0;
            int u = 0;
            int k = 0;
            int fs = 0;
            int fu = 0;
            int fk = 0;
            for (Tick t : TICKS) {
                s += t.swaps;
                u += t.uses;
                k += t.clicks;
                if (t.fsm) {
                    fs += t.swaps;
                    fu += t.uses;
                    fk += t.clicks;
                }
            }
            String swapColour = s > FAST_SWAPS ? "§e" : "§f";
            String status;
            if (warn) {
                status = String.format(Locale.ROOT, "§c0-tick swap %.1f s ago (%s)", (now - lastZeroTickAt) / 1000.0,
                    lastZeroTickFsm ? "FSM" : "you");
            } else if (s > FAST_SWAPS) {
                status = "§eFast swapping: " + s + " in 1 s";
            } else {
                status = "§aNo 0-tick swaps";
            }
            String session = zeroTicks == 0 ? "§70-tick swaps this session: 0"
                : "§c0-tick swaps this session: " + zeroTicks + " §7(FSM " + zeroTicksFsm + ", you " + (zeroTicks - zeroTicksFsm) + ")";
            return new String[]{
                "§b[FS] §7Packets, last 1 s",
                "§7Swaps " + swapColour + s + " §7Uses §f" + u + " §7Clicks §f" + k,
                "§7  by FSM: §f" + fs + " §7/ §f" + fu + " §7/ §f" + fk,
                status,
                session};
        }
    }

    /** 0-tick swaps seen since the game started: {all, FSM's}. For the playtest. */
    public static int[] zeroTickCounts() {
        synchronized (LOCK) {
            return new int[]{zeroTicks, zeroTicksFsm};
        }
    }
}
