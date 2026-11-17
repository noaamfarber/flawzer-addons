package dev.testkit.gametest;

import dev.testkit.harness.PacketTrace;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * No 0-tick swaps, checked on the wire: no server tick both changes the held slot (set_carried_item) and uses
 * something (an item, a block or an entity). A server tick is everything the client sends up to and including one
 * client_tick_end. PacketTrace's buckets are not that: what a mod sends at the start of a tick lands after the
 * previous bucket's client_tick_end, so the packets are re-split on client_tick_end here.
 */
final class SwapCheck {
    /** Using something: an item, a block or an entity, or a left-click on a block (player_action). */
    static final Set<String> USES = Set.of("use_item", "use_item_on", "interact", "player_action");

    record Result(int uses, int sameTick, int nearestBefore, int nearestAfter, List<String> offending) {
        String summary() {
            return uses + " server tick(s) with a use, " + sameTick + " of them also changed the held slot; nearest slot "
                    + "change before a use " + ticks(nearestBefore) + ", after a use " + ticks(nearestAfter);
        }
    }

    private SwapCheck() {
    }

    /** Over the trace PacketTrace holds now (start and stop it around what is checked). */
    static Result run() {
        List<List<String>> serverTicks = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (int t = 0; t < PacketTrace.tickCount(); t++) {
            for (String packet : PacketTrace.sentOn(t)) {
                current.add(packet);
                if (packet.equals("client_tick_end")) {
                    serverTicks.add(current);
                    current = new ArrayList<>();
                }
            }
        }
        serverTicks.add(current);
        int uses = 0;
        int sameTick = 0;
        int before = Integer.MAX_VALUE;
        int after = Integer.MAX_VALUE;
        List<String> offending = new ArrayList<>();
        for (int t = 0; t < serverTicks.size(); t++) {
            List<String> out = serverTicks.get(t);
            if (out.stream().noneMatch(USES::contains)) {
                continue;
            }
            uses++;
            if (out.contains("set_carried_item")) {
                sameTick++;
                offending.add(String.join(" ", out));
            }
            for (int b = t - 1; b >= 0; b--) {
                if (serverTicks.get(b).contains("set_carried_item")) {
                    before = Math.min(before, t - b);
                    break;
                }
            }
            for (int a = t + 1; a < serverTicks.size(); a++) {
                if (serverTicks.get(a).contains("set_carried_item")) {
                    after = Math.min(after, a - t);
                    break;
                }
            }
        }
        return new Result(uses, sameTick, before, after, offending);
    }

    static String ticks(int ticks) {
        return ticks == Integer.MAX_VALUE ? "none" : ticks + " tick(s)";
    }
}
