package net.mappleproject.votify.util;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Zero-dependency reflection hook for Floodgate to distinguish Bedrock players from Java players.
 * Safe on Bukkit, BungeeCord, and Velocity whether or not Floodgate is installed.
 */
public final class FloodgateHook {

    private static final Object API_INSTANCE;
    private static final Method IS_FLOODGATE_PLAYER;

    static {
        Object instance = null;
        Method method = null;
        try {
            Class<?> apiClass = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            Method getInstance = apiClass.getMethod("getInstance");
            instance = getInstance.invoke(null);
            method = apiClass.getMethod("isFloodgatePlayer", UUID.class);
        } catch (Throwable ignored) {
            instance = null;
            method = null;
        }
        API_INSTANCE = instance;
        IS_FLOODGATE_PLAYER = method;
    }

    private FloodgateHook() {
    }

    public static boolean isAvailable() {
        return API_INSTANCE != null && IS_FLOODGATE_PLAYER != null;
    }

    public static boolean isBedrockPlayer(UUID uuid) {
        if (uuid == null || !isAvailable()) {
            return false;
        }
        try {
            Object result = IS_FLOODGATE_PLAYER.invoke(API_INSTANCE, uuid);
            return Boolean.TRUE.equals(result);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
