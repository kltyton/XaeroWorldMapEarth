package io.github.kltyton.xaeroearth.client.mixin;

import io.github.kltyton.xaeroearth.client.EarthClient;
import io.github.kltyton.xaeroearth.client.EarthPreferences;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xaero.map.gui.GuiMap;

@Mixin(Screen.class)
abstract class LiveMapPauseMixin {
    @Inject(method = "isPauseScreen", at = @At("HEAD"), cancellable = true)
    private void earth$liveMap(CallbackInfoReturnable<Boolean> result) {
        if ((Object) this instanceof GuiMap map && EarthPreferences.LIVE_ENTITIES.get() && EarthClient.themed(map))
            result.setReturnValue(false);
    }
}
