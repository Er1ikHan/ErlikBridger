package io.github.mcbridge.shim.fabric;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.level.AbstractLevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;

/** Legacy {@code WorldRenderContext} adapter wrapping MC 26.3's {@link AbstractLevelRenderContext}. */
public class WorldRenderContextBridge {

    private final AbstractLevelRenderContext delegate;

    public WorldRenderContextBridge(AbstractLevelRenderContext delegate) {
        this.delegate = delegate;
    }

    public AbstractLevelRenderContext delegate() {
        return delegate;
    }

    public GameRenderer gameRenderer() {
        return delegate.gameRenderer();
    }

    public LevelRenderer levelRenderer() {
        return delegate.levelRenderer();
    }

    public LevelRenderState levelState() {
        return delegate.levelState();
    }

    public ClientLevel world() {
        return Minecraft.getInstance().level;
    }

    public PoseStack matrixStack() {
        return delegate instanceof LevelRenderContext lrc ? lrc.poseStack() : null;
    }

    public SubmitNodeCollector submitNodeCollector() {
        return delegate instanceof LevelRenderContext lrc ? lrc.submitNodeCollector() : null;
    }
}
