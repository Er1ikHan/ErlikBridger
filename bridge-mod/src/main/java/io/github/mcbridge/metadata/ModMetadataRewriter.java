package io.github.mcbridge.metadata;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses and rewrites mod metadata ({@code fabric.mod.json}, {@code META-INF/neoforge.mods.toml},
 * {@code META-INF/mods.toml}) so lower-version Fabric and Forge/NeoForge mods pass Fabric 26.3
 * dependency resolution while preserving original source metadata for diagnostics.
 */
public final class ModMetadataRewriter {

    public enum LoaderFlavor {
        FABRIC,
        NEOFORGE,
        FORGE,
        UNKNOWN
    }

    public record ForgeModEntry(String modId, String className) {}

    public record EventBusSubscriberEntry(String modId, String className, String bus, String side) {}

    public record RewriteResult(
            LoaderFlavor flavor,
            String modId,
            String version,
            String detectedMcVersion,
            boolean needsTransform,
            String fabricModJson,
            List<String> warnings
    ) {}

    private static final String TARGET_MC_VERSION = "26.3";
    private static final Pattern VERSION_TOKEN = Pattern.compile("(\\d+(?:\\.\\d+){1,2})");
    private static final Set<String> FORGE_BUILTIN_IDS = Set.of(
            "minecraft", "forge", "neoforge", "java", "fml", "lowcodefml", "kotlinforforge"
    );

    private ModMetadataRewriter() {}

    public static RewriteResult inspectAndRewriteFabric(String rawJson, String sha256) {
        return inspectAndRewriteFabric(rawJson, sha256, null);
    }

    public static RewriteResult inspectAndRewriteFabric(String rawJson, String sha256, Set<String> availableEntries) {
        Map<String, Object> root = MiniJson.parseObject(rawJson);
        String modId = MiniJson.asString(root.get("id"));
        String version = nonBlankOr(MiniJson.asString(root.get("version")), "0.0.0-bridged");
        if (modId == null || modId.isBlank()) {
            throw new IllegalArgumentException("fabric.mod.json missing 'id'");
        }

        List<String> warnings = new ArrayList<>();
        Map<String, Object> depends = MiniJson.asObject(root.get("depends"));
        String rawMcConstraint = depends != null ? constraintSummary(depends.get("minecraft")) : "*";

        boolean compatibleNative = isNative263Constraint(rawMcConstraint);
        if ("mc_bridge".equals(modId)) {
            return new RewriteResult(LoaderFlavor.FABRIC, modId, version, rawMcConstraint, false, rawJson, warnings);
        }

        boolean needsTransform = !compatibleNative;
        if (!needsTransform) {
            return new RewriteResult(LoaderFlavor.FABRIC, modId, version, rawMcConstraint, false, rawJson, warnings);
        }

        Map<String, Object> rewritten = new LinkedHashMap<>(root);
        Map<String, Object> newDepends = depends != null ? new LinkedHashMap<>(depends) : new LinkedHashMap<>();

        if (newDepends.containsKey("fabric") && !newDepends.containsKey("fabric-api")) {
            newDepends.remove("fabric");
            newDepends.put("fabric-api", "*");
            warnings.add("Migrated legacy 'fabric' dependency id to 'fabric-api'");
        }

        newDepends.put("minecraft", ">=26.0");

        for (Map.Entry<String, Object> entry : new ArrayList<>(newDepends.entrySet())) {
            String key = entry.getKey();
            if ("minecraft".equals(key)) {
                continue;
            }
            if ("java".equals(key)) {
                String relaxedJava = relaxJavaConstraint(entry.getValue());
                if (!relaxedJava.equals(constraintSummary(entry.getValue()))) {
                    newDepends.put(key, relaxedJava);
                }
                continue;
            }
            if ("fabricloader".equals(key)) {
                newDepends.put(key, ">=0.16.0");
            } else if ("fabric-api".equals(key) || key.startsWith("fabric-")) {
                newDepends.put(key, "*");
            } else if (!key.equals("mc_bridge")) {
                String relaxed = relaxUpperBounds(constraintSummary(entry.getValue()));
                if (!relaxed.equals(constraintSummary(entry.getValue()))) {
                    newDepends.put(key, relaxed);
                }
            }
        }
        rewritten.put("depends", newDepends);

        Object breaksObj = rewritten.get("breaks");
        if (breaksObj instanceof Map<?, ?> breaksMap) {
            Map<String, Object> newBreaks = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : breaksMap.entrySet()) {
                String k = String.valueOf(e.getKey());
                if (!"minecraft".equals(k) && !"java".equals(k) && !"fabricloader".equals(k)) {
                    newBreaks.put(k, e.getValue());
                }
            }
            if (newBreaks.isEmpty()) {
                rewritten.remove("breaks");
            } else {
                rewritten.put("breaks", newBreaks);
            }
        }

        filterMissingMixinEntries(rewritten, availableEntries, warnings);
        attachBridgeCustomMetadata(rewritten, "fabric", rawMcConstraint, sha256);
        return new RewriteResult(
                LoaderFlavor.FABRIC,
                modId,
                version,
                rawMcConstraint,
                true,
                MiniJson.stringify(rewritten),
                warnings
        );
    }

    public static RewriteResult synthesizeFromToml(
            LoaderFlavor flavor,
            String tomlContent,
            Manifest manifest,
            List<ForgeModEntry> modEntries,
            String sha256
    ) {
        return synthesizeFromToml(flavor, tomlContent, manifest, modEntries, List.of(), sha256, null);
    }

    public static RewriteResult synthesizeFromToml(
            LoaderFlavor flavor,
            String tomlContent,
            Manifest manifest,
            List<ForgeModEntry> modEntries,
            String sha256,
            Set<String> availableEntries
    ) {
        return synthesizeFromToml(flavor, tomlContent, manifest, modEntries, List.of(), sha256, availableEntries);
    }

    @SuppressWarnings("unchecked")
    public static RewriteResult synthesizeFromToml(
            LoaderFlavor flavor,
            String tomlContent,
            Manifest manifest,
            List<ForgeModEntry> modEntries,
            List<EventBusSubscriberEntry> subscribers,
            String sha256,
            Set<String> availableEntries
    ) {
        Map<String, Object> doc = MiniToml.parse(tomlContent);
        Object modsRaw = doc.get("mods");
        if (!(modsRaw instanceof List<?> modsList) || modsList.isEmpty() || !(modsList.getFirst() instanceof Map<?, ?> firstMod)) {
            throw new IllegalArgumentException("mods.toml missing [[mods]] entry");
        }

        String rawModId = MiniJson.asString(firstMod.get("modId"));
        if (rawModId == null || rawModId.isBlank()) {
            throw new IllegalArgumentException("mods.toml [[mods]] entry missing modId");
        }
        String fabricId = sanitizeFabricId(rawModId);
        String rawVersion = nonBlankOr(MiniJson.asString(firstMod.get("version")), "0.0.0-bridged");
        String version = resolveManifestPlaceholders(rawVersion, manifest);
        String displayName = nonBlankOr(MiniJson.asString(firstMod.get("displayName")), fabricId);
        String description = nonBlankOr(MiniJson.asString(firstMod.get("description")), "");
        String authors = MiniJson.asString(firstMod.get("authors"));
        String logoFile = MiniJson.asString(firstMod.get("logoFile"));
        String license = nonBlankOr(MiniJson.asString(doc.get("license")), "All Rights Reserved");

        List<String> warnings = new ArrayList<>();
        String detectedMc = "unknown";

        Map<String, Object> fabric = new LinkedHashMap<>();
        fabric.put("schemaVersion", 1);
        fabric.put("id", fabricId);
        fabric.put("version", version);
        fabric.put("name", displayName);
        if (!description.isBlank()) {
            fabric.put("description", description.strip());
        }
        if (authors != null && !authors.isBlank()) {
            List<String> authorList = new ArrayList<>();
            for (String part : authors.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    authorList.add(trimmed);
                }
            }
            if (!authorList.isEmpty()) {
                fabric.put("authors", authorList);
            }
        }
        fabric.put("license", license);
        fabric.put("environment", "*");
        if (logoFile != null && !logoFile.isBlank()) {
            fabric.put("icon", logoFile);
        }

        Map<String, Object> depends = new LinkedHashMap<>();
        depends.put("fabricloader", ">=0.20.0");
        depends.put("minecraft", ">=26.0");
        depends.put("mc_bridge", "*");

        Map<String, Object> suggests = new LinkedHashMap<>();

        Object depsSection = doc.get("dependencies");
        if (depsSection instanceof Map<?, ?> depMap) {
            List<?> depList = findDepsList(depMap, rawModId);
            if (depList != null) {
                for (Object item : depList) {
                    if (!(item instanceof Map<?, ?> dep)) {
                        continue;
                    }
                    String depId = MiniJson.asString(dep.get("modId"));
                    if (depId == null || depId.isBlank()) {
                        continue;
                    }
                    String range = MiniJson.asString(dep.get("versionRange"));
                    if ("minecraft".equals(depId) && range != null) {
                        detectedMc = range;
                        continue;
                    }
                    if (FORGE_BUILTIN_IDS.contains(depId.toLowerCase(Locale.ROOT))) {
                        continue;
                    }
                    String typeStr = MiniJson.asString(dep.get("type"));
                    boolean required = typeStr != null
                            ? "required".equalsIgnoreCase(typeStr)
                            : Boolean.TRUE.equals(dep.get("mandatory"));
                    String targetId = sanitizeFabricId(depId);
                    if (required) {
                        depends.put(targetId, "*");
                        if ("vampirism".equals(targetId)) {
                            depends.put("factionapi", "*");
                        }
                    } else {
                        suggests.put(targetId, "*");
                    }
                }
            }
        }

        fabric.put("depends", depends);
        if (!suggests.isEmpty()) {
            fabric.put("suggests", suggests);
        }

        List<String> mixins = extractMixinConfigs(doc, manifest);
        if (availableEntries != null && !mixins.isEmpty()) {
            List<String> present = new ArrayList<>();
            for (String cfg : mixins) {
                if (availableEntries.contains(cfg)) {
                    present.add(cfg);
                } else {
                    warnings.add("Skipped missing mixin config: " + cfg);
                }
            }
            mixins = present;
        }
        if (!mixins.isEmpty()) {
            fabric.put("mixins", mixins);
        }

        List<Object> mainEntrypoints = new ArrayList<>();
        if (modEntries != null) {
            for (ForgeModEntry entry : modEntries) {
                if (entry.modId() == null || entry.modId().equalsIgnoreCase(rawModId)) {
                    Map<String, Object> adapterEntry = new LinkedHashMap<>();
                    adapterEntry.put("adapter", "mcbridge");
                    adapterEntry.put("value", "forge-init:" + entry.className());
                    mainEntrypoints.add(adapterEntry);
                }
            }
        }
        if (mainEntrypoints.isEmpty()) {
            warnings.add("No @Mod entry class found via bytecode scan; loaded resources/mixins only");
        } else {
            Map<String, Object> entrypoints = new LinkedHashMap<>();
            entrypoints.put("main", mainEntrypoints);
            fabric.put("entrypoints", entrypoints);
        }

        attachBridgeCustomMetadata(fabric, flavor.name().toLowerCase(Locale.ROOT), detectedMc, sha256, rawModId, subscribers);

        return new RewriteResult(
                flavor,
                fabricId,
                version,
                detectedMc,
                true,
                MiniJson.stringify(fabric),
                warnings
        );
    }

    private static void attachBridgeCustomMetadata(
            Map<String, Object> fabric,
            String sourceLoader,
            String detectedMc,
            String sha256
    ) {
        attachBridgeCustomMetadata(fabric, sourceLoader, detectedMc, sha256, null, List.of());
    }

    @SuppressWarnings("unchecked")
    private static void attachBridgeCustomMetadata(
            Map<String, Object> fabric,
            String sourceLoader,
            String detectedMc,
            String sha256,
            String rawModId,
            List<EventBusSubscriberEntry> subscribers
    ) {
        Map<String, Object> existingCustom = MiniJson.asObject(fabric.get("custom"));
        Map<String, Object> custom = existingCustom != null ? new LinkedHashMap<>(existingCustom) : new LinkedHashMap<>();
        Map<String, Object> bridgeInfo = new LinkedHashMap<>();
        bridgeInfo.put("bridged", true);
        bridgeInfo.put("targetMinecraft", TARGET_MC_VERSION);
        bridgeInfo.put("sourceLoader", sourceLoader);
        bridgeInfo.put("sourceMinecraft", detectedMc);
        if (sha256 != null) {
            bridgeInfo.put("sourceSha256", sha256);
        }
        if (subscribers != null && !subscribers.isEmpty()) {
            List<Map<String, Object>> matchingSubs = new ArrayList<>();
            for (EventBusSubscriberEntry sub : subscribers) {
                if (sub.modId() == null || sub.modId().isBlank()
                        || rawModId == null || sub.modId().equalsIgnoreCase(rawModId)) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("class", sub.className());
                    m.put("bus", sub.bus());
                    m.put("side", sub.side());
                    matchingSubs.add(m);
                }
            }
            if (!matchingSubs.isEmpty()) {
                bridgeInfo.put("eventBusSubscribers", matchingSubs);
            }
        }
        custom.put("mc_bridge", bridgeInfo);
        fabric.put("custom", custom);
    }

    private static List<String> extractMixinConfigs(Map<String, Object> doc, Manifest manifest) {
        List<String> configs = new ArrayList<>();
        Object mixinsRaw = doc.get("mixins");
        if (mixinsRaw instanceof List<?> list) {
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> map) {
                    String cfg = MiniJson.asString(map.get("config"));
                    if (cfg != null && !cfg.isBlank() && !configs.contains(cfg)) {
                        configs.add(cfg);
                    }
                }
            }
        }
        if (manifest != null) {
            Attributes attrs = manifest.getMainAttributes();
            String attr = attrs.getValue("MixinConfigs");
            if (attr != null && !attr.isBlank()) {
                for (String part : attr.split(",")) {
                    String cfg = part.trim();
                    if (!cfg.isEmpty() && !configs.contains(cfg)) {
                        configs.add(cfg);
                    }
                }
            }
        }
        return configs;
    }

    private static void filterMissingMixinEntries(Map<String, Object> fabric, Set<String> availableEntries, List<String> warnings) {
        if (availableEntries == null) {
            return;
        }
        Object rawMixins = fabric.get("mixins");
        if (!(rawMixins instanceof List<?> list) || list.isEmpty()) {
            return;
        }
        List<Object> kept = new ArrayList<>();
        for (Object item : list) {
            String cfg = null;
            if (item instanceof String s) {
                cfg = s;
            } else if (item instanceof Map<?, ?> m) {
                cfg = MiniJson.asString(m.get("config"));
            }
            if (cfg != null && !cfg.isBlank() && availableEntries.contains(cfg)) {
                kept.add(item);
            } else if (cfg != null && !cfg.isBlank()) {
                warnings.add("Skipped missing mixin config: " + cfg);
            }
        }
        if (kept.isEmpty()) {
            fabric.remove("mixins");
        } else {
            fabric.put("mixins", kept);
        }
    }

    static boolean isNative263Constraint(String constraint) {
        if (constraint == null || constraint.isBlank() || "*".equals(constraint.trim())) {
            return true;
        }
        String c = constraint.trim();
        if (c.contains("26.3")) {
            return !c.contains("<26.3");
        }
        return false;
    }

    static String relaxJavaConstraint(Object value) {
        if (value instanceof List<?>) {
            return ">=8";
        }
        String raw = constraintSummary(value).trim();
        if (raw.isEmpty() || "*".equals(raw) || raw.startsWith(">=")) {
            if (!raw.contains("<") && !raw.contains(" ")) {
                return raw.isEmpty() ? ">=8" : raw;
            }
            return ">=8";
        }
        return ">=8";
    }

    private static List<?> findDepsList(Map<?, ?> depMap, String rawModId) {
        Object direct = depMap.get(rawModId);
        if (direct instanceof List<?> list) {
            return list;
        }
        for (Map.Entry<?, ?> entry : depMap.entrySet()) {
            if (entry.getKey() != null
                    && String.valueOf(entry.getKey()).equalsIgnoreCase(rawModId)
                    && entry.getValue() instanceof List<?> list) {
                return list;
            }
        }
        return null;
    }

    static String relaxUpperBounds(String constraint) {
        if (constraint == null || constraint.isBlank()) {
            return "*";
        }
        if (constraint.contains("<")) {
            return "*";
        }
        return constraint;
    }

    static String sanitizeFabricId(String rawId) {
        String lower = rawId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        if (lower.isEmpty() || !Character.isLetter(lower.charAt(0))) {
            lower = "m_" + lower;
        }
        return lower.length() > 64 ? lower.substring(0, 64) : lower;
    }

    private static String resolveManifestPlaceholders(String rawVersion, Manifest manifest) {
        if (!rawVersion.contains("${file.jarVersion}")) {
            return rawVersion;
        }
        String impl = manifest != null ? manifest.getMainAttributes().getValue("Implementation-Version") : null;
        return rawVersion.replace("${file.jarVersion}", nonBlankOr(impl, "0.0.0-bridged"));
    }

    private static String constraintSummary(Object value) {
        if (value == null) {
            return "*";
        }
        if (value instanceof String s) {
            return s;
        }
        if (value instanceof List<?> list) {
            List<String> parts = new ArrayList<>();
            for (Object item : list) {
                if (item != null) {
                    parts.add(String.valueOf(item));
                }
            }
            return String.join(" || ", parts);
        }
        return String.valueOf(value);
    }

    private static String nonBlankOr(String candidate, String fallback) {
        return candidate != null && !candidate.isBlank() ? candidate : fallback;
    }

    public static String extractPrimaryVersion(String constraint) {
        if (constraint == null) {
            return "unknown";
        }
        Matcher m = VERSION_TOKEN.matcher(constraint);
        return m.find() ? m.group(1) : constraint;
    }
}
