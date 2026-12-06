package io.github.mcbridge.transform;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Lightweight Tiny v2 mapping loader used to translate legacy {@code intermediary} names
 * (1.20.x–1.21.11) to target Mojang names when a mapping file is available under
 * {@code config/mc-bridge/mappings/*.tiny} or bundled on classpath.
 */
public final class TinyMappingTable {

    public record MemberKey(String owner, String name, String desc) {}
    public record MappedMember(String name, String desc) {}

    private static final TinyMappingTable EMPTY = new TinyMappingTable(Map.of(), Map.of(), Map.of());

    private final Map<String, String> classes;
    private final Map<MemberKey, MappedMember> methods;
    private final Map<MemberKey, String> fields;
    private final Map<MemberKey, MappedMember> methodsByNameDesc;
    private final Map<MemberKey, String> fieldsByNameDesc;
    private final Map<String, String> uniqueMethodsByName;
    private final Map<String, String> uniqueFieldsByName;

    public TinyMappingTable(
            Map<String, String> classes,
            Map<MemberKey, MappedMember> methods,
            Map<MemberKey, String> fields
    ) {
        this.classes = Collections.unmodifiableMap(classes);
        this.methods = Collections.unmodifiableMap(methods);
        this.fields = Collections.unmodifiableMap(fields);

        Map<MemberKey, MappedMember> mByNd = new HashMap<>(methods.size());
        Map<String, String> mByName = new HashMap<>(methods.size());
        for (Map.Entry<MemberKey, MappedMember> e : methods.entrySet()) {
            MemberKey k = e.getKey();
            mByNd.putIfAbsent(new MemberKey("", k.name(), k.desc()), e.getValue());
            String mapped = e.getValue().name();
            mByName.merge(k.name(), mapped, (a, b) -> a.equals(b) ? a : "");
        }
        mByName.values().removeIf(String::isEmpty);

        Map<MemberKey, String> fByNd = new HashMap<>(fields.size());
        Map<String, String> fByName = new HashMap<>(fields.size());
        for (Map.Entry<MemberKey, String> e : fields.entrySet()) {
            MemberKey k = e.getKey();
            fByNd.putIfAbsent(new MemberKey("", k.name(), k.desc()), e.getValue());
            fByName.merge(k.name(), e.getValue(), (a, b) -> a.equals(b) ? a : "");
        }
        fByName.values().removeIf(String::isEmpty);

        this.methodsByNameDesc = Collections.unmodifiableMap(mByNd);
        this.fieldsByNameDesc = Collections.unmodifiableMap(fByNd);
        this.uniqueMethodsByName = Collections.unmodifiableMap(mByName);
        this.uniqueFieldsByName = Collections.unmodifiableMap(fByName);
    }

    public static TinyMappingTable empty() {
        return EMPTY;
    }

    public static TinyMappingTable loadFromFile(Path path, String fromNamespace, String toNamespace) throws IOException {
        if (path == null || !Files.isRegularFile(path)) {
            return EMPTY;
        }
        try (InputStream raw = Files.newInputStream(path);
             InputStream in = path.getFileName().toString().endsWith(".gz") ? new GZIPInputStream(raw) : raw) {
            return load(in, fromNamespace, toNamespace);
        }
    }

    public static TinyMappingTable loadFromResource(String resourcePath, String fromNamespace, String toNamespace) throws IOException {
        if (resourcePath == null) {
            return EMPTY;
        }
        try (InputStream raw = TinyMappingTable.class.getResourceAsStream(resourcePath)) {
            if (raw == null) {
                return EMPTY;
            }
            InputStream in = resourcePath.endsWith(".gz")
                    ? new GZIPInputStream(new BufferedInputStream(raw))
                    : new BufferedInputStream(raw);
            return load(in, fromNamespace, toNamespace);
        }
    }

    public static TinyMappingTable load(InputStream stream, String fromNamespace, String toNamespace) throws IOException {
        Map<String, String> classes = new HashMap<>();
        Map<MemberKey, MappedMember> methods = new HashMap<>();
        Map<MemberKey, String> fields = new HashMap<>();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (header == null || !header.startsWith("tiny\t2\t")) {
                return EMPTY;
            }
            String[] cols = header.split("\t");
            int fromIdx = -1;
            int toIdx = -1;
            for (int i = 3; i < cols.length; i++) {
                if (cols[i].equals(fromNamespace)) {
                    fromIdx = i - 3;
                }
                if (cols[i].equals(toNamespace)) {
                    toIdx = i - 3;
                }
            }
            if (fromIdx < 0 || toIdx < 0) {
                return EMPTY;
            }

            String currentFromClass = null;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                if (line.startsWith("c\t")) {
                    String[] parts = line.split("\t", -1);
                    if (parts.length > 1 + Math.max(fromIdx, toIdx)) {
                        String fromName = parts[1 + fromIdx];
                        String toName = parts[1 + toIdx];
                        currentFromClass = fromName;
                        if (!fromName.isEmpty() && !toName.isEmpty() && !fromName.equals(toName)) {
                            classes.put(fromName, toName);
                        }
                    }
                } else if (currentFromClass != null && line.startsWith("\tm\t")) {
                    String[] parts = line.split("\t", -1);
                    if (parts.length > 3 + Math.max(fromIdx, toIdx)) {
                        String desc = parts[2];
                        String fromName = parts[3 + fromIdx];
                        String toName = parts[3 + toIdx];
                        if (!fromName.isEmpty() && !toName.isEmpty() && !fromName.equals(toName)) {
                            methods.put(new MemberKey(currentFromClass, fromName, desc), new MappedMember(toName, null));
                        }
                    }
                } else if (currentFromClass != null && line.startsWith("\tf\t")) {
                    String[] parts = line.split("\t", -1);
                    if (parts.length > 3 + Math.max(fromIdx, toIdx)) {
                        String fromName = parts[3 + fromIdx];
                        String toName = parts[3 + toIdx];
                        if (!fromName.isEmpty() && !toName.isEmpty() && !fromName.equals(toName)) {
                            fields.put(new MemberKey(currentFromClass, fromName, parts[2]), toName);
                        }
                    }
                }
            }
        }
        return new TinyMappingTable(classes, methods, fields);
    }

    public boolean isEmpty() {
        return classes.isEmpty() && methods.isEmpty() && fields.isEmpty();
    }

    public Map<String, String> classes() {
        return classes;
    }

    public Map<MemberKey, MappedMember> methods() {
        return methods;
    }

    public Map<MemberKey, String> fields() {
        return fields;
    }

    /** Resolves exact member first, then falls back to unique intermediary name/descriptor for subclass overrides and calls. */
    public String resolveMethodName(String owner, String name, String desc) {
        MappedMember exact = methods.get(new MemberKey(owner, name, desc));
        if (exact != null) {
            return exact.name();
        }
        if (isIntermediaryMember(name)) {
            MappedMember byNd = methodsByNameDesc.get(new MemberKey("", name, desc));
            if (byNd != null) {
                return byNd.name();
            }
            String unique = uniqueMethodsByName.get(name);
            if (unique != null) {
                return unique;
            }
        }
        return null;
    }

    /** Resolves exact field first, then falls back to unique intermediary name/descriptor for inherited field accesses. */
    public String resolveFieldName(String owner, String name, String desc) {
        String exact = fields.get(new MemberKey(owner, name, desc));
        if (exact != null) {
            return exact;
        }
        if (isIntermediaryMember(name)) {
            String byNd = fieldsByNameDesc.get(new MemberKey("", name, desc));
            if (byNd != null) {
                return byNd;
            }
            return uniqueFieldsByName.get(name);
        }
        return null;
    }

    private static boolean isIntermediaryMember(String name) {
        if (name == null) {
            return false;
        }
        return name.startsWith("method_")
                || name.startsWith("field_")
                || name.startsWith("comp_")
                || ((name.startsWith("m_") || name.startsWith("f_")) && name.endsWith("_"));
    }
}
