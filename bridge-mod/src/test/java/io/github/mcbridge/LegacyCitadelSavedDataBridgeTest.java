package io.github.mcbridge;

import io.github.mcbridge.shim.mc.LegacyCitadelSavedDataBridge;
import io.github.mcbridge.transform.BridgeCoordinator;
import io.github.mcbridge.transform.ClassHierarchyIndex;
import io.github.mcbridge.transform.ClassTransformPipeline;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import java.nio.file.Path;
import java.util.jar.JarFile;
import static org.junit.jupiter.api.Assertions.*;

class LegacyCitadelSavedDataBridgeTest {
    public static class Data extends SavedData {
        int value;
        public CompoundTag save(CompoundTag tag) { tag.putInt("value", value); return tag; }
    }
    @Test void savesAndLoadsExistingData(@TempDir Path dir) throws Exception {
        SharedConstants.tryDetectVersion();
        try (SavedDataStorage storage = new SavedDataStorage(dir, DataFixers.getDataFixer(), RegistryAccess.EMPTY)) {
            Data data = (Data) LegacyCitadelSavedDataBridge.computeIfAbsent(storage, tag -> {
                Data d = new Data(); d.value = tag.getIntOr("value", -1); return d;
            }, Data::new, "citadel_world_data");
            data.value = 9123; data.setDirty();
            assertSame(data, LegacyCitadelSavedDataBridge.computeIfAbsent(storage, tag -> new Data(), Data::new, "citadel_world_data"));
            storage.saveAndJoin();
        }
        try (SavedDataStorage storage = new SavedDataStorage(dir, DataFixers.getDataFixer(), RegistryAccess.EMPTY)) {
            Data loaded = (Data) LegacyCitadelSavedDataBridge.computeIfAbsent(storage, tag -> {
                Data d = new Data(); d.value = tag.getIntOr("value", -1); return d;
            }, Data::new, "citadel_world_data");
            assertEquals(9123, loaded.value);
        }
    }
    @Test void redirectsRealCitadelClassIfAvailable() throws Exception {
        String jar = System.getenv("CITADEL_JAR");
        org.junit.jupiter.api.Assumptions.assumeTrue(jar != null && !jar.isBlank());
        byte[] input;
        try (JarFile j = new JarFile(jar)) {
            input = j.getInputStream(j.getJarEntry("com/github/alexthe666/citadel/server/world/CitadelServerData.class")).readAllBytes();
        }
        var registry = BridgeCoordinator.createRegistry(null, getClass().getClassLoader());
        var pipeline = new ClassTransformPipeline(registry, new ClassHierarchyIndex(getClass().getClassLoader()));
        var result = pipeline.transformClass(input);
        ClassNode node = new ClassNode(); new ClassReader(result.bytes()).accept(node, 0);
        assertTrue(node.methods.stream().anyMatch(m -> m.name.equals("save") && m.desc.equals("(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;")), "legacy serializer must be mapped");
        assertTrue(node.methods.stream().flatMap(m -> java.util.Arrays.stream(m.instructions.toArray()))
                .anyMatch(i -> i instanceof MethodInsnNode c && c.getOpcode() == Opcodes.INVOKESTATIC && c.owner.equals("io/github/mcbridge/shim/mc/LegacyCitadelSavedDataBridge") && c.name.equals("computeIfAbsent")), "actual Citadel call must be redirected");
    }
}
