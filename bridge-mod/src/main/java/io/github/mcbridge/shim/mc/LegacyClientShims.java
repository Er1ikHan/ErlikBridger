package io.github.mcbridge.shim.mc;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.function.Function;

/**
 * Client-only Vanilla compatibility shims bridging rendering and UI types removed or redesigned
 * before MC 26.3 ({@code MultiBufferSource}, {@code GuiGraphics}, {@code RenderStateShard},
 * {@code ShaderInstance}, {@code BakedModel}, {@code ItemProperties}, {@code LayeredDraw}).
 *
 * <p>Kept isolated from common/server classes so Fabric physical servers never attempt to load
 * client-only classes.
 */
public final class LegacyClientShims {

    private LegacyClientShims() {}

    private static final VertexConsumer NOOP_VERTEX = new NoopVertexConsumer();

    /** Compatibility replacement for {@code net.minecraft.client.renderer.MultiBufferSource}. */
    public interface MultiBufferSource {
        VertexConsumer getBuffer(RenderType renderType);

        static BufferSource immediate(com.mojang.blaze3d.vertex.ByteBufferBuilder bufferBuilder) {
            return new BufferSource();
        }

        static BufferSource immediate(Object bufferBuilder) {
            return new BufferSource();
        }

        class BufferSource implements MultiBufferSource {
            @Override
            public VertexConsumer getBuffer(RenderType renderType) {
                return NOOP_VERTEX;
            }

            public void endBatch() {}

            public void endBatch(RenderType renderType) {}

            public void endLastBatch() {}
        }
    }

    public static class OutlineBufferSource extends MultiBufferSource.BufferSource {
        public void setColor(int r, int g, int b, int a) {}

        public void endOutlineBatch() {}
    }

    /** Compatibility wrapper bridging 1.20/1.21 {@code GuiGraphics} calls onto 26.3 {@code GuiGraphicsExtractor}. */
    public static final class GuiGraphics {
        private final GuiGraphicsExtractor delegate;
        private final PoseStack poseStack = new PoseStack();

        public GuiGraphics(GuiGraphicsExtractor delegate) {
            this.delegate = delegate;
        }

        public GuiGraphicsExtractor delegate() {
            return delegate;
        }

        public PoseStack pose() {
            return poseStack;
        }

        public int guiWidth() {
            return delegate != null ? delegate.guiWidth() : 0;
        }

        public int guiHeight() {
            return delegate != null ? delegate.guiHeight() : 0;
        }

        public void setColor(float r, float g, float b, float a) {}

        public void flush() {}

        public MultiBufferSource.BufferSource bufferSource() {
            return MultiBufferSource.immediate(null);
        }

        public void enableScissor(int minX, int minY, int maxX, int maxY) {
            if (delegate != null) {
                delegate.enableScissor(minX, minY, maxX, maxY);
            }
        }

        public void disableScissor() {
            if (delegate != null) {
                delegate.disableScissor();
            }
        }

        public void fill(int minX, int minY, int maxX, int maxY, int color) {
            if (delegate != null) {
                delegate.fill(minX, minY, maxX, maxY, color);
            }
        }

        public void fillGradient(int minX, int minY, int maxX, int maxY, int colorFrom, int colorTo) {
            if (delegate != null) {
                delegate.fillGradient(minX, minY, maxX, maxY, colorFrom, colorTo);
            }
        }

        public int drawString(Font font, String text, int x, int y, int color) {
            return drawString(font, text, x, y, color, true);
        }

        public int drawString(Font font, String text, int x, int y, int color, boolean dropShadow) {
            if (delegate != null && font != null && text != null) {
                delegate.text(font, text, x, y, color, dropShadow);
                return x + font.width(text);
            }
            return x;
        }

        public int drawString(Font font, Component text, int x, int y, int color) {
            return drawString(font, text, x, y, color, true);
        }

        public int drawString(Font font, Component text, int x, int y, int color, boolean dropShadow) {
            if (delegate != null && font != null && text != null) {
                delegate.text(font, text, x, y, color, dropShadow);
                return x + font.width(text.getVisualOrderText());
            }
            return x;
        }

        public int drawString(Font font, FormattedCharSequence text, int x, int y, int color, boolean dropShadow) {
            if (delegate != null && font != null && text != null) {
                delegate.text(font, text, x, y, color, dropShadow);
                return x + font.width(text);
            }
            return x;
        }

        public void drawCenteredString(Font font, Component text, int x, int y, int color) {
            if (delegate != null && font != null && text != null) {
                delegate.centeredText(font, text, x, y, color);
            }
        }

        public void drawCenteredString(Font font, FormattedCharSequence text, int x, int y, int color) {
            if (delegate != null && font != null && text != null) {
                delegate.centeredText(font, text, x, y, color);
            }
        }

        public void blit(Identifier atlas, int x, int y, float uOffset, float vOffset, int width, int height, int texWidth, int texHeight) {
            if (delegate != null && atlas != null) {
                delegate.blit(atlas, x, y, x + width, y + height, uOffset / texWidth, (uOffset + width) / texWidth, vOffset / texHeight, (vOffset + height) / texHeight);
            }
        }

        public void blit(Identifier atlas, int x, int y, int blitOffset, float uOffset, float vOffset, int width, int height, int texWidth, int texHeight) {
            blit(atlas, x, y, uOffset, vOffset, width, height, texWidth, texHeight);
        }

        public void blit(Identifier atlas, int x, int y, int width, int height, float uOffset, float vOffset, int uWidth, int vHeight, int texWidth, int texHeight) {
            if (delegate != null && atlas != null) {
                delegate.blit(atlas, x, y, x + width, y + height, uOffset / texWidth, (uOffset + uWidth) / texWidth, vOffset / texHeight, (vOffset + vHeight) / texHeight);
            }
        }

        public void blit(Identifier atlas, int x, int y, int uOffset, int vOffset, int width, int height) {
            blit(atlas, x, y, (float) uOffset, (float) vOffset, width, height, 256, 256);
        }

        public void blitSprite(Identifier sprite, int x, int y, int width, int height) {}

        public void blitSprite(Identifier sprite, int texW, int texH, int u, int v, int x, int y, int width, int height) {}

        public void renderItem(ItemStack stack, int x, int y) {
            if (delegate != null && stack != null) {
                delegate.item(stack, x, y);
            }
        }
    }

    /** Helper redirects for removed static methods on {@code net.minecraft.client.renderer.rendertype.RenderType}. */
    public static final class RenderTypeHelper {
        private RenderTypeHelper() {}

        public static RenderType cutout() {
            return RenderTypes.cutoutMovingBlock();
        }

        public static RenderType gui() {
            return RenderTypes.secondaryBlockOutline();
        }

        public static RenderType debugLineStrip(double width) {
            return RenderTypes.linesTranslucent();
        }

        public static RenderType beaconBeam(Identifier location, boolean affectTranslucent) {
            return RenderTypes.beaconBeam(location, affectTranslucent);
        }

        public static void draw(MeshData meshData) {
            if (meshData != null) {
                meshData.close();
            }
        }

        public static void draw(RenderType self, MeshData meshData) {
            if (meshData != null) {
                meshData.close();
            }
        }

        public static void clearRenderState() {}

        public static void clearRenderState(RenderType self) {}

        public static void setupRenderState(RenderType self) {}

        public static int bufferSize(RenderType self) {
            return 256;
        }

        public static RenderType create(
                String name,
                com.mojang.renderpearl.api.vertex.VertexFormat fmt,
                com.mojang.renderpearl.api.pipeline.PrimitiveTopology mode,
                int bufSize,
                boolean affectsCrumbling,
                boolean sortOnUpload,
                CompositeState state
        ) {
            Identifier tex = state != null && state.texture != null
                    ? state.texture
                    : Identifier.withDefaultNamespace("textures/misc/white.png");
            String lower = name != null ? name.toLowerCase(java.util.Locale.ROOT) : "";
            if (lower.contains("eyes") || lower.contains("glow")) {
                return RenderTypes.eyes(tex);
            }
            if (sortOnUpload || lower.contains("translucent") || (state != null && state.translucent)) {
                return RenderTypes.entityTranslucent(tex);
            }
            return RenderTypes.entityCutout(tex);
        }

        public static RenderType create(
                String name,
                com.mojang.renderpearl.api.vertex.VertexFormat fmt,
                com.mojang.renderpearl.api.pipeline.PrimitiveTopology mode,
                int bufSize,
                CompositeState state
        ) {
            return create(name, fmt, mode, bufSize, false, false, state);
        }
    }

    /** Lightweight hierarchy for removed {@code RenderStateShard} & nested shards. */
    public static class RenderStateShard {
        protected final String name;

        public RenderStateShard(String name, Runnable setupState, Runnable clearState) {
            this.name = name;
        }

        public static final CullStateShard NO_CULL = new CullStateShard(false);
        public static final CullStateShard CULL = new CullStateShard(true);
        public static final LightmapStateShard LIGHTMAP = new LightmapStateShard(true);
        public static final LightmapStateShard NO_LIGHTMAP = new LightmapStateShard(false);
        public static final OverlayStateShard OVERLAY = new OverlayStateShard(true);
        public static final OverlayStateShard NO_OVERLAY = new OverlayStateShard(false);
        public static final WriteMaskStateShard COLOR_WRITE = new WriteMaskStateShard(true, false);
        public static final WriteMaskStateShard DEPTH_WRITE = new WriteMaskStateShard(false, true);
        public static final WriteMaskStateShard COLOR_DEPTH_WRITE = new WriteMaskStateShard(true, true);
        public static final TransparencyStateShard NO_TRANSPARENCY = new TransparencyStateShard("no_transparency");
        public static final TransparencyStateShard TRANSLUCENT_TRANSPARENCY = new TransparencyStateShard("translucent");
        public static final TransparencyStateShard ADDITIVE_TRANSPARENCY = new TransparencyStateShard("additive");
        public static final DepthTestStateShard NO_DEPTH_TEST = new DepthTestStateShard("always");
        public static final DepthTestStateShard EQUAL_DEPTH_TEST = new DepthTestStateShard("==");
        public static final DepthTestStateShard LEQUAL_DEPTH_TEST = new DepthTestStateShard("<=");
        public static final DepthTestStateShard GREATER_DEPTH_TEST = new DepthTestStateShard(">");
        public static final OutputStateShard MAIN_TARGET = new OutputStateShard("main");
        public static final OutputStateShard OUTLINE_TARGET = new OutputStateShard("outline");
        public static final OutputStateShard TRANSLUCENT_TARGET = new OutputStateShard("translucent");
        public static final OutputStateShard PARTICLES_TARGET = new OutputStateShard("particles");
        public static final OutputStateShard WEATHER_TARGET = new OutputStateShard("weather");
        public static final OutputStateShard CLOUDS_TARGET = new OutputStateShard("clouds");
        public static final OutputStateShard ITEM_ENTITY_TARGET = new OutputStateShard("item_entity");
        public static final ShaderStateShard NO_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_SOLID_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_CUTOUT_MIPPED_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_CUTOUT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_TRANSLUCENT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_TRANSLUCENT_MOVING_BLOCK_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ARMOR_CUTOUT_NO_CULL_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_TRANSLUCENT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_TRANSLUCENT_CULL_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_CUTOUT_NO_CULL_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_CUTOUT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_SOLID_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_DECAL_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_NO_OUTLINE_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_SHADOW_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_ALPHA_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ITEM_ENTITY_TRANSLUCENT_CULL_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_GLINT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_GLINT_DIRECT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_GLINT_TRANSLUCENT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_GLINT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENTITY_GLINT_DIRECT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ARMOR_ENTITY_GLINT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_EYES_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_ENERGY_SWIRL_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_BEACON_BEAM_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_END_PORTAL_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_OUTLINE_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_CRUMBLING_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_TEXT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_LINES_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_LIGHTNING_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_BREEZE_WIND_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_CLOUDS_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_WATER_MASK_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_TRIPWIRE_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_END_GATEWAY_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_LEASH_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_TEXT_BACKGROUND_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_TEXT_INTENSITY_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_TEXT_SEE_THROUGH_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_TEXT_BACKGROUND_SEE_THROUGH_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_TEXT_INTENSITY_SEE_THROUGH_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_GUI_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_GUI_OVERLAY_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_GUI_TEXT_HIGHLIGHT_SHADER = new ShaderStateShard();
        public static final ShaderStateShard RENDERTYPE_GUI_GHOST_RECIPE_OVERLAY_SHADER = new ShaderStateShard();
        public static final ShaderStateShard POSITION_COLOR_SHADER = new ShaderStateShard();
        public static final ShaderStateShard POSITION_TEX_SHADER = new ShaderStateShard();
        public static final ShaderStateShard POSITION_COLOR_TEX_LIGHTMAP_SHADER = new ShaderStateShard();
        public static final TransparencyStateShard CRUMBLING_TRANSPARENCY = new TransparencyStateShard("crumbling");
        public static final TransparencyStateShard GLINT_TRANSPARENCY = new TransparencyStateShard("glint");
        public static final TransparencyStateShard LIGHTNING_TRANSPARENCY = new TransparencyStateShard("lightning");
        public static final RenderStateShardLayering VIEW_OFFSET_Z_LAYERING = new RenderStateShardLayering();
        public static final RenderStateShardLayering NO_LAYERING = new RenderStateShardLayering();
        public static final RenderStateShardLayering POLYGON_OFFSET_LAYERING = new RenderStateShardLayering();
        public static final EmptyTextureStateShard NO_TEXTURE = new EmptyTextureStateShard();
        public static final TextureStateShard BLOCK_SHEET = new TextureStateShard(
                Identifier.withDefaultNamespace("textures/atlas/blocks.png"), false, false
        );
        public static final TextureStateShard BLOCK_SHEET_MIPPED = new TextureStateShard(
                Identifier.withDefaultNamespace("textures/atlas/blocks.png"), false, true
        );
        public static final TexturingStateShard NO_TEXTURING = new TexturingStateShard("no_texturing", () -> {}, () -> {});
        public static final TexturingStateShard GLINT_TEXTURING = new TexturingStateShard("glint_texturing", () -> {}, () -> {});
        public static final TexturingStateShard ENTITY_GLINT_TEXTURING = new TexturingStateShard("entity_glint_texturing", () -> {}, () -> {});

        public static class EmptyTextureStateShard extends RenderStateShard {
            public EmptyTextureStateShard() { super("texture", () -> {}, () -> {}); }
            public EmptyTextureStateShard(Runnable setup, Runnable clear) { super("texture", setup, clear); }
        }

        public static class TextureStateShard extends EmptyTextureStateShard {
            public final Identifier texture;
            public TextureStateShard(Identifier texture, boolean blur, boolean mipmap) {
                this.texture = texture;
            }
        }

        public static class CullStateShard extends RenderStateShard {
            public CullStateShard(boolean cull) { super("cull", () -> {}, () -> {}); }
        }

        public static class LightmapStateShard extends RenderStateShard {
            public LightmapStateShard(boolean enabled) { super("lightmap", () -> {}, () -> {}); }
        }

        public static class OverlayStateShard extends RenderStateShard {
            public OverlayStateShard(boolean enabled) { super("overlay", () -> {}, () -> {}); }
        }

        public static class WriteMaskStateShard extends RenderStateShard {
            public WriteMaskStateShard(boolean color, boolean depth) { super("write_mask", () -> {}, () -> {}); }
        }

        public static class TransparencyStateShard extends RenderStateShard {
            public TransparencyStateShard(String name) { super(name, () -> {}, () -> {}); }
            public TransparencyStateShard(String name, Runnable setup, Runnable clear) { super(name, setup, clear); }
        }

        public static class DepthTestStateShard extends RenderStateShard {
            public DepthTestStateShard(String fn) { super(fn, () -> {}, () -> {}); }
            public DepthTestStateShard(String fn, int func) { super(fn, () -> {}, () -> {}); }
        }

        public static class OutputStateShard extends RenderStateShard {
            public OutputStateShard(String name) { super(name, () -> {}, () -> {}); }
            public OutputStateShard(String name, Runnable setup, Runnable clear) { super(name, setup, clear); }
        }

        public static class TexturingStateShard extends RenderStateShard {
            public TexturingStateShard(String name, Runnable s, Runnable c) { super(name, s, c); }
        }

        public static class OffsetTexturingStateShard extends TexturingStateShard {
            public OffsetTexturingStateShard(float u, float v) { super("offset", () -> {}, () -> {}); }
        }

        public static class ShaderStateShard extends RenderStateShard {
            public ShaderStateShard() { super("shader", () -> {}, () -> {}); }

            public ShaderStateShard(java.util.function.Supplier<?> shader) { super("shader", () -> {}, () -> {}); }
        }
    }

    public static final class CompositeState {
        public final Identifier texture;
        public final boolean translucent;

        public CompositeState() {
            this(null, false);
        }

        public CompositeState(Identifier texture, boolean translucent) {
            this.texture = texture;
            this.translucent = translucent;
        }

        public static CompositeStateBuilder builder() {
            return new CompositeStateBuilder();
        }

        public static final class CompositeStateBuilder {
            private Identifier texture;
            private boolean translucent;
            public CompositeStateBuilder setShaderState(RenderStateShard.ShaderStateShard s) { return this; }
            public CompositeStateBuilder setTextureState(RenderStateShard.EmptyTextureStateShard s) {
                if (s instanceof RenderStateShard.TextureStateShard ts) {
                    this.texture = ts.texture;
                }
                return this;
            }
            public CompositeStateBuilder setTransparencyState(RenderStateShard.TransparencyStateShard s) {
                this.translucent = s != null && s != RenderStateShard.NO_TRANSPARENCY;
                return this;
            }
            public CompositeStateBuilder setCullState(RenderStateShard.CullStateShard s) { return this; }
            public CompositeStateBuilder setLightmapState(RenderStateShard.LightmapStateShard s) { return this; }
            public CompositeStateBuilder setOverlayState(RenderStateShard.OverlayStateShard s) { return this; }
            public CompositeStateBuilder setWriteMaskState(RenderStateShard.WriteMaskStateShard s) { return this; }
            public CompositeStateBuilder setDepthTestState(RenderStateShard.DepthTestStateShard s) { return this; }
            public CompositeStateBuilder setOutputState(RenderStateShard.OutputStateShard s) { return this; }
            public CompositeStateBuilder setTexturingState(RenderStateShard.TexturingStateShard s) { return this; }
            public CompositeStateBuilder setLayeringState(RenderStateShardLayering s) { return this; }
            public CompositeState createCompositeState(boolean affectOutline) { return new CompositeState(texture, translucent); }
        }
    }

    public interface BakedModel {}

    public static class ShaderInstance {}

    public static class EffectInstance {}

    public static class AbstractUniform {
        public void set(float v) {}
        public void set(float v0, float v1) {}
        public void set(float v0, float v1, float v2) {}
        public void set(float v0, float v1, float v2, float v3) {}
        public void set(int v) {}
        public void set(Matrix4f mat) {}
        public void set(Vector3f vec) {}
    }

    private static int rgbaFloatsToArgb(float r, float g, float b, float a) {
        int ia = Math.clamp(Math.round(a * 255.0F), 0, 255);
        int ir = Math.clamp(Math.round(r * 255.0F), 0, 255);
        int ig = Math.clamp(Math.round(g * 255.0F), 0, 255);
        int ib = Math.clamp(Math.round(b * 255.0F), 0, 255);
        return (ia << 24) | (ir << 16) | (ig << 8) | ib;
    }

    public static class HierarchicalModel<E extends net.minecraft.client.renderer.entity.state.EntityRenderState>
            extends net.minecraft.client.model.EntityModel<E> {
        private final java.util.Map<net.minecraft.client.animation.AnimationDefinition, net.minecraft.client.animation.KeyframeAnimation> mcbridge$baked =
                new java.util.IdentityHashMap<>();

        protected HierarchicalModel() {
            super(new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), java.util.Map.of()));
        }

        protected HierarchicalModel(Function<Identifier, RenderType> renderType) {
            super(new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), java.util.Map.of()), renderType);
        }

        private net.minecraft.client.animation.KeyframeAnimation mcbridge$bake(
                net.minecraft.client.animation.AnimationDefinition def
        ) {
            if (def == null) {
                return null;
            }
            return mcbridge$baked.computeIfAbsent(def, d -> {
                try {
                    net.minecraft.client.model.geom.ModelPart r = this.root();
                    return r != null ? d.bake(r) : null;
                } catch (Throwable t) {
                    return null;
                }
            });
        }

        protected void animate(
                net.minecraft.world.entity.AnimationState state,
                net.minecraft.client.animation.AnimationDefinition def,
                float ageInTicks
        ) {
            if (state == null || def == null) {
                return;
            }
            var anim = mcbridge$bake(def);
            if (anim != null) {
                anim.apply(state, ageInTicks);
            }
        }

        protected void animate(
                net.minecraft.world.entity.AnimationState state,
                net.minecraft.client.animation.AnimationDefinition def,
                float ageInTicks,
                float speed
        ) {
            if (state == null || def == null) {
                return;
            }
            var anim = mcbridge$bake(def);
            if (anim != null) {
                anim.apply(state, ageInTicks, speed);
            }
        }

        protected void animateWalk(
                net.minecraft.client.animation.AnimationDefinition def,
                float limbSwing,
                float limbSwingAmount,
                float maxAnimationSpeed,
                float animationScaleFactor
        ) {
            if (def == null) {
                return;
            }
            var anim = mcbridge$bake(def);
            if (anim != null) {
                anim.applyWalk(limbSwing, limbSwingAmount, maxAnimationSpeed, animationScaleFactor);
            }
        }

        @Override
        public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
            net.minecraft.client.model.geom.ModelPart r = this.root();
            if (r != null && poseStack != null && buffer != null) {
                r.render(poseStack, buffer, packedLight, packedOverlay, color);
            }
        }

        public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay) {
            this.renderToBuffer(poseStack, buffer, packedLight, packedOverlay, -1);
        }

        public void prepareMobModel(
                net.minecraft.world.entity.Entity entity,
                float limbSwing,
                float limbSwingAmount,
                float partialTick
        ) {
        }

        public void renderToBuffer(
                PoseStack poseStack,
                VertexConsumer buffer,
                int packedLight,
                int packedOverlay,
                float r,
                float g,
                float b,
                float a
        ) {
            this.renderToBuffer(poseStack, buffer, packedLight, packedOverlay, rgbaFloatsToArgb(r, g, b, a));
        }

        public void copyPropertiesTo(net.minecraft.client.model.EntityModel<?> target) {
            copyEntityModelProperties(this, target);
        }
    }

    public static class ListModel<E extends net.minecraft.client.renderer.entity.state.EntityRenderState>
            extends HierarchicalModel<E> {
        protected ListModel() {
            super();
        }

        protected ListModel(Function<Identifier, RenderType> renderType) {
            super(renderType);
        }

        public Iterable<net.minecraft.client.model.geom.ModelPart> parts() {
            return java.util.List.of();
        }

        @Override
        public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
            if (poseStack == null || buffer == null) {
                return;
            }
            Iterable<net.minecraft.client.model.geom.ModelPart> iterable = this.parts();
            if (iterable != null) {
                for (net.minecraft.client.model.geom.ModelPart part : iterable) {
                    if (part != null) {
                        part.render(poseStack, buffer, packedLight, packedOverlay, color);
                    }
                }
            }
        }
    }

    private static net.minecraft.client.model.geom.ModelPart emptyModelPart() {
        return new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), java.util.Map.of());
    }

    /** Superclass adapter bridging legacy {@code EntityModel()} / {@code EntityModel(Function)} subclasses to MC 26.3. */
    public static class LegacyEntityModel<E extends net.minecraft.client.renderer.entity.state.EntityRenderState>
            extends net.minecraft.client.model.EntityModel<E> {
        public boolean young;
        public boolean riding;
        public float attackTime;

        protected LegacyEntityModel() {
            super(emptyModelPart());
        }

        protected LegacyEntityModel(Function<Identifier, RenderType> renderType) {
            super(emptyModelPart(), renderType != null ? renderType : RenderTypes::entityCutout);
        }

        protected LegacyEntityModel(net.minecraft.client.model.geom.ModelPart root) {
            super(root != null ? root : emptyModelPart());
        }

        protected LegacyEntityModel(
                net.minecraft.client.model.geom.ModelPart root,
                Function<Identifier, RenderType> renderType
        ) {
            super(root != null ? root : emptyModelPart(), renderType != null ? renderType : RenderTypes::entityCutout);
        }

        public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay) {
            this.renderToBuffer(poseStack, buffer, packedLight, packedOverlay, -1);
        }

        public void prepareMobModel(
                net.minecraft.world.entity.Entity entity,
                float limbSwing,
                float limbSwingAmount,
                float partialTick
        ) {
        }

        public void renderToBuffer(
                PoseStack poseStack,
                VertexConsumer buffer,
                int packedLight,
                int packedOverlay,
                float r,
                float g,
                float b,
                float a
        ) {
            this.renderToBuffer(poseStack, buffer, packedLight, packedOverlay, rgbaFloatsToArgb(r, g, b, a));
        }

        public void copyPropertiesTo(net.minecraft.client.model.EntityModel<?> target) {
            copyEntityModelProperties(this, target);
        }
    }

    /** Superclass adapter bridging legacy {@code Model(Function)} / {@code Model()} subclasses to MC 26.3. */
    public static class LegacyModel<S> extends net.minecraft.client.model.Model<S> {
        public LegacyModel() {
            super(emptyModelPart(), RenderTypes::entityCutout);
        }

        public LegacyModel(Function<Identifier, RenderType> renderType) {
            super(emptyModelPart(), renderType != null ? renderType : RenderTypes::entityCutout);
        }

        public LegacyModel(net.minecraft.client.model.geom.ModelPart root) {
            super(root != null ? root : emptyModelPart(), RenderTypes::entityCutout);
        }

        public LegacyModel(
                net.minecraft.client.model.geom.ModelPart root,
                Function<Identifier, RenderType> renderType
        ) {
            super(root != null ? root : emptyModelPart(), renderType != null ? renderType : RenderTypes::entityCutout);
        }

        public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay) {
            this.renderToBuffer(poseStack, buffer, packedLight, packedOverlay, -1);
        }

        public void prepareMobModel(
                net.minecraft.world.entity.Entity entity,
                float limbSwing,
                float limbSwingAmount,
                float partialTick
        ) {
        }

        public void renderToBuffer(
                PoseStack poseStack,
                VertexConsumer buffer,
                int packedLight,
                int packedOverlay,
                float r,
                float g,
                float b,
                float a
        ) {
            this.renderToBuffer(poseStack, buffer, packedLight, packedOverlay, rgbaFloatsToArgb(r, g, b, a));
        }
    }

    /** Superclass adapter for legacy {@code ItemInHandLayer(parent, ItemInHandRenderer)} subclasses. */
    public static class LegacyItemInHandLayer<
            S extends net.minecraft.client.renderer.entity.state.ArmedEntityRenderState,
            M extends net.minecraft.client.model.EntityModel<S> & net.minecraft.client.model.ArmedModel<S>>
            extends net.minecraft.client.renderer.entity.layers.ItemInHandLayer<S, M> {
        public LegacyItemInHandLayer(net.minecraft.client.renderer.entity.RenderLayerParent<S, M> parent) {
            super(parent);
        }

        public LegacyItemInHandLayer(
                net.minecraft.client.renderer.entity.RenderLayerParent<S, M> parent,
                ItemInHandRenderer itemInHandRenderer
        ) {
            super(parent);
        }
    }

    /** Superclass adapter for legacy {@code PlayerItemInHandLayer(parent, ItemInHandRenderer)} subclasses. */
    public static class LegacyPlayerItemInHandLayer<
            S extends net.minecraft.client.renderer.entity.state.AvatarRenderState,
            M extends net.minecraft.client.model.EntityModel<S> & net.minecraft.client.model.ArmedModel<S> & net.minecraft.client.model.HeadedModel>
            extends net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer<S, M> {
        public LegacyPlayerItemInHandLayer(net.minecraft.client.renderer.entity.RenderLayerParent<S, M> parent) {
            super(parent);
        }

        public LegacyPlayerItemInHandLayer(
                net.minecraft.client.renderer.entity.RenderLayerParent<S, M> parent,
                ItemInHandRenderer itemInHandRenderer
        ) {
            super(parent);
        }
    }

    public static class BlockEntityWithoutLevelRenderer {
        public BlockEntityWithoutLevelRenderer() {}
        public BlockEntityWithoutLevelRenderer(
                net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher dispatcher,
                net.minecraft.client.model.geom.EntityModelSet modelSet
        ) {}
        public void renderByItem(
                ItemStack stack,
                net.minecraft.world.item.ItemDisplayContext displayContext,
                PoseStack poseStack,
                MultiBufferSource buffer,
                int packedLight,
                int packedOverlay
        ) {}
    }

    public static final class ItemBlockRenderTypes {
        private ItemBlockRenderTypes() {}

        public static void setRenderLayer(net.minecraft.world.level.block.Block block, RenderType type) {}

        public static void setRenderLayer(net.minecraft.world.level.material.Fluid fluid, RenderType type) {}

        public static void setRenderLayer(Object blockOrFluid, RenderType type) {}
    }

    @FunctionalInterface
    public interface ItemPropertyFunction {
        float call(ItemStack stack, Object level, Object entity, int seed);
    }

    @FunctionalInterface
    public interface ClampedItemPropertyFunction extends ItemPropertyFunction {
        float unclampedCall(ItemStack stack, Object level, Object entity, int seed);

        @Override
        default float call(ItemStack stack, Object level, Object entity, int seed) {
            return Math.clamp(unclampedCall(stack, level, entity, seed), 0.0F, 1.0F);
        }
    }

    public static final class ItemProperties {
        public static final java.util.Map<Object, java.util.Map<Identifier, Object>> PROPERTIES =
                new java.util.concurrent.ConcurrentHashMap<>();

        private ItemProperties() {}

        public static void register(Object item, Identifier name, Object property) {
            if (item != null && name != null && property != null) {
                PROPERTIES.computeIfAbsent(item, k -> new java.util.concurrent.ConcurrentHashMap<>())
                        .put(name, property);
            }
        }

        public static void register(net.minecraft.world.item.Item item, Identifier name, ItemPropertyFunction property) {
            register((Object) item, name, (Object) property);
        }

        public static void register(net.minecraft.world.item.Item item, Identifier name, ClampedItemPropertyFunction property) {
            register((Object) item, name, (Object) property);
        }

        public static ItemPropertyFunction getProperty(net.minecraft.world.item.Item item, Identifier name) {
            if (item == null || name == null) {
                return null;
            }
            java.util.Map<Identifier, Object> map = PROPERTIES.get(item);
            if (map == null) {
                return null;
            }
            Object fn = map.get(name);
            return fn instanceof ItemPropertyFunction ipf ? ipf : null;
        }

        public static ItemPropertyFunction getProperty(ItemStack stack, Identifier name) {
            return stack != null ? getProperty(stack.getItem(), name) : null;
        }
    }

    @FunctionalInterface
    public interface ItemColor {
        int getColor(ItemStack stack, int tintIndex);
    }

    public static final class LayeredDraw {
        @FunctionalInterface
        public interface Layer {
            void render(GuiGraphics guiGraphics, Object deltaTracker);
        }
    }

    public interface ParticleSpriteRegistration<T> {
        Object create(Object spriteSet);
    }

    public static class TextureSheetParticle extends net.minecraft.client.particle.SingleQuadParticle {
        protected TextureSheetParticle(
                net.minecraft.client.multiplayer.ClientLevel level,
                double x,
                double y,
                double z
        ) {
            super(level, x, y, z, null);
        }

        protected TextureSheetParticle(
                net.minecraft.client.multiplayer.ClientLevel level,
                double x,
                double y,
                double z,
                double xd,
                double yd,
                double zd
        ) {
            super(level, x, y, z, xd, yd, zd, null);
        }

        public void pickSprite(net.minecraft.client.particle.SpriteSet sprites) {
            if (sprites != null) {
                this.setSprite(sprites.get(this.random));
            }
        }

        @Override
        public void setSpriteFromAge(net.minecraft.client.particle.SpriteSet sprites) {
            if (sprites != null && !this.removed) {
                super.setSpriteFromAge(sprites);
            }
        }

        @Override
        protected net.minecraft.client.particle.SingleQuadParticle.Layer getLayer() {
            return net.minecraft.client.particle.SingleQuadParticle.Layer.OPAQUE;
        }

        public LegacyParticleRenderType getRenderType() {
            return LegacyParticleRenderType.PARTICLE_SHEET_OPAQUE;
        }

        public int getLightColor(float partialTick) {
            return 0xF000F0;
        }

        public net.minecraft.world.phys.Vec3 getPos() {
            return new net.minecraft.world.phys.Vec3(this.x, this.y, this.z);
        }
    }

    public interface LegacyParticleRenderType {
        LegacyParticleRenderType TERRAIN_SHEET = new LegacyParticleRenderType() {};
        LegacyParticleRenderType PARTICLE_SHEET_OPAQUE = new LegacyParticleRenderType() {};
        LegacyParticleRenderType PARTICLE_SHEET_TRANSLUCENT = new LegacyParticleRenderType() {};
        LegacyParticleRenderType PARTICLE_SHEET_LIT = new LegacyParticleRenderType() {};
        LegacyParticleRenderType CUSTOM = new LegacyParticleRenderType() {};
        LegacyParticleRenderType NO_RENDER = new LegacyParticleRenderType() {};
        LegacyParticleRenderType SINGLE_QUADS = new LegacyParticleRenderType() {};
        LegacyParticleRenderType ITEM_PICKUP = new LegacyParticleRenderType() {};
        LegacyParticleRenderType ELDER_GUARDIANS = new LegacyParticleRenderType() {};

        default com.mojang.blaze3d.vertex.BufferBuilder begin(
                Tesselator tesselator,
                net.minecraft.client.renderer.texture.TextureManager textureManager) {
            return null;
        }
    }

    public static class EffectRenderingInventoryScreen {}

    public interface ModelPartFeatureRenderer {
        record ModelSubmit(Object... args) {}
    }

    public enum GlStateFactor {
        CONSTANT_ALPHA, CONSTANT_COLOR, DST_ALPHA, DST_COLOR, ONE, ONE_MINUS_CONSTANT_ALPHA,
        ONE_MINUS_CONSTANT_COLOR, ONE_MINUS_DST_ALPHA, ONE_MINUS_DST_COLOR, ONE_MINUS_SRC_ALPHA,
        ONE_MINUS_SRC_COLOR, SRC_ALPHA, SRC_ALPHA_SATURATE, SRC_COLOR, ZERO
    }

    public enum DestFactor {
        ZERO, ONE, SRC_COLOR, ONE_MINUS_SRC_COLOR, DST_COLOR, ONE_MINUS_DST_COLOR,
        SRC_ALPHA, ONE_MINUS_SRC_ALPHA, DST_ALPHA, ONE_MINUS_DST_ALPHA,
        CONSTANT_COLOR, ONE_MINUS_CONSTANT_COLOR, CONSTANT_ALPHA, ONE_MINUS_CONSTANT_ALPHA
    }

    public enum SourceFactor {
        ZERO, ONE, SRC_COLOR, ONE_MINUS_SRC_COLOR, DST_COLOR, ONE_MINUS_DST_COLOR,
        SRC_ALPHA, ONE_MINUS_SRC_ALPHA, DST_ALPHA, ONE_MINUS_DST_ALPHA,
        CONSTANT_COLOR, ONE_MINUS_CONSTANT_COLOR, CONSTANT_ALPHA, ONE_MINUS_CONSTANT_ALPHA,
        SRC_ALPHA_SATURATE
    }

    private static final class NoopVertexConsumer implements VertexConsumer {
        @Override public VertexConsumer addVertex(float x, float y, float z) { return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setColor(int argb) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setUv3(float u, float v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
    }

    public static <T> Function<Object, T> noopLookup() {
        return _ -> null;
    }

    // ===================== EXTENDED CLIENT & BLAZE3D 26.3 SHIMS =====================

    public static class LightTexture {
        public static final int FULL_BRIGHT = 0x00F000F0;
        public static final int FULL_SKY = 0x00F00000;
        public static final int FULL_BLOCK = 0x000000F0;

        public static int pack(int block, int sky) {
            return net.minecraft.util.LightCoordsUtil.pack(block, sky);
        }

        public static int block(int packed) {
            return net.minecraft.util.LightCoordsUtil.block(packed);
        }

        public static int sky(int packed) {
            return net.minecraft.util.LightCoordsUtil.sky(packed);
        }

        public static float getBrightness(net.minecraft.world.level.dimension.DimensionType type, int lightLevel) {
            return type != null ? net.minecraft.client.renderer.Lightmap.getBrightness(type, lightLevel) : lightLevel / 15.0F;
        }

        public void turnOffLightLayer() {}
        public void turnOnLightLayer() {}
    }

    public static class ItemInHandRenderer {
        public ItemInHandRenderer() {}
        public ItemInHandRenderer(
                net.minecraft.client.Minecraft mc,
                net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher,
                ItemRenderer itemRenderer
        ) {}
        public void renderArmWithItem(
                net.minecraft.client.player.AbstractClientPlayer player,
                float partialTicks,
                float pitch,
                net.minecraft.world.InteractionHand hand,
                float swingProgress,
                ItemStack stack,
                float equippedProgress,
                PoseStack poseStack,
                MultiBufferSource buffer,
                int combinedLight
        ) {}
        public void renderPlayerArm(
                PoseStack poseStack,
                MultiBufferSource buffer,
                int combinedLight,
                float equippedProgress,
                float swingProgress,
                net.minecraft.world.entity.HumanoidArm side
        ) {}
        public void renderItem(
                net.minecraft.world.entity.LivingEntity entity,
                ItemStack stack,
                net.minecraft.world.item.ItemDisplayContext displayContext,
                boolean leftHand,
                PoseStack poseStack,
                MultiBufferSource buffer,
                int packedLight
        ) {}
    }
    public static class ItemRenderer {}
    public static class BlockRenderDispatcher {}
    public static class ShapeRenderer {}

    public static class DynamicUniformStorage<T> implements AutoCloseable {
        public interface DynamicUniform {}
        public DynamicUniformStorage(String name, int size, int capacity) {}
        public Object writeUniform(Object value) { return null; }
        @Override public void close() {}
    }

    public static class DynamicUniforms {
        public static class Transform {}
    }

    public static class OutputTarget {
        public static final OutputTarget MAIN_TARGET = new OutputTarget();
        public static final OutputTarget OUTLINE_TARGET = new OutputTarget();
        public static final OutputTarget ITEM_ENTITY_TARGET = new OutputTarget();
        public static final OutputTarget CLOUDS_TARGET = new OutputTarget();
        public static final OutputTarget WEATHER_TARGET = new OutputTarget();
        public static final OutputTarget PARTICLES_TARGET = new OutputTarget();
    }

    public static class Tesselator {
        private static final Tesselator INSTANCE = new Tesselator();
        public static Tesselator getInstance() { return INSTANCE; }
        public com.mojang.blaze3d.vertex.BufferBuilder begin(Object mode, Object format) { return null; }
        public void clear() {}
    }

    public static class RenderedBufferShim implements AutoCloseable {
        @Override public void close() {}
    }

    public static class BufferUploader {
        public static void drawWithShader(MeshData data) {
            if (data != null) data.close();
        }
        public static void draw(MeshData data) {
            if (data != null) data.close();
        }
    }

    public static class VertexBuffer implements AutoCloseable {
        public enum Usage { STATIC, DYNAMIC }
        public VertexBuffer(Usage usage) {}
        public void bind() {}
        public static void unbind() {}
        public void upload(MeshData data) { if (data != null) data.close(); }
        public void drawWithShader(Matrix4f modelView, Matrix4f projection, Object shader) {}
        @Override public void close() {}
    }

    public enum FogShape { SPHERE, CYLINDER }
    public static class FogRenderer {
        public enum FogMode { FOG_SKY, FOG_TERRAIN }
    }

    public enum VertexFormatElementType { FLOAT, UBYTE, BYTE, USHORT, SHORT, UINT, INT }
    public enum VertexFormatElementUsage { POSITION, NORMAL, COLOR, UV, GENERIC }

    public static class MaterialAssetGroup {
        public record AssetInfo(String suffix) {}
        public MaterialAssetGroup(AssetInfo base, java.util.Map<Object, AssetInfo> overrides) {}
    }

    public interface BlockColor {
        int getColor(net.minecraft.world.level.block.state.BlockState state, Object level, Object pos, int tintIndex);
    }

    public static class ItemModelShaper {}
    public static class DimensionSpecialEffects {
        public enum SkyType { NONE, NORMAL, END }

        public DimensionSpecialEffects() {}

        public DimensionSpecialEffects(
                float cloudLevel,
                boolean hasGround,
                SkyType skyType,
                boolean forceBrightLightmap,
                boolean constantAmbientLight
        ) {}

        public net.minecraft.world.phys.Vec3 getBrightnessDependentFogColor(net.minecraft.world.phys.Vec3 color, float sunHeight) {
            return color;
        }

        public boolean isFoggyAt(int x, int z) {
            return false;
        }
    }
    public static class TextureAtlasHolder {}
    public enum ClickType { PICKUP, QUICK_MOVE, SWAP, CLONE, THROW, QUICK_CRAFT, PICKUP_ALL }
    public static class Material {
        public Material(Identifier atlasLocation, Identifier texture) {}
        public VertexConsumer buffer(Object bufferSource, Function<Identifier, RenderType> fn) { return NOOP_VERTEX; }
    }
    public static class ModelResourceLocation {
        public ModelResourceLocation(Identifier id, String variant) {}
    }
    public interface ModelState {}
    public static class BakedQuad {}
    public static class BlockElement {}
    public static class BlockElementFace {}
    public static class BlockElementRotation {}
    public static class BlockFaceUV {}
    public static class BlockModelGuiLight {}
    public static class FaceBakery {}
    public static class ItemModelGenerator {}
    public static class ItemOverrides {}
    public static class ItemTransform {}
    public static class ItemTransforms {}
    public enum ParticleStatus { ALL, DECREASED, MINIMAL }
    public static class Timer {
        public Timer(float tps, long ms, Object callback) {}
    }
    public static class MapRenderer {}

    public static abstract class AbstractZombieModelShim extends net.minecraft.client.model.HumanoidModel<net.minecraft.client.renderer.entity.state.ZombieRenderState> {
        protected AbstractZombieModelShim(net.minecraft.client.model.geom.ModelPart root) {
            super(root);
        }
    }

    public static class ElytraLayerShim<S extends net.minecraft.client.renderer.entity.state.HumanoidRenderState, M extends net.minecraft.client.model.EntityModel<S>>
            extends net.minecraft.client.renderer.entity.layers.RenderLayer<S, M> {
        public ElytraLayerShim(net.minecraft.client.renderer.entity.RenderLayerParent<S, M> parent, net.minecraft.client.model.geom.EntityModelSet modelSet) {
            super(parent);
        }
        @Override
        public void submit(PoseStack poseStack, net.minecraft.client.renderer.SubmitNodeCollector collector, int light, S state, float yRot, float xRot) {}
    }

    public static class PlayerRendererShim
            extends net.minecraft.client.renderer.entity.player.AvatarRenderer<net.minecraft.client.player.AbstractClientPlayer> {
        public PlayerRendererShim(net.minecraft.client.renderer.entity.EntityRendererProvider.Context context, boolean slim) {
            super(context, slim);
        }

        public static net.minecraft.client.model.HumanoidModel.ArmPose getArmPose(
                net.minecraft.client.player.AbstractClientPlayer player,
                net.minecraft.world.InteractionHand hand
        ) {
            return net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
        }

        public float getFlipDegrees(net.minecraft.world.entity.LivingEntity entity) {
            return 90.0F;
        }
    }

    /**
     * Compatibility shim for {@code org.lwjgl.glfw.GLFW} removed when MC 26.3 migrated to SDL3.
     * Exposes standard GLFW key/mouse constants and headless-safe input polling helpers.
     */
    public static final class LegacyGlfwBridge {
        private LegacyGlfwBridge() {}

        public static final int GLFW_RELEASE = 0;
        public static final int GLFW_PRESS = 1;
        public static final int GLFW_REPEAT = 2;
        public static final int GLFW_KEY_UNKNOWN = -1;
        public static final int GLFW_KEY_SPACE = 32;
        public static final int GLFW_KEY_APOSTROPHE = 39;
        public static final int GLFW_KEY_COMMA = 44;
        public static final int GLFW_KEY_MINUS = 45;
        public static final int GLFW_KEY_PERIOD = 46;
        public static final int GLFW_KEY_SLASH = 47;
        public static final int GLFW_KEY_0 = 48;
        public static final int GLFW_KEY_1 = 49;
        public static final int GLFW_KEY_2 = 50;
        public static final int GLFW_KEY_3 = 51;
        public static final int GLFW_KEY_4 = 52;
        public static final int GLFW_KEY_5 = 53;
        public static final int GLFW_KEY_6 = 54;
        public static final int GLFW_KEY_7 = 55;
        public static final int GLFW_KEY_8 = 56;
        public static final int GLFW_KEY_9 = 57;
        public static final int GLFW_KEY_SEMICOLON = 59;
        public static final int GLFW_KEY_EQUAL = 61;
        public static final int GLFW_KEY_A = 65;
        public static final int GLFW_KEY_B = 66;
        public static final int GLFW_KEY_C = 67;
        public static final int GLFW_KEY_D = 68;
        public static final int GLFW_KEY_E = 69;
        public static final int GLFW_KEY_F = 70;
        public static final int GLFW_KEY_G = 71;
        public static final int GLFW_KEY_H = 72;
        public static final int GLFW_KEY_I = 73;
        public static final int GLFW_KEY_J = 74;
        public static final int GLFW_KEY_K = 75;
        public static final int GLFW_KEY_L = 76;
        public static final int GLFW_KEY_M = 77;
        public static final int GLFW_KEY_N = 78;
        public static final int GLFW_KEY_O = 79;
        public static final int GLFW_KEY_P = 80;
        public static final int GLFW_KEY_Q = 81;
        public static final int GLFW_KEY_R = 82;
        public static final int GLFW_KEY_S = 83;
        public static final int GLFW_KEY_T = 84;
        public static final int GLFW_KEY_U = 85;
        public static final int GLFW_KEY_V = 86;
        public static final int GLFW_KEY_W = 87;
        public static final int GLFW_KEY_X = 88;
        public static final int GLFW_KEY_Y = 89;
        public static final int GLFW_KEY_Z = 90;
        public static final int GLFW_KEY_LEFT_BRACKET = 91;
        public static final int GLFW_KEY_BACKSLASH = 92;
        public static final int GLFW_KEY_RIGHT_BRACKET = 93;
        public static final int GLFW_KEY_GRAVE_ACCENT = 96;
        public static final int GLFW_KEY_ESCAPE = 256;
        public static final int GLFW_KEY_ENTER = 257;
        public static final int GLFW_KEY_TAB = 258;
        public static final int GLFW_KEY_BACKSPACE = 259;
        public static final int GLFW_KEY_INSERT = 260;
        public static final int GLFW_KEY_DELETE = 261;
        public static final int GLFW_KEY_RIGHT = 262;
        public static final int GLFW_KEY_LEFT = 263;
        public static final int GLFW_KEY_DOWN = 264;
        public static final int GLFW_KEY_UP = 265;
        public static final int GLFW_KEY_PAGE_UP = 266;
        public static final int GLFW_KEY_PAGE_DOWN = 267;
        public static final int GLFW_KEY_HOME = 268;
        public static final int GLFW_KEY_END = 269;
        public static final int GLFW_KEY_CAPS_LOCK = 280;
        public static final int GLFW_KEY_SCROLL_LOCK = 281;
        public static final int GLFW_KEY_NUM_LOCK = 282;
        public static final int GLFW_KEY_PRINT_SCREEN = 283;
        public static final int GLFW_KEY_PAUSE = 284;
        public static final int GLFW_KEY_F1 = 290;
        public static final int GLFW_KEY_F2 = 291;
        public static final int GLFW_KEY_F3 = 292;
        public static final int GLFW_KEY_F4 = 293;
        public static final int GLFW_KEY_F5 = 294;
        public static final int GLFW_KEY_F6 = 295;
        public static final int GLFW_KEY_F7 = 296;
        public static final int GLFW_KEY_F8 = 297;
        public static final int GLFW_KEY_F9 = 298;
        public static final int GLFW_KEY_F10 = 299;
        public static final int GLFW_KEY_F11 = 300;
        public static final int GLFW_KEY_F12 = 301;
        public static final int GLFW_KEY_LEFT_SHIFT = 340;
        public static final int GLFW_KEY_LEFT_CONTROL = 341;
        public static final int GLFW_KEY_LEFT_ALT = 342;
        public static final int GLFW_KEY_LEFT_SUPER = 343;
        public static final int GLFW_KEY_RIGHT_SHIFT = 344;
        public static final int GLFW_KEY_RIGHT_CONTROL = 345;
        public static final int GLFW_KEY_RIGHT_ALT = 346;
        public static final int GLFW_KEY_RIGHT_SUPER = 347;
        public static final int GLFW_KEY_MENU = 348;
        public static final int GLFW_MOUSE_BUTTON_LEFT = 0;
        public static final int GLFW_MOUSE_BUTTON_RIGHT = 1;
        public static final int GLFW_MOUSE_BUTTON_MIDDLE = 2;
        public static final int GLFW_MOD_SHIFT = 0x1;
        public static final int GLFW_MOD_CONTROL = 0x2;
        public static final int GLFW_MOD_ALT = 0x4;
        public static final int GLFW_MOD_SUPER = 0x8;
        public static final int GLFW_CURSOR = 0x00033001;
        public static final int GLFW_CURSOR_NORMAL = 0x00034001;
        public static final int GLFW_CURSOR_HIDDEN = 0x00034002;
        public static final int GLFW_CURSOR_DISABLED = 0x00034003;

        public static int glfwGetKey(long window, int key) {
            return isKeyDown(window, key) ? GLFW_PRESS : GLFW_RELEASE;
        }

        public static int glfwGetMouseButton(long window, int button) {
            int sdlBtn = translateLegacyKeyCode(com.mojang.blaze3d.platform.InputConstants.Type.MOUSE, button);
            if (sdlBtn <= 0 || sdlBtn > 16) {
                return GLFW_RELEASE;
            }
            try {
                int mask = org.lwjgl.sdl.SDLMouse.SDL_GetMouseState(
                        (java.nio.FloatBuffer) null, (java.nio.FloatBuffer) null
                );
                return (mask & (1 << (sdlBtn - 1))) != 0 ? GLFW_PRESS : GLFW_RELEASE;
            } catch (Throwable ignored) {
                return GLFW_RELEASE;
            }
        }

        public static String glfwGetKeyName(int key, int scancode) {
            if (key >= 32 && key <= 126) {
                return String.valueOf((char) key);
            }
            return switch (key) {
                case GLFW_KEY_SPACE -> "SPACE";
                case GLFW_KEY_LEFT_SHIFT -> "LSHIFT";
                case GLFW_KEY_LEFT_CONTROL -> "LCTRL";
                case GLFW_KEY_LEFT_ALT -> "LALT";
                default -> "KEY_" + key;
            };
        }

        public static int glfwGetKeyScancode(int key) {
            return Math.max(0, key);
        }

        public static void glfwSetInputMode(long window, int mode, int value) {}

        public static int glfwGetInputMode(long window, int mode) {
            return GLFW_CURSOR_NORMAL;
        }

        public static double glfwGetTime() {
            return System.nanoTime() / 1_000_000_000.0;
        }

        public static String glfwGetClipboardString(long window) {
            return "";
        }

        public static void glfwSetClipboardString(long window, CharSequence string) {}
    }

    public static class BlockModelShaper {
        public static Object stateToModelLocation(net.minecraft.world.level.block.state.BlockState state) { return null; }
        public static Object stateToModelLocation(Identifier id, net.minecraft.world.level.block.state.BlockState state) { return null; }
    }

    public static class LiquidBlockRenderer {
        public static boolean shouldRenderFace(
                net.minecraft.client.renderer.block.BlockAndTintGetter level,
                net.minecraft.core.BlockPos pos,
                net.minecraft.world.level.material.FluidState fluidState,
                net.minecraft.world.level.block.state.BlockState blockState,
                net.minecraft.core.Direction side,
                net.minecraft.world.level.material.FluidState neighborFluid
        ) {
            return neighborFluid == null || fluidState == null || !neighborFluid.getType().isSame(fluidState.getType());
        }
    }
    public static class ItemColors {}
    public static final class VertexMultiConsumer {
        public static VertexConsumer create(VertexConsumer first, VertexConsumer second) { return first != null ? first : NOOP_VERTEX; }
        public static VertexConsumer create(VertexConsumer... delegates) { return delegates != null && delegates.length > 0 && delegates[0] != null ? delegates[0] : NOOP_VERTEX; }
    }
    public static class SignModel {}
    public static class HangingSignModel {}
    public static class RenderStateShardLayering extends RenderStateShard {
        public RenderStateShardLayering(String name, Runnable setup, Runnable clear) {
            super(name, setup, clear);
        }

        public RenderStateShardLayering() {
            super("layering", () -> {}, () -> {});
        }
    }
    public static class RenderStateShardMultiTexture extends RenderStateShard.EmptyTextureStateShard {
        public RenderStateShardMultiTexture() {}
        public static Builder builder() { return new Builder(); }
        public static class Builder {
            public Builder add(Identifier id, boolean blur, boolean mipmap) { return this; }
            public RenderStateShardMultiTexture build() { return new RenderStateShardMultiTexture(); }
        }
    }
    public static class ChunkRenderDispatcherRenderChunk {}

    public static class ItemTransformsDeserializer {}
    public static class ItemTransformDeserializer {}
    public static class ItemOverride {
        public static class Deserializer {}
    }
    public static class BlockElementDeserializer {}
    public static class BlockElementFaceDeserializer {}
    public static class BlockFaceUVDeserializer {}
    public static class MobEffectTextureManager {}
    public interface RenderCall { void execute(); }
    public static class VertexMultiConsumerDouble {}
    public static class OutlineEntityOutlineGenerator {}
    public static class TextureMetadataSectionSerializer
            implements LegacyWorldgenAndDataBridge.LegacyMetadataSectionSerializer<Object> {}
    public static class AnimationFrameOutput {}
    public static class AnimationMetadataSectionSerializer
            implements LegacyWorldgenAndDataBridge.LegacyMetadataSectionSerializer<Object> {}

    /** Backport for removed pre-26.3 {@code WolfModel.createBodyLayer()}. */
    public static net.minecraft.client.model.geom.builders.LayerDefinition wolfCreateBodyLayer() {
        return net.minecraft.client.model.geom.builders.LayerDefinition.create(
                net.minecraft.client.model.animal.wolf.AdultWolfModel.createBodyLayer(
                        net.minecraft.client.model.geom.builders.CubeDeformation.NONE
                ),
                64,
                32
        );
    }

    public static final Identifier ARMOR_TRIMS_SHEET =
            Identifier.withDefaultNamespace("textures/atlas/armor_trims.png");
    public static final java.util.Map<Object, Material> SIGN_MATERIALS =
            new java.util.concurrent.ConcurrentHashMap<>();
    public static final java.util.Map<Object, Material> HANGING_SIGN_MATERIALS =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static Material createSignMaterial(net.minecraft.world.level.block.state.properties.WoodType woodType) {
        String name = woodType != null ? woodType.name() : "oak";
        Identifier loc = Identifier.tryParse(name);
        Identifier tex = loc != null
                ? Identifier.fromNamespaceAndPath(loc.getNamespace(), "entity/signs/" + loc.getPath())
                : Identifier.withDefaultNamespace("entity/signs/oak");
        return new Material(Identifier.withDefaultNamespace("textures/atlas/signs.png"), tex);
    }

    public static Material getSignMaterial(net.minecraft.world.level.block.state.properties.WoodType woodType) {
        return SIGN_MATERIALS.computeIfAbsent(woodType != null ? woodType : "oak", k -> createSignMaterial(woodType));
    }

    public static Material createHangingSignMaterial(net.minecraft.world.level.block.state.properties.WoodType woodType) {
        String name = woodType != null ? woodType.name() : "oak";
        Identifier loc = Identifier.tryParse(name);
        Identifier tex = loc != null
                ? Identifier.fromNamespaceAndPath(loc.getNamespace(), "entity/signs/hanging/" + loc.getPath())
                : Identifier.withDefaultNamespace("entity/signs/hanging/oak");
        return new Material(Identifier.withDefaultNamespace("textures/atlas/signs.png"), tex);
    }

    public static Material getHangingSignMaterial(net.minecraft.world.level.block.state.properties.WoodType woodType) {
        return HANGING_SIGN_MATERIALS.computeIfAbsent(woodType != null ? woodType : "oak", k -> createHangingSignMaterial(woodType));
    }

    private static final net.minecraft.server.packs.repository.PackRepository EMPTY_PACK_REPOSITORY =
            new net.minecraft.server.packs.repository.PackRepository();

    public static net.minecraft.server.packs.repository.PackRepository getResourcePackRepository(
            net.minecraft.client.Minecraft mc
    ) {
        return mc != null ? mc.getResourcePackRepository() : EMPTY_PACK_REPOSITORY;
    }

    public static com.mojang.blaze3d.pipeline.RenderTarget getMainRenderTarget(net.minecraft.client.Minecraft mc) {
        return null;
    }

    public static void bindRenderTargetWrite(com.mojang.blaze3d.pipeline.RenderTarget target, boolean setViewport) {
    }

    /** Backports removed {@code ModelManager.getAtlas(Identifier)} using MC 26.3 {@code AtlasManager}. */
    public static net.minecraft.client.renderer.texture.TextureAtlas getModelManagerAtlas(
            net.minecraft.client.resources.model.ModelManager manager,
            net.minecraft.resources.Identifier atlasId
    ) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        net.minecraft.client.resources.model.sprite.AtlasManager atlasManager = mc != null ? mc.getAtlasManager() : null;
        if (atlasManager == null) {
            return null;
        }
        net.minecraft.resources.Identifier normalized = normalizeAtlasId(atlasId);
        try {
            return atlasManager.getAtlasOrThrow(normalized);
        } catch (Throwable t) {
            if (!net.minecraft.data.AtlasIds.BLOCKS.equals(normalized)) {
                try {
                    return atlasManager.getAtlasOrThrow(net.minecraft.data.AtlasIds.BLOCKS);
                } catch (Throwable ignored) {
                }
            }
            return null;
        }
    }

    private static net.minecraft.resources.Identifier normalizeAtlasId(net.minecraft.resources.Identifier atlasId) {
        if (atlasId == null) {
            return net.minecraft.data.AtlasIds.BLOCKS;
        }
        String path = atlasId.getPath();
        if (path.startsWith("textures/atlas/")) {
            path = path.substring("textures/atlas/".length());
        }
        if (path.endsWith(".png")) {
            path = path.substring(0, path.length() - 4);
        }
        if (path.isEmpty()) {
            return net.minecraft.data.AtlasIds.BLOCKS;
        }
        if (path.equals(atlasId.getPath())) {
            return atlasId;
        }
        return net.minecraft.resources.Identifier.fromNamespaceAndPath(atlasId.getNamespace(), path);
    }

    /** Backports pre-26.3 {@code OptionInstance} constructor taking {@code Consumer<T>} instead of {@code ValueUpdateListener<T>}. */
    public static <T> net.minecraft.client.OptionInstance<T> createOptionInstance(
            String captionKey,
            net.minecraft.client.OptionInstance.TooltipSupplier<T> tooltip,
            net.minecraft.client.OptionInstance.CaptionBasedToString<T> toString,
            net.minecraft.client.OptionInstance.ValueSet<T> values,
            T initialValue,
            java.util.function.Consumer<T> onValueUpdate
    ) {
        net.minecraft.client.OptionInstance.ValueUpdateListener<T> listener =
                onValueUpdate != null ? onValueUpdate::accept : _ -> {};
        return new net.minecraft.client.OptionInstance<>(captionKey, tooltip, toString, values, initialValue, listener);
    }

    /** Backports pre-26.3 {@code OptionInstance} constructor with custom {@code Codec} and {@code Consumer<T>}. */
    public static <T> net.minecraft.client.OptionInstance<T> createOptionInstance(
            String captionKey,
            net.minecraft.client.OptionInstance.TooltipSupplier<T> tooltip,
            net.minecraft.client.OptionInstance.CaptionBasedToString<T> toString,
            net.minecraft.client.OptionInstance.ValueSet<T> values,
            com.mojang.serialization.Codec<T> codec,
            T initialValue,
            java.util.function.Consumer<T> onValueUpdate
    ) {
        net.minecraft.client.OptionInstance.ValueUpdateListener<T> listener =
                onValueUpdate != null ? onValueUpdate::accept : _ -> {};
        return new net.minecraft.client.OptionInstance<>(captionKey, tooltip, toString, values, codec, initialValue, listener);
    }

    /** Validates and clamps an already-26.3 {@code InputConstants$Key} code to safe SDL bounds. */
    public static int clampValidKeyCode(
            com.mojang.blaze3d.platform.InputConstants.Type type,
            int keyCode
    ) {
        if (type == com.mojang.blaze3d.platform.InputConstants.Type.MOUSE) {
            return (keyCode >= 1 && keyCode <= 8) ? keyCode : 0;
        }
        return (keyCode > 0 && keyCode < 512)
                ? keyCode
                : com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue();
    }

    /** Translates legacy GLFW key/mouse codes from MC 1.20/1.21 into MC 26.3 SDL keycodes/scancodes. */
    public static int translateLegacyKeyCode(
            com.mojang.blaze3d.platform.InputConstants.Type type,
            int keyCode
    ) {
        if (type == com.mojang.blaze3d.platform.InputConstants.Type.MOUSE) {
            return switch (keyCode) {
                case 0 -> com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
                case 1 -> com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;
                case 2 -> com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE;
                default -> {
                    if (keyCode >= 3 && keyCode <= 7) {
                        yield keyCode + 1;
                    }
                    yield (keyCode > 0 && keyCode <= 8) ? keyCode : 0;
                }
            };
        }
        if (keyCode <= 0) {
            return com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue();
        }
        if (keyCode >= 65 && keyCode <= 90) {
            return com.mojang.blaze3d.platform.InputConstants.KEY_A + (keyCode - 65);
        }
        if (keyCode >= 49 && keyCode <= 57) {
            return com.mojang.blaze3d.platform.InputConstants.KEY_1 + (keyCode - 49);
        }
        if (keyCode >= 290 && keyCode <= 301) {
            return com.mojang.blaze3d.platform.InputConstants.KEY_F1 + (keyCode - 290);
        }
        if (keyCode >= 302 && keyCode <= 313) {
            return com.mojang.blaze3d.platform.InputConstants.KEY_F13 + (keyCode - 302);
        }
        if (keyCode >= 321 && keyCode <= 329) {
            return com.mojang.blaze3d.platform.InputConstants.KEY_NUMPAD1 + (keyCode - 321);
        }
        return switch (keyCode) {
            case 32 -> com.mojang.blaze3d.platform.InputConstants.KEY_SPACE;
            case 39 -> com.mojang.blaze3d.platform.InputConstants.KEY_APOSTROPHE;
            case 44 -> com.mojang.blaze3d.platform.InputConstants.KEY_COMMA;
            case 45 -> com.mojang.blaze3d.platform.InputConstants.KEY_MINUS;
            case 46 -> com.mojang.blaze3d.platform.InputConstants.KEY_PERIOD;
            case 47 -> com.mojang.blaze3d.platform.InputConstants.KEY_SLASH;
            case 48 -> com.mojang.blaze3d.platform.InputConstants.KEY_0;
            case 59 -> com.mojang.blaze3d.platform.InputConstants.KEY_SEMICOLON;
            case 61 -> com.mojang.blaze3d.platform.InputConstants.KEY_EQUALS;
            case 91 -> com.mojang.blaze3d.platform.InputConstants.KEY_LBRACKET;
            case 92 -> com.mojang.blaze3d.platform.InputConstants.KEY_BACKSLASH;
            case 93 -> com.mojang.blaze3d.platform.InputConstants.KEY_RBRACKET;
            case 96 -> com.mojang.blaze3d.platform.InputConstants.KEY_GRAVE;
            case 256 -> com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE;
            case 257 -> com.mojang.blaze3d.platform.InputConstants.KEY_RETURN;
            case 258 -> com.mojang.blaze3d.platform.InputConstants.KEY_TAB;
            case 259 -> com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE;
            case 260 -> com.mojang.blaze3d.platform.InputConstants.KEY_INSERT;
            case 261 -> com.mojang.blaze3d.platform.InputConstants.KEY_DELETE;
            case 262 -> com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT;
            case 263 -> com.mojang.blaze3d.platform.InputConstants.KEY_LEFT;
            case 264 -> com.mojang.blaze3d.platform.InputConstants.KEY_DOWN;
            case 265 -> com.mojang.blaze3d.platform.InputConstants.KEY_UP;
            case 266 -> com.mojang.blaze3d.platform.InputConstants.KEY_PAGEUP;
            case 267 -> com.mojang.blaze3d.platform.InputConstants.KEY_PAGEDOWN;
            case 268 -> com.mojang.blaze3d.platform.InputConstants.KEY_HOME;
            case 269 -> com.mojang.blaze3d.platform.InputConstants.KEY_END;
            case 280 -> com.mojang.blaze3d.platform.InputConstants.KEY_CAPSLOCK;
            case 281 -> com.mojang.blaze3d.platform.InputConstants.KEY_SCROLLLOCK;
            case 282 -> com.mojang.blaze3d.platform.InputConstants.KEY_NUMLOCK;
            case 283 -> com.mojang.blaze3d.platform.InputConstants.KEY_PRINTSCREEN;
            case 284 -> com.mojang.blaze3d.platform.InputConstants.KEY_PAUSE;
            case 320 -> com.mojang.blaze3d.platform.InputConstants.KEY_NUMPAD0;
            case 330 -> 99;
            case 331 -> 84;
            case 332 -> com.mojang.blaze3d.platform.InputConstants.KEY_MULTIPLY;
            case 333 -> 86;
            case 334 -> com.mojang.blaze3d.platform.InputConstants.KEY_ADD;
            case 335 -> com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER;
            case 336 -> com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADEQUALS;
            case 340 -> com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT;
            case 341 -> com.mojang.blaze3d.platform.InputConstants.KEY_LCONTROL;
            case 342 -> com.mojang.blaze3d.platform.InputConstants.KEY_LALT;
            case 343 -> com.mojang.blaze3d.platform.InputConstants.KEY_LGUI;
            case 344 -> com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT;
            case 345 -> com.mojang.blaze3d.platform.InputConstants.KEY_RCONTROL;
            case 346 -> com.mojang.blaze3d.platform.InputConstants.KEY_RALT;
            case 347 -> com.mojang.blaze3d.platform.InputConstants.KEY_RGUI;
            default -> (keyCode > 0 && keyCode < 512)
                    ? keyCode
                    : com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue();
        };
    }

    /** Backports pre-26.3 vanilla 3-arg {@code KeyMapping(String, int, String)} constructor. */
    public static net.minecraft.client.KeyMapping createKeyMapping(
            String description,
            int keyCode,
            String category
    ) {
        com.mojang.blaze3d.platform.InputConstants.Type resolvedType =
                com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD;
        return new net.minecraft.client.KeyMapping(
                description,
                resolvedType,
                translateLegacyKeyCode(resolvedType, keyCode),
                net.minecraft.client.KeyMapping.Category.MISC
        );
    }

    /** Backports pre-26.3 vanilla 4-arg {@code KeyMapping(String, InputConstants.Type, int, String)} constructor. */
    public static net.minecraft.client.KeyMapping createKeyMapping(
            String description,
            com.mojang.blaze3d.platform.InputConstants.Type type,
            int keyCode,
            String category
    ) {
        com.mojang.blaze3d.platform.InputConstants.Type resolvedType =
                type != null ? type : com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD;
        return new net.minecraft.client.KeyMapping(
                description,
                resolvedType,
                translateLegacyKeyCode(resolvedType, keyCode),
                net.minecraft.client.KeyMapping.Category.MISC
        );
    }

    /** Translates legacy GLFW keycodes passed to 26.3 {@code KeyMapping(String, int, Category)}. */
    public static net.minecraft.client.KeyMapping createKeyMapping(
            String description,
            int keyCode,
            net.minecraft.client.KeyMapping.Category category
    ) {
        return createKeyMapping(
                description,
                com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD,
                keyCode,
                category,
                0
        );
    }

    /** Translates legacy GLFW keycodes passed to 26.3 {@code KeyMapping(String, Type, int, Category)}. */
    public static net.minecraft.client.KeyMapping createKeyMapping(
            String description,
            com.mojang.blaze3d.platform.InputConstants.Type type,
            int keyCode,
            net.minecraft.client.KeyMapping.Category category
    ) {
        return createKeyMapping(description, type, keyCode, category, 0);
    }

    /** Translates legacy GLFW keycodes passed to 26.3 {@code KeyMapping(String, Type, int, Category, int)}. */
    public static net.minecraft.client.KeyMapping createKeyMapping(
            String description,
            com.mojang.blaze3d.platform.InputConstants.Type type,
            int keyCode,
            net.minecraft.client.KeyMapping.Category category,
            int order
    ) {
        com.mojang.blaze3d.platform.InputConstants.Type resolvedType =
                type != null ? type : com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD;
        return new net.minecraft.client.KeyMapping(
                description,
                resolvedType,
                translateLegacyKeyCode(resolvedType, keyCode),
                category != null ? category : net.minecraft.client.KeyMapping.Category.MISC,
                order
        );
    }

    private static final ItemRenderer LEGACY_ITEM_RENDERER = new ItemRenderer();
    private static final BlockRenderDispatcher LEGACY_BLOCK_RENDERER = new BlockRenderDispatcher();
    private static net.minecraft.client.renderer.RenderBuffers fallbackRenderBuffers;

    public static net.minecraft.client.gui.screens.Screen getScreen(net.minecraft.client.Minecraft mc) {
        return mc != null && mc.gui != null ? mc.gui.screen() : null;
    }

    public static void setScreen(net.minecraft.client.Minecraft mc, net.minecraft.client.gui.screens.Screen screen) {
        if (mc != null && mc.gui != null) {
            mc.gui.setScreen(screen);
        }
    }

    public static net.minecraft.client.gui.screens.Overlay getOverlay(net.minecraft.client.Minecraft mc) {
        return mc != null && mc.gui != null ? mc.gui.overlay() : null;
    }

    public static void setOverlay(net.minecraft.client.Minecraft mc, net.minecraft.client.gui.screens.Overlay overlay) {
        if (mc != null && mc.gui != null) {
            mc.gui.setOverlay(overlay);
        }
    }

    public static void setOverlayMessage(net.minecraft.client.gui.Gui gui, Component message, boolean animateColor) {
        if (gui != null && gui.hud != null && message != null) {
            gui.hud.setOverlayMessage(message, animateColor);
        }
    }

    public static ItemRenderer getItemRenderer(net.minecraft.client.Minecraft mc) {
        return LEGACY_ITEM_RENDERER;
    }

    public static ItemRenderer getContextItemRenderer(
            net.minecraft.client.renderer.entity.EntityRendererProvider.Context ctx
    ) {
        return LEGACY_ITEM_RENDERER;
    }

    public static BlockRenderDispatcher getBlockRenderer(net.minecraft.client.Minecraft mc) {
        return LEGACY_BLOCK_RENDERER;
    }

    private static volatile net.minecraft.client.model.geom.EntityModelSet vanillaEntityModelsFallback;

    public static net.minecraft.client.model.geom.EntityModelSet getEntityModels(net.minecraft.client.Minecraft mc) {
        if (mc != null && mc.getModelManager() != null) {
            net.minecraft.client.model.geom.EntityModelSet live = mc.getEntityModels();
            if (live != null) {
                try {
                    live.bakeLayer(net.minecraft.client.model.geom.ModelLayers.PLAYER);
                    return live;
                } catch (IllegalArgumentException ignored) {
                    // ModelManager creates an empty EntityModelSet before initial resource reload completes.
                }
            }
        }
        net.minecraft.client.model.geom.EntityModelSet cached = vanillaEntityModelsFallback;
        if (cached == null) {
            java.util.Map<net.minecraft.client.model.geom.ModelLayerLocation, net.minecraft.client.model.geom.builders.LayerDefinition> merged =
                    new java.util.HashMap<>();
            try {
                java.util.Map<net.minecraft.client.model.geom.ModelLayerLocation, net.minecraft.client.model.geom.builders.LayerDefinition> roots =
                        net.minecraft.client.model.geom.LayerDefinitions.createRoots();
                if (roots != null) {
                    merged.putAll(roots);
                }
            } catch (Throwable ignored) {
            }
            for (var entry : FabricClientRenderingBridge.REGISTERED_LAYER_SUPPLIERS.entrySet()) {
                try {
                    net.minecraft.client.model.geom.builders.LayerDefinition def = entry.getValue().get();
                    merged.put(entry.getKey(), def != null ? def : FabricClientRenderingBridge.emptyLayer());
                } catch (Throwable ignored) {
                    merged.put(entry.getKey(), FabricClientRenderingBridge.emptyLayer());
                }
            }
            cached = merged.isEmpty()
                    ? net.minecraft.client.model.geom.EntityModelSet.EMPTY
                    : new net.minecraft.client.model.geom.EntityModelSet(java.util.Collections.unmodifiableMap(merged));
            vanillaEntityModelsFallback = cached;
        }
        return cached;
    }

    public static float getFrameTime(net.minecraft.client.Minecraft mc) {
        return mc != null && mc.getDeltaTracker() != null
                ? mc.getDeltaTracker().getGameTimeDeltaPartialTick(false)
                : 0.0F;
    }

    public static net.minecraft.client.DeltaTracker getTimer(net.minecraft.client.Minecraft mc) {
        return mc != null && mc.getDeltaTracker() != null
                ? mc.getDeltaTracker()
                : net.minecraft.client.DeltaTracker.ONE;
    }

    public static net.minecraft.util.profiling.ProfilerFiller getProfiler(net.minecraft.client.Minecraft mc) {
        return net.minecraft.util.profiling.Profiler.get();
    }

    public static net.minecraft.client.renderer.RenderBuffers getRenderBuffers(net.minecraft.client.Minecraft mc) {
        if (fallbackRenderBuffers == null) {
            fallbackRenderBuffers = new net.minecraft.client.renderer.RenderBuffers(1);
        }
        return fallbackRenderBuffers;
    }

    public static boolean isKeyDown(com.mojang.blaze3d.platform.Window window, int key) {
        return isKeyDown(0L, key);
    }

    public static boolean isKeyDown(long windowHandle, int key) {
        int sdlKey = translateLegacyKeyCode(com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD, key);
        if (sdlKey <= 0) {
            return false;
        }
        try {
            return com.mojang.blaze3d.platform.InputConstants.isKeyDown(sdlKey);
        } catch (IndexOutOfBoundsException | UnsatisfiedLinkError ignored) {
            return false;
        }
    }

    public static net.minecraft.ChatFormatting getTeamColor(net.minecraft.world.scores.PlayerTeam team) {
        if (team == null) {
            return net.minecraft.ChatFormatting.RESET;
        }
        return team.getColor().map(tc -> {
            try {
                return net.minecraft.ChatFormatting.valueOf(tc.name());
            } catch (IllegalArgumentException ignored) {
                return net.minecraft.ChatFormatting.RESET;
            }
        }).orElse(net.minecraft.ChatFormatting.RESET);
    }

    public static net.minecraft.client.renderer.feature.FeatureRenderDispatcher createFeatureRenderDispatcher(
            Object submitStorage,
            net.minecraft.client.resources.model.ModelManager modelManager,
            Object bufferSource,
            net.minecraft.client.resources.model.sprite.AtlasManager atlasManager,
            Object outlineBufferSource,
            Object crumblingBufferSource,
            Font font,
            net.minecraft.client.renderer.state.GameRenderState gameRenderState
    ) {
        return new net.minecraft.client.renderer.feature.FeatureRenderDispatcher(
                getRenderBuffers(null),
                modelManager,
                atlasManager,
                font,
                gameRenderState
        );
    }

    private static final ItemInHandRenderer LEGACY_ITEM_IN_HAND_RENDERER = new ItemInHandRenderer();

    public static ItemInHandRenderer getItemInHandRenderer(
            net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher
    ) {
        return LEGACY_ITEM_IN_HAND_RENDERER;
    }

    public static net.minecraft.client.renderer.entity.EntityRendererProvider.Context createEntityRendererContext(
            net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher,
            ItemRenderer itemRenderer,
            BlockRenderDispatcher blockRenderer,
            ItemInHandRenderer itemInHandRenderer,
            net.minecraft.server.packs.resources.ResourceManager resourceManager,
            net.minecraft.client.model.geom.EntityModelSet modelSet,
            Font font
    ) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return new net.minecraft.client.renderer.entity.EntityRendererProvider.Context(
                dispatcher,
                dispatcher != null ? dispatcher.blockModelResolver : null,
                mc != null ? mc.getItemModelResolver() : null,
                mc != null ? mc.getMapRenderer() : null,
                resourceManager,
                modelSet != null ? modelSet : getEntityModels(mc),
                dispatcher != null && dispatcher.equipmentAssets != null
                        ? dispatcher.equipmentAssets
                        : new net.minecraft.client.resources.model.EquipmentAssetManager(),
                mc != null ? mc.getAtlasManager() : null,
                font != null ? font : (mc != null ? mc.font : null),
                mc != null ? mc.playerSkinRenderCache() : null,
                dispatcher != null ? dispatcher.palettedTextures : null
        );
    }

    public static net.minecraft.client.resources.model.ModelManager getContextModelManager(
            net.minecraft.client.renderer.entity.EntityRendererProvider.Context context
    ) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return mc != null ? mc.getModelManager() : null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.client.renderer.entity.layers.BeeStingerLayer<?> createBeeStingerLayer(
            net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?, ?> renderer
    ) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher =
                mc != null ? mc.getEntityRenderDispatcher() : null;
        net.minecraft.client.renderer.entity.EntityRendererProvider.Context ctx =
                createEntityRendererContext(dispatcher, LEGACY_ITEM_RENDERER, LEGACY_BLOCK_RENDERER,
                        LEGACY_ITEM_IN_HAND_RENDERER, null, getEntityModels(mc), null);
        return new net.minecraft.client.renderer.entity.layers.BeeStingerLayer(renderer, ctx);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.client.renderer.entity.layers.Deadmau5EarsLayer createDeadmau5EarsLayer(
            net.minecraft.client.renderer.entity.RenderLayerParent<?, ?> parent
    ) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return new net.minecraft.client.renderer.entity.layers.Deadmau5EarsLayer(
                (net.minecraft.client.renderer.entity.RenderLayerParent) parent,
                getEntityModels(mc)
        );
    }

    public static void registerEntityRendererSafe(
            net.minecraft.world.entity.EntityType<?> type,
            net.minecraft.client.renderer.entity.EntityRendererProvider<?> provider
    ) {
        try {
            FabricClientRenderingBridge.registerEntityRenderer(type, provider);
        } catch (Throwable ignored) {
        }
    }

    public static void registerBlockEntityRendererSafe(
            net.minecraft.world.level.block.entity.BlockEntityType<?> type,
            net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider<?, ?> provider
    ) {
        try {
            FabricClientRenderingBridge.registerBlockEntityRenderer(type, provider);
        } catch (Throwable ignored) {
        }
    }

    public static java.util.stream.Stream<net.minecraft.client.model.geom.ModelPart> getModelPartAllPartsStream(
            net.minecraft.client.model.geom.ModelPart part
    ) {
        return part != null ? part.getAllParts().stream() : java.util.stream.Stream.empty();
    }

    public static ItemInHandRenderer getContextItemInHandRenderer(
            net.minecraft.client.renderer.entity.EntityRendererProvider.Context ctx
    ) {
        return LEGACY_ITEM_IN_HAND_RENDERER;
    }

    public static BlockRenderDispatcher getContextBlockRenderDispatcher(
            net.minecraft.client.renderer.entity.EntityRendererProvider.Context ctx
    ) {
        return LEGACY_BLOCK_RENDERER;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.client.renderer.entity.layers.ItemInHandLayer<?, ?> createItemInHandLayer(
            net.minecraft.client.renderer.entity.RenderLayerParent<?, ?> parent,
            ItemInHandRenderer itemInHandRenderer
    ) {
        return new net.minecraft.client.renderer.entity.layers.ItemInHandLayer(
                (net.minecraft.client.renderer.entity.RenderLayerParent) parent
        );
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.client.renderer.entity.layers.CrossedArmsItemLayer<?, ?> createCrossedArmsItemLayer(
            net.minecraft.client.renderer.entity.RenderLayerParent<?, ?> parent,
            ItemInHandRenderer itemInHandRenderer
    ) {
        return new net.minecraft.client.renderer.entity.layers.CrossedArmsItemLayer(
                (net.minecraft.client.renderer.entity.RenderLayerParent) parent
        );
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer<?, ?> createPlayerItemInHandLayer(
            net.minecraft.client.renderer.entity.RenderLayerParent<?, ?> parent,
            ItemInHandRenderer itemInHandRenderer
    ) {
        return new net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer(
                (net.minecraft.client.renderer.entity.RenderLayerParent) parent
        );
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.client.renderer.entity.layers.CustomHeadLayer<?, ?> createCustomHeadLayer(
            net.minecraft.client.renderer.entity.RenderLayerParent<?, ?> parent,
            net.minecraft.client.model.geom.EntityModelSet modelSet,
            ItemInHandRenderer itemInHandRenderer
    ) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return new net.minecraft.client.renderer.entity.layers.CustomHeadLayer(
                (net.minecraft.client.renderer.entity.RenderLayerParent) parent,
                modelSet != null ? modelSet : getEntityModels(mc),
                mc != null ? mc.playerSkinRenderCache() : null
        );
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.client.renderer.entity.layers.ArrowLayer<?> createArrowLayer(
            net.minecraft.client.renderer.entity.EntityRendererProvider.Context ctx,
            net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?, ?> renderer
    ) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher =
                mc != null ? mc.getEntityRenderDispatcher() : null;
        net.minecraft.client.renderer.entity.EntityRendererProvider.Context safeCtx = ctx != null ? ctx
                : createEntityRendererContext(dispatcher, LEGACY_ITEM_RENDERER, LEGACY_BLOCK_RENDERER,
                        LEGACY_ITEM_IN_HAND_RENDERER, null, getEntityModels(mc), null);
        return new net.minecraft.client.renderer.entity.layers.ArrowLayer(
                (net.minecraft.client.renderer.entity.LivingEntityRenderer) renderer,
                safeCtx
        );
    }

    public static net.minecraft.client.model.geom.ModelLayerLocation resolveArmorModelLayer(String fieldName) {
        if (fieldName != null) {
            try {
                Object val = net.minecraft.client.model.geom.ModelLayers.class.getField(fieldName).get(null);
                if (val instanceof net.minecraft.client.model.geom.ModelLayerLocation loc) {
                    return loc;
                }
            } catch (Throwable ignored) {
            }
            boolean isInner = fieldName.endsWith("_INNER_ARMOR");
            boolean isOuter = fieldName.endsWith("_OUTER_ARMOR");
            if (isInner || isOuter) {
                String setName = (isInner
                        ? fieldName.substring(0, fieldName.length() - "_INNER_ARMOR".length())
                        : fieldName.substring(0, fieldName.length() - "_OUTER_ARMOR".length())) + "_ARMOR";
                try {
                    Object set = net.minecraft.client.model.geom.ModelLayers.class.getField(setName).get(null);
                    if (set instanceof net.minecraft.client.renderer.entity.ArmorModelSet<?> armorSet) {
                        Object part = isInner ? armorSet.legs() : armorSet.chest();
                        if (part instanceof net.minecraft.client.model.geom.ModelLayerLocation loc) {
                            return loc;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return net.minecraft.client.model.geom.ModelLayers.PLAYER_ARMOR.chest();
    }

    public static void copyModelPartPose(
            net.minecraft.client.model.geom.ModelPart target,
            net.minecraft.client.model.geom.ModelPart source
    ) {
        if (target != null && source != null) {
            target.loadPose(source.storePose());
        }
    }

    // --- v32 Skipped CameraInvoker Compatibility Helpers ---

    private static volatile java.lang.reflect.Method camSetPositionMethod;
    private static volatile java.lang.reflect.Method camSetRotationMethod;
    private static volatile java.lang.reflect.Method camMoveMethod;
    private static volatile java.lang.reflect.Method camGetMaxZoomMethod;

    public static void cameraSetPosition(Object camera, double x, double y, double z) {
        if (!(camera instanceof net.minecraft.client.Camera cam)) {
            return;
        }
        try {
            java.lang.reflect.Method m = camSetPositionMethod;
            if (m == null) {
                m = net.minecraft.client.Camera.class.getDeclaredMethod("setPosition", double.class, double.class, double.class);
                m.setAccessible(true);
                camSetPositionMethod = m;
            }
            m.invoke(cam, x, y, z);
        } catch (Throwable ignored) {
        }
    }

    public static void cameraSetRotation(Object camera, float yaw, float pitch, float roll) {
        if (!(camera instanceof net.minecraft.client.Camera cam)) {
            return;
        }
        try {
            java.lang.reflect.Method m = camSetRotationMethod;
            if (m == null) {
                m = net.minecraft.client.Camera.class.getDeclaredMethod("setRotation", float.class, float.class);
                m.setAccessible(true);
                camSetRotationMethod = m;
            }
            m.invoke(cam, yaw, pitch);
        } catch (Throwable ignored) {
        }
    }

    public static void cameraMove(Object camera, float forward, float up, float right) {
        if (!(camera instanceof net.minecraft.client.Camera cam)) {
            return;
        }
        try {
            java.lang.reflect.Method m = camMoveMethod;
            if (m == null) {
                m = net.minecraft.client.Camera.class.getDeclaredMethod("move", float.class, float.class, float.class);
                m.setAccessible(true);
                camMoveMethod = m;
            }
            m.invoke(cam, forward, up, right);
        } catch (Throwable ignored) {
        }
    }

    public static float cameraGetMaxZoom(Object camera, float maxZoom) {
        if (!(camera instanceof net.minecraft.client.Camera cam)) {
            return maxZoom;
        }
        try {
            java.lang.reflect.Method m = camGetMaxZoomMethod;
            if (m == null) {
                m = net.minecraft.client.Camera.class.getDeclaredMethod("getMaxZoom", float.class);
                m.setAccessible(true);
                camGetMaxZoomMethod = m;
            }
            Object res = m.invoke(cam, maxZoom);
            if (res instanceof Float f) {
                return f;
            }
        } catch (Throwable ignored) {
        }
        return maxZoom;
    }

    // --- v34 Gui -> Gui.hud, BossHealthOverlay.getEvents & KeyMapping Compatibility ---

    private static volatile java.lang.reflect.Field bossOverlayEventsField;

    public static net.minecraft.client.gui.components.BossHealthOverlay getBossOverlay(net.minecraft.client.gui.Gui gui) {
        return gui != null && gui.hud != null ? gui.hud.getBossOverlay() : null;
    }

    public static int getGuiTicks(net.minecraft.client.gui.Gui gui) {
        return gui != null && gui.hud != null ? gui.hud.getGuiTicks() : 0;
    }

    public static void setNowPlaying(net.minecraft.client.gui.Gui gui, Component text) {
        if (gui != null && gui.hud != null) {
            gui.hud.setNowPlaying(text);
        }
    }

    public static net.minecraft.client.gui.components.DebugScreenOverlay getDebugOverlay(net.minecraft.client.gui.Gui gui) {
        return gui != null && gui.hud != null ? gui.hud.getDebugOverlay() : null;
    }

    public static net.minecraft.client.gui.components.ChatComponent getChat(net.minecraft.client.gui.Gui gui) {
        return gui != null && gui.hud != null ? gui.hud.getChat() : null;
    }

    public static Font getGuiFont(net.minecraft.client.gui.Gui gui) {
        return gui != null && gui.hud != null ? gui.hud.getFont() : null;
    }

    public static net.minecraft.client.gui.components.spectator.SpectatorGui getSpectatorGui(net.minecraft.client.gui.Gui gui) {
        return gui != null && gui.hud != null ? gui.hud.getSpectatorGui() : null;
    }

    public static net.minecraft.client.gui.components.PlayerTabOverlay getTabList(net.minecraft.client.gui.Gui gui) {
        return gui != null && gui.hud != null ? gui.hud.getTabList() : null;
    }

    public static void setTitle(net.minecraft.client.gui.Gui gui, Component text) {
        if (gui != null && gui.hud != null) {
            gui.hud.setTitle(text);
        }
    }

    public static void setSubtitle(net.minecraft.client.gui.Gui gui, Component text) {
        if (gui != null && gui.hud != null) {
            gui.hud.setSubtitle(text);
        }
    }

    public static void setTimes(net.minecraft.client.gui.Gui gui, int fadeIn, int stay, int fadeOut) {
        if (gui != null && gui.hud != null) {
            gui.hud.setTimes(fadeIn, stay, fadeOut);
        }
    }

    public static void clearTitles(net.minecraft.client.gui.Gui gui) {
        if (gui != null && gui.hud != null) {
            gui.hud.clearTitles();
        }
    }

    public static void resetTitleTimes(net.minecraft.client.gui.Gui gui) {
        if (gui != null && gui.hud != null) {
            gui.hud.resetTitleTimes();
        }
    }

    @SuppressWarnings("unchecked")
    public static java.util.Map<java.util.UUID, net.minecraft.client.gui.components.LerpingBossEvent> getBossOverlayEvents(
            net.minecraft.client.gui.components.BossHealthOverlay overlay
    ) {
        if (overlay == null) {
            return java.util.Collections.emptyMap();
        }
        try {
            java.lang.reflect.Field f = bossOverlayEventsField;
            if (f == null) {
                f = net.minecraft.client.gui.components.BossHealthOverlay.class.getDeclaredField("events");
                f.setAccessible(true);
                bossOverlayEventsField = f;
            }
            Object raw = f.get(overlay);
            if (raw instanceof java.util.Map<?, ?> map) {
                return (java.util.Map<java.util.UUID, net.minecraft.client.gui.components.LerpingBossEvent>) map;
            }
        } catch (Throwable ignored) {
        }
        return java.util.Collections.emptyMap();
    }

    public static io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.KeyModifier getKeyMappingModifier(
            net.minecraft.client.KeyMapping mapping
    ) {
        return io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.KeyModifier.NONE;
    }

    public static boolean keyMappingMatchesMouse(net.minecraft.client.KeyMapping mapping, int button) {
        return mapping != null
                && mapping.matches(com.mojang.blaze3d.platform.InputConstants.Type.MOUSE.getOrCreate(button));
    }

    /** Registers built-in {@code neoforge:composite}, {@code neoforge:trimmed_armor}, standalone models, and {@code mc_bridge:legacy_spawn_egg}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void registerBuiltinModelExtensions() {
        try {
            FabricModelLoadingBridge.registerAll();
        } catch (Throwable ignored) {
        }
        try {
            ((net.minecraft.util.ExtraCodecs.LateBoundIdMapper)
                    net.minecraft.client.renderer.item.ItemModels.ID_MAPPER)
                    .put(Identifier.fromNamespaceAndPath("neoforge", "trimmed_armor"), NeoforgeTrimmedArmorItemModel.MAP_CODEC);
        } catch (Throwable ignored) {
        }
        try {
            ((net.minecraft.util.ExtraCodecs.LateBoundIdMapper)
                    net.minecraft.client.color.item.ItemTintSources.ID_MAPPER)
                    .put(Identifier.fromNamespaceAndPath("mc_bridge", "legacy_spawn_egg"), LegacySpawnEggTintSource.MAP_CODEC);
        } catch (Throwable ignored) {
        }
    }

    /** Isolates client-only {@code fabric-model-loading-api-v1} references so common/server linking never loads them. */
    public static final class FabricModelLoadingBridge {
        private FabricModelLoadingBridge() {}

        static void registerAll() {
            net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel.register(
                    Identifier.fromNamespaceAndPath("neoforge", "composite"),
                    NeoforgeCompositeBlockStateModel.MAP_CODEC
            );
            net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin.register(
                    FabricModelLoadingBridge::applyStandaloneModels
            );
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        static void applyStandaloneModels(
                net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin.Context ctx
        ) {
            if (ctx == null) {
                return;
            }
            for (var entry : io.github.mcbridge.shim.forge.LegacyClientEventsBridge.ModelEvent.RegisterStandalone
                    .registeredEntries().entrySet()) {
                var key = entry.getKey();
                var model = entry.getValue();
                if (key == null || model == null) {
                    continue;
                }
                Object rawKey = key.fabricKey();
                if (rawKey instanceof net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey<?> extraKey) {
                    ctx.addModel(
                            (net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey) extraKey,
                            new net.fabricmc.fabric.api.client.model.loading.v1.UnbakedExtraModel<Object>() {
                                @Override
                                public void resolveDependencies(
                                        net.minecraft.client.resources.model.ResolvableModel.Resolver resolver
                                ) {
                                    model.resolveDependencies(resolver);
                                }

                                @Override
                                public Object bake(net.minecraft.client.resources.model.ModelBaker baker) {
                                    return model.bake(baker);
                                }
                            });
                }
            }
        }

        public static Object createExtraModelKey(String debugName) {
            return net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey.create(
                    () -> debugName != null ? debugName : "standalone"
            );
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        static <T> T getStandaloneModel(
                net.minecraft.client.resources.model.ModelManager manager,
                io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.StandaloneModelKey<T> key
        ) {
            if (manager instanceof net.fabricmc.fabric.api.client.model.loading.v1.FabricModelManager fmm
                    && key != null
                    && key.fabricKey() instanceof net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey<?> ek) {
                return (T) fmm.getModel((net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey) ek);
            }
            return null;
        }
    }

    /** Isolates client-only {@code fabric-rendering-v1} registry calls so server linking never loads them. */
    public static final class FabricClientRenderingBridge {
        private static final java.util.Set<net.minecraft.client.model.geom.ModelLayerLocation> REGISTERED_LAYERS =
                java.util.concurrent.ConcurrentHashMap.newKeySet();
        private static final java.util.Map<
                net.minecraft.client.model.geom.ModelLayerLocation,
                java.util.function.Supplier<net.minecraft.client.model.geom.builders.LayerDefinition>
        > REGISTERED_LAYER_SUPPLIERS = new java.util.concurrent.ConcurrentHashMap<>();
        private static final java.util.Set<net.minecraft.world.entity.EntityType<?>> REGISTERED_ENTITY_RENDERERS =
                java.util.concurrent.ConcurrentHashMap.newKeySet();
        private static final java.util.Set<net.minecraft.world.level.block.entity.BlockEntityType<?>> REGISTERED_BLOCK_ENTITY_RENDERERS =
                java.util.concurrent.ConcurrentHashMap.newKeySet();

        private FabricClientRenderingBridge() {}

        private static net.minecraft.client.model.geom.builders.LayerDefinition emptyLayer() {
            return net.minecraft.client.model.geom.builders.LayerDefinition.create(
                    new net.minecraft.client.model.geom.builders.MeshDefinition(), 16, 16
            );
        }

        public static void registerModelLayer(
                net.minecraft.client.model.geom.ModelLayerLocation loc,
                java.util.function.Supplier<net.minecraft.client.model.geom.builders.LayerDefinition> supplier
        ) {
            if (loc == null || supplier == null || !REGISTERED_LAYERS.add(loc)) {
                return;
            }
            REGISTERED_LAYER_SUPPLIERS.put(loc, supplier);
            vanillaEntityModelsFallback = null;
            net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry.registerModelLayer(loc, () -> {
                try {
                    net.minecraft.client.model.geom.builders.LayerDefinition def = supplier.get();
                    return def != null ? def : emptyLayer();
                } catch (Throwable t) {
                    return emptyLayer();
                }
            });
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public static void registerEntityRenderer(
                net.minecraft.world.entity.EntityType<?> type,
                net.minecraft.client.renderer.entity.EntityRendererProvider<?> provider
        ) {
            if (type == null || provider == null || !REGISTERED_ENTITY_RENDERERS.add(type)) {
                return;
            }
            net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(
                    (net.minecraft.world.entity.EntityType) type,
                    ctx -> wrapEntityRendererProvider(provider, ctx)
            );
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public static net.minecraft.client.renderer.entity.EntityRenderer<?, ?> wrapEntityRendererProvider(
                net.minecraft.client.renderer.entity.EntityRendererProvider<?> provider,
                net.minecraft.client.renderer.entity.EntityRendererProvider.Context ctx
        ) {
            try {
                net.minecraft.client.renderer.entity.EntityRenderer<?, ?> renderer =
                        ((net.minecraft.client.renderer.entity.EntityRendererProvider) provider).create(ctx);
                if (renderer != null) {
                    if (isValidMc263EntityRenderer(renderer)) {
                        return renderer;
                    }
                    java.lang.reflect.Method legacyRender = findLegacyRenderMethod(renderer.getClass());
                    if (legacyRender != null) {
                        return new LegacyEntityRendererAdapter(ctx, renderer, legacyRender);
                    }
                    if (renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?, ?> ler) {
                        java.lang.reflect.Method legacyTex = findLegacyTextureMethod(renderer.getClass());
                        if (legacyTex != null) {
                            return new LegacyLivingEntityRendererAdapter(ctx, ler, legacyTex);
                        }
                    }
                }
            } catch (Throwable t) {
                logOnceRendererWarning(provider != null ? provider.getClass().getName() : "null", t);
            }
            return new NoopEntityRenderer(ctx);
        }

        private static final java.util.Set<String> LOGGED_RENDERER_WARNINGS =
                java.util.concurrent.ConcurrentHashMap.newKeySet();

        private static void logOnceRendererWarning(String key, Throwable t) {
            if (key != null && LOGGED_RENDERER_WARNINGS.add(key)) {
                io.github.mcbridge.BridgeMod.LOGGER.warn("EntityRenderer bridge issue for {}: {}", key, t.toString());
            }
        }

        private static java.lang.reflect.Method findLegacyRenderMethod(Class<?> cls) {
            for (Class<?> cur = cls; cur != null && cur != net.minecraft.client.renderer.entity.EntityRenderer.class && cur != Object.class; cur = cur.getSuperclass()) {
                java.lang.reflect.Method bridgeFallback = null;
                for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                    if (!"render".equals(m.getName()) || m.getParameterCount() != 6) {
                        continue;
                    }
                    if (java.lang.reflect.Modifier.isAbstract(m.getModifiers())) {
                        continue;
                    }
                    Class<?>[] p = m.getParameterTypes();
                    if (net.minecraft.world.entity.Entity.class.isAssignableFrom(p[0])
                            && p[1] == float.class
                            && p[2] == float.class
                            && p[3] == PoseStack.class
                            && MultiBufferSource.class.isAssignableFrom(p[4])
                            && p[5] == int.class) {
                        if (!m.isBridge() && !m.isSynthetic()) {
                            m.setAccessible(true);
                            return m;
                        }
                        if (bridgeFallback == null) {
                            bridgeFallback = m;
                        }
                    }
                }
                if (bridgeFallback != null) {
                    bridgeFallback.setAccessible(true);
                    return bridgeFallback;
                }
            }
            return null;
        }

        private static java.lang.reflect.Method findLegacyTextureMethod(Class<?> cls) {
            for (Class<?> cur = cls; cur != null && cur != net.minecraft.client.renderer.entity.EntityRenderer.class && cur != Object.class; cur = cur.getSuperclass()) {
                java.lang.reflect.Method bridgeFallback = null;
                for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                    if (!"getTextureLocation".equals(m.getName()) || m.getParameterCount() != 1) {
                        continue;
                    }
                    if (java.lang.reflect.Modifier.isAbstract(m.getModifiers()) || m.getReturnType() != Identifier.class) {
                        continue;
                    }
                    Class<?> p0 = m.getParameterTypes()[0];
                    if (net.minecraft.world.entity.Entity.class.isAssignableFrom(p0)
                            && !net.minecraft.client.renderer.entity.state.EntityRenderState.class.isAssignableFrom(p0)) {
                        if (!m.isBridge() && !m.isSynthetic()) {
                            m.setAccessible(true);
                            return m;
                        }
                        if (bridgeFallback == null) {
                            bridgeFallback = m;
                        }
                    }
                }
                if (bridgeFallback != null) {
                    bridgeFallback.setAccessible(true);
                    return bridgeFallback;
                }
            }
            return null;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public static void registerBlockEntityRenderer(
                net.minecraft.world.level.block.entity.BlockEntityType<?> type,
                net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider<?, ?> provider
        ) {
            if (type == null || provider == null || !REGISTERED_BLOCK_ENTITY_RENDERERS.add(type)) {
                return;
            }
            net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry.register(
                    (net.minecraft.world.level.block.entity.BlockEntityType) type,
                    ctx -> wrapBlockEntityRendererProvider(provider, ctx)
            );
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public static net.minecraft.client.renderer.blockentity.BlockEntityRenderer<?, ?> wrapBlockEntityRendererProvider(
                net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider<?, ?> provider,
                net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider.Context ctx
        ) {
            try {
                net.minecraft.client.renderer.blockentity.BlockEntityRenderer<?, ?> renderer =
                        ((net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider) provider).create(ctx);
                if (renderer != null && isValidMc263BlockEntityRenderer(renderer)) {
                    return renderer;
                }
            } catch (Throwable ignored) {
            }
            return new NoopBlockEntityRenderer();
        }

        static boolean isValidMc263EntityRenderer(net.minecraft.client.renderer.entity.EntityRenderer<?, ?> renderer) {
            if (renderer == null) {
                return false;
            }
            try {
                Class<?> cls = renderer.getClass();
                java.lang.reflect.Method createState = cls.getMethod("createRenderState");
                if (java.lang.reflect.Modifier.isAbstract(createState.getModifiers())) {
                    return false;
                }
                if (renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?, ?>) {
                    java.lang.reflect.Method getTex = cls.getMethod(
                            "getTextureLocation",
                            net.minecraft.client.renderer.entity.state.LivingEntityRenderState.class
                    );
                    if (java.lang.reflect.Modifier.isAbstract(getTex.getModifiers())) {
                        return false;
                    }
                }
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        static boolean isValidMc263BlockEntityRenderer(
                net.minecraft.client.renderer.blockentity.BlockEntityRenderer<?, ?> renderer
        ) {
            if (renderer == null) {
                return false;
            }
            try {
                Class<?> cls = renderer.getClass();
                java.lang.reflect.Method createState = cls.getMethod("createRenderState");
                if (java.lang.reflect.Modifier.isAbstract(createState.getModifiers())) {
                    return false;
                }
                java.lang.reflect.Method submit = cls.getMethod(
                        "submit",
                        net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState.class,
                        PoseStack.class,
                        net.minecraft.client.renderer.SubmitNodeCollector.class,
                        net.minecraft.client.renderer.state.level.CameraRenderState.class
                );
                return !java.lang.reflect.Modifier.isAbstract(submit.getModifiers());
            } catch (Throwable ignored) {
                return false;
            }
        }

        public static void registerBlockTintSources(
                java.util.List<?> sources,
                net.minecraft.world.level.block.Block... blocks
        ) {
            if (sources == null || sources.isEmpty() || blocks == null || blocks.length == 0) {
                return;
            }
            java.util.List<net.minecraft.client.color.block.BlockTintSource> typedSources = new java.util.ArrayList<>();
            for (Object s : sources) {
                if (s instanceof net.minecraft.client.color.block.BlockTintSource bts) {
                    typedSources.add(bts);
                }
            }
            java.util.List<net.minecraft.world.level.block.Block> filtered = new java.util.ArrayList<>();
            for (net.minecraft.world.level.block.Block b : blocks) {
                if (b != null) {
                    filtered.add(b);
                }
            }
            if (!typedSources.isEmpty() && !filtered.isEmpty()) {
                net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry.register(
                        typedSources,
                        filtered.toArray(net.minecraft.world.level.block.Block[]::new)
                );
            }
        }

        public static final class RecordingVertexBatch implements VertexConsumer {
            private float[] x = new float[64];
            private float[] y = new float[64];
            private float[] z = new float[64];
            private float[] u = new float[64];
            private float[] v = new float[64];
            private float[] nx = new float[64];
            private float[] ny = new float[64];
            private float[] nz = new float[64];
            private int[] argb = new int[64];
            private int[] u1 = new int[64];
            private int[] v1 = new int[64];
            private int[] u2 = new int[64];
            private int[] v2 = new int[64];
            private int count = 0;

            public int vertexCount() {
                return count;
            }

            private void ensureCapacity(int minCap) {
                if (minCap <= x.length) {
                    return;
                }
                int next = Math.max(minCap, x.length * 2);
                x = java.util.Arrays.copyOf(x, next);
                y = java.util.Arrays.copyOf(y, next);
                z = java.util.Arrays.copyOf(z, next);
                u = java.util.Arrays.copyOf(u, next);
                v = java.util.Arrays.copyOf(v, next);
                nx = java.util.Arrays.copyOf(nx, next);
                ny = java.util.Arrays.copyOf(ny, next);
                nz = java.util.Arrays.copyOf(nz, next);
                argb = java.util.Arrays.copyOf(argb, next);
                u1 = java.util.Arrays.copyOf(u1, next);
                v1 = java.util.Arrays.copyOf(v1, next);
                u2 = java.util.Arrays.copyOf(u2, next);
                v2 = java.util.Arrays.copyOf(v2, next);
            }

            @Override
            public void addVertex(
                    float vx,
                    float vy,
                    float vz,
                    int color,
                    float vu,
                    float vv,
                    int packedOverlay,
                    int packedLight,
                    float vnx,
                    float vny,
                    float vnz
            ) {
                int idx = count++;
                ensureCapacity(count);
                x[idx] = vx;
                y[idx] = vy;
                z[idx] = vz;
                argb[idx] = color;
                u[idx] = vu;
                v[idx] = vv;
                u1[idx] = packedOverlay & 0xFFFF;
                v1[idx] = (packedOverlay >>> 16) & 0xFFFF;
                u2[idx] = packedLight & 0xFFFF;
                v2[idx] = (packedLight >>> 16) & 0xFFFF;
                nx[idx] = vnx;
                ny[idx] = vny;
                nz[idx] = vnz;
            }

            @Override
            public VertexConsumer addVertex(float vx, float vy, float vz) {
                int idx = count++;
                ensureCapacity(count);
                x[idx] = vx;
                y[idx] = vy;
                z[idx] = vz;
                argb[idx] = 0xFFFFFFFF;
                u[idx] = 0.0F;
                v[idx] = 0.0F;
                u1[idx] = 0;
                v1[idx] = 10;
                u2[idx] = 0xF0;
                v2[idx] = 0xF0;
                nx[idx] = 0.0F;
                ny[idx] = 1.0F;
                nz[idx] = 0.0F;
                return this;
            }

            @Override
            public VertexConsumer setColor(int r, int g, int b, int a) {
                if (count > 0) {
                    argb[count - 1] = ((a & 0xFF) << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
                }
                return this;
            }

            @Override
            public VertexConsumer setColor(int color) {
                if (count > 0) {
                    argb[count - 1] = color;
                }
                return this;
            }

            @Override
            public VertexConsumer setUv(float vu, float vv) {
                if (count > 0) {
                    u[count - 1] = vu;
                    v[count - 1] = vv;
                }
                return this;
            }

            @Override
            public VertexConsumer setUv1(int vu1, int vv1) {
                if (count > 0) {
                    u1[count - 1] = vu1;
                    v1[count - 1] = vv1;
                }
                return this;
            }

            @Override
            public VertexConsumer setOverlay(int packedOverlay) {
                return setUv1(packedOverlay & 0xFFFF, (packedOverlay >>> 16) & 0xFFFF);
            }

            @Override
            public VertexConsumer setUv2(int vu2, int vv2) {
                if (count > 0) {
                    u2[count - 1] = vu2;
                    v2[count - 1] = vv2;
                }
                return this;
            }

            @Override
            public VertexConsumer setLight(int packedLight) {
                return setUv2(packedLight & 0xFFFF, (packedLight >>> 16) & 0xFFFF);
            }

            @Override
            public VertexConsumer setUv3(float vu3, float vv3) {
                return this;
            }

            @Override
            public VertexConsumer setNormal(float vnx, float vny, float vnz) {
                if (count > 0) {
                    nx[count - 1] = vnx;
                    ny[count - 1] = vny;
                    nz[count - 1] = vnz;
                }
                return this;
            }

            @Override
            public VertexConsumer setLineWidth(float width) {
                return this;
            }

            public void replay(PoseStack.Pose pose, VertexConsumer out) {
                for (int i = 0; i < count; i++) {
                    out.addVertex(pose, x[i], y[i], z[i])
                            .setColor(argb[i])
                            .setUv(u[i], v[i])
                            .setUv1(u1[i], v1[i])
                            .setUv2(u2[i], v2[i])
                            .setNormal(pose, nx[i], ny[i], nz[i]);
                }
            }
        }

        public static final class RecordingMultiBufferSource extends MultiBufferSource.BufferSource {
            private final java.util.Map<RenderType, RecordingVertexBatch> batches = new java.util.LinkedHashMap<>();

            @Override
            public VertexConsumer getBuffer(RenderType renderType) {
                if (renderType == null) {
                    return NOOP_VERTEX;
                }
                return batches.computeIfAbsent(renderType, _ -> new RecordingVertexBatch());
            }

            public java.util.Map<RenderType, RecordingVertexBatch> batches() {
                return batches;
            }

            public void submitAll(PoseStack poseStack, net.minecraft.client.renderer.SubmitNodeCollector collector) {
                if (poseStack == null || collector == null) {
                    return;
                }
                for (java.util.Map.Entry<RenderType, RecordingVertexBatch> e : batches.entrySet()) {
                    RecordingVertexBatch batch = e.getValue();
                    if (batch.vertexCount() > 0) {
                        collector.submitCustomGeometry(poseStack, e.getKey(), batch::replay);
                    }
                }
            }
        }

        public static final class LegacyEntityRenderState
                extends net.minecraft.client.renderer.entity.state.EntityRenderState {
            public net.minecraft.world.entity.Entity entity;
            public float entityYaw;
            public float partialTick;
            public int packedLight = LightTexture.FULL_BRIGHT;
        }

        public static final class LegacyEntityRendererAdapter
                extends net.minecraft.client.renderer.entity.EntityRenderer<
                        net.minecraft.world.entity.Entity,
                        LegacyEntityRenderState> {
            private static final java.lang.reflect.Field SHADOW_RADIUS_FIELD = findShadowRadiusField();

            private final net.minecraft.client.renderer.entity.EntityRenderer<?, ?> delegate;
            private final java.lang.reflect.Method legacyRenderMethod;
            private final boolean isFaunaRenderer;

            public LegacyEntityRendererAdapter(
                    net.minecraft.client.renderer.entity.EntityRendererProvider.Context ctx,
                    net.minecraft.client.renderer.entity.EntityRenderer<?, ?> delegate,
                    java.lang.reflect.Method legacyRenderMethod
            ) {
                super(ctx);
                this.delegate = delegate;
                this.legacyRenderMethod = legacyRenderMethod;
                this.isFaunaRenderer = delegate.getClass().getName().startsWith("net.magister.");
                syncShadowRadius();
            }

            private static java.lang.reflect.Field findShadowRadiusField() {
                try {
                    java.lang.reflect.Field f = net.minecraft.client.renderer.entity.EntityRenderer.class.getDeclaredField("shadowRadius");
                    f.setAccessible(true);
                    return f;
                } catch (Throwable ignored) {
                    return null;
                }
            }

            private void syncShadowRadius() {
                if (SHADOW_RADIUS_FIELD != null && delegate != null) {
                    try {
                        this.shadowRadius = SHADOW_RADIUS_FIELD.getFloat(delegate);
                    } catch (Throwable ignored) {
                    }
                }
            }

            @Override
            public LegacyEntityRenderState createRenderState() {
                return new LegacyEntityRenderState();
            }

            @Override
            public void extractRenderState(
                    net.minecraft.world.entity.Entity entity,
                    LegacyEntityRenderState state,
                    float partialTick
            ) {
                syncShadowRadius();
                super.extractRenderState(entity, state, partialTick);
                state.entity = entity;
                state.entityYaw = entity != null ? net.minecraft.util.Mth.lerp(partialTick, entity.yRotO, entity.getYRot()) : 0.0F;
                state.partialTick = partialTick;
                state.packedLight = entity != null ? this.getPackedLightCoords(entity, partialTick) : LightTexture.FULL_BRIGHT;
            }

            @Override
            public void submit(
                    LegacyEntityRenderState state,
                    PoseStack poseStack,
                    net.minecraft.client.renderer.SubmitNodeCollector collector,
                    net.minecraft.client.renderer.state.level.CameraRenderState cameraState
            ) {
                super.submit(state, poseStack, collector, cameraState);
                if (state == null || state.entity == null) {
                    return;
                }
                if (isFaunaRenderer) {
                    clearFaunaCompiledModelMapIfPresent();
                }
                PoseStack scratchPose = new PoseStack();
                RecordingMultiBufferSource recording = new RecordingMultiBufferSource();
                try {
                    legacyRenderMethod.invoke(
                            delegate,
                            state.entity,
                            state.entityYaw,
                            state.partialTick,
                            scratchPose,
                            recording,
                            state.packedLight
                    );
                } catch (Throwable t) {
                    logOnceRendererWarning("submit:" + delegate.getClass().getName(),
                            t instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : t);
                }
                recording.submitAll(poseStack, collector);
            }
        }

        public static final class LegacyLivingEntityRendererAdapter
                extends net.minecraft.client.renderer.entity.EntityRenderer<
                        net.minecraft.world.entity.Entity,
                        LegacyEntityRenderState> {
            private final net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?, ?> delegate;

            public LegacyLivingEntityRendererAdapter(
                    net.minecraft.client.renderer.entity.EntityRendererProvider.Context ctx,
                    net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?, ?> delegate,
                    java.lang.reflect.Method legacyTexMethod
            ) {
                super(ctx);
                this.delegate = delegate;
            }

            @Override
            public LegacyEntityRenderState createRenderState() {
                return new LegacyEntityRenderState();
            }

            @Override
            public void extractRenderState(
                    net.minecraft.world.entity.Entity entity,
                    LegacyEntityRenderState state,
                    float partialTick
            ) {
                super.extractRenderState(entity, state, partialTick);
                state.entity = entity;
                state.entityYaw = entity != null ? net.minecraft.util.Mth.lerp(partialTick, entity.yRotO, entity.getYRot()) : 0.0F;
                state.partialTick = partialTick;
                state.packedLight = entity != null ? this.getPackedLightCoords(entity, partialTick) : LightTexture.FULL_BRIGHT;
            }

            @Override
            public void submit(
                    LegacyEntityRenderState state,
                    PoseStack poseStack,
                    net.minecraft.client.renderer.SubmitNodeCollector collector,
                    net.minecraft.client.renderer.state.level.CameraRenderState cameraState
            ) {
                super.submit(state, poseStack, collector, cameraState);
                if (state == null || state.entity == null || delegate.getModel() == null) {
                    return;
                }
                PoseStack scratchPose = new PoseStack();
                RecordingMultiBufferSource recording = new RecordingMultiBufferSource();
                renderLivingEntityDelegate(
                        delegate,
                        state.entity,
                        state.entityYaw,
                        state.partialTick,
                        scratchPose,
                        recording,
                        state.packedLight
                );
                recording.submitAll(poseStack, collector);
            }
        }

        private static final class NoopEntityRenderer
                extends net.minecraft.client.renderer.entity.EntityRenderer<
                        net.minecraft.world.entity.Entity,
                        net.minecraft.client.renderer.entity.state.EntityRenderState> {
            NoopEntityRenderer(net.minecraft.client.renderer.entity.EntityRendererProvider.Context ctx) {
                super(ctx);
            }

            @Override
            public net.minecraft.client.renderer.entity.state.EntityRenderState createRenderState() {
                return new net.minecraft.client.renderer.entity.state.EntityRenderState();
            }
        }

        private static final class NoopBlockEntityRenderer
                implements net.minecraft.client.renderer.blockentity.BlockEntityRenderer<
                        net.minecraft.world.level.block.entity.BlockEntity,
                        net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState> {
            @Override
            public net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState createRenderState() {
                return new net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState();
            }

            @Override
            public void submit(
                    net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState state,
                    PoseStack pose,
                    net.minecraft.client.renderer.SubmitNodeCollector collector,
                    net.minecraft.client.renderer.state.level.CameraRenderState camera
            ) {}
        }
    }

    /** Native adapter for {@code neoforge:trimmed_armor} item definitions. */
    public record NeoforgeTrimmedArmorItemModel(
            net.minecraft.client.renderer.item.ItemModel.Unbaked baseModel,
            java.util.Optional<Identifier> baseTrimTexture
    ) implements net.minecraft.client.renderer.item.ItemModel.Unbaked {
        public static final com.mojang.serialization.MapCodec<NeoforgeTrimmedArmorItemModel> MAP_CODEC =
                com.mojang.serialization.codecs.RecordCodecBuilder.mapCodec(instance -> instance.group(
                        net.minecraft.client.renderer.item.ItemModels.CODEC
                                .fieldOf("base_model")
                                .forGetter(NeoforgeTrimmedArmorItemModel::baseModel),
                        Identifier.CODEC
                                .optionalFieldOf("base_trim_texture")
                                .forGetter(NeoforgeTrimmedArmorItemModel::baseTrimTexture)
                ).apply(instance, NeoforgeTrimmedArmorItemModel::new));

        @Override
        public com.mojang.serialization.MapCodec<NeoforgeTrimmedArmorItemModel> type() {
            return MAP_CODEC;
        }

        @Override
        public void resolveDependencies(net.minecraft.client.resources.model.ResolvableModel.Resolver resolver) {
            if (baseModel != null && resolver != null) {
                baseModel.resolveDependencies(resolver);
            }
        }

        @Override
        public net.minecraft.client.renderer.item.ItemModel bake(
                net.minecraft.client.renderer.item.ItemModel.BakingContext ctx,
                org.joml.Matrix4fc transform
        ) {
            return baseModel.bake(ctx, transform);
        }
    }

    /** Native Fabric adapter for {@code neoforge:composite} blockstate variants (e.g. snowlogged berry bushes). */
    public record NeoforgeCompositeBlockStateModel(
            java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModel.Unbaked> models
    ) implements net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel {
        public static final com.mojang.serialization.MapCodec<NeoforgeCompositeBlockStateModel> MAP_CODEC =
                com.mojang.serialization.codecs.RecordCodecBuilder.mapCodec(instance -> instance.group(
                        net.minecraft.client.renderer.block.dispatch.BlockStateModel.Unbaked.CODEC.listOf()
                                .fieldOf("models")
                                .forGetter(NeoforgeCompositeBlockStateModel::models)
                ).apply(instance, NeoforgeCompositeBlockStateModel::new));

        @Override
        public net.minecraft.client.renderer.block.dispatch.BlockStateModel bake(
                net.minecraft.client.resources.model.ModelBaker baker
        ) {
            return net.fabricmc.fabric.api.client.model.loading.v1.CompositeBlockStateModel.Unbaked.of(models).bake(baker);
        }

        @Override
        public void resolveDependencies(net.minecraft.client.resources.model.ResolvableModel.Resolver resolver) {
            for (net.minecraft.client.renderer.block.dispatch.BlockStateModel.Unbaked model : models) {
                if (model != null) {
                    model.resolveDependencies(resolver);
                }
            }
        }

        @Override
        public com.mojang.serialization.MapCodec<? extends net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel> codec() {
            return MAP_CODEC;
        }
    }

    /** Colors synthesized legacy spawn egg item definitions using {@link LegacyToolAndArmorItems#getSpawnEggColor}. */
    public record LegacySpawnEggTintSource(int layer)
            implements net.minecraft.client.color.item.ItemTintSource {
        public static final com.mojang.serialization.MapCodec<LegacySpawnEggTintSource> MAP_CODEC =
                com.mojang.serialization.codecs.RecordCodecBuilder.mapCodec(instance -> instance.group(
                        com.mojang.serialization.Codec.INT.optionalFieldOf("layer", 0)
                                .forGetter(LegacySpawnEggTintSource::layer)
                ).apply(instance, LegacySpawnEggTintSource::new));

        @Override
        public int calculate(
                ItemStack stack,
                net.minecraft.client.multiplayer.ClientLevel level,
                net.minecraft.world.entity.LivingEntity entity
        ) {
            if (stack != null && stack.getItem() instanceof net.minecraft.world.item.SpawnEggItem egg) {
                int rgb = LegacyToolAndArmorItems.getSpawnEggColor(egg, layer);
                if (rgb != -1) {
                    return 0xFF000000 | (rgb & 0x00FFFFFF);
                }
            }
            return 0xFFFFFFFF;
        }

        @Override
        public com.mojang.serialization.MapCodec<LegacySpawnEggTintSource> type() {
            return MAP_CODEC;
        }
    }

    public static net.minecraft.client.resources.model.geometry.BakedQuad bakeQuadWithShade(
            net.minecraft.client.resources.model.ModelBaker baker,
            org.joml.Vector3fc from,
            org.joml.Vector3fc to,
            net.minecraft.client.resources.model.cuboid.CuboidFace face,
            net.minecraft.client.resources.model.sprite.Material.Baked sprite,
            net.minecraft.core.Direction dir,
            net.minecraft.client.renderer.block.dispatch.ModelState state,
            net.minecraft.client.resources.model.cuboid.CuboidRotation rot,
            boolean shade,
            int lightEmission
    ) {
        return net.minecraft.client.resources.model.cuboid.FaceBakery.bakeQuad(
                baker, from, to, face, sprite, dir, state, rot, shade ? null : net.minecraft.core.Direction.UP, lightEmission
        );
    }

    public static net.minecraft.client.resources.model.geometry.BakedQuad bakeQuadWithExtraData(
            net.minecraft.client.resources.model.ModelBaker.Interner interner,
            org.joml.Vector3fc from,
            org.joml.Vector3fc to,
            net.minecraft.client.resources.model.cuboid.CuboidFace.UVs uvs,
            com.mojang.math.Quadrant quadrant,
            net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo matInfo,
            net.minecraft.core.Direction dir,
            net.minecraft.client.renderer.block.dispatch.ModelState state,
            net.minecraft.client.resources.model.cuboid.CuboidRotation rot,
            io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.ExtraFaceData extra
    ) {
        return net.minecraft.client.resources.model.cuboid.FaceBakery.bakeQuad(
                interner, from, to, uvs, quadrant, matInfo, dir, state, rot
        );
    }

    public static net.minecraft.client.resources.model.cuboid.CuboidFace createCuboidFace(
            net.minecraft.core.Direction cull,
            int tintIndex,
            String texture,
            net.minecraft.client.resources.model.cuboid.CuboidFace.UVs uvs,
            com.mojang.math.Quadrant rot,
            io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.ExtraFaceData extra,
            org.apache.commons.lang3.mutable.MutableObject<?> parent
    ) {
        return new net.minecraft.client.resources.model.cuboid.CuboidFace(cull, tintIndex, texture, uvs, rot);
    }

    public static net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo createMaterialInfo(
            net.minecraft.client.resources.model.sprite.Material.Baked mat,
            com.mojang.blaze3d.platform.Transparency transparency,
            int tintIndex,
            boolean shade,
            int lightEmission,
            boolean ambientOcclusion
    ) {
        return net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo.of(
                mat, transparency, tintIndex, shade ? null : net.minecraft.core.Direction.UP, lightEmission
        );
    }

    public static boolean materialInfoShade(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo info) {
        return info == null || info.shadeDirectionOverride() == null;
    }

    public static boolean materialInfoAmbientOcclusion(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo info) {
        return true;
    }

    public static void collectBlockStateModelParts(
            net.minecraft.client.renderer.block.dispatch.BlockStateModel model,
            net.minecraft.client.renderer.block.BlockAndTintGetter level,
            net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state,
            net.minecraft.util.RandomSource random,
            java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts
    ) {
        if (model instanceof io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.DynamicBlockStateModel dyn) {
            dyn.collectParts(level, pos, state, random, parts);
        } else if (model != null) {
            model.collectParts(random, parts);
        }
    }

    public static net.minecraft.client.resources.model.sprite.Material.Baked blockStateModelParticleMaterial(
            net.minecraft.client.renderer.block.dispatch.BlockStateModel model,
            net.minecraft.client.renderer.block.BlockAndTintGetter level,
            net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state
    ) {
        return model != null ? model.particleMaterial() : null;
    }

    public static int blockStateModelMaterialFlags(
            net.minecraft.client.renderer.block.dispatch.BlockStateModel model,
            net.minecraft.client.renderer.block.BlockAndTintGetter level,
            net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state
    ) {
        return model != null ? model.materialFlags() : 0;
    }

    public static boolean shouldRenderBlockFace(
            net.minecraft.world.level.BlockGetter level,
            net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state,
            net.minecraft.world.level.block.state.BlockState adjacent,
            net.minecraft.core.Direction side
    ) {
        return state != null && adjacent != null && net.minecraft.world.level.block.Block.shouldRenderFace(state, adjacent, side);
    }

    public static net.minecraft.client.renderer.block.BlockModelResolver getBlockModelResolver(
            net.minecraft.client.Minecraft mc
    ) {
        return mc != null && mc.getEntityRenderDispatcher() != null
                ? mc.getEntityRenderDispatcher().blockModelResolver
                : null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void submitModelById(
            net.minecraft.client.renderer.OrderedSubmitNodeCollector collector,
            net.minecraft.client.model.Model model,
            Object state,
            PoseStack pose,
            Identifier tex,
            int light,
            int overlay,
            int outlineColor,
            net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumbling
    ) {
        if (collector != null && model != null) {
            collector.submitModel((net.minecraft.client.model.Model) model, state, pose, tex, light, overlay, outlineColor);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void submitModelByType(
            net.minecraft.client.renderer.OrderedSubmitNodeCollector collector,
            net.minecraft.client.model.Model model,
            Object state,
            PoseStack pose,
            RenderType rt,
            int light,
            int overlay,
            int outlineColor,
            net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumbling
    ) {
        if (collector != null && model != null) {
            collector.submitModel((net.minecraft.client.model.Model) model, state, pose, rt, light, overlay, outlineColor);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void submitModelWithSprite(
            net.minecraft.client.renderer.OrderedSubmitNodeCollector collector,
            net.minecraft.client.model.Model model,
            Object state,
            PoseStack pose,
            RenderType rt,
            int light,
            int overlay,
            int tintColor,
            net.minecraft.client.renderer.texture.TextureAtlasSprite sprite,
            int outlineColor,
            net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumbling
    ) {
        if (collector != null && model != null) {
            collector.submitModel((net.minecraft.client.model.Model) model, state, pose, rt, light, overlay, tintColor, sprite, outlineColor);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void submitModelWithSpriteId(
            net.minecraft.client.renderer.OrderedSubmitNodeCollector collector,
            net.minecraft.client.model.Model model,
            Object state,
            PoseStack pose,
            int light,
            int overlay,
            int tintColor,
            net.minecraft.client.resources.model.sprite.SpriteId spriteId,
            net.minecraft.client.resources.model.sprite.SpriteGetter sprites,
            int outlineColor,
            net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumbling
    ) {
        if (collector != null && model != null) {
            collector.submitModel((net.minecraft.client.model.Model) model, state, pose, light, overlay, tintColor, spriteId, sprites, outlineColor);
        }
    }

    public static void submitModelPartWithSprite(
            net.minecraft.client.renderer.OrderedSubmitNodeCollector collector,
            net.minecraft.client.model.geom.ModelPart part,
            PoseStack pose,
            RenderType rt,
            int light,
            int overlay,
            net.minecraft.client.renderer.texture.TextureAtlasSprite sprite
    ) {
        if (collector != null && part != null) {
            collector.submitModelPart(part, pose, rt, light, overlay, sprite);
        }
    }

    public static <T> T getStandaloneModel(
            net.minecraft.client.resources.model.ModelManager manager,
            io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.StandaloneModelKey<T> key
    ) {
        try {
            return FabricModelLoadingBridge.getStandaloneModel(manager, key);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo createMaterialInfoLegacy(
            net.minecraft.client.renderer.texture.TextureAtlasSprite sprite,
            net.minecraft.client.renderer.chunk.ChunkSectionLayer layer,
            RenderType itemRenderType,
            int tintIndex,
            boolean shade,
            int lightEmission,
            boolean ambientOcclusion
    ) {
        return new net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo(
                sprite,
                layer,
                itemRenderType,
                itemRenderType,
                itemRenderType,
                tintIndex,
                shade ? null : net.minecraft.core.Direction.UP,
                lightEmission
        );
    }

    public static void submitModelPartWithSpriteOverlay(
            net.minecraft.client.renderer.OrderedSubmitNodeCollector collector,
            net.minecraft.client.model.geom.ModelPart part,
            PoseStack pose,
            RenderType rt,
            int light,
            int overlay,
            net.minecraft.client.renderer.texture.TextureAtlasSprite sprite,
            int outlineColor,
            net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumbling
    ) {
        if (collector != null && part != null) {
            collector.submitModelPart(part, pose, rt, light, overlay, sprite, outlineColor);
        }
    }

    public static void submitNameTagLegacy(
            net.minecraft.client.renderer.OrderedSubmitNodeCollector collector,
            PoseStack pose,
            net.minecraft.world.phys.Vec3 pos,
            int yOffset,
            net.minecraft.network.chat.Component text,
            boolean seeThrough,
            int packedLight,
            double distanceToCameraSq,
            net.minecraft.client.renderer.state.level.CameraRenderState camera
    ) {
        if (collector != null && text != null) {
            collector.submitNameTag(pose, pos, yOffset, text, seeThrough, packedLight, camera);
        }
    }

    public static void submitMovingBlockLegacy(
            net.minecraft.client.renderer.OrderedSubmitNodeCollector collector,
            PoseStack pose,
            net.minecraft.client.renderer.block.MovingBlockRenderState state
    ) {
        if (collector != null && state != null) {
            collector.submitMovingBlock(pose, state, 0);
        }
    }

    public static void submitMultiLayerBlockModel(
            net.minecraft.client.renderer.OrderedSubmitNodeCollector collector,
            PoseStack pose,
            java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts,
            boolean checkSides,
            int[] tints,
            int light,
            int overlay,
            int outlineColor
    ) {
        if (collector != null && parts != null && !parts.isEmpty()) {
            collector.submitBlockModel(
                    pose,
                    net.minecraft.client.renderer.rendertype.RenderTypes.cutoutMovingBlock(),
                    parts,
                    tints != null ? tints : new int[0],
                    light,
                    overlay,
                    outlineColor
            );
        }
    }

    public static void submitBreakingBlockModel(
            net.minecraft.client.renderer.OrderedSubmitNodeCollector collector,
            PoseStack pose,
            net.minecraft.client.renderer.block.dispatch.BlockStateModel model,
            long seed,
            int stage
    ) {
        if (collector != null && model != null && stage >= 0) {
            java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts = new java.util.ArrayList<>();
            model.collectParts(net.minecraft.util.RandomSource.create(seed), parts);
            if (!parts.isEmpty()) {
                collector.submitBreakingBlockModel(pose, parts, stage, false);
            }
        }
    }

    /** Bridges 3-arg {@code Keyframe(timestamp, Vector3f, Interpolation)} -> 26.3 {@code Vector3fc} record ctor. */
    public static net.minecraft.client.animation.Keyframe createKeyframe(
            float timestamp,
            Vector3f target,
            net.minecraft.client.animation.AnimationChannel.Interpolation interpolation
    ) {
        return new net.minecraft.client.animation.Keyframe(
                timestamp,
                target != null ? target : new Vector3f(),
                interpolation
        );
    }

    public static RenderType entityCutoutNoCull(Identifier texture) {
        return RenderTypes.entityCutout(texture);
    }

    public static RenderType entityCutoutNoCull(Identifier texture, boolean affectsOutline) {
        return RenderTypes.entityCutout(texture, affectsOutline);
    }

    public static VertexConsumer vcVertex(VertexConsumer consumer, Matrix4f mat, float x, float y, float z) {
        return consumer != null ? consumer.addVertex(mat, x, y, z) : NOOP_VERTEX;
    }

    public static VertexConsumer vcVertex(VertexConsumer consumer, double x, double y, double z) {
        return consumer != null ? consumer.addVertex((float) x, (float) y, (float) z) : NOOP_VERTEX;
    }

    public static void vcVertexFull(
            VertexConsumer consumer,
            float x,
            float y,
            float z,
            float r,
            float g,
            float b,
            float a,
            float u,
            float v,
            int overlay,
            int light,
            float nx,
            float ny,
            float nz
    ) {
        if (consumer != null) {
            consumer.addVertex(x, y, z).setColor(r, g, b, a).setUv(u, v).setOverlay(overlay).setLight(light).setNormal(nx, ny, nz);
        }
    }

    public static VertexConsumer vcColor(VertexConsumer consumer, int r, int g, int b, int a) {
        return consumer != null ? consumer.setColor(r, g, b, a) : NOOP_VERTEX;
    }

    public static VertexConsumer vcColor(VertexConsumer consumer, float r, float g, float b, float a) {
        return consumer != null ? consumer.setColor(r, g, b, a) : NOOP_VERTEX;
    }

    public static VertexConsumer vcUv(VertexConsumer consumer, float u, float v) {
        return consumer != null ? consumer.setUv(u, v) : NOOP_VERTEX;
    }

    public static VertexConsumer vcUv2(VertexConsumer consumer, int packedLight) {
        return consumer != null ? consumer.setLight(packedLight) : NOOP_VERTEX;
    }

    public static VertexConsumer vcUv2(VertexConsumer consumer, int u, int v) {
        return consumer != null ? consumer.setUv2(u, v) : NOOP_VERTEX;
    }

    public static VertexConsumer vcOverlayCoords(VertexConsumer consumer, int packedOverlay) {
        return consumer != null ? consumer.setOverlay(packedOverlay) : NOOP_VERTEX;
    }

    public static VertexConsumer vcOverlayCoords(VertexConsumer consumer, int u, int v) {
        return consumer != null ? consumer.setUv1(u, v) : NOOP_VERTEX;
    }

    public static VertexConsumer vcNormal(VertexConsumer consumer, float x, float y, float z) {
        return consumer != null ? consumer.setNormal(x, y, z) : NOOP_VERTEX;
    }

    public static VertexConsumer vcNormal(VertexConsumer consumer, org.joml.Matrix3f mat, float x, float y, float z) {
        if (consumer == null) {
            return NOOP_VERTEX;
        }
        if (mat != null) {
            Vector3f v = mat.transform(new Vector3f(x, y, z));
            return consumer.setNormal(v.x, v.y, v.z);
        }
        return consumer.setNormal(x, y, z);
    }

    public static void vcEndVertex(VertexConsumer consumer) {
    }

    public static void vcDefaultColor(VertexConsumer consumer, int r, int g, int b, int a) {
    }

    public static void vcUnsetDefaultColor(VertexConsumer consumer) {
    }

    public static void rsEnableBlend() {
    }

    public static void rsDisableBlend() {
    }

    public static void rsSetShader(java.util.function.Supplier<?> shaderSupplier) {
    }

    public static void rsSetShaderColor(float r, float g, float b, float a) {
    }

    public static void rsSetShaderTexture(int unit, Identifier texture) {
    }

    public static void rsSetShaderTexture(int unit, int glTextureId) {
    }

    public static void renderModelToBuffer(
            net.minecraft.client.model.Model<?> model,
            PoseStack poseStack,
            VertexConsumer buffer,
            int packedLight,
            int packedOverlay
    ) {
        renderModelWithLegacySupport(model, poseStack, buffer, packedLight, packedOverlay, 1.0F, 1.0F, 1.0F, 1.0F);
    }

    public static void renderModelToBuffer(
            net.minecraft.client.model.Model<?> model,
            PoseStack poseStack,
            VertexConsumer buffer,
            int packedLight,
            int packedOverlay,
            float r,
            float g,
            float b,
            float a
    ) {
        renderModelWithLegacySupport(model, poseStack, buffer, packedLight, packedOverlay, r, g, b, a);
    }

    public static void copyEntityModelProperties(
            net.minecraft.client.model.EntityModel<?> from,
            net.minecraft.client.model.EntityModel<?> to
    ) {
        if (from == null || to == null) {
            return;
        }
        setEntityModelYoung(to, getEntityModelYoung(from));
        setEntityModelRiding(to, getEntityModelRiding(from));
        setEntityModelAttackTime(to, getEntityModelAttackTime(from));
    }

    public static void arrowVertex(
            Object renderer,
            Matrix4f pose,
            org.joml.Matrix3f normal,
            VertexConsumer consumer,
            int x,
            int y,
            int z,
            float u,
            float v,
            int nx,
            int nz,
            int ny,
            int packedLight
    ) {
        if (consumer != null) {
            vcNormal(vcUv2(vcOverlayCoords(vcUv(vcColor(vcVertex(consumer, pose, x, y, z), 255, 255, 255, 255), u, v),
                    net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY), packedLight), normal, nx, ny, nz);
        }
    }

    public static void renderScreenBackground(net.minecraft.client.gui.screens.Screen screen, GuiGraphics graphics) {
    }

    public static void renderScreenTooltip(
            net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> screen,
            GuiGraphics graphics,
            int x,
            int y
    ) {
    }

    public static int getScreenLeftPos(net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> screen) {
        if (screen == null) {
            return 0;
        }
        try {
            var f = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class.getDeclaredField("leftPos");
            f.setAccessible(true);
            return f.getInt(screen);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static int getScreenTopPos(net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> screen) {
        if (screen == null) {
            return 0;
        }
        try {
            var f = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class.getDeclaredField("topPos");
            f.setAccessible(true);
            return f.getInt(screen);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static net.minecraft.client.Minecraft getScreenMinecraft(net.minecraft.client.gui.screens.Screen screen) {
        return net.minecraft.client.Minecraft.getInstance();
    }

    public static boolean hasShiftDown() {
        return false;
    }

    public static boolean isEntityShaking(Object renderer, net.minecraft.world.entity.LivingEntity entity) {
        return entity != null && entity.isFullyFrozen();
    }

    public static float getEntityFlipDegrees(Object renderer, net.minecraft.world.entity.LivingEntity entity) {
        return 90.0F;
    }

    public static float getEntityWhiteOverlayProgress(
            Object renderer,
            net.minecraft.world.entity.LivingEntity entity,
            float partialTick
    ) {
        return 0.0F;
    }

    public static int getEntityOverlayCoords(
            Object renderer,
            net.minecraft.world.entity.LivingEntity entity,
            float u
    ) {
        return getEntityOverlayCoords(entity, u);
    }

    public static int getEntityOverlayCoords(net.minecraft.world.entity.LivingEntity entity, float u) {
        boolean hurt = entity != null && (entity.hurtTime > 0 || entity.deathTime > 0);
        return net.minecraft.client.renderer.texture.OverlayTexture.pack(
                net.minecraft.client.renderer.texture.OverlayTexture.u(u),
                net.minecraft.client.renderer.texture.OverlayTexture.v(hurt)
        );
    }

    public static float getEntityBob(
            Object renderer,
            net.minecraft.world.entity.LivingEntity entity,
            float partialTick
    ) {
        return entity != null ? entity.tickCount + partialTick : partialTick;
    }

    public static float getEntityAttackAnim(
            Object renderer,
            net.minecraft.world.entity.LivingEntity entity,
            float partialTick
    ) {
        return entity != null ? entity.getSwingAnimation(partialTick) : 0.0F;
    }

    public static boolean isEntityBodyVisible(Object renderer, net.minecraft.world.entity.LivingEntity entity) {
        return entity == null || !entity.isInvisible();
    }

    public static boolean shouldShowEntityName(Object renderer, net.minecraft.world.entity.Entity entity) {
        return false;
    }

    public static net.minecraft.world.phys.Vec3 getEntityRenderOffset(
            Object renderer,
            net.minecraft.world.entity.Entity entity,
            float partialTick
    ) {
        return net.minecraft.world.phys.Vec3.ZERO;
    }

    public static boolean shouldRenderEntity(
            Object renderer,
            net.minecraft.world.entity.Entity entity,
            net.minecraft.client.renderer.culling.Frustum frustum,
            double x,
            double y,
            double z
    ) {
        return true;
    }

    public static Identifier getEntityTextureLocation(Object renderer, net.minecraft.world.entity.Entity entity) {
        return Identifier.withDefaultNamespace("textures/misc/white.png");
    }

    public static void renderEntityLegacy(
            Object renderer,
            net.minecraft.world.entity.Entity entity,
            float yaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        if (renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?, ?> ler) {
            renderLivingEntityDelegate(ler, entity, yaw, partialTick, poseStack, buffer, packedLight);
        }
    }

    public static void renderEntityNameTagLegacy(
            Object renderer,
            net.minecraft.world.entity.Entity entity,
            net.minecraft.network.chat.Component name,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
    }

    public static void setupEntityRotations(
            Object renderer,
            net.minecraft.world.entity.LivingEntity entity,
            PoseStack poseStack,
            float bob,
            float yBodyRot,
            float partialTick
    ) {
    }

    public static void setupEntityRotations(
            Object renderer,
            net.minecraft.world.entity.LivingEntity entity,
            PoseStack poseStack,
            float bob,
            float yBodyRot,
            float partialTick,
            float scale
    ) {
    }

    public static void scaleEntityLegacy(
            Object renderer,
            net.minecraft.world.entity.LivingEntity entity,
            PoseStack poseStack,
            float partialTick
    ) {
    }

    public static RenderType getEntityRenderTypeLegacy(
            Object renderer,
            net.minecraft.world.entity.LivingEntity entity,
            boolean bodyVisible,
            boolean translucent,
            boolean glowing
    ) {
        return RenderTypes.entityCutout(getEntityTextureLocation(renderer, entity));
    }

    public static net.minecraft.client.model.HumanoidModel<?> getArmorModelLegacy(
            Object layer,
            net.minecraft.world.entity.EquipmentSlot slot
    ) {
        return null;
    }

    public static net.minecraft.client.model.Model<?> getArmorModelHookLegacy(
            Object layer,
            net.minecraft.world.entity.LivingEntity entity,
            ItemStack stack,
            net.minecraft.world.entity.EquipmentSlot slot,
            net.minecraft.client.model.HumanoidModel<?> defaultModel
    ) {
        return defaultModel;
    }

    public static void setPartVisibilityLegacy(
            Object layer,
            net.minecraft.client.model.HumanoidModel<?> model,
            net.minecraft.world.entity.EquipmentSlot slot
    ) {
    }

    private static final ThreadLocal<java.util.IdentityHashMap<Object, Object>> ACTIVE_LEGACY_LAYERS =
            ThreadLocal.withInitial(java.util.IdentityHashMap::new);

    public static void renderLayerLegacy(
            Object layer,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            net.minecraft.world.entity.Entity entity,
            float limbSwing,
            float limbSwingAmount,
            float partialTick,
            float ageInTicks,
            float netHeadYaw,
            float headPitch
    ) {
        if (layer == null || poseStack == null || buffer == null || entity == null) {
            return;
        }
        java.util.IdentityHashMap<Object, Object> active = ACTIVE_LEGACY_LAYERS.get();
        if (active.containsKey(layer)) {
            return;
        }
        java.lang.reflect.Method layerMethod = findLegacyLayerRenderMethod(layer.getClass());
        if (layerMethod == null || !layerMethod.getParameterTypes()[3].isInstance(entity)) {
            return;
        }
        active.put(layer, Boolean.TRUE);
        try {
            layerMethod.invoke(layer, poseStack, buffer, packedLight, entity,
                    limbSwing, limbSwingAmount, partialTick, ageInTicks, netHeadYaw, headPitch);
        } catch (Throwable lt) {
            FabricClientRenderingBridge.logOnceRendererWarning("layer:" + layer.getClass().getName(),
                    lt instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : lt);
        } finally {
            active.remove(layer);
        }
    }

    public static void renderColoredCutoutModelLegacy(
            net.minecraft.client.model.EntityModel<?> model,
            Identifier texture,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            net.minecraft.world.entity.LivingEntity entity,
            int color
    ) {
        if (model != null && texture != null && poseStack != null && buffer != null) {
            VertexConsumer vc = buffer.getBuffer(RenderTypes.entityCutout(texture));
            renderModelWithLegacySupport(model, poseStack, vc, packedLight, getEntityOverlayCoords(entity, 0.0F), color);
        }
    }

    public static void renderColoredCutoutModelLegacy(
            net.minecraft.client.model.EntityModel<?> model,
            Identifier texture,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            net.minecraft.world.entity.LivingEntity entity,
            float r,
            float g,
            float b
    ) {
        renderColoredCutoutModelLegacy(model, texture, poseStack, buffer, packedLight, entity, rgbaFloatsToArgb(r, g, b, 1.0F));
    }

    public static int getTextureIdLegacy(net.minecraft.client.renderer.texture.AbstractTexture tex) {
        return 0;
    }

    public static void bindTextureLegacy(net.minecraft.client.renderer.texture.AbstractTexture tex) {
    }

    public static int getParticleLightColor(net.minecraft.client.particle.Particle p, float partialTick) {
        if (p instanceof TextureSheetParticle tsp) {
            return tsp.getLightColor(partialTick);
        }
        return 0xF000F0;
    }

    public static net.minecraft.world.phys.Vec3 getParticlePos(net.minecraft.client.particle.Particle p) {
        if (p instanceof TextureSheetParticle tsp) {
            return tsp.getPos();
        }
        return net.minecraft.world.phys.Vec3.ZERO;
    }

    public static class LegacyDynamicTexture extends net.minecraft.client.renderer.texture.DynamicTexture {
        public LegacyDynamicTexture(com.mojang.blaze3d.platform.NativeImage image) {
            super(() -> "mcbridge_dynamic", image);
        }

        public LegacyDynamicTexture(
                java.util.function.Supplier<String> label,
                com.mojang.blaze3d.platform.NativeImage image
        ) {
            super(label, image);
        }

        public LegacyDynamicTexture(int width, int height, boolean useCalloc) {
            super("mcbridge_dynamic", width, height, useCalloc);
        }

        public LegacyDynamicTexture(String label, int width, int height, boolean useCalloc) {
            super(label, width, height, useCalloc);
        }

        public LegacyDynamicTexture(
                java.util.function.Supplier<String> label,
                int width,
                int height,
                boolean useCalloc
        ) {
            super(label, width, height, useCalloc);
        }
    }

    public static net.minecraft.client.renderer.texture.DynamicTexture createDynamicTexture(
            com.mojang.blaze3d.platform.NativeImage image
    ) {
        return new LegacyDynamicTexture(image);
    }

    public static net.minecraft.client.renderer.texture.DynamicTexture createDynamicTexture(
            int width,
            int height,
            boolean useCalloc
    ) {
        return new LegacyDynamicTexture(width, height, useCalloc);
    }

    public static int getPixelABGR(com.mojang.blaze3d.platform.NativeImage image, int x, int y) {
        if (image == null) {
            return 0;
        }
        int argb = image.getPixel(x, y);
        return (argb & 0xFF00FF00) | ((argb & 0x00FF0000) >>> 16) | ((argb & 0x000000FF) << 16);
    }

    public static void invokePrepareMobModel(
            Object model,
            net.minecraft.world.entity.Entity entity,
            float limbSwing,
            float limbSwingAmount,
            float partialTick
    ) {
        if (model == null) {
            return;
        }
        java.lang.reflect.Method prepareMethod = findLegacyPrepareMobModel(model.getClass());
        if (prepareMethod != null && (entity == null || prepareMethod.getParameterTypes()[0].isInstance(entity))) {
            try {
                prepareMethod.invoke(model, entity, limbSwing, limbSwingAmount, partialTick);
            } catch (Throwable ignored) {
            }
        }
    }

    public static void invokePrepareMobModel(
            Object model,
            net.minecraft.world.entity.LivingEntity entity,
            float limbSwing,
            float limbSwingAmount,
            float partialTick
    ) {
        invokePrepareMobModel(model, (net.minecraft.world.entity.Entity) entity, limbSwing, limbSwingAmount, partialTick);
    }

    public static void playSound(
            net.minecraft.client.sounds.SoundManager mgr,
            net.minecraft.client.resources.sounds.SoundInstance sound
    ) {
        if (mgr != null && sound != null) {
            mgr.play(sound);
        }
    }

    public static int getLightColor(
            net.minecraft.client.renderer.block.BlockAndTintGetter level,
            net.minecraft.core.BlockPos pos
    ) {
        if (level == null || pos == null) {
            return 15728880;
        }
        int sky = level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos);
        int blk = level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos);
        return (sky << 20) | (blk << 4);
    }

    public static boolean isHideGui(net.minecraft.client.Options options) {
        return false;
    }

    public static void setHideGui(net.minecraft.client.Options options, boolean hide) {
    }

    public static void noopAddWoodType(net.minecraft.world.level.block.state.properties.WoodType type) {
    }

    private static final java.util.Map<Object, net.minecraft.client.model.geom.ModelPart> PLAYER_MODEL_EAR =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final java.util.Map<Object, net.minecraft.client.model.geom.ModelPart> PLAYER_MODEL_CLOAK =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public static net.minecraft.client.model.geom.ModelPart getPlayerModelEar(Object model) {
        if (model == null) {
            return emptyModelPart();
        }
        synchronized (PLAYER_MODEL_EAR) {
            net.minecraft.client.model.geom.ModelPart part = PLAYER_MODEL_EAR.get(model);
            if (part == null) {
                part = emptyModelPart();
                PLAYER_MODEL_EAR.put(model, part);
            }
            return part;
        }
    }

    public static void setPlayerModelEar(Object model, net.minecraft.client.model.geom.ModelPart part) {
        if (model != null) {
            synchronized (PLAYER_MODEL_EAR) {
                PLAYER_MODEL_EAR.put(model, part != null ? part : emptyModelPart());
            }
        }
    }

    public static net.minecraft.client.model.geom.ModelPart getPlayerModelCloak(Object model) {
        if (model == null) {
            return emptyModelPart();
        }
        synchronized (PLAYER_MODEL_CLOAK) {
            net.minecraft.client.model.geom.ModelPart part = PLAYER_MODEL_CLOAK.get(model);
            if (part == null) {
                part = emptyModelPart();
                PLAYER_MODEL_CLOAK.put(model, part);
            }
            return part;
        }
    }

    public static void setPlayerModelCloak(Object model, net.minecraft.client.model.geom.ModelPart part) {
        if (model != null) {
            synchronized (PLAYER_MODEL_CLOAK) {
                PLAYER_MODEL_CLOAK.put(model, part != null ? part : emptyModelPart());
            }
        }
    }

    private static final class LegacyEntityModelState {
        boolean young;
        boolean riding;
        float attackTime;
        boolean crouching;
        float swimAmount;
        net.minecraft.client.model.HumanoidModel.ArmPose leftArmPose =
                net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
        net.minecraft.client.model.HumanoidModel.ArmPose rightArmPose =
                net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
    }

    private static final java.util.Map<Object, LegacyEntityModelState> EXTRA_ENTITY_MODEL_STATES =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public static boolean getEntityModelYoung(Object model) {
        if (model instanceof LegacyEntityModel<?> lm) {
            return lm.young;
        }
        if (model == null) {
            return false;
        }
        synchronized (EXTRA_ENTITY_MODEL_STATES) {
            LegacyEntityModelState st = EXTRA_ENTITY_MODEL_STATES.get(model);
            return st != null && st.young;
        }
    }

    public static void setEntityModelYoung(Object model, boolean young) {
        if (model instanceof LegacyEntityModel<?> lm) {
            lm.young = young;
            return;
        }
        if (model != null) {
            synchronized (EXTRA_ENTITY_MODEL_STATES) {
                EXTRA_ENTITY_MODEL_STATES.computeIfAbsent(model, k -> new LegacyEntityModelState()).young = young;
            }
        }
    }

    public static boolean getEntityModelRiding(Object model) {
        if (model instanceof LegacyEntityModel<?> lm) {
            return lm.riding;
        }
        if (model == null) {
            return false;
        }
        synchronized (EXTRA_ENTITY_MODEL_STATES) {
            LegacyEntityModelState st = EXTRA_ENTITY_MODEL_STATES.get(model);
            return st != null && st.riding;
        }
    }

    public static void setEntityModelRiding(Object model, boolean riding) {
        if (model instanceof LegacyEntityModel<?> lm) {
            lm.riding = riding;
            return;
        }
        if (model != null) {
            synchronized (EXTRA_ENTITY_MODEL_STATES) {
                EXTRA_ENTITY_MODEL_STATES.computeIfAbsent(model, k -> new LegacyEntityModelState()).riding = riding;
            }
        }
    }

    public static float getEntityModelAttackTime(Object model) {
        if (model instanceof LegacyEntityModel<?> lm) {
            return lm.attackTime;
        }
        if (model == null) {
            return 0.0F;
        }
        synchronized (EXTRA_ENTITY_MODEL_STATES) {
            LegacyEntityModelState st = EXTRA_ENTITY_MODEL_STATES.get(model);
            return st != null ? st.attackTime : 0.0F;
        }
    }

    public static void setEntityModelAttackTime(Object model, float attackTime) {
        if (model instanceof LegacyEntityModel<?> lm) {
            lm.attackTime = attackTime;
            return;
        }
        if (model != null) {
            synchronized (EXTRA_ENTITY_MODEL_STATES) {
                EXTRA_ENTITY_MODEL_STATES.computeIfAbsent(model, k -> new LegacyEntityModelState()).attackTime = attackTime;
            }
        }
    }

    public static boolean getEntityModelCrouching(Object model) {
        if (model == null) {
            return false;
        }
        synchronized (EXTRA_ENTITY_MODEL_STATES) {
            LegacyEntityModelState st = EXTRA_ENTITY_MODEL_STATES.get(model);
            return st != null && st.crouching;
        }
    }

    public static void setEntityModelCrouching(Object model, boolean crouching) {
        if (model != null) {
            synchronized (EXTRA_ENTITY_MODEL_STATES) {
                EXTRA_ENTITY_MODEL_STATES.computeIfAbsent(model, k -> new LegacyEntityModelState()).crouching = crouching;
            }
        }
    }

    public static float getEntityModelSwimAmount(Object model) {
        if (model == null) {
            return 0.0F;
        }
        synchronized (EXTRA_ENTITY_MODEL_STATES) {
            LegacyEntityModelState st = EXTRA_ENTITY_MODEL_STATES.get(model);
            return st != null ? st.swimAmount : 0.0F;
        }
    }

    public static void setEntityModelSwimAmount(Object model, float swimAmount) {
        if (model != null) {
            synchronized (EXTRA_ENTITY_MODEL_STATES) {
                EXTRA_ENTITY_MODEL_STATES.computeIfAbsent(model, k -> new LegacyEntityModelState()).swimAmount = swimAmount;
            }
        }
    }

    public static net.minecraft.client.model.HumanoidModel.ArmPose getEntityModelLeftArmPose(Object model) {
        if (model == null) {
            return net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
        }
        synchronized (EXTRA_ENTITY_MODEL_STATES) {
            LegacyEntityModelState st = EXTRA_ENTITY_MODEL_STATES.get(model);
            return st != null && st.leftArmPose != null
                    ? st.leftArmPose
                    : net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
        }
    }

    public static void setEntityModelLeftArmPose(
            Object model,
            net.minecraft.client.model.HumanoidModel.ArmPose pose
    ) {
        if (model != null) {
            net.minecraft.client.model.HumanoidModel.ArmPose safe =
                    pose != null ? pose : net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
            synchronized (EXTRA_ENTITY_MODEL_STATES) {
                EXTRA_ENTITY_MODEL_STATES.computeIfAbsent(model, k -> new LegacyEntityModelState()).leftArmPose = safe;
            }
        }
    }

    public static net.minecraft.client.model.HumanoidModel.ArmPose getEntityModelRightArmPose(Object model) {
        if (model == null) {
            return net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
        }
        synchronized (EXTRA_ENTITY_MODEL_STATES) {
            LegacyEntityModelState st = EXTRA_ENTITY_MODEL_STATES.get(model);
            return st != null && st.rightArmPose != null
                    ? st.rightArmPose
                    : net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
        }
    }

    public static void setEntityModelRightArmPose(
            Object model,
            net.minecraft.client.model.HumanoidModel.ArmPose pose
    ) {
        if (model != null) {
            net.minecraft.client.model.HumanoidModel.ArmPose safe =
                    pose != null ? pose : net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
            synchronized (EXTRA_ENTITY_MODEL_STATES) {
                EXTRA_ENTITY_MODEL_STATES.computeIfAbsent(model, k -> new LegacyEntityModelState()).rightArmPose = safe;
            }
        }
    }

    private static volatile boolean geckoLibReloadRegistered = false;
    private static volatile boolean faunaModelOfFieldResolved = false;
    private static java.lang.reflect.Field faunaModelOfField = null;

    /** Clears FaunaEngine's compiled GPU ModelAssets.MODEL_OF map so FaunaRenderer uses its CPU SkeletonRenderer path. */
    public static void clearFaunaCompiledModelMapIfPresent() {
        if (!faunaModelOfFieldResolved) {
            faunaModelOfFieldResolved = true;
            try {
                Class<?> modelAssets = Class.forName("net.magister.liberanimalium.render.ModelAssets", false, LegacyClientShims.class.getClassLoader());
                java.lang.reflect.Field f = modelAssets.getDeclaredField("MODEL_OF");
                f.setAccessible(true);
                faunaModelOfField = f;
            } catch (Throwable ignored) {
            }
        }
        java.lang.reflect.Field f = faunaModelOfField;
        if (f != null) {
            try {
                Object val = f.get(null);
                if (val instanceof java.util.Map<?, ?> map && !map.isEmpty()) {
                    map.clear();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static void scheduleAddLayers(Runnable dispatchTask) {
        if (dispatchTask == null) {
            return;
        }
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc != null && mc.getModelManager() == null) {
                java.util.concurrent.atomic.AtomicBoolean fired = new java.util.concurrent.atomic.AtomicBoolean(false);
                net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
                    if (fired.compareAndSet(false, true)) {
                        dispatchTask.run();
                    }
                });
                return;
            }
        } catch (Throwable ignored) {
        }
        dispatchTask.run();
    }

    /** Registers GeckoLibCache.reload(...) cleanly into Fabric ResourceLoader so .geo.json and animations load on MC 26.3. */
    public static void registerGeckoLibReloadListener() {
        if (geckoLibReloadRegistered) {
            return;
        }
        try {
            Class<?> cacheCls = Class.forName("software.bernie.geckolib.cache.GeckoLibCache", false, LegacyClientShims.class.getClassLoader());
            java.lang.reflect.Method reloadMethod = cacheCls.getMethod(
                    "reload",
                    net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier.class,
                    net.minecraft.server.packs.resources.ResourceManager.class,
                    net.minecraft.util.profiling.ProfilerFiller.class,
                    net.minecraft.util.profiling.ProfilerFiller.class,
                    java.util.concurrent.Executor.class,
                    java.util.concurrent.Executor.class
            );
            geckoLibReloadRegistered = true;
            net.fabricmc.fabric.api.resource.v1.ResourceLoader
                    .get(net.minecraft.server.packs.PackType.CLIENT_RESOURCES)
                    .registerReloadListener(
                            Identifier.fromNamespaceAndPath("mc_bridge", "geckolib_cache"),
                            (sharedState, bgExec, barrier, gameExec) -> {
                                java.util.concurrent.atomic.AtomicBoolean barrierCalled =
                                        new java.util.concurrent.atomic.AtomicBoolean(false);
                                LegacyWorldgenAndDataBridge.TrackingPreparationBarrier tracked =
                                        new LegacyWorldgenAndDataBridge.TrackingPreparationBarrier(barrier, barrierCalled);
                                try {
                                    Object res = reloadMethod.invoke(
                                            null,
                                            tracked,
                                            sharedState.resourceManager(),
                                            net.minecraft.util.profiling.InactiveProfiler.INSTANCE,
                                            net.minecraft.util.profiling.InactiveProfiler.INSTANCE,
                                            bgExec,
                                            gameExec
                                    );
                                    if (res instanceof java.util.concurrent.CompletableFuture<?> cf) {
                                        @SuppressWarnings("unchecked")
                                        java.util.concurrent.CompletableFuture<Void> voidFuture = (java.util.concurrent.CompletableFuture<Void>) cf;
                                        return LegacyWorldgenAndDataBridge.guardReloadFuture(voidFuture, "GeckoLibCache", barrier, barrierCalled);
                                    }
                                    return LegacyWorldgenAndDataBridge.guardReloadFuture(null, "GeckoLibCache", barrier, barrierCalled);
                                } catch (Throwable t) {
                                    return LegacyWorldgenAndDataBridge.guardReloadFuture(null, "GeckoLibCache", barrier, barrierCalled);
                                }
                            }
                    );
        } catch (Throwable ignored) {
        }
    }

    private static final java.util.concurrent.atomic.AtomicInteger DYNAMIC_TEXTURE_COUNTER =
            new java.util.concurrent.atomic.AtomicInteger(0);

    /** Backports removed {@code TextureManager.register(String, DynamicTexture)} onto MC 26.3 {@code register(Identifier, AbstractTexture)}. */
    public static Identifier registerDynamicTexture(
            net.minecraft.client.renderer.texture.TextureManager manager,
            String prefix,
            net.minecraft.client.renderer.texture.DynamicTexture texture
    ) {
        String safe = sanitizeDynamicPrefix(prefix);
        Identifier id = Identifier.withDefaultNamespace("dynamic/" + safe + "_" + DYNAMIC_TEXTURE_COUNTER.incrementAndGet());
        if (manager != null && texture != null) {
            manager.register(id, texture);
        }
        return id;
    }

    private static String sanitizeDynamicPrefix(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "dynamic";
        }
        String lower = raw.toLowerCase(java.util.Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '/' || c == '.' || c == '_' || c == '-') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        return sb.isEmpty() ? "dynamic" : sb.toString();
    }

    /** Backports removed 2-arg {@code TextureManager.getTexture(Identifier, AbstractTexture)}. */
    public static net.minecraft.client.renderer.texture.AbstractTexture getTextureOrDefault(
            net.minecraft.client.renderer.texture.TextureManager manager,
            Identifier id,
            net.minecraft.client.renderer.texture.AbstractTexture defaultTex
    ) {
        if (manager == null || id == null) {
            return defaultTex;
        }
        try {
            net.minecraft.client.renderer.texture.AbstractTexture tex = manager.getTexture(id);
            return tex != null ? tex : defaultTex;
        } catch (Throwable ignored) {
            return defaultTex;
        }
    }

    public static org.joml.Vector3f cameraGetLeftVector(net.minecraft.client.Camera cam) {
        return cam != null ? new org.joml.Vector3f(cam.leftVector()) : new org.joml.Vector3f(1.0F, 0.0F, 0.0F);
    }

    public static org.joml.Vector3f cameraGetLookVector(net.minecraft.client.Camera cam) {
        return cam != null ? new org.joml.Vector3f(cam.forwardVector()) : new org.joml.Vector3f(0.0F, 0.0F, -1.0F);
    }

    public static org.joml.Vector3f cameraGetUpVector(net.minecraft.client.Camera cam) {
        return cam != null ? new org.joml.Vector3f(cam.upVector()) : new org.joml.Vector3f(0.0F, 1.0F, 0.0F);
    }

    public static boolean minecraftRenderNames() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return mc != null && mc.options != null && !isHideGui(mc.options);
    }

    public static void minecraftTell(net.minecraft.client.Minecraft mc, Runnable task) {
        if (mc != null && task != null) {
            mc.execute(task);
        }
    }

    public static boolean i18nExists(String key) {
        return key != null && net.minecraft.locale.Language.getInstance().has(key);
    }

    public static org.joml.Quaternionf entityRenderDispatcherCameraOrientation(
            net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher
    ) {
        if (dispatcher != null && dispatcher.camera != null) {
            return dispatcher.camera.rotation();
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc != null && mc.getEntityRenderDispatcher() != null && mc.getEntityRenderDispatcher().camera != null) {
            return mc.getEntityRenderDispatcher().camera.rotation();
        }
        return new org.joml.Quaternionf();
    }

    public static boolean entityRenderDispatcherShouldRenderHitBoxes(
            net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher
    ) {
        return false;
    }

    public static void textureManagerBindForSetup(
            net.minecraft.client.renderer.texture.TextureManager manager,
            Identifier id
    ) {
    }

    private static final java.util.Map<Object, java.util.SortedMap<RenderType, com.mojang.blaze3d.vertex.BufferBuilder>> LEGACY_FIXED_BUFFERS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public static java.util.SortedMap<RenderType, com.mojang.blaze3d.vertex.BufferBuilder> getRenderBuffersFixedBuffers(
            net.minecraft.client.renderer.RenderBuffers renderBuffers
    ) {
        Object key = renderBuffers != null ? renderBuffers : LegacyClientShims.class;
        return LEGACY_FIXED_BUFFERS.computeIfAbsent(key, ignored -> new LegacyFixedBufferSortedMap());
    }

    public static com.mojang.blaze3d.vertex.BufferBuilder createLegacyBufferBuilder(int initialCapacity) {
        return new com.mojang.blaze3d.vertex.BufferBuilder(
                new com.mojang.blaze3d.vertex.ByteBufferBuilder(Math.max(256, initialCapacity)),
                com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS,
                com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY
        );
    }

    private static final class LegacyFixedBufferSortedMap
            extends java.util.AbstractMap<RenderType, com.mojang.blaze3d.vertex.BufferBuilder>
            implements java.util.SortedMap<RenderType, com.mojang.blaze3d.vertex.BufferBuilder> {
        private final java.util.LinkedHashMap<RenderType, com.mojang.blaze3d.vertex.BufferBuilder> backing =
                new java.util.LinkedHashMap<>();

        @Override public com.mojang.blaze3d.vertex.BufferBuilder put(RenderType key, com.mojang.blaze3d.vertex.BufferBuilder value) { return backing.put(key, value); }
        @Override public com.mojang.blaze3d.vertex.BufferBuilder get(Object key) { return backing.get(key); }
        @Override public boolean containsKey(Object key) { return backing.containsKey(key); }
        @Override public com.mojang.blaze3d.vertex.BufferBuilder remove(Object key) { return backing.remove(key); }
        @Override public void clear() { backing.clear(); }
        @Override public java.util.Set<java.util.Map.Entry<RenderType, com.mojang.blaze3d.vertex.BufferBuilder>> entrySet() { return backing.entrySet(); }
        @Override public java.util.Comparator<? super RenderType> comparator() { return null; }
        @Override public java.util.SortedMap<RenderType, com.mojang.blaze3d.vertex.BufferBuilder> subMap(RenderType fromKey, RenderType toKey) { return this; }
        @Override public java.util.SortedMap<RenderType, com.mojang.blaze3d.vertex.BufferBuilder> headMap(RenderType toKey) { return this; }
        @Override public java.util.SortedMap<RenderType, com.mojang.blaze3d.vertex.BufferBuilder> tailMap(RenderType fromKey) { return this; }
        @Override public RenderType firstKey() { return backing.isEmpty() ? null : backing.keySet().iterator().next(); }
        @Override public RenderType lastKey() {
            RenderType last = null;
            for (RenderType rt : backing.keySet()) {
                last = rt;
            }
            return last;
        }
    }

    private static final java.util.Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> LEGACY_RENDER_TO_BUFFER_8_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> LEGACY_SETUP_ANIM_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> LEGACY_PREPARE_MOB_MODEL_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> LEGACY_TEXTURE_METHOD_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> LEGACY_SCALE_METHOD_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> LEGACY_LAYER_RENDER_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final ThreadLocal<java.util.IdentityHashMap<Object, Boolean>> ACTIVE_LEGACY_MODELS =
            ThreadLocal.withInitial(java.util.IdentityHashMap::new);
    private static final java.lang.reflect.Field LIVING_LAYERS_FIELD = findLivingLayersField();

    private static java.lang.reflect.Field findLivingLayersField() {
        try {
            java.lang.reflect.Field f = net.minecraft.client.renderer.entity.LivingEntityRenderer.class.getDeclaredField("layers");
            f.setAccessible(true);
            return f;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static java.lang.reflect.Method findLegacyRenderToBuffer8(Class<?> modelCls) {
        return LEGACY_RENDER_TO_BUFFER_8_CACHE.computeIfAbsent(modelCls, cls -> {
            for (Class<?> cur = cls; cur != null && cur != net.minecraft.client.model.Model.class && cur != Object.class; cur = cur.getSuperclass()) {
                java.lang.reflect.Method bridgeFallback = null;
                for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                    if (!"renderToBuffer".equals(m.getName()) || m.getParameterCount() != 8) {
                        continue;
                    }
                    if (java.lang.reflect.Modifier.isAbstract(m.getModifiers())) {
                        continue;
                    }
                    Class<?>[] p = m.getParameterTypes();
                    if (p[0] == PoseStack.class
                            && VertexConsumer.class.isAssignableFrom(p[1])
                            && p[2] == int.class && p[3] == int.class
                            && p[4] == float.class && p[5] == float.class
                            && p[6] == float.class && p[7] == float.class) {
                        if (!m.isBridge() && !m.isSynthetic()) {
                            m.setAccessible(true);
                            return java.util.Optional.of(m);
                        }
                        if (bridgeFallback == null) {
                            bridgeFallback = m;
                        }
                    }
                }
                if (bridgeFallback != null) {
                    bridgeFallback.setAccessible(true);
                    return java.util.Optional.of(bridgeFallback);
                }
            }
            return java.util.Optional.empty();
        }).orElse(null);
    }

    private static java.lang.reflect.Method findLegacySetupAnimCached(Class<?> modelCls) {
        return LEGACY_SETUP_ANIM_CACHE.computeIfAbsent(modelCls, cls -> {
            for (Class<?> cur = cls; cur != null && cur != net.minecraft.client.model.Model.class && cur != Object.class; cur = cur.getSuperclass()) {
                java.lang.reflect.Method bridgeFallback = null;
                for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                    if (!"setupAnim".equals(m.getName()) || m.getParameterCount() != 6 || java.lang.reflect.Modifier.isAbstract(m.getModifiers())) {
                        continue;
                    }
                    Class<?>[] p = m.getParameterTypes();
                    if (net.minecraft.world.entity.Entity.class.isAssignableFrom(p[0])
                            && p[1] == float.class && p[2] == float.class && p[3] == float.class
                            && p[4] == float.class && p[5] == float.class) {
                        if (!m.isBridge() && !m.isSynthetic()) {
                            m.setAccessible(true);
                            return java.util.Optional.of(m);
                        }
                        if (bridgeFallback == null) {
                            bridgeFallback = m;
                        }
                    }
                }
                if (bridgeFallback != null) {
                    bridgeFallback.setAccessible(true);
                    return java.util.Optional.of(bridgeFallback);
                }
            }
            return java.util.Optional.empty();
        }).orElse(null);
    }

    private static java.lang.reflect.Method findLegacyPrepareMobModel(Class<?> modelCls) {
        return LEGACY_PREPARE_MOB_MODEL_CACHE.computeIfAbsent(modelCls, cls -> {
            for (Class<?> cur = cls; cur != null && cur != net.minecraft.client.model.Model.class && cur != Object.class; cur = cur.getSuperclass()) {
                java.lang.reflect.Method bridgeFallback = null;
                for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                    if (!"prepareMobModel".equals(m.getName()) || m.getParameterCount() != 4 || java.lang.reflect.Modifier.isAbstract(m.getModifiers())) {
                        continue;
                    }
                    Class<?>[] p = m.getParameterTypes();
                    if (net.minecraft.world.entity.Entity.class.isAssignableFrom(p[0])
                            && p[1] == float.class && p[2] == float.class && p[3] == float.class) {
                        if (!m.isBridge() && !m.isSynthetic()) {
                            m.setAccessible(true);
                            return java.util.Optional.of(m);
                        }
                        if (bridgeFallback == null) {
                            bridgeFallback = m;
                        }
                    }
                }
                if (bridgeFallback != null) {
                    bridgeFallback.setAccessible(true);
                    return java.util.Optional.of(bridgeFallback);
                }
            }
            return java.util.Optional.empty();
        }).orElse(null);
    }

    private static java.lang.reflect.Method findLegacyTextureMethodCached(Class<?> rendererCls) {
        return LEGACY_TEXTURE_METHOD_CACHE.computeIfAbsent(rendererCls,
                cls -> java.util.Optional.ofNullable(FabricClientRenderingBridge.findLegacyTextureMethod(cls))).orElse(null);
    }

    private static java.lang.reflect.Method findLegacyScaleMethod(Class<?> rendererCls) {
        return LEGACY_SCALE_METHOD_CACHE.computeIfAbsent(rendererCls, cls -> {
            for (Class<?> cur = cls; cur != null && cur != net.minecraft.client.renderer.entity.LivingEntityRenderer.class && cur != Object.class; cur = cur.getSuperclass()) {
                java.lang.reflect.Method bridgeFallback = null;
                for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                    if (!"scale".equals(m.getName()) || m.getParameterCount() != 3 || java.lang.reflect.Modifier.isAbstract(m.getModifiers())) {
                        continue;
                    }
                    Class<?>[] p = m.getParameterTypes();
                    if (net.minecraft.world.entity.LivingEntity.class.isAssignableFrom(p[0])
                            && p[1] == PoseStack.class && p[2] == float.class) {
                        if (!m.isBridge() && !m.isSynthetic()) {
                            m.setAccessible(true);
                            return java.util.Optional.of(m);
                        }
                        if (bridgeFallback == null) {
                            bridgeFallback = m;
                        }
                    }
                }
                if (bridgeFallback != null) {
                    bridgeFallback.setAccessible(true);
                    return java.util.Optional.of(bridgeFallback);
                }
            }
            return java.util.Optional.empty();
        }).orElse(null);
    }

    private static java.lang.reflect.Method findLegacyLayerRenderMethod(Class<?> layerCls) {
        return LEGACY_LAYER_RENDER_CACHE.computeIfAbsent(layerCls, cls -> {
            for (Class<?> cur = cls; cur != null && cur != net.minecraft.client.renderer.entity.layers.RenderLayer.class && cur != Object.class; cur = cur.getSuperclass()) {
                java.lang.reflect.Method bridgeFallback = null;
                for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                    if (!"render".equals(m.getName()) || m.getParameterCount() != 10 || java.lang.reflect.Modifier.isAbstract(m.getModifiers())) {
                        continue;
                    }
                    Class<?>[] p = m.getParameterTypes();
                    if (p[0] == PoseStack.class
                            && MultiBufferSource.class.isAssignableFrom(p[1])
                            && p[2] == int.class
                            && net.minecraft.world.entity.Entity.class.isAssignableFrom(p[3])
                            && p[4] == float.class && p[5] == float.class && p[6] == float.class
                            && p[7] == float.class && p[8] == float.class && p[9] == float.class) {
                        if (!m.isBridge() && !m.isSynthetic()) {
                            m.setAccessible(true);
                            return java.util.Optional.of(m);
                        }
                        if (bridgeFallback == null) {
                            bridgeFallback = m;
                        }
                    }
                }
                if (bridgeFallback != null) {
                    bridgeFallback.setAccessible(true);
                    return java.util.Optional.of(bridgeFallback);
                }
            }
            return java.util.Optional.empty();
        }).orElse(null);
    }

    public static void renderModelWithLegacySupport(
            net.minecraft.client.model.Model<?> model,
            PoseStack poseStack,
            VertexConsumer buffer,
            int packedLight,
            int packedOverlay,
            int argb
    ) {
        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        float r = ((argb >>> 16) & 0xFF) / 255.0F;
        float g = ((argb >>> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        renderModelWithLegacySupport(model, poseStack, buffer, packedLight, packedOverlay, r, g, b, a, argb);
    }

    public static void renderModelWithLegacySupport(
            net.minecraft.client.model.Model<?> model,
            PoseStack poseStack,
            VertexConsumer buffer,
            int packedLight,
            int packedOverlay,
            float r,
            float g,
            float b,
            float a
    ) {
        renderModelWithLegacySupport(model, poseStack, buffer, packedLight, packedOverlay, r, g, b, a, rgbaFloatsToArgb(r, g, b, a));
    }

    private static void renderModelWithLegacySupport(
            net.minecraft.client.model.Model<?> model,
            PoseStack poseStack,
            VertexConsumer buffer,
            int packedLight,
            int packedOverlay,
            float r,
            float g,
            float b,
            float a,
            int argb
    ) {
        if (model == null || poseStack == null || buffer == null) {
            return;
        }
        java.lang.reflect.Method m = findLegacyRenderToBuffer8(model.getClass());
        if (m != null) {
            java.util.IdentityHashMap<Object, Boolean> active = ACTIVE_LEGACY_MODELS.get();
            if (!active.containsKey(model)) {
                active.put(model, Boolean.TRUE);
                try {
                    m.invoke(model, poseStack, buffer, packedLight, packedOverlay, r, g, b, a);
                    return;
                } catch (Throwable t) {
                    FabricClientRenderingBridge.logOnceRendererWarning("model:" + model.getClass().getName(),
                            t instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : t);
                } finally {
                    active.remove(model);
                }
            }
        }
        model.renderToBuffer(poseStack, buffer, packedLight, packedOverlay, argb);
    }

    public static void renderLivingEntityDelegate(
            net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?, ?> delegate,
            net.minecraft.world.entity.Entity entity,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight
    ) {
        if (delegate == null || entity == null || poseStack == null || buffer == null || delegate.getModel() == null) {
            return;
        }
        try {
            java.lang.reflect.Method texMethod = findLegacyTextureMethodCached(delegate.getClass());
            Identifier tex = null;
            if (texMethod != null) {
                Object texObj = texMethod.invoke(delegate, entity);
                if (texObj instanceof Identifier id) {
                    tex = id;
                }
            }
            if (tex == null) {
                tex = getEntityTextureLocation(delegate, entity);
            }
            poseStack.pushPose();
            try {
                float bodyRot = entity instanceof net.minecraft.world.entity.LivingEntity le
                        ? net.minecraft.util.Mth.rotLerp(partialTick, le.yBodyRotO, le.yBodyRot)
                        : entityYaw;
                float headRot = entity instanceof net.minecraft.world.entity.LivingEntity le
                        ? net.minecraft.util.Mth.rotLerp(partialTick, le.yHeadRotO, le.yHeadRot)
                        : bodyRot;
                float netHeadYaw = net.minecraft.util.Mth.wrapDegrees(headRot - bodyRot);
                float headPitch = net.minecraft.util.Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
                float ageInTicks = entity.tickCount + partialTick;
                float walkPos = entity instanceof net.minecraft.world.entity.LivingEntity le ? le.walkAnimation.position(partialTick) : 0.0F;
                float walkSpeed = entity instanceof net.minecraft.world.entity.LivingEntity le ? le.walkAnimation.speed(partialTick) : 0.0F;

                poseStack.mulPose(new Matrix4f().rotate(com.mojang.math.Axis.YP.rotationDegrees(180.0F - bodyRot)));
                if (entity instanceof net.minecraft.world.entity.LivingEntity le) {
                    java.lang.reflect.Method scaleMethod = findLegacyScaleMethod(delegate.getClass());
                    if (scaleMethod != null && scaleMethod.getParameterTypes()[0].isInstance(le)) {
                        scaleMethod.invoke(delegate, le, poseStack, partialTick);
                    }
                }
                poseStack.scale(-1.0F, -1.0F, 1.0F);
                poseStack.translate(0.0F, -1.501F, 0.0F);

                net.minecraft.client.model.Model<?> model = delegate.getModel();
                if (model instanceof net.minecraft.client.model.EntityModel<?> em
                        && entity instanceof net.minecraft.world.entity.LivingEntity le) {
                    setEntityModelYoung(em, le.isBaby());
                    setEntityModelRiding(em, le.isPassenger());
                    float attackTime = 0.0F;
                    if (le.swingState != null) {
                        float delta = le.swingState.animation - le.swingState.oldAnimation;
                        if (delta < 0.0F) {
                            delta += 1.0F;
                        }
                        attackTime = le.swingState.oldAnimation + delta * partialTick;
                    }
                    setEntityModelAttackTime(em, attackTime);
                    setEntityModelCrouching(em, le.isCrouching());
                    setEntityModelSwimAmount(em, le.getSwimAmount(partialTick));
                }
                java.lang.reflect.Method prepareMethod = findLegacyPrepareMobModel(model.getClass());
                if (prepareMethod != null && prepareMethod.getParameterTypes()[0].isInstance(entity)) {
                    prepareMethod.invoke(model, entity, walkPos, walkSpeed, partialTick);
                }
                java.lang.reflect.Method setupAnimMethod = findLegacySetupAnimCached(model.getClass());
                if (setupAnimMethod != null && setupAnimMethod.getParameterTypes()[0].isInstance(entity)) {
                    setupAnimMethod.invoke(model, entity, walkPos, walkSpeed, ageInTicks, netHeadYaw, headPitch);
                }
                VertexConsumer vc = buffer.getBuffer(RenderTypes.entityCutout(tex));
                int overlay = entity instanceof net.minecraft.world.entity.LivingEntity le
                        ? getEntityOverlayCoords(le, 0.0F)
                        : net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
                renderModelWithLegacySupport(model, poseStack, vc, packedLight, overlay, 0xFFFFFFFF);

                if (LIVING_LAYERS_FIELD != null && entity instanceof net.minecraft.world.entity.LivingEntity le) {
                    Object rawLayers = LIVING_LAYERS_FIELD.get(delegate);
                    if (rawLayers instanceof java.util.List<?> layerList) {
                        for (Object layer : layerList) {
                            if (layer == null) {
                                continue;
                            }
                            java.lang.reflect.Method layerMethod = findLegacyLayerRenderMethod(layer.getClass());
                            if (layerMethod != null && layerMethod.getParameterTypes()[3].isInstance(le)) {
                                try {
                                    layerMethod.invoke(layer, poseStack, buffer, packedLight, le, walkPos, walkSpeed, partialTick, ageInTicks, netHeadYaw, headPitch);
                                } catch (Throwable lt) {
                                    FabricClientRenderingBridge.logOnceRendererWarning("layer:" + layer.getClass().getName(),
                                            lt instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : lt);
                                }
                            }
                        }
                    }
                }
            } finally {
                poseStack.popPose();
            }
        } catch (Throwable t) {
            FabricClientRenderingBridge.logOnceRendererWarning("living:" + delegate.getClass().getName(),
                    t instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : t);
        }
    }

    public static boolean isEntityUpsideDown(net.minecraft.world.entity.LivingEntity entity) {
        if (entity == null || !entity.hasCustomName()) {
            return false;
        }
        String name = net.minecraft.ChatFormatting.stripFormatting(entity.getName().getString());
        return "Dinnerbone".equals(name) || "Grumm".equals(name);
    }

    public static net.minecraft.client.model.animal.chicken.ChickenModel createChickenModel(
            net.minecraft.client.model.geom.ModelPart root
    ) {
        return new net.minecraft.client.model.animal.chicken.AdultChickenModel(root);
    }

    public static net.minecraft.client.model.geom.ModelPart getModelPartChild(
            net.minecraft.client.model.geom.ModelPart part,
            String name
    ) {
        if (part == null || name == null) {
            return new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), java.util.Map.of());
        }
        if (part.hasChild(name)) {
            return part.getChild(name);
        }
        for (net.minecraft.client.model.geom.ModelPart sub : part.getAllParts()) {
            if (sub != null && sub.hasChild(name)) {
                return sub.getChild(name);
            }
        }
        return new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), java.util.Map.of());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer<?, ?, ?> createLegacyHumanoidArmorLayer(
            net.minecraft.client.renderer.entity.RenderLayerParent<?, ?> parent,
            net.minecraft.client.model.HumanoidModel<?> inner,
            net.minecraft.client.model.HumanoidModel<?> outer,
            net.minecraft.client.resources.model.ModelManager modelManager
    ) {
        return new LegacyHumanoidArmorLayer(parent, inner, outer, modelManager);
    }

    public static class LegacyHumanoidArmorLayer<
            S extends net.minecraft.client.renderer.entity.state.HumanoidRenderState,
            M extends net.minecraft.client.model.HumanoidModel<S>,
            A extends net.minecraft.client.model.HumanoidModel<S>>
            extends net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer<S, M, A> {
        private final boolean hasEquipmentRenderer;

        public LegacyHumanoidArmorLayer(
                net.minecraft.client.renderer.entity.RenderLayerParent<S, M> parent,
                net.minecraft.client.renderer.entity.ArmorModelSet<A> modelSet,
                net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer equipmentRenderer
        ) {
            super(parent, modelSet, equipmentRenderer);
            this.hasEquipmentRenderer = equipmentRenderer != null;
        }

        public LegacyHumanoidArmorLayer(
                net.minecraft.client.renderer.entity.RenderLayerParent<S, M> parent,
                net.minecraft.client.renderer.entity.ArmorModelSet<A> modelSet,
                net.minecraft.client.renderer.entity.ArmorModelSet<A> babyModelSet,
                net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer equipmentRenderer
        ) {
            super(parent, modelSet, babyModelSet, equipmentRenderer);
            this.hasEquipmentRenderer = equipmentRenderer != null;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public LegacyHumanoidArmorLayer(
                net.minecraft.client.renderer.entity.RenderLayerParent<S, M> parent,
                net.minecraft.client.model.HumanoidModel<?> inner,
                net.minecraft.client.model.HumanoidModel<?> outer,
                net.minecraft.client.resources.model.ModelManager modelManager
        ) {
            super(
                    (net.minecraft.client.renderer.entity.RenderLayerParent) parent,
                    new net.minecraft.client.renderer.entity.ArmorModelSet(outer, outer, inner, outer),
                    new net.minecraft.client.renderer.entity.ArmorModelSet(outer, outer, inner, outer),
                    null
            );
            this.hasEquipmentRenderer = false;
        }

        @Override
        public void submit(
                PoseStack poseStack,
                net.minecraft.client.renderer.SubmitNodeCollector collector,
                int packedLight,
                S state,
                float yRot,
                float xRot
        ) {
            if (hasEquipmentRenderer) {
                super.submit(poseStack, collector, packedLight, state, yRot, xRot);
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static net.minecraft.client.renderer.entity.layers.CapeLayer createLegacyCapeLayer(
            net.minecraft.client.renderer.entity.RenderLayerParent<?, ?> parent
    ) {
        return new LegacyCapeLayer(parent);
    }

    public static class LegacyCapeLayer
            extends net.minecraft.client.renderer.entity.layers.CapeLayer {
        private final boolean hasEquipmentAssets;

        public LegacyCapeLayer(
                net.minecraft.client.renderer.entity.RenderLayerParent<
                        net.minecraft.client.renderer.entity.state.AvatarRenderState,
                        net.minecraft.client.model.player.PlayerModel> parent,
                net.minecraft.client.model.geom.EntityModelSet modelSet,
                net.minecraft.client.resources.model.EquipmentAssetManager equipmentAssets
        ) {
            super(parent, modelSet, equipmentAssets);
            this.hasEquipmentAssets = equipmentAssets != null;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public LegacyCapeLayer(net.minecraft.client.renderer.entity.RenderLayerParent parent) {
            super(parent, safeCapeModelSet(), null);
            this.hasEquipmentAssets = false;
        }

        private static net.minecraft.client.model.geom.EntityModelSet safeCapeModelSet() {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            net.minecraft.client.model.geom.EntityModelSet modelSet = getEntityModels(mc);
            try {
                if (modelSet != null) {
                    modelSet.bakeLayer(net.minecraft.client.model.geom.ModelLayers.PLAYER_CAPE);
                    return modelSet;
                }
            } catch (Throwable ignored) {
            }
            return new net.minecraft.client.model.geom.EntityModelSet(java.util.Map.of(
                    net.minecraft.client.model.geom.ModelLayers.PLAYER_CAPE,
                    net.minecraft.client.model.player.PlayerCapeModel.createCapeLayer()
            ));
        }

        @Override
        public void submit(
                PoseStack poseStack,
                net.minecraft.client.renderer.SubmitNodeCollector collector,
                int packedLight,
                net.minecraft.client.renderer.entity.state.AvatarRenderState state,
                float yRot,
                float xRot
        ) {
            if (hasEquipmentAssets) {
                super.submit(poseStack, collector, packedLight, state, yRot, xRot);
            }
        }

        public void render(
                PoseStack poseStack,
                MultiBufferSource buffer,
                int packedLight,
                net.minecraft.client.player.AbstractClientPlayer player,
                float limbSwing,
                float limbSwingAmount,
                float partialTicks,
                float ageInTicks,
                float netHeadYaw,
                float headPitch
        ) {
        }
    }

    // ===================== v67: RENDER STATE & GUI FIELD SHIMS =====================

    private static final java.util.Map<Object, net.minecraft.world.entity.HumanoidArm> RENDER_STATE_ATTACK_ARM =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final java.util.Map<Object, net.minecraft.world.item.SwingAnimationType> RENDER_STATE_SWING_TYPE =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final java.util.Map<Object, Float> RENDER_STATE_PARTIAL_TICK =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final java.util.Map<Object, int[]> GUI_HEIGHTS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public static float getRenderStateAttackTime(Object state) {
        if (state instanceof net.minecraft.client.renderer.entity.state.ArmedEntityRenderState armed) {
            return armed.swingAnimation;
        }
        return 0.0F;
    }

    public static void setRenderStateAttackTime(Object state, float attackTime) {
        if (state instanceof net.minecraft.client.renderer.entity.state.ArmedEntityRenderState armed) {
            armed.swingAnimation = attackTime;
        }
    }

    public static net.minecraft.world.entity.HumanoidArm getRenderStateAttackArm(Object state) {
        if (state != null) {
            net.minecraft.world.entity.HumanoidArm override;
            synchronized (RENDER_STATE_ATTACK_ARM) {
                override = RENDER_STATE_ATTACK_ARM.get(state);
            }
            if (override != null) {
                return override;
            }
        }
        if (state instanceof net.minecraft.client.renderer.entity.state.ArmedEntityRenderState armed) {
            net.minecraft.world.entity.HumanoidArm main =
                    armed.mainArm != null ? armed.mainArm : net.minecraft.world.entity.HumanoidArm.RIGHT;
            if (armed.currentSwing != null && armed.currentSwing.hand() == net.minecraft.world.InteractionHand.OFF_HAND) {
                return main.getOpposite();
            }
            return main;
        }
        return net.minecraft.world.entity.HumanoidArm.RIGHT;
    }

    public static void setRenderStateAttackArm(Object state, net.minecraft.world.entity.HumanoidArm arm) {
        if (state != null) {
            synchronized (RENDER_STATE_ATTACK_ARM) {
                if (arm == null) {
                    RENDER_STATE_ATTACK_ARM.remove(state);
                } else {
                    RENDER_STATE_ATTACK_ARM.put(state, arm);
                }
            }
        }
    }

    public static net.minecraft.world.item.SwingAnimationType getRenderStateSwingAnimationType(Object state) {
        if (state != null) {
            net.minecraft.world.item.SwingAnimationType override;
            synchronized (RENDER_STATE_SWING_TYPE) {
                override = RENDER_STATE_SWING_TYPE.get(state);
            }
            if (override != null) {
                return override;
            }
        }
        if (state instanceof net.minecraft.client.renderer.entity.state.ArmedEntityRenderState armed
                && armed.currentSwing != null
                && armed.currentSwing.animation() != null
                && armed.currentSwing.animation().type() != null) {
            return armed.currentSwing.animation().type();
        }
        return net.minecraft.world.item.SwingAnimationType.NONE;
    }

    public static void setRenderStateSwingAnimationType(Object state, net.minecraft.world.item.SwingAnimationType type) {
        if (state != null) {
            synchronized (RENDER_STATE_SWING_TYPE) {
                if (type == null) {
                    RENDER_STATE_SWING_TYPE.remove(state);
                } else {
                    RENDER_STATE_SWING_TYPE.put(state, type);
                }
            }
        }
    }

    public static float getRenderStatePartialTick(Object state) {
        if (state == null) {
            return 0.0F;
        }
        synchronized (RENDER_STATE_PARTIAL_TICK) {
            Float v = RENDER_STATE_PARTIAL_TICK.get(state);
            return v != null ? v : 0.0F;
        }
    }

    public static void setRenderStatePartialTick(Object state, float partialTick) {
        if (state != null) {
            synchronized (RENDER_STATE_PARTIAL_TICK) {
                RENDER_STATE_PARTIAL_TICK.put(state, partialTick);
            }
        }
    }

    public static int getGuiLeftHeight(Object gui) {
        if (gui == null) {
            return 39;
        }
        synchronized (GUI_HEIGHTS) {
            int[] pair = GUI_HEIGHTS.get(gui);
            return pair != null ? pair[0] : 39;
        }
    }

    public static void setGuiLeftHeight(Object gui, int height) {
        if (gui != null) {
            synchronized (GUI_HEIGHTS) {
                GUI_HEIGHTS.computeIfAbsent(gui, k -> new int[]{39, 39})[0] = height;
            }
        }
    }

    public static int getGuiRightHeight(Object gui) {
        if (gui == null) {
            return 39;
        }
        synchronized (GUI_HEIGHTS) {
            int[] pair = GUI_HEIGHTS.get(gui);
            return pair != null ? pair[1] : 39;
        }
    }

    public static void setGuiRightHeight(Object gui, int height) {
        if (gui != null) {
            synchronized (GUI_HEIGHTS) {
                GUI_HEIGHTS.computeIfAbsent(gui, k -> new int[]{39, 39})[1] = height;
            }
        }
    }

    // ===================== v73: 1.19.4 GUI / RENDERSYSTEM / MODELPART COMPAT =====================

    public static void renderSystemNoOp() {}
    public static void renderSystemSetShaderColor(float r, float g, float b, float a) {}
    public static void renderSystemSetShaderTexture(int unit, Identifier tex) {}

    public static int fontDrawPoseStack(
            net.minecraft.client.gui.Font font,
            PoseStack pose,
            net.minecraft.network.chat.Component text,
            float x,
            float y,
            int color
    ) {
        return 0;
    }

    public static void screenRenderPoseStack(Object screen, PoseStack pose, int mouseX, int mouseY, float partialTick) {}
    public static void screenRenderBackgroundPoseStack(Object screen, PoseStack pose) {}
    public static void screenRenderTooltipPoseStack(Object screen, PoseStack pose, int mouseX, int mouseY) {}
    public static void guiBlitPoseStack(PoseStack pose, int x, int y, float u, float v, int w, int h, int texW, int texH) {}

    public static boolean screenKeyPressed(Object screen, int keyCode, int scanCode, int modifiers) {
        if (screen instanceof net.minecraft.client.gui.components.events.GuiEventListener listener) {
            return listener.keyPressed(new net.minecraft.client.input.KeyEvent(keyCode, scanCode, modifiers));
        }
        return false;
    }

    public static boolean editBoxKeyPressed(
            net.minecraft.client.gui.components.EditBox box,
            int keyCode,
            int scanCode,
            int modifiers
    ) {
        if (box != null) {
            return box.keyPressed(new net.minecraft.client.input.KeyEvent(keyCode, scanCode, modifiers));
        }
        return false;
    }

    public static void editBoxMoveCursorTo(net.minecraft.client.gui.components.EditBox box, int pos) {
        if (box != null) {
            box.moveCursorTo(pos, false);
        }
    }

    public static void editBoxTick(net.minecraft.client.gui.components.EditBox box) {}

    public static void modelPartRenderRgba(
            net.minecraft.client.model.geom.ModelPart part,
            PoseStack pose,
            VertexConsumer vc,
            int light,
            int overlay,
            float r,
            float g,
            float b,
            float a
    ) {
        if (part == null || pose == null || vc == null) {
            return;
        }
        int ai = Math.max(0, Math.min(255, (int) (a * 255.0F)));
        int ri = Math.max(0, Math.min(255, (int) (r * 255.0F)));
        int gi = Math.max(0, Math.min(255, (int) (g * 255.0F)));
        int bi = Math.max(0, Math.min(255, (int) (b * 255.0F)));
        int argb = (ai << 24) | (ri << 16) | (gi << 8) | bi;
        part.render(pose, vc, light, overlay, argb);
    }
}
