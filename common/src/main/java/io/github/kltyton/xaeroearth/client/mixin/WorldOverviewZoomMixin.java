package io.github.kltyton.xaeroearth.client.mixin;

import io.github.kltyton.xaeroearth.client.ui.NativeMapInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xaero.map.gui.GuiMap;

/** Extend the ordinary map wheel at its lower limit without modifying Xaero settings. */
@Mixin(value = GuiMap.class, remap = false)
abstract class WorldOverviewZoomMixin {
    @Inject(method = "changeZoom(DI)V", at = @At("HEAD"), cancellable = true)
    private void earth$overviewZoom(double amount, int method, CallbackInfo callback) {
        if (NativeMapInput.zoomOverview((GuiMap) (Object) this, amount)) callback.cancel();
    }
}
