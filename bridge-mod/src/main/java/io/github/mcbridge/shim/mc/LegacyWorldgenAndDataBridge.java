package io.github.mcbridge.shim.mc;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.PackOutput;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedList;
import net.minecraft.util.valueproviders.FloatProvider;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.UntintedParticleLeavesBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.block.sounds.AmbientLeavesBlockSoundPlayer;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarverOutput;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.gamerules.GameRuleCategory;
import net.minecraft.world.level.gamerules.GameRuleType;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import net.minecraft.world.level.levelgen.heightproviders.HeightProvider;
import net.minecraft.world.level.levelgen.feature.AbstractHugeMushroomFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.featuresize.FeatureSize;
import net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.NoiseProvider;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecorator;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecoratorType;
import net.minecraft.world.level.levelgen.feature.trunkplacers.TrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.TrunkPlacerType;
import net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacerType;
import net.minecraft.world.level.levelgen.feature.rootplacers.RootPlacer;
import net.minecraft.world.level.levelgen.feature.rootplacers.RootPlacerType;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.material.Fluid;
import org.apache.commons.lang3.mutable.MutableBoolean;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Compatibility bridge for pre-26.3 Vanilla worldgen, datagen, loot, gamerule, villager trade,
 * and removed Block/Item/Entity base classes.
 */
public final class LegacyWorldgenAndDataBridge {

    private LegacyWorldgenAndDataBridge() {}

    // ===================== GAMERULES (1.20/1.21 -> 26.3) =====================

    public static class GameRulesValue<T extends GameRulesValue<T>> {
        public void onChanged(Object server) {}
    }

    public static class BooleanValue extends GameRulesValue<BooleanValue> {
        private boolean value;

        public BooleanValue(boolean initial) {
            this.value = initial;
        }

        public static GameRulesType<BooleanValue> create(boolean defaultValue) {
            return new GameRulesType<>(defaultValue, null);
        }

        public static GameRulesType<BooleanValue> create(boolean defaultValue, java.util.function.BiConsumer<?, ?> callback) {
            return new GameRulesType<>(defaultValue, callback);
        }

        public boolean get() {
            return value;
        }

        public void set(boolean value, Object server) {
            this.value = value;
        }
    }

    public static class IntegerValue extends GameRulesValue<IntegerValue> {
        private int value;

        public IntegerValue(int initial) {
            this.value = initial;
        }

        public static GameRulesType<IntegerValue> create(int defaultValue) {
            return new GameRulesType<>(defaultValue, null);
        }

        public static GameRulesType<IntegerValue> create(int defaultValue, java.util.function.BiConsumer<?, ?> callback) {
            return new GameRulesType<>(defaultValue, callback);
        }

        public static GameRulesType<IntegerValue> create(int defaultValue, int min, int max, java.util.function.BiConsumer<?, ?> callback) {
            return new GameRulesType<>(defaultValue, callback);
        }

        public int get() {
            return value;
        }

        public void set(int value, Object server) {
            this.value = value;
        }
    }

    public static class GameRulesType<T> {
        private final boolean isBoolean;
        private final boolean defaultBool;
        private final int defaultInt;
        private final BiConsumer<?, ?> changedCallback;

        public GameRulesType(boolean defaultBool, BiConsumer<?, ?> callback) {
            this.isBoolean = true;
            this.defaultBool = defaultBool;
            this.defaultInt = 0;
            this.changedCallback = callback;
        }

        public GameRulesType(int defaultInt, BiConsumer<?, ?> callback) {
            this.isBoolean = false;
            this.defaultBool = false;
            this.defaultInt = defaultInt;
            this.changedCallback = callback;
        }

        public boolean isBoolean() { return isBoolean; }
        public boolean defaultBool() { return defaultBool; }
        public int defaultInt() { return defaultInt; }
        public BiConsumer<?, ?> changedCallback() { return changedCallback; }
        public static GameRuleType intType() { return GameRuleType.INT; }
        public static GameRuleType boolType() { return GameRuleType.BOOL; }
        public static GameRuleCategory miscCategory() { return GameRuleCategory.MISC; }
    }

    // ===================== WORLDGEN FEATURES & CONFIGS =====================

    public interface FeatureConfiguration {
        NoneFeatureConfiguration NONE = new NoneFeatureConfiguration();
    }

    public static final class NoneFeatureConfiguration implements FeatureConfiguration {
        public static final Codec<NoneFeatureConfiguration> CODEC = MapCodec.unit(FeatureConfiguration.NONE).codec();
        public static final NoneFeatureConfiguration INSTANCE = FeatureConfiguration.NONE;
    }

    public static class ConfiguredFeature<FC extends FeatureConfiguration, F> {
        @SuppressWarnings({"unchecked", "rawtypes"})
        public static final Codec<ConfiguredFeature<?, ?>> DIRECT_CODEC = (Codec) MapCodec.unit((ConfiguredFeature<?, ?>) null).codec();
        private final F feature;
        private final FC config;

        public ConfiguredFeature(F feature, FC config) {
            this.feature = feature;
            this.config = config;
        }

        public F feature() { return feature; }
        public FC config() { return config; }

        public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
            if (feature instanceof Feature f263) {
                return f263.place(level, generator, random, origin);
            }
            return false;
        }
    }

    public static class FeaturePlaceContext<FC extends FeatureConfiguration> {
        private final WorldGenLevel level;
        private final ChunkGenerator chunkGenerator;
        private final RandomSource random;
        private final BlockPos origin;
        private final FC config;

        public FeaturePlaceContext(
                Optional<ConfiguredFeature<?, ?>> topFeature,
                WorldGenLevel level,
                ChunkGenerator chunkGenerator,
                RandomSource random,
                BlockPos origin,
                FC config
        ) {
            this.level = level;
            this.chunkGenerator = chunkGenerator;
            this.random = random;
            this.origin = origin;
            this.config = config;
        }

        public WorldGenLevel level() { return level; }
        public ChunkGenerator chunkGenerator() { return chunkGenerator; }
        public RandomSource random() { return random; }
        public BlockPos origin() { return origin; }
        public FC config() { return config; }
    }

    public static class OreConfiguration implements FeatureConfiguration {
        public static final Codec<OreConfiguration> CODEC = MapCodec.unit((OreConfiguration) null).codec();
        public final List<TargetBlockState> targetStates;
        public final int size;
        public final float discardChanceOnAirExposure;

        public OreConfiguration(List<TargetBlockState> targetStates, int size) {
            this(targetStates, size, 0.0F);
        }

        public OreConfiguration(List<TargetBlockState> targetStates, int size, float discardChance) {
            this.targetStates = targetStates != null ? targetStates : List.of();
            this.size = size;
            this.discardChanceOnAirExposure = discardChance;
        }

        public OreConfiguration(RuleTest target, BlockState state, int size) {
            this(List.of(target(target, state)), size, 0.0F);
        }

        public OreConfiguration(RuleTest target, BlockState state, int size, float discardChance) {
            this(List.of(target(target, state)), size, discardChance);
        }

        public static TargetBlockState target(RuleTest target, BlockState state) {
            return new TargetBlockState(target, state);
        }

        public record TargetBlockState(RuleTest target, BlockState state) {}
    }

    public static class TreeConfiguration implements FeatureConfiguration {
        public static final Codec<TreeConfiguration> CODEC = MapCodec.unit((TreeConfiguration) null).codec();
        public static final net.minecraft.world.level.levelgen.feature.stateproviders.RuleBasedStateProvider
                PLACE_BELOW_OVERWORLD_TRUNKS = net.minecraft.world.level.levelgen.feature.stateproviders.RuleBasedStateProvider
                        .ifTrueThenProvide(BlockPredicate.alwaysTrue(), Blocks.DIRT);
        public final BlockStateProvider trunkProvider;
        public final BlockStateProvider dirtProvider;
        public final TrunkPlacer trunkPlacer;
        public final BlockStateProvider foliageProvider;
        public final FoliagePlacer foliagePlacer;
        public final Optional<?> rootPlacer;
        public final FeatureSize minimumSize;
        public final List<TreeDecorator> decorators;
        public final boolean ignoreVines;
        public final boolean forceDirt;
        public final net.minecraft.world.level.levelgen.feature.TreeFeature sourceTreeFeature;

        public TreeConfiguration(
                BlockStateProvider trunkProvider,
                TrunkPlacer trunkPlacer,
                BlockStateProvider foliageProvider,
                FoliagePlacer foliagePlacer,
                Optional<?> rootPlacer,
                BlockStateProvider dirtProvider,
                FeatureSize minimumSize,
                List<TreeDecorator> decorators,
                boolean ignoreVines,
                boolean forceDirt
        ) {
            this(
                    trunkProvider,
                    trunkPlacer,
                    foliageProvider,
                    foliagePlacer,
                    rootPlacer,
                    dirtProvider,
                    minimumSize,
                    decorators,
                    ignoreVines,
                    forceDirt,
                    null
            );
        }

        public TreeConfiguration(
                BlockStateProvider trunkProvider,
                TrunkPlacer trunkPlacer,
                BlockStateProvider foliageProvider,
                FoliagePlacer foliagePlacer,
                Optional<?> rootPlacer,
                BlockStateProvider dirtProvider,
                FeatureSize minimumSize,
                List<TreeDecorator> decorators,
                boolean ignoreVines,
                boolean forceDirt,
                net.minecraft.world.level.levelgen.feature.TreeFeature sourceTreeFeature
        ) {
            this.trunkProvider = trunkProvider;
            this.trunkPlacer = trunkPlacer;
            this.foliageProvider = foliageProvider;
            this.foliagePlacer = foliagePlacer;
            this.rootPlacer = rootPlacer;
            this.dirtProvider = dirtProvider;
            this.minimumSize = minimumSize;
            this.decorators = decorators != null ? decorators : List.of();
            this.ignoreVines = ignoreVines;
            this.forceDirt = forceDirt;
            this.sourceTreeFeature = sourceTreeFeature;
        }

        public static TreeConfiguration fromTreeFeature(net.minecraft.world.level.levelgen.feature.TreeFeature tree) {
            if (tree == null) {
                return new TreeConfiguration(null, null, null, null, Optional.empty(), null, null, List.of(), false, false, null);
            }
            BlockStateProvider trunk = safeHolderValue(tree.trunkProvider());
            BlockStateProvider foliage = safeHolderValue(tree.foliageProvider());
            BlockStateProvider dirt = safeHolderValue(tree.belowTrunkProvider());
            return new TreeConfiguration(
                    trunk,
                    tree.trunkPlacer(),
                    foliage,
                    tree.foliagePlacer(),
                    tree.rootPlacer(),
                    dirt,
                    tree.minimumSize(),
                    tree.decorators(),
                    tree.ignoreVines(),
                    false,
                    tree
            );
        }

        private static BlockStateProvider safeHolderValue(Holder<BlockStateProvider> holder) {
            if (holder == null) {
                return null;
            }
            try {
                return holder.value();
            } catch (Throwable ignored) {
                return null;
            }
        }

        public static class TreeConfigurationBuilder {
            private final BlockStateProvider trunkProvider;
            private final TrunkPlacer trunkPlacer;
            private final BlockStateProvider foliageProvider;
            private final FoliagePlacer foliagePlacer;
            private final FeatureSize minimumSize;
            private BlockStateProvider dirtProvider;
            private Optional<?> rootPlacer = Optional.empty();
            private List<TreeDecorator> decorators = List.of();
            private boolean ignoreVines;
            private boolean forceDirt;

            public TreeConfigurationBuilder(
                    BlockStateProvider trunkProvider,
                    TrunkPlacer trunkPlacer,
                    BlockStateProvider foliageProvider,
                    FoliagePlacer foliagePlacer,
                    FeatureSize minimumSize
            ) {
                this.trunkProvider = trunkProvider;
                this.trunkPlacer = trunkPlacer;
                this.foliageProvider = foliageProvider;
                this.foliagePlacer = foliagePlacer;
                this.minimumSize = minimumSize;
            }

            public TreeConfigurationBuilder dirt(BlockStateProvider dirt) { this.dirtProvider = dirt; return this; }
            public TreeConfigurationBuilder decorators(List<TreeDecorator> decorators) { this.decorators = decorators; return this; }
            public TreeConfigurationBuilder ignoreVines() { this.ignoreVines = true; return this; }
            public TreeConfigurationBuilder forceDirt() { this.forceDirt = true; return this; }
            public TreeConfigurationBuilder rootPlacer(Optional<?> rootPlacer) { this.rootPlacer = rootPlacer; return this; }

            public TreeConfiguration build() {
                return new TreeConfiguration(trunkProvider, trunkPlacer, foliageProvider, foliagePlacer,
                        rootPlacer, dirtProvider, minimumSize, decorators, ignoreVines, forceDirt);
            }
        }
    }

    public static class BlockStateConfiguration implements FeatureConfiguration {
        public static final Codec<BlockStateConfiguration> CODEC = MapCodec.unit((BlockStateConfiguration) null).codec();
        public final BlockState state;
        public BlockStateConfiguration(BlockState state) { this.state = state; }
    }

    public static class DiskConfiguration implements FeatureConfiguration {
        public static final Codec<DiskConfiguration> CODEC = MapCodec.unit((DiskConfiguration) null).codec();
        public final BlockStateProvider stateProvider;
        public final BlockPredicate target;
        public final Object radius;
        public final int halfHeight;
        public DiskConfiguration(BlockStateProvider stateProvider, BlockPredicate target, Object radius, int halfHeight) {
            this.stateProvider = stateProvider; this.target = target; this.radius = radius; this.halfHeight = halfHeight;
        }
    }

    public static class HugeMushroomFeatureConfiguration implements FeatureConfiguration {
        public static final Codec<HugeMushroomFeatureConfiguration> CODEC = MapCodec.unit((HugeMushroomFeatureConfiguration) null).codec();
        public final BlockStateProvider capProvider;
        public final BlockStateProvider stemProvider;
        public final int foliageRadius;
        public HugeMushroomFeatureConfiguration(BlockStateProvider cap, BlockStateProvider stem, int r) {
            this.capProvider = cap; this.stemProvider = stem; this.foliageRadius = r;
        }
        public BlockStateProvider capProvider() { return capProvider; }
        public BlockStateProvider stemProvider() { return stemProvider; }
        public int foliageRadius() { return foliageRadius; }
    }

    public static class RandomBooleanFeatureConfiguration implements FeatureConfiguration {
        public static final Codec<RandomBooleanFeatureConfiguration> CODEC = MapCodec.unit((RandomBooleanFeatureConfiguration) null).codec();
        public final Holder<?> featureTrue;
        public final Holder<?> featureFalse;
        public RandomBooleanFeatureConfiguration(Holder<?> fTrue, Holder<?> fFalse) {
            this.featureTrue = fTrue; this.featureFalse = fFalse;
        }
    }

    public static class RandomFeatureConfiguration implements FeatureConfiguration {
        public static final Codec<RandomFeatureConfiguration> CODEC = MapCodec.unit((RandomFeatureConfiguration) null).codec();
        public final List<?> features;
        public final Holder<?> defaultFeature;
        public RandomFeatureConfiguration(List<?> features, Holder<?> def) {
            this.features = features != null ? features : List.of(); this.defaultFeature = def;
        }
    }

    public static class RandomPatchConfiguration implements FeatureConfiguration {
        public static final Codec<RandomPatchConfiguration> CODEC = MapCodec.unit((RandomPatchConfiguration) null).codec();
        public final int tries;
        public final int xzSpread;
        public final int ySpread;
        public final Holder<?> feature;
        public RandomPatchConfiguration(int tries, int xz, int y, Holder<?> feature) {
            this.tries = tries; this.xzSpread = xz; this.ySpread = y; this.feature = feature;
        }
    }

    public static class SimpleBlockConfiguration implements FeatureConfiguration {
        public static final Codec<SimpleBlockConfiguration> CODEC = MapCodec.unit((SimpleBlockConfiguration) null).codec();
        public final BlockStateProvider toPlace;
        public final boolean scheduleTick;
        public SimpleBlockConfiguration(BlockStateProvider toPlace) { this(toPlace, false); }
        public SimpleBlockConfiguration(BlockStateProvider toPlace, boolean scheduleTick) {
            this.toPlace = toPlace; this.scheduleTick = scheduleTick;
        }
    }

    public static class LakeConfiguration implements FeatureConfiguration {
        public static final Codec<LakeConfiguration> CODEC = MapCodec.unit((LakeConfiguration) null).codec();
        public final BlockStateProvider fluid;
        public final BlockStateProvider barrier;
        public LakeConfiguration(BlockStateProvider fluid, BlockStateProvider barrier) {
            this.fluid = fluid; this.barrier = barrier;
        }
    }

    public static class RuleBasedBlockStateProvider {
        public final BlockStateProvider fallback;
        public final List<?> rules;
        public RuleBasedBlockStateProvider(BlockStateProvider fallback, List<?> rules) {
            this.fallback = fallback; this.rules = rules;
        }
        public static RuleBasedBlockStateProvider simple(Block block) { return new RuleBasedBlockStateProvider(null, List.of()); }
        public static RuleBasedBlockStateProvider simple(BlockState state) { return new RuleBasedBlockStateProvider(null, List.of()); }
    }

    public interface PlacementModifierType<P extends PlacementModifier> {
        MapCodec<P> codec();
    }

    /** Superclass adapter for pre-26.3 {@code PlacementModifier} (now an interface). */
    public abstract static class LegacyAbstractPlacementModifier implements PlacementModifier {
        private final MapCodec<LegacyAbstractPlacementModifier> mapCodec = MapCodec.unit(this);

        protected LegacyAbstractPlacementModifier() {}

        @Override
        public void modify(
                PlacementContext context,
                RandomSource random,
                BlockPos pos,
                Consumer<BlockPos> out
        ) {
            if (out != null) {
                Stream<BlockPos> positions = getPositions(context, random, pos);
                if (positions != null) {
                    positions.forEach(out);
                }
            }
        }

        public Stream<BlockPos> getPositions(PlacementContext context, RandomSource random, BlockPos pos) {
            return pos != null ? Stream.of(pos) : Stream.empty();
        }

        public PlacementModifierType<?> type() {
            return null;
        }

        @Override
        public MapCodec<? extends PlacementModifier> codec() {
            return mapCodec;
        }
    }

    public static class RandomOffsetPlacement {
        public static PlacementModifier of(Object xzSpread, Object ySpread) { return null; }
    }

    // ===================== CARVERS & NOISE =====================

    public static class CarverConfiguration {
        public float probability = 0.1F;
        public HeightProvider y;
        public FloatProvider yScale;
    }

    public static class CaveCarverConfiguration extends CarverConfiguration {
        public static final Codec<CaveCarverConfiguration> CODEC = MapCodec.unit(new CaveCarverConfiguration()).codec();
        public FloatProvider horizontalRadiusMultiplier;
        public FloatProvider verticalRadiusMultiplier;
        public FloatProvider floorLevel;
    }

    public static class CarvingContext extends WorldGenerationContext {
        public CarvingContext(ChunkGenerator generator, LevelHeightAccessor level) {
            super(generator, level);
        }
        public RandomState randomState() { return null; }
        public Optional<BlockState> topMaterial(Function<?, ?> biomeGetter, ChunkAccess chunk, BlockPos pos, boolean hasFluid) {
            return Optional.empty();
        }
    }

    public static class CarvingMask {
        public boolean get(int x, int y, int z) { return false; }
        public void set(int x, int y, int z) {}
    }

    public static class ConfiguredWorldCarver<WC extends CarverConfiguration> {
        public static final Codec<ConfiguredWorldCarver<?>> CODEC =
                MapCodec.<ConfiguredWorldCarver<?>>unit(new ConfiguredWorldCarver<>()).codec();
    }

    /** Superclass adapter for legacy mods extending pre-26.3 {@code WorldCarver<C>} (now an interface). */
    public abstract static class LegacyAbstractWorldCarver<C extends CarverConfiguration> implements WorldCarver {
        private final MapCodec<WorldCarver> codec;
        public Set<Fluid> liquids = Collections.emptySet();

        protected LegacyAbstractWorldCarver(Codec<C> configCodec) {
            this.codec = new MapCodec<>() {
                @Override
                public <T> java.util.stream.Stream<T> keys(com.mojang.serialization.DynamicOps<T> ops) {
                    return java.util.stream.Stream.empty();
                }

                @Override
                public <T> com.mojang.serialization.DataResult<WorldCarver> decode(
                        com.mojang.serialization.DynamicOps<T> ops,
                        com.mojang.serialization.MapLike<T> input
                ) {
                    return com.mojang.serialization.DataResult.success(
                            new BoundWorldCarverInstance(LegacyAbstractWorldCarver.this)
                    );
                }

                @Override
                public <T> com.mojang.serialization.RecordBuilder<T> encode(
                        WorldCarver input,
                        com.mojang.serialization.DynamicOps<T> ops,
                        com.mojang.serialization.RecordBuilder<T> prefix
                ) {
                    return prefix;
                }
            };
        }

        private static final class BoundWorldCarverInstance implements WorldCarver {
            private final LegacyAbstractWorldCarver<?> delegate;

            BoundWorldCarverInstance(LegacyAbstractWorldCarver<?> delegate) {
                this.delegate = delegate;
            }

            @Override
            public int getRange() {
                return delegate.getRange();
            }

            @Override
            public boolean isStartChunk(RandomSource random) {
                return delegate.isStartChunk(random);
            }

            @Override
            public boolean carve(
                    WorldGenerationContext context,
                    RandomSource random,
                    ChunkPos chunkPos,
                    ChunkPos origin,
                    CarverOutput output
            ) {
                return delegate.carve(context, random, chunkPos, origin, output);
            }

            @Override
            public MapCodec<? extends WorldCarver> codec() {
                return delegate.codec();
            }
        }

        @Override
        public int getRange() {
            return 4;
        }

        @Override
        public boolean isStartChunk(RandomSource random) {
            return false;
        }

        @Override
        public boolean carve(WorldGenerationContext context, RandomSource random, ChunkPos chunkPos, ChunkPos origin, CarverOutput output) {
            return false;
        }

        @Override
        public MapCodec<? extends WorldCarver> codec() {
            return codec;
        }

        public abstract boolean isStartChunk(C config, RandomSource random);

        public abstract boolean carve(
                CarvingContext context,
                C config,
                ChunkAccess chunk,
                Function<BlockPos, Holder<Biome>> biomeGetter,
                RandomSource random,
                Aquifer aquifer,
                ChunkPos chunkPos,
                CarvingMask mask
        );

        protected int getCaveBound() { return 15; }
        protected float getThickness(RandomSource random) { return random.nextFloat() * 2.0F + random.nextFloat(); }
        protected double getYScale() { return 1.0D; }
        protected boolean canReplaceBlock(C config, BlockState state) { return !state.isAir(); }
        protected BlockState getCarveState(CarvingContext context, C config, BlockPos pos, Aquifer aquifer) { return Blocks.CAVE_AIR.defaultBlockState(); }
        protected static boolean isDebugEnabled(CarverConfiguration config) { return false; }

        protected boolean carveBlock(
                CarvingContext context,
                C config,
                ChunkAccess chunk,
                Function<BlockPos, Holder<Biome>> biomeGetter,
                CarvingMask mask,
                BlockPos.MutableBlockPos pos,
                BlockPos.MutableBlockPos checkPos,
                Aquifer aquifer,
                MutableBoolean reachedSurface
        ) {
            return false;
        }

        protected boolean carveEllipsoid(
                CarvingContext context,
                C config,
                ChunkAccess chunk,
                Function<BlockPos, Holder<Biome>> biomeGetter,
                Aquifer aquifer,
                double x,
                double y,
                double z,
                double horizontalRadius,
                double verticalRadius,
                CarvingMask mask,
                WorldCarver.CarveSkipChecker skipChecker
        ) {
            return false;
        }

        protected void createRoom(
                CarvingContext context,
                C config,
                ChunkAccess chunk,
                Function<BlockPos, Holder<Biome>> biomeGetter,
                Aquifer aquifer,
                double x,
                double y,
                double z,
                float radius,
                double yScale,
                CarvingMask mask,
                WorldCarver.CarveSkipChecker skipChecker
        ) {
        }

        protected void createTunnel(
                CarvingContext context,
                C config,
                ChunkAccess chunk,
                Function<BlockPos, Holder<Biome>> biomeGetter,
                long seed,
                Aquifer aquifer,
                double x,
                double y,
                double z,
                double horizRadius,
                double vertRadius,
                float thickness,
                float yaw,
                float pitch,
                int branchIndex,
                int branchCount,
                double yScale,
                CarvingMask mask,
                WorldCarver.CarveSkipChecker skipChecker
        ) {
        }
    }

    /** Backport shim for pre-26.3 {@code CanyonCarverConfiguration}. */
    public static class CanyonCarverConfiguration extends CarverConfiguration {
        public static final Codec<CanyonCarverConfiguration> CODEC = MapCodec.unit(new CanyonCarverConfiguration()).codec();
    }

    /** Superclass adapter for legacy mods extending pre-26.3 {@code CaveWorldCarver} (now a final record). */
    public static class LegacyCaveWorldCarver extends LegacyAbstractWorldCarver<CaveCarverConfiguration> {
        public LegacyCaveWorldCarver(Codec<CaveCarverConfiguration> configCodec) {
            super(configCodec);
        }

        @Override
        public boolean isStartChunk(CaveCarverConfiguration config, RandomSource random) {
            return false;
        }

        @Override
        public boolean carve(
                CarvingContext context,
                CaveCarverConfiguration config,
                ChunkAccess chunk,
                Function<BlockPos, Holder<Biome>> biomeGetter,
                RandomSource random,
                Aquifer aquifer,
                ChunkPos chunkPos,
                CarvingMask mask
        ) {
            return false;
        }
    }

    /** Superclass adapter for legacy mods extending pre-26.3 {@code NetherWorldCarver}. */
    public static class LegacyNetherWorldCarver extends LegacyCaveWorldCarver {
        public LegacyNetherWorldCarver(Codec<CaveCarverConfiguration> configCodec) {
            super(configCodec);
        }
    }

    /** Superclass adapter for legacy mods extending pre-26.3 {@code CanyonWorldCarver} (now a final record). */
    public static class LegacyCanyonWorldCarver extends LegacyAbstractWorldCarver<CanyonCarverConfiguration> {
        public LegacyCanyonWorldCarver(Codec<CanyonCarverConfiguration> configCodec) {
            super(configCodec);
        }

        @Override
        public boolean isStartChunk(CanyonCarverConfiguration config, RandomSource random) {
            return false;
        }

        @Override
        public boolean carve(
                CarvingContext context,
                CanyonCarverConfiguration config,
                ChunkAccess chunk,
                Function<BlockPos, Holder<Biome>> biomeGetter,
                RandomSource random,
                Aquifer aquifer,
                ChunkPos chunkPos,
                CarvingMask mask
        ) {
            return false;
        }
    }

    public static final class GenerationStep {
        public enum Carving { AIR, LIQUID }
    }

    public static class ImprovedNoise {
        public ImprovedNoise(RandomSource random) {}
        public double noise(double x, double y, double z) { return 0.0D; }
        public double noise(double x, double y, double z, double yScale, double yMax) { return 0.0D; }
    }

    public static class PerlinSimplexNoise {
        public PerlinSimplexNoise(RandomSource random, List<Integer> octaves) {}
        public double getValue(double x, double z, boolean useOffsets) { return 0.0D; }
    }

    public static class NoiseParameters {
        public final int firstOctave;
        public final double[] amplitudes;

        public NoiseParameters(int firstOctave, double firstAmplitude, double... extraAmplitudes) {
            this.firstOctave = firstOctave;
            int extra = extraAmplitudes != null ? extraAmplitudes.length : 0;
            this.amplitudes = new double[1 + extra];
            this.amplitudes[0] = firstAmplitude;
            if (extra > 0) {
                System.arraycopy(extraAmplitudes, 0, this.amplitudes, 1, extra);
            }
        }

        public NoiseParameters(int firstOctave, List<Double> amplitudes) {
            this.firstOctave = firstOctave;
            if (amplitudes == null || amplitudes.isEmpty()) {
                this.amplitudes = new double[]{1.0D};
            } else {
                this.amplitudes = new double[amplitudes.size()];
                for (int i = 0; i < amplitudes.size(); i++) {
                    Double v = amplitudes.get(i);
                    this.amplitudes[i] = v != null ? v : 0.0D;
                }
            }
        }

        public static NormalNoise toNormalNoise(NoiseParameters params) {
            if (params == null || params.amplitudes == null || params.amplitudes.length == 0) {
                return NormalNoise.createParity(0, 1.0D);
            }
            return NormalNoise.createParity(params.firstOctave, params.amplitudes);
        }
    }

    /** Superclass adapter for legacy mods extending pre-26.3 {@code NoiseProvider(long, NoiseParameters, float, List)}. */
    public static class LegacyNoiseProvider extends NoiseProvider {
        public LegacyNoiseProvider(long seed, NoiseParameters parameters, float scale, List<BlockState> states) {
            super(seed, NoiseParameters.toNormalNoise(parameters), scale, states);
        }
    }

    public interface FunctionContext {
        int blockX();
        int blockY();
        int blockZ();
    }

    public record SinglePointContext(int blockX, int blockY, int blockZ) implements FunctionContext {}

    public interface DensityVisitor {
        Object apply(Object df);
        default net.minecraft.world.level.levelgen.densityfunction.DensityFunction apply(
                net.minecraft.world.level.levelgen.densityfunction.DensityFunction df
        ) {
            Object r = apply((Object) df);
            return r instanceof net.minecraft.world.level.levelgen.densityfunction.DensityFunction d ? d : df;
        }
    }

    public interface SimpleDensityFunctionShim extends net.minecraft.world.level.levelgen.densityfunction.DensityFunction {
        double compute(FunctionContext ctx);
        default double minValue() { return -1.0D; }
        default double maxValue() { return 1.0D; }

        @Override
        default net.minecraft.world.level.levelgen.densityfunction.DensitySampler compileSampler(
                net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CompileContext context
        ) {
            final SimpleDensityFunctionShim self = this;
            final net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CompileContext capturedCtx = context;
            return new net.minecraft.world.level.levelgen.densityfunction.DensitySampler() {
                @Override
                public void sampleVolume(
                        net.minecraft.world.level.levelgen.densityfunction.SamplerContext sc,
                        net.minecraft.world.level.levelgen.densityfunction.DensityBuffer buf,
                        net.minecraft.world.level.levelgen.densityfunction.DensityVolume vol
                ) {
                    net.minecraft.world.level.levelgen.densityfunction.DensitySampler.sampleVolumeNaive(sc, buf, vol, this);
                }

                @Override
                public float sampleValue(net.minecraft.world.level.levelgen.densityfunction.SamplerContext sc, int x, int y, int z) {
                    var prevCompile = DensityBridgeRuntime.ACTIVE_COMPILE_CONTEXT.get();
                    var prevSampler = DensityBridgeRuntime.ACTIVE_SAMPLER_CONTEXT.get();
                    DensityBridgeRuntime.ACTIVE_COMPILE_CONTEXT.set(capturedCtx);
                    DensityBridgeRuntime.ACTIVE_SAMPLER_CONTEXT.set(sc);
                    try {
                        return (float) self.compute(new SinglePointContext(x, y, z));
                    } finally {
                        DensityBridgeRuntime.ACTIVE_COMPILE_CONTEXT.set(prevCompile);
                        DensityBridgeRuntime.ACTIVE_SAMPLER_CONTEXT.set(prevSampler);
                    }
                }
            };
        }

        @Override
        default net.minecraft.world.level.levelgen.densityfunction.DensityFunction rewriteChildren(
                net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule rule
        ) {
            if (rule == null) {
                return this;
            }
            return mapAll(new DensityBridgeRuntime.ChildRewritingVisitor(rule));
        }

        @Override
        default net.minecraft.util.Interval range() {
            float lo = (float) minValue();
            float hi = (float) maxValue();
            if (!Float.isFinite(lo) || !Float.isFinite(hi)) {
                return net.minecraft.util.Interval.INFINITE;
            }
            return net.minecraft.util.Interval.of(Math.min(lo, hi), Math.max(lo, hi));
        }

        @Override
        default int domainAxes() {
            return ALL_AXES;
        }

        @Override
        default MapCodec<? extends net.minecraft.world.level.levelgen.densityfunction.DensityFunction> codec() {
            return MapCodec.unit(this);
        }

        default net.minecraft.world.level.levelgen.densityfunction.DensityFunction mapAll(DensityVisitor visitor) {
            return visitor != null ? visitor.apply(this) : this;
        }
    }

    public interface BeardifierOrMarker extends SimpleDensityFunctionShim {
        @Override
        default double compute(FunctionContext ctx) { return 0.0D; }
        @Override
        default double minValue() { return -1.0D; }
        @Override
        default double maxValue() { return 1.0D; }
    }

    // ===================== DATAGEN, TAGS, LOOT & VILLAGERS =====================

    @FunctionalInterface
    public interface RegistryBootstrap<T> {
        void run(Object context);
    }

    public static class TagAppender<T> {
        public TagAppender<T> add(ResourceKey<T> key) { return this; }
        @SafeVarargs
        public final TagAppender<T> add(ResourceKey<T>... keys) { return this; }
        public TagAppender<T> add(T value) { return this; }
        @SuppressWarnings("unchecked")
        public TagAppender<T> add(T... values) { return this; }
        public TagAppender<T> addOptional(Identifier id) { return this; }
        public TagAppender<T> addOptional(ResourceKey<T> key) { return this; }
        public TagAppender<T> addTag(TagKey<T> tag) { return this; }
        public TagAppender<T> addOptionalTag(Identifier id) { return this; }
        public TagAppender<T> addOptionalTag(TagKey<T> tag) { return this; }
        public TagAppender<T> replace() { return this; }
        public TagAppender<T> replace(boolean v) { return this; }
    }

    public static class IntrinsicTagAppender<T> extends TagAppender<T> {
        @Override public IntrinsicTagAppender<T> add(T value) { return this; }
        @Override @SuppressWarnings("unchecked")
        public IntrinsicTagAppender<T> add(T... values) { return this; }
        @Override public IntrinsicTagAppender<T> addTag(TagKey<T> tag) { return this; }
    }

    public static abstract class KeyTagProvider<T> {
        protected KeyTagProvider(PackOutput output, ResourceKey<?> registryKey, CompletableFuture<?> lookupProvider) {}
        protected KeyTagProvider(PackOutput output, ResourceKey<?> registryKey, CompletableFuture<?> lookupProvider, CompletableFuture<?> parentProvider) {}
        protected TagAppender<T> tag(TagKey<T> tag) { return new TagAppender<>(); }
    }

    public static abstract class IntrinsicHolderTagsProvider<T> extends KeyTagProvider<T> {
        protected IntrinsicHolderTagsProvider(PackOutput output, ResourceKey<?> registryKey, CompletableFuture<?> lookupProvider, Function<T, ResourceKey<T>> keyExtractor) {
            super(output, registryKey, lookupProvider);
        }
        protected IntrinsicHolderTagsProvider(PackOutput output, ResourceKey<?> registryKey, CompletableFuture<?> lookupProvider, CompletableFuture<?> parentProvider, Function<T, ResourceKey<T>> keyExtractor) {
            super(output, registryKey, lookupProvider, parentProvider);
        }
        protected IntrinsicHolderTagsProvider(PackOutput output, ResourceKey<?> registryKey, CompletableFuture<?> lookupProvider, Function<T, ResourceKey<T>> keyExtractor, String modId, Object helper) {
            super(output, registryKey, lookupProvider);
        }
        @Override
        protected IntrinsicTagAppender<T> tag(TagKey<T> tag) { return new IntrinsicTagAppender<>(); }
    }

    public static abstract class ItemTagsProvider extends KeyTagProvider<Item> {
        protected ItemTagsProvider(PackOutput output, CompletableFuture<?> lookupProvider, CompletableFuture<?> blockTags) {
            super(output, null, lookupProvider, blockTags);
        }
        protected void copy(TagKey<Block> blockTag, TagKey<Item> itemTag) {}
        @Override
        public IntrinsicTagAppender<Item> tag(TagKey<Item> tag) { return new IntrinsicTagAppender<>(); }
    }

    public static abstract class RecipeProviderRunner implements net.minecraft.data.DataProvider {
        public abstract CompletableFuture<?> run(Object cachedOutput);

        @Override
        public CompletableFuture<?> run(net.minecraft.data.CachedOutput output) {
            return run((Object) output);
        }

        @Override
        public String getName() {
            return "BridgedRecipeRunner";
        }
    }

    public interface FinishedRecipe {}
    public static class SingleItemResult implements FinishedRecipe {}

    public interface VillagerItemListing {
        Object getOffer(Object entity, RandomSource random);
        default net.minecraft.world.item.trading.MerchantOffer getOffer(
                net.minecraft.world.entity.Entity entity,
                RandomSource random
        ) {
            Object o = getOffer((Object) entity, random);
            return o instanceof net.minecraft.world.item.trading.MerchantOffer mo ? mo : null;
        }
    }

    public static class EmeraldForItems implements VillagerItemListing {
        public EmeraldForItems(Object item, int cost, int maxUses, int villagerXp) {}
        public EmeraldForItems(net.minecraft.world.level.ItemLike item, int cost, int maxUses, int villagerXp) {}
        @Override public Object getOffer(Object entity, RandomSource random) { return null; }
    }

    public static class ItemsForEmeralds implements VillagerItemListing {
        public ItemsForEmeralds(Object item, int emeraldCost, int numberOfItems, int maxUses, int villagerXp) {}
        public ItemsForEmeralds(Item item, int emeraldCost, int numberOfItems, int villagerXp) {}
        public ItemsForEmeralds(Item item, int emeraldCost, int numberOfItems, int maxUses, int villagerXp) {}
        public ItemsForEmeralds(Block block, int emeraldCost, int numberOfItems, int maxUses, int villagerXp) {}
        public ItemsForEmeralds(ItemStack stack, int emeraldCost, int numberOfItems, int maxUses, int villagerXp) {}
        public ItemsForEmeralds(ItemStack stack, int emeraldCost, int numberOfItems, int maxUses, int villagerXp, float multiplier) {}
        @Override public Object getOffer(Object entity, RandomSource random) { return null; }
    }

    public interface LootDataResolver {}
    public static class LootDataManager implements LootDataResolver {
        public net.minecraft.world.level.storage.loot.LootTable getLootTable(Identifier id) {
            return net.minecraft.world.level.storage.loot.LootTable.EMPTY;
        }
    }
    public interface LootSerializer<T> {}
    public static abstract class LootPoolSingletonBuilder<T extends LootPoolSingletonBuilder<T>>
            extends net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer.Builder<T> {
        @SuppressWarnings("unchecked")
        @Override
        protected T getThis() {
            return (T) this;
        }

        @Override
        public net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer build() {
            return null;
        }

        @SuppressWarnings("unchecked")
        public T setWeight(int weight) {
            return (T) this;
        }

        @SuppressWarnings("unchecked")
        public T setQuality(int quality) {
            return (T) this;
        }
    }
    public static class LootContextParamSet {}
    public static class LootContextParam<T> {}
    public static class LootItemBlockStatePropertyCondition {
        public static Builder hasBlockStateProperties(Block block) { return new Builder(); }
        public static class Builder {
            public Builder setProperties(Object props) { return this; }
            public Object build() { return null; }
        }
    }
    public static abstract class LootConditionalSerializer<T> implements LootSerializer<T> {}
    public static class LootItemFunctionType {
        private final com.mojang.serialization.MapCodec<?> codec;
        public LootItemFunctionType(com.mojang.serialization.MapCodec<?> codec) { this.codec = codec; }
        public LootItemFunctionType(Object codecOrSer) {
            this.codec = codecOrSer instanceof com.mojang.serialization.MapCodec<?> mc ? mc : null;
        }
        public LootItemFunctionType(LootSerializer<?> ser) { this.codec = null; }
        public LootItemFunctionType(LootConditionalSerializer<?> ser) { this.codec = null; }
        public com.mojang.serialization.MapCodec<?> codec() { return codec; }
    }
    public static class LootItemConditionType {
        private final com.mojang.serialization.MapCodec<?> codec;
        public LootItemConditionType(com.mojang.serialization.MapCodec<?> codec) { this.codec = codec; }
        public LootItemConditionType(Object codecOrSer) {
            this.codec = codecOrSer instanceof com.mojang.serialization.MapCodec<?> mc ? mc : null;
        }
        public LootItemConditionType(LootSerializer<?> ser) { this.codec = null; }
        public LootItemConditionType(LootConditionalSerializer<?> ser) { this.codec = null; }
        public com.mojang.serialization.MapCodec<?> codec() { return codec; }
    }

    // ===================== REMOVED MISC VANILLA BLOCK/ITEM/ENTITY/UTIL SHIMS =====================

    public static class AbstractGlassBlock extends TransparentBlock {
        public AbstractGlassBlock(BlockBehaviour.Properties properties) { super(properties); }
    }

    public static class MossBlock extends Block {
        public MossBlock(BlockBehaviour.Properties properties) { super(properties); }
    }

    public static class FlyingMob extends Mob {
        protected FlyingMob(EntityType<? extends Mob> type, Level level) { super(type, level); }
    }

    public enum MobType { UNDEFINED, UNDEAD, ARTHROPOD, ILLAGER, WATER }

    public enum BoatType { OAK, SPRUCE, BIRCH, JUNGLE, ACACIA, CHERRY, DARK_OAK, MANGROVE, BAMBOO }

    public enum MapDecorationType {
        PLAYER, FRAME, RED_MARKER, BLUE_MARKER, TARGET_X, TARGET_POINT, PLAYER_OFF_MAP,
        PLAYER_OFF_LIMITS, MANSION, MONUMENT, BANNER_WHITE, RED_X
    }

    public enum PressurePlateSensitivity { EVERYTHING, MOBS }

    public abstract static class AbstractTreeGrower {}
    public abstract static class AbstractMegaTreeGrower extends AbstractTreeGrower {}

    public static class HoverEventItemStackInfo {
        public final ItemStack item;
        public HoverEventItemStackInfo(ItemStack item) { this.item = item; }
    }

    public interface IntProviderType<P> {
        MapCodec<P> codec();
    }

    public interface FloatProviderType<P> {
        MapCodec<P> codec();
    }
    public record MapItemColor(int rgb) {}

    public static class BannerPatternItem extends Item {
        public BannerPatternItem(TagKey<?> pattern, Properties props) { super(props); }
    }
    public static class BowlFoodItem extends Item {
        public BowlFoodItem(Properties props) { super(props); }
    }
    public static class ComplexItem extends Item {
        public ComplexItem(Properties props) { super(props); }
    }
    public interface DyeableLeatherItem {}
    public static class EnchantedBookItem extends Item {
        public EnchantedBookItem(Properties props) { super(props); }
    }
    public static class RecordItem extends Item {
        public RecordItem(int comp, net.minecraft.sounds.SoundEvent sound, Properties props, int lengthSec) {
            super(LegacyToolAndArmorItems.applyPendingItemId(props));
        }

        public RecordItem(int comp, java.util.function.Supplier<?> soundSupplier, Properties props, int lengthSec) {
            super(LegacyToolAndArmorItems.applyPendingItemId(props));
        }

        public RecordItem(int comp, Object sound, Properties props, int lengthSec) {
            super(LegacyToolAndArmorItems.applyPendingItemId(props));
        }
    }
    public static class TieredItem extends Item {
        private final LegacyToolAndArmorItems.LegacyTier tier;
        public TieredItem(LegacyToolAndArmorItems.LegacyTier tier, Properties props) { super(props); this.tier = tier; }
        public LegacyToolAndArmorItems.LegacyTier getTier() { return tier; }
    }

    public static class SimpleCraftingRecipeSerializer<T> {
        private final Factory<T> constructor;
        public SimpleCraftingRecipeSerializer(Factory<T> constructor) { this.constructor = constructor; }
        public RecipeSerializer<?> toRecipeSerializer() {
            return new RecipeSerializer<>(MapCodec.unit(null), null);
        }
        public MapCodec<?> codec() { return MapCodec.unit(null); }
        public net.minecraft.network.codec.StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, ?> streamCodec() { return null; }
        @FunctionalInterface
        public interface Factory<T> { T create(Identifier id, Object category); }
    }

    public enum EnchantmentRarity {
        COMMON, UNCOMMON, RARE, VERY_RARE;

        public int getWeight() {
            return switch (this) {
                case COMMON -> 10;
                case UNCOMMON -> 5;
                case RARE -> 2;
                case VERY_RARE -> 1;
            };
        }
    }

    public static final class EnchantmentCategory {
        private static final java.util.List<EnchantmentCategory> VALUES = new java.util.concurrent.CopyOnWriteArrayList<>();
        public static final EnchantmentCategory ARMOR = create("ARMOR", null);
        public static final EnchantmentCategory ARMOR_FEET = create("ARMOR_FEET", null);
        public static final EnchantmentCategory ARMOR_LEGS = create("ARMOR_LEGS", null);
        public static final EnchantmentCategory ARMOR_CHEST = create("ARMOR_CHEST", null);
        public static final EnchantmentCategory ARMOR_HEAD = create("ARMOR_HEAD", null);
        public static final EnchantmentCategory WEAPON = create("WEAPON", null);
        public static final EnchantmentCategory DIGGER = create("DIGGER", null);
        public static final EnchantmentCategory FISHING_ROD = create("FISHING_ROD", null);
        public static final EnchantmentCategory TRIDENT = create("TRIDENT", null);
        public static final EnchantmentCategory BREAKABLE = create("BREAKABLE", null);
        public static final EnchantmentCategory BOW = create("BOW", null);
        public static final EnchantmentCategory WEARABLE = create("WEARABLE", null);
        public static final EnchantmentCategory CROSSBOW = create("CROSSBOW", null);
        public static final EnchantmentCategory VANISHABLE = create("VANISHABLE", null);

        private final String name;
        private final int ordinal;
        private final java.util.function.Predicate<Item> delegate;

        private EnchantmentCategory(String name, java.util.function.Predicate<Item> delegate) {
            this.name = name != null ? name : "CUSTOM";
            this.ordinal = VALUES.size();
            this.delegate = delegate;
            VALUES.add(this);
        }

        public static EnchantmentCategory create(String name, java.util.function.Predicate<Item> delegate) {
            return new EnchantmentCategory(name, delegate);
        }

        public boolean canEnchant(Item item) {
            return delegate == null || (item != null && delegate.test(item));
        }

        public String name() { return name; }
        public int ordinal() { return ordinal; }
        public static EnchantmentCategory[] values() { return VALUES.toArray(EnchantmentCategory[]::new); }
        public static EnchantmentCategory valueOf(String name) {
            for (EnchantmentCategory c : VALUES) {
                if (c.name.equals(name)) return c;
            }
            return WEARABLE;
        }
        @Override public String toString() { return name; }
    }

    public static class Weight {
        private final int value;
        public Weight() { this(1); }
        public Weight(int value) { this.value = Math.max(1, value); }
        public static Weight of(int value) { return new Weight(value); }
        public int asInt() { return value; }
    }

    public static class WeightedRandomList<E> {
        private final List<E> items;

        public WeightedRandomList() {
            this.items = Collections.emptyList();
        }

        private WeightedRandomList(List<E> entries) {
            this.items = entries != null ? List.copyOf(entries) : Collections.emptyList();
        }

        public static <E> Codec<WeightedRandomList<E>> codec(Codec<E> elementCodec) {
            if (elementCodec == null) {
                return MapCodec.<WeightedRandomList<E>>unit(WeightedRandomList::create).codec();
            }
            return elementCodec.listOf().xmap(WeightedRandomList::create, WeightedRandomList::unwrap);
        }

        public static <E> WeightedRandomList<E> create() { return new WeightedRandomList<>(); }
        public static <E> WeightedRandomList<E> create(List<E> entries) { return new WeightedRandomList<>(entries); }
        @SafeVarargs
        public static <E> WeightedRandomList<E> create(E... entries) {
            return entries == null || entries.length == 0 ? create() : new WeightedRandomList<>(List.of(entries));
        }
        public List<E> unwrap() { return items; }
        public boolean isEmpty() { return items.isEmpty(); }
    }

    public static class LazyLoadedValue<T> {
        private final Supplier<T> factory;
        private T value;
        public LazyLoadedValue(Supplier<T> factory) { this.factory = factory; }
        public T get() {
            if (value == null && factory != null) value = factory.get();
            return value;
        }
    }

    public static class Tuple<A, B> {
        private A a;
        private B b;
        public Tuple(A a, B b) { this.a = a; this.b = b; }
        public A getA() { return a; }
        public B getB() { return b; }
        public void setA(A a) { this.a = a; }
        public void setB(B b) { this.b = b; }
    }

    @FunctionalInterface public interface BufReader<T> { T apply(FriendlyByteBuf buf); }
    @FunctionalInterface public interface BufWriter<T> { void accept(FriendlyByteBuf buf, T value); }

    public static <T> void writeBufCollection(
            FriendlyByteBuf buf,
            java.util.Collection<T> collection,
            BufWriter<? super T> writer
    ) {
        if (buf == null || writer == null) {
            return;
        }
        int size = collection != null ? collection.size() : 0;
        buf.writeVarInt(size);
        if (collection != null) {
            for (T element : collection) {
                writer.accept(buf, element);
            }
        }
    }

    public static <T> java.util.List<T> readBufList(FriendlyByteBuf buf, BufReader<? extends T> reader) {
        if (buf == null || reader == null) {
            return java.util.List.of();
        }
        int size = Math.max(0, buf.readVarInt());
        java.util.List<T> out = new java.util.ArrayList<>(Math.min(size, 4096));
        for (int i = 0; i < size; i++) {
            out.add(reader.apply(buf));
        }
        return out;
    }

    public static <T> void writeBufOptional(
            FriendlyByteBuf buf,
            java.util.Optional<T> opt,
            BufWriter<? super T> writer
    ) {
        if (buf == null || writer == null) {
            return;
        }
        boolean present = opt != null && opt.isPresent();
        buf.writeBoolean(present);
        if (present) {
            writer.accept(buf, opt.get());
        }
    }

    public static <T> java.util.Optional<T> readBufOptional(FriendlyByteBuf buf, BufReader<? extends T> reader) {
        if (buf == null || reader == null || !buf.readBoolean()) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.ofNullable(reader.apply(buf));
    }

    public static <K, V> void writeBufMap(
            FriendlyByteBuf buf,
            java.util.Map<K, V> map,
            BufWriter<? super K> keyWriter,
            BufWriter<? super V> valueWriter
    ) {
        if (buf == null || keyWriter == null || valueWriter == null) {
            return;
        }
        int size = map != null ? map.size() : 0;
        buf.writeVarInt(size);
        if (map != null) {
            for (java.util.Map.Entry<K, V> e : map.entrySet()) {
                keyWriter.accept(buf, e.getKey());
                valueWriter.accept(buf, e.getValue());
            }
        }
    }

    public static <K, V> java.util.Map<K, V> readBufMap(
            FriendlyByteBuf buf,
            BufReader<? extends K> keyReader,
            BufReader<? extends V> valueReader
    ) {
        if (buf == null || keyReader == null || valueReader == null) {
            return java.util.Map.of();
        }
        int size = Math.max(0, buf.readVarInt());
        java.util.Map<K, V> out = new java.util.LinkedHashMap<>(Math.min(size, 4096));
        for (int i = 0; i < size; i++) {
            out.put(keyReader.apply(buf), valueReader.apply(buf));
        }
        return out;
    }

    public static final class ComponentSerializer {
        public static String toJson(Component component) { return component != null ? component.getString() : "{}"; }
        public static net.minecraft.network.chat.MutableComponent fromJson(String json) {
            return Component.literal(json != null ? json : "");
        }
    }

    @SuppressWarnings("deprecation")
    public interface ParticleDeserializer<T> {}

    public static class AbstractCriterionTriggerInstance implements net.minecraft.advancements.CriterionTriggerInstance {
        private final Identifier criterion;
        private final Object player;
        public AbstractCriterionTriggerInstance(Identifier criterion, Object player) {
            this.criterion = criterion; this.player = player;
        }
        public AbstractCriterionTriggerInstance(Identifier criterion, Holder<?> player) {
            this.criterion = criterion; this.player = player;
        }
        public Identifier getCriterion() { return criterion; }
        public Object getPlayerPredicate() { return player; }
        public com.google.gson.JsonObject serializeToJson(SerializationContext context) { return new com.google.gson.JsonObject(); }
        @Override public void validate(net.minecraft.world.level.storage.loot.ValidationContextSource context) {}
    }

    public static class DeserializationContext {
        public DeserializationContext(Identifier id, Object lootData) {}
        public Identifier getAdvancementId() { return Identifier.fromNamespaceAndPath("minecraft", "empty"); }
    }

    public static class SerializationContext {
        public static final SerializationContext INSTANCE = new SerializationContext();
    }

    public static class HttpAuthenticationServiceShim {}
    public static class UserMigratedExceptionShim extends Exception {}
    public static class YggdrasilAuthenticationServiceShim {
        public YggdrasilAuthenticationServiceShim(java.net.Proxy proxy) {}
        public YggdrasilAuthenticationServiceShim(java.net.Proxy proxy, String clientToken) {}
        public YggdrasilAuthenticationServiceShim(java.net.Proxy proxy, Object env) {}
    }
    public static class YggdrasilEnvironmentShim {}
    public static class MinecraftProfilePropertiesResponseShim {}

    /** Compatibility bridge for pre-1.21.4 {@code SimpleJsonResourceReloadListener(Gson, String)}. */
    public static abstract class LegacySimpleJsonResourceReloadListener
            extends net.minecraft.server.packs.resources.SimplePreparableReloadListener<java.util.Map<Identifier, com.google.gson.JsonElement>> {
        private final com.google.gson.Gson gson;
        private final String directory;

        protected LegacySimpleJsonResourceReloadListener(com.google.gson.Gson gson, String directory) {
            this.gson = gson;
            this.directory = directory;
        }

        protected LegacySimpleJsonResourceReloadListener(
                Codec<?> codec,
                net.minecraft.resources.FileToIdConverter converter
        ) {
            this.gson = new com.google.gson.Gson();
            this.directory = "";
        }

        @Override
        protected java.util.Map<Identifier, com.google.gson.JsonElement> prepare(
                net.minecraft.server.packs.resources.ResourceManager resourceManager,
                net.minecraft.util.profiling.ProfilerFiller profiler
        ) {
            java.util.Map<Identifier, com.google.gson.JsonElement> result = new java.util.HashMap<>();
            if (resourceManager != null && directory != null && !directory.isEmpty() && gson != null) {
                net.minecraft.resources.FileToIdConverter converter = net.minecraft.resources.FileToIdConverter.json(directory);
                for (var entry : converter.listMatchingResources(resourceManager).entrySet()) {
                    Identifier file = entry.getKey();
                    Identifier id = converter.fileToId(file);
                    try (var reader = entry.getValue().openAsReader()) {
                        com.google.gson.JsonElement json = net.minecraft.util.GsonHelper.fromJson(gson, reader, com.google.gson.JsonElement.class);
                        if (json != null) {
                            result.put(id, json);
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            return result;
        }

        protected io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.ConditionalOps<com.google.gson.JsonElement> makeConditionalOps() {
            return new io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.ConditionalOps<>();
        }
    }

    /** Backport for removed MC 1.20.4–26.1.2 {@code BlockBehaviour.simpleCodec(Function)}. */
    public static <B extends BlockBehaviour> MapCodec<B> simpleCodec(Function<BlockBehaviour.Properties, B> factory) {
        return MapCodec.unit(() -> factory.apply(BlockBehaviour.Properties.of()));
    }

    /** Backport for removed MC 1.20.4–26.1.2 {@code BlockBehaviour.propertiesCodec()}. */
    public static <B extends BlockBehaviour> RecordCodecBuilder<B, BlockBehaviour.Properties> propertiesCodec() {
        return RecordCodecBuilder.of(BlockBehaviour::properties, MapCodec.unit(BlockBehaviour.Properties::of));
    }

    /** Backport for 1.20.1 single-arg {@code new BannerPattern(String hashname)}. */
    public static net.minecraft.world.level.block.entity.BannerPattern createBannerPattern(String hashName) {
        String safe = (hashName == null || hashName.isBlank()) ? "legacy_pattern" : hashName.toLowerCase(java.util.Locale.ROOT);
        Identifier id = safe.contains(":") ? Identifier.parse(safe) : Identifier.fromNamespaceAndPath("mc_bridge", safe);
        return new net.minecraft.world.level.block.entity.BannerPattern(id, "block.minecraft.banner." + id.getNamespace() + "." + id.getPath());
    }

    /** Backport for pre-26.3 {@code BlockBehaviour.Properties.isViewBlocking(StatePredicate)}. */
    public static BlockBehaviour.Properties adaptViewBlocking(
            BlockBehaviour.Properties props,
            BlockBehaviour.StatePredicate predicate
    ) {
        if (props == null) {
            return null;
        }
        return predicate != null
                ? props.isViewBlocking((state, level, pos, box) -> predicate.test(state, level, pos))
                : props;
    }

    /** Backport for pre-26.3 {@code BlockBehaviour.Properties.emissiveRendering(StatePredicate)}. */
    public static BlockBehaviour.Properties adaptEmissiveRendering(
            BlockBehaviour.Properties props,
            BlockBehaviour.StatePredicate predicate
    ) {
        if (props == null) {
            return null;
        }
        return predicate != null
                ? props.emissiveRendering(state -> predicate.test(state, EmptyBlockGetter.INSTANCE, BlockPos.ZERO))
                : props;
    }

    /** Backport for pre-26.3 {@code LeavesBlock(Properties)} & {@code LeavesBlock(float, Properties)}. */
    public static LeavesBlock createLeavesBlock(BlockBehaviour.Properties properties) {
        return new LeavesBlock(AmbientLeavesBlockSoundPlayer.noAmbientSound(), properties);
    }

    public static LeavesBlock createLeavesBlock(float particleChance, BlockBehaviour.Properties properties) {
        return new LeavesBlock(AmbientLeavesBlockSoundPlayer.noAmbientSound(), properties);
    }

    /** Backport for pre-26.3 {@code UntintedParticleLeavesBlock(float, ParticleOptions, Properties)}. */
    public static UntintedParticleLeavesBlock createUntintedParticleLeavesBlock(
            float chance,
            ParticleOptions particle,
            BlockBehaviour.Properties properties
    ) {
        return new UntintedParticleLeavesBlock(chance, particle, AmbientLeavesBlockSoundPlayer.noAmbientSound(), properties);
    }

    /** Subclass adapter for legacy mods extending {@code LeavesBlock}. */
    public static class LegacyLeavesBlock extends LeavesBlock {
        public LegacyLeavesBlock(BlockBehaviour.Properties properties) {
            super(AmbientLeavesBlockSoundPlayer.noAmbientSound(), properties);
        }

        public LegacyLeavesBlock(float particleChance, BlockBehaviour.Properties properties) {
            super(AmbientLeavesBlockSoundPlayer.noAmbientSound(), properties);
        }

        public LegacyLeavesBlock(AmbientLeavesBlockSoundPlayer soundPlayer, BlockBehaviour.Properties properties) {
            super(soundPlayer, properties);
        }
    }

    /** Backport for pre-26.3 {@code UntintedParticleLeavesBlock(float, ParticleOptions, Properties)}. */
    public static class LegacyUntintedParticleLeavesBlock extends UntintedParticleLeavesBlock {
        public LegacyUntintedParticleLeavesBlock(float chance, ParticleOptions particle, BlockBehaviour.Properties properties) {
            super(chance, particle, AmbientLeavesBlockSoundPlayer.noAmbientSound(), properties);
        }

        public LegacyUntintedParticleLeavesBlock(
                float chance,
                ParticleOptions particle,
                AmbientLeavesBlockSoundPlayer soundPlayer,
                BlockBehaviour.Properties properties
        ) {
            super(chance, particle, soundPlayer, properties);
        }
    }

    /** Backport factories & subclass adapter for pre-26.3 {@code TreeGrower}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static WeightedList toWeightedTreeList(Optional<?> primary, float secondaryChance, Optional<?> secondary) {
        if ((primary == null || primary.isEmpty()) && (secondary == null || secondary.isEmpty())) {
            return WeightedList.of();
        }
        WeightedList.Builder builder = WeightedList.builder();
        int secondaryWeight = secondary != null && secondary.isPresent()
                ? Math.max(1, Math.round(Math.max(0.01f, Math.min(0.99f, secondaryChance)) * 100.0f))
                : 0;
        int primaryWeight = Math.max(1, 100 - secondaryWeight);
        if (primary != null && primary.isPresent() && primary.get() instanceof ResourceKey<?> pk) {
            builder.add(pk, primaryWeight);
        }
        if (secondary != null && secondary.isPresent() && secondary.get() instanceof ResourceKey<?> sk) {
            builder.add(sk, Math.max(1, secondaryWeight));
        }
        return builder.build();
    }

    @SuppressWarnings("rawtypes")
    private static ResourceKey firstTreeKey(Optional<?> tree, Optional<?> secondaryTree) {
        if (tree != null && tree.isPresent() && tree.get() instanceof ResourceKey<?> pk) {
            return pk;
        }
        if (secondaryTree != null && secondaryTree.isPresent() && secondaryTree.get() instanceof ResourceKey<?> sk) {
            return sk;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public static TreeGrower createTreeGrower(
            String name,
            Optional<?> megaTree,
            Optional<?> tree,
            Optional<?> flowers
    ) {
        return createTreeGrower(name, 0.0f, megaTree, Optional.empty(), tree, Optional.empty(), flowers, Optional.empty());
    }

    @SuppressWarnings("unchecked")
    public static TreeGrower createTreeGrower(
            String name,
            float secondaryChance,
            Optional<?> megaTree,
            Optional<?> secondaryMegaTree,
            Optional<?> tree,
            Optional<?> secondaryTree,
            Optional<?> flowers,
            Optional<?> secondaryFlowers
    ) {
        return new TreeGrower(
                name,
                toWeightedTreeList(tree, secondaryChance, secondaryTree),
                toWeightedTreeList(megaTree, secondaryChance, secondaryMegaTree),
                toWeightedTreeList(flowers, secondaryChance, secondaryFlowers),
                firstTreeKey(tree, secondaryTree)
        );
    }

    /** Subclass adapter for legacy mods extending {@code TreeGrower}. */
    @SuppressWarnings("unchecked")
    public static class LegacyTreeGrower extends TreeGrower {
        public LegacyTreeGrower(String name, Optional<?> megaTree, Optional<?> tree, Optional<?> flowers) {
            this(name, 0.0f, megaTree, Optional.empty(), tree, Optional.empty(), flowers, Optional.empty());
        }

        public LegacyTreeGrower(
                String name,
                float secondaryChance,
                Optional<?> megaTree,
                Optional<?> secondaryMegaTree,
                Optional<?> tree,
                Optional<?> secondaryTree,
                Optional<?> flowers,
                Optional<?> secondaryFlowers
        ) {
            super(
                    name,
                    toWeightedTreeList(tree, secondaryChance, secondaryTree),
                    toWeightedTreeList(megaTree, secondaryChance, secondaryMegaTree),
                    toWeightedTreeList(flowers, secondaryChance, secondaryFlowers),
                    firstTreeKey(tree, secondaryTree)
            );
        }
    }

    /** Backport for pre-26.3 {@code CreativeModeTab.builder()} zero-arg factory. */
    public static CreativeModeTab.Builder createCreativeModeTabBuilder() {
        return CreativeModeTab.builder(CreativeModeTab.Row.TOP, 0);
    }

    /** Backport for {@code Registries.CONFIGURED_FEATURE} & {@code CONFIGURED_CARVER} & {@code LOOT_NUMBER_PROVIDER_TYPE} removed in 26.3. */
    public static final ResourceKey<Registry<ConfiguredFeature<?, ?>>> CONFIGURED_FEATURE_REGISTRY =
            ResourceKey.createRegistryKey(Identifier.withDefaultNamespace("worldgen/configured_feature"));
    public static final ResourceKey<Registry<ConfiguredWorldCarver<?>>> CONFIGURED_CARVER_REGISTRY =
            ResourceKey.createRegistryKey(Identifier.withDefaultNamespace("worldgen/configured_carver"));
    public static final ResourceKey<Registry<MapCodec<?>>> LOOT_NUMBER_PROVIDER_TYPE_REGISTRY =
            ResourceKey.createRegistryKey(Identifier.withDefaultNamespace("loot_number_provider_type"));

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static final Registry<LegacyAbstractWorldCarver<?>> CARVER_BUILTIN_REGISTRY =
            new net.minecraft.core.MappedRegistry<>(
                    (ResourceKey) net.minecraft.core.registries.Registries.CARVER,
                    com.mojang.serialization.Lifecycle.stable()
            );

    private static final java.util.concurrent.atomic.AtomicInteger PAINTING_SEQ =
            new java.util.concurrent.atomic.AtomicInteger(1);

    public static net.minecraft.world.entity.decoration.painting.PaintingVariant createPaintingVariant(int width, int height) {
        ResourceKey<?> pending = io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.currentRegistrationKey();
        Identifier assetId = pending != null
                ? pending.identifier()
                : Identifier.fromNamespaceAndPath("mc_bridge", "legacy_painting_" + PAINTING_SEQ.getAndIncrement());
        int blocksW = width >= 16 && width % 16 == 0 ? width / 16 : Math.max(1, width);
        int blocksH = height >= 16 && height % 16 == 0 ? height / 16 : Math.max(1, height);
        return new net.minecraft.world.entity.decoration.painting.PaintingVariant(
                blocksW,
                blocksH,
                assetId,
                java.util.Optional.empty(),
                java.util.Optional.empty()
        );
    }

    /** Backport helpers & subclass adapter for NeoForge {@code FlowerPotBlock}. */
    private static Block resolvePottedBlock(Supplier<? extends Block> flower) {
        if (flower != null) {
            try {
                Block resolved = flower.get();
                if (resolved != null) {
                    return resolved;
                }
            } catch (Throwable ignored) {
            }
        }
        return Blocks.AIR;
    }

    public static FlowerPotBlock createFlowerPotBlock(
            Supplier<? extends FlowerPotBlock> emptyPot,
            Supplier<? extends Block> flower,
            BlockBehaviour.Properties properties
    ) {
        return new FlowerPotBlock(resolvePottedBlock(flower), properties);
    }

    public static void addFlowerPotPlant(
            FlowerPotBlock emptyPot,
            Identifier flowerId,
            Supplier<? extends Block> pottedPot
    ) {
        // Vanilla FlowerPotBlock maps potted blocks statically on construction; safe no-op.
    }

    public static FlowerPotBlock getEmptyPot(FlowerPotBlock self) {
        return Blocks.FLOWER_POT instanceof FlowerPotBlock fp ? fp : self;
    }

    public static class LegacyFlowerPotBlock extends FlowerPotBlock {
        public LegacyFlowerPotBlock(Block content, BlockBehaviour.Properties properties) {
            super(content, properties);
        }

        public LegacyFlowerPotBlock(
                Supplier<? extends FlowerPotBlock> emptyPot,
                Supplier<? extends Block> flower,
                BlockBehaviour.Properties properties
        ) {
            super(resolvePottedBlock(flower), properties);
        }

        public FlowerPotBlock getEmptyPot() {
            return (FlowerPotBlock) Blocks.FLOWER_POT;
        }
    }

    /** Backport factory & subclass adapter for {@code MobEffect(MobEffectCategory, int, Function)}. */
    public static MobEffect createMobEffect(
            MobEffectCategory category,
            int color,
            Function<MobEffectInstance, ParticleOptions> particleFactory
    ) {
        return new LegacyMobEffect(category, color, particleFactory);
    }

    public static class LegacyMobEffect extends MobEffect {
        private final Function<MobEffectInstance, ParticleOptions> legacyParticleFactory;

        protected LegacyMobEffect(MobEffectCategory category, int color) {
            super(category, color);
            this.legacyParticleFactory = null;
        }

        protected LegacyMobEffect(MobEffectCategory category, int color, ParticleOptions particle) {
            super(category, color, particle);
            this.legacyParticleFactory = null;
        }

        protected LegacyMobEffect(
                MobEffectCategory category,
                int color,
                Function<MobEffectInstance, ParticleOptions> particleFactory
        ) {
            super(category, color);
            this.legacyParticleFactory = particleFactory;
        }

        @Override
        public ParticleOptions createParticleOptions(MobEffectInstance effect) {
            return legacyParticleFactory != null
                    ? legacyParticleFactory.apply(effect)
                    : super.createParticleOptions(effect);
        }

        public MobEffect addAttributeModifier(
                net.minecraft.world.entity.ai.attributes.Attribute attribute,
                String uuid,
                double amount,
                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation operation
        ) {
            return LegacyWorldgenAndDataBridge.addEffectAttributeModifier(this, attribute, uuid, amount, operation);
        }

        public boolean applyEffectTick(net.minecraft.world.entity.LivingEntity entity, int amplifier) {
            return true;
        }

        public void addAttributeModifiers(
                net.minecraft.world.entity.LivingEntity entity,
                net.minecraft.world.entity.ai.attributes.AttributeMap map,
                int amplifier
        ) {
        }

        public void removeAttributeModifiers(
                net.minecraft.world.entity.LivingEntity entity,
                net.minecraft.world.entity.ai.attributes.AttributeMap map,
                int amplifier
        ) {
        }
    }

    @SuppressWarnings("unchecked")
    public static Holder<net.minecraft.world.entity.ai.attributes.Attribute> coerceAttributeHolder(Object attr) {
        if (attr instanceof Holder<?> h) {
            return (Holder<net.minecraft.world.entity.ai.attributes.Attribute>) h;
        }
        if (attr instanceof net.minecraft.world.entity.ai.attributes.Attribute a) {
            try {
                return net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.wrapAsHolder(a);
            } catch (Throwable ignored) {
                return Holder.direct(a);
            }
        }
        return net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED;
    }

    public static MobEffect addEffectAttributeModifier(
            MobEffect effect,
            net.minecraft.world.entity.ai.attributes.Attribute attribute,
            String uuid,
            double amount,
            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation operation
    ) {
        if (effect == null) {
            return null;
        }
        String raw = uuid != null ? uuid.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]", "_") : "effect";
        if (raw.isEmpty()) {
            raw = "effect";
        }
        Identifier id = Identifier.fromNamespaceAndPath("mc_bridge", "effect_mod_" + raw);
        return effect.addAttributeModifier(
                coerceAttributeHolder(attribute),
                id,
                amount,
                operation != null ? operation : net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE
        );
    }

    public static net.minecraft.world.entity.ai.attributes.AttributeSupplier.Builder addAttributeToBuilder(
            net.minecraft.world.entity.ai.attributes.AttributeSupplier.Builder builder,
            net.minecraft.world.entity.ai.attributes.Attribute attribute
    ) {
        return builder.add(coerceAttributeHolder(attribute));
    }

    public static net.minecraft.world.entity.ai.attributes.AttributeSupplier.Builder addAttributeToBuilder(
            net.minecraft.world.entity.ai.attributes.AttributeSupplier.Builder builder,
            net.minecraft.world.entity.ai.attributes.Attribute attribute,
            double value
    ) {
        return builder.add(coerceAttributeHolder(attribute), value);
    }

    public static net.minecraft.world.item.alchemy.Potion createPotion() {
        return createPotion(new net.minecraft.world.effect.MobEffectInstance[0]);
    }

    public static net.minecraft.world.item.alchemy.Potion createPotion(
            net.minecraft.world.effect.MobEffectInstance... effects
    ) {
        ResourceKey<?> pending = io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.currentRegistrationKey();
        String name = pending != null ? pending.identifier().getPath() : "legacy_potion";
        return new net.minecraft.world.item.alchemy.Potion(
                name,
                effects != null ? effects : new net.minecraft.world.effect.MobEffectInstance[0]
        );
    }

    private static final ThreadLocal<java.util.IdentityHashMap<Item, Boolean>> DEFAULT_INSTANCE_GUARD =
            ThreadLocal.withInitial(java.util.IdentityHashMap::new);

    public static ItemStack safeGetDefaultInstance(Item item) {
        if (item == null) {
            return ItemStack.EMPTY;
        }
        try {
            var holder = item.builtInRegistryHolder();
            if (holder != null && !holder.areComponentsBound()) {
                io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.DeferredRegister.ensureBuiltinDataComponentsBound();
                if (!holder.areComponentsBound()) {
                    holder.bindComponents(net.minecraft.core.component.DataComponents.COMMON_ITEM_COMPONENTS);
                }
            }
        } catch (Throwable ignored) {
        }
        java.util.IdentityHashMap<Item, Boolean> active = DEFAULT_INSTANCE_GUARD.get();
        if (active.containsKey(item)) {
            return new ItemStack(item);
        }
        active.put(item, Boolean.TRUE);
        try {
            return item.getDefaultInstance();
        } finally {
            active.remove(item);
        }
    }

    public static net.minecraft.world.item.crafting.Ingredient ingredientOf(ItemStack stack) {
        Item item = (stack != null && !stack.isEmpty()) ? stack.getItem() : null;
        return item != null
                ? net.minecraft.world.item.crafting.Ingredient.of(item)
                : net.minecraft.world.item.crafting.Ingredient.of(net.minecraft.core.HolderSet.empty());
    }

    public static net.minecraft.world.item.crafting.Ingredient ingredientOf(ItemStack[] stacks) {
        if (stacks == null || stacks.length == 0) {
            return net.minecraft.world.item.crafting.Ingredient.of(net.minecraft.core.HolderSet.empty());
        }
        java.util.List<net.minecraft.world.level.ItemLike> items = new java.util.ArrayList<>(stacks.length);
        for (ItemStack s : stacks) {
            if (s != null && !s.isEmpty()) {
                items.add(s.getItem());
            }
        }
        return items.isEmpty()
                ? net.minecraft.world.item.crafting.Ingredient.of(net.minecraft.core.HolderSet.empty())
                : net.minecraft.world.item.crafting.Ingredient.of(items.stream());
    }

    /** Backport for removed pre-26.3 {@code ImprovedNoise}. */
    public static class LegacyImprovedNoise {
        private final net.minecraft.world.level.levelgen.synth.PerlinNoise delegate;

        public LegacyImprovedNoise(RandomSource random) {
            this.delegate = new net.minecraft.world.level.levelgen.synth.PerlinNoise(
                    random != null ? random : RandomSource.create(0L)
            );
        }

        public double noise(double x, double y, double z) {
            return delegate.get(x, y, z);
        }

        public double noise(double x, double y, double z, double yScale, double yMax) {
            return delegate.get(x, y, z);
        }

        public double noiseWithDerivative(double x, double y, double z, double[] values) {
            return delegate.get(x, y, z);
        }
    }

    /** Backport for pre-26.3 octave-based {@code PerlinNoise}. */
    public static class LegacyPerlinNoise {
        private final LegacyImprovedNoise[] levels;

        protected LegacyPerlinNoise(RandomSource random, int octaves) {
            RandomSource safe = random != null ? random : RandomSource.create(0L);
            this.levels = new LegacyImprovedNoise[Math.max(1, octaves)];
            for (int i = 0; i < this.levels.length; i++) {
                this.levels[i] = new LegacyImprovedNoise(safe);
            }
        }

        public static LegacyPerlinNoise create(RandomSource random, int... octaves) {
            return new LegacyPerlinNoise(random, octaves != null ? Math.max(1, octaves.length) : 8);
        }

        public static LegacyPerlinNoise create(RandomSource random, java.util.List<Integer> octaves) {
            return new LegacyPerlinNoise(random, octaves != null ? Math.max(1, octaves.size()) : 8);
        }

        public static LegacyPerlinNoise create(RandomSource random, java.util.stream.IntStream octaves) {
            return new LegacyPerlinNoise(random, octaves != null ? Math.max(1, (int) octaves.count()) : 8);
        }

        public static LegacyPerlinNoise create(RandomSource random, int firstOctave, double... amplitudes) {
            return new LegacyPerlinNoise(random, amplitudes != null ? Math.max(1, amplitudes.length) : 8);
        }

        public static LegacyPerlinNoise createLegacyForBlendedNoise(RandomSource random, java.util.stream.IntStream octaves) {
            return create(random, octaves);
        }

        public static double wrap(double value) {
            return value - Math.floor(value / 3.3554432E7D + 0.5D) * 3.3554432E7D;
        }

        public LegacyImprovedNoise getOctaveNoise(int octave) {
            int idx = Math.floorMod(octave, levels.length);
            return levels[idx];
        }

        public double getValue(double x, double y, double z) {
            return levels[0].noise(x, y, z);
        }
    }

    /** Superclass & factory adapter for {@code BlendedNoise} (final record in 26.3). */
    public static class LegacyBlendedNoise implements net.minecraft.world.level.levelgen.densityfunction.DensityFunction {
        public static final com.mojang.serialization.MapCodec<LegacyBlendedNoise> CODEC =
                MapCodec.unit(() -> new LegacyBlendedNoise(1.0, 1.0, 80.0, 160.0, 8.0));

        public final LegacyPerlinNoise minLimitNoise;
        public final LegacyPerlinNoise maxLimitNoise;
        public final LegacyPerlinNoise mainNoise;
        public final double xzScale;
        public final double yScale;
        public final double xzFactor;
        public final double yFactor;
        private final double smearScaleMultiplier;
        private final net.minecraft.world.level.levelgen.synth.BlendedNoise delegate;

        public LegacyBlendedNoise(
                RandomSource random,
                double xzScale,
                double yScale,
                double xzFactor,
                double yFactor,
                double smearScaleMultiplier
        ) {
            this.minLimitNoise = new LegacyPerlinNoise(random, 16);
            this.maxLimitNoise = new LegacyPerlinNoise(random, 16);
            this.mainNoise = new LegacyPerlinNoise(random, 8);
            this.xzScale = xzScale;
            this.yScale = yScale;
            this.xzFactor = xzFactor;
            this.yFactor = yFactor;
            this.smearScaleMultiplier = smearScaleMultiplier;
            this.delegate = new net.minecraft.world.level.levelgen.synth.BlendedNoise(
                    xzScale, yScale, xzFactor, yFactor, smearScaleMultiplier
            );
        }

        public LegacyBlendedNoise(
                double xzScale,
                double yScale,
                double xzFactor,
                double yFactor,
                double smearScaleMultiplier
        ) {
            this(RandomSource.create(0L), xzScale, yScale, xzFactor, yFactor, smearScaleMultiplier);
        }

        public static LegacyBlendedNoise createUnseeded(
                double xzScale,
                double yScale,
                double xzFactor,
                double yFactor,
                double smearScaleMultiplier
        ) {
            return new LegacyBlendedNoise(xzScale, yScale, xzFactor, yFactor, smearScaleMultiplier);
        }

        public LegacyBlendedNoise withNewRandom(RandomSource random) {
            return new LegacyBlendedNoise(random, xzScale, yScale, xzFactor, yFactor, smearScaleMultiplier);
        }

        public double sampleAndClampNoise(
                int x, int y, int z,
                double xzScale, double yScale, double xzFactor, double yFactor
        ) {
            return minLimitNoise.getValue(x * xzScale, y * yScale, z * xzScale);
        }

        @Override
        public net.minecraft.world.level.levelgen.densityfunction.DensitySampler compileSampler(
                net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CompileContext ctx
        ) {
            return delegate.compileSampler(ctx);
        }

        @Override
        public net.minecraft.world.level.levelgen.densityfunction.DensityFunction rewriteChildren(
                net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule rule
        ) {
            return delegate.rewriteChildren(rule);
        }

        @Override
        public net.minecraft.util.Interval range() {
            return delegate.range();
        }

        @Override
        public int domainAxes() {
            return delegate.domainAxes();
        }

        @Override
        public com.mojang.serialization.MapCodec<? extends net.minecraft.world.level.levelgen.densityfunction.DensityFunction> codec() {
            return delegate.codec();
        }
    }

    /** Superclass adapter for legacy mods extending pre-26.3 {@code Feature<FC>} (now an interface). */
    public abstract static class LegacyAbstractFeature<FC extends FeatureConfiguration> implements Feature {
        public static final Feature DEFAULT_FEATURE = new LegacyAbstractFeature<NoneFeatureConfiguration>(NoneFeatureConfiguration.CODEC) {
            @Override
            public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
                return false;
            }
        };

        private final MapCodec<Feature> codec;

        protected LegacyAbstractFeature(Codec<FC> configCodec) {
            this.codec = new MapCodec<>() {
                @Override
                public <T> java.util.stream.Stream<T> keys(com.mojang.serialization.DynamicOps<T> ops) {
                    return java.util.stream.Stream.empty();
                }

                @Override
                public <T> com.mojang.serialization.DataResult<Feature> decode(
                        com.mojang.serialization.DynamicOps<T> ops,
                        com.mojang.serialization.MapLike<T> input
                ) {
                    FC decodedConfig = null;
                    if (configCodec != null && input != null) {
                        try {
                            T mapVal = ops.createMap(input.entries());
                            decodedConfig = configCodec.parse(ops, mapVal).result().orElse(null);
                        } catch (Throwable ignored) {
                        }
                    }
                    return com.mojang.serialization.DataResult.success(
                            new BoundFeatureInstance<>(LegacyAbstractFeature.this, decodedConfig)
                    );
                }

                @Override
                public <T> com.mojang.serialization.RecordBuilder<T> encode(
                        Feature input,
                        com.mojang.serialization.DynamicOps<T> ops,
                        com.mojang.serialization.RecordBuilder<T> prefix
                ) {
                    return prefix;
                }
            };
        }

        private static final class BoundFeatureInstance<FC extends FeatureConfiguration> implements Feature {
            private final LegacyAbstractFeature<FC> delegate;
            private final FC config;

            BoundFeatureInstance(LegacyAbstractFeature<FC> delegate, FC config) {
                this.delegate = delegate;
                this.config = config;
            }

            @Override
            public MapCodec<? extends Feature> codec() {
                return delegate.codec();
            }

            @Override
            public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos) {
                if (config == null) {
                    return false;
                }
                try {
                    return delegate.place(new FeaturePlaceContext<>(Optional.empty(), level, generator, random, pos, config));
                } catch (Throwable ignored) {
                    return false;
                }
            }
        }

        @Override
        public MapCodec<? extends Feature> codec() {
            return codec;
        }

        public static java.util.function.Predicate<BlockState> isReplaceable(TagKey<Block> blockTag) {
            return state -> state != null && state.is(blockTag);
        }

        public abstract boolean place(FeaturePlaceContext<FC> context);

        @Override
        public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos) {
            return false;
        }
    }

    /** Superclass adapter for pre-26.3 {@code AbstractHugeMushroomFeature} (now an interface). */
    public static class LegacyAbstractHugeMushroomFeature extends LegacyAbstractFeature<HugeMushroomFeatureConfiguration>
            implements AbstractHugeMushroomFeature {
        protected LegacyAbstractHugeMushroomFeature(Codec<HugeMushroomFeatureConfiguration> codec) {
            super(codec);
        }

        @Override
        public Holder<BlockStateProvider> capProvider() {
            return null;
        }

        @Override
        public Holder<BlockStateProvider> stemProvider() {
            return null;
        }

        @Override
        public int foliageRadius() {
            return 2;
        }

        @Override
        public BlockPredicate canPlaceOn() {
            return BlockPredicate.alwaysTrue();
        }

        @Override
        @SuppressWarnings("unchecked")
        public MapCodec<? extends AbstractHugeMushroomFeature> codec() {
            return (MapCodec<? extends AbstractHugeMushroomFeature>) super.codec();
        }

        @Override
        public int getTreeRadiusForHeight(int p1, int p2, int foliageRadius, int y) {
            return y <= 3 ? 0 : foliageRadius;
        }

        @Override
        public void makeCap(WorldGenLevel level, RandomSource random, BlockPos pos, int height, BlockPos.MutableBlockPos mutablePos) {
        }

        protected void makeCap(
                WorldGenLevel level,
                RandomSource random,
                BlockPos pos,
                int height,
                BlockPos.MutableBlockPos mutablePos,
                HugeMushroomFeatureConfiguration config
        ) {
        }

        @Override
        public int getTreeHeight(RandomSource random) {
            return 5;
        }

        @Override
        public boolean place(FeaturePlaceContext<HugeMushroomFeatureConfiguration> context) {
            return false;
        }
    }

    public static class LegacyHugeBrownMushroomFeature extends LegacyAbstractHugeMushroomFeature {
        protected LegacyHugeBrownMushroomFeature(Codec<HugeMushroomFeatureConfiguration> codec) {
            super(codec);
        }
    }

    public static class LegacyHugeRedMushroomFeature extends LegacyAbstractHugeMushroomFeature {
        protected LegacyHugeRedMushroomFeature(Codec<HugeMushroomFeatureConfiguration> codec) {
            super(codec);
        }
    }

    public static class LegacyMonsterRoomFeature extends LegacyAbstractFeature<NoneFeatureConfiguration> {
        protected LegacyMonsterRoomFeature(Codec<NoneFeatureConfiguration> codec) {
            super(codec);
        }

        @Override
        public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
            return false;
        }
    }

    /** Backport for pre-26.3 {@code ChestBlock} constructors. */
    public static class LegacyChestBlock extends ChestBlock {
        public LegacyChestBlock(BlockBehaviour.Properties properties, Supplier<BlockEntityType<? extends ChestBlockEntity>> blockEntityType) {
            super(blockEntityType, SoundEvents.CHEST_OPEN, SoundEvents.CHEST_CLOSE, properties);
        }

        public LegacyChestBlock(Supplier<BlockEntityType<? extends ChestBlockEntity>> blockEntityType, BlockBehaviour.Properties properties) {
            super(blockEntityType, SoundEvents.CHEST_OPEN, SoundEvents.CHEST_CLOSE, properties);
        }

        public LegacyChestBlock(Supplier<BlockEntityType<? extends ChestBlockEntity>> blockEntityType, SoundEvent openSound, SoundEvent closeSound, BlockBehaviour.Properties properties) {
            super(blockEntityType, openSound, closeSound, properties);
        }

        public static Container getContainer(LegacyChestBlock block, BlockState state, Level level, BlockPos pos, boolean override) {
            return ChestBlock.getContainer(block, state, level, pos, override);
        }
    }

    /** Mutable compatibility registry mirror for pre-26.3 {@code LootContextParamSets.REGISTRY}. */
    public static final com.google.common.collect.BiMap<Identifier, net.minecraft.util.context.ContextKeySet> LOOT_CONTEXT_PARAM_SETS_REGISTRY =
            com.google.common.collect.HashBiMap.create();

    /** Backport for Forge/NeoForge {@code RecipeType.simple(Identifier)} helper. */
    public static <T extends Recipe<?>> RecipeType<T> createSimpleRecipeType(Identifier id) {
        String name = String.valueOf(id);
        return new RecipeType<>() {
            @Override
            public String toString() {
                return name;
            }
        };
    }

    // ===================== EXTENDED 1.20.1–1.21.4 MC COMPAT STUBS =====================

    public static class PortalInfo {
        public final net.minecraft.world.phys.Vec3 pos;
        public final net.minecraft.world.phys.Vec3 speed;
        public final float yRot;
        public final float xRot;
        public PortalInfo(net.minecraft.world.phys.Vec3 pos, net.minecraft.world.phys.Vec3 speed, float yRot, float xRot) {
            this.pos = pos; this.speed = speed; this.yRot = yRot; this.xRot = xRot;
        }
    }

    public static class CarverDebugSettings {
        public static final CarverDebugSettings DEFAULT = new CarverDebugSettings();
    }

    public static class BannerPatternBuilder {
        private final java.util.List<Object> patterns = new java.util.ArrayList<>();
        public BannerPatternBuilder addPattern(Object pattern, net.minecraft.world.item.DyeColor color) { return this; }
    }

    public static class ItemsAndEmeraldsToItems {
        public ItemsAndEmeraldsToItems(net.minecraft.world.level.ItemLike fromItem, int fromCount, int emeraldCost, net.minecraft.world.item.Item toItem, int toCount, int maxUses, int villagerXp) {}
        public ItemsAndEmeraldsToItems(net.minecraft.world.level.ItemLike fromItem, int fromCount, net.minecraft.world.item.Item toItem, int toCount, int maxUses, int villagerXp) {}
    }

    public static class LootTableReference {}

    public static class LootingEnchantFunction {
        public static Builder lootingMultiplier(Object provider) { return new Builder(); }
        public static class Builder {}
    }

    public static class ItemModelGenerators {
        public record TrimModelData(String name, Identifier id, java.util.Map<?, ?> overrideArmorMaterials) {}
    }

    public static class FrostWalkerEnchantment {
        public static void onEntityMoved(net.minecraft.world.entity.LivingEntity living, Level level, BlockPos pos, int levelConf) {}
    }

    public static class IngredientTagValue {
        private final TagKey<Item> tag;
        public IngredientTagValue(TagKey<Item> tag) { this.tag = tag; }
        public TagKey<Item> tag() { return tag; }
    }

    public static final class DebugPackets {
        private DebugPackets() {}
        public static void sendGoalSelector(Level level, Mob mob, Object selector) {}
        public static void sendPathFindingPacket(Level level, Mob mob, Object path, float maxDistance) {}
    }

    public static final class SurfaceRulesContext {}
    public interface SurfaceRulesSurfaceRule {}
    public interface ChunkProgressListenerFactory {}

    /** Backport for 11-argument 1.20.x {@code BlockSetType} constructor -> 14-argument 26.3 constructor. */
    public static net.minecraft.world.level.block.state.properties.BlockSetType createBlockSetType(
            String name,
            boolean canOpenByHand,
            net.minecraft.world.level.block.SoundType soundType,
            SoundEvent doorClose,
            SoundEvent doorOpen,
            SoundEvent trapdoorClose,
            SoundEvent trapdoorOpen,
            SoundEvent pressurePlateClickOff,
            SoundEvent pressurePlateClickOn,
            SoundEvent buttonClickOff,
            SoundEvent buttonClickOn
    ) {
        return new net.minecraft.world.level.block.state.properties.BlockSetType(
                name,
                canOpenByHand,
                true,
                true,
                net.minecraft.world.level.block.state.properties.BlockSetType.PressurePlateSensitivity.EVERYTHING,
                soundType,
                doorClose,
                doorOpen,
                trapdoorClose,
                trapdoorOpen,
                pressurePlateClickOff,
                pressurePlateClickOn,
                buttonClickOff,
                buttonClickOn
        );
    }

    /** Backport for removed {@code PlacementUtils.filtered(Feature, FeatureConfiguration, BlockPredicate)}. */
    public static Holder<net.minecraft.world.level.levelgen.placement.PlacedFeature> placementFiltered(
            Feature feature,
            FeatureConfiguration config,
            BlockPredicate predicate
    ) {
        return Holder.direct(new net.minecraft.world.level.levelgen.placement.PlacedFeature(
                Holder.direct(feature != null ? feature : LegacyAbstractFeature.DEFAULT_FEATURE),
                java.util.List.of()
        ));
    }

    /** Compatibility marker interface replacing pre-26.3 {@code RecipeSerializer} when implemented by mod classes. */
    public interface LegacyRecipeSerializer<T extends Recipe<?>> {}

    /** Coerces {@link SimpleCraftingRecipeSerializer} or arbitrary shim serializer to MC 26.3 {@code RecipeSerializer}. */
    public static RecipeSerializer<?> asVanillaRecipeSerializer(Object obj) {
        if (obj instanceof RecipeSerializer<?> rs) {
            return rs;
        }
        if (obj instanceof SimpleCraftingRecipeSerializer<?> simple) {
            return simple.toRecipeSerializer();
        }
        return new RecipeSerializer<>(MapCodec.unit(null), null);
    }

    /** Backport for 1.20.x–1.21.1 {@code FenceGateBlock(Properties, SoundEvent, SoundEvent)} constructor. */
    public static net.minecraft.world.level.block.FenceGateBlock createFenceGateBlock(
            BlockBehaviour.Properties props,
            SoundEvent openSound,
            SoundEvent closeSound
    ) {
        return new net.minecraft.world.level.block.FenceGateBlock(
                net.minecraft.world.level.block.state.properties.WoodType.OAK,
                props
        );
    }

    /** Superclass & constructor adapter for swapped {@code MushroomBlock(Properties, ResourceKey)} parameter order. */
    public static class LegacyMushroomBlock extends net.minecraft.world.level.block.MushroomBlock {
        @SuppressWarnings({"unchecked", "rawtypes"})
        public LegacyMushroomBlock(ResourceKey<?> featureKey, BlockBehaviour.Properties props) {
            super((ResourceKey) (featureKey != null ? featureKey : ResourceKey.create(
                    net.minecraft.core.registries.Registries.FEATURE,
                    Identifier.withDefaultNamespace("huge_red_mushroom")
            )), LegacyToolAndArmorItems.applyPendingBlockId(props));
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public LegacyMushroomBlock(BlockBehaviour.Properties props, ResourceKey<?> featureKey) {
            super((ResourceKey) (featureKey != null ? featureKey : ResourceKey.create(
                    net.minecraft.core.registries.Registries.FEATURE,
                    Identifier.withDefaultNamespace("huge_red_mushroom")
            )), LegacyToolAndArmorItems.applyPendingBlockId(props));
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public LegacyMushroomBlock(BlockBehaviour.Properties props, Supplier<?> featureSupplier) {
            super((ResourceKey) ResourceKey.create(
                    net.minecraft.core.registries.Registries.FEATURE,
                    Identifier.withDefaultNamespace("huge_red_mushroom")
            ), LegacyToolAndArmorItems.applyPendingBlockId(props));
        }
    }

    public static net.minecraft.world.level.block.MushroomBlock createMushroomBlock(
            BlockBehaviour.Properties props,
            ResourceKey<?> featureKey
    ) {
        return new LegacyMushroomBlock(props, featureKey);
    }

    /** Backport for 1.20.x–1.21.1 {@code BoatItem(boolean, Boat.Type, Item.Properties)} constructor. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.world.item.BoatItem createBoatItem(
            boolean hasChest,
            BoatType type,
            net.minecraft.world.item.Item.Properties props
    ) {
        String name = (type != null ? type.name().toLowerCase(java.util.Locale.ROOT) : "oak")
                + (hasChest ? "_chest_boat" : "_boat");
        net.minecraft.world.entity.EntityType<?> entityType = null;
        try {
            entityType = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(
                    Identifier.withDefaultNamespace(name)
            );
            if (entityType == null) {
                entityType = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(
                        Identifier.withDefaultNamespace(hasChest ? "oak_chest_boat" : "oak_boat")
                );
            }
        } catch (Throwable ignored) {
            // Outside MC bootstrap (e.g., unit tests).
        }
        return new net.minecraft.world.item.BoatItem(
                (net.minecraft.world.entity.EntityType) entityType,
                LegacyToolAndArmorItems.applyPendingItemId(props)
        );
    }

    /** Backport overload for alternate parameter ordering {@code (Boat.Type, Item.Properties, boolean)}. */
    public static net.minecraft.world.item.BoatItem createBoatItem(
            BoatType type,
            net.minecraft.world.item.Item.Properties props,
            boolean hasChest
    ) {
        return createBoatItem(hasChest, type, props);
    }

    private static final java.util.Map<String, java.util.Map<Item, net.minecraft.core.cauldron.CauldronInteraction>> CAULDRON_COMPAT_MAPS =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<Item, net.minecraft.core.cauldron.CauldronInteraction> newCauldronInteractionOpenHashMap() {
        return new it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<>();
    }

    public static java.util.Map<Item, net.minecraft.core.cauldron.CauldronInteraction> newCauldronInteractionMap() {
        return new it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<>();
    }

    @SuppressWarnings("unchecked")
    public static java.util.Map<Item, net.minecraft.core.cauldron.CauldronInteraction> resolveCauldronMap(String fieldName) {
        String key = fieldName != null ? fieldName : "EMPTY";
        return CAULDRON_COMPAT_MAPS.computeIfAbsent(key, name -> {
            try {
                java.lang.reflect.Field f = net.minecraft.core.cauldron.CauldronInteractions.class.getField(name);
                Object dispatcher = f.get(null);
                if (dispatcher != null) {
                    java.lang.reflect.Field itemsField = dispatcher.getClass().getDeclaredField("items");
                    itemsField.setAccessible(true);
                    Object items = itemsField.get(dispatcher);
                    if (items instanceof java.util.Map<?, ?> map) {
                        return (java.util.Map<Item, net.minecraft.core.cauldron.CauldronInteraction>) map;
                    }
                }
            } catch (Throwable ignored) {
            }
            return new it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<>();
        });
    }

    public static net.minecraft.core.cauldron.CauldronInteraction resolveCauldronInteraction(String fieldName) {
        if ("DEFAULT".equals(fieldName)) {
            return net.minecraft.core.cauldron.CauldronInteraction.DEFAULT;
        }
        String methodName = switch (fieldName != null ? fieldName : "") {
            case "DYED_ITEM" -> "dyedItemIteration";
            case "SHULKER_BOX" -> "shulkerBoxInteraction";
            case "BANNER" -> "bannerInteraction";
            case "FILL_WATER" -> "fillWaterInteraction";
            case "FILL_LAVA" -> "fillLavaInteraction";
            case "FILL_POWDER_SNOW" -> "fillPowderSnowInteraction";
            default -> null;
        };
        if (methodName != null) {
            try {
                java.lang.reflect.Method m = net.minecraft.core.cauldron.CauldronInteractions.class.getDeclaredMethod(
                        methodName,
                        net.minecraft.world.level.block.state.BlockState.class,
                        Level.class,
                        BlockPos.class,
                        net.minecraft.world.entity.player.Player.class,
                        net.minecraft.world.InteractionHand.class,
                        ItemStack.class
                );
                m.setAccessible(true);
                return (state, level, pos, player, hand, stack) -> {
                    try {
                        return (net.minecraft.world.InteractionResult) m.invoke(null, state, level, pos, player, hand, stack);
                    } catch (Throwable t) {
                        return net.minecraft.world.InteractionResult.TRY_WITH_EMPTY_HAND;
                    }
                };
            } catch (Throwable ignored) {
            }
        }
        return net.minecraft.core.cauldron.CauldronInteraction.DEFAULT;
    }

    /** Superclass adapter accepting both {@code Dispatcher} and legacy {@code Map<Item, CauldronInteraction>}. */
    public abstract static class LegacyAbstractCauldronBlock extends net.minecraft.world.level.block.AbstractCauldronBlock {
        protected LegacyAbstractCauldronBlock(
                BlockBehaviour.Properties props,
                net.minecraft.core.cauldron.CauldronInteraction.Dispatcher dispatcher
        ) {
            super(
                    LegacyToolAndArmorItems.applyPendingBlockId(props),
                    dispatcher != null ? dispatcher : new net.minecraft.core.cauldron.CauldronInteraction.Dispatcher()
            );
        }

        protected LegacyAbstractCauldronBlock(BlockBehaviour.Properties props, java.util.Map<?, ?> legacyMap) {
            super(LegacyToolAndArmorItems.applyPendingBlockId(props), toDispatcher(legacyMap));
        }

        @SuppressWarnings("unchecked")
        private static net.minecraft.core.cauldron.CauldronInteraction.Dispatcher toDispatcher(java.util.Map<?, ?> legacyMap) {
            net.minecraft.core.cauldron.CauldronInteraction.Dispatcher dispatcher =
                    new net.minecraft.core.cauldron.CauldronInteraction.Dispatcher();
            if (legacyMap != null && !legacyMap.isEmpty()) {
                try {
                    java.lang.reflect.Field itemsField = dispatcher.getClass().getDeclaredField("items");
                    itemsField.setAccessible(true);
                    Object target = itemsField.get(dispatcher);
                    if (target instanceof java.util.Map map) {
                        legacyMap.forEach((k, v) -> {
                            if (k instanceof Item item && v instanceof net.minecraft.core.cauldron.CauldronInteraction ci) {
                                map.put(item, ci);
                            }
                        });
                    }
                } catch (Throwable ignored) {
                }
            }
            return dispatcher;
        }
    }

    /** Superclass & constructor adapter for {@code SaplingBlock(AbstractTreeGrower, Properties)}. */
    public static class LegacySaplingBlock extends net.minecraft.world.level.block.SaplingBlock {
        public LegacySaplingBlock(
                net.minecraft.world.level.block.grower.TreeGrower grower,
                BlockBehaviour.Properties props
        ) {
            super(
                    grower != null ? grower : net.minecraft.world.level.block.grower.TreeGrower.OAK,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacySaplingBlock(AbstractTreeGrower grower, BlockBehaviour.Properties props) {
            super(
                    net.minecraft.world.level.block.grower.TreeGrower.OAK,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }
    }

    public static net.minecraft.world.level.block.SaplingBlock createSaplingBlock(
            AbstractTreeGrower grower,
            BlockBehaviour.Properties props
    ) {
        return new LegacySaplingBlock(grower, props);
    }

    public static net.minecraft.world.level.block.SaplingBlock createSaplingBlock(
            net.minecraft.world.level.block.grower.TreeGrower grower,
            BlockBehaviour.Properties props
    ) {
        return new LegacySaplingBlock(grower, props);
    }

    /** Superclass & constructor adapter for {@code SandBlock(int dustColor, Properties)}. */
    public static class LegacySandBlock extends net.minecraft.world.level.block.SandBlock {
        public LegacySandBlock(net.minecraft.util.ColorRGBA dustColor, BlockBehaviour.Properties props) {
            super(
                    dustColor != null ? dustColor : new net.minecraft.util.ColorRGBA(14406560),
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacySandBlock(int dustColor, BlockBehaviour.Properties props) {
            super(new net.minecraft.util.ColorRGBA(dustColor), LegacyToolAndArmorItems.applyPendingBlockId(props));
        }
    }

    public static net.minecraft.world.level.block.SandBlock createSandBlock(
            int dustColor,
            BlockBehaviour.Properties props
    ) {
        return new LegacySandBlock(dustColor, props);
    }

    /** Superclass & constructor adapter for legacy 4-arg {@code ButtonBlock} signatures. */
    public static class LegacyButtonBlock extends net.minecraft.world.level.block.ButtonBlock {
        public LegacyButtonBlock(
                net.minecraft.world.level.block.state.properties.BlockSetType type,
                int ticksToStayPressed,
                BlockBehaviour.Properties props
        ) {
            super(
                    type != null ? type : net.minecraft.world.level.block.state.properties.BlockSetType.OAK,
                    ticksToStayPressed,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacyButtonBlock(
                BlockBehaviour.Properties props,
                net.minecraft.world.level.block.state.properties.BlockSetType type,
                int ticksToStayPressed,
                boolean arrowsCanPress
        ) {
            this(type, ticksToStayPressed, props);
        }

        public LegacyButtonBlock(
                net.minecraft.world.level.block.state.properties.BlockSetType type,
                int ticksToStayPressed,
                boolean arrowsCanPress,
                BlockBehaviour.Properties props
        ) {
            this(type, ticksToStayPressed, props);
        }
    }

    public static net.minecraft.world.level.block.ButtonBlock createButtonBlock(
            BlockBehaviour.Properties props,
            net.minecraft.world.level.block.state.properties.BlockSetType type,
            int ticksToStayPressed,
            boolean arrowsCanPress
    ) {
        return new LegacyButtonBlock(type, ticksToStayPressed, props);
    }

    public static net.minecraft.world.level.block.ButtonBlock createButtonBlock(
            net.minecraft.world.level.block.state.properties.BlockSetType type,
            int ticksToStayPressed,
            boolean arrowsCanPress,
            BlockBehaviour.Properties props
    ) {
        return new LegacyButtonBlock(type, ticksToStayPressed, props);
    }

    public static BlockBehaviour.Properties blockPropsHasPostProcess(
            BlockBehaviour.Properties props,
            BlockBehaviour.StatePredicate predicate
    ) {
        BlockBehaviour.Properties target = props != null ? props : BlockBehaviour.Properties.of();
        return target.postProcess((state, level, pos) -> pos);
    }

    public static BlockBehaviour.Properties blockPropsEmissiveRendering(
            BlockBehaviour.Properties props,
            BlockBehaviour.StatePredicate predicate
    ) {
        BlockBehaviour.Properties target = props != null ? props : BlockBehaviour.Properties.of();
        return predicate != null
                ? target.emissiveRendering(state -> predicate.test(state, EmptyBlockGetter.INSTANCE, BlockPos.ZERO))
                : target.emissiveRendering(state -> false);
    }

    /** Superclass & constructor adapter for legacy {@code FenceGateBlock} signatures. */
    public static class LegacyFenceGateBlock extends net.minecraft.world.level.block.FenceGateBlock {
        public LegacyFenceGateBlock(
                net.minecraft.world.level.block.state.properties.WoodType type,
                BlockBehaviour.Properties props
        ) {
            super(
                    type != null ? type : net.minecraft.world.level.block.state.properties.WoodType.OAK,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacyFenceGateBlock(
                BlockBehaviour.Properties props,
                net.minecraft.world.level.block.state.properties.WoodType type
        ) {
            this(type, props);
        }

        public LegacyFenceGateBlock(
                BlockBehaviour.Properties props,
                SoundEvent openSound,
                SoundEvent closeSound
        ) {
            this(net.minecraft.world.level.block.state.properties.WoodType.OAK, props);
        }
    }

    public static net.minecraft.world.level.block.FenceGateBlock createFenceGateBlock(
            BlockBehaviour.Properties props,
            net.minecraft.world.level.block.state.properties.WoodType type
    ) {
        return new LegacyFenceGateBlock(type, props);
    }

    /** Superclass & constructor adapter for {@code TrapDoorBlock(Properties, BlockSetType)}. */
    public static class LegacyTrapDoorBlock extends net.minecraft.world.level.block.TrapDoorBlock {
        public LegacyTrapDoorBlock(
                net.minecraft.world.level.block.state.properties.BlockSetType type,
                BlockBehaviour.Properties props
        ) {
            super(
                    type != null ? type : net.minecraft.world.level.block.state.properties.BlockSetType.OAK,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacyTrapDoorBlock(
                BlockBehaviour.Properties props,
                net.minecraft.world.level.block.state.properties.BlockSetType type
        ) {
            this(type, props);
        }
    }

    public static net.minecraft.world.level.block.TrapDoorBlock createTrapDoorBlock(
            BlockBehaviour.Properties props,
            net.minecraft.world.level.block.state.properties.BlockSetType type
    ) {
        return new LegacyTrapDoorBlock(type, props);
    }

    /** Superclass & constructor adapter for {@code DoorBlock(Properties, BlockSetType)}. */
    public static class LegacyDoorBlock extends net.minecraft.world.level.block.DoorBlock {
        public LegacyDoorBlock(
                net.minecraft.world.level.block.state.properties.BlockSetType type,
                BlockBehaviour.Properties props
        ) {
            super(
                    type != null ? type : net.minecraft.world.level.block.state.properties.BlockSetType.OAK,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacyDoorBlock(
                BlockBehaviour.Properties props,
                net.minecraft.world.level.block.state.properties.BlockSetType type
        ) {
            this(type, props);
        }
    }

    public static net.minecraft.world.level.block.DoorBlock createDoorBlock(
            BlockBehaviour.Properties props,
            net.minecraft.world.level.block.state.properties.BlockSetType type
    ) {
        return new LegacyDoorBlock(type, props);
    }

    /** Superclass & constructor adapter for {@code PressurePlateBlock(Sensitivity, Properties, BlockSetType)}. */
    public static class LegacyPressurePlateBlock extends net.minecraft.world.level.block.PressurePlateBlock {
        public LegacyPressurePlateBlock(
                net.minecraft.world.level.block.state.properties.BlockSetType type,
                BlockBehaviour.Properties props
        ) {
            super(
                    type != null ? type : net.minecraft.world.level.block.state.properties.BlockSetType.OAK,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacyPressurePlateBlock(
                PressurePlateSensitivity sensitivity,
                BlockBehaviour.Properties props,
                net.minecraft.world.level.block.state.properties.BlockSetType type
        ) {
            this(type, props);
        }
    }

    public static net.minecraft.world.level.block.PressurePlateBlock createPressurePlateBlock(
            PressurePlateSensitivity sensitivity,
            BlockBehaviour.Properties props,
            net.minecraft.world.level.block.state.properties.BlockSetType type
    ) {
        return new LegacyPressurePlateBlock(type, props);
    }

    /** Duplicate-safe {@code StateDefinition.Builder.add(Property...)} wrapper (e.g., 1.20 {@code MultifaceBlock} subclasses). */
    public static <O, S extends net.minecraft.world.level.block.state.StateHolder<O, S>>
    net.minecraft.world.level.block.state.StateDefinition.Builder<O, S> safeStateDefAdd(
            net.minecraft.world.level.block.state.StateDefinition.Builder<O, S> builder,
            net.minecraft.world.level.block.state.properties.Property<?>... properties
    ) {
        if (builder == null || properties == null) {
            return builder;
        }
        for (net.minecraft.world.level.block.state.properties.Property<?> prop : properties) {
            if (prop == null) {
                continue;
            }
            try {
                builder.add(prop);
            } catch (IllegalArgumentException dup) {
                String msg = dup.getMessage();
                if (msg == null || !msg.contains("duplicate property")) {
                    throw dup;
                }
            }
        }
        return builder;
    }

    /** Superclass & constructor adapter for {@code FlowerBlock(Supplier, int, Properties)} and overloads. */
    public static class LegacyFlowerBlock extends net.minecraft.world.level.block.FlowerBlock {
        private static Holder<MobEffect> coerceEffect(Object effectOrSupplier) {
            Object raw = effectOrSupplier;
            if (raw instanceof Supplier<?> sup) {
                try {
                    raw = sup.get();
                } catch (Throwable ignored) {
                    raw = null;
                }
            }
            if (raw instanceof Holder<?> h) {
                @SuppressWarnings("unchecked")
                Holder<MobEffect> casted = (Holder<MobEffect>) h;
                return casted;
            }
            if (raw instanceof MobEffect me) {
                try {
                    return net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.wrapAsHolder(me);
                } catch (Throwable ignored) {
                }
            }
            return net.minecraft.world.effect.MobEffects.NIGHT_VISION;
        }

        public LegacyFlowerBlock(Holder<MobEffect> effect, float durationSeconds, BlockBehaviour.Properties props) {
            super(
                    effect != null ? effect : net.minecraft.world.effect.MobEffects.NIGHT_VISION,
                    durationSeconds,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacyFlowerBlock(
                net.minecraft.world.item.component.SuspiciousStewEffects effects,
                BlockBehaviour.Properties props
        ) {
            super(effects, LegacyToolAndArmorItems.applyPendingBlockId(props));
        }

        public LegacyFlowerBlock(Supplier<?> effectSupplier, int durationSeconds, BlockBehaviour.Properties props) {
            super(coerceEffect(effectSupplier), (float) durationSeconds, LegacyToolAndArmorItems.applyPendingBlockId(props));
        }

        public LegacyFlowerBlock(MobEffect effect, int durationSeconds, BlockBehaviour.Properties props) {
            super(coerceEffect(effect), (float) durationSeconds, LegacyToolAndArmorItems.applyPendingBlockId(props));
        }

        public LegacyFlowerBlock(Holder<MobEffect> effect, int durationSeconds, BlockBehaviour.Properties props) {
            super(
                    effect != null ? effect : net.minecraft.world.effect.MobEffects.NIGHT_VISION,
                    (float) durationSeconds,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }
    }

    public static net.minecraft.world.level.block.FlowerBlock createFlowerBlock(
            Supplier<?> effectSupplier,
            int durationSeconds,
            BlockBehaviour.Properties props
    ) {
        return new LegacyFlowerBlock(effectSupplier, durationSeconds, props);
    }

    public static net.minecraft.world.level.block.FlowerBlock createFlowerBlock(
            MobEffect effect,
            int durationSeconds,
            BlockBehaviour.Properties props
    ) {
        return new LegacyFlowerBlock(effect, durationSeconds, props);
    }

    public static net.minecraft.world.level.block.FlowerBlock createFlowerBlock(
            Holder<MobEffect> effect,
            int durationSeconds,
            BlockBehaviour.Properties props
    ) {
        return new LegacyFlowerBlock(effect, durationSeconds, props);
    }

    /** Superclass & factory adapters for 1.20.x swapped {@code *SignBlock(Properties, WoodType)} ctors. */
    public static class LegacyStandingSignBlock extends net.minecraft.world.level.block.StandingSignBlock {
        public LegacyStandingSignBlock(
                net.minecraft.world.level.block.state.properties.WoodType type,
                BlockBehaviour.Properties props
        ) {
            super(
                    type != null ? type : net.minecraft.world.level.block.state.properties.WoodType.OAK,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacyStandingSignBlock(
                BlockBehaviour.Properties props,
                net.minecraft.world.level.block.state.properties.WoodType type
        ) {
            this(type, props);
        }
    }

    public static net.minecraft.world.level.block.StandingSignBlock createStandingSignBlock(
            BlockBehaviour.Properties props,
            net.minecraft.world.level.block.state.properties.WoodType type
    ) {
        return new LegacyStandingSignBlock(type, props);
    }

    public static class LegacyWallSignBlock extends net.minecraft.world.level.block.WallSignBlock {
        public LegacyWallSignBlock(
                net.minecraft.world.level.block.state.properties.WoodType type,
                BlockBehaviour.Properties props
        ) {
            super(
                    type != null ? type : net.minecraft.world.level.block.state.properties.WoodType.OAK,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacyWallSignBlock(
                BlockBehaviour.Properties props,
                net.minecraft.world.level.block.state.properties.WoodType type
        ) {
            this(type, props);
        }
    }

    public static net.minecraft.world.level.block.WallSignBlock createWallSignBlock(
            BlockBehaviour.Properties props,
            net.minecraft.world.level.block.state.properties.WoodType type
    ) {
        return new LegacyWallSignBlock(type, props);
    }

    public static class LegacyCeilingHangingSignBlock extends net.minecraft.world.level.block.CeilingHangingSignBlock {
        public LegacyCeilingHangingSignBlock(
                net.minecraft.world.level.block.state.properties.WoodType type,
                BlockBehaviour.Properties props
        ) {
            super(
                    type != null ? type : net.minecraft.world.level.block.state.properties.WoodType.OAK,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacyCeilingHangingSignBlock(
                BlockBehaviour.Properties props,
                net.minecraft.world.level.block.state.properties.WoodType type
        ) {
            this(type, props);
        }
    }

    public static net.minecraft.world.level.block.CeilingHangingSignBlock createCeilingHangingSignBlock(
            BlockBehaviour.Properties props,
            net.minecraft.world.level.block.state.properties.WoodType type
    ) {
        return new LegacyCeilingHangingSignBlock(type, props);
    }

    public static class LegacyWallHangingSignBlock extends net.minecraft.world.level.block.WallHangingSignBlock {
        public LegacyWallHangingSignBlock(
                net.minecraft.world.level.block.state.properties.WoodType type,
                BlockBehaviour.Properties props
        ) {
            super(
                    type != null ? type : net.minecraft.world.level.block.state.properties.WoodType.OAK,
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacyWallHangingSignBlock(
                BlockBehaviour.Properties props,
                net.minecraft.world.level.block.state.properties.WoodType type
        ) {
            this(type, props);
        }
    }

    public static net.minecraft.world.level.block.WallHangingSignBlock createWallHangingSignBlock(
            BlockBehaviour.Properties props,
            net.minecraft.world.level.block.state.properties.WoodType type
    ) {
        return new LegacyWallHangingSignBlock(type, props);
    }

    public static net.minecraft.world.level.block.state.BlockState resolveStairState(
            java.util.function.Supplier<net.minecraft.world.level.block.state.BlockState> stateSupplier
    ) {
        if (stateSupplier != null) {
            try {
                net.minecraft.world.level.block.state.BlockState state = stateSupplier.get();
                if (state != null) {
                    return state;
                }
            } catch (Throwable ignored) {
            }
        }
        return Blocks.OAK_PLANKS.defaultBlockState();
    }

    public static class LegacyStairBlock extends net.minecraft.world.level.block.StairBlock {
        public LegacyStairBlock(
                net.minecraft.world.level.block.state.BlockState baseState,
                BlockBehaviour.Properties props
        ) {
            super(
                    baseState != null ? baseState : Blocks.OAK_PLANKS.defaultBlockState(),
                    LegacyToolAndArmorItems.applyPendingBlockId(props)
            );
        }

        public LegacyStairBlock(
                java.util.function.Supplier<net.minecraft.world.level.block.state.BlockState> stateSupplier,
                BlockBehaviour.Properties props
        ) {
            this(resolveStairState(stateSupplier), props);
        }
    }

    public static net.minecraft.world.level.block.StairBlock createStairBlock(
            java.util.function.Supplier<net.minecraft.world.level.block.state.BlockState> stateSupplier,
            BlockBehaviour.Properties props
    ) {
        return new LegacyStairBlock(stateSupplier, props);
    }

    @SuppressWarnings("unchecked")
    public static EntityType<? extends Mob> resolveMobEntityType(java.util.function.Supplier<? extends EntityType<?>> sup) {
        if (sup != null) {
            try {
                EntityType<?> et = sup.get();
                if (et != null) {
                    return (EntityType<? extends Mob>) et;
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            EntityType<?> fallback = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(
                    Identifier.withDefaultNamespace("cod")
            );
            return (EntityType<? extends Mob>) fallback;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static net.minecraft.world.level.material.Fluid resolveFluid(java.util.function.Supplier<? extends net.minecraft.world.level.material.Fluid> sup) {
        if (sup != null) {
            try {
                net.minecraft.world.level.material.Fluid f = sup.get();
                if (f != null) {
                    return f;
                }
            } catch (Throwable ignored) {
            }
        }
        return net.minecraft.world.level.material.Fluids.WATER;
    }

    public static SoundEvent resolveBucketSound(java.util.function.Supplier<? extends SoundEvent> sup) {
        if (sup != null) {
            try {
                SoundEvent se = sup.get();
                if (se != null) {
                    return se;
                }
            } catch (Throwable ignored) {
            }
        }
        return SoundEvents.BUCKET_EMPTY_FISH;
    }

    public static class LegacyMobBucketItem extends net.minecraft.world.item.MobBucketItem {
        private final java.util.function.Supplier<? extends EntityType<?>> entityTypeSup;
        private final java.util.function.Supplier<? extends SoundEvent> emptySoundSup;

        @SuppressWarnings("unchecked")
        public LegacyMobBucketItem(
                EntityType<? extends Mob> type,
                net.minecraft.world.level.material.Fluid content,
                SoundEvent emptySound,
                Item.Properties props
        ) {
            super(
                    type != null ? type : resolveMobEntityType(null),
                    content != null ? content : net.minecraft.world.level.material.Fluids.WATER,
                    emptySound != null ? emptySound : SoundEvents.BUCKET_EMPTY_FISH,
                    LegacyToolAndArmorItems.applyPendingItemId(props)
            );
            this.entityTypeSup = () -> type;
            this.emptySoundSup = () -> emptySound;
        }

        public LegacyMobBucketItem(
                java.util.function.Supplier<? extends EntityType<?>> entitySup,
                java.util.function.Supplier<? extends net.minecraft.world.level.material.Fluid> fluidSup,
                java.util.function.Supplier<? extends SoundEvent> soundSup,
                Item.Properties props
        ) {
            super(
                    resolveMobEntityType(entitySup),
                    resolveFluid(fluidSup),
                    resolveBucketSound(soundSup),
                    LegacyToolAndArmorItems.applyPendingItemId(props)
            );
            this.entityTypeSup = entitySup;
            this.emptySoundSup = soundSup;
        }

        public EntityType<?> getFishType() {
            return resolveMobEntityType(entityTypeSup);
        }

        public SoundEvent getEmptySound() {
            return resolveBucketSound(emptySoundSup);
        }
    }

    public static net.minecraft.world.item.MobBucketItem createMobBucketItem(
            java.util.function.Supplier<? extends EntityType<?>> entitySup,
            java.util.function.Supplier<? extends net.minecraft.world.level.material.Fluid> fluidSup,
            java.util.function.Supplier<? extends SoundEvent> soundSup,
            Item.Properties props
    ) {
        return new LegacyMobBucketItem(entitySup, fluidSup, soundSup, props);
    }

    private static final java.util.Map<String, String> LEGACY_MOB_EFFECT_ALIASES = java.util.Map.of(
            "MOVEMENT_SPEED", "SPEED",
            "MOVEMENT_SLOWDOWN", "SLOWNESS",
            "DIG_SPEED", "HASTE",
            "DIG_SLOWDOWN", "MINING_FATIGUE",
            "DAMAGE_BOOST", "STRENGTH",
            "HEAL", "INSTANT_HEALTH",
            "HARM", "INSTANT_DAMAGE",
            "JUMP", "JUMP_BOOST",
            "CONFUSION", "NAUSEA",
            "DAMAGE_RESISTANCE", "RESISTANCE"
    );

    public static <T> T resolveHolderField(Class<?> containerClass, String fieldName, Class<T> valueClass, T fallback) {
        if (fieldName != null) {
            try {
                java.lang.reflect.Field f = containerClass.getField(fieldName);
                Object val = f.get(null);
                if (valueClass.isInstance(val)) {
                    return valueClass.cast(val);
                }
                if (val instanceof Holder<?> h && h.isBound() && valueClass.isInstance(h.value())) {
                    return valueClass.cast(h.value());
                }
            } catch (Throwable ignored) {
            }
        }
        return fallback;
    }

    public static MobEffect resolveMobEffectField(String fieldName) {
        String mapped = fieldName != null ? LEGACY_MOB_EFFECT_ALIASES.getOrDefault(fieldName, fieldName) : null;
        return resolveHolderField(
                net.minecraft.world.effect.MobEffects.class,
                mapped,
                MobEffect.class,
                net.minecraft.world.effect.MobEffects.NIGHT_VISION.value()
        );
    }

    @SuppressWarnings("unchecked")
    public static Holder<MobEffect> resolveMobEffectHolder(String fieldName) {
        if (fieldName != null) {
            String mapped = LEGACY_MOB_EFFECT_ALIASES.getOrDefault(fieldName, fieldName);
            try {
                Object val = net.minecraft.world.effect.MobEffects.class.getField(mapped).get(null);
                if (val instanceof Holder<?> h) {
                    return (Holder<MobEffect>) h;
                }
            } catch (Throwable ignored) {
            }
        }
        return net.minecraft.world.effect.MobEffects.NIGHT_VISION;
    }

    public static net.minecraft.world.item.alchemy.Potion resolvePotionField(String fieldName) {
        return resolveHolderField(
                net.minecraft.world.item.alchemy.Potions.class,
                fieldName,
                net.minecraft.world.item.alchemy.Potion.class,
                net.minecraft.world.item.alchemy.Potions.WATER.value()
        );
    }

    @SuppressWarnings("unchecked")
    public static Holder.Reference<net.minecraft.world.item.alchemy.Potion> resolvePotionHolderReference(String fieldName) {
        if (fieldName != null) {
            try {
                Object val = net.minecraft.world.item.alchemy.Potions.class.getField(fieldName).get(null);
                if (val instanceof Holder.Reference<?> ref) {
                    return (Holder.Reference<net.minecraft.world.item.alchemy.Potion>) ref;
                }
            } catch (Throwable ignored) {
            }
        }
        return (Holder.Reference<net.minecraft.world.item.alchemy.Potion>) net.minecraft.world.item.alchemy.Potions.WATER;
    }

    public static net.minecraft.core.particles.ItemParticleOption createItemParticleOption(
            net.minecraft.core.particles.ParticleType<net.minecraft.core.particles.ItemParticleOption> type,
            ItemStack stack
    ) {
        Item item = stack != null ? stack.getItem() : net.minecraft.world.item.Items.AIR;
        return new net.minecraft.core.particles.ItemParticleOption(type, item);
    }

    public static void bindUnboundMappedRegistryValues(Registry<?> reg) {
        if (!(reg instanceof net.minecraft.core.MappedRegistry<?> mr)) {
            return;
        }
        try {
            java.lang.reflect.Field byValueField = net.minecraft.core.MappedRegistry.class.getDeclaredField("byValue");
            byValueField.setAccessible(true);
            java.lang.reflect.Method bindValueMethod = net.minecraft.core.Holder.Reference.class.getDeclaredMethod("bindValue", Object.class);
            bindValueMethod.setAccessible(true);
            java.util.Map<?, ?> byValue = (java.util.Map<?, ?>) byValueField.get(mr);
            if (byValue != null) {
                for (java.util.Map.Entry<?, ?> entry : byValue.entrySet()) {
                    if (entry.getValue() instanceof net.minecraft.core.Holder.Reference<?> ref && !ref.isBound()) {
                        bindValueMethod.invoke(ref, entry.getKey());
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static <T> T safeRegistryGet(Registry<T> reg, Identifier id) {
        return getOrBindRegistryValue(reg, () -> reg.getValue(id));
    }

    public static <T> T safeRegistryGet(Registry<T> reg, ResourceKey<T> key) {
        return getOrBindRegistryValue(reg, () -> reg.getValue(key));
    }

    private static <T> T getOrBindRegistryValue(Registry<T> reg, java.util.function.Supplier<T> lookup) {
        if (reg == null) {
            return null;
        }
        try {
            return lookup.get();
        } catch (IllegalStateException unbound) {
            bindUnboundMappedRegistryValues(reg);
            return lookup.get();
        }
    }

    @SuppressWarnings("unchecked")
    public static Holder<MobEffect> coerceMobEffectHolder(Object effect) {
        if (effect instanceof Holder<?> h) {
            return (Holder<MobEffect>) h;
        }
        if (effect instanceof MobEffect me) {
            try {
                return net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.wrapAsHolder(me);
            } catch (Throwable ignored) {
                return Holder.direct(me);
            }
        }
        return net.minecraft.world.effect.MobEffects.NIGHT_VISION;
    }

    public static MobEffectInstance createMobEffectInstance(MobEffect effect) {
        return new MobEffectInstance(coerceMobEffectHolder(effect));
    }

    public static MobEffectInstance createMobEffectInstance(MobEffect effect, int duration) {
        return new MobEffectInstance(coerceMobEffectHolder(effect), duration);
    }

    public static MobEffectInstance createMobEffectInstance(MobEffect effect, int duration, int amplifier) {
        return new MobEffectInstance(coerceMobEffectHolder(effect), duration, amplifier);
    }

    public static MobEffectInstance createMobEffectInstance(
            MobEffect effect, int duration, int amplifier, boolean ambient, boolean visible
    ) {
        return new MobEffectInstance(coerceMobEffectHolder(effect), duration, amplifier, ambient, visible);
    }

    public static MobEffectInstance createMobEffectInstance(
            MobEffect effect, int duration, int amplifier, boolean ambient, boolean visible, boolean showIcon
    ) {
        return new MobEffectInstance(coerceMobEffectHolder(effect), duration, amplifier, ambient, visible, showIcon);
    }

    public static class LegacyParticleType extends net.minecraft.core.particles.ParticleType<ParticleOptions> {
        public LegacyParticleType(boolean overrideLimiter) {
            super(overrideLimiter);
        }

        public LegacyParticleType(boolean overrideLimiter, ParticleDeserializer<?> deserializer) {
            super(overrideLimiter);
        }

        @Override
        public MapCodec<ParticleOptions> codec() {
            return MapCodec.unit(null);
        }

        @Override
        public net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.RegistryFriendlyByteBuf, ParticleOptions> streamCodec() {
            return null;
        }
    }

    public static net.minecraft.world.entity.ai.attributes.Attribute resolveAttributeField(String fieldName) {
        if (fieldName != null) {
            String normalized = fieldName.startsWith("GENERIC_")
                    ? fieldName.substring("GENERIC_".length())
                    : (fieldName.startsWith("PLAYER_")
                    ? fieldName.substring("PLAYER_".length())
                    : (fieldName.startsWith("ZOMBIE_")
                    ? fieldName.substring("ZOMBIE_".length())
                    : fieldName));
            if ("MAX_JUMP_STRENGTH".equals(normalized) || "HORSE_JUMP_STRENGTH".equals(normalized)) {
                normalized = "JUMP_STRENGTH";
            }
            for (String candidate : new String[]{fieldName, normalized}) {
                try {
                    java.lang.reflect.Field f = net.minecraft.world.entity.ai.attributes.Attributes.class.getField(candidate);
                    Object val = f.get(null);
                    if (val instanceof net.minecraft.world.entity.ai.attributes.Attribute attr) {
                        return attr;
                    }
                    if (val instanceof Holder<?> h
                            && h.isBound()
                            && h.value() instanceof net.minecraft.world.entity.ai.attributes.Attribute attr) {
                        return attr;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH.value();
    }

    /** Backport superclass adapter for pre-26.3 {@code StandingAndWallBlockItem(Block, Block, Item.Properties, Direction)}. */
    public static class LegacyStandingAndWallBlockItem extends net.minecraft.world.item.StandingAndWallBlockItem {
        public LegacyStandingAndWallBlockItem(
                Block standingBlock,
                Block wallBlock,
                net.minecraft.world.item.Item.Properties properties,
                net.minecraft.core.Direction attachmentDirection
        ) {
            super(standingBlock, wallBlock, attachmentDirection, properties);
        }

        public LegacyStandingAndWallBlockItem(
                Block standingBlock,
                Block wallBlock,
                net.minecraft.core.Direction attachmentDirection,
                net.minecraft.world.item.Item.Properties properties
        ) {
            super(standingBlock, wallBlock, attachmentDirection, properties);
        }
    }

    public static net.minecraft.world.item.StandingAndWallBlockItem createStandingAndWallBlockItem(
            Block standingBlock,
            Block wallBlock,
            net.minecraft.world.item.Item.Properties properties,
            net.minecraft.core.Direction attachmentDirection
    ) {
        return new net.minecraft.world.item.StandingAndWallBlockItem(standingBlock, wallBlock, attachmentDirection, properties);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <A> MapCodec<A> toMapCodec(Codec<A> codec) {
        if (codec == null) {
            return (MapCodec) MapCodec.unit(null);
        }
        return MapCodec.assumeMapUnsafe(codec);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <P extends TrunkPlacer> TrunkPlacerType<P> createTrunkPlacerType(Codec<P> codec) {
        return new TrunkPlacerType<>((MapCodec) toMapCodec(codec));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <P extends FoliagePlacer> FoliagePlacerType<P> createFoliagePlacerType(Codec<P> codec) {
        return new FoliagePlacerType<>((MapCodec) toMapCodec(codec));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <P extends TreeDecorator> TreeDecoratorType<P> createTreeDecoratorType(Codec<P> codec) {
        return new TreeDecoratorType<>((MapCodec) toMapCodec(codec));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <P extends RootPlacer> RootPlacerType<P> createRootPlacerType(Codec<P> codec) {
        return new RootPlacerType<>((MapCodec) toMapCodec(codec));
    }

    @FunctionalInterface
    public interface StructureProcessorType<P extends StructureProcessor> {
        MapCodec<P> codec();

        static <P extends StructureProcessor> StructureProcessorType<P> empty() {
            return () -> MapCodec.<P>unit(null);
        }

        StructureProcessorType<?> BLOCK_IGNORE = empty();
        StructureProcessorType<?> BLOCK_ROT = empty();
        StructureProcessorType<?> GRAVITY = empty();
        StructureProcessorType<?> JIGSAW_REPLACEMENT = empty();
        StructureProcessorType<?> RULE = empty();
        StructureProcessorType<?> NOP = empty();
        StructureProcessorType<?> BLOCK_AGE = empty();
        StructureProcessorType<?> BLACKSTONE_REPLACE = empty();
        StructureProcessorType<?> LAVA_SUBMERGED_BLOCK = empty();
        StructureProcessorType<?> PROTECTED_BLOCKS = empty();
        StructureProcessorType<?> CAPPED = empty();

        @SuppressWarnings("rawtypes")
        Codec SINGLE_CODEC = net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType.SINGLE_CODEC;
        @SuppressWarnings("rawtypes")
        Codec LIST_OBJECT_CODEC = net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType.LIST_OBJECT_CODEC;
        @SuppressWarnings("rawtypes")
        Codec DIRECT_CODEC = net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType.DIRECT_CODEC;
        @SuppressWarnings("rawtypes")
        Codec LIST_CODEC = net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType.LIST_CODEC;
    }

    @FunctionalInterface
    public interface LegacyCodecStructureProcessorType<P extends StructureProcessor> extends StructureProcessorType<P> {
        Codec<P> legacyCodec();

        @Override
        default MapCodec<P> codec() {
            return toMapCodec(legacyCodec());
        }
    }

    /** Superclass adapter for pre-26.3 {@code StructureProcessor} (now an interface). */
    public abstract static class LegacyAbstractStructureProcessor implements StructureProcessor {
        private final MapCodec<LegacyAbstractStructureProcessor> mapCodec = MapCodec.unit(this);

        protected LegacyAbstractStructureProcessor() {}

        protected StructureProcessorType<?> getType() {
            return null;
        }

        @Override
        public MapCodec<? extends StructureProcessor> codec() {
            return mapCodec;
        }
    }

    private static final java.util.concurrent.atomic.AtomicInteger CRITERION_SEQ =
            new java.util.concurrent.atomic.AtomicInteger(1);

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T extends net.minecraft.advancements.triggers.CriterionTrigger<?>> T registerCriterionTrigger(T trigger) {
        if (trigger == null) {
            return null;
        }
        try {
            net.minecraft.core.Registry.register(
                    (net.minecraft.core.Registry) net.minecraft.core.registries.BuiltInRegistries.TRIGGER_TYPES,
                    Identifier.fromNamespaceAndPath("mc_bridge", "legacy_trigger_" + CRITERION_SEQ.getAndIncrement()),
                    trigger
            );
        } catch (Throwable ignored) {
        }
        return trigger;
    }

    public static final it.unimi.dsi.fastutil.objects.Object2FloatMap<net.minecraft.world.level.ItemLike> COMPOSTABLES =
            new it.unimi.dsi.fastutil.objects.Object2FloatOpenHashMap<>();

    public static void addCompostable(float chance, net.minecraft.world.level.ItemLike item) {
        if (item != null) {
            COMPOSTABLES.put(item, chance);
            try {
                net.minecraft.world.item.Item asItem = item.asItem();
                if (asItem != null) {
                    COMPOSTABLES.put(asItem, chance);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public interface LegacyMetadataSectionSerializer<T> {
        default String getMetadataSectionName() {
            return "bridged";
        }

        default T fromJson(com.google.gson.JsonObject json) {
            return null;
        }
    }

    public static <T> java.util.Optional<T> safeGetMetadataSection(
            net.minecraft.server.packs.resources.ResourceMetadata meta,
            Object serializer) {
        return java.util.Optional.empty();
    }

    public interface LegacyStructurePlacementType<P extends net.minecraft.world.level.levelgen.structure.placement.StructurePlacement> {
        MapCodec<P> codec();
    }

    public static abstract class LegacyAbstractStructurePlacement
            extends net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement {
        protected LegacyAbstractStructurePlacement(
                net.minecraft.core.Vec3i locateOffset,
                FrequencyReductionMethod frequencyReductionMethod,
                float frequency,
                int salt,
                java.util.Optional<ExclusionZone> exclusionZone) {
            super(locateOffset, frequencyReductionMethod, frequency, salt, exclusionZone);
        }

        protected LegacyAbstractStructurePlacement() {
            super(net.minecraft.core.Vec3i.ZERO, FrequencyReductionMethod.DEFAULT, 1.0F, 0, java.util.Optional.empty());
        }

        @Override
        protected boolean isPlacementChunk(net.minecraft.world.level.chunk.ChunkGeneratorStructureState state, int x, int z) {
            return false;
        }

        public LegacyStructurePlacementType<?> type() {
            return () -> null;
        }

        @Override
        public MapCodec<? extends net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement> codec() {
            return null;
        }

        @Override
        public FrequencyReductionMethod frequencyReductionMethod() {
            return super.frequencyReductionMethod();
        }

        @Override
        public float frequency() {
            return super.frequency();
        }

        @Override
        public int salt() {
            return super.salt();
        }

        @Override
        public java.util.Optional<ExclusionZone> exclusionZone() {
            return super.exclusionZone();
        }

        public static <S extends net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement>
        com.mojang.datafixers.Products.P5<
                RecordCodecBuilder.Mu<S>,
                net.minecraft.core.Vec3i,
                FrequencyReductionMethod,
                Float,
                Integer,
                java.util.Optional<ExclusionZone>> placementCodec(RecordCodecBuilder.Instance<S> instance) {
            return net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement.placementCodec(instance);
        }
    }

    public static abstract class LegacyAbstractIntProvider implements net.minecraft.util.valueproviders.IntProvider {
        public LegacyAbstractIntProvider() {}

        @Override
        public int sample(RandomSource random) {
            return 0;
        }

        @Override
        public int minInclusive() {
            return 0;
        }

        @Override
        public int maxInclusive() {
            return 0;
        }

        public int getMinValue() {
            return minInclusive();
        }

        public int getMaxValue() {
            return maxInclusive();
        }

        @Override
        public MapCodec<? extends net.minecraft.util.valueproviders.IntProvider> codec() {
            return null;
        }
    }

    public static class LegacyAbstractMapDecoration {
        public LegacyAbstractMapDecoration(Object type, byte x, byte y, byte rot, Component name) {}
        public LegacyAbstractMapDecoration(Object type, byte x, byte y, byte rot, java.util.Optional<Component> name) {}
        public byte getX() { return 0; }
        public byte getY() { return 0; }
        public byte getRot() { return 0; }
        public Component getName() { return null; }
        public boolean render(int idx) { return false; }
    }

    public static net.minecraft.world.phys.Vec3 getBlockStateOffset(
            net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase state,
            net.minecraft.world.level.BlockGetter level,
            BlockPos pos
    ) {
        return state != null && pos != null ? state.getOffset(pos) : net.minecraft.world.phys.Vec3.ZERO;
    }

    public static net.minecraft.world.phys.shapes.VoxelShape getBlockStateOcclusionShape(
            net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase state,
            net.minecraft.world.level.BlockGetter level,
            BlockPos pos
    ) {
        return state != null ? state.getOcclusionShape() : net.minecraft.world.phys.shapes.Shapes.empty();
    }

    public static boolean isBlockStateSolidRender(
            net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase state,
            net.minecraft.world.level.BlockGetter level,
            BlockPos pos
    ) {
        return state != null && state.isSolidRender();
    }

    public static boolean isBlockStatePathfindable(
            net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase state,
            net.minecraft.world.level.BlockGetter level,
            BlockPos pos,
            net.minecraft.world.level.pathfinder.PathComputationType type
    ) {
        return state != null && state.isPathfindable(type);
    }

    public static net.minecraft.world.level.block.SoundType getBlockStateSoundType(
            net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase state,
            net.minecraft.world.level.LevelReader level,
            BlockPos pos,
            net.minecraft.world.entity.Entity entity
    ) {
        return state != null ? state.getSoundType() : net.minecraft.world.level.block.SoundType.STONE;
    }

    public static boolean blocksMotion(
            net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase state
    ) {
        return state != null && state.isSolid();
    }

    public static net.minecraft.world.level.block.state.BlockState rotateBlockState(
            net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase state,
            net.minecraft.world.level.LevelAccessor level,
            BlockPos pos,
            net.minecraft.world.level.block.Rotation rotation
    ) {
        if (state == null) {
            return null;
        }
        return rotation != null ? state.rotate(rotation) : state.rotate(net.minecraft.world.level.block.Rotation.NONE);
    }

    // ===================== v19 DATACOMPONENT SUPPLIER & MAPCODEC SHIMS =====================

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static net.minecraft.core.component.DataComponentType resolveComponentType(java.util.function.Supplier<?> supplier) {
        if (supplier == null) {
            return null;
        }
        Object raw = supplier.get();
        return raw instanceof net.minecraft.core.component.DataComponentType<?> type ? type : null;
    }

    public static boolean itemStackHasComponent(
            net.minecraft.world.item.ItemStack stack,
            java.util.function.Supplier<?> componentSupplier
    ) {
        if (stack == null) {
            return false;
        }
        net.minecraft.core.component.DataComponentType<?> type = resolveComponentType(componentSupplier);
        return type != null && stack.has(type);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> T itemStackGetComponent(
            net.minecraft.world.item.ItemStack stack,
            java.util.function.Supplier<?> componentSupplier
    ) {
        if (stack == null) {
            return null;
        }
        net.minecraft.core.component.DataComponentType type = resolveComponentType(componentSupplier);
        return type != null ? (T) stack.get(type) : null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> T itemStackSetComponent(
            net.minecraft.world.item.ItemStack stack,
            java.util.function.Supplier<?> componentSupplier,
            T value
    ) {
        if (stack == null) {
            return null;
        }
        net.minecraft.core.component.DataComponentType type = resolveComponentType(componentSupplier);
        return type != null ? (T) stack.set(type, value) : null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> T itemStackRemoveComponent(
            net.minecraft.world.item.ItemStack stack,
            java.util.function.Supplier<?> componentSupplier
    ) {
        if (stack == null) {
            return null;
        }
        net.minecraft.core.component.DataComponentType type = resolveComponentType(componentSupplier);
        return type != null ? (T) stack.remove(type) : null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> T dataComponentGetOrDefault(
            net.minecraft.core.component.DataComponentGetter holder,
            java.util.function.Supplier<?> componentSupplier,
            T fallback
    ) {
        if (holder == null) {
            return fallback;
        }
        net.minecraft.core.component.DataComponentType type = resolveComponentType(componentSupplier);
        return type != null ? (T) holder.getOrDefault(type, fallback) : fallback;
    }

    /**
     * Unwraps legacy codec-provider objects ({@link PlacementModifierType}, {@link StructureProcessorType},
     * {@link LegacyStructurePlacementType}, {@link IntProviderType}, {@link FloatProviderType},
     * {@link Feature}, or reflective {@code codec()} providers) into a DFU {@link MapCodec} for MC 26.3
     * {@code BuiltInRegistries} entries typed as {@code Registry<MapCodec<?>>}.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static MapCodec<?> unwrapMapCodec(Object candidate) {
        if (candidate == null) {
            return null;
        }
        if (candidate instanceof MapCodec<?> mc) {
            return mc;
        }
        Object rawCodec = null;
        if (candidate instanceof PlacementModifierType<?> pmt) {
            rawCodec = pmt.codec();
        } else if (candidate instanceof StructureProcessorType<?> spt) {
            rawCodec = spt.codec();
        } else if (candidate instanceof LegacyStructurePlacementType<?> lspt) {
            rawCodec = lspt.codec();
        } else if (candidate instanceof IntProviderType<?> ipt) {
            rawCodec = ipt.codec();
        } else if (candidate instanceof FloatProviderType<?> fpt) {
            rawCodec = fpt.codec();
        } else if (candidate instanceof Feature f) {
            rawCodec = f.codec();
        } else {
            try {
                java.lang.reflect.Method m = candidate.getClass().getMethod("codec");
                if (m.getParameterCount() == 0) {
                    m.setAccessible(true);
                    rawCodec = m.invoke(candidate);
                }
            } catch (Throwable ignored) {
            }
        }
        if (rawCodec instanceof MapCodec<?> mc) {
            return mc;
        }
        if (rawCodec instanceof MapCodec.MapCodecCodec<?> mcc) {
            return mcc.codec();
        }
        if (rawCodec instanceof Codec<?> codec) {
            return wrapCodecAsMapCodec((Codec) codec);
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <A> MapCodec<A> wrapCodecAsMapCodec(Codec<A> codec) {
        return new MapCodec<>() {
            @Override
            public <T> java.util.stream.Stream<T> keys(com.mojang.serialization.DynamicOps<T> ops) {
                return codec instanceof com.mojang.serialization.Keyable k ? k.keys(ops) : java.util.stream.Stream.empty();
            }

            @Override
            public <T> com.mojang.serialization.DataResult<A> decode(
                    com.mojang.serialization.DynamicOps<T> ops,
                    com.mojang.serialization.MapLike<T> input
            ) {
                return codec.parse(ops, ops.createMap(input.entries()));
            }

            @Override
            public <T> com.mojang.serialization.RecordBuilder<T> encode(
                    A input,
                    com.mojang.serialization.DynamicOps<T> ops,
                    com.mojang.serialization.RecordBuilder<T> prefix
            ) {
                com.mojang.serialization.DataResult<T> encoded = codec.encodeStart(ops, input);
                if (encoded.result().isPresent()) {
                    T map = encoded.result().get();
                    var mapLike = ops.getMap(map);
                    if (mapLike.result().isPresent()) {
                        mapLike.result().get().entries().forEach(pair -> prefix.add(pair.getFirst(), pair.getSecond()));
                        return prefix;
                    }
                }
                return prefix;
            }
        };
    }

    // ===================== v25: LOOT FUNCTIONS, RECIPES & ENTITY AI SHIMS =====================

    /**
     * Superclass adapter for pre-26.3 {@code LootItemConditionalFunction} subclasses that take
     * {@code List<LootItemCondition>} in {@code super(predicates)} and {@code commonFields(instance)}.
     */
    public static abstract class LegacyLootItemConditionalFunction
            extends net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction {

        protected final List<net.minecraft.world.level.storage.loot.predicates.LootItemCondition> predicates;

        private static final MapCodec<List<net.minecraft.world.level.storage.loot.predicates.LootItemCondition>> LEGACY_CONDITIONS_MAP_CODEC =
                new MapCodec<>() {
                    private final Codec<List<net.minecraft.world.level.storage.loot.predicates.LootItemCondition>> listCodec =
                            net.minecraft.world.level.storage.loot.predicates.LootItemCondition.DIRECT_CODEC.listOf();

                    @Override
                    public <T> Stream<T> keys(com.mojang.serialization.DynamicOps<T> ops) {
                        return Stream.of(ops.createString("conditions"), ops.createString("condition"));
                    }

                    @Override
                    public <T> com.mojang.serialization.DataResult<List<net.minecraft.world.level.storage.loot.predicates.LootItemCondition>> decode(
                            com.mojang.serialization.DynamicOps<T> ops,
                            com.mojang.serialization.MapLike<T> input
                    ) {
                        T conds = input.get("conditions");
                        if (conds != null) {
                            var res = listCodec.parse(ops, conds);
                            if (res.result().isPresent()) {
                                return res;
                            }
                        }
                        T single = input.get("condition");
                        if (single != null) {
                            var res = net.minecraft.world.level.storage.loot.predicates.LootItemCondition.DIRECT_CODEC.parse(ops, single);
                            if (res.result().isPresent()) {
                                return com.mojang.serialization.DataResult.success(List.of(res.result().get()));
                            }
                        }
                        return com.mojang.serialization.DataResult.success(List.of());
                    }

                    @Override
                    public <T> com.mojang.serialization.RecordBuilder<T> encode(
                            List<net.minecraft.world.level.storage.loot.predicates.LootItemCondition> input,
                            com.mojang.serialization.DynamicOps<T> ops,
                            com.mojang.serialization.RecordBuilder<T> prefix
                    ) {
                        if (input != null && !input.isEmpty()) {
                            prefix.add("conditions", listCodec.encodeStart(ops, input));
                        }
                        return prefix;
                    }
                };

        protected LegacyLootItemConditionalFunction(List<net.minecraft.world.level.storage.loot.predicates.LootItemCondition> predicates) {
            super(toConditionHolder(predicates));
            this.predicates = predicates != null ? List.copyOf(predicates) : List.of();
        }

        protected LegacyLootItemConditionalFunction(Optional<Holder<net.minecraft.world.level.storage.loot.predicates.LootItemCondition>> condition) {
            super(condition);
            this.predicates = condition != null && condition.isPresent()
                    ? List.of(condition.get().value())
                    : List.of();
        }

        private static Optional<Holder<net.minecraft.world.level.storage.loot.predicates.LootItemCondition>> toConditionHolder(
                List<net.minecraft.world.level.storage.loot.predicates.LootItemCondition> predicates
        ) {
            if (predicates == null || predicates.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(LegacyVanillaTypesBridge.ContextAwarePredicate.ofList(predicates));
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public static <T extends net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction>
        com.mojang.datafixers.Products.P1<RecordCodecBuilder.Mu<T>, List<net.minecraft.world.level.storage.loot.predicates.LootItemCondition>> legacyCommonFields(
                RecordCodecBuilder.Instance<T> instance
        ) {
            return instance.group(LEGACY_CONDITIONS_MAP_CODEC.forGetter(fn -> {
                if (fn instanceof LegacyLootItemConditionalFunction legacy) {
                    return legacy.predicates;
                }
                return List.of();
            }));
        }

        @Override
        @SuppressWarnings("unchecked")
        public MapCodec<? extends net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction> codec() {
            try {
                java.lang.reflect.Method gt = getClass().getMethod("getType");
                Object typeObj = gt.invoke(this);
                MapCodec<?> unwrapped = unwrapMapCodec(typeObj);
                if (unwrapped != null) {
                    return (MapCodec<? extends net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction>) unwrapped;
                }
            } catch (Throwable ignored) {
            }
            return MapCodec.unit(this);
        }
    }

    public static <T> T getLootContextParam(
            net.minecraft.world.level.storage.loot.LootContext context,
            net.minecraft.util.context.ContextKey<T> key
    ) {
        if (context == null || key == null) {
            return null;
        }
        return context.getOptional(key);
    }

    private static volatile java.lang.reflect.Field fNormalCommonInfo;
    private static volatile java.lang.reflect.Field fNormalBookInfo;
    private static volatile java.lang.reflect.Field fShapedPattern;
    private static volatile java.lang.reflect.Field fShapedResult;
    private static volatile java.lang.reflect.Field fRecipeManagerRecipes;

    private static java.lang.reflect.Field lookupField(Class<?> cls, String name) {
        try {
            java.lang.reflect.Field f = cls.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static net.minecraft.world.item.crafting.Recipe.CommonInfo getShapedRecipeCommonInfo(
            net.minecraft.world.item.crafting.ShapedRecipe recipe
    ) {
        if (recipe == null) {
            return new net.minecraft.world.item.crafting.Recipe.CommonInfo(true);
        }
        try {
            if (fNormalCommonInfo == null) {
                fNormalCommonInfo = lookupField(net.minecraft.world.item.crafting.NormalCraftingRecipe.class, "commonInfo");
            }
            if (fNormalCommonInfo != null) {
                return (net.minecraft.world.item.crafting.Recipe.CommonInfo) fNormalCommonInfo.get(recipe);
            }
        } catch (Throwable ignored) {
        }
        return new net.minecraft.world.item.crafting.Recipe.CommonInfo(recipe.showNotification());
    }

    public static net.minecraft.world.item.crafting.CraftingRecipe.CraftingBookInfo getShapedRecipeBookInfo(
            net.minecraft.world.item.crafting.ShapedRecipe recipe
    ) {
        if (recipe == null) {
            return new net.minecraft.world.item.crafting.CraftingRecipe.CraftingBookInfo(
                    net.minecraft.world.item.crafting.CraftingBookCategory.MISC, "");
        }
        try {
            if (fNormalBookInfo == null) {
                fNormalBookInfo = lookupField(net.minecraft.world.item.crafting.NormalCraftingRecipe.class, "bookInfo");
            }
            if (fNormalBookInfo != null) {
                return (net.minecraft.world.item.crafting.CraftingRecipe.CraftingBookInfo) fNormalBookInfo.get(recipe);
            }
        } catch (Throwable ignored) {
        }
        return new net.minecraft.world.item.crafting.CraftingRecipe.CraftingBookInfo(recipe.category(), recipe.group());
    }

    public static net.minecraft.world.item.crafting.ShapedRecipePattern getShapedRecipePattern(
            net.minecraft.world.item.crafting.ShapedRecipe recipe
    ) {
        if (recipe == null) {
            return null;
        }
        try {
            if (fShapedPattern == null) {
                fShapedPattern = lookupField(net.minecraft.world.item.crafting.ShapedRecipe.class, "pattern");
            }
            if (fShapedPattern != null) {
                return (net.minecraft.world.item.crafting.ShapedRecipePattern) fShapedPattern.get(recipe);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static net.minecraft.world.item.ItemStackTemplate getShapedRecipeResult(
            net.minecraft.world.item.crafting.ShapedRecipe recipe
    ) {
        if (recipe == null) {
            return null;
        }
        try {
            if (fShapedResult == null) {
                fShapedResult = lookupField(net.minecraft.world.item.crafting.ShapedRecipe.class, "result");
            }
            if (fShapedResult != null) {
                return (net.minecraft.world.item.ItemStackTemplate) fShapedResult.get(recipe);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static net.minecraft.world.item.crafting.RecipeMap getRecipeManagerMap(
            net.minecraft.world.item.crafting.RecipeManager manager
    ) {
        if (manager == null) {
            return net.minecraft.world.item.crafting.RecipeMap.EMPTY;
        }
        try {
            if (fRecipeManagerRecipes == null) {
                fRecipeManagerRecipes = lookupField(net.minecraft.world.item.crafting.RecipeManager.class, "recipes");
            }
            if (fRecipeManagerRecipes != null) {
                Object val = fRecipeManagerRecipes.get(manager);
                if (val instanceof net.minecraft.world.item.crafting.RecipeMap map) {
                    return map;
                }
            }
        } catch (Throwable ignored) {
        }
        return net.minecraft.world.item.crafting.RecipeMap.EMPTY;
    }

    public static Identifier getRecipeHolderId(net.minecraft.world.item.crafting.RecipeHolder<?> holder) {
        return holder != null && holder.id() != null ? holder.id().identifier() : Identifier.withDefaultNamespace("empty");
    }

    private static net.minecraft.world.item.crafting.Ingredient createDynamicTagIngredient(TagKey<Item> tag) {
        net.minecraft.core.HolderSet<Item> hs = new net.minecraft.core.HolderSet.ListBacked<>() {
            @Override
            protected List<Holder<Item>> contents() {
                if (tag == null) {
                    return List.of();
                }
                try {
                    return net.minecraft.core.registries.BuiltInRegistries.ITEM.get(tag)
                            .map(named -> named.stream().toList())
                            .orElse(List.of());
                } catch (Throwable ignored) {
                    return List.of();
                }
            }

            @Override
            public com.mojang.datafixers.util.Either<TagKey<Item>, List<Holder<Item>>> unwrap() {
                return com.mojang.datafixers.util.Either.left(
                        tag != null ? tag : TagKey.create(net.minecraft.core.registries.Registries.ITEM,
                                Identifier.fromNamespaceAndPath("mc_bridge", "empty")));
            }

            @Override
            public Optional<TagKey<Item>> unwrapKey() {
                return Optional.ofNullable(tag);
            }

            @Override
            public boolean isBound() {
                return true;
            }

            @Override
            public boolean contains(Holder<Item> holder) {
                return tag != null && holder != null && holder.is(tag);
            }

            @Override
            public boolean canSerializeIn(net.minecraft.core.HolderOwner<Item> owner) {
                return true;
            }
        };
        return net.minecraft.world.item.crafting.Ingredient.of(hs);
    }

    public static final net.minecraft.world.item.crafting.Ingredient EMPTY_INGREDIENT =
            createDynamicTagIngredient(null);

    public static net.minecraft.world.item.crafting.Ingredient ingredientOfTag(TagKey<Item> tag) {
        return createDynamicTagIngredient(tag);
    }

    public static Item shapedRecipeItemFromJson(com.google.gson.JsonObject json) {
        if (json == null) {
            return net.minecraft.world.item.Items.AIR;
        }
        try {
            String raw = null;
            if (json.has("item") && json.get("item").isJsonPrimitive()) {
                raw = json.get("item").getAsString();
            } else if (json.has("id") && json.get("id").isJsonPrimitive()) {
                raw = json.get("id").getAsString();
            }
            if (raw == null || raw.isBlank()) {
                return net.minecraft.world.item.Items.AIR;
            }
            Identifier id = Identifier.tryParse(raw);
            if (id == null) {
                return net.minecraft.world.item.Items.AIR;
            }
            return net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .getOptional(id)
                    .orElse(net.minecraft.world.item.Items.AIR);
        } catch (Throwable ignored) {
            return net.minecraft.world.item.Items.AIR;
        }
    }

    public static ItemStack shapedRecipeItemStackFromJson(com.google.gson.JsonObject json) {
        if (json == null) {
            return ItemStack.EMPTY;
        }
        try {
            Item item = shapedRecipeItemFromJson(json);
            if (item == net.minecraft.world.item.Items.AIR) {
                return ItemStack.EMPTY;
            }
            int count = 1;
            if (json.has("count") && json.get("count").isJsonPrimitive()) {
                count = Math.max(1, json.get("count").getAsInt());
            }
            return new ItemStack(item, count);
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    public static net.minecraft.world.item.crafting.Ingredient ingredientFromJson(
            com.google.gson.JsonElement json
    ) {
        return ingredientFromJson(json, true);
    }

    public static net.minecraft.world.item.crafting.Ingredient ingredientFromJson(
            com.google.gson.JsonElement json,
            boolean allowAir
    ) {
        if (json == null || json.isJsonNull()) {
            return EMPTY_INGREDIENT;
        }
        try {
            if (json.isJsonPrimitive()) {
                String raw = json.getAsString();
                if (raw.startsWith("#")) {
                    Identifier id = Identifier.tryParse(raw.substring(1));
                    return id != null
                            ? ingredientOfTag(TagKey.create(net.minecraft.core.registries.Registries.ITEM, id))
                            : EMPTY_INGREDIENT;
                }
                Identifier id = Identifier.tryParse(raw);
                if (id == null) {
                    return EMPTY_INGREDIENT;
                }
                Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM
                        .getOptional(id)
                        .orElse(net.minecraft.world.item.Items.AIR);
                return item != net.minecraft.world.item.Items.AIR
                        ? net.minecraft.world.item.crafting.Ingredient.of(item)
                        : EMPTY_INGREDIENT;
            }
            if (json.isJsonObject()) {
                com.google.gson.JsonObject obj = json.getAsJsonObject();
                if (obj.has("tag") && obj.get("tag").isJsonPrimitive()) {
                    Identifier id = Identifier.tryParse(obj.get("tag").getAsString());
                    if (id != null) {
                        return ingredientOfTag(TagKey.create(net.minecraft.core.registries.Registries.ITEM, id));
                    }
                }
                if (obj.has("item") || obj.has("id")) {
                    Item item = shapedRecipeItemFromJson(obj);
                    if (item != net.minecraft.world.item.Items.AIR) {
                        return net.minecraft.world.item.crafting.Ingredient.of(item);
                    }
                }
                return EMPTY_INGREDIENT;
            }
            if (json.isJsonArray()) {
                java.util.List<net.minecraft.world.level.ItemLike> items = new java.util.ArrayList<>();
                TagKey<Item> firstTag = null;
                for (com.google.gson.JsonElement el : json.getAsJsonArray()) {
                    if (el == null || el.isJsonNull()) {
                        continue;
                    }
                    if (el.isJsonObject()) {
                        com.google.gson.JsonObject obj = el.getAsJsonObject();
                        if (obj.has("tag") && obj.get("tag").isJsonPrimitive()) {
                            Identifier id = Identifier.tryParse(obj.get("tag").getAsString());
                            if (id != null && firstTag == null) {
                                firstTag = TagKey.create(net.minecraft.core.registries.Registries.ITEM, id);
                            }
                            continue;
                        }
                        Item item = shapedRecipeItemFromJson(obj);
                        if (item != net.minecraft.world.item.Items.AIR) {
                            items.add(item);
                        }
                    } else if (el.isJsonPrimitive()) {
                        String raw = el.getAsString();
                        if (raw.startsWith("#")) {
                            Identifier id = Identifier.tryParse(raw.substring(1));
                            if (id != null && firstTag == null) {
                                firstTag = TagKey.create(net.minecraft.core.registries.Registries.ITEM, id);
                            }
                        } else {
                            Identifier id = Identifier.tryParse(raw);
                            if (id != null) {
                                Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM
                                        .getOptional(id)
                                        .orElse(net.minecraft.world.item.Items.AIR);
                                if (item != net.minecraft.world.item.Items.AIR) {
                                    items.add(item);
                                }
                            }
                        }
                    }
                }
                if (!items.isEmpty()) {
                    return net.minecraft.world.item.crafting.Ingredient.of(
                            items.toArray(net.minecraft.world.level.ItemLike[]::new)
                    );
                }
                if (firstTag != null) {
                    return ingredientOfTag(firstTag);
                }
            }
        } catch (Throwable ignored) {
        }
        return EMPTY_INGREDIENT;
    }

    private static final java.util.Map<net.minecraft.world.SimpleContainer, java.util.List<Object>> SIMPLE_CONTAINER_LISTENERS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public static void simpleContainerAddListener(
            net.minecraft.world.SimpleContainer container,
            net.minecraft.world.inventory.ContainerListener listener
    ) {
        if (container == null || listener == null) {
            return;
        }
        java.util.List<Object> listeners;
        synchronized (SIMPLE_CONTAINER_LISTENERS) {
            listeners = SIMPLE_CONTAINER_LISTENERS.computeIfAbsent(
                    container,
                    _ -> new java.util.concurrent.CopyOnWriteArrayList<>()
            );
        }
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public static void simpleContainerRemoveListener(
            net.minecraft.world.SimpleContainer container,
            net.minecraft.world.inventory.ContainerListener listener
    ) {
        if (container == null || listener == null) {
            return;
        }
        java.util.List<Object> listeners;
        synchronized (SIMPLE_CONTAINER_LISTENERS) {
            listeners = SIMPLE_CONTAINER_LISTENERS.get(container);
        }
        if (listeners != null) {
            listeners.remove(listener);
        }
    }

    public static void notifySimpleContainerChanged(net.minecraft.world.SimpleContainer container) {
        if (container == null) {
            return;
        }
        java.util.List<Object> listeners;
        synchronized (SIMPLE_CONTAINER_LISTENERS) {
            listeners = SIMPLE_CONTAINER_LISTENERS.get(container);
        }
        if (listeners == null || listeners.isEmpty()) {
            return;
        }
        for (Object listener : listeners) {
            if (listener == null) {
                continue;
            }
            try {
                java.lang.reflect.Method m = listener.getClass().getMethod("containerChanged", Container.class);
                m.invoke(listener, container);
            } catch (Throwable ignored) {
            }
        }
    }

    private static Identifier sanitizeSavedDataId(String id) {
        if (id == null || id.isBlank()) {
            return Identifier.withDefaultNamespace("legacy_saved_data");
        }
        String cleaned = id.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9/._:-]", "_");
        Identifier parsed = cleaned.contains(":")
                ? Identifier.tryParse(cleaned)
                : Identifier.tryParse("minecraft:" + cleaned);
        return parsed != null ? parsed : Identifier.withDefaultNamespace("legacy_saved_data");
    }

    private static net.minecraft.nbt.CompoundTag writeLegacySavedData(
            net.minecraft.world.level.saveddata.SavedData data
    ) {
        if (data == null) {
            return new net.minecraft.nbt.CompoundTag();
        }
        try {
            var m = data.getClass().getMethod(
                    "save",
                    net.minecraft.nbt.CompoundTag.class,
                    net.minecraft.core.HolderLookup.Provider.class
            );
            Object res = m.invoke(data, new net.minecraft.nbt.CompoundTag(), net.minecraft.core.RegistryAccess.EMPTY);
            if (res instanceof net.minecraft.nbt.CompoundTag tag) {
                return tag;
            }
        } catch (Throwable ignored) {
        }
        try {
            var m = data.getClass().getMethod("save", net.minecraft.nbt.CompoundTag.class);
            Object res = m.invoke(data, new net.minecraft.nbt.CompoundTag());
            if (res instanceof net.minecraft.nbt.CompoundTag tag) {
                return tag;
            }
        } catch (Throwable ignored) {
        }
        return new net.minecraft.nbt.CompoundTag();
    }

    private static <T extends net.minecraft.world.level.saveddata.SavedData> net.minecraft.world.level.saveddata.SavedDataType<T> buildSavedDataType(
            LegacyVanillaTypesBridge.SavedDataFactory<T> factory,
            String id
    ) {
        Codec<T> codec = net.minecraft.nbt.CompoundTag.CODEC.xmap(
                tag -> factory.deserializer() != null
                        ? factory.deserializer().apply(tag, net.minecraft.core.RegistryAccess.EMPTY)
                        : factory.constructor().get(),
                LegacyWorldgenAndDataBridge::writeLegacySavedData
        );
        return new net.minecraft.world.level.saveddata.SavedDataType<>(
                sanitizeSavedDataId(id),
                factory.constructor(),
                codec,
                factory.type() != null ? factory.type() : net.minecraft.util.datafix.DataFixTypes.SAVED_DATA_COMMAND_STORAGE
        );
    }

    public static <T extends net.minecraft.world.level.saveddata.SavedData> T savedDataComputeIfAbsent(
            net.minecraft.world.level.storage.SavedDataStorage storage,
            LegacyVanillaTypesBridge.SavedDataFactory<T> factory,
            String id
    ) {
        if (factory == null) {
            return null;
        }
        if (storage == null) {
            return factory.constructor() != null ? factory.constructor().get() : null;
        }
        return storage.computeIfAbsent(buildSavedDataType(factory, id));
    }

    public static <T extends net.minecraft.world.level.saveddata.SavedData> T savedDataGet(
            net.minecraft.world.level.storage.SavedDataStorage storage,
            LegacyVanillaTypesBridge.SavedDataFactory<T> factory,
            String id
    ) {
        if (storage == null || factory == null) {
            return null;
        }
        return storage.get(buildSavedDataType(factory, id));
    }

    private static volatile java.lang.reflect.Field fIngredientValues;

    public static boolean isIngredientSimple(net.minecraft.world.item.crafting.Ingredient ingredient) {
        return true;
    }

    public static boolean isIngredientCustom(net.minecraft.world.item.crafting.Ingredient ingredient) {
        return false;
    }

    @SuppressWarnings("unchecked")
    public static net.minecraft.core.HolderSet<Item> getIngredientValues(net.minecraft.world.item.crafting.Ingredient ingredient) {
        if (ingredient == null) {
            return net.minecraft.core.HolderSet.empty();
        }
        try {
            if (fIngredientValues == null) {
                fIngredientValues = lookupField(net.minecraft.world.item.crafting.Ingredient.class, "values");
            }
            if (fIngredientValues != null) {
                Object val = fIngredientValues.get(ingredient);
                if (val instanceof net.minecraft.core.HolderSet<?> hs) {
                    return (net.minecraft.core.HolderSet<Item>) hs;
                }
            }
        } catch (Throwable ignored) {
        }
        return net.minecraft.core.HolderSet.empty();
    }

    public static ItemStack[] getIngredientItems(net.minecraft.world.item.crafting.Ingredient ingredient) {
        if (ingredient == null) {
            return new ItemStack[0];
        }
        try {
            return ingredient.items().map(h -> new ItemStack(h.value())).toArray(ItemStack[]::new);
        } catch (Throwable ignored) {
            return new ItemStack[0];
        }
    }

    @SuppressWarnings("unchecked")
    public static net.minecraft.world.item.crafting.Ingredient ingredientFromValues(Stream<?> values) {
        if (values == null) {
            return EMPTY_INGREDIENT;
        }
        java.util.List<Item> items = new java.util.ArrayList<>();
        TagKey<Item> firstTag = null;
        for (Object v : values.toList()) {
            if (v instanceof IngredientTagValue tv && tv.tag() != null) {
                if (firstTag == null) {
                    firstTag = tv.tag();
                }
            } else if (v instanceof ItemStack stack && !stack.isEmpty()) {
                items.add(stack.getItem());
            } else if (v instanceof net.minecraft.world.level.ItemLike il) {
                items.add(il.asItem());
            } else if (v != null) {
                try {
                    var m = v.getClass().getMethod("getItems");
                    Object res = m.invoke(v);
                    if (res instanceof java.util.Collection<?> col) {
                        for (Object el : col) {
                            if (el instanceof ItemStack st && !st.isEmpty()) {
                                items.add(st.getItem());
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        if (!items.isEmpty()) {
            return net.minecraft.world.item.crafting.Ingredient.of(items.toArray(net.minecraft.world.level.ItemLike[]::new));
        }
        if (firstTag != null) {
            return ingredientOfTag(firstTag);
        }
        return EMPTY_INGREDIENT;
    }

    public static boolean isEntityTypeInTag(EntityType<?> entityType, TagKey<EntityType<?>> tag) {
        return entityType != null && tag != null && entityType.builtInRegistryHolder().is(tag);
    }

    public static net.minecraft.world.entity.ai.goal.TemptGoal createTemptGoal(
            net.minecraft.world.entity.PathfinderMob mob,
            double speedModifier,
            net.minecraft.world.item.crafting.Ingredient items,
            boolean canScare
    ) {
        java.util.function.Predicate<ItemStack> pred = items != null ? items : stack -> false;
        return new net.minecraft.world.entity.ai.goal.TemptGoal(mob, speedModifier, pred, canScare);
    }

    public static <T extends net.minecraft.world.entity.LivingEntity> net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal<T> createNearestAttackableTargetGoal(
            Mob mob,
            Class<T> targetType,
            int randomInterval,
            boolean mustSee,
            boolean mustReach,
            java.util.function.Predicate<net.minecraft.world.entity.LivingEntity> targetPredicate
    ) {
        net.minecraft.world.entity.ai.targeting.TargetingConditions.Selector selector =
                targetPredicate == null ? null : (entity, level) -> targetPredicate.test(entity);
        return new net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal<>(
                mob, targetType, randomInterval, mustSee, mustReach, selector);
    }

    public static <T extends net.minecraft.world.entity.LivingEntity> net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal<T> createNearestAttackableTargetGoal(
            Mob mob,
            Class<T> targetType,
            boolean mustSee,
            java.util.function.Predicate<net.minecraft.world.entity.LivingEntity> targetPredicate
    ) {
        net.minecraft.world.entity.ai.targeting.TargetingConditions.Selector selector =
                targetPredicate == null ? null : (entity, level) -> targetPredicate.test(entity);
        return new net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal<>(
                mob, targetType, mustSee, selector);
    }

    public static net.minecraft.world.entity.ai.targeting.TargetingConditions targetingConditionsSelector(
            net.minecraft.world.entity.ai.targeting.TargetingConditions conditions,
            java.util.function.Predicate<net.minecraft.world.entity.LivingEntity> predicate
    ) {
        if (conditions == null) {
            return null;
        }
        return conditions.selector(predicate == null ? null : (entity, level) -> predicate.test(entity));
    }

    // --- v31 Worldgen, Record Fields, BiomeSource & Level Compatibility ---

    public static net.minecraft.world.level.biome.Climate.Sampler getRandomStateSampler(RandomState randomState) {
        return randomState == null
                ? null
                : randomState.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED);
    }

    public static net.minecraft.world.level.levelgen.PositionalRandomFactory getRandomStateOreRandom(RandomState randomState) {
        return randomState == null ? null : randomState.getOrCreateRandomFactory(Identifier.withDefaultNamespace("ore"));
    }

    public static abstract class LegacyBiomeSource extends net.minecraft.world.level.biome.BiomeSource {
        public Holder<Biome> getNoiseBiome(int x, int y, int z, net.minecraft.world.level.biome.Climate.Sampler sampler) {
            return possibleBiomes().stream().findFirst().orElse(null);
        }

        @Override
        public net.minecraft.world.level.biome.BiomeResolver createResolver(
                net.minecraft.world.level.biome.Climate.Sampler sampler
        ) {
            return (x, y, z) -> this.getNoiseBiome(x, y, z, sampler);
        }
    }

    public static Holder<Biome> getNoiseBiome(
            net.minecraft.world.level.biome.BiomeSource source,
            int x,
            int y,
            int z,
            net.minecraft.world.level.biome.Climate.Sampler sampler
    ) {
        if (source == null) {
            return null;
        }
        if (source instanceof LegacyBiomeSource legacy) {
            return legacy.getNoiseBiome(x, y, z, sampler);
        }
        return source.createResolver(sampler).getNoiseBiome(x, y, z);
    }

    public static List<net.minecraft.world.level.levelgen.structure.StructureStart> startsForStructure(
            net.minecraft.world.level.StructureManager mgr,
            ChunkPos pos,
            java.util.function.Predicate<net.minecraft.world.level.levelgen.structure.Structure> pred
    ) {
        return (mgr == null || pos == null) ? List.of() : mgr.startsForStructure(pos.x(), pos.z(), pred);
    }

    public static List<net.minecraft.world.level.levelgen.structure.StructureStart> startsForStructure(
            net.minecraft.world.level.StructureManager mgr,
            ChunkPos pos,
            net.minecraft.world.level.levelgen.structure.Structure structure
    ) {
        return (mgr == null || pos == null) ? List.of() : mgr.startsForStructure(pos.x(), pos.z(), structure);
    }

    public static List<net.minecraft.world.level.levelgen.structure.StructureStart> startsForStructure(
            net.minecraft.world.level.StructureManager mgr,
            net.minecraft.core.SectionPos pos,
            net.minecraft.world.level.levelgen.structure.Structure structure
    ) {
        return (mgr == null || pos == null) ? List.of() : mgr.startsForStructure(pos.x(), pos.z(), structure);
    }

    public static net.minecraft.world.level.levelgen.structure.Structure.GenerationContext createStructureGenerationContext(
            net.minecraft.core.RegistryAccess registryAccess,
            ChunkGenerator chunkGenerator,
            net.minecraft.world.level.biome.BiomeSource biomeSource,
            RandomState randomState,
            net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager templateManager,
            long seed,
            ChunkPos chunkPos,
            LevelHeightAccessor heightAccessor,
            java.util.function.Predicate<Holder<Biome>> validBiome
    ) {
        net.minecraft.world.level.biome.Climate.Sampler sampler = getRandomStateSampler(randomState);
        return new net.minecraft.world.level.levelgen.structure.Structure.GenerationContext(
                registryAccess, chunkGenerator, biomeSource, sampler, randomState,
                templateManager, seed, chunkPos, heightAccessor, validBiome
        );
    }

    public static net.minecraft.world.level.levelgen.structure.Structure.GenerationContext createStructureGenerationContext(
            net.minecraft.core.RegistryAccess registryAccess,
            ChunkGenerator chunkGenerator,
            net.minecraft.world.level.biome.BiomeSource biomeSource,
            RandomState randomState,
            net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager templateManager,
            net.minecraft.world.level.levelgen.WorldgenRandom random,
            long seed,
            ChunkPos chunkPos,
            LevelHeightAccessor heightAccessor,
            java.util.function.Predicate<Holder<Biome>> validBiome
    ) {
        net.minecraft.world.level.biome.Climate.Sampler sampler = getRandomStateSampler(randomState);
        net.minecraft.world.level.biome.BiomeResolver resolver = biomeSource.createResolver(sampler);
        return new net.minecraft.world.level.levelgen.structure.Structure.GenerationContext(
                registryAccess, chunkGenerator, biomeSource, sampler, resolver, randomState,
                templateManager, random, seed, chunkPos, heightAccessor, validBiome
        );
    }

    public static BlockState setChunkBlockState(ChunkAccess chunk, BlockPos pos, BlockState state, boolean isMoving) {
        return chunk == null ? null : chunk.setBlockState(pos, state, isMoving ? 67 : 3);
    }

    public static int getMinBuildHeight(LevelHeightAccessor accessor) {
        return accessor == null ? -64 : accessor.getMinY();
    }

    public static int getMaxBuildHeight(LevelHeightAccessor accessor) {
        return accessor == null ? 320 : accessor.getMinY() + accessor.getHeight();
    }

    private static volatile net.minecraft.world.level.gamerules.GameRules defaultGameRules;

    public static net.minecraft.world.level.gamerules.GameRules getLevelGameRules(Level level) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            return sl.getGameRules();
        }
        if (defaultGameRules == null) {
            defaultGameRules = new net.minecraft.world.level.gamerules.GameRules(net.minecraft.world.flag.FeatureFlagSet.of());
        }
        return defaultGameRules;
    }

    public static net.minecraft.world.DifficultyInstance getLevelCurrentDifficultyAt(Level level, BlockPos pos) {
        if (level instanceof net.minecraft.world.level.ServerLevelAccessor sla) {
            return sla.getCurrentDifficultyAt(pos);
        }
        return new net.minecraft.world.DifficultyInstance(
                level != null ? level.getDifficulty() : net.minecraft.world.Difficulty.NORMAL,
                level != null ? level.getGameTime() : 0L,
                0L,
                0.0F
        );
    }

    public static net.minecraft.world.level.Explosion explodeLevel(
            Level level,
            net.minecraft.world.entity.Entity source,
            double x,
            double y,
            double z,
            float radius,
            Level.ExplosionInteraction interaction
    ) {
        if (level != null) {
            level.explode(source, x, y, z, radius, interaction);
        }
        return null;
    }

    public static net.minecraft.world.level.Explosion explodeLevel(
            Level level,
            net.minecraft.world.entity.Entity source,
            double x,
            double y,
            double z,
            float radius,
            boolean fire,
            Level.ExplosionInteraction interaction
    ) {
        if (level != null) {
            level.explode(source, x, y, z, radius, fire, interaction);
        }
        return null;
    }

    public static final net.minecraft.world.level.levelgen.material.condition.MaterialCondition MATERIAL_ON_FLOOR =
            net.minecraft.world.level.levelgen.material.MaterialRules.stoneDepthCheck(
                    0, false, net.minecraft.world.level.levelgen.placement.CaveSurface.FLOOR);
    public static final net.minecraft.world.level.levelgen.material.condition.MaterialCondition MATERIAL_UNDER_FLOOR =
            net.minecraft.world.level.levelgen.material.MaterialRules.stoneDepthCheck(
                    0, true, net.minecraft.world.level.levelgen.placement.CaveSurface.FLOOR);
    public static final net.minecraft.world.level.levelgen.material.condition.MaterialCondition MATERIAL_DEEP_UNDER_FLOOR =
            net.minecraft.world.level.levelgen.material.MaterialRules.stoneDepthCheck(
                    0, true, 6, net.minecraft.world.level.levelgen.placement.CaveSurface.FLOOR);
    public static final net.minecraft.world.level.levelgen.material.condition.MaterialCondition MATERIAL_VERY_DEEP_UNDER_FLOOR =
            net.minecraft.world.level.levelgen.material.MaterialRules.stoneDepthCheck(
                    0, true, 30, net.minecraft.world.level.levelgen.placement.CaveSurface.FLOOR);
    public static final net.minecraft.world.level.levelgen.material.condition.MaterialCondition MATERIAL_ON_CEILING =
            net.minecraft.world.level.levelgen.material.MaterialRules.stoneDepthCheck(
                    0, false, net.minecraft.world.level.levelgen.placement.CaveSurface.CEILING);
    public static final net.minecraft.world.level.levelgen.material.condition.MaterialCondition MATERIAL_UNDER_CEILING =
            net.minecraft.world.level.levelgen.material.MaterialRules.stoneDepthCheck(
                    0, true, net.minecraft.world.level.levelgen.placement.CaveSurface.CEILING);

    // --- v32 Skipped @Accessor/@Invoker Compatibility Helpers ---

    private static volatile java.lang.reflect.Field mobEffectHiddenField;
    private static volatile java.lang.reflect.Method mobEffectTickDownMethod;
    private static volatile java.lang.reflect.Field targetingSelectorField;

    public static StructureProcessorType<?> getStructureProcessorType(Object processor) {
        if (processor instanceof LegacyAbstractStructureProcessor legacy) {
            return legacy.getType();
        }
        return null;
    }

    public static MobEffectInstance getHiddenMobEffect(Object effectInstance) {
        if (!(effectInstance instanceof MobEffectInstance)) {
            return null;
        }
        try {
            java.lang.reflect.Field f = mobEffectHiddenField;
            if (f == null) {
                f = MobEffectInstance.class.getDeclaredField("hiddenEffect");
                f.setAccessible(true);
                mobEffectHiddenField = f;
            }
            return (MobEffectInstance) f.get(effectInstance);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static int tickDownMobEffectDuration(Object effectInstance) {
        if (!(effectInstance instanceof MobEffectInstance inst)) {
            return 0;
        }
        try {
            java.lang.reflect.Method m = mobEffectTickDownMethod;
            if (m == null) {
                m = MobEffectInstance.class.getDeclaredMethod("tickDownDuration");
                m.setAccessible(true);
                mobEffectTickDownMethod = m;
            }
            m.invoke(inst);
        } catch (Throwable ignored) {
        }
        return inst.getDuration();
    }

    public static java.util.function.Predicate<net.minecraft.world.entity.LivingEntity> getTargetingConditionsSelector(
            Object conditions
    ) {
        if (!(conditions instanceof net.minecraft.world.entity.ai.targeting.TargetingConditions tc)) {
            return null;
        }
        try {
            java.lang.reflect.Field f = targetingSelectorField;
            if (f == null) {
                f = net.minecraft.world.entity.ai.targeting.TargetingConditions.class.getDeclaredField("selector");
                f.setAccessible(true);
                targetingSelectorField = f;
            }
            Object raw = f.get(tc);
            if (raw instanceof net.minecraft.world.entity.ai.targeting.TargetingConditions.Selector sel) {
                return entity -> sel.test(
                        entity,
                        entity != null && entity.level() instanceof net.minecraft.server.level.ServerLevel sl ? sl : null
                );
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    // --- v34 Server-Safe TooltipFlag Modifier Helpers ---

    private static volatile java.lang.reflect.Method mcGetInstanceMethod;
    private static volatile java.lang.reflect.Method mcHasShiftDownMethod;
    private static volatile java.lang.reflect.Method mcHasControlDownMethod;
    private static volatile java.lang.reflect.Method mcHasAltDownMethod;
    private static volatile boolean mcClientCheckFailed;

    private static boolean queryMinecraftModifierKey(int which) {
        if (mcClientCheckFailed) {
            return false;
        }
        try {
            java.lang.reflect.Method getInst = mcGetInstanceMethod;
            if (getInst == null) {
                Class<?> mcClass = Class.forName(
                        "net.minecraft.client.Minecraft",
                        false,
                        LegacyWorldgenAndDataBridge.class.getClassLoader()
                );
                getInst = mcClass.getMethod("getInstance");
                mcHasShiftDownMethod = mcClass.getMethod("hasShiftDown");
                mcHasControlDownMethod = mcClass.getMethod("hasControlDown");
                mcHasAltDownMethod = mcClass.getMethod("hasAltDown");
                mcGetInstanceMethod = getInst;
            }
            Object mc = getInst.invoke(null);
            if (mc == null) {
                return false;
            }
            java.lang.reflect.Method target = switch (which) {
                case 0 -> mcHasShiftDownMethod;
                case 1 -> mcHasControlDownMethod;
                default -> mcHasAltDownMethod;
            };
            Object res = target != null ? target.invoke(mc) : null;
            return res instanceof Boolean b && b;
        } catch (ClassNotFoundException | NoClassDefFoundError | NoSuchMethodException e) {
            mcClientCheckFailed = true;
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean tooltipFlagHasShiftDown(net.minecraft.world.item.TooltipFlag flag) {
        return queryMinecraftModifierKey(0);
    }

    public static boolean tooltipFlagHasControlDown(net.minecraft.world.item.TooltipFlag flag) {
        return queryMinecraftModifierKey(1);
    }

    public static boolean tooltipFlagHasAltDown(net.minecraft.world.item.TooltipFlag flag) {
        return queryMinecraftModifierKey(2);
    }

    // --- v35 / v70 RegistryAccess, JigsawBlock, CompoundTag & ListTag Compatibility ---

    private static final ConfiguredFeature<?, ?> NOOP_CONFIGURED_FEATURE =
            new ConfiguredFeature<>(null, FeatureConfiguration.NONE);

    private static final java.util.Map<Object, ConfiguredFeatureCompatRegistry> COMPAT_CONFIGURED_FEATURE_REGISTRIES =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final class ConfiguredFeatureCompatRegistry extends net.minecraft.core.MappedRegistry<ConfiguredFeature<?, ?>> {
        private final net.minecraft.core.HolderLookup.RegistryLookup<Feature> backingFeatures;

        ConfiguredFeatureCompatRegistry(net.minecraft.core.HolderLookup.RegistryLookup<Feature> backingFeatures) {
            super(
                    (ResourceKey) CONFIGURED_FEATURE_REGISTRY,
                    com.mojang.serialization.Lifecycle.stable(),
                    false
            );
            this.backingFeatures = backingFeatures;
            if (backingFeatures != null) {
                try {
                    backingFeatures.listElements().forEach(ref -> {
                        if (ref != null && ref.isBound()) {
                            registerEntry(ref.key().identifier(), ref.value());
                        }
                    });
                } catch (Throwable ignored) {
                }
            }
        }

        private synchronized Holder.Reference<ConfiguredFeature<?, ?>> ensureEntry(Identifier id) {
            if (id == null) {
                return null;
            }
            Optional<Holder.Reference<ConfiguredFeature<?, ?>>> existing = super.get(id);
            if (existing.isPresent()) {
                return existing.get();
            }
            return registerEntry(id, resolveFeatureFromBacking(id));
        }

        private synchronized Holder.Reference<ConfiguredFeature<?, ?>> ensureEntry(ResourceKey<ConfiguredFeature<?, ?>> key) {
            if (key == null) {
                return null;
            }
            Optional<Holder.Reference<ConfiguredFeature<?, ?>>> existing = super.get(key);
            if (existing.isPresent()) {
                return existing.get();
            }
            return registerEntry(key.identifier(), resolveFeatureFromBacking(key.identifier()));
        }

        private Feature resolveFeatureFromBacking(Identifier id) {
            if (backingFeatures == null || id == null) {
                return null;
            }
            try {
                ResourceKey<Feature> featKey = ResourceKey.create(net.minecraft.core.registries.Registries.FEATURE, id);
                Optional<Holder.Reference<Feature>> found = backingFeatures.get(featKey);
                if (found.isPresent() && found.get().isBound()) {
                    return found.get().value();
                }
            } catch (Throwable ignored) {
            }
            return null;
        }

        private synchronized Holder.Reference<ConfiguredFeature<?, ?>> registerEntry(Identifier id, Feature feature) {
            Optional<Holder.Reference<ConfiguredFeature<?, ?>>> existing = super.get(id);
            if (existing.isPresent()) {
                return existing.get();
            }
            ResourceKey<ConfiguredFeature<?, ?>> key = ResourceKey.create(CONFIGURED_FEATURE_REGISTRY, id);
            ConfiguredFeature<?, ?> wrapped = feature != null
                    ? new ConfiguredFeature<>(feature, FeatureConfiguration.NONE)
                    : NOOP_CONFIGURED_FEATURE;
            return super.register(key, wrapped, net.minecraft.core.RegistrationInfo.BUILT_IN);
        }

        @Override
        public Optional<Holder.Reference<ConfiguredFeature<?, ?>>> get(Identifier id) {
            return Optional.ofNullable(ensureEntry(id));
        }

        @Override
        public Optional<Holder.Reference<ConfiguredFeature<?, ?>>> get(ResourceKey<ConfiguredFeature<?, ?>> key) {
            return Optional.ofNullable(ensureEntry(key));
        }

        @Override
        public ConfiguredFeature<?, ?> getValue(Identifier id) {
            Holder.Reference<ConfiguredFeature<?, ?>> ref = ensureEntry(id);
            return ref != null ? ref.value() : NOOP_CONFIGURED_FEATURE;
        }

        @Override
        public ConfiguredFeature<?, ?> getValue(ResourceKey<ConfiguredFeature<?, ?>> key) {
            Holder.Reference<ConfiguredFeature<?, ?>> ref = ensureEntry(key);
            return ref != null ? ref.value() : NOOP_CONFIGURED_FEATURE;
        }

        @Override
        public boolean containsKey(Identifier id) {
            return id != null;
        }

        @Override
        public boolean containsKey(ResourceKey<ConfiguredFeature<?, ?>> key) {
            return key != null;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ConfiguredFeatureCompatRegistry getOrCreateConfiguredFeatureRegistry(
            net.minecraft.core.HolderGetter.Provider provider
    ) {
        net.minecraft.core.HolderLookup.RegistryLookup<Feature> featureLookup = null;
        if (provider != null) {
            try {
                Optional<? extends net.minecraft.core.HolderGetter<Feature>> opt =
                        provider.lookup((ResourceKey) net.minecraft.core.registries.Registries.FEATURE);
                if (opt.isPresent() && opt.get() instanceof net.minecraft.core.HolderLookup.RegistryLookup rl) {
                    featureLookup = rl;
                }
            } catch (Throwable ignored) {
            }
        }
        Object cacheKey = featureLookup != null ? featureLookup : NOOP_CONFIGURED_FEATURE;
        synchronized (COMPAT_CONFIGURED_FEATURE_REGISTRIES) {
            ConfiguredFeatureCompatRegistry existing = COMPAT_CONFIGURED_FEATURE_REGISTRIES.get(cacheKey);
            if (existing == null) {
                existing = new ConfiguredFeatureCompatRegistry(featureLookup);
                COMPAT_CONFIGURED_FEATURE_REGISTRIES.put(cacheKey, existing);
            }
            return existing;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <E> Registry<E> lookupRegistryOrThrow(
            net.minecraft.core.RegistryAccess access,
            ResourceKey<? extends Registry<? extends E>> key
    ) {
        if (access != null) {
            try {
                Optional<Registry<E>> found = access.lookup((ResourceKey) key);
                if (found.isPresent()) {
                    return found.get();
                }
            } catch (Throwable ignored) {
            }
        }
        if (CONFIGURED_FEATURE_REGISTRY.equals(key)) {
            return (Registry<E>) getOrCreateConfiguredFeatureRegistry(access);
        }
        if (access == null) {
            throw new IllegalStateException("Missing registry: " + key);
        }
        return access.lookupOrThrow((ResourceKey) key);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <E> Optional<Registry<E>> lookupRegistry(
            net.minecraft.core.RegistryAccess access,
            ResourceKey<? extends Registry<? extends E>> key
    ) {
        if (access != null) {
            Optional<Registry<E>> found = access.lookup((ResourceKey) key);
            if (found.isPresent()) {
                return found;
            }
        }
        if (CONFIGURED_FEATURE_REGISTRY.equals(key)) {
            return Optional.of((Registry<E>) getOrCreateConfiguredFeatureRegistry(access));
        }
        return Optional.empty();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> net.minecraft.core.HolderLookup.RegistryLookup<T> lookupProviderOrThrow(
            net.minecraft.core.HolderLookup.Provider provider,
            ResourceKey<? extends Registry<? extends T>> key
    ) {
        if (provider != null) {
            try {
                Optional<? extends net.minecraft.core.HolderLookup.RegistryLookup<T>> found = provider.lookup((ResourceKey) key);
                if (found.isPresent()) {
                    return found.get();
                }
            } catch (Throwable ignored) {
            }
        }
        if (CONFIGURED_FEATURE_REGISTRY.equals(key)) {
            return (net.minecraft.core.HolderLookup.RegistryLookup<T>) getOrCreateConfiguredFeatureRegistry(provider);
        }
        if (provider == null) {
            throw new IllegalStateException("Missing registry: " + key);
        }
        return provider.lookupOrThrow((ResourceKey) key);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> Optional<? extends net.minecraft.core.HolderLookup.RegistryLookup<T>> lookupProvider(
            net.minecraft.core.HolderLookup.Provider provider,
            ResourceKey<? extends Registry<? extends T>> key
    ) {
        if (provider != null) {
            Optional<? extends net.minecraft.core.HolderLookup.RegistryLookup<T>> found = provider.lookup((ResourceKey) key);
            if (found.isPresent()) {
                return found;
            }
        }
        if (CONFIGURED_FEATURE_REGISTRY.equals(key)) {
            return Optional.of((net.minecraft.core.HolderLookup.RegistryLookup<T>) getOrCreateConfiguredFeatureRegistry(provider));
        }
        return Optional.empty();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> net.minecraft.core.HolderGetter<T> lookupGetterOrThrow(
            net.minecraft.core.HolderGetter.Provider provider,
            ResourceKey<? extends Registry<? extends T>> key
    ) {
        if (provider != null) {
            try {
                Optional<? extends net.minecraft.core.HolderGetter<T>> found = provider.lookup((ResourceKey) key);
                if (found.isPresent()) {
                    return found.get();
                }
            } catch (Throwable ignored) {
            }
        }
        if (CONFIGURED_FEATURE_REGISTRY.equals(key)) {
            return (net.minecraft.core.HolderGetter<T>) getOrCreateConfiguredFeatureRegistry(provider);
        }
        if (provider == null) {
            throw new IllegalStateException("Missing registry: " + key);
        }
        return provider.lookupOrThrow((ResourceKey) key);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> Optional<? extends net.minecraft.core.HolderGetter<T>> lookupGetter(
            net.minecraft.core.HolderGetter.Provider provider,
            ResourceKey<? extends Registry<? extends T>> key
    ) {
        if (provider != null) {
            Optional<? extends net.minecraft.core.HolderGetter<T>> found = provider.lookup((ResourceKey) key);
            if (found.isPresent()) {
                return found;
            }
        }
        if (CONFIGURED_FEATURE_REGISTRY.equals(key)) {
            return Optional.of((net.minecraft.core.HolderGetter<T>) getOrCreateConfiguredFeatureRegistry(provider));
        }
        return Optional.empty();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Holder<?> getProviderHolderOrThrow(
            net.minecraft.core.HolderGetter.Provider provider,
            ResourceKey key
    ) {
        if (key != null && CONFIGURED_FEATURE_REGISTRY.equals(key.registryKey())) {
            return getOrCreateConfiguredFeatureRegistry(provider).getOrThrow(key);
        }
        return provider.getOrThrow(key);
    }

    public static boolean jigsawCanAttach(
            net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo a,
            net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo b
    ) {
        if (a == null || b == null) {
            return false;
        }
        try {
            var ja = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.JigsawBlockInfo.parse(a);
            var jb = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.JigsawBlockInfo.parse(b);
            return net.minecraft.world.level.block.JigsawBlock.canAttach(ja, jb);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static java.util.List<net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo> getShuffledJigsawBlocksAsLegacy(
            net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement element,
            net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager templateManager,
            net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.Rotation rotation,
            net.minecraft.util.RandomSource random
    ) {
        if (element == null) {
            return java.util.List.of();
        }
        java.util.List<?> raw = element.getShuffledJigsawBlocks(templateManager, pos, rotation, random);
        if (raw == null || raw.isEmpty()) {
            return java.util.List.of();
        }
        java.util.List<net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo> out =
                new java.util.ArrayList<>(raw.size());
        for (Object entry : raw) {
            if (entry instanceof net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo sbi) {
                out.add(sbi);
            } else if (entry instanceof net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.JigsawBlockInfo jbi) {
                out.add(toLegacyStructureBlockInfo(jbi));
            }
        }
        return out;
    }

    public static net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo toLegacyStructureBlockInfo(
            net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.JigsawBlockInfo jbi
    ) {
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        if (jbi.jointType() != null) {
            tag.putString("joint", jbi.jointType().getSerializedName());
        }
        if (jbi.name() != null) {
            tag.putString("name", jbi.name().toString());
        }
        if (jbi.pool() != null && jbi.pool().identifier() != null) {
            tag.putString("pool", jbi.pool().identifier().toString());
        }
        if (jbi.target() != null) {
            tag.putString("target", jbi.target().toString());
        }
        tag.putInt("placement_priority", jbi.placementPriority());
        tag.putInt("selection_priority", jbi.selectionPriority());
        return new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(
                jbi.pos(), jbi.state(), tag
        );
    }

    public static byte nbtGetByte(net.minecraft.nbt.CompoundTag t, String k) {
        return t == null ? 0 : t.getByteOr(k, (byte) 0);
    }

    public static short nbtGetShort(net.minecraft.nbt.CompoundTag t, String k) {
        return t == null ? 0 : t.getShortOr(k, (short) 0);
    }

    public static int nbtGetInt(net.minecraft.nbt.CompoundTag t, String k) {
        return t == null ? 0 : t.getIntOr(k, 0);
    }

    public static long nbtGetLong(net.minecraft.nbt.CompoundTag t, String k) {
        return t == null ? 0L : t.getLongOr(k, 0L);
    }

    public static float nbtGetFloat(net.minecraft.nbt.CompoundTag t, String k) {
        return t == null ? 0.0F : t.getFloatOr(k, 0.0F);
    }

    public static double nbtGetDouble(net.minecraft.nbt.CompoundTag t, String k) {
        return t == null ? 0.0D : t.getDoubleOr(k, 0.0D);
    }

    public static boolean nbtGetBoolean(net.minecraft.nbt.CompoundTag t, String k) {
        return t != null && t.getBooleanOr(k, false);
    }

    public static String nbtGetString(net.minecraft.nbt.CompoundTag t, String k) {
        return t == null ? "" : t.getStringOr(k, "");
    }

    public static byte[] nbtGetByteArray(net.minecraft.nbt.CompoundTag t, String k) {
        return t == null ? new byte[0] : t.getByteArray(k).orElse(new byte[0]);
    }

    public static int[] nbtGetIntArray(net.minecraft.nbt.CompoundTag t, String k) {
        return t == null ? new int[0] : t.getIntArray(k).orElse(new int[0]);
    }

    public static long[] nbtGetLongArray(net.minecraft.nbt.CompoundTag t, String k) {
        return t == null ? new long[0] : t.getLongArray(k).orElse(new long[0]);
    }

    public static net.minecraft.nbt.ListTag nbtGetList(net.minecraft.nbt.CompoundTag t, String k, int elementType) {
        return t == null ? new net.minecraft.nbt.ListTag() : t.getListOrEmpty(k);
    }

    public static byte nbtGetTagType(net.minecraft.nbt.CompoundTag t, String k) {
        if (t == null) {
            return 0;
        }
        net.minecraft.nbt.Tag v = t.get(k);
        return v != null ? v.getId() : 0;
    }

    public static boolean nbtContains(net.minecraft.nbt.CompoundTag t, String k, int expectedType) {
        byte type = nbtGetTagType(t, k);
        if (type == expectedType) {
            return true;
        }
        if (expectedType != 99) {
            return false;
        }
        return type == 1 || type == 2 || type == 3 || type == 4 || type == 5 || type == 6;
    }

    public static void nbtRemoveVoid(net.minecraft.nbt.CompoundTag t, String k) {
        if (t != null) {
            t.remove(k);
        }
    }

    public static void nbtPutUUID(net.minecraft.nbt.CompoundTag t, String k, java.util.UUID uuid) {
        if (t != null && uuid != null) {
            t.putIntArray(k, net.minecraft.core.UUIDUtil.uuidToIntArray(uuid));
        }
    }

    public static boolean nbtHasUUID(net.minecraft.nbt.CompoundTag t, String k) {
        return t != null && t.getIntArray(k).map(a -> a.length == 4).orElse(false);
    }

    public static java.util.UUID nbtGetUUID(net.minecraft.nbt.CompoundTag t, String k) {
        if (t == null) {
            return new java.util.UUID(0L, 0L);
        }
        int[] arr = t.getIntArray(k).orElse(null);
        return arr != null && arr.length == 4
                ? net.minecraft.core.UUIDUtil.uuidFromIntArray(arr)
                : new java.util.UUID(0L, 0L);
    }

    public static int nbtListGetInt(net.minecraft.nbt.ListTag l, int i) {
        return l == null ? 0 : l.getIntOr(i, 0);
    }

    public static float nbtListGetFloat(net.minecraft.nbt.ListTag l, int i) {
        return l == null ? 0.0F : l.getFloatOr(i, 0.0F);
    }

    public static double nbtListGetDouble(net.minecraft.nbt.ListTag l, int i) {
        return l == null ? 0.0D : l.getDoubleOr(i, 0.0D);
    }

    public static String nbtListGetString(net.minecraft.nbt.ListTag l, int i) {
        return l == null ? "" : l.getStringOr(i, "");
    }

    // --- v41: Level / ServerLevel / ClientLevel / LevelReader / BlockGetter compatibility ---

    private static final float[] MOON_BRIGHTNESS_BY_PHASE = new float[]{
            1.0F, 0.75F, 0.5F, 0.25F, 0.0F, 0.25F, 0.5F, 0.75F
    };

    public static boolean isAreaLoaded(net.minecraft.world.level.LevelReader level, BlockPos center, int range) {
        if (level == null || center == null) {
            return false;
        }
        int minChunkX = (center.getX() - range) >> 4;
        int maxChunkX = (center.getX() + range) >> 4;
        int minChunkZ = (center.getZ() - range) >> 4;
        int maxChunkZ = (center.getZ() + range) >> 4;
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    public static long getDayTime(net.minecraft.world.level.Level level) {
        return level != null ? level.getDefaultClockTime() : 0L;
    }

    public static float getTimeOfDay(net.minecraft.world.level.LevelReader level, float partialTick) {
        long dayTime = level instanceof net.minecraft.world.level.Level l ? l.getDefaultClockTime() : 0L;
        double d0 = net.minecraft.util.Mth.frac((double) dayTime / 24000.0D - 0.25D);
        double d1 = 0.5D - Math.cos(d0 * Math.PI) / 2.0D;
        return (float) (d0 * 2.0D + d1) / 3.0F;
    }

    public static boolean isDay(net.minecraft.world.level.Level level) {
        long t = Math.floorMod(getDayTime(level), 24000L);
        return t < 12000L;
    }

    public static boolean isNight(net.minecraft.world.level.Level level) {
        return !isDay(level);
    }

    public static int getMoonPhase(net.minecraft.world.level.Level level) {
        return Math.floorMod(getDayTime(level) / 24000L, 8);
    }

    public static float getMoonBrightness(net.minecraft.world.level.Level level) {
        return MOON_BRIGHTNESS_BY_PHASE[getMoonPhase(level)];
    }

    public static net.minecraft.util.profiling.ProfilerFiller getLevelProfiler(net.minecraft.world.level.Level level) {
        return net.minecraft.util.profiling.Profiler.get();
    }

    public static net.minecraft.world.item.crafting.RecipeManager getLevelRecipeManager(net.minecraft.world.level.Level level) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            return sl.recipeAccess();
        }
        return null;
    }

    public static Object getBlockCapability(
            net.minecraft.world.level.Level level,
            io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.BlockCapability<?, ?> cap,
            BlockPos pos,
            Object context
    ) {
        return getBlockCapability(level, cap, pos, null, null, context);
    }

    public static Object getBlockCapability(
            net.minecraft.world.level.Level level,
            io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.BlockCapability<?, ?> cap,
            BlockPos pos,
            BlockState state,
            net.minecraft.world.level.block.entity.BlockEntity be,
            Object context
    ) {
        return null;
    }

    public static io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.ModelDataManager getModelDataManager(
            net.minecraft.world.level.Level level
    ) {
        return io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.ModelDataManager.EMPTY;
    }

    public static io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.AuxiliaryLightManager getAuxLightManager(
            net.minecraft.world.level.BlockGetter level,
            BlockPos pos
    ) {
        return p -> 0;
    }

    public static LegacyVanillaTypesBridge.FuelValues getLevelFuelValues(net.minecraft.world.level.Level level) {
        return new LegacyVanillaTypesBridge.FuelValues();
    }

    public static LegacyVanillaTypesBridge.PotionBrewing getLevelPotionBrewing(net.minecraft.world.level.Level level) {
        return new LegacyVanillaTypesBridge.PotionBrewing();
    }

    public static void levelBlockUpdated(
            net.minecraft.world.level.Level level,
            BlockPos pos,
            net.minecraft.world.level.block.Block block
    ) {
        if (level != null && pos != null) {
            level.updateNeighborsAt(pos, block);
        }
    }

    public static Holder<net.minecraft.world.level.gameevent.GameEvent> gameEventHolder(
            net.minecraft.world.level.gameevent.GameEvent event
    ) {
        return event != null
                ? net.minecraft.core.registries.BuiltInRegistries.GAME_EVENT.wrapAsHolder(event)
                : net.minecraft.world.level.gameevent.GameEvent.BLOCK_ACTIVATE;
    }

    /** Unwraps {@code Holder.Reference<GameEvent>} static fields on {@code GameEvent} for pre-1.20.5 mods. */
    public static net.minecraft.world.level.gameevent.GameEvent resolveGameEventField(String fieldName) {
        return resolveHolderField(
                net.minecraft.world.level.gameevent.GameEvent.class,
                fieldName,
                net.minecraft.world.level.gameevent.GameEvent.class,
                net.minecraft.world.level.gameevent.GameEvent.STEP.value()
        );
    }

    public static void levelGameEvent(
            net.minecraft.world.level.Level level,
            net.minecraft.world.entity.Entity entity,
            net.minecraft.world.level.gameevent.GameEvent event,
            BlockPos pos
    ) {
        if (level != null && pos != null) {
            level.gameEvent(gameEventHolder(event), pos, net.minecraft.world.level.gameevent.GameEvent.Context.of(entity));
        }
    }

    public static void levelGameEvent(
            net.minecraft.world.level.Level level,
            net.minecraft.world.entity.Entity entity,
            net.minecraft.world.level.gameevent.GameEvent event,
            net.minecraft.world.phys.Vec3 pos
    ) {
        if (level != null && pos != null) {
            level.gameEvent(gameEventHolder(event), pos, net.minecraft.world.level.gameevent.GameEvent.Context.of(entity));
        }
    }

    public static void levelGameEvent(
            net.minecraft.world.level.Level level,
            net.minecraft.world.level.gameevent.GameEvent event,
            BlockPos pos,
            net.minecraft.world.level.gameevent.GameEvent.Context context
    ) {
        if (level != null && pos != null) {
            level.gameEvent(gameEventHolder(event), pos, context);
        }
    }

    public static <T extends net.minecraft.world.entity.LivingEntity> java.util.List<T> levelGetNearbyEntities(
            net.minecraft.world.level.Level level,
            Class<T> entityClass,
            net.minecraft.world.entity.ai.targeting.TargetingConditions conditions,
            net.minecraft.world.entity.LivingEntity source,
            net.minecraft.world.phys.AABB area
    ) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            return sl.getNearbyEntities(entityClass, conditions, source, area);
        }
        return java.util.List.of();
    }

    public static <T extends net.minecraft.world.entity.LivingEntity> T levelGetNearestEntity(
            net.minecraft.world.level.Level level,
            Class<? extends T> entityClass,
            net.minecraft.world.entity.ai.targeting.TargetingConditions conditions,
            net.minecraft.world.entity.LivingEntity source,
            double x,
            double y,
            double z,
            net.minecraft.world.phys.AABB area
    ) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            return sl.getNearestEntity(entityClass, conditions, source, x, y, z, area);
        }
        return null;
    }

    public static <T extends net.minecraft.world.entity.LivingEntity> T levelGetNearestEntityList(
            net.minecraft.world.level.Level level,
            java.util.List<? extends T> entities,
            net.minecraft.world.entity.ai.targeting.TargetingConditions conditions,
            net.minecraft.world.entity.LivingEntity source,
            double x,
            double y,
            double z
    ) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            return sl.getNearestEntity(entities, conditions, source, x, y, z);
        }
        return null;
    }

    public static net.minecraft.world.entity.player.Player levelGetNearestPlayer(
            net.minecraft.world.level.Level level,
            net.minecraft.world.entity.ai.targeting.TargetingConditions conditions,
            net.minecraft.world.entity.LivingEntity source
    ) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            return sl.getNearestPlayer(conditions, source);
        }
        return null;
    }

    public static boolean levelMayInteract(
            net.minecraft.world.level.Level level,
            net.minecraft.world.entity.player.Player player,
            BlockPos pos
    ) {
        return level != null && level.mayInteract((net.minecraft.world.entity.Entity) player, pos);
    }

    public static void levelAddParticle(
            net.minecraft.world.level.Level level,
            net.minecraft.core.particles.ParticleOptions options,
            boolean overrideLimiter,
            double x,
            double y,
            double z,
            double dx,
            double dy,
            double dz
    ) {
        if (level != null && options != null) {
            level.addParticle(options, overrideLimiter, false, x, y, z, dx, dy, dz);
        }
    }

    public static void levelPlaySound(
            net.minecraft.world.level.Level level,
            net.minecraft.world.entity.player.Player player,
            double x,
            double y,
            double z,
            Holder<net.minecraft.sounds.SoundEvent> sound,
            net.minecraft.sounds.SoundSource source,
            float volume,
            float pitch
    ) {
        if (level != null) {
            level.playSound((net.minecraft.world.entity.Entity) player, x, y, z, sound, source, volume, pitch);
        }
    }

    public static void levelPlaySeededSound(
            net.minecraft.world.level.Level level,
            net.minecraft.world.entity.player.Player player,
            double x,
            double y,
            double z,
            Holder<net.minecraft.sounds.SoundEvent> sound,
            net.minecraft.sounds.SoundSource source,
            float volume,
            float pitch,
            long seed
    ) {
        if (level != null) {
            level.playSeededSound((net.minecraft.world.entity.Entity) player, x, y, z, sound, source, volume, pitch, seed);
        }
    }

    public static <T extends net.minecraft.core.particles.ParticleOptions> boolean serverSendParticles(
            net.minecraft.server.level.ServerLevel level,
            net.minecraft.server.level.ServerPlayer player,
            T particle,
            boolean longDistance,
            double x,
            double y,
            double z,
            int count,
            double dx,
            double dy,
            double dz,
            double speed
    ) {
        return level != null && level.sendParticles(player, particle, longDistance, false, x, y, z, count, dx, dy, dz, speed);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> Holder<T> serverHolderOrThrow(
            net.minecraft.server.level.ServerLevel level,
            ResourceKey<T> key
    ) {
        if (level == null || key == null) {
            return null;
        }
        return (Holder<T>) level.registryAccess()
                .lookupOrThrow((ResourceKey) key.registryKey())
                .getOrThrow((ResourceKey) key);
    }

    public static boolean serverIsNaturalSpawningAllowed(
            net.minecraft.server.level.ServerLevel level,
            net.minecraft.world.level.ChunkPos pos
    ) {
        return level != null && pos != null && level.canSpawnEntitiesInChunk(pos);
    }

    public static BlockPos serverGetSharedSpawnPos(net.minecraft.server.level.ServerLevel level) {
        return level != null && level.getRespawnData() != null ? level.getRespawnData().pos() : BlockPos.ZERO;
    }

    public static void serverSetWeatherParameters(
            net.minecraft.server.level.ServerLevel level,
            int clearTime,
            int rainTime,
            boolean raining,
            boolean thundering
    ) {
        if (level == null) {
            return;
        }
        net.minecraft.world.level.saveddata.WeatherData wd = level.getWeatherData();
        if (wd != null) {
            wd.setClearWeatherTime(clearTime);
            wd.setRainTime(rainTime);
            wd.setThunderTime(rainTime);
            wd.setRaining(raining);
            wd.setThundering(thundering);
        }
    }

    public static net.minecraft.world.level.Explosion levelExplodeVec3(
            net.minecraft.world.level.Level level,
            net.minecraft.world.entity.Entity source,
            net.minecraft.world.damagesource.DamageSource damageSource,
            net.minecraft.world.level.ExplosionDamageCalculator calc,
            net.minecraft.world.phys.Vec3 pos,
            float radius,
            boolean fire,
            net.minecraft.world.level.Level.ExplosionInteraction interaction
    ) {
        if (level != null && pos != null) {
            level.explode(source, damageSource, calc, pos, radius, fire, interaction);
        }
        return null;
    }

    public static net.minecraft.world.level.Explosion serverExplodeFull(
            net.minecraft.server.level.ServerLevel level,
            net.minecraft.world.entity.Entity source,
            net.minecraft.world.damagesource.DamageSource damageSource,
            net.minecraft.world.level.ExplosionDamageCalculator calc,
            double x,
            double y,
            double z,
            float radius,
            boolean fire,
            net.minecraft.world.level.Level.ExplosionInteraction interaction,
            boolean spawnParticles,
            net.minecraft.core.particles.ParticleOptions smallParticle,
            net.minecraft.core.particles.ParticleOptions largeParticle,
            Holder<net.minecraft.sounds.SoundEvent> sound
    ) {
        if (level != null) {
            level.explode(
                    source, damageSource, calc, x, y, z, radius, fire, interaction,
                    smallParticle, largeParticle, net.minecraft.util.random.WeightedList.of(), sound
            );
        }
        return null;
    }

    public static java.util.Collection<?> getPartEntities(net.minecraft.world.level.Level level) {
        return java.util.Collections.emptyList();
    }

    /** Bridges removed 4-arg {@code MobSpawnSettings.SpawnerData(type, weight, minCount, maxCount)}. */
    public static net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData createSpawnerData(
            EntityType<?> type,
            int weight,
            int minCount,
            int maxCount
    ) {
        int safeMin = Math.max(1, minCount);
        int safeMax = Math.max(safeMin, maxCount);
        return new net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData(
                type,
                net.minecraft.util.valueproviders.UniformInt.of(safeMin, safeMax)
        );
    }

    /** Bridges removed 3-arg {@code MobSpawnSettings.SpawnerData(type, minCount, maxCount)}. */
    public static net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData createSpawnerData(
            EntityType<?> type,
            int minCount,
            int maxCount
    ) {
        return createSpawnerData(type, 1, minCount, maxCount);
    }

    /** Bridges removed {@code Registry.getHolderOrThrow(ResourceKey)} -> {@code HolderGetter.getOrThrow(ResourceKey)}. */
    public static <T> Holder.Reference<T> registryGetHolderOrThrow(Registry<T> registry, ResourceKey<T> key) {
        return registry != null && key != null ? registry.getOrThrow(key) : null;
    }

    public static <T> IntrinsicTagAppender<T> tagAppenderFor(Object provider, TagKey<T> tag) {
        return new IntrinsicTagAppender<>();
    }

    public static <T> TagAppender<T> tagAppenderForBiome(Object provider, TagKey<T> tag) {
        return new TagAppender<>();
    }

    public static MobType getMobType(net.minecraft.world.entity.LivingEntity entity) {
        return MobType.UNDEFINED;
    }

    public static boolean tryPlaceLeaf(
            net.minecraft.world.level.LevelSimulatedReader level,
            net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer.FoliageSetter setter,
            RandomSource random,
            TreeConfiguration config,
            BlockPos pos
    ) {
        if (setter != null && config != null && config.foliageProvider != null && pos != null && random != null) {
            if (level != null && !net.minecraft.world.level.levelgen.feature.TreeFeature.validTreePos(level, pos)) {
                return false;
            }
            net.minecraft.world.level.LevelAccessor la = level instanceof net.minecraft.world.level.LevelAccessor a ? a : null;
            BlockState state = config.foliageProvider.getState(la, random, pos);
            if (state != null) {
                setter.set(pos.immutable(), state);
                return true;
            }
        }
        return false;
    }

    public static void placeLeavesRow(
            net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer placer,
            net.minecraft.world.level.LevelSimulatedReader level,
            net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer.FoliageSetter setter,
            RandomSource random,
            TreeConfiguration config,
            BlockPos pos,
            int range,
            int localY,
            boolean large
    ) {
        if (pos == null) {
            return;
        }
        int extra = large ? 1 : 0;
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        for (int dx = -range; dx <= range + extra; dx++) {
            for (int dz = -range; dz <= range + extra; dz++) {
                if (placer instanceof LegacyFoliagePlacer lfp
                        && lfp.mcbridge$shouldSkipSigned(random, dx, localY, dz, range, large)) {
                    continue;
                }
                mutable.setWithOffset(pos, dx, localY, dz);
                tryPlaceLeaf(level, setter, random, config, mutable.immutable());
            }
        }
    }

    public static boolean placeLog(
            net.minecraft.world.level.levelgen.feature.trunkplacers.TrunkPlacer placer,
            net.minecraft.world.level.LevelSimulatedReader level,
            java.util.function.BiConsumer<BlockPos, BlockState> setter,
            RandomSource random,
            BlockPos pos,
            TreeConfiguration config
    ) {
        return placeLog(placer, level, setter, random, pos, config, Function.identity());
    }

    public static boolean placeLog(
            net.minecraft.world.level.levelgen.feature.trunkplacers.TrunkPlacer placer,
            net.minecraft.world.level.WorldGenLevel level,
            java.util.function.BiConsumer<BlockPos, BlockState> setter,
            RandomSource random,
            BlockPos pos,
            TreeConfiguration config
    ) {
        return placeLog(placer, (net.minecraft.world.level.LevelSimulatedReader) level, setter, random, pos, config, Function.identity());
    }

    public static boolean placeLog(
            net.minecraft.world.level.levelgen.feature.trunkplacers.TrunkPlacer placer,
            net.minecraft.world.level.LevelSimulatedReader level,
            java.util.function.BiConsumer<BlockPos, BlockState> setter,
            RandomSource random,
            BlockPos pos,
            TreeConfiguration config,
            Function<BlockState, BlockState> modifier
    ) {
        if (setter != null && config != null && config.trunkProvider != null && pos != null && random != null) {
            if (level != null && !net.minecraft.world.level.levelgen.feature.TreeFeature.validTreePos(level, pos)) {
                return false;
            }
            net.minecraft.world.level.LevelAccessor la = level instanceof net.minecraft.world.level.LevelAccessor a ? a : null;
            BlockState state = config.trunkProvider.getState(la, random, pos);
            if (state != null) {
                if (modifier != null) {
                    state = modifier.apply(state);
                }
                setter.accept(pos.immutable(), state);
                return true;
            }
        }
        return false;
    }

    public static List<FoliagePlacer.FoliageAttachment> invokePlaceTrunk(
            TrunkPlacer placer,
            WorldGenLevel level,
            BiConsumer<BlockPos, BlockState> setter,
            RandomSource random,
            int freeTreeHeight,
            BlockPos pos,
            TreeConfiguration config
    ) {
        if (placer == null) {
            return List.of();
        }
        if (level != null && config != null && config.sourceTreeFeature != null) {
            return placer.placeTrunk(level, setter, random, freeTreeHeight, pos, config.sourceTreeFeature);
        }
        if (placer instanceof LegacyTrunkPlacer ltp) {
            return ltp.placeTrunk(level, setter, random, freeTreeHeight, pos, config);
        }
        return List.of();
    }

    public static List<FoliagePlacer.FoliageAttachment> invokePlaceTrunk(
            TrunkPlacer placer,
            net.minecraft.world.level.LevelSimulatedReader level,
            BiConsumer<BlockPos, BlockState> setter,
            RandomSource random,
            int freeTreeHeight,
            BlockPos pos,
            TreeConfiguration config
    ) {
        if (placer == null) {
            return List.of();
        }
        if (level instanceof WorldGenLevel wgl && config != null && config.sourceTreeFeature != null) {
            return placer.placeTrunk(wgl, setter, random, freeTreeHeight, pos, config.sourceTreeFeature);
        }
        if (placer instanceof LegacyTrunkPlacer ltp) {
            return ltp.placeTrunk(level, setter, random, freeTreeHeight, pos, config);
        }
        return List.of();
    }

    public static abstract class LegacyFoliagePlacer extends FoliagePlacer {
        protected LegacyFoliagePlacer(
                net.minecraft.util.valueproviders.IntProvider radius,
                net.minecraft.util.valueproviders.IntProvider offset
        ) {
            super(radius, offset);
        }

        @Override
        protected void createFoliage(
                WorldGenLevel level,
                FoliageSetter setter,
                RandomSource random,
                net.minecraft.world.level.levelgen.feature.TreeFeature tree,
                int maxFreeTreeHeight,
                FoliageAttachment attachment,
                int foliageHeight,
                int foliageRadius,
                int offset
        ) {
            TreeConfiguration cfg = TreeConfiguration.fromTreeFeature(tree);
            this.createFoliage(level, setter, random, cfg, maxFreeTreeHeight, attachment, foliageHeight, foliageRadius, offset);
        }

        protected void createFoliage(
                WorldGenLevel level,
                FoliageSetter setter,
                RandomSource random,
                TreeConfiguration config,
                int maxFreeTreeHeight,
                FoliageAttachment attachment,
                int foliageHeight,
                int foliageRadius,
                int offset
        ) {
            this.createFoliage(
                    (net.minecraft.world.level.LevelSimulatedReader) level,
                    setter,
                    random,
                    config,
                    maxFreeTreeHeight,
                    attachment,
                    foliageHeight,
                    foliageRadius,
                    offset
            );
        }

        protected void createFoliage(
                net.minecraft.world.level.LevelSimulatedReader level,
                FoliageSetter setter,
                RandomSource random,
                TreeConfiguration config,
                int maxFreeTreeHeight,
                FoliageAttachment attachment,
                int foliageHeight,
                int foliageRadius,
                int offset
        ) {
        }

        @Override
        public int foliageHeight(
                RandomSource random,
                int height,
                net.minecraft.world.level.levelgen.feature.TreeFeature tree
        ) {
            return this.foliageHeight(random, height, TreeConfiguration.fromTreeFeature(tree));
        }

        public int foliageHeight(RandomSource random, int height, TreeConfiguration config) {
            return 3;
        }

        public void createFoliage(
                WorldGenLevel level,
                FoliageSetter setter,
                RandomSource random,
                TreeConfiguration config,
                int maxFreeTreeHeight,
                FoliageAttachment attachment,
                int foliageHeight,
                int foliageRadius
        ) {
            int sampledOffset = this.offset != null && random != null ? this.offset.sample(random) : 0;
            this.createFoliage(
                    level,
                    setter,
                    random,
                    config,
                    maxFreeTreeHeight,
                    attachment,
                    foliageHeight,
                    foliageRadius,
                    sampledOffset
            );
        }

        public void createFoliage(
                net.minecraft.world.level.LevelSimulatedReader level,
                FoliageSetter setter,
                RandomSource random,
                TreeConfiguration config,
                int maxFreeTreeHeight,
                FoliageAttachment attachment,
                int foliageHeight,
                int foliageRadius
        ) {
            int sampledOffset = this.offset != null && random != null ? this.offset.sample(random) : 0;
            this.createFoliage(
                    level,
                    setter,
                    random,
                    config,
                    maxFreeTreeHeight,
                    attachment,
                    foliageHeight,
                    foliageRadius,
                    sampledOffset
            );
        }

        boolean mcbridge$shouldSkipSigned(
                RandomSource random,
                int localX,
                int localY,
                int localZ,
                int range,
                boolean large
        ) {
            return this.shouldSkipLocationSigned(random, localX, localY, localZ, range, large);
        }
    }

    public static abstract class LegacyTrunkPlacer extends TrunkPlacer {
        protected LegacyTrunkPlacer(int baseHeight, int heightRandA, int heightRandB) {
            super(baseHeight, heightRandA, heightRandB);
        }

        @Override
        public List<FoliagePlacer.FoliageAttachment> placeTrunk(
                WorldGenLevel level,
                BiConsumer<BlockPos, BlockState> setter,
                RandomSource random,
                int freeTreeHeight,
                BlockPos pos,
                net.minecraft.world.level.levelgen.feature.TreeFeature tree
        ) {
            TreeConfiguration cfg = TreeConfiguration.fromTreeFeature(tree);
            return this.placeTrunk(level, setter, random, freeTreeHeight, pos, cfg);
        }

        public List<FoliagePlacer.FoliageAttachment> placeTrunk(
                WorldGenLevel level,
                BiConsumer<BlockPos, BlockState> setter,
                RandomSource random,
                int freeTreeHeight,
                BlockPos pos,
                TreeConfiguration config
        ) {
            return this.placeTrunk(
                    (net.minecraft.world.level.LevelSimulatedReader) level,
                    setter,
                    random,
                    freeTreeHeight,
                    pos,
                    config
            );
        }

        public List<FoliagePlacer.FoliageAttachment> placeTrunk(
                net.minecraft.world.level.LevelSimulatedReader level,
                BiConsumer<BlockPos, BlockState> setter,
                RandomSource random,
                int freeTreeHeight,
                BlockPos pos,
                TreeConfiguration config
        ) {
            return List.of();
        }
    }

    public static abstract class LegacyRootPlacer extends RootPlacer {
        protected LegacyRootPlacer(
                net.minecraft.util.valueproviders.IntProvider trunkOffsetY,
                Holder<BlockStateProvider> rootProvider,
                Optional<net.minecraft.world.level.levelgen.feature.rootplacers.AboveRootPlacement> aboveRootPlacement
        ) {
            super(trunkOffsetY, rootProvider, aboveRootPlacement);
        }

        protected LegacyRootPlacer(
                net.minecraft.util.valueproviders.IntProvider trunkOffsetY,
                BlockStateProvider rootProvider,
                Optional<net.minecraft.world.level.levelgen.feature.rootplacers.AboveRootPlacement> aboveRootPlacement
        ) {
            super(
                    trunkOffsetY,
                    rootProvider != null ? Holder.direct(rootProvider) : BlockStateProvider.holderOf(Blocks.OAK_LOG),
                    aboveRootPlacement
            );
        }

        @Override
        public boolean placeRoots(
                WorldGenLevel level,
                BiConsumer<BlockPos, BlockState> setter,
                RandomSource random,
                BlockPos pos,
                BlockPos trunkOrigin,
                net.minecraft.world.level.levelgen.feature.TreeFeature tree
        ) {
            TreeConfiguration cfg = TreeConfiguration.fromTreeFeature(tree);
            return this.placeRoots(level, setter, random, pos, trunkOrigin, cfg);
        }

        public boolean placeRoots(
                WorldGenLevel level,
                BiConsumer<BlockPos, BlockState> setter,
                RandomSource random,
                BlockPos pos,
                BlockPos trunkOrigin,
                TreeConfiguration config
        ) {
            return this.placeRoots(
                    (net.minecraft.world.level.LevelSimulatedReader) level,
                    setter,
                    random,
                    pos,
                    trunkOrigin,
                    config
            );
        }

        public boolean placeRoots(
                net.minecraft.world.level.LevelSimulatedReader level,
                BiConsumer<BlockPos, BlockState> setter,
                RandomSource random,
                BlockPos pos,
                BlockPos trunkOrigin,
                TreeConfiguration config
        ) {
            return false;
        }
    }

    public static void setDirtAt(
            net.minecraft.world.level.LevelSimulatedReader level,
            java.util.function.BiConsumer<BlockPos, BlockState> setter,
            RandomSource random,
            BlockPos pos,
            TreeConfiguration config
    ) {
        if (setter != null && pos != null) {
            net.minecraft.world.level.LevelAccessor la = level instanceof net.minecraft.world.level.LevelAccessor a ? a : null;
            BlockState state = config != null && config.dirtProvider != null && random != null
                    ? config.dirtProvider.getState(la, random, pos)
                    : Blocks.DIRT.defaultBlockState();
            if (state != null) {
                setter.accept(pos, state);
            }
        }
    }

    /** Superclass adapter restoring legacy {@code CustomRecipe(Identifier, CraftingBookCategory)} constructors. */
    public static abstract class LegacyCustomRecipe extends net.minecraft.world.item.crafting.CustomRecipe {
        private final Identifier legacyId;
        private final net.minecraft.world.item.crafting.CraftingBookCategory legacyCategory;

        public LegacyCustomRecipe() {
            this(null, net.minecraft.world.item.crafting.CraftingBookCategory.MISC);
        }

        public LegacyCustomRecipe(net.minecraft.world.item.crafting.CraftingBookCategory category) {
            this(null, category);
        }

        public LegacyCustomRecipe(Identifier id, net.minecraft.world.item.crafting.CraftingBookCategory category) {
            super();
            this.legacyId = id;
            this.legacyCategory = category != null
                    ? category
                    : net.minecraft.world.item.crafting.CraftingBookCategory.MISC;
        }

        public Identifier getId() {
            return legacyId;
        }

        @Override
        public net.minecraft.world.item.crafting.CraftingBookCategory category() {
            return legacyCategory;
        }

        @Override
        public boolean matches(
                net.minecraft.world.item.crafting.CraftingInput input,
                net.minecraft.world.level.Level level
        ) {
            return false;
        }

        @Override
        public ItemStack assemble(net.minecraft.world.item.crafting.CraftingInput input) {
            return ItemStack.EMPTY;
        }
    }

    public static net.minecraft.server.packs.metadata.pack.PackMetadataSection createPackMetadataSection(
            Component description,
            int packFormat
    ) {
        net.minecraft.server.packs.metadata.pack.PackFormat fmt =
                net.minecraft.server.packs.metadata.pack.PackFormat.of(Math.max(1, packFormat));
        return new net.minecraft.server.packs.metadata.pack.PackMetadataSection(
                description != null ? description : Component.empty(),
                new net.minecraft.util.InclusiveRange<>(fmt)
        );
    }

    public static net.minecraft.server.packs.metadata.pack.PackMetadataSection createPackMetadataSection(
            Component description,
            int packFormat,
            java.util.Map<?, ?> supportedFormats
    ) {
        return createPackMetadataSection(description, packFormat);
    }

    public static <T> T holderGet(Holder<T> holder) {
        return holder != null ? holder.value() : null;
    }

    public static <T> Stream<TagKey<T>> holderGetTagKeys(Holder<T> holder) {
        return holder != null ? holder.tags() : Stream.empty();
    }

    public static <T> Optional<Holder.Reference<T>> registryGetHolderById(Registry<T> reg, int id) {
        return reg != null ? reg.get(id) : Optional.empty();
    }

    public static <T> Optional<net.minecraft.core.HolderSet.Named<T>> registryGetTag(Registry<T> reg, TagKey<T> tag) {
        return reg != null && tag != null ? reg.get(tag) : Optional.empty();
    }

    public static <T> Stream<Holder.Reference<T>> registryHolders(Registry<T> reg) {
        return reg != null ? reg.listElements() : Stream.empty();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean registryContainsValue(Registry<?> reg, Object val) {
        return reg != null && val != null && ((Registry) reg).getKey(val) != null;
    }

    public static void registryAddAlias(Registry<?> reg, Identifier from, Identifier to) {
    }

    public static void mappedRegistryUnfreeze(net.minecraft.core.MappedRegistry<?> reg, boolean unfreeze) {
        if (reg == null) {
            return;
        }
        try {
            java.lang.reflect.Field f = net.minecraft.core.MappedRegistry.class.getDeclaredField("frozen");
            f.setAccessible(true);
            f.setBoolean(reg, !unfreeze);
        } catch (Throwable ignored) {
        }
    }

    public static boolean canEntityDestroyBlock(
            BlockState state,
            net.minecraft.world.level.BlockGetter level,
            BlockPos pos,
            net.minecraft.world.entity.Entity entity
    ) {
        return state != null && level != null && pos != null && state.getDestroySpeed(level, pos) >= 0.0F;
    }

    public static boolean canEntityDestroyBlock(
            net.minecraft.world.level.block.Block block,
            BlockState state,
            net.minecraft.world.level.BlockGetter level,
            BlockPos pos,
            net.minecraft.world.entity.Entity entity
    ) {
        return canEntityDestroyBlock(state, level, pos, entity);
    }

    public static net.minecraft.world.level.biome.MobSpawnSettings.Builder addBiomeSpawn(
            net.minecraft.world.level.biome.MobSpawnSettings.Builder builder,
            net.minecraft.world.entity.MobCategory category,
            net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData data
    ) {
        if (builder != null && category != null && data != null) {
            builder.addSpawn(data.type(), category, 10, data.count());
        }
        return builder;
    }

    public static void noopLoadAllItems(
            net.minecraft.nbt.CompoundTag tag,
            net.minecraft.core.NonNullList<ItemStack> items
    ) {
    }

    public static void noopBlockEntityLoad(
            net.minecraft.world.level.block.entity.BlockEntity be,
            net.minecraft.nbt.CompoundTag tag
    ) {
    }

    public static void noopBlockEntitySaveAdditional(
            net.minecraft.world.level.block.entity.BlockEntity be,
            net.minecraft.nbt.CompoundTag tag
    ) {
    }

    public static LootDataManager getServerLootData(net.minecraft.server.MinecraftServer server) {
        return new LootDataManager();
    }

    public static ItemStack itemStackOfTag(net.minecraft.nbt.CompoundTag tag) {
        return ItemStack.EMPTY;
    }

    public static final TagKey<Item> ITEM_TAG_FLOWERS = net.minecraft.tags.ItemTags.BEE_FOOD;

    public static net.minecraft.nbt.CompoundTag saveAllContainerItems(
            net.minecraft.nbt.CompoundTag tag,
            net.minecraft.core.NonNullList<ItemStack> items
    ) {
        return tag != null ? tag : new net.minecraft.nbt.CompoundTag();
    }

    public static net.minecraft.world.level.block.SoundType getBlockSoundType(
            Block block,
            BlockState state,
            net.minecraft.world.level.LevelReader level,
            BlockPos pos,
            net.minecraft.world.entity.Entity entity
    ) {
        return state != null ? state.getSoundType() : net.minecraft.world.level.block.SoundType.STONE;
    }

    public static boolean isBlockStateLadder(
            BlockState state,
            net.minecraft.world.level.LevelReader level,
            BlockPos pos,
            net.minecraft.world.entity.LivingEntity entity
    ) {
        return state != null && state.is(net.minecraft.tags.BlockTags.CLIMBABLE);
    }

    public static net.minecraft.util.TriState canBlockStateSustainPlant(
            BlockState state,
            net.minecraft.world.level.BlockGetter level,
            BlockPos pos,
            net.minecraft.core.Direction facing,
            BlockState plant
    ) {
        return net.minecraft.util.TriState.DEFAULT;
    }

    public static boolean isTriStateFalse(net.minecraft.util.TriState ts) {
        return ts == net.minecraft.util.TriState.FALSE;
    }

    public static boolean isTriStateTrue(net.minecraft.util.TriState ts) {
        return ts == net.minecraft.util.TriState.TRUE;
    }

    public static boolean isTriStateDefault(net.minecraft.util.TriState ts) {
        return ts == null || ts == net.minecraft.util.TriState.DEFAULT;
    }

    public static void legacyPlayerDestroy(
            Block block,
            Level level,
            net.minecraft.world.entity.player.Player player,
            BlockPos pos,
            BlockState state,
            net.minecraft.world.level.block.entity.BlockEntity be,
            ItemStack tool
    ) {
        if (block != null
                && level instanceof net.minecraft.server.level.ServerLevel sl
                && player instanceof net.minecraft.server.level.ServerPlayer sp) {
            block.playerDestroy(sl, sp, pos, state, be, tool);
        }
    }

    public static boolean legacyOnDestroyedByPlayer(
            Block block,
            BlockState state,
            Level level,
            BlockPos pos,
            net.minecraft.world.entity.player.Player player,
            ItemStack tool,
            boolean willHarvest,
            net.minecraft.world.level.material.FluidState fluid
    ) {
        return level != null && pos != null && level.removeBlock(pos, false);
    }

    public static void legacyBlockOnRemove(
            Block block,
            BlockState state,
            Level level,
            BlockPos pos,
            BlockState newState,
            boolean movedByPiston
    ) {
        if (level != null && pos != null && state != null && newState != null && !state.is(newState.getBlock())) {
            level.removeBlockEntity(pos);
        }
    }

    public static BlockState legacyUpdateShape(
            Block block,
            BlockState state,
            net.minecraft.core.Direction dir,
            BlockState neighborState,
            net.minecraft.world.level.LevelAccessor level,
            BlockPos pos,
            BlockPos neighborPos
    ) {
        return state;
    }

    public static boolean legacyIsValidBonemealTarget(
            net.minecraft.world.level.block.BonemealableBlock block,
            net.minecraft.world.level.LevelReader level,
            BlockPos pos,
            BlockState state,
            boolean isClient
    ) {
        return block != null && block.isValidBonemealTarget(level, pos, state, net.minecraft.world.level.block.BonemealSource.MOB);
    }

    public static void legacyPerformBonemeal(
            net.minecraft.world.level.block.BonemealableBlock block,
            net.minecraft.server.level.ServerLevel level,
            RandomSource rand,
            BlockPos pos,
            BlockState state
    ) {
        if (block != null) {
            block.performBonemeal(level, rand, pos, state, net.minecraft.world.level.block.BonemealSource.MOB);
        }
    }

    public static net.minecraft.world.level.pathfinder.PathType getWalkNodePathTypeStatic(
            net.minecraft.world.level.BlockGetter level,
            BlockPos.MutableBlockPos pos
    ) {
        if (level instanceof net.minecraft.world.level.CollisionGetter cg && pos != null) {
            return new net.minecraft.world.level.pathfinder.PathfindingContext(cg, null)
                    .getPathTypeFromState(pos.getX(), pos.getY(), pos.getZ());
        }
        return net.minecraft.world.level.pathfinder.PathType.OPEN;
    }

    public static net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket createBlockEntityDataPacket(
            net.minecraft.world.level.block.entity.BlockEntity be,
            Function<net.minecraft.world.level.block.entity.BlockEntity, net.minecraft.nbt.CompoundTag> tagGetter
    ) {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(
                be,
                (b, reg) -> tagGetter != null ? tagGetter.apply(b) : new net.minecraft.nbt.CompoundTag()
        );
    }

    public static final class DensityBridgeRuntime {
        private DensityBridgeRuntime() {}

        static final ThreadLocal<net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CompileContext> ACTIVE_COMPILE_CONTEXT =
                new ThreadLocal<>();
        static final ThreadLocal<net.minecraft.world.level.levelgen.densityfunction.SamplerContext> ACTIVE_SAMPLER_CONTEXT =
                new ThreadLocal<>();
        private static final java.util.Map<
                net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CompileContext,
                java.util.concurrent.ConcurrentHashMap<
                        net.minecraft.world.level.levelgen.densityfunction.DensityFunction,
                        net.minecraft.world.level.levelgen.densityfunction.DensitySampler
                >
        > SAMPLER_CACHE = Collections.synchronizedMap(new java.util.WeakHashMap<>());

        static final net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CompileContext FALLBACK_COMPILE_CONTEXT =
                new net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CompileContext() {
                    @Override
                    public net.minecraft.world.level.levelgen.synth.Noise createNoiseSampler(
                            Holder<net.minecraft.world.level.levelgen.synth.NormalNoise> noise
                    ) {
                        var rng = new net.minecraft.world.level.levelgen.XoroshiroRandomSource(0L);
                        if (noise != null && noise.isBound()) {
                            return noise.value().create(rng);
                        }
                        return NormalNoise.createParity(0, 1.0D).create(rng);
                    }

                    @Override
                    public RandomSource createRandom(Identifier id) {
                        long seed = id != null ? id.toString().hashCode() : 0L;
                        return new net.minecraft.world.level.levelgen.XoroshiroRandomSource(seed);
                    }

                    @Override
                    public RandomSource createEndIslandRandom() {
                        return new net.minecraft.world.level.levelgen.XoroshiroRandomSource(0L);
                    }
                };

        static net.minecraft.world.level.levelgen.densityfunction.DensitySampler getOrCompileSampler(
                net.minecraft.world.level.levelgen.densityfunction.DensityFunction df
        ) {
            net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CompileContext ctx = ACTIVE_COMPILE_CONTEXT.get();
            if (ctx == null) {
                ctx = FALLBACK_COMPILE_CONTEXT;
            }
            java.util.concurrent.ConcurrentHashMap<
                    net.minecraft.world.level.levelgen.densityfunction.DensityFunction,
                    net.minecraft.world.level.levelgen.densityfunction.DensitySampler
            > perCtx = SAMPLER_CACHE.get(ctx);
            if (perCtx == null) {
                synchronized (SAMPLER_CACHE) {
                    perCtx = SAMPLER_CACHE.computeIfAbsent(ctx, k -> new java.util.concurrent.ConcurrentHashMap<>());
                }
            }
            final net.minecraft.world.level.levelgen.densityfunction.DensityFunction.CompileContext compileCtx = ctx;
            return perCtx.computeIfAbsent(df, f -> f.compileSampler(compileCtx));
        }

        static final class ChildRewritingVisitor implements DensityVisitor {
            private final net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule rule;

            ChildRewritingVisitor(net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule rule) {
                this.rule = rule;
            }

            @Override
            public Object apply(Object df) {
                return df;
            }

            net.minecraft.world.level.levelgen.densityfunction.DensityFunction rewriteChild(
                    net.minecraft.world.level.levelgen.densityfunction.DensityFunction child
            ) {
                if (child == null) {
                    return null;
                }
                net.minecraft.world.level.levelgen.densityfunction.DensityFunction step1 = rule.rewrite(child);
                net.minecraft.world.level.levelgen.densityfunction.DensityFunction target = step1 != null ? step1 : child;
                net.minecraft.world.level.levelgen.densityfunction.DensityFunction step2 = target.rewriteChildren(rule);
                net.minecraft.world.level.levelgen.densityfunction.DensityFunction next = step2 != null ? step2 : target;
                net.minecraft.world.level.levelgen.densityfunction.DensityFunction step3 = rule.rewrite(next);
                return step3 != null ? step3 : next;
            }
        }
    }

    public static double computeDensityFunction(
            net.minecraft.world.level.levelgen.densityfunction.DensityFunction df,
            FunctionContext ctx
    ) {
        if (df == null || ctx == null) {
            return 0.0D;
        }
        if (df instanceof SimpleDensityFunctionShim s) {
            return s.compute(ctx);
        }
        if (df instanceof net.minecraft.world.level.levelgen.densityfunction.generator.ConstantFunction cf) {
            return (double) cf.value();
        }
        if (df instanceof net.minecraft.world.level.levelgen.densityfunction.DensityFunctions.HolderHolder hh) {
            if (hh.function() != null && hh.function().isBound()) {
                return computeDensityFunction(hh.function().value(), ctx);
            }
            return 0.0D;
        }
        net.minecraft.world.level.levelgen.densityfunction.DensitySampler sampler =
                DensityBridgeRuntime.getOrCompileSampler(df);
        net.minecraft.world.level.levelgen.densityfunction.SamplerContext sc =
                DensityBridgeRuntime.ACTIVE_SAMPLER_CONTEXT.get();
        if (sc == null) {
            sc = net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED;
        }
        return (double) sampler.sampleValue(sc, ctx.blockX(), ctx.blockY(), ctx.blockZ());
    }

    public static net.minecraft.world.level.levelgen.densityfunction.DensityFunction clampDensityFunction(
            net.minecraft.world.level.levelgen.densityfunction.DensityFunction df,
            double min,
            double max
    ) {
        if (df == null) {
            return null;
        }
        return df.clamp((float) min, (float) max);
    }

    private static final java.util.concurrent.atomic.AtomicInteger RELOAD_LISTENER_SEQ =
            new java.util.concurrent.atomic.AtomicInteger();

    public static java.util.Map<Identifier, net.minecraft.server.packs.resources.Resource> listResources(
            net.minecraft.server.packs.resources.ResourceManager manager,
            String path,
            java.util.function.Predicate<Identifier> filter
    ) {
        if (manager == null) {
            return java.util.Map.of();
        }
        return manager.listResources(path, id -> filter == null || filter.test(id));
    }

    public static java.util.Map<Identifier, java.util.List<net.minecraft.server.packs.resources.Resource>> listResourceStacks(
            net.minecraft.server.packs.resources.ResourceManager manager,
            String path,
            java.util.function.Predicate<Identifier> filter
    ) {
        if (manager == null) {
            return java.util.Map.of();
        }
        return manager.listResourceStacks(path, id -> filter == null || filter.test(id));
    }

    private static final java.util.Set<String> LOGGED_RELOAD_WARNINGS =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static void logOnceReloadWarning(Object listener, Throwable t) {
        Throwable root = t;
        while ((root instanceof java.util.concurrent.CompletionException
                || root instanceof java.lang.reflect.InvocationTargetException)
                && root.getCause() != null) {
            root = root.getCause();
        }
        String listenerName = listener != null ? listener.getClass().getName() : "unknown";
        String errKey = listenerName + ":" + root.getClass().getName() + ":" + root.getMessage();
        if (LOGGED_RELOAD_WARNINGS.add(errKey)) {
            org.slf4j.LoggerFactory.getLogger("mc_bridge/Reload")
                    .warn("Reload listener {} failed cleanly (isolated): {}", listenerName, root.toString());
        }
    }

    public static final class TrackingPreparationBarrier
            implements net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier {
        private final net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier delegate;
        private final java.util.concurrent.atomic.AtomicBoolean called;

        public TrackingPreparationBarrier(
                net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier delegate,
                java.util.concurrent.atomic.AtomicBoolean called
        ) {
            this.delegate = delegate;
            this.called = called;
        }

        @Override
        public <T> CompletableFuture<T> wait(T backgroundResult) {
            called.set(true);
            return delegate.wait(backgroundResult);
        }
    }

    public static CompletableFuture<Void> guardReloadFuture(
            CompletableFuture<Void> rawFuture,
            Object listener,
            net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier realBarrier,
            java.util.concurrent.atomic.AtomicBoolean barrierCalled
    ) {
        if (rawFuture == null) {
            if (barrierCalled.compareAndSet(false, true)) {
                return realBarrier.wait(net.minecraft.util.Unit.INSTANCE).thenAccept(_ -> {});
            }
            return CompletableFuture.completedFuture(null);
        }
        return rawFuture.handle((ignored, ex) -> {
            if (ex != null) {
                logOnceReloadWarning(listener, ex);
            }
            return ex;
        }).thenCompose(ex -> {
            if (ex != null && barrierCalled.compareAndSet(false, true)) {
                return realBarrier.wait(net.minecraft.util.Unit.INSTANCE).thenAccept(_ -> {});
            }
            return CompletableFuture.completedFuture(null);
        });
    }

    public static net.minecraft.server.packs.resources.PreparableReloadListener adaptReloadListener(Object listener) {
        if (listener == null) {
            return null;
        }
        if (listener instanceof net.minecraft.server.packs.resources.ResourceManagerReloadListener rmrl) {
            boolean overridesModernReload = false;
            try {
                java.lang.reflect.Method m = listener.getClass().getMethod(
                        "reload",
                        net.minecraft.server.packs.resources.PreparableReloadListener.SharedState.class,
                        java.util.concurrent.Executor.class,
                        net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier.class,
                        java.util.concurrent.Executor.class
                );
                overridesModernReload = m.getDeclaringClass() != net.minecraft.server.packs.resources.ResourceManagerReloadListener.class
                        && !java.lang.reflect.Modifier.isAbstract(m.getModifiers());
            } catch (Throwable ignored) {
            }
            if (!overridesModernReload && findLegacySixArgReloadMethod(listener.getClass()) == null) {
                return (sharedState, bgExec, barrier, gameExec) -> barrier.wait(net.minecraft.util.Unit.INSTANCE).thenRunAsync(() -> {
                    try {
                        rmrl.onResourceManagerReload(sharedState.resourceManager());
                    } catch (Throwable t) {
                        logOnceReloadWarning(listener, t);
                    }
                }, gameExec);
            }
        }
        if (listener instanceof net.minecraft.server.packs.resources.PreparableReloadListener prl) {
            try {
                java.lang.reflect.Method modernReload = listener.getClass().getMethod(
                        "reload",
                        net.minecraft.server.packs.resources.PreparableReloadListener.SharedState.class,
                        java.util.concurrent.Executor.class,
                        net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier.class,
                        java.util.concurrent.Executor.class
                );
                if (!java.lang.reflect.Modifier.isAbstract(modernReload.getModifiers())) {
                    return new net.minecraft.server.packs.resources.PreparableReloadListener() {
                        @Override
                        public void prepareSharedState(SharedState sharedState) {
                            try {
                                prl.prepareSharedState(sharedState);
                            } catch (Throwable t) {
                                logOnceReloadWarning(listener, t);
                            }
                        }

                        @Override
                        public CompletableFuture<Void> reload(
                                SharedState sharedState,
                                java.util.concurrent.Executor bgExec,
                                PreparationBarrier barrier,
                                java.util.concurrent.Executor gameExec
                        ) {
                            java.util.concurrent.atomic.AtomicBoolean barrierCalled =
                                    new java.util.concurrent.atomic.AtomicBoolean(false);
                            TrackingPreparationBarrier tracked = new TrackingPreparationBarrier(barrier, barrierCalled);
                            try {
                                CompletableFuture<Void> fut = prl.reload(sharedState, bgExec, tracked, gameExec);
                                return guardReloadFuture(fut, listener, barrier, barrierCalled);
                            } catch (Throwable t) {
                                logOnceReloadWarning(listener, t);
                                return guardReloadFuture(null, listener, barrier, barrierCalled);
                            }
                        }
                    };
                }
            } catch (Throwable ignored) {
            }
        }
        java.lang.reflect.Method legacyReload = findLegacySixArgReloadMethod(listener.getClass());
        if (legacyReload != null) {
            legacyReload.setAccessible(true);
            return (sharedState, bgExec, barrier, gameExec) -> {
                java.util.concurrent.atomic.AtomicBoolean barrierCalled =
                        new java.util.concurrent.atomic.AtomicBoolean(false);
                TrackingPreparationBarrier tracked = new TrackingPreparationBarrier(barrier, barrierCalled);
                try {
                    Object res = legacyReload.invoke(
                            listener,
                            tracked,
                            sharedState.resourceManager(),
                            net.minecraft.util.profiling.InactiveProfiler.INSTANCE,
                            net.minecraft.util.profiling.InactiveProfiler.INSTANCE,
                            bgExec,
                            gameExec
                    );
                    if (res instanceof CompletableFuture<?> cf) {
                        @SuppressWarnings("unchecked")
                        CompletableFuture<Void> voidFuture = (CompletableFuture<Void>) cf;
                        return guardReloadFuture(voidFuture, listener, barrier, barrierCalled);
                    }
                    return guardReloadFuture(null, listener, barrier, barrierCalled);
                } catch (Throwable t) {
                    logOnceReloadWarning(listener, t);
                    return guardReloadFuture(null, listener, barrier, barrierCalled);
                }
            };
        }
        if (listener instanceof net.minecraft.server.packs.resources.ResourceManagerReloadListener rmrl) {
            return (sharedState, bgExec, barrier, gameExec) -> barrier.wait(net.minecraft.util.Unit.INSTANCE).thenRunAsync(() -> {
                try {
                    rmrl.onResourceManagerReload(sharedState.resourceManager());
                } catch (Throwable t) {
                    logOnceReloadWarning(listener, t);
                }
            }, gameExec);
        }
        return null;
    }

    private static java.lang.reflect.Method findLegacySixArgReloadMethod(Class<?> cls) {
        for (Class<?> cur = cls; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                if ("reload".equals(m.getName()) && m.getParameterCount() == 6 && !m.isBridge()) {
                    return m;
                }
            }
        }
        return null;
    }

    public static void registerFabricReloadListener(
            net.minecraft.server.packs.PackType packType,
            Identifier explicitId,
            Object listener
    ) {
        if (packType == null || listener == null) {
            return;
        }
        net.minecraft.server.packs.resources.PreparableReloadListener adapted = adaptReloadListener(listener);
        if (adapted == null) {
            return;
        }
        Identifier id = explicitId;
        if (id == null) {
            String rawName = listener.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
            if (rawName.isEmpty()) {
                rawName = "listener";
            }
            id = Identifier.fromNamespaceAndPath("mc_bridge", "reload_" + RELOAD_LISTENER_SEQ.incrementAndGet() + "_" + rawName);
        }
        try {
            net.fabricmc.fabric.api.resource.v1.ResourceLoader.get(packType).registerReloadListener(id, adapted);
        } catch (Throwable ignored) {
        }
    }

    public static net.minecraft.world.level.levelgen.structure.Structure.StructureSettings getModifiedStructureSettings(
            net.minecraft.world.level.levelgen.structure.Structure structure
    ) {
        return structure instanceof io.github.mcbridge.mixin.StructureAccessor acc
                ? acc.mcbridge$getSettings()
                : null;
    }

    public static final class LegacyBiomeKeyCondition
            implements net.minecraft.world.level.levelgen.material.condition.MaterialCondition {
        private final Set<ResourceKey<Biome>> keys;

        public LegacyBiomeKeyCondition(Set<ResourceKey<Biome>> keys) {
            this.keys = keys != null ? Set.copyOf(keys) : Set.of();
        }

        private boolean matchesHolder(Holder<Biome> holder) {
            return holder != null && holder.unwrapKey().map(keys::contains).orElse(false);
        }

        @Override
        public net.minecraft.world.level.levelgen.material.condition.ConditionEvaluator compile(
                net.minecraft.world.level.levelgen.material.MaterialRuleContext ctx
        ) {
            if (keys.isEmpty()) {
                return () -> false;
            }
            Set<Holder<Biome>> possible = ctx != null ? ctx.possibleBiomes() : null;
            if (possible != null) {
                boolean anyMatch = false;
                for (Holder<Biome> candidate : possible) {
                    if (matchesHolder(candidate)) {
                        anyMatch = true;
                        break;
                    }
                }
                if (!anyMatch) {
                    return () -> false;
                }
            }
            return new net.minecraft.world.level.levelgen.material.MaterialRuleContext.LazyYCondition(ctx) {
                @Override
                protected boolean compute() {
                    return matchesHolder(this.context.getBiome());
                }
            };
        }

        @Override
        public MapCodec<? extends net.minecraft.world.level.levelgen.material.condition.MaterialCondition> codec() {
            return MapCodec.unit(this);
        }
    }

    @SafeVarargs
    public static net.minecraft.world.level.levelgen.material.condition.MaterialCondition materialIsBiome(
            ResourceKey<Biome>... biomes
    ) {
        if (biomes == null || biomes.length == 0) {
            return new LegacyBiomeKeyCondition(Set.of());
        }
        Set<ResourceKey<Biome>> keySet = new java.util.HashSet<>(biomes.length);
        for (ResourceKey<Biome> key : biomes) {
            if (key != null) {
                keySet.add(key);
            }
        }
        return new LegacyBiomeKeyCondition(keySet);
    }

    // ===================== v66: LEGACY ENTITY NBT PERSISTENCE =====================

    private static final java.util.concurrent.ConcurrentHashMap<Class<?>, Optional<java.lang.reflect.Method>>
            LEGACY_ENTITY_SAVE_METHODS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<Class<?>, Optional<java.lang.reflect.Method>>
            LEGACY_ENTITY_LOAD_METHODS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<String> LOGGED_ENTITY_NBT_WARNINGS =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<java.util.IdentityHashMap<Entity, Boolean>> LEGACY_ENTITY_NBT_GUARD =
            ThreadLocal.withInitial(java.util.IdentityHashMap::new);

    public static Optional<java.lang.reflect.Method> findLegacyEntityNbtMethod(Class<?> cls, String methodName) {
        if (cls == null || methodName == null) {
            return Optional.empty();
        }
        for (Class<?> cur = cls; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            String name = cur.getName();
            if (name.startsWith("net.minecraft.")
                    || name.startsWith("io.github.mcbridge.shim.")
                    || name.startsWith("io.github.mcbridge.mixin.")) {
                continue;
            }
            try {
                java.lang.reflect.Method m = cur.getDeclaredMethod(methodName, CompoundTag.class);
                int mods = m.getModifiers();
                if (!m.isBridge()
                        && !java.lang.reflect.Modifier.isAbstract(mods)
                        && !java.lang.reflect.Modifier.isStatic(mods)) {
                    m.setAccessible(true);
                    return Optional.of(m);
                }
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable ignored) {
            }
        }
        return Optional.empty();
    }

    private static void logOnceEntityNbtWarning(Class<?> entityClass, String op, Throwable t) {
        Throwable root = t instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null
                ? ite.getCause()
                : t;
        String key = entityClass.getName() + ":" + op + ":" + root.getClass().getName();
        if (LOGGED_ENTITY_NBT_WARNINGS.add(key)) {
            org.slf4j.LoggerFactory.getLogger("mc_bridge/EntityNbt")
                    .warn("Legacy entity {} {} failed cleanly: {}", entityClass.getName(), op, root.toString());
        }
    }

    public static void saveLegacyEntityAdditionalData(
            Entity entity,
            net.minecraft.world.level.storage.ValueOutput output
    ) {
        if (entity == null || output == null) {
            return;
        }
        java.lang.reflect.Method m = LEGACY_ENTITY_SAVE_METHODS
                .computeIfAbsent(entity.getClass(), c -> findLegacyEntityNbtMethod(c, "addAdditionalSaveData"))
                .orElse(null);
        if (m == null) {
            return;
        }
        java.util.IdentityHashMap<Entity, Boolean> guard = LEGACY_ENTITY_NBT_GUARD.get();
        if (guard.containsKey(entity)) {
            return;
        }
        guard.put(entity, Boolean.TRUE);
        try {
            CompoundTag tag = new CompoundTag();
            m.invoke(entity, tag);
            if (!tag.isEmpty()) {
                output.store("mcbridge_legacy_nbt", CompoundTag.CODEC, tag);
            }
        } catch (Throwable t) {
            logOnceEntityNbtWarning(entity.getClass(), "save", t);
        } finally {
            guard.remove(entity);
        }
    }

    public static void loadLegacyEntityAdditionalData(
            Entity entity,
            net.minecraft.world.level.storage.ValueInput input
    ) {
        if (entity == null || input == null) {
            return;
        }
        java.lang.reflect.Method m = LEGACY_ENTITY_LOAD_METHODS
                .computeIfAbsent(entity.getClass(), c -> findLegacyEntityNbtMethod(c, "readAdditionalSaveData"))
                .orElse(null);
        if (m == null) {
            return;
        }
        Optional<CompoundTag> opt;
        try {
            opt = input.read("mcbridge_legacy_nbt", CompoundTag.CODEC);
        } catch (Throwable t) {
            logOnceEntityNbtWarning(entity.getClass(), "readKey", t);
            return;
        }
        if (opt == null || opt.isEmpty()) {
            return;
        }
        java.util.IdentityHashMap<Entity, Boolean> guard = LEGACY_ENTITY_NBT_GUARD.get();
        if (guard.containsKey(entity)) {
            return;
        }
        guard.put(entity, Boolean.TRUE);
        try {
            m.invoke(entity, opt.get());
        } catch (Throwable t) {
            logOnceEntityNbtWarning(entity.getClass(), "load", t);
        } finally {
            guard.remove(entity);
        }
    }

    // ===================== v66: TWILIGHT FOREST WORLDGEN SHIMS =====================

    public static com.mojang.datafixers.util.Pair<BlockPos, Holder<Biome>> findBiomeHorizontal(
            net.minecraft.world.level.biome.BiomeSource source,
            int x,
            int y,
            int z,
            int radius,
            java.util.function.Predicate<Holder<Biome>> predicate,
            RandomSource random,
            net.minecraft.world.level.biome.Climate.Sampler sampler
    ) {
        return findBiomeHorizontal(source, x, y, z, radius, 1, predicate, random, false, sampler);
    }

    public static com.mojang.datafixers.util.Pair<BlockPos, Holder<Biome>> findBiomeHorizontal(
            net.minecraft.world.level.biome.BiomeSource source,
            int x,
            int y,
            int z,
            int radius,
            int increment,
            java.util.function.Predicate<Holder<Biome>> predicate,
            RandomSource random,
            boolean findClosest,
            net.minecraft.world.level.biome.Climate.Sampler sampler
    ) {
        if (source == null || predicate == null || sampler == null) {
            return null;
        }
        int stepBlocks = Math.max(1, increment);
        int qxCenter = QuartPos.fromBlock(x);
        int qyCenter = QuartPos.fromBlock(y);
        int qzCenter = QuartPos.fromBlock(z);
        int quartRadius = Math.max(0, Math.floorDiv(radius, 4));
        int quartStep = Math.max(1, Math.max(1, Math.floorDiv(stepBlocks, 4)));
        net.minecraft.world.level.biome.BiomeResolver resolver = source.createResolver(sampler);
        com.mojang.datafixers.util.Pair<BlockPos, Holder<Biome>> best = null;
        int matchCount = 0;
        int startDist = findClosest ? 0 : quartRadius;
        for (int dist = startDist; dist <= quartRadius; dist += quartStep) {
            for (int dz = -dist; dz <= dist; dz += quartStep) {
                boolean onEdgeZ = Math.abs(dz) == dist;
                for (int dx = -dist; dx <= dist; dx += quartStep) {
                    if (findClosest && !onEdgeZ && Math.abs(dx) != dist) {
                        continue;
                    }
                    int qx = qxCenter + dx;
                    int qz = qzCenter + dz;
                    Holder<Biome> holder = resolver.getNoiseBiome(qx, qyCenter, qz);
                    if (holder != null && predicate.test(holder)) {
                        BlockPos hit = new BlockPos(QuartPos.toBlock(qx), y, QuartPos.toBlock(qz));
                        if (findClosest) {
                            return com.mojang.datafixers.util.Pair.of(hit, holder);
                        }
                        if (best == null || random == null || random.nextInt(matchCount + 1) == 0) {
                            best = com.mojang.datafixers.util.Pair.of(hit, holder);
                        }
                        matchCount++;
                    }
                }
            }
        }
        return best;
    }

    public static net.minecraft.world.level.levelgen.densityfunction.DensityFunction densityConstant(double value) {
        return net.minecraft.world.level.levelgen.densityfunction.DensityFunctions.constant((float) value);
    }

    public static net.minecraft.world.level.levelgen.densityfunction.DensityFunction densityYClampedGradient(
            int fromY,
            int toY,
            double fromValue,
            double toValue
    ) {
        return net.minecraft.world.level.levelgen.densityfunction.DensityFunctions.yClampedGradient(
                fromY,
                toY,
                (float) fromValue,
                (float) toValue
        );
    }

    public static double densityMinValue(net.minecraft.world.level.levelgen.densityfunction.DensityFunction df) {
        if (df instanceof SimpleDensityFunctionShim shim) {
            return shim.minValue();
        }
        if (df == null) {
            return 0.0D;
        }
        net.minecraft.util.Interval range = df.range();
        return range != null ? range.min() : 0.0D;
    }

    public static double densityMaxValue(net.minecraft.world.level.levelgen.densityfunction.DensityFunction df) {
        if (df instanceof SimpleDensityFunctionShim shim) {
            return shim.maxValue();
        }
        if (df == null) {
            return 0.0D;
        }
        net.minecraft.util.Interval range = df.range();
        return range != null ? range.max() : 0.0D;
    }

    public static net.minecraft.world.level.levelgen.densityfunction.DensityFunction densityMapAll(
            net.minecraft.world.level.levelgen.densityfunction.DensityFunction df,
            DensityVisitor visitor
    ) {
        if (df == null) {
            return null;
        }
        if (visitor instanceof DensityBridgeRuntime.ChildRewritingVisitor crv) {
            return crv.rewriteChild(df);
        }
        if (df instanceof SimpleDensityFunctionShim shim) {
            return shim.mapAll(visitor);
        }
        if (visitor == null) {
            return df;
        }
        net.minecraft.world.level.levelgen.densityfunction.DensityFunction rewritten =
                df.rewriteChildren(child -> densityMapAll(child, visitor));
        return visitor.apply(rewritten);
    }

    private static volatile java.lang.reflect.Method beardContribMethod;
    private static volatile java.lang.reflect.Method buryContribMethod;
    private static volatile boolean beardMethodsResolved;

    private static void ensureBeardMethodsResolved() {
        if (beardMethodsResolved) {
            return;
        }
        synchronized (LegacyWorldgenAndDataBridge.class) {
            if (beardMethodsResolved) {
                return;
            }
            try {
                java.lang.reflect.Method m1 = net.minecraft.world.level.levelgen.Beardifier.class
                        .getDeclaredMethod("getBeardContribution", int.class, int.class, int.class, int.class);
                m1.setAccessible(true);
                beardContribMethod = m1;
            } catch (Throwable ignored) {
            }
            try {
                java.lang.reflect.Method m2 = net.minecraft.world.level.levelgen.Beardifier.class
                        .getDeclaredMethod("getBuryContribution", float.class, float.class, float.class);
                m2.setAccessible(true);
                buryContribMethod = m2;
            } catch (Throwable ignored) {
            }
            beardMethodsResolved = true;
        }
    }

    public static double beardifierGetBeardContribution(int dx, int dy, int dz, int deltaToGround) {
        ensureBeardMethodsResolved();
        java.lang.reflect.Method m = beardContribMethod;
        if (m != null) {
            try {
                Object res = m.invoke(null, dx, dy, dz, deltaToGround);
                if (res instanceof Number n) {
                    return n.doubleValue();
                }
            } catch (Throwable ignored) {
            }
        }
        int i = dx + 12;
        int j = dy + 12;
        int k = dz + 12;
        if (i < 0 || i >= 24 || j < 0 || j >= 24 || k < 0 || k >= 24) {
            return 0.0D;
        }
        double d0 = deltaToGround + 0.5D;
        double d1 = (double) dx * dx + d0 * d0 + (double) dz * dz;
        double d2 = -d0 * net.minecraft.util.Mth.fastInvSqrt(d1 / 2.0D) / 2.0D;
        return d2 * Math.exp(-d1 / 16.0D);
    }

    public static double beardifierGetBuryContribution(double dx, double dy, double dz) {
        ensureBeardMethodsResolved();
        java.lang.reflect.Method m = buryContribMethod;
        if (m != null) {
            try {
                Object res = m.invoke(null, (float) dx, (float) dy, (float) dz);
                if (res instanceof Number n) {
                    return n.doubleValue();
                }
            } catch (Throwable ignored) {
            }
        }
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return net.minecraft.util.Mth.clampedMap(len, 0.0D, 6.0D, 1.0D, 0.0D);
    }

    public static void invokeCreateFoliage(
            FoliagePlacer placer,
            WorldGenLevel level,
            FoliagePlacer.FoliageSetter setter,
            RandomSource random,
            TreeConfiguration config,
            int maxFreeTreeHeight,
            FoliagePlacer.FoliageAttachment attachment,
            int foliageHeight,
            int foliageRadius
    ) {
        if (placer == null) {
            return;
        }
        if (level != null && config != null && config.sourceTreeFeature != null) {
            placer.createFoliage(level, setter, random, config.sourceTreeFeature, maxFreeTreeHeight, attachment, foliageHeight, foliageRadius);
            return;
        }
        if (placer instanceof LegacyFoliagePlacer lfp) {
            lfp.createFoliage(level, setter, random, config, maxFreeTreeHeight, attachment, foliageHeight, foliageRadius);
        }
    }

    public static void invokeCreateFoliage(
            FoliagePlacer placer,
            net.minecraft.world.level.LevelSimulatedReader level,
            FoliagePlacer.FoliageSetter setter,
            RandomSource random,
            TreeConfiguration config,
            int maxFreeTreeHeight,
            FoliagePlacer.FoliageAttachment attachment,
            int foliageHeight,
            int foliageRadius
    ) {
        if (placer == null) {
            return;
        }
        if (level instanceof WorldGenLevel wgl && config != null && config.sourceTreeFeature != null) {
            placer.createFoliage(wgl, setter, random, config.sourceTreeFeature, maxFreeTreeHeight, attachment, foliageHeight, foliageRadius);
            return;
        }
        if (placer instanceof LegacyFoliagePlacer lfp) {
            lfp.createFoliage(level, setter, random, config, maxFreeTreeHeight, attachment, foliageHeight, foliageRadius);
        }
    }

    public static int invokeFoliageHeight(
            FoliagePlacer placer,
            RandomSource random,
            int height,
            TreeConfiguration config
    ) {
        if (placer == null) {
            return 3;
        }
        if (config != null && config.sourceTreeFeature != null) {
            return placer.foliageHeight(random, height, config.sourceTreeFeature);
        }
        if (placer instanceof LegacyFoliagePlacer lfp) {
            return lfp.foliageHeight(random, height, config);
        }
        return 3;
    }

    public static boolean invokePlaceRoots(
            RootPlacer placer,
            WorldGenLevel level,
            BiConsumer<BlockPos, BlockState> setter,
            RandomSource random,
            BlockPos pos,
            BlockPos trunkOrigin,
            TreeConfiguration config
    ) {
        if (placer == null) {
            return false;
        }
        if (level != null && config != null && config.sourceTreeFeature != null) {
            return placer.placeRoots(level, setter, random, pos, trunkOrigin, config.sourceTreeFeature);
        }
        if (placer instanceof LegacyRootPlacer lrp) {
            return lrp.placeRoots(level, setter, random, pos, trunkOrigin, config);
        }
        return false;
    }

    public static boolean invokePlaceRoots(
            RootPlacer placer,
            net.minecraft.world.level.LevelSimulatedReader level,
            BiConsumer<BlockPos, BlockState> setter,
            RandomSource random,
            BlockPos pos,
            BlockPos trunkOrigin,
            TreeConfiguration config
    ) {
        if (placer == null) {
            return false;
        }
        if (level instanceof WorldGenLevel wgl && config != null && config.sourceTreeFeature != null) {
            return placer.placeRoots(wgl, setter, random, pos, trunkOrigin, config.sourceTreeFeature);
        }
        if (placer instanceof LegacyRootPlacer lrp) {
            return lrp.placeRoots(level, setter, random, pos, trunkOrigin, config);
        }
        return false;
    }

    public static Optional<EntityType<?>> entityTypeByString(String key) {
        if (key == null || key.isEmpty()) {
            return Optional.empty();
        }
        Identifier id = Identifier.tryParse(key);
        return id != null ? BuiltInRegistries.ENTITY_TYPE.getOptional(id) : Optional.empty();
    }

    public static net.minecraft.world.level.block.entity.SignText signTextSetMessage(
            net.minecraft.world.level.block.entity.SignText text,
            int line,
            Component message
    ) {
        net.minecraft.world.level.block.entity.SignText base =
                text != null ? text : net.minecraft.world.level.block.entity.SignText.EMPTY;
        int clamped = Math.max(0, Math.min(net.minecraft.world.level.block.entity.SignText.LINES - 1, line));
        return base.asMutable()
                .setLine(clamped, message != null ? message : Component.empty())
                .asImmutable();
    }

    private static volatile java.lang.reflect.Field ruleInputPredField;
    private static volatile java.lang.reflect.Field ruleLocPredField;
    private static volatile java.lang.reflect.Field rulePosPredField;
    private static volatile boolean processorRuleFieldsResolved;

    private static void ensureProcessorRuleFieldsResolved() {
        if (processorRuleFieldsResolved) {
            return;
        }
        synchronized (LegacyWorldgenAndDataBridge.class) {
            if (processorRuleFieldsResolved) {
                return;
            }
            Class<?> cls = net.minecraft.world.level.levelgen.structure.templatesystem.ProcessorRule.class;
            try {
                ruleInputPredField = cls.getDeclaredField("inputPredicate");
                ruleInputPredField.setAccessible(true);
            } catch (Throwable ignored) {
            }
            try {
                ruleLocPredField = cls.getDeclaredField("locPredicate");
                ruleLocPredField.setAccessible(true);
            } catch (Throwable ignored) {
            }
            try {
                rulePosPredField = cls.getDeclaredField("posPredicate");
                rulePosPredField.setAccessible(true);
            } catch (Throwable ignored) {
            }
            processorRuleFieldsResolved = true;
        }
    }

    public static boolean testProcessorRule(
            net.minecraft.world.level.levelgen.structure.templatesystem.ProcessorRule rule,
            BlockState inputState,
            BlockState existingState,
            BlockPos localPos,
            BlockPos worldPos,
            BlockPos pivot,
            RandomSource random
    ) {
        if (rule == null) {
            return false;
        }
        ensureProcessorRuleFieldsResolved();
        try {
            if (ruleInputPredField != null
                    && ruleInputPredField.get(rule) instanceof RuleTest inputPred
                    && !inputPred.test(inputState, localPos, random)) {
                return false;
            }
            if (ruleLocPredField != null
                    && ruleLocPredField.get(rule) instanceof RuleTest locPred
                    && !locPred.test(existingState, worldPos, random)) {
                return false;
            }
            if (rulePosPredField != null
                    && rulePosPredField.get(rule) instanceof net.minecraft.world.level.levelgen.structure.templatesystem.PosRuleTest posPred
                    && !posPred.test(localPos, worldPos, pivot, random)) {
                return false;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo
            invokeBlockRotProcessBlock(
            net.minecraft.world.level.levelgen.structure.templatesystem.BlockRotProcessor processor,
            net.minecraft.world.level.LevelReader level,
            BlockPos offset,
            BlockPos pos,
            net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo blockInfo,
            net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo relativeBlockInfo,
            net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings settings
    ) {
        if (processor == null) {
            return relativeBlockInfo;
        }
        BlockPos freeTreePos = blockInfo != null ? blockInfo.pos() : pos;
        return processor.processBlock(level, offset, pos, freeTreePos, relativeBlockInfo, settings);
    }

    // ===================== v67: TWILIGHT FOREST BLOCK.CODEC & BIOME NOISE =====================

    public static final MapCodec<Block> LEGACY_BLOCK_MAP_CODEC =
            Codec.lazyInitialized(BuiltInRegistries.BLOCK::byNameCodec).fieldOf("id");

    public static final PerlinSimplexNoise BIOME_TEMPERATURE_NOISE = new PerlinSimplexNoise(
            new net.minecraft.world.level.levelgen.WorldgenRandom(
                    new net.minecraft.world.level.levelgen.LegacyRandomSource(1234L)),
            List.of(0)
    );

    // ===================== v73: PRE-1.20 MATERIAL, FEATURES, LIQUIDBLOCK, ADVANCEMENTS =====================

    /** Backport for pre-1.20 {@code net.minecraft.world.level.material.MaterialColor}. */
    public static final class LegacyMaterialColor {
        public static final LegacyMaterialColor NONE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.NONE);
        public static final LegacyMaterialColor GRASS = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.GRASS);
        public static final LegacyMaterialColor SAND = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.SAND);
        public static final LegacyMaterialColor WOOL = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.WOOL);
        public static final LegacyMaterialColor FIRE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.FIRE);
        public static final LegacyMaterialColor ICE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.ICE);
        public static final LegacyMaterialColor METAL = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.METAL);
        public static final LegacyMaterialColor PLANT = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.PLANT);
        public static final LegacyMaterialColor SNOW = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.SNOW);
        public static final LegacyMaterialColor CLAY = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.CLAY);
        public static final LegacyMaterialColor DIRT = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.DIRT);
        public static final LegacyMaterialColor STONE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.STONE);
        public static final LegacyMaterialColor WATER = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.WATER);
        public static final LegacyMaterialColor WOOD = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.WOOD);
        public static final LegacyMaterialColor QUARTZ = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.QUARTZ);
        public static final LegacyMaterialColor COLOR_ORANGE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_ORANGE);
        public static final LegacyMaterialColor COLOR_MAGENTA = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_MAGENTA);
        public static final LegacyMaterialColor COLOR_LIGHT_BLUE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_LIGHT_BLUE);
        public static final LegacyMaterialColor COLOR_YELLOW = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_YELLOW);
        public static final LegacyMaterialColor COLOR_LIGHT_GREEN = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_LIGHT_GREEN);
        public static final LegacyMaterialColor COLOR_PINK = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_PINK);
        public static final LegacyMaterialColor COLOR_GRAY = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_GRAY);
        public static final LegacyMaterialColor COLOR_LIGHT_GRAY = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_LIGHT_GRAY);
        public static final LegacyMaterialColor COLOR_CYAN = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_CYAN);
        public static final LegacyMaterialColor COLOR_PURPLE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_PURPLE);
        public static final LegacyMaterialColor COLOR_BLUE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_BLUE);
        public static final LegacyMaterialColor COLOR_BROWN = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_BROWN);
        public static final LegacyMaterialColor COLOR_GREEN = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_GREEN);
        public static final LegacyMaterialColor COLOR_RED = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_RED);
        public static final LegacyMaterialColor COLOR_BLACK = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.COLOR_BLACK);
        public static final LegacyMaterialColor GOLD = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.GOLD);
        public static final LegacyMaterialColor DIAMOND = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.DIAMOND);
        public static final LegacyMaterialColor LAPIS = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.LAPIS);
        public static final LegacyMaterialColor EMERALD = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.EMERALD);
        public static final LegacyMaterialColor PODZOL = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.PODZOL);
        public static final LegacyMaterialColor NETHER = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.NETHER);
        public static final LegacyMaterialColor TERRACOTTA_WHITE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_WHITE);
        public static final LegacyMaterialColor TERRACOTTA_ORANGE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_ORANGE);
        public static final LegacyMaterialColor TERRACOTTA_MAGENTA = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_MAGENTA);
        public static final LegacyMaterialColor TERRACOTTA_LIGHT_BLUE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_LIGHT_BLUE);
        public static final LegacyMaterialColor TERRACOTTA_YELLOW = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_YELLOW);
        public static final LegacyMaterialColor TERRACOTTA_LIGHT_GREEN = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_LIGHT_GREEN);
        public static final LegacyMaterialColor TERRACOTTA_PINK = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_PINK);
        public static final LegacyMaterialColor TERRACOTTA_GRAY = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_GRAY);
        public static final LegacyMaterialColor TERRACOTTA_LIGHT_GRAY = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_LIGHT_GRAY);
        public static final LegacyMaterialColor TERRACOTTA_CYAN = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_CYAN);
        public static final LegacyMaterialColor TERRACOTTA_PURPLE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_PURPLE);
        public static final LegacyMaterialColor TERRACOTTA_BLUE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_BLUE);
        public static final LegacyMaterialColor TERRACOTTA_BROWN = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_BROWN);
        public static final LegacyMaterialColor TERRACOTTA_GREEN = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_GREEN);
        public static final LegacyMaterialColor TERRACOTTA_RED = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_RED);
        public static final LegacyMaterialColor TERRACOTTA_BLACK = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_BLACK);
        public static final LegacyMaterialColor CRIMSON_NYLIUM = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.CRIMSON_NYLIUM);
        public static final LegacyMaterialColor CRIMSON_STEM = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.CRIMSON_STEM);
        public static final LegacyMaterialColor CRIMSON_HYPHAE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.CRIMSON_HYPHAE);
        public static final LegacyMaterialColor WARPED_NYLIUM = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.WARPED_NYLIUM);
        public static final LegacyMaterialColor WARPED_STEM = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.WARPED_STEM);
        public static final LegacyMaterialColor WARPED_HYPHAE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.WARPED_HYPHAE);
        public static final LegacyMaterialColor WARPED_WART_BLOCK = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.WARPED_WART_BLOCK);
        public static final LegacyMaterialColor DEEPSLATE = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.DEEPSLATE);
        public static final LegacyMaterialColor RAW_IRON = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.RAW_IRON);
        public static final LegacyMaterialColor GLOW_LICHEN = new LegacyMaterialColor(net.minecraft.world.level.material.MapColor.GLOW_LICHEN);

        // Forge 1.19.4 SRG aliases (f_76362_..f_76424_)
        public static final LegacyMaterialColor f_76362_ = NONE;
        public static final LegacyMaterialColor f_76363_ = GRASS;
        public static final LegacyMaterialColor f_76364_ = SAND;
        public static final LegacyMaterialColor f_76365_ = WOOL;
        public static final LegacyMaterialColor f_76366_ = FIRE;
        public static final LegacyMaterialColor f_76367_ = ICE;
        public static final LegacyMaterialColor f_76368_ = METAL;
        public static final LegacyMaterialColor f_76369_ = PLANT;
        public static final LegacyMaterialColor f_76370_ = SNOW;
        public static final LegacyMaterialColor f_76371_ = CLAY;
        public static final LegacyMaterialColor f_76372_ = DIRT;
        public static final LegacyMaterialColor f_76373_ = STONE;
        public static final LegacyMaterialColor f_76374_ = WATER;
        public static final LegacyMaterialColor f_76375_ = WOOD;
        public static final LegacyMaterialColor f_76376_ = QUARTZ;
        public static final LegacyMaterialColor f_76377_ = COLOR_ORANGE;
        public static final LegacyMaterialColor f_76378_ = COLOR_MAGENTA;
        public static final LegacyMaterialColor f_76379_ = COLOR_LIGHT_BLUE;
        public static final LegacyMaterialColor f_76380_ = COLOR_YELLOW;
        public static final LegacyMaterialColor f_76381_ = COLOR_LIGHT_GREEN;
        public static final LegacyMaterialColor f_76382_ = COLOR_PINK;
        public static final LegacyMaterialColor f_76383_ = COLOR_GRAY;
        public static final LegacyMaterialColor f_76384_ = COLOR_LIGHT_GRAY;
        public static final LegacyMaterialColor f_76385_ = COLOR_CYAN;
        public static final LegacyMaterialColor f_76386_ = COLOR_PURPLE;
        public static final LegacyMaterialColor f_76387_ = COLOR_BLUE;
        public static final LegacyMaterialColor f_76388_ = COLOR_BROWN;
        public static final LegacyMaterialColor f_76389_ = COLOR_GREEN;
        public static final LegacyMaterialColor f_76390_ = COLOR_RED;
        public static final LegacyMaterialColor f_76391_ = COLOR_BLACK;
        public static final LegacyMaterialColor f_76392_ = GOLD;
        public static final LegacyMaterialColor f_76393_ = DIAMOND;
        public static final LegacyMaterialColor f_76394_ = LAPIS;
        public static final LegacyMaterialColor f_76395_ = EMERALD;
        public static final LegacyMaterialColor f_76396_ = PODZOL;
        public static final LegacyMaterialColor f_76397_ = NETHER;
        public static final LegacyMaterialColor f_76398_ = TERRACOTTA_WHITE;
        public static final LegacyMaterialColor f_76399_ = TERRACOTTA_ORANGE;
        public static final LegacyMaterialColor f_76400_ = TERRACOTTA_MAGENTA;
        public static final LegacyMaterialColor f_76401_ = TERRACOTTA_LIGHT_BLUE;
        public static final LegacyMaterialColor f_76402_ = TERRACOTTA_YELLOW;
        public static final LegacyMaterialColor f_76403_ = TERRACOTTA_LIGHT_GREEN;
        public static final LegacyMaterialColor f_76404_ = TERRACOTTA_PINK;
        public static final LegacyMaterialColor f_76405_ = TERRACOTTA_GRAY;
        public static final LegacyMaterialColor f_76406_ = TERRACOTTA_LIGHT_GRAY;
        public static final LegacyMaterialColor f_76407_ = TERRACOTTA_CYAN;
        public static final LegacyMaterialColor f_76408_ = TERRACOTTA_PURPLE;
        public static final LegacyMaterialColor f_76409_ = TERRACOTTA_BLUE;
        public static final LegacyMaterialColor f_76410_ = TERRACOTTA_BROWN;
        public static final LegacyMaterialColor f_76411_ = TERRACOTTA_GREEN;
        public static final LegacyMaterialColor f_76412_ = TERRACOTTA_RED;
        public static final LegacyMaterialColor f_76413_ = TERRACOTTA_BLACK;
        public static final LegacyMaterialColor f_76414_ = CRIMSON_NYLIUM;
        public static final LegacyMaterialColor f_76415_ = CRIMSON_STEM;
        public static final LegacyMaterialColor f_76416_ = CRIMSON_HYPHAE;
        public static final LegacyMaterialColor f_76417_ = WARPED_NYLIUM;
        public static final LegacyMaterialColor f_76418_ = WARPED_STEM;
        public static final LegacyMaterialColor f_76419_ = WARPED_HYPHAE;
        public static final LegacyMaterialColor f_76420_ = WARPED_WART_BLOCK;
        public static final LegacyMaterialColor f_76421_ = DEEPSLATE;
        public static final LegacyMaterialColor f_76422_ = RAW_IRON;
        public static final LegacyMaterialColor f_76423_ = GLOW_LICHEN;

        private final net.minecraft.world.level.material.MapColor mapColor;
        public final int col;
        public final int id;

        private LegacyMaterialColor(net.minecraft.world.level.material.MapColor mapColor) {
            this.mapColor = mapColor != null ? mapColor : net.minecraft.world.level.material.MapColor.NONE;
            this.col = this.mapColor.col;
            this.id = this.mapColor.id;
        }

        public net.minecraft.world.level.material.MapColor toMapColor() {
            return mapColor;
        }
    }

    /** Backport for pre-1.20 {@code net.minecraft.world.level.material.Material}. */
    public static final class LegacyMaterial {
        public static final LegacyMaterial AIR = new LegacyMaterial(false, false, false, false, true, LegacyMaterialColor.NONE);
        public static final LegacyMaterial STRUCTURAL_AIR = new LegacyMaterial(false, false, false, false, true, LegacyMaterialColor.NONE);
        public static final LegacyMaterial PORTAL = new LegacyMaterial(false, false, false, false, false, LegacyMaterialColor.NONE);
        public static final LegacyMaterial CLOTH_DECORATION = new LegacyMaterial(false, false, false, true, false, LegacyMaterialColor.WOOL);
        public static final LegacyMaterial PLANT = new LegacyMaterial(false, false, false, false, false, LegacyMaterialColor.PLANT);
        public static final LegacyMaterial WATER_PLANT = new LegacyMaterial(false, false, false, false, false, LegacyMaterialColor.WATER);
        public static final LegacyMaterial REPLACEABLE_PLANT = new LegacyMaterial(false, false, false, true, true, LegacyMaterialColor.PLANT);
        public static final LegacyMaterial REPLACEABLE_FIREPROOF_PLANT = new LegacyMaterial(false, false, false, false, true, LegacyMaterialColor.PLANT);
        public static final LegacyMaterial REPLACEABLE_WATER_PLANT = new LegacyMaterial(false, false, false, false, true, LegacyMaterialColor.WATER);
        public static final LegacyMaterial WATER = new LegacyMaterial(true, false, false, false, true, LegacyMaterialColor.WATER);
        public static final LegacyMaterial BUBBLE_COLUMN = new LegacyMaterial(true, false, false, false, true, LegacyMaterialColor.WATER);
        public static final LegacyMaterial LAVA = new LegacyMaterial(true, false, false, false, true, LegacyMaterialColor.FIRE);
        public static final LegacyMaterial TOP_SNOW = new LegacyMaterial(false, false, false, false, true, LegacyMaterialColor.SNOW);
        public static final LegacyMaterial FIRE = new LegacyMaterial(false, false, false, false, true, LegacyMaterialColor.FIRE);
        public static final LegacyMaterial DECORATION = new LegacyMaterial(false, false, false, false, false, LegacyMaterialColor.NONE);
        public static final LegacyMaterial WEB = new LegacyMaterial(false, false, true, false, false, LegacyMaterialColor.WOOL);
        public static final LegacyMaterial SCULK = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.COLOR_BLACK);
        public static final LegacyMaterial BUILDABLE_GLASS = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.NONE);
        public static final LegacyMaterial CLAY = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.CLAY);
        public static final LegacyMaterial DIRT = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.DIRT);
        public static final LegacyMaterial GRASS = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.GRASS);
        public static final LegacyMaterial ICE_SOLID = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.ICE);
        public static final LegacyMaterial SAND = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.SAND);
        public static final LegacyMaterial SPONGE = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.COLOR_YELLOW);
        public static final LegacyMaterial SHULKER_SHELL = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.COLOR_PURPLE);
        public static final LegacyMaterial WOOD = new LegacyMaterial(false, true, true, true, false, LegacyMaterialColor.WOOD);
        public static final LegacyMaterial NETHER_WOOD = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.WOOD);
        public static final LegacyMaterial BAMBOO_SAPLING = new LegacyMaterial(false, false, true, true, false, LegacyMaterialColor.WOOD);
        public static final LegacyMaterial BAMBOO = new LegacyMaterial(false, true, true, true, false, LegacyMaterialColor.WOOD);
        public static final LegacyMaterial WOOL = new LegacyMaterial(false, true, true, true, false, LegacyMaterialColor.WOOL);
        public static final LegacyMaterial EXPLOSIVE = new LegacyMaterial(false, true, true, true, false, LegacyMaterialColor.FIRE);
        public static final LegacyMaterial LEAVES = new LegacyMaterial(false, true, true, true, false, LegacyMaterialColor.PLANT);
        public static final LegacyMaterial GLASS = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.NONE);
        public static final LegacyMaterial ICE = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.ICE);
        public static final LegacyMaterial CACTUS = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.PLANT);
        public static final LegacyMaterial STONE = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.STONE);
        public static final LegacyMaterial METAL = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.METAL);
        public static final LegacyMaterial SNOW = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.SNOW);
        public static final LegacyMaterial HEAVY_METAL = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.METAL);
        public static final LegacyMaterial BARRIER = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.NONE);
        public static final LegacyMaterial PISTON = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.STONE);
        public static final LegacyMaterial MOSS = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.PLANT);
        public static final LegacyMaterial VEGETABLE = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.PLANT);
        public static final LegacyMaterial EGG = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.PLANT);
        public static final LegacyMaterial CAKE = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.NONE);
        public static final LegacyMaterial AMETHYST = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.COLOR_PURPLE);
        public static final LegacyMaterial POWDER_SNOW = new LegacyMaterial(false, false, false, false, false, LegacyMaterialColor.SNOW);
        public static final LegacyMaterial FROGSPAWN = new LegacyMaterial(false, false, false, false, false, LegacyMaterialColor.WATER);
        public static final LegacyMaterial FROGLIGHT = new LegacyMaterial(false, true, true, false, false, LegacyMaterialColor.NONE);

        // Forge 1.19.4 SRG aliases (exact flag behavior for f_76270_..f_76325_)
        public static final LegacyMaterial f_76270_ = PISTON;
        public static final LegacyMaterial f_76271_ = MOSS;
        public static final LegacyMaterial f_76272_ = DIRT;
        public static final LegacyMaterial f_76273_ = NETHER_WOOD;
        public static final LegacyMaterial f_76274_ = LEAVES;
        public static final LegacyMaterial f_76275_ = GLASS;
        public static final LegacyMaterial f_76276_ = ICE;
        public static final LegacyMaterial f_76277_ = CACTUS;
        public static final LegacyMaterial f_76278_ = STONE;
        public static final LegacyMaterial f_76279_ = METAL;
        public static final LegacyMaterial f_76280_ = SNOW;
        public static final LegacyMaterial f_76281_ = HEAVY_METAL;
        public static final LegacyMaterial f_76282_ = BARRIER;
        public static final LegacyMaterial f_76283_ = VEGETABLE;
        public static final LegacyMaterial f_76284_ = EGG;
        public static final LegacyMaterial f_76285_ = CAKE;
        public static final LegacyMaterial f_76286_ = AMETHYST;
        public static final LegacyMaterial f_76287_ = POWDER_SNOW;
        public static final LegacyMaterial f_76288_ = FROGSPAWN;
        public static final LegacyMaterial f_76289_ = FROGLIGHT;
        public static final LegacyMaterial f_76290_ = STRUCTURAL_AIR;
        public static final LegacyMaterial f_76291_ = PORTAL;
        public static final LegacyMaterial f_76292_ = CLOTH_DECORATION;
        public static final LegacyMaterial f_76293_ = REPLACEABLE_WATER_PLANT;
        public static final LegacyMaterial f_76294_ = WEB;
        public static final LegacyMaterial f_76295_ = SCULK;
        public static final LegacyMaterial f_76296_ = AIR;
        public static final LegacyMaterial f_76297_ = BUILDABLE_GLASS;
        public static final LegacyMaterial f_76298_ = WATER_PLANT;
        public static final LegacyMaterial f_76299_ = REPLACEABLE_PLANT;
        public static final LegacyMaterial f_76300_ = PLANT;
        public static final LegacyMaterial f_76301_ = REPLACEABLE_FIREPROOF_PLANT;
        public static final LegacyMaterial f_76302_ = BAMBOO_SAPLING;
        public static final LegacyMaterial f_76303_ = BAMBOO;
        public static final LegacyMaterial f_76304_ = WOOL;
        public static final LegacyMaterial f_76305_ = WATER;
        public static final LegacyMaterial f_76306_ = BUBBLE_COLUMN;
        public static final LegacyMaterial f_76307_ = LAVA;
        public static final LegacyMaterial f_76308_ = TOP_SNOW;
        public static final LegacyMaterial f_76309_ = FIRE;
        public static final LegacyMaterial f_76310_ = DECORATION;
        public static final LegacyMaterial f_76311_ = CLAY;
        public static final LegacyMaterial f_76312_ = EXPLOSIVE;
        public static final LegacyMaterial f_76313_ = ICE_SOLID;
        public static final LegacyMaterial f_76314_ = DIRT;
        public static final LegacyMaterial f_76315_ = GRASS;
        public static final LegacyMaterial f_76316_ = SAND;
        public static final LegacyMaterial f_76317_ = SPONGE;
        public static final LegacyMaterial f_76318_ = SHULKER_SHELL;
        public static final LegacyMaterial f_76319_ = WOOD;
        public static final LegacyMaterial f_76320_ = WOOD;
        public static final LegacyMaterial f_76321_ = NETHER_WOOD;

        private final boolean liquid;
        private final boolean solid;
        private final boolean blocksMotion;
        private final boolean flammable;
        private final boolean replaceable;
        private final LegacyMaterialColor color;

        public LegacyMaterial(boolean liquid, boolean solid, boolean blocksMotion, boolean flammable, boolean replaceable, LegacyMaterialColor color) {
            this.liquid = liquid;
            this.solid = solid;
            this.blocksMotion = blocksMotion;
            this.flammable = flammable;
            this.replaceable = replaceable;
            this.color = color != null ? color : LegacyMaterialColor.NONE;
        }

        public boolean isLiquid() { return liquid; }
        public boolean isSolid() { return solid; }
        public boolean blocksMotion() { return blocksMotion; }
        public boolean isFlammable() { return flammable; }
        public boolean isReplaceable() { return replaceable; }
        public boolean isSolidBlocking() { return solid && blocksMotion; }
        public LegacyMaterialColor getColor() { return color; }
    }

    public static BlockBehaviour.Properties blockPropertiesOf(LegacyMaterial mat) {
        BlockBehaviour.Properties props = LegacyToolAndArmorItems.createBlockProperties();
        if (mat != null) {
            props = props.mapColor(mat.getColor().toMapColor());
            if (mat.isLiquid()) {
                props = props.liquid().replaceable();
            } else if (!mat.blocksMotion() && mat == LegacyMaterial.PLANT) {
                props = props.noCollision();
            } else if (mat.isReplaceable()) {
                props = props.replaceable();
            }
            if (mat.isFlammable()) {
                props = props.ignitedByLava();
            }
        }
        return props;
    }

    public static BlockBehaviour.Properties blockPropertiesOf(LegacyMaterial mat, LegacyMaterialColor color) {
        BlockBehaviour.Properties props = blockPropertiesOf(mat);
        if (color != null) {
            props = props.mapColor(color.toMapColor());
        }
        return props;
    }

    public static BlockBehaviour.Properties blockPropertiesOf(LegacyMaterial mat, net.minecraft.world.item.DyeColor dyeColor) {
        BlockBehaviour.Properties props = blockPropertiesOf(mat);
        if (dyeColor != null) {
            props = props.mapColor(dyeColor);
        }
        return props;
    }

    public static LegacyMaterial blockStateGetMaterial(BlockBehaviour.BlockStateBase state) {
        if (state == null || state.isAir()) {
            return LegacyMaterial.AIR;
        }
        if (state.liquid()) {
            return state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA) ? LegacyMaterial.LAVA : LegacyMaterial.WATER;
        }
        if (!state.isSolid()) {
            return LegacyMaterial.PLANT;
        }
        return LegacyMaterial.STONE;
    }

    public static List<ItemStack> legacyBlockGetDrops(
            Object self,
            BlockState state,
            net.minecraft.world.level.storage.loot.LootContext.Builder lootBuilder
    ) {
        if (state != null && state.getBlock() != null && state.getBlock().asItem() != net.minecraft.world.item.Items.AIR) {
            return Collections.singletonList(new ItemStack(state.getBlock()));
        }
        return Collections.emptyList();
    }

    /** Backport for pre-26.3 {@code BlockPileConfiguration}. */
    public static class BlockPileConfiguration implements FeatureConfiguration {
        public static final Codec<BlockPileConfiguration> CODEC = MapCodec.unit((BlockPileConfiguration) null).codec();
        public final BlockStateProvider stateProvider;
        public BlockPileConfiguration(BlockStateProvider stateProvider) {
            this.stateProvider = stateProvider;
        }
    }

    /** Extendable Feature shims replacing removed/final-record MC 26.3 feature classes. */
    public static class LegacyRandomPatchFeature extends LegacyAbstractFeature<RandomPatchConfiguration> {
        public LegacyRandomPatchFeature(Codec<RandomPatchConfiguration> codec) { super(codec); }
        @Override public boolean place(FeaturePlaceContext<RandomPatchConfiguration> context) { return false; }
    }

    public static class LegacyBlockPileFeature extends LegacyAbstractFeature<BlockPileConfiguration> {
        public LegacyBlockPileFeature(Codec<BlockPileConfiguration> codec) { super(codec); }
        @Override public boolean place(FeaturePlaceContext<BlockPileConfiguration> context) { return false; }
    }

    public static class LegacyLakeFeature extends LegacyAbstractFeature<LakeConfiguration> {
        public LegacyLakeFeature(Codec<LakeConfiguration> codec) { super(codec); }
        @Override public boolean place(FeaturePlaceContext<LakeConfiguration> context) { return false; }
    }

    public static class LegacyOreFeature extends LegacyAbstractFeature<OreConfiguration> {
        public LegacyOreFeature(Codec<OreConfiguration> codec) { super(codec); }
        @Override public boolean place(FeaturePlaceContext<OreConfiguration> context) { return false; }
    }

    /** Backport for Forge 1.19.x/1.20.x {@code LiquidBlock(Supplier<FlowingFluid>, Properties)}. */
    public static class LegacyLiquidBlock extends net.minecraft.world.level.block.LiquidBlock {
        private static net.minecraft.world.level.material.FlowingFluid resolveInitialFluid(
                Supplier<? extends net.minecraft.world.level.material.FlowingFluid> supplier
        ) {
            if (supplier != null) {
                try {
                    net.minecraft.world.level.material.FlowingFluid f = supplier.get();
                    if (f != null) {
                        return f;
                    }
                } catch (Throwable ignored) {
                }
            }
            return net.minecraft.world.level.material.Fluids.WATER;
        }

        public LegacyLiquidBlock(
                Supplier<? extends net.minecraft.world.level.material.FlowingFluid> supplier,
                BlockBehaviour.Properties properties
        ) {
            super(
                    resolveInitialFluid(supplier),
                    properties != null ? properties : LegacyToolAndArmorItems.createBlockProperties()
            );
        }
    }

    public static net.minecraft.world.level.block.LiquidBlock createLiquidBlock(
            Supplier<? extends net.minecraft.world.level.material.FlowingFluid> supplier,
            BlockBehaviour.Properties properties
    ) {
        return new LegacyLiquidBlock(supplier, properties);
    }

    // Legacy 1.19.4 CreativeModeTabs static CreativeModeTab references (26.3 uses ResourceKeys)
    public static final CreativeModeTab CREATIVE_MODE_TAB_SPAWN_EGGS =
            createLegacyCreativeTabRef(net.minecraft.world.item.CreativeModeTabs.SPAWN_EGGS);
    public static final CreativeModeTab CREATIVE_MODE_TAB_TOOLS_AND_UTILITIES =
            createLegacyCreativeTabRef(net.minecraft.world.item.CreativeModeTabs.TOOLS_AND_UTILITIES);

    private static CreativeModeTab createLegacyCreativeTabRef(ResourceKey<CreativeModeTab> key) {
        try {
            CreativeModeTab existing = BuiltInRegistries.CREATIVE_MODE_TAB.getValue(key);
            if (existing != null) {
                return existing;
            }
        } catch (Throwable ignored) {
        }
        try {
            return createCreativeModeTabBuilder().build();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static final io.github.mcbridge.shim.WeakIdentityMap<net.minecraft.advancements.Advancement, net.minecraft.advancements.AdvancementHolder>
            ADVANCEMENT_HOLDERS = new io.github.mcbridge.shim.WeakIdentityMap<>();

    public static net.minecraft.advancements.Advancement serverGetAdvancement(
            net.minecraft.server.ServerAdvancementManager mgr,
            Identifier id
    ) {
        if (mgr == null || id == null) {
            return null;
        }
        net.minecraft.advancements.AdvancementHolder holder = mgr.get(id);
        if (holder == null) {
            return null;
        }
        ADVANCEMENT_HOLDERS.put(holder.value(), holder);
        return holder.value();
    }

    public static net.minecraft.advancements.AdvancementProgress playerAdvancementsGetOrStartProgress(
            net.minecraft.server.PlayerAdvancements pa,
            net.minecraft.advancements.Advancement adv
    ) {
        net.minecraft.advancements.AdvancementHolder holder = adv != null ? ADVANCEMENT_HOLDERS.get(adv) : null;
        if (pa == null || holder == null) {
            return new net.minecraft.advancements.AdvancementProgress();
        }
        return pa.getOrStartProgress(holder);
    }

    public static boolean playerAdvancementsAward(
            net.minecraft.server.PlayerAdvancements pa,
            net.minecraft.advancements.Advancement adv,
            String criterion
    ) {
        net.minecraft.advancements.AdvancementHolder holder = adv != null ? ADVANCEMENT_HOLDERS.get(adv) : null;
        if (pa == null || holder == null || criterion == null) {
            return false;
        }
        return pa.award(holder, criterion);
    }

    public static java.util.Collection<?> enumPropertyPossibleValues(
            net.minecraft.world.level.block.state.properties.EnumProperty<?> prop
    ) {
        return prop != null ? prop.getPossibleValues() : Collections.emptyList();
    }

    public static net.minecraft.world.level.gamerules.GameRules levelDataGetGameRules(
            net.minecraft.world.level.storage.LevelData data
    ) {
        net.minecraft.server.MinecraftServer srv =
                io.github.mcbridge.shim.forge.LegacyNetworkAndHooksBridge.ServerLifecycleHooks.getCurrentServer();
        if (srv != null) {
            return srv.getGameRules();
        }
        return new net.minecraft.world.level.gamerules.GameRules(net.minecraft.world.flag.FeatureFlags.VANILLA_SET);
    }
}
