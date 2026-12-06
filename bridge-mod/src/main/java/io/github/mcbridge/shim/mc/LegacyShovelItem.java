package io.github.mcbridge.shim.mc;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/** Compatibility subclass replacing {@code net.minecraft.world.item.ShovelItem} removed in MC 26.3. */
public class LegacyShovelItem extends Item {

    public LegacyShovelItem(ToolMaterial material, float attackDamage, float attackSpeed, Properties properties) {
        super(properties.shovel(material, attackDamage, attackSpeed));
    }

    public LegacyShovelItem(LegacyToolAndArmorItems.LegacyTier tier, Properties properties) {
        super(properties != null && tier != null ? properties.shovel(tier.toToolMaterial(), 1.5F, -3.0F) : properties);
    }

    public LegacyShovelItem(LegacyToolAndArmorItems.LegacyTier tier, int attackDamage, float attackSpeed, Properties properties) {
        this(tier, (float) attackDamage, attackSpeed, properties);
    }

    public LegacyShovelItem(LegacyToolAndArmorItems.LegacyTier tier, float attackDamage, float attackSpeed, Properties properties) {
        super(properties != null && tier != null ? properties.shovel(tier.toToolMaterial(), attackDamage, attackSpeed) : properties);
    }

    public LegacyShovelItem(Properties properties) {
        super(properties);
    }

    public static ItemAttributeModifiers createAttributes(LegacyToolAndArmorItems.LegacyTier tier, int attackDamage, float attackSpeed) {
        return LegacyToolAndArmorItems.createToolAttributes(tier, attackDamage, attackSpeed);
    }

    public static ItemAttributeModifiers createAttributes(LegacyToolAndArmorItems.LegacyTier tier, float attackDamage, float attackSpeed) {
        return LegacyToolAndArmorItems.createToolAttributes(tier, attackDamage, attackSpeed);
    }
}
