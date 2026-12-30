package com.reclizer.csgobox.forge_1_18_2.terminal;

import java.util.List;
import java.util.stream.Collectors;

import com.reclizer.csgobox.mcshared.terminal.TerminalSessionCore;
import com.reclizer.csgobox.mcshared.terminal.TerminalSessionManagerCore;
import com.reclizer.csgobox.mcshared.util.WorldClock;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import com.reclizer.csgobox.forge_1_18_2.villager.ModVillagers;
import com.reclizer.csgobox.forge_1_18_2.box.BoxDefinition;
import com.reclizer.csgobox.forge_1_18_2.box.BoxRegistry;
import com.reclizer.csgobox.forge_1_18_2.item.ItemCsgoBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.TranslatableComponent;

/**
 * Platform facade over the shared {@link TerminalSessionManagerCore}
 * (2026-11-29 terminal-logic sink): binds the era glue once — the
 * {@code ItemCsgoBox} item-NBT statics, the {@link TerminalStateStore}
 * persistence bridge, the {@link BoxRegistry} lookup, and the two
 * player-name/message calls whose shape differs per era. All lock state,
 * tick and destroy logic lives in the core, shared byte-identical by all
 * eight platforms via mcshared.
 */
public final class TerminalSessionManager {

    static {
        TerminalSessionManagerCore.bind(new TerminalSessionManagerCore.Hooks() {
            @Override
            public String boxIdOf(ItemStack terminalStack) {
                ResourceLocation id = ItemCsgoBox.getBoxId(terminalStack);
                return id == null ? null : id.toString();
            }

            @Override
            public BoxDefinition boxDefinitionOf(String boxId) {
                return BoxRegistry.get(new ResourceLocation(boxId));
            }

            @Override
            public String ensureTerminalUid(ItemStack terminalStack) {
                return ItemCsgoBox.ensureTerminalUid(terminalStack);
            }

            @Override
            public String terminalUidOf(ItemStack terminalStack) {
                return ItemCsgoBox.getTerminalUid(terminalStack);
            }

            @Override
            public void stampOwner(ItemStack terminalStack, String ownerName) {
                ItemCsgoBox.stampTerminalOwner(terminalStack, ownerName);
            }

            @Override
            public String readOwnerStamp(ItemStack terminalStack) {
                return ItemCsgoBox.getTerminalOwner(terminalStack);
            }

            @Override
            public void loadState(MinecraftServer server) {
                TerminalStateStore.load(server);
            }

            @Override
            public boolean saveState(MinecraftServer server) {
                return TerminalStateStore.save(server);
            }

            @Override
            public String playerName(ServerPlayer player) {
                return player.getName().getString();
            }

            @Override
            public void sendSystemMessage(ServerPlayer player, String translationKey) {
                player.displayClientMessage(new TranslatableComponent(translationKey), false);
            }

            @Override
            public long worldNowMs(ServerPlayer player) {
                return WorldClock.now(player.level);
            }
        });
    }

    private TerminalSessionManager() {
    }

    private static TerminalSession wrap(TerminalSessionCore core) {
        return core == null ? null : new TerminalSession(core, new ResourceLocation(core.boxId()));
    }

    /** Bind the server and reload the persisted sessions / destroyed uids. */
    public static void bindServer(MinecraftServer server) {
        TerminalSessionManagerCore.bindServer(server);
    }

    /** Drop server and all in-memory state on stop (after {@link #saveNow()}); must not outlive the world. */
    public static void unbindServer() {
        TerminalSessionManagerCore.unbindServer();
    }

    /** Active session for the player's terminal, creating one when none exists. */
    public static TerminalSession getOrCreate(ServerPlayer player, ItemStack terminalStack) {
        return wrap(TerminalSessionManagerCore.getOrCreate(player, terminalStack));
    }

    /** Active negotiation for an arms-dealer villager, or null when the target is invalid / unsellable. */
    public static TerminalSession getOrCreateVillager(ServerPlayer player, int entityId) {
        Entity entity = player.level.getEntity(entityId);
        if (!(entity instanceof Villager villager) || villager.isRemoved() || !villager.isAlive()) {
            return null;
        }
        if (player.distanceToSqr(villager) > 16.0D * 16.0D) {
            return null;
        }
        ResourceLocation boxId = ModVillagers.terminalBoxFor(villager);
        if (boxId == null) {
            return null;
        }
        return wrap(TerminalSessionManagerCore.getOrCreateVillager(
                player, villager.getUUID().toString(), boxId.toString()));
    }

    /** Uid the player's open negotiation screen is bound to, or null. */
    public static String openUidOf(String playerUuid) {
        return TerminalSessionManagerCore.openUidOf(playerUuid);
    }

    /** True when the uid belongs to a villager-initiated (non-item) session. */
    public static boolean isVillagerUid(String uid) {
        return TerminalSessionManagerCore.isVillagerUid(uid);
    }

    /** Record that the player's open terminal screen is bound to this uid. */
    public static void bindOpen(String playerUuid, String terminalUid) {
        TerminalSessionManagerCore.bindOpen(playerUuid, terminalUid);
    }

    /** Clear the player's open binding when it still points at this uid. */
    public static void clearOpenIf(String playerUuid, String terminalUid) {
        TerminalSessionManagerCore.clearOpenIf(playerUuid, terminalUid);
    }

    /** Clear the player's open binding on logout (the session itself stays). */
    public static void clearOpen(String playerUuid) {
        TerminalSessionManagerCore.clearOpen(playerUuid);
    }

    /** Gate for buy/reject/close: the open screen must be bound to this exact uid. */
    public static boolean isOpenBinding(String playerUuid, String terminalUid) {
        return TerminalSessionManagerCore.isOpenBinding(playerUuid, terminalUid);
    }

    /**
     * Display name of the owner locking this terminal, or null when the uid
     * is free. Online player first (handles renames), then the owner stamp,
     * then the raw uuid.
     */
    public static String activeOwnerName(String terminalUid, String playerUuid, ItemStack terminalStack) {
        return TerminalSessionManagerCore.activeOwnerName(terminalUid, playerUuid, terminalStack);
    }

    /** The player's session for one terminal (by uid), or null. */
    public static TerminalSession getByUid(ServerPlayer player, String terminalUid) {
        return wrap(TerminalSessionManagerCore.getByUid(player, terminalUid));
    }

    /** Drops a session immediately (buy self-destruct); the next flush persists it. */
    public static void removeByUid(String playerUuid, String terminalUid) {
        TerminalSessionManagerCore.removeByUid(playerUuid, terminalUid);
    }

    /** A session's model changed (reject / close / insufficient points) — persist on the next flush. */
    public static void markDirty() {
        TerminalSessionManagerCore.markDirty();
    }

    /**
     * True when the terminal uid already self-destructed on timeout. Consumed
     * by {@code PacketTerminalOpen} so a stored-away terminal is destroyed the
     * moment the player tries to open it again; the confirmed destruction is
     * persisted (the expired uid is cleaned up).
     */
    public static boolean consumeDestroyedUid(String uid) {
        return TerminalSessionManagerCore.consumeDestroyedUid(uid);
    }

    /** 1 Hz tick: advance countdowns, drop finished/expired sessions. */
    public static void tickSessions(MinecraftServer server, long nowMs) {
        TerminalSessionManagerCore.tickSessions(server, nowMs);
    }

    /** Live (unfinished) sessions — for the world save. */
    public static List<TerminalSession> allSessions() {
        return TerminalSessionManagerCore.allSessions().stream()
                .map(TerminalSessionManager::wrap)
                .collect(Collectors.toList());
    }

    /** Destroyed uids — for the world save. */
    public static java.util.Set<String> destroyedUids() {
        return TerminalSessionManagerCore.destroyedUids();
    }

    /** Reload a session from the world save (owner may be offline). */
    public static void restore(TerminalSession session) {
        TerminalSessionManagerCore.restore(session.core());
    }

    /** Reload one destroyed uid from the world save. */
    public static void restoreDestroyedUid(String uid) {
        TerminalSessionManagerCore.restoreDestroyedUid(uid);
    }

    /** Persist pending mutations; dirty clears only after a successful write, so a failed save is retried. */
    public static void flush() {
        TerminalSessionManagerCore.flush();
    }

    /** Force a write even when nothing changed (server stop). */
    public static void saveNow() {
        TerminalSessionManagerCore.saveNow();
    }
}
