package net.minecraft.network.protocol.game;

import net.minecraft.network.protocol.Packet;

/** Fake carried-item packet. */
public class ServerboundSetCarriedItemPacket implements Packet {
    public final int slot;

    public ServerboundSetCarriedItemPacket(int slot) {
        this.slot = slot;
    }
}
