package io.github.mcbridge.transform;

import io.github.mcbridge.metadata.MiniJson;
import io.github.mcbridge.transform.ModJarTransformer.JarTransformReport;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Shared coordinator for mapping resolution, mod transformation, and runtime status reporting
 * across both pre-ModResolver {@code -javaagent} discovery and {@code LanguageAdapter} injection.
 */
public final class BridgeCoordinator {

    private static final List<JarTransformReport> SESSION_REPORTS = Collections.synchronizedList(new ArrayList<>());

    private static final String AGENT_BRIDGED_PROP = "mc_bridge.agent.bridged";
    private static final String BUNDLED_TINY_RESOURCE = "/mappings/intermediary-legacy-to-mojmap.tiny.gz";
    private static volatile TinyMappingTable cachedBundledTiny;

    private BridgeCoordinator() {}

    public static BridgeMappingsRegistry createRegistry(Path gameDir, ClassLoader loader) {
        TinyMappingTable table = loadTinyMappings(gameDir);
        return new BridgeMappingsRegistry(table);
    }

    public static TinyMappingTable loadTinyMappings(Path gameDir) {
        if (gameDir != null) {
            Path[] dirs = {
                    gameDir.resolve("config").resolve("mc-bridge").resolve("mappings"),
                    gameDir.resolve("config").resolve("mc-bridge"),
                    gameDir.resolve("config").resolve("mc_bridge")
            };
            for (Path dir : dirs) {
                if (!Files.isDirectory(dir)) {
                    continue;
                }
                try (Stream<Path> files = Files.list(dir)) {
                    Path tiny = files
                            .filter(Files::isRegularFile)
                            .filter(p -> {
                                String fn = p.getFileName().toString();
                                return fn.endsWith(".tiny") || fn.endsWith(".tiny.gz");
                            })
                            .sorted()
                            .findFirst()
                            .orElse(null);
                    if (tiny != null) {
                        return TinyMappingTable.loadFromFile(tiny, "intermediary", "official");
                    }
                } catch (IOException ignored) {
                }
            }
        }
        return loadBundledTinyMappings();
    }

    public static TinyMappingTable loadBundledTinyMappings() {
        TinyMappingTable existing = cachedBundledTiny;
        if (existing != null) {
            return existing;
        }
        try {
            TinyMappingTable loaded = TinyMappingTable.loadFromResource(BUNDLED_TINY_RESOURCE, "intermediary", "official");
            if (!loaded.isEmpty()) {
                cachedBundledTiny = loaded;
                return loaded;
            }
        } catch (IOException ignored) {
        }
        return TinyMappingTable.empty();
    }

    public static Path resolveModsDir(Path gameDir) {
        return resolveModsDir(gameDir, resolveSelfJarParent());
    }

    public static Path resolveModsDir(Path gameDir, Path selfJarParent) {
        String prop = System.getProperty("fabric.modsFolder");
        if (prop != null && !prop.isBlank()) {
            Path configured = Path.of(prop.trim());
            if (configured.isAbsolute()) {
                return configured.normalize();
            }
            if (Files.exists(configured)) {
                return configured.toAbsolutePath().normalize();
            }
            if (gameDir != null) {
                return gameDir.resolve(configured).normalize();
            }
            return configured.toAbsolutePath().normalize();
        }
        Path defaultMods = gameDir != null ? gameDir.resolve("mods") : null;
        if (selfJarParent != null && Files.isDirectory(selfJarParent)) {
            if (Files.isDirectory(selfJarParent.resolve("erlik-mods"))
                    && (defaultMods == null
                    || !Files.isDirectory(defaultMods.resolve("erlik-mods"))
                    || selfJarParent.toAbsolutePath().normalize().equals(defaultMods.toAbsolutePath().normalize()))) {
                return selfJarParent.toAbsolutePath().normalize();
            }
        }
        return defaultMods != null ? defaultMods : Path.of("mods").toAbsolutePath().normalize();
    }

    private static Path resolveSelfJarParent() {
        try {
            var codeSource = BridgeCoordinator.class.getProtectionDomain().getCodeSource();
            if (codeSource != null && codeSource.getLocation() != null) {
                Path loc = Path.of(codeSource.getLocation().toURI());
                if (Files.isRegularFile(loc) && loc.getFileName().toString().endsWith(".jar")) {
                    return loc.getParent();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static Path cacheDirForMods(Path modsDir) {
        return modsDir.resolve(".mc-bridge-cache");
    }

    public static void recordReport(JarTransformReport report) {
        if (report != null) {
            SESSION_REPORTS.add(report);
            if (report.modId() != null) {
                String prev = System.getProperty(AGENT_BRIDGED_PROP, "");
                String updated = prev.isEmpty() ? report.modId() : prev + "," + report.modId();
                System.setProperty(AGENT_BRIDGED_PROP, updated);
            }
        }
    }

    public static int totalReportedBridgedCount() {
        String prop = System.getProperty(AGENT_BRIDGED_PROP, "");
        if (!prop.isEmpty()) {
            return prop.split(",").length;
        }
        synchronized (SESSION_REPORTS) {
            return SESSION_REPORTS.size();
        }
    }

    public static List<JarTransformReport> sessionReports() {
        synchronized (SESSION_REPORTS) {
            return List.copyOf(SESSION_REPORTS);
        }
    }

    /** Returns true when a jar appears to contain Fabric metadata whose mod id is {@code mc_bridge}. */
    public static boolean isSelfJar(Path jarPath) {
        if (jarPath == null || !Files.isRegularFile(jarPath)) {
            return false;
        }
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry entry = jar.getJarEntry("fabric.mod.json");
            if (entry == null) {
                return false;
            }
            try (InputStream in = jar.getInputStream(entry)) {
                Map<String, Object> root = MiniJson.parseObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                return "mc_bridge".equals(MiniJson.asString(root.get("id")));
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Returns true when a jar contains Forge or NeoForge TOML descriptors instead of Fabric metadata. */
    public static boolean isForgeOrNeoForgeJar(Path jarPath) {
        if (jarPath == null || !Files.isRegularFile(jarPath)) {
            return false;
        }
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            if (jar.getJarEntry("fabric.mod.json") != null) {
                return false;
            }
            return jar.getJarEntry("META-INF/neoforge.mods.toml") != null
                    || jar.getJarEntry("META-INF/mods.toml") != null;
        } catch (IOException ignored) {
            return false;
        }
    }
}
