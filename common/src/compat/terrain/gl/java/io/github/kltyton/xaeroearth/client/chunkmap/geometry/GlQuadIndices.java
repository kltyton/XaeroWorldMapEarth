package io.github.kltyton.xaeroearth.client.chunkmap.geometry;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL32;
import org.lwjgl.system.MemoryUtil;

/** One immutable index page per scene. The base vertex selects a run in any compact tile. */
public final class GlQuadIndices implements AutoCloseable {
    // Avoid the fixed primitive restart index even when a shader pack enables restart.
    private static final int QUADS = 16_383;
    private int buffer;

    int attach() {
        if (buffer != 0) {
            GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, buffer);
            return buffer;
        }
        var indices = MemoryUtil.memAllocShort(QUADS * 6);
        try {
            for (int i = 0; i < QUADS * 4; i += 4) {
                indices.put((short) i).put((short) (i + 1)).put((short) (i + 2));
                indices.put((short) (i + 2)).put((short) (i + 3)).put((short) i);
            }
            buffer = GL15.glGenBuffers();
            GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, buffer);
            GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, indices.flip(), GL15.GL_STATIC_DRAW);
            return buffer;
        } finally {
            MemoryUtil.memFree(indices);
        }
    }

    public static void draw(int first, int count) {
        int base = first / 6 * 4;
        while (count > 0) {
            int batch = Math.min(count, QUADS * 6);
            GL32.glDrawElementsBaseVertex(GL11.GL_TRIANGLES, batch, GL11.GL_UNSIGNED_SHORT, 0L, base);
            count -= batch;
            base += batch / 6 * 4;
        }
    }

    @Override public void close() {
        if (buffer != 0) GL15.glDeleteBuffers(buffer);
        buffer = 0;
    }
}
