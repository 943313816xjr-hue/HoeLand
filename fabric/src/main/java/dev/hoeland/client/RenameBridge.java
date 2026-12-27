package dev.hoeland.client;

import java.nio.charset.StandardCharsets;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;

/** Raw C2S rename bridge for plugin servers. No chat and no S2C channel. */
final class RenameBridge {
    static final CustomPayload.Id<Payload> ID = new CustomPayload.Id<>(net.minecraft.util.Identifier.of("hoeland","rename_v1"));
    static final PacketCodec<RegistryByteBuf, Payload> CODEC = PacketCodec.of(
            (payload, buf) -> buf.writeBytes(payload.data),
            buf -> {
                byte[] data = new byte[buf.readableBytes()];
                buf.readBytes(data);
                return new Payload(data);
            });

    private RenameBridge() {}

    static void register() {
        PayloadTypeRegistry.playC2S().register(ID, CODEC);
    }

    static boolean supported() {
        try {
            return ClientPlayNetworking.canSend(ID);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    static void open(int slot) {
        if (!supported() || slot < 0 || slot > 255) return;
        ClientPlayNetworking.send(new Payload(new byte[]{1, (byte) slot}));
    }

    static void submit(int token, String name) {
        if (!supported() || name == null) return;
        byte[] utf8 = name.getBytes(StandardCharsets.UTF_8);
        if (utf8.length < 1 || utf8.length > 48) return;
        byte[] data = new byte[5 + utf8.length];
        data[0] = 2;
        data[1] = (byte) (token >>> 24);
        data[2] = (byte) (token >>> 16);
        data[3] = (byte) (token >>> 8);
        data[4] = (byte) token;
        System.arraycopy(utf8, 0, data, 5, utf8.length);
        ClientPlayNetworking.send(new Payload(data));
    }

    record Payload(byte[] data) implements CustomPayload {
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }
}
