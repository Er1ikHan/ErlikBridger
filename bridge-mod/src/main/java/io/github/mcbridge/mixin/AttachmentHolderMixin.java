package io.github.mcbridge.mixin;

import io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Implements NeoForge's {@link LegacyCapabilitiesAndRegistryBridge.IAttachmentHolder} on all standard
 * Minecraft attachment holders so attachment default-value factories (e.g. {@code LevelFog$Factory},
 * {@code FactionPlayerHandler}) receive the real holder instance instead of {@code null}.
 */
@Mixin({Level.class, Entity.class, BlockEntity.class, ChunkAccess.class, ItemStack.class})
public abstract class AttachmentHolderMixin implements LegacyCapabilitiesAndRegistryBridge.IAttachmentHolder {
}
