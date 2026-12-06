package io.github.mcbridge.shim.mc;

import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorMaterials;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Compatibility item classes and interfaces removed or redesigned between MC 1.20.x–1.21.4 and 26.3
 * ({@code PickaxeItem}, {@code SwordItem}, {@code ArmorItem}, {@code Tier}, {@code Tiers},
 * {@code ArmorMaterial.Layer}, {@code SignItem}, {@code ItemNameBlockItem}, {@code Equipable}).
 */
public final class LegacyToolAndArmorItems {

    private static final java.util.concurrent.atomic.AtomicInteger FALLBACK_ID_SEQ = new java.util.concurrent.atomic.AtomicInteger(1);

    private LegacyToolAndArmorItems() {}

    public static Item.Properties createItemProperties() {
        return applyPendingItemId(new Item.Properties());
    }

    @SuppressWarnings("unchecked")
    public static Item.Properties applyPendingItemId(Item.Properties props) {
        if (props != null) {
            ResourceKey<?> key = io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.currentRegistrationKey();
            if (key != null && key.isFor(net.minecraft.core.registries.Registries.ITEM)) {
                props.setId((ResourceKey<Item>) key);
            } else {
                props.setId(ResourceKey.create(
                        net.minecraft.core.registries.Registries.ITEM,
                        Identifier.fromNamespaceAndPath("mc_bridge", "pending_item_" + FALLBACK_ID_SEQ.getAndIncrement())
                ));
            }
        }
        return props;
    }

    public static net.minecraft.world.level.block.state.BlockBehaviour.Properties createBlockProperties() {
        return applyPendingBlockId(net.minecraft.world.level.block.state.BlockBehaviour.Properties.of());
    }

    public static net.minecraft.world.level.block.state.BlockBehaviour.Properties createBlockPropertiesCopy(
            net.minecraft.world.level.block.state.BlockBehaviour source
    ) {
        net.minecraft.world.level.block.state.BlockBehaviour.Properties props = source != null
                ? net.minecraft.world.level.block.state.BlockBehaviour.Properties.ofFullCopy(source)
                : net.minecraft.world.level.block.state.BlockBehaviour.Properties.of();
        return applyPendingBlockId(props);
    }

    public static net.minecraft.world.level.block.state.BlockBehaviour.Properties createBlockPropertiesLegacyCopy(
            net.minecraft.world.level.block.state.BlockBehaviour source
    ) {
        net.minecraft.world.level.block.state.BlockBehaviour.Properties props = source != null
                ? net.minecraft.world.level.block.state.BlockBehaviour.Properties.ofLegacyCopy(source)
                : net.minecraft.world.level.block.state.BlockBehaviour.Properties.of();
        return applyPendingBlockId(props);
    }

    @SuppressWarnings("unchecked")
    public static net.minecraft.world.level.block.state.BlockBehaviour.Properties applyPendingBlockId(
            net.minecraft.world.level.block.state.BlockBehaviour.Properties props
    ) {
        if (props != null) {
            ResourceKey<?> key = io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.currentRegistrationKey();
            if (key != null && key.isFor(net.minecraft.core.registries.Registries.BLOCK)) {
                props.setId((ResourceKey<Block>) key);
            } else {
                props.setId(ResourceKey.create(
                        net.minecraft.core.registries.Registries.BLOCK,
                        Identifier.fromNamespaceAndPath("mc_bridge", "pending_block_" + FALLBACK_ID_SEQ.getAndIncrement())
                ));
            }
        }
        return props;
    }

    public static net.minecraft.world.item.SpawnEggItem createSpawnEggItem(
            net.minecraft.world.entity.EntityType<?> type,
            int backgroundColor,
            int highlightColor,
            Item.Properties properties
    ) {
        return new LegacySpawnEggItem(type, backgroundColor, highlightColor, properties);
    }

    public static net.minecraft.world.item.SpawnEggItem createSpawnEggItem(
            net.minecraft.world.entity.EntityType<?> type,
            Item.Properties properties
    ) {
        return createSpawnEggItem(type, -1, -1, properties);
    }

    private static Item.Properties applySpawnEggProps(
            net.minecraft.world.entity.EntityType<?> type,
            Item.Properties properties
    ) {
        return applySpawnEggProps(type, null, properties);
    }

    private static Item.Properties applySpawnEggProps(
            net.minecraft.world.entity.EntityType<?> type,
            Supplier<? extends net.minecraft.world.entity.EntityType<?>> typeSupplier,
            Item.Properties properties
    ) {
        Item.Properties safeProps = applyPendingItemId(properties != null ? properties : new Item.Properties());
        if (type != null) {
            return safeProps.spawnEgg(type);
        }
        if (typeSupplier != null) {
            return safeProps.delayedComponent(
                    net.minecraft.core.component.DataComponents.ENTITY_DATA,
                    provider -> {
                        net.minecraft.world.entity.EntityType<?> resolved = safeResolveEntityType(typeSupplier);
                        return resolved != null
                                ? net.minecraft.world.item.component.TypedEntityData.of(resolved, new net.minecraft.nbt.CompoundTag())
                                : null;
                    }
            );
        }
        return safeProps;
    }

    private static net.minecraft.world.entity.EntityType<?> safeResolveEntityType(
            Supplier<? extends net.minecraft.world.entity.EntityType<?>> supplier
    ) {
        if (supplier == null) {
            return null;
        }
        try {
            return supplier.get();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static net.minecraft.world.item.SpawnEggItem spawnEggById(net.minecraft.world.entity.EntityType<?> type) {
        if (type == null) {
            return null;
        }
        return net.minecraft.world.item.SpawnEggItem.byId(type)
                .map(Holder::value)
                .filter(net.minecraft.world.item.SpawnEggItem.class::isInstance)
                .map(net.minecraft.world.item.SpawnEggItem.class::cast)
                .orElse(null);
    }

    public static net.minecraft.world.entity.EntityType<?> getSpawnEggType(
            net.minecraft.world.item.SpawnEggItem item,
            net.minecraft.nbt.CompoundTag tag
    ) {
        if (item instanceof LegacySpawnEggItem legacy) {
            return legacy.getType(tag);
        }
        if (item != null) {
            try {
                return net.minecraft.world.item.SpawnEggItem.getType(item.getDefaultInstance());
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    public static int getSpawnEggColor(net.minecraft.world.item.SpawnEggItem item, int tintIndex) {
        if (item instanceof LegacySpawnEggItem legacy) {
            return legacy.getColor(tintIndex);
        }
        return -1;
    }

    /** Superclass adapter restoring legacy 1.20.x–1.21.x {@code SpawnEggItem} constructors & methods. */
    public static class LegacySpawnEggItem extends net.minecraft.world.item.SpawnEggItem {
        private final net.minecraft.world.entity.EntityType<?> legacyEntityType;
        private final Supplier<? extends net.minecraft.world.entity.EntityType<?>> legacyTypeSupplier;
        private final int backgroundColor;
        private final int highlightColor;

        public LegacySpawnEggItem(Item.Properties properties) {
            this((net.minecraft.world.entity.EntityType<?>) null, -1, -1, properties);
        }

        public LegacySpawnEggItem(
                net.minecraft.world.entity.EntityType<?> type,
                int backgroundColor,
                int highlightColor,
                Item.Properties properties
        ) {
            super(applySpawnEggProps(type, properties));
            this.legacyEntityType = type;
            this.legacyTypeSupplier = null;
            this.backgroundColor = backgroundColor;
            this.highlightColor = highlightColor;
        }

        public LegacySpawnEggItem(net.minecraft.world.entity.EntityType<?> type, Item.Properties properties) {
            this(type, -1, -1, properties);
        }

        public LegacySpawnEggItem(
                Supplier<? extends net.minecraft.world.entity.EntityType<?>> typeSupplier,
                int backgroundColor,
                int highlightColor,
                Item.Properties properties
        ) {
            super(applySpawnEggProps(null, typeSupplier, properties));
            this.legacyEntityType = null;
            this.legacyTypeSupplier = typeSupplier;
            this.backgroundColor = backgroundColor;
            this.highlightColor = highlightColor;
        }

        public LegacySpawnEggItem(
                Supplier<? extends net.minecraft.world.entity.EntityType<?>> typeSupplier,
                Item.Properties properties
        ) {
            this(typeSupplier, -1, -1, properties);
        }

        public net.minecraft.world.entity.EntityType<?> resolveEntityType() {
            if (legacyEntityType != null) {
                return legacyEntityType;
            }
            return safeResolveEntityType(legacyTypeSupplier);
        }

        public net.minecraft.world.entity.EntityType<?> getType(net.minecraft.nbt.CompoundTag tag) {
            return resolveEntityType();
        }

        public void ensureEntityDataBound(ItemStack stack) {
            if (stack == null) {
                return;
            }
            if (net.minecraft.world.item.SpawnEggItem.getType(stack) != null) {
                return;
            }
            net.minecraft.world.entity.EntityType<?> resolved = resolveEntityType();
            if (resolved == null) {
                return;
            }
            net.minecraft.world.item.component.TypedEntityData<net.minecraft.world.entity.EntityType<?>> typed =
                    net.minecraft.world.item.component.TypedEntityData.of(resolved, new net.minecraft.nbt.CompoundTag());
            try {
                Holder.Reference<Item> ref = this.builtInRegistryHolder();
                if (ref != null) {
                    net.minecraft.core.component.DataComponentMap existing =
                            ref.areComponentsBound() ? ref.components() : null;
                    net.minecraft.core.component.DataComponentMap.Builder b =
                            net.minecraft.core.component.DataComponentMap.builder();
                    if (existing != null && !existing.isEmpty()) {
                        b.addAll(existing);
                    } else {
                        b.addAll(net.minecraft.core.component.DataComponents.COMMON_ITEM_COMPONENTS);
                    }
                    b.set(net.minecraft.core.component.DataComponents.ENTITY_DATA, typed);
                    ref.bindComponents(b.build());
                }
            } catch (Throwable ignored) {
            }
            if (net.minecraft.world.item.SpawnEggItem.getType(stack) == null) {
                stack.set(net.minecraft.core.component.DataComponents.ENTITY_DATA, typed);
            }
        }

        @Override
        public net.minecraft.world.InteractionResult useOn(net.minecraft.world.item.context.UseOnContext context) {
            if (context != null) {
                ensureEntityDataBound(context.getItemInHand());
            }
            return super.useOn(context);
        }

        @Override
        public net.minecraft.world.InteractionResult use(
                net.minecraft.world.level.Level level,
                net.minecraft.world.entity.player.Player player,
                net.minecraft.world.InteractionHand hand
        ) {
            if (player != null && hand != null) {
                ensureEntityDataBound(player.getItemInHand(hand));
            }
            return super.use(level, player, hand);
        }

        public int getColor(int tintIndex) {
            return tintIndex == 0 ? backgroundColor : highlightColor;
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.Tier}. */
    public interface LegacyTier {
        int getUses();

        float getSpeed();

        float getAttackDamageBonus();

        default TagKey<Block> getIncorrectBlocksForDrops() {
            return net.minecraft.tags.BlockTags.INCORRECT_FOR_IRON_TOOL;
        }

        int getEnchantmentValue();

        default int getLevel() {
            return 2;
        }

        default Ingredient getRepairIngredient() {
            return null;
        }

        default ToolMaterial toToolMaterial() {
            TagKey<Block> incorrect = getIncorrectBlocksForDrops();
            if (incorrect == null) {
                incorrect = BlockTags.INCORRECT_FOR_IRON_TOOL;
            }
            return new ToolMaterial(
                    incorrect,
                    Math.max(1, getUses()),
                    getSpeed(),
                    getAttackDamageBonus(),
                    Math.max(0, getEnchantmentValue()),
                    ItemTags.IRON_TOOL_MATERIALS
            );
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.Tiers}. */
    public enum LegacyTiers implements LegacyTier {
        WOOD(ToolMaterial.WOOD),
        STONE(ToolMaterial.STONE),
        COPPER(ToolMaterial.COPPER),
        IRON(ToolMaterial.IRON),
        DIAMOND(ToolMaterial.DIAMOND),
        GOLD(ToolMaterial.GOLD),
        NETHERITE(ToolMaterial.NETHERITE);

        private final ToolMaterial backing;

        LegacyTiers(ToolMaterial backing) {
            this.backing = backing;
        }

        @Override
        public int getUses() {
            return backing.durability();
        }

        @Override
        public float getSpeed() {
            return backing.speed();
        }

        @Override
        public float getAttackDamageBonus() {
            return backing.attackDamageBonus();
        }

        @Override
        public TagKey<Block> getIncorrectBlocksForDrops() {
            return backing.incorrectBlocksForDrops();
        }

        @Override
        public int getEnchantmentValue() {
            return backing.enchantmentValue();
        }

        @Override
        public ToolMaterial toToolMaterial() {
            return backing;
        }
    }

    public static ItemAttributeModifiers createToolAttributes(LegacyTier tier, float attackDamage, float attackSpeed) {
        float dmg = attackDamage + (tier != null ? tier.getAttackDamageBonus() : 0.0F);
        return createWeaponAttributes(dmg, attackSpeed);
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.PickaxeItem}. */
    public static class LegacyPickaxeItem extends Item {

        public LegacyPickaxeItem(LegacyTier tier, Properties properties) {
            super(properties != null && tier != null ? properties.pickaxe(tier.toToolMaterial(), 1.0F, -2.8F) : properties);
        }

        public LegacyPickaxeItem(LegacyTier tier, int attackDamage, float attackSpeed, Properties properties) {
            super(properties != null && tier != null ? properties.pickaxe(tier.toToolMaterial(), attackDamage, attackSpeed) : properties);
        }

        public LegacyPickaxeItem(ToolMaterial material, float attackDamage, float attackSpeed, Properties properties) {
            super(properties != null && material != null ? properties.pickaxe(material, attackDamage, attackSpeed) : properties);
        }

        public static ItemAttributeModifiers createAttributes(LegacyTier tier, float attackDamage, float attackSpeed) {
            float dmg = attackDamage + (tier != null ? tier.getAttackDamageBonus() : 0.0F);
            return LegacyToolAndArmorItems.createWeaponAttributes(dmg, attackSpeed);
        }

        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        }

        public ItemAttributeModifiers getDefaultAttributeModifiers(ItemStack stack) {
            return stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.DiggerItem} (superclass removed in 1.21.5+). */
    public static class LegacyDiggerItem extends Item {
        public LegacyDiggerItem(float attackDamage, float attackSpeed, LegacyTier tier, TagKey<Block> blocks, Properties properties) {
            super(properties != null && tier != null ? properties.pickaxe(tier.toToolMaterial(), attackDamage, attackSpeed) : properties);
        }

        public LegacyDiggerItem(LegacyTier tier, TagKey<Block> blocks, Properties properties) {
            super(properties != null && tier != null ? properties.pickaxe(tier.toToolMaterial(), 1.0F, -2.8F) : properties);
        }

        public LegacyDiggerItem(ToolMaterial material, TagKey<Block> blocks, float attackDamage, float attackSpeed, Properties properties) {
            super(properties != null && material != null ? properties.pickaxe(material, attackDamage, attackSpeed) : properties);
        }

        public static ItemAttributeModifiers createAttributes(LegacyTier tier, float attackDamage, float attackSpeed) {
            return LegacyPickaxeItem.createAttributes(tier, attackDamage, attackSpeed);
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.AxeItem}. */
    public static class LegacyAxeItem extends LegacyDiggerItem {
        public static java.util.Map<Block, Block> STRIPPABLES = new java.util.HashMap<>();

        public LegacyAxeItem(LegacyTier tier, Properties properties) {
            super(tier, BlockTags.MINEABLE_WITH_AXE, properties);
        }

        public LegacyAxeItem(LegacyTier tier, float attackDamage, float attackSpeed, Properties properties) {
            super(attackDamage, attackSpeed, tier, BlockTags.MINEABLE_WITH_AXE, properties);
        }

        public LegacyAxeItem(ToolMaterial material, float attackDamage, float attackSpeed, Properties properties) {
            super(material, BlockTags.MINEABLE_WITH_AXE, attackDamage, attackSpeed, properties);
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.ShovelItem}. */
    public static class LegacyShovelItem extends LegacyDiggerItem {
        public static java.util.Map<Block, net.minecraft.world.level.block.state.BlockState> FLATTENABLES = new java.util.HashMap<>();

        public LegacyShovelItem(LegacyTier tier, Properties properties) {
            super(tier, BlockTags.MINEABLE_WITH_SHOVEL, properties);
        }

        public LegacyShovelItem(LegacyTier tier, float attackDamage, float attackSpeed, Properties properties) {
            super(attackDamage, attackSpeed, tier, BlockTags.MINEABLE_WITH_SHOVEL, properties);
        }

        public LegacyShovelItem(ToolMaterial material, float attackDamage, float attackSpeed, Properties properties) {
            super(material, BlockTags.MINEABLE_WITH_SHOVEL, attackDamage, attackSpeed, properties);
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.HoeItem}. */
    public static class LegacyHoeItem extends LegacyDiggerItem {
        public static java.util.Map<Block, Object> TILLABLES = new java.util.HashMap<>();

        public LegacyHoeItem(LegacyTier tier, Properties properties) {
            super(tier, BlockTags.MINEABLE_WITH_HOE, properties);
        }

        public LegacyHoeItem(LegacyTier tier, int attackDamage, float attackSpeed, Properties properties) {
            super(attackDamage, attackSpeed, tier, BlockTags.MINEABLE_WITH_HOE, properties);
        }

        public LegacyHoeItem(LegacyTier tier, float attackDamage, float attackSpeed, Properties properties) {
            super(attackDamage, attackSpeed, tier, BlockTags.MINEABLE_WITH_HOE, properties);
        }

        public LegacyHoeItem(ToolMaterial material, float attackDamage, float attackSpeed, Properties properties) {
            super(material, BlockTags.MINEABLE_WITH_HOE, attackDamage, attackSpeed, properties);
        }

        public static java.util.function.Consumer<net.minecraft.world.item.context.UseOnContext> changeIntoState(
                net.minecraft.world.level.block.state.BlockState state
        ) {
            return ctx -> {
                if (ctx != null && state != null && ctx.getLevel() != null && ctx.getClickedPos() != null) {
                    ctx.getLevel().setBlock(ctx.getClickedPos(), state, 11);
                }
            };
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.DyeableArmorItem}. */
    public static class LegacyDyeableArmorItem extends LegacyArmorItem {
        public LegacyDyeableArmorItem(Holder<?> material, Type type, Properties properties) {
            super(material, type, properties);
        }

        public LegacyDyeableArmorItem(ArmorMaterial material, Type type, Properties properties) {
            super(material, type, properties);
        }

        public LegacyDyeableArmorItem(LegacyArmorMaterialInterface material, Type type, Properties properties) {
            super(material, type, properties);
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.SwordItem}. */
    public static class LegacySwordItem extends Item {

        public LegacySwordItem(LegacyTier tier, Properties properties) {
            super(properties != null && tier != null ? properties.sword(tier.toToolMaterial(), 3.0F, -2.4F) : properties);
        }

        public LegacySwordItem(LegacyTier tier, int attackDamage, float attackSpeed, Properties properties) {
            super(properties != null && tier != null ? properties.sword(tier.toToolMaterial(), attackDamage, attackSpeed) : properties);
        }

        public LegacySwordItem(ToolMaterial material, float attackDamage, float attackSpeed, Properties properties) {
            super(properties != null && material != null ? properties.sword(material, attackDamage, attackSpeed) : properties);
        }

        public static ItemAttributeModifiers createAttributes(LegacyTier tier, int attackDamage, float attackSpeed) {
            return createAttributes(tier, (float) attackDamage, attackSpeed);
        }

        public static ItemAttributeModifiers createAttributes(LegacyTier tier, float attackDamage, float attackSpeed) {
            float dmg = attackDamage + (tier != null ? tier.getAttackDamageBonus() : 0.0F);
            return LegacyToolAndArmorItems.createWeaponAttributes(dmg, attackSpeed);
        }

        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        }

        public ItemAttributeModifiers getDefaultAttributeModifiers(ItemStack stack) {
            return stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        }

        public boolean isPrimaryItemFor(ItemStack stack, Holder<?> enchantment) {
            return true;
        }

        public void setDamage(ItemStack stack, int damage) {
            stack.setDamageValue(damage);
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.ArmorItem}. */
    public static class LegacyArmorItem extends Item {

        public enum Type {
            HELMET(ArmorType.HELMET),
            CHESTPLATE(ArmorType.CHESTPLATE),
            LEGGINGS(ArmorType.LEGGINGS),
            BOOTS(ArmorType.BOOTS),
            BODY(ArmorType.BODY);

            private final ArmorType backing;

            Type(ArmorType backing) {
                this.backing = backing;
            }

            public int getDurability(int multiplier) {
                return backing.getDurability(multiplier);
            }

            public EquipmentSlot getSlot() {
                return backing.getSlot();
            }

            public String getName() {
                return backing.getName();
            }

            public ArmorType toArmorType() {
                return backing;
            }
        }

        protected final Holder<?> material;
        protected final LegacyArmorMaterialInterface legacyInterfaceMaterial;
        protected final Type type;

        public LegacyArmorItem(Holder<?> material, Type type, Properties properties) {
            super(applyArmorProps(material, type, properties));
            this.material = material;
            this.legacyInterfaceMaterial = null;
            this.type = type;
        }

        public LegacyArmorItem(ArmorMaterial material, Type type, Properties properties) {
            super(properties != null && material != null && type != null ? properties.humanoidArmor(material, type.toArmorType()) : properties);
            this.material = null;
            this.legacyInterfaceMaterial = null;
            this.type = type;
        }

        public LegacyArmorItem(LegacyArmorMaterialInterface material, Type type, Properties properties) {
            super(applyLegacyInterfaceArmorProps(material, type, properties));
            this.material = null;
            this.legacyInterfaceMaterial = material;
            this.type = type;
        }

        private static Properties applyLegacyInterfaceArmorProps(LegacyArmorMaterialInterface material, Type type, Properties properties) {
            if (properties == null || material == null || type == null) {
                return properties;
            }
            Map<ArmorType, Integer> defenseMap = new EnumMap<>(ArmorType.class);
            for (Type t : Type.values()) {
                try {
                    defenseMap.put(t.toArmorType(), material.getDefenseForType(t));
                } catch (Throwable ignored) {
                    defenseMap.put(t.toArmorType(), 2);
                }
            }
            SoundEvent sound = null;
            try {
                sound = material.getEquipSound();
            } catch (Throwable ignored) {
            }
            Holder<SoundEvent> soundHolder = sound != null ? Holder.direct(sound) : SoundEvents.ARMOR_EQUIP_IRON;
            String matName = null;
            try {
                matName = material.getName();
            } catch (Throwable ignored) {
            }
            Identifier assetId = (matName != null && matName.contains(":"))
                    ? Identifier.parse(matName)
                    : Identifier.fromNamespaceAndPath(
                            "minecraft",
                            matName != null && !matName.isBlank() ? matName.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_/-]", "_") : "iron"
                    );
            int durMult = 15;
            try {
                durMult = Math.max(1, material.getDurabilityForType(Type.HELMET) / 11);
            } catch (Throwable ignored) {
            }
            ArmorMaterial am = new ArmorMaterial(
                    durMult,
                    defenseMap,
                    material.getEnchantmentValue(),
                    soundHolder,
                    material.getToughness(),
                    material.getKnockbackResistance(),
                    ItemTags.IRON_TOOL_MATERIALS,
                    ResourceKey.create(EquipmentAssets.ROOT_ID, assetId)
            );
            return properties.humanoidArmor(am, type.toArmorType());
        }

        private static Properties applyArmorProps(Holder<?> materialHolder, Type type, Properties properties) {
            if (properties != null && materialHolder != null && type != null && materialHolder.value() instanceof ArmorMaterial am) {
                return properties.humanoidArmor(am, type.toArmorType());
            }
            return properties;
        }

        public Holder<?> getMaterial() {
            return material;
        }

        public LegacyArmorMaterialInterface getLegacyInterfaceMaterial() {
            return legacyInterfaceMaterial != null ? legacyInterfaceMaterial : new LegacyArmorMaterialInterface() {};
        }

        public Type getType() {
            return type;
        }

        public EquipmentSlot getEquipmentSlot() {
            return type != null ? type.getSlot() : EquipmentSlot.HEAD;
        }

        public void addTierInformation(List<Component> tooltip) {
        }

        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        }

        public boolean canEquip(ItemStack stack, EquipmentSlot slot, LivingEntity entity) {
            return type != null && type.getSlot() == slot;
        }

        public Identifier getArmorTexture(ItemStack stack, Entity entity, EquipmentSlot slot, LegacyArmorMaterial.Layer layer, boolean innerModel) {
            return layer != null ? layer.texture(innerModel) : Identifier.withDefaultNamespace("textures/models/armor/iron_layer_1.png");
        }

        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        }

        public void setDamage(ItemStack stack, int damage) {
            stack.setDamageValue(damage);
        }
    }

    public static LegacyArmorMaterialInterface getLegacyInterfaceMaterial(LegacyArmorItem item) {
        return item != null ? item.getLegacyInterfaceMaterial() : new LegacyArmorMaterialInterface() {};
    }

    public static float getXpRepairRatio(Item item, ItemStack stack) {
        return 2.0F;
    }

    public static boolean canEquipItem(Item item, ItemStack stack, EquipmentSlot slot, LivingEntity entity) {
        if (item instanceof LegacyArmorItem armor) {
            return armor.canEquip(stack, slot, entity);
        }
        return true;
    }

    public static boolean supportsEnchantment(Item item, ItemStack stack, Holder<?> enchantment) {
        return true;
    }

    @SuppressWarnings("unchecked")
    public static int itemStackGetEnchantmentLevel(ItemStack stack, Holder<?> enchantment) {
        if (stack == null || stack.isEmpty() || enchantment == null) {
            return 0;
        }
        try {
            Object raw = enchantment.value();
            if (!(raw instanceof net.minecraft.world.item.enchantment.Enchantment)) {
                return 0;
            }
            return net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(
                    (Holder<net.minecraft.world.item.enchantment.Enchantment>) enchantment,
                    stack
            );
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static boolean itemStackSupportsEnchantment(ItemStack stack, Holder<?> enchantment) {
        if (stack == null || stack.isEmpty() || enchantment == null) {
            return false;
        }
        return supportsEnchantment(stack.getItem(), stack, enchantment);
    }

    public static net.minecraft.world.item.Rarity getItemRarity(Item item, ItemStack stack) {
        return stack != null ? stack.getRarity() : net.minecraft.world.item.Rarity.COMMON;
    }

    public static Component getItemDescription(Item item) {
        return item != null ? Component.translatable(item.getDescriptionId()) : Component.empty();
    }

    private static volatile java.lang.reflect.Field cachedItemDescriptionIdField;

    private static java.lang.reflect.Field findItemDescriptionIdField() {
        java.lang.reflect.Field cached = cachedItemDescriptionIdField;
        if (cached != null) {
            return cached;
        }
        try {
            java.lang.reflect.Field f = Item.class.getDeclaredField("descriptionId");
            f.setAccessible(true);
            cachedItemDescriptionIdField = f;
            return f;
        } catch (Throwable ignored) {
            for (java.lang.reflect.Field f : Item.class.getDeclaredFields()) {
                if (f.getType() == String.class
                        && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    try {
                        f.setAccessible(true);
                        cachedItemDescriptionIdField = f;
                        return f;
                    } catch (Throwable ignoredInner) {
                    }
                }
            }
        }
        return null;
    }

    public static String getOrCreateDescriptionId(Item item) {
        if (item == null) {
            return "";
        }
        try {
            java.lang.reflect.Field f = findItemDescriptionIdField();
            if (f != null && f.get(item) instanceof String s && !s.isBlank()) {
                return s;
            }
        } catch (Throwable ignored) {
        }
        try {
            Identifier key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item);
            if (key != null && !"mc_bridge".equals(key.getNamespace())) {
                return net.minecraft.util.Util.makeDescriptionId(
                        item instanceof BlockItem ? "block" : "item",
                        key
                );
            }
        } catch (Throwable ignored) {
        }
        return "item.mc_bridge.unknown";
    }

    public static boolean itemStackCanPerformAction(
            ItemStack stack,
            io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.ItemAbility ability
    ) {
        if (stack == null || stack.isEmpty() || ability == null || ability.name() == null) {
            return false;
        }
        String name = ability.name();
        Item item = stack.getItem();
        if ("shield_block".equals(name)) {
            return (item instanceof net.minecraft.world.item.ShieldItem)
                    || stack.has(DataComponents.BLOCKS_ATTACKS);
        }
        if (name.startsWith("shears_")) {
            return item instanceof net.minecraft.world.item.ShearsItem || stack.is(ItemTags.SWORDS);
        }
        if (name.startsWith("axe_")) {
            return item instanceof LegacyAxeItem || stack.is(ItemTags.AXES);
        }
        if (name.startsWith("pickaxe_")) {
            return item instanceof LegacyPickaxeItem || stack.is(ItemTags.PICKAXES);
        }
        if (name.startsWith("shovel_")) {
            return item instanceof LegacyShovelItem || stack.is(ItemTags.SHOVELS);
        }
        if (name.startsWith("hoe_")) {
            return item instanceof LegacyHoeItem || stack.is(ItemTags.HOES);
        }
        if (name.startsWith("sword_")) {
            return item instanceof LegacySwordItem || stack.is(ItemTags.SWORDS);
        }
        return false;
    }

    public static EquipmentSlot getItemStackEquipmentSlot(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        net.minecraft.world.item.equipment.Equippable eq = stack.get(DataComponents.EQUIPPABLE);
        return eq != null ? eq.slot() : null;
    }

    public static ItemStack getCraftingRemainingItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        var rem = stack.getItem().getCraftingRemainder();
        return rem != null ? rem.create() : ItemStack.EMPTY;
    }

    public static boolean hasCraftingRemainingItem(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem().getCraftingRemainder() != null;
    }

    public static void noopAppendHoverText(
            Item item,
            ItemStack stack,
            Item.TooltipContext ctx,
            List<Component> tooltip,
            TooltipFlag flag
    ) {
    }

    public static Item.Properties withShiftDescription(Item.Properties props) {
        return props;
    }

    public static boolean hasCustomColor(Item item, ItemStack stack) {
        return stack != null && stack.has(net.minecraft.core.component.DataComponents.DYED_COLOR);
    }

    public static net.minecraft.world.entity.projectile.arrow.AbstractArrow customArrow(
            Item item,
            net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow,
            ItemStack projectileStack,
            ItemStack weaponStack
    ) {
        return arrow;
    }

    public static net.minecraft.nbt.CompoundTag getBlockEntityData(ItemStack stack) {
        if (stack == null) {
            return null;
        }
        var custom = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (custom != null) {
            var tag = custom.copyTag();
            if (tag.contains("BlockEntityTag")) {
                return tag.getCompound("BlockEntityTag").orElse(null);
            }
            return tag;
        }
        return null;
    }

    /** Bridge helper for constructing 1.21 {@code ArmorMaterial} descriptors mapped to 26.3 {@code ArmorMaterial}. */
    public static final class LegacyArmorMaterial {

        public record Layer(Identifier assetName, String suffix, boolean dyeable) {
            public Layer(Identifier assetName) {
                this(assetName, "", false);
            }

            public Identifier texture(boolean inner) {
                return Identifier.fromNamespaceAndPath(
                        assetName.getNamespace(),
                        "textures/entity/equipment/humanoid/" + assetName.getPath() + suffix + ".png"
                );
            }
        }

        public static ArmorMaterial createLegacy(
                Map<?, Integer> defense,
                int enchantmentValue,
                Holder<SoundEvent> equipSound,
                Supplier<Ingredient> repairIngredient,
                List<Layer> layers,
                float toughness,
                float knockbackResistance
        ) {
            Map<ArmorType, Integer> mapped = new EnumMap<>(ArmorType.class);
            if (defense != null) {
                for (Map.Entry<?, Integer> e : defense.entrySet()) {
                    ArmorType at = e.getKey() instanceof LegacyArmorItem.Type lt ? lt.toArmorType()
                            : (e.getKey() instanceof ArmorType t ? t : null);
                    if (at != null && e.getValue() != null) {
                        mapped.put(at, e.getValue());
                    }
                }
            }
            ResourceKey<EquipmentAsset> asset = EquipmentAssets.IRON;
            if (layers != null && !layers.isEmpty() && layers.get(0).assetName() != null) {
                asset = ResourceKey.create(EquipmentAssets.ROOT_ID, layers.get(0).assetName());
            }
            return new ArmorMaterial(
                    15,
                    mapped,
                    enchantmentValue,
                    equipSound != null ? equipSound : SoundEvents.ARMOR_EQUIP_IRON,
                    toughness,
                    knockbackResistance,
                    ItemTags.REPAIRS_IRON_ARMOR,
                    asset
            );
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.SignItem}. */
    public static class LegacySignItem extends StandingAndWallBlockItem {
        public LegacySignItem(Properties properties, Block standingBlock, Block wallBlock) {
            super(standingBlock, wallBlock, Direction.DOWN, properties);
        }

        public LegacySignItem(Block standingBlock, Block wallBlock, Properties properties) {
            super(standingBlock, wallBlock, Direction.DOWN, properties);
        }

        public LegacySignItem(Properties properties, Block standingBlock, Block wallBlock, Direction attachmentDirection) {
            super(standingBlock, wallBlock, attachmentDirection, properties);
        }

        public LegacySignItem(Direction attachmentDirection, Block standingBlock, Block wallBlock, Properties properties) {
            super(standingBlock, wallBlock, attachmentDirection, properties);
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.item.ItemNameBlockItem}. */
    public static class LegacyItemNameBlockItem extends BlockItem {
        public LegacyItemNameBlockItem(Block block, Properties properties) {
            super(block, properties);
        }
    }

    /** Compatibility marker for {@code net.minecraft.world.item.Equipable}. */
    public interface LegacyEquipable {
        EquipmentSlot getEquipmentSlot();

        default Holder<SoundEvent> getEquipSound() {
            return SoundEvents.ARMOR_EQUIP_GENERIC;
        }
    }

    /** Compatibility placeholder for {@code net.minecraft.world.item.ElytraItem}. */
    public static class LegacyElytraItem extends Item {
        public LegacyElytraItem(Properties properties) {
            super(properties);
        }

        public static boolean isFlyEnabled(ItemStack stack) {
            return stack != null && stack.getDamageValue() < stack.getMaxDamage() - 1;
        }
    }

    public static InteractionHand unusedHand() {
        return InteractionHand.MAIN_HAND;
    }

    public static InteractionResult passResult() {
        return InteractionResult.PASS;
    }

    static ItemAttributeModifiers createWeaponAttributes(float attackDamage, float attackSpeed) {
        return ItemAttributeModifiers.builder()
                .add(
                        Attributes.ATTACK_DAMAGE,
                        new AttributeModifier(Item.BASE_ATTACK_DAMAGE_ID, attackDamage, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND
                )
                .add(
                        Attributes.ATTACK_SPEED,
                        new AttributeModifier(Item.BASE_ATTACK_SPEED_ID, attackSpeed, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND
                )
                .build();
    }

    /** Class-typed adapter implementing the MC 26.3 {@link ArmorMaterials} interface so 1.21 subclasses link cleanly without eager bootstrap. */
    public static class LegacyArmorMaterials implements ArmorMaterials {
        public static final ResourceKey<net.minecraft.core.Registry<ArmorMaterial>> ARMOR_MATERIAL_REGISTRY =
                ResourceKey.createRegistryKey(Identifier.withDefaultNamespace("armor_material"));

        public LegacyArmorMaterials() {}
    }

    /** Lazy {@link Holder}-typed armor material constants matching MC 1.21.1 {@code ArmorMaterials.*} descriptors. */
    public static final class LegacyArmorMaterialHolders {
        private LegacyArmorMaterialHolders() {}

        public static final Holder<ArmorMaterial> LEATHER = Holder.direct(ArmorMaterials.LEATHER);
        public static final Holder<ArmorMaterial> COPPER = Holder.direct(ArmorMaterials.COPPER);
        public static final Holder<ArmorMaterial> CHAIN = Holder.direct(ArmorMaterials.CHAINMAIL);
        public static final Holder<ArmorMaterial> CHAINMAIL = Holder.direct(ArmorMaterials.CHAINMAIL);
        public static final Holder<ArmorMaterial> IRON = Holder.direct(ArmorMaterials.IRON);
        public static final Holder<ArmorMaterial> GOLD = Holder.direct(ArmorMaterials.GOLD);
        public static final Holder<ArmorMaterial> DIAMOND = Holder.direct(ArmorMaterials.DIAMOND);
        public static final Holder<ArmorMaterial> TURTLE = Holder.direct(ArmorMaterials.TURTLE_SCUTE);
        public static final Holder<ArmorMaterial> TURTLE_SCUTE = Holder.direct(ArmorMaterials.TURTLE_SCUTE);
        public static final Holder<ArmorMaterial> NETHERITE = Holder.direct(ArmorMaterials.NETHERITE);
        public static final Holder<ArmorMaterial> ARMADILLO = Holder.direct(ArmorMaterials.ARMADILLO_SCUTE);
        public static final Holder<ArmorMaterial> ARMADILLO_SCUTE = Holder.direct(ArmorMaterials.ARMADILLO_SCUTE);
    }

    private static final Map<Object, Object> CONFIGURABLE_ARMOR_CONFIGS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public static void storeConfigurableArmorMaterialConfig(Object material, Object config) {
        if (material != null && config != null) {
            CONFIGURABLE_ARMOR_CONFIGS.put(material, config);
        }
    }

    public static int getArmorMaterialDefense(ArmorMaterial material, LegacyArmorItem.Type type) {
        if (material == null || type == null || material.defense() == null) {
            return 0;
        }
        return material.defense().getOrDefault(type.toArmorType(), 0);
    }

    public static Supplier<Ingredient> getArmorMaterialRepairIngredient(ArmorMaterial material) {
        return () -> Ingredient.of(net.minecraft.core.HolderSet.empty());
    }

    public static List<LegacyArmorMaterial.Layer> getArmorMaterialLayers(ArmorMaterial material) {
        Identifier assetId = (material != null && material.assetId() != null)
                ? material.assetId().identifier()
                : Identifier.withDefaultNamespace("iron");
        return List.of(new LegacyArmorMaterial.Layer(assetId));
    }

    /** Adapts 1.21.1 7-arg {@code ArmorMaterial} constructors to MC 26.3's {@link ArmorMaterial} record. */
    public static ArmorMaterial createArmorMaterial(
            Map<?, Integer> defense,
            int enchantmentValue,
            Holder<SoundEvent> equipSound,
            Supplier<Ingredient> repairIngredient,
            List<?> layers,
            float toughness,
            float knockbackResistance
    ) {
        Map<ArmorType, Integer> mapped = new EnumMap<>(ArmorType.class);
        if (defense != null) {
            for (Map.Entry<?, Integer> e : defense.entrySet()) {
                ArmorType at = e.getKey() instanceof LegacyArmorItem.Type lt ? lt.toArmorType()
                        : (e.getKey() instanceof ArmorType t ? t : null);
                if (at != null && e.getValue() != null) {
                    mapped.put(at, e.getValue());
                }
            }
        }
        ResourceKey<EquipmentAsset> asset = EquipmentAssets.IRON;
        if (layers != null && !layers.isEmpty() && layers.get(0) instanceof LegacyArmorMaterial.Layer layer && layer.assetName() != null) {
            asset = ResourceKey.create(EquipmentAssets.ROOT_ID, layer.assetName());
        }
        Holder<SoundEvent> safeSound = equipSound != null ? equipSound : SoundEvents.ARMOR_EQUIP_IRON;
        return new ArmorMaterial(
                15,
                mapped,
                enchantmentValue,
                safeSound,
                toughness,
                knockbackResistance,
                ItemTags.IRON_TOOL_MATERIALS,
                asset
        );
    }

    /** Compatibility interface for MC 1.16.5–1.20.4 {@code net.minecraft.world.item.ArmorMaterial}. */
    public interface LegacyArmorMaterialInterface {
        default int getDurabilityForType(LegacyArmorItem.Type type) { return 15; }
        default int getDefenseForType(LegacyArmorItem.Type type) { return getDefense(type); }
        default int getDefense(LegacyArmorItem.Type type) { return 2; }
        default int getEnchantmentValue() { return 9; }
        default SoundEvent getEquipSound() { return SoundEvents.ARMOR_EQUIP_IRON.value(); }
        default Ingredient getRepairIngredient() { return null; }
        default String getName() { return "iron"; }
        default float getToughness() { return 0.0F; }
        default float getKnockbackResistance() { return 0.0F; }
    }

    /** Vanilla enum stand-in implementing {@link LegacyArmorMaterialInterface} for 1.16.5–1.20.4 mods. */
    public enum LegacyInterfaceArmorMaterials implements LegacyArmorMaterialInterface {
        LEATHER("leather", 5, 1, 15),
        CHAIN("chainmail", 15, 2, 12),
        IRON("iron", 15, 2, 9),
        GOLD("gold", 7, 2, 25),
        DIAMOND("diamond", 33, 3, 10),
        TURTLE("turtle", 25, 2, 9),
        NETHERITE("netherite", 37, 3, 15);

        private final String name;
        private final int durMult;
        private final int def;
        private final int ench;

        LegacyInterfaceArmorMaterials(String name, int durMult, int def, int ench) {
            this.name = name;
            this.durMult = durMult;
            this.def = def;
            this.ench = ench;
        }

        @Override public int getDurabilityForType(LegacyArmorItem.Type type) { return durMult * 13; }
        @Override public int getDefense(LegacyArmorItem.Type type) { return def; }
        @Override public int getEnchantmentValue() { return ench; }
        @Override public String getName() { return name; }
    }

    /** Superclass adapter for legacy MC 1.16.5–1.20.4 subclasses of {@code Enchantment} (now a final record in 26.3). */
    public static class LegacyEnchantment {
        private static final net.minecraft.world.item.enchantment.Enchantment FALLBACK_VANILLA = buildFallbackVanillaEnchantment();
        private static final java.util.Map<String, net.minecraft.world.item.enchantment.Enchantment> NAMED_ENCHANTMENTS =
                new java.util.concurrent.ConcurrentHashMap<>();

        private final LegacyWorldgenAndDataBridge.EnchantmentRarity rarity;
        private final LegacyWorldgenAndDataBridge.EnchantmentCategory category;
        private final EquipmentSlot[] slots;
        private volatile net.minecraft.world.item.enchantment.Enchantment vanillaMirror;

        protected LegacyEnchantment() {
            this(LegacyWorldgenAndDataBridge.EnchantmentRarity.COMMON, LegacyWorldgenAndDataBridge.EnchantmentCategory.WEARABLE, new EquipmentSlot[0]);
        }

        protected LegacyEnchantment(
                LegacyWorldgenAndDataBridge.EnchantmentRarity rarity,
                LegacyWorldgenAndDataBridge.EnchantmentCategory category,
                EquipmentSlot... slots
        ) {
            this.rarity = rarity != null ? rarity : LegacyWorldgenAndDataBridge.EnchantmentRarity.COMMON;
            this.category = category != null ? category : LegacyWorldgenAndDataBridge.EnchantmentCategory.WEARABLE;
            this.slots = slots != null ? slots : new EquipmentSlot[0];
        }

        public LegacyWorldgenAndDataBridge.EnchantmentRarity getRarity() { return rarity; }
        public LegacyWorldgenAndDataBridge.EnchantmentCategory getCategory() { return category; }
        public EquipmentSlot[] getSlots() { return slots; }
        public int getMinLevel() { return 1; }
        public int getMaxLevel() { return 1; }
        public int getMinCost(int level) { return 1 + level * 10; }
        public int getMaxCost(int level) { return getMinCost(level) + 5; }
        public int getDamageProtection(int level, net.minecraft.world.damagesource.DamageSource source) { return 0; }
        public float getDamageBonus(int level, LegacyWorldgenAndDataBridge.MobType mobType) { return 0.0F; }
        public float getDamageBonus(int level, Object mobType, ItemStack enchantedItem) { return 0.0F; }
        public boolean checkCompatibility(net.minecraft.world.item.enchantment.Enchantment other) { return true; }
        public boolean checkCompatibility(LegacyEnchantment other) { return this != other; }
        public boolean isCompatibleWith(net.minecraft.world.item.enchantment.Enchantment other) { return checkCompatibility(other); }
        public boolean canEnchant(ItemStack stack) { return stack != null && category.canEnchant(stack.getItem()); }
        public boolean canApplyAtEnchantingTable(ItemStack stack) { return canEnchant(stack); }
        public void doPostAttack(LivingEntity attacker, Entity target, int level) {}
        public void doPostHurt(LivingEntity target, Entity attacker, int level) {}
        public boolean isTreasureOnly() { return false; }
        public boolean isCurse() { return false; }
        public boolean isTradeable() { return true; }
        public boolean isDiscoverable() { return true; }
        public boolean isAllowedOnBooks() { return true; }
        public String getDescriptionId() { return "enchantment.mcbridge.legacy"; }
        public Component getFullname(int level) { return Component.translatable(getDescriptionId()); }

        public net.minecraft.world.item.enchantment.Enchantment toVanilla() {
            net.minecraft.world.item.enchantment.Enchantment mirror = this.vanillaMirror;
            if (mirror == null) {
                mirror = buildVanillaEnchantment(getClass().getSimpleName());
                this.vanillaMirror = mirror;
            }
            return mirror;
        }

        private static net.minecraft.world.item.enchantment.Enchantment buildFallbackVanillaEnchantment() {
            return buildVanillaEnchantment("legacy");
        }

        private static net.minecraft.world.item.enchantment.Enchantment buildVanillaEnchantment(String label) {
            return new net.minecraft.world.item.enchantment.Enchantment(
                    Component.literal(label != null && !label.isEmpty() ? label : "legacy"),
                    net.minecraft.world.item.enchantment.Enchantment.definition(
                            net.minecraft.core.HolderSet.empty(),
                            1,
                            1,
                            net.minecraft.world.item.enchantment.Enchantment.constantCost(1),
                            net.minecraft.world.item.enchantment.Enchantment.constantCost(10),
                            1
                    ),
                    net.minecraft.core.HolderSet.empty(),
                    net.minecraft.core.component.DataComponentMap.EMPTY
            );
        }
    }

    public static net.minecraft.world.item.enchantment.Enchantment asVanillaEnchantment(Object obj) {
        if (obj instanceof net.minecraft.world.item.enchantment.Enchantment e) {
            return e;
        }
        if (obj instanceof LegacyEnchantment le) {
            return le.toVanilla();
        }
        return LegacyEnchantment.FALLBACK_VANILLA;
    }

    public static net.minecraft.world.item.enchantment.Enchantment resolveEnchantmentField(String fieldName) {
        String key = fieldName != null ? fieldName : "PROTECTION";
        return LegacyEnchantment.NAMED_ENCHANTMENTS.computeIfAbsent(key, k -> new net.minecraft.world.item.enchantment.Enchantment(
                Component.literal(k.toLowerCase(java.util.Locale.ROOT)),
                net.minecraft.world.item.enchantment.Enchantment.definition(
                        net.minecraft.core.HolderSet.empty(),
                        1,
                        1,
                        net.minecraft.world.item.enchantment.Enchantment.constantCost(1),
                        net.minecraft.world.item.enchantment.Enchantment.constantCost(10),
                        1
                ),
                net.minecraft.core.HolderSet.empty(),
                net.minecraft.core.component.DataComponentMap.EMPTY
        ));
    }

    private static final java.util.UUID LEGACY_BASE_ATTACK_DAMAGE_UUID =
            java.util.UUID.fromString("CB3F55D3-645C-4F38-A497-9C13A33DB5CF");
    private static final java.util.UUID LEGACY_BASE_ATTACK_SPEED_UUID =
            java.util.UUID.fromString("FA233E1C-4180-4865-B01B-BCCE9785ACA3");

    public static java.util.UUID resolveBaseAttributeUuid(String fieldName) {
        if ("BASE_ATTACK_SPEED_UUID".equals(fieldName)
                || "f_41375_".equals(fieldName)
                || "field_8001".equals(fieldName)) {
            return LEGACY_BASE_ATTACK_SPEED_UUID;
        }
        return LEGACY_BASE_ATTACK_DAMAGE_UUID;
    }

    public static boolean isFoodMeat(net.minecraft.world.food.FoodProperties food) {
        return false;
    }

    public static boolean canEquipItemStack(ItemStack stack, EquipmentSlot slot, LivingEntity entity) {
        return stack != null && slot != null && (entity == null || entity.getEquipmentSlotForItem(stack) == slot);
    }

    public static net.minecraft.world.item.ItemStackTemplate getItemStackCraftingRemainder(ItemStack stack) {
        return stack != null && !stack.isEmpty() ? stack.getItem().getCraftingRemainder() : null;
    }

    public static net.minecraft.nbt.CompoundTag saveItemStack(ItemStack stack, net.minecraft.nbt.CompoundTag tag) {
        return tag != null ? tag : new net.minecraft.nbt.CompoundTag();
    }

    public static net.minecraft.nbt.Tag saveItemStackWithLookup(
            ItemStack stack,
            net.minecraft.core.HolderLookup.Provider provider,
            net.minecraft.nbt.Tag tag
    ) {
        return tag != null ? tag : new net.minecraft.nbt.CompoundTag();
    }

    public static ItemStack parseOptionalItemStack(
            net.minecraft.core.HolderLookup.Provider provider,
            net.minecraft.nbt.CompoundTag tag
    ) {
        return ItemStack.EMPTY;
    }

    public static boolean hurtItemStack(
            ItemStack stack,
            int amount,
            net.minecraft.util.RandomSource random,
            net.minecraft.server.level.ServerPlayer user
    ) {
        if (stack == null || stack.isEmpty() || !stack.isDamageableItem() || amount <= 0) {
            return false;
        }
        int nextDamage = stack.getDamageValue() + amount;
        if (nextDamage >= stack.getMaxDamage()) {
            stack.shrink(1);
            return true;
        }
        stack.setDamageValue(nextDamage);
        return false;
    }

    public static com.google.common.collect.Multimap<net.minecraft.world.entity.ai.attributes.Attribute, AttributeModifier> getItemStackAttributeModifiers(
            ItemStack stack,
            EquipmentSlot slot
    ) {
        return com.google.common.collect.ArrayListMultimap.create();
    }

    public static net.minecraft.world.item.DyeColor getDyeItemColor(net.minecraft.world.item.DyeItem item) {
        if (item == null) {
            return net.minecraft.world.item.DyeColor.WHITE;
        }
        net.minecraft.world.item.DyeColor direct = item.components().get(DataComponents.DYE);
        if (direct != null) {
            return direct;
        }
        try {
            Identifier key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item);
            String path = key != null ? key.getPath() : "";
            if (path.endsWith("_dye")) {
                return net.minecraft.world.item.DyeColor.byName(path.substring(0, path.length() - 4), net.minecraft.world.item.DyeColor.WHITE);
            }
        } catch (Throwable ignored) {
        }
        return net.minecraft.world.item.DyeColor.WHITE;
    }

    public static int getItemEnchantmentLevel(
            net.minecraft.world.item.enchantment.Enchantment enchantment,
            ItemStack stack
    ) {
        if (enchantment == null || stack == null || stack.isEmpty()) {
            return 0;
        }
        for (var entry : stack.getEnchantments().entrySet()) {
            if (entry.getKey().isBound() && entry.getKey().value().equals(enchantment)) {
                return entry.getIntValue();
            }
        }
        return 0;
    }

    public static boolean legacyHurtEnemy(Item item, ItemStack stack, LivingEntity target, LivingEntity attacker) {
        if (item != null && stack != null) {
            item.hurtEnemy(stack, target, attacker);
        }
        return true;
    }

    public static boolean itemStackHurtEnemy(ItemStack stack, LivingEntity target, Player player) {
        return stack != null && stack.hurtEnemy(target, (LivingEntity) player);
    }

    public static void itemStackPostHurtEnemy(ItemStack stack, LivingEntity target, Player player) {
        if (stack != null) {
            stack.postHurtEnemy(target, (LivingEntity) player);
        }
    }
}
