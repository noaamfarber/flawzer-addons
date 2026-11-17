package dev.flawzer.addons.gui;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.gui.GuiOptions.Category;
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
 * right-clicking it again brings them back; folded cards are remembered in the config. Opened with {@code /fs},
 * {@code /flawzer} or the menu key (Right Shift).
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
    public static final int CAT_TOP = 14;
    public static final int CAT_H = 28;
    public static final int CAT_GAP = 4;
    /** Height of the category title above the cards. */
    public static final int PANE_HEADER_H = 40;
    /** Space between the cards and the pane's sides. */
    public static final int CONTENT_PAD = 12;
    /** Space between the cards' view and the window's bottom edge. */
    public static final int CONTENT_BOTTOM = 10;
    /** Space above the first card and below the last one, inside the scrolling view. */
    public static final int CONTENT_TOP = 4;
    public static final int CONTENT_END = 8;
    public static final int CARD_GAP = 8;
    /** Option rows' inset from the card's sides. */
    public static final int CARD_PAD = 12;
    /** Space under a card's last option. */
    public static final int CARD_BOTTOM = 6;
    public static final int TOGGLE_H = 32;
    public static final int SLIDER_H = 42;
    /** A colour picker with its hue and shade bars open, and folded (swatch and presets only). */
    public static final int COLOR_H = 74;
    public static final int COLOR_H_FOLDED = 46;
    /** Where the preset row starts in a colour picker, folded and open. */
    public static final int PRESET_Y_FOLDED = 30;
    public static final int PRESET_Y_OPEN = 56;
    /** Colour bars are drawn in segments this many GUI pixels wide (not one fill per screen pixel). */
    private static final int STRIP_SEGMENT = 3;
    /** Colour picker presets: ZACA's orange, then Minecraft's red, yellow, green, aqua, blue, pink and white. */
    static final int[] PRESETS = {0xFFAA00, 0xFF5555, 0xFFFF55, 0x55FF55, 0x55FFFF, 0x5555FF, 0xFF55FF, 0xFFFFFF};
    public static final int PRESET_SIZE = 12;
    public static final int PRESET_STEP = 17;
    private static final long OPEN_NANOS = 180_000_000L;

    /** Remembered between openings. */
    private static int lastCategory;

    private record Hit(double x1, double y1, double x2, double y2, int button, Runnable click, DoubleConsumer drag) {
        boolean contains(double x, double y) {
            return x >= x1 && x < x2 && y >= y1 && y < y2;
        }
    }

    private final Screen parent;
    private final List<Category> categories = GuiOptions.categories();
    private final List<Hit> hits = new ArrayList<>();
    private final Map<Object, Float> anim = new IdentityHashMap<>();
    /** Each colour picker's hue, kept while its colour is white, grey or black (which have none). */
    private final Map<Object, Float> hues = new IdentityHashMap<>();
    /** Colour pickers whose bars are open; the rest show only their swatch and presets. */
    private final java.util.Set<Object> openPickers = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private int category = lastCategory;
    private double scroll;
    private double scrollTarget;
    private double maxScroll;
    private DoubleConsumer dragging;
    private long openedAt;
    private long lastFrame;
    private float frameSeconds;
    /** Fade-in multiplier applied to every colour this frame. */
    private float alpha = 1f;
    /** GUI scale: physical pixels per GUI pixel. */
    private int k = 1;
    /** Hit areas outside this vertical band are dropped (the scrolling cards). */
    private double clipTop = Double.NEGATIVE_INFINITY;
    private double clipBottom = Double.POSITIVE_INFINITY;

    public FlawzerGui(Screen parent) {
        super(Component.literal("FSM"));
        this.parent = parent;
        this.category = Mth.clamp(this.category, 0, this.categories.size() - 1);
    }

    @Override
    protected void init() {
        if (this.openedAt == 0L) {
            this.openedAt = System.nanoTime();
        }
    }

    /** Window bounds for the current screen size: {x, y, w, h}. */
    public static int[] window(int screenW, int screenH) {
        int w = Math.min(screenW - 24, 500);
        int h = Math.min(screenH - 24, 300);
        return new int[]{(screenW - w) / 2, (screenH - h) / 2, w, h};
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
        this.k = Math.max(1, this.minecraft.getWindow().getGuiScale());
        this.hits.clear();

        float open = Mth.clamp((now - this.openedAt) / (float) OPEN_NANOS, 0f, 1f);
        float eased = 1f - (1f - open) * (1f - open) * (1f - open);
        this.alpha = eased;

        int[] win = window(this.width, this.height);
        int x = win[0];
        int y = win[1];
        int w = win[2];
        int h = win[3];

        float scale = 0.96f + 0.04f * eased;
        g.pose().pushMatrix();
        g.pose().translate(this.width / 2f, this.height / 2f);
        g.pose().scale(scale, scale);
        g.pose().translate(-this.width / 2f, -this.height / 2f);

        // Window: a border, the sidebar's darker shade, and the pane on the right with its left corners squared off.
        round(g, x, y, x + w, y + h, 10, BORDER);
        roundPx(g, x * k + 1, y * k + 1, (x + w) * k - 1, (y + h) * k - 1, 10 * k - 1, SIDEBAR);
        int px = x + SIDEBAR_W;
        roundPx(g, px * k, y * k + 1, (x + w) * k - 1, (y + h) * k - 1, 10 * k - 1, BG);
        rect(g, px, y + 1f / k, px + 12, y + h - 1f / k, BG);
        rect(g, px, y + 1f / k, px + 1f / k, y + h - 1f / k, BORDER);

        drawSidebar(g, x, y, h, mouseX, mouseY);
        drawPane(g, this.categories.get(this.category), px, y, x + w, y + h, mouseX, mouseY);

        g.pose().popMatrix();
    }

    // ------------------------------------------------------------------------------------------------ parts

    private void drawSidebar(GuiGraphicsExtractor g, int x, int y, int h, int mouseX, int mouseY) {
        int rx1 = x + 8;
        int rx2 = x + SIDEBAR_W - 8;
        // A pill that slides to the selected category, with the accent bar on its left.
        float pill = animate("category", categoryY(y, this.category), 18f);
        round(g, rx1, pill, rx2, pill + CAT_H, 7, SELECTED);
        round(g, rx1, pill + 8, rx1 + 2.5f, pill + CAT_H - 8, 1.25f, ACCENT);
        for (int i = 0; i < this.categories.size(); i++) {
            Category cat = this.categories.get(i);
            int ry = categoryY(y, i);
            boolean selected = i == this.category;
            boolean hover = in(mouseX, mouseY, rx1, ry, rx2, ry + CAT_H);
            if (hover && !selected) {
                round(g, rx1, ry, rx2, ry + CAT_H, 7, SURFACE_HOVER);
            }
            text(g, cat.name(), BODY, rx1 + 12, ry + 10, selected ? TEXT : hover ? SUB : MUTED);
            int on = 0;
            for (Feature f : cat.features()) {
                if (f.enabled().getAsBoolean()) {
                    on++;
                }
            }
            String count = on + "/" + cat.features().size();
            text(g, count, SMALL, rx2 - 10 - width(count, SMALL), ry + 11, on > 0 ? ACCENT_TOP : FAINT);
            int index = i;
            hit(rx1, ry, rx2, ry + CAT_H, -1, () -> {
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
        text(g, cat.name(), TITLE, px + CONTENT_PAD + 4, top + 14, TEXT);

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
        for (Feature feature : cat.features()) {
            cardY += drawCard(g, feature, x1, cardY, x2, mouseX, mouseY) + CARD_GAP;
        }
        this.clipTop = Double.NEGATIVE_INFINITY;
        this.clipBottom = Double.POSITIVE_INFINITY;
        g.disableScissor();

        double content = cardY - CARD_GAP + CONTENT_END + Math.round(this.scroll) - viewTop;
        double view = viewBottom - viewTop;
        this.maxScroll = Math.max(0, content - view);
        this.scrollTarget = Mth.clamp(this.scrollTarget, 0, this.maxScroll);
        if (this.maxScroll > 0) {
            double barH = Math.max(16, view * view / content);
            double barY = viewTop + 2 + (view - 4 - barH) * (this.scroll / this.maxScroll);
            round(g, right - 7, (float) barY, right - 5, (float) (barY + barH), 1, FAINT);
        }
    }

    /**
     * One feature: a header with its name, description and switch, then its options unless the card is folded.
     * Right-click anywhere on the card folds or unfolds it. Returns the card's height.
     */
    private int drawCard(GuiGraphicsExtractor g, Feature feature, int x1, int y, int x2, int mouseX, int mouseY) {
        int w = x2 - x1;
        int sx = x2 - CARD_PAD - 22;
        boolean foldable = !feature.options().isEmpty();
        List<String> foldedList = FlawzerConfig.INSTANCE.collapsedFeatures;
        boolean folded = foldable && foldedList.contains(feature.name());
        // Room for the fold arrow left of the switch.
        int textRight = sx - (foldable ? 22 : 10);
        List<String> desc = wrap(feature.description(), SMALL, textRight - x1 - CARD_PAD, 2);
        int headerH = 30 + desc.size() * 10;
        int height = headerH;
        if (!folded) {
            for (Option option : feature.options()) {
                height += optionHeight(option);
            }
            if (foldable) {
                height += CARD_BOTTOM;
            }
        }

        round(g, x1, y, x2, y + height, 8, SURFACE);
        boolean on = feature.enabled().getAsBoolean();
        if (inClip(mouseX, mouseY, x1, y, x2, y + headerH) && this.dragging == null) {
            round(g, x1 + 3, y + 3, x2 - 3, y + headerH - 3, 6, SURFACE_HOVER);
        }
        text(g, feature.name(), BODY, x1 + CARD_PAD, y + 10, TEXT);
        int ly = y + 23;
        for (String line : desc) {
            text(g, line, SMALL, x1 + CARD_PAD, ly, MUTED);
            ly += 10;
        }
        toggleSwitch(g, sx, y + (headerH - 12) / 2f, 22, 12, animate(feature.enabled(), on ? 1f : 0f, 16f));
        if (foldable) {
            // A small arrow: pointing down while the options show, right while they are folded away.
            float ax = sx - 13;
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
            hit(x1, y, x2, y + height, 1, () -> {
                if (!foldedList.remove(feature.name())) {
                    foldedList.add(feature.name());
                }
            });
        }
        hit(x1, y, x2, y + headerH, 0, () -> feature.setEnabled().accept(!on));
        if (folded) {
            return height;
        }

        if (foldable) {
            rect(g, x1 + CARD_PAD, y + headerH - 1f / k, x2 - CARD_PAD, y + headerH, BORDER);
        }
        int oy = y + headerH;
        int label = on ? TEXT : SUB;
        for (Option option : feature.options()) {
            int rowH = optionHeight(option);
            if (inClip(mouseX, mouseY, x1 + 4, oy, x2 - 4, oy + rowH) && this.dragging == null) {
                round(g, x1 + 4, oy, x2 - 4, oy + rowH, 6, SURFACE_HOVER);
            }
            switch (option) {
                case Toggle t -> drawToggle(g, t, x1, oy, w, CARD_PAD, label);
                case Slider s -> drawSlider(g, s, x1, oy, w, CARD_PAD, label);
                case ColorPicker p -> drawColor(g, p, x1, oy, w, CARD_PAD, label, mouseX, mouseY);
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
        };
    }

    private void drawToggle(GuiGraphicsExtractor g, Toggle t, int dx, int y, int dw, int pad, int label) {
        boolean value = t.get().getAsBoolean();
        int sx = dx + dw - pad - 22;
        text(g, t.name(), BODY, dx + pad, y + 6, label);
        text(g, ellipsize(t.description(), SMALL, sx - dx - pad - 8), SMALL, dx + pad, y + 18, MUTED);
        toggleSwitch(g, sx, y + 10, 22, 12, animate(t, value ? 1f : 0f, 16f));
        hit(dx + 4, y, dx + dw - 4, y + TOGGLE_H, 0, () -> t.set().accept(!value));
    }

    private void drawSlider(GuiGraphicsExtractor g, Slider s, int dx, int y, int dw, int pad, int label) {
        double value = s.get().getAsDouble();
        text(g, s.name(), BODY, dx + pad, y + 6, label);
        String shown = format(value, s.step()) + s.unit();
        text(g, shown, BODY, dx + dw - pad - width(shown, BODY), y + 6, ACCENT_TOP);
        text(g, ellipsize(s.description(), SMALL, dw - 2 * pad), SMALL, dx + pad, y + 18, MUTED);
        int tx1 = dx + pad;
        int tx2 = dx + dw - pad;
        float t = (float) ((value - s.min()) / (s.max() - s.min()));
        float kx = tx1 + (tx2 - tx1) * t;
        round(g, tx1, y + 31, tx2, y + 34, 1.5f, TRACK);
        round(g, tx1, y + 31, Math.max(kx, tx1 + 1f / k), y + 34, 1.5f, ACCENT);
        circle(g, kx, y + 32.5f, 4.5f, 0xFFFFFFFF);
        circle(g, kx, y + 32.5f, 2f, ACCENT);
        hit(dx + 4, y, dx + dw - 4, y + SLIDER_H, 0, null,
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

        int sx = dx + dw - pad - 22;
        String hex = String.format(Locale.ROOT, "#%06X", rgb);
        text(g, p.name(), BODY, dx + pad, y + 6, label);
        text(g, hex, SMALL, sx - 6 - width(hex, SMALL), y + 7, MUTED);
        boolean open = this.openPickers.contains(p);
        framed(g, sx, y + 5, sx + 22, y + 16, 4, open ? TEXT : BORDER, 0xFF000000 | rgb);
        hit(sx - 3, y + 2, sx + 25, y + 19, 0, () -> {
            if (!this.openPickers.remove(p)) {
                this.openPickers.add(p);
            }
        });
        text(g, ellipsize(p.description(), SMALL, dw - 2 * pad), SMALL, dx + pad, y + 18, MUTED);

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
        strip(g, tx1, y + 31, tx2, y + 37, t -> Mth.hsvToRgb((float) t, 1f, 1f));
        knob(g, tx1 + (tx2 - tx1) * hue, y + 34, Mth.hsvToRgb(hue, 1f, 1f));
        hit(dx + 4, y + 28, dx + dw - 4, y + 40, 0, null, mx -> {
            float h = (float) frac(mx, tx1, tx2);
            this.hues.put(p, h);
            float[] now = hsv(p.get().getAsInt() & 0xFFFFFF);
            p.set().accept(fromShade(h, now[1] < 0.02f ? 0.5f : shadeOf(now)));
        });

        strip(g, tx1, y + 43, tx2, y + 49, t -> fromShade(hue, (float) t));
        knob(g, tx1 + (tx2 - tx1) * shade, y + 46, rgb);
        hit(dx + 4, y + 40, dx + dw - 4, y + 52, 0, null,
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
                round(g, px - 1.5f, py - 1.5f, px + PRESET_SIZE + 1.5f, py + PRESET_SIZE + 1.5f, 5f,
                    preset == rgb ? TEXT : MUTED);
            }
            round(g, px, py, px + PRESET_SIZE, py + PRESET_SIZE, 3.5f, 0xFF000000 | preset);
            hit(px - 2, py - 2, px + PRESET_SIZE + 2, py + PRESET_SIZE + 2, 0, () -> {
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
        for (Hit hit : this.hits.reversed()) {
            if (hit.contains(event.x(), event.y()) && (hit.button() < 0 || hit.button() == event.button())) {
                if (hit.drag() != null) {
                    this.dragging = hit.drag();
                    this.dragging.accept(event.x());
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
            this.dragging.accept(event.x());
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
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        this.scrollTarget = Mth.clamp(this.scrollTarget - scrollY * 24, 0, this.maxScroll);
        return true;
    }

    @Override
    public void onClose() {
        lastCategory = this.category;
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

    /** A slider knob: a white disc with {@code rgb} in its middle. */
    private void knob(GuiGraphicsExtractor g, float cx, float cy, int rgb) {
        circle(g, cx, cy, 4.5f, 0xFFFFFFFF);
        circle(g, cx, cy, 3f, 0xFF000000 | rgb);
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
