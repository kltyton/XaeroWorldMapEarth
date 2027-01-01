package io.github.kltyton.xaeroearth.client.render.map;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import io.github.kltyton.xaeroearth.client.chunkmap.MapCamera;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.DynamicUniformStorage;
import org.joml.Matrix4f;

public final class MapFocusRenderer implements AutoCloseable {
    private DynamicUniformStorage<Uniform> uniforms;
    private TextureTarget scratch;

    public void draw(RenderTarget target, MapCamera camera) {
        if (scratch == null || target.width != scratch.width || target.height != scratch.height
                || scratch.getColorTexture().getFormat() != target.getColorTexture().getFormat()) {
            if (scratch != null) scratch.destroyBuffers();
            scratch = MapFogPlatform.focusTarget(target);
        }
        if (uniforms == null) uniforms = new DynamicUniformStorage<>("Earth miniature focus", 80, 2);
        uniforms.endFrame();
        boolean zeroToOne = MapFogPlatform.zeroToOne();
        var projection = MapFogPlatform.clearDepth() == 0 ? camera.nativeProjectionMatrix(zeroToOne)
                : camera.nativeForwardProjectionMatrix(zeroToOne);
        var uniform = uniforms.writeUniform(new Uniform(projection.invert(), camera, zeroToOne));
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        try (var pass = MapFogPlatform.openColor(scratch, "Earth miniature focus")) {
            pass.setPipeline(MapFogPlatform.FOCUS);
            pass.setUniform("MapFocusParameters", uniform);
            pass.bindTexture("TerrainDepth", target.getDepthTextureView(), sampler);
            pass.bindTexture("SceneColor", target.getColorTextureView(), sampler);
            MapFogPlatform.draw(pass);
        }
        RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(
                scratch.getColorTexture(), target.getColorTexture(), 0, 0, 0, 0, 0, target.width, target.height);
    }

    private record Uniform(Matrix4f inverse, MapCamera camera, boolean zeroToOne)
            implements DynamicUniformStorage.DynamicUniform {
        @Override public void write(ByteBuffer out) {
            inverse.get(out.position(), out);
            out.position(out.position() + 64);
            out.putFloat(camera.mode().equals("street") ? 0 : camera.eyeOffset().length())
                    .putFloat((float) (camera.viewHeight() / camera.pixelsPerBlock()))
                    .putFloat(MapFogPlatform.clearDepth()).putFloat(zeroToOne ? 1 : 0);
        }
    }

    @Override public void close() {
        if (scratch != null) { scratch.destroyBuffers(); scratch = null; }
        if (uniforms != null) { uniforms.close(); uniforms = null; }
    }
}
