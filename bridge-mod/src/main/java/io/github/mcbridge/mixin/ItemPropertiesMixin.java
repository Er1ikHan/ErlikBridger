package io.github.mcbridge.mixin;

import io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Resolves fallback {@code mc_bridge:pending_item_*} keys onto the active deferred registration
 * key once {@link Item} construction executes inside its {@code DeferredRegister} supplier.
 */
@Mixin(Item.Properties.class)
public abstract class ItemPropertiesMixin {

    @Shadow
    private ResourceKey<Item> id;

    @Unique
    private boolean mcbridge$fromPendingFallback;

    @Inject(method = "setId", at = @At("TAIL"))
    private void mcbridge$trackPendingFallback(
            ResourceKey<Item> key,
            CallbackInfoReturnable<Item.Properties> cir
    ) {
        if (key != null && "mc_bridge".equals(key.identifier().getNamespace())) {
            this.mcbridge$fromPendingFallback = true;
        } else {
            this.mcbridge$fromPendingFallback = false;
        }
    }

    @SuppressWarnings("unchecked")
    @Inject(method = "itemIdOrThrow", at = @At("HEAD"))
    private void mcbridge$resolveDeferredItemId(CallbackInfoReturnable<ResourceKey<Item>> cir) {
        if (this.id == null
                || "mc_bridge".equals(this.id.identifier().getNamespace())
                || this.mcbridge$fromPendingFallback) {
            ResourceKey<?> current = LegacyDeferredRegisterBridge.currentRegistrationKey();
            if (current != null && current.isFor(Registries.ITEM)) {
                this.id = (ResourceKey<Item>) current;
                this.mcbridge$fromPendingFallback = true;
            }
        }
    }
}
