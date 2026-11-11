package cn.yaoguang.csgoarena.listener;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArenaSitListenerTest {

    @Test
    void bindsCmiSitAndChairMountEvents() {
        assertEquals("com.Zrips.CMI.events.CMIPlayerSitEvent", ArenaSitListener.CMI_SIT_EVENT);
        assertEquals("org.bukkit.event.entity.EntityMountEvent", ArenaSitListener.ENTITY_MOUNT_EVENT);
        assertEquals("org.bukkit.event.vehicle.VehicleEnterEvent", ArenaSitListener.VEHICLE_ENTER_EVENT);
    }
}
