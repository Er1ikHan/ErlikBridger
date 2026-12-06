package io.github.mcbridge.shim.mc;

import com.mojang.datafixers.types.Type;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ARGB;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PathBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Common/server-safe Vanilla compatibility shims bridging types removed or redesigned between
 * MC 1.20.x–1.21.11 and MC 26.3.
 */
public final class LegacyVanillaTypesBridge {

    private LegacyVanillaTypesBridge() {}

    /** Compatibility replacement for {@code net.minecraft.world.InteractionResultHolder}. */
    public static final class InteractionResultHolder<T> {
        private final InteractionResult result;
        private final T object;

        public InteractionResultHolder(InteractionResult result, T object) {
            this.result = result;
            this.object = object;
        }

        public InteractionResult getResult() {
            return result;
        }

        public T getObject() {
            return object;
        }

        public static <T> InteractionResultHolder<T> success(T object) {
            return new InteractionResultHolder<>(InteractionResult.SUCCESS, object);
        }

        public static <T> InteractionResultHolder<T> consume(T object) {
            return new InteractionResultHolder<>(InteractionResult.CONSUME, object);
        }

        public static <T> InteractionResultHolder<T> pass(T object) {
            return new InteractionResultHolder<>(InteractionResult.PASS, object);
        }

        public static <T> InteractionResultHolder<T> fail(T object) {
            return new InteractionResultHolder<>(InteractionResult.FAIL, object);
        }

        public static <T> InteractionResultHolder<T> sidedSuccess(T object, boolean isClientSide) {
            return new InteractionResultHolder<>(InteractionResult.SUCCESS, object);
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.ItemInteractionResult}. */
    public enum ItemInteractionResult {
        SUCCESS(InteractionResult.SUCCESS),
        CONSUME(InteractionResult.CONSUME),
        CONSUME_PARTIAL(InteractionResult.CONSUME),
        PASS_TO_DEFAULT_BLOCK_INTERACTION(InteractionResult.PASS),
        SKIP_DEFAULT_BLOCK_INTERACTION(InteractionResult.PASS),
        FAIL(InteractionResult.FAIL);

        private final InteractionResult result;

        ItemInteractionResult(InteractionResult result) {
            this.result = result;
        }

        public boolean consumesAction() {
            return this == SUCCESS || this == CONSUME || this == CONSUME_PARTIAL;
        }

        public InteractionResult result() {
            return result;
        }

        public static ItemInteractionResult sidedSuccess(boolean isClientSide) {
            return SUCCESS;
        }
    }

    /** Compatibility replacement for {@code net.minecraft.util.FastColor}. */
    public static final class FastColor {
        private FastColor() {}

        public static final class ARGB32 {
            private ARGB32() {}

            public static int alpha(int color) {
                return ARGB.alpha(color);
            }

            public static int red(int color) {
                return ARGB.red(color);
            }

            public static int green(int color) {
                return ARGB.green(color);
            }

            public static int blue(int color) {
                return ARGB.blue(color);
            }

            public static int color(int a, int r, int g, int b) {
                return ARGB.color(a, r, g, b);
            }

            public static int color(int r, int g, int b) {
                return ARGB.color(r, g, b);
            }

            public static int color(int a, int rgb) {
                return ARGB.color(a, rgb);
            }

            public static int colorFromFloat(float a, float r, float g, float b) {
                return ARGB.colorFromFloat(a, r, g, b);
            }

            public static int multiply(int c1, int c2) {
                return ARGB.multiply(c1, c2);
            }

            public static int opaque(int color) {
                return ARGB.opaque(color);
            }
        }

        public static final class ABGR32 {
            private ABGR32() {}

            public static int alpha(int abgr) {
                return (abgr >>> 24) & 0xFF;
            }

            public static int red(int abgr) {
                return abgr & 0xFF;
            }

            public static int green(int abgr) {
                return (abgr >>> 8) & 0xFF;
            }

            public static int blue(int abgr) {
                return (abgr >>> 16) & 0xFF;
            }

            public static int color(int a, int b, int g, int r) {
                return (a << 24) | (b << 16) | (g << 8) | r;
            }

            public static int fromArgb32(int argb) {
                int a = (argb >>> 24) & 0xFF;
                int r = (argb >>> 16) & 0xFF;
                int g = (argb >>> 8) & 0xFF;
                int b = argb & 0xFF;
                return (a << 24) | (b << 16) | (g << 8) | r;
            }
        }
    }

    /** Compatibility factory for {@code net.minecraft.world.level.block.state.properties.DirectionProperty}. */
    public static final class DirectionPropertyHelper {
        private DirectionPropertyHelper() {}

        public static EnumProperty<Direction> create(String name) {
            return EnumProperty.create(name, Direction.class);
        }

        public static EnumProperty<Direction> create(String name, Predicate<Direction> filter) {
            return EnumProperty.create(name, Direction.class, filter);
        }

        public static EnumProperty<Direction> create(String name, Direction... values) {
            return EnumProperty.create(name, Direction.class, values);
        }

        public static EnumProperty<Direction> create(String name, Collection<Direction> values) {
            return EnumProperty.create(name, Direction.class, List.copyOf(values));
        }
    }

    /** Compatibility replacement for removed {@code net.minecraft.world.level.block.entity.BlockEntityType$Builder}. */
    public static final class BlockEntityTypeBuilder<T extends BlockEntity> {
        private final BlockEntityType.BlockEntitySupplier<? extends T> factory;
        private final Set<Block> validBlocks;

        private BlockEntityTypeBuilder(BlockEntityType.BlockEntitySupplier<? extends T> factory, Set<Block> validBlocks) {
            this.factory = factory;
            this.validBlocks = validBlocks;
        }

        public static <T extends BlockEntity> BlockEntityTypeBuilder<T> of(
                BlockEntityType.BlockEntitySupplier<? extends T> supplier,
                Block... validBlocks
        ) {
            return new BlockEntityTypeBuilder<>(supplier, Set.of(validBlocks));
        }

        public BlockEntityType<T> build(Type<?> datafixerType) {
            return createBlockEntityType(factory, validBlocks);
        }
    }

    public static <T extends net.minecraft.world.level.block.entity.BlockEntity> BlockEntityType<T> createBlockEntityType(
            BlockEntityType.BlockEntitySupplier<? extends T> factory,
            net.minecraft.world.level.block.Block... validBlocks
    ) {
        Set<net.minecraft.world.level.block.Block> set = new java.util.HashSet<>();
        if (validBlocks != null) {
            for (net.minecraft.world.level.block.Block b : validBlocks) {
                if (b != null) {
                    set.add(b);
                }
            }
        }
        return createBlockEntityType(factory, java.util.Collections.unmodifiableSet(set));
    }

    public static <T extends net.minecraft.world.level.block.entity.BlockEntity> BlockEntityType<T> createBlockEntityType(
            BlockEntityType.BlockEntitySupplier<? extends T> factory,
            Set<net.minecraft.world.level.block.Block> validBlocks
    ) {
        try {
            return new BlockEntityType<>(factory, validBlocks);
        } catch (IllegalStateException ex) {
            if (BuiltInRegistries.BLOCK_ENTITY_TYPE instanceof MappedRegistry<?> mapped
                    && ensureIntrusiveHolders(mapped)) {
                return new BlockEntityType<>(factory, validBlocks);
            }
            throw ex;
        }
    }

    private static boolean ensureIntrusiveHolders(MappedRegistry<?> registry) {
        try {
            Field f = MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");
            f.setAccessible(true);
            if (f.get(registry) == null) {
                f.set(registry, new IdentityHashMap<>());
            }
            return true;
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    /** Helper bridge for {@code GameRules.getBoolean(GameRule)} -> 26.3 {@code GameRules.get(GameRule)}. */
    public static final class GameRulesHelper {
        private GameRulesHelper() {}

        public static boolean getBoolean(GameRules rules, GameRule<Boolean> rule) {
            if (rules == null || rule == null) {
                return false;
            }
            Boolean val = rules.get(rule);
            return Boolean.TRUE.equals(val);
        }

        public static int getInt(GameRules rules, GameRule<Integer> rule) {
            if (rules == null || rule == null) {
                return 0;
            }
            Integer val = rules.get(rule);
            return val != null ? val : 0;
        }
    }

    /** Compatibility replacement for {@code net.minecraft.util.KeyDispatchDataCodec}. */
    public record KeyDispatchDataCodec<A>(MapCodec<A> codec) {
        public KeyDispatchDataCodec(Codec<A> legacyCodec) {
            this(legacyCodec != null ? MapCodec.assumeMapUnsafe(legacyCodec) : null);
        }

        public static <A> KeyDispatchDataCodec<A> of(MapCodec<A> codec) {
            return new KeyDispatchDataCodec<>(codec);
        }

        public static <A> KeyDispatchDataCodec<A> of(Codec<A> codec) {
            return new KeyDispatchDataCodec<>(codec);
        }

        public Codec<A> legacyCodec() {
            return codec != null ? codec.codec() : null;
        }

        public Codec<A> f_216232_() {
            return legacyCodec();
        }
    }

    /** Compatibility replacement for {@code net.minecraft.world.level.levelgen.structure.StructurePieceAccessor}. */
    public interface StructurePieceAccessor {
        void addPiece(StructurePiece piece);

        StructurePiece findCollisionPiece(BoundingBox box);
    }

    /** Bridge mixin interface exposing 1.20/1.21 {@code StructurePiece.addChildren(StructurePiece, StructurePieceAccessor, RandomSource)}. */
    public interface LegacyStructurePiece {
        default void addChildren(
                StructurePiece piece,
                StructurePieceAccessor accessor,
                net.minecraft.util.RandomSource random
        ) {
            if (this instanceof StructurePiece self
                    && accessor instanceof net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder builder) {
                self.addChildren(piece, builder, random);
            }
        }
    }

    /**
     * Compatibility helpers for pre-26.3 {@code ContextAwarePredicate} (remapped directly to MC 26.3's
     * {@link net.minecraft.core.Holder}{@code <LootItemCondition>}) and {@code EntityPredicate.ADVANCEMENT_CODEC}.
     */
    public static final class ContextAwarePredicate {
        private static final LootItemCondition ALWAYS_TRUE = new LootItemCondition() {
            @Override
            public MapCodec<? extends LootItemCondition> codec() {
                return MapCodec.unit(this);
            }

            @Override
            public boolean test(LootContext context) {
                return true;
            }
        };

        public static final net.minecraft.core.Holder<LootItemCondition> ANY =
                net.minecraft.core.Holder.direct(ALWAYS_TRUE);

        private static final Codec<List<LootItemCondition>> LEGACY_LIST_CODEC = LootItemCondition.DIRECT_CODEC.listOf();

        public static final Codec<net.minecraft.core.Holder<LootItemCondition>> ADVANCEMENT_CODEC = new Codec<>() {
            @Override
            public <T> com.mojang.serialization.DataResult<com.mojang.datafixers.util.Pair<net.minecraft.core.Holder<LootItemCondition>, T>> decode(
                    com.mojang.serialization.DynamicOps<T> ops,
                    T input
            ) {
                var asList = LEGACY_LIST_CODEC.decode(ops, input);
                if (asList.result().isPresent()) {
                    var pair = asList.result().get();
                    return com.mojang.serialization.DataResult.success(
                            com.mojang.datafixers.util.Pair.of(ofList(pair.getFirst()), pair.getSecond()));
                }
                var asSingle = LootItemCondition.DIRECT_CODEC.decode(ops, input);
                if (asSingle.result().isPresent()) {
                    var pair = asSingle.result().get();
                    return com.mojang.serialization.DataResult.success(
                            com.mojang.datafixers.util.Pair.of(net.minecraft.core.Holder.direct(pair.getFirst()), pair.getSecond()));
                }
                var asEntity = net.minecraft.advancements.predicates.entity.EntityPredicate.CODEC.decode(ops, input);
                if (asEntity.result().isPresent()) {
                    var pair = asEntity.result().get();
                    return com.mojang.serialization.DataResult.success(
                            com.mojang.datafixers.util.Pair.of(
                                    net.minecraft.advancements.predicates.entity.EntityPredicate.wrap(pair.getFirst()),
                                    pair.getSecond()));
                }
                return com.mojang.serialization.DataResult.success(
                        com.mojang.datafixers.util.Pair.of(ANY, ops.empty()));
            }

            @Override
            public <T> com.mojang.serialization.DataResult<T> encode(
                    net.minecraft.core.Holder<LootItemCondition> input,
                    com.mojang.serialization.DynamicOps<T> ops,
                    T prefix
            ) {
                if (input == null || input == ANY || input.value() == ALWAYS_TRUE) {
                    return com.mojang.serialization.DataResult.success(ops.emptyList());
                }
                return LootItemCondition.DIRECT_CODEC.encode(input.value(), ops, prefix);
            }
        };

        public static final Codec<net.minecraft.core.Holder<LootItemCondition>> CODEC = ADVANCEMENT_CODEC;

        private ContextAwarePredicate() {}

        public static net.minecraft.core.Holder<LootItemCondition> create(LootItemCondition... conditions) {
            if (conditions == null || conditions.length == 0) {
                return ANY;
            }
            return ofList(List.of(conditions));
        }

        public static net.minecraft.core.Holder<LootItemCondition> ofList(List<LootItemCondition> conditions) {
            if (conditions == null || conditions.isEmpty()) {
                return ANY;
            }
            if (conditions.size() == 1 && conditions.get(0) != null) {
                return net.minecraft.core.Holder.direct(conditions.get(0));
            }
            List<LootItemCondition> copy = List.copyOf(conditions);
            return net.minecraft.core.Holder.direct(new LootItemCondition() {
                @Override
                public MapCodec<? extends LootItemCondition> codec() {
                    return MapCodec.unit(this);
                }

                @Override
                public boolean test(LootContext context) {
                    for (LootItemCondition condition : copy) {
                        if (condition != null && !condition.test(context)) {
                            return false;
                        }
                    }
                    return true;
                }
            });
        }

        public static boolean matches(net.minecraft.core.Holder<?> holder, LootContext context) {
            if (holder == null || !holder.isBound()) {
                return true;
            }
            Object val = holder.value();
            return !(val instanceof LootItemCondition cond) || cond.test(context);
        }

        public static void validate(net.minecraft.core.Holder<?> holder, net.minecraft.world.level.storage.loot.ValidationContext context) {
            // Direct legacy wrapper predicates need no extra registry validation.
        }
    }

    /** Lazy holder for pre-26.3 {@code EntityDataSerializers} removed in MC 26.3. */
    public static final class LegacyEntityDataSerializers {
        private static final java.util.concurrent.atomic.AtomicInteger SYNTHETIC_SERIALIZER_SEQ =
                new java.util.concurrent.atomic.AtomicInteger();

        public static final net.minecraft.network.syncher.EntityDataSerializer<Optional<java.util.UUID>> OPTIONAL_UUID =
                net.minecraft.network.syncher.EntityDataSerializer.forValueType(
                        net.minecraft.network.codec.ByteBufCodecs.optional(net.minecraft.core.UUIDUtil.STREAM_CODEC));

        public static final net.minecraft.network.syncher.EntityDataSerializer<net.minecraft.nbt.CompoundTag> COMPOUND_TAG =
                new net.minecraft.network.syncher.EntityDataSerializer<>() {
                    @Override
                    public net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.RegistryFriendlyByteBuf, net.minecraft.nbt.CompoundTag> codec() {
                        return net.minecraft.network.codec.ByteBufCodecs.TRUSTED_COMPOUND_TAG;
                    }

                    @Override
                    public net.minecraft.nbt.CompoundTag copy(net.minecraft.nbt.CompoundTag value) {
                        return value != null ? value.copy() : new net.minecraft.nbt.CompoundTag();
                    }
                };

        static {
            ensureRegisteredAndAdapted(
                    net.minecraft.resources.Identifier.fromNamespaceAndPath("mc_bridge", "optional_uuid"),
                    OPTIONAL_UUID
            );
            ensureRegisteredAndAdapted(
                    net.minecraft.resources.Identifier.fromNamespaceAndPath("mc_bridge", "compound_tag"),
                    COMPOUND_TAG
            );
        }

        /** Ensures custom and legacy 1.20.1 {@code EntityDataSerializer} instances have a MC 26.3 codec and vanilla ID. */
        public static <T> net.minecraft.network.syncher.EntityDataSerializer<T> ensureRegisteredAndAdapted(
                net.minecraft.network.syncher.EntityDataSerializer<T> serializer
        ) {
            return ensureRegisteredAndAdapted(null, serializer);
        }

        /** Adapts a legacy serializer if needed and registers it via Fabric's synced tracked-data registry when present. */
        @SuppressWarnings("unchecked")
        public static <T> net.minecraft.network.syncher.EntityDataSerializer<T> ensureRegisteredAndAdapted(
                net.minecraft.resources.Identifier id,
                net.minecraft.network.syncher.EntityDataSerializer<T> serializer
        ) {
            if (serializer == null) {
                return null;
            }
            net.minecraft.network.syncher.EntityDataSerializer<T> effective = serializer;
            if (!hasConcreteCodecMethod(serializer.getClass())) {
                final java.lang.reflect.Method writeMethod = findMethodOnHierarchy(
                        serializer.getClass(),
                        "write",
                        net.minecraft.network.FriendlyByteBuf.class,
                        Object.class
                );
                final java.lang.reflect.Method readMethod = findMethodOnHierarchy(
                        serializer.getClass(),
                        "read",
                        net.minecraft.network.FriendlyByteBuf.class
                );
                if (writeMethod != null && readMethod != null) {
                    writeMethod.setAccessible(true);
                    readMethod.setAccessible(true);
                    final net.minecraft.network.syncher.EntityDataSerializer<T> delegate = serializer;
                    final net.minecraft.network.codec.StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, T> codec =
                            net.minecraft.network.codec.StreamCodec.of(
                                    (buf, value) -> {
                                        try {
                                            writeMethod.invoke(delegate, buf, value);
                                        } catch (Throwable t) {
                                            throw new RuntimeException("Legacy EntityDataSerializer write failed", t);
                                        }
                                    },
                                    buf -> {
                                        try {
                                            return (T) readMethod.invoke(delegate, buf);
                                        } catch (Throwable t) {
                                            throw new RuntimeException("Legacy EntityDataSerializer read failed", t);
                                        }
                                    }
                            );
                    effective = new net.minecraft.network.syncher.EntityDataSerializer<>() {
                        @Override
                        public net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.RegistryFriendlyByteBuf, T> codec() {
                            return codec;
                        }

                        @Override
                        public T copy(T value) {
                            return delegate.copy(value);
                        }
                    };
                }
            }
            try {
                if (net.minecraft.network.syncher.EntityDataSerializers.getSerializedId(effective) < 0) {
                    net.minecraft.resources.Identifier regId = id != null
                            ? id
                            : net.minecraft.resources.Identifier.fromNamespaceAndPath(
                                    "mc_bridge", "serializer_" + SYNTHETIC_SERIALIZER_SEQ.incrementAndGet());
                    try {
                        if (net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityDataRegistry.get(regId) != null) {
                            regId = net.minecraft.resources.Identifier.fromNamespaceAndPath(
                                    regId.getNamespace(),
                                    regId.getPath() + "_" + SYNTHETIC_SERIALIZER_SEQ.incrementAndGet()
                            );
                        }
                        net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityDataRegistry.register(regId, effective);
                    } catch (Throwable fabricUnavailable) {
                        net.minecraft.network.syncher.EntityDataSerializers.registerSerializer(effective);
                    }
                }
            } catch (Throwable ignored) {
            }
            return effective;
        }

        private static boolean hasConcreteCodecMethod(Class<?> cls) {
            try {
                java.lang.reflect.Method m = cls.getMethod("codec");
                return !java.lang.reflect.Modifier.isAbstract(m.getModifiers());
            } catch (Throwable ignored) {
                return false;
            }
        }

        private static java.lang.reflect.Method findMethodOnHierarchy(Class<?> cls, String name, Class<?>... params) {
            for (Class<?> cur = cls; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                try {
                    return cur.getDeclaredMethod(name, params);
                } catch (NoSuchMethodException ignored) {
                }
            }
            return null;
        }

        private LegacyEntityDataSerializers() {}
    }

    /** Compatibility placeholder for {@code net.minecraft.world.level.storage.loot.providers.number.NumberProvider}. */
    public interface NumberProvider {
        float getFloat(LootContext context);

        default int getInt(LootContext context) {
            return Math.round(getFloat(context));
        }

        default Set<?> getReferencedContextParams() {
            return Set.of();
        }
    }

    public static final class NumberProviders {
        public static final Codec<NumberProvider> CODEC = MapCodec.<NumberProvider>unit(() -> context -> 0.0f).codec();

        private NumberProviders() {}
    }

    /** Compatibility placeholder for {@code net.minecraft.world.level.block.entity.FuelValues}. */
    public static class FuelValues {
        public boolean isFuel(ItemStack stack) {
            return stack != null && !stack.isEmpty() && stack.has(DataComponents.DAMAGE);
        }

        public int burnDuration(ItemStack stack) {
            return 0;
        }

        public Set<?> fuelItems() {
            return Set.of();
        }
    }

    /** Compatibility placeholder for {@code net.minecraft.world.level.saveddata.SavedData$Factory}. */
    public record SavedDataFactory<T extends SavedData>(
            Supplier<T> constructor,
            BiFunction<Object, Object, T> deserializer,
            DataFixTypes type
    ) {
        public SavedDataFactory(Supplier<T> constructor, Function<Object, T> simpleDeserializer) {
            this(constructor, (tag, lookup) -> simpleDeserializer.apply(tag), null);
        }

        public SavedDataFactory(Supplier<T> constructor, BiFunction<Object, Object, T> deserializer) {
            this(constructor, deserializer, null);
        }
    }

    /** Compatibility placeholder for {@code net.minecraft.world.level.portal.DimensionTransition}. */
    public static final class DimensionTransition {
        @FunctionalInterface
        public interface PostDimensionTransition {
            void onTransition(Entity entity);
        }

        public static final PostDimensionTransition DO_NOTHING = entity -> {};
        public static final PostDimensionTransition PLAY_PORTAL_SOUND = entity -> {};

        private final ServerLevel newLevel;
        private final Vec3 pos;
        private final Vec3 speed;
        private final float yRot;
        private final float xRot;
        private final boolean missingRespawnBlock;
        private final PostDimensionTransition postDimensionTransition;

        public DimensionTransition(
                ServerLevel newLevel,
                Vec3 pos,
                Vec3 speed,
                float yRot,
                float xRot,
                PostDimensionTransition post
        ) {
            this(newLevel, pos, speed, yRot, xRot, false, post);
        }

        public DimensionTransition(
                ServerLevel newLevel,
                Vec3 pos,
                Vec3 speed,
                float yRot,
                float xRot,
                boolean missingRespawnBlock,
                PostDimensionTransition post
        ) {
            this.newLevel = newLevel;
            this.pos = pos;
            this.speed = speed;
            this.yRot = yRot;
            this.xRot = xRot;
            this.missingRespawnBlock = missingRespawnBlock;
            this.postDimensionTransition = post != null ? post : DO_NOTHING;
        }

        public ServerLevel newLevel() { return newLevel; }
        public Vec3 pos() { return pos; }
        public Vec3 speed() { return speed; }
        public float yRot() { return yRot; }
        public float xRot() { return xRot; }
        public boolean missingRespawnBlock() { return missingRespawnBlock; }
        public PostDimensionTransition postDimensionTransition() { return postDimensionTransition; }
    }

    /** Compatibility replacement for {@code net.minecraft.world.level.block.DirtPathBlock}. */
    public static class LegacyDirtPathBlock extends PathBlock {
        public LegacyDirtPathBlock(BlockBehaviour.Properties properties) {
            super(Blocks.DIRT, properties);
        }
    }

    /** Compatibility wrapper for {@code net.minecraft.util.random.SimpleWeightedRandomList} & {@code WeightedEntry}. */
    public interface WeightedEntry {
        int getWeight();

        static <T> Wrapper<T> wrap(T data, int weight) {
            return new Wrapper<>(data, Math.max(1, weight));
        }

        static <T> Wrapper<T> wrap(T data) {
            return new Wrapper<>(data, 1);
        }

        record Wrapper<T>(T data, int weight) implements WeightedEntry {
            @Override
            public int getWeight() {
                return weight;
            }

            public T getData() {
                return data;
            }

            public static <E> Codec<Wrapper<E>> codec(Codec<E> elementCodec) {
                if (elementCodec == null) {
                    return codecUnit(() -> new Wrapper<>(null, 1));
                }
                return com.mojang.serialization.codecs.RecordCodecBuilder.create(instance -> instance.group(
                        elementCodec.fieldOf("data").forGetter(Wrapper::data),
                        Codec.INT.optionalFieldOf("weight", 1).forGetter(Wrapper::getWeight)
                ).apply(instance, Wrapper::new));
            }
        }
    }

    public static class SimpleWeightedRandomList<E> {
        private final List<WeightedEntry.Wrapper<E>> items;

        SimpleWeightedRandomList(List<WeightedEntry.Wrapper<E>> items) {
            this.items = List.copyOf(items);
        }

        public static <E> SimpleWeightedRandomList<E> empty() {
            return new SimpleWeightedRandomList<>(List.of());
        }

        public static <E> Builder<E> builder() {
            return new Builder<>();
        }

        public boolean isEmpty() {
            return items.isEmpty();
        }

        public List<WeightedEntry.Wrapper<E>> unwrap() {
            return items;
        }

        public Optional<E> getRandomValue(Object random) {
            return items.isEmpty() ? Optional.empty() : Optional.ofNullable(items.get(0).data());
        }

        public static final class Builder<E> {
            private final List<WeightedEntry.Wrapper<E>> entries = new ArrayList<>();

            public Builder<E> add(E data) {
                return add(data, 1);
            }

            public Builder<E> add(E data, int weight) {
                entries.add(new WeightedEntry.Wrapper<>(data, Math.max(1, weight)));
                return this;
            }

            public SimpleWeightedRandomList<E> build() {
                return new SimpleWeightedRandomList<>(Collections.unmodifiableList(entries));
            }
        }
    }

    /** Compatibility stub for {@code net.minecraft.world.entity.Saddleable}. */
    public interface Saddleable {
        boolean isSaddleable();

        void equipSaddle(ItemStack stack, Object soundSource);

        boolean isSaddled();
    }

    /** Compatibility stub for {@code net.minecraft.world.item.alchemy.PotionBrewing}. */
    public static class PotionBrewing {
        public boolean hasMix(ItemStack input, ItemStack reagent) {
            return false;
        }

        public ItemStack mix(ItemStack reagent, ItemStack input) {
            return ItemStack.EMPTY;
        }

        public boolean isInput(ItemStack stack) {
            return false;
        }

        public boolean isIngredient(ItemStack stack) {
            return false;
        }

        public static final class Builder {
            public void addMix(net.minecraft.core.Holder<?> from, net.minecraft.world.item.Item ingredient, net.minecraft.core.Holder<?> to) {}

            public void addMix(Object from, Object ingredient, Object to) {}

            public void addStartMix(net.minecraft.world.item.Item ingredient, net.minecraft.core.Holder<?> potion) {}

            public void addStartMix(Object ingredient, Object potion) {}

            public void addContainer(Object item) {}

            public void addContainerRecipe(Object from, Object ingredient, Object to) {}

            public void addRecipe(io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.IBrewingRecipe recipe) {}

            public void addRecipe(
                    net.minecraft.world.item.crafting.Ingredient input,
                    net.minecraft.world.item.crafting.Ingredient ingredient,
                    ItemStack output
            ) {}
        }
    }

    /** Factory bridge for removed pre-1.21 public {@code ResourceLocation}/{@code Identifier} constructors. */
    public static final class IdentifierHelper {
        private IdentifierHelper() {}

        public static net.minecraft.resources.Identifier of(String namespace, String path) {
            return net.minecraft.resources.Identifier.fromNamespaceAndPath(
                    namespace != null ? namespace : "minecraft",
                    path != null ? path : ""
            );
        }

        public static net.minecraft.resources.Identifier parse(String location) {
            return location != null
                    ? net.minecraft.resources.Identifier.parse(location)
                    : net.minecraft.resources.Identifier.withDefaultNamespace("");
        }
    }

    private static final java.util.concurrent.atomic.AtomicInteger LEGACY_ENTITY_SEQ =
            new java.util.concurrent.atomic.AtomicInteger(1);

    /** Bridges 1.20/1.21 {@code EntityType.Builder.build(String)} to 26.3 {@code build(ResourceKey)}. */
    public static <T extends Entity> net.minecraft.world.entity.EntityType<T> buildEntityType(
            net.minecraft.world.entity.EntityType.Builder<T> builder,
            String id
    ) {
        net.minecraft.resources.Identifier loc = null;
        if (id != null && !id.isBlank()) {
            loc = net.minecraft.resources.Identifier.tryParse(id.contains(":") ? id : "mc_bridge:" + id.toLowerCase(java.util.Locale.ROOT));
        }
        if (loc == null) {
            loc = net.minecraft.resources.Identifier.fromNamespaceAndPath("mc_bridge", "entity_" + LEGACY_ENTITY_SEQ.getAndIncrement());
        }
        var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ENTITY_TYPE, loc);
        return builder.build(key);
    }

    /** Backports removed/private {@code EntityType.boatFactory/chestBoatFactory/raftFactory/chestRaftFactory}. */
    public static net.minecraft.world.entity.EntityType.EntityFactory<net.minecraft.world.entity.vehicle.boat.Boat> boatFactory(
            java.util.function.Supplier<net.minecraft.world.item.Item> dropItem
    ) {
        return (type, level) -> new net.minecraft.world.entity.vehicle.boat.Boat(type, level, dropItem);
    }

    public static net.minecraft.world.entity.EntityType.EntityFactory<net.minecraft.world.entity.vehicle.boat.ChestBoat> chestBoatFactory(
            java.util.function.Supplier<net.minecraft.world.item.Item> dropItem
    ) {
        return (type, level) -> new net.minecraft.world.entity.vehicle.boat.ChestBoat(type, level, dropItem);
    }

    public static net.minecraft.world.entity.EntityType.EntityFactory<net.minecraft.world.entity.vehicle.boat.Raft> raftFactory(
            java.util.function.Supplier<net.minecraft.world.item.Item> dropItem
    ) {
        return (type, level) -> new net.minecraft.world.entity.vehicle.boat.Raft(type, level, dropItem);
    }

    public static net.minecraft.world.entity.EntityType.EntityFactory<net.minecraft.world.entity.vehicle.boat.ChestRaft> chestRaftFactory(
            java.util.function.Supplier<net.minecraft.world.item.Item> dropItem
    ) {
        return (type, level) -> new net.minecraft.world.entity.vehicle.boat.ChestRaft(type, level, dropItem);
    }

    /** Backports removed pre-26.3 {@code ItemStackTemplate} constructor overloads. */
    public static net.minecraft.world.item.ItemStackTemplate createItemStackTemplate(
            net.minecraft.core.Holder<net.minecraft.world.item.Item> item
    ) {
        return new net.minecraft.world.item.ItemStackTemplate(item, 1, net.minecraft.core.component.DataComponentPatch.EMPTY);
    }

    public static net.minecraft.world.item.ItemStackTemplate createItemStackTemplate(
            net.minecraft.core.Holder<net.minecraft.world.item.Item> item,
            int count
    ) {
        return new net.minecraft.world.item.ItemStackTemplate(item, count, net.minecraft.core.component.DataComponentPatch.EMPTY);
    }

    public static net.minecraft.world.item.ItemStackTemplate createItemStackTemplate(
            net.minecraft.core.Holder<net.minecraft.world.item.Item> item,
            net.minecraft.core.component.DataComponentPatch patch
    ) {
        return new net.minecraft.world.item.ItemStackTemplate(item, 1, patch);
    }

    public static net.minecraft.world.item.ItemStackTemplate createItemStackTemplate(
            net.minecraft.world.item.Item item,
            int count,
            net.minecraft.core.component.DataComponentPatch patch
    ) {
        return new net.minecraft.world.item.ItemStackTemplate(
                net.minecraft.core.registries.BuiltInRegistries.ITEM.wrapAsHolder(item),
                count,
                patch
        );
    }

    /** Preserves legacy concrete return types for {@code RegistryFileCodec.create} and {@code RegistryFixedCodec.create}. */
    @SuppressWarnings("unchecked")
    public static <E> net.minecraft.core.registries.codec.RegistryFileCodec<E> createRegistryFileCodec(
            net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<E>> key,
            Codec<E> elementCodec,
            boolean allowInline
    ) {
        return (net.minecraft.core.registries.codec.RegistryFileCodec<E>) net.minecraft.core.registries.codec.RegistryFileCodec.create(key, elementCodec, allowInline);
    }

    public static <E> net.minecraft.core.registries.codec.RegistryFileCodec<E> createRegistryFileCodec(
            net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<E>> key,
            Codec<E> elementCodec
    ) {
        return createRegistryFileCodec(key, elementCodec, true);
    }

    @SuppressWarnings("unchecked")
    public static <E> net.minecraft.core.registries.codec.RegistryFixedCodec<E> createRegistryFixedCodec(
            net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<E>> key
    ) {
        return (net.minecraft.core.registries.codec.RegistryFixedCodec<E>) net.minecraft.core.registries.codec.RegistryFixedCodec.create(key);
    }

    /** Backports NeoForge {@code NonNullList.codecOf(Codec)} extension. */
    public static <E> Codec<net.minecraft.core.NonNullList<E>> nonNullListCodec(Codec<E> elementCodec) {
        return elementCodec.listOf().xmap(
                list -> {
                    net.minecraft.core.NonNullList<E> out = net.minecraft.core.NonNullList.createWithCapacity(list.size());
                    out.addAll(list);
                    return out;
                },
                java.util.function.Function.identity()
        );
    }

    /** Backports 5-arg {@code MapDecorationType} constructor to 26.3's 3-arg constructor. */
    public static net.minecraft.world.level.saveddata.maps.MapDecorationType createMapDecorationType(
            net.minecraft.resources.Identifier assetId,
            boolean showOnItemFrame,
            int mapColor,
            boolean trackCount,
            boolean explorationMapElement
    ) {
        return new net.minecraft.world.level.saveddata.maps.MapDecorationType(assetId, showOnItemFrame, trackCount);
    }

    /** Backports pre-26.3 6-arg {@code VillagerProfession} constructors to 26.3's 7-arg record constructor. */
    public static net.minecraft.world.entity.npc.villager.VillagerProfession createVillagerProfession(
            net.minecraft.network.chat.Component name,
            java.util.function.Predicate<net.minecraft.core.Holder<net.minecraft.world.entity.ai.village.poi.PoiType>> heldJobSite,
            java.util.function.Predicate<net.minecraft.core.Holder<net.minecraft.world.entity.ai.village.poi.PoiType>> acquirableJobSite,
            com.google.common.collect.ImmutableSet<net.minecraft.world.item.Item> requestedItems,
            com.google.common.collect.ImmutableSet<net.minecraft.world.level.block.Block> secondaryPoi,
            net.minecraft.sounds.SoundEvent workSound
    ) {
        return new net.minecraft.world.entity.npc.villager.VillagerProfession(
                name != null ? name : net.minecraft.network.chat.Component.literal("none"),
                heldJobSite,
                acquirableJobSite,
                requestedItems,
                secondaryPoi,
                workSound,
                it.unimi.dsi.fastutil.ints.Int2ObjectMaps.emptyMap()
        );
    }

    public static net.minecraft.world.entity.npc.villager.VillagerProfession createVillagerProfession(
            String name,
            java.util.function.Predicate<net.minecraft.core.Holder<net.minecraft.world.entity.ai.village.poi.PoiType>> heldJobSite,
            java.util.function.Predicate<net.minecraft.core.Holder<net.minecraft.world.entity.ai.village.poi.PoiType>> acquirableJobSite,
            com.google.common.collect.ImmutableSet<net.minecraft.world.item.Item> requestedItems,
            com.google.common.collect.ImmutableSet<net.minecraft.world.level.block.Block> secondaryPoi,
            net.minecraft.sounds.SoundEvent workSound
    ) {
        return createVillagerProfession(
                net.minecraft.network.chat.Component.translatable("entity.minecraft.villager." + (name != null ? name : "none")),
                heldJobSite,
                acquirableJobSite,
                requestedItems,
                secondaryPoi,
                workSound
        );
    }

    /** Backports removed pre-26.3 {@code ChatFormatting} helpers ({@code getColor}, {@code getId}, {@code isColor}, {@code isFormat}, {@code getName}). */
    public static Integer chatFormattingColor(net.minecraft.ChatFormatting fmt) {
        if (fmt == null) {
            return null;
        }
        return switch (fmt) {
            case BLACK -> 0x000000;
            case DARK_BLUE -> 0x0000AA;
            case DARK_GREEN -> 0x00AA00;
            case DARK_AQUA -> 0x00AAAA;
            case DARK_RED -> 0xAA0000;
            case DARK_PURPLE -> 0xAA00AA;
            case GOLD -> 0xFFAA00;
            case GRAY -> 0xAAAAAA;
            case DARK_GRAY -> 0x555555;
            case BLUE -> 0x5555FF;
            case GREEN -> 0x55FF55;
            case AQUA -> 0x55FFFF;
            case RED -> 0xFF5555;
            case LIGHT_PURPLE -> 0xFF55FF;
            case YELLOW -> 0xFFFF55;
            case WHITE -> 0xFFFFFF;
            default -> null;
        };
    }

    public static int chatFormattingId(net.minecraft.ChatFormatting fmt) {
        return chatFormattingColor(fmt) != null ? fmt.ordinal() : -1;
    }

    public static boolean chatFormattingIsColor(net.minecraft.ChatFormatting fmt) {
        return chatFormattingColor(fmt) != null;
    }

    public static boolean chatFormattingIsFormat(net.minecraft.ChatFormatting fmt) {
        return fmt != null && chatFormattingColor(fmt) == null && fmt != net.minecraft.ChatFormatting.RESET;
    }

    public static String chatFormattingName(net.minecraft.ChatFormatting fmt) {
        return fmt != null ? fmt.name().toLowerCase(java.util.Locale.ROOT) : "reset";
    }

    /** Backport for removed pre-26.3 {@code ServerboundSwingPacket} using {@link net.minecraft.world.InteractionHand}. */
    public static final class ServerboundSwingPacket implements net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ServerGamePacketListener> {
        public static final net.minecraft.network.protocol.PacketType<ServerboundSwingPacket> TYPE =
                new net.minecraft.network.protocol.PacketType<>(
                        net.minecraft.network.protocol.PacketFlow.SERVERBOUND,
                        Identifier.withDefaultNamespace("swing")
                );

        private final net.minecraft.world.InteractionHand hand;

        public ServerboundSwingPacket(net.minecraft.world.InteractionHand hand) {
            this.hand = hand != null ? hand : net.minecraft.world.InteractionHand.MAIN_HAND;
        }

        public ServerboundSwingPacket(net.minecraft.network.FriendlyByteBuf buf) {
            this.hand = buf != null ? buf.readEnum(net.minecraft.world.InteractionHand.class) : net.minecraft.world.InteractionHand.MAIN_HAND;
        }

        public void write(net.minecraft.network.FriendlyByteBuf buf) {
            if (buf != null) {
                buf.writeEnum(hand);
            }
        }

        public net.minecraft.world.InteractionHand getHand() {
            return hand;
        }

        @Override
        public net.minecraft.network.protocol.PacketType<ServerboundSwingPacket> type() {
            return TYPE;
        }

        @Override
        public void handle(net.minecraft.network.protocol.game.ServerGamePacketListener listener) {}
    }

    /** Backport for {@code net.minecraft.world.item.alchemy.PotionUtils} (1.20.1 -> DataComponents.POTION_CONTENTS). */
    public static final class PotionUtils {
        private PotionUtils() {}

        public static ItemStack setPotion(ItemStack stack, net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion> potion) {
            if (stack != null && potion != null) {
                stack.set(DataComponents.POTION_CONTENTS, new net.minecraft.world.item.alchemy.PotionContents(potion));
            }
            return stack;
        }

        public static ItemStack setPotion(ItemStack stack, net.minecraft.world.item.alchemy.Potion potion) {
            if (stack != null && potion != null) {
                net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion> holder;
                try {
                    holder = net.minecraft.core.registries.BuiltInRegistries.POTION.wrapAsHolder(potion);
                } catch (Throwable ignored) {
                    holder = net.minecraft.core.Holder.direct(potion);
                }
                return setPotion(stack, holder);
            }
            return stack;
        }

        public static List<net.minecraft.world.effect.MobEffectInstance> getMobEffects(ItemStack stack) {
            List<net.minecraft.world.effect.MobEffectInstance> list = new ArrayList<>();
            if (stack == null) return list;
            net.minecraft.world.item.alchemy.PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
            if (contents != null) {
                contents.getAllEffects().forEach(list::add);
            }
            return list;
        }

        public static int getColor(ItemStack stack) {
            if (stack == null) return 0xFF385DC6;
            net.minecraft.world.item.alchemy.PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
            return contents != null ? contents.getColor() : 0xFF385DC6;
        }
    }

    /** Compatibility placeholder for {@code net.minecraft.util.random.WeightedEntry$IntrusiveBase}. */
    public static class WeightedEntryIntrusiveBase implements WeightedEntry {
        private final int weight;
        protected WeightedEntryIntrusiveBase(int weight) { this.weight = Math.max(1, weight); }
        protected WeightedEntryIntrusiveBase(LegacyWorldgenAndDataBridge.Weight weight) {
            this(weight != null ? weight.asInt() : 1);
        }
        @Override public int getWeight() { return weight; }
    }

    public static LegacyWorldgenAndDataBridge.Weight getWeightedEntryWeight(WeightedEntryIntrusiveBase entry) {
        return LegacyWorldgenAndDataBridge.Weight.of(entry != null ? entry.getWeight() : 1);
    }

    /** Unwraps {@code Holder<SoundEvent>} / {@code Holder.Reference<SoundEvent>} fields on {@code SoundEvents} for legacy mods expecting {@code SoundEvent}. */
    public static net.minecraft.sounds.SoundEvent resolveSoundEventField(String fieldName) {
        if (fieldName != null) {
            try {
                Field f = net.minecraft.sounds.SoundEvents.class.getField(fieldName);
                Object val = f.get(null);
                if (val instanceof net.minecraft.sounds.SoundEvent se) {
                    return se;
                }
                if (val instanceof net.minecraft.core.Holder<?> h
                        && h.isBound()
                        && h.value() instanceof net.minecraft.sounds.SoundEvent se) {
                    return se;
                }
            } catch (Throwable ignored) {
            }
        }
        String safePath = (fieldName == null || fieldName.isEmpty())
                ? "entity.generic.hurt"
                : fieldName.toLowerCase(java.util.Locale.ROOT).replace('_', '.');
        return net.minecraft.sounds.SoundEvent.createVariableRangeEvent(
                Identifier.withDefaultNamespace(safePath)
        );
    }

    public static <A> Codec<A> codecUnit(java.util.function.Supplier<A> supplier) {
        return MapCodec.unit(supplier).codec();
    }

    public static <A> Codec<A> codecUnit(A value) {
        return MapCodec.unit(value).codec();
    }

    /** Backport for 1.16–1.20.6 {@code AttributeModifier(UUID, String, double, Operation)} constructors. */
    public static net.minecraft.world.entity.ai.attributes.AttributeModifier createAttributeModifier(
            java.util.UUID uuid,
            String name,
            double amount,
            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation operation
    ) {
        StringBuilder clean = new StringBuilder();
        if (name != null) {
            for (int i = 0; i < name.length(); i++) {
                char c = Character.toLowerCase(name.charAt(i));
                if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-') {
                    clean.append(c);
                } else if (c == ' ' || c == ':') {
                    clean.append('_');
                }
            }
        }
        String suffix = uuid != null ? Long.toHexString(uuid.getMostSignificantBits() ^ uuid.getLeastSignificantBits()) : "0";
        String path = (clean.isEmpty() ? "attr" : clean.toString()) + "_" + suffix;
        return new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                Identifier.fromNamespaceAndPath("mc_bridge", path),
                amount,
                operation != null
                        ? operation
                        : net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE
        );
    }

    public static net.minecraft.world.entity.ai.attributes.AttributeModifier createAttributeModifier(
            java.util.UUID uuid,
            java.util.function.Supplier<String> nameSupplier,
            double amount,
            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation operation
    ) {
        return createAttributeModifier(uuid, nameSupplier != null ? nameSupplier.get() : null, amount, operation);
    }

    public static net.minecraft.world.entity.ai.attributes.AttributeModifier createAttributeModifier(
            String name,
            double amount,
            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation operation
    ) {
        return createAttributeModifier(null, name, amount, operation);
    }

    /** Backport for 1.20.x–1.21.1 {@code SmithingTemplateItem} constructors without explicit {@code Item.Properties}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.world.item.SmithingTemplateItem createSmithingTemplateItem(
            net.minecraft.network.chat.Component appliesTo,
            net.minecraft.network.chat.Component ingredients,
            net.minecraft.network.chat.Component upgradeDescription,
            net.minecraft.network.chat.Component baseSlotDescription,
            net.minecraft.network.chat.Component additionsSlotDescription,
            List baseSlotEmptyIcons,
            List additionalSlotEmptyIcons,
            net.minecraft.world.flag.FeatureFlag... requiredFeatures
    ) {
        return new net.minecraft.world.item.SmithingTemplateItem(
                appliesTo != null ? appliesTo : net.minecraft.network.chat.Component.empty(),
                ingredients != null ? ingredients : net.minecraft.network.chat.Component.empty(),
                baseSlotDescription != null ? baseSlotDescription : net.minecraft.network.chat.Component.empty(),
                additionsSlotDescription != null ? additionsSlotDescription : net.minecraft.network.chat.Component.empty(),
                baseSlotEmptyIcons != null ? baseSlotEmptyIcons : List.of(),
                additionalSlotEmptyIcons != null ? additionalSlotEmptyIcons : List.of(),
                LegacyToolAndArmorItems.applyPendingItemId(new net.minecraft.world.item.Item.Properties())
        );
    }

    @SuppressWarnings("rawtypes")
    public static net.minecraft.world.item.SmithingTemplateItem createSmithingTemplateItem(
            net.minecraft.network.chat.Component appliesTo,
            net.minecraft.network.chat.Component ingredients,
            net.minecraft.network.chat.Component upgradeDescription,
            net.minecraft.network.chat.Component baseSlotDescription,
            net.minecraft.network.chat.Component additionsSlotDescription,
            List baseSlotEmptyIcons,
            List additionalSlotEmptyIcons
    ) {
        return createSmithingTemplateItem(
                appliesTo,
                ingredients,
                upgradeDescription,
                baseSlotDescription,
                additionsSlotDescription,
                baseSlotEmptyIcons,
                additionalSlotEmptyIcons,
                new net.minecraft.world.flag.FeatureFlag[0]
        );
    }

    @SuppressWarnings("rawtypes")
    public static net.minecraft.world.item.SmithingTemplateItem createSmithingTemplateItem(
            net.minecraft.network.chat.Component appliesTo,
            net.minecraft.network.chat.Component ingredients,
            net.minecraft.network.chat.Component baseSlotDescription,
            net.minecraft.network.chat.Component additionsSlotDescription,
            List baseSlotEmptyIcons,
            List additionalSlotEmptyIcons,
            net.minecraft.world.flag.FeatureFlag... requiredFeatures
    ) {
        return createSmithingTemplateItem(
                appliesTo,
                ingredients,
                null,
                baseSlotDescription,
                additionsSlotDescription,
                baseSlotEmptyIcons,
                additionalSlotEmptyIcons,
                requiredFeatures
        );
    }

    /** Backport for removed {@code ExtraCodecs.lazyInitializedCodec(Supplier<Codec<A>>)}. */
    public static <A> Codec<A> lazyInitializedCodec(java.util.function.Supplier<Codec<A>> delegateSupplier) {
        return new Codec<>() {
            private volatile Codec<A> resolved;

            private Codec<A> getDelegate() {
                Codec<A> c = resolved;
                if (c == null && delegateSupplier != null) {
                    c = delegateSupplier.get();
                    resolved = c;
                }
                return c;
            }

            @Override
            public <T> com.mojang.serialization.DataResult<com.mojang.datafixers.util.Pair<A, T>> decode(
                    com.mojang.serialization.DynamicOps<T> ops, T input
            ) {
                Codec<A> c = getDelegate();
                return c != null
                        ? c.decode(ops, input)
                        : com.mojang.serialization.DataResult.error(() -> "Uninitialized lazy codec");
            }

            @Override
            public <T> com.mojang.serialization.DataResult<T> encode(
                    A input, com.mojang.serialization.DynamicOps<T> ops, T prefix
            ) {
                Codec<A> c = getDelegate();
                return c != null
                        ? c.encode(input, ops, prefix)
                        : com.mojang.serialization.DataResult.error(() -> "Uninitialized lazy codec");
            }
        };
    }

    /** Bridges removed float {@code Mth.sin(float)} -> MC 26.3 {@code Mth.sin(double)}. */
    public static float mthSin(float value) {
        return net.minecraft.util.Mth.sin((double) value);
    }

    /** Bridges removed float {@code Mth.cos(float)} -> MC 26.3 {@code Mth.cos(double)}. */
    public static float mthCos(float value) {
        return net.minecraft.util.Mth.cos((double) value);
    }

    /** Bridges removed {@code InteractionResult.sidedSuccess(boolean)}. */
    public static InteractionResult interactionSidedSuccess(boolean isClientSide) {
        return isClientSide ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
    }

    /** Bridges removed {@code InteractionResult.shouldSwing()} onto MC 26.3 {@code InteractionResult.Success}. */
    public static boolean interactionShouldSwing(InteractionResult result) {
        return result instanceof InteractionResult.Success s
                && s.swingSource() != InteractionResult.SwingSource.NONE;
    }

    /** Bridges removed {@code BlockPos(Vec3i)} constructor. */
    public static BlockPos blockPosOf(net.minecraft.core.Vec3i vec) {
        return vec != null ? new BlockPos(vec.getX(), vec.getY(), vec.getZ()) : BlockPos.ZERO;
    }

    /** Bridges removed {@code ItemCooldowns.addCooldown(Item, int)}. */
    public static void addItemCooldown(
            net.minecraft.world.item.ItemCooldowns cooldowns,
            net.minecraft.world.item.Item item,
            int ticks
    ) {
        if (cooldowns != null && item != null) {
            ItemStack stack = LegacyWorldgenAndDataBridge.safeGetDefaultInstance(item);
            if (!stack.isEmpty()) {
                cooldowns.addCooldown(stack, ticks);
            }
        }
    }

    /** Bridges removed {@code ItemCooldowns.isOnCooldown(Item)}. */
    public static boolean isItemOnCooldown(
            net.minecraft.world.item.ItemCooldowns cooldowns,
            net.minecraft.world.item.Item item
    ) {
        if (cooldowns == null || item == null) {
            return false;
        }
        ItemStack stack = LegacyWorldgenAndDataBridge.safeGetDefaultInstance(item);
        return !stack.isEmpty() && cooldowns.isOnCooldown(stack);
    }

    /** Reads legacy ItemStack custom NBT from {@code DataComponents.CUSTOM_DATA}, or {@code null} if absent. */
    public static net.minecraft.nbt.CompoundTag getItemStackTag(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        net.minecraft.world.item.component.CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        return cd != null ? cd.copyTag() : null;
    }

    /** Reads or initializes legacy ItemStack custom NBT on {@code DataComponents.CUSTOM_DATA}. */
    public static net.minecraft.nbt.CompoundTag getOrCreateItemStackTag(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new net.minecraft.nbt.CompoundTag();
        }
        net.minecraft.world.item.component.CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null) {
            net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
            stack.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
            return tag;
        }
        return cd.copyTag();
    }

    /** Reads a nested compound tag from {@code DataComponents.CUSTOM_DATA}. */
    public static net.minecraft.nbt.CompoundTag getItemStackTagElement(ItemStack stack, String key) {
        if (stack == null || stack.isEmpty() || key == null) {
            return null;
        }
        net.minecraft.nbt.CompoundTag tag = getItemStackTag(stack);
        if (tag == null) {
            return null;
        }
        return tag.getCompound(key).orElse(null);
    }

    /** Writes legacy ItemStack custom NBT into {@code DataComponents.CUSTOM_DATA}. */
    public static void setItemStackTag(ItemStack stack, net.minecraft.nbt.CompoundTag tag) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        if (tag == null) {
            stack.remove(DataComponents.CUSTOM_DATA);
        } else {
            stack.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
        }
    }

    /** Checks whether an ItemStack carries legacy custom NBT ({@code DataComponents.CUSTOM_DATA}). */
    public static boolean hasItemStackTag(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.has(DataComponents.CUSTOM_DATA);
    }

    /** Bridges removed {@code ItemStack.setHoverName(Component)} -> {@code DataComponents.CUSTOM_NAME}. */
    public static ItemStack setItemStackHoverName(ItemStack stack, net.minecraft.network.chat.Component name) {
        if (stack != null && !stack.isEmpty() && name != null) {
            stack.set(DataComponents.CUSTOM_NAME, name);
        }
        return stack;
    }

    /** Bridges 1.20 {@code ItemStack.hurtAndBreak(int, LivingEntity, Consumer)}. */
    public static void hurtAndBreak(
            ItemStack stack,
            int amount,
            net.minecraft.world.entity.LivingEntity entity,
            java.util.function.Consumer<?> onBroken
    ) {
        if (stack != null && entity != null) {
            stack.hurtAndBreak(amount, entity, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        }
    }

    /** Bridges removed {@code Item.isEdible()} via {@code DataComponents.FOOD}. */
    public static boolean isItemEdible(net.minecraft.world.item.Item item) {
        if (item == null) {
            return false;
        }
        try {
            return item.components().has(DataComponents.FOOD);
        } catch (NullPointerException | IllegalStateException ignored) {
            return false;
        }
    }

    /** Bridges removed {@code ItemStack.isEdible()} via {@code DataComponents.FOOD}. */
    public static boolean isItemStackEdible(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.has(DataComponents.FOOD);
    }

    /** Bridges removed {@code Item.getFoodProperties()} via {@code DataComponents.FOOD}. */
    public static net.minecraft.world.food.FoodProperties getItemFoodProperties(net.minecraft.world.item.Item item) {
        if (item == null) {
            return null;
        }
        try {
            return item.components().get(DataComponents.FOOD);
        } catch (NullPointerException | IllegalStateException ignored) {
            return null;
        }
    }

    /** Bridges removed {@code Item.getFoodProperties(ItemStack, LivingEntity)} via {@code DataComponents.FOOD}. */
    public static net.minecraft.world.food.FoodProperties getItemFoodProperties(
            net.minecraft.world.item.Item item,
            ItemStack stack,
            net.minecraft.world.entity.LivingEntity entity
    ) {
        if (stack != null && !stack.isEmpty() && stack.has(DataComponents.FOOD)) {
            return stack.get(DataComponents.FOOD);
        }
        return getItemFoodProperties(item);
    }

    /** Bridges removed {@code ItemStack.getFoodProperties(LivingEntity)} via {@code DataComponents.FOOD}. */
    public static net.minecraft.world.food.FoodProperties getItemStackFoodProperties(
            ItemStack stack,
            net.minecraft.world.entity.LivingEntity entity
    ) {
        return stack != null && !stack.isEmpty() ? stack.get(DataComponents.FOOD) : null;
    }

    public static net.minecraft.world.Container getInputSlots(net.minecraft.world.inventory.ItemCombinerMenu menu) {
        if (menu == null) {
            return null;
        }
        try {
            Field f = net.minecraft.world.inventory.ItemCombinerMenu.class.getDeclaredField("inputSlots");
            f.setAccessible(true);
            return (net.minecraft.world.Container) f.get(menu);
        } catch (Throwable t) {
            return null;
        }
    }

    public static net.minecraft.nbt.CompoundTag saveBlockEntityWithId(
            net.minecraft.world.level.block.entity.BlockEntity be
    ) {
        if (be != null && be.getLevel() != null) {
            try {
                return be.saveWithFullMetadata(be.getLevel().registryAccess());
            } catch (Throwable ignored) {
            }
        }
        return new net.minecraft.nbt.CompoundTag();
    }

    public static net.minecraft.nbt.CompoundTag saveBlockEntityWithoutMetadata(
            net.minecraft.world.level.block.entity.BlockEntity be
    ) {
        if (be != null && be.getLevel() != null) {
            try {
                return be.saveWithoutMetadata(be.getLevel().registryAccess());
            } catch (Throwable ignored) {
            }
        }
        return new net.minecraft.nbt.CompoundTag();
    }

    public static void handleBlockEntityUpdateTag(
            net.minecraft.world.level.block.entity.BlockEntity be,
            net.minecraft.nbt.CompoundTag tag
    ) {
    }

    public static void handleBlockEntityUpdateTag(
            net.minecraft.world.level.block.entity.BlockEntity be,
            net.minecraft.nbt.CompoundTag tag,
            net.minecraft.core.HolderLookup.Provider registries
    ) {
    }

    public static void requestBlockEntityModelDataUpdate(
            net.minecraft.world.level.block.entity.BlockEntity be
    ) {
    }

    public static io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.ModelData getBlockEntityModelData(
            net.minecraft.world.level.block.entity.BlockEntity be
    ) {
        return io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.ModelData.EMPTY;
    }

    public static void noopBlockEntity(net.minecraft.world.level.block.entity.BlockEntity be) {
    }

    public static boolean hasCustomOutlineRendering(
            net.minecraft.world.level.block.entity.BlockEntity be,
            net.minecraft.world.entity.player.Player player
    ) {
        return false;
    }

    public static void noopBlockEntitySaveLoad(
            net.minecraft.world.level.block.entity.BlockEntity be,
            net.minecraft.nbt.CompoundTag tag,
            net.minecraft.core.HolderLookup.Provider registries
    ) {
    }

    public static void noopBlockEntityDataPacket(
            net.minecraft.world.level.block.entity.BlockEntity be,
            net.minecraft.network.Connection connection,
            net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket packet,
            net.minecraft.core.HolderLookup.Provider registries
    ) {
    }

    public static InteractionResultHolder<ItemStack> useItemLegacy(
            net.minecraft.world.item.Item item,
            net.minecraft.world.level.Level level,
            net.minecraft.world.entity.player.Player player,
            net.minecraft.world.InteractionHand hand
    ) {
        ItemStack stack = player != null && hand != null ? player.getItemInHand(hand) : ItemStack.EMPTY;
        if (item != null && level != null && player != null && hand != null) {
            var res = item.use(level, player, hand);
            return new InteractionResultHolder<>(res, player.getItemInHand(hand));
        }
        return InteractionResultHolder.pass(stack);
    }

    private static final java.util.Map<Object, java.util.Map<Object, Object>> RENDER_STATE_DATA =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public static <T> void setRenderData(
            Object renderState,
            net.minecraft.util.context.ContextKey<T> key,
            T value
    ) {
        if (renderState == null || key == null) {
            return;
        }
        var map = RENDER_STATE_DATA.computeIfAbsent(renderState, k -> new java.util.concurrent.ConcurrentHashMap<>());
        if (value == null) {
            map.remove(key);
        } else {
            map.put(key, value);
        }
    }

    @SuppressWarnings("unchecked")
    public static <T> T getRenderDataOrDefault(
            Object renderState,
            net.minecraft.util.context.ContextKey<T> key,
            T defaultValue
    ) {
        if (renderState == null || key == null) {
            return defaultValue;
        }
        var map = RENDER_STATE_DATA.get(renderState);
        if (map == null) {
            return defaultValue;
        }
        Object v = map.get(key);
        return v != null ? (T) v : defaultValue;
    }

    @SuppressWarnings("unchecked")
    public static <T> T getRenderData(
            Object renderState,
            net.minecraft.util.context.ContextKey<T> key
    ) {
        return getRenderDataOrDefault(renderState, key, null);
    }

    @SuppressWarnings("unchecked")
    public static <T> T getRenderDataOrThrow(
            Object renderState,
            net.minecraft.util.context.ContextKey<T> key
    ) {
        return getRenderDataOrDefault(renderState, key, null);
    }
}
