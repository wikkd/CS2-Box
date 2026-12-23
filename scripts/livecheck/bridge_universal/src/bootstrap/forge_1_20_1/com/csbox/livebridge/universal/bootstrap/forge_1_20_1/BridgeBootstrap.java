package com.csbox.livebridge.universal.bootstrap.forge_1_20_1;

import com.csbox.livebridge.universal.core.BridgeCore;
import net.minecraftforge.fml.common.Mod;

/**
 * Forge bootstrap for MC [1.20.1,1.20.2) — mirrors the platform csgobox
 * entrypoint shape (an @Mod class with a no-arg constructor).
 */
@Mod("csbox_livebridge")
public final class BridgeBootstrap {

    public BridgeBootstrap() {
        if (!BridgeCore.isClientSide()) {
            return;
        }
        BridgeCore.start("forge_1_20_1", "forge");
    }
}
