package io.github.mcbridge;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.mcbridge.shim.forge.BridgeNeoForgeLifecycle;
import io.github.mcbridge.shim.forge.LegacyEventBusBridge;
import io.github.mcbridge.transform.BridgeCoordinator;
import net.fabricmc.api.ModInitializer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.Set;

/** Common Fabric mod entrypoint for MC Bridge 26.3. */
public final class BridgeMod implements ModInitializer {

    public static final String MOD_ID = "mc_bridge";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.registerLegacyDataComponents();
        registerBridgeLootConditions();
        LegacyEventBusBridge.wireGlobalFabricLifecycle();
        BridgeNeoForgeLifecycle.dispatchAllCommonLifecycleEvents();
        LOGGER.info("ErlikBridger (by Er1ikHan) 26.3 initialized ({} bridged mods active)", BridgeCoordinator.totalReportedBridgedCount());
    }

    private static void registerBridgeLootConditions() {
        registerLootConditionIfAbsent("neoforge", "can_item_perform_ability", CanItemPerformAbilityCondition.NEOFORGE_CODEC);
        registerLootConditionIfAbsent("forge", "can_tool_perform_action", CanItemPerformAbilityCondition.FORGE_CODEC);
    }

    private static void registerLootConditionIfAbsent(
            String namespace,
            String path,
            MapCodec<? extends LootItemCondition> codec
    ) {
        try {
            Identifier id = Identifier.fromNamespaceAndPath(namespace, path);
            if (!BuiltInRegistries.LOOT_CONDITION_TYPE.containsKey(id)) {
                Registry.register(BuiltInRegistries.LOOT_CONDITION_TYPE, id, codec);
            }
        } catch (Throwable t) {
            LOGGER.warn("Failed to register compat loot condition {}:{}: {}", namespace, path, t.toString());
        }
    }

    /** Compat loot condition backing {@code neoforge:can_item_perform_ability} and {@code forge:can_tool_perform_action}. */
    public record CanItemPerformAbilityCondition(String ability, boolean forgeAction) implements LootItemCondition {

        public static final MapCodec<CanItemPerformAbilityCondition> NEOFORGE_CODEC = RecordCodecBuilder.mapCodec(
                inst -> inst.group(
                        Codec.STRING.fieldOf("ability").forGetter(CanItemPerformAbilityCondition::ability)
                ).apply(inst, ability -> new CanItemPerformAbilityCondition(ability, false))
        );

        public static final MapCodec<CanItemPerformAbilityCondition> FORGE_CODEC = RecordCodecBuilder.mapCodec(
                inst -> inst.group(
                        Codec.STRING.fieldOf("action").forGetter(CanItemPerformAbilityCondition::ability)
                ).apply(inst, action -> new CanItemPerformAbilityCondition(action, true))
        );

        @Override
        public MapCodec<? extends LootItemCondition> codec() {
            return forgeAction ? FORGE_CODEC : NEOFORGE_CODEC;
        }

        @Override
        public Set<ContextKey<?>> getReferencedContextParams() {
            return Set.of(LootContextParams.TOOL);
        }

        @Override
        public boolean test(LootContext context) {
            ItemInstance tool = context.getOptional(LootContextParams.TOOL);
            if (tool == null || tool.count() <= 0) {
                return false;
            }
            String key = ability != null ? ability.toLowerCase(Locale.ROOT) : "";
            if (key.startsWith("shears")) {
                return tool.is(Items.SHEARS) || (tool instanceof ItemStack stack && stack.getItem() instanceof ShearsItem);
            }
            if (key.startsWith("axe")) {
                return tool.is(ItemTags.AXES);
            }
            if (key.startsWith("shovel")) {
                return tool.is(ItemTags.SHOVELS);
            }
            if (key.startsWith("hoe")) {
                return tool.is(ItemTags.HOES);
            }
            if (key.startsWith("pickaxe")) {
                return tool.is(ItemTags.PICKAXES);
            }
            if (key.startsWith("sword")) {
                return tool.is(ItemTags.SWORDS);
            }
            if (key.startsWith("shield")) {
                return tool.is(Items.SHIELD);
            }
            return true;
        }
    }
}
