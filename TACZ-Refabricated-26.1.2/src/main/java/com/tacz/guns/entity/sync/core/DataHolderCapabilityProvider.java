package com.tacz.guns.entity.sync.core;

import com.mojang.serialization.Codec;
import com.tacz.guns.GunMod;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

public class DataHolderCapabilityProvider {
    private static final Codec<DataHolderCapabilityProvider> CODEC = CompoundTag.CODEC.xmap(
            tag -> {
                DataHolderCapabilityProvider provider = new DataHolderCapabilityProvider();
                provider.readFromNbt(tag);
                return provider;
            },
            provider -> {
                CompoundTag tag = new CompoundTag();
                provider.writeToNbt(tag);
                return tag;
            }
    );

    public static final AttachmentType<DataHolderCapabilityProvider> CAPABILITY = AttachmentRegistry.<DataHolderCapabilityProvider>builder()
            .initializer(DataHolderCapabilityProvider::new)
            .persistent(CODEC)
            .copyOnDeath()
            .buildAndRegister(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "synced_entity_data"));

    private final DataHolder holder = new DataHolder();

    public Optional<DataHolder> getDataHolder() {
        return Optional.of(this.holder);
    }

    private ListTag serializeNBT() {
        ListTag list = new ListTag();
        this.holder.dataMap.forEach((key, entry) -> {
            if (key.save()) {
                CompoundTag keyTag = new CompoundTag();
                keyTag.putString("ClassKey", key.classKey().id().toString());
                keyTag.putString("DataKey", key.id().toString());
                keyTag.put("Value", entry.writeValue());
                list.add(keyTag);
            }
        });
        return list;
    }

    private void deserializeNBT(ListTag listTag) {
        this.holder.dataMap.clear();
        listTag.forEach(entryTag -> {
            CompoundTag keyTag = (CompoundTag) entryTag;
            Identifier classKey = Identifier.tryParse(keyTag.getStringOr("ClassKey", ""));
            Identifier dataKey = Identifier.tryParse(keyTag.getStringOr("DataKey", ""));
            Tag value = keyTag.get("Value");
            SyncedClassKey<?> syncedClassKey = SyncedEntityData.instance().getClassKey(classKey);
            if (syncedClassKey == null) {
                return;
            }
            SyncedDataKey<?, ?> syncedDataKey = SyncedEntityData.instance().getKey(syncedClassKey, dataKey);
            if (syncedDataKey == null || !syncedDataKey.save()) {
                return;
            }
            DataEntry<?, ?> entry = new DataEntry<>(syncedDataKey);
            entry.readValue(value);
            this.holder.dataMap.put(syncedDataKey, entry);
        });
    }

    public void readFromNbt(@NotNull CompoundTag tag) {
        deserializeNBT(tag.getListOrEmpty("DataHolder"));
    }

    public void writeToNbt(@NotNull CompoundTag tag) {
        ListTag listTag = serializeNBT();
        tag.put("DataHolder", listTag);
    }
}
