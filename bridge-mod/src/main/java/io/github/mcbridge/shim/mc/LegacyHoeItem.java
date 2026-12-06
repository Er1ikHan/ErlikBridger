package io.github.mcbridge.shim.mc;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/** Compatibility subclass replacing {@code net.minecraft.world.item.HoeItem} removed in MC 26.3. */
public class LegacyHoeItem extends Item {

    public LegacyHoeItem(ToolMaterial material, float attackDamage, float attackSpeed, Properties properties) {
        super(properties.hoe(material, attackDamage, attackSpeed));
    }

    public LegacyHoeItem(LegacyToolAndArmorItems.LegacyTier tier, Properties properties) {
        super(properties != null && tier != null ? properties.hoe(tier.toToolMaterial(), -2.0F, -1.0F) : properties);
    }

    public LegacyHoeItem(LegacyToolAndArmorItems.LegacyTier tier, int attackDamage, float attackSpeed, Properties properties) {
        this(tier, (float) attackDamage, attackSpeed, properties);
    }

    public LegacyHoeItem(LegacyToolAndArmorItems.LegacyTier tier, float attackDamage, float attackSpeed, Properties properties) {
        super(properties != null && tier != null ? properties.hoe(tier.toToolMaterial(), attackDamage, attackSpeed) : properties);
    }

    public LegacyHoeItem(Properties properties) {
        super(properties);
    }

    public static ItemAttributeModifiers createAttributes(LegacyToolAndArmorItems.LegacyTier tier, int attackDamage, float attackSpeed) {
        return LegacyToolAndArmorItems.createToolAttributes(tier, attackDamage, attackSpeed);
    }

    public static ItemAttributeModifiers createAttributes(LegacyToolAndArmorItems.LegacyTier tier, float attackDamage, float attackSpeed) {
        return LegacyToolAndArmorItems.createToolAttributes(tier, attackDamage, attackSpeed);
    }
}
