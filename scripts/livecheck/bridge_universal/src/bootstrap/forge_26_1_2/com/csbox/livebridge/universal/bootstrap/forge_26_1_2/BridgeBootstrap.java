package com.csbox.livebridge.universal.bootstrap.forge_26_1_2;

import com.csbox.livebridge.universal.core.BridgeCore;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Forge 26.x bootstrap for MC [26.1.2,26.2) — mirrors the platform csgobox
 * entrypoint shape (an @Mod class with an FMLJavaModLoadingContext constructor).
 */
@Mod("csbox_livebridge")
public final class BridgeBootstrap {

    public BridgeBootstrap(FMLJavaModLoadingContext context) {
        if (!BridgeCore.isClientSide()) {
            return;
        }
        BridgeCore.start("forge_26_1_2", "forge");
    }
}
