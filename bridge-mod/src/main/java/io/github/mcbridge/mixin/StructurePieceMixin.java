package io.github.mcbridge.mixin;

import io.github.mcbridge.shim.mc.LegacyVanillaTypesBridge;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(StructurePiece.class)
public abstract class StructurePieceMixin implements LegacyVanillaTypesBridge.LegacyStructurePiece {
}
