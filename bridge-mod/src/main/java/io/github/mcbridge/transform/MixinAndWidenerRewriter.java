package io.github.mcbridge.transform;

import io.github.mcbridge.metadata.MiniJson;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Remaps Mixin configuration/refmap files and Fabric {@code .accesswidener} / {@code .classtweaker}
 * files against {@link BridgeMappingsRegistry} so target MC 26.3 moves remain consistent.
 */
public final class MixinAndWidenerRewriter {

    private MixinAndWidenerRewriter() {}

    public static String rewriteRefmapJson(String rawJson, BridgeMappingsRegistry registry) {
        Map<String, Object> root = MiniJson.parseObject(rawJson);
        boolean changed = false;

        Object mappingsObj = root.get("mappings");
        if (mappingsObj instanceof Map<?, ?> mappingsMap) {
            Map<String, Object> newMappings = new LinkedHashMap<>();
            for (Map.Entry<?, ?> mixinEntry : mappingsMap.entrySet()) {
                String mixinClass = String.valueOf(mixinEntry.getKey());
                Object targetMapObj = mixinEntry.getValue();
                if (targetMapObj instanceof Map<?, ?> inner) {
                    Map<String, Object> newInner = new LinkedHashMap<>();
                    for (Map.Entry<?, ?> kv : inner.entrySet()) {
                        String key = String.valueOf(kv.getKey());
                        String val = kv.getValue() != null ? String.valueOf(kv.getValue()) : null;
                        String remappedVal = val != null ? remapTargetString(val, registry) : null;
                        if (val != null && !val.equals(remappedVal)) {
                            changed = true;
                        }
                        newInner.put(key, remappedVal);
                    }
                    newMappings.put(mixinClass, newInner);
                } else {
                    newMappings.put(mixinClass, targetMapObj);
                }
            }
            if (changed) {
                root.put("mappings", newMappings);
            }
        }

        Object dataObj = root.get("data");
        if (dataObj instanceof Map<?, ?> dataMap) {
            for (Object nsVal : dataMap.values()) {
                if (nsVal instanceof Map<?, ?> nsMappings) {
                    for (Object mixinVal : nsMappings.values()) {
                        if (mixinVal instanceof Map<?, ?> m) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> mutable = (Map<String, Object>) m;
                            for (Map.Entry<String, Object> e : new ArrayList<>(mutable.entrySet())) {
                                if (e.getValue() instanceof String s) {
                                    String remapped = remapTargetString(s, registry);
                                    if (!s.equals(remapped)) {
                                        mutable.put(e.getKey(), remapped);
                                        changed = true;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        return changed ? MiniJson.stringify(root) : rawJson;
    }

    public static String rewriteAccessWidener(String content, BridgeMappingsRegistry registry) {
        StringBuilder out = new StringBuilder(content.length());
        String[] lines = content.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String rawLine = lines[i];
            boolean hadCr = rawLine.endsWith("\r");
            String line = hadCr ? rawLine.substring(0, rawLine.length() - 1) : rawLine;
            String rewritten = rewriteWidenerLine(line, registry);
            out.append(rewritten);
            if (hadCr) {
                out.append('\r');
            }
            if (i + 1 < lines.length) {
                out.append('\n');
            }
        }
        return out.toString();
    }

    private static String rewriteWidenerLine(String line, BridgeMappingsRegistry registry) {
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("accessWidener") || trimmed.startsWith("classTweaker")) {
            return line;
        }
        String[] parts = trimmed.split("\\s+");
        if (parts.length < 3) {
            return line;
        }
        String kind = parts[1];
        if ("class".equals(kind)) {
            parts[2] = registry.resolveClass(parts[2].replace('.', '/'));
            return String.join("\t", parts);
        }
        if (("method".equals(kind) || "field".equals(kind)) && parts.length >= 5) {
            String owner = parts[2].replace('.', '/');
            String resolvedOwner = registry.resolveClass(owner);
            String memberName = parts[3];
            String desc = remapDescriptor(parts[4], registry);
            if ("method".equals(kind)) {
                memberName = registry.resolveMethodName(owner, memberName, parts[4]);
            } else {
                memberName = registry.resolveField(owner, memberName, parts[4]);
            }
            parts[2] = resolvedOwner;
            parts[3] = memberName;
            parts[4] = desc;
            return String.join("\t", parts);
        }
        return line;
    }

    public static String remapTargetString(String input, BridgeMappingsRegistry registry) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        // Descriptor or Lowner;member:desc form used in Mixin refmaps
        if (input.startsWith("L") && input.contains(";")) {
            int semi = input.indexOf(';');
            String owner = input.substring(1, semi);
            String mappedOwner = registry.resolveClass(owner);
            String rest = input.substring(semi + 1);
            if (rest.isEmpty()) {
                return "L" + mappedOwner + ";";
            }
            int paren = rest.indexOf('(');
            int colon = rest.indexOf(':');
            if (paren >= 0) {
                String mName = rest.substring(0, paren);
                String mDesc = rest.substring(paren);
                String mappedName = registry.resolveMethodName(owner, mName, mDesc);
                return "L" + mappedOwner + ";" + mappedName + remapDescriptor(mDesc, registry);
            }
            if (colon >= 0) {
                String fName = rest.substring(0, colon);
                String fDesc = rest.substring(colon + 1);
                String mappedName = registry.resolveField(owner, fName, fDesc);
                return "L" + mappedOwner + ";" + mappedName + ":" + remapDescriptor(fDesc, registry);
            }
            return "L" + mappedOwner + ";" + rest;
        }
        if (input.contains("(") || input.contains(";")) {
            return remapDescriptor(input, registry);
        }
        String slash = input.replace('.', '/');
        String mapped = registry.resolveClass(slash);
        return input.contains(".") && !input.contains("/") ? mapped.replace('/', '.') : mapped;
    }

    public static String remapDescriptor(String desc, BridgeMappingsRegistry registry) {
        StringBuilder sb = new StringBuilder(desc.length());
        int i = 0;
        while (i < desc.length()) {
            char c = desc.charAt(i);
            if (c == 'L') {
                int semi = desc.indexOf(';', i + 1);
                if (semi > i) {
                    String internal = desc.substring(i + 1, semi);
                    sb.append('L').append(registry.resolveClass(internal)).append(';');
                    i = semi + 1;
                    continue;
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }
}
