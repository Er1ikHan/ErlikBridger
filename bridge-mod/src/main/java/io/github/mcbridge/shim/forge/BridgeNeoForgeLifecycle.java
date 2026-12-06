package io.github.mcbridge.shim.forge;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;

import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lifecycle launcher for bridged Forge (1.16.5–1.20.x) and NeoForge (1.20.2–26.2) {@code @Mod}
 * entrypoints discovered in synthesized {@code fabric.mod.json} manifests.
 *
 * <p>Supports zero-arg constructors ({@code FMLJavaModLoadingContext.get()} aware) as well as
 * NeoForge constructor injection shapes ({@code IEventBus}, {@code ModContainer}, {@code Dist}),
 * and dispatches mod-bus lifecycle registration and setup events idempotently per mod id.
 */
public final class BridgeNeoForgeLifecycle {

    private static final Map<String, Object> INITIALIZED = new ConcurrentHashMap<>();
    private static final Map<String, ModContainer> MOD_CONTAINERS = new ConcurrentHashMap<>();
    private static final Map<String, List<String>> ENTRYPOINT_TARGETS = new ConcurrentHashMap<>();
    private static final Map<String, Set<Class<?>>> ENTRYPOINT_CLASSES = new ConcurrentHashMap<>();
    private static final Set<String> INITIALIZED_MOD_IDS = ConcurrentHashMap.newKeySet();
    private static final Set<String> DISPATCHED_COMMON = ConcurrentHashMap.newKeySet();
    private static final Set<String> DISPATCHED_CLIENT = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Set<String>> ACTIVE_INIT_CHAIN = ThreadLocal.withInitial(java.util.HashSet::new);
    private static final ThreadLocal<Set<String>> ACTIVE_DISPATCH_CHAIN = ThreadLocal.withInitial(java.util.HashSet::new);
    private static final ThreadLocal<Set<String>> ACTIVE_CLIENT_DISPATCH_CHAIN = ThreadLocal.withInitial(java.util.HashSet::new);
    private static volatile boolean dispatchedAllCommon = false;

    public static boolean hasDispatchedAllCommon() {
        return dispatchedAllCommon;
    }

    // Lazy holder keeps net.minecraft.* classes unloaded during LanguageAdapter discovery (before unlockClassPath).
    private static final class CommonRegistriesHolder {
        private static final List<ResourceKey<? extends net.minecraft.core.Registry<?>>> KEYS = List.of(
                Registries.DATA_COMPONENT_TYPE,
                Registries.BLOCK,
                Registries.ITEM,
                Registries.FLUID,
                Registries.ENTITY_TYPE,
                Registries.BLOCK_ENTITY_TYPE,
                Registries.SOUND_EVENT,
                Registries.PARTICLE_TYPE,
                Registries.MOB_EFFECT,
                Registries.POTION,
                Registries.MENU,
                Registries.RECIPE_TYPE,
                Registries.RECIPE_SERIALIZER,
                Registries.CREATIVE_MODE_TAB,
                Registries.FEATURE,
                Registries.STRUCTURE_TYPE,
                Registries.STRUCTURE_PROCESSOR,
                Registries.BIOME_SOURCE,
                Registries.CHUNK_GENERATOR,
                Registries.DENSITY_FUNCTION_TYPE,
                Registries.ENTITY_SUB_PREDICATE_TYPE,
                Registries.TRIGGER_TYPE,
                Registries.ATTRIBUTE,
                LegacyCapabilitiesAndRegistryBridge.NeoForgeRegistries.Keys.ENTITY_DATA_SERIALIZERS
        );

        static void postRegisterEvents(List<String> modIds) {
            for (ResourceKey<? extends net.minecraft.core.Registry<?>> key : KEYS) {
                for (String modId : modIds) {
                    LegacyEventBusBridge.getOrCreateModBus(modId).post(new LegacyModBusEventsBridge.RegisterEvent(key));
                }
            }
            for (ResourceKey<?> customKey : LegacyModBusEventsBridge.RegistryBuilder.customRegistryKeys()) {
                @SuppressWarnings("unchecked")
                ResourceKey<? extends net.minecraft.core.Registry<?>> typed =
                        (ResourceKey<? extends net.minecraft.core.Registry<?>>) customKey;
                for (String modId : modIds) {
                    LegacyEventBusBridge.getOrCreateModBus(modId).post(new LegacyModBusEventsBridge.RegisterEvent(typed));
                }
            }
        }
    }

    private BridgeNeoForgeLifecycle() {}

    public static void registerBridgedContainer(ModContainer container) {
        if (container == null || container.getMetadata() == null) {
            return;
        }
        String modId = container.getMetadata().getId();
        MOD_CONTAINERS.putIfAbsent(modId, container);
        if (container instanceof net.fabricmc.loader.impl.ModContainerImpl mci) {
            List<String> targets = new java.util.ArrayList<>();
            for (net.fabricmc.loader.impl.metadata.EntrypointMetadata ep : mci.getInfo().getEntrypoints("main")) {
                String val = ep.getValue();
                if (val != null && val.startsWith("forge-init:")) {
                    targets.add(val.substring("forge-init:".length()));
                }
            }
            if (!targets.isEmpty()) {
                ENTRYPOINT_TARGETS.putIfAbsent(modId, List.copyOf(targets));
            }
        }
    }

    private static java.util.Collection<net.fabricmc.loader.api.metadata.ModDependency> safeDependencies(ModContainer container) {
        if (container == null || container.getMetadata() == null) {
            return List.of();
        }
        java.util.Collection<net.fabricmc.loader.api.metadata.ModDependency> deps = container.getMetadata().getDependencies();
        return deps != null ? deps : List.of();
    }

    private static void ensureDependencyEntrypointsInitialized(ModContainer container) {
        for (net.fabricmc.loader.api.metadata.ModDependency dep : safeDependencies(container)) {
            if (dep.getKind() != net.fabricmc.loader.api.metadata.ModDependency.Kind.DEPENDS) {
                continue;
            }
            String depId = dep.getModId();
            if (INITIALIZED_MOD_IDS.contains(depId)) {
                continue;
            }
            ModContainer depContainer = MOD_CONTAINERS.get(depId);
            List<String> targets = ENTRYPOINT_TARGETS.get(depId);
            if (depContainer == null || targets == null || targets.isEmpty()) {
                continue;
            }
            if (ACTIVE_INIT_CHAIN.get().add(depId)) {
                try {
                    for (String target : targets) {
                        instantiateEntrypoint(depContainer, target);
                    }
                } finally {
                    ACTIVE_INIT_CHAIN.get().remove(depId);
                }
            }
        }
    }

    public static Object instantiateEntrypoint(ModContainer container, String targetClassName) {
        registerBridgedContainer(container);
        String modId = container.getMetadata().getId();
        ACTIVE_INIT_CHAIN.get().add(modId);
        try {
            ensureDependencyEntrypointsInitialized(container);
            INITIALIZED_MOD_IDS.add(modId);
            return INITIALIZED.computeIfAbsent(modId + ":" + targetClassName, _ -> createInstance(container, modId, targetClassName));
        } finally {
            ACTIVE_INIT_CHAIN.get().remove(modId);
        }
    }

    public static Set<String> initializedModIds() {
        return Set.copyOf(INITIALIZED_MOD_IDS);
    }

    public static void dispatchCommonLifecycleEvents(ModContainer container) {
        if (container != null) {
            registerBridgedContainer(container);
            dispatchCommonLifecycleEvents(container.getMetadata().getId());
        }
    }

    public static void dispatchCommonLifecycleEvents(String modId) {
        if (modId == null || DISPATCHED_COMMON.contains(modId) || !ACTIVE_DISPATCH_CHAIN.get().add(modId)) {
            return;
        }
        try {
            ModContainer self = MOD_CONTAINERS.get(modId);
            for (net.fabricmc.loader.api.metadata.ModDependency dep : safeDependencies(self)) {
                if (dep.getKind() == net.fabricmc.loader.api.metadata.ModDependency.Kind.DEPENDS) {
                    String depId = dep.getModId();
                    if (INITIALIZED_MOD_IDS.contains(depId) || ENTRYPOINT_TARGETS.containsKey(depId)) {
                        dispatchCommonLifecycleEvents(depId);
                    }
                }
            }
            // Instantiate all remaining @Mod entrypoints for this mod (e.g., MMClient + MMCommon)
            // before common lifecycle events flush DeferredRegisters.
            List<String> targets = ENTRYPOINT_TARGETS.get(modId);
            if (self != null && targets != null && targets.size() > 1) {
                for (String target : targets) {
                    instantiateEntrypoint(self, target);
                }
            }
            if (!DISPATCHED_COMMON.add(modId)) {
                return;
            }
            LegacyEventBusBridge modBus = LegacyEventBusBridge.getOrCreateModBus(modId);
            Set<Class<?>> modClasses = ENTRYPOINT_CLASSES.get(modId);
            if (modClasses != null) {
                for (Class<?> modClass : modClasses) {
                    io.github.mcbridge.shim.external.LegacyExternalLibsBridge.BeanContext.bootstrapModBusComponents(modClass, modBus);
                }
            }
            registerAnnotatedSubscribers(self, modId, modBus, false);
            modBus.post(new LegacyModBusEventsBridge.FMLConstructModEvent(new LegacyModContainerBridge(self, modBus)));
            modBus.post(new LegacyModBusEventsBridge.NewRegistryEvent());
            modBus.post(new LegacyModBusEventsBridge.DataPackRegistryEvent.NewRegistry());
            for (ResourceKey<? extends net.minecraft.core.Registry<?>> key : CommonRegistriesHolder.KEYS) {
                modBus.post(new LegacyModBusEventsBridge.RegisterEvent(key));
            }
            for (ResourceKey<?> customKey : LegacyModBusEventsBridge.RegistryBuilder.customRegistryKeys()) {
                @SuppressWarnings("unchecked")
                ResourceKey<? extends net.minecraft.core.Registry<?>> typed =
                        (ResourceKey<? extends net.minecraft.core.Registry<?>>) customKey;
                modBus.post(new LegacyModBusEventsBridge.RegisterEvent(typed));
            }
            LegacyDeferredRegisterBridge.DeferredRegister.ensureBuiltinDataComponentsBound();
            LegacyDeferredRegisterBridge.DeferredRegister.flushPending(modBus);
            modBus.post(new LegacyModBusEventsBridge.EntityAttributeCreationEvent());
            modBus.post(new LegacyModBusEventsBridge.EntityAttributeModificationEvent());
            modBus.post(new LegacyModBusEventsBridge.BlockEntityTypeAddBlocksEvent());
            LegacyDeferredRegisterBridge.DeferredRegister.ensureBuiltinDataComponentsBound();
            modBus.post(new LegacyModBusEventsBridge.DefaultDataComponentsBoundEvent());
            modBus.post(new LegacyModBusEventsBridge.RegisterSpawnPlacementsEvent());
            modBus.post(new LegacyModBusEventsBridge.RegisterCapabilitiesEvent());
            modBus.post(new LegacyModBusEventsBridge.RegisterDataMapTypesEvent());
            modBus.post(new LegacyModBusEventsBridge.RegisterBrewingRecipesEvent());
            modBus.post(new LegacyLifecycleEventsBridge.FMLCommonSetupEvent());
            modBus.post(new LegacyModBusEventsBridge.RegisterPayloadHandlersEvent());
            modBus.post(new LegacyLifecycleEventsBridge.InterModEnqueueEvent());
            modBus.post(new LegacyLifecycleEventsBridge.InterModProcessEvent());
            modBus.post(new LegacyLifecycleEventsBridge.FMLLoadCompleteEvent());
            io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.syncFactionsToFactionApi();
        } finally {
            ACTIVE_DISPATCH_CHAIN.get().remove(modId);
        }
    }

    public static void dispatchClientLifecycleEvents(String modId) {
        if (modId == null || DISPATCHED_CLIENT.contains(modId) || !ACTIVE_CLIENT_DISPATCH_CHAIN.get().add(modId)) {
            return;
        }
        try {
            ModContainer self = MOD_CONTAINERS.get(modId);
            for (net.fabricmc.loader.api.metadata.ModDependency dep : safeDependencies(self)) {
                if (dep.getKind() == net.fabricmc.loader.api.metadata.ModDependency.Kind.DEPENDS) {
                    String depId = dep.getModId();
                    if (INITIALIZED_MOD_IDS.contains(depId) || ENTRYPOINT_TARGETS.containsKey(depId)) {
                        dispatchClientLifecycleEvents(depId);
                    }
                }
            }
            if (!DISPATCHED_CLIENT.add(modId)) {
                return;
            }
            LegacyEventBusBridge modBus = LegacyEventBusBridge.getOrCreateModBus(modId);
            Set<Class<?>> modClasses = ENTRYPOINT_CLASSES.get(modId);
            if (modClasses != null) {
                for (Class<?> modClass : modClasses) {
                    io.github.mcbridge.shim.external.LegacyExternalLibsBridge.BeanContext.bootstrapClientModBusComponents(modClass, modBus);
                }
            }
            registerAnnotatedSubscribers(self, modId, modBus, true);
            modBus.post(new LegacyLifecycleEventsBridge.FMLClientSetupEvent());
            modBus.post(new LegacyClientEventsBridge.RegisterClientExtensionsEvent());
            modBus.post(new LegacyClientEventsBridge.EntityRenderersEvent.RegisterLayerDefinitions());
            modBus.post(new LegacyClientEventsBridge.EntityRenderersEvent.RegisterRenderers());
            io.github.mcbridge.shim.mc.LegacyClientShims.scheduleAddLayers(
                    () -> modBus.post(new LegacyClientEventsBridge.EntityRenderersEvent.AddLayers())
            );
            modBus.post(new LegacyClientEventsBridge.RegisterKeyMappingsEvent());
            modBus.post(new LegacyClientEventsBridge.RegisterColorHandlersEvent.Block());
            modBus.post(new LegacyClientEventsBridge.RegisterColorHandlersEvent.Item());
            modBus.post(new LegacyClientEventsBridge.RegisterColorHandlersEvent.ItemTintSources());
            modBus.post(new LegacyClientEventsBridge.RegisterBlockStateModels());
            modBus.post(new LegacyClientEventsBridge.RegisterItemModelsEvent());
            modBus.post(new LegacyClientEventsBridge.RegisterConditionalItemModelPropertyEvent());
            modBus.post(new LegacyClientEventsBridge.RegisterRangeSelectItemModelPropertyEvent());
            modBus.post(new LegacyClientEventsBridge.RegisterSelectItemModelPropertyEvent());
            modBus.post(new LegacyClientEventsBridge.RegisterSpecialModelRendererEvent());
            modBus.post(new LegacyClientEventsBridge.ModelEvent.RegisterStandalone());
            modBus.post(new LegacyClientEventsBridge.RegisterMenuScreensEvent());
            modBus.post(new LegacyClientEventsBridge.RegisterParticleProvidersEvent());
            modBus.post(new LegacyClientEventsBridge.RegisterClientTooltipComponentFactoriesEvent());
            modBus.post(new LegacyClientEventsBridge.RegisterGuiLayersEvent());
            modBus.post(new LegacyClientEventsBridge.RegisterItemDecorationsEvent());
        } catch (NoClassDefFoundError | ExceptionInInitializerError ignored) {
        } finally {
            ACTIVE_CLIENT_DISPATCH_CHAIN.get().remove(modId);
        }
    }

    public static void dispatchAllCommonLifecycleEvents() {
        Set<String> candidateIds = new java.util.LinkedHashSet<>(MOD_CONTAINERS.keySet());
        candidateIds.addAll(INITIALIZED_MOD_IDS);
        List<String> orderedIds = dependencyOrderedModIds(candidateIds);

        // Phase 0: ensure all @Mod entrypoints across every bridged mod are constructed first
        // so cross-mod event sinks (e.g. FaunaEngine + BookOfDragons) are populated before events fire.
        for (String modId : orderedIds) {
            ModContainer self = MOD_CONTAINERS.get(modId);
            List<String> targets = ENTRYPOINT_TARGETS.get(modId);
            if (self != null && targets != null) {
                for (String target : targets) {
                    try {
                        instantiateEntrypoint(self, target);
                    } catch (Throwable t) {
                        org.slf4j.LoggerFactory.getLogger("mc_bridge/Lifecycle").warn(
                                "Failed constructing @Mod entrypoint {} for {}: {}",
                                target, modId, t.toString()
                        );
                    }
                }
            }
        }

        List<String> toDispatch = new java.util.ArrayList<>();
        for (String modId : orderedIds) {
            if (DISPATCHED_COMMON.add(modId)) {
                toDispatch.add(modId);
            }
        }

        if (!toDispatch.isEmpty()) {
            // Phase 1: BeanContext & annotated mod/game EventBus subscribers across all mods
            for (String modId : toDispatch) {
                ModContainer self = MOD_CONTAINERS.get(modId);
                LegacyEventBusBridge modBus = LegacyEventBusBridge.getOrCreateModBus(modId);
                Set<Class<?>> modClasses = ENTRYPOINT_CLASSES.get(modId);
                if (modClasses != null) {
                    for (Class<?> modClass : modClasses) {
                        io.github.mcbridge.shim.external.LegacyExternalLibsBridge.BeanContext.bootstrapModBusComponents(modClass, modBus);
                    }
                }
                registerAnnotatedSubscribers(self, modId, modBus, false);
            }

            // Phase 2..N: lockstep mod-bus lifecycle phases across all bridged mods
            for (String modId : toDispatch) {
                ModContainer self = MOD_CONTAINERS.get(modId);
                LegacyEventBusBridge modBus = LegacyEventBusBridge.getOrCreateModBus(modId);
                modBus.post(new LegacyModBusEventsBridge.FMLConstructModEvent(new LegacyModContainerBridge(self, modBus)));
            }
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.NewRegistryEvent::new);
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.DataPackRegistryEvent.NewRegistry::new);
            CommonRegistriesHolder.postRegisterEvents(toDispatch);
            LegacyDeferredRegisterBridge.DeferredRegister.ensureBuiltinDataComponentsBound();
            for (String modId : toDispatch) {
                LegacyDeferredRegisterBridge.DeferredRegister.flushPending(LegacyEventBusBridge.getOrCreateModBus(modId));
            }
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.CreativeModeTabEvent.Register::new);
            LegacyDeferredRegisterBridge.DeferredRegister.ensureBuiltinDataComponentsBound();
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.EntityAttributeCreationEvent::new);
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.EntityAttributeModificationEvent::new);
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.BlockEntityTypeAddBlocksEvent::new);
            LegacyDeferredRegisterBridge.DeferredRegister.ensureBuiltinDataComponentsBound();
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.DefaultDataComponentsBoundEvent::new);
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.RegisterSpawnPlacementsEvent::new);
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.RegisterCapabilitiesEvent::new);
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.RegisterDataMapTypesEvent::new);
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.RegisterBrewingRecipesEvent::new);
            postCommonToAll(toDispatch, LegacyLifecycleEventsBridge.FMLCommonSetupEvent::new);
            postCommonToAll(toDispatch, LegacyModBusEventsBridge.RegisterPayloadHandlersEvent::new);
            postCommonToAll(toDispatch, LegacyLifecycleEventsBridge.InterModEnqueueEvent::new);
            postCommonToAll(toDispatch, LegacyLifecycleEventsBridge.InterModProcessEvent::new);
            postCommonToAll(toDispatch, LegacyLifecycleEventsBridge.FMLLoadCompleteEvent::new);
        }

        dispatchedAllCommon = true;
        io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.syncFactionsToFactionApi();
        LegacyEventBusBridge.GLOBAL_BUS.post(new LegacyGameplayEventsBridge.AddReloadListenerEvent());
        LegacyEventBusBridge.GLOBAL_BUS.post(new LegacyGameplayEventsBridge.AddServerReloadListenersEvent());
    }

    public static void dispatchAllClientLifecycleEvents() {
        try {
            if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) {
                return;
            }
        } catch (Throwable ignored) {
            // Outside full FabricLoader harness, honor explicit client dispatch calls safely.
        }
        Set<String> candidateIds = new java.util.LinkedHashSet<>(MOD_CONTAINERS.keySet());
        candidateIds.addAll(INITIALIZED_MOD_IDS);
        List<String> orderedIds = dependencyOrderedModIds(candidateIds);
        List<String> toDispatch = new java.util.ArrayList<>();
        for (String modId : orderedIds) {
            if (DISPATCHED_CLIENT.add(modId)) {
                toDispatch.add(modId);
            }
        }
        if (toDispatch.isEmpty()) {
            return;
        }
        for (String modId : toDispatch) {
            ModContainer self = MOD_CONTAINERS.get(modId);
            LegacyEventBusBridge modBus = LegacyEventBusBridge.getOrCreateModBus(modId);
            Set<Class<?>> modClasses = ENTRYPOINT_CLASSES.get(modId);
            if (modClasses != null) {
                for (Class<?> modClass : modClasses) {
                    io.github.mcbridge.shim.external.LegacyExternalLibsBridge.BeanContext.bootstrapClientModBusComponents(modClass, modBus);
                }
            }
            registerAnnotatedSubscribers(self, modId, modBus, true);
        }
        postClientToAll(toDispatch, LegacyLifecycleEventsBridge.FMLClientSetupEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterClientReloadListenersEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.AddClientReloadListenersEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterClientExtensionsEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.EntityRenderersEvent.RegisterLayerDefinitions::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.EntityRenderersEvent.RegisterRenderers::new);
        io.github.mcbridge.shim.mc.LegacyClientShims.scheduleAddLayers(
                () -> postClientToAll(toDispatch, LegacyClientEventsBridge.EntityRenderersEvent.AddLayers::new)
        );
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterKeyMappingsEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterColorHandlersEvent.Block::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterColorHandlersEvent.Item::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterColorHandlersEvent.ItemTintSources::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterBlockStateModels::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterItemModelsEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterConditionalItemModelPropertyEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterRangeSelectItemModelPropertyEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterSelectItemModelPropertyEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterSpecialModelRendererEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.ModelEvent.RegisterStandalone::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterMenuScreensEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterParticleProvidersEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterDimensionSpecialEffectsEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterClientTooltipComponentFactoriesEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterGuiLayersEvent::new);
        postClientToAll(toDispatch, LegacyClientEventsBridge.RegisterItemDecorationsEvent::new);
    }

    private static void postCommonToAll(List<String> modIds, java.util.function.Supplier<LegacyModBusEventsBridge.Event> eventFactory) {
        for (String modId : modIds) {
            LegacyEventBusBridge.getOrCreateModBus(modId).post(eventFactory.get());
        }
    }

    private static void postClientToAll(List<String> modIds, java.util.function.Supplier<LegacyModBusEventsBridge.Event> eventFactory) {
        for (String modId : modIds) {
            try {
                LegacyEventBusBridge.getOrCreateModBus(modId).post(eventFactory.get());
            } catch (NoClassDefFoundError | ExceptionInInitializerError ignored) {
            }
        }
    }

    private static List<String> dependencyOrderedModIds(java.util.Collection<String> rawIds) {
        List<String> ordered = new java.util.ArrayList<>(rawIds.size());
        Set<String> allowed = new java.util.LinkedHashSet<>(rawIds);
        Set<String> visiting = new java.util.HashSet<>();
        Set<String> visited = new java.util.HashSet<>();
        for (String modId : allowed) {
            visitModDependencyOrder(modId, allowed, visiting, visited, ordered);
        }
        return ordered;
    }

    private static void visitModDependencyOrder(
            String modId,
            Set<String> allowed,
            Set<String> visiting,
            Set<String> visited,
            List<String> ordered
    ) {
        if (modId == null || visited.contains(modId) || !visiting.add(modId)) {
            return;
        }
        ModContainer self = MOD_CONTAINERS.get(modId);
        for (net.fabricmc.loader.api.metadata.ModDependency dep : safeDependencies(self)) {
            if (dep.getKind() == net.fabricmc.loader.api.metadata.ModDependency.Kind.DEPENDS) {
                String depId = dep.getModId();
                if (allowed.contains(depId)) {
                    visitModDependencyOrder(depId, allowed, visiting, visited, ordered);
                }
            }
        }
        visiting.remove(modId);
        visited.add(modId);
        ordered.add(modId);
    }

    private static Object createInstance(ModContainer container, String modId, String className) {
        LegacyFmlModLoadingContext prev = LegacyFmlModLoadingContext.enter(container);
        try {
            LegacyFmlModLoadingContext ctx = LegacyFmlModLoadingContext.get();
            Class<?> modClass = Class.forName(className);
            ENTRYPOINT_CLASSES.computeIfAbsent(modId, _ -> ConcurrentHashMap.newKeySet()).add(modClass);
            for (Constructor<?> ctor : modClass.getDeclaredConstructors()) {
                Object[] resolvedArgs = matchArguments(ctor.getParameterTypes(), ctx);
                if (resolvedArgs != null) {
                    ctor.setAccessible(true);
                    return ctor.newInstance(resolvedArgs);
                }
            }
            throw new IllegalStateException("No compatible constructor found on bridged @Mod class " + className + " (" + modId + ")");
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Failed to initialize bridged Forge/NeoForge entrypoint " + className + " for " + modId, e);
        } finally {
            LegacyFmlModLoadingContext.exit(prev);
        }
    }

    private static void registerAnnotatedSubscribers(
            ModContainer container,
            String modId,
            LegacyEventBusBridge modBus,
            boolean clientSide
    ) {
        if (container == null || container.getMetadata() == null) {
            return;
        }
        net.fabricmc.loader.api.metadata.CustomValue mcBridge = container.getMetadata().getCustomValue("mc_bridge");
        if (mcBridge == null || mcBridge.getType() != net.fabricmc.loader.api.metadata.CustomValue.CvType.OBJECT) {
            return;
        }
        net.fabricmc.loader.api.metadata.CustomValue subsVal = mcBridge.getAsObject().get("eventBusSubscribers");
        if (subsVal == null || subsVal.getType() != net.fabricmc.loader.api.metadata.CustomValue.CvType.ARRAY) {
            return;
        }
        boolean isDedicatedServer = false;
        try {
            isDedicatedServer = FabricLoader.getInstance().getEnvironmentType() == EnvType.SERVER;
        } catch (Throwable ignored) {
        }
        ClassLoader cl = BridgeNeoForgeLifecycle.class.getClassLoader();
        for (net.fabricmc.loader.api.metadata.CustomValue item : subsVal.getAsArray()) {
            if (item == null || item.getType() != net.fabricmc.loader.api.metadata.CustomValue.CvType.OBJECT) {
                continue;
            }
            net.fabricmc.loader.api.metadata.CustomValue.CvObject obj = item.getAsObject();
            String className = customString(obj, "class", null);
            if (className == null || className.isBlank()) {
                continue;
            }
            String bus = customString(obj, "bus", "AUTO");
            String side = customString(obj, "side", "BOTH");
            if (clientSide) {
                if (!"CLIENT".equals(side)) {
                    continue;
                }
            } else {
                if (!"BOTH".equals(side) && !("SERVER".equals(side) && isDedicatedServer)) {
                    continue;
                }
            }
            try {
                Class<?> cls = Class.forName(className, false, cl);
                if ("MOD".equals(bus)) {
                    modBus.register(cls);
                } else if ("GAME".equals(bus)) {
                    LegacyEventBusBridge.GLOBAL_BUS.register(cls);
                } else {
                    LegacyEventBusBridge.registerAutoRouted(cls, modBus, LegacyEventBusBridge.GLOBAL_BUS);
                }
            } catch (Throwable t) {
                org.slf4j.LoggerFactory.getLogger("mc_bridge/Lifecycle").warn(
                        "Failed to register @EventBusSubscriber {} for {}: {}",
                        className, modId, t.toString()
                );
            }
        }
    }

    private static String customString(
            net.fabricmc.loader.api.metadata.CustomValue.CvObject obj,
            String key,
            String fallback
    ) {
        net.fabricmc.loader.api.metadata.CustomValue val = obj.get(key);
        if (val != null && val.getType() == net.fabricmc.loader.api.metadata.CustomValue.CvType.STRING) {
            return val.getAsString();
        }
        return fallback;
    }

    private static Object[] matchArguments(Class<?>[] paramTypes, LegacyFmlModLoadingContext ctx) {
        Object[] args = new Object[paramTypes.length];
        for (int i = 0; i < paramTypes.length; i++) {
            Class<?> p = paramTypes[i];
            if (p == LegacyEventBusBridge.class) {
                args[i] = ctx.getModEventBus();
            } else if (p == LegacyModContainerBridge.class || p == ModContainer.class) {
                args[i] = p == ModContainer.class ? ctx.getActiveContainer().fabricContainer() : ctx.getActiveContainer();
            } else if (p == LegacyDistBridge.class) {
                args[i] = LegacyDistBridge.current();
            } else {
                return null;
            }
        }
        return args;
    }
}
