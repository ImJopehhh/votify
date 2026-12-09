package net.mappleproject.votify.bridge;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class BridgeSecurityTest {

    private static final byte[] SECRET = "0123456789abcdef0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8);

    @Test
    void encodesDecodesAndRejectsReplayTamperAndOversizedFrames() {
        NonceReplayCache replayCache = new NonceReplayCache(100, 60_000L);
        byte[] frame = BridgeCodec.encode(BridgeMessageType.DISPATCH_VOTE, "{\"username\":\"ImJopeh\"}", SECRET);

        // 1. Valid decode
        BridgeCodec.DecodeResult ok = BridgeCodec.decodeAndVerify(frame, SECRET, 30_000L, replayCache);
        assertTrue(ok.valid());
        assertEquals(BridgeMessageType.DISPATCH_VOTE, ok.frame().type());
        assertTrue(ok.frame().payloadJson().contains("ImJopeh"));

        // 2. Replay same frame rejected
        BridgeCodec.DecodeResult replay = BridgeCodec.decodeAndVerify(frame, SECRET, 30_000L, replayCache);
        assertFalse(replay.valid());
        assertTrue(replay.errorReason().toLowerCase().contains("replay"));

        // 3. Tampered payload rejected
        byte[] tampered = frame.clone();
        tampered[35] ^= 0x01;
        BridgeCodec.DecodeResult badMac = BridgeCodec.decodeAndVerify(tampered, SECRET, 30_000L, replayCache);
        assertFalse(badMac.valid());

        // 4. Wrong secret rejected
        BridgeCodec.DecodeResult wrongSecret = BridgeCodec.decodeAndVerify(
                frame, "wrong-secret-0123456789abcdef0123456789".getBytes(StandardCharsets.UTF_8), 30_000L, replayCache);
        assertFalse(wrongSecret.valid());

        // 5. Oversized payload rejected before encoding
        String huge = "a".repeat(BridgeConstants.MAX_FRAME_BYTES);
        assertThrows(IllegalArgumentException.class, () ->
                BridgeCodec.encode(BridgeMessageType.FLUSH_QUEUE, huge, SECRET));
    }

    @Test
    void validatesMinimumSecretLength() {
        assertFalse(HmacSigner.isValidSecret(null));
        assertFalse(HmacSigner.isValidSecret(""));
        assertFalse(HmacSigner.isValidSecret("too-short-secret"));
        assertTrue(HmacSigner.isValidSecret("0123456789abcdef0123456789abcdef"));
    }
}
