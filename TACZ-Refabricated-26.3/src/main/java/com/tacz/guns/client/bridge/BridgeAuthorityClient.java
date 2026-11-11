package com.tacz.guns.client.bridge;

public final class BridgeAuthorityClient {
    private static volatile boolean active;

    private BridgeAuthorityClient() {
    }

    public static void activate() {
        active = true;
    }

    public static void clear() {
        active = false;
    }

    public static boolean active() {
        return active;
    }
}
