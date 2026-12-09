package net.mappleproject.votify.bridge;

/**
 * Wire protocol constants for the signed Proxy <-> Backend plugin messaging channel.
 */
public final class BridgeConstants {

    public static final String CHANNEL = "votify:bridge";
    public static final byte PROTOCOL_VERSION = 1;
    public static final int MAX_FRAME_BYTES = 16_384;
    public static final int NONCE_BYTES = 16;
    public static final int HMAC_BYTES = 32;
    public static final int MIN_SECRET_LENGTH = 32;
    public static final long DEFAULT_MAX_CLOCK_SKEW_MS = 30_000L;

    private BridgeConstants() {
    }
}
