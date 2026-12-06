package io.github.mcbridge;

import io.github.mcbridge.shim.fabric.WorldRenderEventsBridge;
import io.github.mcbridge.shim.forge.BridgeNeoForgeLifecycle;
import io.github.mcbridge.shim.mc.LegacyClientShims;
import net.fabricmc.api.ClientModInitializer;

/** Client-only Fabric mod entrypoint installing Fabric rendering event bridges. */
public final class BridgeClientMod implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        LegacyClientShims.registerBuiltinModelExtensions();
        LegacyClientShims.registerGeckoLibReloadListener();
        WorldRenderEventsBridge.installClientForwarders();
        BridgeNeoForgeLifecycle.dispatchAllClientLifecycleEvents();
        BridgeMod.LOGGER.info("ErlikBridger 26.3 client rendering bridges installed");
    }
}
