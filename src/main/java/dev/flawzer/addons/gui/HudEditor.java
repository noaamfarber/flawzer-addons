package dev.flawzer.addons.gui;

import dev.flawzer.addons.compat.Compat;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.misc.HudElements;
import dev.flawzer.addons.feature.misc.HudElements.Element;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * /fs hud: every movable HUD element drawn as a sample in a box. Hold left-click on one to move it, scroll over it to
 * make it bigger (up) or smaller (down), right-click it to open its settings in the menu. Along the top, as in
 * NoammAddons: a grid (on/off, - and + for its size, 5 to 50 px) that moves snap to, with lines through the middle of
 * the screen to center things on, and Reset (click twice) to put every element back. Escape saves and closes. Only
 * draws: it sends nothing.
 */
public final class HudEditor extends Screen {
    private static final int LEFT = com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
    private static final int RIGHT = com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;
    private static final int BUTTON_H = 20;
    /** An element's middle this close to the screen's middle sticks to it. */
    private static final int CENTER_SNAP = 4;

    private record Button(int x, int y, int w, String label, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= this.x && mx < this.x + this.w && my >= this.y && my < this.y + BUTTON_H;
        }
    }

    private final Screen parent;
    private Element dragging;
    private double grabX;
    private double grabY;
    private boolean resetArmed;
    /** The last mouse press: "button at x,y -> what it did" (the playtest). */
    private String lastClick = "";

    public HudEditor(Screen parent) {
        super(Component.literal("FSM HUD"));
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // No blur: the HUD is placed over the game as it will be seen.
    }

    public static int gridSize() {
        return Math.max(5, Math.min(50, FlawzerConfig.INSTANCE.hudGridSize));
    }

    private List<Button> buttons() {
        FlawzerConfig c = FlawzerConfig.INSTANCE;
        // Along the top, under the title: the bottom is where the hotbar-side displays sit.
        int y = 18;
        int total = 90 + 4 + 24 + 4 + 24 + 4 + 70;
        int x = (this.width - total) / 2;
        List<Button> list = new ArrayList<>();
        list.add(new Button(x, y, 90, c.hudGrid ? "§aGrid: ON §7(" + gridSize() + "px)" : "§7Grid: OFF", () -> {
            c.hudGrid = !c.hudGrid;
            FlawzerConfig.save();
        }));
        x += 94;
        list.add(new Button(x, y, 24, "§7-", () -> {
            c.hudGridSize = Math.max(5, gridSize() - 5);
            c.hudGrid = true;
            FlawzerConfig.save();
        }));
        x += 28;
        list.add(new Button(x, y, 24, "§7+", () -> {
            c.hudGridSize = Math.min(50, gridSize() + 5);
            c.hudGrid = true;
            FlawzerConfig.save();
        }));
        x += 28;
        list.add(new Button(x, y, 70, this.resetArmed ? "§c§lConfirm?" : "§cReset", () -> {
            if (this.resetArmed) {
                for (Element e : HudElements.ALL) {
                    e.reset();
                }
                FlawzerConfig.save();
                this.resetArmed = false;
            } else {
                this.resetArmed = true;
            }
        }));
        return list;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        var sink = Compat.sink(g);
        if (this.dragging != null) {
            // Follow the mouse every frame while left-click is held (not only on drag events).
            this.dragTo(this.dragging, mouseX - this.grabX, mouseY - this.grabY);
        }
        if (FlawzerConfig.INSTANCE.hudGrid) {
            this.drawGrid(g);
        }
        g.centeredText(this.font, "§bFSM HUD §7- drag: move, scroll: size, right-click: settings, Esc: save",
            this.width / 2, 6, -1);
        Element hovered = this.dragging != null ? this.dragging : this.at(mouseX, mouseY);
        for (Element e : HudElements.ALL) {
            int[] at = e.pos(this.width, this.height);
            int[] wh = e.size();
            g.fill(at[0] - 2, at[1] - 2, at[0] + wh[0] + 2, at[1] + wh[1] + 2,
                e == this.dragging ? 0x6055FFFF : e == hovered ? 0x50FFFFFF : 0x40000000);
            g.outline(at[0] - 2, at[1] - 2, wh[0] + 4, wh[1] + 4, e.on() ? 0xFF55FFFF : 0xFF777777);
            e.draw(sink, e.sample(), at[0], at[1]);
            String label = e.name() + (e.on() ? "" : " §8(off)");
            int labelY = at[1] - 12 >= 16 ? at[1] - 12 : at[1] + wh[1] + 4;
            g.text(this.font, "§7" + label, at[0], labelY, -1, true);
        }
        if (hovered != null) {
            // Where it is and how big, as NoammAddons shows it.
            int[] at = hovered.pos(this.width, this.height);
            String info = String.format(Locale.ROOT, "§7(%d, %d) §7@ §f%.1fx", at[0], at[1], hovered.scale());
            g.text(this.font, info, Math.min(mouseX + 8, this.width - this.font.width(info) - 2),
                Math.max(2, mouseY - 12), -1, true);
        }
        for (Button b : this.buttons()) {
            boolean hover = b.contains(mouseX, mouseY);
            g.fill(b.x(), b.y(), b.x() + b.w(), b.y() + BUTTON_H, hover ? 0xC0303040 : 0xC0101018);
            g.outline(b.x(), b.y(), b.w(), BUTTON_H, hover ? 0xFF55FFFF : 0xFF505060);
            g.centeredText(this.font, b.label(), b.x() + b.w() / 2, b.y() + 6, -1);
        }
    }

    /** Faint lines every grid step, and brighter ones through the middle of the screen. */
    private void drawGrid(GuiGraphicsExtractor g) {
        int step = gridSize();
        for (int x = 0; x <= this.width; x += step) {
            g.fill(x, 0, x + 1, this.height, 0x1EFFFFFF);
        }
        for (int y = 0; y <= this.height; y += step) {
            g.fill(0, y, this.width, y + 1, 0x1EFFFFFF);
        }
        g.fill(this.width / 2, 0, this.width / 2 + 1, this.height, 0x90FFFFFF);
        g.fill(0, this.height / 2, this.width, this.height / 2 + 1, 0x90FFFFFF);
    }

    private Element at(double x, double y) {
        for (Element e : HudElements.ALL.reversed()) {
            int[] at = e.pos(this.width, this.height);
            int[] wh = e.size();
            if (x >= at[0] - 2 && x < at[0] + wh[0] + 2 && y >= at[1] - 2 && y < at[1] + wh[1] + 2) {
                return e;
            }
        }
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        this.lastClick = event.button() + " at " + (int) event.x() + "," + (int) event.y();
        // A display under the mouse comes first; the buttons only where there is none.
        if (event.button() == LEFT && at(event.x(), event.y()) == null) {
            for (Button b : this.buttons()) {
                if (b.contains(event.x(), event.y())) {
                    boolean wasReset = b.label().contains("Reset") || b.label().contains("Confirm");
                    b.action().run();
                    if (!wasReset) {
                        this.resetArmed = false;
                    }
                    return true;
                }
            }
        }
        this.resetArmed = false;
        Element e = at(event.x(), event.y());
        if (e == null) {
            return super.mouseClicked(event, doubleClick);
        }
        if (event.button() == RIGHT) {
            this.openSettings(e);
            return true;
        }
        if (event.button() != LEFT) {
            return false;
        }
        int[] at = e.pos(this.width, this.height);
        this.lastClick += " -> dragging " + e.name();
        this.dragging = e;
        this.grabX = event.x() - at[0];
        this.grabY = event.y() - at[1];
        return true;
    }

    /** The menu, opened on this element's card; Escape there comes back here. */
    public void openSettings(Element e) {
        FlawzerConfig.save();
        Compat.setScreen(this.minecraft, FlawzerGui.openAt(this, e.name()));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (this.dragging != null) {
            this.dragTo(this.dragging, event.x() - this.grabX, event.y() - this.grabY);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    /** Moves {@code e}'s top left to x, y: onto the grid when it is on, and onto the screen's middle when close to it. */
    private void dragTo(Element e, double x, double y) {
        int[] wh = e.size();
        int nx = (int) Math.round(x);
        int ny = (int) Math.round(y);
        if (FlawzerConfig.INSTANCE.hudGrid) {
            int step = gridSize();
            nx = Math.round((float) nx / step) * step;
            ny = Math.round((float) ny / step) * step;
            int cx = this.width / 2 - wh[0] / 2;
            int cy = this.height / 2 - wh[1] / 2;
            if (Math.abs(x - cx) <= Math.max(CENTER_SNAP, step / 2.0)) {
                nx = cx;
            }
            if (Math.abs(y - cy) <= Math.max(CENTER_SNAP, step / 2.0)) {
                ny = cy;
            }
        }
        e.moveTo(nx, ny, this.width, this.height);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (this.dragging != null) {
            this.dragging = null;
            FlawzerConfig.save();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        Element e = this.dragging != null ? this.dragging : at(mouseX, mouseY);
        if (e == null || scrollY == 0) {
            return false;
        }
        e.resize(scrollY > 0 ? 1 : -1, this.width, this.height);
        FlawzerConfig.save();
        return true;
    }

    public String lastClickForTest() {
        return this.lastClick;
    }

    /** Moves an element as a drag would, grid and all (the playtest). */
    public void moveForTest(Element e, int x, int y) {
        this.dragTo(e, x, y);
    }

    /** Clicks the bottom button whose label contains {@code text} (the playtest). */
    public boolean clickButtonForTest(String text) {
        for (Button b : this.buttons()) {
            if (b.label().contains(text)) {
                return this.mouseClicked(new MouseButtonEvent(b.x() + 2, b.y() + 2,
                    new net.minecraft.client.input.MouseButtonInfo(LEFT, 0)), false);
            }
        }
        return false;
    }

    @Override
    public void onClose() {
        FlawzerConfig.save();
        Compat.setScreen(this.minecraft, this.parent);
    }
}
