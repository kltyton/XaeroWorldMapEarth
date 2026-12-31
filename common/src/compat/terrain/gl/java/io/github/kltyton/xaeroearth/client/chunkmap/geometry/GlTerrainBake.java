package io.github.kltyton.xaeroearth.client.chunkmap.geometry;

import com.mojang.blaze3d.platform.GlStateManager;
import io.github.kltyton.xaeroearth.client.mixin.terrain.GlTerrainMeshFactory;
import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/** Keeps faces compact on the GPU. A tile becomes drawable only after its final upload slice. */
public final class GlTerrainBake implements AutoCloseable {
    private final GlQuadIndices indices = new GlQuadIndices();

    public GeometryUpload prepare(DetailedGeometry geometry) { return new Transfer(geometry); }

    private final class Transfer implements GeometryUpload {
        private final DetailedGeometry geometry;
        private final ByteBuffer source;
        private int cursor, array, output;

        Transfer(DetailedGeometry geometry) {
            this.geometry = geometry;
            source = geometry.compact() ? geometry.quads() : geometry.oldMesh().vertices();
        }

        @Override public Progress advance(int byteLimit) {
            int total = source.remaining();
            if (total == 0)
                return new Progress(0, GlTerrainMeshFactory.earth$mesh(0, 0, 0, 0, 0, 0, geometry.minY(), geometry.maxY()));
            int size = Math.min(total - cursor, byteLimit);
            size -= size % DetailedGeometry.STRIDE;
            if (size == 0) return new Progress(0, null);
            int oldBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            try {
                if (output == 0) output = GL15.glGenBuffers();
                GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, output);
                if (size == total) {
                    GL15.glBufferData(GL15.GL_ARRAY_BUFFER, source, GL15.GL_STATIC_DRAW);
                } else {
                    if (cursor == 0) GL15.glBufferData(GL15.GL_ARRAY_BUFFER, (long) total, GL15.GL_STATIC_DRAW);
                    GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, cursor, source.slice(cursor, size));
                }
                cursor += size;
                if (cursor < total) return new Progress(size, null);
                int oldArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
                try {
                    array = GL30.glGenVertexArrays();
                    GlStateManager._glBindVertexArray(array);
                    layout(DetailedGeometry.STRIDE);
                    int handle = geometry.compact() ? indices.attach() : 0;
                    int opaque = geometry.opaqueTrianglesSize();
                    var mesh = GlTerrainMeshFactory.earth$mesh(array, output, opaque, opaque,
                            geometry.triangleVertices() - opaque, total, geometry.minY(), geometry.maxY());
                    if (handle != 0) ((GlIndexedMesh) (Object) mesh).earth$quadIndices(handle);
                    array = output = 0;
                    return new Progress(size, mesh);
                } finally {
                    GlStateManager._glBindVertexArray(oldArray);
                }
            } finally {
                GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, oldBuffer);
            }
        }

        @Override public void close() {
            if (output != 0) { GL15.glDeleteBuffers(output); output = 0; }
            if (array != 0) { GL30.glDeleteVertexArrays(array); array = 0; }
        }
    }

    private static void layout(int stride) {
        GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, stride, 0L);
        GL20.glVertexAttribPointer(1, 4, GL11.GL_UNSIGNED_BYTE, true, stride, 12L);
        GL20.glVertexAttribPointer(2, 2, GL11.GL_FLOAT, false, stride, 16L);
        GL30.glVertexAttribIPointer(3, 2, GL11.GL_SHORT, stride, 24L);
        GL20.glVertexAttribPointer(4, 4, GL11.GL_BYTE, true, stride, 28L);
        for (int attribute = 0; attribute < 5; attribute++) GL20.glEnableVertexAttribArray(attribute);
    }

    @Override public void close() { indices.close(); }
}
