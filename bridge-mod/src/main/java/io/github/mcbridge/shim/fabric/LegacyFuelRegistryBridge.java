package io.github.mcbridge.shim.fabric;

import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Compatibility facade for {@code net.fabricmc.fabric.api.registry.FuelRegistry} removed in
 * Fabric API 26.3 after Minecraft moved furnace fuels to data-driven {@code CookingFuel} components.
 */
public final class LegacyFuelRegistryBridge {

    public static final LegacyFuelRegistryBridge INSTANCE = new LegacyFuelRegistryBridge();

    private final Map<ItemLike, Integer> itemFuels = new LinkedHashMap<>();
    private final Map<TagKey<Item>, Integer> tagFuels = new LinkedHashMap<>();

    private LegacyFuelRegistryBridge() {}

    public static LegacyFuelRegistryBridge getInstance() {
        return INSTANCE;
    }

    public synchronized void add(ItemLike item, Integer value) {
        if (item != null && value != null && value > 0) {
            itemFuels.put(item, value);
        }
    }

    public synchronized void add(TagKey<Item> tag, Integer value) {
        if (tag != null && value != null && value > 0) {
            tagFuels.put(tag, value);
        }
    }

    public synchronized void add(ItemLike item, Object value) {
        if (value instanceof Number n) {
            add(item, Integer.valueOf(n.intValue()));
        }
    }

    @SuppressWarnings("unchecked")
    public synchronized void add(Object itemOrTag, Object value) {
        if (!(value instanceof Number n)) {
            return;
        }
        Integer cookTime = Integer.valueOf(n.intValue());
        if (itemOrTag instanceof ItemLike item) {
            add(item, cookTime);
        } else if (itemOrTag instanceof TagKey<?> tag) {
            add((TagKey<Item>) tag, cookTime);
        }
    }

    public synchronized Integer get(ItemLike item) {
        return item == null ? null : itemFuels.get(item);
    }

    public synchronized void remove(ItemLike item) {
        itemFuels.remove(item);
    }

    public synchronized void remove(TagKey<Item> tag) {
        tagFuels.remove(tag);
    }

    public synchronized void clear(ItemLike item) {
        itemFuels.remove(item);
    }

    public synchronized void clear(TagKey<Item> tag) {
        tagFuels.remove(tag);
    }

    public synchronized Map<ItemLike, Integer> itemFuelsView() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(itemFuels));
    }

    public static final class Builder {
        public void add(ItemLike item, int cookTime) {
            INSTANCE.add(item, cookTime);
        }

        public void add(TagKey<Item> tag, int cookTime) {
            INSTANCE.add(tag, cookTime);
        }

        public void remove(ItemLike item) {
            INSTANCE.remove(item);
        }

        public void remove(TagKey<Item> tag) {
            INSTANCE.remove(tag);
        }
    }
}
