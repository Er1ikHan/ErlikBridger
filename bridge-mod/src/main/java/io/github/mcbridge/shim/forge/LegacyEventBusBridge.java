package io.github.mcbridge.shim.forge;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Interface stand-in for Forge/NeoForge {@code IEventBus} so {@code INVOKEINTERFACE} calls
 * on {@code net.minecraftforge.eventbus.api.IEventBus} / {@code net.neoforged.bus.api.IEventBus}
 * remain valid interface invocations at runtime without {@code IncompatibleClassChangeError}.
 */
public interface LegacyEventBusBridge {

    LegacyEventBusBridge GLOBAL_BUS = new Impl("global");

    static LegacyEventBusBridge getOrCreateModBus(String modId) {
        return Impl.getOrCreate(modId);
    }

    static void wireGlobalFabricLifecycle() {
        Impl.wireLifecycle();
    }

    static boolean hasEntityTickPostListeners() {
        return Impl.hasEntityTickPostListeners;
    }

    static boolean hasPlayerTickPostListeners() {
        return Impl.hasPlayerTickPostListeners;
    }

    static boolean hasClientTickPostListeners() {
        return Impl.hasClientTickPostListeners;
    }

    static void postToAllModBuses(Object event) {
        if (event == null) {
            return;
        }
        for (LegacyEventBusBridge bus : java.util.List.copyOf(Impl.MOD_BUSES.values())) {
            bus.post(event);
        }
    }

    String owner();

    <T> void addListener(Consumer<T> consumer);

    <T> void addListener(boolean receiveCancelled, Consumer<T> consumer);

    <T> void addListener(Object priority, Consumer<T> consumer);

    <T> void addListener(Object priority, boolean receiveCancelled, Consumer<T> consumer);

    <T> void addListener(LegacyModBusEventsBridge.EventPriority priority, Consumer<T> consumer);

    <T> void addListener(LegacyModBusEventsBridge.EventPriority priority, boolean receiveCancelled, Consumer<T> consumer);

    <T> void addListener(Class<T> eventClass, Consumer<T> consumer);

    <T> void addListener(LegacyModBusEventsBridge.EventPriority priority, boolean receiveCancelled, Class<T> eventClass, Consumer<T> consumer);

    <T> void addGenericListener(Class<?> genericFilter, Consumer<T> consumer);

    <T> void addGenericListener(Class<?> genericFilter, boolean receiveCancelled, Consumer<T> consumer);

    <T> void addGenericListener(Class<?> genericFilter, LegacyModBusEventsBridge.EventPriority priority, boolean receiveCancelled, Consumer<T> consumer);

    void register(Object target);

    void unregister(Object target);

    boolean post(Object event);

    default <T extends LegacyModBusEventsBridge.Event> T post(T event) {
        post((Object) event);
        return event;
    }

    static boolean postReturningBool(LegacyEventBusBridge bus, LegacyModBusEventsBridge.Event event) {
        return bus != null && bus.post((Object) event);
    }

    static void registerAutoRouted(Class<?> cls, LegacyEventBusBridge modBus, LegacyEventBusBridge gameBus) {
        if (cls == null) {
            return;
        }
        java.util.Set<String> seenSigs = new java.util.HashSet<>();
        for (Class<?> cur = cls; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            for (Method m : cur.getDeclaredMethods()) {
                if (!Modifier.isStatic(m.getModifiers())
                        || !m.isAnnotationPresent(LegacySubscribeEvent.class)
                        || m.getParameterCount() != 1) {
                    continue;
                }
                Class<?> paramType = m.getParameterTypes()[0];
                String sig = m.getName() + ":" + paramType.getName();
                if (!seenSigs.add(sig)) {
                    continue;
                }
                LegacyEventBusBridge targetBus = isModBusEventType(paramType)
                        ? (modBus != null ? modBus : GLOBAL_BUS)
                        : (gameBus != null ? gameBus : GLOBAL_BUS);
                if (targetBus instanceof Impl impl) {
                    impl.registerSingleMethod(cls, null, m, sig, paramType);
                } else {
                    targetBus.register(cls);
                }
            }
        }
    }

    static boolean isModBusEventType(Class<?> eventType) {
        if (eventType == null) {
            return false;
        }
        if (LegacyModBusEventsBridge.ItemAttributeModifierEvent.class.isAssignableFrom(eventType)
                || LegacyConfigBridge.ModConfigEvent.class.isAssignableFrom(eventType)) {
            return !LegacyModBusEventsBridge.ItemAttributeModifierEvent.class.isAssignableFrom(eventType);
        }
        Class<?> top = topEnclosingClass(eventType);
        if (top == LegacyModBusEventsBridge.class || top == LegacyLifecycleEventsBridge.class) {
            return true;
        }
        if (top == LegacyClientEventsBridge.class) {
            return Impl.CLIENT_MOD_BUS_TOP_CLASSES.contains(directClientEventTopClass(eventType).getSimpleName());
        }
        return false;
    }

    private static Class<?> topEnclosingClass(Class<?> cls) {
        Class<?> cur = cls;
        while (cur.getEnclosingClass() != null) {
            cur = cur.getEnclosingClass();
        }
        return cur;
    }

    private static Class<?> directClientEventTopClass(Class<?> cls) {
        Class<?> cur = cls;
        while (cur.getEnclosingClass() != null && cur.getEnclosingClass() != LegacyClientEventsBridge.class) {
            cur = cur.getEnclosingClass();
        }
        return cur;
    }

    record ServerLifecycleBridgeEvent(String phase, Object server) {}

    final class Impl implements LegacyEventBusBridge {
        private static final Logger LOGGER = LoggerFactory.getLogger("mc_bridge/EventBus");
        private static final java.util.Set<String> CLIENT_MOD_BUS_TOP_CLASSES = java.util.Set.of(
                "RegisterClientExtensionsEvent",
                "EntityRenderersEvent",
                "RegisterKeyMappingsEvent",
                "RegisterParticleProvidersEvent",
                "RegisterMenuScreensEvent",
                "RegisterClientTooltipComponentFactoriesEvent",
                "RegisterColorHandlersEvent",
                "RegisterGuiLayersEvent",
                "RegisterItemDecorationsEvent",
                "RegisterRenderBuffersEvent",
                "RegisterRenderPipelinesEvent",
                "RegisterItemModelsEvent",
                "RegisterBlockStateModels",
                "RegisterConditionalItemModelPropertyEvent",
                "RegisterRangeSelectItemModelPropertyEvent",
                "RegisterSelectItemModelPropertyEvent",
                "RegisterSpecialModelRendererEvent",
                "RegisterTextureAtlasesEvent",
                "RegisterDebugEntriesEvent",
                "RegisterDebugRenderersEvent",
                "RegisterFluidModelsEvent",
                "RegisterCustomEnvironmentEffectRendererEvent",
                "RegisterPictureInPictureRenderersEvent",
                "RegisterMapDecorationRenderersEvent",
                "RegisterRenderStateModifiersEvent",
                "AddClientReloadListenersEvent",
                "RegisterClientReloadListenersEvent",
                "ModelEvent",
                "RegisterShadersEvent"
        );
        private record Entry(Class<?> eventType, Consumer<Object> listener, java.util.Set<Class<?>> incompatibleTypes) {}

        private static final Map<String, LegacyEventBusBridge> MOD_BUSES = new ConcurrentHashMap<>();
        private static volatile boolean lifecycleWired = false;
        static volatile boolean hasEntityTickPostListeners = false;
        static volatile boolean hasPlayerTickPostListeners = false;
        static volatile boolean hasClientTickPostListeners = false;

        private final String owner;
        private final List<Entry> listeners = new CopyOnWriteArrayList<>();
        private final java.util.Set<String> registeredMethodKeys = ConcurrentHashMap.newKeySet();
        private final java.util.Set<String> loggedErrorKeys = ConcurrentHashMap.newKeySet();

        Impl(String owner) {
            this.owner = owner;
        }

        private void warnOnce(String key, String format, Object... args) {
            if (key != null && loggedErrorKeys.add(key)) {
                LOGGER.warn(format, args);
            }
        }

        private static boolean isUntypedLambdaEventMismatch(Entry entry, Class<?> eventClass, ClassCastException cce) {
            if (entry.eventType() != Object.class) {
                return false;
            }
            String msg = cce.getMessage();
            if (msg != null) {
                return msg.startsWith("class " + eventClass.getName() + " cannot be cast to ");
            }
            StackTraceElement[] st = cce.getStackTrace();
            if (st.length == 0) {
                // HotSpot -XX:+OmitStackTraceInFastThrow elides both message and stack trace on hot CCEs.
                return true;
            }
            return "accept".equals(st[0].getMethodName()) && st[0].getClassName().contains("$$Lambda");
        }

        private void recordListenerType(Class<?> eventType) {
            if (eventType == null || !"global".equals(owner)) {
                return;
            }
            if (eventType == Object.class
                    || eventType == LegacyModBusEventsBridge.Event.class
                    || eventType.isAssignableFrom(LegacyGameplayEventsBridge.EntityTickEvent.Post.class)) {
                hasEntityTickPostListeners = true;
            }
            if (eventType == Object.class
                    || eventType == LegacyModBusEventsBridge.Event.class
                    || eventType.isAssignableFrom(LegacyGameplayEventsBridge.PlayerTickEvent.Post.class)) {
                hasPlayerTickPostListeners = true;
            }
            String name = eventType.getName();
            if (eventType == Object.class
                    || eventType == LegacyModBusEventsBridge.Event.class
                    || name.endsWith("ClientTickEvent$Post")
                    || name.endsWith("ClientTickEvent")) {
                hasClientTickPostListeners = true;
            }
        }

        static LegacyEventBusBridge getOrCreate(String modId) {
            String key = modId != null ? modId : "unknown";
            return MOD_BUSES.computeIfAbsent(key, Impl::new);
        }

        static void wireLifecycle() {
            if (lifecycleWired) {
                return;
            }
            lifecycleWired = true;
            ServerLifecycleEvents.SERVER_STARTING.register(server -> {
                LegacyNetworkAndHooksBridge.ServerLifecycleHooks.setCurrentServer(server);
                GLOBAL_BUS.post(new LegacyGameplayEventsBridge.ServerAboutToStartEvent(server));
                GLOBAL_BUS.post(new LegacyGameplayEventsBridge.ServerStartingEvent(server));
                GLOBAL_BUS.post(new ServerLifecycleBridgeEvent("starting", server));
            });
            ServerLifecycleEvents.SERVER_STARTED.register(server -> {
                GLOBAL_BUS.post(new LegacyGameplayEventsBridge.ServerStartedEvent(server));
                GLOBAL_BUS.post(new ServerLifecycleBridgeEvent("started", server));
            });
            ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
                GLOBAL_BUS.post(new LegacyGameplayEventsBridge.ServerStoppingEvent(server));
                GLOBAL_BUS.post(new ServerLifecycleBridgeEvent("stopping", server));
            });
            ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
                GLOBAL_BUS.post(new LegacyGameplayEventsBridge.ServerStoppedEvent(server));
                LegacyNetworkAndHooksBridge.ServerLifecycleHooks.setCurrentServer(null);
            });
            net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((entity, level) ->
                    GLOBAL_BUS.post(new LegacyGameplayEventsBridge.EntityJoinLevelEvent(entity, level)));
            net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) ->
                    GLOBAL_BUS.post(new LegacyGameplayEventsBridge.EntityLeaveLevelEvent(entity, level)));
            net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server ->
                    GLOBAL_BUS.post(new LegacyGameplayEventsBridge.ServerTickEvent.Post(server)));
            net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_LEVEL_TICK.register(level ->
                    GLOBAL_BUS.post(new LegacyGameplayEventsBridge.LevelTickEvent.Post(level)));
            net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
                if (handler != null && handler.player != null) {
                    GLOBAL_BUS.post(new LegacyGameplayEventsBridge.PlayerEvent.PlayerLoggedInEvent(handler.player));
                }
            });
            net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
                if (handler != null && handler.player != null) {
                    GLOBAL_BUS.post(new LegacyGameplayEventsBridge.PlayerEvent.PlayerLoggedOutEvent(handler.player));
                }
            });
            net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
                if (newPlayer != null) {
                    GLOBAL_BUS.post(new LegacyGameplayEventsBridge.PlayerEvent.PlayerRespawnEvent(newPlayer, alive));
                }
            });
            net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) -> {
                if (oldPlayer != null && newPlayer != null) {
                    GLOBAL_BUS.post(new LegacyGameplayEventsBridge.PlayerEvent.Clone(newPlayer, oldPlayer, !alive));
                }
            });
            ServerLifecycleEvents.SYNC_DATA_PACK_CONTENTS.register((player, joined) -> {
                if (joined && player != null && player.level() != null && player.level().getServer() != null) {
                    GLOBAL_BUS.post(new LegacyGameplayEventsBridge.OnDatapackSyncEvent(
                            player.level().getServer().getPlayerList(), player));
                }
            });
            ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resourceManager, success) -> {
                if (success && server != null) {
                    GLOBAL_BUS.post(new LegacyGameplayEventsBridge.OnDatapackSyncEvent(
                            server.getPlayerList(), null));
                }
            });
        }

        @Override
        public String owner() {
            return owner;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> void addListener(Consumer<T> consumer) {
            if (consumer != null) {
                recordListenerType(Object.class);
                listeners.add(new Entry(Object.class, event -> consumer.accept((T) event), ConcurrentHashMap.newKeySet()));
            }
        }

        @Override
        public <T> void addListener(boolean receiveCancelled, Consumer<T> consumer) {
            addListener(consumer);
        }

        @Override
        public <T> void addListener(Object priority, Consumer<T> consumer) {
            addListener(consumer);
        }

        @Override
        public <T> void addListener(Object priority, boolean receiveCancelled, Consumer<T> consumer) {
            addListener(consumer);
        }

        @Override
        public <T> void addListener(LegacyModBusEventsBridge.EventPriority priority, Consumer<T> consumer) {
            addListener(consumer);
        }

        @Override
        public <T> void addListener(LegacyModBusEventsBridge.EventPriority priority, boolean receiveCancelled, Consumer<T> consumer) {
            addListener(consumer);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> void addListener(Class<T> eventClass, Consumer<T> consumer) {
            if (eventClass != null && consumer != null) {
                recordListenerType(eventClass);
                listeners.add(new Entry(
                        eventClass,
                        event -> consumer.accept((T) event),
                        eventClass == Object.class ? ConcurrentHashMap.newKeySet() : null
                ));
            }
        }

        @Override
        public <T> void addListener(LegacyModBusEventsBridge.EventPriority priority, boolean receiveCancelled, Class<T> eventClass, Consumer<T> consumer) {
            addListener(eventClass, consumer);
        }

        @Override
        public <T> void addGenericListener(Class<?> genericFilter, Consumer<T> consumer) {
            addListener(consumer);
        }

        @Override
        public <T> void addGenericListener(Class<?> genericFilter, boolean receiveCancelled, Consumer<T> consumer) {
            addListener(consumer);
        }

        @Override
        public <T> void addGenericListener(Class<?> genericFilter, LegacyModBusEventsBridge.EventPriority priority, boolean receiveCancelled, Consumer<T> consumer) {
            addListener(consumer);
        }

        @Override
        public void register(Object target) {
            if (target == null) {
                return;
            }
            boolean staticOnly = target instanceof Class<?>;
            Class<?> cls = staticOnly ? (Class<?>) target : target.getClass();
            Object receiver = staticOnly ? null : target;
            java.util.Set<String> seenSigs = new java.util.HashSet<>();
            for (Class<?> cur = cls; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                for (Method m : cur.getDeclaredMethods()) {
                    if (!m.isAnnotationPresent(LegacySubscribeEvent.class) || m.getParameterCount() != 1) {
                        continue;
                    }
                    if (staticOnly && !Modifier.isStatic(m.getModifiers())) {
                        continue;
                    }
                    Class<?> paramType = m.getParameterTypes()[0];
                    String sig = m.getName() + ":" + paramType.getName();
                    if (!seenSigs.add(sig)) {
                        continue;
                    }
                    registerSingleMethod(cls, receiver, m, sig, paramType);
                }
            }
        }

        void registerSingleMethod(Class<?> ownerCls, Object receiver, Method m, String sig, Class<?> paramType) {
            String key = (receiver == null ? "C:" + ownerCls.getName() : "I:" + System.identityHashCode(receiver))
                    + "#" + sig;
            if (!registeredMethodKeys.add(key)) {
                return;
            }
            recordListenerType(paramType);
            m.setAccessible(true);
            listeners.add(new Entry(paramType, event -> {
                try {
                    m.invoke(receiver, event);
                } catch (java.lang.reflect.InvocationTargetException ite) {
                    Throwable cause = ite.getCause() != null ? ite.getCause() : ite;
                    warnOnce(
                            ownerCls.getName() + "#" + m.getName() + ":" + cause.getClass().getName() + ":" + cause.getMessage(),
                            "EventBus [{}] listener error in {}.{}: {}",
                            owner, ownerCls.getSimpleName(), m.getName(), cause.toString()
                    );
                } catch (Throwable t) {
                    warnOnce(
                            ownerCls.getName() + "#" + m.getName() + ":" + t.getClass().getName() + ":" + t.getMessage(),
                            "EventBus [{}] listener error in {}.{}: {}",
                            owner, ownerCls.getSimpleName(), m.getName(), t.toString()
                    );
                }
            }, paramType == Object.class ? ConcurrentHashMap.newKeySet() : null));
        }

        @Override
        public void unregister(Object target) {
        }

        @Override
        public boolean post(Object event) {
            if (event == null) {
                return false;
            }
            Class<?> eventClass = event.getClass();
            for (Entry entry : listeners) {
                if (!entry.eventType().isInstance(event)) {
                    continue;
                }
                if (entry.incompatibleTypes() != null && entry.incompatibleTypes().contains(eventClass)) {
                    continue;
                }
                try {
                    entry.listener().accept(event);
                } catch (ClassCastException cce) {
                    if (isUntypedLambdaEventMismatch(entry, eventClass, cce)) {
                        if (entry.incompatibleTypes() != null) {
                            entry.incompatibleTypes().add(eventClass);
                        }
                    } else {
                        warnOnce(
                                "cce:" + System.identityHashCode(entry) + ":" + eventClass.getName() + ":" + cce.getMessage(),
                                "EventBus [{}] listener threw ClassCastException for {}: {}",
                                owner, eventClass.getSimpleName(), cce.toString()
                        );
                    }
                } catch (Throwable t) {
                    warnOnce(
                            "err:" + System.identityHashCode(entry) + ":" + eventClass.getName() + ":" + t.getClass().getName() + ":" + t.getMessage(),
                            "EventBus [{}] listener error on {}: {}",
                            owner, eventClass.getSimpleName(), t.toString()
                    );
                }
            }
            return event instanceof LegacyModBusEventsBridge.Event evt && evt.isCanceled();
        }
    }
}
