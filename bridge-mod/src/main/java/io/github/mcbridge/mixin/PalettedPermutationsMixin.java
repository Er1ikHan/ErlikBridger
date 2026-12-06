package io.github.mcbridge.mixin;

import net.minecraft.client.renderer.texture.atlas.sources.PalettedPermutations;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Remaps legacy resource-pack armor-trim palette paths ({@code minecraft:trims/color_palettes/*})
 * to MC 26.3's {@code minecraft:trim_base} and {@code minecraft:trim/*}.
 */
@Mixin(PalettedPermutations.class)
public abstract class PalettedPermutationsMixin {

    @ModifyVariable(method = "loadPaletteEntryFromImage", at = @At("HEAD"), argsOnly = true)
    private static Identifier mcbridge$upgradeLegacyTrimPaletteId(Identifier id) {
        if (id == null || !"minecraft".equals(id.getNamespace())) {
            return id;
        }
        String path = id.getPath();
        if ("trims/color_palettes/trim_palette".equals(path)) {
            return Identifier.withDefaultNamespace("trim_base");
        }
        if (path.startsWith("trims/color_palettes/")) {
            return Identifier.withDefaultNamespace("trim/" + path.substring("trims/color_palettes/".length()));
        }
        return id;
    }
}
