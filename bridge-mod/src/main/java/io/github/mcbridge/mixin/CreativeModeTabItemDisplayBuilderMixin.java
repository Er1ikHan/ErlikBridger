package io.github.mcbridge.mixin;

import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;
import java.util.Set;

/**
 * Deduplicates and synchronizes {@link CreativeModeTab} tab population so legacy/bridged mods
 * adding duplicate stacks or overlapping REI/JEI tab collectors never crash Creative Inventory
 * or corrupt {@code ItemDisplayBuilder} hash sets.
 */
@Mixin(targets = "net.minecraft.world.item.CreativeModeTab$ItemDisplayBuilder")
public abstract class CreativeModeTabItemDisplayBuilderMixin {

    @Shadow
    @Final
    public Collection<ItemStack> tabContents;

    @Shadow
    @Final
    public Set<ItemStack> searchTabContents;

    @Shadow
    @Final
    private FeatureFlagSet featureFlagSet;

    @Inject(method = "accept", at = @At("HEAD"), cancellable = true)
    private void mcbridge$deduplicateAndGuardAccept(
            ItemStack stack,
            CreativeModeTab.TabVisibility visibility,
            CallbackInfo ci
    ) {
        if (stack == null || stack.isEmpty()) {
            ci.cancel();
            return;
        }
        ItemStack normalized = stack.getCount() == 1 ? stack : stack.copyWithCount(1);
        CreativeModeTab.TabVisibility vis = visibility != null
                ? visibility
                : CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS;
        synchronized (this) {
            if (vis != CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY && this.tabContents.contains(normalized)) {
                if (vis == CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
                        && normalized.getItem().isEnabled(this.featureFlagSet)) {
                    this.searchTabContents.add(normalized);
                }
                ci.cancel();
                return;
            }
            if (normalized.getItem().isEnabled(this.featureFlagSet)) {
                switch (vis) {
                    case PARENT_AND_SEARCH_TABS -> {
                        this.tabContents.add(normalized);
                        this.searchTabContents.add(normalized);
                    }
                    case PARENT_TAB_ONLY -> this.tabContents.add(normalized);
                    case SEARCH_TAB_ONLY -> this.searchTabContents.add(normalized);
                }
            }
        }
        ci.cancel();
    }
}
