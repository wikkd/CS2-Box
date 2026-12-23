package selftest;

import net.minecraft.network.protocol.Packet;

import java.util.ArrayList;
import java.util.List;

/** 1.18.2 ClientPacketListener surface: only send(Packet); commands go through ServerboundChatPacket. */
public class FakeConnectionOld {
    public final List<Object> sent = new ArrayList<>();

    public void send(Packet packet) { sent.add(packet); }
}
