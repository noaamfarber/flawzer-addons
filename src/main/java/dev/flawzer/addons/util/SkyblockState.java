package dev.flawzer.addons.util;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

public final class SkyblockState {
    private static final Pattern CATACOMBS = Pattern.compile("The Catacombs \\((\\w+)\\)");
    private static boolean onSkyblock;
    private static String dungeonFloor;
    private static List<String> sidebar = List.of();
    private static int ticks;
    /** Set by Maxor's opening line, cleared on any world change (kittycat's LocationUtils.inF7Boss). */
    private static boolean inF7Boss;

    private SkyblockState() {
    }

    public static void onChat(String unformatted) {
        if (unformatted.contains("[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!")) {
            inF7Boss = true;
        }
    }

    public static void onLevelChange() {
        inF7Boss = false;
    }

    public static boolean isInF7Boss() {
        return inF7Boss;
    }

    public static void tick(Minecraft mc) {
        if (++ticks % 20 == 0) {
            onSkyblock = false;
            dungeonFloor = null;
            sidebar = List.of();
            if (mc.level != null) {
                Scoreboard sb = mc.level.getScoreboard();
                Objective obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
                if (obj != null) {
                    onSkyblock = strip(obj.getDisplayName().getString()).contains("SKYBLOCK");
                    List<String> lines = new ArrayList<>();

                    for (PlayerScoreEntry entry : sb.listPlayerScores(obj)) {
                        PlayerTeam team = sb.getPlayersTeam(entry.owner());
                        lines.add(strip(PlayerTeam.formatNameForTeam(team, Component.literal(entry.owner())).getString()));
                    }

                    sidebar = lines;

                    for (String line : lines) {
                        Matcher m = CATACOMBS.matcher(line);
                        if (m.find()) {
                            dungeonFloor = m.group(1);
                            break;
                        }
                    }
                }
            }
        }
    }

    private static String strip(String s) {
        String out = ChatFormatting.stripFormatting(s);
        return out == null ? "" : out.trim();
    }

    public static boolean isOnSkyblock() {
        return onSkyblock;
    }

    public static boolean isInDungeon() {
        return dungeonFloor != null;
    }

    public static String getDungeonFloor() {
        return dungeonFloor;
    }

    public static List<String> getSidebar() {
        return sidebar;
    }
}
