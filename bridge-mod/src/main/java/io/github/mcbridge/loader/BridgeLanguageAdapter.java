package io.github.mcbridge.loader;

import io.github.mcbridge.shim.forge.BridgeNeoForgeLifecycle;
import io.github.mcbridge.transform.BridgeCoordinator;
import io.github.mcbridge.transform.BridgeMappingsRegistry;
import io.github.mcbridge.transform.ModJarTransformer;
import io.github.mcbridge.transform.ModJarTransformer.JarTransformReport;
import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.LanguageAdapterException;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import net.fabricmc.loader.impl.metadata.LoaderModMetadata;
import net.fabricmc.loader.impl.metadata.ModMetadataParser;
import net.fabricmc.loader.impl.metadata.VersionOverrides;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Fabric {@link LanguageAdapter} executed during {@code FabricLoaderImpl.setupLanguageAdapters()} —
 * strictly BEFORE {@code setupMods()}, {@code loadClassTweakers()}, and Mixin initialization.
 *
 * <p>Even without {@code -javaagent}, this loads all lower-version Fabric, Forge, and NeoForge
 * mods staged together inside the single {@code mods/erlik-mods/} directory cleanly into
 * {@link FabricLoaderImpl} on Launch #1 without requiring a restart and without ever inspecting
 * or modifying jars directly inside {@code mods/}.
 */
public final class BridgeLanguageAdapter implements LanguageAdapter {

    public static final String BRIDGED_MODS_DIR_NAME = "erlik-mods";
    private static volatile boolean bootstrapped = false;

    static {
        bootstrapZeroRestartDiscovery();
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T create(ModContainer mod, String value, Class<T> type) throws LanguageAdapterException {
        if (value != null && value.startsWith("forge-init:")) {
            String targetClass = value.substring("forge-init:".length());
            Object instance = BridgeNeoForgeLifecycle.instantiateEntrypoint(mod, targetClass);
            if (type.isInstance(instance)) {
                return (T) instance;
            }
            return type.cast((net.fabricmc.api.ModInitializer) () -> {
                if (BridgeNeoForgeLifecycle.hasDispatchedAllCommon()) {
                    BridgeNeoForgeLifecycle.dispatchCommonLifecycleEvents(mod);
                }
            });
        }
        try {
            Class<?> target = Class.forName(value);
            return type.cast(target.getDeclaredConstructor().newInstance());
        } catch (ReflectiveOperationException e) {
            throw new LanguageAdapterException("Failed creating entrypoint " + value + " for " + mod.getMetadata().getId(), e);
        }
    }

    public static void bootstrapZeroRestartDiscovery() {
        if (bootstrapped) {
            return;
        }
        synchronized (BridgeLanguageAdapter.class) {
            if (bootstrapped) {
                return;
            }
            bootstrapped = true;
            try {
                FabricLoaderImpl loader = FabricLoaderImpl.INSTANCE;
                if (loader == null) {
                    return;
                }
                discoverAndInject(loader);
            } catch (Throwable t) {
                System.err.println("[ErlikBridger] Early LanguageAdapter discovery failed: " + t.getMessage());
                t.printStackTrace(System.err);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void discoverAndInject(FabricLoaderImpl loader) throws Exception {
        Path gameDir = loader.getGameDir();
        Path modsDir = BridgeCoordinator.resolveModsDir(gameDir);
        if (modsDir == null) {
            return;
        }
        Path bridgedModsDir = modsDir.resolve(BRIDGED_MODS_DIR_NAME);
        Path cacheDir = BridgeCoordinator.cacheDirForMods(modsDir);

        ensureBridgedModsDir(bridgedModsDir);

        List<Path> candidates = collectCandidateJars(bridgedModsDir);
        if (candidates.isEmpty()) {
            System.out.printf("[ErlikBridger] No candidate jars found in %s%n", bridgedModsDir);
            return;
        }

        BridgeMappingsRegistry registry = BridgeCoordinator.createRegistry(gameDir, BridgeLanguageAdapter.class.getClassLoader());
        ModJarTransformer transformer = new ModJarTransformer(registry, FabricLauncherBase.getLauncher().getTargetClassLoader());

        Set<String> loadedIds = new LinkedHashSet<>();
        for (ModContainerImpl existing : loader.getModsInternal()) {
            loadedIds.add(existing.getMetadata().getId());
        }

        List<ModContainerImpl> added = new ArrayList<>();
        VersionOverrides versionOverrides = new VersionOverrides();

        Method createPlain = ModCandidateImpl.class.getDeclaredMethod(
                "createPlain", List.class, LoaderModMetadata.class, boolean.class, Collection.class
        );
        createPlain.setAccessible(true);

        Field modMapField = FabricLoaderImpl.class.getDeclaredField("modMap");
        modMapField.setAccessible(true);
        Map<String, ModContainerImpl> modMap = (Map<String, ModContainerImpl>) modMapField.get(loader);

        Field adapterMapField = FabricLoaderImpl.class.getDeclaredField("adapterMap");
        adapterMapField.setAccessible(true);
        Map<String, LanguageAdapter> adapterMap = (Map<String, LanguageAdapter>) adapterMapField.get(loader);

        for (Path jarPath : candidates) {
            if (BridgeCoordinator.isSelfJar(jarPath)) {
                continue;
            }
            try {
                JarTransformReport report = transformer.transformIfNeeded(jarPath, cacheDir);
                if (report.modId() == null || loadedIds.contains(report.modId())) {
                    continue;
                }

                Path jarToLoad = report.outputJar();
                LoaderModMetadata metadata = parseFabricMetadata(loader, jarToLoad, versionOverrides);
                if (metadata == null) {
                    continue;
                }

                ModCandidateImpl candidate = (ModCandidateImpl) createPlain.invoke(
                        null, List.of(jarToLoad), metadata, false, List.of()
                );
                ModContainerImpl container = new ModContainerImpl(candidate);

                FabricLauncherBase.getLauncher().addToClassPath(jarToLoad);
                modMap.put(metadata.getId(), container);
                loadedIds.add(metadata.getId());
                added.add(container);
                BridgeNeoForgeLifecycle.registerBridgedContainer(container);

                registerAdaptersIfPresent(metadata, adapterMap);
                registerEmbeddedJars(loader, jarToLoad, cacheDir, versionOverrides, loadedIds, modMap, adapterMap, added, 0);
                BridgeCoordinator.recordReport(report);

                System.out.printf("[ErlikBridger] Dynamically registered %s (%s, mc=%s -> 26.3, modified=%d classes)%n",
                        metadata.getId(), report.loaderFlavor(), report.detectedMcVersion(), report.modifiedClasses());
            } catch (Throwable t) {
                System.err.println("[ErlikBridger] Failed to bridge " + jarPath.getFileName() + ": " + t);
                t.printStackTrace(System.err);
            }
        }

        if (!added.isEmpty()) {
            List<ModContainerImpl> sortedAdded = sortContainersByDependencies(added);
            // Swap the backing ArrayList rather than mutating in place so setupLanguageAdapters()'s active
            // iterator does not throw ConcurrentModificationException while setupMods() iterates the new list.
            List<ModContainerImpl> updatedMods = new ArrayList<>(loader.getModsInternal().size() + sortedAdded.size());
            updatedMods.addAll(loader.getModsInternal());
            updatedMods.addAll(sortedAdded);

            Field modsField = FabricLoaderImpl.class.getDeclaredField("mods");
            modsField.setAccessible(true);
            modsField.set(loader, updatedMods);
        }
    }

    /**
     * Collects legacy Fabric, Forge, and NeoForge candidate jars strictly from the single
     * {@code mods/erlik-mods/} folder; jars directly inside {@code mods/} are never scanned.
     */
    public static List<Path> collectCandidateJars(Path bridgedModsDir) throws IOException {
        List<Path> found = new ArrayList<>();
        if (bridgedModsDir != null && Files.isDirectory(bridgedModsDir)) {
            try (Stream<Path> s = Files.list(bridgedModsDir)) {
                s.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".jar"))
                        .filter(p -> !p.toString().contains(".mc-bridge-cache"))
                        .sorted()
                        .forEach(found::add);
            }
        }
        return found;
    }

    private static LoaderModMetadata parseFabricMetadata(
            FabricLoaderImpl loader,
            Path jarPath,
            VersionOverrides versionOverrides
    ) throws Exception {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry entry = jar.getJarEntry("fabric.mod.json");
            if (entry == null) {
                return null;
            }
            try (InputStream in = jar.getInputStream(entry)) {
                return ModMetadataParser.parseMetadata(
                        in,
                        jarPath.toString(),
                        List.of(),
                        versionOverrides,
                        loader.getDependencyOverrides(),
                        FabricLauncherBase.getLauncher().isDevelopment()
                );
            }
        }
    }

    private static void registerAdaptersIfPresent(LoaderModMetadata metadata, Map<String, LanguageAdapter> adapterMap) {
        for (Map.Entry<String, String> def : metadata.getLanguageAdapterDefinitions().entrySet()) {
            if (adapterMap.containsKey(def.getKey())) {
                continue;
            }
            try {
                Class<?> cls = Class.forName(def.getValue(), true, FabricLauncherBase.getLauncher().getTargetClassLoader());
                Object instance = cls.getDeclaredConstructor().newInstance();
                if (instance instanceof LanguageAdapter adapter) {
                    adapterMap.put(def.getKey(), adapter);
                }
            } catch (Throwable t) {
                System.err.println("[ErlikBridger] Warning: unable to register adapter '" + def.getKey() + "': " + t.getMessage());
            }
        }
    }

    private static void registerEmbeddedJars(
            FabricLoaderImpl loader,
            Path parentJar,
            Path cacheDir,
            VersionOverrides versionOverrides,
            Set<String> loadedIds,
            Map<String, ModContainerImpl> modMap,
            Map<String, LanguageAdapter> adapterMap,
            List<ModContainerImpl> added,
            int depth
    ) {
        if (depth >= 4) {
            return;
        }
        try (JarFile jf = new JarFile(parentJar.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            String sanitizedParent = parentJar.getFileName().toString().replaceAll("[^a-zA-Z0-9._-]", "_");
            if (sanitizedParent.endsWith(".jar")) {
                sanitizedParent = sanitizedParent.substring(0, sanitizedParent.length() - 4);
            }
            Path extractDir = cacheDir.resolve("nested-dir-" + sanitizedParent);
            while (entries.hasMoreElements()) {
                JarEntry je = entries.nextElement();
                String entryName = je.getName();
                if (je.isDirectory() || (!entryName.startsWith("META-INF/jars/") && !entryName.startsWith("META-INF/jarjar/")) || !entryName.endsWith(".jar")) {
                    continue;
                }
                Files.createDirectories(extractDir);
                String leaf = Path.of(entryName).getFileName().toString();
                Path extracted = extractDir.resolve(leaf);
                if (!Files.isRegularFile(extracted)) {
                    try (InputStream in = jf.getInputStream(je)) {
                        Files.write(extracted, in.readAllBytes());
                    }
                }
                FabricLauncherBase.getLauncher().addToClassPath(extracted);
                try {
                    LoaderModMetadata nestedMeta = parseFabricMetadata(loader, extracted, versionOverrides);
                    if (nestedMeta != null && !loadedIds.contains(nestedMeta.getId())) {
                        Method createPlain = ModCandidateImpl.class.getDeclaredMethod(
                                "createPlain", List.class, LoaderModMetadata.class, boolean.class, Collection.class
                        );
                        createPlain.setAccessible(true);
                        ModCandidateImpl nestedCandidate = (ModCandidateImpl) createPlain.invoke(
                                null, List.of(extracted), nestedMeta, false, List.of()
                        );
                        ModContainerImpl nestedContainer = new ModContainerImpl(nestedCandidate);
                        modMap.put(nestedMeta.getId(), nestedContainer);
                        loadedIds.add(nestedMeta.getId());
                        added.add(nestedContainer);
                        BridgeNeoForgeLifecycle.registerBridgedContainer(nestedContainer);
                        registerAdaptersIfPresent(nestedMeta, adapterMap);
                    }
                } catch (Throwable ignored) {
                }
                registerEmbeddedJars(loader, extracted, cacheDir, versionOverrides, loadedIds, modMap, adapterMap, added, depth + 1);
            }
        } catch (IOException ignored) {
        }
    }

    private static List<ModContainerImpl> sortContainersByDependencies(List<ModContainerImpl> containers) {
        if (containers.size() <= 1) {
            return containers;
        }
        Map<String, ModContainerImpl> byId = new java.util.LinkedHashMap<>();
        for (ModContainerImpl c : containers) {
            BridgeNeoForgeLifecycle.registerBridgedContainer(c);
            byId.putIfAbsent(c.getMetadata().getId(), c);
        }
        List<ModContainerImpl> ordered = new ArrayList<>(containers.size());
        Set<String> visited = new java.util.HashSet<>();
        Set<String> visiting = new java.util.HashSet<>();
        for (ModContainerImpl c : containers) {
            visitDependencyOrder(c.getMetadata().getId(), byId, visiting, visited, ordered);
        }
        return ordered;
    }

    private static void visitDependencyOrder(
            String modId,
            Map<String, ModContainerImpl> byId,
            Set<String> visiting,
            Set<String> visited,
            List<ModContainerImpl> ordered
    ) {
        if (visited.contains(modId) || !visiting.add(modId)) {
            return;
        }
        ModContainerImpl container = byId.get(modId);
        if (container != null && container.getMetadata() != null) {
            Collection<net.fabricmc.loader.api.metadata.ModDependency> deps = container.getMetadata().getDependencies();
            if (deps != null) {
                for (net.fabricmc.loader.api.metadata.ModDependency dep : deps) {
                    if (dep.getKind() == net.fabricmc.loader.api.metadata.ModDependency.Kind.DEPENDS) {
                        String depId = dep.getModId();
                        if (byId.containsKey(depId)) {
                            visitDependencyOrder(depId, byId, visiting, visited, ordered);
                        }
                    }
                }
            }
            ordered.add(container);
        }
        visiting.remove(modId);
        visited.add(modId);
    }

    private static void ensureBridgedModsDir(Path bridgedModsDir) {
        try {
            if (!Files.exists(bridgedModsDir)) {
                Files.createDirectories(bridgedModsDir);
            }
            Path readme = bridgedModsDir.resolve("README.txt");
            if (!Files.exists(readme)) {
                Files.writeString(readme,
                        "ErlikBridger (by Er1ikHan) — Tek Klasor Kullanim Rehberi (-javaagent YOK):\n"
                                + "1. Tum eski Fabric (1.16.5 - 26.2) ve Forge/NeoForge (1.16.5 - 26.2) mod JAR'larini YALNIZCA bu mods/erlik-mods/ klasorune atin.\n"
                                + "2. ErlikBridger doğrudan mods/ icindeki modlara ASLA bakmaz ve onlara dokunmaz; mods/ icinde yalnizca Fabric 26.3 modlari (+ ErlikBridger ve Fabric API) kalir.\n"
                                + "3. Opsiyonel 1.16.5 - 1.21.11 intermediary Fabric eslemeleri icin .tiny dosyanizi config/mc-bridge/mappings/ altina koyabilirsiniz.\n",
                        StandardCharsets.UTF_8);
            }
        } catch (IOException ignored) {
        }
    }
}
