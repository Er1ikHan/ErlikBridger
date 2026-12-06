package io.github.mcbridge.shim.forge;

import net.fabricmc.fabric.api.event.registry.FabricRegistryBuilder;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.DefaultedMappedRegistry;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SpawnPlacementType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Forge/NeoForge base event hierarchy ({@code Event}, {@code ICancellableEvent},
 * {@code EventPriority}) and Mod-Bus registration events ({@code BuildCreativeModeTabContentsEvent},
 * {@code EntityAttributeCreationEvent}, {@code RegisterPayloadHandlersEvent}, etc.).
 */
public final class LegacyModBusEventsBridge {

    private LegacyModBusEventsBridge() {}

    /** Base class for bridged Forge/NeoForge events. */
    public static abstract class Event {
        private boolean canceled;

        public boolean isCanceled() {
            return canceled;
        }

        public void setCanceled(boolean canceled) {
            this.canceled = canceled;
        }

        public boolean isCancelable() {
            return this instanceof ICancellableEvent;
        }

        public Result getResult() {
            return Result.DEFAULT;
        }

        public void setResult(Result value) {}

        public enum Result {
            DENY, DEFAULT, ALLOW
        }
    }

    /** Interface stand-in for {@code net.neoforged.bus.api.ICancellableEvent}. */
    public interface ICancellableEvent {
        default void setCanceled(boolean canceled) {
            if (this instanceof Event evt) {
                evt.setCanceled(canceled);
            }
        }

        default boolean isCanceled() {
            return this instanceof Event evt && evt.isCanceled();
        }
    }

    /** Enum stand-in for {@code net.neoforged.bus.api.EventPriority} / Forge {@code EventPriority}. */
    public enum EventPriority {
        HIGHEST, HIGH, NORMAL, LOW, LOWEST
    }

    public static class FMLConstructModEvent extends LegacyLifecycleEventsBridge.ParallelDispatchEvent {
        private final LegacyModContainerBridge container;

        public FMLConstructModEvent() {
            this.container = null;
        }

        public FMLConstructModEvent(LegacyModContainerBridge container) {
            this.container = container;
        }

        public LegacyModContainerBridge getContainer() {
            return container != null ? container : LegacyFmlModLoadingContext.get().getActiveContainer();
        }
    }

    public static class ModMismatchEvent extends Event {
        public Optional<MismatchedVersionInfo> getVersionDifference(String modId) {
            return Optional.empty();
        }

        public static final class MismatchedVersionInfo {
            public Object actualVersion() { return null; }
            public Object requiredVersion() { return null; }
        }
    }

    public static final class BuildCreativeModeTabContentsEvent extends Event {
        private final ResourceKey<CreativeModeTab> tabKey;
        private final CreativeModeTab tab;

        public BuildCreativeModeTabContentsEvent(ResourceKey<CreativeModeTab> tabKey, CreativeModeTab tab) {
            this.tabKey = tabKey;
            this.tab = tab;
        }

        public ResourceKey<CreativeModeTab> getTabKey() {
            return tabKey;
        }

        public CreativeModeTab getTab() {
            return tab;
        }

        public CreativeModeTab.ItemDisplayParameters getParameters() {
            return null;
        }

        public void accept(ItemStack stack) {}
        public void accept(ItemLike item) {}
        public void accept(Supplier<? extends ItemLike> item) {}
        public void insertBefore(ItemStack target, ItemStack toInsert, Object visibility) {}
        public void insertAfter(ItemStack target, ItemStack toInsert, Object visibility) {}
        public void insertBefore(ItemStack target, ItemStack toInsert, CreativeModeTab.TabVisibility visibility) {}
        public void insertAfter(ItemStack target, ItemStack toInsert, CreativeModeTab.TabVisibility visibility) {}
    }

    public static final class EntityAttributeCreationEvent extends Event {
        @SuppressWarnings("unchecked")
        public void put(EntityType<? extends LivingEntity> entity, AttributeSupplier supplier) {
            if (entity != null && supplier != null) {
                try {
                    FabricDefaultAttributeRegistry.register(entity, supplier);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static final class EntityAttributeModificationEvent extends Event {
        public boolean has(EntityType<? extends LivingEntity> entityType, Holder<Attribute> attribute) {
            return entityType != null && attribute != null && DefaultAttributes.getSupplier(entityType).hasAttribute(attribute);
        }

        public void add(EntityType<? extends LivingEntity> entityType, Holder<Attribute> attribute) {}

        public void add(EntityType<? extends LivingEntity> entityType, Holder<Attribute> attribute, double value) {}
    }

    public static final class BlockEntityTypeAddBlocksEvent extends Event {
        public void modify(BlockEntityType<?> blockEntityType, Block... blocksToAdd) {}
    }

    public static final class DefaultDataComponentsBoundEvent extends Event {}

    public static final class ModifyDefaultComponentsEvent extends Event {
        public void modify(net.minecraft.world.level.ItemLike item, java.util.function.Consumer<net.minecraft.core.component.DataComponentPatch.Builder> consumer) {}
        public void modify(java.util.function.Predicate<?> filter, java.util.function.BiConsumer<net.minecraft.world.item.Item, net.minecraft.core.component.DataComponentPatch.Builder> consumer) {}
        public void modifyMatching(java.util.function.Predicate<net.minecraft.world.item.Item> predicate, java.util.function.Consumer<net.minecraft.core.component.DataComponentPatch.Builder> consumer) {}
    }

    public static final class ItemAttributeModifierEvent extends Event {
        private final ItemStack stack;
        private ItemAttributeModifiers modifiers;

        public ItemAttributeModifierEvent(ItemStack stack, ItemAttributeModifiers modifiers) {
            this.stack = stack;
            this.modifiers = modifiers != null ? modifiers : ItemAttributeModifiers.EMPTY;
        }

        public ItemStack getItemStack() {
            return stack;
        }

        public ItemAttributeModifiers getModifiers() {
            return modifiers;
        }

        public boolean addModifier(Holder<Attribute> attribute, AttributeModifier modifier, EquipmentSlotGroup group) {
            modifiers = modifiers.withModifierAdded(attribute, modifier, group);
            return true;
        }

        public boolean replaceModifier(Holder<Attribute> attribute, AttributeModifier modifier, EquipmentSlotGroup group) {
            modifiers = modifiers.withModifierAdded(attribute, modifier, group);
            return true;
        }

        public static void replaceModifierVoid(
                ItemAttributeModifierEvent ev,
                Holder<Attribute> attribute,
                AttributeModifier modifier,
                EquipmentSlotGroup group
        ) {
            if (ev != null) {
                ev.replaceModifier(attribute, modifier, group);
            }
        }

        public ItemAttributeModifiers build() {
            return modifiers;
        }

        public void clearModifiers() {
            modifiers = ItemAttributeModifiers.EMPTY;
        }
    }

    public static final class RegisterSpawnPlacementsEvent extends Event {
        public enum Operation {
            AND, OR, REPLACE
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public <T extends Entity> void register(
                EntityType<T> entityType,
                SpawnPlacementType placementType,
                Heightmap.Types heightmap,
                SpawnPlacements.SpawnPredicate<T> predicate,
                Operation operation
        ) {
            if (entityType != null && placementType != null && heightmap != null && predicate != null) {
                try {
                    SpawnPlacements.register((EntityType) entityType, placementType, heightmap, (SpawnPlacements.SpawnPredicate) predicate);
                } catch (Throwable ignored) {
                }
            }
        }

        public <T extends Entity> void register(
                EntityType<T> entityType,
                SpawnPlacements.SpawnPredicate<T> predicate,
                Operation operation
        ) {}
    }

    public static final class RegisterBrewingRecipesEvent extends Event {
        public io.github.mcbridge.shim.mc.LegacyVanillaTypesBridge.PotionBrewing.Builder getBuilder() {
            return new io.github.mcbridge.shim.mc.LegacyVanillaTypesBridge.PotionBrewing.Builder();
        }
    }

    public static final class RegisterPayloadHandlersEvent extends Event {
        public PayloadRegistrar registrar(String versionOrNamespace) {
            return new PayloadRegistrar(versionOrNamespace);
        }
    }

    /** Stand-in for {@code net.neoforged.neoforge.network.handling.IPayloadHandler}. */
    @FunctionalInterface
    public interface IPayloadHandler<T extends CustomPacketPayload> {
        void handle(T payload, LegacyNetworkAndHooksBridge.IPayloadContext context);
    }

    /** Stand-in for {@code net.neoforged.neoforge.network.registration.PayloadRegistrar}. */
    public static final class PayloadRegistrar {
        private static final Set<Identifier> REGISTERED_S2C = ConcurrentHashMap.newKeySet();
        private static final Set<Identifier> REGISTERED_C2S = ConcurrentHashMap.newKeySet();
        private static final Set<String> WARNED_PAYLOADS = ConcurrentHashMap.newKeySet();
        private final String namespace;

        public PayloadRegistrar(String namespace) {
            this.namespace = namespace != null ? namespace : "mc_bridge";
        }

        public PayloadRegistrar versioned(String version) { return this; }
        public PayloadRegistrar optional() { return this; }
        public PayloadRegistrar executesOn(Object thread) { return this; }
        public PayloadRegistrar executesOn(LegacyCapabilitiesAndRegistryBridge.HandlerThread thread) { return this; }

        public <T extends CustomPacketPayload> PayloadRegistrar playToClient(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                IPayloadHandler<T> handler
        ) {
            registerS2C(type, codec, handler);
            return this;
        }

        public <T extends CustomPacketPayload> PayloadRegistrar playToServer(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                IPayloadHandler<T> handler
        ) {
            registerC2S(type, codec, handler);
            return this;
        }

        public <T extends CustomPacketPayload> PayloadRegistrar playBidirectional(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                IPayloadHandler<T> handler
        ) {
            registerS2C(type, codec, handler);
            registerC2S(type, codec, handler);
            return this;
        }

        public <T extends CustomPacketPayload> PayloadRegistrar playBidirectional(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                IPayloadHandler<T> serverHandler,
                IPayloadHandler<T> clientHandler
        ) {
            registerS2C(type, codec, clientHandler);
            registerC2S(type, codec, serverHandler);
            return this;
        }

        public <T extends CustomPacketPayload> PayloadRegistrar commonToClient(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                IPayloadHandler<T> handler
        ) {
            registerS2C(type, codec, handler);
            return this;
        }

        public <T extends CustomPacketPayload> PayloadRegistrar commonToServer(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                IPayloadHandler<T> handler
        ) {
            registerC2S(type, codec, handler);
            return this;
        }

        public <T extends CustomPacketPayload> PayloadRegistrar commonBidirectional(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                IPayloadHandler<T> handler
        ) {
            registerS2C(type, codec, handler);
            registerC2S(type, codec, handler);
            return this;
        }

        public <T extends CustomPacketPayload> PayloadRegistrar commonBidirectional(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                IPayloadHandler<T> serverHandler,
                IPayloadHandler<T> clientHandler
        ) {
            registerS2C(type, codec, clientHandler);
            registerC2S(type, codec, serverHandler);
            return this;
        }

        private <T extends CustomPacketPayload> void registerS2C(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                IPayloadHandler<T> handler
        ) {
            if (type == null || codec == null) {
                return;
            }
            if (REGISTERED_S2C.add(type.id())) {
                try {
                    net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.clientboundPlay()
                            .register(type, codec);
                } catch (Throwable t) {
                    warnOncePacket("s2c-type:" + type.id(),
                            "Failed to register clientbound payload codec for " + type.id() + " (" + namespace + ")", t);
                }
            }
            if (!isClientEnvironment()) {
                return;
            }
            try {
                ClientPayloadNetworkingOnly.registerClientReceiver(type, handler, namespace);
            } catch (Throwable t) {
                warnOncePacket("s2c-recv:" + type.id(),
                        "Failed to register clientbound payload receiver for " + type.id() + " (" + namespace + ")", t);
            }
        }

        private <T extends CustomPacketPayload> void registerC2S(
                CustomPacketPayload.Type<T> type,
                StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                IPayloadHandler<T> handler
        ) {
            if (type == null || codec == null) {
                return;
            }
            if (REGISTERED_C2S.add(type.id())) {
                try {
                    net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.serverboundPlay()
                            .register(type, codec);
                } catch (Throwable t) {
                    warnOncePacket("c2s-type:" + type.id(),
                            "Failed to register serverbound payload codec for " + type.id() + " (" + namespace + ")", t);
                }
            }
            try {
                net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(
                        type,
                        (payload, ctx) -> {
                            if (handler == null) {
                                return;
                            }
                            handler.handle(payload, new ServerPayloadContext(ctx));
                        }
                );
            } catch (Throwable t) {
                warnOncePacket("c2s-recv:" + type.id(),
                        "Failed to register serverbound payload receiver for " + type.id() + " (" + namespace + ")", t);
            }
        }

        private static boolean isClientEnvironment() {
            try {
                return net.fabricmc.loader.api.FabricLoader.getInstance().getEnvironmentType()
                        == net.fabricmc.api.EnvType.CLIENT;
            } catch (Throwable ignored) {
                return false;
            }
        }

        private static void warnOncePacket(String key, String message, Throwable t) {
            if (WARNED_PAYLOADS.add(key)) {
                System.err.println("[MCBridge] " + message + (t != null ? ": " + t : ""));
            }
        }

        private static final class ServerPayloadContext implements LegacyNetworkAndHooksBridge.IPayloadContext {
            private final net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.Context ctx;

            ServerPayloadContext(net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.Context ctx) {
                this.ctx = ctx;
            }

            @Override
            public CompletableFuture<Void> enqueueWork(Runnable task) {
                CompletableFuture<Void> future = new CompletableFuture<>();
                if (task == null) {
                    future.complete(null);
                    return future;
                }
                ctx.server().execute(() -> {
                    try {
                        task.run();
                        future.complete(null);
                    } catch (Throwable t) {
                        future.completeExceptionally(t);
                    }
                });
                return future;
            }

            @Override
            public <R> CompletableFuture<R> enqueueWork(Supplier<R> task) {
                CompletableFuture<R> future = new CompletableFuture<>();
                if (task == null) {
                    future.complete(null);
                    return future;
                }
                ctx.server().execute(() -> {
                    try {
                        future.complete(task.get());
                    } catch (Throwable t) {
                        future.completeExceptionally(t);
                    }
                });
                return future;
            }

            @Override
            public net.minecraft.network.protocol.PacketFlow flow() {
                return net.minecraft.network.protocol.PacketFlow.SERVERBOUND;
            }

            @Override
            public void handle(CustomPacketPayload payload) {
            }

            @Override
            public net.minecraft.world.entity.player.Player player() {
                return ctx.player();
            }

            @Override
            public void reply(CustomPacketPayload payload) {
                if (payload == null) {
                    return;
                }
                try {
                    if (net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(ctx.player(), payload.type())) {
                        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(ctx.player(), payload);
                    }
                } catch (Throwable ignored) {
                }
            }
        }

        private static final class ClientPayloadNetworkingOnly {
            static <T extends CustomPacketPayload> void registerClientReceiver(
                    CustomPacketPayload.Type<T> type,
                    IPayloadHandler<T> handler,
                    String namespace
            ) {
                try {
                    net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(
                            type,
                            (payload, ctx) -> {
                                if (handler == null) {
                                    return;
                                }
                                handler.handle(payload, new ClientPayloadContext(ctx));
                            }
                    );
                } catch (Throwable t) {
                    warnOncePacket("s2c-recv:" + type.id(),
                            "Failed to register clientbound payload receiver for " + type.id() + " (" + namespace + ")", t);
                }
            }

            private static final class ClientPayloadContext implements LegacyNetworkAndHooksBridge.IPayloadContext {
                private final net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.Context ctx;

                ClientPayloadContext(net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.Context ctx) {
                    this.ctx = ctx;
                }

                @Override
                public CompletableFuture<Void> enqueueWork(Runnable task) {
                    CompletableFuture<Void> future = new CompletableFuture<>();
                    if (task == null) {
                        future.complete(null);
                        return future;
                    }
                    ctx.client().execute(() -> {
                        try {
                            task.run();
                            future.complete(null);
                        } catch (Throwable t) {
                            future.completeExceptionally(t);
                        }
                    });
                    return future;
                }

                @Override
                public <R> CompletableFuture<R> enqueueWork(Supplier<R> task) {
                    CompletableFuture<R> future = new CompletableFuture<>();
                    if (task == null) {
                        future.complete(null);
                        return future;
                    }
                    ctx.client().execute(() -> {
                        try {
                            future.complete(task.get());
                        } catch (Throwable t) {
                            future.completeExceptionally(t);
                        }
                    });
                    return future;
                }

                @Override
                public net.minecraft.network.protocol.PacketFlow flow() {
                    return net.minecraft.network.protocol.PacketFlow.CLIENTBOUND;
                }

                @Override
                public void handle(CustomPacketPayload payload) {
                }

                @Override
                public net.minecraft.world.entity.player.Player player() {
                    return ctx.player();
                }

                @Override
                public void reply(CustomPacketPayload payload) {
                    if (payload == null) {
                        return;
                    }
                    try {
                        if (net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.canSend(payload.type())) {
                            net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(payload);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    public static final class NewRegistryEvent extends Event {
        public void register(Registry<?> registry) {
            RegistryBuilder.registerInBuiltinRoot(registry);
        }

        public <T> Registry<T> create(RegistryBuilder<T> builder) {
            return builder != null ? builder.create() : null;
        }

        public <T> Registry<T> create(RegistryBuilder<T> builder, Consumer<Registry<T>> callback) {
            Registry<T> reg = create(builder);
            if (callback != null && reg != null) {
                callback.accept(reg);
            }
            return reg;
        }
    }

    public static final class DataPackRegistryEvent {
        public static final class NewRegistry extends Event {
            public <T> void dataPackRegistry(ResourceKey<Registry<T>> key, com.mojang.serialization.Codec<T> codec) {
                registerDynamic(key, codec, null);
            }

            public <T> void dataPackRegistry(
                    ResourceKey<Registry<T>> key,
                    com.mojang.serialization.Codec<T> codec,
                    com.mojang.serialization.Codec<T> networkCodec
            ) {
                registerDynamic(key, codec, networkCodec);
            }

            @SuppressWarnings("unchecked")
            public <T> void dataPackRegistry(ResourceKey<Registry<T>> key, Object codec) {
                registerDynamic(key, codec instanceof com.mojang.serialization.Codec<?> c ? (com.mojang.serialization.Codec<T>) c : null, null);
            }

            @SuppressWarnings("unchecked")
            public <T> void dataPackRegistry(ResourceKey<Registry<T>> key, Object codec, Object networkCodec) {
                com.mojang.serialization.Codec<T> c = codec instanceof com.mojang.serialization.Codec<?> dc ? (com.mojang.serialization.Codec<T>) dc : null;
                com.mojang.serialization.Codec<T> nc = networkCodec instanceof com.mojang.serialization.Codec<?> dnc ? (com.mojang.serialization.Codec<T>) dnc : null;
                registerDynamic(key, c, nc);
            }

            private static <T> void registerDynamic(
                    ResourceKey<Registry<T>> key,
                    com.mojang.serialization.Codec<T> codec,
                    com.mojang.serialization.Codec<T> networkCodec
            ) {
                if (key == null) {
                    return;
                }
                if (codec != null) {
                    try {
                        if (networkCodec != null) {
                            net.fabricmc.fabric.api.event.registry.DynamicRegistries.registerSynced(key, codec, networkCodec);
                        } else {
                            net.fabricmc.fabric.api.event.registry.DynamicRegistries.register(key, codec);
                        }
                        return;
                    } catch (IllegalArgumentException | IllegalStateException ignored) {
                        // Already registered or outside full Fabric DynamicRegistries lifecycle.
                    } catch (Throwable ignored) {
                    }
                }
                new RegistryBuilder<>(key).create();
            }
        }
    }

    public static final class RegisterEvent extends Event {
        private final ResourceKey<? extends Registry<?>> registryKey;

        public RegisterEvent(ResourceKey<? extends Registry<?>> registryKey) {
            this.registryKey = registryKey;
        }

        public ResourceKey<? extends Registry<?>> getRegistryKey() {
            return registryKey;
        }

        @SuppressWarnings("unchecked")
        public <T> void register(ResourceKey<? extends Registry<T>> key, Consumer<RegisterHelper<T>> consumer) {
            if (key != null && key.equals(registryKey) && consumer != null) {
                Registry<T> reg = resolveTargetRegistry(key);
                consumer.accept(new RegisterHelper<>(key, reg));
            }
        }

        @SuppressWarnings("unchecked")
        public <T> void register(ResourceKey<? extends Registry<T>> key, Identifier name, Supplier<T> supplier) {
            if (key != null && name != null && supplier != null && key.equals(registryKey)) {
                Registry<T> reg = resolveTargetRegistry(key);
                if (reg != null) {
                    registerValueInto(key, reg, name, supplier.get());
                }
            }
        }

        @SuppressWarnings("unchecked")
        private <T> Registry<T> resolveTargetRegistry(ResourceKey<? extends Registry<T>> key) {
            if (LegacyCapabilitiesAndRegistryBridge.NeoForgeRegistries.Keys.ENTITY_DATA_SERIALIZERS.equals(key)) {
                return (Registry<T>) LegacyCapabilitiesAndRegistryBridge.NeoForgeRegistries.ENTITY_DATA_SERIALIZERS;
            }
            Object reg = BuiltInRegistries.REGISTRY.getValue(key.identifier());
            if (reg instanceof Registry<?> raw) {
                return (Registry<T>) raw;
            }
            Registry<?> custom = RegistryBuilder.customRegistry(key);
            return custom != null ? (Registry<T>) custom : null;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static <T> void registerValueInto(
                ResourceKey<? extends Registry<T>> key,
                Registry<T> reg,
                Identifier id,
                T value
        ) {
            if (id == null || value == null) {
                return;
            }
            Object effective = value;
            if (value instanceof net.minecraft.network.syncher.EntityDataSerializer<?> ser) {
                effective = io.github.mcbridge.shim.mc.LegacyVanillaTypesBridge.LegacyEntityDataSerializers
                        .ensureRegisteredAndAdapted(id, ser);
            }
            if (net.minecraft.core.registries.Registries.FEATURE.equals(key)
                    && effective instanceof net.minecraft.world.level.levelgen.feature.Feature f) {
                if (!BuiltInRegistries.FEATURE_TYPE.containsKey(id)) {
                    Registry.register(BuiltInRegistries.FEATURE_TYPE, id, f.codec());
                }
                return;
            }
            if (reg == null || reg.containsKey(id)) {
                return;
            }
            Object regVal = LegacyDeferredRegisterBridge.DeferredHolder.coerceForRegistry(key, id, effective);
            Registry.register((Registry) reg, id, regVal);
        }

        public static final class RegisterHelper<T> {
            private final ResourceKey<? extends Registry<T>> registryKey;
            private final Registry<T> registry;

            public RegisterHelper() {
                this(null, null);
            }

            RegisterHelper(ResourceKey<? extends Registry<T>> registryKey, Registry<T> registry) {
                this.registryKey = registryKey;
                this.registry = registry;
            }

            public void register(Identifier name, T value) {
                registerValueInto(registryKey, registry, name, value);
            }

            public void register(String name, T value) {
                if (name == null || name.isBlank()) {
                    return;
                }
                Identifier id = name.contains(":")
                        ? Identifier.parse(name)
                        : Identifier.fromNamespaceAndPath("mc_bridge", name);
                register(id, value);
            }

            public void register(ResourceKey<T> key, T value) {
                if (key != null) {
                    registerValueInto(registryKey, registry, key.identifier(), value);
                }
            }
        }
    }

    public static final class RegistryBuilder<T> {
        private static final java.util.Map<ResourceKey<?>, Registry<?>> CUSTOM_REGISTRIES = new java.util.concurrent.ConcurrentHashMap<>();
        private ResourceKey<? extends Registry<T>> key;
        private boolean intrusive;
        private Identifier defaultKey;

        public RegistryBuilder() {
            this(null);
        }

        public RegistryBuilder(ResourceKey<? extends Registry<T>> key) {
            this.key = key;
        }

        public static <T> RegistryBuilder<T> of() { return new RegistryBuilder<>(null); }
        public static <T> RegistryBuilder<T> of(Identifier name) { return new RegistryBuilder<T>(null).setName(name); }
        public RegistryBuilder<T> setName(Identifier name) { if (name != null) this.key = ResourceKey.createRegistryKey(name); return this; }
        public RegistryBuilder<T> setDefaultKey(Identifier key) { this.defaultKey = key; return this; }
        public RegistryBuilder<T> hasTags() { return this; }
        public RegistryBuilder<T> disableSaving() { return this; }
        public RegistryBuilder<T> allowModification() { return this; }
        public RegistryBuilder<T> setMaxID(int maxId) { return this; }
        public RegistryBuilder<T> setIDRange(int min, int max) { return this; }
        public RegistryBuilder<T> onClear(Object cb) { return this; }
        public RegistryBuilder<T> onValidate(Object cb) { return this; }
        public RegistryBuilder<T> sync(boolean sync) { return this; }
        public RegistryBuilder<T> disableSync() { return this; }
        public RegistryBuilder<T> disableRegistrationCheck() { return this; }
        public RegistryBuilder<T> defaultKey(Identifier key) { this.defaultKey = key; return this; }
        public RegistryBuilder<T> defaultKey(ResourceKey<T> key) { this.defaultKey = key != null ? key.identifier() : null; return this; }
        public RegistryBuilder<T> maxId(int maxId) { return this; }
        public RegistryBuilder<T> callback(LegacyCapabilitiesAndRegistryBridge.RegistryCallback<T> cb) { return this; }
        public RegistryBuilder<T> callback(Object cb) { return this; }
        public RegistryBuilder<T> onAdd(Object cb) { return this; }
        public RegistryBuilder<T> onBake(Object cb) { return this; }
        public RegistryBuilder<T> onCreate(Object cb) { return this; }
        public RegistryBuilder<T> withIntrusiveHolders() { this.intrusive = true; return this; }

        public Registry<T> create() {
            return create(null);
        }

        @SuppressWarnings("unchecked")
        public Registry<T> create(ResourceKey<? extends Registry<T>> fallbackKey) {
            ResourceKey<? extends Registry<T>> resolvedKey = this.key != null ? this.key : fallbackKey;
            if (resolvedKey == null) {
                return null;
            }
            Registry<T> created = (Registry<T>) CUSTOM_REGISTRIES.computeIfAbsent(
                    resolvedKey,
                    k -> defaultKey != null
                            ? new DefaultedMappedRegistry<>(
                                    defaultKey.toString(),
                                    (ResourceKey<? extends Registry<T>>) k,
                                    com.mojang.serialization.Lifecycle.stable(),
                                    intrusive
                            )
                            : new MappedRegistry<>(
                                    (ResourceKey<? extends Registry<T>>) k,
                                    com.mojang.serialization.Lifecycle.stable(),
                                    intrusive
                            )
            );
            registerInBuiltinRoot(created);
            return created;
        }

        static void registerInBuiltinRoot(Registry<?> registry) {
            if (registry == null) {
                return;
            }
            CUSTOM_REGISTRIES.putIfAbsent(registry.key(), registry);
            if (!(registry instanceof WritableRegistry<?> writable) || !isMinecraftBootstrapped()) {
                return;
            }
            try {
                Registry<?> root = BuiltInRegistries.REGISTRY;
                if (root != null && !root.containsKey(registry.key().identifier())) {
                    java.lang.reflect.Field frozenField = null;
                    boolean wasFrozen = false;
                    if (root instanceof MappedRegistry<?> mappedRoot) {
                        frozenField = MappedRegistry.class.getDeclaredField("frozen");
                        frozenField.setAccessible(true);
                        wasFrozen = frozenField.getBoolean(mappedRoot);
                        if (wasFrozen) {
                            frozenField.setBoolean(mappedRoot, false);
                        }
                    }
                    try {
                        try {
                            FabricRegistryBuilder.from(writable).buildAndRegister();
                        } catch (Throwable ignored) {
                        }
                        if (!root.containsKey(registry.key().identifier()) && root instanceof WritableRegistry<?> writableRoot) {
                            @SuppressWarnings("unchecked")
                            WritableRegistry<Object> typedRoot = (WritableRegistry<Object>) writableRoot;
                            @SuppressWarnings("unchecked")
                            ResourceKey<Object> rawKey = (ResourceKey<Object>) (ResourceKey<?>) registry.key();
                            typedRoot.register(rawKey, registry, net.minecraft.core.RegistrationInfo.BUILT_IN);
                        }
                        root.get(registry.key().identifier()).ifPresent(ref -> {
                            if (!ref.isBound()) {
                                try {
                                    java.lang.reflect.Method bind = Holder.Reference.class.getDeclaredMethod("bindValue", Object.class);
                                    bind.setAccessible(true);
                                    bind.invoke(ref, registry);
                                } catch (ReflectiveOperationException ignored) {
                                }
                            }
                        });
                    } finally {
                        if (frozenField != null && wasFrozen) {
                            frozenField.setBoolean(root, true);
                        }
                    }
                }
            } catch (Throwable ignored) {
                // Pre-bootstrap or test environments where root registry cannot accept entries.
            }
        }

        private static boolean isMinecraftBootstrapped() {
            try {
                java.lang.reflect.Field f = net.minecraft.server.Bootstrap.class.getDeclaredField("isBootstrapped");
                f.setAccessible(true);
                return f.getBoolean(null);
            } catch (Throwable ignored) {
                return false;
            }
        }

        public ResourceKey<? extends Registry<T>> getKey() {
            return key;
        }

        public static java.util.Set<ResourceKey<?>> customRegistryKeys() {
            return java.util.Set.copyOf(CUSTOM_REGISTRIES.keySet());
        }

        public static Registry<?> customRegistry(ResourceKey<?> key) {
            return key != null ? CUSTOM_REGISTRIES.get(key) : null;
        }
    }

    public static final class RegisterCapabilitiesEvent extends Event {
        public <T> void register(Class<T> capabilityClass) {}
        public <T, C> void registerBlockEntity(Object capability, BlockEntityType<?> beType, Object provider) {}
        public <T, C> void registerBlock(Object capability, Object provider, Block... blocks) {}
        public <T, C> void registerItem(Object capability, Object provider, ItemLike... items) {}
        public <T, C> void registerEntity(Object capability, EntityType<?> entityType, Object provider) {}

        public <T, C> void registerBlockEntity(
                LegacyCapabilitiesAndRegistryBridge.BlockCapability<T, C> capability,
                BlockEntityType<?> beType,
                LegacyCapabilitiesAndRegistryBridge.ICapabilityProvider<?, C, T> provider
        ) {}

        public <T, C> void registerBlock(
                LegacyCapabilitiesAndRegistryBridge.BlockCapability<T, C> capability,
                LegacyCapabilitiesAndRegistryBridge.IBlockCapabilityProvider<T, C> provider,
                Block... blocks
        ) {}

        public <T, C> void registerItem(
                LegacyCapabilitiesAndRegistryBridge.ItemCapability<T, C> capability,
                LegacyCapabilitiesAndRegistryBridge.ICapabilityProvider<ItemStack, C, T> provider,
                ItemLike... items
        ) {}

        public <T, C> void registerEntity(
                LegacyCapabilitiesAndRegistryBridge.EntityCapability<T, C> capability,
                EntityType<?> entityType,
                LegacyCapabilitiesAndRegistryBridge.ICapabilityProvider<?, C, T> provider
        ) {}
    }

    public static final class RegisterDataMapTypesEvent extends Event {
        public <R, T> void register(Object type) {}
        public <R, T> void register(LegacyCapabilitiesAndRegistryBridge.DataMapType<R, T> type) {}
    }

    public static final class PermissionGatherEvent {
        public static final class Nodes extends Event {
            public void addNodes(Object... nodes) {}
            public void addNodes(Iterable<?> nodes) {}
        }
    }

    public static final class RegisterTooltipAppendersEvent extends Event {
        public void registerComponentAppenderAfter(Supplier<?> after, DataComponentType<?> type, Object appender) {}
        public void registerComponentAppender(DataComponentType<?> type, Object appender) {}
    }

    public static final class GatherDataEvent extends Event {
        public static final class Client extends Event {}
    }

    public static <T> Function<RegistryFriendlyByteBuf, T> noopCodec(Function<RegistryFriendlyByteBuf, T> fn) {
        return fn;
    }

    /** Backport for Forge 1.19.3/1.19.4 {@code net.minecraftforge.event.CreativeModeTabEvent}. */
    public static abstract class CreativeModeTabEvent extends Event {
        public static class Register extends CreativeModeTabEvent {
            public CreativeModeTab registerCreativeModeTab(
                    Identifier name,
                    Consumer<CreativeModeTab.Builder> configurator
            ) {
                CreativeModeTab.Builder builder =
                        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.createCreativeModeTabBuilder();
                if (configurator != null) {
                    configurator.accept(builder);
                }
                CreativeModeTab tab = builder.build();
                if (name != null) {
                    try {
                        if (!BuiltInRegistries.CREATIVE_MODE_TAB.containsKey(name)) {
                            Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, name, tab);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                return tab;
            }

            public CreativeModeTab registerCreativeModeTab(
                    Consumer<CreativeModeTab.Builder> configurator,
                    Identifier name,
                    java.util.List<Object> before,
                    java.util.List<Object> after
            ) {
                return registerCreativeModeTab(name, configurator);
            }
        }

        public static class BuildContents extends CreativeModeTabEvent {
            private final CreativeModeTab tab;
            private final ResourceKey<CreativeModeTab> tabKey;
            private final CreativeModeTab.ItemDisplayParameters parameters;
            private final CreativeModeTab.Output output;

            public BuildContents(
                    CreativeModeTab tab,
                    ResourceKey<CreativeModeTab> tabKey,
                    CreativeModeTab.ItemDisplayParameters parameters,
                    CreativeModeTab.Output output
            ) {
                this.tab = tab;
                this.tabKey = tabKey;
                this.parameters = parameters;
                this.output = output;
            }

            public CreativeModeTab getTab() { return tab; }
            public ResourceKey<CreativeModeTab> getTabKey() { return tabKey; }
            public CreativeModeTab.ItemDisplayParameters getParameters() { return parameters; }
            public net.minecraft.world.flag.FeatureFlagSet getFlags() {
                return parameters != null ? parameters.enabledFeatures() : net.minecraft.world.flag.FeatureFlags.VANILLA_SET;
            }
            public boolean hasPermissions() { return parameters != null && parameters.hasPermissions(); }
            public void accept(ItemLike item) { if (output != null && item != null) output.accept(item); }
            public void accept(ItemStack stack) { if (output != null && stack != null) output.accept(stack); }
            public void accept(Supplier<? extends ItemLike> item) { if (output != null && item != null && item.get() != null) output.accept(item.get()); }
            public void acceptAll(java.util.Collection<ItemStack> stacks) {
                if (output != null && stacks != null) output.acceptAll(stacks);
            }
        }
    }
}
