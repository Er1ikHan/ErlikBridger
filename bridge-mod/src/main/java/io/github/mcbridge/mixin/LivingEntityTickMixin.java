package io.github.mcbridge.mixin;

import io.github.mcbridge.shim.forge.LegacyEventBusBridge;
import io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forwards post-tick lifecycle for {@link LivingEntity} to NeoForge/Forge {@code EntityTickEvent.Post}
 * listeners (e.g. Mowzie's Mobs {@code ServerEventHandler.onLivingTick} / {@code AbilityData.tick}).
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityTickMixin {

    @Inject(method = "tick", at = @At("TAIL"))
    private void mcbridge$onLivingEntityTickPost(CallbackInfo ci) {
        if (LegacyEventBusBridge.hasEntityTickPostListeners()) {
            LegacyEventBusBridge.GLOBAL_BUS.post(
                    new LegacyGameplayEventsBridge.EntityTickEvent.Post((LivingEntity) (Object) this)
            );
        }
        if ((Object) this instanceof net.minecraft.world.entity.player.Player player
                && LegacyEventBusBridge.hasPlayerTickPostListeners()) {
            LegacyEventBusBridge.GLOBAL_BUS.post(
                    new LegacyGameplayEventsBridge.PlayerTickEvent.Post(player)
            );
        }
    }
}
