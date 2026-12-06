package io.github.mcbridge.mixin;

import io.github.mcbridge.shim.mc.LegacyVanillaTypesBridge;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(StructurePiecesBuilder.class)
public abstract class StructurePiecesBuilderMixin implements LegacyVanillaTypesBridge.StructurePieceAccessor {
}
