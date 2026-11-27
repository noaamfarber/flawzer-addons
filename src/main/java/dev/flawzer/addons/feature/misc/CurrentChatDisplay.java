package dev.flawzer.addons.feature.misc;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.gui.HudEditor;
import dev.flawzer.addons.util.PartyTracker;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.resources.Identifier;

/**
 * SkyHanni's Current Chat Display: only while the chat box is open (gone the moment it closes), which chat you type into:
 * All, Party (with how many are in it), Guild, Officer, Co-op, or a private conversation with its time left. Read from
 * Hypixel's own chat lines ("You are now in the PARTY channel", ...). It only draws: it never sends anything.
 */
public final class CurrentChatDisplay {
    enum ChatType {
        ALL("§e", null, null),
        PARTY("§9", null, null),
        GUILD("§2", null, null),
        OFFICER("§3", null, null),
        PRIVATE("", null, null),
        SKYBLOCK_COOP("§b", "SKYBLOCK CO-OP", "CO-OP");

        final String chatName;
        final String displayName;

        ChatType(String colour, String chatName, String displayName) {
            this.chatName = chatName != null ? chatName : this.name();
            String formatted = displayName != null ? displayName
                : this.name().charAt(0) + this.name().substring(1).toLowerCase(Locale.ROOT);
            this.displayName = colour + formatted;
        }

        static ChatType fromName(String name) {
            for (ChatType t : values()) {
                if (t.chatName.equalsIgnoreCase(name)) {
                    return t;
                }
            }
            return null;
        }
    }

    private static final Pattern CHANGED = Pattern.compile("^You are now in the (?<chat>.+) channel$");
    private static final Pattern MOVED_TO_ALL = Pattern.compile("^(?:You are not in a party and were moved to the ALL"
        + " channel\\.|The conversation you were in expired and you have been moved back to the ALL channel\\.)$");
    private static final Pattern OPEN_PRIVATE = Pattern.compile("^Opened a chat conversation with (?:\\[[^\\]]+] )?"
        + "(?<player>[A-Za-z0-9_]{1,16}) for the next 5 minutes\\. Use /chat a to leave$");
    private static final Pattern PRIVATE_MESSAGE = Pattern.compile("^(?:From|To) (?:\\[[^\\]]+] )?(?<player>[A-Za-z0-9_]{1,16}): .*$");
    private static final long PRIVATE_MS = 5 * 60_000L;
    /** Shown this long after the chat box closes. */
    private static final long AFTER_CLOSE_MS = 2_000L;

    private static String privatePlayer;
    private static long privateEnd;
    private static long lastClosedChat;
    private static boolean chatWasOpen;

    private CurrentChatDisplay() {
    }

    public static void register() {
        Compat.registerHud(Identifier.fromNamespaceAndPath("flawzer", "current_chat"), out -> {
            Minecraft mc = Minecraft.getInstance();
            if (!FlawzerConfig.INSTANCE.currentChatDisplay || mc.player == null || Compat.hudHidden(mc)
                || Compat.screen(mc) instanceof HudEditor) {
                return;
            }
            boolean open = Compat.screen(mc) instanceof ChatScreen;
            if (!open) {
                return;
            }
            String line = line();
            if (line == null) {
                return;
            }
            int[] at = HudElements.CURRENT_CHAT.pos(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
            HudElements.CURRENT_CHAT.draw(out, List.of(line), at[0], at[1]);
        });
    }

    /** END_CLIENT_TICK: notes when the chat box closes. */
    public static void tick(Minecraft mc) {
        boolean open = Compat.screen(mc) instanceof ChatScreen;
        if (chatWasOpen && !open) {
            lastClosedChat = System.currentTimeMillis();
        }
        chatWasOpen = open;
    }

    /** One chat line, formatting stripped. */
    public static void onChat(String line) {
        Matcher m;
        if ((m = CHANGED.matcher(line)).matches()) {
            ChatType t = ChatType.fromName(m.group("chat"));
            if (t != null) {
                update(t, null);
            }
        } else if (MOVED_TO_ALL.matcher(line).matches()) {
            update(ChatType.ALL, null);
        } else if ((m = OPEN_PRIVATE.matcher(line)).matches()) {
            privateEnd = System.currentTimeMillis() + PRIVATE_MS;
            update(ChatType.PRIVATE, m.group("player"));
        } else if ((m = PRIVATE_MESSAGE.matcher(line)).matches()) {
            // A message with the player you are talking to keeps the conversation open for another 5 minutes.
            if (current() == ChatType.PRIVATE && m.group("player").equalsIgnoreCase(privatePlayer)) {
                privateEnd = System.currentTimeMillis() + PRIVATE_MS;
            }
        }
    }

    private static void update(ChatType type, String player) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!type.name().equals(c.currentChat)) {
            c.currentChat = type.name();
            FlawzerConfig.save();
        }
        privatePlayer = player;
    }

    private static ChatType current() {
        try {
            String s = FlawzerConfig.INSTANCE.currentChat;
            return s == null || s.isEmpty() ? null : ChatType.valueOf(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The display's text now, or null while the chat is not known yet. */
    public static String line() {
        ChatType chat = current();
        if (chat == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder("§aChat: ");
        if (chat == ChatType.PRIVATE) {
            sb.append(privatePlayer != null ? "§6" + privatePlayer : "§cUnknown");
            long left = privateEnd - System.currentTimeMillis();
            sb.append(left <= 0 ? " §c(EXPIRED)" : " §b" + time(left));
            return sb.toString();
        }
        sb.append(chat.displayName);
        if (chat == ChatType.PARTY) {
            int n = PartyTracker.members().size();
            sb.append(n == 0 ? " §c(NOT IN PARTY)" : " §a(" + (n + 1) + " members)");
        }
        return sb.toString();
    }

    private static String time(long ms) {
        long s = (ms + 999) / 1000;
        return s >= 60 ? (s / 60) + "m " + (s % 60) + "s" : s + "s";
    }
}
