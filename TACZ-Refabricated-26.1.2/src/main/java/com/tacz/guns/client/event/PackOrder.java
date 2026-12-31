package com.tacz.guns.client.event;

import java.util.Map;

/** Which of the local gun packs wins when two bring a file with the same id. */
final class PackOrder {
    private PackOrder() {
    }

    /** The pack that owns a namespace: tacz_default_gun for tacz. */
    static boolean owns(String packFolder, String namespace) {
        return packFolder.equals(namespace + "_default_gun");
    }

    /**
     * For recipe filters: the owner's file wins, otherwise the first one stays. Nothing is merged: the server
     * lists the vvip recipes at the tacz tables too, and merging vvip's tacz:default would hide them there.
     */
    static <K, V> void put(Map<K, V> target, K id, V value, String packFolder, String namespace) {
        if (owns(packFolder, namespace)) {
            target.put(id, value);
        } else {
            target.putIfAbsent(id, value);
        }
    }
}
