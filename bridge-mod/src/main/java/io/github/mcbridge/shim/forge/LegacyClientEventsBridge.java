package io.github.mcbridge.shim.forge;

import io.github.mcbridge.shim.forge.LegacyModBusEventsBridge.Event;
import io.github.mcbridge.shim.forge.LegacyModBusEventsBridge.ICancellableEvent;
import io.github.mcbridge.shim.mc.LegacyClientShims;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Client-only Forge/NeoForge event hierarchy isolated from physical dedicated server classloading.
 */
public final class LegacyClientEventsBridge {

    private LegacyClientEventsBridge() {}

    public static class ClientTickEvent extends Event {
        public static class Pre extends ClientTickEvent {}
        public static class Post extends ClientTickEvent {}
    }

    public static class MovementInputUpdateEvent extends Event {
        private final Player entity;
        private final Object input;
        public MovementInputUpdateEvent(Player player, Object input) { this.entity = player; this.input = input; }
        public Player getEntity() { return entity; }
        public Object getInput() { return input; }
    }

    public static class CalculateDetachedCameraDistanceEvent extends Event {
        private float distance;
        public CalculateDetachedCameraDistanceEvent(float d) { this.distance = d; }
        public float getDistance() { return distance; }
        public void setDistance(float d) { this.distance = d; }
    }

    public static class CalculatePlayerTurnEvent extends Event {
        private double mouseSensitivity;
        public double getMouseSensitivity() { return mouseSensitivity; }
        public void setMouseSensitivity(double v) { this.mouseSensitivity = v; }
    }

    public static class ComputeFovModifierEvent extends Event {
        private float newFovModifier = 1.0F;
        public float getNewFovModifier() { return newFovModifier; }
        public void setNewFovModifier(float v) { this.newFovModifier = v; }
        public Player getPlayer() { return null; }
    }

    public static class CustomizeGuiOverlayEvent extends Event {
        public static class BossEventProgress extends CustomizeGuiOverlayEvent implements ICancellableEvent {
            private int increment = 19;
            public int getIncrement() { return increment; }
            public void setIncrement(int inc) { this.increment = inc; }
        }
    }

    public static final class EntityRenderersEvent {
        public static class RegisterLayerDefinitions extends Event {
            public void registerLayerDefinition(
                    net.minecraft.client.model.geom.ModelLayerLocation layerLocation,
                    Supplier<net.minecraft.client.model.geom.builders.LayerDefinition> supplier
            ) {
                try {
                    LegacyClientShims.FabricClientRenderingBridge.registerModelLayer(layerLocation, supplier);
                } catch (Throwable ignored) {
                }
            }

            public void registerLayerDefinition(Object layerLocation, Supplier<?> supplier) {
                if (layerLocation instanceof net.minecraft.client.model.geom.ModelLayerLocation loc && supplier != null) {
                    registerLayerDefinition(
                            loc,
                            () -> {
                                Object val = supplier.get();
                                return val instanceof net.minecraft.client.model.geom.builders.LayerDefinition ld ? ld : null;
                            }
                    );
                }
            }
        }
        public static class RegisterRenderers extends Event {
            public void registerEntityRenderer(
                    net.minecraft.world.entity.EntityType<?> type,
                    net.minecraft.client.renderer.entity.EntityRendererProvider<?> provider
            ) {
                try {
                    LegacyClientShims.FabricClientRenderingBridge.registerEntityRenderer(type, provider);
                } catch (Throwable ignored) {
                }
            }
            public void registerBlockEntityRenderer(
                    net.minecraft.world.level.block.entity.BlockEntityType<?> type,
                    net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider<?, ?> provider
            ) {
                try {
                    LegacyClientShims.FabricClientRenderingBridge.registerBlockEntityRenderer(type, provider);
                } catch (Throwable ignored) {
                }
            }
            public void registerEntityRenderer(Object type, Object provider) {
                if (type instanceof net.minecraft.world.entity.EntityType<?> et
                        && provider instanceof net.minecraft.client.renderer.entity.EntityRendererProvider<?> erp) {
                    registerEntityRenderer(et, erp);
                }
            }
            public void registerBlockEntityRenderer(Object type, Object provider) {
                if (type instanceof net.minecraft.world.level.block.entity.BlockEntityType<?> bet
                        && provider instanceof net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider<?, ?> berp) {
                    registerBlockEntityRenderer(bet, berp);
                }
            }
        }
        public static class AddLayers extends Event {
            private final java.util.Map<net.minecraft.world.entity.EntityType<?>, net.minecraft.client.renderer.entity.EntityRenderer<?, ?>> renderers =
                    new java.util.HashMap<>();

            public <T extends LivingEntityRenderer<?, ?, ?>> T getSkin(Object skinName) { return null; }
            public net.minecraft.client.renderer.entity.EntityRenderer<?, ?> getSkin(net.minecraft.world.entity.player.PlayerModelType skinName) { return null; }
            public <T extends LivingEntityRenderer<?, ?, ?>> T getRenderer(net.minecraft.world.entity.EntityType<?> entityType) { return null; }
            public net.minecraft.client.renderer.entity.EntityRenderer<?, ?> getEntityRenderer(net.minecraft.world.entity.EntityType<?> entityType) { return null; }
            public <T extends LivingEntityRenderer<?, ?, ?>> T getRenderer(Object entityType) { return null; }
            public java.util.Set<net.minecraft.world.entity.EntityType<?>> getEntityTypes() { return renderers.keySet(); }
            public java.util.Set<?> getSkins() { return java.util.Set.of(); }

            public net.minecraft.client.model.geom.EntityModelSet getEntityModels() {
                return LegacyClientShims.getEntityModels(net.minecraft.client.Minecraft.getInstance());
            }

            public net.minecraft.client.renderer.entity.EntityRendererProvider.Context getContext() {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher =
                        mc != null ? mc.getEntityRenderDispatcher() : null;
                net.minecraft.server.packs.resources.ResourceManager rm =
                        mc != null ? mc.getResourceManager() : null;
                return LegacyClientShims.createEntityRendererContext(
                        dispatcher,
                        LegacyClientShims.getItemRenderer(mc),
                        LegacyClientShims.getBlockRenderer(mc),
                        LegacyClientShims.getItemInHandRenderer(dispatcher),
                        rm,
                        getEntityModels(),
                        mc != null ? mc.font : null
                );
            }
        }
    }

    public static class RegisterKeyMappingsEvent extends Event {
        public void register(KeyMapping mapping) {}
        public void registerCategory(KeyMapping.Category category) {}
    }

    public static class RegisterDimensionSpecialEffectsEvent extends Event {
        private static final java.util.Map<net.minecraft.resources.Identifier, LegacyClientShims.DimensionSpecialEffects>
                REGISTERED = new java.util.concurrent.ConcurrentHashMap<>();

        public void register(
                net.minecraft.resources.Identifier dimensionEffects,
                LegacyClientShims.DimensionSpecialEffects effects
        ) {
            if (dimensionEffects != null && effects != null) {
                REGISTERED.put(dimensionEffects, effects);
            }
        }

        public static java.util.Map<net.minecraft.resources.Identifier, LegacyClientShims.DimensionSpecialEffects> getRegistered() {
            return REGISTERED;
        }
    }

    public static class RegisterParticleProvidersEvent extends Event {
        public void registerSpriteSet(
                net.minecraft.core.particles.ParticleType<?> type,
                LegacyClientShims.ParticleSpriteRegistration registration
        ) {}
        public void registerSpriteSet(
                net.minecraft.core.particles.ParticleType<?> type,
                net.minecraft.client.particle.ParticleResources.SpriteParticleRegistration<?> registration
        ) {}
        public void registerSpriteSet(Object type, Object spriteSet) {}
        public <T extends net.minecraft.core.particles.ParticleOptions> void registerSpecial(
                net.minecraft.core.particles.ParticleType<T> type,
                net.minecraft.client.particle.ParticleProvider<T> provider
        ) {}
        public void registerSpecial(Object type, Object provider) {}
    }

    public static class RegisterMenuScreensEvent extends Event {
        public void register(
                net.minecraft.world.inventory.MenuType<?> menuType,
                net.minecraft.client.gui.screens.MenuScreens.ScreenConstructor<?, ?> constructor
        ) {}
        public void register(Object menuType, Object screenConstructor) {}
    }

    public static class RegisterClientTooltipComponentFactoriesEvent extends Event {
        public void register(Class<?> type, Function<?, ?> factory) {}
    }

    public static final class RegisterColorHandlersEvent {
        public static class Item extends Event {
            public void register(LegacyClientShims.ItemColor color, net.minecraft.world.level.ItemLike... items) {}
            public void register(LegacyClientShims.ItemColor color, Object... items) {}
        }
        public static class Block extends Event {
            public void register(LegacyClientShims.BlockColor color, net.minecraft.world.level.block.Block... blocks) {}
            public void register(Object color, net.minecraft.world.level.block.Block... blocks) {}
        }
        public static class BlockTintSources extends Event {
            public void register(List<Object> sources, net.minecraft.world.level.block.Block... blocks) {
                try {
                    LegacyClientShims.FabricClientRenderingBridge.registerBlockTintSources(sources, blocks);
                } catch (Throwable ignored) {
                }
            }
            public net.minecraft.client.color.block.BlockColors getBlockColors() {
                try {
                    net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                    return mc != null ? mc.getBlockColors() : null;
                } catch (Throwable ignored) {
                    return null;
                }
            }
        }
        public static class ItemTintSources extends Event {
            public void register(Identifier name, com.mojang.serialization.MapCodec<?> codec) {
                register(name, (Object) codec);
            }
            @SuppressWarnings({"unchecked", "rawtypes"})
            public void register(Identifier name, Object codec) {
                if (name == null || codec == null) {
                    return;
                }
                com.mojang.serialization.MapCodec<?> mapCodec =
                        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.unwrapMapCodec(codec);
                if (mapCodec != null) {
                    try {
                        ((net.minecraft.util.ExtraCodecs.LateBoundIdMapper)
                                net.minecraft.client.color.item.ItemTintSources.ID_MAPPER)
                                .put(name, mapCodec);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    public static class RegisterGuiLayersEvent extends Event {
        public void registerAboveAll(Identifier id, LegacyClientExtensionsAndGuiBridge.GuiLayer layer) {}
        public void registerAboveAll(Identifier id, LegacyClientShims.LayeredDraw.Layer layer) {}
        public void registerBelowAll(Identifier id, LegacyClientExtensionsAndGuiBridge.GuiLayer layer) {}
        public void registerBelowAll(Identifier id, LegacyClientShims.LayeredDraw.Layer layer) {}
        public void registerAbove(Identifier other, Identifier id, LegacyClientExtensionsAndGuiBridge.GuiLayer layer) {}
        public void registerAbove(Identifier other, Identifier id, LegacyClientShims.LayeredDraw.Layer layer) {}
        public void registerBelow(Identifier other, Identifier id, LegacyClientExtensionsAndGuiBridge.GuiLayer layer) {}
        public void registerBelow(Identifier other, Identifier id, LegacyClientShims.LayeredDraw.Layer layer) {}
        public void registerAboveAll(Identifier id, Object layer) {}
        public void registerBelowAll(Identifier id, Object layer) {}
        public void registerAbove(Identifier other, Identifier id, Object layer) {}
        public void registerBelow(Identifier other, Identifier id, Object layer) {}
    }

    public static class RegisterItemDecorationsEvent extends Event {
        public void register(
                net.minecraft.world.level.ItemLike item,
                LegacyClientExtensionsAndGuiBridge.IItemDecorator decorator
        ) {}
        public void register(Object item, Object decorator) {}
    }

    public static class RegisterRenderBuffersEvent extends Event {
        public void registerRenderBuffer(Object renderType) {}
    }

    public static class RegisterRenderPipelinesEvent extends Event {
        public void registerPipeline(Object pipeline) {}
        public void registerPipeline(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline) {}
    }

    @SuppressWarnings("unchecked")
    public static class RegisterItemModelsEvent extends Event {
        public void register(Identifier id, com.mojang.serialization.MapCodec<?> codec) {
            register(id, (Object) codec);
        }

        public void register(Identifier id, Object codec) {
            if (id != null && codec != null) {
                com.mojang.serialization.MapCodec<?> mc =
                        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.unwrapMapCodec(codec);
                if (mc != null) {
                    try {
                        ((net.minecraft.util.ExtraCodecs.LateBoundIdMapper)
                                net.minecraft.client.renderer.item.ItemModels.ID_MAPPER)
                                .put(id, mc);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    public static class RegisterBlockStateModels extends Event {
        public void registerModel(Identifier id, com.mojang.serialization.MapCodec<?> codec) {
            registerModel(id, (Object) codec);
        }

        public void registerModel(Identifier id, Object codec) {
            if (id != null && codec != null) {
                com.mojang.serialization.MapCodec<?> mc =
                        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.unwrapMapCodec(codec);
                if (mc != null) {
                    try {
                        net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel.register(
                                id,
                                (com.mojang.serialization.MapCodec<? extends net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel>) mc
                        );
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    public static class RegisterConditionalItemModelPropertyEvent extends Event {
        public void register(Identifier id, com.mojang.serialization.MapCodec<?> codec) {
            register(id, (Object) codec);
        }

        public void register(Identifier id, Object codec) {
            if (id != null && codec != null) {
                com.mojang.serialization.MapCodec<?> mc =
                        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.unwrapMapCodec(codec);
                if (mc != null) {
                    try {
                        ((net.minecraft.util.ExtraCodecs.LateBoundIdMapper)
                                net.minecraft.client.renderer.item.properties.conditional.ConditionalItemModelProperties.ID_MAPPER)
                                .put(id, mc);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    public static class RegisterRangeSelectItemModelPropertyEvent extends Event {
        public void register(Identifier id, com.mojang.serialization.MapCodec<?> codec) {
            register(id, (Object) codec);
        }

        public void register(Identifier id, Object codec) {
            if (id != null && codec != null) {
                com.mojang.serialization.MapCodec<?> mc =
                        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.unwrapMapCodec(codec);
                if (mc != null) {
                    try {
                        ((net.minecraft.util.ExtraCodecs.LateBoundIdMapper)
                                net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperties.ID_MAPPER)
                                .put(id, mc);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    public static class RegisterSelectItemModelPropertyEvent extends Event {
        public void register(
                Identifier id,
                net.minecraft.client.renderer.item.properties.select.SelectItemModelProperty.Type<?, ?> type
        ) {
            register(id, (Object) type);
        }

        public void register(Identifier id, Object type) {
            if (id != null && type != null) {
                try {
                    ((net.minecraft.util.ExtraCodecs.LateBoundIdMapper)
                            net.minecraft.client.renderer.item.properties.select.SelectItemModelProperties.ID_MAPPER)
                            .put(id, type);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    public static class RegisterSpecialModelRendererEvent extends Event {
        public void register(Identifier id, com.mojang.serialization.MapCodec<?> codec) {
            register(id, (Object) codec);
        }

        public void register(Identifier id, Object codec) {
            if (id != null && codec != null) {
                com.mojang.serialization.MapCodec<?> mc =
                        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.unwrapMapCodec(codec);
                if (mc != null) {
                    try {
                        ((net.minecraft.util.ExtraCodecs.LateBoundIdMapper)
                                net.minecraft.client.renderer.special.SpecialModelRenderers.ID_MAPPER)
                                .put(id, mc);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    public static class RegisterTextureAtlasesEvent extends Event {
        public void register(Object config) {}
    }

    public static class RegisterDebugEntriesEvent extends Event {}
    public static class RegisterDebugRenderersEvent extends Event {}
    public static class RegisterFluidModelsEvent extends Event {
        public void register(Object unbaked, Fluid fluid) {}
    }
    public static class RegisterCustomEnvironmentEffectRendererEvent extends Event {}
    public static class RegisterPictureInPictureRenderersEvent extends Event {}
    public static class RegisterMapDecorationRenderersEvent extends Event {
        public void register(
                net.minecraft.world.level.saveddata.maps.MapDecorationType type,
                LegacyClientExtensionsAndGuiBridge.IMapDecorationRenderer renderer
        ) {}
    }
    public static class RegisterRenderStateModifiersEvent extends Event {
        public void registerMapDecorationModifier(
                net.minecraft.resources.ResourceKey<?> key,
                LegacyClientExtensionsAndGuiBridge.MapDecorationRenderStateModifier modifier
        ) {}
    }

    public static class AddClientReloadListenersEvent extends Event {
        public void addListener(Identifier id, Object listener) {
            io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.registerFabricReloadListener(
                    net.minecraft.server.packs.PackType.CLIENT_RESOURCES,
                    id,
                    listener
            );
        }
        public void addListener(Identifier id, net.minecraft.server.packs.resources.PreparableReloadListener listener) {
            addListener(id, (Object) listener);
        }
    }

    public static class RegisterClientReloadListenersEvent extends Event {
        public void registerReloadListener(Object listener) {
            io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.registerFabricReloadListener(
                    net.minecraft.server.packs.PackType.CLIENT_RESOURCES,
                    null,
                    listener
            );
        }
        public void registerReloadListener(net.minecraft.server.packs.resources.PreparableReloadListener listener) {
            registerReloadListener((Object) listener);
        }
    }

    public static class ClientPlayerNetworkEvent extends Event {
        public static class LoggingIn extends ClientPlayerNetworkEvent {}
        public static class LoggingOut extends ClientPlayerNetworkEvent {}
    }

    public static class ClientResourceLoadFinishedEvent extends Event {}
    public static class RecipesReceivedEvent extends Event {}

    public static class ModelEvent extends Event {
        public static class ModifyBakingResult extends ModelEvent {}
        public static class RegisterAdditional extends ModelEvent {
            public void register(Object modelLocation) {}
        }
        public static class RegisterStandalone extends ModelEvent {
            private static final java.util.Map<
                    LegacyClientExtensionsAndGuiBridge.StandaloneModelKey<?>,
                    LegacyClientExtensionsAndGuiBridge.UnbakedStandaloneModel<?>> REGISTERED =
                    new java.util.concurrent.ConcurrentHashMap<>();

            public <T> void register(
                    LegacyClientExtensionsAndGuiBridge.StandaloneModelKey<T> key,
                    LegacyClientExtensionsAndGuiBridge.UnbakedStandaloneModel<T> model
            ) {
                if (key != null && model != null) {
                    REGISTERED.put(key, model);
                }
            }

            public void register(Object key, Object model) {
                if (key instanceof LegacyClientExtensionsAndGuiBridge.StandaloneModelKey<?> k
                        && model instanceof LegacyClientExtensionsAndGuiBridge.UnbakedStandaloneModel<?> m) {
                    REGISTERED.put(k, m);
                }
            }

            public static java.util.Map<
                    LegacyClientExtensionsAndGuiBridge.StandaloneModelKey<?>,
                    LegacyClientExtensionsAndGuiBridge.UnbakedStandaloneModel<?>> registeredEntries() {
                return java.util.Collections.unmodifiableMap(REGISTERED);
            }
        }
    }

    public static class InputEvent extends Event {
        public static class Key extends InputEvent {}
        public static final class MouseButton {
            public static class Pre extends InputEvent implements ICancellableEvent {}
            public static class Post extends InputEvent {}
        }
    }

    public static class RenderLevelStageEvent extends Event {
        public enum Stage { AFTER_SKY, AFTER_ENTITIES, AFTER_TRANSLUCENT_BLOCKS, AFTER_WEATHER, AFTER_LEVEL }
        public Stage getStage() { return Stage.AFTER_ENTITIES; }
        public PoseStack getPoseStack() { return new PoseStack(); }
        public static class AfterWeather extends RenderLevelStageEvent {}
        public static class AfterOpaqueFeatures extends RenderLevelStageEvent {}
    }

    public static class RenderLivingEvent extends Event {
        private final LivingEntity entity;
        private final LivingEntityRenderer<?, ?, ?> renderer;
        private final float partialTick;
        private final PoseStack poseStack;
        private final LegacyClientShims.MultiBufferSource multiBufferSource;
        private final int packedLight;

        public RenderLivingEvent() {
            this(null, null, 0.0F, null, null, 15728880);
        }

        public RenderLivingEvent(
                LivingEntity entity,
                LivingEntityRenderer<?, ?, ?> renderer,
                float partialTick,
                PoseStack poseStack,
                LegacyClientShims.MultiBufferSource multiBufferSource,
                int packedLight
        ) {
            this.entity = entity;
            this.renderer = renderer;
            this.partialTick = partialTick;
            this.poseStack = poseStack;
            this.multiBufferSource = multiBufferSource;
            this.packedLight = packedLight;
        }

        public LivingEntity getEntity() { return entity; }
        public LivingEntityRenderer<?, ?, ?> getRenderer() { return renderer; }
        public PoseStack getPoseStack() { return poseStack != null ? poseStack : new PoseStack(); }
        public float getPartialTick() { return partialTick; }
        public LegacyClientShims.MultiBufferSource getMultiBufferSource() {
            return multiBufferSource != null
                    ? multiBufferSource
                    : LegacyClientShims.MultiBufferSource.immediate(null);
        }
        public int getPackedLight() { return packedLight; }

        public static class Pre extends RenderLivingEvent implements ICancellableEvent {
            public Pre() { super(); }
            public Pre(
                    LivingEntity entity,
                    LivingEntityRenderer<?, ?, ?> renderer,
                    float partialTick,
                    PoseStack poseStack,
                    LegacyClientShims.MultiBufferSource multiBufferSource,
                    int packedLight
            ) {
                super(entity, renderer, partialTick, poseStack, multiBufferSource, packedLight);
            }
        }

        public static class Post extends RenderLivingEvent {
            public Post() { super(); }
            public Post(
                    LivingEntity entity,
                    LivingEntityRenderer<?, ?, ?> renderer,
                    float partialTick,
                    PoseStack poseStack,
                    LegacyClientShims.MultiBufferSource multiBufferSource,
                    int packedLight
            ) {
                super(entity, renderer, partialTick, poseStack, multiBufferSource, packedLight);
            }
        }
    }

    public static final class RenderPlayerEvent {
        public static class Pre extends Event implements ICancellableEvent {
            public Player getEntity() { return null; }
        }
        public static class Post extends Event {
            public Player getEntity() { return null; }
        }
    }

    public static class RenderArmEvent extends Event implements ICancellableEvent {}
    public static class RenderHandEvent extends Event implements ICancellableEvent {}
    public static class RenderNameTagEvent extends Event {}

    public static class RenderFrameEvent extends Event {
        public static class Pre extends RenderFrameEvent {}
        public static class Post extends RenderFrameEvent {}
    }

    public static class RenderGuiEvent extends Event {
        public static class Pre extends RenderGuiEvent implements ICancellableEvent {}
    }

    public static class RenderGuiLayerEvent extends Event {
        public static class Pre extends RenderGuiLayerEvent implements ICancellableEvent {}
        public static class Post extends RenderGuiLayerEvent {}
    }

    public static class RenderGuiOverlayEvent extends Event {
        public static class Pre extends RenderGuiOverlayEvent implements ICancellableEvent {}
        public static class Post extends RenderGuiOverlayEvent {}
    }

    public static class RenderHighlightEvent extends Event implements ICancellableEvent {
        public static class Block extends RenderHighlightEvent {}
        public static class Entity extends RenderHighlightEvent {}
    }

    public static class ExtractLevelRenderStateEvent extends Event {}
    public static class ExtractBlockOutlineRenderStateEvent extends Event implements ICancellableEvent {}
    public static class SubmitCustomGeometryEvent extends Event {}

    public static class ViewportEvent extends Event {
        public static class ComputeCameraAngles extends ViewportEvent {
            private float yaw, pitch, roll;
            public float getYaw() { return yaw; }
            public void setYaw(float y) { this.yaw = y; }
            public float getPitch() { return pitch; }
            public void setPitch(float p) { this.pitch = p; }
            public float getRoll() { return roll; }
            public void setRoll(float r) { this.roll = r; }
        }
        public static class ComputeFogColor extends ViewportEvent {
            private float red, green, blue;
            public void setRed(float r) { this.red = r; }
            public void setGreen(float g) { this.green = g; }
            public void setBlue(float b) { this.blue = b; }
        }
        public static class ComputeFov extends ViewportEvent {
            private float fov;
            public float getFOV() { return fov; }
            public void setFOV(float f) { this.fov = f; }
        }
        public static class RenderFog extends ViewportEvent implements ICancellableEvent {
            public void setNearPlaneDistance(float d) {}
            public void setFarPlaneDistance(float d) {}
        }
    }

    public static class ScreenEvent extends Event {
        private final Screen screen;
        public ScreenEvent(Screen screen) { this.screen = screen; }
        public Screen getScreen() { return screen; }
        public static class Opening extends ScreenEvent implements ICancellableEvent {
            private Screen newScreen;
            public Opening(Screen current, Screen next) { super(current); this.newScreen = next; }
            public Screen getCurrentScreen() { return getScreen(); }
            public Screen getNewScreen() { return newScreen; }
            public void setNewScreen(Screen s) { this.newScreen = s; }
        }
        public static class Closing extends ScreenEvent { public Closing(Screen s) { super(s); } }
        public static final class Init {
            public static class Post extends ScreenEvent {
                public Post(Screen s) { super(s); }
                public void addListener(Object widget) {}
            }
        }
        public static final class Render {
            public static class Post extends ScreenEvent { public Post(Screen s) { super(s); } }
        }
        public static final class MouseButtonPressed {
            public static class Pre extends ScreenEvent implements ICancellableEvent {
                private final double mouseX, mouseY;
                private final int button;
                public Pre(Screen s, double x, double y, int btn) { super(s); this.mouseX = x; this.mouseY = y; this.button = btn; }
                public double getMouseX() { return mouseX; }
                public double getMouseY() { return mouseY; }
                public int getButton() { return button; }
            }
        }
        public static final class KeyPressed {
            public static class Pre extends ScreenEvent implements ICancellableEvent { public Pre(Screen s) { super(s); } }
            public static class Post extends ScreenEvent implements ICancellableEvent { public Post(Screen s) { super(s); } }
        }
    }

    public static class RenderTooltipEvent extends Event {
        public static class Color extends RenderTooltipEvent implements ICancellableEvent {}
    }

    public static class RegisterClientCommandsEvent extends Event {
        private final Object dispatcher;
        public RegisterClientCommandsEvent(Object dispatcher) { this.dispatcher = dispatcher; }
        @SuppressWarnings("unchecked")
        public <T> T getDispatcher() { return (T) dispatcher; }
    }

    public static class RegisterShadersEvent extends Event {
        public void registerShader(Object shader, java.util.function.Consumer<Object> loadedCallback) {}
    }

    public static class InteractionKeyMappingTriggered extends Event implements ICancellableEvent {
        public int getHand() { return 0; }
        public boolean isAttack() { return false; }
        public boolean isUseItem() { return false; }
        public boolean isPickBlock() { return false; }
    }

    public static class GatherEffectScreenTooltipsEvent extends Event {}

    public static class RegisterClientExtensionsEvent extends Event {
        public void registerItem(
                LegacyClientExtensionsAndGuiBridge.IClientItemExtensions extensions,
                net.minecraft.world.item.Item... items
        ) {}
        public void registerItem(
                LegacyClientExtensionsAndGuiBridge.IClientItemExtensions extensions,
                net.minecraft.core.Holder<?>... items
        ) {}
        public void registerBlock(
                LegacyClientExtensionsAndGuiBridge.IClientBlockExtensions extensions,
                Block... blocks
        ) {}
        public void registerFluidType(
                LegacyClientExtensionsAndGuiBridge.IClientFluidTypeExtensions extensions,
                LegacyCapabilitiesAndRegistryBridge.FluidType... fluidTypes
        ) {}
        public void registerFluidType(
                LegacyClientExtensionsAndGuiBridge.IClientFluidTypeExtensions extensions,
                Object... fluidTypes
        ) {}
        public void registerMobEffect(
                LegacyClientExtensionsAndGuiBridge.IClientMobEffectExtensions extensions,
                net.minecraft.world.effect.MobEffect... effects
        ) {}
        public void registerItem(Object extensions, Object... items) {}
        public void registerBlock(Object extensions, Block... blocks) {}
        public void registerFluidType(Object extensions, Object... fluidTypes) {}
        public void registerMobEffect(Object extensions, Object... effects) {}
    }
}
