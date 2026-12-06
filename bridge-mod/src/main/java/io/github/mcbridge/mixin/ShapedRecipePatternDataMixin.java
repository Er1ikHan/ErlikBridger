package io.github.mcbridge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Unlocks shaped crafting recipe pattern dimensions beyond 3x3 (e.g. Vampirism's 4x4 weapon table)
 * to match Forge/NeoForge's {@code ShapedRecipePattern.setCraftingSize(width, height)} behavior.
 */
@Mixin(targets = "net.minecraft.world.item.crafting.ShapedRecipePattern$Data")
public abstract class ShapedRecipePatternDataMixin {

    @ModifyConstant(method = "lambda$static$0", constant = @Constant(intValue = 3))
    private static int mcbridge$expandMaxPatternSize(int original) {
        return 9;
    }
}
