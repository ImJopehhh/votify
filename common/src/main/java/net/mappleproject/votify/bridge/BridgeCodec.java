package net.mappleproject.votify.bridge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Encodes and verifies HMAC-SHA256 signed binary frames over the 'votify:bridge' channel.
 * Wire layout: [version(1B)][type(1B)][timestampMs(8B)][nonce(16B)][payloadLen(4B)][payload][hmac(32B)]
 */
public final class BridgeCodec {

    private static final int HEADER_SIZE = 1 + 1 + 8 + BridgeConstants.NONCE_BYTES + 4;
    private static final int MIN_FRAME_SIZE = HEADER_SIZE + BridgeConstants.HMAC_BYTES;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private BridgeCodec() {
    }

    public static byte[] encode(BridgeMessageType type, String jsonPayload, byte[] secret) {
        if (type == null || jsonPayload == null || secret == null || secret.length == 0) {
            throw new IllegalArgumentException("Bridge message arguments cannot be empty");
        }
        byte[] payloadBytes = jsonPayload.getBytes(StandardCharsets.UTF_8);
        int totalSize = MIN_FRAME_SIZE + payloadBytes.length;
        if (totalSize > BridgeConstants.MAX_FRAME_BYTES) {
            throw new IllegalArgumentException("Bridge frame exceeds maximum size (" + totalSize + " > " + BridgeConstants.MAX_FRAME_BYTES + ")");
        }

        byte[] nonce = new byte[BridgeConstants.NONCE_BYTES];
        SECURE_RANDOM.nextBytes(nonce);

        try {
            ByteArrayOutputStream bodyStream = new ByteArrayOutputStream(HEADER_SIZE + payloadBytes.length);
            DataOutputStream dos = new DataOutputStream(bodyStream);
            dos.writeByte(BridgeConstants.PROTOCOL_VERSION);
            dos.writeByte(type.getId());
            dos.writeLong(System.currentTimeMillis());
            dos.write(nonce);
            dos.writeInt(payloadBytes.length);
            dos.write(payloadBytes);
            dos.flush();

            byte[] body = bodyStream.toByteArray();
            byte[] hmac = HmacSigner.sign(body, secret);

            byte[] full = new byte[body.length + hmac.length];
            System.arraycopy(body, 0, full, 0, body.length);
            System.arraycopy(hmac, 0, full, body.length, hmac.length);
            return full;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to encode bridge frame", e);
        }
    }

    public static DecodeResult decodeAndVerify(
            byte[] frame,
            byte[] secret,
            long maxClockSkewMs,
            NonceReplayCache replayCache
    ) {
        if (frame == null || frame.length < MIN_FRAME_SIZE || frame.length > BridgeConstants.MAX_FRAME_BYTES) {
            return DecodeResult.failure("Invalid bridge frame size");
        }
        if (secret == null || secret.length == 0) {
            return DecodeResult.failure("Bridge shared secret is not configured");
        }

        int bodyLength = frame.length - BridgeConstants.HMAC_BYTES;
        byte[] body = Arrays.copyOfRange(frame, 0, bodyLength);
        byte[] providedHmac = Arrays.copyOfRange(frame, bodyLength, frame.length);

        if (!HmacSigner.verify(body, providedHmac, secret)) {
            return DecodeResult.failure("Invalid HMAC signature");
        }

        try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(body))) {
            byte version = dis.readByte();
            if (version != BridgeConstants.PROTOCOL_VERSION) {
                return DecodeResult.failure("Unsupported bridge protocol version: " + version);
            }
            byte typeId = dis.readByte();
            BridgeMessageType type = BridgeMessageType.fromId(typeId);
            if (type == null) {
                return DecodeResult.failure("Unknown bridge message type: " + typeId);
            }

            long timestampMs = dis.readLong();
            long skew = Math.abs(System.currentTimeMillis() - timestampMs);
            if (maxClockSkewMs > 0 && skew > maxClockSkewMs) {
                return DecodeResult.failure("Bridge frame timestamp outside allowed clock skew");
            }

            byte[] nonce = new byte[BridgeConstants.NONCE_BYTES];
            dis.readFully(nonce);

            int payloadLen = dis.readInt();
            if (payloadLen < 0 || payloadLen != (bodyLength - HEADER_SIZE)) {
                return DecodeResult.failure("Mismatched bridge payload length");
            }

            if (replayCache != null && !replayCache.checkAndRecord(nonce)) {
                return DecodeResult.failure("Replayed bridge frame nonce rejected");
            }

            byte[] payloadBytes = new byte[payloadLen];
            dis.readFully(payloadBytes);
            String payloadJson = new String(payloadBytes, StandardCharsets.UTF_8);

            return DecodeResult.success(new DecodedFrame(type, timestampMs, payloadJson));
        } catch (IOException e) {
            return DecodeResult.failure("Malformed bridge frame structure");
        }
    }

    public record DecodedFrame(BridgeMessageType type, long timestampMs, String payloadJson) {
    }

    public record DecodeResult(boolean valid, DecodedFrame frame, String errorReason) {
        public static DecodeResult success(DecodedFrame frame) {
            return new DecodeResult(true, frame, null);
        }

        public static DecodeResult failure(String reason) {
            return new DecodeResult(false, null, reason);
        }
    }
}
