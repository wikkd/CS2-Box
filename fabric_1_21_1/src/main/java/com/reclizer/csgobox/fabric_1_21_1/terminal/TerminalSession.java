package com.reclizer.csgobox.fabric_1_21_1.terminal;

import java.util.LinkedHashMap;
import java.util.Map;

import com.reclizer.csgobox.mcshared.terminal.TerminalRoundData;
import com.reclizer.csgobox.mcshared.terminal.TerminalSessionCore;
import com.reclizer.csgobox.terminal.NegotiationModel;
import com.reclizer.csgobox.fabric_1_21_1.box.BoxDefinition;
import com.reclizer.csgobox.fabric_1_21_1.packet.PacketTerminalState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Platform facade over the shared {@link TerminalSessionCore} (2026-11-29
 * terminal-logic sink): converts the era id type (ResourceLocation) to the core's
 * String box id and decomposes the platform {@link PacketTerminalState}
 * snapshot for restoration. All sampling/negotiation logic lives in the
 * core, shared byte-identical by all eight platforms via mcshared.
 */
public final class TerminalSession {

    private final TerminalSessionCore core;
    private final ResourceLocation boxId;

    TerminalSession(TerminalSessionCore core, ResourceLocation boxId) {
        this.core = core;
        this.boxId = boxId;
    }

    private static TerminalSession wrap(TerminalSessionCore core) {
        return core == null ? null : new TerminalSession(core, ResourceLocation.parse(core.boxId()));
    }

    /** Shared-core handle for the manager facade (same package). */
    TerminalSessionCore core() {
        return core;
    }

    /**
     * Sample a fresh negotiation for the box: rounds 1..5 + the slot item.
     * {@code nowMs} is the WORLD clock (game ticks × 50) — the countdown
     * deadline lives on the world clock so it expires only while the world
     * runs (see {@link NegotiationModel#start(long)}).
     */
    public static TerminalSession create(String playerUuid, String uid, ResourceLocation boxId, BoxDefinition def,
                                         long nowMs) {
        return wrap(TerminalSessionCore.create(playerUuid, uid, boxId.toString(), def, nowMs));
    }

    /**
     * Rebuild a session from a persisted state snapshot (see
     * {@link TerminalStateStore}); the owner may be offline. The box
     * definition is only needed for sampling, so a restored session reuses the
     * saved offers/items and resumes its countdown where it left off.
     */
    public static TerminalSession fromState(String playerUuid, PacketTerminalState state, long nowMs) {
        Map<Integer, TerminalRoundData> restored = new LinkedHashMap<>();
        for (PacketTerminalState.RoundItem ri : state.rounds()) {
            if (ri.round() >= 1 && ri.round() <= NegotiationModel.BONUS_ROUND) {
                restored.put(ri.round(), new TerminalRoundData(ri.round(), ri.offer(), ri.item(), ri.grade(), ri.price()));
            }
        }
        return wrap(TerminalSessionCore.fromSnapshot(playerUuid, state.terminalUid(), state.boxId(),
                restored, state.status(), state.round(), state.generation(), state.cap(),
                state.countdownDeadlineMs(), state.pending(), state.history(), state.sessionItem(), nowMs));
    }

    public String playerUuid() {
        return core.playerUuid();
    }

    /** Unique id of the terminal item this negotiation is locked to. */
    public String uid() {
        return core.uid();
    }

    public ResourceLocation boxId() {
        return boxId;
    }

    public NegotiationModel model() {
        return core.model();
    }

    public Map<Integer, TerminalRoundData> rounds() {
        return core.rounds();
    }

    public ItemStack sessionItem() {
        return core.sessionItem();
    }

    /** CLOSED (bought) or FAILED (five rejects) — the lock is released. */
    public boolean isFinished() {
        return core.isFinished();
    }
}
