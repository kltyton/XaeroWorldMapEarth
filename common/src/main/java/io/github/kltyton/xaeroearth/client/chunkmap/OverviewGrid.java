package io.github.kltyton.xaeroearth.client.chunkmap;

import java.util.Collection;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CancellationException;

/** One immutable 32 x 32 chunk summary per occupied Anvil region. All coordinates use floor division. */
public final class OverviewGrid {
    public record Page(int x, int z, long[] cells, long[][] detail, boolean provisional) {
        public Page(int x, int z, long[] cells, long[][] detail) { this(x, z, cells, detail, false); }
        public Page(int x, int z, long[] cells) { this(x, z, cells, null); }
        public long at(int blockX, int blockZ) {
            int slot = ((blockZ >> 4) & 31) * 32 + ((blockX >> 4) & 31);
            long[] samples = detail == null ? null : detail[slot];
            if (samples == null) return cells[slot];
            int side = side(samples);
            long value = samples[(blockZ & 15) * side / 16 * side + (blockX & 15) * side / 16];
            return value == 0 ? cells[slot] : value;
        }

        public Page {
            if (cells.length != 1024 || detail != null && detail.length != 1024) throw new IllegalArgumentException("Invalid summary");
        }
    }
    public static long pack(int y, int color) { return ((long) y << 32) | 0xff000000L | (color & 0xffffffL); }

    private static int side(long[] samples) {
        return 1 << (Integer.numberOfTrailingZeros(samples.length) >> 1);
    }

    // Combine a footprint at the requested level. Zero denotes missing data, never black land.
    static long average(long[] samples, int side, int x, int z, int size) {
        int r = 0, g = 0, b = 0, h = 0, n = 0;
        for (int row = z; row < z + size; row++) for (int col = x; col < x + size; col++) {
            long value = samples[row * side + col];
            if (value == 0) continue;
            r += (int) (value >> 16) & 255;
            g += (int) (value >> 8) & 255;
            b += (int) value & 255;
            h += (int) (value >> 32);
            n++;
        }
        return n == 0 ? 0 : pack(Math.round((float) h / n), (r / n << 16) | (g / n << 8) | b / n);
    }

    // Rasterize occupied cells forward. Inverse point sampling loses small islands at continental zoom.
    public static void paint(Collection<Page> pages, long left, long top, int step, int width, int depth,
                             byte[] rgba, int[] heights, byte[] steps, AtomicBoolean obsolete) {
        long right = left + (long) width * step, bottom = top + (long) depth * step;
        for (Page page : pages) {
            if (obsolete.get()) throw new CancellationException();
            long px = page.x * 512L, pz = page.z * 512L;
            if (px >= right || pz >= bottom || px + 512 <= left || pz + 512 <= top) continue;
            for (int i = 0; i < 1024; i++) {
                long value = page.cells[i];
                if (value == 0) continue;
                long x = px + (i & 31) * 16L - left, z = pz + (i >> 5) * 16L - top;
                if (x + 16 <= 0 || z + 16 <= 0 || x >= (long) width * step || z >= (long) depth * step) continue;
                long[] samples = page.detail == null || step >= 16 ? null : page.detail[i];
                int side = samples == null ? 1 : side(samples);
                int footprint = Math.max(1, step * side / 16);
                int endX = (int) Math.min(width, (x + 15) / step + 1);
                int endZ = (int) Math.min(depth, (z + 15) / step + 1);
                for (int iz = (int) Math.max(0, z / step); iz < endZ; iz++)
                    for (int ix = (int) Math.max(0, x / step); ix < endX; ix++) {
                        int n = iz * width + ix;
                        long sample = value;
                        if (samples != null) {
                            int sx = (int) ((ix * (long) step - x) * side / 16);
                            int sz = (int) ((iz * (long) step - z) * side / 16);
                            sample = footprint == 1 ? samples[sz * side + sx] : average(samples, side, sx, sz, footprint);
                            if (sample == 0) continue;
                        }
                        int y = (int) (sample >> 32);
                        if (steps[n] != 0 && heights[n] >= y) continue;
                        heights[n] = y;
                        steps[n] = (byte) Math.min(127, Math.max(step, 16 / side));
                        rgba[n * 4] = (byte) (sample >> 16);
                        rgba[n * 4 + 1] = (byte) (sample >> 8);
                        rgba[n * 4 + 2] = (byte) sample;
                        rgba[n * 4 + 3] = -1;
                    }
            }
        }
    }
    private OverviewGrid() { }
}
