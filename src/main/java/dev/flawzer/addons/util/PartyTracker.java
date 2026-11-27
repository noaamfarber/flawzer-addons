package dev.flawzer.addons.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;

/**
 * Who is in your party (not you), from Hypixel's party chat lines only: it never asks the server (no /p list is
 * sent). Joins, leaves, kicks, disbands, Party Finder joins, party chat and the output of a /p list you run yourself.
 */
public final class PartyTracker {
    /** A name with an optional rank in front: "[MVP+] Name" or "Name". */
    private static final String NAME = "(?:\\[[^\\]]+] )?(?<name>[A-Za-z0-9_]{1,16})";
    private static final Pattern YOU_JOINED = Pattern.compile("^You have joined " + NAME + "'s? party!$");
    private static final Pattern JOINED = Pattern.compile("^" + NAME + " joined the party\\.$");
    private static final Pattern FINDER_JOINED = Pattern.compile("^Party Finder > " + NAME + " joined the dungeon group!.*$");
    private static final Pattern LEFT = Pattern.compile("^" + NAME
        + " (?:has left the party|has been removed from the party|was removed from your party because they disconnected)\\.$");
    private static final Pattern KICKED_OFFLINE = Pattern.compile("^Kicked " + NAME + " because they were offline\\.$");
    private static final Pattern PARTYING_WITH = Pattern.compile("^You'll be partying with: (?<names>.+)$");
    private static final Pattern PARTY_CHAT = Pattern.compile("^Party > " + NAME + "(?: [^:]*)?: .*$");
    private static final Pattern LIST_HEADER = Pattern.compile("^Party Members \\(\\d+\\)$");
    private static final Pattern LIST_LINE = Pattern.compile("^Party (?:Leader|Moderators|Members): (?<names>.+)$");
    private static final Pattern GONE = Pattern.compile("^(?:You left the party\\.|You are not currently in a party\\."
        + "|You have been kicked from the party by .+|The party was disbanded .+|.+ has disbanded the party!)$");

    private static final Set<String> MEMBERS = new LinkedHashSet<>();
    /** A /p list is being read: its lines replace the list. */
    private static boolean readingList;

    private PartyTracker() {
    }

    /** Your party, not counting you. */
    public static synchronized List<String> members() {
        return new ArrayList<>(MEMBERS);
    }

    /** One chat line, formatting stripped. */
    public static synchronized void onChat(String line) {
        Matcher m;
        if (GONE.matcher(line).matches()) {
            MEMBERS.clear();
            return;
        }
        if (LIST_HEADER.matcher(line).matches()) {
            MEMBERS.clear();
            readingList = true;
            return;
        }
        if ((m = LIST_LINE.matcher(line)).matches()) {
            if (readingList) {
                for (String part : m.group("names").split("●")) {
                    add(lastWord(part));
                }
            }
            return;
        }
        // Blank lines and the ----- rules inside the /p list block do not end it.
        if (line.isEmpty() || line.matches("[-▬=]{5,}")) {
            return;
        }
        readingList = false;
        if ((m = YOU_JOINED.matcher(line)).matches() || (m = JOINED.matcher(line)).matches()
            || (m = FINDER_JOINED.matcher(line)).matches() || (m = PARTY_CHAT.matcher(line)).matches()) {
            add(m.group("name"));
        } else if ((m = LEFT.matcher(line)).matches() || (m = KICKED_OFFLINE.matcher(line)).matches()) {
            MEMBERS.remove(m.group("name"));
        } else if ((m = PARTYING_WITH.matcher(line)).matches()) {
            for (String part : m.group("names").split(",")) {
                add(lastWord(part));
            }
        }
    }

    private static String lastWord(String s) {
        String[] words = s.trim().split(" ");
        return words.length == 0 ? "" : words[words.length - 1];
    }

    private static void add(String name) {
        if (name == null || name.isEmpty() || !name.matches("[A-Za-z0-9_]{1,16}")) {
            return;
        }
        var p = Minecraft.getInstance().player;
        if (p != null && p.getName().getString().equalsIgnoreCase(name)) {
            return;
        }
        MEMBERS.add(name);
    }
}
