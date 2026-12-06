package io.github.mcbridge.mixin;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Ensures legacy mobs built from {@link Mob#createMobAttributes()} have
 * {@link Attributes#TEMPT_RANGE}, which MC 26.3 {@code TemptGoal} requires.
 */
@Mixin(Mob.class)
public abstract class MobAttributesMixin {

    @Inject(method = "createMobAttributes", at = @At("RETURN"))
    private static void mcbridge$ensureTemptRange(CallbackInfoReturnable<AttributeSupplier.Builder> cir) {
        AttributeSupplier.Builder builder = cir.getReturnValue();
        if (builder != null) {
            builder.add(Attributes.TEMPT_RANGE, 10.0);
        }
    }
}
