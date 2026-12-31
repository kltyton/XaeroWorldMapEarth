package io.github.kltyton.xaeroearth.client.mixin.terrain;

import io.github.kltyton.kltytonui.chunkmap.KuiNativeTerrainRenderer.GpuMesh;
import io.github.kltyton.xaeroearth.client.chunkmap.geometry.GlIndexedMesh;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = GpuMesh.class, remap = false)
abstract class GlIndexedMeshMixin implements GlIndexedMesh {
    @Unique private int earth$indices;

    @Override public int earth$quadIndices() { return earth$indices; }
    @Override public void earth$quadIndices(int buffer) { earth$indices = buffer; }
}
