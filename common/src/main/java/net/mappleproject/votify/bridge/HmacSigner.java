package net.mappleproject.votify.bridge;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;

/**
 * Constant-time HMAC-SHA256 signer and verifier for bridge frames.
 */
public final class HmacSigner {

    private HmacSigner() {
    }

    public static boolean isValidSecret(String secret) {
        return secret != null && secret.trim().length() >= BridgeConstants.MIN_SECRET_LENGTH;
    }

    public static byte[] secretBytes(String secret) {
        return secret == null ? new byte[0] : secret.trim().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] sign(byte[] data, byte[] secret) {
        if (data == null || secret == null || secret.length == 0) {
            throw new IllegalArgumentException("Data and secret must not be empty");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    public static boolean verify(byte[] data, byte[] providedHmac, byte[] secret) {
        if (data == null || providedHmac == null || providedHmac.length != BridgeConstants.HMAC_BYTES
                || secret == null || secret.length == 0) {
            return false;
        }
        byte[] expected = sign(data, secret);
        return MessageDigest.isEqual(expected, providedHmac);
    }
}
