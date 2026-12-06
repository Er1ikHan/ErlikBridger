package io.github.mcbridge.mixin;

import net.minecraft.core.Holder;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.material.MaterialRules;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Replaces Vampirism's broken 1.21.1 {@code NoiseGeneratorSettingsMixin} (which targeted the
 * removed {@code surfaceRule()} method) by prepending Vampirism's overworld surface rules
 * onto MC 26.3's {@link NoiseGeneratorSettings#materialRule()} when TerraBlender is absent.
 */
@Mixin(NoiseGeneratorSettings.class)
public abstract class NoiseGeneratorSettingsMixin {

    @Shadow
    public abstract int seaLevel();

    @Shadow
    public abstract BlockState defaultBlock();

    @Unique
    private static final Map<MaterialRule, Holder<MaterialRule>> MCBRIDGE_WRAPPED_RULES =
            Collections.synchronizedMap(new IdentityHashMap<>());

    @Unique
    private static volatile boolean mcbridge$vampLookupDone = false;

    @Unique
    private static volatile Method mcbridge$integrationsMethod;

    @Unique
    private static volatile Method mcbridge$isUsingTerraBlenderMethod;

    @Unique
    private static volatile Method mcbridge$buildRulesMethod;

    @Unique
    private static volatile boolean mcbridge$loggedSurfaceSuccess = false;

    @Unique
    private static volatile boolean mcbridge$loggedSurfaceWarn = false;

    @Inject(method = "materialRule", at = @At("RETURN"), cancellable = true)
    private void mcbridge$prependVampirismSurfaceRules(CallbackInfoReturnable<Holder<MaterialRule>> cir) {
        if (this.seaLevel() != 63) {
            return;
        }
        BlockState def = this.defaultBlock();
        if (def == null || !def.is(Blocks.STONE)) {
            return;
        }
        Holder<MaterialRule> original = cir.getReturnValue();
        if (original == null) {
            return;
        }
        MaterialRule originalVal = original.value();
        Holder<MaterialRule> cached = MCBRIDGE_WRAPPED_RULES.get(originalVal);
        if (cached != null) {
            cir.setReturnValue(cached);
            return;
        }
        MaterialRule vampRule = mcbridge$resolveVampirismOverworldSurfaceRule();
        if (vampRule == null) {
            return;
        }
        Holder<MaterialRule> wrapped = Holder.direct(MaterialRules.sequence(vampRule, originalVal));
        MCBRIDGE_WRAPPED_RULES.put(originalVal, wrapped);
        cir.setReturnValue(wrapped);
        if (!mcbridge$loggedSurfaceSuccess) {
            mcbridge$loggedSurfaceSuccess = true;
            LoggerFactory.getLogger("mc-bridge").info("Prepended Vampirism overworld surface rules onto MC 26.3 NoiseGeneratorSettings");
        }
    }

    @Unique
    private static MaterialRule mcbridge$resolveVampirismOverworldSurfaceRule() {
        try {
            if (!mcbridge$vampLookupDone) {
                mcbridge$vampLookupDone = true;
                ClassLoader cl = NoiseGeneratorSettingsMixin.class.getClassLoader();
                Class<?> modCls = Class.forName("de.teamlapen.vampirism.VampirismMod", false, cl);
                Class<?> overworldCls = Class.forName(
                        "de.teamlapen.vampirism.common.world.biomes.OverworldModifications",
                        false,
                        cl
                );
                Method integrations = modCls.getMethod("integrations");
                Class<?> integrationsType = integrations.getReturnType();
                mcbridge$isUsingTerraBlenderMethod = integrationsType.getMethod("isUsingTerraBlender");
                mcbridge$buildRulesMethod = overworldCls.getMethod("buildOverworldSurfaceRules");
                mcbridge$integrationsMethod = integrations;
            }
            if (mcbridge$integrationsMethod == null
                    || mcbridge$isUsingTerraBlenderMethod == null
                    || mcbridge$buildRulesMethod == null) {
                return null;
            }
            Object services = mcbridge$integrationsMethod.invoke(null);
            if (services != null && Boolean.TRUE.equals(mcbridge$isUsingTerraBlenderMethod.invoke(services))) {
                return null;
            }
            Object rule = mcbridge$buildRulesMethod.invoke(null);
            return rule instanceof MaterialRule mr ? mr : null;
        } catch (Throwable t) {
            if (!mcbridge$loggedSurfaceWarn) {
                mcbridge$loggedSurfaceWarn = true;
                Throwable cause = t instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null
                        ? ite.getCause()
                        : t;
                LoggerFactory.getLogger("mc-bridge").warn("Failed to resolve Vampirism overworld surface rules: {}", cause.toString(), cause);
            }
            return null;
        }
    }
}
