package io.github.mcbridge.shim.fabric;

import io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge;
import net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleBuilder;
import net.fabricmc.fabric.api.object.builder.v1.block.type.BlockSetTypeBuilder;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRuleCategory;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Compatibility bridges for Fabric API 1.20.x / 1.21.x removed or refactored entry types
 * (legacy gamerules, {@code FabricItemSettings}, {@code FabricEntityTypeBuilder}, rendering v1,
 * datagen providers, renderer v1, and safe {@code ClassTinkerers} enum resolution).
 */
public final class LegacyFabricApiBridge {

    private static final AtomicInteger SYNTHETIC_ENTITY_SEQ = new AtomicInteger(1);

    private LegacyFabricApiBridge() {}

    // ===================== GAMERULE v1 BRIDGE =====================

    public static final class GameRuleFactory {
        private GameRuleFactory() {}

        public static LegacyWorldgenAndDataBridge.GameRulesType<LegacyWorldgenAndDataBridge.BooleanValue> createBooleanRule(boolean defaultValue) {
            return new LegacyWorldgenAndDataBridge.GameRulesType<>(defaultValue, null);
        }

        public static LegacyWorldgenAndDataBridge.GameRulesType<LegacyWorldgenAndDataBridge.BooleanValue> createBooleanRule(
                boolean defaultValue,
                BiConsumer<MinecraftServer, LegacyWorldgenAndDataBridge.BooleanValue> changedCallback
        ) {
            return new LegacyWorldgenAndDataBridge.GameRulesType<>(defaultValue, changedCallback);
        }

        public static LegacyWorldgenAndDataBridge.GameRulesType<LegacyWorldgenAndDataBridge.IntegerValue> createIntRule(int defaultValue) {
            return new LegacyWorldgenAndDataBridge.GameRulesType<>(defaultValue, null);
        }

        public static LegacyWorldgenAndDataBridge.GameRulesType<LegacyWorldgenAndDataBridge.IntegerValue> createIntRule(
                int defaultValue,
                int minValue,
                int maxValue
        ) {
            return new LegacyWorldgenAndDataBridge.GameRulesType<>(defaultValue, null);
        }

        public static LegacyWorldgenAndDataBridge.GameRulesType<LegacyWorldgenAndDataBridge.IntegerValue> createIntRule(
                int defaultValue,
                BiConsumer<MinecraftServer, LegacyWorldgenAndDataBridge.IntegerValue> changedCallback
        ) {
            return new LegacyWorldgenAndDataBridge.GameRulesType<>(defaultValue, changedCallback);
        }
    }

    public static final class GameRuleRegistry {
        private GameRuleRegistry() {}

        @SuppressWarnings("unchecked")
        public static <T> GameRule<T> register(
                String name,
                GameRuleCategory category,
                LegacyWorldgenAndDataBridge.GameRulesType<?> type
        ) {
            GameRuleBuilder<?> builder = (type == null || type.isBoolean())
                    ? GameRuleBuilder.forBoolean(type == null || type.defaultBool())
                    : GameRuleBuilder.forInteger(type.defaultInt());
            if (category != null) {
                builder.category(category);
            }
            String safeName = (name == null || name.isBlank() ? "legacy_rule" : name)
                    .replaceAll("[^a-zA-Z0-9._/-]", "_")
                    .toLowerCase(Locale.ROOT);
            Identifier id = Identifier.fromNamespaceAndPath("mc_bridge", safeName);
            try {
                return (GameRule<T>) builder.buildAndRegister(id);
            } catch (Throwable ignored) {
                return (GameRule<T>) builder.build();
            }
        }
    }

    // ===================== ITEM SETTINGS BRIDGE =====================

    public static class FabricItemSettings extends Item.Properties {
        public FabricItemSettings() {
            super();
            io.github.mcbridge.shim.mc.LegacyToolAndArmorItems.applyPendingItemId(this);
        }

        @Override
        public FabricItemSettings stacksTo(int maxCount) {
            super.stacksTo(maxCount);
            return this;
        }

        public FabricItemSettings maxCount(int maxCount) {
            return stacksTo(maxCount);
        }

        @Override
        public FabricItemSettings durability(int maxDamage) {
            super.durability(maxDamage);
            return this;
        }

        public FabricItemSettings maxDamage(int maxDamage) {
            return durability(maxDamage);
        }

        @Override
        public FabricItemSettings rarity(Rarity rarity) {
            super.rarity(rarity);
            return this;
        }

        @Override
        public FabricItemSettings fireResistant() {
            super.fireResistant();
            return this;
        }

        public FabricItemSettings fireproof() {
            return fireResistant();
        }

        public FabricItemSettings recipeRemainder(Item item) {
            super.craftRemainder(item);
            return this;
        }

        public FabricItemSettings group(Object group) {
            return this;
        }
    }

    // ===================== ENTITY TYPE BUILDER BRIDGE =====================

    public static class FabricEntityTypeBuilder<T extends Entity> {
        private final EntityType.Builder<T> delegate;
        private int trackRangeBlocks = 64;
        private int trackedUpdateRate = 3;
        private boolean forceVelocity = true;

        protected FabricEntityTypeBuilder(MobCategory category, EntityType.EntityFactory<T> factory) {
            this.delegate = EntityType.Builder.of(factory, category != null ? category : MobCategory.MISC);
        }

        public static <T extends Entity> FabricEntityTypeBuilder<T> create(
                MobCategory category,
                EntityType.EntityFactory<T> factory
        ) {
            return new FabricEntityTypeBuilder<>(category, factory);
        }

        public static <T extends Entity> FabricEntityTypeBuilder<T> createLiving() {
            return new FabricEntityTypeBuilder<>(MobCategory.MISC, (type, level) -> null);
        }

        public static <T extends Entity> FabricEntityTypeBuilder<T> createMob() {
            return new FabricEntityTypeBuilder<>(MobCategory.CREATURE, (type, level) -> null);
        }

        public FabricEntityTypeBuilder<T> dimensions(EntityDimensions dims) {
            if (dims != null) {
                delegate.sized(dims.width(), dims.height());
            }
            return this;
        }

        public FabricEntityTypeBuilder<T> disableSaving() {
            delegate.noSave();
            return this;
        }

        public FabricEntityTypeBuilder<T> disableSummon() {
            delegate.noSummon();
            return this;
        }

        public FabricEntityTypeBuilder<T> fireImmune() {
            delegate.fireImmune();
            return this;
        }

        public FabricEntityTypeBuilder<T> spawnableFarFromPlayer() {
            delegate.canSpawnFarFromPlayer();
            return this;
        }

        public FabricEntityTypeBuilder<T> trackRangeChunks(int range) {
            delegate.clientTrackingRange(range);
            this.trackRangeBlocks = range * 16;
            return this;
        }

        public FabricEntityTypeBuilder<T> trackRangeBlocks(int range) {
            this.trackRangeBlocks = range;
            delegate.clientTrackingRange(Math.max(1, (range + 15) / 16));
            return this;
        }

        public FabricEntityTypeBuilder<T> trackedUpdateRate(int rate) {
            this.trackedUpdateRate = rate;
            delegate.updateInterval(rate);
            return this;
        }

        public FabricEntityTypeBuilder<T> forceTrackedVelocityUpdates(boolean force) {
            this.forceVelocity = force;
            return this;
        }

        public FabricEntityTypeBuilder<T> requiredFeatures(FeatureFlagSet features) {
            return this;
        }

        public EntityType<T> build() {
            ResourceKey<EntityType<?>> key = ResourceKey.create(
                    Registries.ENTITY_TYPE,
                    Identifier.fromNamespaceAndPath("mc_bridge", "entity_" + SYNTHETIC_ENTITY_SEQ.getAndIncrement())
            );
            return delegate.build(key);
        }

        public EntityType<T> build(String id) {
            Identifier rl = id != null && id.contains(":") ? Identifier.parse(id) : Identifier.fromNamespaceAndPath("mc_bridge", id != null ? id : "entity");
            return delegate.build(ResourceKey.create(Registries.ENTITY_TYPE, rl));
        }

        public static final class Living<T extends Entity> extends FabricEntityTypeBuilder<T> {
            Living() { super(MobCategory.MISC, (t, l) -> null); }
        }

        public static final class Mob<T extends Entity> extends FabricEntityTypeBuilder<T> {
            Mob() { super(MobCategory.CREATURE, (t, l) -> null); }
        }
    }

    // ===================== RENDERING, COLOR, LAYERS, PARTICLES =====================

    public interface ColorProviderRegistry<K, V> {
        ColorProviderRegistry<Object, Object> BLOCK = new ColorProviderRegistry<>() {};
        ColorProviderRegistry<Object, Object> ITEM = new ColorProviderRegistry<>() {};

        @SuppressWarnings("unchecked")
        default void register(V provider, K... targets) {}

        default V get(K key) { return null; }
    }

    public static final class EntityModelLayerRegistry {
        private EntityModelLayerRegistry() {}

        public static void registerModelLayer(ModelLayerLocation layer, TexturedModelDataProvider provider) {
            if (layer != null && provider != null) {
                try {
                    ModelLayerRegistry.registerModelLayer(layer, provider::createModelData);
                } catch (Throwable ignored) {
                }
            }
        }

        @FunctionalInterface
        public interface TexturedModelDataProvider {
            LayerDefinition createModelData();
        }
    }

    public interface ParticleFactoryRegistry {
        ParticleFactoryRegistry INSTANCE = new ParticleFactoryRegistry() {};
        static ParticleFactoryRegistry getInstance() { return INSTANCE; }
        default <T> void register(Object type, Object factory) {}
        default <T> void register(Object type, PendingParticleFactory<T> factory) {}
        default <T extends net.minecraft.core.particles.ParticleOptions> void register(
                net.minecraft.core.particles.ParticleType<T> type,
                PendingParticleFactory<T> factory
        ) {}
        default <T extends net.minecraft.core.particles.ParticleOptions> void register(
                net.minecraft.core.particles.ParticleType<T> type,
                net.minecraft.client.particle.ParticleProvider<T> factory
        ) {}
        default <T extends net.minecraft.core.particles.ParticleOptions> void register(
                net.minecraft.core.particles.ParticleType<T> type,
                Object factory
        ) {}

        @FunctionalInterface
        interface PendingParticleFactory<T> {
            Object create(FabricSpriteProvider sprites);
        }
    }

    public interface FabricSpriteProvider extends net.minecraft.client.particle.SpriteSet {}

    public interface LivingEntityFeatureRendererRegistrationCallback {
        net.fabricmc.fabric.api.event.Event<LivingEntityFeatureRendererRegistrationCallback> EVENT =
                net.fabricmc.fabric.api.event.EventFactory.createArrayBacked(
                        LivingEntityFeatureRendererRegistrationCallback.class,
                        callbacks -> (type, renderer, helper, ctx) -> {
                            for (LivingEntityFeatureRendererRegistrationCallback cb : callbacks) {
                                cb.register(type, renderer, helper, ctx);
                            }
                        }
                );

        void register(Object entityType, Object entityRenderer, RegistrationHelper registrationHelper, Object context);

        interface RegistrationHelper {
            <T extends Entity> void register(Object layer);
        }
    }

    public interface BuiltinItemRendererRegistry {
        BuiltinItemRendererRegistry INSTANCE = new BuiltinItemRendererRegistry() {};
        static BuiltinItemRendererRegistry getInstance() { return INSTANCE; }
        default void register(Object item, DynamicItemRenderer renderer) {}
        default void register(net.minecraft.world.level.ItemLike item, DynamicItemRenderer renderer) {}
        @FunctionalInterface
        interface DynamicItemRenderer {
            void render(Object stack, Object mode, Object matrices, Object vertices, int light, int overlay);
        }
    }

    public static final class DimensionRenderingRegistry {
        private DimensionRenderingRegistry() {}
        public static void registerDimensionEffects(Object key, Object effects) {}
        public static void registerSkyRenderer(Object key, Object renderer) {}
        public static void registerCloudRenderer(Object key, Object renderer) {}
        public static void registerWeatherRenderer(Object key, Object renderer) {}
    }

    public interface CoreShaderRegistrationCallback {
        net.fabricmc.fabric.api.event.Event<CoreShaderRegistrationCallback> EVENT =
                net.fabricmc.fabric.api.event.EventFactory.createArrayBacked(
                        CoreShaderRegistrationCallback.class,
                        callbacks -> ctx -> {
                            for (CoreShaderRegistrationCallback cb : callbacks) {
                                cb.registerShaders(ctx);
                            }
                        }
                );
        void registerShaders(RegistrationContext context);
        interface RegistrationContext {
            void register(Identifier id, Object vertexFormat, Consumer<Object> loadCallback);
        }
    }

    // ===================== WORLD / PATHFINDING / DIMENSIONS / TRANSFER =====================

    public static final class FabricDimensions {
        private FabricDimensions() {}
        public static <E extends Entity> E teleport(E entity, Object targetWorld, Object target) { return entity; }
    }

    public interface ServerEntityWorldChangeEvents {
        net.fabricmc.fabric.api.event.Event<AfterPlayerChange> AFTER_PLAYER_CHANGE_WORLD =
                net.fabricmc.fabric.api.event.EventFactory.createArrayBacked(
                        AfterPlayerChange.class,
                        callbacks -> (player, origin, destination) -> {
                            for (AfterPlayerChange cb : callbacks) cb.afterChangeWorld(player, origin, destination);
                        }
                );
        @FunctionalInterface
        interface AfterPlayerChange {
            void afterChangeWorld(Object player, Object origin, Object destination);
        }
    }

    public static final class LandPathNodeTypesRegistry {
        private LandPathNodeTypesRegistry() {}
        public static void register(Block block, StaticPathNodeTypeProvider provider) {}
        public static void registerDynamic(Block block, DynamicPathNodeTypeProvider provider) {}
        @FunctionalInterface public interface StaticPathNodeTypeProvider { Object getPathNodeType(Object state, boolean neighbor); }
        @FunctionalInterface public interface DynamicPathNodeTypeProvider { Object getPathNodeType(Object state, Object world, Object pos, boolean neighbor); }
    }

    public interface BlockPickInteractionAware {
        default Object getPickedStack(Object state, Object view, Object pos, Object player, Object result) { return null; }
    }

    public static final class InventoryStorage {
        public static Object of(Object inventory, Object direction) { return null; }
    }

    // ===================== RENDERER API v1 & DATAGEN v1 =====================

    public interface RendererAccess {
        RendererAccess INSTANCE = new RendererAccess() {};
        default Renderer getRenderer() { return null; }
        default void registerRenderer(Renderer renderer) {}
        default boolean hasRenderer() { return false; }
    }

    public interface Renderer {
        default MeshBuilder meshBuilder() { return null; }
        default MaterialFinder materialFinder() { return null; }
    }

    public interface RenderMaterial {}
    public interface MaterialFinder { default RenderMaterial find() { return null; } }
    public enum BlendMode { DEFAULT, SOLID, CUTOUT_MIPPED, CUTOUT, TRANSLUCENT }
    public interface Mesh {}
    public interface MeshBuilder { default QuadEmitter getEmitter() { return null; } default Mesh build() { return null; } }
    public interface MutableQuadView {}
    public interface QuadEmitter extends MutableQuadView {}
    public interface FabricBakedModel { default boolean isVanillaAdapter() { return true; } }
    public interface RenderContext {
        @FunctionalInterface interface QuadTransform { boolean transform(MutableQuadView quad); }
    }

    public static class FabricDataOutput extends PackOutput {
        public FabricDataOutput(Path outputFolder) { super(outputFolder); }
    }

    public static abstract class FabricTagProvider<T> {
        protected FabricTagProvider(FabricDataOutput output, ResourceKey<? extends Registry<T>> registryKey, CompletableFuture<?> registriesFuture) {}
        public FabricTagBuilder getOrCreateTagBuilder(TagKey<T> tag) { return new FabricTagBuilder(); }

        public static class FabricTagBuilder extends LegacyWorldgenAndDataBridge.TagAppender<Object> {
            public FabricTagBuilder add(Object element) { return this; }
            @Override
            public FabricTagBuilder addOptional(Identifier id) { return this; }
            @SuppressWarnings({"unchecked", "rawtypes"})
            public FabricTagBuilder addTag(TagKey tag) { return this; }
            @SuppressWarnings({"unchecked", "rawtypes"})
            public FabricTagBuilder addOptionalTag(TagKey tag) { return this; }
            @Override
            public FabricTagBuilder addOptionalTag(Identifier id) { return this; }
            public FabricTagBuilder setReplace(boolean replace) { return this; }
        }

        public static abstract class BlockTagProvider extends FabricTagProvider<Block> {
            protected BlockTagProvider(FabricDataOutput output, CompletableFuture<?> registriesFuture) {
                super(output, Registries.BLOCK, registriesFuture);
            }
        }

        public static abstract class ItemTagProvider extends FabricTagProvider<Item> {
            protected ItemTagProvider(FabricDataOutput output, CompletableFuture<?> registriesFuture) {
                super(output, Registries.ITEM, registriesFuture);
            }
            protected ItemTagProvider(FabricDataOutput output, CompletableFuture<?> registriesFuture, BlockTagProvider blockTagProvider) {
                super(output, Registries.ITEM, registriesFuture);
            }
            protected void copy(TagKey<Block> blockTag, TagKey<Item> itemTag) {}
        }

        public static abstract class EntityTypeTagProvider extends FabricTagProvider<EntityType<?>> {
            protected EntityTypeTagProvider(FabricDataOutput output, CompletableFuture<?> registriesFuture) {
                super(output, Registries.ENTITY_TYPE, registriesFuture);
            }
        }

        public static abstract class FluidTagProvider extends FabricTagProvider<net.minecraft.world.level.material.Fluid> {
            protected FluidTagProvider(FabricDataOutput output, CompletableFuture<?> registriesFuture) {
                super(output, Registries.FLUID, registriesFuture);
            }
        }

        public static abstract class EnchantmentTagProvider extends FabricTagProvider<Object> {
            protected EnchantmentTagProvider(FabricDataOutput output, CompletableFuture<?> registriesFuture) {
                super(output, null, registriesFuture);
            }
        }
    }

    // ===================== FABRIC-ASM (ClassTinkerers) SAFE ENUM RESOLVER =====================

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T extends Enum<T>> T safeGetEnum(Class<T> enumClass, String constantName) {
        if (enumClass == null) {
            return null;
        }
        try {
            if (constantName != null) {
                return Enum.valueOf(enumClass, constantName);
            }
        } catch (IllegalArgumentException ignored) {
        }
        T[] constants = enumClass.getEnumConstants();
        if (constants == null || constants.length == 0) {
            return null;
        }
        return constants[constants.length - 1];
    }

    public static Rarity safeRarityValueOf(String name) {
        return safeGetEnum(Rarity.class, name);
    }

    /** Backport for Forge 1.20.1 {@code Rarity.create(String, ChatFormatting)} enum extension helper. */
    public static Rarity createRarity(String name, net.minecraft.ChatFormatting color) {
        if (name != null) {
            Rarity byName = safeRarityValueOf(name);
            if (byName != Rarity.COMMON || "COMMON".equalsIgnoreCase(name)) {
                return byName;
            }
        }
        if (color != null) {
            return switch (color) {
                case LIGHT_PURPLE, DARK_PURPLE -> Rarity.EPIC;
                case AQUA, DARK_AQUA -> Rarity.RARE;
                case YELLOW, GOLD, GREEN -> Rarity.UNCOMMON;
                default -> Rarity.RARE;
            };
        }
        return Rarity.RARE;
    }

    /** Backport for NeoForge 1.21 {@code Rarity.create(String, UnaryOperator<Style>)} helper. */
    public static Rarity createRarity(String name, java.util.function.UnaryOperator<net.minecraft.network.chat.Style> styleModifier) {
        return createRarity(name, (net.minecraft.ChatFormatting) null);
    }

    public static net.minecraft.world.item.ItemDisplayContext safeDisplayContextValueOf(String name) {
        return safeGetEnum(net.minecraft.world.item.ItemDisplayContext.class, name);
    }

    public static net.minecraft.world.damagesource.DamageEffects safeDamageEffectsValueOf(String name) {
        return safeGetEnum(net.minecraft.world.damagesource.DamageEffects.class, name);
    }

    public static net.minecraft.world.level.biome.BiomeSpecialEffects.GrassColorModifier safeGrassColorModifierValueOf(String name) {
        return safeGetEnum(net.minecraft.world.level.biome.BiomeSpecialEffects.GrassColorModifier.class, name);
    }

    public static net.minecraft.world.entity.MobCategory safeMobCategoryValueOf(String name) {
        if (name != null) {
            try {
                return net.minecraft.world.entity.MobCategory.valueOf(name);
            } catch (IllegalArgumentException ignored) {
                if (name.contains("VAMPIRE") || name.contains("MONSTER")) {
                    return net.minecraft.world.entity.MobCategory.MONSTER;
                }
                if (name.contains("HUNTER")) {
                    return net.minecraft.world.entity.MobCategory.CREATURE;
                }
            }
        }
        return safeGetEnum(net.minecraft.world.entity.MobCategory.class, name);
    }

    /** Backport for Forge 1.20.1 {@code MobCategory.create(String, String, int, boolean, boolean, int)}. */
    public static net.minecraft.world.entity.MobCategory createMobCategory(
            String enumName,
            String name,
            int maxInstancesPerChunk,
            boolean isFriendly,
            boolean isPersistent,
            int noDespawnDistance
    ) {
        return safeMobCategoryValueOf(enumName != null ? enumName : name);
    }

    public static net.minecraft.client.model.HumanoidModel.ArmPose safeArmPoseValueOf(String name) {
        if (name != null) {
            try {
                return net.minecraft.client.model.HumanoidModel.ArmPose.valueOf(name);
            } catch (IllegalArgumentException ignored) {
                if (name.contains("CROSSBOW_CHARGE")) {
                    return net.minecraft.client.model.HumanoidModel.ArmPose.CROSSBOW_CHARGE;
                }
                if (name.contains("CROSSBOW_HOLD")) {
                    return net.minecraft.client.model.HumanoidModel.ArmPose.CROSSBOW_HOLD;
                }
                return net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
            }
        }
        return net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
    }

    /**
     * Fallback bridge for NeoForge extensible {@code HumanoidModel$ArmPose} binding when custom
     * enum injection ({@code forgeArmPose} field) is absent in a plain Fabric runtime.
     */
    public static net.minecraft.client.model.HumanoidModel.ArmPose bindArmPose(String name, boolean twoHanded, Object transform) {
        if (name != null) {
            String upper = name.toUpperCase(Locale.ROOT);
            if (upper.contains("CROSSBOW_CHARGE")) {
                return net.minecraft.client.model.HumanoidModel.ArmPose.CROSSBOW_CHARGE;
            }
            if (upper.contains("CROSSBOW_HOLD")) {
                return net.minecraft.client.model.HumanoidModel.ArmPose.CROSSBOW_HOLD;
            }
        }
        return twoHanded
                ? net.minecraft.client.model.HumanoidModel.ArmPose.CROSSBOW_HOLD
                : net.minecraft.client.model.HumanoidModel.ArmPose.ITEM;
    }

    /**
     * Guards {@link net.fabricmc.fabric.api.registry.FlammableBlockRegistry#getDefaultInstance()}
     * when running in headless verification or runtimes without fire-block hooks.
     */
    public static net.fabricmc.fabric.api.registry.FlammableBlockRegistry safeFlammableDefaultInstance() {
        return safeFlammableInstance(net.minecraft.world.level.block.Blocks.FIRE);
    }

    /**
     * Guards {@link net.fabricmc.fabric.api.registry.FlammableBlockRegistry#getInstance(Block)}
     * against {@code Not a hookable fire block} errors.
     */
    public static net.fabricmc.fabric.api.registry.FlammableBlockRegistry safeFlammableInstance(Block block) {
        try {
            return net.fabricmc.fabric.api.registry.FlammableBlockRegistry.getInstance(block);
        } catch (RuntimeException ignored) {
            return FALLBACK_FLAMMABLE_REGISTRY;
        }
    }

    private static final net.fabricmc.fabric.api.registry.FlammableBlockRegistry FALLBACK_FLAMMABLE_REGISTRY =
            new net.fabricmc.fabric.api.registry.FlammableBlockRegistry() {
                private final java.util.Map<Block, Entry> byBlock = new java.util.concurrent.ConcurrentHashMap<>();
                private final java.util.Map<TagKey<Block>, Entry> byTag = new java.util.concurrent.ConcurrentHashMap<>();

                @Override
                public Entry get(Block block) {
                    return byBlock.get(block);
                }

                @Override
                public void add(Block block, Entry value) {
                    if (block != null && value != null) {
                        byBlock.put(block, value);
                    }
                }

                @Override
                public void add(TagKey<Block> tag, Entry value) {
                    if (tag != null && value != null) {
                        byTag.put(tag, value);
                    }
                }

                @Override
                public void remove(Block block) {
                    if (block != null) {
                        byBlock.remove(block);
                    }
                }

                @Override
                public void remove(TagKey<Block> tag) {
                    if (tag != null) {
                        byTag.remove(tag);
                    }
                }

                @Override
                public void clear(Block block) {
                    if (block != null) {
                        byBlock.remove(block);
                    }
                }

                @Override
                public void clear(TagKey<Block> tag) {
                    if (tag != null) {
                        byTag.remove(tag);
                    }
                }
            };

    private static final java.util.Map<
            net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.LivingEntity>,
            net.minecraft.world.entity.ai.attributes.AttributeSupplier
            > DEFAULT_ATTRIBUTE_REGISTRY = new java.util.concurrent.ConcurrentHashMap<>();

    public static java.util.Map<
            net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.LivingEntity>,
            net.minecraft.world.entity.ai.attributes.AttributeSupplier
            > getDefaultAttributeRegistry() {
        return DEFAULT_ATTRIBUTE_REGISTRY;
    }

    // ===================== FABRIC NETWORKING v1 CHANNEL BRIDGE =====================

    @FunctionalInterface
    public interface LegacyServerPlayChannelHandler {
        void receive(
                MinecraftServer server,
                net.minecraft.server.level.ServerPlayer player,
                net.minecraft.server.network.ServerGamePacketListenerImpl handler,
                net.minecraft.network.FriendlyByteBuf buf,
                net.fabricmc.fabric.api.networking.v1.PacketSender responseSender
        );
    }

    @FunctionalInterface
    public interface LegacyClientPlayChannelHandler {
        void receive(
                net.minecraft.client.Minecraft client,
                net.minecraft.client.multiplayer.ClientPacketListener handler,
                net.minecraft.network.FriendlyByteBuf buf,
                net.fabricmc.fabric.api.networking.v1.PacketSender responseSender
        );
    }

    public record LegacyChannelPayload(
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<LegacyChannelPayload> type,
            byte[] data
    ) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        @Override
        public Type<LegacyChannelPayload> type() {
            return type;
        }
    }

    private static final java.util.concurrent.ConcurrentHashMap<
            Identifier,
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<LegacyChannelPayload>
            > CHANNEL_TYPES = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<Identifier> REGISTERED_C2S_CHANNELS =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.Set<Identifier> REGISTERED_S2C_CHANNELS =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<LegacyChannelPayload> payloadType(
            Identifier channel
    ) {
        Identifier safeId = channel != null ? channel : Identifier.fromNamespaceAndPath("mc_bridge", "legacy_channel");
        return CHANNEL_TYPES.computeIfAbsent(safeId, net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type::new);
    }

    private static net.minecraft.network.codec.StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, LegacyChannelPayload> payloadCodec(
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<LegacyChannelPayload> type
    ) {
        return net.minecraft.network.codec.StreamCodec.of(
                (buf, val) -> buf.writeBytes(val.data()),
                buf -> {
                    int readable = buf.readableBytes();
                    byte[] bytes = new byte[readable];
                    if (readable > 0) {
                        buf.readBytes(bytes);
                    }
                    return new LegacyChannelPayload(type, bytes);
                }
        );
    }

    private static byte[] drainBytes(net.minecraft.network.FriendlyByteBuf buf) {
        if (buf == null) {
            return new byte[0];
        }
        int readable = buf.readableBytes();
        byte[] out = new byte[readable];
        if (readable > 0) {
            buf.getBytes(buf.readerIndex(), out);
        }
        return out;
    }

    private static LegacyChannelPayload toPayload(Identifier channel, net.minecraft.network.FriendlyByteBuf buf) {
        return new LegacyChannelPayload(payloadType(channel), drainBytes(buf));
    }

    private static void ensureServerboundRegistered(
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<LegacyChannelPayload> type
    ) {
        if (REGISTERED_C2S_CHANNELS.add(type.id())) {
            try {
                net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.serverboundPlay()
                        .register(type, payloadCodec(type));
            } catch (Throwable ignored) {
            }
        }
    }

    private static void ensureClientboundRegistered(
            net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<LegacyChannelPayload> type
    ) {
        if (REGISTERED_S2C_CHANNELS.add(type.id())) {
            try {
                net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.clientboundPlay()
                        .register(type, payloadCodec(type));
            } catch (Throwable ignored) {
            }
        }
    }

    public static boolean registerServerPlayReceiver(Identifier channel, LegacyServerPlayChannelHandler handler) {
        if (channel == null || handler == null) {
            return false;
        }
        var type = payloadType(channel);
        ensureServerboundRegistered(type);
        try {
            return net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(
                    type,
                    (payload, ctx) -> {
                        var raw = new net.minecraft.network.FriendlyByteBuf(
                                io.netty.buffer.Unpooled.wrappedBuffer(payload.data())
                        );
                        handler.receive(ctx.server(), ctx.player(), ctx.player().connection, raw, ctx.responseSender());
                    }
            );
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static boolean registerClientPlayReceiver(Identifier channel, LegacyClientPlayChannelHandler handler) {
        if (channel == null || handler == null) {
            return false;
        }
        var type = payloadType(channel);
        ensureClientboundRegistered(type);
        try {
            if (net.fabricmc.loader.api.FabricLoader.getInstance().getEnvironmentType() != net.fabricmc.api.EnvType.CLIENT) {
                return true;
            }
            return ClientNetworkingOnly.register(type, handler);
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static net.minecraft.network.protocol.Packet<?> createS2CPacket(
            Identifier channel,
            net.minecraft.network.FriendlyByteBuf buf
    ) {
        var type = payloadType(channel);
        ensureClientboundRegistered(type);
        return net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.createClientboundPacket(toPayload(channel, buf));
    }

    public static net.minecraft.network.protocol.Packet<?> createC2SPacket(
            Identifier channel,
            net.minecraft.network.FriendlyByteBuf buf
    ) {
        var type = payloadType(channel);
        ensureServerboundRegistered(type);
        return ClientNetworkingOnly.createC2SPacket(toPayload(channel, buf));
    }

    public static void sendServerPlay(
            net.minecraft.server.level.ServerPlayer player,
            Identifier channel,
            net.minecraft.network.FriendlyByteBuf buf
    ) {
        if (player == null) {
            return;
        }
        var type = payloadType(channel);
        ensureClientboundRegistered(type);
        try {
            if (net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(player, type)) {
                net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player, toPayload(channel, buf));
            }
        } catch (Throwable ignored) {
        }
    }

    public static void sendClientPlay(Identifier channel, net.minecraft.network.FriendlyByteBuf buf) {
        var type = payloadType(channel);
        ensureServerboundRegistered(type);
        ClientNetworkingOnly.send(type, toPayload(channel, buf));
    }

    public static void sendLegacyPacket(
            net.fabricmc.fabric.api.networking.v1.PacketSender sender,
            Identifier channel,
            net.minecraft.network.FriendlyByteBuf buf
    ) {
        if (sender != null && channel != null) {
            sender.sendPacket(toPayload(channel, buf));
        }
    }

    private static final class ClientNetworkingOnly {
        static boolean register(
                net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<LegacyChannelPayload> type,
                LegacyClientPlayChannelHandler handler
        ) {
            return net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(
                    type,
                    (payload, ctx) -> {
                        var raw = new net.minecraft.network.FriendlyByteBuf(
                                io.netty.buffer.Unpooled.wrappedBuffer(payload.data())
                        );
                        var listener = ctx.player() != null ? ctx.player().connection : null;
                        handler.receive(ctx.client(), listener, raw, ctx.responseSender());
                    }
            );
        }

        static net.minecraft.network.protocol.Packet<?> createC2SPacket(LegacyChannelPayload payload) {
            return net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.createServerboundPacket(payload);
        }

        static void send(
                net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<LegacyChannelPayload> type,
                LegacyChannelPayload payload
        ) {
            try {
                if (net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.canSend(type)) {
                    net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(payload);
                }
            } catch (Throwable ignored) {
            }
        }
    }
}
