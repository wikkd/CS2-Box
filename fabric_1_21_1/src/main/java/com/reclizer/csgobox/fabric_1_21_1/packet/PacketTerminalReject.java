package com.reclizer.csgobox.fabric_1_21_1.packet;

import com.reclizer.csgobox.mcshared.util.WorldClock;
import com.reclizer.csgobox.fabric_1_21_1.CsgoBox;
import com.reclizer.csgobox.fabric_1_21_1.advancement.TerminalBrokeTrigger;
import com.reclizer.csgobox.fabric_1_21_1.item.ItemCsgoBox;
import com.reclizer.csgobox.fabric_1_21_1.item.ItemTerminal;
import com.reclizer.csgobox.terminal.NegotiationModel;
import com.reclizer.csgobox.fabric_1_21_1.terminal.TerminalSession;
import com.reclizer.csgobox.fabric_1_21_1.terminal.TerminalSessionManager;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import com.reclizer.csgobox.fabric_1_21_1.net.FabricPayloadContext;

/**
 * Client-to-server: the player rejected the current offer. Fire-and-forget —
 * the server commits the advance (next round, or FAILED on round 5) into the
 * locked session; the client's busy animation runs locally and needs no reply.
 */
public record PacketTerminalReject(int round) implements CustomPacketPayload {

    public static final Type<PacketTerminalReject> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CsgoBox.MODID, "terminal_reject"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PacketTerminalReject> STREAM_CODEC = StreamCodec.of(
            PacketTerminalReject::write,
            PacketTerminalReject::read
    );

    private static void write(RegistryFriendlyByteBuf buf, PacketTerminalReject packet) {
        buf.writeVarInt(packet.round);
    }

    private static PacketTerminalReject read(RegistryFriendlyByteBuf buf) {
        return new PacketTerminalReject(buf.readVarInt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(final PacketTerminalReject message, final FabricPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer sp)) {
                return;
            }
            // Resolve the open screen's session by its binding (item uid or
            // villager uid). A hotbar switch mid-screen can never reject a
            // different terminal than the one on screen.
            String openUid = TerminalSessionManager.openUidOf(sp.getStringUUID());
            if (openUid == null) {
                return;
            }
            boolean villagerMode = TerminalSessionManager.isVillagerUid(openUid);
            ItemStack held = sp.getMainHandItem();
            if (!villagerMode
                    && (!(held.getItem() instanceof ItemTerminal)
                        || !openUid.equals(ItemCsgoBox.getTerminalUid(held)))) {
                return;
            }
            TerminalSession session = TerminalSessionManager.getByUid(sp, openUid);
            if (session == null || session.isFinished()
                    || session.model().round() != message.round()) {
                return;
            }
            // World clock (game ticks × 50): the typing window is
            // server-authoritative — a crafted reject before the 1100ms
            // reveal elapsed (or after the countdown expired) is refused.
            long worldMs = WorldClock.now(sp.level());
            if (worldMs >= session.model().countdownDeadlineMs()
                    || worldMs - session.model().roundStartMs() < NegotiationModel.TYPING_MS) {
                return;
            }
            session.model().rejectForced(worldMs);
            if (session.model().status() == NegotiationModel.Status.FAILED) {
                // Item sessions destroy the terminal machine; villager talks own no
                // item, so only the session lock is released.
                TerminalSessionManager.removeByUid(sp.getStringUUID(), openUid);
                TerminalSessionManager.clearOpenIf(sp.getStringUUID(), openUid);
                if (!villagerMode) {
                    held.setCount(0);
                    if (CsgoBox.CONFIG.enableAchievements()) {
                        TerminalBrokeTrigger.INSTANCE.trigger(sp);
                    }
                }
                sp.sendSystemMessage(Component.translatable("csgobox.terminal.sys.broke"));
            } else {
                TerminalSessionManager.markDirty();
            }
        });
    }
}
