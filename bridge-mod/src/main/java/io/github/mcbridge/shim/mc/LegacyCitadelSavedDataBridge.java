package io.github.mcbridge.shim.mc;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.SavedDataStorage;

import java.lang.reflect.InvocationTargetException;
import java.util.function.Function;
import java.util.function.Supplier;

/** Compatibility for Citadel 1.20.1's saved-data serialization contract. */
public final class LegacyCitadelSavedDataBridge {
    private LegacyCitadelSavedDataBridge() {}

    public static SavedData computeIfAbsent(SavedDataStorage storage,
            Function<CompoundTag, SavedData> loader, Supplier<SavedData> factory, String id) {
        if (!"citadel_world_data".equals(id)) {
            throw new IllegalArgumentException("Unsupported legacy saved-data ID: " + id);
        }
        Codec<SavedData> codec = CompoundTag.CODEC.xmap(loader, LegacyCitadelSavedDataBridge::writeLegacy);
        // The 26.3 API requires a DFU type. Historical world migration has not been verified.
        SavedDataType<SavedData> type = new SavedDataType<>(Identifier.withDefaultNamespace(id),
                factory, codec, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
        return storage.computeIfAbsent(type);
    }

    private static CompoundTag writeLegacy(SavedData data) {
        try {
            return (CompoundTag) data.getClass().getMethod("save", CompoundTag.class)
                    .invoke(data, new CompoundTag());
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException("Cannot serialize Citadel saved data", e);
        }
    }
}
