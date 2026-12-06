package io.github.mcbridge.shim.forge;

import net.fabricmc.loader.api.ModContainer;

/** Runtime bridge representing a Forge/NeoForge {@code ModContainer} backed by Fabric. */
public final class LegacyModContainerBridge {

    private final ModContainer delegate;
    private final LegacyEventBusBridge eventBus;

    public LegacyModContainerBridge(ModContainer delegate, LegacyEventBusBridge eventBus) {
        this.delegate = delegate;
        this.eventBus = eventBus;
    }

    public String getModId() {
        return delegate != null ? delegate.getMetadata().getId() : "unknown";
    }

    public LegacyCapabilitiesAndRegistryBridge.IModInfo getModInfo() {
        String ver = "1.0.0";
        if (delegate != null && delegate.getMetadata().getVersion() != null) {
            ver = delegate.getMetadata().getVersion().getFriendlyString();
        }
        return new LegacyCapabilitiesAndRegistryBridge.ModInfo(getModId(), ver);
    }

    public String getNamespace() {
        return getModId();
    }

    public LegacyEventBusBridge getEventBus() {
        return eventBus;
    }

    public ModContainer fabricContainer() {
        return delegate;
    }

    public void registerConfig(LegacyConfigBridge.ModConfigType type, LegacyConfigBridge.IConfigSpec spec) {
        registerConfig(type, spec, null);
    }

    public void registerConfig(LegacyConfigBridge.ModConfigType type, LegacyConfigBridge.IConfigSpec spec, String fileName) {
        if (spec != null && eventBus != null) {
            LegacyConfigBridge.ModConfig cfg = new LegacyConfigBridge.ModConfig(type, spec, getModId(), fileName);
            eventBus.post(new LegacyConfigBridge.ModConfigEvent.Loading(cfg));
        }
    }

    public void registerExtensionPoint(Class<?> point, LegacyLifecycleEventsBridge.IExtensionPoint extension) {
        // Registered extension point stored/no-op on Fabric host.
    }

    public void registerExtensionPoint(Class<?> point, LegacyClientExtensionsAndGuiBridge.IConfigScreenFactory factory) {
        // Safe no-op stub for NeoForge IConfigScreenFactory extension point.
    }

    public void registerExtensionPoint(Class<?> point, java.util.function.Supplier<?> extension) {
        // Safe no-op stub for client config screens / display tests.
    }
}
