package io.github.mcbridge.mixin;

import io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge;
import net.minecraft.world.SimpleContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SimpleContainer.class)
public class SimpleContainerMixin {
    @Inject(method = "setChanged", at = @At("TAIL"))
    private void mcbridge$notifyListeners(CallbackInfo ci) {
        LegacyWorldgenAndDataBridge.notifySimpleContainerChanged((SimpleContainer) (Object) this);
    }
}
