package dev.flawzer.addons.feature.misc;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.gui.HudEditor;
import dev.flawzer.addons.util.SkyblockState;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/**
 * SkyHanni's Quiver tab: the Quiver Display (your selected arrow and how many are left), the low quiver
 * notification and the reminder after a Dungeons or Kuudra run. Read only from what Hypixel already shows you: the
 * arrow item in your inventory ("Active Arrow" / "Arrows Remaining" lines), the Quiver menu when you open it, and the
 * quiver chat lines. It only draws, writes to your own chat and plays a sound: it never sends anything.
 */
public final class Quiver {
    public static final String NONE = "None";
    public static final String FLINT = "Flint Arrow";

    private static final Pattern ACTIVE_ARROW = Pattern.compile("^Active Arrow: (?<type>.*) \\((?<amount>[\\d,]+)\\)$");
    private static final Pattern ARROWS_REMAINING = Pattern.compile("^Arrows Remaining: (?<amount>[\\d,]+)$");
    private static final Pattern SELECT = Pattern.compile("^You set your selected arrow type to (?<arrow>.+)!$");
    private static final Pattern FILL_UP_JAX = Pattern.compile(
        "^Jax forged (?<type>.+?) x(?<amount>[\\d,]+)(?: for (?<coins>[\\d,]+) Coins)?!$");
    private static final Pattern FILL_UP = Pattern.compile("^You filled your quiver with (?<amount>[\\d,]+) extra arrows!$");
    private static final Pattern ADDED = Pattern.compile("^You've added (?<type>.+) x(?<amount>[\\d,]+) to your quiver!$");
    private static final Pattern CLEARED = Pattern.compile("^(?:Cleared your quiver!|Your quiver is now completely empty!)$");
    private static final Pattern RAN_OUT = Pattern.compile("^QUIVER! You have run out of (?<type>.+)s!$");
    private static final Pattern RESET = Pattern.compile("^Your favorite arrow has been reset!$");
    /** The rarity line of an arrow ("COMMON ARROW"). */
    private static final Pattern ARROW_RARITY = Pattern.compile(
        ".*\\b(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|SPECIAL) ARROW\\b.*");
    /** The rarity line of a bow ("LEGENDARY DUNGEON BOW", "EPIC SHORTBOW"). */
    private static final Pattern BOW_RARITY = Pattern.compile(
        ".*\\b(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|SPECIAL) (?:DUNGEON )?(?:SHORT)?BOW\\b.*");
    /** Items Hypixel draws as bows that do not shoot arrows. */
    private static final Pattern FAKE_BOWS = Pattern.compile("BOSS_SPIRIT_BOW|CRYPT_BOW");
    private static final String SKELETON_MASTER_CHESTPLATE = "SKELETON_MASTER_CHESTPLATE";
    private static final long LOW_REMINDER_MS = 30_000L;

    private static boolean holdingBow;
    private static boolean bowInInventory;
    private static boolean wearingSkeletonMaster;
    private static long lastLowReminder;
    private static int scanTick;
    private static int quiverMenuTicks;
    /** Arrow types used in this Dungeons or Kuudra run. */
    private static final Set<String> USED_IN_RUN = new LinkedHashSet<>();
    private static boolean inRun;
    /** Plings still to play (SkyHanni plays 30, 100 ms apart) and the tick of the last. */
    private static int plingsLeft;
    private static Object lastLevel;
    /** For the playtest: the last chat line it wrote, and how many plings it played. */
    private static String lastAlert = "";
    private static int plingsPlayed;

    private Quiver() {
    }

    public static void register() {
        Compat.registerHud(Identifier.fromNamespaceAndPath("flawzer", "quiver_display"), out -> {
            Minecraft mc = Minecraft.getInstance();
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            if (!c.quiverDisplay || mc.player == null || Compat.hudHidden(mc) || Compat.screen(mc) instanceof HudEditor
                || !SkyblockState.isOnSkyblock()) {
                return;
            }
            boolean show = switch (whenToShow()) {
                case "ALWAYS" -> true;
                case "ONLY_BOW_INVENTORY" -> bowInInventory;
                default -> holdingBow;
            };
            if (!show) {
                return;
            }
            int[] at = HudElements.QUIVER.pos(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
            HudElements.QUIVER.draw(out, List.of(displayText()), at[0], at[1]);
        });
    }

    /** The When to show setting: ALWAYS, ONLY_BOW_INVENTORY or ONLY_BOW_HAND. */
    public static String whenToShow() {
        String s = FlawzerConfig.INSTANCE.quiverWhenToShow;
        return s == null ? "ONLY_BOW_HAND" : s;
    }

    public static String whenToShowLabel() {
        return switch (whenToShow()) {
            case "ALWAYS" -> "Always";
            case "ONLY_BOW_INVENTORY" -> "Bow in inventory";
            default -> "Bow in hand";
        };
    }

    public static void cycleWhenToShow() {
        FlawzerConfig.INSTANCE.quiverWhenToShow = switch (whenToShow()) {
            case "ALWAYS" -> "ONLY_BOW_INVENTORY";
            case "ONLY_BOW_INVENTORY" -> "ONLY_BOW_HAND";
            default -> "ALWAYS";
        };
        FlawzerConfig.save();
    }

    /** "§fFlint Arrows §b1,234x": the name, then the amount on its right (none while you wear the Skeleton Master Chestplate). */
    public static String displayText() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        String arrow = currentArrow();
        int amount = currentAmount();
        String colour = c.quiverArrowColour == null || c.quiverArrowColour.isEmpty() ? "§f" : c.quiverArrowColour;
        StringBuilder sb = new StringBuilder();
        sb.append(colour).append(arrow.equals(NONE) ? arrow : pluralize(amount, arrow));
        if (!wearingSkeletonMaster) {
            sb.append(" §b").append(String.format(Locale.ROOT, "%,d", amount)).append("x");
        }
        return sb.toString();
    }

    private static String pluralize(int amount, String word) {
        return amount == 1 ? word : word + "s";
    }

    public static String currentArrow() {
        String a = FlawzerConfig.INSTANCE.quiverArrow;
        return a == null || a.isEmpty() ? NONE : a;
    }

    public static int currentAmount() {
        return amountOf(currentArrow());
    }

    public static int amountOf(String arrow) {
        return FlawzerConfig.INSTANCE.quiverAmounts.getOrDefault(arrow, 0);
    }

    // ------------------------------------------------------------------------------------------------ tracking

    /** END_CLIENT_TICK. */
    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            // A new world: any run is over (its end line may not have come).
            USED_IN_RUN.clear();
            inRun = false;
        }
        if (plingsLeft > 0 && (scanTick & 1) == 0) {
            plingsLeft--;
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.0F));
            plingsPlayed++;
        }
        scanTick++;
        if (p == null) {
            return;
        }
        if (Compat.screen(mc) instanceof AbstractContainerScreen<?> screen
            && screen.getTitle().getString().trim().equals("Quiver")) {
            readQuiverMenu(screen, p);
        } else {
            quiverMenuTicks = 0;
        }
        if (scanTick % 5 != 0) {
            return;
        }
        var inv = p.getInventory();
        ItemStack held = p.getMainHandItem();
        holdingBow = isBow(held);
        boolean anyBow = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            anyBow |= isBow(stack);
            readArrowLines(stack);
        }
        bowInInventory = anyBow;
        wearingSkeletonMaster = SKELETON_MASTER_CHESTPLATE.equals(id(p.getItemBySlot(EquipmentSlot.CHEST)));
    }

    /** An item's "Active Arrow" line, or the quiver arrow item's "Arrows Remaining" line. */
    private static void readArrowLines(ItemStack stack) {
        List<Component> lore = lore(stack);
        if (lore.isEmpty()) {
            return;
        }
        for (Component line : lore) {
            String text = strip(line);
            Matcher m = ACTIVE_ARROW.matcher(text);
            if (m.matches()) {
                String type = m.group("type").trim();
                setCurrent(type, colourOf(line, type), parse(m.group("amount")));
                return;
            }
        }
        if (stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().contains("quiver_arrow")) {
            for (Component line : lore) {
                Matcher m = ARROWS_REMAINING.matcher(strip(line));
                if (m.matches()) {
                    Component name = stack.getHoverName();
                    String type = strip(name).trim();
                    setCurrent(type, colourOf(name, type), parse(m.group("amount")));
                    return;
                }
            }
        }
    }

    /** The Quiver menu: every arrow in it, counted (after it had 10 ticks to fill, so an empty quiver reads as 0). */
    private static void readQuiverMenu(AbstractContainerScreen<?> screen, LocalPlayer p) {
        quiverMenuTicks++;
        Map<String, Integer> counts = new HashMap<>();
        for (Slot slot : screen.getMenu().slots) {
            if (slot.container == p.getInventory()) {
                continue;
            }
            ItemStack stack = slot.getItem();
            if (stack.isEmpty() || !isArrow(stack)) {
                continue;
            }
            counts.merge(strip(stack.getHoverName()).trim(), stack.getCount(), Integer::sum);
        }
        if (counts.isEmpty() && quiverMenuTicks < 10) {
            return;
        }
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        if (!counts.equals(c.quiverAmounts)) {
            c.quiverAmounts.clear();
            c.quiverAmounts.putAll(counts);
            FlawzerConfig.save();
            afterUpdate();
        }
    }

    /** One chat line, with its formatting (for the arrow's colour). */
    public static void onChat(Component message) {
        String line = strip(message).trim();
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        Matcher m;
        if (line.equals("> EXTRA STATS <") || line.contains("> EXTRA STATS <") || line.equals("KUUDRA DOWN!")) {
            runEnded();
            return;
        }
        if ((m = SELECT.matcher(line)).matches()) {
            String type = m.group("arrow").trim();
            setCurrent(type, colourOf(message, type), amountOf(type));
        } else if ((m = FILL_UP_JAX.matcher(line)).matches()) {
            add(m.group("type").trim(), parse(m.group("amount")));
        } else if ((m = FILL_UP.matcher(line)).matches()) {
            add(FLINT, parse(m.group("amount")));
        } else if ((m = ADDED.matcher(line)).matches()) {
            add(m.group("type").trim(), parse(m.group("amount")));
        } else if (CLEARED.matcher(line).matches()) {
            c.quiverAmounts.clear();
            c.quiverArrow = NONE;
            c.quiverArrowColour = "§f";
            FlawzerConfig.save();
            afterUpdate();
        } else if ((m = RAN_OUT.matcher(line)).matches()) {
            c.quiverAmounts.put(m.group("type").trim(), 0);
            FlawzerConfig.save();
            afterUpdate();
        } else if (RESET.matcher(line).matches()) {
            setCurrent(FLINT, "§f", amountOf(FLINT));
        }
    }

    private static void add(String type, int amount) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        c.quiverAmounts.merge(type, amount, Integer::sum);
        if (currentArrow().equals(NONE)) {
            c.quiverArrow = type;
        }
        FlawzerConfig.save();
        afterUpdate();
    }

    private static void setCurrent(String type, String colour, int amount) {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        boolean changed = !type.equals(c.quiverArrow) || amountOf(type) != amount
            || (colour != null && !colour.equals(c.quiverArrowColour));
        if (!changed) {
            return;
        }
        c.quiverArrow = type;
        if (colour != null) {
            c.quiverArrowColour = colour;
        }
        c.quiverAmounts.put(type, amount);
        FlawzerConfig.save();
        afterUpdate();
    }

    /** The quiver changed: track the arrow for the run reminder, and warn when it is low. */
    private static void afterUpdate() {
        String arrow = currentArrow();
        if (arrow.equals(NONE)) {
            return;
        }
        if (inInstance()) {
            USED_IN_RUN.add(arrow);
        }
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        int amount = currentAmount();
        if (c.lowQuiverNotification && amount <= c.lowQuiverAmount && !wearingSkeletonMaster) {
            long now = System.currentTimeMillis();
            if (now - lastLowReminder >= LOW_REMINDER_MS) {
                lastLowReminder = now;
                title("§cLow on arrows!");
                chat("Low on arrows §e(" + String.format(Locale.ROOT, "%,d", amount) + " left)");
            }
        }
    }

    private static boolean inInstance() {
        inRun |= SkyblockState.isInDungeon() || SkyblockState.getSidebar().stream().anyMatch(l -> l.contains("Kuudra's Hollow"));
        return inRun;
    }

    /** A Dungeons or Kuudra run ended: say which arrows used in it are low. */
    private static void runEnded() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        StringBuilder low = new StringBuilder();
        for (String arrow : USED_IN_RUN) {
            if (amountOf(arrow) <= c.lowQuiverAmount) {
                if (!low.isEmpty()) {
                    low.append("§e, ");
                }
                low.append(arrow.equals(c.quiverArrow) ? c.quiverArrowColour : "§f").append(arrow);
            }
        }
        USED_IN_RUN.clear();
        inRun = false;
        if (low.isEmpty() || !c.reminderAfterRun || wearingSkeletonMaster) {
            return;
        }
        String list = low.toString();
        Minecraft.getInstance().execute(() -> {
            title("§cLow on arrows!");
            chat("Low on " + list + "§e!");
            plingsLeft = 30;
        });
    }

    private static void title(String text) {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.hud.setTimes(5, 40, 10);
        mc.gui.hud.setTitle(Component.literal(text));
    }

    public static String lastAlert() {
        return lastAlert;
    }

    public static int plingsPlayed() {
        return plingsPlayed;
    }

    /** Lets the next low quiver notification come at once (the playtest; it is otherwise once per 30 s). */
    public static void resetReminderForTests() {
        lastLowReminder = 0;
    }

    private static void chat(String text) {
        lastAlert = text;
        Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(Component.literal("§b[FS] §e" + text));
    }

    // ------------------------------------------------------------------------------------------------ items

    private static boolean isBow(ItemStack stack) {
        if (stack.isEmpty() || FAKE_BOWS.matcher(id(stack)).matches()) {
            return false;
        }
        if (stack.is(Items.BOW)) {
            return true;
        }
        List<Component> lore = lore(stack);
        return !lore.isEmpty() && BOW_RARITY.matcher(strip(lore.getLast())).matches();
    }

    private static boolean isArrow(ItemStack stack) {
        List<Component> lore = lore(stack);
        for (int i = lore.size() - 1; i >= 0 && i >= lore.size() - 3; i--) {
            if (ARROW_RARITY.matcher(strip(lore.get(i))).matches()) {
                return true;
            }
        }
        return false;
    }

    private static String id(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getStringOr("id", "");
    }

    private static List<Component> lore(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        return lore == null ? List.of() : lore.lines();
    }

    private static String strip(Component c) {
        String s = ChatFormatting.stripFormatting(c.getString());
        return s == null ? "" : s;
    }

    /** The legacy colour code ("§a") of the part of {@code c} that says {@code text}, or null. */
    private static String colourOf(Component c, String text) {
        String[] found = {null};
        String first = text.isEmpty() ? "" : text.substring(0, 1);
        c.visit((Style style, String part) -> {
            if (found[0] == null && !part.isBlank() && (text.startsWith(part.trim()) || part.contains(text)
                || part.trim().startsWith(first) && text.contains(part.trim()))) {
                TextColor colour = style.getColor();
                if (colour != null) {
                    for (ChatFormatting f : ChatFormatting.values()) {
                        if (colour.equals(TextColor.fromLegacyFormat(f))) {
                            // toString() is the legacy code, "§a".
                            found[0] = f.toString();
                            break;
                        }
                    }
                }
            }
            return java.util.Optional.empty();
        }, Style.EMPTY);
        if (found[0] == null) {
            // Legacy codes inside the text itself.
            String raw = c.getString();
            int at = raw.indexOf(text);
            if (at >= 2 && raw.charAt(at - 2) == '§') {
                found[0] = raw.substring(at - 2, at);
            }
        }
        return found[0];
    }

    private static int parse(String digits) {
        try {
            return Integer.parseInt(digits.replace(",", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
