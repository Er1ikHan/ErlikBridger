package io.github.mcbridge;

import io.github.mcbridge.agent.BridgePremain;
import io.github.mcbridge.shim.fabric.LegacyFuelRegistryBridge;
import io.github.mcbridge.shim.fabric.WorldRenderEventsBridge;
import io.github.mcbridge.shim.forge.LegacyConfigBridge;
import io.github.mcbridge.shim.forge.LegacyEventBusBridge;
import io.github.mcbridge.shim.forge.LegacyFmlModLoadingContext;
import io.github.mcbridge.shim.forge.LegacyModContainerBridge;
import io.github.mcbridge.metadata.ModMetadataRewriter.LoaderFlavor;
import io.github.mcbridge.transform.AssetModelUpgrader;
import io.github.mcbridge.transform.BridgeCoordinator;
import io.github.mcbridge.transform.BridgeMappingsRegistry;
import io.github.mcbridge.transform.ClassHierarchyIndex;
import io.github.mcbridge.transform.ClassTransformPipeline;
import io.github.mcbridge.transform.SafeFrameClassWriter;
import io.github.mcbridge.transform.TinyMappingTable;
import io.github.mcbridge.transform.ModJarTransformer;
import io.github.mcbridge.shim.fabric.LegacyFabricApiBridge;
import io.github.mcbridge.shim.forge.BridgeNeoForgeLifecycle;
import io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge;
import io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge;
import io.github.mcbridge.shim.forge.LegacyLifecycleEventsBridge;
import io.github.mcbridge.shim.forge.LegacyModBusEventsBridge;
import io.github.mcbridge.shim.external.LegacyExternalLibsBridge;
import io.github.mcbridge.shim.mc.LegacyClientShims;
import io.github.mcbridge.shim.mc.LegacyEntityBridge;
import io.github.mcbridge.shim.mc.LegacyToolAndArmorItems;
import io.github.mcbridge.shim.mc.LegacyVanillaTypesBridge;
import io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.impl.discovery.DirectoryModCandidateFinder;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class DiscoveryHookAndShimsTest {

    @org.junit.jupiter.api.BeforeAll
    static void bootstrapMinecraft() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void wovenDirectoryModCandidateFinderInterceptsLegacyFabricModBeforeModResolver() throws Exception {
        String finderName = DirectoryModCandidateFinder.class.getName();
        String innerName = finderName + "$1";
        String ifaceName = "net.fabricmc.loader.impl.discovery.ModCandidateFinder";
        String consumerName = ifaceName + "$ModCandidateConsumer";

        Map<String, byte[]> localDefs = Map.of(
                finderName, BridgePremain.weaveDirectoryCandidateFinder(readClassBytes(finderName)),
                innerName, readClassBytes(innerName),
                ifaceName, readClassBytes(ifaceName),
                consumerName, readClassBytes(consumerName)
        );

        // Child classloader loads the woven discovery classes together in the same runtime package
        // while delegating JDK, ASM, and AgentDiscoveryHook to the parent test classpath.
        ClassLoader isolatedFinderLoader = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                byte[] bytes = localDefs.get(name);
                if (bytes != null) {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> existing = findLoadedClass(name);
                        if (existing != null) {
                            return existing;
                        }
                        Class<?> defined = defineClass(name, bytes, 0, bytes.length);
                        if (resolve) {
                            resolveClass(defined);
                        }
                        return defined;
                    }
                }
                return super.loadClass(name, resolve);
            }
        };

        Path gameDir = Files.createTempDirectory("mc-bridge-agent-test");
        Path modsDir = Files.createDirectories(gameDir.resolve("mods"));
        Path legacyJar = modsDir.resolve("old-fabric-mod-1.20.1.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(legacyJar))) {
            jos.putNextEntry(new JarEntry("fabric.mod.json"));
            jos.write("{\"schemaVersion\":1,\"id\":\"old_mod\",\"version\":\"1.0.0\",\"depends\":{\"minecraft\":\"~1.20.1\"}}"
                    .getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }

        Class<?> wovenCls = isolatedFinderLoader.loadClass(finderName);
        Class<?> consumerIface = Class.forName(
                "net.fabricmc.loader.impl.discovery.ModCandidateFinder$ModCandidateConsumer",
                false,
                isolatedFinderLoader
        );
        Object finder = wovenCls
                .getConstructor(Path.class, boolean.class)
                .newInstance(modsDir, true);

        List<Path> discovered = new ArrayList<>();
        List<Boolean> remapFlags = new ArrayList<>();
        Object proxyConsumer = Proxy.newProxyInstance(
                isolatedFinderLoader,
                new Class<?>[]{consumerIface},
                (proxy, method, args) -> {
                    if ("accept".equals(method.getName()) && args != null && args.length == 2) {
                        if (args[0] instanceof List<?> list) {
                            for (Object item : list) {
                                discovered.add((Path) item);
                            }
                        } else if (args[0] instanceof Path p) {
                            discovered.add(p);
                        }
                        remapFlags.add((Boolean) args[1]);
                    }
                    return null;
                }
        );

        wovenCls.getMethod("findCandidates", consumerIface).invoke(finder, proxyConsumer);

        assertEquals(1, discovered.size());
        Path transformedJar = discovered.getFirst();
        assertNotEquals(legacyJar, transformedJar);
        assertTrue(transformedJar.toString().contains(".mc-bridge-cache"));
        assertFalse(remapFlags.getFirst());

        try (JarFile jf = new JarFile(transformedJar.toFile())) {
            String fmj = new String(jf.getInputStream(jf.getJarEntry("fabric.mod.json")).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(fmj.contains(">=26.0"));
        }
    }

    @Test
    void legacyFuelAndWorldRenderBridgeEventsInvokeCleanly() {
        AtomicInteger calls = new AtomicInteger();
        WorldRenderEventsBridge.AFTER_SETUP.register(ctx -> calls.incrementAndGet());
        WorldRenderEventsBridge.AFTER_SETUP.invoker().afterSetup(null);
        assertEquals(1, calls.get());

        LegacyFuelRegistryBridge.Builder builder = new LegacyFuelRegistryBridge.Builder();
        assertNotNull(builder);
        assertNotNull(LegacyFuelRegistryBridge.getInstance().itemFuelsView());
    }

    @Test
    void agentlessForge1165AndNeoForge121ModsTransformAndExecuteAtRuntime() throws Exception {
        byte[] forge1165Class = buildForge1165ModClass("com/example/OldForge1165Mod");
        byte[] neo121Class = buildNeoForge121ModClass("com/example/ModernNeo121Mod");

        Path workDir = Files.createTempDirectory("mc-bridge-agentless-runtime");
        Path cacheDir = Files.createDirectories(workDir.resolve(".mc-bridge-cache"));
        Path forgeJar = workDir.resolve("oldforge-1.16.5.jar");
        Path neoJar = workDir.resolve("modernneo-1.21.4.jar");

        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(forgeJar))) {
            jos.putNextEntry(new JarEntry("META-INF/mods.toml"));
            jos.write("modLoader=\"javafml\"\nloaderVersion=\"[36,]\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"oldforge\"\nversion=\"1.0.0\"\n"
                    .getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
            jos.putNextEntry(new JarEntry("com/example/OldForge1165Mod.class"));
            jos.write(forge1165Class);
            jos.closeEntry();
        }
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(neoJar))) {
            jos.putNextEntry(new JarEntry("META-INF/neoforge.mods.toml"));
            jos.write("modLoader=\"javafml\"\nloaderVersion=\"[4,]\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"modernneo\"\nversion=\"2.1.0\"\n"
                    .getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
            jos.putNextEntry(new JarEntry("com/example/ModernNeo121Mod.class"));
            jos.write(neo121Class);
            jos.closeEntry();
        }

        io.github.mcbridge.transform.ModJarTransformer transformer = new io.github.mcbridge.transform.ModJarTransformer();
        io.github.mcbridge.transform.ModJarTransformer.JarTransformReport forgeReport = transformer.transformIfNeeded(forgeJar, cacheDir);
        io.github.mcbridge.transform.ModJarTransformer.JarTransformReport neoReport = transformer.transformIfNeeded(neoJar, cacheDir);

        assertTrue(forgeReport.transformed());
        assertTrue(neoReport.transformed());
        assertEquals(io.github.mcbridge.metadata.ModMetadataRewriter.LoaderFlavor.FORGE, forgeReport.loaderFlavor());
        assertEquals(io.github.mcbridge.metadata.ModMetadataRewriter.LoaderFlavor.NEOFORGE, neoReport.loaderFlavor());

        // Dynamically load and instantiate the rewritten Forge 1.16.5 and NeoForge 1.21 classes via URLClassLoader
        try (java.net.URLClassLoader modLoader = new java.net.URLClassLoader(
                new java.net.URL[]{forgeReport.outputJar().toUri().toURL(), neoReport.outputJar().toUri().toURL()},
                DiscoveryHookAndShimsTest.class.getClassLoader()
        )) {
            net.fabricmc.loader.api.ModContainer selfContainer = net.fabricmc.loader.api.FabricLoader.getInstance()
                    .getModContainer("mc_bridge").orElseThrow();

            Class<?> oldForgeCls = Class.forName("com.example.OldForge1165Mod", true, modLoader);
            Object oldForgeInst = oldForgeCls.getDeclaredConstructor().newInstance();
            assertNotNull(oldForgeInst);
            assertEquals(1, oldForgeCls.getField("eventCount").getInt(oldForgeInst));

            // Fire global lifecycle event and verify @SubscribeEvent handler ran cleanly
            io.github.mcbridge.shim.forge.LegacyEventBusBridge.GLOBAL_BUS.post(
                    new io.github.mcbridge.shim.forge.LegacyEventBusBridge.ServerLifecycleBridgeEvent("started", this)
            );
            assertEquals(2, oldForgeCls.getField("eventCount").getInt(oldForgeInst));

            Class<?> neoCls = Class.forName("com.example.ModernNeo121Mod", true, modLoader);
            io.github.mcbridge.shim.forge.LegacyFmlModLoadingContext ctx =
                    new io.github.mcbridge.shim.forge.LegacyFmlModLoadingContext(selfContainer);
            Object neoInst = neoCls.getDeclaredConstructor(
                    io.github.mcbridge.shim.forge.LegacyEventBusBridge.class,
                    io.github.mcbridge.shim.forge.LegacyModContainerBridge.class,
                    io.github.mcbridge.shim.forge.LegacyDistBridge.class
            ).newInstance(
                    ctx.getModEventBus(),
                    ctx.getActiveContainer(),
                    io.github.mcbridge.shim.forge.LegacyDistBridge.current()
            );
            assertNotNull(neoInst);
            assertTrue(neoCls.getField("bridgeLoaded").getBoolean(neoInst));
            assertEquals("mc_bridge", neoCls.getField("detectedId").get(neoInst));
        }
    }

    @Test
    void neoforgeConfigDeferredRegisterAndHooksExecuteViaTransformedBytecode() throws Exception {
        byte[] neoModBytes = buildNeoForgeConfigAndRegistryModClass("com/example/modernneo/RichNeoMod");
        Path workDir = Files.createTempDirectory("rich-neoforge-test");
        Path rawJar = workDir.resolve("rich-neoforge-1.21.jar");
        Path cacheDir = Files.createDirectories(workDir.resolve("cache"));
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(rawJar))) {
            jos.putNextEntry(new JarEntry("META-INF/neoforge.mods.toml"));
            jos.write("""
                    modLoader="javafml"
                    loaderVersion="[4,)"
                    [[mods]]
                    modId="richneo"
                    version="2.0.0"
                    displayName="Rich Neo Mod"
                    """.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
            jos.putNextEntry(new JarEntry("com/example/modernneo/RichNeoMod.class"));
            jos.write(neoModBytes);
            jos.closeEntry();
        }

        ModJarTransformer.JarTransformReport report = new ModJarTransformer().transformIfNeeded(rawJar, cacheDir);
        assertEquals(LoaderFlavor.NEOFORGE, report.loaderFlavor());
        assertEquals(1, report.modifiedClasses());

        byte[] transformedBytes;
        try (JarFile jf = new JarFile(report.outputJar().toFile())) {
            transformedBytes = jf.getInputStream(jf.getJarEntry("com/example/modernneo/RichNeoMod.class")).readAllBytes();
        }

        ClassLoader memLoader = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                if ("com.example.modernneo.RichNeoMod".equals(name)) {
                    return defineClass(name, transformedBytes, 0, transformedBytes.length);
                }
                throw new ClassNotFoundException(name);
            }
        };
        Class<?> modCls = memLoader.loadClass("com.example.modernneo.RichNeoMod");
        net.fabricmc.loader.api.ModContainer self = FabricLoader.getInstance().getModContainer("mc_bridge").orElseThrow();
        LegacyFmlModLoadingContext ctx = new LegacyFmlModLoadingContext(self);
        Object instance = modCls.getDeclaredConstructor(LegacyEventBusBridge.class, LegacyModContainerBridge.class)
                .newInstance(ctx.getModEventBus(), ctx.getActiveContainer());

        assertTrue(modCls.getField("configLoaded").getBoolean(instance));
        assertTrue(modCls.getField("flagValue").getBoolean(instance));
        assertEquals(42, modCls.getField("intValue").getInt(instance));
        assertEquals("richneo:sample", modCls.getField("holderIdStr").get(instance));
        assertEquals("sample-val", modCls.getField("holderValueStr").get(instance));
        assertEquals(7, modCls.getField("xpResult").getInt(instance));
        assertTrue(modCls.getField("workRan").getBoolean(instance));

        // Exercise Config Builder.configure(...) returning Pair<T, ModConfigSpec> + EnumValue
        LegacyConfigBridge.ModConfigSpec.Builder builder = new LegacyConfigBridge.ModConfigSpec.Builder();
        var configured = builder.configure(b -> b.defineEnum("dist", LegacyConfigBridge.ModConfigType.CLIENT));
        assertNotNull(configured.getLeft());
        assertEquals(LegacyConfigBridge.ModConfigType.CLIENT, configured.getLeft().get());
        assertTrue(configured.getRight().isLoaded());
    }

    private static byte[] buildForge1165ModClass(String internalName) {
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_FRAMES | org.objectweb.asm.ClassWriter.COMPUTE_MAXS
        );
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        org.objectweb.asm.AnnotationVisitor modAnn = cw.visitAnnotation("Lnet/minecraftforge/fml/common/Mod;", true);
        modAnn.visit("value", "oldforge");
        modAnn.visitEnd();
        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC, "eventCount", "I", null, 0).visitEnd();

        // <init>() calls FMLJavaModLoadingContext.get().getModEventBus(), registers self on MinecraftForge.EVENT_BUS, and sets eventCount = 1
        org.objectweb.asm.MethodVisitor mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "net/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext", "get",
                "()Lnet/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext;", false);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext", "getModEventBus",
                "()Lnet/minecraftforge/eventbus/api/IEventBus;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,
                "net/minecraftforge/common/MinecraftForge", "EVENT_BUS", "Lnet/minecraftforge/eventbus/api/IEventBus;");
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                "net/minecraftforge/eventbus/api/IEventBus", "register", "(Ljava/lang/Object;)V", true);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, internalName, "eventCount", "I");
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        org.objectweb.asm.MethodVisitor sub = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "onLifecycle", "(Ljava/lang/Object;)V", null, null);
        sub.visitAnnotation("Lnet/minecraftforge/eventbus/api/SubscribeEvent;", true).visitEnd();
        sub.visitCode();
        sub.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        sub.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        sub.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, internalName, "eventCount", "I");
        sub.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        sub.visitInsn(org.objectweb.asm.Opcodes.IADD);
        sub.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, internalName, "eventCount", "I");
        sub.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        sub.visitMaxs(0, 0);
        sub.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildNeoForge121ModClass(String internalName) {
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_FRAMES | org.objectweb.asm.ClassWriter.COMPUTE_MAXS
        );
        cw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        org.objectweb.asm.AnnotationVisitor modAnn = cw.visitAnnotation("Lnet/neoforged/fml/common/Mod;", true);
        modAnn.visit("value", "modernneo");
        modAnn.visitEnd();
        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC, "bridgeLoaded", "Z", null, null).visitEnd();
        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC, "detectedId", "Ljava/lang/String;", null, null).visitEnd();

        org.objectweb.asm.MethodVisitor mv = cw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "<init>",
                "(Lnet/neoforged/bus/api/IEventBus;Lnet/neoforged/fml/ModContainer;Lnet/neoforged/api/distmarker/Dist;)V",
                null,
                null
        );
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "net/neoforged/fml/ModList", "get", "()Lnet/neoforged/fml/ModList;", false);
        mv.visitLdcInsn("mc_bridge");
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/fml/ModList", "isLoaded", "(Ljava/lang/String;)Z", false);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, internalName, "bridgeLoaded", "Z");
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/fml/ModContainer", "getModId", "()Ljava/lang/String;", false);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, internalName, "detectedId", "Ljava/lang/String;");
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/api/distmarker/Dist", "isClient", "()Z", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildNeoForgeConfigAndRegistryModClass(String internalName) {
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_FRAMES | org.objectweb.asm.ClassWriter.COMPUTE_MAXS
        );
        cw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitAnnotation("Lnet/neoforged/fml/common/Mod;", true).visitEnd();

        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC, "configLoaded", "Z", null, null).visitEnd();
        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC, "flagValue", "Z", null, null).visitEnd();
        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC, "intValue", "I", null, null).visitEnd();
        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC, "holderIdStr", "Ljava/lang/String;", null, null).visitEnd();
        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC, "holderValueStr", "Ljava/lang/String;", null, null).visitEnd();
        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC, "xpResult", "I", null, null).visitEnd();
        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC, "workRan", "Z", null, null).visitEnd();

        org.objectweb.asm.MethodVisitor sup = cw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PRIVATE | org.objectweb.asm.Opcodes.ACC_STATIC,
                "supplySample",
                "()Ljava/lang/String;",
                null,
                null
        );
        sup.visitCode();
        sup.visitLdcInsn("sample-val");
        sup.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        sup.visitMaxs(0, 0);
        sup.visitEnd();

        org.objectweb.asm.MethodVisitor mv = cw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "<init>",
                "(Lnet/neoforged/bus/api/IEventBus;Lnet/neoforged/fml/ModContainer;)V",
                null,
                null
        );
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);

        // Build ModConfigSpec + BooleanValue + IntValue via Builder
        mv.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "net/neoforged/neoforge/common/ModConfigSpec$Builder");
        mv.visitInsn(org.objectweb.asm.Opcodes.DUP);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/neoforged/neoforge/common/ModConfigSpec$Builder", "<init>", "()V", false);
        mv.visitLdcInsn("General config");
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/common/ModConfigSpec$Builder", "comment",
                "(Ljava/lang/String;)Lnet/neoforged/neoforge/common/ModConfigSpec$Builder;", false);
        mv.visitLdcInsn("general");
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/common/ModConfigSpec$Builder", "push",
                "(Ljava/lang/String;)Lnet/neoforged/neoforge/common/ModConfigSpec$Builder;", false);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ASTORE, 3); // builder

        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        mv.visitLdcInsn("enabled");
        mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/common/ModConfigSpec$Builder", "define",
                "(Ljava/lang/String;Z)Lnet/neoforged/neoforge/common/ModConfigSpec$BooleanValue;", false);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ASTORE, 4); // boolVal

        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        mv.visitLdcInsn("limit");
        mv.visitIntInsn(org.objectweb.asm.Opcodes.BIPUSH, 42);
        mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        mv.visitIntInsn(org.objectweb.asm.Opcodes.BIPUSH, 100);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/common/ModConfigSpec$Builder", "defineInRange",
                "(Ljava/lang/String;III)Lnet/neoforged/neoforge/common/ModConfigSpec$IntValue;", false);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ASTORE, 5); // intVal

        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/common/ModConfigSpec$Builder", "pop",
                "()Lnet/neoforged/neoforge/common/ModConfigSpec$Builder;", false);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/common/ModConfigSpec$Builder", "build",
                "()Lnet/neoforged/neoforge/common/ModConfigSpec;", false);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ASTORE, 6); // spec

        // container.registerConfig(ModConfig$Type.COMMON, spec)
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,
                "net/neoforged/fml/config/ModConfig$Type", "COMMON", "Lnet/neoforged/fml/config/ModConfig$Type;");
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 6);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/fml/ModContainer", "registerConfig",
                "(Lnet/neoforged/fml/config/ModConfig$Type;Lnet/neoforged/fml/config/IConfigSpec;)V", false);

        // store configLoaded, flagValue, intValue
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 6);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/common/ModConfigSpec", "isLoaded", "()Z", false);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, internalName, "configLoaded", "Z");

        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 4);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/common/ModConfigSpec$BooleanValue", "getAsBoolean", "()Z", false);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, internalName, "flagValue", "Z");

        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 5);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/common/ModConfigSpec$IntValue", "getAsInt", "()I", false);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, internalName, "intValue", "I");

        // DeferredRegister.create(Registries.ITEM, "richneo")
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,
                "net/minecraft/core/registries/Registries", "ITEM", "Lnet/minecraft/resources/ResourceKey;");
        mv.visitLdcInsn("richneo");
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "net/neoforged/neoforge/registries/DeferredRegister", "create",
                "(Lnet/minecraft/resources/ResourceKey;Ljava/lang/String;)Lnet/neoforged/neoforge/registries/DeferredRegister;", false);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ASTORE, 7); // reg

        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 7);
        mv.visitLdcInsn("sample");
        org.objectweb.asm.Handle bootstrap = new org.objectweb.asm.Handle(
                org.objectweb.asm.Opcodes.H_INVOKESTATIC,
                "java/lang/invoke/LambdaMetafactory",
                "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",
                false
        );
        mv.visitInvokeDynamicInsn(
                "get",
                "()Ljava/util/function/Supplier;",
                bootstrap,
                org.objectweb.asm.Type.getMethodType("()Ljava/lang/Object;"),
                new org.objectweb.asm.Handle(org.objectweb.asm.Opcodes.H_INVOKESTATIC, internalName, "supplySample", "()Ljava/lang/String;", false),
                org.objectweb.asm.Type.getMethodType("()Ljava/lang/String;")
        );
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/registries/DeferredRegister", "register",
                "(Ljava/lang/String;Ljava/util/function/Supplier;)Lnet/neoforged/neoforge/registries/DeferredHolder;", false);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ASTORE, 8); // holder

        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 7);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/registries/DeferredRegister", "register",
                "(Lnet/neoforged/bus/api/IEventBus;)V", false);

        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 8);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/registries/DeferredHolder", "getId",
                "()Lnet/minecraft/resources/ResourceLocation;", false);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/resources/ResourceLocation", "toString",
                "()Ljava/lang/String;", false);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, internalName, "holderIdStr", "Ljava/lang/String;");

        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 8);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/neoforge/registries/DeferredHolder", "get",
                "()Ljava/lang/Object;", false);
        mv.visitTypeInsn(org.objectweb.asm.Opcodes.CHECKCAST, "java/lang/String");
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, internalName, "holderValueStr", "Ljava/lang/String;");

        // EventHooks.getExperienceDrop(null, null, 7) & FMLCommonSetupEvent.enqueueWork
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
        mv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
        mv.visitIntInsn(org.objectweb.asm.Opcodes.BIPUSH, 7);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "net/neoforged/neoforge/event/EventHooks", "getExperienceDrop",
                "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/player/Player;I)I", false);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, internalName, "xpResult", "I");

        mv.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "net/neoforged/fml/event/lifecycle/FMLCommonSetupEvent");
        mv.visitInsn(org.objectweb.asm.Opcodes.DUP);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/neoforged/fml/event/lifecycle/FMLCommonSetupEvent", "<init>", "()V", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/neoforged/fml/event/lifecycle/FMLCommonSetupEvent", "enqueueWork",
                "(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, internalName, "workRan", "Z");

        // ServerLifecycleHooks.getCurrentServer()
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "net/neoforged/neoforge/server/ServerLifecycleHooks", "getCurrentServer",
                "()Lnet/minecraft/server/MinecraftServer;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);

        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void bundledIntermediaryTinyTableMapsClassesAndInheritedMethods() {
        TinyMappingTable table = BridgeCoordinator.loadBundledTinyMappings();
        assertFalse(table.isEmpty(), "Bundled intermediary-legacy-to-mojmap.tiny.gz must load automatically");
        assertTrue(table.classes().size() > 5000, "Expected >5000 mapped classes, got " + table.classes().size());
        assertEquals("net/minecraft/world/level/Level", table.classes().get("net/minecraft/class_1937"));

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry(table);
        assertEquals("net/minecraft/world/level/Level", reg.resolveClass("net/minecraft/class_1937"));
        // Inherited/override fallback resolves class_2248 (Block) methods even when invoked on mod subclass owner
        String resolved = table.methods().entrySet().stream()
                .filter(e -> "net/minecraft/class_1937".equals(e.getKey().owner()) && e.getKey().name().startsWith("method_"))
                .findFirst()
                .map(e -> reg.resolveTinyMethodName("com/example/CustomLevelSubclass", e.getKey().name(), e.getKey().desc()))
                .orElse(null);
        assertNotNull(resolved);
        assertFalse(resolved.startsWith("method_"), "Subclass fallback should translate intermediary method name: " + resolved);
    }

    @Test
    void v4VanillaShimsNeoForgeAttachmentsLifecycleAndExternalLibsWorkAtRuntime() throws Exception {
        // 1. Legacy Vanilla shims: FastColor, InteractionResultHolder, AttachmentType, ArtifactVersion, BeanContext, StringUtils
        int argb = LegacyVanillaTypesBridge.FastColor.ARGB32.color(0xFF, 0x11, 0x22, 0x33);
        assertEquals(0xFF, LegacyVanillaTypesBridge.FastColor.ARGB32.alpha(argb));
        assertEquals(0x11, LegacyVanillaTypesBridge.FastColor.ARGB32.red(argb));

        LegacyToolAndArmorItems.LegacyTier woodTier = LegacyToolAndArmorItems.LegacyTiers.WOOD;
        assertTrue(woodTier.getUses() > 0);
        assertEquals(net.minecraft.world.item.ToolMaterial.WOOD, woodTier.toToolMaterial());

        LegacyCapabilitiesAndRegistryBridge.AttachmentType<String> attach =
                LegacyCapabilitiesAndRegistryBridge.AttachmentType.<String>builder(() -> "defaultVal").build();
        LegacyCapabilitiesAndRegistryBridge.IAttachmentHolder holder = new LegacyCapabilitiesAndRegistryBridge.IAttachmentHolder() {};
        assertEquals("defaultVal", holder.getData(attach));
        holder.setData(attach, "updated");
        assertTrue(holder.hasData(attach));
        assertEquals("updated", holder.getData(attach));

        LegacyExternalLibsBridge.DefaultArtifactVersion ver =
                new LegacyExternalLibsBridge.DefaultArtifactVersion("1.21.1-beta.2");
        assertEquals("1.21.1-beta.2", ver.toString());
        assertEquals("Hello", LegacyExternalLibsBridge.StringUtils.capitalise("hello"));
        assertTrue(LegacyExternalLibsBridge.StringUtils.isNotBlank("ok"));
        assertNotNull(LegacyClientShims.MultiBufferSource.immediate(null));

        // 2. Mappings resolution for removed MC classes, GameRules, EntitySpawnReason, NeoForge capabilities & beanification
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry(BridgeCoordinator.loadBundledTinyMappings());
        assertEquals("io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyPickaxeItem",
                reg.resolveClass("net/minecraft/world/item/PickaxeItem"));
        assertEquals("io/github/mcbridge/shim/mc/LegacyClientShims$GuiGraphics",
                reg.resolveClass("net/minecraft/client/gui/GuiGraphics"));
        assertEquals("io/github/mcbridge/shim/external/LegacyExternalLibsBridge$BeanContext",
                reg.resolveClass("tamaized/beanification/BeanContext"));
        assertEquals("net/minecraft/world/entity/EntitySpawnReason",
                reg.resolveClass("net/minecraft/world/entity/MobSpawnType"));

        var spawnRedirect = reg.resolveFieldRedirect("net/minecraft/world/entity/EntitySpawnReason", "SPAWN_EGG",
                "Lnet/minecraft/world/entity/EntitySpawnReason;");
        assertNotNull(spawnRedirect);
        assertEquals("SPAWN_ITEM_USE", spawnRedirect.name());

        var gameruleRedirect = reg.resolveMethodRedirect("net/minecraft/world/level/gamerules/GameRules", "getBoolean",
                "(Lnet/minecraft/world/level/gamerules/GameRule;)Z");
        assertNotNull(gameruleRedirect);
        assertEquals("io/github/mcbridge/shim/mc/LegacyVanillaTypesBridge$GameRulesHelper", gameruleRedirect.owner());

        // 3. ModBus Consumer<T> lambda dispatch handles mixed event types cleanly without ClassCastException
        String modId = "test_v4_lifecycle_mod";
        LegacyEventBusBridge modBus = LegacyEventBusBridge.getOrCreateModBus(modId);
        AtomicInteger commonHits = new AtomicInteger();
        AtomicInteger netHits = new AtomicInteger();
        AtomicInteger mismatchHits = new AtomicInteger();
        modBus.<LegacyLifecycleEventsBridge.FMLCommonSetupEvent>addListener(evt -> {
            assertNotNull(evt);
            commonHits.incrementAndGet();
        });
        modBus.<LegacyModBusEventsBridge.RegisterPayloadHandlersEvent>addListener(evt -> {
            assertNotNull(evt.registrar("1"));
            netHits.incrementAndGet();
        });
        modBus.addListener(LegacyModBusEventsBridge.BuildCreativeModeTabContentsEvent.class, evt -> mismatchHits.incrementAndGet());

        BridgeNeoForgeLifecycle.dispatchCommonLifecycleEvents(modId);
        BridgeNeoForgeLifecycle.dispatchCommonLifecycleEvents(modId); // idempotent second call
        assertEquals(1, commonHits.get(), "FMLCommonSetupEvent must fire once per mod");
        assertEquals(1, netHits.get(), "RegisterPayloadHandlersEvent must fire once without lambda CCE collision");
        assertEquals(0, mismatchHits.get());
    }

    @Test
    void v5FrameHierarchyRemappingArmorMaterialsModelsGameRulesAndFabricBridgesWork() throws Exception {
        TinyMappingTable table = BridgeCoordinator.loadBundledTinyMappings();
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry(table);

        // 1. Unrenamed class members (MinecraftServer) + single-String BeanContext.init(String)
        assertTrue(table.methods().entrySet().stream()
                .anyMatch(e -> "net/minecraft/server/MinecraftServer".equals(e.getKey().owner())),
                "Expected unrenamed MinecraftServer methods to be indexed in tiny table");
        LegacyExternalLibsBridge.BeanContext.init("twilightforest");
        LegacyExternalLibsBridge.BeanContext.init();

        // 2. Hierarchy frame remapping (TFClientSetup ternary merging two class_572 subclasses must NOT emit net/minecraft/class_572 in StackMapTable)
        ClassHierarchyIndex idx = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        byte[] subA = minimalSubclass("com/example/SubModelA", "net/minecraft/class_572");
        byte[] subB = minimalSubclass("com/example/SubModelB", "net/minecraft/class_572");
        idx.indexClassBytes(subA);
        idx.indexClassBytes(subB);
        byte[] mergerClass = minimalTernaryMerger("com/example/ModelMerger", "com/example/SubModelA", "com/example/SubModelB", idx);

        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, idx);
        ClassTransformPipeline.TransformResult res = pipeline.transformClass(mergerClass);
        assertFalse(res.frameFallbackUsed(), "COMPUTE_FRAMES should succeed with remapped ClassHierarchyIndex");
        String cpText = extractConstantPoolStrings(res.bytes());
        assertFalse(cpText.contains("net/minecraft/class_572"), "Transformed StackMapTable/CP must not retain net/minecraft/class_572");
        assertTrue(cpText.contains("net/minecraft/client/model/HumanoidModel"), "Common superclass should remap to HumanoidModel");

        // 3. Class-typed ArmorMaterials adapter, EntityModel-backed HierarchicalModel, 3-arg ModConfig, ClassTinkerers enum fallback, GameRules$Category
        assertFalse(LegacyToolAndArmorItems.LegacyArmorMaterials.class.isInterface());
        assertNotNull(new LegacyToolAndArmorItems.LegacyArmorMaterials());
        assertTrue(net.minecraft.world.item.equipment.ArmorMaterials.class.isAssignableFrom(LegacyToolAndArmorItems.LegacyArmorMaterials.class));
        assertNotNull(LegacyToolAndArmorItems.LegacyArmorMaterials.ARMOR_MATERIAL_REGISTRY);
        assertEquals("mod:test_id", io.github.mcbridge.shim.mc.LegacyVanillaTypesBridge.IdentifierHelper.of("mod", "test_id").toString());

        // 3b. Constructor -> factory rewriting converts `new ResourceLocation(ns, path)` cleanly
        byte[] rlCtorUser = minimalResourceLocationCtorClass("com/example/RlCtorUser");
        var rlTransformed = pipeline.transformClass(rlCtorUser);
        String rlCp = extractConstantPoolStrings(rlTransformed.bytes());
        assertTrue(rlCp.contains("IdentifierHelper"), "new ResourceLocation(String,String) must rewrite to IdentifierHelper factory");
        Class<?> defined = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            Class<?> def(byte[] b) { return defineClass("com.example.RlCtorUser", b, 0, b.length); }
        }.def(rlTransformed.bytes());
        assertEquals("demo:path", defined.getMethod("makeId").invoke(null).toString());
        assertTrue(net.minecraft.client.model.EntityModel.class.isAssignableFrom(LegacyClientShims.HierarchicalModel.class));
        assertTrue(net.minecraft.client.model.EntityModel.class.isAssignableFrom(LegacyClientShims.ListModel.class));
        var cfg = new LegacyConfigBridge.ModConfig(LegacyConfigBridge.ModConfigType.COMMON, new LegacyConfigBridge.IConfigSpec() {}, "tf");
        assertEquals("tf", cfg.getModId());
        assertEquals(net.minecraft.world.item.Rarity.EPIC, LegacyFabricApiBridge.safeGetEnum(net.minecraft.world.item.Rarity.class, "TWILIGHT"));
        assertEquals("net/minecraft/world/level/gamerules/GameRuleCategory", reg.resolveClass("net/minecraft/world/level/GameRules$Category"));
        assertEquals("io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyArmorMaterials", reg.resolveClass("net/minecraft/world/item/ArmorMaterials"));

        // 4. mc_bridge.accesswidener present with AgeableMob/Model extendable methods
        try (InputStream in = DiscoveryHookAndShimsTest.class.getClassLoader().getResourceAsStream("mc_bridge.accesswidener")) {
            assertNotNull(in, "mc_bridge.accesswidener must be packaged in resources");
            String aw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(aw.contains("net/minecraft/world/entity/AgeableMob\tsetBaby\t(Z)V"));
            assertTrue(aw.contains("net/minecraft/client/model/Model\troot\t()Lnet/minecraft/client/model/geom/ModelPart;"));
            assertTrue(aw.contains("net/minecraft/world/entity/Entity\tisAlliedTo\t(Lnet/minecraft/world/entity/Entity;)Z"));
        }
    }

    @Test
    void dyedColorCollectionFieldsAndFabricRegistryBuilderAreRedirected() {
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, new ClassHierarchyIndex(null));

        byte[] raw = minimalDyedFieldProbeClass("com/example/DyedProbe");
        assertTrue(pipeline.referencesLegacyApi(raw), "Dyed field probe must be flagged for transform");
        ClassTransformPipeline.TransformResult res = pipeline.transformClass(raw);
        assertTrue(res.modified());
        assertFalse(res.frameFallbackUsed());

        String cp = extractConstantPoolStrings(res.bytes());
        assertTrue(cp.contains("DYED_CANDLE"), "WHITE_CANDLE should target ColorCollection field DYED_CANDLE");
        assertTrue(cp.contains("lightBlue"), "LIGHT_BLUE_CONCRETE_POWDER should call ColorCollection.lightBlue()");
        assertTrue(cp.contains("RED_SAND"), "Non-dyed RED_SAND must remain untouched");
        assertTrue(cp.contains("Lnet/minecraft/world/level/block/ColorCollection;"), "Expected ColorCollection field descriptor");

        assertNotNull(reg.resolveMethodRedirect(
                "net/fabricmc/fabric/api/event/registry/FabricRegistryBuilder",
                "createSimple",
                "(Ljava/lang/Class;Lnet/minecraft/resources/Identifier;)Lnet/fabricmc/fabric/api/event/registry/FabricRegistryBuilder;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/entity/EntityType$Builder",
                "setShouldReceiveVelocityUpdates",
                "(Z)Lnet/minecraft/world/entity/EntityType$Builder;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/entity/EntityType$Builder",
                "setTrackingRange",
                "(I)Lnet/minecraft/world/entity/EntityType$Builder;"
        ));
        assertEquals("net/minecraft/advancements/predicates/BlockPredicate", reg.resolveClass("net/minecraft/advancements/critereon/BlockPredicate"));
        assertEquals("net/minecraft/world/attribute/AmbientParticle", reg.resolveClass("net/minecraft/world/level/biome/AmbientParticleSettings"));

        byte[] simpleCodecProbe = minimalSimpleCodecProbeClass("com/example/SimpleBlockSub");
        assertTrue(pipeline.referencesLegacyApi(simpleCodecProbe));
        ClassTransformPipeline.TransformResult codecRes = pipeline.transformClass(simpleCodecProbe);
        assertTrue(codecRes.modified());
        assertTrue(extractConstantPoolStrings(codecRes.bytes()).contains("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge"));
        assertNotNull(LegacyWorldgenAndDataBridge.simpleCodec(props -> null));
        assertNotNull(LegacyWorldgenAndDataBridge.propertiesCodec());
        assertNotNull(LegacyWorldgenAndDataBridge.createBannerPattern("twilight_ram"));
        assertEquals(net.minecraft.world.item.Rarity.EPIC, LegacyFabricApiBridge.safeRarityValueOf("TWILIGHTFOREST_TWILIGHT"));
        assertNotNull(reg.resolveConstructorFactory("net/minecraft/world/level/block/entity/BannerPattern", "(Ljava/lang/String;)V"));
        assertNotNull(reg.resolveMethodRedirect("net/minecraft/world/item/Rarity", "valueOf", "(Ljava/lang/String;)Lnet/minecraft/world/item/Rarity;"));

        byte[] autowiredProbe = minimalStaticAutowiredProbeClass("com/example/AutowiredStaticProbe");
        assertTrue(pipeline.referencesLegacyApi(autowiredProbe));
        ClassTransformPipeline.TransformResult autowiredRes = pipeline.transformClass(autowiredProbe);
        assertTrue(autowiredRes.modified());
        assertTrue(extractConstantPoolStrings(autowiredRes.bytes()).contains("injectStatic"));

        assertNotNull(LegacyExternalLibsBridge.BeanContext.resolveOrCreate(SampleDiBean.class));
        assertTrue(LegacyCapabilitiesAndRegistryBridge.BakeCallback.class.isInterface());
        assertNotNull(reg.resolveConstructorFactory("net/minecraft/world/item/Item$Properties", "()V"));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties",
                "of",
                "()Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;"
        ));

        BridgeMappingsRegistry ifaceReg = reg.withInterfaceArmorMaterial();
        assertEquals(
                "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyArmorMaterialInterface",
                ifaceReg.resolveClass("net/minecraft/world/item/ArmorMaterial")
        );
        assertEquals(
                "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyInterfaceArmorMaterials",
                ifaceReg.resolveClass("net/minecraft/world/item/ArmorMaterials")
        );
        assertTrue(LegacyToolAndArmorItems.LegacyInterfaceArmorMaterials.IRON instanceof LegacyToolAndArmorItems.LegacyArmorMaterialInterface);
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/food/FoodProperties$Builder",
                "effect",
                "(Ljava/util/function/Supplier;F)Lnet/minecraft/world/food/FoodProperties$Builder;"
        ));
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/world/item/SpawnEggItem",
                "(Lnet/minecraft/world/entity/EntityType;IILnet/minecraft/world/item/Item$Properties;)V"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties",
                "ofFullCopy",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;"
        ));
        var regBuilder = new LegacyModBusEventsBridge.RegistryBuilder<>(
                net.minecraft.resources.ResourceKey.createRegistryKey(net.minecraft.resources.Identifier.fromNamespaceAndPath("mc_bridge", "test_intrusive"))
        ).withIntrusiveHolders();
        assertNotNull(regBuilder.create());
        assertEquals(
                "net/minecraft/core/registries/SingleRegistryBootstrap",
                reg.resolveClass("net/minecraft/core/RegistrySetBuilder$RegistryBootstrap")
        );
        assertEquals(
                "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyChestBlock",
                reg.resolveClass("net/minecraft/world/level/block/ChestBlock")
        );
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/item/CreativeModeTab",
                "builder",
                "()Lnet/minecraft/world/item/CreativeModeTab$Builder;"
        ));
        assertNotNull(LegacyWorldgenAndDataBridge.createCreativeModeTabBuilder());
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties",
                "noCollission",
                "()Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;"
        ));
        assertNotNull(reg.resolveFieldRedirect(
                "net/minecraft/core/registries/Registries",
                "CONFIGURED_FEATURE",
                "Lnet/minecraft/resources/ResourceKey;"
        ));
        var subReg = new LegacyDeferredRegisterBridge.DeferredRegister<>(net.minecraft.core.registries.Registries.BLOCK, "test_sub");
        assertNotNull(subReg);
        var fnHolder = subReg.register("fn_test", id -> null);
        assertEquals("test_sub:fn_test", fnHolder.getId().toString());
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties",
                "isViewBlocking",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour$StatePredicate;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;"
        ));
        assertNull(LegacyWorldgenAndDataBridge.adaptViewBlocking(null, (s, g, p) -> false));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties",
                "emissiveRendering",
                "(Lnet/minecraft/world/level/block/state/BlockBehaviour$StatePredicate;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;"
        ));
        assertNull(LegacyWorldgenAndDataBridge.adaptEmissiveRendering(null, (s, g, p) -> false));
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/world/level/block/LeavesBlock",
                "(FLnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V"
        ));
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/world/level/block/UntintedParticleLeavesBlock",
                "(FLnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V"
        ));
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/world/level/block/grower/TreeGrower",
                "(Ljava/lang/String;Ljava/util/Optional;Ljava/util/Optional;Ljava/util/Optional;)V"
        ));
        assertNotNull(LegacyWorldgenAndDataBridge.createTreeGrower(
                "test_grower_v8",
                java.util.Optional.empty(),
                java.util.Optional.empty(),
                java.util.Optional.empty()
        ));
        assertNotNull(reg.resolveFieldRedirect(
                "net/minecraft/core/registries/Registries",
                "LOOT_NUMBER_PROVIDER_TYPE",
                "Lnet/minecraft/resources/ResourceKey;"
        ));
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/world/level/block/FlowerPotBlock",
                "(Ljava/util/function/Supplier;Ljava/util/function/Supplier;Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;)V"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/level/block/FlowerPotBlock",
                "addPlant",
                "(Lnet/minecraft/resources/Identifier;Ljava/util/function/Supplier;)V"
        ));
        assertNotNull(LegacyVanillaTypesBridge.NumberProviders.CODEC);
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/world/effect/MobEffect",
                "(Lnet/minecraft/world/effect/MobEffectCategory;ILjava/util/function/Function;)V"
        ));
        assertEquals(
                net.minecraft.world.effect.MobEffect.class,
                LegacyWorldgenAndDataBridge.LegacyMobEffect.class.getSuperclass()
        );
        assertTrue(net.minecraft.world.level.levelgen.feature.Feature.class.isAssignableFrom(
                LegacyWorldgenAndDataBridge.LegacyAbstractFeature.class
        ));
        assertTrue(net.minecraft.world.level.levelgen.feature.AbstractHugeMushroomFeature.class.isAssignableFrom(
                LegacyWorldgenAndDataBridge.LegacyHugeRedMushroomFeature.class
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/level/levelgen/feature/Feature",
                "isReplaceable",
                "(Lnet/minecraft/tags/TagKey;)Ljava/util/function/Predicate;"
        ));
        assertNotNull(LegacyWorldgenAndDataBridge.HugeMushroomFeatureConfiguration.CODEC);
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/entity/EntityType",
                "boatFactory",
                "(Ljava/util/function/Supplier;)Lnet/minecraft/world/entity/EntityType$EntityFactory;"
        ));
        assertNotNull(LegacyVanillaTypesBridge.boatFactory(() -> null));
        assertNotNull(LegacyVanillaTypesBridge.chestBoatFactory(() -> null));
        assertTrue(LegacyCapabilitiesAndRegistryBridge.PieceBeardifierModifier.class.isInterface());
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/core/registries/codec/RegistryCodecs",
                "homogeneousList",
                "(Lnet/minecraft/resources/ResourceKey;)Lcom/mojang/serialization/Codec;"
        ));
        var fluidProps = LegacyCapabilitiesAndRegistryBridge.FluidType.Properties.create()
                .motionScale(0.014D)
                .canHydrate(false)
                .canConvertToSource(false)
                .canPushEntity(true);
        assertNotNull(fluidProps);
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/item/CreativeModeTab$Builder",
                "withTabsBefore",
                "([Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/world/item/CreativeModeTab$Builder;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/item/crafting/RecipeType",
                "simple",
                "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/world/item/crafting/RecipeType;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/entity/MobCategory",
                "valueOf",
                "(Ljava/lang/String;)Lnet/minecraft/world/entity/MobCategory;"
        ));
        assertEquals(net.minecraft.world.entity.MobCategory.MONSTER,
                LegacyFabricApiBridge.safeMobCategoryValueOf("VAMPIRISM_VAMPIRE"));
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.Tags.Items.INGOTS_NETHERITE);
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.Tags.Biomes.IS_MAGICAL);
        assertNotNull(LegacyWorldgenAndDataBridge.CaveCarverConfiguration.CODEC);
        assertTrue(net.minecraft.world.level.levelgen.carver.WorldCarver.class.isAssignableFrom(
                LegacyWorldgenAndDataBridge.LegacyAbstractWorldCarver.class
        ));
        var noise = LegacyWorldgenAndDataBridge.NoiseParameters.toNormalNoise(
                new LegacyWorldgenAndDataBridge.NoiseParameters(0, 1.0D)
        );
        assertNotNull(noise);
        assertTrue(net.minecraft.world.level.levelgen.feature.stateproviders.NoiseProvider.class.isAssignableFrom(
                LegacyWorldgenAndDataBridge.LegacyNoiseProvider.class
        ));
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/world/item/ItemStackTemplate",
                "(Lnet/minecraft/core/Holder;I)V"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/item/ItemStackTemplate",
                "getOrDefault",
                "(Ljava/util/function/Supplier;Ljava/lang/Object;)Ljava/lang/Object;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/core/registries/codec/RegistryFileCodec",
                "create",
                "(Lnet/minecraft/resources/ResourceKey;Lcom/mojang/serialization/Codec;Z)Lnet/minecraft/core/registries/codec/RegistryFileCodec;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/core/registries/codec/RegistryFixedCodec",
                "create",
                "(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/registries/codec/RegistryFixedCodec;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/core/NonNullList",
                "codecOf",
                "(Lcom/mojang/serialization/Codec;)Lcom/mojang/serialization/Codec;"
        ));
        assertNotNull(LegacyVanillaTypesBridge.nonNullListCodec(com.mojang.serialization.Codec.STRING));
        var newRegEvent = new LegacyModBusEventsBridge.NewRegistryEvent();
        var customKey = net.minecraft.resources.ResourceKey.<String>createRegistryKey(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("testmod", "custom_entries")
        );
        var customReg = new LegacyModBusEventsBridge.RegistryBuilder<>(customKey).sync(true).create();
        assertNotNull(customReg);
        newRegEvent.register(customReg);
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/world/level/saveddata/maps/MapDecorationType",
                "(Lnet/minecraft/resources/Identifier;ZIZZ)V"
        ));
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/world/level/block/entity/BlockEntityType",
                "(Lnet/minecraft/world/level/block/entity/BlockEntityType$BlockEntitySupplier;[Lnet/minecraft/world/level/block/Block;)V"
        ));
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/client/KeyMapping",
                "(Ljava/lang/String;Lio/github/mcbridge/shim/forge/LegacyClientExtensionsAndGuiBridge$IKeyConflictContext;Lcom/mojang/blaze3d/platform/InputConstants$Key;Lnet/minecraft/client/KeyMapping$Category;)V"
        ));
        // Forward-referenced DeferredRegister ordering: regA references empty ref holder backed by regB registered later
        var orderBus = LegacyEventBusBridge.getOrCreateModBus("ordermod");
        var regA = LegacyDeferredRegisterBridge.DeferredRegister.create(customKey, "ordermod");
        var refKey = net.minecraft.resources.ResourceKey.<String>createRegistryKey(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("ordermod", "comps")
        );
        var regB = LegacyDeferredRegisterBridge.DeferredRegister.create(refKey, "ordermod");
        var emptyRef = LegacyDeferredRegisterBridge.DeferredHolder.<String, String>create(
                refKey, net.minecraft.resources.Identifier.fromNamespaceAndPath("ordermod", "late_entry")
        );
        var regAHolder = regA.register("first", () -> "resolved:" + emptyRef.get());
        regB.register("late_entry", () -> "ok_comp");
        regA.register(orderBus);
        regB.register(orderBus);
        LegacyDeferredRegisterBridge.DeferredRegister.flushPending(orderBus);
        assertEquals("resolved:ok_comp", regAHolder.get());
        assertNotNull(reg.resolveMethodRedirect(
                "net/neoforged/neoforge/common/loot/LootModifier",
                "codecStart",
                "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/Products$P1;"
        ));
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.SimpleFluidContent.CODEC);
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.SimpleFluidContent.STREAM_CODEC);
        assertEquals(0, LegacyCapabilitiesAndRegistryBridge.SimpleFluidContent.EMPTY.getAmount());
        assertNotNull(reg.resolveFieldRedirect(
                "net/minecraft/world/level/levelgen/densityfunction/DensityFunction",
                "HOLDER_HELPER_CODEC",
                "Lcom/mojang/serialization/Codec;"
        ));
        assertNotNull(reg.resolveFieldRedirect(
                "net/minecraft/world/level/storage/loot/parameters/LootContextParamSets",
                "REGISTRY",
                "Lcom/google/common/collect/BiMap;"
        ));
    }

    public static final class SampleDiBean {
        public final net.minecraft.world.item.Rarity rarity = LegacyFabricApiBridge.safeRarityValueOf("TWILIGHTFOREST_TWILIGHT");
    }

    private static byte[] minimalStaticAutowiredProbeClass(String internalName) {
        var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        var fv = cw.visitField(org.objectweb.asm.Opcodes.ACC_PRIVATE | org.objectweb.asm.Opcodes.ACC_STATIC,
                "injected", "Ljava/lang/String;", null, null);
        fv.visitAnnotation("Ltamaized/beanification/Autowired;", true).visitEnd();
        fv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] minimalSimpleCodecProbeClass(String internalName) {
        var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, internalName, null,
                "net/minecraft/world/level/block/Block", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "makeCodec", "(Ljava/util/function/Function;)Lcom/mojang/serialization/MapCodec;", null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC, internalName,
                "simpleCodec", "(Ljava/util/function/Function;)Lcom/mojang/serialization/MapCodec;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] minimalDyedFieldProbeClass(String internalName) {
        var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "getBlocks", "()Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, "net/minecraft/world/level/block/Blocks",
                "WHITE_CANDLE", "Lnet/minecraft/world/level/block/Block;");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, "net/minecraft/world/item/Items",
                "LIGHT_BLUE_CONCRETE_POWDER", "Lnet/minecraft/world/item/Item;");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, "net/minecraft/world/level/block/Blocks",
                "RED_SAND", "Lnet/minecraft/world/level/block/Block;");
        mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] minimalSubclass(String internalName, String superName) {
        var cw = new org.objectweb.asm.ClassWriter(0);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, internalName, null, superName, null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] minimalResourceLocationCtorClass(String internalName) {
        var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "makeId", "()Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "net/minecraft/resources/ResourceLocation");
        mv.visitInsn(org.objectweb.asm.Opcodes.DUP);
        mv.visitLdcInsn("demo");
        mv.visitLdcInsn("path");
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/resources/ResourceLocation", "<init>", "(Ljava/lang/String;Ljava/lang/String;)V", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] minimalTernaryMerger(String internalName, String subA, String subB, ClassHierarchyIndex idx) {
        var cw = new SafeFrameClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES, idx);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "pick", "(Z" + "L" + subA + ";" + "L" + subB + ";)Ljava/lang/Object;", null, null);
        mv.visitCode();
        var elseLbl = new org.objectweb.asm.Label();
        var endLbl = new org.objectweb.asm.Label();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ILOAD, 0);
        mv.visitJumpInsn(org.objectweb.asm.Opcodes.IFEQ, elseLbl);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitJumpInsn(org.objectweb.asm.Opcodes.GOTO, endLbl);
        mv.visitLabel(elseLbl);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitLabel(endLbl);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ASTORE, 3);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static String extractConstantPoolStrings(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        var cr = new org.objectweb.asm.ClassReader(bytes);
        for (int i = 1; i < cr.getItemCount(); i++) {
            int pos = cr.getItem(i);
            if (pos > 0 && bytes[pos - 1] == 1) { // CONSTANT_Utf8
                int len = ((bytes[pos] & 0xFF) << 8) | (bytes[pos + 1] & 0xFF);
                if (pos + 2 + len <= bytes.length) {
                    sb.append(new String(bytes, pos + 2, len, StandardCharsets.UTF_8)).append('\n');
                }
            }
        }
        return sb.toString();
    }

    private static byte[] readClassBytes(String fqcn) throws Exception {
        String resource = fqcn.replace('.', '/') + ".class";
        try (InputStream in = DiscoveryHookAndShimsTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, "Missing class resource: " + resource);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            in.transferTo(out);
            return out.toByteArray();
        }
    }

    @Test
    void erlikBridgerMetadataIconAndSingleFolderIsolationWork() throws Exception {
        net.fabricmc.loader.api.ModContainer self = FabricLoader.getInstance().getModContainer("mc_bridge").orElseThrow();
        assertEquals("ErlikBridger", self.getMetadata().getName());
        assertTrue(self.getMetadata().getAuthors().stream().anyMatch(p -> "Er1ikHan".equals(p.getName())));
        assertEquals(java.util.Optional.of("assets/mc_bridge/icon.png"), self.getMetadata().getIconPath(512));
        try (InputStream icon = DiscoveryHookAndShimsTest.class.getClassLoader().getResourceAsStream("assets/mc_bridge/icon.png")) {
            assertNotNull(icon, "ErlikBridger icon.png must be bundled");
            assertTrue(icon.readAllBytes().length > 1000);
        }

        Path gameDir = Files.createTempDirectory("erlikbridger-folder-test");
        Path modsDir = Files.createDirectories(gameDir.resolve("mods"));
        Path erlikModsDir = Files.createDirectories(modsDir.resolve(io.github.mcbridge.loader.BridgeLanguageAdapter.BRIDGED_MODS_DIR_NAME));

        // Direct jars in mods/ (Fabric, Forge, NeoForge) must NEVER be collected by BridgeLanguageAdapter.
        Files.write(modsDir.resolve("ignored-direct-fabric.jar"), new byte[]{1});
        Files.write(modsDir.resolve("ignored-direct-neoforge.jar"), new byte[]{2});

        // Jars staged inside mods/erlik-mods/ (both legacy Fabric and Forge/NeoForge) must ALL be collected.
        Path stagedFabric = Files.write(erlikModsDir.resolve("legacy-fabric-1.20.1.jar"), new byte[]{3});
        Path stagedNeo = Files.write(erlikModsDir.resolve("legacy-neoforge-1.21.1.jar"), new byte[]{4});

        List<Path> collected = io.github.mcbridge.loader.BridgeLanguageAdapter.collectCandidateJars(erlikModsDir);
        assertEquals(List.of(stagedFabric, stagedNeo), collected);
        assertFalse(collected.stream().anyMatch(p -> p.getParent().equals(modsDir)));
    }

    @Test
    void passes7Through36ShimsAndTransformsWork() throws Exception {
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();

        // 1. Tool tier & tool maps (AxeItem, ShovelItem, HoeItem)
        LegacyToolAndArmorItems.LegacyTier testTier = new LegacyToolAndArmorItems.LegacyTier() {
            @Override public int getUses() { return 250; }
            @Override public float getSpeed() { return 6.0F; }
            @Override public float getAttackDamageBonus() { return 2.0F; }
            @Override public int getEnchantmentValue() { return 14; }
        };
        assertEquals(net.minecraft.tags.BlockTags.INCORRECT_FOR_IRON_TOOL, testTier.getIncorrectBlocksForDrops());
        assertNotNull(testTier.toToolMaterial());
        assertNotNull(LegacyToolAndArmorItems.LegacyAxeItem.STRIPPABLES);
        assertNotNull(LegacyToolAndArmorItems.LegacyShovelItem.FLATTENABLES);
        assertNotNull(LegacyToolAndArmorItems.LegacyHoeItem.TILLABLES);

        // 2. WeightedRandomList codec + unwrap
        var weightedList = LegacyWorldgenAndDataBridge.WeightedRandomList.create("a", "b");
        assertEquals(List.of("a", "b"), weightedList.unwrap());
        assertNotNull(LegacyWorldgenAndDataBridge.WeightedRandomList.codec(com.mojang.serialization.Codec.STRING));

        // 3. WorldCarver adapters & BuiltInRegistries.CARVER
        var caveCarver = new LegacyWorldgenAndDataBridge.LegacyCaveWorldCarver(LegacyWorldgenAndDataBridge.CaveCarverConfiguration.CODEC);
        var netherCarver = new LegacyWorldgenAndDataBridge.LegacyNetherWorldCarver(LegacyWorldgenAndDataBridge.CaveCarverConfiguration.CODEC);
        var canyonCarver = new LegacyWorldgenAndDataBridge.LegacyCanyonWorldCarver(LegacyWorldgenAndDataBridge.CanyonCarverConfiguration.CODEC);
        assertNotNull(caveCarver.liquids);
        assertNotNull(netherCarver.liquids);
        assertNotNull(canyonCarver.liquids);
        assertNotNull(LegacyWorldgenAndDataBridge.CARVER_BUILTIN_REGISTRY);
        assertNotNull(reg.resolveFieldRedirect("net/minecraft/core/registries/BuiltInRegistries", "CARVER", "Lnet/minecraft/core/Registry;"));

        // 4. StandingAndWallBlockItem & SpawnEggItem helpers
        assertTrue(net.minecraft.world.item.StandingAndWallBlockItem.class.isAssignableFrom(
                LegacyWorldgenAndDataBridge.LegacyStandingAndWallBlockItem.class
        ));
        assertTrue(net.minecraft.world.item.SpawnEggItem.class.isAssignableFrom(
                LegacyToolAndArmorItems.LegacySpawnEggItem.class
        ));
        var legacyEgg = new LegacyToolAndArmorItems.LegacySpawnEggItem(
                net.minecraft.world.entity.EntityTypes.ZOMBIE, 0x112233, 0x445566,
                LegacyToolAndArmorItems.createItemProperties()
        );
        assertEquals(net.minecraft.world.entity.EntityTypes.ZOMBIE, LegacyToolAndArmorItems.getSpawnEggType(legacyEgg, null));
        assertEquals(0x112233, LegacyToolAndArmorItems.getSpawnEggColor(legacyEgg, 0));
        assertEquals(0x445566, LegacyToolAndArmorItems.getSpawnEggColor(legacyEgg, 1));
        assertNull(LegacyToolAndArmorItems.spawnEggById(null));

        // 5. PaintingVariant, Potion, Potions field resolution, PotionUtils, Ingredient, ItemParticleOption, Noise, Cauldron, Composter, safeRegistryGet
        var painting = LegacyWorldgenAndDataBridge.createPaintingVariant(32, 16);
        assertEquals(2, painting.width());
        assertEquals(1, painting.height());
        assertNotNull(LegacyWorldgenAndDataBridge.createPotion());
        assertNotNull(LegacyWorldgenAndDataBridge.resolvePotionField("STRENGTH"));
        net.minecraft.world.item.ItemStack potionStack = LegacyWorldgenAndDataBridge.safeGetDefaultInstance(net.minecraft.world.item.Items.POTION);
        assertSame(potionStack, LegacyVanillaTypesBridge.PotionUtils.setPotion(
                potionStack, LegacyWorldgenAndDataBridge.resolvePotionField("STRENGTH")
        ));
        assertNotNull(LegacyWorldgenAndDataBridge.ingredientOf(new net.minecraft.world.item.ItemStack[]{
                LegacyWorldgenAndDataBridge.safeGetDefaultInstance(net.minecraft.world.item.Items.APPLE)
        }));
        assertNotNull(LegacyWorldgenAndDataBridge.createItemParticleOption(
                net.minecraft.core.particles.ParticleTypes.ITEM,
                LegacyWorldgenAndDataBridge.safeGetDefaultInstance(net.minecraft.world.item.Items.STICK)
        ));
        net.minecraft.util.RandomSource rng = net.minecraft.util.RandomSource.create(42L);
        var improvedNoise = new LegacyWorldgenAndDataBridge.LegacyImprovedNoise(rng);
        var perlinNoise = LegacyWorldgenAndDataBridge.LegacyPerlinNoise.create(rng, 0, 1.0D, 0.5D);
        var blendedNoise = new LegacyWorldgenAndDataBridge.LegacyBlendedNoise(rng, 1.0, 1.0, 80.0, 160.0, 8.0);
        assertEquals(0.0, improvedNoise.noise(0.0, 0.0, 0.0), 10.0);
        assertEquals(0.0, perlinNoise.getValue(0.0, 0.0, 0.0), 10.0);
        assertTrue(net.minecraft.world.level.levelgen.densityfunction.DensityFunction.class.isAssignableFrom(blendedNoise.getClass()));
        assertNotNull(LegacyWorldgenAndDataBridge.resolveCauldronInteraction("DYED_ITEM"));
        LegacyWorldgenAndDataBridge.addCompostable(0.3F, net.minecraft.world.item.Items.APPLE);
        assertEquals(0.3F, LegacyWorldgenAndDataBridge.COMPOSTABLES.getFloat(net.minecraft.world.item.Items.APPLE), 0.001F);

        // 6. MappedRegistry unbound entry fallback in safeRegistryGet
        var unboundKey = net.minecraft.resources.ResourceKey.<String>createRegistryKey(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("mc_bridge", "test_unbound_safe_get")
        );
        var mappedReg = new net.minecraft.core.MappedRegistry<>(unboundKey, com.mojang.serialization.Lifecycle.stable(), false);
        var entryId = net.minecraft.resources.Identifier.fromNamespaceAndPath("mc_bridge", "probe_entry");
        var entryKey = net.minecraft.resources.ResourceKey.create(unboundKey, entryId);
        net.minecraft.core.Registry.register(mappedReg, entryKey, "probe_ok");
        LegacyWorldgenAndDataBridge.bindUnboundMappedRegistryValues(mappedReg);
        assertEquals("probe_ok", LegacyWorldgenAndDataBridge.safeRegistryGet(mappedReg, entryId));
        assertEquals("probe_ok", LegacyWorldgenAndDataBridge.safeRegistryGet(mappedReg, entryKey));

        // 7. AttributeSupplier.Builder add(Attribute) / add(Attribute, double) & LootModifier codecs
        var attrBuilder = net.minecraft.world.entity.ai.attributes.AttributeSupplier.builder();
        LegacyWorldgenAndDataBridge.addAttributeToBuilder(attrBuilder, net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH.value());
        LegacyWorldgenAndDataBridge.addAttributeToBuilder(attrBuilder, net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED.value(), 0.25D);
        assertNotNull(attrBuilder.build());
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.LootModifier.LOOT_CONDITIONS_CODEC);
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.IGlobalLootModifier.LOOT_CONDITIONS_CODEC);

        // 8. StructureProcessor, PlacementModifier, IntProvider/FloatProvider codecs, Tree placer types
        var structProc = new LegacyWorldgenAndDataBridge.LegacyAbstractStructureProcessor() {};
        assertNotNull(structProc.codec());
        var placeMod = new LegacyWorldgenAndDataBridge.LegacyAbstractPlacementModifier() {};
        assertNotNull(placeMod.codec());
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/util/valueproviders/IntProvider", "codec",
                "(II)Lcom/mojang/serialization/Codec;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/util/valueproviders/FloatProvider", "codec",
                "(FF)Lcom/mojang/serialization/Codec;"
        ));
        assertNotNull(LegacyWorldgenAndDataBridge.createTrunkPlacerType(com.mojang.serialization.MapCodec.<net.minecraft.world.level.levelgen.feature.trunkplacers.TrunkPlacer>unit(null).codec()));
        assertNotNull(LegacyWorldgenAndDataBridge.createFoliagePlacerType(com.mojang.serialization.MapCodec.<net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer>unit(null).codec()));
        assertNotNull(LegacyWorldgenAndDataBridge.createTreeDecoratorType(com.mojang.serialization.MapCodec.<net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecorator>unit(null).codec()));
        assertNotNull(LegacyWorldgenAndDataBridge.createRootPlacerType(com.mojang.serialization.MapCodec.<net.minecraft.world.level.levelgen.feature.rootplacers.RootPlacer>unit(null).codec()));

        // 9. FuelRegistry bridge, Fabric networking v1 channel bridge, ProjectileDispenseBehavior superclass adapter
        LegacyFuelRegistryBridge.INSTANCE.add((Object) net.minecraft.world.item.Items.STICK, (Object) 100);
        assertEquals(Integer.valueOf(100), LegacyFuelRegistryBridge.INSTANCE.get(net.minecraft.world.item.Items.STICK));
        var netChannel = net.minecraft.resources.Identifier.fromNamespaceAndPath("mc_bridge", "test_v1_channel");
        assertTrue(LegacyFabricApiBridge.registerServerPlayReceiver(netChannel, (srv, plr, hnd, buf, rsp) -> {}));
        assertTrue(LegacyFabricApiBridge.registerClientPlayReceiver(netChannel, (cli, hnd, buf, rsp) -> {}));
        assertNotNull(LegacyFabricApiBridge.createS2CPacket(netChannel, net.fabricmc.fabric.api.networking.v1.FriendlyByteBufs.create()));
        assertNotNull(LegacyFabricApiBridge.createC2SPacket(netChannel, net.fabricmc.fabric.api.networking.v1.FriendlyByteBufs.create()));
        assertTrue(net.minecraft.core.dispenser.DefaultDispenseItemBehavior.class.isAssignableFrom(
                io.github.mcbridge.shim.mc.LegacyEntityBridge.AbstractProjectileDispenseBehavior.class
        ));
    }

    @Test
    void bridgeNeoForgeLifecycleRegistersContainersWithoutLoadingMinecraftClassesBeforeUnlockClassPath() throws Exception {
        byte[] lifecycleBytes;
        try (InputStream in = BridgeNeoForgeLifecycle.class.getResourceAsStream(
                "/io/github/mcbridge/shim/forge/BridgeNeoForgeLifecycle.class")) {
            assertNotNull(in);
            lifecycleBytes = in.readAllBytes();
        }
        java.util.List<String> attemptedMcLoads = new java.util.ArrayList<>();
        ClassLoader preUnlockLoader = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("net.minecraft.")) {
                    attemptedMcLoads.add(name);
                    throw new NoClassDefFoundError("Pre-unlockClassPath guard blocked: " + name);
                }
                if ("io.github.mcbridge.shim.forge.BridgeNeoForgeLifecycle".equals(name)) {
                    Class<?> existing = findLoadedClass(name);
                    if (existing == null) {
                        existing = defineClass(name, lifecycleBytes, 0, lifecycleBytes.length);
                    }
                    if (resolve) {
                        resolveClass(existing);
                    }
                    return existing;
                }
                return super.loadClass(name, resolve);
            }
        };

        Class<?> isolated = Class.forName("io.github.mcbridge.shim.forge.BridgeNeoForgeLifecycle", true, preUnlockLoader);
        var registerMethod = isolated.getDeclaredMethod("registerBridgedContainer", net.fabricmc.loader.api.ModContainer.class);
        net.fabricmc.loader.api.ModContainer self = FabricLoader.getInstance().getModContainer("mc_bridge").orElseThrow();
        registerMethod.invoke(null, self);
        assertTrue(attemptedMcLoads.isEmpty(), "BridgeNeoForgeLifecycle touched MC classes during LanguageAdapter phase: " + attemptedMcLoads);
    }

    @Test
    void keyCodeTranslationKeyModifierAndConcatenatedListViewWork() {
        var keyboard = com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD;
        var mouse = com.mojang.blaze3d.platform.InputConstants.Type.MOUSE;
        int unknown = com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue();

        assertEquals(unknown, LegacyClientShims.translateLegacyKeyCode(keyboard, -1));
        assertEquals(com.mojang.blaze3d.platform.InputConstants.KEY_A, LegacyClientShims.translateLegacyKeyCode(keyboard, 65));
        assertEquals(com.mojang.blaze3d.platform.InputConstants.KEY_R, LegacyClientShims.translateLegacyKeyCode(keyboard, 82));
        assertEquals(com.mojang.blaze3d.platform.InputConstants.KEY_Z, LegacyClientShims.translateLegacyKeyCode(keyboard, 90));
        assertEquals(com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT, LegacyClientShims.translateLegacyKeyCode(keyboard, 340));
        assertEquals(0, LegacyClientShims.translateLegacyKeyCode(keyboard, 9999));

        assertEquals(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, LegacyClientShims.translateLegacyKeyCode(mouse, 0));
        assertEquals(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT, LegacyClientShims.translateLegacyKeyCode(mouse, 1));
        assertEquals(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE, LegacyClientShims.translateLegacyKeyCode(mouse, 2));

        assertEquals(0, LegacyClientShims.clampValidKeyCode(keyboard, -1));
        assertEquals(
                com.mojang.blaze3d.platform.InputConstants.KEY_R,
                LegacyClientShims.clampValidKeyCode(keyboard, com.mojang.blaze3d.platform.InputConstants.KEY_R)
        );

        var noneName = io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.KeyModifier.NONE.getCombinedName(
                com.mojang.blaze3d.platform.InputConstants.UNKNOWN,
                () -> net.minecraft.network.chat.Component.literal("R")
        ).getString();
        assertEquals("R", noneName);

        var shiftName = io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.KeyModifier.SHIFT.getCombinedName(
                com.mojang.blaze3d.platform.InputConstants.UNKNOWN,
                () -> net.minecraft.network.chat.Component.literal("R")
        ).getString();
        assertEquals("SHIFT + R", shiftName);

        var combined = LegacyCapabilitiesAndRegistryBridge.ConcatenatedListView.of(
                List.of("a", "b"),
                null,
                List.of("c")
        );
        assertEquals(List.of("a", "b", "c"), combined);
    }

    @Test
    void jigsawBlockInfoConvertsToLegacyStructureBlockInfoAndRoundTrips() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();

        var nameId = net.minecraft.resources.Identifier.fromNamespaceAndPath("test", "name");
        var poolKey = net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.TEMPLATE_POOL,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("test", "pool")
        );
        var targetId = net.minecraft.resources.Identifier.fromNamespaceAndPath("test", "target");
        var jbi = new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.JigsawBlockInfo(
                net.minecraft.core.BlockPos.ZERO,
                net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
                net.minecraft.world.level.block.entity.JigsawBlockEntity.JointType.ALIGNED,
                nameId,
                poolKey,
                targetId,
                2,
                3
        );

        var sbi = LegacyWorldgenAndDataBridge.toLegacyStructureBlockInfo(jbi);
        assertNotNull(sbi.nbt());
        assertEquals("test:pool", LegacyWorldgenAndDataBridge.nbtGetString(sbi.nbt(), "pool"));
        assertEquals("test:name", LegacyWorldgenAndDataBridge.nbtGetString(sbi.nbt(), "name"));
        assertEquals("test:target", LegacyWorldgenAndDataBridge.nbtGetString(sbi.nbt(), "target"));
        assertEquals("aligned", LegacyWorldgenAndDataBridge.nbtGetString(sbi.nbt(), "joint"));
        assertEquals(2, LegacyWorldgenAndDataBridge.nbtGetInt(sbi.nbt(), "placement_priority"));
        assertEquals(3, LegacyWorldgenAndDataBridge.nbtGetInt(sbi.nbt(), "selection_priority"));

        var reparsed = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.JigsawBlockInfo.parse(sbi);
        assertEquals(jbi.pos(), reparsed.pos());
        assertEquals(jbi.state(), reparsed.state());
        assertEquals(jbi.jointType(), reparsed.jointType());
        assertEquals(jbi.name(), reparsed.name());
        assertEquals(jbi.pool(), reparsed.pool());
        assertEquals(jbi.target(), reparsed.target());
        assertEquals(jbi.placementPriority(), reparsed.placementPriority());
        assertEquals(jbi.selectionPriority(), reparsed.selectionPriority());
    }

    private static byte[] buildMinimalInterface(String internalName, String[] superInterfaces, Map<String, String> abstractMethods) {
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
        cw.visit(
                org.objectweb.asm.Opcodes.V17,
                org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_ABSTRACT | org.objectweb.asm.Opcodes.ACC_INTERFACE,
                internalName,
                null,
                "java/lang/Object",
                superInterfaces
        );
        for (var entry : abstractMethods.entrySet()) {
            cw.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    entry.getKey(),
                    entry.getValue(),
                    null,
                    null
            ).visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildSingleConstantEnum(String internalName, String constantName) {
        String desc = "L" + internalName + ";";
        String arrDesc = "[" + desc;
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_FRAMES | org.objectweb.asm.ClassWriter.COMPUTE_MAXS
        );
        cw.visit(
                org.objectweb.asm.Opcodes.V17,
                org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_FINAL | org.objectweb.asm.Opcodes.ACC_SUPER | org.objectweb.asm.Opcodes.ACC_ENUM,
                internalName,
                null,
                "java/lang/Enum",
                null
        );
        cw.visitField(
                org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC | org.objectweb.asm.Opcodes.ACC_FINAL | org.objectweb.asm.Opcodes.ACC_ENUM,
                constantName, desc, null, null
        ).visitEnd();
        cw.visitField(
                org.objectweb.asm.Opcodes.ACC_PRIVATE | org.objectweb.asm.Opcodes.ACC_STATIC | org.objectweb.asm.Opcodes.ACC_FINAL | org.objectweb.asm.Opcodes.ACC_SYNTHETIC,
                "$VALUES", arrDesc, null, null
        ).visitEnd();

        var init = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PRIVATE, "<init>", "(Ljava/lang/String;I)V", null, null);
        init.visitCode();
        init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        init.visitVarInsn(org.objectweb.asm.Opcodes.ILOAD, 2);
        init.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Enum", "<init>", "(Ljava/lang/String;I)V", false);
        init.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        var values = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC, "values", "()" + arrDesc, null, null);
        values.visitCode();
        values.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, internalName, "$VALUES", arrDesc);
        values.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, arrDesc, "clone", "()Ljava/lang/Object;", false);
        values.visitTypeInsn(org.objectweb.asm.Opcodes.CHECKCAST, arrDesc);
        values.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        values.visitMaxs(0, 0);
        values.visitEnd();

        var clinit = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, internalName);
        clinit.visitInsn(org.objectweb.asm.Opcodes.DUP);
        clinit.visitLdcInsn(constantName);
        clinit.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
        clinit.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, internalName, "<init>", "(Ljava/lang/String;I)V", false);
        clinit.visitFieldInsn(org.objectweb.asm.Opcodes.PUTSTATIC, internalName, constantName, desc);
        clinit.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        clinit.visitTypeInsn(org.objectweb.asm.Opcodes.ANEWARRAY, internalName);
        clinit.visitInsn(org.objectweb.asm.Opcodes.DUP);
        clinit.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
        clinit.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, internalName, constantName, desc);
        clinit.visitInsn(org.objectweb.asm.Opcodes.AASTORE);
        clinit.visitFieldInsn(org.objectweb.asm.Opcodes.PUTSTATIC, internalName, "$VALUES", arrDesc);
        clinit.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void factionApiAndVampirismRegistryCoercionProxiesAllLegacyTypes() throws Exception {
        assertEquals(0, io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.MINION_KEY_STUB.getDefaultKey().getValue());

        Map<String, byte[]> fakeApiDefs = Map.of(
                "de.teamlapen.faction.api.factions.actions.IAction", buildMinimalInterface(
                        "de/teamlapen/faction/api/factions/actions/IAction", null,
                        Map.of(
                                "factions", "()Lnet/minecraft/tags/TagKey;",
                                "getCooldown", "(Ljava/lang/Object;)I",
                                "getDescriptionId", "()Ljava/lang/String;"
                        )
                ),
                "de.teamlapen.faction.api.factions.actions.ILastingAction", buildMinimalInterface(
                        "de/teamlapen/faction/api/factions/actions/ILastingAction",
                        new String[]{"de/teamlapen/faction/api/factions/actions/IAction"},
                        Map.of("getDuration", "(Ljava/lang/Object;)I")
                ),
                "de.teamlapen.faction.api.factions.skills.ISkill", buildMinimalInterface(
                        "de/teamlapen/faction/api/factions/skills/ISkill", null,
                        Map.of(
                                "factions", "()Lnet/minecraft/tags/TagKey;",
                                "getSkillPointCost", "()I",
                                "getDescriptionId", "()Ljava/lang/String;"
                        )
                ),
                "de.teamlapen.faction.api.factions.refinements.IRefinement", buildMinimalInterface(
                        "de/teamlapen/faction/api/factions/refinements/IRefinement", null,
                        Map.of(
                                "getModifierValue", "()D",
                                "getDescriptionId", "()Ljava/lang/String;"
                        )
                ),
                "de.teamlapen.faction.api.factions.refinements.IRefinementSet$Rarity",
                buildSingleConstantEnum("de/teamlapen/faction/api/factions/refinements/IRefinementSet$Rarity", "COMMON"),
                "de.teamlapen.faction.api.factions.refinements.IRefinementSet", buildMinimalInterface(
                        "de/teamlapen/faction/api/factions/refinements/IRefinementSet", null,
                        Map.of(
                                "getColor", "()I",
                                "getRarity", "()Lde/teamlapen/faction/api/factions/refinements/IRefinementSet$Rarity;",
                                "getFaction", "()Lnet/minecraft/tags/TagKey;"
                        )
                ),
                "de.teamlapen.faction.api.world.entities.minion.tasks.IMinionTask$IMinionTaskState", buildMinimalInterface(
                        "de/teamlapen/faction/api/world/entities/minion/tasks/IMinionTask$IMinionTaskState", null,
                        Map.of()
                ),
                "de.teamlapen.faction.api.world.entities.minion.tasks.IMinionTask", buildMinimalInterface(
                        "de/teamlapen/faction/api/world/entities/minion/tasks/IMinionTask", null,
                        Map.of(
                                "allowedFactions", "()Lnet/minecraft/tags/TagKey;",
                                "getNameId", "()Ljava/lang/String;",
                                "stateCodec", "()Lcom/mojang/serialization/Codec;"
                        )
                ),
                "de.teamlapen.vampirism.api.world.items.oil.IWeaponOil", buildMinimalInterface(
                        "de/teamlapen/vampirism/api/world/items/oil/IWeaponOil", null,
                        Map.of(
                                "getColor", "()I",
                                "getMaxDuration", "(Lnet/minecraft/world/item/ItemStack;)I",
                                "onDamage", "(Lnet/minecraft/world/item/ItemStack;FLjava/lang/Object;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;)F"
                        )
                )
        );

        ClassLoader fakeApiLoader = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = fakeApiDefs.get(name);
                if (bytes != null) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
                throw new ClassNotFoundException(name);
            }
        };

        // 1. Plain IAction
        var actionReg = net.minecraft.resources.ResourceKey.createRegistryKey(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("factionapi", "actions")
        );
        var plainAction = new io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.DefaultAction() {};
        Object coercedAction = LegacyDeferredRegisterBridge.DeferredHolder.coerceForRegistry(
                actionReg,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("werewolves", "test_action"),
                plainAction,
                fakeApiLoader
        );
        Class<?> iActionCls = Class.forName("de.teamlapen.faction.api.factions.actions.IAction", false, fakeApiLoader);
        assertTrue(iActionCls.isInstance(coercedAction));
        net.minecraft.tags.TagKey<?> actionFaction = (net.minecraft.tags.TagKey<?>) iActionCls.getMethod("factions").invoke(coercedAction);
        assertEquals("werewolves:werewolf", actionFaction.location().toString());
        assertEquals(0, iActionCls.getMethod("getCooldown", Object.class).invoke(coercedAction, new Object[]{null}));

        // 2. Lasting action
        var lastingAction = new io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.ILastingAction() {};
        Object coercedLasting = LegacyDeferredRegisterBridge.DeferredHolder.coerceForRegistry(
                actionReg,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("werewolves", "human_form"),
                lastingAction,
                fakeApiLoader
        );
        Class<?> iLastingCls = Class.forName("de.teamlapen.faction.api.factions.actions.ILastingAction", false, fakeApiLoader);
        assertTrue(iLastingCls.isInstance(coercedLasting));
        assertEquals(200, iLastingCls.getMethod("getDuration", Object.class).invoke(coercedLasting, new Object[]{null}));

        // 3. Skill
        var skillReg = net.minecraft.resources.ResourceKey.createRegistryKey(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("factionapi", "skills")
        );
        var legacySkill = new io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.VampirismSkill<>(null, true);
        Object coercedSkill = LegacyDeferredRegisterBridge.DeferredHolder.coerceForRegistry(
                skillReg,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("werewolves", "test_skill"),
                legacySkill,
                fakeApiLoader
        );
        Class<?> iSkillCls = Class.forName("de.teamlapen.faction.api.factions.skills.ISkill", false, fakeApiLoader);
        assertTrue(iSkillCls.isInstance(coercedSkill));
        assertEquals(1, iSkillCls.getMethod("getSkillPointCost").invoke(coercedSkill));

        // 4. Refinement
        var refReg = net.minecraft.resources.ResourceKey.createRegistryKey(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("factionapi", "refinement")
        );
        var legacyRef = new io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.Refinement();
        Object coercedRef = LegacyDeferredRegisterBridge.DeferredHolder.coerceForRegistry(
                refReg,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("werewolves", "test_ref"),
                legacyRef,
                fakeApiLoader
        );
        Class<?> iRefCls = Class.forName("de.teamlapen.faction.api.factions.refinements.IRefinement", false, fakeApiLoader);
        assertTrue(iRefCls.isInstance(coercedRef));
        assertEquals(0.0d, iRefCls.getMethod("getModifierValue").invoke(coercedRef));

        // 5. RefinementSet
        var refSetReg = net.minecraft.resources.ResourceKey.createRegistryKey(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("factionapi", "refinement_set")
        );
        var legacyRefSet = new io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.RefinementSet(
                io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.IRefinementSet.Rarity.COMMON,
                0x123456
        );
        Object coercedRefSet = LegacyDeferredRegisterBridge.DeferredHolder.coerceForRegistry(
                refSetReg,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("werewolves", "test_set"),
                legacyRefSet,
                fakeApiLoader
        );
        Class<?> iRefSetCls = Class.forName("de.teamlapen.faction.api.factions.refinements.IRefinementSet", false, fakeApiLoader);
        assertTrue(iRefSetCls.isInstance(coercedRefSet));
        assertEquals(0x123456, iRefSetCls.getMethod("getColor").invoke(coercedRefSet));
        assertNotNull(iRefSetCls.getMethod("getRarity").invoke(coercedRefSet));

        // 6. MinionTask
        var minionReg = net.minecraft.resources.ResourceKey.createRegistryKey(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("factionapi", "miniontasks")
        );
        var legacyTask = new io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.CollectResourcesTask<>(null, null, List.of(), null);
        Object coercedTask = LegacyDeferredRegisterBridge.DeferredHolder.coerceForRegistry(
                minionReg,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("werewolves", "collect"),
                legacyTask,
                fakeApiLoader
        );
        Class<?> iMinionCls = Class.forName("de.teamlapen.faction.api.world.entities.minion.tasks.IMinionTask", false, fakeApiLoader);
        assertTrue(iMinionCls.isInstance(coercedTask));
        assertNotNull(iMinionCls.getMethod("stateCodec").invoke(coercedTask));
        assertEquals("minion_task.werewolves.collect", iMinionCls.getMethod("getNameId").invoke(coercedTask));

        // 7. Vampirism Oil
        var oilReg = net.minecraft.resources.ResourceKey.createRegistryKey(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("vampirism", "oil")
        );
        var silverOil = new io.github.mcbridge.shim.vampirism.LegacyVampirismBridge.WeaponOil(0xC0C0C0, 40) {};
        Object coercedOil = LegacyDeferredRegisterBridge.DeferredHolder.coerceForRegistry(
                oilReg,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("werewolves", "silver_oil"),
                silverOil,
                fakeApiLoader
        );
        Class<?> iOilCls = Class.forName("de.teamlapen.vampirism.api.world.items.oil.IWeaponOil", false, fakeApiLoader);
        assertTrue(iOilCls.isInstance(coercedOil));
        assertEquals(0xC0C0C0, iOilCls.getMethod("getColor").invoke(coercedOil));
        assertEquals(40, iOilCls.getMethod("getMaxDuration", net.minecraft.world.item.ItemStack.class).invoke(coercedOil, new Object[]{null}));
        assertEquals(7.5f, iOilCls.getMethod(
                "onDamage",
                net.minecraft.world.item.ItemStack.class,
                float.class,
                Object.class,
                net.minecraft.world.entity.LivingEntity.class,
                net.minecraft.world.entity.LivingEntity.class
        ).invoke(coercedOil, null, 7.5f, null, null, null));
    }

    @Test
    void v39AiGoalSuperclassAdaptersAndProjectileUtilWork() throws Exception {
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, new ClassHierarchyIndex(null));

        // 1. Transform synthetic RangedCrossbowAttackGoal subclass using widened Mob + ProjectileUtil(Predicate)
        byte[] rawProbe = minimalCrossbowGoalSubclass("com/example/TestHunterCrossbowGoal");
        assertTrue(pipeline.referencesLegacyApi(rawProbe));
        ClassTransformPipeline.TransformResult res = pipeline.transformClass(rawProbe);
        assertTrue(res.modified());
        assertFalse(res.frameFallbackUsed());

        String cp = extractConstantPoolStrings(res.bytes());
        assertTrue(cp.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyRangedCrossbowAttackGoal"),
                "Superclass & super calls must rewrite to LegacyRangedCrossbowAttackGoal");
        assertTrue(cp.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge"),
                "ProjectileUtil.getWeaponHoldingHand(Predicate) must redirect to LegacyEntityBridge");

        // Verify superName rewritten on class header
        var cr = new org.objectweb.asm.ClassReader(res.bytes());
        assertEquals("io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyRangedCrossbowAttackGoal", cr.getSuperName());

        // 2. Direct API & adapter instantiation checks
        var goal = new io.github.mcbridge.shim.mc.LegacyEntityBridge.LegacyRangedCrossbowAttackGoal<>(
                (net.minecraft.world.entity.Mob) null, 1.0D, 8.0F
        );
        assertFalse(goal.canUse());
        assertNotNull(io.github.mcbridge.shim.mc.LegacyEntityBridge.LegacyRangedCrossbowAttackGoal.PATHFINDING_DELAY_RANGE);
        assertEquals(
                net.minecraft.world.InteractionHand.MAIN_HAND,
                io.github.mcbridge.shim.mc.LegacyEntityBridge.getWeaponHoldingHand(null, item -> true)
        );
        var selector = new net.minecraft.world.entity.ai.goal.GoalSelector();
        assertEquals(0L, io.github.mcbridge.shim.mc.LegacyEntityBridge.getRunningGoals(selector).count());
        assertNotNull(io.github.mcbridge.shim.mc.LegacyEntityBridge.toTargetSelector(e -> true));

        // 3. Registry redirects and constructor factories
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/world/entity/ai/goal/FollowOwnerGoal",
                "(Lnet/minecraft/world/entity/TamableAnimal;DFFZ)V"
        ));
        assertNotNull(reg.resolveConstructorFactory(
                "net/minecraft/world/entity/ai/goal/target/NonTameRandomTargetGoal",
                "(Lnet/minecraft/world/entity/TamableAnimal;Ljava/lang/Class;ZLjava/util/function/Predicate;)V"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/entity/ai/goal/GoalSelector",
                "getRunningGoals",
                "()Ljava/util/stream/Stream;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/entity/ai/goal/target/NearestAttackableTargetGoal",
                "vampirism$ignoreLineOfSight",
                "()V"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/entity/projectile/ProjectileUtil",
                "getWeaponHoldingHand",
                "(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Predicate;)Lnet/minecraft/world/InteractionHand;"
        ));

        // 4. Access widener contains the 4 new AI goal entries
        try (InputStream in = DiscoveryHookAndShimsTest.class.getClassLoader().getResourceAsStream("mc_bridge.accesswidener")) {
            assertNotNull(in);
            String aw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(aw.contains("net/minecraft/world/entity/ai/goal/RangedCrossbowAttackGoal$CrossbowState"));
            assertTrue(aw.contains("net/minecraft/world/entity/ai/goal/GoalSelector\tavailableGoals"));
            assertTrue(aw.contains("net/minecraft/world/entity/ai/goal/target/TargetGoal\tmustSee"));
        }
    }

    private static byte[] minimalCrossbowGoalSubclass(String internalName) {
        var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, internalName, null,
                "net/minecraft/world/entity/ai/goal/RangedCrossbowAttackGoal", null);

        var init = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>",
                "(Lnet/minecraft/world/entity/PathfinderMob;DF)V", null, null);
        init.visitCode();
        init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        init.visitVarInsn(org.objectweb.asm.Opcodes.DLOAD, 2);
        init.visitVarInsn(org.objectweb.asm.Opcodes.FLOAD, 4);
        init.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/world/entity/ai/goal/RangedCrossbowAttackGoal", "<init>",
                "(Lnet/minecraft/world/entity/Mob;DF)V", false);
        init.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        var canUse = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "canUse", "()Z", null, null);
        canUse.visitCode();
        canUse.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        canUse.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/world/entity/ai/goal/RangedCrossbowAttackGoal", "canUse", "()Z", false);
        canUse.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        canUse.visitMaxs(0, 0);
        canUse.visitEnd();

        var getMob = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "getMob",
                "()Lnet/minecraft/world/entity/Mob;", null, null);
        getMob.visitCode();
        getMob.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        getMob.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD,
                "net/minecraft/world/entity/ai/goal/RangedCrossbowAttackGoal",
                "mob", "Lnet/minecraft/world/entity/Mob;");
        getMob.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        getMob.visitMaxs(0, 0);
        getMob.visitEnd();

        var hand = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "hand", "(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Predicate;)Lnet/minecraft/world/InteractionHand;",
                null, null);
        hand.visitCode();
        hand.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        hand.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        hand.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "net/minecraft/world/entity/projectile/ProjectileUtil",
                "getWeaponHoldingHand",
                "(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Predicate;)Lnet/minecraft/world/InteractionHand;",
                false);
        hand.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        hand.visitMaxs(0, 0);
        hand.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void v40AccessWidenerAndEntityCompatWork() throws Exception {
        // 1. Real Fabric AW verification: TargetingConditions(boolean) was private; subclassing it directly proves AW works
        var combatConditions = new net.minecraft.world.entity.ai.targeting.TargetingConditions(true) {};
        assertNotNull(combatConditions);

        // 2. Entity.hurtMarked -> needsSync (both direct and subclass) & FenceGateBlock.openSound/closeSound
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex idx = new ClassHierarchyIndex(null);
        byte[] customEntityProbe = minimalSubclass("com/example/CustomV40Entity", "net/minecraft/world/entity/Entity");
        idx.indexClassBytes(customEntityProbe);
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, idx);

        byte[] raw = minimalHurtMarkedAndFenceGateProbe("com/example/V40HurtAndGateProbe");
        assertTrue(pipeline.referencesLegacyApi(raw));
        ClassTransformPipeline.TransformResult res = pipeline.transformClass(raw);
        assertTrue(res.modified());
        assertFalse(res.frameFallbackUsed());
        String cp = extractConstantPoolStrings(res.bytes());
        assertTrue(cp.contains("needsSync"), "hurtMarked must rewrite to needsSync");
        assertFalse(cp.contains("hurtMarked"), "hurtMarked must be absent after transform");
        assertTrue(cp.contains("getFenceGateOpenSound"));
        assertTrue(cp.contains("getFenceGateCloseSound"));

        // 3. Direct helper runtime checks & registry lookups
        var animState = new net.minecraft.world.entity.AnimationState();
        animState.start(42);
        assertEquals(42, io.github.mcbridge.shim.mc.LegacyEntityBridge.getAnimationStartTick(animState));
        var walkState = new net.minecraft.world.entity.WalkAnimationState();
        io.github.mcbridge.shim.mc.LegacyEntityBridge.setWalkOldSpeed(walkState, 0.75F);
        assertEquals(0.75F, io.github.mcbridge.shim.mc.LegacyEntityBridge.getWalkOldSpeed(walkState), 0.001F);
        assertEquals(net.minecraft.world.entity.MobCategory.MISC, io.github.mcbridge.shim.mc.LegacyEntityBridge.getMobClassification(null, false));
        assertFalse(io.github.mcbridge.shim.mc.LegacyEntityBridge.isAddedToLevel(null));
        assertEquals(0.6F, io.github.mcbridge.shim.mc.LegacyEntityBridge.getBlockFriction(null, null, null, null, null), 0.001F);

        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/entity/PathfinderMob", "getData",
                "(Ljava/util/function/Supplier;)Ljava/lang/Object;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/entity/LivingEntity", "syncData",
                "(Ljava/util/function/Supplier;)V"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/entity/projectile/ProjectileUtil", "getMobArrow",
                "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;F)Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/world/entity/ai/attributes/AttributeInstance", "invokeGetModifiersOrEmpty",
                "(Lnet/minecraft/world/entity/ai/attributes/AttributeModifier$Operation;)Ljava/util/Collection;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/server/network/ServerGamePacketListenerImpl", "send",
                "(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"
        ));

        try (InputStream in = DiscoveryHookAndShimsTest.class.getClassLoader().getResourceAsStream("mc_bridge.accesswidener")) {
            assertNotNull(in);
            String aw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(aw.contains("net/minecraft/world/entity/ai/targeting/TargetingConditions\t<init>\t(Z)V"));
            assertTrue(aw.contains("net/minecraft/world/inventory/MenuType$MenuSupplier"));
        }
    }

    private static byte[] minimalHurtMarkedAndFenceGateProbe(String internalName) {
        var cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);

        var m1 = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "mark", "(Lnet/minecraft/world/entity/Entity;Lcom/example/CustomV40Entity;)V", null, null);
        m1.visitCode();
        m1.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        m1.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        m1.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, "net/minecraft/world/entity/Entity", "hurtMarked", "Z");
        m1.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        m1.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        m1.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, "com/example/CustomV40Entity", "hurtMarked", "Z");
        m1.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        m1.visitMaxs(0, 0);
        m1.visitEnd();

        var m2 = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "sounds", "(Lnet/minecraft/world/level/block/FenceGateBlock;Z)Lnet/minecraft/sounds/SoundEvent;", null, null);
        m2.visitCode();
        var elseLbl = new org.objectweb.asm.Label();
        m2.visitVarInsn(org.objectweb.asm.Opcodes.ILOAD, 1);
        m2.visitJumpInsn(org.objectweb.asm.Opcodes.IFEQ, elseLbl);
        m2.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        m2.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/level/block/FenceGateBlock",
                "openSound", "Lnet/minecraft/sounds/SoundEvent;");
        m2.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        m2.visitLabel(elseLbl);
        m2.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        m2.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/level/block/FenceGateBlock",
                "closeSound", "Lnet/minecraft/sounds/SoundEvent;");
        m2.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        m2.visitMaxs(0, 0);
        m2.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void v41CustomModelsAssetUpgraderAndLevelBridgeWork() throws Exception {
        // 1. AssetModelUpgrader: upgradeModelJson across separate_transforms, item_layers, composite, spawn egg, and neoforge_data
        Map<String, byte[]> entries = new java.util.LinkedHashMap<>();
        entries.put("assets/demo/models/item/staff.json", """
                {
                  "parent": "minecraft:item/handheld",
                  "loader": "neoforge:separate_transforms",
                  "base": { "parent": "demo:item/staff_3d" },
                  "perspectives": {
                    "gui": { "parent": "demo:item/staff_2d" },
                    "ground": { "parent": "demo:item/staff_2d" }
                  }
                }
                """.getBytes(StandardCharsets.UTF_8));
        entries.put("assets/demo/models/item/glow_orb.json", """
                {
                  "loader": "forge:item_layers",
                  "render_types": { "minecraft:translucent": [0] },
                  "textures": {
                    "layer0": { "neoforge_data": { "light_emission": 15 }, "sprite": "demo:item/glow_orb" }
                  }
                }
                """.getBytes(StandardCharsets.UTF_8));
        entries.put("assets/demo/models/item/test_mob_spawn_egg.json", """
                {
                  "parent": "item/template_spawn_egg"
                }
                """.getBytes(StandardCharsets.UTF_8));
        entries.put("assets/demo/models/item/shield_demo.json", """
                {
                  "parent": "minecraft:item/generated",
                  "textures": { "layer0": "demo:item/shield" },
                  "overrides": [
                    { "predicate": { "blocking": 1 }, "model": "demo:item/shield_demo_blocking" }
                  ]
                }
                """.getBytes(StandardCharsets.UTF_8));
        entries.put("assets/demo/models/block/door_base.json", """
                { "parent": "minecraft:block/cube_all", "textures": { "all": "demo:block/door" } }
                """.getBytes(StandardCharsets.UTF_8));
        entries.put("assets/demo/models/block/door_composite.json", """
                {
                  "loader": "neoforge:composite",
                  "parent": "block/block",
                  "children": {
                    "main": { "parent": "demo:block/door_base" }
                  }
                }
                """.getBytes(StandardCharsets.UTF_8));

        // Must synthesize all 4 missing assets/demo/items/*.json BEFORE individual model upgrades strip loaders
        Map<String, byte[]> items = AssetModelUpgrader.synthesizeMissingItemDefinitions(entries);
        assertEquals(4, items.size());
        String staffItem = new String(items.get("assets/demo/items/staff.json"), StandardCharsets.UTF_8);
        assertTrue(staffItem.contains("\"minecraft:select\"") && staffItem.contains("\"minecraft:display_context\""));
        assertTrue(staffItem.contains("demo:item/staff_2d") && staffItem.contains("demo:item/staff_3d"));
        String eggItem = new String(items.get("assets/demo/items/test_mob_spawn_egg.json"), StandardCharsets.UTF_8);
        assertTrue(eggItem.contains("mc_bridge:legacy_spawn_egg"));
        String shieldItem = new String(items.get("assets/demo/items/shield_demo.json"), StandardCharsets.UTF_8);
        assertTrue(shieldItem.contains("minecraft:using_item"));

        String upgradedEgg = new String(AssetModelUpgrader.upgradeModelJson(
                "assets/demo/models/item/test_mob_spawn_egg.json",
                entries.get("assets/demo/models/item/test_mob_spawn_egg.json"), entries), StandardCharsets.UTF_8);
        assertTrue(upgradedEgg.contains("mc_bridge:item/template_spawn_egg"));

        String upgradedOrb = new String(AssetModelUpgrader.upgradeModelJson(
                "assets/demo/models/item/glow_orb.json",
                entries.get("assets/demo/models/item/glow_orb.json"), entries), StandardCharsets.UTF_8);
        assertFalse(upgradedOrb.contains("forge:item_layers"));
        assertTrue(upgradedOrb.contains("\"layer0\":\"demo:item/glow_orb\""));

        String upgradedComposite = new String(AssetModelUpgrader.upgradeModelJson(
                "assets/demo/models/block/door_composite.json",
                entries.get("assets/demo/models/block/door_composite.json"), entries), StandardCharsets.UTF_8);
        assertFalse(upgradedComposite.contains("neoforge:composite"));
        assertTrue(upgradedComposite.contains("\"elements\"") && upgradedComposite.contains("demo:block/door"));

        // 2. Spawn egg template model & both 16x16 PNGs exist on classpath
        try (InputStream mIn = DiscoveryHookAndShimsTest.class.getClassLoader().getResourceAsStream("assets/mc_bridge/models/item/template_spawn_egg.json");
             InputStream p1 = DiscoveryHookAndShimsTest.class.getClassLoader().getResourceAsStream("assets/mc_bridge/textures/item/spawn_egg.png");
             InputStream p2 = DiscoveryHookAndShimsTest.class.getClassLoader().getResourceAsStream("assets/mc_bridge/textures/item/spawn_egg_overlay.png")) {
            assertNotNull(mIn);
            assertNotNull(p1);
            assertNotNull(p2);
            byte[] b1 = p1.readAllBytes();
            byte[] b2 = p2.readAllBytes();
            assertTrue(b1.length > 50 && b1[0] == (byte) 0x89 && b1[1] == 'P');
            assertTrue(b2.length > 50 && b2[0] == (byte) 0x89 && b2[1] == 'P');
        }

        // 3. Level / Client / Model bridges & registry checks
        assertFalse(LegacyWorldgenAndDataBridge.isAreaLoaded(null, net.minecraft.core.BlockPos.ZERO, 4));
        assertEquals(0L, LegacyWorldgenAndDataBridge.getDayTime(null));
        assertEquals(0, LegacyWorldgenAndDataBridge.getMoonPhase(null));
        assertEquals(1.0F, LegacyWorldgenAndDataBridge.getMoonBrightness(null), 0.001F);
        assertTrue(LegacyWorldgenAndDataBridge.isDay(null));
        assertNotNull(LegacyWorldgenAndDataBridge.getLevelProfiler(null));

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        assertNotNull(reg.resolveMethodRedirect("net/minecraft/server/level/ServerLevel", "isAreaLoaded", "(Lnet/minecraft/core/BlockPos;I)Z"));
        assertNotNull(reg.resolveMethodRedirect("net/minecraft/world/level/Level", "getDayTime", "()J"));
        assertNotNull(reg.resolveMethodRedirect("net/minecraft/world/level/block/Block", "shouldRenderFace",
                "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z"));
        assertNotNull(reg.resolveConstructorFactory("net/minecraft/client/resources/model/cuboid/CuboidFace",
                "(Lnet/minecraft/core/Direction;ILjava/lang/String;Lnet/minecraft/client/resources/model/cuboid/CuboidFace$UVs;Lcom/mojang/math/Quadrant;Lio/github/mcbridge/shim/forge/LegacyClientExtensionsAndGuiBridge$ExtraFaceData;Lorg/apache/commons/lang3/mutable/MutableObject;)V"));

        // 4. Real CustomUnbakedBlockStateModel bridge & client model event types check
        assertTrue(net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel.class
                .isAssignableFrom(io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.CustomUnbakedBlockStateModel.class));
        assertNotNull(new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.RegisterBlockStateModels());
        assertNotNull(new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.RegisterItemModelsEvent());
        assertNotNull(new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.RegisterSpecialModelRendererEvent());
    }

    @Test
    void v42BlockstateFabricTypeTrimmedArmorAndStandaloneModelsWork() throws Exception {
        // 1. Blockstate upgrader converts NeoForge "type": "ns:id" to Fabric "fabric:type": "ns:id"
        String forceFieldJson = """
                {"variants":{"":{"type":"twilightforest:force_field","ambient_occlusion":false,"elements":[]}}}
                """;
        String compositeJson = """
                {"variants":{"age=0,layers=1":{"type":"neoforge:composite","models":[{"model":"demo:a"},{"model":"demo:b"}]}}}
                """;
        String upgradedFf = new String(AssetModelUpgrader.upgradeBlockstateJson(
                "assets/twilightforest/blockstates/orange_force_field.json",
                forceFieldJson.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        assertTrue(upgradedFf.contains("\"fabric:type\":\"twilightforest:force_field\""));
        assertFalse(upgradedFf.contains("\"type\":"));

        String upgradedComp = new String(AssetModelUpgrader.upgradeBlockstateJson(
                "assets/twilightforest/blockstates/blackberry_bush.json",
                compositeJson.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        assertTrue(upgradedComp.contains("\"fabric:type\":\"neoforge:composite\""));
        assertFalse(upgradedComp.contains("\"type\":"));

        // 2. neoforge:trimmed_armor decodes cleanly with ItemModels.CODEC / MAP_CODEC
        net.minecraft.client.renderer.item.ItemModels.bootstrap();
        LegacyClientShims.registerBuiltinModelExtensions();
        String trimmedJson = """
                {"type":"neoforge:trimmed_armor","base_model":{"type":"minecraft:model","model":"minecraft:item/diamond_chestplate"},"base_trim_texture":"minecraft:trims/items/chestplate_trim"}
                """;
        com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(trimmedJson);
        var parsedMapCodec = LegacyClientShims.NeoforgeTrimmedArmorItemModel.MAP_CODEC
                .decode(com.mojang.serialization.JsonOps.INSTANCE,
                        com.mojang.serialization.JsonOps.INSTANCE.getMap(el).getOrThrow())
                .getOrThrow();
        assertTrue(parsedMapCodec.baseTrimTexture().isPresent());
        var parsedItemCodec = net.minecraft.client.renderer.item.ItemModels.CODEC
                .parse(com.mojang.serialization.JsonOps.INSTANCE, el)
                .getOrThrow();
        assertInstanceOf(LegacyClientShims.NeoforgeTrimmedArmorItemModel.class, parsedItemCodec);

        // 3. ComposedModelState, StandaloneModelKey, SimpleUnbakedStandaloneModel, Lazy & Level.getPartEntities
        var state = new io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.ComposedModelState(
                net.minecraft.client.renderer.block.dispatch.BlockModelRotation.IDENTITY,
                com.mojang.math.Transformation.IDENTITY
        );
        assertNotNull(state.transformation());

        var idKey = new io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.StandaloneModelKey<>(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("demo", "jar")
        );
        var dbgKey = new io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.StandaloneModelKey<>(
                () -> "demo:lid"
        );
        assertNotNull(idKey.fabricKey());
        assertNotNull(dbgKey.fabricKey());
        var wrapper = io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.SimpleUnbakedStandaloneModel
                .simpleModelWrapper(net.minecraft.resources.Identifier.fromNamespaceAndPath("demo", "block/jar"));
        var quads = io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.SimpleUnbakedStandaloneModel
                .quadCollection(net.minecraft.resources.Identifier.fromNamespaceAndPath("demo", "item/shield"));
        var standaloneEvent = new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.ModelEvent.RegisterStandalone();
        standaloneEvent.register(idKey, wrapper);
        standaloneEvent.register(dbgKey, quads);

        var lazy = LegacyCapabilitiesAndRegistryBridge.lazyOf(() -> "ok");
        assertEquals("ok", LegacyCapabilitiesAndRegistryBridge.lazyGet(lazy));
        assertTrue(LegacyWorldgenAndDataBridge.getPartEntities(null).isEmpty());

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        assertNotNull(reg.resolveMethodRedirect("net/minecraft/world/level/Level", "getPartEntities", "()Ljava/util/Collection;"));
        assertNotNull(reg.resolveMethodRedirect("net/minecraft/client/multiplayer/ClientLevel", "dayTime", "()J"));
        assertNotNull(reg.resolveMethodRedirect("net/minecraft/client/resources/model/ModelManager", "getStandaloneModel",
                "(Lio/github/mcbridge/shim/forge/LegacyClientExtensionsAndGuiBridge$StandaloneModelKey;)Ljava/lang/Object;"));
        assertNotNull(reg.resolveMethodRedirect("net/neoforged/neoforge/common/util/Lazy", "get", "()Ljava/lang/Object;"));
    }

    @Test
    void v43IccNormalizerAtlasPalettesTrophiesMixedAtlasAndModelLayersWork() {
        // 1. Class-vs-interface opcode normalizer turns INVOKEINTERFACE MaterialBaker.get -> INVOKEVIRTUAL (isInterface=false)
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
        cw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC, "demo/MaterialBakerCaller", null, "java/lang/Object", null);
        org.objectweb.asm.MethodVisitor mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "callGet",
                "(Lnet/minecraft/client/resources/model/sprite/MaterialBaker;Lnet/minecraft/client/resources/model/sprite/Material;Lnet/minecraft/client/resources/model/ModelDebugName;)Lnet/minecraft/client/resources/model/sprite/Material$Baked;",
                null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                "net/minecraft/client/resources/model/sprite/MaterialBaker",
                "get",
                "(Lnet/minecraft/client/resources/model/sprite/Material;Lnet/minecraft/client/resources/model/ModelDebugName;)Lnet/minecraft/client/resources/model/sprite/Material$Baked;",
                true);
        mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mv.visitMaxs(3, 3);
        mv.visitEnd();
        cw.visitEnd();

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader(), reg::resolveClass);
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);
        ClassTransformPipeline.TransformResult res = pipeline.transformClass(cw.toByteArray());
        assertTrue(res.modified());

        int[] seenOpcode = {-1};
        boolean[] seenItf = {true};
        new org.objectweb.asm.ClassReader(res.bytes()).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String mName, String mDesc, boolean isInterface) {
                        if ("net/minecraft/client/resources/model/sprite/MaterialBaker".equals(owner) && "get".equals(mName)) {
                            seenOpcode[0] = opcode;
                            seenItf[0] = isInterface;
                        }
                    }
                };
            }
        }, 0);
        assertEquals(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, seenOpcode[0]);
        assertFalse(seenItf[0]);

        // 2. Strip invalid custom display_context ("twilightforest:jarred") while preserving vanilla contexts
        String trophyJson = """
                {"model":{"type":"minecraft:select","property":"minecraft:display_context","cases":[{"when":"twilightforest:jarred","model":{"type":"minecraft:model","model":"twilightforest:item/jarred"}},{"when":"gui","model":{"type":"minecraft:model","model":"twilightforest:item/gui"}}],"fallback":{"type":"minecraft:model","model":"twilightforest:item/fixed"}}}
                """;
        String upgradedTrophy = new String(AssetModelUpgrader.upgradeItemAssetJson(
                "assets/twilightforest/items/alpha_yeti_trophy.json",
                trophyJson.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        assertFalse(upgradedTrophy.contains("twilightforest:jarred"));
        assertTrue(upgradedTrophy.contains("\"gui\""));

        // 3. Upgrade legacy trim_palette -> minecraft:trim_base and permutation paths
        String atlasJson = """
                {"sources":[{"type":"minecraft:paletted_permutations","palette_key":"minecraft:trims/color_palettes/trim_palette","permutations":{"twilightforest_carminite":"twilightforest:trims/color_palettes/carminite"}}]}
                """;
        String upgradedAtlas = new String(AssetModelUpgrader.upgradeAtlasJson(
                "assets/minecraft/atlases/items.json",
                atlasJson.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        assertTrue(upgradedAtlas.contains("\"minecraft:trim_base\""));
        assertTrue(upgradedAtlas.contains("\"twilightforest:trim/carminite\""));
        assertFalse(upgradedAtlas.contains("trims/color_palettes"));

        // 4. Mixed-atlas block model copies PNG + mcmeta to block/_bridged_item/* and removes builtin/entity parent
        Map<String, byte[]> entries = new java.util.LinkedHashMap<>();
        byte[] dummyPng = new byte[]{(byte) 0x89, 'P', 'N', 'G'};
        byte[] dummyMeta = "{\"animation\":{}}".getBytes(StandardCharsets.UTF_8);
        entries.put("assets/werewolves/textures/item/note.png", dummyPng);
        entries.put("assets/werewolves/textures/item/note.png.mcmeta", dummyMeta);
        Map<String, byte[]> extraOut = new java.util.LinkedHashMap<>();
        String altarModel = """
                {"parent":"minecraft:block/block","textures":{"1":"block/stone_bricks","11":"werewolves:item/note"}}
                """;
        String upgradedAltar = new String(AssetModelUpgrader.upgradeModelJson(
                "assets/werewolves/models/block/stone_altar.json",
                altarModel.getBytes(StandardCharsets.UTF_8), entries, extraOut), StandardCharsets.UTF_8);
        assertTrue(upgradedAltar.contains("\"werewolves:block/_bridged_item/note\""));
        assertArrayEquals(dummyPng, extraOut.get("assets/werewolves/textures/block/_bridged_item/note.png"));
        assertArrayEquals(dummyMeta, extraOut.get("assets/werewolves/textures/block/_bridged_item/note.png.mcmeta"));

        String builtinItem = """
                {"parent":"builtin/entity","display":{}}
                """;
        String upgradedBuiltin = new String(AssetModelUpgrader.upgradeModelJson(
                "assets/demo/models/item/trophy.json",
                builtinItem.getBytes(StandardCharsets.UTF_8), entries, extraOut), StandardCharsets.UTF_8);
        assertFalse(upgradedBuiltin.contains("builtin/entity"));

        // 5. Smart item synthesis skips native items/* namespaces and abstract textureless templates
        Map<String, byte[]> synEntries = new java.util.LinkedHashMap<>();
        synEntries.put("assets/vampirism/items/existing.json", "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"vampirism:item/existing\"}}".getBytes(StandardCharsets.UTF_8));
        synEntries.put("assets/vampirism/models/item/double_crossbow.json", "{\"textures\":{\"particle\":\"vampirism:item/crossbow_double\"}}".getBytes(StandardCharsets.UTF_8));
        synEntries.put("assets/demo/models/item/umvuthana_mask.json", "{\"parent\":\"item/generated\"}".getBytes(StandardCharsets.UTF_8));
        synEntries.put("assets/demo/models/item/real_sword.json", "{\"parent\":\"item/handheld\",\"textures\":{\"layer0\":\"demo:item/real_sword\"}}".getBytes(StandardCharsets.UTF_8));
        Map<String, byte[]> synthesized = AssetModelUpgrader.synthesizeMissingItemDefinitions(synEntries);
        assertFalse(synthesized.containsKey("assets/vampirism/items/double_crossbow.json"));
        assertFalse(synthesized.containsKey("assets/demo/items/umvuthana_mask.json"));
        assertTrue(synthesized.containsKey("assets/demo/items/real_sword.json"));

        // 6. Model layer and renderer events invoke safely without throwing
        var layerEvt = new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.EntityRenderersEvent.RegisterLayerDefinitions();
        layerEvt.registerLayerDefinition(
                new net.minecraft.client.model.geom.ModelLayerLocation(
                        net.minecraft.resources.Identifier.fromNamespaceAndPath("mc_bridge", "test_v43_layer"), "main"),
                () -> net.minecraft.client.model.geom.builders.LayerDefinition.create(
                        new net.minecraft.client.model.geom.builders.MeshDefinition(), 16, 16));
        assertNotNull(new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.EntityRenderersEvent.RegisterRenderers());
    }

    public static final class SampleAutoSubscriber {
        static final AtomicInteger CONSTRUCT_HITS = new AtomicInteger();
        static final AtomicInteger BREAK_HITS = new AtomicInteger();

        @io.github.mcbridge.shim.forge.LegacySubscribeEvent
        public static void onConstruct(LegacyModBusEventsBridge.FMLConstructModEvent event) {
            CONSTRUCT_HITS.incrementAndGet();
        }

        @io.github.mcbridge.shim.forge.LegacySubscribeEvent
        public static void onBreak(io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.BreakBlockEvent event) {
            BREAK_HITS.incrementAndGet();
        }
    }

    @Test
    void v44EntityDataSerializersEventBusSubscribersAndTagsWork() throws Exception {
        // 1. NeoForge/Forge ENTITY_DATA_SERIALIZERS registries must be dedicated, not DATA_COMPONENT_TYPE
        assertNotSame(
                net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_TYPE,
                LegacyCapabilitiesAndRegistryBridge.NeoForgeRegistries.ENTITY_DATA_SERIALIZERS
        );
        assertNotSame(
                net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_TYPE,
                LegacyCapabilitiesAndRegistryBridge.ForgeRegistriesShim.ENTITY_DATA_SERIALIZERS.asVanillaRegistry()
        );

        // 2. DeferredRegister registers custom EntityDataSerializer into vanilla EntityDataSerializers ID table
        @SuppressWarnings({"unchecked", "rawtypes"})
        LegacyDeferredRegisterBridge.DeferredRegister<Object> serReg =
                LegacyDeferredRegisterBridge.DeferredRegister.create(
                        LegacyCapabilitiesAndRegistryBridge.NeoForgeRegistries.Keys.ENTITY_DATA_SERIALIZERS,
                        "test_v44"
                );
        var holder = serReg.register("custom_str", () ->
                net.minecraft.network.syncher.EntityDataSerializer.forValueType(
                        net.minecraft.network.codec.ByteBufCodecs.STRING_UTF8
                ));
        LegacyEventBusBridge testBus = LegacyEventBusBridge.getOrCreateModBus("test_v44_ser");
        serReg.register(testBus);
        LegacyDeferredRegisterBridge.DeferredRegister.flushPending(testBus);
        assertTrue(net.minecraft.network.syncher.EntityDataSerializers.getSerializedId(
                (net.minecraft.network.syncher.EntityDataSerializer<?>) holder.get()) >= 0);

        // 3. Legacy 1.20.1 EntityDataSerializer$ForValueType (abstract codec(), write/read only) is adapted & round-trips
        String legacySerName = "io/github/mcbridge/testv44/LegacyCustomSer";
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, legacySerName, null,
                "java/lang/Object",
                new String[]{"net/minecraft/network/syncher/EntityDataSerializer$ForValueType"});
        var ctor = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        ctor.visitMaxs(1, 1);
        ctor.visitEnd();

        var writeMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "write",
                "(Lnet/minecraft/network/FriendlyByteBuf;Ljava/lang/Object;)V", null, null);
        writeMv.visitCode();
        writeMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        writeMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        writeMv.visitTypeInsn(org.objectweb.asm.Opcodes.CHECKCAST, "java/lang/String");
        writeMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/network/FriendlyByteBuf", "writeUtf",
                "(Ljava/lang/String;)Lnet/minecraft/network/FriendlyByteBuf;", false);
        writeMv.visitInsn(org.objectweb.asm.Opcodes.POP);
        writeMv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        writeMv.visitMaxs(2, 3);
        writeMv.visitEnd();

        var readMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "read",
                "(Lnet/minecraft/network/FriendlyByteBuf;)Ljava/lang/Object;", null, null);
        readMv.visitCode();
        readMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        readMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/network/FriendlyByteBuf", "readUtf", "()Ljava/lang/String;", false);
        readMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        readMv.visitMaxs(1, 2);
        readMv.visitEnd();
        cw.visitEnd();

        byte[] legacySerBytes = cw.toByteArray();
        var serCl = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            Class<?> define() {
                return defineClass(legacySerName.replace('/', '.'), legacySerBytes, 0, legacySerBytes.length);
            }
        };
        Class<?> definedSerCls = serCl.define();
        @SuppressWarnings("unchecked")
        net.minecraft.network.syncher.EntityDataSerializer<String> rawLegacy =
                (net.minecraft.network.syncher.EntityDataSerializer<String>) definedSerCls.getDeclaredConstructor().newInstance();
        net.minecraft.network.syncher.EntityDataSerializer<String> adapted =
                LegacyVanillaTypesBridge.LegacyEntityDataSerializers.ensureRegisteredAndAdapted(rawLegacy);
        assertNotNull(adapted);
        assertTrue(net.minecraft.network.syncher.EntityDataSerializers.getSerializedId(adapted) >= 0);

        net.minecraft.network.RegistryFriendlyByteBuf rbuf = new net.minecraft.network.RegistryFriendlyByteBuf(
                io.netty.buffer.Unpooled.buffer(),
                net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(
                        net.minecraft.core.registries.BuiltInRegistries.REGISTRY)
        );
        adapted.codec().encode(rbuf, "erlik_v44");
        assertEquals("erlik_v44", adapted.codec().decode(rbuf));
        assertEquals("hello", adapted.copy("hello"));
        LegacyWorldgenAndDataBridge.writeBufCollection(rbuf, List.of("a", "b"),
                (b, s) -> b.writeUtf(s));
        assertEquals(List.of("a", "b"),
                LegacyWorldgenAndDataBridge.readBufList(rbuf, net.minecraft.network.FriendlyByteBuf::readUtf));

        // 4. @EventBusSubscriber ASM scanner handles MOD, GAME, AUTO+CLIENT and skips GatherDataEvent / empty
        List<io.github.mcbridge.metadata.ModMetadataRewriter.EventBusSubscriberEntry> scanned = new ArrayList<>();
        ClassTransformPipeline.scanEventBusSubscriberAnnotation(buildSubscriberClass(
                "com/demo/ModSub", "Lnet/minecraftforge/fml/common/Mod$EventBusSubscriber;", "MOD", null,
                "Lio/github/mcbridge/shim/forge/LegacyModBusEventsBridge$FMLConstructModEvent;", true), scanned);
        ClassTransformPipeline.scanEventBusSubscriberAnnotation(buildSubscriberClass(
                "com/demo/GameSub", "Lnet/neoforged/fml/common/EventBusSubscriber;", "GAME", null,
                "Lio/github/mcbridge/shim/forge/LegacyGameplayEventsBridge$BreakBlockEvent;", true), scanned);
        ClassTransformPipeline.scanEventBusSubscriberAnnotation(buildSubscriberClass(
                "com/demo/ClientSub", "Lnet/neoforged/fml/common/EventBusSubscriber;", null, "CLIENT",
                "Lio/github/mcbridge/shim/forge/LegacyClientEventsBridge$EntityRenderersEvent$RegisterRenderers;", true), scanned);
        ClassTransformPipeline.scanEventBusSubscriberAnnotation(buildSubscriberClass(
                "com/demo/DatagenOnly", "Lnet/neoforged/fml/common/EventBusSubscriber;", "MOD", null,
                "Lnet/neoforged/neoforge/data/event/GatherDataEvent$Client;", true), scanned);
        ClassTransformPipeline.scanEventBusSubscriberAnnotation(buildSubscriberClass(
                "com/demo/NonStaticOnly", "Lnet/neoforged/fml/common/EventBusSubscriber;", "MOD", null,
                "Lio/github/mcbridge/shim/forge/LegacyModBusEventsBridge$FMLConstructModEvent;", false), scanned);

        assertEquals(3, scanned.size());
        assertEquals("com.demo.ModSub", scanned.get(0).className());
        assertEquals("MOD", scanned.get(0).bus());
        assertEquals("BOTH", scanned.get(0).side());
        assertEquals("GAME", scanned.get(1).bus());
        assertEquals("AUTO", scanned.get(2).bus());
        assertEquals("CLIENT", scanned.get(2).side());

        // 5. registerAutoRouted splits mod-bus vs game-bus handlers and deduplicates double registration
        SampleAutoSubscriber.CONSTRUCT_HITS.set(0);
        SampleAutoSubscriber.BREAK_HITS.set(0);
        LegacyEventBusBridge autoModBus = LegacyEventBusBridge.getOrCreateModBus("test_v44_modbus");
        LegacyEventBusBridge autoGameBus = LegacyEventBusBridge.getOrCreateModBus("test_v44_gamebus");
        LegacyEventBusBridge.registerAutoRouted(SampleAutoSubscriber.class, autoModBus, autoGameBus);
        LegacyEventBusBridge.registerAutoRouted(SampleAutoSubscriber.class, autoModBus, autoGameBus);
        autoModBus.post(new LegacyModBusEventsBridge.FMLConstructModEvent());
        autoGameBus.post(new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.BreakBlockEvent(null, null, null, null));
        assertEquals(1, SampleAutoSubscriber.CONSTRUCT_HITS.get());
        assertEquals(1, SampleAutoSubscriber.BREAK_HITS.get());

        // 6. Datapack tag upgrader rewrites legacy Forge biome tags and marks removed nether carver optional
        String biomeTag = "{\"replace\":false,\"values\":[\"#forge:is_sandy\",\"#forge:is_snowy\",\"#forge:is_swamp\"]}";
        String upgradedBiomeTag = new String(
                io.github.mcbridge.transform.DatapackJsonUpgrader.upgradeDataJson(
                        "data/alexsmobs/tags/worldgen/biome/spawns_croc.json",
                        biomeTag.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(upgradedBiomeTag.contains("\"#c:is_sandy\""));
        assertTrue(upgradedBiomeTag.contains("\"#c:is_snowy\""));
        assertTrue(upgradedBiomeTag.contains("\"#c:is_swamp\""));

        String blockTag = "{\"values\":[\"#minecraft:leaves\",\"#minecraft:nether_carver_replaceables\"]}";
        String upgradedBlockTag = new String(
                io.github.mcbridge.transform.DatapackJsonUpgrader.upgradeDataJson(
                        "data/twilightforest/tags/block/druid_projectile_replaceable.json",
                        blockTag.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(upgradedBlockTag.contains("\"id\":\"#minecraft:nether_carver_replaceables\""));
        assertTrue(upgradedBlockTag.contains("\"required\":false"));

        // 7. Additional v44 EventBus listener shims: SpawnPlacementType.create, ModList.getSortedMods, InterModProcessEvent.getIMCStream
        assertTrue(LegacyCapabilitiesAndRegistryBridge
                .createSpawnPlacementType("am_leaves", (l, p, e) -> true)
                .isSpawnPositionOk(null, null, null));
        assertNotNull(LegacyFmlModLoadingContext.ModListBridge.get().getSortedMods());
        assertEquals(0L, new LegacyLifecycleEventsBridge.InterModProcessEvent().getIMCStream(s -> true).count());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void v45ClientEntityModelRenderersAndSafeRegistrationWork() throws Exception {
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader(), reg::resolveClass);
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);

        // 1a. Class extending legacy EntityModel calling super() -> adapted to LegacyEntityModel & instantiates without NoSuchMethodError
        String legacyModelClsName = "io/github/mcbridge/testv45/LegacyBombModel";
        org.objectweb.asm.ClassWriter modelCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        modelCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                legacyModelClsName, null, "net/minecraft/client/model/EntityModel", null);
        var modelCtor = modelCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        modelCtor.visitCode();
        modelCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        modelCtor.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/client/model/EntityModel", "<init>", "()V", false);
        modelCtor.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        modelCtor.visitMaxs(1, 1);
        modelCtor.visitEnd();
        modelCw.visitEnd();

        var modelRes = pipeline.transformClass(modelCw.toByteArray());
        assertTrue(modelRes.modified());
        String[] adaptedSuper = {null};
        new org.objectweb.asm.ClassReader(modelRes.bytes()).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public void visit(int v, int acc, String name, String sig, String sup, String[] itfs) {
                adaptedSuper[0] = sup;
            }
        }, 0);
        assertEquals("io/github/mcbridge/shim/mc/LegacyClientShims$LegacyEntityModel", adaptedSuper[0]);

        var dynamicLoader = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            Class<?> define(String binName, byte[] bytes) {
                return defineClass(binName, bytes, 0, bytes.length);
            }
        };
        Class<?> bombModelCls = dynamicLoader.define(legacyModelClsName.replace('/', '.'), modelRes.bytes());
        assertNotNull(bombModelCls.getDeclaredConstructor().newInstance());

        // 1b. @Mixin class extending Model calling super(Function) keeps superclass net/minecraft/client/model/Model intact
        org.objectweb.asm.ClassWriter mixinCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        mixinCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "io/github/mcbridge/testv45/SampleModelMixin", null, "net/minecraft/client/model/Model", null);
        var mixinAnn = mixinCw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        mixinAnn.visit("remap", Boolean.FALSE);
        mixinAnn.visitEnd();
        var mixinCtor = mixinCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>",
                "(Ljava/util/function/Function;)V", null, null);
        mixinCtor.visitCode();
        mixinCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mixinCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mixinCtor.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/client/model/Model", "<init>", "(Ljava/util/function/Function;)V", false);
        mixinCtor.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mixinCtor.visitMaxs(2, 2);
        mixinCtor.visitEnd();
        mixinCw.visitEnd();

        var mixinRes = pipeline.transformClass(mixinCw.toByteArray());
        String[] mixinSuper = {null};
        new org.objectweb.asm.ClassReader(mixinRes.bytes()).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public void visit(int v, int acc, String name, String sig, String sup, String[] itfs) {
                mixinSuper[0] = sup;
            }
        }, 0);
        assertEquals("net/minecraft/client/model/Model", mixinSuper[0]);

        // 2. EntityRenderers.register redirects to LegacyClientShims.registerEntityRendererSafe
        org.objectweb.asm.ClassWriter regCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        regCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "io/github/mcbridge/testv45/SampleRendererReg", null, "java/lang/Object", null);
        var regMv = regCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "reg",
                "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/client/renderer/entity/EntityRendererProvider;)V",
                null, null);
        regMv.visitCode();
        regMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        regMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        regMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "net/minecraft/client/renderer/entity/EntityRenderers", "register",
                "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/client/renderer/entity/EntityRendererProvider;)V",
                false);
        regMv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        regMv.visitMaxs(2, 2);
        regMv.visitEnd();
        regCw.visitEnd();

        var regRes = pipeline.transformClass(regCw.toByteArray());
        assertTrue(regRes.modified());
        String[] seenTarget = {null};
        new org.objectweb.asm.ClassReader(regRes.bytes()).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String name, String desc, String sig, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String own, String mn, String md, boolean itf) {
                        if ("reg".equals(name)) {
                            seenTarget[0] = own + "." + mn;
                        }
                    }
                };
            }
        }, 0);
        assertEquals("io/github/mcbridge/shim/mc/LegacyClientShims.registerEntityRendererSafe", seenTarget[0]);

        // 3. ModelPart.getAllParts() -> Stream adapter matches List size
        var emptyPart = new net.minecraft.client.model.geom.ModelPart(List.of(), Map.of());
        assertEquals(emptyPart.getAllParts().size(), LegacyClientShims.getModelPartAllPartsStream(emptyPart).count());
        assertEquals(0L, LegacyClientShims.getModelPartAllPartsStream(null).count());

        // 4. Render-state pipeline validation accepts concrete renderers and falls back on legacy abstract ones
        var ctx = new net.minecraft.client.renderer.entity.EntityRendererProvider.Context(
                null, null, null, null, null, null, null, null, null, null, null);
        var concreteEntityRenderer = new net.minecraft.client.renderer.entity.EntityRenderer<
                net.minecraft.world.entity.Entity,
                net.minecraft.client.renderer.entity.state.EntityRenderState>(ctx) {
            @Override
            public net.minecraft.client.renderer.entity.state.EntityRenderState createRenderState() {
                return new net.minecraft.client.renderer.entity.state.EntityRenderState();
            }
        };
        assertSame(concreteEntityRenderer,
                LegacyClientShims.FabricClientRenderingBridge.wrapEntityRendererProvider(c -> concreteEntityRenderer, ctx));

        String legacyErName = "io/github/mcbridge/testv45/LegacyAbstractStateEr";
        org.objectweb.asm.ClassWriter erCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        erCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                legacyErName, null, "net/minecraft/client/renderer/entity/EntityRenderer", null);
        var erCtor = erCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>",
                "(Lnet/minecraft/client/renderer/entity/EntityRendererProvider$Context;)V", null, null);
        erCtor.visitCode();
        erCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        erCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        erCtor.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/client/renderer/entity/EntityRenderer", "<init>",
                "(Lnet/minecraft/client/renderer/entity/EntityRendererProvider$Context;)V", false);
        erCtor.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        erCtor.visitMaxs(2, 2);
        erCtor.visitEnd();
        erCw.visitEnd();
        Class<?> legacyErCls = dynamicLoader.define(legacyErName.replace('/', '.'), erCw.toByteArray());
        var legacyErInstance = (net.minecraft.client.renderer.entity.EntityRenderer<
                net.minecraft.world.entity.Entity,
                net.minecraft.client.renderer.entity.state.EntityRenderState>) legacyErCls
                .getDeclaredConstructor(net.minecraft.client.renderer.entity.EntityRendererProvider.Context.class)
                .newInstance(ctx);
        var wrappedEr = LegacyClientShims.FabricClientRenderingBridge.wrapEntityRendererProvider(
                (net.minecraft.client.renderer.entity.EntityRendererProvider) c -> legacyErInstance, ctx);
        assertEquals("NoopEntityRenderer", wrappedEr.getClass().getSimpleName());

        var concreteBer = new net.minecraft.client.renderer.blockentity.BlockEntityRenderer<
                net.minecraft.world.level.block.entity.BlockEntity,
                net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState>() {
            @Override
            public net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState createRenderState() {
                return new net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState();
            }

            @Override
            public void submit(
                    net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState state,
                    com.mojang.blaze3d.vertex.PoseStack pose,
                    net.minecraft.client.renderer.SubmitNodeCollector collector,
                    net.minecraft.client.renderer.state.level.CameraRenderState camera
            ) {}
        };
        assertSame(concreteBer,
                LegacyClientShims.FabricClientRenderingBridge.wrapBlockEntityRendererProvider(c -> concreteBer, null));

        String legacyBerName = "io/github/mcbridge/testv45/LegacyIncompleteBer";
        org.objectweb.asm.ClassWriter berCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        berCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                legacyBerName, null, "java/lang/Object",
                new String[]{"net/minecraft/client/renderer/blockentity/BlockEntityRenderer"});
        var berCtor = berCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        berCtor.visitCode();
        berCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        berCtor.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        berCtor.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        berCtor.visitMaxs(1, 1);
        berCtor.visitEnd();
        berCw.visitEnd();
        Class<?> legacyBerCls = dynamicLoader.define(legacyBerName.replace('/', '.'), berCw.toByteArray());
        var legacyBerInstance = (net.minecraft.client.renderer.blockentity.BlockEntityRenderer<
                net.minecraft.world.level.block.entity.BlockEntity,
                net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState>) legacyBerCls
                .getDeclaredConstructor().newInstance();
        var wrappedBer = LegacyClientShims.FabricClientRenderingBridge.wrapBlockEntityRendererProvider(
                (net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider) c -> legacyBerInstance, null);
        assertEquals("NoopBlockEntityRenderer", wrappedBer.getClass().getSimpleName());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void v46MovedVanillaClassesEntitySynchedDataAndRuntimeBridgesWork() throws Exception {
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader(), reg::resolveClass);
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);

        // 1. Moved MC 26.3 entity/model classes + LDC class-literal detection in referencesLegacyApi
        assertEquals("net/minecraft/world/entity/animal/golem/SnowGolem",
                reg.resolveClass("net/minecraft/world/entity/animal/SnowGolem"));
        assertEquals("net/minecraft/world/entity/animal/turtle/Turtle",
                reg.resolveClass("net/minecraft/world/entity/animal/Turtle"));
        assertEquals("net/minecraft/world/entity/monster/illager/Evoker",
                reg.resolveClass("net/minecraft/world/entity/monster/Evoker"));
        assertEquals("net/minecraft/world/entity/monster/illager/Illusioner",
                reg.resolveClass("net/minecraft/world/entity/monster/Illusioner"));
        assertEquals("net/minecraft/world/entity/monster/illager/Vindicator",
                reg.resolveClass("net/minecraft/world/entity/monster/Vindicator"));
        assertEquals("net/minecraft/world/entity/monster/skeleton/WitherSkeleton",
                reg.resolveClass("net/minecraft/world/entity/monster/WitherSkeleton"));
        assertEquals("net/minecraft/client/model/object/equipment/ElytraModel",
                reg.resolveClass("net/minecraft/client/model/ElytraModel"));
        assertEquals("io/github/mcbridge/shim/mc/LegacyClientShims$LayeredDraw",
                reg.resolveClass("net/minecraft/client/gui/LayeredDraw"));

        org.objectweb.asm.ClassWriter ldcCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        ldcCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "io/github/mcbridge/testv46/SnowGolemRef", null, "java/lang/Object", null);
        var ldcMv = ldcCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "getTargetClass", "()Ljava/lang/Class;", null, null);
        ldcMv.visitCode();
        ldcMv.visitLdcInsn(org.objectweb.asm.Type.getObjectType("net/minecraft/world/entity/animal/SnowGolem"));
        ldcMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        ldcMv.visitMaxs(1, 0);
        ldcMv.visitEnd();
        ldcCw.visitEnd();

        byte[] ldcRaw = ldcCw.toByteArray();
        assertTrue(pipeline.referencesLegacyApi(ldcRaw));
        var ldcRes = pipeline.transformClass(ldcRaw);
        assertTrue(ldcRes.modified());
        String[] seenLdcType = {null};
        new org.objectweb.asm.ClassReader(ldcRes.bytes()).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitLdcInsn(Object val) {
                        if (val instanceof org.objectweb.asm.Type t) {
                            seenLdcType[0] = t.getInternalName();
                        }
                    }
                };
            }
        }, 0);
        assertEquals("net/minecraft/world/entity/animal/golem/SnowGolem", seenLdcType[0]);

        // 2. Legacy Entity / Projectile / ThrowableProjectile adapters + Parent/Child defineSynchedData(Builder) synthesis
        String parentEntName = "io/github/mcbridge/testv46/LegacyParentEnt";
        String childEntName = "io/github/mcbridge/testv46/LegacyChildEnt";
        String projName = "io/github/mcbridge/testv46/LegacyProjEnt";
        String throwName = "io/github/mcbridge/testv46/LegacyThrowEnt";

        org.objectweb.asm.ClassWriter parentCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        parentCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                parentEntName, null, "net/minecraft/world/entity/Entity", null);
        parentCw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "ACC_P", "Lnet/minecraft/network/syncher/EntityDataAccessor;", null, null).visitEnd();
        var pCtor = parentCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>",
                "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/Level;)V", null, null);
        pCtor.visitCode();
        pCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        pCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        pCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        pCtor.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "net/minecraft/world/entity/Entity",
                "<init>", "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/Level;)V", false);
        pCtor.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        pCtor.visitMaxs(3, 3);
        pCtor.visitEnd();
        var pSync = parentCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PROTECTED, "defineSynchedData", "()V", null, null);
        pSync.visitCode();
        pSync.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        pSync.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "net/minecraft/world/entity/Entity",
                "defineSynchedData", "()V", false);
        pSync.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        pSync.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, parentEntName, "entityData",
                "Lnet/minecraft/network/syncher/SynchedEntityData;");
        pSync.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, parentEntName, "ACC_P",
                "Lnet/minecraft/network/syncher/EntityDataAccessor;");
        pSync.visitIntInsn(org.objectweb.asm.Opcodes.BIPUSH, 7);
        pSync.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC, "java/lang/Integer", "valueOf",
                "(I)Ljava/lang/Integer;", false);
        pSync.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/network/syncher/SynchedEntityData", "define",
                "(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V", false);
        pSync.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        pSync.visitMaxs(3, 1);
        pSync.visitEnd();
        var pTouch = parentCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "touchOtherEntity",
                "(Lnet/minecraft/world/entity/Entity;)V", null, null);
        pTouch.visitCode();
        pTouch.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        pTouch.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        pTouch.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/Entity", "fallDistance", "D");
        pTouch.visitLdcInsn(3.5D);
        pTouch.visitInsn(org.objectweb.asm.Opcodes.DADD);
        pTouch.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, "net/minecraft/world/entity/Entity", "fallDistance", "D");
        pTouch.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        pTouch.visitMaxs(5, 2);
        pTouch.visitEnd();
        parentCw.visitEnd();

        org.objectweb.asm.ClassWriter childCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        childCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                childEntName, null, parentEntName, null);
        childCw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "ACC_C", "Lnet/minecraft/network/syncher/EntityDataAccessor;", null, null).visitEnd();
        var cSync = childCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PROTECTED, "defineSynchedData", "()V", null, null);
        cSync.visitCode();
        cSync.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        cSync.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, parentEntName, "defineSynchedData", "()V", false);
        cSync.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        cSync.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, childEntName, "entityData",
                "Lnet/minecraft/network/syncher/SynchedEntityData;");
        cSync.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, childEntName, "ACC_C",
                "Lnet/minecraft/network/syncher/EntityDataAccessor;");
        cSync.visitLdcInsn("ok");
        cSync.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/network/syncher/SynchedEntityData", "define",
                "(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V", false);
        cSync.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        cSync.visitMaxs(3, 1);
        cSync.visitEnd();
        childCw.visitEnd();

        byte[] parentRaw = parentCw.toByteArray();
        byte[] childRaw = childCw.toByteArray();
        hierarchy.indexClassBytes(parentRaw);
        hierarchy.indexClassBytes(childRaw);
        assertTrue(pipeline.referencesLegacyApi(parentRaw));
        assertTrue(pipeline.referencesLegacyApi(childRaw));

        byte[] parentX = pipeline.transformClass(parentRaw).bytes();
        byte[] childX = pipeline.transformClass(childRaw).bytes();

        var dynamicLoader = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            Class<?> define(String binName, byte[] bytes) {
                return defineClass(binName, bytes, 0, bytes.length);
            }
        };
        Class<? extends net.minecraft.world.entity.Entity> parentCls =
                (Class<? extends net.minecraft.world.entity.Entity>) dynamicLoader.define(parentEntName.replace('/', '.'), parentX);
        Class<? extends net.minecraft.world.entity.Entity> childCls =
                (Class<? extends net.minecraft.world.entity.Entity>) dynamicLoader.define(childEntName.replace('/', '.'), childX);
        assertEquals(LegacyEntityBridge.LegacyEntity.class, parentCls.getSuperclass());
        assertFalse(java.lang.reflect.Modifier.isAbstract(
                childCls.getMethod("hurtServer", net.minecraft.server.level.ServerLevel.class,
                        net.minecraft.world.damagesource.DamageSource.class, float.class).getModifiers()));

        var accP = net.minecraft.network.syncher.SynchedEntityData.defineId(
                parentCls, net.minecraft.network.syncher.EntityDataSerializers.INT);
        var accC = net.minecraft.network.syncher.SynchedEntityData.defineId(
                childCls, net.minecraft.network.syncher.EntityDataSerializers.STRING);
        parentCls.getField("ACC_P").set(null, accP);
        childCls.getField("ACC_C").set(null, accC);

        var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        var unsafe = (sun.misc.Unsafe) unsafeField.get(null);
        net.minecraft.world.entity.Entity childInst = (net.minecraft.world.entity.Entity) unsafe.allocateInstance(childCls);
        var builder = new net.minecraft.network.syncher.SynchedEntityData.Builder(childInst);
        var defMethod = childCls.getDeclaredMethod("defineSynchedData",
                net.minecraft.network.syncher.SynchedEntityData.Builder.class);
        defMethod.setAccessible(true);
        defMethod.invoke(childInst, builder);
        // Second call with the same Builder must be idempotent and never duplicate-register IDs
        LegacyEntityBridge.invokeLegacyDefineSynchedData(childInst, builder);
        var itemsField = net.minecraft.network.syncher.SynchedEntityData.Builder.class.getDeclaredField("itemsById");
        itemsField.setAccessible(true);
        var itemsById = (net.minecraft.network.syncher.SynchedEntityData.DataItem<?>[]) itemsField.get(builder);
        assertEquals(7, itemsById[accP.id()].getValue());
        assertEquals("ok", itemsById[accC.id()].getValue());
        parentCls.getMethod("touchOtherEntity", net.minecraft.world.entity.Entity.class).invoke(childInst, childInst);
        assertEquals(3.5D, childInst.fallDistance, 0.0001D);

        for (String[] pair : new String[][]{
                {projName, "net/minecraft/world/entity/projectile/Projectile",
                        "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyProjectile"},
                {throwName, "net/minecraft/world/entity/projectile/ThrowableProjectile",
                        "io/github/mcbridge/shim/mc/LegacyEntityBridge$LegacyThrowableProjectile"}
        }) {
            org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                    org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
            cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    pair[0], null, pair[1], null);
            var ctor = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PROTECTED, "<init>",
                    "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/Level;)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            ctor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            ctor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
            ctor.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, pair[1],
                    "<init>", "(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/Level;)V", false);
            ctor.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            ctor.visitMaxs(3, 3);
            ctor.visitEnd();
            cw.visitEnd();
            byte[] xBytes = pipeline.transformClass(cw.toByteArray()).bytes();
            Class<?> cls = dynamicLoader.define(pair[0].replace('/', '.'), xBytes);
            assertEquals(pair[2].replace('/', '.'), cls.getSuperclass().getName());
            assertFalse(java.lang.reflect.Modifier.isAbstract(
                    cls.getSuperclass().getDeclaredMethod("defineSynchedData",
                            net.minecraft.network.syncher.SynchedEntityData.Builder.class).getModifiers()));
        }

        // 3. Mth, Keyframe, InteractionResult, BlockPos, GameEvent field, EquipmentSlot, SpawnerData, VertexConsumer, ItemStack NBT
        org.objectweb.asm.ClassWriter rtCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        rtCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "io/github/mcbridge/testv46/RuntimeCalls", null, "java/lang/Object", null);
        var mathMv = rtCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "calc", "(F)F", null, null);
        mathMv.visitCode();
        mathMv.visitVarInsn(org.objectweb.asm.Opcodes.FLOAD, 0);
        mathMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC, "net/minecraft/util/Mth", "sin", "(F)F", false);
        mathMv.visitVarInsn(org.objectweb.asm.Opcodes.FLOAD, 0);
        mathMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC, "net/minecraft/util/Mth", "cos", "(F)F", false);
        mathMv.visitInsn(org.objectweb.asm.Opcodes.FADD);
        mathMv.visitInsn(org.objectweb.asm.Opcodes.FRETURN);
        mathMv.visitMaxs(2, 1);
        mathMv.visitEnd();

        var kfMv = rtCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "mkKeyframe", "(Lorg/joml/Vector3f;)Lnet/minecraft/client/animation/Keyframe;", null, null);
        kfMv.visitCode();
        kfMv.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "net/minecraft/client/animation/Keyframe");
        kfMv.visitInsn(org.objectweb.asm.Opcodes.DUP);
        kfMv.visitLdcInsn(1.5F);
        kfMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        kfMv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
        kfMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "net/minecraft/client/animation/Keyframe",
                "<init>", "(FLorg/joml/Vector3f;Lnet/minecraft/client/animation/AnimationChannel$Interpolation;)V", false);
        kfMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        kfMv.visitMaxs(5, 1);
        kfMv.visitEnd();

        var geMv = rtCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "eatEvent", "()Lnet/minecraft/world/level/gameevent/GameEvent;", null, null);
        geMv.visitCode();
        geMv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, "net/minecraft/world/level/gameevent/GameEvent",
                "EAT", "Lnet/minecraft/world/level/gameevent/GameEvent;");
        geMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        geMv.visitMaxs(1, 0);
        geMv.visitEnd();
        rtCw.visitEnd();

        Class<?> rtCls = dynamicLoader.define("io.github.mcbridge.testv46.RuntimeCalls",
                pipeline.transformClass(rtCw.toByteArray()).bytes());
        float sumTrig = (float) rtCls.getMethod("calc", float.class).invoke(null, 0.0F);
        assertEquals(1.0F, sumTrig, 0.0001F);
        var kf = (net.minecraft.client.animation.Keyframe) rtCls.getMethod("mkKeyframe", org.joml.Vector3f.class)
                .invoke(null, new org.joml.Vector3f(1F, 2F, 3F));
        assertEquals(1.5F, kf.timestamp());
        assertEquals(net.minecraft.world.level.gameevent.GameEvent.EAT.value(), rtCls.getMethod("eatEvent").invoke(null));

        assertEquals(net.minecraft.world.InteractionResult.SUCCESS, LegacyVanillaTypesBridge.interactionSidedSuccess(true));
        assertEquals(net.minecraft.world.InteractionResult.SUCCESS_SERVER, LegacyVanillaTypesBridge.interactionSidedSuccess(false));
        assertEquals(new net.minecraft.core.BlockPos(1, 2, 3),
                LegacyVanillaTypesBridge.blockPosOf(new net.minecraft.core.Vec3i(1, 2, 3)));
        assertEquals(net.minecraft.world.entity.EquipmentSlot.OFFHAND,
                LegacyEntityBridge.getSlotForHand(net.minecraft.world.InteractionHand.OFF_HAND));
        var spData = LegacyWorldgenAndDataBridge.createSpawnerData(net.minecraft.world.entity.EntityTypes.ZOMBIE, 10, 2, 4);
        assertEquals(net.minecraft.world.entity.EntityTypes.ZOMBIE, spData.type());

        var vc = LegacyClientShims.MultiBufferSource.immediate(null).getBuffer(null);
        assertNotNull(LegacyClientShims.vcVertex(vc, new org.joml.Matrix4f(), 1F, 2F, 3F));
        assertNotNull(LegacyClientShims.vcUv2(vc, 240));
        assertNotNull(LegacyClientShims.vcOverlayCoords(vc, 0));
        assertNotNull(LegacyClientShims.vcNormal(vc, new org.joml.Matrix3f(), 0F, 1F, 0F));
        LegacyClientShims.vcEndVertex(vc);

        var testStack = LegacyWorldgenAndDataBridge.safeGetDefaultInstance(net.minecraft.world.item.Items.STICK);
        assertFalse(LegacyVanillaTypesBridge.hasItemStackTag(testStack));
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putInt("k", 9);
        LegacyVanillaTypesBridge.setItemStackTag(testStack, tag);
        assertTrue(LegacyVanillaTypesBridge.hasItemStackTag(testStack));
        assertEquals(9, LegacyVanillaTypesBridge.getItemStackTag(testStack).getInt("k").orElse(0));
        LegacyVanillaTypesBridge.setItemStackHoverName(testStack, net.minecraft.network.chat.Component.literal("Custom"));
        assertFalse(LegacyVanillaTypesBridge.isItemEdible(net.minecraft.world.item.Items.STICK));
        testStack.set(net.minecraft.core.component.DataComponents.FOOD,
                new net.minecraft.world.food.FoodProperties(4, 0.3F, false));
        assertTrue(LegacyVanillaTypesBridge.isItemStackEdible(testStack));
        assertEquals(4, LegacyVanillaTypesBridge.getItemStackFoodProperties(testStack, null).nutrition());

        for (String rtOwner : new String[]{
                "net/minecraft/client/renderer/rendertype/RenderType",
                "net/minecraft/client/renderer/rendertype/RenderTypes"
        }) {
            var redir = reg.resolveMethodRedirect(rtOwner, "entityCutoutNoCull",
                    "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;");
            assertNotNull(redir, "Missing redirect for " + rtOwner + ".entityCutoutNoCull");
            assertEquals("io/github/mcbridge/shim/mc/LegacyClientShims", redir.owner());
            assertEquals("entityCutoutNoCull", redir.name());
        }
    }

    @Test
    void v47InheritedMethodAndFieldRedirectsAndHierarchicalModelWork() throws Exception {
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        io.github.mcbridge.transform.ClassHierarchyIndex hierarchy =
                new io.github.mcbridge.transform.ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader(), reg::resolveClass);
        hierarchy.setMethodNameResolver(reg::resolveTinyMethodName);
        io.github.mcbridge.transform.ClassTransformPipeline pipeline =
                new io.github.mcbridge.transform.ClassTransformPipeline(reg, hierarchy);

        // 1. Intermediate mod parent extending PathfinderMob and declaring addAdditionalSaveData(CompoundTag)
        org.objectweb.asm.ClassWriter parentCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        parentCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "io/github/mcbridge/testv47/ModMobParent", null, "net/minecraft/world/entity/PathfinderMob", null);
        var pSave = parentCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "addAdditionalSaveData", "(Lnet/minecraft/nbt/CompoundTag;)V", null, null);
        pSave.visitCode();
        pSave.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        pSave.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        pSave.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "net/minecraft/world/entity/PathfinderMob",
                "addAdditionalSaveData", "(Lnet/minecraft/nbt/CompoundTag;)V", false);
        pSave.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        pSave.visitLdcInsn("parentCalled");
        pSave.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        pSave.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/nbt/CompoundTag",
                "putBoolean", "(Ljava/lang/String;Z)V", false);
        pSave.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        pSave.visitMaxs(3, 2);
        pSave.visitEnd();
        parentCw.visitEnd();
        byte[] rawParent = parentCw.toByteArray();
        hierarchy.indexClassBytes(rawParent);

        // 2. Child mod entity calling inherited updateSwingTime(), isInWaterOrBubble(), getRestrictCenter(),
        //    super.hurt() (not declared on ModMobParent -> must redirect to hurtEntity), and
        //    super.addAdditionalSaveData() (declared on ModMobParent -> must invoke ModMobParent!)
        org.objectweb.asm.ClassWriter childCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        childCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "io/github/mcbridge/testv47/ModMobChild", null, "io/github/mcbridge/testv47/ModMobParent", null);
        var aiMv = childCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "runInheritedCalls", "()Z", null, null);
        aiMv.visitCode();
        aiMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        aiMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "io/github/mcbridge/testv47/ModMobChild",
                "updateSwingTime", "()V", false);
        aiMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        aiMv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
        aiMv.visitInsn(org.objectweb.asm.Opcodes.FCONST_1);
        aiMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "io/github/mcbridge/testv47/ModMobParent",
                "hurt", "(Lnet/minecraft/world/damagesource/DamageSource;F)Z", false);
        aiMv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        aiMv.visitMaxs(3, 1);
        aiMv.visitEnd();

        var cSave = childCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "addAdditionalSaveData", "(Lnet/minecraft/nbt/CompoundTag;)V", null, null);
        cSave.visitCode();
        cSave.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        cSave.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        cSave.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "io/github/mcbridge/testv47/ModMobParent",
                "addAdditionalSaveData", "(Lnet/minecraft/nbt/CompoundTag;)V", false);
        cSave.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        cSave.visitLdcInsn("childCalled");
        cSave.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        cSave.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/nbt/CompoundTag",
                "putBoolean", "(Ljava/lang/String;Z)V", false);
        cSave.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        cSave.visitMaxs(3, 2);
        cSave.visitEnd();
        childCw.visitEnd();
        byte[] rawChild = childCw.toByteArray();
        hierarchy.indexClassBytes(rawChild);

        assertTrue(pipeline.referencesLegacyApi(rawParent));
        assertTrue(pipeline.referencesLegacyApi(rawChild));

        var dynamicLoader = new Object() {
            final ClassLoader cl = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
                Class<?> define(String n, byte[] b) {
                    return defineClass(n, b, 0, b.length);
                }
            };
            Class<?> define(String n, byte[] b) {
                try {
                    return (Class<?>) cl.getClass().getDeclaredMethod("define", String.class, byte[].class).invoke(cl, n, b);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        };

        dynamicLoader.define("io.github.mcbridge.testv47.ModMobParent", pipeline.transformClass(rawParent).bytes());
        Class<?> childCls = dynamicLoader.define("io.github.mcbridge.testv47.ModMobChild", pipeline.transformClass(rawChild).bytes());

        var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        var unsafe = (sun.misc.Unsafe) unsafeField.get(null);
        Object childInst = unsafe.allocateInstance(childCls);

        assertFalse((boolean) childCls.getMethod("runInheritedCalls").invoke(childInst));
        var saveTag = new net.minecraft.nbt.CompoundTag();
        childCls.getMethod("addAdditionalSaveData", net.minecraft.nbt.CompoundTag.class).invoke(childInst, saveTag);
        assertTrue(saveTag.getBoolean("parentCalled").orElse(false), "ModMobParent.addAdditionalSaveData must not be skipped");
        assertTrue(saveTag.getBoolean("childCalled").orElse(false));

        // 3. HierarchicalModel animate, animateWalk, renderToBuffer (4-arg & 8-arg)
        var hm = new LegacyClientShims.HierarchicalModel<net.minecraft.client.renderer.entity.state.EntityRenderState>() {};
        var poseStack = new com.mojang.blaze3d.vertex.PoseStack();
        var vc = LegacyClientShims.MultiBufferSource.immediate(null).getBuffer(null);
        hm.renderToBuffer(poseStack, vc, 240, 0);
        hm.renderToBuffer(poseStack, vc, 240, 0, 1F, 1F, 1F, 1F);

        // 4. LazyOptional.resolve()
        var lazy = io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.LazyOptional.ofObject("ok");
        assertEquals("ok", lazy.resolve().orElse(null));
        assertTrue(io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.LazyOptional.empty().resolve().isEmpty());
    }

    @Test
    void v48ServerBossEventLangAssetModelAndCoreUnpackWork() throws Exception {
        assertTrue(Integer.parseInt(io.github.mcbridge.transform.ModJarTransformer.BRIDGE_FORMAT_VERSION) >= 48);

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        io.github.mcbridge.transform.ClassHierarchyIndex hierarchy =
                new io.github.mcbridge.transform.ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader(), reg::resolveClass);
        io.github.mcbridge.transform.ClassTransformPipeline pipeline =
                new io.github.mcbridge.transform.ClassTransformPipeline(reg, hierarchy);

        // 1. Subclass of ServerBossEvent calling super(Component, BossBarColor, BossBarOverlay) -> adapted to LegacyServerBossEvent
        org.objectweb.asm.ClassWriter bossSubCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        bossSubCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "io/github/mcbridge/testv48/LMBossInfoServer", null,
                "net/minecraft/server/level/ServerBossEvent", null);
        var bossCtor = bossSubCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>",
                "(Lnet/minecraft/network/chat/Component;Lnet/minecraft/world/BossEvent$BossBarColor;Lnet/minecraft/world/BossEvent$BossBarOverlay;)V",
                null, null);
        bossCtor.visitCode();
        bossCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        bossCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        bossCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        bossCtor.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        bossCtor.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/server/level/ServerBossEvent", "<init>",
                "(Lnet/minecraft/network/chat/Component;Lnet/minecraft/world/BossEvent$BossBarColor;Lnet/minecraft/world/BossEvent$BossBarOverlay;)V",
                false);
        bossCtor.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        bossCtor.visitMaxs(4, 4);
        bossCtor.visitEnd();

        // Also test direct `new ServerBossEvent(name, color, overlay)` constructor factory
        var mkBoss = bossSubCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "mkDirect",
                "(Lnet/minecraft/network/chat/Component;)Lnet/minecraft/server/level/ServerBossEvent;",
                null, null);
        mkBoss.visitCode();
        mkBoss.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "net/minecraft/server/level/ServerBossEvent");
        mkBoss.visitInsn(org.objectweb.asm.Opcodes.DUP);
        mkBoss.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mkBoss.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,
                "net/minecraft/world/BossEvent$BossBarColor", "RED", "Lnet/minecraft/world/BossEvent$BossBarColor;");
        mkBoss.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,
                "net/minecraft/world/BossEvent$BossBarOverlay", "PROGRESS", "Lnet/minecraft/world/BossEvent$BossBarOverlay;");
        mkBoss.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/server/level/ServerBossEvent", "<init>",
                "(Lnet/minecraft/network/chat/Component;Lnet/minecraft/world/BossEvent$BossBarColor;Lnet/minecraft/world/BossEvent$BossBarOverlay;)V",
                false);
        mkBoss.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mkBoss.visitMaxs(5, 1);
        mkBoss.visitEnd();
        bossSubCw.visitEnd();

        byte[] bossRaw = bossSubCw.toByteArray();
        assertTrue(pipeline.referencesLegacyApi(bossRaw));
        byte[] bossTransformed = pipeline.transformClass(bossRaw).bytes();
        var cl = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            Class<?> define(String n, byte[] b) {
                return defineClass(n, b, 0, b.length);
            }
        };
        Class<?> bossCls = cl.define("io.github.mcbridge.testv48.LMBossInfoServer", bossTransformed);
        assertEquals(LegacyEntityBridge.LegacyServerBossEvent.class, bossCls.getSuperclass());
        var bossInst = (net.minecraft.server.level.ServerBossEvent) bossCls.getDeclaredConstructor(
                net.minecraft.network.chat.Component.class,
                net.minecraft.world.BossEvent.BossBarColor.class,
                net.minecraft.world.BossEvent.BossBarOverlay.class
        ).newInstance(
                net.minecraft.network.chat.Component.literal("Possessed Paladin"),
                net.minecraft.world.BossEvent.BossBarColor.PURPLE,
                net.minecraft.world.BossEvent.BossBarOverlay.PROGRESS
        );
        assertNotNull(bossInst.getId());
        assertEquals("Possessed Paladin", bossInst.getName().getString());
        var directBoss = (net.minecraft.server.level.ServerBossEvent) bossCls
                .getMethod("mkDirect", net.minecraft.network.chat.Component.class)
                .invoke(null, net.minecraft.network.chat.Component.literal("Void Worm"));
        assertNotNull(directBoss.getId());
        assertEquals("Void Worm", directBoss.getName().getString());

        // 2. AssetModelUpgrader.upgradeLangJson repairs UTF-8 BOM + missing comma + mirrors block.<ns>.<name> <-> item.<ns>.<name>
        Map<String, byte[]> fakeEntries = new java.util.HashMap<>();
        fakeEntries.put("assets/alexsmobs/models/item/banana_peel.json", "{}".getBytes(StandardCharsets.UTF_8));
        fakeEntries.put("assets/alexsmobs/models/item/untranslated_gadget.json", "{}".getBytes(StandardCharsets.UTF_8));
        byte[] brokenLang = "\uFEFF{\n  \"block.alexsmobs.banana_peel\": \"Banana Peel\"\n  \"item.alexsmobs.crocodile_scute\": \"Crocodile Scute\"\n}".getBytes(StandardCharsets.UTF_8);
        byte[] fixedLangBytes = io.github.mcbridge.transform.AssetModelUpgrader.upgradeLangJson(
                "assets/alexsmobs/lang/en_us.json", brokenLang, fakeEntries);
        com.google.gson.JsonObject langObj = com.google.gson.JsonParser
                .parseString(new String(fixedLangBytes, StandardCharsets.UTF_8))
                .getAsJsonObject();
        assertEquals("Banana Peel", langObj.get("item.alexsmobs.banana_peel").getAsString());
        assertEquals("Banana Peel", langObj.get("block.alexsmobs.banana_peel").getAsString());
        assertEquals("Untranslated Gadget", langObj.get("item.alexsmobs.untranslated_gadget").getAsString());

        // 3. AssetModelUpgrader.upgradeModelJson fixes werewolves assets:pelt_hat, missing particle, and #missing face texture
        Map<String, byte[]> modelEntries = new java.util.HashMap<>();
        modelEntries.put("assets/werewolves/textures/item/pelt_hat.png", new byte[]{1, 2, 3});
        String peltModel = "{\"textures\":{\"0\":\"assets:pelt_hat\"},\"elements\":[{\"from\":[0,0,0],\"to\":[1,1,1],\"faces\":{\"north\":{\"texture\":\"#missing\"}}}]}";
        byte[] upgradedPelt = io.github.mcbridge.transform.AssetModelUpgrader.upgradeModelJson(
                "assets/werewolves/models/item/pelt_hat.json",
                peltModel.getBytes(StandardCharsets.UTF_8),
                modelEntries
        );
        com.google.gson.JsonObject peltObj = com.google.gson.JsonParser
                .parseString(new String(upgradedPelt, StandardCharsets.UTF_8))
                .getAsJsonObject();
        com.google.gson.JsonObject texObj = peltObj.getAsJsonObject("textures");
        assertEquals("werewolves:item/pelt_hat", texObj.get("0").getAsString());
        assertEquals("werewolves:item/pelt_hat", texObj.get("particle").getAsString());
        assertEquals("werewolves:item/pelt_hat", texObj.get("missing").getAsString());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void v49HolderDelegateNoRecursionDescriptionIdAndRuntimeLinksWork() throws Exception {
        assertTrue(Integer.parseInt(io.github.mcbridge.transform.ModJarTransformer.BRIDGE_FORMAT_VERSION) >= 49);

        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        io.github.mcbridge.transform.ClassHierarchyIndex hierarchy =
                new io.github.mcbridge.transform.ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader(), reg::resolveClass);
        hierarchy.setMethodNameResolver(reg::resolveTinyMethodName);
        io.github.mcbridge.transform.ClassTransformPipeline pipeline =
                new io.github.mcbridge.transform.ClassTransformPipeline(reg, hierarchy);

        // 1. LegacyToolAndArmorItems.getOrCreateDescriptionId reads descriptionId field without calling Item.getDescriptionId()
        net.minecraft.world.item.Item directItem = net.minecraft.world.item.Items.APPLE;
        assertEquals(directItem.getDescriptionId(),
                io.github.mcbridge.shim.mc.LegacyToolAndArmorItems.getOrCreateDescriptionId(directItem));

        net.minecraft.world.item.Item fakeRedirectItem = new net.minecraft.world.item.Item(
                new net.minecraft.world.item.Item.Properties().setId(
                        net.minecraft.resources.ResourceKey.create(
                                net.minecraft.core.registries.Registries.ITEM,
                                net.minecraft.resources.Identifier.fromNamespaceAndPath("mc_bridge", "v49_no_recurse_test")
                        )
                )
        );
        assertEquals("item.mc_bridge.v49_no_recurse_test",
                io.github.mcbridge.shim.mc.LegacyToolAndArmorItems.getOrCreateDescriptionId(fakeRedirectItem));

        // 2. Holder.getDelegate(), Holder.getData(), fallDistance:F, BlockState.canEntityDestroy,
        //    SoundManager.play, EventBus.post(Event)Z & EventBus.post(Event)Event transforms & executes cleanly
        org.objectweb.asm.ClassWriter rtCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        rtCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "io/github/mcbridge/testv49/V49RuntimeOps", null, "java/lang/Object", null);

        var delMv = rtCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "unwrapDelegate", "(Lnet/minecraft/core/Holder;)Lnet/minecraft/core/Holder;", null, null);
        delMv.visitCode();
        delMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        delMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                "net/minecraft/core/Holder", "getDelegate", "()Lnet/minecraft/core/Holder;", true);
        delMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        delMv.visitMaxs(1, 1);
        delMv.visitEnd();

        var dataMv = rtCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "readHolderData",
                "(Lnet/minecraft/core/Holder;Lnet/neoforged/neoforge/registries/datamaps/DataMapType;)Ljava/lang/Object;",
                null, null);
        dataMv.visitCode();
        dataMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        dataMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        dataMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                "net/minecraft/core/Holder", "getData",
                "(Lnet/neoforged/neoforge/registries/datamaps/DataMapType;)Ljava/lang/Object;", true);
        dataMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        dataMv.visitMaxs(2, 2);
        dataMv.visitEnd();

        var fallGetMv = rtCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "bumpFall", "(Lnet/minecraft/world/entity/Entity;F)F", null, null);
        fallGetMv.visitCode();
        fallGetMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        fallGetMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        fallGetMv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/Entity", "fallDistance", "F");
        fallGetMv.visitVarInsn(org.objectweb.asm.Opcodes.FLOAD, 1);
        fallGetMv.visitInsn(org.objectweb.asm.Opcodes.FADD);
        fallGetMv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, "net/minecraft/world/entity/Entity", "fallDistance", "F");
        fallGetMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        fallGetMv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/Entity", "fallDistance", "F");
        fallGetMv.visitInsn(org.objectweb.asm.Opcodes.FRETURN);
        fallGetMv.visitMaxs(3, 2);
        fallGetMv.visitEnd();

        var bsMv = rtCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "canDestroy",
                "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Z",
                null, null);
        bsMv.visitCode();
        bsMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        bsMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        bsMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        bsMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        bsMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/level/block/state/BlockState", "canEntityDestroy",
                "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Z",
                false);
        bsMv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        bsMv.visitMaxs(4, 4);
        bsMv.visitEnd();

        var postBoolMv = rtCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "postBool",
                "(Lnet/neoforged/bus/api/IEventBus;Lnet/neoforged/bus/api/Event;)Z",
                null, null);
        postBoolMv.visitCode();
        postBoolMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        postBoolMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        postBoolMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                "net/neoforged/bus/api/IEventBus", "post", "(Lnet/neoforged/bus/api/Event;)Z", true);
        postBoolMv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        postBoolMv.visitMaxs(2, 2);
        postBoolMv.visitEnd();

        var postEvtMv = rtCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "postEvt",
                "(Lnet/neoforged/bus/api/IEventBus;Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;",
                null, null);
        postEvtMv.visitCode();
        postEvtMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        postEvtMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        postEvtMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                "net/neoforged/bus/api/IEventBus", "post",
                "(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;", true);
        postEvtMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        postEvtMv.visitMaxs(2, 2);
        postEvtMv.visitEnd();
        rtCw.visitEnd();

        byte[] rawRt = rtCw.toByteArray();
        assertTrue(pipeline.referencesLegacyApi(rawRt));
        byte[] transformedRt = pipeline.transformClass(rawRt).bytes();
        var cl = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            Class<?> define(String n, byte[] b) {
                return defineClass(n, b, 0, b.length);
            }
        };
        Class<?> rtCls = cl.define("io.github.mcbridge.testv49.V49RuntimeOps", transformedRt);

        net.minecraft.core.Holder<String> directHolder = net.minecraft.core.Holder.direct("v49");
        assertSame(directHolder, rtCls.getMethod("unwrapDelegate", net.minecraft.core.Holder.class)
                .invoke(null, directHolder));
        assertSame(net.minecraft.world.item.Items.APPLE.builtInRegistryHolder(),
                io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.getHolderDelegate(
                        net.minecraft.world.item.Items.APPLE.builtInRegistryHolder()));
        assertNull(rtCls.getMethod("readHolderData", net.minecraft.core.Holder.class,
                io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.DataMapType.class)
                .invoke(null, directHolder, null));
        assertEquals(0.0F, (float) rtCls.getMethod("bumpFall", net.minecraft.world.entity.Entity.class, float.class)
                .invoke(null, null, 2.5F));
        assertFalse((boolean) rtCls.getMethod("canDestroy",
                net.minecraft.world.level.block.state.BlockState.class,
                net.minecraft.world.level.BlockGetter.class,
                net.minecraft.core.BlockPos.class,
                net.minecraft.world.entity.Entity.class).invoke(null, null, null, null, null));
        assertFalse(io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.CommonHooks.canEntityDestroy(
                null, null, null));
        LegacyEventBusBridge testBus = LegacyEventBusBridge.getOrCreateModBus("test_v49_bus");
        LegacyModBusEventsBridge.Event testEv = new LegacyModBusEventsBridge.Event() {};
        assertFalse((boolean) rtCls.getMethod("postBool",
                LegacyEventBusBridge.class, LegacyModBusEventsBridge.Event.class).invoke(null, testBus, testEv));
        assertSame(testEv, rtCls.getMethod("postEvt",
                LegacyEventBusBridge.class, LegacyModBusEventsBridge.Event.class).invoke(null, testBus, testEv));

        // 3. AssetModelUpgrader.upgradeLangJson repairs unclosed quote (pt_br style) and double-newline comma gap (ru_ru style)
        String brokenPtBr = "{\n  \"config.mowziesmobs.allowed_block_tags\": \"Tags de Blocos Permitidos\n\n  \"config.mowziesmobs.generation_data\": \"Controles\"\n}";
        String fixedPtBr = new String(
                io.github.mcbridge.transform.AssetModelUpgrader.upgradeLangJson(
                        "assets/mowziesmobs/lang/pt_br.json",
                        brokenPtBr.getBytes(StandardCharsets.UTF_8),
                        Map.of()
                ),
                StandardCharsets.UTF_8
        );
        com.google.gson.JsonObject ptObj = com.google.gson.JsonParser.parseString(fixedPtBr).getAsJsonObject();
        assertEquals("Tags de Blocos Permitidos", ptObj.get("config.mowziesmobs.allowed_block_tags").getAsString());
        assertEquals("Controles", ptObj.get("config.mowziesmobs.generation_data").getAsString());

        String brokenRuRu = "{\n  \"item.mowziesmobs.ice_crystal.text.1\": \"Line 1.\"\n\n  \"item.mowziesmobs.captured_grottol\": \"Grottol\",\n  \"config.mowziesmobs.umvuthi\": Умвути Птица Солнца\",\n  \"block.mowziesmobs.clawed_log\": \"Clawed Log\"\n}";
        String fixedRuRu = new String(
                io.github.mcbridge.transform.AssetModelUpgrader.upgradeLangJson(
                        "assets/mowziesmobs/lang/ru_ru.json",
                        brokenRuRu.getBytes(StandardCharsets.UTF_8),
                        Map.of()
                ),
                StandardCharsets.UTF_8
        );
        com.google.gson.JsonObject ruObj = com.google.gson.JsonParser.parseString(fixedRuRu).getAsJsonObject();
        assertEquals("Grottol", ruObj.get("item.mowziesmobs.captured_grottol").getAsString());
        assertEquals("Умвути Птица Солнца", ruObj.get("config.mowziesmobs.umvuthi").getAsString());
        assertEquals("Clawed Log", ruObj.get("item.mowziesmobs.clawed_log").getAsString());

        // 4. AssetModelUpgrader.upgradeModelJson populates particle on parentless/custom-parent item models (alexsmobs/mowziesmobs)
        String parentlessItemModel = "{\"display\":{\"gui\":{\"translation\":[0,0,0]}}}";
        com.google.gson.JsonObject fixedParentless = com.google.gson.JsonParser.parseString(
                new String(io.github.mcbridge.transform.AssetModelUpgrader.upgradeModelJson(
                        "assets/alexsmobs/models/item/skelewag_sword.json",
                        parentlessItemModel.getBytes(StandardCharsets.UTF_8),
                        Map.of()
                ), StandardCharsets.UTF_8)
        ).getAsJsonObject();
        assertEquals("minecraft:item/stick", fixedParentless.getAsJsonObject("textures").get("particle").getAsString());

        String customParentItemModel = "{\"parent\":\"mowziesmobs:item/umvuthana_mask_frame\",\"textures\":{\"layer0\":\"mowziesmobs:item/umvuthana_mask_rage\"}}";
        com.google.gson.JsonObject fixedCustomParent = com.google.gson.JsonParser.parseString(
                new String(io.github.mcbridge.transform.AssetModelUpgrader.upgradeModelJson(
                        "assets/mowziesmobs/models/item/umvuthana_mask_rage_frame.json",
                        customParentItemModel.getBytes(StandardCharsets.UTF_8),
                        Map.of("assets/mowziesmobs/textures/item/umvuthana_mask_rage.png", new byte[]{1})
                ), StandardCharsets.UTF_8)
        ).getAsJsonObject();
        assertEquals("mowziesmobs:item/umvuthana_mask_rage", fixedCustomParent.getAsJsonObject("textures").get("particle").getAsString());

        // 5. LambdaMetafactory INDY: DeferredHolder::get stays on DeferredHolder (no supertype hijack),
        //    and DefaultedRegistry::getHolder synthesizes a local static bridge without LambdaConversionException
        org.objectweb.asm.ClassWriter indyCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        indyCw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "io/github/mcbridge/testv49/V49IndyOps", null, "java/lang/Object", null);
        org.objectweb.asm.Handle metafactoryBsm = new org.objectweb.asm.Handle(
                org.objectweb.asm.Opcodes.H_INVOKESTATIC,
                "java/lang/invoke/LambdaMetafactory",
                "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",
                false
        );

        var holderIndyMv = indyCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "holderSupplier",
                "(Lnet/neoforged/neoforge/registries/DeferredHolder;)Ljava/util/function/Supplier;",
                null, null);
        holderIndyMv.visitCode();
        holderIndyMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        holderIndyMv.visitInvokeDynamicInsn(
                "get",
                "(Lnet/neoforged/neoforge/registries/DeferredHolder;)Ljava/util/function/Supplier;",
                metafactoryBsm,
                org.objectweb.asm.Type.getMethodType("()Ljava/lang/Object;"),
                new org.objectweb.asm.Handle(
                        org.objectweb.asm.Opcodes.H_INVOKEVIRTUAL,
                        "net/neoforged/neoforge/registries/DeferredHolder",
                        "get",
                        "()Ljava/lang/Object;",
                        false
                ),
                org.objectweb.asm.Type.getMethodType("()Ljava/lang/Object;")
        );
        holderIndyMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        holderIndyMv.visitMaxs(1, 1);
        holderIndyMv.visitEnd();

        var regIndyMv = indyCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "registryHolderLookup",
                "(Lnet/minecraft/core/DefaultedRegistry;)Ljava/util/function/Function;",
                null, null);
        regIndyMv.visitCode();
        regIndyMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        regIndyMv.visitInvokeDynamicInsn(
                "apply",
                "(Lnet/minecraft/core/DefaultedRegistry;)Ljava/util/function/Function;",
                metafactoryBsm,
                org.objectweb.asm.Type.getMethodType("(Ljava/lang/Object;)Ljava/lang/Object;"),
                new org.objectweb.asm.Handle(
                        org.objectweb.asm.Opcodes.H_INVOKEINTERFACE,
                        "net/minecraft/core/DefaultedRegistry",
                        "getHolder",
                        "(Lnet/minecraft/resources/ResourceKey;)Ljava/util/Optional;",
                        true
                ),
                org.objectweb.asm.Type.getMethodType("(Lnet/minecraft/resources/ResourceKey;)Ljava/util/Optional;")
        );
        regIndyMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        regIndyMv.visitMaxs(1, 1);
        regIndyMv.visitEnd();
        indyCw.visitEnd();

        byte[] rawIndy = indyCw.toByteArray();
        assertTrue(pipeline.referencesLegacyApi(rawIndy));
        byte[] transformedIndy = pipeline.transformClass(rawIndy).bytes();

        java.util.List<String> declaredBridgeMethods = new java.util.ArrayList<>();
        java.util.Map<String, org.objectweb.asm.Handle> indyImplHandles = new java.util.HashMap<>();
        new org.objectweb.asm.ClassReader(transformedIndy).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                if (name.startsWith("mcbridge$indy$")) {
                    declaredBridgeMethods.add(name + desc);
                }
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitInvokeDynamicInsn(String iName, String iDesc, org.objectweb.asm.Handle bsm, Object... bsmArgs) {
                        if (bsmArgs != null && bsmArgs.length > 1 && bsmArgs[1] instanceof org.objectweb.asm.Handle h) {
                            indyImplHandles.put(name, h);
                        }
                    }
                };
            }
        }, 0);

        org.objectweb.asm.Handle holderImpl = indyImplHandles.get("holderSupplier");
        assertNotNull(holderImpl);
        assertEquals("io/github/mcbridge/shim/forge/LegacyDeferredRegisterBridge$DeferredHolder", holderImpl.getOwner());
        assertEquals("get", holderImpl.getName());

        org.objectweb.asm.Handle regImpl = indyImplHandles.get("registryHolderLookup");
        assertNotNull(regImpl);
        assertEquals("io/github/mcbridge/testv49/V49IndyOps", regImpl.getOwner());
        assertEquals("mcbridge$indy$0", regImpl.getName());
        assertEquals("(Lnet/minecraft/core/DefaultedRegistry;Lnet/minecraft/resources/ResourceKey;)Ljava/util/Optional;", regImpl.getDesc());
        assertEquals(1, declaredBridgeMethods.size());

        Class<?> indyCls = cl.define("io.github.mcbridge.testv49.V49IndyOps", transformedIndy);
        var testRegKey = net.minecraft.resources.ResourceKey.<String>createRegistryKey(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("testv49", "indy_entries")
        );
        var indyBus = LegacyEventBusBridge.getOrCreateModBus("testv49_indy_bus");
        var indyDr = LegacyDeferredRegisterBridge.DeferredRegister.create(testRegKey, "testv49");
        var indyHolder = indyDr.register("sample", () -> "v49_indy_ok");
        indyDr.register(indyBus);
        LegacyDeferredRegisterBridge.DeferredRegister.flushPending(indyBus);

        java.util.function.Supplier<?> sup = (java.util.function.Supplier<?>) indyCls
                .getMethod("holderSupplier", LegacyDeferredRegisterBridge.DeferredHolder.class)
                .invoke(null, indyHolder);
        assertEquals("v49_indy_ok", sup.get());

        java.util.function.Function<net.minecraft.resources.ResourceKey<?>, java.util.Optional<?>> fn =
                (java.util.function.Function<net.minecraft.resources.ResourceKey<?>, java.util.Optional<?>>) indyCls
                        .getMethod("registryHolderLookup", net.minecraft.core.DefaultedRegistry.class)
                        .invoke(null, net.minecraft.core.registries.BuiltInRegistries.ITEM);
        var appleOpt = fn.apply(net.minecraft.world.item.Items.APPLE.builtInRegistryHolder().key());
        assertTrue(appleOpt.isPresent());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void v50AndHolderSetAndLiveGameplayLinksWork() throws Exception {
        assertEquals("73", io.github.mcbridge.transform.ModJarTransformer.BRIDGE_FORMAT_VERSION);

        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();

        // 1. AndHolderSet<T> implements HolderSet, supports varargs HolderSet[] ctor and set intersection
        var h1 = net.minecraft.core.Holder.direct("a");
        var h2 = net.minecraft.core.Holder.direct("b");
        var h3 = net.minecraft.core.Holder.direct("c");
        net.minecraft.core.HolderSet<String> hsLeft = net.minecraft.core.HolderSet.direct(h1, h2);
        net.minecraft.core.HolderSet<String> hsRight = net.minecraft.core.HolderSet.direct(h2, h3);
        net.minecraft.core.HolderSet<String> andSet =
                new LegacyCapabilitiesAndRegistryBridge.AndHolderSet<>(hsLeft, hsRight);
        assertEquals(1, andSet.size());
        assertTrue(andSet.contains(h2));
        assertFalse(andSet.contains(h1));
        assertFalse(andSet.contains(h3));

        // 2. NeoForgeMod fluid/flight holders, Transfer ItemAccess, LazyOptional.map, SidedInvWrapper, HugeMushroom
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.NeoForgeMod.WATER_TYPE.value());
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.NeoForgeMod.LAVA_TYPE.value());
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.NeoForgeMod.CREATIVE_FLIGHT);
        var appleAccess = LegacyCapabilitiesAndRegistryBridge.ItemAccess.forStack(
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.APPLE, 3));
        assertTrue(appleAccess.getResource().is(net.minecraft.world.item.Items.APPLE));
        assertEquals(3, appleAccess.getAmount());
        assertEquals(java.util.Optional.of(2),
                LegacyCapabilitiesAndRegistryBridge.LazyOptional.ofObject("ok").map(String::length));
        assertEquals(1, LegacyCapabilitiesAndRegistryBridge.SidedInvWrapper.create(null, net.minecraft.core.Direction.UP).length);
        var mushCfg = new io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.HugeMushroomFeatureConfiguration(null, null, 4);
        assertEquals(4, mushCfg.foliageRadius());

        // 3. Transform & verify NeoForgeMod.WATER_TYPE:Holder, Entity.hasImpulse, LivingEntity.swinging,
        //    Entity.portalEntrancePos, Entity.getPersistentData, TriState.isFalse, ItemStack.canEquip, CommandSourceStack.hasPermission
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        io.github.mcbridge.transform.ClassHierarchyIndex hierarchy =
                new io.github.mcbridge.transform.ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader(), reg::resolveClass);
        hierarchy.setMethodNameResolver(reg::resolveTinyMethodName);
        io.github.mcbridge.transform.ClassTransformPipeline pipeline =
                new io.github.mcbridge.transform.ClassTransformPipeline(reg, hierarchy);

        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "io/github/mcbridge/testv50/V50RuntimeOps", null, "java/lang/Object", null);

        var waterMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "waterHolder", "()Lnet/minecraft/core/Holder;", null, null);
        waterMv.visitCode();
        waterMv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,
                "net/neoforged/neoforge/common/NeoForgeMod", "WATER_TYPE", "Lnet/minecraft/core/Holder;");
        waterMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        waterMv.visitMaxs(1, 0);
        waterMv.visitEnd();

        var impMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "setImpulse", "(Lnet/minecraft/world/entity/Entity;)Z", null, null);
        impMv.visitCode();
        impMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        impMv.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        impMv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, "net/minecraft/world/entity/Entity", "hasImpulse", "Z");
        impMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        impMv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/Entity", "hasImpulse", "Z");
        impMv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        impMv.visitMaxs(2, 1);
        impMv.visitEnd();

        var swingMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "isSwinging", "(Lnet/minecraft/world/entity/LivingEntity;)Z", null, null);
        swingMv.visitCode();
        swingMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        swingMv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/LivingEntity", "swinging", "Z");
        swingMv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        swingMv.visitMaxs(1, 1);
        swingMv.visitEnd();

        var portalMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "portalPos", "(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/core/BlockPos;", null, null);
        portalMv.visitCode();
        portalMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        portalMv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD,
                "net/minecraft/world/entity/Entity", "portalEntrancePos", "Lnet/minecraft/core/BlockPos;");
        portalMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        portalMv.visitMaxs(1, 1);
        portalMv.visitEnd();

        var pdMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "persistData", "(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/nbt/CompoundTag;", null, null);
        pdMv.visitCode();
        pdMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        pdMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/entity/Entity", "getPersistentData", "()Lnet/minecraft/nbt/CompoundTag;", false);
        pdMv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        pdMv.visitMaxs(1, 1);
        pdMv.visitEnd();

        var triMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "triFalse", "(Lnet/minecraft/util/TriState;)Z", null, null);
        triMv.visitCode();
        triMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        triMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/util/TriState", "isFalse", "()Z", false);
        triMv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        triMv.visitMaxs(1, 1);
        triMv.visitEnd();

        var eqMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "canEquip", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/entity/LivingEntity;)Z", null, null);
        eqMv.visitCode();
        eqMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        eqMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        eqMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        eqMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/item/ItemStack", "canEquip",
                "(Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/entity/LivingEntity;)Z", false);
        eqMv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        eqMv.visitMaxs(3, 3);
        eqMv.visitEnd();

        var permMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "hasPerm", "(Lnet/minecraft/commands/CommandSourceStack;I)Z", null, null);
        permMv.visitCode();
        permMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        permMv.visitVarInsn(org.objectweb.asm.Opcodes.ILOAD, 1);
        permMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/commands/CommandSourceStack", "hasPermission", "(I)Z", false);
        permMv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        permMv.visitMaxs(2, 2);
        permMv.visitEnd();
        cw.visitEnd();

        byte[] raw = cw.toByteArray();
        assertTrue(pipeline.referencesLegacyApi(raw));
        byte[] transformed = pipeline.transformClass(raw).bytes();

        java.util.List<String> rewrittenFields = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(transformed).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitFieldInsn(int op, String o, String fn, String fd) {
                        rewrittenFields.add(o + "." + fn + ":" + fd);
                    }
                };
            }
        }, 0);
        assertTrue(rewrittenFields.contains("net/minecraft/world/entity/Entity.needsSync:Z"));

        var cl = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            Class<?> define(String n, byte[] b) {
                return defineClass(n, b, 0, b.length);
            }
        };
        Class<?> rtCls = cl.define("io.github.mcbridge.testv50.V50RuntimeOps", transformed);
        assertNotNull(rtCls.getMethod("waterHolder").invoke(null));
        assertFalse((boolean) rtCls.getMethod("isSwinging", net.minecraft.world.entity.LivingEntity.class).invoke(null, new Object[]{null}));
        assertNull(rtCls.getMethod("portalPos", net.minecraft.world.entity.Entity.class).invoke(null, new Object[]{null}));
        assertNotNull(rtCls.getMethod("persistData", net.minecraft.world.entity.Entity.class).invoke(null, new Object[]{null}));
        assertTrue((boolean) rtCls.getMethod("triFalse", net.minecraft.util.TriState.class).invoke(null, net.minecraft.util.TriState.FALSE));
        assertTrue((boolean) rtCls.getMethod("canEquip",
                net.minecraft.world.item.ItemStack.class,
                net.minecraft.world.entity.EquipmentSlot.class,
                net.minecraft.world.entity.LivingEntity.class).invoke(
                null,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_HELMET),
                net.minecraft.world.entity.EquipmentSlot.HEAD,
                null
        ));
        assertFalse((boolean) rtCls.getMethod("hasPerm", net.minecraft.commands.CommandSourceStack.class, int.class)
                .invoke(null, null, 2));
    }

    @Test
    void v52SpawnEggAndClientEventBusShimsWork() throws Exception {
        // 1. DeferredSpawnEggItem with lazy supplier initially returning null
        java.util.concurrent.atomic.AtomicReference<net.minecraft.world.entity.EntityType<?>> lazyType =
                new java.util.concurrent.atomic.AtomicReference<>(null);
        var deferredEgg = new LegacyCapabilitiesAndRegistryBridge.DeferredSpawnEggItem(
                lazyType::get,
                0x112233,
                0x445566,
                LegacyToolAndArmorItems.createItemProperties()
        );
        deferredEgg.builtInRegistryHolder().bindComponents(net.minecraft.core.component.DataComponents.COMMON_ITEM_COMPONENTS);
        assertNull(deferredEgg.resolveEntityType());
        var eggStack = new net.minecraft.world.item.ItemStack(deferredEgg);
        assertNull(net.minecraft.world.item.SpawnEggItem.getType(eggStack));
        lazyType.set(net.minecraft.world.entity.EntityTypes.PIG);
        assertEquals(net.minecraft.world.entity.EntityTypes.PIG, deferredEgg.resolveEntityType());
        deferredEgg.ensureEntityDataBound(eggStack);
        assertEquals(net.minecraft.world.entity.EntityTypes.PIG, net.minecraft.world.item.SpawnEggItem.getType(eggStack));
        var freshStackAfterBind = new net.minecraft.world.item.ItemStack(deferredEgg);
        assertEquals(net.minecraft.world.entity.EntityTypes.PIG, net.minecraft.world.item.SpawnEggItem.getType(freshStackAfterBind));

        // 2. createSpawnEggItem preserves colors and SpawnEggItem.getType
        var directEgg = LegacyToolAndArmorItems.createSpawnEggItem(
                net.minecraft.world.entity.EntityTypes.PIG,
                0x112233,
                0x445566,
                LegacyToolAndArmorItems.createItemProperties()
        );
        assertEquals(0x112233, LegacyToolAndArmorItems.getSpawnEggColor(directEgg, 0));
        assertEquals(0x445566, LegacyToolAndArmorItems.getSpawnEggColor(directEgg, 1));
        assertEquals(net.minecraft.world.entity.EntityTypes.PIG, LegacyToolAndArmorItems.getSpawnEggType(directEgg, null));

        // 3. EntityRenderersEvent.AddLayers renderers field, getEntityModels, and getContext
        var modLayer = new net.minecraft.client.model.geom.ModelLayerLocation(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("mc_bridge", "test_v52_layer"),
                "main"
        );
        LegacyClientShims.FabricClientRenderingBridge.registerModelLayer(
                modLayer,
                () -> net.minecraft.client.model.geom.builders.LayerDefinition.create(
                        new net.minecraft.client.model.geom.builders.MeshDefinition(), 32, 32
                )
        );
        var addLayers = new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.EntityRenderersEvent.AddLayers();
        var renderersField = addLayers.getClass().getDeclaredField("renderers");
        renderersField.setAccessible(true);
        assertTrue(renderersField.get(addLayers) instanceof java.util.Map<?, ?>);
        var modelSet = addLayers.getEntityModels();
        assertNotNull(modelSet);
        assertNotNull(modelSet.bakeLayer(modLayer));
        assertNotNull(addLayers.getContext());

        // 4. VanillaGuiLayers.VEHICLE_HEALTH & ItemBlockRenderTypes overloads
        assertEquals(
                net.minecraft.resources.Identifier.withDefaultNamespace("vehicle_health"),
                io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.VanillaGuiLayers.VEHICLE_HEALTH
        );
        LegacyClientShims.ItemBlockRenderTypes.setRenderLayer((net.minecraft.world.level.block.Block) null, null);
        LegacyClientShims.ItemBlockRenderTypes.setRenderLayer((net.minecraft.world.level.material.Fluid) null, null);

        // 5. PlayerModel ear/cloak round-trip shims
        Object dummyModel = new Object();
        var defaultEar = LegacyClientShims.getPlayerModelEar(dummyModel);
        assertNotNull(defaultEar);
        var customEar = new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), java.util.Map.of());
        LegacyClientShims.setPlayerModelEar(dummyModel, customEar);
        assertSame(customEar, LegacyClientShims.getPlayerModelEar(dummyModel));

        var customCloak = new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), java.util.Map.of());
        LegacyClientShims.setPlayerModelCloak(dummyModel, customCloak);
        assertSame(customCloak, LegacyClientShims.getPlayerModelCloak(dummyModel));
    }

    @Test
    void resolveModsDirHonorsFabricModsFolderPropertyAndSelfJarFallback(
            @org.junit.jupiter.api.io.TempDir Path tempDir
    ) throws Exception {
        String prev = System.getProperty("fabric.modsFolder");
        try {
            Path gameDir = tempDir.resolve(".minecraft");
            Path clusterMods = tempDir.resolve("clusters").resolve("26.3 Fabric").resolve("mods");
            Files.createDirectories(gameDir);
            Files.createDirectories(clusterMods);

            System.setProperty("fabric.modsFolder", clusterMods.toString());
            assertEquals(clusterMods.normalize(), BridgeCoordinator.resolveModsDir(gameDir));
            assertEquals(clusterMods.normalize(), LegacyCapabilitiesAndRegistryBridge.FMLPaths.MODSDIR.get().normalize());

            System.clearProperty("fabric.modsFolder");
            Path selfJarParent = tempDir.resolve("custom-mods");
            Files.createDirectories(selfJarParent.resolve("erlik-mods"));
            assertEquals(
                    selfJarParent.toAbsolutePath().normalize(),
                    BridgeCoordinator.resolveModsDir(gameDir, selfJarParent)
            );

            Path noErlikParent = tempDir.resolve("plain-dir");
            Files.createDirectories(noErlikParent);
            assertEquals(
                    gameDir.resolve("mods"),
                    BridgeCoordinator.resolveModsDir(gameDir, noErlikParent)
            );
        } finally {
            if (prev == null) {
                System.clearProperty("fabric.modsFolder");
            } else {
                System.setProperty("fabric.modsFolder", prev);
            }
        }
    }

    @Test
    void upgradeLangJsonHandlesVeryLongStringsWithoutStackOverflow() {
        String longLore = "A".repeat(12000) + "\\\"quoted\\\" " + "B".repeat(4000);
        String validLong = "{\n  \"item.twilightforest.long_lore\": \"" + longLore + "\"\n}";
        byte[] validOut = AssetModelUpgrader.upgradeLangJson(
                "assets/twilightforest/lang/en_us.json",
                validLong.getBytes(StandardCharsets.UTF_8),
                Map.of()
        );
        var validObj = com.google.gson.JsonParser.parseString(new String(validOut, StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(validObj.get("item.twilightforest.long_lore").getAsString().length() > 15000);

        String brokenLong = "{\n"
                + "  \"item.mod.unclosed\": \"" + longLore + "\n"
                + "  \"item.mod.no_open\": Missing Open " + "C".repeat(8000) + "\",\n"
                + "  \"item.mod.tail\": \"OK\"\n"
                + "}";
        byte[] brokenOut = AssetModelUpgrader.upgradeLangJson(
                "assets/mod/lang/en_us.json",
                brokenLong.getBytes(StandardCharsets.UTF_8),
                Map.of()
        );
        var brokenObj = com.google.gson.JsonParser.parseString(new String(brokenOut, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("OK", brokenObj.get("item.mod.tail").getAsString());
        assertTrue(brokenObj.get("item.mod.unclosed").getAsString().length() > 15000);
        assertTrue(brokenObj.get("item.mod.no_open").getAsString().startsWith("Missing Open "));
    }

    @Test
    void v54LockstepLifecycleReloadBridgeAndLegacyEntityRendererAdapterWork() throws Exception {
        // 1. Cross-mod EventBus + lockstep attribute & reload bridge checks
        java.util.concurrent.atomic.AtomicBoolean reloadCalled = new java.util.concurrent.atomic.AtomicBoolean(false);
        Object legacyReload = new Object() {
            @SuppressWarnings("unused")
            public java.util.concurrent.CompletableFuture<Void> reload(
                    net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier barrier,
                    net.minecraft.server.packs.resources.ResourceManager manager,
                    net.minecraft.util.profiling.ProfilerFiller prepProfiler,
                    net.minecraft.util.profiling.ProfilerFiller applyProfiler,
                    java.util.concurrent.Executor bgExec,
                    java.util.concurrent.Executor gameExec
            ) {
                reloadCalled.set(true);
                return java.util.concurrent.CompletableFuture.completedFuture(null);
            }
        };
        var adapted = LegacyWorldgenAndDataBridge.adaptReloadListener(legacyReload);
        assertNotNull(adapted);
        var rmProxy = (net.minecraft.server.packs.resources.ResourceManager) java.lang.reflect.Proxy.newProxyInstance(
                DiscoveryHookAndShimsTest.class.getClassLoader(),
                new Class<?>[]{net.minecraft.server.packs.resources.ResourceManager.class},
                (proxy, method, args) -> {
                    if ("listResources".equals(method.getName()) && args != null && args.length == 2
                            && args[1] instanceof net.minecraft.server.packs.resources.ResourceManager.Selector sel) {
                        var id = net.minecraft.resources.Identifier.withDefaultNamespace("textures/test.png");
                        return sel.isIncluded(id) ? Map.of(id, "ok") : Map.of();
                    }
                    return Map.of();
                }
        );
        var filtered = LegacyWorldgenAndDataBridge.listResources(
                rmProxy,
                "textures",
                id -> id.getPath().endsWith(".png")
        );
        assertEquals(1, filtered.size());

        adapted.reload(
                new net.minecraft.server.packs.resources.PreparableReloadListener.SharedState(rmProxy),
                Runnable::run,
                java.util.concurrent.CompletableFuture::completedFuture,
                Runnable::run
        ).join();
        assertTrue(reloadCalled.get(), "6-arg PreparableReloadListener must be invoked via adapter");

        // 2. AddLayers.getEntityTypes + createEntityRendererContext EquipmentAssetManager non-null fallback
        var addLayers = new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.EntityRenderersEvent.AddLayers();
        assertNotNull(addLayers.getEntityTypes());
        var nullDispatcherCtx = LegacyClientShims.createEntityRendererContext(null, null, null, null, rmProxy, null, null);
        assertNotNull(nullDispatcherCtx.getEquipmentAssets());

        // 3. Wrap a legacy 6-arg EntityRenderer (without 26.3 createRenderState) and capture real geometry into SubmitNodeCollector
        String dummyClsName = "com/example/testv54/DummyLegacyGeoRenderer";
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                dummyClsName, null, "net/minecraft/client/renderer/entity/EntityRenderer", null);
        var initMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>",
                "(Lnet/minecraft/client/renderer/entity/EntityRendererProvider$Context;)V", null, null);
        initMv.visitCode();
        initMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        initMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        initMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/client/renderer/entity/EntityRenderer", "<init>",
                "(Lnet/minecraft/client/renderer/entity/EntityRendererProvider$Context;)V", false);
        initMv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        initMv.visitMaxs(0, 0);
        initMv.visitEnd();

        var renderMv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "render",
                "(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lio/github/mcbridge/shim/mc/LegacyClientShims$MultiBufferSource;I)V",
                null, null);
        renderMv.visitCode();
        renderMv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 5);
        renderMv.visitLdcInsn("textures/entity/pig/pig.png");
        renderMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "net/minecraft/resources/Identifier", "withDefaultNamespace",
                "(Ljava/lang/String;)Lnet/minecraft/resources/Identifier;", false);
        renderMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "net/minecraft/client/renderer/rendertype/RenderTypes", "entityCutout",
                "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;", false);
        renderMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                "io/github/mcbridge/shim/mc/LegacyClientShims$MultiBufferSource", "getBuffer",
                "(Lnet/minecraft/client/renderer/rendertype/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;", true);
        renderMv.visitLdcInsn(1.5F);
        renderMv.visitLdcInsn(2.5F);
        renderMv.visitLdcInsn(3.5F);
        renderMv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                "com/mojang/blaze3d/vertex/VertexConsumer", "addVertex",
                "(FFF)Lcom/mojang/blaze3d/vertex/VertexConsumer;", true);
        renderMv.visitInsn(org.objectweb.asm.Opcodes.POP);
        renderMv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        renderMv.visitMaxs(0, 0);
        renderMv.visitEnd();
        cw.visitEnd();
        byte[] rendererBytes = cw.toByteArray();

        ClassLoader dynLoader = new ClassLoader(DiscoveryHookAndShimsTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                if ("com.example.testv54.DummyLegacyGeoRenderer".equals(name)) {
                    return defineClass(name, rendererBytes, 0, rendererBytes.length);
                }
                throw new ClassNotFoundException(name);
            }
        };
        Class<?> dummyRendererCls = Class.forName("com.example.testv54.DummyLegacyGeoRenderer", true, dynLoader);
        @SuppressWarnings({"rawtypes", "unchecked"})
        net.minecraft.client.renderer.entity.EntityRendererProvider<?> provider = ctx -> {
            try {
                return (net.minecraft.client.renderer.entity.EntityRenderer) dummyRendererCls
                        .getConstructor(net.minecraft.client.renderer.entity.EntityRendererProvider.Context.class)
                        .newInstance(ctx);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };

        var wrapped = LegacyClientShims.FabricClientRenderingBridge.wrapEntityRendererProvider(provider, nullDispatcherCtx);
        assertInstanceOf(LegacyClientShims.FabricClientRenderingBridge.LegacyEntityRendererAdapter.class, wrapped);
        var adapter = (LegacyClientShims.FabricClientRenderingBridge.LegacyEntityRendererAdapter) wrapped;

        var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        var unsafe = (sun.misc.Unsafe) unsafeField.get(null);
        net.minecraft.world.entity.Entity dummyEntity =
                (net.minecraft.world.entity.Entity) unsafe.allocateInstance(net.minecraft.world.entity.decoration.ArmorStand.class);

        var renderState = adapter.createRenderState();
        renderState.entity = dummyEntity;
        renderState.entityYaw = 45.0F;
        renderState.partialTick = 0.5F;
        renderState.packedLight = 0x00F000F0;

        java.util.List<net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer> submitted =
                new java.util.ArrayList<>();
        var collector = (net.minecraft.client.renderer.SubmitNodeCollector) java.lang.reflect.Proxy.newProxyInstance(
                DiscoveryHookAndShimsTest.class.getClassLoader(),
                new Class<?>[]{net.minecraft.client.renderer.SubmitNodeCollector.class},
                (proxy, method, args) -> {
                    if ("submitCustomGeometry".equals(method.getName()) && args != null && args.length == 3
                            && args[2] instanceof net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer cgr) {
                        submitted.add(cgr);
                    }
                    return null;
                }
        );

        adapter.submit(renderState, new com.mojang.blaze3d.vertex.PoseStack(), collector,
                new net.minecraft.client.renderer.state.level.CameraRenderState());
        assertEquals(1, submitted.size(), "Legacy EntityRenderer must emit real geometry instead of NoopEntityRenderer");

        java.util.List<Float> coords = new java.util.ArrayList<>();
        var vcCapture = (com.mojang.blaze3d.vertex.VertexConsumer) java.lang.reflect.Proxy.newProxyInstance(
                DiscoveryHookAndShimsTest.class.getClassLoader(),
                new Class<?>[]{com.mojang.blaze3d.vertex.VertexConsumer.class},
                (proxy, method, args) -> {
                    if ("addVertex".equals(method.getName()) && args != null && args.length == 4
                            && args[1] instanceof Float fx && args[2] instanceof Float fy && args[3] instanceof Float fz) {
                        coords.add(fx);
                        coords.add(fy);
                        coords.add(fz);
                    }
                    return method.getReturnType() == com.mojang.blaze3d.vertex.VertexConsumer.class ? proxy : null;
                }
        );
        submitted.get(0).render(new com.mojang.blaze3d.vertex.PoseStack().last(), vcCapture);
        assertEquals(List.of(1.5F, 2.5F, 3.5F), coords);

        // 4. BridgeMappingsRegistry v54 ResourceManager & GeckoLibCache redirects
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry(BridgeCoordinator.loadBundledTinyMappings());
        assertNotNull(reg.resolveMethodRedirect(
                "net/minecraft/server/packs/resources/ResourceManager",
                "listResources",
                "(Ljava/lang/String;Ljava/util/function/Predicate;)Ljava/util/Map;"
        ));
        assertNotNull(reg.resolveMethodRedirect(
                "software/bernie/geckolib/cache/GeckoLibCache",
                "registerReloadListener",
                "()V"
        ));
    }

    @Test
    void v55AsyncReloadGuardEventBusCacheAndClientFixesWork() throws Exception {
        var rmProxy = (net.minecraft.server.packs.resources.ResourceManager) java.lang.reflect.Proxy.newProxyInstance(
                DiscoveryHookAndShimsTest.class.getClassLoader(),
                new Class<?>[]{net.minecraft.server.packs.resources.ResourceManager.class},
                (proxy, method, args) -> Map.of()
        );
        var sharedState = new net.minecraft.server.packs.resources.PreparableReloadListener.SharedState(rmProxy);

        // 1. ResourceManagerReloadListener throwing NoSuchMethodError asynchronously on gameExec must complete normally and wait on barrier
        java.util.concurrent.atomic.AtomicInteger rmrlBarrierCalls = new java.util.concurrent.atomic.AtomicInteger(0);
        net.minecraft.server.packs.resources.ResourceManagerReloadListener throwingRmrl = rm -> {
            throw new NoSuchMethodError("net.minecraft.client.Minecraft.getMainRenderTarget()");
        };
        var adaptedRmrl = LegacyWorldgenAndDataBridge.adaptReloadListener(throwingRmrl);
        assertNotNull(adaptedRmrl);
        assertDoesNotThrow(() -> adaptedRmrl.reload(
                sharedState,
                Runnable::run,
                new net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier() {
                    @Override
                    public <T> java.util.concurrent.CompletableFuture<T> wait(T backgroundResult) {
                        rmrlBarrierCalls.incrementAndGet();
                        return java.util.concurrent.CompletableFuture.completedFuture(backgroundResult);
                    }
                },
                Runnable::run
        ).join());
        assertEquals(1, rmrlBarrierCalls.get(), "Guarded ResourceManagerReloadListener must still invoke barrier.wait");

        // 2. PreparableReloadListener whose async future fails before calling barrier.wait must complete normally and trigger fallback barrier
        java.util.concurrent.atomic.AtomicInteger prlBarrierCalls = new java.util.concurrent.atomic.AtomicInteger(0);
        net.minecraft.server.packs.resources.PreparableReloadListener failingPrl = (state, bgExec, barrier, gameExec) ->
                java.util.concurrent.CompletableFuture.failedFuture(new NoSuchMethodError("async failure"));
        var adaptedPrl = LegacyWorldgenAndDataBridge.adaptReloadListener(failingPrl);
        assertNotNull(adaptedPrl);
        assertDoesNotThrow(() -> adaptedPrl.reload(
                sharedState,
                Runnable::run,
                new net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier() {
                    @Override
                    public <T> java.util.concurrent.CompletableFuture<T> wait(T backgroundResult) {
                        prlBarrierCalls.incrementAndGet();
                        return java.util.concurrent.CompletableFuture.completedFuture(backgroundResult);
                    }
                },
                Runnable::run
        ).join());
        assertEquals(1, prlBarrierCalls.get(), "Failed async reload listener must trigger fallback barrier.wait so SimpleReloadInstance cannot deadlock");

        // 3. Untyped EventBus Consumer<T> caches mismatched event types on first failure and still delivers matching ones
        LegacyEventBusBridge bus = LegacyEventBusBridge.getOrCreateModBus("test_v55_cce_cache");
        java.util.concurrent.atomic.AtomicInteger stringHits = new java.util.concurrent.atomic.AtomicInteger(0);
        java.util.List<String> receivedStrings = new java.util.ArrayList<>();
        java.util.function.Consumer<String> strConsumer = s -> {
            stringHits.incrementAndGet();
            receivedStrings.add(s);
        };
        bus.addListener(strConsumer);
        bus.post("hello");
        assertDoesNotThrow(() -> bus.post(Integer.valueOf(1)));
        assertDoesNotThrow(() -> bus.post(Integer.valueOf(2)));
        bus.post("world");
        assertEquals(List.of("hello", "world"), receivedStrings);
        assertEquals(2, stringHits.get());

        // 4. Bytecode transforms: Inventory.offhand, Minecraft.getMainRenderTarget, RenderTarget.bindWrite, Sheets.ARMOR_TRIMS_SHEET
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry(BridgeCoordinator.loadBundledTinyMappings());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, new ClassHierarchyIndex(null));
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "com/example/testv55/V55Calls", null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "probe", "(Lnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/client/Minecraft;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD,
                "net/minecraft/world/entity/player/Inventory", "offhand", "Lnet/minecraft/core/NonNullList;");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/client/Minecraft", "getMainRenderTarget", "()Lcom/mojang/blaze3d/pipeline/RenderTarget;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "com/mojang/blaze3d/pipeline/RenderTarget", "bindWrite", "(Z)V", false);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,
                "net/minecraft/client/renderer/Sheets", "ARMOR_TRIMS_SHEET", "Lnet/minecraft/resources/ResourceLocation;");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        byte[] transformed = pipeline.transformClass(cw.toByteArray()).bytes();
        java.util.List<String> opTargets = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(transformed).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        opTargets.add(owner + "." + name + desc);
                    }

                    @Override
                    public void visitFieldInsn(int opcode, String owner, String name, String desc) {
                        opTargets.add("FIELD:" + owner + "." + name + ":" + desc);
                    }
                };
            }
        }, 0);
        assertTrue(opTargets.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.getInventoryOffhand(Lnet/minecraft/world/entity/player/Inventory;)Lnet/minecraft/core/NonNullList;"),
                "Expected Inventory.offhand redirect, got: " + opTargets);
        assertTrue(opTargets.contains("io/github/mcbridge/shim/mc/LegacyClientShims.getMainRenderTarget(Lnet/minecraft/client/Minecraft;)Lcom/mojang/blaze3d/pipeline/RenderTarget;"),
                "Expected Minecraft.getMainRenderTarget redirect, got: " + opTargets);
        assertTrue(opTargets.contains("io/github/mcbridge/shim/mc/LegacyClientShims.bindRenderTargetWrite(Lcom/mojang/blaze3d/pipeline/RenderTarget;Z)V"),
                "Expected RenderTarget.bindWrite redirect, got: " + opTargets);
        assertTrue(opTargets.contains("FIELD:io/github/mcbridge/shim/mc/LegacyClientShims.ARMOR_TRIMS_SHEET:Lnet/minecraft/resources/Identifier;"),
                "Expected Sheets.ARMOR_TRIMS_SHEET redirect, got: " + opTargets);

        // 5. MixinGuard skips GeckoLib TextureManagerMixin on MC 26.3
        io.github.mcbridge.loader.BridgeMixinGuardPlugin guard =
                new io.github.mcbridge.loader.BridgeMixinGuardPlugin();
        assertFalse(guard.evaluateCompatibility(
                "net.minecraft.client.renderer.texture.TextureManager",
                "software.bernie.geckolib.mixin.client.TextureManagerMixin",
                null
        ));
    }

    @Test
    void v56PayloadRegistrarEntityJoinLoadedFromDiskAndModelManagerAtlasWork() throws Exception {
        assertEquals("73", io.github.mcbridge.transform.ModJarTransformer.BRIDGE_FORMAT_VERSION);

        // 1. EntityJoinLevelEvent exposes loadedFromDisk() with 2-arg and 3-arg constructors
        io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.EntityJoinLevelEvent defaultJoin =
                new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.EntityJoinLevelEvent(null, null);
        assertFalse(defaultJoin.loadedFromDisk());
        io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.EntityJoinLevelEvent diskJoin =
                new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.EntityJoinLevelEvent(null, null, true);
        assertTrue(diskJoin.loadedFromDisk());

        // 2. PayloadRegistrar registers S2C/C2S codecs into Fabric PayloadTypeRegistry and deduplicates repeats
        record TestPayload(int value) implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
            static final Type<TestPayload> S2C_TYPE =
                    new Type<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("mcbridge_test", "s2c_v56"));
            static final Type<TestPayload> C2S_TYPE =
                    new Type<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("mcbridge_test", "c2s_v56"));
            static final Type<TestPayload> BIDI_TYPE =
                    new Type<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("mcbridge_test", "bidi_v56"));
            static final net.minecraft.network.codec.StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, TestPayload> CODEC =
                    net.minecraft.network.codec.StreamCodec.of(
                            (buf, msg) -> buf.writeInt(msg.value()),
                            buf -> new TestPayload(buf.readInt())
                    );

            @Override
            public Type<TestPayload> type() {
                return S2C_TYPE;
            }
        }
        var event = new io.github.mcbridge.shim.forge.LegacyModBusEventsBridge.RegisterPayloadHandlersEvent();
        var registrar = event.registrar("mcbridge_test").versioned("1").optional();
        registrar.playToClient(TestPayload.S2C_TYPE, TestPayload.CODEC, (p, ctx) -> {});
        registrar.playToServer(TestPayload.C2S_TYPE, TestPayload.CODEC, (p, ctx) -> {});
        registrar.playBidirectional(TestPayload.BIDI_TYPE, TestPayload.CODEC, (p, ctx) -> {}, (p, ctx) -> {});
        // Duplicate registrations through PayloadRegistrar must not throw
        registrar.playToClient(TestPayload.S2C_TYPE, TestPayload.CODEC, (p, ctx) -> {});
        registrar.commonBidirectional(TestPayload.BIDI_TYPE, TestPayload.CODEC, (p, ctx) -> {});
        // Direct duplicate registration in Fabric PayloadTypeRegistry proves it was genuinely registered
        assertThrows(IllegalArgumentException.class, () ->
                net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.clientboundPlay().register(TestPayload.S2C_TYPE, TestPayload.CODEC));
        assertThrows(IllegalArgumentException.class, () ->
                net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.serverboundPlay().register(TestPayload.C2S_TYPE, TestPayload.CODEC));
        assertThrows(IllegalArgumentException.class, () ->
                net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.clientboundPlay().register(TestPayload.BIDI_TYPE, TestPayload.CODEC));
        assertThrows(IllegalArgumentException.class, () ->
                net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.serverboundPlay().register(TestPayload.BIDI_TYPE, TestPayload.CODEC));

        // Null-guarded payload send shims must not throw
        io.github.mcbridge.shim.mc.LegacyEntityBridge.sendCustomPayload(null, new TestPayload(1));
        io.github.mcbridge.shim.forge.LegacyNetworkAndHooksBridge.sendToServer(null, new TestPayload(2));

        // 3. ModelManager.getAtlas(Identifier) redirects to LegacyClientShims.getModelManagerAtlas
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry(BridgeCoordinator.loadBundledTinyMappings());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, new ClassHierarchyIndex(null));
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES
        );
        cw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "com/example/V56AtlasProbe", null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "atlas",
                "(Lnet/minecraft/client/resources/model/ModelManager;Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/TextureAtlas;",
                null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/client/resources/model/ModelManager",
                "getAtlas",
                "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/TextureAtlas;",
                false);
        mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        byte[] transformed = pipeline.transformClass(cw.toByteArray()).bytes();
        java.util.List<String> targets = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(transformed).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        targets.add(owner + "." + name + desc);
                    }
                };
            }
        }, 0);
        assertTrue(targets.contains(
                "io/github/mcbridge/shim/mc/LegacyClientShims.getModelManagerAtlas(Lnet/minecraft/client/resources/model/ModelManager;Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/TextureAtlas;"),
                "Expected ModelManager.getAtlas redirect, got: " + targets);
    }

    @Test
    void v57FaunaEngineAndBookOfDragonsEntityFieldsLifecycleOrderAndTextureShimsWork() throws Exception {
        assertEquals("73", io.github.mcbridge.transform.ModJarTransformer.BRIDGE_FORMAT_VERSION);

        // 1. FMLCommonSetupEvent must fire BEFORE RegisterPayloadHandlersEvent, and PayloadRegistrar.executesOn(HandlerThread) must work
        String modId = "test_v57_order";
        io.github.mcbridge.shim.forge.LegacyEventBusBridge modBus =
                io.github.mcbridge.shim.forge.LegacyEventBusBridge.getOrCreateModBus(modId);
        java.util.List<String> eventOrder = new java.util.ArrayList<>();
        modBus.<io.github.mcbridge.shim.forge.LegacyLifecycleEventsBridge.FMLCommonSetupEvent>addListener(
                evt -> eventOrder.add("FMLCommonSetupEvent"));
        modBus.<io.github.mcbridge.shim.forge.LegacyModBusEventsBridge.RegisterPayloadHandlersEvent>addListener(evt -> {
            var r = evt.registrar(modId).executesOn(
                    io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.HandlerThread.MAIN);
            assertNotNull(r);
            eventOrder.add("RegisterPayloadHandlersEvent");
        });
        io.github.mcbridge.shim.forge.BridgeNeoForgeLifecycle.dispatchCommonLifecycleEvents(modId);
        assertEquals(List.of("FMLCommonSetupEvent", "RegisterPayloadHandlersEvent"), eventOrder);

        // 2. getExistingAttachmentDataOrNull returns null when absent and value when set
        Object dummyHolder = new Object();
        var dummyType = io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.AttachmentType
                .builder(() -> "default").build();
        assertNull(io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge
                .getExistingAttachmentDataOrNull(dummyHolder, dummyType));
        io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge
                .setAttachmentData(dummyHolder, dummyType, "value_v57");
        assertEquals("value_v57", io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge
                .getExistingAttachmentDataOrNull(dummyHolder, dummyType));

        // 3. FastColor.ABGR32.fromArgb32 converts ARGB to ABGR
        assertEquals(0x11443322,
                io.github.mcbridge.shim.mc.LegacyVanillaTypesBridge.FastColor.ABGR32.fromArgb32(0x11223344));

        // 4. Bytecode redirects for FaunaBase/Entity fields, AbstractArrow.inGround, TextureManager.register, Brain, Player, Biome, SoundEvent, Camera
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry(BridgeCoordinator.loadBundledTinyMappings());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, new ClassHierarchyIndex(null));
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES
        );
        cw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "com/example/V57Probe", null, "net/minecraft/world/entity/TamableAnimal", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "probe",
                "(Lnet/minecraft/world/entity/TamableAnimal;Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;Lnet/minecraft/client/renderer/texture/TextureManager;Lnet/minecraft/client/renderer/texture/DynamicTexture;Ljava/util/Collection;Lnet/minecraft/world/entity/player/Player;Ljava/util/function/Supplier;Lnet/minecraft/world/level/biome/Biome;Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/client/Camera;)V",
                null, null);
        mv.visitCode();
        // swingTime GET/PUT
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/TamableAnimal", "swingTime", "I");
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitInsn(org.objectweb.asm.Opcodes.SWAP);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, "net/minecraft/world/entity/TamableAnimal", "swingTime", "I");
        // noCulling GET, lerpXRot GET, lerpYRot GET, attackAnim GET, oAttackAnim GET, swingingArm GET
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/TamableAnimal", "noCulling", "Z");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/TamableAnimal", "lerpXRot", "D");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP2);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/TamableAnimal", "lerpYRot", "D");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP2);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/TamableAnimal", "attackAnim", "F");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/TamableAnimal", "oAttackAnim", "F");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/TamableAnimal", "swingingArm", "Lnet/minecraft/world/InteractionHand;");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        // AbstractArrow.inGround GET
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/world/entity/projectile/arrow/AbstractArrow", "inGround", "Z");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        // TextureManager.register(String, DynamicTexture)
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        mv.visitLdcInsn("dragon_wing");
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 4);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/client/renderer/texture/TextureManager", "register", "(Ljava/lang/String;Lnet/minecraft/client/renderer/texture/DynamicTexture;)Lnet/minecraft/resources/Identifier;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        // Brain.provider(Collection, Collection)
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 5);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 5);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC, "net/minecraft/world/entity/ai/Brain", "provider", "(Ljava/util/Collection;Ljava/util/Collection;)Lnet/minecraft/world/entity/ai/Brain$Provider;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        // Player.getExistingDataOrNull(Supplier)
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 6);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 7);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/world/entity/player/Player", "getExistingDataOrNull", "(Ljava/util/function/Supplier;)Ljava/lang/Object;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        // Biome.coldEnoughToSnow(BlockPos)
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 8);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 9);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/biome/Biome", "coldEnoughToSnow", "(Lnet/minecraft/core/BlockPos;)Z", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        // SoundEvent.getLocation()
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 10);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/sounds/SoundEvent", "getLocation", "()Lnet/minecraft/resources/Identifier;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        // Camera.getLookVector()
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 11);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/client/Camera", "getLookVector", "()Lorg/joml/Vector3f;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        byte[] transformed = pipeline.transformClass(cw.toByteArray()).bytes();
        java.util.List<String> calls = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(transformed).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        calls.add(owner + "." + name + desc);
                    }
                };
            }
        }, 0);
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.getSwingTime(Lnet/minecraft/world/entity/Entity;)I"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.setSwingTime(Lnet/minecraft/world/entity/Entity;I)V"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.isEntityNoCulling(Lnet/minecraft/world/entity/Entity;)Z"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.getLerpXRot(Lnet/minecraft/world/entity/Entity;)D"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.getLerpYRot(Lnet/minecraft/world/entity/Entity;)D"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.getAttackAnimField(Lnet/minecraft/world/entity/Entity;)F"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.getOAttackAnimField(Lnet/minecraft/world/entity/Entity;)F"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.getSwingingArm(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/InteractionHand;"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.isArrowInGround(Lnet/minecraft/world/entity/Entity;)Z"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyClientShims.registerDynamicTexture(Lnet/minecraft/client/renderer/texture/TextureManager;Ljava/lang/String;Lnet/minecraft/client/renderer/texture/DynamicTexture;)Lnet/minecraft/resources/Identifier;"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.brainProvider(Ljava/util/Collection;Ljava/util/Collection;)Lnet/minecraft/world/entity/ai/Brain$Provider;"));
        assertTrue(calls.contains("io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge.getExistingAttachmentDataOrNull(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.biomeColdEnoughToSnow(Lnet/minecraft/world/level/biome/Biome;Lnet/minecraft/core/BlockPos;)Z"));
        assertTrue(calls.contains("net/minecraft/sounds/SoundEvent.location()Lnet/minecraft/resources/Identifier;"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyClientShims.cameraGetLookVector(Lnet/minecraft/client/Camera;)Lorg/joml/Vector3f;"));
    }

    @Test
    void v58MowzieAndGlobalAccessWidenerAndShimsWork() throws Exception {
        assertEquals("73", io.github.mcbridge.transform.ModJarTransformer.BRIDGE_FORMAT_VERSION);

        // 1. NbtUtils UUID & BlockPos round-trips
        java.util.UUID id = java.util.UUID.fromString("12345678-1234-5678-9abc-def012345678");
        var uuidTag = io.github.mcbridge.shim.mc.LegacyEntityBridge.nbtCreateUuid(id);
        assertEquals(id, io.github.mcbridge.shim.mc.LegacyEntityBridge.nbtLoadUuid(uuidTag));

        net.minecraft.core.BlockPos pos = new net.minecraft.core.BlockPos(12, -34, 567);
        net.minecraft.nbt.CompoundTag compound = new net.minecraft.nbt.CompoundTag();
        compound.put("home", io.github.mcbridge.shim.mc.LegacyEntityBridge.nbtWriteBlockPos(pos));
        assertEquals(java.util.Optional.of(pos),
                io.github.mcbridge.shim.mc.LegacyEntityBridge.nbtReadBlockPos(compound, "home"));

        // 2. FriendlyByteBuf Vec3 round-trip
        var rawBuf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        net.minecraft.world.phys.Vec3 vec = new net.minecraft.world.phys.Vec3(1.5, 2.25, -3.75);
        io.github.mcbridge.shim.mc.LegacyEntityBridge.writeFriendlyBufVec3(rawBuf, vec);
        assertEquals(vec, io.github.mcbridge.shim.mc.LegacyEntityBridge.readFriendlyBufVec3(rawBuf));

        // 3. ClassTransformPipeline rewrites NbtUtils, FriendlyByteBuf, ServerChunkCache.broadcast, EntityRenderDispatcher, GoalUtils, FluidState, Item.releaseUsing
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry(BridgeCoordinator.loadBundledTinyMappings());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, new ClassHierarchyIndex(null));
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES
        );
        cw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "com/example/V58Probe", null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "probe",
                "(Ljava/util/UUID;Lnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/server/level/ServerChunkCache;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;Lnet/minecraft/world/entity/PathfinderMob;Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/item/Item;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)V",
                null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC, "net/minecraft/nbt/NbtUtils", "createUUID",
                "(Ljava/util/UUID;)Lnet/minecraft/nbt/IntArrayTag;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/network/FriendlyByteBuf", "readVec3",
                "()Lnet/minecraft/world/phys/Vec3;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 4);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/server/level/ServerChunkCache",
                "broadcast", "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/protocol/Packet;)V", false);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 5);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/client/renderer/entity/EntityRenderDispatcher",
                "cameraOrientation", "()Lorg/joml/Quaternionf;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 6);
        mv.visitIntInsn(org.objectweb.asm.Opcodes.BIPUSH, 12);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC, "net/minecraft/world/entity/ai/util/GoalUtils",
                "mobRestricted", "(Lnet/minecraft/world/entity/PathfinderMob;I)Z", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 7);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/material/FluidState",
                "getFluidType", "()Lnet/neoforged/neoforge/fluids/FluidType;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 8);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 9);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 10);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 11);
        mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/world/item/Item", "releaseUsing",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;I)V", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        byte[] transformed = pipeline.transformClass(cw.toByteArray()).bytes();
        java.util.List<String> calls = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(transformed).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        calls.add(owner + "." + name + desc);
                    }
                };
            }
        }, 0);
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.nbtCreateUuid(Ljava/util/UUID;)Lnet/minecraft/nbt/IntArrayTag;"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.readFriendlyBufVec3(Lnet/minecraft/network/FriendlyByteBuf;)Lnet/minecraft/world/phys/Vec3;"));
        assertTrue(calls.contains("net/minecraft/server/level/ServerChunkCache.sendToTrackingPlayers(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/protocol/Packet;)V"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyClientShims.entityRenderDispatcherCameraOrientation(Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;)Lorg/joml/Quaternionf;"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.goalUtilsMobRestricted(Lnet/minecraft/world/entity/PathfinderMob;I)Z"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.fluidStateGetFluidType(Lnet/minecraft/world/level/material/FluidState;)Lio/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge$FluidType;"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.itemReleaseUsingVoid(Lnet/minecraft/world/item/Item;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;I)V"));
    }

    @Test
    void v59BookOfDragonsCoreFaunaUnpackAtlasSplitAndAlexsMobsRenderTypesWork() throws Exception {
        assertEquals("73", io.github.mcbridge.transform.ModJarTransformer.BRIDGE_FORMAT_VERSION);

        // 1. migrateItemAtlasSourcesFromBlocksJson moves trims/items/* to items.json & keeps gui/* in blocks.json
        java.util.Map<String, byte[]> ratsEntries = new java.util.LinkedHashMap<>();
        ratsEntries.put("assets/minecraft/atlases/blocks.json",
                "{\"sources\":[{\"type\":\"paletted_permutations\",\"textures\":[\"trims/items/helmet_trim\",\"trims/items/boots_trim\"],\"palette_key\":\"minecraft:trim_base\",\"permutations\":{\"oratchalcum\":\"rats:trim/oratchalcum\"}}]}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        io.github.mcbridge.transform.AssetModelUpgrader.migrateItemAtlasSourcesFromBlocksJson(ratsEntries);
        assertFalse(ratsEntries.containsKey("assets/minecraft/atlases/blocks.json"));
        assertTrue(ratsEntries.containsKey("assets/minecraft/atlases/items.json"));
        String migratedItems = new String(ratsEntries.get("assets/minecraft/atlases/items.json"), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(migratedItems.contains("trims/items/helmet_trim"));

        java.util.Map<String, byte[]> dragonEntries = new java.util.LinkedHashMap<>();
        String guiBlocks = "{\"sources\":[{\"type\":\"single\",\"resource\":\"bookofdragons:gui/advancements/bg\"}]}";
        dragonEntries.put("assets/minecraft/atlases/blocks.json", guiBlocks.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        io.github.mcbridge.transform.AssetModelUpgrader.migrateItemAtlasSourcesFromBlocksJson(dragonEntries);
        assertTrue(dragonEntries.containsKey("assets/minecraft/atlases/blocks.json"));
        assertFalse(dragonEntries.containsKey("assets/minecraft/atlases/items.json"));

        // 2. ClassTransformPipeline rewrites DefaultVertexFormat, RenderBuffers.fixedBuffers, new BufferBuilder(int), and RenderType-subclass inherited RenderStateShard fields
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry(BridgeCoordinator.loadBundledTinyMappings());
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(null, reg::resolveClass);
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES
        );
        cw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "com/example/V59RenderTypeProbe", null, "net/minecraft/client/renderer/RenderType", null);
        cw.visitField(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "CUSTOM_TEX", "Lnet/minecraft/client/renderer/RenderStateShard$TexturingStateShard;", null, null).visitEnd();
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "probe", "(Lnet/minecraft/client/renderer/RenderBuffers;)V", null, null);
        mv.visitCode();
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, "com/mojang/blaze3d/vertex/DefaultVertexFormat",
                "NEW_ENTITY", "Lcom/mojang/blaze3d/vertex/VertexFormat;");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, "com/mojang/blaze3d/vertex/DefaultVertexFormat",
                "POSITION_COLOR_TEX", "Lcom/mojang/blaze3d/vertex/VertexFormat;");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, "com/example/V59RenderTypeProbe",
                "TRANSLUCENT_TARGET", "Lnet/minecraft/client/renderer/RenderStateShard$OutputStateShard;");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, "com/example/V59RenderTypeProbe",
                "RENDERTYPE_ENTITY_TRANSLUCENT_CULL_SHADER", "Lnet/minecraft/client/renderer/RenderStateShard$ShaderStateShard;");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, "com/example/V59RenderTypeProbe",
                "CUSTOM_TEX", "Lnet/minecraft/client/renderer/RenderStateShard$TexturingStateShard;");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/client/renderer/RenderBuffers",
                "fixedBuffers", "Ljava/util/SortedMap;");
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "com/mojang/blaze3d/vertex/BufferBuilder");
        mv.visitInsn(org.objectweb.asm.Opcodes.DUP);
        mv.visitIntInsn(org.objectweb.asm.Opcodes.SIPUSH, 256);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "com/mojang/blaze3d/vertex/BufferBuilder",
                "<init>", "(I)V", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        byte[] rawProbe = cw.toByteArray();
        hierarchy.indexClassBytes(rawProbe);
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);
        byte[] transformed = pipeline.transformClass(rawProbe).bytes();
        java.util.List<String> fields = new java.util.ArrayList<>();
        java.util.List<String> calls = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(transformed).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitFieldInsn(int opcode, String owner, String name, String desc) {
                        fields.add(owner + "." + name);
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        calls.add(owner + "." + name + desc);
                    }
                };
            }
        }, 0);
        assertTrue(fields.contains("com/mojang/blaze3d/vertex/DefaultVertexFormat.ENTITY"));
        assertTrue(fields.contains("com/mojang/blaze3d/vertex/DefaultVertexFormat.POSITION_TEX_COLOR"));
        assertTrue(fields.contains("io/github/mcbridge/shim/mc/LegacyClientShims$RenderStateShard.TRANSLUCENT_TARGET"));
        assertTrue(fields.contains("io/github/mcbridge/shim/mc/LegacyClientShims$RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_CULL_SHADER"));
        assertTrue(fields.contains("com/example/V59RenderTypeProbe.CUSTOM_TEX"));
        assertFalse(fields.contains("com/example/V59RenderTypeProbe.TRANSLUCENT_TARGET"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyClientShims.getRenderBuffersFixedBuffers(Lnet/minecraft/client/renderer/RenderBuffers;)Ljava/util/SortedMap;"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyClientShims.createLegacyBufferBuilder(I)Lcom/mojang/blaze3d/vertex/BufferBuilder;"));
    }

    @Test
    void v60TemptRangeUpsideDownLegacyModelRenderAndClientShimsWork() throws Exception {
        assertEquals("73", io.github.mcbridge.transform.ModJarTransformer.BRIDGE_FORMAT_VERSION);

        // 1. Legacy 8-arg renderToBuffer dispatch + re-entrancy guard when calling renderModelToBuffer (super)
        var emptyPart = new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), java.util.Map.of());
        final int[] hits = {0};
        final var recording = new io.github.mcbridge.shim.mc.LegacyClientShims.FabricClientRenderingBridge.RecordingVertexBatch();
        var legacyModel = new net.minecraft.client.model.Model<Object>(
                emptyPart,
                net.minecraft.client.renderer.rendertype.RenderTypes::entityCutout
        ) {
            @SuppressWarnings("unused")
            public void renderToBuffer(
                    com.mojang.blaze3d.vertex.PoseStack poseStack,
                    com.mojang.blaze3d.vertex.VertexConsumer vc,
                    int packedLight,
                    int packedOverlay,
                    float r, float g, float b, float a
            ) {
                hits[0]++;
                vc.addVertex(0.5F, 1.0F, 0.25F);
                io.github.mcbridge.shim.mc.LegacyClientShims.renderModelToBuffer(
                        this, poseStack, vc, packedLight, packedOverlay, r, g, b, a
                );
            }
        };
        io.github.mcbridge.shim.mc.LegacyClientShims.renderModelWithLegacySupport(
                legacyModel, new com.mojang.blaze3d.vertex.PoseStack(), recording, 0xF000F0, 0, 0xFFFFFFFF
        );
        assertEquals(1, hits[0]);
        assertEquals(1, recording.vertexCount());

        // 2. getModelPartChild direct, nested (head -> hat), and missing fallback
        var hatPart = new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), java.util.Map.of());
        var headPart = new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), java.util.Map.of("hat", hatPart));
        var rootPart = new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), java.util.Map.of("head", headPart));
        assertSame(headPart, io.github.mcbridge.shim.mc.LegacyClientShims.getModelPartChild(rootPart, "head"));
        assertSame(hatPart, io.github.mcbridge.shim.mc.LegacyClientShims.getModelPartChild(rootPart, "hat"));
        var missing = io.github.mcbridge.shim.mc.LegacyClientShims.getModelPartChild(rootPart, "missing_part");
        assertNotNull(missing);
        assertTrue(missing.isEmpty());

        // 3. createChickenModel returns concrete AdultChickenModel
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        var chicken = io.github.mcbridge.shim.mc.LegacyClientShims.createChickenModel(
                net.minecraft.client.model.animal.chicken.AdultChickenModel.createBodyLayer().bakeRoot()
        );
        assertInstanceOf(net.minecraft.client.model.animal.chicken.AdultChickenModel.class, chicken);

        // 4. ClassTransformPipeline rewrites INVOKESTATIC LivingEntityRenderer.isEntityUpsideDown (keeping INVOKEVIRTUAL),
        //    ChickenModel.<init>, HumanoidArmorLayer.<init> 4-arg, and ModelPart.getChild
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry(BridgeCoordinator.loadBundledTinyMappings());
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(null, reg::resolveClass);
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES
        );
        cw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "com/example/V60ClientProbe", null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "probe",
                "(Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/model/geom/ModelPart;Lnet/minecraft/client/renderer/entity/RenderLayerParent;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/resources/model/ModelManager;)V",
                null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "net/minecraft/client/renderer/entity/LivingEntityRenderer", "isEntityUpsideDown",
                "(Lnet/minecraft/world/entity/LivingEntity;)Z", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/client/renderer/entity/LivingEntityRenderer", "isEntityUpsideDown",
                "(Lnet/minecraft/world/entity/LivingEntity;)Z", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "net/minecraft/client/model/ChickenModel");
        mv.visitInsn(org.objectweb.asm.Opcodes.DUP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/client/model/ChickenModel", "<init>",
                "(Lnet/minecraft/client/model/geom/ModelPart;)V", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "net/minecraft/client/renderer/entity/layers/HumanoidArmorLayer");
        mv.visitInsn(org.objectweb.asm.Opcodes.DUP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 4);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 4);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 5);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/client/renderer/entity/layers/HumanoidArmorLayer", "<init>",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/resources/model/ModelManager;)V",
                false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitLdcInsn("hat");
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/client/model/geom/ModelPart", "getChild",
                "(Ljava/lang/String;)Lnet/minecraft/client/model/geom/ModelPart;", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);
        byte[] transformed = pipeline.transformClass(cw.toByteArray()).bytes();
        java.util.List<String> opCalls = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(transformed).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        opCalls.add(opcode + ":" + owner + "." + name + desc);
                    }
                };
            }
        }, 0);
        assertTrue(opCalls.contains(org.objectweb.asm.Opcodes.INVOKESTATIC + ":io/github/mcbridge/shim/mc/LegacyClientShims.isEntityUpsideDown(Lnet/minecraft/world/entity/LivingEntity;)Z"));
        assertTrue(opCalls.contains(org.objectweb.asm.Opcodes.INVOKEVIRTUAL + ":net/minecraft/client/renderer/entity/LivingEntityRenderer.isEntityUpsideDown(Lnet/minecraft/world/entity/LivingEntity;)Z"));
        assertTrue(opCalls.contains(org.objectweb.asm.Opcodes.INVOKESTATIC + ":io/github/mcbridge/shim/mc/LegacyClientShims.createChickenModel(Lnet/minecraft/client/model/geom/ModelPart;)Lnet/minecraft/client/model/animal/chicken/ChickenModel;"));
        assertTrue(opCalls.contains(org.objectweb.asm.Opcodes.INVOKESTATIC + ":io/github/mcbridge/shim/mc/LegacyClientShims.createLegacyHumanoidArmorLayer(Lnet/minecraft/client/renderer/entity/RenderLayerParent;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/resources/model/ModelManager;)Lnet/minecraft/client/renderer/entity/layers/HumanoidArmorLayer;"));
        assertTrue(opCalls.contains(org.objectweb.asm.Opcodes.INVOKESTATIC + ":io/github/mcbridge/shim/mc/LegacyClientShims.getModelPartChild(Lnet/minecraft/client/model/geom/ModelPart;Ljava/lang/String;)Lnet/minecraft/client/model/geom/ModelPart;"));

        // 5. Subclasses extending HumanoidArmorLayer with 4-arg super(...) are adapted to LegacyHumanoidArmorLayer
        org.objectweb.asm.ClassWriter subCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES
        );
        subCw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "com/example/V60ArmorLayerSub", null,
                "net/minecraft/client/renderer/entity/layers/HumanoidArmorLayer", null);
        var smv = subCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/resources/model/ModelManager;)V",
                null, null);
        smv.visitCode();
        smv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        smv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        smv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        smv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        smv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 4);
        smv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/client/renderer/entity/layers/HumanoidArmorLayer", "<init>",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/resources/model/ModelManager;)V",
                false);
        smv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        smv.visitMaxs(0, 0);
        smv.visitEnd();
        subCw.visitEnd();

        byte[] transformedSub = pipeline.transformClass(subCw.toByteArray()).bytes();
        String[] subSuper = new String[1];
        java.util.List<String> subCalls = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(transformedSub).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public void visit(int version, int access, String name, String sig, String superName, String[] interfaces) {
                subSuper[0] = superName;
            }

            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        subCalls.add(opcode + ":" + owner + "." + name + desc);
                    }
                };
            }
        }, 0);
        assertEquals("io/github/mcbridge/shim/mc/LegacyClientShims$LegacyHumanoidArmorLayer", subSuper[0]);
        assertTrue(subCalls.contains(org.objectweb.asm.Opcodes.INVOKESPECIAL + ":io/github/mcbridge/shim/mc/LegacyClientShims$LegacyHumanoidArmorLayer.<init>(Lnet/minecraft/client/renderer/entity/RenderLayerParent;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/client/resources/model/ModelManager;)V"));
    }

    @Test
    void v61UmvuthiCanAttackCapeLayerShaderTexAndMixinInterfacePruningWork() throws Exception {
        assertEquals("73", io.github.mcbridge.transform.ModJarTransformer.BRIDGE_FORMAT_VERSION);

        // 1. ItemInHandRenderer 7-arg renderItem & rsSetShaderTexture(int, int)
        var ihr = new io.github.mcbridge.shim.mc.LegacyClientShims.ItemInHandRenderer();
        ihr.renderItem(null, net.minecraft.world.item.ItemStack.EMPTY,
                net.minecraft.world.item.ItemDisplayContext.FIXED, false,
                new com.mojang.blaze3d.vertex.PoseStack(),
                new io.github.mcbridge.shim.mc.LegacyClientShims.MultiBufferSource.BufferSource(), 0xF000F0);
        io.github.mcbridge.shim.mc.LegacyClientShims.rsSetShaderTexture(0, 1);

        // 2. ClassTransformPipeline rewrites Mob.canAttack(LivingEntity, TargetingConditions), RenderSystem.setShaderTexture(II), and new CapeLayer(RenderLayerParent)
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry(BridgeCoordinator.loadBundledTinyMappings());
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(null, reg::resolveClass);
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES
        );
        cw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "com/example/V61Probe", null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "probe",
                "(Lnet/minecraft/world/entity/Mob;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/client/renderer/entity/RenderLayerParent;)V",
                null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/entity/Mob", "canAttack",
                "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;)Z",
                false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
        mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_5);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "com/mojang/blaze3d/systems/RenderSystem", "setShaderTexture", "(II)V", false);
        mv.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "net/minecraft/client/renderer/entity/layers/CapeLayer");
        mv.visitInsn(org.objectweb.asm.Opcodes.DUP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "net/minecraft/client/renderer/entity/layers/CapeLayer", "<init>",
                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;)V", false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);
        byte[] transformed = pipeline.transformClass(cw.toByteArray()).bytes();
        java.util.List<String> calls = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(transformed).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        calls.add(owner + "." + name + desc);
                    }
                };
            }
        }, 0);
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.livingEntityCanAttack(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;)Z"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyClientShims.rsSetShaderTexture(II)V"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyClientShims.createLegacyCapeLayer(Lnet/minecraft/client/renderer/entity/RenderLayerParent;)Lnet/minecraft/client/renderer/entity/layers/CapeLayer;"));

        // 3. ModJarTransformer prunes broken @Mixin accessor interfaces targeting missing MC classes or bridge shims
        java.nio.file.Path tmpRoot = java.nio.file.Files.createTempDirectory("v61-mixin-prune");
        try {
            java.nio.file.Path rawJar = tmpRoot.resolve("v61-probe.jar");
            java.nio.file.Path cacheDir = tmpRoot.resolve("cache");
            org.objectweb.asm.ClassWriter missingIface = new org.objectweb.asm.ClassWriter(0);
            missingIface.visit(org.objectweb.asm.Opcodes.V21,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_INTERFACE | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    "com/example/v61/mixin/MissingOutlineAccessor", null, "java/lang/Object", null);
            var mav1 = missingIface.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
            var t1 = mav1.visitArray("targets");
            t1.visit(null, "net.minecraft.client.renderer.OutlineBufferSource$EntityOutlineGenerator");
            t1.visitEnd();
            mav1.visitEnd();
            missingIface.visitEnd();

            org.objectweb.asm.ClassWriter shimIface = new org.objectweb.asm.ClassWriter(0);
            shimIface.visit(org.objectweb.asm.Opcodes.V21,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_INTERFACE | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    "com/example/v61/mixin/ShimTargetAccessor", null, "java/lang/Object", null);
            var mav2 = shimIface.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
            var t2 = mav2.visitArray("targets");
            t2.visit(null, "com.mojang.blaze3d.vertex.VertexMultiConsumer$Double");
            t2.visitEnd();
            mav2.visitEnd();
            shimIface.visitEnd();

            org.objectweb.asm.ClassWriter validMixin = new org.objectweb.asm.ClassWriter(0);
            validMixin.visit(org.objectweb.asm.Opcodes.V21,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    "com/example/v61/mixin/ValidEntityMixin", null, "java/lang/Object", null);
            var mav3 = validMixin.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
            var t3 = mav3.visitArray("value");
            t3.visit(null, org.objectweb.asm.Type.getObjectType("net/minecraft/world/entity/Entity"));
            t3.visitEnd();
            mav3.visitEnd();
            validMixin.visitEnd();

            org.objectweb.asm.ClassWriter bufferIface = new org.objectweb.asm.ClassWriter(0);
            bufferIface.visit(org.objectweb.asm.Opcodes.V21,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_INTERFACE | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    "com/example/v61/mixin/BadBufferBuilderAccessor", null, "java/lang/Object", null);
            var mavBuf = bufferIface.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
            var tBuf = mavBuf.visitArray("value");
            tBuf.visit(null, org.objectweb.asm.Type.getObjectType("com/mojang/blaze3d/vertex/BufferBuilder"));
            tBuf.visitEnd();
            mavBuf.visitEnd();
            var invBuf = bufferIface.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    "callBeginElement", "(Lcom/mojang/blaze3d/vertex/VertexFormatElement;)J", null, null);
            var invAnn = invBuf.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Invoker;", false);
            invAnn.visit("value", "beginElement");
            invAnn.visitEnd();
            invBuf.visitEnd();
            bufferIface.visitEnd();

            org.objectweb.asm.ClassWriter capeSub = new org.objectweb.asm.ClassWriter(
                    org.objectweb.asm.ClassWriter.COMPUTE_MAXS | org.objectweb.asm.ClassWriter.COMPUTE_FRAMES
            );
            capeSub.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    "com/example/V61CapeSub", null,
                    "net/minecraft/client/renderer/entity/layers/CapeLayer", null);
            var cmv = capeSub.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>",
                    "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;)V", null, null);
            cmv.visitCode();
            cmv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            cmv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            cmv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                    "net/minecraft/client/renderer/entity/layers/CapeLayer", "<init>",
                    "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;)V", false);
            cmv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            cmv.visitMaxs(0, 0);
            cmv.visitEnd();
            capeSub.visitEnd();

            byte[] adaptedCape = pipeline.transformClass(capeSub.toByteArray()).bytes();
            String[] capeSuper = new String[1];
            java.util.List<String> capeCalls = new java.util.ArrayList<>();
            new org.objectweb.asm.ClassReader(adaptedCape).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String name, String sig, String superName, String[] interfaces) {
                    capeSuper[0] = superName;
                }

                @Override
                public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                    return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                            capeCalls.add(opcode + ":" + owner + "." + name + desc);
                        }
                    };
                }
            }, 0);
            assertEquals("io/github/mcbridge/shim/mc/LegacyClientShims$LegacyCapeLayer", capeSuper[0]);
            assertTrue(capeCalls.contains(org.objectweb.asm.Opcodes.INVOKESPECIAL + ":io/github/mcbridge/shim/mc/LegacyClientShims$LegacyCapeLayer.<init>(Lnet/minecraft/client/renderer/entity/RenderLayerParent;)V"));

            String modToml = """
                    modLoader="javafml"
                    loaderVersion="[4,)"
                    license="MIT"
                    [[mods]]
                    modId="v61_probe"
                    version="1.0.0"
                    displayName="V61 Probe"
                    [[mixins]]
                    config="v61_probe.mixins.json"
                    """;
            String mixinJson = """
                    {
                      "required": true,
                      "package": "com.example.v61.mixin",
                      "client": [
                        "MissingOutlineAccessor",
                        "ShimTargetAccessor",
                        "BadBufferBuilderAccessor",
                        "ValidEntityMixin"
                      ]
                    }
                    """;
            try (java.util.jar.JarOutputStream jos = new java.util.jar.JarOutputStream(java.nio.file.Files.newOutputStream(rawJar))) {
                for (java.util.Map.Entry<String, byte[]> e : java.util.Map.of(
                        "META-INF/neoforge.mods.toml", modToml.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        "v61_probe.mixins.json", mixinJson.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        "com/example/v61/mixin/MissingOutlineAccessor.class", missingIface.toByteArray(),
                        "com/example/v61/mixin/ShimTargetAccessor.class", shimIface.toByteArray(),
                        "com/example/v61/mixin/BadBufferBuilderAccessor.class", bufferIface.toByteArray(),
                        "com/example/v61/mixin/ValidEntityMixin.class", validMixin.toByteArray()
                ).entrySet()) {
                    jos.putNextEntry(new java.util.jar.JarEntry(e.getKey()));
                    jos.write(e.getValue());
                    jos.closeEntry();
                }
            }

            io.github.mcbridge.transform.ModJarTransformer transformer =
                    new io.github.mcbridge.transform.ModJarTransformer(reg, DiscoveryHookAndShimsTest.class.getClassLoader());
            var report = transformer.transformIfNeeded(rawJar, cacheDir);
            assertTrue(report.transformed());
            try (java.util.jar.JarFile jf = new java.util.jar.JarFile(report.outputJar().toFile())) {
                String outMixinJson = new String(
                        jf.getInputStream(jf.getJarEntry("v61_probe.mixins.json")).readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8
                );
                assertFalse(outMixinJson.contains("MissingOutlineAccessor"));
                assertFalse(outMixinJson.contains("ShimTargetAccessor"));
                assertFalse(outMixinJson.contains("BadBufferBuilderAccessor"));
                assertTrue(outMixinJson.contains("ValidEntityMixin"));
            }
        } finally {
            try (var walk = java.nio.file.Files.walk(tmpRoot)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try { java.nio.file.Files.deleteIfExists(p); } catch (java.io.IOException ignored) {}
                });
            }
        }
    }

    @Test
    void v62PrunedInterfaceRelocationPoseStackEntityModelFieldsAndPortalBiomeFixesWork() throws Exception {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();

        // 1. PoseStack & PoseStack$Pose Matrix4f / Quaternionf redirects
        assertNotNull(reg.resolveMethodRedirect(
                "com/mojang/blaze3d/vertex/PoseStack", "mulPose", "(Lorg/joml/Matrix4f;)V"));
        assertNotNull(reg.resolveMethodRedirect(
                "com/mojang/blaze3d/vertex/PoseStack", "rotateAround", "(Lorg/joml/Quaternionf;FFF)V"));
        assertNotNull(reg.resolveMethodRedirect(
                "com/mojang/blaze3d/vertex/PoseStack$Pose", "mulPose", "(Lorg/joml/Matrix4f;)V"));
        assertNotNull(reg.resolveMethodRedirect(
                "com/mojang/blaze3d/vertex/PoseStack$Pose", "mulPose", "(Lorg/joml/Quaternionf;)V"));

        // Transform synthetic renderer calling PoseStack.mulPose(Matrix4f) and EntityModel.young
        org.objectweb.asm.ClassWriter poseCallerCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_FRAMES | org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        poseCallerCw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "com/example/V62RenderCaller", null, "java/lang/Object", null);
        var rmv = poseCallerCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "apply", "(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;)V", null, null);
        rmv.visitCode();
        rmv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        rmv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        rmv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "com/mojang/blaze3d/vertex/PoseStack", "mulPose", "(Lorg/joml/Matrix4f;)V", false);
        rmv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        rmv.visitMaxs(0, 0);
        rmv.visitEnd();
        poseCallerCw.visitEnd();

        ClassHierarchyIndex chi = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, chi);
        byte[] transformedPoseCaller = pipeline.transformClass(poseCallerCw.toByteArray()).bytes();
        StringBuilder poseCalls = new StringBuilder();
        new org.objectweb.asm.ClassReader(transformedPoseCaller).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                        poseCalls.append(owner).append('.').append(name).append(desc).append('\n');
                    }
                };
            }
        }, 0);
        assertTrue(poseCalls.toString().contains("com/mojang/blaze3d/vertex/PoseStack.mulPose(Lorg/joml/Matrix4fc;)V"),
                "PoseStack.mulPose(Matrix4f) must widen to Matrix4fc: " + poseCalls);
        assertFalse(poseCalls.toString().contains("(Lorg/joml/Matrix4f;)V"));

        // 2. EntityModel young / riding / attackTime fields + bytecode GETFIELD/PUTFIELD redirects
        org.objectweb.asm.ClassWriter modelCw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_FRAMES | org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        modelCw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "com/example/V62BabyModel", null, "net/minecraft/client/model/EntityModel", null);
        var mmv = modelCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "isYoung", "()Z", null, null);
        mmv.visitCode();
        mmv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mmv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "com/example/V62BabyModel", "young", "Z");
        mmv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        mmv.visitMaxs(0, 0);
        mmv.visitEnd();
        modelCw.visitEnd();

        byte[] transformedModel = pipeline.transformClass(modelCw.toByteArray()).bytes();
        StringBuilder modelCalls = new StringBuilder();
        new org.objectweb.asm.ClassReader(transformedModel).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                        modelCalls.append(owner).append('.').append(name).append(desc).append('\n');
                    }
                };
            }
        }, 0);
        assertTrue(modelCalls.toString().contains(
                        "io/github/mcbridge/shim/mc/LegacyClientShims.getEntityModelYoung(Ljava/lang/Object;)Z"),
                "EntityModel.young GETFIELD must redirect to LegacyClientShims: " + modelCalls);
        LegacyClientShims.LegacyEntityModel<net.minecraft.client.renderer.entity.state.EntityRenderState> shimModel =
                new LegacyClientShims.LegacyEntityModel<>() {};
        LegacyClientShims.setEntityModelYoung(shimModel, true);
        LegacyClientShims.setEntityModelRiding(shimModel, true);
        LegacyClientShims.setEntityModelAttackTime(shimModel, 0.75F);
        assertTrue(shimModel.young);
        assertTrue(shimModel.riding);
        assertEquals(0.75F, shimModel.attackTime, 0.0001F);

        // 3. Relocate broken @Mixin interface out of mixin package & remap caller references
        Path tmpRoot = Files.createTempDirectory("v62-relocate");
        try {
            Path cacheDir = tmpRoot.resolve("cache");
            Path rawJar = tmpRoot.resolve("v62-probe.jar");

            org.objectweb.asm.ClassWriter brokenIface = new org.objectweb.asm.ClassWriter(0);
            brokenIface.visit(org.objectweb.asm.Opcodes.V21,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_INTERFACE | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    "com/example/v62/mixin/OutlineAccessor", null, "java/lang/Object", null);
            var ma = brokenIface.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
            var tArr = ma.visitArray("targets");
            tArr.visit(null, "net.minecraft.client.renderer.OutlineBufferSource$EntityOutlineGenerator");
            tArr.visitEnd();
            ma.visitEnd();
            var accMv = brokenIface.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    "getDelegate", "()Ljava/lang/Object;", null, null);
            var aa = accMv.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Accessor;", true);
            aa.visit("value", "delegate");
            aa.visitEnd();
            accMv.visitEnd();
            brokenIface.visitEnd();

            org.objectweb.asm.ClassWriter callerCw = new org.objectweb.asm.ClassWriter(
                    org.objectweb.asm.ClassWriter.COMPUTE_FRAMES | org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
            callerCw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    "com/example/v62/ClientHelper", null, "java/lang/Object", null);
            var cmv = callerCw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                    "unwrap", "(Ljava/lang/Object;)Ljava/lang/Object;", null, null);
            cmv.visitCode();
            cmv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            cmv.visitTypeInsn(org.objectweb.asm.Opcodes.INSTANCEOF, "com/example/v62/mixin/OutlineAccessor");
            var notInst = new org.objectweb.asm.Label();
            cmv.visitJumpInsn(org.objectweb.asm.Opcodes.IFEQ, notInst);
            cmv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            cmv.visitTypeInsn(org.objectweb.asm.Opcodes.CHECKCAST, "com/example/v62/mixin/OutlineAccessor");
            cmv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                    "com/example/v62/mixin/OutlineAccessor", "getDelegate", "()Ljava/lang/Object;", true);
            cmv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
            cmv.visitLabel(notInst);
            cmv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
            cmv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
            cmv.visitMaxs(0, 0);
            cmv.visitEnd();
            callerCw.visitEnd();

            String modToml = """
                    modLoader="javafml"
                    loaderVersion="[4,)"
                    license="MIT"
                    [[mods]]
                    modId="v62_probe"
                    version="1.0.0"
                    displayName="V62 Probe"
                    [[mixins]]
                    config="v62_probe.mixins.json"
                    """;
            String mixinJson = """
                    {
                      "required": true,
                      "package": "com.example.v62.mixin",
                      "client": [
                        "OutlineAccessor"
                      ]
                    }
                    """;
            try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(rawJar))) {
                for (Map.Entry<String, byte[]> e : Map.of(
                        "META-INF/neoforge.mods.toml", modToml.getBytes(StandardCharsets.UTF_8),
                        "v62_probe.mixins.json", mixinJson.getBytes(StandardCharsets.UTF_8),
                        "com/example/v62/mixin/OutlineAccessor.class", brokenIface.toByteArray(),
                        "com/example/v62/ClientHelper.class", callerCw.toByteArray()
                ).entrySet()) {
                    jos.putNextEntry(new JarEntry(e.getKey()));
                    jos.write(e.getValue());
                    jos.closeEntry();
                }
            }

            ModJarTransformer transformer =
                    new ModJarTransformer(reg, DiscoveryHookAndShimsTest.class.getClassLoader());
            var report = transformer.transformIfNeeded(rawJar, cacheDir);
            assertTrue(report.transformed());
            try (java.util.jar.JarFile jf = new java.util.jar.JarFile(report.outputJar().toFile())) {
                assertNull(jf.getJarEntry("com/example/v62/mixin/OutlineAccessor.class"),
                        "Pruned @Mixin interface must be removed from mixin package");
                JarEntry relocatedEntry = jf.getJarEntry("io/github/mcbridge/pruned/com/example/v62/mixin/OutlineAccessor.class");
                assertNotNull(relocatedEntry, "Pruned @Mixin interface must exist in pruned package");
                byte[] relocBytes = jf.getInputStream(relocatedEntry).readAllBytes();
                final boolean[] sawMixinAnn = {false};
                new org.objectweb.asm.ClassReader(relocBytes).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                        if ("Lorg/spongepowered/asm/mixin/Mixin;".equals(desc)) {
                            sawMixinAnn[0] = true;
                        }
                        return null;
                    }
                }, 0);
                assertFalse(sawMixinAnn[0], "@Mixin annotation must be stripped on relocated interface");

                byte[] helperBytes = jf.getInputStream(jf.getJarEntry("com/example/v62/ClientHelper.class")).readAllBytes();
                final List<String> helperRefs = new ArrayList<>();
                new org.objectweb.asm.ClassReader(helperBytes).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.MethodVisitor visitMethod(int acc, String n, String d, String s, String[] ex) {
                        return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            @Override
                            public void visitTypeInsn(int op, String type) { helperRefs.add(type); }
                            @Override
                            public void visitMethodInsn(int op, String owner, String n2, String d2, boolean itf) {
                                helperRefs.add(owner + "." + n2);
                            }
                        };
                    }
                }, 0);
                assertTrue(helperRefs.contains("io/github/mcbridge/pruned/com/example/v62/mixin/OutlineAccessor"));
                assertFalse(helperRefs.contains("com/example/v62/mixin/OutlineAccessor"));
            }

            // 4. BeanContext zero-arg @PostConstruct + PlayerTickEvent.Post tracking
            LegacyEventBusBridge.GLOBAL_BUS.addListener(
                    io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.PlayerTickEvent.Post.class,
                    evt -> {}
            );
            assertTrue(LegacyEventBusBridge.hasPlayerTickPostListeners());

            // 5. DualBipedRenderer skin builder returns PlayerSkin[] with fallback & slim detection
            var fallbackSkins = io.github.mcbridge.shim.vampirism.LegacyVampirismBridge
                    .buildDualBipedSkins(java.util.stream.Stream.empty());
            assertEquals(1, fallbackSkins.length);
            assertEquals(net.minecraft.world.entity.player.PlayerModelType.WIDE, fallbackSkins[0].model());
            var customSkins = io.github.mcbridge.shim.vampirism.LegacyVampirismBridge
                    .buildDualBipedSkins(java.util.stream.Stream.of(
                    net.minecraft.resources.Identifier.fromNamespaceAndPath("werewolves", "textures/entity/human/human_2_slim.png"),
                    net.minecraft.resources.Identifier.fromNamespaceAndPath("werewolves", "textures/entity/human/human_0.png")
            ));
            assertEquals(2, customSkins.length);
            assertEquals(net.minecraft.world.entity.player.PlayerModelType.SLIM, customSkins[0].model());
            assertEquals(net.minecraft.world.entity.player.PlayerModelType.WIDE, customSkins[1].model());
        } finally {
            try (var walk = Files.walk(tmpRoot)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (java.io.IOException ignored) {}
                });
            }
        }
    }

    @Test
    void v63PrunesActiveMixinWithUnguardedCastToPrunedInterface() throws Exception {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        Path tmpRoot = Files.createTempDirectory("v63-dep-prune");
        try {
            Path cacheDir = tmpRoot.resolve("cache");
            Path rawJar = tmpRoot.resolve("v63-probe.jar");

            org.objectweb.asm.ClassWriter brokenIface = new org.objectweb.asm.ClassWriter(0);
            brokenIface.visit(org.objectweb.asm.Opcodes.V21,
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_INTERFACE | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    "com/example/v63/mixin/BrokenProcessorAccessor", null, "java/lang/Object", null);
            var ma = brokenIface.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
            var tArr = ma.visitArray("targets");
            tArr.visit(null, "com.example.NonExistentTarget");
            tArr.visitEnd();
            ma.visitEnd();
            var invMv = brokenIface.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_ABSTRACT,
                    "callGetType", "()Ljava/lang/Object;", null, null);
            var ia = invMv.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Invoker;", true);
            ia.visit("value", "getType");
            ia.visitEnd();
            invMv.visitEnd();
            brokenIface.visitEnd();

            org.objectweb.asm.ClassWriter depMixin = new org.objectweb.asm.ClassWriter(
                    org.objectweb.asm.ClassWriter.COMPUTE_FRAMES | org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
            depMixin.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    "com/example/v63/mixin/DependentTemplateMixin", null, "java/lang/Object", null);
            var dma = depMixin.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
            var dtArr = dma.visitArray("value");
            dtArr.visit(null, org.objectweb.asm.Type.getObjectType("java/lang/Object"));
            dtArr.visitEnd();
            dma.visitEnd();
            var dmv = depMixin.visitMethod(org.objectweb.asm.Opcodes.ACC_PRIVATE | org.objectweb.asm.Opcodes.ACC_STATIC,
                    "lambda$test$0", "(Ljava/lang/Object;)Ljava/lang/Object;", null, null);
            dmv.visitCode();
            dmv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            dmv.visitTypeInsn(org.objectweb.asm.Opcodes.CHECKCAST, "com/example/v63/mixin/BrokenProcessorAccessor");
            dmv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                    "com/example/v63/mixin/BrokenProcessorAccessor", "callGetType", "()Ljava/lang/Object;", true);
            dmv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
            dmv.visitMaxs(0, 0);
            dmv.visitEnd();
            depMixin.visitEnd();

            org.objectweb.asm.ClassWriter healthyMixin = new org.objectweb.asm.ClassWriter(0);
            healthyMixin.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                    "com/example/v63/mixin/HealthyMixin", null, "java/lang/Object", null);
            var hma = healthyMixin.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
            var htArr = hma.visitArray("value");
            htArr.visit(null, org.objectweb.asm.Type.getObjectType("java/lang/Object"));
            htArr.visitEnd();
            hma.visitEnd();
            healthyMixin.visitEnd();

            String modToml = """
                    modLoader="javafml"
                    loaderVersion="[4,)"
                    license="MIT"
                    [[mods]]
                    modId="v63_probe"
                    version="1.0.0"
                    displayName="V63 Probe"
                    [[mixins]]
                    config="v63_probe.mixins.json"
                    """;
            String mixinJson = """
                    {
                      "required": true,
                      "package": "com.example.v63.mixin",
                      "mixins": [
                        "BrokenProcessorAccessor",
                        "DependentTemplateMixin",
                        "HealthyMixin"
                      ]
                    }
                    """;
            try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(rawJar))) {
                for (Map.Entry<String, byte[]> e : Map.of(
                        "META-INF/neoforge.mods.toml", modToml.getBytes(StandardCharsets.UTF_8),
                        "v63_probe.mixins.json", mixinJson.getBytes(StandardCharsets.UTF_8),
                        "com/example/v63/mixin/BrokenProcessorAccessor.class", brokenIface.toByteArray(),
                        "com/example/v63/mixin/DependentTemplateMixin.class", depMixin.toByteArray(),
                        "com/example/v63/mixin/HealthyMixin.class", healthyMixin.toByteArray()
                ).entrySet()) {
                    jos.putNextEntry(new JarEntry(e.getKey()));
                    jos.write(e.getValue());
                    jos.closeEntry();
                }
            }

            ModJarTransformer transformer =
                    new ModJarTransformer(reg, DiscoveryHookAndShimsTest.class.getClassLoader());
            var report = transformer.transformIfNeeded(rawJar, cacheDir);
            assertTrue(report.transformed());
            try (java.util.jar.JarFile jf = new java.util.jar.JarFile(report.outputJar().toFile())) {
                String outMixinJson = new String(
                        jf.getInputStream(jf.getJarEntry("v63_probe.mixins.json")).readAllBytes(),
                        StandardCharsets.UTF_8
                );
                assertFalse(outMixinJson.contains("BrokenProcessorAccessor"));
                assertFalse(outMixinJson.contains("DependentTemplateMixin"),
                        "Mixin with unguarded CHECKCAST to pruned interface must be pruned: " + outMixinJson);
                assertTrue(outMixinJson.contains("HealthyMixin"),
                        "Unrelated healthy mixin must stay enabled: " + outMixinJson);
                assertNotNull(jf.getJarEntry("io/github/mcbridge/pruned/com/example/v63/mixin/BrokenProcessorAccessor.class"));
                assertNull(jf.getJarEntry("com/example/v63/mixin/BrokenProcessorAccessor.class"));
            }
        } finally {
            try (var walk = Files.walk(tmpRoot)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (java.io.IOException ignored) {}
                });
            }
        }
    }

    @Test
    void v64NeutralMobNativeImageStructureAndRendererRedirectsWork() {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);
        int argb = 0xAA112233;
        int abgr = (argb & 0xFF00FF00) | ((argb & 0x00FF0000) >>> 16) | ((argb & 0x000000FF) << 16);
        assertEquals(0xAA332211, abgr);

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);

        String bear = "com/example/v64/TestBear";
        org.objectweb.asm.ClassWriter cwBear = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cwBear.visit(
                org.objectweb.asm.Opcodes.V17,
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                bear,
                null,
                "net/minecraft/world/entity/TamableAnimal",
                new String[]{"net/minecraft/world/entity/NeutralMob"}
        );
        {
            var mv = cwBear.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "getRemainingPersistentAngerTime", "()I", null, null);
            mv.visitCode();
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_5);
            mv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }
        {
            var mv = cwBear.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "setRemainingPersistentAngerTime", "(I)V", null, null);
            mv.visitCode();
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(1, 2);
            mv.visitEnd();
        }
        {
            var mv = cwBear.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "getPersistentAngerTarget", "()Ljava/util/UUID;", null, null);
            mv.visitCode();
            mv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
            mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }
        {
            var mv = cwBear.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "setPersistentAngerTarget", "(Ljava/util/UUID;)V", null, null);
            mv.visitCode();
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(1, 2);
            mv.visitEnd();
        }
        {
            var mv = cwBear.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "testGoals", "(Lnet/minecraft/world/entity/animal/bee/Bee;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitIntInsn(org.objectweb.asm.Opcodes.BIPUSH, 20);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, bear, "setRemainingPersistentAngerTime", "(I)V", false);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/world/entity/animal/bee/Bee", "getRemainingPersistentAngerTime", "()I", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            var bsm = new org.objectweb.asm.Handle(
                    org.objectweb.asm.Opcodes.H_INVOKESTATIC,
                    "java/lang/invoke/LambdaMetafactory",
                    "metafactory",
                    "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",
                    false
            );
            var impl = new org.objectweb.asm.Handle(
                    org.objectweb.asm.Opcodes.H_INVOKEINTERFACE,
                    "net/minecraft/world/entity/NeutralMob",
                    "isAngryAt",
                    "(Lnet/minecraft/world/entity/LivingEntity;)Z",
                    true
            );
            mv.visitInvokeDynamicInsn(
                    "test",
                    "(L" + bear + ";)Ljava/util/function/Predicate;",
                    bsm,
                    org.objectweb.asm.Type.getType("(Ljava/lang/Object;)Z"),
                    impl,
                    org.objectweb.asm.Type.getType("(Lnet/minecraft/world/entity/LivingEntity;)Z")
            );
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(2, 2);
            mv.visitEnd();
        }
        cwBear.visitEnd();

        byte[] rawBear = cwBear.toByteArray();
        hierarchy.indexClassBytes(rawBear);
        byte[] outBear = pipeline.transformClass(rawBear).bytes();
        var bearMethods = new java.util.HashSet<String>();
        var bearCalls = new java.util.ArrayList<String>();
        var bearIndyTargets = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(outBear).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int a, String name, String desc, String s, String[] e) {
                bearMethods.add(name + desc);
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String o, String n, String d, boolean itf) {
                        if ("testGoals".equals(name)) {
                            bearCalls.add(o + "." + n + d);
                        }
                    }

                    @Override
                    public void visitInvokeDynamicInsn(String in, String id, org.objectweb.asm.Handle b, Object... args) {
                        for (Object arg : args) {
                            if (arg instanceof org.objectweb.asm.Handle h) {
                                bearIndyTargets.add(h.getTag() + ":" + h.getOwner() + "." + h.getName() + h.getDesc());
                            }
                        }
                    }
                };
            }
        }, 0);

        assertTrue(bearMethods.contains("getPersistentAngerEndTime()J"));
        assertTrue(bearMethods.contains("setPersistentAngerEndTime(J)V"));
        assertTrue(bearMethods.contains("getPersistentAngerTarget()Lnet/minecraft/world/entity/EntityReference;"));
        assertTrue(bearMethods.contains("setPersistentAngerTarget(Lnet/minecraft/world/entity/EntityReference;)V"));
        assertTrue(bearCalls.contains(bear + ".setRemainingPersistentAngerTime(I)V"),
                "Mod own anger setter must stay intact: " + bearCalls);
        assertTrue(bearCalls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.neutralGetRemainingAngerTime(Lnet/minecraft/world/entity/NeutralMob;)I"),
                "Vanilla Bee anger getter must redirect: " + bearCalls);
        assertTrue(bearIndyTargets.stream().anyMatch(s -> s.startsWith(org.objectweb.asm.Opcodes.H_INVOKESTATIC + ":")),
                "NeutralMob::isAngryAt lambda handle must rewrite to static bridge/helper: " + bearIndyTargets);

        String callerCls = "com/example/v64/TestV64Caller";
        org.objectweb.asm.ClassWriter cwCaller = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cwCaller.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, callerCls, null, "java/lang/Object", null);
        {
            var mv = cwCaller.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                    "callAll",
                    "(Lcom/mojang/blaze3d/platform/NativeImage;Lnet/minecraft/world/level/levelgen/structure/Structure;Lnet/minecraft/client/model/EntityModel;Lnet/minecraft/world/entity/Entity;)V",
                    null,
                    null
            );
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_2);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "com/mojang/blaze3d/platform/NativeImage", "getPixelRGBA", "(II)I", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "com/mojang/blaze3d/platform/NativeImage", "getPixelsRGBA", "()[I", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/levelgen/structure/Structure", "getModifiedStructureSettings", "()Lnet/minecraft/world/level/levelgen/structure/Structure$StructureSettings;", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/client/model/EntityModel", "prepareMobModel", "(Lnet/minecraft/world/entity/Entity;FFF)V", false);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, "net/minecraft/client/model/EntityModel", "prepareMobModel", "(Lnet/minecraft/world/entity/Entity;FFF)V", false);
            mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, "net/minecraft/client/renderer/RenderType", "RENDERTYPE_LIGHTNING_SHADER", "Lnet/minecraft/client/renderer/RenderStateShard$ShaderStateShard;");
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(5, 4);
            mv.visitEnd();
        }
        cwCaller.visitEnd();

        byte[] outCaller = pipeline.transformClass(cwCaller.toByteArray()).bytes();
        var callerMethods = new java.util.ArrayList<String>();
        var callerFields = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(outCaller).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String o, String mn, String md, boolean itf) {
                        callerMethods.add(op + ":" + o + "." + mn + md);
                    }

                    @Override
                    public void visitFieldInsn(int op, String o, String fn, String fd) {
                        callerFields.add(o + "." + fn);
                    }
                };
            }
        }, 0);

        assertTrue(callerMethods.contains(org.objectweb.asm.Opcodes.INVOKESTATIC + ":io/github/mcbridge/shim/mc/LegacyClientShims.getPixelABGR(Lcom/mojang/blaze3d/platform/NativeImage;II)I"));
        assertTrue(callerMethods.contains(org.objectweb.asm.Opcodes.INVOKEVIRTUAL + ":com/mojang/blaze3d/platform/NativeImage.getPixelsABGR()[I"));
        assertTrue(callerMethods.contains(org.objectweb.asm.Opcodes.INVOKESTATIC + ":io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge.getModifiedStructureSettings(Lnet/minecraft/world/level/levelgen/structure/Structure;)Lnet/minecraft/world/level/levelgen/structure/Structure$StructureSettings;"));
        assertTrue(callerMethods.contains(org.objectweb.asm.Opcodes.INVOKESTATIC + ":io/github/mcbridge/shim/mc/LegacyClientShims.invokePrepareMobModel(Ljava/lang/Object;Lnet/minecraft/world/entity/Entity;FFF)V"));
        assertTrue(callerMethods.contains(org.objectweb.asm.Opcodes.INVOKESPECIAL + ":net/minecraft/client/model/EntityModel.prepareMobModel(Lnet/minecraft/world/entity/Entity;FFF)V"));
        assertTrue(callerFields.contains("io/github/mcbridge/shim/mc/LegacyClientShims$RenderStateShard.RENDERTYPE_LIGHTNING_SHADER"));
    }

    @Test
    void v65TreePlacersAndMaterialRulesBridgesWork() {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);

        String foliageCls = "com/example/v65/TestFoliagePlacer";
        org.objectweb.asm.ClassWriter cwFoliage = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cwFoliage.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, foliageCls, null,
                "net/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer", null);
        {
            var mv = cwFoliage.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>",
                    "(Lnet/minecraft/util/valueproviders/IntProvider;Lnet/minecraft/util/valueproviders/IntProvider;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                    "net/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer", "<init>",
                    "(Lnet/minecraft/util/valueproviders/IntProvider;Lnet/minecraft/util/valueproviders/IntProvider;)V", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(3, 3);
            mv.visitEnd();
        }
        cwFoliage.visitEnd();
        org.objectweb.asm.ClassReader crFoliageOut = new org.objectweb.asm.ClassReader(pipeline.transformClass(cwFoliage.toByteArray()).bytes());
        assertEquals("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyFoliagePlacer", crFoliageOut.getSuperName());

        String trunkCls = "com/example/v65/TestTrunkPlacer";
        org.objectweb.asm.ClassWriter cwTrunk = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cwTrunk.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, trunkCls, null,
                "net/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer", null);
        {
            var mv = cwTrunk.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "(III)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ILOAD, 1);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ILOAD, 2);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ILOAD, 3);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                    "net/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer", "<init>", "(III)V", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(4, 4);
            mv.visitEnd();
        }
        cwTrunk.visitEnd();
        org.objectweb.asm.ClassReader crTrunkOut = new org.objectweb.asm.ClassReader(pipeline.transformClass(cwTrunk.toByteArray()).bytes());
        assertEquals("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyTrunkPlacer", crTrunkOut.getSuperName());

        String rootCls = "com/example/v65/TestRootPlacer";
        org.objectweb.asm.ClassWriter cwRoot = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cwRoot.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, rootCls, null,
                "net/minecraft/world/level/levelgen/feature/rootplacers/RootPlacer", null);
        {
            var mv = cwRoot.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>",
                    "(Lnet/minecraft/util/valueproviders/IntProvider;Lnet/minecraft/world/level/levelgen/feature/stateproviders/BlockStateProvider;Ljava/util/Optional;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL,
                    "net/minecraft/world/level/levelgen/feature/rootplacers/RootPlacer", "<init>",
                    "(Lnet/minecraft/util/valueproviders/IntProvider;Lnet/minecraft/world/level/levelgen/feature/stateproviders/BlockStateProvider;Ljava/util/Optional;)V", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(4, 4);
            mv.visitEnd();
        }
        cwRoot.visitEnd();
        org.objectweb.asm.ClassReader crRootOut = new org.objectweb.asm.ClassReader(pipeline.transformClass(cwRoot.toByteArray()).bytes());
        assertEquals("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyRootPlacer", crRootOut.getSuperName());

        String callerCls = "com/example/v65/TestWorldgenCaller";
        org.objectweb.asm.ClassWriter cwCaller = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cwCaller.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, callerCls, null, "java/lang/Object", null);
        {
            var mv = cwCaller.visitMethod(
                    org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                    "call",
                    "(Lnet/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer;Lnet/minecraft/world/level/WorldGenLevel;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;ILnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/levelgen/feature/configurations/TreeConfiguration;[Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceKey;)V",
                    null, null
            );
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ILOAD, 4);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 5);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 6);
            mv.visitMethodInsn(
                    org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                    "net/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer",
                    "placeTrunk",
                    "(Lnet/minecraft/world/level/WorldGenLevel;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;ILnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/levelgen/feature/configurations/TreeConfiguration;)Ljava/util/List;",
                    false
            );
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 7);
            mv.visitMethodInsn(
                    org.objectweb.asm.Opcodes.INVOKESTATIC,
                    "net/minecraft/world/level/levelgen/SurfaceRules",
                    "isBiome",
                    "([Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/world/level/levelgen/SurfaceRules$ConditionSource;",
                    false
            );
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 8);
            mv.visitInsn(org.objectweb.asm.Opcodes.DCONST_0);
            mv.visitMethodInsn(
                    org.objectweb.asm.Opcodes.INVOKESTATIC,
                    "net/minecraft/world/level/levelgen/SurfaceRules",
                    "noiseCondition",
                    "(Lnet/minecraft/resources/ResourceKey;D)Lnet/minecraft/world/level/levelgen/SurfaceRules$ConditionSource;",
                    false
            );
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(7, 9);
            mv.visitEnd();
        }
        cwCaller.visitEnd();

        byte[] outCaller = pipeline.transformClass(cwCaller.toByteArray()).bytes();
        var callerOps = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(outCaller).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String o, String mn, String md, boolean itf) {
                        callerOps.add(o + "." + mn + md);
                    }
                };
            }
        }, 0);

        assertTrue(callerOps.contains("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge.invokePlaceTrunk(Lnet/minecraft/world/level/levelgen/feature/trunkplacers/TrunkPlacer;Lnet/minecraft/world/level/WorldGenLevel;Ljava/util/function/BiConsumer;Lnet/minecraft/util/RandomSource;ILnet/minecraft/core/BlockPos;Lio/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$TreeConfiguration;)Ljava/util/List;"),
                "Expected TrunkPlacer.placeTrunk redirect, got: " + callerOps);
        assertTrue(callerOps.contains("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge.materialIsBiome([Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/world/level/levelgen/material/condition/MaterialCondition;"),
                "Expected MaterialRules.isBiome redirect, got: " + callerOps);
        assertTrue(callerOps.contains("net/minecraft/world/level/levelgen/material/MaterialRules.noiseCondition2d(Lnet/minecraft/resources/ResourceKey;D)Lnet/minecraft/world/level/levelgen/material/condition/MaterialCondition;"),
                "Expected MaterialRules.noiseCondition2d redirect, got: " + callerOps);
    }

    @Test
    void v66PersistenceHumanoidFieldsComponentsTwilightWorldgenAndSpawnerCategoriesWork() throws Exception {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);

        // 1. Legacy entity NBT method finder finds subclass overrides and skips vanilla/bridge classes
        class DummyVanillaBase {
            public void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
                tag.putString("vanillaShouldNotRun", "bad");
            }
        }
        class DummyLegacyMob extends DummyVanillaBase {
            @Override
            public void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
                tag.putString("genotype", "dragons_v1");
            }

            public void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
            }
        }
        var foundSave = LegacyWorldgenAndDataBridge.findLegacyEntityNbtMethod(DummyLegacyMob.class, "addAdditionalSaveData");
        var foundLoad = LegacyWorldgenAndDataBridge.findLegacyEntityNbtMethod(DummyLegacyMob.class, "readAdditionalSaveData");
        assertTrue(foundSave.isPresent());
        assertTrue(foundLoad.isPresent());
        assertEquals(DummyLegacyMob.class, foundSave.get().getDeclaringClass());
        assertTrue(LegacyWorldgenAndDataBridge.findLegacyEntityNbtMethod(
                net.minecraft.world.entity.Entity.class, "addAdditionalSaveData").isEmpty());

        // 2. HumanoidModel removed fields (crouching, swimAmount, leftArmPose, rightArmPose)
        Object modelObj = new Object();
        assertFalse(LegacyClientShims.getEntityModelCrouching(modelObj));
        LegacyClientShims.setEntityModelCrouching(modelObj, true);
        assertTrue(LegacyClientShims.getEntityModelCrouching(modelObj));
        assertEquals(0.0F, LegacyClientShims.getEntityModelSwimAmount(modelObj));
        LegacyClientShims.setEntityModelSwimAmount(modelObj, 0.75F);
        assertEquals(0.75F, LegacyClientShims.getEntityModelSwimAmount(modelObj));
        assertEquals(net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY,
                LegacyClientShims.getEntityModelLeftArmPose(modelObj));
        LegacyClientShims.setEntityModelLeftArmPose(modelObj, net.minecraft.client.model.HumanoidModel.ArmPose.BOW_AND_ARROW);
        assertEquals(net.minecraft.client.model.HumanoidModel.ArmPose.BOW_AND_ARROW,
                LegacyClientShims.getEntityModelLeftArmPose(modelObj));
        LegacyClientShims.setEntityModelRightArmPose(modelObj, net.minecraft.client.model.HumanoidModel.ArmPose.BLOCK);
        assertEquals(net.minecraft.client.model.HumanoidModel.ArmPose.BLOCK,
                LegacyClientShims.getEntityModelRightArmPose(modelObj));

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);

        String werewolfModelCls = "com/example/v66/TestWerewolfModel";
        org.objectweb.asm.ClassWriter cwModel = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cwModel.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, werewolfModelCls, null,
                "net/minecraft/client/model/player/PlayerModel", null);
        {
            var mv = cwModel.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "testFields",
                    "(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
            mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, werewolfModelCls, "crouching", "Z");
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_1);
            mv.visitFieldInsn(org.objectweb.asm.Opcodes.PUTFIELD, werewolfModelCls, "swimAmount", "F");
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, werewolfModelCls,
                    "leftArmPose", "Lnet/minecraft/client/model/HumanoidModel$ArmPose;");
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            // HumanoidRenderState own fields must NOT be redirected
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD,
                    "net/minecraft/client/renderer/entity/state/HumanoidRenderState",
                    "leftArmPose", "Lnet/minecraft/client/model/HumanoidModel$ArmPose;");
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(2, 2);
            mv.visitEnd();
        }
        cwModel.visitEnd();

        var modelCalls = new java.util.ArrayList<String>();
        var modelFields = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(pipeline.transformClass(cwModel.toByteArray()).bytes())
                .accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                        return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(int op, String o, String mn, String md, boolean itf) {
                                modelCalls.add(o + "." + mn + md);
                            }

                            @Override
                            public void visitFieldInsn(int op, String o, String fn, String fd) {
                                modelFields.add(o + "." + fn);
                            }
                        };
                    }
                }, 0);
        assertTrue(modelCalls.contains("io/github/mcbridge/shim/mc/LegacyClientShims.setEntityModelCrouching(Ljava/lang/Object;Z)V"));
        assertTrue(modelCalls.contains("io/github/mcbridge/shim/mc/LegacyClientShims.setEntityModelSwimAmount(Ljava/lang/Object;F)V"));
        assertTrue(modelCalls.contains("io/github/mcbridge/shim/mc/LegacyClientShims.getEntityModelLeftArmPose(Ljava/lang/Object;)Lnet/minecraft/client/model/HumanoidModel$ArmPose;"));
        assertTrue(modelFields.contains("net/minecraft/client/renderer/entity/state/HumanoidRenderState.leftArmPose"));

        // 3. DataComponentType shims must carry streamCodec + codec for network sync & chunk persistence
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.LEGACY_HIDE_ADDITIONAL_TOOLTIP.codec());
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.LEGACY_HIDE_ADDITIONAL_TOOLTIP.streamCodec());
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.LEGACY_MAP_COLOR.codec());
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.LEGACY_MAP_COLOR.streamCodec());

        // 4. Custom namespaced spawner categories (vampirism:vampire) are preserved under monster
        String legacyBiomeJson = """
                {
                  "temperature": 0.3,
                  "downfall": 0.6,
                  "has_precipitation": false,
                  "effects": { "water_color": 6752023 },
                  "spawners": {
                    "ambient": [ { "type": "vampirism:blinding_bat", "weight": 60, "minCount": 2, "maxCount": 4 } ],
                    "vampirism:vampire": [
                      { "type": "vampirism:vampire", "weight": 80, "minCount": 1, "maxCount": 3 },
                      { "type": "vampirism:vampire_baron", "weight": 27, "minCount": 1, "maxCount": 1 }
                    ]
                  },
                  "spawn_costs": {}
                }
                """;
        byte[] upgradedBiomeBytes = io.github.mcbridge.transform.DatapackJsonUpgrader.upgradeDataJson(
                "data/vampirism/worldgen/biome/vampire_forest.json",
                legacyBiomeJson.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertNotNull(upgradedBiomeBytes);
        String upgradedBiome = new String(upgradedBiomeBytes, java.nio.charset.StandardCharsets.UTF_8);
        var upgradedRoot = com.google.gson.JsonParser.parseString(upgradedBiome).getAsJsonObject();
        var spawnsByCat = upgradedRoot.getAsJsonObject("attributes")
                .getAsJsonObject("minecraft:gameplay/natural_mob_spawns")
                .getAsJsonObject("argument")
                .getAsJsonObject("spawns_by_category");
        assertTrue(spawnsByCat.has("ambient"));
        assertTrue(spawnsByCat.has("monster"));
        assertEquals(2, spawnsByCat.getAsJsonArray("monster").size());

        // 5. Twilight Forest DensityFunction & SignText helpers + redirects
        var constantDf = LegacyWorldgenAndDataBridge.densityConstant(2.5D);
        assertEquals(2.5D, LegacyWorldgenAndDataBridge.densityMinValue(constantDf), 1e-4);
        assertEquals(2.5D, LegacyWorldgenAndDataBridge.densityMaxValue(constantDf), 1e-4);
        var gradDf = LegacyWorldgenAndDataBridge.densityYClampedGradient(0, 64, 1.0D, -1.0D);
        assertNotNull(gradDf);
        var signText = LegacyWorldgenAndDataBridge.signTextSetMessage(
                net.minecraft.world.level.block.entity.SignText.EMPTY, 0, net.minecraft.network.chat.Component.literal("TF"));
        assertEquals("TF", signText.getMessages(false).getFirst().getString());

        String tfCallerCls = "com/example/v66/TestTfWorldgenCaller";
        org.objectweb.asm.ClassWriter cwTf = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cwTf.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, tfCallerCls, null, "java/lang/Object", null);
        {
            var mv = cwTf.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                    "callTf",
                    "(Lnet/minecraft/world/level/biome/BiomeSource;Ljava/util/function/Predicate;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/biome/Climate$Sampler;Lnet/minecraft/world/level/levelgen/DensityFunction;Lnet/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageAttachment;)V",
                    null, null);
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
            mv.visitIntInsn(org.objectweb.asm.Opcodes.BIPUSH, 16);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_4);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/biome/BiomeSource",
                    "findBiomeHorizontal",
                    "(IIIIILjava/util/function/Predicate;Lnet/minecraft/util/RandomSource;ZLnet/minecraft/world/level/biome/Climate$Sampler;)Lcom/mojang/datafixers/util/Pair;",
                    false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 4);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                    "net/minecraft/world/level/levelgen/DensityFunction", "minValue", "()D", true);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP2);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 5);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                    "net/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageAttachment",
                    "radiusOffset", "()I", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitLdcInsn("minecraft:pig");
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC, "net/minecraft/world/entity/EntityType",
                    "byString", "(Ljava/lang/String;)Ljava/util/Optional;", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(10, 6);
            mv.visitEnd();
        }
        cwTf.visitEnd();

        var tfOps = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(pipeline.transformClass(cwTf.toByteArray()).bytes())
                .accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                        return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(int op, String o, String mn, String md, boolean itf) {
                                tfOps.add(o + "." + mn + md);
                            }
                        };
                    }
                }, 0);
        assertTrue(tfOps.contains("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge.findBiomeHorizontal(Lnet/minecraft/world/level/biome/BiomeSource;IIIIILjava/util/function/Predicate;Lnet/minecraft/util/RandomSource;ZLnet/minecraft/world/level/biome/Climate$Sampler;)Lcom/mojang/datafixers/util/Pair;"),
                "Got: " + tfOps);
        assertTrue(tfOps.contains("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge.densityMinValue(Lnet/minecraft/world/level/levelgen/densityfunction/DensityFunction;)D"),
                "Got: " + tfOps);
        assertTrue(tfOps.contains("net/minecraft/world/level/levelgen/feature/foliageplacers/FoliagePlacer$FoliageAttachment.radiusOffsetXZ()I"),
                "Got: " + tfOps);
        assertTrue(tfOps.contains("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge.entityTypeByString(Ljava/lang/String;)Ljava/util/Optional;"),
                "Got: " + tfOps);
    }

    @Test
    void v67RenderStateTwilightWorldgenAndVillageLifecycleWork() {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);

        // 1. ArmedEntityRenderState / HumanoidRenderState runtime shims (attackTime, attackArm, swingAnimationType, partialTick, Gui heights)
        var hrs = new net.minecraft.client.renderer.entity.state.HumanoidRenderState();
        hrs.swingAnimation = 0.42F;
        hrs.mainArm = net.minecraft.world.entity.HumanoidArm.RIGHT;
        hrs.currentSwing = new net.minecraft.world.entity.LivingEntity.SwingDescription(
                net.minecraft.world.InteractionHand.OFF_HAND,
                new net.minecraft.world.item.component.SwingAnimation(net.minecraft.world.item.SwingAnimationType.STAB, 6),
                6
        );
        assertEquals(0.42F, LegacyClientShims.getRenderStateAttackTime(hrs), 1e-5F);
        LegacyClientShims.setRenderStateAttackTime(hrs, 0.75F);
        assertEquals(0.75F, hrs.swingAnimation, 1e-5F);
        assertEquals(net.minecraft.world.entity.HumanoidArm.LEFT, LegacyClientShims.getRenderStateAttackArm(hrs));
        assertEquals(net.minecraft.world.item.SwingAnimationType.STAB, LegacyClientShims.getRenderStateSwingAnimationType(hrs));
        LegacyClientShims.setRenderStatePartialTick(hrs, 0.25F);
        assertEquals(0.25F, LegacyClientShims.getRenderStatePartialTick(hrs), 1e-5F);

        Object dummyGui = new Object();
        assertEquals(39, LegacyClientShims.getGuiLeftHeight(dummyGui));
        assertEquals(39, LegacyClientShims.getGuiRightHeight(dummyGui));
        LegacyClientShims.setGuiLeftHeight(dummyGui, 49);
        LegacyClientShims.setGuiRightHeight(dummyGui, 59);
        assertEquals(49, LegacyClientShims.getGuiLeftHeight(dummyGui));
        assertEquals(59, LegacyClientShims.getGuiRightHeight(dummyGui));

        // 2. RenderData getRenderDataOrThrow shares LegacyVanillaTypesBridge map
        var key = new net.minecraft.util.context.ContextKey<String>(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("mc_bridge", "test_v67"));
        LegacyVanillaTypesBridge.setRenderData(hrs, key, "baron_data");
        assertEquals("baron_data", LegacyVanillaTypesBridge.getRenderDataOrThrow(hrs, key));

        // 3. Twilight Forest static shims (Block.CODEC, Biome.TEMPERATURE_NOISE, PLACE_BELOW_OVERWORLD_TRUNKS)
        assertNotNull(LegacyWorldgenAndDataBridge.LEGACY_BLOCK_MAP_CODEC);
        assertNotNull(LegacyWorldgenAndDataBridge.BIOME_TEMPERATURE_NOISE);
        assertNotNull(LegacyWorldgenAndDataBridge.TreeConfiguration.PLACE_BELOW_OVERWORLD_TRUNKS);

        // 4. ServerAboutToStartEvent vs ServerStartingEvent sibling hierarchy (no double firing)
        var bus = io.github.mcbridge.shim.forge.LegacyEventBusBridge.getOrCreateModBus("v67_test");
        var aboutCount = new java.util.concurrent.atomic.AtomicInteger();
        var startCount = new java.util.concurrent.atomic.AtomicInteger();
        bus.addListener(io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.ServerAboutToStartEvent.class,
                ev -> aboutCount.incrementAndGet());
        bus.addListener(io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.ServerStartingEvent.class,
                ev -> startCount.incrementAndGet());
        bus.post(new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.ServerStartingEvent(null));
        assertEquals(0, aboutCount.get());
        assertEquals(1, startCount.get());
        bus.post(new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.ServerAboutToStartEvent(null));
        assertEquals(1, aboutCount.get());

        // 5. Bytecode transforms: HumanoidRenderState subclass attackTime/attackArm/partialTick + Gui + Block.CODEC + isEmpty + DisplayInfo
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);

        String baronStateCls = "com/example/v67/BaronRenderState";
        org.objectweb.asm.ClassWriter cwState = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cwState.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, baronStateCls, null,
                "net/minecraft/client/renderer/entity/state/HumanoidRenderState", null);
        cwState.visitEnd();
        byte[] stateBytes = cwState.toByteArray();
        hierarchy.indexClassBytes(stateBytes);

        String callerCls = "com/example/v67/V67Caller";
        org.objectweb.asm.ClassWriter cwCaller = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cwCaller.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, callerCls, null, "java/lang/Object", null);
        {
            var mv = cwCaller.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                    "callAll",
                    "(L" + baronStateCls + ";Lnet/minecraft/client/gui/Gui;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/advancements/DisplayInfo;)V",
                    null, null);
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, baronStateCls, "attackTime", "F");
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, baronStateCls, "attackArm", "Lnet/minecraft/world/entity/HumanoidArm;");
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, baronStateCls, "partialTick", "F");
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, "net/minecraft/client/gui/Gui", "leftHeight", "I");
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC, "net/minecraft/world/level/block/Block", "CODEC", "Lcom/mojang/serialization/MapCodec;");
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/block/state/BlockState", "isEmpty", "()Z", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/advancements/DisplayInfo", "getIcon", "()Lnet/minecraft/world/item/ItemStackTemplate;", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(2, 4);
            mv.visitEnd();
        }
        cwCaller.visitEnd();

        var ops = new java.util.ArrayList<String>();
        var fields = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(pipeline.transformClass(cwCaller.toByteArray()).bytes())
                .accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                        return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(int op, String o, String mn, String md, boolean itf) {
                                ops.add(o + "." + mn + md);
                            }

                            @Override
                            public void visitFieldInsn(int op, String o, String fn, String fd) {
                                fields.add(o + "." + fn + ":" + fd);
                            }
                        };
                    }
                }, 0);

        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyClientShims.getRenderStateAttackTime(Ljava/lang/Object;)F"), "Got: " + ops);
        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyClientShims.getRenderStateAttackArm(Ljava/lang/Object;)Lnet/minecraft/world/entity/HumanoidArm;"), "Got: " + ops);
        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyClientShims.getRenderStatePartialTick(Ljava/lang/Object;)F"), "Got: " + ops);
        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyClientShims.getGuiLeftHeight(Ljava/lang/Object;)I"), "Got: " + ops);
        assertTrue(fields.contains("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge.LEGACY_BLOCK_MAP_CODEC:Lcom/mojang/serialization/MapCodec;"), "Got: " + fields);
        assertTrue(ops.contains("net/minecraft/world/level/block/state/BlockState.isAir()Z"), "Got: " + ops);
        assertTrue(ops.contains("net/minecraft/advancements/DisplayInfo.icon()Lnet/minecraft/world/item/ItemStackTemplate;"), "Got: " + ops);
    }

    @Test
    void v68ItemEnchantmentDensitySamplingEntityNamesAndRenderLayerWork() {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);

        // 1. ItemStack.getEnchantmentLevel & supportsEnchantment null/empty safety
        assertEquals(0, LegacyToolAndArmorItems.itemStackGetEnchantmentLevel(net.minecraft.world.item.ItemStack.EMPTY, null));
        assertFalse(LegacyToolAndArmorItems.itemStackSupportsEnchantment(net.minecraft.world.item.ItemStack.EMPTY, null));

        // 2. computeDensityFunction handles ConstantFunction, HolderHolder, clampDensityFunction, and SimpleDensityFunctionShim.rewriteChildren
        var cf = new net.minecraft.world.level.levelgen.densityfunction.generator.ConstantFunction(8.0F);
        var ctx = new LegacyWorldgenAndDataBridge.SinglePointContext(1, 64, -3);
        assertEquals(8.0D, LegacyWorldgenAndDataBridge.computeDensityFunction(cf, ctx), 1e-5D);
        var hh = new net.minecraft.world.level.levelgen.densityfunction.DensityFunctions.HolderHolder(net.minecraft.core.Holder.direct(cf));
        assertEquals(8.0D, LegacyWorldgenAndDataBridge.computeDensityFunction(hh, ctx), 1e-5D);
        var clamped = LegacyWorldgenAndDataBridge.clampDensityFunction(cf, -2.0D, 3.5D);
        assertEquals(3.5D, LegacyWorldgenAndDataBridge.computeDensityFunction(clamped, ctx), 1e-5D);

        final net.minecraft.world.level.levelgen.densityfunction.DensityFunction childRef = hh;
        var parentShim = new LegacyWorldgenAndDataBridge.SimpleDensityFunctionShim() {
            @Override
            public double compute(LegacyWorldgenAndDataBridge.FunctionContext fc) {
                return LegacyWorldgenAndDataBridge.computeDensityFunction(childRef, fc);
            }

            @Override
            public net.minecraft.world.level.levelgen.densityfunction.DensityFunction mapAll(
                    LegacyWorldgenAndDataBridge.DensityVisitor visitor
            ) {
                var rewrittenChild = LegacyWorldgenAndDataBridge.densityMapAll(childRef, visitor);
                return visitor.apply(new LegacyWorldgenAndDataBridge.SimpleDensityFunctionShim() {
                    @Override
                    public double compute(LegacyWorldgenAndDataBridge.FunctionContext fc2) {
                        return LegacyWorldgenAndDataBridge.computeDensityFunction(rewrittenChild, fc2);
                    }
                });
            }
        };
        var rewritten = parentShim.rewriteChildren(net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule.INLINE_REFERENCE);
        assertNotNull(rewritten);
        assertEquals(8.0D, LegacyWorldgenAndDataBridge.computeDensityFunction(rewritten, ctx), 1e-5D);

        // 3. EntityType.Builder.build un-namespaced name fixed to registered mod namespace for description & lootTable
        var regType = net.minecraft.world.entity.EntityType.Builder.of(
                (t, l) -> null,
                net.minecraft.world.entity.MobCategory.MONSTER
        ).sized(1.0F, 2.0F);
        var built = LegacyVanillaTypesBridge.buildEntityType(regType, "beheaded_knight");
        assertTrue(built.getDescriptionId().contains("mc_bridge"));
        var realId = net.minecraft.resources.Identifier.fromNamespaceAndPath("legendary_monsters", "beheaded_knight");
        io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.DeferredHolder.ensureItemComponentsBound(realId, built, null);
        assertEquals("entity.legendary_monsters.beheaded_knight", built.getDescriptionId());
        assertEquals("legendary_monsters:entities/beheaded_knight",
                built.getDefaultLootTable().orElseThrow().identifier().toString());

        // 4. AttributeTooltipContext.of & RenderLayer.render & EntityType.loadEntityRecursive bytecode redirects
        assertNotNull(io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.AttributeTooltipContext.of(
                null, null, null, net.minecraft.world.item.TooltipFlag.NORMAL));
        assertNull(LegacyEntityBridge.loadEntityRecursiveWithReason(null, null, null, null));

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);

        String callerCls = "com/example/v68/V68Caller";
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, callerCls, null, "java/lang/Object", null);
        {
            String mbsDesc = "Lnet/minecraft/client/renderer/MultiBufferSource;";
            var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                    "callAll",
                    "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Holder;"
                            + "Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/EntityProcessor;"
                            + "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;Lcom/mojang/blaze3d/vertex/PoseStack;" + mbsDesc + "Lnet/minecraft/world/entity/Entity;)V",
                    null, null);
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/world/item/ItemStack",
                    "getEnchantmentLevel", "(Lnet/minecraft/core/Holder;)I", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, "net/minecraft/world/item/ItemStack",
                    "supportsEnchantment", "(Lnet/minecraft/core/Holder;)Z", false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 4);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 5);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC, "net/minecraft/world/entity/EntityType",
                    "loadEntityRecursive",
                    "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/EntityProcessor;)Lnet/minecraft/world/entity/Entity;",
                    false);
            mv.visitInsn(org.objectweb.asm.Opcodes.POP);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 6);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 7);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 8);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 9);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                    "net/minecraft/client/renderer/entity/layers/RenderLayer",
                    "render",
                    "(Lcom/mojang/blaze3d/vertex/PoseStack;" + mbsDesc + "ILnet/minecraft/world/entity/Entity;FFFFFF)V",
                    false);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(12, 10);
            mv.visitEnd();
        }
        cw.visitEnd();

        var ops = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(pipeline.transformClass(cw.toByteArray()).bytes())
                .accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                        return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(int op, String o, String mn, String md, boolean itf) {
                                ops.add(o + "." + mn + md);
                            }
                        };
                    }
                }, 0);

        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyToolAndArmorItems.itemStackGetEnchantmentLevel(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Holder;)I"), "Got: " + ops);
        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyToolAndArmorItems.itemStackSupportsEnchantment(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Holder;)Z"), "Got: " + ops);
        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.loadEntityRecursiveWithReason(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/EntityProcessor;)Lnet/minecraft/world/entity/Entity;"), "Got: " + ops);
        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyClientShims.renderLayerLegacy(Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lio/github/mcbridge/shim/mc/LegacyClientShims$MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V"), "Got: " + ops);
    }

    @Test
    void v69SubmitNameTagAndMovingBlockWork() {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);

        LegacyClientShims.submitNameTagLegacy(null, null, null, 0, null, false, 0, 0.0D, null);
        LegacyClientShims.submitMovingBlockLegacy(null, null, null);

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);

        String callerCls = "com/example/v69/V69Caller";
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, callerCls, null, "java/lang/Object", null);
        {
            var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                    "callAll",
                    "(Lnet/minecraft/client/renderer/SubmitNodeCollector;Lcom/mojang/blaze3d/vertex/PoseStack;"
                            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/network/chat/Component;"
                            + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;"
                            + "Lnet/minecraft/client/renderer/block/MovingBlockRenderState;)V",
                    null, null);
            mv.visitCode();
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
            mv.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
            mv.visitInsn(org.objectweb.asm.Opcodes.DCONST_0);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 4);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                    "net/minecraft/client/renderer/SubmitNodeCollector",
                    "submitNameTag",
                    "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/phys/Vec3;ILnet/minecraft/network/chat/Component;ZIDLnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
                    true);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
            mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 5);
            mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                    "net/minecraft/client/renderer/SubmitNodeCollector",
                    "submitMovingBlock",
                    "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/block/MovingBlockRenderState;)V",
                    true);
            mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            mv.visitMaxs(11, 6);
            mv.visitEnd();
        }
        cw.visitEnd();

        var ops = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(pipeline.transformClass(cw.toByteArray()).bytes())
                .accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                        return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(int op, String o, String mn, String md, boolean itf) {
                                ops.add(o + "." + mn + md);
                            }
                        };
                    }
                }, 0);

        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyClientShims.submitNameTagLegacy(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/phys/Vec3;ILnet/minecraft/network/chat/Component;ZIDLnet/minecraft/client/renderer/state/level/CameraRenderState;)V"), "Got: " + ops);
        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyClientShims.submitMovingBlockLegacy(Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/block/MovingBlockRenderState;)V"), "Got: " + ops);
    }

    @Test
    void v70CommonHooksDeferredHolderTagsAndConfiguredFeatureLookupWork() throws Exception {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);
        net.minecraft.server.Bootstrap.bootStrap();

        // 1. CommonHooks shims (including Vampirism Hunter crossbow getProjectile)
        net.minecraft.world.item.ItemStack arrow = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW);
        assertSame(arrow, LegacyCapabilitiesAndRegistryBridge.CommonHooks.getProjectile(null, net.minecraft.world.item.ItemStack.EMPTY, arrow));
        assertSame(net.minecraft.world.item.ItemStack.EMPTY,
                LegacyCapabilitiesAndRegistryBridge.CommonHooks.getProjectile(null, net.minecraft.world.item.ItemStack.EMPTY, null));
        assertEquals(0, LegacyCapabilitiesAndRegistryBridge.CommonHooks.getLootingLevel(null, null, null));
        assertFalse(LegacyCapabilitiesAndRegistryBridge.CommonHooks.onLivingDrops(null, null, java.util.List.of(), 0, false));
        LegacyCapabilitiesAndRegistryBridge.CommonHooks.onLivingJump(null);
        LegacyCapabilitiesAndRegistryBridge.CommonHooks.validateComponent(null);
        assertNull(LegacyCapabilitiesAndRegistryBridge.CommonHooks.onInteractEntityAt(null, null, null, null));
        assertTrue(LegacyCapabilitiesAndRegistryBridge.CommonHooks.onPlayerAttackTarget(null, null));
        assertFalse(LegacyCapabilitiesAndRegistryBridge.CommonHooks.onLivingDeath(null, null));
        assertTrue(LegacyCapabilitiesAndRegistryBridge.CommonHooks.canCropGrow(null, net.minecraft.core.BlockPos.ZERO, null, true));
        assertFalse(LegacyCapabilitiesAndRegistryBridge.CommonHooks.canCropGrow(null, net.minecraft.core.BlockPos.ZERO, null, false));
        LegacyCapabilitiesAndRegistryBridge.CommonHooks.fireCropGrowPost(null, net.minecraft.core.BlockPos.ZERO, null);
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.CommonHooks.resolveLookup(net.minecraft.core.registries.Registries.ITEM));

        // 2. Standalone DeferredHolder lazily resolves registryHolder, getDelegate, tags, and HolderSet membership
        net.minecraft.resources.ResourceKey<net.minecraft.core.Registry<String>> factionRegKey =
                net.minecraft.resources.ResourceKey.createRegistryKey(
                        net.minecraft.resources.Identifier.fromNamespaceAndPath("v70_test", "faction"));
        @SuppressWarnings("unchecked")
        net.minecraft.core.MappedRegistry<String> customReg =
                (net.minecraft.core.MappedRegistry<String>) new LegacyModBusEventsBridge.RegistryBuilder<>(factionRegKey)
                        .sync(true)
                        .create();
        var defReg = LegacyDeferredRegisterBridge.DeferredRegister.create(factionRegKey, "v70_test");
        var ownedVamp = defReg.register("vampire", () -> "vampire_val");
        var ownedHunt = defReg.register("hunter", () -> "hunter_val");
        defReg.register(LegacyEventBusBridge.getOrCreateModBus("v70_faction_test"));
        LegacyDeferredRegisterBridge.DeferredRegister.flushPending(LegacyEventBusBridge.getOrCreateModBus("v70_faction_test"));

        net.minecraft.tags.TagKey<String> notNeutralTag = net.minecraft.tags.TagKey.create(
                factionRegKey, net.minecraft.resources.Identifier.fromNamespaceAndPath("v70_test", "not_neutral"));
        var vampRef = customReg.getOrThrow(ownedVamp.getKey());
        var huntRef = customReg.getOrThrow(ownedHunt.getKey());
        customReg.bindTags(java.util.Map.of(notNeutralTag, java.util.List.of(vampRef, huntRef)));
        customReg.freeze();

        var standaloneVamp = LegacyDeferredRegisterBridge.DeferredHolder.<String, String>create(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("v70_test", "vampire"), factionRegKey, "v70_test");
        var standaloneHunt = LegacyDeferredRegisterBridge.DeferredHolder.<String, String>create(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("v70_test", "hunter"), factionRegKey, "v70_test");
        assertSame(vampRef, standaloneVamp.getDelegate());
        assertSame(huntRef, standaloneHunt.getDelegate());
        assertTrue(standaloneVamp.is(notNeutralTag));
        assertTrue(standaloneHunt.is(notNeutralTag));
        assertTrue(standaloneVamp.tags().anyMatch(notNeutralTag::equals));

        var targetsForHunter = new LegacyCapabilitiesAndRegistryBridge.AndHolderSet<>(
                customReg.getOrThrow(notNeutralTag),
                new LegacyCapabilitiesAndRegistryBridge.NotHolderSet<>(customReg, net.minecraft.core.HolderSet.direct(huntRef))
        );
        assertTrue(targetsForHunter.contains(standaloneVamp.getDelegate()));
        assertTrue(targetsForHunter.contains(standaloneVamp));
        assertFalse(targetsForHunter.contains(standaloneHunt.getDelegate()));
        assertFalse(targetsForHunter.contains(standaloneHunt));

        // 3. ConfiguredFeature compatibility registry + RegistryAccess bytecode rewrite
        net.minecraft.core.MappedRegistry<net.minecraft.world.level.levelgen.feature.Feature> featReg =
                new net.minecraft.core.MappedRegistry<>(net.minecraft.core.registries.Registries.FEATURE, com.mojang.serialization.Lifecycle.stable(), false);
        net.minecraft.world.level.levelgen.feature.Feature dummyFeat = new net.minecraft.world.level.levelgen.feature.Feature() {
            @Override
            public com.mojang.serialization.MapCodec<? extends net.minecraft.world.level.levelgen.feature.Feature> codec() {
                return com.mojang.serialization.MapCodec.unit(this);
            }

            @Override
            public boolean place(
                    net.minecraft.world.level.WorldGenLevel lvl,
                    net.minecraft.world.level.chunk.ChunkGenerator gen,
                    net.minecraft.util.RandomSource rand,
                    net.minecraft.core.BlockPos pos
            ) {
                return true;
            }
        };
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.levelgen.feature.Feature> realFeatKey =
                net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.FEATURE,
                        net.minecraft.resources.Identifier.fromNamespaceAndPath("twilightforest", "canopy_tree"));
        featReg.register(realFeatKey, dummyFeat, net.minecraft.core.RegistrationInfo.BUILT_IN);
        net.minecraft.core.RegistryAccess.Frozen featAccess = new net.minecraft.core.RegistryAccess.ImmutableRegistryAccess(
                java.util.List.of(featReg)).freeze();
        net.minecraft.core.Registry<LegacyWorldgenAndDataBridge.ConfiguredFeature<?, ?>> cfReg =
                LegacyWorldgenAndDataBridge.lookupRegistryOrThrow(featAccess, LegacyWorldgenAndDataBridge.CONFIGURED_FEATURE_REGISTRY);
        assertNotNull(cfReg);
        net.minecraft.resources.ResourceKey<LegacyWorldgenAndDataBridge.ConfiguredFeature<?, ?>> canopyKey =
                net.minecraft.resources.ResourceKey.create(LegacyWorldgenAndDataBridge.CONFIGURED_FEATURE_REGISTRY,
                        net.minecraft.resources.Identifier.fromNamespaceAndPath("twilightforest", "canopy_tree"));
        var wrappedTree = cfReg.get(canopyKey).orElseThrow().value();
        assertSame(dummyFeat, wrappedTree.feature());
        assertTrue(wrappedTree.place(null, null, null, net.minecraft.core.BlockPos.ZERO));
        net.minecraft.resources.ResourceKey<LegacyWorldgenAndDataBridge.ConfiguredFeature<?, ?>> missingTreeKey =
                net.minecraft.resources.ResourceKey.create(LegacyWorldgenAndDataBridge.CONFIGURED_FEATURE_REGISTRY,
                        net.minecraft.resources.Identifier.fromNamespaceAndPath("twilightforest", "missing_tree"));
        var missingTree = cfReg.get(missingTreeKey).orElseThrow().value();
        assertFalse(missingTree.place(null, null, null, net.minecraft.core.BlockPos.ZERO));

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);
        String callerCls = "com/example/v70/V70LookupCaller";
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, callerCls, null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "getCfg",
                "(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/Registry;",
                null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEINTERFACE,
                "net/minecraft/core/RegistryAccess",
                "lookupOrThrow",
                "(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/Registry;",
                true);
        mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mv.visitMaxs(2, 2);
        mv.visitEnd();
        cw.visitEnd();

        var ops = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(pipeline.transformClass(cw.toByteArray()).bytes())
                .accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                        return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(int op, String o, String mn, String md, boolean itf) {
                                ops.add(o + "." + mn + md);
                            }
                        };
                    }
                }, 0);
        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge.lookupRegistryOrThrow(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/Registry;"),
                "Got: " + ops);
    }

    @Test
    void v71WeakIdentityMapTypedInstanceIsHolderAndRenderLivingEventWork() throws Exception {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);
        net.minecraft.server.Bootstrap.bootStrap();

        // 1. WeakIdentityMap & Entity maps never invoke key.hashCode() or equals()
        io.github.mcbridge.shim.WeakIdentityMap<Object, String> idMap = new io.github.mcbridge.shim.WeakIdentityMap<>();
        Object throwingKey = new Object() {
            @Override
            public int hashCode() {
                throw new IllegalStateException("Tried to access entity ID before ID assignment");
            }

            @Override
            public boolean equals(Object obj) {
                throw new IllegalStateException("equals() must not be called");
            }
        };
        idMap.put(throwingKey, "ok");
        assertEquals("ok", idMap.get(throwingKey));
        assertTrue(idMap.containsKey(throwingKey));
        assertEquals("ok", idMap.computeIfAbsent(throwingKey, k -> "other"));
        assertEquals("ok", idMap.remove(throwingKey));
        assertFalse(idMap.containsKey(throwingKey));

        var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        var unsafe = (sun.misc.Unsafe) unsafeField.get(null);
        net.minecraft.world.entity.Entity unassignedEntity =
                (net.minecraft.world.entity.Entity) unsafe.allocateInstance(net.minecraft.world.entity.Marker.class);
        assertThrows(IllegalStateException.class, unassignedEntity::hashCode);
        LegacyEntityBridge.setEntityNoCulling(unassignedEntity, true);
        assertTrue(LegacyEntityBridge.isEntityNoCulling(unassignedEntity));
        LegacyEntityBridge.setEntityNoCulling(unassignedEntity, false);
        assertNotNull(LegacyEntityBridge.getPersistentData(unassignedEntity));

        // 2. TypedInstance.is(Holder) works with standalone DeferredBlock/DeferredHolder & rewrites bytecode
        net.minecraft.core.Holder<net.minecraft.world.level.block.Block> stoneHolder =
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.wrapAsHolder(net.minecraft.world.level.block.Blocks.STONE);
        var deferredStone = LegacyDeferredRegisterBridge.DeferredBlock.create(
                net.minecraft.core.registries.Registries.BLOCK,
                net.minecraft.resources.Identifier.withDefaultNamespace("stone"));
        var deferredDirt = LegacyDeferredRegisterBridge.DeferredBlock.create(
                net.minecraft.core.registries.Registries.BLOCK,
                net.minecraft.resources.Identifier.withDefaultNamespace("dirt"));
        net.minecraft.world.level.block.state.BlockState stoneState =
                net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        // Raw MC 26.3 reference-equality check fails on standalone DeferredHolder wrappers:
        assertFalse(stoneState.is(deferredStone));
        assertTrue(LegacyCapabilitiesAndRegistryBridge.typedInstanceIsHolder(stoneState, stoneHolder));
        assertTrue(LegacyCapabilitiesAndRegistryBridge.typedInstanceIsHolder(stoneState, deferredStone));
        assertFalse(LegacyCapabilitiesAndRegistryBridge.typedInstanceIsHolder(stoneState, deferredDirt));

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);
        String callerCls = "com/example/v71/V71IsHolderCaller";
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, callerCls, null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "isSame",
                "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Holder;)Z",
                null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/level/block/state/BlockState",
                "is",
                "(Lnet/minecraft/core/Holder;)Z",
                false);
        mv.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        mv.visitMaxs(2, 2);
        mv.visitEnd();
        cw.visitEnd();

        var ops = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(pipeline.transformClass(cw.toByteArray()).bytes())
                .accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                        return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(int op, String o, String mn, String md, boolean itf) {
                                ops.add(o + "." + mn + md);
                            }
                        };
                    }
                }, 0);
        assertTrue(ops.contains("io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge.typedInstanceIsHolder(Lnet/minecraft/core/TypedInstance;Lnet/minecraft/core/Holder;)Z"),
                "Got: " + ops);

        // 3. RenderLivingEvent 6-arg constructor
        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        var buf = LegacyClientShims.MultiBufferSource.immediate(null);
        var preEvent = new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.RenderLivingEvent.Pre(null, null, 0.5F, pose, buf, 240);
        assertEquals(0.5F, preEvent.getPartialTick(), 0.0001F);
        assertEquals(240, preEvent.getPackedLight());
        assertSame(pose, preEvent.getPoseStack());
        assertSame(buf, preEvent.getMultiBufferSource());
    }

    @Test
    void v72DatapackSyncPlayerEventsAndLivingEntityEatWork() throws Exception {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);
        net.minecraft.server.Bootstrap.bootStrap();

        // 1. OnDatapackSyncEvent + PlayerEvent bus dispatch
        var emptySync = new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.OnDatapackSyncEvent();
        assertNull(emptySync.getPlayer());
        assertNull(emptySync.getPlayerList());
        assertEquals(0L, emptySync.getRelevantPlayers().count());

        var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        var unsafe = (sun.misc.Unsafe) unsafeField.get(null);
        net.minecraft.server.level.ServerPlayer dummyPlayer =
                (net.minecraft.server.level.ServerPlayer) unsafe.allocateInstance(net.minecraft.server.level.ServerPlayer.class);
        var playerSync = new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.OnDatapackSyncEvent(null, dummyPlayer);
        assertSame(dummyPlayer, playerSync.getPlayer());
        assertSame(dummyPlayer, playerSync.getRelevantPlayers().findFirst().orElse(null));

        java.util.concurrent.atomic.AtomicInteger syncCount = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger joinCount = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger logoutCount = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger respawnCount = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger cloneCount = new java.util.concurrent.atomic.AtomicInteger();
        LegacyEventBusBridge.GLOBAL_BUS.addListener(io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.OnDatapackSyncEvent.class, e -> syncCount.incrementAndGet());
        LegacyEventBusBridge.GLOBAL_BUS.addListener(io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.PlayerEvent.PlayerLoggedInEvent.class, e -> joinCount.incrementAndGet());
        LegacyEventBusBridge.GLOBAL_BUS.addListener(io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.PlayerEvent.PlayerLoggedOutEvent.class, e -> logoutCount.incrementAndGet());
        LegacyEventBusBridge.GLOBAL_BUS.addListener(io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.PlayerEvent.PlayerRespawnEvent.class, e -> respawnCount.incrementAndGet());
        LegacyEventBusBridge.GLOBAL_BUS.addListener(io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.PlayerEvent.Clone.class, e -> cloneCount.incrementAndGet());
        LegacyEventBusBridge.GLOBAL_BUS.post(playerSync);
        LegacyEventBusBridge.GLOBAL_BUS.post(new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.PlayerEvent.PlayerLoggedInEvent(dummyPlayer));
        LegacyEventBusBridge.GLOBAL_BUS.post(new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.PlayerEvent.PlayerLoggedOutEvent(dummyPlayer));
        LegacyEventBusBridge.GLOBAL_BUS.post(new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.PlayerEvent.PlayerRespawnEvent(dummyPlayer, true));
        LegacyEventBusBridge.GLOBAL_BUS.post(new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.PlayerEvent.Clone(dummyPlayer, dummyPlayer, true));
        assertEquals(1, syncCount.get());
        assertEquals(1, joinCount.get());
        assertEquals(1, logoutCount.get());
        assertEquals(1, respawnCount.get());
        assertEquals(1, cloneCount.get());

        // 2. LivingEntity.eat runtime bridge + bytecode rewrite
        net.minecraft.world.item.ItemStack apple = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.APPLE);
        assertSame(net.minecraft.world.item.ItemStack.EMPTY,
                LegacyEntityBridge.livingEntityEat(null, null, net.minecraft.world.item.ItemStack.EMPTY));
        assertSame(apple, LegacyEntityBridge.livingEntityEat(null, null, apple));
        assertSame(apple, LegacyEntityBridge.livingEntityEat(null, null, apple, new net.minecraft.world.food.FoodProperties(4, 2.4F, false)));

        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(reg, hierarchy);
        String callerCls = "com/example/v72/V72EatCaller";
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, callerCls, null, "java/lang/Object", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "eatAll",
                "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/food/FoodProperties;)Lnet/minecraft/world/item/ItemStack;",
                null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/entity/LivingEntity",
                "eat",
                "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;",
                false);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 3);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "net/minecraft/world/entity/LivingEntity",
                "eat",
                "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/food/FoodProperties;)Lnet/minecraft/world/item/ItemStack;",
                false);
        mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mv.visitMaxs(5, 4);
        mv.visitEnd();
        cw.visitEnd();

        var ops = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(pipeline.transformClass(cw.toByteArray()).bytes())
                .accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                        return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(int op, String o, String mn, String md, boolean itf) {
                                ops.add(o + "." + mn + md);
                            }
                        };
                    }
                }, 0);
        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.livingEntityEat(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"),
                "Got: " + ops);
        assertTrue(ops.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.livingEntityEat(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/food/FoodProperties;)Lnet/minecraft/world/item/ItemStack;"),
                "Got: " + ops);
    }

    @Test
    void v73Forge1194MaterialFeatureEventsAndShimsWork() {
        assertEquals("73", ModJarTransformer.BRIDGE_FORMAT_VERSION);
        net.minecraft.server.Bootstrap.bootStrap();
        // LegacyMaterial & LegacyMaterialColor SRG fields and BlockBehaviour.Properties helpers
        assertFalse(LegacyWorldgenAndDataBridge.LegacyMaterial.f_76296_.isSolid());
        assertTrue(LegacyWorldgenAndDataBridge.LegacyMaterial.f_76305_.isLiquid());
        assertTrue(LegacyWorldgenAndDataBridge.LegacyMaterial.f_76278_.isSolid());
        assertNotNull(LegacyWorldgenAndDataBridge.LegacyMaterialColor.f_76412_.toMapColor());
        assertNotNull(LegacyWorldgenAndDataBridge.blockPropertiesOf(
                LegacyWorldgenAndDataBridge.LegacyMaterial.f_76272_,
                LegacyWorldgenAndDataBridge.LegacyMaterialColor.f_76412_));
        assertNotNull(LegacyWorldgenAndDataBridge.blockStateGetMaterial(null));

        // Features & LiquidBlock shims are non-final and constructible
        assertNotNull(new LegacyWorldgenAndDataBridge.LegacyRandomPatchFeature(null));
        assertNotNull(new LegacyWorldgenAndDataBridge.LegacyBlockPileFeature(null));
        assertNotNull(new LegacyWorldgenAndDataBridge.LegacyLakeFeature(null));
        assertNotNull(new LegacyWorldgenAndDataBridge.LegacyOreFeature(null));
        assertNotNull(new LegacyWorldgenAndDataBridge.BlockPileConfiguration(null));
        assertNotNull(LegacyWorldgenAndDataBridge.createLiquidBlock(() -> null, null));

        // Events & Forge 1.19.x shims
        var dseEvent = new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.RegisterDimensionSpecialEffectsEvent();
        var dse = new LegacyClientShims.DimensionSpecialEffects(
                Float.NaN, true, LegacyClientShims.DimensionSpecialEffects.SkyType.NONE, false, false);
        dseEvent.register(net.minecraft.resources.Identifier.fromNamespaceAndPath("candylands", "candylands"), dse);
        assertEquals(dse, io.github.mcbridge.shim.forge.LegacyClientEventsBridge.RegisterDimensionSpecialEffectsEvent.getRegistered()
                .get(net.minecraft.resources.Identifier.fromNamespaceAndPath("candylands", "candylands")));

        assertNotNull(LegacyCapabilitiesAndRegistryBridge.PlantType.PLAINS);
        assertNotNull(LegacyCapabilitiesAndRegistryBridge.PlantType.WATER);
        assertEquals(4, new LegacyCapabilitiesAndRegistryBridge.EntityArmorInvWrapper(null).getSlots());
        assertEquals(2, new LegacyCapabilitiesAndRegistryBridge.EntityHandsInvWrapper(null).getSlots());
        var ish = new LegacyCapabilitiesAndRegistryBridge.ItemStackHandler(3);
        assertNotNull(ish.serializeNBT());
        ish.deserializeNBT(new net.minecraft.nbt.CompoundTag());

        var dimEvent = new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.PlayerChangedDimensionEvent(
                null, net.minecraft.world.level.Level.OVERWORLD, net.minecraft.world.level.Level.NETHER);
        assertEquals(net.minecraft.world.level.Level.OVERWORLD, dimEvent.getFrom());
        assertEquals(net.minecraft.world.level.Level.NETHER, dimEvent.getTo());
        assertNull(new io.github.mcbridge.shim.forge.LegacyGameplayEventsBridge.ItemTossEvent(null, null).getEntity());

        LegacyToolAndArmorItems.LegacyTier tier = new LegacyToolAndArmorItems.LegacyTier() {
            @Override public int getUses() { return 100; }
            @Override public float getSpeed() { return 4.0F; }
            @Override public float getAttackDamageBonus() { return 1.0F; }
            @Override public int getEnchantmentValue() { return 10; }
        };
        assertEquals(2, tier.getLevel());

        // Bytecode transform of Forge 1.19.4 feature & block & event & model references
        ClassTransformPipeline pipeline = new ClassTransformPipeline(
                new BridgeMappingsRegistry(),
                new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader())
        );
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "com/example/Synthetic1194Feature", null,
                "net/minecraft/world/level/levelgen/feature/RandomPatchFeature", null);
        var mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_STATIC,
                "probe",
                "(Lnet/minecraftforge/event/CreativeModeTabEvent$Register;Lnet/minecraftforge/client/event/RegisterDimensionSpecialEffectsEvent;Lnet/minecraft/client/model/CodModel;)Ljava/lang/Object;",
                null, null);
        mv.visitCode();
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,
                "net/minecraft/world/level/material/Material", "f_76305_",
                "Lnet/minecraft/world/level/material/Material;");
        mv.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,
                "net/minecraft/world/level/material/MaterialColor", "f_76412_",
                "Lnet/minecraft/world/level/material/MaterialColor;");
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "net/minecraft/world/level/block/state/BlockBehaviour$Properties",
                "m_60944_",
                "(Lnet/minecraft/world/level/material/Material;Lnet/minecraft/world/level/material/MaterialColor;)Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;",
                false);
        mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mv.visitMaxs(3, 3);
        mv.visitEnd();
        cw.visitEnd();

        byte[] transformed = pipeline.transformClass(cw.toByteArray()).bytes();
        var info = new java.util.concurrent.atomic.AtomicReference<String>();
        var calls = new java.util.ArrayList<String>();
        new org.objectweb.asm.ClassReader(transformed).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public void visit(int v, int a, String name, String sig, String superName, String[] interfaces) {
                info.set(superName);
            }

            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                calls.add(n + d);
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String o, String mn, String md, boolean itf) {
                        calls.add(o + "." + mn + md);
                    }
                };
            }
        }, 0);
        assertEquals("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge$LegacyRandomPatchFeature", info.get());
        assertTrue(calls.stream().anyMatch(c -> c.contains("LegacyWorldgenAndDataBridge.blockPropertiesOf")), "Got: " + calls);
        assertTrue(calls.stream().anyMatch(c -> c.contains("CreativeModeTabEvent$Register") && c.contains("LegacyModBusEventsBridge")), "Got: " + calls);
        assertTrue(calls.stream().anyMatch(c -> c.contains("net/minecraft/client/model/animal/fish/CodModel")), "Got: " + calls);
    }

    private static byte[] buildSubscriberClass(
            String internalName,
            String classAnnDesc,
            String busEnum,
            String distEnum,
            String eventParamDesc,
            boolean isStatic
    ) {
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC,
                internalName, null, "java/lang/Object", null);
        var av = cw.visitAnnotation(classAnnDesc, true);
        if (busEnum != null) {
            av.visitEnum("bus", "Lnet/neoforged/fml/common/EventBusSubscriber$Bus;", busEnum);
        }
        if (distEnum != null) {
            var arr = av.visitArray("value");
            arr.visitEnum(null, "Lnet/neoforged/api/distmarker/Dist;", distEnum);
            arr.visitEnd();
        }
        av.visitEnd();
        int access = org.objectweb.asm.Opcodes.ACC_PUBLIC | (isStatic ? org.objectweb.asm.Opcodes.ACC_STATIC : 0);
        var mv = cw.visitMethod(access, "onEvent", "(" + eventParamDesc + ")V", null, null);
        mv.visitAnnotation("Lnet/neoforged/bus/api/SubscribeEvent;", true).visitEnd();
        mv.visitCode();
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(0, 1);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
