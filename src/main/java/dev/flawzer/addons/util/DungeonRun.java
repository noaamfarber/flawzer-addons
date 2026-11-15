package dev.flawzer.addons.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * The part of ZACA's DungeonRun that tracks whether a run is in its clear phase: started by Mort's line, blood cleared
 * by the Watcher, the boss entered on the first boss line after that, ended by the score summary, and reset whenever the
 * world changes. ZACA's splits, floor, blessing and boss-phase tracking are not ported (nothing here uses them).
 */
public final class DungeonRun {
    private static final Pattern BOSS_LINE = Pattern.compile("^\\[BOSS] ([^:]+):");
    private static final Pattern ENTERED = Pattern.compile("entered (MM )?The Catacombs, Floor ([IVX]+)!");
    private static long startMs = -1L;
    private static long endMs = -1L;
    private static boolean bloodCleared;
    private static boolean inBoss;
    private static Object lastLevel;

    private DungeonRun() {
    }

    /** Every chat line (ZACA reads them as they are added to the chat window). */
    public static void onChatLine(Component message) {
        String line = ChatFormatting.stripFormatting(message.getString());
        if (line == null) {
            return;
        }
        line = line.trim();
        // ZACA ignores its own "[ZACA]" messages; Flawzer's own are "[Flawzer]".
        if (line.startsWith("[Flawzer]")) {
            return;
        }
        Matcher entered = ENTERED.matcher(line);
        if (entered.find()) {
            return;
        }
        if (line.startsWith("[NPC] Mort: Here, I found this map when I first entered the dungeon.")) {
            startRun();
            return;
        }
        if (!isRunning()) {
            return;
        }
        if (line.equals("The BLOOD DOOR has been opened!")) {
            return;
        }
        if (line.equals("[BOSS] The Watcher: You have proven yourself. You may pass.")) {
            bloodCleared = true;
            return;
        }
        if (line.equals("The Core entrance is opening!") || line.contains("Storm is enraged!")) {
            return;
        }
        if (line.contains("> EXTRA STATS <")) {
            endMs = System.currentTimeMillis();
            return;
        }
        Matcher boss = BOSS_LINE.matcher(line);
        if (boss.find()) {
            onBossLine(boss.group(1).trim());
        }
    }

    /** END_CLIENT_TICK. */
    public static void onClientTick(Minecraft mc) {
        if (mc.level == null || mc.level != lastLevel) {
            lastLevel = mc.level;
            startMs = -1L;
            endMs = -1L;
        }
    }

    private static void onBossLine(String name) {
        if (name.equals("The Watcher") || !bloodCleared) {
            return;
        }
        if (!inBoss) {
            inBoss = true;
        }
    }

    private static void startRun() {
        startMs = System.currentTimeMillis();
        endMs = -1L;
        bloodCleared = false;
        inBoss = false;
    }

    public static boolean isRunning() {
        return startMs >= 0 && endMs < 0;
    }

    /** A run is going and its boss has not been entered yet. */
    public static boolean inClear() {
        return isRunning() && !inBoss;
    }
}
