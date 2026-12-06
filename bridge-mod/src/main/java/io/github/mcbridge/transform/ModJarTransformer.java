package io.github.mcbridge.transform;

import io.github.mcbridge.metadata.MiniJson;
import io.github.mcbridge.metadata.ModMetadataRewriter;
import io.github.mcbridge.metadata.ModMetadataRewriter.ForgeModEntry;
import io.github.mcbridge.metadata.ModMetadataRewriter.LoaderFlavor;
import io.github.mcbridge.metadata.ModMetadataRewriter.RewriteResult;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;

/**
 * End-to-end JAR analyzer and translator that converts lower-version Fabric and Forge/NeoForge
 * mod JARs into cached MC 26.3-ready Fabric mod JARs.
 */
public final class ModJarTransformer {

    public static final String BRIDGE_FORMAT_VERSION = "73";

    public record JarTransformReport(
            Path sourceJar,
            Path outputJar,
            boolean transformed,
            LoaderFlavor loaderFlavor,
            String modId,
            String version,
            String detectedMcVersion,
            int totalClasses,
            int modifiedClasses,
            int frameFallbackClasses,
            int nestedJarsTransformed,
            List<String> warnings
    ) {}

    private final BridgeMappingsRegistry registry;
    private final ClassLoader fallbackClassLoader;
    private final Map<Path, ClassHierarchyIndex> directoryHierarchyCache = new java.util.concurrent.ConcurrentHashMap<>();

    public ModJarTransformer() {
        this(new BridgeMappingsRegistry(), ModJarTransformer.class.getClassLoader());
    }

    public ModJarTransformer(BridgeMappingsRegistry registry, ClassLoader fallbackClassLoader) {
        this.registry = registry;
        this.fallbackClassLoader = fallbackClassLoader;
    }

    public JarTransformReport transformIfNeeded(Path sourceJar, Path cacheRoot) throws IOException {
        if (sourceJar == null || !Files.isRegularFile(sourceJar)) {
            throw new IllegalArgumentException("Source jar does not exist: " + sourceJar);
        }

        byte[] sourceBytes = Files.readAllBytes(sourceJar);
        String sha256 = sha256Hex(sourceBytes);
        Path cacheDir = cacheRoot.resolve(sha256.substring(0, 16) + "-v" + BRIDGE_FORMAT_VERSION);
        if (Files.isDirectory(cacheDir)) {
            Path cachedReport = null;
            try (var s = Files.list(cacheDir)) {
                cachedReport = s.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith("-bridged-26.3.jar.report.json"))
                        .findFirst()
                        .orElse(null);
            }
            if (cachedReport != null) {
                String reportName = cachedReport.getFileName().toString();
                Path cachedJar = cacheDir.resolve(reportName.substring(0, reportName.length() - ".report.json".length()));
                if (Files.isRegularFile(cachedJar)) {
                    return loadCachedReport(sourceJar, cachedJar, cachedReport);
                }
            }
        }

        JarAnalysis analysis = analyzeJar(sourceBytes, sourceJar.getFileName().toString(), sha256);

        if (analysis.flavor() == LoaderFlavor.UNKNOWN || !analysis.metadata().needsTransform()) {
            return new JarTransformReport(
                    sourceJar,
                    sourceJar,
                    false,
                    analysis.flavor(),
                    analysis.metadata() != null ? analysis.metadata().modId() : null,
                    analysis.metadata() != null ? analysis.metadata().version() : null,
                    analysis.metadata() != null ? analysis.metadata().detectedMcVersion() : null,
                    analysis.classCount(),
                    0,
                    0,
                    0,
                    analysis.warnings()
            );
        }

        Files.createDirectories(cacheDir);
        String outName = sanitizeFileName(analysis.metadata().modId()) + "-bridged-26.3.jar";
        Path cachedJar = cacheDir.resolve(outName);
        Path reportFile = cacheDir.resolve(outName + ".report.json");

        if (Files.isRegularFile(cachedJar) && Files.isRegularFile(reportFile)) {
            return loadCachedReport(sourceJar, cachedJar, reportFile);
        }

        ClassHierarchyIndex siblingHierarchy = getOrIndexDirectoryHierarchy(sourceJar.getParent());
        TransformedBytes transformed = transformJarBytes(
                sourceBytes, sourceJar.getFileName().toString(), sha256, analysis, siblingHierarchy
        );

        Path tmp = cacheDir.resolve(outName + ".tmp");
        Files.write(tmp, transformed.bytes());
        moveReplacing(tmp, cachedJar);

        JarTransformReport report = new JarTransformReport(
                sourceJar,
                cachedJar,
                true,
                analysis.flavor(),
                analysis.metadata().modId(),
                analysis.metadata().version(),
                analysis.metadata().detectedMcVersion(),
                transformed.totalClasses(),
                transformed.modifiedClasses(),
                transformed.frameFallbacks(),
                transformed.nestedTransformed(),
                transformed.warnings()
        );
        writeReport(reportFile, report);
        return report;
    }

    public TransformedBytes transformJarBytesForTest(byte[] sourceBytes, String fileName) throws IOException {
        String sha256 = sha256Hex(sourceBytes);
        JarAnalysis analysis = analyzeJar(sourceBytes, fileName, sha256);
        return transformJarBytes(sourceBytes, fileName, sha256, analysis);
    }

    public record TransformedBytes(
            byte[] bytes,
            RewriteResult metadata,
            int totalClasses,
            int modifiedClasses,
            int frameFallbacks,
            int nestedTransformed,
            List<String> warnings
    ) {}

    private record JarAnalysis(
            LoaderFlavor flavor,
            RewriteResult metadata,
            int classCount,
            List<String> warnings,
            Map<String, byte[]> entries
    ) {}

    private JarAnalysis analyzeJar(byte[] sourceBytes, String name, String sha256) throws IOException {
        Map<String, byte[]> entries = readAllEntries(sourceBytes);
        Manifest manifest = readManifest(entries.get("META-INF/MANIFEST.MF"));

        List<ForgeModEntry> forgeEntries = new ArrayList<>();
        List<ModMetadataRewriter.EventBusSubscriberEntry> subscribers = new ArrayList<>();
        int classCount = 0;
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            if (isTransformableClassEntry(e.getKey())) {
                classCount++;
                ClassTransformPipeline.scanForgeModAnnotation(e.getValue(), forgeEntries);
                ClassTransformPipeline.scanEventBusSubscriberAnnotation(e.getValue(), subscribers);
            }
        }

        if (entries.containsKey("fabric.mod.json")) {
            String rawJson = new String(entries.get("fabric.mod.json"), StandardCharsets.UTF_8);
            RewriteResult res = ModMetadataRewriter.inspectAndRewriteFabric(rawJson, sha256, entries.keySet());
            if (!res.needsTransform() && !isSelfMod(res.modId()) && (hasLegacyBytecodeReferences(entries) || hasProblematicMixinConfig(res.fabricModJson(), entries))) {
                res = new RewriteResult(
                        res.flavor(),
                        res.modId(),
                        res.version(),
                        res.detectedMcVersion(),
                        true,
                        res.fabricModJson(),
                        res.warnings()
                );
            }
            return new JarAnalysis(LoaderFlavor.FABRIC, res, classCount, res.warnings(), entries);
        }
        if (entries.containsKey("META-INF/neoforge.mods.toml")) {
            String toml = new String(entries.get("META-INF/neoforge.mods.toml"), StandardCharsets.UTF_8);
            RewriteResult res = ModMetadataRewriter.synthesizeFromToml(
                    LoaderFlavor.NEOFORGE, toml, manifest, forgeEntries, subscribers, sha256, entries.keySet()
            );
            return new JarAnalysis(LoaderFlavor.NEOFORGE, res, classCount, res.warnings(), entries);
        }
        if (entries.containsKey("META-INF/mods.toml")) {
            String toml = new String(entries.get("META-INF/mods.toml"), StandardCharsets.UTF_8);
            RewriteResult res = ModMetadataRewriter.synthesizeFromToml(
                    LoaderFlavor.FORGE, toml, manifest, forgeEntries, subscribers, sha256, entries.keySet()
            );
            return new JarAnalysis(LoaderFlavor.FORGE, res, classCount, res.warnings(), entries);
        }
        return new JarAnalysis(LoaderFlavor.UNKNOWN, null, classCount, List.of("No fabric.mod.json or mods.toml found in " + name), entries);
    }

    private ClassHierarchyIndex getOrIndexDirectoryHierarchy(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return null;
        }
        return directoryHierarchyCache.computeIfAbsent(dir.toAbsolutePath().normalize(), d -> {
            ClassHierarchyIndex idx = new ClassHierarchyIndex(fallbackClassLoader, registry::resolveClass);
            idx.setMethodNameResolver(registry::resolveTinyMethodName);
            try (var stream = Files.list(d)) {
                for (Path p : stream.filter(f -> Files.isRegularFile(f) && f.toString().endsWith(".jar")).toList()) {
                    String fn = p.getFileName().toString();
                    if (fn.startsWith("ErlikBridger") || fn.endsWith("-sources.jar")) {
                        continue;
                    }
                    try (JarFile jf = new JarFile(p.toFile())) {
                        Enumeration<JarEntry> en = jf.entries();
                        while (en.hasMoreElements()) {
                            JarEntry je = en.nextElement();
                            if (!je.isDirectory() && isTransformableClassEntry(je.getName())) {
                                try (InputStream is = jf.getInputStream(je)) {
                                    idx.indexClassBytes(is.readAllBytes());
                                }
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            } catch (IOException ignored) {
            }
            return idx;
        });
    }

    private TransformedBytes transformJarBytes(byte[] sourceBytes, String fileName, String sha256, JarAnalysis analysis) throws IOException {
        return transformJarBytes(sourceBytes, fileName, sha256, analysis, null);
    }

    private TransformedBytes transformJarBytes(
            byte[] sourceBytes,
            String fileName,
            String sha256,
            JarAnalysis analysis,
            ClassHierarchyIndex siblingHierarchy
    ) throws IOException {
        Map<String, byte[]> entries = analysis.entries() != null ? analysis.entries() : readAllEntries(sourceBytes);
        AssetModelUpgrader.migrateItemAtlasSourcesFromBlocksJson(entries);
        ClassHierarchyIndex hierarchy = new ClassHierarchyIndex(fallbackClassLoader, registry::resolveClass);
        hierarchy.setMethodNameResolver(registry::resolveTinyMethodName);
        if (siblingHierarchy != null) {
            hierarchy.copyNodesFrom(siblingHierarchy);
        }
        int totalClasses = 0;
        boolean usesInterfaceArmorMaterial = false;
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            if (isTransformableClassEntry(e.getKey())) {
                hierarchy.indexClassBytes(e.getValue());
                totalClasses++;
                if (!usesInterfaceArmorMaterial && declaresInterfaceArmorMaterial(e.getValue())) {
                    usesInterfaceArmorMaterial = true;
                }
            } else if (isNestedJar(e.getKey())) {
                indexNestedJarHierarchy(e.getValue(), hierarchy, 0);
            }
        }

        BridgeMappingsRegistry effectiveRegistry = usesInterfaceArmorMaterial
                ? registry.withInterfaceArmorMaterial()
                : registry;
        java.util.Set<String> referencedMixinConfigs = collectReferencedMixinConfigs(
                analysis.metadata() != null ? analysis.metadata().fabricModJson() : null
        );
        List<String> warnings = new ArrayList<>(analysis.warnings());
        Map<String, Map<String, Object>> mixinMetaEntries = new LinkedHashMap<>();
        Map<String, byte[]> sanitizedMixinJsons = new LinkedHashMap<>();
        java.util.Set<String> registeredMixinPackages = new java.util.LinkedHashSet<>();
        java.util.Set<String> activeMixinClasses = new java.util.LinkedHashSet<>();
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String cfgName = entry.getKey();
            if (referencedMixinConfigs.contains(cfgName) || isMixinConfigFileName(cfgName)) {
                String text = new String(entry.getValue(), StandardCharsets.UTF_8);
                String sanitized = sanitizeMixinConfigJson(
                        cfgName, text, entries, mixinMetaEntries, warnings, effectiveRegistry, fallbackClassLoader,
                        registeredMixinPackages, activeMixinClasses
                );
                sanitizedMixinJsons.put(cfgName, sanitized.getBytes(StandardCharsets.UTF_8));
            }
        }
        Map<String, String> prunedInterfaceRelocations = collectUnappliedMixinInterfaces(
                entries, registeredMixinPackages, activeMixinClasses
        );
        if (!prunedInterfaceRelocations.isEmpty()) {
            if (!activeMixinClasses.isEmpty()) {
                Map<String, String> dependentBrokenMixins = new LinkedHashMap<>();
                for (String activeInternal : activeMixinClasses) {
                    byte[] clsBytes = entries.get(activeInternal + ".class");
                    String dep = findUnguardedPrunedInterfaceDependency(clsBytes, prunedInterfaceRelocations.keySet());
                    if (dep != null) {
                        dependentBrokenMixins.put(activeInternal, dep);
                    }
                }
                if (!dependentBrokenMixins.isEmpty()) {
                    for (Map.Entry<String, byte[]> cfgEntry : sanitizedMixinJsons.entrySet()) {
                        cfgEntry.setValue(pruneMixinEntriesFromConfigJson(
                                cfgEntry.getKey(), cfgEntry.getValue(), dependentBrokenMixins, warnings
                        ));
                    }
                }
            }
            effectiveRegistry = effectiveRegistry.withClassRedirects(prunedInterfaceRelocations);
            for (Map.Entry<String, String> reloc : prunedInterfaceRelocations.entrySet()) {
                warnings.add("Relocated unapplied @Mixin interface " + reloc.getKey() + " -> " + reloc.getValue());
            }
        }

        hierarchy.setTypeResolver(effectiveRegistry::resolveClass);
        ClassTransformPipeline pipeline = new ClassTransformPipeline(effectiveRegistry, hierarchy);
        int modifiedClasses = 0;
        int frameFallbacks = 0;
        int nestedTransformed = 0;

        ByteArrayOutputStream baos = new ByteArrayOutputStream(sourceBytes.length);
        boolean wroteFabricJson = false;
        java.util.Set<String> writtenPaths = new java.util.LinkedHashSet<>();
        Map<String, byte[]> extraAssetEntries = new LinkedHashMap<>();

        try (JarOutputStream jos = new JarOutputStream(baos)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                String name = entry.getKey();
                if (isSignatureFile(name) || io.github.mcbridge.loader.BridgeMixinGuardPlugin.META_RESOURCE.equals(name)) {
                    continue;
                }
                if (name.endsWith("/")) {
                    continue;
                }

                String outputPath = DatapackJsonUpgrader.remapEntryPath(name);
                byte[] payload = entry.getValue();
                if ("fabric.mod.json".equals(name)) {
                    payload = analysis.metadata().fabricModJson().getBytes(StandardCharsets.UTF_8);
                    wroteFabricJson = true;
                } else if (isTransformableClassEntry(name)) {
                    ClassTransformPipeline.TransformResult res = pipeline.transformClass(payload);
                    payload = res.bytes();
                    if (res.modified()) {
                        modifiedClasses++;
                    }
                    if (res.frameFallbackUsed()) {
                        frameFallbacks++;
                        warnings.add("ASM frame fallback (COMPUTE_MAXS) used for " + name);
                    }
                    String internalName = name.substring(0, name.length() - ".class".length());
                    String relocatedInternal = prunedInterfaceRelocations.get(internalName);
                    if (relocatedInternal != null) {
                        payload = stripMixinAnnotations(payload);
                        outputPath = relocatedInternal + ".class";
                    }
                } else if (sanitizedMixinJsons.containsKey(name)) {
                    payload = sanitizedMixinJsons.get(name);
                } else if (referencedMixinConfigs.contains(name) || isMixinConfigFileName(name)) {
                    String text = new String(payload, StandardCharsets.UTF_8);
                    payload = sanitizeMixinConfigJson(
                                    name, text, entries, mixinMetaEntries, warnings, effectiveRegistry, fallbackClassLoader
                            ).getBytes(StandardCharsets.UTF_8);
                } else if (isRefmapJson(name)) {
                    String text = new String(payload, StandardCharsets.UTF_8);
                    payload = MixinAndWidenerRewriter.rewriteRefmapJson(text, effectiveRegistry).getBytes(StandardCharsets.UTF_8);
                } else if (isAccessWidener(name)) {
                    String text = new String(payload, StandardCharsets.UTF_8);
                    payload = MixinAndWidenerRewriter.rewriteAccessWidener(text, effectiveRegistry).getBytes(StandardCharsets.UTF_8);
                } else if (DatapackJsonUpgrader.isDataJson(outputPath)) {
                    payload = DatapackJsonUpgrader.upgradeDataJson(outputPath, payload);
                } else if (AssetModelUpgrader.isModelAssetJson(outputPath)) {
                    payload = AssetModelUpgrader.upgradeModelJson(outputPath, payload, entries, extraAssetEntries);
                } else if (AssetModelUpgrader.isBlockstateAssetJson(outputPath)) {
                    payload = AssetModelUpgrader.upgradeBlockstateJson(outputPath, payload);
                } else if (AssetModelUpgrader.isItemAssetJson(outputPath)) {
                    payload = AssetModelUpgrader.upgradeItemAssetJson(outputPath, payload);
                } else if (AssetModelUpgrader.isAtlasAssetJson(outputPath)) {
                    payload = AssetModelUpgrader.upgradeAtlasJson(outputPath, payload);
                } else if (AssetModelUpgrader.isLangAssetJson(outputPath)) {
                    payload = AssetModelUpgrader.upgradeLangJson(outputPath, payload, entries);
                } else if (isNestedJar(name)) {
                    try {
                        JarAnalysis nestedAnalysis = analyzeJar(payload, name, sha256Hex(payload));
                        if (nestedAnalysis.metadata() != null && nestedAnalysis.metadata().needsTransform()) {
                            TransformedBytes nestedRes = transformJarBytes(payload, name, sha256Hex(payload), nestedAnalysis);
                            payload = nestedRes.bytes();
                            nestedTransformed++;
                        }
                    } catch (Exception ex) {
                        warnings.add("Skipped nested jar " + name + ": " + ex.getMessage());
                    }
                }

                if (writtenPaths.add(outputPath)) {
                    JarEntry outEntry = new JarEntry(outputPath);
                    outEntry.setTime(0L);
                    jos.putNextEntry(outEntry);
                    jos.write(payload);
                    jos.closeEntry();
                }

                String modernPalette = DatapackJsonUpgrader.toModernTrimPaletteAssetPath(name);
                if (modernPalette != null && !entries.containsKey(modernPalette) && writtenPaths.add(modernPalette)) {
                    JarEntry paletteEntry = new JarEntry(modernPalette);
                    paletteEntry.setTime(0L);
                    jos.putNextEntry(paletteEntry);
                    jos.write(payload);
                    jos.closeEntry();
                }
            }

            for (Map.Entry<String, byte[]> syn : DatapackJsonUpgrader.synthesizeMissingBannerPatterns(entries).entrySet()) {
                if (writtenPaths.add(syn.getKey())) {
                    JarEntry synEntry = new JarEntry(syn.getKey());
                    synEntry.setTime(0L);
                    jos.putNextEntry(synEntry);
                    jos.write(syn.getValue());
                    jos.closeEntry();
                }
            }
            for (Map.Entry<String, byte[]> syn : DatapackJsonUpgrader.synthesizeMissingPaintingVariants(entries).entrySet()) {
                if (writtenPaths.add(syn.getKey())) {
                    JarEntry synEntry = new JarEntry(syn.getKey());
                    synEntry.setTime(0L);
                    jos.putNextEntry(synEntry);
                    jos.write(syn.getValue());
                    jos.closeEntry();
                }
            }
            for (Map.Entry<String, byte[]> syn : AssetModelUpgrader.synthesizeMissingItemDefinitions(entries).entrySet()) {
                if (writtenPaths.add(syn.getKey())) {
                    JarEntry synEntry = new JarEntry(syn.getKey());
                    synEntry.setTime(0L);
                    jos.putNextEntry(synEntry);
                    jos.write(syn.getValue());
                    jos.closeEntry();
                }
            }
            for (Map.Entry<String, byte[]> extra : extraAssetEntries.entrySet()) {
                if (writtenPaths.add(extra.getKey())) {
                    JarEntry extraEntry = new JarEntry(extra.getKey());
                    extraEntry.setTime(0L);
                    jos.putNextEntry(extraEntry);
                    jos.write(extra.getValue());
                    jos.closeEntry();
                }
            }

            if (!wroteFabricJson && analysis.metadata() != null && writtenPaths.add("fabric.mod.json")) {
                JarEntry fmj = new JarEntry("fabric.mod.json");
                fmj.setTime(0L);
                jos.putNextEntry(fmj);
                jos.write(analysis.metadata().fabricModJson().getBytes(StandardCharsets.UTF_8));
                jos.closeEntry();
            }

            if (!mixinMetaEntries.isEmpty() && writtenPaths.add(io.github.mcbridge.loader.BridgeMixinGuardPlugin.META_RESOURCE)) {
                JarEntry metaEntry = new JarEntry(io.github.mcbridge.loader.BridgeMixinGuardPlugin.META_RESOURCE);
                metaEntry.setTime(0L);
                jos.putNextEntry(metaEntry);
                jos.write(MiniJson.stringify(mixinMetaEntries).getBytes(StandardCharsets.UTF_8));
                jos.closeEntry();
            }
        }

        return new TransformedBytes(
                baos.toByteArray(),
                analysis.metadata(),
                totalClasses,
                modifiedClasses,
                frameFallbacks,
                nestedTransformed,
                warnings
        );
    }

    private boolean hasLegacyBytecodeReferences(Map<String, byte[]> entries) {
        ClassTransformPipeline probe = new ClassTransformPipeline(registry, new ClassHierarchyIndex(fallbackClassLoader));
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            if (isTransformableClassEntry(entry.getKey()) && probe.referencesLegacyApi(entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSelfMod(String modId) {
        return "mc_bridge".equals(modId);
    }

    private static boolean declaresInterfaceArmorMaterial(byte[] classBytes) {
        if (classBytes == null || classBytes.length < 8) {
            return false;
        }
        try {
            ClassReader reader = new ClassReader(classBytes);
            String[] ifaces = reader.getInterfaces();
            if (ifaces != null) {
                for (String iface : ifaces) {
                    if ("net/minecraft/world/item/ArmorMaterial".equals(iface)
                            || "net/minecraft/class_1741".equals(iface)) {
                        return true;
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    private static void indexNestedJarHierarchy(byte[] nestedJarBytes, ClassHierarchyIndex hierarchy, int depth) {
        if (nestedJarBytes == null || depth >= 4) {
            return;
        }
        try {
            Map<String, byte[]> nestedEntries = readAllEntries(nestedJarBytes);
            for (Map.Entry<String, byte[]> ne : nestedEntries.entrySet()) {
                if (isTransformableClassEntry(ne.getKey())) {
                    hierarchy.indexClassBytes(ne.getValue());
                } else if (isNestedJar(ne.getKey())) {
                    indexNestedJarHierarchy(ne.getValue(), hierarchy, depth + 1);
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static Map<String, byte[]> readAllEntries(byte[] jarBytes) throws IOException {
        Map<String, byte[]> map = new LinkedHashMap<>();
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(new ByteArrayInputStream(jarBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    map.put(entry.getName(), zis.readAllBytes());
                }
            }
        }
        unpackSealedCoreContainers(map);
        return map;
    }

    private static void unpackSealedCoreContainers(Map<String, byte[]> entries) {
        List<String> coreFiles = new ArrayList<>();
        for (String name : entries.keySet()) {
            if (!name.contains("/") && name.endsWith(".core")) {
                coreFiles.add(name);
            }
        }
        if (coreFiles.isEmpty()) {
            return;
        }
        byte[] detectedSeed = findSequenceDataSeed(entries);
        if (detectedSeed == null) {
            detectedSeed = java.util.Base64.getDecoder().decode("TTh7EWdRMciyR/HjLCspgzSH3hySXuv8kHImb4Grgp8=");
        }
        for (String coreFile : coreFiles) {
            String namespace = coreFile.substring(0, coreFile.length() - ".core".length());
            byte[] raw = entries.get(coreFile);
            if (raw == null || raw.length < 36) {
                continue;
            }
            try {
                java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(raw);
                if (buf.getInt() != 1279345409) {
                    continue;
                }
                byte[] salt = new byte[16];
                buf.get(salt);
                byte[] indexNonce = new byte[12];
                buf.get(indexNonce);
                int indexLen = buf.getInt();
                int indexPos = buf.position();
                if (indexLen < 0 || indexLen > buf.remaining()) {
                    continue;
                }
                javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
                mac.init(new javax.crypto.spec.SecretKeySpec(detectedSeed, "HmacSHA256"));
                mac.update(salt);
                javax.crypto.spec.SecretKeySpec aesKey = new javax.crypto.spec.SecretKeySpec(
                        mac.doFinal(namespace.getBytes(StandardCharsets.UTF_8)), "AES"
                );
                javax.crypto.Cipher indexCipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
                indexCipher.init(
                        javax.crypto.Cipher.DECRYPT_MODE,
                        aesKey,
                        new javax.crypto.spec.GCMParameterSpec(128, indexNonce)
                );
                indexCipher.updateAAD(raw, 0, 20);
                byte[] indexPlain = indexCipher.doFinal(raw, indexPos, indexLen);
                int dataStart = indexPos + indexLen;
                try (java.io.DataInputStream dis = new java.io.DataInputStream(
                        new java.util.zip.InflaterInputStream(new ByteArrayInputStream(indexPlain)))) {
                    int count = dis.readInt();
                    for (int i = 0; i < count; i++) {
                        String path = dis.readUTF();
                        int offset = dis.readInt();
                        int length = dis.readInt();
                        int plainLength = dis.readInt();
                        boolean deflated = dis.readBoolean();
                        if (!isClientResourcePath(path)) {
                            continue;
                        }
                        String assetPath = "assets/" + namespace + "/" + path;
                        if (entries.containsKey(assetPath)) {
                            continue;
                        }
                        int entryPos = dataStart + offset;
                        if (length < 12 || entryPos < 0 || entryPos + length > raw.length) {
                            continue;
                        }
                        javax.crypto.Cipher entryCipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
                        entryCipher.init(
                                javax.crypto.Cipher.DECRYPT_MODE,
                                aesKey,
                                new javax.crypto.spec.GCMParameterSpec(128, raw, entryPos, 12)
                        );
                        entryCipher.updateAAD(path.getBytes(StandardCharsets.UTF_8));
                        byte[] decrypted = entryCipher.doFinal(raw, entryPos + 12, length - 12);
                        byte[] content = deflated ? inflateFixed(decrypted, plainLength) : decrypted;
                        if (content != null) {
                            entries.put(assetPath, content);
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static boolean isClientResourcePath(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        return path.startsWith("textures/")
                || path.startsWith("sounds/")
                || path.startsWith("animations/")
                || path.startsWith("models/")
                || path.startsWith("blockstates/")
                || path.startsWith("items/")
                || path.startsWith("particles/")
                || path.startsWith("font/")
                || path.startsWith("shaders/")
                || path.startsWith("texts/")
                || path.startsWith("fauna/")
                || path.startsWith("geo/")
                || path.startsWith("rigs/")
                || path.startsWith("animation_bindings/")
                || path.startsWith("nametags/")
                || path.startsWith("rider_poses/")
                || path.startsWith("book/");
    }

    private static byte[] inflateFixed(byte[] compressed, int plainLength) {
        byte[] out = new byte[plainLength];
        java.util.zip.Inflater inflater = new java.util.zip.Inflater();
        try {
            inflater.setInput(compressed);
            int total = 0;
            while (total < plainLength && !inflater.finished()) {
                int r = inflater.inflate(out, total, plainLength - total);
                if (r == 0 && inflater.needsInput()) {
                    break;
                }
                total += r;
            }
            return total == plainLength ? out : null;
        } catch (java.util.zip.DataFormatException e) {
            return null;
        } finally {
            inflater.end();
        }
    }

    private static byte[] findSequenceDataSeed(Map<String, byte[]> entries) {
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            if (!e.getKey().endsWith("SequenceData.class")) {
                continue;
            }
            try {
                ClassReader cr = new ClassReader(e.getValue());
                byte[][] found = new byte[1][];
                cr.accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public org.objectweb.asm.MethodVisitor visitMethod(
                            int access, String name, String desc, String sig, String[] ex
                    ) {
                        return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            @Override
                            public void visitLdcInsn(Object value) {
                                if (value instanceof String s && s.length() == 44 && s.endsWith("=")) {
                                    try {
                                        byte[] dec = java.util.Base64.getDecoder().decode(s);
                                        if (dec.length == 32) {
                                            found[0] = dec;
                                        }
                                    } catch (IllegalArgumentException ignored) {
                                    }
                                }
                            }
                        };
                    }
                }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                if (found[0] != null) {
                    return found[0];
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static Manifest readManifest(byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        try {
            return new Manifest(new ByteArrayInputStream(bytes));
        } catch (IOException ignored) {
            return null;
        }
    }

    private static boolean isTransformableClassEntry(String name) {
        return name.endsWith(".class") && !name.startsWith("META-INF/versions/");
    }

    private static boolean isSignatureFile(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        return upper.startsWith("META-INF/") && (upper.endsWith(".SF") || upper.endsWith(".DSA") || upper.endsWith(".RSA") || upper.endsWith(".EC"));
    }

    private static boolean isRefmapJson(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".refmap.json") || (lower.contains("refmap") && lower.endsWith(".json"));
    }

    private static boolean isMixinConfigFileName(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        return !lower.contains("/") && lower.endsWith(".mixins.json");
    }

    private static java.util.Set<String> collectReferencedMixinConfigs(String fabricModJson) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        if (fabricModJson == null || fabricModJson.isBlank()) {
            return out;
        }
        try {
            Map<String, Object> root = MiniJson.parseObject(fabricModJson);
            Object raw = root.get("mixins");
            if (raw instanceof List<?> list) {
                for (Object item : list) {
                    String cfg = null;
                    if (item instanceof String s) {
                        cfg = s;
                    } else if (item instanceof Map<?, ?> m) {
                        cfg = MiniJson.asString(m.get("config"));
                    }
                    if (cfg != null && !cfg.isBlank()) {
                        out.add(cfg);
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    private static boolean hasProblematicMixinConfig(String fabricModJson, Map<String, byte[]> entries) {
        for (String cfg : collectReferencedMixinConfigs(fabricModJson)) {
            byte[] cfgBytes = entries.get(cfg);
            if (cfgBytes == null) {
                return true;
            }
            try {
                Map<String, Object> parsed = MiniJson.parseObject(new String(cfgBytes, StandardCharsets.UTF_8));
                String refmap = MiniJson.asString(parsed.get("refmap"));
                if (refmap != null && !refmap.isBlank()) {
                    byte[] refBytes = entries.get(refmap);
                    if (refBytes == null || isForgeSrgRefmap(refBytes)) {
                        return true;
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        return false;
    }

    private static String sanitizeMixinConfigJson(
            String configName,
            String rawJson,
            Map<String, byte[]> entries,
            Map<String, Map<String, Object>> mixinMetaOut,
            List<String> warnings,
            BridgeMappingsRegistry registry,
            ClassLoader fallbackClassLoader
    ) {
        return sanitizeMixinConfigJson(
                configName, rawJson, entries, mixinMetaOut, warnings, registry, fallbackClassLoader, null, null
        );
    }

    private static String sanitizeMixinConfigJson(
            String configName,
            String rawJson,
            Map<String, byte[]> entries,
            Map<String, Map<String, Object>> mixinMetaOut,
            List<String> warnings,
            BridgeMappingsRegistry registry,
            ClassLoader fallbackClassLoader,
            java.util.Set<String> registeredPackagesOut,
            java.util.Set<String> activeMixinsOut
    ) {
        try {
            Map<String, Object> parsed = MiniJson.parseObject(rawJson);
            if (parsed.get("package") == null
                    && parsed.get("mixins") == null
                    && parsed.get("client") == null
                    && parsed.get("server") == null) {
                return rawJson;
            }
            Map<String, Object> root = new LinkedHashMap<>(parsed);
            root.put("required", Boolean.FALSE);

            Map<String, Object> existingInjectors = MiniJson.asObject(root.get("injectors"));
            Map<String, Object> injectors = existingInjectors != null
                    ? new LinkedHashMap<>(existingInjectors)
                    : new LinkedHashMap<>();
            injectors.put("defaultRequire", 0);
            root.put("injectors", injectors);

            String refmap = MiniJson.asString(root.get("refmap"));
            if (refmap != null && !refmap.isBlank()) {
                byte[] refBytes = entries.get(refmap);
                if (refBytes == null) {
                    root.remove("refmap");
                    warnings.add("Stripped missing refmap " + refmap + " from " + configName);
                    refmap = null;
                } else if (isForgeSrgRefmap(refBytes)) {
                    root.remove("refmap");
                    warnings.add("Stripped Forge SRG refmap " + refmap + " from " + configName);
                    refmap = null;
                }
            }

            String originalPlugin = MiniJson.asString(root.get("plugin"));
            String guardPlugin = io.github.mcbridge.loader.BridgeMixinGuardPlugin.class.getName();
            root.put("plugin", guardPlugin);

            String pkg = MiniJson.asString(root.get("package"));
            if (pkg != null && !pkg.isBlank()) {
                String pkgInternal = pkg.replace('.', '/');
                if (registeredPackagesOut != null) {
                    registeredPackagesOut.add(pkgInternal + "/");
                }
                for (String section : new String[]{"mixins", "client", "server"}) {
                    Object sectionObj = root.get(section);
                    if (sectionObj instanceof List<?> list && !list.isEmpty()) {
                        List<Object> filtered = new ArrayList<>(list.size());
                        boolean sectionChanged = false;
                        for (Object item : list) {
                            if (item instanceof String entryName && !entryName.isBlank()) {
                                String reason = brokenMixinInterfaceReason(
                                        pkg, entryName, entries, registry, fallbackClassLoader
                                );
                                if (reason != null) {
                                    warnings.add("Pruned broken Mixin interface " + entryName
                                            + " from " + configName + " (" + reason + ")");
                                    sectionChanged = true;
                                    continue;
                                }
                                if (activeMixinsOut != null) {
                                    activeMixinsOut.add(pkgInternal + "/" + entryName.replace('.', '/'));
                                }
                            }
                            filtered.add(item);
                        }
                        if (sectionChanged) {
                            root.put(section, filtered);
                        }
                    }
                }
                Map<String, Object> meta = new LinkedHashMap<>();
                if (originalPlugin != null && !originalPlugin.isBlank() && !guardPlugin.equals(originalPlugin)) {
                    meta.put("delegatePlugin", originalPlugin);
                }
                if (refmap != null && !refmap.isBlank()) {
                    meta.put("refmap", refmap);
                }
                mixinMetaOut.put(pkg, meta);
            }
            return MiniJson.stringify(root);
        } catch (RuntimeException ignored) {
            return rawJson;
        }
    }

    private static Map<String, String> collectUnappliedMixinInterfaces(
            Map<String, byte[]> entries,
            java.util.Set<String> registeredMixinPackages,
            java.util.Set<String> activeMixinClasses
    ) {
        Map<String, String> relocations = new LinkedHashMap<>();
        if (entries == null || registeredMixinPackages == null || registeredMixinPackages.isEmpty()) {
            return relocations;
        }
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String path = entry.getKey();
            if (!isTransformableClassEntry(path)) {
                continue;
            }
            String internalName = path.substring(0, path.length() - ".class".length());
            if (activeMixinClasses != null && activeMixinClasses.contains(internalName)) {
                continue;
            }
            boolean inMixinPkg = false;
            for (String pkgPrefix : registeredMixinPackages) {
                if (internalName.startsWith(pkgPrefix)) {
                    inMixinPkg = true;
                    break;
                }
            }
            if (!inMixinPkg) {
                continue;
            }
            if (isMixinInterfaceClass(entry.getValue())) {
                relocations.put(internalName, "io/github/mcbridge/pruned/" + internalName);
            }
        }
        return relocations;
    }

    private static boolean isMixinInterfaceClass(byte[] classBytes) {
        if (classBytes == null || classBytes.length < 8) {
            return false;
        }
        final boolean[] isInterface = {false};
        final boolean[] hasMixin = {false};
        try {
            new ClassReader(classBytes).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                    isInterface[0] = (access & Opcodes.ACC_INTERFACE) != 0;
                }

                @Override
                public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if (isInterface[0] && "Lorg/spongepowered/asm/mixin/Mixin;".equals(descriptor)) {
                        hasMixin[0] = true;
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException ignored) {
        }
        return isInterface[0] && hasMixin[0];
    }

    private static byte[] stripMixinAnnotations(byte[] classBytes) {
        if (classBytes == null || classBytes.length < 8) {
            return classBytes;
        }
        try {
            ClassReader reader = new ClassReader(classBytes);
            ClassWriter writer = new ClassWriter(0);
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override
                public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if ("Lorg/spongepowered/asm/mixin/Mixin;".equals(descriptor)) {
                        return null;
                    }
                    return super.visitAnnotation(descriptor, visible);
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
                    if (mv == null) {
                        return null;
                    }
                    return new MethodVisitor(Opcodes.ASM9, mv) {
                        @Override
                        public AnnotationVisitor visitAnnotation(String annDesc, boolean visible) {
                            if ("Lorg/spongepowered/asm/mixin/gen/Accessor;".equals(annDesc)
                                    || "Lorg/spongepowered/asm/mixin/gen/Invoker;".equals(annDesc)) {
                                return null;
                            }
                            return super.visitAnnotation(annDesc, visible);
                        }
                    };
                }
            }, 0);
            return writer.toByteArray();
        } catch (RuntimeException ignored) {
            return classBytes;
        }
    }

    private static String findUnguardedPrunedInterfaceDependency(
            byte[] classBytes,
            java.util.Set<String> prunedInterfaces
    ) {
        if (classBytes == null || classBytes.length < 8 || prunedInterfaces == null || prunedInterfaces.isEmpty()) {
            return null;
        }
        java.util.Set<String> instanceOfTypes = new java.util.HashSet<>(4);
        java.util.List<String> castOrCallTypes = new java.util.ArrayList<>(4);
        try {
            new ClassReader(classBytes).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitTypeInsn(int opcode, String type) {
                            if (type == null) {
                                return;
                            }
                            if (opcode == Opcodes.INSTANCEOF) {
                                instanceOfTypes.add(type);
                            } else if (opcode == Opcodes.CHECKCAST) {
                                castOrCallTypes.add(type);
                            }
                        }

                        @Override
                        public void visitMethodInsn(int opcode, String owner, String mName, String mDesc, boolean isInterface) {
                            if (opcode == Opcodes.INVOKEINTERFACE && owner != null) {
                                castOrCallTypes.add(owner);
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException ignored) {
            return null;
        }
        for (String candidate : castOrCallTypes) {
            if (prunedInterfaces.contains(candidate) && !instanceOfTypes.contains(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static byte[] pruneMixinEntriesFromConfigJson(
            String configName,
            byte[] jsonBytes,
            Map<String, String> brokenByInternalName,
            List<String> warnings
    ) {
        if (jsonBytes == null || brokenByInternalName == null || brokenByInternalName.isEmpty()) {
            return jsonBytes;
        }
        try {
            String rawJson = new String(jsonBytes, StandardCharsets.UTF_8);
            Map<String, Object> root = new LinkedHashMap<>(MiniJson.parseObject(rawJson));
            String pkg = MiniJson.asString(root.get("package"));
            if (pkg == null || pkg.isBlank()) {
                return jsonBytes;
            }
            String pkgInternal = pkg.replace('.', '/');
            boolean modified = false;
            for (String section : new String[]{"mixins", "client", "server"}) {
                Object sectionObj = root.get(section);
                if (sectionObj instanceof List<?> list && !list.isEmpty()) {
                    List<Object> filtered = new ArrayList<>(list.size());
                    boolean sectionChanged = false;
                    for (Object item : list) {
                        if (item instanceof String entryName && !entryName.isBlank()) {
                            String internalName = pkgInternal + "/" + entryName.replace('.', '/');
                            String dep = brokenByInternalName.get(internalName);
                            if (dep != null) {
                                warnings.add("Pruned Mixin " + entryName + " from " + configName
                                        + " (unguarded reference to pruned @Mixin interface " + dep + ")");
                                sectionChanged = true;
                                modified = true;
                                continue;
                            }
                        }
                        filtered.add(item);
                    }
                    if (sectionChanged) {
                        root.put(section, filtered);
                    }
                }
            }
            return modified ? MiniJson.stringify(root).getBytes(StandardCharsets.UTF_8) : jsonBytes;
        } catch (RuntimeException ignored) {
            return jsonBytes;
        }
    }

    private static String brokenMixinInterfaceReason(
            String pkg,
            String entryName,
            Map<String, byte[]> entries,
            BridgeMappingsRegistry registry,
            ClassLoader fallbackClassLoader
    ) {
        String classPath = pkg.replace('.', '/') + "/" + entryName.replace('.', '/') + ".class";
        byte[] bytes = entries != null ? entries.get(classPath) : null;
        if (bytes == null || bytes.length < 8) {
            return null;
        }
        try {
            final boolean[] isInterface = {false};
            final boolean[] hasMixinAnn = {false};
            final List<String> targets = new ArrayList<>();
            final List<String> accessorFields = new ArrayList<>();
            final List<InvokerSpec> invokerMethods = new ArrayList<>();

            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String name, String sig, String superName, String[] ifaces) {
                    isInterface[0] = (access & Opcodes.ACC_INTERFACE) != 0;
                }

                @Override
                public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    if (!isInterface[0] || !"Lorg/spongepowered/asm/mixin/Mixin;".equals(desc)) {
                        return null;
                    }
                    hasMixinAnn[0] = true;
                    return new AnnotationVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitArray(String attrName) {
                            if ("value".equals(attrName)) {
                                return new AnnotationVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visit(String n, Object v) {
                                        if (v instanceof Type t) {
                                            targets.add(t.getInternalName());
                                        }
                                    }
                                };
                            }
                            if ("targets".equals(attrName)) {
                                return new AnnotationVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visit(String n, Object v) {
                                        if (v instanceof String s && !s.isBlank()) {
                                            targets.add(s.replace('.', '/'));
                                        }
                                    }
                                };
                            }
                            return null;
                        }
                    };
                }

                @Override
                public MethodVisitor visitMethod(int acc, String mName, String mDesc, String sig, String[] ex) {
                    if (!isInterface[0]) {
                        return null;
                    }
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                            boolean isAccessor = "Lorg/spongepowered/asm/mixin/gen/Accessor;".equals(desc);
                            boolean isInvoker = "Lorg/spongepowered/asm/mixin/gen/Invoker;".equals(desc);
                            if (!isAccessor && !isInvoker) {
                                return null;
                            }
                            return new AnnotationVisitor(Opcodes.ASM9) {
                                String explicitValue;

                                @Override
                                public void visit(String aName, Object aVal) {
                                    if ("value".equals(aName) && aVal instanceof String s && !s.isBlank()) {
                                        explicitValue = s;
                                    }
                                }

                                @Override
                                public void visitEnd() {
                                    if (isAccessor) {
                                        String resolved = explicitValue != null ? explicitValue : deriveAccessorFieldName(mName);
                                        if (resolved != null && !resolved.isEmpty()) {
                                            accessorFields.add(resolved);
                                        }
                                    } else {
                                        String resolved = explicitValue != null ? explicitValue : deriveInvokerMethodName(mName);
                                        if (resolved != null && !resolved.isEmpty()) {
                                            String mappedDesc = (registry != null && mDesc != null)
                                                    ? MixinAndWidenerRewriter.remapDescriptor(mDesc, registry)
                                                    : mDesc;
                                            invokerMethods.add(new InvokerSpec(resolved, mappedDesc));
                                        }
                                    }
                                }
                            };
                        }
                    };
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

            if (!isInterface[0] || !hasMixinAnn[0]) {
                return null;
            }
            if (targets.isEmpty()) {
                return "no mixin targets";
            }
            for (String rawTarget : targets) {
                String resolvedTarget = registry != null ? registry.resolveClass(rawTarget) : rawTarget;
                if (resolvedTarget.startsWith("io/github/mcbridge/shim/")) {
                    return "targets bridge shim " + resolvedTarget;
                }
                byte[] targetBytes = loadTargetClassBytes(resolvedTarget, entries, fallbackClassLoader);
                if (targetBytes == null) {
                    return "missing target " + resolvedTarget;
                }
                for (String fieldName : accessorFields) {
                    if (!targetHasMember(resolvedTarget, fieldName, null, true, entries, registry, fallbackClassLoader)) {
                        return "missing @Accessor field " + resolvedTarget + "." + fieldName;
                    }
                }
                for (InvokerSpec invoker : invokerMethods) {
                    if (!targetHasMember(resolvedTarget, invoker.name(), invoker.desc(), false, entries, registry, fallbackClassLoader)) {
                        return "missing @Invoker method " + resolvedTarget + "." + invoker.name() + invoker.desc();
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private static String deriveAccessorFieldName(String methodName) {
        if (methodName == null) {
            return null;
        }
        String rest = null;
        if (methodName.startsWith("get") && methodName.length() > 3) {
            rest = methodName.substring(3);
        } else if (methodName.startsWith("set") && methodName.length() > 3) {
            rest = methodName.substring(3);
        } else if (methodName.startsWith("is") && methodName.length() > 2) {
            rest = methodName.substring(2);
        } else {
            return methodName;
        }
        return Character.toLowerCase(rest.charAt(0)) + rest.substring(1);
    }

    private static String deriveInvokerMethodName(String methodName) {
        if (methodName == null) {
            return null;
        }
        String rest = null;
        if (methodName.startsWith("invoke") && methodName.length() > 6) {
            rest = methodName.substring(6);
        } else if (methodName.startsWith("call") && methodName.length() > 4) {
            rest = methodName.substring(4);
        } else {
            return methodName;
        }
        return Character.toLowerCase(rest.charAt(0)) + rest.substring(1);
    }

    private static byte[] loadTargetClassBytes(
            String internalName,
            Map<String, byte[]> entries,
            ClassLoader fallbackClassLoader
    ) {
        if (internalName == null || internalName.isEmpty()) {
            return null;
        }
        String resPath = internalName + ".class";
        if (entries != null) {
            byte[] inJar = entries.get(resPath);
            if (inJar != null) {
                return inJar;
            }
        }
        if (fallbackClassLoader != null) {
            try (InputStream in = fallbackClassLoader.getResourceAsStream(resPath)) {
                if (in != null) {
                    return in.readAllBytes();
                }
            } catch (IOException ignored) {
            }
        }
        return null;
    }

    private record InvokerSpec(String name, String desc) {}

    private static boolean targetHasMember(
            String startOwner,
            String memberName,
            String expectedDesc,
            boolean isField,
            Map<String, byte[]> entries,
            BridgeMappingsRegistry registry,
            ClassLoader fallbackClassLoader
    ) {
        String tinyMapped = null;
        if (registry != null && memberName != null
                && (memberName.startsWith("field_") || memberName.startsWith("f_")
                || memberName.startsWith("method_") || memberName.startsWith("m_"))) {
            tinyMapped = isField
                    ? registry.resolveTinyField(startOwner, memberName, null)
                    : registry.resolveTinyMethodName(startOwner, memberName, expectedDesc);
        }
        String cur = startOwner;
        java.util.Set<String> visited = new java.util.HashSet<>(8);
        while (cur != null && !"java/lang/Object".equals(cur) && visited.add(cur)) {
            byte[] bytes = loadTargetClassBytes(cur, entries, fallbackClassLoader);
            if (bytes == null) {
                break;
            }
            final boolean[] found = {false};
            final String[] nextSuper = {null};
            final String altName = tinyMapped;
            new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String name, String sig, String superName, String[] ifaces) {
                    nextSuper[0] = superName;
                }

                @Override
                public FieldVisitor visitField(int acc, String name, String desc, String sig, Object val) {
                    if (isField && (memberName.equals(name) || (altName != null && altName.equals(name)))) {
                        found[0] = true;
                    }
                    return null;
                }

                @Override
                public MethodVisitor visitMethod(int acc, String name, String desc, String sig, String[] ex) {
                    if (!isField && (memberName.equals(name) || (altName != null && altName.equals(name)))
                            && (expectedDesc == null || expectedDesc.equals(desc))) {
                        found[0] = true;
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            if (found[0]) {
                return true;
            }
            cur = nextSuper[0];
        }
        return false;
    }

    private static boolean isForgeSrgRefmap(byte[] refBytes) {
        if (refBytes == null || refBytes.length == 0) {
            return false;
        }
        String text = new String(refBytes, StandardCharsets.UTF_8);
        if (text.contains("named:intermediary") || text.contains("\"intermediary\"")) {
            return false;
        }
        return text.contains("\"searge\"") || text.contains(";m_") || text.contains(";f_");
    }

    private static boolean isAccessWidener(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".accesswidener") || lower.endsWith(".classtweaker");
    }

    private static boolean isNestedJar(String name) {
        return (name.startsWith("META-INF/jars/") || name.startsWith("META-INF/jarjar/")) && name.endsWith(".jar");
    }

    private static String sanitizeFileName(String raw) {
        return raw == null ? "mod" : raw.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static void moveReplacing(Path src, Path dst) throws IOException {
        try {
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void writeReport(Path file, JarTransformReport report) throws IOException {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("modId", report.modId());
        root.put("version", report.version());
        root.put("loaderFlavor", report.loaderFlavor().name());
        root.put("detectedMcVersion", report.detectedMcVersion());
        root.put("totalClasses", report.totalClasses());
        root.put("modifiedClasses", report.modifiedClasses());
        root.put("frameFallbackClasses", report.frameFallbackClasses());
        root.put("nestedJarsTransformed", report.nestedJarsTransformed());
        root.put("warnings", report.warnings());
        Files.writeString(file, MiniJson.stringify(root), StandardCharsets.UTF_8);
    }

    private static JarTransformReport loadCachedReport(Path src, Path cachedJar, Path reportFile) throws IOException {
        Map<String, Object> map = MiniJson.parseObject(Files.readString(reportFile, StandardCharsets.UTF_8));
        List<String> warnings = new ArrayList<>();
        Object wObj = map.get("warnings");
        if (wObj instanceof List<?> list) {
            for (Object item : list) {
                warnings.add(String.valueOf(item));
            }
        }
        LoaderFlavor flavor = LoaderFlavor.UNKNOWN;
        String flavorName = MiniJson.asString(map.get("loaderFlavor"));
        if (flavorName != null && !flavorName.isEmpty()) {
            try {
                flavor = LoaderFlavor.valueOf(flavorName);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return new JarTransformReport(
                src,
                cachedJar,
                true,
                flavor,
                MiniJson.asString(map.get("modId")),
                MiniJson.asString(map.get("version")),
                MiniJson.asString(map.get("detectedMcVersion")),
                toInt(map.get("totalClasses")),
                toInt(map.get("modifiedClasses")),
                toInt(map.get("frameFallbackClasses")),
                toInt(map.get("nestedJarsTransformed")),
                warnings
        );
    }

    private static int toInt(Object val) {
        return val instanceof Number n ? n.intValue() : 0;
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
