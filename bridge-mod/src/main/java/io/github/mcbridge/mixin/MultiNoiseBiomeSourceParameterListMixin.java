package io.github.mcbridge.mixin;

import com.mojang.datafixers.util.Pair;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

/**
 * Ensures {@code vampirism:vampire_forest} and {@code werewolves:werewolf_heaven} occupy
 * wide Overworld climate slices across both {@code depth = 0.0F} and {@code depth = 1.0F}
 * so both biomes reliably generate and are locatable in Overworld presets when TerraBlender is absent.
 */
@Mixin(MultiNoiseBiomeSourceParameterList.class)
public abstract class MultiNoiseBiomeSourceParameterListMixin {

    @Unique
    private static final Identifier MCBRIDGE_VAMPIRE_FOREST_ID =
            Identifier.fromNamespaceAndPath("vampirism", "vampire_forest");

    @Unique
    private static final Identifier MCBRIDGE_WEREWOLF_HEAVEN_ID =
            Identifier.fromNamespaceAndPath("werewolves", "werewolf_heaven");

    @Unique
    private static volatile boolean mcbridge$loggedApplied = false;

    @Shadow
    @Mutable
    @Final
    private Climate.ParameterList<Holder<Biome>> parameters;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void mcbridge$ensureModdedOverworldCoverage(
            MultiNoiseBiomeSourceParameterList.Preset preset,
            HolderGetter<Biome> biomes,
            CallbackInfo ci
    ) {
        if (preset != MultiNoiseBiomeSourceParameterList.Preset.OVERWORLD || this.parameters == null) {
            return;
        }
        List<Pair<Climate.ParameterPoint, Holder<Biome>>> current = this.parameters.values();
        Holder<Biome> vampHolder = mcbridge$findBiomeHolder(current, biomes, MCBRIDGE_VAMPIRE_FOREST_ID);
        Holder<Biome> wolfHolder = mcbridge$findBiomeHolder(current, biomes, MCBRIDGE_WEREWOLF_HEAVEN_ID);
        if (vampHolder == null && wolfHolder == null) {
            return;
        }

        Climate.ParameterPoint[] vampPoints = vampHolder != null ? new Climate.ParameterPoint[]{
                Climate.parameters(
                        Climate.Parameter.span(-0.45F, -0.15F),
                        Climate.Parameter.span(0.05F, 0.35F),
                        Climate.Parameter.span(-0.11F, 0.55F),
                        Climate.Parameter.span(-0.375F, 0.15F),
                        Climate.Parameter.point(0.0F),
                        Climate.Parameter.span(-0.56666666F, -0.05F),
                        0.0F
                ),
                Climate.parameters(
                        Climate.Parameter.span(-0.45F, -0.15F),
                        Climate.Parameter.span(0.05F, 0.35F),
                        Climate.Parameter.span(-0.11F, 0.55F),
                        Climate.Parameter.span(-0.375F, 0.15F),
                        Climate.Parameter.point(0.0F),
                        Climate.Parameter.span(0.05F, 0.4F),
                        0.0F
                ),
                Climate.parameters(
                        Climate.Parameter.span(-0.45F, -0.15F),
                        Climate.Parameter.span(0.05F, 0.35F),
                        Climate.Parameter.span(-0.11F, 0.55F),
                        Climate.Parameter.span(-0.375F, 0.15F),
                        Climate.Parameter.point(1.0F),
                        Climate.Parameter.span(-0.56666666F, -0.05F),
                        0.0F
                ),
                Climate.parameters(
                        Climate.Parameter.span(-0.45F, -0.15F),
                        Climate.Parameter.span(0.05F, 0.35F),
                        Climate.Parameter.span(-0.11F, 0.55F),
                        Climate.Parameter.span(-0.375F, 0.15F),
                        Climate.Parameter.point(1.0F),
                        Climate.Parameter.span(0.05F, 0.4F),
                        0.0F
                )
        } : new Climate.ParameterPoint[0];

        Climate.ParameterPoint[] wolfPoints = wolfHolder != null ? new Climate.ParameterPoint[]{
                Climate.parameters(
                        Climate.Parameter.span(0.15F, 0.45F),
                        Climate.Parameter.span(-0.25F, 0.25F),
                        Climate.Parameter.span(0.03F, 0.55F),
                        Climate.Parameter.span(-0.375F, 0.15F),
                        Climate.Parameter.point(0.0F),
                        Climate.Parameter.span(-0.2F, 0.2F),
                        0.0F
                ),
                Climate.parameters(
                        Climate.Parameter.span(0.15F, 0.45F),
                        Climate.Parameter.span(-0.25F, 0.25F),
                        Climate.Parameter.span(0.03F, 0.55F),
                        Climate.Parameter.span(-0.375F, 0.15F),
                        Climate.Parameter.point(0.0F),
                        Climate.Parameter.span(0.2F, 0.6F),
                        0.0F
                ),
                Climate.parameters(
                        Climate.Parameter.span(0.15F, 0.45F),
                        Climate.Parameter.span(-0.25F, 0.25F),
                        Climate.Parameter.span(0.03F, 0.55F),
                        Climate.Parameter.span(-0.375F, 0.15F),
                        Climate.Parameter.point(1.0F),
                        Climate.Parameter.span(-0.2F, 0.2F),
                        0.0F
                ),
                Climate.parameters(
                        Climate.Parameter.span(0.15F, 0.45F),
                        Climate.Parameter.span(-0.25F, 0.25F),
                        Climate.Parameter.span(0.03F, 0.55F),
                        Climate.Parameter.span(-0.375F, 0.15F),
                        Climate.Parameter.point(1.0F),
                        Climate.Parameter.span(0.2F, 0.6F),
                        0.0F
                )
        } : new Climate.ParameterPoint[0];

        List<Pair<Climate.ParameterPoint, Holder<Biome>>> updated = new ArrayList<>(current);
        Iterator<Pair<Climate.ParameterPoint, Holder<Biome>>> it = updated.iterator();
        int removedVanilla = 0;
        while (it.hasNext()) {
            Pair<Climate.ParameterPoint, Holder<Biome>> entry = it.next();
            Optional<ResourceKey<Biome>> key = entry.getSecond().unwrapKey();
            if (key.isEmpty()) {
                continue;
            }
            Identifier id = key.get().identifier();
            if ((vampHolder != null && MCBRIDGE_VAMPIRE_FOREST_ID.equals(id))
                    || (wolfHolder != null && MCBRIDGE_WEREWOLF_HEAVEN_ID.equals(id))) {
                it.remove();
            } else if ("minecraft".equals(id.getNamespace())
                    && (mcbridge$intersectsAny(entry.getFirst(), vampPoints)
                    || mcbridge$intersectsAny(entry.getFirst(), wolfPoints))) {
                it.remove();
                removedVanilla++;
            }
        }
        for (Climate.ParameterPoint point : vampPoints) {
            updated.add(Pair.of(point, vampHolder));
        }
        for (Climate.ParameterPoint point : wolfPoints) {
            updated.add(Pair.of(point, wolfHolder));
        }
        this.parameters = new Climate.ParameterList<>(updated);
        if (!mcbridge$loggedApplied) {
            mcbridge$loggedApplied = true;
            LoggerFactory.getLogger("mc-bridge").info(
                    "Applied Overworld climate slices (vampire_forest={}, werewolf_heaven={}, replacedVanillaEntries={})",
                    vampPoints.length,
                    wolfPoints.length,
                    removedVanilla
            );
        }
    }

    @Unique
    private static Holder<Biome> mcbridge$findBiomeHolder(
            List<Pair<Climate.ParameterPoint, Holder<Biome>>> current,
            HolderGetter<Biome> biomes,
            Identifier targetId
    ) {
        for (Pair<Climate.ParameterPoint, Holder<Biome>> entry : current) {
            Optional<ResourceKey<Biome>> key = entry.getSecond().unwrapKey();
            if (key.isPresent() && targetId.equals(key.get().identifier())) {
                return entry.getSecond();
            }
        }
        if (biomes != null) {
            try {
                Optional<Holder.Reference<Biome>> opt = biomes.get(ResourceKey.create(Registries.BIOME, targetId));
                if (opt.isPresent()) {
                    return opt.get();
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    @Unique
    private static boolean mcbridge$intersectsAny(Climate.ParameterPoint candidate, Climate.ParameterPoint[] targets) {
        for (Climate.ParameterPoint target : targets) {
            if (mcbridge$intersects(candidate.temperature(), target.temperature())
                    && mcbridge$intersects(candidate.humidity(), target.humidity())
                    && mcbridge$intersects(candidate.continentalness(), target.continentalness())
                    && mcbridge$intersects(candidate.erosion(), target.erosion())
                    && mcbridge$intersects(candidate.depth(), target.depth())
                    && mcbridge$intersects(candidate.weirdness(), target.weirdness())) {
                return true;
            }
        }
        return false;
    }

    @Unique
    private static boolean mcbridge$intersects(Climate.Parameter a, Climate.Parameter b) {
        return (a.max() > b.min() && a.min() < b.max())
                || (a.max() == a.min() && b.max() == b.min() && a.max() == b.max());
    }
}
