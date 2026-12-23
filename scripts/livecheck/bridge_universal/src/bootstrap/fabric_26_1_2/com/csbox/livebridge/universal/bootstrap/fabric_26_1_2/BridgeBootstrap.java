package com.csbox.livebridge.universal.bootstrap.fabric_26_1_2;

import com.csbox.livebridge.universal.core.BridgeCore;
import net.fabricmc.api.ClientModInitializer;

/**
 * Fabric client entrypoint for MC ~26.1.2 (fabric.mod.json
 * entrypoints.client + environment "client", so nothing loads on a dedicated
 * server at all).
 */
public final class BridgeBootstrap implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        if (!BridgeCore.isClientSide()) {
            return;
        }
        BridgeCore.start("fabric_26_1_2", "fabric");
    }
}
