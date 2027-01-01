package io.github.kltyton.xaeroearth.client.mixin;

import io.github.kltyton.xaeroearth.client.render.navigation.NavigationRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Iris composites at the end of LevelRenderer, before GameRenderer clears depth for the hand. */
@Mixin(GameRenderer.class)
abstract class NavigationWorldRenderMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void earth$beginWorld(CallbackInfo ci) {
        NavigationRenderer.beginWorld();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V"))
    private void earth$finishWorld(CallbackInfo ci) {
        NavigationRenderer.finishWorld();
    }
}
