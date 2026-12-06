package io.github.mcbridge;

import io.github.mcbridge.metadata.MiniJson;
import io.github.mcbridge.metadata.ModMetadataRewriter;
import io.github.mcbridge.transform.BridgeMappingsRegistry;
import io.github.mcbridge.transform.ClassHierarchyIndex;
import io.github.mcbridge.transform.ClassTransformPipeline;
import io.github.mcbridge.transform.DatapackJsonUpgrader;
import io.github.mcbridge.transform.MixinAndWidenerRewriter;
import io.github.mcbridge.transform.ModJarTransformer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class BytecodeAndJarTransformTest {

    @Test
    void transformsLegacy261And120CallsAndRenderPearlMovesTo263() throws Exception {
        byte[] sampleClass = buildSampleLegacyClientClass();

        ClassHierarchyIndex idx = new ClassHierarchyIndex(getClass().getClassLoader());
        ClassTransformPipeline pipeline = new ClassTransformPipeline(new BridgeMappingsRegistry(), idx);

        ClassTransformPipeline.TransformResult res = pipeline.transformClass(sampleClass);
        assertTrue(res.modified());

        ClassNode node = new ClassNode();
        new ClassReader(res.bytes()).accept(node, 0);

        StringBuilder invoked = new StringBuilder();
        StringBuilder fields = new StringBuilder();
        node.methods.forEach(m -> m.instructions.forEach(insn -> {
            if (insn instanceof MethodInsnNode min) {
                invoked.append(min.owner).append('.').append(min.name).append(min.desc).append('\n');
            } else if (insn instanceof org.objectweb.asm.tree.FieldInsnNode fin) {
                fields.append(fin.owner).append('.').append(fin.name).append(':').append(fin.desc).append('\n');
            }
        }));

        String calls = invoked.toString();
        String fieldRefs = fields.toString();
        assertEquals("io/github/mcbridge/shim/mc/LegacyToolAndArmorItems$LegacyAxeItem", node.superName);
        assertTrue(calls.contains("net/minecraft/world/phys/Vec3.atCenterOf(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/world/phys/Vec3;"));
        assertTrue(calls.contains("io/github/mcbridge/shim/mc/LegacyEntityBridge.knockback(Lnet/minecraft/world/entity/LivingEntity;DDD)V"));
        assertTrue(fieldRefs.contains("io/github/mcbridge/shim/fabric/WorldRenderEventsBridge.AFTER_SETUP"));
        String exerciseDesc = node.methods.getFirst().desc;
        assertTrue(exerciseDesc.contains("com/mojang/renderpearl/api/pipeline/RenderPipeline"));
        assertFalse(exerciseDesc.contains("com/mojang/blaze3d/pipeline/RenderPipeline"));

        // Ensure invisible Mixin annotation string targets were also remapped
        String targetAnnotationStr = node.invisibleAnnotations.getFirst().values.get(1).toString();
        assertTrue(targetAnnotationStr.contains("com/mojang/renderpearl/api/pipeline/RenderPipeline"));
    }

    @Test
    void transformsFullModJarStripsSignaturesAndRewritesRefmapAndNestedJar() throws Exception {
        byte[] legacyClass = buildSampleLegacyClientClass();
        byte[] nestedBytes = buildMiniJar(Map.of(
                "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"nested_dep\",\"version\":\"1.0.0\",\"depends\":{\"minecraft\":\"~1.21.1\"}}".getBytes(StandardCharsets.UTF_8),
                "com/example/nested/Dummy.class", buildSimpleNoopClass("com/example/nested/Dummy")
        ));

        String refmap = """
                {
                  "mappings": {
                    "com/example/LegacyMod": {
                      "afterSetup": "Lnet/fabricmc/fabric/api/client/rendering/v1/WorldRenderEvents$AfterSetup;"
                    }
                  }
                }
                """;
        String widener = "accessWidener\tv2\tnamed\naccessible\tclass\tcom/mojang/blaze3d/pipeline/RenderPipeline\n";

        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/SIG.RSA", new byte[]{1, 2, 3, 4});
        entries.put("META-INF/SIG.SF", new byte[]{5, 6, 7, 8});
        entries.put("fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"legacy_test\",\"version\":\"1.0.0\",\"depends\":{\"minecraft\":\"*\"}}".getBytes(StandardCharsets.UTF_8));
        entries.put("com/example/LegacyMod.class", legacyClass);
        entries.put("legacy_test.refmap.json", refmap.getBytes(StandardCharsets.UTF_8));
        entries.put("legacy_test.accesswidener", widener.getBytes(StandardCharsets.UTF_8));
        entries.put("META-INF/jars/nested.jar", nestedBytes);

        Path tempDir = Files.createTempDirectory("mc-bridge-jar-test");
        Path sourceJar = tempDir.resolve("legacy_test.jar");
        Files.write(sourceJar, buildMiniJar(entries));
        Path cacheRoot = tempDir.resolve("cache");

        ModJarTransformer transformer = new ModJarTransformer();
        ModJarTransformer.JarTransformReport report = transformer.transformIfNeeded(sourceJar, cacheRoot);

        // Even though minecraft="*", wildcard bytecode probe detects legacy Blaze3D/WorldRenderEvents calls and transforms!
        assertTrue(report.transformed());
        assertEquals(ModMetadataRewriter.LoaderFlavor.FABRIC, report.loaderFlavor());
        assertEquals(1, report.modifiedClasses());
        assertEquals(1, report.nestedJarsTransformed());
        assertTrue(Files.isRegularFile(report.outputJar()));

        try (JarFile outJar = new JarFile(report.outputJar().toFile())) {
            assertNull(outJar.getJarEntry("META-INF/SIG.RSA"));
            assertNull(outJar.getJarEntry("META-INF/SIG.SF"));

            String outRefmap = new String(outJar.getInputStream(outJar.getJarEntry("legacy_test.refmap.json")).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(outRefmap.contains("io/github/mcbridge/shim/fabric/WorldRenderEventsBridge$AfterSetup"));

            String outWidener = new String(outJar.getInputStream(outJar.getJarEntry("legacy_test.accesswidener")).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(outWidener.contains("com/mojang/renderpearl/api/pipeline/RenderPipeline"));

            byte[] outNested = outJar.getInputStream(outJar.getJarEntry("META-INF/jars/nested.jar")).readAllBytes();
            try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(new ByteArrayInputStream(outNested))) {
                java.util.zip.ZipEntry ze;
                String nestedFmj = null;
                while ((ze = zis.getNextEntry()) != null) {
                    if ("fabric.mod.json".equals(ze.getName())) {
                        nestedFmj = new String(zis.readAllBytes(), StandardCharsets.UTF_8);
                    }
                }
                assertNotNull(nestedFmj);
                assertTrue(nestedFmj.contains(">=26.0"));
            }
        }
    }

    @Test
    void accessWidenerRewriterMapsMethodDescriptorsAndClassNames() {
        BridgeMappingsRegistry reg = new BridgeMappingsRegistry();
        String src = "accessWidener\tv2\tnamed\naccessible\tmethod\tcom/mojang/blaze3d/textures/TextureFormat\thasStencilAspect\t()Z\n";
        String out = MixinAndWidenerRewriter.rewriteAccessWidener(src, reg);
        assertTrue(out.contains("com/mojang/renderpearl/api/GpuFormat"));
    }

    @Test
    void transforms1165ForgeMcpResourceLocationRegistryAndJarJar() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/example/OldForge1165Calls", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "useLegacy",
                "(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/core/Registry;Lnet/minecraft/network/FriendlyByteBuf;)Ljava/lang/Object;",
                null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "net/minecraft/core/Registry", "get",
                "(Lnet/minecraft/resources/ResourceLocation;)Ljava/lang/Object;", true);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/network/FriendlyByteBuf", "writeResourceLocation",
                "(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/network/FriendlyByteBuf;", false);
        mv.visitInsn(Opcodes.POP);
        mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/inventory/InventoryMenu", "BLOCK_ATLAS",
                "Lnet/minecraft/resources/ResourceLocation;");
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(4, 4);
        mv.visitEnd();
        cw.visitEnd();

        byte[] nestedJarJar = buildMiniJar(Map.of(
                "META-INF/neoforge.mods.toml", "modLoader=\"javafml\"\n[[mods]]\nmodId=\"inner_lib\"\nversion=\"1.0.0\"\n".getBytes(StandardCharsets.UTF_8),
                "com/example/inner/Inner.class", buildSimpleNoopClass("com/example/inner/Inner")
        ));
        byte[] outerJar = buildMiniJar(Map.of(
                "META-INF/mods.toml", "modLoader=\"javafml\"\n[[mods]]\nmodId=\"old1165\"\nversion=\"1.0.0\"\n".getBytes(StandardCharsets.UTF_8),
                "com/example/OldForge1165Calls.class", cw.toByteArray(),
                "META-INF/jarjar/inner_lib-1.0.0.jar", nestedJarJar
        ));

        ModJarTransformer transformer = new ModJarTransformer();
        ModJarTransformer.TransformedBytes result = transformer.transformJarBytesForTest(outerJar, "old1165.jar");
        assertEquals(1, result.nestedTransformed());

        Path tmpJar = Files.createTempFile("mc-bridge-1165", ".jar");
        Files.write(tmpJar, result.bytes());
        try (JarFile jf = new JarFile(tmpJar.toFile())) {
            assertNotNull(jf.getJarEntry("fabric.mod.json"));
            byte[] cls = jf.getInputStream(jf.getJarEntry("com/example/OldForge1165Calls.class")).readAllBytes();
            ClassNode node = new ClassNode();
            new ClassReader(cls).accept(node, 0);
            String desc = node.methods.getFirst().desc;
            assertTrue(desc.contains("net/minecraft/core/BlockPos"));
            assertTrue(desc.contains("net/minecraft/resources/Identifier"));

            StringBuilder insns = new StringBuilder();
            node.methods.getFirst().instructions.forEach(i -> {
                if (i instanceof MethodInsnNode min) {
                    insns.append(min.owner).append('.').append(min.name).append(min.desc).append('\n');
                } else if (i instanceof org.objectweb.asm.tree.FieldInsnNode fin) {
                    insns.append(fin.owner).append('.').append(fin.name).append('\n');
                }
            });
            String dump = insns.toString();
            assertTrue(dump.contains("io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge.safeRegistryGet(Lnet/minecraft/core/Registry;Lnet/minecraft/resources/Identifier;)Ljava/lang/Object;"));
            assertTrue(dump.contains("net/minecraft/network/FriendlyByteBuf.writeIdentifier(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/network/FriendlyByteBuf;"));
            assertTrue(dump.contains("net/minecraft/client/renderer/texture/TextureAtlas.LOCATION_BLOCKS"));
        }
    }

    @Test
    void restoresRemovedAabbInfiniteAndMakesStaticRandomSourcesThreadSafe() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V51Caller", null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "RANDOM",
                "Lnet/minecraft/util/RandomSource;", null, null).visitEnd();

        MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitMethodInsn(Opcodes.INVOKESTATIC, "net/minecraft/util/RandomSource", "create",
                "()Lnet/minecraft/util/RandomSource;", true);
        clinit.visitFieldInsn(Opcodes.PUTSTATIC, "com/example/V51Caller", "RANDOM",
                "Lnet/minecraft/util/RandomSource;");
        clinit.visitInsn(Opcodes.RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();

        MethodVisitor inf = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "infinite",
                "()Lnet/minecraft/world/phys/AABB;", null, null);
        inf.visitCode();
        inf.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/phys/AABB", "INFINITE",
                "Lnet/minecraft/world/phys/AABB;");
        inf.visitInsn(Opcodes.ARETURN);
        inf.visitMaxs(0, 0);
        inf.visitEnd();
        cw.visitEnd();

        ClassTransformPipeline pipeline = new ClassTransformPipeline(
                new BridgeMappingsRegistry(),
                new ClassHierarchyIndex(BytecodeAndJarTransformTest.class.getClassLoader())
        );
        ClassTransformPipeline.TransformResult res = pipeline.transformClass(cw.toByteArray());
        assertTrue(res.modified());

        byte[] bytes = res.bytes();
        ClassLoader memLoader = new ClassLoader(BytecodeAndJarTransformTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                if ("com.example.V51Caller".equals(name)) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
                throw new ClassNotFoundException(name);
            }
        };
        Class<?> cls = memLoader.loadClass("com.example.V51Caller");
        net.minecraft.world.phys.AABB infinite =
                (net.minecraft.world.phys.AABB) cls.getMethod("infinite").invoke(null);
        assertEquals(Double.NEGATIVE_INFINITY, infinite.minX);
        assertEquals(Double.POSITIVE_INFINITY, infinite.maxY);
        Object random = cls.getField("RANDOM").get(null);
        assertInstanceOf(net.minecraft.util.RandomSource.class, random);
        assertTrue(random.getClass().getSimpleName().contains("ThreadSafe"),
                "static RandomSource.create() should become thread-safe, got " + random.getClass().getName());
    }

    private static byte[] buildSampleLegacyClientClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/example/LegacyMod", null, "net/minecraft/world/item/AxeItem", null);

        AnnotationVisitor av = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor arr = av.visitArray("targets");
        arr.visit(null, "com/mojang/blaze3d/pipeline/RenderPipeline");
        arr.visitEnd();
        av.visitEnd();

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "exercise",
                "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V",
                null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/core/BlockPos", "getCenter", "()Lnet/minecraft/world/phys/Vec3;", false);
        mv.visitInsn(Opcodes.POP);

        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.DCONST_1);
        mv.visitInsn(Opcodes.DCONST_0);
        mv.visitInsn(Opcodes.DCONST_1);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/entity/LivingEntity", "knockback", "(DDD)V", false);

        mv.visitFieldInsn(Opcodes.GETSTATIC, "net/fabricmc/fabric/api/client/rendering/v1/WorldRenderEvents", "AFTER_SETUP", "Lnet/fabricmc/fabric/api/event/Event;");
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(7, 4);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildSimpleNoopClass(String internalName) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildMiniJar(Map<String, byte[]> files) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (JarOutputStream jos = new JarOutputStream(baos)) {
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                JarEntry je = new JarEntry(entry.getKey());
                je.setTime(0L);
                jos.putNextEntry(je);
                jos.write(entry.getValue());
                jos.closeEntry();
            }
        }
        return baos.toByteArray();
    }

    @Test
    void sanitizesMixinConfigsFiltersMissingEntriesAndStripsForgeSrgRefmaps() throws Exception {
        byte[] manifest = "Manifest-Version: 1.0\r\nMixinConfigs: present.mixins.json,citadel_missing.mixins.json\r\n\r\n"
                .getBytes(StandardCharsets.UTF_8);
        byte[] toml = "modLoader=\"javafml\"\n[[mods]]\nmodId=\"mixtest\"\nversion=\"1.0.0\"\n"
                .getBytes(StandardCharsets.UTF_8);
        byte[] mixinCfg = """
                {
                  "required": true,
                  "package": "com.example.mixtest.mixin",
                  "plugin": "com.example.mixtest.LegacyPlugin",
                  "refmap": "mixtest.refmap.json",
                  "mixins": ["DummyMixin"],
                  "injectors": {"defaultRequire": 1}
                }
                """.getBytes(StandardCharsets.UTF_8);
        byte[] srgRefmap = """
                {
                  "mappings": {
                    "com/example/mixtest/mixin/DummyMixin": {
                      "canTargetEntity": "Lnet/minecraft/world/entity/monster/warden/Warden;m_219385_(Lnet/minecraft/world/entity/Entity;)Z"
                    }
                  },
                  "data": {
                    "searge": {}
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);

        byte[] jarBytes = buildMiniJar(Map.of(
                "META-INF/MANIFEST.MF", manifest,
                "META-INF/mods.toml", toml,
                "present.mixins.json", mixinCfg,
                "mixtest.refmap.json", srgRefmap,
                "com/example/mixtest/mixin/DummyMixin.class", buildSimpleNoopClass("com/example/mixtest/mixin/DummyMixin")
        ));

        ModJarTransformer.TransformedBytes out = new ModJarTransformer().transformJarBytesForTest(jarBytes, "mixtest.jar");
        Path tmp = Files.createTempFile("mc-bridge-mixtest", ".jar");
        Files.write(tmp, out.bytes());
        try (JarFile jf = new JarFile(tmp.toFile())) {
            String fmj = new String(jf.getInputStream(jf.getJarEntry("fabric.mod.json")).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(fmj.contains("present.mixins.json"));
            assertFalse(fmj.contains("citadel_missing.mixins.json"));

            Map<String, Object> rewrittenCfg = MiniJson.parseObject(
                    new String(jf.getInputStream(jf.getJarEntry("present.mixins.json")).readAllBytes(), StandardCharsets.UTF_8));
            assertEquals(Boolean.FALSE, rewrittenCfg.get("required"));
            assertEquals("io.github.mcbridge.loader.BridgeMixinGuardPlugin", rewrittenCfg.get("plugin"));
            assertNull(rewrittenCfg.get("refmap"));
            Map<String, Object> injectors = MiniJson.asObject(rewrittenCfg.get("injectors"));
            assertNotNull(injectors);
            assertEquals(0L, ((Number) injectors.get("defaultRequire")).longValue());

            JarEntry metaJe = jf.getJarEntry(io.github.mcbridge.loader.BridgeMixinGuardPlugin.META_RESOURCE);
            assertNotNull(metaJe);
            String metaJson = new String(jf.getInputStream(metaJe).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(metaJson.contains("com.example.mixtest.LegacyPlugin"));
        }
    }

    @Test
    void remapsLevelRendererGizmoMixinMethodAndGuardPluginRejectsBrokenMixins() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "com/example/TestGizmoMixin", null, "java/lang/Object", null);
        AnnotationVisitor mAnn = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor valArr = mAnn.visitArray("value");
        valArr.visit(null, org.objectweb.asm.Type.getObjectType("net/minecraft/client/renderer/LevelRenderer"));
        valArr.visitEnd();
        mAnn.visitEnd();

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "onGizmo",
                "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V", null, null);
        AnnotationVisitor inj = mv.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor mArr = inj.visitArray("method");
        mArr.visit(null, "collectPerFrameGizmos");
        mArr.visitEnd();
        inj.visitEnd();
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 1);
        mv.visitEnd();
        cw.visitEnd();

        ClassTransformPipeline pipeline = new ClassTransformPipeline(
                new BridgeMappingsRegistry(),
                new ClassHierarchyIndex(BytecodeAndJarTransformTest.class.getClassLoader())
        );
        ClassTransformPipeline.TransformResult res = pipeline.transformClass(cw.toByteArray());
        assertTrue(res.modified());

        ClassNode remappedNode = new ClassNode();
        new ClassReader(res.bytes()).accept(remappedNode, 0);
        var injAnn = remappedNode.methods.getFirst().visibleAnnotations.getFirst();
        @SuppressWarnings("unchecked")
        var injectedTargets = (java.util.List<String>) injAnn.values.get(1);
        assertEquals(java.util.List.of("collectPerFrameRenderThreadGizmos"), injectedTargets);

        // Guard plugin validation using live MC 26.3 LevelRenderer & Warden targets
        io.github.mcbridge.loader.BridgeMixinGuardPlugin guard = new io.github.mcbridge.loader.BridgeMixinGuardPlugin();
        assertFalse(guard.evaluateCompatibility(
                "net.minecraft.world.item.SuspiciousStewItem",
                "com.example.MissingTargetMixin",
                null
        ));

        ClassWriter brokenCw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        brokenCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "com/example/BrokenWardenMixin", null, "java/lang/Object", null);
        AnnotationVisitor bInj = brokenCw.visitMethod(Opcodes.ACC_PUBLIC, "bad", "()V", null, null)
                .visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor bArr = bInj.visitArray("method");
        bArr.visit(null, "nonExistentMethodIn263(I)V");
        bArr.visitEnd();
        bInj.visitEnd();
        brokenCw.visitEnd();
        byte[] brokenBytes = brokenCw.toByteArray();

        ClassWriter validCw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        validCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "com/example/ValidWardenMixin", null, "java/lang/Object", null);
        AnnotationVisitor vInj = validCw.visitMethod(Opcodes.ACC_PUBLIC, "ok", "()V", null, null)
                .visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor vArr = vInj.visitArray("method");
        vArr.visit(null, "canTargetEntity");
        vArr.visitEnd();
        vInj.visitEnd();
        validCw.visitEnd();
        byte[] validBytes = validCw.toByteArray();

        ClassLoader prev = Thread.currentThread().getContextClassLoader();
        ClassLoader custom = new ClassLoader(prev) {
            @Override
            public java.io.InputStream getResourceAsStream(String name) {
                if ("com/example/BrokenWardenMixin.class".equals(name)) {
                    return new ByteArrayInputStream(brokenBytes);
                }
                if ("com/example/ValidWardenMixin.class".equals(name)) {
                    return new ByteArrayInputStream(validBytes);
                }
                return super.getResourceAsStream(name);
            }
        };
        Thread.currentThread().setContextClassLoader(custom);
        try {
            assertFalse(guard.evaluateCompatibility(
                    "net.minecraft.world.entity.monster.warden.Warden",
                    "com.example.BrokenWardenMixin",
                    null
            ));
            assertTrue(guard.evaluateCompatibility(
                    "net.minecraft.world.entity.monster.warden.Warden",
                    "com.example.ValidWardenMixin",
                    null
            ));
        } finally {
            Thread.currentThread().setContextClassLoader(prev);
        }

        // Verify strict callback prefix, @Accessor field type, and @Invoker return type checks
        ClassWriter badPrefixCw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        badPrefixCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "com/example/BadWardenPrefixMixin", null, "java/lang/Object", null);
        AnnotationVisitor bpInj = badPrefixCw.visitMethod(Opcodes.ACC_PUBLIC, "badPrefix",
                        "(Ljava/lang/String;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V", null, null)
                .visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor bpArr = bpInj.visitArray("method");
        bpArr.visit(null, "canTargetEntity");
        bpArr.visitEnd();
        bpInj.visitEnd();
        badPrefixCw.visitEnd();

        ClassWriter badInvCw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        badInvCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "com/example/BadMobEffectInvoker", null, "java/lang/Object", null);
        badInvCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "invokeTickDownDuration", "()I", null, null)
                .visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Invoker;", true).visitEnd();
        badInvCw.visitEnd();

        ClassWriter badAccCw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        badAccCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "com/example/BadTargetingAccessor", null, "java/lang/Object", null);
        AnnotationVisitor accAnn = badAccCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "getSelector",
                        "()Ljava/util/function/Predicate;", null, null)
                .visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Accessor;", true);
        accAnn.visit("value", "selector");
        accAnn.visitEnd();
        badAccCw.visitEnd();

        byte[] bpBytes = badPrefixCw.toByteArray();
        byte[] invBytes = badInvCw.toByteArray();
        byte[] accBytes = badAccCw.toByteArray();
        ClassLoader customStrict = new ClassLoader(prev) {
            @Override
            public java.io.InputStream getResourceAsStream(String name) {
                return switch (name) {
                    case "com/example/BadWardenPrefixMixin.class" -> new ByteArrayInputStream(bpBytes);
                    case "com/example/BadMobEffectInvoker.class" -> new ByteArrayInputStream(invBytes);
                    case "com/example/BadTargetingAccessor.class" -> new ByteArrayInputStream(accBytes);
                    default -> super.getResourceAsStream(name);
                };
            }
        };
        Thread.currentThread().setContextClassLoader(customStrict);
        try {
            assertFalse(guard.evaluateCompatibility(
                    "net.minecraft.world.entity.monster.warden.Warden",
                    "com.example.BadWardenPrefixMixin",
                    null
            ));
            assertFalse(guard.evaluateCompatibility(
                    "net.minecraft.world.effect.MobEffectInstance",
                    "com.example.BadMobEffectInvoker",
                    null
            ));
            assertFalse(guard.evaluateCompatibility(
                    "net.minecraft.world.entity.ai.targeting.TargetingConditions",
                    "com.example.BadTargetingAccessor",
                    null
            ));
        } finally {
            Thread.currentThread().setContextClassLoader(prev);
        }
    }

    @Test
    void rewritesLegacyOptionInstanceConsumerConstructorAndClientEventOverloads() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/OptionCaller", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "buildOption",
                "(Lnet/minecraft/client/OptionInstance$TooltipSupplier;"
                        + "Lnet/minecraft/client/OptionInstance$CaptionBasedToString;"
                        + "Lnet/minecraft/client/OptionInstance$ValueSet;"
                        + "Ljava/lang/Object;Ljava/util/function/Consumer;)Lnet/minecraft/client/OptionInstance;",
                null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, "net/minecraft/client/OptionInstance");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("options.test.sample");
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "net/minecraft/client/OptionInstance", "<init>",
                "(Ljava/lang/String;Lnet/minecraft/client/OptionInstance$TooltipSupplier;"
                        + "Lnet/minecraft/client/OptionInstance$CaptionBasedToString;"
                        + "Lnet/minecraft/client/OptionInstance$ValueSet;"
                        + "Ljava/lang/Object;Ljava/util/function/Consumer;)V",
                false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassTransformPipeline pipeline = new ClassTransformPipeline(
                new BridgeMappingsRegistry(),
                new ClassHierarchyIndex(BytecodeAndJarTransformTest.class.getClassLoader())
        );
        ClassTransformPipeline.TransformResult res = pipeline.transformClass(cw.toByteArray());
        assertTrue(res.modified());

        byte[] transformed = res.bytes();
        ClassLoader memLoader = new ClassLoader(BytecodeAndJarTransformTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                if ("com.example.OptionCaller".equals(name)) {
                    return defineClass(name, transformed, 0, transformed.length);
                }
                throw new ClassNotFoundException(name);
            }
        };
        Class<?> cls = memLoader.loadClass("com.example.OptionCaller");
        var method = cls.getDeclaredMethods()[0];
        boolean[] called = {false};
        Object opt = method.invoke(
                null,
                net.minecraft.client.OptionInstance.noTooltip(),
                (net.minecraft.client.OptionInstance.CaptionBasedToString<Boolean>) (c, v) -> c,
                net.minecraft.client.OptionInstance.BOOLEAN_VALUES,
                Boolean.TRUE,
                (java.util.function.Consumer<Boolean>) b -> called[0] = true
        );
        @SuppressWarnings("unchecked")
        var realOpt = assertInstanceOf(net.minecraft.client.OptionInstance.class, opt);
        assertEquals(Boolean.TRUE, realOpt.get());
        for (var f : net.minecraft.client.OptionInstance.class.getDeclaredFields()) {
            if (net.minecraft.client.OptionInstance.ValueUpdateListener.class.isAssignableFrom(f.getType())) {
                f.setAccessible(true);
                @SuppressWarnings("unchecked")
                var listener = (net.minecraft.client.OptionInstance.ValueUpdateListener<Boolean>) f.get(realOpt);
                listener.valueChanged(Boolean.FALSE);
            }
        }
        assertTrue(called[0]);

        // Exercise newly added client extension/event overloads and constructors
        var ext = new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.RegisterClientExtensionsEvent();
        ext.registerItem(new io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.IClientItemExtensions() {},
                (net.minecraft.world.item.Item) null);
        ext.registerBlock(new io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.IClientBlockExtensions() {},
                (net.minecraft.world.level.block.Block) null);
        var addLayers = new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.EntityRenderersEvent.AddLayers();
        assertTrue(addLayers.getSkins().isEmpty());
        assertNotNull(io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.VanillaGuiLayers.EXPERIENCE_LEVEL);
        var km = io.github.mcbridge.shim.mc.LegacyClientShims.createKeyMapping("key.test.sample", 65, "key.categories.misc");
        assertNotNull(km);
    }

    @Test
    void rewritesMinecraftScreenPotionAndV16RedirectsAndGuardsMismatchedInvokers() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V16ClientCaller", null, "java/lang/Object", null);

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "getMcScreen",
                "(Lnet/minecraft/client/Minecraft;)Lnet/minecraft/client/gui/screens/Screen;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, "net/minecraft/client/Minecraft", "screen",
                "Lnet/minecraft/client/gui/screens/Screen;");
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        MethodVisitor mvSet = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "setMcScreen",
                "(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/screens/Screen;)V", null, null);
        mvSet.visitCode();
        mvSet.visitVarInsn(Opcodes.ALOAD, 0);
        mvSet.visitVarInsn(Opcodes.ALOAD, 1);
        mvSet.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/client/Minecraft", "setScreen",
                "(Lnet/minecraft/client/gui/screens/Screen;)V", false);
        mvSet.visitInsn(Opcodes.RETURN);
        mvSet.visitMaxs(0, 0);
        mvSet.visitEnd();

        MethodVisitor mvItem = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "getMcItemRen",
                "(Lnet/minecraft/client/Minecraft;)Lnet/minecraft/client/renderer/entity/ItemRenderer;", null, null);
        mvItem.visitCode();
        mvItem.visitVarInsn(Opcodes.ALOAD, 0);
        mvItem.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/client/Minecraft", "getItemRenderer",
                "()Lnet/minecraft/client/renderer/entity/ItemRenderer;", false);
        mvItem.visitInsn(Opcodes.ARETURN);
        mvItem.visitMaxs(0, 0);
        mvItem.visitEnd();

        MethodVisitor mvPotion = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "getHealingPotion",
                "()Lnet/minecraft/core/Holder$Reference;", null, null);
        mvPotion.visitCode();
        mvPotion.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/item/alchemy/Potions", "STRONG_HEALING",
                "Lnet/minecraft/core/Holder$Reference;");
        mvPotion.visitInsn(Opcodes.ARETURN);
        mvPotion.visitMaxs(0, 0);
        mvPotion.visitEnd();

        MethodVisitor mvTeam = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "teamCol",
                "(Lnet/minecraft/world/scores/PlayerTeam;)Lnet/minecraft/ChatFormatting;", null, null);
        mvTeam.visitCode();
        mvTeam.visitVarInsn(Opcodes.ALOAD, 0);
        mvTeam.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/scores/PlayerTeam", "getColor",
                "()Lnet/minecraft/ChatFormatting;", false);
        mvTeam.visitInsn(Opcodes.ARETURN);
        mvTeam.visitMaxs(0, 0);
        mvTeam.visitEnd();

        MethodVisitor mvKey = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "keyDown",
                "(Lcom/mojang/blaze3d/platform/Window;I)Z", null, null);
        mvKey.visitCode();
        mvKey.visitVarInsn(Opcodes.ALOAD, 0);
        mvKey.visitVarInsn(Opcodes.ILOAD, 1);
        mvKey.visitMethodInsn(Opcodes.INVOKESTATIC, "com/mojang/blaze3d/platform/InputConstants", "isKeyDown",
                "(Lcom/mojang/blaze3d/platform/Window;I)Z", false);
        mvKey.visitInsn(Opcodes.IRETURN);
        mvKey.visitMaxs(0, 0);
        mvKey.visitEnd();

        MethodVisitor mvChunk = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "chunkX",
                "(Lnet/minecraft/network/protocol/game/ClientboundLevelChunkWithLightPacket;)I", null, null);
        mvChunk.visitCode();
        mvChunk.visitVarInsn(Opcodes.ALOAD, 0);
        mvChunk.visitMethodInsn(Opcodes.INVOKEVIRTUAL,
                "net/minecraft/network/protocol/game/ClientboundLevelChunkWithLightPacket", "getX", "()I", false);
        mvChunk.visitInsn(Opcodes.IRETURN);
        mvChunk.visitMaxs(0, 0);
        mvChunk.visitEnd();
        cw.visitEnd();

        ClassTransformPipeline pipeline = new ClassTransformPipeline(
                new BridgeMappingsRegistry(),
                new ClassHierarchyIndex(BytecodeAndJarTransformTest.class.getClassLoader())
        );
        ClassTransformPipeline.TransformResult res = pipeline.transformClass(cw.toByteArray());
        assertTrue(res.modified());

        byte[] bytes = res.bytes();
        ClassLoader memLoader = new ClassLoader(BytecodeAndJarTransformTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                if ("com.example.V16ClientCaller".equals(name)) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
                throw new ClassNotFoundException(name);
            }
        };
        Class<?> cls = memLoader.loadClass("com.example.V16ClientCaller");
        assertNull(cls.getMethod("getMcScreen", net.minecraft.client.Minecraft.class).invoke(null, (Object) null));
        cls.getMethod("setMcScreen", net.minecraft.client.Minecraft.class, net.minecraft.client.gui.screens.Screen.class)
                .invoke(null, null, null);
        assertNotNull(cls.getMethod("getMcItemRen", net.minecraft.client.Minecraft.class).invoke(null, (Object) null));
        assertNotNull(io.github.mcbridge.shim.mc.LegacyClientShims.getEntityModels(null));
        assertEquals(net.minecraft.ChatFormatting.RESET,
                cls.getMethod("teamCol", net.minecraft.world.scores.PlayerTeam.class).invoke(null, (Object) null));
        assertNotNull(io.github.mcbridge.shim.mc.LegacyClientShims.MultiBufferSource.immediate(
                new com.mojang.blaze3d.vertex.ByteBufferBuilder(16)));

        // Verify v16 client event overloads are present and callable
        var particleEvt = new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.RegisterParticleProvidersEvent();
        particleEvt.registerSpecial((net.minecraft.core.particles.ParticleType<net.minecraft.core.particles.SimpleParticleType>) null,
                (net.minecraft.client.particle.ParticleProvider<net.minecraft.core.particles.SimpleParticleType>) null);
        var guiEvt = new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.RegisterGuiLayersEvent();
        io.github.mcbridge.shim.mc.LegacyClientShims.LayeredDraw.Layer layer = (gfx, dt) -> {};
        guiEvt.registerAboveAll(net.minecraft.resources.Identifier.withDefaultNamespace("a"), layer);
        guiEvt.registerAbove(net.minecraft.resources.Identifier.withDefaultNamespace("a"),
                net.minecraft.resources.Identifier.withDefaultNamespace("b"), layer);
        guiEvt.registerBelow(net.minecraft.resources.Identifier.withDefaultNamespace("a"),
                net.minecraft.resources.Identifier.withDefaultNamespace("b"), layer);
        var ext = new io.github.mcbridge.shim.forge.LegacyClientEventsBridge.RegisterClientExtensionsEvent();
        ext.registerFluidType(new io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.IClientFluidTypeExtensions() {},
                new io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.FluidType(
                        io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.FluidType.Properties.create()));

        // Guard rejects @Invoker with mismatched parameter types (BufferBuilder.beginElement(VertexFormatElement) vs int)
        ClassWriter badInvCw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        badInvCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "com/example/BadBufInvokerMixin",
                null, "java/lang/Object", null);
        MethodVisitor invM = badInvCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                "callBeginElement", "(Ljava/lang/String;)J", null, null);
        AnnotationVisitor invAnn = invM.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Invoker;", true);
        invAnn.visit("value", "beginElement");
        invAnn.visitEnd();
        invM.visitEnd();
        badInvCw.visitEnd();
        byte[] badInvBytes = badInvCw.toByteArray();

        ClassLoader prev = Thread.currentThread().getContextClassLoader();
        ClassLoader custom = new ClassLoader(prev) {
            @Override
            public java.io.InputStream getResourceAsStream(String name) {
                if ("com/example/BadBufInvokerMixin.class".equals(name)) {
                    return new ByteArrayInputStream(badInvBytes);
                }
                return super.getResourceAsStream(name);
            }
        };
        Thread.currentThread().setContextClassLoader(custom);
        try {
            io.github.mcbridge.loader.BridgeMixinGuardPlugin guard = new io.github.mcbridge.loader.BridgeMixinGuardPlugin();
            assertFalse(guard.evaluateCompatibility(
                    "com.mojang.blaze3d.vertex.BufferBuilder",
                    "com.example.BadBufInvokerMixin",
                    null
            ));
            assertFalse(guard.evaluateCompatibility(
                    "net.minecraft.client.resources.SplashManager",
                    "de.teamlapen.vampirism.misc.mixin.client.SplashManagerMixin",
                    null
            ));
        } finally {
            Thread.currentThread().setContextClassLoader(prev);
        }
    }

    @Test
    void rewritesRenderShapeInteractionResultModelLayersAndMobEffectHoldersV17() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V17Caller", null, "java/lang/Object", null);

        MethodVisitor rs = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "renderShape",
                "()Lnet/minecraft/world/level/block/RenderShape;", null, null);
        rs.visitCode();
        rs.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/level/block/RenderShape",
                "ENTITYBLOCK_ANIMATED", "Lnet/minecraft/world/level/block/RenderShape;");
        rs.visitInsn(Opcodes.ARETURN);
        rs.visitMaxs(0, 0);
        rs.visitEnd();

        MethodVisitor ir = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "useResult",
                "()Lnet/minecraft/world/InteractionResult;", null, null);
        ir.visitCode();
        ir.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/InteractionResult",
                "SUCCESS", "Lnet/minecraft/world/InteractionResult;");
        ir.visitInsn(Opcodes.ARETURN);
        ir.visitMaxs(0, 0);
        ir.visitEnd();

        MethodVisitor ml = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "slimInner",
                "()Lnet/minecraft/client/model/geom/ModelLayerLocation;", null, null);
        ml.visitCode();
        ml.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/client/model/geom/ModelLayers",
                "PLAYER_SLIM_INNER_ARMOR", "Lnet/minecraft/client/model/geom/ModelLayerLocation;");
        ml.visitInsn(Opcodes.ARETURN);
        ml.visitMaxs(0, 0);
        ml.visitEnd();

        MethodVisitor me = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "slownessHolder",
                "()Lnet/minecraft/core/Holder;", null, null);
        me.visitCode();
        me.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/effect/MobEffects",
                "MOVEMENT_SLOWDOWN", "Lnet/minecraft/core/Holder;");
        me.visitInsn(Opcodes.ARETURN);
        me.visitMaxs(0, 0);
        me.visitEnd();

        MethodVisitor iihr = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "erdHandRenderer",
                "(Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;)"
                        + "Lnet/minecraft/client/renderer/ItemInHandRenderer;",
                null, null);
        iihr.visitCode();
        iihr.visitVarInsn(Opcodes.ALOAD, 0);
        iihr.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/client/renderer/entity/EntityRenderDispatcher",
                "getItemInHandRenderer", "()Lnet/minecraft/client/renderer/ItemInHandRenderer;", false);
        iihr.visitInsn(Opcodes.ARETURN);
        iihr.visitMaxs(0, 0);
        iihr.visitEnd();
        cw.visitEnd();

        ClassTransformPipeline pipeline = new ClassTransformPipeline(
                new BridgeMappingsRegistry(),
                new ClassHierarchyIndex(BytecodeAndJarTransformTest.class.getClassLoader())
        );
        ClassTransformPipeline.TransformResult res = pipeline.transformClass(cw.toByteArray());
        assertTrue(res.modified());

        byte[] bytes = res.bytes();
        ClassLoader memLoader = new ClassLoader(BytecodeAndJarTransformTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                if ("com.example.V17Caller".equals(name)) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
                throw new ClassNotFoundException(name);
            }
        };
        Class<?> cls = memLoader.loadClass("com.example.V17Caller");
        assertEquals(net.minecraft.world.level.block.RenderShape.INVISIBLE, cls.getMethod("renderShape").invoke(null));
        assertEquals(net.minecraft.world.InteractionResult.SUCCESS, cls.getMethod("useResult").invoke(null));
        assertEquals(net.minecraft.client.model.geom.ModelLayers.PLAYER_SLIM_ARMOR.legs(),
                cls.getMethod("slimInner").invoke(null));
        assertNotNull(cls.getMethod("erdHandRenderer",
                net.minecraft.client.renderer.entity.EntityRenderDispatcher.class).invoke(null, (Object) null));
        assertSame(io.github.mcbridge.shim.mc.LegacyClientShims.DestFactor.SRC_COLOR,
                io.github.mcbridge.shim.mc.LegacyClientShims.DestFactor.valueOf("SRC_COLOR"));
        assertNotNull(new io.github.mcbridge.shim.mc.LegacyClientShims.BlockEntityWithoutLevelRenderer(null, null));
        assertNull(new io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge.IClientItemExtensions() {}.getCustomRenderer());
        assertNotNull(io.github.mcbridge.shim.mc.LegacyClientShims.OutputTarget.OUTLINE_TARGET);
    }

    @Test
    void rewritesBlockStateGetOffsetTypedInstanceIsAndVanillaEntityModelsV18() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V18Caller", null, "java/lang/Object", null);

        MethodVisitor offMv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "offset",
                "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;"
                        + "Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/Vec3;", null, null);
        offMv.visitCode();
        offMv.visitVarInsn(Opcodes.ALOAD, 0);
        offMv.visitVarInsn(Opcodes.ALOAD, 1);
        offMv.visitVarInsn(Opcodes.ALOAD, 2);
        offMv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/block/state/BlockState",
                "getOffset",
                "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/Vec3;",
                false);
        offMv.visitInsn(Opcodes.ARETURN);
        offMv.visitMaxs(0, 0);
        offMv.visitEnd();

        MethodVisitor isBlockMv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "isBlock",
                "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/Block;)Z",
                null, null);
        isBlockMv.visitCode();
        isBlockMv.visitVarInsn(Opcodes.ALOAD, 0);
        isBlockMv.visitVarInsn(Opcodes.ALOAD, 1);
        isBlockMv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/block/state/BlockState",
                "is", "(Lnet/minecraft/world/level/block/Block;)Z", false);
        isBlockMv.visitInsn(Opcodes.IRETURN);
        isBlockMv.visitMaxs(0, 0);
        isBlockMv.visitEnd();

        MethodVisitor isItemMv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "isItem",
                "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/Item;)Z", null, null);
        isItemMv.visitCode();
        isItemMv.visitVarInsn(Opcodes.ALOAD, 0);
        isItemMv.visitVarInsn(Opcodes.ALOAD, 1);
        isItemMv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/item/ItemStack",
                "is", "(Lnet/minecraft/world/item/Item;)Z", false);
        isItemMv.visitInsn(Opcodes.IRETURN);
        isItemMv.visitMaxs(0, 0);
        isItemMv.visitEnd();

        MethodVisitor isFluidMv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "isFluid",
                "(Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/level/material/Fluid;)Z",
                null, null);
        isFluidMv.visitCode();
        isFluidMv.visitVarInsn(Opcodes.ALOAD, 0);
        isFluidMv.visitVarInsn(Opcodes.ALOAD, 1);
        isFluidMv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/material/FluidState",
                "is", "(Lnet/minecraft/world/level/material/Fluid;)Z", false);
        isFluidMv.visitInsn(Opcodes.IRETURN);
        isFluidMv.visitMaxs(0, 0);
        isFluidMv.visitEnd();

        MethodVisitor solidMv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "solidMotion",
                "(Lnet/minecraft/world/level/block/state/BlockState;)Z", null, null);
        solidMv.visitCode();
        solidMv.visitVarInsn(Opcodes.ALOAD, 0);
        solidMv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/block/state/BlockState",
                "blocksMotion", "()Z", false);
        solidMv.visitInsn(Opcodes.IRETURN);
        solidMv.visitMaxs(0, 0);
        solidMv.visitEnd();
        cw.visitEnd();

        ClassTransformPipeline pipeline = new ClassTransformPipeline(
                new BridgeMappingsRegistry(),
                new ClassHierarchyIndex(BytecodeAndJarTransformTest.class.getClassLoader())
        );
        ClassTransformPipeline.TransformResult res = pipeline.transformClass(cw.toByteArray());
        assertTrue(res.modified());

        byte[] bytes = res.bytes();
        ClassLoader memLoader = new ClassLoader(BytecodeAndJarTransformTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                if ("com.example.V18Caller".equals(name)) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
                throw new ClassNotFoundException(name);
            }
        };
        Class<?> cls = memLoader.loadClass("com.example.V18Caller");
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        var stoneState = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        assertEquals(net.minecraft.world.phys.Vec3.ZERO,
                cls.getMethod("offset", net.minecraft.world.level.block.state.BlockState.class,
                        net.minecraft.world.level.BlockGetter.class, net.minecraft.core.BlockPos.class)
                        .invoke(null, stoneState, net.minecraft.world.level.EmptyBlockGetter.INSTANCE,
                                net.minecraft.core.BlockPos.ZERO));
        assertTrue((boolean) cls.getMethod("isBlock", net.minecraft.world.level.block.state.BlockState.class,
                net.minecraft.world.level.block.Block.class).invoke(null, stoneState, net.minecraft.world.level.block.Blocks.STONE));
        net.minecraft.world.item.ItemStack appleStack =
                io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.safeGetDefaultInstance(net.minecraft.world.item.Items.APPLE);
        assertTrue((boolean) cls.getMethod("isItem", net.minecraft.world.item.ItemStack.class,
                net.minecraft.world.item.Item.class).invoke(null,
                appleStack,
                net.minecraft.world.item.Items.APPLE));
        assertFalse((boolean) cls.getMethod("isItem", net.minecraft.world.item.ItemStack.class,
                net.minecraft.world.item.Item.class).invoke(null,
                appleStack,
                net.minecraft.world.item.Items.STICK));
        assertTrue((boolean) cls.getMethod("isFluid", net.minecraft.world.level.material.FluidState.class,
                net.minecraft.world.level.material.Fluid.class).invoke(null,
                net.minecraft.world.level.material.Fluids.WATER.defaultFluidState(),
                net.minecraft.world.level.material.Fluids.WATER));
        assertTrue((boolean) cls.getMethod("solidMotion", net.minecraft.world.level.block.state.BlockState.class)
                .invoke(null, stoneState));
        assertNotNull(io.github.mcbridge.shim.mc.LegacyClientShims.getEntityModels(null)
                .bakeLayer(net.minecraft.client.model.geom.ModelLayers.PLAYER));
    }

    @Test
    void upgradesDatapacksSynthesizesBannersAndFixesComponentStructureCodecV19() throws Exception {
        var registry = new BridgeMappingsRegistry();
        var hierarchy = new ClassHierarchyIndex(BytecodeAndJarTransformTest.class.getClassLoader());
        var pipeline = new ClassTransformPipeline(registry, hierarchy);

        // 1. Structure subclass calling Structure.simpleCodec MUST keep Structure.simpleCodec (never BlockBehaviour)
        ClassWriter structCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        structCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V19Structure", null,
                "net/minecraft/world/level/levelgen/structure/Structure", null);
        MethodVisitor structMv = structCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "makeCodec", "(Ljava/util/function/Function;)Lcom/mojang/serialization/MapCodec;", null, null);
        structMv.visitCode();
        structMv.visitVarInsn(Opcodes.ALOAD, 0);
        structMv.visitMethodInsn(Opcodes.INVOKESTATIC, "com/example/V19Structure",
                "simpleCodec", "(Ljava/util/function/Function;)Lcom/mojang/serialization/MapCodec;", false);
        structMv.visitInsn(Opcodes.ARETURN);
        structMv.visitMaxs(0, 0);
        structMv.visitEnd();
        structCw.visitEnd();

        ClassTransformPipeline.TransformResult structRes = pipeline.transformClass(structCw.toByteArray());
        assertFalse(structRes.modified());

        // 2. ItemStack.has/get/set/remove(Supplier) + DataComponentMap.getOrDefault(Supplier, Object)
        ClassWriter compCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        compCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V19ComponentCaller", null, "java/lang/Object", null);
        MethodVisitor hasMv = compCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "hasSup",
                "(Lnet/minecraft/world/item/ItemStack;Ljava/util/function/Supplier;)Z", null, null);
        hasMv.visitCode();
        hasMv.visitVarInsn(Opcodes.ALOAD, 0);
        hasMv.visitVarInsn(Opcodes.ALOAD, 1);
        hasMv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/item/ItemStack",
                "has", "(Ljava/util/function/Supplier;)Z", false);
        hasMv.visitInsn(Opcodes.IRETURN);
        hasMv.visitMaxs(0, 0);
        hasMv.visitEnd();

        MethodVisitor setMv = compCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "setSup",
                "(Lnet/minecraft/world/item/ItemStack;Ljava/util/function/Supplier;Ljava/lang/Object;)Ljava/lang/Object;", null, null);
        setMv.visitCode();
        setMv.visitVarInsn(Opcodes.ALOAD, 0);
        setMv.visitVarInsn(Opcodes.ALOAD, 1);
        setMv.visitVarInsn(Opcodes.ALOAD, 2);
        setMv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/item/ItemStack",
                "set", "(Ljava/util/function/Supplier;Ljava/lang/Object;)Ljava/lang/Object;", false);
        setMv.visitInsn(Opcodes.ARETURN);
        setMv.visitMaxs(0, 0);
        setMv.visitEnd();

        MethodVisitor getMv = compCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "getSup",
                "(Lnet/minecraft/world/item/ItemStack;Ljava/util/function/Supplier;)Ljava/lang/Object;", null, null);
        getMv.visitCode();
        getMv.visitVarInsn(Opcodes.ALOAD, 0);
        getMv.visitVarInsn(Opcodes.ALOAD, 1);
        getMv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/item/ItemStack",
                "get", "(Ljava/util/function/Supplier;)Ljava/lang/Object;", false);
        getMv.visitInsn(Opcodes.ARETURN);
        getMv.visitMaxs(0, 0);
        getMv.visitEnd();

        MethodVisitor defMv = compCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "defSup",
                "(Lnet/minecraft/core/component/DataComponentMap;Ljava/util/function/Supplier;Ljava/lang/Object;)Ljava/lang/Object;", null, null);
        defMv.visitCode();
        defMv.visitVarInsn(Opcodes.ALOAD, 0);
        defMv.visitVarInsn(Opcodes.ALOAD, 1);
        defMv.visitVarInsn(Opcodes.ALOAD, 2);
        defMv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "net/minecraft/core/component/DataComponentMap",
                "getOrDefault", "(Ljava/util/function/Supplier;Ljava/lang/Object;)Ljava/lang/Object;", true);
        defMv.visitInsn(Opcodes.ARETURN);
        defMv.visitMaxs(0, 0);
        defMv.visitEnd();
        compCw.visitEnd();

        ClassTransformPipeline.TransformResult compRes = pipeline.transformClass(compCw.toByteArray());
        assertTrue(compRes.modified());
        byte[] compBytes = compRes.bytes();
        Class<?> compCls = new ClassLoader(BytecodeAndJarTransformTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                return "com.example.V19ComponentCaller".equals(name)
                        ? defineClass(name, compBytes, 0, compBytes.length)
                        : super.findClass(name);
            }
        }.loadClass("com.example.V19ComponentCaller");

        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        var stack = io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.safeGetDefaultInstance(net.minecraft.world.item.Items.APPLE);
        java.util.function.Supplier<?> customName = () -> net.minecraft.core.component.DataComponents.CUSTOM_NAME;
        assertFalse((boolean) compCls.getMethod("hasSup", net.minecraft.world.item.ItemStack.class, java.util.function.Supplier.class)
                .invoke(null, stack, customName));
        var nameComp = net.minecraft.network.chat.Component.literal("V19");
        compCls.getMethod("setSup", net.minecraft.world.item.ItemStack.class, java.util.function.Supplier.class, Object.class)
                .invoke(null, stack, customName, nameComp);
        assertTrue((boolean) compCls.getMethod("hasSup", net.minecraft.world.item.ItemStack.class, java.util.function.Supplier.class)
                .invoke(null, stack, customName));
        assertEquals(nameComp, compCls.getMethod("getSup", net.minecraft.world.item.ItemStack.class, java.util.function.Supplier.class)
                .invoke(null, stack, customName));
        assertEquals("fallback", compCls.getMethod("defSup", net.minecraft.core.component.DataComponentMap.class,
                        java.util.function.Supplier.class, Object.class)
                .invoke(null, net.minecraft.core.component.DataComponentMap.EMPTY, customName, "fallback"));

        // 3. DatapackJsonUpgrader schema upgrades + banner synthesis + lenient JSON sanitization
        assertEquals("data/tf/worldgen/feature/tree/canopy.json",
                DatapackJsonUpgrader.remapEntryPath("data/tf/worldgen/configured_feature/tree/canopy.json"));
        String legacyFeature = "{\"type\":\"minecraft:tree\",\"config\":{\"dirt_provider\":{\"type\":\"minecraft:simple_state_provider\",\"state\":{\"Name\":\"minecraft:dirt\"}}}}";
        String upgradedFeature = new String(DatapackJsonUpgrader.upgradeDataJson(
                "data/tf/worldgen/feature/tree/canopy.json", legacyFeature.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        assertTrue(upgradedFeature.contains("\"below_trunk_provider\""), upgradedFeature);
        assertTrue(upgradedFeature.contains("\"minecraft:simple\""), upgradedFeature);
        assertTrue(upgradedFeature.contains("\"id\":\"minecraft:dirt\""), upgradedFeature);
        assertFalse(upgradedFeature.contains("\"config\""), upgradedFeature);

        String legacyTrim = "{\"asset_name\":\"twilightforest_carminite\",\"description\":{\"translate\":\"x\"}}";
        String upgradedTrim = new String(DatapackJsonUpgrader.upgradeDataJson(
                "data/twilightforest/trim_material/carminite.json", legacyTrim.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        assertTrue(upgradedTrim.contains("\"palette_id\":\"twilightforest:trim/carminite\""), upgradedTrim);

        String legacyDamage = "{\"effects\":\"twilightforest:pinch\",\"death_message_type\":\"werewolves:bite\",\"exhaustion\":0.1}";
        String upgradedDamage = new String(DatapackJsonUpgrader.upgradeDataJson(
                "data/werewolves/damage_type/bite.json", legacyDamage.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        assertTrue(upgradedDamage.contains("\"effects\":\"hurt\""), upgradedDamage);
        assertTrue(upgradedDamage.contains("\"death_message_type\":\"default\""), upgradedDamage);

        String lenientPool = "{\"elements\":[{\"weight\":1,},]}";
        String strictPool = new String(DatapackJsonUpgrader.upgradeDataJson(
                "data/mowziesmobs/worldgen/template_pool/test.json", lenientPool.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        assertFalse(strictPool.contains(",]"), strictPool);

        var fakeEntries = Map.of("assets/rats/textures/entity/banner/cheese.png", new byte[]{1, 2, 3});
        var banners = DatapackJsonUpgrader.synthesizeMissingBannerPatterns(fakeEntries);
        assertTrue(banners.containsKey("data/rats/banner_pattern/cheese.json"));

        // 4. DeferredHolder.coerceForRegistry unwraps MapCodec providers & FMLConstructModEvent.getContainer() works
        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.IntProviderType<?> ipt =
                () -> com.mojang.serialization.MapCodec.unit(null);
        Object coerced = io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.DeferredHolder.coerceForRegistry(
                net.minecraft.core.registries.Registries.INT_PROVIDER_TYPE, ipt);
        assertInstanceOf(com.mojang.serialization.MapCodec.class, coerced);
        var bus = io.github.mcbridge.shim.forge.LegacyEventBusBridge.getOrCreateModBus("testmod_v19");
        var constructEvt = new io.github.mcbridge.shim.forge.LegacyModBusEventsBridge.FMLConstructModEvent(
                new io.github.mcbridge.shim.forge.LegacyModContainerBridge(null, bus));
        assertSame(bus, constructEvt.getContainer().getEventBus());
    }

    @Test
    void fixesBlockSimpleCodecArmorMaterialHoldersAndAttachmentsV20() throws Exception {
        var registry = new BridgeMappingsRegistry();
        // Use null ClassLoader to mirror isolated mod-JAR transformation where vanilla/external supers are unindexed!
        var hierarchy = new ClassHierarchyIndex(null);
        var pipeline = new ClassTransformPipeline(registry, hierarchy);

        // 1a. Block subclass extending unindexed cross-JAR base class calling simpleCodec MUST redirect to bridge
        ClassWriter blkCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        blkCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V20ExternalChildBlock", null,
                "com/other/ExternalBaseBlock", null);
        MethodVisitor blkMv = blkCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "makeCodec", "(Ljava/util/function/Function;)Lcom/mojang/serialization/MapCodec;", null, null);
        blkMv.visitCode();
        blkMv.visitVarInsn(Opcodes.ALOAD, 0);
        blkMv.visitMethodInsn(Opcodes.INVOKESTATIC, "com/example/V20ExternalChildBlock",
                "simpleCodec", "(Ljava/util/function/Function;)Lcom/mojang/serialization/MapCodec;", false);
        blkMv.visitInsn(Opcodes.ARETURN);
        blkMv.visitMaxs(0, 0);
        blkMv.visitEnd();
        blkCw.visitEnd();
        byte[] blkOut = pipeline.transformClass(blkCw.toByteArray()).bytes();
        assertTrue(containsMethodCall(blkOut, "io/github/mcbridge/shim/mc/LegacyWorldgenAndDataBridge", "simpleCodec"));

        // 1b. SinglePieceStructure subclass calling simpleCodec MUST keep native Structure.simpleCodec
        ClassWriter spCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        spCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V20SinglePieceStructure", null,
                "net/minecraft/world/level/levelgen/structure/SinglePieceStructure", null);
        MethodVisitor spMv = spCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "makeCodec", "(Ljava/util/function/Function;)Lcom/mojang/serialization/MapCodec;", null, null);
        spMv.visitCode();
        spMv.visitVarInsn(Opcodes.ALOAD, 0);
        spMv.visitMethodInsn(Opcodes.INVOKESTATIC, "com/example/V20SinglePieceStructure",
                "simpleCodec", "(Ljava/util/function/Function;)Lcom/mojang/serialization/MapCodec;", false);
        spMv.visitInsn(Opcodes.ARETURN);
        spMv.visitMaxs(0, 0);
        spMv.visitEnd();
        spCw.visitEnd();
        assertFalse(pipeline.transformClass(spCw.toByteArray()).modified());

        // 2. 1.21.1 Holder-typed ArmorMaterials.IRON + ArmorMaterial.getDefense(LegacyArmorItem.Type) + Entity.getData(Supplier)
        ClassWriter callerCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        callerCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V20ArmorAndAttachCaller", null, "java/lang/Object", null);
        MethodVisitor ironMv = callerCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "ironHolder", "()Lnet/minecraft/core/Holder;", null, null);
        ironMv.visitCode();
        ironMv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/item/ArmorMaterials",
                "IRON", "Lnet/minecraft/core/Holder;");
        ironMv.visitInsn(Opcodes.ARETURN);
        ironMv.visitMaxs(0, 0);
        ironMv.visitEnd();

        MethodVisitor defMv = callerCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "ironHelmDefense", "(Lnet/minecraft/world/item/equipment/ArmorMaterial;Lnet/minecraft/world/item/ArmorItem$Type;)I", null, null);
        defMv.visitCode();
        defMv.visitVarInsn(Opcodes.ALOAD, 0);
        defMv.visitVarInsn(Opcodes.ALOAD, 1);
        defMv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/item/equipment/ArmorMaterial",
                "getDefense", "(Lnet/minecraft/world/item/ArmorItem$Type;)I", false);
        defMv.visitInsn(Opcodes.IRETURN);
        defMv.visitMaxs(0, 0);
        defMv.visitEnd();

        MethodVisitor attMv = callerCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "getEntityData", "(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Supplier;)Ljava/lang/Object;", null, null);
        attMv.visitCode();
        attMv.visitVarInsn(Opcodes.ALOAD, 0);
        attMv.visitVarInsn(Opcodes.ALOAD, 1);
        attMv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/entity/Entity",
                "getData", "(Ljava/util/function/Supplier;)Ljava/lang/Object;", false);
        attMv.visitInsn(Opcodes.ARETURN);
        attMv.visitMaxs(0, 0);
        attMv.visitEnd();
        callerCw.visitEnd();

        byte[] callerOut = pipeline.transformClass(callerCw.toByteArray()).bytes();
        Class<?> callerCls = new ClassLoader(BytecodeAndJarTransformTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                return "com.example.V20ArmorAndAttachCaller".equals(name)
                        ? defineClass(name, callerOut, 0, callerOut.length)
                        : super.findClass(name);
            }
        }.loadClass("com.example.V20ArmorAndAttachCaller");

        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        @SuppressWarnings("unchecked")
        var ironHolder = (net.minecraft.core.Holder<net.minecraft.world.item.equipment.ArmorMaterial>)
                callerCls.getMethod("ironHolder").invoke(null);
        assertNotNull(ironHolder);
        assertSame(net.minecraft.world.item.equipment.ArmorMaterials.IRON, ironHolder.value());
        int helmDef = (int) callerCls.getMethod(
                "ironHelmDefense",
                net.minecraft.world.item.equipment.ArmorMaterial.class,
                io.github.mcbridge.shim.mc.LegacyToolAndArmorItems.LegacyArmorItem.Type.class
        ).invoke(null, ironHolder.value(), io.github.mcbridge.shim.mc.LegacyToolAndArmorItems.LegacyArmorItem.Type.HELMET);
        assertTrue(helmDef > 0);
        assertTrue(containsMethodCall(callerOut,
                "io/github/mcbridge/shim/forge/LegacyCapabilitiesAndRegistryBridge", "getAttachmentData"));

        // 3. LootItemFunctionType / LootItemConditionType store MapCodec for DeferredHolder.coerceForRegistry
        var mapCodec = com.mojang.serialization.MapCodec.unit("ok");
        var fnType = new io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.LootItemFunctionType(mapCodec);
        assertSame(mapCodec, io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.unwrapMapCodec(fnType));

        // 4. v21: stripped ConfigurableArmorMaterial duck cast + mowziesmobs$setConfig redirect runs without ClassCastException
        ClassWriter duckCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        duckCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V21DuckCaller", null, "java/lang/Object", null);
        MethodVisitor duckMv = duckCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "configure", "(Lnet/minecraft/world/item/equipment/ArmorMaterial;Ljava/lang/Object;)V", null, null);
        duckMv.visitCode();
        duckMv.visitVarInsn(Opcodes.ALOAD, 0);
        duckMv.visitTypeInsn(Opcodes.CHECKCAST, "com/bobmowzie/mowziesmobs/server/config/ConfigurableArmorMaterial");
        duckMv.visitVarInsn(Opcodes.ALOAD, 1);
        duckMv.visitMethodInsn(Opcodes.INVOKEINTERFACE,
                "com/bobmowzie/mowziesmobs/server/config/ConfigurableArmorMaterial",
                "mowziesmobs$setConfig",
                "(Lcom/bobmowzie/mowziesmobs/server/config/ConfigHandler$ArmorConfig;)V",
                true);
        duckMv.visitInsn(Opcodes.RETURN);
        duckMv.visitMaxs(0, 0);
        duckMv.visitEnd();
        duckCw.visitEnd();
        byte[] duckOut = pipeline.transformClass(duckCw.toByteArray()).bytes();
        assertTrue(containsMethodCall(duckOut,
                "io/github/mcbridge/shim/mc/LegacyToolAndArmorItems", "storeConfigurableArmorMaterialConfig"));
        Class<?> duckCls = new ClassLoader(BytecodeAndJarTransformTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                return "com.example.V21DuckCaller".equals(name)
                        ? defineClass(name, duckOut, 0, duckOut.length)
                        : super.findClass(name);
            }
        }.loadClass("com.example.V21DuckCaller");
        duckCls.getMethod("configure", net.minecraft.world.item.equipment.ArmorMaterial.class, Object.class)
                .invoke(null, net.minecraft.world.item.equipment.ArmorMaterials.IRON, "fakeConfig");

        // 5. v22: LegacyAbstractFeature & LegacyAbstractWorldCarver codecs return distinct instances per decode
        //    (preventing MappedRegistry "Adding duplicate value" during world creation) + ModelPart.copyFrom redirect
        var legacyFeat = new io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.LegacyAbstractFeature<
                io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.NoneFeatureConfiguration>(
                io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.NoneFeatureConfiguration.CODEC
        ) {
            @Override
            public boolean place(
                    io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.FeaturePlaceContext<
                            io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.NoneFeatureConfiguration> context
            ) {
                return true;
            }
        };
        var f1 = legacyFeat.codec().codec().parse(com.mojang.serialization.JsonOps.INSTANCE, new com.google.gson.JsonObject())
                .result().orElseThrow();
        var f2 = legacyFeat.codec().codec().parse(com.mojang.serialization.JsonOps.INSTANCE, new com.google.gson.JsonObject())
                .result().orElseThrow();
        assertNotSame(f1, f2);
        assertSame(legacyFeat.codec(), f1.codec());
        var testFeatReg = new net.minecraft.core.MappedRegistry<>(
                net.minecraft.core.registries.Registries.FEATURE,
                com.mojang.serialization.Lifecycle.stable()
        );
        net.minecraft.core.Registry.register(testFeatReg, net.minecraft.resources.Identifier.fromNamespaceAndPath("test", "bush_a"), f1);
        net.minecraft.core.Registry.register(testFeatReg, net.minecraft.resources.Identifier.fromNamespaceAndPath("test", "bush_b"), f2);
        assertEquals(2, testFeatReg.size());

        ClassWriter mpCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        mpCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V22ModelPartCopy", null, "java/lang/Object", null);
        MethodVisitor mpMv = mpCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "copy", "(Lnet/minecraft/client/model/geom/ModelPart;Lnet/minecraft/client/model/geom/ModelPart;)V", null, null);
        mpMv.visitCode();
        mpMv.visitVarInsn(Opcodes.ALOAD, 0);
        mpMv.visitVarInsn(Opcodes.ALOAD, 1);
        mpMv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/client/model/geom/ModelPart",
                "copyFrom", "(Lnet/minecraft/client/model/geom/ModelPart;)V", false);
        mpMv.visitInsn(Opcodes.RETURN);
        mpMv.visitMaxs(0, 0);
        mpMv.visitEnd();
        mpCw.visitEnd();
        byte[] mpOut = pipeline.transformClass(mpCw.toByteArray()).bytes();
        assertTrue(containsMethodCall(mpOut, "io/github/mcbridge/shim/mc/LegacyClientShims", "copyModelPartPose"));

        // 6. v23: BlockStateProvider.CODEC -> DIRECT_CODEC, SimpleDensityFunctionShim implements 26.3 DensityFunction,
        //    StructureProcessorType accepts MapCodec (1.21+) AND legacy Codec (1.20.1 via LegacyCodecStructureProcessorType),
        //    and ENTITY_SUB_PREDICATE_TYPE coerces MapCodec -> Codec
        ClassWriter bspCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        bspCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V23BspCodecUser", null, "java/lang/Object", null);
        MethodVisitor bspMv = bspCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "codec", "()Lcom/mojang/serialization/Codec;", null, null);
        bspMv.visitCode();
        bspMv.visitFieldInsn(Opcodes.GETSTATIC,
                "net/minecraft/world/level/levelgen/feature/stateproviders/BlockStateProvider",
                "CODEC", "Lcom/mojang/serialization/Codec;");
        bspMv.visitInsn(Opcodes.ARETURN);
        bspMv.visitMaxs(0, 0);
        bspMv.visitEnd();
        bspCw.visitEnd();
        byte[] bspOut = pipeline.transformClass(bspCw.toByteArray()).bytes();
        Class<?> bspCls = new ClassLoader(BytecodeAndJarTransformTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                return "com.example.V23BspCodecUser".equals(name)
                        ? defineClass(name, bspOut, 0, bspOut.length)
                        : super.findClass(name);
            }
        }.loadClass("com.example.V23BspCodecUser");
        assertSame(net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider.DIRECT_CODEC,
                bspCls.getMethod("codec").invoke(null));

        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.SimpleDensityFunctionShim dfShim = ctx -> 0.5D;
        assertTrue(dfShim instanceof net.minecraft.world.level.levelgen.densityfunction.DensityFunction);
        var sampler = dfShim.compileSampler(null);
        assertEquals(0.5F, sampler.sampleValue(null, 1, 2, 3), 1e-5F);

        com.mojang.serialization.MapCodec<net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor> procMapCodec =
                com.mojang.serialization.MapCodec.unit(null);
        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.StructureProcessorType<?> modernProcType = () -> procMapCodec;
        assertSame(procMapCodec, io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.unwrapMapCodec(modernProcType));
        io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.LegacyCodecStructureProcessorType<?> legacyProcType =
                () -> procMapCodec.codec();
        assertNotNull(io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.unwrapMapCodec(legacyProcType));

        Object coercedSubPred = io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.DeferredHolder.coerceForRegistry(
                net.minecraft.core.registries.Registries.ENTITY_SUB_PREDICATE_TYPE,
                com.mojang.serialization.MapCodec.unit("subpred")
        );
        assertTrue(coercedSubPred instanceof com.mojang.serialization.Codec<?>);

        // 7. v25: EntityPredicate.ADVANCEMENT_CODEC -> ContextAwarePredicate (implements Holder<LootItemCondition>),
        //    LegacyLootItemConditionalFunction(List) + commonFields, EntityDataSerializers.OPTIONAL_UUID/COMPOUND_TAG,
        //    LootContextParam -> ContextKey, Ingredient.EMPTY & EntityType.is(TagKey)
        ClassWriter advCw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        advCw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/example/V25AdvAndEntityCaller", null, "java/lang/Object", null);
        MethodVisitor advMv = advCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "advCodec", "()Lcom/mojang/serialization/Codec;", null, null);
        advMv.visitCode();
        advMv.visitFieldInsn(Opcodes.GETSTATIC,
                "net/minecraft/advancements/critereon/EntityPredicate",
                "ADVANCEMENT_CODEC", "Lcom/mojang/serialization/Codec;");
        advMv.visitInsn(Opcodes.ARETURN);
        advMv.visitMaxs(0, 0);
        advMv.visitEnd();
        MethodVisitor serMv = advCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "optUuidSer", "()Lnet/minecraft/network/syncher/EntityDataSerializer;", null, null);
        serMv.visitCode();
        serMv.visitFieldInsn(Opcodes.GETSTATIC,
                "net/minecraft/network/syncher/EntityDataSerializers",
                "OPTIONAL_UUID", "Lnet/minecraft/network/syncher/EntityDataSerializer;");
        serMv.visitInsn(Opcodes.ARETURN);
        serMv.visitMaxs(0, 0);
        serMv.visitEnd();
        advCw.visitEnd();
        byte[] advOut = pipeline.transformClass(advCw.toByteArray()).bytes();
        Class<?> advCls = new ClassLoader(BytecodeAndJarTransformTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                return "com.example.V25AdvAndEntityCaller".equals(name)
                        ? defineClass(name, advOut, 0, advOut.length)
                        : super.findClass(name);
            }
        }.loadClass("com.example.V25AdvAndEntityCaller");
        @SuppressWarnings("unchecked")
        var advCodec = (com.mojang.serialization.Codec<net.minecraft.core.Holder<net.minecraft.world.level.storage.loot.predicates.LootItemCondition>>)
                advCls.getMethod("advCodec").invoke(null);
        var decodedCap = advCodec.parse(com.mojang.serialization.JsonOps.INSTANCE, new com.google.gson.JsonArray())
                .result().orElseThrow();
        assertTrue(decodedCap instanceof net.minecraft.core.Holder<?>);
        assertNotNull(decodedCap.value());
        assertNotNull(advCls.getMethod("optUuidSer").invoke(null));
        assertTrue(io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.EMPTY_INGREDIENT.isEmpty());
        assertTrue(io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.isIngredientSimple(
                io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.EMPTY_INGREDIENT));
        assertFalse(io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.isIngredientCustom(
                io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.EMPTY_INGREDIENT));
        assertNotNull(io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.LegacyLootItemConditionalFunction
                .legacyCommonFields(com.mojang.serialization.codecs.RecordCodecBuilder.instance()));
    }

    @Test
    void upgradesV23DatapackSchemasAcrossAllBuckets() {
        // 1. Biome: modifier=overlay, grass_color_modifier normalization, custom MobCategory filtering
        String biomeIn = """
                {
                  "effects": { "grass_color_modifier": "twilightforest:dark_forest", "water_color": 4159204 },
                  "spawners": {
                    "monster": [{"type": "minecraft:zombie", "weight": 5, "minCount": 1, "maxCount": 3}],
                    "vampirism:hunter": [{"type": "vampirism:hunter", "weight": 2, "minCount": 1, "maxCount": 1}]
                  },
                  "spawn_costs": {}
                }
                """;
        String biomeOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/twilightforest/worldgen/biome/dark_forest.json",
                        biomeIn.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(biomeOut.contains("\"modifier\":\"overlay\""), biomeOut);
        assertTrue(biomeOut.contains("\"grass_color_modifier\":\"dark_forest\""), biomeOut);
        var biomeSpawns = com.google.gson.JsonParser.parseString(biomeOut).getAsJsonObject()
                .getAsJsonObject("attributes")
                .getAsJsonObject("minecraft:gameplay/natural_mob_spawns")
                .getAsJsonObject("argument")
                .getAsJsonObject("spawns_by_category");
        assertFalse(biomeSpawns.has("vampirism:hunter"), biomeOut);
        assertEquals(2, biomeSpawns.getAsJsonArray("monster").size(), biomeOut);

        // 2. Placed feature: minecraft:random_offset -> minecraft:offset with x/y/z
        String placedIn = """
                {"feature":"vampirism:vampire_flower","placement":[{"type":"minecraft:random_offset","xz_spread":3,"y_spread":1}]}
                """;
        String placedOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/vampirism/worldgen/placed_feature/vampire_flower.json",
                        placedIn.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(placedOut.contains("\"type\":\"minecraft:offset\""), placedOut);
        assertTrue(placedOut.contains("\"x\":3") && placedOut.contains("\"y\":1") && placedOut.contains("\"z\":3"), placedOut);
        assertFalse(placedOut.contains("xz_spread") || placedOut.contains("y_spread"), placedOut);

        // 3. Density function + nested datapack noise_settings
        String dfIn = """
                {
                  "type": "minecraft:squeeze",
                  "argument": {
                    "type": "minecraft:interpolated",
                    "argument": {
                      "type": "minecraft:cache_2d",
                      "argument": {
                        "type": "minecraft:y_clamped_gradient",
                        "from_y": 0, "to_y": 64, "from_value": 1.0, "to_value": 0.0
                      }
                    }
                  }
                }
                """;
        String dfOut = new String(
                DatapackJsonUpgrader.upgradeDataJson(
                        "data/minecraft/datapacks/ratlantis/data/rats/worldgen/density_function/test.json",
                        dfIn.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(dfOut.contains("\"type\":\"minecraft:gradient\""), dfOut);
        assertTrue(dfOut.contains("\"axis\":\"y\""), dfOut);
        assertTrue(dfOut.contains("\"from_coordinate\":0") && dfOut.contains("\"to_coordinate\":64"), dfOut);
        assertTrue(dfOut.contains("\"type\":\"minecraft:cache\""), dfOut);
        assertTrue(dfOut.contains("\"cell_size_xz\":4") && dfOut.contains("\"cell_size_y\":8"), dfOut);
        assertFalse(dfOut.contains("\"argument\"") || dfOut.contains("y_clamped_gradient") || dfOut.contains("cache_2d"), dfOut);

        // 4. Features: forest_rock -> block_blob, random_patch unwrap, nested firstOctave
        String rockOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/werewolves/worldgen/feature/forest_rock.json",
                        "{\"type\":\"minecraft:forest_rock\",\"config\":{\"state\":{\"Name\":\"minecraft:cobblestone\"}}}".getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(rockOut.contains("\"type\":\"minecraft:block_blob\""), rockOut);
        assertTrue(rockOut.contains("\"can_place_on\""), rockOut);
        assertTrue(rockOut.contains("\"id\":\"minecraft:cobblestone\""), rockOut);

        String patchOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/werewolves/worldgen/feature/wolfsbane.json",
                        "{\"type\":\"minecraft:flower\",\"config\":{\"feature\":{\"feature\":{\"type\":\"minecraft:simple_block\",\"config\":{\"to_place\":{\"type\":\"minecraft:simple_state_provider\",\"state\":{\"Name\":\"werewolves:wolfsbane\"}}}},\"placement\":[]}}}".getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(patchOut.contains("\"type\":\"minecraft:simple_block\""), patchOut);
        assertTrue(patchOut.contains("\"type\":\"minecraft:simple\""), patchOut);
        assertFalse(patchOut.contains("minecraft:flower"), patchOut);

        String noiseFeatOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/twilightforest/worldgen/feature/flower_placer.json",
                        "{\"type\":\"minecraft:simple_block\",\"to_place\":{\"type\":\"minecraft:noise\",\"noise\":{\"firstOctave\":0,\"amplitudes\":[1.0]}}}".getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(noiseFeatOut.contains("\"base_octave\":0") && noiseFeatOut.contains("\"octave_count\":1"), noiseFeatOut);
        assertFalse(noiseFeatOut.contains("firstOctave"), noiseFeatOut);

        // 5. Structure: minCount/maxCount -> count, strip custom spawn_overrides, unwrap neoforge:and biomes
        String structIn = """
                {
                  "type": "vampirism:hunter_camp",
                  "biomes": {"type": "neoforge:and", "values": ["#vampirism:has_structure/hunter_tent", {"type": "neoforge:not", "value": "#x"}]},
                  "spawn_overrides": {
                    "monster": {"bounding_box": "piece", "spawns": [{"type": "minecraft:zombie", "weight": 5, "minCount": 1, "maxCount": 2}]},
                    "vampirism:hunter": {"bounding_box": "piece", "spawns": []}
                  }
                }
                """;
        String structOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/vampirism/worldgen/structure/hunter_camp.json",
                        structIn.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(structOut.contains("\"biomes\":\"#vampirism:has_structure/hunter_tent\""), structOut);
        assertTrue(structOut.contains("\"min_inclusive\":1") && structOut.contains("\"max_inclusive\":2"), structOut);
        assertFalse(structOut.contains("\"vampirism:hunter\"") || structOut.contains("minCount"), structOut);

        // 6. type_specific flattening (custom + vanilla slime/player) + twilight JSON array root
        String enchOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/vampirism/enchantment/vampire_slayer.json",
                        "{\"predicate\":{\"type_specific\":{\"type\":\"factionapi:faction\",\"faction\":\"vampirism:vampire\"}}}".getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(enchOut.contains("\"factionapi:faction\":{\"faction\":\"vampirism:vampire\"}"), enchOut);
        assertFalse(enchOut.contains("type_specific"), enchOut);

        String slimeLootOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/twilightforest/loot_table/entities/maze_slime.json",
                        "{\"predicate\":{\"type_specific\":{\"type\":\"minecraft:slime\",\"size\":1}}}".getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(slimeLootOut.contains("\"minecraft:type_specific/cube_mob\":{\"size\":1}"), slimeLootOut);

        String tfArrOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/twilightforest/twilight/template_marker_handler_list/camp_marker_handlers.json",
                        "[{\"block\":{\"type\":\"minecraft:simple_state_provider\",\"state\":{\"Name\":\"twilightforest:canopy_planks\"}}}]".getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(tfArrOut.contains("\"type\":\"minecraft:simple\"") && tfArrOut.contains("\"id\":\"twilightforest:canopy_planks\""), tfArrOut);

        // 7. v24: synthesize missing painting_variant descriptors from PNG textures + painting_variant tags
        byte[] png32x16 = new byte[24];
        png32x16[0] = (byte) 0x89; png32x16[1] = 'P'; png32x16[2] = 'N'; png32x16[3] = 'G';
        png32x16[19] = 32; png32x16[23] = 16;
        byte[] png32x32 = new byte[24];
        png32x32[0] = (byte) 0x89; png32x32[1] = 'P'; png32x32[2] = 'N'; png32x32[3] = 'G';
        png32x32[19] = 32; png32x32[23] = 32;
        Map<String, byte[]> paintingEntries = new java.util.LinkedHashMap<>();
        paintingEntries.put("assets/alexsmobs/textures/painting/dog_poker.png", png32x16);
        paintingEntries.put("assets/alexsmobs/textures/painting/nft.png", png32x32);
        paintingEntries.put("data/minecraft/tags/painting_variant/placeable.json",
                "{\"replace\":false,\"values\":[\"alexsmobs:nft\",\"alexsmobs:dog_poker\"]}".getBytes(StandardCharsets.UTF_8));
        Map<String, byte[]> synthPaintings = DatapackJsonUpgrader.synthesizeMissingPaintingVariants(paintingEntries);
        assertTrue(synthPaintings.containsKey("data/alexsmobs/painting_variant/dog_poker.json"));
        assertTrue(synthPaintings.containsKey("data/alexsmobs/painting_variant/nft.json"));
        String dogJson = new String(synthPaintings.get("data/alexsmobs/painting_variant/dog_poker.json"), StandardCharsets.UTF_8);
        assertTrue(dogJson.contains("\"asset_id\":\"alexsmobs:dog_poker\"")
                && dogJson.contains("\"width\":2") && dogJson.contains("\"height\":1"), dogJson);
        String nftJson = new String(synthPaintings.get("data/alexsmobs/painting_variant/nft.json"), StandardCharsets.UTF_8);
        assertTrue(nftJson.contains("\"asset_id\":\"alexsmobs:nft\"")
                && nftJson.contains("\"width\":2") && nftJson.contains("\"height\":2"), nftJson);
    }

    @Test
    void upgradesAdvancementsLootAndRecipesForMc263() {
        String adv = """
                {
                  "display": {
                    "icon": {
                      "id": "minecraft:filled_map",
                      "components": {
                        "minecraft:custom_model_data": 2,
                        "minecraft:map_color": 8721929
                      }
                    }
                  },
                  "criteria": {
                    "has_rec": {"trigger": "minecraft:recipe_unlocked", "conditions": {"recipe": "werewolves:test"}},
                    "crafted": {"trigger": "minecraft:recipe_crafted", "conditions": {"recipe_id": "twilightforest:maze_map"}},
                    "faction_lvl": {"trigger": "vampirism:faction", "conditions": {"type": "level", "faction": {"id": "werewolves:werewolf"}, "level": 1}},
                    "faction_lord": {"trigger": "vampirism:faction", "conditions": {"type": "lord", "faction": {"id": "werewolves:werewolf"}, "level": 5}},
                    "kill_legacy": {"trigger": "minecraft:player_killed_entity", "conditions": {"entity": {"type": "legendary_monsters:ambusher"}}},
                    "kill_arr": {"trigger": "minecraft:player_killed_entity", "conditions": {"entity": [{"entity": "this", "predicate": {"type": "twilightforest:hedge_spider"}, "type": "minecraft:entity_properties"}]}},
                    "use_multi": {"trigger": "minecraft:item_used_on_block", "conditions": {"location": [{"type": "minecraft:location_check"}, {"type": "minecraft:match_tool"}]}},
                    "visit": {"trigger": "minecraft:location", "conditions": {"player": {"location": {"structure": "bookofdragons:roost", "structures": "bookofdragons:roost"}}}},
                    "arrow": {"trigger": "minecraft:inventory_changed", "conditions": {"items": [{"items": "vampirism:crossbow_arrow_normal"}]}}
                  }
                }
                """;
        String advOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/werewolves/advancement/test.json", adv.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(advOut.contains("\"floats\":[2]"), advOut);
        assertFalse(advOut.contains("minecraft:map_color"), advOut);
        assertTrue(advOut.contains("\"recipes\":\"werewolves:test\""), advOut);
        assertTrue(advOut.contains("\"recipes\":\"twilightforest:maze_map\""), advOut);
        assertTrue(advOut.contains("\"trigger\":\"factionapi:faction\""), advOut);
        assertTrue(advOut.contains("\"trigger\":\"factionapi:lord\""), advOut);
        assertTrue(advOut.contains("\"faction\":\"werewolves:werewolf\""), advOut);
        assertTrue(advOut.contains("\"minecraft:entity_type\":\"legendary_monsters:ambusher\""), advOut);
        assertTrue(advOut.contains("\"minecraft:entity_type\":\"twilightforest:hedge_spider\""), advOut);
        assertTrue(advOut.contains("\"type\":\"minecraft:all_of\""), advOut);
        assertFalse(advOut.contains("\"structure\":"), advOut);
        assertTrue(advOut.contains("\"vampirism:quarrel_normal\""), advOut);

        String loot = """
                {
                  "type": "minecraft:block",
                  "pools": [{
                    "rolls": {"type": "twilightforest:looting_rolls", "base_value": {"type": "twilightforest:multiplayer_rolls", "default_rolls": 4.0}},
                    "entries": [{
                      "type": "minecraft:item",
                      "name": "vampirism:totem_top",
                      "conditions": [
                        {"type": "minecraft:block_state_property", "block": "vampirism:altar_pillar", "properties": {"type": "stone"}},
                        {"type": "minecraft:damage_source_properties", "predicate": {"source_entity": {"type": "minecraft:frog"}}}
                      ]
                    }]
                  }]
                }
                """;
        String lootOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/vampirism/loot_table/blocks/test.json", loot.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(lootOut.contains("\"rolls\":4.0"), lootOut);
        assertTrue(lootOut.contains("\"name\":\"factionapi:totem_top_crafted\""), lootOut);
        assertTrue(lootOut.contains("\"type\":\"minecraft:match_block\""), lootOut);
        assertTrue(lootOut.contains("\"blocks\":\"vampirism:altar_pillar\""), lootOut);
        assertTrue(lootOut.contains("\"state\":{\"type\":\"stone\"}"), lootOut);
        assertTrue(lootOut.contains("\"minecraft:entity_type\":\"minecraft:frog\""), lootOut);

        String recipe = """
                {
                  "neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": "jeed"}],
                  "type": "vampirism:alchemical_cauldron",
                  "fluid": {"item": "werewolves:wolfsbane"},
                  "ingredient": {"neoforge:ingredient_type": "neoforge:difference", "base": "#c:chests/wooden", "subtracted": "#c:chests/trapped"},
                  "ingredients": [
                    {"neoforge:ingredient_type": "neoforge:compound", "children": [
                      {"neoforge:ingredient_type": "neoforge:components", "items": "minecraft:potion"},
                      {"neoforge:ingredient_type": "neoforge:components", "items": "minecraft:potion"}
                    ]}
                  ],
                  "key": {"A": {"tag": "c:dusts/redstone"}, "B": {"item": "minecraft:stone"}},
                  "skill": ["vampirism:garlic_diffuser", "vampirism:garlic_diffuser_improved"],
                  "vampire_books": {"type": "neoforge:and", "values": [{"type": "neoforge:or", "values": ["#vampirism:is_general"]}]}
                }
                """;
        String recOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/werewolves/recipe/test.json", recipe.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(recOut.contains("\"fabric:load_conditions\":[{\"condition\":\"fabric:all_mods_loaded\",\"values\":[\"jeed\"]}]"), recOut);
        assertFalse(recOut.contains("neoforge:conditions"), recOut);
        assertTrue(recOut.contains("\"fluid\":\"werewolves:wolfsbane\""), recOut);
        assertTrue(recOut.contains("\"ingredient\":\"#c:chests/wooden\""), recOut);
        assertTrue(recOut.contains("\"ingredients\":[\"minecraft:potion\"]"), recOut);
        assertTrue(recOut.contains("\"A\":\"#c:dusts/redstone\""), recOut);
        assertTrue(recOut.contains("\"B\":\"minecraft:stone\""), recOut);
        assertTrue(recOut.contains("\"vampirism:vampire_repelling\""), recOut);
        assertTrue(recOut.contains("\"vampirism:augmented_diffusers\""), recOut);
        assertTrue(recOut.contains("\"vampire_books\":\"#vampirism:is_general\""), recOut);
        assertTrue(recOut.contains("\"info\":{}"), recOut);

        String alchTable = "{\"type\":\"vampirism:alchemical_table\",\"ingredient\":\"vampirism:oil_bottle\",\"input\":\"#c:ingots/silver\"}";
        String alchTableOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/werewolves/recipe/silver_oil_1.json", alchTable.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(alchTableOut.contains("\"common_info\":{}"), alchTableOut);

        String nestedIng = """
                {
                  "type": "twilightforest:travellers_gear_modifier_shaped_recipe",
                  "pattern": {"key": {"P": {"neoforge:ingredient_type": "neoforge:components", "items": "minecraft:potion"}}},
                  "repair_ingredients": [{"neoforge:ingredient_type": "neoforge:components", "items": "minecraft:potion"}],
                  "item": {"neoforge:ingredient_type": "neoforge:components", "items": "vampirism:iron_heart_seeker"}
                }
                """;
        String nestedOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/twilightforest/recipe/nested.json", nestedIng.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertFalse(nestedOut.contains("neoforge:ingredient_type"), nestedOut);
        assertTrue(nestedOut.contains("\"P\":\"minecraft:potion\""), nestedOut);
        assertTrue(nestedOut.contains("\"repair_ingredients\":[\"minecraft:potion\"]"), nestedOut);
        assertTrue(nestedOut.contains("\"item\":\"vampirism:iron_heart_seeker\""), nestedOut);

        String silverHand = """
                {
                  "display": {"icon": {"id": "legendary_monsters:ancient_dripstone_shard"}},
                  "criteria": {
                    "killed": {
                      "trigger": "minecraft:player_killed_entity",
                      "conditions": {
                        "entity": [{
                          "type": "minecraft:entity_properties",
                          "entity": "this",
                          "predicate": {"type_specific": {"type": "vampirism:faction", "faction": {"id": "werewolves:werewolf"}}}
                        }]
                      }
                    },
                    "craft_vest": {
                      "trigger": "minecraft:recipe_crafted",
                      "conditions": {"recipe_id": "twilightforest:equipment/travellers_chest"}
                    }
                  }
                }
                """;
        String silverHandOut = new String(
                DatapackJsonUpgrader.upgradeDataJson("data/werewolves/advancement/silver_hand.json", silverHand.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8
        );
        assertTrue(silverHandOut.contains("\"id\":\"legendary_monsters:chiseled_ancient_dripstone_shard\""), silverHandOut);
        assertTrue(silverHandOut.contains("\"factionapi:faction\":{\"faction\":\"werewolves:werewolf\"}"), silverHandOut);
        assertTrue(silverHandOut.contains("\"recipes\":\"twilightforest:equipment/travellers_vest\""), silverHandOut);
    }

    @Test
    void rewritesRemovedPlayerModelEarAndCloakFieldAccesses() throws Exception {
        String subCls = "com/example/testv52/AnimatedPlayerSubModel";
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(
                org.objectweb.asm.ClassWriter.COMPUTE_FRAMES | org.objectweb.asm.ClassWriter.COMPUTE_MAXS
        );
        cw.visit(
                org.objectweb.asm.Opcodes.V21,
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                subCls,
                null,
                "net/minecraft/client/model/PlayerModel",
                null
        );
        var mv = cw.visitMethod(
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "copyEarAndCloak",
                "(Lnet/minecraft/client/model/PlayerModel;Lnet/minecraft/client/model/geom/ModelPart;)Lnet/minecraft/client/model/geom/ModelPart;",
                null,
                null
        );
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 2);
        mv.visitFieldInsn(
                org.objectweb.asm.Opcodes.PUTFIELD,
                subCls,
                "ear",
                "Lnet/minecraft/client/model/geom/ModelPart;"
        );
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitFieldInsn(
                org.objectweb.asm.Opcodes.GETFIELD,
                subCls,
                "ear",
                "Lnet/minecraft/client/model/geom/ModelPart;"
        );
        mv.visitFieldInsn(
                org.objectweb.asm.Opcodes.PUTFIELD,
                "net/minecraft/client/model/PlayerModel",
                "cloak",
                "Lnet/minecraft/client/model/geom/ModelPart;"
        );
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 1);
        mv.visitFieldInsn(
                org.objectweb.asm.Opcodes.GETFIELD,
                "net/minecraft/client/model/PlayerModel",
                "cloak",
                "Lnet/minecraft/client/model/geom/ModelPart;"
        );
        mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        byte[] raw = cw.toByteArray();
        BridgeMappingsRegistry registry = new BridgeMappingsRegistry();
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(DiscoveryHookAndShimsTest.class.getClassLoader());
        hierarchy.indexClassBytes(raw);
        ClassTransformPipeline.TransformResult res = new ClassTransformPipeline(registry, hierarchy).transformClass(raw);
        assertTrue(res.modified());
        byte[] transformed = res.bytes();

        ClassNode cn = new ClassNode();
        new ClassReader(transformed).accept(cn, 0);
        boolean foundSetEar = false;
        boolean foundGetEar = false;
        boolean foundSetCloak = false;
        boolean foundGetCloak = false;
        for (var mn : cn.methods) {
            for (var insn : mn.instructions) {
                if (insn instanceof org.objectweb.asm.tree.FieldInsnNode fin) {
                    assertFalse("ear".equals(fin.name) || "cloak".equals(fin.name),
                            "Remaining field access to PlayerModel." + fin.name);
                } else if (insn instanceof MethodInsnNode min
                        && "io/github/mcbridge/shim/mc/LegacyClientShims".equals(min.owner)) {
                    if ("setPlayerModelEar".equals(min.name)) foundSetEar = true;
                    if ("getPlayerModelEar".equals(min.name)) foundGetEar = true;
                    if ("setPlayerModelCloak".equals(min.name)) foundSetCloak = true;
                    if ("getPlayerModelCloak".equals(min.name)) foundGetCloak = true;
                }
            }
        }
        assertTrue(foundSetEar && foundGetEar && foundSetCloak && foundGetCloak);
    }

    @Test
    void upgradesUntypedUniformLootNumberProvidersWithoutTouchingIntRanges() {
        String rawLoot = """
                {
                  "type": "minecraft:chest",
                  "pools": [
                    {
                      "rolls": { "min": 5, "max": 10 },
                      "bonus_rolls": { "min": 0, "max": 2 },
                      "entries": [
                        {
                          "type": "minecraft:item",
                          "name": "minecraft:bone",
                          "weight": 4,
                          "functions": [
                            {
                              "function": "set_count",
                              "count": { "min": 1, "max": 3 }
                            },
                            {
                              "function": "minecraft:limit_count",
                              "limit": { "min": 1, "max": 4 }
                            }
                          ]
                        }
                      ]
                    }
                  ]
                }
                """;
        byte[] outBytes = DatapackJsonUpgrader.upgradeDataJson(
                "data/legendary_monsters/loot_table/chests/test_chest.json",
                rawLoot.getBytes(StandardCharsets.UTF_8)
        );
        String outText = new String(outBytes, StandardCharsets.UTF_8);
        com.google.gson.stream.JsonReader strictReader = new com.google.gson.stream.JsonReader(new java.io.StringReader(outText));
        strictReader.setStrictness(com.google.gson.Strictness.STRICT);
        com.google.gson.JsonObject root = com.google.gson.JsonParser.parseReader(strictReader).getAsJsonObject();

        com.google.gson.JsonObject pool = root.getAsJsonArray("pools").get(0).getAsJsonObject();
        assertEquals("minecraft:uniform", pool.getAsJsonObject("rolls").get("type").getAsString());
        assertEquals("minecraft:uniform", pool.getAsJsonObject("bonus_rolls").get("type").getAsString());

        com.google.gson.JsonArray functions = pool.getAsJsonArray("entries").get(0).getAsJsonObject().getAsJsonArray("functions");
        com.google.gson.JsonObject setCount = functions.get(0).getAsJsonObject();
        assertEquals("minecraft:uniform", setCount.getAsJsonObject("count").get("type").getAsString());

        com.google.gson.JsonObject limitCount = functions.get(1).getAsJsonObject();
        assertFalse(limitCount.getAsJsonObject("limit").has("type"),
                "limit_count.limit is an IntRange and must NOT get a uniform type");
    }

    private static boolean containsMethodCall(byte[] classBytes, String owner, String name) {
        ClassNode cn = new ClassNode();
        new ClassReader(classBytes).accept(cn, 0);
        for (var mn : cn.methods) {
            for (var insn : mn.instructions) {
                if (insn instanceof MethodInsnNode min && owner.equals(min.owner) && name.equals(min.name)) {
                    return true;
                }
            }
        }
        return false;
    }
}
