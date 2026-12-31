package io.github.kltyton.xaeroearth.client.chunkmap;

import org.joml.FrustumIntersection;

/** Consecutive primitives keep their original vertex IDs, including skirts and joins. */
public final class SurfaceClusters {
    public static final int QUADS = 128;
    private final float[] boxes;
    private final int count;
    private final float bottom, top;

    SurfaceClusters(int width, int step, int floor, int[] heights, int[] patches, int[] outline, int[] joins) {
        count = patches.length + outline.length + joins.length;
        boxes = new float[((count + QUADS - 1) / QUADS) * 4];
        int low = floor, high = floor;
        for (int y : heights) { low = Math.min(low, y); high = Math.max(high, y); }
        bottom = low - 2f;
        top = high + 3f;
        for (int start = 0; start < count; start += QUADS) {
            int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = 0, z1 = 0;
            for (int i = start; i < Math.min(start + QUADS, count); i++) {
                int offset = i - patches.length;
                int cell = offset < 0 ? patches[i] >>> 3 : offset < outline.length
                        ? outline[offset] >>> 2 : joins[offset - outline.length] >>> 2;
                int size = offset < 0 ? 1 << (patches[i] & 7) : 1;
                int x = cell % width, z = cell / width;
                x0 = Math.min(x0, x); z0 = Math.min(z0, z);
                x1 = Math.max(x1, x + size); z1 = Math.max(z1, z + size);
            }
            int index = start / QUADS * 4;
            boxes[index] = x0 * (float) step - 1;
            boxes[index + 1] = z0 * (float) step - 1;
            boxes[index + 2] = x1 * (float) step + 1;
            boxes[index + 3] = z1 * (float) step + 1;
        }
    }

    float[] boxes() { return boxes; }
    float bottom() { return bottom; }
    float top() { return top; }
    int size() { return boxes.length / 4; }

    @FunctionalInterface interface Draw { void range(int first, int vertices); }

    // Coalesce adjacent ranges and cap the number of CPU submissions on non-compute devices.
    void draw(MapCamera camera, long x, long z, Draw draw) {
        if (count == 0) return;
        if (size() < 32) { draw.range(0, count * 6); return; }
        var frustum = new FrustumIntersection(camera.projectionMatrix().mul(camera.viewMatrix()));
        float dx = (float) (x - camera.x()), dz = (float) (z - camera.z()), dy = (float) -camera.y();
        int first = -1, calls = 0;
        for (int i = 0; i < boxes.length; i += 4) {
            int vertex = i / 4 * QUADS * 6;
            boolean visible = frustum.testAab(dx + boxes[i], dy + bottom, dz + boxes[i + 1],
                    dx + boxes[i + 2], dy + top, dz + boxes[i + 3]);
            if (visible && first < 0) first = vertex;
            if (!visible && first >= 0) {
                if (++calls == 64) { draw.range(first, count * 6 - first); return; }
                draw.range(first, vertex - first);
                first = -1;
            }
        }
        if (first >= 0) draw.range(first, count * 6 - first);
    }
}
