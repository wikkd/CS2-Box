package selftest;

import net.minecraft.network.protocol.Packet;

import java.util.ArrayList;
import java.util.List;

/** Modern ClientPacketListener surface: sendCommand/sendChat/send. */
public class FakeConnection {
    public final List<String> commands = new ArrayList<>();
    public final List<String> chats = new ArrayList<>();
    public final List<Object> sent = new ArrayList<>();

    public void sendCommand(String cmd) { commands.add(cmd); }
    public void sendChat(String text) { chats.add(text); }
    public void send(Packet packet) { sent.add(packet); }
}
