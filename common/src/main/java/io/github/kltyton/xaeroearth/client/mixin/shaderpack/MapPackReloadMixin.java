package io.github.kltyton.xaeroearth.client.mixin.shaderpack;

import io.github.kltyton.xaeroearth.client.ui.NativeMapTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Prepare the map with the freshly linked world pack while Iris owns the reload. */
@Pseudo
@Mixin(targets = {"net.irisshaders.iris.Iris", "net.coderbot.iris.Iris"}, remap = false)
abstract class MapPackReloadMixin {
    @Inject(method = "reload()V", at = @At("RETURN"), require = 0)
    private static void earth$reload(CallbackInfo callback) {
        NativeMapTerrain.prepareShaderPack();
    }
}
