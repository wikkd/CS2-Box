package com.reclizer.csgobox.mcshared.terminal;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player terminal locks keyed by {@code player-uuid:terminal-uid}:
 * each terminal owns its own negotiation. Sessions survive logout and
 * screen close; released by a completed buy, five rejects, or timeout.
 * Persisted via the platform {@code TerminalStateStore}; expired terminals
 * stay dead across restarts, live ones stay locked to their owner.
 *
 * <p>2026-11-29 terminal-logic sink: moved verbatim from the eight platform
 * {@code TerminalSessionManager} copies. The era-sensitive touchpoints are
 * injected once via {@link Hooks} — the item-NBT glue ({@code ItemCsgoBox}
 * statics), the persistence bridge ({@code TerminalStateStore}), and the
 * two player-name/message calls whose shape differs per era.</p>
 */
public final class TerminalSessionManagerCore {

    /** Platform glue, bound once by the platform facade at startup. */
    public interface Hooks {
        /** Box id stored on a terminal item stack, or null. */
        String boxIdOf(ItemStack terminalStack);

        /** Box definition view for a box id string, or null when unknown. */
        TerminalBoxView boxDefinitionOf(String boxId);

        /** Ensures the terminal's own uid exists on the stack (creating the
         *  stamp when missing); never null. */
        String ensureTerminalUid(ItemStack terminalStack);

        /** Existing terminal uid of the stack, or null. */
        String terminalUidOf(ItemStack terminalStack);

        /** Stamps the stack with the owner's display name. */
        void stampOwner(ItemStack terminalStack, String ownerName);

        /** Owner display name stamped on the stack, or null. */
        String readOwnerStamp(ItemStack terminalStack);

        /** Loads persisted sessions / destroyed uids (server start). */
        void loadState(MinecraftServer server);

        /** Persists pending mutations; true on success (clears dirty). */
        boolean saveState(MinecraftServer server);

        /** Display name of a player (era: getPlainTextName vs getName().getString()). */
        String playerName(ServerPlayer player);

        /** Era text + delivery for the destroyed-terminal notice. */
        void sendSystemMessage(ServerPlayer player, String translationKey);

        /** World clock in ms for the player's level (era: {@code level()}
         *  method on 1.20+, public {@code level} field on 1.18.2). */
        long worldNowMs(ServerPlayer player);
    }

    private static volatile Hooks HOOKS;

    /** Bound once by the platform facade (static initializer), before any
     *  packet can reach the session logic. */
    public static void bind(Hooks hooks) {
        HOOKS = hooks;
    }

    private static Hooks hooks() {
        Hooks h = HOOKS;
        if (h == null) {
            throw new IllegalStateException(
                    "TerminalSessionManagerCore: platform hooks not bound; "
                            + "the facade must call bind() in its static initializer");
        }
        return h;
    }

    private static final Map<String, TerminalSessionCore> SESSIONS = new ConcurrentHashMap<>();

    /**
     * Uids whose negotiation timed out without a deal. The terminal may
     * still exist somewhere; the next open destroys it. Ordered (FIFO) so
     * eviction at capacity drops the oldest entry first.
     */
    private static final Set<String> DESTROYED_UIDS = Collections.synchronizedSet(new LinkedHashSet<>());

    /**
     * Server-authoritative binding of the uid whose negotiation screen is
     * open per player. Buy/reject are only accepted while the main-hand uid
     * matches, so a hotbar switch mid-screen cannot operate another terminal.
     * Screen state only; never persisted.
     */
    private static final Map<String, String> OPEN_UID = new ConcurrentHashMap<>();

    private static final int DESTROYED_UID_CAP = 8192;

    /** Server bound on start; mutations flushed on the 1 Hz tick and server stop. */
    private static MinecraftServer SERVER;

    /** Persisted structure changed; flushed once per change. */
    private static boolean dirty;

    private TerminalSessionManagerCore() {
    }

    /** Bind the server and reload the persisted sessions / destroyed uids. */
    public static void bindServer(MinecraftServer server) {
        SERVER = server;
        hooks().loadState(server);
    }

    /** Drop server and all in-memory state on stop (after saving); must not outlive the world. */
    public static void unbindServer() {
        SERVER = null;
        SESSIONS.clear();
        DESTROYED_UIDS.clear();
        OPEN_UID.clear();
        dirty = false;
    }

    /** Active session for the player's terminal, creating one when none exists. */
    public static TerminalSessionCore getOrCreate(ServerPlayer player, ItemStack terminalStack) {
        Hooks h = hooks();
        String boxId = h.boxIdOf(terminalStack);
        if (boxId == null) {
            return null;
        }
        TerminalBoxView def = h.boxDefinitionOf(boxId);
        if (def == null) {
            return null;
        }
        // Sessions bind to the terminal's own uid, never to the box type.
        String uid = h.ensureTerminalUid(terminalStack);
        String key = player.getStringUUID() + ":" + uid;
        TerminalSessionCore existing = SESSIONS.get(key);
        if (existing != null && !existing.isFinished()) {
            return existing;
        }
        // Deadline in world time (game ticks × 50): expires only while the world runs.
        long worldMs = h.worldNowMs(player);
        TerminalSessionCore created = TerminalSessionCore.create(
                player.getStringUUID(), uid, boxId, def, worldMs);
        // v2.0.1: a sold-out terminal (stock exhausted) yields no session —
        // the screen shows the empty/unconfigured state. Never store null.
        if (created == null) {
            return null;
        }
        h.stampOwner(terminalStack, h.playerName(player));
        SESSIONS.put(key, created);
        dirty = true;
        return created;
    }

    /** Stable uid of a villager-initiated negotiation (no item involved). */
    public static String villagerUid(String villagerUuid) {
        return TerminalSessionCore.VILLAGER_UID_PREFIX + villagerUuid;
    }

    /** True when the uid belongs to a villager-initiated (non-item) session. */
    public static boolean isVillagerUid(String uid) {
        return TerminalSessionCore.isVillagerUid(uid);
    }

    /**
     * Active negotiation opened through an arms-dealer villager, creating
     * one when none exists. Villager sessions bind to the villager's UUID
     * uid ({@code villager:<uuid>}) and are always per-player, so two
     * players bargaining with the same villager never block each other.
     */
    public static TerminalSessionCore getOrCreateVillager(ServerPlayer player, String villagerUuid, String boxId) {
        if (villagerUuid == null || boxId == null) {
            return null;
        }
        Hooks h = hooks();
        TerminalBoxView def = h.boxDefinitionOf(boxId);
        if (def == null) {
            return null;
        }
        String uid = villagerUid(villagerUuid);
        String key = player.getStringUUID() + ":" + uid;
        TerminalSessionCore existing = SESSIONS.get(key);
        if (existing != null && !existing.isFinished()) {
            return existing;
        }
        long worldMs = h.worldNowMs(player);
        TerminalSessionCore created = TerminalSessionCore.create(
                player.getStringUUID(), uid, boxId, def, worldMs);
        if (created == null) {
            return null;
        }
        SESSIONS.put(key, created);
        dirty = true;
        return created;
    }

    /** Uid the player's open negotiation screen is currently bound to, or null. */
    public static String openUidOf(String playerUuid) {
        return OPEN_UID.get(playerUuid);
    }

    /** Record that the player's open terminal screen is bound to this uid. */
    public static void bindOpen(String playerUuid, String terminalUid) {
        if (terminalUid != null) {
            OPEN_UID.put(playerUuid, terminalUid);
        }
    }

    /** Clear the player's open binding when it still points at this uid. */
    public static void clearOpenIf(String playerUuid, String terminalUid) {
        if (terminalUid != null && terminalUid.equals(OPEN_UID.get(playerUuid))) {
            OPEN_UID.remove(playerUuid);
        }
    }

    /** Clear the player's open binding on logout (the session itself stays). */
    public static void clearOpen(String playerUuid) {
        OPEN_UID.remove(playerUuid);
    }

    /** Gate for buy/reject/close: the open screen must be bound to this exact uid. */
    public static boolean isOpenBinding(String playerUuid, String terminalUid) {
        return terminalUid != null && terminalUid.equals(OPEN_UID.get(playerUuid));
    }

    /**
     * Display name of the owner locking this terminal, or null when the uid
     * is free. Online player first (handles renames), then the owner stamp,
     * then the raw uuid.
     */
    public static String activeOwnerName(String terminalUid, String playerUuid, ItemStack terminalStack) {
        if (terminalUid == null || isVillagerUid(terminalUid)) {
            // Villager negotiations are per-player and own no item to lock.
            return null;
        }
        for (TerminalSessionCore session : SESSIONS.values()) {
            if (session.uid().equals(terminalUid)
                    && !session.playerUuid().equals(playerUuid)
                    && !session.isFinished()) {
                return resolveOwnerName(session.playerUuid(), terminalStack);
            }
        }
        return null;
    }

    /** Best-effort display name for a session owner: online player, then the item stamp, then the raw uuid. */
    private static String resolveOwnerName(String playerUuid, ItemStack terminalStack) {
        try {
            UUID id = UUID.fromString(playerUuid);
            if (SERVER != null) {
                ServerPlayer online = SERVER.getPlayerList().getPlayer(id);
                if (online != null) {
                    return hooks().playerName(online);
                }
            }
        } catch (IllegalArgumentException e) {
            // corrupted persisted uuid — fall through to the item stamp
        }
        String stamped = hooks().readOwnerStamp(terminalStack);
        return stamped != null ? stamped : playerUuid;
    }

    /** The player's session for one terminal (by uid), or null. */
    public static TerminalSessionCore getByUid(ServerPlayer player, String terminalUid) {
        if (terminalUid == null) {
            return null;
        }
        return SESSIONS.get(player.getStringUUID() + ":" + terminalUid);
    }

    /** Drops a session immediately (buy self-destruct); the next flush persists it. */
    public static void removeByUid(String playerUuid, String terminalUid) {
        if (terminalUid != null) {
            SESSIONS.remove(playerUuid + ":" + terminalUid);
            dirty = true;
        }
    }

    /** A session's model changed (reject / close / insufficient points) — persist on the next flush. */
    public static void markDirty() {
        dirty = true;
    }

    /**
     * True when the terminal uid already self-destructed on timeout. Consumed
     * by {@code PacketTerminalOpen} so a stored-away terminal is destroyed the
     * moment the player tries to open it again; the confirmed destruction is
     * persisted (the expired uid is cleaned up).
     */
    public static boolean consumeDestroyedUid(String uid) {
        boolean removed = DESTROYED_UIDS.remove(uid);
        if (removed) {
            dirty = true;
        }
        return removed;
    }

    /** 1 Hz tick: advance countdowns, drop finished/expired sessions. */
    public static void tickSessions(MinecraftServer server, long nowMs) {
        boolean removed = SESSIONS.entrySet().removeIf(entry -> {
            TerminalSessionCore session = entry.getValue();
            if (session.isFinished()) {
                return true;
            }
            if (session.model().tickServer(nowMs)) {
                destroyTerminal(server, session);
                return true;
            }
            return false;
        });
        if (removed) {
            dirty = true;
        }
        flush();
    }

    /** Timeout end: villager sessions only release the lock/UI; item sessions destroy the terminal if the owner is online, else remember the uid for the next open. */
    private static void destroyTerminal(MinecraftServer server, TerminalSessionCore session) {
        Hooks h = hooks();
        // Corrupted persisted uuid must not crash the tick.
        ServerPlayer player;
        try {
            player = server.getPlayerList().getPlayer(UUID.fromString(session.playerUuid()));
        } catch (IllegalArgumentException e) {
            player = null;
        }
        if (isVillagerUid(session.uid())) {
            // Villager talks own no item: never touch inventories or
            // DESTROYED_UIDS, just drop the session binding and tell the
            // owner the dealer walked away.
            if (player != null) {
                h.sendSystemMessage(player, "csgobox.terminal.sys.timeout");
            }
            OPEN_UID.remove(session.playerUuid(), session.uid());
            dirty = true;
            return;
        }
        if (player != null) {
            boolean destroyedAny = false;
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                ItemStack stack = player.getInventory().getItem(i);
                if (!stack.isEmpty() && session.uid().equals(h.terminalUidOf(stack))) {
                    stack.setCount(0);
                    destroyedAny = true;
                }
            }
            if (destroyedAny) {
                // Confirmed destroyed — clean the uid so the next open starts fresh.
                h.sendSystemMessage(player, "csgobox.terminal.sys.destroyed");
                DESTROYED_UIDS.remove(session.uid());
                OPEN_UID.remove(session.playerUuid());
                dirty = true;
                return;
            }
        }
        // Not confirmed — keep the uid so the next open destroys it wherever it is.
        DESTROYED_UIDS.add(session.uid());
        OPEN_UID.remove(session.playerUuid());
        if (DESTROYED_UIDS.size() > DESTROYED_UID_CAP) {
            // FIFO: the head is the oldest entry; never evict an unconfirmed uid at random.
            DESTROYED_UIDS.remove(DESTROYED_UIDS.iterator().next());
        }
        dirty = true;
    }

    // ---- persistence (platform TerminalStateStore) ----

    /** Live (unfinished) sessions — for the world save. */
    public static List<TerminalSessionCore> allSessions() {
        return SESSIONS.values().stream().filter(s -> !s.isFinished()).toList();
    }

    /** Destroyed uids — for the world save. */
    public static Set<String> destroyedUids() {
        return Set.copyOf(DESTROYED_UIDS);
    }

    /** Reload a session from the world save (owner may be offline). */
    public static void restore(TerminalSessionCore session) {
        SESSIONS.putIfAbsent(session.playerUuid() + ":" + session.uid(), session);
    }

    /** Reload one destroyed uid from the world save. */
    public static void restoreDestroyedUid(String uid) {
        if (uid != null && !uid.isEmpty()) {
            DESTROYED_UIDS.add(uid);
        }
    }

    /** Persist pending mutations; dirty clears only after a successful write, so a failed save is retried. */
    public static void flush() {
        if (dirty && SERVER != null) {
            if (hooks().saveState(SERVER)) {
                dirty = false;
            }
        }
    }

    /** Force a write even when nothing changed (server stop). */
    public static void saveNow() {
        dirty = true;
        flush();
    }
}
