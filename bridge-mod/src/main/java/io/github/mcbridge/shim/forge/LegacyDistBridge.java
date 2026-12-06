package io.github.mcbridge.shim.forge;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;

/** Runtime stand-in for Forge/NeoForge {@code Dist} mapped onto Fabric {@link EnvType}. */
public enum LegacyDistBridge {
    CLIENT,
    DEDICATED_SERVER;

    public static LegacyDistBridge current() {
        try {
            return FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT
                    ? CLIENT
                    : DEDICATED_SERVER;
        } catch (Throwable ignored) {
            return CLIENT;
        }
    }

    public boolean isClient() {
        return this == CLIENT;
    }

    public boolean isDedicatedServer() {
        return this == DEDICATED_SERVER;
    }
}
