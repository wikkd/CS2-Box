package com.reclizer.csgobox.forge_1_18_2.packet;

import com.reclizer.csgobox.mcshared.util.WorldClock;
import com.reclizer.csgobox.forge_1_18_2.CsgoBox;
import com.reclizer.csgobox.forge_1_18_2.advancement.TerminalBrokeTrigger;
import com.reclizer.csgobox.forge_1_18_2.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_1_18_2.item.ItemTerminal;
import com.reclizer.csgobox.terminal.NegotiationModel;
import com.reclizer.csgobox.forge_1_18_2.terminal.TerminalSession;
import com.reclizer.csgobox.forge_1_18_2.terminal.TerminalSessionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class PacketTerminalReject {

    private final int round;

    public PacketTerminalReject(int round) {
        this.round = round;
    }

    public PacketTerminalReject(FriendlyByteBuf buf) {
        this.round = buf.readVarInt();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(round);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> handleServer(this, ctx.get()));
        ctx.get().setPacketHandled(true);
    }

    public static void handleServer(final PacketTerminalReject message, final NetworkEvent.Context context) {
        ServerPlayer sp = context.getSender();
        if (sp == null) {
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
                || session.model().round() != message.round) {
            return;
        }
        long worldMs = WorldClock.now(sp.level);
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
            sp.displayClientMessage(new TranslatableComponent("csgobox.terminal.sys.broke"), false);
        } else {
            TerminalSessionManager.markDirty();
        }
    }
}
