package com.reclizer.csgobox.forge_1_18_2.packet;

import com.reclizer.csgobox.forge_1_18_2.CsgoBox;
import com.reclizer.csgobox.forge_1_18_2.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_1_18_2.item.ItemTerminal;
import com.reclizer.csgobox.forge_1_18_2.terminal.TerminalSession;
import com.reclizer.csgobox.forge_1_18_2.terminal.TerminalSessionManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class PacketTerminalOpen {

    private final ItemStack terminalStack;
    private final long requestId;
    private final int villagerEntityId;

    public PacketTerminalOpen(ItemStack terminalStack, long requestId) {
        this(terminalStack, requestId, 0);
    }

    public PacketTerminalOpen(ItemStack terminalStack, long requestId, int villagerEntityId) {
        this.terminalStack = terminalStack == null ? ItemStack.EMPTY : terminalStack.copy();
        this.requestId = requestId;
        this.villagerEntityId = villagerEntityId;
    }

    public PacketTerminalOpen(FriendlyByteBuf buf) {
        CompoundTag tag = buf.readNbt();
        this.terminalStack = tag == null ? ItemStack.EMPTY : ItemStack.of(tag);
        this.requestId = buf.readLong();
        this.villagerEntityId = buf.readVarInt();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeNbt(terminalStack.save(new CompoundTag()));
        buf.writeLong(requestId);
        buf.writeVarInt(villagerEntityId);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> handleServer(this, ctx.get()));
        ctx.get().setPacketHandled(true);
    }

    public ItemStack getTerminalStack() { return terminalStack; }
    public long getRequestId() { return requestId; }
    public int getVillagerEntityId() { return villagerEntityId; }

    public static void handleServer(final PacketTerminalOpen message, final NetworkEvent.Context context) {
        ServerPlayer sp = context.getSender();
        if (sp == null) {
            return;
        }
        if (message.villagerEntityId > 0) {
            // Villager-initiated negotiation: no item on the hotbar, the
            // server validates the entity and resolves its terminal box.
            TerminalSession session = TerminalSessionManager.getOrCreateVillager(sp, message.villagerEntityId);
            if (session != null) {
                TerminalSessionManager.bindOpen(sp.getStringUUID(), session.uid());
                Networking.sendToPlayer(PacketTerminalState.fromSession(session, message.requestId), sp);
            } else {
                Networking.sendToPlayer(PacketTerminalState.unreachable(null, null, message.requestId), sp);
            }
            return;
        }
        ItemStack held = sp.getMainHandItem();
        if (!(held.getItem() instanceof ItemTerminal)) {
            Networking.sendToPlayer(PacketTerminalState.unreachable(
                    ItemCsgoBox.getBoxId(message.terminalStack),
                    ItemCsgoBox.getTerminalUid(message.terminalStack),
                    message.requestId), sp);
            return;
        }
        String uid = ItemCsgoBox.getTerminalUid(held);
        if (uid != null && TerminalSessionManager.consumeDestroyedUid(uid)) {
            held.setCount(0);
            sp.displayClientMessage(new TranslatableComponent("csgobox.terminal.sys.destroyed"), false);
            Networking.sendToPlayer(PacketTerminalState.destroyed(ItemCsgoBox.getBoxId(held), uid,
                    message.requestId), sp);
            return;
        }
        String ownerName = uid == null ? null
                : TerminalSessionManager.activeOwnerName(uid, sp.getStringUUID(), held);
        if (ownerName != null) {
            Networking.sendToPlayer(PacketTerminalState.locked(ItemCsgoBox.getBoxId(held), uid,
                    message.requestId, ownerName), sp);
            return;
        }
        TerminalSession session = TerminalSessionManager.getOrCreate(sp, held);
        if (session != null) {
            TerminalSessionManager.bindOpen(sp.getStringUUID(), session.uid());
            Networking.sendToPlayer(PacketTerminalState.fromSession(session, message.requestId), sp);
        } else {
            Networking.sendToPlayer(PacketTerminalState.empty(ItemCsgoBox.getBoxId(held),
                    ItemCsgoBox.getTerminalUid(held), message.requestId), sp);
        }
    }
}
