package io.github.mcbridge.shim.mc;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.component.ItemAttributeModifiers;

/** Compatibility subclass replacing {@code net.minecraft.world.item.AxeItem} removed in MC 26.3. */
public class LegacyAxeItem extends Item {

    public LegacyAxeItem(ToolMaterial material, float attackDamage, float attackSpeed, Properties properties) {
        super(properties.axe(material, attackDamage, attackSpeed));
    }

    public LegacyAxeItem(LegacyToolAndArmorItems.LegacyTier tier, Properties properties) {
        super(properties != null && tier != null ? properties.axe(tier.toToolMaterial(), 6.0F, -3.1F) : properties);
    }

    public LegacyAxeItem(LegacyToolAndArmorItems.LegacyTier tier, int attackDamage, float attackSpeed, Properties properties) {
        this(tier, (float) attackDamage, attackSpeed, properties);
    }

    public LegacyAxeItem(LegacyToolAndArmorItems.LegacyTier tier, float attackDamage, float attackSpeed, Properties properties) {
        super(properties != null && tier != null ? properties.axe(tier.toToolMaterial(), attackDamage, attackSpeed) : properties);
    }

    public LegacyAxeItem(Properties properties) {
        super(properties);
    }

    public static ItemAttributeModifiers createAttributes(LegacyToolAndArmorItems.LegacyTier tier, int attackDamage, float attackSpeed) {
        return LegacyToolAndArmorItems.createToolAttributes(tier, attackDamage, attackSpeed);
    }

    public static ItemAttributeModifiers createAttributes(LegacyToolAndArmorItems.LegacyTier tier, float attackDamage, float attackSpeed) {
        return LegacyToolAndArmorItems.createToolAttributes(tier, attackDamage, attackSpeed);
    }
}
