package com.tacz.guns.client.init;

import com.tacz.guns.client.particle.BulletHoleParticle;
import com.tacz.guns.init.ModParticles;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;

@Environment(EnvType.CLIENT)
public class ParticleFactories {
    public static void registerParticles() {
        ParticleProviderRegistry instance = ParticleProviderRegistry.getInstance();
        instance.register(ModParticles.BULLET_HOLE, new BulletHoleParticle.Provider());
        instance.register(ModParticles.SMOKE_CLOUD, com.tacz.guns.client.particle.SmokeCloudParticle.Provider::new);
    }
}
