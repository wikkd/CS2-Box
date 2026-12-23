package com.csbox.livebridge.universal.bootstrap.v26_1_2;

import com.csbox.livebridge.universal.core.BridgeCore;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/**
 * NeoForge bootstrap for MC [26.1.2,26.2) — mirrors the platform csgobox
 * entrypoint shape (an @Mod class with an IEventBus constructor). The bridge
 * HTTP server only starts on a physical client; on a dedicated server the
 * constructor returns immediately.
 */
@Mod("csbox_livebridge")
public final class BridgeBootstrap {

    public BridgeBootstrap(IEventBus modEventBus) {
        if (!BridgeCore.isClientSide()) {
            return;
        }
        BridgeCore.start("v26_1_2", "neoforge");
    }
}
