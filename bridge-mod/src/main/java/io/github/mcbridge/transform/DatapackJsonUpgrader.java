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
import com.google.gson.stream.JsonToken;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Upgrades pre-26.3 mod datapack paths, lenient JSON syntax, trim palette locations,
 * banner pattern datapack declarations, and changed MC 26.3 JSON codecs inside transformed JARs.
 */
public final class DatapackJsonUpgrader {

    private static final Gson STRICT_GSON = new GsonBuilder()
            .setStrictness(Strictness.STRICT)
            .disableHtmlEscaping()
            .create();

    private static final Map<String, String> TYPE_RENAMES = Map.ofEntries(
            Map.entry("minecraft:simple_state_provider", "minecraft:simple"),
            Map.entry("minecraft:weighted_state_provider", "minecraft:weighted"),
            Map.entry("minecraft:rotated_state_provider", "minecraft:rotated"),
            Map.entry("minecraft:randomized_int_state_provider", "minecraft:randomized_int"),
            Map.entry("minecraft:noise_provider", "minecraft:noise"),
            Map.entry("minecraft:noise_threshold_provider", "minecraft:noise_threshold"),
            Map.entry("minecraft:dual_noise_provider", "minecraft:dual_noise"),
            Map.entry("minecraft:rule_based_state_provider", "minecraft:rule_based"),
            Map.entry("minecraft:random_block_state_provider", "minecraft:random_block"),
            Map.entry("minecraft:random_offset", "minecraft:offset"),
            Map.entry("minecraft:end_islands", "minecraft:end_outer_islands"),
            Map.entry("minecraft:shifted_noise", "minecraft:noise")
    );

    private static final Set<String> VALID_DAMAGE_EFFECTS = Set.of(
            "hurt", "thorns", "drowning", "burning", "poking", "freezing"
    );

    private static final Set<String> VALID_DEATH_MESSAGE_TYPES = Set.of(
            "default", "fall_variants", "intentional_game_design"
    );

    private static final Set<String> VALID_GRASS_COLOR_MODIFIERS = Set.of(
            "none", "dark_forest", "swamp"
    );

    private static final Set<String> DENSITY_BINARY_TYPES = Set.of(
            "minecraft:add", "minecraft:mul", "minecraft:min", "minecraft:max", "minecraft:sub"
    );

    private static final Set<String> DENSITY_CACHE_LEGACY_TYPES = Set.of(
            "minecraft:cache_2d", "minecraft:flat_cache", "minecraft:cache_once"
    );

    private static final Set<String> DENSITY_UNARY_ARGUMENT_TYPES = Set.of(
            "minecraft:squeeze",
            "minecraft:blend_density",
            "minecraft:abs",
            "minecraft:square",
            "minecraft:cube",
            "minecraft:half_negative",
            "minecraft:quarter_negative",
            "minecraft:negate"
    );

    private static final Set<String> CONDITION_CATEGORIES = Set.of(
            "enchantment",
            "enchantments",
            "factionapi",
            "vampirism",
            "advancement",
            "advancements",
            "loot_table",
            "loot_tables",
            "predicate",
            "predicates"
    );

    private static final Set<String> VANILLA_TYPE_SPECIFIC_SUBTYPES = Set.of(
            "lightning", "fishing_hook", "player", "raider", "sheep"
    );

    private static final Set<String> KNOWN_LOOT_CONDITION_TYPES = Set.of(
            "minecraft:inverted",
            "minecraft:any_of",
            "minecraft:all_of",
            "minecraft:random_chance",
            "minecraft:random_chance_with_enchanted_bonus",
            "minecraft:entity_properties",
            "minecraft:killed_by_player",
            "minecraft:entity_scores",
            "minecraft:match_block",
            "minecraft:block_state_property",
            "minecraft:match_tool",
            "minecraft:table_bonus",
            "minecraft:survives_explosion",
            "minecraft:damage_source_properties",
            "minecraft:location_check",
            "minecraft:weather_check",
            "minecraft:time_check",
            "minecraft:int_value_check",
            "minecraft:float_value_check",
            "minecraft:value_check",
            "minecraft:enchantment_active_check",
            "minecraft:environment_attribute_check",
            "minecraft:reference",
            "neoforge:can_item_perform_ability",
            "forge:can_tool_perform_action",
            "twilightforest:is_minion",
            "twilightforest:mod_exists",
            "twilightforest:uncrafting_table_enabled",
            "twilightforest:giant_pick_used"
    );

    private static final Set<String> ADVANCEMENT_ENTITY_PREDICATE_FIELDS = Set.of(
            "player",
            "entity",
            "villager",
            "zombie",
            "child",
            "parent",
            "partner",
            "bystander",
            "lightning",
            "direct_entity",
            "source_entity",
            "projectile"
    );

    private static final Set<String> RECIPE_SINGLE_INGREDIENT_FIELDS = Set.of(
            "ingredient",
            "fluid",
            "template",
            "base",
            "addition",
            "input",
            "material",
            "catalyst",
            "extra",
            "core",
            "left",
            "right"
    );

    private static final Map<String, String> LEGACY_ITEM_RENAMES = Map.of(
            "vampirism:totem_top", "factionapi:totem_top_crafted",
            "vampirism:crossbow_arrow_normal", "vampirism:quarrel_normal",
            "legendary_monsters:ancient_dripstone_shard", "legendary_monsters:chiseled_ancient_dripstone_shard"
    );

    private static final Map<String, String> LEGACY_SKILL_RENAMES = Map.of(
            "vampirism:garlic_diffuser", "vampirism:vampire_repelling",
            "vampirism:garlic_diffuser_improved", "vampirism:augmented_diffusers"
    );

    private static final Map<String, String> LEGACY_RECIPE_RENAMES = Map.of(
            "twilightforest:equipment/travellers_chest", "twilightforest:equipment/travellers_vest"
    );

    private DatapackJsonUpgrader() {}

    /** Remaps moved 26.3 datapack directory paths (both root and nested datapacks). */
    public static String remapEntryPath(String entryName) {
        if (entryName == null || !entryName.endsWith(".json")) {
            return entryName;
        }
        String remapped = remapSubPath(entryName, "/worldgen/configured_feature/", "/worldgen/feature/");
        remapped = remapSubPath(remapped, "/worldgen/configured_carver/", "/worldgen/carver/");
        return remapped;
    }

    private static String remapSubPath(String path, String from, String to) {
        int idx = path.indexOf(from);
        if (idx < 0) {
            return path;
        }
        // Only rewrite actual datapack folders (`data/<ns>/worldgen/...`).
        String prefix = path.substring(0, idx);
        int dataIdx = prefix.lastIndexOf("data/");
        if (dataIdx >= 0 && (dataIdx == 0 || prefix.charAt(dataIdx - 1) == '/')) {
            return prefix + to + path.substring(idx + from.length());
        }
        return path;
    }

    public static boolean isDataJson(String entryName) {
        return entryName != null && entryName.endsWith(".json")
                && (entryName.startsWith("data/") || entryName.contains("/data/"));
    }

    public static boolean isTrimColorPaletteAsset(String entryName) {
        return entryName != null && entryName.startsWith("assets/")
                && entryName.contains("/textures/trims/color_palettes/")
                && entryName.endsWith(".png");
    }

    public static String toModernTrimPaletteAssetPath(String legacyAssetPath) {
        if (!isTrimColorPaletteAsset(legacyAssetPath)) {
            return null;
        }
        return legacyAssetPath.replace("/textures/trims/color_palettes/", "/textures/palettes/trim/");
    }

    /** Upgrades a single datapack JSON payload using lenient parsing and strict output. */
    public static byte[] upgradeDataJson(String remappedPath, byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length == 0 || !isDataJson(remappedPath)) {
            return rawBytes;
        }
        String text = new String(rawBytes, StandardCharsets.UTF_8);
        String sanitized = sanitizeLenientJson(text);
        JsonElement parsed;
        try {
            JsonReader reader = new JsonReader(new StringReader(sanitized));
            reader.setStrictness(Strictness.LENIENT);
            parsed = JsonParser.parseReader(reader);
        } catch (RuntimeException ignored) {
            return rawBytes;
        }
        if (parsed == null) {
            return rawBytes;
        }
        boolean changed = false;
        DataLocation loc = parseDataLocation(remappedPath);
        if (parsed.isJsonObject()) {
            if (loc != null) {
                changed = upgradeByCategory(remappedPath, loc, parsed.getAsJsonObject());
            }
        } else if (parsed.isJsonArray()) {
            if (loc != null) {
                String cat = loc.category();
                if (cat.startsWith("worldgen/") || "twilight".equals(cat) || "data_maps".equals(cat)) {
                    changed = upgradeWorldgenRecursive(parsed);
                } else if (CONDITION_CATEGORIES.contains(cat)) {
                    changed = upgradeConditionsRecursive(parsed);
                }
            }
        } else {
            return rawBytes;
        }
        // Re-serialize through strict Gson if modified OR if original input needed lenient sanitization.
        if (changed || !sanitized.equals(text) || needsStrictReserialization(text)) {
            return STRICT_GSON.toJson(parsed).getBytes(StandardCharsets.UTF_8);
        }
        return rawBytes;
    }

    /** Strips UTF-8 BOM, // and block comments, and trailing commas outside string literals. */
    private static String sanitizeLenientJson(String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw;
        }
        int start = raw.charAt(0) == '\uFEFF' ? 1 : 0;
        StringBuilder noComments = new StringBuilder(raw.length());
        boolean inString = false;
        boolean escaped = false;
        int len = raw.length();
        for (int i = start; i < len; i++) {
            char c = raw.charAt(i);
            if (inString) {
                noComments.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
                noComments.append(c);
            } else if (c == '/' && i + 1 < len && raw.charAt(i + 1) == '/') {
                i += 2;
                while (i < len && raw.charAt(i) != '\n' && raw.charAt(i) != '\r') {
                    i++;
                }
                if (i < len) {
                    noComments.append(raw.charAt(i));
                }
            } else if (c == '/' && i + 1 < len && raw.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < len && !(raw.charAt(i) == '*' && raw.charAt(i + 1) == '/')) {
                    i++;
                }
                i++; // skip '/'
            } else {
                noComments.append(c);
            }
        }
        String s = noComments.toString();
        StringBuilder out = new StringBuilder(s.length());
        inString = false;
        escaped = false;
        int sLen = s.length();
        for (int i = 0; i < sLen; i++) {
            char c = s.charAt(i);
            if (inString) {
                out.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
                out.append(c);
            } else if (c == ',') {
                int j = i + 1;
                while (j < sLen && Character.isWhitespace(s.charAt(j))) {
                    j++;
                }
                if (j < sLen && (s.charAt(j) == '}' || s.charAt(j) == ']')) {
                    continue;
                }
                out.append(c);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static boolean needsStrictReserialization(String rawText) {
        try {
            JsonReader strict = new JsonReader(new StringReader(rawText));
            strict.setStrictness(Strictness.STRICT);
            STRICT_GSON.getAdapter(JsonElement.class).read(strict);
            return strict.peek() != JsonToken.END_DOCUMENT;
        } catch (Exception e) {
            return true;
        }
    }

    private static boolean upgradeByCategory(String remappedPath, DataLocation loc, JsonObject root) {
        String cat = loc.category();
        boolean changed = upgradeRootLoadConditions(root, cat);
        if ("worldgen/feature".equals(cat) || "worldgen/carver".equals(cat)) {
            changed |= unwrapTopConfig(root, "worldgen/feature".equals(cat));
        } else if ("worldgen/noise".equals(cat)) {
            changed |= upgradeNoiseParameters(root);
        } else if ("worldgen/noise_settings".equals(cat)) {
            changed |= upgradeNoiseSettings(root);
        } else if ("worldgen/biome".equals(cat)) {
            changed |= upgradeBiome(root);
        } else if ("worldgen/structure".equals(cat)) {
            changed |= upgradeStructure(root);
        } else if ("trim_material".equals(cat)) {
            changed |= upgradeTrimMaterial(loc.namespace(), root);
        } else if ("damage_type".equals(cat)) {
            changed |= upgradeDamageType(root);
        } else if ("dimension_type".equals(cat)) {
            changed |= upgradeDimensionType(root);
        } else if ("recipe".equals(cat) || "recipes".equals(cat)) {
            changed |= upgradeRecipe(root);
        } else if ("advancement".equals(cat) || "advancements".equals(cat)) {
            changed |= upgradeAdvancement(root);
            changed |= upgradeConditionsRecursive(root);
        } else if ("tags".equals(cat) || cat.startsWith("tags/")) {
            changed |= upgradeTagFile(remappedPath, root);
        } else if ("loot_table".equals(cat) || "loot_tables".equals(cat)) {
            changed |= upgradeLootTable(root);
            changed |= upgradeConditionsRecursive(root);
        } else if (CONDITION_CATEGORIES.contains(cat)) {
            changed |= upgradeConditionsRecursive(root);
        }

        if (cat.startsWith("worldgen/") || "twilight".equals(cat) || "data_maps".equals(cat)) {
            changed |= upgradeWorldgenRecursive(root);
        }
        return changed;
    }

    private static boolean upgradeTagFile(String remappedPath, JsonObject root) {
        if (!(root.get("values") instanceof JsonArray values)) {
            return false;
        }
        boolean isBiomeTag = remappedPath != null
                && (remappedPath.contains("/tags/worldgen/biome/") || remappedPath.contains("/tags/biome/"));
        boolean changed = false;
        for (int i = 0; i < values.size(); i++) {
            JsonElement el = values.get(i);
            if (el instanceof JsonPrimitive prim && prim.isString()) {
                String s = prim.getAsString();
                if (isBiomeTag && ("#forge:is_sandy".equals(s) || "#forge:is_snowy".equals(s) || "#forge:is_swamp".equals(s))) {
                    values.set(i, new JsonPrimitive("#c:" + s.substring("#forge:".length())));
                    changed = true;
                } else if ("#minecraft:nether_carver_replaceables".equals(s)) {
                    JsonObject obj = new JsonObject();
                    obj.addProperty("id", "#minecraft:nether_carver_replaceables");
                    obj.addProperty("required", false);
                    values.set(i, obj);
                    changed = true;
                }
            } else if (el instanceof JsonObject obj && obj.get("id") instanceof JsonPrimitive idPrim && idPrim.isString()) {
                String s = idPrim.getAsString();
                if (isBiomeTag && ("#forge:is_sandy".equals(s) || "#forge:is_snowy".equals(s) || "#forge:is_swamp".equals(s))) {
                    obj.addProperty("id", "#c:" + s.substring("#forge:".length()));
                    changed = true;
                } else if ("#minecraft:nether_carver_replaceables".equals(s)
                        && (!obj.has("required") || obj.get("required").getAsBoolean())) {
                    obj.addProperty("required", false);
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static boolean upgradeRootLoadConditions(JsonObject root, String cat) {
        JsonArray raw = null;
        if (root.get("neoforge:conditions") instanceof JsonArray nf) {
            root.remove("neoforge:conditions");
            raw = nf;
        } else if (root.get("forge:conditions") instanceof JsonArray fg) {
            root.remove("forge:conditions");
            raw = fg;
        } else if (("recipe".equals(cat) || "recipes".equals(cat))
                && root.get("conditions") instanceof JsonArray conds) {
            root.remove("conditions");
            raw = conds;
        }
        if (raw == null) {
            return false;
        }
        if (!root.has("fabric:load_conditions")) {
            JsonArray fabricConds = new JsonArray();
            for (JsonElement el : raw) {
                JsonObject converted = convertNeoForgeLoadCondition(el);
                if (converted != null) {
                    fabricConds.add(converted);
                }
            }
            if (!fabricConds.isEmpty()) {
                root.add("fabric:load_conditions", fabricConds);
            }
        }
        return true;
    }

    private static JsonObject convertNeoForgeLoadCondition(JsonElement el) {
        if (!(el instanceof JsonObject obj)) {
            return null;
        }
        String rawType = null;
        if (obj.get("type") instanceof JsonPrimitive tp && tp.isString()) {
            rawType = tp.getAsString();
        } else if (obj.get("condition") instanceof JsonPrimitive cp && cp.isString()) {
            rawType = cp.getAsString();
        }
        if (rawType == null) {
            return null;
        }
        if (rawType.startsWith("fabric:")) {
            JsonObject copy = obj.deepCopy();
            if (!copy.has("condition")) {
                copy.addProperty("condition", rawType);
                copy.remove("type");
            }
            return copy;
        }
        String path = rawType.indexOf(':') >= 0 ? rawType.substring(rawType.indexOf(':') + 1) : rawType;
        if ("mod_loaded".equals(path) && obj.get("modid") instanceof JsonPrimitive mp && mp.isString()) {
            JsonObject out = new JsonObject();
            out.addProperty("condition", "fabric:all_mods_loaded");
            JsonArray values = new JsonArray();
            values.add(mp.getAsString());
            out.add("values", values);
            return out;
        }
        if ("not".equals(path) && obj.has("value")) {
            JsonObject inner = convertNeoForgeLoadCondition(obj.get("value"));
            if (inner == null) {
                return null;
            }
            JsonObject out = new JsonObject();
            out.addProperty("condition", "fabric:not");
            out.add("value", inner);
            return out;
        }
        if (("and".equals(path) || "or".equals(path)) && obj.get("values") instanceof JsonArray arr) {
            JsonArray vals = new JsonArray();
            for (JsonElement child : arr) {
                JsonObject conv = convertNeoForgeLoadCondition(child);
                if (conv != null) {
                    vals.add(conv);
                }
            }
            if (vals.isEmpty()) {
                return null;
            }
            JsonObject out = new JsonObject();
            out.addProperty("condition", "fabric:" + path);
            out.add("values", vals);
            return out;
        }
        if ("true".equals(path)) {
            JsonObject out = new JsonObject();
            out.addProperty("condition", "fabric:true");
            return out;
        }
        if ("false".equals(path)) {
            JsonObject out = new JsonObject();
            out.addProperty("condition", "fabric:false");
            return out;
        }
        if ("tag_empty".equals(path) && obj.get("tag") instanceof JsonPrimitive tp && tp.isString()) {
            JsonObject populated = new JsonObject();
            populated.addProperty("condition", "fabric:tags_populated");
            JsonArray vals = new JsonArray();
            vals.add(tp.getAsString());
            populated.add("values", vals);
            JsonObject out = new JsonObject();
            out.addProperty("condition", "fabric:not");
            out.add("value", populated);
            return out;
        }
        if ("item_exists".equals(path) && obj.get("item") instanceof JsonPrimitive ip && ip.isString()) {
            JsonObject out = new JsonObject();
            out.addProperty("condition", "fabric:registry_contains");
            out.addProperty("registry", "minecraft:item");
            JsonArray vals = new JsonArray();
            vals.add(ip.getAsString());
            out.add("values", vals);
            return out;
        }
        return null;
    }

    private static boolean upgradeRecipe(JsonObject root) {
        boolean changed = false;
        if (root.get("type") instanceof JsonPrimitive tp && tp.isString()) {
            String recipeType = tp.getAsString();
            if ("vampirism:alchemical_table".equals(recipeType) && !root.has("common_info")) {
                root.add("common_info", new JsonObject());
                changed = true;
            } else if ("vampirism:alchemical_cauldron".equals(recipeType) && !root.has("info")) {
                root.add("info", new JsonObject());
                changed = true;
            }
        }
        if (root.get("key") instanceof JsonObject keyMap) {
            for (String k : List.copyOf(keyMap.keySet())) {
                JsonElement orig = keyMap.get(k);
                JsonElement upgraded = upgradeIngredientJson(orig);
                if (upgraded != orig) {
                    keyMap.add(k, upgraded);
                    changed = true;
                }
            }
        }
        for (String field : RECIPE_SINGLE_INGREDIENT_FIELDS) {
            if (root.has(field)) {
                JsonElement orig = root.get(field);
                JsonElement upgraded = upgradeIngredientJson(orig);
                if (upgraded != orig) {
                    root.add(field, upgraded);
                    changed = true;
                }
            }
        }
        if (root.get("ingredients") instanceof JsonArray ingArr) {
            for (int i = 0; i < ingArr.size(); i++) {
                JsonElement orig = ingArr.get(i);
                JsonElement upgraded = upgradeIngredientJson(orig);
                if (upgraded != orig) {
                    ingArr.set(i, upgraded);
                    changed = true;
                }
            }
        }
        if (root.get("skill") instanceof JsonArray skillArr) {
            for (int i = 0; i < skillArr.size(); i++) {
                JsonElement el = skillArr.get(i);
                if (el instanceof JsonPrimitive p && p.isString()) {
                    String remapped = LEGACY_SKILL_RENAMES.get(p.getAsString());
                    if (remapped != null) {
                        skillArr.set(i, new JsonPrimitive(remapped));
                        changed = true;
                    }
                }
            }
        } else if (root.get("skill") instanceof JsonPrimitive sp && sp.isString()) {
            String remapped = LEGACY_SKILL_RENAMES.get(sp.getAsString());
            if (remapped != null) {
                root.addProperty("skill", remapped);
                changed = true;
            }
        }
        changed |= upgradeNestedRecipeIngredientsRecursive(root);
        changed |= upgradeCompoundHolderSetsRecursive(root);
        changed |= upgradeComponentsRecursive(root);
        return changed;
    }

    private static boolean upgradeNestedRecipeIngredientsRecursive(JsonElement el) {
        boolean changed = false;
        if (el instanceof JsonObject obj) {
            if (obj.get("key") instanceof JsonObject keyMap) {
                for (String k : List.copyOf(keyMap.keySet())) {
                    JsonElement orig = keyMap.get(k);
                    JsonElement upgraded = upgradeIngredientJson(orig);
                    if (upgraded != orig) {
                        keyMap.add(k, upgraded);
                        changed = true;
                    }
                }
            }
            for (String key : List.copyOf(obj.keySet())) {
                if ("fabric:load_conditions".equals(key) || "result".equals(key)) {
                    continue;
                }
                JsonElement val = obj.get(key);
                if (val instanceof JsonObject child && child.has("neoforge:ingredient_type")) {
                    JsonElement upgraded = upgradeIngredientJson(child);
                    if (upgraded != child) {
                        obj.add(key, upgraded);
                        changed = true;
                        continue;
                    }
                }
                changed |= upgradeNestedRecipeIngredientsRecursive(val);
            }
        } else if (el instanceof JsonArray arr) {
            for (int i = 0; i < arr.size(); i++) {
                JsonElement val = arr.get(i);
                if (val instanceof JsonObject child && child.has("neoforge:ingredient_type")) {
                    JsonElement upgraded = upgradeIngredientJson(child);
                    if (upgraded != child) {
                        arr.set(i, upgraded);
                        changed = true;
                        continue;
                    }
                }
                changed |= upgradeNestedRecipeIngredientsRecursive(val);
            }
        }
        return changed;
    }

    private static JsonElement upgradeIngredientJson(JsonElement el) {
        if (el == null || el.isJsonPrimitive() || el.isJsonNull()) {
            return el;
        }
        if (el instanceof JsonObject obj) {
            if (obj.has("fabric:type")) {
                return el;
            }
            if (obj.get("neoforge:ingredient_type") instanceof JsonPrimitive tp && tp.isString()) {
                String t = tp.getAsString();
                if ("neoforge:components".equals(t) || "neoforge:data_component".equals(t)) {
                    if (obj.has("items")) {
                        return upgradeIngredientJson(obj.get("items"));
                    }
                    if (obj.has("item")) {
                        return upgradeIngredientJson(obj.get("item"));
                    }
                } else if ("neoforge:difference".equals(t) && obj.has("base")) {
                    return upgradeIngredientJson(obj.get("base"));
                } else if ("neoforge:intersection".equals(t)
                        && obj.get("children") instanceof JsonArray children && !children.isEmpty()) {
                    return upgradeIngredientJson(children.get(0));
                } else if ("neoforge:compound".equals(t)
                        && obj.get("children") instanceof JsonArray children) {
                    return flattenIngredientAlternatives(children);
                }
            }
            if (obj.get("type") instanceof JsonPrimitive tp && tp.isString()) {
                String t = tp.getAsString();
                if ((t.startsWith("forge:") || t.startsWith("neoforge:")) && obj.has("item")) {
                    return upgradeIngredientJson(obj.get("item"));
                }
                if ((t.startsWith("forge:") || t.startsWith("neoforge:")) && obj.has("items")) {
                    return upgradeIngredientJson(obj.get("items"));
                }
                if ((t.startsWith("forge:") || t.startsWith("neoforge:")) && obj.has("base")) {
                    return upgradeIngredientJson(obj.get("base"));
                }
                if ((t.startsWith("forge:") || t.startsWith("neoforge:"))
                        && obj.get("children") instanceof JsonArray children) {
                    return flattenIngredientAlternatives(children);
                }
            }
            if (obj.get("item") instanceof JsonPrimitive ip && ip.isString()) {
                String id = LEGACY_ITEM_RENAMES.getOrDefault(ip.getAsString(), ip.getAsString());
                return new JsonPrimitive(id);
            }
            if (obj.get("tag") instanceof JsonPrimitive tp && tp.isString()) {
                String tag = tp.getAsString();
                return new JsonPrimitive(tag.startsWith("#") ? tag : "#" + tag);
            }
            if (obj.get("items") instanceof JsonPrimitive ip && ip.isString()) {
                String id = LEGACY_ITEM_RENAMES.getOrDefault(ip.getAsString(), ip.getAsString());
                return new JsonPrimitive(id);
            }
            if (obj.get("items") instanceof JsonArray itemsArr) {
                return flattenIngredientAlternatives(itemsArr);
            }
            return el;
        }
        if (el instanceof JsonArray arr) {
            return flattenIngredientAlternatives(arr);
        }
        return el;
    }

    private static JsonElement flattenIngredientAlternatives(JsonArray arr) {
        Set<String> items = new LinkedHashSet<>();
        String firstTag = null;
        boolean modified = false;
        for (JsonElement child : arr) {
            JsonElement upgraded = upgradeIngredientJson(child);
            if (upgraded != child) {
                modified = true;
            }
            if (upgraded instanceof JsonPrimitive p && p.isString()) {
                String s = p.getAsString();
                if (s.startsWith("#")) {
                    if (firstTag == null) {
                        firstTag = s;
                    }
                    modified = true;
                } else {
                    items.add(LEGACY_ITEM_RENAMES.getOrDefault(s, s));
                }
            } else if (upgraded instanceof JsonArray nested) {
                modified = true;
                for (JsonElement n : nested) {
                    if (n instanceof JsonPrimitive p && p.isString()) {
                        String s = p.getAsString();
                        if (s.startsWith("#")) {
                            if (firstTag == null) {
                                firstTag = s;
                            }
                        } else {
                            items.add(LEGACY_ITEM_RENAMES.getOrDefault(s, s));
                        }
                    }
                }
            }
        }
        if (firstTag != null && items.isEmpty()) {
            return new JsonPrimitive(firstTag);
        }
        if (firstTag != null) {
            // MC 26.3 Ingredient JSON arrays cannot mix #tag strings with item IDs; prefer the tag.
            return new JsonPrimitive(firstTag);
        }
        if (items.size() == 1) {
            return new JsonPrimitive(items.iterator().next());
        }
        if (!items.isEmpty()) {
            if (!modified && items.size() == arr.size()) {
                return arr;
            }
            JsonArray out = new JsonArray();
            for (String item : items) {
                out.add(item);
            }
            return out;
        }
        return arr;
    }

    private static boolean upgradeCompoundHolderSetsRecursive(JsonElement el) {
        boolean changed = false;
        if (el instanceof JsonObject obj) {
            for (String key : List.copyOf(obj.keySet())) {
                if ("fabric:load_conditions".equals(key)) {
                    continue;
                }
                JsonElement val = obj.get(key);
                if (val instanceof JsonObject child
                        && child.get("type") instanceof JsonPrimitive tp && tp.isString()
                        && (tp.getAsString().startsWith("neoforge:") || tp.getAsString().startsWith("forge:"))) {
                    String resolved = extractFirstStringBiomeRef(child);
                    if (resolved != null) {
                        obj.addProperty(key, resolved);
                        changed = true;
                        continue;
                    }
                }
                changed |= upgradeCompoundHolderSetsRecursive(val);
            }
        } else if (el instanceof JsonArray arr) {
            for (int i = 0; i < arr.size(); i++) {
                JsonElement val = arr.get(i);
                if (val instanceof JsonObject child
                        && child.get("type") instanceof JsonPrimitive tp && tp.isString()
                        && (tp.getAsString().startsWith("neoforge:") || tp.getAsString().startsWith("forge:"))) {
                    String resolved = extractFirstStringBiomeRef(child);
                    if (resolved != null) {
                        arr.set(i, new JsonPrimitive(resolved));
                        changed = true;
                        continue;
                    }
                }
                changed |= upgradeCompoundHolderSetsRecursive(val);
            }
        }
        return changed;
    }

    private static boolean upgradeAdvancement(JsonObject root) {
        boolean changed = upgradeComponentsRecursive(root);
        changed |= remapLegacyItemRefsRecursive(root);
        if (root.get("criteria") instanceof JsonObject criteria) {
            for (Map.Entry<String, JsonElement> entry : criteria.entrySet()) {
                if (!(entry.getValue() instanceof JsonObject criterion)) {
                    continue;
                }
                String trigger = criterion.get("trigger") instanceof JsonPrimitive tp && tp.isString()
                        ? tp.getAsString()
                        : "";
                JsonObject conds = criterion.get("conditions") instanceof JsonObject co ? co : null;
                if (conds == null) {
                    continue;
                }
                if ("minecraft:recipe_unlocked".equals(trigger)
                        && conds.has("recipe") && !conds.has("recipes")) {
                    conds.add("recipes", conds.remove("recipe"));
                    changed = true;
                } else if ("minecraft:recipe_crafted".equals(trigger)
                        && conds.has("recipe_id") && !conds.has("recipes")) {
                    conds.add("recipes", conds.remove("recipe_id"));
                    changed = true;
                }
                if (conds.get("recipes") instanceof JsonPrimitive rp && rp.isString()) {
                    String remappedRecipe = LEGACY_RECIPE_RENAMES.get(rp.getAsString());
                    if (remappedRecipe != null) {
                        conds.addProperty("recipes", remappedRecipe);
                        changed = true;
                    }
                } else if (conds.get("recipes") instanceof JsonArray rArr) {
                    for (int i = 0; i < rArr.size(); i++) {
                        if (rArr.get(i) instanceof JsonPrimitive rp && rp.isString()) {
                            String remappedRecipe = LEGACY_RECIPE_RENAMES.get(rp.getAsString());
                            if (remappedRecipe != null) {
                                rArr.set(i, new JsonPrimitive(remappedRecipe));
                                changed = true;
                            }
                        }
                    }
                }
                if ("vampirism:faction".equals(trigger)) {
                    String fType = conds.get("type") instanceof JsonPrimitive ftp && ftp.isString()
                            ? ftp.getAsString()
                            : "level";
                    conds.remove("type");
                    criterion.addProperty("trigger", "lord".equals(fType) ? "factionapi:lord" : "factionapi:faction");
                    if (conds.get("faction") instanceof JsonObject fObj
                            && fObj.get("id") instanceof JsonPrimitive fid && fid.isString()) {
                        conds.addProperty("faction", fid.getAsString());
                    }
                    changed = true;
                }

                // Single-predicate LootItemCondition fields in MC 26.3 advancements.
                for (String key : List.copyOf(conds.keySet())) {
                    boolean isEntityField = ADVANCEMENT_ENTITY_PREDICATE_FIELDS.contains(key);
                    boolean isLocationField = "location".equals(key);
                    if (isEntityField || isLocationField) {
                        JsonElement val = conds.get(key);
                        JsonElement converted = upgradeAdvancementConditionField(val, isEntityField);
                        if (converted == null) {
                            conds.remove(key);
                            changed = true;
                        } else if (converted != val) {
                            conds.add(key, converted);
                            changed = true;
                        }
                    } else if ("victims".equals(key) && conds.get(key) instanceof JsonArray victims) {
                        for (int i = 0; i < victims.size(); i++) {
                            JsonElement orig = victims.get(i);
                            JsonElement conv = upgradeAdvancementConditionField(orig, true);
                            if (conv != null && conv != orig) {
                                victims.set(i, conv);
                                changed = true;
                            }
                        }
                    }
                }
                changed |= remapLegacyItemRefsRecursive(conds);
            }
        }
        return changed;
    }

    private static JsonElement upgradeAdvancementConditionField(JsonElement val, boolean isEntityPredicateField) {
        if (val instanceof JsonArray arr) {
            if (arr.isEmpty()) {
                return null;
            }
            if (arr.size() == 1) {
                JsonElement single = arr.get(0);
                JsonElement upgraded = upgradeAdvancementConditionField(single, isEntityPredicateField);
                return upgraded != null ? upgraded : single;
            }
            JsonObject allOf = new JsonObject();
            allOf.addProperty("type", "minecraft:all_of");
            allOf.add("terms", arr);
            return allOf;
        }
        if (val instanceof JsonObject obj && isEntityPredicateField) {
            if (obj.get("condition") instanceof JsonPrimitive cp && cp.isString() && !obj.has("type")) {
                obj.add("type", obj.remove("condition"));
            }
            String t = obj.get("type") instanceof JsonPrimitive tp && tp.isString() ? tp.getAsString() : null;
            String normalizedType = t != null && t.indexOf(':') < 0 ? "minecraft:" + t : t;
            boolean alreadyLootCondition = normalizedType != null && KNOWN_LOOT_CONDITION_TYPES.contains(normalizedType);
            if (!alreadyLootCondition) {
                JsonObject pred = obj.deepCopy();
                upgradeEntityPredicate(pred);
                JsonObject wrapped = new JsonObject();
                wrapped.addProperty("type", "minecraft:entity_properties");
                wrapped.addProperty("entity", "this");
                wrapped.add("predicate", pred);
                return wrapped;
            }
        }
        return val;
    }

    private static boolean remapLegacyItemRefsRecursive(JsonElement el) {
        boolean changed = false;
        if (el instanceof JsonObject obj) {
            for (String key : List.copyOf(obj.keySet())) {
                JsonElement v = obj.get(key);
                if (("items".equals(key) || "item".equals(key) || "id".equals(key) || "name".equals(key))
                        && v instanceof JsonPrimitive p && p.isString()) {
                    String renamed = LEGACY_ITEM_RENAMES.get(p.getAsString());
                    if (renamed != null) {
                        obj.addProperty(key, renamed);
                        changed = true;
                        continue;
                    }
                }
                changed |= remapLegacyItemRefsRecursive(v);
            }
        } else if (el instanceof JsonArray arr) {
            for (int i = 0; i < arr.size(); i++) {
                JsonElement v = arr.get(i);
                if (v instanceof JsonPrimitive p && p.isString()) {
                    String renamed = LEGACY_ITEM_RENAMES.get(p.getAsString());
                    if (renamed != null) {
                        arr.set(i, new JsonPrimitive(renamed));
                        changed = true;
                        continue;
                    }
                }
                changed |= remapLegacyItemRefsRecursive(v);
            }
        }
        return changed;
    }

    private static boolean upgradeComponentsRecursive(JsonElement el) {
        boolean changed = false;
        if (el instanceof JsonObject obj) {
            if (obj.get("components") instanceof JsonObject comps) {
                if (comps.remove("minecraft:map_color") != null) {
                    changed = true;
                }
                if (comps.get("minecraft:custom_model_data") instanceof JsonPrimitive p && p.isNumber()) {
                    JsonObject cmd = new JsonObject();
                    JsonArray floats = new JsonArray();
                    floats.add(p.getAsNumber());
                    cmd.add("floats", floats);
                    comps.add("minecraft:custom_model_data", cmd);
                    changed = true;
                }
            }
            for (String key : List.copyOf(obj.keySet())) {
                changed |= upgradeComponentsRecursive(obj.get(key));
            }
        } else if (el instanceof JsonArray arr) {
            for (JsonElement item : arr) {
                changed |= upgradeComponentsRecursive(item);
            }
        }
        return changed;
    }

    private static boolean unwrapTopConfig(JsonObject root, boolean isFeature) {
        boolean changed = false;
        if (root.get("config") instanceof JsonObject configObj) {
            for (Map.Entry<String, JsonElement> e : configObj.entrySet()) {
                if (!root.has(e.getKey())) {
                    root.add(e.getKey(), e.getValue());
                }
            }
            root.remove("config");
            changed = true;
        }
        if (isFeature) {
            if (root.has("dirt_provider") && !root.has("below_trunk_provider")) {
                root.add("below_trunk_provider", root.remove("dirt_provider"));
                changed = true;
            }
            if (root.get("type") instanceof JsonPrimitive tp && tp.isString()) {
                String tVal = tp.getAsString();
                if ("minecraft:forest_rock".equals(tVal)) {
                    root.addProperty("type", "minecraft:block_blob");
                    if (!root.has("can_place_on")) {
                        JsonObject pred = new JsonObject();
                        pred.addProperty("type", "minecraft:matching_block_tag");
                        pred.addProperty("tag", "minecraft:forest_rock_can_place_on");
                        root.add("can_place_on", pred);
                    }
                    changed = true;
                } else if (("minecraft:random_patch".equals(tVal)
                        || "minecraft:flower".equals(tVal)
                        || "minecraft:no_bonemeal_flower".equals(tVal))
                        && root.get("feature") instanceof JsonObject outer
                        && outer.get("feature") instanceof JsonObject inner
                        && inner.has("type")) {
                    JsonObject replacement = inner.deepCopy();
                    for (String k : List.copyOf(root.keySet())) {
                        root.remove(k);
                    }
                    for (Map.Entry<String, JsonElement> e : replacement.entrySet()) {
                        root.add(e.getKey(), e.getValue());
                    }
                    unwrapTopConfig(root, true);
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static boolean upgradeNoiseParameters(JsonObject root) {
        if (!root.has("firstOctave") || root.has("base_octave")) {
            return false;
        }
        JsonElement firstOctave = root.remove("firstOctave");
        JsonElement ampsEl = root.remove("amplitudes");
        int octaveCount = 1;
        double baseAmplitude = 1.0;
        if (ampsEl instanceof JsonArray arr && arr.size() > 0) {
            octaveCount = arr.size();
            JsonElement first = arr.get(0);
            if (first instanceof JsonPrimitive p && p.isNumber()) {
                baseAmplitude = p.getAsDouble();
            }
        }
        root.add("base_amplitude", new JsonPrimitive(baseAmplitude));
        root.add("base_octave", firstOctave);
        root.add("octave_count", new JsonPrimitive(octaveCount));
        return true;
    }

    private static boolean upgradeNoiseSettings(JsonObject root) {
        boolean changed = false;
        if (root.has("surface_rule") && !root.has("material_rule")) {
            root.add("material_rule", root.remove("surface_rule"));
            changed = true;
        }
        boolean aquifersEnabled = false;
        if (root.get("aquifers_enabled") instanceof JsonPrimitive p && p.isBoolean()) {
            aquifersEnabled = p.getAsBoolean();
            root.remove("aquifers_enabled");
            changed = true;
        }
        if (root.has("ore_veins_enabled")) {
            root.remove("ore_veins_enabled");
            changed = true;
        }
        if (root.get("noise_router") instanceof JsonObject router) {
            if (router.has("preliminary_surface_level") && !router.has("chunk_surface_level")) {
                router.add("chunk_surface_level", router.remove("preliminary_surface_level"));
                changed = true;
            }
            JsonElement barrier = router.remove("barrier");
            JsonElement fluidFlood = router.remove("fluid_level_floodedness");
            JsonElement fluidSpread = router.remove("fluid_level_spread");
            JsonElement lava = router.remove("lava");
            router.remove("vein_toggle");
            router.remove("vein_ridged");
            router.remove("vein_gap");
            if (barrier != null || fluidFlood != null || fluidSpread != null || lava != null) {
                changed = true;
                if (aquifersEnabled && !root.has("aquifers")) {
                    JsonObject aq = new JsonObject();
                    aq.add("barrier", barrier != null ? barrier : new JsonPrimitive(0.0));
                    aq.add("exclusion", new JsonPrimitive(0.0));
                    aq.add("fluid_level_floodedness", fluidFlood != null ? fluidFlood : new JsonPrimitive(0.0));
                    aq.add("fluid_level_spread", fluidSpread != null ? fluidSpread : new JsonPrimitive(0.0));
                    aq.add("lava", lava != null ? lava : new JsonPrimitive(0.0));
                    aq.add("surface_level", new JsonPrimitive(0.0));
                    root.add("aquifers", aq);
                }
            }
        }
        return changed;
    }

    private static boolean upgradeBiome(JsonObject root) {
        boolean changed = false;
        if (root.get("carvers") instanceof JsonObject carversMap) {
            JsonArray flat = new JsonArray();
            for (Map.Entry<String, JsonElement> e : carversMap.entrySet()) {
                if (e.getValue() instanceof JsonArray arr) {
                    for (JsonElement item : arr) {
                        flat.add(item);
                    }
                } else if (e.getValue() != null && e.getValue().isJsonPrimitive()) {
                    flat.add(e.getValue());
                }
            }
            root.add("carvers", flat);
            changed = true;
        }
        JsonObject attrs = root.get("attributes") instanceof JsonObject a ? a : new JsonObject();
        boolean touchedAttrs = false;

        if (root.get("effects") instanceof JsonObject effects) {
            touchedAttrs |= migrateEffectAttr(effects, "fog_color", attrs, "minecraft:visual/fog_color");
            touchedAttrs |= migrateEffectAttr(effects, "sky_color", attrs, "minecraft:visual/sky_color");
            touchedAttrs |= migrateEffectAttr(effects, "water_fog_color", attrs, "minecraft:visual/water_fog_color");
            if (effects.has("mood_sound") && !attrs.has("minecraft:audio/ambient_sounds")) {
                JsonObject amb = new JsonObject();
                amb.add("mood", effects.remove("mood_sound"));
                attrs.add("minecraft:audio/ambient_sounds", amb);
                touchedAttrs = true;
            }
            if (effects.remove("music") != null) {
                touchedAttrs = true;
            }
            if (effects.get("grass_color_modifier") instanceof JsonPrimitive gp && gp.isString()) {
                String gcm = gp.getAsString();
                if (!VALID_GRASS_COLOR_MODIFIERS.contains(gcm)) {
                    String lower = gcm.toLowerCase(Locale.ROOT);
                    String normalized = lower.contains("dark_forest")
                            ? "dark_forest"
                            : (lower.contains("swamp") ? "swamp" : "none");
                    effects.addProperty("grass_color_modifier", normalized);
                    changed = true;
                }
            }
        }

        if (root.has("creature_spawn_probability")) {
            JsonElement csp = root.remove("creature_spawn_probability");
            if (!attrs.has("minecraft:gameplay/creature_world_gen_spawn_probability")) {
                attrs.add("minecraft:gameplay/creature_world_gen_spawn_probability", csp);
            }
            changed = true;
        }

        if (root.has("spawners") || root.has("spawn_costs")) {
            JsonElement spawnersEl = root.remove("spawners");
            JsonElement costsEl = root.remove("spawn_costs");
            if (!attrs.has("minecraft:gameplay/natural_mob_spawns")) {
                JsonObject natural = new JsonObject();
                JsonObject arg = new JsonObject();
                arg.add("spawn_costs", costsEl instanceof JsonObject co ? co : new JsonObject());
                arg.add("spawns_by_category", spawnersEl instanceof JsonObject sp ? convertSpawnerCategories(sp) : new JsonObject());
                natural.add("argument", arg);
                natural.addProperty("modifier", "overlay");
                attrs.add("minecraft:gameplay/natural_mob_spawns", natural);
            }
            changed = true;
        }
        if (attrs.get("minecraft:gameplay/natural_mob_spawns") instanceof JsonObject natural
                && natural.has("argument")
                && !natural.has("modifier")) {
            natural.addProperty("modifier", "overlay");
            changed = true;
        }

        if (touchedAttrs || !attrs.isEmpty() && !root.has("attributes")) {
            root.add("attributes", attrs);
            changed = true;
        }
        return changed;
    }

    private static boolean upgradeStructure(JsonObject root) {
        boolean changed = false;
        if (root.get("spawn_overrides") instanceof JsonObject overrides) {
            List<String> invalid = overrides.keySet().stream()
                    .filter(k -> k.indexOf(':') >= 0)
                    .toList();
            for (String k : invalid) {
                overrides.remove(k);
                changed = true;
            }
        }
        if (root.get("biomes") instanceof JsonObject biomeObj
                && biomeObj.get("type") instanceof JsonPrimitive bt
                && bt.isString()) {
            String t = bt.getAsString();
            if (t.startsWith("neoforge:") || t.startsWith("forge:")) {
                String resolved = extractFirstStringBiomeRef(biomeObj);
                root.addProperty("biomes", resolved != null ? resolved : "#minecraft:is_overworld");
                changed = true;
            }
        }
        return changed;
    }

    private static String extractFirstStringBiomeRef(JsonObject compound) {
        if (compound.get("values") instanceof JsonArray arr) {
            for (JsonElement item : arr) {
                if (item instanceof JsonPrimitive p && p.isString()) {
                    return p.getAsString();
                }
                if (item instanceof JsonObject nested) {
                    String inner = extractFirstStringBiomeRef(nested);
                    if (inner != null) {
                        return inner;
                    }
                }
            }
        }
        if (compound.get("value") instanceof JsonPrimitive p && p.isString()) {
            return p.getAsString();
        }
        if (compound.get("value") instanceof JsonObject nested) {
            return extractFirstStringBiomeRef(nested);
        }
        return null;
    }

    private static boolean migrateEffectAttr(JsonObject effects, String key, JsonObject attrs, String attrKey) {
        if (!effects.has(key)) {
            return false;
        }
        JsonElement val = effects.remove(key);
        if (!attrs.has(attrKey)) {
            attrs.add(attrKey, val);
        }
        return true;
    }

    private static JsonObject convertSpawnerCategories(JsonObject legacySpawners) {
        JsonObject out = new JsonObject();
        for (Map.Entry<String, JsonElement> catEntry : legacySpawners.entrySet()) {
            if (!(catEntry.getValue() instanceof JsonArray arr) || arr.isEmpty()) {
                continue;
            }
            String rawCategory = catEntry.getKey();
            String targetCategory = rawCategory.indexOf(':') >= 0 ? "monster" : rawCategory;
            JsonArray converted = out.get(targetCategory) instanceof JsonArray existing ? existing : new JsonArray();
            for (JsonElement el : arr) {
                if (!(el instanceof JsonObject obj)) {
                    converted.add(el);
                    continue;
                }
                JsonObject next = obj.deepCopy();
                upgradeSpawnerEntryCount(next);
                converted.add(next);
            }
            if (!converted.isEmpty()) {
                out.add(targetCategory, converted);
            }
        }
        return out;
    }

    private static boolean upgradeSpawnerEntryCount(JsonObject entry) {
        if (entry.has("count") || (!entry.has("minCount") && !entry.has("maxCount"))) {
            return false;
        }
        int min = entry.get("minCount") instanceof JsonPrimitive p && p.isNumber() ? p.getAsInt() : 1;
        int max = entry.get("maxCount") instanceof JsonPrimitive p && p.isNumber() ? p.getAsInt() : min;
        entry.remove("minCount");
        entry.remove("maxCount");
        if (min >= max) {
            entry.add("count", new JsonPrimitive(Math.max(1, max)));
        } else {
            JsonObject uniform = new JsonObject();
            uniform.addProperty("type", "minecraft:uniform");
            uniform.addProperty("min_inclusive", min);
            uniform.addProperty("max_inclusive", max);
            entry.add("count", uniform);
        }
        return true;
    }

    private static boolean upgradeTrimMaterial(String namespace, JsonObject root) {
        if (!root.has("asset_name") || root.has("palette_id")) {
            return false;
        }
        String assetName = root.remove("asset_name").getAsString();
        String prefix = namespace + "_";
        String paletteName = assetName.startsWith(prefix) ? assetName.substring(prefix.length()) : assetName;
        root.addProperty("palette_id", namespace + ":trim/" + paletteName);
        return true;
    }

    private static boolean upgradeDamageType(JsonObject root) {
        boolean changed = false;
        if (root.get("effects") instanceof JsonPrimitive p && p.isString()) {
            String eff = p.getAsString();
            if (!VALID_DAMAGE_EFFECTS.contains(eff)) {
                root.addProperty("effects", "hurt");
                changed = true;
            }
        }
        if (root.get("death_message_type") instanceof JsonPrimitive p && p.isString()) {
            String dmt = p.getAsString();
            if (!VALID_DEATH_MESSAGE_TYPES.contains(dmt)) {
                root.addProperty("death_message_type", "default");
                changed = true;
            }
        }
        return changed;
    }

    private static boolean upgradeDimensionType(JsonObject root) {
        if (!(root.get("attributes") instanceof JsonObject attrs)) {
            return false;
        }
        List<String> toRemove = attrs.keySet().stream()
                .filter(k -> k.startsWith("neoforge:") || k.startsWith("forge:"))
                .toList();
        if (toRemove.isEmpty()) {
            return false;
        }
        for (String k : toRemove) {
            attrs.remove(k);
        }
        return true;
    }

    private static boolean upgradeLootTable(JsonObject root) {
        boolean changed = false;
        if (root.get("pools") instanceof JsonArray pools) {
            for (JsonElement poolEl : pools) {
                if (!(poolEl instanceof JsonObject pool)) {
                    continue;
                }
                changed |= normalizeUniformNumberProvider(pool.get("rolls"));
                changed |= normalizeUniformNumberProvider(pool.get("bonus_rolls"));
                changed |= upgradeLootFunctions(pool.get("functions"));
                changed |= upgradeLootFunctionObject(pool.get("modifier"));
                changed |= upgradeLootEntries(pool.get("entries"));
            }
        }
        changed |= upgradeLootFunctions(root.get("functions"));
        changed |= upgradeLootFunctionObject(root.get("modifier"));
        return changed;
    }

    private static boolean upgradeLootEntries(JsonElement entriesEl) {
        if (!(entriesEl instanceof JsonArray arr)) {
            return false;
        }
        boolean changed = false;
        for (JsonElement item : arr) {
            if (!(item instanceof JsonObject entry)) {
                continue;
            }
            changed |= upgradeLootFunctions(entry.get("functions"));
            changed |= upgradeLootFunctionObject(entry.get("modifier"));
            changed |= upgradeLootEntries(entry.get("children"));
        }
        return changed;
    }

    private static boolean upgradeLootFunctions(JsonElement functionsEl) {
        if (!(functionsEl instanceof JsonArray arr)) {
            return false;
        }
        boolean changed = false;
        for (JsonElement item : arr) {
            changed |= upgradeLootFunctionObject(item);
        }
        return changed;
    }

    private static boolean upgradeLootFunctionObject(JsonElement fnEl) {
        if (!(fnEl instanceof JsonObject fn)) {
            return false;
        }
        String rawId = null;
        if (fn.get("function") instanceof JsonPrimitive fp && fp.isString()) {
            rawId = fp.getAsString();
        } else if (fn.get("type") instanceof JsonPrimitive tp && tp.isString()) {
            rawId = tp.getAsString();
        }
        if (rawId == null || rawId.isEmpty()) {
            return false;
        }
        String id = rawId.startsWith("minecraft:") ? rawId.substring("minecraft:".length()) : rawId;
        boolean changed = false;
        switch (id) {
            case "set_count", "looting_enchant", "enchanted_count_increase" ->
                    changed |= normalizeUniformNumberProvider(fn.get("count"));
            case "enchant_with_levels" ->
                    changed |= normalizeUniformNumberProvider(fn.get("levels"));
            case "set_damage" ->
                    changed |= normalizeUniformNumberProvider(fn.get("damage"));
            case "set_stew_effect" -> {
                if (fn.get("effects") instanceof JsonArray effs) {
                    for (JsonElement effEl : effs) {
                        if (effEl instanceof JsonObject eff) {
                            changed |= normalizeUniformNumberProvider(eff.get("duration"));
                        }
                    }
                }
            }
            case "sequence" -> {
                changed |= upgradeLootFunctions(fn.get("functions"));
                changed |= upgradeLootFunctions(fn.get("modifiers"));
            }
            case "filtered", "modify_contents" -> {
                changed |= upgradeLootFunctionObject(fn.get("modifier"));
                changed |= upgradeLootFunctionObject(fn.get("on_pass"));
                changed |= upgradeLootFunctionObject(fn.get("on_fail"));
            }
            default -> {}
        }
        return changed;
    }

    private static boolean normalizeUniformNumberProvider(JsonElement el) {
        if (!(el instanceof JsonObject obj)) {
            return false;
        }
        boolean changed = false;
        if (!obj.has("type") && obj.has("min") && obj.has("max")
                && isNumberOrProviderObj(obj.get("min"))
                && isNumberOrProviderObj(obj.get("max"))) {
            obj.addProperty("type", "minecraft:uniform");
            changed = true;
        }
        String type = obj.get("type") instanceof JsonPrimitive tp && tp.isString() ? tp.getAsString() : null;
        if (obj.has("min") && obj.has("max")
                && ("minecraft:uniform".equals(type) || "uniform".equals(type))) {
            changed |= normalizeUniformNumberProvider(obj.get("min"));
            changed |= normalizeUniformNumberProvider(obj.get("max"));
        }
        return changed;
    }

    private static boolean isNumberOrProviderObj(JsonElement el) {
        return (el instanceof JsonPrimitive p && p.isNumber()) || el instanceof JsonObject;
    }

    private static boolean upgradeConditionsRecursive(JsonElement el) {
        boolean changed = false;
        if (el instanceof JsonObject obj) {
            if (obj.get("condition") instanceof JsonPrimitive p && p.isString() && !obj.has("type")) {
                obj.add("type", obj.remove("condition"));
                changed = true;
            }
            if (obj.get("type") instanceof JsonPrimitive tp && tp.isString()) {
                String tVal = tp.getAsString();
                if ("minecraft:block_state_property".equals(tVal) || "block_state_property".equals(tVal)) {
                    obj.addProperty("type", "minecraft:match_block");
                    if (obj.has("block") && !obj.has("blocks")) {
                        obj.add("blocks", obj.remove("block"));
                    }
                    if (obj.has("properties") && !obj.has("state")) {
                        obj.add("state", obj.remove("properties"));
                    }
                    changed = true;
                } else if ("minecraft:entity_properties".equals(tVal) || "entity_properties".equals(tVal)) {
                    if (obj.get("predicate") instanceof JsonObject pred) {
                        changed |= upgradeEntityPredicate(pred);
                    }
                } else if ("minecraft:damage_source_properties".equals(tVal) || "damage_source_properties".equals(tVal)) {
                    if (obj.get("predicate") instanceof JsonObject pred) {
                        if (pred.get("source_entity") instanceof JsonObject se) {
                            changed |= upgradeEntityPredicate(se);
                        }
                        if (pred.get("direct_entity") instanceof JsonObject de) {
                            changed |= upgradeEntityPredicate(de);
                        }
                    }
                } else if ("minecraft:item".equals(tVal)
                        && obj.get("name") instanceof JsonPrimitive np && np.isString()) {
                    String renamed = LEGACY_ITEM_RENAMES.get(np.getAsString());
                    if (renamed != null) {
                        obj.addProperty("name", renamed);
                        changed = true;
                    }
                }
            }
            if (obj.get("type_specific") instanceof JsonObject ts
                    && ts.get("type") instanceof JsonPrimitive tsType
                    && tsType.isString()) {
                String mappedKey = mapEntitySubPredicateType(tsType.getAsString());
                obj.remove("type_specific");
                JsonObject payload = ts.deepCopy();
                payload.remove("type");
                if (!obj.has(mappedKey)) {
                    obj.add(mappedKey, payload);
                }
                changed = true;
            }
            if (obj.get("components") instanceof JsonObject comps) {
                if (comps.remove("minecraft:map_color") != null) {
                    changed = true;
                }
                if (comps.get("minecraft:custom_model_data") instanceof JsonPrimitive p && p.isNumber()) {
                    JsonObject cmd = new JsonObject();
                    JsonArray floats = new JsonArray();
                    floats.add(p.getAsNumber());
                    cmd.add("floats", floats);
                    comps.add("minecraft:custom_model_data", cmd);
                    changed = true;
                }
            }
            for (String key : List.copyOf(obj.keySet())) {
                if ("fabric:load_conditions".equals(key)) {
                    continue;
                }
                JsonElement child = obj.get(key);
                JsonElement unwrapped = unwrapLegacyLootNumberProvider(child);
                if (unwrapped != child) {
                    obj.add(key, unwrapped);
                    child = unwrapped;
                    changed = true;
                }
                changed |= upgradeConditionsRecursive(child);
            }
        } else if (el instanceof JsonArray arr) {
            for (int i = 0; i < arr.size(); i++) {
                JsonElement child = arr.get(i);
                JsonElement unwrapped = unwrapLegacyLootNumberProvider(child);
                if (unwrapped != child) {
                    arr.set(i, unwrapped);
                    child = unwrapped;
                    changed = true;
                }
                changed |= upgradeConditionsRecursive(child);
            }
        }
        return changed;
    }

    private static boolean upgradeEntityPredicate(JsonObject pred) {
        boolean changed = false;
        if (pred.has("type") && !pred.has("minecraft:entity_type") && !pred.has("entity_type")) {
            pred.add("minecraft:entity_type", pred.remove("type"));
            changed = true;
        }
        if (pred.get("type_specific") instanceof JsonObject ts
                && ts.get("type") instanceof JsonPrimitive tsType
                && tsType.isString()) {
            String mappedKey = mapEntitySubPredicateType(tsType.getAsString());
            pred.remove("type_specific");
            JsonObject payload = ts.deepCopy();
            payload.remove("type");
            if (!pred.has(mappedKey)) {
                pred.add(mappedKey, payload);
            }
            changed = true;
        }
        if (pred.has("vampirism:faction") && !pred.has("factionapi:faction")) {
            pred.add("factionapi:faction", pred.remove("vampirism:faction"));
            changed = true;
        }
        if (pred.get("factionapi:faction") instanceof JsonObject fpo
                && fpo.get("faction") instanceof JsonObject fObj
                && fObj.get("id") instanceof JsonPrimitive fid && fid.isString()) {
            fpo.addProperty("faction", fid.getAsString());
            changed = true;
        }
        if (pred.get("location") instanceof JsonObject loc) {
            if (loc.has("structure")) {
                JsonElement st = loc.remove("structure");
                if (!loc.has("structures")) {
                    loc.add("structures", st);
                }
                changed = true;
            }
            if (loc.has("biome")) {
                JsonElement b = loc.remove("biome");
                if (!loc.has("biomes")) {
                    loc.add("biomes", b);
                }
                changed = true;
            }
        }
        for (String nestedKey : List.of("vehicle", "passenger", "targeted_entity")) {
            if (pred.get(nestedKey) instanceof JsonObject nested) {
                changed |= upgradeEntityPredicate(nested);
            }
        }
        return changed;
    }

    private static JsonElement unwrapLegacyLootNumberProvider(JsonElement el) {
        JsonElement current = el;
        while (current instanceof JsonObject obj
                && obj.get("type") instanceof JsonPrimitive tp && tp.isString()) {
            String t = tp.getAsString();
            if ("twilightforest:looting_rolls".equals(t) && obj.has("base_value")) {
                current = obj.get("base_value");
            } else if ("twilightforest:multiplayer_rolls".equals(t) && obj.has("default_rolls")) {
                current = obj.get("default_rolls");
            } else {
                break;
            }
        }
        return current;
    }

    private static String mapEntitySubPredicateType(String rawType) {
        if (rawType == null || rawType.isEmpty()) {
            return "minecraft:type_specific/player";
        }
        if ("vampirism:faction".equals(rawType)) {
            return "factionapi:faction";
        }
        boolean vanilla = rawType.indexOf(':') < 0 || rawType.startsWith("minecraft:");
        if (!vanilla) {
            return rawType;
        }
        String base = rawType.startsWith("minecraft:") ? rawType.substring("minecraft:".length()) : rawType;
        if ("slime".equals(base)) {
            return "minecraft:type_specific/cube_mob";
        }
        if (VANILLA_TYPE_SPECIFIC_SUBTYPES.contains(base)) {
            return "minecraft:type_specific/" + base;
        }
        return rawType;
    }

    private static boolean upgradeWorldgenRecursive(JsonElement el) {
        boolean changed = false;
        if (el instanceof JsonObject obj) {
            if (obj.size() <= 2 && obj.get("type") instanceof JsonPrimitive && obj.get("config") instanceof JsonObject) {
                changed |= unwrapTopConfig(obj, true);
            }
            if (obj.has("firstOctave") && !obj.has("base_octave")) {
                changed |= upgradeNoiseParameters(obj);
            }
            if (!obj.has("count") && obj.has("type") && obj.has("weight")
                    && (obj.has("minCount") || obj.has("maxCount"))) {
                changed |= upgradeSpawnerEntryCount(obj);
            }
            if (obj.get("type") instanceof JsonPrimitive tp && tp.isString()) {
                String tVal = tp.getAsString();
                String renamedType = TYPE_RENAMES.get(tVal);
                if (renamedType != null) {
                    obj.addProperty("type", renamedType);
                    tVal = renamedType;
                    changed = true;
                }
                if ("minecraft:offset".equals(tVal)) {
                    if (obj.has("xz_spread")) {
                        JsonElement xz = obj.remove("xz_spread");
                        if (!obj.has("x")) {
                            obj.add("x", xz);
                        }
                        if (!obj.has("z")) {
                            obj.add("z", xz.deepCopy());
                        }
                        changed = true;
                    }
                    if (obj.has("y_spread")) {
                        JsonElement y = obj.remove("y_spread");
                        if (!obj.has("y")) {
                            obj.add("y", y);
                        }
                        changed = true;
                    }
                } else if ("minecraft:y_clamped_gradient".equals(tVal)) {
                    obj.addProperty("type", "minecraft:gradient");
                    if (!obj.has("axis")) {
                        obj.addProperty("axis", "y");
                    }
                    if (obj.has("from_y") && !obj.has("from_coordinate")) {
                        obj.add("from_coordinate", obj.remove("from_y"));
                    }
                    if (obj.has("to_y") && !obj.has("to_coordinate")) {
                        obj.add("to_coordinate", obj.remove("to_y"));
                    }
                    changed = true;
                } else if (DENSITY_CACHE_LEGACY_TYPES.contains(tVal)) {
                    obj.addProperty("type", "minecraft:cache");
                    if (obj.has("argument") && !obj.has("input")) {
                        obj.add("input", obj.remove("argument"));
                    }
                    changed = true;
                } else if (DENSITY_UNARY_ARGUMENT_TYPES.contains(tVal)) {
                    if (obj.has("argument") && !obj.has("input")) {
                        obj.add("input", obj.remove("argument"));
                        changed = true;
                    }
                } else if ("minecraft:interpolated".equals(tVal)) {
                    if (obj.has("argument") && !obj.has("input")) {
                        obj.add("input", obj.remove("argument"));
                        changed = true;
                    }
                    if (!obj.has("cell_size_xz")) {
                        obj.addProperty("cell_size_xz", 4);
                        changed = true;
                    }
                    if (!obj.has("cell_size_y")) {
                        obj.addProperty("cell_size_y", 8);
                        changed = true;
                    }
                }
                if (DENSITY_BINARY_TYPES.contains(tVal) || (obj.has("argument1") && obj.has("argument2"))) {
                    if (obj.has("argument1") && !obj.has("left")) {
                        obj.add("left", obj.remove("argument1"));
                        changed = true;
                    }
                    if (obj.has("argument2") && !obj.has("right")) {
                        obj.add("right", obj.remove("argument2"));
                        changed = true;
                    }
                }
            } else if (obj.has("argument1") && obj.has("argument2")) {
                if (!obj.has("left")) {
                    obj.add("left", obj.remove("argument1"));
                    changed = true;
                }
                if (!obj.has("right")) {
                    obj.add("right", obj.remove("argument2"));
                    changed = true;
                }
            }

            if (obj.get("Name") instanceof JsonPrimitive namePrim && namePrim.isString() && !obj.has("id")) {
                String blockId = namePrim.getAsString();
                if (blockId.indexOf(':') > 0) {
                    obj.remove("Name");
                    obj.addProperty("id", blockId);
                    if (obj.get("Properties") instanceof JsonObject props && !obj.has("properties")) {
                        obj.remove("Properties");
                        obj.add("properties", props);
                    }
                    changed = true;
                }
            }

            for (String key : List.copyOf(obj.keySet())) {
                changed |= upgradeWorldgenRecursive(obj.get(key));
            }
        } else if (el instanceof JsonArray arr) {
            for (JsonElement item : arr) {
                changed |= upgradeWorldgenRecursive(item);
            }
        }
        return changed;
    }

    /** Synthesizes missing {@code data/<ns>/banner_pattern/<name>.json} descriptors for legacy mods. */
    public static Map<String, byte[]> synthesizeMissingBannerPatterns(Map<String, byte[]> entries) {
        Map<String, Set<String>> patternsByNs = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String path = entry.getKey();
            // 1. From textures: assets/<ns>/textures/entity/banner/<name>.png
            if (path.startsWith("assets/") && path.endsWith(".png")) {
                String marker = "/textures/entity/banner/";
                int m = path.indexOf(marker);
                if (m > "assets/".length()) {
                    String ns = path.substring("assets/".length(), m);
                    String file = path.substring(m + marker.length());
                    if (!file.contains("/")) {
                        String id = file.substring(0, file.length() - ".png".length());
                        patternsByNs.computeIfAbsent(ns, _ -> new LinkedHashSet<>()).add(ns + ":" + id);
                    }
                }
            }
            // 2. From banner_pattern tag files: data/<ns>/tags/banner_pattern/**/*.json
            if (path.startsWith("data/") && path.contains("/tags/banner_pattern/") && path.endsWith(".json")) {
                String afterData = path.substring("data/".length());
                int slash = afterData.indexOf('/');
                if (slash > 0) {
                    String tagNs = afterData.substring(0, slash);
                    collectTagValues(entry.getValue(), tagNs, patternsByNs);
                }
            }
        }
        Map<String, byte[]> synthesized = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> e : patternsByNs.entrySet()) {
            String fallbackNs = e.getKey();
            if ("minecraft".equals(fallbackNs)) {
                continue;
            }
            for (String fqId : e.getValue()) {
                int colon = fqId.indexOf(':');
                String ns = colon > 0 ? fqId.substring(0, colon) : fallbackNs;
                String pat = colon > 0 ? fqId.substring(colon + 1) : fqId;
                if ("minecraft".equals(ns)) {
                    continue;
                }
                String jsonPath = "data/" + ns + "/banner_pattern/" + pat + ".json";
                if (!entries.containsKey(jsonPath) && !synthesized.containsKey(jsonPath)) {
                    JsonObject obj = new JsonObject();
                    obj.addProperty("asset_id", ns + ":" + pat);
                    obj.addProperty("translation_key", "block." + ns + ".banner." + pat.replace('/', '.'));
                    synthesized.put(jsonPath, STRICT_GSON.toJson(obj).getBytes(StandardCharsets.UTF_8));
                }
            }
        }
        return synthesized;
    }

    /**
     * Synthesizes missing {@code data/<ns>/painting_variant/<name>.json} descriptors for legacy mods
     * whose paintings were registered in Java and referenced from {@code tags/painting_variant/*.json}.
     */
    public static Map<String, byte[]> synthesizeMissingPaintingVariants(Map<String, byte[]> entries) {
        Map<String, Set<String>> paintingsByNs = new LinkedHashMap<>();
        Map<String, int[]> dimsById = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String path = entry.getKey();
            // 1. From textures: assets/<ns>/textures/painting/<name>.png
            if (path.startsWith("assets/") && path.endsWith(".png")) {
                String marker = "/textures/painting/";
                int m = path.indexOf(marker);
                if (m > "assets/".length()) {
                    String ns = path.substring("assets/".length(), m);
                    String file = path.substring(m + marker.length());
                    if (!"minecraft".equals(ns) && !file.contains("/")) {
                        String id = file.substring(0, file.length() - ".png".length());
                        String fqId = ns + ":" + id;
                        paintingsByNs.computeIfAbsent(ns, _ -> new LinkedHashSet<>()).add(fqId);
                        int[] dims = readPngBlockDimensions(entry.getValue());
                        if (dims != null) {
                            dimsById.put(fqId, dims);
                        }
                    }
                }
            }
            // 2. From painting_variant tag files: data/<ns>/tags/painting_variant/**/*.json
            if (path.startsWith("data/") && path.contains("/tags/painting_variant/") && path.endsWith(".json")) {
                String afterData = path.substring("data/".length());
                int slash = afterData.indexOf('/');
                if (slash > 0) {
                    String tagNs = afterData.substring(0, slash);
                    collectTagValues(entry.getValue(), tagNs, paintingsByNs);
                }
            }
        }
        Map<String, byte[]> synthesized = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> e : paintingsByNs.entrySet()) {
            String fallbackNs = e.getKey();
            if ("minecraft".equals(fallbackNs)) {
                continue;
            }
            for (String fqId : e.getValue()) {
                int colon = fqId.indexOf(':');
                String ns = colon > 0 ? fqId.substring(0, colon) : fallbackNs;
                String name = colon > 0 ? fqId.substring(colon + 1) : fqId;
                if ("minecraft".equals(ns)) {
                    continue;
                }
                String jsonPath = "data/" + ns + "/painting_variant/" + name + ".json";
                if (!entries.containsKey(jsonPath) && !synthesized.containsKey(jsonPath)) {
                    int[] dims = dimsById.getOrDefault(ns + ":" + name, new int[]{1, 1});
                    JsonObject obj = new JsonObject();
                    obj.addProperty("asset_id", ns + ":" + name);
                    JsonObject author = new JsonObject();
                    author.addProperty("color", "gray");
                    author.addProperty("translate", "painting." + ns + "." + name.replace('/', '.') + ".author");
                    obj.add("author", author);
                    obj.addProperty("height", dims[1]);
                    JsonObject title = new JsonObject();
                    title.addProperty("color", "yellow");
                    title.addProperty("translate", "painting." + ns + "." + name.replace('/', '.') + ".title");
                    obj.add("title", title);
                    obj.addProperty("width", dims[0]);
                    synthesized.put(jsonPath, STRICT_GSON.toJson(obj).getBytes(StandardCharsets.UTF_8));
                }
            }
        }
        return synthesized;
    }

    private static int[] readPngBlockDimensions(byte[] png) {
        if (png == null || png.length < 24) {
            return null;
        }
        if ((png[0] & 0xFF) != 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G') {
            return null;
        }
        int pxW = ((png[16] & 0xFF) << 24) | ((png[17] & 0xFF) << 16) | ((png[18] & 0xFF) << 8) | (png[19] & 0xFF);
        int pxH = ((png[20] & 0xFF) << 24) | ((png[21] & 0xFF) << 16) | ((png[22] & 0xFF) << 8) | (png[23] & 0xFF);
        int bw = Math.max(1, Math.min(16, pxW / 16));
        int bh = Math.max(1, Math.min(16, pxH / 16));
        return new int[]{bw, bh};
    }

    private static void collectTagValues(byte[] bytes, String fallbackNs, Map<String, Set<String>> out) {
        if (bytes == null || bytes.length == 0) {
            return;
        }
        try {
            JsonReader reader = new JsonReader(new StringReader(new String(bytes, StandardCharsets.UTF_8)));
            reader.setLenient(true);
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!(parsed instanceof JsonObject obj) || !(obj.get("values") instanceof JsonArray values)) {
                return;
            }
            for (JsonElement v : values) {
                String ref = null;
                if (v instanceof JsonPrimitive p && p.isString()) {
                    ref = p.getAsString();
                } else if (v instanceof JsonObject vo && vo.get("id") instanceof JsonPrimitive p && p.isString()) {
                    ref = p.getAsString();
                }
                if (ref != null && !ref.startsWith("#")) {
                    int colon = ref.indexOf(':');
                    String ns = colon > 0 ? ref.substring(0, colon) : fallbackNs;
                    String path = colon > 0 ? ref.substring(colon + 1) : ref;
                    if (!"minecraft".equals(ns) && !ns.isEmpty() && !path.isEmpty()) {
                        out.computeIfAbsent(ns, _ -> new LinkedHashSet<>()).add(ns + ":" + path);
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
    }

    private record DataLocation(String namespace, String category) {}

    private static DataLocation parseDataLocation(String path) {
        int lastNested = path.lastIndexOf("/data/");
        int dataIdx = lastNested >= 0 ? lastNested : (path.startsWith("data/") ? 0 : -1);
        if (dataIdx < 0) {
            return null;
        }
        int start = dataIdx == 0 && lastNested < 0 ? "data/".length() : dataIdx + "/data/".length();
        int slash1 = path.indexOf('/', start);
        if (slash1 <= start) {
            return null;
        }
        String namespace = path.substring(start, slash1);
        int restStart = slash1 + 1;
        int slash2 = path.indexOf('/', restStart);
        if (slash2 <= restStart) {
            return null;
        }
        String firstDir = path.substring(restStart, slash2);
        if ("worldgen".equals(firstDir)) {
            int wgStart = slash2 + 1;
            int slash3 = path.indexOf('/', wgStart);
            if (slash3 <= wgStart) {
                return null;
            }
            String sub = path.substring(wgStart, slash3);
            return new DataLocation(namespace, "worldgen/" + sub);
        }
        return new DataLocation(namespace, firstDir);
    }
}
