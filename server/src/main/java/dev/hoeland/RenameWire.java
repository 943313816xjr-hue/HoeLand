package dev.hoeland;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Raw C2S rename packets: no length prefix or extra framing. */
final class RenameWire {
    static final String CHANNEL = "hoeland:rename_v1";
    static final byte OPEN = 1;
    static final byte SUBMIT = 2;

    private RenameWire() {}

    static Integer openSlot(byte[] payload) {
        if (payload == null || payload.length != 2 || payload[0] != OPEN) return null;
        int slot = payload[1] & 0xff;
        return slot < 54 ? slot : null;
    }

    static Submit submit(byte[] payload) {
        if (payload == null || payload.length < 6 || payload.length > 53 || payload[0] != SUBMIT) return null;
        int token = ByteBuffer.wrap(payload, 1, 4).getInt();
        int nameBytes = payload.length - 5;
        if (nameBytes < 1 || nameBytes > 48) return null;
        try {
            String name = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(payload, 5, nameBytes))
                    .toString();
            return new Submit(token, name);
        } catch (CharacterCodingException invalid) {
            return null;
        }
    }

    static final class Submit {
        final int token;
        final String name;
        Submit(int token, String name) {
            this.token = token;
            this.name = name;
        }
    }
}
