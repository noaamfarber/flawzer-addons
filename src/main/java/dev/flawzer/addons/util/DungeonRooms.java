package dev.flawzer.addons.util;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;

/**
 * The Hypixel dungeon room grid, ported from ZACA's DungeonRooms: a 6x6 grid of 32-block cells starting at x/z -200,
 * with a one-block gap between cells. Two neighbouring cells are one room when the gap between them has blocks in it.
 */
public final class DungeonRooms {
    public static final int ORIGIN = -200;
    public static final int CELL = 32;
    public static final int GRID = 6;
    private static final int[] PROBE_OFFSETS = {-8, 8};
    private static final int MIN_Y = 12;
    private static final int MAX_Y = 140;
    private static ClientLevel cachedLevel;
    /** False when the last {@link #roomCells} could not tell whether a neighbour joins (its chunk not loaded yet). */
    private static boolean lastComplete = true;
    private static final Map<Integer, Boolean> joined = new HashMap<>();

    private DungeonRooms() {
    }

    /** The cell column/row a block coordinate is in, or -1 outside the grid. */
    public static int cellOf(int coord) {
        int cell = Math.floorDiv(coord - ORIGIN, CELL);
        return cell >= 0 && cell < GRID ? cell : -1;
    }

    /** True on the one-block gap between two cells. */
    public static boolean inGap(int coord) {
        return Math.floorMod(coord - ORIGIN, CELL) == 31;
    }

    public static int key(int cx, int cz) {
        return cx * GRID + cz;
    }

    /** Whether the last {@link #roomCells} knew the whole room (every border it checked was loaded). */
    public static boolean lastComplete() {
        return lastComplete;
    }

    /** Every cell of the room that contains cell (cx, cz). */
    public static Set<Integer> roomCells(ClientLevel level, int cx, int cz) {
        if (level != cachedLevel) {
            cachedLevel = level;
            joined.clear();
        }
        lastComplete = true;
        Set<Integer> cells = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        cells.add(key(cx, cz));
        queue.add(new int[]{cx, cz});
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            tryJoin(level, c[0], c[1], c[0] + 1, c[1], cells, queue);
            tryJoin(level, c[0], c[1], c[0] - 1, c[1], cells, queue);
            tryJoin(level, c[0], c[1], c[0], c[1] + 1, cells, queue);
            tryJoin(level, c[0], c[1], c[0], c[1] - 1, cells, queue);
        }
        return cells;
    }

    private static void tryJoin(ClientLevel level, int cx, int cz, int nx, int nz, Set<Integer> cells, ArrayDeque<int[]> queue) {
        if (nx >= 0 && nz >= 0 && nx < GRID && nz < GRID && !cells.contains(key(nx, nz)) && isJoined(level, cx, cz, nx, nz)) {
            cells.add(key(nx, nz));
            queue.add(new int[]{nx, nz});
        }
    }

    private static boolean isJoined(ClientLevel level, int ax, int az, int bx, int bz) {
        if (bx < ax || bz < az) {
            return isJoined(level, bx, bz, ax, az);
        }
        boolean horizontal = bx != ax;
        int cacheKey = key(ax, az) * 2 + (horizontal ? 0 : 1);
        Boolean cached = joined.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        int centerX = ORIGIN + ax * CELL + 15;
        int centerZ = ORIGIN + az * CELL + 15;
        int edgeX = ORIGIN + ax * CELL + CELL - 1;
        int edgeZ = ORIGIN + az * CELL + CELL - 1;
        boolean result = false;
        for (int offset : PROBE_OFFSETS) {
            int x = horizontal ? edgeX : centerX + offset;
            int z = horizontal ? centerZ + offset : edgeZ;
            if (!level.hasChunk(x >> 4, z >> 4)) {
                // Not loaded yet: unknown, so the room may be bigger than it looks.
                lastComplete = false;
                return false;
            }
            if (!isColumnAir(level, x, z)) {
                result = true;
            }
        }
        joined.put(cacheKey, result);
        return result;
    }

    private static boolean isColumnAir(ClientLevel level, int x, int z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = MIN_Y; y <= MAX_Y; y++) {
            if (!level.getBlockState(pos.set(x, y, z)).isAir()) {
                return false;
            }
        }
        return true;
    }
}
