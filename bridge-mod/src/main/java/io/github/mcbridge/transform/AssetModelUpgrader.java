package io.github.mcbridge.transform;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Upgrades Forge/NeoForge/legacy client model JSON assets (e.g. {@code neoforge:separate_transforms},
 * {@code forge:item_layers}, {@code neoforge:composite}, {@code item/template_spawn_egg},
 * {@code neoforge_data} texture wrappers) and synthesizes missing MC 26.3 {@code assets/<ns>/items/*.json}
 * item model definitions.
 */
public final class AssetModelUpgrader {

    private static final Gson STRICT_GSON = new GsonBuilder()
            .setStrictness(Strictness.STRICT)
            .disableHtmlEscaping()
            .create();

    private static final Pattern MODEL_PATH_PATTERN = Pattern.compile("^assets/([^/]+)/models/(.+)\\.json$");
    private static final Pattern BLOCKSTATE_PATH_PATTERN = Pattern.compile("^assets/([^/]+)/blockstates/(.+)\\.json$");
    private static final Pattern ITEM_DEF_PATH_PATTERN = Pattern.compile("^assets/([^/]+)/items/(.+)\\.json$");
    private static final Pattern ATLAS_PATH_PATTERN = Pattern.compile("^assets/([^/]+)/atlases/(.+)\\.json$");
    private static final Pattern LANG_PATH_PATTERN = Pattern.compile("^assets/([^/]+)/lang/(.+)\\.json$");
    private static final Pattern BLOCK_MODEL_PATH_PATTERN = Pattern.compile("^assets/([^/]+)/models/block/(.+)\\.json$");
    private static final Pattern ITEM_MODEL_PATH_PATTERN = Pattern.compile("^assets/([^/]+)/models/item/(.+)\\.json$");
    private static final Pattern TOP_LEVEL_ITEM_MODEL_PATTERN = Pattern.compile("^assets/([^/]+)/models/item/([^/]+)\\.json$");

    private static final Set<String> VALID_DISPLAY_CONTEXTS = Set.of(
            "none",
            "thirdperson_lefthand",
            "thirdperson_righthand",
            "firstperson_lefthand",
            "firstperson_righthand",
            "head",
            "gui",
            "ground",
            "fixed"
    );

    private AssetModelUpgrader() {}

    public static boolean isModelAssetJson(String path) {
        return path != null && MODEL_PATH_PATTERN.matcher(path).matches();
    }

    public static boolean isBlockstateAssetJson(String path) {
        return path != null && BLOCKSTATE_PATH_PATTERN.matcher(path).matches();
    }

    public static boolean isItemAssetJson(String path) {
        return path != null && ITEM_DEF_PATH_PATTERN.matcher(path).matches();
    }

    public static boolean isAtlasAssetJson(String path) {
        return path != null && ATLAS_PATH_PATTERN.matcher(path).matches();
    }

    public static boolean isLangAssetJson(String path) {
        return path != null && LANG_PATH_PATTERN.matcher(path).matches();
    }

    /**
     * Normalizes language JSON files (stripping UTF-8 BOM, fixing missing commas/control characters)
     * and mirrors {@code block.<ns>.<name>} <-> {@code item.<ns>.<name>} translation keys so MC 26.3
     * {@code BlockItem} and {@code Item} description IDs always resolve in all languages.
     */
    public static byte[] upgradeLangJson(String path, byte[] rawBytes, Map<String, byte[]> allEntries) {
        if (!isLangAssetJson(path) || rawBytes == null || rawBytes.length == 0) {
            return rawBytes;
        }
        String text = new String(rawBytes, StandardCharsets.UTF_8);
        boolean hadBomOrSyntaxFix = false;
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
            hadBomOrSyntaxFix = true;
        }
        JsonObject root = parseStrictObject(text);
        if (root == null) {
            String repaired = repairLangJsonSyntax(text);
            if (!repaired.equals(text)) {
                text = repaired;
                hadBomOrSyntaxFix = true;
            }
            root = parseLenientString(text);
        }
        if (root == null) {
            return rawBytes;
        }
        boolean changed = hadBomOrSyntaxFix;
        Map<String, String> additions = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : root.entrySet()) {
            String key = e.getKey();
            if (!e.getValue().isJsonPrimitive()) {
                continue;
            }
            String val = e.getValue().getAsString();
            if (val != null && hasRawControlChars(val)) {
                e.setValue(new JsonPrimitive( cleanControlChars(val)));
                val = e.getValue().getAsString();
                changed = true;
            }
            if (key.startsWith("block.")) {
                String itemKey = "item." + key.substring("block.".length());
                if (!root.has(itemKey) && !additions.containsKey(itemKey)) {
                    additions.put(itemKey, val);
                }
            } else if (key.startsWith("item.")) {
                String blockKey = "block." + key.substring("item.".length());
                if (!root.has(blockKey) && !additions.containsKey(blockKey)) {
                    additions.put(blockKey, val);
                }
            }
        }
        for (Map.Entry<String, String> add : additions.entrySet()) {
            root.addProperty(add.getKey(), add.getValue());
            changed = true;
        }
        if (allEntries != null) {
            Matcher lm = LANG_PATH_PATTERN.matcher(path);
            if (lm.matches()) {
                String ns = lm.group(1);
                for (String entryPath : allEntries.keySet()) {
                    Matcher im = TOP_LEVEL_ITEM_MODEL_PATTERN.matcher(entryPath);
                    if (!im.matches() || !ns.equals(im.group(1))) {
                        continue;
                    }
                    String itemName = im.group(2);
                    if (itemName.contains(".")) {
                        continue;
                    }
                    String itemKey = "item." + ns + "." + itemName;
                    String blockKey = "block." + ns + "." + itemName;
                    if (!root.has(itemKey) && !root.has(blockKey)) {
                        String entityKey = "entity." + ns + "." + itemName;
                        String label = root.has(entityKey) && root.get(entityKey).isJsonPrimitive()
                                ? root.get(entityKey).getAsString()
                                : humanizeIdentifier(itemName);
                        root.addProperty(itemKey, label);
                        changed = true;
                    }
                }
            }
        }
        return changed ? STRICT_GSON.toJson(root).getBytes(StandardCharsets.UTF_8) : rawBytes;
    }

    private static boolean hasRawControlChars(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 && c != '\n' && c != '\t') {
                return true;
            }
        }
        return false;
    }

    private static String cleanControlChars(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\r') {
                continue;
            }
            sb.append(c < 0x20 && c != '\n' && c != '\t' ? ' ' : c);
        }
        return sb.toString();
    }

    private static String humanizeIdentifier(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String[] parts = raw.split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) {
                sb.append(p.substring(1));
            }
        }
        return sb.toString();
    }

    /** Strips unsupported custom display_context cases (e.g. {@code twilightforest:jarred}) from 26.3 item definitions. */
    public static byte[] upgradeItemAssetJson(String path, byte[] rawBytes) {
        if (!isItemAssetJson(path) || rawBytes == null || rawBytes.length == 0) {
            return rawBytes;
        }
        JsonObject root = parseLenientObject(rawBytes);
        if (root == null) {
            return rawBytes;
        }
        if (sanitizeSelectDisplayContexts(root)) {
            return STRICT_GSON.toJson(root).getBytes(StandardCharsets.UTF_8);
        }
        return rawBytes;
    }

    private static boolean sanitizeSelectDisplayContexts(JsonElement node) {
        if (node == null) {
            return false;
        }
        boolean changed = false;
        if (node.isJsonObject()) {
            JsonObject obj = node.getAsJsonObject();
            String type = getString(obj, "type");
            String prop = getString(obj, "property");
            if (("minecraft:select".equals(type) || "select".equals(type))
                    && ("minecraft:display_context".equals(prop) || "display_context".equals(prop))
                    && obj.has("cases") && obj.get("cases").isJsonArray()) {
                JsonArray cases = obj.getAsJsonArray("cases");
                for (int i = cases.size() - 1; i >= 0; i--) {
                    JsonElement caseEl = cases.get(i);
                    if (!caseEl.isJsonObject()) {
                        continue;
                    }
                    JsonObject caseObj = caseEl.getAsJsonObject();
                    JsonElement whenEl = caseObj.get("when");
                    if (whenEl == null) {
                        continue;
                    }
                    if (whenEl.isJsonPrimitive() && whenEl.getAsJsonPrimitive().isString()) {
                        if (!VALID_DISPLAY_CONTEXTS.contains(whenEl.getAsString())) {
                            cases.remove(i);
                            changed = true;
                        }
                    } else if (whenEl.isJsonArray()) {
                        JsonArray arr = whenEl.getAsJsonArray();
                        for (int j = arr.size() - 1; j >= 0; j--) {
                            JsonElement w = arr.get(j);
                            if (w.isJsonPrimitive() && w.getAsJsonPrimitive().isString()
                                    && !VALID_DISPLAY_CONTEXTS.contains(w.getAsString())) {
                                arr.remove(j);
                                changed = true;
                            }
                        }
                        if (arr.isEmpty()) {
                            cases.remove(i);
                            changed = true;
                        }
                    }
                }
            }
            for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                changed |= sanitizeSelectDisplayContexts(e.getValue());
            }
        } else if (node.isJsonArray()) {
            for (JsonElement el : node.getAsJsonArray()) {
                changed |= sanitizeSelectDisplayContexts(el);
            }
        }
        return changed;
    }

    /** Upgrades legacy armor-trim paletted permutations in atlas JSONs for MC 26.3 ({@code minecraft:trim_base}). */
    public static byte[] upgradeAtlasJson(String path, byte[] rawBytes) {
        if (!isAtlasAssetJson(path) || rawBytes == null || rawBytes.length == 0) {
            return rawBytes;
        }
        JsonObject root = parseLenientObject(rawBytes);
        if (root == null || !root.has("sources") || !root.get("sources").isJsonArray()) {
            return rawBytes;
        }
        boolean changed = false;
        for (JsonElement el : root.getAsJsonArray("sources")) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject src = el.getAsJsonObject();
            String type = getString(src, "type");
            if (!"paletted_permutations".equals(type) && !"minecraft:paletted_permutations".equals(type)) {
                continue;
            }
            String pk = getString(src, "palette_key");
            if ("trims/color_palettes/trim_palette".equals(pk) || "minecraft:trims/color_palettes/trim_palette".equals(pk)) {
                src.addProperty("palette_key", "minecraft:trim_base");
                changed = true;
            }
            JsonObject perms = src.getAsJsonObject("permutations");
            if (perms != null) {
                for (Map.Entry<String, JsonElement> pe : perms.entrySet()) {
                    if (pe.getValue().isJsonPrimitive() && pe.getValue().getAsJsonPrimitive().isString()) {
                        String pv = pe.getValue().getAsString();
                        if (pv.contains(":trims/color_palettes/")) {
                            pe.setValue(new JsonPrimitive(pv.replace(":trims/color_palettes/", ":trim/")));
                            changed = true;
                        } else if (pv.startsWith("trims/color_palettes/")) {
                            pe.setValue(new JsonPrimitive("minecraft:trim/" + pv.substring("trims/color_palettes/".length())));
                            changed = true;
                        }
                    }
                }
            }
        }
        return changed ? STRICT_GSON.toJson(root).getBytes(StandardCharsets.UTF_8) : rawBytes;
    }

    /**
     * Moves legacy item/armor-trim atlas sources out of {@code assets/minecraft/atlases/blocks.json}
     * into {@code assets/minecraft/atlases/items.json} for MC 26.3 item atlas separation.
     */
    public static void migrateItemAtlasSourcesFromBlocksJson(Map<String, byte[]> entries) {
        if (entries == null) {
            return;
        }
        final String blocksPath = "assets/minecraft/atlases/blocks.json";
        final String itemsPath = "assets/minecraft/atlases/items.json";
        byte[] blocksRaw = entries.get(blocksPath);
        if (blocksRaw == null || blocksRaw.length == 0) {
            return;
        }
        JsonObject blocksRoot = parseLenientObject(blocksRaw);
        if (blocksRoot == null || !blocksRoot.has("sources") || !blocksRoot.get("sources").isJsonArray()) {
            return;
        }
        JsonArray originalSources = blocksRoot.getAsJsonArray("sources");
        JsonArray movedItemSources = new JsonArray();
        JsonArray remainingSources = new JsonArray();
        for (JsonElement element : originalSources) {
            if (element != null && element.isJsonObject() && isItemAtlasSource(element.getAsJsonObject())) {
                movedItemSources.add(element);
            } else if (element != null) {
                remainingSources.add(element);
            }
        }
        if (movedItemSources.isEmpty()) {
            return;
        }
        byte[] itemsRaw = entries.get(itemsPath);
        JsonObject itemsRoot = (itemsRaw != null && itemsRaw.length > 0) ? parseLenientObject(itemsRaw) : null;
        if (itemsRoot == null) {
            itemsRoot = new JsonObject();
        }
        JsonArray itemsSources = (itemsRoot.has("sources") && itemsRoot.get("sources").isJsonArray())
                ? itemsRoot.getAsJsonArray("sources")
                : new JsonArray();
        java.util.Set<String> existingJson = new java.util.HashSet<>();
        for (JsonElement el : itemsSources) {
            if (el != null) {
                existingJson.add(STRICT_GSON.toJson(el));
            }
        }
        for (JsonElement moved : movedItemSources) {
            if (existingJson.add(STRICT_GSON.toJson(moved))) {
                itemsSources.add(moved);
            }
        }
        itemsRoot.add("sources", itemsSources);
        entries.put(itemsPath, STRICT_GSON.toJson(itemsRoot).getBytes(StandardCharsets.UTF_8));
        if (remainingSources.isEmpty()) {
            entries.remove(blocksPath);
        } else {
            blocksRoot.add("sources", remainingSources);
            entries.put(blocksPath, STRICT_GSON.toJson(blocksRoot).getBytes(StandardCharsets.UTF_8));
        }
    }

    private static boolean isItemAtlasSource(JsonObject src) {
        String type = stripNamespace(getString(src, "type"));
        if ("paletted_permutations".equals(type)) {
            if (!src.has("textures") || !src.get("textures").isJsonArray()) {
                return false;
            }
            JsonArray textures = src.getAsJsonArray("textures");
            if (textures.isEmpty()) {
                return false;
            }
            for (JsonElement texEl : textures) {
                if (texEl == null || !texEl.isJsonPrimitive() || !texEl.getAsJsonPrimitive().isString()) {
                    return false;
                }
                if (!isItemAtlasTexturePath(texEl.getAsString())) {
                    return false;
                }
            }
            return true;
        }
        if ("directory".equals(type)) {
            String dir = stripNamespace(getString(src, "source"));
            return "item".equals(dir) || "trims/items".equals(dir)
                    || (dir != null && (dir.startsWith("item/") || dir.startsWith("trims/items/")));
        }
        if ("single".equals(type)) {
            return isItemAtlasTexturePath(getString(src, "resource"));
        }
        return false;
    }

    private static String stripNamespace(String val) {
        if (val == null) {
            return null;
        }
        int colon = val.indexOf(':');
        return colon >= 0 ? val.substring(colon + 1) : val;
    }

    private static boolean isItemAtlasTexturePath(String rawPath) {
        String path = stripNamespace(rawPath);
        return path != null && (path.startsWith("trims/items/") || path.startsWith("item/"));
    }

    /** Upgrades NeoForge blockstate {@code "type": "ns:id"} entries to Fabric {@code "fabric:type": "ns:id"}. */
    public static byte[] upgradeBlockstateJson(String path, byte[] rawBytes) {
        if (!isBlockstateAssetJson(path) || rawBytes == null || rawBytes.length == 0) {
            return rawBytes;
        }
        JsonObject root = parseLenientObject(rawBytes);
        if (root == null) {
            return rawBytes;
        }
        if (rewriteCustomBlockstateTypes(root)) {
            return STRICT_GSON.toJson(root).getBytes(StandardCharsets.UTF_8);
        }
        return rawBytes;
    }

    private static boolean rewriteCustomBlockstateTypes(JsonElement node) {
        boolean changed = false;
        if (node == null) {
            return false;
        }
        if (node.isJsonObject()) {
            JsonObject obj = node.getAsJsonObject();
            String type = getString(obj, "type");
            if (type != null && type.contains(":") && !obj.has("fabric:type")) {
                obj.addProperty("fabric:type", type);
                obj.remove("type");
                changed = true;
            }
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                changed |= rewriteCustomBlockstateTypes(entry.getValue());
            }
        } else if (node.isJsonArray()) {
            for (JsonElement element : node.getAsJsonArray()) {
                changed |= rewriteCustomBlockstateTypes(element);
            }
        }
        return changed;
    }

    public static byte[] upgradeModelJson(String path, byte[] rawBytes, Map<String, byte[]> allEntries) {
        return upgradeModelJson(path, rawBytes, allEntries, null);
    }

    public static byte[] upgradeModelJson(
            String path,
            byte[] rawBytes,
            Map<String, byte[]> allEntries,
            Map<String, byte[]> extraOutEntries
    ) {
        if (!isModelAssetJson(path) || rawBytes == null || rawBytes.length == 0) {
            return rawBytes;
        }
        JsonObject root = parseLenientObject(rawBytes);
        if (root == null) {
            return rawBytes;
        }
        boolean changed = false;

        if (root.has("minecraft:geometry")) {
            JsonObject stub = new JsonObject();
            stub.addProperty("parent", "minecraft:builtin/generated");
            return STRICT_GSON.toJson(stub).getBytes(StandardCharsets.UTF_8);
        }

        // 1. Parent rewrites for removed vanilla template parents
        String parent = getString(root, "parent");
        if ("item/template_spawn_egg".equals(parent) || "minecraft:item/template_spawn_egg".equals(parent)) {
            root.addProperty("parent", "mc_bridge:item/template_spawn_egg");
            changed = true;
        } else if ("block/template_farmland".equals(parent) || "minecraft:block/template_farmland".equals(parent)) {
            root.addProperty("parent", "minecraft:block/farmland");
            changed = true;
        } else if ("builtin/entity".equals(parent) || "minecraft:builtin/entity".equals(parent)) {
            root.remove("parent");
            changed = true;
        }

        // 2. Unwrap NeoForge texture objects {"neoforge_data": ..., "sprite": "..."} -> "..."
        if (unwrapTextureObjects(root.getAsJsonObject("textures"))) {
            changed = true;
        }

        // 3. Clean face neoforge_data in cuboid elements
        if (cleanElementsNeoForgeData(root.getAsJsonArray("elements"))) {
            changed = true;
        }

        // 4. Convert legacy loaders to standard vanilla model JSON
        String loader = getString(root, "loader");
        if ("forge:item_layers".equals(loader) || "neoforge:item_layers".equals(loader)) {
            root.remove("loader");
            root.remove("render_types");
            root.remove("forge_data");
            root.remove("neoforge_data");
            if (!root.has("parent") && !root.has("elements")) {
                root.addProperty("parent", "minecraft:item/generated");
            }
            changed = true;
        } else if ("neoforge:separate_transforms".equals(loader) || "forge:separate_transforms".equals(loader)) {
            JsonObject base = root.getAsJsonObject("base");
            root.remove("loader");
            root.remove("base");
            root.remove("perspectives");
            if (base != null) {
                String baseParent = getString(base, "parent");
                if (baseParent != null && !baseParent.isBlank()) {
                    root.addProperty("parent", baseParent);
                }
                if (base.has("textures")) {
                    root.add("textures", base.get("textures").deepCopy());
                    unwrapTextureObjects(root.getAsJsonObject("textures"));
                }
                if (base.has("elements")) {
                    root.add("elements", base.get("elements").deepCopy());
                    cleanElementsNeoForgeData(root.getAsJsonArray("elements"));
                }
                if (base.has("display")) {
                    root.add("display", base.get("display").deepCopy());
                }
            }
            changed = true;
        } else if ("neoforge:composite".equals(loader) || "forge:composite".equals(loader)) {
            changed |= flattenCompositeBlockModel(root, allEntries);
        }

        // 5. Repair known broken texture refs, missing particle/face texture keys, and mixed-atlas textures
        Matcher modelMatcher = MODEL_PATH_PATTERN.matcher(path);
        String modelNs = modelMatcher.matches() ? modelMatcher.group(1) : "minecraft";
        changed |= repairModelTexturesAndElements(
                modelNs,
                BLOCK_MODEL_PATH_PATTERN.matcher(path).matches(),
                ITEM_MODEL_PATH_PATTERN.matcher(path).matches(),
                root,
                allEntries,
                extraOutEntries
        );

        // 6. Isolate block models referencing item/ sprites so MC 26.3 separate blocks/items atlases do not conflict
        if (BLOCK_MODEL_PATH_PATTERN.matcher(path).matches()) {
            changed |= migrateMixedAtlasBlockTextures(root.getAsJsonObject("textures"), allEntries, extraOutEntries);
        }

        return changed ? STRICT_GSON.toJson(root).getBytes(StandardCharsets.UTF_8) : rawBytes;
    }

    private static final Map<String, String> KNOWN_TEXTURE_FIXES = Map.ofEntries(
            Map.entry("assets:pelt_hat", "werewolves:item/pelt_hat"),
            Map.entry("assets:pelt_hat_dark", "werewolves:item/dark_pelt_hat"),
            Map.entry("assets:pelt_hat_white", "werewolves:item/white_pelt_hat"),
            Map.entry("legendary_monsters:item/chorus_cannon_3d", "legendary_monsters:item/chorus_cannon_3d2"),
            Map.entry("legendary_monsters:item/ender_hammer3d", "legendary_monsters:item/mossy_hammer3d"),
            Map.entry("legendary_monsters:item/reinforced_anchor3d", "legendary_monsters:item/monstrous_anchor3d"),
            Map.entry("legendary_monsters:item/ambushers_skin2", "legendary_monsters:item/lava_eaters_skin2"),
            Map.entry("legendary_monsters:item/ancient_detonator", "legendary_monsters:item/ancient_sandstone_shard"),
            Map.entry("legendary_monsters:item/black_metal_scrap", "legendary_monsters:item/corrupted_soul"),
            Map.entry("legendary_monsters:item/purified_soul", "legendary_monsters:item/corrupted_soul"),
            Map.entry("legendary_monsters:item/sai", "legendary_monsters:item/sharp_battle_axe2d"),
            Map.entry("legendary_monsters:item/spiky_spear_2d", "legendary_monsters:item/entity_warper_2d"),
            Map.entry("legendary_monsters:item/explosive_sand", "legendary_monsters:block/ancient_dripstone_block"),
            Map.entry("legendary_monsters:item/sapphire_helmet", "legendary_monsters:item/shulker_helmet2"),
            Map.entry("legendary_monsters:item/chorus_bomb_projectile", "legendary_monsters:item/chorus_cannon_2d")
    );

    private static final Map<String, String> KNOWN_TEXTURE_COPIES = Map.ofEntries(
            Map.entry("assets/werewolves/textures/item/pelt_hat.png", "assets/werewolves/textures/models/armor/pelt_helmet.png"),
            Map.entry("assets/werewolves/textures/item/dark_pelt_hat.png", "assets/werewolves/textures/models/armor/dark_pelt_helmet.png"),
            Map.entry("assets/werewolves/textures/item/white_pelt_hat.png", "assets/werewolves/textures/models/armor/white_pelt_helmet.png"),
            Map.entry("assets/legendary_monsters/textures/item/falling_cloud.png", "assets/legendary_monsters/textures/entity/falling_cloud.png"),
            Map.entry("assets/legendary_monsters/textures/item/falling_cloud_projectile.png", "assets/legendary_monsters/textures/entity/falling_cloud.png")
    );

    private static boolean repairModelTexturesAndElements(
            String modelNs,
            boolean isBlockModel,
            boolean isItemModel,
            JsonObject root,
            Map<String, byte[]> allEntries,
            Map<String, byte[]> extraOutEntries
    ) {
        boolean changed = false;
        JsonObject textures = root.has("textures") && root.get("textures").isJsonObject()
                ? root.getAsJsonObject("textures")
                : null;
        if (textures != null && !textures.isEmpty()) {
            for (Map.Entry<String, JsonElement> e : textures.entrySet()) {
                if (!e.getValue().isJsonPrimitive() || !e.getValue().getAsJsonPrimitive().isString()) {
                    continue;
                }
                String rawVal = e.getValue().getAsString();
                if (rawVal.isEmpty() || rawVal.charAt(0) == '#') {
                    continue;
                }
                String fixed = KNOWN_TEXTURE_FIXES.get(rawVal);
                if (fixed != null) {
                    e.setValue(new JsonPrimitive(fixed));
                    rawVal = fixed;
                    changed = true;
                }
                String norm = normalizeModelRef(rawVal);
                int colon = norm.indexOf(':');
                if (colon > 0 && allEntries != null) {
                    String texNs = norm.substring(0, colon);
                    String localPath = norm.substring(colon + 1);
                    String pngPath = "assets/" + texNs + "/textures/" + localPath + ".png";
                    if (!allEntries.containsKey(pngPath) && (extraOutEntries == null || !extraOutEntries.containsKey(pngPath))) {
                        String copySrc = KNOWN_TEXTURE_COPIES.get(pngPath);
                        if (copySrc != null && allEntries.containsKey(copySrc) && extraOutEntries != null) {
                            extraOutEntries.putIfAbsent(pngPath, allEntries.get(copySrc));
                        }
                    }
                    // If an item model references a non-item/non-block sprite (e.g. gui/advancements/...), copy to item/_bridged/
                    if (isItemModel
                            && !localPath.startsWith("item/")
                            && !localPath.startsWith("block/")
                            && (allEntries.containsKey(pngPath) || (extraOutEntries != null && extraOutEntries.containsKey(pngPath)))) {
                        byte[] pngBytes = allEntries.containsKey(pngPath)
                                ? allEntries.get(pngPath)
                                : extraOutEntries.get(pngPath);
                        if (pngBytes != null) {
                            String dstRel = "item/_bridged/" + localPath;
                            String dstPng = "assets/" + texNs + "/textures/" + dstRel + ".png";
                            if (extraOutEntries != null) {
                                extraOutEntries.putIfAbsent(dstPng, pngBytes);
                            }
                            e.setValue(new JsonPrimitive(texNs + ":" + dstRel));
                            changed = true;
                        }
                    }
                }
            }
        }
        String firstConcrete = null;
        if (textures != null) {
            for (Map.Entry<String, JsonElement> e : textures.entrySet()) {
                if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isString()) {
                    String v = e.getValue().getAsString();
                    if (!v.isEmpty() && v.charAt(0) != '#') {
                        firstConcrete = v;
                        break;
                    }
                }
            }
        }
        if (firstConcrete == null) {
            firstConcrete = isBlockModel ? "minecraft:block/stone" : "minecraft:item/stick";
        }
        JsonArray elements = root.has("elements") && root.get("elements").isJsonArray()
                ? root.getAsJsonArray("elements")
                : null;
        if (elements != null && !elements.isEmpty()) {
            if (textures == null) {
                textures = new JsonObject();
                root.add("textures", textures);
                changed = true;
            }
            if (!textures.has("particle")) {
                textures.addProperty("particle", firstConcrete);
                changed = true;
            }
            for (JsonElement el : elements) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject faces = el.getAsJsonObject().getAsJsonObject("faces");
                if (faces == null) {
                    continue;
                }
                for (Map.Entry<String, JsonElement> fe : faces.entrySet()) {
                    if (!fe.getValue().isJsonObject()) {
                        continue;
                    }
                    JsonObject face = fe.getValue().getAsJsonObject();
                    String tex = getString(face, "texture");
                    if (tex != null && tex.startsWith("#")) {
                        String key = tex.substring(1);
                        if (!textures.has(key)) {
                            textures.addProperty(key, firstConcrete);
                            changed = true;
                        }
                    }
                }
            }
        } else if (isItemModel) {
            String parent = getString(root, "parent");
            boolean isStandardFlatParent = "item/generated".equals(parent)
                    || "minecraft:item/generated".equals(parent)
                    || "item/handheld".equals(parent)
                    || "minecraft:item/handheld".equals(parent)
                    || "item/handheld_rod".equals(parent)
                    || "minecraft:item/handheld_rod".equals(parent);
            if ((textures != null && !textures.has("particle") && !isStandardFlatParent)
                    || (!root.has("parent") && (textures == null || !textures.has("particle")))) {
                if (textures == null) {
                    textures = new JsonObject();
                    root.add("textures", textures);
                }
                textures.addProperty("particle", firstConcrete);
                changed = true;
            }
        }
        return changed;
    }

    private static boolean migrateMixedAtlasBlockTextures(
            JsonObject textures,
            Map<String, byte[]> allEntries,
            Map<String, byte[]> extraOutEntries
    ) {
        if (textures == null || textures.isEmpty() || allEntries == null) {
            return false;
        }
        boolean changed = false;
        for (Map.Entry<String, JsonElement> e : textures.entrySet()) {
            if (!e.getValue().isJsonPrimitive() || !e.getValue().getAsJsonPrimitive().isString()) {
                continue;
            }
            String val = e.getValue().getAsString();
            if (val.isEmpty() || val.charAt(0) == '#') {
                continue;
            }
            String norm = normalizeModelRef(val);
            int colon = norm.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String texNs = norm.substring(0, colon);
            String localPath = norm.substring(colon + 1);
            if (!localPath.startsWith("item/")) {
                continue;
            }
            String sub = localPath.substring("item/".length());
            String srcPng = "assets/" + texNs + "/textures/item/" + sub + ".png";
            byte[] pngBytes = allEntries.get(srcPng);
            if (pngBytes == null) {
                continue;
            }
            String dstRel = "block/_bridged_item/" + sub;
            String dstPng = "assets/" + texNs + "/textures/" + dstRel + ".png";
            if (extraOutEntries != null) {
                extraOutEntries.putIfAbsent(dstPng, pngBytes);
                byte[] mcmeta = allEntries.get(srcPng + ".mcmeta");
                if (mcmeta != null) {
                    extraOutEntries.putIfAbsent(dstPng + ".mcmeta", mcmeta);
                }
            }
            e.setValue(new JsonPrimitive(texNs + ":" + dstRel));
            changed = true;
        }
        return changed;
    }

    public static Map<String, byte[]> synthesizeMissingItemDefinitions(Map<String, byte[]> originalEntries) {
        Map<String, byte[]> synthesized = new LinkedHashMap<>();
        if (originalEntries == null || originalEntries.isEmpty()) {
            return synthesized;
        }
        Set<String> namespacesWithNativeItems = new java.util.HashSet<>();
        for (String existingPath : originalEntries.keySet()) {
            Matcher im = ITEM_DEF_PATH_PATTERN.matcher(existingPath);
            if (im.matches()) {
                namespacesWithNativeItems.add(im.group(1));
            }
        }
        for (Map.Entry<String, byte[]> entry : originalEntries.entrySet()) {
            String path = entry.getKey();
            Matcher m = TOP_LEVEL_ITEM_MODEL_PATTERN.matcher(path);
            if (!m.matches()) {
                continue;
            }
            String ns = m.group(1);
            if (namespacesWithNativeItems.contains(ns)) {
                continue;
            }
            String itemName = m.group(2);
            if (itemName.contains(".")) {
                continue;
            }
            String itemDefPath = "assets/" + ns + "/items/" + itemName + ".json";
            if (originalEntries.containsKey(itemDefPath)) {
                continue;
            }
            JsonObject src = parseLenientObject(entry.getValue());
            if (src != null && src.has("minecraft:geometry")) {
                continue;
            }
            if (isAbstractItemTemplate(src)) {
                continue;
            }
            String selfModelRef = ns + ":item/" + itemName;
            JsonObject defRoot = new JsonObject();
            defRoot.add("model", buildItemModelDefinition(src, selfModelRef));
            synthesized.put(itemDefPath, STRICT_GSON.toJson(defRoot).getBytes(StandardCharsets.UTF_8));
        }
        return synthesized;
    }

    private static boolean isAbstractItemTemplate(JsonObject src) {
        if (src == null) {
            return false;
        }
        JsonObject textures = src.has("textures") && src.get("textures").isJsonObject()
                ? src.getAsJsonObject("textures")
                : null;
        boolean hasTextures = textures != null && !textures.isEmpty();
        boolean hasElements = src.has("elements") && src.get("elements").isJsonArray()
                && !src.getAsJsonArray("elements").isEmpty();
        boolean hasLoaderOrOverrides = src.has("loader") || src.has("overrides");
        if (hasTextures || hasElements || hasLoaderOrOverrides) {
            return false;
        }
        String parent = getString(src, "parent");
        return "builtin/generated".equals(parent)
                || "minecraft:builtin/generated".equals(parent)
                || "item/generated".equals(parent)
                || "minecraft:item/generated".equals(parent)
                || "item/handheld".equals(parent)
                || "minecraft:item/handheld".equals(parent)
                || "builtin/entity".equals(parent)
                || "minecraft:builtin/entity".equals(parent);
    }

    private static JsonObject buildItemModelDefinition(JsonObject src, String selfModelRef) {
        if (src == null) {
            return plainModel(selfModelRef);
        }
        String loader = getString(src, "loader");
        if ("neoforge:separate_transforms".equals(loader) || "forge:separate_transforms".equals(loader)) {
            String fallbackRef = selfModelRef;
            JsonObject base = src.getAsJsonObject("base");
            if (base != null) {
                String bp = getString(base, "parent");
                if (bp != null && !bp.isBlank()) {
                    fallbackRef = normalizeModelRef(bp);
                }
            }
            JsonObject perspectives = src.getAsJsonObject("perspectives");
            if (perspectives != null && !perspectives.isEmpty()) {
                Map<String, List<String>> modelToContexts = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> e : perspectives.entrySet()) {
                    String ctx = e.getKey().toLowerCase(Locale.ROOT);
                    if (!VALID_DISPLAY_CONTEXTS.contains(ctx) || !e.getValue().isJsonObject()) {
                        continue;
                    }
                    String mp = getString(e.getValue().getAsJsonObject(), "parent");
                    if (mp != null && !mp.isBlank()) {
                        modelToContexts.computeIfAbsent(normalizeModelRef(mp), _ -> new ArrayList<>()).add(ctx);
                    }
                }
                if (!modelToContexts.isEmpty()) {
                    JsonArray cases = new JsonArray();
                    for (Map.Entry<String, List<String>> ce : modelToContexts.entrySet()) {
                        JsonObject caseObj = new JsonObject();
                        if (ce.getValue().size() == 1) {
                            caseObj.addProperty("when", ce.getValue().get(0));
                        } else {
                            JsonArray whenArr = new JsonArray();
                            for (String w : ce.getValue()) {
                                whenArr.add(w);
                            }
                            caseObj.add("when", whenArr);
                        }
                        caseObj.add("model", plainModel(ce.getKey()));
                        cases.add(caseObj);
                    }
                    JsonObject select = new JsonObject();
                    select.addProperty("type", "minecraft:select");
                    select.addProperty("property", "minecraft:display_context");
                    select.add("cases", cases);
                    select.add("fallback", plainModel(fallbackRef));
                    return select;
                }
            }
            return plainModel(fallbackRef);
        }

        String parent = getString(src, "parent");
        if ("item/template_spawn_egg".equals(parent) || "minecraft:item/template_spawn_egg".equals(parent)) {
            JsonObject model = plainModel(selfModelRef);
            JsonArray tints = new JsonArray();
            for (int layer = 0; layer < 2; layer++) {
                JsonObject tint = new JsonObject();
                tint.addProperty("type", "mc_bridge:legacy_spawn_egg");
                tint.addProperty("layer", layer);
                tints.add(tint);
            }
            model.add("tints", tints);
            return model;
        }

        JsonArray overrides = src.getAsJsonArray("overrides");
        if (overrides != null && !overrides.isEmpty()) {
            JsonObject mapped = tryBuildOverrideModel(overrides, selfModelRef);
            if (mapped != null) {
                return mapped;
            }
        }

        return plainModel(selfModelRef);
    }

    private static JsonObject tryBuildOverrideModel(JsonArray overrides, String baseModelRef) {
        String blockingModel = null;
        String brokenModel = null;
        String pulling0Model = null;
        List<ThresholdModel> pullStages = new ArrayList<>();
        List<ThresholdModel> cmdStages = new ArrayList<>();

        for (JsonElement el : overrides) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject ov = el.getAsJsonObject();
            String target = getString(ov, "model");
            JsonObject pred = ov.getAsJsonObject("predicate");
            if (target == null || target.isBlank() || pred == null || pred.isEmpty()) {
                continue;
            }
            String normTarget = normalizeModelRef(target);
            if (hasTruthyPredicate(pred, "blocking") || hasTruthyPredicate(pred, "minecraft:blocking")) {
                blockingModel = normTarget;
            } else if (hasTruthyPredicate(pred, "broken") || hasTruthyPredicate(pred, "minecraft:broken")) {
                brokenModel = normTarget;
            } else if (pred.has("pull") || pred.has("minecraft:pull")) {
                double val = pred.has("pull") ? getDouble(pred, "pull", 0.0D) : getDouble(pred, "minecraft:pull", 0.0D);
                pullStages.add(new ThresholdModel(val, normTarget));
            } else if (hasTruthyPredicate(pred, "pulling") || hasTruthyPredicate(pred, "minecraft:pulling")) {
                pulling0Model = normTarget;
            } else if (pred.has("custom_model_data") || pred.has("minecraft:custom_model_data")) {
                double val = pred.has("custom_model_data")
                        ? getDouble(pred, "custom_model_data", 0.0D)
                        : getDouble(pred, "minecraft:custom_model_data", 0.0D);
                cmdStages.add(new ThresholdModel(val, normTarget));
            }
        }

        if (blockingModel != null) {
            return booleanCondition("minecraft:using_item", plainModel(blockingModel), plainModel(baseModelRef));
        }
        if (brokenModel != null) {
            return booleanCondition("minecraft:broken", plainModel(brokenModel), plainModel(baseModelRef));
        }
        if (pulling0Model != null || !pullStages.isEmpty()) {
            JsonObject onTrue;
            if (pullStages.isEmpty()) {
                onTrue = plainModel(pulling0Model);
            } else {
                pullStages.sort(Comparator.comparingDouble(ThresholdModel::threshold));
                JsonObject range = new JsonObject();
                range.addProperty("type", "minecraft:range_dispatch");
                range.addProperty("property", "minecraft:use_duration");
                range.addProperty("scale", 0.05D);
                range.add("fallback", plainModel(pulling0Model != null ? pulling0Model : baseModelRef));
                JsonArray entries = new JsonArray();
                for (ThresholdModel tm : pullStages) {
                    JsonObject entry = new JsonObject();
                    entry.addProperty("threshold", tm.threshold());
                    entry.add("model", plainModel(tm.modelRef()));
                    entries.add(entry);
                }
                range.add("entries", entries);
                onTrue = range;
            }
            return booleanCondition("minecraft:using_item", onTrue, plainModel(baseModelRef));
        }
        if (!cmdStages.isEmpty()) {
            cmdStages.sort(Comparator.comparingDouble(ThresholdModel::threshold));
            JsonObject range = new JsonObject();
            range.addProperty("type", "minecraft:range_dispatch");
            range.addProperty("property", "minecraft:custom_model_data");
            range.add("fallback", plainModel(baseModelRef));
            JsonArray entries = new JsonArray();
            for (ThresholdModel tm : cmdStages) {
                JsonObject entry = new JsonObject();
                entry.addProperty("threshold", tm.threshold());
                entry.add("model", plainModel(tm.modelRef()));
                entries.add(entry);
            }
            range.add("entries", entries);
            return range;
        }
        return null;
    }

    private static boolean flattenCompositeBlockModel(JsonObject root, Map<String, byte[]> allEntries) {
        JsonObject children = root.getAsJsonObject("children");
        root.remove("loader");
        if (children == null || children.isEmpty()) {
            root.remove("children");
            return true;
        }
        JsonObject mergedTextures = root.has("textures") && root.get("textures").isJsonObject()
                ? root.getAsJsonObject("textures")
                : new JsonObject();
        JsonArray mergedElements = root.has("elements") && root.get("elements").isJsonArray()
                ? root.getAsJsonArray("elements")
                : new JsonArray();

        for (Map.Entry<String, JsonElement> ce : children.entrySet()) {
            if (!ce.getValue().isJsonObject()) {
                continue;
            }
            String prefix = ce.getKey().replaceAll("[^a-zA-Z0-9_]", "_");
            JsonObject childSpec = ce.getValue().getAsJsonObject();
            JsonObject resolved = resolveModelChain(childSpec, allEntries, 0);
            JsonObject childTextures = resolved.getAsJsonObject("textures");
            if (childTextures != null) {
                unwrapTextureObjects(childTextures);
                for (Map.Entry<String, JsonElement> te : childTextures.entrySet()) {
                    if (te.getValue().isJsonPrimitive() && !te.getValue().getAsString().startsWith("#")) {
                        mergedTextures.addProperty(prefix + "_" + te.getKey(), te.getValue().getAsString());
                        if (!mergedTextures.has("particle")) {
                            mergedTextures.addProperty("particle", "#" + prefix + "_" + te.getKey());
                        }
                    }
                }
            }
            JsonArray childElements = resolved.getAsJsonArray("elements");
            if (childElements == null && isCubeAll(resolved)) {
                childElements = buildCubeAllElements();
            }
            if (childElements != null) {
                for (JsonElement el : childElements) {
                    if (!el.isJsonObject()) {
                        continue;
                    }
                    JsonObject copy = el.getAsJsonObject().deepCopy();
                    rewriteElementFaceTextures(copy, prefix, childTextures);
                    cleanElementNeoForgeData(copy);
                    mergedElements.add(copy);
                }
            }
        }
        root.remove("children");
        if (!mergedTextures.isEmpty()) {
            root.add("textures", mergedTextures);
        }
        if (!mergedElements.isEmpty()) {
            root.add("elements", mergedElements);
        }
        return true;
    }

    private static JsonObject resolveModelChain(JsonObject spec, Map<String, byte[]> allEntries, int depth) {
        if (spec == null || depth > 8) {
            return new JsonObject();
        }
        JsonObject out = new JsonObject();
        String parent = getString(spec, "parent");
        if (parent != null && allEntries != null) {
            String pPath = modelRefToAssetPath(parent);
            byte[] pBytes = allEntries.get(pPath);
            if (pBytes != null) {
                JsonObject pObj = parseLenientObject(pBytes);
                if (pObj != null) {
                    out = resolveModelChain(pObj, allEntries, depth + 1);
                }
            } else {
                out.addProperty("parent", parent);
            }
        }
        if (spec.has("textures") && spec.get("textures").isJsonObject()) {
            JsonObject baseTex = out.has("textures") && out.get("textures").isJsonObject()
                    ? out.getAsJsonObject("textures")
                    : new JsonObject();
            for (Map.Entry<String, JsonElement> te : spec.getAsJsonObject("textures").entrySet()) {
                baseTex.add(te.getKey(), te.getValue().deepCopy());
            }
            out.add("textures", baseTex);
        }
        if (spec.has("elements") && spec.get("elements").isJsonArray()) {
            out.add("elements", spec.get("elements").deepCopy());
        }
        return out;
    }

    private static boolean isCubeAll(JsonObject resolved) {
        String p = getString(resolved, "parent");
        return "minecraft:block/cube_all".equals(p) || "block/cube_all".equals(p);
    }

    private static JsonArray buildCubeAllElements() {
        JsonArray arr = new JsonArray();
        JsonObject el = new JsonObject();
        el.add("from", numArray(0, 0, 0));
        el.add("to", numArray(16, 16, 16));
        JsonObject faces = new JsonObject();
        for (String dir : new String[]{"down", "up", "north", "south", "west", "east"}) {
            JsonObject face = new JsonObject();
            face.addProperty("texture", "#all");
            face.addProperty("cullface", dir);
            faces.add(dir, face);
        }
        el.add("faces", faces);
        arr.add(el);
        return arr;
    }

    private static JsonArray numArray(int a, int b, int c) {
        JsonArray arr = new JsonArray();
        arr.add(a);
        arr.add(b);
        arr.add(c);
        return arr;
    }

    private static void rewriteElementFaceTextures(JsonObject element, String prefix, JsonObject childTextures) {
        JsonObject faces = element.getAsJsonObject("faces");
        if (faces == null) {
            return;
        }
        for (Map.Entry<String, JsonElement> fe : faces.entrySet()) {
            if (!fe.getValue().isJsonObject()) {
                continue;
            }
            JsonObject face = fe.getValue().getAsJsonObject();
            String tex = getString(face, "texture");
            if (tex != null && tex.startsWith("#")) {
                String key = tex.substring(1);
                String resolvedKey = resolveTextureAlias(key, childTextures, 0);
                face.addProperty("texture", "#" + prefix + "_" + resolvedKey);
            }
        }
    }

    private static String resolveTextureAlias(String key, JsonObject textures, int depth) {
        if (textures == null || depth > 8) {
            return key;
        }
        JsonElement val = textures.get(key);
        if (val != null && val.isJsonPrimitive() && val.getAsString().startsWith("#")) {
            return resolveTextureAlias(val.getAsString().substring(1), textures, depth + 1);
        }
        return key;
    }

    private static boolean unwrapTextureObjects(JsonObject textures) {
        if (textures == null || textures.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (Map.Entry<String, JsonElement> e : textures.entrySet()) {
            if (e.getValue().isJsonObject()) {
                JsonObject obj = e.getValue().getAsJsonObject();
                String sprite = getString(obj, "sprite");
                if (sprite != null && !sprite.isBlank()) {
                    e.setValue(new JsonPrimitive(sprite));
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static boolean cleanElementsNeoForgeData(JsonArray elements) {
        if (elements == null || elements.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (JsonElement el : elements) {
            if (el.isJsonObject()) {
                changed |= cleanElementNeoForgeData(el.getAsJsonObject());
            }
        }
        return changed;
    }

    private static boolean cleanElementNeoForgeData(JsonObject element) {
        JsonObject faces = element.getAsJsonObject("faces");
        if (faces == null) {
            return false;
        }
        boolean changed = false;
        int hoistedLight = element.has("light_emission") && element.get("light_emission").isJsonPrimitive()
                ? element.get("light_emission").getAsInt()
                : 0;
        for (Map.Entry<String, JsonElement> fe : faces.entrySet()) {
            if (!fe.getValue().isJsonObject()) {
                continue;
            }
            JsonObject face = fe.getValue().getAsJsonObject();
            if (face.has("neoforge_data") && face.get("neoforge_data").isJsonObject()) {
                JsonObject nd = face.getAsJsonObject("neoforge_data");
                hoistedLight = Math.max(hoistedLight, Math.max(getInt(nd, "block_light", 0),
                        Math.max(getInt(nd, "sky_light", 0), getInt(nd, "light_emission", 0))));
                face.remove("neoforge_data");
                changed = true;
            }
        }
        if (changed && hoistedLight > 0 && !element.has("light_emission")) {
            element.addProperty("light_emission", Math.min(15, hoistedLight));
        }
        return changed;
    }

    private static JsonObject booleanCondition(String property, JsonObject onTrue, JsonObject onFalse) {
        JsonObject obj = new JsonObject();
        obj.addProperty("type", "minecraft:condition");
        obj.addProperty("property", property);
        obj.add("on_true", onTrue);
        obj.add("on_false", onFalse);
        return obj;
    }

    private static JsonObject plainModel(String modelRef) {
        JsonObject m = new JsonObject();
        m.addProperty("type", "minecraft:model");
        m.addProperty("model", normalizeModelRef(modelRef));
        return m;
    }

    private static String normalizeModelRef(String ref) {
        return ref != null && !ref.contains(":") ? "minecraft:" + ref : ref;
    }

    private static String modelRefToAssetPath(String ref) {
        String norm = normalizeModelRef(ref);
        int idx = norm.indexOf(':');
        return "assets/" + norm.substring(0, idx) + "/models/" + norm.substring(idx + 1) + ".json";
    }

    private static boolean hasTruthyPredicate(JsonObject pred, String key) {
        return pred.has(key) && getDouble(pred, key, 0.0D) >= 0.5D;
    }

    private static double getDouble(JsonObject obj, String key, double fallback) {
        JsonElement el = obj.get(key);
        return el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber() ? el.getAsDouble() : fallback;
    }

    private static int getInt(JsonObject obj, String key, int fallback) {
        JsonElement el = obj.get(key);
        return el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber() ? el.getAsInt() : fallback;
    }

    private static String getString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        return el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isString() ? el.getAsString() : null;
    }

    private static JsonObject parseLenientObject(byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length == 0) {
            return null;
        }
        String text = new String(rawBytes, StandardCharsets.UTF_8);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        return parseLenientString(text);
    }

    private static JsonObject parseStrictObject(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(text);
            return parsed != null && parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static int findClosingQuote(String s, int openQuoteIdx) {
        for (int i = openQuoteIdx + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                i++;
                continue;
            }
            if (c == '"') {
                return i;
            }
        }
        return -1;
    }

    /** Linear, stack-safe line repair for common malformed lang JSON files without recursive regexes. */
    private static String repairLangJsonSyntax(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String[] lines = text.split("\r?\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (!trimmed.startsWith("\"")) {
                continue;
            }
            int keyEnd = findClosingQuote(trimmed, 0);
            if (keyEnd <= 0) {
                continue;
            }
            int pos = keyEnd + 1;
            while (pos < trimmed.length() && (trimmed.charAt(pos) == ' ' || trimmed.charAt(pos) == '\t')) {
                pos++;
            }
            if (pos >= trimmed.length() || trimmed.charAt(pos) != ':') {
                continue;
            }
            pos++;
            while (pos < trimmed.length() && (trimmed.charAt(pos) == ' ' || trimmed.charAt(pos) == '\t')) {
                pos++;
            }
            if (pos >= trimmed.length()) {
                continue;
            }
            char fc = trimmed.charAt(pos);
            if (fc != '"' && fc != '{' && fc != '[' && (trimmed.endsWith("\"") || trimmed.endsWith("\","))) {
                lines[i] = trimmed.substring(0, pos) + "\"" + trimmed.substring(pos);
            } else if (fc == '"' && findClosingQuote(trimmed, pos) == -1) {
                lines[i] = trimmed + "\"";
            }
        }
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (!t.endsWith("\"")) {
                continue;
            }
            for (int j = i + 1; j < lines.length; j++) {
                String next = lines[j].trim();
                if (next.isEmpty()) {
                    continue;
                }
                if (next.startsWith("\"")) {
                    lines[i] = t + ",";
                }
                break;
            }
        }
        return String.join("\n", lines);
    }

    private static JsonObject parseLenientString(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            JsonReader reader = new JsonReader(new StringReader(text));
            reader.setStrictness(Strictness.LENIENT);
            JsonElement parsed = JsonParser.parseReader(reader);
            return parsed != null && parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private record ThresholdModel(double threshold, String modelRef) {}
}
