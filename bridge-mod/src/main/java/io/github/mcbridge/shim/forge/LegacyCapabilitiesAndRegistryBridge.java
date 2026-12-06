package io.github.mcbridge.shim.forge;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.github.mcbridge.shim.external.LegacyExternalLibsBridge;
import io.github.mcbridge.shim.mc.LegacyToolAndArmorItems;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.AbstractList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Runtime shims for NeoForge/Forge Attachments, Capabilities, Item/Fluid/Transfer APIs,
 * Registries, DataMaps, Tags, Permissions, EnumExtension, and common helper classes.
 */
public final class LegacyCapabilitiesAndRegistryBridge {

    private LegacyCapabilitiesAndRegistryBridge() {}

    // ===================== ATTACHMENTS =====================

    public interface IAttachmentHolder {
        default boolean hasData(AttachmentType<?> type) {
            return AttachmentStore.has(this, type);
        }

        default <T> T getData(AttachmentType<T> type) {
            return AttachmentStore.get(this, type);
        }

        default <T> Optional<T> getExistingData(AttachmentType<T> type) {
            return Optional.ofNullable(AttachmentStore.getExisting(this, type));
        }

        default <T> T setData(AttachmentType<T> type, T data) {
            return AttachmentStore.set(this, type, data);
        }

        default <T> T removeData(AttachmentType<T> type) {
            return AttachmentStore.remove(this, type);
        }

        default boolean hasData(Supplier<AttachmentType<?>> type) {
            return hasAttachmentData(this, type);
        }

        default <T> T getData(Supplier<AttachmentType<T>> type) {
            return getAttachmentData(this, type);
        }

        default <T> Optional<T> getExistingData(Supplier<AttachmentType<T>> type) {
            return getExistingAttachmentData(this, type);
        }

        default <T> T getExistingDataOrNull(Supplier<AttachmentType<T>> type) {
            return getExistingAttachmentDataOrNull(this, type);
        }

        default <T> T getExistingDataOrNull(AttachmentType<T> type) {
            return getExistingAttachmentDataOrNull(this, type);
        }

        default <T> T setData(Supplier<AttachmentType<T>> type, T data) {
            return setAttachmentData(this, type, data);
        }

        default <T> T removeData(Supplier<AttachmentType<T>> type) {
            return removeAttachmentData(this, type);
        }

        default void syncData(AttachmentType<?> type) {}

        default void syncData(Supplier<? extends AttachmentType<?>> type) {}
    }

    private static AttachmentType<?> resolveAttachmentType(Object typeOrSupplier) {
        Object resolved = typeOrSupplier;
        if (resolved instanceof Supplier<?> supplier) {
            try {
                resolved = supplier.get();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return resolved instanceof AttachmentType<?> at ? at : null;
    }

    public static boolean hasAttachmentData(Object holder, Object typeOrSupplier) {
        AttachmentType<?> type = resolveAttachmentType(typeOrSupplier);
        return holder != null && type != null && AttachmentStore.has(holder, type);
    }

    @SuppressWarnings("unchecked")
    public static <T> T getAttachmentData(Object holder, Object typeOrSupplier) {
        AttachmentType<T> type = (AttachmentType<T>) resolveAttachmentType(typeOrSupplier);
        return holder != null && type != null ? AttachmentStore.get(holder, type) : null;
    }

    @SuppressWarnings("unchecked")
    public static <T> Optional<T> getExistingAttachmentData(Object holder, Object typeOrSupplier) {
        AttachmentType<T> type = (AttachmentType<T>) resolveAttachmentType(typeOrSupplier);
        return holder != null && type != null ? Optional.ofNullable(AttachmentStore.getExisting(holder, type)) : Optional.empty();
    }

    @SuppressWarnings("unchecked")
    public static <T> T getExistingAttachmentDataOrNull(Object holder, Object typeOrSupplier) {
        AttachmentType<T> type = (AttachmentType<T>) resolveAttachmentType(typeOrSupplier);
        return holder != null && type != null ? AttachmentStore.getExisting(holder, type) : null;
    }

    @SuppressWarnings("unchecked")
    public static <T> T setAttachmentData(Object holder, Object typeOrSupplier, T value) {
        AttachmentType<T> type = (AttachmentType<T>) resolveAttachmentType(typeOrSupplier);
        return holder != null && type != null ? AttachmentStore.set(holder, type, value) : null;
    }

    @SuppressWarnings("unchecked")
    public static <T> T removeAttachmentData(Object holder, Object typeOrSupplier) {
        AttachmentType<T> type = (AttachmentType<T>) resolveAttachmentType(typeOrSupplier);
        return holder != null && type != null ? AttachmentStore.remove(holder, type) : null;
    }

    public static void syncAttachmentData(Object holder, Object typeOrSupplier) {
        // No-op bridge for NeoForge attachment sync calls
    }

    @SuppressWarnings("unchecked")
    public static <T> net.minecraft.core.Holder<T> getHolderDelegate(net.minecraft.core.Holder<T> holder) {
        if (holder instanceof LegacyDeferredRegisterBridge.DeferredHolder<?, ?> dh) {
            net.minecraft.core.Holder<?> inner = dh.getDelegate();
            if (inner != null) {
                return (net.minecraft.core.Holder<T>) inner;
            }
        }
        return holder;
    }

    /**
     * Bridges {@code TypedInstance.is(Holder)} without requiring strict {@code ==} reference equality
     * against standalone {@code DeferredHolder}/{@code DeferredBlock}/{@code DeferredItem} wrappers.
     */
    public static <T> boolean typedInstanceIsHolder(
            net.minecraft.core.TypedInstance<T> instance,
            net.minecraft.core.Holder<T> holder
    ) {
        if (instance == null || holder == null) {
            return false;
        }
        net.minecraft.core.Holder<T> effective = getHolderDelegate(holder);
        net.minecraft.core.Holder<T> own = instance.typeHolder();
        if (own == effective || own == holder) {
            return true;
        }
        if (own != null && effective != null) {
            if (own.is(effective)) {
                return true;
            }
            if (own.isBound() && effective.isBound() && own.value() == effective.value()) {
                return true;
            }
        }
        return false;
    }

    public static <R, T> T getHolderData(net.minecraft.core.Holder<R> holder, DataMapType<R, T> type) {
        return null;
    }

    public static Object getItemStackCapability(ItemStack stack, ItemCapability<?, ?> cap, Object context) {
        return null;
    }

    public interface IAttachmentSerializer<S, T> {
        T read(IAttachmentHolder holder, S tag, Object provider);

        S write(T attachment, Object provider);
    }

    public interface IAttachmentCopyHandler<T> {
        T copy(T attachment, IAttachmentHolder holder, Object provider);
    }

    public interface AttachmentSyncHandler<T> {
        default boolean sendToPlayer(IAttachmentHolder holder, ServerPlayer to) {
            return true;
        }
    }

    public static final class AttachmentType<T> {
        private final java.util.function.Function<IAttachmentHolder, T> defaultValueFunction;

        private AttachmentType(java.util.function.Function<IAttachmentHolder, T> defaultValueFunction) {
            this.defaultValueFunction = defaultValueFunction;
        }

        public static <T> Builder<T> builder(Supplier<T> defaultValueSupplier) {
            return new Builder<>(defaultValueSupplier != null ? holder -> defaultValueSupplier.get() : null);
        }

        public static <T> Builder<T> builder(java.util.function.Function<IAttachmentHolder, T> defaultValueFunction) {
            return new Builder<>(defaultValueFunction);
        }

        public static <T> Builder<T> serializable(Supplier<T> defaultValueSupplier) {
            return builder(defaultValueSupplier);
        }

        public static <T> Builder<T> serializable(java.util.function.Function<IAttachmentHolder, T> defaultValueFunction) {
            return builder(defaultValueFunction);
        }

        public T createDefault(IAttachmentHolder holder) {
            return defaultValueFunction != null ? defaultValueFunction.apply(holder) : null;
        }

        public static final class Builder<T> {
            private final java.util.function.Function<IAttachmentHolder, T> defaultValueFunction;

            private Builder(java.util.function.Function<IAttachmentHolder, T> defaultValueFunction) {
                this.defaultValueFunction = defaultValueFunction;
            }

            public Builder<T> serialize(IAttachmentSerializer<?, T> serializer) { return this; }
            public Builder<T> serialize(IAttachmentSerializer<?, T> serializer, Predicate<? super T> shouldSave) { return this; }
            public Builder<T> serialize(MapCodec<T> codec) { return this; }
            public Builder<T> serialize(MapCodec<T> codec, Predicate<? super T> shouldSave) { return this; }
            public Builder<T> serialize(Codec<T> codec) { return this; }
            public Builder<T> serialize(Codec<T> codec, Predicate<? super T> shouldSave) { return this; }
            public Builder<T> serialize(Object serializerOrCodec) { return this; }
            public Builder<T> serialize(Object serializer, Predicate<? super T> shouldSave) { return this; }
            public Builder<T> copyOnDeath() { return this; }
            public Builder<T> copyHandler(IAttachmentCopyHandler<T> handler) { return this; }
            public Builder<T> sync(AttachmentSyncHandler<T> handler) { return this; }
            public Builder<T> sync(StreamCodec<? super RegistryFriendlyByteBuf, T> codec) { return this; }
            public Builder<T> sync(Predicate<IAttachmentHolder> p, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) { return this; }

            public AttachmentType<T> build() {
                return new AttachmentType<>(defaultValueFunction);
            }
        }
    }

    private static final class AttachmentStore {
        private static final io.github.mcbridge.shim.WeakIdentityMap<Object, Map<AttachmentType<?>, Object>> DATA =
                new io.github.mcbridge.shim.WeakIdentityMap<>();

        static boolean has(Object holder, AttachmentType<?> type) {
            Map<AttachmentType<?>, Object> m = DATA.get(holder);
            return m != null && m.containsKey(type);
        }

        @SuppressWarnings("unchecked")
        static <T> T get(Object holder, AttachmentType<T> type) {
            if (holder == null || type == null) return null;
            synchronized (DATA) {
                Map<AttachmentType<?>, Object> m = DATA.computeIfAbsent(holder, _ -> new IdentityHashMap<>());
                if (!m.containsKey(type)) {
                    T def = type.createDefault(holder instanceof IAttachmentHolder h ? h : null);
                    m.put(type, def);
                    return def;
                }
                return (T) m.get(type);
            }
        }

        @SuppressWarnings("unchecked")
        static <T> T getExisting(Object holder, AttachmentType<T> type) {
            Map<AttachmentType<?>, Object> m = DATA.get(holder);
            return m != null ? (T) m.get(type) : null;
        }

        @SuppressWarnings("unchecked")
        static <T> T set(Object holder, AttachmentType<T> type, T value) {
            if (holder == null || type == null) return null;
            synchronized (DATA) {
                Map<AttachmentType<?>, Object> m = DATA.computeIfAbsent(holder, _ -> new IdentityHashMap<>());
                return (T) m.put(type, value);
            }
        }

        @SuppressWarnings("unchecked")
        static <T> T remove(Object holder, AttachmentType<T> type) {
            Map<AttachmentType<?>, Object> m = DATA.get(holder);
            return m != null ? (T) m.remove(type) : null;
        }
    }

    // ===================== CAPABILITIES & TRANSFER =====================

    public static final class BlockCapability<T, C> {
        private final Identifier name;
        private BlockCapability(Identifier name) { this.name = name; }
        public Identifier name() { return name; }
        public static <T, C> BlockCapability<T, C> createVoid(Identifier name, Class<T> type) { return new BlockCapability<>(name); }
        public static <T, C> BlockCapability<T, C> create(Identifier name, Class<T> type, Class<C> ctx) { return new BlockCapability<>(name); }
        public static <T> BlockCapability<T, Direction> createSided(Identifier name, Class<T> type) { return new BlockCapability<>(name); }
    }

    public static final class ItemCapability<T, C> {
        private final Identifier name;
        private ItemCapability(Identifier name) { this.name = name; }
        public Identifier name() { return name; }
        public static <T> ItemCapability<T, Void> createVoid(Identifier name, Class<T> type) { return new ItemCapability<>(name); }
        public static <T, C> ItemCapability<T, C> create(Identifier name, Class<T> type, Class<C> ctx) { return new ItemCapability<>(name); }
    }

    public static final class EntityCapability<T, C> {
        private final Identifier name;
        private EntityCapability(Identifier name) { this.name = name; }
        public Identifier name() { return name; }
        public static <T> EntityCapability<T, Void> createVoid(Identifier name, Class<T> type) { return new EntityCapability<>(name); }
        public static <T, C> EntityCapability<T, C> create(Identifier name, Class<T> type, Class<C> ctx) { return new EntityCapability<>(name); }
    }

    public static final class BlockCapabilityCache<T, C> {
        public static <T, C> BlockCapabilityCache<T, C> create(BlockCapability<T, C> cap, ServerLevel level, BlockPos pos, C ctx) {
            return new BlockCapabilityCache<>();
        }
        public static <T, C> BlockCapabilityCache<T, C> create(BlockCapability<T, C> cap, ServerLevel level, BlockPos pos, C ctx, BooleanSupplier valid, Runnable onInvalidate) {
            return new BlockCapabilityCache<>();
        }
        public T getCapability() { return null; }
        @FunctionalInterface public interface BooleanSupplier { boolean getAsBoolean(); }
    }

    @FunctionalInterface
    public interface ICapabilityProvider<O, C, T> {
        T getCapability(O object, C context);
    }

    @FunctionalInterface
    public interface IBlockCapabilityProvider<T, C> {
        T getCapability(net.minecraft.world.level.Level level, BlockPos pos, BlockState state, net.minecraft.world.level.block.entity.BlockEntity be, C ctx);
    }

    public static final class Capabilities {
        private Capabilities() {}

        public static final class ItemHandler {
            public static final BlockCapability<IItemHandler, Direction> BLOCK =
                    BlockCapability.createSided(Identifier.withDefaultNamespace("item_handler"), IItemHandler.class);
            public static final ItemCapability<IItemHandler, Void> ITEM =
                    ItemCapability.createVoid(Identifier.withDefaultNamespace("item_handler"), IItemHandler.class);
            public static final EntityCapability<IItemHandler, Void> ENTITY =
                    EntityCapability.createVoid(Identifier.withDefaultNamespace("item_handler"), IItemHandler.class);
        }

        public static final class Item {
            public static final BlockCapability<ResourceHandler<ItemResource>, Direction> BLOCK =
                    BlockCapability.createSided(Identifier.withDefaultNamespace("transfer_item"), null);
            public static final ItemCapability<ResourceHandler<ItemResource>, ItemAccess> ITEM =
                    ItemCapability.create(Identifier.withDefaultNamespace("transfer_item"), null, ItemAccess.class);
            public static final EntityCapability<ResourceHandler<ItemResource>, Direction> ENTITY =
                    EntityCapability.create(Identifier.withDefaultNamespace("transfer_item"), null, Direction.class);
        }

        public static final class Fluid {
            public static final BlockCapability<ResourceHandler<FluidResource>, Direction> BLOCK =
                    BlockCapability.createSided(Identifier.withDefaultNamespace("transfer_fluid"), null);
            public static final ItemCapability<ResourceHandler<FluidResource>, ItemAccess> ITEM =
                    ItemCapability.create(Identifier.withDefaultNamespace("transfer_fluid"), null, ItemAccess.class);
            public static final EntityCapability<ResourceHandler<FluidResource>, Direction> ENTITY =
                    EntityCapability.create(Identifier.withDefaultNamespace("transfer_fluid"), null, Direction.class);
        }
    }

    public interface IItemHandler {
        int getSlots();
        ItemStack getStackInSlot(int slot);
        ItemStack insertItem(int slot, ItemStack stack, boolean simulate);
        ItemStack extractItem(int slot, int amount, boolean simulate);
        int getSlotLimit(int slot);
        boolean isItemValid(int slot, ItemStack stack);
    }

    public interface IItemHandlerModifiable extends IItemHandler {
        void setStackInSlot(int slot, ItemStack stack);
    }

    public static class InvWrapper implements IItemHandlerModifiable {
        private final Container inv;

        public InvWrapper(Container inv) {
            this.inv = inv;
        }

        @Override public int getSlots() { return inv != null ? inv.getContainerSize() : 0; }
        @Override public ItemStack getStackInSlot(int slot) { return inv != null ? inv.getItem(slot) : ItemStack.EMPTY; }
        @Override public void setStackInSlot(int slot, ItemStack stack) { if (inv != null) inv.setItem(slot, stack); }
        @Override public int getSlotLimit(int slot) { return inv != null ? inv.getMaxStackSize() : 64; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return inv == null || inv.canPlaceItem(slot, stack); }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (inv == null || stack.isEmpty()) return stack;
            ItemStack existing = inv.getItem(slot);
            if (existing.isEmpty()) {
                if (!simulate) inv.setItem(slot, stack.copy());
                return ItemStack.EMPTY;
            }
            return stack;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (inv == null || amount <= 0) return ItemStack.EMPTY;
            return simulate ? inv.getItem(slot).copyWithCount(Math.min(amount, inv.getItem(slot).getCount())) : inv.removeItem(slot, amount);
        }
    }

    public interface Resource {}
    public record ResourceStack<T extends Resource>(T resource, int amount) {}
    public interface TransactionContext {}

    public static final class Transaction implements AutoCloseable, TransactionContext {
        public static Transaction openRoot() { return new Transaction(); }
        public static Transaction open(TransactionContext parent) { return new Transaction(); }
        public void commit() {}
        @Override public void close() {}
    }

    public static abstract class SnapshotJournal<T> {
        protected abstract T createSnapshot();
        protected abstract void revertToSnapshot(T snapshot);
        public void updateSnapshots(TransactionContext ctx) {}
    }

    public interface ResourceHandler<T extends Resource> {
        int size();
        T getResource(int index);
        long getAmountAsLong(int index);
        int getAmountAsInt(int index);
        long getCapacityAsLong(int index, T resource);
        int getCapacityAsInt(int index, T resource);
        boolean isValid(int index, T resource);
        int insert(int index, T resource, int amount, TransactionContext tx);
        int extract(int index, T resource, int amount, TransactionContext tx);
        default int insert(T resource, int amount, TransactionContext tx) { return 0; }
        default int extract(T resource, int amount, TransactionContext tx) { return 0; }
    }

    public static class CombinedResourceHandler<T extends Resource> implements ResourceHandler<T> {
        @SafeVarargs public CombinedResourceHandler(ResourceHandler<T>... handlers) {}
        @Override public int size() { return 0; }
        @Override public T getResource(int index) { return null; }
        @Override public long getAmountAsLong(int index) { return 0; }
        @Override public int getAmountAsInt(int index) { return 0; }
        @Override public long getCapacityAsLong(int index, T r) { return 0; }
        @Override public int getCapacityAsInt(int index, T r) { return 0; }
        @Override public boolean isValid(int index, T r) { return false; }
        @Override public int insert(int index, T r, int a, TransactionContext tx) { return 0; }
        @Override public int extract(int index, T r, int a, TransactionContext tx) { return 0; }
    }

    public static class DelegatingResourceHandler<T extends Resource> implements ResourceHandler<T> {
        protected final Supplier<ResourceHandler<T>> delegate;
        public DelegatingResourceHandler(ResourceHandler<T> delegate) { this.delegate = () -> delegate; }
        public DelegatingResourceHandler(Supplier<ResourceHandler<T>> supplier) { this.delegate = supplier; }
        protected ResourceHandler<T> delegate() { return delegate.get(); }
        @Override public int size() { return delegate().size(); }
        @Override public T getResource(int index) { return delegate().getResource(index); }
        @Override public long getAmountAsLong(int index) { return delegate().getAmountAsLong(index); }
        @Override public int getAmountAsInt(int index) { return delegate().getAmountAsInt(index); }
        @Override public long getCapacityAsLong(int index, T r) { return delegate().getCapacityAsLong(index, r); }
        @Override public int getCapacityAsInt(int index, T r) { return delegate().getCapacityAsInt(index, r); }
        @Override public boolean isValid(int index, T r) { return delegate().isValid(index, r); }
        @Override public int insert(int index, T r, int a, TransactionContext tx) { return delegate().insert(index, r, a, tx); }
        @Override public int extract(int index, T r, int a, TransactionContext tx) { return delegate().extract(index, r, a, tx); }
    }

    public static class ItemAccessResourceHandler<T extends Resource> implements ResourceHandler<T> {
        public ItemAccessResourceHandler(ItemAccess access, int slots) {}
        @Override public int size() { return 0; }
        @Override public T getResource(int index) { return null; }
        @Override public long getAmountAsLong(int index) { return 0; }
        @Override public int getAmountAsInt(int index) { return 0; }
        @Override public long getCapacityAsLong(int index, T r) { return 0; }
        @Override public int getCapacityAsInt(int index, T r) { return 0; }
        @Override public boolean isValid(int index, T r) { return false; }
        @Override public int insert(int index, T r, int a, TransactionContext tx) { return 0; }
        @Override public int extract(int index, T r, int a, TransactionContext tx) { return 0; }
    }

    public static class ItemAccessFluidHandler extends ItemAccessResourceHandler<FluidResource> {
        public ItemAccessFluidHandler(ItemAccess access, Object componentType, int capacity) { super(access, 1); }
    }

    public static class ItemStacksResourceHandler implements ResourceHandler<ItemResource> {
        public ItemStacksResourceHandler(int size) {}
        @Override public int size() { return 0; }
        @Override public ItemResource getResource(int index) { return ItemResource.EMPTY; }
        @Override public long getAmountAsLong(int index) { return 0; }
        @Override public int getAmountAsInt(int index) { return 0; }
        @Override public long getCapacityAsLong(int index, ItemResource r) { return 64; }
        @Override public int getCapacityAsInt(int index, ItemResource r) { return 64; }
        @Override public boolean isValid(int index, ItemResource r) { return true; }
        @Override public int insert(int index, ItemResource r, int a, TransactionContext tx) { return 0; }
        @Override public int extract(int index, ItemResource r, int a, TransactionContext tx) { return 0; }
    }

    public static class FluidStacksResourceHandler implements ResourceHandler<FluidResource> {
        public FluidStacksResourceHandler(int size, int capacity) {}
        @Override public int size() { return 0; }
        @Override public FluidResource getResource(int index) { return FluidResource.EMPTY; }
        @Override public long getAmountAsLong(int index) { return 0; }
        @Override public int getAmountAsInt(int index) { return 0; }
        @Override public long getCapacityAsLong(int index, FluidResource r) { return 0; }
        @Override public int getCapacityAsInt(int index, FluidResource r) { return 0; }
        @Override public boolean isValid(int index, FluidResource r) { return true; }
        @Override public int insert(int index, FluidResource r, int a, TransactionContext tx) { return 0; }
        @Override public int extract(int index, FluidResource r, int a, TransactionContext tx) { return 0; }
    }

    public static class PlayerInventoryWrapper extends VanillaContainerWrapper {
        public PlayerInventoryWrapper(Inventory inv) { super(inv); }
        public static ResourceHandler<ItemResource> of(Inventory inv) { return new PlayerInventoryWrapper(inv); }
        public static PlayerInventoryWrapper of(Player player) { return new PlayerInventoryWrapper(player != null ? player.getInventory() : null); }
        public ResourceHandler<ItemResource> getHandSlot(net.minecraft.world.InteractionHand hand) { return this; }
    }

    public static class VanillaContainerWrapper extends CombinedResourceHandler<ItemResource> {
        public VanillaContainerWrapper(Container container) {}
        public static ResourceHandler<ItemResource> of(Container c) { return new VanillaContainerWrapper(c); }
    }

    public interface ItemAccess {
        ItemResource getResource();
        default int getAmount() { return 0; }
        default int exchange(ItemResource newResource, int amount, TransactionContext tx) { return 0; }
        default ItemAccess oneByOne() { return this; }
        default <T> T getCapability(ItemCapability<T, ?> cap) { return null; }

        static ItemAccess forPlayerInteraction(Player player, net.minecraft.world.InteractionHand hand) {
            ItemStack s = player != null && hand != null ? player.getItemInHand(hand) : ItemStack.EMPTY;
            return forStack(s);
        }

        static ItemAccess forStack(ItemStack stack) {
            ItemResource res = ItemResource.of(stack);
            int amt = stack != null && !stack.isEmpty() ? stack.getCount() : 0;
            return new ItemAccess() {
                @Override public ItemResource getResource() { return res; }
                @Override public int getAmount() { return amt; }
            };
        }

        static ItemAccess forHandlerIndex(ResourceHandler<ItemResource> handler, int index) {
            ItemResource res = handler != null ? handler.getResource(index) : ItemResource.EMPTY;
            int amt = handler != null ? handler.getAmountAsInt(index) : 0;
            return new ItemAccess() {
                @Override public ItemResource getResource() { return res != null ? res : ItemResource.EMPTY; }
                @Override public int getAmount() { return amt; }
            };
        }

        static ItemAccess forPlayerSlot(Player player, int slot) {
            ItemStack s = player != null && slot >= 0 && slot < player.getInventory().getContainerSize()
                    ? player.getInventory().getItem(slot) : ItemStack.EMPTY;
            return forStack(s);
        }
    }

    public record ItemResource(Item item, DataComponentPatch patch) implements Resource {
        public static final ItemResource EMPTY = new ItemResource(net.minecraft.world.item.Items.AIR, DataComponentPatch.EMPTY);
        public static ItemResource of(ItemStack stack) { return stack == null || stack.isEmpty() ? EMPTY : new ItemResource(stack.getItem(), DataComponentPatch.EMPTY); }
        public static ItemResource of(Item item) { return item == null ? EMPTY : new ItemResource(item, DataComponentPatch.EMPTY); }
        public static ItemResource of(net.minecraft.world.level.ItemLike itemLike) { return itemLike == null ? EMPTY : of(itemLike.asItem()); }
        public boolean isEmpty() { return this == EMPTY || item == net.minecraft.world.item.Items.AIR; }
        public Item getItem() { return item; }
        public ItemStack toStack() { return new ItemStack(item); }
        public ItemStack toStack(int count) { return new ItemStack(item, count); }
        public int getMaxStackSize() { return item != null ? item.getDefaultMaxStackSize() : 64; }
        public boolean is(Object other) {
            if (other == item) return true;
            if (other instanceof net.minecraft.world.level.ItemLike il) return il.asItem() == item;
            if (other instanceof ItemResource ir) return ir.item == item;
            if (other instanceof net.minecraft.core.Holder<?> h) return h.isBound() && h.value() == item;
            return false;
        }
        public boolean is(Predicate<Item> pred) { return pred != null && pred.test(item); }
        public boolean matches(ItemStack stack) { return stack != null && !stack.isEmpty() && stack.getItem() == item; }
        public <T> T get(Supplier<? extends net.minecraft.core.component.DataComponentType<? extends T>> type) { return null; }
        public <T> ItemResource with(Supplier<? extends net.minecraft.core.component.DataComponentType<T>> type, T value) { return this; }
        @SuppressWarnings("unchecked")
        public <T> T getOrDefault(net.minecraft.core.component.DataComponentType<? extends T> type, T fallback) {
            return fallback;
        }
        public <T> T getOrDefault(java.util.function.Supplier<? extends net.minecraft.core.component.DataComponentType<? extends T>> type, T fallback) {
            return fallback;
        }
    }

    public record FluidResource(Fluid fluid, DataComponentPatch patch) implements Resource {
        public static final FluidResource EMPTY = new FluidResource(Fluids.EMPTY, DataComponentPatch.EMPTY);
        public static FluidResource of(Fluid fluid) { return fluid == null ? EMPTY : new FluidResource(fluid, DataComponentPatch.EMPTY); }
        public static FluidResource of(FluidStack stack) { return stack == null || stack.isEmpty() ? EMPTY : new FluidResource(stack.getFluid(), DataComponentPatch.EMPTY); }
        public static FluidResource of(net.minecraft.core.Holder<Fluid> holder) { return holder != null && holder.isBound() ? of(holder.value()) : EMPTY; }
        public boolean isEmpty() { return fluid == Fluids.EMPTY; }
        public Fluid getFluid() { return fluid; }
        public boolean is(Fluid other) { return fluid == other; }
        public boolean is(net.minecraft.core.Holder<Fluid> holder) { return holder != null && fluid == holder.value(); }
    }

    public static final class ResourceHandlerUtil {
        private ResourceHandlerUtil() {}
        public static boolean isFull(ResourceHandler<?> h, int index) { return false; }
        public static boolean isEmpty(ResourceHandler<?> h) { return true; }
        public static <T extends Resource> int move(
                ResourceHandler<T> from,
                ResourceHandler<T> to,
                Predicate<T> filter,
                int maxAmount,
                TransactionContext tx
        ) {
            return 0;
        }
        public static <T extends Resource> ResourceStack<T> extractFirst(
                ResourceHandler<T> handler,
                Predicate<T> filter,
                int maxAmount,
                TransactionContext tx
        ) {
            return null;
        }
        public static <T extends Resource> int insertStacking(
                ResourceHandler<T> handler,
                T resource,
                int amount,
                TransactionContext tx
        ) {
            return 0;
        }
    }

    public static final class TransferPreconditions {
        private TransferPreconditions() {}
        public static void checkNonNegative(int v) { if (v < 0) throw new IllegalArgumentException(); }
        public static void checkNonNegative(long v) { if (v < 0) throw new IllegalArgumentException(); }
        public static void checkNonEmptyNonNegative(Resource resource, int amount) { if (amount < 0) throw new IllegalArgumentException(); }
    }

    // ===================== FLUIDS =====================

    public static final class FluidStack {
        public static final FluidStack EMPTY = new FluidStack(Fluids.EMPTY, 0);
        public static final Codec<FluidStack> CODEC = MapCodec.unit(EMPTY).codec();
        private final Fluid fluid;
        private int amount;

        public FluidStack(Fluid fluid, int amount) {
            this.fluid = fluid != null ? fluid : Fluids.EMPTY;
            this.amount = Math.max(0, amount);
        }

        public Fluid getFluid() { return fluid; }
        public int getAmount() { return amount; }
        public void setAmount(int amount) { this.amount = Math.max(0, amount); }
        public boolean isEmpty() { return fluid == Fluids.EMPTY || amount <= 0; }
        public boolean isFluidEqual(FluidStack other) { return other != null && this.fluid == other.fluid; }
        public FluidStack copy() { return new FluidStack(fluid, amount); }
        public FluidStack copyWithAmount(int amt) { return new FluidStack(fluid, amt); }
    }

    public record FluidStackTemplate(net.minecraft.core.Holder<Fluid> fluid, int amount) {
        public static final FluidStackTemplate EMPTY = new FluidStackTemplate((net.minecraft.core.Holder<Fluid>) null, 0);
        public static final Codec<FluidStackTemplate> CODEC = MapCodec.unit(EMPTY).codec();
        public static final StreamCodec<RegistryFriendlyByteBuf, FluidStackTemplate> STREAM_CODEC = StreamCodec.of(
                (buf, val) -> buf.writeVarInt(val != null ? val.amount() : 0),
                buf -> new FluidStackTemplate((net.minecraft.core.Holder<Fluid>) null, buf.readVarInt())
        );

        public FluidStackTemplate(Fluid fluid, int amount) {
            this(fluid != null ? BuiltInRegistries.FLUID.wrapAsHolder(fluid) : null, amount);
        }

        public FluidStackTemplate(net.minecraft.core.Holder<Fluid> fluid) {
            this(fluid, 1000);
        }
    }

    public static class FluidType {
        public static final FluidType EMPTY = new FluidType(Properties.create());
        public static final FluidType WATER = new FluidType(Properties.create().canSwim(true));
        private final Properties properties;
        public FluidType(Properties properties) { this.properties = properties; }
        public Properties properties() { return properties; }

        public static final class Properties {
            public static Properties create() { return new Properties(); }
            public Properties descriptionId(String id) { return this; }
            public Properties sound(SoundAction action, SoundEvent sound) { return this; }
            public Properties density(int d) { return this; }
            public Properties viscosity(int v) { return this; }
            public Properties temperature(int t) { return this; }
            public Properties canSwim(boolean b) { return this; }
            public Properties canDrown(boolean b) { return this; }
            public Properties supportsBoating(boolean b) { return this; }
            public Properties canExtinguish(boolean b) { return this; }
            public Properties fallDistanceModifier(float f) { return this; }
            public Properties motionScale(double scale) { return this; }
            public Properties canHydrate(boolean b) { return this; }
            public Properties canConvertToSource(boolean b) { return this; }
            public Properties canPushEntity(boolean b) { return this; }
            public Properties lightLevel(int l) { return this; }
            public Properties pathType(Object pt) { return this; }
            public Properties adjacentPathType(Object pt) { return this; }
            public Properties pathType(net.minecraft.world.level.pathfinder.PathType pt) { return this; }
            public Properties adjacentPathType(net.minecraft.world.level.pathfinder.PathType pt) { return this; }
        }
    }

    public static abstract class BaseFlowingFluid extends FlowingFluid {
        private final Properties properties;

        protected BaseFlowingFluid(Properties properties) {
            this.properties = properties;
        }

        @Override public Fluid getFlowing() { return properties.flowing.get(); }
        @Override public Fluid getSource() { return properties.still.get(); }
        @Override protected boolean canConvertToSource(ServerLevel level) { return properties.canMultiply; }
        @Override protected void beforeDestroyingBlock(LevelAccessor level, BlockPos pos, BlockState state) {}
        @Override protected int getSlopeFindDistance(LevelReader level) { return properties.slopeFindDistance; }
        @Override protected int getDropOff(LevelReader level) { return properties.levelDecreasePerBlock; }
        @Override public Item getBucket() { return properties.bucket != null ? properties.bucket.get() : net.minecraft.world.item.Items.BUCKET; }
        @Override protected boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid fluid, Direction dir) { return false; }
        @Override public int getTickDelay(LevelReader level) { return properties.tickRate; }
        @Override protected float getExplosionResistance() { return properties.explosionResistance; }
        @Override protected BlockState createLegacyBlock(FluidState state) {
            return properties.block != null && properties.block.get() instanceof LiquidBlock lb
                    ? lb.defaultBlockState()
                    : Blocks.AIR.defaultBlockState();
        }
        @Override public boolean isSame(Fluid fluid) { return fluid == getSource() || fluid == getFlowing(); }

        public static class Source extends BaseFlowingFluid {
            public Source(Properties properties) { super(properties); }
            @Override public int getAmount(FluidState state) { return 8; }
            @Override public boolean isSource(FluidState state) { return true; }
        }

        public static class Flowing extends BaseFlowingFluid {
            public Flowing(Properties properties) { super(properties); }
            @Override
            protected void createFluidStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<Fluid, FluidState> builder) {
                super.createFluidStateDefinition(builder);
                builder.add(LEVEL);
            }
            @Override public int getAmount(FluidState state) { return state.getValue(LEVEL); }
            @Override public boolean isSource(FluidState state) { return false; }
        }

        public static class Properties {
            final Supplier<? extends Fluid> still;
            final Supplier<? extends Fluid> flowing;
            Supplier<? extends Item> bucket;
            Supplier<? extends LiquidBlock> block;
            boolean canMultiply;
            int slopeFindDistance = 4;
            int levelDecreasePerBlock = 1;
            int tickRate = 5;
            float explosionResistance = 100.0F;

            public Properties(Supplier<? extends FluidType> fluidType, Supplier<? extends Fluid> still, Supplier<? extends Fluid> flowing) {
                this.still = still;
                this.flowing = flowing;
            }

            public Properties bucket(Supplier<? extends Item> bucket) { this.bucket = bucket; return this; }
            public Properties block(Supplier<? extends LiquidBlock> block) { this.block = block; return this; }
            public Properties explosionResistance(float r) { this.explosionResistance = r; return this; }
            public Properties levelDecreasePerBlock(int d) { this.levelDecreasePerBlock = d; return this; }
            public Properties slopeFindDistance(int d) { this.slopeFindDistance = d; return this; }
            public Properties tickRate(int r) { this.tickRate = r; return this; }
            public Properties canMultiply() { this.canMultiply = true; return this; }
        }
    }

    public static final class FluidInteractionRegistry {
        @FunctionalInterface public interface HasFluidInteraction { boolean test(LevelReader l, BlockPos cur, BlockPos rel, FluidState state); }
        public record InteractionInformation(HasFluidInteraction predicate, Object interaction) {
            public InteractionInformation(FluidType type, Object interaction) { this((l, c, r, s) -> false, interaction); }
            public InteractionInformation(Predicate<FluidState> statePred, Object interaction) { this((l, c, r, s) -> statePred.test(s), interaction); }
        }
        public static void addInteraction(FluidType source, InteractionInformation info) {}
    }

    public static final class SimpleFluidContent {
        public static final SimpleFluidContent EMPTY = new SimpleFluidContent(null);
        public static final Codec<SimpleFluidContent> CODEC = MapCodec.unit(EMPTY).codec();
        public static final StreamCodec<RegistryFriendlyByteBuf, SimpleFluidContent> STREAM_CODEC = StreamCodec.unit(EMPTY);

        private final FluidStack stack;

        private SimpleFluidContent(FluidStack stack) {
            this.stack = stack;
        }

        public static SimpleFluidContent copyOf(FluidStack stack) {
            return stack == null || stack.isEmpty() ? EMPTY : new SimpleFluidContent(stack.copy());
        }

        public FluidStack copy() {
            return stack != null ? stack.copy() : FluidStack.EMPTY;
        }

        public boolean isEmpty() {
            return stack == null || stack.isEmpty();
        }

        public int getAmount() {
            return stack != null ? stack.getAmount() : 0;
        }

        public Fluid getFluid() {
            return stack != null ? stack.getFluid() : Fluids.EMPTY;
        }
    }

    public record InFluidPredicate(Object fluids) {}

    public static final class FluidUtil {
        private FluidUtil() {}
        public static FluidStack getFirstStackContained(ItemStack stack) { return FluidStack.EMPTY; }
        public static Optional<FluidStack> getFluidContained(ItemStack stack) { return Optional.empty(); }
        public static LazyOptional<IFluidHandlerItem> getFluidHandler(ItemStack stack) { return LazyOptional.empty(); }
    }

    // ===================== REGISTRIES, TAGS, COMMON HOOKS =====================

    public static final class NeoForgeRegistries {
        private NeoForgeRegistries() {}

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static <T> Registry<T> createStubRegistry(ResourceKey<? extends Registry<T>> key) {
            return new net.minecraft.core.MappedRegistry<>((ResourceKey) key, com.mojang.serialization.Lifecycle.stable());
        }

        public static final class Keys {
            private Keys() {}
            public static final ResourceKey<Registry<FluidType>> FLUID_TYPES = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("neoforge", "fluid_type"));
            public static final ResourceKey<Registry<AttachmentType<?>>> ATTACHMENT_TYPES = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("neoforge", "attachment_types"));
            public static final ResourceKey<Registry<Object>> GLOBAL_LOOT_MODIFIER_SERIALIZERS = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("neoforge", "global_loot_modifier_serializers"));
            public static final ResourceKey<Registry<Object>> BIOME_MODIFIERS = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("neoforge", "biome_modifier"));
            public static final ResourceKey<Registry<Object>> BIOME_MODIFIER_SERIALIZERS = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("neoforge", "biome_modifier_serializers"));
            public static final ResourceKey<Registry<Object>> ENTITY_DATA_SERIALIZERS = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("neoforge", "entity_data_serializers"));
            public static final ResourceKey<Registry<Object>> INGREDIENT_TYPES = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("neoforge", "ingredient_type"));
            public static final ResourceKey<Registry<Object>> CONDITION_CODECS = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("neoforge", "condition_codecs"));
            public static final ResourceKey<Registry<Object>> STRUCTURE_MODIFIER_SERIALIZERS = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("neoforge", "structure_modifier_serializers"));
            public static final ResourceKey<Registry<Object>> HOLDER_SET_TYPES = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("neoforge", "holder_set_types"));
        }

        public static final Registry<?> ENTITY_DATA_SERIALIZERS = createStubRegistry(Keys.ENTITY_DATA_SERIALIZERS);
        public static final Registry<?> ATTACHMENT_TYPES = createStubRegistry(Keys.ATTACHMENT_TYPES);
        public static final Registry<?> FLUID_TYPES = createStubRegistry(Keys.FLUID_TYPES);
        public static final Registry<?> BIOME_MODIFIER_SERIALIZERS = createStubRegistry(Keys.BIOME_MODIFIER_SERIALIZERS);
        public static final Registry<?> STRUCTURE_MODIFIER_SERIALIZERS = createStubRegistry(Keys.STRUCTURE_MODIFIER_SERIALIZERS);
        public static final Registry<?> GLOBAL_LOOT_MODIFIER_SERIALIZERS = createStubRegistry(Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS);
        public static final Registry<?> INGREDIENT_TYPES = createStubRegistry(Keys.INGREDIENT_TYPES);
        public static final Registry<?> CONDITION_CODECS = createStubRegistry(Keys.CONDITION_CODECS);
        public static final Registry<?> HOLDER_SET_TYPES = createStubRegistry(Keys.HOLDER_SET_TYPES);
    }

    public static final class RegistryManager {
        private RegistryManager() {}
        @SuppressWarnings("unchecked")
        public static <R, T> DataMapType<R, T> getDataMap(ResourceKey<? extends Registry<R>> registry, Identifier id) {
            return DataMapType.<R, T>builder(id, (ResourceKey<Registry<R>>) registry, null).build();
        }
    }

    public static final class DataMapType<R, T> {
        private final Identifier id;
        private DataMapType(Identifier id) { this.id = id; }
        public Identifier id() { return id; }
        public static <R, T> Builder<R, T> builder(Identifier id, ResourceKey<Registry<R>> registryKey, Codec<T> codec) {
            return new Builder<>(id);
        }
        public static final class Builder<R, T> {
            private final Identifier id;
            private Builder(Identifier id) { this.id = id; }
            public Builder<R, T> synced(Codec<T> networkCodec, boolean mandatory) { return this; }
            public DataMapType<R, T> build() { return new DataMapType<>(id); }
        }
    }

    public static final class NeoForgeDataMaps {
        private NeoForgeDataMaps() {}
        public static final DataMapType<Item, Object> COMPOSTABLES = DataMapType.builder(Identifier.withDefaultNamespace("compostables"), Registries.ITEM, null).build();
        public static final DataMapType<Block, Object> STRIPPABLES = DataMapType.builder(Identifier.withDefaultNamespace("strippables"), Registries.BLOCK, null).build();
        public static final DataMapType<Item, Object> FURNACE_FUELS = DataMapType.builder(Identifier.withDefaultNamespace("furnace_fuels"), Registries.ITEM, null).build();
    }

    public static final class Tags {
        private Tags() {}
        private static final ConcurrentHashMap<String, TagKey<?>> DYNAMIC_TAGS = new ConcurrentHashMap<>();
        private static TagKey<Block> block(String path) { return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("c", path)); }
        private static TagKey<Item> item(String path) { return TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", path)); }

        /** Dynamically resolves any {@code Tags$Blocks / Items / Biomes / EntityTypes / Enchantments} field. */
        public static TagKey<?> resolveTag(String ownerInternalName, String fieldName) {
            String key = ownerInternalName + "#" + fieldName;
            return DYNAMIC_TAGS.computeIfAbsent(key, ignored -> {
                String path = fieldName != null ? fieldName.toLowerCase(java.util.Locale.ROOT) : "unknown";
                if (path.startsWith("is_")) {
                    // keep c:is_snowy / c:is_forest etc.
                }
                Identifier id = Identifier.fromNamespaceAndPath("c", path);
                if (ownerInternalName != null && ownerInternalName.endsWith("$Blocks")) {
                    return TagKey.create(Registries.BLOCK, id);
                }
                if (ownerInternalName != null && ownerInternalName.endsWith("$Items")) {
                    return TagKey.create(Registries.ITEM, id);
                }
                if (ownerInternalName != null && ownerInternalName.endsWith("$Biomes")) {
                    return TagKey.create(Registries.BIOME, id);
                }
                if (ownerInternalName != null && ownerInternalName.endsWith("$EntityTypes")) {
                    return TagKey.create(Registries.ENTITY_TYPE, id);
                }
                return TagKey.create(Registries.ENCHANTMENT, id);
            });
        }

        public static final class Blocks {
            public static final TagKey<Block> ORES = block("ores");
            public static final TagKey<Block> ORE_RATES_SINGULAR = block("ore_rates/singular");
            public static final TagKey<Block> STORAGE_BLOCKS = block("storage_blocks");
            public static final TagKey<Block> STONES = block("stones");
            public static final TagKey<Block> CHESTS = block("chests");
            public static final TagKey<Block> CHESTS_WOODEN = block("chests/wooden");
            public static final TagKey<Block> FENCE_GATES = block("fence_gates");
            public static final TagKey<Block> FENCES = block("fences");
            public static final TagKey<Block> NEEDS_NETHERITE_TOOL = block("needs_netherite_tool");
            public static final TagKey<Block> GLASS_BLOCKS = block("glass_blocks");
            public static final TagKey<Block> GLASS_PANES = block("glass_panes");
        }

        public static final class Items {
            public static final TagKey<Item> TOOLS = item("tools");
            public static final TagKey<Item> TOOLS_WRENCH = item("tools/wrench");
            public static final TagKey<Item> TOOLS_SHEAR = item("tools/shear");
            public static final TagKey<Item> TOOLS_SHIELD = item("tools/shield");
            public static final TagKey<Item> TOOLS_BOW = item("tools/bow");
            public static final TagKey<Item> TOOLS_CROSSBOW = item("tools/crossbow");
            public static final TagKey<Item> TOOLS_FISHING_ROD = item("tools/fishing_rod");
            public static final TagKey<Item> MELEE_WEAPON_TOOLS = item("tools/melee_weapon");
            public static final TagKey<Item> RANGED_WEAPON_TOOLS = item("tools/ranged_weapon");
            public static final TagKey<Item> ARMORS = item("armors");
            public static final TagKey<Item> ARMORS_HUMANOID = item("armors/humanoid");
            public static final TagKey<Item> BUCKETS_EMPTY = item("buckets/empty");
            public static final TagKey<Item> COBBLESTONES = item("cobblestones");
            public static final TagKey<Item> FEATHERS = item("feathers");
            public static final TagKey<Item> GEMS = item("gems");
            public static final TagKey<Item> GEMS_DIAMOND = item("gems/diamond");
            public static final TagKey<Item> GLASS_BLOCKS = item("glass_blocks");
            public static final TagKey<Item> GLASS_PANES = item("glass_panes");
            public static final TagKey<Item> INGOTS = item("ingots");
            public static final TagKey<Item> INGOTS_COPPER = item("ingots/copper");
            public static final TagKey<Item> INGOTS_IRON = item("ingots/iron");
            public static final TagKey<Item> INGOTS_GOLD = item("ingots/gold");
            public static final TagKey<Item> INGOTS_NETHERITE = item("ingots/netherite");
            public static final TagKey<Item> NUGGETS_COPPER = item("nuggets/copper");
            public static final TagKey<Item> NUGGETS_GOLD = item("nuggets/gold");
            public static final TagKey<Item> NUGGETS_IRON = item("nuggets/iron");
            public static final TagKey<Item> OBSIDIANS = item("obsidians");
            public static final TagKey<Item> ORES = item("ores");
            public static final TagKey<Item> ORE_RATES_SINGULAR = item("ore_rates/singular");
            public static final TagKey<Item> RAW_MATERIALS = item("raw_materials");
            public static final TagKey<Item> DUSTS = item("dusts");
            public static final TagKey<Item> DUSTS_REDSTONE = item("dusts/redstone");
            public static final TagKey<Item> DYES = item("dyes");
            public static final TagKey<Item> FOODS_BREAD = item("foods/bread");
            public static final TagKey<Item> FOODS_GOLDEN = item("foods/golden");
            public static final TagKey<Item> FOODS_RAW_MEAT = item("foods/raw_meat");
            public static final TagKey<Item> FOODS_COOKED_MEAT = item("foods/cooked_meat");
            public static final TagKey<Item> LEATHER = item("leathers");
            public static final TagKey<Item> LEATHERS = item("leathers");
            public static final TagKey<Item> MUSHROOMS = item("mushrooms");
            public static final TagKey<Item> STONES = item("stones");
            public static final TagKey<Item> STORAGE_BLOCKS_COAL = item("storage_blocks/coal");
            public static final TagKey<Item> STORAGE_BLOCKS_COPPER = item("storage_blocks/copper");
            public static final TagKey<Item> STORAGE_BLOCKS_DIAMOND = item("storage_blocks/diamond");
            public static final TagKey<Item> STORAGE_BLOCKS_GOLD = item("storage_blocks/gold");
            public static final TagKey<Item> STORAGE_BLOCKS_IRON = item("storage_blocks/iron");
            public static final TagKey<Item> STRINGS = item("strings");
            public static final TagKey<Item> RODS_WOODEN = item("rods/wooden");
            public static final TagKey<Item> MUSIC_DISCS = ItemTags.CREEPER_DROP_MUSIC_DISCS;
        }

        public static final class Biomes {
            private static TagKey<Biome> biome(String p) { return TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("c", p)); }
            public static final TagKey<Biome> IS_DENSE_VEGETATION_OVERWORLD = biome("is_dense_vegetation/overworld");
            public static final TagKey<Biome> IS_DESERT = biome("is_desert");
            public static final TagKey<Biome> IS_FOREST = biome("is_forest");
            public static final TagKey<Biome> IS_MAGICAL = biome("is_magical");
            public static final TagKey<Biome> IS_MUSHROOM = biome("is_mushroom");
            public static final TagKey<Biome> IS_PLAINS = biome("is_plains");
            public static final TagKey<Biome> IS_PLATEAU = biome("is_plateau");
            public static final TagKey<Biome> IS_MOUNTAIN = biome("is_mountain");
            public static final TagKey<Biome> IS_RARE = biome("is_rare");
            public static final TagKey<Biome> IS_SPOOKY = biome("is_spooky");
            public static final TagKey<Biome> IS_SWAMP = biome("is_swamp");
            public static final TagKey<Biome> IS_UNDERGROUND = biome("is_underground");
            public static final TagKey<Biome> IS_WASTELAND = biome("is_wasteland");
            public static final TagKey<Biome> IS_COLD_OVERWORLD = biome("is_cold/overworld");
            public static final TagKey<Biome> IS_HOT_OVERWORLD = biome("is_hot/overworld");
            public static final TagKey<Biome> IS_OVERWORLD = biome("is_overworld");
            public static final TagKey<Biome> IS_NETHER = biome("is_nether");
            public static final TagKey<Biome> IS_END = biome("is_end");
            public static final TagKey<Biome> NO_DEFAULT_MONSTERS = biome("no_default_monsters");
        }

        public static final class EntityTypes {
            private static TagKey<EntityType<?>> ent(String p) { return TagKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath("c", p)); }
            public static final TagKey<EntityType<?>> BOSSES = ent("bosses");
            public static final TagKey<EntityType<?>> CAPTURING_NOT_SUPPORTED = ent("capturing_not_supported");
            public static final TagKey<EntityType<?>> TELEPORTING_NOT_SUPPORTED = ent("teleporting_not_supported");
        }

        public static final class Enchantments {
            public static final TagKey<Enchantment> WEAPON_DAMAGE_ENHANCEMENTS =
                    TagKey.create(Registries.ENCHANTMENT, Identifier.fromNamespaceAndPath("c", "weapon_damage_enhancements"));
        }
    }

    public static final class NeoForgeStreamCodecs {
        private NeoForgeStreamCodecs() {}
        public static final StreamCodec<io.netty.buffer.ByteBuf, net.minecraft.world.level.ChunkPos> CHUNK_POS =
                net.minecraft.world.level.ChunkPos.STREAM_CODEC;
        public static <B, V> StreamCodec<B, V> unit(V value) { return StreamCodec.unit(value); }
        public static <B extends RegistryFriendlyByteBuf, V extends Enum<V>> StreamCodec<B, V> enumCodec(Class<V> cls) {
            return new StreamCodec<>() {
                @Override public V decode(B buf) {
                    V[] constants = cls.getEnumConstants();
                    int idx = buf.readVarInt();
                    return constants != null && idx >= 0 && idx < constants.length ? constants[idx] : null;
                }
                @Override public void encode(B buf, V val) {
                    buf.writeVarInt(val != null ? val.ordinal() : 0);
                }
            };
        }

        public static <B, C, T1, T2, T3, T4, T5, T6, T7> StreamCodec<B, C> composite(
                StreamCodec<? super B, T1> codec1, Function<C, T1> from1,
                StreamCodec<? super B, T2> codec2, Function<C, T2> from2,
                StreamCodec<? super B, T3> codec3, Function<C, T3> from3,
                StreamCodec<? super B, T4> codec4, Function<C, T4> from4,
                StreamCodec<? super B, T5> codec5, Function<C, T5> from5,
                StreamCodec<? super B, T6> codec6, Function<C, T6> from6,
                StreamCodec<? super B, T7> codec7, Function<C, T7> from7,
                com.mojang.datafixers.util.Function7<T1, T2, T3, T4, T5, T6, T7, C> to
        ) {
            return new StreamCodec<>() {
                @Override public C decode(B buf) {
                    return to.apply(
                            codec1.decode(buf), codec2.decode(buf), codec3.decode(buf),
                            codec4.decode(buf), codec5.decode(buf), codec6.decode(buf),
                            codec7.decode(buf)
                    );
                }
                @Override public void encode(B buf, C val) {
                    codec1.encode(buf, from1.apply(val));
                    codec2.encode(buf, from2.apply(val));
                    codec3.encode(buf, from3.apply(val));
                    codec4.encode(buf, from4.apply(val));
                    codec5.encode(buf, from5.apply(val));
                    codec6.encode(buf, from6.apply(val));
                    codec7.encode(buf, from7.apply(val));
                }
            };
        }

        public static <B, C, T1, T2, T3, T4, T5, T6, T7, T8> StreamCodec<B, C> composite(
                StreamCodec<? super B, T1> codec1, Function<C, T1> from1,
                StreamCodec<? super B, T2> codec2, Function<C, T2> from2,
                StreamCodec<? super B, T3> codec3, Function<C, T3> from3,
                StreamCodec<? super B, T4> codec4, Function<C, T4> from4,
                StreamCodec<? super B, T5> codec5, Function<C, T5> from5,
                StreamCodec<? super B, T6> codec6, Function<C, T6> from6,
                StreamCodec<? super B, T7> codec7, Function<C, T7> from7,
                StreamCodec<? super B, T8> codec8, Function<C, T8> from8,
                com.mojang.datafixers.util.Function8<T1, T2, T3, T4, T5, T6, T7, T8, C> to
        ) {
            return new StreamCodec<>() {
                @Override public C decode(B buf) {
                    return to.apply(
                            codec1.decode(buf), codec2.decode(buf), codec3.decode(buf),
                            codec4.decode(buf), codec5.decode(buf), codec6.decode(buf),
                            codec7.decode(buf), codec8.decode(buf)
                    );
                }
                @Override public void encode(B buf, C val) {
                    codec1.encode(buf, from1.apply(val));
                    codec2.encode(buf, from2.apply(val));
                    codec3.encode(buf, from3.apply(val));
                    codec4.encode(buf, from4.apply(val));
                    codec5.encode(buf, from5.apply(val));
                    codec6.encode(buf, from6.apply(val));
                    codec7.encode(buf, from7.apply(val));
                    codec8.encode(buf, from8.apply(val));
                }
            };
        }
    }

    @FunctionalInterface
    public interface IContainerFactory<T extends AbstractContainerMenu> {
        T create(int windowId, Inventory inv, RegistryFriendlyByteBuf extraData);
    }

    public interface IMenuTypeExtensionHelper {
        static <T extends AbstractContainerMenu> MenuType<T> create(IContainerFactory<T> factory) {
            return new MenuType<>(
                    (syncId, inv) -> factory != null ? factory.create(syncId, inv, null) : null,
                    net.minecraft.world.flag.FeatureFlags.VANILLA_SET
            );
        }
    }

    public record ItemAbility(String name) {
        private static final Map<String, ItemAbility> CACHE = new ConcurrentHashMap<>();
        public static ItemAbility get(String name) { return CACHE.computeIfAbsent(name, ItemAbility::new); }
    }

    public static final class ItemAbilities {
        private ItemAbilities() {}
        public static final ItemAbility AXE_DIG = ItemAbility.get("axe_dig");
        public static final ItemAbility AXE_STRIP = ItemAbility.get("axe_strip");
        public static final ItemAbility AXE_SCRAPE = ItemAbility.get("axe_scrape");
        public static final ItemAbility AXE_WAX_OFF = ItemAbility.get("axe_wax_off");
        public static final ItemAbility PICKAXE_DIG = ItemAbility.get("pickaxe_dig");
        public static final ItemAbility SHOVEL_DIG = ItemAbility.get("shovel_dig");
        public static final ItemAbility SHOVEL_FLATTEN = ItemAbility.get("shovel_flatten");
        public static final ItemAbility HOE_DIG = ItemAbility.get("hoe_dig");
        public static final ItemAbility HOE_TILL = ItemAbility.get("hoe_till");
        public static final ItemAbility SWORD_DIG = ItemAbility.get("sword_dig");
        public static final ItemAbility SWORD_SWEEP = ItemAbility.get("sword_sweep");
        public static final ItemAbility SHIELD_BLOCK = ItemAbility.get("shield_block");
        public static final ItemAbility SHEARS_DIG = ItemAbility.get("shears_dig");
        public static final ItemAbility FIRESTARTER_LIGHT = ItemAbility.get("firestarter_light");
        public static final Set<ItemAbility> DEFAULT_AXE_ACTIONS = Set.of(AXE_DIG, AXE_STRIP, AXE_SCRAPE, AXE_WAX_OFF);
        public static final Set<ItemAbility> DEFAULT_PICKAXE_ACTIONS = Set.of(PICKAXE_DIG);
        public static final Set<ItemAbility> DEFAULT_SHOVEL_ACTIONS = Set.of(SHOVEL_DIG, SHOVEL_FLATTEN);
        public static final Set<ItemAbility> DEFAULT_HOE_ACTIONS = Set.of(HOE_DIG, HOE_TILL);
        public static final Set<ItemAbility> DEFAULT_SWORD_ACTIONS = Set.of(SWORD_DIG, SWORD_SWEEP);
    }

    public record SoundAction(String name) {
        private static final Map<String, SoundAction> CACHE = new ConcurrentHashMap<>();
        public static SoundAction get(String name) { return CACHE.computeIfAbsent(name, SoundAction::new); }
    }

    public static final class SoundActions {
        private SoundActions() {}
        public static final SoundAction BUCKET_FILL = SoundAction.get("bucket_fill");
        public static final SoundAction BUCKET_EMPTY = SoundAction.get("bucket_empty");
        public static final SoundAction FLUID_VAPORIZE = SoundAction.get("fluid_vaporize");
    }

    public static class SimpleTier implements LegacyToolAndArmorItems.LegacyTier {
        private final TagKey<Block> incorrect;
        private final int uses;
        private final float speed;
        private final float attackDamageBonus;
        private final int enchantmentValue;
        private final Supplier<Ingredient> repairIngredient;

        public SimpleTier(
                int level,
                int uses,
                float speed,
                float attackDamageBonus,
                int enchantmentValue,
                TagKey<Block> incorrectBlocksForDrops,
                Supplier<Ingredient> repairIngredient
        ) {
            this(incorrectBlocksForDrops, uses, speed, attackDamageBonus, enchantmentValue, repairIngredient);
        }

        public SimpleTier(
                TagKey<Block> incorrectBlocksForDrops,
                int uses,
                float speed,
                float attackDamageBonus,
                int enchantmentValue,
                Supplier<Ingredient> repairIngredient
        ) {
            this.incorrect = incorrectBlocksForDrops;
            this.uses = uses;
            this.speed = speed;
            this.attackDamageBonus = attackDamageBonus;
            this.enchantmentValue = enchantmentValue;
            this.repairIngredient = repairIngredient;
        }

        @Override public int getUses() { return uses; }
        @Override public float getSpeed() { return speed; }
        @Override public float getAttackDamageBonus() { return attackDamageBonus; }
        @Override public TagKey<Block> getIncorrectBlocksForDrops() { return incorrect; }
        @Override public int getEnchantmentValue() { return enchantmentValue; }
        @Override public Ingredient getRepairIngredient() { return repairIngredient != null ? repairIngredient.get() : null; }
    }

    public static class DeferredSpawnEggItem extends io.github.mcbridge.shim.mc.LegacyToolAndArmorItems.LegacySpawnEggItem {
        public DeferredSpawnEggItem(Supplier<? extends EntityType<?>> type, int backgroundColor, int highlightColor, Properties props) {
            super(type, backgroundColor, highlightColor, props);
        }
    }

    public static abstract class PartEntity<T extends Entity>
            extends io.github.mcbridge.shim.mc.LegacyEntityBridge.LegacyEntity {
        private final T parentMob;

        public PartEntity(T parent) {
            super(parent.getType(), parent.level());
            this.parentMob = parent;
        }

        public T getParent() {
            return parentMob;
        }
    }

    public interface PieceBeardifierModifier {
        net.minecraft.world.level.levelgen.structure.BoundingBox getBeardifierBox();

        default net.minecraft.world.level.levelgen.structure.TerrainAdjustment getTerrainAdjustment() {
            return net.minecraft.world.level.levelgen.structure.TerrainAdjustment.NONE;
        }

        default int getGroundLevelDelta() {
            return 0;
        }
    }

    public static final class CommonHooks {
        private CommonHooks() {}
        public static boolean isCorrectToolForDrops(BlockState state, Player player) { return player != null && player.hasCorrectToolForDrops(state); }
        public static float getExplosionBlockDamage(Object explosion, Object reader, Object pos) { return 0F; }
        public static boolean canEntityDestroy(
                net.minecraft.world.level.Level level,
                net.minecraft.core.BlockPos pos,
                net.minecraft.world.entity.LivingEntity entity
        ) {
            if (level == null || pos == null) {
                return false;
            }
            BlockState state = level.getBlockState(pos);
            return state != null && state.getDestroySpeed(level, pos) >= 0.0F;
        }
        public static void setCraftingPlayer(Player player) {}
        public static LegacyGameplayEventsBridge.LivingKnockBackEvent onLivingKnockBack(
                net.minecraft.world.entity.LivingEntity target,
                float strength,
                double ratioX,
                double ratioZ
        ) {
            return new LegacyGameplayEventsBridge.LivingKnockBackEvent(target, strength, ratioX, ratioZ);
        }

        public static ItemStack getProjectile(
                net.minecraft.world.entity.LivingEntity entity,
                ItemStack shootable,
                ItemStack projectileStack
        ) {
            return projectileStack != null ? projectileStack : ItemStack.EMPTY;
        }

        public static int getLootingLevel(
                Entity target,
                Entity killer,
                net.minecraft.world.damagesource.DamageSource cause
        ) {
            return 0;
        }

        public static boolean onLivingDrops(
                net.minecraft.world.entity.LivingEntity entity,
                net.minecraft.world.damagesource.DamageSource source,
                Collection<?> drops,
                int lootingLevel,
                boolean recentlyHit
        ) {
            return false;
        }

        public static void onLivingJump(net.minecraft.world.entity.LivingEntity entity) {}

        public static void validateComponent(Object component) {}

        public static net.minecraft.world.InteractionResult onInteractEntityAt(
                Player player,
                Entity target,
                net.minecraft.world.phys.Vec3 vec,
                net.minecraft.world.InteractionHand hand
        ) {
            return null;
        }

        public static boolean onPlayerAttackTarget(Player player, Entity target) {
            return true;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public static <T> net.minecraft.core.HolderLookup.RegistryLookup<T> resolveLookup(ResourceKey<? extends Registry<T>> key) {
            if (key == null) {
                return null;
            }
            try {
                Registry<?> root = BuiltInRegistries.REGISTRY;
                if (root != null) {
                    Object found = root.getValue(key.identifier());
                    if (found instanceof net.minecraft.core.HolderLookup.RegistryLookup<?> rl) {
                        return (net.minecraft.core.HolderLookup.RegistryLookup<T>) rl;
                    }
                }
            } catch (Throwable ignored) {
            }
            Registry<?> custom = LegacyModBusEventsBridge.RegistryBuilder.customRegistry(key);
            if (custom instanceof net.minecraft.core.HolderLookup.RegistryLookup<?> rl) {
                return (net.minecraft.core.HolderLookup.RegistryLookup<T>) rl;
            }
            return null;
        }

        public static boolean onLivingDeath(
                net.minecraft.world.entity.LivingEntity entity,
                net.minecraft.world.damagesource.DamageSource source
        ) {
            return false;
        }

        public static boolean canCropGrow(
                net.minecraft.world.level.Level level,
                BlockPos pos,
                BlockState state,
                boolean def
        ) {
            return def;
        }

        public static void fireCropGrowPost(
                net.minecraft.world.level.Level level,
                BlockPos pos,
                BlockState state
        ) {}
    }

    public static final class NeoForgeMod {
        private NeoForgeMod() {}
        public static final LegacyDeferredRegisterBridge.DeferredHolder<FluidType, FluidType> EMPTY_TYPE =
                LegacyDeferredRegisterBridge.DeferredHolder.createBound(NeoForgeRegistries.Keys.FLUID_TYPES, Identifier.fromNamespaceAndPath("neoforge", "empty"), new FluidType(FluidType.Properties.create()));
        public static final LegacyDeferredRegisterBridge.DeferredHolder<FluidType, FluidType> WATER_TYPE =
                LegacyDeferredRegisterBridge.DeferredHolder.createBound(NeoForgeRegistries.Keys.FLUID_TYPES, Identifier.withDefaultNamespace("water"), new FluidType(FluidType.Properties.create()));
        public static final LegacyDeferredRegisterBridge.DeferredHolder<FluidType, FluidType> LAVA_TYPE =
                LegacyDeferredRegisterBridge.DeferredHolder.createBound(NeoForgeRegistries.Keys.FLUID_TYPES, Identifier.withDefaultNamespace("lava"), new FluidType(FluidType.Properties.create()));
        public static final LegacyDeferredRegisterBridge.DeferredHolder<FluidType, FluidType> MILK_TYPE =
                LegacyDeferredRegisterBridge.DeferredHolder.createBound(NeoForgeRegistries.Keys.FLUID_TYPES, Identifier.fromNamespaceAndPath("neoforge", "milk"), new FluidType(FluidType.Properties.create()));
        public static final net.minecraft.core.Holder<FluidType> WATER_TYPE_HOLDER = WATER_TYPE;
        public static final net.minecraft.core.Holder<FluidType> LAVA_TYPE_HOLDER = LAVA_TYPE;
        public static final net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> CREATIVE_FLIGHT =
                net.minecraft.world.entity.ai.attributes.Attributes.FLYING_SPEED;
        public static final LegacyDeferredRegisterBridge.DeferredHolder<net.minecraft.world.entity.ai.attributes.Attribute, net.minecraft.world.entity.ai.attributes.Attribute> SWIM_SPEED =
                LegacyDeferredRegisterBridge.DeferredHolder.createBound(
                        net.minecraft.core.registries.Registries.ATTRIBUTE,
                        Identifier.withDefaultNamespace("water_movement_efficiency"),
                        net.minecraft.world.entity.ai.attributes.Attributes.WATER_MOVEMENT_EFFICIENCY.value()
                );
        public static boolean isInVanillaState() { return false; }
        public static void enableMilkFluid() {}
    }

    public enum LogicalSide {
        CLIENT, SERVER;
        public boolean isClient() { return this == CLIENT; }
        public boolean isServer() { return this == SERVER; }
    }

    public static final class EffectiveSide {
        private EffectiveSide() {}
        public static LogicalSide get() {
            return FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT ? LogicalSide.CLIENT : LogicalSide.SERVER;
        }
    }

    public enum TriState {
        TRUE, FALSE, DEFAULT;
        public boolean isTrue() { return this == TRUE; }
        public boolean isFalse() { return this == FALSE; }
        public boolean isDefault() { return this == DEFAULT; }
    }

    public interface Lazy<T> extends Supplier<T> {
        static <T> Lazy<T> of(Supplier<T> supplier) {
            return new Lazy<>() {
                private volatile T value;
                private volatile boolean computed;
                @Override public T get() {
                    if (!computed) {
                        synchronized (this) {
                            if (!computed) {
                                value = supplier.get();
                                computed = true;
                            }
                        }
                    }
                    return value;
                }
            };
        }
        default void invalidate() {}
    }

    public static <T> Lazy<T> lazyOf(Supplier<T> supplier) {
        return Lazy.of(supplier);
    }

    public static <T> T lazyGet(Lazy<T> lazy) {
        return lazy != null ? lazy.get() : null;
    }

    public static final class ObfuscationReflectionHelper {
        private ObfuscationReflectionHelper() {}
        @SuppressWarnings("unchecked")
        public static <T, E> T getPrivateValue(Class<? super E> cls, E instance, String fieldName) {
            try {
                Field f = cls.getDeclaredField(fieldName);
                f.setAccessible(true);
                return (T) f.get(instance);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        public static <T, E> void setPrivateValue(Class<? super T> cls, T instance, E value, String fieldName) {
            try {
                Field f = cls.getDeclaredField(fieldName);
                f.setAccessible(true);
                f.set(instance, value);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        public static Method findMethod(Class<?> cls, String name, Class<?>... params) {
            try {
                Method m = cls.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        public static Field findField(Class<?> cls, String name) {
            try {
                Field f = cls.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    public interface IExtensibleEnum {}

    public static final class EnumProxy<T extends Enum<T>> {
        private final Class<T> enumClass;
        private T resolved;

        public EnumProxy(Class<T> enumClass, Object... args) {
            this.enumClass = enumClass;
            T[] values = enumClass != null ? enumClass.getEnumConstants() : null;
            this.resolved = values != null && values.length > 0 ? values[0] : null;
        }

        public T getValue() {
            return resolved;
        }
    }

    public interface IItemExtension {}
    public interface IOwnedSpawner {}
    public interface IEntityWithComplexSpawn {
        default void writeSpawnData(RegistryFriendlyByteBuf buffer) {}
        default void readSpawnData(RegistryFriendlyByteBuf additionalData) {}
    }
    public interface TooltipAppender {}
    public interface TranslatableEnum {
        net.minecraft.network.chat.Component getTranslatedName();
    }

    public static class LootModifier {
        public static final com.mojang.serialization.Codec<net.minecraft.world.level.storage.loot.predicates.LootItemCondition[]> LOOT_CONDITIONS_CODEC =
                net.minecraft.world.level.storage.loot.predicates.LootItemCondition.DIRECT_CODEC
                        .listOf()
                        .xmap(
                                list -> list.toArray(new net.minecraft.world.level.storage.loot.predicates.LootItemCondition[0]),
                                java.util.Arrays::asList
                        );
        protected final net.minecraft.world.level.storage.loot.predicates.LootItemCondition[] conditions;
        protected final int priority;

        protected LootModifier(net.minecraft.world.level.storage.loot.predicates.LootItemCondition[] conditions) {
            this(conditions, 0);
        }

        protected LootModifier(net.minecraft.world.level.storage.loot.predicates.LootItemCondition[] conditions, int priority) {
            this.conditions = conditions != null
                    ? conditions
                    : new net.minecraft.world.level.storage.loot.predicates.LootItemCondition[0];
            this.priority = priority;
        }

        public static <T extends LootModifier> com.mojang.datafixers.Products.P2<
                com.mojang.serialization.codecs.RecordCodecBuilder.Mu<T>,
                net.minecraft.world.level.storage.loot.predicates.LootItemCondition[],
                Integer> codecStart(
                com.mojang.serialization.codecs.RecordCodecBuilder.Instance<T> instance
        ) {
            return instance.group(
                    MapCodec.unit(new net.minecraft.world.level.storage.loot.predicates.LootItemCondition[0])
                            .forGetter((T lm) -> lm.conditions),
                    Codec.INT.optionalFieldOf("priority", 0).forGetter((T lm) -> lm.priority)
            );
        }

        public static <T extends LootModifier> com.mojang.datafixers.Products.P1<
                com.mojang.serialization.codecs.RecordCodecBuilder.Mu<T>,
                net.minecraft.world.level.storage.loot.predicates.LootItemCondition[]> codecStartLegacy(
                com.mojang.serialization.codecs.RecordCodecBuilder.Instance<T> instance
        ) {
            return instance.group(
                    MapCodec.unit(new net.minecraft.world.level.storage.loot.predicates.LootItemCondition[0])
                            .forGetter((T lm) -> lm.conditions)
            );
        }
    }

    public static final class LootTableIdCondition {
        public static Builder builder(Identifier targetId) { return new Builder(); }
        public static final class Builder { public Object build() { return null; } }
    }

    public interface ICondition {
        IContext EMPTY = new IContext() {};
        boolean test(IContext context);
        interface IContext {}
    }

    public static final class ConditionalOps<T> {}
    public record ModLoadedCondition(String modid) implements ICondition {
        @Override public boolean test(IContext context) { return FabricLoader.getInstance().isModLoaded(modid); }
    }
    public record NotCondition(ICondition condition) implements ICondition {
        @Override public boolean test(IContext context) { return condition == null || !condition.test(context); }
    }

    public static final class DataComponentIngredient {
        private DataComponentIngredient() {}
        public static Ingredient of(boolean strict, ItemStack stack) { return Ingredient.of(stack.getItem()); }
    }

    public static final class CompoundIngredient {
        private CompoundIngredient() {}
        public static Ingredient of(Ingredient... children) { return Ingredient.of(); }
    }

    public static class BrewingRecipe implements IBrewingRecipe {
        public BrewingRecipe(Ingredient input, Ingredient ingredient, ItemStack output) {}
    }
    public interface IBrewingRecipe {}

    public static final class BiomeModifiers {
        public record AddFeaturesBiomeModifier(Object biomes, Object features, Object step) {}
        public record AddSpawnsBiomeModifier(Object biomes, Object spawners) {}
    }
    public static final class BiomeSpecialEffectsBuilder {}

    public static final class BlockSnapshot {
        private final BlockPos pos;
        public BlockSnapshot(BlockPos pos) { this.pos = pos; }
        public BlockPos getPos() { return pos; }
    }

    public static final class ConcatenatedListView<T> extends AbstractList<T> {
        private final List<? extends List<? extends T>> lists;

        @SafeVarargs
        public ConcatenatedListView(List<? extends T>... lists) {
            this(lists != null ? java.util.Arrays.asList(lists) : List.of());
        }

        public ConcatenatedListView(List<? extends List<? extends T>> lists) {
            if (lists == null || lists.isEmpty()) {
                this.lists = List.of();
            } else {
                List<List<? extends T>> filtered = new java.util.ArrayList<>(lists.size());
                for (List<? extends T> l : lists) {
                    if (l != null) {
                        filtered.add(l);
                    }
                }
                this.lists = List.copyOf(filtered);
            }
        }

        @SafeVarargs
        public static <T> ConcatenatedListView<T> of(List<? extends T>... lists) {
            return new ConcatenatedListView<>(lists);
        }

        public static <T> ConcatenatedListView<T> of(List<? extends List<? extends T>> lists) {
            return new ConcatenatedListView<>(lists);
        }

        @Override public T get(int index) {
            int rem = index;
            for (List<? extends T> l : lists) {
                if (rem < l.size()) return l.get(rem);
                rem -= l.size();
            }
            throw new IndexOutOfBoundsException(index);
        }
        @Override public int size() { return lists.stream().mapToInt(List::size).sum(); }
    }

    public static class DeferredSoundType extends SoundType {
        private final Supplier<SoundEvent> breakS, stepS, placeS, hitS, fallS;
        public DeferredSoundType(float v, float p, Supplier<SoundEvent> breakS, Supplier<SoundEvent> stepS, Supplier<SoundEvent> placeS, Supplier<SoundEvent> hitS, Supplier<SoundEvent> fallS) {
            super(v, p, SoundEvents.STONE_BREAK, SoundEvents.STONE_STEP, SoundEvents.STONE_PLACE, SoundEvents.STONE_HIT, SoundEvents.STONE_FALL);
            this.breakS = breakS; this.stepS = stepS; this.placeS = placeS; this.hitS = hitS; this.fallS = fallS;
        }
        @Override public SoundEvent getBreakSound() { return breakS.get(); }
        @Override public SoundEvent getStepSound() { return stepS.get(); }
        @Override public SoundEvent getPlaceSound() { return placeS.get(); }
        @Override public SoundEvent getHitSound() { return hitS.get(); }
        @Override public SoundEvent getFallSound() { return fallS.get(); }
    }

    public static class FakePlayer extends ServerPlayer {
        public FakePlayer(ServerLevel level, Object profile) {
            super(level.getServer(), level, (com.mojang.authlib.GameProfile) profile, net.minecraft.server.level.ClientInformation.createDefault());
        }
    }
    public static final class FakePlayerFactory {
        public static FakePlayer getMinecraft(ServerLevel level) { return null; }
    }

    public static final class RecipeMatcher {
        public static int[] findMatches(List<?> inputs, List<?> tests) { return null; }
    }

    public interface AuxiliaryLightManager {
        int getLightAt(BlockPos pos);
    }

    public interface ClockAdjustment {
        record Marker(ResourceKey<?> id) implements ClockAdjustment {}
    }

    public interface ValueIOSerializable {}
    public static final class AttributeTooltipContext {
        public static AttributeTooltipContext of(
                Player player,
                Item.TooltipContext context,
                net.minecraft.world.item.component.TooltipDisplay display,
                net.minecraft.world.item.TooltipFlag flag
        ) {
            return new AttributeTooltipContext();
        }

        public static AttributeTooltipContext of(
                Player player,
                Item.TooltipContext context,
                net.minecraft.world.item.TooltipFlag flag
        ) {
            return new AttributeTooltipContext();
        }

        public static AttributeTooltipContext of(Object... args) {
            return new AttributeTooltipContext();
        }
    }
    public static final class AttributeUtil {
        private AttributeUtil() {}
        public static void applyTextFor(ItemStack stack, java.util.function.Consumer<?> lines, Object modifiers, AttributeTooltipContext ctx) {}
    }

    // ===================== PERMISSIONS =====================

    public static final class PermissionAPI {
        private PermissionAPI() {}
        public static <T> T getPermission(ServerPlayer player, PermissionNode<T> node, PermissionDynamicContext<?>... context) {
            return node != null ? node.resolve(player, player != null ? player.getUUID() : null, context) : null;
        }
        public static <T> T getOfflinePermission(UUID player, PermissionNode<T> node, PermissionDynamicContext<?>... context) {
            return node != null ? node.resolve(null, player, context) : null;
        }
    }

    public static final class PermissionType<T> {}
    public static final class PermissionTypes {
        public static final PermissionType<Boolean> BOOLEAN = new PermissionType<>();
        public static final PermissionType<Integer> INTEGER = new PermissionType<>();
        public static final PermissionType<String> STRING = new PermissionType<>();
    }
    public static final class PermissionDynamicContextKey<T> {
        public PermissionDynamicContextKey() {}
        public PermissionDynamicContextKey(Class<T> cls, String name, Function<T, String> serializer) {}
        public static <T> PermissionDynamicContextKey<T> create(Class<T> cls, String name, Function<T, String> serializer) {
            return new PermissionDynamicContextKey<>(cls, name, serializer);
        }
        public PermissionDynamicContext<T> createContext(T val) { return new PermissionDynamicContext<>(val); }
    }
    public record PermissionDynamicContext<T>(T value) {}

    public static final class PermissionNode<T> {
        @FunctionalInterface
        public interface PermissionResolver<T> {
            T resolve(ServerPlayer player, UUID playerUUID, PermissionDynamicContext<?>... context);
        }
        private final PermissionResolver<T> resolver;

        public PermissionNode(String modid, String nodeName, PermissionType<T> type, PermissionResolver<T> defaultResolver, PermissionDynamicContextKey<?>... dynamics) {
            this.resolver = defaultResolver;
        }
        public PermissionNode(Identifier nodeName, PermissionType<T> type, PermissionResolver<T> defaultResolver, PermissionDynamicContextKey<?>... dynamics) {
            this.resolver = defaultResolver;
        }
        public T resolve(ServerPlayer p, UUID id, PermissionDynamicContext<?>... ctx) {
            return resolver != null ? resolver.resolve(p, id, ctx) : null;
        }
    }

    // ===================== FML META / DATAGEN STUBS =====================

    public interface IModFile {}
    public interface IModFileInfo {
        List<IModInfo> getMods();
        default IModFile getFile() { return new IModFile() {}; }
    }
    public static class ModFileInfo implements IModFileInfo { @Override public List<IModInfo> getMods() { return List.of(); } }

    public interface IModInfo {
        String getModId();
        String getDisplayName();
        LegacyExternalLibsBridge.ArtifactVersion getVersion();
    }

    public static final class ModInfo implements IModInfo {
        private final String modId;
        private final LegacyExternalLibsBridge.ArtifactVersion version;
        public ModInfo(String modId, String version) {
            this.modId = modId;
            this.version = new LegacyExternalLibsBridge.DefaultArtifactVersion(version);
        }
        @Override public String getModId() { return modId; }
        @Override public String getDisplayName() { return modId; }
        @Override public LegacyExternalLibsBridge.ArtifactVersion getVersion() { return version; }
    }

    public static final class LoadingModList {
        private static final LoadingModList INSTANCE = new LoadingModList();
        public static LoadingModList get() { return INSTANCE; }
        public ModFileInfo getModFileById(String modId) { return new ModFileInfo(); }
        public List<IModInfo> getMods() { return List.of(); }
    }

    public static final class ModLoadingException extends RuntimeException {
        public ModLoadingException(String msg) { super(msg); }
    }

    public static final class InterModComms {
        public record IMCMessage(String senderModId, String modId, String method, Supplier<?> messageSupplier) {}
        public static boolean sendTo(String modId, String method, Supplier<?> thing) { return true; }
    }

    public static final class AutomaticEventSubscriber {
        public static EnumSet<LegacyDistBridge> getSides(Object data) {
            return EnumSet.noneOf(LegacyDistBridge.class);
        }
    }

    public static final class ExistingFileHelper {}
    public static class DatapackBuiltinEntriesProvider {
        public DatapackBuiltinEntriesProvider(Object output, Object registries, Object builder, Set<String> modIds) {}
    }
    public static class BlockTagsProvider {
        public BlockTagsProvider(Object output, Object registries, String modId, ExistingFileHelper helper) {}
        protected void addTags(net.minecraft.core.HolderLookup.Provider provider) {}
        public io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.IntrinsicTagAppender<net.minecraft.world.level.block.Block> tag(
                net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> tag
        ) {
            return new io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.IntrinsicTagAppender<>();
        }
        public java.util.concurrent.CompletableFuture<net.minecraft.core.HolderLookup.Provider> contentsGetter() {
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }
    }
    public static class ItemTagsProvider {
        public ItemTagsProvider(Object output, Object registries, String modId) {}
        public ItemTagsProvider(Object output, Object registries, Object blockTags, String modId, ExistingFileHelper helper) {}
        protected void addTags(net.minecraft.core.HolderLookup.Provider provider) {}
        public io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.IntrinsicTagAppender<net.minecraft.world.item.Item> tag(
                net.minecraft.tags.TagKey<net.minecraft.world.item.Item> tag
        ) {
            return new io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.IntrinsicTagAppender<>();
        }
    }
    public static class BlockStateProvider {
        public BlockStateProvider(Object output, String modId, ExistingFileHelper helper) {}
    }
    public static class ItemModelProvider {
        public ItemModelProvider(Object output, String modId, ExistingFileHelper helper) {}
    }
    public interface AdvancementSubProviderShim {
        default void generate(net.minecraft.core.HolderLookup.Provider registries,
                              java.util.function.Consumer<net.minecraft.advancements.AdvancementHolder> writer) {}
    }

    public static class AdvancementProvider {
        public AdvancementProvider(Object output, Object registries, ExistingFileHelper helper, List<?> subProviders) {}
        public interface AdvancementGenerator extends AdvancementSubProviderShim {
            @Override
            default void generate(net.minecraft.core.HolderLookup.Provider registries,
                                  java.util.function.Consumer<net.minecraft.advancements.AdvancementHolder> writer) {}

            default void generate(net.minecraft.core.HolderLookup.Provider registries,
                                  java.util.function.Consumer<net.minecraft.advancements.AdvancementHolder> saver,
                                  ExistingFileHelper existingFileHelper) {
                generate(registries, saver);
            }
        }
    }
    public static class DataMapProvider {
        public static class Builder<T, R> {}
    }
    public static class ModelFile {
        public static class UncheckedModelFile extends ModelFile {
            public UncheckedModelFile(Identifier loc) {}
            public UncheckedModelFile(String loc) {}
        }
        public static class ExistingModelFile extends ModelFile {
            public ExistingModelFile(Identifier loc, ExistingFileHelper existingFiles) {}
        }
    }
    public interface BakeCallback<T> {}
    public interface RegistryCallback<T> {}
    public static final class ResourcePackLoader {
        public static Object createPackForJarContents(Object contents) { return null; }
    }

    // ===================== EXTENDED NEOFORGE / FML 26.3 SHIMS =====================

    public static final class ModLoader {
        private ModLoader() {}
        public static void addCustomTask(Object task) {}
        public static boolean hasErrors() { return false; }
        public static boolean isLoadingStateValid() { return true; }

        public static void postEvent(LegacyModBusEventsBridge.Event event) {
            if (event != null) {
                LegacyEventBusBridge.postToAllModBuses(event);
                LegacyEventBusBridge.GLOBAL_BUS.post(event);
            }
        }

        public static <T extends LegacyModBusEventsBridge.Event> T postEventWithReturn(T event) {
            postEvent(event);
            return event;
        }

        public static void postEventWrapContainerInModOrder(LegacyModBusEventsBridge.Event event) {
            postEvent(event);
        }

        public static <T extends LegacyModBusEventsBridge.Event> T postEventWithWrapInModOrder(T event, Object consumer) {
            return postEventWithReturn(event);
        }
    }
    public static final class FMLModContainer {}
    public static final class FMLPaths {
        public static final FMLPaths CONFIGDIR = new FMLPaths("config");
        public static final FMLPaths GAMEDIR = new FMLPaths(".");
        public static final FMLPaths MODSDIR = new FMLPaths("mods");
        private final String fallbackDir;

        private FMLPaths(String fallbackDir) {
            this.fallbackDir = fallbackDir;
        }

        public java.nio.file.Path get() {
            try {
                FabricLoader loader = FabricLoader.getInstance();
                java.nio.file.Path p = switch (fallbackDir) {
                    case "." -> loader.getGameDir();
                    case "mods" -> io.github.mcbridge.transform.BridgeCoordinator.resolveModsDir(loader.getGameDir());
                    default -> loader.getConfigDir();
                };
                if (p != null) {
                    return p;
                }
            } catch (Throwable ignored) {
            }
            java.nio.file.Path local = java.nio.file.Path.of(fallbackDir).toAbsolutePath();
            try {
                java.nio.file.Files.createDirectories(local);
            } catch (Throwable ignored) {
            }
            return local;
        }

        public static java.nio.file.Path getOrCreateGameRelativePath(java.nio.file.Path path) {
            java.nio.file.Path resolved = GAMEDIR.get().resolve(path != null ? path : java.nio.file.Path.of("."));
            try {
                java.nio.file.Files.createDirectories(resolved);
            } catch (Throwable ignored) {
            }
            return resolved;
        }
    }
    public static final class JarContents {
        public java.util.Optional<java.nio.file.Path> findFile(String path) { return java.util.Optional.empty(); }
    }
    public static final class ModFileScanData {
        public record AnnotationData(Object annotationType, Object targetType, String memberName, java.util.Map<String, Object> annotationData) {}
        public java.util.Set<AnnotationData> getAnnotations() { return java.util.Set.of(); }
    }
    public static final class EnumArgument<T extends Enum<T>> implements com.mojang.brigadier.arguments.ArgumentType<T> {
        private final Class<T> enumClass;
        public EnumArgument(Class<T> enumClass) { this.enumClass = enumClass; }
        public static <T extends Enum<T>> EnumArgument<T> enumArgument(Class<T> cls) { return new EnumArgument<>(cls); }
        @Override
        public T parse(com.mojang.brigadier.StringReader reader) {
            String token = reader != null ? reader.readUnquotedString() : "";
            T[] constants = enumClass != null ? enumClass.getEnumConstants() : null;
            if (constants != null && constants.length > 0) {
                for (T c : constants) {
                    if (c.name().equalsIgnoreCase(token)) {
                        return c;
                    }
                }
                return constants[0];
            }
            return null;
        }
    }
    public interface MutableDataComponentHolder extends net.minecraft.core.component.DataComponentGetter {
        @Override
        default <T> T get(net.minecraft.core.component.DataComponentType<? extends T> type) {
            return null;
        }

        default <T> T set(net.minecraft.core.component.DataComponentType<T> type, T value) {
            return null;
        }

        default <T> T remove(net.minecraft.core.component.DataComponentType<? extends T> type) {
            return null;
        }
    }
    public interface IHolderExtension<T> {}
    public interface IItemStackExtension {}
    public interface ITagAppenderExtension {}
    public record Compostable(float chance, boolean canVillagerCompost) {}
    public record Strippable(Block strippedBlock) {}
    public static class AndHolderSet<T> extends net.minecraft.core.HolderSet.ListBacked<T> {
        private final List<net.minecraft.core.HolderSet<T>> values;

        @SuppressWarnings("unchecked")
        public AndHolderSet(List<?> list) {
            List<net.minecraft.core.HolderSet<T>> copy = new java.util.ArrayList<>();
            if (list != null) {
                for (Object o : list) {
                    if (o instanceof net.minecraft.core.HolderSet<?> hs) {
                        copy.add((net.minecraft.core.HolderSet<T>) hs);
                    }
                }
            }
            this.values = List.copyOf(copy);
        }

        @SafeVarargs
        public AndHolderSet(net.minecraft.core.HolderSet<T>... values) {
            this(values != null ? java.util.Arrays.asList(values) : List.of());
        }

        public List<net.minecraft.core.HolderSet<T>> getComponents() {
            return values;
        }

        @Override
        protected List<net.minecraft.core.Holder<T>> contents() {
            if (values.isEmpty()) {
                return List.of();
            }
            net.minecraft.core.HolderSet<T> first = values.get(0);
            if (first == null) {
                return List.of();
            }
            List<net.minecraft.core.Holder<T>> result = new java.util.ArrayList<>();
            for (net.minecraft.core.Holder<T> h : first) {
                boolean inAll = true;
                for (int i = 1; i < values.size(); i++) {
                    net.minecraft.core.HolderSet<T> other = values.get(i);
                    if (other == null || !other.contains(h)) {
                        inAll = false;
                        break;
                    }
                }
                if (inAll) {
                    result.add(h);
                }
            }
            return List.copyOf(result);
        }

        @Override
        public boolean isBound() {
            for (net.minecraft.core.HolderSet<T> hs : values) {
                if (hs != null && !hs.isBound()) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public com.mojang.datafixers.util.Either<TagKey<T>, List<net.minecraft.core.Holder<T>>> unwrap() {
            return com.mojang.datafixers.util.Either.right(contents());
        }

        @Override
        public boolean contains(net.minecraft.core.Holder<T> holder) {
            if (values.isEmpty() || holder == null) {
                return false;
            }
            net.minecraft.core.Holder<T> effective = getHolderDelegate(holder);
            for (net.minecraft.core.HolderSet<T> hs : values) {
                if (hs == null || !hs.contains(effective)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public java.util.Optional<TagKey<T>> unwrapKey() {
            return java.util.Optional.empty();
        }
    }
    public static class NotHolderSet<T> extends net.minecraft.core.HolderSet.ListBacked<T> {
        private final net.minecraft.core.HolderLookup.RegistryLookup<T> registryLookup;
        private final net.minecraft.core.HolderSet<T> excluded;

        @SuppressWarnings("unchecked")
        public NotHolderSet(Object registryLookup, Object excluded) {
            this.registryLookup = registryLookup instanceof net.minecraft.core.HolderLookup.RegistryLookup<?> rl
                    ? (net.minecraft.core.HolderLookup.RegistryLookup<T>) rl : null;
            this.excluded = excluded instanceof net.minecraft.core.HolderSet<?> hs
                    ? (net.minecraft.core.HolderSet<T>) hs : net.minecraft.core.HolderSet.empty();
        }

        public NotHolderSet(net.minecraft.core.HolderLookup.RegistryLookup<T> registryLookup, net.minecraft.core.HolderSet<T> value) {
            this.registryLookup = registryLookup;
            this.excluded = value != null ? value : net.minecraft.core.HolderSet.empty();
        }

        @Override
        protected List<net.minecraft.core.Holder<T>> contents() {
            if (registryLookup == null) {
                return List.of();
            }
            return registryLookup.listElements()
                    .filter(h -> !excluded.contains(h))
                    .<net.minecraft.core.Holder<T>>map(h -> h)
                    .toList();
        }

        @Override
        public boolean isBound() {
            return excluded == null || excluded.isBound();
        }

        @Override
        public com.mojang.datafixers.util.Either<TagKey<T>, List<net.minecraft.core.Holder<T>>> unwrap() {
            return com.mojang.datafixers.util.Either.right(contents());
        }

        @Override
        public boolean contains(net.minecraft.core.Holder<T> holder) {
            if (excluded == null || holder == null) {
                return true;
            }
            net.minecraft.core.Holder<T> effective = getHolderDelegate(holder);
            return !excluded.contains(effective);
        }

        @Override
        public java.util.Optional<TagKey<T>> unwrapKey() {
            return java.util.Optional.empty();
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <A extends com.mojang.brigadier.arguments.ArgumentType<?>, T extends net.minecraft.commands.synchronization.ArgumentTypeInfo.Template<A>>
    net.minecraft.commands.synchronization.ArgumentTypeInfo<A, T> registerArgumentTypeByClass(
            Class<A> infoClass,
            net.minecraft.commands.synchronization.ArgumentTypeInfo<A, T> argumentTypeInfo
    ) {
        if (infoClass != null && argumentTypeInfo != null) {
            try {
                Field byClassField = net.minecraft.commands.synchronization.ArgumentTypeInfos.class.getDeclaredField("BY_CLASS");
                byClassField.setAccessible(true);
                Object mapObj = byClassField.get(null);
                if (mapObj instanceof Map rawMap) {
                    rawMap.put(infoClass, argumentTypeInfo);
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return argumentTypeInfo;
    }
    public static class WorldlyContainerWrapper extends VanillaContainerWrapper {
        public WorldlyContainerWrapper(net.minecraft.world.WorldlyContainer container, Direction side) {
            super(container);
        }

        public WorldlyContainerWrapper(Object container, Object side) {
            super(container instanceof Container c ? c : null);
        }
    }
    public interface IGlobalLootModifier {
        Codec<net.minecraft.world.level.storage.loot.predicates.LootItemCondition[]> LOOT_CONDITIONS_CODEC =
                LootModifier.LOOT_CONDITIONS_CODEC;
    }
    public static class AddTableLootModifier implements IGlobalLootModifier {
        public AddTableLootModifier(Object[] conditions, ResourceKey<?> table) {}
    }
    public static abstract class GlobalLootModifierProvider {
        protected GlobalLootModifierProvider(Object output, Object registries, String modid) {}
        protected void add(String modifier, IGlobalLootModifier instance) {}
    }
    public static class SoundDefinition {
        public static SoundDefinition definition() { return new SoundDefinition(); }
        public SoundDefinition subtitle(String subtitle) { return this; }
        public SoundDefinition replace(boolean replace) { return this; }
        public SoundDefinition with(Sound sound) { return this; }
        public SoundDefinition with(Sound... sounds) { return this; }
        public enum SoundType { SOUND, EVENT }
        public static class Sound {
            public static Sound sound(Identifier name, SoundType type) { return new Sound(); }
            public Sound volume(float v) { return this; }
            public Sound pitch(float p) { return this; }
            public Sound weight(int w) { return this; }
            public Sound stream() { return this; }
            public Sound preload() { return this; }
            public Sound attenuationDistance(int d) { return this; }
        }
    }
    public static abstract class SoundDefinitionsProvider {
        protected SoundDefinitionsProvider(Object output, String modId) {}
        protected SoundDefinitionsProvider(Object output) {}
        protected SoundDefinitionsProvider(Object output, String modId, ExistingFileHelper helper) {}
        protected SoundDefinition definition() { return SoundDefinition.definition(); }
        protected SoundDefinition.Sound sound(Identifier name) { return SoundDefinition.Sound.sound(name, SoundDefinition.SoundType.SOUND); }
        protected SoundDefinition.Sound sound(String name) { return sound(Identifier.parse(name)); }
        protected void add(Object soundEvent, SoundDefinition def) {}
    }
    public static abstract class ParticleDescriptionProvider {
        protected ParticleDescriptionProvider(Object output, ExistingFileHelper helper) {}
    }
    public static abstract class BlockTagCopyingItemTagProvider extends ItemTagsProvider {
        protected BlockTagCopyingItemTagProvider(Object output, Object lookupProvider, Object blockTags, String modId) {
            super(output, lookupProvider, modId);
        }
    }
    public static class ExtendedModelTemplate extends net.minecraft.client.data.models.model.ModelTemplate {
        public ExtendedModelTemplate() {
            super(java.util.Optional.empty(), java.util.Optional.empty());
        }
    }
    public static class ExtendedModelTemplateBuilder {
        public static ExtendedModelTemplateBuilder builder() { return new ExtendedModelTemplateBuilder(); }
        public ExtendedModelTemplate build() { return new ExtendedModelTemplate(); }
    }
    public static class ModelBuilder<T extends ModelBuilder<T>> extends ModelFile {
        public Identifier getLocation() { return Identifier.fromNamespaceAndPath("mc_bridge", "model"); }
        @SuppressWarnings("unchecked") public T parent(ModelFile parent) { return (T) this; }
        @SuppressWarnings("unchecked") public T texture(String key, String texture) { return (T) this; }
        @SuppressWarnings("unchecked") public T texture(String key, Identifier texture) { return (T) this; }
        @SuppressWarnings("unchecked") public T renderType(String renderType) { return (T) this; }
        @SuppressWarnings("unchecked") public T renderType(Identifier renderType) { return (T) this; }
        @SuppressWarnings("unchecked") public T ao(boolean ao) { return (T) this; }
    }
    public static class BlockModelBuilder extends ModelBuilder<BlockModelBuilder> {}
    public static abstract class BlockModelProvider {
        protected BlockModelProvider(Object output, String modid, ExistingFileHelper existingFileHelper) {}
        public BlockModelBuilder cubeAll(String name, Identifier texture) { return new BlockModelBuilder(); }
        public BlockModelBuilder withExistingParent(String name, String parent) { return new BlockModelBuilder(); }
    }
    public static class ItemModelBuilder extends ModelBuilder<ItemModelBuilder> {
        public OverrideBuilder override() { return new OverrideBuilder(); }
        public static class OverrideBuilder {
            public OverrideBuilder predicate(Identifier key, float value) { return this; }
            public OverrideBuilder model(ModelFile model) { return this; }
            public ItemModelBuilder end() { return new ItemModelBuilder(); }
        }
    }
    public static class ConfiguredModel {
        public static class Builder<T> {
            public Builder<T> modelFile(ModelFile model) { return this; }
            public Builder<T> rotationX(int x) { return this; }
            public Builder<T> rotationY(int y) { return this; }
            public Builder<T> uvLock(boolean lock) { return this; }
            public ConfiguredModel[] build() { return new ConfiguredModel[0]; }
            public T addModel() { return null; }
        }
    }
    public static class MultiPartBlockStateBuilder {
        public PartBuilder part() { return new PartBuilder(); }
        public static class PartBuilder {
            public ConfiguredModel.Builder<PartBuilder> modelFile(ModelFile model) { return new ConfiguredModel.Builder<>(); }
            public PartBuilder end() { return this; }
        }
    }
    public static class VariantBlockStateBuilder {
        public PartialBlockstate partialState() { return new PartialBlockstate(); }
        public static class PartialBlockstate {}
    }
    public static final class AddPackFindersEvent extends LegacyModBusEventsBridge.Event {
        public void addRepositorySource(Object source) {}
        public void addPackFinders(Identifier location, Object packType, Object nameSource, Object packPosition, boolean alwaysActive, Object packConfig) {}
        public net.minecraft.server.packs.PackType getPackType() { return net.minecraft.server.packs.PackType.SERVER_DATA; }
    }
    public static final class RegisterTicketControllersEvent extends LegacyModBusEventsBridge.Event {
        public void register(TicketController controller) {}
    }
    public static final class TicketController {
        public TicketController(Identifier id) {}
        public TicketController(Identifier id, Object callback) {}
    }
    public static void setCraftingSize(int width, int height) {}

    public static <T extends net.minecraft.world.entity.Entity> EntityType.Builder<T> setShouldReceiveVelocityUpdates(
            EntityType.Builder<T> builder,
            boolean ignored
    ) {
        return builder;
    }

    public static <T extends net.minecraft.world.entity.Entity> EntityType.Builder<T> setCustomClientFactory(
            EntityType.Builder<T> builder,
            java.util.function.BiFunction<?, ?, ?> ignored
    ) {
        return builder;
    }

    public static <T extends net.minecraft.world.entity.Entity> EntityType.Builder<T> immuneTo(
            EntityType.Builder<T> builder,
            net.minecraft.world.level.block.Block... ignored
    ) {
        return builder;
    }

    public static net.minecraft.world.food.FoodProperties.Builder foodEffect(
            net.minecraft.world.food.FoodProperties.Builder builder,
            Object ignoredEffectOrSupplier,
            float ignoredProbability
    ) {
        return builder;
    }

    public static net.minecraft.world.food.FoodProperties.Builder foodIdentity(
            net.minecraft.world.food.FoodProperties.Builder builder
    ) {
        return builder;
    }

    public static CreativeModeTab.Builder tabBuilderIdentity(CreativeModeTab.Builder builder) {
        return builder;
    }

    public static CreativeModeTab.Builder tabBuilderIdentity(CreativeModeTab.Builder builder, int ignored) {
        return builder;
    }

    public static CreativeModeTab.Builder tabBuilderIdentity(CreativeModeTab.Builder builder, Object ignored) {
        return builder;
    }

    public static <T> Item.Properties itemComponent(
            Item.Properties props,
            Supplier<? extends net.minecraft.core.component.DataComponentType<T>> typeSupplier,
            T value
    ) {
        if (props != null && typeSupplier != null && value != null) {
            net.minecraft.core.component.DataComponentType<T> type = typeSupplier.get();
            if (type != null) {
                return props.component(type, value);
            }
        }
        return props;
    }

    public static Object getOrDefaultComponent(
            Object holder,
            Supplier<? extends net.minecraft.core.component.DataComponentType<Object>> typeSupplier,
            Object fallback
    ) {
        if (holder instanceof net.minecraft.core.component.DataComponentGetter getter && typeSupplier != null) {
            var type = typeSupplier.get();
            if (type != null) {
                Object val = getter.get(type);
                return val != null ? val : fallback;
            }
        }
        return fallback;
    }

    public static net.minecraft.resources.ResourceKey<?> holderKey(net.minecraft.core.Holder<?> holder) {
        return holder != null ? holder.unwrapKey().orElse(null) : null;
    }

    private static volatile java.lang.reflect.Field dcmBuilderMapField;

    public static final net.minecraft.core.component.DataComponentType<net.minecraft.util.Unit> LEGACY_HIDE_ADDITIONAL_TOOLTIP =
            net.minecraft.core.component.DataComponentType.<net.minecraft.util.Unit>builder()
                    .persistent(net.minecraft.util.Unit.CODEC)
                    .networkSynchronized(net.minecraft.util.Unit.STREAM_CODEC)
                    .build();

    public static final net.minecraft.core.component.DataComponentType<Integer> LEGACY_MAP_COLOR =
            net.minecraft.core.component.DataComponentType.<Integer>builder()
                    .persistent(com.mojang.serialization.Codec.INT)
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.INT)
                    .build();

    public static void registerLegacyDataComponents() {
        registerLegacyDataComponent("legacy_hide_additional_tooltip", LEGACY_HIDE_ADDITIONAL_TOOLTIP);
        registerLegacyDataComponent("legacy_map_color", LEGACY_MAP_COLOR);
    }

    private static void registerLegacyDataComponent(
            String path,
            net.minecraft.core.component.DataComponentType<?> componentType
    ) {
        try {
            Identifier id = Identifier.fromNamespaceAndPath("mc_bridge", path);
            if (!BuiltInRegistries.DATA_COMPONENT_TYPE.containsKey(id)) {
                Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, id, componentType);
            }
        } catch (Throwable t) {
            org.slf4j.LoggerFactory.getLogger("mc_bridge/DataComponents")
                    .warn("Failed to register compat data component mc_bridge:{}: {}", path, t.toString());
        }
    }

    @SuppressWarnings("unchecked")
    private static java.util.Map<net.minecraft.core.component.DataComponentType<?>, Object> getComponentMapBuilderBackingMap(
            net.minecraft.core.component.DataComponentMap.Builder builder
    ) {
        if (builder == null) {
            return null;
        }
        try {
            java.lang.reflect.Field f = dcmBuilderMapField;
            if (f == null) {
                f = net.minecraft.core.component.DataComponentMap.Builder.class.getDeclaredField("map");
                f.setAccessible(true);
                dcmBuilderMapField = f;
            }
            Object val = f.get(builder);
            if (val instanceof java.util.Map<?, ?> map) {
                return (java.util.Map<net.minecraft.core.component.DataComponentType<?>, Object>) map;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.core.component.DataComponentMap.Builder setComponentMapBuilder(
            net.minecraft.core.component.DataComponentMap.Builder builder,
            Supplier<? extends net.minecraft.core.component.DataComponentType<?>> typeSupplier,
            Object value
    ) {
        if (builder != null && typeSupplier != null && value != null) {
            net.minecraft.core.component.DataComponentType type = typeSupplier.get();
            if (type != null) {
                builder.set(type, value);
            }
        }
        return builder;
    }

    public static Object getComponentMapBuilder(
            net.minecraft.core.component.DataComponentMap.Builder builder,
            Supplier<? extends net.minecraft.core.component.DataComponentType<?>> typeSupplier
    ) {
        return typeSupplier != null ? getComponentMapBuilder(builder, typeSupplier.get()) : null;
    }

    public static Object getComponentMapBuilder(
            net.minecraft.core.component.DataComponentMap.Builder builder,
            net.minecraft.core.component.DataComponentType<?> type
    ) {
        if (builder == null || type == null) {
            return null;
        }
        java.util.Map<net.minecraft.core.component.DataComponentType<?>, Object> map = getComponentMapBuilderBackingMap(builder);
        return map != null ? map.get(type) : null;
    }

    public static boolean hasComponentMapBuilder(
            net.minecraft.core.component.DataComponentMap.Builder builder,
            Supplier<? extends net.minecraft.core.component.DataComponentType<?>> typeSupplier
    ) {
        return typeSupplier != null && hasComponentMapBuilder(builder, typeSupplier.get());
    }

    public static boolean hasComponentMapBuilder(
            net.minecraft.core.component.DataComponentMap.Builder builder,
            net.minecraft.core.component.DataComponentType<?> type
    ) {
        if (builder == null || type == null) {
            return false;
        }
        java.util.Map<net.minecraft.core.component.DataComponentType<?>, Object> map = getComponentMapBuilderBackingMap(builder);
        return map != null && map.containsKey(type);
    }

    public static Object getComponentMapBuilderOrDefault(
            net.minecraft.core.component.DataComponentMap.Builder builder,
            Supplier<? extends net.minecraft.core.component.DataComponentType<?>> typeSupplier,
            Object defaultValue
    ) {
        Object val = getComponentMapBuilder(builder, typeSupplier);
        return val != null ? val : defaultValue;
    }

    public static net.minecraft.core.component.DataComponentMap.Builder removeComponentMapBuilder(
            net.minecraft.core.component.DataComponentMap.Builder builder,
            Supplier<? extends net.minecraft.core.component.DataComponentType<?>> typeSupplier
    ) {
        if (builder != null && typeSupplier != null) {
            net.minecraft.core.component.DataComponentType<?> type = typeSupplier.get();
            java.util.Map<net.minecraft.core.component.DataComponentType<?>, Object> map = getComponentMapBuilderBackingMap(builder);
            if (type != null && map != null) {
                map.remove(type);
            }
        }
        return builder;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Object getComponentFromGetter(
            net.minecraft.core.component.DataComponentGetter getter,
            Supplier<? extends net.minecraft.core.component.DataComponentType<?>> typeSupplier
    ) {
        if (getter == null || typeSupplier == null) {
            return null;
        }
        net.minecraft.core.component.DataComponentType type = typeSupplier.get();
        return type != null ? getter.get(type) : null;
    }

    public static boolean hasComponentOnGetter(
            net.minecraft.core.component.DataComponentGetter getter,
            Supplier<? extends net.minecraft.core.component.DataComponentType<?>> typeSupplier
    ) {
        return getComponentFromGetter(getter, typeSupplier) != null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean hasComponentOnGetter(
            net.minecraft.core.component.DataComponentGetter getter,
            net.minecraft.core.component.DataComponentType<?> type
    ) {
        return getter != null && type != null && getter.get((net.minecraft.core.component.DataComponentType) type) != null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Set<Map.Entry<net.minecraft.core.component.DataComponentType<?>, Optional<?>>> dataComponentPatchEntrySet(
            net.minecraft.core.component.DataComponentPatch patch
    ) {
        if (patch == null || patch.isEmpty()) {
            return Set.of();
        }
        net.minecraft.core.component.DataComponentPatch.SplitResult split = patch.split();
        Map<net.minecraft.core.component.DataComponentType<?>, Optional<?>> out = new java.util.LinkedHashMap<>();
        for (net.minecraft.core.component.TypedDataComponent<?> entry : split.added()) {
            out.put(entry.type(), Optional.ofNullable(entry.value()));
        }
        for (net.minecraft.core.component.DataComponentType<?> removed : split.removed()) {
            out.put(removed, Optional.empty());
        }
        return out.entrySet();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Optional<?> dataComponentPatchGet(
            net.minecraft.core.component.DataComponentPatch patch,
            net.minecraft.core.component.DataComponentType<?> type
    ) {
        if (patch == null || type == null || patch.isEmpty()) {
            return null;
        }
        net.minecraft.core.component.DataComponentPatch.SplitResult split = patch.split();
        if (split.removed().contains(type)) {
            return Optional.empty();
        }
        Object val = split.added().get((net.minecraft.core.component.DataComponentType) type);
        return val != null ? Optional.of(val) : null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.core.component.DataComponentPatch.Builder setComponentPatchBuilder(
            net.minecraft.core.component.DataComponentPatch.Builder builder,
            Supplier<? extends net.minecraft.core.component.DataComponentType<?>> typeSupplier,
            Object value
    ) {
        if (builder != null && typeSupplier != null && value != null) {
            net.minecraft.core.component.DataComponentType type = typeSupplier.get();
            if (type != null) {
                builder.set(type, value);
            }
        }
        return builder;
    }

    public static TagKey<Item> createItemTag(Identifier id) {
        return TagKey.create(Registries.ITEM, id);
    }

    public static TagKey<Block> createBlockTag(Identifier id) {
        return TagKey.create(Registries.BLOCK, id);
    }

    public static TagKey<EntityType<?>> createEntityTypeTag(Identifier id) {
        return TagKey.create(Registries.ENTITY_TYPE, id);
    }

    public static TagKey<net.minecraft.world.level.material.Fluid> createFluidTag(Identifier id) {
        return TagKey.create(Registries.FLUID, id);
    }

    public static TagKey<Biome> createBiomeTag(Identifier id) {
        return TagKey.create(Registries.BIOME, id);
    }

    public enum HandlerThread { MAIN, NETWORK }

    // ===================== FORGE 1.20.1 & EXTENDED NEOFORGE SHIMS =====================

    public interface NonNullSupplier<T> extends Supplier<T> {
        @Override T get();
    }

    public interface NonNullConsumer<T> extends java.util.function.Consumer<T> {
        @Override void accept(T t);
    }

    public interface NonNullFunction<T, R> extends Function<T, R> {
        @Override R apply(T t);
    }

    public interface NonNullPredicate<T> extends Predicate<T> {
        @Override boolean test(T t);
    }

    @FunctionalInterface
    public interface TriPredicate<T, U, V> {
        boolean test(T t, U u, V v);
    }

    public static net.minecraft.world.entity.SpawnPlacementType createSpawnPlacementType(
            String name,
            TriPredicate<net.minecraft.world.level.LevelReader, net.minecraft.core.BlockPos, net.minecraft.world.entity.EntityType<?>> predicate
    ) {
        if (predicate == null) {
            return net.minecraft.world.entity.SpawnPlacementTypes.NO_RESTRICTIONS;
        }
        return (level, pos, entityType) -> {
            try {
                return predicate.test(level, pos, entityType);
            } catch (Throwable ignored) {
                return false;
            }
        };
    }

    public interface INBTSerializable<T extends net.minecraft.nbt.Tag> {
        T serializeNBT(net.minecraft.core.HolderLookup.Provider provider);
        void deserializeNBT(net.minecraft.core.HolderLookup.Provider provider, T nbt);
        default T serializeNBT() { return null; }
        default void deserializeNBT(T nbt) {}
    }

    public static final class LazyOptional<T> {
        private static final LazyOptional<?> EMPTY = new LazyOptional<>(null);
        private final T value;
        private LazyOptional(T value) { this.value = value; }
        @SuppressWarnings("unchecked")
        public static <T> LazyOptional<T> empty() { return (LazyOptional<T>) EMPTY; }
        public static <T> LazyOptional<T> of(NonNullSupplier<T> supplier) {
            T v = supplier != null ? supplier.get() : null;
            return v != null ? new LazyOptional<>(v) : empty();
        }
        public static <T> LazyOptional<T> ofObject(T value) {
            return value != null ? new LazyOptional<>(value) : empty();
        }
        public boolean isPresent() { return value != null; }
        public Optional<T> resolve() { return Optional.ofNullable(value); }
        public void ifPresent(NonNullConsumer<? super T> consumer) { if (value != null && consumer != null) consumer.accept(value); }
        public <U> Optional<U> map(NonNullFunction<? super T, ? extends U> mapper) {
            return value != null && mapper != null ? Optional.ofNullable(mapper.apply(value)) : Optional.empty();
        }
        public <U> LazyOptional<U> lazyMap(NonNullFunction<? super T, ? extends U> mapper) {
            return value != null && mapper != null ? ofObject(mapper.apply(value)) : empty();
        }
        public T orElse(T other) { return value != null ? value : other; }
        public T orElseGet(NonNullSupplier<? extends T> other) { return value != null ? value : (other != null ? other.get() : null); }
        public <X extends Throwable> T orElseThrow(NonNullSupplier<X> ex) throws X {
            if (value != null) return value;
            throw ex.get();
        }
        @SuppressWarnings("unchecked")
        public <R> LazyOptional<R> cast() { return (LazyOptional<R>) this; }
        public void invalidate() {}
        public void addListener(NonNullConsumer<LazyOptional<T>> listener) {}
    }

    public static <T> LazyOptional<T> getCapability(Object provider, Capability<T> cap, net.minecraft.core.Direction side) {
        return LazyOptional.empty();
    }

    public static <T> LazyOptional<T> getCapability(Object provider, Capability<T> cap) {
        return LazyOptional.empty();
    }

    public static class Capability<T> {
        private final String name;
        public Capability(String name) { this.name = name; }
        public String getName() { return name; }
        public <R> LazyOptional<R> orEmpty(Capability<R> toCheck, LazyOptional<T> inst) {
            return this == toCheck ? inst.cast() : LazyOptional.empty();
        }
    }

    public static abstract class CapabilityToken<T> {}

    public static final class CapabilityManager {
        private CapabilityManager() {}
        public static <T> Capability<T> get(CapabilityToken<T> token) { return new Capability<>("capability"); }
    }

    public static final class ForgeCapabilities {
        private ForgeCapabilities() {}
        public static final Capability<IItemHandler> ITEM_HANDLER = new Capability<>("forge:item_handler");
        public static final Capability<IFluidHandler> FLUID_HANDLER = new Capability<>("forge:fluid_handler");
        public static final Capability<IFluidHandlerItem> FLUID_HANDLER_ITEM = new Capability<>("forge:fluid_handler_item");
        public static final Capability<IEnergyStorage> ENERGY = new Capability<>("forge:energy");
    }

    public interface ICapabilitySerializable<T extends net.minecraft.nbt.Tag> extends ICapabilityProvider<Object, Direction, Object>, INBTSerializable<T> {}

    public static final class DistExecutor {
        private DistExecutor() {}
        public interface SafeRunnable extends Runnable, java.io.Serializable {}
        public interface SafeSupplier<T> extends Supplier<T>, java.io.Serializable {}
        public interface SafeCallable<T> extends Callable<T>, java.io.Serializable {}

        @SuppressWarnings("unchecked")
        private static <T> T unwrapTarget(Supplier<?> target) {
            if (target == null) return null;
            Object v = target.get();
            if (v instanceof Supplier<?> nested) {
                v = nested.get();
            }
            return (T) v;
        }

        public static <T> T runForDist(Supplier<Supplier<T>> clientTarget, Supplier<Supplier<T>> serverTarget) {
            boolean isClient = LegacyDistBridge.current().isClient();
            Supplier<?> chosen = isClient ? clientTarget : serverTarget;
            if (chosen == null) chosen = clientTarget != null ? clientTarget : serverTarget;
            return unwrapTarget(chosen);
        }

        public static <T> T unsafeRunForDist(Supplier<Supplier<T>> clientTarget, Supplier<Supplier<T>> serverTarget) {
            return runForDist(clientTarget, serverTarget);
        }

        public static <T> T safeRunForDist(Supplier<SafeSupplier<T>> clientTarget, Supplier<SafeSupplier<T>> serverTarget) {
            boolean isClient = LegacyDistBridge.current().isClient();
            Supplier<?> chosen = isClient ? clientTarget : serverTarget;
            if (chosen == null) chosen = clientTarget != null ? clientTarget : serverTarget;
            return unwrapTarget(chosen);
        }

        public static void unsafeRunWhenOn(LegacyDistBridge dist, Supplier<Runnable> toRun) {
            if (dist == LegacyDistBridge.current() && toRun != null) {
                Runnable r = toRun.get();
                if (r != null) r.run();
            }
        }

        public static void safeRunWhenOn(LegacyDistBridge dist, Supplier<SafeRunnable> toRun) {
            if (dist == LegacyDistBridge.current() && toRun != null) {
                Runnable r = toRun.get();
                if (r != null) r.run();
            }
        }

        public static <T> T unsafeCallWhenOn(LegacyDistBridge dist, Supplier<Callable<T>> toCall) {
            if (dist == LegacyDistBridge.current() && toCall != null) {
                try {
                    Callable<T> c = toCall.get();
                    return c != null ? c.call() : null;
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
            return null;
        }

        public static <T> T safeCallWhenOn(LegacyDistBridge dist, Supplier<SafeCallable<T>> toCall) {
            if (dist == LegacyDistBridge.current() && toCall != null) {
                try {
                    Callable<T> c = toCall.get();
                    return c != null ? c.call() : null;
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
            return null;
        }
    }

    public interface ITag<V> extends Iterable<V> {
        TagKey<V> getKey();
        boolean contains(V value);
        boolean isEmpty();
        java.util.stream.Stream<V> stream();
    }

    public interface ITagManager<V> {
        ITag<V> getTag(TagKey<V> name);
        boolean isKnownTagName(TagKey<V> name);
    }

    public interface IForgeRegistry<V> extends Iterable<V> {
        ResourceKey<Registry<V>> getRegistryKey();
        Registry<V> asVanillaRegistry();
        Identifier getKey(V value);
        V getValue(Identifier key);
        boolean containsKey(Identifier key);
        Collection<V> getValues();
        Set<Identifier> getKeys();
        Optional<net.minecraft.core.Holder<V>> getHolder(V value);
        Optional<net.minecraft.core.Holder<V>> getHolder(Identifier key);
        ITagManager<V> tags();

        default com.mojang.serialization.Codec<V> getCodec() {
            Registry<V> reg = asVanillaRegistry();
            return reg != null ? reg.byNameCodec() : null;
        }

        static <V> IForgeRegistry<V> wrap(Registry<V> registry, ResourceKey<Registry<V>> key) {
            return new IForgeRegistry<>() {
                @Override public ResourceKey<Registry<V>> getRegistryKey() { return key != null ? key : (registry != null ? (ResourceKey) registry.key() : null); }
                @Override public Registry<V> asVanillaRegistry() { return registry; }
                @Override public Identifier getKey(V value) { return registry != null ? registry.getKey(value) : null; }
                @Override public V getValue(Identifier k) { return registry != null && k != null ? registry.getValue(k) : null; }
                @Override public boolean containsKey(Identifier k) { return registry != null && k != null && registry.containsKey(k); }
                @Override public Collection<V> getValues() { return registry != null ? registry.stream().toList() : List.of(); }
                @Override public Set<Identifier> getKeys() { return registry != null ? registry.keySet() : Set.of(); }
                @Override public Optional<net.minecraft.core.Holder<V>> getHolder(V value) { return registry != null && value != null ? Optional.of(registry.wrapAsHolder(value)) : Optional.empty(); }
                @Override public Optional<net.minecraft.core.Holder<V>> getHolder(Identifier k) { return registry != null && k != null ? registry.get(k).map(h -> h) : Optional.empty(); }
                @Override public ITagManager<V> tags() {
                    return new ITagManager<>() {
                        @Override public ITag<V> getTag(TagKey<V> name) {
                            return new ITag<>() {
                                @Override public TagKey<V> getKey() { return name; }
                                @Override public boolean contains(V value) { return registry != null && name != null && value != null && registry.wrapAsHolder(value).is(name); }
                                @Override public boolean isEmpty() { return true; }
                                @Override public java.util.stream.Stream<V> stream() { return java.util.stream.Stream.empty(); }
                                @Override public java.util.Iterator<V> iterator() { return Collections.emptyIterator(); }
                            };
                        }
                        @Override public boolean isKnownTagName(TagKey<V> name) { return false; }
                    };
                }
                @Override public java.util.Iterator<V> iterator() { return registry != null ? registry.iterator() : Collections.emptyIterator(); }
            };
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static final class ForgeRegistriesShim {
        private ForgeRegistriesShim() {}
        public static final IForgeRegistry<Block> BLOCKS = IForgeRegistry.wrap(BuiltInRegistries.BLOCK, Registries.BLOCK);
        public static final IForgeRegistry<Item> ITEMS = IForgeRegistry.wrap(BuiltInRegistries.ITEM, Registries.ITEM);
        public static final IForgeRegistry<Fluid> FLUIDS = IForgeRegistry.wrap(BuiltInRegistries.FLUID, Registries.FLUID);
        public static final IForgeRegistry<EntityType<?>> ENTITY_TYPES = IForgeRegistry.wrap((Registry) BuiltInRegistries.ENTITY_TYPE, (ResourceKey) Registries.ENTITY_TYPE);
        public static final IForgeRegistry<?> BLOCK_ENTITY_TYPES = IForgeRegistry.wrap((Registry) BuiltInRegistries.BLOCK_ENTITY_TYPE, (ResourceKey) Registries.BLOCK_ENTITY_TYPE);
        public static final IForgeRegistry<?> MOB_EFFECTS = IForgeRegistry.wrap((Registry) BuiltInRegistries.MOB_EFFECT, (ResourceKey) Registries.MOB_EFFECT);
        public static final IForgeRegistry<?> POTIONS = IForgeRegistry.wrap((Registry) BuiltInRegistries.POTION, (ResourceKey) Registries.POTION);
        public static final IForgeRegistry<?> PARTICLE_TYPES = IForgeRegistry.wrap((Registry) BuiltInRegistries.PARTICLE_TYPE, (ResourceKey) Registries.PARTICLE_TYPE);
        public static final IForgeRegistry<?> MENU_TYPES = IForgeRegistry.wrap((Registry) BuiltInRegistries.MENU, (ResourceKey) Registries.MENU);
        public static final IForgeRegistry<?> RECIPE_TYPES = IForgeRegistry.wrap((Registry) BuiltInRegistries.RECIPE_TYPE, (ResourceKey) Registries.RECIPE_TYPE);
        public static final IForgeRegistry<?> RECIPE_SERIALIZERS = IForgeRegistry.wrap((Registry) BuiltInRegistries.RECIPE_SERIALIZER, (ResourceKey) Registries.RECIPE_SERIALIZER);
        public static final IForgeRegistry<?> ATTRIBUTES = IForgeRegistry.wrap((Registry) BuiltInRegistries.ATTRIBUTE, (ResourceKey) Registries.ATTRIBUTE);
        public static final IForgeRegistry<SoundEvent> SOUND_EVENTS = IForgeRegistry.wrap(BuiltInRegistries.SOUND_EVENT, Registries.SOUND_EVENT);
        public static final IForgeRegistry<?> FEATURES = IForgeRegistry.wrap((Registry) BuiltInRegistries.FEATURE_TYPE, (ResourceKey) Registries.FEATURE);
        public static final IForgeRegistry<?> POI_TYPES = IForgeRegistry.wrap((Registry) BuiltInRegistries.POINT_OF_INTEREST_TYPE, (ResourceKey) Registries.POINT_OF_INTEREST_TYPE);
        public static final IForgeRegistry<?> VILLAGER_PROFESSIONS = IForgeRegistry.wrap((Registry) BuiltInRegistries.VILLAGER_PROFESSION, (ResourceKey) Registries.VILLAGER_PROFESSION);
        public static final IForgeRegistry<?> MEMORY_MODULE_TYPES = IForgeRegistry.wrap((Registry) BuiltInRegistries.MEMORY_MODULE_TYPE, (ResourceKey) Registries.MEMORY_MODULE_TYPE);
        public static final IForgeRegistry<?> SENSOR_TYPES = IForgeRegistry.wrap((Registry) BuiltInRegistries.SENSOR_TYPE, (ResourceKey) Registries.SENSOR_TYPE);
        public static final IForgeRegistry<?> ACTIVITIES = IForgeRegistry.wrap((Registry) BuiltInRegistries.ACTIVITY, (ResourceKey) Registries.ACTIVITY);
        public static final IForgeRegistry<?> COMMAND_ARGUMENT_TYPES = IForgeRegistry.wrap((Registry) BuiltInRegistries.COMMAND_ARGUMENT_TYPE, (ResourceKey) Registries.COMMAND_ARGUMENT_TYPE);
        public static final IForgeRegistry<?> ENTITY_DATA_SERIALIZERS = IForgeRegistry.wrap((Registry) NeoForgeRegistries.ENTITY_DATA_SERIALIZERS, (ResourceKey) NeoForgeRegistries.Keys.ENTITY_DATA_SERIALIZERS);
        public static final IForgeRegistry<?> FLUID_TYPES = IForgeRegistry.wrap(null, (ResourceKey) NeoForgeRegistries.Keys.FLUID_TYPES);
        public static final IForgeRegistry<?> BIOME_MODIFIER_SERIALIZERS = IForgeRegistry.wrap(null, (ResourceKey) NeoForgeRegistries.Keys.BIOME_MODIFIER_SERIALIZERS);
        public static final IForgeRegistry<?> GLOBAL_LOOT_MODIFIER_SERIALIZERS = IForgeRegistry.wrap(null, (ResourceKey) NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS);
        public static final IForgeRegistry<?> STRUCTURE_MODIFIER_SERIALIZERS = IForgeRegistry.wrap(null, (ResourceKey) NeoForgeRegistries.Keys.STRUCTURE_MODIFIER_SERIALIZERS);
        public static final IForgeRegistry<?> LOOT_CONDITION_TYPES = IForgeRegistry.wrap((Registry) BuiltInRegistries.LOOT_CONDITION_TYPE, (ResourceKey) Registries.LOOT_CONDITION_TYPE);
        public static final IForgeRegistry<?> LOOT_FUNCTION_TYPES = IForgeRegistry.wrap((Registry) BuiltInRegistries.LOOT_FUNCTION_TYPE, (ResourceKey) Registries.LOOT_FUNCTION_TYPE);
        public static final IForgeRegistry<?> WORLD_CARVERS = IForgeRegistry.wrap(null, (ResourceKey) Registries.CARVER);
        public static final IForgeRegistry<?> PAINTING_VARIANTS = IForgeRegistry.wrap(null, (ResourceKey) Registries.PAINTING_VARIANT);
        public static final IForgeRegistry<?> BANNER_PATTERNS = IForgeRegistry.wrap(null, (ResourceKey) Registries.BANNER_PATTERN);
        public static final IForgeRegistry<?> ENCHANTMENTS = IForgeRegistry.wrap(null, (ResourceKey) Registries.ENCHANTMENT);

        public static final class Keys {
            private Keys() {}
            public static final ResourceKey<Registry<Block>> BLOCKS = Registries.BLOCK;
            public static final ResourceKey<Registry<Item>> ITEMS = Registries.ITEM;
            public static final ResourceKey<Registry<Fluid>> FLUIDS = Registries.FLUID;
            public static final ResourceKey<Registry<EntityType<?>>> ENTITY_TYPES = Registries.ENTITY_TYPE;
            public static final ResourceKey<?> BLOCK_ENTITY_TYPES = Registries.BLOCK_ENTITY_TYPE;
            public static final ResourceKey<?> MOB_EFFECTS = Registries.MOB_EFFECT;
            public static final ResourceKey<?> POTIONS = Registries.POTION;
            public static final ResourceKey<?> PARTICLE_TYPES = Registries.PARTICLE_TYPE;
            public static final ResourceKey<?> MENU_TYPES = Registries.MENU;
            public static final ResourceKey<?> SOUND_EVENTS = Registries.SOUND_EVENT;
            public static final ResourceKey<?> FEATURES = Registries.FEATURE;
            public static final ResourceKey<?> POI_TYPES = Registries.POINT_OF_INTEREST_TYPE;
            public static final ResourceKey<?> VILLAGER_PROFESSIONS = Registries.VILLAGER_PROFESSION;
            public static final ResourceKey<Registry<FluidType>> FLUID_TYPES = NeoForgeRegistries.Keys.FLUID_TYPES;
            public static final ResourceKey<Registry<Object>> ENTITY_DATA_SERIALIZERS = NeoForgeRegistries.Keys.ENTITY_DATA_SERIALIZERS;
            public static final ResourceKey<Registry<Object>> GLOBAL_LOOT_MODIFIER_SERIALIZERS = NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS;
            public static final ResourceKey<Registry<Object>> BIOME_MODIFIER_SERIALIZERS = NeoForgeRegistries.Keys.BIOME_MODIFIER_SERIALIZERS;
            public static final ResourceKey<Registry<Object>> STRUCTURE_MODIFIER_SERIALIZERS = NeoForgeRegistries.Keys.STRUCTURE_MODIFIER_SERIALIZERS;
            public static final ResourceKey<?> BIOME_MODIFIERS = NeoForgeRegistries.Keys.BIOME_MODIFIERS;
            public static final ResourceKey<?> BANNER_PATTERNS = Registries.BANNER_PATTERN;
            public static final ResourceKey<?> ENCHANTMENTS = Registries.ENCHANTMENT;
        }
    }

    public interface BiomeModifier {
        enum Phase { BEFORE_EVERYTHING, ADD, REMOVE, MODIFY, AFTER_EVERYTHING }
        void modify(net.minecraft.core.Holder<Biome> biome, Phase phase, ModifiableBiomeInfo.BiomeInfo.Builder builder);
        MapCodec<? extends BiomeModifier> codec();
    }

    public static final class ModifiableBiomeInfo {
        public static final class BiomeInfo {
            public static final class Builder {
                private final MobSpawnSettingsBuilder mobSpawnSettings = new MobSpawnSettingsBuilder();
                private final BiomeGenerationSettingsBuilder generationSettings = new BiomeGenerationSettingsBuilder();
                public MobSpawnSettingsBuilder getMobSpawnSettings() { return mobSpawnSettings; }
                public BiomeGenerationSettingsBuilder getGenerationSettings() { return generationSettings; }
                public BiomeSpecialEffectsBuilder getSpecialEffects() { return new BiomeSpecialEffectsBuilder(); }
            }
        }
    }

    public static class MobSpawnSettingsBuilder {
        public MobSpawnSettingsBuilder addSpawn(net.minecraft.world.entity.MobCategory cat, Object spawnerData) { return this; }
        public List<Object> getSpawner(net.minecraft.world.entity.MobCategory cat) { return Collections.emptyList(); }
    }

    public static class BiomeGenerationSettingsBuilder {
        public BiomeGenerationSettingsBuilder addFeature(Object step, net.minecraft.core.Holder<?> feature) { return this; }
    }

    public interface StructureModifier {
        enum Phase { BEFORE_EVERYTHING, ADD, REMOVE, MODIFY, AFTER_EVERYTHING }
        void modify(net.minecraft.core.Holder<?> structure, Phase phase, ModifiableStructureInfo.StructureInfo.Builder builder);
        MapCodec<? extends StructureModifier> codec();
    }

    public static final class ModifiableStructureInfo {
        public static final class StructureInfo {
            public static final class Builder {
                private final StructureSettingsBuilder structureSettings = new StructureSettingsBuilder();
                public StructureSettingsBuilder getStructureSettings() { return structureSettings; }
            }
        }
    }

    public static class StructureSettingsBuilder {
        public StructureSpawnOverrideBuilder getSpawnOverrides(net.minecraft.world.entity.MobCategory cat) { return new StructureSpawnOverrideBuilder(); }
        public StructureSpawnOverrideBuilder getOrAddSpawnOverrides(net.minecraft.world.entity.MobCategory cat) { return getSpawnOverrides(cat); }
        public static class StructureSpawnOverrideBuilder {
            public void addSpawn(Object spawnerData) {}
            public void addSpawn(net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData spawnerData) {}
        }
    }

    public static final class ItemHandlerHelper {
        private ItemHandlerHelper() {}
        public static ItemStack insertItem(IItemHandler dest, ItemStack stack, boolean simulate) { return stack; }
        public static ItemStack insertItemStacked(IItemHandler inv, ItemStack stack, boolean simulate) { return stack; }
        public static void giveItemToPlayer(Player player, ItemStack stack) { if (player != null && !stack.isEmpty()) player.getInventory().add(stack); }
        public static void giveItemToPlayer(Player player, ItemStack stack, int preferredSlot) { giveItemToPlayer(player, stack); }
        public static boolean canItemStacksStack(ItemStack a, ItemStack b) { return !a.isEmpty() && !b.isEmpty() && ItemStack.isSameItemSameComponents(a, b); }
        public static boolean canItemStacksStackRelaxed(ItemStack a, ItemStack b) { return canItemStacksStack(a, b); }
        public static int calcRedstoneFromInventory(IItemHandler inv) { return 0; }
    }

    public static class ItemStackHandler implements IItemHandlerModifiable, INBTSerializable<net.minecraft.nbt.CompoundTag> {
        protected final ItemStack[] stacks;
        public ItemStackHandler() { this(1); }
        public ItemStackHandler(int size) { this.stacks = new ItemStack[Math.max(1, size)]; java.util.Arrays.fill(this.stacks, ItemStack.EMPTY); }
        @Override public int getSlots() { return stacks.length; }
        @Override public ItemStack getStackInSlot(int slot) { return slot >= 0 && slot < stacks.length ? stacks[slot] : ItemStack.EMPTY; }
        @Override public void setStackInSlot(int slot, ItemStack stack) { if (slot >= 0 && slot < stacks.length) stacks[slot] = stack != null ? stack : ItemStack.EMPTY; }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return stack; }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) { return ItemStack.EMPTY; }
        @Override public int getSlotLimit(int slot) { return 64; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return true; }
        @Override public net.minecraft.nbt.CompoundTag serializeNBT(net.minecraft.core.HolderLookup.Provider provider) { return new net.minecraft.nbt.CompoundTag(); }
        @Override public void deserializeNBT(net.minecraft.core.HolderLookup.Provider provider, net.minecraft.nbt.CompoundTag nbt) {}
        public net.minecraft.nbt.CompoundTag serializeNBT() { return serializeNBT(null); }
        public void deserializeNBT(net.minecraft.nbt.CompoundTag nbt) { deserializeNBT(null, nbt); }
    }

    public static class SlotItemHandler extends net.minecraft.world.inventory.Slot {
        public SlotItemHandler(IItemHandler itemHandler, int index, int xPosition, int yPosition) {
            super(new net.minecraft.world.SimpleContainer(1), 0, xPosition, yPosition);
        }
    }

    public static class SidedInvWrapper extends InvWrapper {
        public SidedInvWrapper(net.minecraft.world.WorldlyContainer inv, Direction side) { super(inv); }
        @SuppressWarnings("unchecked")
        public static LazyOptional<IItemHandlerModifiable>[] create(net.minecraft.world.WorldlyContainer inv, Direction... sides) {
            int len = sides != null ? sides.length : 0;
            LazyOptional<IItemHandlerModifiable>[] arr = new LazyOptional[len];
            for (int i = 0; i < len; i++) {
                arr[i] = LazyOptional.ofObject(new SidedInvWrapper(inv, sides[i]));
            }
            return arr;
        }
    }

    public static class CombinedInvWrapper implements IItemHandlerModifiable {
        public CombinedInvWrapper(IItemHandlerModifiable... itemHandlers) {}
        @Override public int getSlots() { return 0; }
        @Override public ItemStack getStackInSlot(int slot) { return ItemStack.EMPTY; }
        @Override public void setStackInSlot(int slot, ItemStack stack) {}
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return stack; }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) { return ItemStack.EMPTY; }
        @Override public int getSlotLimit(int slot) { return 64; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return false; }
    }

    public static final class EmptyHandler implements IItemHandlerModifiable {
        public static final IItemHandlerModifiable INSTANCE = new EmptyHandler();
        @Override public int getSlots() { return 0; }
        @Override public ItemStack getStackInSlot(int slot) { return ItemStack.EMPTY; }
        @Override public void setStackInSlot(int slot, ItemStack stack) {}
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return stack; }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) { return ItemStack.EMPTY; }
        @Override public int getSlotLimit(int slot) { return 0; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return false; }
    }

    public interface IFluidHandler {
        enum FluidAction { EXECUTE, SIMULATE }
        int getTanks();
        FluidStack getFluidInTank(int tank);
        int getTankCapacity(int tank);
        boolean isFluidValid(int tank, FluidStack stack);
        int fill(FluidStack resource, FluidAction action);
        FluidStack drain(FluidStack resource, FluidAction action);
        FluidStack drain(int maxDrain, FluidAction action);
    }

    public interface IFluidHandlerItem extends IFluidHandler {
        ItemStack getContainer();
    }

    public static class FluidTank implements IFluidHandler {
        protected FluidStack fluid = FluidStack.EMPTY;
        protected int capacity;
        public FluidTank(int capacity) { this.capacity = capacity; }
        public FluidTank(int capacity, Predicate<FluidStack> validator) { this.capacity = capacity; }
        @Override public int getTanks() { return 1; }
        @Override public FluidStack getFluidInTank(int tank) { return fluid; }
        @Override public int getTankCapacity(int tank) { return capacity; }
        @Override public boolean isFluidValid(int tank, FluidStack stack) { return true; }
        @Override public int fill(FluidStack resource, FluidAction action) { return 0; }
        @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
        @Override public FluidStack drain(int maxDrain, FluidAction action) { return FluidStack.EMPTY; }
        public FluidStack getFluid() { return fluid; }
        public int getFluidAmount() { return fluid != null ? fluid.getAmount() : 0; }
        public void setFluid(FluidStack stack) { this.fluid = stack != null ? stack : FluidStack.EMPTY; }
    }

    public static class FluidBucketWrapper implements IFluidHandlerItem {
        private final ItemStack container;
        public FluidBucketWrapper(ItemStack container) { this.container = container != null ? container : ItemStack.EMPTY; }
        @Override public ItemStack getContainer() { return container; }
        @Override public int getTanks() { return 1; }
        @Override public FluidStack getFluidInTank(int tank) { return FluidStack.EMPTY; }
        @Override public int getTankCapacity(int tank) { return 1000; }
        @Override public boolean isFluidValid(int tank, FluidStack stack) { return true; }
        @Override public int fill(FluidStack resource, FluidAction action) { return 0; }
        @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
        @Override public FluidStack drain(int maxDrain, FluidAction action) { return FluidStack.EMPTY; }
    }

    public interface IEnergyStorage {
        int receiveEnergy(int maxReceive, boolean simulate);
        int extractEnergy(int maxExtract, boolean simulate);
        int getEnergyStored();
        int getMaxEnergyStored();
        boolean canExtract();
        boolean canReceive();
    }

    public static class EnergyStorage implements IEnergyStorage {
        protected int energy;
        protected int capacity;
        public EnergyStorage(int capacity) { this(capacity, capacity, capacity, 0); }
        public EnergyStorage(int capacity, int maxTransfer) { this(capacity, maxTransfer, maxTransfer, 0); }
        public EnergyStorage(int capacity, int maxReceive, int maxExtract) { this(capacity, maxReceive, maxExtract, 0); }
        public EnergyStorage(int capacity, int maxReceive, int maxExtract, int energy) { this.capacity = capacity; this.energy = energy; }
        @Override public int receiveEnergy(int maxReceive, boolean simulate) { return 0; }
        @Override public int extractEnergy(int maxExtract, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return energy; }
        @Override public int getMaxEnergyStored() { return capacity; }
        @Override public boolean canExtract() { return true; }
        @Override public boolean canReceive() { return true; }
    }

    public static final class BrewingRecipeRegistry {
        private BrewingRecipeRegistry() {}
        public static boolean addRecipe(IBrewingRecipe recipe) { return true; }
        public static boolean addRecipe(Ingredient input, Ingredient ingredient, ItemStack output) { return true; }
    }

    public static final class TierSortingRegistry {
        private TierSortingRegistry() {}
        public static LegacyToolAndArmorItems.LegacyTier registerTier(LegacyToolAndArmorItems.LegacyTier tier, Identifier name, List<Object> after, List<Object> before) { return tier; }
        public static boolean isCorrectTierForDrops(LegacyToolAndArmorItems.LegacyTier tier, BlockState state) { return true; }
    }

    public interface IForgeShearable {}
    public interface ITeleporter {}
    public static class CustomLoaderBuilder<T> {}
    public static class ItemLayerModelBuilder<T> extends CustomLoaderBuilder<T> {}
    public static abstract class LanguageProvider {
        public LanguageProvider(Object output, String modid, String locale) {}
        protected abstract void addTranslations();
        public void add(Block key, String name) {}
        public void add(Item key, String name) {}
        public void add(String key, String value) {}
    }

    public static final class LogicalSidedProvider<T> {
        public static final LogicalSidedProvider<net.minecraft.util.thread.BlockableEventLoop<?>> WORKQUEUE =
                new LogicalSidedProvider<>();
        public static final LogicalSidedProvider<?> CLIENTWORLD = new LogicalSidedProvider<>();
        private LogicalSidedProvider() {}
        @SuppressWarnings("unchecked")
        public T get(LogicalSide side) {
            if (this == WORKQUEUE) {
                return (T) new net.minecraft.util.thread.ReentrantBlockableEventLoop<Runnable>("mc-bridge-workqueue", false) {
                    @Override public Runnable wrapRunnable(Runnable runnable) { return runnable; }
                    @Override protected boolean shouldRun(Runnable runnable) { return true; }
                    @Override protected Thread getRunningThread() { return Thread.currentThread(); }
                };
            }
            return null;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> java.util.Optional<net.minecraft.core.Holder.Reference<T>> getRegistryHolder(
            Registry<T> registry,
            ResourceKey<T> key
    ) {
        if (registry == null || key == null) {
            return java.util.Optional.empty();
        }
        try {
            return (java.util.Optional) registry.get(key.identifier());
        } catch (Throwable ignored) {
            return java.util.Optional.empty();
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> java.util.Optional<net.minecraft.core.Holder.Reference<T>> getRegistryHolderById(
            Registry<T> registry,
            Identifier id
    ) {
        if (registry == null || id == null) {
            return java.util.Optional.empty();
        }
        try {
            return (java.util.Optional) registry.get(id);
        } catch (Throwable ignored) {
            return java.util.Optional.empty();
        }
    }

    public static net.minecraft.world.level.block.state.BlockBehaviour.Properties blockPropsLootFrom(
            net.minecraft.world.level.block.state.BlockBehaviour.Properties props,
            java.util.function.Supplier<? extends Block> blockSupplier
    ) {
        return props;
    }

    public static net.minecraft.world.level.block.state.BlockBehaviour.Properties blockPropsDropsLike(
            net.minecraft.world.level.block.state.BlockBehaviour.Properties props,
            Block block
    ) {
        return props;
    }

    /** Backport for Forge 1.19.x {@code net.minecraftforge.common.PlantType}. */
    public static final class PlantType {
        private static final java.util.Map<String, PlantType> VALUES = new java.util.concurrent.ConcurrentHashMap<>();
        public static final PlantType PLAINS = get("plains");
        public static final PlantType DESERT = get("desert");
        public static final PlantType BEACH = get("beach");
        public static final PlantType CAVE = get("cave");
        public static final PlantType WATER = get("water");
        public static final PlantType NETHER = get("nether");
        public static final PlantType CROP = get("crop");

        private final String name;

        private PlantType(String name) {
            this.name = name;
        }

        public static PlantType get(String name) {
            String key = name != null ? name.toLowerCase(java.util.Locale.ROOT) : "plains";
            return VALUES.computeIfAbsent(key, PlantType::new);
        }

        public String getName() {
            return name;
        }
    }

    /** Backport for {@code net.minecraftforge.items.wrapper.EntityArmorInvWrapper}. */
    public static class EntityArmorInvWrapper implements IItemHandlerModifiable {
        private static final net.minecraft.world.entity.EquipmentSlot[] ARMOR_SLOTS = {
                net.minecraft.world.entity.EquipmentSlot.FEET,
                net.minecraft.world.entity.EquipmentSlot.LEGS,
                net.minecraft.world.entity.EquipmentSlot.CHEST,
                net.minecraft.world.entity.EquipmentSlot.HEAD
        };
        private final net.minecraft.world.entity.LivingEntity entity;

        public EntityArmorInvWrapper(net.minecraft.world.entity.LivingEntity entity) {
            this.entity = entity;
        }

        @Override public int getSlots() { return ARMOR_SLOTS.length; }
        @Override public ItemStack getStackInSlot(int slot) {
            return entity != null && slot >= 0 && slot < ARMOR_SLOTS.length ? entity.getItemBySlot(ARMOR_SLOTS[slot]) : ItemStack.EMPTY;
        }
        @Override public void setStackInSlot(int slot, ItemStack stack) {
            if (entity != null && slot >= 0 && slot < ARMOR_SLOTS.length) {
                entity.setItemSlot(ARMOR_SLOTS[slot], stack != null ? stack : ItemStack.EMPTY);
            }
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return stack; }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) { return ItemStack.EMPTY; }
        @Override public int getSlotLimit(int slot) { return 1; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return true; }
    }

    /** Backport for {@code net.minecraftforge.items.wrapper.EntityHandsInvWrapper}. */
    public static class EntityHandsInvWrapper implements IItemHandlerModifiable {
        private static final net.minecraft.world.entity.EquipmentSlot[] HAND_SLOTS = {
                net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                net.minecraft.world.entity.EquipmentSlot.OFFHAND
        };
        private final net.minecraft.world.entity.LivingEntity entity;

        public EntityHandsInvWrapper(net.minecraft.world.entity.LivingEntity entity) {
            this.entity = entity;
        }

        @Override public int getSlots() { return HAND_SLOTS.length; }
        @Override public ItemStack getStackInSlot(int slot) {
            return entity != null && slot >= 0 && slot < HAND_SLOTS.length ? entity.getItemBySlot(HAND_SLOTS[slot]) : ItemStack.EMPTY;
        }
        @Override public void setStackInSlot(int slot, ItemStack stack) {
            if (entity != null && slot >= 0 && slot < HAND_SLOTS.length) {
                entity.setItemSlot(HAND_SLOTS[slot], stack != null ? stack : ItemStack.EMPTY);
            }
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return stack; }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) { return ItemStack.EMPTY; }
        @Override public int getSlotLimit(int slot) { return 64; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return true; }
    }
}
