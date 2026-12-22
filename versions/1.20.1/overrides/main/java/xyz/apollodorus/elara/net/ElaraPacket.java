package xyz.apollodorus.elara.net;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/** Common 1.20.1 packet marker interface shared by Fabric (PacketByteBufs) and NeoForge (SimpleChannel). */
public interface ElaraPacket {
    Identifier packetId();
    void write(PacketByteBuf buf);
}
