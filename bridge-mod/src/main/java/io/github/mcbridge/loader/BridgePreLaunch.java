package io.github.mcbridge.loader;

import io.github.mcbridge.transform.BridgeCoordinator;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** Early preLaunch verification and diagnostics hook. */
public final class BridgePreLaunch implements PreLaunchEntrypoint {

    @Override
    public void onPreLaunch() {
        BridgeLanguageAdapter.bootstrapZeroRestartDiscovery();
        boolean agentActive = Boolean.getBoolean("mc_bridge.agent.active");
        int count = BridgeCoordinator.totalReportedBridgedCount();
        System.out.printf("[ErlikBridger] preLaunch active (agent=%s, bridgedMods=%d)%n", agentActive, count);
    }
}
