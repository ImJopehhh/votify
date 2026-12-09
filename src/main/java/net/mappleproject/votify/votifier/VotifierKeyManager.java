package net.mappleproject.votify.votifier;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages RSA-2048 keypair persistence (NuVotifier-compatible Base64 format)
 * and Votifier v2 HMAC tokens.
 */
public class VotifierKeyManager {

    private static final int RSA_KEY_BITS = 2048;
    private static final int MIN_TOKEN_LENGTH = 16;
    private static final int GENERATED_TOKEN_LENGTH = 26;
    private static final String TOKEN_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final Path rsaDir;
    private final Map<String, String> tokens = new ConcurrentHashMap<>();
    private PublicKey publicKey;
    private PrivateKey privateKey;

    public VotifierKeyManager(Path rsaDir, Map<String, String> configuredTokens) {
        this.rsaDir = rsaDir;
        if (configuredTokens != null) {
            for (Map.Entry<String, String> entry : configuredTokens.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    tokens.put(entry.getKey(), entry.getValue().trim());
                }
            }
        }
    }

    public void loadOrGenerateKeys() throws IOException, GeneralSecurityException {
        Files.createDirectories(rsaDir);
        restrictDirectoryPermissions(rsaDir);

        Path pubPath = rsaDir.resolve("public.key");
        Path privPath = rsaDir.resolve("private.key");

        if (Files.exists(pubPath) && Files.exists(privPath)) {
            byte[] pubBytes = Base64.getDecoder().decode(Files.readString(pubPath, StandardCharsets.UTF_8).replaceAll("\\s+", ""));
            byte[] privBytes = Base64.getDecoder().decode(Files.readString(privPath, StandardCharsets.UTF_8).replaceAll("\\s+", ""));

            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            this.publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(pubBytes));
            this.privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(privBytes));
            restrictPrivateKeyPermissions(privPath);
            return;
        }

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(RSA_KEY_BITS, SECURE_RANDOM);
        KeyPair pair = generator.generateKeyPair();
        this.publicKey = pair.getPublic();
        this.privateKey = pair.getPrivate();

        String pubEncoded = Base64.getEncoder().encodeToString(publicKey.getEncoded());
        String privEncoded = Base64.getEncoder().encodeToString(privateKey.getEncoded());

        Files.writeString(pubPath, pubEncoded, StandardCharsets.UTF_8);
        Files.writeString(privPath, privEncoded, StandardCharsets.UTF_8);
        restrictPrivateKeyPermissions(privPath);
    }

    public String getOrGenerateDefaultToken() {
        String existing = tokens.get("default");
        if (isValidToken(existing)) {
            return existing;
        }
        String generated = generateRandomToken(GENERATED_TOKEN_LENGTH);
        tokens.put("default", generated);
        return generated;
    }

    public String resolveToken(String serviceName) {
        if (serviceName != null) {
            String direct = tokens.get(serviceName);
            if (isValidToken(direct)) {
                return direct;
            }
            for (Map.Entry<String, String> entry : tokens.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(serviceName) && isValidToken(entry.getValue())) {
                    return entry.getValue();
                }
            }
        }
        String fallback = tokens.get("default");
        return isValidToken(fallback) ? fallback : null;
    }

    public String getMaskedDefaultToken() {
        String token = tokens.get("default");
        if (!isValidToken(token)) {
            return "Not configured";
        }
        if (token.length() <= 8) {
            return "••••••••";
        }
        return token.substring(0, 4) + "••••••••" + token.substring(token.length() - 4);
    }

    public PublicKey getPublicKey() {
        return publicKey;
    }

    public PrivateKey getPrivateKey() {
        return privateKey;
    }

    public Path getPublicKeyPath() {
        return rsaDir.resolve("public.key");
    }

    public static String generateRandomToken(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(TOKEN_ALPHABET.charAt(SECURE_RANDOM.nextInt(TOKEN_ALPHABET.length())));
        }
        return sb.toString();
    }

    private static boolean isValidToken(String token) {
        return token != null && token.length() >= MIN_TOKEN_LENGTH;
    }

    private static void restrictDirectoryPermissions(Path dir) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE
            );
            Files.setPosixFilePermissions(dir, perms);
        } catch (UnsupportedOperationException | IOException ignored) {
            // Non-POSIX filesystem (e.g., Windows)
        }
    }

    private static void restrictPrivateKeyPermissions(Path file) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE
            );
            Files.setPosixFilePermissions(file, perms);
        } catch (UnsupportedOperationException | IOException ignored) {
            // Non-POSIX filesystem (e.g., Windows)
        }
    }
}
