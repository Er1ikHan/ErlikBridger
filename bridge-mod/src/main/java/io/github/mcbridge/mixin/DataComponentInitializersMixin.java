package io.github.mcbridge.mixin;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Set;

/**
 * Safely skips orphan {@link DataComponentInitializers} entries whose {@link ResourceKey} was never
 * registered in its target registry (for example {@code mc_bridge:pending_item_*} fallback keys created
 * when a legacy mod instantiates an {@code Item} outside a {@code DeferredRegister} supplier).
 */
@Mixin(DataComponentInitializers.class)
public abstract class DataComponentInitializersMixin {

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Inject(method = "lambda$createInitializerForRegistry$0", at = @At("HEAD"), cancellable = true)
    private static void mcbridge$skipMissingKey(
            HolderLookup.RegistryLookup lookup,
            List bakedEntries,
            Set seenHolders,
            ResourceKey key,
            DataComponentMap.Builder builder,
            CallbackInfo ci
    ) {
        if (lookup != null && key != null && lookup.get(key).isEmpty()) {
            ci.cancel();
        }
    }
}
