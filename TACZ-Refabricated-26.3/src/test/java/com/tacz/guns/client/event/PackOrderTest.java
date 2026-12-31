package com.tacz.guns.client.event;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PackOrderTest {
    @Test
    void theFilterOfTheOwningPackWinsInEveryOrder() {
        for (List<String> order : List.of(List.of("bluearchive", "tacz_default_gun", "vvip"),
                List.of("tacz_default_gun", "vvip", "bluearchive"))) {
            Map<String, String> filters = new HashMap<>();
            order.forEach(pack -> PackOrder.put(filters, "tacz:default", pack, pack, "tacz"));
            assertEquals("tacz_default_gun", filters.get("tacz:default"));
        }
    }
}
