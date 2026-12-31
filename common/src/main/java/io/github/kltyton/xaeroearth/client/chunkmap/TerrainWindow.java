package io.github.kltyton.xaeroearth.client.chunkmap;

/** A reusable, nearest-first traversal of square model tiles around a moving focus. */
public final class TerrainWindow {
    public static final int DEFAULT_RADIUS = 1024;
    public static final int MAX_RADIUS = 2048;
    static final int TILE = 32;
    // Snapping the focus and testing the tile center each costs half a diagonal.
    // Include the 12-block display hysteresis so the previous image can be replaced.
    private static final int PAD = 58;
    private static final int EXTENT = (MAX_RADIUS + PAD) / TILE;
    private static final int[] OFFSETS = offsets();
    private final int x, z, maxRank;

    TerrainWindow(double x, double z, double radius) {
        this.x = cell(x);
        this.z = cell(z);
        this.maxRank = limit(radius);
    }

    private static int cell(double value) { return (int) Math.floor(value / TILE); }

    private static int limit(double radius) {
        int reach = (int) Math.ceil(Math.min(MAX_RADIUS, radius) / 16) * 16 + PAD;
        return reach * reach / (TILE * TILE);
    }

    boolean inside(MapFootprint footprint) {
        long reach = (long) Math.sqrt(maxRank);
        return footprint.covers((x - reach) * TILE, (z - reach) * TILE,
                (x + reach + 1) * TILE, (z + reach + 1) * TILE);
    }

    boolean matches(double x, double z, double radius) {
        return this.x == cell(x) && this.z == cell(z) && maxRank == limit(radius);
    }

    boolean contains(int tx, int tz) {
        return Math.abs((long) tx - x) <= EXTENT && Math.abs((long) tz - z) <= EXTENT && rank(tx, tz) <= maxRank;
    }

    int rank(int tx, int tz) {
        int dx = tx - x, dz = tz - z;
        return dx * dx + dz * dz;
    }

    int x(int index) { return x + (OFFSETS[index] >> 16); }
    int z(int index) { return z + (short) OFFSETS[index]; }
    boolean has(int index) { return index < OFFSETS.length && rank(x(index), z(index)) <= maxRank; }

    // Counting sort once, with stable Z/X order on equal radii and no boxed per-tile records.
    private static int[] offsets() {
        int[] starts = new int[limit(MAX_RADIUS) + 1];
        for (int z = -EXTENT; z <= EXTENT; z++) for (int x = -EXTENT; x <= EXTENT; x++) {
            int r = x * x + z * z;
            if (r < starts.length) starts[r]++;
        }
        int size = 0;
        for (int i = 0; i < starts.length; i++) {
            int n = starts[i];
            starts[i] = size;
            size += n;
        }
        int[] indices = new int[size];
        for (int z = -EXTENT; z <= EXTENT; z++) for (int x = -EXTENT; x <= EXTENT; x++) {
            int r = x * x + z * z;
            if (r < starts.length) indices[starts[r]++] = (x << 16) | (z & 0xffff);
        }
        return indices;
    }
}
