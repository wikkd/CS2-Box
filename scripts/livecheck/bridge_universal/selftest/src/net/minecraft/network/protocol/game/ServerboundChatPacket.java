package net.minecraft.network.protocol.game;

import net.minecraft.network.protocol.Packet;

/** Fake 1.18.2-style chat packet: only a String constructor. */
public class ServerboundChatPacket implements Packet {
    public final String message;

    public ServerboundChatPacket(String message) {
        this.message = message;
    }
}
