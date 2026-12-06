package io.github.mcbridge.shim.forge;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Combines Forge/NeoForge {@code FMLJavaModLoadingContext} and {@code ModLoadingContext}
 * entrypoints so 1.16.5–26.2 mod constructors can resolve their active mod bus and container.
 */
public final class LegacyFmlModLoadingContext {

    private static final ThreadLocal<LegacyFmlModLoadingContext> CURRENT = new ThreadLocal<>();

    private final String modId;
    private final LegacyEventBusBridge modEventBus;
    private final LegacyModContainerBridge activeContainer;

    public LegacyFmlModLoadingContext(ModContainer container) {
        this.modId = container != null ? container.getMetadata().getId() : "unknown";
        this.modEventBus = LegacyEventBusBridge.getOrCreateModBus(this.modId);
        this.activeContainer = new LegacyModContainerBridge(container, this.modEventBus);
    }

    public static LegacyFmlModLoadingContext get() {
        LegacyFmlModLoadingContext ctx = CURRENT.get();
        if (ctx != null) {
            return ctx;
        }
        return new LegacyFmlModLoadingContext(null);
    }

    static LegacyFmlModLoadingContext enter(ModContainer container) {
        LegacyFmlModLoadingContext prev = CURRENT.get();
        CURRENT.set(new LegacyFmlModLoadingContext(container));
        return prev;
    }

    static void exit(LegacyFmlModLoadingContext prev) {
        if (prev == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(prev);
        }
    }

    public LegacyEventBusBridge getModEventBus() {
        return modEventBus;
    }

    public LegacyModContainerBridge getActiveContainer() {
        return activeContainer;
    }

    public String getActiveNamespace() {
        return modId;
    }

    public void registerConfig(LegacyConfigBridge.ModConfigType type, LegacyConfigBridge.IConfigSpec spec) {
        activeContainer.registerConfig(type, spec);
    }

    public void registerConfig(LegacyConfigBridge.ModConfigType type, LegacyConfigBridge.IConfigSpec spec, String fileName) {
        activeContainer.registerConfig(type, spec, fileName);
    }

    public void registerConfig(Object type, Object spec) {
        // Safe no-op stub when ForgeConfigSpec is absent or not bound yet.
    }

    public void registerConfig(Object type, Object spec, String fileName) {
        // Safe no-op stub.
    }

    public void registerExtensionPoint(Class<?> point, LegacyLifecycleEventsBridge.IExtensionPoint extension) {
        activeContainer.registerExtensionPoint(point, extension);
    }

    public void registerExtensionPoint(Class<?> point, java.util.function.Supplier<?> extension) {
        activeContainer.registerExtensionPoint(point, extension);
    }

    /** Runtime stand-in for Forge {@code MinecraftForge} and NeoForge {@code NeoForge} singletons. */
    public static final class GlobalHooks {
        public static final LegacyEventBusBridge EVENT_BUS = LegacyEventBusBridge.GLOBAL_BUS;

        private GlobalHooks() {}
    }

    /** Runtime stand-in for Forge/NeoForge {@code FMLEnvironment} / {@code FMLLoader}. */
    public static final class FmlEnv {
        public static final LegacyDistBridge dist = LegacyDistBridge.current();
        public static final boolean production = isProduction();
        private static final FmlEnv INSTANCE = new FmlEnv();

        private FmlEnv() {}

        public static FmlEnv getCurrent() {
            return INSTANCE;
        }

        public static LegacyDistBridge getDist() {
            return LegacyDistBridge.current();
        }

        public static boolean isProduction() {
            try {
                return !FabricLoader.getInstance().isDevelopmentEnvironment();
            } catch (Throwable ignored) {
                return true;
            }
        }

        public static Path getGamePath() {
            return FabricLoader.getInstance().getGameDir();
        }

        public static Path getConfigDir() {
            return FabricLoader.getInstance().getConfigDir();
        }
    }

    /** Runtime stand-in for Forge/NeoForge {@code ModList} backed by FabricLoader. */
    public static final class ModListBridge {
        private static final ModListBridge INSTANCE = new ModListBridge();

        private ModListBridge() {}

        public static ModListBridge get() {
            return INSTANCE;
        }

        public boolean isLoaded(String modId) {
            if (modId == null) {
                return false;
            }
            try {
                if (FabricLoader.getInstance().isModLoaded(modId)) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
            return BridgeNeoForgeLifecycle.initializedModIds().contains(modId)
                    || (CURRENT.get() != null && modId.equals(CURRENT.get().modId));
        }

        public int size() {
            try {
                return FabricLoader.getInstance().getAllMods().size();
            } catch (Throwable ignored) {
                return BridgeNeoForgeLifecycle.initializedModIds().size();
            }
        }

        public LegacyCapabilitiesAndRegistryBridge.IModFileInfo getModFileById(String modId) {
            return new LegacyCapabilitiesAndRegistryBridge.ModFileInfo();
        }

        public Optional<LegacyModContainerBridge> getModContainerById(String modId) {
            if (modId == null) {
                return Optional.empty();
            }
            try {
                Optional<ModContainer> found = FabricLoader.getInstance().getModContainer(modId);
                if (found.isPresent()) {
                    return Optional.of(new LegacyModContainerBridge(found.get(), LegacyEventBusBridge.getOrCreateModBus(modId)));
                }
            } catch (Throwable ignored) {
            }
            if (BridgeNeoForgeLifecycle.initializedModIds().contains(modId)
                    || (CURRENT.get() != null && modId.equals(CURRENT.get().modId))) {
                return Optional.of(new LegacyModContainerBridge(null, LegacyEventBusBridge.getOrCreateModBus(modId)));
            }
            return Optional.empty();
        }

        public java.util.List<LegacyModContainerBridge> getSortedMods() {
            java.util.List<LegacyModContainerBridge> out = new java.util.ArrayList<>();
            try {
                for (ModContainer c : FabricLoader.getInstance().getAllMods()) {
                    if (c != null && c.getMetadata() != null) {
                        out.add(new LegacyModContainerBridge(c, LegacyEventBusBridge.getOrCreateModBus(c.getMetadata().getId())));
                    }
                }
            } catch (Throwable ignored) {
            }
            return out;
        }
    }
}
