package net.mappleproject.votify.votifier;

/**
 * Immutable vote payload decoded by external or built-in Votifier receivers.
 */
public record VotePacket(
        String username,
        String serviceName,
        String address,
        String timestamp,
        int protocolVersion
) {
}
