package io.github.kltyton.xaeroearth.client.mixin.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.platform.GlStateManager;
import io.github.kltyton.xaeroearth.client.chunkmap.geometry.GlIndexedMesh;
import io.github.kltyton.xaeroearth.client.chunkmap.geometry.GlQuadIndices;
import io.github.kltyton.kltytonui.chunkmap.KuiNativeTerrainRenderer;
import io.github.kltyton.xaeroearth.client.chunkmap.projection.ProjectedDrawCoverage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applies the projected cell clip after KUI installs its framebuffer state. */
@Mixin(value = KuiNativeTerrainRenderer.class, remap = false)
abstract class GlProjectedTerrainClipMixin {
    @WrapOperation(method = "drawMeshes", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/opengl/GL11;glDrawArrays(III)V"))
    private void earth$drawTerrain(int mode, int start, int count, Operation<Void> draw,
                                   @Local KuiNativeTerrainRenderer.GpuMesh mesh) {
        if (((GlIndexedMesh) (Object) mesh).earth$quadIndices() == 0) draw.call(mode, start, count);
        else GlQuadIndices.draw(start, count);
    }

    @Inject(method = "drawMeshes", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lio/github/kltyton/kltytonui/chunkmap/KuiNativeTerrainRenderer;prepareState(Z)V"))
    private void earth$clipToMissingImage(CallbackInfo callback) {
        var clip = ProjectedDrawCoverage.currentClip();
        if (clip != null) {
            GlStateManager._scissorBox(clip.x(), clip.y(), clip.width(), clip.height());
            GlStateManager._enableScissorTest();
        }
    }
}
