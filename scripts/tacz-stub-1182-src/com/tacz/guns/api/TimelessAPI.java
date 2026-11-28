package com.tacz.guns.api;

import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.resource.index.CommonGunIndex;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * COMPILE-ONLY API STUB for the forge_1_18_2 module (built by the
 * Gradle taczStubJar task in forge_1_18_2/build.gradle and wired onto
 * its compileJava classpath). The real TACZ 1.18.2 production jar is
 * SRG-mapped and cannot sit on a Mojang-mapped dev classpath, so the module
 * compiles against these signature stubs instead; at runtime the real mod
 * provides the classes (everything is behind ModList.isLoaded("tacz")).
 * Signatures verified against TACZ's 1.18.2 branch source. Bodies never run.
 *
 * <p>Carries only the entry points the module actually calls
 * (2026-11-29 cleanup: dropped the never-called bulk/ammo/attachment
 * lookups and their orphan index stubs).</p>
 */
public final class TimelessAPI {
    public TimelessAPI() {
    }

    public static Optional<GunDisplayInstance> getGunDisplay(ItemStack stack) {
        return Optional.empty();
    }

    public static Optional<CommonGunIndex> getCommonGunIndex(ResourceLocation id) {
        return Optional.empty();
    }
}
