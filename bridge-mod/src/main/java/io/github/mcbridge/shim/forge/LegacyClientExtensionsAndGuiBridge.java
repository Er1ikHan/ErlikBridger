package io.github.mcbridge.shim.forge;

import io.github.mcbridge.shim.mc.LegacyClientShims;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Client-only NeoForge/Forge shims for {@code IConfigScreenFactory}, {@code ConfigurationScreen},
 * {@code IClient*Extensions}, {@code ExtendedButton}, {@code KeyConflictContext},
 * {@code VanillaGuiLayers}, {@code ClientHooks}, {@code ModelData}, and custom model interfaces.
 */
public final class LegacyClientExtensionsAndGuiBridge {

    private LegacyClientExtensionsAndGuiBridge() {}

    @FunctionalInterface
    public interface IConfigScreenFactory {
        Screen createScreen(LegacyModContainerBridge container, Screen modListScreen);
    }

    public static class ConfigurationScreen extends Screen {
        public ConfigurationScreen(LegacyModContainerBridge container, Screen parent) {
            super(Component.literal(container != null ? container.getModId() : "Config"));
        }

        public ConfigurationScreen(
                LegacyModContainerBridge container,
                Screen parent,
                ConfigurationSectionScreen.Filter filter
        ) {
            this(container, parent);
        }

        @FunctionalInterface
        public interface TranslationChecker {
            String check(String key);
        }

        public static class ConfigurationSectionScreen extends Screen {
            protected ConfigurationSectionScreen(Component title) {
                super(title);
            }

            public record Context(
                    String key,
                    List<String> path,
                    LegacyConfigBridge.ModConfig modConfig,
                    Object valueSpec
            ) {}

            public record Element(
                    Component name,
                    Component tooltip,
                    Object widget,
                    Supplier<Object> undo,
                    Supplier<Object> reset
            ) {}

            @FunctionalInterface
            public interface Filter {
                Element filterEntry(Context context, String key, Element original);
            }
        }
    }

    public static class ExtendedButton extends Button.Plain {
        public ExtendedButton(int xPos, int yPos, int width, int height, Component displayString, OnPress handler) {
            super(xPos, yPos, width, height, displayString, handler, DEFAULT_NARRATION);
        }

        public ExtendedButton(int xPos, int yPos, int width, int height, Component displayString, OnPress handler, CreateNarration narration) {
            super(xPos, yPos, width, height, displayString, handler, narration != null ? narration : DEFAULT_NARRATION);
        }
    }

    public interface IClientItemExtensions {
        IClientItemExtensions DEFAULT = new IClientItemExtensions() {};

        default LegacyClientShims.BlockEntityWithoutLevelRenderer getCustomRenderer() { return null; }
        default LegacyClientShims.BakedModel applyTransform(Object cameraDisplayContext, Object poseStack, boolean applyLeftHandTransform) { return null; }
        default Object getHumanoidArmorModel(LivingEntity entity, ItemStack stack, Object slot, Object original) { return original; }
        default Object getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) { return null; }
    }

    public interface IClientBlockExtensions {
        IClientBlockExtensions DEFAULT = new IClientBlockExtensions() {};
    }

    public interface IClientFluidTypeExtensions {
        IClientFluidTypeExtensions DEFAULT = new IClientFluidTypeExtensions() {};
        default int getTintColor() { return -1; }
        default Identifier getStillTexture() { return Identifier.withDefaultNamespace("block/water_still"); }
        default Identifier getFlowingTexture() { return Identifier.withDefaultNamespace("block/water_flow"); }
    }

    public interface IClientMobEffectExtensions {
        IClientMobEffectExtensions DEFAULT = new IClientMobEffectExtensions() {};
        default boolean isVisibleInInventory(Object instance) { return true; }
        default boolean isVisibleInGui(Object instance) { return true; }
    }

    @FunctionalInterface
    public interface IArmPoseTransformer {
        void applyTransform(Object model, LivingEntityRenderState state, HumanoidArm arm);
    }

    @FunctionalInterface
    public interface IItemDecorator {
        boolean render(LegacyClientShims.GuiGraphics guiGraphics, Object font, ItemStack stack, int xOffset, int yOffset);
    }

    @FunctionalInterface
    public interface GuiLayer {
        void render(GuiGraphicsExtractor guiGraphics, Object deltaTracker);
    }

    public static final class VanillaGuiLayers {
        private VanillaGuiLayers() {}
        public static final Identifier CROSSHAIR = Identifier.withDefaultNamespace("crosshair");
        public static final Identifier HOTBAR = Identifier.withDefaultNamespace("hotbar");
        public static final Identifier PLAYER_HEALTH = Identifier.withDefaultNamespace("player_health");
        public static final Identifier ARMOR_LEVEL = Identifier.withDefaultNamespace("armor_level");
        public static final Identifier FOOD_LEVEL = Identifier.withDefaultNamespace("food_level");
        public static final Identifier VEHICLE_HEALTH = Identifier.withDefaultNamespace("vehicle_health");
        public static final Identifier MOUNT_HEALTH = Identifier.withDefaultNamespace("mount_health");
        public static final Identifier AIR_LEVEL = Identifier.withDefaultNamespace("air_level");
        public static final Identifier JUMP_METER = Identifier.withDefaultNamespace("jump_meter");
        public static final Identifier EXPERIENCE_LEVEL = Identifier.withDefaultNamespace("experience_level");
        public static final Identifier EXPERIENCE_BAR = Identifier.withDefaultNamespace("experience_bar");
        public static final Identifier CONTEXTUAL_INFO_BAR_BACKGROUND =
                Identifier.withDefaultNamespace("contextual_info_bar_background");
        public static final Identifier CONTEXTUAL_INFO_BAR = Identifier.withDefaultNamespace("contextual_info_bar");
        public static final Identifier SELECTED_ITEM_NAME = Identifier.withDefaultNamespace("selected_item_name");
        public static final Identifier SPECTATOR_TOOLTIP = Identifier.withDefaultNamespace("spectator_tooltip");
        public static final Identifier OVERLAY_MESSAGE = Identifier.withDefaultNamespace("overlay_message");
        public static final Identifier TITLE = Identifier.withDefaultNamespace("title");
        public static final Identifier SUBTITLE_OVERLAY = Identifier.withDefaultNamespace("subtitle_overlay");
        public static final Identifier BOSS_OVERLAY = Identifier.withDefaultNamespace("boss_overlay");
        public static final Identifier EFFECTS = Identifier.withDefaultNamespace("effects");
        public static final Identifier CHAT = Identifier.withDefaultNamespace("chat");
        public static final Identifier TAB_LIST = Identifier.withDefaultNamespace("tab_list");
        public static final Identifier SCOREBOARD_SIDEBAR = Identifier.withDefaultNamespace("scoreboard_sidebar");
        public static final Identifier DEBUG_OVERLAY = Identifier.withDefaultNamespace("debug_overlay");
        public static final Identifier SLEEP_OVERLAY = Identifier.withDefaultNamespace("sleep_overlay");
        public static final Identifier CAMERA_OVERLAYS = Identifier.withDefaultNamespace("camera_overlays");
        public static final Identifier DEMO_OVERLAY = Identifier.withDefaultNamespace("demo_overlay");
        public static final Identifier SAVING_INDICATOR = Identifier.withDefaultNamespace("saving_indicator");
    }

    public interface IKeyConflictContext {
        boolean isActive();
        boolean conflicts(IKeyConflictContext other);
    }

    public enum KeyConflictContext implements IKeyConflictContext {
        UNIVERSAL, GUI, IN_GAME;
        @Override public boolean isActive() { return true; }
        @Override public boolean conflicts(IKeyConflictContext other) { return this == other || this == UNIVERSAL || other == UNIVERSAL; }
    }

    public enum KeyModifier {
        CONTROL, SHIFT, ALT, NONE;
        public boolean isActive(IKeyConflictContext ctx) { return this == NONE; }

        public Component getCombinedName(
                com.mojang.blaze3d.platform.InputConstants.Key key,
                Supplier<Component> defaultLogic
        ) {
            Component base = defaultLogic != null
                    ? defaultLogic.get()
                    : (key != null ? key.getDisplayName() : Component.empty());
            if (base == null) {
                base = Component.empty();
            }
            if (this == NONE) {
                return base;
            }
            String prefix = switch (this) {
                case CONTROL -> "CTRL + ";
                case SHIFT -> "SHIFT + ";
                case ALT -> "ALT + ";
                case NONE -> "";
            };
            return Component.literal(prefix).append(base);
        }
    }

    public static final class ClientHooks {
        private ClientHooks() {}
        public static void firePlayerLogin(Object pc, Object player, Object connection) {}
    }

    public static final class ChunkRenderTypeSet {
        private static final ChunkRenderTypeSet NONE = new ChunkRenderTypeSet();
        public static ChunkRenderTypeSet none() { return NONE; }
        public static ChunkRenderTypeSet of(RenderType... types) { return new ChunkRenderTypeSet(); }
        public boolean contains(RenderType type) { return false; }
    }

    public static final class ModelData {
        public static final ModelData EMPTY = new ModelData();
        public static Builder builder() { return new Builder(); }
        public <T> T get(Object prop) { return null; }
        public static final class Builder {
            public <T> Builder with(Object prop, T value) { return this; }
            public ModelData build() { return EMPTY; }
        }
    }

    public static final class ModelDataManager {
        public static final ModelDataManager EMPTY = new ModelDataManager();
        public ModelData getAt(net.minecraft.core.BlockPos pos) { return ModelData.EMPTY; }
        public void requestRefresh(net.minecraft.world.level.block.entity.BlockEntity be) {}
    }

    public static class BakedModelWrapper<T> {
        protected final T originalModel;
        public BakedModelWrapper(T originalModel) { this.originalModel = originalModel; }
    }

    public static final class NamedGuiOverlay {
        private final Identifier id;
        public NamedGuiOverlay(Identifier id) { this.id = id; }
        public Identifier id() { return id; }
    }

    public enum VanillaGuiOverlay {
        VIGNETTE("vignette"),
        PLAYER_HEALTH("player_health"),
        FOOD_LEVEL("food_level"),
        MOUNT_HEALTH("mount_health"),
        AIR_LEVEL("air_level"),
        HOTBAR("hotbar");
        private final Identifier id;
        VanillaGuiOverlay(String name) { this.id = Identifier.withDefaultNamespace(name); }
        public Identifier id() { return id; }
    }

    public static class ForgeSlider extends net.minecraft.client.gui.components.AbstractSliderButton {
        protected final Component prefix;
        protected final Component suffix;
        protected final double minValue;
        protected final double maxValue;
        protected final double stepSize;
        protected final int precision;
        protected final boolean drawString;

        public ForgeSlider(int x, int y, int width, int height, Component prefix, Component suffix,
                           double minValue, double maxValue, double currentValue, double stepSize, int precision, boolean drawString) {
            super(x, y, width, height, prefix != null ? prefix : Component.empty(),
                    maxValue > minValue ? (currentValue - minValue) / (maxValue - minValue) : 0.0D);
            this.prefix = prefix != null ? prefix : Component.empty();
            this.suffix = suffix != null ? suffix : Component.empty();
            this.minValue = minValue;
            this.maxValue = maxValue;
            this.stepSize = stepSize;
            this.precision = precision;
            this.drawString = drawString;
        }

        public ForgeSlider(int x, int y, int width, int height, Component prefix, Component suffix,
                           double minValue, double maxValue, double currentValue, boolean drawString) {
            this(x, y, width, height, prefix, suffix, minValue, maxValue, currentValue, 1.0D, 0, drawString);
        }

        public double getValue() {
            return minValue + this.value * (maxValue - minValue);
        }

        public int getValueInt() {
            return (int) Math.round(getValue());
        }

        public void setValue(double d) {
            super.setValue(maxValue > minValue ? (d - minValue) / (maxValue - minValue) : 0.0D);
        }

        @Override protected void updateMessage() {}
        @Override protected void applyValue() {}
    }

    public interface FluidTintSource extends net.minecraft.client.color.block.BlockTintSource {
        @Override
        default int color(net.minecraft.world.level.block.state.BlockState state) {
            return -1;
        }
    }

    public static net.minecraft.client.renderer.block.FluidModel.Unbaked createFluidUnbakedModel(
            net.minecraft.client.resources.model.sprite.Material still,
            net.minecraft.client.resources.model.sprite.Material flowing,
            net.minecraft.client.resources.model.sprite.Material overlay,
            FluidTintSource tint
    ) {
        return new net.minecraft.client.renderer.block.FluidModel.Unbaked(
                still,
                flowing,
                overlay,
                tint != null ? tint : state -> -1
        );
    }
    public abstract static class DelegateBlockStateModel implements DynamicBlockStateModel {
        protected final net.minecraft.client.renderer.block.dispatch.BlockStateModel delegate;

        protected DelegateBlockStateModel(net.minecraft.client.renderer.block.dispatch.BlockStateModel delegate) {
            this.delegate = delegate;
        }

        @Override
        public void collectParts(
                net.minecraft.client.renderer.block.BlockAndTintGetter level,
                net.minecraft.core.BlockPos pos,
                net.minecraft.world.level.block.state.BlockState state,
                net.minecraft.util.RandomSource random,
                java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts
        ) {
            io.github.mcbridge.shim.mc.LegacyClientShims.collectBlockStateModelParts(delegate, level, pos, state, random, parts);
        }

        @Override
        public void collectParts(
                net.minecraft.util.RandomSource random,
                java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts
        ) {
            if (delegate != null) {
                delegate.collectParts(random, parts);
            }
        }

        @Override
        public net.minecraft.client.resources.model.sprite.Material.Baked particleMaterial() {
            return delegate != null ? delegate.particleMaterial() : null;
        }

        @Override
        public int materialFlags() {
            return delegate != null ? delegate.materialFlags() : 0;
        }
    }

    public interface DynamicBlockStateModel extends net.minecraft.client.renderer.block.dispatch.BlockStateModel {
        void collectParts(
                net.minecraft.client.renderer.block.BlockAndTintGetter level,
                net.minecraft.core.BlockPos pos,
                net.minecraft.world.level.block.state.BlockState state,
                net.minecraft.util.RandomSource random,
                java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts
        );

        @Override
        default void collectParts(
                net.minecraft.util.RandomSource random,
                java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts
        ) {}

        @Override
        default void emitQuads(
                net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter emitter,
                net.minecraft.client.renderer.block.BlockAndTintGetter blockView,
                net.minecraft.core.BlockPos pos,
                net.minecraft.world.level.block.state.BlockState state,
                net.minecraft.util.RandomSource random,
                java.util.function.Predicate<net.minecraft.core.Direction> cullTest
        ) {
            java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts = new java.util.ArrayList<>();
            this.collectParts(blockView, pos, state, random, parts);
            for (net.minecraft.client.renderer.block.dispatch.BlockStateModelPart part : parts) {
                if (part != null) {
                    part.emitQuads(emitter, cullTest);
                }
            }
        }
    }

    public static final class ComposedModelState implements net.minecraft.client.renderer.block.dispatch.ModelState {
        private final net.minecraft.client.renderer.block.dispatch.ModelState parent;
        private final com.mojang.math.Transformation transform;

        public ComposedModelState(
                net.minecraft.client.renderer.block.dispatch.ModelState parent,
                com.mojang.math.Transformation transform
        ) {
            this.parent = parent;
            this.transform = transform;
        }

        @Override
        public com.mojang.math.Transformation transformation() {
            com.mojang.math.Transformation base = parent != null
                    ? parent.transformation()
                    : com.mojang.math.Transformation.IDENTITY;
            if (base == null) {
                base = com.mojang.math.Transformation.IDENTITY;
            }
            return transform != null ? base.compose(transform) : base;
        }
    }

    public record ExtraFaceData(int color, int blockLight, int skyLight, boolean ambientOcclusion) {
        public static final ExtraFaceData DEFAULT = new ExtraFaceData(0xFFFFFFFF, 0, 0, true);

        public ExtraFaceData(int color, int lightEmission, boolean ambientOcclusion) {
            this(color, lightEmission, lightEmission, ambientOcclusion);
        }
    }

    public interface CustomUnbakedBlockStateModel
            extends net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel {
        @Override
        com.mojang.serialization.MapCodec<? extends CustomUnbakedBlockStateModel> codec();
    }

    public static final class StandaloneModelKey<T> {
        private final Identifier id;
        private final String debugName;
        private volatile Object fabricKey;

        public StandaloneModelKey(Identifier id) {
            this.id = id;
            this.debugName = String.valueOf(id);
        }

        public StandaloneModelKey(net.minecraft.client.resources.model.ModelDebugName debugName) {
            this.id = null;
            this.debugName = debugName != null ? debugName.debugName() : "standalone";
        }

        public Identifier id() {
            return id;
        }

        public Object fabricKey() {
            Object existing = fabricKey;
            if (existing == null) {
                synchronized (this) {
                    existing = fabricKey;
                    if (existing == null) {
                        existing = io.github.mcbridge.shim.mc.LegacyClientShims.FabricModelLoadingBridge
                                .createExtraModelKey(debugName);
                        fabricKey = existing;
                    }
                }
            }
            return existing;
        }
    }

    public interface UnbakedStandaloneModel<T>
            extends net.minecraft.client.resources.model.ResolvableModel {
        T bake(net.minecraft.client.resources.model.ModelBaker baker);
    }

    public static final class SimpleUnbakedStandaloneModel<T> implements UnbakedStandaloneModel<T> {
        private final Identifier modelId;
        private final java.util.function.BiFunction<
                net.minecraft.client.resources.model.ResolvedModel,
                net.minecraft.client.resources.model.ModelBaker,
                T> bakerFn;

        private SimpleUnbakedStandaloneModel(
                Identifier modelId,
                java.util.function.BiFunction<
                        net.minecraft.client.resources.model.ResolvedModel,
                        net.minecraft.client.resources.model.ModelBaker,
                        T> bakerFn
        ) {
            this.modelId = modelId;
            this.bakerFn = bakerFn;
        }

        public static SimpleUnbakedStandaloneModel<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart>
        simpleModelWrapper(Identifier id) {
            return new SimpleUnbakedStandaloneModel<>(id, (resolved, baker) ->
                    id != null && baker != null
                            ? net.minecraft.client.resources.model.SimpleModelWrapper.bake(
                                    baker, id, net.minecraft.client.renderer.block.dispatch.BlockModelRotation.IDENTITY)
                            : null);
        }

        public static SimpleUnbakedStandaloneModel<net.minecraft.client.resources.model.geometry.QuadCollection>
        quadCollection(Identifier id) {
            return new SimpleUnbakedStandaloneModel<>(id, (resolved, baker) -> {
                if (resolved == null || baker == null) {
                    return net.minecraft.client.resources.model.geometry.QuadCollection.EMPTY;
                }
                return resolved.bakeTopGeometry(
                        resolved.getTopTextureSlots(),
                        baker,
                        net.minecraft.client.renderer.block.dispatch.BlockModelRotation.IDENTITY);
            });
        }

        @Override
        public void resolveDependencies(net.minecraft.client.resources.model.ResolvableModel.Resolver resolver) {
            if (modelId != null && resolver != null) {
                resolver.markDependency(modelId);
            }
        }

        @Override
        public T bake(net.minecraft.client.resources.model.ModelBaker baker) {
            if (baker == null || modelId == null || bakerFn == null) {
                return null;
            }
            net.minecraft.client.resources.model.ResolvedModel resolved = baker.getModel(modelId);
            return bakerFn.apply(resolved, baker);
        }
    }
    public interface CustomBlockOutlineRenderer {}
    public interface CustomWeatherEffectRenderer {}
    public interface CustomSkyboxRenderer {}
    public static final class CustomEnvironmentEffectsRendererManager {
        public static CustomWeatherEffectRenderer getCustomWeatherEffectRenderer(Identifier id) { return null; }
    }
    public interface IMapDecorationRenderer {}
    public interface MapDecorationRenderStateModifier {}

    public static net.minecraft.client.KeyMapping createKeyMapping(
            String description,
            IKeyConflictContext context,
            com.mojang.blaze3d.platform.InputConstants.Type type,
            int keyCode,
            net.minecraft.client.KeyMapping.Category category
    ) {
        com.mojang.blaze3d.platform.InputConstants.Type resolvedType =
                type != null ? type : com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD;
        return new net.minecraft.client.KeyMapping(
                description,
                resolvedType,
                LegacyClientShims.translateLegacyKeyCode(resolvedType, keyCode),
                category != null ? category : net.minecraft.client.KeyMapping.Category.MISC
        );
    }

    public static net.minecraft.client.KeyMapping createKeyMapping(
            String description,
            IKeyConflictContext context,
            com.mojang.blaze3d.platform.InputConstants.Key key,
            net.minecraft.client.KeyMapping.Category category
    ) {
        com.mojang.blaze3d.platform.InputConstants.Type resolvedType = key != null
                ? key.getType()
                : com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD;
        int code = key != null ? key.getValue() : com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue();
        return new net.minecraft.client.KeyMapping(
                description,
                resolvedType,
                LegacyClientShims.clampValidKeyCode(resolvedType, code),
                category != null ? category : net.minecraft.client.KeyMapping.Category.MISC
        );
    }

    public static net.minecraft.client.KeyMapping createKeyMapping(
            String description,
            IKeyConflictContext context,
            KeyModifier modifier,
            com.mojang.blaze3d.platform.InputConstants.Key key,
            net.minecraft.client.KeyMapping.Category category
    ) {
        return createKeyMapping(description, context, key, category);
    }

    public static net.minecraft.client.KeyMapping createKeyMapping(
            String description,
            IKeyConflictContext context,
            KeyModifier modifier,
            com.mojang.blaze3d.platform.InputConstants.Type type,
            int keyCode,
            net.minecraft.client.KeyMapping.Category category
    ) {
        return createKeyMapping(description, context, type, keyCode, category);
    }

    public static net.minecraft.client.KeyMapping createKeyMappingLegacy(
            String description,
            IKeyConflictContext context,
            com.mojang.blaze3d.platform.InputConstants.Type type,
            int keyCode,
            String category
    ) {
        return createKeyMapping(description, context, type, keyCode, net.minecraft.client.KeyMapping.Category.MISC);
    }

    public static net.minecraft.client.KeyMapping createKeyMappingLegacy(
            String description,
            IKeyConflictContext context,
            KeyModifier modifier,
            com.mojang.blaze3d.platform.InputConstants.Type type,
            int keyCode,
            String category
    ) {
        return createKeyMapping(description, context, type, keyCode, net.minecraft.client.KeyMapping.Category.MISC);
    }
}
