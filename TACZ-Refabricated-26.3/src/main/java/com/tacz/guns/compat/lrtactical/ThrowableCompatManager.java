package com.tacz.guns.compat.lrtactical;

import com.google.common.collect.ImmutableMap;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.tacz.guns.GunMod;
import com.tacz.guns.resource.manager.CommonDataManager;
import com.tacz.guns.resource.network.DataType;
import com.tacz.guns.resource.serialize.IdentifierSerializer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class ThrowableCompatManager extends CommonDataManager<ThrowableCompatData> {
    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(Identifier.class, new IdentifierSerializer())
            .create();
    private static final Set<String> AUDITED_NAMESPACES = Set.of("lrtactical");
    public static final ThrowableCompatManager INSTANCE = new ThrowableCompatManager();

    private ThrowableCompatManager() {
        super(DataType.THROWABLE_INDEX, ThrowableCompatData.class, GSON, "index/throwable", "LRTacticalThrowableIndexLoader");
    }

    @Override
    protected void apply(Map<Identifier, com.google.gson.JsonElement> objects, ResourceManager resourceManager, ProfilerFiller profiler) {
        super.apply(objects, resourceManager, profiler);
        dataMap.entrySet().removeIf(entry -> !isAccepted(entry.getKey(), entry.getValue()));
        JsonElement derivedDestroy = deriveDestroyVariant(objects);
        ImmutableMap.Builder<Identifier, String> cache = ImmutableMap.builder();
        objects.forEach((id, element) -> {
            if (dataMap.containsKey(id) && !(derivedDestroy != null && C4Variants.isDestroy(id))) {
                cache.put(id, element.toString());
            }
        });
        if (derivedDestroy != null) cache.put(C4Variants.C4_DESTROY_ID, derivedDestroy.toString());
        networkCache = cache.build();
        GunMod.LOGGER.info("Loaded {} audited LR Tactical throwable indexes", dataMap.size());
    }

    /**
     * C4-破坏 has no index file: it is C4's index under another name, so changing c4.json changes
     * both. A pack that ships its own c4_destroy.json keeps it. Returns the derived JSON, or
     * {@code null} when nothing was derived.
     */
    private JsonElement deriveDestroyVariant(Map<Identifier, JsonElement> objects) {
        if (dataMap.containsKey(C4Variants.C4_DESTROY_ID) || !dataMap.containsKey(C4Variants.C4_ID)) return null;
        JsonElement derived = C4Variants.deriveDestroyIndex(objects.get(C4Variants.C4_ID));
        if (derived == null) return null;
        ThrowableCompatData index;
        try {
            index = GSON.fromJson(derived, ThrowableCompatData.class);
        } catch (com.google.gson.JsonParseException error) {
            GunMod.LOGGER.warn("Could not derive {} from {}", C4Variants.C4_DESTROY_ID, C4Variants.C4_ID, error);
            return null;
        }
        if (!isAccepted(C4Variants.C4_DESTROY_ID, index)) return null;
        dataMap.put(C4Variants.C4_DESTROY_ID, index);
        return derived;
    }

    private static boolean isAccepted(Identifier id, ThrowableCompatData index) {
        if (!AUDITED_NAMESPACES.contains(id.getNamespace()) || index == null || index.data() == null || index.data().entity() == null) {
            return false;
        }
        if (C4Variants.isUpstreamSample(id)) {
            return false;
        }
        if (!index.isSupportedType() || !"lrtactical:throwable".equals(index.baseItem())) {
            GunMod.LOGGER.warn("Rejecting unsupported LR Tactical throwable index {}", id);
            return false;
        }
        if ("lrtactical:explode".equals(index.type()) && index.data().explode() == null) {
            GunMod.LOGGER.warn("Rejecting explosive LR Tactical throwable index {} without explode data", id);
            return false;
        }
        if ("lrtactical:sticky".equals(index.type())) {
            if (index.data().explode() == null || !index.data().explode().remoteDetonation()) {
                GunMod.LOGGER.warn("Rejecting sticky LR Tactical throwable index {} without remote detonation data", id);
                return false;
            }
            GunMod.LOGGER.warn("Loaded sticky LR Tactical throwable {} as a visual throwable only; planted C4 gameplay is not implemented", id);
        }
        if ("lrtactical:stun".equals(index.type()) && index.data().stun() == null) {
            GunMod.LOGGER.warn("Rejecting stun LR Tactical throwable index {} without stun data", id);
            return false;
        }
        return true;
    }

    public Optional<ThrowableCompatData> get(Identifier id) {
        return Optional.ofNullable(getData(id));
    }
}
