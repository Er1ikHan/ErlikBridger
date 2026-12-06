package io.github.mcbridge.mixin;

import io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/**
 * Resolves fallback {@code mc_bridge:pending_block_*} keys onto the active deferred registration
 * key once {@link BlockBehaviour} construction executes inside its {@code DeferredRegister} supplier.
 */
@Mixin(BlockBehaviour.Properties.class)
public abstract class BlockBehaviourPropertiesMixin {

    @Shadow
    private ResourceKey<Block> id;

    @Unique
    private boolean mcbridge$fromPendingFallback;

    @Inject(method = "setId", at = @At("TAIL"))
    private void mcbridge$trackPendingFallback(
            ResourceKey<Block> key,
            CallbackInfoReturnable<BlockBehaviour.Properties> cir
    ) {
        if (key != null && "mc_bridge".equals(key.identifier().getNamespace())) {
            this.mcbridge$fromPendingFallback = true;
        } else {
            this.mcbridge$fromPendingFallback = false;
        }
    }

    @SuppressWarnings("unchecked")
    @Unique
    private void mcbridge$resolveDeferredBlockId() {
        if (this.id == null
                || "mc_bridge".equals(this.id.identifier().getNamespace())
                || this.mcbridge$fromPendingFallback) {
            ResourceKey<?> current = LegacyDeferredRegisterBridge.currentRegistrationKey();
            if (current != null && current.isFor(Registries.BLOCK)) {
                this.id = (ResourceKey<Block>) current;
                this.mcbridge$fromPendingFallback = true;
            }
        }
    }

    @Inject(method = "effectiveDrops", at = @At("HEAD"))
    private void mcbridge$resolveOnEffectiveDrops(CallbackInfoReturnable<Optional<?>> cir) {
        mcbridge$resolveDeferredBlockId();
    }

    @Inject(method = "effectiveDescriptionId", at = @At("HEAD"))
    private void mcbridge$resolveOnEffectiveDescriptionId(CallbackInfoReturnable<String> cir) {
        mcbridge$resolveDeferredBlockId();
    }
}
