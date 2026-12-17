package io.github.ttxstm.tandem.wire;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Exactly one event byte. No target, motor, strength, duration, addresses or strings. */
public record CuePacket(int event) implements CustomPayload {
    public static final Id<CuePacket> ID = new Id<>(Identifier.of("tandem","cue_v1"));
    private static final PacketCodec<RegistryByteBuf, CuePacket> CODEC = PacketCodec.of(
        (msg, buf) -> buf.writeByte(msg.event), buf -> {
            int value = buf.readableBytes() == 1 ? buf.readUnsignedByte() : 0;
            buf.skipBytes(buf.readableBytes());
            return new CuePacket(value);
        });
    @Override public Id<CuePacket> getId() { return ID; }
    public static final class Init implements ModInitializer {
        @Override public void onInitialize() { PayloadTypeRegistry.playS2C().register(ID, CODEC); }
    }
}
