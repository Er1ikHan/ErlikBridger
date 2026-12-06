package io.github.mcbridge.shim.fabric;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;

/**
 * Drop-in runtime stand-in for legacy Fabric API {@code WorldRenderEvents}, forwarding listener
 * invocations onto Fabric API 26.3's {@link LevelRenderEvents}.
 */
public final class WorldRenderEventsBridge {

    private static volatile boolean forwardersInstalled = false;

    private WorldRenderEventsBridge() {}

    public static final Event<Start> START = EventFactory.createArrayBacked(
            Start.class, callbacks -> context -> {
                for (Start cb : callbacks) {
                    cb.onStart(context);
                }
            });

    public static final Event<AfterSetup> AFTER_SETUP = EventFactory.createArrayBacked(
            AfterSetup.class, callbacks -> context -> {
                for (AfterSetup cb : callbacks) {
                    cb.afterSetup(context);
                }
            });

    public static final Event<BeforeEntities> BEFORE_ENTITIES = EventFactory.createArrayBacked(
            BeforeEntities.class, callbacks -> context -> {
                for (BeforeEntities cb : callbacks) {
                    cb.beforeEntities(context);
                }
            });

    public static final Event<AfterEntities> AFTER_ENTITIES = EventFactory.createArrayBacked(
            AfterEntities.class, callbacks -> context -> {
                for (AfterEntities cb : callbacks) {
                    cb.afterEntities(context);
                }
            });

    public static final Event<AfterTranslucent> AFTER_TRANSLUCENT = EventFactory.createArrayBacked(
            AfterTranslucent.class, callbacks -> context -> {
                for (AfterTranslucent cb : callbacks) {
                    cb.afterTranslucent(context);
                }
            });

    public static final Event<DebugRender> BEFORE_DEBUG_RENDER = EventFactory.createArrayBacked(
            DebugRender.class, callbacks -> context -> {
                for (DebugRender cb : callbacks) {
                    cb.beforeDebugRender(context);
                }
            });

    public static final Event<Last> LAST = EventFactory.createArrayBacked(
            Last.class, callbacks -> context -> {
                for (Last cb : callbacks) {
                    cb.onLast(context);
                }
            });

    public static final Event<End> END = EventFactory.createArrayBacked(
            End.class, callbacks -> context -> {
                for (End cb : callbacks) {
                    cb.onEnd(context);
                }
            });

    public static final Event<BeforeBlockOutline> BEFORE_BLOCK_OUTLINE = EventFactory.createArrayBacked(
            BeforeBlockOutline.class, callbacks -> (context, hitResult) -> {
                for (BeforeBlockOutline cb : callbacks) {
                    if (!cb.beforeBlockOutline(context, hitResult)) {
                        return false;
                    }
                }
                return true;
            });

    public static final Event<AfterBlockOutline> AFTER_BLOCK_OUTLINE = EventFactory.createArrayBacked(
            AfterBlockOutline.class, callbacks -> (context, outlineContext) -> {
                for (AfterBlockOutline cb : callbacks) {
                    cb.afterBlockOutline(context, outlineContext);
                }
            });

    /** Connects legacy callbacks to Fabric API 26.3's {@link LevelRenderEvents} on client startup. */
    public static void installClientForwarders() {
        if (forwardersInstalled) {
            return;
        }
        forwardersInstalled = true;

        LevelRenderEvents.START_MAIN.register(ctx -> {
            WorldRenderContextBridge bridged = new WorldRenderContextBridge(ctx);
            START.invoker().onStart(bridged);
            AFTER_SETUP.invoker().afterSetup(bridged);
        });
        LevelRenderEvents.AFTER_OPAQUE_TERRAIN.register(ctx ->
                BEFORE_ENTITIES.invoker().beforeEntities(new WorldRenderContextBridge(ctx)));
        LevelRenderEvents.AFTER_SOLID_FEATURES.register(ctx ->
                AFTER_ENTITIES.invoker().afterEntities(new WorldRenderContextBridge(ctx)));
        LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES.register(ctx ->
                AFTER_TRANSLUCENT.invoker().afterTranslucent(new WorldRenderContextBridge(ctx)));
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx ->
                BEFORE_DEBUG_RENDER.invoker().beforeDebugRender(new WorldRenderContextBridge(ctx)));
        LevelRenderEvents.END_MAIN.register(ctx -> {
            WorldRenderContextBridge bridged = new WorldRenderContextBridge(ctx);
            LAST.invoker().onLast(bridged);
            END.invoker().onEnd(bridged);
        });
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (io.github.mcbridge.shim.forge.LegacyEventBusBridge.hasClientTickPostListeners()) {
                io.github.mcbridge.shim.forge.LegacyEventBusBridge.GLOBAL_BUS.post(
                        new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.ClientTickEvent.Post()
                );
            }
        });
    }

    @FunctionalInterface
    public interface Start {
        void onStart(WorldRenderContextBridge context);
    }

    @FunctionalInterface
    public interface AfterSetup {
        void afterSetup(WorldRenderContextBridge context);
    }

    @FunctionalInterface
    public interface BeforeEntities {
        void beforeEntities(WorldRenderContextBridge context);
    }

    @FunctionalInterface
    public interface AfterEntities {
        void afterEntities(WorldRenderContextBridge context);
    }

    @FunctionalInterface
    public interface AfterTranslucent {
        void afterTranslucent(WorldRenderContextBridge context);
    }

    @FunctionalInterface
    public interface DebugRender {
        void beforeDebugRender(WorldRenderContextBridge context);
    }

    @FunctionalInterface
    public interface Last {
        void onLast(WorldRenderContextBridge context);
    }

    @FunctionalInterface
    public interface End {
        void onEnd(WorldRenderContextBridge context);
    }

    @FunctionalInterface
    public interface BeforeBlockOutline {
        boolean beforeBlockOutline(WorldRenderContextBridge context, Object hitResult);
    }

    @FunctionalInterface
    public interface AfterBlockOutline {
        void afterBlockOutline(WorldRenderContextBridge context, Object blockOutlineContext);
    }
}
