package io.github.kltyton.xaeroearth.client.chunkmap;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL40;
import org.lwjgl.opengl.GL42;
import org.lwjgl.opengl.GL43;

/** GPU frustum classification directly feeds indirect draws. No count readback or blocking fence wait. */
final class GlSurfaceCull implements AutoCloseable {
    private static final int SSBO = GL43.GL_SHADER_STORAGE_BUFFER;
    private final int[] indirect = new int[3], capacity = new int[3];
    private final long[] fences = new long[3];
    private final float[] matrix = new float[16];
    private int program, boxes, cursor, clip, origin, height, vertices;
    private SurfaceClusters uploaded;
    private boolean failed;

    private record Binding(int id, long start, long size) {
        static Binding save(int index) {
            int id = GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_BINDING, index);
            return id == 0 ? new Binding(0, 0, 0) : new Binding(id,
                    GL32.glGetInteger64i(GL43.GL_SHADER_STORAGE_BUFFER_START, index),
                    GL32.glGetInteger64i(GL43.GL_SHADER_STORAGE_BUFFER_SIZE, index));
        }
        void restore(int index) {
            if (size > 0) GL30.glBindBufferRange(SSBO, index, id, start, size);
            else GL30.glBindBufferBase(SSBO, index, id);
        }
    }

    boolean draw(MapCamera camera, NativeTerrainScene.Surface surface) {
        var groups = surface.clusters();
        if (groups.size() < 64 || failed) return false;
        var gl = GL.getCapabilities();
        if (!gl.OpenGL43 && !(gl.GL_ARB_compute_shader && gl.GL_ARB_shader_storage_buffer_object
                && gl.GL_ARB_multi_draw_indirect && gl.GL_ARB_draw_indirect && gl.GL_ARB_shader_image_load_store))
            return false;
        if (program == 0) {
            try { open(); }
            catch (IOException ex) {
                failed = true;
                LogUtils.getLogger().warn("Earth GPU culling unavailable, using CPU visibility", ex);
                return false;
            }
        }
        int slot = cursor++ % indirect.length;
        if (fences[slot] != 0) {
            int result = GL32.glClientWaitSync(fences[slot], 0, 0);
            if (result != GL32.GL_ALREADY_SIGNALED && result != GL32.GL_CONDITION_SATISFIED) return false;
            GL32.glDeleteSync(fences[slot]); fences[slot] = 0;
        }
        int oldProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int oldIndirect = GL11.glGetInteger(GL40.GL_DRAW_INDIRECT_BUFFER_BINDING);
        int oldBuffer = GL11.glGetInteger(GL43.GL_SHADER_STORAGE_BUFFER_BINDING);
        var prior0 = Binding.save(0);
        var prior1 = Binding.save(1);
        try {
            if (groups != uploaded) {
                GL15.glBindBuffer(SSBO, boxes);
                GL15.glBufferData(SSBO, groups.boxes(), GL15.GL_STATIC_DRAW);
                uploaded = groups;
            }
            GL30.glBindBufferBase(SSBO, 0, boxes);
            GL30.glBindBufferBase(SSBO, 1, indirect[slot]);
            if (capacity[slot] < groups.size()) {
                capacity[slot] = Integer.highestOneBit(groups.size() - 1) << 1;
                GL15.glBufferData(SSBO, capacity[slot] * 16L, GL15.GL_STREAM_DRAW);
            }
            GL20.glUseProgram(program);
            GL20.glUniformMatrix4fv(clip, false, camera.projectionMatrix().mul(camera.viewMatrix()).get(matrix));
            GL20.glUniform3f(origin, (float) (surface.x() - camera.x()), (float) -camera.y(), (float) (surface.z() - camera.z()));
            GL20.glUniform2f(height, groups.bottom(), groups.top());
            GL20.glUniform1i(vertices, surface.vertexCount());
            GL43.glDispatchCompute((groups.size() + 63) / 64, 1, 1);
            GL42.glMemoryBarrier(GL42.GL_COMMAND_BARRIER_BIT | GL43.GL_SHADER_STORAGE_BARRIER_BIT);
            GL20.glUseProgram(oldProgram);
            GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, indirect[slot]);
            GL43.glMultiDrawArraysIndirect(GL11.GL_TRIANGLES, 0L, groups.size(), 0);
            fences[slot] = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            return true;
        } finally {
            GL20.glUseProgram(oldProgram);
            prior0.restore(0); prior1.restore(1);
            GL15.glBindBuffer(SSBO, oldBuffer);
            GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, oldIndirect);
        }
    }

    private void open() throws IOException {
        String source;
        try (var stream = getClass().getResourceAsStream("/assets/xaeroearth/shaders/bake/surface_cull.comp")) {
            if (stream == null) throw new IOException("Missing surface culling program");
            source = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        int candidate = GL20.glCreateProgram(), shader = GL20.glCreateShader(GL43.GL_COMPUTE_SHADER);
        int old = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        try {
            GL20.glShaderSource(shader, source); GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) throw new IOException(GL20.glGetShaderInfoLog(shader));
            GL20.glAttachShader(candidate, shader); GL20.glLinkProgram(candidate);
            if (GL20.glGetProgrami(candidate, GL20.GL_LINK_STATUS) == 0) throw new IOException(GL20.glGetProgramInfoLog(candidate));
            GL20.glUseProgram(candidate);
            clip = GL20.glGetUniformLocation(candidate, "Clip");
            origin = GL20.glGetUniformLocation(candidate, "Origin");
            height = GL20.glGetUniformLocation(candidate, "Height");
            vertices = GL20.glGetUniformLocation(candidate, "Vertices");
            GL20.glUniform1i(GL20.glGetUniformLocation(candidate, "GroupVertices"), SurfaceClusters.QUADS * 6);
            boxes = GL15.glGenBuffers();
            GL15.glGenBuffers(indirect);
            program = candidate;
        } finally {
            GL20.glUseProgram(old);
            GL20.glDeleteShader(shader);
            if (program != candidate) GL20.glDeleteProgram(candidate);
        }
    }

    @Override public void close() {
        if (program == 0) return;
        for (long fence : fences) if (fence != 0) GL32.glDeleteSync(fence);
        GL15.glDeleteBuffers(indirect); GL15.glDeleteBuffers(boxes); GL20.glDeleteProgram(program);
        program = 0; uploaded = null;
    }
}
