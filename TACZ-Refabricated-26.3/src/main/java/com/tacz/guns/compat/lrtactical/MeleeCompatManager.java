package com.tacz.guns.compat.lrtactical;

import com.google.common.collect.ImmutableMap;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.tacz.guns.GunMod;
import com.tacz.guns.resource.manager.CommonDataManager;
import com.tacz.guns.resource.network.DataType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Loads only the accepted LR Tactical knife namespaces. */
public final class MeleeCompatManager extends CommonDataManager<MeleeCompatData> {
    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(MeleeCompatData.Attributes.class, new MeleeCompatData.Attributes.Deserializer())
            .registerTypeAdapter(MeleeCompatData.AttackSet.class, new MeleeCompatData.AttackSet.Deserializer())
            .registerTypeAdapter(MeleeCompatData.Hitbox.class, new MeleeCompatData.Hitbox.Deserializer())
            .create();
    private static final Set<String> AUDITED_NAMESPACES = Set.of("lrtactical", "cs2_wt", "vvip", "vvipx", "vvipm", "wemql_knife");
    public static final MeleeCompatManager INSTANCE = new MeleeCompatManager();

    private MeleeCompatManager() {
        super(DataType.MELEE_INDEX, MeleeCompatData.class, GSON, "index/melee", "LRTacticalMeleeIndexLoader");
    }

    @Override
    protected void apply(Map<Identifier, com.google.gson.JsonElement> objects, ResourceManager resourceManager, ProfilerFiller profiler) {
        super.apply(objects, resourceManager, profiler);
        dataMap.entrySet().removeIf(entry -> !isAccepted(entry.getKey(), entry.getValue()));
        ImmutableMap.Builder<Identifier, String> cache = ImmutableMap.builder();
        objects.forEach((id, element) -> {
            if (dataMap.containsKey(id)) {
                cache.put(id, element.toString());
            }
        });
        networkCache = cache.build();
        GunMod.LOGGER.info("Loaded {} audited LR Tactical melee indexes", dataMap.size());
    }

    private static boolean isAccepted(Identifier id, MeleeCompatData data) {
        if (!AUDITED_NAMESPACES.contains(id.getNamespace()) || data == null) {
            return false;
        }
        if (C4Variants.isUpstreamSample(id)) {
            return false;
        }
        if (!MeleeCompatItem.TYPE_NAME.equals(data.type()) || !"lrtactical:melee".equals(data.baseItem())
                || data.data() == null || data.data().attack() == null || !data.data().attack().hasAny()) {
            GunMod.LOGGER.warn("Rejecting incomplete LR Tactical melee index {}", id);
            return false;
        }
        for (MeleeCompatData.Attack attack : data.data().attack().all()) {
            if (attack == null || attack.hitbox() == null) {
                GunMod.LOGGER.warn("Rejecting LR Tactical melee index {} with a missing attack or hitbox", id);
                return false;
            }
        }
        return true;
    }

    public Optional<MeleeCompatData> get(Identifier id) {
        return Optional.ofNullable(getData(id));
    }
}
