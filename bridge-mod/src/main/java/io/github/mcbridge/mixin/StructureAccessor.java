package io.github.mcbridge.mixin;

import net.minecraft.world.level.levelgen.structure.Structure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes {@code Structure.settings} to bridge removed NeoForge
 * {@code Structure.getModifiedStructureSettings()} calls onto MC 26.3.
 */
@Mixin(Structure.class)
public interface StructureAccessor {

    @Accessor("settings")
    Structure.StructureSettings mcbridge$getSettings();
}
