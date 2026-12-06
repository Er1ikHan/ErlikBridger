package io.github.mcbridge.metadata;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Minimal dependency-free TOML parser tailored for Forge/NeoForge mods.toml manifests. */
public final class MiniToml {

    private final String src;
    private int pos;

    private MiniToml(String src) {
        this.src = src;
    }

    public static Map<String, Object> parse(String content) {
        String clean = content.startsWith("\uFEFF") ? content.substring(1) : content;
        MiniToml parser = new MiniToml(clean);
        return parser.parseDocument();
    }

    private Map<String, Object> parseDocument() {
        Map<String, Object> root = new LinkedHashMap<>();
        Map<String, Object> currentTable = root;
        while (true) {
            skipWhitespaceAndComments();
            if (pos >= src.length()) {
                return root;
            }
            char c = src.charAt(pos);
            if (c == '[') {
                if (pos + 1 < src.length() && src.charAt(pos + 1) == '[') {
                    pos += 2;
                    List<String> path = readKeyPath();
                    skipInlineWhitespace();
                    expect(']');
                    expect(']');
                    currentTable = ensureArrayTableEntry(root, path);
                } else {
                    pos++;
                    List<String> path = readKeyPath();
                    skipInlineWhitespace();
                    expect(']');
                    currentTable = ensureTable(root, path);
                }
            } else {
                List<String> keyPath = readKeyPath();
                skipInlineWhitespace();
                expect('=');
                skipInlineWhitespace();
                Object value = readValue();
                putDotted(currentTable, keyPath, value);
            }
        }
    }

    private Object readValue() {
        skipInlineWhitespace();
        if (pos >= src.length()) {
            throw new IllegalArgumentException("Expected TOML value at index " + pos);
        }
        char c = src.charAt(pos);
        if (c == '"') {
            if (src.startsWith("\"\"\"", pos)) {
                return readMultilineBasicString();
            }
            return readBasicString();
        }
        if (c == '\'') {
            if (src.startsWith("'''", pos)) {
                return readMultilineLiteralString();
            }
            return readLiteralString();
        }
        if (c == '[') {
            return readArray();
        }
        if (c == '{') {
            return readInlineTable();
        }
        int start = pos;
        while (pos < src.length()) {
            char ch = src.charAt(pos);
            if (ch == '\n' || ch == '\r' || ch == '#' || ch == ',' || ch == ']' || ch == '}') {
                break;
            }
            pos++;
        }
        String token = src.substring(start, pos).trim();
        if ("true".equals(token)) {
            return Boolean.TRUE;
        }
        if ("false".equals(token)) {
            return Boolean.FALSE;
        }
        try {
            String normalized = token.replace("_", "");
            if (normalized.contains(".") || normalized.contains("e") || normalized.contains("E")) {
                return Double.parseDouble(normalized);
            }
            return Long.parseLong(normalized);
        } catch (NumberFormatException ignored) {
            return token;
        }
    }

    private List<Object> readArray() {
        expect('[');
        List<Object> items = new ArrayList<>();
        while (true) {
            skipWhitespaceAndComments();
            if (pos < src.length() && src.charAt(pos) == ']') {
                pos++;
                return items;
            }
            items.add(readValue());
            skipWhitespaceAndComments();
            if (pos < src.length() && src.charAt(pos) == ',') {
                pos++;
            } else if (pos < src.length() && src.charAt(pos) == ']') {
                pos++;
                return items;
            } else if (pos >= src.length()) {
                throw new IllegalArgumentException("Unterminated TOML array");
            }
        }
    }

    private Map<String, Object> readInlineTable() {
        expect('{');
        Map<String, Object> map = new LinkedHashMap<>();
        skipInlineWhitespace();
        if (pos < src.length() && src.charAt(pos) == '}') {
            pos++;
            return map;
        }
        while (pos < src.length()) {
            skipInlineWhitespace();
            List<String> keyPath = readKeyPath();
            skipInlineWhitespace();
            expect('=');
            skipInlineWhitespace();
            Object value = readValue();
            putDotted(map, keyPath, value);
            skipInlineWhitespace();
            if (pos < src.length() && src.charAt(pos) == ',') {
                pos++;
            } else if (pos < src.length() && src.charAt(pos) == '}') {
                pos++;
                return map;
            } else {
                throw new IllegalArgumentException("Unterminated inline table at index " + pos);
            }
        }
        throw new IllegalArgumentException("Unterminated inline table");
    }

    private List<String> readKeyPath() {
        List<String> parts = new ArrayList<>();
        while (true) {
            skipInlineWhitespace();
            if (pos >= src.length()) {
                throw new IllegalArgumentException("Unexpected EOF in TOML key");
            }
            char c = src.charAt(pos);
            String key;
            if (c == '"') {
                key = readBasicString();
            } else if (c == '\'') {
                key = readLiteralString();
            } else {
                int start = pos;
                while (pos < src.length()) {
                    char ch = src.charAt(pos);
                    if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '-') {
                        pos++;
                    } else {
                        break;
                    }
                }
                if (pos == start) {
                    throw new IllegalArgumentException("Empty TOML key at index " + pos);
                }
                key = src.substring(start, pos);
            }
            parts.add(key);
            skipInlineWhitespace();
            if (pos < src.length() && src.charAt(pos) == '.') {
                pos++;
            } else {
                return parts;
            }
        }
    }

    private String readBasicString() {
        expect('"');
        StringBuilder sb = new StringBuilder();
        while (pos < src.length()) {
            char c = src.charAt(pos++);
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\' && pos < src.length()) {
                char esc = src.charAt(pos++);
                switch (esc) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case 'u' -> {
                        if (pos + 4 <= src.length()) {
                            sb.append((char) Integer.parseInt(src.substring(pos, pos + 4), 16));
                            pos += 4;
                        }
                    }
                    default -> sb.append(esc);
                }
            } else {
                sb.append(c);
            }
        }
        throw new IllegalArgumentException("Unterminated TOML basic string");
    }

    private String readLiteralString() {
        expect('\'');
        int start = pos;
        while (pos < src.length()) {
            if (src.charAt(pos) == '\'') {
                String res = src.substring(start, pos);
                pos++;
                return res;
            }
            pos++;
        }
        throw new IllegalArgumentException("Unterminated TOML literal string");
    }

    private String readMultilineBasicString() {
        pos += 3;
        if (pos < src.length() && src.charAt(pos) == '\r') pos++;
        if (pos < src.length() && src.charAt(pos) == '\n') pos++;
        StringBuilder sb = new StringBuilder();
        while (pos < src.length()) {
            if (src.startsWith("\"\"\"", pos)) {
                pos += 3;
                return sb.toString();
            }
            char c = src.charAt(pos++);
            if (c == '\\' && pos < src.length()) {
                char esc = src.charAt(pos++);
                if (esc == '\r' || esc == '\n') {
                    while (pos < src.length() && (src.charAt(pos) == ' ' || src.charAt(pos) == '\t' || src.charAt(pos) == '\r' || src.charAt(pos) == '\n')) {
                        pos++;
                    }
                } else {
                    sb.append(switch (esc) {
                        case 'n' -> '\n';
                        case 'r' -> '\r';
                        case 't' -> '\t';
                        case '"' -> '"';
                        case '\\' -> '\\';
                        default -> esc;
                    });
                }
            } else {
                sb.append(c);
            }
        }
        throw new IllegalArgumentException("Unterminated multiline TOML string");
    }

    private String readMultilineLiteralString() {
        pos += 3;
        if (pos < src.length() && src.charAt(pos) == '\r') pos++;
        if (pos < src.length() && src.charAt(pos) == '\n') pos++;
        int start = pos;
        while (pos < src.length()) {
            if (src.startsWith("'''", pos)) {
                String res = src.substring(start, pos);
                pos += 3;
                return res;
            }
            pos++;
        }
        throw new IllegalArgumentException("Unterminated multiline TOML literal string");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> ensureTable(Map<String, Object> root, List<String> path) {
        Map<String, Object> cur = root;
        for (String key : path) {
            Object existing = cur.get(key);
            if (existing instanceof List<?> list && !list.isEmpty()) {
                cur = (Map<String, Object>) list.getLast();
            } else if (existing instanceof Map<?, ?> map) {
                cur = (Map<String, Object>) map;
            } else {
                Map<String, Object> next = new LinkedHashMap<>();
                cur.put(key, next);
                cur = next;
            }
        }
        return cur;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> ensureArrayTableEntry(Map<String, Object> root, List<String> path) {
        Map<String, Object> parent = root;
        for (int i = 0; i < path.size() - 1; i++) {
            parent = ensureTable(parent, List.of(path.get(i)));
        }
        String last = path.getLast();
        List<Map<String, Object>> arr = (List<Map<String, Object>>) parent.computeIfAbsent(last, _ -> new ArrayList<>());
        Map<String, Object> entry = new LinkedHashMap<>();
        arr.add(entry);
        return entry;
    }

    @SuppressWarnings("unchecked")
    private static void putDotted(Map<String, Object> target, List<String> path, Object value) {
        Map<String, Object> cur = target;
        for (int i = 0; i < path.size() - 1; i++) {
            cur = (Map<String, Object>) cur.computeIfAbsent(path.get(i), _ -> new LinkedHashMap<>());
        }
        cur.put(path.getLast(), value);
    }

    private void skipWhitespaceAndComments() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                pos++;
            } else if (c == '#') {
                while (pos < src.length() && src.charAt(pos) != '\n') {
                    pos++;
                }
            } else {
                break;
            }
        }
    }

    private void skipInlineWhitespace() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == ' ' || c == '\t') {
                pos++;
            } else {
                break;
            }
        }
    }

    private void expect(char expected) {
        if (pos >= src.length() || src.charAt(pos) != expected) {
            throw new IllegalArgumentException("Expected '" + expected + "' at index " + pos);
        }
        pos++;
    }
}
