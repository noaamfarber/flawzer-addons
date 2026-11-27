package dev.flawzer.addons.gui;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.gui.GuiOptions.Buttons;
import dev.flawzer.addons.gui.GuiOptions.Category;
import dev.flawzer.addons.gui.GuiOptions.RingSetRow;
import dev.flawzer.addons.gui.GuiOptions.NewSetRow;
import dev.flawzer.addons.gui.GuiOptions.SetManageRow;
import dev.flawzer.addons.gui.GuiOptions.ColorPicker;
import dev.flawzer.addons.gui.GuiOptions.Feature;
import dev.flawzer.addons.gui.GuiOptions.Option;
import dev.flawzer.addons.gui.GuiOptions.Slider;
import dev.flawzer.addons.gui.GuiOptions.Toggle;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleToIntFunction;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/**
 * The FSM menu. Categories in a sidebar on the left; on the right, every feature of the selected category as
 * a card with its switch and, under it, all of its options. Right-clicking a card folds its options away, and
 * right-clicking it again brings them back; folded cards are remembered in the config. Opened with {@code /fs}
 * or the menu key (Right Shift).
 *
 * <p>Text uses the bundled Onest font through vanilla's TrueType support. Minecraft samples font atlases without
 * smoothing, so the font is defined once per GUI scale ({@code assets/flawzer/font/<size>_<scale>.json}) and each
 * glyph is rasterised at exactly the resolution it is drawn at: one glyph pixel per screen pixel, anti-aliased.
 *
 * <p>Shapes are drawn in physical pixels (the pose is scaled down by the GUI scale), so corners and knobs stay round
 * at any GUI scale. Layout and hit areas are rebuilt every frame.
 */
public class FlawzerGui extends Screen {
    private static final int BG = 0xFF101115;
    private static final int SIDEBAR = 0xFF0B0C0F;
    private static final int SURFACE = 0xFF16181D;
    private static final int SURFACE_HOVER = 0xFF1C1F26;
    private static final int SELECTED = 0xFF1F2231;
    private static final int BORDER = 0xFF24272F;
    private static final int TEXT = 0xFFF1F2F6;
    private static final int SUB = 0xFFC3C7D1;
    private static final int MUTED = 0xFF8A90A0;
    private static final int FAINT = 0xFF555B69;
    private static final int ACCENT = 0xFF8B7CFF;
    private static final int ACCENT_TOP = 0xFFA79BFF;
    private static final int TRACK = 0xFF2A2D36;

    static final String BODY = "body";
    static final String SMALL = "small";
    static final String TITLE = "title";

    // Layout, in GUI pixels. Public so the playtest can find things on screen.
    public static final int SIDEBAR_W = 118;
    /** First category row, below the window's top edge. */
    public static final int CAT_TOP = 12;
    public static final int CAT_H = 24;
    public static final int CAT_GAP = 3;
    /** Height of the category title above the cards. */
    public static final int PANE_HEADER_H = 34;
    /** Space between the cards and the pane's sides. */
    public static final int CONTENT_PAD = 10;
    /** Space between the cards' view and the window's bottom edge. */
    public static final int CONTENT_BOTTOM = 10;
    /** Space above the first card and below the last one, inside the scrolling view. */
    public static final int CONTENT_TOP = 4;
    public static final int CONTENT_END = 8;
    public static final int CARD_GAP = 6;
    /** Option rows' inset from the card's sides. */
    public static final int CARD_PAD = 10;
    /** Space under a card's last option. */
    public static final int CARD_BOTTOM = 4;
    public static final int TOGGLE_H = 26;
    public static final int SLIDER_H = 36;
    /** Where a slider's knob sits, from the top of its row. */
    public static final int SLIDER_KNOB_Y = 29;
    /** A colour picker with its hue and shade bars open, and folded (swatch and presets only). */
    public static final int COLOR_H = 60;
    public static final int COLOR_H_FOLDED = 39;
    /** Where the preset row starts in a colour picker, folded and open. */
    public static final int PRESET_Y_FOLDED = 25;
    public static final int PRESET_Y_OPEN = 46;
    /** In an open colour picker: the middle of the hue bar and of the shade bar; and the swatch's middle. */
    public static final int HUE_Y = 27;
    public static final int SHADE_Y = 37;
    public static final int SWATCH_Y = 9;
    /** Switches and swatches: width and height. */
    public static final int SWITCH_W = 18;
    /** Mouse buttons as this Minecraft version numbers them (26.3 counts from 1: left 1, right 3). */
    private static final int LEFT = com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
    private static final int RIGHT = com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;
    public static final int SEARCH_W = 124;
    public static final int SEARCH_H = 16;
    public static final int SWITCH_H = 10;
    /** Colour bars are drawn in segments this many GUI pixels wide (not one fill per screen pixel). */
    private static final int STRIP_SEGMENT = 3;
    /** Colour picker presets: ZACA's orange, then Minecraft's red, yellow, green, aqua, blue, pink and white. */
    static final int[] PRESETS = {0xFFAA00, 0xFF5555, 0xFFFF55, 0x55FF55, 0x55FFFF, 0x5555FF, 0xFF55FF, 0xFFFFFF};
    public static final int PRESET_SIZE = 10;
    public static final int PRESET_STEP = 14;
    private static final long OPEN_NANOS = 180_000_000L;

    /** Remembered between openings. */
    private static int lastCategory;
    /**
     * Where each card header (by feature name) and option row (by option name) was drawn on the last frame, top edge in
     * GUI pixels. Drawing bookkeeping only, for the playtest to find things on screen.
     */
    private static Map<String, Integer> ROW_TOPS = new java.util.HashMap<>();
    /** The last finished frame's row tops (a hidden row is not in it). */
    private static volatile Map<String, Integer> lastRowTops = Map.of();

    /** The top of the card header or option row named {@code name} on the last frame, or -1 (also when hidden). */
    public static int rowTop(String name) {
        return lastRowTops.getOrDefault(name, -1);
    }

    /** Where the small buttons were drawn this frame, by "row name|label": {x1, y1, x2, y2} in menu pixels. */
    private static Map<String, int[]> BUTTONS = new java.util.HashMap<>();
    private static volatile Map<String, int[]> lastButtons = Map.of();

    /** The button {@code label} on the row {@code row} on the last frame, or null. Bookkeeping only, for the playtest. */
    public static int[] buttonBox(String row, String label) {
        return lastButtons.get(row + "|" + label);
    }

    /** The hover pop-out drawn on the last frame, or null. Bookkeeping only, for the playtest. */
    private static volatile String shownTooltip;

    public static String shownTooltip() {
        return shownTooltip;
    }

    private record Hit(double x1, double y1, double x2, double y2, int button, Runnable click, DoubleConsumer drag) {
        boolean contains(double x, double y) {
            return x >= x1 && x < x2 && y >= y1 && y < y2;
        }
    }

    private final Screen parent;
    private final List<Category> categories;
    /** The small one-card menu of /fs blocks edit: no sidebar, a narrower window, and it does not touch lastCategory. */
    private final boolean editor;
    private final List<Hit> hits = new ArrayList<>();
    private final Map<Object, Float> anim = new IdentityHashMap<>();
    /** Each colour picker's hue, kept while its colour is white, grey or black (which have none). */
    private final Map<Object, Float> hues = new IdentityHashMap<>();
    /** Colour pickers whose bars are open; the rest show only their swatch and presets. */
    private final java.util.Set<Object> openPickers = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private int category = lastCategory;
    /** The menu size in use (changed only when no slider is being dragged), and the drawing scale it gives. */
    private double appliedSize = -1;
    private double ratio = 1;
    /** The last frame's drawing scale (1 = normal size). Bookkeeping only, for the playtest. */
    private static volatile double lastRatio = 1;
    /** The search box: what is typed, and whether it has the keyboard. Non-empty: results from every category. */
    private String query = "";
    private boolean searchFocused;
    /** Where the search text cursor is, and the other end of the selection (the same: nothing selected). */
    private int cursor;
    private int anchor;
    private double scroll;
    private double scrollTarget;
    /** A card to bring to the top when the menu opens (right-click in /fs hud), or null. */
    private String focusFeature;
    private double maxScroll;
    private DoubleConsumer dragging;
    private long openedAt;
    private long lastFrame;
    private float frameSeconds;
    /** The whole of a cut-off description the mouse is on, popped out on top of the menu this frame. */
    private String tooltip;
    /** Fade-in multiplier applied to every colour this frame. */
    private float alpha = 1f;
    /** GUI scale: physical pixels per GUI pixel. */
    private int k = 1;
    /** Hit areas outside this vertical band are dropped (the scrolling cards). */
    private double clipTop = Double.NEGATIVE_INFINITY;
    private double clipBottom = Double.POSITIVE_INFINITY;

    public FlawzerGui(Screen parent) {
        this(parent, GuiOptions.categories(), false);
    }

    private int focusOffset = -1;

    /** The menu opened on the category holding the card {@code feature}, scrolled to it and unfolded. */
    public static FlawzerGui openAt(Screen parent, String feature) {
        FlawzerGui gui = new FlawzerGui(parent);
        for (int i = 0; i < gui.categories.size(); i++) {
            for (Feature f : gui.categories.get(i).features()) {
                if (f.name().equals(feature)) {
                    gui.category = i;
                    gui.focusFeature = feature;
                    FlawzerConfig.INSTANCE.collapsedFeatures.remove(feature);
                }
            }
        }
        return gui;
    }

    /** The category shown (the playtest). */
    public String categoryName() {
        return this.categories.get(this.category).name();
    }

    private FlawzerGui(Screen parent, List<Category> categories, boolean editor) {
        super(Component.literal("FSM"));
        this.parent = parent;
        this.categories = categories;
        this.editor = editor;
        this.category = editor ? 0 : Mth.clamp(this.category, 0, this.categories.size() - 1);
    }

    /**
     * {@code /fs blocks edit}: one card for one highlighted block. Its switch turns the block on or off (off: kept in the
     * list, but not highlighted, mined or swapped for), then its auto swap and its colour.
     */
    public static FlawzerGui blockEditor(dev.flawzer.addons.feature.dungeons.DungeonBreaker.Block b) {
        Feature card = new Feature(String.format(java.util.Locale.ROOT, "Block %d %d %d", b.x, b.y, b.z),
            "On: highlighted and mined by the Dungeon Breaker. Off: kept, but left alone",
            () -> b.enabled, v -> b.enabled = v, List.of(
                new Toggle("Auto swap", "Swaps to the Dungeonbreaker when you look at this block",
                    () -> b.swap, v -> b.swap = v),
                new Toggle("Through walls", "This block's highlight shows through other blocks",
                    () -> b.throughWalls, v -> b.throughWalls = v),
                new ColorPicker("Colour", "This block's highlight colour",
                    () -> b.color, v -> b.color = v & 0xFFFFFF)));
        return new FlawzerGui(null, List.of(new Category("Edit block", List.of(card))), true);
    }

    /** The ring set manager: one card listing every set, in a window bigger than the block editor's. */
    public static FlawzerGui ringSetManager(Screen parent) {
        FlawzerGui gui = new FlawzerGui(parent, GuiOptions.ringSetManager(), true);
        gui.editorW = 420;
        gui.editorH = 280;
        return gui;
    }

    /** The one-card window's size (the block editor's by default). */
    private int editorW = 320;
    private int editorH = 200;
    /** The row being typed into: NEW_SET, or the set being renamed; null when none. */
    private static final String NEW_SET = "\u0000new";
    private String editKey;
    private String editText = "";
    /** The set whose Delete was clicked once (a second click deletes it), and when. */
    private String deleteArmed;
    private long deleteArmedAt;

    /** The one-card window's bounds for this menu: {x, y, w, h}. */
    private int[] editorBounds(int screenW, int screenH) {
        int w = Math.min(screenW - 24, this.editorW);
        int h = Math.min(screenH - 24, this.editorH);
        return new int[]{(screenW - w) / 2, (screenH - h) / 2, w, h};
    }

    /** The block editor's window bounds: {x, y, w, h}. */
    public static int[] editorWindow(int screenW, int screenH) {
        int w = Math.min(screenW - 24, 320);
        int h = Math.min(screenH - 24, 200);
        return new int[]{(screenW - w) / 2, (screenH - h) / 2, w, h};
    }

    @Override
    protected void init() {
        if (this.openedAt == 0L) {
            this.openedAt = System.nanoTime();
        }
        if (!this.editor || this.editorW > 320) {
            // Typing anywhere in the menu searches, and the ring set manager's name box takes typing: ask for typed
            // text (26.2+ send none otherwise).
            Compat.textInput(this.minecraft, this, true);
        }
    }

    @Override
    public void removed() {
        if (!this.editor || this.editorW > 320) {
            Compat.textInput(this.minecraft, this, false);
        }
        super.removed();
    }

    /** Window bounds for the current screen size: {x, y, w, h}. */
    public static int[] window(int screenW, int screenH) {
        int w = Math.min(screenW - 24, 640);
        int h = Math.min(screenH - 24, 380);
        return new int[]{(screenW - w) / 2, (screenH - h) / 2, w, h};
    }

    /** The search box: {x1, y1, x2, y2} for a window {x, y, w, h}. */
    public static int[] searchBox(int[] win) {
        int right = win[0] + win[2];
        return new int[]{right - 34 - SEARCH_W, win[1] + 10, right - 34, win[1] + 10 + SEARCH_H};
    }

    /** What the search box holds right now (the playtest reads it). */
    public String query() {
        return this.query;
    }

    /** The menu's drawing scale on the last frame: screen GUI pixels per menu pixel (1 = normal). */
    public static double lastRatio() {
        return lastRatio;
    }

    /** Top of category row {@code index} in the sidebar, for a window whose top is {@code winY}. */
    public static int categoryY(int winY, int index) {
        return winY + CAT_TOP + index * (CAT_H + CAT_GAP);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        this.frameSeconds = this.lastFrame == 0L ? 0f : Math.min(0.1f, (now - this.lastFrame) / 1e9f);
        this.lastFrame = now;
        int guiScale = Math.max(1, this.minecraft.getWindow().getGuiScale());
        // Menu size: drawn at exactly the size set (any percent). The font is the one made for the nearest whole number
        // of screen pixels per menu pixel, so text stays as sharp as it can. Kept while a slider is dragged, so the
        // menu does not move under the mouse.
        if (this.dragging == null || this.appliedSize < 0) {
            FlawzerConfig c = FlawzerConfig.INSTANCE;
            this.appliedSize = c.menuSizeOn ? Mth.clamp(c.menuSize, 50, 200) / 100.0 : 1.0;
        }
        this.k = Mth.clamp((int) Math.round(guiScale * this.appliedSize), 1, 8);
        this.ratio = this.appliedSize;
        lastRatio = this.ratio;
        int screenW = (int) (this.width / this.ratio);
        int screenH = (int) (this.height / this.ratio);
        mouseX = (int) (mouseX / this.ratio);
        mouseY = (int) (mouseY / this.ratio);
        this.hits.clear();
        this.tooltip = null;
        ROW_TOPS = new java.util.HashMap<>();
        BUTTONS = new java.util.HashMap<>();

        float open = Mth.clamp((now - this.openedAt) / (float) OPEN_NANOS, 0f, 1f);
        float eased = 1f - (1f - open) * (1f - open) * (1f - open);
        this.alpha = eased;

        int[] win = this.editor ? this.editorBounds(screenW, screenH) : window(screenW, screenH);
        int x = win[0];
        int y = win[1];
        int w = win[2];
        int h = win[3];

        float scale = 0.96f + 0.04f * eased;
        g.pose().pushMatrix();
        g.pose().scale((float) this.ratio, (float) this.ratio);
        g.pose().translate(screenW / 2f, screenH / 2f);
        g.pose().scale(scale, scale);
        g.pose().translate(-screenW / 2f, -screenH / 2f);

        // Window: a border, the sidebar's darker shade, and the pane on the right with its left corners squared off.
        round(g, x, y, x + w, y + h, 10, BORDER);
        int px;
        if (this.editor) {
            // One card: the pane alone, no sidebar.
            px = x;
            roundPx(g, x * k + 1, y * k + 1, (x + w) * k - 1, (y + h) * k - 1, 10 * k - 1, BG);
        } else {
            roundPx(g, x * k + 1, y * k + 1, (x + w) * k - 1, (y + h) * k - 1, 10 * k - 1, SIDEBAR);
            px = x + SIDEBAR_W;
            roundPx(g, px * k, y * k + 1, (x + w) * k - 1, (y + h) * k - 1, 10 * k - 1, BG);
            rect(g, px, y + 1f / k, px + 12, y + h - 1f / k, BG);
            rect(g, px, y + 1f / k, px + 1f / k, y + h - 1f / k, BORDER);
            drawSidebar(g, x, y, h, mouseX, mouseY);
        }
        drawPane(g, this.categories.get(this.category), px, y, x + w, y + h, mouseX, mouseY);
        shownTooltip = this.dragging == null ? this.tooltip : null;
        lastRowTops = Map.copyOf(ROW_TOPS);
        lastButtons = Map.copyOf(BUTTONS);
        if (this.tooltip != null && this.dragging == null) {
            drawTooltip(g, this.tooltip, mouseX, mouseY, x + w);
        }

        g.pose().popMatrix();
    }

    // ------------------------------------------------------------------------------------------------ parts

    private void drawSidebar(GuiGraphicsExtractor g, int x, int y, int h, int mouseX, int mouseY) {
        int rx1 = x + 8;
        int rx2 = x + SIDEBAR_W - 8;
        // A pill that slides to the selected category, with the accent bar on its left.
        float pill = animate("category", categoryY(y, this.category), 18f);
        round(g, rx1, pill, rx2, pill + CAT_H, 7, SELECTED);
        round(g, rx1, pill + 7, rx1 + 2.5f, pill + CAT_H - 7, 1.25f, ACCENT);
        for (int i = 0; i < this.categories.size(); i++) {
            Category cat = this.categories.get(i);
            int ry = categoryY(y, i);
            boolean selected = i == this.category;
            boolean hover = in(mouseX, mouseY, rx1, ry, rx2, ry + CAT_H);
            if (hover && !selected) {
                round(g, rx1, ry, rx2, ry + CAT_H, 7, SURFACE_HOVER);
            }
            text(g, cat.name(), BODY, rx1 + 11, ry + 8, selected ? TEXT : hover ? SUB : MUTED);
            int on = 0;
            for (Feature f : cat.features()) {
                if (f.enabled().getAsBoolean()) {
                    on++;
                }
            }
            String count = on + "/" + cat.features().size();
            text(g, count, SMALL, rx2 - 9 - width(count, SMALL), ry + 9, on > 0 ? ACCENT_TOP : FAINT);
            int index = i;
            hit(rx1, ry, rx2, ry + CAT_H, -1, () -> {
                if (!this.query.isEmpty()) {
                    this.setQuery("", 0);
                    this.searchFocused = false;
                    this.scroll = 0;
                    this.scrollTarget = 0;
                }
                if (this.category != index) {
                    this.category = index;
                    this.scroll = 0;
                    this.scrollTarget = 0;
                }
            });
        }

        text(g, "/fs  ·  Right Shift", SMALL, rx1 + 4, y + h - 30, FAINT);
        String version = FabricLoader.getInstance().getModContainer("flawzer")
            .map(m -> "v" + m.getMetadata().getVersion().getFriendlyString()).orElse("");
        text(g, ellipsize(version, SMALL, rx2 - rx1 - 4), SMALL, rx1 + 4, y + h - 18, FAINT);
    }

    private void drawPane(GuiGraphicsExtractor g, Category cat, int px, int top, int right, int bottom,
                          int mouseX, int mouseY) {
        boolean searching = !this.editor && !this.query.isBlank();
        text(g, searching ? "Search" : cat.name(), TITLE, px + CONTENT_PAD + 4, top + 12, TEXT);
        if (!this.editor) {
            drawSearchBox(g, right, top, mouseX, mouseY);
        }

        // Close.
        int cx = right - 26;
        int cy = top + 15;
        boolean closeHover = in(mouseX, mouseY, cx - 3, cy - 3, cx + 13, cy + 13);
        if (closeHover) {
            round(g, cx - 3, cy - 3, cx + 13, cy + 13, 4, SURFACE_HOVER);
        }
        line(g, cx + 2, cy + 2, cx + 8, cy + 8, closeHover ? TEXT : MUTED);
        line(g, cx + 8, cy + 2, cx + 2, cy + 8, closeHover ? TEXT : MUTED);
        hit(cx - 3, cy - 3, cx + 13, cy + 13, -1, this::onClose);

        int viewTop = top + PANE_HEADER_H;
        int viewBottom = bottom - CONTENT_BOTTOM;
        int x1 = px + CONTENT_PAD;
        int x2 = right - CONTENT_PAD;

        // Smooth scrolling toward the wheel's target.
        this.scroll += (this.scrollTarget - this.scroll) * Math.min(1f, this.frameSeconds * 16f);
        g.enableScissor(px + 1, viewTop, right - 1, viewBottom);
        this.clipTop = viewTop;
        this.clipBottom = viewBottom;
        int cardY = viewTop + CONTENT_TOP - (int) Math.round(this.scroll);
        if (searching) {
            // Every category: a small heading, then its matching cards.
            int shown = 0;
            for (Category c : this.categories) {
                List<Feature> found = matches(c, this.query);
                if (found.isEmpty()) {
                    continue;
                }
                text(g, c.name(), SMALL, x1 + 4, cardY + 3, MUTED);
                cardY += SEARCH_HEADING_H;
                for (Feature feature : found) {
                    cardY += drawCard(g, feature, x1, cardY, x2, mouseX, mouseY) + CARD_GAP;
                    shown++;
                }
            }
            if (shown == 0) {
                text(g, "Nothing matches \"" + ellipsize(this.query, BODY, x2 - x1 - 120) + "\"", BODY, x1 + 4,
                    cardY + 6, MUTED);
                cardY += 24;
            }
            lastResults = shown;
        } else {
            int focusAt = -1;
            for (Feature feature : cat.features()) {
                if (feature.name().equals(this.focusFeature)) {
                    focusAt = cardY + (int) Math.round(this.scroll) - (viewTop + CONTENT_TOP);
                }
                cardY += drawCard(g, feature, x1, cardY, x2, mouseX, mouseY) + CARD_GAP;
            }
            this.focusOffset = focusAt;
        }
        this.clipTop = Double.NEGATIVE_INFINITY;
        this.clipBottom = Double.POSITIVE_INFINITY;
        g.disableScissor();

        double content = cardY - CARD_GAP + CONTENT_END + Math.round(this.scroll) - viewTop;
        double view = viewBottom - viewTop;
        this.maxScroll = Math.max(0, content - view);
        if (this.focusFeature != null && this.focusOffset >= 0) {
            // Opened on a card: scroll straight to it.
            this.scrollTarget = this.scroll = Mth.clamp(this.focusOffset, 0, this.maxScroll);
            this.focusFeature = null;
        }
        this.scrollTarget = Mth.clamp(this.scrollTarget, 0, this.maxScroll);
        if (this.maxScroll > 0) {
            double barH = Math.max(16, view * view / content);
            double barY = viewTop + 2 + (view - 4 - barH) * (this.scroll / this.maxScroll);
            round(g, right - 7, (float) barY, right - 5, (float) (barY + barH), 1, FAINT);
        }
    }

    /** Room above each category's results in a search. */
    static final int SEARCH_HEADING_H = 15;
    /** How many cards the last search frame showed (the playtest reads it). */
    private static volatile int lastResults;

    /** Cards the last search showed, or -1 when not searching. Bookkeeping only, for the playtest. */
    public static int lastResults() {
        return lastResults;
    }

    /**
     * A category's features that match {@code q} (any case): a feature whose name or description matches shows with all
     * its options; otherwise it shows if any option's name or description matches, with only those options.
     */
    static List<Feature> matches(Category c, String q) {
        String needle = q.trim().toLowerCase(java.util.Locale.ROOT);
        List<Feature> out = new ArrayList<>();
        for (Feature f : c.features()) {
            if (has(f.name(), needle) || has(f.description(), needle) || has(c.name(), needle)) {
                out.add(f);
                continue;
            }
            List<Option> opts = new ArrayList<>();
            for (Option o : f.options()) {
                if (has(o.name(), needle) || has(o.description(), needle)) {
                    opts.add(o);
                }
            }
            if (!opts.isEmpty()) {
                out.add(new Feature(f.name(), f.description(), f.enabled(), f.setEnabled(), List.copyOf(opts)));
            }
        }
        return out;
    }

    private static boolean has(String text, String needle) {
        return text.toLowerCase(java.util.Locale.ROOT).contains(needle);
    }

    /** The search box in the pane's header, left of the close button. Click it, or just start typing. */
    private void drawSearchBox(GuiGraphicsExtractor g, int right, int top, int mouseX, int mouseY) {
        int bx1 = right - 34 - SEARCH_W;
        int by1 = top + 10;
        int bx2 = right - 34;
        int by2 = by1 + SEARCH_H;
        boolean hover = in(mouseX, mouseY, bx1, by1, bx2, by2);
        framed(g, bx1, by1, bx2, by2, 5, this.searchFocused ? ACCENT : BORDER, hover && !this.searchFocused
            ? SURFACE_HOVER : SURFACE);
        // A magnifying glass.
        float gx = bx1 + 9;
        float gy = by1 + SEARCH_H / 2f - 1;
        circle(g, gx, gy, 3.2f, this.searchFocused ? SUB : MUTED);
        circle(g, gx, gy, 2.2f, hover && !this.searchFocused ? SURFACE_HOVER : SURFACE);
        line(g, gx + 2, gy + 2, gx + 4.5f, gy + 4.5f, this.searchFocused ? SUB : MUTED);
        int tx = bx1 + 17;
        int maxW = bx2 - tx - 6;
        int cur = Mth.clamp(this.cursor, 0, this.query.length());
        if (this.query.isEmpty()) {
            text(g, "Search", SMALL, tx, by1 + 5, FAINT);
        } else {
            // The part that fits, scrolled so the cursor stays in view.
            int start = 0;
            while (start < cur && width(this.query.substring(start), SMALL) > maxW) {
                start++;
            }
            int end = this.query.length();
            while (end > start && width(this.query.substring(start, end), SMALL) > maxW) {
                end--;
            }
            int selFrom = Mth.clamp(Math.min(this.anchor, cur), start, end);
            int selTo = Mth.clamp(Math.max(this.anchor, cur), start, end);
            if (selFrom < selTo) {
                int sx1 = tx + width(this.query.substring(start, selFrom), SMALL);
                int sx2 = tx + width(this.query.substring(start, selTo), SMALL);
                rect(g, sx1, by1 + 3, sx2 + 1, by2 - 3, (ACCENT & 0xFFFFFF) | 0x90000000);
            }
            text(g, this.query.substring(start, end), SMALL, tx, by1 + 5, TEXT);
            tx += width(this.query.substring(start, Mth.clamp(cur, start, end)), SMALL);
        }
        if (this.searchFocused && (System.nanoTime() / 500_000_000L) % 2 == 0) {
            rect(g, tx + 1, by1 + 4, tx + 1 + 1f / Math.max(1, this.k) * Math.max(1, this.k / 2), by2 - 4, TEXT);
        }
        hit(bx1, by1, bx2, by2, LEFT, () -> this.searchFocused = true);
    }

    /**
     * One feature: a header with its name, description and switch, then its options unless the card is folded.
     * Right-click anywhere on the card folds or unfolds it. Returns the card's height.
     */
    private int drawCard(GuiGraphicsExtractor g, Feature feature, int x1, int y, int x2, int mouseX, int mouseY) {
        int w = x2 - x1;
        int sx = x2 - CARD_PAD - SWITCH_W;
        boolean foldable = !feature.options().isEmpty();
        List<String> foldedList = FlawzerConfig.INSTANCE.collapsedFeatures;
        boolean folded = foldable && this.query.isBlank() && foldedList.contains(feature.name());
        // Room for the fold arrow left of the switch.
        int textRight = sx - (foldable ? 20 : 8);
        List<String> desc = wrap(feature.description(), SMALL, textRight - x1 - CARD_PAD, 2);
        int headerH = 25 + desc.size() * 9;
        if (String.join(" ", desc).endsWith("…") && inClip(mouseX, mouseY, x1, y, x2, y + headerH)) {
            this.tooltip = feature.description();
        }
        int height = headerH;
        if (!folded) {
            for (Option option : feature.options()) {
                if (option.shown().getAsBoolean()) {
                    height += optionHeight(option);
                }
            }
            if (foldable) {
                height += CARD_BOTTOM;
            }
        }

        round(g, x1, y, x2, y + height, 8, SURFACE);
        ROW_TOPS.put(feature.name(), y);
        boolean on = feature.enabled().getAsBoolean();
        if (inClip(mouseX, mouseY, x1, y, x2, y + headerH) && this.dragging == null) {
            round(g, x1 + 3, y + 3, x2 - 3, y + headerH - 3, 6, SURFACE_HOVER);
        }
        text(g, feature.name(), BODY, x1 + CARD_PAD, y + 8, TEXT);
        int ly = y + 19;
        for (String line : desc) {
            text(g, line, SMALL, x1 + CARD_PAD, ly, MUTED);
            ly += 9;
        }
        toggleSwitch(g, sx, y + (headerH - SWITCH_H) / 2f, SWITCH_W, SWITCH_H, animate(feature.enabled(), on ? 1f : 0f, 16f));
        if (foldable) {
            // A small arrow: pointing down while the options show, right while they are folded away.
            float ax = sx - 11;
            float ay = y + headerH / 2f;
            int arrow = folded ? MUTED : FAINT;
            if (folded) {
                line(g, ax - 1.5f, ay - 3, ax + 1.5f, ay, arrow);
                line(g, ax + 1.5f, ay, ax - 1.5f, ay + 3, arrow);
            } else {
                line(g, ax - 3, ay - 1.5f, ax, ay + 1.5f, arrow);
                line(g, ax, ay + 1.5f, ax + 3, ay - 1.5f, arrow);
            }
            // Right-click anywhere on the card; added before the rows so their left-click areas stay on top.
            hit(x1, y, x2, y + height, RIGHT, () -> {
                if (!foldedList.remove(feature.name())) {
                    foldedList.add(feature.name());
                }
            });
        }
        hit(x1, y, x2, y + headerH, LEFT, () -> feature.setEnabled().accept(!on));
        if (folded) {
            return height;
        }

        if (foldable) {
            rect(g, x1 + CARD_PAD, y + headerH - 1f / k, x2 - CARD_PAD, y + headerH, BORDER);
        }
        int oy = y + headerH;
        int label = on ? TEXT : SUB;
        for (Option option : feature.options()) {
            if (!option.shown().getAsBoolean()) {
                continue;
            }
            int rowH = optionHeight(option);
            ROW_TOPS.put(option.name(), oy);
            if (inClip(mouseX, mouseY, x1 + 4, oy, x2 - 4, oy + rowH) && this.dragging == null) {
                round(g, x1 + 4, oy, x2 - 4, oy + rowH, 6, SURFACE_HOVER);
            }
            switch (option) {
                case Toggle t -> drawToggle(g, t, x1, oy, w, CARD_PAD, label, mouseX, mouseY);
                case Slider s -> drawSlider(g, s, x1, oy, w, CARD_PAD, label, mouseX, mouseY);
                case ColorPicker p -> drawColor(g, p, x1, oy, w, CARD_PAD, label, mouseX, mouseY);
                case Buttons b -> drawButtons(g, b, x1, oy, w, CARD_PAD, label, mouseX, mouseY);
                case RingSetRow r -> drawRingSet(g, r, x1, oy, w, CARD_PAD, label, mouseX, mouseY);
                case NewSetRow n -> drawNewSet(g, n, x1, oy, w, CARD_PAD, label, mouseX, mouseY);
                case SetManageRow m -> drawManageSet(g, m, x1, oy, w, CARD_PAD, label, mouseX, mouseY);
            }
            oy += rowH;
        }
        return height;
    }

    private int optionHeight(Option option) {
        return switch (option) {
            case Toggle t -> TOGGLE_H;
            case Slider s -> SLIDER_H;
            case ColorPicker p -> this.openPickers.contains(p) ? COLOR_H : COLOR_H_FOLDED;
            case Buttons b -> TOGGLE_H;
            case RingSetRow r -> TOGGLE_H;
            case NewSetRow n -> TOGGLE_H;
            case SetManageRow m -> TOGGLE_H;
        };
    }

    /** A name, a line of text and buttons on the right. */
    private void drawButtons(GuiGraphicsExtractor g, Buttons b, int dx, int y, int dw, int pad, int label, int mouseX,
                             int mouseY) {
        int bx = dx + dw - pad;
        for (GuiOptions.Button button : b.buttons().reversed()) {
            bx = smallButton(g, b.name(), button.label().get(), bx, y + TOGGLE_H / 2, mouseX, mouseY, button.action()) - 4;
        }
        text(g, b.name(), BODY, dx + pad, y + 5, label);
        description(g, b.description(), dx + pad, y + 15, bx - dx - pad - 4, dx, y, dx + dw, y + TOGGLE_H, mouseX, mouseY);
    }

    /**
     * One ring set: its name (and "adding here" on the set new rings go into), what is in it, then Add here, Export and
     * Import buttons and its on/off switch. A click anywhere else on the row switches it.
     */
    private void drawRingSet(GuiGraphicsExtractor g, RingSetRow r, int dx, int y, int dw, int pad, int label, int mouseX,
                             int mouseY) {
        String set = r.set();
        boolean on = dev.flawzer.addons.feature.RingSets.isOn(set);
        boolean adding = set.equals(FlawzerConfig.INSTANCE.ringSet);
        int sx = dx + dw - pad - SWITCH_W;
        // The row's switch first, so the buttons' click areas (added after) sit on top of it.
        hit(dx + 4, y, dx + dw - 4, y + TOGGLE_H, LEFT, () -> dev.flawzer.addons.feature.RingSets.setOn(set, !on));
        toggleSwitch(g, sx, y + (TOGGLE_H - SWITCH_H) / 2f, SWITCH_W, SWITCH_H, animate(r, on ? 1f : 0f, 16f));
        int mid = y + TOGGLE_H / 2;
        int bx = smallButton(g, r.name(), "Import", sx - 6, mid, mouseX, mouseY, () -> GuiOptions.importSet(set)) - 4;
        bx = smallButton(g, r.name(), "Export", bx, mid, mouseX, mouseY, () -> GuiOptions.exportSet(set)) - 4;
        if (!adding) {
            bx = smallButton(g, r.name(), "Add here", bx, mid, mouseX, mouseY, () -> {
                dev.flawzer.addons.feature.RingSets.select(set);
                GuiOptions.ringSetStatus("New rings now go into " + set);
            }) - 4;
        }
        int tx = dx + pad;
        text(g, set, BODY, tx, y + 5, on ? label : SUB);
        if (adding) {
            text(g, "adding here", SMALL, tx + width(set, BODY) + 5, y + 6, ACCENT_TOP);
        }
        description(g, r.description() + (on ? "" : " · off"), tx, y + 15, bx - tx - 4, dx, y, dx + dw, y + TOGGLE_H,
            mouseX, mouseY);
    }

    /** A one-line text box with the typed name and a blinking cursor, from x1 to x2, centred on midY. */
    private void nameBox(GuiGraphicsExtractor g, int x1, int midY, int x2) {
        int y1 = midY - 7;
        int y2 = midY + 7;
        framed(g, x1, y1, x2, y2, 4, ACCENT, SURFACE);
        String shown = this.editText;
        while (width(shown, SMALL) > x2 - x1 - 12 && shown.length() > 1) {
            shown = shown.substring(1);
        }
        text(g, shown.isEmpty() ? "" : shown, SMALL, x1 + 5, y1 + 4, TEXT);
        if (shown.isEmpty()) {
            text(g, "name", SMALL, x1 + 5, y1 + 4, FAINT);
        }
        if ((System.nanoTime() / 500_000_000L) % 2 == 0) {
            int cx = x1 + 5 + width(shown, SMALL) + 1;
            rect(g, cx, y1 + 3, cx + 1f / Math.max(1, this.k) * Math.max(1, this.k / 2), y2 - 3, TEXT);
        }
    }

    private void startEdit(String key, String text) {
        this.editKey = key;
        this.editText = text;
        this.deleteArmed = null;
    }

    /** Enter on the name box: make or rename the set. A bad name keeps the box open and says why. */
    private void commitEdit() {
        String name = this.editText.trim();
        String error;
        if (NEW_SET.equals(this.editKey)) {
            error = dev.flawzer.addons.feature.RingSets.create(name);
            if (error == null) {
                GuiOptions.ringSetStatus("Made the set " + name);
            }
        } else {
            String from = this.editKey;
            error = dev.flawzer.addons.feature.RingSets.rename(from, name);
            if (error == null) {
                GuiOptions.ringSetStatus("Renamed " + from + " to " + name);
            }
        }
        if (error == null) {
            this.editKey = null;
            this.editText = "";
        } else {
            GuiOptions.ringSetStatus("Could not: " + error);
        }
    }

    /** The manager's New set row: a New button, or the name box with Create and Cancel. */
    private void drawNewSet(GuiGraphicsExtractor g, NewSetRow n, int dx, int y, int dw, int pad, int label, int mouseX,
                            int mouseY) {
        int mid = y + TOGGLE_H / 2;
        int right = dx + dw - pad;
        if (NEW_SET.equals(this.editKey)) {
            int bx = smallButton(g, n.name(), "Cancel", right, mid, mouseX, mouseY, () -> this.editKey = null) - 4;
            bx = smallButton(g, n.name(), "Create", bx, mid, mouseX, mouseY, this::commitEdit) - 4;
            text(g, n.name(), BODY, dx + pad, y + 5, label);
            nameBox(g, dx + pad + width(n.name(), BODY) + 8, mid, bx - 6);
            String status = GuiOptions.ringSetStatus();
            if (status.startsWith("Could not")) {
                this.tooltip = status;
            }
            return;
        }
        int bx = smallButton(g, n.name(), "New", right, mid, mouseX, mouseY, () -> this.startEdit(NEW_SET, "")) - 4;
        text(g, n.name(), BODY, dx + pad, y + 5, label);
        description(g, n.description(), dx + pad, y + 15, bx - dx - pad - 4, dx, y, dx + dw, y + TOGGLE_H, mouseX, mouseY);
    }

    /** One set in the manager: its name and rings, then Enable / Disable, Rename (not main) and Delete. */
    private void drawManageSet(GuiGraphicsExtractor g, SetManageRow m, int dx, int y, int dw, int pad, int label,
                               int mouseX, int mouseY) {
        String set = m.set();
        boolean on = dev.flawzer.addons.feature.RingSets.isOn(set);
        int mid = y + TOGGLE_H / 2;
        int right = dx + dw - pad;
        if (set.equals(this.editKey)) {
            int bx = smallButton(g, m.name(), "Cancel", right, mid, mouseX, mouseY, () -> this.editKey = null) - 4;
            bx = smallButton(g, m.name(), "Save", bx, mid, mouseX, mouseY, this::commitEdit) - 4;
            nameBox(g, dx + pad, mid, bx - 6);
            String status = GuiOptions.ringSetStatus();
            if (status.startsWith("Could not")) {
                this.tooltip = status;
            }
            return;
        }
        boolean armed = set.equals(this.deleteArmed) && System.currentTimeMillis() - this.deleteArmedAt < 4000;
        int bx = smallButton(g, m.name(), armed ? "Sure? Delete" : "Delete", right, mid, mouseX, mouseY, () -> {
            if (armed) {
                dev.flawzer.addons.feature.RingHistory.save("deleting the ring set " + set);
                int gone = dev.flawzer.addons.feature.RingSets.delete(set);
                GuiOptions.ringSetStatus((set.equals(dev.flawzer.addons.feature.RingSets.MAIN) ? "Emptied " : "Deleted ")
                    + set + " (" + gone + " ring(s)); /fs ring undo brings them back");
                this.deleteArmed = null;
            } else {
                this.deleteArmed = set;
                this.deleteArmedAt = System.currentTimeMillis();
            }
        }) - 4;
        if (!set.equals(dev.flawzer.addons.feature.RingSets.MAIN)) {
            bx = smallButton(g, m.name(), "Rename", bx, mid, mouseX, mouseY, () -> this.startEdit(set, set)) - 4;
        }
        bx = smallButton(g, m.name(), on ? "Disable" : "Enable", bx, mid, mouseX, mouseY, () -> {
            dev.flawzer.addons.feature.RingSets.setOn(set, !on);
            this.deleteArmed = null;
        }) - 4;
        int tx = dx + pad;
        text(g, set, BODY, tx, y + 5, on ? label : SUB);
        if (set.equals(FlawzerConfig.INSTANCE.ringSet)) {
            text(g, "adding here", SMALL, tx + width(set, BODY) + 5, y + 6, ACCENT_TOP);
        }
        description(g, m.description() + (on ? " · on" : " · off"), tx, y + 15, bx - tx - 4, dx, y, dx + dw,
            y + TOGGLE_H, mouseX, mouseY);
    }

    /** Types into the open name box as the keyboard would (the playtest). */
    public void typeName(String text) {
        for (int i = 0; i < text.length(); i++) {
            this.charTyped(new net.minecraft.client.input.CharacterEvent(text.charAt(i)));
        }
    }

    /** What the name box is for ("new", a set's name, or "" when closed) and its text (the playtest). */
    public String nameBoxForTest() {
        return this.editKey == null ? "" : (NEW_SET.equals(this.editKey) ? "new" : this.editKey) + ":" + this.editText;
    }

    /** Presses Enter in the name box (the playtest). */
    public void enterForTest() {
        if (this.editKey != null) {
            this.commitEdit();
        }
    }

    /** A small framed button whose right edge is {@code right}, centred on {@code midY}. Returns its left edge. */
    private int smallButton(GuiGraphicsExtractor g, String row, String label, int right, int midY, int mouseX, int mouseY,
                            Runnable action) {
        int x1 = right - width(label, SMALL) - 10;
        int y1 = midY - 6;
        int y2 = midY + 7;
        BUTTONS.put(row + "|" + label, new int[]{x1, y1, right, y2});
        boolean hover = inClip(mouseX, mouseY, x1, y1, right, y2) && this.dragging == null;
        framed(g, x1, y1, right, y2, 4, hover ? ACCENT : BORDER, hover ? SURFACE_HOVER : SURFACE);
        text(g, label, SMALL, x1 + 5, y1 + 3, hover ? TEXT : SUB);
        hit(x1, y1, right, y2, LEFT, action);
        return x1;
    }

    private void drawToggle(GuiGraphicsExtractor g, Toggle t, int dx, int y, int dw, int pad, int label, int mouseX,
                            int mouseY) {
        boolean value = t.get().getAsBoolean();
        int sx = dx + dw - pad - SWITCH_W;
        text(g, t.name(), BODY, dx + pad, y + 5, label);
        description(g, t.description(), dx + pad, y + 15, sx - dx - pad - 6, dx, y, dx + dw, y + TOGGLE_H, mouseX, mouseY);
        toggleSwitch(g, sx, y + (TOGGLE_H - SWITCH_H) / 2f, SWITCH_W, SWITCH_H, animate(t, value ? 1f : 0f, 16f));
        hit(dx + 4, y, dx + dw - 4, y + TOGGLE_H, LEFT, () -> t.set().accept(!value));
    }

    /**
     * An option's description on one line. Cut off with "…" when too long; then, while the mouse is on the row, the whole
     * text pops out next to it.
     */
    private void description(GuiGraphicsExtractor g, String text, int x, int y, int maxWidth, int rx1, int ry1, int rx2,
                             int ry2, int mouseX, int mouseY) {
        String shown = ellipsize(text, SMALL, maxWidth);
        text(g, shown, SMALL, x, y, MUTED);
        if (!shown.equals(text) && inClip(mouseX, mouseY, rx1, ry1, rx2, ry2)) {
            this.tooltip = text;
        }
    }

    private void drawSlider(GuiGraphicsExtractor g, Slider s, int dx, int y, int dw, int pad, int label, int mouseX,
                            int mouseY) {
        double value = s.get().getAsDouble();
        text(g, s.name(), BODY, dx + pad, y + 5, label);
        String shown = format(value, s.step()) + s.unit();
        text(g, shown, BODY, dx + dw - pad - width(shown, BODY), y + 5, ACCENT_TOP);
        description(g, s.description(), dx + pad, y + 15, dw - 2 * pad, dx, y, dx + dw, y + SLIDER_H, mouseX, mouseY);
        int tx1 = dx + pad;
        int tx2 = dx + dw - pad;
        float t = (float) ((value - s.min()) / (s.max() - s.min()));
        float kx = tx1 + (tx2 - tx1) * t;
        round(g, tx1, y + SLIDER_KNOB_Y - 1.25f, tx2, y + SLIDER_KNOB_Y + 1.25f, 1.25f, TRACK);
        round(g, tx1, y + SLIDER_KNOB_Y - 1.25f, Math.max(kx, tx1 + 1f / k), y + SLIDER_KNOB_Y + 1.25f, 1.25f, ACCENT);
        circle(g, kx, y + SLIDER_KNOB_Y, 3.75f, 0xFFFFFFFF);
        circle(g, kx, y + SLIDER_KNOB_Y, 1.75f, ACCENT);
        hit(dx + 4, y, dx + dw - 4, y + SLIDER_H, LEFT, null,
            mx -> s.set().accept(snap(s.min() + (s.max() - s.min()) * frac(mx, tx1, tx2), s.min(), s.max(), s.step())));
    }

    /**
     * Name, hex code and a swatch of the colour, then a row of presets. Clicking the swatch opens (or folds) a hue bar
     * and a shade bar (white, the hue, black) above the presets. Dragging the hue keeps the shade, unless the colour is
     * white, grey or black, where it goes to the full hue so the drag shows.
     */
    private void drawColor(GuiGraphicsExtractor g, ColorPicker p, int dx, int y, int dw, int pad, int label,
                           int mouseX, int mouseY) {
        int rgb = p.get().getAsInt() & 0xFFFFFF;
        float[] hsv = hsv(rgb);
        boolean grey = hsv[1] < 0.02f;
        float hue = grey ? this.hues.getOrDefault(p, 0f) : hsv[0];
        if (!grey) {
            this.hues.put(p, hue);
        }
        float shade = shadeOf(hsv);

        int sx = dx + dw - pad - SWITCH_W;
        String hex = String.format(Locale.ROOT, "#%06X", rgb);
        text(g, p.name(), BODY, dx + pad, y + 5, label);
        text(g, hex, SMALL, sx - 5 - width(hex, SMALL), y + 6, MUTED);
        boolean open = this.openPickers.contains(p);
        framed(g, sx, y + SWATCH_Y - SWITCH_H / 2f, sx + SWITCH_W, y + SWATCH_Y + SWITCH_H / 2f, 3.5f,
            open ? TEXT : BORDER, 0xFF000000 | rgb);
        hit(sx - 3, y + SWATCH_Y - 8, sx + SWITCH_W + 3, y + SWATCH_Y + 8, LEFT, () -> {
            if (!this.openPickers.remove(p)) {
                this.openPickers.add(p);
            }
        });
        description(g, p.description(), dx + pad, y + 15, dw - 2 * pad, dx, y, dx + dw,
            y + (open ? COLOR_H : COLOR_H_FOLDED), mouseX, mouseY);

        int tx1 = dx + pad;
        int tx2 = dx + dw - pad;
        int py = y + (open ? PRESET_Y_OPEN : PRESET_Y_FOLDED);
        if (open) {
            drawBars(g, p, dx, y, dw, tx1, tx2, hue, shade, rgb);
        }
        drawPresets(g, p, tx1, tx2, py, rgb, mouseX, mouseY);
    }

    private void drawBars(GuiGraphicsExtractor g, ColorPicker p, int dx, int y, int dw, int tx1, int tx2, float hue,
                          float shade, int rgb) {
        strip(g, tx1, y + HUE_Y - 2.5f, tx2, y + HUE_Y + 2.5f, t -> Mth.hsvToRgb((float) t, 1f, 1f));
        knob(g, tx1 + (tx2 - tx1) * hue, y + HUE_Y, Mth.hsvToRgb(hue, 1f, 1f));
        hit(dx + 4, y + HUE_Y - 5, dx + dw - 4, y + HUE_Y + 5, LEFT, null, mx -> {
            float h = (float) frac(mx, tx1, tx2);
            this.hues.put(p, h);
            float[] now = hsv(p.get().getAsInt() & 0xFFFFFF);
            p.set().accept(fromShade(h, now[1] < 0.02f ? 0.5f : shadeOf(now)));
        });

        strip(g, tx1, y + SHADE_Y - 2.5f, tx2, y + SHADE_Y + 2.5f, t -> fromShade(hue, (float) t));
        knob(g, tx1 + (tx2 - tx1) * shade, y + SHADE_Y, rgb);
        hit(dx + 4, y + SHADE_Y - 5, dx + dw - 4, y + SHADE_Y + 5, LEFT, null,
            mx -> p.set().accept(fromShade(this.hues.getOrDefault(p, hue), (float) frac(mx, tx1, tx2))));

    }

    private void drawPresets(GuiGraphicsExtractor g, ColorPicker p, int tx1, int tx2, int py, int rgb, int mouseX, int mouseY) {
        for (int i = 0; i < PRESETS.length; i++) {
            int px = tx1 + i * PRESET_STEP;
            if (px + PRESET_SIZE > tx2) {
                break;
            }
            int preset = PRESETS[i];
            boolean hover = inClip(mouseX, mouseY, px - 2, py - 2, px + PRESET_SIZE + 2, py + PRESET_SIZE + 2);
            if (preset == rgb || hover) {
                round(g, px - 1.5f, py - 1.5f, px + PRESET_SIZE + 1.5f, py + PRESET_SIZE + 1.5f, 4.5f,
                    preset == rgb ? TEXT : MUTED);
            }
            round(g, px, py, px + PRESET_SIZE, py + PRESET_SIZE, 3f, 0xFF000000 | preset);
            hit(px - 2, py - 2, px + PRESET_SIZE + 2, py + PRESET_SIZE + 2, LEFT, () -> {
                p.set().accept(preset);
                float[] presetHsv = hsv(preset);
                if (presetHsv[1] >= 0.02f) {
                    this.hues.put(p, presetHsv[0]);
                }
            });
        }
    }

    // ------------------------------------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        // A click anywhere else takes the keyboard from the search box; a click on it gives it back.
        this.searchFocused = false;
        double mx = event.x() / this.ratio;
        double my = event.y() / this.ratio;
        for (Hit hit : this.hits.reversed()) {
            if (hit.contains(mx, my) && (hit.button() < 0 || hit.button() == event.button())) {
                if (hit.drag() != null) {
                    this.dragging = hit.drag();
                    this.dragging.accept(mx);
                } else {
                    hit.click().run();
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (this.dragging != null) {
            this.dragging.accept(event.x() / this.ratio);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (this.dragging != null) {
            this.dragging = null;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean charTyped(net.minecraft.client.input.CharacterEvent event) {
        if (this.editKey != null) {
            // The name box takes letters, digits, - and _ (a set name), up to 24.
            String c = event.codepointAsString();
            if (c.matches("[A-Za-z0-9_-]") && this.editText.length() < 24) {
                this.editText += c;
            }
            return true;
        }
        if (this.editor || !event.isAllowedChatCharacter()) {
            return super.charTyped(event);
        }
        // Typing anywhere in the menu searches (replacing what is selected).
        this.insert(event.codepointAsString());
        return true;
    }

    private static final int MAX_QUERY = 40;

    private void setQuery(String q, int cursor) {
        boolean changed = !q.equals(this.query);
        this.query = q;
        this.cursor = this.anchor = Mth.clamp(cursor, 0, q.length());
        if (changed) {
            this.scroll = 0;
            this.scrollTarget = 0;
        }
    }

    private boolean hasSelection() {
        return this.anchor != this.cursor;
    }

    private String selected() {
        return this.query.substring(Math.min(this.anchor, this.cursor), Math.max(this.anchor, this.cursor));
    }

    /** Puts {@code text} at the cursor, in place of the selection, as far as 40 characters allow. */
    private void insert(String text) {
        StringBuilder clean = new StringBuilder();
        text.codePoints().filter(c -> net.minecraft.util.StringUtil.isAllowedChatCharacter(c) && c != '\n')
            .forEach(clean::appendCodePoint);
        int from = Math.min(this.anchor, this.cursor);
        int to = Math.max(this.anchor, this.cursor);
        String rest = this.query.substring(0, from) + this.query.substring(to);
        String add = clean.toString();
        if (rest.length() + add.length() > MAX_QUERY) {
            add = add.substring(0, Math.max(0, MAX_QUERY - rest.length()));
        }
        this.setQuery(rest.substring(0, from) + add + rest.substring(from), from + add.length());
        this.searchFocused = true;
    }

    /** Where a Ctrl+arrow jump from {@code at} lands: the start of this or the previous word, or past the next one. */
    private int wordFrom(int at, int dir) {
        int i = at;
        if (dir < 0) {
            while (i > 0 && this.query.charAt(i - 1) == ' ') {
                i--;
            }
            while (i > 0 && this.query.charAt(i - 1) != ' ') {
                i--;
            }
        } else {
            int n = this.query.length();
            while (i < n && this.query.charAt(i) != ' ') {
                i++;
            }
            while (i < n && this.query.charAt(i) == ' ') {
                i++;
            }
        }
        return i;
    }

    /** Moves the cursor to {@code to}; with Shift held, the selection grows or shrinks to it instead. */
    private void moveCursor(int to, boolean select) {
        this.cursor = Mth.clamp(to, 0, this.query.length());
        if (!select) {
            this.anchor = this.cursor;
        }
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (this.editKey != null) {
            int key = event.key();
            if (key == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN
                || key == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER) {
                this.commitEdit();
            } else if (key == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
                this.editKey = null;
            } else if (key == com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE && !this.editText.isEmpty()) {
                this.editText = event.hasControlDown() ? "" : this.editText.substring(0, this.editText.length() - 1);
            } else if (event.isPaste()) {
                String pasted = this.minecraft.keyboardHandler.getClipboard().replaceAll("[^A-Za-z0-9_-]", "");
                this.editText = (this.editText + pasted).substring(0, Math.min(24, this.editText.length() + pasted.length()));
            } else if (event.isSelectAll()) {
                return true;
            }
            return true;
        }
        if (this.editor) {
            return super.keyPressed(event);
        }
        // Chat shortcuts in the search box.
        var keyboard = this.minecraft.keyboardHandler;
        if (event.isSelectAll()) {
            if (!this.query.isEmpty()) {
                this.anchor = 0;
                this.cursor = this.query.length();
                this.searchFocused = true;
            }
            return true;
        }
        if (event.isCopy()) {
            if (this.hasSelection()) {
                keyboard.setClipboard(this.selected());
            }
            return true;
        }
        if (event.isCut()) {
            if (this.hasSelection()) {
                keyboard.setClipboard(this.selected());
                this.insert("");
            }
            return true;
        }
        if (event.isPaste()) {
            this.insert(keyboard.getClipboard());
            return true;
        }
        if (this.query.isEmpty()) {
            return super.keyPressed(event);
        }
        boolean ctrl = event.hasControlDown();
        boolean shift = event.hasShiftDown();
        int n = this.query.length();
        switch (event.key()) {
            case com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE -> {
                if (!this.hasSelection()) {
                    this.anchor = ctrl ? this.wordFrom(this.cursor, -1) : Math.max(0, this.cursor - 1);
                }
                this.insert("");
                return true;
            }
            case com.mojang.blaze3d.platform.InputConstants.KEY_DELETE -> {
                if (!this.hasSelection()) {
                    this.anchor = ctrl ? this.wordFrom(this.cursor, 1) : Math.min(n, this.cursor + 1);
                }
                this.insert("");
                return true;
            }
            case com.mojang.blaze3d.platform.InputConstants.KEY_LEFT -> {
                if (!shift && !ctrl && this.hasSelection()) {
                    this.moveCursor(Math.min(this.anchor, this.cursor), false);
                } else {
                    this.moveCursor(ctrl ? this.wordFrom(this.cursor, -1) : this.cursor - 1, shift);
                }
                this.searchFocused = true;
                return true;
            }
            case com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT -> {
                if (!shift && !ctrl && this.hasSelection()) {
                    this.moveCursor(Math.max(this.anchor, this.cursor), false);
                } else {
                    this.moveCursor(ctrl ? this.wordFrom(this.cursor, 1) : this.cursor + 1, shift);
                }
                this.searchFocused = true;
                return true;
            }
            case com.mojang.blaze3d.platform.InputConstants.KEY_HOME -> {
                this.moveCursor(0, shift);
                this.searchFocused = true;
                return true;
            }
            case com.mojang.blaze3d.platform.InputConstants.KEY_END -> {
                this.moveCursor(n, shift);
                this.searchFocused = true;
                return true;
            }
            case com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE -> {
                // Escape clears the search first; a second Escape closes the menu.
                this.setQuery("", 0);
                this.searchFocused = false;
                return true;
            }
            default -> {
                return super.keyPressed(event);
            }
        }
    }

    /** Presses a key in the search as the keyboard would (the playtest). Modifiers: InputConstants.MOD_SHIFT, MOD_CONTROL. */
    public boolean pressForTest(int key, int modifiers) {
        // 26.3 keys are SDL scancodes (A = 4 .. Z = 29); the shortcut check reads the key code, a letter as "a".
        int code = key >= com.mojang.blaze3d.platform.InputConstants.KEY_A && key <= com.mojang.blaze3d.platform.InputConstants.KEY_A + 25
            ? 'a' + (key - com.mojang.blaze3d.platform.InputConstants.KEY_A) : key;
        return this.keyPressed(new net.minecraft.client.input.KeyEvent(key, code, modifiers));
    }

    /** The search text's selection {from, to} and cursor (the playtest). */
    public int[] selectionForTest() {
        return new int[]{Math.min(this.anchor, this.cursor), Math.max(this.anchor, this.cursor), this.cursor};
    }

    /** Types into the search as a key press would (the playtest uses it when the window has no keyboard). */
    public void typeSearch(String text) {
        for (int i = 0; i < text.length(); i++) {
            charTyped(new net.minecraft.client.input.CharacterEvent(text.charAt(i)));
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        this.scrollTarget = Mth.clamp(this.scrollTarget - scrollY * 24, 0, this.maxScroll);
        return true;
    }

    @Override
    public void onClose() {
        if (!this.editor) {
            lastCategory = this.category;
        }
        FlawzerConfig.save();
        Compat.setScreen(this.minecraft, this.parent);
    }

    // ---------------------------------------------------------------------------------------------- text

    /** {@code s} in the bundled font at {@code size}, rasterised for the current GUI scale. */
    private Component styled(String s, String size) {
        Identifier font = Identifier.fromNamespaceAndPath("flawzer", size + "_" + Mth.clamp(this.k, 1, 8));
        return Component.literal(s).withStyle(Style.EMPTY.withFont(new FontDescription.Resource(font)));
    }

    private void text(GuiGraphicsExtractor g, String s, String size, int x, int y, int color) {
        g.text(this.font, styled(s, size), x, y, c(color), false);
    }

    private int width(String s, String size) {
        return this.font.width(styled(s, size));
    }

    private String ellipsize(String s, String size, int maxWidth) {
        if (width(s, size) <= maxWidth) {
            return s;
        }
        int end = s.length();
        while (end > 0 && width(s.substring(0, end) + "…", size) > maxWidth) {
            end--;
        }
        return s.substring(0, end).stripTrailing() + "…";
    }

    /** Word-wrap into at most {@code maxLines} lines, the last one ellipsized. */
    private List<String> wrap(String s, String size, int maxWidth, int maxLines) {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        String[] words = s.split(" ");
        for (int i = 0; i < words.length; i++) {
            String next = current.isEmpty() ? words[i] : current + " " + words[i];
            if (width(next, size) <= maxWidth || current.isEmpty()) {
                current = new StringBuilder(next);
                continue;
            }
            if (lines.size() == maxLines - 1) {
                String rest = String.join(" ", java.util.Arrays.copyOfRange(words, i, words.length));
                lines.add(ellipsize(current + " " + rest, size, maxWidth));
                return lines;
            }
            lines.add(current.toString());
            current = new StringBuilder(words[i]);
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines;
    }

    // ---------------------------------------------------------------------------------------------- widgets

    private void toggleSwitch(GuiGraphicsExtractor g, float x, float y, float w, float h, float t) {
        round(g, x, y, x + w, y + h, h / 2f, blend(TRACK, ACCENT, t));
        circle(g, x + h / 2f + (w - h) * t, y + h / 2f, h / 2f - 2f, 0xFFFFFFFF);
    }

    /** The whole description in a box by the mouse, wrapped, kept inside the window's right edge. */
    private void drawTooltip(GuiGraphicsExtractor g, String text, int mouseX, int mouseY, int right) {
        List<String> lines = wrap(text, SMALL, 200, 6);
        int w = 0;
        for (String line : lines) {
            w = Math.max(w, width(line, SMALL));
        }
        int bx = Math.min(mouseX + 10, right - w - 14);
        int by = mouseY + 12;
        int bh = lines.size() * 9 + 8;
        // A new layer, so the menu's own text never shows through the box.
        g.nextStratum();
        round(g, bx - 1, by - 1, bx + w + 13, by + bh + 1, 5, BORDER);
        round(g, bx, by, bx + w + 12, by + bh, 4, 0xFF101115);
        int ly = by + 5;
        for (String line : lines) {
            text(g, line, SMALL, bx + 6, ly, SUB);
            ly += 9;
        }
    }

    /** A slider knob: a white disc with {@code rgb} in its middle. */
    private void knob(GuiGraphicsExtractor g, float cx, float cy, int rgb) {
        circle(g, cx, cy, 4f, 0xFFFFFFFF);
        circle(g, cx, cy, 2.5f, 0xFF000000 | rgb);
    }

    /** A rounded bar coloured along its length: {@code colorAt(t)} for t from 0 at the left to 1 at the right. */
    private void strip(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, DoubleToIntFunction colorAt) {
        int px1 = Math.round(x1 * k);
        int px2 = Math.round(x2 * k);
        int py1 = Math.round(y1 * k);
        int py2 = Math.round(y2 * k);
        int r = (py2 - py1) / 2;
        g.pose().pushMatrix();
        g.pose().scale(1f / k, 1f / k);
        // One pixel at a time only in the rounded ends; the rest in segments, so a bar is tens of fills, not hundreds.
        int segment = Math.max(1, STRIP_SEGMENT * k);
        for (int px = px1; px < px2; ) {
            int fromEdge = Math.min(px - px1, px2 - 1 - px);
            int width = fromEdge < r ? 1 : Math.min(segment, px2 - r - px);
            width = Math.max(1, width);
            int inset = 0;
            if (fromEdge < r) {
                double d = r - fromEdge - 0.5;
                inset = (int) Math.round(r - Math.sqrt(r * r - d * d));
            }
            double t = (px + width / 2.0 - px1) / (px2 - px1);
            g.fill(px, py1 + inset, px + width, py2 - inset, c(0xFF000000 | colorAt.applyAsInt(t)));
            px += width;
        }
        g.pose().popMatrix();
    }

    /** A rounded rectangle with a one-physical-pixel border. */
    private void framed(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, float r, int border, int fill) {
        round(g, x1, y1, x2, y2, r, border);
        roundPx(g, Math.round(x1 * k) + 1, Math.round(y1 * k) + 1, Math.round(x2 * k) - 1, Math.round(y2 * k) - 1,
            Math.round(r * k) - 1, fill);
    }

    /** A 1-px (physical) line from (x1, y1) to (x2, y2), one square per step. */
    private void line(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, int color) {
        int steps = Math.round(Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1)) * k);
        int thick = Math.max(1, Math.round(k * 0.9f));
        g.pose().pushMatrix();
        g.pose().scale(1f / k, 1f / k);
        for (int i = 0; i <= steps; i++) {
            float t = steps == 0 ? 0 : (float) i / steps;
            int px = Math.round((x1 + (x2 - x1) * t) * k);
            int py = Math.round((y1 + (y2 - y1) * t) * k);
            g.fill(px, py, px + thick, py + thick, c(color));
        }
        g.pose().popMatrix();
    }

    // ------------------------------------------------------------------------------------------- primitives

    private void rect(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, int color) {
        g.pose().pushMatrix();
        g.pose().scale(1f / k, 1f / k);
        g.fill(Math.round(x1 * k), Math.round(y1 * k), Math.round(x2 * k), Math.round(y2 * k), c(color));
        g.pose().popMatrix();
    }

    private void round(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, float r, int color) {
        roundPx(g, Math.round(x1 * k), Math.round(y1 * k), Math.round(x2 * k), Math.round(y2 * k), Math.round(r * k), color);
    }

    /** Rounded rectangle in physical pixels, filled one row at a time through the corners. */
    private void roundPx(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int r, int color) {
        roundPx(g, x1, y1, x2, y2, r, color, color);
    }

    /** Rounded rectangle with a vertical gradient from {@code top} to {@code bottom}. */
    private void roundGradient(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, float r, int top, int bottom) {
        roundPx(g, Math.round(x1 * k), Math.round(y1 * k), Math.round(x2 * k), Math.round(y2 * k), Math.round(r * k), top, bottom);
    }

    private void roundPx(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int r, int top, int bottom) {
        if (x2 <= x1 || y2 <= y1) {
            return;
        }
        r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
        int height = y2 - y1;
        g.pose().pushMatrix();
        g.pose().scale(1f / k, 1f / k);
        if (top == bottom) {
            g.fill(x1, y1 + r, x2, y2 - r, c(top));
        } else {
            g.fillGradient(x1, y1 + r, x2, y2 - r, c(blend(top, bottom, (float) r / height)),
                c(blend(top, bottom, (float) (height - r) / height)));
        }
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt(r * r - dy * dy));
            g.fill(x1 + inset, y1 + i, x2 - inset, y1 + i + 1, c(blend(top, bottom, (i + 0.5f) / height)));
            g.fill(x1 + inset, y2 - i - 1, x2 - inset, y2 - i, c(blend(top, bottom, (height - i - 0.5f) / height)));
        }
        g.pose().popMatrix();
    }

    private void circle(GuiGraphicsExtractor g, float cx, float cy, float radius, int color) {
        float r = radius * k;
        float px = cx * k;
        float py = cy * k;
        int col = c(color);
        g.pose().pushMatrix();
        g.pose().scale(1f / k, 1f / k);
        int rows = (int) Math.ceil(r * 2);
        int top = Math.round(py - r);
        for (int i = 0; i < rows; i++) {
            double dy = top + i + 0.5 - py;
            if (Math.abs(dy) > r) {
                continue;
            }
            double half = Math.sqrt(r * r - dy * dy);
            g.fill((int) Math.round(px - half), top + i, (int) Math.round(px + half), top + i + 1, col);
        }
        g.pose().popMatrix();
    }

    // -------------------------------------------------------------------------------------------- helpers

    private void hit(double x1, double y1, double x2, double y2, int button, Runnable click) {
        hit(x1, y1, x2, y2, button, click, null);
    }

    private void hit(double x1, double y1, double x2, double y2, int button, Runnable click, DoubleConsumer drag) {
        double top = Math.max(y1, this.clipTop);
        double bottom = Math.min(y2, this.clipBottom);
        if (bottom > top) {
            this.hits.add(new Hit(x1, top, x2, bottom, button, click, drag));
        }
    }

    private boolean in(double mx, double my, double x1, double y1, double x2, double y2) {
        return mx >= x1 && mx < x2 && my >= y1 && my < y2;
    }

    private boolean inClip(double mx, double my, double x1, double y1, double x2, double y2) {
        return in(mx, my, x1, Math.max(y1, this.clipTop), x2, Math.min(y2, this.clipBottom));
    }

    /** Eases the value kept for {@code key} toward {@code target}; starts at the target the first time. */
    private float animate(Object key, float target, float speed) {
        float value = this.anim.getOrDefault(key, target);
        value += (target - value) * Math.min(1f, this.frameSeconds * speed);
        if (Math.abs(target - value) < 0.002f * Math.max(1f, Math.abs(target))) {
            value = target;
        }
        this.anim.put(key, value);
        return value;
    }

    /** Applies this frame's fade-in to an ARGB colour. */
    private int c(int argb) {
        int a = Math.round((argb >>> 24) * this.alpha);
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private static int blend(int from, int to, float t) {
        int a = Math.round(Mth.lerp(t, from >>> 24, to >>> 24));
        int r = Math.round(Mth.lerp(t, from >> 16 & 0xFF, to >> 16 & 0xFF));
        int gr = Math.round(Mth.lerp(t, from >> 8 & 0xFF, to >> 8 & 0xFF));
        int b = Math.round(Mth.lerp(t, from & 0xFF, to & 0xFF));
        return a << 24 | r << 16 | gr << 8 | b;
    }

    /** {hue, saturation, value}, each 0 to 1, of an RGB colour. */
    static float[] hsv(int rgb) {
        float r = (rgb >> 16 & 0xFF) / 255f;
        float gr = (rgb >> 8 & 0xFF) / 255f;
        float b = (rgb & 0xFF) / 255f;
        float max = Math.max(r, Math.max(gr, b));
        float d = max - Math.min(r, Math.min(gr, b));
        float h = 0f;
        if (d > 0f) {
            if (max == r) {
                h = ((gr - b) / d) % 6f;
            } else if (max == gr) {
                h = (b - r) / d + 2f;
            } else {
                h = (r - gr) / d + 4f;
            }
            h /= 6f;
            if (h < 0f) {
                h += 1f;
            }
        }
        return new float[]{h, max == 0f ? 0f : d / max, max};
    }

    /** Where a colour sits on the shade bar: 0 white, 0.5 the full hue, 1 black. */
    static float shadeOf(float[] hsv) {
        return hsv[2] >= 0.995f ? hsv[1] * 0.5f : 0.5f + (1f - hsv[2]) * 0.5f;
    }

    /** The colour at {@code shade} on the shade bar of {@code hue}. */
    static int fromShade(float hue, float shade) {
        float t = Mth.clamp(shade, 0f, 1f);
        int rgb = t <= 0.5f ? Mth.hsvToRgb(hue, t * 2f, 1f) : Mth.hsvToRgb(hue, 1f, 1f - (t - 0.5f) * 2f);
        return rgb & 0xFFFFFF;
    }

    private static double frac(double mx, double x1, double x2) {
        return Mth.clamp((mx - x1) / (x2 - x1), 0, 1);
    }

    private static double snap(double v, double min, double max, double step) {
        double snapped = min + Math.round((v - min) / step) * step;
        return Math.round(Mth.clamp(snapped, min, max) * 1000.0) / 1000.0;
    }

    private static String format(double v, double step) {
        if (step >= 1) {
            return String.valueOf(Math.round(v));
        }
        return String.format(Locale.ROOT, step >= 0.1 ? "%.1f" : "%.2f", v);
    }
}
