package com.reclizer.csgobox.mcshared.box;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.util.ArrayList;
import java.util.List;

/**
 * Auto-derived identity keys of the running save / server — what the
 * {@code "scope"} field of box and price configs is matched against (the
 * holder is {@code ServerIdentity} in common). Most stable first, so the
 * first one — the key a server's configs are tagged with when handed to
 * joining players — is the same after every restart:
 * <ol>
 *   <li>the world folder name ({@code level-name} on a dedicated server);</li>
 *   <li>for a single-player save, its display name on top.</li>
 * </ol>
 * Nothing here may keep a server from starting: a key that cannot be derived
 * is simply missing.
 *
 * <p>Lives in mcshared (2026-12-13 sink): byte-identical copies existed in all
 * nine platforms and the API surface used here ({@code getWorldPath},
 * {@code LevelResource.ROOT}, {@code isSingleplayer}, {@code getWorldData})
 * is stable from 1.18.2 through 26.2.</p>
 */
public final class WorldIdentity {

    private WorldIdentity() {
    }

    public static List<String> of(MinecraftServer server) {
        List<String> keys = new ArrayList<>();
        if (server == null) {
            return keys;
        }
        try {
            // LevelResource.ROOT is ".", so getWorldPath(ROOT) ends in a "."
            // name element ("run/world/."): normalize first, else the folder
            // name would come out as "." and match nothing.
            java.nio.file.Path dir = server.getWorldPath(LevelResource.ROOT).normalize();
            if (dir.getFileName() == null && dir.getParent() != null) {
                dir = dir.getParent();
            }
            keys.add(dir.getFileName().toString());
        } catch (RuntimeException e) {
            // no folder name: one key fewer
        }
        try {
            if (server.isSingleplayer()) {
                keys.add(server.getWorldData().getLevelName());
            }
        } catch (RuntimeException e) {
            // no display name: one key fewer
        }
        return keys;
    }
}
