package dev.flawzer.addons.gui;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.gui.GuiOptions.Category;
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
 * The Flawzer Addons menu. Category tabs along the top; on the left, the category's features with their switches; on
 * the right, the selected feature's options. Opened with {@code /fa}, {@code /flawzer} or the menu key (Right Shift).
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

    static final int HEADER_H = 44;
    static final int FOOTER_H = 26;
    static final int LIST_W = 168;
    static final int ROW_H = 38;
    static final int ROW_GAP = 4;
    static final int TOGGLE_H = 32;
    static final int SLIDER_H = 42;
    private static final long OPEN_NANOS = 180_000_000L;

    /** Remembered between openings. */
    private static int lastCategory;
    private static final Map<String, Integer> selectedFeature = new java.util.HashMap<>();

    private record Hit(double x1, double y1, double x2, double y2, int button, Runnable click, DoubleConsumer drag) {
        boolean contains(double x, double y) {
            return x >= x1 && x < x2 && y >= y1 && y < y2;
        }
    }

    private final Screen parent;
    private final List<Category> categories = GuiOptions.categories();
    private final List<Hit> hits = new ArrayList<>();
    private final Map<Object, Float> anim = new IdentityHashMap<>();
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
    /** Hit areas outside this vertical band are dropped (the scrolling options pane). */
    private double clipTop = Double.NEGATIVE_INFINITY;
    private double clipBottom = Double.POSITIVE_INFINITY;

    public FlawzerGui(Screen parent) {
        super(Component.literal("Flawzer Addons"));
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
    static int[] window(int screenW, int screenH) {
        int w = Math.min(screenW - 24, 470);
        int h = Math.min(screenH - 24, 290);
        return new int[]{(screenW - w) / 2, (screenH - h) / 2, w, h};
    }

    /** Width of one category tab, for {@code count} tabs in a window {@code w} wide. */
    static int tabWidth(int w, int count) {
        return Math.min(70, (w - 176) / count - 4);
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

        round(g, x, y, x + w, y + h, 10, BORDER);
        roundPx(g, x * k + 1, y * k + 1, (x + w) * k - 1, (y + h) * k - 1, 10 * k - 1, BG);

        drawHeader(g, x, y, w, mouseX, mouseY);
        int bodyTop = y + HEADER_H;
        int bodyBottom = y + h - FOOTER_H;
        Category cat = this.categories.get(this.category);
        int selected = Mth.clamp(selectedFeature.getOrDefault(cat.name(), 0), 0, cat.features().size() - 1);
        drawList(g, cat, selected, x + 10, bodyTop, mouseX, mouseY);
        drawDetail(g, cat.features().get(selected), x + 10 + LIST_W + 10, bodyTop, x + w - 10, bodyBottom, mouseX, mouseY);
        drawFooter(g, x, y, w, h);

        g.pose().popMatrix();
    }

    // ------------------------------------------------------------------------------------------------ parts

    private void drawHeader(GuiGraphicsExtractor g, int x, int y, int w, int mouseX, int mouseY) {
        // Logo: a rounded gradient tile and the name.
        roundGradient(g, x + 14, y + 13, x + 32, y + 31, 5, ACCENT_TOP, ACCENT);
        text(g, "F", BODY, x + 23 - width("F", BODY) / 2, y + 18, 0xFFFFFFFF);
        text(g, "flawzer", TITLE, x + 40, y + 14, TEXT);
        text(g, "addons", SMALL, x + 42 + width("flawzer", TITLE), y + 16, MUTED);

        // Tabs, right-aligned before the close button, with a pill that slides to the selected one.
        int count = this.categories.size();
        int tabW = tabWidth(w, count);
        int tabsX = x + w - 34 - count * (tabW + 4) + 4;
        int ty = y + 12;
        float pill = animate("tab", tabsX + this.category * (tabW + 4), 18f);
        round(g, pill, ty, pill + tabW, ty + 20, 10, 0x338B7CFF);
        for (int i = 0; i < count; i++) {
            int tx = tabsX + i * (tabW + 4);
            boolean hover = in(mouseX, mouseY, tx, ty, tx + tabW, ty + 20);
            String name = ellipsize(this.categories.get(i).name(), BODY, tabW - 6);
            text(g, name, BODY, tx + (tabW - width(name, BODY)) / 2, ty + 6,
                i == this.category ? TEXT : hover ? SUB : MUTED);
            int index = i;
            hit(tx, ty, tx + tabW, ty + 20, -1, () -> {
                if (this.category != index) {
                    this.category = index;
                    this.scroll = 0;
                    this.scrollTarget = 0;
                }
            });
        }

        // Close.
        int cx = x + w - 26;
        int cy = y + 15;
        boolean closeHover = in(mouseX, mouseY, cx - 3, cy - 3, cx + 13, cy + 13);
        if (closeHover) {
            round(g, cx - 3, cy - 3, cx + 13, cy + 13, 4, SURFACE_HOVER);
        }
        float s = 1f / k;
        line(g, cx + 2, cy + 2, cx + 8, cy + 8, closeHover ? TEXT : MUTED);
        line(g, cx + 8, cy + 2, cx + 2, cy + 8, closeHover ? TEXT : MUTED);
        hit(cx - 3, cy - 3, cx + 13, cy + 13, -1, this::onClose);

        rect(g, x + 1f / k, y + HEADER_H - 4, x + w - 1f / k, y + HEADER_H - 4 + s, BORDER);
    }

    private void drawList(GuiGraphicsExtractor g, Category cat, int selected, int lx, int top, int mouseX, int mouseY) {
        for (int i = 0; i < cat.features().size(); i++) {
            Feature feature = cat.features().get(i);
            int ry = top + 2 + i * (ROW_H + ROW_GAP);
            boolean isSelected = i == selected;
            boolean hover = in(mouseX, mouseY, lx, ry, lx + LIST_W, ry + ROW_H);
            if (isSelected || hover) {
                round(g, lx, ry, lx + LIST_W, ry + ROW_H, 7, isSelected ? SELECTED : SURFACE_HOVER);
            }
            float sel = animate(feature, isSelected ? 1f : 0f, 16f);
            if (sel > 0.01f) {
                round(g, lx, ry + 19 - 9 * sel, lx + 2.5f, ry + 19 + 9 * sel, 1.25f, ACCENT);
            }
            boolean on = feature.enabled().getAsBoolean();
            text(g, ellipsize(feature.name(), BODY, LIST_W - 50), BODY, lx + 11, ry + 8, TEXT);
            text(g, on ? "On" : "Off", SMALL, lx + 11, ry + 22, on ? ACCENT_TOP : FAINT);

            int sx = lx + LIST_W - 10 - 22;
            int sy = ry + 13;
            int index = i;
            hit(lx, ry, lx + LIST_W, ry + ROW_H, -1, () -> {
                selectedFeature.put(cat.name(), index);
                this.scroll = 0;
                this.scrollTarget = 0;
            });
            toggleSwitch(g, sx, sy, 22, 12, animate(feature.enabled(), on ? 1f : 0f, 16f));
            hit(sx - 4, sy - 4, sx + 26, sy + 16, 0, () -> feature.setEnabled().accept(!on));
        }
    }

    private void drawDetail(GuiGraphicsExtractor g, Feature feature, int dx, int top, int right, int bottom,
                            int mouseX, int mouseY) {
        round(g, dx, top, right, bottom, 8, SURFACE);
        int dw = right - dx;
        int pad = 12;

        // Smooth scrolling toward the wheel's target.
        this.scroll += (this.scrollTarget - this.scroll) * Math.min(1f, this.frameSeconds * 16f);
        g.enableScissor(dx, top + 1, right, bottom - 1);
        this.clipTop = top + 1;
        this.clipBottom = bottom - 1;
        int cy = top + pad - (int) Math.round(this.scroll);

        text(g, feature.name(), TITLE, dx + pad, cy, TEXT);
        cy += 18;
        for (String line : wrap(feature.description(), SMALL, dw - 2 * pad, 2)) {
            text(g, line, SMALL, dx + pad, cy, MUTED);
            cy += 10;
        }
        cy += 8;
        rect(g, dx + pad, cy, right - pad, cy + 1f / k, BORDER);
        cy += 6;

        if (feature.options().isEmpty()) {
            text(g, "No options for this feature", SMALL, dx + pad, cy + 4, FAINT);
            cy += 20;
        }
        boolean enabled = feature.enabled().getAsBoolean();
        for (Option option : feature.options()) {
            int rowH = option instanceof Toggle ? TOGGLE_H : SLIDER_H;
            boolean hover = inClip(mouseX, mouseY, dx + 4, cy, right - 4, cy + rowH);
            if (hover && this.dragging == null) {
                round(g, dx + 4, cy, right - 4, cy + rowH, 6, SURFACE_HOVER);
            }
            int label = enabled ? TEXT : SUB;
            switch (option) {
                case Toggle t -> drawToggle(g, t, dx, cy, dw, pad, label);
                case Slider s -> drawSlider(g, s, dx, cy, dw, pad, label);
            }
            cy += rowH;
        }

        this.clipTop = Double.NEGATIVE_INFINITY;
        this.clipBottom = Double.POSITIVE_INFINITY;
        g.disableScissor();

        double content = cy + this.scroll - top + pad;
        double view = bottom - top;
        this.maxScroll = Math.max(0, content - view);
        this.scrollTarget = Mth.clamp(this.scrollTarget, 0, this.maxScroll);
        if (this.maxScroll > 0) {
            double barH = Math.max(16, view * view / content);
            double barY = top + 4 + (view - 8 - barH) * (this.scroll / this.maxScroll);
            round(g, right - 5, (float) barY, right - 3, (float) (barY + barH), 1, FAINT);
        }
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

    private void drawFooter(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        int fy = y + h - FOOTER_H + 9;
        text(g, "/fa  ·  /flawzer  ·  Right Shift", SMALL, x + 14, fy, FAINT);
        String version = FabricLoader.getInstance().getModContainer("flawzer")
            .map(m -> "v" + m.getMetadata().getVersion().getFriendlyString()).orElse("");
        text(g, version, SMALL, x + w - 14 - width(version, SMALL), fy, FAINT);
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

    private static double frac(double mx, double x1, double x2) {
        return Mth.clamp((mx - x1) / (x2 - x1), 0, 1);
    }

    private static double snap(double v, double min, double max, double step) {
        double snapped = min + Math.round((v - min) / step) * step;
        return Math.round(Mth.clamp(snapped, min, max) * 1000.0) / 1000.0;
    }

    private static String format(double v, double step) {
        return step >= 1 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }
}
