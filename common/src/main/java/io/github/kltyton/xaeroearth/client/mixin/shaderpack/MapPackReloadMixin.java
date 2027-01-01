package io.github.kltyton.xaeroearth.client.mixin.shaderpack;

import io.github.kltyton.xaeroearth.client.chunkmap.NativeTerrainScene;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Discard passes while their owner is still valid. Rebuild lazily on the next map draw. */
@Pseudo
@Mixin(targets = {"net.irisshaders.iris.Iris", "net.coderbot.iris.Iris"}, remap = false)
abstract class MapPackReloadMixin {
    @Inject(method = "reload()V", at = @At("HEAD"), require = 0)
    private static void earth$reload(CallbackInfo callback) {
        NativeTerrainScene.releaseShaderPacks();
    }
}
