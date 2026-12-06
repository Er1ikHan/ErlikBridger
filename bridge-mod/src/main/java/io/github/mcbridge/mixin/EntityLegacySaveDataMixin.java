package io.github.mcbridge.mixin;

import io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Invokes legacy {@code addAdditionalSaveData(CompoundTag)} and {@code readAdditionalSaveData(CompoundTag)}
 * overrides on bridged mod entities during MC 26.3 {@link ValueOutput}/{@link ValueInput} serialization.
 */
@Mixin(Entity.class)
public abstract class EntityLegacySaveDataMixin {

    @Inject(method = "saveWithoutId", at = @At("RETURN"))
    private void mcbridge$saveLegacyAdditionalData(ValueOutput output, CallbackInfo ci) {
        LegacyWorldgenAndDataBridge.saveLegacyEntityAdditionalData((Entity) (Object) this, output);
    }

    @Inject(method = "load", at = @At("RETURN"))
    private void mcbridge$loadLegacyAdditionalData(ValueInput input, CallbackInfo ci) {
        LegacyWorldgenAndDataBridge.loadLegacyEntityAdditionalData((Entity) (Object) this, input);
    }
}
