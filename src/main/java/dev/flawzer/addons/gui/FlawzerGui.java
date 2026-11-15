package dev.flawzer.addons.gui;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.gui.GuiOptions.Category;
import dev.flawzer.addons.gui.GuiOptions.Feature;
import dev.flawzer.addons.gui.GuiOptions.Option;
import dev.flawzer.addons.gui.GuiOptions.Range;
import dev.flawzer.addons.gui.GuiOptions.Slider;
import dev.flawzer.addons.gui.GuiOptions.Toggle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleConsumer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * The Flawzer Addons menu: categories on the left, a card per feature on the right. Click a card to show its options,
 * click its switch to turn it on or off. Opened with {@code /flawzer} or the menu key (Right Shift by default).
 *
 * <p>Shapes are drawn in physical pixels (the pose is scaled down by the GUI scale), so corners and knobs stay smooth
 * at any GUI scale; text and hit-testing use normal GUI coordinates. Layout and hit areas are rebuilt every frame.
 */
public class FlawzerGui extends Screen {
    private static final int ACCENT = 0xFF3FB8F0;
    private static final int PANEL = 0xFF0F0F15;
    private static final int SIDEBAR = 0xFF14141B;
    private static final int BORDER = 0xFF2A2A37;
    private static final int CARD = 0xFF1A1A22;
    private static final int CARD_HOVER = 0xFF20202A;
    private static final int SELECTED = 0xFF1A2630;
    private static final int ROW_HOVER = 0xFF23232E;
    private static final int DIVIDER = 0xFF272732;
    private static final int TEXT = 0xFFEDEDF3;
    private static final int SUBTEXT = 0xFFC9C9D4;
    private static final int MUTED = 0xFF8A8A9B;
    private static final int FAINT = 0xFF4B4B5A;
    private static final int TRACK = 0xFF2E2E3B;
    private static final int AUTO = 0xFFFFB547;
    private static final int[] CATEGORY_DOTS = {0xFFFF6B6B, 0xFF5BE38C, 0xFFB0B0C0};

    private static final int SIDEBAR_W = 118;
    private static final int HEADER_H = 34;
    private static final int TOGGLE_ROW_H = 22;
    private static final int SLIDER_ROW_H = 30;
    private static final int CARD_GAP = 6;
    private static final long OPEN_NANOS = 180_000_000L;

    /** Remembered between openings. */
    private static int lastCategory;
    private static final Set<String> expanded = new HashSet<>();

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
    /** Hit areas outside this vertical band are dropped (the scrolling list). */
    private double clipTop = Double.NEGATIVE_INFINITY;
    private double clipBottom = Double.POSITIVE_INFINITY;
    private String footer;
    private boolean footerAuto;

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

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        this.frameSeconds = this.lastFrame == 0L ? 0f : Math.min(0.1f, (now - this.lastFrame) / 1e9f);
        this.lastFrame = now;
        this.k = Math.max(1, this.minecraft.getWindow().getGuiScale());
        this.hits.clear();
        this.footer = null;
        this.footerAuto = false;

        float open = Mth.clamp((now - this.openedAt) / (float) OPEN_NANOS, 0f, 1f);
        float eased = 1f - (1f - open) * (1f - open) * (1f - open);
        this.alpha = eased;

        int w = Math.min(this.width - 20, 460);
        int h = Math.min(this.height - 20, 280);
        int x = (this.width - w) / 2;
        int y = (this.height - h) / 2;

        float scale = 0.95f + 0.05f * eased;
        g.pose().pushMatrix();
        g.pose().translate(this.width / 2f, this.height / 2f);
        g.pose().scale(scale, scale);
        g.pose().translate(-this.width / 2f, -this.height / 2f);

        // Window: 1px border, panel, sidebar.
        round(g, x, y, x + w, y + h, 7, BORDER);
        roundPx(g, x * k + 1, y * k + 1, (x + w) * k - 1, (y + h) * k - 1, 7 * k - 1, PANEL);
        roundPx(g, x * k + 1, y * k + 1, (x + SIDEBAR_W) * k, (y + h) * k - 1, 7 * k - 1, SIDEBAR);
        rect(g, x + SIDEBAR_W - 7, y + 1f / k, x + SIDEBAR_W, y + h - 1f / k, SIDEBAR);
        rect(g, x + SIDEBAR_W, y + 1f / k, x + SIDEBAR_W + 1f / k, y + h - 1f / k, BORDER);

        drawSidebar(g, x, y, h, mouseX, mouseY);
        drawContent(g, x + SIDEBAR_W + 14, y, w - SIDEBAR_W - 28, h, mouseX, mouseY);

        // Close button.
        int cx = x + w - 17;
        int cy = y + 9;
        boolean closeHover = mouseX >= cx - 3 && mouseX < cx + 11 && mouseY >= cy - 3 && mouseY < cy + 11;
        if (closeHover) {
            round(g, cx - 3, cy - 3, cx + 11, cy + 11, 3, ROW_HOVER);
        }
        g.text(this.font, "×", cx + 1, cy, c(closeHover ? TEXT : MUTED), false);
        hit(cx - 3, cy - 3, cx + 11, cy + 11, -1, this::onClose);

        g.pose().popMatrix();
    }

    private void drawSidebar(GuiGraphicsExtractor g, int x, int y, int h, int mouseX, int mouseY) {
        // Logo.
        round(g, x + 12, y + 12, x + 28, y + 28, 4, ACCENT);
        g.text(this.font, Component.literal("F").withStyle(ChatFormatting.BOLD), x + 17, y + 16, c(0xFF0B1A22), false);
        g.text(this.font, Component.literal("Flawzer").withStyle(ChatFormatting.BOLD), x + 33, y + 12, c(TEXT), false);
        g.text(this.font, "addons", x + 33, y + 21, c(MUTED), false);

        int iy = y + 44;
        for (int i = 0; i < this.categories.size(); i++) {
            Category cat = this.categories.get(i);
            boolean selected = i == this.category;
            boolean hover = in(mouseX, mouseY, x + 8, iy, x + SIDEBAR_W - 8, iy + 20);
            float sel = animate(cat, selected ? 1f : 0f, 14f);
            if (selected || hover) {
                round(g, x + 8, iy, x + SIDEBAR_W - 8, iy + 20, 4, selected ? SELECTED : ROW_HOVER);
            }
            if (sel > 0.01f) {
                round(g, x + 8, iy + 10 - 6 * sel, x + 10, iy + 10 + 6 * sel, 1, ACCENT);
            }
            circle(g, x + 18, iy + 10, 2.5f, CATEGORY_DOTS[i % CATEGORY_DOTS.length]);
            g.text(this.font, cat.name(), x + 26, iy + 6, c(selected ? TEXT : hover ? SUBTEXT : MUTED), false);
            long on = cat.features().stream().filter(f -> f.enabled().getAsBoolean()).count();
            String count = on + "/" + cat.features().size();
            g.text(this.font, count, x + SIDEBAR_W - 13 - this.font.width(count), iy + 6,
                c(on > 0 ? ACCENT : FAINT), false);
            int index = i;
            hit(x + 8, iy, x + SIDEBAR_W - 8, iy + 20, -1, () -> {
                if (this.category != index) {
                    this.category = index;
                    this.scroll = 0;
                    this.scrollTarget = 0;
                }
            });
            iy += 23;
        }

        smallText(g, "Right Shift · /flawzer", x + 12, y + h - 24, FAINT);
        String version = FabricLoader.getInstance().getModContainer("flawzer")
            .map(m -> "v" + m.getMetadata().getVersion().getFriendlyString()).orElse("");
        smallText(g, version, x + 12, y + h - 13, FAINT);
    }

    private void drawContent(GuiGraphicsExtractor g, int cx, int y, int cw, int h, int mouseX, int mouseY) {
        Category cat = this.categories.get(this.category);
        g.pose().pushMatrix();
        g.pose().translate(cx, y + 12);
        g.pose().scale(1.5f, 1.5f);
        g.text(this.font, Component.literal(cat.name()).withStyle(ChatFormatting.BOLD), 0, 0, c(TEXT), false);
        g.pose().popMatrix();
        long on = cat.features().stream().filter(f -> f.enabled().getAsBoolean()).count();
        g.text(this.font, cat.features().size() + " features · " + on + " on", cx, y + 28, c(MUTED), false);

        int top = y + 42;
        int bottom = y + h - 22;
        int listW = cw - 6;

        // Smooth scrolling toward the wheel's target.
        this.scroll += (this.scrollTarget - this.scroll) * Math.min(1f, this.frameSeconds * 16f);

        g.enableScissor(cx - 2, top, cx + cw + 2, bottom);
        this.clipTop = top;
        this.clipBottom = bottom;
        int cardY = top + 2 - (int) Math.round(this.scroll);
        int total = 2;
        for (Feature feature : cat.features()) {
            int cardH = cardHeight(feature);
            if (cardY + cardH > top && cardY < bottom) {
                drawCard(g, feature, cx, cardY, listW, cardH, mouseX, mouseY);
            }
            cardY += cardH + CARD_GAP;
            total += cardH + CARD_GAP;
        }
        this.clipTop = Double.NEGATIVE_INFINITY;
        this.clipBottom = Double.POSITIVE_INFINITY;
        g.disableScissor();

        this.maxScroll = Math.max(0, total - (bottom - top));
        this.scrollTarget = Mth.clamp(this.scrollTarget, 0, this.maxScroll);
        if (this.maxScroll > 0) {
            double view = bottom - top;
            double barH = Math.max(16, view * view / total);
            double barY = top + (view - barH) * (this.scroll / this.maxScroll);
            round(g, cx + cw - 2, (float) barY, cx + cw, (float) (barY + barH), 1, FAINT);
        }

        // Footer: what the hovered thing does.
        rect(g, cx, bottom + 4, cx + cw, bottom + 4 + 1f / k, DIVIDER);
        int fx = cx;
        if (this.footerAuto) {
            fx += chip(g, fx, bottom + 9) + 5;
        }
        String text = this.footer != null ? this.footer : "Click a card for its options · Scroll for more · Esc to close";
        g.text(this.font, ellipsize(text, cx + cw - fx), fx, bottom + 10, c(this.footer != null ? SUBTEXT : FAINT), false);
    }

    private int cardHeight(Feature feature) {
        if (!expanded.contains(feature.name()) || feature.options().isEmpty()) {
            return HEADER_H;
        }
        int h = HEADER_H + 4;
        for (Option option : feature.options()) {
            h += option instanceof Toggle ? TOGGLE_ROW_H : SLIDER_ROW_H;
        }
        return h + 4;
    }

    private void drawCard(GuiGraphicsExtractor g, Feature feature, int x, int y, int w, int h, int mouseX, int mouseY) {
        boolean enabled = feature.enabled().getAsBoolean();
        boolean open = expanded.contains(feature.name()) && !feature.options().isEmpty();
        boolean headerHover = inList(mouseX, mouseY, x, y, x + w, y + HEADER_H);
        round(g, x, y, x + w, y + h, 5, headerHover ? CARD_HOVER : CARD);
        float on = animate(feature, enabled ? 1f : 0f, 16f);
        if (on > 0.01f) {
            round(g, x, y + 8, x + 2, y + HEADER_H - 8, 1, blend(CARD, ACCENT, on));
        }

        g.text(this.font, Component.literal(feature.name()).withStyle(ChatFormatting.BOLD), x + 11, y + 7, c(TEXT), false);
        g.text(this.font, ellipsize(feature.description(), w - 70), x + 11, y + 19, c(MUTED), false);

        int pillX = x + w - 12 - 24;
        pill(g, pillX, y + 11, 24, 12, on);
        if (!feature.options().isEmpty()) {
            chevron(g, pillX - 11, y + 17, open, headerHover ? SUBTEXT : FAINT);
        }
        // Later hits win, so the switch is added after the header it sits on.
        hit(x, y, x + w, y + HEADER_H, -1, () -> {
            if (!feature.options().isEmpty() && !expanded.remove(feature.name())) {
                expanded.add(feature.name());
            }
        });
        hit(pillX - 3, y + 6, pillX + 27, y + HEADER_H - 6, 0, () -> feature.setEnabled().accept(!enabled));
        if (headerHover) {
            this.footer = feature.description();
        }
        if (!open) {
            return;
        }

        rect(g, x + 10, y + HEADER_H, x + w - 10, y + HEADER_H + 1f / k, DIVIDER);
        int oy = y + HEADER_H + 4;
        for (Option option : feature.options()) {
            int rowH = option instanceof Toggle ? TOGGLE_ROW_H : SLIDER_ROW_H;
            boolean hover = inList(mouseX, mouseY, x + 6, oy, x + w - 6, oy + rowH);
            if (hover && this.dragging == null) {
                round(g, x + 6, oy, x + w - 6, oy + rowH, 4, ROW_HOVER);
            }
            if (hover) {
                this.footer = option.description();
                this.footerAuto = option instanceof Toggle toggle && toggle.auto();
            }
            int label = enabled ? SUBTEXT : MUTED;
            switch (option) {
                case Toggle t -> drawToggle(g, t, x, oy, w, label);
                case Slider s -> drawSlider(g, s, x, oy, w, label);
                case Range r -> drawRange(g, r, x, oy, w, label);
            }
            oy += rowH;
        }
    }

    private void drawToggle(GuiGraphicsExtractor g, Toggle t, int x, int y, int w, int label) {
        boolean value = t.get().getAsBoolean();
        g.text(this.font, t.name(), x + 16, y + 7, c(label), false);
        if (t.auto()) {
            chip(g, x + 16 + this.font.width(t.name()) + 6, y + 6);
        }
        int px = x + w - 12 - 20;
        pill(g, px, y + 6, 20, 10, animate(t, value ? 1f : 0f, 16f));
        hit(x + 6, y, x + w - 6, y + TOGGLE_ROW_H, 0, () -> t.set().accept(!value));
    }

    private void drawSlider(GuiGraphicsExtractor g, Slider s, int x, int y, int w, int label) {
        double value = s.get().getAsDouble();
        g.text(this.font, s.name(), x + 16, y + 5, c(label), false);
        String shown = format(value, s.step()) + s.unit();
        g.text(this.font, shown, x + w - 12 - this.font.width(shown), y + 5, c(ACCENT), false);
        int tx1 = x + 16;
        int tx2 = x + w - 14;
        float t = (float) ((value - s.min()) / (s.max() - s.min()));
        float kx = tx1 + (tx2 - tx1) * t;
        round(g, tx1, y + 19, tx2, y + 22, 1.5f, TRACK);
        round(g, tx1, y + 19, kx, y + 22, 1.5f, ACCENT);
        knob(g, kx, y + 20.5f);
        hit(x + 6, y, x + w - 6, y + SLIDER_ROW_H, 0, null,
            mx -> s.set().accept(snap(s.min() + (s.max() - s.min()) * frac(mx, tx1, tx2), s.min(), s.max(), s.step())));
    }

    private void drawRange(GuiGraphicsExtractor g, Range r, int x, int y, int w, int label) {
        double lo = r.lower().getAsDouble();
        double hi = r.upper().getAsDouble();
        g.text(this.font, r.name(), x + 16, y + 5, c(label), false);
        String shown = format(lo, r.step()) + " – " + format(hi, r.step()) + r.unit();
        g.text(this.font, shown, x + w - 12 - this.font.width(shown), y + 5, c(ACCENT), false);
        int tx1 = x + 16;
        int tx2 = x + w - 14;
        float lx = tx1 + (tx2 - tx1) * (float) ((lo - r.min()) / (r.max() - r.min()));
        float hx = tx1 + (tx2 - tx1) * (float) ((hi - r.min()) / (r.max() - r.min()));
        round(g, tx1, y + 19, tx2, y + 22, 1.5f, TRACK);
        round(g, lx, y + 19, Math.max(hx, lx + 1f / this.k), y + 22, 1.5f, ACCENT);
        knob(g, lx, y + 20.5f);
        knob(g, hx, y + 20.5f);
        // The knob nearer the click is the one dragged; when they overlap, the side of the click decides.
        hit(x + 6, y, x + w - 6, y + SLIDER_ROW_H, 0, null, new DoubleConsumer() {
            Boolean upper;

            @Override
            public void accept(double mx) {
                double v = snap(r.min() + (r.max() - r.min()) * frac(mx, tx1, tx2), r.min(), r.max(), r.step());
                double curLo = r.lower().getAsDouble();
                double curHi = r.upper().getAsDouble();
                if (this.upper == null) {
                    double dLo = Math.abs(v - curLo);
                    double dHi = Math.abs(v - curHi);
                    this.upper = dHi < dLo || (dHi == dLo && v > curHi);
                }
                if (this.upper) {
                    r.setUpper().accept(Math.max(v, curLo));
                } else {
                    r.setLower().accept(Math.min(v, curHi));
                }
            }
        });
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

    // ---------------------------------------------------------------------------------------------- widgets

    private void pill(GuiGraphicsExtractor g, float x, float y, float w, float h, float t) {
        round(g, x, y, x + w, y + h, h / 2f, blend(TRACK, ACCENT, t));
        float r = h / 2f - 1.5f;
        circle(g, x + h / 2f + (w - h) * t, y + h / 2f, r, 0xFFFFFFFF);
    }

    private void knob(GuiGraphicsExtractor g, float x, float y) {
        circle(g, x, y, 4.5f, ACCENT);
        circle(g, x, y, 2.5f, 0xFFFFFFFF);
    }

    /** Small "AUTO" tag for options that click or turn for you. Returns its width. */
    private int chip(GuiGraphicsExtractor g, int x, int y) {
        int w = (int) Math.ceil(this.font.width("AUTO") * 0.75f) + 6;
        round(g, x, y, x + w, y + 9, 2, (AUTO & 0x00FFFFFF) | 0x33000000);
        g.pose().pushMatrix();
        g.pose().translate(x + 3, y + 2);
        g.pose().scale(0.75f, 0.75f);
        g.text(this.font, "AUTO", 0, 0, c(AUTO), false);
        g.pose().popMatrix();
        return w;
    }

    private void chevron(GuiGraphicsExtractor g, float cx, float cy, boolean down, int color) {
        g.pose().pushMatrix();
        g.pose().scale(1f / this.k, 1f / this.k);
        int s = Math.round(3 * this.k);
        int x0 = Math.round(cx * this.k);
        int y0 = Math.round(cy * this.k);
        for (int i = 0; i < s; i++) {
            if (down) {
                g.fill(x0 - s + i, y0 - s / 2 + i, x0 + s - i, y0 - s / 2 + i + 1, c(color));
            } else {
                g.fill(x0 - s / 2 + i, y0 - s + i, x0 - s / 2 + i + 1, y0 + s - i, c(color));
            }
        }
        g.pose().popMatrix();
    }

    private void smallText(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(0.75f, 0.75f);
        g.text(this.font, s, 0, 0, c(color), false);
        g.pose().popMatrix();
    }

    // ------------------------------------------------------------------------------------------- primitives

    private void rect(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, int color) {
        g.pose().pushMatrix();
        g.pose().scale(1f / this.k, 1f / this.k);
        g.fill(Math.round(x1 * this.k), Math.round(y1 * this.k), Math.round(x2 * this.k), Math.round(y2 * this.k), c(color));
        g.pose().popMatrix();
    }

    private void round(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, float r, int color) {
        roundPx(g, Math.round(x1 * this.k), Math.round(y1 * this.k), Math.round(x2 * this.k), Math.round(y2 * this.k),
            Math.round(r * this.k), color);
    }

    /** Rounded rectangle in physical pixels, filled one row at a time through the corners. */
    private void roundPx(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int r, int color) {
        if (x2 <= x1 || y2 <= y1) {
            return;
        }
        r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
        int col = c(color);
        g.pose().pushMatrix();
        g.pose().scale(1f / this.k, 1f / this.k);
        g.fill(x1, y1 + r, x2, y2 - r, col);
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt(r * r - dy * dy));
            g.fill(x1 + inset, y1 + i, x2 - inset, y1 + i + 1, col);
            g.fill(x1 + inset, y2 - i - 1, x2 - inset, y2 - i, col);
        }
        g.pose().popMatrix();
    }

    private void circle(GuiGraphicsExtractor g, float cx, float cy, float radius, int color) {
        float r = radius * this.k;
        float px = cx * this.k;
        float py = cy * this.k;
        int col = c(color);
        g.pose().pushMatrix();
        g.pose().scale(1f / this.k, 1f / this.k);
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

    private boolean inList(double mx, double my, double x1, double y1, double x2, double y2) {
        return in(mx, my, x1, Math.max(y1, this.clipTop), x2, Math.min(y2, this.clipBottom));
    }

    /** Eases the value kept for {@code key} toward {@code target}; starts at the target the first time. */
    private float animate(Object key, float target, float speed) {
        float value = this.anim.getOrDefault(key, target);
        value += (target - value) * Math.min(1f, this.frameSeconds * speed);
        if (Math.abs(target - value) < 0.002f) {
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

    private String ellipsize(String s, int maxWidth) {
        if (this.font.width(s) <= maxWidth) {
            return s;
        }
        int end = s.length();
        while (end > 0 && this.font.width(s.substring(0, end) + "…") > maxWidth) {
            end--;
        }
        return s.substring(0, end).stripTrailing() + "…";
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
