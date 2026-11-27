package dev.flawzer.addons.feature.misc;

import dev.flawzer.addons.compat.HudText;
import dev.flawzer.addons.config.FlawzerConfig;
import dev.flawzer.addons.feature.visuals.PacketHud;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * The HUD elements /fs hud can move and resize: where each one is drawn, how big, and a sample to show while editing.
 * Positions are GUI pixels from the top left; {@link #UNSET} means the element's default spot for this screen size.
 * Every position is kept on screen, so a smaller window or a bigger GUI scale never pushes an element off it.
 */
public final class HudElements {
    public static final int UNSET = Integer.MIN_VALUE;
    public static final float MIN_SCALE = 0.5F;
    public static final float MAX_SCALE = 4.0F;
    public static final float SCALE_STEP = 0.1F;

    private HudElements() {
    }

    public abstract static class Element {
        private final String name;

        Element(String name) {
            this.name = name;
        }

        public String name() {
            return this.name;
        }

        /** Its feature is switched on. */
        public abstract boolean on();

        /** The lines drawn now, or a sample when it has nothing to show (for the editor). */
        public abstract List<String> sample();

        abstract int rawX();

        abstract int rawY();

        abstract void store(int x, int y);

        abstract int defaultX(int screenW, int w);

        abstract int defaultY(int screenH, int h);

        /** How big it is drawn (1 = normal). */
        public abstract float scale();

        abstract void storeScale(float scale);

        /** Draws {@code lines} at x, y at its size. */
        public void draw(HudText.Sink out, List<String> lines, int x, int y) {
            out.push(x, y, this.scale());
            drawLines(out, lines, 0, 0);
            out.pop();
        }

        /** Width and height on screen, at its size. */
        public int[] size() {
            int[] wh = HudElements.size(this.sample());
            float s = this.scale();
            return new int[]{Math.round(wh[0] * s), Math.round(wh[1] * s)};
        }

        /** Top left on a screen of this size, kept on screen. */
        public int[] pos(int screenW, int screenH) {
            int[] wh = this.size();
            int px = this.rawX() == UNSET ? this.defaultX(screenW, wh[0]) : this.rawX();
            int py = this.rawY() == UNSET ? this.defaultY(screenH, wh[1]) : this.rawY();
            return new int[]{Math.max(0, Math.min(px, screenW - wh[0])), Math.max(0, Math.min(py, screenH - wh[1]))};
        }

        /** Moves its top left to x, y (kept on screen). */
        public void moveTo(int x, int y, int screenW, int screenH) {
            int[] wh = this.size();
            this.store(Math.max(0, Math.min(x, screenW - wh[0])), Math.max(0, Math.min(y, screenH - wh[1])));
        }

        /** Bigger (steps > 0) or smaller, a tenth per step, keeping its top left where it is. */
        public void resize(int steps, int screenW, int screenH) {
            int[] at = this.pos(screenW, screenH);
            float s = Math.round((this.scale() + steps * SCALE_STEP) * 10) / 10.0F;
            this.storeScale(Math.max(MIN_SCALE, Math.min(MAX_SCALE, s)));
            this.moveTo(at[0], at[1], screenW, screenH);
        }

        /** Back to its default spot and size. */
        public void reset() {
            this.storeScale(1.0F);
            this.store(UNSET, UNSET);
        }
    }

    /** Width and height of these lines at normal size. */
    public static int[] size(List<String> lines) {
        var font = Minecraft.getInstance().font;
        int w = 0;
        for (String line : lines) {
            w = Math.max(w, font.width(line));
        }
        return new int[]{w, Math.max(lines.size() * 10 - 1, 0)};
    }

    public static void drawLines(HudText.Sink out, List<String> lines, int x, int y) {
        for (String line : lines) {
            out.text(line, x, y, -1);
            y += 10;
        }
    }

    private static float clampScale(float s) {
        return s > 0 ? Math.max(MIN_SCALE, Math.min(MAX_SCALE, s)) : 1.0F;
    }

    public static final Element PACKET_HUD = new Element("Packet Safety HUD") {
        @Override
        public boolean on() {
            return FlawzerConfig.INSTANCE.packetHud;
        }

        @Override
        public List<String> sample() {
            String[] now = PacketHud.lines(System.currentTimeMillis());
            if (now.length > 0) {
                return List.of(now);
            }
            return List.of("§b[FS] §7Packets, last 1 s", "§7Swaps §f0 §7Uses §f0 §7Clicks §f0", "§7  by FSM: §f0 §7/ §f0 §7/ §f0",
                "§aNo 0-tick swaps", "§70-tick swaps this session: 0");
        }

        @Override
        int rawX() {
            return FlawzerConfig.INSTANCE.packetHudX;
        }

        @Override
        int rawY() {
            return FlawzerConfig.INSTANCE.packetHudY;
        }

        @Override
        void store(int x, int y) {
            FlawzerConfig.INSTANCE.packetHudX = x == UNSET ? 4 : x;
            FlawzerConfig.INSTANCE.packetHudY = y == UNSET ? 40 : y;
        }

        @Override
        int defaultX(int screenW, int w) {
            return 4;
        }

        @Override
        int defaultY(int screenH, int h) {
            return 40;
        }

        @Override
        public float scale() {
            return clampScale(FlawzerConfig.INSTANCE.packetHudScale);
        }

        @Override
        void storeScale(float scale) {
            FlawzerConfig.INSTANCE.packetHudScale = scale;
        }
    };

    public static final Element CURRENT_CHAT = new Element("Current Chat Display") {
        @Override
        public boolean on() {
            return FlawzerConfig.INSTANCE.currentChatDisplay;
        }

        @Override
        public List<String> sample() {
            String line = CurrentChatDisplay.line();
            return List.of(line != null ? line : "§aChat: §9Party §a(3 members)");
        }

        @Override
        int rawX() {
            return FlawzerConfig.INSTANCE.currentChatX;
        }

        @Override
        int rawY() {
            return FlawzerConfig.INSTANCE.currentChatY;
        }

        @Override
        void store(int x, int y) {
            FlawzerConfig.INSTANCE.currentChatX = x;
            FlawzerConfig.INSTANCE.currentChatY = y;
        }

        // SkyHanni's default: 3 from the left, 21 from the bottom (just above the chat box).
        @Override
        int defaultX(int screenW, int w) {
            return 3;
        }

        @Override
        int defaultY(int screenH, int h) {
            return screenH - 21 - h;
        }

        @Override
        public float scale() {
            return clampScale(FlawzerConfig.INSTANCE.currentChatScale);
        }

        @Override
        void storeScale(float scale) {
            FlawzerConfig.INSTANCE.currentChatScale = scale;
        }
    };

    public static final Element QUIVER = new Element("Quiver Display") {
        @Override
        public boolean on() {
            return FlawzerConfig.INSTANCE.quiverDisplay;
        }

        @Override
        public List<String> sample() {
            return List.of(Quiver.displayText());
        }

        @Override
        int rawX() {
            return FlawzerConfig.INSTANCE.quiverX;
        }

        @Override
        int rawY() {
            return FlawzerConfig.INSTANCE.quiverY;
        }

        @Override
        void store(int x, int y) {
            FlawzerConfig.INSTANCE.quiverX = x;
            FlawzerConfig.INSTANCE.quiverY = y;
        }

        // Right of the hotbar, level with it.
        @Override
        int defaultX(int screenW, int w) {
            return screenW / 2 + 96;
        }

        @Override
        int defaultY(int screenH, int h) {
            return screenH - 15;
        }

        @Override
        public float scale() {
            return clampScale(FlawzerConfig.INSTANCE.quiverScale);
        }

        @Override
        void storeScale(float scale) {
            FlawzerConfig.INSTANCE.quiverScale = scale;
        }
    };

    /** What /fs hud shows (the Packet Safety HUD is left out: it is placed with its own X and Y sliders). */
    public static final List<Element> ALL = List.of(CURRENT_CHAT, QUIVER);
}
