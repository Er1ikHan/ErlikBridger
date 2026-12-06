package io.github.mcbridge.shim.forge;

import com.mojang.datafixers.util.Either;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Runtime bridge for Forge/NeoForge {@code DeferredRegister} (+ {@code Blocks}, {@code Items},
 * {@code DataComponents}, {@code Entities}), {@code DeferredHolder}, {@code DeferredBlock},
 * {@code DeferredItem}, and legacy Forge {@code RegistryObject}.
 */
public final class LegacyDeferredRegisterBridge {

    private static final ThreadLocal<ResourceKey<?>> CURRENT_REGISTRATION_KEY = new ThreadLocal<>();

    public static ResourceKey<?> currentRegistrationKey() {
        return CURRENT_REGISTRATION_KEY.get();
    }

    private LegacyDeferredRegisterBridge() {}

    /** Stand-in for {@code DeferredHolder} and Forge {@code RegistryObject}. */
    @SuppressWarnings("unchecked")
    public static class DeferredHolder<R, T extends R> extends Holder.Reference<T> implements Supplier<T> {
        private static final Map<String, DeferredHolder<?, ?>> KNOWN_VALUE_HOLDERS =
                new java.util.concurrent.ConcurrentHashMap<>();
        private final ResourceKey<? extends Registry<R>> registryKey;
        private final Identifier id;
        private final ResourceKey<R> key;
        private Supplier<? extends T> factory;
        private volatile T boundValue;
        private volatile Holder<R> registryHolder;

        protected DeferredHolder(ResourceKey<R> key) {
            this(
                    key != null ? key.registryKey() : null,
                    key != null ? key.identifier() : null,
                    key,
                    null
            );
        }

        protected DeferredHolder(
                ResourceKey<? extends Registry<R>> registryKey,
                Identifier id,
                ResourceKey<R> key,
                Supplier<? extends T> factory
        ) {
            super(
                    Holder.Reference.Type.STAND_ALONE,
                    null,
                    (ResourceKey<T>) (key != null ? key : createKeyUnchecked(registryKey, Objects.requireNonNull(id, "id"))),
                    null
            );
            this.registryKey = registryKey;
            this.id = Objects.requireNonNull(id, "id");
            this.key = key != null ? key : createKeyUnchecked(registryKey, id);
            this.factory = factory;
            if (factory != null) {
                KNOWN_VALUE_HOLDERS.put(knownHolderKey(this.registryKey, this.id), this);
            }
        }

        void bindFactory(Supplier<? extends T> factory) {
            this.factory = factory;
            if (factory != null) {
                KNOWN_VALUE_HOLDERS.put(knownHolderKey(this.registryKey, this.id), this);
            }
        }

        private static String knownHolderKey(ResourceKey<? extends Registry<?>> regKey, Identifier id) {
            return (regKey != null ? regKey.identifier().toString() : "*") + "/" + id;
        }

        public static <R, T extends R> DeferredHolder<R, T> create(ResourceKey<R> key) {
            Objects.requireNonNull(key, "key");
            ResourceKey<? extends Registry<R>> regKey = key.registryKey();
            return new DeferredHolder<>(regKey, key.identifier(), key, null);
        }

        public static <R, T extends R> DeferredHolder<R, T> create(
                ResourceKey<? extends Registry<R>> registryKey,
                Identifier valueName
        ) {
            Objects.requireNonNull(registryKey, "registryKey");
            Objects.requireNonNull(valueName, "valueName");
            return new DeferredHolder<>(registryKey, valueName, createKeyUnchecked(registryKey, valueName), null);
        }

        public static <R, T extends R> DeferredHolder<R, T> createBound(
                ResourceKey<? extends Registry<R>> registryKey,
                Identifier valueName,
                T value
        ) {
            DeferredHolder<R, T> holder = new DeferredHolder<>(
                    registryKey,
                    valueName,
                    createKeyUnchecked(registryKey, valueName),
                    () -> value
            );
            holder.boundValue = value;
            return holder;
        }

        public static <R, T extends R> DeferredHolder<R, T> create(
                Identifier valueName,
                ResourceKey<? extends Registry<R>> registryKey,
                String modid
        ) {
            return create(registryKey, valueName);
        }

        public static <R, T extends R> DeferredHolder<R, T> create(
                Identifier registryName,
                Identifier valueName
        ) {
            ResourceKey<Registry<R>> regKey = ResourceKey.createRegistryKey(registryName);
            return create(regKey, valueName);
        }

        @SuppressWarnings("unchecked")
        private static <R> ResourceKey<R> createKeyUnchecked(ResourceKey<? extends Registry<R>> regKey, Identifier id) {
            if (regKey == null) {
                return null;
            }
            return ResourceKey.create((ResourceKey<Registry<R>>) regKey, id);
        }

        @Override
        public T get() {
            return value();
        }

        @Override
        @SuppressWarnings("unchecked")
        public T value() {
            T v = this.boundValue;
            if (v != null) {
                resolveRegistryHolder();
                ensureItemComponentsBound(this.id, v, this.registryHolder);
                return v;
            }
            Registry<R> reg = resolveBuiltinRegistry(registryKey);
            if (reg != null && reg.containsKey(id)) {
                try {
                    R looked = reg.getValue(id);
                    if (looked != null) {
                        v = (T) looked;
                        this.boundValue = v;
                        resolveRegistryHolder();
                        ensureItemComponentsBound(this.id, v, this.registryHolder);
                        return v;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (factory != null) {
                realizeAndBind(reg);
                if (this.boundValue != null) {
                    resolveRegistryHolder();
                    ensureItemComponentsBound(this.id, this.boundValue, this.registryHolder);
                    return this.boundValue;
                }
            }
            DeferredHolder<?, ?> backing = KNOWN_VALUE_HOLDERS.get(knownHolderKey(registryKey, id));
            if (backing != null && backing != this) {
                T backingVal = (T) backing.value();
                if (backingVal != null) {
                    this.boundValue = backingVal;
                    resolveRegistryHolder();
                    ensureItemComponentsBound(this.id, backingVal, this.registryHolder);
                    return backingVal;
                }
            }
            throw new NullPointerException("Registry Object not present: " + id);
        }

        private static volatile java.lang.reflect.Field itemDescIdField;
        private static volatile java.lang.reflect.Field blockDescIdField;
        private static volatile java.lang.reflect.Field entityDescIdField;
        private static volatile java.lang.reflect.Field entityDescCompField;
        private static volatile java.lang.reflect.Field entityLootTableField;
        private static volatile boolean entityFieldsResolved;

        private static void ensureEntityFieldsResolved() {
            if (entityFieldsResolved) {
                return;
            }
            synchronized (DeferredHolder.class) {
                if (entityFieldsResolved) {
                    return;
                }
                try {
                    java.lang.reflect.Field fDescId = EntityType.class.getDeclaredField("descriptionId");
                    fDescId.setAccessible(true);
                    entityDescIdField = fDescId;
                } catch (Throwable ignored) {
                    for (java.lang.reflect.Field f : EntityType.class.getDeclaredFields()) {
                        if (f.getType() == String.class && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                            try {
                                f.setAccessible(true);
                                entityDescIdField = f;
                                break;
                            } catch (Throwable ignoredInner) {
                            }
                        }
                    }
                }
                try {
                    java.lang.reflect.Field fDesc = EntityType.class.getDeclaredField("description");
                    fDesc.setAccessible(true);
                    entityDescCompField = fDesc;
                } catch (Throwable ignored) {
                    for (java.lang.reflect.Field f : EntityType.class.getDeclaredFields()) {
                        if (f.getType() == net.minecraft.network.chat.Component.class
                                && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                            try {
                                f.setAccessible(true);
                                entityDescCompField = f;
                                break;
                            } catch (Throwable ignoredInner) {
                            }
                        }
                    }
                }
                try {
                    java.lang.reflect.Field fLoot = EntityType.class.getDeclaredField("lootTable");
                    fLoot.setAccessible(true);
                    entityLootTableField = fLoot;
                } catch (Throwable ignored) {
                    for (java.lang.reflect.Field f : EntityType.class.getDeclaredFields()) {
                        if (f.getType() == Optional.class && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                            try {
                                f.setAccessible(true);
                                entityLootTableField = f;
                                break;
                            } catch (Throwable ignoredInner) {
                            }
                        }
                    }
                }
                entityFieldsResolved = true;
            }
        }

        static void fixEntityTypeDescriptionAndLoot(EntityType<?> entityType, Identifier entryId) {
            if (entityType == null || entryId == null || "mc_bridge".equals(entryId.getNamespace())) {
                return;
            }
            ensureEntityFieldsResolved();
            try {
                String curDesc = entityType.getDescriptionId();
                if (curDesc == null || curDesc.contains(".mc_bridge.")) {
                    if (entityDescIdField != null) {
                        entityDescIdField.set(entityType, net.minecraft.util.Util.makeDescriptionId("entity", entryId));
                    }
                    if (entityDescCompField != null) {
                        entityDescCompField.set(entityType, null);
                    }
                }
            } catch (Throwable ignored) {
            }
            try {
                var curLoot = entityType.getDefaultLootTable();
                if (curLoot != null
                        && curLoot.isPresent()
                        && "mc_bridge".equals(curLoot.get().identifier().getNamespace())
                        && entityLootTableField != null) {
                    ResourceKey<net.minecraft.world.level.storage.loot.LootTable> fixedLoot = ResourceKey.create(
                            Registries.LOOT_TABLE,
                            entryId.withPrefix("entities/")
                    );
                    entityLootTableField.set(entityType, Optional.of(fixedLoot));
                }
            } catch (Throwable ignored) {
            }
        }

        private static void setItemDescriptionId(Item item, String descId) {
            if (item == null || descId == null) {
                return;
            }
            try {
                java.lang.reflect.Field f = itemDescIdField;
                if (f == null) {
                    for (java.lang.reflect.Field cand : Item.class.getDeclaredFields()) {
                        if (cand.getType() == String.class) {
                            cand.setAccessible(true);
                            f = cand;
                            itemDescIdField = f;
                            break;
                        }
                    }
                }
                if (f != null) {
                    f.set(item, descId);
                }
            } catch (Throwable ignored) {
            }
        }

        private static void setBlockDescriptionId(Block block, String descId) {
            if (block == null || descId == null) {
                return;
            }
            try {
                java.lang.reflect.Field f = blockDescIdField;
                if (f == null) {
                    for (java.lang.reflect.Field cand : BlockBehaviour.class.getDeclaredFields()) {
                        if (cand.getType() == String.class) {
                            cand.setAccessible(true);
                            f = cand;
                            blockDescIdField = f;
                            break;
                        }
                    }
                }
                if (f != null) {
                    f.set(block, descId);
                }
            } catch (Throwable ignored) {
            }
        }

        public static void ensureItemComponentsBound(Identifier entryId, Object val, Holder<?> holder) {
            if (val instanceof EntityType<?> entityType && entryId != null) {
                fixEntityTypeDescriptionAndLoot(entityType, entryId);
            }
            if (val instanceof Block block && entryId != null) {
                try {
                    String bDesc = block.getDescriptionId();
                    if (bDesc == null || bDesc.contains(".mc_bridge.pending_")) {
                        setBlockDescriptionId(block, net.minecraft.util.Util.makeDescriptionId("block", entryId));
                    }
                } catch (Throwable ignored) {
                }
            }
            if (val instanceof Item item) {
                try {
                    Holder.Reference<?> itemHolder = item.builtInRegistryHolder();
                    Identifier resolvedId = entryId;
                    if (resolvedId == null && itemHolder != null) {
                        resolvedId = itemHolder.unwrapKey().map(ResourceKey::identifier).orElse(null);
                    }
                    boolean isBlockItem = item instanceof BlockItem;
                    String descId = item.getDescriptionId();
                    boolean descChanged = false;
                    if (resolvedId != null && !"mc_bridge".equals(resolvedId.getNamespace())) {
                        if (descId == null
                                || descId.contains(".mc_bridge.pending_")
                                || (isBlockItem && descId.startsWith("item."))) {
                            descId = net.minecraft.util.Util.makeDescriptionId(
                                    isBlockItem ? "block" : "item", resolvedId
                            );
                            setItemDescriptionId(item, descId);
                            descChanged = true;
                        }
                    }
                    if (itemHolder != null) {
                        bindRichItemComponents(itemHolder, item, resolvedId, descChanged);
                    }
                    if (holder instanceof Holder.Reference<?> ref && ref != itemHolder) {
                        bindRichItemComponents(ref, item, resolvedId, descChanged);
                    }
                } catch (Throwable ignored) {
                }
            } else if (holder instanceof Holder.Reference<?> ref) {
                try {
                    if (!ref.areComponentsBound()) {
                        ref.bindComponents(net.minecraft.core.component.DataComponents.COMMON_ITEM_COMPONENTS);
                    }
                } catch (Throwable ignored) {
                }
            }
        }

        private static void bindRichItemComponents(
                Holder.Reference<?> ref,
                Item item,
                Identifier resolvedId,
                boolean forceNameUpdate
        ) {
            boolean bound = ref.areComponentsBound();
            DataComponentMap existing = bound ? ref.components() : null;
            Identifier curModel = existing != null
                    ? existing.get(net.minecraft.core.component.DataComponents.ITEM_MODEL)
                    : null;
            net.minecraft.network.chat.Component curName = existing != null
                    ? existing.get(net.minecraft.core.component.DataComponents.ITEM_NAME)
                    : null;
            boolean needModel = resolvedId != null
                    && !"mc_bridge".equals(resolvedId.getNamespace())
                    && (curModel == null || "mc_bridge".equals(curModel.getNamespace()));
            boolean needName = forceNameUpdate || curName == null;
            net.minecraft.world.entity.EntityType<?> resolvedEggType = null;
            if (item instanceof io.github.mcbridge.shim.mc.LegacyToolAndArmorItems.LegacySpawnEggItem legacyEgg
                    && (existing == null || existing.get(net.minecraft.core.component.DataComponents.ENTITY_DATA) == null)) {
                resolvedEggType = legacyEgg.resolveEntityType();
            }
            boolean needEntityData = resolvedEggType != null;
            if (!bound || needModel || needName || needEntityData) {
                DataComponentMap.Builder b = DataComponentMap.builder();
                if (existing != null && !existing.isEmpty()) {
                    b.addAll(existing);
                } else {
                    b.addAll(net.minecraft.core.component.DataComponents.COMMON_ITEM_COMPONENTS);
                }
                if (needModel) {
                    b.set(net.minecraft.core.component.DataComponents.ITEM_MODEL, resolvedId);
                }
                if (needName && item.getDescriptionId() != null) {
                    b.set(
                            net.minecraft.core.component.DataComponents.ITEM_NAME,
                            net.minecraft.network.chat.Component.translatable(item.getDescriptionId())
                    );
                }
                if (needEntityData) {
                    b.set(
                            net.minecraft.core.component.DataComponents.ENTITY_DATA,
                            net.minecraft.world.item.component.TypedEntityData.of(
                                    resolvedEggType,
                                    new net.minecraft.nbt.CompoundTag()
                            )
                    );
                }
                ref.bindComponents(b.build());
            }
        }

        synchronized void realizeAndBind(Registry<R> targetRegistry) {
            if (this.boundValue == null && this.factory != null) {
                ResourceKey<?> prevKey = CURRENT_REGISTRATION_KEY.get();
                CURRENT_REGISTRATION_KEY.set(this.key);
                try {
                    this.boundValue = this.factory.get();
                } finally {
                    if (prevKey == null) {
                        CURRENT_REGISTRATION_KEY.remove();
                    } else {
                        CURRENT_REGISTRATION_KEY.set(prevKey);
                    }
                }
                if (this.boundValue instanceof net.minecraft.network.syncher.EntityDataSerializer<?> ser) {
                    @SuppressWarnings("unchecked")
                    T adapted = (T) io.github.mcbridge.shim.mc.LegacyVanillaTypesBridge.LegacyEntityDataSerializers
                            .ensureRegisteredAndAdapted(this.id, ser);
                    this.boundValue = adapted;
                }
                try {
                    bindValue(this.boundValue);
                } catch (Throwable ignored) {
                }
            }
            if (this.boundValue != null) {
                if (Registries.FEATURE.equals(registryKey)
                        && this.boundValue instanceof net.minecraft.world.level.levelgen.feature.Feature f) {
                    try {
                        if (!BuiltInRegistries.FEATURE_TYPE.containsKey(id)) {
                            Registry.register(BuiltInRegistries.FEATURE_TYPE, id, f.codec());
                        }
                    } catch (Throwable ignored) {
                    }
                } else if (Registries.CARVER.equals(registryKey)
                        && this.boundValue instanceof net.minecraft.world.level.levelgen.carver.WorldCarver c) {
                    try {
                        if (!BuiltInRegistries.CARVER_TYPE.containsKey(id)) {
                            Registry.register(BuiltInRegistries.CARVER_TYPE, id, c.codec());
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (targetRegistry != null && this.boundValue != null && this.registryHolder == null) {
                try {
                    if (!targetRegistry.containsKey(id)) {
                        @SuppressWarnings("unchecked")
                        R regVal = (R) coerceForRegistry(registryKey, id, this.boundValue);
                        if (key != null && regVal == this.boundValue) {
                            @SuppressWarnings("unchecked")
                            Holder.Reference<R> ref = (Holder.Reference<R>) Registry.registerForHolder(targetRegistry, key, regVal);
                            this.registryHolder = ref;
                        } else {
                            @SuppressWarnings("unchecked")
                            Holder.Reference<R> ref = (Holder.Reference<R>) Registry.registerForHolder(targetRegistry, id, regVal);
                            this.registryHolder = ref;
                        }
                    } else {
                        R existing = targetRegistry.getValue(id);
                        if (existing != null) {
                            this.registryHolder = targetRegistry.wrapAsHolder(existing);
                        }
                    }
                } catch (Throwable ignored) {
                    // Safe fallback when invoked outside full Minecraft registry bootstrap (e.g. unit tests).
                } finally {
                    ensureItemComponentsBound(this.id, this.boundValue, this.registryHolder);
                }
            } else if (this.boundValue != null) {
                ensureItemComponentsBound(this.id, this.boundValue, this.registryHolder);
            }
        }

        private static final java.util.Set<String> MAP_CODEC_REGISTRY_PATHS = java.util.Set.of(
                "worldgen/structure_placement",
                "worldgen/placement_modifier_type",
                "worldgen/structure_processor",
                "worldgen/block_state_provider_type",
                "worldgen/feature_type",
                "worldgen/carver_type",
                "worldgen/biome_source",
                "worldgen/chunk_generator",
                "worldgen/material_condition",
                "worldgen/material_rule",
                "worldgen/density_function_type",
                "worldgen/pool_alias_binding",
                "float_provider_type",
                "int_provider_type",
                "loot_pool_entry_type",
                "loot_function_type",
                "loot_condition_type",
                "loot_nbt_provider_type",
                "loot_score_provider_type",
                "context_float_provider_type",
                "context_int_provider_type",
                "enchantment_level_based_value_type",
                "enchantment_entity_effect_type",
                "enchantment_location_based_effect_type",
                "enchantment_value_effect_type",
                "enchantment_provider_type",
                "spawn_condition_type"
        );

        private static final Object PROXY_UNHANDLED = new Object();

        @FunctionalInterface
        private interface ProxyDispatch {
            Object handle(Object proxy, String name, Object[] args);
        }

        private static Object defaultReturnValue(Class<?> returnType) {
            if (returnType == boolean.class) return false;
            if (returnType == int.class) return 0;
            if (returnType == long.class) return 0L;
            if (returnType == float.class) return 0.0f;
            if (returnType == double.class) return 0.0d;
            if (returnType == short.class) return (short) 0;
            if (returnType == byte.class) return (byte) 0;
            if (returnType == char.class) return (char) 0;
            return null;
        }

        private static TagKey<?> werewolfFactionTag() {
            return TagKey.create(
                    ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("factionapi", "faction")),
                    Identifier.fromNamespaceAndPath("werewolves", "werewolf")
            );
        }

        private static String entryKeySuffix(Identifier entryId, String fallback) {
            return entryId != null
                    ? entryId.getNamespace() + "." + entryId.getPath()
                    : "werewolves." + fallback;
        }

        private static Object newInterfaceProxy(
                Class<?> apiIface,
                Object legacyTarget,
                ProxyDispatch dispatch
        ) {
            return java.lang.reflect.Proxy.newProxyInstance(
                    apiIface.getClassLoader(),
                    new Class<?>[]{apiIface},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        if ("equals".equals(name)) {
                            return args != null && args.length == 1 && args[0] == proxy;
                        }
                        if ("hashCode".equals(name)) {
                            return System.identityHashCode(proxy);
                        }
                        if ("toString".equals(name)) {
                            return legacyTarget.toString();
                        }
                        Object res = dispatch.handle(proxy, name, args);
                        return res != PROXY_UNHANDLED ? res : defaultReturnValue(method.getReturnType());
                    }
            );
        }

        private static Object readStaticFieldQuiet(String className, String fieldName, ClassLoader cl) {
            try {
                Class<?> cls = Class.forName(className, false, cl);
                return cls.getField(fieldName).get(null);
            } catch (Throwable ignored) {
                return null;
            }
        }

        public static Object coerceForRegistry(ResourceKey<? extends Registry<?>> registryKey, Object value) {
            return coerceForRegistry(registryKey, null, value, LegacyDeferredRegisterBridge.class.getClassLoader());
        }

        public static Object coerceForRegistry(
                ResourceKey<? extends Registry<?>> registryKey,
                Identifier entryId,
                Object value
        ) {
            return coerceForRegistry(registryKey, entryId, value, LegacyDeferredRegisterBridge.class.getClassLoader());
        }

        /** Adapts legacy bridge registry entries to native FactionApi, Vampirism, or vanilla codec types. */
        public static Object coerceForRegistry(
                ResourceKey<? extends Registry<?>> registryKey,
                Identifier entryId,
                Object value,
                ClassLoader classLoader
        ) {
            if (value == null || registryKey == null) {
                return value;
            }
            ClassLoader cl = classLoader != null ? classLoader : LegacyDeferredRegisterBridge.class.getClassLoader();
            Identifier regId = registryKey.identifier();
            String ns = regId.getNamespace();
            String path = regId.getPath();

            if ("factionapi".equals(ns)) {
                Object coerced = coerceFactionApiEntry(path, entryId, value, cl);
                if (coerced != value) {
                    return coerced;
                }
            }
            if ("vampirism".equals(ns)
                    && "oil".equals(path)
                    && value instanceof io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.WeaponOil legacyOil) {
                return coerceVampirismOil(entryId, legacyOil, cl);
            }
            if ("minecraft".equals(ns) && "entity_sub_predicate_type".equals(path)) {
                if (value instanceof com.mojang.serialization.MapCodec<?> mc) {
                    return mc.codec();
                }
                return value;
            }
            if (value instanceof com.mojang.serialization.MapCodec<?>) {
                return value;
            }
            if ("minecraft".equals(ns) && MAP_CODEC_REGISTRY_PATHS.contains(path)) {
                com.mojang.serialization.MapCodec<?> unwrapped =
                        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.unwrapMapCodec(value);
                if (unwrapped != null) {
                    return unwrapped;
                }
            }
            return value;
        }

        private static Object coerceFactionApiEntry(
                String path,
                Identifier entryId,
                Object value,
                ClassLoader cl
        ) {
            try {
                if ("actions".equals(path)
                        && value instanceof io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.IAction<?> legacyAction) {
                    String ifaceName = value instanceof io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.ILastingAction<?>
                            ? "de.teamlapen.faction.api.factions.actions.ILastingAction"
                            : "de.teamlapen.faction.api.factions.actions.IAction";
                    Class<?> apiIface = Class.forName(ifaceName, false, cl);
                    if (!apiIface.isInstance(value)) {
                        Object disallowedResult = readStaticFieldQuiet(
                                "de.teamlapen.faction.api.factions.actions.IActionResult",
                                "DISALLOWED_FACTION",
                                apiIface.getClassLoader()
                        );
                        TagKey<?> werewolfTag = werewolfFactionTag();
                        String descId = "action." + entryKeySuffix(entryId, "legacy");
                        net.minecraft.network.chat.MutableComponent nameComp =
                                net.minecraft.network.chat.Component.translatable(descId);
                        return newInterfaceProxy(apiIface, legacyAction, (proxy, name, args) -> switch (name) {
                            case "factions" -> werewolfTag;
                            case "canUse", "onActivated" -> disallowedResult;
                            case "getCooldown" -> 0;
                            case "getDuration" -> 200;
                            case "onUpdate" -> false;
                            case "getDescriptionId" -> descId;
                            case "getName" -> nameComp;
                            case "mutualExclusiveActionTag", "asSkill",
                                    "onActivatedClient", "onDeactivated", "onReActivatedServer" -> null;
                            default -> PROXY_UNHANDLED;
                        });
                    }
                } else if ("skills".equals(path)
                        && value instanceof io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.ISkill<?> legacySkill) {
                    Class<?> apiIface = Class.forName(
                            "de.teamlapen.faction.api.factions.skills.ISkill",
                            false,
                            cl
                    );
                    if (!apiIface.isInstance(value)) {
                        TagKey<?> werewolfTag = werewolfFactionTag();
                        Object treeReq = null;
                        try {
                            Class<?> reqCls = Class.forName(
                                    "de.teamlapen.faction.api.factions.skills.SkillTreeRequirement",
                                    false,
                                    apiIface.getClassLoader()
                            );
                            TagKey<?> treeTag = TagKey.create(
                                    ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("factionapi", "skill_tree")),
                                    Identifier.fromNamespaceAndPath("werewolves", "werewolf")
                            );
                            treeReq = reqCls.getConstructor(TagKey.class).newInstance(treeTag);
                        } catch (Throwable ignored) {
                        }
                        Object finalTreeReq = treeReq;
                        String descId = "skill." + entryKeySuffix(entryId, "legacy");
                        return newInterfaceProxy(apiIface, legacySkill, (proxy, name, args) -> switch (name) {
                            case "factions" -> werewolfTag;
                            case "getDescriptionId" -> descId;
                            case "getName" -> net.minecraft.network.chat.Component.translatable(descId);
                            case "getDescription" -> net.minecraft.network.chat.Component.translatable(descId + ".desc");
                            case "getSkillPointCost" -> 1;
                            case "getAction" -> null;
                            case "getActions" -> List.of();
                            case "allowedSkillTrees" -> finalTreeReq;
                            case "asSkill" -> proxy;
                            case "onEnable", "onDisable" -> null;
                            default -> PROXY_UNHANDLED;
                        });
                    }
                } else if ("refinement".equals(path)
                        && value instanceof io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.IRefinement legacyRef) {
                    Class<?> apiIface = Class.forName(
                            "de.teamlapen.faction.api.factions.refinements.IRefinement",
                            false,
                            cl
                    );
                    if (!apiIface.isInstance(value)) {
                        String descId = "refinement." + entryKeySuffix(entryId, "legacy");
                        return newInterfaceProxy(apiIface, legacyRef, (proxy, name, args) -> switch (name) {
                            case "attributeFactory", "getAttribute" -> null;
                            case "getDescriptionId" -> descId;
                            case "getDescription" -> net.minecraft.network.chat.Component.translatable(descId);
                            case "getModifierValue" -> 0.0d;
                            default -> PROXY_UNHANDLED;
                        });
                    }
                } else if ("refinement_set".equals(path)
                        && value instanceof io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.IRefinementSet legacySet) {
                    Class<?> apiIface = Class.forName(
                            "de.teamlapen.faction.api.factions.refinements.IRefinementSet",
                            false,
                            cl
                    );
                    if (!apiIface.isInstance(value)) {
                        Object rarityCommon = null;
                        try {
                            @SuppressWarnings({"unchecked", "rawtypes"})
                            Class<? extends Enum> rarityCls = (Class<? extends Enum>) Class.forName(
                                    "de.teamlapen.faction.api.factions.refinements.IRefinementSet$Rarity",
                                    false,
                                    apiIface.getClassLoader()
                            );
                            rarityCommon = Enum.valueOf(rarityCls, "COMMON");
                        } catch (Throwable ignored) {
                        }
                        Object finalRarity = rarityCommon;
                        TagKey<?> werewolfTag = werewolfFactionTag();
                        String descId = "refinement_set." + entryKeySuffix(entryId, "legacy");
                        return newInterfaceProxy(apiIface, legacySet, (proxy, name, args) -> switch (name) {
                            case "getColor" -> legacySet.getColor();
                            case "getDescriptionId" -> descId;
                            case "getName" -> net.minecraft.network.chat.Component.translatable(descId);
                            case "getRarity" -> finalRarity;
                            case "getRefinements" -> java.util.Set.of();
                            case "getSlotType" -> Optional.empty();
                            case "getFaction" -> werewolfTag;
                            default -> PROXY_UNHANDLED;
                        });
                    }
                } else if ("miniontasks".equals(path)
                        && value instanceof io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.IMinionTask<?, ?> legacyTask) {
                    Class<?> apiIface = Class.forName(
                            "de.teamlapen.faction.api.world.entities.minion.tasks.IMinionTask",
                            false,
                            cl
                    );
                    if (!apiIface.isInstance(value)) {
                        Object failedResult = readStaticFieldQuiet(
                                "de.teamlapen.faction.api.world.entities.minion.tasks.IMinionTask$ActivateResult",
                                "FAILED",
                                apiIface.getClassLoader()
                        );
                        com.mojang.serialization.Codec<?> unitCodec = null;
                        try {
                            Class<?> stateIface = Class.forName(
                                    "de.teamlapen.faction.api.world.entities.minion.tasks.IMinionTask$IMinionTaskState",
                                    false,
                                    apiIface.getClassLoader()
                            );
                            Object dummyState = newInterfaceProxy(stateIface, value, (p, n, a) -> PROXY_UNHANDLED);
                            unitCodec = com.mojang.serialization.MapCodec.unit(dummyState).codec();
                        } catch (Throwable ignored) {
                        }
                        com.mojang.serialization.Codec<?> finalCodec = unitCodec;
                        TagKey<?> werewolfTag = werewolfFactionTag();
                        String nameId = "minion_task." + entryKeySuffix(entryId, "legacy");
                        return newInterfaceProxy(apiIface, legacyTask, (proxy, name, args) -> switch (name) {
                            case "activateTask" -> failedResult;
                            case "getName" -> net.minecraft.network.chat.Component.translatable(nameId);
                            case "getNameId" -> nameId;
                            case "allowedFactions" -> werewolfTag;
                            case "isAvailable", "isFinished" -> false;
                            case "stateCodec" -> finalCodec;
                            case "getFinishedMessage" -> net.minecraft.network.chat.Component.empty();
                            case "deactivateTask", "tickActive", "tickBackground" -> null;
                            default -> PROXY_UNHANDLED;
                        });
                    }
                }
            } catch (Throwable ignored) {
            }
            return value;
        }

        private static Object coerceVampirismOil(
                Identifier entryId,
                io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.WeaponOil legacyOil,
                ClassLoader cl
        ) {
            try {
                Class<?> apiIface;
                try {
                    apiIface = Class.forName("de.teamlapen.vampirism.api.world.items.oil.IWeaponOil", false, cl);
                } catch (ClassNotFoundException ignored) {
                    apiIface = Class.forName("de.teamlapen.vampirism.api.world.items.oil.IOil", false, cl);
                }
                if (!apiIface.isInstance(legacyOil)) {
                    String descId = "oil." + entryKeySuffix(entryId, "legacy");
                    return newInterfaceProxy(apiIface, legacyOil, (proxy, name, args) -> switch (name) {
                        case "getColor" -> legacyOil.getColor();
                        case "getDuration", "getMaxDuration" -> legacyOil.getMaxDuration();
                        case "getDurationReduction" -> 1;
                        case "hasDuration" -> true;
                        case "reduceDuration" -> false;
                        case "canBeApplied" -> args != null
                                && args.length == 1
                                && args[0] instanceof ItemStack st
                                && legacyOil.canBeApplied(st);
                        case "getDescriptionTitle" -> net.minecraft.network.chat.Component.translatable(descId);
                        case "getEffectDescription" -> List.of();
                        case "onHit", "onDamage" -> args != null
                                && args.length >= 2
                                && args[1] instanceof Number n
                                ? n.floatValue()
                                : 0.0f;
                        case "getDescription" -> null;
                        default -> PROXY_UNHANDLED;
                    });
                }
            } catch (Throwable ignored) {
            }
            return legacyOil;
        }

        public Identifier getId() {
            return id;
        }

        public ResourceKey<R> getKey() {
            return key;
        }

        public Optional<T> asOptional() {
            try {
                return isBound() ? Optional.ofNullable(value()) : Optional.empty();
            } catch (Throwable ignored) {
                return Optional.empty();
            }
        }

        public boolean isPresent() {
            return isBound();
        }

        public void ifPresent(Consumer<? super T> consumer) {
            if (consumer != null && isBound()) {
                consumer.accept(value());
            }
        }

        public <U> Optional<U> map(Function<? super T, ? extends U> mapper) {
            Objects.requireNonNull(mapper, "mapper");
            return isBound() ? Optional.ofNullable(mapper.apply(value())) : Optional.empty();
        }

        public T orElse(T other) {
            return isBound() ? value() : other;
        }

        public T orElseGet(Supplier<? extends T> other) {
            return isBound() ? value() : (other != null ? other.get() : null);
        }

        @SuppressWarnings("unchecked")
        private Holder<R> resolveRegistryHolder() {
            Holder<R> rh = this.registryHolder;
            if (rh != null) {
                return rh;
            }
            Registry<R> reg = resolveBuiltinRegistry(registryKey);
            if (reg != null) {
                try {
                    Optional<? extends Holder<R>> found = key != null
                            ? (Optional<? extends Holder<R>>) (Optional<?>) reg.get((ResourceKey<R>) key)
                            : reg.get(id);
                    if (found != null && found.isPresent()) {
                        Holder<R> resolved = found.get();
                        this.registryHolder = resolved;
                        return resolved;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (registryKey != null && id != null) {
                DeferredHolder<?, ?> backing = KNOWN_VALUE_HOLDERS.get(knownHolderKey(registryKey, id));
                if (backing != null && backing != this) {
                    Holder<?> backingHolder = backing.resolveRegistryHolder();
                    if (backingHolder != null) {
                        Holder<R> resolved = (Holder<R>) backingHolder;
                        this.registryHolder = resolved;
                        return resolved;
                    }
                }
            }
            return null;
        }

        @SuppressWarnings("unchecked")
        public Holder<R> getDelegate() {
            Holder<R> rh = resolveRegistryHolder();
            if (rh != null) {
                return rh;
            }
            return (Holder<R>) this;
        }

        @SuppressWarnings("unchecked")
        public Optional<Holder<R>> getHolder() {
            Holder<R> rh = resolveRegistryHolder();
            if (rh != null) {
                return Optional.of(rh);
            }
            return isBound() ? Optional.of((Holder<R>) this) : Optional.empty();
        }

        @Override
        public boolean isBound() {
            if (boundValue != null) {
                return true;
            }
            Registry<R> reg = resolveBuiltinRegistry(registryKey);
            return reg != null && reg.containsKey(id);
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean areComponentsBound() {
            Holder<R> rh = resolveRegistryHolder();
            return rh != null && ((Holder<T>) rh).areComponentsBound();
        }

        @Override
        public boolean is(Identifier otherId) {
            return id.equals(otherId);
        }

        @Override
        public boolean is(ResourceKey<T> otherKey) {
            return key != null && key.equals(otherKey);
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean is(Predicate<ResourceKey<T>> predicate) {
            return key != null && predicate.test((ResourceKey<T>) key);
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean is(TagKey<T> tag) {
            Holder<R> rh = resolveRegistryHolder();
            return rh != null && ((Holder<T>) rh).is(tag);
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean is(Holder<T> holder) {
            if (holder == this) {
                return true;
            }
            if (holder == null) {
                return false;
            }
            if (key != null && holder.unwrapKey().map(k -> k.equals(key)).orElse(false)) {
                return true;
            }
            return boundValue != null && holder.isBound() && Objects.equals(boundValue, holder.value());
        }

        @Override
        @SuppressWarnings("unchecked")
        public Stream<TagKey<T>> tags() {
            Holder<R> rh = resolveRegistryHolder();
            return rh != null ? ((Holder<T>) rh).tags() : Stream.empty();
        }

        @Override
        @SuppressWarnings("unchecked")
        public DataComponentMap components() {
            Holder<R> rh = resolveRegistryHolder();
            return rh != null ? ((Holder<T>) rh).components() : DataComponentMap.EMPTY;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Either<ResourceKey<T>, T> unwrap() {
            return key != null ? Either.left((ResourceKey<T>) key) : Either.right(value());
        }

        @Override
        @SuppressWarnings("unchecked")
        public Optional<ResourceKey<T>> unwrapKey() {
            return Optional.ofNullable((ResourceKey<T>) key);
        }

        @Override
        public Kind kind() {
            return Kind.REFERENCE;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean canSerializeIn(HolderOwner<T> owner) {
            Holder<R> rh = resolveRegistryHolder();
            return rh == null || ((Holder<T>) rh).canSerializeIn(owner);
        }

        @Override
        public String toString() {
            return "DeferredHolder{" + id + "}";
        }
    }

    /** Stand-in for {@code net.neoforged.neoforge.registries.DeferredBlock}. */
    public static class DeferredBlock<T extends Block> extends DeferredHolder<Block, T> implements ItemLike {
        protected DeferredBlock(ResourceKey<Block> key, Supplier<? extends T> factory) {
            super(Registries.BLOCK, key.identifier(), key, factory);
        }

        @Override
        public Item asItem() {
            T b = value();
            return b != null ? b.asItem() : null;
        }

        public ItemStack toStack() {
            return new ItemStack(asItem());
        }

        public ItemStack toStack(int count) {
            return new ItemStack(asItem(), count);
        }
    }

    /** Stand-in for {@code net.neoforged.neoforge.registries.DeferredItem}. */
    public static class DeferredItem<T extends Item> extends DeferredHolder<Item, T> implements ItemLike {
        protected DeferredItem(ResourceKey<Item> key, Supplier<? extends T> factory) {
            super(Registries.ITEM, key.identifier(), key, factory);
        }

        @Override
        public Item asItem() {
            return value();
        }

        public ItemStack toStack() {
            return new ItemStack(asItem());
        }

        public ItemStack toStack(int count) {
            return new ItemStack(asItem(), count);
        }
    }

    /** Stand-in for {@code net.neoforged.neoforge.registries.DeferredRegister} & Forge equivalent. */
    public static class DeferredRegister<T> {
        protected final ResourceKey<? extends Registry<T>> registryKey;
        protected Registry<T> directRegistry;
        protected final String namespace;
        protected final Map<Identifier, DeferredHolder<T, ? extends T>> entries = new LinkedHashMap<>();
        protected final List<DeferredHolder<T, ? extends T>> orderedEntries = new ArrayList<>();
        private boolean registered = false;

        public DeferredRegister(ResourceKey<? extends Registry<T>> registryKey, String namespace) {
            this(registryKey, null, namespace);
        }

        protected DeferredRegister(
                ResourceKey<? extends Registry<T>> registryKey,
                Registry<T> directRegistry,
                String namespace
        ) {
            this.registryKey = registryKey != null ? registryKey : (directRegistry != null ? directRegistry.key() : null);
            this.directRegistry = directRegistry;
            this.namespace = Objects.requireNonNull(namespace, "namespace");
        }

        public static <T> DeferredRegister<T> create(Registry<T> registry, String namespace) {
            if (registry == null) {
                return new DeferredRegister<>(null, null, namespace);
            }
            return new DeferredRegister<>(registry.key(), registry, namespace);
        }

        public static <T> DeferredRegister<T> create(ResourceKey<? extends Registry<T>> registryKey, String namespace) {
            Objects.requireNonNull(registryKey, "registryKey");
            return new DeferredRegister<>(registryKey, null, namespace);
        }

        public static <T> DeferredRegister<T> create(
                LegacyCapabilitiesAndRegistryBridge.IForgeRegistry<T> forgeRegistry,
                String namespace
        ) {
            Objects.requireNonNull(forgeRegistry, "forgeRegistry");
            return new DeferredRegister<>(forgeRegistry.getRegistryKey(), forgeRegistry.asVanillaRegistry(), namespace);
        }

        public static Blocks createBlocks(String namespace) {
            return new Blocks(namespace);
        }

        public static Items createItems(String namespace) {
            return new Items(namespace);
        }

        public static DataComponents createDataComponents(
                ResourceKey<Registry<DataComponentType<?>>> registryKey,
                String namespace
        ) {
            return new DataComponents(registryKey, namespace);
        }

        public static Entities createEntities(String namespace) {
            return new Entities(namespace);
        }

        public <I extends T> DeferredHolder<T, I> register(String name, Supplier<? extends I> sup) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(sup, "sup");
            return register(name, id -> sup.get());
        }

        public <I extends T> DeferredHolder<T, I> register(String name, Function<Identifier, ? extends I> func) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(func, "func");
            Identifier id = Identifier.fromNamespaceAndPath(namespace, name);
            DeferredHolder<T, I> holder = createHolder(registryKey, id);
            holder.bindFactory(() -> func.apply(id));
            recordHolder(id, holder);
            return holder;
        }

        @SuppressWarnings("unchecked")
        protected <I extends T> DeferredHolder<T, I> createHolder(
                ResourceKey<? extends Registry<T>> registryKey,
                Identifier key
        ) {
            return registryKey != null
                    ? DeferredHolder.create(registryKey, key)
                    : new DeferredHolder<>(null, key, null, null);
        }

        @SuppressWarnings("unchecked")
        protected <I extends T> DeferredHolder<T, I> createHolder(Identifier id, Supplier<? extends I> sup) {
            DeferredHolder<T, I> holder = createHolder(registryKey, id);
            holder.bindFactory(sup);
            return holder;
        }

        protected final synchronized void recordHolder(Identifier id, DeferredHolder<T, ? extends T> holder) {
            if (entries.containsKey(id)) {
                throw new IllegalArgumentException("Duplicate registration " + id);
            }
            entries.put(id, holder);
            orderedEntries.add(holder);
        }

        private static final Map<LegacyEventBusBridge, List<DeferredRegister<?>>> PENDING_BY_BUS =
                new java.util.concurrent.ConcurrentHashMap<>();
        private static final java.util.Set<LegacyEventBusBridge> FLUSHED_BUSES =
                java.util.concurrent.ConcurrentHashMap.newKeySet();

        public synchronized void register(LegacyEventBusBridge bus) {
            if (registered) {
                return;
            }
            registered = true;
            if (bus == null || FLUSHED_BUSES.contains(bus)) {
                realizeEntries(false);
                ensureBuiltinDataComponentsBound();
                return;
            }
            PENDING_BY_BUS.computeIfAbsent(bus, _ -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(this);
        }

        private synchronized boolean realizeEntries(boolean deferMissingRefs) {
            Registry<T> target = directRegistry != null ? directRegistry : resolveBuiltinRegistry(registryKey);
            boolean allDone = true;
            for (int i = 0; i < orderedEntries.size(); i++) {
                DeferredHolder<T, ? extends T> holder = orderedEntries.get(i);
                if (holder.boundValue != null) {
                    continue;
                }
                try {
                    holder.realizeAndBind(target);
                } catch (RuntimeException ex) {
                    if (!deferMissingRefs || !isDeferrableMissingRef(ex)) {
                        throw ex;
                    }
                    allDone = false;
                }
            }
            return allDone;
        }

        private static boolean isDeferrableMissingRef(Throwable t) {
            for (Throwable cur = t; cur != null; cur = cur.getCause()) {
                String msg = cur.getMessage();
                if (msg != null && (msg.contains("Registry Object not present")
                        || msg.contains("Trying to access unbound value")
                        || msg.contains("Missing key in ResourceKey"))) {
                    return true;
                }
            }
            return false;
        }

        public static void ensureBuiltinDataComponentsBound() {
            try {
                net.minecraft.SharedConstants.tryDetectVersion();
                net.minecraft.server.Bootstrap.bootStrap();
            } catch (Throwable ignored) {
            }
            try {
                var lookup = net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
                for (var pending : BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(lookup)) {
                    bindPendingIfUnbound(pending);
                }
            } catch (Throwable ignored) {
            }
            try {
                BuiltInRegistries.ITEM.listElements().forEach(ref -> {
                    try {
                        Identifier itemId = ref.unwrapKey().map(ResourceKey::identifier).orElse(null);
                        DeferredHolder.ensureItemComponentsBound(itemId, ref.value(), ref);
                    } catch (Throwable ignored) {
                    }
                });
            } catch (Throwable ignored) {
            }
            try {
                BuiltInRegistries.ENTITY_TYPE.listElements().forEach(ref -> {
                    try {
                        Identifier entityId = ref.unwrapKey().map(ResourceKey::identifier).orElse(null);
                        DeferredHolder.fixEntityTypeDescriptionAndLoot(ref.value(), entityId);
                    } catch (Throwable ignored) {
                    }
                });
            } catch (Throwable ignored) {
            }
        }

        private static <T> void bindPendingIfUnbound(
                net.minecraft.core.component.DataComponentInitializers.PendingComponents<T> pending
        ) {
            if (pending == null) {
                return;
            }
            pending.forEach((ref, map) -> {
                try {
                    if (map != null && (!map.isEmpty() || !ref.areComponentsBound())) {
                        ref.bindComponents(map);
                    }
                } catch (Throwable ignored) {
                }
            });
        }

        public static void flushPending(LegacyEventBusBridge bus) {
            ensureBuiltinDataComponentsBound();
            if (bus == null) {
                return;
            }
            FLUSHED_BUSES.add(bus);
            List<DeferredRegister<?>> list = PENDING_BY_BUS.remove(bus);
            if (list == null || list.isEmpty()) {
                return;
            }
            try {
                List<DeferredRegister<?>> ordered = new ArrayList<>(list);
                ordered.sort((a, b) -> Integer.compare(registryPriority(a.registryKey), registryPriority(b.registryKey)));
                int maxPasses = Math.max(3, ordered.size() + 2);
                for (int pass = 0; pass < maxPasses; pass++) {
                    boolean lastPass = (pass == maxPasses - 1);
                    boolean anyRemaining = false;
                    for (DeferredRegister<?> reg : ordered) {
                        if (!reg.realizeEntries(!lastPass)) {
                            anyRemaining = true;
                        }
                    }
                    if (!anyRemaining) {
                        return;
                    }
                }
            } finally {
                ensureBuiltinDataComponentsBound();
            }
        }

        private static int registryPriority(ResourceKey<?> key) {
            if (Registries.DATA_COMPONENT_TYPE.equals(key)) return 0;
            if (LegacyCapabilitiesAndRegistryBridge.NeoForgeRegistries.Keys.ENTITY_DATA_SERIALIZERS.equals(key)) return 1;
            if (Registries.BLOCK.equals(key)) return 2;
            if (Registries.ITEM.equals(key)) return 3;
            if (Registries.FLUID.equals(key)) return 4;
            if (Registries.ENTITY_TYPE.equals(key)) return 5;
            if (Registries.BLOCK_ENTITY_TYPE.equals(key)) return 6;
            if (key != null && "minecraft".equals(key.identifier().getNamespace())) return 7;
            return 10;
        }

        public Collection<DeferredHolder<T, ? extends T>> getEntries() {
            return Collections.unmodifiableList(orderedEntries);
        }

        public String getNamespace() {
            return namespace;
        }

        public void addAlias(Identifier from, Identifier to) {
            // Fabric registries do not expose Forge alias remaps at runtime; safe no-op.
        }

        /** Forge 1.19–1.20.1 {@code DeferredRegister.makeRegistry(Supplier<RegistryBuilder<T>>)}. */
        @SuppressWarnings({"unchecked", "rawtypes"})
        public Supplier<LegacyCapabilitiesAndRegistryBridge.IForgeRegistry<T>> makeRegistry(
                Supplier<LegacyModBusEventsBridge.RegistryBuilder<T>> builderSup
        ) {
            Registry<T> reg = this.directRegistry;
            if (reg == null) {
                LegacyModBusEventsBridge.RegistryBuilder<T> builder = builderSup != null ? builderSup.get() : null;
                if (builder != null) {
                    reg = builder.create(this.registryKey);
                }
                if (reg == null && this.registryKey != null) {
                    reg = new LegacyModBusEventsBridge.RegistryBuilder<T>(this.registryKey).create();
                }
                this.directRegistry = reg;
            }
            final LegacyCapabilitiesAndRegistryBridge.IForgeRegistry<T> wrapped =
                    LegacyCapabilitiesAndRegistryBridge.IForgeRegistry.wrap(reg, (ResourceKey) this.registryKey);
            return () -> wrapped;
        }

        /** NeoForge 1.20.4–1.21+ {@code DeferredRegister.makeRegistry(Consumer<RegistryBuilder<T>>)}. */
        public Registry<T> makeRegistry(Consumer<LegacyModBusEventsBridge.RegistryBuilder<T>> consumer) {
            if (this.directRegistry != null) {
                return this.directRegistry;
            }
            LegacyModBusEventsBridge.RegistryBuilder<T> builder = new LegacyModBusEventsBridge.RegistryBuilder<>(this.registryKey);
            if (consumer != null) {
                consumer.accept(builder);
            }
            this.directRegistry = builder.create(this.registryKey);
            return this.directRegistry;
        }

        /** {@code DeferredRegister$Blocks} bridge. */
        public static class Blocks extends DeferredRegister<Block> {
            protected Blocks(String namespace) {
                super(Registries.BLOCK, null, namespace);
            }

            @Override
            @SuppressWarnings("unchecked")
            public <B extends Block> DeferredBlock<B> register(String name, Supplier<? extends B> sup) {
                return (DeferredBlock<B>) super.register(name, sup);
            }

            @Override
            @SuppressWarnings("unchecked")
            protected <B extends Block> DeferredHolder<Block, B> createHolder(
                    ResourceKey<? extends Registry<Block>> registryKey,
                    Identifier id
            ) {
                ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id);
                return new DeferredBlock<>(key, null);
            }

            @Override
            @SuppressWarnings("unchecked")
            protected <B extends Block> DeferredHolder<Block, B> createHolder(Identifier id, Supplier<? extends B> sup) {
                ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id);
                return new DeferredBlock<>(key, sup);
            }

            public <B extends Block> DeferredBlock<B> registerBlock(
                    String name,
                    Function<BlockBehaviour.Properties, ? extends B> func
            ) {
                return registerBlock(name, func, BlockBehaviour.Properties::of);
            }

            public <B extends Block> DeferredBlock<B> registerBlock(
                    String name,
                    Function<BlockBehaviour.Properties, ? extends B> func,
                    Supplier<BlockBehaviour.Properties> propertiesSupplier
            ) {
                Identifier id = Identifier.fromNamespaceAndPath(namespace, name);
                ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id);
                return register(name, () -> {
                    BlockBehaviour.Properties props = propertiesSupplier != null
                            ? propertiesSupplier.get()
                            : BlockBehaviour.Properties.of();
                    if (props == null) {
                        props = BlockBehaviour.Properties.of();
                    }
                    return func.apply(props.setId(key));
                });
            }

            public <B extends Block> DeferredBlock<B> registerBlock(
                    String name,
                    Function<BlockBehaviour.Properties, ? extends B> func,
                    UnaryOperator<BlockBehaviour.Properties> propertiesModifier
            ) {
                return registerBlock(name, func, () -> {
                    BlockBehaviour.Properties base = BlockBehaviour.Properties.of();
                    return propertiesModifier != null ? propertiesModifier.apply(base) : base;
                });
            }

            public DeferredBlock<Block> registerSimpleBlock(String name, BlockBehaviour.Properties props) {
                return registerBlock(name, Block::new, () -> props);
            }

            public DeferredBlock<Block> registerSimpleBlock(
                    String name,
                    UnaryOperator<BlockBehaviour.Properties> propertiesModifier
            ) {
                return registerBlock(name, Block::new, propertiesModifier);
            }
        }

        /** {@code DeferredRegister$Items} bridge. */
        public static class Items extends DeferredRegister<Item> {
            protected Items(String namespace) {
                super(Registries.ITEM, null, namespace);
            }

            @Override
            @SuppressWarnings("unchecked")
            public <I extends Item> DeferredItem<I> register(String name, Supplier<? extends I> sup) {
                return (DeferredItem<I>) super.register(name, sup);
            }

            @Override
            @SuppressWarnings("unchecked")
            protected <I extends Item> DeferredHolder<Item, I> createHolder(
                    ResourceKey<? extends Registry<Item>> registryKey,
                    Identifier id
            ) {
                ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
                return new DeferredItem<>(key, null);
            }

            @Override
            @SuppressWarnings("unchecked")
            protected <I extends Item> DeferredHolder<Item, I> createHolder(Identifier id, Supplier<? extends I> sup) {
                ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
                return new DeferredItem<>(key, sup);
            }

            public <I extends Item> DeferredItem<I> registerItem(
                    String name,
                    Function<Item.Properties, ? extends I> func
            ) {
                return registerItem(name, func, Item.Properties::new);
            }

            public <I extends Item> DeferredItem<I> registerItem(
                    String name,
                    Function<Item.Properties, ? extends I> func,
                    Supplier<Item.Properties> propertiesSupplier
            ) {
                Identifier id = Identifier.fromNamespaceAndPath(namespace, name);
                ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
                return register(name, () -> {
                    Item.Properties props = propertiesSupplier != null
                            ? propertiesSupplier.get()
                            : new Item.Properties();
                    if (props == null) {
                        props = new Item.Properties();
                    }
                    return func.apply(props.setId(key));
                });
            }

            public <I extends Item> DeferredItem<I> registerItem(
                    String name,
                    Function<Item.Properties, ? extends I> func,
                    UnaryOperator<Item.Properties> propertiesModifier
            ) {
                return registerItem(name, func, () -> {
                    Item.Properties base = new Item.Properties();
                    return propertiesModifier != null ? propertiesModifier.apply(base) : base;
                });
            }

            public DeferredItem<BlockItem> registerSimpleBlockItem(Holder<Block> block) {
                return registerSimpleBlockItem(block, UnaryOperator.identity());
            }

            public DeferredItem<BlockItem> registerSimpleBlockItem(
                    Holder<Block> block,
                    UnaryOperator<Item.Properties> propertiesModifier
            ) {
                String path = block.unwrapKey()
                        .map(k -> k.identifier().getPath())
                        .orElseGet(block::getRegisteredName);
                int colon = path.indexOf(':');
                String cleanName = colon >= 0 ? path.substring(colon + 1) : path;
                return registerSimpleBlockItem(cleanName, block, propertiesModifier);
            }

            public DeferredItem<BlockItem> registerSimpleBlockItem(String name, Holder<Block> block) {
                return registerSimpleBlockItem(name, block, UnaryOperator.identity());
            }

            public DeferredItem<BlockItem> registerSimpleBlockItem(
                    String name,
                    Holder<Block> block,
                    UnaryOperator<Item.Properties> propertiesModifier
            ) {
                return registerItem(
                        name,
                        props -> new BlockItem(block.value(), props.useBlockDescriptionPrefix()),
                        propertiesModifier
                );
            }

            public DeferredItem<Item> registerSimpleItem(String name) {
                return registerItem(name, Item::new);
            }

            public DeferredItem<Item> registerSimpleItem(
                    String name,
                    UnaryOperator<Item.Properties> propertiesModifier
            ) {
                return registerItem(name, Item::new, propertiesModifier);
            }
        }

        /** {@code DeferredRegister$DataComponents} bridge. */
        public static class DataComponents extends DeferredRegister<DataComponentType<?>> {
            protected DataComponents(ResourceKey<Registry<DataComponentType<?>>> registryKey, String namespace) {
                super(registryKey != null ? registryKey : Registries.DATA_COMPONENT_TYPE, null, namespace);
            }

            public <D> DeferredHolder<DataComponentType<?>, DataComponentType<D>> registerComponentType(
                    String name,
                    UnaryOperator<DataComponentType.Builder<D>> builder
            ) {
                return register(name, () -> {
                    DataComponentType.Builder<D> b = DataComponentType.builder();
                    if (builder != null) {
                        b = builder.apply(b);
                    }
                    return b.build();
                });
            }
        }

        /** {@code DeferredRegister$Entities} bridge. */
        public static class Entities extends DeferredRegister<EntityType<?>> {
            protected Entities(String namespace) {
                super(Registries.ENTITY_TYPE, null, namespace);
            }

            public <E extends Entity> DeferredHolder<EntityType<?>, EntityType<E>> registerEntityType(
                    String name,
                    EntityType.EntityFactory<E> factory,
                    MobCategory category,
                    UnaryOperator<EntityType.Builder<E>> builder
            ) {
                Identifier id = Identifier.fromNamespaceAndPath(namespace, name);
                ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, id);
                return register(name, () -> {
                    EntityType.Builder<E> b = EntityType.Builder.of(factory, category);
                    if (builder != null) {
                        b = builder.apply(b);
                    }
                    return b.build(key);
                });
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <R> Registry<R> resolveBuiltinRegistry(ResourceKey<? extends Registry<R>> registryKey) {
        if (registryKey == null) {
            return null;
        }
        try {
            Registry<?> root = BuiltInRegistries.REGISTRY;
            if (root != null) {
                Object found = root.getValue(registryKey.identifier());
                if (found instanceof Registry<?> reg) {
                    return (Registry<R>) reg;
                }
            }
        } catch (Throwable ignored) {
            // Outside MC bootstrap (e.g., standalone unit tests).
        }
        Registry<?> custom = LegacyModBusEventsBridge.RegistryBuilder.customRegistry(registryKey);
        if (custom != null) {
            return (Registry<R>) custom;
        }
        return null;
    }
}
